# 漫畫書架與章節排序 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 書架排序改為サーバー端 3 種排序並支援分頁、閱讀歷史獨立排序、漫畫詳情章節預設降冪可切升冪並高亮上次閱讀章節。

**Architecture:** 新增 `MangaSorting` 純排序/ordering 工具與 `MangaModels.parseBookshelfPage`；`MangaApiClient.bookshelf` 改為回傳清單＋total；`MangaLibraryActivity` 獨立管理歷史排序與書架排序/分頁狀態；`MangaDetailActivity` 保存原始章節清單並依升降冪重新渲染與標示上次閱讀章節。

**Tech Stack:** Kotlin Android、SharedPreferences、JUnit 4、org.json；不可新增依賴。

**Spec:** `docs/superpowers/specs/2026-12-31-manga-shelf-chapter-sort-design.md`

## Global Constraints

- 不改手機網路設定，不安裝原版 App；ADB 只做 install／測試於 `192.168.216.3:37973`。
- 不改動 `:app`、風控邏輯與現有 API 簽章行為。
- 本地 commit，不 push。
- 不新增第三方依賴。

## Review Focus

- 書架 `total` 缺少或為 0 時分頁不可無限重複載入同一頁。
- 切換書架排序時舊請求較慢返回，不可覆蓋目前排序清單。
- 歷史排序與書架排序互不影響。
- 章節 `ordered` 相同時 fallback 排序穩定；無閱讀紀錄時「開始閱讀」仍開第 1 話。
- 從閱讀器返回後高亮與續看按鈕要更新。

---

### Task 1: 排序工具與書架分頁解析

**Files:**
- Create: `nativeapp/src/main/java/top/fumiama/copymanga/manga/MangaSorting.kt`
- Modify: `nativeapp/src/main/java/top/fumiama/copymanga/manga/MangaModels.kt`
- Create: `nativeapp/src/test/java/top/fumiama/copymanga/MangaSortingTest.kt`
- Modify: `nativeapp/src/test/java/top/fumiama/copymanga/MangaCoreTest.kt`

**Interfaces:**
- `object MangaSorting`：`SHELF_UPDATED`、`SHELF_COLLECTED`、`SHELF_BROWSED`、`shelfOrdering(key: String?): String`、`sortChapters(items: List<MangaChapter>, descending: Boolean): List<MangaChapter>`、`sortHistory(records: List<MangaReadingRecord>, byUpdated: Boolean): List<MangaReadingRecord>`
- `MangaModels.parseBookshelfPage(results: JSONObject): Pair<List<MangaComic>, Int>`

- [ ] Write failing tests:
  - `shelfOrdering`: null/"updated" → `-datetime_updated`；"collected" → `-datetime_modifier`；"browsed"/"read" → `-datetime_browse`。
  - `sortChapters`: ordered 1,2,10；desc 回 10,2,1；asc 回 1,2,10；原始清單不變；同 ordered 依 index。
  - `sortHistory`: 閱讀時間依 updatedAt desc；更新時間依 comicUpdatedAt desc 再 updatedAt desc。
  - `parseBookshelfPage`: nested `{comic:{...}}` 與 direct comic 都解析，`total` 有值回傳該值，無 total 回 0（由呼叫端用頁大小判斷是否還有下一頁）。
- [ ] Run `:nativeapp:testDebugUnitTest --tests "top.fumiama.copymanga.MangaSortingTest" --tests "top.fumiama.copymanga.MangaCoreTest"` 確認 RED。
- [ ] Implement `MangaSorting.kt` 與 `parseBookshelfPage`。
- [ ] Run tests GREEN，全量 `:nativeapp:testDebugUnitTest`，commit。

### Task 2: 書架獨立排序與分頁

**Files:**
- Modify: `nativeapp/src/main/java/top/fumiama/copymanga/manga/MangaApiClient.kt`
- Modify: `nativeapp/src/main/java/top/fumiama/copymanga/activity/MangaLibraryActivity.kt`
- Modify: `nativeapp/src/main/res/layout/activity_manga_library.xml`

**Interfaces:**
- `MangaApiClient.bookshelf(ordering: String = MangaSorting.SHELF_UPDATED, limit: Int = 30, offset: Int = 0): Pair<List<MangaComic>, Int>`

- [ ] `bookshelf()` 使用 `parseBookshelfPage`、預設 ordering `-datetime_updated`、limit 30、offset 參數。
- [ ] Layout：移除頂部全域排序列；`ScrollView` 加 `libraryScroll`；歷史區塊加 `libraryHistorySortRead`/`libraryHistorySortUpdated`；書架區塊加 `librarySortUpdated`/`librarySortCollected`/`librarySortBrowsed` 與 `libraryLoadMore`。
- [ ] `MangaLibraryActivity`：
  - 歷史排序 `mangaHistorySort`（`read`／`updated`，預設 `read`）使用 `MangaSorting.sortHistory`。
  - 書架排序 `mangaShelfSort`（`updated` 預設／`collected`／`browsed`，舊 `read` → `browsed`）使用 `MangaSorting.shelfOrdering` 呼叫 API；不在本地重排。
  - 分頁：每頁 30、狀態「已載入 X / 共 Y 本」、有下一頁顯示「載入更多」；滾動接近底部自動載入；`onlineHasMore = if (total > 0) onlineComics.size < total else lastPageSize >= 30`；`onlineLoading` 防重入；`onlineRequestSeq` 防止舊排序回應覆蓋新排序。
  - 錯誤時保留已載入清單並顯示訊息。
- [ ] Build `:nativeapp:assembleDebug`，commit。

### Task 3: 漫畫詳情章節降冪／升冪與上次閱讀高亮

**Files:**
- Modify: `nativeapp/src/main/java/top/fumiama/copymanga/activity/MangaDetailActivity.kt`
- Modify: `nativeapp/src/main/res/layout/activity_manga_detail.xml`
- Create: `nativeapp/src/main/res/drawable/bg_highlight.xml`
- Modify: `nativeapp/src/main/res/values/colors.xml`（新增 `accent_soft`）

- [ ] Layout：章節標題列加入 `detailChapterSortDesc`（降冪，預設選中）與 `detailChapterSortAsc`（升冪）。
- [ ] `MangaDetailActivity` 保存 `rawChapters`；`renderChapterList()` 用 `MangaSorting.sortChapters(rawChapters, chapterDescending)`；`chapterDescending` 預設 `true`；切分組保留排序狀態；`onResume` 重繪章節列更新高亮與續看按鈕。
- [ ] 高亮：`readingStore.find(pathWord)?.chapterUuid == chapter.uuid` 的列套 `bg_highlight`、文字用 `accent` 粗體、加「上次閱讀・第 N/M 頁」標籤；點擊該列以記錄頁碼續看。
- [ ] 無閱讀紀錄時「開始閱讀」用升冪第一筆。
- [ ] Build `:nativeapp:assembleDebug`，commit。

### Task 4: 全量驗證與安裝

- [ ] `.\gradlew.bat :nativeapp:testDebugUnitTest :nativeapp:assembleDebug` 成功。
- [ ] `adb -s 192.168.216.3:37973 install -r nativeapp\build\outputs\apk\debug\nativeapp-debug.apk` 成功（不改任何網路設定）。
- [ ] 更新 ledger、整體 review、修正 Critical/Important。
