package dev.jdtech.jellyfin.repository

import dev.jdtech.jellyfin.models.InitialTrackSelection
import java.util.UUID
import org.jellyfin.sdk.model.api.DeviceProfile
import org.jellyfin.sdk.model.api.DlnaProfileType
import org.jellyfin.sdk.model.api.MediaProtocol
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaStreamProtocol
import org.jellyfin.sdk.model.api.PlaybackInfoDto
import org.jellyfin.sdk.model.api.SubtitleDeliveryMethod
import org.jellyfin.sdk.model.api.SubtitleProfile
import org.jellyfin.sdk.model.api.TranscodingProfile

internal fun playbackRequest(
    userId: UUID,
    selection: InitialTrackSelection?,
    channelPlayback: Boolean,
): PlaybackInfoDto {
    val profiles =
        if (channelPlayback) {
            listOf(
                TranscodingProfile(
                    container = "ts",
                    type = DlnaProfileType.VIDEO,
                    videoCodec = "h264",
                    audioCodec = "aac",
                    protocol = MediaStreamProtocol.HLS,
                    minSegments = 1,
                    segmentLength = 6,
                    conditions = emptyList(),
                ),
            )
        } else emptyList()
    return PlaybackInfoDto(
        userId = userId,
        mediaSourceId = selection?.mediaSourceId,
        audioStreamIndex = selection?.audioStreamIndex,
        subtitleStreamIndex = selection?.subtitleStreamIndex,
        deviceProfile =
            DeviceProfile(
                name = if (channelPlayback) "Channel playback" else "Direct play all",
                maxStaticBitrate = 1_000_000_000,
                maxStreamingBitrate = 1_000_000_000,
                codecProfiles = emptyList(),
                containerProfiles = emptyList(),
                directPlayProfiles = emptyList(),
                transcodingProfiles = profiles,
                subtitleProfiles =
                    listOf(
                        SubtitleProfile("srt", SubtitleDeliveryMethod.EXTERNAL),
                        SubtitleProfile("ass", SubtitleDeliveryMethod.EXTERNAL),
                    ),
            ),
        maxStreamingBitrate = 1_000_000_000,
        enableDirectPlay = true,
        enableDirectStream = false,
        enableTranscoding = channelPlayback,
    )
}

internal fun MediaSourceInfo.requiresChannelStream() =
    protocol == MediaProtocol.HTTP && !supportsDirectPlay

internal fun MediaSourceInfo.channelStreamUrl(baseUrl: String): String? {
    if (!supportsTranscoding || transcodingSubProtocol != MediaStreamProtocol.HLS) return null
    val path = transcodingUrl ?: return null
    if (!path.startsWith("/") || path.startsWith("//") || baseUrl.isBlank()) return null
    return baseUrl.trimEnd('/') + path
}
