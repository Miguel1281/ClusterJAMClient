package com.clusterjam.mobile.features.orders.data

import com.clusterjam.mobile.core.network.IsoInstantParser
import com.clusterjam.mobile.core.network.ProblemDetailsParser
import com.clusterjam.mobile.core.network.SessionAccess
import com.clusterjam.mobile.features.auth.domain.model.AuthFailure
import com.clusterjam.mobile.features.orders.domain.*
import com.google.gson.JsonObject
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import retrofit2.Call
import retrofit2.HttpException
import retrofit2.Response

class OrdersRepositoryImpl(
    private val api: OrdersApiService,
    private val session: SessionAccess,
    private val requireHttpsDownloads: Boolean = true,
    private val nowMillis: () -> Long = { System.currentTimeMillis() },
) : OrdersRepository {
    override suspend fun openCart(): Result<CartSnapshot> = capture {
        parseCart(request { api.openCart(it) })
    }

    override suspend fun getCart(cartId: String): Result<CartSnapshot> = capture {
        requireUuid(cartId)
        parseCart(request { api.getCart(it, cartId) }).also {
            if (!it.cartId.equals(cartId, ignoreCase = true)) invalid()
        }
    }

    override suspend fun addCartItem(
        cartId: String,
        ifMatch: String,
        variantId: String,
        designId: String,
        quantity: Int,
        designRevision: String,
    ): Result<CartSnapshot> = capture {
        requireUuid(cartId)
        requireCartEtag(ifMatch)
        val payload = cartItemBody(variantId, designId, quantity, designRevision)
        parseCart(request { api.addCartItem(it, cartId, ifMatch, payload) }).also {
            if (!it.cartId.equals(cartId, ignoreCase = true)) invalid()
        }
    }

    override suspend fun updateCartItem(
        cartId: String,
        itemId: String,
        ifMatch: String,
        variantId: String,
        designId: String,
        quantity: Int,
        designRevision: String,
    ): Result<CartSnapshot> = capture {
        requireUuid(cartId)
        requireUuid(itemId)
        requireCartEtag(ifMatch)
        val payload = cartItemBody(variantId, designId, quantity, designRevision)
        parseCart(request { api.updateCartItem(it, cartId, itemId, ifMatch, payload) }).also {
            if (!it.cartId.equals(cartId, ignoreCase = true)) invalid()
        }
    }

    override suspend fun removeCartItem(
        cartId: String,
        itemId: String,
        ifMatch: String,
    ): Result<CartSnapshot> = capture {
        requireUuid(cartId)
        requireUuid(itemId)
        requireCartEtag(ifMatch)
        parseCart(request { api.removeCartItem(it, cartId, itemId, ifMatch) }).also {
            if (!it.cartId.equals(cartId, ignoreCase = true)) invalid()
        }
    }

    override suspend fun createQuote(
        cartId: String,
        ifMatch: String,
        deliveryMode: DeliveryMode,
        addressId: String?,
    ): Result<QuoteSnapshot> = capture {
        requireUuid(cartId)
        requireCartEtag(ifMatch)
        val payload = JsonObject()
        if (deliveryMode == DeliveryMode.ENVIO) {
            val selectedAddress =
                addressId?.takeIf(::isValidOrderUuid)
                    ?: throw OrdersFailure(OrdersFailureReason.SHIPPING_INVALID_SELECTION)
            payload.addProperty("deliveryMode", "ENVIO")
            payload.addProperty("addressId", selectedAddress)
        } else {
            payload.addProperty("deliveryMode", "RECOLECCION")
        }
        parseQuote(body(request { api.createQuote(it, cartId, ifMatch, payload) })).also {
            if (!it.cartId.equals(cartId, ignoreCase = true)) invalid()
        }
    }

    override suspend fun getQuote(quoteId: String): Result<QuoteSnapshot> = capture {
        requireUuid(quoteId)
        parseQuote(body(request { api.getQuote(it, quoteId) })).also {
            if (!it.quoteId.equals(quoteId, ignoreCase = true)) invalid()
        }
    }

    override suspend fun checkout(
        quoteId: String,
        idempotencyKey: String,
    ): Result<CheckoutReceipt> = capture {
        requireUuid(quoteId)
        requireUuid(idempotencyKey)
        val payload = JsonObject().apply { addProperty("quoteId", quoteId) }
        val json = body(request { api.checkout(it, idempotencyKey, payload) })
        val orderId = json.uuid("orderId")
        val folio = json.text("folio")
        val orderUrl = json.text("orderUrl")
        if (!orderUrl.startsWith("/api/v1/orders/")) invalid()
        CheckoutReceipt(orderId = orderId, folio = folio, orderUrl = orderUrl)
    }

    override suspend fun listOrders(
        status: OrderStatus?,
        page: Int,
        size: Int,
    ): Result<OrderHistoryPage> = capture {
        if (page !in 0..100_000 || size !in 1..100) {
            throw OrdersFailure(OrdersFailureReason.VALIDATION)
        }
        val json = body(request { api.listOrders(it, status?.name, page, size) })
        val returnedPage = json.integer("page", 0, 100_000).toInt()
        val returnedSize = json.integer("size", 1, 100).toInt()
        val total = json.integer("total", 0, Long.MAX_VALUE)
        val orders =
            json.objects("orders").map { row ->
                val currency = row.text("currency")
                if (currency != "MXN") invalid()
                val createdAt =
                    IsoInstantParser.parseEpochMillis(row.text("createdAt")) ?: invalid()
                OrderSummary(
                    orderId = row.uuid("orderId"),
                    folio = row.text("folio"),
                    status = parseEnum<OrderStatus>(row.text("status")),
                    totalCents = row.integer("totalCents", 1, MAX_SAFE_CENTS),
                    currency = currency,
                    createdAtMillis = createdAt,
                    version = row.integer("version", 0).toInt(),
                    productionPending = row.flag("productionPending"),
                    cancellationReason = row.optionalText("cancellationReason"),
                )
            }
        OrderHistoryPage(
            orders = orders,
            page = returnedPage,
            size = returnedSize,
            total = total,
        )
    }

    override suspend fun getOrder(orderId: String): Result<OrderSnapshot> = capture {
        requireUuid(orderId)
        parseOrder(request { api.getOrder(it, orderId) }).also {
            if (!it.orderId.equals(orderId, ignoreCase = true)) invalid()
        }
    }

    override suspend fun cancelOrder(orderId: String, ifMatch: String): Result<OrderSnapshot> =
        capture {
            requireUuid(orderId)
            requireOrderEtag(ifMatch)
            parseOrder(request { api.cancelOrder(it, orderId, ifMatch, JsonObject()) }).also {
                if (!it.orderId.equals(orderId, ignoreCase = true)) invalid()
            }
        }

    override suspend fun getOrderLinePreviews(
        orderId: String,
        lineId: String,
    ): Result<OrderLinePreviews> = capture {
        requireUuid(orderId)
        requireUuid(lineId)
        val json = body(request { api.getOrderLinePreviews(it, orderId, lineId) })
        val returnedOrder = json.uuid("orderId")
        val returnedLine = json.uuid("lineId")
        if (
            !returnedOrder.equals(orderId, ignoreCase = true) ||
                !returnedLine.equals(lineId, ignoreCase = true)
        ) {
            invalid()
        }
        val previews =
            json.objects("previews").map { row ->
                OrderPreviewArtifact(
                    artifactId = row.uuid("artifactId"),
                    face = parseEnum<OrderPreviewFace>(row.text("face")),
                    mimeType = row.text("mimeType"),
                    widthPx = row.integer("widthPx", 1).toInt(),
                    heightPx = row.integer("heightPx", 1).toInt(),
                    sizeBytes = row.integer("sizeBytes", 1),
                )
            }
        OrderLinePreviews(orderId = returnedOrder, lineId = returnedLine, previews = previews)
    }

    override suspend fun getOrderPreviewDownload(
        orderId: String,
        lineId: String,
        artifactId: String,
    ): Result<OrderArtifactDownload> = capture {
        requireUuid(orderId)
        requireUuid(lineId)
        requireUuid(artifactId)
        val json = body(request { api.getOrderPreviewDownload(it, orderId, lineId, artifactId) })
        val returnedArtifact = json.uuid("artifactId")
        if (!returnedArtifact.equals(artifactId, ignoreCase = true)) invalid()
        val rawUrl = json.text("downloadUrl")
        val parsedUrl = rawUrl.toHttpUrlOrNull() ?: invalid()
        val expiresAt = IsoInstantParser.parseEpochMillis(json.text("expiresAt")) ?: invalid()
        if (
            (requireHttpsDownloads && parsedUrl.scheme != "https") ||
                parsedUrl.scheme !in setOf("http", "https") ||
                parsedUrl.username.isNotEmpty() ||
                parsedUrl.password.isNotEmpty() ||
                parsedUrl.fragment != null ||
                expiresAt <= nowMillis()
        ) {
            invalid()
        }
        OrderArtifactDownload(
            artifactId = returnedArtifact,
            downloadUrl = rawUrl,
            expiresAtMillis = expiresAt,
        )
    }

    private fun cartItemBody(
        variantId: String,
        designId: String,
        quantity: Int,
        designRevision: String,
    ): JsonObject {
        requireUuid(variantId)
        requireUuid(designId)
        if (quantity <= 0) throw OrdersFailure(OrdersFailureReason.VALIDATION)
        val normalizedRevision =
            normalizeDesignRevision(designRevision)
                ?: throw OrdersFailure(OrdersFailureReason.VALIDATION)
        return JsonObject().apply {
            addProperty("variantId", variantId)
            addProperty("designId", designId)
            addProperty("quantity", quantity)
            addProperty("designRevision", normalizedRevision)
        }
    }

    private fun parseCart(response: Response<JsonObject>): CartSnapshot {
        val etag = response.headers()["ETag"]
        if (!isStrongCartEtag(etag)) invalid()
        val json = body(response)
        val items =
            json.objects("items").map { row ->
                CartItem(
                    itemId = row.uuid("itemId"),
                    variantId = row.uuid("variantId"),
                    designId = row.uuid("designId"),
                    quantity = row.integer("quantity", 1).toInt(),
                )
            }
        return CartSnapshot(
            cartId = json.uuid("cartId"),
            state = parseEnum<CartState>(json.text("state")),
            version = json.integer("version", 0).toInt(),
            items = items,
            etag = requireNotNull(etag),
        )
    }

    private fun parseQuote(json: JsonObject): QuoteSnapshot {
        val currency = json.text("currency")
        if (currency != "MXN") invalid()
        val delivery = parseDelivery(json.objectValue("delivery"))
        val merchandiseCents = json.integer("merchandiseCents", 0, MAX_SAFE_CENTS)
        val totalCents = json.integer("totalCents", 1, MAX_SAFE_CENTS)
        if (merchandiseCents + delivery.shippingCents != totalCents) invalid()
        val lines =
            json.objects("lines").map { row ->
                QuoteLine(
                    cartItemId = row.uuid("cartItemId"),
                    productId = row.uuid("productId"),
                    variantId = row.uuid("variantId"),
                    sizeId = row.integer("sizeId", 1).toInt(),
                    colorId = row.integer("colorId", 1).toInt(),
                    designId = row.uuid("designId"),
                    designVersion = row.integer("designVersion", 1).toInt(),
                    designRevision = row.optionalText("designRevision"),
                    quantity = row.integer("quantity", 1).toInt(),
                    baseUnitPriceCents = row.integer("baseUnitPriceCents", 0, MAX_SAFE_CENTS),
                    customizationUnitPriceCents =
                        row.integer("customizationUnitPriceCents", 0, MAX_SAFE_CENTS),
                    lineTotalCents = row.integer("lineTotalCents", 0, MAX_SAFE_CENTS),
                )
            }
        val createdAt = IsoInstantParser.parseEpochMillis(json.text("createdAt")) ?: invalid()
        val expiresAt = IsoInstantParser.parseEpochMillis(json.text("expiresAt")) ?: invalid()
        return QuoteSnapshot(
            quoteId = json.uuid("quoteId"),
            cartId = json.uuid("cartId"),
            cartVersion = json.integer("cartVersion", 0).toInt(),
            state = parseEnum<QuoteState>(json.text("state")),
            createdAtMillis = createdAt,
            expiresAtMillis = expiresAt,
            merchandiseCents = merchandiseCents,
            totalCents = totalCents,
            currency = currency,
            lines = lines,
            delivery = delivery,
        )
    }

    private fun parseOrder(response: Response<JsonObject>): OrderSnapshot {
        val etag = response.headers()["ETag"]
        if (!isStrongOrderEtag(etag)) invalid()
        val json = body(response)
        val currency = json.text("currency")
        if (currency != "MXN") invalid()
        val delivery = parseDelivery(json.objectValue("delivery"))
        val merchandiseCents = json.integer("merchandiseCents", 0, MAX_SAFE_CENTS)
        val totalCents = json.integer("totalCents", 1, MAX_SAFE_CENTS)
        val contactJson = json.objectValue("contact")
        val contact =
            OrderContact(
                name = contactJson.text("name"),
                email = contactJson.text("email"),
                phone = contactJson.text("phone"),
            )
        val lines =
            json.objects("lines").map { row ->
                AcceptedOrderLine(
                    lineId = row.uuid("lineId"),
                    productId = row.uuid("productId"),
                    variantId = row.uuid("variantId"),
                    sourceDesignId = row.uuid("sourceDesignId"),
                    frozenDesignId = row.optionalUuid("frozenDesignId"),
                    designVersion = row.optionalInt("designVersion", 1),
                    productName = row.text("productName"),
                    type = row.text("type"),
                    size = row.text("size"),
                    color = row.text("color"),
                    quantity = row.integer("quantity", 1).toInt(),
                    baseUnitPriceCents = row.integer("baseUnitPriceCents", 0, MAX_SAFE_CENTS),
                    customizationUnitPriceCents =
                        row.integer("customizationUnitPriceCents", 0, MAX_SAFE_CENTS),
                    lineTotalCents = row.integer("lineTotalCents", 0, MAX_SAFE_CENTS),
                )
            }
        val productionJson = json.optionalObject("production")
        val production =
            ProductionProgress(
                requestedAtMillis = productionJson?.optionalInstant("requestedAt"),
                startedAtMillis = productionJson?.optionalInstant("startedAt"),
                readyAtMillis = productionJson?.optionalInstant("readyAt"),
                deliveredAtMillis = productionJson?.optionalInstant("deliveredAt"),
            )
        val shipmentJson = json.optionalObject("shipment")
        val shipment = shipmentJson?.let { row ->
            ShipmentProgress(
                state = parseEnum<ShipmentState>(row.text("state")),
                carrier = row.optionalText("carrier"),
                trackingNumber = row.optionalText("trackingNumber"),
                dispatchedAtMillis = row.optionalInstant("dispatchedAt"),
                deliveredAtMillis = row.optionalInstant("deliveredAt"),
            )
        }
        val paymentStatus =
            json.optionalText("paymentStatus")?.let { parseEnum<OrderPaymentStatus>(it) }
        val createdAt = IsoInstantParser.parseEpochMillis(json.text("createdAt")) ?: invalid()
        return OrderSnapshot(
            orderId = json.uuid("orderId"),
            folio = json.text("folio"),
            status = parseEnum<OrderStatus>(json.text("status")),
            paymentStatus = paymentStatus,
            sagaStep = parseEnum<OrderSagaStep>(json.text("sagaStep")),
            cancellationPending = json.flag("cancellationPending"),
            productionPending = json.flag("productionPending"),
            version = json.integer("version", 0).toInt(),
            merchandiseCents = merchandiseCents,
            totalCents = totalCents,
            currency = currency,
            createdAtMillis = createdAt,
            contact = contact,
            lines = lines,
            production = production,
            delivery = delivery,
            shipment = shipment,
            paymentId = json.optionalUuid("paymentId"),
            etag = requireNotNull(etag),
            cancellationReason = json.optionalText("cancellationReason"),
        )
    }

    private fun parseDelivery(json: JsonObject): DeliveryTerms {
        val mode = parseEnum<DeliveryMode>(json.text("mode"))
        val shippingCents = json.integer("shippingCents", 0, MAX_SAFE_CENTS)
        val address =
            json.optionalObject("address")?.let { row ->
                HistoricalShippingAddress(
                    addressId = row.uuid("addressId"),
                    recipient = row.text("recipient"),
                    street = row.text("street"),
                    exteriorNumber = row.text("exteriorNumber"),
                    interiorNumber = row.optionalText("interiorNumber"),
                    neighborhood = row.text("neighborhood"),
                    municipality = row.text("municipality"),
                    state = row.text("state"),
                    postalCode = row.text("postalCode"),
                    country = row.text("country"),
                    revision = row.text("revision"),
                )
            }
        if (mode == DeliveryMode.ENVIO && address == null) invalid()
        return DeliveryTerms(mode = mode, shippingCents = shippingCents, address = address)
    }

    private suspend fun request(call: (String) -> Call<JsonObject>): Response<JsonObject> {
        val response = session.execute(call).getOrThrow()
        if (!response.isSuccessful) {
            val problem = ProblemDetailsParser().parse(response.errorBody())
            throw mapHttpFailure(response.code(), problem?.code)
        }
        return response
    }

    private fun body(response: Response<JsonObject>): JsonObject = response.body() ?: invalid()

    private fun mapHttpFailure(status: Int, problemCode: String?): OrdersFailure {
        val reason =
            when (problemCode) {
                "OUT_OF_STOCK" -> OrdersFailureReason.OUT_OF_STOCK
                "PROFILE_INCOMPLETE" -> OrdersFailureReason.PROFILE_INCOMPLETE
                "QUOTE_UNAVAILABLE" -> OrdersFailureReason.QUOTE_UNAVAILABLE
                "QUOTE_CHANGED" -> OrdersFailureReason.QUOTE_CHANGED
                "DESIGN_NOT_READY" -> OrdersFailureReason.DESIGN_NOT_READY
                "DESIGN_CHANGED" -> OrdersFailureReason.STALE_VERSION
                "SHIPPING_UNAVAILABLE" -> OrdersFailureReason.SHIPPING_UNAVAILABLE
                "SHIPPING_UNSUPPORTED_ADDRESS" -> OrdersFailureReason.SHIPPING_UNSUPPORTED_ADDRESS
                "SHIPPING_ADDRESS_CHANGED" -> OrdersFailureReason.SHIPPING_ADDRESS_CHANGED
                "SHIPPING_INVALID_SELECTION" -> OrdersFailureReason.SHIPPING_INVALID_SELECTION
                "SHIPPING_NOT_FOUND" -> OrdersFailureReason.NOT_FOUND
                else ->
                    when (status) {
                        401,
                        403 -> OrdersFailureReason.SESSION
                        404 -> OrdersFailureReason.NOT_FOUND
                        412,
                        428 -> OrdersFailureReason.STALE_VERSION
                        409 -> OrdersFailureReason.CONFLICT
                        400,
                        422 -> OrdersFailureReason.VALIDATION
                        else -> OrdersFailureReason.UNAVAILABLE
                    }
            }
        return OrdersFailure(reason, problemCode)
    }

    private suspend fun <T> capture(block: suspend () -> T): Result<T> =
        withContext(Dispatchers.IO) {
            try {
                Result.success(block())
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Result.failure(
                    when (error) {
                        is OrdersFailure -> error
                        is AuthFailure ->
                            error.status?.let { mapHttpFailure(it, error.code) }
                                ?: OrdersFailure(
                                    if (error.code == "NETWORK_ERROR") OrdersFailureReason.NETWORK
                                    else OrdersFailureReason.SESSION,
                                    error.code,
                                )
                        is HttpException -> {
                            val problem =
                                ProblemDetailsParser().parse(error.response()?.errorBody())
                            mapHttpFailure(error.code(), problem?.code)
                        }
                        is IOException -> OrdersFailure(OrdersFailureReason.NETWORK)
                        else -> OrdersFailure(OrdersFailureReason.INVALID_RESPONSE)
                    },
                )
            }
        }

    private fun requireUuid(value: String) {
        if (!isValidOrderUuid(value)) throw OrdersFailure(OrdersFailureReason.VALIDATION)
    }

    private fun requireCartEtag(value: String) {
        if (!isStrongCartEtag(value)) throw OrdersFailure(OrdersFailureReason.STALE_VERSION)
    }

    private fun requireOrderEtag(value: String) {
        if (!isStrongOrderEtag(value)) throw OrdersFailure(OrdersFailureReason.STALE_VERSION)
    }

    private fun invalid(): Nothing = throw OrdersFailure(OrdersFailureReason.INVALID_RESPONSE)

    private inline fun <reified E : Enum<E>> parseEnum(value: String): E =
        enumValues<E>().firstOrNull { it.name == value } ?: invalid()

    private fun JsonObject.text(key: String): String =
        get(key)
            ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
            ?.asString
            ?.takeIf { it.isNotBlank() } ?: invalid()

    private fun JsonObject.optionalText(key: String): String? {
        val raw = get(key) ?: return null
        if (raw.isJsonNull) return null
        return raw.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
            ?.asString
            ?.takeIf { it.isNotBlank() }
    }

    private fun JsonObject.uuid(key: String): String =
        text(key).also { if (!isValidOrderUuid(it)) invalid() }.lowercase()

    private fun JsonObject.optionalUuid(key: String): String? =
        optionalText(key)?.let {
            it.also { value -> if (!isValidOrderUuid(value)) invalid() }.lowercase()
        }

    private fun JsonObject.objectValue(key: String): JsonObject =
        get(key)?.takeIf { it.isJsonObject }?.asJsonObject ?: invalid()

    private fun JsonObject.optionalObject(key: String): JsonObject? {
        val raw = get(key) ?: return null
        if (raw.isJsonNull) return null
        return raw.takeIf { it.isJsonObject }?.asJsonObject ?: invalid()
    }

    private fun JsonObject.objects(key: String): List<JsonObject> =
        get(key)
            ?.takeIf { it.isJsonArray }
            ?.asJsonArray
            ?.map {
                if (!it.isJsonObject) invalid()
                it.asJsonObject
            } ?: invalid()

    private fun JsonObject.integer(
        key: String,
        min: Long = 0,
        max: Long = Int.MAX_VALUE.toLong(),
    ): Long {
        val field =
            get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber } ?: invalid()
        return try {
            field.asBigDecimal.toBigIntegerExact().longValueExact().also {
                if (it !in min..max) invalid()
            }
        } catch (_: Exception) {
            invalid()
        }
    }

    private fun JsonObject.optionalInt(key: String, min: Int): Int? {
        val raw = get(key) ?: return null
        if (raw.isJsonNull) return null
        return integer(key, min.toLong()).toInt()
    }

    private fun JsonObject.flag(key: String): Boolean =
        get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean
            ?: invalid()

    private fun JsonObject.optionalInstant(key: String): Long? =
        optionalText(key)?.let { IsoInstantParser.parseEpochMillis(it) ?: invalid() }

    companion object {
        private const val MAX_SAFE_CENTS = 9_007_199_254_740_991L
    }
}
