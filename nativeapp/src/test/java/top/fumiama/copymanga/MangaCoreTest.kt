package top.fumiama.copymanga

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import top.fumiama.copymanga.manga.MangaApiException
import top.fumiama.copymanga.manga.MangaCache
import top.fumiama.copymanga.manga.MangaModels
import top.fumiama.copymanga.manga.MangaResponseParser
import java.io.File

class MangaCoreTest {
    @Test
    fun parseSuccessfulEnvelope() {
        val json = MangaResponseParser.parseEnvelope("""{"code":200,"results":{"comic":{"name":"測試"}}}""", 200)
        assertEquals("測試", json.getJSONObject("results").getJSONObject("comic").getString("name"))
    }

    @Test
    fun parseRiskControl210ExtractsWaitAndFlag() {
        try {
            MangaResponseParser.parseEnvelope(
                """{"code":210,"message":"請到官網更新最新APP，您或您身邊的人曾經下載過破解版本的拷貝漫畫，請下載安裝正版之後等待1小時，限制會自動解除。"}""",
                200
            )
            fail("expected 210 exception")
        } catch (error: MangaApiException) {
            assertEquals(210, error.code)
            assertTrue(error.riskControlled)
        }
    }

    @Test
    fun waitSecondsParseSecondsMinutesHours() {
        assertEquals(42, MangaResponseParser.parseWaitSeconds("Expected available in 42 seconds"))
        assertEquals(300, MangaResponseParser.parseWaitSeconds("請等待5分鐘"))
        assertEquals(3600, MangaResponseParser.parseWaitSeconds("請等待1小時，限制會自動解除"))
        assertEquals(null, MangaResponseParser.parseWaitSeconds("請稍後再試"))
    }

    @Test
    fun parseRateLimitMessageExtractsWaitSeconds() {
        try {
            MangaResponseParser.parseEnvelope("""{"code":210,"message":"Expected available in 42 seconds"}""", 210)
            fail("expected exception")
        } catch (error: MangaApiException) {
            assertEquals(42, error.waitSeconds)
            assertTrue(error.riskControlled)
        }
    }

    @Test
    fun code210WithUnknownMessageIsRiskControlled() {
        try {
            MangaResponseParser.parseEnvelope("""{"code":210,"message":"請稍後再試"}""", 210)
            org.junit.Assert.fail("expected 210 exception")
        } catch (error: MangaApiException) {
            assertEquals(210, error.code)
            assertTrue(error.riskControlled)
        }
    }

    @Test
    fun cachePrunesToMaximumFileCount() {
        val dir = File(System.getProperty("java.io.tmpdir"), "manga-cache-prune-${System.nanoTime()}")
        try {
            val cache = MangaCache(dir) { 1000L }
            for (i in 0 until 505) cache.put("key-$i", """{"code":200}""")
            val count = dir.listFiles { file -> file.isFile && file.extension == "json" }?.size ?: 0
            assertTrue(count <= 500)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun mergeNovelDownloadsKeepsNewerRecordBySlug() {
        val existing = org.json.JSONArray()
            .put(JSONObject().put("slug", "a").put("downloadedAt", 200).put("name", "new"))
            .put(JSONObject().put("slug", "b").put("downloadedAt", 50))
        val imported = org.json.JSONArray()
            .put(JSONObject().put("slug", "a").put("downloadedAt", 100).put("name", "old"))
            .put(JSONObject().put("slug", "c").put("downloadedAt", 300))
        val merged = top.fumiama.copymanga.backup.BackupMerger.mergeNovelDownloads(existing, imported)
        assertEquals(3, merged.length())
        assertEquals("c", merged.getJSONObject(0).getString("slug"))
        assertEquals("new", merged.getJSONObject(1).getString("name"))
        assertEquals("b", merged.getJSONObject(2).getString("slug"))
    }

    @Test
    fun parseRemovedComicMessageIsNotRiskControl() {
        try {
            MangaResponseParser.parseEnvelope("""{"code":210,"message":"該作品已下架或已合併"}""", 200)
            fail("expected exception")
        } catch (error: MangaApiException) {
            assertEquals("該作品已下架或已合併", error.message)
            assertFalse(error.riskControlled)
        }
    }

    @Test
    fun chapterDetailOrdersImagesByWords() {
        val results = JSONObject()
            .put("chapter", JSONObject()
                .put("uuid", "u1")
                .put("name", "第1話")
                .put("contents", org.json.JSONArray()
                    .put(JSONObject().put("url", "https://img/2.jpg"))
                    .put(JSONObject().put("url", "https://img/1.jpg")))
                .put("words", org.json.JSONArray().put(1).put(0)))
        val detail = MangaModels.parseChapterDetail(results)
        assertEquals(listOf("https://img/1.jpg", "https://img/2.jpg"), detail.contents)
        assertEquals("第1話", detail.chapter.name)
    }

    @Test
    fun cacheRespectsTtlAndExpires() {
        val dir = File(System.getProperty("java.io.tmpdir"), "manga-cache-test-${System.nanoTime()}")
        var now = 1000L
        val cache = MangaCache(dir) { now }
        cache.put("key", """{"code":200}""")
        assertEquals("""{"code":200}""", cache.get("key", 100))
        now = 1200L
        assertEquals(null, cache.get("key", 100))
        dir.deleteRecursively()
    }

    @Test
    fun mergeBookmarksDeduplicatesAndMergesSlugs() {
        val existing = JSONObject().put("a", org.json.JSONArray().put(JSONObject().put("name", "x").put("y", 1)))
        val imported = JSONObject()
            .put("a", org.json.JSONArray().put(JSONObject().put("name", "x").put("y", 1)).put(JSONObject().put("name", "y").put("y", 2)))
            .put("b", org.json.JSONArray().put(JSONObject().put("name", "z")))
        val merged = top.fumiama.copymanga.backup.BackupMerger.mergeBookmarks(existing, imported)
        assertEquals(2, merged.length())
        assertEquals(2, merged.getJSONArray("a").length())
        assertEquals(1, merged.getJSONArray("b").length())
    }

    @Test
    fun parseHomeExtractsSectionsFromNestedAndDirectItems() {
        val results = JSONObject()
            .put("recComics", JSONObject().put("list", org.json.JSONArray().put(
                JSONObject().put("comic", JSONObject().put("name", "推薦作").put("path_word", "rec"))
            )))
            .put("hotComics", org.json.JSONArray().put(
                JSONObject().put("comic", JSONObject().put("name", "熱門作").put("path_word", "hot"))
            ))
            .put("finishComics", JSONObject().put("list", org.json.JSONArray().put(
                JSONObject().put("name", "完結作").put("path_word", "fin")
            )))
        val home = MangaModels.parseHome(results)
        assertEquals(listOf("推薦", "熱門", "完結"), home.sections.map { it.title })
        assertEquals("推薦作", home.sections[0].comics[0].name)
        assertEquals("熱門作", home.sections[1].comics[0].name)
        assertEquals("完結作", home.sections[2].comics[0].name)
    }

    @Test
    fun parseBookshelfPageParsesNestedAndDirectAndTotal() {
        val results = JSONObject()
            .put("total", 120)
            .put("list", org.json.JSONArray()
                .put(JSONObject().put("comic", JSONObject().put("name", "Nested").put("path_word", "n")))
                .put(JSONObject().put("name", "Direct").put("path_word", "d")))
        val (comics, total) = MangaModels.parseBookshelfPage(results)
        assertEquals(2, comics.size)
        assertEquals("Nested", comics[0].name)
        assertEquals("Direct", comics[1].name)
        assertEquals(120, total)
        val (_, missingTotal) = MangaModels.parseBookshelfPage(JSONObject().put("list", org.json.JSONArray()))
        assertEquals(0, missingTotal)
    }

    @Test
    fun parseSearchComicsSupportsDirectAndWrappedItems() {
        val results = JSONObject().put("list", org.json.JSONArray()
            .put(JSONObject().put("name", "直接").put("path_word", "a"))
            .put(JSONObject().put("comic", JSONObject().put("name", "包裝").put("path_word", "b"))))
        val comics = MangaModels.parseSearchComics(results)
        assertEquals(listOf("直接", "包裝"), comics.map { it.name })
    }

    @Test
    fun mergeByKeyKeepsNewerReadingRecord() {
        val existing = org.json.JSONArray().put(JSONObject().put("slug", "a").put("updatedAt", 100).put("scrollY", 1))
        val imported = org.json.JSONArray().put(JSONObject().put("slug", "a").put("updatedAt", 200).put("scrollY", 2))
        val merged = top.fumiama.copymanga.backup.BackupMerger.mergeByKey(existing, imported, "slug", "updatedAt")
        assertEquals(1, merged.length())
        assertEquals(2, merged.getJSONObject(0).getInt("scrollY"))
    }
}
