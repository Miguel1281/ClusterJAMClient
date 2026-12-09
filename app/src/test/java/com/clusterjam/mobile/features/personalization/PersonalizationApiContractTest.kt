package com.clusterjam.mobile.features.personalization

import com.clusterjam.mobile.core.network.*
import com.clusterjam.mobile.features.auth.domain.model.AuthFailure
import com.clusterjam.mobile.features.personalization.data.*
import com.clusterjam.mobile.features.personalization.domain.*
import com.google.gson.JsonParser
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test
import retrofit2.Call
import retrofit2.Response

class PersonalizationApiContractTest {
    private fun response(body: String, etag: String = Designs.etag) =
        MockResponse()
            .setHeader("Content-Type", "application/json")
            .setHeader("ETag", etag)
            .setBody(body)

    private fun repo(server: MockWebServer): PersonalizationRepositoryImpl {
        val url = server.url("/").toString()
        val api =
            createRetrofit(url, protectedRequest = { isProtectedPersonalizationRequest(it, url) })
                .create(PersonalizationApi::class.java)
        val access =
            object : SessionAccess {
                override suspend fun <T> execute(
                    request: (String) -> Call<T>,
                ): Result<Response<T>> = Result.success(request("Bearer customer-only").execute())
            }
        return PersonalizationRepositoryImpl(api, access)
    }

    @Test
    fun conditionalEditsUseExactEtagAndOnlyContractFields() = runBlocking {
        MockWebServer().use { server ->
            val repo = repo(server)
            server.enqueue(response(Designs.json()))
            assertEquals(
                Designs.designId,
                repo.create(Designs.design.content()).getOrThrow().design.id,
            )
            val create = server.takeRequest()
            assertEquals("POST", create.method)
            assertEquals("/api/v1/designs", create.path)
            assertEquals("Bearer customer-only", create.getHeader("Authorization"))
            val wire = JsonParser.parseString(create.body.readUtf8()).asJsonObject
            assertEquals(setOf("variantId", "templateId", "applications"), wire.keySet())
            assertEquals(
                setOf("zoneId", "zoneSizeId", "printVersionId"),
                wire.getAsJsonArray("applications")[0].asJsonObject.keySet(),
            )
            server.enqueue(response(Designs.json(2), Designs.newTag))
            assertEquals(
                2,
                repo
                    .replace(Designs.designId, Designs.etag, Designs.design.content())
                    .getOrThrow()
                    .design
                    .version,
            )
            val edit = server.takeRequest()
            assertEquals("PUT", edit.method)
            assertEquals(Designs.etag, edit.getHeader("If-Match"))
            server.enqueue(MockResponse().setResponseCode(412).setBody("private debug details"))
            val failure =
                repo
                    .replace(Designs.designId, Designs.etag, Designs.design.content())
                    .exceptionOrNull() as PersonalizationFailure
            assertEquals(PersonalizationFailureReason.CONFLICT, failure.reason)
            assertFalse(failure.message.orEmpty().contains("private debug"))
        }
    }

    @Test
    fun invalidSourcesAndWeakEtagsNeverReachTheNetwork() = runBlocking {
        MockWebServer().use { server ->
            val repo = repo(server)
            assertTrue(
                repo
                    .replace(Designs.designId, "W/" + Designs.etag, Designs.design.content())
                    .isFailure,
            )
            assertTrue(
                repo
                    .create(
                        Designs.design
                            .content()
                            .copy(
                                applications =
                                    listOf(Designs.selection.copy(fileId = Designs.fileId)),
                            ),
                    )
                    .isFailure,
            )
            assertTrue(
                repo
                    .create(
                        Designs.design
                            .content()
                            .copy(applications = listOf(Designs.selection, Designs.selection)),
                    )
                    .isFailure,
            )
            assertEquals(0, server.requestCount)
        }
    }

    @Test
    fun uploadUsesMultipartFileAndSignedImagesRequireHttpsAndMatchingIdentity() = runBlocking {
        MockWebServer().use { server ->
            val repo = repo(server)
            server.enqueue(
                response(
                    """{"id":"${Designs.fileId}","ownerId":"${Designs.owner}","state":"DISPONIBLE","widthPx":1000,"heightPx":1000}""",
                ),
            )
            assertEquals(
                Designs.fileId,
                repo.upload(UploadImage(byteArrayOf(1, 2, 3), "image/png")).getOrThrow().id,
            )
            val upload = server.takeRequest()
            assertEquals("/api/v1/files", upload.path)
            assertTrue(upload.getHeader("Content-Type").orEmpty().startsWith("multipart/form-data"))
            assertTrue(upload.body.readUtf8().contains("name=\"file\""))
            server.enqueue(
                response(
                    """{"fileId":"${Designs.fileId}","expiresAt":"2099-01-01T00:00:00Z","downloadUrl":"https://storage.example.com/private?signature=redacted"}""",
                ),
            )
            val link = repo.fileImage(Designs.fileId).getOrThrow()
            assertEquals("/api/v1/files/${Designs.fileId}/download-urls", server.takeRequest().path)
            assertFalse(link.toString().contains("signature="))
            server.enqueue(
                response(
                    """{"fileId":"${Designs.fileId}","expiresAt":"2099-01-01T00:00:00Z","downloadUrl":"http://storage.example.com/private"}""",
                ),
            )
            assertTrue(repo.fileImage(Designs.fileId).isFailure)
            server.enqueue(
                response(
                    """{"fileId":"${Designs.printId}","expiresAt":"2099-01-01T00:00:00Z","downloadUrl":"https://storage.example.com/private"}""",
                ),
            )
            assertTrue(repo.fileImage(Designs.fileId).isFailure)
        }
    }

    @Test
    fun sharedSessionFailuresPreserveConflictAndRejectIncompleteReadyPreviews() = runBlocking {
        MockWebServer().use { server ->
            val api =
                createRetrofit(server.url("/").toString()).create(PersonalizationApi::class.java)
            val access =
                object : SessionAccess {
                    override suspend fun <T> execute(
                        request: (String) -> Call<T>,
                    ): Result<Response<T>> =
                        Result.failure(AuthFailure("PRECONDITION_FAILED", status = 412))
                }
            val repo = PersonalizationRepositoryImpl(api, access)
            assertEquals(
                PersonalizationFailureReason.CONFLICT,
                (repo.design(Designs.designId).exceptionOrNull() as PersonalizationFailure).reason,
            )
            server.enqueue(
                response(
                    """{"designId":"${Designs.designId}","designVersion":1,"status":"READY","front":null,"back":null}""",
                ),
            )
            assertTrue(repo(server).previews(Designs.designId).isFailure)
        }
    }

    @Test
    fun bearerScopeAllowsOnlyPublicCustomerOperationsAtTheConfiguredHost() {
        val base = "https://gateway.example.com/"
        fun allowed(path: String, method: String = "GET", host: String = base): Boolean {
            val body = if (method in setOf("PUT", "POST")) "{}".toRequestBody() else null
            return isProtectedPersonalizationRequest(
                Request.Builder().url(host + "api/v1/" + path).method(method, body).build(),
                base,
            )
        }
        assertTrue(allowed("template-versions", "GET"))
        assertTrue(allowed("template-versions/${Designs.templateId}", "GET"))
        assertTrue(allowed("prints", "GET"))
        assertTrue(allowed("prints/${Designs.printId}", "GET"))
        assertTrue(allowed("designs", "GET"))
        assertTrue(allowed("designs", "POST"))
        assertTrue(allowed("designs/${Designs.designId}", "GET"))
        assertTrue(allowed("designs/${Designs.designId}", "PUT"))
        assertTrue(allowed("designs/${Designs.designId}/copies", "POST"))
        assertTrue(allowed("designs/${Designs.designId}/analyses", "POST"))
        assertTrue(allowed("designs/${Designs.designId}/previews", "GET"))
        assertTrue(allowed("designs/${Designs.designId}/previews/FRONT/download-urls", "POST"))
        assertTrue(allowed("designs/${Designs.designId}/previews/BACK/download-urls", "POST"))
        assertTrue(allowed("files", "POST"))
        assertTrue(allowed("files/${Designs.fileId}", "GET"))
        assertTrue(allowed("files/${Designs.fileId}/download-urls", "POST"))
        assertTrue(
            allowed(
                "prints/${Designs.printId}/versions/${Designs.printVersion}/thumbnail/download-urls",
                "POST",
            ),
        )
        listOf(
                "unknown" to "GET",
                "template-versions" to "POST",
                "template-versions/${Designs.templateId}" to "POST",
                "template-versions/${Designs.templateId}/extra" to "GET",
                "prints" to "POST",
                "prints/${Designs.printId}" to "POST",
                "prints/${Designs.printId}/versions/bad/thumbnail/download-urls" to "POST",
                "prints/${Designs.printId}/other/${Designs.printVersion}/thumbnail/download-urls" to
                    "POST",
                "prints/${Designs.printId}/versions/${Designs.printVersion}/other/download-urls" to
                    "POST",
                "prints/${Designs.printId}/versions/${Designs.printVersion}/thumbnail/download-urls" to
                    "GET",
                "files" to "GET",
                "files/${Designs.fileId}" to "POST",
                "files/${Designs.fileId}/download-urls" to "GET",
                "files/${Designs.fileId}/other" to "POST",
                "designs/${Designs.designId}/copies" to "GET",
                "designs/${Designs.designId}/previews" to "POST",
                "designs/${Designs.designId}/previews/SIDE/download-urls" to "POST",
                "designs/${Designs.designId}/previews/FRONT/download-urls" to "GET",
                "designs/${Designs.designId}/other/FRONT/download-urls" to "POST",
                "designs/${Designs.designId}/previews/FRONT/other" to "POST",
                "other/${Designs.designId}" to "GET",
                "internal/designs/${Designs.designId}" to "POST",
                "admin/prints" to "POST",
                "designs/not-a-uuid" to "POST",
                "profiles/me" to "POST",
                "designs/${Designs.designId}/freezes" to "POST",
            )
            .forEach { (path, method) -> assertFalse(allowed(path, method)) }
        assertFalse(allowed("", "GET"))
        assertFalse(allowed("designs/${Designs.designId}", host = "https://storage.example.com/"))
        assertFalse(allowed("designs/${Designs.designId}", "DELETE"))
    }
}
