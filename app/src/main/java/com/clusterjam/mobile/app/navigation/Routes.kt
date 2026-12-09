package com.clusterjam.mobile.app.navigation

object Routes {
    const val LOGIN = "login"
    const val REGISTER = "register"
    const val EMAIL_CONFIRMATION = "email-confirmation"
    const val RECOVERY = "recovery"
    const val CATALOG = "catalog"
    const val CATALOG_DETAIL = "catalog/{productId}"
    const val CART = "cart"
    const val ORDERS = "orders"
    const val ORDER_DETAIL = "orders/{orderId}"
    const val PAYMENT = "payments/{paymentId}"
    const val PERSONALIZATION = "personalization"

    fun payment(paymentId: String): String = "payments/$paymentId"

    fun orderDetail(orderId: String): String = "orders/$orderId"

    const val PROFILE = "profile"
    const val PROFILE_GATE = "profile-gate"
    const val ONBOARDING = "profile-onboarding"
    const val EDIT_PROFILE = "profile-edit"
    const val ADDRESSES = "profile-addresses"
    const val ADDRESS_FORM = "profile-address-form"

    fun catalogDetail(productId: String): String = "catalog/$productId"
}
