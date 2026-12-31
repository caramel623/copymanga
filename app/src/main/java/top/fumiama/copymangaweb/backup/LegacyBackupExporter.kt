package top.fumiama.copymangaweb.backup

import android.content.Context
import android.net.Uri
import android.webkit.CookieManager
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import top.fumiama.copymangaweb.BuildConfig
import top.fumiama.copymangaweb.tool.ChapterNavigationStore
import top.fumiama.copymangaweb.tool.LocalCredentialStore
import top.fumiama.copymangaweb.tool.NovelReadingStore
import top.fumiama.copymangaweb.tool.NovelShelfStore
import top.fumiama.copymangaweb.tool.SiteConfig
import java.io.File
import java.util.Properties

object LegacyBackupExporter {
    private const val PREFS_NOVEL_BOOKMARKS = "novel_bookmarks"
    private const val PREFS_NOVEL_LIBRARY = "novel_library"

    fun summary(context: Context): String {
        val ctx = context.applicationContext
        val shelf = NovelShelfStore(ctx).list().size
        val reading = NovelReadingStore(ctx).list().size
        val bookmarkCount = ctx.getSharedPreferences(PREFS_NOVEL_BOOKMARKS, Context.MODE_PRIVATE)
            .all.values.count { it is String && it.isNotBlank() }
        val hasAccount = runCatching { LocalCredentialStore(ctx).load() != null }.getOrDefault(false)
        val hasToken = !readToken(ctx).isNullOrBlank()
        val settings = portableSettings(ctx)
        return "將匯出：\n" +
            "・帳號密碼：${if (hasAccount) "有" else "無"}\n" +
            "・網站登入 Token：${if (hasToken) "有" else "無"}\n" +
            "・小說收藏：$shelf 本\n" +
            "・小說閱讀紀錄：$reading 筆\n" +
            "・小說書籤：$bookmarkCount 本\n" +
            "・可攜設定：${settings.length()} 項"
    }

    fun buildJson(
        context: Context,
        archivedAt: Long = System.currentTimeMillis(),
        appVersion: String = BuildConfig.VERSION_NAME
    ): String {
        val ctx = context.applicationContext
        val data = JSONObject().apply {
            put("settings", portableSettings(ctx))
            val credentials = runCatching { LocalCredentialStore(ctx).load() }.getOrNull()
            put("account", credentials?.let {
                JSONObject().put("account", it.first).put("password", it.second)
            } ?: JSONObject.NULL)
            put("token", readToken(ctx).orEmpty())
            put("novelShelf", shelfJson(ctx))
            put("novelReading", readingJson(ctx))
            put("novelBookmarks", bookmarksJson(ctx))
            put("novelLibrary", preferenceStrings(ctx, PREFS_NOVEL_LIBRARY))
            put("dlRecord", rawJsonFile(File(ctx.filesDir, "dl_record.json")))
            put("novelDownloads", rawJsonFile(File(ctx.filesDir, "novel_downloads.json")))
            put("mangaNavigation", navigationJson(ctx))
        }
        return LegacyBackupFormat.build(data, archivedAt, appVersion)
    }

    fun bookmarksJsonFrom(preferences: Map<String, *>): JSONObject = JSONObject().apply {
        preferences.toSortedMap().forEach { (key, value) ->
            if (value is String && value.isNotBlank()) {
                runCatching { put(key, JSONArray(value)) }
            }
        }
    }

    private fun bookmarksJson(ctx: Context): JSONObject =
        bookmarksJsonFrom(ctx.getSharedPreferences(PREFS_NOVEL_BOOKMARKS, Context.MODE_PRIVATE).all)

    private fun portableSettings(ctx: Context): JSONObject {
        val properties = Properties()
        val file = File(ctx.filesDir, "settings.properties")
        if (file.isFile) {
            runCatching { file.inputStream().use { properties.loadFromXML(it) } }
        }
        return LegacyBackupFormat.portableSettings(properties)
    }

    private fun preferenceStrings(ctx: Context, name: String): JSONObject {
        val preferences = ctx.getSharedPreferences(name, Context.MODE_PRIVATE).all
        return JSONObject().apply {
            preferences.toSortedMap().forEach { (key, value) ->
                if (value is String || value is Boolean || value is Int || value is Long || value is Float) {
                    put(key, value)
                }
            }
        }
    }

    private fun shelfJson(ctx: Context): JSONArray = JSONArray().apply {
        NovelShelfStore(ctx).list().forEach { item ->
            put(JSONObject().apply {
                put("slug", item.slug)
                put("name", item.name)
                put("lastUpdated", item.lastUpdated)
                put("addedAt", item.addedAt)
                put("cover", item.cover)
            })
        }
    }

    private fun readingJson(ctx: Context): JSONArray = JSONArray().apply {
        NovelReadingStore(ctx).list().forEach { item ->
            put(JSONObject().apply {
                put("slug", item.slug)
                put("bookName", item.bookName)
                put("volumeId", item.volumeId)
                put("volumeName", item.volumeName)
                put("scrollY", item.scrollY)
                put("scrollX", item.scrollX)
                put("scrollXIsChar", item.scrollXIsChar)
                put("updatedAt", item.updatedAt)
            })
        }
    }

    private fun rawJsonFile(file: File): Any {
        if (!file.isFile) return JSONObject.NULL
        return runCatching {
            JSONTokener(file.readText(Charsets.UTF_8)).nextValue()
        }.getOrNull() ?: JSONObject.NULL
    }

    private fun navigationJson(ctx: Context): Any {
        val file = File(ctx.cacheDir, ChapterNavigationStore.FILE_NAME)
        if (!file.isFile) return JSONObject.NULL
        val properties = Properties()
        runCatching { file.inputStream().use { properties.loadFromXML(it) } }.getOrNull() ?: return JSONObject.NULL
        if (properties.isEmpty) return JSONObject.NULL
        return JSONObject().apply {
            properties.stringPropertyNames().sorted().forEach { key ->
                val value = properties.getProperty(key)
                if (!value.isNullOrBlank()) put(key, value)
            }
        }
    }

    private fun readToken(ctx: Context): String? {
        val urls = linkedSetOf(SiteConfig.get(ctx), SiteConfig.DEFAULT_URL)
        for (url in urls) {
            val cookie = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull() ?: continue
            val token = cookie.split(';').mapNotNull { part ->
                val pair = part.trim().split('=', limit = 2)
                if (pair.size == 2 && pair[0].trim() == "token") Uri.decode(pair[1].trim()) else null
            }.firstOrNull { it.isNotBlank() }
            if (!token.isNullOrBlank()) return token
        }
        return null
    }
}
