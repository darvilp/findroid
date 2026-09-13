package dev.jdtech.jellyfin.api

import java.util.UUID
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ApiSessionControllerTest {
    @Test
    fun `queued user update preserves address changed on Main before completion`() = runTest {
        val main = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(main)
        try {
            var applied = Triple<String?, String?, UUID?>(null, null, null)
            val controller = ApiSessionController { base, token, user ->
                applied = Triple(base, token, user)
            }
            controller.initialize("https://old.invalid", "old-token", UUID(0, 1))
            backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
                controller.updateUser("new-token", UUID(0, 2))
            }
            // The completion is queued on Main while a Main event changes the address.
            launch(Dispatchers.Main.immediate, start = CoroutineStart.UNDISPATCHED) {
                controller.updateAddress("https://new.invalid")
            }
            assertEquals("https://new.invalid", applied.first)
            runCurrent()
            assertEquals(Triple("https://new.invalid", "new-token", UUID(0, 2)), applied)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `explicit unauthenticated server selection clears user and token`() = runTest {
        val main = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(main)
        try {
            var applied = Triple<String?, String?, UUID?>(null, null, null)
            val controller = ApiSessionController { base, token, user ->
                applied = Triple(base, token, user)
            }
            controller.initialize("https://old.invalid", "old-token", UUID(0, 1))
            launch { controller.updateServer("https://new.invalid", null, null) }
            runCurrent()
            assertEquals(Triple("https://new.invalid", null, null), applied)
            assertFalse(controller.session.value.authenticated)
        } finally {
            Dispatchers.resetMain()
        }
    }
}
