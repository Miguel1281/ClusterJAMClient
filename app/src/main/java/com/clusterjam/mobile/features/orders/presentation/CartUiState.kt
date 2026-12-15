package com.clusterjam.mobile.features.orders.presentation

import com.clusterjam.mobile.features.orders.domain.*
import com.clusterjam.mobile.features.personalization.domain.GarmentPreview
import com.clusterjam.mobile.features.profile.domain.model.CustomerAddress

enum class CartNotice {
    ITEM_ADDED,
    ITEM_UPDATED,
    ITEM_REMOVED,
    QUOTE_READY,
    QUOTE_EXPIRED,
    CART_REFRESHED,
}

data class CartItemVisual(
    val designId: String,
    val designVersion: Int? = null,
    val garmentPreview: GarmentPreview? = null,
    val designRevision: String? = null,
)

data class CartUiState(
    val loading: Boolean = false,
    val busy: Boolean = false,
    val quoting: Boolean = false,
    val checkingOut: Boolean = false,
    val loadingAddresses: Boolean = false,
    val cart: CartSnapshot? = null,
    val itemVisuals: Map<String, CartItemVisual> = emptyMap(),
    val deliveryMode: DeliveryMode = DeliveryMode.RECOLECCION,
    val addresses: List<CustomerAddress> = emptyList(),
    val selectedAddressId: String? = null,
    val quote: QuoteSnapshot? = null,
    val error: OrdersFailureReason? = null,
    val notice: CartNotice? = null,
    val completedCheckout: CheckoutReceipt? = null,
    val addressesError: Boolean = false,
) {
    val selectedAddress: CustomerAddress?
        get() = addresses.find { it.id == selectedAddressId }

    val selectedAddressSupported: Boolean
        get() =
            selectedAddress?.let {
                isSupportedMexicoShippingAddress(it.fields.country, it.fields.postalCode)
            } ?: false

    val hasItems: Boolean
        get() = cart?.items?.isNotEmpty() == true

    val cartBadgeCount: Int
        get() = cart?.totalUnits ?: 0

    val quoteInputReady: Boolean
        get() =
            !loading &&
                !busy &&
                !checkingOut &&
                hasItems &&
                cart?.state == CartState.ACTIVE &&
                (deliveryMode == DeliveryMode.RECOLECCION ||
                    (!loadingAddresses && !addressesError && selectedAddressSupported))

    val canRequestQuote: Boolean
        get() = quoteInputReady && !quoting

    fun quoteMatchesSelection(nowMillis: Long): Boolean {
        val currentCart = cart ?: return false
        val currentQuote = quote ?: return false
        if (currentQuote.state != QuoteState.VIGENTE) return false
        if (currentQuote.cartId != currentCart.cartId) return false
        if (currentQuote.cartVersion != currentCart.version) return false
        if (currentQuote.expiresAtMillis <= nowMillis) return false
        if (currentQuote.delivery.mode != deliveryMode) return false
        if (deliveryMode == DeliveryMode.ENVIO) {
            if (currentQuote.delivery.address?.addressId != selectedAddressId) return false
        }
        return true
    }

    fun canConfirmCheckout(nowMillis: Long): Boolean =
        canRequestQuote && quoteMatchesSelection(nowMillis)
}
