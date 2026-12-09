package com.clusterjam.mobile.features.orders.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.clusterjam.mobile.features.auth.domain.model.SessionState
import com.clusterjam.mobile.features.auth.domain.repository.AuthRepository
import com.clusterjam.mobile.features.orders.domain.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class OrdersListViewModel(
    private val ordersRepository: OrdersRepository,
    private val orderHistoryStore: OrderHistoryStore,
    private val auth: AuthRepository,
) : ViewModel() {
    private val _uiState = MutableStateFlow(OrdersListUiState())
    val uiState = _uiState.asStateFlow()

    private var owner: String? = currentOwner()
    private var visible = false
    private var generation = 0L
    private var loadJob: Job? = null
    private var lookupJob: Job? = null

    init {
        viewModelScope.launch {
            auth.sessionState.collect { session ->
                when (session) {
                    is SessionState.Authenticated -> {
                        val next = currentOwner()
                        if (owner != null && owner != next) reset()
                        owner = next
                        if (visible) refresh()
                    }
                    SessionState.Unauthenticated,
                    is SessionState.AccessDenied -> {
                        reset()
                        owner = null
                    }
                    else -> {
                        generation++
                        loadJob?.cancel()
                        lookupJob?.cancel()
                        _uiState.value = OrdersListUiState()
                    }
                }
            }
        }
    }

    fun onVisible() {
        visible = true
        val verified = currentOwner() ?: return
        if (owner != null && owner != verified) reset()
        owner = verified
        refresh()
    }

    fun onHidden() {
        visible = false
        loadJob?.cancel()
    }

    fun refresh() {
        val verified = currentOwner() ?: return
        owner = verified
        loadJob?.cancel()
        val epoch = ++generation
        val refs = orderHistoryStore.list(verified)
        if (refs.isEmpty()) {
            _uiState.update {
                it.copy(loading = false, refreshing = false, items = emptyList())
            }
            return
        }
        val existingById = _uiState.value.items.associateBy { it.ref.orderId }
        _uiState.update { state ->
            state.copy(
                loading = state.items.isEmpty(),
                refreshing = state.items.isNotEmpty(),
                items =
                    refs.map { ref ->
                        existingById[ref.orderId] ?: OrdersListItem(ref = ref)
                    },
            )
        }
        loadJob = viewModelScope.launch {
            val loaded = coroutineScope {
                refs
                    .map { ref ->
                        async {
                            val result = ordersRepository.getOrder(ref.orderId)
                            result.fold(
                                onSuccess = { snapshot ->
                                    val updatedRef =
                                        ref.copy(
                                            folio = snapshot.folio,
                                            addedAtMillis = snapshot.createdAtMillis,
                                        )
                                    orderHistoryStore.record(verified, updatedRef)
                                    OrdersListItem(ref = updatedRef, snapshot = snapshot)
                                },
                                onFailure = { error ->
                                    val reason = (error as? OrdersFailure)?.reason
                                    if (reason == OrdersFailureReason.NOT_FOUND) {
                                        null
                                    } else {
                                        OrdersListItem(
                                            ref = ref,
                                            snapshot = existingById[ref.orderId]?.snapshot,
                                            loadFailed = true,
                                        )
                                    }
                                },
                            )
                        }
                    }
                    .awaitAll()
                    .filterNotNull()
            }
            if (!isCurrent(epoch, verified)) return@launch
            _uiState.update {
                it.copy(
                    loading = false,
                    refreshing = false,
                    items = loaded.sortedByDescending { item -> item.ref.addedAtMillis },
                )
            }
        }
    }

    fun changeLookupInput(value: String) {
        _uiState.update { it.copy(lookupInput = value, lookupError = null) }
    }

    fun lookupOrder() {
        val verified = currentOwner() ?: return
        val raw = _uiState.value.lookupInput.trim().lowercase()
        if (!isValidOrderUuid(raw)) {
            _uiState.update { it.copy(lookupError = OrdersFailureReason.VALIDATION) }
            return
        }
        lookupJob?.cancel()
        val epoch = generation
        _uiState.update { it.copy(lookupBusy = true, lookupError = null) }
        lookupJob = viewModelScope.launch {
            val result = ordersRepository.getOrder(raw)
            if (!isCurrent(epoch, verified)) return@launch
            result.fold(
                onSuccess = { snapshot ->
                    val ref =
                        TrackedOrderRef(
                            orderId = snapshot.orderId,
                            folio = snapshot.folio,
                            addedAtMillis = snapshot.createdAtMillis,
                        )
                    orderHistoryStore.record(verified, ref)
                    _uiState.update { state ->
                        val others =
                            state.items.filterNot {
                                it.ref.orderId.equals(snapshot.orderId, ignoreCase = true)
                            }
                        state.copy(
                            lookupInput = "",
                            lookupBusy = false,
                            lookupError = null,
                            items =
                                (listOf(OrdersListItem(ref = ref, snapshot = snapshot)) + others)
                                    .sortedByDescending { it.ref.addedAtMillis },
                            openedOrderId = snapshot.orderId,
                        )
                    }
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            lookupBusy = false,
                            lookupError =
                                (error as? OrdersFailure)?.reason
                                    ?: OrdersFailureReason.UNAVAILABLE,
                        )
                    }
                },
            )
        }
    }

    fun consumeOpenedOrder() {
        _uiState.update { it.copy(openedOrderId = null) }
    }

    private fun reset() {
        generation++
        loadJob?.cancel()
        lookupJob?.cancel()
        _uiState.value = OrdersListUiState()
    }

    private fun currentOwner(): String? =
        (auth.sessionState.value as? SessionState.Authenticated)?.identity?.userId?.lowercase()

    private fun isCurrent(epoch: Long, verified: String): Boolean =
        generation == epoch && owner == verified && currentOwner() == verified
}
