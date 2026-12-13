package dev.jdtech.jellyfin.player.local.mpv

import org.junit.Assert.assertEquals
import org.junit.Test

class MpvAudioFocusResumeGuardTest {
    @Test
    fun `ordinary focus regain restores volume and resumes only previously playing media`() {
        val calls = mutableListOf<String>()
        val guard = MpvAudioFocusResumeGuard()
        guard.restoreAfterLoss(true, { calls += "volume" }, { calls += "play" })()
        guard.restoreAfterLoss(false, { calls += "volume" }, { calls += "play" })()
        assertEquals(listOf("volume", "play", "volume"), calls)
    }

    @Test
    fun `explicit pause invalidates nested resumes but preserves volume restoration`() {
        val calls = mutableListOf<String>()
        val guard = MpvAudioFocusResumeGuard()
        val old = guard.restoreAfterLoss(true, { calls += "volume" }, { calls += "old play" })
        val current = guard.restoreAfterLoss(false, old, { calls += "new play" })
        guard.onExplicitPause()
        guard.onExplicitPause()
        current()
        assertEquals(listOf("volume"), calls)
        guard.restoreAfterLoss(true, {}, { calls += "later play" })()
        assertEquals(listOf("volume", "later play"), calls)
    }
}
