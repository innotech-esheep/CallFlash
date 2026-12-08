---
name: verify-callflash
description: "Drive 然仔乖孫／CallFlash (Android companion plus a XIAO ESP32-C3 BLE lamp) and record only what a debug APK build or a real phone can prove. Use before claiming pairing, incoming-call flash, test flash, background reconnect, or sideload update works."
---

# Verify CallFlash

表面是 Android App「然仔乖孫」（套件 `com.esheep.callflash`）加上一盞已燒錄本倉庫韌體的 XIAO ESP32-C3 燈。沒有網頁，也沒有 CLI。地圖在 `features/`。App 行為有變時用 `/maintain-verification-skill` 更新這份 skill，不要另寫一套散文步驟。

來電閃燈、BLE 連線、廠商殺後台只能用真機加那盞燈證明。CI、沒有真機的環境、模擬器、純 JVM 都不能覆蓋這三條。不要把 `adb emu gsm call`、模擬器藍牙或單元測試寫成已證明。

協定廣播名、UUID、開始／停止命令與重送間隔只讀 `BleConstants.kt` 與 `firmware/CallFlash/CallFlash.ino`。這裡不列對照表。常數與畫面上的字不一致時，以常數決定燈認不認，以畫面字決定使用者看到什麼。

## Launch

從倉庫根目錄。這次驗證沒有長駐伺服器。Launch 是做出可用的 debug APK；真機步驟在那之後才算開始。

```bash
export CALLFLASH_RUN_ID="${CALLFLASH_RUN_ID:-$(date +%Y%m%d%H%M%S)}"
export SCRATCH="/tmp/callflash-verify-$CALLFLASH_RUN_ID"
export EVIDENCE="/tmp/callflash-verify-proof/$CALLFLASH_RUN_ID"
mkdir -p "$SCRATCH" "$EVIDENCE"
git rev-parse HEAD | tee "$EVIDENCE/git-head.txt"
```

Doctor 若印出 `build_blockers: gradlew_not_executable`，而且這是唯一的建置阻礙，才執行 `chmod +x android/gradlew`，然後重跑 doctor。不要把這個模式變更提交。還有其他阻礙時，chmod 不會讓建置變成就緒。

`android/local.properties` 不在版本庫。只有在檔案尚不存在，而且 `ANDROID_HOME` 或 `ANDROID_SDK_ROOT` 底下已有 `platforms/android-<compileSdk>` 時，才寫入 `sdk.dir`。寫入後留下記號，Cleanup 只刪這次建立的檔：

```bash
if [[ ! -f android/local.properties ]]; then
  sdk_dir="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
  compile_sdk=$(grep -E '^[[:space:]]*compileSdk[[:space:]]*=' android/app/build.gradle.kts | head -n 1 | grep -oE '[0-9]+' | head -n 1)
  if [[ -n "$sdk_dir" && -d "$sdk_dir/platforms/android-$compile_sdk" ]]; then
    printf 'sdk.dir=%s\n' "$sdk_dir" > android/local.properties
    echo created > "$SCRATCH/created-local.properties"
  fi
fi
```

然後：

```bash
.cursor/skills/verify-callflash/scripts/doctor.sh > "$EVIDENCE/doctor.txt"
doctor_exit=$?
echo "doctor_exit:$doctor_exit" >> "$EVIDENCE/doctor.txt"
```

`build_verdict: ready`（doctor 結束碼 0）才建置。被擋住時把 doctor 輸出留在證據目錄，不要執行 Gradle，也不要寫「建置成功」。

就緒的建置命令與 [android/README.md](../../../android/README.md) 相同。用子殼層，避免之後的命令跑在 `android/` 裡：

```bash
( cd android && ./gradlew :app:assembleDebug ) > "$EVIDENCE/assembleDebug.log" 2>&1
gradle_exit=$?
echo "gradle_exit:$gradle_exit" >> "$EVIDENCE/assembleDebug.log"
test "$gradle_exit" -eq 0
test -s android/app/build/outputs/apk/debug/app-debug.apk
wc -c android/app/build/outputs/apk/debug/app-debug.apk | tee "$EVIDENCE/apk-bytes.txt"
```

就緒的意思是：Gradle 結束碼 0，而且 `android/app/build/outputs/apk/debug/app-debug.apk` 大小大於 0。倉庫裡沒有現成 APK。舊的 APK 不能當成這次樹的產物；每次要宣稱建置時都重跑上面的命令。

有 `aapt` 時把套件名與版本抄進證據。沒有就在 `apk-bytes.txt` 加一行 `badging: not-run`，不要手填版本。

```bash
aapt_bin=$(find "$sdk_dir/build-tools" -path '*/aapt' -type f | sort | tail -n 1)
if [[ -n "${aapt_bin:-}" ]]; then
  "$aapt_bin" dump badging android/app/build/outputs/apk/debug/app-debug.apk | head -n 5 | tee "$EVIDENCE/badging.txt"
else
  echo "badging: not-run" | tee -a "$EVIDENCE/apk-bytes.txt"
fi
```

`badging.txt` 必須含 `name='com.esheep.callflash'`。versionCode／versionName 必須與 `android/app/build.gradle.kts` 裡現在的 `versionCode`、`versionName` 相同。

Gradle 可能留下 daemon。不要執行 `./gradlew --stop`，也不要依程序名稱殺 Java。這次 launch 在 Gradle 結束時就結束。

真機尚未接上時，launch 到 APK 為止。不要改用模擬器充當已啟動的 App。

## Doctor

任何看起來不對勁的時候先跑 doctor。它只讀環境，不建置、不安裝、不連燈。

```bash
.cursor/skills/verify-callflash/scripts/doctor.sh
.cursor/skills/verify-callflash/scripts/doctor.sh --require-device
```

從倉庫根目錄執行。結束碼：

- `0`：要的門檻過了。不加 `--require-device` 時，只要 `build_verdict: ready`。加上時，建置與 `device_verdict: ready` 都要過。
- `2`：不能建置。看 `build_blockers`。`bad_root` 表示腳本沒有站在含 `android/settings.gradle.kts` 的倉庫根目錄。
- `3`：建置可以，但 `--require-device` 沒有可驅動的一次性手機。
- `1`：參數錯誤。

`build_blockers` 裡的 `jdk` 表示沒有 JDK 17 或更新。README 寫 JDK 17；17 與 21 都算 `java_ok: yes`。`android_sdk_platform` 表示找不到 `platforms/android-<compileSdk>`（`compileSdk` 讀自 `android/app/build.gradle.kts`）。`gradlew_not_executable` 表示 `android/gradlew` 不能直接執行。

`device_verdict: ready` 要同時滿足：`adb` 存在、`CALLFLASH_SERIAL` 已設、`CALLFLASH_DISPOSABLE=1`、`adb -s "$CALLFLASH_SERIAL" get-state` 印出 `device`。序列號沒設時，即使只接了一支手機也不要選它。`unauthorized`、`offline`、多支裝置都不是 ready。

Doctor 的 `gradle_version_lines` 只是原始檔內容。它不證明 APK 已產出，也不證明燈或來電。`ble_call_vendor_proof: not-covered-by-doctor` 永遠是這一行。

## Drive

先讀 `features/README.md`，再打開要驗證的那一個功能檔。沒有通過 `--require-device` 就不要下 `adb`。

同一支手機就是同一個實例。套件名只有 `com.esheep.callflash`，偏好在 App 私有儲存，沒有第二個資料目錄。兩次驗證不能共用 `CALLFLASH_SERIAL`。不要對使用者日常那支手機安裝、清除資料、強制停止或重開。

一次性空狀態：

```bash
test "$CALLFLASH_DISPOSABLE" = 1
if adb -s "$CALLFLASH_SERIAL" shell pm path com.esheep.callflash >/dev/null 2>&1; then
  test "$CALLFLASH_ALLOW_CLEAR" = 1
  adb -s "$CALLFLASH_SERIAL" shell pm clear com.esheep.callflash
fi
adb -s "$CALLFLASH_SERIAL" install -r android/app/build/outputs/apk/debug/app-debug.apk
```

`pm clear` 會忘掉已記住的燈。兩個旗標不是 `1` 時，手機上已經有這個套件就停，把功能記成 `not-driven`，理由寫已安裝且未允許清除。

執行時期權限。某一條 `pm grant` 失敗就改走畫面上的系統對話框，不要把失敗當成已授權。Android 12 以下沒有 `BLUETOOTH_SCAN`／`BLUETOOTH_CONNECT`，改授 `ACCESS_FINE_LOCATION`。`POST_NOTIFICATIONS` 從 Android 13 才有。

```bash
adb -s "$CALLFLASH_SERIAL" shell pm grant com.esheep.callflash android.permission.READ_PHONE_STATE
adb -s "$CALLFLASH_SERIAL" shell pm grant com.esheep.callflash android.permission.BLUETOOTH_SCAN
adb -s "$CALLFLASH_SERIAL" shell pm grant com.esheep.callflash android.permission.BLUETOOTH_CONNECT
adb -s "$CALLFLASH_SERIAL" shell pm grant com.esheep.callflash android.permission.POST_NOTIFICATIONS
```

使用者路徑是系統對話框「請授予電話／藍牙／通知權限」。兩條路徑都要在功能檔裡標明自己走的是哪一條。

打開 App，並等啟動完成。冷啟動（更新檢查在 `onCreate`）要先 force-stop。只在 `CALLFLASH_DISPOSABLE=1` 時 force-stop。

```bash
adb -s "$CALLFLASH_SERIAL" shell am force-stop com.esheep.callflash
adb -s "$CALLFLASH_SERIAL" shell am start -W -n com.esheep.callflash/.MainActivity
```

`am start -W` 的輸出要有 `Status: ok`。喚醒螢幕，但不要猜解鎖 PIN：

```bash
adb -s "$CALLFLASH_SERIAL" shell input keyevent KEYCODE_WAKEUP
```

抓畫面。`FEATURE` 是功能檔名，不含 `.md`。這段以 `pair-lamp` 為例；換功能時只改這個變數。

```bash
export FEATURE=pair-lamp
mkdir -p "$EVIDENCE/$FEATURE"
adb -s "$CALLFLASH_SERIAL" shell uiautomator dump /data/local/tmp/callflash-ui.xml
adb -s "$CALLFLASH_SERIAL" pull /data/local/tmp/callflash-ui.xml "$EVIDENCE/$FEATURE/ui.xml"
adb -s "$CALLFLASH_SERIAL" exec-out screencap -p > "$EVIDENCE/$FEATURE/screen.png"
python3 -c 'import pathlib,sys; b=pathlib.Path(sys.argv[1]).read_bytes(); assert b.startswith(b"\x89PNG")' "$EVIDENCE/$FEATURE/screen.png"
```

dump 裡沒有 `com.esheep.callflash` 就停。那是鎖屏、權限對話框或前景不是這個 App。把結果寫成 `not-driven`，不要點擊。

控制項用 resource-id，不用座標表：

| 控制 | resource-id | 文字 |
| --- | --- | --- |
| 狀態 | `com.esheep.callflash:id/tvStatus` | 見各功能 |
| 已選燈 | `com.esheep.callflash:id/tvSelected` | 見各功能 |
| 監聽 | `com.esheep.callflash:id/tvMonitorStatus` | 見各功能 |
| 掃描 | `com.esheep.callflash:id/btnScan` | `掃描設備` |
| 列表 | `com.esheep.callflash:id/listDevices` | 列是 `android:id/text1` |
| 測試 | `com.esheep.callflash:id/btnTest` | `測試閃燈` |
| 停止 | `com.esheep.callflash:id/btnStop` | `暫時停止監聽` |
| 電池 | `com.esheep.callflash:id/btnBattery` | `忽略電池優化` |

點擊與讀字：

```bash
read -r CX CY < <(python3 .cursor/skills/verify-callflash/scripts/ui-bounds.py center --xml "$EVIDENCE/$FEATURE/ui.xml" --resource-id com.esheep.callflash:id/btnScan)
adb -s "$CALLFLASH_SERIAL" shell input tap "$CX" "$CY"
python3 .cursor/skills/verify-callflash/scripts/ui-bounds.py text --xml "$EVIDENCE/$FEATURE/ui.xml" --resource-id com.esheep.callflash:id/tvStatus
python3 .cursor/skills/verify-callflash/scripts/ui-bounds.py attr --xml "$EVIDENCE/$FEATURE/ui.xml" --resource-id com.esheep.callflash:id/btnStop --name enabled
```

列表一列沒有專用 id。用畫面上的整段文字鎖定，而且必須只命中一列：

```bash
python3 .cursor/skills/verify-callflash/scripts/ui-bounds.py center --xml "$EVIDENCE/$FEATURE/ui.xml" --text-contains "[AA:BB:CC:DD:EE:FF]"
```

比對是區分大小寫。`matches=` 不是 1 就不要點。Toast 不一定進得了 dump。Dump 裡沒有那句話，就把該步記 `not-driven`，不要把程式裡的字串抄進證據充當已經看到。

通知與 log 是手機側旁證，不是燈亮了的證明：

```bash
adb -s "$CALLFLASH_SERIAL" shell dumpsys notification --noredact > "$EVIDENCE/$FEATURE/notification.txt" || true
adb -s "$CALLFLASH_SERIAL" logcat -d -t 400 -s CallMonitorService:D UpdateChecker:D BootReceiver:D > "$EVIDENCE/$FEATURE/logcat.txt"
```

`--noredact` 失敗時，改跑不帶該旗標的 `dumpsys notification`，在 `result.txt` 寫用了哪一種。檔案裡只有錯誤訊息時，不要把它解釋成「沒有通知」。

每個功能結束都寫 `$EVIDENCE/$FEATURE/result.txt`：

```text
feature: pair-lamp
entry: scan-button
result: not-driven
reason: no disposable phone
```

`result` 只使用 `proven` 或 `not-driven`。`proven` 必須同時有動作後的 UI dump 或截圖，以及該功能檔寫明的終態。缺了燈的觀察檔就仍然是 `not-driven`。

## Evidence

證據目錄是 `/tmp/callflash-verify-proof/$CALLFLASH_RUN_ID/`。Cleanup 不刪這裡。暫存是 `/tmp/callflash-verify-$CALLFLASH_RUN_ID/`。

每次證明要留下：

- 功能 id 與進入點（`result.txt`）
- 動作前與動作後的 UI dump，以及一張含「然仔乖孫」畫面的 PNG
- 有副作用時的第二個觀察：通知標題、`pm path`、或下載進 cache 的 APK
- 燈的行為：`$EVIDENCE/$FEATURE/lamp.txt`。有人看著燈，或有燈的照片 `$EVIDENCE/$FEATURE/lamp.jpg`。檔內第一行是 `observed: yes` 或 `observed: no`，後面用一句話寫燈實際做了什麼

看代碼、看 toast、看 logcat 裡的寫入成功，都不能代替 `lamp.txt`。沒有看到燈就不要寫 `observed: yes`。

模擬器、JVM、Robolectric、`adb emu gsm call` 的輸出不要放進 `proven`。把它們寫進 `reason`，`result` 維持 `not-driven`。

建置證據是 `doctor.txt`、`assembleDebug.log`、`apk-bytes.txt`，以及有跑 badging 時的 `badging.txt`。只有這些檔時，功能結果仍是 `not-driven`。

## Cleanup

刪的是這次啟動的暫存與一次性手機上的程序，不是證據，也不是使用者的日常安裝。

```bash
test -n "$CALLFLASH_RUN_ID"
export SCRATCH="/tmp/callflash-verify-$CALLFLASH_RUN_ID"
export EVIDENCE="/tmp/callflash-verify-proof/$CALLFLASH_RUN_ID"
if [[ -f "$SCRATCH/created-local.properties" ]]; then
  rm -f android/local.properties
fi
if [[ "${CALLFLASH_DISPOSABLE:-}" == 1 && -n "${CALLFLASH_SERIAL:-}" ]]; then
  adb -s "$CALLFLASH_SERIAL" shell am force-stop com.esheep.callflash || true
fi
if [[ "${CALLFLASH_UNINSTALL:-}" == 1 && "${CALLFLASH_DISPOSABLE:-}" == 1 && -n "${CALLFLASH_SERIAL:-}" ]]; then
  adb -s "$CALLFLASH_SERIAL" uninstall com.esheep.callflash || true
fi
rm -rf "$SCRATCH"
test -d "$EVIDENCE"
```

預設不安裝解除、不 `pm clear`、不 `gradlew --stop`、不依名稱殺程序。`CALLFLASH_RUN_ID` 是空的時候不要執行上面的 `rm`。Gradle 若被放到背景，只殺 `$SCRATCH/gradle.pid` 裡記下的那一個 PID。

清完之後確認 `$EVIDENCE/doctor.txt` 還在。證據被刪掉的 cleanup 是失敗的。

## Helpers

兩個腳本都在倉庫裡，從倉庫根目錄呼叫。

```bash
.cursor/skills/verify-callflash/scripts/doctor.sh
.cursor/skills/verify-callflash/scripts/doctor.sh --require-device
export FEATURE=pair-lamp
python3 .cursor/skills/verify-callflash/scripts/ui-bounds.py center --xml "$EVIDENCE/$FEATURE/ui.xml" --resource-id com.esheep.callflash:id/btnScan
python3 .cursor/skills/verify-callflash/scripts/ui-bounds.py text --xml "$EVIDENCE/$FEATURE/ui.xml" --resource-id com.esheep.callflash:id/tvStatus
python3 .cursor/skills/verify-callflash/scripts/ui-bounds.py attr --xml "$EVIDENCE/$FEATURE/ui.xml" --resource-id com.esheep.callflash:id/btnStop --name enabled
python3 .cursor/skills/verify-callflash/scripts/ui-bounds.py center --xml "$EVIDENCE/$FEATURE/ui.xml" --text-contains "要點的那一列全文裡的 MAC"
```

`doctor.sh` 的欄位與結束碼見 Doctor。`ui-bounds.py` 只讀本機 XML：`center` 在標準輸出印 `x y`，`text` 印 `text` 屬性，`attr` 印 `--name` 指定的屬性。正好一個節點才結束碼 0；零個或多個是結束碼 2，並在標準錯誤印 `matches=N`。它不連手機。用一份假 XML 跑過解析器，也不算 App 已驗證。
