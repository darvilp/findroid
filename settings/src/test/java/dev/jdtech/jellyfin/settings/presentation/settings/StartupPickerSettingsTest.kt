package dev.jdtech.jellyfin.settings.presentation.settings

import android.content.SharedPreferences
import dev.jdtech.jellyfin.settings.R
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.settings.domain.MpvSynchronizationConfigStorage
import dev.jdtech.jellyfin.settings.domain.MpvSynchronizationConfigStore
import dev.jdtech.jellyfin.settings.presentation.enums.DeviceType
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceSwitch
import java.lang.reflect.Proxy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class StartupPickerSettingsTest {
    @Test
    fun `TV offers startup picker on by default and phone does not offer it`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        try {
            val preferences = AppPreferences(memoryPreferences())
            val viewModel = settingsViewModel(preferences)
            val tvPicker = picker(viewModel, DeviceType.TV)
            assertNotNull("TV startup picker setting", tvPicker)
            assertEquals(true, tvPicker!!.value)
            assertEquals(R.string.startup_sign_in_summary, tvPicker.descriptionStringRes)
            assertNull(picker(viewModel, DeviceType.PHONE))
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `startup preference survives server changes and new settings instances`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        try {
            val storage = memoryPreferences()
            val preferences = AppPreferences(storage)
            val viewModel = settingsViewModel(preferences)
            val tvPicker = picker(viewModel, DeviceType.TV)
            assertNotNull("TV startup picker setting", tvPicker)
            preferences.setValue(tvPicker!!.backendPreference, true)
            preferences.setValue(preferences.currentServer, "synthetic-second-server")

            val reopened = settingsViewModel(AppPreferences(storage))
            assertEquals(true, picker(reopened, DeviceType.TV)!!.value)
            preferences.setValue(tvPicker.backendPreference, false)
            assertFalse(picker(settingsViewModel(AppPreferences(storage)), DeviceType.TV)!!.value)
            assertEquals("synthetic-second-server", preferences.getValue(preferences.currentServer))
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun subtitlesAreOptInAndRememberedOnBothDevices() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        try {
            for (device in listOf(DeviceType.TV, DeviceType.PHONE)) {
                val storage = memoryPreferences()
                val preferences = AppPreferences(storage)
                val viewModel = settingsViewModel(preferences)
                viewModel.loadPreferences(listOf(R.string.settings_category_language), device)
                val option =
                    viewModel.state.value.preferenceGroups
                        .flatMap { it.preferences }
                        .filterIsInstance<PreferenceSwitch>()
                        .single { it.backendPreference.backendName == "pref_always_show_subtitles" }
                assertFalse(option.value)
                preferences.setValue(option.backendPreference, true)
                val reopened = AppPreferences(storage)
                assertEquals(true, reopened.getValue(reopened.alwaysShowSubtitles))
            }
        } finally {
            Dispatchers.resetMain()
        }
    }

    private fun picker(viewModel: SettingsViewModel, deviceType: DeviceType): PreferenceSwitch? {
        viewModel.loadPreferences(listOf(R.string.settings_category_interface), deviceType)
        return viewModel.state.value.preferenceGroups
            .flatMap { it.preferences }
            .filterIsInstance<PreferenceSwitch>()
            .find { it.backendPreference.backendName == "pref_show_user_picker_on_startup" }
    }

    private fun settingsViewModel(preferences: AppPreferences) =
        SettingsViewModel(
            preferences,
            MpvSynchronizationConfigStore(
                object : MpvSynchronizationConfigStorage {
                    override fun readText(): String =
                        error("Startup settings must not read mpv config")

                    override fun writeText(text: String) =
                        error("Startup settings must not write mpv config")
                },
            ),
        )

    private fun memoryPreferences(): SharedPreferences {
        val values = mutableMapOf<String, Any?>()
        val editor =
            Proxy.newProxyInstance(
                SharedPreferences.Editor::class.java.classLoader,
                arrayOf(SharedPreferences.Editor::class.java),
            ) { proxy, method, arguments ->
                when (method.name) {
                    "putBoolean",
                    "putString" -> {
                        values[arguments!![0] as String] = arguments[1]
                        proxy
                    }
                    "apply" -> null
                    else -> error("Unexpected editor call: ${method.name}")
                }
            } as SharedPreferences.Editor
        return Proxy.newProxyInstance(
            SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java),
        ) { _, method, arguments ->
            when (method.name) {
                "getBoolean",
                "getString" -> values[arguments!![0]] ?: arguments[1]
                "edit" -> editor
                else -> error("Unexpected preferences call: ${method.name}")
            }
        } as SharedPreferences
    }
}
