package com.clusterjam.mobile.features.profile

import com.clusterjam.mobile.core.network.SessionAccess
import com.clusterjam.mobile.core.network.createRetrofit
import com.clusterjam.mobile.core.network.isProtectedProfileRequest
import com.clusterjam.mobile.features.auth.domain.model.AuthFailure
import com.clusterjam.mobile.features.profile.data.remote.ProfileApiService
import com.clusterjam.mobile.features.profile.data.repository.ProfileRepositoryImpl
import com.clusterjam.mobile.features.profile.domain.model.*
import com.google.gson.JsonParser
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import retrofit2.Call
import retrofit2.Response

class PostalRepositoryTest {
    private val server = MockWebServer()
    private lateinit var api: ProfileApiService
    private lateinit var repository: ProfileRepositoryImpl
    private val id = "11111111-1111-4111-8111-111111111111"
    private val revision = "\"${"a".repeat(64)}\""
    private val fields =
        AddressFields(
            "Casa",
            "Ana López",
            "Reforma",
            "1",
            null,
            "Centro",
            "Cuauhtémoc",
            "Ciudad de México",
            "06000",
            isDefault = false,
        )
    private val access =
        object : SessionAccess {
            override suspend fun <T> execute(request: (String) -> Call<T>): Result<Response<T>> =
                Result.success(request("Bearer postal-test-session").execute())
        }

    @Before
    fun start() {
        server.start()
        val base = server.url("/").toString()
        api =
            createRetrofit(base, protectedRequest = { isProtectedProfileRequest(it, base) })
                .create(ProfileApiService::class.java)
        repository = ProfileRepositoryImpl(api, access)
    }

    @After
    fun stop() {
        server.shutdown()
    }

    @Test
    fun lookupUsesAuthenticatedProfileEndpointAndPreservesTheWholeSettlement() = runBlocking {
        enqueue(
            """{"postalCode":"06000","status":"found","manualEntryAllowed":false,"settlements":[{"state":"Ciudad de México","municipality":"Cuauhtémoc","neighborhood":"Centro"},{"state":"Ciudad de México","municipality":"Cuauhtémoc","neighborhood":"Otra"}]}""",
        )
        val lookup = repository.lookupPostalCode("06000").getOrThrow()
        assertEquals(PostalStatus.FOUND, lookup.status)
        assertEquals(listOf("Centro", "Otra"), lookup.settlements.map { it.neighborhood })
        assertEquals("Ciudad de México", lookup.settlements[0].state)
        assertEquals("Cuauhtémoc", lookup.settlements[0].municipality)
        assertEquals("06000", lookup.postalCode)
        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/api/v1/profiles/postal-codes/06000", request.path)
        assertEquals("Bearer postal-test-session", request.getHeader("Authorization"))
        assertEquals(0L, request.bodySize)
    }

    @Test
    fun missingCodeAndUnavailableProviderAreSuccessfulButDistinctResults() = runBlocking {
        for ((status, manual, expected) in
            listOf(
                Triple("not_found", false, PostalStatus.NOT_FOUND),
                Triple("unavailable", true, PostalStatus.MANUAL),
            )) {
            enqueue(
                """{"postalCode":"06000","status":"$status","manualEntryAllowed":$manual,"settlements":[]}""",
            )
            val result = repository.lookupPostalCode("06000").getOrThrow()
            assertEquals(expected, result.status)
            assertTrue(result.settlements.isEmpty())
            server.takeRequest()
        }
    }

    @Test
    fun rejectsInvalidCodesLocallyAndDoesNotSpendARequest() = runBlocking {
        for (code in listOf("6000", "060000", "06a00", "０６０００", "06000/other")) {
            val failure = repository.lookupPostalCode(code).exceptionOrNull() as ProfileFailure
            assertEquals("ADDRESS_VALIDATION_ERROR", failure.code)
        }
        assertEquals(0, server.requestCount)
    }

    @Test
    fun httpFailuresAndIncompleteBodiesNeverBecomePostalMatches() = runBlocking {
        for (status in listOf(401, 403, 429, 503)) {
            server.enqueue(MockResponse().setResponseCode(status))
            val failure = repository.lookupPostalCode("06000").exceptionOrNull() as ProfileFailure
            assertEquals("INVALID_RESPONSE", failure.code)
            assertEquals(status, failure.status)
        }
        for (body in
            listOf(
                "",
                "null",
                "{}",
                """{"postalCode":"01000","status":"unavailable","manualEntryAllowed":true,"settlements":[]}""",
            )) {
            enqueue(body)
            assertTrue(repository.lookupPostalCode("06000").isFailure)
        }
    }

    @Test
    fun sessionAndTransportErrorsKeepTheirMeaningAndCancellationPropagates() = runBlocking {
        fun failing(error: Exception) =
            ProfileRepositoryImpl(
                api,
                object : SessionAccess {
                    override suspend fun <T> execute(
                        request: (String) -> Call<T>,
                    ): Result<Response<T>> = Result.failure(error)
                },
            )
        val denied =
            failing(AuthFailure("SESSION_ENDED", status = 401))
                .lookupPostalCode("06000")
                .exceptionOrNull() as ProfileFailure
        assertEquals("SESSION_ENDED", denied.code)
        assertEquals(401, denied.status)
        val network =
            failing(IOException("offline")).lookupPostalCode("06000").exceptionOrNull()
                as ProfileFailure
        assertEquals("NETWORK_ERROR", network.code)
        val cancellation = CancellationException("screen closed")
        try {
            failing(cancellation).lookupPostalCode("06000")
            fail("Cancellation must not become a manual postal response")
        } catch (error: CancellationException) {
            assertEquals(cancellation.message, error.message)
        }
        assertEquals(0, server.requestCount)
    }

    @Test
    fun createAndUpdateSendTheExplicitMissingNeighborhoodFlagWithoutPersistingIt() = runBlocking {
        for (missing in listOf(false, true)) {
            val creating = if (missing) fields.copy(neighborhood = "Nueva colonia") else fields
            enqueueAddress(201)
            val created =
                if (missing) repository.createMyAddress(creating, revision, true).getOrThrow()
                else repository.createMyAddress(creating, revision).getOrThrow()
            assertEquals(id, created.address.id)
            assertEquals(revision, created.revision)
            var request = server.takeRequest()
            assertEquals("POST", request.method)
            assertEquals("/api/v1/profiles/me/addresses", request.path)
            assertEquals(revision, request.getHeader("If-Match"))
            assertEquals("Bearer postal-test-session", request.getHeader("Authorization"))
            var body = JsonParser.parseString(request.body.readUtf8()).asJsonObject
            assertEquals(missing, body.has("neighborhoodNotListed"))
            if (missing) assertTrue(body["neighborhoodNotListed"].asBoolean)
            assertEquals(creating.neighborhood, body["neighborhood"].asString)
            assertTrue(body["interiorNumber"].isJsonNull)
            assertEquals("06000", body["postalCode"].asString)

            enqueueAddress(200)
            val updated =
                if (missing) repository.updateMyAddress(id, creating, revision, true).getOrThrow()
                else repository.updateMyAddress(id, creating, revision).getOrThrow()
            assertEquals(id, updated.address.id)
            request = server.takeRequest()
            assertEquals("PATCH", request.method)
            assertEquals("/api/v1/profiles/me/addresses/$id", request.path)
            assertEquals(revision, request.getHeader("If-Match"))
            body = JsonParser.parseString(request.body.readUtf8()).asJsonObject
            assertEquals(missing, body.has("neighborhoodNotListed"))
        }
    }

    private fun enqueue(body: String) {
        server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody(body))
    }

    private fun enqueueAddress(status: Int) {
        server.enqueue(
            MockResponse()
                .setResponseCode(status)
                .setHeader("Content-Type", "application/json")
                .setHeader("ETag", revision)
                .setBody(
                    """{"id":"$id","label":"Casa","recipient":"Ana López","street":"Reforma","exteriorNumber":"1","interiorNumber":null,"neighborhood":"Centro","municipality":"Cuauhtémoc","state":"Ciudad de México","postalCode":"06000","country":"MX","isDefault":false}""",
                ),
        )
    }
}
