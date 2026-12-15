package com.clusterjam.mobile.features.payments

import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.clusterjam.mobile.R
import com.clusterjam.mobile.core.ui.theme.ClusterJAMClientTheme
import com.clusterjam.mobile.features.payments.domain.PaymentStatus
import com.clusterjam.mobile.features.payments.domain.PaymentSummary
import com.clusterjam.mobile.features.payments.presentation.PaymentScreen
import com.clusterjam.mobile.features.payments.presentation.PaymentUiState
import com.clusterjam.mobile.testutils.pullToRefresh
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "es-rMX-w412dp-h915dp")
class PaymentFeedbackJvmTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val pending = PaymentSummary("payment", "order", PaymentStatus.PENDIENTE, 59_900, "MXN")

    @Test
    fun paymentHeaderCompletesPaidAndRefundedPaymentsAndLeavesFailedPayments() {
        var state by mutableStateOf(PaymentUiState())
        var completed = 0
        var left = 0
        compose.setContent {
            ClusterJAMClientTheme {
                PaymentScreen(state, {}, {}, onBack = { left++ }, onDone = { completed++ })
            }
        }
        val back = compose.onNodeWithContentDescription(label(R.string.nav_back))
        for ((status, title) in
            listOf(
                PaymentStatus.PAGADO to R.string.payment_paid_title,
                PaymentStatus.REEMBOLSADO to R.string.payment_refunded_title,
                PaymentStatus.FALLIDO to R.string.payment_failed_title,
            )) {
            compose.runOnIdle {
                state = PaymentUiState(pending.copy(status = status), loading = false)
            }
            node(title).assertExists()
            assertEquals(
                1,
                compose
                    .onAllNodesWithContentDescription(label(R.string.nav_back))
                    .fetchSemanticsNodes()
                    .size,
            )
            back.performClick()
        }
        compose.runOnIdle { assertEquals(2 to 1, completed to left) }
    }

    @Test
    fun continueAppearsOnlyAfterServerConfirmationAndCompletesThePaymentFlow() {
        var state by
            mutableStateOf(PaymentUiState(summary = pending, loading = false, confirming = true))
        var completed = 0
        compose.setContent {
            ClusterJAMClientTheme {
                PaymentScreen(state, {}, {}, {}, onDone = { completed++ })
            }
        }
        node(R.string.payment_continue).assertDoesNotExist()
        compose.runOnIdle {
            state =
                state.copy(
                    summary = pending.copy(status = PaymentStatus.PAGADO),
                    confirming = false,
                )
        }
        node(R.string.payment_continue).assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, completed) }
    }

    @Test
    fun paymentShowsExplicitErrorsAndExplainsUnavailablePaymentOptions() {
        var state by
            mutableStateOf(PaymentUiState(summary = pending, loading = false, unavailable = true))
        var ready by mutableStateOf(true)
        var refreshes = 0
        compose.setContent {
            ClusterJAMClientTheme {
                PaymentScreen(state, {}, { refreshes++ }, {}, stripeReady = ready)
            }
        }
        node(R.string.payment_error_not_payable).assertExists()
        compose.runOnIdle {
            ready = false
            state = state.copy(unavailable = false)
        }
        node(R.string.payment_configuration_missing).assertExists()
        compose.runOnIdle { state = state.copy(confirming = true) }
        node(R.string.payment_configuration_missing).assertDoesNotExist()
        compose.pullToRefresh()
        compose.runOnIdle {
            assertEquals(1, refreshes)
            state =
                PaymentUiState(
                    loading = false,
                    message = R.string.payment_sheet_failed,
                    messageIsError = true,
                )
        }
        node(R.string.payment_sheet_failed).assertExists()
        compose.pullToRefresh()
        compose.runOnIdle { assertEquals(2, refreshes) }
    }

    private fun label(id: Int) = compose.activity.getString(id)

    private fun node(id: Int) = compose.onNodeWithText(label(id))
}
