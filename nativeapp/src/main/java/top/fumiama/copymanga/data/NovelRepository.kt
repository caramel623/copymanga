package top.fumiama.copymanga.data

import android.content.Context
import org.json.JSONObject
import top.fumiama.copymanga.manga.MangaApiClient
import java.net.HttpURLConnection
import java.net.URL

data class NovelBook(val name: String, val slug: String, val author: String, val brief: String, val lastUpdated: String, val cover: String = "")
data class NovelVolume(val id: String, val name: String, val previousId: String?, val nextId: String?)
data class NovelContent(val book: NovelBook, val volume: NovelVolume, val address: String, val encoding: String)

class NovelRepository(private val context: Context) {
    private val api by lazy { MangaApiClient(context) }

    fun loadBook(slug: String): NovelBook {
        val result = api.getResults(
            "/api/v3/book/${encodePath(slug)}",
            params = mapOf("platform" to "3"),
            cacheTtlMs = 30 * 60 * 1000L
        )
        val book = result.getJSONObject("book")
        val authors = book.optJSONArray("author")
        return NovelBook(
            book.optString("name", slug),
            book.optString("path_word", slug),
            authors?.optJSONObject(0)?.optString("name").orEmpty(),
            book.optString("brief"),
            book.optString("datetime_updated"),
            resolveUrl(book.optString("cover").takeUnless { it == "null" }.orEmpty())
        )
    }

    fun loadVolumes(slug: String): List<NovelVolume> {
        val results = api.getResults(
            "/api/v3/book/${encodePath(slug)}/volumes",
            params = mapOf("platform" to "3"),
            cacheTtlMs = 30 * 60 * 1000L
        )
        val list = results.getJSONArray("list")
        return (0 until list.length()).map { index ->
            val item = list.getJSONObject(index)
            NovelVolume(
                item.getString("id"), item.optString("name", "第 ${index + 1} 卷"),
                item.optString("prev").takeIf { it.isNotBlank() && it != "null" },
                item.optString("next").takeIf { it.isNotBlank() && it != "null" }
            )
        }
    }

    fun loadVolume(slug: String, volumeId: String): NovelContent {
        val result = api.getResults(
            "/api/v3/book/${encodePath(slug)}/volume/${encodePath(volumeId)}",
            params = mapOf("platform" to "3"),
            cacheTtlMs = 10 * 60 * 1000L
        )
        val bookJson = result.getJSONObject("book")
        val volumeJson = result.getJSONObject("volume")
        return NovelContent(
            NovelBook(bookJson.optString("name", slug), bookJson.optString("path_word", slug), "", "", ""),
            NovelVolume(
                volumeJson.getString("id"), volumeJson.optString("name"),
                volumeJson.optString("prev").takeIf { it.isNotBlank() && it != "null" },
                volumeJson.optString("next").takeIf { it.isNotBlank() && it != "null" }
            ),
            volumeJson.getString("txt_addr"),
            volumeJson.optString("txt_encoding", "UTF-8")
        )
    }

    fun loadResource(address: String, encoding: String): Pair<String, String> {
        val connection = open(address)
        try {
            val contentType = connection.contentType.orEmpty().lowercase()
            val buffer = ByteArray(8192)
            val output = java.io.ByteArrayOutputStream()
            connection.inputStream.use { input ->
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (output.size() + count > MAX_RESOURCE_BYTES) {
                        throw IllegalArgumentException("章節內容過大")
                    }
                    output.write(buffer, 0, count)
                }
            }
            return contentType to String(output.toByteArray(), charset(encoding.ifBlank { "UTF-8" }))
        } finally {
            connection.disconnect()
        }
    }

    private fun resolveUrl(value: String): String =
        if (value.isBlank() || value.startsWith("http://") || value.startsWith("https://")) value
        else runCatching {
            val host = top.fumiama.copymanga.manga.MangaHostStore(context).hosts().firstOrNull()
                ?: top.fumiama.copymanga.manga.MangaHosts.STATIC.first()
            URL(URL("https://$host/"), value).toString()
        }.getOrDefault(value)

    private fun open(url: String): HttpURLConnection {
        val parsed = URL(url)
        require(parsed.protocol == "https" || parsed.protocol == "http") { "不支援的網址協定" }
        return (parsed.openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/json,text/plain,text/html,*/*")
            setRequestProperty("User-Agent", "CopyMangaWeb/1.6.1 Android")
        }
    }

    private fun encodePath(value: String): String = java.net.URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    companion object {
        private const val MAX_RESOURCE_BYTES = 10 * 1024 * 1024
    }
}
