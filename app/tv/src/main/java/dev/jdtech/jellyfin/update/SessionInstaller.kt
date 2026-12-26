package dev.jdtech.jellyfin.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn

internal fun installProblem(status: Int) =
    when (status) {
        PackageInstaller.STATUS_FAILURE_ABORTED -> UpdateProblem.CANCELLED
        PackageInstaller.STATUS_FAILURE_BLOCKED -> UpdateProblem.BLOCKED
        PackageInstaller.STATUS_FAILURE_CONFLICT -> UpdateProblem.CONFLICT
        PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> UpdateProblem.INCOMPATIBLE
        PackageInstaller.STATUS_FAILURE_INVALID -> UpdateProblem.INVALID
        PackageInstaller.STATUS_FAILURE_STORAGE -> UpdateProblem.STORAGE
        else -> UpdateProblem.SESSION
    }

/** Stream the verified APK directly to Android on TVs without a working APK viewer. */
internal fun installSession(context: Context, apk: File): Flow<Intent> = callbackFlow {
    val installer = context.packageManager.packageInstaller
    val params =
        PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apk.length())
            if (Build.VERSION.SDK_INT >= 31) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
            }
        }
    val id = installer.createSession(params)
    val action = "${context.packageName}.INSTALL_STATUS.$id"
    val receiver =
        object : BroadcastReceiver() {
            override fun onReceive(context: Context, result: Intent) {
                if (
                    result.action != action ||
                        result.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1) != id
                )
                    return
                when (
                    val status =
                        result.getIntExtra(
                            PackageInstaller.EXTRA_STATUS,
                            PackageInstaller.STATUS_FAILURE,
                        )
                ) {
                    PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                        val prompt =
                            IntentCompat.getParcelableExtra(
                                result,
                                Intent.EXTRA_INTENT,
                                Intent::class.java,
                            )
                        if (prompt == null) close(UpdateFailure(UpdateProblem.SESSION))
                        else trySend(prompt)
                    }
                    PackageInstaller.STATUS_SUCCESS -> close()
                    else -> close(UpdateFailure(installProblem(status)))
                }
            }
        }
    var callback: PendingIntent? = null
    var registered = false
    try {
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(action),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        registered = true
        // Android fills in the status and confirmation intent. Keep this mutable callback
        // scoped to our package, non-exported receiver and this one session.
        val flags = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        callback =
            PendingIntent.getBroadcast(
                context,
                id,
                Intent(action).setPackage(context.packageName),
                flags,
            )
        installer.openSession(id).use { session ->
            session.openWrite("base.apk", 0, apk.length()).use { output ->
                apk.inputStream().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                    }
                }
                session.fsync(output)
            }
            ensureActive()
            session.commit(callback.intentSender)
        }
        awaitClose()
    } finally {
        if (registered) context.unregisterReceiver(receiver)
        callback?.cancel()
        // On success Android already removed the session. Clean up interrupted writes too.
        runCatching { installer.abandonSession(id) }
    }
}
    .flowOn(Dispatchers.IO)
