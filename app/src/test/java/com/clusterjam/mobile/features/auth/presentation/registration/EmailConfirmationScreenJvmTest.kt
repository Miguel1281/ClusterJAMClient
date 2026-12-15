package com.clusterjam.mobile.features.auth.presentation.registration

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.clusterjam.mobile.R
import com.clusterjam.mobile.core.ui.theme.ClusterJAMClientTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "es-rMX-w412dp-h915dp")
class EmailConfirmationScreenJvmTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun countdownDisablesResendingForOneMinuteWhileConfirmationStaysAvailable() {
        var now = 1000L
        var resends = 0
        var confirmations = 0
        compose.mainClock.autoAdvance = false
        compose.setContent {
            ClusterJAMClientTheme {
                EmailConfirmationScreen(
                    RegistrationUiState(
                        email = "client@example.com",
                        code = "012345",
                        step = RegistrationStep.WAITING_CODE,
                        resendAtMillis = 61_000,
                    ),
                    {},
                    { confirmations++ },
                    { resends++ },
                    {},
                    nowMillis = { now },
                )
            }
        }
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithText("Solicitar otro código en 60 s").assertIsNotEnabled().performClick()
        compose
            .onNodeWithText(compose.activity.getString(R.string.auth_confirmation_submit))
            .assertIsEnabled()
            .performClick()
        compose.runOnIdle {
            assertEquals(0, resends)
            assertEquals(1, confirmations)
            now += 59_000
        }
        compose.mainClock.advanceTimeBy(1000)
        compose.onNodeWithText("Solicitar otro código en 1 s").assertIsNotEnabled()
        compose.runOnIdle { now += 1000 }
        compose.mainClock.advanceTimeBy(1000)
        compose
            .onNodeWithText(compose.activity.getString(R.string.auth_confirmation_resend))
            .assertIsEnabled()
            .performClick()
        compose.runOnIdle { assertEquals(1, resends) }
    }
}
