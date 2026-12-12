package dev.jdtech.jellyfin.update

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal const val TV_PACKAGE = "dev.jdtech.jellyfin.atv"
internal const val REPOSITORY = "darvilp/findroid"
internal const val MAX_APK_BYTES = 300L * 1024 * 1024
private val tagPattern = Regex("""v(\d+)\.(\d+)\.(\d+)-atv\.(\d+)""")
private val checksumPattern = Regex("sha256:[0-9a-f]{64}")
private val supported = setOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
private val json = Json { ignoreUnknownKeys = true }

@Serializable
private data class Release(
    val tag_name: String,
    val draft: Boolean,
    val prerelease: Boolean,
    val body: String? = null,
    val assets: List<Asset> = emptyList(),
)

@Serializable private data class Asset(val name: String, val size: Long, val digest: String? = null)

private data class Version(val major: Int, val minor: Int, val patch: Int, val revision: Int) :
    Comparable<Version> {
    override fun compareTo(other: Version): Int =
        compareValuesBy(
            this,
            other,
            Version::major,
            Version::minor,
            Version::patch,
            Version::revision,
        )
}

private fun version(tag: String): Version? {
    val match = tagPattern.matchEntire(tag) ?: return null
    val parts = match.groupValues.drop(1).map { it.toIntOrNull() ?: return null }
    return Version(parts[0], parts[1], parts[2], parts[3])
}

internal data class TvRelease(
    val name: String,
    val notes: String,
    val fileName: String,
    val size: Long,
    val sha256: String,
) {
    val url: String
        get() = "https://github.com/$REPOSITORY/releases/download/v$name/$fileName"
}

/** Only use the fork's published TV builds. Never follow a URL supplied by release metadata. */
internal fun findTvUpdate(
    response: String,
    installedName: String,
    deviceAbis: List<String>,
): TvRelease? {
    val installed = requireNotNull(version("v$installedName"))
    val release =
        json
            .decodeFromString<List<Release>>(response)
            .filterNot { it.draft || it.prerelease }
            .mapNotNull { release -> version(release.tag_name)?.let { it to release } }
            .filter { it.first > installed }
            .maxByOrNull { it.first }
            ?.second ?: return null

    val name = release.tag_name.drop(1)
    val asset =
        (deviceAbis.filter { it in supported } + "universal").firstNotNullOfOrNull { abi ->
            release.assets.singleOrNull { it.name == "findroid-tv-$name-$abi.apk" }
        } ?: error("No compatible TV APK")
    require(asset.size in 1..MAX_APK_BYTES)
    val digest = requireNotNull(asset.digest)
    require(checksumPattern.matches(digest))
    val notes =
        release.body
            .orEmpty()
            .substringAfter("## Changes")
            .substringBefore("## Release certificate")
            .substringBefore("[Compare with")
            .replace("**", "")
            .trim()
            .take(3000)
    return TvRelease(name, notes, asset.name, asset.size, digest.removePrefix("sha256:"))
}

internal fun dailyCheckDue(now: Long, last: Long) =
    last <= 0 || now < last || now - last >= 24 * 60 * 60 * 1000L
