package dev.jdtech.jellyfin.player.local.presentation

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.models.FindroidSegment
import dev.jdtech.jellyfin.models.FindroidSegmentType
import dev.jdtech.jellyfin.models.InitialTrackSelection
import dev.jdtech.jellyfin.player.core.domain.models.PlayerChapter
import dev.jdtech.jellyfin.player.core.domain.models.PlayerItem
import dev.jdtech.jellyfin.player.core.domain.models.Track
import dev.jdtech.jellyfin.player.core.domain.models.Trickplay
import dev.jdtech.jellyfin.player.core.domain.models.findTrack
import dev.jdtech.jellyfin.player.core.domain.models.withSelectedTrack
import dev.jdtech.jellyfin.player.local.R
import dev.jdtech.jellyfin.player.local.domain.ChapterNavigationController
import dev.jdtech.jellyfin.player.local.domain.ChapterNavigationDirection
import dev.jdtech.jellyfin.player.local.domain.ChapterNavigationState
import dev.jdtech.jellyfin.player.local.domain.ChapterSeekTarget
import dev.jdtech.jellyfin.player.local.domain.InitialTrackApplicationState
import dev.jdtech.jellyfin.player.local.domain.InitialTrackOverride
import dev.jdtech.jellyfin.player.local.domain.InitialTrackOverrideResolver
import dev.jdtech.jellyfin.player.local.domain.MediaSegmentAutoSkipMode
import dev.jdtech.jellyfin.player.local.domain.MediaSegmentPlayback
import dev.jdtech.jellyfin.player.local.domain.MediaSegmentPlaybackDecision
import dev.jdtech.jellyfin.player.local.domain.MediaSegmentPlaybackPreferences
import dev.jdtech.jellyfin.player.local.domain.PlaybackDetailsTarget
import dev.jdtech.jellyfin.player.local.domain.PlaybackReport
import dev.jdtech.jellyfin.player.local.domain.PlaybackReportOwner
import dev.jdtech.jellyfin.player.local.domain.PlaybackRequest
import dev.jdtech.jellyfin.player.local.domain.PlaybackRestartController
import dev.jdtech.jellyfin.player.local.domain.PlaybackRestartTarget
import dev.jdtech.jellyfin.player.local.domain.PlaybackSnapshot
import dev.jdtech.jellyfin.player.local.domain.PlaybackSynchronizationController
import dev.jdtech.jellyfin.player.local.domain.PlaybackSynchronizationSaveCoordinator
import dev.jdtech.jellyfin.player.local.domain.PlaybackSynchronizationSaveOutcome
import dev.jdtech.jellyfin.player.local.domain.PlayerFallback
import dev.jdtech.jellyfin.player.local.domain.PlaylistManager
import dev.jdtech.jellyfin.player.local.domain.PlaylistNavigationController
import dev.jdtech.jellyfin.player.local.domain.PlaylistNavigationDirection
import dev.jdtech.jellyfin.player.local.domain.PlaylistNavigationState
import dev.jdtech.jellyfin.player.local.domain.PlaylistNavigationTarget
import dev.jdtech.jellyfin.player.local.domain.SeriesTrackStore
import dev.jdtech.jellyfin.player.local.domain.preparePlayback
import dev.jdtech.jellyfin.player.local.domain.toTrackOptions
import dev.jdtech.jellyfin.player.local.mpv.MPVPlayer
import dev.jdtech.jellyfin.player.local.mpv.MpvSynchronization
import dev.jdtech.jellyfin.repository.JellyfinRepository
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.settings.domain.Constants
import dev.jdtech.jellyfin.settings.domain.MpvSynchronizationConfigStore
import dev.jdtech.jellyfin.settings.domain.MpvSynchronizationDefaults
import dev.jdtech.jellyfin.settings.domain.MpvSynchronizationKind
import java.util.UUID
import javax.inject.Inject
import kotlin.math.ceil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.jellyfin.sdk.model.api.BaseItemKind
import timber.log.Timber

@HiltViewModel
class PlayerViewModel
@Inject
constructor(
    private val application: Application,
    private val playlistManager: PlaylistManager,
    private val repository: JellyfinRepository,
    private val appPreferences: AppPreferences,
    private val mpvSynchronizationConfigStore: MpvSynchronizationConfigStore,
    private val savedStateHandle: SavedStateHandle,
    private val seriesTrackStore: SeriesTrackStore,
) : ViewModel(), Player.Listener {
    var player: Player
        private set

    private val _uiState =
        MutableStateFlow(
            UiState(
                playerBackend = appPreferences.getValue(appPreferences.playerBackend),
                currentItemTitle = "",
                currentDetailsTarget = null,
                currentSegment = null,
                currentSkipButtonStringRes = R.string.player_controls_skip_intro,
                currentTrickplay = null,
                currentChapters = emptyList(),
                playlistNavigation = PlaylistNavigationState(false, false),
                audioTracks = emptyList(),
                subtitleTracks = emptyList(),
                fileLoaded = false,
                synchronization = null,
            ),
        )
    val uiState = _uiState.asStateFlow()

    private val eventsChannel = Channel<PlayerEvents>()
    val eventsChannelFlow = eventsChannel.receiveAsFlow()

    data class UiState(
        val playerBackend: String,
        val playbackFailed: Boolean = false,
        val currentItemTitle: String,
        val currentDetailsTarget: PlaybackDetailsTarget?,
        val currentSegment: FindroidSegment?,
        val currentSkipButtonStringRes: Int,
        val currentTrickplay: Trickplay?,
        val currentChapters: List<PlayerChapter>,
        val playlistNavigation: PlaylistNavigationState,
        val audioTracks: List<Track>,
        val subtitleTracks: List<Track>,
        val fileLoaded: Boolean,
        val synchronization: PlaybackSynchronizationUiState?,
    )

    data class PlaybackSynchronizationUiState(
        val audioBaselineMs: Long,
        val audioEffectiveMs: Long,
        val subtitleBaselineMs: Long,
        val subtitleEffectiveMs: Long,
        val canEditSubtitle: Boolean,
    )

    private var items: MutableList<PlayerItem> = mutableListOf()

    var playWhenReady = true
    private var tvPlayback = false
    private val fallback = PlayerFallback()
    private var playbackRequest: PlaybackRequest? = null
    private var failedRequest: PlaybackRequest? = null
    private var playbackLoadJob: Job? = null
    private var acceptPlayerErrors = false
    private val mediaSegmentPlayback = MediaSegmentPlayback()
    private val reportingContext = repository.capturePlaybackReportingContext()
    private val reportOwner =
        PlaybackReportOwner(
            dispatcher = Dispatchers.IO,
            send = { report ->
                when (report) {
                    is PlaybackReport.Start ->
                        repository.postPlaybackStart(
                            reportingContext,
                            report.snapshot.itemId,
                            report.snapshot.isPaused,
                            report.snapshot.trackReport,
                        )
                    is PlaybackReport.Progress ->
                        repository.postPlaybackProgress(
                            reportingContext,
                            report.snapshot.itemId,
                            report.snapshot.positionMs * 10_000,
                            report.snapshot.isPaused,
                            report.snapshot.trackReport,
                        )
                    is PlaybackReport.Stop ->
                        repository.postPlaybackStop(
                            reportingContext,
                            report.report.itemId,
                            report.report.positionTicks,
                            report.report.playedPercentage,
                            report.trackReport,
                        )
                }
            },
            onFailure = { Timber.e(it) },
        )
    private var tvBackgrounded = false
    private val playbackRestartController = PlaybackRestartController()
    private val chapterNavigationController = ChapterNavigationController()
    private val playlistNavigationController = PlaylistNavigationController()
    private val initialTrackApplicationState = InitialTrackApplicationState()
    private val playbackSynchronizationController = PlaybackSynchronizationController()
    private val playbackSynchronizationSaveCoordinator =
        PlaybackSynchronizationSaveCoordinator(
            scope = viewModelScope,
            write = { kind, valueMs ->
                withContext(Dispatchers.IO) {
                    mpvSynchronizationConfigStore.write(kind, valueMs).map {}
                }
            },
            onOutcome = ::onSynchronizationSaveOutcome,
        )
    private val mpvSynchronization
        get() = player as MpvSynchronization

    private val onMpvFileLoaded = { synchronizeMpvFile() }
    private var adjacentTrackRefreshJob: Job? = null
    private var mediaTransitionJob: Job? = null

    // Segments preferences
    var segmentsSkipButton: Boolean = false
    private var segmentsSkipButtonTypes: Set<FindroidSegmentType> = emptySet()
    var segmentsSkipButtonDuration: Long = 0L
    var segmentsAutoSkip: Boolean = false
    private var segmentsAutoSkipTypes: Set<FindroidSegmentType> = emptySet()
    private var segmentsAutoSkipMode: MediaSegmentAutoSkipMode? = null
    val chapterMarkersEnabled: Boolean =
        appPreferences.getValue(appPreferences.playerChapterMarkers)

    var playbackSpeed: Float = 1f

    var isInPictureInPictureMode: Boolean = false

    init {
        segmentsSkipButton = appPreferences.getValue(appPreferences.playerMediaSegmentsSkipButton)
        segmentsSkipButtonTypes =
            appPreferences
                .getValue(appPreferences.playerMediaSegmentsSkipButtonType)
                .toFindroidSegmentTypes()
        segmentsSkipButtonDuration =
            appPreferences.getValue(appPreferences.playerMediaSegmentsSkipButtonDuration)
        segmentsAutoSkip = appPreferences.getValue(appPreferences.playerMediaSegmentsAutoSkip)
        segmentsAutoSkipTypes =
            appPreferences
                .getValue(appPreferences.playerMediaSegmentsAutoSkipType)
                .toFindroidSegmentTypes()
        segmentsAutoSkipMode =
            when (appPreferences.getValue(appPreferences.playerMediaSegmentsAutoSkipMode)) {
                Constants.PlayerMediaSegmentsAutoSkip.ALWAYS -> MediaSegmentAutoSkipMode.ALWAYS
                Constants.PlayerMediaSegmentsAutoSkip.PIP ->
                    MediaSegmentAutoSkipMode.PICTURE_IN_PICTURE
                else -> null
            }

        player = createPlayer(_uiState.value.playerBackend)
    }

    private fun createPlayer(playerBackend: String): Player {
        val trackSelector = DefaultTrackSelector(application)
        val audioAttributes =
            AudioAttributes.Builder()
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .setUsage(C.USAGE_MEDIA)
                .build()

        trackSelector.setParameters(
            trackSelector
                .buildUponParameters()
                .setTunnelingEnabled(true)
                .setPreferredAudioLanguage(
                    appPreferences.getValue(appPreferences.preferredAudioLanguage),
                )
                .setPreferredTextLanguage(
                    appPreferences.getValue(appPreferences.preferredSubtitleLanguage),
                ),
        )

        val created =
            when (playerBackend) {
                "exoplayer" -> {
                    val renderersFactory =
                        DefaultRenderersFactory(application)
                            .setExtensionRendererMode(
                                DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON,
                            )
                    ExoPlayer.Builder(application, renderersFactory)
                        .setAudioAttributes(audioAttributes, true)
                        .setTrackSelector(trackSelector)
                        .setSeekBackIncrementMs(
                            appPreferences.getValue(appPreferences.playerSeekBackInc),
                        )
                        .setSeekForwardIncrementMs(
                            appPreferences.getValue(appPreferences.playerSeekForwardInc),
                        )
                        .setPauseAtEndOfMediaItems(true)
                        .build()
                }
                "mpv" -> {
                    MPVPlayer.Builder(application)
                        .setAudioAttributes(audioAttributes, true)
                        .setTrackSelectionParameters(trackSelector.parameters)
                        .setSeekBackIncrementMs(
                            appPreferences.getValue(appPreferences.playerSeekBackInc),
                        )
                        .setSeekForwardIncrementMs(
                            appPreferences.getValue(appPreferences.playerSeekForwardInc),
                        )
                        .setPauseAtEndOfMediaItems(true)
                        .setVideoOutput(appPreferences.getValue(appPreferences.playerMpvVo))
                        .setAudioOutput(appPreferences.getValue(appPreferences.playerMpvAo))
                        .setHwDec(appPreferences.getValue(appPreferences.playerMpvHwdec))
                        .build()
                }

                else -> throw RuntimeException("$playerBackend is not a valid player backend")
            }
        if (created !is ExoPlayer) trackSelector.release()
        (created as? MpvSynchronization)?.addFileLoadedListener(onMpvFileLoaded)
        return created
    }

    private val playlistNavigationTarget =
        object : PlaylistNavigationTarget {
            override fun hasPreviousMediaItem(): Boolean = player.hasPreviousMediaItem()

            override fun hasNextMediaItem(): Boolean = player.hasNextMediaItem()

            override fun isPreviousMediaItemCommandAvailable(): Boolean =
                player.isCommandAvailable(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)

            override fun isNextMediaItemCommandAvailable(): Boolean =
                player.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)

            override fun seekToPreviousMediaItem() {
                updatePlaybackProgress()
                player.seekToPreviousMediaItem()
            }

            override fun seekToNextMediaItem() {
                updatePlaybackProgress()
                player.seekToNextMediaItem()
            }

            override fun playWhenReady(): Boolean = player.playWhenReady

            override fun play() = player.play()

            override fun pause() = player.pause()
        }

    fun initializePlayer(
        itemId: UUID,
        itemKind: String,
        startFromBeginning: Boolean,
        initialTrackSelection: InitialTrackSelection? = null,
        tvPlayback: Boolean = false,
    ) {
        if (tvPlayback && playbackRequest != null) return
        this.tvPlayback = tvPlayback
        fallback.reset()
        player.addListener(this)
        updateTrackOptions(player.currentTracks)
        loadPlayback(
            PlaybackRequest(
                itemId,
                BaseItemKind.fromName(itemKind),
                startFromBeginning,
                initialTrackSelection,
            ),
        )
    }

    fun retryPlayback() {
        val request = failedRequest ?: return
        acceptPlayerErrors = false
        fallback.reset()
        player.stop()
        loadPlayback(request)
    }

    private fun loadPlayback(request: PlaybackRequest) {
        playbackLoadJob?.cancel()
        playbackRequest = request
        failedRequest = null
        _uiState.update { it.copy(playbackFailed = false, fileLoaded = false) }

        playbackLoadJob = viewModelScope.launch {
            try {
                preparePlayback(
                    player,
                    load = {
                        val item =
                            playlistManager.getInitialItem(
                                itemId = request.itemId,
                                itemKind = request.kind,
                                startFromBeginning = request.startFromBeginning,
                                initialTrackSelection = request.trackSelection,
                                seriesPreferenceFor =
                                    if (tvPlayback) seriesTrackStore::forSeries else null,
                            ) ?: throw IllegalStateException("No playable media source")
                        if (!isActive) return@preparePlayback false
                        val media = item.toMediaItem()
                        val startPosition =
                            request.positionMs
                                ?: if (request.startFromBeginning) 0L
                                else savedPosition(item.itemId) ?: item.playbackPosition

                        playbackRequest =
                            request.forRetry(
                                item.itemId,
                                item.kind(),
                                startPosition,
                                item.initialSelection(),
                            )
                        items = mutableListOf(item)
                        acceptPlayerErrors = true
                        player.setMediaItems(listOf(media), 0, startPosition)
                        true
                    },
                    shouldPlay = {
                        failedRequest == null && !tvBackgrounded && (!tvPlayback || playWhenReady)
                    },
                )
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                Timber.e(error, "Could not initialize playback")
                if (!isActive) return@launch
                showPlaybackFailure(request)
                if (!tvPlayback) {
                    Toast.makeText(application, R.string.playback_error, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun PlayerItem.kind() =
        if (playlistManager.getDetailsTarget(itemId) is PlaybackDetailsTarget.Season)
            BaseItemKind.EPISODE
        else BaseItemKind.MOVIE

    private fun PlayerItem.initialSelection() =
        mediaSourceId
            .takeIf { it.isNotBlank() }
            ?.let { InitialTrackSelection(it, initialAudioStreamIndex, initialSubtitleStreamIndex) }

    override fun onPlayerError(error: PlaybackException) {
        if (!acceptPlayerErrors || !tvPlayback) return
        val request = playbackRequest ?: return
        acceptPlayerErrors = false
        Timber.e(error, "Playback failed in %s", _uiState.value.playerBackend)
        mediaTransitionJob?.cancel()
        adjacentTrackRefreshJob?.cancel()
        val currentId = player.currentMediaItem?.mediaId?.toUuidOrNull()
        val item = items.firstOrNull { it.itemId == currentId }
        val retry =
            if (item == null) request
            else {
                val state = _uiState.value
                val selection =
                    if (
                        state.fileLoaded &&
                            (state.audioTracks.isNotEmpty() || state.subtitleTracks.isNotEmpty())
                    ) {
                        playlistManager
                            .getPlaybackTrackReport(
                                item.itemId,
                                state.audioTracks,
                                state.subtitleTracks,
                            )
                            ?.takeIf { it.mediaSourceId.isNotBlank() }
                            ?.let {
                                InitialTrackSelection(
                                    it.mediaSourceId,
                                    it.audioStreamIndex,
                                    it.subtitleStreamIndex,
                                )
                            }
                    } else null
                val position =
                    player.currentPosition.takeIf { it > 0L || (it == 0L && state.fileLoaded) }
                        ?: request.positionMs?.takeIf { request.itemId == item.itemId }
                        ?: savedPosition(item.itemId)
                request.forRetry(
                    item.itemId,
                    item.kind(),
                    position,
                    selection ?: item.initialSelection(),
                )
            }
        val alternate =
            if (appPreferences.getValue(appPreferences.automaticPlayerFallback)) {
                fallback.nextBackend(retry.itemId, _uiState.value.playerBackend, error.errorCode)
            } else null
        if (alternate == null) {
            showPlaybackFailure(retry)
            return
        }

        // Finish the outgoing Media3 callback before releasing its player.
        val failedPlayer = player
        viewModelScope.launch {
            yield()
            if (
                player !== failedPlayer ||
                    player.currentMediaItem?.mediaId?.toUuidOrNull() != currentId
            )
                return@launch
            val replacement =
                try {
                    createPlayer(alternate)
                } catch (e: Exception) {
                    Timber.e(e, "Failed to initialize fallback player")
                    showPlaybackFailure(retry)
                    return@launch
                } catch (e: LinkageError) {
                    Timber.e(e, "Fallback player unavailable")
                    showPlaybackFailure(retry)
                    return@launch
                }
            detachPlayer()
            player = replacement
            player.addListener(this@PlayerViewModel)
            _uiState.update {
                it.copy(
                    playerBackend = alternate,
                    synchronization = null,
                    audioTracks = emptyList(),
                    subtitleTracks = emptyList(),
                )
            }
            Toast.makeText(
                    application,
                    application.getString(
                        R.string.trying_player,
                        if (alternate == "mpv") "MPV" else "ExoPlayer",
                    ),
                    Toast.LENGTH_SHORT,
                )
                .show()
            loadPlayback(retry)
        }
    }

    private fun showPlaybackFailure(request: PlaybackRequest) {
        acceptPlayerErrors = false
        mediaTransitionJob?.cancel()
        adjacentTrackRefreshJob?.cancel()
        failedRequest = request
        _uiState.update {
            it.copy(playbackFailed = true, fileLoaded = false, currentSegment = null)
        }
    }

    private fun savedPosition(itemId: UUID): Long? =
        savedStateHandle.get<Long>("position")?.takeIf {
            savedStateHandle.get<String>("positionItemId") == itemId.toString()
        }

    private fun PlayerItem.toMediaItem(): MediaItem {
        val streamUrl = mediaSourceUri
        val mediaSubtitles = externalSubtitles.map { externalSubtitle ->
            MediaItem.SubtitleConfiguration.Builder(externalSubtitle.uri)
                .setId(externalSubtitle.streamIndex?.toString())
                .setLabel(
                    externalSubtitle.title.ifBlank { application.getString(R.string.external) },
                )
                .setMimeType(externalSubtitle.mimeType)
                .setLanguage(externalSubtitle.language)
                .build()
        }

        val mediaItem =
            MediaItem.Builder()
                .setMediaId(itemId.toString())
                .setUri(streamUrl)
                .setMediaMetadata(MediaMetadata.Builder().setTitle(name).build())
                .setSubtitleConfigurations(mediaSubtitles)
                .build()

        return mediaItem
    }

    private fun releasePlayer() {
        reportOwner.finish(playbackSnapshot())
        reportOwner.close()
        _uiState.update { it.copy(currentTrickplay = null) }
        playWhenReady = false
        detachPlayer()
    }

    private fun detachPlayer() {
        player.removeListener(this)
        if (player is MpvSynchronization) {
            mpvSynchronization.removeFileLoadedListener(onMpvFileLoaded)
        }
        player.release()
    }

    fun updatePlaybackProgress() {
        if (player.playbackState != Player.STATE_READY) return
        val snapshot = playbackSnapshot() ?: return
        if (snapshot.positionMs < 0) return
        savedStateHandle["position"] = snapshot.positionMs
        savedStateHandle["positionItemId"] = snapshot.itemId.toString()
        reportOwner.progress(snapshot)
    }

    fun onTvPlayerResumed() {
        tvBackgrounded = false
    }

    fun pauseTvPlayerForBackground() {
        tvBackgrounded = true
        playWhenReady = false
        player.pause()
        updatePlaybackProgress()
    }

    private fun playbackSnapshot(): PlaybackSnapshot? {
        val itemId = player.currentMediaItem?.mediaId?.toUuidOrNull() ?: return null
        return PlaybackSnapshot(
            itemId,
            player.currentPosition,
            player.duration,
            !player.isPlaying,
            currentPlaybackTrackReport(itemId),
        )
    }

    fun updateCurrentSegment() {
        Timber.d("Updating current segment")
        viewModelScope.launch(Dispatchers.Main) {
            when (
                val decision =
                    mediaSegmentPlayback.decisionAt(
                        positionMs = player.currentPosition,
                        isInPictureInPictureMode = isInPictureInPictureMode,
                        preferences = mediaSegmentPlaybackPreferences(),
                    )
            ) {
                is MediaSegmentPlaybackDecision.AutoSkip -> {
                    Timber.tag("SegmentInfo").d("autoSkipSegment: %s", decision.segment)
                    skipSegment(decision.segment)
                }
                is MediaSegmentPlaybackDecision.ManualPrompt -> {
                    Timber.tag("SegmentInfo").d("promptSegment: %s", decision.segment)
                    _uiState.update {
                        it.copy(
                            currentSegment = decision.segment,
                            currentSkipButtonStringRes =
                                getSkipButtonTextStringId(decision.segment),
                        )
                    }
                }
                MediaSegmentPlaybackDecision.None -> {
                    if (_uiState.value.currentSegment != null) {
                        _uiState.update { it.copy(currentSegment = null) }
                    }
                }
            }
        }
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        if (_uiState.value.playbackFailed) return
        Timber.d("Playing MediaItem: ${mediaItem?.mediaId}")
        mediaTransitionJob?.cancel()
        adjacentTrackRefreshJob?.cancel()
        chapterNavigationController.reset()
        val transitionedItemId = mediaItem?.mediaId?.toUuidOrNull()
        _uiState.update {
            it.copy(
                currentSegment = null,
                currentChapters = emptyList(),
                currentTrickplay = null,
                currentDetailsTarget = transitionedItemId?.let(playlistManager::getDetailsTarget),
                playlistNavigation = playlistNavigationController.state(playlistNavigationTarget),
            )
        }
        val transitionedMediaId = mediaItem?.mediaId ?: return
        if (player is MpvSynchronization) {
            playbackSynchronizationController.onMediaChanged(transitionedMediaId)
            updateSynchronizationUiState()
        }
        val itemId = transitionedItemId ?: return
        initialTrackApplicationState.reset(itemId)
        beginPlaybackPass(itemId = itemId)
        playlistManager.setCurrentMediaItemIndex(itemId)
        mediaTransitionJob = viewModelScope.launch {
            try {
                items
                    .first { it.itemId.toString() == transitionedMediaId }
                    .let { item ->
                        val itemTitle =
                            if (item.parentIndexNumber != null && item.indexNumber != null) {
                                if (item.indexNumberEnd == null) {
                                    "S${item.parentIndexNumber}:E${item.indexNumber} - ${item.name}"
                                } else {
                                    "S${item.parentIndexNumber}:E${item.indexNumber}-${item.indexNumberEnd} - ${item.name}"
                                }
                            } else {
                                item.name
                            }
                        if (player.currentMediaItem?.mediaId != transitionedMediaId) return@launch
                        _uiState.update {
                            it.copy(
                                currentItemTitle = itemTitle,
                                currentSegment = null,
                                currentChapters = item.chapters,
                                fileLoaded = false,
                            )
                        }

                        if (segmentsSkipButton || segmentsAutoSkip) {
                            launch { getSegments(item.itemId) }
                        }

                        val previousItem = playlistManager.getPreviousPlayerItem()
                        if (previousItem != null) {
                            items.add(player.currentMediaItemIndex, previousItem)
                            player.addMediaItem(
                                player.currentMediaItemIndex,
                                previousItem.toMediaItem(),
                            )
                        }

                        val nextItem = playlistManager.getNextPlayerItem()
                        if (nextItem != null) {
                            items.add(player.currentMediaItemIndex + 1, nextItem)
                            player.addMediaItem(
                                player.currentMediaItemIndex + 1,
                                nextItem.toMediaItem(),
                            )
                        }

                        updatePlaylistNavigationState()

                        if (appPreferences.getValue(appPreferences.playerTrickplay)) {
                            getTrickplay(item)
                        }
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e)
            }
        }
    }

    override fun onTimelineChanged(timeline: Timeline, reason: Int) {
        updatePlaylistNavigationState()
    }

    override fun onAvailableCommandsChanged(availableCommands: Player.Commands) {
        updatePlaylistNavigationState()
    }

    private fun updatePlaylistNavigationState() {
        val navigation = playlistNavigationController.state(playlistNavigationTarget)
        _uiState.update { state -> state.copy(playlistNavigation = navigation) }
    }

    private fun navigatePlaylist(direction: PlaylistNavigationDirection): Boolean =
        playlistNavigationController.navigate(direction, playlistNavigationTarget)

    fun goToPreviousEpisode(): Boolean = navigatePlaylist(PlaylistNavigationDirection.Previous)

    fun goToNextEpisode(): Boolean = navigatePlaylist(PlaylistNavigationDirection.Next)

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        if (playWhenReady) {
            if (tvBackgrounded) {
                player.pause()
                return
            }
            this.playWhenReady = true
        } else if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) {
            updatePlaybackProgress()
        }
        // Report playback stopped for current item and transition to the next one
        if (
            !playWhenReady &&
                !player.playWhenReady &&
                reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM &&
                player.playbackState == ExoPlayer.STATE_READY
        ) {
            if (player.hasNextMediaItem() && reportOwner.complete(playbackSnapshot())) {
                player.seekToNextMediaItem()
                if (!tvBackgrounded) player.play()
            }
        }
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onPositionDiscontinuity(reason: Int) {
        chapterNavigationController.onPositionDiscontinuity(
            isSeek = reason == Player.DISCONTINUITY_REASON_SEEK,
        )
    }

    override fun onEvents(player: Player, events: Player.Events) {
        playbackSnapshot()?.let(reportOwner::snapshot)
    }

    override fun onPlaybackStateChanged(state: Int) {
        var stateString = "UNKNOWN_STATE             -"
        when (state) {
            ExoPlayer.STATE_IDLE -> {
                stateString = "ExoPlayer.STATE_IDLE      -"
            }
            ExoPlayer.STATE_BUFFERING -> {
                stateString = "ExoPlayer.STATE_BUFFERING -"
            }
            ExoPlayer.STATE_READY -> {
                stateString = "ExoPlayer.STATE_READY     -"
                _uiState.update { it.copy(fileLoaded = true) }
            }
            ExoPlayer.STATE_ENDED -> {
                if (!acceptPlayerErrors) return
                stateString = "ExoPlayer.STATE_ENDED     -"
                if (player.playbackState == state && reportOwner.complete(playbackSnapshot())) {
                    eventsChannel.trySend(PlayerEvents.NavigateBack)
                }
            }
        }
        Timber.d("Changed player state to $stateString")
    }

    override fun onCleared() {
        super.onCleared()
        Timber.d("Clearing Player ViewModel")
        releasePlayer()
    }

    private fun Tracks.toPlaybackTrackOptions(type: Int): List<Track> =
        toTrackOptions(
            type,
            if (type == C.TRACK_TYPE_TEXT) (player as? MPVPlayer)?.externalSubtitleStreamIndices
            else null,
        )

    fun currentTrackOptions(trackType: @C.TrackType Int): List<Track> =
        player.currentTracks.toPlaybackTrackOptions(trackType)

    /**
     * Select an exact Media3 group/format pair. Passing two null indices disables the type.
     * Mismatched, unsupported, or stale identities are rejected without changing the player.
     */
    fun switchToTrack(
        trackType: @C.TrackType Int,
        groupIndex: Int?,
        trackIndex: Int?,
    ): Boolean {
        if (groupIndex == null && trackIndex == null) {
            markManualTrackSelection(trackType)
            player.trackSelectionParameters =
                player.trackSelectionParameters
                    .buildUpon()
                    .clearOverridesOfType(trackType)
                    .setTrackTypeDisabled(trackType, true)
                    .build()
            updateSelectedTrack(trackType, groupIndex = null, trackIndex = null)
            rememberRuntimeTrackSelection(
                trackType = trackType,
                selectedTrack = null,
                userSelected = true,
            )
            refreshAdjacentTrackSelections()
            return true
        }

        if (groupIndex == null || trackIndex == null) return false
        val requestedTrack =
            currentTrackOptions(trackType).findTrack(trackType, groupIndex, trackIndex)
                ?: return false
        if (!requestedTrack.supported) return false
        val group = player.currentTracks.groups.getOrNull(groupIndex) ?: return false
        if (
            group.type != trackType ||
                trackIndex !in 0 until group.mediaTrackGroup.length ||
                !group.isTrackSupported(trackIndex)
        ) {
            return false
        }

        markManualTrackSelection(trackType)
        player.trackSelectionParameters =
            player.trackSelectionParameters
                .buildUpon()
                .setOverrideForType(
                    TrackSelectionOverride(group.mediaTrackGroup, trackIndex),
                )
                .setTrackTypeDisabled(trackType, false)
                .build()
        updateSelectedTrack(trackType, groupIndex, trackIndex)
        rememberRuntimeTrackSelection(
            trackType = trackType,
            selectedTrack = requestedTrack,
            userSelected = true,
        )
        refreshAdjacentTrackSelections()
        return true
    }

    override fun onTracksChanged(tracks: Tracks) {
        updateTrackOptions(tracks)
        applyInitialTrackSelection(tracks)
    }

    private fun markManualTrackSelection(trackType: Int) {
        player.currentMediaItem?.mediaId?.toUuidOrNull()?.let {
            initialTrackApplicationState.markApplied(it, trackType)
        }
    }

    private fun applyInitialTrackSelection(tracks: Tracks) {
        val itemId = player.currentMediaItem?.mediaId?.toUuidOrNull() ?: return
        if (tracks.groups.isEmpty()) return
        val item = items.firstOrNull { it.itemId == itemId } ?: return
        val runtimeTracks =
            tracks.toPlaybackTrackOptions(C.TRACK_TYPE_AUDIO) +
                tracks.toPlaybackTrackOptions(C.TRACK_TYPE_TEXT)
        val overrides =
            InitialTrackOverrideResolver.resolve(
                item = item,
                jellyfinStreams = playlistManager.getMediaStreams(itemId),
                runtimeTracks = runtimeTracks,
                alwaysShowSubtitles = appPreferences.getValue(appPreferences.alwaysShowSubtitles),
                preferredAudioLanguage =
                    appPreferences.getValue(appPreferences.preferredAudioLanguage),
                preferredSubtitleLanguage =
                    appPreferences.getValue(appPreferences.preferredSubtitleLanguage),
            )
        val resolvedTypes = overrides.mapTo(mutableSetOf()) { it.trackType }
        val unresolved = buildMap {
            item.initialAudioStreamIndex?.let { put(C.TRACK_TYPE_AUDIO, it) }
            item.initialSubtitleStreamIndex
                ?.takeUnless { it == InitialTrackSelection.SUBTITLE_OFF }
                ?.let { put(C.TRACK_TYPE_TEXT, it) }
        }
        unresolved
            .filterKeys {
                it !in resolvedTypes &&
                    !initialTrackApplicationState.isApplied(itemId, it) &&
                    initialTrackApplicationState.markFailureLogged(itemId, it)
            }
            .forEach { (trackType, streamIndex) ->
                Timber.d(
                    "Initial runtime track unavailable item=%s source=%s stream=%s type=%s",
                    itemId,
                    item.mediaSourceId,
                    streamIndex,
                    trackType,
                )
            }
        overrides
            .filter { !initialTrackApplicationState.isApplied(itemId, it.trackType) }
            .forEach { override ->
                when (override) {
                    is InitialTrackOverride.Select -> {
                        if (canApplyExactTrackOverride(override.track)) {
                            // Track parameter updates may synchronously emit another callback.
                            initialTrackApplicationState.markApplied(itemId, override.trackType)
                            applyExactTrackOverride(override.track)
                            if (override.remember) {
                                rememberRuntimeTrackSelection(
                                    trackType = override.track.type,
                                    selectedTrack = override.track,
                                    userSelected = false,
                                )
                                refreshAdjacentTrackSelections()
                            }
                        }
                    }
                    is InitialTrackOverride.Disable -> {
                        // Track parameter updates may synchronously emit another callback.
                        if (!override.pending) {
                            initialTrackApplicationState.markApplied(itemId, override.trackType)
                        }
                        if (
                            !player.trackSelectionParameters.disabledTrackTypes.contains(
                                override.trackType,
                            )
                        ) {
                            disableTrackType(override.trackType)
                        }
                        if (override.remember) {
                            rememberRuntimeTrackSelection(
                                trackType = override.trackType,
                                selectedTrack = null,
                                userSelected = false,
                            )
                            refreshAdjacentTrackSelections()
                        }
                    }
                }
            }
    }

    private val InitialTrackOverride.trackType: Int
        get() =
            when (this) {
                is InitialTrackOverride.Select -> track.type
                is InitialTrackOverride.Disable -> trackType
            }

    private fun canApplyExactTrackOverride(track: Track): Boolean {
        val group = player.currentTracks.groups.getOrNull(track.groupIndex) ?: return false
        return track.supported && group.isTrackSupported(track.trackIndex)
    }

    private fun applyExactTrackOverride(track: Track) {
        val group = player.currentTracks.groups[track.groupIndex]
        player.trackSelectionParameters =
            player.trackSelectionParameters
                .buildUpon()
                .setOverrideForType(
                    TrackSelectionOverride(group.mediaTrackGroup, track.trackIndex),
                )
                .setTrackTypeDisabled(track.type, false)
                .build()
    }

    private fun disableTrackType(trackType: Int) {
        player.trackSelectionParameters =
            player.trackSelectionParameters
                .buildUpon()
                .clearOverridesOfType(trackType)
                .setTrackTypeDisabled(trackType, true)
                .build()
    }

    private fun rememberRuntimeTrackSelection(
        trackType: Int,
        selectedTrack: Track?,
        userSelected: Boolean,
    ) {
        val itemId = player.currentMediaItem?.mediaId?.toUuidOrNull() ?: return
        playlistManager.rememberRuntimeTrackSelection(
            itemId = itemId,
            trackType = trackType,
            selectedTrack = selectedTrack,
            runtimeTracks = currentTrackOptions(trackType),
            userSelected = userSelected,
        )
    }

    private fun refreshAdjacentTrackSelections() {
        val anchorMediaId = player.currentMediaItem?.mediaId ?: return
        val adjacentItemIds =
            listOf(player.currentMediaItemIndex - 1, player.currentMediaItemIndex + 1)
                .filter { it in 0 until player.mediaItemCount }
                .mapNotNull { player.getMediaItemAt(it).mediaId.toUuidOrNull() }
        adjacentTrackRefreshJob?.cancel()
        adjacentTrackRefreshJob = viewModelScope.launch {
            adjacentItemIds.forEach { itemId ->
                val rebuilt = playlistManager.rebuildPlayerItem(itemId) ?: return@forEach
                if (player.currentMediaItem?.mediaId != anchorMediaId) return@launch
                val timelineIndex =
                    (0 until player.mediaItemCount).firstOrNull {
                        player.getMediaItemAt(it).mediaId == itemId.toString()
                    } ?: return@forEach
                items
                    .indexOfFirst { it.itemId == itemId }
                    .takeIf { it >= 0 }
                    ?.let { items[it] = rebuilt }
                initialTrackApplicationState.reset(itemId)
                player.replaceMediaItem(timelineIndex, rebuilt.toMediaItem())
            }
        }
    }

    private fun updateTrackOptions(tracks: Tracks) {
        _uiState.update {
            it.copy(
                audioTracks = tracks.toPlaybackTrackOptions(C.TRACK_TYPE_AUDIO),
                subtitleTracks = tracks.toPlaybackTrackOptions(C.TRACK_TYPE_TEXT),
            )
        }
        updateSynchronizationUiState()
    }

    private fun updateSelectedTrack(
        trackType: @C.TrackType Int,
        groupIndex: Int?,
        trackIndex: Int?,
    ) {
        _uiState.update { state ->
            when (trackType) {
                C.TRACK_TYPE_AUDIO ->
                    state.copy(
                        audioTracks = state.audioTracks.withSelectedTrack(groupIndex, trackIndex),
                    )
                C.TRACK_TYPE_TEXT ->
                    state.copy(
                        subtitleTracks =
                            state.subtitleTracks.withSelectedTrack(groupIndex, trackIndex),
                    )
                else -> state
            }
        }
        updateSynchronizationUiState()
    }

    fun setSynchronization(kind: MpvSynchronizationKind, valueMs: Long): Boolean {
        if (!hasInitializedSynchronization() || !canEditSynchronization(kind)) return false
        playbackSynchronizationController.setEffective(kind, valueMs)
        mpvSynchronization.setSynchronization(kind, valueMs)
        updateSynchronizationUiState()
        return true
    }

    fun resetSynchronization(kind: MpvSynchronizationKind): Boolean {
        if (!hasInitializedSynchronization() || !canEditSynchronization(kind)) return false
        playbackSynchronizationController.reset(kind)
        mpvSynchronization.setSynchronization(
            kind,
            playbackSynchronizationController.effective(kind),
        )
        updateSynchronizationUiState()
        return true
    }

    fun useCurrentSynchronizationAsDefault(kind: MpvSynchronizationKind): Boolean {
        if (!hasInitializedSynchronization() || !canEditSynchronization(kind)) return false
        val effectiveMs = playbackSynchronizationController.effective(kind)
        val mediaId = player.currentMediaItem?.mediaId ?: return false
        val sessionToken = playbackSynchronizationController.sessionToken(mediaId) ?: return false
        playbackSynchronizationSaveCoordinator.enqueue(
            kind = kind,
            valueMs = effectiveMs,
            mediaId = mediaId,
            sessionToken = sessionToken,
        )
        return true
    }

    private fun onSynchronizationSaveOutcome(outcome: PlaybackSynchronizationSaveOutcome) {
        if (
            playbackSynchronizationController.sessionToken(outcome.mediaId) != outcome.sessionToken
        ) {
            return
        }
        when (outcome) {
            is PlaybackSynchronizationSaveOutcome.Success -> {
                if (
                    playbackSynchronizationController.promoteIfCurrent(
                        mediaId = outcome.mediaId,
                        sessionToken = outcome.sessionToken,
                        kind = outcome.kind,
                        savedValueMs = outcome.valueMs,
                    )
                ) {
                    updateSynchronizationUiState()
                }
            }
            is PlaybackSynchronizationSaveOutcome.Failure -> {
                if (!outcome.shouldNotify) return
                Timber.e(outcome.error)
                Toast.makeText(
                        application,
                        R.string.synchronization_save_failed,
                        Toast.LENGTH_LONG,
                    )
                    .show()
            }
        }
    }

    private fun synchronizeMpvFile() {
        val mediaId = player.currentMediaItem?.mediaId ?: return
        val observed =
            MpvSynchronizationDefaults(
                audioMs =
                    mpvSynchronization.getSynchronization(MpvSynchronizationKind.AUDIO) ?: return,
                subtitleMs =
                    mpvSynchronization.getSynchronization(MpvSynchronizationKind.SUBTITLE)
                        ?: return,
            )
        val defaults = mpvSynchronizationConfigStore.readDefaults().getOrElse { observed }
        val effective = playbackSynchronizationController.onFileLoaded(mediaId, defaults, observed)
        mpvSynchronization.setSynchronization(MpvSynchronizationKind.AUDIO, effective.audioMs)
        mpvSynchronization.setSynchronization(MpvSynchronizationKind.SUBTITLE, effective.subtitleMs)
        updateSynchronizationUiState()
    }

    private fun canEditSynchronization(kind: MpvSynchronizationKind): Boolean =
        playbackSynchronizationController.canEdit(
            kind = kind,
            hasPrimarySubtitle = _uiState.value.subtitleTracks.any(Track::selected),
        )

    private fun hasInitializedSynchronization(): Boolean =
        player is MpvSynchronization &&
            player.currentMediaItem
                ?.mediaId
                ?.let(
                    playbackSynchronizationController::isInitializedFor,
                ) == true

    private fun updateSynchronizationUiState() {
        if (player !is MpvSynchronization) return
        if (!hasInitializedSynchronization()) {
            _uiState.update { it.copy(synchronization = null) }
            return
        }
        _uiState.update {
            it.copy(
                synchronization =
                    PlaybackSynchronizationUiState(
                        audioBaselineMs =
                            playbackSynchronizationController.baseline(
                                MpvSynchronizationKind.AUDIO,
                            ),
                        audioEffectiveMs =
                            playbackSynchronizationController.effective(
                                MpvSynchronizationKind.AUDIO,
                            ),
                        subtitleBaselineMs =
                            playbackSynchronizationController.baseline(
                                MpvSynchronizationKind.SUBTITLE,
                            ),
                        subtitleEffectiveMs =
                            playbackSynchronizationController.effective(
                                MpvSynchronizationKind.SUBTITLE,
                            ),
                        canEditSubtitle = canEditSynchronization(MpvSynchronizationKind.SUBTITLE),
                    ),
            )
        }
    }

    fun selectSpeed(speed: Float) {
        player.setPlaybackSpeed(speed)
        playbackSpeed = speed
    }

    private suspend fun getSegments(itemId: UUID) {
        try {
            val segments = repository.getSegments(itemId)
            currentCoroutineContext().ensureActive()
            mediaSegmentPlayback.updateSegments(itemId = itemId, segments = segments)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mediaSegmentPlayback.updateSegments(itemId = itemId, segments = emptyList())
            Timber.e(e)
        }
    }

    fun beginPlaybackPass() {
        reportOwner.finish(playbackSnapshot())
        playbackSnapshot()?.copy(positionMs = 0)?.let(reportOwner::begin)
        mediaSegmentPlayback.beginPlaybackPass()
        _uiState.update { it.copy(currentSegment = null) }
    }

    fun isRestartCurrentItemAvailable(currentPositionMs: Long): Boolean =
        playbackRestartController.isAvailable(
            currentPositionMs = currentPositionMs,
            seekBackIncrementMs = player.seekBackIncrement,
        )

    fun restartCurrentItem() {
        playbackRestartController.restart(
            object : PlaybackRestartTarget {
                override fun beginPlaybackPass() = this@PlayerViewModel.beginPlaybackPass()

                override fun seekTo(positionMs: Long) = player.seekTo(positionMs)

                override fun play() = player.play()
            },
        )
    }

    val mpvDecoderState
        get() = (player as? MPVPlayer)?.decoderState

    fun setHardwareDecodingEnabled(enabled: Boolean) {
        (player as? MPVPlayer)?.setHardwareDecodingEnabled(enabled)
    }

    private fun beginPlaybackPass(itemId: UUID) {
        playbackSnapshot()
            ?.copy(
                trackReport = playlistManager.getPlaybackTrackReport(itemId),
                isPaused = tvBackgrounded || !playWhenReady,
            )
            ?.let(reportOwner::begin)
        mediaSegmentPlayback.beginPlaybackPass(itemId = itemId)
        _uiState.update { it.copy(currentSegment = null) }
    }

    private fun currentPlaybackTrackReport(itemId: UUID) =
        if (player.currentMediaItem?.mediaId == itemId.toString()) {
            playlistManager.getPlaybackTrackReport(
                itemId = itemId,
                audioTracks = currentTrackOptions(C.TRACK_TYPE_AUDIO),
                subtitleTracks = currentTrackOptions(C.TRACK_TYPE_TEXT),
            )
        } else {
            playlistManager.getPlaybackTrackReport(itemId)
        }

    private fun mediaSegmentPlaybackPreferences(): MediaSegmentPlaybackPreferences =
        MediaSegmentPlaybackPreferences(
            autoSkipEnabled = segmentsAutoSkip && segmentsAutoSkipMode != null,
            autoSkipTypes = segmentsAutoSkipTypes,
            autoSkipMode = segmentsAutoSkipMode ?: MediaSegmentAutoSkipMode.ALWAYS,
            manualSkipEnabled = segmentsSkipButton,
            manualSkipTypes = segmentsSkipButtonTypes,
        )

    private suspend fun getTrickplay(item: PlayerItem) {
        val trickplayInfo = item.trickplayInfo ?: return
        Timber.d("Trickplay Resolution: ${trickplayInfo.width}")

        val trickplay =
            withContext(Dispatchers.Default) {
                val tileCount =
                    ceil(
                            trickplayInfo.thumbnailCount
                                .toDouble()
                                .div(trickplayInfo.tileWidth * trickplayInfo.tileHeight),
                        )
                        .toInt()
                val bitmaps = mutableListOf<Bitmap>()

                for (i in 0 until tileCount) {
                    repository.getTrickplayData(item.itemId, trickplayInfo.width, i)?.let {
                        byteArray ->
                        val fullBitmap = BitmapFactory.decodeByteArray(byteArray, 0, byteArray.size)
                        for (offsetY in
                            0..<trickplayInfo.height * trickplayInfo.tileHeight step
                                trickplayInfo.height) {
                            for (offsetX in
                                0..<trickplayInfo.width * trickplayInfo.tileWidth step
                                    trickplayInfo.width) {
                                val bitmap =
                                    Bitmap.createBitmap(
                                        fullBitmap,
                                        offsetX,
                                        offsetY,
                                        trickplayInfo.width,
                                        trickplayInfo.height,
                                    )
                                bitmaps.add(bitmap)
                            }
                        }
                    }
                }
                Trickplay(trickplayInfo.interval, bitmaps)
            }
        _uiState.update { it.copy(currentTrickplay = trickplay) }
    }

    fun skipSegment(segment: FindroidSegment) {
        if (shouldSkipToNextEpisode(segment)) {
            player.seekToNextMediaItem()
        } else {
            player.seekTo(segment.endTicks)
        }
        _uiState.update { it.copy(currentSegment = null) }
    }

    // Check if the outro segment's end time is within n milliseconds of the player's total duration
    private fun shouldSkipToNextEpisode(segment: FindroidSegment): Boolean {
        return if (segment.type == FindroidSegmentType.OUTRO && player.hasNextMediaItem()) {
            val segmentEndTimeMillis = segment.endTicks
            val playerDurationMillis = player.duration
            val thresholdMillis =
                playerDurationMillis -
                    appPreferences.getValue(appPreferences.playerMediaSegmentsNextEpisodeThreshold)

            segmentEndTimeMillis > thresholdMillis
        } else {
            false
        }
    }

    private fun getSkipButtonTextStringId(segment: FindroidSegment): Int {
        return when (shouldSkipToNextEpisode(segment)) {
            true -> R.string.player_controls_next_episode
            false ->
                when (segment.type) {
                    FindroidSegmentType.INTRO -> R.string.player_controls_skip_intro
                    FindroidSegmentType.OUTRO -> R.string.player_controls_skip_outro
                    FindroidSegmentType.RECAP -> R.string.player_controls_skip_recap
                    FindroidSegmentType.COMMERCIAL -> R.string.player_controls_skip_commercial
                    FindroidSegmentType.PREVIEW -> R.string.player_controls_skip_preview
                    else -> R.string.player_controls_skip_unknown
                }
        }
    }

    fun chapterNavigationState(
        currentPositionMs: Long = player.currentPosition,
    ): ChapterNavigationState =
        chapterNavigationController.state(
            chapters = uiState.value.currentChapters,
            currentPositionMs = currentPositionMs,
            durationMs = player.duration.takeIf { it > 0L },
        )

    private fun seekToChapter(direction: ChapterNavigationDirection): PlayerChapter? =
        chapterNavigationController.seek(
            direction = direction,
            navigation = chapterNavigationState(),
            target = ChapterSeekTarget { positionMs -> player.seekTo(positionMs) },
        )

    /**
     * Seek to the next chapter
     *
     * @return the [PlayerChapter] which has been sought to
     */
    fun seekToNextChapter(): PlayerChapter? {
        return seekToChapter(ChapterNavigationDirection.Next)
    }

    /**
     * Seek to the previous chapter Will seek to start of current chapter if player position is more
     * than 5 seconds past start of chapter
     *
     * @return the [PlayerChapter] which has been sought to
     */
    fun seekToPreviousChapter(): PlayerChapter? {
        return seekToChapter(ChapterNavigationDirection.Previous)
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        super.onIsPlayingChanged(isPlaying)
        eventsChannel.trySend(PlayerEvents.IsPlayingChanged(isPlaying))
    }
}

sealed interface PlayerEvents {
    data object NavigateBack : PlayerEvents

    data class IsPlayingChanged(val isPlaying: Boolean) : PlayerEvents
}

private fun Set<String>.toFindroidSegmentTypes(): Set<FindroidSegmentType> =
    mapNotNullTo(mutableSetOf()) { value ->
        FindroidSegmentType.entries.firstOrNull { type -> type.name == value }
    }

private fun String.toUuidOrNull(): UUID? = runCatching(UUID::fromString).getOrNull()
