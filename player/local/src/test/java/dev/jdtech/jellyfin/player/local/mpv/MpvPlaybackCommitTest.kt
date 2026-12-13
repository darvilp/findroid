package dev.jdtech.jellyfin.player.local.mpv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MpvPlaybackCommitTest {
    @Test
    fun `listener pause cannot be overwritten with focus granted or disabled`() {
        for (handleFocus in listOf(true, false)) {
            val player = NativeBoundary(handleFocus)
            player.listener = { if (it) player.change(false) }
            player.change(true)
            assertFalse(player.intent)
            assertTrue(player.nativePauses.isNotEmpty())
            assertFalse(player.nativePauses.contains(false))
        }
    }

    @Test
    fun `pause during granted audio focus request wins over original play`() {
        val player = NativeBoundary()
        player.onFocusRequest = { player.change(false) }
        player.change(true)
        assertEquals(1, player.focusRequests)
        assertFalse(player.intent)
        assertTrue(player.nativePauses.isNotEmpty())
        assertFalse(player.nativePauses.contains(false))
    }

    @Test
    fun `release during focus request prevents a native write after release`() {
        val player = NativeBoundary()
        player.onFocusRequest = { player.ready = false }
        player.change(true)
        assertEquals(1, player.focusRequests)
        assertEquals(emptyList<Boolean>(), player.nativePauses)
    }

    @Test
    fun `ordinary play and pause retain native behavior and avoid redundant focus requests`() {
        for (handleFocus in listOf(true, false)) {
            val player = NativeBoundary(handleFocus)
            player.change(true)
            player.change(true)
            player.change(false)
            player.change(false)
            assertEquals(listOf(false, true), player.nativePauses)
            assertEquals(if (handleFocus) 1 else 0, player.focusRequests)
        }
    }

    @Test
    fun `denied focus stays paused and unprepared player receives no native writes`() {
        val denied = NativeBoundary()
        denied.focusGranted = false
        denied.change(true)
        assertEquals(listOf(true), denied.nativePauses)
        val unprepared = NativeBoundary()
        unprepared.ready = false
        unprepared.change(true)
        assertTrue(unprepared.intent)
        assertEquals(emptyList<Boolean>(), unprepared.nativePauses)
        assertEquals(0, unprepared.focusRequests)
    }

    private class NativeBoundary(private val handleFocus: Boolean = true) {
        var intent = false
        var ready = true
        var focusGranted = true
        var focusRequests = 0
        var listener: (Boolean) -> Unit = {}
        var onFocusRequest: () -> Unit = {}
        val nativePauses = mutableListOf<Boolean>()

        fun change(requested: Boolean) {
            commitMpvPlaybackIntent(
                requested,
                currentIntent = { intent },
                notifyIntent = {
                    intent = it
                    listener(it)
                },
                isReady = { ready },
                requestAudioFocus = {
                    if (handleFocus) {
                        focusRequests++
                        onFocusRequest()
                        focusGranted
                    } else true
                },
                setNativePaused = { nativePauses += it },
            )
        }
    }
}
