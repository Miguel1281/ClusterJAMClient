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
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PurchaseFlowViewModelTest {
    @get:Rule val mainDispatcherRule = MainDispatcherRule()

    private val userId = "11111111-1111-4111-8111-111111111111"
    private val otherUserId = "11111111-1111-4111-8111-111111111112"
    private val cartId = "22222222-2222-4222-8222-222222222222"
    private val itemId = "33333333-3333-4333-8333-333333333333"
    private val variantId = "44444444-4444-4444-8444-444444444444"
    private val designId = "55555555-5555-4555-8555-555555555555"
    private val productId = "66666666-6666-4666-8666-666666666666"
    private val quoteId = "77777777-7777-4777-8777-777777777777"
    private val orderId = "88888888-8888-4888-8888-888888888888"
    private val secondOrderId = "88888888-8888-4888-8888-888888888889"
    private val lineId = "99999999-9999-4999-8999-999999999999"
    private val artifactId = "99999999-9999-4999-8999-999999999990"
    private val paymentId = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"
    private val addressId = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb"
    private val secondAddressId = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbc"
    private val revisionHex = "b".repeat(64)
    private var currentNow = 1_700_000_000_000L

    @Test
    fun preparationFailuresStopAtTheirRetryLimitAndNetworkFailuresAreNotRetried() = runTest {
        for ((reason, expectedCalls) in
            listOf(
                OrdersFailureReason.DESIGN_NOT_READY to 11,
                OrdersFailureReason.STALE_VERSION to 3,
                OrdersFailureReason.NETWORK to 1,
            )) {
            val orders = FakeOrdersRepository()
            val vm =
                CartViewModel(
                    orders,
                    FakePersonalizationRepository(userId, variantId, designId, revisionHex),
                    FakeProfileRepository(addressId, secondAddressId),
                    authenticatedAuth(),
                    nowMillis = { currentNow },
                )
            vm.onVisible()
            advanceUntilIdle()
            orders.persistentAddFailure = reason
            assertTrue(vm.addDesignToCart(variantId, designId, 1, reuseExisting = true).isFailure)
            assertEquals(expectedCalls, orders.addCalls)
            assertFalse(vm.uiState.value.busy)
            assertFalse(vm.uiState.value.hasItems)
            vm.onHidden()
        }
    }

    @Test
    fun changedOwnerVariantTemplateOrArtworkStopsPreparationWithoutAddingAnything() = runTest {
        for (change in 0..3) {
            val orders = FakeOrdersRepository()
            val designs = FakePersonalizationRepository(userId, variantId, designId, revisionHex)
            val vm =
                CartViewModel(
                    orders,
                    designs,
                    FakeProfileRepository(addressId, secondAddressId),
                    authenticatedAuth(),
                    nowMillis = { currentNow },
                )
            vm.onVisible()
            advanceUntilIdle()
            orders.failNextAddOnce = OrdersFailureReason.DESIGN_NOT_READY
            val pending = async { vm.addDesignToCart(variantId, designId, 1, reuseExisting = true) }
            runCurrent()
            when (change) {
                0 -> designs.ownerId = otherUserId
                1 -> designs.variantId = otherUserId
                2 -> designs.templateId = otherUserId
                else ->
                    designs.selections =
                        listOf(DesignSelection("zone", "size", fileId = artifactId))
            }
            advanceUntilIdle()
            assertTrue(pending.await().isFailure)
            assertEquals(1, orders.addCalls)
            assertFalse(vm.uiState.value.hasItems)
            vm.onHidden()
        }
    }

    @Test
    fun newlyCreatedDesignWaitsForReadinessWithoutAnotherTapOrDuplicateLine() = runTest {
        val orders = FakeOrdersRepository()
        val vm =
            CartViewModel(
                orders,
                FakePersonalizationRepository(userId, variantId, designId, revisionHex),
                FakeProfileRepository(addressId, secondAddressId),
                authenticatedAuth(),
                nowMillis = { currentNow },
            )
        vm.onVisible()
        advanceUntilIdle()
        orders.failNextAddOnce = OrdersFailureReason.DESIGN_NOT_READY
        val result = vm.addDesignToCart(variantId, designId, 1, reuseExisting = true)
        assertTrue(result.isSuccess)
        assertEquals(1, result.getOrThrow().items.size)
        assertEquals(1, result.getOrThrow().items.single().quantity)
        assertNull(vm.uiState.value.error)
        vm.onHidden()
    }

    @Test
    fun cartAutomaticallyQuotesVisibleChangesAndStopsWhenEmpty() = runTest {
        val orders = FakeOrdersRepository()
        orders.seedItem(CartItem(itemId, variantId, designId, 1))
        val vm =
            CartViewModel(
                orders,
                FakePersonalizationRepository(userId, variantId, designId, revisionHex),
                FakeProfileRepository(addressId, secondAddressId),
                authenticatedAuth(),
                nowMillis = { currentNow },
            )
        vm.preloadIfNeeded()
        advanceUntilIdle()
        assertTrue(orders.quoteRequests.isEmpty())
        vm.onVisible()
        advanceUntilIdle()
        assertEquals(1, orders.quoteRequests.size)
        assertTrue(vm.uiState.value.canConfirmCheckout(currentNow))
        vm.updateItemQuantity(itemId, 3)
        assertFalse(vm.uiState.value.canConfirmCheckout(currentNow))
        advanceUntilIdle()
        assertEquals(3, vm.uiState.value.quote?.lines?.single()?.quantity)
        assertEquals(vm.uiState.value.cart?.version, vm.uiState.value.quote?.cartVersion)
        vm.updateItemQuantity(itemId, 2)
        advanceUntilIdle()
        assertEquals(2, vm.uiState.value.quote?.lines?.single()?.quantity)
        assertEquals(3, orders.quoteRequests.size)
        vm.removeItem(itemId)
        advanceUntilIdle()
        assertFalse(vm.uiState.value.hasItems)
        assertNull(vm.uiState.value.quote)
        assertEquals(3, orders.quoteRequests.size)
        vm.onHidden()
    }

    @Test
    fun deliveryChangesDiscardLateQuotesAndCoalesceAddressChanges() = runTest {
        val orders = FakeOrdersRepository()
        orders.seedItem(CartItem(itemId, variantId, designId, 1))
        var responses = 0
        orders.beforeQuoteReturn = {
            if (++responses == 1) withContext(NonCancellable) { delay(1_000L) }
        }
        val vm =
            CartViewModel(
                orders,
                FakePersonalizationRepository(userId, variantId, designId, revisionHex),
                FakeProfileRepository(addressId, secondAddressId),
                authenticatedAuth(),
                nowMillis = { currentNow },
            )
        vm.onVisible()
        advanceTimeBy(351)
        runCurrent()
        assertEquals(1, orders.quoteRequests.size)
        vm.selectDeliveryMode(DeliveryMode.ENVIO)
        runCurrent()
        assertNull(vm.uiState.value.quote)
        assertFalse(vm.uiState.value.canConfirmCheckout(currentNow))
        advanceUntilIdle()
        assertEquals(DeliveryMode.ENVIO, vm.uiState.value.quote?.delivery?.mode)
        assertEquals(addressId, vm.uiState.value.quote?.delivery?.address?.addressId)
        assertEquals(2, orders.quoteRequests.size)
        vm.selectAddress(secondAddressId)
        runCurrent()
        advanceTimeBy(100)
        vm.selectAddress(addressId)
        runCurrent()
        advanceTimeBy(100)
        vm.selectAddress(secondAddressId)
        assertNull(vm.uiState.value.quote)
        advanceUntilIdle()
        assertEquals(3, orders.quoteRequests.size)
        assertEquals(secondAddressId, orders.quoteRequests.last().second)
        assertTrue(vm.uiState.value.canConfirmCheckout(currentNow))
        vm.onHidden()
    }

    @Test
    fun automaticQuoteErrorsDoNotLoopAndShippingWaitsForAValidAddress() = runTest {
        val orders = FakeOrdersRepository()
        orders.seedItem(CartItem(itemId, variantId, designId, 1))
        orders.failNextQuote = OrdersFailureReason.NETWORK
        val profile = FakeProfileRepository(addressId, secondAddressId)
        val vm =
            CartViewModel(
                orders,
                FakePersonalizationRepository(userId, variantId, designId, revisionHex),
                profile,
                authenticatedAuth(),
                nowMillis = { currentNow },
            )
        vm.onVisible()
        advanceUntilIdle()
        assertEquals(1, orders.quoteRequests.size)
        assertEquals(OrdersFailureReason.NETWORK, vm.uiState.value.error)
        advanceTimeBy(10_000)
        runCurrent()
        assertEquals(1, orders.quoteRequests.size)
        orders.failNextQuote = null
        vm.requestQuote()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.canConfirmCheckout(currentNow))
        profile.addresses = emptyList()
        vm.selectDeliveryMode(DeliveryMode.ENVIO)
        advanceUntilIdle()
        assertEquals(2, orders.quoteRequests.size)
        assertNull(vm.uiState.value.quote)
        assertFalse(vm.uiState.value.canConfirmCheckout(currentNow))
        vm.selectDeliveryMode(DeliveryMode.RECOLECCION)
        runCurrent()
        vm.onHidden()
        advanceUntilIdle()
        assertEquals(2, orders.quoteRequests.size)
        assertFalse(vm.uiState.value.quoting)
    }

    @Test
    fun stockRejectionArrivingAfterReservationShowsAnAcknowledgedNoticeAndBlocksPayment() =
        runTest {
            val orders = FakeOrdersRepository()
            orders.currentOrder = sampleOrder(0, OrderSagaStep.RESERVANDO, null)
            val auth = authenticatedAuth()
            val vm =
                OrderDetailViewModel(
                    orders,
                    object : OrderUpdatesClient {
                        override fun observeOrder(orderId: String): Flow<OrderUpdateNotice> =
                            MutableSharedFlow()
                    },
                    auth,
                    pollIntervalMillis = 50L,
                    maxPollAttempts = 3,
                )
            vm.load(orderId)
            vm.onVisible()
            assertTrue(vm.uiState.value.order!!.isReserving)
            orders.currentOrder =
                orders.currentOrder.copy(
                    status = OrderStatus.CANCELADO,
                    sagaStep = OrderSagaStep.COMPENSADA,
                    version = 1,
                    cancellationReason = "OUT_OF_STOCK",
                )
            advanceTimeBy(100L)
            assertTrue(vm.uiState.value.stockUnavailableNotice)
            assertFalse(vm.uiState.value.order!!.canPay)
            vm.dismissStockUnavailableNotice()
            vm.refresh()
            advanceUntilIdle()
            assertFalse(vm.uiState.value.stockUnavailableNotice)
            assertTrue(vm.uiState.value.order!!.stockUnavailable)
            vm.close()
            vm.load(orderId)
            advanceUntilIdle()
            assertTrue(vm.uiState.value.stockUnavailableNotice)
            auth.states.value = SessionState.Unauthenticated
            assertFalse(vm.uiState.value.stockUnavailableNotice)
            vm.onHidden()
        }

    @Test
    fun payNowReusesTheExistingLineAndUpdatesTheChosenQuantityBeforeQuoting() = runTest {
        val orders = FakeOrdersRepository()
        val vm =
            CartViewModel(
                orders,
                FakePersonalizationRepository(userId, variantId, designId, revisionHex),
                FakeProfileRepository(addressId, secondAddressId),
                authenticatedAuth(),
                nowMillis = { currentNow },
            )
        vm.onVisible()
        advanceUntilIdle()
        val added = vm.addDesignToCart(variantId, designId, 2).getOrThrow()
        val reused = vm.addDesignToCart(variantId, designId, 2, reuseExisting = true).getOrThrow()
        assertEquals(added.version, reused.version)
        assertEquals(1, reused.items.size)
        val changed = vm.addDesignToCart(variantId, designId, 3, reuseExisting = true).getOrThrow()
        assertEquals(1, changed.items.size)
        assertEquals(3, changed.items.single().quantity)
        assertEquals(added.version + 1, changed.version)
        vm.requestQuote()
        advanceUntilIdle()
        assertNotNull(vm.uiState.value.quote)
        vm.onHidden()
    }

    @Test
    fun cartToCheckoutReusesIdempotencyKeyOnRetryAndHandlesMutations() = runTest {
        val auth = authenticatedAuth()
        val orders = FakeOrdersRepository()
        val personalization =
            FakePersonalizationRepository(userId, variantId, designId, revisionHex)
        val profile = FakeProfileRepository(addressId, secondAddressId)

        val vm =
            CartViewModel(
                ordersRepository = orders,
                personalizationRepository = personalization,
                profileRepository = profile,
                auth = auth,
                nowMillis = { currentNow },
            )
        vm.onVisible()
        advanceUntilIdle()
        assertEquals(cartId, vm.uiState.value.cart?.cartId)

        // Add with stale-version recovery retry
        orders.failNextAddOnce = OrdersFailureReason.STALE_VERSION
        val added = vm.addDesignToCart(variantId, designId, 2)
        assertTrue(added.isSuccess)
        assertEquals(2, vm.uiState.value.cartBadgeCount)
        assertEquals(CartNotice.ITEM_ADDED, vm.uiState.value.notice)

        // Update item quantity
        vm.updateItemQuantity(itemId, 4)
        advanceUntilIdle()
        assertEquals(4, vm.uiState.value.cartBadgeCount)
        assertEquals(CartNotice.ITEM_UPDATED, vm.uiState.value.notice)

        // Compose the cart garment locally and resolve the original artwork while authenticated.
        assertNotNull(vm.uiState.value.itemVisuals[designId]?.garmentPreview)
        assertTrue(
            vm.resolveArtwork(DesignSelection("zone", "size", fileId = artifactId)).isSuccess,
        )

        // Select shipping & change address
        vm.selectDeliveryMode(DeliveryMode.ENVIO)
        advanceUntilIdle()
        assertEquals(addressId, vm.uiState.value.selectedAddressId)
        assertTrue(vm.uiState.value.selectedAddressSupported)
        vm.selectAddress(secondAddressId)
        assertEquals(secondAddressId, vm.uiState.value.selectedAddressId)
        vm.selectAddress(addressId)

        vm.requestQuote()
        advanceUntilIdle()
        assertEquals(37_600L, vm.uiState.value.quote?.totalCents)
        assertTrue(vm.uiState.value.canConfirmCheckout(currentNow))

        // Transient 503 failure keeps Idempotency-Key
        orders.failNextCheckout = OrdersFailureReason.UNAVAILABLE
        vm.confirmCheckout()
        advanceUntilIdle()
        assertEquals(OrdersFailureReason.UNAVAILABLE, vm.uiState.value.error)
        assertEquals(1, orders.checkoutKeys.size)

        // Retry reuses exact Idempotency-Key and succeeds
        orders.failNextCheckout = null
        vm.confirmCheckout()
        advanceUntilIdle()
        assertEquals(2, orders.checkoutKeys.size)
        assertEquals(orders.checkoutKeys[0], orders.checkoutKeys[1])
        assertEquals(orderId, vm.uiState.value.completedCheckout?.orderId)
        vm.consumeCompletedCheckout()
        assertNull(vm.uiState.value.completedCheckout)

        // Remove item via quantity <= 0
        vm.addDesignToCart(variantId, designId, 1)
        advanceUntilIdle()
        vm.updateItemQuantity(itemId, 0)
        advanceUntilIdle()
        assertFalse(vm.uiState.value.hasItems)
        assertEquals(CartNotice.ITEM_REMOVED, vm.uiState.value.notice)
        vm.clearFeedback()
        assertNull(vm.uiState.value.notice)
        vm.onHidden()
    }

    @Test
    fun cartViewModelHandlesErrorsExpiredQuotesAndSessionChanges() = runTest {
        val auth = authenticatedAuth()
        val orders = FakeOrdersRepository()
        val personalization =
            FakePersonalizationRepository(userId, variantId, designId, revisionHex)
        val profile = FakeProfileRepository(addressId, secondAddressId)
        val vm =
            CartViewModel(
                ordersRepository = orders,
                personalizationRepository = personalization,
                profileRepository = profile,
                auth = auth,
                nowMillis = { currentNow },
            )
        vm.onVisible()
        advanceUntilIdle()
        vm.addDesignToCart(variantId, designId, 1)
        advanceUntilIdle()

        // Address loading failure
        profile.failAddresses = true
        vm.selectDeliveryMode(DeliveryMode.ENVIO)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.addressesError)
        profile.failAddresses = false
        vm.selectDeliveryMode(DeliveryMode.RECOLECCION)

        // Stale cart on quote triggers cart refresh
        orders.failNextQuote = OrdersFailureReason.STALE_VERSION
        vm.requestQuote()
        advanceUntilIdle()
        assertEquals(CartNotice.CART_REFRESHED, vm.uiState.value.notice)

        // Successful quote then expire it before checkout
        orders.failNextQuote = null
        vm.requestQuote()
        advanceUntilIdle()
        currentNow += 400_000L
        vm.confirmCheckout()
        assertEquals(CartNotice.QUOTE_EXPIRED, vm.uiState.value.notice)
        assertNull(vm.uiState.value.quote)

        // Re-quote and fail checkout with PROFILE_INCOMPLETE and QUOTE_CHANGED
        vm.requestQuote()
        advanceUntilIdle()
        orders.failNextCheckout = OrdersFailureReason.PROFILE_INCOMPLETE
        vm.confirmCheckout()
        advanceUntilIdle()
        assertEquals(OrdersFailureReason.PROFILE_INCOMPLETE, vm.uiState.value.error)
        assertNotNull(vm.uiState.value.quote)

        orders.failNextCheckout = OrdersFailureReason.SHIPPING_ADDRESS_CHANGED
        vm.confirmCheckout()
        advanceUntilIdle()
        assertEquals(OrdersFailureReason.SHIPPING_ADDRESS_CHANGED, vm.uiState.value.error)
        assertTrue(vm.uiState.value.quoteMatchesSelection(currentNow))

        // Session invalidation & user switch wipe private state
        auth.states.value = SessionState.Checking
        advanceUntilIdle()
        assertNull(vm.uiState.value.cart)
        auth.states.value =
            SessionState.Authenticated(
                VerifiedIdentity(otherUserId, "other@example.com", AppRole.CLIENT),
            )
        advanceUntilIdle()
        auth.states.value = SessionState.Unauthenticated
        advanceUntilIdle()
        assertNull(vm.uiState.value.cart)
        assertTrue(
            vm.resolveArtwork(DesignSelection("zone", "size", fileId = artifactId)).isFailure,
        )
    }

    @Test
    fun orderDetailKeepsPollingUntilTheRequestedPaymentBecomesAvailable() = runTest {
        val orders = FakeOrdersRepository()
        orders.currentOrder =
            sampleOrder(version = 0, step = OrderSagaStep.ESPERANDO_PAGO, paymentId = null)
        val vm =
            OrderDetailViewModel(
                orders,
                object : OrderUpdatesClient {
                    override fun observeOrder(orderId: String): Flow<OrderUpdateNotice> =
                        MutableSharedFlow()
                },
                authenticatedAuth(),
                pollIntervalMillis = 50L,
                maxPollAttempts = 3,
            )
        vm.load(orderId)
        vm.onVisible()
        advanceTimeBy(60L)
        assertTrue(vm.uiState.value.order!!.isTransitional)
        assertFalse(vm.uiState.value.order!!.canPay)
        orders.currentOrder =
            sampleOrder(version = 1, step = OrderSagaStep.ESPERANDO_PAGO, paymentId = paymentId)
        advanceTimeBy(60L)
        assertTrue(vm.uiState.value.order!!.canPay)
        assertEquals(paymentId, vm.uiState.value.order!!.paymentId)
        vm.onHidden()
    }

    @Test
    fun orderDetailHandlesRealtimeUpdatesPollingCancellationPreviewsAndSessionChanges() = runTest {
        val auth = authenticatedAuth()
        val orders = FakeOrdersRepository()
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
                pollIntervalMillis = 50L,
                maxPollAttempts = 3,
            )

        // Invalid UUID returns NOT_FOUND immediately
        vm.load("bad-uuid")
        assertEquals(OrdersFailureReason.NOT_FOUND, vm.uiState.value.error)

        // Valid load starts in RESERVANDO
        vm.load(orderId)
        vm.onVisible()
        advanceTimeBy(10L)
        assertTrue(vm.uiState.value.order!!.isReserving)
        assertFalse(vm.uiState.value.order!!.canPay)

        // Polling picks up transition to ESPERANDO_PAGO with paymentId
        orders.currentOrder =
            sampleOrder(version = 1, step = OrderSagaStep.ESPERANDO_PAGO, paymentId = paymentId)
        advanceTimeBy(100L)
        assertTrue(vm.uiState.value.order!!.canPay)
        assertEquals(paymentId, vm.uiState.value.order!!.paymentId)

        // WebSocket version bump triggers authoritative refresh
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
        assertEquals(2, vm.uiState.value.order!!.version)

        // Previews & download URL
        vm.openLinePreviews(lineId)
        advanceUntilIdle()
        assertEquals(1, vm.uiState.value.linePreviews?.previews?.size)
        val download = vm.resolvePreviewDownload(lineId, artifactId)
        assertTrue(download.isSuccess)
        vm.closeLinePreviews()
        assertNull(vm.uiState.value.previewDialogLineId)

        // Stale ETag on cancel refreshes order
        orders.failNextCancel = OrdersFailureReason.STALE_VERSION
        vm.requestCancellation()
        advanceUntilIdle()
        assertEquals(OrderDetailNotice.VERSION_REFRESHED, vm.uiState.value.notice)

        // Successful cancel
        orders.failNextCancel = null
        vm.requestCancellation()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.order!!.cancellationPending)
        assertEquals(OrderDetailNotice.CANCELLATION_REQUESTED, vm.uiState.value.notice)

        // Session logout clears state
        auth.states.value = SessionState.Unauthenticated
        advanceUntilIdle()
        assertNull(vm.uiState.value.order)
        assertTrue(vm.resolvePreviewDownload(lineId, artifactId).isFailure)
        vm.onHidden()
    }

    @Test
    fun ordersListLoadsCustomerOrdersWithStatusFilterPaginationErrorsAndSessionReset() = runTest {
        val auth = authenticatedAuth()
        val orders = FakeOrdersRepository()
        orders.history =
            listOf(
                OrderSummary(
                    orderId = orderId,
                    folio = "CJ-2026-0002",
                    status = OrderStatus.CONFIRMADO,
                    totalCents = 37_600L,
                    currency = "MXN",
                    createdAtMillis = currentNow,
                    version = 3,
                    productionPending = false,
                ),
                OrderSummary(
                    orderId = secondOrderId,
                    folio = "CJ-2026-0001",
                    status = OrderStatus.ENTREGADO,
                    totalCents = 27_600L,
                    currency = "MXN",
                    createdAtMillis = currentNow - 60_000L,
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

        // Pagination failure keeps existing items and sets error
        orders.failNextList = OrdersFailureReason.NETWORK
        vm.loadMore()
        advanceUntilIdle()
        assertEquals(OrdersFailureReason.NETWORK, vm.uiState.value.error)
        assertEquals(1, vm.uiState.value.orders.size)

        // Pagination success appends next page
        orders.failNextList = null
        vm.loadMore()
        advanceUntilIdle()
        assertEquals(2, vm.uiState.value.orders.size)
        assertFalse(vm.uiState.value.hasMore)

        // Status filter
        vm.selectStatus(OrderStatus.ENTREGADO)
        advanceUntilIdle()
        assertEquals(OrderStatus.ENTREGADO, vm.uiState.value.selectedStatus)
        assertEquals(1, vm.uiState.value.orders.size)
        assertEquals(secondOrderId, vm.uiState.value.orders.single().orderId)

        // Refresh failure
        orders.failNextList = OrdersFailureReason.UNAVAILABLE
        vm.refresh()
        advanceUntilIdle()
        assertEquals(OrdersFailureReason.UNAVAILABLE, vm.uiState.value.error)

        // Session checking & logout clear list
        orders.failNextList = null
        auth.states.value = SessionState.Checking
        advanceUntilIdle()
        assertTrue(vm.uiState.value.orders.isEmpty())
        auth.states.value = SessionState.Unauthenticated
        advanceUntilIdle()
        vm.onHidden()
    }

    @Test
    fun ordersListSkipsOnlyStockCancellationsOnRefreshPaginationAndCanceledFilter() = runTest {
        val orders = FakeOrdersRepository()
        val confirmed =
            OrderSummary(
                orderId,
                "JAM-1",
                OrderStatus.CONFIRMADO,
                33000L,
                "MXN",
                currentNow,
                1,
                false,
            )
        val canceled =
            confirmed.copy(status = OrderStatus.CANCELADO, cancellationReason = "OUT_OF_STOCK")
        orders.history =
            listOf(
                canceled.copy(orderId = "canceled-1"),
                confirmed,
                canceled.copy(orderId = "canceled-2"),
                canceled.copy(orderId = "canceled-3"),
                confirmed.copy(orderId = secondOrderId, status = OrderStatus.ENTREGADO),
                canceled.copy(
                    orderId = "customer-canceled",
                    cancellationReason = "CUSTOMER_CANCELLED",
                ),
                canceled.copy(orderId = "canceled-4", cancellationReason = null),
            )
        val vm = OrdersListViewModel(orders, authenticatedAuth(), pageSize = 1)
        vm.onVisible()
        advanceUntilIdle()
        assertEquals(listOf(orderId), vm.uiState.value.orders.map { it.orderId })
        assertEquals(1, vm.uiState.value.page)
        assertTrue(vm.uiState.value.hasMore)

        vm.loadMore()
        advanceUntilIdle()
        assertEquals(listOf(orderId, secondOrderId), vm.uiState.value.orders.map { it.orderId })
        assertEquals(4, vm.uiState.value.page)
        assertTrue(vm.uiState.value.hasMore)

        vm.loadMore()
        advanceUntilIdle()
        assertEquals("customer-canceled", vm.uiState.value.orders.last().orderId)
        assertEquals(5, vm.uiState.value.page)
        assertTrue(vm.uiState.value.hasMore)

        vm.loadMore()
        advanceUntilIdle()
        assertEquals(
            listOf(orderId, secondOrderId, "customer-canceled", "canceled-4"),
            vm.uiState.value.orders.map { it.orderId },
        )
        assertFalse(vm.uiState.value.hasMore)

        vm.selectStatus(OrderStatus.CANCELADO)
        advanceUntilIdle()
        assertEquals(listOf("customer-canceled"), vm.uiState.value.orders.map { it.orderId })
        vm.loadMore()
        advanceUntilIdle()
        assertEquals(
            listOf("customer-canceled", "canceled-4"),
            vm.uiState.value.orders.map { it.orderId },
        )

        orders.history =
            orders.history.map {
                it.copy(status = OrderStatus.CANCELADO, cancellationReason = "OUT_OF_STOCK")
            }
        vm.refresh()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.orders.isEmpty())
        assertFalse(vm.uiState.value.hasMore)
        assertFalse(vm.uiState.value.refreshing)
        assertNull(vm.uiState.value.error)
        vm.onHidden()
    }

    @Test
    fun cartViewModelPreloadPopulatesBadgeOnceAndResetsOnUserSwitch() = runTest {
        val auth = authenticatedAuth()
        val ordersRepo = FakeOrdersRepository()
        ordersRepo.seedItem(CartItem(itemId, variantId, designId, 3))
        val profileRepo = FakeProfileRepository(addressId, secondAddressId)
        val personalizationRepo =
            FakePersonalizationRepository(userId, variantId, designId, revisionHex)
        val vm =
            CartViewModel(
                ordersRepository = ordersRepo,
                personalizationRepository = personalizationRepo,
                profileRepository = profileRepo,
                auth = auth,
                nowMillis = { currentNow },
            )

        // Disabled preload (before onboarding completes) is a no-op
        vm.preloadIfNeeded(enabled = false)
        advanceUntilIdle()
        assertEquals(0, ordersRepo.openCartCalls)
        assertEquals(0, vm.uiState.value.cartBadgeCount)

        // Enabled preload loads active cart and exposes badge immediately
        vm.preloadIfNeeded(enabled = true)
        advanceUntilIdle()
        assertEquals(1, ordersRepo.openCartCalls)
        assertEquals(3, vm.uiState.value.cartBadgeCount)

        // Repeated preload while cart is already loaded is a no-op
        vm.preloadIfNeeded(enabled = true)
        advanceUntilIdle()
        assertEquals(1, ordersRepo.openCartCalls)

        // When unauthenticated, preload does nothing
        auth.states.value = SessionState.Unauthenticated
        advanceUntilIdle()
        vm.preloadIfNeeded(enabled = true)
        advanceUntilIdle()
        assertEquals(1, ordersRepo.openCartCalls)

        // When a different user signs in, preload loads the new user's cart
        auth.states.value =
            SessionState.Authenticated(
                VerifiedIdentity(
                    "cccccccc-cccc-4ccc-8ccc-cccccccccccc",
                    "other@example.com",
                    AppRole.CLIENT,
                ),
            )
        advanceUntilIdle()
        vm.preloadIfNeeded(enabled = true)
        advanceUntilIdle()
        assertEquals(2, ordersRepo.openCartCalls)
        assertEquals(3, vm.uiState.value.cartBadgeCount)

        // When screen is already visible, preload is a no-op
        vm.onVisible()
        advanceUntilIdle()
        val callsAfterVisible = ordersRepo.openCartCalls
        vm.preloadIfNeeded(enabled = true)
        advanceUntilIdle()
        assertEquals(callsAfterVisible, ordersRepo.openCartCalls)
        vm.onHidden()
    }

    @Test
    fun cartViewModelCoversRefreshFailuresMutationErrorsAndAddressFallbacks() = runTest {
        val auth = authenticatedAuth()
        val ordersRepo = FakeOrdersRepository()
        val profileRepo = FakeProfileRepository(addressId, secondAddressId)
        val personalizationRepo =
            FakePersonalizationRepository(userId, variantId, designId, revisionHex)
        val vm =
            CartViewModel(
                ordersRepository = ordersRepo,
                personalizationRepository = personalizationRepo,
                profileRepository = profileRepo,
                auth = auth,
                nowMillis = { currentNow },
            )

        // OpenCart failure surfaces error
        ordersRepo.failNextOpenCart = OrdersFailureReason.NETWORK
        vm.onVisible()
        advanceUntilIdle()
        assertEquals(OrdersFailureReason.NETWORK, vm.uiState.value.error)

        // Recover and add item, create valid quote, then refresh keeps valid quote
        ordersRepo.failNextOpenCart = null
        vm.refresh()
        advanceUntilIdle()
        assertTrue(vm.addDesignToCart(variantId, designId, 2).isSuccess)
        advanceUntilIdle()
        vm.requestQuote()
        advanceUntilIdle()
        assertNotNull(vm.uiState.value.quote)
        vm.refresh()
        advanceUntilIdle()
        assertNotNull(vm.uiState.value.quote)

        // Update item failure & stale version failure
        ordersRepo.failNextUpdate = OrdersFailureReason.STALE_VERSION
        vm.updateItemQuantity(itemId, 3)
        advanceUntilIdle()
        assertEquals(OrdersFailureReason.STALE_VERSION, vm.uiState.value.error)
        ordersRepo.failNextUpdate = null

        // Remove item failure
        ordersRepo.failNextRemove = OrdersFailureReason.NETWORK
        vm.removeItem(itemId)
        advanceUntilIdle()
        assertEquals(OrdersFailureReason.NETWORK, vm.uiState.value.error)
        ordersRepo.failNextRemove = null

        // addDesignToCart non-stale failure
        ordersRepo.failNextAddOnce = OrdersFailureReason.CONFLICT
        val dup = vm.addDesignToCart(variantId, designId, 1)
        assertTrue(dup.isFailure)
        assertEquals(OrdersFailureReason.CONFLICT, vm.uiState.value.error)

        // Non-default supported MX address fallback when default is unsupported US address
        profileRepo.addresses =
            listOf(
                CustomerAddress(
                    id = "addr-us-default",
                    fields =
                        AddressFields(
                            label = "US",
                            recipient = "Ana",
                            street = "Main",
                            exteriorNumber = "1",
                            interiorNumber = null,
                            neighborhood = "Center",
                            municipality = "Austin",
                            state = "TX",
                            postalCode = "78701",
                            country = "US",
                            isDefault = true,
                        ),
                ),
                CustomerAddress(
                    id = "addr-mx-secondary",
                    fields =
                        AddressFields(
                            label = "MX",
                            recipient = "Ana",
                            street = "Reforma",
                            exteriorNumber = "10",
                            interiorNumber = null,
                            neighborhood = "Centro",
                            municipality = "Cuauhtemoc",
                            state = "CDMX",
                            postalCode = "06000",
                            country = "MX",
                            isDefault = false,
                        ),
                ),
            )
        vm.selectDeliveryMode(DeliveryMode.ENVIO)
        advanceUntilIdle()
        assertEquals("addr-mx-secondary", vm.uiState.value.selectedAddressId)

        // Only unsupported address -> falls back to first address
        profileRepo.addresses = profileRepo.addresses.take(1)
        vm.loadAddresses()
        advanceUntilIdle()
        assertEquals("addr-us-default", vm.uiState.value.selectedAddressId)
    }

    @Test
    fun orderDetailViewModelCoversReloadFailuresAndSessionTransitions() = runTest {
        val auth = authenticatedAuth()
        val ordersRepo = FakeOrdersRepository()
        val wsClient =
            object : OrderUpdatesClient {
                override fun observeOrder(orderId: String): Flow<OrderUpdateNotice> =
                    MutableSharedFlow()
            }
        val vm = OrderDetailViewModel(ordersRepo, wsClient, auth)

        // Visible before load -> load triggers refresh + realtime immediately
        vm.onVisible()
        ordersRepo.currentOrder =
            sampleOrder(version = 1, step = OrderSagaStep.ESPERANDO_PAGO, paymentId = paymentId)
        vm.load(orderId)
        advanceUntilIdle()
        assertEquals(1, vm.uiState.value.order?.version)

        // Reload same orderId refreshes cleanly
        ordersRepo.currentOrder =
            sampleOrder(version = 2, step = OrderSagaStep.ESPERANDO_PAGO, paymentId = paymentId)
        vm.load(orderId)
        advanceUntilIdle()
        assertEquals(2, vm.uiState.value.order?.version)

        // Refresh failure surfaces error
        ordersRepo.failNextGetOrder = OrdersFailureReason.NETWORK
        vm.refresh()
        advanceUntilIdle()
        assertEquals(OrdersFailureReason.NETWORK, vm.uiState.value.error)
        ordersRepo.failNextGetOrder = null

        // Previews failure surfaces previewError
        ordersRepo.failNextPreviews = OrdersFailureReason.UNAVAILABLE
        vm.openLinePreviews(lineId)
        advanceUntilIdle()
        assertEquals(OrdersFailureReason.UNAVAILABLE, vm.uiState.value.previewError)
        ordersRepo.failNextPreviews = null

        // Session enters Checking -> resets loading and resolvePreviewDownload fails
        auth.states.value = SessionState.Checking
        advanceUntilIdle()
        assertTrue(vm.uiState.value.loading)
        assertTrue(vm.resolvePreviewDownload(lineId, artifactId).isFailure)

        // Re-authenticates -> automatically reloads active order while visible
        auth.states.value =
            SessionState.Authenticated(
                VerifiedIdentity(userId, "cliente@example.com", AppRole.CLIENT),
            )
        advanceUntilIdle()
        assertEquals(2, vm.uiState.value.order?.version)

        // AccessDenied closes state cleanly
        auth.states.value =
            SessionState.AccessDenied(
                com.clusterjam.mobile.features.auth.domain.model.AuthFailure("FORBIDDEN"),
            )
        advanceUntilIdle()
        assertNull(vm.uiState.value.order)
        vm.onHidden()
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
            createdAtMillis = currentNow,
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

    private inner class FakeOrdersRepository : OrdersRepository {
        private var cartVersion = 0
        private var items = mutableListOf<CartItem>()
        var openCartCalls = 0
        var failNextOpenCart: OrdersFailureReason? = null
        var failNextAddOnce: OrdersFailureReason? = null
        var persistentAddFailure: OrdersFailureReason? = null
        var addCalls = 0
        var failNextUpdate: OrdersFailureReason? = null
        var failNextRemove: OrdersFailureReason? = null
        var failNextQuote: OrdersFailureReason? = null
        val quoteRequests = mutableListOf<Triple<DeliveryMode, String?, Int>>()
        var beforeQuoteReturn: suspend () -> Unit = {}
        var failNextCheckout: OrdersFailureReason? = null
        var failNextCancel: OrdersFailureReason? = null
        var failNextList: OrdersFailureReason? = null
        var failNextGetOrder: OrdersFailureReason? = null
        var failNextPreviews: OrdersFailureReason? = null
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

        fun seedItem(item: CartItem) {
            cartVersion++
            items.add(item)
        }

        override suspend fun openCart(): Result<CartSnapshot> {
            openCartCalls++
            return failNextOpenCart?.let { Result.failure(OrdersFailure(it)) }
                ?: Result.success(cartSnapshot())
        }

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
            addCalls++
            persistentAddFailure?.let {
                return Result.failure(OrdersFailure(it))
            }
            failNextAddOnce?.let { reason ->
                failNextAddOnce = null
                return Result.failure(OrdersFailure(reason))
            }
            cartVersion++
            items.removeAll { it.itemId == itemId }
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
            failNextUpdate?.let {
                return Result.failure(OrdersFailure(it))
            }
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
            failNextRemove?.let {
                return Result.failure(OrdersFailure(it))
            }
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
            quoteRequests.add(Triple(deliveryMode, addressId, cartVersion))
            failNextQuote?.let {
                return Result.failure(OrdersFailure(it))
            }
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
                        createdAtMillis = currentNow,
                        expiresAtMillis = currentNow + 300_000L,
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
                    )
                    .also { beforeQuoteReturn() },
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
            failNextList?.let {
                return Result.failure(OrdersFailure(it))
            }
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

        override suspend fun getOrder(orderId: String): Result<OrderSnapshot> {
            failNextGetOrder?.let {
                return Result.failure(OrdersFailure(it))
            }
            return if (orderId == this@PurchaseFlowViewModelTest.orderId)
                Result.success(currentOrder)
            else Result.failure(OrdersFailure(OrdersFailureReason.NOT_FOUND))
        }

        override suspend fun cancelOrder(orderId: String, ifMatch: String): Result<OrderSnapshot> {
            failNextCancel?.let {
                return Result.failure(OrdersFailure(it))
            }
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
        ): Result<OrderLinePreviews> {
            failNextPreviews?.let {
                return Result.failure(OrdersFailure(it))
            }
            return Result.success(
                OrderLinePreviews(
                    orderId,
                    lineId,
                    listOf(
                        OrderPreviewArtifact(
                            artifactId = artifactId,
                            face = OrderPreviewFace.FRENTE,
                            mimeType = "image/png",
                            widthPx = 500,
                            heightPx = 650,
                            sizeBytes = 12_345L,
                        ),
                    ),
                ),
            )
        }

        override suspend fun getOrderPreviewDownload(
            orderId: String,
            lineId: String,
            artifactId: String,
        ): Result<OrderArtifactDownload> =
            Result.success(
                OrderArtifactDownload(
                    artifactId = artifactId,
                    downloadUrl =
                        "https://storage.supabase.co/object/sign/previews/front.png?token=ok",
                    expiresAtMillis = currentNow + 60_000L,
                ),
            )
    }

    private class FakePersonalizationRepository(
        var ownerId: String,
        var variantId: String,
        private val designId: String,
        private val revisionHex: String,
    ) : PersonalizationRepository {
        var templateId = "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee"
        var selections = emptyList<DesignSelection>()

        override suspend fun design(id: String): Result<DesignRevision> =
            Result.success(
                DesignRevision(
                    design =
                        SavedDesign(
                            id = designId,
                            ownerId = ownerId,
                            variantId = variantId,
                            templateId = templateId,
                            status = DesignStatus.BORRADOR,
                            version = 1,
                            applications = selections,
                            frontPreviewId = "99999999-9999-4999-8999-999999999990",
                            backPreviewId = null,
                        ),
                    etag = "\"$revisionHex\"",
                ),
            )

        override suspend fun templates(productId: String, sizeId: Int, cursor: String?) =
            Result.success(DesignPage<TemplateHeader>(emptyList()))

        override suspend fun template(id: String) =
            Result.success(
                DesignTemplate(
                    id,
                    variantId,
                    1,
                    1,
                    true,
                    Dimensions(500.0, 650.0),
                    Dimensions(500.0, 650.0),
                    emptyList(),
                ),
            )

        override suspend fun sourceGeometry(selection: DesignSelection) =
            Result.success(ImageGeometry(1000, 1000))

        override suspend fun prints(cursor: String?) =
            Result.success(DesignPage<PrintArtwork>(emptyList()))

        override suspend fun designs(cursor: String?) =
            Result.success(DesignPage<SavedDesign>(emptyList()))

        override suspend fun create(content: DesignContent) =
            Result.failure<DesignRevision>(UnsupportedOperationException())

        override suspend fun createPurchase(content: DesignContent) =
            Result.failure<DesignRevision>(UnsupportedOperationException())

        override suspend fun replace(id: String, etag: String, content: DesignContent) =
            Result.failure<DesignRevision>(UnsupportedOperationException())

        override suspend fun copy(id: String) =
            Result.failure<DesignRevision>(UnsupportedOperationException())

        override suspend fun upload(image: UploadImage) =
            Result.failure<OriginalImage>(UnsupportedOperationException())

        override suspend fun fileImage(id: String) =
            Result.success(SignedDesignImage(id, "https://images.example.test/$id", Long.MAX_VALUE))

        override suspend fun printImage(print: PrintArtwork) =
            Result.failure<SignedDesignImage>(UnsupportedOperationException())

        override suspend fun previews(id: String) =
            Result.failure<DesignPreviews>(UnsupportedOperationException())

        override suspend fun previewImage(id: String, side: DesignSide, expectedFileId: String) =
            Result.success(
                SignedDesignImage(
                    expectedFileId,
                    "https://storage.supabase.co/object/sign/previews/front.png?token=ok",
                    2_000_000_000_000L,
                ),
            )

        override suspend fun analyze(id: String) =
            Result.failure<DesignAnalysis>(UnsupportedOperationException())
    }

    private class FakeProfileRepository(
        private val addressId: String,
        private val secondAddressId: String,
    ) : ProfileRepository {
        var failAddresses = false
        var addresses =
            listOf(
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
                ),
                CustomerAddress(
                    id = secondAddressId,
                    fields =
                        AddressFields(
                            label = "Oficina",
                            recipient = "Ana Lopez",
                            street = "Insurgentes",
                            exteriorNumber = "45",
                            interiorNumber = "3A",
                            neighborhood = "Roma",
                            municipality = "Cuauhtemoc",
                            state = "CDMX",
                            postalCode = "06700",
                            country = "MX",
                            isDefault = false,
                        ),
                ),
            )

        override suspend fun getMyAddresses(): Result<AddressBookSnapshot> =
            if (failAddresses) Result.failure(ProfileFailure("SERVICE_UNAVAILABLE", 503))
            else Result.success(AddressBookSnapshot(addresses, "\"rev-1\""))

        override suspend fun getMyAddress(id: String) =
            Result.success(AddressSnapshot(addresses.first(), "\"rev-1\""))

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
