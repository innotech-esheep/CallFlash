# 然仔乖孫（原 CallFlash／來電閃燈）

來電時透過 BLE 控制 ESP32 閃燈的 Android 應用。

- **套件名稱**：`com.esheep.callflash`
- **適用機型**：黑鯊 4（JOYUI 13）、榮耀 Honor 90（MagicOS 9 / Android 15）及其他 Android 8.0+ 裝置
- **APK**：`android/app/build/outputs/apk/debug/app-debug.apk`（`assembleDebug` 的 debug 產物；本機建置後才有，不在版本庫內）
- **目前版本**：versionCode `8` / versionName `1.2.5`（顯示名：然仔乖孫）

## BLE 協定

廣播名稱、Service／Characteristic UUID、開始與停止命令、響鈴重送間隔都以代碼常數為準。此處不列對照表。索引見 [docs/PROTOCOL.md](../docs/PROTOCOL.md)。

- Android 常數：[`BleConstants.kt`](app/src/main/java/com/esheep/callflash/BleConstants.kt) 的 `DEVICE_NAME`、`SERVICE_UUID`、`CHAR_UUID`、`CMD_START`、`CMD_STOP`、`RESEND_INTERVAL_MS`
- 韌體常數：[`CallFlash.ino`](../firmware/CallFlash/CallFlash.ino) 的 `DEVICE_NAME`、`SVC_UUID`、`CHR_UUID`。開始／停止位元組寫在 `CmdCallbacks::onWrite`，須與 `CMD_START`／`CMD_STOP` 一致
- 何時送出：[`CallMonitorService.kt`](app/src/main/java/com/esheep/callflash/CallMonitorService.kt) 的 `onCallState`
- 如何寫入：[`BleController.kt`](app/src/main/java/com/esheep/callflash/BleController.kt) 的 `writeCommand`

## 背景重連

空閒重連間隔表在 [`ReconnectBackoff.delayMs()`](app/src/main/java/com/esheep/callflash/ReconnectBackoff.kt)。`CallMonitorService.nextReconnectDelayMs()` 先取該延遲，再把 `reconnectAttempt` 加一（從 0 起算）；連上後 `resetReconnectBackoff()` 歸零。

- 第 1–3 次（`reconnectAttempt` < 3）：3 秒（`3_000L`）
- 第 4–10 次（< 10）：5 秒（`5_000L`）
- 第 11–20 次（< 20）：30 秒（`ReconnectBackoff.RECONNECT_DELAY_30_S_MS` = `30_000L`）
- 第 20 次之後：15 分鐘（`ReconnectBackoff.IDLE_RECONNECT_DELAY_MS` = `15 * 60 * 1000` 毫秒）

響鈴、打開 App（`MainActivity` 建立畫面與回到畫面時呼叫 `startIfWanted`）、`startIfWanted`、`connectSaved` 不經 `nextReconnectDelayMs()`，會立刻試連。響鈴中若還沒連上，連上後補送開始閃。

版本沿革見 [CHANGELOG.md](../CHANGELOG.md)。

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

1. 將 `android/app/build/outputs/apk/debug/app-debug.apk` 傳到手機。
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

需 JDK 17 + Android SDK。

從專案根目錄進入 `android/` 後執行：

```bash
cd android
./gradlew :app:assembleDebug
```

Debug APK 輸出路徑：`app/build/outputs/apk/debug/app-debug.apk`（相對於 `android/`，即 `android/app/build/outputs/apk/debug/app-debug.apk`）。

## 疑難排解

- 掃描不到：確認藍牙已開、ESP32 在廣播、距離夠近。
- 測試無反應：確認已選對設備；檢查 UUID 是否與韌體一致。
- 來電不閃：確認通知仍在。斷線後服務會自己重連，不必為了閃燈重開 App。背景空閒重連是第 1–3 次 3 秒、第 4–10 次 5 秒、第 11–20 次 30 秒，第 20 次之後每 15 分鐘；響鈴或打開 App 會立刻試連。仍請關閉電池優化並開自啟動。
- 滑掉後失效：屬廠商限制；重開 App 或重開機會再自動拉起（若未按暫時停止）。
