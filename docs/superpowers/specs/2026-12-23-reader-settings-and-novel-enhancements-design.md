# 閱讀器設定與小說閱讀增強設計

日期：2026-12-23
規模：中型變更（精簡設計文件）

## 目的與原因

- 漫畫閱讀器的翻頁動畫現在沒有真正預設關閉：`noAnimation` 未儲存時 `ViewMangaActivity` 判定為動畫開啟，且選上下滑頁或儲存設定會強制覆寫成 `false`。
- 小說閱讀器目前完全沒有音量鍵翻頁；漫畫的 `volturn` 開關只在閱讀器浮動卡片裡。
- 設定頁目前把網站、閱讀器、下載設定全部放在同一個 ScrollView，閱讀設定越來越難找。
- 小說閱讀器想支援中文傳統直式排版（上到下、由右到左）。

## 已確認的選擇

- 閱讀器設定做成**獨立子頁**：設定首頁保留網站／下載設定，新增「閱讀器設定」按鈕開啟新頁，新頁有自己的儲存按鈕。
- 小說直式排版做成**設定選項，預設關閉**。
- 小說音量鍵翻頁**預設開啟**，可在閱讀器設定關閉。

## 目標

1. 漫畫翻頁動畫未設定時預設關閉；已明確選「滑頁動畫」的舊設定維持開啟。
2. 小說閱讀器支援音量鍵翻頁：音量下＝下一頁、音量上＝上一頁；預設開啟。
3. 設定首頁可進入獨立的「閱讀器設定」頁，集中所有漫畫／小說閱讀器設定。
4. 小說閱讀器新增「中文直式排版（由右至左）」選項，預設關閉；開啟後純文字與 HTML 章節都以 WebView 直式顯示。

## 非目標

- 不改小說下載、EPUB 內容格式或漫畫閱讀器既有翻頁模式。
- 不新增第三方依賴（垂直排版使用既有 Android WebView 與 CSS）。
- 不改小說閱讀器既有的字級／行距／主題調整方式，也不把這些控制從閱讀器工具列搬走。
- 不做直式分頁動畫；直式採連續水平捲動，可用手勢或音量鍵移動一頁寬度。

## 技術查證

- Android WebView（Chromium）自 Chrome 48 起支援 CSS `writing-mode: vertical-rl`、`text-orientation: mixed`、`text-combine-upright`；中文標點與拉丁字母的垂直字形由系統字型與 Blink 處理。
- 純文字目前用 `TextView + ScrollView`，Android `TextView` 沒有可靠的傳統中文直式排版；因此直式模式一律改用 WebView 載入 HTML + CSS。
- 主要風險：`vertical-rl` 的水平捲動原點／方向在 WebView 的 `scrollX` 表現、HTML 圖片／表格在直式的版面、以及系統字型標點。實作時在 Android 17 實機用 ADB 截圖與捲動座標驗證。

## 做法

### 1. 閱讀器設定獨立子頁

- 新增 `ReaderSettingsActivity` 與 `activity_reader_settings.xml`，沿用現有 `Spinner` + 「儲存設定」按鈕風格。
- 從 `SettingsActivity`／`activity_settings.xml` 移除閱讀器 Spinner，只留下網站設定、下載設定與「閱讀器設定」按鈕（開啟新頁）。
- 閱讀器設定頁集中既有設定，key 與可選值都不變：
  - 漫畫：`quality`、`preload`、`retry`、`cache`、`r2l`、`noAnimation`、`vertical`、`mangaAvoidBars`；另把既有的漫畫音量鍵設定 `volturn`（預設關閉）也放進來，和閱讀器卡片共用。
  - 小說：`novelTheme`、`ranobeTraditional`、`novelAvoidBars`。
  - 新增：`novelVolTurn`（小說音量鍵翻頁，預設 `true`）、`novelVertical`（小說直式，預設 `false`）。
- `SettingsActivity` 不再儲存閱讀器欄位，也不再做 `vertical == true` 時把 `noAnimation` 覆寫成 `false`。
- `AndroidManifest.xml` 註冊 `ReaderSettingsActivity`。

### 2. 漫畫翻頁動畫預設關閉

- `ViewMangaActivity` 的 `notUseVP` 改為 `p["noAnimation"] != "false" && !verticalReading`：未設定（含舊版沒有此 key）時預設無動畫；只有明確存過 `false` 才用滑頁動畫。
- `ViewMangaActivity.prepareIdBtVH()` 切到上下滑頁時不再把 `noAnimation` 設成 `false`；保留原本 `vertical` 設定與上下滑頁連續捲動行為。
- 閱讀器卡片上的動畫開關仍可即時切換並寫入 `noAnimation`。

### 3. 小說音量鍵翻頁

- `NovelReaderActivity` 覆寫 `onKeyDown`：當 `properties["novelVolTurn"] != "false"`，攔截 `KEYCODE_VOLUME_DOWN`（往前／下一頁）與 `KEYCODE_VOLUME_UP`（往後／上一頁）並回傳 `true`；關閉設定時不攔截，讓系統調整媒體音量。
- 翻頁移動一整個可視頁面：
  - 橫式純文字／HTML：垂直方向移動一個可見高度。
  - 直式 WebView：水平方向移動一個可見寬度，方向依實際 WebView 直式捲動軸驗證後正規化為「下一頁＝往閱讀順序前進」。
- 新增閱讀器設定 Spinner「小說：音量鍵翻頁」，預設開啟。

### 4. 小說直式排版（由右到左）

- 新增設定 key `novelVertical`；`NovelReaderActivity` 在載入章節時讀取：
  - 關閉：完全維持現有路徑（純文字 TextView、HTML WebView）。
  - 開啟：所有章節改用 WebView，純文字先轉成 HTML 段落（保留空行分段、HTML escape），HTML 章節直接使用原內容。
- 注入 CSS：既有主題顏色、字級、行距外，再加 `writing-mode: vertical-rl; -webkit-writing-mode: vertical-rl; text-orientation: mixed;`、段落間距與圖片限制；實際 CSS 細節在實機調整。
- 閱讀位置與進度：
  - 新增 `NovelReadingRecord.scrollX`（預設 0），`NovelReadingStore` 與 `NovelDataExporter` 讀寫 `scrollX`，舊資料沒有此欄位時視為 0。
  - `NovelReaderActivity` 的目前位置／最大範圍／跳轉抽象為水平或垂直軸：橫式用 `scrollY`，直式 WebView 用水平 `scrollX` 與 `contentWidth * scale - width`；進度條、書籤、`onPause` 儲存與下次載入依模式選軸。
  - 書籤 JSON 增加 `x`（預設 0），跳轉 extra 增加 `bookmark_x`；舊書籤仍可用 `y`。
  - 切換直式／橫式後，各自軸的位置分開保存；沒有該軸資料時從開頭開始。
- 限制：HTML 章節若含寬表格或特殊版面，直式可能較擁擠；可關閉設定回到橫式。

## 驗證

- `testDebugUnitTest` 既有 29 項通過；新增 `NovelDataExporter` 的 `scrollX` 舊格式相容往返測試。
- `assembleDebug`、`compileDebugAndroidTestKotlin` 成功。
- 透過已連線的 Android 17 實機（ADB）：
  - 確認設定首頁可進入閱讀器設定頁並儲存。
  - 確認新安裝狀態／未設定 `noAnimation` 時漫畫預設無動畫。
  - 確認小說音量鍵上下翻頁與關閉設定後恢復音量調整。
  - 開啟直式後截圖確認中文由右至左直排、水平捲動、進度條與書籤正常。
