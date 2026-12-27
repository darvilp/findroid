package dev.jdtech.jellyfin.film.presentation.library

import dev.jdtech.jellyfin.models.CollectionType
import org.jellyfin.sdk.model.api.BaseItemKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChannelBrowsingTest {
    @Test
    fun channelsIncludeFoldersAndPlayableChildrenAtEachLevel() {
        val types = CollectionType.Channel.itemTypes.orEmpty()
        assertTrue(
            types.containsAll(
                listOf(
                    BaseItemKind.FOLDER,
                    BaseItemKind.CHANNEL_FOLDER_ITEM,
                    BaseItemKind.SERIES,
                    BaseItemKind.SEASON,
                    BaseItemKind.EPISODE,
                    BaseItemKind.MOVIE,
                    BaseItemKind.VIDEO,
                ),
            ),
        )
        assertEquals(listOf(BaseItemKind.SERIES), CollectionType.TvShows.itemTypes)
        assertEquals(listOf(BaseItemKind.MOVIE), CollectionType.Movies.itemTypes)
    }
}
