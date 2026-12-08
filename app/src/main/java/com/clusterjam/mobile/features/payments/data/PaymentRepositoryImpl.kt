package com.clusterjam.mobile.features.payments.data

import com.clusterjam.mobile.core.network.SessionAccess
import com.clusterjam.mobile.features.auth.domain.model.AuthFailure
import com.clusterjam.mobile.features.payments.domain.*
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import retrofit2.Response

class PaymentRepositoryImpl(
    private val api: PaymentApiService,
    private val session: SessionAccess,
) : PaymentRepository {
    override suspend fun summary(paymentId: String): Result<PaymentSummary> = capture {
        requireId(paymentId)
        val dto = body(session.execute { api.summary(it, paymentId) }.getOrThrow())
        val id = dto.paymentId ?: invalid()
        val order = dto.orderId ?: invalid()
        val amount = dto.amountCents ?: invalid()
        val status = PaymentStatus.entries.firstOrNull { it.name == dto.status } ?: invalid()
        if (
            !id.equals(paymentId, ignoreCase = true) ||
                !isPaymentId(order) ||
                amount <= 0 ||
                dto.currency != "MXN"
        )
            invalid()
        PaymentSummary(id, order, status, amount, "MXN", dto.refundStatus)
    }

    override suspend fun prepare(paymentId: String): Result<PaymentLaunch> = capture {
        requireId(paymentId)
        val dto = body(session.execute { api.prepare(it, paymentId) }.getOrThrow())
        val secret = dto.clientSecret ?: invalid()
        if (
            dto.paymentId?.equals(paymentId, ignoreCase = true) != true ||
                !Regex("^pi_[A-Za-z0-9]+_secret_[A-Za-z0-9]+$").matches(secret)
        )
            invalid()
        PaymentLaunch(paymentId, secret)
    }

    private fun requireId(id: String) {
        if (!isPaymentId(id)) throw PaymentFailure(PaymentFailureReason.NOT_FOUND)
    }

    private fun invalid(): Nothing = throw PaymentFailure(PaymentFailureReason.INVALID_RESPONSE)

    private fun <T> body(response: Response<T>): T {
        if (response.isSuccessful) return response.body() ?: invalid()
        response.errorBody()?.close()
        throw PaymentFailure(
            when (response.code()) {
                401,
                403 -> PaymentFailureReason.SESSION
                404 -> PaymentFailureReason.NOT_FOUND
                409 -> PaymentFailureReason.NOT_PAYABLE
                else -> PaymentFailureReason.UNAVAILABLE
            },
        )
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
                        is PaymentFailure -> error
                        is IOException -> PaymentFailure(PaymentFailureReason.NETWORK)
                        is AuthFailure -> PaymentFailure(PaymentFailureReason.SESSION)
                        else -> PaymentFailure(PaymentFailureReason.INVALID_RESPONSE)
                    },
                )
            }
        }
}
