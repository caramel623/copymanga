package top.fumiama.copymangaweb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import top.fumiama.copymangaweb.tool.NovelDataExporter
import top.fumiama.copymangaweb.tool.NovelReadingRecord

class NovelDataExporterTest {
    @Test
    fun oldJsonWithoutScrollXDefaultsToZero() {
        val json = """
            {
              "format": "copymanga-novel-data",
              "version": 1,
              "novelShelf": [],
              "readingHistory": [
                {
                  "slug": "book",
                  "bookName": "書名",
                  "volumeId": "volume-1",
                  "volumeName": "第一卷",
                  "scrollY": 1234,
                  "updatedAt": 99
                }
              ]
            }
        """.trimIndent()

        val imported = NovelDataExporter.parseJson(json)

        assertEquals(1, imported.readingHistory.size)
        assertEquals(1234, imported.readingHistory[0].scrollY)
        assertEquals(0, imported.readingHistory[0].scrollX)
        assertFalse(imported.readingHistory[0].scrollXIsChar)
    }

    @Test
    fun legacyPixelScrollXWithoutCharFlagStaysNonChar() {
        val json = """
            {
              "format": "copymanga-novel-data",
              "version": 1,
              "novelShelf": [],
              "readingHistory": [
                {
                  "slug": "book",
                  "bookName": "書名",
                  "volumeId": "volume-1",
                  "volumeName": "第一卷",
                  "scrollY": 0,
                  "scrollX": 438836,
                  "updatedAt": 99
                }
              ]
            }
        """.trimIndent()

        val imported = NovelDataExporter.parseJson(json)

        assertEquals(438836, imported.readingHistory[0].scrollX)
        assertFalse(imported.readingHistory[0].scrollXIsChar)
    }

    @Test
    fun buildAndParseRoundTripsCharScrollXFlag() {
        val record = NovelReadingRecord(
            slug = "book",
            bookName = "書名",
            volumeId = "volume-1",
            volumeName = "第一卷",
            scrollY = 0,
            updatedAt = 99,
            scrollX = 4321,
            scrollXIsChar = true
        )

        val exported = NovelDataExporter.buildJson(emptyList(), listOf(record), exportedAt = 0)
        val imported = NovelDataExporter.parseJson(exported)

        assertEquals(1, imported.readingHistory.size)
        assertEquals(0, imported.readingHistory[0].scrollY)
        assertEquals(4321, imported.readingHistory[0].scrollX)
        assertTrue(imported.readingHistory[0].scrollXIsChar)
    }
}
