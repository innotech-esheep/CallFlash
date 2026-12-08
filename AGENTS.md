# CallFlash 代理人邊界

步驟在 [`.cursor/skills/verify-callflash/SKILL.md`](.cursor/skills/verify-callflash/SKILL.md)。功能對照在 [`.cursor/skills/verify-callflash/features/README.md`](.cursor/skills/verify-callflash/features/README.md)。這裡只留無法寫進 skill 或測試的邊界。

- 協定數值以代碼常數為準：`android/app/src/main/java/com/esheep/callflash/BleConstants.kt` 與 `firmware/CallFlash/CallFlash.ino`。`docs/PROTOCOL.md` 只指向這些常數。不要在文件、skill 或 PR 裡重抄完整對照表。
- 沒有真機與 ESP32 燈的結果，不能寫成來電閃燈、BLE 連線或廠商殺後台已驗證。建置 APK、讀代碼、模擬器、純 JVM 都不算。
- 不要動已停產品線以外的範圍。本倉庫只維護然仔乖孫／CallFlash（`android/` 與 `firmware/CallFlash/`）。不要改產品行為來湊驗證，不要基於 `feature/home-wifi` 或 PR #5 開工，不要合併該 PR。
- 開 PR 保持 draft。不要自行 merge，不要設 auto-merge。
- 不要寫入密碼、token 或 keystore。不要把 `android/local.properties` 或 APK 提交進版本庫。
