# 原生 App 210 風控多層備援 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 讓 `:nativeapp` 遇到 210/軟風控時，不再硬打同一個 IP 與指紋：Wi-Fi 進持久冷卻，有行動網路時可重試，並具備指紋輪替、動態主機與節流。

**Architecture:** 以 `MangaIdentityStore` 管理正規化指紋與封鎖清單；`MangaRisk` 放純政策（等待秒數解析、冷卻計算、風控動作決策、節流）與 Android SharedPreferences/ConnectivityManager 包裝；`MangaHosts` 解析 `system/network2` 並合併靜態主機；`MangaApiClient` 以單一 `requestEnvelopeWithFallback()` 處理所有 GET/POST、風控分支與行動網路重試；設定頁新增開關與重置按鈕。

**Tech Stack:** Kotlin Android（minSdk 23、compileSdk 36）、SharedPreferences、ConnectivityManager、JUnit 4、org.json；不可新增依賴。

**Spec:** `docs/superpowers/specs/2026-12-31-native-risk-control-fallback-design.md`

## Global Constraints

- 不可修改手機系統網路設定：不呼叫 `bindProcessToNetwork`、不切飛航模式／Wi-Fi／行動數據、不改 Proxy／VPN。
- 不可新增第三方依賴；不實作帳號池、自動註冊、廣告偽造。
- 所有網路請求仍走既有同步 `Thread`／coroutine IO 呼叫端，不在主執行緒新增阻塞。
- 文件與程式只做本地 commit，不 push。
- ADB 測試端點：`192.168.216.3:37973`；只可 install／logcat／UI 操作，不可下任何網路設定指令。
- 保留現有快取 TTL 與靜態主機 fallback；`versioncode`、簽章與 `umstring` 行為不變。

## Review Focus

- VPN 作用中時 `TRANSPORT_VPN` 沒有直接帶出底層 Wi-Fi／行動網路，需從 `allNetworks` 推斷，判定錯誤會導致冷卻或行動網路重試行為不對。
- Wi-Fi 冷卻期間若有快取，應先回傳快取，不因冷卻失敗；無快取才快速失敗。
- 伺服器訊息沒有可解析等待秒數或為「1小時」時，冷卻分別走預設 5/15/30/60 分鐘與 3600 秒。
- 沒有行動網路、使用者關閉行動網路重試、或 `Network.openConnection` 失敗時，不可卡住或重跑完整 host 清單。
- 舊安裝已有 `Android-generic` 或舊 16 碼 device，首次升級要自動遷移，且不可把有效 pseudoid 一併清掉。

---

### Task 1: 指紋格式正規化與封鎖清單

**Files:**
- Modify: `nativeapp/src/main/java/top/fumiama/copymanga/manga/MangaHeaders.kt`
- Modify: `nativeapp/src/test/java/top/fumiama/copymanga/MangaHeadersTest.kt`

**Interfaces:**
- Consumes: 現有 `MangaIdentity`、`MangaIdentityStore.spoofIdentity()`、`traditionalIdentity()`
- Produces:
  - `MangaIdentityStore.rotateSpoofIdentity(): MangaIdentity`
  - `MangaIdentityStore.resetIdentity(): Unit`
  - `MangaIdentityStore.Companion.isValidDevice(String): Boolean`
  - `MangaIdentityStore.Companion.isValidDeviceInfo(String): Boolean`
  - `MangaIdentityStore.Companion.isValidPseudoId(String): Boolean`
  - `MangaIdentityStore.Companion.encodeBlockedKey(MangaIdentity): String`
  - `MangaIdentityStore.Companion.addBlockedKey(List<String>, String, Int = 30): List<String>`
  - `MangaIdentityStore.generateDevice()` 改為 `[A-Z]{2}\d[A-Z]\.\d{6}\.\d{3}`

- [ ] **Step 1: 更新 `MangaHeadersTest` 新增格式／驗證／封鎖清單測試**

```kotlin
@Test fun generatedDeviceMatchesObservedFormat() {
    val device = MangaIdentityStore.generateDevice()
    assertTrue(device.matches(Regex("[A-Z]{2}\\d[A-Z]\\.\\d{6}\\.\\d{3}")))
    assertNotEquals(device, MangaIdentityStore.generateDevice())
}
@Test fun validatorsRejectLegacyGenericValues() {
    assertFalse(MangaIdentityStore.isValidDevice("device1234567890"))
    assertFalse(MangaIdentityStore.isValidDeviceInfo("Android-generic"))
    assertTrue(MangaIdentityStore.isValidDeviceInfo("1234567V-1234"))
    assertTrue(MangaIdentityStore.isValidPseudoId("abcdef0123456789"))
}
@Test fun blockedKeysDeduplicateAndKeepNewest30() {
    var list = emptyList<String>()
    for (i in 1..31) list = MangaIdentityStore.addBlockedKey(list, "k$i")
    assertEquals(30, list.size)
    assertEquals("k2", list.first())
    assertEquals("k31", list.last())
    assertEquals(list, MangaIdentityStore.addBlockedKey(list, "k31"))
}
```

- [ ] **Step 2: 執行測試確認 RED**

Run: `$env:JAVA_HOME = "D:\CODE\copymangaweb\Toolchain\jdk\jdk-17.0.19+10"; .\gradlew.bat :nativeapp:testDebugUnitTest --tests "top.fumiama.copymanga.MangaHeadersTest"`
Expected: 編譯失敗（新方法不存在）。

- [ ] **Step 3: 實作 `MangaHeaders.kt`**

- `generateDevice()`：2 個 A-Z + 1 數字 + 1 個 A-Z + `.` + 6 數字 + `.` + 3 數字。
- `spoofIdentity()`：讀取 prefs `device` / `device_info` / `pseudoid`，任一不存在或不符合 validator 時重新生成並寫回；有效 `pseudoid` 保留。
- `blocked_identities` 以換行分隔存放；`rotateSpoofIdentity()` 先 `encodeBlockedKey(old)`，`addBlockedKey` 上限 30，再生成不重複的新 `MangaIdentity` 並持久化。
- `resetIdentity()` 移除 `device`、`device_info`、`pseudoid`、`blocked_identities`。
- `traditionalIdentity()` 使用新 `generateDevice()`。
- 更新既有測試 `traditionalIdentityFormatAndRandomness`：device 改驗 `[A-Z]{2}\d[A-Z]\.\d{6}\.\d{3}`，移除舊 `[0-9A-Za-z]{16}` 期待。

- [ ] **Step 4: 執行測試確認 GREEN**

Run: 同上。
Expected: PASS。

- [ ] **Step 5: Commit**

```powershell
git -C source add nativeapp/src/main/java/top/fumiama/copymanga/manga/MangaHeaders.kt nativeapp/src/test/java/top/fumiama/copymanga/MangaHeadersTest.kt
git -C source commit -m "正規化指紋格式並加入指紋輪替與封鎖清單"
```

---

### Task 2: 等待秒數解析、風險政策、冷卻儲存與節流

**Files:**
- Create: `nativeapp/src/main/java/top/fumiama/copymanga/manga/MangaRisk.kt`
- Modify: `nativeapp/src/main/java/top/fumiama/copymanga/manga/MangaResponseParser.kt`
- Create: `nativeapp/src/test/java/top/fumiama/copymanga/MangaRiskTest.kt`
- Modify: `nativeapp/src/test/java/top/fumiama/copymanga/MangaCoreTest.kt`

**Interfaces:**
- Consumes: `MangaApiException.waitSeconds`、`Context`、`ConnectivityManager`
- Produces:
  - `MangaResponseParser.parseWaitSeconds(String): Int?`
  - `enum class MangaTransport { WIFI, CELLULAR, OTHER }`
  - `data class MangaNetworkState(MangaTransport, String?, Boolean)`（transport、networkKey、cellularAvailable）
  - `enum class MangaRiskAction { RETRY_CELLULAR, WIFI_COOLDOWN, ROTATE_RETRY, FAIL }`
  - `object MangaRiskPolicy`：`DEFAULT_BACKOFF_MS`、`cooldownMs(Int, Int?): Long`、`remainingMs(Long, Long): Long`、`action(MangaTransport, Boolean, Boolean, Boolean, Boolean): MangaRiskAction`
  - `class MangaRiskStore(Context, () -> Long = System::currentTimeMillis)`：`networkState()`、`cellularNetwork(): Network?`、`cooldownRemainingMs()`、`registerWifiRisk(Int?): Long`、`clearWifiRisk()`、`reset()`
  - `class MangaRequestPacer(() -> Long = ..., (Long) -> Unit = ...)`：`await(MangaTransport)`

- [ ] **Step 1: 新增 `MangaRiskTest` 並更新 `MangaCoreTest`**

```kotlin
@Test fun waitSecondsParsesSecondsMinutesHours() {
    assertEquals(42, MangaResponseParser.parseWaitSeconds("Expected available in 42 seconds"))
    assertEquals(300, MangaResponseParser.parseWaitSeconds("請等待5分鐘"))
    assertEquals(3600, MangaResponseParser.parseWaitSeconds("請等待1小時，限制會自動解除"))
}
@Test fun cooldownUsesServerWaitOrFallsBackEscalating() {
    assertEquals(42_000L, MangaRiskPolicy.cooldownMs(1, 42))
    assertEquals(3_600_000L, MangaRiskPolicy.cooldownMs(1, 3600))
    assertEquals(300_000L, MangaRiskPolicy.cooldownMs(1, null))
    assertEquals(900_000L, MangaRiskPolicy.cooldownMs(2, null))
    assertEquals(3_600_000L, MangaRiskPolicy.cooldownMs(9, null))
}
@Test fun riskActionMatrix() {
    assertEquals(MangaRiskAction.RETRY_CELLULAR, MangaRiskPolicy.action(WIFI, true, true, false, false))
    assertEquals(MangaRiskAction.WIFI_COOLDOWN, MangaRiskPolicy.action(WIFI, true, true, true, false))
    assertEquals(MangaRiskAction.WIFI_COOLDOWN, MangaRiskPolicy.action(WIFI, false, true, false, false))
    assertEquals(MangaRiskAction.WIFI_COOLDOWN, MangaRiskPolicy.action(WIFI, true, false, false, false))
    assertEquals(MangaRiskAction.ROTATE_RETRY, MangaRiskPolicy.action(CELLULAR, true, true, false, false))
    assertEquals(MangaRiskAction.FAIL, MangaRiskPolicy.action(CELLULAR, true, true, false, true))
    assertEquals(MangaRiskAction.ROTATE_RETRY, MangaRiskPolicy.action(OTHER, false, false, false, false))
}
@Test fun pacerEnforcesWifiAndOtherIntervals() {
    var now = 0L; val slept = mutableListOf<Long>()
    val pacer = MangaRequestPacer({ now }, { slept += it; now += it })
    pacer.await(MangaTransport.WIFI)       // first immediate
    pacer.await(MangaTransport.WIFI)       // sleep 500
    pacer.await(MangaTransport.CELLULAR)   // sleep 200
    assertEquals(listOf(500L, 200L), slept)
}
```

- [ ] **Step 2: 執行測試確認 RED**

Run: `.\gradlew.bat :nativeapp:testDebugUnitTest --tests "top.fumiama.copymanga.MangaRiskTest" --tests "top.fumiama.copymanga.MangaCoreTest"`
Expected: 新類別／方法不存在。

- [ ] **Step 3: 實作 `MangaResponseParser.parseWaitSeconds` 與 `MangaRisk.kt`**

- 等待解析順序：秒（`seconds?`／`秒`）→ 分（`minutes?`／`分鐘`／`分钟`）*60 → 小時（`hours?`／`小時`／`小时`）*3600；`toException()` 改用 `parseWaitSeconds()`。
- `MangaRiskPolicy.cooldownMs`：有正數 `waitSeconds` 時回傳 `waitSeconds * 1000L`；否則用 `DEFAULT_BACKOFF_MS[strikes-1 clamped 0..3]`（5、15、30、60 分鐘）。
- `MangaRiskPolicy.action` 依 `MangaTransport` 與已重試旗標回傳上列矩陣的動作。
- `MangaRiskStore`：SharedPreferences `manga_risk`；`networkState()` 用 `ConnectivityManager` active/all networks，VPN 時從 `allNetworks` 推斷底層 Wi-Fi／蜂窩；`cellularNetwork()` 回傳有 `TRANSPORT_CELLULAR` + `NET_CAPABILITY_INTERNET` 的 Network；`cooldownRemainingMs()` 僅在 Wi-Fi 且 networkKey 與儲存相同時回傳剩餘，不同則清除；`registerWifiRisk()` 累加 strikes 並持久化等待時間。
- `MangaRequestPacer.await()` `@Synchronized`；Wi-Fi 500ms、其他 200ms；第一次不等待。

- [ ] **Step 4: 執行測試確認 GREEN**

Run: 同上（含 `MangaRiskTest`、`MangaCoreTest`）。
Expected: PASS。

- [ ] **Step 5: Commit**

```powershell
git -C source add nativeapp/src/main/java/top/fumiama/copymanga/manga/MangaRisk.kt nativeapp/src/main/java/top/fumiama/copymanga/manga/MangaResponseParser.kt nativeapp/src/test/java/top/fumiama/copymanga/MangaRiskTest.kt nativeapp/src/test/java/top/fumiama/copymanga/MangaCoreTest.kt
git -C source commit -m "加入風控冷卻政策、等待解析與請求節流"
```

---

### Task 3: 動態主機解析與快取

**Files:**
- Create: `nativeapp/src/main/java/top/fumiama/copymanga/manga/MangaHosts.kt`
- Create: `nativeapp/src/test/java/top/fumiama/copymanga/MangaHostsTest.kt`

**Interfaces:**
- Produces:
  - `object MangaHosts`：`STATIC: List<String>`、`parseNetwork2(String): List<String>`、`merge(List<String>, List<String> = STATIC): List<String>`
  - `class MangaHostStore(Context, () -> Long = System::currentTimeMillis)`：`hosts(): List<String>`、`shouldRefresh(Long = 30 * 60 * 1000L): Boolean`、`save(String): Unit`、`markChecked(): Unit`、`reset(): Unit`

- [ ] **Step 1: 新增 `MangaHostsTest`**

```kotlin
@Test fun parseNetwork2ReadsNestedArraysAndStrings() {
    val body = """{"code":200,"results":{"api":[["api.copy202601.com"],["api.copy202601.com"],"api.mangacopy.com"]}}"""
    assertEquals(listOf("api.copy202601.com", "api.mangacopy.com"), MangaHosts.parseNetwork2(body))
}
@Test fun parseNetwork2IgnoresMalformedAndInvalidHosts() {
    assertEquals(emptyList<String>(), MangaHosts.parseNetwork2("not json"))
    val body = """{"results":{"api":[["bad host!"],["good.example.com"]]}}"""
    assertEquals(listOf("good.example.com"), MangaHosts.parseNetwork2(body))
}
@Test fun mergePutsDynamicFirstAndDeduplicates() {
    val merged = MangaHosts.merge(listOf("b.example.com", "a.example.com"), listOf("a.example.com", "c.example.com"))
    assertEquals(listOf("b.example.com", "a.example.com", "c.example.com"), merged)
}
```

- [ ] **Step 2: 執行測試確認 RED**

Run: `.\gradlew.bat :nativeapp:testDebugUnitTest --tests "top.fumiama.copymanga.MangaHostsTest"`
Expected: 類別不存在。

- [ ] **Step 3: 實作 `MangaHosts.kt`**

- `STATIC` 保留現有 9 個主機，另加 `api.copy202601.com`、`api.mangacopy.com`。
- `parseNetwork2()` 解析 `results.api`，支援 `JSONArray` 巢狀與字串項目；以 `^[A-Za-z0-9.-]+$` 過濾並去重。
- `MangaHostStore` 用 SharedPreferences `manga_hosts`：`dynamic_hosts`（換行分隔）、`checked_at`；`save()` 只在解析到非空清單時覆寫動態主機與 `checked_at`；`markChecked()` 只更新 `checked_at`；`reset()` 清除全部。

- [ ] **Step 4: 執行測試確認 GREEN**

Run: 同上。
Expected: PASS。

- [ ] **Step 5: Commit**

```powershell
git -C source add nativeapp/src/main/java/top/fumiama/copymanga/manga/MangaHosts.kt nativeapp/src/test/java/top/fumiama/copymanga/MangaHostsTest.kt
git -C source commit -m "加入 network2 動態主機解析與快取"
```

---

### Task 4: `MangaApiClient` 多層 fallback 與行動網路重試

**Files:**
- Modify: `nativeapp/src/main/java/top/fumiama/copymanga/manga/MangaApiClient.kt`

**Interfaces:**
- Consumes: Task 1–3 的所有新 API。
- Produces:
  - `MangaApiClient.resetNetworkState(): Unit`
  - private `requestEnvelopeWithFallback(method: String, path: String, query: String, body: String?, version: String, mode: MangaNetworkMode, token: String?): JSONObject`
  - 設定鍵 `mangaCellularRetry`（預設 `true`，字串 `"true"`／`"false"`）

- [ ] **Step 1: 實作低階連線與 fallback helper**

- `openConnection(url, headers, network, timeoutMs)`：`network?.openConnection(URL(url)) as HttpURLConnection`，否則 `URL(url).openConnection() as HttpURLConnection`；設定 method、headers、`doOutput`（POST）、timeouts。
- `requestText(...)`：寫入 form body（如有），讀 status 與 UTF-8 body，回傳 `Pair<Int, String>`；每次實際請求前呼叫 `pacer.await(目標 transport)`（`network != null` 視為 CELLULAR，否則 `riskStore.networkState().transport`）。
- `refreshHostsIfDue(version, mode)`：`hostStore.shouldRefresh()` 時用 `MangaHosts.STATIC.take(2)` 以短 timeout（5s/8s）直接請求 `/api/v3/system/network2?platform=3`；成功 `hostStore.save(body)`，失敗 `hostStore.markChecked()`；整體 `runCatching`，不可遞迴呼叫 fallback。
- `requestEnvelopeWithFallback()`：
  - 先檢查 `riskStore.cooldownRemainingMs() > 0`，若在 Wi-Fi 冷卻中直接丟出 `MangaApiException(null, 210, "Wi-Fi 線路風控冷卻中，剩餘 N 分鐘；可改用行動網路重試", riskControlled = true)`，不發請求。
  - 取 `hostStore.hosts()`，必要時 `refreshHostsIfDue()` 後重取。
  - 取目前 identity（spoof：`spoofIdentity()`；traditional：`traditionalIdentity()`）與 headers（login `token=null`，getResults 帶 session token）。
  - 最多 3 次實際網路嘗試；一般網路例外或非風控 API 錯誤換下一台 host（`(hostIndex + 1) % hosts.size`），保留 `lastError`。
  - 回應 `MangaResponseParser.parseEnvelope()` 後若 `results` 非物件/null，視為軟風控（建立 `MangaApiException(..., riskControlled = true)`）走風控分支。
  - 風控分支：呼叫 `riskStore.networkState()` 與 `MangaRiskPolicy.action(state.transport, cellularRetryEnabled(), state.cellularAvailable, cellularRetried, otherRetried)`：
    - `RETRY_CELLULAR`：`cellularRetried = true`；抓 `riskStore.cellularNetwork()`；若為 null 則轉 `WIFI_COOLDOWN`；spoof 模式先 `rotateSpoofIdentity()` 並重建 headers；以 `network = cellular` 重打同一個 URL；成功回傳 envelope，失敗依錯誤類型轉冷卻或丟出。
    - `WIFI_COOLDOWN`：`durationMs = riskStore.registerWifiRisk(error.waitSeconds)`；spoof 模式呼叫 `rotateSpoofIdentity()` 標記舊指紋封鎖；丟出 `MangaApiException(error.httpStatus, error.code, wifiCooldownMessage(durationMs, error.message), waitSeconds = (durationMs / 1000).toInt(), riskControlled = true)`。
    - `ROTATE_RETRY`：`otherRetried = true`；spoof 模式 `rotateSpoofIdentity()` 重建 headers；host 換下一台；`Thread.sleep(300)`；continue。
    - `FAIL`：丟出原 `MangaApiException`。
  - 成功時若目前 transport 為 WIFI，呼叫 `riskStore.clearWifiRisk()`。
- `getResults()`：
  - 快取查詢維持最前面（冷卻中仍可回快取）。
  - 快取未命中時呼叫 `requestEnvelopeWithFallback("GET", path, query, null, version, mode, sessionStore.loadToken())`；解出 `results`，寫快取後回傳。
  - 移除舊的 `for (host in hosts)` 風控也照跑的迴圈。
- `login()`：表單 body 與 headers 改用 `requestEnvelopeWithFallback("POST", "/api/v3/login", "", body, version, mode, null)`；失敗仍丟最後例外，成功解析 token 與儲存邏輯不變。
- `resetNetworkState()`：呼叫 `identityStore.resetIdentity()`、`riskStore.reset()`、`hostStore.reset()`。
- 必要 import：`android.net.Network`、`android.net.NetworkCapabilities`、`android.net.ConnectivityManager`（若需要）。不新增 Manifest 權限（已有 `ACCESS_NETWORK_STATE`）。

- [ ] **Step 2: 編譯與既有測試**

Run: `.\gradlew.bat :nativeapp:testDebugUnitTest :nativeapp:assembleDebug`
Expected: BUILD SUCCESSFUL，所有單元測試通過。

- [ ] **Step 3: Commit**

```powershell
git -C source add nativeapp/src/main/java/top/fumiama/copymanga/manga/MangaApiClient.kt
git -C source commit -m "網路層加入風控冷卻、行動網路重試與動態主機 fallback"
```

---

### Task 5: 設定頁、API 測試頁與實機安裝

**Files:**
- Modify: `nativeapp/src/main/res/layout/activity_manga_settings.xml`
- Modify: `nativeapp/src/main/java/top/fumiama/copymanga/activity/MangaSettingsActivity.kt`
- Modify: `nativeapp/src/main/java/top/fumiama/copymanga/activity/MangaApiTestActivity.kt`

**Interfaces:**
- Consumes: `MangaApiClient.resetNetworkState()`、`MangaRiskStore.networkState()`
- Produces: 設定項 `mangaCellularRetry`；按鈕「重置網路指紋與冷卻」

- [ ] **Step 1: 設定頁 UI**

- `activity_manga_settings.xml` 在「偽裝版本」後新增：
  - TextView「210 行動網路重試」
  - `Spinner android:id="@+id/settingsCellularRetry"`
  - `Button android:id="@+id/settingsResetIdentity"` 文字「重置網路指紋與冷卻」
- `MangaSettingsActivity`：
  - `cellularRetryValues = arrayOf("true", "false")`
  - `add(binding.settingsCellularRetry, "mangaCellularRetry", cellularRetryValues, arrayOf("開啟：210 時以行動網路重試 API", "關閉：只用目前網路"), "true")`
  - 按鈕 click：`MangaApiClient(this).resetNetworkState()` 後 Toast「已重置網路指紋、冷卻與主機快取」。

- [ ] **Step 2: API 測試頁顯示狀態**

- `MangaApiTestActivity.runTests()` 開頭加入目前 `MangaRiskStore(this).networkState()` 顯示：
  - `傳輸：${state.transport}`、`行動網路可用：${state.cellularAvailable}`、`目前指紋：${spoof.deviceInfo} / ${spoof.device}`。
- 其餘測試案例不變。

- [ ] **Step 3: 建置、測試與安裝**

Run:
```powershell
$env:JAVA_HOME = "D:\CODE\copymangaweb\Toolchain\jdk\jdk-17.0.19+10"
.\gradlew.bat :nativeapp:testDebugUnitTest :nativeapp:assembleDebug
D:\CODE\copymangaweb\Toolchain\android-sdk\platform-tools\adb.exe devices -l
D:\CODE\copymangaweb\Toolchain\android-sdk\platform-tools\adb.exe -s 192.168.216.3:37973 install -r nativeapp\build\outputs\apk\debug\nativeapp-debug.apk
```
Expected: 測試全過、BUILD SUCCESSFUL、`Success`；不執行任何 `settings put`、`svc`、proxy、VPN 或 Wi-Fi 指令。

- [ ] **Step 4: Commit**

```powershell
git -C source add nativeapp/src/main/res/layout/activity_manga_settings.xml nativeapp/src/main/java/top/fumiama/copymanga/activity/MangaSettingsActivity.kt nativeapp/src/main/java/top/fumiama/copymanga/activity/MangaApiTestActivity.kt
git -C source commit -m "設定頁加入行動網路重試開關與網路狀態重置"
```
