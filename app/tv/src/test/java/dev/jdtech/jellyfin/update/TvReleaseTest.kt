package dev.jdtech.jellyfin.update

import java.io.File
import java.security.MessageDigest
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
            for (bad in
                listOf(bytes + 0.toByte(), bytes.drop(1).toByteArray(), ByteArray(bytes.size))) {
                assertTrue(
                    runCatching { copyVerifiedApk(bad.inputStream(), target, next) {} }.isFailure,
                )
            }
        } finally {
            target.delete()
        }
    }

    @Test
    fun requiresMatchingPackageVersionAndSigner() {
        val current = ApkIdentity(TV_PACKAGE, installed, 35005, setOf("signer"))
        val next = current.copy(name = "1.2.1-atv.6", code = 35006)
        val name = requireNotNull(next.name)
        assertTrue(validUpgrade(current, next, name))
        for (bad in
            listOf(
                next.copy(packageName = "another.app"),
                next.copy(name = "unknown"),
                next.copy(code = 35005),
                next.copy(code = 33004),
                next.copy(signers = setOf("stranger")),
                next.copy(signers = emptySet()),
            )) assertFalse(validUpgrade(current, bad, name))
        assertFalse(
            validUpgrade(current.copy(signers = emptySet()), next.copy(signers = emptySet()), name),
        )
    }

    @Test
    fun dailyLimitResetsAfterOneDayAndClockRollback() {
        assertTrue(dailyCheckDue(1000, 0))
        assertFalse(dailyCheckDue(86_400_999, 1000))
        assertTrue(dailyCheckDue(86_401_000, 1000))
        assertTrue(dailyCheckDue(999, 1000))
    }
}
