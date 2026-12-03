package com.esheep.callflash

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSpecifier
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Step 1 setup: temporarily connect to [WifiConstants.SETUP_AP_SSID],
 * POST home WiFi credentials to http://192.168.4.1/wifi bound to that Network,
 * then release the network request so the phone returns to home WiFi.
 * Never persists or logs the home WiFi password.
 */
class WifiProvisioner(context: Context) {

    sealed class Result {
        data class Success(val hostname: String) : Result()
        data class Failure(val reason: String) : Result()
    }

    private val appContext = context.applicationContext
    private val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    fun provision(ssid: String, password: String, callback: (Result) -> Unit) {
        val payload = JSONObject().apply {
            put("ssid", ssid)
            put("password", password)
        }.toString()

        val existingSetupNet = findConnectedSetupNetwork()
        if (existingSetupNet != null) {
            executor.execute {
                val res = sendCredentials(existingSetupNet, payload)
                main.post { callback(res) }
            }
            return
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            main.post { callback(Result.Failure("manual_connect_required")) }
            return
        }

        val specifier = WifiNetworkSpecifier.Builder()
            .setSsid(WifiConstants.SETUP_AP_SSID)
            .setWpa2Passphrase(WifiConstants.SETUP_AP_PASS)
            .build()

        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .setNetworkSpecifier(specifier)
            .build()

        val finished = AtomicBoolean(false)
        val networkCallback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                executor.execute {
                    val res = try {
                        sendCredentials(network, payload)
                    } finally {
                        try {
                            cm.unregisterNetworkCallback(this)
                        } catch (_: Exception) {
                        }
                    }
                    if (finished.compareAndSet(false, true)) {
                        main.post { callback(res) }
                    }
                }
            }

            override fun onUnavailable() {
                try {
                    cm.unregisterNetworkCallback(this)
                } catch (_: Exception) {
                }
                if (finished.compareAndSet(false, true)) {
                    main.post { callback(Result.Failure("setup_ap_unavailable")) }
                }
            }
        }

        try {
            cm.requestNetwork(request, networkCallback, WifiConstants.SETUP_CONNECT_TIMEOUT_MS.toInt())
        } catch (e: Exception) {
            Log.w(TAG, "requestNetwork failed: ${e.javaClass.simpleName}")
            try {
                cm.unregisterNetworkCallback(networkCallback)
            } catch (_: Exception) {
            }
            if (finished.compareAndSet(false, true)) {
                main.post { callback(Result.Failure("request_network_failed")) }
            }
        }
    }

    fun shutdown() {
        executor.shutdownNow()
    }

    private fun sendCredentials(network: Network, jsonPayload: String): Result {
        return try {
            val resp = LocalHttpClient.postJson(
                network = network,
                hostIp = WifiConstants.SETUP_AP_IP,
                port = WifiConstants.SETUP_HTTP_PORT,
                path = "/wifi",
                jsonBody = jsonPayload,
                timeoutMs = WifiConstants.SETUP_HTTP_TIMEOUT_MS,
            )
            if (resp.code !in 200..299) {
                val err = runCatching { JSONObject(resp.body).optString("error", "") }.getOrDefault("")
                Log.w(TAG, "POST /wifi HTTP ${resp.code} err=$err")
                return Result.Failure(if (err.isNotBlank()) err else "http_${resp.code}")
            }
            val json = JSONObject(resp.body)
            val ok = json.optBoolean("ok", false)
            val hostname = json.optString("hostname", "")
            if (!ok || hostname.isBlank()) {
                Result.Failure("invalid_response")
            } else {
                Log.i(TAG, "Provisioned lamp hostname=$hostname")
                Result.Success(hostname)
            }
        } catch (e: Exception) {
            Log.w(TAG, "POST /wifi failed: ${e.javaClass.simpleName}")
            Result.Failure("io_error")
        }
    }

    @Suppress("DEPRECATION")
    private fun findConnectedSetupNetwork(): Network? {
        val networks = try {
            cm.allNetworks
        } catch (_: Exception) {
            return null
        }
        for (net in networks) {
            val caps = cm.getNetworkCapabilities(net) ?: continue
            if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            ) {
                continue
            }
            val rawSsid = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                (caps.transportInfo as? WifiInfo)?.ssid
            } else {
                null
            } ?: try {
                wifiManager?.connectionInfo?.ssid
            } catch (_: SecurityException) {
                null
            }
            val ssid = WifiLampClient.normalizeSsid(rawSsid)
            if (ssid == WifiConstants.SETUP_AP_SSID) {
                return net
            }
        }
        return null
    }

    companion object {
        private const val TAG = "WifiProvisioner"
    }
}
