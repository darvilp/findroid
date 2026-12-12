package dev.jdtech.jellyfin

import androidx.navigation3.runtime.NavKey
import dev.jdtech.jellyfin.player.local.domain.PlaybackDetailsTarget

internal fun playerDetailsRoute(target: PlaybackDetailsTarget): NavKey =
    when (target) {
        is PlaybackDetailsTarget.Movie -> MovieRoute(target.movieId.toString())
        is PlaybackDetailsTarget.Season -> SeasonRoute(target.seasonId.toString())
    }
