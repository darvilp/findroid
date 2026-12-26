package dev.jdtech.jellyfin.update

import androidx.annotation.StringRes
import dev.jdtech.jellyfin.R
import kotlinx.coroutines.CancellationException

internal enum class UpdateProblem(@StringRes val message: Int) {
    CHECK(R.string.tv_updates_check_failed),
    DOWNLOAD(R.string.tv_updates_download_failed),
    CACHE(R.string.tv_updates_cache_failed),
    SAVE(R.string.tv_updates_save_failed),
    SIZE(R.string.tv_updates_bad_size),
    CHECKSUM(R.string.tv_updates_bad_checksum),
    INSTALLED(R.string.tv_updates_installed_unreadable),
    ARCHIVE(R.string.tv_updates_archive_unreadable),
    PACKAGE(R.string.tv_updates_wrong_package),
    VERSION(R.string.tv_updates_wrong_version),
    NOT_NEWER(R.string.tv_updates_not_newer),
    CERTIFICATE(R.string.tv_updates_missing_certificate),
    SIGNER(R.string.tv_updates_wrong_signer),
    PERMISSION(R.string.tv_updates_permission_failed),
    LAUNCH(R.string.tv_updates_launch_failed),
    SESSION(R.string.tv_updates_session_failed),
    BLOCKED(R.string.tv_updates_blocked),
    STORAGE(R.string.tv_updates_storage),
    INCOMPATIBLE(R.string.tv_updates_incompatible),
    CONFLICT(R.string.tv_updates_conflict),
    INVALID(R.string.tv_updates_invalid),
    CANCELLED(R.string.tv_updates_cancelled),
}

internal class UpdateFailure(val problem: UpdateProblem, cause: Throwable? = null) :
    Exception(problem.name, cause)

internal inline fun <T> updateStep(problem: UpdateProblem, block: () -> T): T =
    try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: UpdateFailure) {
        throw e
    } catch (e: Exception) {
        throw UpdateFailure(problem, e)
    }
