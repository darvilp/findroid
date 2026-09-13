package dev.jdtech.jellyfin

// ComponentActivity retains its ViewModelStore across configuration recreation, never process
// death.
// Discard recovery state before super.onCreate can restore a PlayerRoute into Compose.
internal fun <T> tvStartupSavedState(savedState: T?, retainedActivityState: Any?): T? =
    savedState.takeIf {
        retainedActivityState != null
    }

internal fun tvStartDestination(
    hasServers: Boolean,
    hasCurrentServer: Boolean,
    hasCurrentUser: Boolean,
    showUserPickerOnStartup: Boolean = false,
): Any =
    when {
        hasServers && hasCurrentServer && hasCurrentUser && !showUserPickerOnStartup -> MainRoute
        hasServers && hasCurrentServer -> UsersRoute
        hasServers -> ServersRoute
        else -> WelcomeRoute
    }
