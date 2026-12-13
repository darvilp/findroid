package dev.jdtech.jellyfin.repository

import dev.jdtech.jellyfin.database.ServerDatabaseDao
import java.util.UUID

internal suspend fun ServerDatabaseDao.persistPlaybackStop(
    userId: UUID,
    itemId: UUID,
    positionTicks: Long?,
    playedPercentage: Int?,
) {
    // An item can leave before duration is known. Close its session without reclassifying it.
    val percentage = playedPercentage ?: return
    when {
        percentage < 10 -> {
            setPlaybackPositionTicks(itemId, userId, 0)
            setPlayed(userId, itemId, false)
        }
        percentage > 90 -> {
            setPlaybackPositionTicks(itemId, userId, 0)
            setPlayed(userId, itemId, true)
        }
        else -> {
            setPlaybackPositionTicks(itemId, userId, requireNotNull(positionTicks))
            setPlayed(userId, itemId, false)
        }
    }
}
