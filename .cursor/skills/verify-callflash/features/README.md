# 然仔乖孫驗證地圖

這份目錄是然仔乖孫／CallFlash 使用者可見行為的驗證來源。先讀這裡，再照單一個功能檔驅動。步驟骨架在上一層的 `SKILL.md`。

## Baseline preconditions

- 倉庫根目錄執行 `SKILL.md` 的 Launch。`build_verdict: ready` 之後才有 `android/app/build/outputs/apk/debug/app-debug.apk`。
- 真機旅程要 `CALLFLASH_DISPOSABLE=1` 與 `CALLFLASH_SERIAL`。Doctor 加 `--require-device` 必須結束碼 0。
- 空狀態是這次安裝、而且尚未記住燈。手機上已有 `com.esheep.callflash` 時，要 `CALLFLASH_ALLOW_CLEAR=1` 才可以 `pm clear`。
- 燈是已上電、正在廣播的 XIAO ESP32-C3，韌體為本倉庫 `firmware/CallFlash`。燒錄不在這份地圖裡；要燒錄就停，改看 `firmware/README.md`。
- 不要驅動不是這次驗證啟動的那支手機。

## Driving conventions

- 每個配方從自己的 Preconditions 開始。沒寫可以沿用上一份資料時，就回到空狀態。
- 按鈕用 `com.esheep.callflash:id/…`。列表列用畫面上的文字鎖定，因為列的 id 都是 `android:id/text1`。
- 命令照字面執行。畫面字裡的省略號是 `…`（U+2026），不是三個句點。
- 手機 UI 用 `adb` 與 `scripts/ui-bounds.py`。燈的亮滅寫進 `lamp.txt`，不要用 logcat 代替。
- 可以自動化的步驟與必須人看著燈的步驟都寫在同一個 `Driving it with adb` 裡，用粗體標開。
- Cleanup 不刪 `/tmp/callflash-verify-proof/$CALLFLASH_RUN_ID/`。

## Proof and skip reporting

- 同時留下動作與動作之後的狀態，不要只留最後一張圖。
- UI 證明是 dump 加上一張看得到「然仔乖孫」的 PNG。
- 燈的證明是 `lamp.txt` 第一行 `observed: yes` 或 `observed: no`，並寫出燈做了什麼。沒有人看到燈，就不要寫 `observed: yes`。
- 每個功能寫 `$EVIDENCE/$FEATURE/result.txt`。`FEATURE` 是檔名去掉 `.md`，例如 `pair-lamp`。檔內有 `feature`、`entry`、`result`（`proven` 或 `not-driven`），未證明時還有 `reason`。
- 走不到的進入點寫下試過的命令與缺的前提。不要把另一條路徑的成功算成這條已驗證。
- 只有 `doctor.txt` 與 APK 時，所有功能都是 `not-driven`。

## Feature entry contract

每個功能檔以 H1 開頭，接著一段使用者看得到的行為，然後固定四個 H2，順序如下。

1. `Sub-features`：短 id，一行一個行為。
2. `How to get to it (user POV)`：每個使用者進入點。
3. `Driving it with adb`：以 `Preconditions:` 開頭。每個項目把使用者動作、命令、看得到的結果放在一起。
4. `Gotchas`：會讓這次驗證作廢的陷阱。

實作細節留在程式裡。這裡只寫使用者路徑、穩定控制項、必要狀態、命令與看得到的證明。

## Features

- [配對並記住燈](./pair-lamp.md)：授權、掃描、點選、重開 App 仍記得、開機後再聽。
- [背景監聽與來電閃燈](./incoming-call-flash.md)：常駐通知、真的來電與掛斷、暫時停止、再開恢復、電池優化、從多工畫面滑掉。
- [測試閃燈](./test-flash.md)：未選燈時的提示，以及選了燈之後短閃再停。
- [背景重連](./background-reconnect.md)：燈斷電再上電、打開 App 立刻再試、暫停時不再自動連。
- [側載更新檢查](./sideload-update.md)：沒有較新版本時安靜、有新版本時的對話框與系統安裝畫面。
