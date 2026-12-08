package com.clusterjam.mobile.features.payments.presentation

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.clusterjam.mobile.R
import com.clusterjam.mobile.features.auth.domain.model.SessionState
import com.clusterjam.mobile.features.auth.domain.repository.AuthRepository
import com.clusterjam.mobile.features.payments.domain.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class PaymentViewModel(
    private val payments: PaymentRepository,
    private val auth: AuthRepository,
    private val saved: SavedStateHandle = SavedStateHandle(),
) : ViewModel() {
    private val _uiState = MutableStateFlow(PaymentUiState())
    val uiState = _uiState.asStateFlow()
    private var owner: String? = saved["paymentOwner"] ?: currentOwner()
    private var paymentId: String? = saved.get<String>("paymentId")?.takeIf(::isPaymentId)
    private var result: String? = saved["paymentResult"]
    private var sheetOpen: Boolean = saved["paymentSheetOpen"] ?: false
    private var generation = 0L
    private var visible = false
    private var readJob: Job? = null

    init {
        viewModelScope.launch {
            auth.sessionState.collect { session ->
                val next = currentOwner()
                when {
                    session == SessionState.Checking ||
                        session is SessionState.RecoverableError -> {
                        generation++
                        readJob?.cancel()
                        // Hide private data until identity is verified again. Keep only the owned
                        // ID and SDK outcome.
                        _uiState.value = PaymentUiState()
                    }
                    next == null -> {
                        close()
                        owner = null
                    }
                    owner != null && owner != next -> {
                        close()
                        owner = next
                    }
                    else -> {
                        owner = next
                        if (paymentId != null && _uiState.value.summary == null) refresh()
                    }
                }
            }
        }
    }

    fun resumablePaymentId(userId: String): String? = paymentId.takeIf {
        owner == userId && currentOwner() == userId
    }

    fun load(id: String) {
        val verified = currentOwner() ?: return
        if (paymentId == id && (readJob?.isActive == true || _uiState.value.summary != null)) return
        if (paymentId != id) {
            close()
            owner = verified
            paymentId = id
            saveReference()
        }
        _uiState.value = PaymentUiState()
        refresh()
    }

    fun close() {
        generation++
        readJob?.cancel()
        paymentId = null
        result = null
        sheetOpen = false
        for (key in listOf("paymentOwner", "paymentId", "paymentResult", "paymentSheetOpen")) saved
            .remove<Any>(key)
        _uiState.value = PaymentUiState(loading = false)
    }

    fun onVisible() {
        visible = true
        if (_uiState.value.confirming) checkConfirmation()
        else if (!_uiState.value.loading && !_uiState.value.opening) refresh()
    }

    fun onHidden() {
        visible = false
        if (_uiState.value.confirming) readJob?.cancel()
    }

    fun refresh() {
        val id = paymentId ?: return
        val verified = currentOwner() ?: return
        if (verified != owner) return
        readJob?.cancel()
        val version = ++generation
        _uiState.update { it.copy(refreshing = it.summary != null, message = null) }
        readJob = viewModelScope.launch {
            val response = payments.summary(id)
            if (!isCurrent(version, verified)) return@launch
            response.fold(
                onSuccess = { summary ->
                    applySummary(summary)
                    if (_uiState.value.confirming && visible) checkConfirmation()
                },
                onFailure = ::showFailure,
            )
        }
    }

    suspend fun preparePayment(): PaymentLaunch? {
        val verified = currentOwner() ?: return null
        val id = paymentId ?: return null
        return try {
            prepareCurrentPayment()
        } catch (error: CancellationException) {
            if (currentOwner() == verified && paymentId == id)
                _uiState.update { it.copy(opening = false) }
            throw error
        }
    }

    private suspend fun prepareCurrentPayment(): PaymentLaunch? {
        if (!_uiState.value.canPay) return null
        val id = paymentId ?: return null
        val verified = currentOwner() ?: return null
        readJob?.cancel()
        val version = ++generation
        result = null
        saveReference()
        _uiState.update { it.copy(opening = true, message = null, messageIsError = false) }
        val previous = _uiState.value.summary
        val fresh = payments.summary(id)
        if (!isCurrent(version, verified)) return null
        val summary = fresh.getOrElse {
            showFailure(it)
            return null
        }
        _uiState.update { it.copy(summary = summary) }
        if (summary.status != PaymentStatus.PENDIENTE) {
            _uiState.update { it.copy(opening = false) }
            return null
        }
        if (
            previous?.amountCents != summary.amountCents ||
                previous.currency != summary.currency ||
                previous.orderId != summary.orderId
        ) {
            _uiState.update {
                it.copy(
                    opening = false,
                    message = R.string.payment_amount_changed,
                    messageIsError = false,
                )
            }
            return null
        }
        val launch = payments.prepare(id)
        if (!isCurrent(version, verified)) return null
        return launch.fold(
            onSuccess = {
                sheetOpen = true
                saveReference()
                it
            },
            onFailure = {
                showFailure(it)
                null
            },
        )
    }

    fun onSheetCanceled() = recordResult("CANCELED")

    fun onSheetFailed() = recordResult("FAILED")

    fun onSheetCompleted() = recordResult("COMPLETED")

    private fun recordResult(outcome: String) {
        if (paymentId == null || !sheetOpen) return
        val verified = currentOwner()
        if (verified != null && verified != owner) return
        sheetOpen = false
        result = outcome
        saveReference()
        if (verified == null) return
        _uiState.update {
            it.copy(
                opening = false,
                confirming = outcome == "COMPLETED",
                message =
                    when (outcome) {
                        "CANCELED" -> R.string.payment_sheet_canceled
                        "FAILED" -> R.string.payment_sheet_failed
                        else -> null
                    },
                messageIsError = outcome == "FAILED",
            )
        }
        if (outcome == "COMPLETED" && visible) checkConfirmation()
    }

    private fun checkConfirmation() {
        val id = paymentId ?: return
        val verified = currentOwner() ?: return
        readJob?.cancel()
        val version = ++generation
        readJob = viewModelScope.launch {
            repeat(8) { attempt ->
                if (attempt > 0) delay(2_000)
                if (!visible || !isCurrent(version, verified)) return@launch
                _uiState.update { it.copy(refreshing = true) }
                val response = payments.summary(id)
                if (!isCurrent(version, verified)) return@launch
                val summary = response.getOrElse {
                    showFailure(it)
                    return@launch
                }
                applySummary(summary)
                if (summary.status != PaymentStatus.PENDIENTE) return@launch
            }
        }
    }

    private fun applySummary(summary: PaymentSummary) {
        val pending = summary.status == PaymentStatus.PENDIENTE
        _uiState.update {
            it.copy(
                summary = summary,
                loading = false,
                refreshing = false,
                opening = sheetOpen,
                confirming = pending && result == "COMPLETED",
                message =
                    if (!pending) null
                    else
                        when (result) {
                            "CANCELED" -> R.string.payment_sheet_canceled
                            "FAILED" -> R.string.payment_sheet_failed
                            else -> null
                        },
                messageIsError = pending && result == "FAILED",
            )
        }
    }

    private fun saveReference() {
        // No client secret, access token, card information or payment snapshot in SavedStateHandle.
        saved["paymentOwner"] = owner
        saved["paymentId"] = paymentId
        saved["paymentResult"] = result
        saved["paymentSheetOpen"] = sheetOpen
    }

    private fun showFailure(error: Throwable) {
        val reason = (error as? PaymentFailure)?.reason
        val message =
            when (reason) {
                PaymentFailureReason.NETWORK -> R.string.payment_error_network
                PaymentFailureReason.NOT_FOUND -> R.string.payment_error_not_found
                PaymentFailureReason.NOT_PAYABLE -> R.string.payment_error_not_payable
                PaymentFailureReason.SESSION -> R.string.auth_error_session_ended
                else -> R.string.payment_error_unavailable
            }
        _uiState.update {
            it.copy(
                loading = false,
                refreshing = false,
                opening = false,
                unavailable = it.unavailable || reason == PaymentFailureReason.NOT_PAYABLE,
                message = message,
                messageIsError = true,
            )
        }
    }

    private fun currentOwner(): String? =
        (auth.sessionState.value as? SessionState.Authenticated)?.identity?.userId

    private fun isCurrent(version: Long, verified: String): Boolean =
        generation == version && verified == owner && verified == currentOwner()
}
