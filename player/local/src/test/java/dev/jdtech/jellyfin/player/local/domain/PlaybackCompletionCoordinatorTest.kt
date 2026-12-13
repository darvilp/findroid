package dev.jdtech.jellyfin.player.local.domain

import dev.jdtech.jellyfin.models.PlaybackTrackReport
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PlaybackCompletionCoordinatorTest {
    @Test
    fun `stop reports snapshot the media source before the player is released`() {
        val itemId = UUID.randomUUID()
        val selection = PlaybackTrackReport("selected-source", 2, 4)
        var reads = 0
        val coordinator = PlaybackCompletionCoordinator {
            assertEquals(itemId, it)
            reads++
            selection
        }
        val manual = coordinator.releaseStopReport(itemId, 300L, 1_000L)
        assertEquals(selection, manual?.trackReport)
        assertEquals(1, reads)

        coordinator.beginPlaybackPass()
        val ended = coordinator.claimTerminalCompletion(itemId, 1_000L, 1_000L)!!
        assertEquals(selection, ended.stopReport?.trackReport)
        assertEquals(ended.stopReport, coordinator.releaseStopReport(null, -1L, -1L))
        assertEquals(2, reads)
    }

    @Test
    fun `a late confirmation from an earlier play does not discard a new stop`() {
        val itemId = UUID.randomUUID()
        val coordinator = PlaybackCompletionCoordinator()
        val first = coordinator.claimTerminalCompletion(itemId, 1000L, 1000L)!!
        coordinator.beginPlaybackPass()
        val second = coordinator.claimTerminalCompletion(itemId, 1000L, 1000L)!!

        coordinator.confirmReported(first.stopReport!!)

        assertEquals(second.stopReport, coordinator.releaseStopReport(itemId, 1000L, 1000L))
    }

    @Test
    fun `natural completion with unavailable timing still closes the admitted item`() {
        val coordinator = PlaybackCompletionCoordinator()
        val report = coordinator.claimTerminalCompletion(UUID(0, 1), -1, -1)?.stopReport
        assertNotNull(report)
        assertNull(report?.positionTicks)
        assertNull(report?.playedPercentage)
    }

    @Test
    fun `release closes an admitted item with unknown duration without inventing completion`() {
        val coordinator = PlaybackCompletionCoordinator()
        val report = coordinator.releaseStopReport(UUID(0, 1), 500L, -1L)
        assertNotNull(report)
        assertEquals(5_000_000L, report?.positionTicks)
        assertNull(report?.playedPercentage)
    }

    @Test
    fun `release with unavailable position omits progress and completion`() {
        val coordinator = PlaybackCompletionCoordinator()
        val report = coordinator.releaseStopReport(UUID(0, 1), -1L, -1L)
        assertNotNull(report)
        assertNull(report?.positionTicks)
        assertNull(report?.playedPercentage)
    }

    @Test
    fun `natural completion reports the full duration exactly once`() {
        val itemId = UUID.fromString("9094ff80-cd70-475a-94f8-4528e53114a1")
        val coordinator = PlaybackCompletionCoordinator()

        assertEquals(
            TerminalPlaybackCompletion(
                stopReport =
                    PlaybackStopReport(
                        itemId = itemId,
                        positionTicks = 18_000_000L,
                        playedPercentage = 100,
                    ),
            ),
            coordinator.claimTerminalCompletion(
                itemId = itemId,
                positionMs = 1_750L,
                durationMs = 1_800L,
            ),
        )
        assertNull(
            coordinator.claimTerminalCompletion(
                itemId = itemId,
                positionMs = 1_800L,
                durationMs = 1_800L,
            ),
        )
    }

    @Test
    fun `completion without reportable timing still claims navigation once`() {
        val coordinator = PlaybackCompletionCoordinator()

        assertEquals(
            TerminalPlaybackCompletion(stopReport = null),
            coordinator.claimTerminalCompletion(
                itemId = null,
                positionMs = -1L,
                durationMs = -1L,
            ),
        )
        assertNull(
            coordinator.claimTerminalCompletion(
                itemId = null,
                positionMs = -1L,
                durationMs = -1L,
            ),
        )
    }

    @Test
    fun `new playback pass permits a later natural completion`() {
        val firstItemId = UUID.fromString("9094ff80-cd70-475a-94f8-4528e53114a1")
        val secondItemId = UUID.fromString("5a469cc1-c8c3-46fb-91aa-d157fab68dd9")
        val coordinator = PlaybackCompletionCoordinator()

        coordinator.claimTerminalCompletion(firstItemId, 900L, 1_000L)
        coordinator.beginPlaybackPass()

        assertEquals(
            secondItemId,
            coordinator.claimTerminalCompletion(secondItemId, 1_900L, 2_000L)?.stopReport?.itemId,
        )
    }

    @Test
    fun `unconfirmed terminal report is retried during release`() {
        val itemId = UUID.fromString("9094ff80-cd70-475a-94f8-4528e53114a1")
        val coordinator = PlaybackCompletionCoordinator()
        val completion =
            coordinator.claimTerminalCompletion(
                itemId = itemId,
                positionMs = 1_750L,
                durationMs = 1_800L,
            )!!

        assertEquals(
            completion.stopReport,
            coordinator.releaseStopReport(itemId, positionMs = -1L, durationMs = -1L),
        )
    }

    @Test
    fun `confirmed terminal report is not duplicated during release`() {
        val itemId = UUID.fromString("9094ff80-cd70-475a-94f8-4528e53114a1")
        val coordinator = PlaybackCompletionCoordinator()
        val completion =
            coordinator.claimTerminalCompletion(
                itemId = itemId,
                positionMs = 1_750L,
                durationMs = 1_800L,
            )!!

        coordinator.confirmReported(completion.stopReport!!)

        assertNull(coordinator.releaseStopReport(itemId, positionMs = 1_800L, durationMs = 1_800L))
    }

    @Test
    fun `manual release reports actual partial progress`() {
        val itemId = UUID.fromString("9094ff80-cd70-475a-94f8-4528e53114a1")
        val coordinator = PlaybackCompletionCoordinator()

        assertEquals(
            PlaybackStopReport(
                itemId = itemId,
                positionTicks = 300_000_000L,
                playedPercentage = 25,
            ),
            coordinator.releaseStopReport(
                itemId = itemId,
                positionMs = 30_000L,
                durationMs = 120_000L,
            ),
        )
    }
}
