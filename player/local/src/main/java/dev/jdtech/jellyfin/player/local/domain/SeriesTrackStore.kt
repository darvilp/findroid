package dev.jdtech.jellyfin.player.local.domain

import dev.jdtech.jellyfin.api.JellyfinApi
import dev.jdtech.jellyfin.models.FindroidMediaStream
import dev.jdtech.jellyfin.models.FindroidSource
import dev.jdtech.jellyfin.models.InitialTrackSelection
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.settings.domain.models.Preference
import java.util.UUID
import javax.inject.Inject
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.jellyfin.sdk.model.api.MediaStreamType

/** Captures the profile when the series is opened, including for subsequent queue edits. */
class SeriesTrackStore
@Inject
constructor(
    private val preferences: AppPreferences,
    private val api: JellyfinApi,
) {
    fun forSeries(seriesId: UUID): SeriesTrackPreference? {
        if (!preferences.getValue(preferences.rememberSeriesTracks)) return null
        val server =
            preferences.getValue(preferences.currentServer)?.takeIf { it.isNotBlank() }
                ?: return null
        val user = api.userId ?: return null
        return SeriesTrackPreference(preferences, server, user, seriesId)
    }
}

class SeriesTrackPreference
internal constructor(
    private val preferences: AppPreferences,
    server: String,
    user: UUID,
    series: UUID,
) {
    private val key = Preference<String?>("series_tracks_v1.$server.$user.$series", null)

    internal fun read(): SeriesTracks {
        val raw = preferences.getValue(key) ?: return SeriesTracks()
        return try {
            Json.decodeFromString<SeriesTracks>(raw)
        } catch (_: IllegalArgumentException) {
            SeriesTracks()
        }
    }

    fun selection(source: FindroidSource): InitialTrackSelection? = read().resolve(source)

    fun select(type: MediaStreamType, index: Int?, streams: List<FindroidMediaStream>) {
        val off = type == MediaStreamType.SUBTITLE && index == InitialTrackSelection.SUBTITLE_OFF
        val fingerprint =
            if (index == null || off) null
            else
                QueueTrackFingerprint.fromStream(index, streams)?.takeIf { it.type == type }
                    ?: return
        val current = read()
        val updated =
            when (type) {
                MediaStreamType.AUDIO -> current.copy(audio = fingerprint)
                MediaStreamType.SUBTITLE -> current.copy(subtitle = fingerprint, subtitlesOff = off)
                else -> return
            }
        preferences.setValue(
            key,
            if (updated == SeriesTracks()) null else Json.encodeToString(updated),
        )
    }
}

@Serializable
internal data class SeriesTracks(
    val audio: QueueTrackFingerprint? = null,
    val subtitle: QueueTrackFingerprint? = null,
    val subtitlesOff: Boolean = false,
) {
    fun resolve(
        source: FindroidSource,
        explicit: InitialTrackSelection? = null,
    ): InitialTrackSelection? {
        if (explicit != null && explicit.mediaSourceId != source.id) return null
        if (source.id.isBlank()) return null
        val audioIndex =
            explicit?.audioStreamIndex
                ?: audio?.let { QueueTrackSelectionResolver.resolve(it, source.mediaStreams) }
        val subtitleIndex =
            explicit?.subtitleStreamIndex
                ?: if (subtitlesOff) InitialTrackSelection.SUBTITLE_OFF
                else subtitle?.let { QueueTrackSelectionResolver.resolve(it, source.mediaStreams) }
        if (audioIndex == null && subtitleIndex == null) return null
        return InitialTrackSelection(source.id, audioIndex, subtitleIndex)
    }
}
