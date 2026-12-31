package dev.jdtech.jellyfin.database

import java.util.UUID

/** A single database snapshot, so navigation never combines different servers or user lists. */
data class SetupState(
    val hasServers: Boolean,
    val hasCurrentServer: Boolean,
    val hasCurrentUser: Boolean,
    val singleUserId: UUID?,
)
