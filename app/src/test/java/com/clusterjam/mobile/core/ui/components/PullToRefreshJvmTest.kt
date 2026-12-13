package com.clusterjam.mobile.core.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.clusterjam.mobile.R
import com.clusterjam.mobile.core.ui.theme.ClusterJAMClientTheme
import com.clusterjam.mobile.features.catalog.presentation.CatalogScreen
import com.clusterjam.mobile.features.catalog.presentation.detail.*
import com.clusterjam.mobile.features.catalog.presentation.list.*
import com.clusterjam.mobile.features.orders.presentation.*
import com.clusterjam.mobile.features.payments.presentation.*
import com.clusterjam.mobile.features.personalization.presentation.*
import com.clusterjam.mobile.features.profile.presentation.*
import com.clusterjam.mobile.features.profile.presentation.addresses.*
import com.clusterjam.mobile.testutils.pullToRefresh
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "es-rMX-w412dp-h915dp")
class PullToRefreshJvmTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun emptyAndErrorScreensAllRefreshBySwipingWithoutManualButtons() {
        var screen by mutableIntStateOf(0)
        var refreshes = 0
        val refresh = {
            refreshes++
            Unit
        }
        compose.setContent {
            ClusterJAMClientTheme {
                when (screen) {
                    0 ->
                        AddressListScreen(
                            AddressUiState(needsRead = false),
                            {},
                            {},
                            {},
                            {},
                            {},
                            {},
                            refresh,
                            {},
                        )
                    1 ->
                        CatalogScreen(
                            CatalogListUiState(status = CatalogListStatus.EMPTY),
                            onRefresh = refresh,
                        )
                    2 -> OrdersListScreen(OrdersListUiState(loading = false), onRefresh = refresh)
                    3 -> CartScreen(CartUiState(), actions = CartActions(refresh = refresh))
                    4 ->
                        ProfileScreen(
                            {},
                            state = ProfileUiState(status = ProfileLoadStatus.ERROR),
                            onRefreshProfileClick = refresh,
                        )
                    5 -> PaymentScreen(PaymentUiState(loading = false), {}, refresh, {})
                    6 ->
                        PersonalizationScreen(
                            PersonalizationUiState(),
                            DesignActions(reload = refresh),
                        )
                    7 -> OrderDetailScreen(OrderDetailUiState(loading = false), onRefresh = refresh)
                    8 ->
                        ProductDetailScreen(
                            ProductDetailUiState(status = ProductDetailStatus.NOT_FOUND),
                            onRetry = refresh,
                        )
                    9 ->
                        ProfileGateScreen(
                            ProfileUiState(status = ProfileLoadStatus.ERROR),
                            refresh,
                            {},
                            {},
                        )
                    10 ->
                        ProfileFormScreen(
                            ProfileFormUiState(isOpen = true),
                            {},
                            {},
                            {},
                            {},
                            refresh,
                            {},
                            {},
                            onBack = {},
                            onContinue = {},
                        )
                    11 ->
                        AddressFormScreen(
                            AddressUiState(stage = AddressStage.CREATE),
                            { _, _ -> },
                            {},
                            {},
                            refresh,
                            {},
                            {},
                            {},
                        )
                }
            }
        }
        for (index in 0..11) {
            compose.runOnIdle { screen = index }
            compose.onNodeWithTag("pullToRefresh").assertIsDisplayed()
            for (label in
                listOf(
                    R.string.address_reload,
                    R.string.catalog_refresh,
                    R.string.profile_refresh,
                    R.string.profile_reload,
                    R.string.orders_refresh,
                    R.string.payment_refresh,
                )) compose
                .onAllNodesWithText(compose.activity.getString(label))
                .assertCountEquals(0)
            compose.pullToRefresh()
            compose.runOnIdle {
                assertEquals("Refresh callback for screen $index", index + 1, refreshes)
            }
        }
    }

    @Test
    fun inFlightRefreshAndWritesDoNotStartDuplicateRequests() {
        var writing by mutableStateOf(true)
        var loading by mutableStateOf(false)
        var refreshes = 0
        compose.setContent {
            ClusterJAMClientTheme {
                AddressListScreen(
                    AddressUiState(isWriting = writing, isLoading = loading),
                    {},
                    {},
                    {},
                    {},
                    {},
                    {},
                    { refreshes++ },
                    {},
                )
            }
        }
        compose.pullToRefresh()
        compose.runOnIdle {
            assertEquals(0, refreshes)
            writing = false
            loading = true
        }
        compose.pullToRefresh()
        compose.runOnIdle {
            assertEquals(0, refreshes)
            loading = false
        }
        compose.pullToRefresh()
        compose.runOnIdle { assertEquals(1, refreshes) }
    }

    @Test
    fun checkoutCannotBeInterruptedByARefreshGesture() {
        var checkingOut by mutableStateOf(true)
        var refreshes = 0
        compose.setContent {
            ClusterJAMClientTheme {
                CartScreen(
                    CartUiState(checkingOut = checkingOut),
                    actions = CartActions(refresh = { refreshes++ }),
                )
            }
        }
        compose.pullToRefresh()
        compose.runOnIdle {
            assertEquals(0, refreshes)
            checkingOut = false
        }
        compose.pullToRefresh()
        compose.runOnIdle { assertEquals(1, refreshes) }
    }

    @Test
    fun refreshIsAccessibleWithoutAVisibleReloadButton() {
        var refreshing by mutableStateOf(false)
        var refreshes = 0
        compose.setContent {
            ClusterJAMClientTheme {
                RefreshableContent(isRefreshing = refreshing, onRefresh = { refreshes++ }) {
                    LazyColumn(Modifier.fillMaxSize()) {}
                }
            }
        }
        val node = compose.onNodeWithTag("pullToRefresh")
        val action = node.fetchSemanticsNode().config[SemanticsActions.CustomActions].single()
        assertEquals(compose.activity.getString(R.string.refresh_content), action.label)
        compose.runOnIdle {
            assertTrue(action.action())
            assertEquals(1, refreshes)
            refreshing = true
        }
        node.assert(SemanticsMatcher.keyNotDefined(SemanticsActions.CustomActions))
        compose.pullToRefresh()
        compose.runOnIdle { assertEquals(1, refreshes) }
    }

    @Test
    fun addressRetryAfterIsRespectedByTheGesture() {
        var deadline by mutableLongStateOf(System.currentTimeMillis() + 60_000L)
        var refreshes = 0
        compose.setContent {
            ClusterJAMClientTheme {
                AddressListScreen(
                    AddressUiState(retryAtMillis = deadline),
                    {},
                    {},
                    {},
                    {},
                    {},
                    {},
                    { refreshes++ },
                    {},
                )
            }
        }
        compose.pullToRefresh()
        compose.runOnIdle {
            assertEquals(0, refreshes)
            deadline = 0L
        }
        compose.pullToRefresh()
        compose.runOnIdle { assertEquals(1, refreshes) }
    }
}
