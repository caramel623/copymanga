package top.fumiama.copymanga

import org.junit.Assert.assertEquals
import org.junit.Test
import top.fumiama.copymanga.manga.MangaHosts

class MangaHostsTest {
    @Test
    fun parseNetwork2ReadsNestedArraysAndStrings() {
        val body = """{"code":200,"results":{"api":[["api.copy202601.com"],["api.copy202601.com"],"api.mangacopy.com"]}}"""
        assertEquals(
            listOf("api.copy202601.com", "api.mangacopy.com"),
            MangaHosts.parseNetwork2(body)
        )
    }

    @Test
    fun parseNetwork2IgnoresMalformedAndInvalidHosts() {
        assertEquals(emptyList<String>(), MangaHosts.parseNetwork2("not json"))
        val body = """{"results":{"api":[["bad host!"],["good.example.com"]]}}"""
        assertEquals(listOf("good.example.com"), MangaHosts.parseNetwork2(body))
    }

    @Test
    fun mergePutsDynamicFirstAndDeduplicates() {
        val merged = MangaHosts.merge(
            listOf("b.example.com", "a.example.com"),
            listOf("a.example.com", "c.example.com")
        )
        assertEquals(listOf("b.example.com", "a.example.com", "c.example.com"), merged)
    }
}
