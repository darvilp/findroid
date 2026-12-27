package dev.jdtech.jellyfin.film.presentation.media

import dev.jdtech.jellyfin.api.ApiSession
import dev.jdtech.jellyfin.models.CollectionType
import dev.jdtech.jellyfin.models.FindroidCollection
import dev.jdtech.jellyfin.models.FindroidImages
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryStatesTest {
    @Test
    fun switchingProfilesClearsChannelsEvenWhenTheNextRequestFails() = runTest {
        val channel =
            FindroidCollection(
                UUID.randomUUID(),
                "Kids",
                type = CollectionType.Channel,
                images = FindroidImages(),
            )
        val session = MutableStateFlow(ApiSession(1, true))
        val retry = MutableStateFlow(0)
        val secondRequest = CompletableDeferred<List<FindroidCollection>>()
        val states = mutableListOf<MediaState>()
        backgroundScope.launch {
            libraryStates(session, retry) {
                    when {
                        session.value.revision == 1L -> listOf(channel)
                        retry.value == 0 -> secondRequest.await()
                        else -> emptyList()
                    }
                }
                .toList(states)
        }
        runCurrent()
        assertEquals(listOf(channel), states.last().libraries)

        session.value = ApiSession(2, true)
        runCurrent()
        assertEquals(MediaState(isLoading = true), states.last())
        val failure = IllegalStateException("Unable to refresh")
        secondRequest.completeExceptionally(failure)
        runCurrent()
        assertTrue(states.last().libraries.isEmpty())
        assertEquals(false, states.last().isLoading)
        assertEquals(failure.message, states.last().error?.message)

        retry.value++
        runCurrent()
        assertEquals(MediaState(), states.last())
        session.value = ApiSession(3, false)
        runCurrent()
        assertTrue(states.last().libraries.isEmpty())
    }
}
