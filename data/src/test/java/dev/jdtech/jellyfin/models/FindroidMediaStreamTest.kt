package dev.jdtech.jellyfin.models

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FindroidMediaStreamTest {
    @Test
    fun `missing delivery URL remains missing`() {
        assertNull(null.toAbsoluteDeliveryUrl("https://example.invalid"))
    }

    @Test
    fun `relative delivery URL is resolved against the server`() {
        assertEquals(
            "https://example.invalid/Videos/stream.vtt",
            "/Videos/stream.vtt".toAbsoluteDeliveryUrl("https://example.invalid"),
        )
    }

    @Test
    fun blankOrUnusableLinksDoNotBecomeRequestsForTheServerRoot() {
        assertNull("  ".toAbsoluteDeliveryUrl("https://example.invalid"))
        assertNull("file:///missing.vtt".toAbsoluteDeliveryUrl("https://example.invalid"))
        assertNull("//other.invalid/x".toAbsoluteDeliveryUrl("https://example.invalid"))
        assertNull("/Videos/a.vtt".toAbsoluteDeliveryUrl(""))
    }

    @Test
    fun deliveryLinksKeepServerSubpathsAndAbsoluteUrls() {
        val base = "https://example.invalid/jellyfin/"
        val full = base + "Videos/stream.vtt?i=5"
        assertEquals(full, "/Videos/stream.vtt?i=5".toAbsoluteDeliveryUrl(base))
        assertEquals(full, "Videos/stream.vtt?i=5".toAbsoluteDeliveryUrl(base))
        assertEquals(full, full.toAbsoluteDeliveryUrl(base))
    }
}
