# 配對並記住燈

使用者在「然仔乖孫」裡掃描附近的燈，點一列之後，App 記住這盞燈並開始聽來電。之後再打開 App，不必重掃也看得到同一盞燈。

## Sub-features

- `pair-permissions`：電話、藍牙、通知權限到位之前，掃描與測試不會往下做。
- `pair-scan`：點「掃描設備」後，列表出現這盞燈。
- `pair-select`：點那一列後，畫面記住名稱與 MAC，並開始監聽。
- `pair-remember-relaunch`：離開再打開，已選設備還在，不必再掃描。
- `pair-boot`：手機重開並解鎖後，監聽自己回來。

## How to get to it (user POV)

- 從啟動器打開「然仔乖孫」。
- 點主畫面的「掃描設備」。
- 點設備列表裡的一列。
- 離開 App 再從啟動器打開。
- 把手機重開，解鎖後再看通知與 App。

## Driving it with adb

Preconditions:

- `SKILL.md` 的一次性空狀態已經安裝 debug APK，資料已清到尚未選燈。
- `CALLFLASH_DISPOSABLE=1`，doctor `--require-device` 結束碼 0。
- 燈已上電。列表會一直空著時，把 `pair-scan` 記成 `not-driven`，理由寫掃描不到燈。不要改韌體或常數。

**可自動化（一次性真機與 adb；不證明燈已連上）：**

- **空狀態。** 打開 App。跑 `am force-stop` 與 `am start -W`（見 `SKILL.md`）。Dump 後 `tvStatus` 是 `狀態：未連線`，`tvSelected` 是 `尚未選擇設備`，`tvMonitorStatus` 是 `監聽：請先掃描並選擇 CallFlash`，`btnStop` 的 `enabled` 是 `false`。
- **權限。** 若 dump 沒有上述 id，先處理系統權限對話框。`pm grant` 見 `SKILL.md`。未授權時再點掃描，toast 是 `請先允許權限`。
- **藍牙。** 藍牙關著時點 `com.esheep.callflash:id/btnScan`，toast 是 `請先開啟藍牙`。打開藍牙後重試。不要把這個 toast 記成掃描成功。
- **掃描。** 點「掃描設備」。狀態變成 `狀態：掃描中…`。一列的形狀是 `CallFlash  [AA:BB:CC:DD:EE:FF]  -70dBm`：廣播名、兩個空格、方括號裡的 MAC、兩個空格、數字、`dBm`。名稱與數字以該次掃描為準。用 `--text-contains` 鎖定方括號裡那組 MAC，而且只能命中一列。掃描狀態自己會結束，列會留到下一次點「掃描設備」。
- **點選。** 點那一列。Toast 以 `已記住 ` 開頭、以 `，正在自動連燈並監聽` 結尾，中間是該列的名稱。`tvSelected` 以 `已選設備：` 開頭，並含同一組名稱與 MAC。`btnStop` 的 `enabled` 變成 `true`。`tvMonitorStatus` 變成 `監聽：已在聽來電` 或 `監聽：正在連燈…`。
- **再打開。** `am force-stop` 後再 `am start -W`。不要點掃描。`tvSelected` 仍含剛才那一列的名稱與 MAC。
- **開機紀錄。** 只在一次性手機上執行 `adb -s "$CALLFLASH_SERIAL" reboot`。解鎖之後，logcat 的 `BootReceiver` 出現 `started CallMonitorService after boot`，通知 `來電閃燈監聽中` 回來，`tvSelected` 仍是同一盞燈。`adb wait-for-device` 本身不是這條的通過條件。

**不可自動化（人與燈）：**

- **人解鎖。** 開機後若停在鎖屏，由人解鎖。不要猜 PIN。
- **連上。** 人確認點到的就是這盞已上電的燈。手機 `tvStatus` 變成 `狀態：已連線`，通知標題是 `來電閃燈監聽中`。連上時燈不一定會亮；不要把「燈沒閃」記成連線失敗。Toast 與「已選設備」只證明記住。
- **證明。** 保存點選前、點選後、再打開後的 dump 與 PNG 到 `$EVIDENCE/pair-lamp/`。`result.txt` 的 `entry` 寫實際走的進入點，例如 `scan-button`。`pair-select` 的記住可以靠再打開後的 `tvSelected` 標 `proven`。`狀態：已連線` 沒有出現時，連線這一段維持 `not-driven`。沒有人看過這盞燈，就不要為連線寫 `lamp.txt` 的 `observed: yes`。

## Gotchas

- 畫面上沒有「開始監聽來電」按鈕。點選一列就會開始聽。字串資源裡有這句，不代表畫面上有這個鈕。
- `監聽：已在聽來電` 只表示服務在跑。燈連上要看 `狀態：已連線`。
- 列表只顯示名稱含 `BleConstants.DEVICE_NAME` 的廣播。空列表是前提沒滿足，不是通過。
- `adb wait-for-device` 不是開機完成。鎖屏時可能還沒讀到已記住的燈。先解鎖再看通知。
- 模擬器與純 JVM 不能證明這盞燈被記住後真的連上。
- `pm clear` 會忘掉燈。沒有 `CALLFLASH_ALLOW_CLEAR=1` 不要清。
