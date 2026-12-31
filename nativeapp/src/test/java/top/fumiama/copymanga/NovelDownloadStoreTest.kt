package top.fumiama.copymanga

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import top.fumiama.copymanga.tool.NovelDownloadStore
import java.io.File
import java.nio.file.Files

class NovelDownloadStoreTest {
    @Test
    fun sanitizedSlugRejectsDotSegmentsAndKeepsFilesInsideRoot() {
        val root = Files.createTempDirectory("novel-store").toFile()
        try {
            val novels = File(root, "novels")
            val store = NovelDownloadStore(File(root, "index.json"), novels, File(root, "parts"))
            assertEquals("_", store.sanitizedSlug(".."))
            assertEquals("_", store.sanitizedSlug("."))
            assertEquals("_", store.sanitizedSlug("..."))
            assertEquals("a_b", store.sanitizedSlug("a/b"))
            assertEquals("abc", store.sanitizedSlug("..abc"))
            assertTrue(
                store.epubFile("..").canonicalPath.startsWith(novels.canonicalPath + File.separator)
            )
        } finally {
            root.deleteRecursively()
        }
    }
}
