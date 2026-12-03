# 然仔乖孫（原 CallFlash／來電閃燈）

來電時透過 BLE 控制 ESP32 閃燈的 Android 應用。

- **套件名稱**：`com.esheep.callflash`
- **適用機型**：黑鯊 4（JOYUI 13）、榮耀 Honor 90（MagicOS 9 / Android 15）及其他 Android 8.0+ 裝置
- **APK**：`artifacts/然仔乖孫-1.2.5-debug.apk`（或 `ranzi-guaisun-1.2.5-debug.apk`）
- **目前版本**：versionCode `9` / versionName `1.2.6-wifi`（開發標記，顯示名：然仔乖孫）

## BLE 協定

| 項目 | 值 |
|------|-----|
| 廣播名稱 | `CallFlash` |
| Service UUID | `0000fff0-0000-1000-8000-00805f9b34fb` |
| Characteristic UUID | `0000fff1-0000-1000-8000-00805f9b34fb` |
| 寫入 0x01 | 開始閃燈 |
| 寫入 0x00 | 停止閃燈 |
| 寫入方式 | Write Without Response（優先） |

來電狀態：`RINGING` → `0x01`；`IDLE` / `OFFHOOK` → `0x00`；響鈴期間每 10 秒可重送 `0x01`。

## 1.2.6-wifi 開發變更（家中 WiFi，保留 BLE）

在完整保留 1.2.5 藍牙（BLE）掃描、連線、15 分鐘空閒退避重連、測試閃燈與前景服務的同時，新增純區域網路家中 WiFi 兩步設定與來電閃燈：

1. **第一步（告訴燈家中 WiFi）**：板子通電後開出設定熱點 `CallFlash-Setup`（密碼 `callflash`）。在 App 的「家中 WiFi」區填寫家中 2.4 GHz WiFi 名稱與密碼，點「寫入家中 WiFi」。App 透過 `WifiNetworkSpecifier`（或手動連上設定熱點）把 HTTP 請求綁定到該 WiFi 介面，送出 `POST http://192.168.4.1/wifi`。App **不儲存、不記錄**家中 WiFi 密碼。
2. **第二步（在家尋找並記住這盞燈）**：手機連回同一家中 WiFi 後，點「尋找並記住這盞燈」。App 以 `NsdManager`（`_callflash._tcp`）及 `<hostname>.local` 找到控制板，記住固定主機名稱（`callflash-xxxx`）、家中 WiFi SSID，以及最近 IPv4 快取。
3. **出街規則（離開家不經 WiFi 閃燈）**：只有手機目前連上**同一個已記住的家中 WiFi SSID** 時，系統來電（`RINGING` / 10 秒重送 / `IDLE` / `OFFHOOK`）與測試閃燈才會把 HTTP 綁定到該 WiFi 介面送往 `:18271`。若不在家中網絡、WiFi 關閉、拿不到 SSID（`<unknown ssid>` / 缺權限）或走行動數據，一律不經 WiFi 發送、不搜尋、不重連。沒有任何雲端或行動數據觸發。
4. **權限與明文安全性**：新增 `ACCESS_WIFI_STATE`、`CHANGE_WIFI_STATE`、`ACCESS_NETWORK_STATE`、`CHANGE_NETWORK_STATE`、`NEARBY_WIFI_DEVICES` 與位置權限（Android 讀目前 WiFi SSID 所需）。全域 `usesCleartextTraffic` 維持 `false`，僅透過 `network_security_config.xml` 允許設定熱點 `192.168.4.1` 與區域 `.local` 明文，並以綁定 WiFi 介面的私有 IP Socket 呼叫區域燈具。前景服務 `startForeground` 維持 `FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE`。

## 1.2.5 變更

背景空閒重連在前 20 次之後改為每 15 分鐘，減少手機出街、燈留在家時的耗電。1.2.4 的 GATT close、主動斷線後再 close、測試閃燈走服務、寫入失敗重連都保留。

- 空閒重連（`reconnectAttempt` 從 0 起算，先取間隔再加一）：第 1–3 次 3 秒、第 4–10 次 5 秒、第 11–20 次 30 秒，第 20 次之後 `15 * 60 * 1000` 毫秒。
- 響鈴中若還沒連上，仍立刻試連，連上後補閃；打開 App、`startIfWanted`、`connectSaved` 也仍立刻試連，不等 15 分鐘。
- versionCode `8` / versionName `1.2.5`。韌體未改。

## 1.2.4 變更

斷線後來電不閃、必須重開 App 的修復（不需重刷 ESP32）：

- 斷線、連線失敗、服務探索失敗都會 `close()` GATT 並通知服務重連（避免 status 133 把客戶端卡住）。
- 主動斷線改為先 `disconnect()`、等 `STATE_DISCONNECTED`（最多約 2 秒）再 `close()`。
- 只有背景服務會連已記住的燈。「測試閃燈」改交服務，畫面不再對同一 MAC `connectGatt`。
- 響鈴中若剛好連上會補送開始閃；每 10 秒重送時若未連線會先重連；寫入失敗會觸發重連。
- 重連間隔維持前段 3 秒／5 秒，其後為 30 秒（1.2.4 不再拉到 10 分鐘；最終上限改見 1.2.5）。

## 1.2.3 變更

- 顯示名：然仔乖孫；versionCode 6 / versionName 1.2.3
- BLE 斷線指數退避重連（密集約 1 分鐘後拉長至最多約 10 分）
- Android 15／榮耀 MagicOS：強制 APK v1+v2+v3 簽名，緩解「解析包時出現問題」
- 前景服務維持 `connectedDevice`（Android 14+ FGS 類型）

## 自動連燈／自動監聽（1.1+）

- 記住上次選中的藍牙裝置（名稱與 MAC）。
- 選過設備後：開啟 App、系統拉起服務、手機重開（`BOOT_COMPLETED`）都會自動連燈並開始聽來電，不用再選、不用再按「開始監聽」。
- 前景服務 + 通知列長駐；`START_STICKY`；從最近任務滑掉時 `onTaskRemoved` 會盡量自己再拉起。
- **不保證**廠商殺後台一定能活下來（黑鯊／榮耀仍可能清掉），請關閉電池優化並開自啟動。
- 畫面以狀態顯示「已在聽／正在連燈」；「暫時停止監聽」會停到下次再開 App。

## 側載更新檢查

App 啟動時安靜讀取：

`https://esheep.net/callflash/version.json`

拿不到或沒有較新 `versionCode` 時**不彈錯、不擋監聽**。有新版時以通知／對話框提示，用戶點「下載安裝」後下載 APK 並開啟**系統安裝畫面**（不靜默覆蓋）。

### version.json 格式

```json
{
  "versionCode": 3,
  "versionName": "1.2.0",
  "apkUrl": "https://esheep.net/callflash/CallFlash.apk",
  "notes": "可選的更新說明"
}
```

| 欄位 | 必填 | 說明 |
|------|------|------|
| `versionCode` | 是 | 整數；大於本機 `versionCode` 才提示更新 |
| `versionName` | 建議 | 顯示用版本名 |
| `apkUrl` | 是 | APK 下載 HTTPS 網址 |
| `notes` | 否 | 更新說明 |

## 安裝（未知來源）

1. 將 `CallFlash-debug.apk` 傳到手機。
2. 開啟 APK → 若提示「禁止安裝未知來源應用」，允許此來源安裝。
3. 安裝完成後開啟「然仔乖孫」。

## 首次設定

1. **授予權限**：電話狀態、藍牙掃描／連線、通知（Android 13+）。
2. 確認 ESP32 韌體已上電，廣播名稱為 `CallFlash`。
3. 點 **掃描設備**，在列表中點選設備（會記住 MAC，並自動開始監聽）。
4. 點 **測試閃燈**（應閃約 2 秒後停止）。
5. 點 **忽略電池優化**，允許本 App 不受電池優化限制。
6. 狀態列會出現常駐通知「來電閃燈監聽中」。

## 榮耀 / 黑鯊電池優化（重要）

1. **電池／休眠時關閉應用活動**：將「然仔乖孫」設為允許或不限制。
2. **應用程式 → 然仔乖孫 → 電池**：選 **不限制**。
3. **自動啟動**：開啟。
4. 多任務畫面可鎖定 App 卡片（仍可能被廠商清理；程式會盡量自己回來）。
5. 保持前台服務通知不要手動清掉。

## 建置（本機）

```bash
export JAVA_HOME=/home/box/jdk/jdk-17.0.13+11
export ANDROID_HOME=/home/box/android-sdk
cd android
./gradlew :app:assembleDebug
cp app/build/outputs/apk/debug/app-debug.apk artifacts/然仔乖孫-1.2.5-debug.apk
```

## 疑難排解

- 掃描不到：確認藍牙已開、ESP32 在廣播、距離夠近。
- 測試無反應：確認已選對設備；檢查 UUID 是否與韌體一致。
- 來電不閃：確認通知仍在。1.2.4 起斷線會自己重連，不必為了閃燈重開 App。1.2.5 起背景空閒重連前 20 次仍是 3 秒／5 秒／30 秒，第 20 次之後改為每 15 分鐘；響鈴或打開 App 仍會立刻試連。仍請關閉電池優化並開自啟動。
- 滑掉後失效：屬廠商限制；重開 App 或重開機會再自動拉起（若未按暫時停止）。
