package dev.jdtech.jellyfin.update

import android.app.Application
import android.content.Intent
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.jdtech.jellyfin.BuildConfig
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

private const val PENDING = "pendingUpdate"

internal sealed interface UpdateState {
    data object Idle : UpdateState

    data object Checking : UpdateState

    data object Current : UpdateState

    data class Available(val release: TvRelease) : UpdateState

    data class Downloading(val percent: Int) : UpdateState

    data class Ready(val apk: File, val problem: UpdateProblem? = null) : UpdateState

    data class Installing(val apk: File, val confirmation: Intent? = null) : UpdateState

    data class Failed(val problem: UpdateProblem) : UpdateState
}

internal class TvUpdateViewModel(application: Application) : AndroidViewModel(application) {
    private val preferences = application.getSharedPreferences("tv_updates", 0)
    private val updater = GitHubUpdater(application)
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state = _state.asStateFlow()
    private val _automatic = MutableStateFlow(preferences.getBoolean("automatic", true))
    val automatic = _automatic.asStateFlow()
    private var operation: Job? = null

    init {
        val saved = preferences.getString(PENDING, null)
        if (saved != null) {
            val pending = runCatching { Json.decodeFromString<PendingUpdate>(saved) }.getOrNull()
            if (pending == null || pending.installed != BuildConfig.VERSION_NAME) {
                preferences.edit { remove(PENDING) }
            } else {
                _state.value = UpdateState.Downloading(100)
                operation = viewModelScope.launch {
                    try {
                        _state.value = UpdateState.Ready(updater.restore(pending))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        preferences.edit { remove(PENDING) }
                        _state.value =
                            UpdateState.Failed(
                                (e as? UpdateFailure)?.problem ?: UpdateProblem.CACHE,
                            )
                    }
                }
            }
        }
    }

    fun toggleAutomatic() {
        _automatic.value = !_automatic.value
        preferences.edit { putBoolean("automatic", _automatic.value) }
        if (!_automatic.value && _state.value == UpdateState.Idle) operation?.cancel()
    }

    fun check(manual: Boolean) {
        val now = System.currentTimeMillis()
        if (
            !manual &&
                (!_automatic.value ||
                    _state.value != UpdateState.Idle ||
                    !dailyCheckDue(now, preferences.getLong("lastCheck", 0)))
        )
            return
        operation?.cancel()
        preferences.edit { putLong("lastCheck", now) }
        if (manual) _state.value = UpdateState.Checking
        operation = viewModelScope.launch {
            try {
                val release = updater.checkForUpdate(BuildConfig.VERSION_NAME)
                if (release != null) _state.value = UpdateState.Available(release)
                else if (manual) _state.value = UpdateState.Current
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (manual) _state.value = UpdateState.Failed(UpdateProblem.CHECK)
            }
        }
    }

    fun download(release: TvRelease) {
        if ((_state.value as? UpdateState.Available)?.release != release) return
        _state.value = UpdateState.Downloading(0)
        operation = viewModelScope.launch {
            val job = coroutineContext.job
            try {
                val apk =
                    updater.download(release) { percent ->
                        _state.update { if (job.isActive) UpdateState.Downloading(percent) else it }
                    }
                val pending =
                    PendingUpdate(
                        BuildConfig.VERSION_NAME,
                        release.name,
                        apk.name,
                        release.size,
                        release.sha256,
                    )
                preferences.edit { putString(PENDING, Json.encodeToString(pending)) }
                _state.value = UpdateState.Ready(apk)
            } catch (e: CancellationException) {
                throw e
            } catch (e: UpdateFailure) {
                _state.value = UpdateState.Failed(e.problem)
            } catch (_: Exception) {
                _state.value = UpdateState.Failed(UpdateProblem.DOWNLOAD)
            }
        }
    }

    fun installAnotherWay() {
        val ready = _state.value as? UpdateState.Ready ?: return
        val installing = UpdateState.Installing(ready.apk)
        _state.value = installing
        operation = viewModelScope.launch {
            try {
                installSession(getApplication(), ready.apk).collect { prompt ->
                    _state.value = installing.copy(confirmation = prompt)
                }
                preferences.edit { remove(PENDING) }
                _state.value = UpdateState.Idle
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value =
                    ready.copy(problem = (e as? UpdateFailure)?.problem ?: UpdateProblem.SESSION)
            }
        }
    }

    fun confirmationShown(current: UpdateState.Installing) {
        _state.compareAndSet(current, current.copy(confirmation = null))
    }

    fun installFailed(problem: UpdateProblem) {
        val apk =
            when (val current = _state.value) {
                is UpdateState.Ready -> current.apk
                is UpdateState.Installing -> current.apk
                else -> return
            }
        operation?.cancel()
        _state.value = UpdateState.Ready(apk, problem)
    }

    fun dismiss() {
        operation?.cancel()
        preferences.edit { remove(PENDING) }
        _state.value = UpdateState.Idle
    }
}
