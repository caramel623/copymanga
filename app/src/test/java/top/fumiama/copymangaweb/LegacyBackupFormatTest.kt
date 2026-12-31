package top.fumiama.copymangaweb

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import top.fumiama.copymangaweb.backup.LegacyBackupFormat
import java.util.Properties

class LegacyBackupFormatTest {
    @Test
    fun buildAndParseRoundTrip() {
        val data = JSONObject().apply {
            put("token", "abc123")
            put("novelShelf", JSONArray().put(JSONObject().put("slug", "book")))
        }
        val json = LegacyBackupFormat.build(data, 1767225600000L, "2.3.13-web")
        val root = JSONObject(json)
        assertEquals(LegacyBackupFormat.FORMAT, root.getString("format"))
        assertEquals(LegacyBackupFormat.VERSION, root.getInt("version"))
        assertEquals("2026-01-01T00:00:00.000Z", root.getString("exportedAt"))
        assertEquals("2.3.13-web", root.getString("appVersion"))
        val parsed = LegacyBackupFormat.parseData(json)
        assertEquals("abc123", parsed.getString("token"))
        assertEquals("book", parsed.getJSONArray("novelShelf").getJSONObject(0).getString("slug"))
    }

    @Test
    fun parseRejectsWrongFormatAndVersion() {
        try {
            LegacyBackupFormat.parseData(JSONObject().put("format", "other").put("version", 1).toString())
            fail("expected format rejection")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("備份檔"))
        }
        try {
            LegacyBackupFormat.parseData(
                JSONObject().put("format", LegacyBackupFormat.FORMAT).put("version", 99).toString()
            )
            fail("expected version rejection")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("版本"))
        }
    }

    @Test
    fun portableSettingsExcludesDeviceSpecificDownloadTree() {
        val properties = Properties().apply {
            setProperty("webDarkMode", "true")
            setProperty("downloadTreeUri", "content://tree/1")
            setProperty("novelVertical", "false")
        }
        val exported = LegacyBackupFormat.portableSettings(properties)
        assertEquals("true", exported.getString("webDarkMode"))
        assertEquals("false", exported.getString("novelVertical"))
        assertFalse(exported.has("downloadTreeUri"))
    }

    @Test
    fun suggestedFileNameUsesTimestamp() {
        val name = LegacyBackupFormat.suggestedFileName(1767225600000L)
        assertTrue(name.startsWith("copymanga_backup_"))
        assertTrue(name.endsWith(".cmbackup"))
    }
}
