package com.esheep.callflash

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var tvStatus: TextView
    private lateinit var tvSelected: TextView
    private lateinit var tvWifiStatus: TextView
    private lateinit var tvWifiHomeNotice: TextView
    private lateinit var tvMonitorStatus: TextView
    private lateinit var btnScan: Button
    private lateinit var btnTest: Button
    private lateinit var btnStop: Button
    private lateinit var btnBattery: Button
    private lateinit var listDevices: ListView
    private lateinit var etWifiSsid: EditText
    private lateinit var etWifiPassword: EditText
    private lateinit var btnWifiWrite: Button
    private lateinit var btnWifiFind: Button

    private lateinit var prefs: Prefs
    /** 只負責掃描。已記住的燈由 [CallMonitorService] 獨佔 GATT。 */
    private lateinit var ble: BleController
    private lateinit var updateChecker: UpdateChecker
    private lateinit var wifiProvisioner: WifiProvisioner
    private lateinit var wifiClient: WifiLampClient
    private var pendingProvisionedHostname: String? = null

    private data class FoundDevice(val mac: String, val name: String, val rssi: Int) {
        override fun toString(): String = "$name  [$mac]  ${rssi}dBm"
    }

    private val found = linkedMapOf<String, FoundDevice>()
    private lateinit var listAdapter: ArrayAdapter<FoundDevice>
    private var pendingUpdate: UpdateChecker.VersionInfo? = null

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val allGranted = result.values.all { it }
        refreshWifiStatus()
        prefillWifiSsidIfEmpty()
        if (!allGranted) {
            Toast.makeText(this, "請授予電話／藍牙／通知權限", Toast.LENGTH_LONG).show()
        } else {
            maybeAutoStartMonitor()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        prefs = Prefs(this)
        ble = BleController(this, scanOnly = true)
        updateChecker = UpdateChecker(this)
        wifiProvisioner = WifiProvisioner(this)
        wifiClient = WifiLampClient(this, prefs)

        tvStatus = findViewById(R.id.tvStatus)
        tvSelected = findViewById(R.id.tvSelected)
        tvWifiStatus = findViewById(R.id.tvWifiStatus)
        tvWifiHomeNotice = findViewById(R.id.tvWifiHomeNotice)
        tvMonitorStatus = findViewById(R.id.tvMonitorStatus)
        btnScan = findViewById(R.id.btnScan)
        btnTest = findViewById(R.id.btnTest)
        btnStop = findViewById(R.id.btnStop)
        btnBattery = findViewById(R.id.btnBattery)
        listDevices = findViewById(R.id.listDevices)
        etWifiSsid = findViewById(R.id.etWifiSsid)
        etWifiPassword = findViewById(R.id.etWifiPassword)
        btnWifiWrite = findViewById(R.id.btnWifiWrite)
        btnWifiFind = findViewById(R.id.btnWifiFind)

        listAdapter = ArrayAdapter(this, R.layout.item_device, android.R.id.text1, mutableListOf())
        listDevices.adapter = listAdapter

        refreshSelectedLabel()
        refreshWifiStatus()
        refreshMonitorStatus()
        refreshLinkStatus()
        prefillWifiSsidIfEmpty()
        requestNeededPermissions()

        ble.listener = object : BleController.Listener {
            override fun onStatus(text: String) {
                runOnUiThread {
                    val idle = text == getString(R.string.status_idle)
                    val dropped = text == getString(R.string.status_disconnected)
                    if (idle || dropped || (LampLink.isConnected && text != getString(R.string.status_scanning))) {
                        refreshLinkStatus()
                    } else {
                        tvStatus.text = text
                    }
                }
            }

            override fun onDeviceFound(device: BluetoothDevice, rssi: Int) {
                @SuppressLint("MissingPermission")
                val name = device.name ?: BleConstants.DEVICE_NAME
                val mac = device.address
                runOnUiThread {
                    found[mac] = FoundDevice(mac, name, rssi)
                    listAdapter.clear()
                    listAdapter.addAll(found.values)
                    listAdapter.notifyDataSetChanged()
                }
            }

            override fun onConnected(device: BluetoothDevice) {
                runOnUiThread {
                    tvStatus.text = getString(R.string.status_connected)
                }
            }

            override fun onDisconnected() {
                runOnUiThread { refreshLinkStatus() }
            }

            override fun onScanStopped() {
                runOnUiThread { refreshLinkStatus() }
            }

            override fun onWriteResult(ok: Boolean) {
                if (!ok) {
                    runOnUiThread {
                        Toast.makeText(this@MainActivity, "寫入失敗，請確認已連線", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }

        btnScan.setOnClickListener {
            if (!ensureBlePermissions()) return@setOnClickListener
            if (!ble.isBluetoothOn()) {
                Toast.makeText(this, "請先開啟藍牙", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            found.clear()
            listAdapter.clear()
            listAdapter.notifyDataSetChanged()
            ble.startScan()
        }

        listDevices.setOnItemClickListener { _, _, position, _ ->
            val item = listAdapter.getItem(position) ?: return@setOnItemClickListener
            prefs.saveDevice(item.mac, item.name)
            refreshSelectedLabel()
            ble.stopScan()
            // 選好就自動開始聽，不用再按「開始監聽」
            maybeAutoStartMonitor()
            Toast.makeText(this, "已記住 ${item.name}，正在自動連燈並監聽", Toast.LENGTH_SHORT).show()
        }

        btnTest.setOnClickListener {
            if (!ensurePermissions()) return@setOnClickListener
            if (!prefs.hasAnySavedLamp()) {
                Toast.makeText(this, R.string.wifi_need_any_lamp, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            // 交給服務寫入／經家中 WiFi 發送。本頁不直接 connectGatt。
            CallMonitorService.requestTestFlash(this)
            Toast.makeText(this, "測試閃燈 2 秒…", Toast.LENGTH_SHORT).show()
        }

        btnWifiWrite.setOnClickListener {
            val ssid = etWifiSsid.text?.toString()?.trim().orEmpty()
            if (ssid.isEmpty()) {
                Toast.makeText(this, R.string.wifi_need_ssid, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (!ensureWifiPermissions()) return@setOnClickListener
            val password = etWifiPassword.text?.toString().orEmpty()
            btnWifiWrite.isEnabled = false
            btnWifiWrite.setText(R.string.wifi_writing)
            wifiProvisioner.provision(ssid, password) { result ->
                if (isFinishing || isDestroyed) return@provision
                btnWifiWrite.isEnabled = true
                btnWifiWrite.setText(R.string.wifi_write)
                when (result) {
                    is WifiProvisioner.Result.Success -> {
                        pendingProvisionedHostname = result.hostname
                        etWifiPassword.text?.clear()
                        Toast.makeText(this, R.string.wifi_write_ok, Toast.LENGTH_LONG).show()
                    }
                    is WifiProvisioner.Result.Failure -> {
                        Toast.makeText(this, R.string.wifi_write_fail, Toast.LENGTH_LONG).show()
                    }
                }
            }
        }

        btnWifiFind.setOnClickListener {
            if (!ensureWifiPermissions()) return@setOnClickListener
            btnWifiFind.isEnabled = false
            btnWifiFind.setText(R.string.wifi_finding)
            wifiClient.discoverHomeLamp(pendingProvisionedHostname) { lamp ->
                if (isFinishing || isDestroyed) return@discoverHomeLamp
                btnWifiFind.isEnabled = true
                btnWifiFind.setText(R.string.wifi_find)
                if (lamp != null) {
                    prefs.saveWifiLamp(lamp.hostname, lamp.homeSsid, lamp.ip)
                    pendingProvisionedHostname = lamp.hostname
                    refreshWifiStatus()
                    maybeAutoStartMonitor()
                    Toast.makeText(this, R.string.wifi_find_ok, Toast.LENGTH_LONG).show()
                } else {
                    Toast.makeText(this, R.string.wifi_find_fail, Toast.LENGTH_LONG).show()
                }
            }
        }

        btnStop.setOnClickListener {
            stopMonitor()
        }

        btnBattery.setOnClickListener {
            requestIgnoreBatteryOptimizations()
        }

        handleUpdateIntent(intent)
        // 安靜檢查更新，失敗不擋監聽
        updateChecker.checkQuietly(object : UpdateChecker.Listener {
            override fun onUpdateAvailable(info: UpdateChecker.VersionInfo) {
                pendingUpdate = info
                showUpdateDialog(info)
            }
        })

        maybeAutoStartMonitor()
        refreshLinkStatus()
    }

    private val lampReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            refreshLinkStatus()
        }
    }

    override fun onStart() {
        super.onStart()
        wifiClient.start()
        ContextCompat.registerReceiver(
            this,
            lampReceiver,
            IntentFilter(LampLink.ACTION),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        refreshLinkStatus()
        refreshWifiStatus()
    }

    override fun onStop() {
        wifiClient.stop()
        try {
            unregisterReceiver(lampReceiver)
        } catch (_: Exception) {
        }
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleUpdateIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        refreshWifiStatus()
        prefillWifiSsidIfEmpty()
        refreshMonitorStatus()
        refreshLinkStatus()
        // 回到畫面若已記住設備，確保服務在跑
        maybeAutoStartMonitor()
        refreshLinkStatus()
    }

    private fun handleUpdateIntent(intent: Intent?) {
        if (intent?.action != UpdateChecker.ACTION_SHOW_UPDATE) return
        val code = intent.getIntExtra(UpdateChecker.EXTRA_VERSION_CODE, -1)
        val url = intent.getStringExtra(UpdateChecker.EXTRA_APK_URL) ?: return
        val name = intent.getStringExtra(UpdateChecker.EXTRA_VERSION_NAME) ?: code.toString()
        val notes = intent.getStringExtra(UpdateChecker.EXTRA_NOTES) ?: ""
        if (code < 0 || url.isBlank()) return
        val info = UpdateChecker.VersionInfo(code, name, url, notes)
        pendingUpdate = info
        showUpdateDialog(info)
    }

    private fun showUpdateDialog(info: UpdateChecker.VersionInfo) {
        val msg = buildString {
            append("發現新版本 v${info.versionName}")
            if (info.notes.isNotBlank()) {
                append("\n\n")
                append(info.notes)
            }
            append("\n\n點「下載安裝」後會開啟系統安裝畫面，不會靜默覆蓋。")
        }
        AlertDialog.Builder(this)
            .setTitle("有可用更新")
            .setMessage(msg)
            .setPositiveButton("下載安裝") { _, _ ->
                updateChecker.downloadAndInstall(info) { status ->
                    Toast.makeText(this, status, Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("稍後", null)
            .show()
    }

    private fun maybeAutoStartMonitor() {
        if (!prefs.hasAnySavedLamp()) {
            refreshMonitorStatus()
            return
        }
        if (!hasEssentialPermissions()) {
            refreshMonitorStatus()
            return
        }
        CallMonitorService.startIfWanted(this)
        refreshMonitorStatus()
    }

    private fun stopMonitor() {
        prefs.monitorWanted = false
        val intent = Intent(this, CallMonitorService::class.java).setAction(CallMonitorService.ACTION_STOP)
        startService(intent)
        stopService(Intent(this, CallMonitorService::class.java))
        refreshMonitorStatus()
        Toast.makeText(this, "已暫時停止；再開 App 或重開機會自動恢復", Toast.LENGTH_LONG).show()
    }

    private fun refreshMonitorStatus() {
        val text = when {
            !prefs.hasAnySavedLamp() -> getString(R.string.wifi_monitor_need_lamp)
            isServiceRunning() -> getString(R.string.monitor_listening)
            prefs.monitorWanted -> getString(R.string.monitor_connecting)
            else -> getString(R.string.monitor_paused)
        }
        tvMonitorStatus.text = text
        btnStop.isEnabled = prefs.hasAnySavedLamp()
    }

    /**
     * 連線狀態只看背景服務。本頁沒有自己的 GATT。
     */
    private fun refreshLinkStatus() {
        if (!::tvStatus.isInitialized || !::prefs.isInitialized) return
        tvStatus.text = when {
            LampLink.isConnected -> getString(R.string.status_connected)
            LampLink.isConnecting -> getString(R.string.status_connecting)
            prefs.hasSavedDevice() && prefs.monitorWanted -> getString(R.string.status_connecting)
            else -> getString(R.string.status_idle)
        }
    }

    private fun refreshWifiStatus() {
        if (!::tvWifiStatus.isInitialized || !::prefs.isInitialized) return
        if (prefs.hasSavedWifiLamp()) {
            tvWifiStatus.text = getString(R.string.wifi_saved, prefs.wifiHostname, prefs.wifiHomeSsid)
            tvWifiHomeNotice.visibility = if (wifiClient.isOnHomeWifi()) View.GONE else View.VISIBLE
        } else {
            tvWifiStatus.text = getString(R.string.wifi_not_saved)
            tvWifiHomeNotice.visibility = View.GONE
        }
    }

    private fun prefillWifiSsidIfEmpty() {
        if (!::etWifiSsid.isInitialized) return
        if (!etWifiSsid.text.isNullOrBlank()) return
        val current = wifiClient.getCurrentWifiSsid()
            ?.takeIf { it != WifiConstants.SETUP_AP_SSID }
        val candidate = current ?: prefs.wifiHomeSsid
        if (!candidate.isNullOrBlank()) {
            etWifiSsid.setText(candidate)
        }
    }

    private fun refreshSelectedLabel() {
        val mac = prefs.mac
        val name = prefs.deviceName
        tvSelected.text = if (mac.isNullOrBlank()) {
            getString(R.string.no_device)
        } else {
            getString(R.string.selected_device, "$name ($mac)")
        }
    }

    private fun requestNeededPermissions() {
        val needed = mutableListOf<String>()
        needed += Manifest.permission.READ_PHONE_STATE
        needed += Manifest.permission.ACCESS_FINE_LOCATION
        needed += Manifest.permission.ACCESS_COARSE_LOCATION
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            needed += Manifest.permission.BLUETOOTH_SCAN
            needed += Manifest.permission.BLUETOOTH_CONNECT
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            needed += Manifest.permission.POST_NOTIFICATIONS
            needed += Manifest.permission.NEARBY_WIFI_DEVICES
        }
        val missing = needed.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            permissionLauncher.launch(missing.toTypedArray())
        }
    }

    private fun hasBlePermissions(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_SCAN) ==
                PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
        }
    }

    private fun hasWifiPermissions(): Boolean {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED
        ) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.NEARBY_WIFI_DEVICES)
                != PackageManager.PERMISSION_GRANTED
            ) return false
        }
        return true
    }

    private fun hasEssentialPermissions(): Boolean {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE)
            != PackageManager.PERMISSION_GRANTED
        ) return false
        if (prefs.hasSavedDevice() && !hasBlePermissions()) return false
        return true
    }

    private fun ensurePermissions(): Boolean {
        if (!hasEssentialPermissions()) {
            requestNeededPermissions()
            Toast.makeText(this, "請先允許權限", Toast.LENGTH_SHORT).show()
            return false
        }
        return true
    }

    private fun ensureBlePermissions(): Boolean {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE)
            != PackageManager.PERMISSION_GRANTED || !hasBlePermissions()
        ) {
            requestNeededPermissions()
            Toast.makeText(this, "請先允許權限", Toast.LENGTH_SHORT).show()
            return false
        }
        return true
    }

    private fun ensureWifiPermissions(): Boolean {
        if (!hasWifiPermissions()) {
            requestNeededPermissions()
            Toast.makeText(this, R.string.wifi_need_permission, Toast.LENGTH_SHORT).show()
            return false
        }
        return true
    }

    private fun requestIgnoreBatteryOptimizations() {
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        if (pm.isIgnoringBatteryOptimizations(packageName)) {
            Toast.makeText(this, "已忽略電池優化", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:$packageName")
            }
            startActivity(intent)
        } catch (_: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (_: Exception) {
                Toast.makeText(this, "請手動到設定關閉電池優化", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun isServiceRunning(): Boolean {
        val am = getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager
        @Suppress("DEPRECATION")
        return am.getRunningServices(50).any { it.service.className == CallMonitorService::class.java.name }
    }

    override fun onDestroy() {
        // 只停掃描與背景執行緒。不要動服務那條 GATT。
        if (::etWifiPassword.isInitialized) {
            etWifiPassword.text?.clear()
        }
        ble.listener = null
        ble.stopScan()
        ble.release()
        wifiProvisioner.shutdown()
        wifiClient.shutdown()
        super.onDestroy()
    }
}
