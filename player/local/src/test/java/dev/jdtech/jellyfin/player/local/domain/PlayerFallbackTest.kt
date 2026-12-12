package dev.jdtech.jellyfin.player.local.domain

import androidx.media3.common.PlaybackException
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlayerFallbackTest {
    private val policy = PlayerFallback()
    private val episode = UUID.randomUUID()

    @Test
    fun decoderFailureSwitchesOnceAndNewEpisodeCanRecover() {
        assertEquals(
            "mpv",
            policy.nextBackend(episode, "exoplayer", PlaybackException.ERROR_CODE_DECODING_FAILED),
        )
        assertNull(
            policy.nextBackend(episode, "exoplayer", PlaybackException.ERROR_CODE_DECODING_FAILED),
        )
        assertNull(policy.nextBackend(episode, "mpv", PlaybackException.ERROR_CODE_UNSPECIFIED))
        assertEquals(
            "exoplayer",
            policy.nextBackend(UUID.randomUUID(), "mpv", PlaybackException.ERROR_CODE_UNSPECIFIED),
        )
    }

    @Test
    fun nativeFailureSwitchesOnceAndRetryIsExplicit() {
        assertEquals(
            "exoplayer",
            policy.nextBackend(episode, "mpv", PlaybackException.ERROR_CODE_UNSPECIFIED),
        )
        assertNull(
            policy.nextBackend(
                episode,
                "exoplayer",
                PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            ),
        )
        policy.reset()
        assertEquals(
            "mpv",
            policy.nextBackend(
                episode,
                "exoplayer",
                PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            ),
        )
    }

    @Test
    fun doNotSwitchOnNetworkHttpOrDrmErrors() {
        listOf(
                PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                PlaybackException.ERROR_CODE_IO_NO_PERMISSION,
                PlaybackException.ERROR_CODE_DRM_LICENSE_ACQUISITION_FAILED,
            )
            .forEach { code -> assertNull(policy.nextBackend(episode, "exoplayer", code)) }
        assertEquals(
            "mpv",
            policy.nextBackend(
                episode,
                "exoplayer",
                PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
            ),
        )
    }
}
