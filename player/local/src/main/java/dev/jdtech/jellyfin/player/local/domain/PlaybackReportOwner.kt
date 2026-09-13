package dev.jdtech.jellyfin.player.local.domain

import dev.jdtech.jellyfin.models.PlaybackTrackReport
import java.util.UUID
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

internal data class PlaybackSnapshot(
    val itemId: UUID,
    val positionMs: Long,
    val durationMs: Long,
    val isPaused: Boolean,
    val trackReport: PlaybackTrackReport?,
)

internal sealed interface PlaybackReport {
    data class Start(val snapshot: PlaybackSnapshot) : PlaybackReport

    data class Progress(val snapshot: PlaybackSnapshot) : PlaybackReport

    data class Stop(val report: PlaybackStopReport, val trackReport: PlaybackTrackReport?) :
        PlaybackReport
}

internal class PlaybackReportOwner(
    dispatcher: CoroutineDispatcher,
    send: suspend (PlaybackReport) -> Unit,
    onFailure: (Exception) -> Unit = {},
) {
    // Admission runs on the player's Main thread. Only this consumer performs repository writes.
    private val queue = Channel<PlaybackReport>(Channel.UNLIMITED)
    private val scope = CoroutineScope(dispatcher)
    private val worker = scope.launch {
        try {
            for (report in queue) {
                try {
                    send(report)
                } catch (e: Exception) {
                    currentCoroutineContext().ensureActive()
                    onFailure(e)
                }
            }
        } finally {
            scope.cancel()
        }
    }
    private val completion = PlaybackCompletionCoordinator()
    private var latest: PlaybackSnapshot? = null
    private var passOpen = false
    private var closed = false

    fun begin(snapshot: PlaybackSnapshot) {
        if (closed || (passOpen && latest?.itemId == snapshot.itemId)) return
        finish(latest)
        completion.beginPlaybackPass()
        latest = snapshot
        passOpen = true
        queue.trySend(PlaybackReport.Start(snapshot))
    }

    fun snapshot(snapshot: PlaybackSnapshot) {
        if (passOpen && latest?.itemId == snapshot.itemId) latest = snapshot
    }

    fun progress(snapshot: PlaybackSnapshot) {
        if (closed || !passOpen || latest?.itemId != snapshot.itemId) return
        snapshot(snapshot)
        if (snapshot.positionMs >= 0) queue.trySend(PlaybackReport.Progress(snapshot))
    }

    fun complete(snapshot: PlaybackSnapshot?): Boolean {
        if (closed || !passOpen || (snapshot != null && snapshot.itemId != latest?.itemId))
            return false
        val outgoing = snapshot ?: latest
        val terminal =
            completion.claimTerminalCompletion(
                outgoing?.itemId,
                outgoing?.positionMs ?: -1,
                outgoing?.durationMs ?: -1,
            ) ?: return false
        passOpen = false
        terminal.stopReport?.let { queue.trySend(PlaybackReport.Stop(it, outgoing?.trackReport)) }
        return true
    }

    fun finish(snapshot: PlaybackSnapshot?) {
        if (closed || !passOpen) return
        val outgoing = snapshot?.takeIf { it.itemId == latest?.itemId } ?: latest
        passOpen = false
        completion
            .releaseStopReport(
                outgoing?.itemId,
                outgoing?.positionMs ?: -1,
                outgoing?.durationMs ?: -1,
            )
            ?.let { queue.trySend(PlaybackReport.Stop(it, outgoing?.trackReport)) }
    }

    /** Stop accepting work, then let accepted writes drain without the ViewModel's Job. */
    fun close(): kotlinx.coroutines.Job {
        closed = true
        queue.close()
        return worker
    }
}
