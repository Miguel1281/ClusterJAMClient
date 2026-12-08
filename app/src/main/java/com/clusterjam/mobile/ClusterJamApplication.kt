package com.clusterjam.mobile

import android.app.Application
import com.clusterjam.mobile.app.di.AppContainer
import com.stripe.android.PaymentConfiguration

class ClusterJamApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.STRIPE_PUBLISHABLE_KEY.isNotEmpty()) {
            PaymentConfiguration.init(this, BuildConfig.STRIPE_PUBLISHABLE_KEY)
        }
    }

    val container: AppContainer by lazy { AppContainer(this) }
}
