package dev.jdtech.jellyfin

import androidx.navigation3.runtime.NavKey
import dev.jdtech.jellyfin.database.SetupState
import java.util.UUID
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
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
    fun `auto sign-in replaces a stale saved picker but never interrupts a warm switch`() {
        val stack = mutableListOf<NavKey>(UsersRoute)
        reconcileTvStartup(stack, MainRoute, false)
        assertEquals(listOf(UsersRoute), stack)
        reconcileTvStartup(stack, MainRoute, true)
        assertEquals(listOf(MainRoute), stack)
    }

    @Test
    fun `a sole remaining user is restored once before navigation`() = runBlocking {
        val id = UUID.randomUUID()
        val stale = SetupState(true, true, false, id)
        val ready = stale.copy(hasCurrentUser = true)
        val selected = mutableListOf<UUID>()
        val observed = flowOf(stale, ready, stale).restoreSingleUser { selected.add(it) }.toList()

        assertEquals(listOf(id), selected)
        assertEquals(listOf(ready, stale), observed)
    }

    @Test
    fun `failed restore stays in setup and later changes never select a user`() = runBlocking {
        val stale = SetupState(true, true, false, UUID.randomUUID())
        assertEquals(listOf(stale), flowOf(stale).restoreSingleUser { false }.toList())
        val updates = flowOf(multiple, stale).restoreSingleUser { error("Unexpected sign-in") }
        assertEquals(listOf(multiple, stale), updates.toList())
    }

    private val multiple = SetupState(true, true, true, null)

    @Test
    fun `only an opt-in skips the picker with multiple saved users`() {
        assertEquals(UsersRoute, tvStartDestination(multiple, true))
        assertEquals(MainRoute, tvStartDestination(multiple, false))
    }

    @Test
    fun `one saved profile skips the picker for either preference`() {
        val single = multiple.copy(singleUserId = UUID.randomUUID())
        for (picker in listOf(false, true)) {
            assertEquals(MainRoute, tvStartDestination(single, picker))
        }
    }

    @Test
    fun `setup and absent or stale selections take precedence over either preference`() {
        for (picker in listOf(false, true)) {
            assertEquals(
                WelcomeRoute,
                tvStartDestination(SetupState(false, false, false, null), picker),
            )
            assertEquals(
                ServersRoute,
                tvStartDestination(SetupState(true, false, false, null), picker),
            )
            assertEquals(
                UsersRoute,
                tvStartDestination(multiple.copy(hasCurrentUser = false), picker),
            )
            assertEquals(
                UsersRoute,
                tvStartDestination(SetupState(true, true, false, UUID.randomUUID()), picker),
            )
        }
    }
}
