package top.fumiama.copymanga.manga

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

object MangaHosts {
    val STATIC = listOf(
        "api.copy202602.com",
        "api.manga2026.online",
        "api.copy202601.com",
        "api.copy2000.online",
        "api.mangacopy.com",
        "mapi.hotmangasg.com",
        "mapi.hotmangasd.com",
        "mapi.hotmangasf.com",
        "mapi.elfgjfghkk.club",
        "mapi.fgjfghkkcenter.club",
        "mapi.fgjfghkk.club"
    )

    private val HOST_REGEX = Regex("^[A-Za-z0-9.-]+$")

    fun parseNetwork2(responseBody: String): List<String> {
        val root = runCatching { JSONObject(responseBody) }.getOrNull() ?: return emptyList()
        val results = root.optJSONObject("results") ?: return emptyList()
        val api = results.optJSONArray("api") ?: return emptyList()
        val out = mutableListOf<String>()
        for (i in 0 until api.length()) {
            when (val entry = api.opt(i)) {
                is JSONArray -> for (j in 0 until entry.length()) {
                    val host = entry.optString(j).trim()
                    if (host.isNotEmpty()) out += host
                }
                is String -> if (entry.isNotBlank()) out += entry.trim()
            }
        }
        return out.filter { HOST_REGEX.matches(it) }.distinct()
    }

    fun merge(dynamic: List<String>, static: List<String> = STATIC): List<String> =
        (dynamic + static)
            .map { it.trim() }
            .filter { it.isNotBlank() && HOST_REGEX.matches(it) }
            .distinct()
}

class MangaHostStore(
    context: Context,
    private val now: () -> Long = System::currentTimeMillis
) {
    private val prefs = context.applicationContext.getSharedPreferences("manga_hosts", Context.MODE_PRIVATE)

    fun hosts(): List<String> = MangaHosts.merge(cached())

    fun shouldRefresh(maxAgeMs: Long = 30 * 60 * 1000L): Boolean =
        now() - prefs.getLong(KEY_CHECKED, 0L) > maxAgeMs

    fun save(responseBody: String) {
        val list = MangaHosts.parseNetwork2(responseBody)
        if (list.isEmpty()) return
        prefs.edit()
            .putString(KEY_DYNAMIC, list.joinToString("\n"))
            .putLong(KEY_CHECKED, now())
            .apply()
    }

    fun markChecked() {
        prefs.edit().putLong(KEY_CHECKED, now()).apply()
    }

    fun reset() {
        prefs.edit().clear().apply()
    }

    private fun cached(): List<String> =
        prefs.getString(KEY_DYNAMIC, "").orEmpty().split('\n').filter { it.isNotBlank() }

    private companion object {
        const val KEY_DYNAMIC = "dynamic_hosts"
        const val KEY_CHECKED = "checked_at"
    }
}
