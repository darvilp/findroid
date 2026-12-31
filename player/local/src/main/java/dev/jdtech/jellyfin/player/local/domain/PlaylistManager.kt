package dev.jdtech.jellyfin.player.local.domain

import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import dev.jdtech.jellyfin.models.FindroidChapter
import dev.jdtech.jellyfin.models.FindroidEpisode
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.models.FindroidMediaStream
import dev.jdtech.jellyfin.models.FindroidSourceType
import dev.jdtech.jellyfin.models.FindroidSources
import dev.jdtech.jellyfin.models.InitialTrackSelection
import dev.jdtech.jellyfin.models.PlaybackTrackReport
import dev.jdtech.jellyfin.models.isAvailableForPlayback
import dev.jdtech.jellyfin.player.core.domain.models.ExternalSubtitle
import dev.jdtech.jellyfin.player.core.domain.models.PlayerChapter
import dev.jdtech.jellyfin.player.core.domain.models.PlayerItem
import dev.jdtech.jellyfin.player.core.domain.models.Track
import dev.jdtech.jellyfin.player.core.domain.models.TrickplayInfo
import dev.jdtech.jellyfin.repository.JellyfinRepository
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.MediaStreamType
import timber.log.Timber

class PlaylistManager @Inject internal constructor(private val repository: JellyfinRepository) {
    private var items: List<FindroidItem> = emptyList()
    private val playerItems: MutableList<PlayerItem> = mutableListOf()
    private val mediaStreamsByItem: MutableMap<UUID, List<FindroidMediaStream>> = mutableMapOf()
    private var seriesPreference: SeriesTrackPreference? = null
    private var queueTracks = SeriesTracks()
    private var queueTrackSelectionVersion: Long = 0
    private var currentItemIndex: Int = 0
    // Returning to the same episode is a new transition, even when its index is unchanged.
    private var transition = Any()

    private data class LoadedItem(val item: PlayerItem, val streams: List<FindroidMediaStream>)

    private fun register(loaded: LoadedItem): PlayerItem {
        mediaStreamsByItem[loaded.item.itemId] = loaded.streams
        playerItems.add(loaded.item)
        return loaded.item
    }

    suspend fun getInitialItem(
        itemId: UUID,
        itemKind: BaseItemKind,
        mediaSourceIndex: Int? = null,
        startFromBeginning: Boolean = false,
        initialTrackSelection: InitialTrackSelection? = null,
        seriesPreferenceFor: ((UUID) -> SeriesTrackPreference?)? = null,
    ): PlayerItem? {
        Timber.d("Retrieving initial player item")
        transition = Any()
        playerItems.clear()
        mediaStreamsByItem.clear()
        seriesPreference = null
        queueTracks = SeriesTracks()
        queueTrackSelectionVersion = 0

        val initialItem =
            when (itemKind) {
                BaseItemKind.MOVIE -> {
                    val movie = repository.getMovie(itemId)

                    items = listOf(movie)
                    movie
                }
                BaseItemKind.SERIES -> {
                    val nextUpEpisode = repository.getNextUp(itemId).firstOrNull()

                    val season =
                        if (nextUpEpisode != null) {
                            repository.getSeason(nextUpEpisode.seasonId)
                        } else {
                            val seasons = repository.getSeasons(itemId)
                            if (seasons.isEmpty()) {
                                return null
                            }
                            seasons.first()
                        }

                    val episodes =
                        repository
                            .getEpisodes(
                                seriesId = itemId,
                                seasonId = season.id,
                                fields = listOf(ItemFields.CHAPTERS, ItemFields.TRICKPLAY),
                            )
                            .let(::availablePlaylistEpisodes)

                    if (episodes.isEmpty()) {
                        return null
                    }

                    val episode =
                        episodes.firstOrNull { it.id == nextUpEpisode?.id } ?: episodes.first()

                    items = episodes
                    episode
                }
                BaseItemKind.SEASON -> {
                    val season = repository.getSeason(itemId)
                    val episodes =
                        repository
                            .getEpisodes(
                                seriesId = season.seriesId,
                                seasonId = season.id,
                                fields = listOf(ItemFields.CHAPTERS, ItemFields.TRICKPLAY),
                            )
                            .let(::availablePlaylistEpisodes)

                    if (episodes.isEmpty()) {
                        return null
                    }

                    val episode = episodes.first()

                    items = episodes
                    episode
                }
                BaseItemKind.EPISODE -> {
                    val episode = repository.getEpisode(itemId)
                    if (!episode.isAvailableForPlayback()) return null

                    val episodes =
                        repository
                            .getEpisodes(
                                seriesId = episode.seriesId,
                                seasonId = episode.seasonId,
                                fields = listOf(ItemFields.CHAPTERS, ItemFields.TRICKPLAY),
                            )
                            .let(::availablePlaylistEpisodes)

                    // A direct episode lookup can succeed even if the season list omits it.
                    items = if (episodes.any { it.id == itemId }) episodes else listOf(episode)
                    episode
                }
                else -> null
            }

        if (initialItem == null) {
            return null
        }

        currentItemIndex = items.indexOfFirst { it.id == initialItem.id }
        if (initialItem is FindroidEpisode) {
            seriesPreference = seriesPreferenceFor?.invoke(initialItem.seriesId)
            queueTracks = seriesPreference?.read() ?: SeriesTracks()
        }

        val playbackPosition =
            if (!startFromBeginning) initialItem.playbackPositionTicks.div(10000) else 0
        val playerItem =
            initialItem.loadPlayerItem(
                mediaSourceIndex = mediaSourceIndex,
                playbackPosition = playbackPosition,
                requestedTrackSelection = initialTrackSelection,
            )
        return register(playerItem)
    }

    suspend fun getPreviousPlayerItem(): PlayerItem? = getAdjacentPlayerItem(-1)

    suspend fun getNextPlayerItem(): PlayerItem? = getAdjacentPlayerItem(1)

    private suspend fun getAdjacentPlayerItem(offset: Int): PlayerItem? {
        val request = transition
        val anchor = currentItemIndex
        if (anchor !in items.indices) return null
        val item = items.getOrNull(anchor + offset) ?: return null
        if (playerItems.any { it.itemId == item.id }) return null

        val loaded =
            try {
                item.loadPlayerItem(null, 0L, requestedTrackSelection = null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Failed to retrieve adjacent player item")
                return null
            }
        // A remote skip during the source lookup changes where this item would be inserted.
        if (request !== transition || playerItems.any { it.itemId == item.id }) return null
        return register(loaded)
    }

    fun setCurrentMediaItemIndex(itemId: UUID) {
        transition = Any()
        currentItemIndex = items.indexOfFirst { it.id == itemId }
    }

    fun getDetailsTarget(itemId: UUID): PlaybackDetailsTarget? =
        PlaybackDetailsTargetResolver.resolve(itemId = itemId, items = items)

    fun getMediaStreams(itemId: UUID): List<FindroidMediaStream> =
        mediaStreamsByItem[itemId].orEmpty()

    fun getPlaybackTrackReport(
        itemId: UUID,
        audioTracks: List<Track> = emptyList(),
        subtitleTracks: List<Track> = emptyList(),
    ): PlaybackTrackReport? {
        val item = playerItems.firstOrNull { it.itemId == itemId } ?: return null
        val streams = getMediaStreams(itemId)
        val audioIndex =
            audioTracks.firstOrNull(Track::selected)?.let {
                RuntimeTrackResolver.resolveSourceStream(it, streams, audioTracks)?.index
            } ?: item.initialAudioStreamIndex ?: item.defaultAudioStreamIndex
        val selectedSubtitle = subtitleTracks.firstOrNull(Track::selected)
        val subtitleIndex =
            when {
                selectedSubtitle != null ->
                    RuntimeTrackResolver.resolveSourceStream(
                            selectedSubtitle,
                            streams,
                            subtitleTracks,
                        )
                        ?.index
                subtitleTracks.isNotEmpty() -> InitialTrackSelection.SUBTITLE_OFF
                else -> item.initialSubtitleStreamIndex ?: item.defaultSubtitleStreamIndex
            }
        return PlaybackTrackReport(
            item.mediaSourceId,
            audioIndex,
            subtitleIndex,
            item.transcodeSessionId,
        )
    }

    suspend fun rebuildPlayerItem(itemId: UUID): PlayerItem? {
        val item = items.firstOrNull { it.id == itemId } ?: return null
        val request = transition
        return try {
            item
                .loadPlayerItem(
                    mediaSourceIndex = null,
                    playbackPosition = 0L,
                    requestedTrackSelection = null,
                )
                .let { rebuilt ->
                    if (request !== transition) return null
                    playerItems.removeAll { it.itemId == itemId }
                    register(rebuilt)
                }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Timber.e(error, "Failed to rebuild queued player item %s", itemId)
            null
        }
    }

    fun rememberRuntimeTrackSelection(
        itemId: UUID,
        trackType: Int,
        selectedTrack: Track?,
        runtimeTracks: List<Track>,
        userSelected: Boolean,
    ) {
        val type =
            when (trackType) {
                C.TRACK_TYPE_AUDIO -> MediaStreamType.AUDIO
                C.TRACK_TYPE_TEXT -> MediaStreamType.SUBTITLE
                else -> return
            }
        val streams = getMediaStreams(itemId)
        val stream = selectedTrack?.let {
            RuntimeTrackResolver.resolveSourceStream(it, streams, runtimeTracks)
        }
        val fingerprint = stream?.let { QueueTrackFingerprint.fromStream(it, streams) }
        val off = type == MediaStreamType.SUBTITLE && selectedTrack == null
        queueTracks =
            if (type == MediaStreamType.AUDIO) queueTracks.copy(audio = fingerprint)
            else queueTracks.copy(subtitle = fingerprint, subtitlesOff = off)
        queueTrackSelectionVersion++
        // Automatically restored tracks (including a fallback player's defaults) are
        // queue state only. A failed mapping also leaves the saved choice intact.
        if (!userSelected || (selectedTrack != null && fingerprint == null)) return
        seriesPreference?.select(
            type,
            if (off) InitialTrackSelection.SUBTITLE_OFF else stream?.index,
            streams,
        )
    }

    private suspend fun FindroidItem.loadPlayerItem(
        mediaSourceIndex: Int?,
        playbackPosition: Long,
        requestedTrackSelection: InitialTrackSelection?,
    ): LoadedItem {
        Timber.d("Converting FindroidItem ${this.id} to PlayerItem")
        val selectionVersion = queueTrackSelectionVersion

        val queueSelection =
            if (
                queueTracks != SeriesTracks() &&
                    (requestedTrackSelection?.audioStreamIndex == null ||
                        requestedTrackSelection.subtitleStreamIndex == null)
            ) {
                try {
                    val sources = repository.getMediaSources(id, includePath = false)
                    sources
                        .firstOrNull {
                            it.type == FindroidSourceType.REMOTE &&
                                (requestedTrackSelection == null ||
                                    requestedTrackSelection.mediaSourceId == it.id)
                        }
                        ?.let { queueTracks.resolve(it, requestedTrackSelection) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.w(e, "Unable to match tracks, using playback defaults")
                    null
                }
            } else {
                null
            }
        val candidateSelection = queueSelection ?: requestedTrackSelection
        val mediaSources =
            repository.getMediaSources(
                itemId = id,
                includePath = true,
                initialTrackSelection = candidateSelection,
                isChannelItem = isChannelItem,
            )
        currentCoroutineContext().ensureActive()
        val resolved =
            if (mediaSourceIndex != null && candidateSelection == null) {
                ResolvedPlaybackSource(mediaSources[mediaSourceIndex], null)
            } else {
                PlaybackSourceResolver.resolve(mediaSources, candidateSelection)
            }
        val mediaSource = resolved.source
        if (requestedTrackSelection == null && selectionVersion != queueTrackSelectionVersion) {
            return loadPlayerItem(
                mediaSourceIndex,
                playbackPosition,
                requestedTrackSelection = null,
            )
        }
        if (candidateSelection != null && resolved.initialTrackSelection == null) {
            Timber.d(
                "Discarding invalid track selection item=%s source=%s requestedSource=%s",
                id,
                mediaSource.id,
                candidateSelection.mediaSourceId,
            )
        }
        mediaSource.mediaStreams
            .filter {
                it.isExternal && it.type == MediaStreamType.SUBTITLE && it.path.isNullOrBlank()
            }
            .forEach {
                Timber.d(
                    "Ignoring external subtitle without path item=%s source=%s stream=%s",
                    id,
                    mediaSource.id,
                    it.index,
                )
            }
        val externalSubtitles =
            mediaSource.mediaStreams
                .filter { mediaStream ->
                    mediaStream.isExternal &&
                        mediaStream.type == MediaStreamType.SUBTITLE &&
                        !mediaStream.path.isNullOrBlank()
                }
                .map { mediaStream ->
                    ExternalSubtitle(
                        mediaStream.title,
                        mediaStream.language,
                        mediaStream.path!!.toUri(),
                        externalSubtitleMimeType(mediaStream.codec),
                        mediaStream.index,
                    )
                }
        val trickplayInfo =
            when (this) {
                is FindroidSources -> {
                    this.trickplayInfo?.get(mediaSource.id)?.let {
                        TrickplayInfo(
                            width = it.width,
                            height = it.height,
                            tileWidth = it.tileWidth,
                            tileHeight = it.tileHeight,
                            thumbnailCount = it.thumbnailCount,
                            interval = it.interval,
                            bandwidth = it.bandwidth,
                        )
                    }
                }
                else -> null
            }
        val item =
            PlayerItem(
                name = name,
                itemId = id,
                mediaSourceId = mediaSource.id,
                mediaSourceUri = mediaSource.path,
                transcodeSessionId = mediaSource.transcodeSessionId,
                playbackPosition = playbackPosition,
                parentIndexNumber = if (this is FindroidEpisode) parentIndexNumber else null,
                indexNumber = if (this is FindroidEpisode) indexNumber else null,
                indexNumberEnd = if (this is FindroidEpisode) indexNumberEnd else null,
                externalSubtitles = externalSubtitles,
                chapters = chapters.toPlayerChapters(),
                trickplayInfo = trickplayInfo,
                initialAudioStreamIndex = resolved.initialTrackSelection?.audioStreamIndex,
                initialSubtitleStreamIndex = resolved.initialTrackSelection?.subtitleStreamIndex,
                hasServerTrackDefaults = mediaSource.type == FindroidSourceType.REMOTE,
                defaultAudioStreamIndex = mediaSource.defaultAudioStreamIndex,
                defaultSubtitleStreamIndex = mediaSource.defaultSubtitleStreamIndex,
            )
        return LoadedItem(item, mediaSource.mediaStreams)
    }

    private fun List<FindroidChapter>.toPlayerChapters(): List<PlayerChapter> {
        return this.map { chapter ->
            PlayerChapter(startPosition = chapter.startPosition, name = chapter.name)
        }
    }
}

internal fun availablePlaylistEpisodes(
    episodes: List<FindroidEpisode>,
): List<FindroidEpisode> = episodes.filter(FindroidEpisode::isAvailableForPlayback)

internal fun externalSubtitleMimeType(codec: String): String =
    when (codec.lowercase()) {
        "srt",
        "subrip" -> MimeTypes.APPLICATION_SUBRIP
        "vtt",
        "webvtt" -> MimeTypes.TEXT_VTT
        "ssa",
        "ass" -> MimeTypes.TEXT_SSA
        else -> MimeTypes.TEXT_UNKNOWN
    }
