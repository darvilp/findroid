package dev.jdtech.jellyfin.player.local.domain

import dev.jdtech.jellyfin.models.PlaybackTrackReport
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackReportOwnerTest {
    private val first = UUID(0, 1)
    private val second = UUID(0, 2)

    private fun snapshot(item: UUID = first, position: Long = 250) =
        PlaybackSnapshot(item, position, 1_000, false, PlaybackTrackReport("source-$item", 2, 4))

    @Test
    fun slowCheckpointThenPauseAndSkipRetainTheOutgoingPositionBeforeTheNextStart() = runTest {
        val gate = CompletableDeferred<Unit>()
        val sent = mutableListOf<PlaybackReport>()
        val owner =
            PlaybackReportOwner(
                StandardTestDispatcher(testScheduler),
                { report ->
                    if (report is PlaybackReport.Progress) gate.await()
                    sent += report
                },
            )
        owner.begin(snapshot())
        owner.progress(snapshot(position = 400))
        runCurrent()
        val paused = snapshot(position = 575).copy(isPaused = true)
        owner.progress(paused)
        owner.begin(snapshot(second))
        runCurrent()
        assertEquals(1, sent.size)
        gate.complete(Unit)
        owner.close()
        runCurrent()
        assertEquals(5, sent.size)
        assertEquals(PlaybackReport.Progress(snapshot(position = 400)), sent[1])
        assertEquals(PlaybackReport.Progress(paused), sent[2])
        val stop = sent[3] as PlaybackReport.Stop
        assertEquals(first, stop.report.itemId)
        assertEquals(5750000L, stop.report.positionTicks)
        assertEquals(PlaybackReport.Start(snapshot(second)), sent[4])
    }

    @Test
    fun `completion waits for accepted progress and rejects progress after terminal close`() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            val sent = mutableListOf<PlaybackReport>()
            val owner =
                PlaybackReportOwner(
                    StandardTestDispatcher(testScheduler),
                    { report ->
                        if (report is PlaybackReport.Progress) gate.await()
                        sent += report
                    },
                )
            owner.begin(snapshot())
            owner.progress(snapshot())
            runCurrent()
            assertTrue(owner.complete(snapshot(position = 990)))
            assertFalse(owner.complete(snapshot()))
            owner.progress(snapshot(position = 500))
            owner.finish(snapshot(position = 0))
            val drained = owner.close()
            runCurrent()
            assertEquals(1, sent.size)
            gate.complete(Unit)
            runCurrent()
            assertEquals(3, sent.size)
            assertEquals(250L, (sent[1] as PlaybackReport.Progress).snapshot.positionMs)
            val stop = sent[2] as PlaybackReport.Stop
            assertEquals(10_000_000L, stop.report.positionTicks)
            assertEquals(100, stop.report.playedPercentage)
            assertTrue(drained.isCompleted)
        }

    @Test
    fun `restart and episode transition retain outgoing item and tracks in queue order`() =
        runTest {
            val sent = mutableListOf<PlaybackReport>()
            val owner = PlaybackReportOwner(StandardTestDispatcher(testScheduler), { sent += it })
            owner.begin(snapshot())
            owner.progress(snapshot(position = 400))
            owner.finish(snapshot(position = 450))
            owner.begin(snapshot(position = 0))
            owner.progress(snapshot(position = 100))
            owner.begin(snapshot(second))
            owner.finish(snapshot(second, 800))
            owner.close()
            runCurrent()
            assertEquals(
                listOf("Start", "Progress", "Stop", "Start", "Progress", "Stop", "Start", "Stop"),
                sent.map { it.javaClass.simpleName },
            )
            assertEquals(first, (sent[2] as PlaybackReport.Stop).report.itemId)
            assertEquals(4_500_000L, (sent[2] as PlaybackReport.Stop).report.positionTicks)
            assertEquals(
                "source-$first",
                (sent[5] as PlaybackReport.Stop).trackReport?.mediaSourceId,
            )
            assertEquals(second, (sent[7] as PlaybackReport.Stop).report.itemId)
        }

    @Test
    fun `duplicate begin is ignored and failed report does not strand queue`() = runTest {
        val sent = mutableListOf<PlaybackReport>()
        val failures = mutableListOf<Exception>()
        val owner =
            PlaybackReportOwner(
                StandardTestDispatcher(testScheduler),
                {
                    if (it is PlaybackReport.Start) error("synthetic upload failure")
                    sent += it
                },
                { failures += it },
            )
        owner.begin(snapshot())
        owner.begin(snapshot())
        owner.progress(snapshot())
        owner.finish(snapshot())
        val drained = owner.close()
        runCurrent()
        assertEquals(1, failures.size)
        assertEquals(2, sent.size)
        assertTrue(drained.isCompleted)
    }

    @Test
    fun `operation cancellation does not discard the following terminal write`() = runTest {
        val sent = mutableListOf<PlaybackReport>()
        val owner =
            PlaybackReportOwner(
                StandardTestDispatcher(testScheduler),
                {
                    if (it is PlaybackReport.Progress)
                        throw CancellationException("operation cancelled")
                    sent += it
                },
            )
        owner.begin(snapshot())
        owner.progress(snapshot())
        owner.complete(snapshot())
        val drained = owner.close()
        runCurrent()
        assertEquals(listOf("Start", "Stop"), sent.map { it.javaClass.simpleName })
        assertTrue(drained.isCompleted)
    }

    @Test
    fun `unknown duration stop drains after accepted progress without a played classification`() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            val sent = mutableListOf<PlaybackReport>()
            val owner =
                PlaybackReportOwner(
                    StandardTestDispatcher(testScheduler),
                    {
                        if (it is PlaybackReport.Progress) gate.await()
                        sent += it
                    },
                )
            owner.begin(snapshot().copy(durationMs = -1))
            owner.progress(snapshot(position = 400).copy(durationMs = -1))
            owner.finish(snapshot(position = 450).copy(durationMs = -1))
            val drained = owner.close()
            runCurrent()
            assertEquals(1, sent.size)
            gate.complete(Unit)
            runCurrent()
            assertEquals(listOf("Start", "Progress", "Stop"), sent.map { it.javaClass.simpleName })
            assertEquals(4_500_000L, (sent.last() as PlaybackReport.Stop).report.positionTicks)
            assertNull((sent.last() as PlaybackReport.Stop).report.playedPercentage)
            assertTrue(drained.isCompleted)
        }

    @Test
    fun `completion cannot reopen a closed pass or finish a different item`() = runTest {
        val sent = mutableListOf<PlaybackReport>()
        val owner = PlaybackReportOwner(StandardTestDispatcher(testScheduler), { sent += it })
        owner.begin(snapshot())
        owner.finish(snapshot())
        assertFalse(owner.complete(snapshot()))
        owner.begin(snapshot(second))
        assertFalse(owner.complete(snapshot()))
        owner.progress(snapshot(second))
        assertTrue(owner.complete(snapshot(second)))
        owner.close()
        runCurrent()
        assertEquals(
            listOf("Start", "Stop", "Start", "Progress", "Stop"),
            sent.map { it.javaClass.simpleName },
        )
    }

    @Test
    fun slowServerReceivesOnlyTheNewestPendingProgressBeforeStop() = runTest {
        val gate = CompletableDeferred<Unit>()
        val sent = mutableListOf<PlaybackReport>()
        val owner =
            PlaybackReportOwner(
                StandardTestDispatcher(testScheduler),
                {
                    if (it is PlaybackReport.Start) gate.await()
                    sent += it
                },
            )
        owner.begin(snapshot())
        runCurrent()
        repeat(100) { owner.progress(snapshot(position = it.toLong())) }
        owner.finish(snapshot(position = 100))
        owner.close()
        gate.complete(Unit)
        runCurrent()
        assertEquals(3, sent.size)
        assertEquals(99L, (sent[1] as PlaybackReport.Progress).snapshot.positionMs)
        assertTrue(sent.last() is PlaybackReport.Stop)
    }

    @Test
    fun sameTitleReopenedDuringSlowProgressReport() = runTest {
        val gate = CompletableDeferred<Unit>()
        val events = mutableListOf<String>()
        val dispatcher = StandardTestDispatcher(testScheduler)
        fun owner(label: String) =
            PlaybackReportOwner(
                dispatcher,
                { report ->
                    if (report is PlaybackReport.Progress) gate.await()
                    events.add("$label.${report.javaClass.simpleName}")
                },
            )
        val snapshot = PlaybackSnapshot(UUID(0, 1), 200L, 1000L, false, null)
        val first = owner("first")
        first.begin(snapshot)
        first.progress(snapshot)
        runCurrent()
        first.finish(snapshot)
        first.close()
        val second = owner("second")
        second.begin(snapshot)
        runCurrent()
        gate.complete(Unit)
        runCurrent()
        second.finish(snapshot)
        second.close()
        runCurrent()
        assertEquals(
            listOf("first.Start", "first.Progress", "first.Stop", "second.Start", "second.Stop"),
            events,
        )
    }
}
