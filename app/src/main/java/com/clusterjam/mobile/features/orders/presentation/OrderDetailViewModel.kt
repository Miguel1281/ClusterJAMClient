package com.clusterjam.mobile.features.orders.presentation

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.clusterjam.mobile.features.auth.domain.model.SessionState
import com.clusterjam.mobile.features.auth.domain.repository.AuthRepository
import com.clusterjam.mobile.features.orders.domain.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class OrderDetailViewModel(
    private val ordersRepository: OrdersRepository,
    private val updatesClient: OrderUpdatesClient,
    private val auth: AuthRepository,
    private val savedState: SavedStateHandle = SavedStateHandle(),
    private val pollIntervalMillis: Long = 3_000L,
    private val maxPollAttempts: Int = 40,
) : ViewModel() {
    private val _uiState = MutableStateFlow(OrderDetailUiState())
    val uiState = _uiState.asStateFlow()

    private var owner: String? = savedState[KEY_OWNER] ?: currentOwner()
    private var activeOrderId: String? =
        savedState.get<String>(KEY_ORDER_ID)?.takeIf(::isValidOrderUuid)
    private var visible = false
    private var generation = 0L
    private var readJob: Job? = null
    private var socketJob: Job? = null
    private var pollJob: Job? = null
    private var actionJob: Job? = null
    private var previewJob: Job? = null

    init {
        viewModelScope.launch {
            auth.sessionState.collect { session ->
                when (session) {
                    is SessionState.Authenticated -> {
                        val next = currentOwner()
                        if (owner != null && owner != next) close()
                        owner = next
                        if (visible && activeOrderId != null) {
                            refresh()
                            startRealtime()
                        }
                    }
                    SessionState.Unauthenticated,
                    is SessionState.AccessDenied -> {
                        close()
                        owner = null
                    }
                    else -> {
                        stopLiveChannels()
                        _uiState.value = OrderDetailUiState(orderId = activeOrderId, loading = true)
                    }
                }
            }
        }
    }

    fun load(orderId: String) {
        val verified = currentOwner() ?: return
        val normalized = orderId.trim().lowercase()
        if (!isValidOrderUuid(normalized)) {
            _uiState.value =
                OrderDetailUiState(
                    orderId = orderId,
                    loading = false,
                    error = OrdersFailureReason.NOT_FOUND,
                )
            return
        }
        if (activeOrderId == normalized && owner == verified && _uiState.value.order != null) {
            if (visible) {
                refresh()
                startRealtime()
            }
            return
        }
        stopLiveChannels()
        owner = verified
        activeOrderId = normalized
        savedState[KEY_OWNER] = owner
        savedState[KEY_ORDER_ID] = activeOrderId
        _uiState.value = OrderDetailUiState(orderId = normalized, loading = true)
        if (visible) {
            refresh()
            startRealtime()
        }
    }

    fun onVisible() {
        visible = true
        if (activeOrderId != null && currentOwner() == owner) {
            refresh()
            startRealtime()
        }
    }

    fun onHidden() {
        visible = false
        stopLiveChannels()
    }

    fun close() {
        stopLiveChannels()
        actionJob?.cancel()
        previewJob?.cancel()
        activeOrderId = null
        savedState.remove<Any>(KEY_OWNER)
        savedState.remove<Any>(KEY_ORDER_ID)
        savedState.remove<Any>(KEY_STOCK_NOTICE_ACK)
        _uiState.value = OrderDetailUiState(loading = false)
    }

    fun refresh() {
        val id = activeOrderId ?: return
        val verified = currentOwner() ?: return
        if (owner != verified) return
        readJob?.cancel()
        val epoch = ++generation
        _uiState.update {
            it.copy(
                loading = it.order == null,
                refreshing = it.order != null,
                error = null,
            )
        }
        readJob = viewModelScope.launch {
            val result = ordersRepository.getOrder(id)
            if (!isCurrent(epoch, verified)) return@launch
            result.fold(
                onSuccess = { snapshot ->
                    acceptSnapshot(snapshot)
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            loading = false,
                            refreshing = false,
                            error =
                                (error as? OrdersFailure)?.reason
                                    ?: OrdersFailureReason.UNAVAILABLE,
                        )
                    }
                },
            )
        }
    }

    fun dismissStockUnavailableNotice() {
        val order = _uiState.value.order ?: return
        if (order.stockUnavailable) savedState[KEY_STOCK_NOTICE_ACK] = order.orderId
        _uiState.update { it.copy(stockUnavailableNotice = false) }
    }

    fun requestCancellation() {
        val current = _uiState.value.order ?: return
        val verified = currentOwner() ?: return
        if (!current.canCancel || _uiState.value.canceling) return
        val epoch = ++generation
        readJob?.cancel()
        _uiState.update { it.copy(canceling = true, error = null, notice = null) }
        actionJob = viewModelScope.launch {
            try {
                val updated =
                    ordersRepository.cancelOrder(current.orderId, current.etag).getOrThrow()
                if (!isCurrent(epoch, verified)) return@launch
                acceptSnapshot(updated, notice = OrderDetailNotice.CANCELLATION_REQUESTED)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                val reason = (error as? OrdersFailure)?.reason ?: OrdersFailureReason.UNAVAILABLE
                if (!isCurrent(epoch, verified)) return@launch
                _uiState.update { it.copy(canceling = false, error = reason) }
                if (reason == OrdersFailureReason.STALE_VERSION) {
                    val fresh = ordersRepository.getOrder(current.orderId).getOrNull()
                    if (fresh != null && isCurrent(epoch, verified)) {
                        acceptSnapshot(
                            fresh,
                            notice = OrderDetailNotice.VERSION_REFRESHED,
                        )
                    }
                }
            }
        }
    }

    fun openLinePreviews(lineId: String) {
        val order = _uiState.value.order ?: return
        val verified = currentOwner() ?: return
        previewJob?.cancel()
        val epoch = generation
        _uiState.update {
            it.copy(
                previewDialogLineId = lineId,
                loadingPreviews = true,
                linePreviews = null,
                previewError = null,
            )
        }
        previewJob = viewModelScope.launch {
            val result = ordersRepository.getOrderLinePreviews(order.orderId, lineId)
            if (!isCurrent(epoch, verified)) return@launch
            result.fold(
                onSuccess = { previews ->
                    _uiState.update {
                        it.copy(
                            loadingPreviews = false,
                            linePreviews = previews,
                            previewError = null,
                        )
                    }
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            loadingPreviews = false,
                            previewError =
                                (error as? OrdersFailure)?.reason
                                    ?: OrdersFailureReason.UNAVAILABLE,
                        )
                    }
                },
            )
        }
    }

    fun closeLinePreviews() {
        previewJob?.cancel()
        _uiState.update {
            it.copy(
                previewDialogLineId = null,
                loadingPreviews = false,
                linePreviews = null,
                previewError = null,
            )
        }
    }

    suspend fun resolvePreviewDownload(
        lineId: String,
        artifactId: String,
    ): Result<OrderArtifactDownload> {
        val orderId =
            activeOrderId ?: return Result.failure(OrdersFailure(OrdersFailureReason.NOT_FOUND))
        if (owner == null || currentOwner() != owner) {
            return Result.failure(OrdersFailure(OrdersFailureReason.SESSION))
        }
        return ordersRepository.getOrderPreviewDownload(orderId, lineId, artifactId)
    }

    private fun acceptSnapshot(
        snapshot: OrderSnapshot,
        notice: OrderDetailNotice? = null,
    ) {
        _uiState.update {
            it.copy(
                loading = false,
                refreshing = false,
                canceling = false,
                order = snapshot,
                stockUnavailableNotice =
                    snapshot.stockUnavailable &&
                        savedState.get<String>(KEY_STOCK_NOTICE_ACK) != snapshot.orderId,
                error = null,
                notice = notice ?: it.notice,
            )
        }
        if (visible && snapshot.isTransitional) {
            ensurePolling()
        } else {
            pollJob?.cancel()
        }
    }

    private fun startRealtime() {
        val id = activeOrderId ?: return
        if (!visible || socketJob?.isActive == true) return
        val verified = currentOwner() ?: return
        if (owner != verified) return
        socketJob = viewModelScope.launch {
            updatesClient.observeOrder(id).collect { notice ->
                if (!visible || owner != currentOwner() || activeOrderId != id) return@collect
                val currentVersion = _uiState.value.order?.version ?: -1
                if (notice.aggregateVersion > currentVersion) {
                    refresh()
                }
            }
        }
    }

    private fun ensurePolling() {
        val id = activeOrderId ?: return
        val verified = currentOwner() ?: return
        if (!visible || pollJob?.isActive == true) return
        pollJob = viewModelScope.launch {
            repeat(maxPollAttempts) {
                delay(pollIntervalMillis)
                if (
                    !visible ||
                        owner != verified ||
                        currentOwner() != verified ||
                        activeOrderId != id
                ) {
                    return@launch
                }
                val current = _uiState.value.order
                if (current != null && !current.isTransitional) return@launch
                val response = ordersRepository.getOrder(id)
                val latest = response.getOrNull() ?: return@repeat
                if (owner != verified || currentOwner() != verified || activeOrderId != id) {
                    return@launch
                }
                if (current == null || latest.version >= current.version) {
                    acceptSnapshot(latest)
                    if (!latest.isTransitional) return@launch
                }
            }
        }
    }

    private fun stopLiveChannels() {
        generation++
        readJob?.cancel()
        socketJob?.cancel()
        pollJob?.cancel()
    }

    private fun currentOwner(): String? =
        (auth.sessionState.value as? SessionState.Authenticated)?.identity?.userId?.lowercase()

    private fun isCurrent(epoch: Long, verified: String): Boolean =
        generation == epoch && owner == verified && currentOwner() == verified

    companion object {
        private const val KEY_OWNER = "orders.detail.owner"
        private const val KEY_ORDER_ID = "orders.detail.orderId"
        private const val KEY_STOCK_NOTICE_ACK = "orders.detail.stockNoticeAcknowledged"
    }
}
