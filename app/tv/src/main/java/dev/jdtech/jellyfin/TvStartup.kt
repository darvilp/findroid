package dev.jdtech.jellyfin

import androidx.navigation3.runtime.NavKey
import dev.jdtech.jellyfin.database.SetupState

// Decide before composing a restored entry. Keep ordinary browsing history when the
// picker is disabled, but never restart a video simply because Android killed the process.
internal fun reconcileTvStartup(stack: MutableList<NavKey>, start: NavKey, freshLaunch: Boolean) {
    if (!freshLaunch) return
    val restoredMain = MainRoute in stack
    if (start == UsersRoute || (start == MainRoute) != restoredMain) stack.clear()
    while (stack.lastOrNull() is PlayerRoute) stack.removeAt(stack.lastIndex)
    if (stack.isEmpty()) stack.add(start)
}

internal fun tvStartDestination(setup: SetupState, showUserPickerOnStartup: Boolean): NavKey =
    when {
        !setup.hasServers -> WelcomeRoute
        !setup.hasCurrentServer -> ServersRoute
        !setup.hasCurrentUser -> UsersRoute
        setup.singleUserId != null || !showUserPickerOnStartup -> MainRoute
        else -> UsersRoute
    }
