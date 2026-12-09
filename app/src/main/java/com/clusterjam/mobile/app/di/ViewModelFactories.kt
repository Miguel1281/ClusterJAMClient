package com.clusterjam.mobile.app.di

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.CreationExtras
import com.clusterjam.mobile.app.AppViewModel
import com.clusterjam.mobile.features.auth.domain.repository.AuthRepository
import com.clusterjam.mobile.features.auth.presentation.login.LoginViewModel
import com.clusterjam.mobile.features.auth.presentation.recovery.PasswordRecoveryViewModel
import com.clusterjam.mobile.features.auth.presentation.registration.RegistrationViewModel
import com.clusterjam.mobile.features.catalog.domain.repository.CatalogRepository
import com.clusterjam.mobile.features.catalog.presentation.detail.ProductDetailViewModel
import com.clusterjam.mobile.features.catalog.presentation.list.CatalogListViewModel
import com.clusterjam.mobile.features.orders.domain.OrderHistoryStore
import com.clusterjam.mobile.features.orders.domain.OrderUpdatesClient
import com.clusterjam.mobile.features.orders.domain.OrdersRepository
import com.clusterjam.mobile.features.orders.presentation.CartViewModel
import com.clusterjam.mobile.features.orders.presentation.OrderDetailViewModel
import com.clusterjam.mobile.features.orders.presentation.OrdersListViewModel
import com.clusterjam.mobile.features.payments.domain.PaymentRepository
import com.clusterjam.mobile.features.payments.presentation.PaymentViewModel
import com.clusterjam.mobile.features.personalization.domain.*
import com.clusterjam.mobile.features.personalization.presentation.PersonalizationViewModel
import com.clusterjam.mobile.features.profile.domain.repository.ProfileRepository
import com.clusterjam.mobile.features.profile.presentation.ProfileFormViewModel
import com.clusterjam.mobile.features.profile.presentation.ProfileViewModel
import com.clusterjam.mobile.features.profile.presentation.addresses.AddressViewModel

class ViewModelFactories(
    private val repository: AuthRepository,
    private val profileRepository: ProfileRepository? = null,
    private val catalogRepository: CatalogRepository? = null,
    private val paymentRepository: PaymentRepository? = null,
    private val onClearImageCache: () -> Unit = {},
    private val personalizationRepository: PersonalizationRepository? = null,
    private val personalizationImageReader: PersonalizationImageReader? = null,
    private val onClearPersonalizationImages: () -> Unit = {},
    private val ordersRepository: OrdersRepository? = null,
    private val orderUpdatesClient: OrderUpdatesClient? = null,
    private val orderHistoryStore: OrderHistoryStore? = null,
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
        if (modelClass == CartViewModel::class.java) {
            @Suppress("UNCHECKED_CAST")
            return CartViewModel(
                requireNotNull(ordersRepository),
                requireNotNull(personalizationRepository),
                requireNotNull(profileRepository),
                requireNotNull(orderHistoryStore),
                repository,
                extras.createSavedStateHandle(),
            )
                as T
        }
        if (modelClass == OrderDetailViewModel::class.java) {
            @Suppress("UNCHECKED_CAST")
            return OrderDetailViewModel(
                requireNotNull(ordersRepository),
                requireNotNull(orderUpdatesClient),
                requireNotNull(orderHistoryStore),
                repository,
                extras.createSavedStateHandle(),
            )
                as T
        }
        if (modelClass == PersonalizationViewModel::class.java) {
            @Suppress("UNCHECKED_CAST")
            return PersonalizationViewModel(
                requireNotNull(personalizationRepository),
                repository,
                requireNotNull(personalizationImageReader),
                extras.createSavedStateHandle(),
                onClearPersonalizationImages,
            )
                as T
        }
        if (modelClass == PaymentViewModel::class.java) {
            @Suppress("UNCHECKED_CAST")
            return PaymentViewModel(
                requireNotNull(paymentRepository),
                repository,
                extras.createSavedStateHandle(),
            )
                as T
        }
        if (modelClass == AddressViewModel::class.java) {
            @Suppress("UNCHECKED_CAST")
            return AddressViewModel(
                requireNotNull(profileRepository),
                repository,
                extras.createSavedStateHandle(),
            )
                as T
        }
        if (modelClass == ProfileFormViewModel::class.java) {
            @Suppress("UNCHECKED_CAST")
            return ProfileFormViewModel(
                requireNotNull(profileRepository),
                repository,
                extras.createSavedStateHandle(),
            )
                as T
        }
        if (modelClass == PasswordRecoveryViewModel::class.java) {
            @Suppress("UNCHECKED_CAST")
            return PasswordRecoveryViewModel(repository, extras.createSavedStateHandle()) as T
        }
        if (modelClass == RegistrationViewModel::class.java) {
            @Suppress("UNCHECKED_CAST")
            return RegistrationViewModel(repository, extras.createSavedStateHandle()) as T
        }
        return create(modelClass)
    }

    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        val instance =
            when (modelClass) {
                AddressViewModel::class.java ->
                    AddressViewModel(
                        requireNotNull(profileRepository),
                        repository,
                        SavedStateHandle(),
                    )
                CartViewModel::class.java ->
                    CartViewModel(
                        requireNotNull(ordersRepository),
                        requireNotNull(personalizationRepository),
                        requireNotNull(profileRepository),
                        requireNotNull(orderHistoryStore),
                        repository,
                        SavedStateHandle(),
                    )
                OrdersListViewModel::class.java ->
                    OrdersListViewModel(
                        requireNotNull(ordersRepository),
                        requireNotNull(orderHistoryStore),
                        repository,
                    )
                OrderDetailViewModel::class.java ->
                    OrderDetailViewModel(
                        requireNotNull(ordersRepository),
                        requireNotNull(orderUpdatesClient),
                        requireNotNull(orderHistoryStore),
                        repository,
                        SavedStateHandle(),
                    )
                PersonalizationViewModel::class.java ->
                    PersonalizationViewModel(
                        requireNotNull(personalizationRepository),
                        repository,
                        requireNotNull(personalizationImageReader),
                        clearImageCache = onClearPersonalizationImages,
                    )
                PaymentViewModel::class.java ->
                    PaymentViewModel(requireNotNull(paymentRepository), repository)
                AppViewModel::class.java -> AppViewModel(repository)
                CatalogListViewModel::class.java ->
                    CatalogListViewModel(
                        requireNotNull(catalogRepository),
                        repository,
                        onClearImageCache,
                    )
                ProductDetailViewModel::class.java ->
                    ProductDetailViewModel(
                        requireNotNull(catalogRepository),
                        repository,
                    )
                ProfileViewModel::class.java ->
                    ProfileViewModel(requireNotNull(profileRepository), repository)
                ProfileFormViewModel::class.java ->
                    ProfileFormViewModel(
                        requireNotNull(profileRepository),
                        repository,
                        SavedStateHandle(),
                    )
                LoginViewModel::class.java -> LoginViewModel(repository)
                PasswordRecoveryViewModel::class.java -> PasswordRecoveryViewModel(repository)
                RegistrationViewModel::class.java ->
                    RegistrationViewModel(repository, SavedStateHandle())
                else -> throw IllegalArgumentException("Unknown ViewModel class")
            }
        @Suppress("UNCHECKED_CAST")
        return instance as T
    }
}
