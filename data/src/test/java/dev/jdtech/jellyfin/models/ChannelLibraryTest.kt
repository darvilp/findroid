package dev.jdtech.jellyfin.models

import java.util.UUID
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType as ServerCollectionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChannelLibraryTest {
    private val view = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.CHANNEL)

    @Test
    fun channelWithoutCollectionTypeIsDistinctFromMixedLibraries() {
        assertEquals(CollectionType.Channel, view.libraryType)
        assertTrue(view.libraryType in CollectionType.supported)
        val folder = view.copy(type = BaseItemKind.COLLECTION_FOLDER)
        assertEquals(CollectionType.Mixed, folder.libraryType)
        assertEquals(
            CollectionType.TvShows,
            folder.copy(collectionType = ServerCollectionType.TVSHOWS).libraryType,
        )
        assertFalse(
            folder.copy(collectionType = ServerCollectionType.LIVETV).libraryType in
                CollectionType.supported,
        )
    }

    @Test
    fun identifyChannelChildrenWithoutTreatingLiveTvAsAPlugin() {
        val episode = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.EPISODE)
        assertTrue(episode.copy(sourceType = "Channel").isChannelItem)
        assertTrue(episode.copy(channelId = view.id).isChannelItem)
        assertFalse(episode.copy(sourceType = "LiveTV", channelId = view.id).isChannelItem)
        assertFalse(episode.isChannelItem)
    }
}
