package dev.jdtech.jellyfin.film.presentation.media

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.api.ApiSession
import dev.jdtech.jellyfin.api.JellyfinApi
import dev.jdtech.jellyfin.models.FindroidCollection
import dev.jdtech.jellyfin.repository.JellyfinRepository
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest

@HiltViewModel
class MediaViewModel @Inject constructor(repository: JellyfinRepository, api: JellyfinApi) :
    ViewModel() {
    private val retry = MutableStateFlow(0)
    val state =
        libraryStates(api.session, retry, repository::getLibraries)
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(replayExpirationMillis = 0),
                MediaState(),
            )

    fun onAction(action: MediaAction) {
        if (action is MediaAction.OnRetryClick) retry.value++
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
internal fun libraryStates(
    session: StateFlow<ApiSession>,
    retry: Flow<Int>,
    getLibraries: suspend () -> List<FindroidCollection>,
): Flow<MediaState> =
    session
        .combine(retry) { current, _ -> current }
        .transformLatest { current ->
            // Never keep another viewer's libraries visible while loading or after an error.
            emit(MediaState(isLoading = current.authenticated))
            if (!current.authenticated) return@transformLatest
            val result =
                try {
                    MediaState(libraries = getLibraries())
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    MediaState(error = e)
                }
            if (current == session.value) emit(result)
        }
