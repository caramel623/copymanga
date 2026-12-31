package top.fumiama.copymanga.manga

import android.content.Context
import android.net.Network
import android.util.Base64
import org.json.JSONObject
import top.fumiama.copymanga.tool.LocalCredentialStore
import top.fumiama.copymanga.tool.MangaSessionStore
import top.fumiama.copymanga.tool.PropertiesTools
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class MangaApiClient(private val context: Context) {
    private val appContext = context.applicationContext
    private val identityStore = MangaIdentityStore(appContext)
    private val sessionStore = MangaSessionStore(appContext)
    private val cache = MangaCache(File(appContext.filesDir, "manga-api-cache"))
    private val hostStore = MangaHostStore(appContext)
    private val riskStore = MangaRiskStore(appContext)
    private val pacer = MangaRequestPacer.shared

    private fun settings() = PropertiesTools(File(appContext.filesDir, "settings.properties"))

    fun networkMode(): MangaNetworkMode =
        if (settings()["mangaNetworkMode"] == "traditional") MangaNetworkMode.TRADITIONAL
        else MangaNetworkMode.SPOOF

    fun spoofVersion(): String =
        settings()["mangaSpoofVersion"].takeIf { it != "null" && it.isNotBlank() } ?: "3.1.2"

    private fun cellularRetryEnabled(): Boolean = settings()["mangaCellularRetry"] != "false"

    fun resetNetworkState() {
        identityStore.resetIdentity()
        riskStore.reset()
        hostStore.reset()
    }

    fun getResults(
        path: String,
        params: Map<String, String> = emptyMap(),
        cacheTtlMs: Long = 0,
        forceRefresh: Boolean = false,
        versionOverride: String? = null,
        identityOverride: MangaIdentity? = null,
        includeSignature: Boolean = true,
        hosts: List<String> = HOSTS
    ): JSONObject {
        val query = params.toSortedMap().entries.joinToString("&") {
            "${encode(it.key)}=${encode(it.value)}"
        }
        if (versionOverride != null || identityOverride != null || !includeSignature || hosts != HOSTS) {
            return rawGetResults(
                path, query, cacheTtlMs, forceRefresh, versionOverride, identityOverride, includeSignature, hosts
            )
        }
        val version = spoofVersion()
        val mode = networkMode()
        val cacheKey = "$mode|$version|$path?$query"
        if (cacheTtlMs > 0 && !forceRefresh) {
            cache.get(cacheKey, cacheTtlMs)?.let { body ->
                runCatching { return MangaResponseParser.parseEnvelope(body, 200).optJSONObject("results") ?: JSONObject() }
            }
        }
        val envelope = requestEnvelopeWithFallback("GET", path, query, null, version, mode, sessionStore.loadToken())
        val results = envelope.optJSONObject("results") ?: JSONObject()
        if (cacheTtlMs > 0) cache.put(cacheKey, envelope.toString())
        return results
    }

    private fun rawGetResults(
        path: String,
        query: String,
        cacheTtlMs: Long,
        forceRefresh: Boolean,
        versionOverride: String?,
        identityOverride: MangaIdentity?,
        includeSignature: Boolean,
        hosts: List<String>
    ): JSONObject {
        val version = versionOverride ?: spoofVersion()
        val mode = networkMode()
        val cacheKey = "$mode|$version|$path?$query"
        if (cacheTtlMs > 0 && !forceRefresh) {
            cache.get(cacheKey, cacheTtlMs)?.let { body ->
                runCatching { return MangaResponseParser.parseEnvelope(body, 200).optJSONObject("results") ?: JSONObject() }
            }
        }
        val identity = identityOverride ?: when (mode) {
            MangaNetworkMode.SPOOF -> identityStore.spoofIdentity()
            MangaNetworkMode.TRADITIONAL -> identityStore.traditionalIdentity()
        }
        val headers = MangaHeaders.buildHeaders(
            version = version,
            identity = identity,
            token = sessionStore.loadToken(),
            includeSignature = includeSignature
        )
        var lastError: Exception? = null
        for (host in hosts) {
            val url = "https://$host$path" + if (query.isBlank()) "" else "?$query"
            try {
                val (status, text) = requestText("GET", url, headers)
                val envelope = MangaResponseParser.parseEnvelope(text, status)
                val results = envelope.optJSONObject("results") ?: JSONObject()
                if (cacheTtlMs > 0) cache.put(cacheKey, envelope.toString())
                return results
            } catch (error: Exception) {
                lastError = error
            }
        }
        throw lastError ?: MangaApiException(null, null, "無法連線漫畫 API")
    }

    private fun requestEnvelopeWithFallback(
        method: String,
        path: String,
        query: String,
        body: String?,
        version: String,
        mode: MangaNetworkMode,
        token: String?
    ): JSONObject {
        throwIfWifiCooldown()
        var hosts = hostStore.hosts()
        if (hostStore.shouldRefresh()) {
            refreshHostsIfDue(version, mode)
            hosts = hostStore.hosts()
        }
        if (hosts.isEmpty()) hosts = MangaHosts.STATIC
        var identity = when (mode) {
            MangaNetworkMode.SPOOF -> identityStore.spoofIdentity()
            MangaNetworkMode.TRADITIONAL -> identityStore.traditionalIdentity()
        }
        var headers = MangaHeaders.buildHeaders(version = version, identity = identity, token = token)
        fun urlFor(host: String): String =
            "https://$host$path" + if (query.isBlank()) "" else "?$query"

        var hostIndex = 0
        var attempts = 0
        var cellularRetried = false
        var otherRetried = false
        var lastError: Exception? = null
        while (attempts < MAX_HOST_ATTEMPTS) {
            val url = urlFor(hosts[hostIndex % hosts.size])
            attempts++
            try {
                val (status, text) = requestText(method, url, headers, body)
                val envelope = parseEnvelopeChecked(status, text)
                if (riskStore.networkState().transport == MangaTransport.WIFI) riskStore.clearWifiRisk()
                return envelope
            } catch (error: MangaApiException) {
                lastError = error
                if (!error.riskControlled) {
                    hostIndex++
                    continue
                }
                val state = riskStore.networkState()
                when (MangaRiskPolicy.action(
                    state.transport,
                    cellularRetryEnabled(),
                    state.cellularAvailable,
                    cellularRetried,
                    otherRetried
                )) {
                    MangaRiskAction.RETRY_CELLULAR -> {
                        cellularRetried = true
                        val cellular = riskStore.cellularNetwork()
                        if (cellular == null) {
                            val durationMs = riskStore.registerWifiRisk(error.waitSeconds)
                            if (mode == MangaNetworkMode.SPOOF) identityStore.rotateSpoofIdentity()
                            throw wifiCooldownException(durationMs, error)
                        }
                        if (mode == MangaNetworkMode.SPOOF) {
                            identity = identityStore.rotateSpoofIdentity()
                            headers = MangaHeaders.buildHeaders(version = version, identity = identity, token = token)
                        }
                        try {
                            val (status, text) = requestText(method, url, headers, body, cellular)
                            return parseEnvelopeChecked(status, text)
                        } catch (cellError: MangaApiException) {
                            lastError = cellError
                            if (cellError.riskControlled) {
                                val durationMs = riskStore.registerWifiRisk(cellError.waitSeconds ?: error.waitSeconds)
                                if (mode == MangaNetworkMode.SPOOF) {
                                    identityStore.rotateSpoofIdentity()
                                }
                                throw wifiCooldownException(durationMs, cellError)
                            }
                            throw cellError
                        } catch (cellError: Exception) {
                            lastError = cellError
                            val durationMs = riskStore.registerWifiRisk(error.waitSeconds)
                            if (mode == MangaNetworkMode.SPOOF) identityStore.rotateSpoofIdentity()
                            throw wifiCooldownException(durationMs, error)
                        }
                    }
                    MangaRiskAction.WIFI_COOLDOWN -> {
                        val durationMs = riskStore.registerWifiRisk(error.waitSeconds)
                        if (mode == MangaNetworkMode.SPOOF) identityStore.rotateSpoofIdentity()
                        throw wifiCooldownException(durationMs, error)
                    }
                    MangaRiskAction.ROTATE_RETRY -> {
                        otherRetried = true
                        if (mode == MangaNetworkMode.SPOOF) {
                            identity = identityStore.rotateSpoofIdentity()
                            headers = MangaHeaders.buildHeaders(version = version, identity = identity, token = token)
                        }
                        hostIndex++
                        runCatching { Thread.sleep(300) }
                        if (attempts >= MAX_HOST_ATTEMPTS) throw error
                        continue
                    }
                    MangaRiskAction.FAIL -> throw error
                }
            } catch (error: Exception) {
                lastError = error
                hostIndex++
            }
        }
        throw lastError ?: MangaApiException(null, null, "無法連線漫畫 API")
    }

    private fun parseEnvelopeChecked(status: Int, text: String): JSONObject {
        val envelope = MangaResponseParser.parseEnvelope(text, status)
        if (envelope.optJSONObject("results") == null) {
            throw MangaApiException(status, envelope.optInt("code", 200), "API 回應缺少 results", null, true)
        }
        return envelope
    }

    private fun requestText(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: String? = null,
        network: Network? = null,
        connectTimeoutMs: Int = 15000,
        readTimeoutMs: Int = 30000
    ): Pair<Int, String> {
        val transport = if (network != null) MangaTransport.CELLULAR else riskStore.networkState().transport
        pacer.await(transport)
        val connection = (if (network != null) {
            network.openConnection(URL(url))
        } else {
            URL(url).openConnection()
        } as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            headers.forEach { (key, value) -> setRequestProperty(key, value) }
        }
        try {
            if (body != null) {
                connection.doOutput = true
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            return status to text
        } finally {
            connection.disconnect()
        }
    }

    private fun refreshHostsIfDue(version: String, mode: MangaNetworkMode) {
        if (!hostStore.shouldRefresh()) return
        val identity = when (mode) {
            MangaNetworkMode.SPOOF -> identityStore.spoofIdentity()
            MangaNetworkMode.TRADITIONAL -> identityStore.traditionalIdentity()
        }
        val headers = MangaHeaders.buildHeaders(version = version, identity = identity, token = null)
        for (host in MangaHosts.STATIC.take(2)) {
            val saved = runCatching {
                val (status, text) = requestText(
                    "GET", "https://$host/api/v3/system/network2?platform=3", headers,
                    connectTimeoutMs = 5000, readTimeoutMs = 8000
                )
                if (status in 200..299 && MangaHosts.parseNetwork2(text).isNotEmpty()) {
                    hostStore.save(text)
                    true
                } else false
            }.getOrDefault(false)
            if (saved) return
        }
        hostStore.markChecked()
    }

    private fun throwIfWifiCooldown() {
        val remaining = riskStore.cooldownRemainingMs()
        if (remaining > 0L) {
            throw MangaApiException(
                null, 210,
                "Wi-Fi 線路風控冷卻中（剩餘 ${formatRemaining(remaining)}），可切換行動網路後重試。",
                ((remaining + 999) / 1000).toInt(),
                true
            )
        }
    }

    private fun wifiCooldownException(durationMs: Long, cause: MangaApiException?): MangaApiException {
        val detail = cause?.message?.takeIf { it.isNotBlank() }?.let { " 原訊息：${it.take(100)}" }.orEmpty()
        return MangaApiException(
            cause?.httpStatus,
            cause?.code ?: 210,
            "Wi-Fi 線路已進入風控冷卻（剩餘 ${formatRemaining(durationMs)}），可切換行動網路後重試。$detail",
            (durationMs / 1000).toInt().coerceAtLeast(1),
            true
        )
    }

    private fun formatRemaining(ms: Long): String {
        val totalSeconds = (ms + 999) / 1000
        val minutes = totalSeconds / 60
        val seconds = totalSeconds % 60
        return if (minutes > 0) "${minutes} 分 ${seconds} 秒" else "${seconds} 秒"
    }

    fun comic(pathWord: String, forceRefresh: Boolean = false): MangaComicDetail {
        val results = getResults(
            "/api/v3/comic2/${encode(pathWord)}",
            params = mapOf("in_mainland" to "true", "request_id" to "", "platform" to "3"),
            cacheTtlMs = 30 * 60 * 1000L,
            forceRefresh = forceRefresh
        )
        return MangaModels.parseComicDetail(results)
    }

    fun home(forceRefresh: Boolean = false): MangaHome {
        val results = getResults(
            "/api/v3/h5/homeIndex2",
            params = mapOf("platform" to "3"),
            cacheTtlMs = 10 * 60 * 1000L,
            forceRefresh = forceRefresh
        )
        return MangaModels.parseHome(results)
    }

    fun search(query: String, offset: Int = 0, limit: Int = 30): List<MangaComic> {
        val results = getResults(
            "/api/v3/search/comic",
            params = mapOf(
                "limit" to limit.toString(),
                "offset" to offset.toString(),
                "q" to query,
                "q_type" to "",
                "platform" to "3"
            ),
            cacheTtlMs = 10 * 60 * 1000L
        )
        return MangaModels.parseSearchComics(results)
    }

    fun chapterList(pathWord: String, group: String = "default", offset: Int = 0, limit: Int = 100): JSONObject =
        getResults(
            "/api/v3/comic/${encode(pathWord)}/group/${encode(group)}/chapters",
            params = mapOf(
                "limit" to limit.toString(),
                "offset" to offset.toString(),
                "in_mainland" to "true",
                "request_id" to "",
                "platform" to "3"
            ),
            cacheTtlMs = 60 * 60 * 1000L
        )

    fun chapterListAll(pathWord: String, group: String = "default"): List<MangaChapter> {
        val result = mutableListOf<MangaChapter>()
        var offset = 0
        while (true) {
            val page = chapterList(pathWord, group, offset, 100)
            val list = MangaModels.parseChapters(page)
            result += list
            val total = MangaModels.parseChapterTotal(page)
            offset += list.size
            if (list.isEmpty() || result.size >= total) break
        }
        return result
    }

    fun chapter(pathWord: String, uuid: String, forceRefresh: Boolean = false): MangaChapterDetail {
        val params = mapOf("in_mainland" to "true", "request_id" to "", "platform" to "3")
        val results = try {
            getResults(
                "/api/v3/comic/${encode(pathWord)}/chapter/${encode(uuid)}",
                params = params,
                cacheTtlMs = 2 * 60 * 60 * 1000L,
                forceRefresh = forceRefresh
            )
        } catch (first: Exception) {
            getResults(
                "/api/v3/comic/${encode(pathWord)}/chapter2/${encode(uuid)}",
                params = params,
                cacheTtlMs = 2 * 60 * 60 * 1000L,
                forceRefresh = forceRefresh
            )
        }
        return MangaModels.parseChapterDetail(results)
    }

    fun comicList(source: String, offset: Int = 0, limit: Int = 20): Pair<List<MangaComic>, Int> {
        val base = mapOf("limit" to limit.toString(), "offset" to offset.toString(), "platform" to "3")
        val results = when (source) {
            "rec" -> getResults(
                "/api/v3/recs",
                params = base + ("pos" to "3200102"),
                cacheTtlMs = 10 * 60 * 1000L
            )
            "new" -> getResults(
                "/api/v3/update/newest",
                params = base + ("date" to ""),
                cacheTtlMs = 10 * 60 * 1000L
            )
            "finish" -> getResults(
                "/api/v3/comics",
                params = base + mapOf("top" to "finish", "ordering" to "-datetime_updated", "free_type" to "1"),
                cacheTtlMs = 10 * 60 * 1000L
            )
            "day", "week", "month" -> getResults(
                "/api/v3/ranks",
                params = base + mapOf("type" to "1", "date_type" to source, "audience_type" to "male"),
                cacheTtlMs = 10 * 60 * 1000L
            )
            else -> getResults(
                "/api/v3/comics",
                params = base + mapOf("ordering" to "-popular", "free_type" to "1"),
                cacheTtlMs = 10 * 60 * 1000L
            )
        }
        return MangaModels.parseComicList(source, results)
    }

    fun novelBooks(ordering: String, limit: Int = 20, offset: Int = 0): List<NovelDiscoveryBook> =
        novelBooksPage(ordering, limit, offset).first

    fun novelBooksPage(ordering: String, limit: Int = 20, offset: Int = 0): Pair<List<NovelDiscoveryBook>, Int> {
        val results = getResults(
            "/api/v3/books",
            params = mapOf(
                "limit" to limit.toString(),
                "offset" to offset.toString(),
                "ordering" to ordering,
                "platform" to "3"
            ),
            cacheTtlMs = 10 * 60 * 1000L
        )
        return MangaModels.parseNovelBooks(results) to results.optInt("total", 0)
    }

    fun searchNovels(query: String, limit: Int = 20, offset: Int = 0): List<NovelDiscoveryBook> {
        val results = getResults(
            "/api/v3/search/books",
            params = mapOf(
                "limit" to limit.toString(),
                "offset" to offset.toString(),
                "q" to query,
                "platform" to "3"
            ),
            cacheTtlMs = 10 * 60 * 1000L
        )
        return MangaModels.parseNovelBooks(results)
    }

    fun bookshelf(limit: Int = 50, offset: Int = 0): List<MangaComic> {
        val results = getResults(
            "/api/v3/member/collect/comics",
            params = mapOf(
                "free_type" to "1",
                "limit" to limit.toString(),
                "offset" to offset.toString(),
                "ordering" to "-datetime_modifier",
                "_update" to "true",
                "platform" to "3"
            ),
            cacheTtlMs = 60 * 1000L,
            forceRefresh = true
        )
        val list = results.optJSONArray("list") ?: return emptyList()
        return (0 until list.length()).mapNotNull { i ->
            val item = list.optJSONObject(i) ?: return@mapNotNull null
            val comic = item.optJSONObject("comic") ?: return@mapNotNull null
            MangaModels.parseComic(comic)
        }
    }

    fun isLoggedIn(): Boolean = !sessionStore.loadToken().isNullOrBlank()

    fun login(username: String, password: String): String {
        require(username.isNotBlank() && password.isNotBlank()) { "請輸入帳號與密碼" }
        val salt = kotlin.random.Random.nextInt(0, 10000)
        val encodedPassword = Base64.encodeToString(
            "$password-$salt".toByteArray(Charsets.UTF_8), Base64.NO_WRAP
        )
        val body = buildString {
            append("username=").append(encode(username.trim()))
            append("&password=").append(encode(encodedPassword))
            append("&salt=").append(salt)
        }
        val version = spoofVersion()
        val mode = networkMode()
        val envelope = requestEnvelopeWithFallback("POST", "/api/v3/login", "", body, version, mode, null)
        val results = envelope.optJSONObject("results") ?: JSONObject()
        val token = results.optString("token").ifBlank {
            results.optString("access_token")
        }.ifBlank {
            results.optJSONObject("user")?.optString("token").orEmpty()
        }
        if (token.isBlank()) throw MangaApiException(null, envelope.optInt("code", -1), "登入回應沒有 Token")
        sessionStore.saveToken(token)
        LocalCredentialStore(appContext).save(username.trim(), password)
        return token
    }

    fun logout() {
        sessionStore.clearToken()
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    companion object {
        private const val MAX_HOST_ATTEMPTS = 3
        val HOSTS = MangaHosts.STATIC
    }
}
