package dev.jdtech.jellyfin.repository

import dev.jdtech.jellyfin.models.FindroidEpisodeDto
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineEpisodePageTest {
    private val series = UUID.randomUUID()
    private val season = UUID.randomUUID()
    private val episodes =
        (1..3).map {
            FindroidEpisodeDto(
                UUID.randomUUID(),
                "server",
                season,
                series,
                "Episode $it",
                "Show",
                "",
                it,
                null,
                1,
                0L,
                null,
                null,
                null,
            )
        }

    @Test
    fun appliesInclusiveStartAndLimitWithinTheRequestedSeries() {
        assertEquals(episodes, episodes.offlineEpisodePage(series, null, null))
        assertEquals(listOf(episodes[1]), episodes.offlineEpisodePage(series, episodes[1].id, 1))
        assertTrue(episodes.offlineEpisodePage(series, UUID.randomUUID(), null).isEmpty())
        assertTrue(episodes.offlineEpisodePage(UUID.randomUUID(), null, 1).isEmpty())
        assertTrue(episodes.offlineEpisodePage(series, null, 0).isEmpty())
    }
}
