package com.clusterjam.mobile.features.payments

import com.clusterjam.mobile.core.network.SessionAccess
import com.clusterjam.mobile.core.network.createRetrofit
import com.clusterjam.mobile.core.network.isProtectedPaymentsRequest
import com.clusterjam.mobile.features.payments.data.*
import com.clusterjam.mobile.features.payments.domain.*
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test
import retrofit2.Call
import retrofit2.Response

class PaymentApiContractTest {
    private val id = "11111111-1111-4111-8111-111111111111"

    @Test
    fun apiReadsOwnedServerAmountAndObtainsAnEphemeralSecret() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val url = server.url("/").toString()
            val api =
                createRetrofit(url, protectedRequest = { isProtectedPaymentsRequest(it, url) })
                    .create(PaymentApiService::class.java)
            val access =
                object : SessionAccess {
                    override suspend fun <T> execute(
                        request: (String) -> Call<T>,
                    ): Result<Response<T>> = Result.success(request("Bearer test-token").execute())
                }
            val repo = PaymentRepositoryImpl(api, access)
            server.enqueue(
                MockResponse()
                    .setHeader("Content-Type", "application/json")
                    .setBody(
                        """{"paymentId":"$id","orderId":"22222222-2222-4222-8222-222222222222","amountCents":59900,"currency":"MXN","status":"PENDIENTE","refundStatus":null}""",
                    ),
            )
            assertEquals(59_900L, repo.summary(id).getOrThrow().amountCents)
            val first = server.takeRequest()
            assertEquals("/api/v1/payments/$id", first.path)
            assertEquals("Bearer test-token", first.getHeader("Authorization"))
            server.enqueue(
                MockResponse()
                    .setHeader("Content-Type", "application/json")
                    .setBody("""{"paymentId":"$id","clientSecret":"pi_example_secret_example"}"""),
            )
            val launch = repo.prepare(id).getOrThrow()
            assertEquals("/api/v1/payments/$id/client-secret", server.takeRequest().path)
            assertFalse(launch.toString().contains(launch.clientSecret))
            server.enqueue(MockResponse().setResponseCode(409).setBody("private-provider-error"))
            val failure = repo.prepare(id).exceptionOrNull() as PaymentFailure
            assertEquals(PaymentFailureReason.NOT_PAYABLE, failure.reason)
            assertFalse(failure.message.orEmpty().contains("private-provider-error"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun bearerScopeRejectsOtherHostsInternalRoutesAndMutations() {
        val base = "https://api.example.com/"
        fun allowed(url: String, mutation: Boolean = false): Boolean {
            val builder = Request.Builder().url(url)
            if (mutation) builder.delete()
            return isProtectedPaymentsRequest(builder.build(), base)
        }
        assertTrue(allowed(base + "api/v1/payments/$id"))
        assertTrue(allowed(base + "api/v1/payments/$id/client-secret"))
        assertFalse(allowed("https://stripe.com/api/v1/payments/$id"))
        assertFalse(allowed(base + "api/v1/internal/payments/$id"))
        assertFalse(allowed(base + "api/v1/payments/$id", true))
        assertFalse(allowed(base + "api/v1/payments/other"))
    }
}
