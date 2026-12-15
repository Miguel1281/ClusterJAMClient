package com.clusterjam.mobile.features.catalog.data.cache

import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import coil.ImageLoader
import coil.decode.DataSource
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.clusterjam.mobile.features.catalog.domain.model.PhotoLinks
import com.clusterjam.mobile.features.catalog.domain.model.PhotoSide
import com.clusterjam.mobile.features.catalog.domain.model.PhotoSlot
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@OptIn(ExperimentalCoroutinesApi::class)
class CatalogPhotoFetcherTest {
    @get:Rule val timeout: Timeout = Timeout.seconds(15)
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val slot = PhotoSlot("product", 1, PhotoSide.FRONT)

    @Before
    fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun returningToAPhotoReusesMemoryWithoutSigningOrDownloadingAgain() = runBlocking {
        var signatures = 0
        var downloads = 0
        val content = png()
        val client =
            OkHttpClient.Builder()
                .addInterceptor { chain ->
                    downloads++
                    assertNull(chain.request().header("Authorization"))
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(content.toResponseBody("image/png".toMediaType()))
                        .build()
                }
                .build()
        val loader =
            ImageLoader.Builder(context)
                .okHttpClient(client)
                .networkObserverEnabled(false)
                .diskCachePolicy(CachePolicy.DISABLED)
                .build()
        val data =
            CatalogPhotoRequest(slot, true) { _, _ ->
                signatures++
                Result.success(
                    PhotoLinks("https://images.test/full", "https://images.test/thumb", 0),
                )
            }
        try {
            val first = loader.execute(request(data, 0))
            assertTrue(first is SuccessResult)
            val second = loader.execute(request(data, 0)) as SuccessResult
            assertEquals(DataSource.MEMORY_CACHE, second.dataSource)
            assertEquals(1, signatures)
            assertEquals(1, downloads)
            // Explicit catalog refresh uses a new generation and gets fresh bytes.
            assertTrue(loader.execute(request(data, 1)) is SuccessResult)
            assertEquals(2, signatures)
            assertEquals(2, downloads)
        } finally {
            loader.shutdown()
        }
    }

    @Test
    fun expiredSignedImageRefreshesTheLinkExactlyOnce() = runBlocking {
        val refreshes = mutableListOf<Boolean>()
        var downloads = 0
        val content = png()
        val loader =
            ImageLoader.Builder(context)
                .networkObserverEnabled(false)
                .diskCachePolicy(CachePolicy.DISABLED)
                .okHttpClient(
                    OkHttpClient.Builder()
                        .addInterceptor { chain ->
                            val expired = downloads++ == 0
                            Response.Builder()
                                .request(chain.request())
                                .protocol(Protocol.HTTP_1_1)
                                .code(if (expired) 403 else 200)
                                .message("Response")
                                .body(content.toResponseBody("image/png".toMediaType()))
                                .build()
                        }
                        .build(),
                )
                .build()
        val data =
            CatalogPhotoRequest(slot, false) { _, refresh ->
                refreshes += refresh
                Result.success(
                    PhotoLinks(
                        "https://images.test/full?retry=$refresh",
                        "https://images.test/thumb",
                        0,
                    ),
                )
            }
        try {
            assertTrue(loader.execute(request(data, 0)) is SuccessResult)
            assertEquals(listOf(false, true), refreshes)
            assertEquals(2, downloads)
        } finally {
            loader.shutdown()
        }
    }

    private fun request(data: CatalogPhotoRequest, version: Long) =
        ImageRequest.Builder(context)
            .data(data)
            // Coil's shared defaults may retain a paused Main dispatcher from
            // a previous Robolectric test, even after Dispatchers.setMain.
            .interceptorDispatcher(Dispatchers.Unconfined)
            .fetcherFactory(CatalogPhotoFetcher.Factory(), CatalogPhotoRequest::class.java)
            .memoryCacheKey(catalogPhotoCacheKey(slot, data.thumbnail, version))
            .size(16, 16)
            .allowHardware(false)
            .build()

    private fun png(): ByteArray =
        ByteArrayOutputStream().use { stream ->
            val bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
            bitmap.recycle()
            stream.toByteArray()
        }
}
