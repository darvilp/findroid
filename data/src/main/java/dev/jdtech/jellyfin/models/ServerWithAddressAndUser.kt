package dev.jdtech.jellyfin.models

import androidx.room3.Embedded
import androidx.room3.Relation

data class ServerWithAddressAndUser(
    @Embedded val server: Server,
    @Relation(parentColumns = ["currentServerAddressId"], entityColumns = ["id"])
    val address: ServerAddress?,
    @Relation(parentColumns = ["currentUserId"], entityColumns = ["id"]) val user: User?,
) {
    // Room resolves each relation by ID alone. A stale ID must not bind another server's session.
    fun selectedUser() = user?.takeIf {
        it.serverId == server.id && !it.accessToken.isNullOrBlank()
    }

    fun selectedAddress() = address?.takeIf { it.serverId == server.id }
}
