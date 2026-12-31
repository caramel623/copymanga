package top.fumiama.copymanga.manga

import org.json.JSONObject
import java.security.MessageDigest

class MangaApiException(
    val httpStatus: Int?,
    val code: Int?,
    override val message: String,
    val waitSeconds: Int? = null,
    val riskControlled: Boolean = false
) : Exception(message)

object MangaResponseParser {
    private val WAIT_SECONDS_REGEX = Regex("(\\d+)\\s*(?:seconds?|秒)", RegexOption.IGNORE_CASE)
    private val WAIT_MINUTES_REGEX = Regex("(\\d+)\\s*(?:minutes?|分鐘|分钟)", RegexOption.IGNORE_CASE)
    private val WAIT_HOURS_REGEX = Regex("(\\d+)\\s*(?:hours?|小時|小时)", RegexOption.IGNORE_CASE)

    fun parseWaitSeconds(message: String): Int? {
        WAIT_SECONDS_REGEX.find(message)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
        WAIT_MINUTES_REGEX.find(message)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it * 60 }
        WAIT_HOURS_REGEX.find(message)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it * 3600 }
        return null
    }

    fun parseEnvelope(text: String, httpStatus: Int?): JSONObject {
        val json = runCatching { JSONObject(text) }.getOrNull()
            ?: throw MangaApiException(httpStatus, null, "伺服器回應格式錯誤")
        val code = if (json.has("code")) json.optInt("code", -1) else null
        if (httpStatus != null && httpStatus !in 200..299) {
            throw toException(httpStatus, code, messageOf(json))
        }
        if (code != null && code != 200) {
            throw toException(httpStatus, code, messageOf(json))
        }
        return json
    }

    fun toException(httpStatus: Int?, code: Int?, message: String): MangaApiException {
        if (code == 210 || message.contains("破解") || message.contains("風控")) {
            val wait = parseWaitSeconds(message)
            val nonRisk210Message = message.contains("已下架") ||
                message.contains("已合併") || message.contains("已合并")
            val risk = message.contains("破解") || message.contains("風控") ||
                message.contains("Expected available in", ignoreCase = true) ||
                (code == 210 && !nonRisk210Message)
            return MangaApiException(httpStatus, code, message, wait, risk)
        }
        return MangaApiException(httpStatus, code, message.ifBlank { "API 請求失敗" })
    }

    private fun messageOf(json: JSONObject): String {
        val message = json.optString("message").trim()
        if (message.isNotBlank()) return message
        return json.optJSONObject("results")?.optString("detail")?.trim().orEmpty()
    }
}

class MangaCache(
    private val root: java.io.File,
    private val now: () -> Long = System::currentTimeMillis
) {
    fun get(key: String, ttlMs: Long): String? {
        val file = fileFor(key)
        if (!file.isFile) return null
        return runCatching {
            val json = JSONObject(file.readText(Charsets.UTF_8))
            if (now() - json.getLong("savedAt") > ttlMs) {
                file.delete()
                null
            } else json.getString("body")
        }.getOrNull()
    }

    fun put(key: String, body: String) {
        runCatching {
            root.mkdirs()
            val file = fileFor(key)
            val tmp = java.io.File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(JSONObject().put("savedAt", now()).put("body", body).toString(), Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.writeText(tmp.readText(Charsets.UTF_8), Charsets.UTF_8)
                tmp.delete()
            }
            prune()
        }
    }

    fun clear() {
        root.deleteRecursively()
    }

    private fun prune() {
        val files = root.listFiles { file -> file.isFile && file.extension == "json" } ?: return
        if (files.size > MAX_CACHE_FILES) {
            files.sortedBy { it.lastModified() }
                .take(files.size - MAX_CACHE_FILES)
                .forEach { it.delete() }
        }
        root.listFiles { file -> file.isFile && file.name.endsWith(".tmp") }
            ?.filter { now() - it.lastModified() > TMP_MAX_AGE_MS }
            ?.forEach { it.delete() }
    }

    private fun fileFor(key: String): java.io.File {
        val hash = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return java.io.File(root, "$hash.json")
    }

    private companion object {
        const val MAX_CACHE_FILES = 500
        const val TMP_MAX_AGE_MS = 10 * 60 * 1000L
    }
}
