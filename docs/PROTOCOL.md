# CallFlash Protocol

## 1. BLE Protocol (fixed, unchanged)

- Advertise name: `CallFlash`
- Service UUID: `0000fff0-0000-1000-8000-00805f9b34fb`
- Characteristic UUID (writable): `0000fff1-0000-1000-8000-00805f9b34fb`
- Payload: exactly 1 byte
  - `0x01` = start flash
  - `0x00` = stop flash
- App: on `RINGING` send `0x01` (once on enter; optional re-send every 10s); on `OFFHOOK`/`IDLE`/hangup send `0x00`
- Target phone: Honor 90, MagicOS 9 / Android 15 (REA-AN00) — aggressive battery; need foreground service + battery optimization guidance in README

---

## 2. Home-WiFi Setup & Command Protocol

Local-only LAN protocol; no cloud relay, no MQTT, no cellular triggering. WiFi and BLE share the same NeoPixel flash state machine (`FLASH_MS = 400`, `IDLE_OFF_MS = 60000`, `LAMP_LEVEL = 100`, RGB cycle).

### Stable Lamp Identity

- Hostname format: `callflash-` + last 4 lowercase hex digits of the WiFi STA MAC address, e.g. `callflash-a1b2`.
- The Android app remembers this hostname and the home WiFi SSID (plus last IPv4 as a cache only). DHCP IP is never used as the sole identity.

### A. Config Hotspot (first-time setup or fallback)

- SoftAP SSID: `CallFlash-Setup`
- SoftAP WPA2 password: `callflash` (public setup credential, not a home WiFi secret)
- Board IP: `192.168.4.1`
- HTTP (cleartext) port: `80`
- Endpoints:
  - `GET /status` → `200 application/json`
    ```json
    {"mode":"setup","hostname":"callflash-a1b2"}
    ```
  - `POST /wifi` (`Content-Type: application/json`)
    Request body:
    ```json
    {"ssid":"<home-ssid>","password":"<home-password>"}
    ```
    - Success (`200 application/json`):
      ```json
      {"ok":true,"hostname":"callflash-a1b2"}
      ```
      Board saves credentials to ESP Preferences / NVS (`callflash` namespace), closes the setup hotspot, and joins the home 2.4 GHz WiFi. Password is never printed to Serial or saved by the Android app.
    - Error (`400 application/json`):
      ```json
      {"ok":false,"error":"<reason>"}
      ```
      Board stays in setup mode.
- Fallback behaviour:
  - Initial STA join timeout (~35 seconds): returns to `CallFlash-Setup` (AP+STA) while preserving stored credentials.
  - Connection lost later: retries STA; if still down after ~60 seconds, starts `CallFlash-Setup` again (AP+STA) without wiping stored credentials.

### B. On the Home Network

- mDNS hostname: `<hostname>.local`
- DNS-SD service: `_callflash._tcp` on port `18271`
  - TXT records: `name=CallFlash`, `host=<hostname>`
- HTTP (cleartext) command server on port `18271`:
  - `GET /status` → `200 application/json`
    ```json
    {"name":"callflash-a1b2","flashing":false}
    ```
  - `POST /flash` → `200 application/json` `{"ok":true}` (same as BLE `0x01`: start RGB cycle, reset `IDLE_OFF_MS` timer)
  - `POST /stop` → `200 application/json` `{"ok":true}` (same as BLE `0x00`: stop flashing)
- Auto-off: stops flashing after `IDLE_OFF_MS` (`60000` ms) without a new start command.
- BLE advertising and GATT remain active alongside WiFi.

### C. Android Client Rules

- Step 1 (Activity): App temporarily joins `CallFlash-Setup` / `callflash` (via `WifiNetworkSpecifier` on Android 10+, or manual WiFi connection), binds HTTP to that WiFi `Network`, sends `POST /wifi`, then releases the specifier.
- Step 2 (Activity): On home WiFi, discovers `_callflash._tcp` via `NsdManager` / `<hostname>.local` and remembers `(hostname, homeSsid, lastIpCache)`.
- Call / Test / Stop:
  - Only runs when a WiFi lamp is saved **and** the phone is currently associated with that exact `homeSsid` (unknown SSID / missing permission / cellular active path → do not send, discover, or reconnect).
  - Binds every HTTP socket directly to the home WiFi `Network`.
  - Tries `http://<lastIp>:18271` first (short timeout ~700 ms); on miss, resolves `<hostname>.local` / `_callflash._tcp` on the home WiFi `Network`, updates cached IP, and posts.
  - On `RINGING`, sends `/flash` on enter and every 10s; on `IDLE` / `OFFHOOK`, sends `/stop` only if still on home WiFi.
  - BLE path continues to run in parallel when a BLE device is also saved.
