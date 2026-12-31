package top.fumiama.copymanga

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import top.fumiama.copymanga.manga.MangaRequestPacer
import top.fumiama.copymanga.manga.MangaRiskAction
import top.fumiama.copymanga.manga.MangaRiskPolicy
import top.fumiama.copymanga.manga.MangaTransport

class MangaRiskTest {
    @Test
    fun cooldownUsesServerWaitOrFallsBackEscalating() {
        assertEquals(42_000L, MangaRiskPolicy.cooldownMs(1, 42))
        assertEquals(3_600_000L, MangaRiskPolicy.cooldownMs(1, 3600))
        assertEquals(300_000L, MangaRiskPolicy.cooldownMs(1, null))
        assertEquals(900_000L, MangaRiskPolicy.cooldownMs(2, null))
        assertEquals(3_600_000L, MangaRiskPolicy.cooldownMs(9, null))
    }

    @Test
    fun riskActionMatrix() {
        assertEquals(
            MangaRiskAction.RETRY_CELLULAR,
            MangaRiskPolicy.action(MangaTransport.WIFI, true, true, false, false)
        )
        assertEquals(
            MangaRiskAction.WIFI_COOLDOWN,
            MangaRiskPolicy.action(MangaTransport.WIFI, true, true, true, false)
        )
        assertEquals(
            MangaRiskAction.WIFI_COOLDOWN,
            MangaRiskPolicy.action(MangaTransport.WIFI, false, true, false, false)
        )
        assertEquals(
            MangaRiskAction.WIFI_COOLDOWN,
            MangaRiskPolicy.action(MangaTransport.WIFI, true, false, false, false)
        )
        assertEquals(
            MangaRiskAction.ROTATE_RETRY,
            MangaRiskPolicy.action(MangaTransport.CELLULAR, true, true, false, false)
        )
        assertEquals(
            MangaRiskAction.FAIL,
            MangaRiskPolicy.action(MangaTransport.CELLULAR, true, true, false, true)
        )
        assertEquals(
            MangaRiskAction.ROTATE_RETRY,
            MangaRiskPolicy.action(MangaTransport.OTHER, false, false, false, false)
        )
    }

    @Test
    fun sharedPacerIsProcessWideSingleton() {
        assertSame(MangaRequestPacer.shared, MangaRequestPacer.shared)
    }

    @Test
    fun pacerEnforcesWifiAndOtherIntervals() {
        var now = 0L
        val slept = mutableListOf<Long>()
        val pacer = MangaRequestPacer({ now }, { slept += it; now += it })
        pacer.await(MangaTransport.WIFI)
        pacer.await(MangaTransport.WIFI)
        pacer.await(MangaTransport.CELLULAR)
        assertEquals(listOf(500L, 200L), slept)
    }
}
