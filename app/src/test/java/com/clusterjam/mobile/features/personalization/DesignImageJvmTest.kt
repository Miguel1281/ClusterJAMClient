package com.clusterjam.mobile.features.personalization

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import coil.ImageLoader
import coil.request.CachePolicy
import com.clusterjam.mobile.R
import com.clusterjam.mobile.features.personalization.domain.*
import com.clusterjam.mobile.features.personalization.presentation.DesignImage
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DesignImageJvmTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun failedImageLoadRefreshesTheSignedLinkOnceThenStops() {
        val resolutions = AtomicInteger()
        val client =
            OkHttpClient.Builder()
                .addInterceptor { chain ->
                    assertNull(chain.request().header("Authorization"))
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(403)
                        .message("Expired")
                        .body("".toResponseBody("text/plain".toMediaType()))
                        .build()
                }
                .build()
        val loader =
            ImageLoader.Builder(compose.activity)
                .okHttpClient(client)
                .dispatcher(Dispatchers.Main.immediate)
                .networkObserverEnabled(false)
                .diskCachePolicy(CachePolicy.DISABLED)
                .memoryCachePolicy(CachePolicy.DISABLED)
                .build()
        compose.setContent {
            MaterialTheme {
                DesignImage(
                    "selected",
                    "Artwork",
                    loader,
                    {
                        val attempt = resolutions.incrementAndGet()
                        Result.success(
                            SignedDesignImage(
                                Designs.fileId,
                                "https://storage.example.test/image?signature=$attempt",
                                Long.MAX_VALUE,
                            ),
                        )
                    },
                    Modifier.size(120.dp),
                )
            }
        }
        compose.waitUntil(10_000) { resolutions.get() == 2 }
        compose.waitUntil(10_000) {
            compose
                .onAllNodesWithText(compose.activity.getString(R.string.design_image_unavailable))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        assertEquals(2, resolutions.get())
        loader.shutdown()
    }

    @Test
    fun signingFailureShowsAnUnavailableImageWithoutAnHttpRequest() {
        compose.setContent {
            MaterialTheme {
                DesignImage(
                    "missing",
                    "Artwork",
                    null,
                    {
                        Result.failure(
                            PersonalizationFailure(PersonalizationFailureReason.NOT_FOUND),
                        )
                    },
                    Modifier.size(120.dp),
                )
            }
        }
        compose
            .onNodeWithText(compose.activity.getString(R.string.design_image_unavailable))
            .assertExists()
    }

    @Test
    fun foregroundReentryObtainsAFreshLinkRatherThanRestoringAStoredUrl() {
        val resolutions = AtomicInteger()
        compose.setContent {
            MaterialTheme {
                DesignImage(
                    "selected",
                    "Artwork",
                    null,
                    {
                        resolutions.incrementAndGet()
                        Result.success(
                            SignedDesignImage(
                                Designs.fileId,
                                "https://storage.example.test/image",
                                Long.MAX_VALUE,
                            ),
                        )
                    },
                    Modifier.size(120.dp),
                )
            }
        }
        compose.waitForIdle()
        assertEquals(1, resolutions.get())
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitForIdle()
        assertEquals(2, resolutions.get())
    }
}
