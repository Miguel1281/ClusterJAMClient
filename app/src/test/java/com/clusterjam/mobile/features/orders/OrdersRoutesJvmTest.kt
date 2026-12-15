package com.clusterjam.mobile.features.orders

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import coil.ImageLoader
import com.clusterjam.mobile.R
import com.clusterjam.mobile.app.di.ViewModelFactories
import com.clusterjam.mobile.app.navigation.CartBadgePreloadEffect
import com.clusterjam.mobile.app.navigation.CheckoutPaymentEffect
import com.clusterjam.mobile.app.navigation.MainScaffold
import com.clusterjam.mobile.app.navigation.Routes
import com.clusterjam.mobile.app.navigation.exitPayment
import com.clusterjam.mobile.app.navigation.navigateTopLevelTab
import com.clusterjam.mobile.app.navigation.replaceRoot
import com.clusterjam.mobile.app.navigation.resolvePaymentFallbackRoute
import com.clusterjam.mobile.core.ui.theme.ClusterJAMClientTheme
import com.clusterjam.mobile.features.auth.domain.model.AppRole
import com.clusterjam.mobile.features.auth.domain.model.SessionState
import com.clusterjam.mobile.features.auth.domain.model.VerifiedIdentity
import com.clusterjam.mobile.features.orders.domain.*
import com.clusterjam.mobile.features.orders.presentation.*
import com.clusterjam.mobile.features.personalization.Designs
import com.clusterjam.mobile.features.personalization.domain.*
import com.clusterjam.mobile.features.personalization.presentation.*
import com.clusterjam.mobile.features.profile.domain.model.*
import com.clusterjam.mobile.features.profile.domain.repository.ProfileRepository
import com.clusterjam.mobile.testutils.FakeAuthRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "es-rMX-w412dp-h915dp")
class OrdersRoutesJvmTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val userId = "11111111-1111-4111-8111-111111111111"
    private val cartId = "22222222-2222-4222-8222-222222222222"
    private val itemId = "33333333-3333-4333-8333-333333333333"
    private val variantId = "44444444-4444-4444-8444-444444444444"
    private val designId = "55555555-5555-4555-8555-555555555555"
    private val productId = "66666666-6666-4666-8666-666666666666"
    private val quoteId = "77777777-7777-4777-8777-777777777777"
    private val orderId = "88888888-8888-4888-8888-888888888888"
    private val lineId = "99999999-9999-4999-8999-999999999999"
    private val paymentId = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"
    private val now = System.currentTimeMillis()

    private fun str(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun imageLoader(): ImageLoader {
        val client =
            OkHttpClient.Builder()
                .addInterceptor { chain ->
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(404)
                        .message("Not Found")
                        .body("".toResponseBody())
                        .build()
                }
                .build()
        return ImageLoader.Builder(compose.activity).okHttpClient(client).build()
    }

    private fun auth() =
        FakeAuthRepository().apply {
            states.value =
                SessionState.Authenticated(
                    VerifiedIdentity(userId, "cliente@example.com", AppRole.CLIENT),
                )
        }

    @Test
    fun stockRejectionClearsTheAutomaticPaymentRequestWithoutOpeningPayment() {
        val ready = runBlocking { StubOrdersRepository().getOrder(orderId).getOrThrow() }
        var order by
            mutableStateOf(ready.copy(sagaStep = OrderSagaStep.RESERVANDO, paymentId = null))
        var requested by mutableStateOf(true)
        var stopped = 0
        val opened = mutableListOf<String>()
        compose.setContent {
            CheckoutPaymentEffect(
                orderId,
                order,
                requested,
                onPaymentUnavailable = {
                    stopped++
                    requested = false
                },
            ) {
                opened.add(it)
            }
        }
        compose.runOnIdle {
            order =
                ready.copy(
                    status = OrderStatus.CANCELADO,
                    sagaStep = OrderSagaStep.COMPENSADA,
                    cancellationReason = "OUT_OF_STOCK",
                    paymentId = null,
                )
        }
        compose.waitForIdle()
        assertFalse(requested)
        assertEquals(1, stopped)
        assertTrue(opened.isEmpty())
        compose.runOnIdle { order = ready }
        compose.waitForIdle()
        assertTrue(opened.isEmpty())
    }

    @Test
    fun payNowWaitsForItsOrderAndOpensPaymentOnce() {
        val ready = runBlocking { StubOrdersRepository().getOrder(orderId).getOrThrow() }
        var order by mutableStateOf<OrderSnapshot?>(null)
        var requested by mutableStateOf(true)
        val opened = mutableListOf<String>()
        compose.setContent {
            CheckoutPaymentEffect(orderId, order, requested) {
                opened.add(it)
                requested = false
            }
        }
        compose.runOnIdle {
            order = ready.copy(paymentId = null, sagaStep = OrderSagaStep.RESERVANDO)
        }
        compose.waitForIdle()
        assertTrue(opened.isEmpty())
        compose.runOnIdle { order = ready.copy(orderId = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb") }
        compose.waitForIdle()
        assertTrue(opened.isEmpty())
        compose.runOnIdle { order = ready }
        compose.waitForIdle()
        assertEquals(listOf(paymentId), opened)
        compose.runOnIdle { order = ready.copy(version = ready.version + 1) }
        compose.waitForIdle()
        assertEquals(1, opened.size)
    }

    @Test
    fun cartRouteLoadsQuotesAndEmitsCheckoutAcceptedOrderId() {
        val vm =
            CartViewModel(
                ordersRepository = StubOrdersRepository(),
                personalizationRepository = StubPersonalizationRepository(),
                profileRepository = StubProfileRepository(),
                auth = auth(),
                nowMillis = { now },
            )
        var acceptedOrderId: String? = null
        compose.setContent {
            ClusterJAMClientTheme {
                Surface(Modifier.fillMaxSize()) {
                    CartRoute(
                        viewModel = vm,
                        imageLoader = imageLoader(),
                        onExploreCatalog = {},
                        onManageAddresses = {},
                        onCompleteProfile = {},
                        onCheckoutAccepted = { acceptedOrderId = it },
                    )
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText(str(R.string.cart_quote_action)).assertDoesNotExist()
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
            .idleFor(400, java.util.concurrent.TimeUnit.MILLISECONDS)
        compose.waitForIdle()
        assertNotNull("Automatic quote state: ${vm.uiState.value}", vm.uiState.value.quote)
        compose.onNodeWithText(str(R.string.cart_checkout_action, "$276.00 MXN")).performClick()
        compose.waitForIdle()
        assertEquals(orderId, acceptedOrderId)
    }

    @Test
    fun ordersListAndDetailRoutesWireNavigationAndPayHandoff() {
        val listVm = OrdersListViewModel(StubOrdersRepository(), auth())
        var openedOrder: String? = null
        compose.setContent {
            ClusterJAMClientTheme {
                Surface(Modifier.fillMaxSize()) {
                    OrdersListRoute(
                        viewModel = listVm,
                        onOpenOrder = { openedOrder = it },
                        onExploreCatalog = {},
                    )
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("orderCard_$orderId").performClick()
        assertEquals(orderId, openedOrder)
    }

    @Test
    fun orderDetailRouteLoadsOrderAndTriggersPayCallback() {
        val detailVm =
            OrderDetailViewModel(
                ordersRepository = StubOrdersRepository(),
                updatesClient =
                    object : OrderUpdatesClient {
                        override fun observeOrder(orderId: String): Flow<OrderUpdateNotice> =
                            emptyFlow()
                    },
                auth = auth(),
                pollIntervalMillis = 60_000L,
                maxPollAttempts = 1,
            )
        var paidWith: String? = null
        var backed = false
        compose.setContent {
            ClusterJAMClientTheme {
                Surface(Modifier.fillMaxSize()) {
                    OrderDetailRoute(
                        orderId = orderId,
                        viewModel = detailVm,
                        imageLoader = imageLoader(),
                        onBack = { backed = true },
                        onPay = { paidWith = it },
                    )
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText(str(R.string.order_detail_pay_now, "$276.00 MXN")).performClick()
        assertEquals(paymentId, paidWith)
        compose.onNodeWithTag("orderDetailBack").performClick()
        assertTrue(backed)
    }

    @Test
    fun personalizationScreenReadyDesignSupportsQuantityAndAddToCartAction() {
        var addedQuantity: Int? = null
        var openedCart = false
        compose.setContent {
            ClusterJAMClientTheme {
                Surface(Modifier.fillMaxSize()) {
                    PersonalizationScreen(
                        state =
                            PersonalizationUiState(
                                editor = true,
                                template = Designs.template,
                                saved = Designs.design,
                                selections = listOf(Designs.selection),
                                selectedZoneId = Designs.zoneId,
                                dirty = false,
                            ),
                        actions =
                            DesignActions(
                                addToCart = { addedQuantity = it },
                                openCart = { openedCart = true },
                            ),
                        cartFeedbackRes = R.string.design_cart_duplicate,
                        cartFeedbackIsError = true,
                    )
                }
            }
        }
        compose.onNodeWithText("+").performClick()
        compose.onNodeWithTag("addDesignToCart").performClick()
        assertEquals(2, addedQuantity)
        compose.onNodeWithText(str(R.string.design_go_to_cart)).performClick()
        assertTrue(openedCart)
    }

    @Test
    fun mainScaffoldShowsCartBadgeAndNavigatesToCartAndOrders() {
        var cartClicked = false
        var ordersClicked = false
        compose.setContent {
            ClusterJAMClientTheme {
                MainScaffold(
                    currentRoute = Routes.CATALOG,
                    onNavigateToCatalog = {},
                    onNavigateToProfile = {},
                    catalogEnabled = true,
                    onNavigateToCart = { cartClicked = true },
                    onNavigateToOrders = { ordersClicked = true },
                    cartBadgeCount = 3,
                ) { padding ->
                    Box(Modifier.padding(padding))
                }
            }
        }
        compose.onNodeWithText("3", useUnmergedTree = true).assertExists()
        compose.onNodeWithText(str(R.string.nav_cart)).performClick()
        compose.onNodeWithText(str(R.string.nav_orders)).performClick()
        assertTrue(cartClicked)
        assertTrue(ordersClicked)
    }

    @Test
    fun signedOrderImageCoversNullLoaderFailureAndResolvedUrlWithUiHelpers() {
        val loader = imageLoader()
        compose.setContent {
            ClusterJAMClientTheme {
                Surface(Modifier.fillMaxSize()) {
                    androidx.compose.foundation.layout.Column {
                        SignedOrderImage(
                            cacheKey = "k-null",
                            contentDescription = "NullLoader",
                            imageLoader = null,
                            resolveUrl = { Result.failure(IllegalStateException()) },
                        )
                        SignedOrderImage(
                            cacheKey = "k-fail",
                            contentDescription = "FailResolve",
                            imageLoader = loader,
                            resolveUrl = { Result.failure(IllegalStateException()) },
                        )
                        SignedOrderImage(
                            cacheKey = "k-ok",
                            contentDescription = "ResolvedPreview",
                            imageLoader = loader,
                            resolveUrl = { Result.success("https://cdn.clusterjam.invalid/p.png") },
                        )
                    }
                }
            }
        }
        compose.waitForIdle()

        assertEquals("", formatOrderDate(0L))
        assertTrue(formatOrderDate(now).isNotBlank())
        assertEquals("00:00", formatCountdown(-5_000L))
        assertEquals("02:05", formatCountdown(125_000L))

        OrdersFailureReason.values().forEach { reason -> assertTrue(ordersErrorRes(reason) != 0) }
        OrderStatus.values().forEach { status ->
            assertTrue(orderStatusLabel(status, DeliveryMode.ENVIO) != 0)
            assertTrue(orderStatusLabel(status, DeliveryMode.RECOLECCION) != 0)
        }
        OrderPaymentStatus.values().forEach { assertTrue(orderPaymentStatusLabel(it) != 0) }
        ShipmentState.values().forEach { assertTrue(shipmentStateLabel(it) != 0) }
    }

    @Test
    fun viewModelFactoriesCreatesOrdersViewModelsWithAndWithoutCreationExtras() {
        val factory =
            ViewModelFactories(
                repository = auth(),
                profileRepository = StubProfileRepository(),
                personalizationRepository = StubPersonalizationRepository(),
                ordersRepository = StubOrdersRepository(),
                orderUpdatesClient =
                    object : OrderUpdatesClient {
                        override fun observeOrder(orderId: String): Flow<OrderUpdateNotice> =
                            emptyFlow()
                    },
            )
        val provider = ViewModelProvider(compose.activity, factory)
        assertNotNull(provider[CartViewModel::class.java])
        assertNotNull(provider[OrderDetailViewModel::class.java])
        assertNotNull(provider[OrdersListViewModel::class.java])
        assertNotNull(factory.create(CartViewModel::class.java))
        assertNotNull(factory.create(OrderDetailViewModel::class.java))
        assertNotNull(factory.create(OrdersListViewModel::class.java))

        class UnknownVm : ViewModel()
        assertThrows(IllegalArgumentException::class.java) {
            factory.create(UnknownVm::class.java)
        }
    }

    @Test
    fun topLevelNavigationPreventsTabStackingAndResolvesPaymentFallback() {
        assertEquals(Routes.ORDERS, resolvePaymentFallbackRoute(catalogEnabled = true))
        assertEquals(Routes.PROFILE_GATE, resolvePaymentFallbackRoute(catalogEnabled = false))

        lateinit var nav: NavHostController
        val cartVm =
            CartViewModel(
                ordersRepository = StubOrdersRepository(),
                personalizationRepository = StubPersonalizationRepository(),
                profileRepository = StubProfileRepository(),
                auth = auth(),
                nowMillis = { now },
            )
        var completedState by androidx.compose.runtime.mutableStateOf(false)
        compose.setContent {
            CartBadgePreloadEffect(cartViewModel = null, userId = null, completed = false)
            CartBadgePreloadEffect(
                cartViewModel = cartVm,
                userId = userId,
                completed = completedState,
            )
            nav = rememberNavController()
            NavHost(navController = nav, startDestination = Routes.PROFILE_GATE) {
                composable(Routes.PROFILE_GATE) {}
                composable(Routes.CATALOG) {}
                composable(Routes.CART) {}
                composable(Routes.ORDERS) {}
                composable(Routes.ORDER_DETAIL) {}
                composable(Routes.PAYMENT) {}
                composable(Routes.PROFILE) {}
            }
        }
        compose.waitForIdle()
        assertEquals(0, cartVm.uiState.value.cartBadgeCount)
        compose.runOnIdle { completedState = true }
        compose.waitForIdle()
        assertEquals(2, cartVm.uiState.value.cartBadgeCount)

        // Before onboarding completes, Catalog/Cart/Orders are blocked, Profile replaces root
        compose.runOnIdle {
            nav.navigateTopLevelTab(Routes.CATALOG, catalogEnabled = false)
            nav.navigateTopLevelTab(Routes.CART, catalogEnabled = false)
            nav.navigateTopLevelTab(Routes.ORDERS, catalogEnabled = false)
            assertEquals(Routes.PROFILE_GATE, nav.currentBackStackEntry?.destination?.route)
            nav.navigateTopLevelTab(Routes.PROFILE, catalogEnabled = false)
            assertEquals(Routes.PROFILE, nav.currentBackStackEntry?.destination?.route)
            assertNull(nav.previousBackStackEntry)
        }

        // Without Catalog in back stack, navigating to Orders replaces root cleanly
        compose.runOnIdle {
            nav.navigateTopLevelTab(Routes.ORDERS, catalogEnabled = true)
            assertEquals(Routes.ORDERS, nav.currentBackStackEntry?.destination?.route)
            assertNull(nav.previousBackStackEntry)
        }

        // Once Catalog is root, switching Cart -> Orders -> Profile keeps only [CATALOG, activeTab]
        compose.runOnIdle {
            nav.navigateTopLevelTab(Routes.CATALOG, catalogEnabled = true)
            assertEquals(Routes.CATALOG, nav.currentBackStackEntry?.destination?.route)
            assertNull(nav.previousBackStackEntry)

            // Tapping active tab again is a no-op
            nav.navigateTopLevelTab(Routes.CATALOG, catalogEnabled = true)
            assertEquals(Routes.CATALOG, nav.currentBackStackEntry?.destination?.route)

            nav.navigateTopLevelTab(Routes.CART, catalogEnabled = true)
            assertEquals(Routes.CART, nav.currentBackStackEntry?.destination?.route)
            assertEquals(Routes.CATALOG, nav.previousBackStackEntry?.destination?.route)

            nav.navigateTopLevelTab(Routes.ORDERS, catalogEnabled = true)
            assertEquals(Routes.ORDERS, nav.currentBackStackEntry?.destination?.route)
            assertEquals(Routes.CATALOG, nav.previousBackStackEntry?.destination?.route)

            nav.navigateTopLevelTab(Routes.PROFILE, catalogEnabled = true)
            assertEquals(Routes.PROFILE, nav.currentBackStackEntry?.destination?.route)
            assertEquals(Routes.CATALOG, nav.previousBackStackEntry?.destination?.route)

            // Same tab tap is a no-op
            nav.navigateTopLevelTab(Routes.PROFILE, catalogEnabled = true)
            assertEquals(Routes.PROFILE, nav.currentBackStackEntry?.destination?.route)

            // System back returns directly to Catalog instead of cycling previous tabs
            assertTrue(nav.popBackStack())
            assertEquals(Routes.CATALOG, nav.currentBackStackEntry?.destination?.route)
            assertNull(nav.previousBackStackEntry)

            // Switching from Cart back to Catalog clears stack cleanly
            nav.navigateTopLevelTab(Routes.CART, catalogEnabled = true)
            nav.navigateTopLevelTab(Routes.CATALOG, catalogEnabled = true)
            assertEquals(Routes.CATALOG, nav.currentBackStackEntry?.destination?.route)
            assertNull(nav.previousBackStackEntry)

            // Direct replaceRoot helper
            nav.replaceRoot(Routes.ORDERS)
            assertEquals(Routes.ORDERS, nav.currentBackStackEntry?.destination?.route)
            assertNull(nav.previousBackStackEntry)

            // Payment exit with OrderDetail behind it pops back to OrderDetail
            nav.navigate(Routes.orderDetail(orderId))
            nav.navigate(Routes.payment(paymentId))
            nav.exitPayment(catalogEnabled = true, returnToOrder = true)
            assertEquals(Routes.ORDER_DETAIL, nav.currentBackStackEntry?.destination?.route)

            // Payment exit with returnToOrder=false replaces root with Orders
            nav.navigate(Routes.payment(paymentId))
            nav.exitPayment(catalogEnabled = true, returnToOrder = false)
            assertEquals(Routes.ORDERS, nav.currentBackStackEntry?.destination?.route)
            assertNull(nav.previousBackStackEntry)

            // Payment exit with empty back stack (process death) falls back to Orders or Gate
            nav.replaceRoot(Routes.payment(paymentId))
            nav.exitPayment(catalogEnabled = true)
            assertEquals(Routes.ORDERS, nav.currentBackStackEntry?.destination?.route)

            nav.replaceRoot(Routes.payment(paymentId))
            nav.exitPayment(catalogEnabled = false)
            assertEquals(Routes.PROFILE_GATE, nav.currentBackStackEntry?.destination?.route)
        }
    }

    private inner class StubOrdersRepository : OrdersRepository {
        private val cart =
            CartSnapshot(
                cartId = cartId,
                state = CartState.ACTIVE,
                version = 1,
                items = listOf(CartItem(itemId, variantId, designId, 2)),
                etag = "\"c-$cartId-1\"",
            )

        override suspend fun openCart() = Result.success(cart)

        override suspend fun getCart(cartId: String) = Result.success(cart)

        override suspend fun addCartItem(
            cartId: String,
            ifMatch: String,
            variantId: String,
            designId: String,
            quantity: Int,
            designRevision: String,
        ) = Result.success(cart)

        override suspend fun updateCartItem(
            cartId: String,
            itemId: String,
            ifMatch: String,
            variantId: String,
            designId: String,
            quantity: Int,
            designRevision: String,
        ) = Result.success(cart)

        override suspend fun removeCartItem(cartId: String, itemId: String, ifMatch: String) =
            Result.success(cart.copy(items = emptyList()))

        override suspend fun createQuote(
            cartId: String,
            ifMatch: String,
            deliveryMode: DeliveryMode,
            addressId: String?,
        ) =
            Result.success(
                QuoteSnapshot(
                    quoteId = quoteId,
                    cartId = cartId,
                    cartVersion = 1,
                    state = QuoteState.VIGENTE,
                    createdAtMillis = now,
                    expiresAtMillis = now + 300_000L,
                    merchandiseCents = 27_600L,
                    totalCents = 27_600L,
                    currency = "MXN",
                    lines = emptyList(),
                    delivery = DeliveryTerms(DeliveryMode.RECOLECCION, 0L),
                ),
            )

        override suspend fun getQuote(quoteId: String) =
            createQuote(cartId, cart.etag, DeliveryMode.RECOLECCION, null)

        override suspend fun checkout(quoteId: String, idempotencyKey: String) =
            Result.success(CheckoutReceipt(orderId, "CJ-2026-0042", "/api/v1/orders/$orderId"))

        override suspend fun listOrders(status: OrderStatus?, page: Int, size: Int) =
            Result.success(
                OrderHistoryPage(
                    orders =
                        listOf(
                            OrderSummary(
                                orderId = orderId,
                                folio = "CJ-2026-0042",
                                status = OrderStatus.PENDIENTE_PAGO,
                                totalCents = 27_600L,
                                currency = "MXN",
                                createdAtMillis = now,
                                version = 2,
                                productionPending = false,
                            ),
                        ),
                    page = 0,
                    size = 20,
                    total = 1L,
                ),
            )

        override suspend fun getOrder(orderId: String) =
            Result.success(
                OrderSnapshot(
                    orderId = orderId,
                    folio = "CJ-2026-0042",
                    status = OrderStatus.PENDIENTE_PAGO,
                    paymentStatus = OrderPaymentStatus.PENDING,
                    sagaStep = OrderSagaStep.ESPERANDO_PAGO,
                    cancellationPending = false,
                    productionPending = false,
                    version = 2,
                    merchandiseCents = 27_600L,
                    totalCents = 27_600L,
                    currency = "MXN",
                    createdAtMillis = now,
                    contact = OrderContact("Ana", "ana@example.com", "5512345678"),
                    lines =
                        listOf(
                            AcceptedOrderLine(
                                lineId,
                                productId,
                                variantId,
                                designId,
                                designId,
                                1,
                                "Playera",
                                "Manga corta",
                                "M",
                                "Negro",
                                2,
                                10_000L,
                                3_800L,
                                27_600L,
                            ),
                        ),
                    production = ProductionProgress(),
                    delivery = DeliveryTerms(DeliveryMode.RECOLECCION, 0L),
                    shipment = null,
                    paymentId = paymentId,
                    etag = "\"o-$orderId-2\"",
                ),
            )

        override suspend fun cancelOrder(orderId: String, ifMatch: String) = getOrder(orderId)

        override suspend fun getOrderLinePreviews(orderId: String, lineId: String) =
            Result.success(OrderLinePreviews(orderId, lineId, emptyList()))

        override suspend fun getOrderPreviewDownload(
            orderId: String,
            lineId: String,
            artifactId: String,
        ) = Result.failure<OrderArtifactDownload>(OrdersFailure(OrdersFailureReason.NOT_FOUND))
    }

    private class StubPersonalizationRepository : PersonalizationRepository {
        override suspend fun design(id: String) =
            Result.failure<DesignRevision>(UnsupportedOperationException())

        override suspend fun templates(productId: String, sizeId: Int, cursor: String?) =
            Result.success(DesignPage<TemplateHeader>(emptyList()))

        override suspend fun template(id: String) =
            Result.failure<DesignTemplate>(UnsupportedOperationException())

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

    private class StubProfileRepository : ProfileRepository {
        override suspend fun getMyAddresses() =
            Result.success(AddressBookSnapshot(emptyList(), "\"rev-1\""))

        override suspend fun getMyAddress(id: String) =
            Result.failure<AddressSnapshot>(UnsupportedOperationException())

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
