package dev.jdtech.jellyfin.presentation.film

import dev.jdtech.jellyfin.PlayerRoute
import dev.jdtech.jellyfin.film.presentation.home.HomeAction
import dev.jdtech.jellyfin.film.presentation.home.HomeRow
import dev.jdtech.jellyfin.models.FindroidEpisode
import dev.jdtech.jellyfin.models.FindroidMovie
import dev.jdtech.jellyfin.models.FindroidShow
import dev.jdtech.jellyfin.presentation.film.components.HomeDetailsTarget
import dev.jdtech.jellyfin.presentation.film.components.homeDetailsTarget
import java.util.UUID

internal fun dispatchHomeNavigation(
    action: HomeAction,
    navigateToMovie: (UUID) -> Unit,
    navigateToShow: (UUID) -> Unit,
    navigateToSeason: (UUID) -> Unit,
    navigateToPlayer: (PlayerRoute) -> Unit,
) {
    val detailsTarget =
        when (action) {
            is HomeAction.OnViewDetails -> homeDetailsTarget(action.item)
            is HomeAction.OnItemClick ->
                when (action.row) {
                    HomeRow.Resume -> {
                        when (val item = action.item) {
                            is FindroidMovie -> navigateToPlayer(PlayerRoute.movie(item.id))
                            is FindroidEpisode -> navigateToPlayer(PlayerRoute.episode(item.id))
                            else -> Unit
                        }
                        null
                    }
                    HomeRow.NextUp -> {
                        (action.item as? FindroidEpisode)?.let {
                            navigateToPlayer(PlayerRoute.episode(it.id))
                        }
                        null
                    }
                    HomeRow.Suggestions ->
                        when (action.item) {
                            is FindroidMovie,
                            is FindroidShow -> homeDetailsTarget(action.item)
                            else -> null
                        }
                    HomeRow.Latest -> homeDetailsTarget(action.item)
                    null -> null
                }
            else -> null
        }
    when (detailsTarget) {
        is HomeDetailsTarget.Movie -> navigateToMovie(detailsTarget.itemId)
        is HomeDetailsTarget.Show -> navigateToShow(detailsTarget.itemId)
        is HomeDetailsTarget.Season -> navigateToSeason(detailsTarget.itemId)
        null -> Unit
    }
}
