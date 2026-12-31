package dev.jdtech.jellyfin.utils

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dagger.hilt.android.AndroidEntryPoint
import dev.jdtech.jellyfin.database.ServerDatabaseDao
import dev.jdtech.jellyfin.models.toFindroidSource
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job

@AndroidEntryPoint
class DownloadReceiver : BroadcastReceiver() {

    @Inject lateinit var database: ServerDatabaseDao

    @Inject lateinit var downloader: Downloader

    private val ioScope: CoroutineScope = CoroutineScope(Dispatchers.IO + Job())

    override fun onReceive(context: Context, intent: Intent) =
        launchAsync(ioScope) {
            if (intent.action != DownloadManager.ACTION_DOWNLOAD_COMPLETE) return@launchAsync
            val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1)
            if (id == -1L) return@launchAsync
            val source = database.getSourceByDownloadId(id)
            val mediaStream = if (source == null) database.getMediaStreamByDownloadId(id) else null
            val pending = source?.path ?: mediaStream?.path ?: return@launchAsync
            if (!pending.endsWith(".download")) return@launchAsync

            // Completion broadcasts also arrive for failed transfers. Never promote partial files.
            val status = downloader.getProgress(id).first
            if (
                status != DownloadManager.STATUS_SUCCESSFUL &&
                    status != DownloadManager.STATUS_FAILED
            )
                return@launchAsync
            val path = pending.removeSuffix(".download")
            val saved =
                status == DownloadManager.STATUS_SUCCESSFUL && File(pending).renameTo(File(path))
            if (source != null) {
                if (saved) database.setSourcePath(source.id, path)
                else downloader.deleteItem(source.itemId, source.toFindroidSource(database))
            } else if (mediaStream != null) {
                if (saved) database.setMediaStreamPath(mediaStream.id, path)
                else {
                    File(pending).delete()
                    database.deleteMediaStream(mediaStream.id)
                }
            }
        }
}
