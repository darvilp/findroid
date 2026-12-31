package dev.jdtech.jellyfin.models

import org.jellyfin.sdk.model.api.TrickplayInfoDto

data class FindroidTrickplayInfo(
    val width: Int,
    val height: Int,
    val tileWidth: Int,
    val tileHeight: Int,
    val thumbnailCount: Int,
    val interval: Int,
    val bandwidth: Int,
)

fun TrickplayInfoDto.toFindroidTrickplayInfo(): FindroidTrickplayInfo {
    return FindroidTrickplayInfo(
        width = width,
        height = height,
        tileWidth = tileWidth,
        tileHeight = tileHeight,
        thumbnailCount = thumbnailCount,
        interval = interval,
        bandwidth = bandwidth,
    )
}

fun FindroidTrickplayInfoDto.toFindroidTrickplayInfo(): FindroidTrickplayInfo {
    return FindroidTrickplayInfo(
        width = width,
        height = height,
        tileWidth = tileWidth,
        tileHeight = tileHeight,
        thumbnailCount = thumbnailCount,
        interval = interval,
        bandwidth = bandwidth,
    )
}

/** Number of image sheets, including a possible partial final sheet. */
fun trickplayTileCount(thumbnailCount: Int, tileWidth: Int, tileHeight: Int): Int {
    if (thumbnailCount <= 0 || tileWidth <= 0 || tileHeight <= 0) return 0
    val capacity = tileWidth.toLong() * tileHeight
    return 1 + ((thumbnailCount - 1) / capacity).toInt()
}
