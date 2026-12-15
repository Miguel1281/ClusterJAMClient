package com.clusterjam.mobile.features.orders

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.clusterjam.mobile.R
import com.clusterjam.mobile.core.ui.theme.ClusterJAMClientTheme
import com.clusterjam.mobile.features.orders.domain.*
import com.clusterjam.mobile.features.orders.presentation.*
import com.clusterjam.mobile.features.profile.domain.model.AddressFields
import com.clusterjam.mobile.features.profile.domain.model.CustomerAddress
import com.clusterjam.mobile.testutils.pullToRefresh
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "es-rMX-w412dp-h915dp")
class OrdersScreensJvmTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val cartId = "11111111-1111-4111-8111-111111111111"
    private val itemId = "22222222-2222-4222-8222-222222222222"
    private val variantId = "33333333-3333-4333-8333-333333333333"
    private val designId = "44444444-4444-4444-8444-444444444444"
    private val productId = "55555555-5555-4555-8555-555555555555"
    private val quoteId = "66666666-6666-4666-8666-666666666666"
    private val orderId = "77777777-7777-4777-8777-777777777777"
    private val lineId = "88888888-8888-4888-8888-888888888888"
    private val frontArtifactId = "99999999-9999-4999-8999-999999999991"
    private val backArtifactId = "99999999-9999-4999-8999-999999999992"
    private val paymentId = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"
    private val addressId = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb"
    private val now = 1_700_000_000_000L

    private fun str(id: Int, vararg args: Any): String = compose.activity.getString(id, *args)

    private fun sampleAddress(country: String = "MX", postal: String = "06000") =
        CustomerAddress(
            id = addressId,
            fields =
                AddressFields(
                    label = "Casa",
                    recipient = "Ana Lopez",
                    street = "Reforma",
                    exteriorNumber = "120",
                    interiorNumber = "2A",
                    neighborhood = "Centro",
                    municipality = "Cuauhtemoc",
                    state = "CDMX",
                    postalCode = postal,
                    country = country,
                    isDefault = true,
                ),
        )

    private fun sampleHistoricalAddress() =
        HistoricalShippingAddress(
            addressId = addressId,
            recipient = "Ana Lopez",
            street = "Reforma",
            exteriorNumber = "120",
            interiorNumber = "2A",
            neighborhood = "Centro",
            municipality = "Cuauhtemoc",
            state = "CDMX",
            postalCode = "06000",
            country = "MX",
            revision = "rev-1",
        )

    private fun sampleCart() =
        CartSnapshot(
            cartId = cartId,
            state = CartState.ACTIVE,
            version = 1,
            items = listOf(CartItem(itemId, variantId, designId, 2)),
            etag = "\"c-$cartId-1\"",
        )

    private fun sampleQuote(
        mode: DeliveryMode = DeliveryMode.ENVIO,
        expiresAtMillis: Long = now + 180_000L,
    ): QuoteSnapshot {
        val shipping = if (mode == DeliveryMode.ENVIO) 10_000L else 0L
        return QuoteSnapshot(
            quoteId = quoteId,
            cartId = cartId,
            cartVersion = 1,
            state = QuoteState.VIGENTE,
            createdAtMillis = now,
            expiresAtMillis = expiresAtMillis,
            merchandiseCents = 27_600L,
            totalCents = 27_600L + shipping,
            currency = "MXN",
            lines =
                listOf(
                    QuoteLine(
                        cartItemId = itemId,
                        productId = productId,
                        variantId = variantId,
                        sizeId = 1,
                        colorId = 1,
                        designId = designId,
                        designVersion = 2,
                        designRevision = "a".repeat(64),
                        quantity = 2,
                        baseUnitPriceCents = 10_000L,
                        customizationUnitPriceCents = 3_800L,
                        lineTotalCents = 27_600L,
                    ),
                ),
            delivery =
                DeliveryTerms(
                    mode = mode,
                    shippingCents = shipping,
                    address = if (mode == DeliveryMode.ENVIO) sampleHistoricalAddress() else null,
                ),
        )
    }

    private fun sampleOrder(
        status: OrderStatus = OrderStatus.PENDIENTE_PAGO,
        paymentStatus: OrderPaymentStatus? = OrderPaymentStatus.PENDING,
        sagaStep: OrderSagaStep = OrderSagaStep.ESPERANDO_PAGO,
        deliveryMode: DeliveryMode = DeliveryMode.ENVIO,
        cancellationPending: Boolean = false,
        productionPending: Boolean = false,
        paymentId: String? = this.paymentId,
        shipment: ShipmentProgress? =
            ShipmentProgress(
                state = ShipmentState.ENVIADO,
                carrier = "DHL Express",
                trackingNumber = "MX-987654",
                dispatchedAtMillis = now,
                deliveredAtMillis = null,
            ),
    ) =
        OrderSnapshot(
            orderId = orderId,
            folio = "CJ-2026-0042",
            status = status,
            paymentStatus = paymentStatus,
            sagaStep = sagaStep,
            cancellationPending = cancellationPending,
            productionPending = productionPending,
            version = 4,
            merchandiseCents = 27_600L,
            totalCents = if (deliveryMode == DeliveryMode.ENVIO) 37_600L else 27_600L,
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
                        designVersion = 2,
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
            delivery =
                DeliveryTerms(
                    mode = deliveryMode,
                    shippingCents = if (deliveryMode == DeliveryMode.ENVIO) 10_000L else 0L,
                    address =
                        if (deliveryMode == DeliveryMode.ENVIO) sampleHistoricalAddress() else null,
                ),
            shipment = if (deliveryMode == DeliveryMode.ENVIO) shipment else null,
            paymentId = paymentId,
            etag = "\"o-$orderId-4\"",
        )

    @Test
    fun cartScreenCoversEmptyLoadingItemsDeliveryQuoteErrorsAndCheckoutActions() {
        var state by mutableStateOf(CartUiState(loading = true))
        var explored = false
        var refreshed = false
        var updatedQty: Pair<String, Int>? = null
        var removedId: String? = null
        var selectedMode: DeliveryMode? = null
        var selectedAddr: String? = null
        var managedAddresses = false
        var quoted = false
        var checkedOut = false
        var completedProfile = false

        compose.setContent {
            ClusterJAMClientTheme {
                Surface(Modifier.fillMaxSize()) {
                    CartScreen(
                        state = state,
                        actions =
                            CartActions(
                                refresh = { refreshed = true },
                                exploreCatalog = { explored = true },
                                updateQuantity = { id, qty -> updatedQty = id to qty },
                                removeItem = { removedId = it },
                                selectDeliveryMode = { selectedMode = it },
                                selectAddress = { selectedAddr = it },
                                manageAddresses = { managedAddresses = true },
                                requestQuote = { quoted = true },
                                confirmCheckout = { checkedOut = true },
                                completeProfile = { completedProfile = true },
                            ),
                        nowMillisProvider = { now },
                    )
                }
            }
        }

        // Loading state
        compose.onNodeWithText(str(R.string.cart_loading)).assertExists()

        // Empty cart state
        compose.runOnIdle { state = CartUiState(loading = false) }
        compose.onNodeWithText(str(R.string.cart_empty_title)).assertExists()
        compose.onNodeWithText(str(R.string.cart_explore_catalog)).performClick()
        assertTrue(explored)

        // Populated cart with items, notices & pickup quote request
        compose.runOnIdle {
            state =
                CartUiState(
                    cart = sampleCart(),
                    itemVisuals =
                        mapOf(
                            designId to CartItemVisual(designId, designVersion = 2),
                        ),
                    notice = CartNotice.ITEM_ADDED,
                )
        }
        compose.pullToRefresh()
        assertTrue(refreshed)
        compose.onNodeWithText(str(R.string.cart_notice_added)).assertExists()
        compose.onNodeWithText("+").performClick()
        assertEquals(itemId to 3, updatedQty)
        compose.onNodeWithText("-").performClick()
        assertEquals(itemId to 1, updatedQty)
        compose.onNodeWithContentDescription(str(R.string.cart_item_remove)).performClick()
        assertEquals(itemId, removedId)
        compose.onNodeWithText(str(R.string.cart_quote_action)).assertDoesNotExist()
        compose.onNodeWithText(str(R.string.cart_checkout_pending)).assertIsNotEnabled()

        // Delivery shipping: loading, error, empty, unsupported address, valid quote & checkout
        compose.runOnIdle {
            state =
                state.copy(
                    deliveryMode = DeliveryMode.ENVIO,
                    loadingAddresses = true,
                    notice = CartNotice.ITEM_UPDATED,
                )
        }
        compose
            .onNodeWithTag("cartList")
            .performScrollToNode(hasText(str(R.string.cart_addresses_loading)))
        compose.onNodeWithText(str(R.string.cart_addresses_loading)).assertExists()

        compose.runOnIdle {
            state =
                state.copy(
                    loadingAddresses = false,
                    addressesError = true,
                    notice = CartNotice.ITEM_REMOVED,
                )
        }
        compose.runOnIdle { refreshed = false }
        compose.onNodeWithText(str(R.string.cart_addresses_retry)).assertDoesNotExist()
        compose.pullToRefresh()
        assertTrue(refreshed)

        compose.runOnIdle {
            state =
                state.copy(
                    addressesError = false,
                    addresses = emptyList(),
                    notice = CartNotice.CART_REFRESHED,
                )
        }
        compose
            .onNodeWithTag("cartList")
            .performScrollToNode(hasText(str(R.string.cart_addresses_empty)))
        compose.onNodeWithText(str(R.string.cart_addresses_manage)).performClick()
        assertTrue(managedAddresses)

        compose.runOnIdle {
            state =
                state.copy(
                    addresses = listOf(sampleAddress(country = "US", postal = "123")),
                    selectedAddressId = addressId,
                    notice = CartNotice.QUOTE_EXPIRED,
                )
        }
        compose.onNodeWithText(str(R.string.cart_address_unsupported)).assertExists()

        // Valid quote + confirm checkout button
        compose.runOnIdle {
            state =
                state.copy(
                    addresses = listOf(sampleAddress()),
                    addressesError = false,
                    selectedAddressId = addressId,
                    quote = sampleQuote(DeliveryMode.ENVIO),
                    notice = CartNotice.QUOTE_READY,
                )
        }
        compose.onNodeWithTag("cartList").performScrollToNode(hasText("Casa"))
        compose.onNodeWithText("Casa").performClick()
        assertEquals(addressId, selectedAddr)
        compose.onNodeWithTag("deliveryPickup").performClick()
        assertEquals(DeliveryMode.RECOLECCION, selectedMode)
        compose.onNodeWithTag("deliveryShipping").performClick()
        assertEquals(DeliveryMode.ENVIO, selectedMode)
        compose.onNodeWithText(str(R.string.cart_checkout_action, "$376.00 MXN")).performClick()
        assertTrue(checkedOut)

        // Expiration requests an automatic update and blocks checkout with the old total.
        compose.runOnIdle { quoted = false }
        compose.runOnIdle {
            state =
                state.copy(quote = sampleQuote(DeliveryMode.ENVIO, expiresAtMillis = now - 1000L))
        }
        compose.onNodeWithText(str(R.string.cart_quote_requote)).assertDoesNotExist()
        compose.onNodeWithText(str(R.string.cart_checkout_pending)).assertIsNotEnabled()
        compose.runOnIdle { assertTrue(quoted) }

        // Error feedback and the corresponding recovery actions
        compose.runOnIdle {
            state = state.copy(error = OrdersFailureReason.PROFILE_INCOMPLETE, notice = null)
        }
        compose
            .onNodeWithTag("cartList")
            .performScrollToNode(hasText(str(R.string.cart_checkout_complete_profile)))
        compose.onNodeWithText(str(R.string.cart_checkout_complete_profile)).performClick()
        assertTrue(completedProfile)

        compose.runOnIdle {
            state = state.copy(error = OrdersFailureReason.SHIPPING_UNSUPPORTED_ADDRESS)
        }
        compose.onNodeWithText(str(R.string.orders_error_shipping_unsupported)).assertExists()
    }

    @Test
    fun ordersListScreenCoversFiltersPaginationEmptyAndErrorStates() {
        var state by mutableStateOf(OrdersListUiState(loading = true))
        var refreshed = false
        var chosenFilter: OrderStatus? = OrderStatus.CANCELADO
        var loadedMore = false
        var openedOrderId: String? = null
        var explored = false

        compose.setContent {
            ClusterJAMClientTheme {
                Surface(Modifier.fillMaxSize()) {
                    OrdersListScreen(
                        state = state,
                        onRefresh = { refreshed = true },
                        onSelectStatus = { chosenFilter = it },
                        onLoadMore = { loadedMore = true },
                        onOpenOrder = { openedOrderId = it },
                        onExploreCatalog = { explored = true },
                    )
                }
            }
        }

        // Empty unfiltered
        compose.runOnIdle { state = OrdersListUiState(loading = false) }
        compose.onNodeWithText(str(R.string.orders_empty_title)).assertExists()
        compose.onNodeWithText(str(R.string.cart_explore_catalog)).performClick()
        assertTrue(explored)

        // Empty filtered with clear action
        compose.runOnIdle {
            state = OrdersListUiState(selectedStatus = OrderStatus.LISTO)
        }
        compose.onNodeWithText(str(R.string.orders_empty_filtered_title)).assertExists()
        compose.onNodeWithText(str(R.string.orders_filter_clear)).performClick()
        assertNull(chosenFilter)

        // Error state
        compose.runOnIdle { state = OrdersListUiState(error = OrdersFailureReason.NETWORK) }
        compose.onNodeWithText(str(R.string.orders_error_network)).assertExists()
        compose.pullToRefresh()
        assertTrue(refreshed)

        // Populated orders with productionPending badge, filters and loadMore
        val summaries =
            listOf(
                OrderSummary(
                    orderId = orderId,
                    folio = "CJ-2026-0042",
                    status = OrderStatus.CONFIRMADO,
                    totalCents = 37_600L,
                    currency = "MXN",
                    createdAtMillis = now,
                    version = 3,
                    productionPending = true,
                ),
                OrderSummary(
                    orderId = cartId,
                    folio = "CJ-2026-0041",
                    status = OrderStatus.CANCELADO,
                    totalCents = 27_600L,
                    currency = "MXN",
                    createdAtMillis = now - 60_000L,
                    version = 4,
                    productionPending = false,
                ),
            )
        compose.runOnIdle {
            state = OrdersListUiState(orders = summaries, total = 5, hasMore = true)
        }
        compose.onNodeWithText(str(R.string.orders_card_production_pending)).assertExists()
        compose.onNodeWithTag("orderCard_$orderId").performClick()
        assertEquals(orderId, openedOrderId)
        compose
            .onNodeWithTag("ordersList")
            .performScrollToNode(hasText(str(R.string.orders_load_more)))
        compose.onNodeWithText(str(R.string.orders_load_more)).performClick()
        assertTrue(loadedMore)
    }

    @Test
    fun rejectedStockShowsAnExplicitAlertPersistentExplanationAndNoPayButton() {
        var state by
            mutableStateOf(
                OrderDetailUiState(
                    orderId = orderId,
                    loading = false,
                    stockUnavailableNotice = true,
                    order =
                        sampleOrder(
                                status = OrderStatus.CANCELADO,
                                sagaStep = OrderSagaStep.COMPENSADA,
                                paymentId = null,
                            )
                            .copy(cancellationReason = "OUT_OF_STOCK"),
                ),
            )
        compose.setContent {
            ClusterJAMClientTheme {
                OrderDetailScreen(
                    state,
                    onDismissStockUnavailable = {
                        state = state.copy(stockUnavailableNotice = false)
                    },
                )
            }
        }
        compose.onNodeWithTag("stockUnavailableDialog").assertExists()
        compose.onNodeWithText(str(R.string.order_stock_unavailable_acknowledge)).performClick()
        compose.onNodeWithTag("stockUnavailableDialog").assertDoesNotExist()
        compose.onNodeWithText(str(R.string.order_stock_unavailable_title)).assertIsDisplayed()
        compose.onNodeWithText(str(R.string.order_stock_unavailable_body)).assertIsDisplayed()
        compose
            .onNodeWithText(str(R.string.order_detail_pay_now, "$376.00 MXN"))
            .assertDoesNotExist()
        compose.runOnIdle {
            state =
                state.copy(order = state.order!!.copy(cancellationReason = "CUSTOMER_CANCELLED"))
        }
        compose.onNodeWithText(str(R.string.order_stock_unavailable_title)).assertDoesNotExist()
        compose.onNodeWithText(str(R.string.order_detail_canceled_body)).assertIsDisplayed()
    }

    @Test
    fun orderHistoryHidesOnlyStockCancellationsAndKeepsOtherOrdersAndCanceledFilter() {
        val summary =
            OrderSummary(
                orderId,
                "JAM-1",
                OrderStatus.CANCELADO,
                33000L,
                "MXN",
                now,
                1,
                false,
                "OUT_OF_STOCK",
            )
        val confirmed =
            summary.copy(orderId = cartId, folio = "JAM-2", status = OrderStatus.CONFIRMADO)
        val customerCanceled =
            summary.copy(
                orderId = lineId,
                folio = "JAM-3",
                cancellationReason = "CUSTOMER_CANCELLED",
            )
        var state by
            mutableStateOf(
                OrdersListUiState(orders = listOf(summary, confirmed, customerCanceled)),
            )
        compose.setContent {
            ClusterJAMClientTheme {
                OrdersListScreen(
                    state = state,
                    onRefresh = {},
                    onSelectStatus = {},
                    onLoadMore = {},
                    onOpenOrder = {},
                    onExploreCatalog = {},
                )
            }
        }
        compose.onNodeWithTag("orderCard_$orderId").assertDoesNotExist()
        compose.onNodeWithTag("ordersList").performScrollToNode(hasTestTag("orderCard_$lineId"))
        compose.onNodeWithTag("orderCard_$lineId").assertIsDisplayed()
        compose.onNodeWithTag("ordersList").performScrollToNode(hasTestTag("orderCard_$cartId"))
        compose.onNodeWithTag("orderCard_$cartId").assertIsDisplayed()
        compose.onNodeWithText("Cancelado por falta de stock").assertDoesNotExist()
        compose.onNodeWithTag("ordersList").performScrollToNode(hasTestTag("ordersStatusFilters"))
        compose
            .onNodeWithTag("ordersStatusFilters")
            .performScrollToNode(hasText(str(R.string.order_status_canceled)))
        compose
            .onNode(
                hasText(str(R.string.order_status_canceled)) and
                    hasAnyAncestor(hasTestTag("ordersStatusFilters")),
            )
            .assertIsDisplayed()
        compose.runOnIdle { state = state.copy(orders = listOf(summary)) }
        compose.onNodeWithText(str(R.string.orders_empty_title)).assertIsDisplayed()
    }

    @Test
    fun orderDetailScreenCoversAllPurchaseStatesCancellationAndPreviewsDialog() {
        var state by mutableStateOf(OrderDetailUiState(orderId = orderId, loading = true))
        var backed = false
        var refreshed = false
        var paidId: String? = null
        var canceled = false
        var openedLinePreviews: String? = null
        var closedPreviews = false

        compose.setContent {
            ClusterJAMClientTheme {
                Surface(Modifier.fillMaxSize()) {
                    OrderDetailScreen(
                        state = state,
                        onBack = { backed = true },
                        onRefresh = { refreshed = true },
                        onPay = { paidId = it },
                        onCancelOrder = { canceled = true },
                        onOpenPreviews = { openedLinePreviews = it },
                        onClosePreviews = { closedPreviews = true },
                    )
                }
            }
        }

        // Loading state
        compose.onNodeWithText(str(R.string.order_detail_loading)).assertExists()
        compose.onNodeWithTag("orderDetailBack").performClick()
        assertTrue(backed)

        // ESPERANDO_PAGO with shipping, tracking, pay button and cancellation dialog
        compose.runOnIdle {
            state =
                OrderDetailUiState(
                    orderId = orderId,
                    loading = false,
                    order = sampleOrder(),
                )
        }
        compose.onNodeWithText(str(R.string.order_detail_ready_to_pay_title)).assertExists()
        compose.onNodeWithText(str(R.string.order_detail_pay_now, "$376.00 MXN")).performClick()
        assertEquals(paymentId, paidId)

        // Open previews callback
        compose
            .onNodeWithText(str(R.string.order_detail_view_previews))
            .performScrollTo()
            .performClick()
        assertEquals(lineId, openedLinePreviews)

        // Cancellation confirmation dialog
        compose.onNodeWithText(str(R.string.order_detail_cancel_action)).performClick()
        compose.onNodeWithText(str(R.string.order_detail_cancel_title)).assertExists()
        compose.onNodeWithText(str(R.string.order_detail_cancel_confirm)).performClick()
        assertTrue(canceled)

        // RESERVANDO, CONFIRMANDO, COMPENSANDO, productionPending and notices
        compose.runOnIdle {
            state =
                OrderDetailUiState(
                    orderId = orderId,
                    loading = false,
                    order =
                        sampleOrder(
                            sagaStep = OrderSagaStep.RESERVANDO,
                            paymentId = null,
                            deliveryMode = DeliveryMode.RECOLECCION,
                        ),
                    notice = OrderDetailNotice.VERSION_REFRESHED,
                )
        }
        compose.onNodeWithText(str(R.string.order_detail_reserving_title)).assertExists()
        compose.pullToRefresh()
        assertTrue(refreshed)

        compose.runOnIdle {
            state =
                OrderDetailUiState(
                    orderId = orderId,
                    loading = false,
                    order =
                        sampleOrder(
                            status = OrderStatus.CONFIRMADO,
                            paymentStatus = OrderPaymentStatus.PAID,
                            sagaStep = OrderSagaStep.COMPLETADA,
                            productionPending = true,
                        ),
                    notice = OrderDetailNotice.CANCELLATION_REQUESTED,
                )
        }
        compose.onNodeWithText(str(R.string.order_detail_production_pending)).assertExists()

        compose.runOnIdle {
            state =
                OrderDetailUiState(
                    orderId = orderId,
                    loading = false,
                    order =
                        sampleOrder(
                            sagaStep = OrderSagaStep.COMPENSANDO,
                            cancellationPending = true,
                        ),
                    error = OrdersFailureReason.NETWORK,
                )
        }
        compose.onNodeWithText(str(R.string.order_detail_compensating_title)).assertExists()
        compose.onNodeWithText(str(R.string.orders_error_network)).assertExists()

        // Approved previews dialog: loading -> error -> loaded with FRENTE/ESPALDA -> close
        compose.runOnIdle {
            state =
                state.copy(
                    previewDialogLineId = lineId,
                    loadingPreviews = true,
                )
        }
        compose.onNodeWithText(str(R.string.order_previews_loading)).assertExists()

        compose.runOnIdle {
            state =
                state.copy(
                    loadingPreviews = false,
                    previewError = OrdersFailureReason.UNAVAILABLE,
                )
        }
        compose.onNodeWithText(str(R.string.order_previews_title)).assertExists()

        compose.runOnIdle {
            state =
                state.copy(
                    previewError = null,
                    linePreviews =
                        OrderLinePreviews(
                            orderId = orderId,
                            lineId = lineId,
                            previews =
                                listOf(
                                    OrderPreviewArtifact(
                                        frontArtifactId,
                                        OrderPreviewFace.FRENTE,
                                        "image/png",
                                        500,
                                        650,
                                        1234L,
                                    ),
                                    OrderPreviewArtifact(
                                        backArtifactId,
                                        OrderPreviewFace.ESPALDA,
                                        "image/png",
                                        500,
                                        650,
                                        1234L,
                                    ),
                                ),
                        ),
                )
        }
        compose.onNodeWithText(str(R.string.order_previews_back)).performClick()
        compose.onNodeWithText(str(R.string.order_previews_front)).performClick()
        compose.onNodeWithText(str(R.string.order_previews_close)).performClick()
        assertTrue(closedPreviews)
    }

    @Test
    fun uiHelpersMapAllReasonsStatusesAndFormatters() {
        for (reason in OrdersFailureReason.entries) {
            assertTrue(ordersErrorRes(reason) != 0)
        }
        for (status in OrderStatus.entries) {
            assertTrue(orderStatusLabel(status, DeliveryMode.RECOLECCION) != 0)
            assertTrue(orderStatusLabel(status, DeliveryMode.ENVIO) != 0)
        }
        for (pay in OrderPaymentStatus.entries) {
            assertTrue(orderPaymentStatusLabel(pay) != 0)
        }
        for (ship in ShipmentState.entries) {
            assertTrue(shipmentStateLabel(ship) != 0)
        }
        assertEquals("", formatOrderDate(0L))
        assertTrue(formatOrderDate(now).isNotBlank())
        assertEquals("03:05", formatCountdown(185_000L))
        assertEquals("00:00", formatCountdown(-5_000L))
    }

    @Test
    fun profileAndHistoricalSummariesStayCompactAndOmitCountryAndEmptyInterior() {
        var historical by mutableStateOf(false)
        var interior by mutableStateOf<String?>("2A")
        compose.setContent {
            ClusterJAMClientTheme {
                if (historical)
                    HistoricalAddressDetails(
                        sampleHistoricalAddress().copy(interiorNumber = interior),
                    )
                else ProfileAddressDetails(sampleAddress().fields.copy(interiorNumber = interior))
            }
        }
        compose.onNodeWithText("Ana Lopez").assertExists()
        compose.onNodeWithText("Int. 2A", substring = true).assertExists()
        compose.onNodeWithText("06000", substring = true).assertExists()
        compose.onNodeWithText("MX").assertDoesNotExist()
        compose.runOnIdle {
            historical = true
            interior = null
        }
        compose.onNodeWithText("Ana Lopez").assertExists()
        compose.onNodeWithText("Número interior", substring = true).assertDoesNotExist()
        compose.onNodeWithText("06000", substring = true).assertExists()
        compose.onNodeWithText("MX").assertDoesNotExist()
    }

    @Test
    fun incompleteProfileBlocksCheckoutConfirmationAndOffersCompleteProfileAction() {
        var openedProfile = false
        val cart = sampleCart()
        val quote = sampleQuote(DeliveryMode.RECOLECCION)
        compose.setContent {
            ClusterJAMClientTheme {
                Surface(Modifier.fillMaxSize()) {
                    CartScreen(
                        state = CartUiState(cart = cart, quote = quote),
                        actions = CartActions(completeProfile = { openedProfile = true }),
                        nowMillisProvider = { now },
                        profileCompleted = false,
                    )
                }
            }
        }
        compose
            .onNodeWithText(compose.activity.getString(R.string.orders_error_profile_incomplete))
            .assertExists()
        compose
            .onNodeWithText(
                compose.activity.getString(R.string.cart_checkout_action, "$276.00 MXN"),
            )
            .assertIsNotEnabled()
        compose
            .onNodeWithText(compose.activity.getString(R.string.cart_checkout_complete_profile))
            .performClick()
        assertTrue(openedProfile)
    }
}
