package com.esheep.callflash

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import org.json.JSONObject
import java.net.Inet4Address
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Local-WiFi-only lamp discovery and command sender.
 * Every HTTP call binds directly to the verified home WiFi [Network];
 * when off home WiFi or SSID is unknown, refuses to send or discover.
 */
class WifiLampClient(
    context: Context,
    private val prefs: Prefs,
) {

    data class DiscoveredLamp(
        val hostname: String,
        val homeSsid: String,
        val ip: String,
    )

    private val appContext = context.applicationContext
    private val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private val nsdManager = appContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val main = Handler(Looper.getMainLooper())
    private val commandExecutor = Executors.newSingleThreadExecutor()
    private val discoverExecutor = Executors.newSingleThreadExecutor()
    private val commandSeq = AtomicInteger(0)

    @Volatile
    private var trackedNetwork: Network? = null
    @Volatile
    private var trackedSsid: String? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    fun start() {
        if (networkCallback != null) return
        val cb = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            object : ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO) {
                override fun onAvailable(network: Network) = refreshFromCapabilities(network)
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) =
                    updateTracked(network, caps)
                override fun onLost(network: Network) = clearIfTracked(network)
            }
        } else {
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) = refreshFromCapabilities(network)
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) =
                    updateTracked(network, caps)
                override fun onLost(network: Network) = clearIfTracked(network)
            }
        }
        networkCallback = cb
        try {
            val request = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .build()
            cm.registerNetworkCallback(request, cb)
        } catch (e: Exception) {
            Log.w(TAG, "registerNetworkCallback failed: ${e.javaClass.simpleName}")
            networkCallback = null
        }
    }

    fun stop() {
        val cb = networkCallback ?: return
        networkCallback = null
        try {
            cm.unregisterNetworkCallback(cb)
        } catch (_: Exception) {
        }
        trackedNetwork = null
        trackedSsid = null
    }

    fun shutdown() {
        stop()
        commandExecutor.shutdownNow()
        discoverExecutor.shutdownNow()
    }

    fun getCurrentWifiSsid(): String? {
        val net = findConnectedWifiNetwork() ?: return null
        return getSsidForNetwork(net)
    }

    fun getHomeWifiNetwork(): Network? {
        val homeSsid = prefs.wifiHomeSsid
        if (!prefs.hasSavedWifiLamp() || homeSsid.isNullOrBlank()) return null
        if (wifiManager?.isWifiEnabled == false) return null
        val wifiNet = findConnectedWifiNetwork() ?: return null
        val currentSsid = getSsidForNetwork(wifiNet) ?: return null
        if (currentSsid != homeSsid) return null
        return wifiNet
    }

    fun isOnHomeWifi(): Boolean = getHomeWifiNetwork() != null

    fun discoverHomeLamp(preferredHostname: String?, callback: (DiscoveredLamp?) -> Unit) {
        discoverExecutor.execute {
            val result = discoverBlocking(preferredHostname)
            main.post { callback(result) }
        }
    }

    fun sendFlash() = enqueueCommand("/flash")
    fun sendStop() = enqueueCommand("/stop")

    private fun enqueueCommand(path: String) {
        if (!prefs.hasSavedWifiLamp()) return
        val seq = commandSeq.incrementAndGet()
        commandExecutor.execute {
            if (seq != commandSeq.get()) return@execute
            executeCommand(path, seq)
        }
    }

    private fun executeCommand(path: String, seq: Int) {
        val wifiNet = getHomeWifiNetwork() ?: return
        val savedHost = prefs.wifiHostname ?: return

        val lastIp = prefs.wifiLastIp
        if (!lastIp.isNullOrBlank()) {
            if (tryPostCommand(wifiNet, lastIp, path, WifiConstants.FAST_IP_TIMEOUT_MS)) {
                return
            }
        }
        if (seq != commandSeq.get()) return
        val homeNetNow = getHomeWifiNetwork() ?: return

        val resolvedMdnsIp = resolveMdnsIpv4(homeNetNow, savedHost)
        if (!resolvedMdnsIp.isNullOrBlank() && resolvedMdnsIp != lastIp) {
            if (tryPostCommand(homeNetNow, resolvedMdnsIp, path, WifiConstants.RESOLVE_HTTP_TIMEOUT_MS)) {
                prefs.wifiLastIp = resolvedMdnsIp
                return
            }
        }
        if (seq != commandSeq.get()) return
        val homeNetNsd = getHomeWifiNetwork() ?: return

        val nsdIp = resolveViaNsd(homeNetNsd, savedHost, WifiConstants.RESOLVE_TIMEOUT_MS)
        if (!nsdIp.isNullOrBlank() && nsdIp != lastIp && nsdIp != resolvedMdnsIp) {
            if (tryPostCommand(homeNetNsd, nsdIp, path, WifiConstants.RESOLVE_HTTP_TIMEOUT_MS)) {
                prefs.wifiLastIp = nsdIp
            }
        }
    }

    private fun tryPostCommand(network: Network, ip: String, path: String, timeoutMs: Int): Boolean {
        return try {
            val resp = LocalHttpClient.postJson(
                network = network,
                hostIp = ip,
                port = WifiConstants.CMD_HTTP_PORT,
                path = path,
                jsonBody = "{}",
                timeoutMs = timeoutMs,
            )
            resp.code in 200..299
        } catch (e: Exception) {
            Log.d(TAG, "POST $path to $ip failed: ${e.javaClass.simpleName}")
            false
        }
    }

    private fun discoverBlocking(preferredHostname: String?): DiscoveredLamp? {
        if (wifiManager?.isWifiEnabled == false) return null
        val wifiNet = findConnectedWifiNetwork() ?: return null
        val currentSsid = getSsidForNetwork(wifiNet) ?: return null
        if (currentSsid == WifiConstants.SETUP_AP_SSID) return null

        val found = discoverViaNsd(wifiNet, currentSsid, preferredHostname, WifiConstants.DISCOVER_TIMEOUT_MS)
        if (found != null) return found

        if (!preferredHostname.isNullOrBlank()) {
            val ip = resolveMdnsIpv4(wifiNet, preferredHostname)
            if (!ip.isNullOrBlank()) {
                val verifiedHost = queryLampStatusName(wifiNet, ip)
                if (!verifiedHost.isNullOrBlank()) {
                    return DiscoveredLamp(verifiedHost, currentSsid, ip)
                }
            }
        }
        return null
    }

    @Suppress("DEPRECATION")
    private fun discoverViaNsd(
        wifiNet: Network,
        currentSsid: String,
        preferredHostname: String?,
        timeoutMs: Long,
    ): DiscoveredLamp? {
        val nsd = nsdManager ?: return null
        val queue = LinkedBlockingQueue<NsdServiceInfo>()
        var fallbackCandidate: DiscoveredLamp? = null

        val discoveryListener = object : NsdManager.DiscoveryListener {
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onDiscoveryStarted(serviceType: String) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                queue.offer(serviceInfo)
            }
            override fun onServiceLost(serviceInfo: NsdServiceInfo) {}
        }

        try {
            runOnMain {
                nsd.discoverServices(
                    WifiConstants.MDNS_SERVICE_TYPE,
                    NsdManager.PROTOCOL_DNS_SD,
                    discoveryListener
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "NSD discoverServices failed: ${e.javaClass.simpleName}")
            return null
        }

        val deadline = System.currentTimeMillis() + timeoutMs
        try {
            while (System.currentTimeMillis() < deadline) {
                val remaining = deadline - System.currentTimeMillis()
                val info = queue.poll(minOf(remaining, 400L), TimeUnit.MILLISECONDS) ?: continue
                val resolved = resolveSingleService(nsd, info, minOf(remaining, 2_000L)) ?: continue
                val hostAddr = resolved.host as? Inet4Address ?: continue
                val ip = hostAddr.hostAddress ?: continue
                val statusName = queryLampStatusName(wifiNet, ip) ?: continue
                val candidate = DiscoveredLamp(statusName, currentSsid, ip)
                if (preferredHostname.isNullOrBlank() || statusName == preferredHostname) {
                    return candidate
                }
                if (fallbackCandidate == null) {
                    fallbackCandidate = candidate
                }
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } finally {
            try {
                runOnMain {
                    nsd.stopServiceDiscovery(discoveryListener)
                }
            } catch (_: Exception) {
            }
        }
        return fallbackCandidate
    }

    @Suppress("DEPRECATION")
    private fun resolveViaNsd(wifiNet: Network, targetHostname: String, timeoutMs: Long): String? {
        val nsd = nsdManager ?: return null
        val queue = LinkedBlockingQueue<NsdServiceInfo>()

        val discoveryListener = object : NsdManager.DiscoveryListener {
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onDiscoveryStarted(serviceType: String) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                queue.offer(serviceInfo)
            }
            override fun onServiceLost(serviceInfo: NsdServiceInfo) {}
        }

        try {
            runOnMain {
                nsd.discoverServices(
                    WifiConstants.MDNS_SERVICE_TYPE,
                    NsdManager.PROTOCOL_DNS_SD,
                    discoveryListener
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "NSD resolve discoverServices failed: ${e.javaClass.simpleName}")
            return null
        }

        val deadline = System.currentTimeMillis() + timeoutMs
        try {
            while (System.currentTimeMillis() < deadline) {
                val remaining = deadline - System.currentTimeMillis()
                val info = queue.poll(minOf(remaining, 350L), TimeUnit.MILLISECONDS) ?: continue
                val resolved = resolveSingleService(nsd, info, minOf(remaining, 1_500L)) ?: continue
                val hostAddr = resolved.host as? Inet4Address ?: continue
                val ip = hostAddr.hostAddress ?: continue
                val statusName = queryLampStatusName(wifiNet, ip)
                if (statusName == targetHostname) {
                    return ip
                }
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } finally {
            try {
                runOnMain {
                    nsd.stopServiceDiscovery(discoveryListener)
                }
            } catch (_: Exception) {
            }
        }
        return null
    }

    @Suppress("DEPRECATION")
    private fun resolveSingleService(
        nsd: NsdManager,
        serviceInfo: NsdServiceInfo,
        timeoutMs: Long,
    ): NsdServiceInfo? {
        if (timeoutMs <= 0L) return null
        val latch = CountDownLatch(1)
        var resolved: NsdServiceInfo? = null
        val resolveListener = object : NsdManager.ResolveListener {
            override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {
                latch.countDown()
            }
            override fun onServiceResolved(info: NsdServiceInfo) {
                resolved = info
                latch.countDown()
            }
        }
        try {
            runOnMain {
                nsd.resolveService(serviceInfo, resolveListener)
            }
            latch.await(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (_: Exception) {
        }
        return resolved
    }

    private fun resolveMdnsIpv4(network: Network, hostname: String): String? {
        return try {
            val fqdn = if (hostname.endsWith(".local")) hostname else "$hostname.local"
            val addrs = network.getAllByName(fqdn)
            addrs.firstOrNull { it is Inet4Address }?.hostAddress
        } catch (_: Exception) {
            null
        }
    }

    private fun queryLampStatusName(network: Network, ip: String): String? {
        return try {
            val resp = LocalHttpClient.get(
                network = network,
                hostIp = ip,
                port = WifiConstants.CMD_HTTP_PORT,
                path = "/status",
                timeoutMs = WifiConstants.RESOLVE_HTTP_TIMEOUT_MS,
            )
            if (resp.code !in 200..299) return null
            val name = JSONObject(resp.body).optString("name", "")
            name.ifBlank { null }
        } catch (_: Exception) {
            null
        }
    }

    private fun refreshFromCapabilities(network: Network) {
        val caps = try {
            cm.getNetworkCapabilities(network)
        } catch (_: Exception) {
            null
        } ?: return
        updateTracked(network, caps)
    }

    private fun updateTracked(network: Network, caps: NetworkCapabilities) {
        if (!isPureWifi(caps)) return
        trackedNetwork = network
        val ssid = extractSsid(caps)
        if (ssid != null) {
            trackedSsid = ssid
        }
    }

    private fun clearIfTracked(network: Network) {
        if (trackedNetwork == network) {
            trackedNetwork = null
            trackedSsid = null
        }
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
            return
        }
        val latch = CountDownLatch(1)
        val posted = main.post {
            try {
                block()
            } finally {
                latch.countDown()
            }
        }
        if (!posted) {
            latch.countDown()
            throw IllegalStateException("main looper unavailable")
        }
        if (!latch.await(2, TimeUnit.SECONDS)) {
            throw IllegalStateException("main thread timeout")
        }
    }

    @Suppress("DEPRECATION")
    private fun findConnectedWifiNetwork(): Network? {
        val active = try {
            cm.activeNetwork
        } catch (_: Exception) {
            null
        }
        if (active != null) {
            val caps = cm.getNetworkCapabilities(active)
            if (caps != null && isPureWifi(caps)) {
                return active
            }
            if (caps != null &&
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
                !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
            ) {
                return null
            }
        }
        val tracked = trackedNetwork
        if (tracked != null) {
            val caps = try {
                cm.getNetworkCapabilities(tracked)
            } catch (_: Exception) {
                null
            }
            if (caps != null && isPureWifi(caps)) {
                return tracked
            }
        }
        val all = try {
            cm.allNetworks
        } catch (_: Exception) {
            return null
        }
        for (net in all) {
            val caps = cm.getNetworkCapabilities(net) ?: continue
            if (isPureWifi(caps)) {
                return net
            }
        }
        return null
    }

    private fun isPureWifi(caps: NetworkCapabilities): Boolean {
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
            !caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
            !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
    }

    @Suppress("DEPRECATION")
    private fun getSsidForNetwork(network: Network): String? {
        val caps = try {
            cm.getNetworkCapabilities(network)
        } catch (_: Exception) {
            null
        }
        val fromCaps = caps?.let { extractSsid(it) }
        if (fromCaps != null) return fromCaps
        if (network == trackedNetwork && trackedSsid != null) {
            return trackedSsid
        }
        val legacyRaw = try {
            wifiManager?.connectionInfo?.ssid
        } catch (_: SecurityException) {
            null
        }
        return normalizeSsid(legacyRaw)
    }

    private fun extractSsid(caps: NetworkCapabilities): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val info = caps.transportInfo as? WifiInfo ?: return null
        return normalizeSsid(info.ssid)
    }

    companion object {
        private const val TAG = "WifiLampClient"

        fun normalizeSsid(raw: String?): String? {
            if (raw.isNullOrBlank()) return null
            val unquoted = if (raw.length >= 2 && raw.startsWith("\"") && raw.endsWith("\"")) {
                raw.substring(1, raw.length - 1)
            } else {
                raw
            }
            if (unquoted.isBlank() || unquoted.equals("<unknown ssid>", ignoreCase = true)) {
                return null
            }
            return unquoted
        }
    }
}
