package com.clusterjam.mobile.features.orders.presentation

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.clusterjam.mobile.R
import com.clusterjam.mobile.core.ui.components.FeedbackTone
import com.clusterjam.mobile.core.ui.components.PrimaryButton
import com.clusterjam.mobile.core.ui.components.ScreenHeading
import com.clusterjam.mobile.core.ui.components.StatusMessage
import com.clusterjam.mobile.core.ui.theme.JamColors
import com.clusterjam.mobile.core.ui.theme.JamSpacing
import com.clusterjam.mobile.features.catalog.domain.formatting.MxnPriceFormatter
import com.clusterjam.mobile.features.orders.domain.OrderStatus
import com.clusterjam.mobile.features.orders.domain.OrderSummary

@Composable
fun OrdersListScreen(
    state: OrdersListUiState,
    onRefresh: () -> Unit = {},
    onSelectStatus: (OrderStatus?) -> Unit = {},
    onLoadMore: () -> Unit = {},
    onOpenOrder: (String) -> Unit = {},
    onExploreCatalog: () -> Unit = {},
) {
    Box(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier.widthIn(max = 700.dp).fillMaxSize().testTag("ordersList"),
            contentPadding = PaddingValues(JamSpacing.Page),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            item {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Box(Modifier.weight(1f)) {
                        ScreenHeading(
                            title = stringResource(R.string.orders_title),
                            subtitle = stringResource(R.string.orders_subtitle),
                        )
                    }
                    TextButton(
                        onClick = onRefresh,
                        enabled = !state.loading && !state.refreshing,
                    ) {
                        Text(stringResource(R.string.orders_refresh))
                    }
                }
            }

            item {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().testTag("ordersStatusFilters"),
                ) {
                    item {
                        FilterChip(
                            selected = state.selectedStatus == null,
                            onClick = { onSelectStatus(null) },
                            enabled = !state.loading,
                            label = { Text(stringResource(R.string.orders_filter_all)) },
                        )
                    }
                    items(OrderStatus.entries) { status ->
                        FilterChip(
                            selected = state.selectedStatus == status,
                            onClick = { onSelectStatus(status) },
                            enabled = !state.loading,
                            label = { Text(stringResource(statusFilterLabel(status))) },
                        )
                    }
                }
            }

            if (state.loading || state.refreshing) {
                item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            }

            state.error?.let { reason ->
                item {
                    StatusMessage(
                        message = stringResource(ordersErrorRes(reason)),
                        tone = FeedbackTone.Error,
                        action = {
                            TextButton(onClick = onRefresh) {
                                Text(stringResource(R.string.orders_refresh))
                            }
                        },
                    )
                }
            }

            if (state.orders.isEmpty() && !state.loading && state.error == null) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Icon(
                                painterResource(R.drawable.ic_orders),
                                contentDescription = null,
                                modifier = Modifier.size(56.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                stringResource(
                                    if (state.selectedStatus == null) R.string.orders_empty_title
                                    else R.string.orders_empty_filtered_title,
                                ),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                stringResource(
                                    if (state.selectedStatus == null) R.string.orders_empty_body
                                    else R.string.orders_empty_filtered_body,
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (state.selectedStatus != null) {
                                OutlinedButton(
                                    onClick = { onSelectStatus(null) },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = MaterialTheme.shapes.medium,
                                ) {
                                    Text(stringResource(R.string.orders_filter_clear))
                                }
                            } else {
                                PrimaryButton(
                                    text = stringResource(R.string.cart_explore_catalog),
                                    onClick = onExploreCatalog,
                                    showArrow = true,
                                )
                            }
                        }
                    }
                }
            } else {
                items(state.orders, key = { it.orderId }) { summary ->
                    OrderSummaryCard(
                        summary = summary,
                        onClick = { onOpenOrder(summary.orderId) },
                    )
                }
                if (state.hasMore) {
                    item {
                        OutlinedButton(
                            onClick = onLoadMore,
                            enabled = !state.loadingMore && !state.refreshing,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            shape = MaterialTheme.shapes.medium,
                        ) {
                            if (state.loadingMore) {
                                CircularProgressIndicator(
                                    Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(stringResource(R.string.orders_load_more))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OrderSummaryCard(summary: OrderSummary, onClick: () -> Unit) {
    val statusColor =
        when (summary.status) {
            OrderStatus.CANCELADO -> JamColors.Error
            OrderStatus.ENTREGADO,
            OrderStatus.LISTO,
            OrderStatus.CONFIRMADO -> JamColors.Success
            else -> JamColors.Text
        }
    val statusBg =
        when (summary.status) {
            OrderStatus.CANCELADO -> JamColors.ErrorBackground
            OrderStatus.ENTREGADO,
            OrderStatus.LISTO,
            OrderStatus.CONFIRMADO -> JamColors.SuccessBackground
            else -> JamColors.Highlight
        }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().testTag("orderCard_${summary.orderId}"),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Surface(color = JamColors.Highlight, shape = RoundedCornerShape(14.dp)) {
                Icon(
                    painterResource(R.drawable.ic_orders),
                    contentDescription = null,
                    modifier = Modifier.padding(12.dp).size(24.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    stringResource(R.string.order_detail_folio, summary.folio),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(color = statusBg, shape = RoundedCornerShape(50)) {
                        Text(
                            stringResource(statusFilterLabel(summary.status)),
                            style = MaterialTheme.typography.labelSmall,
                            color = statusColor,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                    if (summary.productionPending) {
                        Surface(color = JamColors.Highlight, shape = RoundedCornerShape(50)) {
                            Text(
                                stringResource(R.string.orders_card_production_pending),
                                style = MaterialTheme.typography.labelSmall,
                                color = JamColors.Muted,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        formatOrderDate(summary.createdAtMillis),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        MxnPriceFormatter.format(summary.totalCents, summary.currency),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            Icon(
                painterResource(R.drawable.ic_chevron),
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@StringRes
private fun statusFilterLabel(status: OrderStatus): Int =
    when (status) {
        OrderStatus.PENDIENTE_PAGO -> R.string.order_status_pending_payment
        OrderStatus.CONFIRMADO -> R.string.order_status_confirmed
        OrderStatus.PRODUCCION -> R.string.order_status_production
        OrderStatus.LISTO -> R.string.order_status_ready
        OrderStatus.ENTREGADO -> R.string.order_status_delivered
        OrderStatus.CANCELADO -> R.string.order_status_canceled
    }
