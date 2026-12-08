# Changelog

倉庫裡原本沒有 CHANGELOG，GitHub Releases 也是空的。下面是從 `android/README.md` 移出的 Android 版本變更紀錄。

目前的背景重連間隔表以 `ReconnectBackoff.delayMs()` 為準（`CallMonitorService.nextReconnectDelayMs()` 先取延遲再把 attempt 加一）。說明見 [android/README.md](android/README.md)。1.2.3 的約 10 分鐘上限，以及 1.2.4 把 30 秒當成其後間隔，都已不再使用。

## 1.2.5

背景空閒重連在前 20 次之後改為每 15 分鐘，減少手機出街、燈留在家時的耗電。1.2.4 的 GATT close、主動斷線後再 close、測試閃燈走服務、寫入失敗重連都保留。

- 空閒重連（`reconnectAttempt` 從 0 起算，先取間隔再加一）：第 1–3 次 3 秒、第 4–10 次 5 秒、第 11–20 次 30 秒，第 20 次之後 `15 * 60 * 1000` 毫秒。
- 響鈴中若還沒連上，仍立刻試連，連上後補閃；打開 App、`startIfWanted`、`connectSaved` 也仍立刻試連，不等 15 分鐘。
- versionCode `8` / versionName `1.2.5`。韌體未改。

## 1.2.4

斷線後來電不閃、必須重開 App 的修復（不需重刷 ESP32）：

- 斷線、連線失敗、服務探索失敗都會 `close()` GATT 並通知服務重連（避免 status 133 把客戶端卡住）。
- 主動斷線改為先 `disconnect()`、等 `STATE_DISCONNECTED`（最多約 2 秒）再 `close()`。
- 只有背景服務會連已記住的燈。「測試閃燈」改交服務，畫面不再對同一 MAC `connectGatt`。
- 響鈴中若剛好連上會補送開始閃；每 10 秒重送時若未連線會先重連；寫入失敗會觸發重連。
- 重連間隔維持前段 3 秒／5 秒，其後為 30 秒（1.2.4 不再拉到 10 分鐘；最終上限改見 1.2.5）。

## 1.2.3

- 顯示名：然仔乖孫；versionCode 6 / versionName 1.2.3
- BLE 斷線指數退避重連（密集約 1 分鐘後拉長至最多約 10 分）
- Android 15／榮耀 MagicOS：強制 APK v1+v2+v3 簽名，緩解「解析包時出現問題」
- 前景服務維持 `connectedDevice`（Android 14+ FGS 類型）
