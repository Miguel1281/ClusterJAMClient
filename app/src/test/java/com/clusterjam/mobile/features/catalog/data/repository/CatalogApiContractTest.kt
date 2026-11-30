package com.clusterjam.mobile.features.catalog.data.repository

import com.clusterjam.mobile.core.network.createRetrofit
import com.clusterjam.mobile.core.network.isProtectedCatalogRequest
import com.clusterjam.mobile.features.auth.data.local.SecureStorage
import com.clusterjam.mobile.features.auth.data.remote.AuthApiService
import com.clusterjam.mobile.features.auth.data.repository.AuthRepositoryImpl
import com.clusterjam.mobile.features.auth.domain.model.AuthIdentity
import com.clusterjam.mobile.features.auth.domain.model.AuthSession
import com.clusterjam.mobile.features.catalog.data.remote.CatalogApiService
import com.clusterjam.mobile.features.catalog.domain.model.CatalogFailure
import com.clusterjam.mobile.features.catalog.domain.model.CatalogFilter
import com.clusterjam.mobile.features.catalog.domain.model.CatalogValidationError
import com.clusterjam.mobile.features.catalog.domain.model.PhotoSide
import com.clusterjam.mobile.features.catalog.domain.model.PhotoSlot
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class CatalogApiContractTest {
    private lateinit var server: MockWebServer
    private lateinit var authRepository: AuthRepositoryImpl
    private lateinit var repository: CatalogRepositoryImpl
    private var now = NOW_MILLIS

    @Before
    fun setUp() = runBlocking {
        server = MockWebServer().apply { start() }
        val baseUrl = server.url("/").toString()
        val authApi = createRetrofit(baseUrl).create(AuthApiService::class.java)
        val catalogApi =
            createRetrofit(baseUrl, protectedRequest = { isProtectedCatalogRequest(it, baseUrl) })
                .create(CatalogApiService::class.java)
        val storage =
            MemoryStorage(
                AuthSession(
                    AuthIdentity(USER_ID, EMAIL),
                    "access-token",
                    "refresh-token",
                    now + 3_600_000L,
                ),
            )
        authRepository =
            AuthRepositoryImpl(authApi, storage, nowMillis = { now }, apiBaseUrl = baseUrl)
        server.enqueue(json(200, """{"userId":"$USER_ID","email":"$EMAIL","appRole":"cliente"}"""))
        authRepository.restoreSession().getOrThrow()
        requireNotNull(server.takeRequest(2, TimeUnit.SECONDS))
        repository = CatalogRepositoryImpl(catalogApi, authRepository, nowMillis = { now })
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun referencesLoadsSortsSizesAndCachesUntilCleared() = runBlocking {
        server.enqueue(
            json(
                200,
                """
                {
                  "types":[{"id":1,"name":"Manga corta"}],
                  "sizes":[{"id":2,"code":"M","order":20},{"id":1,"code":"S","order":10}],
                  "colors":[{"id":1,"name":"Negro","hex":"#000000"}]
                }
                """
                    .trimIndent(),
            ),
        )

        val first = repository.getReferences().getOrThrow()
        val cached = repository.getReferences().getOrThrow()

        assertEquals(listOf("S", "M"), first.sizes.map { it.code })
        assertEquals(first, cached)
        assertEquals(1, server.requestCount - 1)
        val request = requireNotNull(server.takeRequest(2, TimeUnit.SECONDS))
        assertEquals("GET", request.method)
        assertEquals("/api/v1/catalog/references", request.path)
        assertEquals("Bearer access-token", request.getHeader("Authorization"))

        repository.clearSessionCaches()
        server.enqueue(
            json(
                200,
                """{"types":[{"id":3,"name":"Sudadera"}],"sizes":[],"colors":[]}""",
            ),
        )
        val reloaded = repository.getReferences().getOrThrow()
        assertEquals(listOf("Sudadera"), reloaded.types.map { it.name })
    }

    @Test
    fun productsSearchSendsFiltersAndMapsCursorPage() = runBlocking {
        server.enqueue(
            json(
                200,
                """
                {
                  "items":[
                    {
                      "id":"$PRODUCT_ID",
                      "typeId":1,
                      "name":"Playera Clasica",
                      "basePriceFromCents":22000,
                      "currency":"MXN",
                      "available":true,
                      "cover":{"colorId":1,"side":"FRONT","linksPath":"/api/v1/products/$PRODUCT_ID/colors/1/photos/FRONT/links"}
                    },
                    {
                      "id":"22222222-2222-4222-8222-222222222222",
                      "typeId":3,
                      "name":"Sudadera Sin Foto",
                      "basePriceFromCents":45000,
                      "currency":"MXN",
                      "available":false,
                      "cover":null
                    }
                  ],
                  "nextCursor":"cursor-token.sig"
                }
                """
                    .trimIndent(),
            ),
        )

        val page =
            repository
                .getProducts(
                    filter =
                        CatalogFilter(
                            name = " playera ",
                            typeId = 1,
                            sizeId = 2,
                            colorId = 1,
                            minPriceCents = 15000,
                            maxPriceCents = 50000,
                        ),
                    limit = 20,
                    cursor = "prev.sig",
                )
                .getOrThrow()

        assertEquals(2, page.items.size)
        assertEquals("cursor-token.sig", page.nextCursor)
        assertTrue(page.hasMore)
        assertEquals(PhotoSide.FRONT, page.items[0].cover?.side)
        assertNull(page.items[1].cover)
        assertFalse(page.items[1].available)

        val request = requireNotNull(server.takeRequest(2, TimeUnit.SECONDS))
        assertEquals("GET", request.method)
        assertEquals("Bearer access-token", request.getHeader("Authorization"))
        val url = requireNotNull(request.requestUrl)
        assertEquals("/api/v1/products", url.encodedPath)
        assertEquals("playera", url.queryParameter("name"))
        assertEquals("1", url.queryParameter("typeId"))
        assertEquals("2", url.queryParameter("sizeId"))
        assertEquals("1", url.queryParameter("colorId"))
        assertEquals("15000", url.queryParameter("minPriceCents"))
        assertEquals("50000", url.queryParameter("maxPriceCents"))
        assertEquals("20", url.queryParameter("limit"))
        assertEquals("prev.sig", url.queryParameter("cursor"))
    }

    @Test
    fun productDetailMapsVariantsPhotosAndProblemDetails404() = runBlocking {
        server.enqueue(
            json(
                200,
                """
                {
                  "id":"$PRODUCT_ID",
                  "typeId":1,
                  "name":"Playera Clasica",
                  "description":"Algodon peinado",
                  "variants":{
                    "items":[
                      {
                        "id":"33333333-3333-4333-8333-333333333333",
                        "productId":"$PRODUCT_ID",
                        "sizeId":2,
                        "colorId":1,
                        "sku":"CJ-NEG-M",
                        "basePriceCents":22000,
                        "currency":"MXN",
                        "availableQuantity":8
                      }
                    ],
                    "nextCursor":null
                  },
                  "photos":[
                    {"colorId":1,"side":"FRONT","linksPath":"/api/v1/products/$PRODUCT_ID/colors/1/photos/FRONT/links"},
                    {"colorId":1,"side":"BACK","linksPath":"/api/v1/products/$PRODUCT_ID/colors/1/photos/BACK/links"}
                  ]
                }
                """
                    .trimIndent(),
            ),
        )

        val detail = repository.getProductDetail(PRODUCT_ID).getOrThrow()
        assertEquals("Playera Clasica", detail.name)
        assertEquals("Algodon peinado", detail.description)
        assertEquals(1, detail.variants.items.size)
        assertEquals(2, detail.photos.size)
        assertEquals("CJ-NEG-M", detail.variants.items.first().sku)

        val okRequest = requireNotNull(server.takeRequest(2, TimeUnit.SECONDS))
        assertEquals("/api/v1/products/$PRODUCT_ID?limit=100", okRequest.path)

        server.enqueue(
            MockResponse()
                .setResponseCode(404)
                .setHeader("Content-Type", "application/problem+json")
                .setBody(
                    """
                    {
                      "type":"about:blank",
                      "title":"Not Found",
                      "status":404,
                      "detail":"The requested resource was not found.",
                      "instance":"/api/v1/products/$PRODUCT_ID",
                      "code":"NOT_FOUND",
                      "traceId":"4bf92f3577b34da6a3ce929d0e0e4736"
                    }
                    """
                        .trimIndent(),
                ),
        )

        val failure = repository.getProductDetail(PRODUCT_ID).exceptionOrNull() as CatalogFailure
        assertEquals("NOT_FOUND", failure.code)
        assertEquals(404, failure.status)
        assertEquals("4bf92f3577b34da6a3ce929d0e0e4736", failure.traceId)
    }

    @Test
    fun photoLinksRespectsExpiresAtSafetyMarginAndRejectsNonHttps() = runBlocking {
        val slot = PhotoSlot(PRODUCT_ID, colorId = 1, side = PhotoSide.FRONT)
        // NOW_MILLIS = 2023-11-14T22:13:20Z -> expiresAt = +60s (22:14:20Z)
        server.enqueue(
            json(
                200,
                """
                {
                  "imageUrl":"https://demo.supabase.co/storage/v1/object/sign/catalog-photos/a.png?token=t1",
                  "thumbnailUrl":"https://demo.supabase.co/storage/v1/object/sign/catalog-photos/a-thumb.png?token=t1",
                  "expiresAt":"2023-11-14T22:14:20.000Z"
                }
                """
                    .trimIndent(),
            ),
        )

        val first = repository.getPhotoLinks(slot).getOrThrow()
        now += 40_000L // 20s left > 10s safety margin -> cache hit
        val cached = repository.getPhotoLinks(slot).getOrThrow()
        assertEquals(first, cached)

        now += 15_000L // 5s left <= 10s safety margin -> must re-sign
        server.enqueue(
            json(
                200,
                """
                {
                  "imageUrl":"https://demo.supabase.co/storage/v1/object/sign/catalog-photos/a.png?token=t2",
                  "thumbnailUrl":"https://demo.supabase.co/storage/v1/object/sign/catalog-photos/a-thumb.png?token=t2",
                  "expiresAt":"2023-11-14T22:15:15.000Z"
                }
                """
                    .trimIndent(),
            ),
        )
        val refreshed = repository.getPhotoLinks(slot).getOrThrow()
        assertTrue(refreshed.imageUrl.endsWith("token=t2"))

        val firstReq = requireNotNull(server.takeRequest(2, TimeUnit.SECONDS))
        assertEquals("/api/v1/products/$PRODUCT_ID/colors/1/photos/FRONT/links", firstReq.path)
        assertEquals("Bearer access-token", firstReq.getHeader("Authorization"))
        requireNotNull(server.takeRequest(2, TimeUnit.SECONDS))
        assertEquals(3, server.requestCount) // 1 identity + 2 photo links

        server.enqueue(
            json(
                200,
                """
                {
                  "imageUrl":"http://insecure.example.com/a.png",
                  "thumbnailUrl":"https://demo.supabase.co/storage/v1/object/sign/catalog-photos/a-thumb.png?token=t3",
                  "expiresAt":"2023-11-14T22:16:15.000Z"
                }
                """
                    .trimIndent(),
            ),
        )
        val invalid =
            repository.getPhotoLinks(slot, forceRefresh = true).exceptionOrNull() as CatalogFailure
        assertEquals("INVALID_RESPONSE", invalid.code)
    }

    @Test
    fun invertedPriceRangeFailsLocallyWithoutCallingBackend() = runBlocking {
        val failure =
            repository
                .getProducts(CatalogFilter(minPriceCents = 50000, maxPriceCents = 20000))
                .exceptionOrNull() as CatalogFailure

        assertEquals("VALIDATION_ERROR", failure.code)
        assertEquals(CatalogValidationError.PRICE_RANGE_INVERTED, failure.validationError)
        assertEquals(1, server.requestCount) // Only initial restoreSession identity request
    }

    private fun json(status: Int, body: String) =
        MockResponse()
            .setResponseCode(status)
            .setHeader("Content-Type", "application/json")
            .setBody(body)

    private class MemoryStorage(private var session: AuthSession?) : SecureStorage {
        override fun getSession(): AuthSession? = session

        override fun saveSession(session: AuthSession) {
            this.session = session
        }

        override fun clear() {
            session = null
        }
    }

    companion object {
        private const val NOW_MILLIS = 1_700_000_000_000L
        private const val USER_ID = "11111111-1111-4111-8111-111111111111"
        private const val PRODUCT_ID = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"
        private const val EMAIL = "client@example.com"
    }
}
