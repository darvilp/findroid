package dev.jdtech.jellyfin.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import dev.jdtech.jellyfin.BuildConfig
import dev.jdtech.jellyfin.R
import java.io.File

@Composable
internal fun UpdateSettings(model: TvUpdateViewModel) {
    val automatic by model.automatic.collectAsStateWithLifecycle()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            stringResource(R.string.tv_updates_version, BuildConfig.VERSION_NAME),
            style = MaterialTheme.typography.titleMedium,
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(onClick = { model.check(manual = true) }) {
                Text(stringResource(R.string.tv_updates_check))
            }
            Button(onClick = model::toggleAutomatic) {
                Text(
                    stringResource(R.string.tv_updates_automatic) +
                        " · " +
                        stringResource(
                            if (automatic) R.string.tv_updates_on else R.string.tv_updates_off,
                        ),
                )
            }
        }
    }
}

@Composable
internal fun UpdateDialog(model: TvUpdateViewModel) {
    val state by model.state.collectAsStateWithLifecycle()
    val current = state
    if (current == UpdateState.Idle) return
    val context = LocalContext.current
    Dialog(onDismissRequest = model::dismiss) {
        val focus = remember { FocusRequester() }
        val downloading = current is UpdateState.Downloading
        val ready = current is UpdateState.Ready
        var allowed by remember { mutableStateOf(false) }
        LifecycleResumeEffect(ready) {
            allowed = ready && context.packageManager.canRequestPackageInstalls()
            onPauseOrDispose {}
        }
        LaunchedEffect(current::class) { focus.requestFocus() }
        Surface(shape = MaterialTheme.shapes.medium) {
            Column(
                modifier = Modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                val message =
                    when (current) {
                        is UpdateState.Available ->
                            stringResource(R.string.tv_updates_available, current.release.name)
                        UpdateState.Checking -> stringResource(R.string.tv_updates_checking)
                        UpdateState.Current -> stringResource(R.string.tv_updates_current)
                        is UpdateState.Downloading ->
                            if (current.percent < 100)
                                stringResource(R.string.tv_updates_downloading, current.percent)
                            else stringResource(R.string.tv_updates_verify)
                        is UpdateState.Ready ->
                            stringResource(
                                if (allowed) R.string.tv_updates_ready
                                else R.string.tv_updates_permission,
                            )
                        UpdateState.CheckFailed -> stringResource(R.string.tv_updates_check_failed)
                        UpdateState.DownloadFailed ->
                            stringResource(R.string.tv_updates_download_failed)
                        UpdateState.InstallerUnavailable ->
                            stringResource(R.string.tv_updates_unavailable)
                        UpdateState.Idle -> return@Column
                    }
                Text(message, style = MaterialTheme.typography.titleMedium)
                if (current is UpdateState.Available && current.release.notes.isNotBlank()) {
                    ReleaseNotes(current.release.notes)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    when (current) {
                        is UpdateState.Available ->
                            Button(
                                onClick = { model.download(current.release) },
                                modifier = Modifier.focusRequester(focus),
                            ) {
                                Text(
                                    stringResource(
                                        R.string.tv_updates_download,
                                        (current.release.size + 999999L) / 1000000L,
                                    ),
                                )
                            }
                        is UpdateState.Ready ->
                            Button(
                                onClick = {
                                    try {
                                        if (allowed) {
                                            context.startActivity(
                                                installIntent(context, current.apk),
                                            )
                                            model.dismiss()
                                        } else {
                                            context.startActivity(
                                                Intent(
                                                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                                    Uri.fromParts(
                                                        "package",
                                                        context.packageName,
                                                        null,
                                                    ),
                                                ),
                                            )
                                        }
                                    } catch (_: RuntimeException) {
                                        model.installerUnavailable()
                                    }
                                },
                                modifier = Modifier.focusRequester(focus),
                            ) {
                                Text(
                                    stringResource(
                                        if (allowed) R.string.tv_updates_install
                                        else R.string.tv_updates_permission_button,
                                    ),
                                )
                            }
                        else -> Unit
                    }
                    Button(
                        onClick = model::dismiss,
                        modifier =
                            if (current is UpdateState.Available || ready) Modifier
                            else Modifier.focusRequester(focus),
                    ) {
                        val label =
                            when {
                                current is UpdateState.Available || ready ->
                                    R.string.tv_updates_later
                                downloading || current == UpdateState.Checking ->
                                    android.R.string.cancel
                                else -> android.R.string.ok
                            }
                        Text(stringResource(label))
                    }
                }
            }
        }
    }
}

@Composable
private fun ReleaseNotes(notes: String) {
    val scroll = rememberScrollState()
    Text(
        notes,
        style = MaterialTheme.typography.bodyMedium,
        modifier =
            Modifier.heightIn(max = 160.dp)
                .verticalScroll(scroll)
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (event.key) {
                        Key.DirectionUp -> scroll.dispatchRawDelta(-90f) != 0f
                        Key.DirectionDown -> scroll.dispatchRawDelta(90f) != 0f
                        else -> false
                    }
                }
                .focusable(),
    )
}

private fun installIntent(context: Context, apk: File): Intent {
    require(apk.isFile)
    val uri = FileProvider.getUriForFile(context, context.packageName + ".updates", apk)
    return Intent(Intent.ACTION_VIEW)
        .setDataAndType(uri, "application/vnd.android.package-archive")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
}
