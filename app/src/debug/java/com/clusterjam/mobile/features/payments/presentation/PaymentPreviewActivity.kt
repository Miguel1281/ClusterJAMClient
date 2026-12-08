package com.clusterjam.mobile.features.payments.presentation

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.clusterjam.mobile.core.ui.theme.ClusterJAMClientTheme

/** Debug-only, offline visual demo. Does not load a session or invoke payment APIs. */
class PaymentPreviewActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ClusterJAMClientTheme {
                Surface(Modifier.fillMaxSize().safeDrawingPadding()) {
                    PaymentPreviewScreen(onBack = ::finish)
                }
            }
        }
    }
}
