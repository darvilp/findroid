package dev.jdtech.jellyfin.player.local.domain

import androidx.media3.common.Player
import java.lang.reflect.Proxy
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackPreparationTest {
    @Test
    fun `background while loading prevents deferred play and return does not resume it`() =
        runTest {
            val calls = mutableListOf<String>()
            val player =
                Proxy.newProxyInstance(
                    Player::class.java.classLoader,
                    arrayOf(Player::class.java),
                ) { _, method, _ ->
                    calls += method.name
                    null
                } as Player
            var playWhenReady = true
            val loaded = CompletableDeferred<Unit>()
            launch {
                preparePlayback(
                    player,
                    {
                        loaded.await()
                        true
                    },
                    { playWhenReady },
                )
            }
            runCurrent()
            playWhenReady = false
            player.pause()
            loaded.complete(Unit)
            runCurrent()
            assertEquals(listOf("pause", "prepare"), calls)
            runCurrent()
            assertEquals(listOf("pause", "prepare"), calls)
            player.play()
            assertEquals(listOf("pause", "prepare", "play"), calls)
        }

    @Test
    fun `foreground preparation plays but failed loading does not prepare`() = runTest {
        val calls = mutableListOf<String>()
        val player =
            Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) {
                _,
                method,
                _ ->
                calls += method.name
                null
            } as Player
        preparePlayback(player, { false }, { true })
        assertEquals(emptyList<String>(), calls)
        preparePlayback(player, { true }, { true })
        assertEquals(listOf("prepare", "play"), calls)
    }

    @Test
    fun `reporting runs every five seconds and cancellation prevents later checkpoints`() =
        runTest {
            val ticks = mutableListOf<Long>()
            val first = launch { reportPlaybackPeriodically { ticks += testScheduler.currentTime } }
            runCurrent()
            assertEquals(emptyList<Long>(), ticks)
            advanceTimeBy(10_001)
            assertEquals(listOf(5_000L, 10_000L), ticks)
            first.cancel()
            advanceTimeBy(10_000)
            assertEquals(listOf(5_000L, 10_000L), ticks)
            val resumed = launch {
                reportPlaybackPeriodically { ticks += testScheduler.currentTime }
            }
            advanceTimeBy(5_001)
            assertEquals(listOf(5_000L, 10_000L, 25_001L), ticks)
            resumed.cancel()
        }
}
