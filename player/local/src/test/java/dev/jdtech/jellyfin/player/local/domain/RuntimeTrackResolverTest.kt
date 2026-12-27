package dev.jdtech.jellyfin.player.local.domain

import androidx.media3.common.C
import dev.jdtech.jellyfin.models.FindroidMediaStream
import dev.jdtech.jellyfin.player.core.domain.models.Track
import org.jellyfin.sdk.model.api.MediaStreamType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RuntimeTrackResolverTest {
    @Test
    fun `absent labels and codecs cannot select an unrelated track`() {
        val selected = subtitle(4, "").copy(isExternal = false, codec = "")
        val candidate =
            runtimeTrack(0, "1", "").copy(rawLanguage = "fra", label = null, codec = null)

        assertNull(RuntimeTrackResolver.resolve(4, listOf(selected), listOf(candidate)))
    }

    @Test
    fun `matching title and ordinal do not override a different known language`() {
        val selected = subtitle(4, "Full").copy(isExternal = false)
        val wrong = runtimeTrack(0, "1", "Full").copy(rawLanguage = "fra")
        val correct = runtimeTrack(1, "2", "English").copy(rawLanguage = "en")

        assertEquals(
            correct,
            RuntimeTrackResolver.resolve(4, listOf(selected), listOf(wrong, correct)),
        )
    }

    @Test
    fun `external subtitle resolves by its explicit Jellyfin stream id`() {
        val streams = listOf(subtitle(index = 4, title = "Full Subtitles"))
        val runtimeTracks =
            listOf(
                runtimeTrack(group = 0, id = "9", title = "Full Subtitles"),
                runtimeTrack(group = 1, id = "4", title = "Different runtime label"),
            )

        val resolved =
            RuntimeTrackResolver.resolve(
                jellyfinStreamIndex = 4,
                jellyfinStreams = streams,
                runtimeTracks = runtimeTracks,
            )

        assertEquals(runtimeTracks[1], resolved)
    }

    @Test
    fun `external subtitle never falls back to a semantic runtime match`() {
        val streams = listOf(subtitle(index = 4, title = "Full Subtitles"))
        val runtimeTracks = listOf(runtimeTrack(group = 0, id = "9", title = "Full Subtitles"))

        assertNull(
            RuntimeTrackResolver.resolve(
                jellyfinStreamIndex = 4,
                jellyfinStreams = streams,
                runtimeTracks = runtimeTracks,
            ),
        )
    }

    @Test
    fun `MPV selects the registered sidecar despite an embedded native ID collision`() {
        val streams = listOf(subtitle(index = 42, title = "Full Subtitles"))
        val embedded =
            runtimeTrack(group = 0, id = "42", title = "Full Subtitles")
                .copy(isExternalSubtitle = false)
        val sidecar =
            runtimeTrack(group = 1, id = "2", title = "Full Subtitles")
                .copy(isExternalSubtitle = true, externalSubtitleStreamIndex = 42, selected = true)
        assertNull(RuntimeTrackResolver.resolve(42, streams, listOf(embedded)))
        assertEquals("2", RuntimeTrackResolver.resolve(42, streams, listOf(embedded, sidecar))?.id)
        assertEquals(
            42,
            RuntimeTrackResolver.resolveSourceStream(sidecar, streams, listOf(embedded, sidecar))
                ?.index,
        )
    }

    @Test
    fun `an unregistered MPV sidecar cannot match by numeric native ID`() {
        val streams = listOf(subtitle(index = 42, title = "Full Subtitles"))
        val unresolved =
            runtimeTrack(group = 0, id = "42", title = "Full Subtitles")
                .copy(isExternalSubtitle = true)
        assertNull(RuntimeTrackResolver.resolve(42, streams, listOf(unresolved)))
    }

    private fun subtitle(index: Int, title: String) =
        FindroidMediaStream(
            title = title,
            displayTitle = title,
            language = "eng",
            type = MediaStreamType.SUBTITLE,
            codec = "ass",
            isExternal = true,
            path = "https://example.invalid/subtitle",
            channelLayout = null,
            videoRangeType = null,
            height = null,
            width = null,
            videoDoViTitle = null,
            index = index,
        )

    private fun runtimeTrack(group: Int, id: String, title: String) =
        Track(
            type = C.TRACK_TYPE_TEXT,
            groupIndex = group,
            trackIndex = 0,
            label = title,
            language = "English",
            codec = "text/x-ssa",
            selected = false,
            supported = true,
            id = id,
            rawLanguage = "eng",
        )
}
