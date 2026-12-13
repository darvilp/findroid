package dev.jdtech.jellyfin

import androidx.navigation3.runtime.NavKey
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Test

class TvStartupTest {
    @Test
    fun `picker replaces the entire restored stack only on cold start`() {
        val stack =
            mutableListOf<NavKey>(MainRoute, SettingsRoute, PlayerRoute.movie(UUID.randomUUID()))
        val original = stack.toList()
        reconcileTvStartup(stack, UsersRoute, false)
        assertEquals(original, stack)
        reconcileTvStartup(stack, MainRoute, true)
        assertEquals(listOf(MainRoute, SettingsRoute), stack)
        reconcileTvStartup(stack, UsersRoute, true)
        assertEquals(listOf(UsersRoute), stack)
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
