package com.clusterjam.mobile.features.payments.presentation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clusterjam.mobile.R
import com.clusterjam.mobile.core.ui.components.FeedbackTone
import com.clusterjam.mobile.core.ui.components.PrimaryButton
import com.clusterjam.mobile.core.ui.components.StatusMessage
import com.clusterjam.mobile.core.ui.theme.JamColors
import com.clusterjam.mobile.features.catalog.domain.formatting.MxnPriceFormatter
import com.clusterjam.mobile.features.payments.domain.PaymentStatus
import java.util.Locale

@Composable
fun PaymentScreen(
    state: PaymentUiState,
    onPay: () -> Unit,
    onRefresh: () -> Unit,
    onBack: () -> Unit,
    onDone: () -> Unit = onBack,
    stripeReady: Boolean = true,
    testMode: Boolean = false,
    demo: Boolean = false,
) {
    val largeText = LocalDensity.current.fontScale > 1.3f
    val payment = state.summary
    val status = payment?.status
    val pending = status == PaymentStatus.PENDIENTE
    val paid = status == PaymentStatus.PAGADO
    val refunded = status == PaymentStatus.REEMBOLSADO
    val terminal = status != null && !pending
    val title =
        when {
            state.confirming && pending -> R.string.payment_confirming_title
            paid -> R.string.payment_paid_title
            refunded -> R.string.payment_refunded_title
            status == PaymentStatus.CANCELADO -> R.string.payment_canceled_title
            status == PaymentStatus.FALLIDO -> R.string.payment_failed_title
            payment == null && !state.loading -> R.string.payment_error_title
            else -> R.string.payment_heading
        }
    val subtitle =
        when {
            state.confirming && pending -> R.string.payment_confirming_body
            paid -> R.string.payment_paid_body
            refunded -> R.string.payment_refunded_body
            status == PaymentStatus.CANCELADO -> R.string.payment_canceled_body
            status == PaymentStatus.FALLIDO -> R.string.payment_failed_body
            else -> R.string.payment_subtitle
        }
    Box(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(Modifier.widthIn(max = 600.dp).fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        painterResource(R.drawable.ic_arrow_back),
                        stringResource(R.string.payment_back),
                    )
                }
                Text(
                    stringResource(R.string.payment_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    painterResource(R.drawable.ic_payment_shield),
                    null,
                    modifier = Modifier.size(20.dp),
                    tint = JamColors.Success,
                )
                Spacer(Modifier.width(12.dp))
            }
            Column(
                Modifier.weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                if (demo || testMode) {
                    Surface(color = JamColors.Highlight, shape = RoundedCornerShape(50)) {
                        Text(
                            stringResource(
                                if (demo) R.string.payment_demo_notice
                                else R.string.payment_test_mode,
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
                PaymentProgress(complete = paid || refunded)
                Column(
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (terminal) {
                        Surface(
                            color =
                                if (paid || refunded) JamColors.SuccessBackground
                                else JamColors.Highlight,
                            shape = CircleShape,
                        ) {
                            Icon(
                                painterResource(
                                    if (paid || refunded) R.drawable.ic_payment_check
                                    else R.drawable.ic_payment_card,
                                ),
                                null,
                                modifier = Modifier.padding(14.dp).size(28.dp),
                                tint = if (paid || refunded) JamColors.Success else JamColors.Text,
                            )
                        }
                    }
                    Text(
                        stringResource(title),
                        style = MaterialTheme.typography.headlineLarge,
                        modifier = Modifier.semantics { heading() },
                    )
                    if (payment != null || state.loading)
                        Text(
                            stringResource(subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                }
                if (state.loading) {
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 40.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.dp)
                        Text(
                            stringResource(R.string.payment_loading),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                if (payment != null) {
                    AmountCard(state)
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(20.dp),
                        border = BorderStroke(1.dp, JamColors.Border),
                    ) {
                        Column(
                            Modifier.padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                Surface(
                                    color = JamColors.Highlight,
                                    shape = RoundedCornerShape(14.dp),
                                ) {
                                    Icon(
                                        painterResource(R.drawable.ic_tshirt),
                                        null,
                                        Modifier.padding(14.dp).size(26.dp),
                                    )
                                }
                                Column(
                                    Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        stringResource(R.string.payment_order_title),
                                        style = MaterialTheme.typography.titleMedium,
                                    )
                                    Text(
                                        stringResource(R.string.payment_order_reference),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = JamColors.Muted,
                                    )
                                    Text(
                                        payment.orderId.take(8).uppercase(Locale.ROOT),
                                        style = MaterialTheme.typography.labelLarge,
                                    )
                                }
                            }
                            HorizontalDivider(color = JamColors.Border)
                            Text(
                                stringResource(R.string.payment_order_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = JamColors.Muted,
                            )
                        }
                    }
                    if (pending && !state.confirming)
                        PaymentMethod(onPay, state.canPay && stripeReady)
                    if (state.confirming && pending) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            Text(
                                stringResource(R.string.payment_badge_confirming),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                    if (state.unavailable && pending && state.message == null)
                        StatusMessage(
                            stringResource(R.string.payment_error_not_payable),
                            FeedbackTone.Info,
                        )
                    if (!stripeReady && pending && !state.confirming)
                        StatusMessage(
                            stringResource(R.string.payment_error_unavailable),
                            FeedbackTone.Info,
                        )
                }
                state.message?.let {
                    StatusMessage(
                        stringResource(it),
                        if (state.messageIsError) FeedbackTone.Error else FeedbackTone.Info,
                    )
                }
                if (payment != null) {
                    if (largeText && pending && !state.confirming)
                        Text(
                            stringResource(R.string.payment_security_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = JamColors.Muted,
                        )
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_lock),
                            null,
                            Modifier.size(14.dp),
                            tint = JamColors.Muted,
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            stringResource(R.string.payment_protected),
                            style = MaterialTheme.typography.bodySmall,
                            color = JamColors.Muted,
                        )
                    }
                }
            }
            if (!state.loading) {
                Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 8.dp) {
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        when {
                            state.confirming && pending ->
                                PrimaryButton(
                                    stringResource(R.string.payment_refresh),
                                    onRefresh,
                                    loading = state.refreshing,
                                )
                            pending -> {
                                PrimaryButton(
                                    text =
                                        if (state.opening) stringResource(R.string.payment_opening)
                                        else
                                            stringResource(
                                                R.string.payment_pay,
                                                MxnPriceFormatter.format(payment.amountCents),
                                            ),
                                    onClick = onPay,
                                    enabled = state.canPay && stripeReady,
                                    loading = state.opening || state.refreshing,
                                    showArrow = !state.opening && !largeText,
                                )
                                if (state.unavailable)
                                    TextButton(onClick = onRefresh, enabled = !state.refreshing) {
                                        Text(stringResource(R.string.payment_refresh))
                                    }
                                if (!largeText)
                                    Text(
                                        stringResource(R.string.payment_security_hint),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = JamColors.Muted,
                                    )
                            }
                            terminal ->
                                PrimaryButton(
                                    stringResource(
                                        if (paid || refunded) R.string.payment_done_action
                                        else R.string.payment_back,
                                    ),
                                    if (paid || refunded) onDone else onBack,
                                )
                            else ->
                                PrimaryButton(
                                    stringResource(R.string.payment_retry),
                                    onRefresh,
                                    loading = state.refreshing,
                                )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PaymentProgress(complete: Boolean) {
    val labels =
        listOf(
            R.string.payment_step_summary,
            R.string.payment_step_payment,
            R.string.payment_step_done,
        )
    if (LocalDensity.current.fontScale > 1.3f) {
        Column(
            Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                labels.forEachIndexed { index, _ ->
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        StepMarker(index, complete || index <= 1, complete, largeText = true)
                    }
                }
            }
            Text(
                stringResource(
                    if (complete) R.string.payment_step_done else R.string.payment_step_payment,
                ),
                style = MaterialTheme.typography.labelLarge,
            )
        }
        return
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        labels.forEachIndexed { index, label ->
            val active = complete || index <= 1
            Row(
                Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                StepMarker(index, active, complete, largeText = false)
                Text(
                    stringResource(label),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (active) JamColors.Text else JamColors.Muted,
                )
            }
        }
    }
}

@Composable
private fun StepMarker(index: Int, active: Boolean, complete: Boolean, largeText: Boolean) {
    val scale = if (largeText) LocalDensity.current.fontScale else 1f
    Surface(color = if (active) JamColors.Text else JamColors.Highlight, shape = CircleShape) {
        Box(Modifier.size((24 * scale).dp), contentAlignment = Alignment.Center) {
            if (index == 0 || complete)
                Icon(
                    painterResource(R.drawable.ic_payment_check),
                    null,
                    Modifier.size((13 * scale).dp),
                    tint = Color.White,
                )
            else
                Text(
                    (index + 1).toString(),
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (active) Color.White else JamColors.Muted,
                )
        }
    }
}

@Composable
private fun AmountCard(state: PaymentUiState) {
    val payment = requireNotNull(state.summary)
    val paid = payment.status in setOf(PaymentStatus.PAGADO, PaymentStatus.REEMBOLSADO)
    val badge =
        when {
            state.confirming && payment.status == PaymentStatus.PENDIENTE ->
                R.string.payment_badge_confirming
            payment.status == PaymentStatus.PAGADO -> R.string.payment_badge_paid
            payment.status == PaymentStatus.REEMBOLSADO -> R.string.payment_badge_refunded
            payment.status == PaymentStatus.CANCELADO -> R.string.payment_badge_canceled
            payment.status == PaymentStatus.FALLIDO -> R.string.payment_badge_failed
            else -> R.string.payment_badge_pending
        }
    Surface(color = JamColors.Text, contentColor = Color.White, shape = RoundedCornerShape(24.dp)) {
        Box {
            Canvas(Modifier.matchParentSize()) {
                drawCircle(
                    Color.White.copy(alpha = 0.035f),
                    radius = size.width * 0.44f,
                    center = androidx.compose.ui.geometry.Offset(size.width, 0f),
                )
                drawCircle(
                    Color.White.copy(alpha = 0.025f),
                    radius = size.width * 0.64f,
                    center = androidx.compose.ui.geometry.Offset(size.width, 0f),
                )
            }
            Column(
                Modifier.fillMaxWidth().padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(R.drawable.ic_monogram), null, Modifier.size(24.dp))
                    Spacer(Modifier.weight(1f))
                    Surface(
                        color = Color.White.copy(alpha = 0.12f),
                        contentColor = Color.White,
                        shape = RoundedCornerShape(50),
                    ) {
                        Text(
                            stringResource(badge),
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        stringResource(
                                if (paid) R.string.payment_total_paid else R.string.payment_total,
                            )
                            .uppercase(Locale.ROOT),
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.7f),
                    )
                    val amount = MxnPriceFormatter.format(payment.amountCents).removeSuffix(" MXN")
                    Text(
                        amount,
                        fontSize = if (amount.length > 11) 28.sp else 40.sp,
                        lineHeight = 48.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = (-1).sp,
                    )
                    Text(
                        "MXN",
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White.copy(alpha = 0.7f),
                    )
                }
            }
        }
    }
}

@Composable
private fun PaymentMethod(onPay: () -> Unit, enabled: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            stringResource(R.string.payment_method_title),
            style = MaterialTheme.typography.titleMedium,
        )
        Surface(
            onClick = onPay,
            enabled = enabled,
            color = Color.White,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, JamColors.Border),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Icon(painterResource(R.drawable.ic_payment_card), null, Modifier.size(28.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(
                        stringResource(R.string.payment_card_title),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        stringResource(R.string.payment_card_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = JamColors.Muted,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("VISA", "mastercard").forEach { brand ->
                            Surface(color = JamColors.Highlight, shape = RoundedCornerShape(4.dp)) {
                                Text(
                                    brand,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }
                }
                Icon(
                    painterResource(R.drawable.ic_chevron),
                    null,
                    Modifier.size(16.dp),
                    tint = JamColors.Muted,
                )
            }
        }
    }
}
