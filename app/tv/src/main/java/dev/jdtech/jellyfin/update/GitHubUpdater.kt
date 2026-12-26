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
import kotlinx.serialization.Serializable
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
    updateStep(UpdateProblem.SAVE) {
        target.outputStream().buffered().use { output ->
            while (true) {
                val count = updateStep(UpdateProblem.DOWNLOAD) { input.read(buffer) }
                if (count == -1) break
                total += count
                if (total > release.size) throw UpdateFailure(UpdateProblem.SIZE)
                digest.update(buffer, 0, count)
                output.write(buffer, 0, count)
                progress((100 * total / release.size).toInt())
            }
        }
    }
    if (total != release.size) throw UpdateFailure(UpdateProblem.SIZE)
    if (digest.digest().toHexString() != release.sha256) throw UpdateFailure(UpdateProblem.CHECKSUM)
}

// Android can kill the app when "Install unknown apps" changes. A cache entry
// is only a hint. Check its bytes and identity again before enabling either installer.
@Serializable
internal data class PendingUpdate(
    val installed: String,
    val name: String,
    val fileName: String,
    val size: Long,
    val sha256: String,
) {
    fun verifiedFile(directory: File): File {
        if (
            !fileName.startsWith("findroid-") ||
                !fileName.endsWith(".apk") ||
                File(fileName).name != fileName
        )
            throw UpdateFailure(UpdateProblem.CACHE)
        val file = File(directory, fileName)
        if (!file.isFile) throw UpdateFailure(UpdateProblem.CACHE)
        if (size !in 1..MAX_APK_BYTES || file.length() != size)
            throw UpdateFailure(UpdateProblem.SIZE)
        val digest = MessageDigest.getInstance("SHA-256")
        updateStep(UpdateProblem.CACHE) {
            file.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count == -1) break
                    digest.update(buffer, 0, count)
                }
            }
        }
        if (digest.digest().toHexString() != sha256) {
            file.delete()
            throw UpdateFailure(UpdateProblem.CHECKSUM)
        }
        return file
    }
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

internal fun upgradeProblem(
    installed: ApkIdentity,
    candidate: ApkIdentity,
    expectedName: String,
): UpdateProblem? =
    when {
        installed.packageName != TV_PACKAGE || candidate.packageName != installed.packageName ->
            UpdateProblem.PACKAGE
        candidate.name != expectedName -> UpdateProblem.VERSION
        candidate.code <= installed.code -> UpdateProblem.NOT_NEWER
        installed.signers.isEmpty() -> UpdateProblem.INSTALLED
        candidate.signers.isEmpty() -> UpdateProblem.CERTIFICATE
        installed.signers != candidate.signers -> UpdateProblem.SIGNER
        else -> null
    }

// Some framework builds only collect archive certificates with GET_SIGNATURES.
// Always compare the full set of current signers from SigningInfo, never legacy signatures.
@Suppress("DEPRECATION")
internal const val ARCHIVE_FLAGS =
    PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES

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

    private val directory
        get() = File(context.cacheDir, "tv-updates")

    suspend fun restore(pending: PendingUpdate): File =
        withContext(Dispatchers.IO) {
            val file = pending.verifiedFile(directory)
            verifyIdentity(file, pending.name)
            file
        }

    @Suppress("DEPRECATION")
    private fun verifyIdentity(file: File, name: String) {
        val pm = context.packageManager
        val installed =
            updateStep(UpdateProblem.INSTALLED) {
                pm.getPackageInfo(
                        context.packageName,
                        PackageManager.GET_SIGNING_CERTIFICATES,
                    )
                    .identity()
            }
        val archive =
            updateStep(UpdateProblem.ARCHIVE) {
                requireNotNull(pm.getPackageArchiveInfo(file.path, ARCHIVE_FLAGS)).identity()
            }
        upgradeProblem(installed, archive, name)?.let { throw UpdateFailure(it) }
    }

    suspend fun download(release: TvRelease, progress: (Int) -> Unit): File =
        withContext(Dispatchers.IO) {
            val file =
                updateStep(UpdateProblem.SAVE) {
                    check(directory.mkdirs() || directory.isDirectory)
                    directory.listFiles()?.forEach { it.delete() }
                    File.createTempFile("findroid-", ".apk", directory)
                }
            try {
                updateStep(UpdateProblem.DOWNLOAD) {
                    fetch(release.url) { copyVerifiedApk(it, file, release, progress) }
                }
                verifyIdentity(file, release.name)
                file
            } catch (e: Exception) {
                file.delete()
                throw e
            }
        }
}
