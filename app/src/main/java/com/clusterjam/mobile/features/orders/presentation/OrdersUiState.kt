package com.clusterjam.mobile.features.orders.presentation

import com.clusterjam.mobile.features.orders.domain.*

enum class OrderDetailNotice {
    CANCELLATION_REQUESTED,
    VERSION_REFRESHED,
}

data class OrderDetailUiState(
    val orderId: String? = null,
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val canceling: Boolean = false,
    val stockUnavailableNotice: Boolean = false,
    val order: OrderSnapshot? = null,
    val error: OrdersFailureReason? = null,
    val notice: OrderDetailNotice? = null,
    val previewDialogLineId: String? = null,
    val loadingPreviews: Boolean = false,
    val linePreviews: OrderLinePreviews? = null,
    val previewError: OrdersFailureReason? = null,
)

data class OrdersListUiState(
    val loading: Boolean = false,
    val refreshing: Boolean = false,
    val loadingMore: Boolean = false,
    val selectedStatus: OrderStatus? = null,
    val orders: List<OrderSummary> = emptyList(),
    val page: Int = 0,
    val total: Long = 0L,
    val hasMore: Boolean = false,
    val error: OrdersFailureReason? = null,
)
