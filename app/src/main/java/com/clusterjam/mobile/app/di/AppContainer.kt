package com.clusterjam.mobile.app.di

import android.content.Context
import coil.ImageLoader
import coil.request.CachePolicy
import com.clusterjam.mobile.BuildConfig
import com.clusterjam.mobile.core.network.HealthApiService
import com.clusterjam.mobile.core.network.NetworkModule
import com.clusterjam.mobile.core.network.SessionAccess
import com.clusterjam.mobile.core.network.createImageOkHttpClient
import com.clusterjam.mobile.features.auth.data.local.SecureStorage
import com.clusterjam.mobile.features.auth.data.local.SecureStorageImpl
import com.clusterjam.mobile.features.auth.data.remote.AuthApiService
import com.clusterjam.mobile.features.auth.data.repository.AuthRepositoryImpl
import com.clusterjam.mobile.features.auth.domain.repository.AuthRepository
import com.clusterjam.mobile.features.catalog.data.remote.CatalogApiService
import com.clusterjam.mobile.features.catalog.data.repository.CatalogRepositoryImpl
import com.clusterjam.mobile.features.catalog.domain.repository.CatalogRepository
import com.clusterjam.mobile.features.orders.data.OrderHistoryStoreImpl
import com.clusterjam.mobile.features.orders.data.OrderUpdatesWebSocketClient
import com.clusterjam.mobile.features.orders.data.OrdersApiService
import com.clusterjam.mobile.features.orders.data.OrdersRepositoryImpl
import com.clusterjam.mobile.features.orders.domain.OrderHistoryStore
import com.clusterjam.mobile.features.orders.domain.OrderUpdatesClient
import com.clusterjam.mobile.features.orders.domain.OrdersRepository
import com.clusterjam.mobile.features.payments.data.PaymentApiService
import com.clusterjam.mobile.features.payments.data.PaymentRepositoryImpl
import com.clusterjam.mobile.features.payments.domain.PaymentRepository
import com.clusterjam.mobile.features.personalization.data.*
import com.clusterjam.mobile.features.personalization.domain.*
import com.clusterjam.mobile.features.profile.data.remote.ProfileApiService
import com.clusterjam.mobile.features.profile.data.repository.ProfileRepositoryImpl
import com.clusterjam.mobile.features.profile.domain.repository.ProfileRepository

class AppContainer(context: Context) {
    private val applicationContext = context.applicationContext
    private val networkModule = NetworkModule()
    private val secureStorage: SecureStorage by lazy { SecureStorageImpl(applicationContext) }
    private val authApiService: AuthApiService by lazy {
        networkModule.retrofit.create(AuthApiService::class.java)
    }

    private val sharedAuthRepository by lazy {
        AuthRepositoryImpl(
            authApiService,
            secureStorage,
            apiBaseUrl = BuildConfig.API_BASE_URL,
        )
    }

    val authRepository: AuthRepository
        get() = sharedAuthRepository

    val sessionAccess: SessionAccess
        get() = sharedAuthRepository

    private val profileApiService: ProfileApiService by lazy {
        networkModule.profileRetrofit.create(ProfileApiService::class.java)
    }

    val profileRepository: ProfileRepository by lazy {
        ProfileRepositoryImpl(profileApiService, sessionAccess)
    }

    private val catalogApiService: CatalogApiService by lazy {
        networkModule.catalogRetrofit.create(CatalogApiService::class.java)
    }

    val catalogRepository: CatalogRepository by lazy {
        CatalogRepositoryImpl(catalogApiService, sessionAccess)
    }

    val paymentRepository: PaymentRepository by lazy {
        PaymentRepositoryImpl(
            networkModule.paymentsRetrofit.create(PaymentApiService::class.java),
            sessionAccess,
        )
    }

    val ordersRepository: OrdersRepository by lazy {
        OrdersRepositoryImpl(
            networkModule.ordersRetrofit.create(OrdersApiService::class.java),
            sessionAccess,
            requireHttpsDownloads = !BuildConfig.DEBUG,
        )
    }

    val orderUpdatesClient: OrderUpdatesClient by lazy {
        OrderUpdatesWebSocketClient(
            networkModule.ordersWebSocketClient,
            sessionAccess,
            BuildConfig.API_BASE_URL,
        )
    }

    val orderHistoryStore: OrderHistoryStore by lazy {
        OrderHistoryStoreImpl(applicationContext)
    }

    val personalizationRepository: PersonalizationRepository by lazy {
        PersonalizationRepositoryImpl(
            networkModule.personalizationRetrofit.create(PersonalizationApi::class.java),
            sessionAccess,
        )
    }
    val personalizationImageReader: PersonalizationImageReader by lazy {
        AndroidPersonalizationImageReader(applicationContext.contentResolver)
    }
    val personalizationImageLoader: ImageLoader by lazy {
        ImageLoader.Builder(applicationContext)
            .okHttpClient { createImageOkHttpClient(requireHttps = true, logRequests = false) }
            .diskCachePolicy(CachePolicy.DISABLED)
            .respectCacheHeaders(true)
            .build()
    }

    val healthApiService: HealthApiService by lazy {
        networkModule.retrofit.create(HealthApiService::class.java)
    }

    val imageLoader: ImageLoader by lazy {
        ImageLoader.Builder(applicationContext)
            .okHttpClient { networkModule.imageOkHttpClient }
            .diskCachePolicy(CachePolicy.DISABLED)
            .respectCacheHeaders(false)
            .build()
    }
}
