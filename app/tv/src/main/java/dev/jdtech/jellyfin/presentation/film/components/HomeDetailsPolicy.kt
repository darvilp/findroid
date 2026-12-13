package dev.jdtech.jellyfin.presentation.film.components

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.jdtech.jellyfin.models.FindroidEpisode
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.models.FindroidMovie
import dev.jdtech.jellyfin.models.FindroidSeason
import dev.jdtech.jellyfin.models.FindroidShow
import java.util.UUID

internal sealed interface HomeDetailsTarget {
    data class Movie(val itemId: UUID) : HomeDetailsTarget

    data class Show(val itemId: UUID) : HomeDetailsTarget

    data class Season(val itemId: UUID) : HomeDetailsTarget
}

internal fun homeDetailsTarget(item: FindroidItem): HomeDetailsTarget? =
    when (item) {
        is FindroidMovie -> HomeDetailsTarget.Movie(item.id)
        is FindroidShow -> HomeDetailsTarget.Show(item.id)
        is FindroidSeason -> HomeDetailsTarget.Season(item.id)
        is FindroidEpisode -> HomeDetailsTarget.Season(item.seasonId)
        else -> null
    }

internal class HomeActionsState {
    var visible by mutableStateOf(false)
        private set

    private var restoreFocus = false

    fun open() {
        restoreFocus = false
        visible = true
    }

    fun dismiss() {
        restoreFocus = visible
        visible = false
    }

    fun selectAction() {
        restoreFocus = false
        visible = false
    }

    fun takeFocusRestoration(): Boolean {
        if (visible || !restoreFocus) return false
        restoreFocus = false
        return true
    }
}
