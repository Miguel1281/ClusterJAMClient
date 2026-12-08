package com.clusterjam.mobile.features.payments.presentation

import androidx.annotation.StringRes
import com.clusterjam.mobile.features.payments.domain.PaymentStatus
import com.clusterjam.mobile.features.payments.domain.PaymentSummary

data class PaymentUiState(
    val summary: PaymentSummary? = null,
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val opening: Boolean = false,
    val confirming: Boolean = false,
    val unavailable: Boolean = false,
    @get:StringRes val message: Int? = null,
    val messageIsError: Boolean = false,
) {
    val canPay: Boolean
        get() =
            summary?.status == PaymentStatus.PENDIENTE &&
                !loading &&
                !refreshing &&
                !opening &&
                !confirming &&
                !unavailable
}
