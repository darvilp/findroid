package dev.jdtech.jellyfin

import androidx.navigation3.runtime.NavKey

// Decide before composing a restored entry. Keep ordinary browsing history when the
// picker is disabled, but never restart a video simply because Android killed the process.
internal fun reconcileTvStartup(stack: MutableList<NavKey>, start: NavKey, freshLaunch: Boolean) {
    if (!freshLaunch) return
    if (start == UsersRoute || (start != MainRoute && MainRoute in stack)) stack.clear()
    while (stack.lastOrNull() is PlayerRoute) stack.removeAt(stack.lastIndex)
    if (stack.isEmpty()) stack.add(start)
}

internal fun tvStartDestination(
    hasServers: Boolean,
    hasCurrentServer: Boolean,
    hasCurrentUser: Boolean,
    showUserPickerOnStartup: Boolean = false,
): NavKey =
    when {
        hasServers && hasCurrentServer && hasCurrentUser && !showUserPickerOnStartup -> MainRoute
        hasServers && hasCurrentServer -> UsersRoute
        hasServers -> ServersRoute
        else -> WelcomeRoute
    }
