package dev.jdtech.jellyfin.film.domain

import dev.jdtech.jellyfin.core.presentation.dummy.dummyEpisode
import dev.jdtech.jellyfin.core.presentation.dummy.dummyMovie
import kotlinx.coroutines.test.runTest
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
}
