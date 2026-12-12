package dev.jdtech.jellyfin.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.FileProvider
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

class UpdateFileProvider : FileProvider()

internal fun copyVerifiedApk(
    input: InputStream,
    target: File,
    release: TvRelease,
    progress: (Int) -> Unit,
) {
    val digest = MessageDigest.getInstance("SHA-256")
    var total = 0L
    val buffer = ByteArray(64 * 1024)
    target.outputStream().buffered().use { output ->
        while (true) {
            val count = input.read(buffer)
            if (count == -1) break
            total += count
            require(total <= release.size)
            digest.update(buffer, 0, count)
            output.write(buffer, 0, count)
            progress((100 * total / release.size).toInt())
        }
    }
    require(total == release.size && digest.digest().toHexString() == release.sha256)
}

internal data class ApkIdentity(
    val packageName: String,
    val name: String?,
    val code: Long,
    val signers: Set<String>,
)

private fun PackageInfo.identity() =
    ApkIdentity(
        packageName,
        versionName,
        longVersionCode,
        signingInfo?.apkContentsSigners.orEmpty().map { it.toCharsString() }.toSet(),
    )

internal fun validUpgrade(installed: ApkIdentity, candidate: ApkIdentity, expectedName: String) =
    installed.packageName == TV_PACKAGE &&
        candidate.packageName == installed.packageName &&
        candidate.name == expectedName &&
        candidate.code > installed.code &&
        installed.signers.isNotEmpty() &&
        installed.signers == candidate.signers

/** Isolated from Jellyfin credentials, cookies and user-configured server connections. */
internal class GitHubUpdater(private val context: Context) {
    private val client by lazy {
        OkHttpClient.Builder()
            .followSslRedirects(false)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    private suspend fun <T> fetch(url: String, read: (InputStream) -> T): T =
        withContext(Dispatchers.IO) {
            suspendCancellableCoroutine { continuation ->
                val call =
                    client.newCall(
                        Request.Builder().url(url).header("User-Agent", "Findroid-TV").build(),
                    )
                continuation.invokeOnCancellation { call.cancel() }
                try {
                    val result =
                        call.execute().use { response ->
                            check(response.isSuccessful)
                            read(response.body.byteStream())
                        }
                    continuation.resume(result)
                } catch (e: Exception) {
                    continuation.resumeWithException(e)
                }
            }
        }

    suspend fun checkForUpdate(installedName: String): TvRelease? =
        fetch("https://api.github.com/repos/$REPOSITORY/releases?per_page=30") { input ->
            val reader = input.bufferedReader()
            val body = StringBuilder()
            val buffer = CharArray(8192)
            while (true) {
                val n = reader.read(buffer)
                if (n < 0) break
                require(body.length + n <= 2_000_000)
                body.append(buffer, 0, n)
            }
            findTvUpdate(body.toString(), installedName, Build.SUPPORTED_ABIS.toList())
        }

    @Suppress("DEPRECATION")
    suspend fun download(release: TvRelease, progress: (Int) -> Unit): File =
        withContext(Dispatchers.IO) {
            val directory = File(context.cacheDir, "tv-updates")
            check(directory.mkdirs() || directory.isDirectory)
            directory.listFiles()?.forEach { it.delete() }
            val file = File.createTempFile("findroid-", ".apk", directory)
            try {
                fetch(release.url) { copyVerifiedApk(it, file, release, progress) }
                val pm = context.packageManager
                val flags = PackageManager.GET_SIGNING_CERTIFICATES
                val installed = pm.getPackageInfo(context.packageName, flags).identity()
                // Android 9 only collects APK certificates when GET_SIGNATURES is also set.
                // Always compare the current signers reported by SigningInfo.
                val archiveFlags =
                    if (Build.VERSION.SDK_INT == Build.VERSION_CODES.P)
                        flags or PackageManager.GET_SIGNATURES
                    else flags
                val archive =
                    requireNotNull(pm.getPackageArchiveInfo(file.path, archiveFlags)).identity()
                require(validUpgrade(installed, archive, release.name))
                file
            } catch (e: Exception) {
                file.delete()
                throw e
            }
        }
}
