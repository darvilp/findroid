package dev.jdtech.jellyfin.player.local.mpv

/** An explicit pause invalidates delayed focus resumes, but not volume restoration. */
internal class MpvAudioFocusResumeGuard {
    private var pauseRevision = 0L

    fun onExplicitPause() {
        pauseRevision++
    }

    fun restoreAfterLoss(wasPlaying: Boolean, restore: () -> Unit, resume: () -> Unit): () -> Unit {
        val revision = pauseRevision
        return {
            restore()
            if (wasPlaying && revision == pauseRevision) resume()
        }
    }
}
