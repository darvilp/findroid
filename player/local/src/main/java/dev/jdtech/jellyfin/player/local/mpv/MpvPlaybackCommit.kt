package dev.jdtech.jellyfin.player.local.mpv

/** The setter's callbacks can synchronously change playback intent or release the native player. */
internal fun commitMpvPlaybackIntent(
    requested: Boolean,
    currentIntent: () -> Boolean,
    notifyIntent: (Boolean) -> Unit,
    isReady: () -> Boolean,
    requestAudioFocus: () -> Boolean,
    setNativePaused: (Boolean) -> Unit,
) {
    if (currentIntent() == requested) return
    notifyIntent(requested)
    if (isReady()) {
        val focusGranted = !currentIntent() || requestAudioFocus()
        if (isReady()) setNativePaused(!currentIntent() || !focusGranted)
    }
}
