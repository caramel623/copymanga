package top.fumiama.copymanga

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import top.fumiama.copymanga.tool.MangaReadingStore
import top.fumiama.copymanga.tool.MangaReadingRecord
import java.io.File

class MangaReadingStoreTest {
    @Test
    fun savesLatestAndSortsByUpdatedAt() {
        val file = File(System.getProperty("java.io.tmpdir"), "manga-reading-${System.nanoTime()}.json")
        val store = MangaReadingStore(file)
        store.save(MangaReadingRecord("a", "A", "", "u1", "第1話", 2, 10, 100))
        store.save(MangaReadingRecord("b", "B", "", "u2", "第2話", 4, 20, 200))
        assertEquals(2, store.list().size)
        assertEquals("b", store.latest()?.pathWord)
        assertEquals(2, store.find("a")?.page)
        store.save(MangaReadingRecord("a", "A", "", "u1", "第1話", 5, 10, 300))
        assertEquals("a", store.latest()?.pathWord)
        assertEquals(5, store.find("a")?.page)
        assertNull(store.find("missing"))
        file.delete()
    }
}
