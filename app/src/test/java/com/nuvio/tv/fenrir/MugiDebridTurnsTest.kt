package com.nuvio.tv.fenrir

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MugiDebridTurnsTest {
    @Test
    fun linksSayWhichServiceTheyUse() {
        listOf("[RD+] Torrentio\n4k HDR", "[RD\u26A1] Comet 1080p", "MediaFusion RD \u26A1\uFE0F 4K", "Real-Debrid 4K").forEach { assertEquals(it, "realdebrid", MugiDebridTurnRules.fromText(it)) }
        listOf("[TB+] Torrentio", "TorBox 4K").forEach { assertEquals(it, "torbox", MugiDebridTurnRules.fromText(it)) }
        listOf("Torrentio 4k", "Show.S01E01.1080p.RD.mkv", "[RD+] or [TB+]", null).forEach { assertNull(it, MugiDebridTurnRules.fromText(it)) }
        assertEquals("realdebrid", MugiDebridTurnRules.fromUrl("https://torrentio.strem.fun/resolve/realdebrid/KEY/hash/null/1/file.mkv"))
        assertNull(MugiDebridTurnRules.fromUrl("https://example.com/video.mkv?from=realdebrid"))
    }

    /** The phone app has the same test with the same values: both must work out the same fingerprint. */
    @Test
    fun phoneAndTvShareOneFingerprint() {
        val a = MugiDebridTurnRules.addonPrint("realdebrid", "https://torrentio.strem.fun/realdebrid=KEY")
        assertEquals("299acf3fa83c674faf31f771508670aca9959e8d7260d810bcca86943c345a3c", a)
        assertEquals(a, MugiDebridTurnRules.addonPrint("realdebrid", "stremio://torrentio.strem.fun/realdebrid=KEY/manifest.json"))
    }
}
