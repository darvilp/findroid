package dev.jdtech.jellyfin.player.local.domain

import dev.jdtech.jellyfin.models.PlaybackTrackReport
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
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
    private val send: suspend (PlaybackReport) -> Unit,
    private val onFailure: (Exception) -> Unit = {},
) {
    // Admission is confined to the player's main thread. Keep a single write order across
    // ViewModels so an old Stop cannot race a rapid reopen or a new profile's Start.
    private companion object {
        var lastWrite: Job? = null
    }

    private val scope = CoroutineScope(dispatcher)
    private var pendingProgress: AtomicReference<PlaybackReport?>? = null
    private var lastAccepted: Job? = null

    private fun enqueue(report: PlaybackReport) {
        // A slow server needs the latest checkpoint, not a backlog of stale positions.
        if (report is PlaybackReport.Progress) {
            val pending = pendingProgress
            if (pending != null && pending.getAndUpdate { it?.let { report } } != null) return
        }
        val slot = AtomicReference<PlaybackReport?>(report)
        pendingProgress = slot.takeIf { report is PlaybackReport.Progress }
        val previous = lastWrite
        val write = scope.launch {
            previous?.join()
            try {
                send(checkNotNull(slot.getAndSet(null)))
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                onFailure(e)
            }
        }
        lastWrite = write
        lastAccepted = write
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
        enqueue(PlaybackReport.Start(snapshot))
    }

    fun snapshot(snapshot: PlaybackSnapshot) {
        if (passOpen && latest?.itemId == snapshot.itemId) latest = snapshot
    }

    fun progress(snapshot: PlaybackSnapshot) {
        if (closed || !passOpen || latest?.itemId != snapshot.itemId) return
        snapshot(snapshot)
        if (snapshot.positionMs >= 0) enqueue(PlaybackReport.Progress(snapshot))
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
        terminal.stopReport?.let { enqueue(PlaybackReport.Stop(it, outgoing?.trackReport)) }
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
            ?.let { enqueue(PlaybackReport.Stop(it, outgoing?.trackReport)) }
    }

    /** Stop accepting work, then let accepted writes drain without the ViewModel's Job. */
    fun close(): Job {
        closed = true
        return lastAccepted ?: Job().apply { complete() }
    }
}
