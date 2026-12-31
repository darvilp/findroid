package dev.jdtech.jellyfin.models

import org.junit.Assert.assertEquals
import org.junit.Test

class TrickplayTileCountTest {
    @Test
    fun countsFullAndPartialSheetsWithoutAnExtraRequest() {
        assertEquals(0, trickplayTileCount(0, 10, 10))
        assertEquals(1, trickplayTileCount(100, 10, 10))
        assertEquals(2, trickplayTileCount(101, 10, 10))
        assertEquals(0, trickplayTileCount(1, 0, 10))
        assertEquals(0, trickplayTileCount(1, 10, -1))
        assertEquals(1, trickplayTileCount(1, 65536, 65536))
    }
}
