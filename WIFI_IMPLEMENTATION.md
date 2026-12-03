# CallFlash Home-WiFi Implementation Summary

Branch: `feature/home-wifi` (branched from `main` `3bb4e54e4855928ce7a3c5a7364e8fa74a793767`).  
App version marker: `versionCode 9`, `versionName 1.2.6-wifi` (development marker only; not a release).

## Files Changed / Added

- `firmware/CallFlash/CallFlash.ino` — Added `CallFlash-Setup` SoftAP (`192.168.4.1:80`, `GET /status`, `POST /wifi`), ESP `Preferences` NVS persistence (`callflash` namespace), STA connect/reconnect + AP fallback without wiping credentials, mDNS `<hostname>.local` + `_callflash._tcp` service on port `18271`, HTTP command server (`GET /status`, `POST /flash`, `POST /stop`), non-blocking shared RGB flash state machine, while keeping the 1.2.5 BLE service (`CallFlash`, `0000fff0-...`, `0000fff1-...`, `0x01`/`0x00`, stop on BLE disconnect) active.
- `android/app/build.gradle.kts` — Bumped `versionCode` to `9` and `versionName` to `"1.2.6-wifi"`.
- `android/app/src/main/AndroidManifest.xml` — Added WiFi/network/location permissions (`ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`, `ACCESS_WIFI_STATE`, `CHANGE_WIFI_STATE`, `ACCESS_NETWORK_STATE`, `CHANGE_NETWORK_STATE`, `NEARBY_WIFI_DEVICES`), kept `usesCleartextTraffic="false"`, referenced `@xml/network_security_config`, and kept `CallMonitorService` and required `bluetooth_le` feature.
- `android/app/src/main/res/xml/network_security_config.xml` — Disabled global cleartext and `esheep.net` cleartext; allowed cleartext only for `192.168.4.1` and `.local` (with LAN port `18271` commands sent via WiFi-`Network`-bound private-IP sockets).
- `android/app/src/main/java/com/esheep/callflash/WifiConstants.kt` — Protocol constants matching firmware `#define`s and preference keys.
- `android/app/src/main/java/com/esheep/callflash/LocalHttpClient.kt` — Minimal HTTP/1.1 client binding sockets strictly to a WiFi `Network` and private/link-local IPv4 addresses; never logs request bodies.
- `android/app/src/main/java/com/esheep/callflash/WifiProvisioner.kt` — Step 1 setup AP join (`WifiNetworkSpecifier` on Android 10+, or already-connected fallback) and `POST /wifi`, then immediate callback release; never stores or logs passwords.
- `android/app/src/main/java/com/esheep/callflash/WifiLampClient.kt` — Passive WiFi `NetworkCallback` tracking, current SSID verification, Step 2 `_callflash._tcp` NSD + `.local` discovery, and command delivery (fast last-IP cache → `.local` / NSD fallback) strictly on the verified home WiFi `Network`.
- `android/app/src/main/java/com/esheep/callflash/Prefs.kt` — Added `wifiHostname`, `wifiHomeSsid`, `wifiLastIp`, `hasSavedWifiLamp()`, and `hasAnySavedLamp()`.
- `android/app/src/main/java/com/esheep/callflash/BootReceiver.kt` — Auto-starts `CallMonitorService` when either a BLE device or a WiFi lamp is saved.
- `android/app/src/main/java/com/esheep/callflash/CallMonitorService.kt` — Keeps `FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE` only and existing BLE reconnect/flash logic; adds parallel WiFi `/flash` (on `RINGING` and 10s resend), `/stop` (on `IDLE`/`OFFHOOK` when on home WiFi), and test flash; works even if only a WiFi lamp is saved.
- `android/app/src/main/java/com/esheep/callflash/MainActivity.kt` — Added Step 1 & Step 2 WiFi UI handlers, SSID prefill (never prefilling/storing password), WiFi/location permission requests, and home-network status display while preserving all BLE UI and `UpdateChecker`.
- `android/app/src/main/res/layout/activity_main.xml` — Added large-font 「家中 WiFi」 section and WiFi status/off-home notice without removing BLE controls.
- `android/app/src/main/res/values/strings.xml` — Added temporary Traditional Chinese `wifi_*` strings and `notification_text_with_wifi` marked with the `<!-- TEMP: ... -->` comment.
- `docs/PROTOCOL.md`, `firmware/README.md`, `android/README.md` — Documented BLE + WiFi protocol, two-step setup, and out-of-home no-send rule.

## Protocol Recap

- **Setup Hotspot**: SoftAP `CallFlash-Setup` / `callflash`, IP `192.168.4.1`, port `80`, `GET /status` (`{"mode":"setup","hostname":"callflash-xxxx"}`), `POST /wifi` (`{"ssid":...,"password":...}` → `{"ok":true,"hostname":"callflash-xxxx"}`). Hostname is `callflash-` + last 4 lowercase hex digits of STA MAC.
- **Home Network**: `<hostname>.local`, DNS-SD `_callflash._tcp` on port `18271`, `GET /status` (`{"name":"callflash-xxxx","flashing":<bool>}`), `POST /flash`, `POST /stop`. Auto-off after `IDLE_OFF_MS` (`60000` ms).
- **Local-Only Guard**: Android binds HTTP sockets to the home WiFi `Network` only when associated with the exact remembered `wifiHomeSsid`. Off-home, unknown SSID, or cellular active path → no send, no discovery, no reconnect.

## How to Verify

1. **Firmware flash & setup hotspot**:
   - Flash `firmware/CallFlash/CallFlash.ino` to the Seeed XIAO ESP32-C3 (`XIAO_ESP32C3`) and power it on (green boot LED).
   - Confirm `CallFlash-Setup` WiFi AP is visible (password `callflash`).
   - Open the Android app (`1.2.6-wifi`), grant phone/location/nearby-WiFi/notification permissions, enter the 2.4 GHz home SSID and password, and tap **寫入家中 WiFi**.
   - Confirm `CallFlash-Setup` closes and the lamp joins the home WiFi.
2. **Step 2 discovery**:
   - Ensure the phone is back on the home WiFi, then tap **尋找並記住這盞燈**.
   - Confirm the UI shows the remembered `callflash-xxxx` hostname and home SSID.
3. **On-home call & test flash**:
   - Tap **測試閃燈**: lamp flashes RGB for ~2s and stops.
   - Place a system phone call to the phone (`RINGING`): lamp flashes RGB and stops on hangup/answer (`IDLE` / `OFFHOOK`).
4. **Off-home / cellular no-send**:
   - Turn off WiFi or switch to mobile data / a different WiFi SSID.
   - Confirm UI displays the not-at-home notice (`目前不在已記住的家中網絡，不會經 WiFi 閃燈`).
   - Place a call or tap **測試閃燈**: verify no HTTP traffic is sent over cellular and no WiFi discovery runs.
5. **BLE coexistence**:
   - Scan and select `CallFlash` over BLE, test flash, and verify 1.2.5 BLE call flashing and reconnect continue to work unchanged.

## Not Done in This Session

- **Board reflash**: Not performed (no hardware attached and no `arduino-cli` installed on this host).
- **外公 APK install**: Not performed (this is a development branch, not a shipped release).
- **Local Android / Arduino build**: Not executed because JDK, Android SDK, and Arduino CLI are not installed on this host; static XML/syntax/constant/security checks were run instead.
