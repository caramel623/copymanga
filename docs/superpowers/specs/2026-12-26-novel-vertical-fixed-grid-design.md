# 小說直式固定欄列分頁設計

日期：2026-12-26

## 目的

先前以 WebView `writing-mode: vertical-rl` 連續排版再用像素遮罩分頁，仍會因字型度量、HTML 區塊與尾頁錨點而切到字。改為 Kotlin 固定每欄字數與每頁欄數，WebView 只渲染目前一頁的文字欄，不再水平捲動或遮罩。

## 做法

- 直式模式把章節內容轉純文字：純文字維持原樣；HTML 以 `<p>`／`<br>` 等轉成換行後用 `Html.fromHtml` 取文字（圖片物件字元移除）。每段另起新欄，首欄加兩個全角空格縮排。
- 依 WebView 尺寸、字級、行距計算（直式 WebView 設 `textZoom = 100`，字級由 SP 轉 CSS px；CSS px ↔ 裝置像素以 WebView 實際縮放 `webView.scale` 換算，因為部分裝置會覆寫 Activity density，另以系統 density 後備）：
  - 每欄字數 `rows = floor((高度 - 上下留白) / 字級像素)`，欄位垂直置中使上下留白一致。
  - 每頁欄數 `columns = floor((寬度 - 左右留白) / 欄寬) - 1`（再多留一欄安全量）。
- 文字依 `rows` 切欄（避開欄首關閉標點與欄尾開啟標點），再依 `columns` 切頁；每欄記錄原文字元位置供續傳／書籤。
- 每頁 HTML 為一個 `flex-direction: row-reverse`、置中的固定欄容器；每欄 `writing-mode: vertical-rl`、固定寬度與字高，所有列都在頁面上下留白內，無水平捲動與遮罩。
- 音量鍵、水平滑動、進度條只切換頁碼；閱讀位置與書籤存頁首字元位置，並以閱讀紀錄 `scrollXIsChar`、書籤 `xIsChar` 標記新格式；舊版像素值視為舊格式忽略，不當成字元位置。字級／行距／主題／視窗尺寸（含開關工具列）改變時重新分頁並以閱讀字元位置找回原頁；字型縮放不再影響邊界。
- 工具列與底部列改放在版面內，顯示時縮小閱讀區並重新分頁，不再疊在直式文字上。
- 橫式模式與小說其他流程不變。

## 取捨

- 直式模式不保留 HTML 圖片、表格與粗體格式（需查看時可關閉直式）。
- 換頁重新載入一頁 WebView HTML；每頁字數固定（一般手機約 10 欄 × 29 字，視螢幕與字級而定）。

## 驗證

- `NovelVerticalPagerTest`：段落切分、每段首欄縮排、避開欄首關閉標點／欄尾開啟標點、三列下限、代理對不拆欄、頁碼與字元位置換算。
- `NovelDataExporterTest`：舊格式沒有 `scrollXIsChar` 時視為非字元位置，新舊格式可往返。
- `testDebugUnitTest`、`assembleDebug` 通過。
- 桌面 Chromium 以手機比例視口與相同 CSS 檢查：欄位由右至左、每欄文字不超出欄框、無裁切。
- MOMOBOOK（Android 11、WebView 153、Activity density 1.5／WebView scale 1.875）與 XQ-DC72（Android 17、density 2.625、font_scale 1.15）實機驗證：首次載入即繪製、工具列開關重排不遮字、字級調整與水平翻頁正常。
- 2026-12-29 MOMOBOOK 實機驗證直式單頁上下留白一致（WebView 頂端至文字 63 px、文字至底端 62 px）。
