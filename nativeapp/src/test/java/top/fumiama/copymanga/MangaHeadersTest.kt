package top.fumiama.copymanga

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import top.fumiama.copymanga.manga.MangaHeaders
import top.fumiama.copymanga.manga.MangaIdentity
import top.fumiama.copymanga.manga.MangaIdentityStore
import top.fumiama.copymanga.manga.MangaModels
import top.fumiama.copymanga.manga.MangaResponseParser
import top.fumiama.copymanga.manga.MangaApiException

class MangaHeadersTest {
    @Test
    fun umStringMatchesKnownValue() {
        assertEquals("b4c89ca4104ea9a97750314d791520ac", MangaHeaders.umString())
    }

    @Test
    fun signatureMatchesKnownVector() {
        val ts = "1767225600"
        assertEquals("af3b5029bd0ecc28565ccb3bedc580ebf5042b6547f311db2676013cfc577090", MangaHeaders.sign(ts))
        assertNotEquals(MangaHeaders.sign(ts), MangaHeaders.sign("1767225601"))
    }

    @Test
    fun headersContainOfficialFieldsAndVersionCode() {
        val identity = MangaIdentity("device1234567890", "Android-generic", "pseudo1234567890")
        val headers = MangaHeaders.buildHeaders(
            version = "3.1.2", identity = identity, token = "tok",
            nowMillis = 1767225600000L
        )
        assertEquals("COPY/3.1.2", headers["User-Agent"])
        assertEquals("copyApp", headers["source"])
        assertEquals("3", headers["platform"])
        assertEquals("86", headers["versioncode"])
        assertEquals("Token tok", headers["authorization"])
        assertEquals("2026.01.01", headers["dt"])
        assertEquals("1767225600", headers["X-Auth-Timestamp"])
        assertEquals(MangaHeaders.sign("1767225600"), headers["X-Auth-Signature"])
        assertEquals(MangaHeaders.umString(), headers["umstring"])
        assertEquals("device1234567890", headers["device"])
    }

    @Test
    fun version306DoesNotFabricateVersionCode() {
        val headers = MangaHeaders.buildHeaders(
            version = "3.0.6",
            identity = MangaIdentity("d", "i", "p"),
            nowMillis = 1767225600000L
        )
        assertNull(headers["versioncode"])
        assertEquals("3.0.6", headers["version"])
    }

    @Test
    fun generatedDeviceMatchesObservedFormat() {
        val device = MangaIdentityStore.generateDevice()
        assertTrue(device.matches(Regex("[A-Z]{2}\\d[A-Z]\\.\\d{6}\\.\\d{3}")))
        assertNotEquals(device, MangaIdentityStore.generateDevice())
    }

    @Test
    fun validatorsRejectLegacyGenericValues() {
        assertFalse(MangaIdentityStore.isValidDevice("device1234567890"))
        assertFalse(MangaIdentityStore.isValidDeviceInfo("Android-generic"))
        assertTrue(MangaIdentityStore.isValidDeviceInfo("1234567V-1234"))
        assertTrue(MangaIdentityStore.isValidPseudoId("abcdef0123456789"))
    }

    @Test
    fun blockedKeysDeduplicateAndKeepNewest30() {
        var list = emptyList<String>()
        for (i in 1..31) list = MangaIdentityStore.addBlockedKey(list, "k$i")
        assertEquals(30, list.size)
        assertEquals("k2", list.first())
        assertEquals("k31", list.last())
        assertEquals(list, MangaIdentityStore.addBlockedKey(list, "k31"))
    }

    @Test
    fun traditionalIdentityFormatAndRandomness() {
        val firstDevice = MangaIdentityStore.generateDevice()
        val secondDevice = MangaIdentityStore.generateDevice()
        assertNotEquals(firstDevice, secondDevice)
        assertTrue(firstDevice.matches(Regex("[A-Z]{2}\\d[A-Z]\\.\\d{6}\\.\\d{3}")))
        assertTrue(MangaIdentityStore.generateDeviceInfo().matches(Regex("\\d{7}V-\\d{4}")))
        assertTrue(MangaIdentityStore.generatePseudoId().matches(Regex("[0-9A-Za-z]{16}")))
    }
}
