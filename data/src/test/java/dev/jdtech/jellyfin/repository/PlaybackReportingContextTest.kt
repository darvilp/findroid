package dev.jdtech.jellyfin.repository

import java.util.UUID
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.runTest
import org.jellyfin.sdk.api.client.*
import org.jellyfin.sdk.api.sockets.*
import org.jellyfin.sdk.model.ClientInfo
import org.jellyfin.sdk.model.DeviceInfo
import org.junit.Assert.*
import org.junit.Test

class PlaybackReportingContextTest {
    @Test
    fun `delayed report retains originating account credentials device and timeouts`() = runTest {
        val source = RecordingClient("https://first.invalid", "synthetic-first")
        var currentUser = UUID(0, 1)
        val context = PlaybackReportingContext(currentUser, source, factory, sockets)
        currentUser = UUID(0, 2)
        source.update(
            "https://second.invalid",
            "synthetic-second",
            source.clientInfo,
            source.deviceInfo,
        )

        context.api.request(
            HttpMethod.POST,
            "/Sessions/Playing/Progress",
            emptyMap(),
            emptyMap(),
            null,
        )

        assertEquals(UUID(0, 1), context.userId)
        assertNotEquals(currentUser, context.userId)
        assertEquals(
            listOf("https://first.invalid|synthetic-first"),
            (context.api as RecordingClient).requests,
        )
        assertNotSame(source, context.api)
        assertEquals(source.deviceInfo, context.api.deviceInfo)
        assertEquals(source.clientInfo, context.api.clientInfo)
        assertEquals(source.httpClientOptions, context.api.httpClientOptions)
        assertFalse(context.toString().contains("synthetic-first"))
    }

    private val sockets =
        object : SocketConnectionFactory {
            override fun create(
                clientOptions: HttpClientOptions,
                scope: CoroutineScope,
            ): SocketConnection = error("unused socket")
        }
    private val factory =
        object : ApiClientFactory {
            override fun create(
                baseUrl: String?,
                accessToken: String?,
                clientInfo: ClientInfo,
                deviceInfo: DeviceInfo,
                httpClientOptions: HttpClientOptions,
                socketConnectionFactory: SocketConnectionFactory,
            ): ApiClient =
                RecordingClient(baseUrl, accessToken, clientInfo, deviceInfo, httpClientOptions)
        }

    private class RecordingClient(
        override var baseUrl: String?,
        override var accessToken: String?,
        override var clientInfo: ClientInfo = ClientInfo("test", "1"),
        override var deviceInfo: DeviceInfo = DeviceInfo("test-device", "test-device"),
        override val httpClientOptions: HttpClientOptions =
            HttpClientOptions(
                requestTimeout = 30.seconds,
                connectTimeout = 6.seconds,
                socketTimeout = 10.seconds,
            ),
    ) : ApiClient() {
        val requests = mutableListOf<String>()
        override val webSocket: SocketApi
            get() = error("unused socket")

        override fun update(
            baseUrl: String?,
            accessToken: String?,
            clientInfo: ClientInfo,
            deviceInfo: DeviceInfo,
        ) {
            this.baseUrl = baseUrl
            this.accessToken = accessToken
            this.clientInfo = clientInfo
            this.deviceInfo = deviceInfo
        }

        override suspend fun request(
            method: HttpMethod,
            pathTemplate: String,
            pathParameters: Map<String, Any?>,
            queryParameters: Map<String, Any?>,
            requestBody: Any?,
        ): RawResponse {
            requests += "$baseUrl|$accessToken"
            return RawResponse(ByteArray(0), 204, emptyMap())
        }
    }
}
