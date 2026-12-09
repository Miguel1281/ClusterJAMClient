package com.clusterjam.mobile

import android.content.pm.ApplicationInfo
import android.security.NetworkSecurityPolicy
import androidx.test.platform.app.InstrumentationRegistry
import java.net.URI
import org.junit.Assert.*
import org.junit.Test

class AndroidSecurityConfigurationTest {
    @Test
    fun debugHttpIsLimitedToTheGatewayAndDeviceLoopback() {
        val gateway = URI(BuildConfig.API_BASE_URL)
        val policy = NetworkSecurityPolicy.getInstance()
        assertFalse(policy.isCleartextTrafficPermitted("example.com"))
        assertFalse(policy.isCleartextTrafficPermitted("supabase.co"))
        assertFalse(policy.isCleartextTrafficPermitted("storage.googleapis.com"))
        assertEquals(gateway.scheme == "http", policy.isCleartextTrafficPermitted(gateway.host))
        val loopback = if (gateway.host == "localhost") "127.0.0.1" else "localhost"
        assertTrue(policy.isCleartextTrafficPermitted(loopback))
    }

    @Test
    fun theMergedApplicationManifestDisablesBackup() {
        val application = InstrumentationRegistry.getInstrumentation().targetContext.applicationInfo
        assertEquals(0, application.flags and ApplicationInfo.FLAG_ALLOW_BACKUP)
    }
}
