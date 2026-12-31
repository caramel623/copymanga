package top.fumiama.copymanga.backup

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import top.fumiama.copymanga.tool.LegacyAppSettings
import top.fumiama.copymanga.tool.LocalCredentialStore
import top.fumiama.copymanga.tool.MangaSessionStore
import java.io.File

data class ImportSummary(
    val account: Boolean,
    val token: Boolean,
    val settings: Int,
    val novelShelf: Int,
    val novelReading: Int,
    val novelBookmarks: Int,
    val downloadRecords: Int
)

object LegacyBackupImporter {
    fun importJson(context: Context, json: String): ImportSummary {
        val ctx = context.applicationContext
        val data = LegacyBackupFormat.parseData(json)

        val settings = LegacyBackupFormat.importableSettings(data)
        if (settings.isNotEmpty()) LegacyAppSettings(ctx).mergeFrom(settings)

        var account = false
        data.optJSONObject("account")?.let { credentials ->
            val user = credentials.optString("account")
            val password = credentials.optString("password")
            if (user.isNotBlank() && password.isNotBlank()) {
                LocalCredentialStore(ctx).save(user, password)
                account = true
            }
        }
        val token = data.optString("token")
        if (token.isNotBlank()) MangaSessionStore(ctx).saveToken(token)

        val shelf = BackupMerger.mergeByKey(
            readJsonArray(File(ctx.filesDir, "novel_shelf.json")),
            data.optJSONArray("novelShelf"), "slug", "addedAt"
        )
        writeTextAtomic(File(ctx.filesDir, "novel_shelf.json"), shelf.toString())

        val reading = BackupMerger.mergeByKey(
            readJsonArray(File(ctx.filesDir, "novel_reading_list.json")),
            data.optJSONArray("novelReading"), "slug", "updatedAt"
        )
        writeTextAtomic(File(ctx.filesDir, "novel_reading_list.json"), reading.toString())

        val prefs = ctx.getSharedPreferences("novel_bookmarks", Context.MODE_PRIVATE)
        val existingBookmarks = JSONObject()
        prefs.all.forEach { (key, value) ->
            if (value is String) runCatching { existingBookmarks.put(key, JSONArray(value)) }
        }
        val bookmarks = BackupMerger.mergeBookmarks(existingBookmarks, data.optJSONObject("novelBookmarks"))
        val editor = prefs.edit()
        bookmarks.keys().forEach { key -> editor.putString(key, bookmarks.getJSONArray(key).toString()) }
        editor.apply()

        data.optJSONObject("novelLibrary")?.let { library ->
            val libraryPrefs = ctx.getSharedPreferences("novel_library", Context.MODE_PRIVATE).edit()
            library.keys().forEach { key -> libraryPrefs.putString(key, library.optString(key)) }
            libraryPrefs.apply()
        }

        val dlRecord = BackupMerger.mergeDownloadRecords(
            readJsonObject(File(ctx.filesDir, "dl_record.json")),
            data.optJSONObject("dlRecord")
        )
        writeTextAtomic(File(ctx.filesDir, "dl_record.json"), dlRecord.toString())

        val novelDownloads = data.opt("novelDownloads")
        if (novelDownloads is JSONObject || novelDownloads is JSONArray) {
            val existingDownloads = readJsonValue(File(ctx.filesDir, "novel_downloads.json"))
            val mergedDownloads = BackupMerger.mergeNovelDownloads(existingDownloads, novelDownloads)
            writeTextAtomic(File(ctx.filesDir, "novel_downloads.json"), mergedDownloads.toString())
        }
        data.optJSONObject("mangaNavigation")?.let {
            writeTextAtomic(File(ctx.filesDir, "manga_navigation_legacy.json"), it.toString())
        }

        return ImportSummary(
            account = account,
            token = token.isNotBlank(),
            settings = settings.size,
            novelShelf = shelf.length(),
            novelReading = reading.length(),
            novelBookmarks = bookmarks.length(),
            downloadRecords = dlRecord.length()
        )
    }

    private fun readJsonArray(file: File): JSONArray =
        if (!file.isFile) JSONArray() else runCatching { JSONArray(file.readText(Charsets.UTF_8)) }.getOrElse { JSONArray() }

    private fun readJsonObject(file: File): JSONObject =
        if (!file.isFile) JSONObject() else runCatching { JSONObject(file.readText(Charsets.UTF_8)) }.getOrElse { JSONObject() }

    private fun readJsonValue(file: File): Any? =
        if (!file.isFile) null else runCatching { JSONTokener(file.readText(Charsets.UTF_8)).nextValue() }.getOrNull()

    private fun writeTextAtomic(file: File, text: String) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeText(text, Charsets.UTF_8)
        if (!tmp.renameTo(file)) {
            file.writeText(text, Charsets.UTF_8)
            tmp.delete()
        }
    }
}

object BackupMerger {
    fun mergeByKey(existing: JSONArray?, imported: JSONArray?, key: String, updatedField: String): JSONArray {
        val merged = linkedMapOf<String, JSONObject>()
        existing?.let { array ->
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val id = item.optString(key)
                if (id.isNotBlank()) merged[id] = item
            }
        }
        imported?.let { array ->
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val id = item.optString(key)
                if (id.isBlank()) continue
                val current = merged[id]
                if (current == null || item.optLong(updatedField) >= current.optLong(updatedField)) {
                    merged[id] = item
                }
            }
        }
        return JSONArray().apply {
            merged.values.sortedByDescending { it.optLong(updatedField) }.forEach { put(it) }
        }
    }

    fun mergeBookmarks(existing: JSONObject?, imported: JSONObject?): JSONObject {
        val result = JSONObject()
        val slugs = linkedSetOf<String>()
        existing?.keys()?.forEach { slugs += it }
        imported?.keys()?.forEach { slugs += it }
        slugs.forEach { slug ->
            val seen = linkedSetOf<String>()
            val array = JSONArray()
            fun addAll(source: JSONArray?) {
                if (source == null) return
                for (i in 0 until source.length()) {
                    val item = source.opt(i)
                    val marker = item.toString()
                    if (item is JSONObject && seen.add(marker)) array.put(item)
                }
            }
            addAll(existing?.optJSONArray(slug))
            addAll(imported?.optJSONArray(slug))
            if (array.length() > 0) result.put(slug, array)
        }
        return result
    }

    fun mergeDownloadRecords(existing: JSONObject?, imported: JSONObject?): JSONObject {
        val result = JSONObject()
        val comics = linkedSetOf<String>()
        existing?.keys()?.forEach { comics += it }
        imported?.keys()?.forEach { comics += it }
        comics.forEach { comic ->
            val chapters = linkedSetOf<String>()
            listOf(existing?.optJSONArray(comic), imported?.optJSONArray(comic)).forEach { array ->
                if (array != null) for (i in 0 until array.length()) {
                    array.optString(i).takeIf { it.isNotBlank() }?.let { chapters += it }
                }
            }
            if (chapters.isNotEmpty()) result.put(comic, JSONArray(chapters.toList()))
        }
        return result
    }

    fun mergeNovelDownloads(existing: Any?, imported: Any?): JSONArray {
        fun toArray(value: Any?): JSONArray = when (value) {
            is JSONArray -> value
            is JSONObject -> JSONArray().apply {
                value.keys().forEach { key ->
                    val item = value.optJSONObject(key) ?: return@forEach
                    if (!item.has("slug")) item.put("slug", key)
                    put(item)
                }
            }
            else -> JSONArray()
        }
        val bySlug = linkedMapOf<String, JSONObject>()
        fun addAll(array: JSONArray) {
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val slug = item.optString("slug")
                if (slug.isBlank()) continue
                val current = bySlug[slug]
                if (current == null || item.optLong("downloadedAt") >= current.optLong("downloadedAt")) {
                    bySlug[slug] = item
                }
            }
        }
        addAll(toArray(existing))
        addAll(toArray(imported))
        return JSONArray().apply {
            bySlug.values.sortedByDescending { it.optLong("downloadedAt") }.forEach { put(it) }
        }
    }
}
