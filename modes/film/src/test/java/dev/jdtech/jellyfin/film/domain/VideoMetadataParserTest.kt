package dev.jdtech.jellyfin.film.domain

import dev.jdtech.jellyfin.core.presentation.dummy.dummyEpisode
import dev.jdtech.jellyfin.core.presentation.dummy.dummyMovie
import dev.jdtech.jellyfin.models.Resolution
import dev.jdtech.jellyfin.models.VideoCodec
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VideoMetadataParserTest {
    @Test
    fun movieDetailsCanLoadWithoutSources() = runTest {
        assertNull(VideoMetadataParser.parse(dummyMovie.copy(sources = emptyList())))
    }

    @Test
    fun episodeDetailsCanLoadWithoutSources() = runTest {
        assertNull(VideoMetadataParser.parse(dummyEpisode.copy(sources = emptyList())))
    }

    @Test
    fun missingVideoDimensionsPreserveOtherMetadata() = runTest {
        for ((width, height) in listOf(1920 to null, null to 1080, 0 to 0)) {
            val metadata = parseVideo(width, height)
            assertEquals(emptyList<Resolution>(), metadata.resolution)
            assertEquals(listOf(VideoCodec.HEVC), metadata.videoCodecs)
        }
    }

    @Test
    fun resolutionUsesKnownVideoDimensions() = runTest {
        assertEquals(listOf(Resolution.SD), parseVideo(720, 480).resolution)
        assertEquals(listOf(Resolution.HD), parseVideo(1280, 720).resolution)
        assertEquals(listOf(Resolution.HD), parseVideo(1920, 800).resolution)
        assertEquals(listOf(Resolution.UHD), parseVideo(3840, 2160).resolution)
    }

    private suspend fun parseVideo(width: Int?, height: Int?) =
        dummyMovie.sources.first().let { source ->
            val stream = source.mediaStreams.first().copy(width = width, height = height)
            val movie =
                dummyMovie.copy(sources = listOf(source.copy(mediaStreams = listOf(stream))))
            requireNotNull(VideoMetadataParser.parse(movie))
        }
}
