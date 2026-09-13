package dev.jdtech.jellyfin.viewmodels

import android.content.SharedPreferences
import dev.jdtech.jellyfin.database.ServerDatabaseDao
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import java.lang.reflect.Proxy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModelTest {
    @Test
    fun `fresh startup defaults picker off`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        try {
            val viewModel = MainViewModel(preferences { null }, emptyDatabase())
            assertFalse(viewModel.state.value.isLoading)
            assertFalse(viewModel.state.value.showUserPickerOnStartup)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `retained launch keeps preference snapshot while restarted task rereads it`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        try {
            var pickerEnabled = true
            val preferences = preferences { pickerEnabled }
            val retained = MainViewModel(preferences, emptyDatabase())
            assertTrue(retained.state.value.showUserPickerOnStartup)

            pickerEnabled = false
            assertTrue(retained.state.value.showUserPickerOnStartup)
            val restarted = MainViewModel(preferences, emptyDatabase())
            assertFalse(restarted.state.value.showUserPickerOnStartup)
        } finally {
            Dispatchers.resetMain()
        }
    }

    private fun preferences(picker: () -> Boolean?): AppPreferences =
        AppPreferences(
            Proxy.newProxyInstance(
                SharedPreferences::class.java.classLoader,
                arrayOf(SharedPreferences::class.java),
            ) { _, method, arguments ->
                when (method.name) {
                    "getBoolean" ->
                        if (arguments!![0] == "pref_show_user_picker_on_startup") {
                            picker() ?: arguments[1]
                        } else arguments[1]
                    "getString" -> arguments!![1]
                    else -> error("Unexpected preference call: ${method.name}")
                }
            } as SharedPreferences
        )

    private fun emptyDatabase(): ServerDatabaseDao =
        Proxy.newProxyInstance(
            ServerDatabaseDao::class.java.classLoader,
            arrayOf(ServerDatabaseDao::class.java),
        ) { _, method, _ ->
            when (method.name) {
                "getServersCount" -> 0
                else -> error("Unexpected database call: ${method.name}")
            }
        } as ServerDatabaseDao
}
