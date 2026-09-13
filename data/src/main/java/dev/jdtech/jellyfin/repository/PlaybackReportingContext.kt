package dev.jdtech.jellyfin.repository

import java.util.UUID
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.ApiClientFactory
import org.jellyfin.sdk.api.sockets.SocketConnectionFactory

/** Account-bound reporting handle. Deliberately not a data class: never print credentials. */
class PlaybackReportingContext
internal constructor(
    internal val userId: UUID,
    source: ApiClient,
    factory: ApiClientFactory,
    socketFactory: SocketConnectionFactory,
) {
    internal val api: ApiClient =
        factory.create(
            baseUrl = source.baseUrl,
            accessToken = source.accessToken,
            clientInfo = source.clientInfo,
            deviceInfo = source.deviceInfo,
            httpClientOptions = source.httpClientOptions,
            socketConnectionFactory = socketFactory,
        )
}
