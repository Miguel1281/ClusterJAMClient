package com.clusterjam.mobile.features.catalog.presentation

import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.clusterjam.mobile.R
import com.clusterjam.mobile.core.ui.theme.ClusterJAMClientTheme
import com.clusterjam.mobile.features.auth.presentation.AuthMessage
import com.clusterjam.mobile.features.catalog.domain.model.*
import com.clusterjam.mobile.features.catalog.presentation.detail.ProductDetailScreen
import com.clusterjam.mobile.features.catalog.presentation.detail.ProductDetailStatus
import com.clusterjam.mobile.features.catalog.presentation.detail.ProductDetailUiState
import com.clusterjam.mobile.features.catalog.presentation.list.CatalogListStatus
import com.clusterjam.mobile.features.catalog.presentation.list.CatalogListUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "es-rMX-w412dp-h915dp")
class CatalogFeedbackJvmTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun catalogSeparatesRefreshFromPaginationRetryAndShowsTheCorrespondingError() {
        var state by mutableStateOf(CatalogListUiState(status = CatalogListStatus.ERROR))
        var refreshes = 0
        var retries = 0
        compose.setContent {
            ClusterJAMClientTheme {
                CatalogScreen(state, onRefresh = { refreshes++ }, onLoadMore = { retries++ })
            }
        }
        node(R.string.auth_error_unexpected).assertExists()
        node(R.string.auth_retry).performClick()
        compose.runOnIdle {
            assertEquals(1, refreshes)
            state = state.copy(error = AuthMessage(R.string.auth_error_network))
        }
        node(R.string.auth_error_network).assertExists()
        compose.runOnIdle {
            state =
                CatalogListUiState(
                    status = CatalogListStatus.CONTENT,
                    loadMoreError = AuthMessage(R.string.auth_error_network),
                )
        }
        node(R.string.auth_retry).performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(1, retries)
            state = state.copy(cursorExpiredOnLoadMore = true)
        }
        compose
            .onAllNodesWithText(compose.activity.getString(R.string.catalog_refresh))
            .onLast()
            .performScrollTo()
            .performClick()
        compose.runOnIdle { assertEquals(2, refreshes) }
    }

    @Test
    fun filtersKeepInvalidPricesInTheSheetAndApplyValidCentsAndOptions() {
        val references =
            CatalogReferences(
                colors = listOf(GarmentColor(1, "Azul", "#333399")),
                sizes = listOf(GarmentSize(2, "M", 1)),
            )
        var applied = emptyList<Any?>()
        compose.setContent {
            ClusterJAMClientTheme {
                CatalogScreen(
                    state =
                        CatalogListUiState(
                            status = CatalogListStatus.CONTENT,
                            references = references,
                        ),
                    onApplyAdvancedFilters = { color, size, min, max ->
                        applied = listOf(color, size, min, max)
                    },
                )
            }
        }
        node(R.string.catalog_filters_button).performClick()
        compose.onNodeWithText("Azul").performClick()
        compose.onNodeWithText("M").performClick()
        val min = node(R.string.catalog_filters_price_min)
        val max = node(R.string.catalog_filters_price_max)
        min.performTextReplacement(".")
        node(R.string.catalog_error_invalid_min_price).assertExists()
        node(R.string.catalog_filters_apply).assertIsNotEnabled()
        min.performTextReplacement("20")
        max.performTextReplacement(".")
        node(R.string.catalog_error_invalid_max_price).assertExists()
        max.performTextReplacement("10")
        node(R.string.catalog_error_price_range_inverted).assertExists()
        node(R.string.catalog_filters_apply).assertIsNotEnabled()
        min.performTextReplacement("no-numérico")
        min.assert(hasText("20"))
        max.performTextReplacement("25.50")
        node(R.string.catalog_filters_apply).assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(listOf<Any?>(1, 2, 2000L, 2550L), applied) }
        node(R.string.catalog_filters_button).performClick()
        node(R.string.catalog_filters_clear).performClick()
        compose.runOnIdle { assertEquals(listOf(null, null, null, null), applied) }
    }

    @Test
    fun unavailableProductUsesItsHeaderArrowAndLoadFailuresKeepRetryAvailable() {
        var state by mutableStateOf(ProductDetailUiState(status = ProductDetailStatus.NOT_FOUND))
        var back = 0
        var retries = 0
        compose.setContent {
            ClusterJAMClientTheme {
                ProductDetailScreen(state, onBack = { back++ }, onRetry = { retries++ })
            }
        }
        node(R.string.catalog_detail_not_found_title).assertExists()
        compose
            .onNodeWithContentDescription(compose.activity.getString(R.string.nav_back))
            .performClick()
        compose.runOnIdle {
            assertEquals(1, back)
            state = state.copy(status = ProductDetailStatus.ERROR)
        }
        node(R.string.auth_error_unexpected).assertExists()
        node(R.string.auth_retry).performClick()
        compose.runOnIdle {
            assertEquals(1, retries)
            state = state.copy(error = AuthMessage(R.string.auth_error_network))
        }
        node(R.string.auth_error_network).assertExists()
        compose.runOnIdle {
            state =
                ProductDetailUiState(
                    status = ProductDetailStatus.CONTENT,
                    productName = "Playera",
                    loadMoreError = AuthMessage(R.string.auth_error_unexpected),
                )
        }
        node(R.string.auth_error_unexpected).assertExists()
    }

    private fun node(id: Int) = compose.onNodeWithText(compose.activity.getString(id))
}
