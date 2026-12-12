package com.clusterjam.mobile.core.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import com.clusterjam.mobile.core.ui.theme.ClusterJAMClientTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "es-rMX-w412dp-h915dp")
class TransientFeedbackJvmTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun hostedMessagesQueueAtTheBottomAndTheirTimeoutStartsWhenShown() {
        val finished = mutableListOf<String>()
        compose.mainClock.autoAdvance = false
        compose.setContent {
            ClusterJAMClientTheme {
                ProvideFeedbackHost {
                    Box(Modifier.fillMaxSize()) {
                        TransientFeedback(
                            "Primero",
                            FeedbackTone.Error,
                            onFinished = { finished += "Primero" },
                        )
                        TransientFeedback(
                            "Segundo",
                            FeedbackTone.Success,
                            onFinished = { finished += "Segundo" },
                        )
                        BottomFeedbackHost(Modifier.align(Alignment.BottomCenter))
                    }
                }
            }
        }
        compose.mainClock.advanceTimeBy(350)
        val bottom = compose.onRoot().getUnclippedBoundsInRoot().bottom
        val banner =
            compose.onNodeWithText("Primero").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue(bottom - banner.bottom in 0.dp..32.dp)
        compose.onNodeWithText("Segundo").assertDoesNotExist()
        compose.mainClock.advanceTimeBy(2_650)
        compose.onNodeWithText("Primero").assertIsDisplayed()
        compose.mainClock.advanceTimeBy(1_200)
        compose.onNodeWithText("Primero").assertDoesNotExist()
        compose.onNodeWithText("Segundo").assertIsDisplayed()
        compose.runOnIdle { assertEquals(listOf("Primero"), finished) }
        compose.mainClock.advanceTimeBy(4_000)
        compose.onNodeWithText("Segundo").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf("Primero", "Segundo"), finished) }
    }

    @Test
    fun standaloneFeedbackExpiresAndCallsTheCompletionCallbackOnce() {
        var completions = 0
        compose.mainClock.autoAdvance = false
        compose.setContent {
            ClusterJAMClientTheme {
                TransientFeedback("Temporal", onFinished = { completions++ })
            }
        }
        compose.mainClock.advanceTimeBy(350)
        compose.onNodeWithText("Temporal").assertIsDisplayed()
        compose.mainClock.advanceTimeBy(4_000)
        compose.onNodeWithText("Temporal").assertDoesNotExist()
        compose.runOnIdle { assertEquals(1, completions) }
    }
}
