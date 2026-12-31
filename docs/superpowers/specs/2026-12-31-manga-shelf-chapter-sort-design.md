# 漫畫書架與章節排序調整設計

- 日期：2026-12-31
- 範圍：`:nativeapp` 漫畫書架（`MangaLibraryActivity`）、漫畫詳情（`MangaDetailActivity`）、API 書架分頁與排序工具

## 目的

讓書架排序更符合網站能力、閱讀歷史有自己的排序、章節預設由新到舊且可切換，並清楚標示上次閱讀章節，同時支援完整書架分頁載入。

## 設計

### 1. 閱讀歷史獨立排序

- 閱讀歷史區塊有自己的一組排序按鈕：**閱讀時間（預設）**、**更新時間**，不與線上書架排序連動。
- 排序偏好存於 `settings.properties` 的 `mangaHistorySort`（`read` / `updated`）。
- 閱讀時間：`updatedAt` 降冪；更新時間：`comicUpdatedAt` 降冪，再以 `updatedAt` 降冪。

### 2. 線上書架排序：更新時間、加入書架時間、閱讀歷史

- 移除書架頂部原本的全域排序列，線上書架區塊提供三個排序按鈕：
  - **更新時間**（預設）→ API `ordering=-datetime_updated`
  - **加入書架時間** → API `ordering=-datetime_modifier`
  - **閱讀歷史** → API `ordering=-datetime_browse`
- 排序由伺服器決定，不在本地重新排序；切換排序時重置分頁並重新載入第一頁。
- 偏好存於 `mangaShelfSort`（`updated` / `collected` / `browsed`；舊值 `read` 視為 `browsed`；無值或其他值預設 `updated`）。

### 3. 書架分頁載入

- `MangaApiClient.bookshelf(ordering: String, limit: Int, offset: Int)` 回傳 `Pair<List<MangaComic>, Int>`（清單、API `total`）。
- 每頁 30 本；`MangaLibraryActivity` 保存已載入清單、offset、total、loading 狀態。
- 滾動接近底部時自動載入下一頁，另提供「載入更多」按鈕（有下一頁時顯示）；狀態顯示「已載入 X / 共 Y 本」。
- 切換排序或重新載入時取消過期結果（以目前排序/請求序號比對），避免慢回應覆蓋新排序。

### 4. 章節降冪／升冪排序

- `MangaDetailActivity` 章節列表預設 **降冪**（新到舊），標題右側提供「降冪」「升冪」兩個按鈕，選中樣式高亮。
- 排序依 `MangaChapter.ordered`，同值以 `index` 再以 `datetimeCreated` 比較；抽成 `MangaSorting.sortChapters()` 純函式以便測試。
- 切換分組保留目前升降冪選擇；「開始閱讀」在無閱讀紀錄時取升冪第一筆（第 1 話）。

### 5. 上次閱讀章節高亮

- 以 `MangaReadingStore.find(pathWord)?.chapterUuid` 比對章節。
- 命中章節列使用新的高亮背景（`bg_highlight`）與強調色文字，並顯示「上次閱讀・第 N/M 頁」標籤（有頁碼時）。
- 從閱讀器返回（`onResume`）時重新渲染章節列表以更新高亮與續看按鈕文字。

## 檔案影響

- Modify: `nativeapp/src/main/java/top/fumiama/copymanga/activity/MangaLibraryActivity.kt`
- Modify: `nativeapp/src/main/res/layout/activity_manga_library.xml`
- Modify: `nativeapp/src/main/java/top/fumiama/copymanga/activity/MangaDetailActivity.kt`
- Modify: `nativeapp/src/main/res/layout/activity_manga_detail.xml`
- Modify: `nativeapp/src/main/java/top/fumiama/copymanga/manga/MangaApiClient.kt`（`bookshelf` 排序與分頁回傳 total）
- Modify: `nativeapp/src/main/java/top/fumiama/copymanga/manga/MangaModels.kt`（書架清單解析含 total）
- Create: `nativeapp/src/main/java/top/fumiama/copymanga/manga/MangaSorting.kt`
- Create: `nativeapp/src/main/res/drawable/bg_highlight.xml`
- Tests: `MangaSortingTest.kt`、`MangaCoreTest.kt` 補充書架解析

## 測試

- `MangaSorting.shelfOrdering()`：預設 updated、collected、browsed、舊 `read` → browsed。
- `MangaSorting.sortChapters()`：降冪／升冪、`ordered` 相同時 fallback、不改變原始清單。
- `MangaSorting.sortHistory()`：閱讀時間／更新時間排序。
- `MangaModels.parseBookshelfPage()`：解析 `list`/`total`、巢狀 comic 與缺少 total 的 fallback。
- 建置 `:nativeapp:testDebugUnitTest :nativeapp:assembleDebug` 並安裝至 `192.168.216.3:37973`（不更動手機網路設定）。
