package com.clusterjam.mobile.features.orders

import com.clusterjam.mobile.features.auth.domain.model.AppRole
import com.clusterjam.mobile.features.auth.domain.model.SessionState
import com.clusterjam.mobile.features.auth.domain.model.VerifiedIdentity
import com.clusterjam.mobile.features.orders.domain.*
import com.clusterjam.mobile.features.orders.presentation.*
import com.clusterjam.mobile.features.personalization.domain.*
import com.clusterjam.mobile.features.profile.domain.model.*
import com.clusterjam.mobile.features.profile.domain.repository.ProfileRepository
import com.clusterjam.mobile.testutils.FakeAuthRepository
import com.clusterjam.mobile.testutils.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PurchaseFlowViewModelTest {
    @get:Rule val mainDispatcherRule = MainDispatcherRule()

    private val userId = "11111111-1111-4111-8111-111111111111"
    private val cartId = "22222222-2222-4222-8222-222222222222"
    private val itemId = "33333333-3333-4333-8333-333333333333"
    private val variantId = "44444444-4444-4444-8444-444444444444"
    private val designId = "55555555-5555-4555-8555-555555555555"
    private val productId = "66666666-6666-4666-8666-666666666666"
    private val quoteId = "77777777-7777-4777-8777-777777777777"
    private val orderId = "88888888-8888-4888-8888-888888888888"
    private val secondOrderId = "88888888-8888-4888-8888-888888888889"
    private val lineId = "99999999-9999-4999-8999-999999999999"
    private val paymentId = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"
    private val addressId = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb"
    private val revisionHex = "b".repeat(64)
    private val now = 1_700_000_000_000L

    @Test
    fun cartToCheckoutReusesIdempotencyKeyOnRetry() = runTest {
        val auth = authenticatedAuth()
        val orders = FakeOrdersRepository(now)
        val personalization =
            FakePersonalizationRepository(userId, variantId, designId, revisionHex)
        val profile = FakeProfileRepository(addressId)

        val vm =
            CartViewModel(
                ordersRepository = orders,
                personalizationRepository = personalization,
                profileRepository = profile,
                auth = auth,
                nowMillis = { now },
            )
        vm.onVisible()
        advanceUntilIdle()
        assertEquals(cartId, vm.uiState.value.cart?.cartId)

        val added = vm.addDesignToCart(variantId, designId, 2)
        assertTrue(added.isSuccess)
        assertEquals(2, vm.uiState.value.cartBadgeCount)

        vm.selectDeliveryMode(DeliveryMode.ENVIO)
        advanceUntilIdle()
        assertEquals(addressId, vm.uiState.value.selectedAddressId)

        vm.requestQuote()
        advanceUntilIdle()
        assertEquals(37_600L, vm.uiState.value.quote?.totalCents)
        assertTrue(vm.uiState.value.canConfirmCheckout(now))

        // First checkout attempt fails transiently -> must keep exact Idempotency-Key for retry
        orders.failNextCheckout = OrdersFailureReason.UNAVAILABLE
        vm.confirmCheckout()
        advanceUntilIdle()
        assertEquals(OrdersFailureReason.UNAVAILABLE, vm.uiState.value.error)
        assertEquals(1, orders.checkoutKeys.size)

        // Retry reuses the same Idempotency-Key and succeeds
        orders.failNextCheckout = null
        vm.confirmCheckout()
        advanceUntilIdle()
        assertEquals(2, orders.checkoutKeys.size)
        assertEquals(orders.checkoutKeys[0], orders.checkoutKeys[1])
        assertEquals(orderId, vm.uiState.value.completedCheckout?.orderId)
    }

    @Test
    fun orderDetailReactsToWebSocketVersionUpdateAndEnablesPaymentHandoff() = runTest {
        val auth = authenticatedAuth()
        val orders = FakeOrdersRepository(now)
        val updatesFlow = MutableSharedFlow<OrderUpdateNotice>(extraBufferCapacity = 4)
        val updatesClient =
            object : OrderUpdatesClient {
                override fun observeOrder(orderId: String): Flow<OrderUpdateNotice> = updatesFlow
            }

        orders.currentOrder =
            sampleOrder(version = 0, step = OrderSagaStep.RESERVANDO, paymentId = null)

        val vm =
            OrderDetailViewModel(
                ordersRepository = orders,
                updatesClient = updatesClient,
                auth = auth,
                pollIntervalMillis = 60_000L,
                maxPollAttempts = 1,
            )
        vm.load(orderId)
        vm.onVisible()
        advanceUntilIdle()

        assertTrue(vm.uiState.value.order!!.isReserving)
        assertFalse(vm.uiState.value.order!!.canPay)

        orders.currentOrder =
            sampleOrder(version = 2, step = OrderSagaStep.ESPERANDO_PAGO, paymentId = paymentId)
        updatesFlow.emit(
            OrderUpdateNotice(
                eventId = "dddddddd-dddd-4ddd-8ddd-dddddddddddd",
                orderId = orderId,
                aggregateVersion = 2,
                orderUrl = "/api/v1/orders/$orderId",
            ),
        )
        advanceUntilIdle()

        val updated = vm.uiState.value.order!!
        assertTrue(updated.canPay)
        assertEquals(paymentId, updated.paymentId)

        vm.requestCancellation()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.order!!.cancellationPending)
        assertEquals(OrderDetailNotice.CANCELLATION_REQUESTED, vm.uiState.value.notice)
        vm.onHidden()
    }

    @Test
    fun ordersListLoadsAllCustomerOrdersWithStatusFilterAndPagination() = runTest {
        val auth = authenticatedAuth()
        val orders = FakeOrdersRepository(now)
        orders.history =
            listOf(
                OrderSummary(
                    orderId = orderId,
                    folio = "CJ-2026-0002",
                    status = OrderStatus.CONFIRMADO,
                    totalCents = 37_600L,
                    currency = "MXN",
                    createdAtMillis = now,
                    version = 3,
                    productionPending = false,
                ),
                OrderSummary(
                    orderId = secondOrderId,
                    folio = "CJ-2026-0001",
                    status = OrderStatus.ENTREGADO,
                    totalCents = 27_600L,
                    currency = "MXN",
                    createdAtMillis = now - 60_000L,
                    version = 6,
                    productionPending = false,
                ),
            )

        val vm = OrdersListViewModel(orders, auth, pageSize = 1)
        vm.onVisible()
        advanceUntilIdle()
        assertEquals(1, vm.uiState.value.orders.size)
        assertEquals("CJ-2026-0002", vm.uiState.value.orders.single().folio)
        assertTrue(vm.uiState.value.hasMore)

        vm.loadMore()
        advanceUntilIdle()
        assertEquals(2, vm.uiState.value.orders.size)
        assertFalse(vm.uiState.value.hasMore)

        vm.selectStatus(OrderStatus.ENTREGADO)
        advanceUntilIdle()
        assertEquals(OrderStatus.ENTREGADO, vm.uiState.value.selectedStatus)
        assertEquals(1, vm.uiState.value.orders.size)
        assertEquals(secondOrderId, vm.uiState.value.orders.single().orderId)
    }

    private fun authenticatedAuth(): FakeAuthRepository =
        FakeAuthRepository().apply {
            states.value =
                SessionState.Authenticated(
                    VerifiedIdentity(userId, "cliente@example.com", AppRole.CLIENT),
                )
        }

    private fun sampleOrder(
        version: Int,
        step: OrderSagaStep,
        paymentId: String?,
        cancellationPending: Boolean = false,
    ): OrderSnapshot =
        OrderSnapshot(
            orderId = orderId,
            folio = "CJ-2026-0001",
            status = OrderStatus.PENDIENTE_PAGO,
            paymentStatus = if (paymentId != null) OrderPaymentStatus.PENDING else null,
            sagaStep = step,
            cancellationPending = cancellationPending,
            productionPending = false,
            version = version,
            merchandiseCents = 27_600L,
            totalCents = 37_600L,
            currency = "MXN",
            createdAtMillis = now,
            contact = OrderContact("Ana Lopez", "ana@example.com", "5512345678"),
            lines =
                listOf(
                    AcceptedOrderLine(
                        lineId = lineId,
                        productId = productId,
                        variantId = variantId,
                        sourceDesignId = designId,
                        frozenDesignId = designId,
                        designVersion = 1,
                        productName = "Playera Clasica",
                        type = "Manga corta",
                        size = "M",
                        color = "Negro",
                        quantity = 2,
                        baseUnitPriceCents = 10_000L,
                        customizationUnitPriceCents = 3_800L,
                        lineTotalCents = 27_600L,
                    ),
                ),
            production = ProductionProgress(),
            delivery = DeliveryTerms(DeliveryMode.ENVIO, 10_000L, null),
            shipment = ShipmentProgress(ShipmentState.PENDIENTE),
            paymentId = paymentId,
            etag = "\"o-$orderId-$version\"",
        )

    private inner class FakeOrdersRepository(private val now: Long) : OrdersRepository {
        private var cartVersion = 0
        private var items = mutableListOf<CartItem>()
        var failNextCheckout: OrdersFailureReason? = null
        val checkoutKeys = mutableListOf<String>()
        var history: List<OrderSummary> = emptyList()
        var currentOrder: OrderSnapshot =
            sampleOrder(version = 0, step = OrderSagaStep.RESERVANDO, paymentId = null)

        private fun cartSnapshot() =
            CartSnapshot(
                cartId = cartId,
                state = CartState.ACTIVE,
                version = cartVersion,
                items = items.toList(),
                etag = "\"c-$cartId-$cartVersion\"",
            )

        override suspend fun openCart(): Result<CartSnapshot> = Result.success(cartSnapshot())

        override suspend fun getCart(cartId: String): Result<CartSnapshot> =
            Result.success(cartSnapshot())

        override suspend fun addCartItem(
            cartId: String,
            ifMatch: String,
            variantId: String,
            designId: String,
            quantity: Int,
            designRevision: String,
        ): Result<CartSnapshot> {
            cartVersion++
            items.add(CartItem(itemId, variantId, designId, quantity))
            return Result.success(cartSnapshot())
        }

        override suspend fun updateCartItem(
            cartId: String,
            itemId: String,
            ifMatch: String,
            variantId: String,
            designId: String,
            quantity: Int,
            designRevision: String,
        ): Result<CartSnapshot> {
            cartVersion++
            items =
                items
                    .map { if (it.itemId == itemId) it.copy(quantity = quantity) else it }
                    .toMutableList()
            return Result.success(cartSnapshot())
        }

        override suspend fun removeCartItem(
            cartId: String,
            itemId: String,
            ifMatch: String,
        ): Result<CartSnapshot> {
            cartVersion++
            items.removeAll { it.itemId == itemId }
            return Result.success(cartSnapshot())
        }

        override suspend fun createQuote(
            cartId: String,
            ifMatch: String,
            deliveryMode: DeliveryMode,
            addressId: String?,
        ): Result<QuoteSnapshot> {
            val shipping = if (deliveryMode == DeliveryMode.ENVIO) 10_000L else 0L
            val address =
                if (deliveryMode == DeliveryMode.ENVIO && addressId != null) {
                    HistoricalShippingAddress(
                        addressId = addressId,
                        recipient = "Ana Lopez",
                        street = "Reforma",
                        exteriorNumber = "120",
                        interiorNumber = null,
                        neighborhood = "Centro",
                        municipality = "Cuauhtemoc",
                        state = "CDMX",
                        postalCode = "06000",
                        country = "MX",
                        revision = "rev-1",
                    )
                } else null
            return Result.success(
                QuoteSnapshot(
                    quoteId = quoteId,
                    cartId = cartId,
                    cartVersion = cartVersion,
                    state = QuoteState.VIGENTE,
                    createdAtMillis = now,
                    expiresAtMillis = now + 300_000L,
                    merchandiseCents = 27_600L,
                    totalCents = 27_600L + shipping,
                    currency = "MXN",
                    lines =
                        items.map {
                            QuoteLine(
                                cartItemId = it.itemId,
                                productId = productId,
                                variantId = it.variantId,
                                sizeId = 1,
                                colorId = 1,
                                designId = it.designId,
                                designVersion = 1,
                                designRevision = revisionHex,
                                quantity = it.quantity,
                                baseUnitPriceCents = 10_000L,
                                customizationUnitPriceCents = 3_800L,
                                lineTotalCents = 27_600L,
                            )
                        },
                    delivery = DeliveryTerms(deliveryMode, shipping, address),
                ),
            )
        }

        override suspend fun getQuote(quoteId: String): Result<QuoteSnapshot> =
            createQuote(cartId, "\"c-$cartId-$cartVersion\"", DeliveryMode.RECOLECCION, null)

        override suspend fun checkout(
            quoteId: String,
            idempotencyKey: String,
        ): Result<CheckoutReceipt> {
            checkoutKeys.add(idempotencyKey)
            failNextCheckout?.let {
                return Result.failure(OrdersFailure(it))
            }
            return Result.success(
                CheckoutReceipt(
                    orderId = orderId,
                    folio = "CJ-2026-0001",
                    orderUrl = "/api/v1/orders/$orderId",
                ),
            )
        }

        override suspend fun listOrders(
            status: OrderStatus?,
            page: Int,
            size: Int,
        ): Result<OrderHistoryPage> {
            val filtered = if (status == null) history else history.filter { it.status == status }
            val start = (page * size).coerceAtMost(filtered.size)
            val end = (start + size).coerceAtMost(filtered.size)
            return Result.success(
                OrderHistoryPage(
                    orders = filtered.subList(start, end),
                    page = page,
                    size = size,
                    total = filtered.size.toLong(),
                ),
            )
        }

        override suspend fun getOrder(orderId: String): Result<OrderSnapshot> =
            if (orderId == this@PurchaseFlowViewModelTest.orderId) Result.success(currentOrder)
            else Result.failure(OrdersFailure(OrdersFailureReason.NOT_FOUND))

        override suspend fun cancelOrder(orderId: String, ifMatch: String): Result<OrderSnapshot> {
            currentOrder =
                currentOrder.copy(
                    cancellationPending = true,
                    sagaStep = OrderSagaStep.COMPENSANDO,
                    version = currentOrder.version + 1,
                    etag = "\"o-$orderId-${currentOrder.version + 1}\"",
                )
            return Result.success(currentOrder)
        }

        override suspend fun getOrderLinePreviews(
            orderId: String,
            lineId: String,
        ): Result<OrderLinePreviews> =
            Result.success(OrderLinePreviews(orderId, lineId, emptyList()))

        override suspend fun getOrderPreviewDownload(
            orderId: String,
            lineId: String,
            artifactId: String,
        ): Result<OrderArtifactDownload> =
            Result.failure(OrdersFailure(OrdersFailureReason.NOT_FOUND))
    }

    private class FakePersonalizationRepository(
        private val ownerId: String,
        private val variantId: String,
        private val designId: String,
        private val revisionHex: String,
    ) : PersonalizationRepository {
        override suspend fun design(id: String): Result<DesignRevision> =
            Result.success(
                DesignRevision(
                    design =
                        SavedDesign(
                            id = designId,
                            ownerId = ownerId,
                            variantId = variantId,
                            templateId = "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee",
                            status = DesignStatus.BORRADOR,
                            version = 1,
                            applications = emptyList(),
                            frontPreviewId = null,
                            backPreviewId = null,
                        ),
                    etag = "\"$revisionHex\"",
                ),
            )

        override suspend fun templates(productId: String, sizeId: Int, cursor: String?) =
            Result.success(DesignPage<TemplateHeader>(emptyList()))

        override suspend fun template(id: String) =
            Result.failure<DesignTemplate>(UnsupportedOperationException())

        override suspend fun prints(cursor: String?) =
            Result.success(DesignPage<PrintArtwork>(emptyList()))

        override suspend fun designs(cursor: String?) =
            Result.success(DesignPage<SavedDesign>(emptyList()))

        override suspend fun create(content: DesignContent) =
            Result.failure<DesignRevision>(UnsupportedOperationException())

        override suspend fun replace(id: String, etag: String, content: DesignContent) =
            Result.failure<DesignRevision>(UnsupportedOperationException())

        override suspend fun copy(id: String) =
            Result.failure<DesignRevision>(UnsupportedOperationException())

        override suspend fun upload(image: UploadImage) =
            Result.failure<OriginalImage>(UnsupportedOperationException())

        override suspend fun fileImage(id: String) =
            Result.failure<SignedDesignImage>(UnsupportedOperationException())

        override suspend fun printImage(print: PrintArtwork) =
            Result.failure<SignedDesignImage>(UnsupportedOperationException())

        override suspend fun previews(id: String) =
            Result.failure<DesignPreviews>(UnsupportedOperationException())

        override suspend fun previewImage(id: String, side: DesignSide, expectedFileId: String) =
            Result.failure<SignedDesignImage>(UnsupportedOperationException())

        override suspend fun analyze(id: String) =
            Result.failure<DesignAnalysis>(UnsupportedOperationException())
    }

    private class FakeProfileRepository(private val addressId: String) : ProfileRepository {
        private val address =
            CustomerAddress(
                id = addressId,
                fields =
                    AddressFields(
                        label = "Casa",
                        recipient = "Ana Lopez",
                        street = "Reforma",
                        exteriorNumber = "120",
                        interiorNumber = null,
                        neighborhood = "Centro",
                        municipality = "Cuauhtemoc",
                        state = "CDMX",
                        postalCode = "06000",
                        country = "MX",
                        isDefault = true,
                    ),
            )

        override suspend fun getMyAddresses(): Result<AddressBookSnapshot> =
            Result.success(AddressBookSnapshot(listOf(address), "\"rev-1\""))

        override suspend fun getMyAddress(id: String) =
            Result.success(AddressSnapshot(address, "\"rev-1\""))

        override suspend fun createMyAddress(fields: AddressFields, revision: String) =
            Result.failure<AddressSnapshot>(UnsupportedOperationException())

        override suspend fun updateMyAddress(id: String, fields: AddressFields, revision: String) =
            Result.failure<AddressSnapshot>(UnsupportedOperationException())

        override suspend fun setDefaultAddress(id: String, revision: String) =
            Result.failure<AddressSnapshot>(UnsupportedOperationException())

        override suspend fun deleteMyAddress(id: String, revision: String) =
            Result.failure<Unit>(UnsupportedOperationException())

        override suspend fun getMyProfile() =
            Result.failure<ProfileSnapshot>(UnsupportedOperationException())

        override suspend fun updateMyProfile(changes: ProfileChanges, revision: String) =
            Result.failure<ProfileSnapshot>(UnsupportedOperationException())
    }
}
