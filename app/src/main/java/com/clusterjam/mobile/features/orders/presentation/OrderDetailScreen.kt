package com.clusterjam.mobile.features.orders.presentation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.ImageLoader
import com.clusterjam.mobile.R
import com.clusterjam.mobile.core.ui.components.BackNavigationButton
import com.clusterjam.mobile.core.ui.components.BottomFeedbackHost
import com.clusterjam.mobile.core.ui.components.FeedbackTone
import com.clusterjam.mobile.core.ui.components.JamPanel
import com.clusterjam.mobile.core.ui.components.LabeledDetail
import com.clusterjam.mobile.core.ui.components.PrimaryButton
import com.clusterjam.mobile.core.ui.components.ProvideFeedbackHost
import com.clusterjam.mobile.core.ui.components.RefreshableContent
import com.clusterjam.mobile.core.ui.components.TransientFeedback
import com.clusterjam.mobile.core.ui.theme.JamColors
import com.clusterjam.mobile.features.catalog.domain.formatting.MxnPriceFormatter
import com.clusterjam.mobile.features.orders.domain.*

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OrderDetailScreen(
    state: OrderDetailUiState,
    imageLoader: ImageLoader? = null,
    onBack: () -> Unit = {},
    onRefresh: () -> Unit = {},
    onPay: (String) -> Unit = {},
    onCancelOrder: () -> Unit = {},
    onDismissStockUnavailable: () -> Unit = {},
    onOpenPreviews: (String) -> Unit = {},
    onClosePreviews: () -> Unit = {},
    resolvePreviewDownload: suspend (lineId: String, artifactId: String) -> Result<String> =
        { _, _ ->
            Result.failure(IllegalStateException())
        },
) {
    var confirmCancel by remember { mutableStateOf(false) }
    val feedback =
        state.error?.let(::ordersErrorRes)
            ?: when (state.notice) {
                OrderDetailNotice.CANCELLATION_REQUESTED ->
                    R.string.order_detail_notice_cancel_requested
                OrderDetailNotice.VERSION_REFRESHED -> R.string.order_detail_notice_refreshed
                null -> null
            }
    TransientFeedback(
        feedback?.let { stringResource(it) },
        tone = if (state.error != null) FeedbackTone.Error else FeedbackTone.Info,
    )

    RefreshableContent(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter,
        isRefreshing = state.loading || state.refreshing,
        onRefresh = onRefresh,
        enabled = !state.loading && !state.refreshing && !state.canceling,
    ) {
        Column(Modifier.widthIn(max = 700.dp).fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BackNavigationButton(onBack, modifier = Modifier.testTag("orderDetailBack"))
                Text(
                    stringResource(R.string.order_detail_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Column(
                Modifier.weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                if (state.loading && state.order == null) {
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 48.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.dp)
                        Text(
                            stringResource(R.string.order_detail_loading),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }

                state.order?.let { order ->
                    OrderLiveBanner(order)
                    OrderHeroCard(order)
                    OrderProgressTimeline(order)
                    OrderLinesCard(
                        lines = order.lines,
                        onOpenPreviews = onOpenPreviews,
                    )
                    OrderDeliveryCard(order)
                    OrderContactAndSummaryCard(order)
                }
            }

            state.order?.let { order ->
                if (order.canPay || order.canCancel) {
                    Surface(shadowElevation = 8.dp, color = MaterialTheme.colorScheme.surface) {
                        Column(
                            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (state.refreshing || state.canceling) {
                                LinearProgressIndicator(Modifier.fillMaxWidth())
                            }
                            if (order.canPay && order.paymentId != null) {
                                PrimaryButton(
                                    text =
                                        stringResource(
                                            R.string.order_detail_pay_now,
                                            MxnPriceFormatter.format(order.totalCents),
                                        ),
                                    onClick = { onPay(order.paymentId) },
                                    enabled = !state.canceling,
                                    showArrow = true,
                                )
                            }
                            if (order.canCancel) {
                                OutlinedButton(
                                    onClick = { confirmCancel = true },
                                    enabled = !state.canceling,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                    shape = MaterialTheme.shapes.medium,
                                    colors =
                                        ButtonDefaults.outlinedButtonColors(
                                            contentColor = JamColors.Error,
                                        ),
                                    border = BorderStroke(1.dp, JamColors.Error.copy(alpha = 0.4f)),
                                ) {
                                    Text(
                                        stringResource(
                                            if (state.canceling) R.string.order_detail_canceling
                                            else R.string.order_detail_cancel_action,
                                        ),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmCancel) {
        AlertDialog(
            onDismissRequest = { confirmCancel = false },
            title = { Text(stringResource(R.string.order_detail_cancel_title)) },
            text = { Text(stringResource(R.string.order_detail_cancel_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmCancel = false
                        onCancelOrder()
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = JamColors.Error),
                ) {
                    Text(stringResource(R.string.order_detail_cancel_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmCancel = false }) {
                    Text(stringResource(R.string.order_detail_cancel_keep))
                }
            },
        )
    }

    if (state.stockUnavailableNotice && state.order?.stockUnavailable == true) {
        AlertDialog(
            modifier = Modifier.testTag("stockUnavailableDialog"),
            onDismissRequest = onDismissStockUnavailable,
            title = { Text(stringResource(R.string.order_stock_unavailable_title)) },
            text = { Text(stringResource(R.string.order_stock_unavailable_body)) },
            confirmButton = {
                TextButton(onClick = onDismissStockUnavailable) {
                    Text(stringResource(R.string.order_stock_unavailable_acknowledge))
                }
            },
        )
    }

    if (state.previewDialogLineId != null) {
        OrderPreviewsDialog(
            lineId = state.previewDialogLineId,
            loading = state.loadingPreviews,
            previews = state.linePreviews,
            error = state.previewError,
            imageLoader = imageLoader,
            resolvePreviewDownload = resolvePreviewDownload,
            onDismiss = onClosePreviews,
        )
    }
}

@Composable
private fun OrderHeroCard(order: OrderSnapshot) {
    Surface(
        color = JamColors.Text,
        contentColor = Color.White,
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Box {
            Canvas(Modifier.matchParentSize()) {
                drawCircle(
                    Color.White.copy(alpha = 0.04f),
                    radius = size.width * 0.42f,
                    center = Offset(size.width, 0f),
                )
                drawCircle(
                    Color.White.copy(alpha = 0.025f),
                    radius = size.width * 0.62f,
                    center = Offset(size.width, 0f),
                )
            }
            Column(
                Modifier.fillMaxWidth().padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        stringResource(R.string.order_detail_folio, order.folio),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                        fontWeight = FontWeight.SemiBold,
                    )
                    Surface(
                        color = Color.White.copy(alpha = 0.14f),
                        contentColor = Color.White,
                        shape = RoundedCornerShape(50),
                    ) {
                        Text(
                            stringResource(orderStatusLabel(order.status, order.delivery.mode)),
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        stringResource(R.string.order_detail_total_label),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.7f),
                    )
                    val amount = MxnPriceFormatter.format(order.totalCents).removeSuffix(" MXN")
                    Text(
                        amount,
                        fontSize = if (amount.length > 11) 26.sp else 36.sp,
                        lineHeight = 42.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = (-0.8).sp,
                    )
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "MXN · ${formatOrderDate(order.createdAtMillis)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.75f),
                        )
                        order.paymentStatus?.let { payStatus ->
                            Text(
                                stringResource(orderPaymentStatusLabel(payStatus)),
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White.copy(alpha = 0.9f),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OrderLiveBanner(order: OrderSnapshot) {
    val content: Triple<Int, Int, FeedbackTone>? =
        when {
            order.stockUnavailable ->
                Triple(
                    R.string.order_stock_unavailable_title,
                    R.string.order_stock_unavailable_body,
                    FeedbackTone.Error,
                )
            order.status == OrderStatus.CANCELADO ->
                Triple(
                    R.string.order_status_canceled,
                    R.string.order_detail_canceled_body,
                    FeedbackTone.Error,
                )
            order.isReserving ->
                Triple(
                    R.string.order_detail_reserving_title,
                    R.string.order_detail_reserving_body,
                    FeedbackTone.Info,
                )
            order.canPay ->
                Triple(
                    R.string.order_detail_ready_to_pay_title,
                    R.string.order_detail_ready_to_pay_body,
                    FeedbackTone.Success,
                )
            order.isConfirming ->
                Triple(
                    R.string.order_detail_confirming_title,
                    R.string.order_detail_confirming_body,
                    FeedbackTone.Info,
                )
            order.isCompensating ->
                Triple(
                    R.string.order_detail_compensating_title,
                    R.string.order_detail_compensating_body,
                    FeedbackTone.Info,
                )
            else -> null
        }

    content?.let { (titleRes, bodyRes, tone) ->
        val bg =
            when (tone) {
                FeedbackTone.Success -> JamColors.SuccessBackground
                FeedbackTone.Error -> JamColors.ErrorBackground
                FeedbackTone.Info -> MaterialTheme.colorScheme.primaryContainer
            }
        val fg =
            when (tone) {
                FeedbackTone.Success -> JamColors.Success
                FeedbackTone.Error -> JamColors.Error
                FeedbackTone.Info -> MaterialTheme.colorScheme.primary
            }
        Surface(
            color = bg,
            contentColor = fg,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        ) {
            Row(
                Modifier.fillMaxWidth().padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (order.isTransitional) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = fg,
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        stringResource(titleRes),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(stringResource(bodyRes), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }

    if (order.productionPending) {
        Text(
            stringResource(R.string.order_detail_production_pending),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun OrderProgressTimeline(order: OrderSnapshot) {
    if (order.status == OrderStatus.CANCELADO) return
    val isShipping = order.delivery.mode == DeliveryMode.ENVIO
    val steps = buildList {
        add(stringResource(R.string.order_status_pending_payment) to true)
        val confirmedReached =
            order.status in
                setOf(
                    OrderStatus.CONFIRMADO,
                    OrderStatus.PRODUCCION,
                    OrderStatus.LISTO,
                    OrderStatus.ENTREGADO,
                )
        add(stringResource(R.string.order_status_confirmed) to confirmedReached)
        val productionReached =
            order.status in setOf(OrderStatus.PRODUCCION, OrderStatus.LISTO, OrderStatus.ENTREGADO)
        add(stringResource(R.string.order_status_production) to productionReached)
        val readyReached = order.status in setOf(OrderStatus.LISTO, OrderStatus.ENTREGADO)
        add(
            stringResource(
                if (isShipping) R.string.order_status_ready_shipping
                else R.string.order_status_ready_pickup,
            ) to readyReached,
        )
        if (isShipping) {
            val dispatched =
                order.shipment?.state in setOf(ShipmentState.ENVIADO, ShipmentState.ENTREGADO) ||
                    order.status == OrderStatus.ENTREGADO
            add(stringResource(R.string.order_shipment_dispatched) to dispatched)
        }
        add(
            stringResource(R.string.order_status_delivered) to
                (order.status == OrderStatus.ENTREGADO),
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            stringResource(R.string.order_detail_progress_section),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )
        JamPanel {
            Column(
                Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                steps.forEachIndexed { index, (label, reached) ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Surface(
                            color = if (reached) JamColors.Success else JamColors.Highlight,
                            shape = CircleShape,
                        ) {
                            Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
                                if (reached) {
                                    Icon(
                                        painterResource(R.drawable.ic_payment_check),
                                        contentDescription = null,
                                        modifier = Modifier.size(12.dp),
                                        tint = Color.White,
                                    )
                                } else {
                                    Text(
                                        (index + 1).toString(),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = JamColors.Muted,
                                    )
                                }
                            }
                        }
                        Text(
                            label,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (reached) FontWeight.Medium else FontWeight.Normal,
                            color = if (reached) JamColors.Text else JamColors.Muted,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OrderLinesCard(
    lines: List<AcceptedOrderLine>,
    onOpenPreviews: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            stringResource(R.string.order_detail_lines_section),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )
        lines.forEach { line ->
            JamPanel {
                Column(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top,
                    ) {
                        Column(
                            Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(line.productName, style = MaterialTheme.typography.titleSmall)
                            Text(
                                stringResource(
                                    R.string.order_detail_line_meta,
                                    line.type,
                                    line.color,
                                    line.size,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                stringResource(R.string.order_detail_line_qty, line.quantity),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            MxnPriceFormatter.format(line.lineTotalCents),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            stringResource(
                                R.string.cart_item_base_price,
                                MxnPriceFormatter.format(line.baseUnitPriceCents),
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (line.customizationUnitPriceCents > 0L) {
                            Text(
                                stringResource(
                                    R.string.cart_item_custom_price,
                                    MxnPriceFormatter.format(line.customizationUnitPriceCents),
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = { onOpenPreviews(line.lineId) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                    ) {
                        Text(stringResource(R.string.order_detail_view_previews))
                    }
                }
            }
        }
    }
}

@Composable
private fun OrderDeliveryCard(order: OrderSnapshot) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            stringResource(R.string.order_detail_delivery_section),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )
        JamPanel {
            Column(
                Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        painterResource(
                            if (order.delivery.mode == DeliveryMode.ENVIO) R.drawable.ic_shipping
                            else R.drawable.ic_store,
                        ),
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        stringResource(
                            if (order.delivery.mode == DeliveryMode.ENVIO) {
                                R.string.cart_delivery_shipping
                            } else {
                                R.string.cart_delivery_pickup
                            },
                        ),
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
                order.delivery.address?.let { address ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        HistoricalAddressDetails(address)
                    }
                }
                order.shipment?.let { shipment ->
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Text(
                        stringResource(R.string.order_detail_shipment_section),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Text(
                        stringResource(shipmentStateLabel(shipment.state)),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    shipment.carrier?.let { carrier ->
                        Text(
                            stringResource(R.string.order_detail_carrier, carrier),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    shipment.trackingNumber?.let { tracking ->
                        Text(
                            stringResource(R.string.order_detail_tracking, tracking),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    shipment.dispatchedAtMillis?.let { at ->
                        Text(
                            formatOrderDate(at),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OrderContactAndSummaryCard(order: OrderSnapshot) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            stringResource(R.string.order_detail_summary_section),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )
        JamPanel {
            Column(
                Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SummaryAmountRow(
                    label = stringResource(R.string.cart_quote_merchandise),
                    value = MxnPriceFormatter.format(order.merchandiseCents),
                )
                SummaryAmountRow(
                    label = stringResource(R.string.cart_quote_shipping),
                    value =
                        if (order.delivery.shippingCents == 0L) {
                            stringResource(R.string.cart_quote_shipping_free)
                        } else {
                            MxnPriceFormatter.format(order.delivery.shippingCents)
                        },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.cart_quote_total),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        MxnPriceFormatter.format(order.totalCents),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text(
                    stringResource(R.string.order_detail_contact_section),
                    style = MaterialTheme.typography.labelLarge,
                )
                LabeledDetail(stringResource(R.string.profile_full_name), order.contact.name)
                LabeledDetail(stringResource(R.string.profile_contact_email), order.contact.email)
                order.contact.phone?.let {
                    LabeledDetail(stringResource(R.string.profile_phone), it)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OrderPreviewsDialog(
    lineId: String,
    loading: Boolean,
    previews: OrderLinePreviews?,
    error: OrdersFailureReason?,
    imageLoader: ImageLoader?,
    resolvePreviewDownload: suspend (String, String) -> Result<String>,
    onDismiss: () -> Unit,
) {
    var selectedFace by remember(lineId) { mutableStateOf(OrderPreviewFace.FRENTE) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        ProvideFeedbackHost {
            Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                Box(
                    Modifier.matchParentSize().pointerInput(onDismiss) {
                        detectTapGestures { onDismiss() }
                    },
                )
                Surface(
                    modifier =
                        Modifier.align(Alignment.Center)
                            .padding(horizontal = 24.dp)
                            .widthIn(max = 560.dp)
                            .fillMaxWidth()
                            .pointerInput(Unit) { detectTapGestures {} },
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = MaterialTheme.shapes.extraLarge,
                ) {
                    Column(Modifier.padding(24.dp)) {
                        Text(
                            stringResource(R.string.order_previews_title),
                            style = MaterialTheme.typography.headlineSmall,
                        )
                        Spacer(Modifier.height(16.dp))
                        Box(
                            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                when {
                                    loading -> {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            CircularProgressIndicator(
                                                Modifier.size(20.dp),
                                                strokeWidth = 2.dp,
                                            )
                                            Text(stringResource(R.string.order_previews_loading))
                                        }
                                    }
                                    error != null -> Unit
                                    previews == null || previews.previews.isEmpty() -> {
                                        Text(stringResource(R.string.order_previews_empty))
                                    }
                                    else -> {
                                        val availableFaces =
                                            previews.previews.map { it.face }.distinct()
                                        val effectiveFace =
                                            if (selectedFace in availableFaces) selectedFace
                                            else availableFaces.first()
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            availableFaces.forEach { face ->
                                                FilterChip(
                                                    selected = face == effectiveFace,
                                                    onClick = { selectedFace = face },
                                                    label = {
                                                        Text(
                                                            stringResource(
                                                                if (
                                                                    face == OrderPreviewFace.FRENTE
                                                                ) {
                                                                    R.string.order_previews_front
                                                                } else {
                                                                    R.string.order_previews_back
                                                                },
                                                            ),
                                                        )
                                                    },
                                                )
                                            }
                                        }
                                        val artifact =
                                            previews.previews.firstOrNull {
                                                it.face == effectiveFace
                                            }
                                        if (artifact != null) {
                                            SignedOrderImage(
                                                cacheKey =
                                                    "${previews.orderId}:$lineId:${artifact.artifactId}",
                                                contentDescription =
                                                    stringResource(R.string.order_previews_title),
                                                imageLoader = imageLoader,
                                                resolveUrl = {
                                                    resolvePreviewDownload(
                                                        lineId,
                                                        artifact.artifactId,
                                                    )
                                                },
                                                modifier = Modifier.fillMaxWidth().height(260.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) {
                            Text(stringResource(R.string.order_previews_close))
                        }
                    }
                }
                TransientFeedback(
                    error?.takeUnless { loading }?.let { stringResource(ordersErrorRes(it)) },
                    tone = FeedbackTone.Error,
                )
                BottomFeedbackHost(Modifier.align(Alignment.BottomCenter))
            }
        }
    }
}
