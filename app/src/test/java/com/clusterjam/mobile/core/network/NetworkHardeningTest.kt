package com.clusterjam.mobile.core.network

import java.io.IOException
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class NetworkHardeningTest {
    private val baseUrl = "https://gateway.clusterjam.test/"
    private val productId = "11111111-1111-4111-8111-111111111111"

    @Test
    fun authorizationScopeAllowsOnlyCustomerEndpointsAndBlocksAdminAndInternal() {
        assertTrue(isProtectedAuthRequest(request("GET", "api/v1/sessions/current"), baseUrl))
        assertTrue(isProtectedAuthRequest(request("DELETE", "api/v1/sessions/current"), baseUrl))
        assertFalse(isProtectedAuthRequest(request("POST", "api/v1/sessions"), baseUrl))
        assertFalse(isProtectedAuthRequest(request("GET", "api/v1/admin/products"), baseUrl))

        assertFalse(isProtectedApiRequest(request("GET", "api/v1/admin/products"), baseUrl))
        assertFalse(
            isProtectedApiRequest(request("GET", "api/v1/internal/variants/$productId"), baseUrl),
        )

        assertTrue(isProtectedCatalogRequest(request("GET", "api/v1/catalog/references"), baseUrl))
        assertTrue(isProtectedCatalogRequest(request("GET", "api/v1/products?limit=20"), baseUrl))
        assertTrue(isProtectedCatalogRequest(request("GET", "api/v1/products/$productId"), baseUrl))
        assertTrue(
            isProtectedCatalogRequest(
                request("GET", "api/v1/products/$productId/colors/1/photos/FRONT/links"),
                baseUrl,
            ),
        )
        assertFalse(isProtectedCatalogRequest(request("POST", "api/v1/products"), baseUrl))
        assertFalse(isProtectedCatalogRequest(request("GET", "api/v1/admin/products"), baseUrl))
        assertFalse(
            isProtectedCatalogRequest(
                request("GET", "api/v1/internal/products/$productId/sizes/1"),
                baseUrl,
            ),
        )
        assertFalse(
            isProtectedCatalogRequest(
                request("GET", "api/v1/products/$productId/colors/0/photos/FRONT/links"),
                baseUrl,
            ),
        )
        assertFalse(
            isProtectedCatalogRequest(
                request("GET", "api/v1/products/$productId/colors/1/photos/SIDE/links"),
                baseUrl,
            ),
        )
    }

    @Test
    fun imageClientRejectsCredentialsAndCleartextWhenHttpsIsRequired() {
        MockWebServer().use { server ->
            server.start()
            val strictClient = createImageOkHttpClient(requireHttps = true)
            try {
                strictClient
                    .newCall(Request.Builder().url(server.url("/photo.png")).build())
                    .execute()
                fail("Expected HTTPS enforcement")
            } catch (_: IOException) {
                // Expected.
            }

            val testClient = createImageOkHttpClient(requireHttps = false)
            try {
                testClient
                    .newCall(
                        Request.Builder()
                            .url(server.url("/photo.png"))
                            .header("Authorization", "Bearer secret")
                            .build(),
                    )
                    .execute()
                fail("Expected Authorization rejection")
            } catch (_: IOException) {
                // Expected.
            }
            assertEquals(0, server.requestCount)

            server.enqueue(MockResponse().setResponseCode(200).setBody("png-bytes"))
            testClient
                .newCall(Request.Builder().url(server.url("/photo.png?token=signed")).build())
                .execute()
                .use { response ->
                    assertEquals(200, response.code)
                }
            val recorded = server.takeRequest()
            assertNull(recorded.getHeader("Authorization"))
            assertNull(recorded.getHeader("Cookie"))
        }
    }

    private fun request(method: String, relativePath: String): Request {
        val body = if (method == "POST") "".toRequestBody(null) else null
        return Request.Builder().url("$baseUrl$relativePath").method(method, body).build()
    }
}
