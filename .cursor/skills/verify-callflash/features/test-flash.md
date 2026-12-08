# 測試閃燈

使用者點「測試閃燈」，確認這盞燈會亮一下再停。還沒選燈時，App 只提示要先選設備，燈不會動。

## Sub-features

- `test-needs-device`：尚未選燈時點測試，出現提示，燈不閃。
- `test-flash-lamp`：已選燈時點測試，燈短閃後停下。

## How to get to it (user POV)

- 打開「然仔乖孫」。
- 點主畫面的「測試閃燈」。沒有第二個入口，通知裡沒有測試動作。

## Driving it with adb

Preconditions:

- doctor `--require-device` 結束碼 0，`CALLFLASH_DISPOSABLE=1`。
- `test-needs-device` 從空狀態開始：`tvSelected` 是 `尚未選擇設備`。
- `test-flash-lamp` 要先走完 `pair-lamp` 的點選，而且開始時 `狀態：已連線`。燈沒連上就記 `not-driven`，理由寫尚未連上。

**可自動化（一次性真機與 adb；不證明燈亮或沒亮）：**

- **未選燈的畫面。** 點 `com.esheep.callflash:id/btnTest`。Toast 是 `請先選擇設備`。`tvSelected` 仍是 `尚未選擇設備`。
- **短閃的畫面。** 在已連上的主畫面點同一個按鈕。Toast 是 `測試閃燈 2 秒…`。留下點之前與 toast 出現後的 dump 或 PNG。

**不可自動化（人與燈）：**

- **未選燈時燈不動。** 人看著燈。`lamp.txt` 寫 `observed: yes` 與「未選燈，燈沒有閃」。沒看著燈則 `test-needs-device` 維持 `not-driven`。
- **短閃。** Toast 出現當下燈可能還沒亮。等燈亮起再滅掉，把順序寫進 `$EVIDENCE/test-flash/lamp.txt`。預期是亮起然後停下。`observed: no` 或檔案不存在都是 `not-driven`。
- **證明。** `result.txt` 的 `entry` 是 `test-button`。未選燈與短閃分開各寫一塊，不要用其中一次蓋過另一次。

## Gotchas

- Toast `測試閃燈 2 秒…` 在連上燈之前就會出現。它不證明燈亮過。
- 畫面這個按鈕不會自己對燈再開一條連線。燈沒連上時，測試是交給已經在聽的那個服務。不要另用一個 BLE 程式對同一盞燈連線。
- 若此時電話正在響，短閃測試不會把來電閃燈提前停掉。那種狀態不要拿來當 `test-flash-lamp` 的證明，改記 `not-driven`，理由寫響鈴中。
- 省略號是 `…`。用三個句點去對 toast 會對不到。
- 模擬器按得到這個按鈕，仍然不能把 `test-flash-lamp` 標成 `proven`。
