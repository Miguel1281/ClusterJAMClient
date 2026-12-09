package com.clusterjam.mobile.features.personalization

import com.clusterjam.mobile.core.network.*
import com.clusterjam.mobile.features.auth.domain.model.AuthFailure
import com.clusterjam.mobile.features.personalization.data.*
import com.clusterjam.mobile.features.personalization.domain.*
import com.google.gson.*
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.mockwebserver.*
import org.junit.Assert.*
import org.junit.Test
import retrofit2.Call
import retrofit2.HttpException
import retrofit2.Response

class PersonalizationResponsesTest {
    private fun repo(
        server: MockWebServer,
        error: Exception? = null,
    ): PersonalizationRepositoryImpl {
        val api = createRetrofit(server.url("/").toString()).create(PersonalizationApi::class.java)
        val session =
            object : SessionAccess {
                override suspend fun <T> execute(
                    request: (String) -> Call<T>,
                ): Result<Response<T>> =
                    if (error == null) Result.success(request("Bearer customer").execute())
                    else Result.failure(error)
            }
        return PersonalizationRepositoryImpl(api, session)
    }

    private fun response(json: String, status: Int = 200) =
        MockResponse()
            .setResponseCode(status)
            .setHeader("Content-Type", "application/json")
            .setHeader("ETag", Designs.etag)
            .setBody(json)

    private fun json(text: String) = JsonParser.parseString(text).asJsonObject

    private fun page(item: String) = """{"items":[$item],"nextCursor":"next-page"}"""

    private val header =
        """{"id":"${Designs.templateId}","productId":"${Designs.product}","sizeId":1,"number":1,"active":true}"""
    private val template =
        """{"id":"${Designs.templateId}","productId":"${Designs.product}","sizeId":1,"number":1,"active":true,"front":{"widthMm":"500","heightMm":"650"},"back":{"widthMm":"500","heightMm":"650"},"zones":[{"id":"${Designs.zoneId}","code":"PECHO","side":"FRONT","xMm":"150","yMm":"180","widthMm":"200","heightMm":"260","sizes":[{"id":"${Designs.sizeId}","label":"SMALL","widthMm":"120","heightMm":"160"}]}]}"""
    private val print =
        """{"id":"${Designs.printId}","name":"JAM","version":{"id":"${Designs.printVersion}"},"thumbnail":{"id":"${Designs.fileId}"}}"""
    private val signed =
        """{"fileId":"${Designs.fileId}","downloadUrl":"https://images.example.test/a?sig=private","expiresAt":"2099-01-01T00:00:00Z"}"""
    private val previews =
        """{"designId":"${Designs.designId}","designVersion":1,"status":"READY","front":{"id":"${Designs.fileId}"},"back":{"id":"${Designs.fileId}"}}"""
    private val analysis =
        """{"designId":"${Designs.designId}","designVersion":1,"analysis":{"currency":"MXN","diagnosticOnly":true,"personalizationSurchargeCents":1000,"applications":[{"resolutionStatus":"SUFFICIENT"}]}}"""

    private fun assertReason(
        result: Result<*>,
        reason: PersonalizationFailureReason = PersonalizationFailureReason.INVALID_RESPONSE,
    ) {
        assertEquals(reason, (result.exceptionOrNull() as PersonalizationFailure).reason)
    }

    @Test
    fun discoveryAndLibraryUsePagedPublicEndpointsAndValidateTemplateGeometry() = runBlocking {
        MockWebServer().use { server ->
            val repo = repo(server)
            server.enqueue(response(page(header)))
            assertEquals(
                "next-page",
                repo.templates(Designs.product, 1, "previous").getOrThrow().nextCursor,
            )
            val request = server.takeRequest()
            assertEquals("/api/v1/template-versions", request.requestUrl?.encodedPath)
            assertEquals(Designs.product, request.requestUrl?.queryParameter("productId"))
            assertEquals("previous", request.requestUrl?.queryParameter("cursor"))
            assertEquals("20", request.requestUrl?.queryParameter("limit"))
            server.enqueue(response(template))
            val fetched = repo.template(Designs.templateId).getOrThrow()
            assertEquals(Designs.zone, fetched.zones.single())
            assertEquals(500.0, fetched.dimensions(DesignSide.BACK).width, 0.0)
            server.takeRequest()
            server.enqueue(response(page(print)))
            assertEquals(Designs.print, repo.prints("previous").getOrThrow().items.single())
            assertEquals("/api/v1/prints?cursor=previous&limit=20", server.takeRequest().path)
            server.enqueue(response(page(Designs.json())))
            val summary = repo.designs().getOrThrow().items.single()
            assertEquals(Designs.designId, summary.id)
            assertTrue(summary.applications.isEmpty())
            server.takeRequest()
            Unit
        }
    }

    @Test
    fun templateRejectsInactiveDiscoveryAndMismatchedProductOrSize() = runBlocking {
        MockWebServer().use { server ->
            val repo = repo(server)
            for (bad in
                listOf(
                    header.replace("true", "false"),
                    header.replace(Designs.product, Designs.owner),
                    header.replace("\"sizeId\":1", "\"sizeId\":2"),
                )) {
                server.enqueue(response(page(bad)))
                assertReason(repo.templates(Designs.product, 1))
            }
            assertReason(repo.templates(Designs.product, 0))
            assertReason(repo.templates("invalid", 1))
            assertReason(repo.prints(" "))
            assertReason(repo.designs("x".repeat(257)))
            assertEquals(3, server.requestCount)
        }
    }

    @Test
    fun malformedGeometryAndDuplicateZonesNeverReachTheEditor() = runBlocking {
        MockWebServer().use { server ->
            val repo = repo(server)
            val cases =
                listOf<(JsonObject) -> Unit>(
                    { it.addProperty("id", Designs.fileId) },
                    { it.getAsJsonObject("front").addProperty("widthMm", "NaN") },
                    { it.getAsJsonObject("front").addProperty("heightMm", "0") },
                    { it.getAsJsonObject("front").addProperty("widthMm", "10001") },
                    { it.getAsJsonArray("zones")[0].asJsonObject.addProperty("xMm", "-1") },
                    { it.getAsJsonArray("zones")[0].asJsonObject.addProperty("xMm", "450") },
                    { it.getAsJsonArray("zones")[0].asJsonObject.addProperty("yMm", "640") },
                    {
                        it.getAsJsonArray("zones")[0]
                            .asJsonObject
                            .getAsJsonArray("sizes")[0]
                            .asJsonObject
                            .addProperty("widthMm", "300")
                    },
                    {
                        it.getAsJsonArray("zones")[0]
                            .asJsonObject
                            .getAsJsonArray("sizes")[0]
                            .asJsonObject
                            .addProperty("heightMm", "300")
                    },
                    {
                        it.getAsJsonArray("zones")[0]
                            .asJsonObject
                            .getAsJsonArray("sizes")[0]
                            .asJsonObject
                            .addProperty("label", "CUSTOM")
                    },
                    { it.getAsJsonArray("zones").add(it.getAsJsonArray("zones")[0].deepCopy()) },
                    {
                        val sizes =
                            it.getAsJsonArray("zones")[0].asJsonObject.getAsJsonArray("sizes")
                        sizes.add(sizes[0].deepCopy())
                    },
                )
            for (change in cases) {
                val malformed = json(template).apply(change)
                server.enqueue(response(malformed.toString()))
                assertReason(repo.template(Designs.templateId))
            }
            val back =
                json(template).apply {
                    getAsJsonArray("zones")[0].asJsonObject.addProperty("side", "BACK")
                }
            server.enqueue(response(back.toString()))
            assertEquals(
                DesignSide.BACK,
                repo.template(Designs.templateId).getOrThrow().zones.single().side,
            )
        }
    }

    @Test
    fun copiesMustHaveANewIdentityAndDraftStateAndUploadedSourcesRoundTrip() = runBlocking {
        MockWebServer().use { server ->
            val repo = repo(server)
            server.enqueue(response(Designs.json().replace(Designs.designId, Designs.fileId)))
            assertEquals(Designs.fileId, repo.copy(Designs.designId).getOrThrow().design.id)
            assertEquals("/api/v1/designs/${Designs.designId}/copies", server.takeRequest().path)
            server.enqueue(response(Designs.json()))
            assertReason(repo.copy(Designs.designId))
            server.enqueue(
                response(
                    Designs.json()
                        .replace(Designs.designId, Designs.fileId)
                        .replace("BORRADOR", "CONGELADO"),
                ),
            )
            assertReason(repo.copy(Designs.designId))
            val fileSelection =
                """[{"zoneId":"${Designs.zoneId}","zoneSizeId":"${Designs.sizeId}","fileId":"${Designs.fileId}"}]"""
            server.enqueue(response(Designs.json(applications = fileSelection)))
            val content =
                Designs.design
                    .content()
                    .copy(
                        applications =
                            listOf(
                                Designs.selection.copy(
                                    fileId = Designs.fileId,
                                    printVersionId = null,
                                ),
                            ),
                    )
            assertEquals(
                Designs.fileId,
                repo.create(content).getOrThrow().design.applications.single().fileId,
            )
            server.takeRequest()
            server.takeRequest()
            val wire =
                json(server.takeRequest().body.readUtf8())
                    .getAsJsonArray("applications")[0]
                    .asJsonObject
            assertTrue(wire.has("fileId"))
            assertFalse(wire.has("printVersionId"))
        }
    }

    @Test
    fun revisionsRejectWrongIdentityMissingEtagAndChangedContent() = runBlocking {
        MockWebServer().use { server ->
            val repo = repo(server)
            server.enqueue(response(Designs.json()).removeHeader("ETag"))
            assertReason(repo.design(Designs.designId))
            server.enqueue(response(Designs.json()).setHeader("ETag", "W/" + Designs.etag))
            assertReason(repo.design(Designs.designId))
            server.enqueue(response(Designs.json().replace(Designs.designId, Designs.fileId)))
            assertReason(repo.design(Designs.designId))
            for (bad in
                listOf(
                    Designs.json().replace(Designs.variant, Designs.owner),
                    Designs.json().replace(Designs.templateId, Designs.owner),
                    Designs.json().replace("BORRADOR", "CONGELADO"),
                    Designs.json(applications = "[]"),
                )) {
                server.enqueue(response(bad))
                assertReason(repo.create(Designs.design.content()))
            }
            for (bad in
                listOf(
                    "{}",
                    Designs.json().replace("\"version\":1", "\"version\":1.5"),
                    Designs.json().replace("\"version\":1", "\"version\":2147483648"),
                    Designs.json().replace("BORRADOR", "OTHER"),
                    Designs.json().replace(Designs.zoneId, "bad"),
                )) {
                server.enqueue(response(bad))
                assertReason(repo.design(Designs.designId))
            }
            server.enqueue(MockResponse().setResponseCode(204))
            assertReason(repo.design(Designs.designId))
        }
    }

    @Test
    fun previewsAndAnalysisAreDiagnosticAndBoundToTheExpectedDesign() = runBlocking {
        MockWebServer().use { server ->
            val repo = repo(server)
            server.enqueue(response(previews))
            assertTrue(repo.previews(Designs.designId).getOrThrow().ready)
            assertEquals("/api/v1/designs/${Designs.designId}/previews", server.takeRequest().path)
            server.enqueue(
                response(
                    previews
                        .replace("READY", "PENDING")
                        .replace("{\"id\":\"${Designs.fileId}\"}", "null"),
                ),
            )
            assertFalse(repo.previews(Designs.designId).getOrThrow().ready)
            server.takeRequest()
            server.enqueue(response(analysis))
            assertEquals(
                listOf("SUFFICIENT"),
                repo.analyze(Designs.designId).getOrThrow().resolutionStatuses,
            )
            assertEquals("/api/v1/designs/${Designs.designId}/analyses", server.takeRequest().path)
            for (bad in
                listOf(
                    analysis.replace(Designs.designId, Designs.owner),
                    analysis.replace("MXN", "USD"),
                    analysis.replace("true", "false"),
                    analysis.replace("1000", "-1"),
                    analysis.replace("1000", "9007199254740992"),
                )) {
                server.enqueue(response(bad))
                assertReason(repo.analyze(Designs.designId))
            }
            for (bad in
                listOf(
                    previews.replace(Designs.designId, Designs.owner),
                    previews.replace("READY", "OTHER"),
                )) {
                server.enqueue(response(bad))
                assertReason(repo.previews(Designs.designId))
            }
        }
    }

    @Test
    fun signedUrlsForPrintsAndBothPreviewsUseScopedOperations() = runBlocking {
        MockWebServer().use { server ->
            val repo = repo(server)
            server.enqueue(response(signed))
            assertEquals(Designs.fileId, repo.printImage(Designs.print).getOrThrow().fileId)
            assertEquals(
                "/api/v1/prints/${Designs.printId}/versions/${Designs.printVersion}/thumbnail/download-urls",
                server.takeRequest().path,
            )
            for (side in DesignSide.entries) {
                server.enqueue(response(signed))
                assertTrue(repo.previewImage(Designs.designId, side, Designs.fileId).isSuccess)
                assertEquals(
                    "/api/v1/designs/${Designs.designId}/previews/${side.name}/download-urls",
                    server.takeRequest().path,
                )
            }
            for (url in
                listOf(
                    "ftp://images.example.test/a",
                    "https://user:password@images.example.test/a",
                    "https://images.example.test/a#private",
                    "not-a-url",
                )) {
                server.enqueue(
                    response(json(signed).apply { addProperty("downloadUrl", url) }.toString()),
                )
                assertReason(repo.fileImage(Designs.fileId))
            }
            for (expiry in listOf("2000-01-01T00:00:00Z", "invalid")) {
                server.enqueue(
                    response(json(signed).apply { addProperty("expiresAt", expiry) }.toString()),
                )
                assertReason(repo.fileImage(Designs.fileId))
            }
        }
    }

    @Test
    fun invalidUploadsDoNotSendRequestsAndProcessingUploadsAreUnavailable() = runBlocking {
        MockWebServer().use { server ->
            val repo = repo(server)
            for (image in
                listOf(
                    UploadImage(byteArrayOf(), "image/png"),
                    UploadImage(ByteArray(10_000_001), "image/png"),
                    UploadImage(byteArrayOf(1), "image/gif"),
                )) assertReason(repo.upload(image), PersonalizationFailureReason.INVALID_IMAGE)
            assertEquals(0, server.requestCount)
            val upload =
                """{"id":"${Designs.fileId}","ownerId":"${Designs.owner}","widthPx":100,"heightPx":200,"state":"DISPONIBLE"}"""
            server.enqueue(response(upload))
            assertEquals(
                200,
                repo.upload(UploadImage(byteArrayOf(1), "image/jpeg")).getOrThrow().height,
            )
            assertTrue(server.takeRequest().body.readUtf8().contains("filename=\"image.jpg\""))
            server.enqueue(response(upload.replace("DISPONIBLE", "PENDIENTE")))
            assertReason(
                repo.upload(UploadImage(byteArrayOf(1), "image/png")),
                PersonalizationFailureReason.UNAVAILABLE,
            )
        }
    }

    @Test
    fun problemResponsesHaveStableSafeFailureReasons() = runBlocking {
        MockWebServer().use { server ->
            val repo = repo(server)
            val statuses =
                mapOf(
                    401 to PersonalizationFailureReason.SESSION,
                    403 to PersonalizationFailureReason.SESSION,
                    404 to PersonalizationFailureReason.NOT_FOUND,
                    412 to PersonalizationFailureReason.CONFLICT,
                    428 to PersonalizationFailureReason.CONFLICT,
                    400 to PersonalizationFailureReason.INCOMPATIBLE,
                    413 to PersonalizationFailureReason.INCOMPATIBLE,
                    415 to PersonalizationFailureReason.INCOMPATIBLE,
                    422 to PersonalizationFailureReason.INCOMPATIBLE,
                    500 to PersonalizationFailureReason.UNAVAILABLE,
                )
            for ((status, reason) in statuses) {
                server.enqueue(response("{}", status))
                assertReason(repo.design(Designs.designId), reason)
            }
            for ((code, reason) in
                mapOf(
                    "DESIGN_NOT_EDITABLE" to PersonalizationFailureReason.FROZEN,
                    "DESIGN_VERSION_LIMIT" to PersonalizationFailureReason.CONFLICT,
                    "OTHER" to PersonalizationFailureReason.INCOMPATIBLE,
                )) {
                server.enqueue(
                    response(
                        """{"type":"about:blank","status":409,"title":"Conflict","code":"$code"}""",
                        409,
                    ),
                )
                assertReason(repo.design(Designs.designId), reason)
            }
            for ((error, reason) in
                listOf(
                    AuthFailure("NETWORK_ERROR") to PersonalizationFailureReason.NETWORK,
                    AuthFailure("SESSION_EXPIRED") to PersonalizationFailureReason.SESSION,
                    AuthFailure("DENIED", status = 403) to PersonalizationFailureReason.SESSION,
                    IOException("private network message") to PersonalizationFailureReason.NETWORK,
                    IllegalArgumentException("private") to
                        PersonalizationFailureReason.INVALID_RESPONSE,
                    HttpException(Response.error<JsonObject>(404, "{}".toResponseBody())) to
                        PersonalizationFailureReason.NOT_FOUND,
                )) {
                assertReason(repo(server, error).design(Designs.designId), reason)
            }
            try {
                repo(server, CancellationException("cancelled")).design(Designs.designId)
                fail("Cancellation must propagate")
            } catch (_: CancellationException) {}
        }
    }
}
