package dev.jdtech.jellyfin.core.presentation.downloader

import android.app.DownloadManager
import dev.jdtech.jellyfin.core.presentation.dummy.dummyMovie
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.models.FindroidSource
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.utils.Downloader
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DownloaderViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() = Dispatchers.resetMain()

    @Test
    fun pausedDownloadsRemainVisibleAndResumeThroughCompletion() =
        runTest(dispatcher) {
            val downloader =
                FakeDownloader(
                    DownloadManager.STATUS_PAUSED,
                    DownloadManager.STATUS_RUNNING,
                    DownloadManager.STATUS_SUCCESSFUL,
                )
            val model = DownloaderViewModel(downloader)
            val event = async { model.events.first() }
            model.onAction(DownloaderAction.Download(dummyMovie))
            runCurrent()
            assertTrue(model.state.value.showDownloadCard)
            assertTrue(model.state.value.isDownloading)
            advanceUntilIdle()
            assertEquals(DownloaderEvent.Successful, event.await())
            assertFalse(model.state.value.showDownloadCard)
            assertEquals(3, downloader.polls)
        }

    @Test
    fun failedDownloadStopsPollingAndKeepsRetryVisible() =
        runTest(dispatcher) {
            val downloader = FakeDownloader(DownloadManager.STATUS_FAILED)
            val model = DownloaderViewModel(downloader)
            model.onAction(DownloaderAction.Download(dummyMovie.copy(sources = emptyList())))
            advanceUntilIdle()
            assertFalse(model.state.value.isDownloading)
            assertTrue(model.state.value.showDownloadCard)
            assertEquals(1, downloader.polls)
        }

    @Test
    fun cancelDuringPreparationRemovesTheNewDownload() =
        runTest(dispatcher) {
            val downloader = FakeDownloader(DownloadManager.STATUS_PENDING)
            downloader.startDelay = 100
            val model = DownloaderViewModel(downloader)
            model.onAction(DownloaderAction.Download(dummyMovie))
            runCurrent()
            model.onAction(DownloaderAction.CancelDownload(dummyMovie))
            advanceUntilIdle()
            assertEquals(42L, downloader.cancelled)
            assertEquals(DownloaderState(), model.state.value)
        }

    private class FakeDownloader(vararg val states: Int) : Downloader {
        var polls = 0
        var startDelay = 0L
        var cancelled: Long? = null

        override suspend fun downloadItem(
            item: FindroidItem,
            sourceId: String,
            storageIndex: Int,
        ): Pair<Long, UiText?> {
            delay(startDelay)
            return 42L to null
        }

        override suspend fun cancelDownload(item: FindroidItem, downloadId: Long) {
            cancelled = downloadId
        }

        override suspend fun deleteItem(itemId: UUID, source: FindroidSource) =
            error("Unexpected delete")

        override suspend fun getProgress(downloadId: Long?): Pair<Int, Int> = states[polls++] to 25
    }
}
