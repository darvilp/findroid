package dev.jdtech.jellyfin.utils

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import android.text.format.Formatter
import androidx.core.net.toUri
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.database.ServerDatabaseDao
import dev.jdtech.jellyfin.models.FindroidEpisode
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.models.FindroidMovie
import dev.jdtech.jellyfin.models.FindroidSource
import dev.jdtech.jellyfin.models.FindroidSourceType
import dev.jdtech.jellyfin.models.FindroidSources
import dev.jdtech.jellyfin.models.FindroidTrickplayInfo
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.models.toFindroidEpisodeDto
import dev.jdtech.jellyfin.models.toFindroidMediaStreamDto
import dev.jdtech.jellyfin.models.toFindroidMovieDto
import dev.jdtech.jellyfin.models.toFindroidSeasonDto
import dev.jdtech.jellyfin.models.toFindroidSegmentsDto
import dev.jdtech.jellyfin.models.toFindroidShowDto
import dev.jdtech.jellyfin.models.toFindroidSource
import dev.jdtech.jellyfin.models.toFindroidSourceDto
import dev.jdtech.jellyfin.models.toFindroidTrickplayInfoDto
import dev.jdtech.jellyfin.models.toFindroidUserDataDto
import dev.jdtech.jellyfin.models.trickplayTileCount
import dev.jdtech.jellyfin.repository.JellyfinRepository
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.work.ImagesDownloaderWorker
import java.io.File
import java.util.UUID
import kotlin.Exception
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber

class DownloaderImpl(
    private val context: Context,
    private val database: ServerDatabaseDao,
    private val jellyfinRepository: JellyfinRepository,
    private val appPreferences: AppPreferences,
    private val workManager: WorkManager,
) : Downloader {
    private val downloadManager = context.getSystemService(DownloadManager::class.java)

    // TODO: We should probably move most (if not all) code to a worker.
    //  At this moment it is possible that some things are not downloaded due to the user leaving
    //  the current screen
    override suspend fun downloadItem(
        item: FindroidItem,
        sourceId: String,
        storageIndex: Int,
    ): Pair<Long, UiText?> =
        withContext(Dispatchers.IO) {
            var enqueued: Long? = null
            try {
                val source =
                    jellyfinRepository.getMediaSources(item.id, true).firstOrNull {
                        it.type == FindroidSourceType.REMOTE &&
                            (sourceId.isBlank() || it.id == sourceId) &&
                            it.path.isNotBlank()
                    }
                        ?: return@withContext Pair(
                            -1L,
                            UiText.StringResource(CoreR.string.download_failed),
                        )
                val segments = jellyfinRepository.getSegments(item.id)
                val trickplayInfo =
                    if (item is FindroidSources) {
                        item.trickplayInfo?.get(source.id)
                    } else {
                        null
                    }
                val storageLocation = context.getExternalFilesDirs(null).getOrNull(storageIndex)
                if (
                    storageLocation == null ||
                        Environment.getExternalStorageState(storageLocation) !=
                            Environment.MEDIA_MOUNTED
                ) {
                    return@withContext Pair(
                        -1,
                        UiText.StringResource(CoreR.string.storage_unavailable),
                    )
                }
                val path =
                    Uri.fromFile(
                        File(storageLocation, "downloads/${item.id}.${source.id}.download"),
                    )
                val stats = StatFs(storageLocation.path)
                if (stats.availableBytes < source.size) {
                    return@withContext Pair(
                        -1,
                        UiText.StringResource(
                            CoreR.string.not_enough_storage,
                            Formatter.formatFileSize(context, source.size),
                            Formatter.formatFileSize(context, stats.availableBytes),
                        ),
                    )
                }
                val request =
                    DownloadManager.Request(source.path.toUri())
                        .setTitle(item.name)
                        .setAllowedOverMetered(
                            appPreferences.getValue(appPreferences.downloadOverMobileData),
                        )
                        .setAllowedOverRoaming(
                            appPreferences.getValue(appPreferences.downloadWhenRoaming),
                        )
                        .setNotificationVisibility(
                            DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED,
                        )
                        .setDestinationUri(path)
                val downloadId = downloadManager.enqueue(request)
                enqueued = downloadId

                when (item) {
                    is FindroidMovie -> {
                        database.insertMovie(
                            item.toFindroidMovieDto(
                                appPreferences.getValue(appPreferences.currentServer),
                            ),
                        )
                    }
                    is FindroidEpisode -> {
                        val show = jellyfinRepository.getShow(item.seriesId)
                        database.insertShow(
                            show.toFindroidShowDto(
                                appPreferences.getValue(appPreferences.currentServer),
                            ),
                        )
                        val season = jellyfinRepository.getSeason(item.seasonId)
                        database.insertSeason(season.toFindroidSeasonDto())
                        database.insertEpisode(
                            item.toFindroidEpisodeDto(
                                appPreferences.getValue(appPreferences.currentServer),
                            ),
                        )

                        startImagesDownloader(show)
                        startImagesDownloader(season)
                    }
                }

                val sourceDto = source.toFindroidSourceDto(item.id, path.path.orEmpty())

                database.insertSource(sourceDto.copy(downloadId = downloadId))
                database.insertUserData(item.toFindroidUserDataDto(jellyfinRepository.getUserId()))

                downloadExternalMediaStreams(item, source, storageLocation)

                segments.forEach { database.insertSegment(it.toFindroidSegmentsDto(item.id)) }

                if (trickplayInfo != null) {
                    downloadTrickplayData(item.id, source.id, trickplayInfo)
                }

                startImagesDownloader(item)
                return@withContext Pair(downloadId, null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Failed preparation must never delete an existing download or fetch a remote path
                // for cleanup.
                enqueued?.let { id ->
                    runCatching { cancelDownload(item, id) }.onFailure { Timber.w(it) }
                }
                Timber.e(e)
                return@withContext Pair(
                    -1,
                    if (e.message != null) UiText.DynamicString(e.message!!)
                    else UiText.StringResource(CoreR.string.unknown_error),
                )
            }
        }

    override suspend fun cancelDownload(item: FindroidItem, downloadId: Long) {
        val source = database.getSourceByDownloadId(downloadId)
        downloadManager.remove(downloadId)
        if (source?.itemId == item.id) deleteItem(item.id, source.toFindroidSource(database))
    }

    override suspend fun deleteItem(itemId: UUID, source: FindroidSource) =
        withContext(Dispatchers.IO) {
            val episode = database.getEpisode(itemId)
            if (episode == null) {
                database.deleteMovie(itemId)
            } else {
                database.deleteEpisode(itemId)
                if (database.getEpisodesBySeasonId(episode.seasonId).isEmpty()) {
                    database.deleteSeason(episode.seasonId)
                    deleteItemData(episode.seasonId)
                    if (database.getSeasonsByShowId(episode.seriesId).isEmpty()) {
                        database.deleteShow(episode.seriesId)
                        deleteItemData(episode.seriesId)
                    }
                }
            }

            database.deleteSource(source.id)
            File(source.path).delete()

            val mediaStreams = database.getMediaStreamsBySourceId(source.id)
            for (mediaStream in mediaStreams) {
                mediaStream.downloadId?.let { downloadManager.remove(it) }
                File(mediaStream.path).delete()
            }
            database.deleteMediaStreamsBySourceId(source.id)

            deleteItemData(itemId)
        }

    private suspend fun deleteItemData(itemId: UUID) {
        database.deleteUserData(itemId)
        File(context.filesDir, "trickplay/$itemId").deleteRecursively()
        File(context.filesDir, "images/$itemId").deleteRecursively()
    }

    override suspend fun getProgress(downloadId: Long?): Pair<Int, Int> =
        withContext(Dispatchers.IO) {
            var downloadStatus = DownloadManager.STATUS_FAILED
            var progress = -1
            if (downloadId == null) return@withContext Pair(downloadStatus, progress)
            val query = DownloadManager.Query().setFilterById(downloadId)
            downloadManager.query(query).use { cursor ->
                if (cursor.moveToFirst()) {
                    downloadStatus =
                        cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                    when (downloadStatus) {
                        DownloadManager.STATUS_PAUSED,
                        DownloadManager.STATUS_RUNNING -> {
                            val totalBytes =
                                cursor.getLong(
                                    cursor.getColumnIndexOrThrow(
                                        DownloadManager.COLUMN_TOTAL_SIZE_BYTES,
                                    ),
                                )
                            if (totalBytes > 0) {
                                val downloadedBytes =
                                    cursor.getLong(
                                        cursor.getColumnIndexOrThrow(
                                            DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR,
                                        ),
                                    )
                                progress = downloadedBytes.times(100).div(totalBytes).toInt()
                            }
                        }

                        DownloadManager.STATUS_SUCCESSFUL -> {
                            progress = 100
                        }
                    }
                }
            }
            Pair(downloadStatus, progress)
        }

    private suspend fun downloadExternalMediaStreams(
        item: FindroidItem,
        source: FindroidSource,
        storageLocation: File,
    ) {
        for (mediaStream in source.mediaStreams.filter { it.isExternal }) {
            val url = mediaStream.path?.takeIf { it.isNotBlank() } ?: continue
            val id = UUID.randomUUID()
            val streamPath =
                Uri.fromFile(
                    File(storageLocation, "downloads/${item.id}.${source.id}.$id.download"),
                )
            database.insertMediaStream(
                mediaStream.toFindroidMediaStreamDto(id, source.id, streamPath.path.orEmpty()),
            )
            val request =
                DownloadManager.Request(url.toUri())
                    .setTitle(mediaStream.title)
                    .setAllowedOverMetered(
                        appPreferences.getValue(appPreferences.downloadOverMobileData),
                    )
                    .setAllowedOverRoaming(
                        appPreferences.getValue(appPreferences.downloadWhenRoaming),
                    )
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_HIDDEN)
                    .setDestinationUri(streamPath)
            val downloadId = downloadManager.enqueue(request)
            database.setMediaStreamDownloadId(id, downloadId)
        }
    }

    private suspend fun downloadTrickplayData(
        itemId: UUID,
        sourceId: String,
        trickplayInfo: FindroidTrickplayInfo,
    ) {
        val count =
            trickplayTileCount(
                trickplayInfo.thumbnailCount,
                trickplayInfo.tileWidth,
                trickplayInfo.tileHeight,
            )
        if (
            count == 0 ||
                trickplayInfo.width <= 0 ||
                trickplayInfo.height <= 0 ||
                trickplayInfo.interval <= 0
        )
            return
        val directory = File(context.filesDir, "trickplay/$itemId/$sourceId")
        directory.mkdirs()
        database.insertTrickplayInfo(trickplayInfo.toFindroidTrickplayInfoDto(sourceId))
        for (index in 0 until count) {
            val bytes =
                jellyfinRepository.getTrickplayData(itemId, trickplayInfo.width, index) ?: continue
            File(directory, index.toString()).writeBytes(bytes)
        }
    }

    private fun startImagesDownloader(item: FindroidItem) {
        val downloadImagesRequest =
            OneTimeWorkRequestBuilder<ImagesDownloaderWorker>()
                .setInputData(workDataOf(ImagesDownloaderWorker.KEY_ITEM_ID to item.id.toString()))
                .build()

        workManager.enqueue(downloadImagesRequest)
    }
}
