package com.clusterjam.mobile.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.clusterjam.mobile.R
import com.clusterjam.mobile.app.navigation.AppNavHost
import com.clusterjam.mobile.core.ui.components.BottomFeedbackHost
import com.clusterjam.mobile.core.ui.components.BrandHeader
import com.clusterjam.mobile.core.ui.components.FeedbackTone
import com.clusterjam.mobile.core.ui.components.ProvideFeedbackHost
import com.clusterjam.mobile.core.ui.components.TransientFeedback
import com.clusterjam.mobile.core.ui.theme.ClusterJAMClientTheme
import com.clusterjam.mobile.core.ui.theme.JamSpacing
import com.clusterjam.mobile.features.auth.domain.model.SessionState
import com.clusterjam.mobile.features.auth.presentation.AuthMessageMapper
import com.clusterjam.mobile.features.auth.presentation.login.LoginViewModel
import com.clusterjam.mobile.features.auth.presentation.recovery.PasswordRecoveryStep
import com.clusterjam.mobile.features.auth.presentation.recovery.PasswordRecoveryViewModel
import com.clusterjam.mobile.features.auth.presentation.registration.RegistrationViewModel
import com.clusterjam.mobile.features.payments.presentation.PaymentViewModel
import com.clusterjam.mobile.features.personalization.presentation.PersonalizationViewModel
import com.stripe.android.paymentsheet.PaymentSheet
import kotlinx.coroutines.delay

@Composable
fun ClusterJamApp(
    appViewModel: AppViewModel,
    recoveryViewModel: PasswordRecoveryViewModel,
    loginViewModel: LoginViewModel,
    registrationViewModel: RegistrationViewModel,
    paymentViewModel: PaymentViewModel? = null,
    paymentSheet: PaymentSheet? = null,
    personalizationViewModel: PersonalizationViewModel? = null,
    onPickDesignPhoto: () -> Unit = {},
) {
    val state by appViewModel.uiState.collectAsStateWithLifecycle()
    val recoveryState by recoveryViewModel.uiState.collectAsStateWithLifecycle()
    val navigationState = rememberSaveableStateHolder()
    var navigationOwner by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(state.session) {
        val owner =
            when (val session = state.session) {
                SessionState.Checking,
                is SessionState.RecoverableError -> return@LaunchedEffect
                is SessionState.Authenticated -> session.identity.userId
                SessionState.Unauthenticated -> "signed-out"
                is SessionState.AccessDenied -> null
            }
        if (navigationOwner != owner) {
            navigationOwner?.let(navigationState::removeState)
            navigationOwner = owner
        }
    }
    val lifecycleOwner = remember { ProcessLifecycleOwner.get() }
    DisposableEffect(lifecycleOwner, appViewModel) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> appViewModel.onForeground()
                Lifecycle.Event.ON_STOP -> appViewModel.onBackground()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    fun discardSession() {
        loginViewModel.clearError()
        appViewModel.discardSession()
    }
    ClusterJAMClientTheme {
        Surface(
            modifier =
                Modifier.fillMaxSize()
                    .windowInsetsPadding(
                        WindowInsets.systemBars.union(WindowInsets.displayCutout),
                    ),
            color = MaterialTheme.colorScheme.background,
        ) {
            ProvideFeedbackHost {
                Box(Modifier.fillMaxSize()) {
                    val cleanupPending =
                        recoveryState.step == PasswordRecoveryStep.COMPLETED &&
                            recoveryState.cleanupFailure != null
                    val recoveryNotice =
                        recoveryState.notice.takeIf {
                            recoveryState.step == PasswordRecoveryStep.COMPLETED
                        }
                    val context = LocalContext.current
                    Column(Modifier.fillMaxSize()) {
                        when (val session = state.session) {
                            SessionState.Checking -> {
                                BackHandler {}
                                SessionStatus {
                                    CircularProgressIndicator()
                                    Text(stringResource(R.string.auth_checking_session))
                                }
                            }
                            is SessionState.AccessDenied -> {
                                BackHandler(enabled = !state.isBusy, onBack = ::discardSession)
                                SessionStatus {
                                    Text(
                                        stringResource(R.string.auth_access_denied),
                                        style = MaterialTheme.typography.titleLarge,
                                    )
                                    Button(
                                        onClick = ::discardSession,
                                        enabled = !state.isBusy,
                                        modifier =
                                            Modifier.fillMaxWidth()
                                                .heightIn(min = JamSpacing.ButtonHeight),
                                    ) {
                                        Text(
                                            stringResource(
                                                if (cleanupPending)
                                                    R.string.auth_retry_local_cleanup
                                                else R.string.auth_use_another_account,
                                            ),
                                        )
                                    }
                                }
                            }
                            is SessionState.RecoverableError -> {
                                var remaining by
                                    remember(session.failure) {
                                        mutableLongStateOf(session.failure.retryAfterMillis ?: 0L)
                                    }
                                LaunchedEffect(session.failure) {
                                    val duration = remaining.coerceAtLeast(0)
                                    val start = System.currentTimeMillis()
                                    while (remaining > 0) {
                                        delay(minOf(remaining, 1000L))
                                        remaining =
                                            (duration - (System.currentTimeMillis() - start))
                                                .coerceAtLeast(
                                                    0,
                                                )
                                    }
                                }
                                BackHandler(enabled = !state.isBusy, onBack = ::discardSession)
                                SessionStatus {
                                    if (remaining > 0) {
                                        val seconds =
                                            remaining / 1000 + if (remaining % 1000 > 0) 1 else 0
                                        Text(
                                            pluralStringResource(
                                                R.plurals.auth_retry_after,
                                                seconds
                                                    .coerceAtMost(Int.MAX_VALUE.toLong())
                                                    .toInt(),
                                                seconds,
                                            ),
                                        )
                                    }
                                    Button(
                                        onClick = appViewModel::retryIdentity,
                                        enabled = !state.isBusy && remaining == 0L,
                                        modifier =
                                            Modifier.fillMaxWidth()
                                                .heightIn(min = JamSpacing.ButtonHeight),
                                    ) {
                                        Text(stringResource(R.string.auth_retry))
                                    }
                                    TextButton(
                                        onClick = ::discardSession,
                                        enabled = !state.isBusy,
                                    ) {
                                        Text(stringResource(R.string.auth_logout_device))
                                    }
                                }
                            }
                            SessionState.Unauthenticated,
                            is SessionState.Authenticated -> {
                                val identity = (session as? SessionState.Authenticated)?.identity
                                // Keep the back stack while verifying the same session on resume.
                                // Logout, denial and account changes discard the saved graph.
                                navigationState.SaveableStateProvider(
                                    identity?.userId ?: "signed-out",
                                ) {
                                    key(identity?.userId) {
                                        AppNavHost(
                                            identity = identity,
                                            recoveryViewModel = recoveryViewModel,
                                            loginViewModel = loginViewModel,
                                            registrationViewModel = registrationViewModel,
                                            isSessionBusy = state.isBusy,
                                            onLogout = {
                                                loginViewModel.clearError()
                                                appViewModel.logout()
                                            },
                                            onRefreshIdentity = appViewModel::refreshIdentity,
                                            paymentViewModel = paymentViewModel,
                                            paymentSheet = paymentSheet,
                                            personalizationViewModel = personalizationViewModel,
                                            onPickDesignPhoto = onPickDesignPhoto,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    val message =
                        when (val session = state.session) {
                            is SessionState.AccessDenied -> {
                                val completion = recoveryNotice?.let {
                                    stringResource(R.string.auth_password_updated_cleanup)
                                }
                                val errors =
                                    listOfNotNull(session.failure, session.cleanupFailure).map {
                                        AuthMessageMapper.failure(it).resolve(context)
                                    }
                                (listOfNotNull(completion) + errors).distinct().joinToString("\n")
                            }
                            is SessionState.RecoverableError ->
                                AuthMessageMapper.failure(session.failure).resolve(context)
                            else ->
                                recoveryNotice?.resolve(context) ?: state.notice?.resolve(context)
                        }
                    TransientFeedback(
                        message,
                        tone =
                            when {
                                state.session is SessionState.AccessDenied ||
                                    state.session is SessionState.RecoverableError ->
                                    FeedbackTone.Error
                                recoveryNotice != null ||
                                    state.notice?.resourceId == R.string.auth_logged_out ->
                                    FeedbackTone.Success
                                state.notice?.resourceId == R.string.auth_logged_out_locally ->
                                    FeedbackTone.Info
                                else -> FeedbackTone.Error
                            },
                        onFinished = {
                            if (recoveryNotice != null) recoveryViewModel.clearCompletionNotice()
                            else appViewModel.dismissNotice()
                        },
                    )
                    if (
                        state.session != SessionState.Unauthenticated &&
                            state.session !is SessionState.Authenticated
                    ) {
                        BottomFeedbackHost(Modifier.align(Alignment.BottomCenter))
                    }
                }
            }
        }
    }
}

@Composable
private fun SessionStatus(content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize().imePadding(), contentAlignment = Alignment.Center) {
        Column(
            modifier =
                Modifier.widthIn(max = JamSpacing.FormWidth)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
            horizontalAlignment = Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        ) {
            BrandHeader()
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}
