package com.clusterjam.mobile.features.payments.presentation

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.clusterjam.mobile.core.ui.theme.ClusterJAMClientTheme
import com.clusterjam.mobile.features.payments.domain.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal fun demoPaymentState(status: PaymentStatus = PaymentStatus.PENDIENTE) =
    PaymentUiState(
        summary =
            PaymentSummary(
                "11111111-1111-4111-8111-111111111111",
                "8b2a6c41-2222-4222-8222-222222222222",
                status,
                59_900,
                "MXN",
            ),
        loading = false,
    )

// Debug navigation and Compose previews only. No repository, SDK, keys or network requests.
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PaymentPreviewScreen(onBack: () -> Unit = {}) {
    var state by remember { mutableStateOf(demoPaymentState()) }
    val scope = rememberCoroutineScope()
    var demoJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    Column(Modifier.fillMaxSize()) {
        FlowRow(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            listOf(
                    "Pago" to PaymentStatus.PENDIENTE,
                    "Listo" to PaymentStatus.PAGADO,
                    "Error" to PaymentStatus.FALLIDO,
                    "Reembolso" to PaymentStatus.REEMBOLSADO,
                )
                .forEach { (label, status) ->
                    FilterChip(
                        selected = state.summary?.status == status,
                        onClick = {
                            demoJob?.cancel()
                            state = demoPaymentState(status)
                        },
                        label = { Text(label) },
                    )
                }
        }
        Box(Modifier.weight(1f)) {
            PaymentScreen(
                state,
                demo = true,
                onBack = onBack,
                onDone = onBack,
                onRefresh = { state = demoPaymentState(PaymentStatus.PAGADO) },
                onPay = {
                    demoJob?.cancel()
                    state = state.copy(confirming = true)
                    demoJob = scope.launch {
                        delay(1_500)
                        state = demoPaymentState(PaymentStatus.PAGADO)
                    }
                },
            )
        }
    }
}

@Preview(showBackground = true, widthDp = 390, heightDp = 844)
@Composable
private fun PaymentPreview() {
    ClusterJAMClientTheme { PaymentScreen(demoPaymentState(), {}, {}, {}, demo = true) }
}

@Preview(showBackground = true, widthDp = 390, heightDp = 844)
@Composable
private fun PaymentSuccessPreview() {
    ClusterJAMClientTheme {
        PaymentScreen(demoPaymentState(PaymentStatus.PAGADO), {}, {}, {}, demo = true)
    }
}

@Preview(showBackground = true, widthDp = 320, heightDp = 568, fontScale = 2f)
@Composable
private fun PaymentLargeTextPreview() {
    ClusterJAMClientTheme { PaymentScreen(demoPaymentState(), {}, {}, {}, demo = true) }
}
