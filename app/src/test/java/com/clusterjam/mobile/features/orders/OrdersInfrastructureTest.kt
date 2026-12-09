package com.clusterjam.mobile.features.orders

import com.clusterjam.mobile.core.network.NetworkModule
import com.clusterjam.mobile.core.network.SessionAccess
import com.clusterjam.mobile.core.network.createOrdersWebSocketClient
import com.clusterjam.mobile.core.network.createRetrofit
import com.clusterjam.mobile.core.network.isProtectedOrdersRequest
import com.clusterjam.mobile.features.auth.data.local.SecureStorage
import com.clusterjam.mobile.features.auth.data.remote.AuthApiService
import com.clusterjam.mobile.features.auth.data.repository.AuthRepositoryImpl
import com.clusterjam.mobile.features.auth.domain.model.AuthCredentials
import com.clusterjam.mobile.features.auth.domain.model.AuthFailure
import com.clusterjam.mobile.features.auth.domain.model.AuthSession
import com.clusterjam.mobile.features.orders.data.OrderUpdatesWebSocketClient
import com.clusterjam.mobile.features.orders.domain.OrderUpdateNotice
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import retrofit2.Call

class OrdersInfrastructureTest {
    private lateinit var server: MockWebServer
    private lateinit var baseUrl: String

    private val cartId = "11111111-1111-4111-8111-111111111111"
    private val itemId = "22222222-2222-4222-8222-222222222222"
    private val quoteId = "33333333-3333-4333-8333-333333333333"
    private val orderId = "44444444-4444-4444-8444-444444444444"
    private val lineId = "55555555-5555-4555-8555-555555555555"
    private val artifactId = "66666666-6666-4666-8666-666666666666"
    private val eventId = "77777777-7777-4777-8777-777777777777"
    private val userId = "88888888-8888-4888-8888-888888888888"

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        baseUrl = server.url("/").toString()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun authorizationScopeValidatesAllOrdersRoutesAndRejectsInvalidShapes() {
        fun req(method: String, path: String): Request {
            val body =
                if (method in setOf("POST", "PUT")) ByteArray(0).toRequestBody(null) else null
            return Request.Builder().url("${baseUrl}api/v1/$path").method(method, body).build()
        }

        assertTrue(isProtectedOrdersRequest(req("POST", "carts"), baseUrl))
        assertFalse(isProtectedOrdersRequest(req("GET", "carts"), baseUrl))
        assertFalse(isProtectedOrdersRequest(req("GET", "carts/not-a-uuid"), baseUrl))
        assertTrue(isProtectedOrdersRequest(req("GET", "carts/$cartId"), baseUrl))
        assertFalse(isProtectedOrdersRequest(req("POST", "carts/$cartId"), baseUrl))
        assertTrue(isProtectedOrdersRequest(req("POST", "carts/$cartId/items"), baseUrl))
        assertTrue(isProtectedOrdersRequest(req("POST", "carts/$cartId/quotes"), baseUrl))
        assertFalse(isProtectedOrdersRequest(req("GET", "carts/$cartId/quotes"), baseUrl))
        assertTrue(isProtectedOrdersRequest(req("GET", "carts/$cartId/items/$itemId"), baseUrl))
        assertTrue(isProtectedOrdersRequest(req("PUT", "carts/$cartId/items/$itemId"), baseUrl))
        assertTrue(isProtectedOrdersRequest(req("DELETE", "carts/$cartId/items/$itemId"), baseUrl))
        assertFalse(isProtectedOrdersRequest(req("POST", "carts/$cartId/items/$itemId"), baseUrl))
        assertFalse(isProtectedOrdersRequest(req("GET", "carts/$cartId/items/bad-id"), baseUrl))
        assertFalse(isProtectedOrdersRequest(req("GET", "carts/$cartId/extra/sub/deep"), baseUrl))

        assertTrue(isProtectedOrdersRequest(req("GET", "quotes/$quoteId"), baseUrl))
        assertFalse(isProtectedOrdersRequest(req("POST", "quotes/$quoteId"), baseUrl))
        assertFalse(isProtectedOrdersRequest(req("GET", "quotes/bad"), baseUrl))

        assertTrue(isProtectedOrdersRequest(req("POST", "checkouts"), baseUrl))
        assertFalse(isProtectedOrdersRequest(req("GET", "checkouts"), baseUrl))

        assertTrue(isProtectedOrdersRequest(req("GET", "orders"), baseUrl))
        assertFalse(isProtectedOrdersRequest(req("POST", "orders"), baseUrl))
        assertFalse(isProtectedOrdersRequest(req("GET", "orders/bad"), baseUrl))
        assertTrue(isProtectedOrdersRequest(req("GET", "orders/$orderId"), baseUrl))
        assertTrue(isProtectedOrdersRequest(req("POST", "orders/$orderId/cancellation"), baseUrl))
        assertTrue(isProtectedOrdersRequest(req("GET", "orders/$orderId/updates"), baseUrl))
        assertTrue(
            isProtectedOrdersRequest(
                req("GET", "orders/$orderId/lines/$lineId/previews"),
                baseUrl,
            ),
        )
        assertTrue(
            isProtectedOrdersRequest(
                req("GET", "orders/$orderId/lines/$lineId/artifacts/$artifactId/download"),
                baseUrl,
            ),
        )
        assertFalse(
            isProtectedOrdersRequest(
                req("POST", "orders/$orderId/lines/$lineId/artifacts/$artifactId/download"),
                baseUrl,
            ),
        )
        assertFalse(isProtectedOrdersRequest(req("GET", "orders/$orderId/unknown"), baseUrl))
        assertFalse(isProtectedOrdersRequest(req("GET", "other"), baseUrl))
        assertFalse(
            isProtectedOrdersRequest(
                Request.Builder().url("https://other-host.invalid/api/v1/orders").build(),
                baseUrl,
            ),
        )
    }

    @Test
    fun ordersWebSocketClientEnforcesAuthorizationRouteAndNoQueryParams() {
        val client = createOrdersWebSocketClient(baseUrl)

        assertThrows(IOException::class.java) {
            client
                .newCall(Request.Builder().url("${baseUrl}api/v1/orders/$orderId/updates").build())
                .execute()
        }
        assertThrows(IOException::class.java) {
            client
                .newCall(
                    Request.Builder()
                        .url("${baseUrl}api/v1/orders/$orderId/updates?token=secret")
                        .header("Authorization", "Bearer tok")
                        .build(),
                )
                .execute()
        }
        assertThrows(IOException::class.java) {
            client
                .newCall(
                    Request.Builder()
                        .url("${baseUrl}api/v1/sessions")
                        .header("Authorization", "Bearer tok")
                        .build(),
                )
                .execute()
        }

        server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))
        client
            .newCall(
                Request.Builder()
                    .url("${baseUrl}api/v1/orders/$orderId/updates")
                    .header("Authorization", "Bearer tok")
                    .build(),
            )
            .execute()
            .use { response -> assertEquals(200, response.code) }

        val module = NetworkModule()
        assertNotNull(module.ordersRetrofit)
        assertNotNull(module.ordersWebSocketClient)
    }

    @Test
    fun sessionAccessDefaultOpenWebSocketFailsWithUnsupportedOperation() = runBlocking {
        val session =
            object : SessionAccess {
                override suspend fun <T> execute(
                    request: (authorization: String) -> Call<T>,
                ): Result<retrofit2.Response<T>> = Result.failure(UnsupportedOperationException())
            }
        val result =
            session.openWebSocket(
                OkHttpClient(),
                { Request.Builder().url("${baseUrl}api/v1/orders/$orderId/updates").build() },
                object : WebSocketListener() {},
            )
        assertTrue(result.exceptionOrNull() is UnsupportedOperationException)
    }

    @Test
    fun authRepositoryOpenWebSocketHandlesAuthStatesRenewalAndProtectedRouteChecks() = runBlocking {
        var now = 1_700_000_000_000L
        val storage = MemorySecureStorage()
        val api = createRetrofit(baseUrl).create(AuthApiService::class.java)
        val repo = AuthRepositoryImpl(api, storage, nowMillis = { now }, apiBaseUrl = baseUrl)
        val wsClient = createOrdersWebSocketClient(baseUrl)

        // Unauthenticated / Checking state -> IDENTITY_NOT_VERIFIED
        val unauth =
            repo.openWebSocket(
                wsClient,
                { auth ->
                    Request.Builder()
                        .url("${baseUrl}api/v1/orders/$orderId/updates")
                        .header("Authorization", auth)
                        .build()
                },
                object : WebSocketListener() {},
            )
        assertEquals("IDENTITY_NOT_VERIFIED", (unauth.exceptionOrNull() as AuthFailure).code)

        // Login to reach Authenticated state
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """{"userId":"$userId","email":"cliente@example.com","accessToken":"tok-1","refreshToken":"ref-1","expiresIn":3600,"tokenType":"bearer"}""",
                ),
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """{"userId":"$userId","email":"cliente@example.com","appRole":"cliente"}""",
                ),
        )
        assertTrue(repo.login(AuthCredentials("cliente@example.com", "Password123!")).isSuccess)
        server.takeRequest()
        server.takeRequest()

        // Unprotected route is rejected
        val rejected =
            repo.openWebSocket(
                wsClient,
                { auth ->
                    Request.Builder()
                        .url("${baseUrl}api/v1/sessions")
                        .header("Authorization", auth)
                        .build()
                },
                object : WebSocketListener() {},
            )
        assertTrue(rejected.isFailure)

        // Protected order updates route opens WebSocket with Bearer token
        val openedLatch = CountDownLatch(1)
        server.enqueue(
            MockResponse()
                .withWebSocketUpgrade(
                    object : WebSocketListener() {
                        override fun onOpen(webSocket: WebSocket, response: Response) {
                            webSocket.close(1000, "done")
                        }
                    },
                ),
        )
        val opened =
            repo.openWebSocket(
                wsClient,
                { auth ->
                    Request.Builder()
                        .url("${baseUrl}api/v1/orders/$orderId/updates")
                        .header("Authorization", auth)
                        .build()
                },
                object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        openedLatch.countDown()
                    }
                },
            )
        assertTrue(opened.isSuccess)
        assertTrue(openedLatch.await(5, TimeUnit.SECONDS))
        val wsRequest = server.takeRequest(5, TimeUnit.SECONDS)!!
        assertEquals("Bearer tok-1", wsRequest.getHeader("Authorization"))

        // Expired token triggers renewal + customer role verification before opening WebSocket
        now += 3_700_000L
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """{"userId":"$userId","email":"cliente@example.com","accessToken":"tok-2","refreshToken":"ref-2","expiresIn":3600,"tokenType":"bearer"}""",
                ),
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """{"userId":"$userId","email":"cliente@example.com","appRole":"cliente"}""",
                ),
        )
        val renewedLatch = CountDownLatch(1)
        server.enqueue(
            MockResponse()
                .withWebSocketUpgrade(
                    object : WebSocketListener() {
                        override fun onOpen(webSocket: WebSocket, response: Response) {
                            webSocket.close(1000, "done")
                        }
                    },
                ),
        )
        val renewedOpen =
            repo.openWebSocket(
                wsClient,
                { auth ->
                    Request.Builder()
                        .url("${baseUrl}api/v1/orders/$orderId/updates")
                        .header("Authorization", auth)
                        .build()
                },
                object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        renewedLatch.countDown()
                    }
                },
            )
        assertTrue(renewedOpen.isSuccess)
        assertTrue(renewedLatch.await(5, TimeUnit.SECONDS))
        server.takeRequest()
        server.takeRequest()
        val renewedWsRequest = server.takeRequest(5, TimeUnit.SECONDS)!!
        assertEquals("Bearer tok-2", renewedWsRequest.getHeader("Authorization"))

        // Non-client login -> AccessDenied state -> openWebSocket returns AccessDenied failure
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """{"userId":"$userId","email":"admin@example.com","accessToken":"tok-3","refreshToken":"ref-3","expiresIn":3600,"tokenType":"bearer"}""",
                ),
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """{"userId":"$userId","email":"admin@example.com","appRole":"admin"}""",
                ),
        )
        repo.login(AuthCredentials("admin@example.com", "Password123!"))
        val denied =
            repo.openWebSocket(
                wsClient,
                { auth ->
                    Request.Builder()
                        .url("${baseUrl}api/v1/orders/$orderId/updates")
                        .header("Authorization", auth)
                        .build()
                },
                object : WebSocketListener() {},
            )
        assertTrue(denied.isFailure)
    }

    @Test
    fun orderUpdatesWebSocketClientCoversParsingValidationAndLifecycleBranches() = runBlocking {
        assertEquals(
            "https://api.example.com/api/v1/orders/$orderId/updates",
            OrderUpdatesWebSocketClient.buildUpdatesUrl("https://api.example.com", orderId),
        )
        assertEquals(
            "https://api.example.com/api/v1/orders/$orderId/updates",
            OrderUpdatesWebSocketClient.buildUpdatesUrl("https://api.example.com/", orderId),
        )
        assertFalse(OrderUpdatesWebSocketClient.shouldReconnect(1000))
        assertFalse(OrderUpdatesWebSocketClient.shouldReconnect(1008))
        assertFalse(OrderUpdatesWebSocketClient.shouldReconnect(1009))
        assertTrue(OrderUpdatesWebSocketClient.shouldReconnect(1006))

        // Frame parsing edge cases
        assertNull(OrderUpdatesWebSocketClient.parseOrderUpdatedFrame("not-json", orderId))
        assertNull(
            OrderUpdatesWebSocketClient.parseOrderUpdatedFrame(
                """{"eventType":"other"}""",
                orderId,
            ),
        )
        assertNull(
            OrderUpdatesWebSocketClient.parseOrderUpdatedFrame(
                """{"eventType":"orders.order.updated.v1","schemaVersion":2}""",
                orderId,
            ),
        )
        assertNull(
            OrderUpdatesWebSocketClient.parseOrderUpdatedFrame(
                """{"eventType":"orders.order.updated.v1","schemaVersion":1,"eventId":"bad"}""",
                orderId,
            ),
        )
        assertNull(
            OrderUpdatesWebSocketClient.parseOrderUpdatedFrame(
                """{"eventType":"orders.order.updated.v1","schemaVersion":1,"eventId":"$eventId","aggregateId":"$cartId","aggregateVersion":1,"data":{"orderUrl":"/api/v1/orders/$orderId"}}""",
                orderId,
            ),
        )
        assertNull(
            OrderUpdatesWebSocketClient.parseOrderUpdatedFrame(
                """{"eventType":"orders.order.updated.v1","schemaVersion":1,"eventId":"$eventId","aggregateId":"$orderId","aggregateVersion":-1,"data":{"orderUrl":"/api/v1/orders/$orderId"}}""",
                orderId,
            ),
        )
        assertNull(
            OrderUpdatesWebSocketClient.parseOrderUpdatedFrame(
                """{"eventType":"orders.order.updated.v1","schemaVersion":1,"eventId":"$eventId","aggregateId":"$orderId","aggregateVersion":3,"data":{"orderUrl":"https://evil.example/x"}}""",
                orderId,
            ),
        )
        val valid =
            OrderUpdatesWebSocketClient.parseOrderUpdatedFrame(
                """{"eventType":"orders.order.updated.v1","schemaVersion":1,"eventId":"$eventId","aggregateId":"$orderId","aggregateVersion":4,"data":{"orderUrl":"/api/v1/orders/$orderId"}}""",
                orderId,
            )
        assertEquals(
            OrderUpdateNotice(eventId, orderId, 4, "/api/v1/orders/$orderId"),
            valid,
        )

        // Invalid UUID closes immediately
        val invalidClient =
            OrderUpdatesWebSocketClient(
                OkHttpClient(),
                FakeWsSession { _, _ -> throw AssertionError("should not open for invalid id") },
                baseUrl,
            )
        assertTrue(invalidClient.observeOrder("not-a-uuid").toList().isEmpty())

        // onClosing(1000) closes socket and stops without reconnecting
        val fakeSocket = FakeWebSocket()
        val closingClient =
            OrderUpdatesWebSocketClient(
                OkHttpClient(),
                FakeWsSession { _, listener ->
                    listener.onOpen(
                        fakeSocket,
                        Response.Builder()
                            .request(
                                Request.Builder()
                                    .url("${baseUrl}api/v1/orders/$orderId/updates")
                                    .build(),
                            )
                            .protocol(Protocol.HTTP_1_1)
                            .code(101)
                            .message("Switching Protocols")
                            .build(),
                    )
                    listener.onMessage(fakeSocket, "ignored")
                    listener.onClosing(fakeSocket, 1000, "normal")
                    Result.success(fakeSocket)
                },
                baseUrl,
            )
        assertTrue(withTimeout(5_000) { closingClient.observeOrder(orderId).toList().isEmpty() })
        assertTrue(fakeSocket.closed)

        // onClosed(1008) stops without reconnecting
        val closedClient =
            OrderUpdatesWebSocketClient(
                OkHttpClient(),
                FakeWsSession { _, listener ->
                    listener.onClosed(fakeSocket, 1008, "policy")
                    Result.success(fakeSocket)
                },
                baseUrl,
            )
        assertTrue(withTimeout(5_000) { closedClient.observeOrder(orderId).toList().isEmpty() })

        // onFailure with 403 stops without reconnecting
        val forbiddenClient =
            OrderUpdatesWebSocketClient(
                OkHttpClient(),
                FakeWsSession { _, listener ->
                    listener.onFailure(
                        fakeSocket,
                        IOException("denied"),
                        Response.Builder()
                            .request(
                                Request.Builder()
                                    .url("${baseUrl}api/v1/orders/$orderId/updates")
                                    .build(),
                            )
                            .protocol(Protocol.HTTP_1_1)
                            .code(403)
                            .message("Forbidden")
                            .build(),
                    )
                    Result.success(fakeSocket)
                },
                baseUrl,
            )
        assertTrue(withTimeout(5_000) { forbiddenClient.observeOrder(orderId).toList().isEmpty() })

        // openWebSocket failure and cancellation cleanup
        var attempts = 0
        val failingClient =
            OrderUpdatesWebSocketClient(
                OkHttpClient(),
                FakeWsSession { _, _ ->
                    attempts++
                    Result.failure(IOException("offline"))
                },
                baseUrl,
            )
        val job = launch { failingClient.observeOrder(orderId).collect {} }
        kotlinx.coroutines.delay(150)
        job.cancel()
        assertTrue(attempts >= 1)
    }

    private class FakeWsSession(
        private val onOpen: (Request, WebSocketListener) -> Result<WebSocket>,
    ) : SessionAccess {
        override suspend fun <T> execute(
            request: (authorization: String) -> Call<T>,
        ): Result<retrofit2.Response<T>> = Result.failure(UnsupportedOperationException())

        override suspend fun openWebSocket(
            client: OkHttpClient,
            request: (authorization: String) -> Request,
            listener: WebSocketListener,
        ): Result<WebSocket> = onOpen(request("Bearer test"), listener)
    }

    private class FakeWebSocket : WebSocket {
        var closed = false

        override fun request(): Request = Request.Builder().url("https://example.test/").build()

        override fun queueSize(): Long = 0L

        override fun send(text: String): Boolean = false

        override fun send(bytes: okio.ByteString): Boolean = false

        override fun close(code: Int, reason: String?): Boolean {
            closed = true
            return true
        }

        override fun cancel() {
            closed = true
        }
    }

    private class MemorySecureStorage : SecureStorage {
        private var session: AuthSession? = null

        override fun saveSession(session: AuthSession) {
            this.session = session
        }

        override fun getSession(): AuthSession? = session

        override fun clear() {
            session = null
        }
    }
}
