# 原生漫畫 API UI 設計（C 方案）

日期：2026-12-31

## 目的與背景

目前 App 以 WebView 載入 H5 網站瀏覽漫畫、用隱藏 PC WebView 捲動章節頁抓圖片網址。網站新增 210 風控後，網頁版常直接跳出「破解版本／請等待 1 小時」；實測 `api.copy202602.com` 的章節端點，H5 網頁標頭會回 210，帶官方 App 風格簽章標頭則回 200。

本設計改走 C 方案：把漫畫瀏覽、詳情、章節與閱讀全面改為原生 API UI，不再依賴 H5 頁面與隱藏 WebView 抓圖；小說的現有原生流程不變。設定提供兩種網路模式，並提供 API 測試面板比較官方 App 版本／裝置特徵對回應的影響。

因架構大改，改版拆成兩個可獨立建置的 App：

- **舊 App（`:app`，`top.fumiama.copymangaweb`）**：最後追加「匯出所有資料」功能並先發一版，供使用者把閱讀紀錄、帳號密碼、收藏、書籤等匯出成受密碼保護的備份檔。
- **新 App（`:nativeapp`，標籤 `Copy漫畫`，applicationId 暫定 `top.fumiama.copymanga`）**：沿用同一把 `Sensitive_Signing/debug.keystore` 簽章，乾淨重寫原生漫畫 UI；首次啟動／設定提供「匯入舊版資料」讀取上述備份檔。舊 App 可保留到新 App 驗證完成後再解除安裝。

## 目標

- 原生漫畫首頁／搜尋／詳情／章節列表／閱讀器，直接呼叫 `/api/v3/...` JSON API。
- 閱讀器與下載改用 API 取得章節圖片網址（`comic/{path_word}/chapter/{uuid}` 或 `chapter2`，實作時以實測可用的端點與 fallback 為準）。
- 設定新增「漫畫網路模式」：
  - **偽裝（官方 App 3.1.2）**：使用觀察到的官方 App 要求標頭、固定保存的裝置特徵與簽章。
  - **傳統（風控輪換）**：參考 `bandcomic/RESTful-copymanga-api`，每次請求輪換 `device`／`pseudoid`／`deviceinfo`，加上 API 快取與 210 退避。
- 設定新增「測試 API」面板：可選版本（3.1.2／3.0.6）、固定或隨機裝置特徵，對同一端點發 request，顯示 HTTP 狀態、business code、message、回應長度與摘要（comic 名稱／章節數／圖片數），用來判斷回應是否依賴版本或本機特徵。
- 保留舊 WebView 入口登入與緊急 fallback；小說既有本地書架、閱讀器、EPUB 功能不改。
- 舊 WebView 不再是閱讀或下載路徑：入口只用於登入、個人中心／留言等非核心頁；舊頁點到章節時導向原生閱讀器，下載一律走原生 API 流程。
- 閱讀歷史第一版只存本地（與 `caolib/kira` 的本地歷史相同）；不同步官網已讀紀錄。
- 舊版資料遷移：舊 App 設定新增「匯出所有資料」，輸出加密 `.cmbackup`；新 App 提供「匯入舊版資料」，匯入後帳號、閱讀紀錄、收藏、書籤不遺失。
- 新 App 名稱 `Copy漫畫`，建立新 Gradle 模組 `:nativeapp`（新 applicationId、新圖示/主題資源），簽章設定沿用 `Sensitive_Signing/debug.keystore`；舊 `:app` 保留在儲存庫作舊版匯出與參考，不覆蓋。

## 非目標

- 不改寫小說功能、不重做 EPUB 下載器。
- 不重做漫畫留言、社群、個人中心、儲值等非閱讀核心頁面；需要時可開啟舊 WebView 入口。
- 不新增 Flutter／Compose／Room 等新框架或大型依賴；沿用既有 Activity + ViewBinding + RecyclerView/ViewPager2 + Glide + Gson + kotlinx.coroutines。
- 不實作繞過付費／權限；需要登入或付費的章節沿用個人 token，無權限時顯示 API 回傳錯誤。

## 已確認的API與標頭事實

- App 套件：`com.copymanga.app` 3.1.2（versionCode 86）；簽章憑證 MD5：`3af08590311032efe0660550a0563a53`。
- 官方 App 標頭（`libapp.so` 字串與 `caolib/kira` 互相印證）：
  - `User-Agent: COPY/<version>`、`referer: com.copymanga.app-<version>`、`source: copyApp`、`platform: 3`、`version`、`versioncode`（已知時才送：3.1.2 = 86；3.0.6 不臆測、可由測試面板覆寫）、`region`、`webp: 1`、`dt: yyyy.MM.dd`（UTC+8，台灣時間）
  - `X-Auth-Timestamp`：Unix 秒
  - `X-Auth-Signature`：`HMAC-SHA256(key = 憑證 MD5 的 32 字元 hex 字串, message = timestamp)` 的 hex
  - `umstring`：`MD5(同一把 key 字串)` 的 hex = `b4c89ca4104ea9a97750314d791520ac`
  - `device`、`deviceinfo`、`pseudoid`、`authorization: Token <token>`
- 已知端點：
  - 網域探索：`GET /api/v3/system/network2?platform=3`
  - 首頁：`/api/v3/h5/homeIndex2`、`/api/v3/h5/discoverIndex/freeComic`
  - 搜尋：`/api/v3/search/comic`、`/api/v3/search/key`
  - 詳情：`/api/v3/comic2/{path_word}`
  - 章節列表：`/api/v3/comic/{path_word}/group/{group}/chapters`
  - 章節圖片：`/api/v3/comic/{path_word}/chapter/{uuid}` 或 `/chapter2/{uuid}`（不同節點可能不同，需 fallback）
  - 我的書架：`/api/v3/member/collect/comics`
  - 登入驗證：`/api/v3/member/info`、`/api/v3/member/collect/books`
- 實測：`api.copy202602.com` 的 `chapter2` 在 H5 標頭下回 210，官方風格簽章標頭下版本 3.1.2／3.0.6 都回 200 且章節 JSON 相同（29 張圖）；`api.manga2026.online` 的 `comic2` 在官方標頭下的 `results` 結構與欄位數也相同。顯示目前主要是標頭／簽章決定是否被 210；版本與裝置特徵差異仍需測試面板進一步確認。
- API 節點（`caolib/kira` 與 `network2`）：
  - 主路由：`mapi.hotmangasg.com`、`mapi.hotmangasd.com`、`mapi.hotmangasf.com`
  - 備援：`mapi.elfgjfghkk.club`、`mapi.fgjfghkkcenter.club`、`mapi.fgjfghkk.club`
  - 另實測可用：`api.copy202602.com`、`api.manga2026.online`、`api.copy2000.online`

## 參考的開源專案

- `caolib/kira`（Flutter 拷貝漫畫客戶端）：目前的官方 App 標頭／簽章公式、API 節點路由、首頁／詳情／章節／閱讀歷史／書架流程、章節快取與 reader 功能可作為主要規格參考；本專案用 Kotlin/Android View 實作，不移植其 Flutter 程式。
- `mihonapp/mihon`（Tachiyomi 分支）：閱讀器體驗参考——左右／上下翻頁、點擊分區、載入前後頁、章節邊界換章、閱讀器設定與下載佇列。
- `KotatsuApp/Kotatsu`：閱讀器模式、點擊分區、背景／常亮設定與書架／閱讀歷史流程參考。
- `bandcomic/RESTful-copymanga-api`：傳統模式的 `device`／`pseudoid`／`deviceinfo` 逐請求輪換、TTL 快取（詳情 30 分、章節列表 60 分、章節圖址 2 小時、封面 60 分）、風控 210 處理與 `network2` 網域探索。
- 圖片縮放沿用現有 `ScaleImageView`（觸控縮放／平移／雙擊／滑動慣性）；不另引入圖片 library。

## 採用的方案

已比較三種做法：

- A：WebView `shouldInterceptRequest` 攔截 API 請求改標頭（保留 H5 介面，但 POST body 拿不到、CORS/Cookie 維護複雜，仍受網站前端改版影響）。
- B：只把閱讀器／下載抓圖改成原生 API（改動最小，但詳情頁仍會先 210，使用者截圖的問題未解）。
- C：全面原生 API UI（本文件）。工作量大，但可完全脫離 H5 風控頁面與隱藏 WebView 抓圖，且兩種模式與測試面板可共用同一層 API client。

採用 C。既有 `MainActivity` 與 H5 資產暫時保留作舊入口／登入 fallback，新首頁 Activity 成為 Launcher；待原生流程穩定後再決定是否移除舊入口。

## 頁面與使用流程

### App 啟動與導覽

1. 啟動新的原生 `MangaHomeActivity`（新 Launcher）。
2. 底部導覽（或首頁內按鈕）：
   - **首頁**：推薦／熱門／最新／完結／排行區塊；下拉重新整理。
   - **書架**：本地閱讀歷史＋登入後的線上書架；可切換唯讀離線。
   - **搜尋**：輸入關鍵字、熱門關鍵字、標籤／篩選（第一階段先做關鍵字與分頁）。
   - **我的**：登入狀態、下載管理、小說書架（開現有 `NovelLibraryActivity`）、設定（開現有 `SettingsActivity`）、舊網頁入口。
3. 首頁或搜尋點漫畫卡片 → `MangaDetailActivity`（帶 `pathWord`）。
4. 詳情點章節／續看 → 原生章節載入 → `ViewMangaActivity` 閱讀器。
5. 閱讀器換章：直接重用同一 Activity 載入目前章節的 `prev`／`next` UUID；到最後一頁／第一頁再接換章。
6. 詳情或章節列表點下載 → 既有下載流程但改用 API 章節圖址（見下）。

### 漫畫詳情

- 載入 `comic2/{pathWord}`（快取 30 分鐘）＋章節列表（快取 60 分鐘）。
- 顯示：封面（Glide）、標題、別名、作者、狀態、分組、主題、人氣、簡介、最後更新／最新章節。
- 主按鈕：`開始／續看`（優先使用本地閱讀歷史；沒有則依分組第一章）、`章節`（展開分組與章節清單，顯示已下載標記）、`下載`、`加入／移出書架`（需登入）。
- 分組：使用 `results.groups`（如 `default`、其他來源分組），預設選 `default`；可在標題列切換。
- 章節清單分頁載入（每頁 100），顯示 `name`、建立時間、已讀／下載狀態；點擊直接開閱讀器。
- 錯誤狀態：210 風控、網路錯誤、漫畫下架／合併（同樣可能是 210 message）分開顯示，可重試或切換網路模式。

### 搜尋／首頁

- 首頁先做穩定且必要的區塊：推薦、熱門、最新、完結、排行；資料來自 `homeIndex2`（或 `discoverIndex/freeComic`）並以既有 `RecyclerView` 區段呈現，不引入第三方 UI 套件。
- 搜尋使用 debounce 與分頁（每頁 20）；點結果開詳情。
- 圖片列表卡片點擊直接開詳情；長按可加入書架（登入後）。

### 閱讀器（沿用 `ViewMangaActivity`）

- 保留既有功能：上下／左右、由右至左、無動畫、音量鍵、預載、重試、快取、Glide、ZIP 離線、縮放平移、點擊左右／中間分區。
- 原生模式新增／替換：
  - 不再呼叫 `MainActivity.silentLoadChapter`、`loadHiddenUrl`、`h.js`、`wh`。
  - `ViewMangaActivity` 取得 `pathWord`、`chapterUuid`、`chapterName`、`comicName`、`prev`／`next`（或直接取 `MangaRepository.getChapter()`）。
  - 進入時先呼叫 `MangaRepository.getChapter(pathWord, uuid)`，載入完成把 `contents` URLs 排序後交給既有圖片列表；快取章節 JSON 2 小時。
  - 章節邊界：使用 API 回傳的 `prev`／`next`；沒有 URL 就以目前 `pathWord` 與 UUID 開新章節；保留「到頭了」提示。
  - 閱讀進度記在本地（`pathWord` + `uuid` + 頁碼 + 更新時間 + 書名／封面／章節名），供首頁書架續看。
  - 點擊分區沿用現有 `ScaleImageView`，後續可增加可設定分區與「長按放大」但非第一階段必要。
  - 圖片載入失敗沿用重試；若 CDN 擋 Referer 或 UA，於 Glide／下載請求補上必要 header，並保持可重試。
- 圖片排序：以 `contents[].url` 對應 `words[]` 排序（若長度相符）；沒有 `words` 時照 API 順序；`contents` 為空時顯示錯誤／付費或登入提示。

### 下載（沿用 `DownloadService`、`MangaDlTools`、`DlActivity`）

- 新的 `DlActivity` 入口接受 `pathWord`＋**目前詳情頁選定分組的全部章節**（分頁抓完該分組所有章節後帶入章節 UUID／名稱；不跨其他分組，下載其他分組先切換分組；不再從下載頁的隱藏 WebView 掃描 DOM）。
- `MangaDlTools` 取得每個章節圖址改用 `MangaRepository.getChapter()`（與閱讀器共用快取與 API client），取代 `dwh.loadUrl` + `h.js` + `JSHidden`。
- 其餘下載佇列、前景服務、通知、WakeLock、checkpoint、ZIP／資料夾輸出、隨機等待與防護等待保持不變。
- `DlListActivity` 與離線閱讀不變；下載完成可從詳情或書架進入現有 ZIP 閱讀。

### 登入、書架與 Token

- 原生登入（不依賴可能被 210 擋住的 H5 登入頁）：
  1. 主要：`POST https://{copyApiHost}/api/v3/login`，表單 `username`、`password = base64(password + "-" + 4位隨機 salt)`（依 `caolib/kira` 的 `loginViaApp`）；成功回傳 token。
  2. 備援：若 App 登入端點失敗，再開舊 WebView／`copy5000.com/api/kb/web/login` 完成登入，或讓使用者手動貼上 token。
  3. 驗證：取得 token 後呼叫 `/api/v3/member/info`（或 `/api/v3/member/collect/books?limit=1`），通過才儲存。
- Token 存 App 私有加密儲存（沿用現有 Android Keystore 加密慣例），不寫入 log；`authorization: Token <token>` 帶在 API 請求。`token` 無效／401 時提示重新登入，不自動重送無限次。
- 書架第一階段以「本地閱讀歷史」為主；登入後可另外呼叫 `/api/v3/member/collect/comics` 顯示線上書架（收藏／取消收藏端點實作前先確認）。
- 沒有登入時，免費章節仍可搜尋、詳情、閱讀；收藏與個人書架提示登入。
- 已讀紀錄：第一版只更新本地閱讀歷史；官網「已讀」與跨裝置同步不在第一版（日後若要同步，需再確認官方已讀回報 API 與離線佇列）。

## 網路層設計

新增單一 `MangaApiClient`（Kotlin，`HttpURLConnection` + Gson，coroutines 在 IO 執行）：

- **基底網址與路由**：
  - 啟動／必要時呼叫 `network2?platform=3` 取得路由清單，失敗時使用內建 fallback：
    - `api.copy202602.com`、`api.manga2026.online`（實測可用）
    - `caolib/kira` 的 `mapi.*` 路由（實作時實測驗證）
  - 節點失敗（連線錯誤、非 JSON、`error` 文字、部分 210）可切換下一個節點重試一次；不對 210 高頻重試。
- **標頭提供者 `MangaHeaders`**：
  - 共用：`Accept: application/json`、`platform: 3`、`source: copyApp`、`User-Agent: COPY/<version>`、`referer: com.copymanga.app-<version>`、`version`、`versioncode`、`region: 0`、`webp: 1`、`dt`（UTC+8）、`umstring = MD5(authKey)`、`X-Auth-Timestamp`、`X-Auth-Signature = HMAC-SHA256(authKey, timestamp)`、`authorization: Token <token>`、`Content-Type: application/x-www-form-urlencoded`。
  - `authKey`：官方憑證 MD5 字串（本機常數；不寫入 log）。
  - `versioncode`：只對已知版本送出（3.1.2 = 86、3.1.1 = 85、3.0.9 = 83）；測試 3.0.6 時預設不送此 header，或由測試面板手動填入，不猜測值。實測 `chapter2` 不帶 `versioncode` 也能回 200。
  - **偽裝模式**：`device`、`deviceinfo`、`pseudoid` 首次產生後存檔固定使用（模仿官方 App 單一安裝）；預設 version `3.1.2`。`deviceinfo` 先採 `Android-generic` 或實測後再調整；`device` 16 碼、`pseudoid` 16 碼，皆存 App 私有檔。
  - **傳統模式**：每次 API 請求重新產生 `device`（16 碼英數）、`deviceinfo`（`7位數字V-4位數字`）、`pseudoid`（16 碼英數），其餘標頭與簽章相同（照 RESTful 專案）；`token` 不變。
  - 版本／裝置覆寫：測試面板可臨時覆寫 version、device、deviceinfo、pseudoid，不影響正式設定。
- **快取 `MangaCache`**：
  - 記憶體 LRU＋磁碟 JSON（`filesDir/manga-cache/`），每筆含 timestamp／TTL；寫入用 `.tmp` 再 rename，避免半寫入。
  - TTL：首頁／搜尋 10 分、詳情 30 分、章節列表 60 分、章節圖址 2 小時、封面 60 分；錯誤與空 `contents` 不快取（章節圖址空可能是權限／風控）。
  - 快取 key：端點路徑＋排序後查詢參數＋模式（避免偽裝／傳統結果互相污染）；登入／付費章節若帶 token 可考慮不快取或 key 加 token hash（實作時採「有 token 的章節快取仍用同一 key，但 401/210 強制清除」或暫不快取，避免跨帳號污染）。
- **錯誤處理**：
  - 解析 HTTP 狀態與 JSON `code`；`code == 210` 讀取 `message`：
    - 含「Expected available in X seconds」→ 解析等待秒數，回報可重試時間。
    - 含「破解」「風控」等 → 顯示風控提示，不自動重試太多次；可建議切換模式或稍後再試。
    - 其他 210（如下架／合併）→ 當成一般 API 錯誤顯示 `message`。
  - 其他非 200／JSON 解析失敗 → 友善錯誤訊息，保留上次快取（如果有）。
- **圖片請求**：封面與章節圖片沿用 Glide，若 CDN 需要可透過 `GlideUrl` 補 `Referer`／UA；下載沿用 `DownloadTools`，必要時補 header。圖片 URL 的 `cNx` 品質替換沿用 `Resolution.wrap`。
- **隱私／安全**：不記錄 token、authKey、完整簽章 header；除錯 log 只記端點 path、模式、HTTP/code、耗時。

## 資料模型與本地儲存

- 新增資料類別：`MangaComic`、`MangaChapter`、`MangaChapterDetail`、`MangaHomeData`、`MangaGroup`；以 Gson 或 JSONObject 安全解析（欄位缺省預設值，不讓單一欄位造成崩潰）。
- 本地檔（App 私有 `filesDir`）：
  - `manga-reading.json`（或沿用 JSON store 寫法）：閱讀歷史／續看進度（`pathWord`、`comicName`、`cover`、`chapterUuid`、`chapterName`、`page`、`totalPages`、`updatedAt`）。
  - `manga-identity.json`：偽裝／傳統模式用的固定裝置特徵（傳統模式的輪換值不存）。
  - `manga-api-cache/`：API 快取。
  - `manga-token`：透過既有加密慣例儲存 token；不存於明文 log。
- 既有 `settings.properties` 新增 key：`mangaNetworkMode`（`spoof`／`traditional`，預設 `spoof`）、`mangaSpoofVersion`（預設 `3.1.2`）。設定頁使用既有 `PropertiesTools`。

## UI 視覺方向（原生頁面）

參考 `master-design` 技能的層級、間距、色彩角色與圖片原則，維持簡約、亮色優先；不引入 Material/Compose 等新 UI 框架，使用原生 View + XML + 少量自訂 drawable。

### 預設主題：亮色

- 漫畫封面與內頁多為白底，原生頁面預設使用白色系背景，不用整片深色底或重陰影。
- 語意色票（第一版原生頁面固定亮色；閱讀器沿用既有 `webDarkMode` 設定，預設淺色白底閱讀）：

| 角色 | 值 | 用途 |
| --- | --- | --- |
| `bg` | `#FFFFFF` | 頁面底色、閱讀器淺色背景 |
| `surface` | `#F7F8FA` | 次要區塊、搜尋列、空狀態底 |
| `border` | `#E5E7EB` | 1px 分隔線、封面內框 |
| `text` | `#171A1F` | 主要文字（對白 ≥ 15:1） |
| `muted` | `#6B7280` | 次要文字／未選取圖示（對白約 4.8:1） |
| `accent` | `#2F6FED` | 主要按鈕、選取 tab、連結（對白約 4.9:1） |
| `danger` | `#C93C3C` | 錯誤提示、風控訊息 |
| `disabled` | `#B8BDC7` | 停用文字／圖示 |

- 不使用漸層、玻璃特效、彩色大色塊或陰影堆疊；層級主要靠留白、字重、細分隔線與圖片尺寸。
- 系統列（status/navigation bar）使用 `bg` 白底深色圖示，與頁面融合。

### 字體與層級

- 使用 Android 系統預設 CJK 字體，不新增字體檔。
- 字級角色：
  - 頁面標題：22sp、粗體
  - 區段標題：18sp、粗體
  - 漫畫卡片標題：14sp、中等、最多 2 行省略
  - 正文／章節列：14sp、行高約 1.5
  - 說明／狀態：12sp、`muted`
- 尊重系統字體縮放；不用固定高度裁切多行文字（按鈕最小高度 44–48dp，可隨文字增高）。

### 間距、形狀與元件

- 間距尺度：4／8／12／16／24／32dp；頁面左右邊距 16dp，區段間距 24dp，同組元素 8–12dp。
- 圓角：卡片／按鈕／輸入框 8dp；標籤膠囊 999dp（僅短標籤）；不混用多套圓角。
- 觸控目標至少 48dp；可用圖示按鈕需有 `contentDescription`。
- **首頁**：頂部簡單標題＋搜尋入口；區段標題下方用水平列表或 2 欄網格；封面固定 3:4 比例、`centerCrop`、`#F1F2F4` 佔位避免跳動，不加陰影，必要時加 1px 內框。
- **底部導覽**：首頁／書架／搜尋／我的 4 項；選取用 `accent` 圖示與文字，未選取 `muted`，不靠顏色單一線索（圖示／文字粗細輔助）。
- **詳情頁**：上方白色區塊放封面（約 112×152dp）＋標題／作者／狀態；主按鈕「開始／續看」用 `accent` 填色白字，次要按鈕「下載」「加入書架」用描邊或文字按鈕；下方分組切換用簡潔 chips，章節列表每列 48dp 以上、1px 分隔線、顯示已讀／已下載小標記。
- **章節列表／搜尋結果／下載頁**：以列表／2 欄網格為主，避免卡片套卡片；空狀態、載入中、失敗各自有簡單文字與重試按鈕，不做複雜動畫。
- **閱讀器**：白底滿版、最少覆蓋；點一下顯示半透明簡潔上下工具列（返回／標題、章節或頁碼／進度），其餘時間只留圖片；工具列文字深色、底為 `#FFFFFF` 或高不透明淺色，避免遮到內容。
- **設定頁**：沿用現有 `SettingsActivity` 表單列，新增「漫畫網路模式」「偽裝版本」「測試 API」「開啟舊版網頁入口」；分組標題清楚、不要重做整頁風格。
- **深色**：新原生頁面第一版不提供獨立深色主題；閱讀器深色仍由既有 `webDarkMode` 控制（預設關閉 = 亮色白底）。若日後要全 App 深色，再以相同語意角色定義 dark tokens，不改元件結構。

### 可及性與狀態

- 文字對比至少 4.5:1、大型文字／圖示至少 3:1；顏色需搭配文字或圖示（例如已讀／已下載不只靠顏色）。
- 所有圖片（封面）有替代文字／`contentDescription`（例如「〈書名〉封面」）；裝飾圖示不重複朗讀。
- 載入中、空資料、錯誤、離線、210 風控為不同狀態，錯誤訊息可操作（重試／切換模式／等待時間）；不自動消失唯一操作入口。
- 遵守系統 reduce motion／既有「無動畫」設定；翻頁過場維持簡單。

## 舊版資料匯出與新 App 匯入

### 匯出內容（舊 App）

舊 App 在 `SettingsActivity` 新增「匯出所有資料」按鈕，盤點並匯出目前能取得的資料：

| 資料 | 來源 | 備註 |
| --- | --- | --- |
| 帳號／密碼 | `LocalCredentialStore.load()`（Android Keystore 解密） | 寫入備份 JSON；匯出前顯示明文警告 |
| 網站登入 Token | WebView `CookieManager` 的 `token` cookie（若存在） | 新 App 可先沿用 token；無 token 時用帳密呼叫 API 登入 |
| App 設定 | `filesDir/settings.properties` | 匯出可攜設定（閱讀器設定、站點/小說 API 網址、主題等）；`downloadTreeUri` 等裝置 SAF 授權不匯出，新 App 重新選擇 |
| 小說收藏（本地書架） | `novel_shelf.json` | slug、名稱、更新時間、封面 |
| 小說閱讀紀錄 | `novel_reading_list.json` | 含卷冊、`scrollY`、`scrollX`、`scrollXIsChar` |
| 小說書籤 | SharedPreferences `novel_bookmarks` | 各 slug 的書籤 JSON 陣列 |
| 漫畫閱讀紀錄 | `chapter-navigation-state.xml`／網站瀏覽歷史 | 本地只匯出可取得的最近章節暫存；完整瀏覽歷史由官網 token 登入後重新取得 |
| 下載紀錄 | `dl_record.json`、`novel_downloads.json` | 只匯出中繼資料（已下載章節／書籍清單）；不包含 EPUB/ZIP 圖片檔案本體 |
| 其他 | `novel_library` 排序偏好等 | 可一併帶入，缺省不影響 |

「我的收藏」若指網站書架（線上收藏），屬於帳號資料，不另做本機快取匯出；新 App 匯入帳密／token 並登入後直接從 API 取得書架。舊 App 本地小說書架則列入上表。

### 備份檔格式與安全（`.cmbackup`）

- 依需求不設備份密碼；`.cmbackup` 為明文 UTF-8 JSON（含帳號密碼與 token），匯出前跳出警告：「備份檔包含帳號密碼且未加密，請勿分享、上傳或留在公開位置；匯入後建議刪除」。不寫入 log。
- 檔案為 JSON envelope：
  - `format: "copymanga-backup"`、`version: 1`、`exportedAt`、`appVersion`、`data`（各類資料）
- 匯出流程：按鈕 → 顯示將匯出的資料數量摘要與明文警告 → 確認 → `ACTION_CREATE_DOCUMENT` 建立 `.cmbackup` → 以完整 byte array 一次寫入，失敗顯示原因且不改動資料。
- 匯入流程（新 App）：`ACTION_OPEN_DOCUMENT` 選檔 → 驗證 envelope／schema（格式錯誤或版本不支援時直接拒絕）→ 顯示摘要確認 → 套用。
- 合併規則：設定覆蓋可攜 key；帳密與 token 覆蓋現有；閱讀紀錄依 `updatedAt` 較新者；小說收藏／書籤依 slug 合併去重；下載紀錄 union。匯入失敗不改動現有資料。

### 新 App 專案設定

- 新模組：`source/nativeapp/`（`settings.gradle` 加入 `include ':nativeapp'`），新 namespace／applicationId `top.fumiama.copymanga`（暫定），App 標籤 `Copy漫畫`。
- 簽章：沿用根目錄 `signing.properties` 指向的 `Sensitive_Signing/debug.keystore`（不提交敏感檔）；新 App 簽章憑證與舊 App 相同，未來可直接覆蓋新 App 版本。
- 舊 App 最後版本先發佈匯出功能（例如 `2.3.13-web`），確認可從舊版匯出並在新 App 匯入後，再開始新版發佈流程。
- 新 App 第一版不載入舊 H5 資產、不依賴舊 `MainActivity`／`GM` JS bridge；既有原生小說功能（本地書架、詳情、閱讀器、EPUB 下載）一併移植到新模組，確保匯入的小說收藏與閱讀紀錄可直接使用。

## 設定與 API 測試面板

在 `SettingsActivity`（既有設定頁）新增：

- **漫畫網路模式**：Spinner `偽裝（官方 App 3.1.2）`／`傳統（風控輪換）`。
- **偽裝版本**（僅偽裝模式顯示或都可設定）：`3.1.2`（預設）／`3.0.6`。
- **測試 API** 按鈕 → 開啟 `MangaApiTestActivity`（或對話框）：
  - 輸入 `path_word`（預設帶目前最後閱讀或範例）／章節 UUID（可留空先測 `comic2`）。
  - 選項：模式（偽裝固定／傳統輪換）、版本（預設 3.1.2／3.0.6）、裝置特徵（固定目前／隨機／空白）、是否帶簽章。
  - 送出後顯示結果列表（每次一行）：模式／版本／裝置 ID 摘要、HTTP 狀態、business code、message、回應 bytes、SHA-256 前 12 碼、摘要（漫畫名／群組數／章節數／圖片數）。可同時跑多組比較，結果可複製或截圖。
  - 此頁只用來觀察 API 是否依賴版本／特徵，不寫入正式設定。
- 既有「網站入口網址」「輕小說 API」「舊網頁入口」保留；新增「開啟舊版網頁入口」按鈕（開現有 `MainActivity`）以便登入或 fallback。

## 舊功能與檔案影響

- **新增專案**：`source/nativeapp/` 新模組（`top.fumiama.copymanga`、標籤 `Copy漫畫`、新 Manifest/資源/主題、沿用簽章）；不沿用舊 H5 assets。
- **新增**（位於新模組對應套件）：
  - `manga/MangaApiClient.kt`（HTTP、簽章、路由、錯誤）
  - `manga/MangaHeaders.kt`、`manga/MangaIdentity.kt`、`manga/MangaCache.kt`
  - `manga/MangaModels.kt`、`manga/MangaRepository.kt`、`manga/MangaReadingStore.kt`
  - `backup/LegacyBackupImporter.kt`
  - `activity/MangaHomeActivity.kt`、`activity/MangaDetailActivity.kt`、`activity/MangaSearchActivity.kt`、`activity/MangaApiTestActivity.kt`、`activity/LoginActivity.kt`
  - 對應 layout、adapter、RecyclerView item XML。
- **舊 App 修改（遷移出口，先發佈）**：
  - `SettingsActivity.kt`、`activity_settings.xml`：新增「匯出所有資料」與明文警告確認框。
  - `backup/LegacyBackupExporter.kt`、`backup/LegacyBackupFormat.kt`：收集上表資料、輸出／解析 `.cmbackup`；補單元測試。
  - 舊 `app` 其餘行為不變。
- **新 App 修改**：
  - `ViewMangaActivity.kt`（移植到新模組）：線上章節取得走 `MangaRepository`；移除舊 `MainActivity` 隱藏 WebView 依賴（離線 ZIP 路徑保留）。
  - `DlActivity.kt`、`MangaDlTools.kt`、`DlHandler.kt`、`DownloadTools.kt`：章節圖址改 API；`DownloadService` 流程保留。
  - `SettingsActivity.kt`、`activity_settings.xml`：網路模式、版本、測試 API、匯入舊版資料、登入／登出。
- **不改**：舊 App 既有的小說 Activity／Repository／EPUB 下載；若新 App 需要小說頁，以移植既有原生類別為主。Glide/Gson 既有依賴沿用，不新增 UI 框架。

## 分階段實作

0. **Phase -1：舊 App 匯出遷移出口**
   - 在舊 `:app` 追加 `LegacyBackupFormat`、`LegacyBackupExporter`、設定頁「匯出所有資料」與明文警告確認框；單元測試（JSON 格式 roundtrip、欄位齊全、版本格式、資料收集）。
   - 建置並發佈舊版（例如 `2.3.13-web`），確認可從正式舊 App 匯出 `.cmbackup`。
1. **Phase 0：新 App 骨架與 API 核心**
   - 建 `:nativeapp` 模組（新 applicationId／標籤 `Copy漫畫`／沿用簽章）、`LegacyBackupImporter`（含匯入畫面）。
   - `MangaHeaders`／簽章／`MangaIdentity`／`MangaCache`／`MangaApiClient`／model 解析；單元測試涵蓋 HMAC、umstring、傳統輪換格式、TTL 快取、210 訊息解析，並用舊版匯出檔驗證新 App 匯入。
   - 用實機或 Node 相同邏輯確認主路由與 fallback 端點（`comic2`、`chapters`、`chapter`／`chapter2`）。
2. **Phase 1：原生瀏覽**
   - `MangaHomeActivity`、首頁區塊、搜尋、`MangaDetailActivity`、章節列表、閱讀歷史 store。
3. **Phase 2：原生閱讀器**
   - 移植／修改 `ViewMangaActivity` 的章節資料來源、換章、進度儲存；設定 `MangaApiTestActivity`；實機驗證翻頁／縮放／預載／換章／210 提示。
4. **Phase 3：下載整合**
   - 移植 `DlActivity`／`MangaDlTools`、`DownloadService`、`DownloadCheckpointStore`；圖址來源改 API；驗證前景服務、checkpoint、ZIP／資料夾輸出與舊下載相容。
5. **Phase 4：Launcher／登入／書架／小說移植整合**
   - Launcher、原生登入／token、線上書架；移植既有小說本地書架／詳情／閱讀器／EPUB 下載（使用匯入的小說收藏、閱讀紀錄與書籤）；設定頁整合、完整測試與新版發佈（名稱 `Copy漫畫`）。

## 驗證與風險

- **單元測試**：簽章／標頭輪換、cache TTL／序列化、210 訊息解析、JSON model 解析、閱讀歷史 roundtrip。
- **實機**：MOMOBOOK（Android 11、不同 WebView/縮放）與 XQ-DC72（Android 17）；驗證首頁、搜尋、詳情、章節、閱讀器左右／上下／音量鍵／縮放、換章、下載續傳、離線 ZIP、網路模式切換與測試面板。UI 需檢查預設亮色白底、不同字體縮放、窄螢幕／平板欄數、空狀態／錯誤／載入狀態，以及螢幕截圖確認沒有多餘陰影或反白難讀文字。
- **已知風險**：
  - API 節點／欄位／驗證方式可能再變；以 `network2` 探索、fallback 節點與寬鬆 JSON 解析緩解。
  - 官方簽章 key 用於個人 App；若網站改 key／驗證版本會失效，測試面板可快速定位。
  - 210 可能仍依 IP／帳號觸發；App 只能顯示原因與退避，不能保證完全避開。
  - 圖片 CDN 可能需要特定 header 或會壓縮／轉檔；實作 Phase 2/3 前先驗證封面與章節圖片載入。
  - 全面原生 UI 遺漏網站其他功能（評論、個人中心、儲值）；以舊 WebView fallback 保留。
