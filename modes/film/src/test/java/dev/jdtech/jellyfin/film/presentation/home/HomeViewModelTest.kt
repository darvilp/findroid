package dev.jdtech.jellyfin.film.presentation.home

import dev.jdtech.jellyfin.api.ApiSession
import dev.jdtech.jellyfin.core.presentation.dummy.dummyHomeSection
import dev.jdtech.jellyfin.core.presentation.dummy.dummyHomeSuggestions
import dev.jdtech.jellyfin.core.presentation.dummy.dummyHomeView
import dev.jdtech.jellyfin.models.HomeItem
import dev.jdtech.jellyfin.models.Server
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTest {
    @Test
    fun `session revision follows cleared and refreshed content`() = runTest {
        val source = object : TestHomeDataSource() {}
        val viewModel = HomeViewModel(source, backgroundScope)
        source.session.value = ApiSession(2, true)
        runCurrent()
        assertEquals(2L, viewModel.state.value.sessionRevision)
        viewModel.loadData()
        runCurrent()
        assertEquals(2L, viewModel.state.value.sessionRevision)
        viewModel.loadData()
        runCurrent()
        assertEquals(2L, viewModel.state.value.sessionRevision)
    }

    @Test
    fun `session change clears previous content without a refresh`() = runTest {
        val source =
            object : TestHomeDataSource() {
                override suspend fun loadSuggestions() = dummyHomeSuggestions

                override suspend fun loadResumeItems() = dummyHomeSection

                override suspend fun loadNextUpItems() = dummyHomeSection

                override suspend fun loadViews() = listOf(dummyHomeView)
            }
        val viewModel = HomeViewModel(source, backgroundScope)
        viewModel.loadData()
        runCurrent()
        assertEquals(dummyHomeSection, viewModel.state.value.resumeSection)

        source.session.value = ApiSession(1, false)
        runCurrent()

        assertEquals(HomeState(sessionRevision = 1), viewModel.state.value)
    }

    @Test
    fun `returning to account A does not revive its old request`() = runTest {
        val oldRequest = CompletableDeferred<Unit>()
        var loads = 0
        val source =
            object : TestHomeDataSource() {
                override suspend fun loadSuggestions(): HomeItem.Suggestions? {
                    if (++loads == 1) {
                        withContext(NonCancellable) { oldRequest.await() }
                        return dummyHomeSuggestions
                    }
                    return null
                }
            }
        val viewModel = HomeViewModel(source, backgroundScope)
        viewModel.loadData()
        runCurrent()
        // Deliberately do not run the collector between B and the new A session.
        source.session.value = ApiSession(2, true)
        source.session.value = ApiSession(4, true)
        viewModel.loadData()
        runCurrent()
        oldRequest.complete(Unit)
        runCurrent()
        assertEquals(HomeState(sessionRevision = 4), viewModel.state.value)
    }

    @Test
    fun `obsolete failure and finally cannot modify a new sessions loading state`() = runTest {
        val oldRequest = CompletableDeferred<Unit>()
        val newRequest = CompletableDeferred<Unit>()
        var loads = 0
        val source =
            object : TestHomeDataSource() {
                override suspend fun loadSuggestions(): HomeItem.Suggestions? {
                    if (++loads == 1) {
                        withContext(NonCancellable) { oldRequest.await() }
                        throw IllegalStateException("obsolete failure")
                    }
                    newRequest.await()
                    return dummyHomeSuggestions
                }
            }
        val viewModel = HomeViewModel(source, backgroundScope)
        viewModel.loadData()
        runCurrent()
        source.session.value = ApiSession(2, true)
        viewModel.loadData()
        runCurrent()
        oldRequest.complete(Unit)
        runCurrent()
        assertEquals(HomeState(isLoading = true, sessionRevision = 2), viewModel.state.value)
        newRequest.complete(Unit)
        runCurrent()
        assertEquals(
            HomeState(suggestionsSection = dummyHomeSuggestions, sessionRevision = 2),
            viewModel.state.value,
        )
    }

    @Test
    fun `new session failure cannot retain previous account content`() = runTest {
        val failure = IllegalStateException("new account failed")
        var fail = false
        val source =
            object : TestHomeDataSource() {
                override suspend fun loadResumeItems() =
                    if (fail) throw failure else dummyHomeSection
            }
        val viewModel = HomeViewModel(source, backgroundScope)
        viewModel.loadData()
        runCurrent()
        source.session.value = ApiSession(2, true)
        fail = true
        viewModel.loadData()
        runCurrent()
        assertEquals(HomeState(error = failure, sessionRevision = 2), viewModel.state.value)
    }

    @Test
    fun `transitioning session does not issue home requests`() = runTest {
        var loads = 0
        val source =
            object : TestHomeDataSource() {
                override suspend fun loadServer(): Server? {
                    loads++
                    return null
                }
            }
        source.session.value = ApiSession(1, false)
        val viewModel = HomeViewModel(source, backgroundScope)
        viewModel.loadData()
        runCurrent()
        assertEquals(0, loads)
        assertEquals(HomeState(sessionRevision = 1), viewModel.state.value)
    }

    @Test
    fun `late obsolete refresh cannot replace newer home content`() = runTest {
        val delayed = CompletableDeferred<Unit>()
        var loads = 0
        val viewModel =
            HomeViewModel(
                object : TestHomeDataSource() {
                    override suspend fun loadResumeItems(): HomeItem.Section? {
                        if (++loads == 1) {
                            withContext(NonCancellable) { delayed.await() }
                            return dummyHomeSection
                        }
                        return null
                    }
                },
                backgroundScope,
            )
        viewModel.loadData()
        runCurrent()
        viewModel.loadData()
        runCurrent()
        delayed.complete(Unit)
        runCurrent()
        assertEquals(HomeState(), viewModel.state.value)
    }

    @Test
    fun `unavailable suggestions do not hide continue watching`() = runTest {
        val failure = IllegalStateException("offline suggestions")
        val viewModel =
            HomeViewModel(
                dataSource =
                    object : TestHomeDataSource() {
                        override suspend fun loadSuggestions(): Nothing = throw failure

                        override suspend fun loadResumeItems() = dummyHomeSection

                        override suspend fun markAsPlayed(itemId: UUID) = Unit
                    },
                homeScope = backgroundScope,
            )
        viewModel.loadData()
        runCurrent()
        assertEquals(
            HomeState(resumeSection = dummyHomeSection, error = failure),
            viewModel.state.value,
        )
    }

    @Test
    fun `marking a home item played refreshes home after the mutation`() = runTest {
        val itemId = UUID.fromString("7d6f28be-2ffc-42a1-80d7-f354dbbbdb5c")
        val events = mutableListOf<String>()
        val viewModel =
            HomeViewModel(
                dataSource =
                    object : TestHomeDataSource() {
                        override suspend fun loadServer() = null.also { events += "load" }

                        override suspend fun markAsPlayed(itemId: UUID) {
                            events += "mark:$itemId"
                        }
                    },
                homeScope = backgroundScope,
            )

        viewModel.loadData()
        runCurrent()
        viewModel.onAction(HomeAction.MarkAsPlayed(itemId))
        runCurrent()

        assertEquals(listOf("load", "mark:$itemId", "load"), events)
    }

    @Test
    fun `marking a home item played publishes refreshed home content`() = runTest {
        val initialState = HomeState(resumeSection = dummyHomeSection)
        val refreshedState = HomeState(nextUpSection = dummyHomeSection)
        var loadCount = 0
        val viewModel =
            HomeViewModel(
                dataSource =
                    object : TestHomeDataSource() {
                        override suspend fun loadResumeItems() =
                            if (++loadCount == 1) initialState.resumeSection else null

                        override suspend fun loadNextUpItems() =
                            if (loadCount == 1) null else refreshedState.nextUpSection

                        override suspend fun markAsPlayed(itemId: UUID) = Unit
                    },
                homeScope = backgroundScope,
            )

        viewModel.loadData()
        runCurrent()
        viewModel.onAction(HomeAction.MarkAsPlayed(UUID.randomUUID()))
        runCurrent()

        assertEquals(refreshedState, viewModel.state.value)
    }

    @Test
    fun `mark played failure retains home content and exposes the error`() = runTest {
        val initialState = HomeState(resumeSection = dummyHomeSection)
        val failure = IllegalStateException("refresh failed")
        var failRefresh = false
        val viewModel =
            HomeViewModel(
                dataSource =
                    object : TestHomeDataSource() {
                        override suspend fun loadResumeItems() = initialState.resumeSection

                        override suspend fun loadNextUpItems() =
                            if (failRefresh) throw failure else null

                        override suspend fun markAsPlayed(itemId: UUID) {
                            failRefresh = true
                        }
                    },
                homeScope = backgroundScope,
            )

        viewModel.loadData()
        runCurrent()
        viewModel.onAction(HomeAction.MarkAsPlayed(UUID.randomUUID()))
        runCurrent()

        assertEquals(initialState.copy(error = failure), viewModel.state.value)
    }
}

private abstract class TestHomeDataSource : HomeDataSource {
    override val session = MutableStateFlow(ApiSession(0, true))

    override suspend fun markAsPlayed(itemId: UUID) = Unit

    override suspend fun loadServer(): Server? = null

    override suspend fun loadSuggestions(): HomeItem.Suggestions? = null

    override suspend fun loadResumeItems(): HomeItem.Section? = null

    override suspend fun loadNextUpItems(): HomeItem.Section? = null

    override suspend fun loadViews() = emptyList<HomeItem.ViewItem>()
}
