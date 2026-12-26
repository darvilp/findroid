package dev.jdtech.jellyfin.update

import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class TvReleaseTest {
    private val bytes = "test apk".toByteArray()
    private val digest = MessageDigest.getInstance("SHA-256").digest(bytes).toHexString()
    private val installed = "1.2.1-atv.5"
    private val abis = listOf("arm64-v8a", "armeabi-v7a")

    private fun release(
        name: String = "1.2.1-atv.6",
        draft: Boolean = false,
        preview: Boolean = false,
        architectures: List<String> = abis + "universal",
    ): String {
        val assets =
            architectures.joinToString(",") {
                """{"name":"findroid-tv-$name-$it.apk","size":${bytes.size},"digest":"sha256:$digest","browser_download_url":"https://example.invalid/test"}"""
            }
        return """{"tag_name":"v$name","draft":$draft,"prerelease":$preview,"body":"## Changes\n- Fix\n## Release certificate","assets":[$assets]}"""
    }

    private fun check(vararg releases: String) =
        findTvUpdate(releases.joinToString(",", "[", "]"), installed, abis)

    @Test
    fun ignoresUnpublishedUnrelatedAndOlderReleases() {
        assertNull(
            check(
                release(preview = true),
                release(draft = true),
                release(installed),
                release("1.1.0-atv.99"),
                release("1.3.0"),
                release("1.3.0-atv.5-rc1"),
                release("1.2.1-atv.99999999999"),
            ),
        )
    }

    @Test
    fun choosesNumericNewestAcrossUpstreamBumpsAndTvRevisions() {
        assertEquals("1.2.1-atv.10", check(release("1.2.1-atv.9"), release("1.2.1-atv.10"))!!.name)
        assertEquals("1.10.0-atv.1", check(release("1.10.0-atv.1"), release("1.9.0-atv.80"))!!.name)
    }

    @Test
    fun pinsForkAndUsesFirstSupportedAbi() {
        val next = check(release())!!
        assertEquals(
            "https://github.com/darvilp/findroid/releases/download/v1.2.1-atv.6/findroid-tv-1.2.1-atv.6-arm64-v8a.apk",
            next.url,
        )
        assertEquals("- Fix", next.notes)
        assertEquals(digest, next.sha256)
        assertTrue(
            check(release(architectures = listOf("universal", "armeabi-v7a")))!!
                .fileName
                .endsWith("-armeabi-v7a.apk"),
        )
        assertTrue(
            check(release(architectures = listOf("x86", "universal")))!!
                .fileName
                .endsWith("-universal.apk"),
        )
    }

    @Test
    fun rejectsMissingOrMalformedAssetData() {
        for (bad in
            listOf(
                release(architectures = listOf("x86")),
                release().replace(digest, ""),
                release().replace("sha256:", "sha1:"),
                release().replace("\"size\":8", "\"size\":0"),
                release().replace("\"size\":8", "\"size\":999999999"),
            )) {
            assertTrue(runCatching { check(bad) }.isFailure)
        }
    }

    @Test
    fun verifiesContentLengthAndChecksum() {
        val target = File.createTempFile("update", ".apk")
        try {
            val next = check(release())!!
            val progress = mutableListOf<Int>()
            copyVerifiedApk(bytes.inputStream(), target, next) { progress += it }
            assertEquals(100, progress.last())
            assertArrayEquals(bytes, target.readBytes())
            fun failure(input: InputStream) =
                assertThrows(UpdateFailure::class.java) { copyVerifiedApk(input, target, next) {} }
                    .problem
            assertEquals(UpdateProblem.SIZE, failure((bytes + 0.toByte()).inputStream()))
            assertEquals(UpdateProblem.SIZE, failure(bytes.drop(1).toByteArray().inputStream()))
            assertEquals(UpdateProblem.CHECKSUM, failure(ByteArray(bytes.size).inputStream()))
            assertEquals(
                UpdateProblem.DOWNLOAD,
                failure(
                    object : InputStream() {
                        override fun read(): Int = throw IOException()
                    },
                ),
            )
            val error =
                assertThrows(UpdateFailure::class.java) {
                    copyVerifiedApk(bytes.inputStream(), target.parentFile!!, next) {}
                }
            assertEquals(UpdateProblem.SAVE, error.problem)
            assertThrows(CancellationException::class.java) {
                copyVerifiedApk(bytes.inputStream(), target, next) { throw CancellationException() }
            }
        } finally {
            target.delete()
        }
    }

    @Test
    fun rechecksCachedApkAfterProcessRestart() {
        val file = File.createTempFile("findroid-", ".apk")
        val directory = file.parentFile!!
        try {
            val saved =
                PendingUpdate(
                    installed,
                    check(release())!!.name,
                    file.name,
                    bytes.size.toLong(),
                    digest,
                )
            val restored = Json.decodeFromString<PendingUpdate>(Json.encodeToString(saved))
            file.writeBytes(bytes)
            assertEquals(file, restored.verifiedFile(directory))
            fun failure(pending: PendingUpdate = restored) =
                assertThrows(UpdateFailure::class.java) { pending.verifiedFile(directory) }.problem
            assertEquals(
                UpdateProblem.CACHE,
                failure(saved.copy(fileName = "findroid-x/../" + file.name)),
            )
            file.writeBytes(bytes + 0.toByte())
            assertEquals(UpdateProblem.SIZE, failure())
            file.writeBytes(ByteArray(bytes.size))
            assertEquals(UpdateProblem.CHECKSUM, failure())
            file.delete()
            assertEquals(UpdateProblem.CACHE, failure())
        } finally {
            file.delete()
        }
    }

    @Test
    fun requiresMatchingPackageVersionAndSigner() {
        val current = ApkIdentity(TV_PACKAGE, installed, 35005, setOf("signer"))
        val next = current.copy(name = "1.2.1-atv.6", code = 35006)
        val name = requireNotNull(next.name)
        assertNull(upgradeProblem(current, next, name))
        fun problem(apk: ApkIdentity) = upgradeProblem(current, apk, name)
        assertEquals(UpdateProblem.PACKAGE, problem(next.copy(packageName = "another.app")))
        assertEquals(UpdateProblem.VERSION, problem(next.copy(name = "unknown")))
        for (code in listOf(35005L, 33004L)) {
            assertEquals(UpdateProblem.NOT_NEWER, problem(next.copy(code = code)))
        }
        assertEquals(UpdateProblem.SIGNER, problem(next.copy(signers = setOf("stranger"))))
        assertEquals(UpdateProblem.SIGNER, problem(next.copy(signers = setOf("signer", "other"))))
        assertEquals(UpdateProblem.CERTIFICATE, problem(next.copy(signers = emptySet())))
        assertEquals(
            UpdateProblem.INSTALLED,
            upgradeProblem(current.copy(signers = emptySet()), next, name),
        )
    }

    @Suppress("DEPRECATION")
    @Test
    fun collectsArchiveCertificatesOnOldAndNewFrameworks() {
        assertTrue(ARCHIVE_FLAGS and PackageManager.GET_SIGNATURES != 0)
        assertTrue(ARCHIVE_FLAGS and PackageManager.GET_SIGNING_CERTIFICATES != 0)
    }

    @Test
    fun reportsAndroidInstallFailures() {
        assertEquals(UpdateProblem.BLOCKED, installProblem(PackageInstaller.STATUS_FAILURE_BLOCKED))
        assertEquals(UpdateProblem.STORAGE, installProblem(PackageInstaller.STATUS_FAILURE_STORAGE))
        assertEquals(UpdateProblem.INVALID, installProblem(PackageInstaller.STATUS_FAILURE_INVALID))
        assertEquals(
            UpdateProblem.INCOMPATIBLE,
            installProblem(PackageInstaller.STATUS_FAILURE_INCOMPATIBLE),
        )
        assertEquals(
            UpdateProblem.CONFLICT,
            installProblem(PackageInstaller.STATUS_FAILURE_CONFLICT),
        )
        assertEquals(
            UpdateProblem.CANCELLED,
            installProblem(PackageInstaller.STATUS_FAILURE_ABORTED),
        )
        assertEquals(UpdateProblem.SESSION, installProblem(PackageInstaller.STATUS_FAILURE))
    }

    @Test
    fun dailyLimitResetsAfterOneDayAndClockRollback() {
        assertTrue(dailyCheckDue(1000, 0))
        assertFalse(dailyCheckDue(86_400_999, 1000))
        assertTrue(dailyCheckDue(86_401_000, 1000))
        assertTrue(dailyCheckDue(999, 1000))
    }
}
