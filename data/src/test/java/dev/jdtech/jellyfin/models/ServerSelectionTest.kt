package dev.jdtech.jellyfin.models

import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ServerSelectionTest {
    private val address = ServerAddress(UUID.randomUUID(), "local", "http://example.invalid")
    private val user = User(UUID.randomUUID(), "viewer", "local", "test")
    private val server = Server("local", "Server", address.id, user.id)
    private val selected = ServerWithAddressAndUser(server, address, user)

    @Test
    fun restoreCredentialsOnlyForTheSelectedServer() {
        assertEquals(user, selected.selectedUser())
        assertEquals(address, selected.selectedAddress())
        assertNull(selected.copy(user = user.copy(serverId = "second")).selectedUser())
        assertNull(selected.copy(address = address.copy(serverId = "second")).selectedAddress())
        assertNull(selected.copy(user = user.copy(accessToken = " ")).selectedUser())
        assertNull(selected.copy(user = null).selectedUser())
    }

    @Test
    fun serverListShowsSelectedAddressEvenWhenItWasAddedLast() {
        val other = address.copy(id = UUID.randomUUID(), address = "http://old.invalid")
        val profile = ServerWithAddresses(server, listOf(other, address), user)
        assertEquals(address.address, profile.currentAddress())
        assertNull(profile.copy(addresses = emptyList()).currentAddress())
    }
}
