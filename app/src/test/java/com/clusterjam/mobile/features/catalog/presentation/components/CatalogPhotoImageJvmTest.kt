package com.clusterjam.mobile.features.catalog.presentation.components

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.unit.dp
import coil.EventListener
import coil.ImageLoader
import coil.decode.DataSource
import coil.fetch.DrawableResult
import coil.fetch.Fetcher
import coil.memory.MemoryCache
import coil.request.CachePolicy
import coil.request.ErrorResult
import coil.request.ImageRequest
import coil.request.Options
import coil.request.SuccessResult
import com.clusterjam.mobile.features.catalog.data.cache.catalogPhotoCacheKey
import com.clusterjam.mobile.features.catalog.domain.model.PhotoLinks
import com.clusterjam.mobile.features.catalog.domain.model.PhotoReference
import com.clusterjam.mobile.features.catalog.domain.model.PhotoSide
import com.clusterjam.mobile.features.catalog.domain.model.PhotoSlot
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.LEGACY)
class CatalogPhotoImageJvmTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val photo = PhotoReference("product", 1, PhotoSide.FRONT)
    private val links =
        PhotoLinks("https://images.test/full", "https://images.test/thumb", Long.MAX_VALUE)
    private val successes = CopyOnWriteArrayList<SuccessResult>()
    private val errors = CopyOnWriteArrayList<ErrorResult>()
    private val downloads = CopyOnWriteArrayList<String>()
    private var loader: ImageLoader? = null

    @After
    fun tearDown() {
        loader?.shutdown()
    }

    @Test
    fun detailUsesTheCachedThumbnailWhileLoadingThenReusesTheFullImageOnReturn() {
        val imageLoader = imageLoader()
        val thumbnail = mutableStateOf(true)
        val resolutions = AtomicInteger()
        val fullImageReady = CompletableDeferred<Unit>()
        compose.setContent {
            MaterialTheme {
                CatalogPhotoImage(
                    photo,
                    imageLoader,
                    { slot, refresh ->
                        assertEquals(photo.toSlot(), slot)
                        assertFalse(refresh)
                        resolutions.incrementAndGet()
                        if (!thumbnail.value) fullImageReady.await()
                        Result.success(links)
                    },
                    thumbnail.value,
                    "Product photo",
                    Modifier.size(16.dp),
                )
            }
        }
        awaitSuccesses(1)
        val thumbnailKey = catalogPhotoCacheKey(photo.toSlot(), true, 0)
        assertNotNull(imageLoader.memoryCache?.get(MemoryCache.Key(thumbnailKey)))

        compose.runOnIdle { thumbnail.value = false }
        compose.waitForIdle()
        compose.waitUntil(10_000) { resolutions.get() == 2 }
        compose.onNodeWithContentDescription("Product photo").assertExists()
        assertEquals(listOf("/thumb"), downloads.toList())

        fullImageReady.complete(Unit)
        awaitSuccesses(2)
        val full = successes.last()
        assertEquals(thumbnailKey, full.request.placeholderMemoryCacheKey?.key)
        assertTrue(full.isPlaceholderCached)
        assertEquals(listOf("/thumb", "/full"), downloads.toList())

        compose.runOnIdle { thumbnail.value = true }
        compose.waitForIdle()
        awaitSuccesses(3)
        assertEquals(DataSource.MEMORY_CACHE, successes.last().dataSource)
        compose.runOnIdle { thumbnail.value = false }
        compose.waitForIdle()
        awaitSuccesses(4)
        assertEquals(DataSource.MEMORY_CACHE, successes.last().dataSource)
        assertEquals(2, resolutions.get())
        assertEquals(2, downloads.size)
    }

    @Test
    fun refreshedPhotoReloadsBytesAndUsesTheLatestResolver() {
        val imageLoader = imageLoader()
        val currentPhoto = mutableStateOf(photo)
        val oldResolutions = AtomicInteger()
        val newResolutions = AtomicInteger()
        val resolver =
            mutableStateOf<suspend (PhotoSlot, Boolean) -> Result<PhotoLinks>>(
                { _, _ ->
                    oldResolutions.incrementAndGet()
                    Result.success(links)
                },
            )
        compose.setContent {
            MaterialTheme {
                CatalogPhotoImage(
                    currentPhoto.value,
                    imageLoader,
                    resolver.value,
                    true,
                    "Product photo",
                    Modifier.size(16.dp),
                )
            }
        }
        awaitSuccesses(1)
        compose.runOnIdle {
            resolver.value = { _, _ ->
                newResolutions.incrementAndGet()
                Result.success(links.copy(thumbnailUrl = "https://images.test/updated"))
            }
        }
        compose.waitForIdle()
        assertEquals(1, downloads.size)

        compose.runOnIdle { currentPhoto.value = photo.copy(cacheVersion = 1) }
        compose.waitForIdle()
        awaitSuccesses(2)
        assertEquals(1, oldResolutions.get())
        assertEquals(1, newResolutions.get())
        assertEquals(listOf("/thumb", "/updated"), downloads.toList())
        assertEquals(
            catalogPhotoCacheKey(photo.toSlot(), true, 1),
            successes.last().request.memoryCacheKey?.key,
        )
    }

    @Test
    fun signingFailureStopsBeforeDownloadAndRecompositionDoesNotRetryIt() {
        val imageLoader = imageLoader()
        val description = mutableStateOf("Product photo")
        val resolutions = AtomicInteger()
        compose.setContent {
            MaterialTheme {
                CatalogPhotoImage(
                    photo,
                    imageLoader,
                    { _, _ ->
                        resolutions.incrementAndGet()
                        Result.failure(IllegalStateException("Signing unavailable"))
                    },
                    false,
                    description.value,
                    Modifier.size(16.dp),
                )
            }
        }
        compose.waitUntil(10_000) { errors.size == 1 }
        assertEquals("Signing unavailable", errors.single().throwable.message)
        compose.runOnIdle { description.value = "Updated description" }
        compose.waitForIdle()
        assertEquals(1, resolutions.get())
        assertTrue(downloads.isEmpty())
        assertTrue(successes.isEmpty())
    }

    private fun awaitSuccesses(count: Int) {
        compose.waitUntil(10_000) {
            compose.waitForIdle()
            successes.size >= count || errors.isNotEmpty()
        }
        errors.firstOrNull()?.let { throw AssertionError("Image request failed", it.throwable) }
        assertEquals(count, successes.size)
        compose.waitForIdle()
    }

    private fun imageLoader(): ImageLoader {
        return ImageLoader.Builder(compose.activity)
            .dispatcher(Dispatchers.Main.immediate)
            .interceptorDispatcher(Dispatchers.Main.immediate)
            .networkObserverEnabled(false)
            .diskCachePolicy(CachePolicy.DISABLED)
            .memoryCache { MemoryCache.Builder(compose.activity).maxSizeBytes(1024 * 1024).build() }
            .components {
                // The UI uses the real catalog fetcher; deterministic images keep
                // this test focused on request changes, placeholders, and bitmap reuse.
                add(
                    object : Fetcher.Factory<Uri> {
                        override fun create(
                            data: Uri,
                            options: Options,
                            imageLoader: ImageLoader,
                        ): Fetcher? {
                            if (data.host != "images.test") return null
                            return object : Fetcher {
                                override suspend fun fetch(): DrawableResult {
                                    downloads += requireNotNull(data.path)
                                    return DrawableResult(
                                        BitmapDrawable(
                                            compose.activity.resources,
                                            Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888),
                                        ),
                                        isSampled = false,
                                        dataSource = DataSource.NETWORK,
                                    )
                                }
                            }
                        }
                    },
                )
            }
            .eventListener(
                object : EventListener {
                    override fun onSuccess(request: ImageRequest, result: SuccessResult) {
                        successes += result
                    }

                    override fun onError(request: ImageRequest, result: ErrorResult) {
                        errors += result
                    }
                },
            )
            .build()
            .also { loader = it }
    }
}
