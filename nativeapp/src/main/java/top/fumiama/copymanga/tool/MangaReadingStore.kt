package top.fumiama.copymanga.tool

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class MangaReadingRecord(
    val pathWord: String,
    val comicName: String,
    val cover: String,
    val chapterUuid: String,
    val chapterName: String,
    val page: Int,
    val totalPages: Int,
    val updatedAt: Long,
    val comicUpdatedAt: String = ""
)

class MangaReadingStore(private val file: File) {
    constructor(context: Context) : this(File(context.filesDir, "manga_reading.json"))

    @Synchronized
    fun list(): List<MangaReadingRecord> {
        if (!file.isFile) return emptyList()
        return runCatching {
            val array = JSONArray(file.readText(Charsets.UTF_8))
            (0 until array.length()).mapNotNull { i ->
                val item = array.optJSONObject(i) ?: return@mapNotNull null
                MangaReadingRecord(
                    pathWord = item.optString("pathWord"),
                    comicName = item.optString("comicName"),
                    cover = item.optString("cover"),
                    chapterUuid = item.optString("chapterUuid"),
                    chapterName = item.optString("chapterName"),
                    page = item.optInt("page"),
                    totalPages = item.optInt("totalPages"),
                    updatedAt = item.optLong("updatedAt"),
                    comicUpdatedAt = item.optString("comicUpdatedAt")
                )
            }.filter { it.pathWord.isNotBlank() && it.chapterUuid.isNotBlank() }
                .sortedByDescending { it.updatedAt }
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun find(pathWord: String): MangaReadingRecord? = list().firstOrNull { it.pathWord == pathWord }

    @Synchronized
    fun latest(): MangaReadingRecord? = list().firstOrNull()

    @Synchronized
    fun save(record: MangaReadingRecord) {
        val merged = list().filterNot { it.pathWord == record.pathWord }.toMutableList().apply { add(record) }
            .sortedByDescending { it.updatedAt }
        val array = JSONArray()
        merged.forEach { item ->
            array.put(JSONObject().apply {
                put("pathWord", item.pathWord)
                put("comicName", item.comicName)
                put("cover", item.cover)
                put("chapterUuid", item.chapterUuid)
                put("chapterName", item.chapterName)
                put("page", item.page)
                put("totalPages", item.totalPages)
                put("updatedAt", item.updatedAt)
                put("comicUpdatedAt", item.comicUpdatedAt)
            })
        }
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeText(array.toString(), Charsets.UTF_8)
        if (!tmp.renameTo(file)) {
            file.writeText(tmp.readText(Charsets.UTF_8), Charsets.UTF_8)
            tmp.delete()
        }
    }
}
