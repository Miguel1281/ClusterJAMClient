package com.clusterjam.mobile.features.orders.presentation

import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.ImageLoader

@Composable
fun CartRoute(
    viewModel: CartViewModel,
    imageLoader: ImageLoader,
    onExploreCatalog: () -> Unit,
    onManageAddresses: () -> Unit,
    onCompleteProfile: () -> Unit,
    onCheckoutAccepted: (String) -> Unit,
    profileCompleted: Boolean = true,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    DisposableEffect(viewModel, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> viewModel.onVisible()
                Lifecycle.Event.ON_STOP -> viewModel.onHidden()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) viewModel.onVisible()
        onDispose {
            lifecycle.removeObserver(observer)
            viewModel.onHidden()
        }
    }

    LaunchedEffect(state.completedCheckout?.orderId) {
        val receipt = state.completedCheckout ?: return@LaunchedEffect
        viewModel.consumeCompletedCheckout()
        onCheckoutAccepted(receipt.orderId)
    }

    CartScreen(
        state = state,
        actions =
            CartActions(
                refresh = viewModel::refresh,
                exploreCatalog = onExploreCatalog,
                updateQuantity = viewModel::updateItemQuantity,
                removeItem = viewModel::removeItem,
                selectDeliveryMode = viewModel::selectDeliveryMode,
                selectAddress = viewModel::selectAddress,
                manageAddresses = onManageAddresses,
                retryAddresses = viewModel::loadAddresses,
                requestQuote = viewModel::requestQuote,
                confirmCheckout = viewModel::confirmCheckout,
                completeProfile = onCompleteProfile,
            ),
        imageLoader = imageLoader,
        resolvePreviewUrl = { designId, previewId ->
            viewModel.resolveDesignPreview(designId, previewId).map { it.url }
        },
        profileCompleted = profileCompleted,
    )
}

@Composable
fun OrdersListRoute(
    viewModel: OrdersListViewModel,
    onOpenOrder: (String) -> Unit,
    onExploreCatalog: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    DisposableEffect(viewModel, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> viewModel.onVisible()
                Lifecycle.Event.ON_STOP -> viewModel.onHidden()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) viewModel.onVisible()
        onDispose {
            lifecycle.removeObserver(observer)
            viewModel.onHidden()
        }
    }

    OrdersListScreen(
        state = state,
        onRefresh = viewModel::refresh,
        onSelectStatus = viewModel::selectStatus,
        onLoadMore = viewModel::loadMore,
        onOpenOrder = onOpenOrder,
        onExploreCatalog = onExploreCatalog,
    )
}

@Composable
fun OrderDetailRoute(
    orderId: String,
    viewModel: OrderDetailViewModel,
    imageLoader: ImageLoader,
    onBack: () -> Unit,
    onPay: (String) -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    LaunchedEffect(orderId) { viewModel.load(orderId) }

    DisposableEffect(viewModel, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> viewModel.onVisible()
                Lifecycle.Event.ON_STOP -> viewModel.onHidden()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) viewModel.onVisible()
        onDispose {
            lifecycle.removeObserver(observer)
            viewModel.onHidden()
        }
    }

    OrderDetailScreen(
        state = state,
        imageLoader = imageLoader,
        onBack = onBack,
        onRefresh = viewModel::refresh,
        onPay = { paymentId ->
            val current = viewModel.uiState.value.order
            if (current?.canPay == true && current.paymentId == paymentId) onPay(paymentId)
        },
        onCancelOrder = viewModel::requestCancellation,
        onDismissStockUnavailable = viewModel::dismissStockUnavailableNotice,
        onOpenPreviews = viewModel::openLinePreviews,
        onClosePreviews = viewModel::closeLinePreviews,
        resolvePreviewDownload = { lineId, artifactId ->
            viewModel.resolvePreviewDownload(lineId, artifactId).map { it.downloadUrl }
        },
    )
}
