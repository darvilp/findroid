package dev.jdtech.jellyfin.film.presentation.home

import dev.jdtech.jellyfin.models.FindroidCollection
import dev.jdtech.jellyfin.models.FindroidItem
import java.util.UUID

sealed interface HomeAction {
    data class OnItemClick(val item: FindroidItem, val row: HomeRow? = null) : HomeAction

    data class OnViewDetails(val item: FindroidItem) : HomeAction

    data class OnLibraryClick(val library: FindroidCollection) : HomeAction

    data class MarkAsPlayed(val itemId: UUID) : HomeAction

    data object OnRetryClick : HomeAction

    data object OnSearchClick : HomeAction

    data object OnSettingsClick : HomeAction

    data object OnManageServers : HomeAction
}

enum class HomeRow {
    Suggestions,
    Resume,
    NextUp,
    Latest,
}
