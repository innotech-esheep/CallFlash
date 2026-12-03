# CallFlash firmware / 韌體

## Company / 公司

Innotech Electric Sheep Limited（創科電子羊有限公司），a company incorporated in the Macao SAR, China（澳門特別行政區註冊公司）。  
https://esheep.net · info@esheep.net

## Board / 板子

- Preferred: Seeed XIAO ESP32-C3 (Arduino board: `XIAO_ESP32C3`)
- LED data pin: D9 = GPIO9
- Libraries: `Adafruit NeoPixel` (Arduino Library Manager) plus ESP32 Arduino built-ins (`BLEDevice`, `WiFi`, `WebServer`, `ESPmDNS`, `Preferences`)

## Board support

Arduino IDE → Preferences → Additional boards URL:

`https://raw.githubusercontent.com/espressif/arduino-esp32/gh-pages/package_esp32_index.json`

Then Boards Manager → install **esp32 by Espressif**.

## Upload / 燒錄

Use a data-capable USB-C cable. Upload speed 921600; if it fails, try 115200.

## Home WiFi + BLE behaviour / 家中 WiFi 與藍牙共用

The firmware keeps the original BLE service (`CallFlash` / `0000fff0-...`) active at all times and adds local 2.4 GHz home-WiFi control sharing the same RGB flash state machine (`FLASH_MS = 400`, `IDLE_OFF_MS = 60000`).

### Two-step WiFi setup / 兩步設定

1. **Setup hotspot（設定熱點）**: When no home WiFi credentials are saved in NVS (`Preferences` namespace `callflash`), the board starts SoftAP `CallFlash-Setup` (WPA2 password `callflash`) at `192.168.4.1:80`. The App posts the home 2.4 GHz SSID and password to `POST /wifi` (stored in board NVS only; password is never logged to Serial).
2. **Home network（家中網絡）**: After joining the home WiFi, the board closes the setup hotspot, advertises `_callflash._tcp` on port `18271` with mDNS hostname `<hostname>.local` (`callflash-<last4-hex-mac>`), and serves `GET /status`, `POST /flash`, and `POST /stop`.

- If joining home WiFi times out (~35s), or home WiFi drops for ~60s later, the board re-opens `CallFlash-Setup` (AP+STA) without wiping stored NVS credentials so you can retry or update them.
- **Out of home = no WiFi flash**: WiFi flashing is strictly local-LAN only. When the phone is away from the remembered home WiFi (or on cellular data), the Android app will not send WiFi commands.
