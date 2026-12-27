package dev.jdtech.jellyfin.player.local.domain

import androidx.media3.common.C
import dev.jdtech.jellyfin.models.FindroidEpisode
import dev.jdtech.jellyfin.models.FindroidImages
import dev.jdtech.jellyfin.models.FindroidMediaStream
import dev.jdtech.jellyfin.models.FindroidSource
import dev.jdtech.jellyfin.models.FindroidSourceType
import dev.jdtech.jellyfin.models.InitialTrackSelection
import dev.jdtech.jellyfin.player.core.domain.models.Track
import dev.jdtech.jellyfin.repository.JellyfinRepository
import java.lang.reflect.Proxy
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaStreamType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaylistEpisodePolicyTest {
    @Test
    fun `an episode omitted from the season is playable without unrelated neighbors`() = runTest {
        val selected = episode(UUID.randomUUID())
        val other = episode(UUID.randomUUID())
        val playlist = PlaylistManager(episodeRepository(selected, listOf(other)))

        assertEquals(
            selected.id,
            playlist.getInitialItem(selected.id, BaseItemKind.EPISODE)?.itemId,
        )
        assertEquals(
            PlaybackDetailsTarget.Season(selected.seasonId),
            playlist.getDetailsTarget(selected.id),
        )
        assertNull(playlist.getPreviousPlayerItem())
        assertNull(playlist.getNextPlayerItem())
    }

    @Test
    fun `a delayed neighbor cannot be inserted relative to a different episode`() = runTest {
        val first = episode(UUID.randomUUID())
        val second = episode(UUID.randomUUID())
        val third = episode(UUID.randomUUID())
        lateinit var playlist: PlaylistManager
        var navigateAway = true
        playlist =
            PlaylistManager(
                episodeRepository(second, listOf(first, second, third)) { id ->
                    if (id == third.id && navigateAway) {
                        playlist.setCurrentMediaItemIndex(first.id)
                        navigateAway = false
                    }
                },
            )
        playlist.getInitialItem(second.id, BaseItemKind.EPISODE)
        assertEquals(first.id, playlist.getPreviousPlayerItem()?.itemId)
        assertNull(playlist.getNextPlayerItem())

        playlist.setCurrentMediaItemIndex(second.id)
        assertEquals(third.id, playlist.getNextPlayerItem()?.itemId)
    }

    @Test
    fun delayedNextLookupIsDiscardedEvenAfterReturningToTheSameEpisode() = runTest {
        val first = episode(UUID.randomUUID())
        val second = episode(UUID.randomUUID())
        val third = episode(UUID.randomUUID())
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val base = episodeRepository(second, listOf(first, second, third))
        val repository =
            object : JellyfinRepository by base {
                override suspend fun getMediaSources(
                    itemId: UUID,
                    includePath: Boolean,
                    initialTrackSelection: InitialTrackSelection?,
                    isChannelItem: Boolean,
                ): List<FindroidSource> {
                    if (itemId == third.id && started.complete(Unit)) finish.await()
                    return base.getMediaSources(
                        itemId,
                        includePath,
                        initialTrackSelection,
                        isChannelItem,
                    )
                }
            }
        val playlist = PlaylistManager(repository)
        playlist.getInitialItem(second.id, BaseItemKind.EPISODE)
        assertEquals(first.id, playlist.getPreviousPlayerItem()?.itemId)
        val stale = async { playlist.getNextPlayerItem() }
        started.await()
        playlist.setCurrentMediaItemIndex(first.id)
        assertNull(playlist.getNextPlayerItem())
        playlist.setCurrentMediaItemIndex(second.id)
        finish.complete(Unit)
        assertNull(stale.await())
        assertNull(playlist.getPlaybackTrackReport(third.id))
        assertEquals(third.id, playlist.getNextPlayerItem()?.itemId)
        assertNull(playlist.getNextPlayerItem())
    }

    @Test
    fun explicitRuntimeChoicesCarryToTheQueueAndANewSession() = runTest {
        val first = episode(UUID.randomUUID())
        val next = episode(UUID.randomUUID())
        val repository =
            episodeRepository(
                first,
                listOf(first, next),
                streams = { id ->
                    listOf(
                        FindroidMediaStream(
                            "Japanese",
                            "Japanese",
                            "jpn",
                            MediaStreamType.AUDIO,
                            "aac",
                            false,
                            null,
                            "stereo",
                            null,
                            null,
                            null,
                            null,
                            index = if (id == next.id) 6 else 2,
                        ),
                    )
                },
            )
        val prefs = testTrackPreferences()
        val profile = UUID.randomUUID()
        val preferenceFor = { id: UUID -> SeriesTrackPreference(prefs, "server", profile, id) }
        val playlist = PlaylistManager(repository)
        val initial =
            playlist.getInitialItem(
                first.id,
                BaseItemKind.EPISODE,
                seriesPreferenceFor = preferenceFor,
            )
        assertNull(initial?.initialAudioStreamIndex)
        val audio =
            Track(C.TRACK_TYPE_AUDIO, 1, 0, "Japanese", "ja", "aac", true, true, rawLanguage = "ja")
        playlist.rememberRuntimeTrackSelection(
            first.id,
            C.TRACK_TYPE_AUDIO,
            audio,
            listOf(audio),
            userSelected = false,
        )
        assertNull(preferenceFor(first.seriesId).read().audio)
        playlist.rememberRuntimeTrackSelection(
            first.id,
            C.TRACK_TYPE_AUDIO,
            audio,
            listOf(audio),
            userSelected = true,
        )
        playlist.rememberRuntimeTrackSelection(
            first.id,
            C.TRACK_TYPE_TEXT,
            null,
            emptyList(),
            userSelected = true,
        )
        val adjacent = playlist.getNextPlayerItem()
        assertEquals(6, adjacent?.initialAudioStreamIndex)
        assertEquals(InitialTrackSelection.SUBTITLE_OFF, adjacent?.initialSubtitleStreamIndex)
        val openingReport = playlist.getPlaybackTrackReport(next.id)
        assertEquals(6, openingReport?.audioStreamIndex)
        assertEquals(InitialTrackSelection.SUBTITLE_OFF, openingReport?.subtitleStreamIndex)
        val reopened =
            PlaylistManager(repository)
                .getInitialItem(
                    first.id,
                    BaseItemKind.EPISODE,
                    seriesPreferenceFor = preferenceFor,
                )
        assertEquals(2, reopened?.initialAudioStreamIndex)
        assertEquals(InitialTrackSelection.SUBTITLE_OFF, reopened?.initialSubtitleStreamIndex)
        val disabled = PlaylistManager(repository).getInitialItem(first.id, BaseItemKind.EPISODE)
        assertNull(disabled?.initialAudioStreamIndex)
        assertNull(disabled?.initialSubtitleStreamIndex)
    }

    private fun episodeRepository(
        selected: FindroidEpisode,
        season: List<FindroidEpisode>,
        streams: (UUID) -> List<FindroidMediaStream> = { emptyList() },
        onSources: (UUID) -> Unit = {},
    ) =
        Proxy.newProxyInstance(
            JellyfinRepository::class.java.classLoader,
            arrayOf(JellyfinRepository::class.java),
        ) { _, method, args ->
            when (method.name) {
                "getEpisode" -> selected
                "getEpisodes" -> season
                "getMediaSources" -> {
                    onSources(args[0] as UUID)
                    listOf(
                        FindroidSource(
                            args[0].toString(),
                            "source",
                            FindroidSourceType.REMOTE,
                            "file",
                            1L,
                            streams(args[0] as UUID),
                        ),
                    )
                }
                else -> error("Unexpected repository call: ${method.name}")
            }
        } as JellyfinRepository

    @Test
    fun `season queue preserves order while excluding unavailable episodes`() {
        val first =
            episode(
                id = UUID.fromString("00000000-0000-0000-0000-000000000001"),
            )
        val missing =
            episode(
                id = UUID.fromString("00000000-0000-0000-0000-000000000002"),
                missing = true,
            )
        val denied =
            episode(
                id = UUID.fromString("00000000-0000-0000-0000-000000000003"),
                canPlay = false,
            )
        val last =
            episode(
                id = UUID.fromString("00000000-0000-0000-0000-000000000004"),
            )

        val available = availablePlaylistEpisodes(listOf(first, missing, denied, last))

        assertEquals(listOf(first.id, last.id), available.map { episode -> episode.id })
    }

    private fun episode(
        id: UUID,
        missing: Boolean = false,
        canPlay: Boolean = true,
    ): FindroidEpisode =
        FindroidEpisode(
            id = id,
            name = "Episode",
            originalTitle = null,
            overview = "",
            indexNumber = 1,
            indexNumberEnd = null,
            parentIndexNumber = 1,
            sources = emptyList(),
            played = false,
            favorite = false,
            canPlay = canPlay,
            canDownload = false,
            runtimeTicks = 0L,
            playbackPositionTicks = 0L,
            premiereDate = null,
            seriesId = UUID.fromString("10000000-0000-0000-0000-000000000000"),
            seriesName = "Series",
            seasonId = UUID.fromString("20000000-0000-0000-0000-000000000000"),
            seasonName = "Season 1",
            communityRating = null,
            people = emptyList(),
            missing = missing,
            images = FindroidImages(),
            chapters = emptyList(),
            trickplayInfo = null,
        )
}
