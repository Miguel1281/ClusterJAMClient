package com.clusterjam.mobile.app.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.navigation.NavHostController
import com.clusterjam.mobile.features.orders.domain.OrderSnapshot
import com.clusterjam.mobile.features.orders.domain.OrderStatus
import com.clusterjam.mobile.features.orders.presentation.CartViewModel

@Composable
internal fun CheckoutPaymentEffect(
    orderId: String,
    order: OrderSnapshot?,
    requested: Boolean,
    onPaymentUnavailable: () -> Unit = {},
    onPay: (String) -> Unit,
) {
    val openPayment by rememberUpdatedState(onPay)
    val stopPayment by rememberUpdatedState(onPaymentUnavailable)
    val matchingOrder = order?.takeIf { it.orderId == orderId }
    val paymentUnavailable =
        matchingOrder?.let {
            it.status == OrderStatus.CANCELADO || it.isCompensating || it.cancellationReason != null
        } == true
    val paymentId = order?.takeIf { it.orderId == orderId && it.canPay }?.paymentId
    LaunchedEffect(requested, paymentId, paymentUnavailable) {
        if (requested && paymentUnavailable) stopPayment()
        else if (requested && paymentId != null) openPayment(paymentId)
    }
}

/**
 * Triggers a one-shot background load of the customer's active cart once onboarding is complete so
 * the bottom-bar cart badge reflects persisted items before visiting [Routes.CART].
 */
@Composable
internal fun CartBadgePreloadEffect(
    cartViewModel: CartViewModel?,
    userId: String?,
    completed: Boolean,
) {
    LaunchedEffect(cartViewModel, userId, completed) {
        if (cartViewModel != null) {
            cartViewModel.preloadIfNeeded(completed)
        }
    }
}

/**
 * Navigates between top-level bottom-bar tabs without accumulating repeated tab entries in the back
 * stack.
 *
 * When [catalogEnabled] is true and [Routes.CATALOG] is already in the back stack, switching to
 * Cart, Orders, or Profile pops back to [Routes.CATALOG] (keeping it as the root so system Back
 * returns to Catalog once). Otherwise, the target tab replaces the root cleanly.
 */
internal fun NavHostController.navigateTopLevelTab(
    targetRoute: String,
    catalogEnabled: Boolean,
) {
    if (targetRoute != Routes.PROFILE && !catalogEnabled) return
    if (currentBackStackEntry?.destination?.route == targetRoute) return
    if (targetRoute == Routes.CATALOG) {
        replaceRoot(Routes.CATALOG)
        return
    }
    val hasCatalogRoot =
        catalogEnabled && runCatching { getBackStackEntry(Routes.CATALOG) }.isSuccess
    if (hasCatalogRoot) {
        navigate(targetRoute) {
            popUpTo(Routes.CATALOG) { inclusive = false }
            launchSingleTop = true
        }
    } else {
        replaceRoot(targetRoute)
    }
}

internal fun NavHostController.replaceRoot(route: String) {
    navigate(route) {
        popUpTo(graph.id) { inclusive = true }
        launchSingleTop = true
    }
}

/**
 * Exits [Routes.PAYMENT] by returning to the preceding [Routes.ORDER_DETAIL] when present, or
 * falling back to [Routes.ORDERS] (when onboarding is complete) / [Routes.PROFILE_GATE] after
 * process recreation.
 */
internal fun NavHostController.exitPayment(
    catalogEnabled: Boolean,
    returnToOrder: Boolean = true,
) {
    if (returnToOrder && popBackStack()) return
    replaceRoot(resolvePaymentFallbackRoute(catalogEnabled))
}

internal fun resolvePaymentFallbackRoute(catalogEnabled: Boolean): String =
    if (catalogEnabled) Routes.ORDERS else Routes.PROFILE_GATE
