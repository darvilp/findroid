package dev.jdtech.jellyfin.player.local.domain

import dev.jdtech.jellyfin.models.FindroidEpisode
import dev.jdtech.jellyfin.models.FindroidImages
import dev.jdtech.jellyfin.models.FindroidSource
import dev.jdtech.jellyfin.models.FindroidSourceType
import dev.jdtech.jellyfin.repository.JellyfinRepository
import java.lang.reflect.Proxy
import java.util.UUID
import kotlinx.coroutines.test.runTest
import org.jellyfin.sdk.model.api.BaseItemKind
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

    private fun episodeRepository(
        selected: FindroidEpisode,
        season: List<FindroidEpisode>,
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
                            emptyList(),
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
