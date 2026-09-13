package dev.jdtech.jellyfin.presentation.film.components

import dev.jdtech.jellyfin.core.presentation.dummy.dummyEpisode
import dev.jdtech.jellyfin.core.presentation.dummy.dummyMovie
import dev.jdtech.jellyfin.core.presentation.dummy.dummyShow
import dev.jdtech.jellyfin.film.presentation.home.HomeRow
import dev.jdtech.jellyfin.models.FindroidItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeDetailsPolicyTest {
    @Test
    fun `details use movie show and containing season identifiers`() {
        assertEquals(HomeDetailsTarget.Movie(dummyMovie.id), homeDetailsTarget(dummyMovie))
        assertEquals(HomeDetailsTarget.Show(dummyShow.id), homeDetailsTarget(dummyShow))
        assertEquals(
            HomeDetailsTarget.Season(dummyEpisode.seasonId),
            homeDetailsTarget(dummyEpisode),
        )
    }

    @Test
    fun `unsupported items do not offer details`() {
        val unsupported = object : FindroidItem by dummyMovie {}
        assertNull(homeDetailsTarget(unsupported))
    }

    @Test
    fun `details remain available on all home rows without expanding played actions`() {
        for (row in HomeRow.entries) {
            for (item in listOf(dummyMovie, dummyShow, dummyEpisode)) {
                assertTrue(homeDetailsTarget(item) != null)
                assertEquals(
                    row == HomeRow.Resume || row == HomeRow.NextUp,
                    row.playedActionFor(item) != null,
                )
            }
        }
    }

    @Test
    fun `only dismissal returns focus to the initiating card once`() {
        val dialog = HomeActionsState()
        assertFalse(dialog.takeFocusRestoration())
        dialog.open()
        assertTrue(dialog.visible)
        assertFalse(dialog.takeFocusRestoration())
        dialog.dismiss()
        assertFalse(dialog.visible)
        assertTrue(dialog.takeFocusRestoration())
        assertFalse(dialog.takeFocusRestoration())
        dialog.open()
        dialog.selectAction()
        assertFalse(dialog.visible)
        assertFalse(dialog.takeFocusRestoration())
    }
}
