# 下載防止休眠中斷：前景服務設計

日期：2026-12-21
規模：小型變更（short design）

## 目的與原因

下載單章節但頁數很多（100～200+ 頁）的漫畫時，下載時間會超過螢幕自動關閉的時間。目前下載在 `DlActivity` 的一般 `Thread` 中執行，沒有 Service、WakeLock 或通知；螢幕關閉後程序變成背景程序，CPU 休眠或省電限制會讓下載執行緒停住、連線逾時失敗。若程序被省電機制殺掉，`DlActivity.comicName`／`json` 是 static 變數，之後從最近使用清單回來會變成空白頁，看起來像下載被清空；其實 `download-checkpoints` 內已逐頁保存進度，只要狀態還在就能續傳。

## 目標

- 螢幕關閉或按 Home 進入背景時，下載仍可持續進行。
- 使用者可從常駐通知看到下載進度，並點通知回到 App。
- 程序真的被系統殺掉後，重開下載頁能恢復漫畫資訊，重新接上既有 checkpoint 續傳。

## 非目標

- 不把下載迴圈搬進 Service；按返回離開下載頁仍照現有行為暫停（保留 checkpoint）。
- 不做 UIDT、WorkManager、DownloadManager 或通知上的暫停按鈕。
- 不改小說下載流程，不改下載 URL/圖片抓取/防護延遲邏輯。
- 不主動要求使用者把 App 加入電池最佳化白名單。

## 限制

- `minSdk 23`、`targetSdk 36`；既有相依 `androidx.core:core-ktx` 已足夠，不加新依賴。
- Android 13+ 顯示通知需要 `POST_NOTIFICATIONS` 執行期權限；未授權時前景服務仍可運作，但通知可能被隱藏。
- Android 14+ 前景服務必須宣告型別；下載使用 `dataSync`，需要 `FOREGROUND_SERVICE_DATA_SYNC`。
- Android 15+ `dataSync` 前景服務每 24 小時有 6 小時上限，需實作 `Service.onTimeout()` 並停止服務。
- Android 12+ 不允許背景啟動前景服務；自動續傳只能在前景（`RESUMED`）時啟動。

## 方案比較

- **A. 前景服務（`dataSync`）＋常駐通知＋`PARTIAL_WAKE_LOCK`（已選）**
  - 前景服務避免程序被當一般背景程序殺掉；WakeLock 讓螢幕關閉時 CPU 不休眠。
  - 通知顯示漫畫名、章節與頁數進度。
  - 下載迴圈仍留在 `DlActivity`，只在開始/恢復時啟動服務，暫停/完成/離開時停止，改動最小。
- **B. 只加 Partial WakeLock**：不用權限與通知，但仍是背景程序，OEM 省電可能直接殺掉，也看不到下載狀態。
- **C. WorkManager／DownloadManager／UIDT**：官方長期方案，但 WorkManager 需新增依賴且不適合這種自訂流程；DownloadManager 無法沿用 Cookie/Referer/逐頁延遲/ZIP 打包；UIDT 需改寫下載生命週期且 Android 14 以下仍需 fallback 前景服務。成本過高，暫不採用。

## 已決定的做法

### 1. 新增 `DownloadService`（`top.fumiama.copymangaweb.service`）

- Manifest 宣告 `android:foregroundServiceType="dataSync"`、`android:exported="false"`。
- 新增權限：`FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_DATA_SYNC`、`WAKE_LOCK`、`POST_NOTIFICATIONS`。
- 使用現有 `androidx.core` 的 `NotificationCompat` 建立低重要性通知頻道「下載進度」，通知為常駐、`setOnlyAlertOnce(true)`、顯示頁數進度；點擊用 launcher intent 把 App 帶回前景。
- 啟動時立即呼叫 `startForeground`（API 29+ 傳 `FOREGROUND_SERVICE_TYPE_DATA_SYNC`），取得不計數的 `PARTIAL_WAKE_LOCK`（tag `copymanga:download`，逾時上限 6 小時）；`onDestroy` 釋放 WakeLock 並移除通知。
- 實作 `onTimeout(startId, fgsType)`：呼叫 `stopSelf()`。
- 提供啟動／更新進度／停止的靜態輔助函式，避免從背景 Activity 再呼叫 `startService` 更新。`START_NOT_STICKY`：程序被殺後不自動重啟，靠下次開頁 checkpoint 續傳。

### 2. `DlActivity` 整合

- 使用者按下載（`toggleDownload` 進入下載分支）或恢復待續章節（`applyPendingDownloads`）時啟動服務；`fillChapters()` 失敗、暫停、下載執行緒結束、`onDestroy` 時停止服務。下載執行以 `try/finally` 確保服務一定停止，避免 WakeLock 洩漏。
- `updateProgressBar(pageNow, size)` 更新通知文字與進度（漫畫名／目前章節／頁數）；進入新章節時也更新章節名稱。
- 自動恢復下載（`applyPendingDownloads`）只在 Activity 處於 `RESUMED` 時啟動；若當時已退到背景，等 `onResume` 再恢復，避免 Android 12+ 背景啟動前景服務例外。
- Android 13+ 使用者主動按下載且尚未有通知權限時，呼叫 `requestPermissions` 詢問一次；拒絕也照常下載（前景服務仍有效，只是通知可能不顯示）。

### 3. 程序被殺後的狀態復原

- `DlActivity` 新增 Intent extra 常數（漫畫名、`json`），`onCreate` 時優先從 Intent extras 還原 static `comicName`／`json`。
- `MainActivity.onFabClicked()` 開啟 `DlActivity` 時帶入目前的 `comicName` 與 `json`；`DlListActivity.callDownloadActivity()` 改為（或同時）帶入 extras。
- 還原後 `analyzeStructure()` → `resumePendingDownloads()` 即可用既有 checkpoint 自動續傳。

## 驗證

- `testDebugUnitTest` 既有 29 項測試通過、`assembleDebug` 成功。
- `aapt dump badging` 確認新權限存在且未引入 `REQUEST_INSTALL_PACKAGES`；manifest 內有 `DownloadService` 與正確 foregroundServiceType。
- SEC2 `coder-qwen4` 唯讀審查（可選，與先前流程一致）。
- 未做：無實機，無法實測螢幕關閉整段下載與 Android 13 通知權限對話框。
