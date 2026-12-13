package dev.jdtech.jellyfin.api

import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/** Revision changes even when switching back to the same account or server. */
data class ApiSession(val revision: Long, val authenticated: Boolean)

/** Owns the singleton's concrete credential mutations and their Home invalidation boundary. */
internal class ApiSessionController(
    private val applyCredentials: (String?, String?, UUID?) -> Unit,
) {
    private var baseUrl: String? = null
    private var accessToken: String? = null
    private var userId: UUID? = null
    private val _session = MutableStateFlow(ApiSession(0, false))
    val session = _session.asStateFlow()

    fun initialize(baseUrl: String, accessToken: String?, userId: UUID?) {
        check(_session.value.revision == 0L)
        change(baseUrl, accessToken, userId)
    }

    suspend fun updateServer(baseUrl: String?, accessToken: String?, userId: UUID?) =
        withContext(Dispatchers.Main.immediate) { change(baseUrl, accessToken, userId) }

    suspend fun updateUser(accessToken: String?, userId: UUID?) =
        withContext(Dispatchers.Main.immediate) { change(baseUrl, accessToken, userId) }

    suspend fun updateAddress(baseUrl: String) =
        withContext(Dispatchers.Main.immediate) { change(baseUrl, accessToken, userId) }

    private fun change(baseUrl: String?, accessToken: String?, userId: UUID?) {
        _session.value = ApiSession(_session.value.revision + 1, false)
        applyCredentials(baseUrl, accessToken, userId)
        this.baseUrl = baseUrl
        this.accessToken = accessToken
        this.userId = userId
        _session.value =
            ApiSession(_session.value.revision + 1, userId != null && accessToken != null)
    }
}
