package com.clusterjam.mobile.features.payments.data

import com.google.gson.annotations.SerializedName
import retrofit2.Call
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Path

interface PaymentApiService {
    @GET("api/v1/payments/{paymentId}")
    fun summary(
        @Header("Authorization") authorization: String,
        @Path("paymentId") paymentId: String,
    ): Call<PaymentSummaryDto>

    @GET("api/v1/payments/{paymentId}/client-secret")
    fun prepare(
        @Header("Authorization") authorization: String,
        @Path("paymentId") paymentId: String,
    ): Call<PaymentSecretDto>
}

class PaymentSummaryDto(
    @SerializedName("paymentId") val paymentId: String? = null,
    @SerializedName("orderId") val orderId: String? = null,
    @SerializedName("status") val status: String? = null,
    @SerializedName("amountCents") val amountCents: Long? = null,
    @SerializedName("currency") val currency: String? = null,
    @SerializedName("refundStatus") val refundStatus: String? = null,
)

class PaymentSecretDto(
    @SerializedName("paymentId") val paymentId: String? = null,
    @SerializedName("clientSecret") val clientSecret: String? = null,
) {
    override fun toString() = "PaymentSecretDto([redacted])"
}
