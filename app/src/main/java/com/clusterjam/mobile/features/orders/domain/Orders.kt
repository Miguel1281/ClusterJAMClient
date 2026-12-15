package com.clusterjam.mobile.features.orders.domain

import java.util.UUID
import kotlinx.coroutines.flow.Flow

enum class CartState {
    ACTIVE,
    CLOSED,
}

data class CartItem(
    val itemId: String,
    val variantId: String,
    val designId: String,
    val quantity: Int,
)

data class CartSnapshot(
    val cartId: String,
    val state: CartState,
    val version: Int,
    val items: List<CartItem>,
    val etag: String,
) {
    val totalUnits: Int
        get() = items.sumOf { it.quantity }
}

enum class DeliveryMode {
    RECOLECCION,
    ENVIO,
}

data class HistoricalShippingAddress(
    val addressId: String,
    val recipient: String,
    val street: String,
    val exteriorNumber: String,
    val interiorNumber: String?,
    val neighborhood: String,
    val municipality: String,
    val state: String,
    val postalCode: String,
    val country: String,
    val revision: String,
)

data class DeliveryTerms(
    val mode: DeliveryMode,
    val shippingCents: Long,
    val address: HistoricalShippingAddress? = null,
)

enum class QuoteState {
    VIGENTE,
    USADA,
    EXPIRADA,
}

data class QuoteLine(
    val cartItemId: String,
    val productId: String,
    val variantId: String,
    val sizeId: Int,
    val colorId: Int,
    val designId: String,
    val designVersion: Int,
    val designRevision: String?,
    val quantity: Int,
    val baseUnitPriceCents: Long,
    val customizationUnitPriceCents: Long,
    val lineTotalCents: Long,
)

data class QuoteSnapshot(
    val quoteId: String,
    val cartId: String,
    val cartVersion: Int,
    val state: QuoteState,
    val createdAtMillis: Long,
    val expiresAtMillis: Long,
    val merchandiseCents: Long,
    val totalCents: Long,
    val currency: String,
    val lines: List<QuoteLine>,
    val delivery: DeliveryTerms,
)

data class CheckoutReceipt(
    val orderId: String,
    val folio: String,
    val orderUrl: String,
)

enum class OrderStatus {
    PENDIENTE_PAGO,
    CONFIRMADO,
    PRODUCCION,
    LISTO,
    ENTREGADO,
    CANCELADO,
}

enum class OrderPaymentStatus {
    PENDING,
    PAID,
    CANCELED,
    REFUNDED,
    FAILED,
}

enum class OrderSagaStep {
    RESERVANDO,
    ESPERANDO_PAGO,
    CONFIRMANDO,
    COMPLETADA,
    COMPENSANDO,
    COMPENSADA,
}

data class OrderContact(
    val name: String,
    val email: String,
    val phone: String,
)

data class AcceptedOrderLine(
    val lineId: String,
    val productId: String,
    val variantId: String,
    val sourceDesignId: String,
    val frozenDesignId: String?,
    val designVersion: Int?,
    val productName: String,
    val type: String,
    val size: String,
    val color: String,
    val quantity: Int,
    val baseUnitPriceCents: Long,
    val customizationUnitPriceCents: Long,
    val lineTotalCents: Long,
)

data class ProductionProgress(
    val requestedAtMillis: Long? = null,
    val startedAtMillis: Long? = null,
    val readyAtMillis: Long? = null,
    val deliveredAtMillis: Long? = null,
)

enum class ShipmentState {
    PENDIENTE,
    ENVIADO,
    ENTREGADO,
}

data class ShipmentProgress(
    val state: ShipmentState,
    val carrier: String? = null,
    val trackingNumber: String? = null,
    val dispatchedAtMillis: Long? = null,
    val deliveredAtMillis: Long? = null,
)

data class OrderSnapshot(
    val orderId: String,
    val folio: String,
    val status: OrderStatus,
    val paymentStatus: OrderPaymentStatus?,
    val sagaStep: OrderSagaStep,
    val cancellationPending: Boolean,
    val productionPending: Boolean,
    val version: Int,
    val merchandiseCents: Long,
    val totalCents: Long,
    val currency: String,
    val createdAtMillis: Long,
    val contact: OrderContact,
    val lines: List<AcceptedOrderLine>,
    val production: ProductionProgress,
    val delivery: DeliveryTerms,
    val shipment: ShipmentProgress?,
    val paymentId: String?,
    val etag: String,
    val cancellationReason: String? = null,
) {
    val stockUnavailable: Boolean
        get() =
            cancellationReason == "OUT_OF_STOCK" &&
                (status == OrderStatus.CANCELADO || isCompensating)

    val canPay: Boolean
        get() =
            status == OrderStatus.PENDIENTE_PAGO &&
                sagaStep == OrderSagaStep.ESPERANDO_PAGO &&
                !cancellationPending &&
                cancellationReason == null &&
                paymentId != null

    val isReserving: Boolean
        get() =
            status == OrderStatus.PENDIENTE_PAGO &&
                sagaStep == OrderSagaStep.RESERVANDO &&
                !cancellationPending

    val isConfirming: Boolean
        get() =
            sagaStep == OrderSagaStep.CONFIRMANDO ||
                (status == OrderStatus.PENDIENTE_PAGO && paymentStatus == OrderPaymentStatus.PAID)

    val isCompensating: Boolean
        get() =
            sagaStep == OrderSagaStep.COMPENSANDO ||
                (cancellationPending && status != OrderStatus.CANCELADO)

    val canCancel: Boolean
        get() =
            !cancellationPending &&
                !productionPending &&
                status in setOf(OrderStatus.PENDIENTE_PAGO, OrderStatus.CONFIRMADO) &&
                sagaStep != OrderSagaStep.COMPENSADA

    val isTransitional: Boolean
        get() =
            isReserving ||
                isConfirming ||
                isCompensating ||
                productionPending ||
                (status == OrderStatus.PENDIENTE_PAGO &&
                    sagaStep == OrderSagaStep.ESPERANDO_PAGO &&
                    paymentId == null &&
                    !cancellationPending)
}

enum class OrderPreviewFace {
    FRENTE,
    ESPALDA,
}

data class OrderPreviewArtifact(
    val artifactId: String,
    val face: OrderPreviewFace,
    val mimeType: String,
    val widthPx: Int,
    val heightPx: Int,
    val sizeBytes: Long,
)

data class OrderLinePreviews(
    val orderId: String,
    val lineId: String,
    val previews: List<OrderPreviewArtifact>,
)

class OrderArtifactDownload(
    val artifactId: String,
    val downloadUrl: String,
    val expiresAtMillis: Long,
) {
    override fun toString() = "OrderArtifactDownload(artifactId=$artifactId, url=[redacted])"
}

data class OrderUpdateNotice(
    val eventId: String,
    val orderId: String,
    val aggregateVersion: Int,
    val orderUrl: String,
)

data class OrderSummary(
    val orderId: String,
    val folio: String,
    val status: OrderStatus,
    val totalCents: Long,
    val currency: String,
    val createdAtMillis: Long,
    val version: Int,
    val productionPending: Boolean,
    val cancellationReason: String? = null,
) {
    val stockUnavailable: Boolean
        get() = status == OrderStatus.CANCELADO && cancellationReason == "OUT_OF_STOCK"
}

data class OrderHistoryPage(
    val orders: List<OrderSummary>,
    val page: Int,
    val size: Int,
    val total: Long,
) {
    val hasMore: Boolean
        get() = (page + 1L) * size < total
}

enum class OrdersFailureReason {
    NETWORK,
    SESSION,
    NOT_FOUND,
    STALE_VERSION,
    CONFLICT,
    OUT_OF_STOCK,
    PROFILE_INCOMPLETE,
    QUOTE_UNAVAILABLE,
    QUOTE_CHANGED,
    DESIGN_NOT_READY,
    SHIPPING_UNAVAILABLE,
    SHIPPING_UNSUPPORTED_ADDRESS,
    SHIPPING_ADDRESS_CHANGED,
    SHIPPING_INVALID_SELECTION,
    VALIDATION,
    UNAVAILABLE,
    INVALID_RESPONSE,
}

class OrdersFailure(
    val reason: OrdersFailureReason,
    val problemCode: String? = null,
) : Exception(problemCode ?: reason.name)

interface OrdersRepository {
    suspend fun openCart(): Result<CartSnapshot>

    suspend fun getCart(cartId: String): Result<CartSnapshot>

    suspend fun addCartItem(
        cartId: String,
        ifMatch: String,
        variantId: String,
        designId: String,
        quantity: Int,
        designRevision: String,
    ): Result<CartSnapshot>

    suspend fun updateCartItem(
        cartId: String,
        itemId: String,
        ifMatch: String,
        variantId: String,
        designId: String,
        quantity: Int,
        designRevision: String,
    ): Result<CartSnapshot>

    suspend fun removeCartItem(
        cartId: String,
        itemId: String,
        ifMatch: String,
    ): Result<CartSnapshot>

    suspend fun createQuote(
        cartId: String,
        ifMatch: String,
        deliveryMode: DeliveryMode = DeliveryMode.RECOLECCION,
        addressId: String? = null,
    ): Result<QuoteSnapshot>

    suspend fun getQuote(quoteId: String): Result<QuoteSnapshot>

    suspend fun checkout(
        quoteId: String,
        idempotencyKey: String,
    ): Result<CheckoutReceipt>

    suspend fun listOrders(
        status: OrderStatus? = null,
        page: Int = 0,
        size: Int = 20,
    ): Result<OrderHistoryPage>

    suspend fun getOrder(orderId: String): Result<OrderSnapshot>

    suspend fun cancelOrder(
        orderId: String,
        ifMatch: String,
    ): Result<OrderSnapshot>

    suspend fun getOrderLinePreviews(
        orderId: String,
        lineId: String,
    ): Result<OrderLinePreviews>

    suspend fun getOrderPreviewDownload(
        orderId: String,
        lineId: String,
        artifactId: String,
    ): Result<OrderArtifactDownload>
}

interface OrderUpdatesClient {
    fun observeOrder(orderId: String): Flow<OrderUpdateNotice>
}

private val DESIGN_REVISION_HEX = Regex("^[0-9a-f]{64}$")
private val CART_ETAG_PATTERN =
    Regex(
        "^\"c-[a-fA-F0-9]{8}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{12}-[0-9]+\"$",
    )
private val ORDER_ETAG_PATTERN =
    Regex(
        "^\"o-[a-fA-F0-9]{8}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{12}-[0-9]+\"$",
    )

fun isValidOrderUuid(value: String): Boolean =
    try {
        UUID.fromString(value).toString().equals(value, ignoreCase = true)
    } catch (_: IllegalArgumentException) {
        false
    }

fun normalizeDesignRevision(raw: String?): String? {
    val trimmed = raw?.trim()?.removeSurrounding("\"") ?: return null
    return trimmed.takeIf { DESIGN_REVISION_HEX.matches(it) }
}

fun isStrongCartEtag(value: String?): Boolean = value != null && CART_ETAG_PATTERN.matches(value)

fun isStrongOrderEtag(value: String?): Boolean = value != null && ORDER_ETAG_PATTERN.matches(value)

fun isSupportedMexicoShippingAddress(country: String, postalCode: String): Boolean =
    country.trim().equals("MX", ignoreCase = true) && Regex("^[0-9]{5}$").matches(postalCode.trim())
