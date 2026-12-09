package com.clusterjam.mobile.features.orders.presentation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import com.clusterjam.mobile.R
import com.clusterjam.mobile.core.ui.components.FeedbackTone
import com.clusterjam.mobile.core.ui.components.JamPanel
import com.clusterjam.mobile.core.ui.components.PrimaryButton
import com.clusterjam.mobile.core.ui.components.ScreenHeading
import com.clusterjam.mobile.core.ui.components.StatusMessage
import com.clusterjam.mobile.core.ui.theme.JamColors
import com.clusterjam.mobile.core.ui.theme.JamSpacing
import com.clusterjam.mobile.features.catalog.domain.formatting.MxnPriceFormatter
import com.clusterjam.mobile.features.orders.domain.*
import com.clusterjam.mobile.features.profile.domain.model.CustomerAddress
import java.util.Locale
import kotlinx.coroutines.delay

class CartActions(
    val refresh: () -> Unit = {},
    val exploreCatalog: () -> Unit = {},
    val updateQuantity: (String, Int) -> Unit = { _, _ -> },
    val removeItem: (String) -> Unit = {},
    val selectDeliveryMode: (DeliveryMode) -> Unit = {},
    val selectAddress: (String) -> Unit = {},
    val manageAddresses: () -> Unit = {},
    val retryAddresses: () -> Unit = {},
    val requestQuote: () -> Unit = {},
    val confirmCheckout: () -> Unit = {},
    val completeProfile: () -> Unit = {},
)

@Composable
fun CartScreen(
    state: CartUiState,
    actions: CartActions = CartActions(),
    imageLoader: ImageLoader? = null,
    resolvePreviewUrl: suspend (designId: String, previewId: String) -> Result<String> = { _, _ ->
        Result.failure(IllegalStateException())
    },
    nowMillisProvider: () -> Long = { System.currentTimeMillis() },
) {
    var currentNow by remember(state.quote?.quoteId) { mutableLongStateOf(nowMillisProvider()) }
    LaunchedEffect(state.quote?.quoteId, state.quote?.expiresAtMillis) {
        val quote = state.quote ?: return@LaunchedEffect
        while (currentNow < quote.expiresAtMillis) {
            delay(1_000L)
            currentNow = nowMillisProvider()
        }
    }

    val quoteValid = state.quoteMatchesSelection(currentNow)
    val quoteRemaining =
        state.quote?.let { (it.expiresAtMillis - currentNow).coerceAtLeast(0L) } ?: 0L

    Box(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(Modifier.widthIn(max = 700.dp).fillMaxSize()) {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth().testTag("cartList"),
                contentPadding = PaddingValues(JamSpacing.Page),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                item {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Box(Modifier.weight(1f)) {
                            ScreenHeading(
                                title = stringResource(R.string.cart_title),
                                subtitle = stringResource(R.string.cart_subtitle),
                            )
                        }
                        TextButton(
                            onClick = actions.refresh,
                            enabled = !state.loading && !state.busy && !state.checkingOut,
                        ) {
                            Text(stringResource(R.string.orders_refresh))
                        }
                    }
                }

                if (state.error != null) {
                    item {
                        StatusMessage(
                            message = stringResource(ordersErrorRes(state.error)),
                            tone = FeedbackTone.Error,
                            action =
                                when (state.error) {
                                    OrdersFailureReason.PROFILE_INCOMPLETE -> {
                                        {
                                            TextButton(onClick = actions.completeProfile) {
                                                Text(
                                                    stringResource(
                                                        R.string.cart_checkout_complete_profile,
                                                    ),
                                                )
                                            }
                                        }
                                    }
                                    OrdersFailureReason.SHIPPING_UNSUPPORTED_ADDRESS,
                                    OrdersFailureReason.SHIPPING_ADDRESS_CHANGED -> {
                                        {
                                            TextButton(onClick = actions.manageAddresses) {
                                                Text(stringResource(R.string.cart_addresses_manage))
                                            }
                                        }
                                    }
                                    else -> null
                                },
                        )
                    }
                } else if (state.notice != null) {
                    item {
                        val noticeRes =
                            when (state.notice) {
                                CartNotice.ITEM_ADDED -> R.string.cart_notice_added
                                CartNotice.ITEM_UPDATED -> R.string.cart_notice_updated
                                CartNotice.ITEM_REMOVED -> R.string.cart_notice_removed
                                CartNotice.QUOTE_READY -> R.string.cart_notice_quote_ready
                                CartNotice.QUOTE_EXPIRED -> R.string.cart_notice_quote_expired
                                CartNotice.CART_REFRESHED -> R.string.cart_notice_refreshed
                            }
                        val tone =
                            if (
                                state.notice in setOf(CartNotice.ITEM_ADDED, CartNotice.QUOTE_READY)
                            ) {
                                FeedbackTone.Success
                            } else {
                                FeedbackTone.Info
                            }
                        StatusMessage(message = stringResource(noticeRes), tone = tone)
                    }
                }

                if (state.loading) {
                    item {
                        Column(
                            Modifier.fillMaxWidth().padding(vertical = 40.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.dp)
                            Text(
                                stringResource(R.string.cart_loading),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                } else if (!state.hasItems) {
                    item {
                        EmptyCartCard(onExplore = actions.exploreCatalog)
                    }
                } else {
                    item {
                        Text(
                            stringResource(R.string.cart_items_section),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.semantics { heading() },
                        )
                    }

                    val quoteLinesByItem =
                        state.quote?.lines?.associateBy { it.cartItemId }.orEmpty()
                    items(state.cart!!.items, key = { it.itemId }) { item ->
                        CartItemCard(
                            item = item,
                            visual = state.itemVisuals[item.designId],
                            quoteLine = quoteLinesByItem[item.itemId],
                            enabled = !state.busy && !state.quoting && !state.checkingOut,
                            imageLoader = imageLoader,
                            resolvePreviewUrl = resolvePreviewUrl,
                            onDecrease = { actions.updateQuantity(item.itemId, item.quantity - 1) },
                            onIncrease = { actions.updateQuantity(item.itemId, item.quantity + 1) },
                            onRemove = { actions.removeItem(item.itemId) },
                        )
                    }

                    item {
                        DeliverySection(
                            state = state,
                            actions = actions,
                        )
                    }

                    item {
                        QuoteSection(
                            state = state,
                            quoteValid = quoteValid,
                            quoteRemainingMillis = quoteRemaining,
                            onRequestQuote = actions.requestQuote,
                        )
                    }
                }
            }

            if (state.hasItems && !state.loading) {
                Surface(shadowElevation = 8.dp, color = MaterialTheme.colorScheme.surface) {
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (state.busy || state.quoting || state.checkingOut) {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                        val activeQuote = state.quote
                        if (activeQuote != null && quoteValid) {
                            PrimaryButton(
                                text =
                                    if (state.checkingOut) {
                                        stringResource(R.string.cart_checkout_loading)
                                    } else {
                                        stringResource(
                                            R.string.cart_checkout_action,
                                            MxnPriceFormatter.format(activeQuote.totalCents),
                                        )
                                    },
                                onClick = actions.confirmCheckout,
                                enabled = state.canConfirmCheckout(currentNow),
                                loading = state.checkingOut,
                                showArrow = true,
                            )
                        } else {
                            PrimaryButton(
                                text =
                                    if (state.quoting) {
                                        stringResource(R.string.cart_quote_loading)
                                    } else {
                                        stringResource(R.string.cart_quote_action)
                                    },
                                onClick = actions.requestQuote,
                                enabled = state.canRequestQuote,
                                loading = state.quoting,
                                showArrow = false,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyCartCard(onExplore: () -> Unit) {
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
                painterResource(R.drawable.ic_cart),
                contentDescription = null,
                modifier = Modifier.size(56.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                stringResource(R.string.cart_empty_title),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                stringResource(R.string.cart_empty_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            PrimaryButton(
                text = stringResource(R.string.cart_explore_catalog),
                onClick = onExplore,
                showArrow = true,
            )
        }
    }
}

@Composable
private fun CartItemCard(
    item: CartItem,
    visual: CartItemVisual?,
    quoteLine: QuoteLine?,
    enabled: Boolean,
    imageLoader: ImageLoader?,
    resolvePreviewUrl: suspend (String, String) -> Result<String>,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit,
    onRemove: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().testTag("cartItem_${item.itemId}"),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(
                    Modifier.size(80.dp)
                        .background(
                            MaterialTheme.colorScheme.background,
                            RoundedCornerShape(14.dp),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    val previewId = visual?.frontPreviewId
                    if (previewId != null) {
                        SignedOrderImage(
                            cacheKey = "${item.designId}:$previewId",
                            contentDescription =
                                stringResource(
                                    R.string.cart_item_title,
                                    item.designId.take(8).uppercase(Locale.ROOT),
                                ),
                            imageLoader = imageLoader,
                            resolveUrl = { resolvePreviewUrl(item.designId, previewId) },
                            modifier = Modifier.fillMaxSize().padding(6.dp),
                        )
                    } else {
                        Icon(
                            painterResource(R.drawable.ic_tshirt),
                            contentDescription = null,
                            modifier = Modifier.size(38.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        stringResource(
                            R.string.cart_item_title,
                            item.designId.take(8).uppercase(Locale.ROOT),
                        ),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    visual?.designVersion?.let { version ->
                        Text(
                            stringResource(R.string.cart_item_version, version),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (quoteLine != null) {
                        Text(
                            stringResource(
                                R.string.cart_item_base_price,
                                MxnPriceFormatter.format(quoteLine.baseUnitPriceCents),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (quoteLine.customizationUnitPriceCents > 0L) {
                            Text(
                                stringResource(
                                    R.string.cart_item_custom_price,
                                    MxnPriceFormatter.format(quoteLine.customizationUnitPriceCents),
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            MxnPriceFormatter.format(quoteLine.lineTotalCents),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                IconButton(onClick = onRemove, enabled = enabled) {
                    Icon(
                        painterResource(R.drawable.ic_delete),
                        contentDescription = stringResource(R.string.cart_item_remove),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    stringResource(R.string.design_quantity_label),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = onDecrease,
                        enabled = enabled,
                        contentPadding = PaddingValues(0.dp),
                        modifier = Modifier.size(40.dp),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text("-", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        item.quantity.toString(),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(horizontal = 8.dp),
                    )
                    OutlinedButton(
                        onClick = onIncrease,
                        enabled = enabled && item.quantity < 99,
                        contentPadding = PaddingValues(0.dp),
                        modifier = Modifier.size(40.dp),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text("+", style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun DeliverySection(state: CartUiState, actions: CartActions) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            stringResource(R.string.cart_delivery_section),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )
        DeliveryOptionCard(
            title = stringResource(R.string.cart_delivery_pickup),
            subtitle = stringResource(R.string.cart_delivery_pickup_desc),
            iconRes = R.drawable.ic_store,
            selected = state.deliveryMode == DeliveryMode.RECOLECCION,
            enabled = !state.checkingOut && !state.quoting,
            onClick = { actions.selectDeliveryMode(DeliveryMode.RECOLECCION) },
            testTag = "deliveryPickup",
        )
        DeliveryOptionCard(
            title = stringResource(R.string.cart_delivery_shipping),
            subtitle = stringResource(R.string.cart_delivery_shipping_desc),
            iconRes = R.drawable.ic_shipping,
            selected = state.deliveryMode == DeliveryMode.ENVIO,
            enabled = !state.checkingOut && !state.quoting,
            onClick = { actions.selectDeliveryMode(DeliveryMode.ENVIO) },
            testTag = "deliveryShipping",
        )

        if (state.deliveryMode == DeliveryMode.ENVIO) {
            JamPanel {
                Column(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    when {
                        state.loadingAddresses -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                Text(
                                    stringResource(R.string.cart_addresses_loading),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                        state.addressesError -> {
                            Text(
                                stringResource(R.string.orders_error_unavailable),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error,
                            )
                            TextButton(onClick = actions.retryAddresses) {
                                Text(stringResource(R.string.cart_addresses_retry))
                            }
                        }
                        state.addresses.isEmpty() -> {
                            Text(
                                stringResource(R.string.cart_addresses_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        else -> {
                            state.addresses.forEach { address ->
                                AddressChoiceRow(
                                    address = address,
                                    selected = address.id == state.selectedAddressId,
                                    enabled = !state.checkingOut && !state.quoting,
                                    onClick = { actions.selectAddress(address.id) },
                                )
                            }
                            if (state.selectedAddress != null && !state.selectedAddressSupported) {
                                Text(
                                    stringResource(R.string.cart_address_unsupported),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                    OutlinedButton(
                        onClick = actions.manageAddresses,
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                    ) {
                        Text(stringResource(R.string.cart_addresses_manage))
                    }
                }
            }
        }
    }
}

@Composable
private fun DeliveryOptionCard(
    title: String,
    subtitle: String,
    iconRes: Int,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    testTag: String,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(16.dp),
        color = if (selected) JamColors.Highlight else MaterialTheme.colorScheme.surface,
        border =
            BorderStroke(
                if (selected) 2.dp else 1.dp,
                if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.outlineVariant,
            ),
        modifier = Modifier.fillMaxWidth().testTag(testTag),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(
                painterResource(iconRes),
                contentDescription = null,
                modifier = Modifier.size(24.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            RadioButton(selected = selected, onClick = null, enabled = enabled)
        }
    }
}

@Composable
private fun AddressChoiceRow(
    address: CustomerAddress,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) JamColors.Highlight else MaterialTheme.colorScheme.surface,
        border =
            BorderStroke(
                1.dp,
                if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.outlineVariant,
            ),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            RadioButton(selected = selected, onClick = null, enabled = enabled)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(address.fields.label, style = MaterialTheme.typography.titleSmall)
                    if (address.fields.isDefault) {
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Text(
                                stringResource(R.string.cart_address_default),
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                Text(
                    address.fields.recipient,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    formatProfileAddress(address.fields),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun QuoteSection(
    state: CartUiState,
    quoteValid: Boolean,
    quoteRemainingMillis: Long,
    onRequestQuote: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            stringResource(R.string.cart_quote_section),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )
        val quote = state.quote
        if (quote == null) {
            JamPanel {
                Column(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        stringResource(R.string.cart_quote_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            JamPanel {
                Column(
                    Modifier.fillMaxWidth().padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Surface(
                        color =
                            if (quoteValid) JamColors.SuccessBackground
                            else JamColors.ErrorBackground,
                        shape = RoundedCornerShape(50),
                    ) {
                        Text(
                            text =
                                if (quoteValid) {
                                    stringResource(
                                        R.string.cart_quote_valid,
                                        formatCountdown(quoteRemainingMillis),
                                    )
                                } else {
                                    stringResource(R.string.cart_quote_expired)
                                },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (quoteValid) JamColors.Success else JamColors.Error,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                    SummaryAmountRow(
                        label = stringResource(R.string.cart_quote_merchandise),
                        value = MxnPriceFormatter.format(quote.merchandiseCents),
                    )
                    SummaryAmountRow(
                        label = stringResource(R.string.cart_quote_shipping),
                        value =
                            if (quote.delivery.shippingCents == 0L) {
                                stringResource(R.string.cart_quote_shipping_free)
                            } else {
                                MxnPriceFormatter.format(quote.delivery.shippingCents)
                            },
                    )
                    quote.delivery.address?.let { address ->
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                address.recipient,
                                style = MaterialTheme.typography.labelLarge,
                            )
                            Text(
                                formatHistoricalAddress(address),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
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
                            MxnPriceFormatter.format(quote.totalCents),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    if (!quoteValid) {
                        OutlinedButton(
                            onClick = onRequestQuote,
                            enabled = state.canRequestQuote,
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.medium,
                        ) {
                            Text(stringResource(R.string.cart_quote_requote))
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun SummaryAmountRow(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}
