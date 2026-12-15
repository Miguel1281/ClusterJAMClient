package com.clusterjam.mobile.app.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.clusterjam.mobile.ClusterJamApplication
import com.clusterjam.mobile.R
import com.clusterjam.mobile.app.di.ViewModelFactories
import com.clusterjam.mobile.core.ui.components.BottomFeedbackHost
import com.clusterjam.mobile.core.ui.components.FeedbackTone
import com.clusterjam.mobile.core.ui.components.TransientFeedback
import com.clusterjam.mobile.features.auth.domain.model.VerifiedIdentity
import com.clusterjam.mobile.features.auth.presentation.login.LoginScreen
import com.clusterjam.mobile.features.auth.presentation.login.LoginViewModel
import com.clusterjam.mobile.features.auth.presentation.recovery.PasswordRecoveryScreen
import com.clusterjam.mobile.features.auth.presentation.recovery.PasswordRecoveryStep
import com.clusterjam.mobile.features.auth.presentation.recovery.PasswordRecoveryViewModel
import com.clusterjam.mobile.features.auth.presentation.registration.EmailConfirmationScreen
import com.clusterjam.mobile.features.auth.presentation.registration.RegisterScreen
import com.clusterjam.mobile.features.auth.presentation.registration.RegistrationStep
import com.clusterjam.mobile.features.auth.presentation.registration.RegistrationViewModel
import com.clusterjam.mobile.features.catalog.presentation.CatalogScreen
import com.clusterjam.mobile.features.catalog.presentation.detail.ProductDetailScreen
import com.clusterjam.mobile.features.catalog.presentation.detail.ProductDetailViewModel
import com.clusterjam.mobile.features.catalog.presentation.list.CatalogListUiState
import com.clusterjam.mobile.features.catalog.presentation.list.CatalogListViewModel
import com.clusterjam.mobile.features.orders.presentation.CartRoute
import com.clusterjam.mobile.features.orders.presentation.CartUiState
import com.clusterjam.mobile.features.orders.presentation.CartViewModel
import com.clusterjam.mobile.features.orders.presentation.OrderDetailRoute
import com.clusterjam.mobile.features.orders.presentation.OrderDetailViewModel
import com.clusterjam.mobile.features.orders.presentation.OrdersListRoute
import com.clusterjam.mobile.features.orders.presentation.OrdersListViewModel
import com.clusterjam.mobile.features.payments.presentation.PaymentRoute
import com.clusterjam.mobile.features.payments.presentation.PaymentViewModel
import com.clusterjam.mobile.features.personalization.presentation.PersonalizationRoute
import com.clusterjam.mobile.features.personalization.presentation.PersonalizationViewModel
import com.clusterjam.mobile.features.profile.domain.model.OnboardingStatus
import com.clusterjam.mobile.features.profile.presentation.ProfileFormMode
import com.clusterjam.mobile.features.profile.presentation.ProfileFormScreen
import com.clusterjam.mobile.features.profile.presentation.ProfileFormUiState
import com.clusterjam.mobile.features.profile.presentation.ProfileFormViewModel
import com.clusterjam.mobile.features.profile.presentation.ProfileGateScreen
import com.clusterjam.mobile.features.profile.presentation.ProfileLoadStatus
import com.clusterjam.mobile.features.profile.presentation.ProfileScreen
import com.clusterjam.mobile.features.profile.presentation.ProfileUiState
import com.clusterjam.mobile.features.profile.presentation.ProfileViewModel
import com.clusterjam.mobile.features.profile.presentation.addresses.AddressFormScreen
import com.clusterjam.mobile.features.profile.presentation.addresses.AddressListScreen
import com.clusterjam.mobile.features.profile.presentation.addresses.AddressStage
import com.clusterjam.mobile.features.profile.presentation.addresses.AddressUiState
import com.clusterjam.mobile.features.profile.presentation.addresses.AddressViewModel
import com.stripe.android.paymentsheet.PaymentSheet

private const val PAY_AFTER_CHECKOUT = "cart.payAfterCheckout"
private const val OPEN_PAYMENT_WHEN_READY = "order.openPaymentWhenReady"

@Composable
fun AppNavHost(
    identity: VerifiedIdentity?,
    recoveryViewModel: PasswordRecoveryViewModel,
    loginViewModel: LoginViewModel,
    registrationViewModel: RegistrationViewModel,
    isSessionBusy: Boolean,
    onLogout: () -> Unit,
    onRefreshIdentity: () -> Unit,
    paymentViewModel: PaymentViewModel? = null,
    paymentSheet: PaymentSheet? = null,
    personalizationViewModel: PersonalizationViewModel? = null,
    onPickDesignPhoto: () -> Unit = {},
) {
    val recoveryState by recoveryViewModel.uiState.collectAsStateWithLifecycle()
    val loginState by loginViewModel.uiState.collectAsStateWithLifecycle()
    val registrationState by registrationViewModel.uiState.collectAsStateWithLifecycle()
    val container =
        if (identity != null) {
            (LocalContext.current.applicationContext as ClusterJamApplication).container
        } else null
    val factory =
        if (container != null) {
            remember(container) {
                ViewModelFactories(
                    repository = container.authRepository,
                    profileRepository = container.profileRepository,
                    catalogRepository = container.catalogRepository,
                    paymentRepository = container.paymentRepository,
                    onClearImageCache = { container.imageLoader.memoryCache?.clear() },
                    personalizationRepository = container.personalizationRepository,
                    ordersRepository = container.ordersRepository,
                    orderUpdatesClient = container.orderUpdatesClient,
                )
            }
        } else null
    // Like Auth's form ViewModels, these survive Activity/navigation-graph recreation.
    val profileViewModel: ProfileViewModel? =
        if (factory != null) viewModel(factory = factory) else null
    val formViewModel: ProfileFormViewModel? =
        if (factory != null) viewModel(factory = factory) else null
    val addressViewModel: AddressViewModel? =
        if (factory != null) viewModel(factory = factory) else null
    val catalogListViewModel: CatalogListViewModel? =
        if (factory != null) viewModel(factory = factory) else null
    val cartViewModel: CartViewModel? = if (factory != null) viewModel(factory = factory) else null
    val ordersListViewModel: OrdersListViewModel? =
        if (factory != null) viewModel(factory = factory) else null
    val addressState =
        addressViewModel?.uiState?.collectAsStateWithLifecycle()?.value ?: AddressUiState()
    val profileState =
        profileViewModel?.uiState?.collectAsStateWithLifecycle()?.value ?: ProfileUiState()
    val formState =
        formViewModel?.uiState?.collectAsStateWithLifecycle()?.value ?: ProfileFormUiState()
    val catalogState =
        catalogListViewModel?.uiState?.collectAsStateWithLifecycle()?.value ?: CatalogListUiState()
    val cartState = cartViewModel?.uiState?.collectAsStateWithLifecycle()?.value ?: CartUiState()
    LaunchedEffect(formState.snapshot?.revision, formState.isBusy, formState.needsReload) {
        if (!formState.isBusy && !formState.needsReload) {
            formState.snapshot?.let { profileViewModel?.acceptServerProfile(it) }
        }
    }
    if (profileViewModel != null)
        ProfileLifecycle(profileViewModel::onVisible, profileViewModel::onHidden)
    val profileReady =
        profileState.status == ProfileLoadStatus.READY && profileState.snapshot != null
    val completed =
        profileReady &&
            profileState.snapshot?.profile?.onboardingStatus == OnboardingStatus.COMPLETED
    CartBadgePreloadEffect(cartViewModel, identity?.userId, completed = identity != null)
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    var profileSaveNotice by remember { mutableStateOf<Int?>(null) }
    if (
        addressViewModel != null &&
            profileReady &&
            backStackEntry?.destination?.route in setOf(Routes.ADDRESSES, Routes.ADDRESS_FORM)
    ) {
        ProfileLifecycle(addressViewModel::onVisible, addressViewModel::onHidden)
    }
    if (catalogListViewModel != null && backStackEntry?.destination?.route == Routes.CATALOG) {
        ProfileLifecycle(catalogListViewModel::onVisible, catalogListViewModel::onHidden)
    }
    val startDestination = remember {
        when {
            identity != null ->
                paymentViewModel?.resumablePaymentId(identity.userId)?.let(Routes::payment)
                    ?: if (personalizationViewModel?.resumable(identity.userId) == true)
                        Routes.PERSONALIZATION
                    else if (formState.isOpen || addressState.stage != AddressStage.LIST)
                        Routes.PROFILE_GATE
                    else Routes.CATALOG
            registrationState.step == RegistrationStep.WAITING_CODE -> Routes.EMAIL_CONFIRMATION
            else -> Routes.LOGIN
        }
    }

    fun showRoot(route: String) = navController.replaceRoot(route)
    fun returnToProfile() {
        if (
            navController.previousBackStackEntry?.destination?.route == Routes.PROFILE &&
                navController.popBackStack()
        )
            return
        navController.navigateTopLevelTab(Routes.PROFILE, completed)
    }
    fun openForm(mode: ProfileFormMode) {
        formViewModel?.begin(mode)
        navController.navigate(
            if (mode == ProfileFormMode.ONBOARDING) Routes.ONBOARDING else Routes.EDIT_PROFILE,
        ) {
            launchSingleTop = true
        }
    }
    LaunchedEffect(
        backStackEntry?.destination?.route,
        profileState.snapshot?.revision,
        formState.isOpen,
        formState.saved,
        formState.isBusy,
        addressState.stage,
        addressState.isWriting,
    ) {
        if (identity != null && profileReady) {
            val route = backStackEntry?.destination?.route
            if (route == Routes.EDIT_PROFILE && formState.saved && !formState.isBusy) {
                formState.snapshot?.let { profileViewModel?.acceptServerProfile(it) }
                formViewModel?.close()
                returnToProfile()
                profileSaveNotice = R.string.profile_edit_saved
            } else if (route == Routes.PROFILE_GATE) {
                when {
                    addressState.stage != AddressStage.LIST -> showRoot(Routes.ADDRESS_FORM)
                    formState.isOpen &&
                        (formState.dirty ||
                            !completed ||
                            formState.mode == ProfileFormMode.EDIT) -> {
                        val mode =
                            if (completed) ProfileFormMode.EDIT else ProfileFormMode.ONBOARDING
                        formViewModel?.resumeMode(mode)
                        showRoot(
                            if (mode == ProfileFormMode.EDIT) Routes.EDIT_PROFILE
                            else Routes.ONBOARDING,
                        )
                    }
                    else -> {
                        formViewModel?.close()
                        showRoot(Routes.CATALOG)
                    }
                }
            } else if (route == Routes.ADDRESSES && addressState.stage != AddressStage.LIST) {
                navController.navigate(Routes.ADDRESS_FORM) { launchSingleTop = true }
            } else if (
                route == Routes.ADDRESS_FORM &&
                    addressState.stage == AddressStage.LIST &&
                    !addressState.isWriting
            ) {
                showRoot(Routes.ADDRESSES)
            } else if (
                route == Routes.ONBOARDING && completed && !formState.saved && !formState.isBusy
            ) {
                if (formState.isOpen && formState.dirty) {
                    formViewModel?.resumeMode(ProfileFormMode.EDIT)
                    showRoot(Routes.EDIT_PROFILE)
                } else {
                    formViewModel?.close()
                    showRoot(Routes.CATALOG)
                }
            } else if (
                route == Routes.EDIT_PROFILE &&
                    !completed &&
                    formState.isOpen &&
                    !formState.saved &&
                    !formState.isBusy
            ) {
                formViewModel?.resumeMode(ProfileFormMode.ONBOARDING)
                showRoot(Routes.ONBOARDING)
            } else if (
                route in setOf(Routes.ONBOARDING, Routes.EDIT_PROFILE) &&
                    !formState.isOpen &&
                    !formState.saved
            ) {
                showRoot(Routes.PROFILE)
            }
        }
    }

    fun returnToLogin() {
        navController.navigate(Routes.LOGIN) {
            popUpTo(navController.graph.id) { inclusive = true }
            launchSingleTop = true
        }
    }
    fun leaveRegistration() {
        if (registrationState.isBusy) return
        registrationViewModel.cancel()
        returnToLogin()
    }

    LaunchedEffect(recoveryState.step, backStackEntry?.destination?.route) {
        if (
            identity == null &&
                recoveryState.step == PasswordRecoveryStep.COMPLETED &&
                backStackEntry?.destination?.route == Routes.RECOVERY
        ) {
            returnToLogin()
        }
    }
    LaunchedEffect(registrationState.step, backStackEntry?.destination?.route) {
        if (identity == null) {
            val route = backStackEntry?.destination?.route
            if (
                registrationState.step == RegistrationStep.WAITING_CODE && route == Routes.REGISTER
            ) {
                navController.navigate(Routes.EMAIL_CONFIRMATION) {
                    popUpTo(Routes.REGISTER) { inclusive = true }
                    launchSingleTop = true
                }
            } else if (
                registrationState.step == RegistrationStep.COMPLETED &&
                    route in setOf(Routes.REGISTER, Routes.EMAIL_CONFIRMATION)
            ) {
                returnToLogin()
            }
        }
    }
    BackHandler(
        enabled = recoveryState.isBusy || loginState.isLoading || registrationState.isBusy,
    ) {}
    TransientFeedback(
        profileSaveNotice?.let { stringResource(it) },
        tone = FeedbackTone.Success,
        onFinished = { profileSaveNotice = null },
    )
    MainScaffold(
        currentRoute = backStackEntry?.destination?.route,
        catalogEnabled = true,
        onNavigateToCatalog = { navController.navigateTopLevelTab(Routes.CATALOG, true) },
        onNavigateToProfile = { navController.navigateTopLevelTab(Routes.PROFILE, true) },
        onNavigateToCart = { navController.navigateTopLevelTab(Routes.CART, true) },
        onNavigateToOrders = { navController.navigateTopLevelTab(Routes.ORDERS, true) },
        cartBadgeCount = cartState.cartBadgeCount,
        snackbarHost = { BottomFeedbackHost() },
        profileIncomplete =
            profileState.status == ProfileLoadStatus.PROVISIONING || (profileReady && !completed),
    ) { paddingValues ->
        NavHost(
            navController = navController,
            startDestination = startDestination,
            modifier = Modifier.padding(paddingValues).consumeWindowInsets(paddingValues),
        ) {
            if (identity == null) {
                composable(Routes.LOGIN) {
                    LoginScreen(
                        onNavigateToRegister = {
                            registrationViewModel.startRegistration(loginState.email)
                            navController.navigate(Routes.REGISTER)
                        },
                        onLoginClick = {
                            registrationViewModel.clearNotice()
                            if (recoveryState.step == PasswordRecoveryStep.COMPLETED)
                                recoveryViewModel.dismissCompletion()
                            loginViewModel.login()
                        },
                        onEmailConfirmationClick = {
                            loginState.emailAwaitingConfirmation?.let { email ->
                                registrationViewModel.beginConfirmation(email)
                                loginViewModel.clearError()
                                navController.navigate(Routes.EMAIL_CONFIRMATION) {
                                    launchSingleTop = true
                                }
                            }
                        },
                        notice =
                            registrationState.notice.takeIf {
                                registrationState.step == RegistrationStep.COMPLETED
                            },
                        onForgotPasswordClick = {
                            loginViewModel.clearError()
                            registrationViewModel.clearNotice()
                            recoveryViewModel.begin(loginState.email)
                            navController.navigate(Routes.RECOVERY)
                        },
                        state = loginState,
                        onEmailChange = loginViewModel::changeEmail,
                        onPasswordChange = loginViewModel::changePassword,
                    )
                }
                composable(Routes.REGISTER) {
                    BackHandler { leaveRegistration() }
                    RegisterScreen(
                        onNavigateToLogin = ::leaveRegistration,
                        onRegisterClick = registrationViewModel::register,
                        isLoading = registrationState.isBusy,
                        error = registrationState.error,
                        email = registrationState.email,
                        onEmailChange = registrationViewModel::changeEmail,
                        retryAtMillis = registrationState.retryAtMillis,
                    )
                }
                composable(Routes.EMAIL_CONFIRMATION) {
                    BackHandler { leaveRegistration() }
                    EmailConfirmationScreen(
                        state = registrationState,
                        onCodeChange = registrationViewModel::changeCode,
                        onConfirm = registrationViewModel::confirmEmail,
                        onResend = registrationViewModel::resendCode,
                        onBackToLogin = ::leaveRegistration,
                    )
                }
            }
            composable(Routes.RECOVERY) {
                DisposableEffect(recoveryViewModel) {
                    onDispose { recoveryViewModel.clearSensitiveFields() }
                }
                LaunchedEffect(identity) {
                    if (identity != null) recoveryViewModel.beginPasswordChange()
                }
                fun leaveRecovery() {
                    if (recoveryState.isBusy) return
                    recoveryViewModel.leave()
                    if (!navController.popBackStack()) {
                        navController.navigate(
                            if (identity == null) Routes.LOGIN else Routes.PROFILE,
                        ) {
                            popUpTo(navController.graph.id) { inclusive = true }
                            launchSingleTop = true
                        }
                    }
                }
                BackHandler { leaveRecovery() }
                if (
                    identity == null ||
                        (recoveryState.isPasswordChange && recoveryState.email == identity.email)
                ) {
                    PasswordRecoveryScreen(
                        state = recoveryState,
                        onEmailChange = recoveryViewModel::changeEmail,
                        onCodeChange = recoveryViewModel::changeCode,
                        onPasswordChange = recoveryViewModel::changePassword,
                        onConfirmationChange = recoveryViewModel::changeConfirmation,
                        onRequestCode = recoveryViewModel::requestCode,
                        onRecoverPassword = recoveryViewModel::recoverPassword,
                        onChangeEmail = recoveryViewModel::useAnotherEmail,
                        onBack = ::leaveRecovery,
                    )
                }
            }
            if (identity != null) {
                composable(Routes.PROFILE_GATE) {
                    ProfileGateScreen(
                        profileState,
                        { profileViewModel?.refresh() },
                        onLogout,
                        onRefreshIdentity,
                    )
                }
                composable(Routes.CATALOG) {
                    if (catalogListViewModel != null) {
                        CatalogScreen(
                            state = catalogState,
                            imageLoader = container?.imageLoader,
                            onResolvePhotoLinks = catalogListViewModel::resolvePhotoLinks,
                            onSearchQueryChange = catalogListViewModel::onSearchQueryChange,
                            onSearchSubmit = catalogListViewModel::submitSearch,
                            onClearSearch = catalogListViewModel::clearSearch,
                            onTypeSelected = catalogListViewModel::selectType,
                            onApplyAdvancedFilters = catalogListViewModel::applyAdvancedFilters,
                            onClearAllFilters = catalogListViewModel::clearAllFilters,
                            onRefresh = catalogListViewModel::refresh,
                            onLoadMore = catalogListViewModel::loadNextPage,
                            onProductClick = { productId ->
                                navController.navigate(Routes.catalogDetail(productId)) {
                                    launchSingleTop = true
                                }
                            },
                        )
                    } else {
                        ProfileGateScreen(
                            profileState,
                            { profileViewModel?.refresh() },
                            onLogout,
                            onRefreshIdentity,
                        )
                    }
                }
                composable(
                    route = Routes.CATALOG_DETAIL,
                    arguments = listOf(navArgument("productId") { type = NavType.StringType }),
                ) { entry ->
                    val productId = entry.arguments?.getString("productId").orEmpty()
                    if (factory != null) {
                        val detailViewModel: ProductDetailViewModel = viewModel(factory = factory)
                        val detailState by detailViewModel.uiState.collectAsStateWithLifecycle()
                        LaunchedEffect(productId) {
                            if (productId.isNotBlank()) detailViewModel.load(productId)
                        }
                        ProductDetailScreen(
                            state = detailState,
                            imageLoader = container?.imageLoader,
                            onResolvePhotoLinks = detailViewModel::resolvePhotoLinks,
                            onPersonalize =
                                if (personalizationViewModel != null)
                                    ({
                                        detailState.selectedVariant?.let { variant ->
                                            personalizationViewModel.beginNew(
                                                variant.productId,
                                                variant.id,
                                                variant.sizeId,
                                            )
                                            navController.navigate(Routes.PERSONALIZATION) {
                                                launchSingleTop = true
                                            }
                                        }
                                    })
                                else null,
                            onSelectColor = detailViewModel::selectColor,
                            onSelectSize = detailViewModel::selectSize,
                            onSelectSide = detailViewModel::selectSide,
                            onLoadMoreVariants = detailViewModel::loadMoreVariants,
                            onRetry = detailViewModel::retry,
                            onBack = {
                                if (!navController.popBackStack()) showRoot(Routes.CATALOG)
                            },
                        )
                    } else {
                        ProfileGateScreen(
                            profileState,
                            { profileViewModel?.refresh() },
                            onLogout,
                            onRefreshIdentity,
                        )
                    }
                }
                composable(Routes.CART) { entry ->
                    if (cartViewModel != null && container != null) {
                        CartRoute(
                            viewModel = cartViewModel,
                            imageLoader = container.personalizationImageLoader,
                            onExploreCatalog = { showRoot(Routes.CATALOG) },
                            onManageAddresses = {
                                navController.navigate(Routes.ADDRESSES) { launchSingleTop = true }
                            },
                            onCompleteProfile = {
                                openForm(
                                    if (completed) ProfileFormMode.EDIT
                                    else ProfileFormMode.ONBOARDING,
                                )
                            },
                            onCheckoutAccepted = { orderId ->
                                val payAfterCheckout =
                                    entry.savedStateHandle.remove<Boolean>(PAY_AFTER_CHECKOUT) ==
                                        true
                                navController.navigate(Routes.orderDetail(orderId)) {
                                    launchSingleTop = true
                                }
                                navController.currentBackStackEntry
                                    ?.savedStateHandle
                                    ?.set(
                                        OPEN_PAYMENT_WHEN_READY,
                                        payAfterCheckout,
                                    )
                            },
                            profileCompleted = !profileReady || completed,
                        )
                    } else {
                        ProfileGateScreen(
                            profileState,
                            { profileViewModel?.refresh() },
                            onLogout,
                            onRefreshIdentity,
                        )
                    }
                }
                composable(Routes.ORDERS) {
                    if (ordersListViewModel != null) {
                        OrdersListRoute(
                            viewModel = ordersListViewModel,
                            onOpenOrder = { orderId ->
                                navController.navigate(Routes.orderDetail(orderId)) {
                                    launchSingleTop = true
                                }
                            },
                            onExploreCatalog = { showRoot(Routes.CATALOG) },
                        )
                    } else {
                        ProfileGateScreen(
                            profileState,
                            { profileViewModel?.refresh() },
                            onLogout,
                            onRefreshIdentity,
                        )
                    }
                }
                composable(
                    route = Routes.ORDER_DETAIL,
                    arguments = listOf(navArgument("orderId") { type = NavType.StringType }),
                ) { entry ->
                    val orderId = entry.arguments?.getString("orderId").orEmpty()
                    if (factory != null && container != null) {
                        val detailViewModel: OrderDetailViewModel = viewModel(factory = factory)
                        val detailState by detailViewModel.uiState.collectAsStateWithLifecycle()
                        val openPaymentWhenReady by
                            entry.savedStateHandle
                                .getStateFlow(OPEN_PAYMENT_WHEN_READY, false)
                                .collectAsStateWithLifecycle()
                        CheckoutPaymentEffect(
                            orderId,
                            detailState.order,
                            openPaymentWhenReady,
                            onPaymentUnavailable = {
                                entry.savedStateHandle[OPEN_PAYMENT_WHEN_READY] = false
                            },
                        ) { paymentId ->
                            entry.savedStateHandle[OPEN_PAYMENT_WHEN_READY] = false
                            navController.navigate(Routes.payment(paymentId)) {
                                launchSingleTop = true
                            }
                        }
                        OrderDetailRoute(
                            orderId = orderId,
                            viewModel = detailViewModel,
                            imageLoader = container.personalizationImageLoader,
                            onBack = {
                                if (!navController.popBackStack()) showRoot(Routes.ORDERS)
                            },
                            onPay = { paymentId ->
                                entry.savedStateHandle[OPEN_PAYMENT_WHEN_READY] = false
                                navController.navigate(Routes.payment(paymentId)) {
                                    launchSingleTop = true
                                }
                            },
                        )
                    } else {
                        ProfileGateScreen(
                            profileState,
                            { profileViewModel?.refresh() },
                            onLogout,
                            onRefreshIdentity,
                        )
                    }
                }
                composable(
                    Routes.PAYMENT,
                    arguments = listOf(navArgument("paymentId") { type = NavType.StringType }),
                ) { entry ->
                    if (factory != null) {
                        val model: PaymentViewModel =
                            paymentViewModel ?: viewModel(factory = factory)
                        PaymentRoute(
                            entry.arguments?.getString("paymentId").orEmpty(),
                            model,
                            paymentSheet,
                            onBack = {
                                model.close()
                                navController.exitPayment(catalogEnabled = true)
                            },
                            onDone = {
                                model.close()
                                showRoot(Routes.ORDERS)
                            },
                        )
                    } else
                        ProfileGateScreen(
                            profileState,
                            { profileViewModel?.refresh() },
                            onLogout,
                            onRefreshIdentity,
                        )
                }
                composable(Routes.PERSONALIZATION) {
                    if (personalizationViewModel != null && container != null)
                        PersonalizationRoute(
                            personalizationViewModel,
                            container.personalizationImageLoader,
                            onBack = {
                                if (!navController.popBackStack()) showRoot(Routes.CATALOG)
                            },
                            onCatalog = { showRoot(Routes.CATALOG) },
                            onPickPhoto = onPickDesignPhoto,
                            onAddToCart =
                                if (cartViewModel != null) {
                                    { variantId, designId, quantity ->
                                        cartViewModel
                                            .addDesignToCart(variantId, designId, quantity)
                                            .map { Unit }
                                    }
                                } else null,
                            onOpenCart = {
                                navController.navigate(Routes.CART) { launchSingleTop = true }
                                navController.currentBackStackEntry
                                    ?.savedStateHandle
                                    ?.set(PAY_AFTER_CHECKOUT, false)
                            },
                            onPayNow =
                                if (cartViewModel != null) {
                                    { variantId, designId, quantity ->
                                        cartViewModel
                                            .addDesignToCart(
                                                variantId,
                                                designId,
                                                quantity,
                                                reuseExisting = true,
                                            )
                                            .map { Unit }
                                    }
                                } else null,
                            onOpenCheckout = {
                                cartViewModel?.requestQuote()
                                navController.navigate(Routes.CART) { launchSingleTop = true }
                                navController.currentBackStackEntry
                                    ?.savedStateHandle
                                    ?.set(PAY_AFTER_CHECKOUT, true)
                            },
                        )
                }
                composable(Routes.PROFILE) {
                    if (!profileReady)
                        ProfileGateScreen(
                            profileState,
                            { profileViewModel?.refresh() },
                            onLogout,
                            onRefreshIdentity,
                        )
                    else
                        ProfileScreen(
                            onLogoutClick = onLogout,
                            accessEmail = identity.email,
                            isLoading = recoveryState.isBusy || isSessionBusy,
                            onRecoverPasswordClick = {
                                loginViewModel.clearError()
                                registrationViewModel.clearNotice()
                                recoveryViewModel.beginPasswordChange()
                                navController.navigate(Routes.RECOVERY)
                            },
                            state = profileState,
                            onRefreshProfileClick = { profileViewModel?.refresh() },
                            onEditProfileClick = {
                                openForm(
                                    if (completed) ProfileFormMode.EDIT
                                    else ProfileFormMode.ONBOARDING,
                                )
                            },
                            onPersonalizationClick =
                                if (personalizationViewModel != null)
                                    ({
                                        personalizationViewModel.openLibrary()
                                        navController.navigate(Routes.PERSONALIZATION) {
                                            launchSingleTop = true
                                        }
                                    })
                                else null,
                            onManageAddressesClick = {
                                navController.navigate(Routes.ADDRESSES) { launchSingleTop = true }
                            },
                        )
                }
                for (route in listOf(Routes.ONBOARDING, Routes.EDIT_PROFILE)) {
                    composable(route) {
                        if (!profileReady)
                            ProfileGateScreen(
                                profileState,
                                { profileViewModel?.refresh() },
                                onLogout,
                                onRefreshIdentity,
                            )
                        else if (formViewModel != null) {
                            ProfileLifecycle(formViewModel::onVisible, formViewModel::onHidden)
                            fun leaveForm() {
                                if (formState.needsReload) profileViewModel?.refresh()
                                else
                                    formState.snapshot?.let {
                                        profileViewModel?.acceptServerProfile(it)
                                    }
                                formViewModel.close()
                                if (!navController.popBackStack()) returnToProfile()
                            }
                            ProfileFormScreen(
                                state = formState,
                                onNameChange = formViewModel::changeName,
                                onPhoneChange = formViewModel::changePhone,
                                onEmailChange = formViewModel::changeEmail,
                                onSave = formViewModel::save,
                                onReload = formViewModel::reload,
                                onKeepDraft = formViewModel::keepDraft,
                                onUseServer = formViewModel::useServerValues,
                                onBack = ::leaveForm,
                                onContinue = {
                                    val saved = formState.snapshot
                                    if (
                                        formState.saved &&
                                            saved?.profile?.onboardingStatus ==
                                                OnboardingStatus.COMPLETED
                                    ) {
                                        profileViewModel?.acceptServerProfile(saved)
                                        val previousRoute =
                                            navController.previousBackStackEntry?.destination?.route
                                        formViewModel.close()
                                        if (
                                            previousRoute in setOf(Routes.CART, Routes.PROFILE) &&
                                                navController.popBackStack()
                                        ) {
                                            // Returned cleanly to Cart or Profile after completion.
                                        } else {
                                            showRoot(Routes.CATALOG)
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
                composable(Routes.ADDRESSES) {
                    if (!profileReady)
                        ProfileGateScreen(
                            profileState,
                            { profileViewModel?.refresh() },
                            onLogout,
                            onRefreshIdentity,
                        )
                    else if (addressViewModel != null)
                        AddressListScreen(
                            addressState,
                            addressViewModel::beginCreate,
                            addressViewModel::beginEdit,
                            addressViewModel::makeDefault,
                            addressViewModel::prepareDelete,
                            addressViewModel::deleteConfirmed,
                            addressViewModel::cancelDelete,
                            addressViewModel::reload,
                            { if (!navController.popBackStack()) showRoot(Routes.PROFILE) },
                        )
                }
                composable(Routes.ADDRESS_FORM) {
                    if (!profileReady)
                        ProfileGateScreen(
                            profileState,
                            { profileViewModel?.refresh() },
                            onLogout,
                            onRefreshIdentity,
                        )
                    else if (addressViewModel != null)
                        AddressFormScreen(
                            addressState,
                            addressViewModel::change,
                            addressViewModel::changeDefault,
                            addressViewModel::save,
                            addressViewModel::reload,
                            addressViewModel::keepDraft,
                            addressViewModel::useServerValues,
                            addressViewModel::returnToList,
                            onSelectSettlement = addressViewModel::selectSettlement,
                            onNeighborhoodNotListed = addressViewModel::changeNeighborhoodNotListed,
                            onRetryPostal = addressViewModel::lookupPostalCode,
                        )
                }
            }
        }
    }
}

@Composable
private fun ProfileLifecycle(onStart: () -> Unit, onStop: () -> Unit) {
    val owner = LocalLifecycleOwner.current
    val start = rememberUpdatedState(onStart)
    val stop = rememberUpdatedState(onStop)
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> start.value()
                Lifecycle.Event.ON_STOP -> stop.value()
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) start.value()
        onDispose {
            owner.lifecycle.removeObserver(observer)
            stop.value()
        }
    }
}
