package dev.jdtech.jellyfin.core.presentation.downloader

import android.app.DownloadManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.models.FindroidSourceType
import dev.jdtech.jellyfin.models.isDownloading
import dev.jdtech.jellyfin.utils.Downloader
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

@HiltViewModel
class DownloaderViewModel @Inject constructor(private val downloader: Downloader) : ViewModel() {
    private val _state = MutableStateFlow(DownloaderState())
    val state = _state.asStateFlow()

    private val eventsChannel = Channel<DownloaderEvent>(Channel.BUFFERED)
    val events = eventsChannel.receiveAsFlow()

    private var downloadId: Long? = null
    private var polling: Job? = null
    private var starting: Job? = null

    fun update(item: FindroidItem) {
        if (!item.isDownloading() || starting?.isActive == true) return
        val source =
            item.sources.firstOrNull {
                it.type == FindroidSourceType.LOCAL && it.path.endsWith(".download")
            } ?: return
        pollDownloadProgress(source.downloadId)
    }

    private fun download(item: FindroidItem, storageIndex: Int = 0) {
        if (_state.value.isDownloading) return
        starting = viewModelScope.launch {
            _state.value = DownloaderState(status = DownloadManager.STATUS_PENDING)
            val (id, error) =
                downloader.downloadItem(
                    item = item,
                    sourceId =
                        item.sources
                            .firstOrNull { it.type == FindroidSourceType.REMOTE }
                            ?.id
                            .orEmpty(),
                    storageIndex = storageIndex,
                )
            if (id != -1L) {
                pollDownloadProgress(id)
            } else {
                _state.value =
                    DownloaderState(status = DownloadManager.STATUS_FAILED, errorText = error)
            }
        }
    }

    private fun cancelDownload(item: FindroidItem) {
        viewModelScope.launch {
            // A request can still be acquiring its DownloadManager ID when Cancel is pressed.
            starting?.join()
            polling?.cancel()
            downloadId?.let { downloader.cancelDownload(item = item, downloadId = it) }
            downloadId = null
            _state.value = DownloaderState()
        }
    }

    private fun deleteDownload(item: FindroidItem) {
        viewModelScope.launch {
            val source =
                item.sources.firstOrNull { it.type == FindroidSourceType.LOCAL } ?: return@launch
            downloader.deleteItem(item.id, source)
            eventsChannel.send(DownloaderEvent.Deleted)
        }
    }

    private fun pollDownloadProgress(id: Long?) {
        polling?.cancel()
        downloadId = id
        polling = viewModelScope.launch {
            while (true) {
                val (status, progress) = downloader.getProgress(id)
                val state =
                    DownloaderState(status = status, progress = progress.coerceIn(0, 100) / 100f)
                _state.value = state
                if (status == DownloadManager.STATUS_SUCCESSFUL)
                    eventsChannel.send(DownloaderEvent.Successful)
                if (!state.isDownloading) break
                delay(1000L)
            }
        }
    }

    fun onAction(action: DownloaderAction) {
        when (action) {
            is DownloaderAction.Download -> download(action.item, action.storageIndex)
            is DownloaderAction.DeleteDownload -> deleteDownload(action.item)
            is DownloaderAction.CancelDownload -> cancelDownload(action.item)
        }
    }
}
