package com.clusterjam.mobile.features.orders.presentation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.clusterjam.mobile.R
import com.clusterjam.mobile.core.ui.components.FeedbackTone
import com.clusterjam.mobile.core.ui.components.JamPanel
import com.clusterjam.mobile.core.ui.components.PrimaryButton
import com.clusterjam.mobile.core.ui.components.ScreenHeading
import com.clusterjam.mobile.core.ui.components.StatusMessage
import com.clusterjam.mobile.core.ui.components.jamFieldColors
import com.clusterjam.mobile.core.ui.theme.JamColors
import com.clusterjam.mobile.core.ui.theme.JamSpacing
import com.clusterjam.mobile.features.catalog.domain.formatting.MxnPriceFormatter
import com.clusterjam.mobile.features.orders.domain.DeliveryMode
import com.clusterjam.mobile.features.orders.domain.OrderStatus
import com.clusterjam.mobile.features.orders.domain.OrdersFailureReason
import java.util.Locale

@Composable
fun OrdersListScreen(
    state: OrdersListUiState,
    onRefresh: () -> Unit = {},
    onOpenOrder: (String) -> Unit = {},
    onLookupInputChange: (String) -> Unit = {},
    onLookupSubmit: () -> Unit = {},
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

            if (state.loading || state.refreshing) {
                item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            }

            if (state.items.isEmpty() && !state.loading) {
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
                                stringResource(R.string.orders_empty_title),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                stringResource(R.string.orders_empty_body),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            PrimaryButton(
                                text = stringResource(R.string.cart_explore_catalog),
                                onClick = onExploreCatalog,
                                showArrow = true,
                            )
                        }
                    }
                }
            } else {
                items(state.items, key = { it.ref.orderId }) { item ->
                    OrderSummaryCard(
                        item = item,
                        onClick = { onOpenOrder(item.ref.orderId) },
                    )
                }
            }

            item {
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(R.string.orders_lookup_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { heading() },
                )
                Spacer(Modifier.height(8.dp))
                JamPanel {
                    Column(
                        Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        OutlinedTextField(
                            value = state.lookupInput,
                            onValueChange = onLookupInputChange,
                            label = { Text(stringResource(R.string.orders_lookup_label)) },
                            placeholder = {
                                Text(stringResource(R.string.orders_lookup_placeholder))
                            },
                            singleLine = true,
                            enabled = !state.lookupBusy,
                            colors = jamFieldColors(),
                            modifier = Modifier.fillMaxWidth().testTag("orderLookupInput"),
                        )
                        state.lookupError?.let { reason ->
                            val msgRes =
                                when (reason) {
                                    OrdersFailureReason.VALIDATION -> R.string.orders_lookup_invalid
                                    OrdersFailureReason.NOT_FOUND ->
                                        R.string.orders_lookup_not_found
                                    else -> ordersErrorRes(reason)
                                }
                            StatusMessage(
                                message = stringResource(msgRes),
                                tone = FeedbackTone.Error,
                            )
                        }
                        OutlinedButton(
                            onClick = onLookupSubmit,
                            enabled = !state.lookupBusy && state.lookupInput.isNotBlank(),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            shape = MaterialTheme.shapes.medium,
                        ) {
                            if (state.lookupBusy) {
                                CircularProgressIndicator(
                                    Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(stringResource(R.string.orders_lookup_action))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OrderSummaryCard(item: OrdersListItem, onClick: () -> Unit) {
    val snapshot = item.snapshot
    val folioText =
        snapshot?.folio ?: item.ref.folio ?: item.ref.orderId.take(8).uppercase(Locale.ROOT)
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().testTag("orderCard_${item.ref.orderId}"),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Surface(
                color = JamColors.Highlight,
                shape = RoundedCornerShape(14.dp),
            ) {
                Icon(
                    painterResource(
                        if (snapshot?.delivery?.mode == DeliveryMode.ENVIO) R.drawable.ic_shipping
                        else R.drawable.ic_orders,
                    ),
                    contentDescription = null,
                    modifier = Modifier.padding(12.dp).size(24.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    stringResource(R.string.order_detail_folio, folioText),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                if (snapshot != null) {
                    val statusColor =
                        when (snapshot.status) {
                            OrderStatus.CANCELADO -> JamColors.Error
                            OrderStatus.ENTREGADO,
                            OrderStatus.LISTO,
                            OrderStatus.CONFIRMADO -> JamColors.Success
                            else -> JamColors.Text
                        }
                    val statusBg =
                        when (snapshot.status) {
                            OrderStatus.CANCELADO -> JamColors.ErrorBackground
                            OrderStatus.ENTREGADO,
                            OrderStatus.LISTO,
                            OrderStatus.CONFIRMADO -> JamColors.SuccessBackground
                            else -> JamColors.Highlight
                        }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(color = statusBg, shape = RoundedCornerShape(50)) {
                            Text(
                                stringResource(
                                    orderStatusLabel(snapshot.status, snapshot.delivery.mode),
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = statusColor,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                        if (snapshot.canPay) {
                            Surface(color = JamColors.Text, shape = RoundedCornerShape(50)) {
                                Text(
                                    stringResource(R.string.orders_card_pay_ready),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = JamColors.Surface,
                                    modifier =
                                        Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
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
                            formatOrderDate(snapshot.createdAtMillis),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            MxnPriceFormatter.format(snapshot.totalCents),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                } else {
                    Text(
                        stringResource(
                            if (item.loadFailed) R.string.orders_card_unavailable
                            else R.string.orders_loading,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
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
