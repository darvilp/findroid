package dev.jdtech.jellyfin.models

import dev.jdtech.jellyfin.repository.JellyfinRepository
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.VideoRangeType

data class FindroidMediaStream(
    val title: String,
    val displayTitle: String?,
    val language: String,
    val type: MediaStreamType,
    val codec: String,
    val isExternal: Boolean,
    val path: String?,
    val channelLayout: String?,
    val videoRangeType: VideoRangeType?,
    val height: Int?,
    val width: Int?,
    val videoDoViTitle: String?,
    /** Jellyfin's source-local stream identity. Unknown for persisted offline media. */
    val index: Int? = null,
    val isDefault: Boolean? = null,
    val isForced: Boolean? = null,
    val isHearingImpaired: Boolean? = null,
)

fun MediaStream.toFindroidMediaStream(jellyfinRepository: JellyfinRepository): FindroidMediaStream {
    return FindroidMediaStream(
        title = title.orEmpty(),
        displayTitle = displayTitle,
        language = language.orEmpty(),
        type = type,
        codec = codec.orEmpty(),
        isExternal = isExternal,
        path = deliveryUrl.toAbsoluteDeliveryUrl(jellyfinRepository.getBaseUrl()),
        channelLayout = channelLayout,
        videoRangeType = videoRangeType,
        height = height,
        width = width,
        videoDoViTitle = videoDoViTitle,
        index = index,
        isDefault = isDefault,
        isForced = isForced,
        isHearingImpaired = isHearingImpaired,
    )
}

internal fun String?.toAbsoluteDeliveryUrl(baseUrl: String): String? =
    when {
        isNullOrBlank() -> null
        startsWith("https://", ignoreCase = true) || startsWith("http://", ignoreCase = true) ->
            this
        baseUrl.isBlank() || startsWith("//") || ':' in substringBefore('/').substringBefore('?') ->
            null
        else -> baseUrl.trimEnd('/') + "/" + trimStart('/')
    }

fun FindroidMediaStreamDto.toFindroidMediaStream(): FindroidMediaStream {
    return FindroidMediaStream(
        title = title,
        displayTitle = displayTitle,
        language = language,
        type = type,
        codec = codec,
        isExternal = isExternal,
        path = path,
        channelLayout = channelLayout,
        videoRangeType = VideoRangeType.fromNameOrNull(videoRangeType ?: ""),
        height = height,
        width = width,
        videoDoViTitle = videoDoViTitle,
    )
}
