package com.esheep.callflash

object WifiConstants {
    const val SETUP_AP_SSID = "CallFlash-Setup"
    const val SETUP_AP_PASS = "callflash"
    const val SETUP_AP_IP = "192.168.4.1"
    const val SETUP_HTTP_PORT = 80
    const val CMD_HTTP_PORT = 18271
    const val MDNS_SERVICE_TYPE = "_callflash._tcp."
    const val HOSTNAME_PREFIX = "callflash-"

    const val PREF_WIFI_HOSTNAME = "wifi_hostname"
    const val PREF_WIFI_HOME_SSID = "wifi_home_ssid"
    const val PREF_WIFI_LAST_IP = "wifi_last_ip"

    const val FAST_IP_TIMEOUT_MS = 700
    const val RESOLVE_HTTP_TIMEOUT_MS = 1_500
    const val RESOLVE_TIMEOUT_MS = 3_000L
    const val DISCOVER_TIMEOUT_MS = 6_000L
    const val SETUP_CONNECT_TIMEOUT_MS = 20_000L
    const val SETUP_HTTP_TIMEOUT_MS = 8_000
}
