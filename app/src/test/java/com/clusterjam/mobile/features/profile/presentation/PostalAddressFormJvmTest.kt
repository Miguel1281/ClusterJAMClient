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
import org.junit.Assert.assertEquals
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
        field(R.string.address_postal_choose).performScrollTo().performClick()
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

    private fun field(resource: Int) = compose.onNodeWithText(compose.activity.getString(resource))
}
