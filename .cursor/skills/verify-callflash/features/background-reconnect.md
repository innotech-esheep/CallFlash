# 背景重連

監聽開著、燈斷線時，手機會再試著連上。燈回到廣播範圍並連上之後，畫面與通知回到已連線。使用者打開 App 時會立刻再試，不必等閒置排程。暫時停止之後，在再次打開 App 之前不會繼續自動連。

## Sub-features

- `reconnect-drop`：燈斷電或離開範圍後，通知與畫面進入重連。
- `reconnect-back`：燈恢復後回到已連線。
- `reconnect-open-app`：燈還在、連線掉了的時候打開 App，會立刻再試，而不是乾等。
- `reconnect-paused`：暫時停止後，燈電源來回切換也不會自動再連，直到再次打開 App。

## How to get to it (user POV)

- 確認通知是「來電閃燈監聽中」，而且 App 顯示已連線。
- 把燈斷電，或把它拿到藍牙範圍外。
- 再給燈上電，或把它拿回來。
- 在還沒連上時打開「然仔乖孫」。
- 先點「暫時停止監聽」，再對燈斷電、上電，最後才打開 App。

## Driving it with adb

Preconditions:

- `pair-lamp` 已 `proven`，開始時 `tvStatus` 是 `狀態：已連線`，通知標題是 `來電閃燈監聽中`。
- `CALLFLASH_DISPOSABLE=1`。人要能把燈斷電再上電。做不到就 `not-driven`，不要用程式假裝斷線。
- 間隔數字以 `CallMonitorService.nextReconnectDelayMs()` 當下的程式為準。不要把秒數抄進這份檔再拿來當預期值。

**可自動化（斷電或上電已經發生之後，用 adb 讀手機；adb 不能製造斷線）：**

- **斷線後的畫面。** `dumpsys notification` 出現 `燈斷線，正在重連…`。打開 App 時 `tvStatus` 是 `狀態：連線中…`。主畫面不會改顯示 `燈斷線，正在重連…`，那句在通知內文。
- **恢復後的畫面。** `tvStatus` 變回 `狀態：已連線`。通知內文出現 `已在聽來電（燈已連線）`。
- **打開就再試。** 通知已是重連中時 `am start -W`。打開之後進入連線中或已連線，而不是停在 `狀態：未連線`。logcat 可以留下 `CallMonitorService` 的 `schedule reconnect in` 當作旁證。比對延遲時讀 `CallMonitorService.nextReconnectDelayMs()`，不要讀這份 markdown。
- **暫停後的畫面。** 在打開 App 之前，通知不應再出現「來電閃燈監聽中」。打開 App 之後，監聽恢復，畫面進入連線中或已連線。

**不可自動化（人與燈）：**

- **斷電與上電。** 人把燈斷電，再上電，或把它拿出範圍再拿回來。不要用程式假裝斷線。
- **暫停時的電源。** 先走 `incoming-call-flash` 的通知暫停，確認 App 還在背景、通知已消失，然後才由人對燈斷電再上電。這段時間不要開 App。
- **燈。** `reconnect-back` 的 `lamp.txt` 寫燈恢復廣播後有沒有保持熄滅（這一步不是叫它閃）。沒看到燈就 `not-driven`。
- **證明。** 同一個 `$EVIDENCE/background-reconnect/result.txt` 裡連續寫四塊，`entry` 分別是 `power-off`、`power-on`、`open-app`、`paused`。UI dump 與 PNG 的檔名加上同一個 entry。不要每個子功能互相覆蓋成最後一塊。

## Gotchas

- `監聽：已在聽來電` 在服務還活著時就會顯示，即使燈已經斷線。斷線看通知內文 `燈斷線，正在重連…` 與 `tvStatus` 的 `狀態：連線中…`。
- 正常監聽中，連不上時通知是 `燈斷線，正在重連…`，不是 `連燈失敗`。
- 暫停後只要打開 App 就會再連。測「暫停不重連」時，斷電與上電的過程中不要開 App。
- 響鈴或打開 App 會立刻再試。不要用閒置時的 log 間隔來否定這兩條路徑。
- 沒有真燈的斷電與上電，就不能把這個功能標成 `proven`。
