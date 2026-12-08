# 側載更新檢查

使用者打開 App 時，App 會安靜看遠端有沒有較新的 versionCode。沒有、或讀不到，畫面不報錯，監聽繼續。有較新版本時出現對話框與通知；點「下載安裝」才下載，並打開系統安裝畫面，不會自己覆蓋。

## Sub-features

- `update-classify`：讀遠端 JSON 與本機 versionCode，判斷對話框這條路徑現在走不走得到。
- `update-quiet`：遠端沒有較新版本時，冷啟動沒有「有可用更新」，監聽畫面還在。
- `update-dialog`：遠端 versionCode 較大時，對話框與通知出現。
- `update-later`：點「稍後」後對話框關閉，不出現安裝畫面。
- `update-install`：點「下載安裝」後，cache 裡有 APK，並且打開系統安裝畫面。

## How to get to it (user POV)

- 冷啟動「然仔乖孫」（程式沒有在跑時從啟動器打開）。
- 若通知「來電閃燈有更新」出現，點那則通知。
- 在對話框點「稍後」或「下載安裝」。

主畫面上沒有「檢查更新」按鈕。

## Driving it with adb

Preconditions:

- 從倉庫根目錄執行。`update-quiet`、`update-dialog`、`update-later`、`update-install` 都要 doctor `--require-device` 結束碼 0，而且 `CALLFLASH_DISPOSABLE=1`。
- 已安裝的是這次 `assembleDebug` 的 APK。用 `adb -s "$CALLFLASH_SERIAL" shell dumpsys package com.esheep.callflash` 看 versionCode，要與 `android/app/build.gradle.kts` 的 `versionCode` 相同。
- 不要改 `BleConstants.VERSION_CHECK_URL`，也不要自建一個假伺服器。遠端不夠新時，`update-dialog` 記 `not-driven`，理由寫遠端 versionCode 沒有大於已安裝版本。

**可自動化（沒有手機；只分類，不證明對話框）：**

- **分類。** 讀常數與 versionCode，再取遠端 JSON。這一段的 `result` 維持 `not-driven`：

```bash
URL=$(python3 -c '
import re, pathlib
t = pathlib.Path("android/app/src/main/java/com/esheep/callflash/BleConstants.kt").read_text()
m = re.search(r"const val VERSION_CHECK_URL = \"([^\"]+)\"", t)
if not m:
    raise SystemExit("VERSION_CHECK_URL not found")
print(m.group(1))
')
CODE=$(python3 -c '
import re, pathlib
t = pathlib.Path("android/app/build.gradle.kts").read_text()
m = re.search(r"versionCode = (\d+)", t)
if not m:
    raise SystemExit("versionCode not found")
print(m.group(1))
')
mkdir -p "$SCRATCH" "$EVIDENCE/sideload-update"
curl -fsS --max-time 20 "$URL" -o "$SCRATCH/version.json"
python3 -c '
import json, sys
info = json.load(open(sys.argv[1]))
remote = info.get("versionCode", -1)
url = info.get("apkUrl") or ""
local = int(sys.argv[2])
print("remote_versionCode", remote)
print("apkUrl_present", "yes" if str(url).strip() else "no")
print("local_versionCode", local)
if not isinstance(remote, int) or remote < 0 or not str(url).strip():
    print("dialog_entry: unreachable")
    print("reason: payload rejected")
elif remote > local:
    print("dialog_entry: reachable-if-phone")
else:
    print("dialog_entry: unreachable")
    print("reason: remote versionCode is not greater than the app versionCode")
' "$SCRATCH/version.json" "$CODE" | tee "$EVIDENCE/sideload-update/classify.txt"
```

  `curl` 結束碼不是 0 時，把結束碼寫進 `$EVIDENCE/sideload-update/curl-exit.txt`，不要製造 `classify.txt`。四個手機上的子功能都是 `not-driven`，理由寫讀取失敗。HTTP 非 2xx（包含 404）也是讀取失敗，不是「遠端沒有較新版本」。不要把讀取失敗推成「安靜跳過已在手機上驗證」。分類檔本身永遠不是 `update-dialog` 的 `proven`。

**可自動化（一次性真機與 adb）：**

- **安靜。** 僅當 `dialog_entry: unreachable` 且 reason 是遠端沒有較新版本。`am force-stop` 後 `am start -W`。Dump 裡沒有標題 `有可用更新`。`tvStatus` 或 `tvMonitorStatus` 仍在，監聽沒有被擋下。通知 dump 裡沒有 `來電閃燈有更新`。
- **有更新。** 僅當 `dialog_entry: reachable-if-phone`。同樣冷啟動。Dump 有對話框標題 `有可用更新`、按鈕 `下載安裝` 與 `稍後`，內文含 `發現新版本 v` 與 `不會靜默覆蓋`。通知標題是 `來電閃燈有更新`。
- **稍後。** 點「稍後」。對話框關閉，前景仍是「然仔乖孫」，沒有系統安裝畫面。
- **下載安裝。** 重新冷啟動讓對話框再出現，點「下載安裝」。Toast 先是 `正在下載更新…`，然後是 `請在系統畫面確認安裝`。debug 套件可讀：

```bash
adb -s "$CALLFLASH_SERIAL" exec-out run-as com.esheep.callflash ls -l cache/updates/CallFlash-update.apk
```

  接著 dump 的前景是系統安裝畫面或「未知來源」提示，不再只是 `com.esheep.callflash`。停在這個系統畫面並存 PNG。不要用 `adb install` 或 `appops` 把未知來源打開來代替這個畫面，也不要點完安裝把手機上的套件換掉，除非這次任務明確要裝上那個遠端 APK。

**不可自動化：**

- **未知來源若要人按允許。** 停在系統畫面。不要為了讓安裝完成去改系統設定。
- **證明。** 手機路徑的 `result.txt` 寫 `entry: cold-start`。`update-classify` 的結果只放 `classify.txt`，`result` 維持 `not-driven`，reason 寫 `classify is not the dialog`。

## Gotchas

- 畫面上「沒有對話框」同時符合「沒有較新版本」與「讀取失敗」。只有 logcat 出現 `update check skipped` 時，才可以另記讀取失敗這條；沒有這行就不要宣稱失敗路徑已驗證。
- 從多工切回 App 不會重新檢查。要 force-stop 再啟動。
- `adb install` 繞過系統安裝畫面。它不證明「下載安裝」。
- 遠端 JSON 的欄位不夠（沒有 versionCode 或 apkUrl）時，App 會當成沒有更新。分類腳本把這種回應當成 `payload rejected`。
- 沒有手機時，不要把 `classify.txt` 寫成側載更新已驗證。
