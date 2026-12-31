package dev.jdtech.jellyfin

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.Lazy
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.database.ServerDatabaseDao
import dev.jdtech.jellyfin.database.SetupState
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.setup.domain.SetupRepository
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class TvStartupViewModel
@Inject
constructor(
    preferences: AppPreferences,
    database: ServerDatabaseDao,
    repository: Lazy<SetupRepository>,
) : ViewModel() {
    val showUserPickerOnStartup = preferences.getValue(preferences.showUserPickerOnStartup)
    val state =
        preferences
            .observe(preferences.currentServer)
            .flatMapLatest(database::observeSetupState)
            .restoreSingleUser { repository.get().setCurrentUser(it) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)
}

// A deleted selection can leave one saved profile. Wait for its active session before showing
// Home. Never select a user in response to later server switches or profile deletions.
internal fun Flow<SetupState>.restoreSingleUser(
    select: suspend (UUID) -> Boolean,
): Flow<SetupState> = flow {
    var first = true
    collect { setup ->
        val userId = setup.singleUserId
        val restore = first && !setup.hasCurrentUser && userId != null
        first = false
        if (restore && select(userId)) return@collect
        emit(setup)
    }
}
