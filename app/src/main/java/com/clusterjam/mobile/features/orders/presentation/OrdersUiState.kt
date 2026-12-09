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
    val order: OrderSnapshot? = null,
    val error: OrdersFailureReason? = null,
    val notice: OrderDetailNotice? = null,
    val previewDialogLineId: String? = null,
    val loadingPreviews: Boolean = false,
    val linePreviews: OrderLinePreviews? = null,
    val previewError: OrdersFailureReason? = null,
)

data class OrdersListItem(
    val ref: TrackedOrderRef,
    val snapshot: OrderSnapshot? = null,
    val loadFailed: Boolean = false,
)

data class OrdersListUiState(
    val loading: Boolean = false,
    val refreshing: Boolean = false,
    val items: List<OrdersListItem> = emptyList(),
    val lookupInput: String = "",
    val lookupBusy: Boolean = false,
    val lookupError: OrdersFailureReason? = null,
    val openedOrderId: String? = null,
)
