package dev.jdtech.jellyfin.film.presentation.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.api.ApiSession
import dev.jdtech.jellyfin.api.JellyfinApi
import dev.jdtech.jellyfin.database.ServerDatabaseDao
import dev.jdtech.jellyfin.film.R as FilmR
import dev.jdtech.jellyfin.models.CollectionType
import dev.jdtech.jellyfin.models.HomeItem
import dev.jdtech.jellyfin.models.HomeSection
import dev.jdtech.jellyfin.models.Server
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.models.libraryType
import dev.jdtech.jellyfin.repository.JellyfinRepository
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.utils.toView
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

@HiltViewModel
class HomeViewModel
internal constructor(
    private val dataSource: HomeDataSource,
    private val homeScope: CoroutineScope?,
) : ViewModel() {
    @Inject
    constructor(
        repository: JellyfinRepository,
        appPreferences: AppPreferences,
        database: ServerDatabaseDao,
        jellyfinApi: JellyfinApi,
    ) : this(
        dataSource = RepositoryHomeDataSource(repository, appPreferences, database, jellyfinApi),
        homeScope = null,
    )

    private val _state =
        MutableStateFlow(HomeState(sessionRevision = dataSource.session.value.revision))
    val state = _state.asStateFlow()
    private val scope = homeScope ?: viewModelScope
    private var observedSession = dataSource.session.value
    private var loadJob: Job? = null
    private var generation = 0L

    init {
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            dataSource.session.collect { synchronizeSession() }
        }
    }

    private fun synchronizeSession() {
        val session = dataSource.session.value
        if (session != observedSession) {
            observedSession = session
            generation++
            loadJob?.cancel()
            _state.value = HomeState(sessionRevision = session.revision)
        }
    }

    fun loadData() {
        refreshHome()
    }

    fun onAction(action: HomeAction) {
        when (action) {
            is HomeAction.MarkAsPlayed -> {
                refreshHome { dataSource.markAsPlayed(action.itemId) }
            }
            is HomeAction.OnRetryClick -> {
                loadData()
            }
            else -> Unit
        }
    }

    private fun refreshHome(beforeLoad: (suspend () -> Unit)? = null) {
        synchronizeSession()
        val session = observedSession
        if (!session.authenticated) return
        val requestGeneration = ++generation
        loadJob?.cancel()
        loadJob = scope.launch {
            fun isCurrent() =
                isActive && requestGeneration == generation && session == dataSource.session.value

            if (!isCurrent()) return@launch
            // A failing endpoint must not hide working rows. Recheck the session after
            // every suspension, including requests which finish despite cancellation.
            suspend fun loadSection(load: suspend (HomeState) -> HomeState) {
                if (!isCurrent()) return
                try {
                    val updated = load(_state.value)
                    if (isCurrent()) _state.value = updated
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (isCurrent()) {
                        Timber.e(e)
                        _state.value = _state.value.copy(error = _state.value.error ?: e)
                    }
                }
            }
            _state.value = _state.value.copy(isLoading = true, error = null)
            try {
                beforeLoad?.invoke()
                loadSection { it.copy(server = dataSource.loadServer() ?: it.server) }
                loadSection { it.copy(suggestionsSection = dataSource.loadSuggestions()) }
                loadSection { it.copy(resumeSection = dataSource.loadResumeItems()) }
                loadSection { it.copy(nextUpSection = dataSource.loadNextUpItems()) }
                loadSection { it.copy(views = dataSource.loadViews()) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (isCurrent()) {
                    Timber.e(e)
                    _state.value = _state.value.copy(error = e)
                }
            } finally {
                if (isCurrent()) _state.value = _state.value.copy(isLoading = false)
            }
        }
    }
}

internal interface HomeDataSource {
    val session: StateFlow<ApiSession>

    suspend fun loadServer(): Server?

    suspend fun loadSuggestions(): HomeItem.Suggestions?

    suspend fun loadResumeItems(): HomeItem.Section?

    suspend fun loadNextUpItems(): HomeItem.Section?

    suspend fun loadViews(): List<HomeItem.ViewItem>

    suspend fun markAsPlayed(itemId: UUID)
}

internal class RepositoryHomeDataSource(
    private val repository: JellyfinRepository,
    private val appPreferences: AppPreferences,
    private val database: ServerDatabaseDao,
    jellyfinApi: JellyfinApi,
) : HomeDataSource {
    override val session = jellyfinApi.session

    private val uuidSuggestions = UUID.fromString("31e47044-9b79-4bb0-99d0-0e477ed65420")
    private val uuidContinueWatching =
        UUID(4937169328197226115, -4704919157662094443) // 44845958-8326-4e83-beb4-c4f42e9eeb95
    private val uuidNextUp =
        UUID(1783371395749072194, -6164625418200444295) // 18bfced5-f237-4d42-aa72-d9d7fed19279

    private val uiTextContinueWatching = UiText.StringResource(FilmR.string.continue_watching)
    private val uiTextNextUp = UiText.StringResource(FilmR.string.next_up)

    override suspend fun markAsPlayed(itemId: UUID) {
        repository.markAsPlayed(itemId)
    }

    override suspend fun loadServer(): Server? =
        withContext(Dispatchers.Default) {
            appPreferences.getValue(appPreferences.currentServer)?.let { database.getServer(it) }
        }

    override suspend fun loadSuggestions(): HomeItem.Suggestions? =
        withContext(Dispatchers.Default) {
            if (!appPreferences.getValue(appPreferences.homeSuggestions)) return@withContext null
            repository
                .getSuggestions()
                .takeIf { it.isNotEmpty() }
                ?.let { HomeItem.Suggestions(id = uuidSuggestions, items = it) }
        }

    override suspend fun loadResumeItems(): HomeItem.Section? =
        withContext(Dispatchers.Default) {
            if (!appPreferences.getValue(appPreferences.homeContinueWatching)) {
                return@withContext null
            }
            repository
                .getResumeItems()
                .takeIf { it.isNotEmpty() }
                ?.let {
                    HomeItem.Section(
                        HomeSection(uuidContinueWatching, uiTextContinueWatching, it),
                    )
                }
        }

    override suspend fun loadNextUpItems(): HomeItem.Section? =
        withContext(Dispatchers.Default) {
            if (!appPreferences.getValue(appPreferences.homeNextUp)) return@withContext null
            repository
                .getNextUp()
                .takeIf { it.isNotEmpty() }
                ?.let { HomeItem.Section(HomeSection(uuidNextUp, uiTextNextUp, it)) }
        }

    override suspend fun loadViews(): List<HomeItem.ViewItem> =
        withContext(Dispatchers.Default) {
            if (appPreferences.getValue(appPreferences.homeLatest)) {
                repository
                    .getUserViews()
                    .filter { it.libraryType in CollectionType.supported }
                    .mapNotNull { view ->
                        val latest =
                            try {
                                repository.getLatestMedia(view.id)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                // Some channels support browsing but have no Latest endpoint.
                                if (view.libraryType != CollectionType.Channel) throw e
                                Timber.w(e, "Unable to load latest channel items")
                                return@mapNotNull null
                            }
                        if (latest.isEmpty()) null else HomeItem.ViewItem(view.toView(latest))
                    }
            } else {
                emptyList()
            }
        }
}
