package com.clusterjam.mobile.core.ui.components

import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import com.clusterjam.mobile.core.ui.theme.JamSpacing
import kotlinx.coroutines.delay

private const val FeedbackDurationMillis = 3_750L

private val LocalFeedbackHost = staticCompositionLocalOf<SnackbarHostState?> { null }

private data class FeedbackVisuals(
    override val message: String,
    val tone: FeedbackTone,
) : SnackbarVisuals {
    override val actionLabel: String? = null
    override val withDismissAction = false
    override val duration = SnackbarDuration.Indefinite
}

@Composable
fun ProvideFeedbackHost(content: @Composable () -> Unit) {
    val host = remember { SnackbarHostState() }
    CompositionLocalProvider(LocalFeedbackHost provides host, content = content)
}

@Composable
fun BottomFeedbackHost(modifier: Modifier = Modifier) {
    val host = LocalFeedbackHost.current ?: return
    FeedbackHost(
        host,
        modifier
            .imePadding()
            .widthIn(max = JamSpacing.FormWidth)
            .padding(
                horizontal = JamSpacing.Page,
                vertical = JamSpacing.Small,
            ),
    )
}

@Composable
fun TransientFeedback(
    message: String?,
    tone: FeedbackTone = FeedbackTone.Info,
    onFinished: () -> Unit = {},
) {
    val sharedHost = LocalFeedbackHost.current
    val host = sharedHost ?: remember { SnackbarHostState() }
    val finish = rememberUpdatedState(onFinished)
    LaunchedEffect(host, message, tone) {
        if (message != null) {
            host.showSnackbar(FeedbackVisuals(message, tone))
            finish.value()
        }
    }
    if (sharedHost == null) FeedbackHost(host, Modifier)
}

@Composable
private fun FeedbackHost(host: SnackbarHostState, modifier: Modifier) {
    val current = host.currentSnackbarData
    LaunchedEffect(current) {
        if (current != null) {
            delay(FeedbackDurationMillis)
            current.dismiss()
        }
    }
    SnackbarHost(host, modifier) { data ->
        val feedback = data.visuals as FeedbackVisuals
        StatusMessage(feedback.message, feedback.tone)
    }
}
