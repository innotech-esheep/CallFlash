# 背景監聽與來電閃燈

記住燈之後，手機在背景聽來電。鈴響時燈開始閃，接聽或掛斷後燈停。使用者可以暫時停止，下次打開 App 會再聽。滑掉多工卡片不保證服務還在。

## Sub-features

- `listen-notification`：通知列有 Ongoing 的「來電閃燈監聽中」。
- `call-flash`：真的有人打來時燈閃，接聽或掛斷後燈停。
- `pause-button`：在主畫面點「暫時停止監聽」，停住的狀態在離開畫面之前看得到。
- `pause-shade`：從通知的「暫時停止監聽」停下，在再次打開 App 之前保持停止。
- `resume-on-open`：停止之後從啟動器打開 App，監聽恢復。
- `battery-opt`：點「忽略電池優化」會進系統畫面，或提示已經忽略。
- `vendor-kill`：從最近任務滑掉後，記錄服務有沒有自己回來。

## How to get to it (user POV)

- 打開「然仔乖孫」，確認已經選過燈。
- 看通知列的「來電閃燈監聽中」。
- 用另一支電話打給這支手機，再掛斷或接聽。
- 點主畫面「暫時停止監聽」。
- 展開通知，點通知上的「暫時停止監聽」。
- 點「忽略電池優化」。
- 從最近任務把「然仔乖孫」滑掉。

## Driving it with adb

Preconditions:

- `pair-lamp` 已 `proven`，而且當時 `tvStatus` 是 `狀態：已連線`。沒有這行狀態時，`call-flash` 記 `not-driven`。
- `CALLFLASH_DISPOSABLE=1`，doctor `--require-device` 結束碼 0。
- 來電必須是打到這支手機的真實電話。不要用 `adb emu gsm call`。

**可自動化（一次性真機與 adb；不證明燈會閃，也不證明廠商殺不掉）：**

- **通知。** 服務在跑時，`dumpsys notification` 含 `來電閃燈監聽中` 與 `來電時將透過 BLE 控制閃燈`。`tvMonitorStatus` 是 `監聽：已在聽來電`。
- **主畫面暫停。** 點 `com.esheep.callflash:id/btnStop`。Toast 是 `已暫時停止；再開 App 或重開機會自動恢復`。在還沒把 App 送到背景之前，`tvMonitorStatus` 是 `監聽：已暫時停止（再開 App 或重開機會自動恢復）`，通知標題消失。
- **通知暫停。** 先讓監聽恢復（打開 App）。`adb -s "$CALLFLASH_SERIAL" shell cmd statusbar expand-notifications`。命令失敗就改由人拉開通知列，這條 adb 路徑記 `not-driven`。點通知上的「暫時停止監聽」（用 `--text-contains`，不要誤點主畫面那個 resource-id）。收合通知列後不要開 App。通知保持消失。
- **再開恢復。** `am start -W` 打開主畫面。`tvMonitorStatus` 回到 `監聽：已在聽來電` 或 `監聽：正在連燈…`，通知標題回來。
- **電池。** 點 `com.esheep.callflash:id/btnBattery`。已忽略時 toast 是 `已忽略電池優化`。否則前景變成系統的電池優化畫面。Dump 要看得到那個系統畫面。這不是廠商殺後台的證明。

**不可自動化（人、另一支電話、燈）：**

- **來電。** 另一支電話打過來，讓這支手機處於響鈴。人看著燈：燈開始閃。把看到的寫進 `$EVIDENCE/incoming-call-flash/lamp.txt`（`observed: yes` 或 `observed: no`，以及閃或沒閃）。掛斷或接聽後再看一次：燈停下。前後各留一句。
- **滑掉。** 人從最近任務滑掉「然仔乖孫」。等通知列穩定後再看通知還在不在，然後打開 App 看監聽有沒有回來。寫 `$EVIDENCE/incoming-call-flash/vendor.txt`，三行都要有：`swipe: done`、`notification_while_away: present` 或 `absent`、`reopen_restores: yes` 或 `no`。
- **證明。** UI 路徑保存前後 dump 與 PNG。`call-flash` 沒有 `lamp.txt` 就是 `not-driven`。`vendor-kill` 沒有三行 `vendor.txt` 就是 `not-driven`。服務被滑掉後沒回來，仍然可以是 `proven`，只要三行據實寫；產品不保證廠商不會清掉。

## Gotchas

- 主畫面與通知動作的文字都是「暫時停止監聽」。主畫面用 resource-id。通知展開時用文字，並確認點到的不是主畫面按鈕。
- 暫停之後只要 Activity 再次 `onResume`（Home 再回來也算），監聽會自己恢復。要看「停住」就在恢復之前截圖。
- 「忽略電池優化」只打開系統請求。榮耀／黑鯊還要在廠商設定裡允許自啟動與不限制電池。那些畫面不在這個 App 裡，沒有走到就不能寫已設定。
- 響鈴中的閃燈與停止要以人看到的燈為準。logcat 出現寫入成功不夠。
- CI 與沒有這盞燈的環境不能把 `call-flash` 或 `vendor-kill` 標成 `proven`。
