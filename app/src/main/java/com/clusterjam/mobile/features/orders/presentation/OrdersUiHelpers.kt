package com.clusterjam.mobile.features.orders.presentation

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.clusterjam.mobile.R
import com.clusterjam.mobile.core.ui.components.AddressDetails
import com.clusterjam.mobile.features.orders.domain.*
import com.clusterjam.mobile.features.profile.domain.model.AddressFields
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@StringRes
internal fun ordersErrorRes(reason: OrdersFailureReason): Int =
    when (reason) {
        OrdersFailureReason.NETWORK -> R.string.orders_error_network
        OrdersFailureReason.SESSION -> R.string.orders_error_session
        OrdersFailureReason.NOT_FOUND -> R.string.orders_error_not_found
        OrdersFailureReason.STALE_VERSION -> R.string.orders_error_stale
        OrdersFailureReason.CONFLICT -> R.string.orders_error_conflict
        OrdersFailureReason.OUT_OF_STOCK -> R.string.order_stock_unavailable_body
        OrdersFailureReason.PROFILE_INCOMPLETE -> R.string.orders_error_profile_incomplete
        OrdersFailureReason.QUOTE_UNAVAILABLE -> R.string.orders_error_quote_unavailable
        OrdersFailureReason.QUOTE_CHANGED -> R.string.orders_error_quote_changed
        OrdersFailureReason.DESIGN_NOT_READY -> R.string.orders_error_design_not_ready
        OrdersFailureReason.SHIPPING_UNAVAILABLE -> R.string.orders_error_shipping_unavailable
        OrdersFailureReason.SHIPPING_UNSUPPORTED_ADDRESS ->
            R.string.orders_error_shipping_unsupported
        OrdersFailureReason.SHIPPING_ADDRESS_CHANGED -> R.string.orders_error_shipping_changed
        OrdersFailureReason.SHIPPING_INVALID_SELECTION -> R.string.orders_error_shipping_invalid
        OrdersFailureReason.VALIDATION -> R.string.orders_error_validation
        OrdersFailureReason.UNAVAILABLE,
        OrdersFailureReason.INVALID_RESPONSE -> R.string.orders_error_unavailable
    }

@StringRes
internal fun orderStatusLabel(status: OrderStatus, deliveryMode: DeliveryMode): Int =
    when (status) {
        OrderStatus.PENDIENTE_PAGO -> R.string.order_status_pending_payment
        OrderStatus.CONFIRMADO -> R.string.order_status_confirmed
        OrderStatus.PRODUCCION -> R.string.order_status_production
        OrderStatus.LISTO ->
            if (deliveryMode == DeliveryMode.ENVIO) R.string.order_status_ready_shipping
            else R.string.order_status_ready_pickup
        OrderStatus.ENTREGADO -> R.string.order_status_delivered
        OrderStatus.CANCELADO -> R.string.order_status_canceled
    }

@StringRes
internal fun orderPaymentStatusLabel(status: OrderPaymentStatus): Int =
    when (status) {
        OrderPaymentStatus.PENDING -> R.string.order_payment_pending
        OrderPaymentStatus.PAID -> R.string.order_payment_paid
        OrderPaymentStatus.REFUNDED -> R.string.order_payment_refunded
        OrderPaymentStatus.CANCELED -> R.string.order_payment_canceled
        OrderPaymentStatus.FAILED -> R.string.order_payment_failed
    }

@StringRes
internal fun shipmentStateLabel(state: ShipmentState): Int =
    when (state) {
        ShipmentState.PENDIENTE -> R.string.order_shipment_pending
        ShipmentState.ENVIADO -> R.string.order_shipment_dispatched
        ShipmentState.ENTREGADO -> R.string.order_shipment_delivered
    }

internal fun formatOrderDate(epochMillis: Long): String {
    if (epochMillis <= 0L) return ""
    val formatter = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.forLanguageTag("es-MX"))
    return formatter.format(Date(epochMillis))
}

internal fun formatCountdown(remainingMillis: Long): String {
    val totalSeconds = (remainingMillis / 1000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return String.format(Locale.US, "%02d:%02d", minutes, seconds)
}

@Composable
internal fun HistoricalAddressDetails(address: HistoricalShippingAddress) {
    AddressDetails(
        recipient = address.recipient,
        street = address.street,
        exteriorNumber = address.exteriorNumber,
        interiorNumber = address.interiorNumber,
        neighborhood = address.neighborhood,
        municipality = address.municipality,
        state = address.state,
        postalCode = address.postalCode,
    )
}

@Composable
internal fun ProfileAddressDetails(fields: AddressFields) {
    AddressDetails(
        recipient = fields.recipient,
        street = fields.street,
        exteriorNumber = fields.exteriorNumber,
        interiorNumber = fields.interiorNumber,
        neighborhood = fields.neighborhood,
        municipality = fields.municipality,
        state = fields.state,
        postalCode = fields.postalCode,
    )
}

@Composable
internal fun SignedOrderImage(
    cacheKey: String,
    contentDescription: String,
    imageLoader: ImageLoader?,
    resolveUrl: suspend () -> Result<String>,
    modifier: Modifier = Modifier,
) {
    var url by remember(cacheKey) { mutableStateOf<String?>(null) }
    var loading by remember(cacheKey) { mutableStateOf(true) }
    var failed by remember(cacheKey) { mutableStateOf(false) }

    LaunchedEffect(cacheKey, imageLoader) {
        if (imageLoader == null) {
            loading = false
            failed = true
            return@LaunchedEffect
        }
        loading = true
        failed = false
        resolveUrl()
            .fold(
                onSuccess = {
                    url = it
                    loading = false
                },
                onFailure = {
                    failed = true
                    loading = false
                },
            )
    }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        when {
            loading -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            failed || url == null || imageLoader == null ->
                Icon(
                    painterResource(R.drawable.ic_tshirt),
                    contentDescription = null,
                    modifier = Modifier.size(36.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            else -> {
                val context = LocalContext.current
                val request =
                    remember(url, cacheKey) {
                        ImageRequest.Builder(context)
                            .data(url)
                            .memoryCacheKey("order_img_$cacheKey")
                            .diskCachePolicy(CachePolicy.DISABLED)
                            .crossfade(true)
                            .build()
                    }
                AsyncImage(
                    model = request,
                    imageLoader = imageLoader,
                    contentDescription = contentDescription,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.matchParentSize(),
                )
            }
        }
    }
}
