package dev.jdtech.jellyfin.repository

import dev.jdtech.jellyfin.models.InitialTrackSelection
import java.util.UUID
import org.jellyfin.sdk.model.api.MediaProtocol
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaSourceType
import org.jellyfin.sdk.model.api.MediaStreamProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackRequestTest {
    private val user = UUID.randomUUID()
    private val base = "https://server.example/jellyfin/"
    private val stream =
        MediaSourceInfo(
            protocol = MediaProtocol.HTTP,
            type = MediaSourceType.DEFAULT,
            isRemote = true,
            readAtNativeFramerate = false,
            ignoreDts = false,
            ignoreIndex = false,
            genPtsInput = false,
            supportsTranscoding = true,
            supportsDirectStream = false,
            supportsDirectPlay = false,
            isInfiniteStream = false,
            requiresOpening = false,
            requiresClosing = false,
            requiresLooping = false,
            supportsProbing = true,
            transcodingSubProtocol = MediaStreamProtocol.HLS,
            transcodingUrl = "/videos/item/master.m3u8?flag=1",
            hasSegments = false,
        )

    @Test
    fun onlyChannelPlaybackEnablesServerHlsAndPreservesSelectedTracks() {
        val selection = InitialTrackSelection("source", 2, -1)
        val regular = playbackRequest(user, selection, false)
        assertEquals(false, regular.enableTranscoding)
        assertTrue(regular.deviceProfile!!.transcodingProfiles.isEmpty())
        val channel = playbackRequest(user, selection, true)
        assertEquals(true, channel.enableTranscoding)
        assertEquals(
            MediaStreamProtocol.HLS,
            channel.deviceProfile!!.transcodingProfiles.single().protocol,
        )
        assertEquals(user, channel.userId)
        assertEquals(selection.mediaSourceId, channel.mediaSourceId)
        assertEquals(selection.audioStreamIndex, channel.audioStreamIndex)
        assertEquals(selection.subtitleStreamIndex, channel.subtitleStreamIndex)
    }

    @Test
    fun downloadedEpisodesAndDirectlyPlayableSourcesKeepTheirNormalPath() {
        assertFalse(stream.copy(protocol = MediaProtocol.FILE).requiresChannelStream())
        assertFalse(stream.copy(supportsDirectPlay = true).requiresChannelStream())
        assertTrue(stream.requiresChannelStream())
        assertEquals(base + "videos/item/master.m3u8?flag=1", stream.channelStreamUrl(base))
    }

    @Test
    fun unavailableServerStreamDoesNotFallBackToTheProvider() {
        assertNull(stream.copy(supportsTranscoding = false).channelStreamUrl(base))
        assertNull(stream.copy(transcodingUrl = null).channelStreamUrl(base))
        assertNull(
            stream.copy(transcodingUrl = "https://other.example/file").channelStreamUrl(base),
        )
        assertNull(stream.copy(transcodingUrl = "//other.example/file").channelStreamUrl(base))
    }
}
