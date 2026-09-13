package dev.jdtech.jellyfin.player.local.domain

import androidx.media3.common.Player
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

internal suspend fun preparePlayback(
    player: Player,
    load: suspend () -> Boolean,
    shouldPlay: () -> Boolean,
) {
    if (load()) {
        player.prepare()
        if (shouldPlay()) player.play()
    }
}

suspend fun reportPlaybackPeriodically(report: () -> Unit) {
    while (currentCoroutineContext().isActive) {
        delay(5_000L)
        report()
    }
}
