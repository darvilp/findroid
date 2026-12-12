package dev.jdtech.jellyfin

import androidx.navigation3.runtime.NavKey
import dev.jdtech.jellyfin.models.CollectionType
import dev.jdtech.jellyfin.models.InitialTrackSelection
import java.util.UUID
import kotlinx.serialization.Serializable
import org.jellyfin.sdk.model.api.BaseItemKind

@Serializable data object WelcomeRoute : NavKey

@Serializable data object PermissionRoute : NavKey

@Serializable data object ServersRoute : NavKey

@Serializable data object AddServerRoute : NavKey

@Serializable data object UsersRoute : NavKey

@Serializable data class LoginRoute(val username: String? = null) : NavKey

@Serializable data object MainRoute : NavKey

@Serializable
data class LibraryRoute(
    val libraryId: String,
    val libraryName: String,
    val libraryType: CollectionType,
) : NavKey

@Serializable data class MovieRoute(val itemId: String) : NavKey

@Serializable data class ShowRoute(val itemId: String) : NavKey

@Serializable data class SeasonRoute(val seasonId: String) : NavKey

@Serializable
@ConsistentCopyVisibility
data class PlayerRoute
private constructor(
    val itemId: String,
    val itemKind: String,
    val startFromBeginning: Boolean = false,
    private val initialMediaSourceId: String? = null,
    private val initialAudioStreamIndex: Int? = null,
    private val initialSubtitleStreamIndex: Int? = null,
) : NavKey {
    val initialTrackSelection: InitialTrackSelection?
        get() = initialMediaSourceId?.let { mediaSourceId ->
            InitialTrackSelection(
                mediaSourceId = mediaSourceId,
                audioStreamIndex = initialAudioStreamIndex,
                subtitleStreamIndex = initialSubtitleStreamIndex,
            )
        }

    companion object {
        fun movie(
            itemId: UUID,
            startFromBeginning: Boolean = false,
            initialTrackSelection: InitialTrackSelection? = null,
        ) =
            create(
                itemId = itemId.toString(),
                itemKind = BaseItemKind.MOVIE.serialName,
                startFromBeginning = startFromBeginning,
                initialTrackSelection = initialTrackSelection,
            )

        fun series(
            itemId: UUID,
            startFromBeginning: Boolean = false,
            initialTrackSelection: InitialTrackSelection? = null,
        ) =
            create(
                itemId = itemId.toString(),
                itemKind = BaseItemKind.SERIES.serialName,
                startFromBeginning = startFromBeginning,
                initialTrackSelection = initialTrackSelection,
            )

        fun season(
            itemId: UUID,
            startFromBeginning: Boolean = false,
            initialTrackSelection: InitialTrackSelection? = null,
        ) =
            create(
                itemId = itemId.toString(),
                itemKind = BaseItemKind.SEASON.serialName,
                startFromBeginning = startFromBeginning,
                initialTrackSelection = initialTrackSelection,
            )

        fun episode(
            itemId: UUID,
            startFromBeginning: Boolean = false,
            initialTrackSelection: InitialTrackSelection? = null,
        ) =
            create(
                itemId = itemId.toString(),
                itemKind = BaseItemKind.EPISODE.serialName,
                startFromBeginning = startFromBeginning,
                initialTrackSelection = initialTrackSelection,
            )

        private fun create(
            itemId: String,
            itemKind: String,
            startFromBeginning: Boolean,
            initialTrackSelection: InitialTrackSelection?,
        ) =
            PlayerRoute(
                itemId = itemId,
                itemKind = itemKind,
                startFromBeginning = startFromBeginning,
                initialMediaSourceId = initialTrackSelection?.mediaSourceId,
                initialAudioStreamIndex = initialTrackSelection?.audioStreamIndex,
                initialSubtitleStreamIndex = initialTrackSelection?.subtitleStreamIndex,
            )
    }
}

@Serializable data object SettingsRoute : NavKey

@Serializable data class SettingsSubRoute(val indexes: List<Int>) : NavKey
