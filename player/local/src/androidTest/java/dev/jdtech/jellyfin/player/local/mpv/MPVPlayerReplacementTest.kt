package dev.jdtech.jellyfin.player.local.mpv

import android.net.Uri
import android.os.SystemClock
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.test.platform.app.InstrumentationRegistry
import dev.jdtech.mpv.MPVLib
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Runs the real Media3 adapter and bundled native MPV, without a server or physical audio output.
 */
class MPVPlayerReplacementTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var player: MPVPlayer
    private lateinit var nativePlayer: MPVLib
    private val loadedPaths = mutableListOf<String?>()
    private lateinit var fixtureDirectory: File
    private lateinit var media: List<MediaItem>

    @Before
    fun createPlayer() {
        fixtureDirectory = File(instrumentation.targetContext.cacheDir, "mpv-replacement-test")
        fixtureDirectory.mkdirs()
        media =
            List(4) { index ->
                val file = File(fixtureDirectory, "tone-$index.wav")
                val dataSize = 16000 * 2 * 30
                val header =
                    ByteBuffer.allocate(44)
                        .order(ByteOrder.LITTLE_ENDIAN)
                        .put("RIFF".toByteArray())
                        .putInt(36 + dataSize)
                        .put("WAVEfmt ".toByteArray())
                        .putInt(16)
                        .putShort(1)
                        .putShort(1)
                        .putInt(16000)
                        .putInt(32000)
                        .putShort(2)
                        .putShort(16)
                        .put("data".toByteArray())
                        .putInt(dataSize)
                        .array()
                file.outputStream().use { output ->
                    output.write(header)
                    output.write(ByteArray(dataSize))
                }
                MediaItem.Builder().setMediaId("item-$index").setUri(Uri.fromFile(file)).build()
            }
        onMain {
            player =
                MPVPlayer.Builder(instrumentation.targetContext)
                    .setAudioAttributes(AudioAttributes.DEFAULT, false)
                    .setAudioOutput("null")
                    .setVideoOutput("null")
                    .build()
            // Inspect the actual decoder as well as the adapter's intended timeline. A selected
            // native playlist index alone does not prove that MPV loaded that entry.
            nativePlayer =
                MPVPlayer::class
                    .java
                    .getDeclaredField("mpvLib")
                    .apply { isAccessible = true }
                    .get(player) as MPVLib
            player.addFileLoadedListener {
                loadedPaths += nativePlayer.getPropertyString("path")?.let { Uri.parse(it).path }
            }
        }
    }

    @After
    fun releasePlayer() {
        if (::player.isInitialized) onMain { player.release() }
        if (::fixtureDirectory.isInitialized) fixtureDirectory.deleteRecursively()
    }

    @Test
    fun decoderCanBeChangedBeforeAnyMediaIsLoaded() {
        onMain {
            assertEquals(MpvDecoderState(hardwareRequested = true), player.decoderState.value)
            player.setHardwareDecodingEnabled(false)
            assertEquals(MpvDecoderState(hardwareRequested = false), player.decoderState.value)
        }
        awaitHwdec("no")
        onMain {
            player.setHardwareDecodingEnabled(true)
            assertTrue(player.decoderState.value.hardwareSelected)
        }
        awaitHwdec("mediacodec")
    }

    private fun awaitHwdec(expected: String) {
        val deadline = SystemClock.elapsedRealtime() + 5000L
        while (SystemClock.elapsedRealtime() < deadline) {
            if (nativePlayer.getPropertyString("hwdec") == expected) return
            SystemClock.sleep(50)
        }
        assertEquals(expected, nativePlayer.getPropertyString("hwdec"))
    }

    @Test
    fun metadataRefreshBeforePreparePreservesRequestedEpisodeAndPosition() {
        onMain {
            player.setMediaItems(media.take(3).toMutableList(), 2, 2000L)
            player.replaceMediaItem(1, media[1])
            player.prepare()
        }
        awaitReady("item-2")
        onMain {
            assertEquals(media[2].localConfiguration?.uri?.path, loadedPaths.first())
            assertTrue(player.currentPosition >= 1000L)
        }
    }

    @Test
    fun largerReplacementBeforePreparePreservesRequestedEpisode() {
        onMain {
            player.setMediaItems(media.take(3).toMutableList(), 2, 0L)
            player.replaceMediaItems(0, 1, mutableListOf(media[0], media[3]))
            assertEquals(4, player.mediaItemCount)
            assertEquals("item-2", player.getMediaItemAt(3).mediaId)
            player.prepare()
        }
        awaitReady("item-2")
        onMain { assertEquals(3, player.currentMediaItemIndex) }
    }

    @Test
    fun pauseDuringPrepareStopsNativePlaybackUntilExplicitPlay() {
        onMain {
            player.setMediaItems(listOf(media[0]), 0, 0L)
            player.play()
            player.prepare()
            // Pause before the main thread can handle any native file-loaded callbacks.
            player.pause()
        }
        awaitReady("item-0")
        awaitNativePause(true)
        onMain {
            assertEquals(false, player.isPlaying)
            player.play()
        }
        awaitNativePause(false)
    }

    @Test
    fun delayedPrepareWithPendingInsertionRetainsFirstFileAndPlayIntent() {
        onMain {
            player.setMediaItems(media.subList(1, 3), 1, 1500L)
            player.play()
        }
        onMain {
            player.prepare()
            player.addMediaItems(0, mutableListOf(media[0]))
        }
        awaitReady("item-2")
        onMain {
            assertEquals(media[2].localConfiguration?.uri?.path, loadedPaths.first())
            assertEquals(2, player.currentMediaItemIndex)
            assertTrue(player.playWhenReady)
        }
    }

    @Test
    fun stopBeforeNativeStartCancelsPendingQueue() {
        onMain {
            player.setMediaItems(media.take(3), 2, 0L)
            player.prepare()
            player.stop()
        }
        onMain {
            assertEquals(Player.STATE_IDLE, player.playbackState)
            assertTrue(loadedPaths.isEmpty())
            player.setMediaItems(media.take(2), 1, 0L)
            player.prepare()
        }
        awaitReady("item-1")
        onMain { assertEquals(media[1].localConfiguration?.uri?.path, loadedPaths.first()) }
    }

    @Test
    fun activeReplacementPreservesPlayingIntentAndCanStillPause() {
        startAt(0)
        onMain {
            player.play()
            player.replaceMediaItem(0, media[3])
            assertTrue(player.playWhenReady)
        }
        awaitReady("item-3")
        awaitNativePause(false)
        onMain {
            player.pause()
            assertEquals(false, player.playWhenReady)
        }
        awaitNativePause(true)
    }

    @Test
    fun activeReplacementPreservesPausedIntent() {
        startAt(0)
        onMain {
            player.pause()
            player.replaceMediaItem(0, media[3])
            assertEquals(false, player.playWhenReady)
        }
        awaitReady("item-3")
        onMain { assertEquals(false, player.isPlaying) }
        awaitNativePause(true)
    }

    @Test
    fun adjacentReplacementPreservesPlaybackAndUpdatedItemsAreNavigable() {
        startAt(1)
        onMain {
            player.play()
            // Same source metadata refresh, followed by genuinely changed queued sources.
            player.replaceMediaItem(2, media[2])
            player.replaceMediaItem(0, media[3])
            player.replaceMediaItem(2, media[3].buildUpon().setMediaId("new-next").build())
        }
        instrumentation.waitForIdleSync()
        onMain {
            assertEquals("item-1", player.currentMediaItem?.mediaId)
            assertEquals(1, player.currentMediaItemIndex)
            assertTrue(player.playWhenReady)
            player.seekToNextMediaItem()
        }
        awaitReady("new-next")
        onMain { player.seekToPreviousMediaItem() }
        awaitReady("item-1")
        onMain { player.seekToPreviousMediaItem() }
        awaitReady("item-3")
    }

    @Test
    fun externalSubtitleKeepsItsOwnStreamIndexAndNativeSelection() {
        val video = File(fixtureDirectory, "subtitle-selection.mkv")
        instrumentation.context.assets.open(video.name).use { input ->
            video.outputStream().use { input.copyTo(it) }
        }
        val sidecar =
            File(fixtureDirectory, "Sidecar subtitle.srt").apply {
                writeText("1\n00:00:00,000 --> 00:00:10,000\nExternal subtitle\n")
            }
        val subtitle =
            MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(sidecar))
                .setMimeType(MimeTypes.APPLICATION_SUBRIP)
                .setLabel("Sidecar")
                .setId("1")
                .build()
        val item =
            MediaItem.Builder()
                .setMediaId("sidecar")
                .setUri(Uri.fromFile(video))
                .setSubtitleConfigurations(listOf(subtitle))
                .build()
        onMain {
            player.setMediaItems(mutableListOf(item), 0, 0L)
            player.prepare()
            player.play()
        }
        awaitReady(item.mediaId)
        var nativeId: String? = null
        awaitCondition("external subtitle") {
            nativeId =
                player.externalSubtitleStreamIndices.entries.singleOrNull { it.value == 1 }?.key
            nativeId != null
        }
        onMain {
            check(nativeId != "1")
            val group =
                player.currentTracks.groups.single {
                    it.type == C.TRACK_TYPE_TEXT && it.getTrackFormat(0).id == nativeId
                }
            player.trackSelectionParameters =
                player.trackSelectionParameters
                    .buildUpon()
                    .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, 0))
                    .build()
            assertTrue(
                player.currentTracks.groups.any {
                    it.type == C.TRACK_TYPE_TEXT && it.getTrackFormat(0).id == "1"
                },
            )
            assertEquals(1, player.externalSubtitleStreamIndices[nativeId])
        }
        awaitCondition("selected sidecar") { nativePlayer.getPropertyString("sid") == nativeId }
    }

    private fun awaitCondition(label: String, predicate: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 10000L
        while (SystemClock.elapsedRealtime() < deadline) {
            var succeeded = false
            onMain { succeeded = predicate() }
            if (succeeded) return
            SystemClock.sleep(50L)
        }
        throw AssertionError("Timed out waiting for $label")
    }

    @Test
    fun missingFileNotifiesErrorAndAValidRetryReachesReady() {
        val reportedError = java.util.concurrent.atomic.AtomicReference<PlaybackException>()
        onMain {
            player.addListener(
                object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) {
                        reportedError.set(error)
                    }
                },
            )
            val item =
                MediaItem.Builder()
                    .setMediaId("missing")
                    .setUri(Uri.fromFile(File(fixtureDirectory, "absent.mkv")))
                    .build()
            player.setMediaItems(mutableListOf(item), 0, 0L)
            player.prepare()
            player.play()
        }
        val deadline = SystemClock.elapsedRealtime() + 10000L
        while (reportedError.get() == null && SystemClock.elapsedRealtime() < deadline) {
            SystemClock.sleep(50L)
        }
        assertTrue("Missing MPV failure", reportedError.get() != null)
        onMain {
            assertEquals(Player.STATE_IDLE, player.playbackState)
            assertEquals(reportedError.get(), player.playerError)
            player.setMediaItems(mutableListOf(media[0]), 0, 0L)
            player.prepare()
            player.play()
        }
        awaitReady("item-0")
        onMain { assertEquals(null, player.playerError) }
    }

    private fun startAt(index: Int) {
        onMain {
            // Production initializes only the requested item, then adds adjacent episodes.
            player.setMediaItems(listOf(media[index]), 0, 0L)
            player.prepare()
            player.play()
        }
        awaitReady("item-$index")
        onMain {
            if (index > 0) player.addMediaItems(0, media.take(index).toMutableList())
            if (index < 2)
                player.addMediaItems(
                    player.mediaItemCount,
                    media.subList(index + 1, 3).toMutableList(),
                )
        }
        awaitReady("item-$index")
    }

    private fun awaitNativePause(expected: Boolean) {
        // Native writes are queued. Waiting on the instrumentation thread leaves the UI responsive.
        val deadline = SystemClock.elapsedRealtime() + 5000L
        while (SystemClock.elapsedRealtime() < deadline) {
            if (nativePlayer.getPropertyBoolean("pause") == expected) return
            SystemClock.sleep(50L)
        }
        assertEquals(expected, nativePlayer.getPropertyBoolean("pause"))
    }

    private fun awaitReady(mediaId: String) {
        // Shorter than the 30-second fixtures: natural EOF must never satisfy a wrong start.
        val deadline = SystemClock.elapsedRealtime() + 10000L
        while (SystemClock.elapsedRealtime() < deadline) {
            var ready = false
            onMain {
                ready =
                    player.playbackState == Player.STATE_READY &&
                        player.currentMediaItem?.mediaId == mediaId &&
                        nativePlayer.getPropertyInt("playlist-playing-pos") ==
                            player.currentMediaItemIndex &&
                        nativePlayer.getPropertyString("path")?.let { Uri.parse(it).path } ==
                            player.currentMediaItem?.localConfiguration?.uri?.path
            }
            if (ready) return
            SystemClock.sleep(50L)
        }
        onMain {
            throw AssertionError(
                "Expected ready $mediaId; adapter=${player.currentMediaItem?.mediaId}:${player.playbackState}, nativeIndex=${nativePlayer.getPropertyInt("playlist-playing-pos")}, nativePath=${nativePlayer.getPropertyString("path")}",
            )
        }
    }

    private fun onMain(action: () -> Unit) {
        var failure: Throwable? = null
        instrumentation.runOnMainSync {
            try {
                action()
            } catch (error: Throwable) {
                failure = error
            }
        }
        failure?.let { throw it }
    }
}
