package dev.jdtech.jellyfin

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.AndroidEntryPoint
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val viewModel: TvStartupViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val freshLaunch = lastNonConfigurationInstance == null

        setContent {
            val state by viewModel.state.collectAsStateWithLifecycle()

            FindroidTheme {
                state?.let { setup ->
                    NavigationRoot(
                        setup = setup,
                        freshLaunch = freshLaunch,
                        showUserPickerOnStartup = viewModel.showUserPickerOnStartup,
                    )
                }
            }
        }
    }
}
