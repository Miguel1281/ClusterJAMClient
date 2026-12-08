package com.clusterjam.mobile.features.payments.presentation

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.clusterjam.mobile.BuildConfig
import com.clusterjam.mobile.core.ui.theme.JamColors
import com.stripe.android.paymentsheet.PaymentSheet
import kotlinx.coroutines.launch

@Composable
fun PaymentRoute(
    paymentId: String,
    viewModel: PaymentViewModel,
    sheet: PaymentSheet?,
    onBack: () -> Unit,
    onDone: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val key = BuildConfig.STRIPE_PUBLISHABLE_KEY
    val configured = key.isNotEmpty() && sheet != null
    BackHandler(onBack = onBack)
    LaunchedEffect(paymentId) { viewModel.load(paymentId) }
    DisposableEffect(owner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> viewModel.onVisible()
                Lifecycle.Event.ON_STOP -> viewModel.onHidden()
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) viewModel.onVisible()
        onDispose {
            owner.lifecycle.removeObserver(observer)
            viewModel.onHidden()
        }
    }
    PaymentScreen(
        state = state,
        stripeReady = configured,
        testMode = key.startsWith("pk_test_"),
        onBack = onBack,
        onDone = onDone,
        onRefresh = viewModel::refresh,
        onPay = {
            if (sheet != null)
                scope.launch {
                    val launch = viewModel.preparePayment() ?: return@launch
                    if (!owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                        viewModel.onSheetCanceled()
                        return@launch
                    }
                    try {
                        sheet.presentWithPaymentIntent(
                            launch.clientSecret,
                            paymentSheetConfiguration(),
                        )
                    } catch (_: Exception) {
                        viewModel.onSheetFailed()
                    }
                }
        },
    )
}

private fun paymentSheetConfiguration(): PaymentSheet.Configuration {
    val colors =
        PaymentSheet.Colors.Builder.light()
            .primary(JamColors.Text.toArgb())
            .surface(0xFFF7F5F2.toInt())
            .component(0xFFFFFFFF.toInt())
            .componentBorder(JamColors.Border.toArgb())
            .onComponent(JamColors.Text.toArgb())
            .onSurface(JamColors.Text.toArgb())
            .error(JamColors.Error.toArgb())
            .build()
    return PaymentSheet.Configuration.Builder("Cluster JAM")
        .allowsDelayedPaymentMethods(false)
        .appearance(
            PaymentSheet.Appearance(
                colorsLight = colors,
                colorsDark = colors,
                shapes = PaymentSheet.Shapes(cornerRadiusDp = 12f, borderStrokeWidthDp = 1f),
            ),
        )
        .build()
}
