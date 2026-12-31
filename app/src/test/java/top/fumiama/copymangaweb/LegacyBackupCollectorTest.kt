package top.fumiama.copymangaweb

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Test
import top.fumiama.copymangaweb.backup.LegacyBackupExporter

class LegacyBackupCollectorTest {
    @Test
    fun bookmarksJsonFromKeepsValidArraysAndSkipsInvalid() {
        val result = LegacyBackupExporter.bookmarksJsonFrom(
            mapOf(
                "book-a" to """[{"name":"點1","y":10}]""",
                "book-b" to "not-json",
                "book-c" to "",
                "other" to 123
            )
        )
        assertEquals(1, result.length())
        val bookmarks = result.getJSONArray("book-a")
        assertEquals(1, bookmarks.length())
        assertEquals("點1", bookmarks.getJSONObject(0).getString("name"))
    }
}
