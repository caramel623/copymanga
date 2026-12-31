package top.fumiama.copymanga.manga

import org.json.JSONArray
import org.json.JSONObject

data class MangaComic(
    val uuid: String,
    val name: String,
    val pathWord: String,
    val cover: String,
    val popular: Int,
    val author: String,
    val status: String,
    val themes: List<String>,
    val brief: String,
    val lastChapterName: String,
    val datetimeUpdated: String = ""
)

data class NovelDiscoveryBook(
    val uuid: String,
    val pathWord: String,
    val name: String,
    val cover: String,
    val author: String,
    val brief: String,
    val popular: Int,
    val datetimeUpdated: String
)

data class MangaGroup(val name: String, val pathWord: String, val count: Int)

data class MangaComicDetail(val comic: MangaComic, val groups: List<MangaGroup>)

data class MangaChapter(
    val uuid: String,
    val name: String,
    val index: Int,
    val ordered: Int,
    val datetimeCreated: String,
    val prev: String?,
    val next: String?
)

data class MangaChapterDetail(val chapter: MangaChapter, val contents: List<String>)

data class MangaHomeSection(val title: String, val comics: List<MangaComic>, val source: String = "")

data class MangaHome(val sections: List<MangaHomeSection>)

object MangaModels {
    fun parseComic(obj: JSONObject): MangaComic = MangaComic(
        uuid = obj.optString("uuid"),
        name = obj.optString("name"),
        pathWord = obj.optString("path_word"),
        cover = obj.optString("cover"),
        popular = obj.optInt("popular"),
        author = obj.optJSONArray("author")?.let { array ->
            (0 until array.length()).mapNotNull { array.optJSONObject(it)?.optString("name") }
                .filter { it.isNotBlank() }.joinToString("、")
        }.orEmpty(),
        status = obj.optJSONObject("status")?.optString("display")
            ?: obj.optString("status"),
        themes = obj.optJSONArray("theme")?.let { array ->
            (0 until array.length()).mapNotNull { array.optJSONObject(it)?.optString("name") }
                .filter { it.isNotBlank() }
        }.orEmpty(),
        brief = obj.optString("brief"),
        lastChapterName = obj.optJSONObject("last_chapter")?.optString("name").orEmpty(),
        datetimeUpdated = obj.optString("datetime_updated")
    )

    fun parseNovelBooks(results: JSONObject): List<NovelDiscoveryBook> {
        val list = results.optJSONArray("list") ?: return emptyList()
        return (0 until list.length()).mapNotNull { i ->
            val item = list.optJSONObject(i) ?: return@mapNotNull null
            val pathWord = item.optString("path_word")
            if (pathWord.isBlank()) return@mapNotNull null
            NovelDiscoveryBook(
                uuid = item.optString("uuid"),
                pathWord = pathWord,
                name = item.optString("name"),
                cover = item.optString("cover"),
                author = item.optJSONArray("author")?.let { array ->
                    (0 until array.length()).mapNotNull { array.optJSONObject(it)?.optString("name") }
                        .filter { it.isNotBlank() }.joinToString("、")
                }.orEmpty(),
                brief = item.optString("brief"),
                popular = item.optInt("popular"),
                datetimeUpdated = item.optString("datetime_updated")
            )
        }
    }

    fun parseComicDetail(results: JSONObject): MangaComicDetail {
        val comicObj = results.optJSONObject("comic") ?: JSONObject()
        val groupsObj = results.optJSONObject("groups")
        val groups = mutableListOf<MangaGroup>()
        if (groupsObj != null) {
            groupsObj.keys().forEach { key ->
                val group = groupsObj.optJSONObject(key) ?: return@forEach
                val pathWord = group.optString("path_word").ifBlank { key }
                groups += MangaGroup(
                    name = group.optString("name").ifBlank { pathWord },
                    pathWord = pathWord,
                    count = group.optInt("count")
                )
            }
        }
        return MangaComicDetail(parseComic(comicObj), groups)
    }

    fun parseChapters(results: JSONObject): List<MangaChapter> {
        val list = results.optJSONArray("list") ?: return emptyList()
        return (0 until list.length()).mapNotNull { i ->
            list.optJSONObject(i)?.let(::parseChapter)
        }
    }

    fun parseChapterTotal(results: JSONObject): Int =
        results.optInt("total", results.optJSONArray("list")?.length() ?: 0)

    fun parseSearchComics(results: JSONObject): List<MangaComic> {
        val list = results.optJSONArray("list") ?: return emptyList()
        return (0 until list.length()).mapNotNull { i ->
            val item = list.optJSONObject(i) ?: return@mapNotNull null
            parseComic(item.optJSONObject("comic") ?: item)
        }
    }

    fun parseHome(results: JSONObject): MangaHome {
        fun section(title: String, key: String, source: String): MangaHomeSection? {
            val value = results.opt(key) ?: return null
            val items: List<JSONObject> = when (value) {
                is JSONArray -> (0 until value.length()).mapNotNull { value.optJSONObject(it) }
                is JSONObject -> {
                    val list = value.optJSONArray("list") ?: return null
                    (0 until list.length()).mapNotNull { list.optJSONObject(it) }
                }
                else -> return null
            }
            val comics = items.mapNotNull { item ->
                val comic = item.optJSONObject("comic")
                when {
                    comic != null && comic.length() > 0 -> parseComic(comic)
                    item.has("path_word") -> parseComic(item)
                    else -> null
                }
            }
            return if (comics.isEmpty()) null else MangaHomeSection(title, comics, source)
        }
        val sections = listOfNotNull(
            section("推薦", "recComics", "rec"),
            section("熱門", "hotComics", "hot"),
            section("最新", "newComics", "new"),
            section("完結", "finishComics", "finish"),
            section("日排行", "rankDayComics", "day"),
            section("週排行", "rankWeekComics", "week"),
            section("月排行", "rankMonthComics", "month")
        )
        return MangaHome(sections)
    }

    fun parseComicList(source: String, results: JSONObject): Pair<List<MangaComic>, Int> {
        val list = results.optJSONArray("list") ?: return emptyList<MangaComic>() to 0
        val nested = source == "rec" || source == "new" || source == "day" || source == "week" || source == "month"
        val comics = (0 until list.length()).mapNotNull { i ->
            val item = list.optJSONObject(i) ?: return@mapNotNull null
            val target = if (nested) item.optJSONObject("comic") ?: item else item
            parseComic(target)
        }
        val total = results.optInt("total", comics.size)
        return comics to total
    }

    fun parseBookshelfPage(results: JSONObject): Pair<List<MangaComic>, Int> {
        val list = results.optJSONArray("list") ?: return emptyList<MangaComic>() to 0
        val comics = (0 until list.length()).mapNotNull { i ->
            val item = list.optJSONObject(i) ?: return@mapNotNull null
            val comic = item.optJSONObject("comic") ?: item
            parseComic(comic)
        }
        return comics to results.optInt("total", 0)
    }

    fun parseChapter(obj: JSONObject): MangaChapter = MangaChapter(
        uuid = obj.optString("uuid"),
        name = obj.optString("name"),
        index = obj.optInt("index"),
        ordered = obj.optInt("ordered"),
        datetimeCreated = obj.optString("datetime_created"),
        prev = obj.optString("prev").takeIf { it.isNotBlank() && it != "null" },
        next = obj.optString("next").takeIf { it.isNotBlank() && it != "null" }
    )

    fun parseChapterDetail(results: JSONObject): MangaChapterDetail {
        val chapterObj = results.optJSONObject("chapter") ?: JSONObject()
        val contentsArray = chapterObj.optJSONArray("contents") ?: JSONArray()
        val urls = (0 until contentsArray.length()).mapNotNull { i ->
            val item = contentsArray.optJSONObject(i) ?: return@mapNotNull null
            item.optString("url").takeIf { it.isNotBlank() }
        }
        val words = chapterObj.optJSONArray("words")
        val ordered = if (words != null && words.length() == urls.size) {
            val result = arrayOfNulls<String>(urls.size)
            var valid = true
            for (i in 0 until words.length()) {
                val pos = words.optInt(i, -1)
                if (pos !in urls.indices || result[pos] != null) {
                    valid = false
                    break
                }
                result[pos] = urls[i]
            }
            if (valid) result.filterNotNull() else urls
        } else urls
        return MangaChapterDetail(parseChapter(chapterObj), ordered)
    }
}
