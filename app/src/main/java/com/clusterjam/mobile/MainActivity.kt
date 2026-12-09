package com.clusterjam.mobile

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import com.clusterjam.mobile.app.AppViewModel
import com.clusterjam.mobile.app.ClusterJamApp
import com.clusterjam.mobile.app.di.ViewModelFactories
import com.clusterjam.mobile.features.auth.presentation.login.LoginViewModel
import com.clusterjam.mobile.features.auth.presentation.recovery.PasswordRecoveryViewModel
import com.clusterjam.mobile.features.auth.presentation.registration.RegistrationViewModel
import com.clusterjam.mobile.features.payments.presentation.PaymentViewModel
import com.clusterjam.mobile.features.personalization.presentation.PersonalizationViewModel
import com.stripe.android.paymentsheet.PaymentSheet
import com.stripe.android.paymentsheet.PaymentSheetResult

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle =
                SystemBarStyle.light(
                    android.graphics.Color.TRANSPARENT,
                    android.graphics.Color.TRANSPARENT,
                ),
            navigationBarStyle =
                SystemBarStyle.light(
                    android.graphics.Color.TRANSPARENT,
                    android.graphics.Color.TRANSPARENT,
                ),
        )
        val container = (application as ClusterJamApplication).container
        val factory =
            ViewModelFactories(
                container.authRepository,
                paymentRepository = container.paymentRepository,
                personalizationRepository = container.personalizationRepository,
                personalizationImageReader = container.personalizationImageReader,
                onClearPersonalizationImages = {
                    container.personalizationImageLoader.memoryCache?.clear()
                },
            )
        val paymentViewModel = ViewModelProvider(this, factory)[PaymentViewModel::class.java]
        val personalizationViewModel =
            ViewModelProvider(this, factory)[PersonalizationViewModel::class.java]
        // Activity registration survives navigation removal during foreground session verification.
        val designPhotoPicker =
            registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
                personalizationViewModel.onPhotoPicked(uri?.toString())
            }
        // Register before STARTED, independently of authentication/navigation recomposition.
        val paymentSheet =
            if (BuildConfig.STRIPE_PUBLISHABLE_KEY.isNotEmpty())
                PaymentSheet.Builder { result ->
                        when (result) {
                            is PaymentSheetResult.Completed -> paymentViewModel.onSheetCompleted()
                            is PaymentSheetResult.Canceled -> paymentViewModel.onSheetCanceled()
                            is PaymentSheetResult.Failed -> paymentViewModel.onSheetFailed()
                        }
                    }
                    .build(this)
            else null
        setContent {
            val recoveryViewModel: PasswordRecoveryViewModel = viewModel(factory = factory)
            val appViewModel: AppViewModel = viewModel(factory = factory)
            val loginViewModel: LoginViewModel = viewModel(factory = factory)
            val registrationViewModel: RegistrationViewModel = viewModel(factory = factory)
            ClusterJamApp(
                appViewModel,
                recoveryViewModel,
                loginViewModel,
                registrationViewModel,
                paymentViewModel,
                paymentSheet,
                personalizationViewModel,
                onPickDesignPhoto = {
                    if (personalizationViewModel.beginPhotoPick())
                        designPhotoPicker.launch(
                            PickVisualMediaRequest(
                                ActivityResultContracts.PickVisualMedia.ImageOnly,
                            ),
                        )
                },
            )
        }
    }
}
