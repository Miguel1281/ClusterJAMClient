package com.clusterjam.mobile.app.navigation

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.clusterjam.mobile.R

@Composable
fun MainScaffold(
    currentRoute: String?,
    onNavigateToCatalog: () -> Unit,
    onNavigateToProfile: () -> Unit,
    catalogEnabled: Boolean = true,
    onNavigateToCart: () -> Unit = {},
    onNavigateToOrders: () -> Unit = {},
    cartBadgeCount: Int = 0,
    snackbarHost: @Composable () -> Unit = {},
    profileIncomplete: Boolean = false,
    content: @Composable (PaddingValues) -> Unit,
) {
    val showBottomBar =
        currentRoute in setOf(Routes.CATALOG, Routes.CART, Routes.ORDERS, Routes.PROFILE)
    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = snackbarHost,
        bottomBar = {
            if (showBottomBar) {
                Column {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp,
                        windowInsets = WindowInsets(0, 0, 0, 0),
                    ) {
                        NavigationBarItem(
                            icon = {
                                Icon(
                                    painterResource(R.drawable.ic_catalog),
                                    contentDescription = null,
                                )
                            },
                            label = { Text(stringResource(R.string.nav_catalog)) },
                            selected = currentRoute == Routes.CATALOG,
                            onClick = onNavigateToCatalog,
                            enabled = catalogEnabled,
                            colors = navigationColors(),
                        )
                        NavigationBarItem(
                            icon = {
                                BadgedBox(
                                    badge = {
                                        if (cartBadgeCount > 0) {
                                            Badge {
                                                Text(
                                                    if (cartBadgeCount > 99) "99+"
                                                    else cartBadgeCount.toString(),
                                                )
                                            }
                                        }
                                    },
                                ) {
                                    Icon(
                                        painterResource(R.drawable.ic_cart),
                                        contentDescription = null,
                                    )
                                }
                            },
                            label = { Text(stringResource(R.string.nav_cart)) },
                            selected = currentRoute == Routes.CART,
                            onClick = onNavigateToCart,
                            enabled = catalogEnabled,
                            colors = navigationColors(),
                        )
                        NavigationBarItem(
                            icon = {
                                Icon(
                                    painterResource(R.drawable.ic_orders),
                                    contentDescription = null,
                                )
                            },
                            label = { Text(stringResource(R.string.nav_orders)) },
                            selected = currentRoute == Routes.ORDERS,
                            onClick = onNavigateToOrders,
                            enabled = catalogEnabled,
                            colors = navigationColors(),
                        )
                        NavigationBarItem(
                            icon = {
                                BadgedBox(
                                    badge = {
                                        if (profileIncomplete) {
                                            Badge()
                                        }
                                    },
                                ) {
                                    Icon(
                                        painterResource(R.drawable.ic_profile),
                                        contentDescription = null,
                                    )
                                }
                            },
                            label = { Text(stringResource(R.string.nav_profile)) },
                            selected = currentRoute == Routes.PROFILE,
                            onClick = onNavigateToProfile,
                            colors = navigationColors(),
                        )
                    }
                }
            }
        },
        content = content,
    )
}

@Composable
private fun navigationColors() =
    NavigationBarItemDefaults.colors(
        selectedIconColor = MaterialTheme.colorScheme.onPrimary,
        selectedTextColor = MaterialTheme.colorScheme.primary,
        indicatorColor = MaterialTheme.colorScheme.primary,
        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
    )
