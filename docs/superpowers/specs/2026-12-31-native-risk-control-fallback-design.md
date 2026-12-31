# 原生 App 210 風控多層備援設計

- 日期：2026-12-31
- 範圍：`:nativeapp` 網路層、指紋管理、設定頁、API 測試頁與單元測試
- 參考研究：`docs/research/2026-12-31-original-apk-ad-behavior.md`

## 目的

降低主 API 回傳 210（反破解／反濫用風控）及軟風控 `results:null` 對使用的影響，並避免同一 IP 被風控後持續重試。以多種備援策略並存：指紋正規化與輪替、主機切換與動態發現、依網路類型分流（Wi-Fi 冷卻、行動網路重試）。

## 目標

- 偽裝模式的指紋欄位格式符合第三方專案觀察到的官方格式。
- 遇 210 不再立刻跑完整個 host 清單，避免短时间内大量請求。
- Wi-Fi 遇 210 進入持久冷卻，拉長重試間隔，不硬打。
- 有行動網路可用且使用者允許時，可用行動網路重試 API 請求。
- 保留現有 hardcoded 主機作為 fallback，並可從 `system/network2` 更新主機清單。
- 設定頁可重置指紋與風控冷卻。

## 非目標

- 不實作帳號池、自動註冊帳號、偽造廣告觀看或任何獎勵繞過。
- 不保證完全消除 210（風控為伺服器黑箱）。
- 不改動舊版 `:app`。

## 方案比較

### A. 只修正指紋格式
- 優點：改動最小。
- 缺點：遇到 210 仍是固定指紋、仍會逐台主機硬打，Wi-Fi 下 IP 被標記時無法緩解。

### B. 多層備援（採用）
- 正規化指紋格式與遷移、指紋池＋封鎖清單、210/軟風控自動輪替。
- 主機清單動態更新＋靜態 fallback；遇 210 停止盲目跑完所有主機。
- 依目前傳輸類型分流：Wi-Fi 進冷卻、行動網路可重試。
- 優點：符合目前 `MangaApiClient` 架構，無新依賴，可由單元測試覆蓋核心邏輯。
- 缺點：改動集中在網路層與設定頁，需新增少量設定與測試。

### C. 帳號池／自動註冊（不採用）
- 與單一使用者 App 定位不符，且屬濫用行為。

## 設計

### 1. 指紋格式與遷移（`MangaHeaders.kt`）

- `deviceInfo`：`\d{7}V-\d{4}`。
- `device`：`[A-Z]{2}\d[A-Z]\.\d{6}\.\d{3}`（例如 `EB0O.675141.548`）。
- `pseudoid`：16 位英數，維持不變。
- `MangaIdentityStore.spoofIdentity()`：
  - 已儲存的 `device` / `device_info` 不符合上述格式時自動重生（涵蓋現有 `"Android-generic"`）。
  - 保留目前指紋在 `manga_identity` SharedPreferences；新增封鎖指紋清單（JSON 陣列，最多 30 筆）。
  - 新增方法：`rotateIdentity()`（標記目前偽裝指紋封鎖並生成新指紋）、`resetIdentity()`（清除目前指紋與封鎖清單）。
  - 若封鎖清單已滿，移除最舊項目；新指紋避免與目前相同。

### 2. 傳輸類型與冷卻狀態（新 `MangaRiskStore.kt`）

- 使用 `ConnectivityManager` 判斷目前作用中網路（Wi-Fi / 行動網路 / 其他），manifest 已有 `ACCESS_NETWORK_STATE`。
- 以 `SharedPreferences` 儲存：
  - 目前 Wi-Fi 網路識別（`activeNetwork.toString()` 或 network handle）。
  - `wifi_cooldown_until`、`wifi_strikes`。
- Wi-Fi 遇 210 或軟風控：
  - 不立即重試；記錄冷卻時間並標記目前偽裝指紋封鎖（spoof 模式）。
  - 冷卻長度：優先採用伺服器訊息可解析的等待秒數／小時數；否則第一次 5 分鐘，之後 15 → 30 → 60 分鐘上限。
  - 冷卻期間在 Wi-Fi 上的 API 請求直接快速失敗，回傳可讀訊息（剩餘時間 + 可改用行動網路重試），不發出網路請求。
  - 成功請求後清除 strike；偵測到 Wi-Fi 網路識別改變時重置冷卻。
- 其他傳輸（行動網路）：
  - 遇 210 不會進入 Wi-Fi 冷卻；可輪替指紋、切換下一台主機，短暫停頓後最多再試一次；仍失敗則回傳原錯誤。

### 3. 行動網路重試

- 設定頁新增「210 時改用行動網路重試」開關，預設開啟。
- 當作用中為 Wi-Fi 且收到 210：
  - 若開關開啟且有可用行動網路（`getAllNetworks()` 中具 `TRANSPORT_CELLULAR` 與 `NET_CAPABILITY_INTERNET`）：
    - 使用該 `Network.openConnection(URL)` 重試本次 API 請求（不永久改變其他 App 流量）。
    - spoof 模式先輪替一次指紋，主機改下一台。
    - 成功即回傳；失敗則套用 Wi-Fi 冷卻並回傳錯誤。
  - 若沒有可用行動網路或開關關閉：套用 Wi-Fi 冷卻，錯誤訊息提示可切到行動網路後重試。
- `login()` 共用同一請求／重試協調邏輯，但不帶 token；其他公開 API 受益；`NovelRepository` 走 `MangaApiClient.getResults` 同樣受益。
- 限制：只影響 API 請求；閱讀圖片／封面由 Glide 直接連 CDN，不保證走行動網路，若使用者要全部走行動網路需自行關閉 Wi-Fi。

### 4. 請求節流與主機策略（`MangaApiClient.kt`）

- 將單次網路請求抽取為可注入的傳輸函式（預設 `HttpURLConnection`），以單元測試重試流程。
- 動態主機：
  - 快取 `/api/v3/system/network2?platform=3` 的 `results.api`（可能是 `[["host"],["host"]]` 或 `[["host"]]`），TTL 30 分鐘，存於 `filesDir` 快取或 SharedPreferences。
  - 有效主機順序：動態主機（去重）→ 現有 `HOSTS` 靜態清單；新增 `api.copy202601.com` 至靜態 fallback。
  - 動態更新用低階請求，失敗忽略且不遞迴觸發 fallback；不因動態更新失敗中斷主要請求。
- 請求節流（僅實際發出網路請求時）：
  - Wi-Fi 最短間隔 500ms；其他網路 200ms；由 process 內同步器控制。
  - 快取命中不觸發節流。
- 風控處理：
  - 210 或 `code=200` 且 `results` 為 null/缺失（軟風控）都走統一風控處理，不再把 210 當一般錯誤繼續跑完全部主機。
  - 一般網路例外（timeout/reset）仍可依序換下一台主機，但最多 3 台，避免無限等待。
  - 210 最多在行動網路路徑嘗試 1 次輪替重試；Wi-Fi 不重試，直接冷卻。
- 快取 key 維持 `mode|version|path?query`，避免不同指紋重複快取；現有 TTL 保留。

### 5. 設定與診斷 UI

- `MangaSettingsActivity` / `activity_manga_settings.xml`：
  - 新增「210 時改用行動網路重試」開關（Spinner 開啟／關閉，預設開啟）。
  - 新增「重置網路指紋與冷卻」按鈕：呼叫 `resetIdentity()` + 清除風險冷卻 + 清除動態主機快取。
  - 既有「偽裝版本」「網路模式」保留。
- `MangaApiTestActivity`：
  - 顯示目前傳輸類型（Wi-Fi／行動網路）與目前指紋摘要，方便實機確認。
  - 測試仍使用 `getResults`，可觀察 210 與輪替結果。

### 6. 單元測試

- 指紋格式與遷移：`device` / `deviceInfo` / `pseudoid` 格式、舊 `"Android-generic"` 遷移、輪替後不相同、封鎖清單上限。
- 風險政策：Wi-Fi 冷卻時間計算（伺服器秒數／小時、預設 5→15→30→60 分鐘）、Wi-Fi 網路改變重置、成功清除 strike、冷卻期間快速失敗。
- 傳輸 fallback：以假傳輸驗證 210 不跑完全部主機、Wi-Fi 冷卻不發請求、行動網路輪替重試一次、軟風控處理、一般網路錯誤最多 3 台。
- 動態主機解析：`results.api` 嵌套格式解析與去重合併。
- 更新現有 `MangaHeadersTest` 的 `generateDevice()` 格式期待。

## 已知風險

- 官方 3.1.2 真實指紋格式仍屬第三方觀察，需用實機 API 測試確認。
- 同一 Wi-Fi 下若行動網路未開啟或裝置未列出蜂窩網路，只能依賴冷卻與提示。
- 210 為伺服器端黑箱，無法保證策略一定解除限制。
- 圖片 CDN 請求不在本次統一導流範圍內。
