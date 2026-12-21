# 下載防止休眠中斷 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 漫畫下載時以 `dataSync` 前景服務＋常駐通知＋Partial WakeLock 避免螢幕關閉被省電中斷，並在程序被殺後靠 Intent extras 恢復下載頁狀態與 checkpoint 續傳。

**Architecture:** 新增 `DownloadService` 只負責前景服務生命週期、通知、WakeLock；下載迴圈仍留在 `DlActivity`，由它在開始／恢復時啟動服務、在進度更新時更新通知、在暫停／完成／`onDestroy` 時停止服務。`comicName`／`json` 從啟動端以 Intent extras 傳入，`DlActivity.onCreate` 還原。

**Tech Stack:** Kotlin、Android SDK 36（minSdk 23）、既有 `androidx.core:core-ktx`（NotificationCompat／ContextCompat／ServiceCompat），不加新依賴。

**Spec:** `docs/superpowers/specs/2026-12-21-download-foreground-service-design.md`

## Global Constraints

- `minSdk 23`、`targetSdk 36`；不得新增第三方依賴。
- 不得加入 `REQUEST_INSTALL_PACKAGES` 或其他安裝套件權限。
- 保持既有下載／選章／checkpoint／防護延遲行為不變。
- 按返回離開下載頁仍會暫停下載並保留 checkpoint；按 Home／關螢幕要能持續下載。
- 下載執行以 `try/finally` 確保 `DownloadService.stop()` 一定會被呼叫。
- 使用繁體中文 UI 文字；程式風格沿用現有功能式寫法，不新增抽象層。
- 建置環境：workdir `D:\CODE\copymangaweb\source`；`$env:JAVA_HOME = "D:\CODE\copymangaweb\Toolchain\jdk\jdk-17.0.19+10"`。

## Review Focus

- **WakeLock／前景服務洩漏**：下載執行緒若拋例外，`finally` 是否仍停止服務並釋放 WakeLock。
- **背景啟動前景服務**：Android 12+ 若 Activity 不在 `RESUMED` 而自動續傳，是否被攔住，不在背景呼叫 `startForegroundService`。
- **停止後通知復活**：暫停／完成後延遲送達的進度更新不得再 `notify` 出一個沒有服務支撐的通知。
- **通知權限**：Android 13+ 未授權或拒絕 `POST_NOTIFICATIONS` 時，下載與服務不得崩潰。
- **Manifest 正確性**：`DownloadService` 必須有 `foregroundServiceType="dataSync"` 與對應權限，否則 Android 14+ 啟動會崩潰。
- **狀態還原因開啟入口而異**：從 `MainActivity` 與 `DlListActivity` 啟動 `DlActivity` 都要帶到 extras，程序死後重開才能接上 checkpoint。

---

### Task 1: 新增 DownloadService 與 Manifest 權限

**Files:**
- Create: `app/src/main/java/top/fumiama/copymangaweb/service/DownloadService.kt`
- Modify: `app/src/main/AndroidManifest.xml`

**Interfaces:**
- Consumes: 無（Task 2/3 會呼叫本 Task 的 companion API）。
- Produces:
  - `DownloadService.start(context: Context, title: String, text: String, current: Int = 0, total: Int = 0)`
  - `DownloadService.update(context: Context, title: String, text: String, current: Int, total: Int)`
  - `DownloadService.stop(context: Context)`
  - Manifest service name `.service.DownloadService`、權限 `WAKE_LOCK`、`FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_DATA_SYNC`、`POST_NOTIFICATIONS`。

- [ ] **Step 1: 建立 `DownloadService.kt`**

實作 `Service`：
- `onStartCommand` 讀 intent extras（預設 title `"正在下載"`、text `"準備下載…"`、current/total 0），立即 `startForeground(NOTIFICATION_ID, buildNotification(...), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)`；API < 29 用兩參數 `startForeground`。回傳 `START_NOT_STICKY`。
- 取得 `PARTIAL_WAKE_LOCK`：`PowerManager.newWakeLock(PARTIAL_WAKE_LOCK, "copymanga:download")`，`setReferenceCounted(false)`，`acquire(6L * 60 * 60 * 1000L)`；已持有就不重複取得。
- `override fun onTimeout(startId: Int, fgsType: Int) { stopSelf() }`。
- `onDestroy` 釋放 WakeLock（`isHeld` 才 release）、用 `ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)` 移除通知，再 `super.onDestroy()`。`onBind` 回傳 `null`。
- companion 常數：`CHANNEL_ID = "download_progress"`、`NOTIFICATION_ID = 1001`、`WAKE_LOCK_TIMEOUT_MS = 6L * 60 * 60 * 1000L`、extras keys `title`/`text`/`current`/`total`。
- `start`：建立通知頻道（API 26+，`NotificationManager.getNotificationChannel` 為 null 才建立；名稱 `"下載進度"`、`IMPORTANCE_LOW`）；把 extras 放進 `Intent(context, DownloadService::class.java)`；以 `runCatching { ContextCompat.startForegroundService(context, intent) }` 啟動。
- `update`：建立頻道後以 `runCatching { NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, buildNotification(...)) }` 更新同一個 notification id。
- `stop`：先 `runCatching { NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID) }`，再 `context.stopService(Intent(context, DownloadService::class.java))`。
- `buildNotification`：`NotificationCompat.Builder(context, CHANNEL_ID)`、smallIcon `R.drawable.ic_dl`、title/text、`setOngoing(true)`、`setOnlyAlertOnce(true)`、`setCategory(NotificationCompat.CATEGORY_PROGRESS)`、`setPriority(NotificationCompat.PRIORITY_LOW)`；`total > 0` 時 `setProgress(total, current.coerceIn(0, total), false)`，否則 `setProgress(0, 0, true)`；用 `packageManager.getLaunchIntentForPackage(packageName)` 做內容 PendingIntent（`FLAG_UPDATE_CURRENT or FLAG_IMMUTABLE`），取不到就不設。

- [ ] **Step 2: 更新 Manifest**

在 `<uses-permission android:name="android.permission.INTERNET" />` 後加入：
```xml
<uses-permission android:name="android.permission.WAKE_LOCK" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE_DATA_SYNC" />
<uses-permission android:name="android.permission.POST_NOTIFICATIONS" />
```
在 `<application>` 內加入：
```xml
<service
    android:name=".service.DownloadService"
    android:exported="false"
    android:foregroundServiceType="dataSync" />
```

- [ ] **Step 3: 建置與 manifest 驗證**

執行：`$env:JAVA_HOME = "...jdk-17..."; .\gradlew.bat :app:assembleDebug`
Expected: BUILD SUCCESSFUL。
再執行 `aapt dump xmltree app\build\outputs\apk\debug\app-debug.apk AndroidManifest.xml`（或用 `aapt dump xmltree ... AndroidManifest.xml`）確認有 `DownloadService`、`foregroundServiceType` 值含 dataSync、且權限有 `WAKE_LOCK`/`FOREGROUND_SERVICE`/`FOREGROUND_SERVICE_DATA_SYNC`/`POST_NOTIFICATIONS`、沒有 `REQUEST_INSTALL_PACKAGES`。

- [ ] **Step 4: Commit**

```bash
git add app/src/main/java/top/fumiama/copymangaweb/service/DownloadService.kt app/src/main/AndroidManifest.xml
git commit -m "新增下載前景服務與必要權限"
```

---

### Task 2: DlActivity 啟動／更新／停止前景服務與權限

**Files:**
- Modify: `app/src/main/java/top/fumiama/copymangaweb/activity/DlActivity.kt`

**Interfaces:**
- Consumes: Task 1 的 `DownloadService.start/update/stop`。
- Produces: `DlActivity` 在下載生命週期內維持 `DownloadService` 執行；`private var currentChapter = ""`；Android 13+ 使用者 Tap 下載時請求 `POST_NOTIFICATIONS`。

- [ ] **Step 1: 加入 import 與欄位**

加入 imports：`android.Manifest`、`android.content.pm.PackageManager`、`android.os.Build`、`androidx.lifecycle.Lifecycle`、`top.fumiama.copymangaweb.service.DownloadService`。
加入 `private var currentChapter = ""`。
companion 加入 `private const val REQUEST_NOTIFICATION = 100`（僅 requestCode）。

- [ ] **Step 2: 在 `toggleDownload()` 按下載分支整合**

在 `canDl = true` 之後、`Thread { ... }` 之前：
- API 33+ 且 `checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED` 時呼叫 `requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATION)`。
- 呼叫 `DownloadService.start(this, "正在下載：$comicName", "準備下載…")`。
- 把原本 `Thread { ... }.start()` 內容包在 `try { ... } finally { DownloadService.stop(this) }`；`fillChapters()` 失敗分支仍維持原本狀態重設與 Toast，`finally` 只負責停服務。
- `fillChapters()` 成功時，取得 `firstChapter` 後設定 `currentChapter = firstChapter?.textOn?.toString().orEmpty()` 再 post `updateProgressBar(0, imageCount)`。

- [ ] **Step 3: 暫停、銷毀與自動續傳整合**

- `toggleDownload()` 的 `if (canDl)` 暫停分支：在 `mangaDlTools.exit = true` 後呼叫 `DownloadService.stop(this)`。
- `onDestroy()`：在既有 `wmdlt?.get()?.exit = true` 後呼叫 `DownloadService.stop(this)`。
- `resumePendingDownloads()`：在最前面既有 guard 之後加 `if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return`。
- `applyPendingDownloads(hashes)`：第一個 guard 後加 `if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return`；在設定 `canDl = true` / `mangaDlTools.exit = false` 後呼叫 `DownloadService.start(this, "正在下載：$comicName", "準備下載…")`；把下載迴圈的 Thread 包 `try { pending.forEach { ... } } finally { haveDlStarted = false; if (canDl) canDl = false; handler.sendEmptyMessage(8); setDownloadUiState(); DownloadService.stop(this) }`（移除 finally 外重複的收尾）。
- `downloadChapterPages(i)`：在設定 listener 前先 `currentChapter = i.textOn.toString()`。

- [ ] **Step 4: 進度更新通知**

在 `updateProgressBar(pageNow: Int, size: Int)` 中，`if (canDl)` 時呼叫：
`DownloadService.update(this, "正在下載：$comicName", "${currentChapter.ifBlank { comicName }} 第 $pageNow/$size 頁", pageNow, size)`。
放在 `if (size <= 0 || checkedChapter <= 0) return` 之前，確保 0/0 也會更新文字，但不影響既有進度條計算。

- [ ] **Step 5: 建置與測試**

執行：`$env:JAVA_HOME = "...jdk-17..."; .\gradlew.bat :app:testDebugUnitTest :app:assembleDebug`
Expected: BUILD SUCCESSFUL，29 項測試通過。
人工檢查（grep `DownloadService`、`try {`、`RESUMED`）：每個下載入口都有 start、每個結束路徑都有 stop、進度更新受 `canDl` 保護。

- [ ] **Step 6: Commit**

```bash
git add app/src/main/java/top/fumiama/copymangaweb/activity/DlActivity.kt
git commit -m "下載頁接入前景服務、進度通知與通知權限"
```

---

### Task 3: 程序被殺後的狀態還原 extras

**Files:**
- Modify: `app/src/main/java/top/fumiama/copymangaweb/activity/DlActivity.kt`
- Modify: `app/src/main/java/top/fumiama/copymangaweb/activity/MainActivity.kt`
- Modify: `app/src/main/java/top/fumiama/copymangaweb/activity/DlListActivity.kt`

**Interfaces:**
- Consumes: 無。
- Produces: `DlActivity.EXTRA_COMIC_NAME = "dlComicName"`、`DlActivity.EXTRA_JSON = "dlJson"`（companion public const）。

- [ ] **Step 1: `DlActivity` 讀取 extras**

companion 加入 `const val EXTRA_COMIC_NAME = "dlComicName"`、`const val EXTRA_JSON = "dlJson"`。
`onCreate` 在 `super.onCreate(savedInstanceState)` 後、建立 `mangaDlTools`／`setLayouts` 前加入：
```kotlin
intent.getStringExtra(EXTRA_COMIC_NAME)?.let { comicName = it }
intent.getStringExtra(EXTRA_JSON)?.let { json = it }
```

- [ ] **Step 2: 兩個啟動端帶入 extras**

`MainActivity.onFabClicked(v: View)`：建立 `val showDlList = mViewModel.showDlList.value == true` 與 `val intent = Intent(this, (if (showDlList) DlListActivity::class else DlActivity::class).java).putExtra("title", "我的下載")`；若 `!showDlList`，`intent.putExtra(DlActivity.EXTRA_COMIC_NAME, DlActivity.comicName).putExtra(DlActivity.EXTRA_JSON, DlActivity.json)`；再 `startActivity(intent)`。

`DlListActivity.callDownloadActivity(jsonFile: File)`：讀出 `content = jsonFile.readText()`、`name = jsonFile.parentFile?.name ?: "Null"`；保留原本設定 `DlActivity.json`／`DlActivity.comicName`；啟動 Intent 加上 `.putExtra(DlActivity.EXTRA_JSON, content).putExtra(DlActivity.EXTRA_COMIC_NAME, name)`。

- [ ] **Step 3: 建置與測試**

執行：`$env:JAVA_HOME = "...jdk-17..."; .\gradlew.bat :app:testDebugUnitTest :app:assembleDebug`
Expected: BUILD SUCCESSFUL，29 項測試通過。

- [ ] **Step 4: Commit**

```bash
git add app/src/main/java/top/fumiama/copymangaweb/activity/DlActivity.kt app/src/main/java/top/fumiama/copymangaweb/activity/MainActivity.kt app/src/main/java/top/fumiama/copymangaweb/activity/DlListActivity.kt
git commit -m "下載頁狀態改由 Intent extras 還原以支援程序重啟續傳"
```

---

### Task 4: 整體驗證與審查

**Files:**
- 無（只驗證；若審查發現問題再修正並補 commit）。

- [ ] **Step 1: 完整建置與測試**

執行：`$env:JAVA_HOME = "...jdk-17..."; .\gradlew.bat :app:testDebugUnitTest :app:assembleDebug`
Expected: BUILD SUCCESSFUL，29 項測試通過。

- [ ] **Step 2: 權限與 APK 檢查**

執行 `aapt dump badging app\build\outputs\apk\debug\app-debug.apk` 確認版本與權限清單：有 `WAKE_LOCK`、`FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_DATA_SYNC`、`POST_NOTIFICATIONS`，沒有 `REQUEST_INSTALL_PACKAGES`。
執行 `aapt dump xmltree ... AndroidManifest.xml` 確認 service `DownloadService` 的 `foregroundServiceType` 與 `exported=false`。

- [ ] **Step 3: SEC2 Qwen4 唯讀審查**

用 `subagent`（agent `coder-qwen4`）唯讀檢查本次 diff（Task 1-3 的三個 commit），要求它只看真實 bug：WakeLock 洩漏、背景啟動 FGS、停止後通知復活、通知權限未授權、Manifest 型別、extras 還原、Android 15 timeout。不在 subagent 中改檔。

- [ ] **Step 4: 修正並推送**

若審查有真實問題：修正、重跑 `testDebugUnitTest` + `assembleDebug`，補 commit。最後 `git push origin agent/beta1`，確認 `git status -sb` 乾淨。
