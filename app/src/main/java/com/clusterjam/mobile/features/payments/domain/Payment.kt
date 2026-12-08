package com.clusterjam.mobile.features.payments.domain

enum class PaymentStatus {
    PENDIENTE,
    PAGADO,
    CANCELADO,
    REEMBOLSADO,
    FALLIDO,
}

data class PaymentSummary(
    val paymentId: String,
    val orderId: String,
    val status: PaymentStatus,
    val amountCents: Long,
    val currency: String,
    val refundStatus: String? = null,
)

// Ephemeral launch data: never put this in saved state, navigation, logs or storage.
class PaymentLaunch(val paymentId: String, val clientSecret: String) {
    override fun toString() = "PaymentLaunch([redacted])"
}

enum class PaymentFailureReason {
    NETWORK,
    UNAVAILABLE,
    NOT_FOUND,
    NOT_PAYABLE,
    SESSION,
    INVALID_RESPONSE,
}

class PaymentFailure(val reason: PaymentFailureReason) : Exception(reason.name)

interface PaymentRepository {
    suspend fun summary(paymentId: String): Result<PaymentSummary>

    suspend fun prepare(paymentId: String): Result<PaymentLaunch>
}

fun isPaymentId(value: String): Boolean =
    Regex("^[a-fA-F0-9]{8}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{12}$")
        .matches(value)
