# PROJECT STATUS — 拷貝WEB

更新日期：2027-01-01

目前分支：`agent/beta1`

目前應用程式版本：舊版 `:app` `2.3.13-web`；新版 `:nativeapp` `Copy漫畫 3.1.0`（versionCode `2027010101`）
遠端儲存庫：<https://github.com/caramel623/copymanga>

## 專案用途

這是 Android WebView 漫畫閱讀器。可在網站登入及使用書架，將章節網址交給隱藏 WebView 收集圖片，再以原生閱讀器顯示或下載圖片。

## 已完成功能

- 預設國際版網站入口 `https://www.mangacopy.com/`
- 使用者可修改網站入口網址
- 登入帳密可選擇儲存，資料只存在本機並透過 Android Keystore 加密（舊版 WebView 已移除 JS 自動填入以降低憑證外洩風險）
- 書架與漫畫章節瀏覽
- 上下連續閱讀及左右翻頁模式
- 閱讀畫質、預載、速度、重試、快取及閱讀方向設定
- 長章節先取得前 50 張後啟動閱讀器，後續背景追加
- 上一章／下一章按鈕位於第一張上方與最後一張下方
- 閱讀器返回章節選擇頁；章節頁再次返回可回到書架（V1.6.1 Hotfix）
- 輕小說簡體轉繁體，預設開啟
- 輕小說整本 EPUB 下載、卷級續傳、離線閱讀；下載時轉繁體；已下載書籍可在有新增卷時只下載更新並重建 EPUB
- 完全離線時，小說詳情頁改用已下載紀錄顯示卷冊，仍可進入閱讀；本地書架同時列出已下載但未加入書架的書
- 下載位置、資料夾模式或每章 ZIP 設定
- 圖片依 `001.JPG`、`002.JPG` 格式命名
- 下載背景網址收集與圖片下載分階段顯示進度
- 修正網站頁碼停在最後一張之前，造成網址收集不完成
- 修正圖片網址未寫入章節陣列，造成下載無聲結束
- 章節過多（100+）時下載頁改為單次批次建立章節按鈕，避免逐一 post 造成卡死
- 漫畫下載改用前景服務、常駐進度通知與 Partial WakeLock，避免螢幕關閉或休眠時被省電中斷；程序被系統終止後可還原下載頁狀態並接續 checkpoint
- 修正 Android 16+ predictive back 導致返回鍵直接關閉 App；`h.js` 章節 DOM 未載入完成時不再送出空 JSON，下載頁空資料會提示並返回
- 設定新增獨立「閱讀器設定」子頁，集中漫畫／小說閱讀設定；漫畫翻頁動畫預設關閉並遷移舊強制值
- 小說閱讀器支援音量鍵翻頁（預設開啟）與中文直式由右至左排版（預設關閉）；直式改固定欄×列單頁分頁，工具列改佔版面，依 WebView 實際縮放（相容 Activity density 被覆寫的裝置）、上下留白一致並修正首次重繪；舊版像素位置以 `scrollXIsChar`／`xIsChar` 區分並安全遷移
- 下載錯誤與網址缺失會明確回報並寫入 `Mydl` 日誌
- 設定頁版本號可點擊開啟 GitHub Releases 查看最新版本
- 不宣告 `REQUEST_INSTALL_PACKAGES`；App 不安裝任何其他 APK

## 尚未完成／需要改進

- 建立真正的 release keystore 與 CI／正式簽章流程；目前 GitHub APK 是 Debug 簽章建置。
- 將目前範例測試改成涵蓋返回歷史、網址收集與下載狀態的有效測試。
- 修正 instrumented test 中過時的預期套件名稱。
- 持續降低程式對網站 DOM class 名稱及網址格式的耦合。
- 檢查並整理舊版亂碼字串與部分過時 Android API 警告。
- 若要在預設分支直接 Clone 最新版本，需決定是否將 `agent/beta1` 合併到 GitHub 預設分支。
- 下一次修復：處理程序在 EPUB 完成、下載索引寫入前中止時，暫留未索引 EPUB／parts 的低風險問題（目前只暫佔磁碟，同書再次下載可覆蓋）。

## 已知問題與風險

- 網站結構或防護機制改動時，`i.js`／`h.js` 掃描可能失效。
- 書架「自動按作品更新時間排序」依賴網站 DOM 操作，網站變更後可能失效；設定頁中的舊預設排序項目已曾被判定無效。
- `connectedDebugAndroidTest` 目前的範例測試預期 `top.fumiama.copymanga`，實際 applicationId 是 `top.fumiama.copymangaweb`，因此預期會失敗。
- Android Gradle Plugin 8.6.1 官方驗證到 compileSdk 35，但專案使用 compileSdk 36；建置目前成功但會顯示警告。
- Glide compiler 使用 `annotationProcessor`，Gradle 會警告 Kotlin 專案應改用 `kapt`。
- Debug keystore 若遺失，新電腦建置的 APK 無法直接覆蓋現有安裝版本。

## 重要技術決策

- 可見 WebView 使用行動版網站；隱藏 WebView 使用桌面版頁面解析章節與圖片網址。
- 網站入口透過 `SiteConfig` 管理，返回定位保存相對 path，避免自訂網域後指向舊 host。
- 閱讀器返回時搜尋 WebView 歷史中的同作品章節選擇頁，不再以 `loadUrl()` 新增錯誤歷史。
- 下載先收集完整圖片網址，再按順序請求圖片並依設定寫入資料夾或 ZIP。
- 網址收集完成判斷依有效 `data-src` 數量及頁面底部保護，不依賴網站 `.comicIndex` 必須等於總數。
- 登入資料透過 Android Keystore 加密；不建立可跨裝置搬移的明文設定。
- 小說下載成功後保留卷文字 parts：卷清單只在尾端追加時沿用舊 parts，更新只抓新卷；刪除 EPUB 時一併刪除 parts。

## 主要檔案用途

- `app/src/main/assets/i.js`：行動版頁面修改、章節點擊、書架排序（登入欄位自動填入已停用）。
- `app/src/main/assets/h.js`：桌面版章節／圖片網址掃描及閱讀器分批啟動。
- `MainActivity.kt`：WebView 管理、閱讀器啟動、網址與返回歷史協調。
- `ViewMangaActivity.kt`：原生漫畫閱讀器、閱讀模式、章節導覽與返回。
- `DlActivity.kt`：下載章節選擇、下載執行與進度 UI。
- `MangaDlTools.kt`：圖片網址陣列、HTTP 下載、資料夾／ZIP 寫入及錯誤回報。
- `SettingsActivity.kt`：閱讀、下載、網址、登入與其他設定。
- `SiteConfig.kt`：預設／自訂網站入口驗證與允許網域。
- `LocalCredentialStore.kt`：Android Keystore 本機加密登入資料。
- `WebViewClient.kt`：頁面完成後延遲注入 JavaScript 與請求處理。

## 最近正在處理的工作

`Copy漫畫 3.1.0` 已於 2027-01-01 發佈：漫畫書架新增更新時間／加入書架時間／閱讀歷史三種伺服器排序與分頁載入，閱讀歷史於點選按鈕時才顯示並可獨立排序；漫畫詳情章節預設降冪並可切換升冪，高亮上次閱讀章節與頁碼；加入 210 風控多層備援（指紋正規化／輪替／封鎖清單、Wi-Fi 冷卻、行動網路重試、動態主機、共用節流、重置指紋按鈕）；設定頁尾端加入 GitHub Releases 更新連結；並修正舊版 WebView 憑證 bridge、備份匯入覆寫、下載路徑、release Gson keep rules、Service timeout、快取上限與書架增量渲染等審查問題。

`Copy漫畫 3.0.0` 已於 2026-12-31 發佈（新版原生 App，applicationId `top.fumiama.copymanga`，可與舊版 `2.3.13-web` 並存；版號不再使用 `-web` 後綴）：以 API 直接讀取漫畫與輕小說，支援舊版 `.cmbackup` 匯入、原生閱讀器（縮放／上下左右／音量鍵／離線 ZIP）、查詢更多列表、書架網格與閱讀時間／更新時間排序、完整設定頁與閱讀器設定、漫畫上下連續閱讀、、章節下載與續傳 checkpoint、圓形登入 Token、本地書架與線上收藏、小說探索首頁與完整小說閱讀／EPUB 功能；採簡約亮色系並套用系統列安全內距。已實機驗證首頁、更多列表與實際備份匯入，APK 與舊版共用簽章。

舊版 `2.3.13-web` 已於 2026-12-31 發行：設定新增「匯出所有資料」，輸出明文 `.cmbackup`（JSON）供新版 `Copy漫畫` 遷移使用，包含帳號密碼、網站登入 Token、可攜設定、小說收藏／閱讀紀錄／書籤、下載紀錄與可取得的漫畫導覽狀態；匯出前會顯示明文警告。下一步依 `2026-12-31-native-manga-ui-design.md` 建立 `:nativeapp`（`Copy漫畫`）。

新版原生 App `:nativeapp`（`Copy漫畫 3.0.0`，applicationId `top.fumiama.copymanga`）已完成 P0–P4 主要功能：API 核心與簽章、舊版 `.cmbackup` 匯入、原生首頁／搜尋／詳情／章節列表、原生閱讀器與閱讀進度、API 測試面板與網路模式設定、API 章節下載（前景服務／checkpoint／ZIP 離線閱讀）、原生登入／Token、本地書架／線上收藏、小說書架／詳情／閱讀器／EPUB 功能移植。已用 MOMOBOOK 上實際匯出的 `.cmbackup` 在裝置測試完成匯入驗證；呈現簡約亮色系並套用系統列安全內距。舊版 `:app` 與新版 `:nativeapp` 共用同一把簽章金鑰。

`2.3.12-web` 已於 2026-12-29 發行（測試版）：小說直式排版改依扣除上下留白後的可用高度計算欄列數，並將欄位垂直置中，使頁面上下留白一致，修正下方多出留白的問題。

`2.3.11-web` 已於 2026-12-27 發行（測試版）：小說直式分頁改用 WebView 實際 CSS 縮放換算，修正 MOMOBOOK（Activity density 與 WebView 縮放不同）直式文字被裁切的問題，並補上首次載入完成後強制重繪；已在 MOMOBOOK（Android 11）與 XQ-DC72（Android 17）實機驗證直式顯示、工具列開關、字級調整與翻頁。

`2.3.10-web` 已於 2026-12-26 發行（測試版）：小說直式排版改固定欄×列單頁分頁，修正文字裁切、代理對拆欄、工具列遮字與段落解析期間進度被覆寫；新增舊版 `scrollX`／書籤像素值遷移標記。

`2.3.9-web` 已於 2026-12-23 發行：新增獨立閱讀器設定子頁；漫畫翻頁動畫預設關閉並遷移舊版強制值；小說閱讀器音量鍵翻頁（預設開啟）；小說中文直式由右至左排版（預設關閉，自動換欄、左右留白、整頁翻頁與 `scrollX` 續傳）。

`2.3.8-web` 已於 2026-12-21 發行：修正 Android 16+ predictive back 使返回鍵失效、直接關閉 App 的問題（改用 `OnBackInvokedDispatcher`）；修正漫畫頁章節 DOM 尚未載入時 `h.js` 送出空 JSON 造成下載頁空白，改為重試並拒絕送出空清單。

`2.3.7-web` 已於 2026-12-21 發行：新增漫畫下載前景服務（`dataSync`）、常駐進度通知與 Partial WakeLock，避免螢幕關閉時被省電中斷；程序被系統終止後以 Intent extras 還原下載頁並接續 checkpoint；修正旋轉重建時舊執行緒停掉新服務、初始章節掃描無法取消、跨章節進度頁數錯誤等問題。

`2.3.6-web` 已發行：修正章節超過 100 時下載頁卡死；章節按鈕改單次批次建立，全選改主執行緒一次更新。

`2.3.5-web` 已於 2026-11-23 發行：修正完全離線時小說詳情頁無法開啟已下載書籍的問題；本地書架會列出已下載但未加入書架的書。

`2.3.4-web` 已於 2026-11-22 發行：移除未使用的 `REQUEST_INSTALL_PACKAGES` 權限（Play 安全防護可能因此標示「可能有害」），設定頁版本號改為可點擊開啟 GitHub Releases。

`2.3.3-web` 已於 2026-11-21 發行：小說 EPUB 支援只下載新增卷的增量更新；章節下載會在啟動時清除異常續傳紀錄，checkpoint 使用跨 instance 共用鎖。

`2.3.2-web` 已於 2026-10-25 發行：小說 EPUB 下載支援卷級續傳、下載時簡轉繁及離線閱讀。Samsung R58M93BN1HW 已實機驗證小說下載與斷網閱讀，並安裝 Release APK 啟動成功。

## 建議下一步

1. 修復程序在 EPUB 完成、下載索引寫入前中止時，暫留未索引 EPUB／parts 的低風險問題。
2. 修正 instrumented test applicationId，補充返回與小說下載流程測試。
3. 規劃正式 release signing config；目前個人發行仍沿用共用 debug keystore。

## 最近測試結果

- 2027-01-01 審查修正：`:nativeapp:testDebugUnitTest`、`:app:testDebugUnitTest`、兩模組 `assembleDebug` 與 `assembleRelease` 全部成功；修正舊版 WebView 憑證 bridge、備份匯入資料覆寫、下載路徑、Gson release keep rules、Service timeout、快取上限與書架增量渲染等問題。
- 2026-12-31 `Copy漫畫 3.0.0`（`top.fumiama.copymanga`，versionCode `2026123101`）實機（XQ-DC72 Android 17、MOMOBOOK Android 11）驗證首頁、更多列表（推薦共 1500 本、已載入 20 本）、實際舊版備份匯入與小說詳情；Release APK 簽章 MD5 與舊版同為 `68c68c8045e1dfafb99907eb96836b4d`。
- 2026-12-31 `:nativeapp:testDebugUnitTest`：成功，19 項測試通過（簽章、標頭、210 解析、模型、快取、備份合併、閱讀歷史、下載 checkpoint）。
- 2026-12-31 `:nativeapp:connectedDebugAndroidTest`：在 MOMOBOOK 以實際匯出的 `copymanga_backup_20261231_155952.cmbackup` 驗證匯入成功（帳號密碼、小說 186 本收藏、52 筆閱讀紀錄、書籤與設定）。
- 2026-12-31 `:nativeapp:assembleRelease`：成功（含 R8/minify）；`Copy漫畫 3.0.0` release APK 已建置並安裝到 MOMOBOOK／XQ-DC72。
- 2026-12-31 `testDebugUnitTest`：成功，新增 `LegacyBackupFormatTest`、`LegacyBackupCollectorTest`（備份格式 roundtrip、格式／版本驗證、設定過濾、書籤收集）。
- 2026-12-31 `assembleRelease`：成功（含 R8/minify）；`2.3.13-web` 匯出功能版本已發行。
- 2026-12-29 `testDebugUnitTest`：成功，38 項測試通過（直式固定欄列分頁、代理對、舊 scrollX 遷移、工具列與列數下限）。
- 2026-12-29 `assembleDebug`：成功；MOMOBOOK（Android 11、API 30、WebView 153、WebView scale 1.875）實機驗證直式版面上下留白一致（WebView 頂端到文字 63 px、文字到底端 62 px）。
- 2026-12-29 `assembleRelease`：成功（含 R8/minify）；`2.3.12-web` 測試版 APK 已發行。
- 2026-12-27 `testDebugUnitTest`：成功，38 項測試通過（直式固定欄列分頁、代理對、舊 scrollX 遷移、工具列與列數下限）。
- 2026-12-27 `assembleDebug`、`compileDebugAndroidTestKotlin`：成功；MOMOBOOK（Android 11、API 30、WebView 153、Activity density 1.5／WebView scale 1.875）與 XQ-DC72（Android 17、API 37、density 2.625、font_scale 1.15、WebView 159）實機驗證直式首次繪製、工具列開關重排、字級調整與水平翻頁正常。
- 2026-12-27 `assembleRelease`：成功（含 R8/minify）；`2.3.11-web` 修正版測試 APK 已發行。
- 2026-12-26 `testDebugUnitTest`：成功，38 項測試通過（直式固定欄列分頁、代理對、舊 scrollX 遷移、工具列與列數下限）。
- 2026-12-26 `assembleDebug`、`compileDebugAndroidTestKotlin`：成功。
- 2026-12-26 `assembleRelease`：成功（含 R8/minify）；APK 簽章驗證 v1/v2/v3 通過；`2.3.10-web` 測試版 APK 已發行（建置環境無連接裝置，尚未實機驗證）。
- 2026-12-23 `testDebugUnitTest`：成功，31 項測試通過（閱讀器設定、直式排版、scrollX 匯出相容）。
- 2026-12-23 `assembleDebug`：成功；Android 17 實機驗證設定子頁、漫畫預設無動畫、小說音量鍵翻頁、直式排版與螢幕邊緣留白。
- 2026-12-23 `assembleRelease`：成功（含 R8/minify）；`2.3.9-web` APK 已發行。
- 2026-12-21 `testDebugUnitTest`：成功，29 項測試通過（返回鍵與空章節 JSON 修正）。
- 2026-12-21 `assembleDebug`：成功；Android 17 實機驗證返回鍵進入 `MainActivity.handleBack()`。
- 2026-12-21 `assembleRelease`：成功（含 R8/minify）；`2.3.8-web` APK 已發行。
- 2026-12-21 `testDebugUnitTest`：成功，29 項測試通過（下載前景服務與審查修正）。
- 2026-12-21 `assembleDebug`：成功。
- 2026-12-21 `compileDebugAndroidTestKotlin`：成功（新增 `DownloadServiceTest`）。
- 2026-12-21 `assembleRelease`：成功（含 R8/minify）；`2.3.7-web` APK 已發行。
- 2026-12-21 `testDebugUnitTest`：成功，29 項測試通過。
- 2026-12-21 `assembleDebug`：成功（下載頁章節按鈕改批次建立）。
- 2026-12-21 `assembleRelease`：成功（含 R8/minify）；`2.3.6-web` APK 已發行。
- 2026-11-23 `testDebugUnitTest`：成功，29 項測試通過。
- 2026-11-23 `assembleDebug`：成功（修正離線小說詳情頁與本地書架）。
- 2026-11-23 `assembleRelease`：成功（含 R8/minify）；`2.3.5-web` APK 已發行。
- 2026-11-22 `testDebugUnitTest`：成功，29 項測試通過。
- 2026-11-22 `assembleRelease`：成功（含 R8/minify）；已移除 `REQUEST_INSTALL_PACKAGES`。
- 2026-11-22 Jotti 多引擎掃描：`2.3.3-web` APK 14 家引擎全部無檢出（0/14），Play 安全防護提示應為權限與簽章信任度造成。
- 2026-11-21 `testDebugUnitTest`：成功，29 項測試通過（sweep 測試改用需消毒的 hash 驗證 `.images` 保留）。
- 2026-11-20 `testDebugUnitTest`：成功，29 項測試通過（新增 checkpoint 清理測試）。
- 2026-11-19 `testDebugUnitTest`：成功，28 項測試通過（新增增量更新 parts 沿用與 parts 清除測試）。
- 2026-11-19 `assembleDebug`：成功。
- 2026-10-25 `testDebugUnitTest`：成功，26 項測試通過。
- 2026-10-25 `assembleDebug`：成功。
- 2026-10-25 `assembleRelease`：成功（含 R8/minify）；APK 簽章與 `2.3.1-web` 相同，可覆蓋安裝。
- 2026-10-25 Samsung R58M93BN1HW：Release APK 安裝與啟動成功。
- 2026-10-24 Samsung R58M93BN1HW：小說 EPUB 下載完成，斷網後第一卷可離線閱讀。
- 建置警告：AGP 8.6.1／compileSdk 36 組合超出官方已測範圍、`android.defaults.buildfeatures.buildconfig` 將棄用、Glide compiler 應由 `annotationProcessor` 遷移至 `kapt`。
