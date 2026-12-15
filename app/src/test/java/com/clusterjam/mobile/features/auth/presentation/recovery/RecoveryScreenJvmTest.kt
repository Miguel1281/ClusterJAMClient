package com.clusterjam.mobile.features.auth.presentation.recovery

import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.clusterjam.mobile.R
import com.clusterjam.mobile.core.ui.theme.ClusterJAMClientTheme
import com.clusterjam.mobile.features.auth.presentation.AuthMessage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "es-rMX-w412dp-h915dp")
class RecoveryScreenJvmTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val email = "client@example.com"

    @Test
    fun passwordChangeUsesTheVerifiedAddressAndDisablesActionsWhileRequesting() {
        var state by mutableStateOf(PasswordRecoveryUiState(email = email, isPasswordChange = true))
        var sends = 0
        show({ state }, onRequestCode = { sends++ })
        node(R.string.auth_change_password_title).assertIsDisplayed()
        node(R.string.auth_recovery_email).assertDoesNotExist()
        node(R.string.auth_recovery_request).performClick()
        compose.runOnIdle {
            assertEquals(1, sends)
            state = state.copy(operation = PasswordRecoveryOperation.REQUESTING)
        }
        node(R.string.auth_recovery_requesting).assertIsNotEnabled()
        compose.onNodeWithContentDescription(label(R.string.nav_back)).assertIsNotEnabled()
        compose.runOnIdle {
            state =
                state.copy(
                    operation = PasswordRecoveryOperation.ERROR,
                    step = PasswordRecoveryStep.NEW_CODE_REQUIRED,
                    error = AuthMessage(R.string.auth_validation_email),
                    retryAtMillis = System.currentTimeMillis() + 60_000,
                )
        }
        node(R.string.auth_validation_email).assertExists()
        node(R.string.auth_recovery_resend).assertIsNotEnabled()
    }

    @Test
    fun resetExplainsInvalidFieldsAndPermitsOnlyAValidMatchingPassword() {
        var state by mutableStateOf(PasswordRecoveryUiState(email = "inválido"))
        var updates = 0
        var changes = 0
        show({ state }, onUpdate = { updates++ }, onChangeEmail = { changes++ })
        node(R.string.auth_validation_email).assertExists()
        node(R.string.auth_recovery_request).assertIsNotEnabled()

        compose.runOnIdle {
            state = state.copy(email = email, step = PasswordRecoveryStep.ENTER_CODE, code = "12")
        }
        node(R.string.auth_validation_code).assertExists()
        node(R.string.auth_recovery_change_email).performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(1, changes)
            state = state.copy(code = "012345", password = "short", confirmation = "different")
        }
        node(R.string.auth_validation_password_short).assertExists()
        node(R.string.auth_password_mismatch).assertExists()
        node(R.string.auth_recovery_update).assertIsNotEnabled()
        compose.runOnIdle {
            state = state.copy(password = "GoodPass123!", confirmation = "GoodPass123!")
        }
        node(R.string.auth_recovery_update).assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals(1, updates)
            state = state.copy(operation = PasswordRecoveryOperation.SUBMITTING)
        }
        node(R.string.auth_recovery_updating).assertIsNotEnabled()
        compose.runOnIdle {
            state =
                state.copy(
                    step = PasswordRecoveryStep.COMPLETED,
                    operation = PasswordRecoveryOperation.IDLE,
                )
        }
        node(R.string.auth_recovery_update).assertDoesNotExist()
        node(R.string.auth_recovery_code).assertDoesNotExist()
    }

    @Test
    fun resendCountsDownWithoutBlockingPasswordUpdateAndEnablesAfterOneMinute() {
        var now = 1000L
        val state by
            mutableStateOf(
                PasswordRecoveryUiState(
                    email = email,
                    step = PasswordRecoveryStep.ENTER_CODE,
                    code = "012345",
                    password = "GoodPass123!",
                    confirmation = "GoodPass123!",
                    resendAtMillis = now + 60_000,
                ),
            )
        var sends = 0
        var updates = 0
        compose.mainClock.autoAdvance = false
        show({ state }, onRequestCode = { sends++ }, onUpdate = { updates++ }, nowMillis = { now })
        compose.mainClock.advanceTimeByFrame()
        val countdown = compose.onNodeWithText("Solicitar otro código en", substring = true)
        countdown.assertIsNotEnabled().performClick()
        node(R.string.auth_recovery_update).assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals(0, sends)
            assertEquals(1, updates)
            now += 59_000
        }
        compose.mainClock.advanceTimeBy(1000)
        countdown.assertIsNotEnabled()
        compose.runOnIdle { now += 1000 }
        compose.mainClock.advanceTimeBy(1000)
        node(R.string.auth_recovery_resend).assertIsEnabled().performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(1, sends)
        }
    }

    private fun show(
        state: () -> PasswordRecoveryUiState,
        onRequestCode: () -> Unit = {},
        onUpdate: () -> Unit = {},
        onChangeEmail: () -> Unit = {},
        nowMillis: () -> Long = { System.currentTimeMillis() },
    ) {
        compose.setContent {
            ClusterJAMClientTheme {
                PasswordRecoveryScreen(
                    state(),
                    {},
                    {},
                    {},
                    {},
                    onRequestCode,
                    onUpdate,
                    onChangeEmail,
                    {},
                    nowMillis,
                )
            }
        }
    }

    private fun label(id: Int) = compose.activity.getString(id)

    private fun node(id: Int) = compose.onNodeWithText(label(id))
}
