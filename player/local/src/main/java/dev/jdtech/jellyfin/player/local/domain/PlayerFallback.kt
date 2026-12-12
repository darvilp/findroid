package dev.jdtech.jellyfin.player.local.domain

import androidx.media3.common.PlaybackException
import java.util.UUID

/** Only a new item or an explicit Retry can start a fresh pair of attempts. */
internal class PlayerFallback {
    private var attemptedFor: UUID? = null

    fun reset() {
        attemptedFor = null
    }

    fun nextBackend(itemId: UUID, backend: String, code: Int): String? {
        if (attemptedFor == itemId) return null
        val alternate =
            when (backend) {
                "mpv" -> if (code == PlaybackException.ERROR_CODE_UNSPECIFIED) "exoplayer" else null
                // A different decoder cannot repair authentication, certificate or network
                // failures.
                "exoplayer" ->
                    when (code) {
                        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
                        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
                        PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
                        PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
                        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
                        PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
                        PlaybackException.ERROR_CODE_DECODING_FAILED,
                        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
                        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
                        PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
                        PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED -> "mpv"
                        else -> null
                    }
                else -> null
            }
        if (alternate != null) attemptedFor = itemId
        return alternate
    }
}
