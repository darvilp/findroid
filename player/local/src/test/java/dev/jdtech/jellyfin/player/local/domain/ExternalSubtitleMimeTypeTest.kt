package dev.jdtech.jellyfin.player.local.domain

import androidx.media3.common.MimeTypes
import org.junit.Assert.assertEquals
import org.junit.Test

class ExternalSubtitleMimeTypeTest {
    @Test
    fun media3ReceivesTheCorrectSidecarFormat() {
        assertEquals(MimeTypes.TEXT_VTT, externalSubtitleMimeType("webvtt"))
        assertEquals(MimeTypes.TEXT_VTT, externalSubtitleMimeType("VTT"))
        assertEquals(MimeTypes.APPLICATION_SUBRIP, externalSubtitleMimeType("SubRip"))
        assertEquals(MimeTypes.APPLICATION_SUBRIP, externalSubtitleMimeType("srt"))
        assertEquals(MimeTypes.TEXT_SSA, externalSubtitleMimeType("ass"))
        assertEquals(MimeTypes.TEXT_UNKNOWN, externalSubtitleMimeType(""))
    }
}
