package dev.jdtech.jellyfin.presentation.film

import dev.jdtech.jellyfin.core.presentation.dummy.dummyEpisode
import dev.jdtech.jellyfin.core.presentation.dummy.dummyMovie
import dev.jdtech.jellyfin.core.presentation.dummy.dummySeason
import dev.jdtech.jellyfin.core.presentation.dummy.dummyShow
import dev.jdtech.jellyfin.film.presentation.home.HomeAction
import dev.jdtech.jellyfin.film.presentation.home.HomeRow
import dev.jdtech.jellyfin.models.FindroidItem
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Test

class HomeNavigationTest {
    private val movieId = UUID.fromString("00000000-0000-0000-0000-000000000001")
    private val showId = UUID.fromString("00000000-0000-0000-0000-000000000002")
    private val episodeId = UUID.fromString("00000000-0000-0000-0000-000000000003")
    private val seasonId = UUID.fromString("00000000-0000-0000-0000-000000000004")
    private val movie = dummyMovie.copy(id = movieId)
    private val show = dummyShow.copy(id = showId)
    private val episode = dummyEpisode.copy(id = episodeId, seasonId = seasonId)
    private val unsupported = object : FindroidItem by movie {}

    @Test
    fun `resume uses typed movie and episode playback without restarting`() {
        checkRow(
            HomeRow.Resume,
            listOf("play:Movie:$movieId:false", "play:Episode:$episodeId:false", null, null),
        )
    }

    @Test
    fun `next up plays only episodes`() {
        checkRow(HomeRow.NextUp, listOf(null, "play:Episode:$episodeId:false", null, null))
    }

    @Test
    fun `suggestions open details`() {
        checkRow(
            HomeRow.Suggestions,
            listOf("movie:$movieId", "season:$seasonId", "show:$showId", null),
        )
    }

    @Test
    fun `latest episodes open their containing season instead of playback`() {
        checkRow(HomeRow.Latest, listOf("movie:$movieId", "season:$seasonId", "show:$showId", null))
    }

    @Test
    fun `missing row does not guess a TV destination`() {
        checkRow(null, listOf(null, null, null, null))
    }

    @Test
    fun `long press details still dispatch without playback`() {
        assertEquals(listOf("movie:$movieId"), destinations(HomeAction.OnViewDetails(movie)))
        assertEquals(listOf("show:$showId"), destinations(HomeAction.OnViewDetails(show)))
        assertEquals(listOf("season:$seasonId"), destinations(HomeAction.OnViewDetails(episode)))
        assertEquals(emptyList<String>(), destinations(HomeAction.OnViewDetails(unsupported)))
    }

    @Test
    fun `played and retry actions do not navigate`() {
        assertEquals(emptyList<String>(), destinations(HomeAction.MarkAsPlayed(movieId)))
        assertEquals(emptyList<String>(), destinations(HomeAction.OnRetryClick))
    }

    @Test
    fun `season cards handle both OK and long press details`() {
        val season = dummySeason.copy(id = seasonId)
        for (row in listOf(HomeRow.Latest, HomeRow.Suggestions)) {
            assertEquals(
                listOf("season:$seasonId"),
                destinations(HomeAction.OnItemClick(season, row)),
            )
        }
        assertEquals(listOf("season:$seasonId"), destinations(HomeAction.OnViewDetails(season)))
    }

    private fun checkRow(row: HomeRow?, expected: List<String?>) {
        listOf(movie, episode, show, unsupported).zip(expected).forEach { (item, target) ->
            assertEquals(
                "$row ${item.id}",
                listOfNotNull(target),
                destinations(HomeAction.OnItemClick(item, row)),
            )
        }
    }

    private fun destinations(action: HomeAction): List<String> = buildList {
        dispatchHomeNavigation(
            action,
            navigateToMovie = { add("movie:$it") },
            navigateToShow = { add("show:$it") },
            navigateToSeason = { add("season:$it") },
            navigateToPlayer = { add("play:${it.itemKind}:${it.itemId}:${it.startFromBeginning}") },
        )
    }
}
