package com.esheep.callflash

import android.content.Context

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences(BleConstants.PREFS_NAME, Context.MODE_PRIVATE)

    var mac: String?
        get() = sp.getString(BleConstants.PREF_MAC, null)
        set(value) = sp.edit().putString(BleConstants.PREF_MAC, value).apply()

    var deviceName: String?
        get() = sp.getString(BleConstants.PREF_NAME, null)
        set(value) = sp.edit().putString(BleConstants.PREF_NAME, value).apply()

    var wifiHostname: String?
        get() = sp.getString(WifiConstants.PREF_WIFI_HOSTNAME, null)
        set(value) = sp.edit().putString(WifiConstants.PREF_WIFI_HOSTNAME, value).apply()

    var wifiHomeSsid: String?
        get() = sp.getString(WifiConstants.PREF_WIFI_HOME_SSID, null)
        set(value) = sp.edit().putString(WifiConstants.PREF_WIFI_HOME_SSID, value).apply()

    var wifiLastIp: String?
        get() = sp.getString(WifiConstants.PREF_WIFI_LAST_IP, null)
        set(value) = sp.edit().putString(WifiConstants.PREF_WIFI_LAST_IP, value).apply()

    /**
     * 是否希望自動監聽。
     * 升級相容：舊版只有 MAC、沒有此鍵時，只要有記住任一燈具就視為 true。
     */
    var monitorWanted: Boolean
        get() {
            if (!sp.contains(BleConstants.PREF_MONITOR)) {
                return hasAnySavedLamp()
            }
            return sp.getBoolean(BleConstants.PREF_MONITOR, false)
        }
        set(value) = sp.edit().putBoolean(BleConstants.PREF_MONITOR, value).apply()

    fun saveDevice(mac: String, name: String?) {
        sp.edit()
            .putString(BleConstants.PREF_MAC, mac)
            .putString(BleConstants.PREF_NAME, name ?: BleConstants.DEVICE_NAME)
            .putBoolean(BleConstants.PREF_MONITOR, true)
            .apply()
    }

    fun saveWifiLamp(hostname: String, homeSsid: String, lastIp: String?) {
        sp.edit()
            .putString(WifiConstants.PREF_WIFI_HOSTNAME, hostname)
            .putString(WifiConstants.PREF_WIFI_HOME_SSID, homeSsid)
            .putString(WifiConstants.PREF_WIFI_LAST_IP, lastIp)
            .putBoolean(BleConstants.PREF_MONITOR, true)
            .apply()
    }

    fun hasSavedDevice(): Boolean = !mac.isNullOrBlank()

    fun hasSavedWifiLamp(): Boolean =
        !wifiHostname.isNullOrBlank() && !wifiHomeSsid.isNullOrBlank()

    fun hasAnySavedLamp(): Boolean = hasSavedDevice() || hasSavedWifiLamp()
}
