package dev.jdtech.jellyfin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class TvStartupTest {
    @Test
    fun `process recovery discards saved player before activity restoration`() {
        val savedPlayerTask = Any()

        assertNull(tvStartupSavedState(savedPlayerTask, retainedActivityState = null))
    }

    @Test
    fun `configuration recreation preserves the entire navigation and playback state`() {
        val savedPlayerTask = Any()
        val retainedViewModelStore = Any()

        assertSame(savedPlayerTask, tvStartupSavedState(savedPlayerTask, retainedViewModelStore))
    }

    @Test
    fun `cold launch and settings task restart have no restored destination`() {
        assertNull(tvStartupSavedState<Any>(null, null))
    }

    @Test
    fun `fresh startup selects users before remembered home only when enabled`() {
        assertEquals(MainRoute, tvStartDestination(true, true, true, false))
        assertEquals(UsersRoute, tvStartDestination(true, true, true, true))
    }

    @Test
    fun `setup and missing user take precedence over remembered state and picker choice`() {
        for (picker in listOf(false, true)) {
            assertEquals(WelcomeRoute, tvStartDestination(false, false, false, picker))
            assertEquals(WelcomeRoute, tvStartDestination(false, true, true, picker))
            assertEquals(ServersRoute, tvStartDestination(true, false, true, picker))
            assertEquals(UsersRoute, tvStartDestination(true, true, false, picker))
        }
    }
}
