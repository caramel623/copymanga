# 閱讀器設定與小說閱讀增強 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 把閱讀器設定集中到獨立子頁、漫畫翻頁動畫預設關閉、小說閱讀器支援音量鍵翻頁（預設開啟）與中文直式排版選項（預設關閉）。

**Architecture:** 新增 `ReaderSettingsActivity` 承接原 `SettingsActivity` 的閱讀器 Spinner，主設定頁只留網站／下載設定與入口按鈕。`ViewMangaActivity` 修正 `noAnimation` 預設判定並移除上下滑頁覆寫。`NovelReaderActivity` 新增音量鍵處理與直式 WebView 版面，閱讀位置擴充 `scrollX` 並在 `NovelReadingStore`／`NovelDataExporter` 相容保存。

**Tech Stack:** Kotlin、Android SDK 36（minSdk 23）、既有 Android WebView + CSS `writing-mode: vertical-rl`，不加新依賴。

**Spec:** `docs/superpowers/specs/2026-12-23-reader-settings-and-novel-enhancements-design.md`

## Global Constraints

- 回覆與 UI 文字使用繁體中文；不新增第三方依賴。
- 既有 `settings.properties` key 與值保持不變；新 key 為 `novelVolTurn`（預設 `true`）與 `novelVertical`（預設 `false`）。
- 舊版閱讀紀錄與匯出 JSON 沒有 `scrollX` 時視為 0，保持相容。
- 漫畫閱讀器上下滑頁模式維持連續捲動，不因動畫設定改動而改變。
- 建置環境：workdir `D:\CODE\copymangaweb\source`；`$env:JAVA_HOME = "D:\CODE\copymangaweb\Toolchain\jdk\jdk-17.0.19+10"`。
- 建置指令：`.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug`、需要時 `:app:assembleRelease`。

## Review Focus

- **新設定頁沒有漏搬設定**：原本 `SettingsActivity` 的閱讀器 key 都要在 `ReaderSettingsActivity` 以相同預設值／選項順序寫回。
- **動畫預設值**：沒有 `noAnimation` key 時漫畫必須無動畫；存過 `false` 的使用者仍要看到滑頁動畫；上下滑頁切換不能把 `noAnimation` 改掉。
- **小說音量鍵**：`novelVolTurn` 預設開啟、設定關閉後音量鍵要回到系統媒體音量；翻頁不可超出內容上下限。
- **直式閱讀位置**：直式 WebView 的水平捲動、進度條、書籤、`onPause` 儲存與下次開啟要在同一軸；舊橫式紀錄仍可讀。
- **直式 HTML 相容**：純文字要正確 escape 並保留段落；HTML 章節/圖片需能載入，切回橫式要恢復原有 TextView 路徑。

---

### Task 1: 新增獨立閱讀器設定頁

**Files:**
- Create: `app/src/main/java/top/fumiama/copymangaweb/activity/ReaderSettingsActivity.kt`
- Create: `app/src/main/res/layout/activity_reader_settings.xml`
- Modify: `app/src/main/java/top/fumiama/copymangaweb/activity/SettingsActivity.kt`
- Modify: `app/src/main/res/layout/activity_settings.xml`
- Modify: `app/src/main/AndroidManifest.xml`

**Interfaces:**
- Produces: `ReaderSettingsActivity` 讀寫既有 key `quality`、`preload`、`retry`、`cache`、`r2l`、`noAnimation`、`vertical`、`mangaAvoidBars`、`volturn`、`novelTheme`、`ranobeTraditional`、`novelAvoidBars`，以及新 key `novelVolTurn`、`novelVertical`。
- Produces: `activity_settings.xml` 的 `openReaderSettings` 按鈕；`SettingsActivity` 點擊後開啟 `ReaderSettingsActivity`。

- [ ] **Step 1: 建立 `activity_reader_settings.xml`**

沿用 `activity_settings.xml` 的 `ScrollView + LinearLayout + TextView/Spinner` 風格，標題「閱讀器設定」，包含：
- 「漫畫：圖片畫質」`quality`
- 「漫畫：預載頁數」`preload`
- 「漫畫：圖片失敗重試」`retry`
- 「漫畫：圖片快取」`cache`
- 「漫畫：閱讀方向」`direction`
- 「漫畫：顯示模式」`displayMode`
- 「漫畫：滑頁方向」`pageOrientation`
- 「漫畫：音量鍵翻頁」`mangaVolTurn`
- 「漫畫：縮小（不擋狀態/底部列）」`mangaAvoidBars`
- 「小說：頁面配色」`novelTheme`
- 「小說：繁簡轉換」`ranobeTraditional`
- 「小說：音量鍵翻頁」`novelVolTurn`
- 「小說：中文直式排版（由右至左）」`novelVertical`
- 「小說：縮小（不擋狀態/底部列）」`novelAvoidBars`
- 底部「儲存設定」按鈕 `save`。

- [ ] **Step 2: 建立 `ReaderSettingsActivity`**

- 使用 `ActivitySettingsBinding` 相同模式：`PropertiesTools(File("$filesDir/settings.properties"))`。
- 以 `add(spinner, key, labels, values, default)` helper（複製 `SettingsActivity` 的簡單寫法）設定：
  - `quality`：`原圖/高 1500px/中 1000px/省流 750px`，values `0/1500/1000/750`，default `1500`
  - `preload`：`1 張/3 張/5 張/8 張`，values `1/3/5/8`，default `3`
  - `retry`：`不重試/1 次/2 次/3 次`，values `0/1/2/3`，default `1`
  - `cache`：`開啟/關閉`，values `true/false`，default `true`
  - `direction`：`由右至左/由左至右`，values `true/false`，default `true`
  - `displayMode`：`單頁無動畫/滑頁動畫`，values `true/false`，default `true`
  - `pageOrientation`：`上下滑頁/左右滑頁`，values `true/false`，default `true`
  - `mangaVolTurn`（key `volturn`）：`關閉/開啟`，values `false/true`，default `false`
  - `mangaAvoidBars`：`關閉：全螢幕沉浸/開啟：縮小不擋狀態/底部列`，values `false/true`，default `false`
  - `novelTheme`：`淺色：米白底深色字/深色：深灰底淺色字/黑色：純黑底灰白字`，values `light/dark/black`，default `light`
  - `ranobeTraditional`：`開啟：簡體轉繁體/關閉：保留原文`，values `true/false`，default `true`
  - `novelVolTurn`：`開啟：音量鍵翻頁/關閉：音量鍵調整音量`，values `true/false`，default `true`
  - `novelVertical`：`關閉：橫式（由左至右）/開啟：直式（由右至左）`，values `false/true`，default `false`
  - `novelAvoidBars`：`開啟：縮小不擋狀態/底部列/關閉：全螢幕沉浸`，values `true/false`，default `true`
- 按下儲存：把所有 fields 寫入 `properties[key] = values[spinner.selectedItemPosition]`，Toast「設定已儲存」，`finish()`。不得做 `vertical -> noAnimation=false` 覆寫。

- [ ] **Step 3: 精簡主設定頁**

- `activity_settings.xml` 移除閱讀設定段落的所有 Spinner 與 label，改成「閱讀器設定」按鈕（`android:id="@+id/openReaderSettings"`）。
- `SettingsActivity` 移除閱讀器欄位 `add(...)` 呼叫與 `if (properties["vertical"] == "true") properties["noAnimation"] = "false"`；加上：
  ```kotlin
  binding.openReaderSettings.setOnClickListener {
      startActivity(Intent(this, ReaderSettingsActivity::class.java))
  }
  ```
- `AndroidManifest.xml` 加 `<activity android:name=".activity.ReaderSettingsActivity"/>`。

- [ ] **Step 4: 建置驗證**

執行 `$env:JAVA_HOME = "...jdk-17..."; .\gradlew.bat :app:assembleDebug`
Expected: BUILD SUCCESSFUL。

---

### Task 2: 漫畫翻頁動畫預設關閉

**Files:**
- Modify: `app/src/main/java/top/fumiama/copymangaweb/activity/ViewMangaActivity.kt`

- [ ] **Step 1: 修正預設判定與移除覆寫**

- `notUseVP = p["noAnimation"] != "false" && !verticalReading`（原為 `== "true"`）。
- `prepareIdBtVH()` 的 `p["vertical"] = "true"` 分支移除 `p["noAnimation"] = "false"`。
- 確認 `prepareIdBtVP()` 仍可把 `noAnimation` 寫成 `true`/`false`。

- [ ] **Step 2: 建置驗證**

執行 `.\gradlew.bat :app:assembleDebug`
Expected: BUILD SUCCESSFUL。

---

### Task 3: 閱讀位置新增 scrollX 與匯出相容

**Files:**
- Modify: `app/src/main/java/top/fumiama/copymangaweb/tool/NovelReadingStore.kt`
- Modify: `app/src/main/java/top/fumiama/copymangaweb/tool/NovelDataExporter.kt`
- Create: `app/src/test/java/top/fumiama/copymangaweb/NovelDataExporterTest.kt`

**Interfaces:**
- `NovelReadingRecord(..., val scrollY: Int, val updatedAt: Long, val scrollX: Int = 0)`（新增欄位放最後並附預設值，避免破壞具名呼叫端）。
- `NovelReadingStore` 寫入 JSON `"scrollX"`、讀取 `optInt("scrollX", 0)`。
- `NovelDataExporter` 的 `readingHistory` item 加入 `"scrollX"`，parse 時 `optInt("scrollX", 0)`。

- [ ] **Step 1: 修改資料模型與序列化**

- `NovelReadingStore.list()` 讀 `o.optInt("scrollX", 0)`；`save()` 寫 `put("scrollX", item.scrollX)`。
- `NovelDataExporter.buildJson` 寫 `put("scrollX", item.scrollX)`；`parseJson` 讀 `scrollX = item.optInt("scrollX", 0)`。
- 其他 `NovelReadingRecord` 建構呼叫（`NovelReaderActivity`）補 named 參數或使用預設值，確保編譯。

- [ ] **Step 2: 新增 JVM 測試 `NovelDataExporterTest.kt`**

測試兩個行為：
1. 舊 JSON（readingHistory item 沒有 `scrollX`）parse 後 `scrollX == 0`、`scrollY` 保留。
2. `buildJson` 包含 `scrollX`，再 parse 可還原 `scrollX` 與 `scrollY`。

- [ ] **Step 3: 執行測試**

執行 `.\gradlew.bat :app:testDebugUnitTest`
Expected: BUILD SUCCESSFUL，測試數 29 + 新增測試數（30+）。

---

### Task 4: 小說閱讀器音量鍵與直式排版

**Files:**
- Modify: `app/src/main/java/top/fumiama/copymangaweb/activity/NovelReaderActivity.kt`

**Interfaces:**
- Consumes: `NovelReadingRecord.scrollX`、`NovelReadingStore`。
- Produces: 音量鍵翻頁（`novelVolTurn`，預設開啟）、直式模式（`novelVertical`，預設關閉）、書籤 `x`/`bookmark_x`。

- [ ] **Step 1: 軸向抽象**

將 `currentY()`、`maxScroll()`、`jumpTo()` 改為通用 `currentOffset()`／`maxOffset()`／`jumpToOffset(offset)`：
- 直式 WebView：水平軸，`maxOffset = (webView.contentWidth * webView.scale - webView.width).toInt().coerceAtLeast(0)`；位置用 `webView.scrollX`；跳轉用 `webView.scrollTo(x, 0)`。若實機 WebView 的 `scrollX` 方向因 `vertical-rl` 為反向，集中在此處 helper 正規化（必要時用 `max - scrollX`）。
- 橫式 WebView：垂直軸，`webView.scrollY`、`webView.contentHeight * webView.scale - webView.height`。
- 橫式 TextView：垂直軸，`scroll.scrollY`、`textView.height - scroll.height`。
- `pendingY` 擴充為可記錄水平/垂直起始位置；`applyAppearance()` 重載 HTML 前記住目前軸位置，載入完成後還原。
- `updateProgress()`／seek bar 使用 `currentOffset()`/`maxOffset()`；`onPause()` 依模式存 `scrollY` 或 `scrollX`（另一軸保存 0 或上次值）；載入時直式取 record.scrollX，橫式取 record.scrollY。

- [ ] **Step 2: 音量鍵翻頁**

- `override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean`：
  - 若 `properties["novelVolTurn"] != "false"`：
    - `KEYCODE_VOLUME_DOWN` -> `scrollForward()`（offset 增加一頁；直式依正規化方向前進）
    - `KEYCODE_VOLUME_UP` -> `scrollBack()`（offset 減少一頁）
    - 回傳 true
  - 否則 `super.onKeyDown`。
- 一頁大小：垂直軸 `reader.height`（TextView 用 `scroll.height`，WebView 用 `webView.height`）；直式水平軸 `webView.width`。
- `scrollForward()/scrollBack()`：`jumpToOffset(currentOffset() ± pageSize)` 並 `updateProgress()`。

- [ ] **Step 3: 直式渲染**

- `private val verticalNovel get() = properties["novelVertical"] == "true"`。
- `load()`：
  - `val useWeb = isHtml || verticalNovel`。
  - 若 `useWeb`：`webView.visibility = VISIBLE`、`scroll.visibility = GONE`；`loadedHtml = base to if (isHtml) body else plainToHtml(body)`；`pendingOffset = if (verticalNovel) savedX else savedY`；`loadStyledHtml()`。
  - 否則維持原 TextView/ScrollView 路徑。
  - `plainToHtml(text)`：以 `\n\s*\n` 分段、每段 HTML escape（`&<>`）並把段內 `\n` 轉 `<br>`，每段包 `<p>...</p>`。
- `loadStyledHtml()` CSS 加入：
  - 直式時：`html,body { margin:0; padding:24px; } html { writing-mode: vertical-rl; -webkit-writing-mode: vertical-rl; } body { writing-mode: vertical-rl; -webkit-writing-mode: vertical-rl; text-orientation: mixed; } p { margin: 0 0 0 1em; } img { max-width:100%; height:auto; }`
  - 同時保留既有主題顏色、`font-size`、`line-height`。
- `webView.setContent`/`loadDataWithBaseURL` 載入後在 `onPageFinished` 還原 `pendingOffset` 與 `updateProgress`。

- [ ] **Step 4: 書籤直式位置**

- 新增書籤 JSON 欄位 `"x"`（預設 0）與 `y` 並存；新增書籤存目前 offset 到對應欄位（直式寫 x、橫式寫 y）。
- 跳轉目前同一卷時依模式用 bookmark x/y；跨卷額外傳 `bookmark_x`；`load()` 計算 savedY/savedX 時同時讀 `bookmark_y`/`bookmark_x`。
- 舊書籤沒有 `x` 時為 0。

- [ ] **Step 5: 建置與單元測試**

執行 `.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:compileDebugAndroidTestKotlin`
Expected: BUILD SUCCESSFUL、所有單元測試通過。

---

### Task 5: 實機驗證

**Files:** 無（只驗證與必要修正）

- [ ] **Step 1: 建置 release 候選前檢查**

`testDebugUnitTest` 全過、`assembleDebug` 成功。

- [ ] **Step 2: 用已連線的 Android 17 實機（ADB）安裝 debug APK**

- `adb install -r app/build/outputs/apk/debug/app-debug.apk`。
- 用 UI/截圖確認：設定頁有「閱讀器設定」按鈕，進入後可看到所有新舊 Reader 設定；儲存後重開仍保留。
- 確認未設定 noAnimation 時漫畫閱讀器預設為單頁無動畫；切到 slideshow 或上下滑頁不會改掉設定。
- 小說閱讀器：音量下/上可翻頁；在閱讀器設定關閉 `novelVolTurn` 後回到系統音量。
- 小說直式：開啟 `novelVertical` 後截圖確認中文由右至左直排、可水平捲動、進度與書籤可用；關閉後恢復橫式。
- 若實機無法測試小說內容（需要網路/既有書），至少透過 logcat/UI 階層檢查 Activity 不崩潰。

- [ ] **Step 3: 提交**

修正通過測試後 commit、push `agent/beta1`；若使用者要求再升版發 Release。
