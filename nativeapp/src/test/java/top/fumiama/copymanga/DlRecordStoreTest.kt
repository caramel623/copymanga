package top.fumiama.copymanga

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import top.fumiama.copymanga.tool.DlRecordStore
import java.io.File
import java.nio.file.Files

class DlRecordStoreTest {
    @Test
    fun twoInstancesMergeAndPersistAtomically() {
        val dir = Files.createTempDirectory("dl-record").toFile()
        try {
            val first = DlRecordStore(dir)
            val second = DlRecordStore(dir)
            first.add("Comic", "Chapter 1")
            second.add("Comic", "Chapter 2")
            val reloaded = DlRecordStore(dir)
            assertTrue(reloaded.contains("Comic", "Chapter 1"))
            assertTrue(reloaded.contains("Comic", "Chapter 2"))
            assertFalse(File(dir, "dl_record.json.tmp").exists())
        } finally {
            dir.deleteRecursively()
        }
    }
}
