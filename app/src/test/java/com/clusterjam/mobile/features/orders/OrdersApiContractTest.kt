package com.clusterjam.mobile.features.orders

import com.clusterjam.mobile.core.network.SessionAccess
import com.clusterjam.mobile.core.network.createRetrofit
import com.clusterjam.mobile.core.network.isProtectedOrdersRequest
import com.clusterjam.mobile.features.orders.data.*
import com.clusterjam.mobile.features.orders.domain.*
import kotlinx.coroutines.runBlocking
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

    @Test
    fun fullPurchaseHttpContractWorksEndToEnd() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val url = server.url("/").toString()
            val api =
                createRetrofit(url, protectedRequest = { isProtectedOrdersRequest(it, url) })
                    .create(OrdersApiService::class.java)
            val access =
                object : SessionAccess {
                    override suspend fun <T> execute(
                        request: (String) -> Call<T>,
                    ): Result<Response<T>> =
                        Result.success(request("Bearer customer-jwt").execute())
                }
            val repo =
                OrdersRepositoryImpl(
                    api = api,
                    session = access,
                    requireHttpsDownloads = true,
                    nowMillis = { 1_700_000_000_000L },
                )

            // 1. Open active cart
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "application/json")
                    .setHeader("ETag", "\"c-$cartId-0\"")
                    .setBody("""{"cartId":"$cartId","state":"ACTIVE","version":0,"items":[]}"""),
            )
            val opened = repo.openCart().getOrThrow()
            assertEquals(cartId, opened.cartId)
            assertEquals("\"c-$cartId-0\"", opened.etag)
            val openReq = server.takeRequest()
            assertEquals("POST", openReq.method)
            assertEquals("/api/v1/carts", openReq.path)
            assertEquals("Bearer customer-jwt", openReq.getHeader("Authorization"))

            // 2. Add item with quoted or unquoted design revision and cart If-Match
            server.enqueue(
                MockResponse()
                    .setResponseCode(201)
                    .setHeader("Content-Type", "application/json")
                    .setHeader("ETag", "\"c-$cartId-1\"")
                    .setBody(
                        """{"cartId":"$cartId","state":"ACTIVE","version":1,"items":[{"itemId":"$itemId","variantId":"$variantId","designId":"$designId","quantity":2}]}""",
                    ),
            )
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

            // 3. Create shipping quote
            server.enqueue(
                MockResponse()
                    .setResponseCode(201)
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
                          "totalCents":37600,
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
                          "delivery":{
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
                        }
                        """
                            .trimIndent(),
                    ),
            )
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

            // 5. Read owned order with paymentId and shipment progress
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "application/json")
                    .setHeader("ETag", "\"o-$orderId-2\"")
                    .setBody(
                        """
                        {
                          "orderId":"$orderId",
                          "folio":"CJ-2026-0001",
                          "status":"PENDIENTE_PAGO",
                          "paymentStatus":"PENDING",
                          "sagaStep":"ESPERANDO_PAGO",
                          "cancellationPending":false,
                          "productionPending":false,
                          "version":2,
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
                          "production":{"requestedAt":null,"startedAt":null,"readyAt":null,"deliveredAt":null},
                          "delivery":{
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
                          },
                          "shipment":{"state":"PENDIENTE","carrier":null,"trackingNumber":null,"dispatchedAt":null,"deliveredAt":null},
                          "paymentId":"$paymentId"
                        }
                        """
                            .trimIndent(),
                    ),
            )
            val order = repo.getOrder(orderId).getOrThrow()
            assertEquals(paymentId, order.paymentId)
            assertTrue(order.canPay)
            assertTrue(order.canCancel)
            assertEquals("\"o-$orderId-2\"", order.etag)
            assertEquals(ShipmentState.PENDIENTE, order.shipment?.state)
            assertEquals("/api/v1/orders/$orderId", server.takeRequest().path)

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
    fun mapsDomainProblemDetailsAndRejectsInsecurePreviewDownloads() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val url = server.url("/").toString()
            val api =
                createRetrofit(url, protectedRequest = { isProtectedOrdersRequest(it, url) })
                    .create(OrdersApiService::class.java)
            val access =
                object : SessionAccess {
                    override suspend fun <T> execute(
                        request: (String) -> Call<T>,
                    ): Result<Response<T>> =
                        Result.success(request("Bearer customer-jwt").execute())
                }
            val repo =
                OrdersRepositoryImpl(
                    api = api,
                    session = access,
                    requireHttpsDownloads = true,
                    nowMillis = { 1_700_000_000_000L },
                )

            server.enqueue(
                MockResponse()
                    .setResponseCode(422)
                    .setHeader("Content-Type", "application/problem+json")
                    .setBody(
                        """{"code":"PROFILE_INCOMPLETE","status":422,"title":"Unprocessable"}""",
                    ),
            )
            val profileFailure =
                repo.checkout(quoteId, idempotencyKey).exceptionOrNull() as OrdersFailure
            assertEquals(OrdersFailureReason.PROFILE_INCOMPLETE, profileFailure.reason)

            server.enqueue(
                MockResponse()
                    .setResponseCode(409)
                    .setHeader("Content-Type", "application/problem+json")
                    .setBody("""{"code":"SHIPPING_ADDRESS_CHANGED","status":409}"""),
            )
            val addressFailure =
                repo
                    .createQuote(cartId, "\"c-$cartId-0\"", DeliveryMode.ENVIO, addressId)
                    .exceptionOrNull() as OrdersFailure
            assertEquals(OrdersFailureReason.SHIPPING_ADDRESS_CHANGED, addressFailure.reason)

            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "application/json")
                    .setBody(
                        """{"artifactId":"$artifactId","expiresAt":"2026-12-09T18:10:00Z","downloadUrl":"http://insecure.example.com/file.png?token=abc"}""",
                    ),
            )
            val insecureDownload =
                repo.getOrderPreviewDownload(orderId, lineId, artifactId).exceptionOrNull()
                    as OrdersFailure
            assertEquals(OrdersFailureReason.INVALID_RESPONSE, insecureDownload.reason)
        }
    }

    @Test
    fun parsesValidAdvisoryWebSocketFramesAndIgnoresForeignOrInvalidOnes() {
        val valid =
            """{"eventId":"$artifactId","eventType":"orders.order.updated.v1","schemaVersion":1,"aggregateId":"$orderId","aggregateVersion":6,"occurredAt":"2026-12-09T19:00:00Z","data":{"orderUrl":"/api/v1/orders/$orderId"}}"""
        val parsed = OrderUpdatesWebSocketClient.parseOrderUpdatedFrame(valid, orderId)
        assertNotNull(parsed)
        assertEquals(6, parsed?.aggregateVersion)
        assertEquals(orderId, parsed?.orderId)

        assertNull(OrderUpdatesWebSocketClient.parseOrderUpdatedFrame(valid, cartId))
        assertNull(
            OrderUpdatesWebSocketClient.parseOrderUpdatedFrame(
                """{"eventType":"other.v1"}""",
                orderId,
            ),
        )
        assertFalse(OrderUpdatesWebSocketClient.shouldReconnect(1008))
        assertTrue(OrderUpdatesWebSocketClient.shouldReconnect(1012))
    }
}
