package top.fumiama.copymanga

import org.junit.Assert.assertEquals
import org.junit.Test
import top.fumiama.copymanga.manga.MangaChapter
import top.fumiama.copymanga.manga.MangaSorting
import top.fumiama.copymanga.tool.MangaReadingRecord

class MangaSortingTest {
    @Test
    fun shelfOrderingMapsKeysAndDefault() {
        assertEquals(MangaSorting.SHELF_UPDATED, MangaSorting.shelfOrdering(null))
        assertEquals(MangaSorting.SHELF_UPDATED, MangaSorting.shelfOrdering("updated"))
        assertEquals(MangaSorting.SHELF_COLLECTED, MangaSorting.shelfOrdering("collected"))
        assertEquals(MangaSorting.SHELF_BROWSED, MangaSorting.shelfOrdering("browsed"))
        assertEquals(MangaSorting.SHELF_BROWSED, MangaSorting.shelfOrdering("read"))
    }

    @Test
    fun sortChaptersDescendingDefaultAndAscending() {
        val items = listOf(chapter(1), chapter(10), chapter(2))
        assertEquals(listOf(10, 2, 1), MangaSorting.sortChapters(items, true).map { it.ordered })
        assertEquals(listOf(1, 2, 10), MangaSorting.sortChapters(items, false).map { it.ordered })
        assertEquals(listOf(1, 10, 2), items.map { it.ordered })
    }

    @Test
    fun sortChaptersTieBreaksByIndex() {
        val items = listOf(chapter(1, index = 2), chapter(1, index = 1))
        assertEquals(listOf(2, 1), MangaSorting.sortChapters(items, true).map { it.index })
        assertEquals(listOf(1, 2), MangaSorting.sortChapters(items, false).map { it.index })
    }

    @Test
    fun sortHistoryByReadOrUpdatedTime() {
        val records = listOf(
            MangaReadingRecord("a", "A", "", "ua", "c1", 0, 1, 100, "2026-01-02"),
            MangaReadingRecord("b", "B", "", "ub", "c2", 0, 1, 300, "2026-01-01"),
            MangaReadingRecord("c", "C", "", "uc", "c3", 0, 1, 200, "2026-01-03")
        )
        assertEquals(listOf("b", "c", "a"), MangaSorting.sortHistory(records, false).map { it.pathWord })
        assertEquals(listOf("c", "a", "b"), MangaSorting.sortHistory(records, true).map { it.pathWord })
    }

    private fun chapter(order: Int, index: Int = 0) = MangaChapter(
        uuid = "u$order-$index",
        name = "c$order",
        index = index,
        ordered = order,
        datetimeCreated = "",
        prev = null,
        next = null
    )
}
