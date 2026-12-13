package dev.jdtech.jellyfin.player.local.mpv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MpvHardwareDecodingTest {
    @Test
    fun `a pending decoder follows the requested mode before the first frame`() {
        val pending = MpvDecoderState(hardwareRequested = true)
        assertNull(pending.hardwareActive)
        assertTrue(pending.hardwareSelected)
        assertEquals(false, pending.copy(hardwareRequested = false).hardwareSelected)
    }

    @Test
    fun `software fallback is shown until the decoder unloads`() {
        val fallback = MpvDecoderState(hardwareRequested = true, hardwareActive = false)
        assertEquals(false, fallback.hardwareSelected)
        assertTrue(fallback.copy(hardwareActive = null).hardwareSelected)
    }

    @Test
    fun `reports the decoder actually in use`() {
        assertTrue(isHardwareDecodingActive("mediacodec") == true)
        assertTrue(isHardwareDecodingActive("mediacodec-copy") == true)
        assertEquals(false, isHardwareDecodingActive("no"))
        assertNull(isHardwareDecodingActive(null))
    }

    @Test
    fun `disabling hardware decoding selects software decoding`() {
        assertEquals("no", requestedHwdec(enabled = false, configuredHwdec = "mediacodec"))
    }

    @Test
    fun `enabling hardware decoding restores the configured decoder`() {
        assertEquals(
            "mediacodec-copy",
            requestedHwdec(enabled = true, configuredHwdec = "mediacodec-copy"),
        )
    }

    @Test
    fun `enabling uses mediacodec when hardware decoding is disabled by default`() {
        assertEquals("mediacodec", requestedHwdec(enabled = true, configuredHwdec = "no"))
    }
}
