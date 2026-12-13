package com.clusterjam.mobile.features.profile.presentation

import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.clusterjam.mobile.R
import com.clusterjam.mobile.core.ui.theme.ClusterJAMClientTheme
import com.clusterjam.mobile.features.profile.domain.model.*
import com.clusterjam.mobile.features.profile.domain.validation.AddressField
import com.clusterjam.mobile.features.profile.presentation.addresses.*
import com.clusterjam.mobile.testutils.pullToRefresh
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "es-rMX-w412dp-h915dp")
class PostalAddressFormJvmTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun catalogSelectionAndProviderOutageExposeTheCorrectFields() {
        val settlement = PostalSettlement("Ciudad de México", "Cuauhtémoc", "Centro")
        var state by
            mutableStateOf(
                AddressUiState(
                    stage = AddressStage.CREATE,
                    postalActive = true,
                    postalStatus = PostalStatus.FOUND,
                    postalSettlements = listOf(settlement),
                    values =
                        mapOf(
                            AddressField.POSTAL_CODE to "06000",
                            AddressField.STATE to settlement.state,
                            AddressField.MUNICIPALITY to settlement.municipality,
                        ),
                ),
            )
        var selected: PostalSettlement? = null
        compose.setContent {
            ClusterJAMClientTheme {
                AddressFormScreen(
                    state,
                    { _, _ -> },
                    {},
                    {},
                    {},
                    {},
                    {},
                    {},
                    onSelectSettlement = { selected = it },
                )
            }
        }
        field(R.string.address_state).performScrollTo().assertIsNotEnabled()
        field(R.string.address_municipality).performScrollTo().assertIsNotEnabled()
        field(R.string.address_neighborhood).performScrollTo().performClick()
        compose.onNodeWithText("Centro · Cuauhtémoc").performClick()
        compose.runOnIdle {
            assertEquals(settlement, selected)
            state = state.copy(postalStatus = PostalStatus.MANUAL, postalSettlements = emptyList())
        }
        field(R.string.address_state).performScrollTo().assertIsEnabled()
        field(R.string.address_municipality).performScrollTo().assertIsEnabled()
        field(R.string.address_neighborhood).performScrollTo().assertIsEnabled()
        field(R.string.address_postal_manual).assertExists()
    }

    @Test
    fun createAndEditUseTheRequestedFieldOrderAndKeepDefaultLast() {
        var state by
            mutableStateOf(
                AddressUiState(
                    stage = AddressStage.CREATE,
                    postalActive = true,
                    postalStatus = PostalStatus.MANUAL,
                ),
            )
        compose.setContent {
            ClusterJAMClientTheme { AddressFormScreen(state, { _, _ -> }, {}, {}, {}, {}, {}, {}) }
        }
        fun assertOrder() {
            val labels =
                listOf(
                    R.string.address_label,
                    R.string.address_recipient,
                    R.string.address_street,
                    R.string.address_exterior,
                    R.string.address_interior,
                    R.string.address_postal,
                    R.string.address_state,
                    R.string.address_municipality,
                    R.string.address_neighborhood,
                    R.string.address_default,
                )
            val positions = labels.map { field(it).getUnclippedBoundsInRoot().top.value }
            assertTrue(
                "Address fields must follow the requested vertical order: $positions",
                positions.zipWithNext().all { (before, after) -> before < after },
            )
        }
        assertOrder()
        compose.runOnIdle {
            state =
                state.copy(
                    stage = AddressStage.EDIT,
                    postalActive = false,
                    postalStatus = PostalStatus.IDLE,
                )
        }
        assertOrder()
    }

    @Test
    fun missingNeighborhoodUsesOneEditableFieldAndKeepsTheExistingCallback() {
        var state by
            mutableStateOf(
                AddressUiState(
                    stage = AddressStage.CREATE,
                    postalActive = true,
                    postalStatus = PostalStatus.FOUND,
                    postalSettlements =
                        listOf(PostalSettlement("Ciudad de México", "Cuauhtémoc", "Centro")),
                ),
            )
        var edited = ""
        compose.setContent {
            ClusterJAMClientTheme {
                AddressFormScreen(
                    state,
                    { field, text ->
                        edited = text
                        state = state.copy(values = state.values + (field to text))
                    },
                    {},
                    {},
                    {},
                    {},
                    {},
                    {},
                    onNeighborhoodNotListed = {
                        state = state.copy(neighborhoodNotListed = it)
                    },
                )
            }
        }
        field(R.string.address_neighborhood).performScrollTo()
        field(R.string.address_postal_not_listed).performScrollTo().performClick()
        field(R.string.address_neighborhood)
            .performScrollTo()
            .performTextReplacement("Nueva colonia")
        compose.runOnIdle { assertEquals("Nueva colonia", edited) }
        compose
            .onAllNodesWithText(compose.activity.getString(R.string.address_neighborhood))
            .assertCountEquals(1)
        field(R.string.address_postal_not_listed).performScrollTo().performClick()
        field(R.string.address_neighborhood).performScrollTo().performClick()
        compose.onNodeWithText("Centro · Cuauhtémoc").assertExists()
    }

    @Test
    fun postalFeedbackShowsOnlyLoadingAndFailuresAndKeepsRetryAction() {
        var state by
            mutableStateOf(
                AddressUiState(stage = AddressStage.CREATE, postalActive = true, needsRead = false),
            )
        var retries = 0
        compose.setContent {
            ClusterJAMClientTheme {
                AddressFormScreen(
                    state,
                    { _, _ -> },
                    {},
                    {},
                    {},
                    {},
                    {},
                    {},
                    onRetryPostal = { retries++ },
                )
            }
        }
        field(R.string.address_postal_loading).assertDoesNotExist()
        field(R.string.address_postal_retry).assertDoesNotExist()
        compose.runOnIdle { state = state.copy(postalStatus = PostalStatus.LOADING) }
        field(R.string.address_postal_loading).assertExists()
        compose.runOnIdle { state = state.copy(postalStatus = PostalStatus.NOT_FOUND) }
        field(R.string.address_postal_not_found).assertExists()
        compose.pullToRefresh()
        compose.runOnIdle {
            assertEquals(1, retries)
            state = state.copy(postalStatus = PostalStatus.MANUAL)
        }
        field(R.string.address_postal_manual).assertExists()
        compose.pullToRefresh()
        compose.runOnIdle {
            assertEquals(2, retries)
            state = state.copy(isWriting = true)
        }
        field(R.string.address_postal_retry).assertDoesNotExist()
    }

    private fun field(resource: Int) = compose.onNodeWithText(compose.activity.getString(resource))
}
