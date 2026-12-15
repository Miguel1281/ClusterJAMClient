package com.clusterjam.mobile.features.profile.presentation

import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.clusterjam.mobile.R
import com.clusterjam.mobile.core.ui.theme.ClusterJAMClientTheme
import com.clusterjam.mobile.features.auth.presentation.AuthMessage
import com.clusterjam.mobile.features.profile.domain.model.*
import com.clusterjam.mobile.features.profile.domain.validation.ProfileValidationError
import com.clusterjam.mobile.features.profile.presentation.addresses.*
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "es-rMX-w412dp-h915dp")
class ProfileFormJvmTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun editingUsesTheHeaderArrowAndConfirmsBeforeDiscardingChanges() {
        var state by
            mutableStateOf(
                ProfileFormUiState(mode = ProfileFormMode.EDIT, isOpen = true, dirty = true),
            )
        var returns = 0
        var acceptedPhone = ""
        compose.setContent {
            ClusterJAMClientTheme {
                ProfileFormScreen(
                    state,
                    {},
                    { acceptedPhone = it },
                    {},
                    {},
                    {},
                    {},
                    {},
                    onBack = { returns++ },
                    onContinue = {},
                )
            }
        }
        val phone = node(R.string.profile_phone)
        phone.performTextReplacement("55 12345678")
        compose.runOnIdle { assertEquals("5512345678", acceptedPhone) }
        phone.performTextReplacement("5512345678")
        compose.runOnIdle { assertEquals("5512345678", acceptedPhone) }
        val arrow = compose.onNodeWithContentDescription(label(R.string.nav_back))
        arrow.performClick()
        node(R.string.profile_keep_editing).performClick()
        compose.runOnIdle {
            assertEquals(0, returns)
            state = state.copy(isSaving = true)
        }
        arrow.assertIsNotEnabled()
        node(R.string.profile_saving).assertIsNotEnabled()
        compose.runOnIdle { state = state.copy(isSaving = false) }
        arrow.performClick()
        node(R.string.profile_discard).performClick()
        compose.runOnIdle { assertEquals(1, returns) }
    }

    @Test
    fun reviewOffersBothDraftChoicesAndKeepsMandatoryOnboardingOnTheForm() {
        var state by
            mutableStateOf(
                ProfileFormUiState(isOpen = true, needsReview = true, snapshot = snapshot()),
            )
        var kept = 0
        var replaced = 0
        var continued = 0
        compose.setContent {
            ClusterJAMClientTheme {
                ProfileFormScreen(
                    state,
                    {},
                    {},
                    {},
                    {},
                    {},
                    onKeepDraft = { kept++ },
                    onUseServer = { replaced++ },
                    onBack = null,
                    onContinue = { continued++ },
                )
            }
        }
        compose.onNodeWithContentDescription(label(R.string.nav_back)).assertDoesNotExist()
        node(R.string.profile_save).assertIsNotEnabled()
        node(R.string.profile_keep_draft).performScrollTo().performClick()
        node(R.string.profile_use_server).performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(1 to 1, kept to replaced)
            state =
                state.copy(
                    needsReview = false,
                    needsReload = false,
                    validationError = ProfileValidationError.INVALID_PHONE,
                )
        }
        node(R.string.profile_validation_phone).assertExists()
        compose.runOnIdle {
            state =
                state.copy(
                    validationError = null,
                    error = AuthMessage(R.string.profile_saved_pending),
                )
        }
        node(R.string.profile_saved_pending).assertExists()
        node(R.string.profile_continue).assertDoesNotExist()
        compose.runOnIdle { state = state.copy(error = null, saved = true, isOpen = false) }
        node(R.string.profile_saved).assertExists()
        node(R.string.profile_continue).performClick()
        compose.runOnIdle { assertEquals(1, continued) }
    }

    @Test
    fun addressListAndDraftProvideOneBackButtonAndKeepActionsDisabledDuringWrites() {
        var state by mutableStateOf(AddressUiState())
        var exits = 0
        compose.setContent {
            ClusterJAMClientTheme {
                if (state.stage == AddressStage.LIST) {
                    AddressListScreen(state, {}, {}, {}, {}, {}, {}, {}, onBack = { exits++ })
                } else {
                    AddressFormScreen(state, { _, _ -> }, {}, {}, {}, {}, {}, onBack = { exits++ })
                }
            }
        }
        val arrow = compose.onNodeWithContentDescription(label(R.string.nav_back))
        node(R.string.address_title).assertIsDisplayed()
        arrow.performClick()
        compose.runOnIdle {
            assertEquals(1, exits)
            state = state.copy(isWriting = true, notice = AuthMessage(R.string.address_saved))
        }
        arrow.assertIsNotEnabled()
        node(R.string.address_create).assertIsNotEnabled()
        compose.runOnIdle {
            state = AddressUiState(stage = AddressStage.EDIT, dirty = true, isWriting = true)
        }
        node(R.string.address_edit).assertIsDisplayed()
        arrow.assertIsNotEnabled()
        compose.runOnIdle { state = state.copy(isWriting = false) }
        arrow.performClick()
        node(R.string.profile_discard).performClick()
        compose.runOnIdle { assertEquals(2, exits) }
    }

    @Test
    fun profileShowsProvisioningAndLoadErrorsBeforeDisplayingContactDetails() {
        var state by
            mutableStateOf(
                ProfileUiState(status = ProfileLoadStatus.PROVISIONING, automaticRetry = true),
            )
        compose.setContent { ClusterJAMClientTheme { ProfileScreen({}, state = state) } }
        node(R.string.profile_provisioning_retry).assertExists()
        compose.runOnIdle { state = state.copy(automaticRetry = false) }
        node(R.string.profile_provisioning).assertExists()
        compose.runOnIdle {
            state =
                ProfileUiState(
                    status = ProfileLoadStatus.ERROR,
                    error = AuthMessage(R.string.auth_error_network),
                )
        }
        node(R.string.auth_error_network).assertExists()
        compose.runOnIdle {
            state = ProfileUiState(status = ProfileLoadStatus.READY, snapshot = snapshot())
        }
        node(R.string.profile_completed).assertDoesNotExist()
        compose.runOnIdle { state = state.copy(snapshot = snapshot(OnboardingStatus.PENDING)) }
        node(R.string.profile_pending).assertExists()
    }

    private fun snapshot(status: OnboardingStatus = OnboardingStatus.COMPLETED) =
        ProfileSnapshot(
            CustomerProfile(
                "client",
                "Ana López",
                "5512345678",
                "client@example.com",
                status,
                "",
                "",
            ),
            "\"etag\"",
        )

    private fun label(id: Int) = compose.activity.getString(id)

    private fun node(id: Int) = compose.onNodeWithText(label(id))
}
