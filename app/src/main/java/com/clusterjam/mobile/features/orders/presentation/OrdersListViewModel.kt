package com.clusterjam.mobile.features.orders.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.clusterjam.mobile.features.auth.domain.model.SessionState
import com.clusterjam.mobile.features.auth.domain.repository.AuthRepository
import com.clusterjam.mobile.features.orders.domain.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class OrdersListViewModel(
    private val ordersRepository: OrdersRepository,
    private val auth: AuthRepository,
    private val pageSize: Int = DEFAULT_PAGE_SIZE,
) : ViewModel() {
    private val _uiState = MutableStateFlow(OrdersListUiState())
    val uiState = _uiState.asStateFlow()

    private var owner: String? = currentOwner()
    private var visible = false
    private var generation = 0L
    private var loadJob: Job? = null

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

    fun selectStatus(status: OrderStatus?) {
        if (_uiState.value.selectedStatus == status && _uiState.value.error == null) return
        _uiState.update {
            it.copy(
                selectedStatus = status,
                orders = emptyList(),
                page = 0,
                total = 0L,
                hasMore = false,
                error = null,
            )
        }
        refresh()
    }

    fun refresh() {
        val verified = currentOwner() ?: return
        owner = verified
        loadJob?.cancel()
        val epoch = ++generation
        val filter = _uiState.value.selectedStatus
        _uiState.update { state ->
            state.copy(
                loading = state.orders.isEmpty(),
                refreshing = state.orders.isNotEmpty(),
                loadingMore = false,
                error = null,
            )
        }
        loadJob = viewModelScope.launch {
            val result = loadVisiblePage(filter, 0)
            if (!isCurrent(epoch, verified)) return@launch
            result.fold(
                onSuccess = { page ->
                    _uiState.update {
                        it.copy(
                            loading = false,
                            refreshing = false,
                            loadingMore = false,
                            orders = page.orders,
                            page = page.page,
                            total = page.total,
                            hasMore = page.hasMore && page.orders.isNotEmpty(),
                            error = null,
                        )
                    }
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            loading = false,
                            refreshing = false,
                            loadingMore = false,
                            error =
                                (error as? OrdersFailure)?.reason
                                    ?: OrdersFailureReason.UNAVAILABLE,
                        )
                    }
                },
            )
        }
    }

    fun loadMore() {
        val state = _uiState.value
        val verified = currentOwner() ?: return
        if (state.loading || state.refreshing || state.loadingMore || !state.hasMore) return
        owner = verified
        loadJob?.cancel()
        val epoch = ++generation
        val nextPage = state.page + 1
        val filter = state.selectedStatus
        _uiState.update { it.copy(loadingMore = true, error = null) }
        loadJob = viewModelScope.launch {
            val result = loadVisiblePage(filter, nextPage)
            if (!isCurrent(epoch, verified)) return@launch
            result.fold(
                onSuccess = { page ->
                    _uiState.update { current ->
                        val merged = (current.orders + page.orders).distinctBy { it.orderId }
                        current.copy(
                            loadingMore = false,
                            orders = merged,
                            page = page.page,
                            total = page.total,
                            hasMore = page.hasMore && page.orders.isNotEmpty(),
                            error = null,
                        )
                    }
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            loadingMore = false,
                            error =
                                (error as? OrdersFailure)?.reason
                                    ?: OrdersFailureReason.UNAVAILABLE,
                        )
                    }
                },
            )
        }
    }

    private suspend fun loadVisiblePage(
        status: OrderStatus?,
        firstPage: Int,
    ): Result<OrderHistoryPage> {
        var nextPage = firstPage
        while (true) {
            val result =
                ordersRepository.listOrders(status = status, page = nextPage, size = pageSize)
            val page = result.getOrElse {
                return Result.failure(it)
            }
            val visibleOrders = page.orders.filterNot { it.stockUnavailable }
            if (visibleOrders.isNotEmpty() || !page.hasMore || page.orders.isEmpty()) {
                return Result.success(page.copy(orders = visibleOrders))
            }
            nextPage = page.page + 1
        }
    }

    private fun reset() {
        generation++
        loadJob?.cancel()
        _uiState.value = OrdersListUiState()
    }

    private fun currentOwner(): String? =
        (auth.sessionState.value as? SessionState.Authenticated)?.identity?.userId?.lowercase()

    private fun isCurrent(epoch: Long, verified: String): Boolean =
        generation == epoch && owner == verified && currentOwner() == verified

    companion object {
        private const val DEFAULT_PAGE_SIZE = 20
    }
}
