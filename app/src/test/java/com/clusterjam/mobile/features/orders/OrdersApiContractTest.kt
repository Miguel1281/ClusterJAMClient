package com.clusterjam.mobile.features.orders

import com.clusterjam.mobile.core.network.SessionAccess
import com.clusterjam.mobile.core.network.createOrdersWebSocketClient
import com.clusterjam.mobile.core.network.createRetrofit
import com.clusterjam.mobile.core.network.isProtectedOrdersRequest
import com.clusterjam.mobile.features.auth.domain.model.AuthFailure
import com.clusterjam.mobile.features.orders.data.*
import com.clusterjam.mobile.features.orders.domain.*
import java.io.IOException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test
import retrofit2.Call
import retrofit2.Response

class OrdersApiContractTest {
    private val cartId = "11111111-1111-4111-8111-111111111111"
    private val itemId = "22222222-2222-4222-8222-222222222222"
    private val variantId = "33333333-3333-4333-8333-333333333333"
    private val designId = "44444444-4444-4444-8444-444444444444"
    private val productId = "55555555-5555-4555-8555-555555555555"
    private val quoteId = "66666666-6666-4666-8666-666666666666"
    private val orderId = "77777777-7777-4777-8777-777777777777"
    private val lineId = "88888888-8888-4888-8888-888888888888"
    private val artifactId = "99999999-9999-4999-8999-999999999999"
    private val paymentId = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"
    private val addressId = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb"
    private val idempotencyKey = "cccccccc-cccc-4ccc-8ccc-cccccccccccc"
    private val designRevision = "a".repeat(64)

    private fun repoFor(
        server: MockWebServer,
        requireHttpsDownloads: Boolean = true,
    ): OrdersRepositoryImpl {
        val url = server.url("/").toString()
        val api =
            createRetrofit(url, protectedRequest = { isProtectedOrdersRequest(it, url) })
                .create(OrdersApiService::class.java)
        val access =
            object : SessionAccess {
                override suspend fun <T> execute(
                    request: (String) -> Call<T>,
                ): Result<Response<T>> = Result.success(request("Bearer customer-jwt").execute())
            }
        return OrdersRepositoryImpl(
            api = api,
            session = access,
            requireHttpsDownloads = requireHttpsDownloads,
            nowMillis = { 1_700_000_000_000L },
        )
    }

    @Test
    fun cancellationReasonsAreReadWithoutInventingStockFailuresForOtherCancellations() =
        runBlocking {
            MockWebServer().use { server ->
                server.start()
                val repo = repoFor(server)
                for (reason in
                    listOf(
                        "OUT_OF_STOCK",
                        "CUSTOMER_CANCELLED",
                        "PRICE_CHANGED",
                        "FUTURE_REASON",
                        null,
                    )) {
                    server.enqueue(
                        orderResponse(
                            version = 3,
                            cancellationPending = false,
                            cancellationReason = reason,
                            cancelled = true,
                        ),
                    )
                    val order = repo.getOrder(orderId).getOrThrow()
                    assertEquals(reason, order.cancellationReason)
                    assertEquals(reason == "OUT_OF_STOCK", order.stockUnavailable)
                    assertFalse(order.canPay)
                }
                server.enqueue(
                    MockResponse()
                        .setResponseCode(200)
                        .setBody(
                            """{"orders":[{"orderId":"$orderId","folio":"JAM-1","status":"CANCELADO","totalCents":33000,"currency":"MXN","createdAt":"2026-12-14T18:00:00Z","version":3,"productionPending":false,"cancellationReason":"OUT_OF_STOCK"}],"page":0,"size":20,"total":1}""",
                        ),
                )
                assertEquals(
                    "OUT_OF_STOCK",
                    repo
                        .listOrders(page = 0, size = 20)
                        .getOrThrow()
                        .orders
                        .single()
                        .cancellationReason,
                )
            }
        }

    @Test
    fun fullPurchaseHttpContractWorksEndToEnd() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val repo = repoFor(server)

            // 1. Open active cart & read cart by ID
            server.enqueue(cartResponse(0, itemsJson = "[]"))
            val opened = repo.openCart().getOrThrow()
            assertEquals(cartId, opened.cartId)
            assertEquals("\"c-$cartId-0\"", opened.etag)
            val openReq = server.takeRequest()
            assertEquals("POST", openReq.method)
            assertEquals("/api/v1/carts", openReq.path)
            assertEquals("Bearer customer-jwt", openReq.getHeader("Authorization"))

            server.enqueue(cartResponse(0, itemsJson = "[]"))
            val fetchedCart = repo.getCart(cartId).getOrThrow()
            assertEquals(cartId, fetchedCart.cartId)
            assertEquals("/api/v1/carts/$cartId", server.takeRequest().path)

            // 2. Add, update and remove cart item with If-Match and designRevision
            val oneItem =
                """[{"itemId":"$itemId","variantId":"$variantId","designId":"$designId","quantity":2}]"""
            server.enqueue(cartResponse(1, code = 201, itemsJson = oneItem))
            val added =
                repo
                    .addCartItem(
                        cartId = cartId,
                        ifMatch = opened.etag,
                        variantId = variantId,
                        designId = designId,
                        quantity = 2,
                        designRevision = "\"$designRevision\"",
                    )
                    .getOrThrow()
            assertEquals(1, added.version)
            assertEquals(2, added.items.single().quantity)
            val addReq = server.takeRequest()
            assertEquals("POST", addReq.method)
            assertEquals("/api/v1/carts/$cartId/items", addReq.path)
            assertEquals("\"c-$cartId-0\"", addReq.getHeader("If-Match"))
            assertTrue(addReq.body.readUtf8().contains("\"designRevision\":\"$designRevision\""))

            val threeItems =
                """[{"itemId":"$itemId","variantId":"$variantId","designId":"$designId","quantity":3}]"""
            server.enqueue(cartResponse(2, itemsJson = threeItems))
            val updated =
                repo
                    .updateCartItem(
                        cartId = cartId,
                        itemId = itemId,
                        ifMatch = added.etag,
                        variantId = variantId,
                        designId = designId,
                        quantity = 3,
                        designRevision = designRevision,
                    )
                    .getOrThrow()
            assertEquals(3, updated.items.single().quantity)
            val updateReq = server.takeRequest()
            assertEquals("PUT", updateReq.method)
            assertEquals("/api/v1/carts/$cartId/items/$itemId", updateReq.path)

            server.enqueue(cartResponse(3, itemsJson = "[]"))
            val removed = repo.removeCartItem(cartId, itemId, updated.etag).getOrThrow()
            assertTrue(removed.items.isEmpty())
            val removeReq = server.takeRequest()
            assertEquals("DELETE", removeReq.method)
            assertEquals("/api/v1/carts/$cartId/items/$itemId", removeReq.path)

            // 3. Create shipping quote, pickup quote and getQuote
            server.enqueue(quoteResponse(shipping = true))
            val quote =
                repo.createQuote(cartId, added.etag, DeliveryMode.ENVIO, addressId).getOrThrow()
            assertEquals(37_600L, quote.totalCents)
            assertEquals(10_000L, quote.delivery.shippingCents)
            assertEquals("06000", quote.delivery.address?.postalCode)
            val quoteReq = server.takeRequest()
            assertEquals("/api/v1/carts/$cartId/quotes", quoteReq.path)
            assertEquals("\"c-$cartId-1\"", quoteReq.getHeader("If-Match"))
            val quoteBody = quoteReq.body.readUtf8()
            assertTrue(quoteBody.contains("\"deliveryMode\":\"ENVIO\""))
            assertTrue(quoteBody.contains("\"addressId\":\"$addressId\""))

            server.enqueue(quoteResponse(shipping = false))
            val pickupQuote =
                repo.createQuote(cartId, added.etag, DeliveryMode.RECOLECCION, null).getOrThrow()
            assertEquals(0L, pickupQuote.delivery.shippingCents)
            assertNull(pickupQuote.delivery.address)
            assertTrue(server.takeRequest().body.readUtf8().contains("\"RECOLECCION\""))

            server.enqueue(quoteResponse(shipping = false, code = 200))
            val fetchedQuote = repo.getQuote(quoteId).getOrThrow()
            assertEquals(quoteId, fetchedQuote.quoteId)
            assertEquals("/api/v1/quotes/$quoteId", server.takeRequest().path)

            // 4. Checkout with Idempotency-Key
            server.enqueue(
                MockResponse()
                    .setResponseCode(202)
                    .setHeader("Content-Type", "application/json")
                    .setBody(
                        """{"orderId":"$orderId","folio":"CJ-2026-0001","orderUrl":"/api/v1/orders/$orderId"}""",
                    ),
            )
            val receipt = repo.checkout(quoteId, idempotencyKey).getOrThrow()
            assertEquals(orderId, receipt.orderId)
            assertEquals("CJ-2026-0001", receipt.folio)
            val checkoutReq = server.takeRequest()
            assertEquals("/api/v1/checkouts", checkoutReq.path)
            assertEquals(idempotencyKey, checkoutReq.getHeader("Idempotency-Key"))

            // 5. Read owned order and cancel order
            server.enqueue(orderResponse(version = 2, cancellationPending = false))
            val order = repo.getOrder(orderId).getOrThrow()
            assertEquals(paymentId, order.paymentId)
            assertTrue(order.canPay)
            assertTrue(order.canCancel)
            assertEquals("\"o-$orderId-2\"", order.etag)
            assertEquals(ShipmentState.ENVIADO, order.shipment?.state)
            assertEquals("DHL Express", order.shipment?.carrier)
            assertEquals("/api/v1/orders/$orderId", server.takeRequest().path)

            server.enqueue(orderResponse(version = 3, cancellationPending = true, code = 202))
            val canceled = repo.cancelOrder(orderId, order.etag).getOrThrow()
            assertTrue(canceled.cancellationPending)
            val cancelReq = server.takeRequest()
            assertEquals("POST", cancelReq.method)
            assertEquals("/api/v1/orders/$orderId/cancellation", cancelReq.path)
            assertEquals("\"o-$orderId-2\"", cancelReq.getHeader("If-Match"))

            // 6. Approved line previews and temporary download URL
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "application/json")
                    .setBody(
                        """{"orderId":"$orderId","lineId":"$lineId","previews":[{"artifactId":"$artifactId","face":"FRENTE","mimeType":"image/png","widthPx":500,"heightPx":650,"sizeBytes":12345}]}""",
                    ),
            )
            val previews = repo.getOrderLinePreviews(orderId, lineId).getOrThrow()
            assertEquals(OrderPreviewFace.FRENTE, previews.previews.single().face)
            assertEquals(
                "/api/v1/orders/$orderId/lines/$lineId/previews",
                server.takeRequest().path,
            )

            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "application/json")
                    .setBody(
                        """{"artifactId":"$artifactId","expiresAt":"2026-12-09T18:10:00Z","downloadUrl":"https://storage.supabase.co/object/sign/previews/front.png?token=abc"}""",
                    ),
            )
            val download = repo.getOrderPreviewDownload(orderId, lineId, artifactId).getOrThrow()
            assertTrue(download.downloadUrl.startsWith("https://"))
            assertFalse(download.toString().contains("token=abc"))
            assertEquals(
                "/api/v1/orders/$orderId/lines/$lineId/artifacts/$artifactId/download",
                server.takeRequest().path,
            )

            // 7. List owned orders history with status filter and pagination
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "application/json")
                    .setBody(
                        """
                        {
                          "orders":[{
                            "orderId":"$orderId",
                            "folio":"CJ-2026-0001",
                            "status":"CONFIRMADO",
                            "totalCents":37600,
                            "currency":"MXN",
                            "createdAt":"2026-12-09T18:01:00Z",
                            "version":4,
                            "productionPending":true
                          }],
                          "page":0,
                          "size":20,
                          "total":1
                        }
                        """
                            .trimIndent(),
                    ),
            )
            val historyPage =
                repo.listOrders(status = OrderStatus.CONFIRMADO, page = 0, size = 20).getOrThrow()
            assertEquals(1L, historyPage.total)
            assertFalse(historyPage.hasMore)
            assertEquals("CJ-2026-0001", historyPage.orders.single().folio)
            assertTrue(historyPage.orders.single().productionPending)
            val listReq = server.takeRequest()
            assertEquals("GET", listReq.method)
            assertEquals("/api/v1/orders?status=CONFIRMADO&page=0&size=20", listReq.path)
        }
    }

    @Test
    fun mapsAllDomainProblemCodesHttpStatusesAndInputValidations() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val repo = repoFor(server)

            val codeMappings =
                listOf(
                    Triple(422, "PROFILE_INCOMPLETE", OrdersFailureReason.PROFILE_INCOMPLETE),
                    Triple(409, "QUOTE_UNAVAILABLE", OrdersFailureReason.QUOTE_UNAVAILABLE),
                    Triple(409, "OUT_OF_STOCK", OrdersFailureReason.OUT_OF_STOCK),
                    Triple(409, "QUOTE_CHANGED", OrdersFailureReason.QUOTE_CHANGED),
                    Triple(409, "DESIGN_NOT_READY", OrdersFailureReason.DESIGN_NOT_READY),
                    Triple(503, "SHIPPING_UNAVAILABLE", OrdersFailureReason.SHIPPING_UNAVAILABLE),
                    Triple(
                        422,
                        "SHIPPING_UNSUPPORTED_ADDRESS",
                        OrdersFailureReason.SHIPPING_UNSUPPORTED_ADDRESS,
                    ),
                    Triple(
                        409,
                        "SHIPPING_ADDRESS_CHANGED",
                        OrdersFailureReason.SHIPPING_ADDRESS_CHANGED,
                    ),
                    Triple(
                        400,
                        "SHIPPING_INVALID_SELECTION",
                        OrdersFailureReason.SHIPPING_INVALID_SELECTION,
                    ),
                    Triple(404, "SHIPPING_NOT_FOUND", OrdersFailureReason.NOT_FOUND),
                    Triple(401, null, OrdersFailureReason.SESSION),
                    Triple(403, null, OrdersFailureReason.SESSION),
                    Triple(404, null, OrdersFailureReason.NOT_FOUND),
                    Triple(412, null, OrdersFailureReason.STALE_VERSION),
                    Triple(428, null, OrdersFailureReason.STALE_VERSION),
                    Triple(409, null, OrdersFailureReason.CONFLICT),
                    Triple(422, null, OrdersFailureReason.VALIDATION),
                    Triple(503, null, OrdersFailureReason.UNAVAILABLE),
                )

            for ((status, problemCode, expectedReason) in codeMappings) {
                val body =
                    if (problemCode != null) """{"code":"$problemCode","status":$status}"""
                    else """{"status":$status}"""
                server.enqueue(
                    MockResponse()
                        .setResponseCode(status)
                        .setHeader("Content-Type", "application/problem+json")
                        .setBody(body),
                )
                val failure = repo.getOrder(orderId).exceptionOrNull() as OrdersFailure
                assertEquals(
                    "status=$status code=$problemCode",
                    expectedReason,
                    failure.reason,
                )
            }

            // Client-side input validation rejections (no HTTP request sent)
            assertEquals(
                OrdersFailureReason.VALIDATION,
                (repo.getCart("bad").exceptionOrNull() as OrdersFailure).reason,
            )
            assertEquals(
                OrdersFailureReason.STALE_VERSION,
                (repo.removeCartItem(cartId, itemId, "weak").exceptionOrNull() as OrdersFailure)
                    .reason,
            )
            assertEquals(
                OrdersFailureReason.STALE_VERSION,
                (repo.cancelOrder(orderId, "bad-etag").exceptionOrNull() as OrdersFailure).reason,
            )
            assertEquals(
                OrdersFailureReason.VALIDATION,
                (repo
                        .addCartItem(
                            cartId,
                            "\"c-$cartId-0\"",
                            variantId,
                            designId,
                            0,
                            designRevision,
                        )
                        .exceptionOrNull() as OrdersFailure)
                    .reason,
            )
            assertEquals(
                OrdersFailureReason.VALIDATION,
                (repo
                        .addCartItem(
                            cartId,
                            "\"c-$cartId-0\"",
                            variantId,
                            designId,
                            1,
                            "not-hex",
                        )
                        .exceptionOrNull() as OrdersFailure)
                    .reason,
            )
            assertEquals(
                OrdersFailureReason.SHIPPING_INVALID_SELECTION,
                (repo
                        .createQuote(cartId, "\"c-$cartId-0\"", DeliveryMode.ENVIO, null)
                        .exceptionOrNull() as OrdersFailure)
                    .reason,
            )
            assertEquals(
                OrdersFailureReason.VALIDATION,
                (repo.listOrders(page = -1, size = 20).exceptionOrNull() as OrdersFailure).reason,
            )
            assertEquals(
                OrdersFailureReason.VALIDATION,
                (repo.listOrders(page = 0, size = 200).exceptionOrNull() as OrdersFailure).reason,
            )

            // Reject insecure download URL when HTTPS is required
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "application/json")
                    .setBody(
                        """{"artifactId":"$artifactId","expiresAt":"2026-12-09T18:10:00Z","downloadUrl":"http://insecure.example.com/file.png?token=abc"}""",
                    ),
            )
            assertEquals(
                OrdersFailureReason.INVALID_RESPONSE,
                (repo.getOrderPreviewDownload(orderId, lineId, artifactId).exceptionOrNull()
                        as OrdersFailure)
                    .reason,
            )

            // Reject invalid JSON / missing ETag
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "application/json")
                    .setBody("""{"cartId":"$cartId","state":"ACTIVE","version":0,"items":[]}"""),
            )
            assertEquals(
                OrdersFailureReason.INVALID_RESPONSE,
                (repo.openCart().exceptionOrNull() as OrdersFailure).reason,
            )

            // Network and AuthFailure mapping through SessionAccess
            val failingAccess =
                object : SessionAccess {
                    var throwNetwork = true

                    override suspend fun <T> execute(
                        request: (String) -> Call<T>,
                    ): Result<Response<T>> =
                        Result.failure(
                            if (throwNetwork) IOException("offline")
                            else AuthFailure("SESSION_ENDED"),
                        )
                }
            val url = server.url("/").toString()
            val failingRepo =
                OrdersRepositoryImpl(
                    createRetrofit(url).create(OrdersApiService::class.java),
                    failingAccess,
                )
            assertEquals(
                OrdersFailureReason.NETWORK,
                (failingRepo.openCart().exceptionOrNull() as OrdersFailure).reason,
            )
            failingAccess.throwNetwork = false
            assertEquals(
                OrdersFailureReason.SESSION,
                (failingRepo.openCart().exceptionOrNull() as OrdersFailure).reason,
            )
        }
    }

    @Test
    fun webSocketClientReceivesAdvisoryFrameAndValidatesProtocol() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val baseUrl = server.url("/").toString()
            val expectedFrame =
                """{"eventId":"$artifactId","eventType":"orders.order.updated.v1","schemaVersion":1,"aggregateId":"$orderId","aggregateVersion":6,"occurredAt":"2026-12-09T19:00:00Z","data":{"orderUrl":"/api/v1/orders/$orderId"}}"""
            server.enqueue(
                MockResponse()
                    .withWebSocketUpgrade(
                        object : WebSocketListener() {
                            override fun onOpen(webSocket: WebSocket, response: okhttp3.Response) {
                                webSocket.send("""{"eventType":"ignored"}""")
                                webSocket.send(expectedFrame)
                                webSocket.close(1000, "done")
                            }
                        },
                    ),
            )
            val wsClient = createOrdersWebSocketClient(baseUrl)
            val session =
                object : SessionAccess {
                    override suspend fun <T> execute(
                        request: (String) -> Call<T>,
                    ): Result<Response<T>> = Result.failure(UnsupportedOperationException())

                    override suspend fun openWebSocket(
                        client: OkHttpClient,
                        request: (String) -> Request,
                        listener: WebSocketListener,
                    ): Result<WebSocket> =
                        Result.success(client.newWebSocket(request("Bearer ws-jwt"), listener))
                }
            val updates = OrderUpdatesWebSocketClient(wsClient, session, baseUrl)
            val notice = withTimeout(5_000L) { updates.observeOrder(orderId).first() }
            assertEquals(6, notice.aggregateVersion)
            assertEquals(orderId, notice.orderId)
            val req = server.takeRequest()
            assertEquals("/api/v1/orders/$orderId/updates", req.path)
            assertEquals("Bearer ws-jwt", req.getHeader("Authorization"))

            assertNull(OrderUpdatesWebSocketClient.parseOrderUpdatedFrame(expectedFrame, cartId))
            assertNull(
                OrderUpdatesWebSocketClient.parseOrderUpdatedFrame(
                    """{"eventType":"other.v1"}""",
                    orderId,
                ),
            )
            assertFalse(OrderUpdatesWebSocketClient.shouldReconnect(1008))
            assertFalse(OrderUpdatesWebSocketClient.shouldReconnect(1000))
            assertTrue(OrderUpdatesWebSocketClient.shouldReconnect(1012))
            assertTrue(
                OrderUpdatesWebSocketClient.buildUpdatesUrl("https://api.example.com", orderId)
                    .endsWith("/api/v1/orders/$orderId/updates"),
            )
        }
    }

    @Test
    fun domainValidationAndComputedHelpersBehaveCorrectly() {
        assertTrue(isValidOrderUuid(orderId))
        assertFalse(isValidOrderUuid("not-a-uuid"))
        assertEquals(designRevision, normalizeDesignRevision("\"$designRevision\""))
        assertEquals(designRevision, normalizeDesignRevision(designRevision))
        assertNull(normalizeDesignRevision("short"))
        assertTrue(isStrongCartEtag("\"c-$cartId-0\""))
        assertFalse(isStrongCartEtag("W/\"c-$cartId-0\""))
        assertTrue(isStrongOrderEtag("\"o-$orderId-2\""))
        assertFalse(isStrongOrderEtag("\"c-$orderId-2\""))
        assertTrue(isSupportedMexicoShippingAddress("MX", "06000"))
        assertTrue(isSupportedMexicoShippingAddress("mx", "91000"))
        assertFalse(isSupportedMexicoShippingAddress("US", "06000"))
        assertFalse(isSupportedMexicoShippingAddress("MX", "6000"))

        val base =
            OrderSnapshot(
                orderId = orderId,
                folio = "CJ-1",
                status = OrderStatus.PENDIENTE_PAGO,
                paymentStatus = OrderPaymentStatus.PAID,
                sagaStep = OrderSagaStep.CONFIRMANDO,
                cancellationPending = false,
                productionPending = false,
                version = 3,
                merchandiseCents = 10_000L,
                totalCents = 10_000L,
                currency = "MXN",
                createdAtMillis = 1_700_000_000_000L,
                contact = OrderContact("Ana", "ana@example.com", "5512345678"),
                lines = emptyList(),
                production = ProductionProgress(),
                delivery = DeliveryTerms(DeliveryMode.RECOLECCION, 0L),
                shipment = null,
                paymentId = paymentId,
                etag = "\"o-$orderId-3\"",
            )
        assertTrue(base.isConfirming)
        assertTrue(base.isTransitional)
        assertFalse(base.canPay)
        val compensating =
            base.copy(sagaStep = OrderSagaStep.COMPENSANDO, cancellationPending = true)
        assertTrue(compensating.isCompensating)
        assertFalse(compensating.canCancel)
    }

    private fun cartResponse(version: Int, code: Int = 200, itemsJson: String): MockResponse =
        MockResponse()
            .setResponseCode(code)
            .setHeader("Content-Type", "application/json")
            .setHeader("ETag", "\"c-$cartId-$version\"")
            .setBody(
                """{"cartId":"$cartId","state":"ACTIVE","version":$version,"items":$itemsJson}""",
            )

    private fun quoteResponse(shipping: Boolean, code: Int = 201): MockResponse {
        val shippingCents = if (shipping) 10_000L else 0L
        val totalCents = 27_600L + shippingCents
        val deliveryJson =
            if (shipping) {
                """
                {
                  "mode":"ENVIO",
                  "shippingCents":10000,
                  "address":{
                    "addressId":"$addressId",
                    "recipient":"Ana Lopez",
                    "street":"Reforma",
                    "exteriorNumber":"120",
                    "interiorNumber":null,
                    "neighborhood":"Centro",
                    "municipality":"Cuauhtemoc",
                    "state":"CDMX",
                    "postalCode":"06000",
                    "country":"MX",
                    "revision":"rev-1"
                  }
                }
                """
                    .trimIndent()
            } else {
                """{"mode":"RECOLECCION","shippingCents":0,"address":null}"""
            }
        return MockResponse()
            .setResponseCode(code)
            .setHeader("Content-Type", "application/json")
            .setBody(
                """
                {
                  "quoteId":"$quoteId",
                  "cartId":"$cartId",
                  "cartVersion":1,
                  "state":"VIGENTE",
                  "createdAt":"2026-12-09T18:00:00Z",
                  "expiresAt":"2026-12-09T18:05:00Z",
                  "merchandiseCents":27600,
                  "totalCents":$totalCents,
                  "currency":"MXN",
                  "lines":[{
                    "cartItemId":"$itemId",
                    "productId":"$productId",
                    "variantId":"$variantId",
                    "sizeId":2,
                    "colorId":1,
                    "designId":"$designId",
                    "designVersion":1,
                    "designRevision":"$designRevision",
                    "quantity":2,
                    "baseUnitPriceCents":10000,
                    "customizationUnitPriceCents":3800,
                    "lineTotalCents":27600
                  }],
                  "delivery":$deliveryJson
                }
                """
                    .trimIndent(),
            )
    }

    private fun orderResponse(
        version: Int,
        cancellationPending: Boolean,
        code: Int = 200,
        cancellationReason: String? = null,
        cancelled: Boolean = false,
    ): MockResponse =
        MockResponse()
            .setResponseCode(code)
            .setHeader("Content-Type", "application/json")
            .setHeader("ETag", "\"o-$orderId-$version\"")
            .setBody(
                """
                {
                  "orderId":"$orderId",
                  "folio":"CJ-2026-0001",
                  "status":"${if (cancelled) "CANCELADO" else "PENDIENTE_PAGO"}",
                  "paymentStatus":"PENDING",
                  "sagaStep":"${if (cancelled) "COMPENSADA" else "ESPERANDO_PAGO"}",
                  "cancellationPending":$cancellationPending,
                  "productionPending":false,
                  "version":$version,
                  "merchandiseCents":27600,
                  "totalCents":37600,
                  "currency":"MXN",
                  "createdAt":"2026-12-09T18:01:00Z",
                  "contact":{"name":"Ana Lopez","email":"ana@example.com","phone":"5512345678"},
                  "lines":[{
                    "lineId":"$lineId",
                    "productId":"$productId",
                    "variantId":"$variantId",
                    "sourceDesignId":"$designId",
                    "frozenDesignId":"$designId",
                    "designVersion":1,
                    "productName":"Playera Clasica",
                    "type":"Manga corta",
                    "size":"M",
                    "color":"Negro",
                    "quantity":2,
                    "baseUnitPriceCents":10000,
                    "customizationUnitPriceCents":3800,
                    "lineTotalCents":27600
                  }],
                  "production":{"requestedAt":"2026-12-09T18:02:00Z","startedAt":null,"readyAt":null,"deliveredAt":null},
                  "delivery":{
                    "mode":"ENVIO",
                    "shippingCents":10000,
                    "address":{
                      "addressId":"$addressId",
                      "recipient":"Ana Lopez",
                      "street":"Reforma",
                      "exteriorNumber":"120",
                      "interiorNumber":"4B",
                      "neighborhood":"Centro",
                      "municipality":"Cuauhtemoc",
                      "state":"CDMX",
                      "postalCode":"06000",
                      "country":"MX",
                      "revision":"rev-1"
                    }
                  },
                  "shipment":{"state":"ENVIADO","carrier":"DHL Express","trackingNumber":"MX-12345","dispatchedAt":"2026-12-09T19:00:00Z","deliveredAt":null},
                  "paymentId":"$paymentId"${if (cancellationReason != null) ",\"cancellationReason\":\"$cancellationReason\"" else ""}
                }
                """
                    .trimIndent(),
            )
}
