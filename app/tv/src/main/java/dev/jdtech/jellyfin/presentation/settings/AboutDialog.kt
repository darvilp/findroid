package dev.jdtech.jellyfin.presentation.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import dev.jdtech.jellyfin.BuildConfig
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.settings.R as SettingsR

@Composable
internal fun AboutDialog(onDismissRequest: () -> Unit) {
    val closeFocusRequester = remember { FocusRequester() }

    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(modifier = Modifier.widthIn(max = 640.dp), shape = RoundedCornerShape(12.dp)) {
            Column(
                modifier = Modifier.padding(MaterialTheme.spacings.medium),
                verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
            ) {
                Text(
                    stringResource(SettingsR.string.about),
                    style = MaterialTheme.typography.headlineMedium,
                )
                Text(
                    stringResource(CoreR.string.app_name),
                    style = MaterialTheme.typography.titleLarge,
                )
                Text("${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                Text(stringResource(CoreR.string.app_description))
                Text("GNU General Public License v3.0")
                Text("Findroid TV · github.com/darvilp/findroid")
                Text("Findroid · github.com/jarnedemeulemeester/findroid")
                Button(
                    onClick = onDismissRequest,
                    modifier = Modifier.focusRequester(closeFocusRequester),
                ) {
                    Text(stringResource(CoreR.string.close))
                }
            }
        }
        LaunchedEffect(Unit) { closeFocusRequester.requestFocus() }
    }
}
