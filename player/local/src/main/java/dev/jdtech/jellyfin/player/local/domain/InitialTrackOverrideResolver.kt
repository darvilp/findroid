package dev.jdtech.jellyfin.player.local.domain

import androidx.media3.common.C
import dev.jdtech.jellyfin.models.FindroidMediaStream
import dev.jdtech.jellyfin.models.InitialTrackSelection
import dev.jdtech.jellyfin.player.core.domain.models.PlayerItem
import dev.jdtech.jellyfin.player.core.domain.models.Track
import org.jellyfin.sdk.model.api.MediaStreamType

sealed interface InitialTrackOverride {
    val remember: Boolean

    data class Select(val track: Track, override val remember: Boolean = true) :
        InitialTrackOverride

    data class Disable(
        val trackType: Int,
        override val remember: Boolean = true,
        val pending: Boolean = false,
    ) : InitialTrackOverride
}

object InitialTrackOverrideResolver {
    fun resolve(
        item: PlayerItem,
        jellyfinStreams: List<FindroidMediaStream>,
        runtimeTracks: List<Track>,
        preferredAudioLanguage: String? = null,
        preferredSubtitleLanguage: String? = null,
        alwaysShowSubtitles: Boolean = false,
    ): List<InitialTrackOverride> = buildList {
        val audioIndex =
            item.initialAudioStreamIndex
                ?: item.defaultAudioStreamIndex.takeIf {
                    item.hasServerTrackDefaults && preferredAudioLanguage.isNullOrBlank()
                }
        audioIndex?.let { streamIndex ->
            if (
                jellyfinStreams.any { it.index == streamIndex && it.type == MediaStreamType.AUDIO }
            ) {
                RuntimeTrackResolver.resolve(streamIndex, jellyfinStreams, runtimeTracks)?.let {
                    add(
                        InitialTrackOverride.Select(
                            it,
                            remember = item.initialAudioStreamIndex != null,
                        ),
                    )
                }
            }
        }
        val explicitSubtitle = item.initialSubtitleStreamIndex != null
        if (alwaysShowSubtitles && !explicitSubtitle) {
            val preferred = preferredSubtitleLanguage.normalizedLanguage()
            val available = runtimeTracks.filter { it.type == C.TRACK_TYPE_TEXT && it.supported }
            val preferredTrack = preferred?.let { language ->
                available.firstOrNull { it.rawLanguage.normalizedLanguage() == language }
            }
            val serverTrack =
                item.defaultSubtitleStreamIndex?.let { index ->
                    RuntimeTrackResolver.resolve(index, jellyfinStreams, available)
                }
            val subtitle =
                preferredTrack
                    ?: serverTrack
                    ?: available.firstOrNull { it.selected }
                    ?: available.firstOrNull()
            // The player may announce sidecars after audio and video. Leave text unapplied
            // until a usable track exists. Automatic choices must not become series overrides.
            if (subtitle != null) add(InitialTrackOverride.Select(subtitle, remember = false))
            return@buildList
        }
        val useServerSubtitle =
            item.hasServerTrackDefaults && preferredSubtitleLanguage.isNullOrBlank()
        val subtitleIndex =
            item.initialSubtitleStreamIndex
                ?: if (useServerSubtitle) {
                    item.defaultSubtitleStreamIndex ?: InitialTrackSelection.SUBTITLE_OFF
                } else null
        when (val streamIndex = subtitleIndex) {
            InitialTrackSelection.SUBTITLE_OFF ->
                add(InitialTrackOverride.Disable(C.TRACK_TYPE_TEXT, remember = explicitSubtitle))
            null -> Unit
            else -> {
                val valid = jellyfinStreams.any {
                    it.index == streamIndex &&
                        it.type == MediaStreamType.SUBTITLE &&
                        (!it.isExternal || !it.path.isNullOrBlank())
                }
                val track =
                    if (valid)
                        RuntimeTrackResolver.resolve(streamIndex, jellyfinStreams, runtimeTracks)
                    else null
                if (track != null) {
                    add(InitialTrackOverride.Select(track, remember = explicitSubtitle))
                } else if (!explicitSubtitle) {
                    // Keep subtitles off while a valid external track is still loading. Retry on
                    // later track callbacks, without turning this automatic choice into queue
                    // intent.
                    add(
                        InitialTrackOverride.Disable(
                            C.TRACK_TYPE_TEXT,
                            remember = false,
                            pending = valid,
                        ),
                    )
                }
            }
        }
    }
}
