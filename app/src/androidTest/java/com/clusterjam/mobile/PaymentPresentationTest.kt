package com.clusterjam.mobile

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.clusterjam.mobile.core.ui.theme.ClusterJAMClientTheme
import com.clusterjam.mobile.features.payments.domain.*
import com.clusterjam.mobile.features.payments.presentation.*
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PaymentPresentationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val summary =
        PaymentSummary(
            "11111111-1111-4111-8111-111111111111",
            "8b2a6c41-2222-4222-8222-222222222222",
            PaymentStatus.PENDIENTE,
            59_900,
            "MXN",
        )

    @Test
    fun paymentConfirmationAndSuccessRemainDistinct() {
        var state by mutableStateOf(PaymentUiState(summary, loading = false))
        var completions = 0
        compose.setContent {
            ClusterJAMClientTheme {
                Surface(Modifier.fillMaxSize()) {
                    PaymentScreen(
                        state,
                        onPay = { state = state.copy(confirming = true) },
                        onRefresh = {},
                        onBack = {},
                        onDone = { completions++ },
                        demo = true,
                    )
                }
            }
        }
        compose.onNodeWithText("Pagar $599.00 MXN").assertIsDisplayed().assertIsEnabled()
        screenshot("payment-ready")
        compose.onNodeWithText("Pagar $599.00 MXN").performClick()
        compose
            .onNodeWithText(compose.activity.getString(R.string.payment_confirming_title))
            .assertIsDisplayed()
        compose.onNodeWithText("Pago confirmado.").assertDoesNotExist()
        screenshot("payment-confirming")
        compose.runOnIdle {
            state = PaymentUiState(summary.copy(status = PaymentStatus.PAGADO), loading = false)
        }
        compose.onNodeWithText("Pago confirmado.").assertIsDisplayed()
        compose.onNodeWithText("Volver al catálogo").assertDoesNotExist()
        screenshot("payment-confirmed")
        compose.onNodeWithContentDescription("Volver").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, completions) }
    }

    @Test
    fun compactLargeTextKeepsPayActionVisible() {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                ClusterJAMClientTheme {
                    Surface(Modifier.requiredSize(320.dp, 568.dp)) {
                        PaymentScreen(
                            PaymentUiState(summary, loading = false),
                            {},
                            {},
                            {},
                            demo = true,
                        )
                    }
                }
            }
        }
        compose.onNodeWithText("Pagar $599.00 MXN").assertIsDisplayed().assertIsEnabled()
        screenshot("payment-large-text")
    }

    private fun screenshot(name: String) {
        val folder = File(compose.activity.getExternalFilesDir(null), "payments").apply { mkdirs() }
        File(folder, "$name.png").outputStream().use {
            compose
                .onRoot()
                .captureToImage()
                .asAndroidBitmap()
                .compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}
