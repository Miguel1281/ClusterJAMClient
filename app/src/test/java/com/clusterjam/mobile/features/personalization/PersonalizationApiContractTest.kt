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
    fun purchaseRegistrationUsesASeparateEndpointAndTheCurrentSelections() = runBlocking {
        MockWebServer().use { server ->
            val repository = repo(server)
            server.enqueue(response(Designs.json().replace(Designs.designId, Designs.fileId)))
            val purchase = repository.createPurchase(Designs.design.content()).getOrThrow()
            assertEquals(Designs.fileId, purchase.design.id)
            val request = server.takeRequest()
            assertEquals("POST", request.method)
            assertEquals("/api/v1/designs/purchase-drafts", request.path)
            assertEquals("Bearer customer-only", request.getHeader("Authorization"))
            val wire = JsonParser.parseString(request.body.readUtf8()).asJsonObject
            assertEquals(setOf("variantId", "templateId", "applications"), wire.keySet())
            assertEquals(Designs.design.variantId, wire["variantId"].asString)
        }
    }

    @Test
    fun sourceGeometryReadsOriginalDimensionsForEitherKindOfSelection() = runBlocking {
        MockWebServer().use { server ->
            val repository = repo(server)
            val photo = Designs.selection.copy(printVersionId = null, fileId = Designs.fileId)
            for (selection in listOf(photo, Designs.selection)) {
                server.enqueue(response("""{"widthPx":800,"heightPx":1200}"""))
                assertEquals(
                    ImageGeometry(800, 1200),
                    repository.sourceGeometry(selection).getOrThrow(),
                )
                val request = server.takeRequest()
                assertEquals("/api/v1/designs/source-geometry", request.path)
                assertEquals("Bearer customer-only", request.getHeader("Authorization"))
                val row = JsonParser.parseString(request.body.readUtf8()).asJsonObject
                val field = if (selection == photo) "fileId" else "printVersionId"
                assertEquals(setOf("zoneId", "zoneSizeId", field), row.keySet())
                assertEquals(selection.fileId ?: selection.printVersionId, row.get(field).asString)
            }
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
        assertTrue(allowed("template-options", "GET"))
        assertTrue(allowed("template-versions", "GET"))
        assertTrue(allowed("template-versions/${Designs.templateId}", "GET"))
        assertTrue(allowed("prints", "GET"))
        assertTrue(allowed("prints/${Designs.printId}", "GET"))
        assertTrue(allowed("designs", "GET"))
        assertTrue(allowed("designs", "POST"))
        assertTrue(allowed("designs/source-geometry", "POST"))
        assertFalse(allowed("designs/source-geometry"))
        assertTrue(allowed("designs/purchase-drafts", "POST"))
        assertFalse(allowed("designs/purchase-drafts", "GET"))
        assertFalse(allowed("designs/purchase-drafts", "PUT"))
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
                "template-options" to "POST",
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

    @Test
    fun templateOptionsTransformWireFormatAnd422CodesFollowFixedTemplateContract() = runBlocking {
        MockWebServer().use { server ->
            val repo = repo(server)
            val option1 =
                """{"id":"${Designs.templateId}","productId":"${Designs.product}","sizeId":1,"number":1,"active":true,"presetCode":"template-1","presetName":"Plantilla 1","presetRevision":1,"front":{"widthMm":"500","heightMm":"700"},"back":{"widthMm":"500","heightMm":"700"},"zones":[{"id":"${Designs.zoneId}","code":"front-lower","side":"FRONT","xMm":"100","yMm":"280","widthMm":"300","heightMm":"300","sizes":[{"id":"${Designs.sizeId}","label":"LARGE","widthMm":"300","heightMm":"300","surchargeCents":8000}]}]}"""
            server.enqueue(response("[$option1]"))
            val options = repo.templateOptions(Designs.product, 1).getOrThrow()
            assertEquals(1, options.size)
            assertEquals("Plantilla 1", options.single().presetName)
            assertEquals("template-1", options.single().presetCode)
            assertEquals(8000L, options.single().zones.single().defaultSize?.surchargeCents)
            val optReq = server.takeRequest()
            assertEquals("/api/v1/template-options", optReq.requestUrl?.encodedPath)
            assertEquals(Designs.product, optReq.requestUrl?.queryParameter("productId"))
            assertEquals("1", optReq.requestUrl?.queryParameter("sizeId"))

            val transform =
                ImageTransform(
                    java.math.BigDecimal("250.000"),
                    java.math.BigDecimal("430.000"),
                    java.math.BigDecimal("120.000"),
                    java.math.BigDecimal("120.000"),
                    java.math.BigDecimal("12.000"),
                )
            val withTransform =
                Designs.design
                    .content()
                    .copy(
                        applications = listOf(Designs.selection.copy(transform = transform)),
                    )
            val returnedApps =
                """[{"zoneId":"${Designs.zoneId}","zoneSizeId":"${Designs.sizeId}","printVersionId":"${Designs.printVersion}","transform":{"centerXmm":"250.000","centerYmm":"430.000","widthMm":"120.000","heightMm":"120.000","rotationDegrees":"12.000"}}]"""
            server.enqueue(response(Designs.json(applications = returnedApps)))
            val created = repo.create(withTransform).getOrThrow().design
            assertEquals(transform, created.applications.single().transform)
            val createBody =
                JsonParser.parseString(server.takeRequest().body.readUtf8()).asJsonObject
            val sentTransform =
                createBody
                    .getAsJsonArray("applications")[0]
                    .asJsonObject
                    .getAsJsonObject("transform")
            assertEquals("250.000", sentTransform.get("centerXmm").asString)
            assertEquals("430.000", sentTransform.get("centerYmm").asString)
            assertEquals("120.000", sentTransform.get("widthMm").asString)
            assertEquals("120.000", sentTransform.get("heightMm").asString)
            assertEquals("12.000", sentTransform.get("rotationDegrees").asString)

            for ((code, expected) in
                mapOf(
                    "INVALID_IMAGE_TRANSFORM" to PersonalizationFailureReason.INVALID_TRANSFORM,
                    "IMAGE_OUTSIDE_ZONE" to PersonalizationFailureReason.IMAGE_OUTSIDE_ZONE,
                    "IMAGE_ASPECT_RATIO_MISMATCH" to
                        PersonalizationFailureReason.IMAGE_ASPECT_RATIO_MISMATCH,
                )) {
                server.enqueue(
                    MockResponse()
                        .setResponseCode(422)
                        .setHeader("Content-Type", "application/problem+json")
                        .setBody(
                            """{"type":"about:blank","status":422,"title":"Unprocessable","code":"$code"}""",
                        ),
                )
                val err = repo.create(withTransform).exceptionOrNull() as PersonalizationFailure
                assertEquals(expected, err.reason)
            }
        }
    }

    @Test
    fun templateOptionsPrintsAnalysesAndTransformValidationRejectMalformedPayloads() = runBlocking {
        MockWebServer().use { server ->
            val repo = repo(server)
            // Invalid arguments never reach the network
            assertTrue(repo.templateOptions("bad-uuid", 1).isFailure)
            assertTrue(repo.templateOptions(Designs.product, 0).isFailure)
            val badTransform =
                ImageTransform(
                    java.math.BigDecimal("-1.000"),
                    java.math.BigDecimal("100.000"),
                    java.math.BigDecimal("50.000"),
                    java.math.BigDecimal("50.000"),
                    java.math.BigDecimal("0.000"),
                )
            assertTrue(
                repo
                    .create(
                        Designs.design
                            .content()
                            .copy(
                                applications =
                                    listOf(Designs.selection.copy(transform = badTransform)),
                            ),
                    )
                    .isFailure,
            )
            assertEquals(0, server.requestCount)

            // Malformed template-options responses
            val validOption =
                """{"id":"${Designs.templateId}","productId":"${Designs.product}","sizeId":1,"number":1,"active":true,"presetCode":"template-1","presetName":"Plantilla 1","presetRevision":1,"front":{"widthMm":"500","heightMm":"700"},"back":{"widthMm":"500","heightMm":"700"},"zones":[{"id":"${Designs.zoneId}","code":"front-lower","side":"FRONT","xMm":"100","yMm":"280","widthMm":"300","heightMm":"300","sizes":[{"id":"${Designs.sizeId}","label":"LARGE","widthMm":"300","heightMm":"300","surchargeCents":8000}]}]}"""
            for (badBody in
                listOf(
                    "[]",
                    "[123]",
                    "[${validOption.replace("\"active\":true", "\"active\":false")}]",
                    "[${validOption.replace(Designs.product, Designs.owner)}]",
                    "[${validOption.replace("\"sizeId\":1", "\"sizeId\":2")}]",
                    "[$validOption,$validOption]",
                )) {
                server.enqueue(response(badBody))
                val err =
                    repo.templateOptions(Designs.product, 1).exceptionOrNull()
                        as PersonalizationFailure
                assertEquals(PersonalizationFailureReason.INVALID_RESPONSE, err.reason)
            }

            // Prints with surcharge and thumbnail dimensions
            val printPage =
                """{"items":[{"id":"${Designs.printId}","name":"Sun","version":{"id":"${Designs.printVersion}","surchargeCents":2500},"thumbnail":{"id":"${Designs.fileId}","widthPx":800,"heightPx":600}}],"nextCursor":null}"""
            server.enqueue(response(printPage))
            val print = repo.prints().getOrThrow().items.single()
            assertEquals(2500L, print.surchargeCents)
            assertEquals(800, print.thumbnailWidthPx)
            assertEquals(600, print.thumbnailHeightPx)

            // Full analysis payload parsing placement & surcharges
            val fullAnalysis =
                """{"designId":"${Designs.designId}","designVersion":1,"analysis":{"currency":"MXN","diagnosticOnly":true,"personalizationSurchargeCents":10500,"applications":[{"zoneId":"${Designs.zoneId}","zoneSizeId":"${Designs.sizeId}","fileId":null,"printVersionId":"${Designs.printVersion}","side":"FRONT","imageWidthPx":800,"imageHeightPx":600,"placement":{"xMm":"190.000","yMm":"385.000","widthMm":"120.000","heightMm":"90.000","centerXmm":"250.000","centerYmm":"430.000","rotationDegrees":"15.000"},"effectiveDpi":"250","resolutionStatus":"SUFFICIENT","zoneSurchargeCents":8000,"printSurchargeCents":2500,"totalSurchargeCents":10500}]}}"""
            server.enqueue(response(fullAnalysis))
            val analysis = repo.analyze(Designs.designId).getOrThrow()
            assertEquals(10500L, analysis.surchargeCents)
            assertEquals(1, analysis.applications.size)
            val app = analysis.applications.single()
            assertEquals(800, app.imageWidthPx)
            assertEquals(600, app.imageHeightPx)
            assertEquals(15.0, app.placement.rotation, 0.001)
            assertEquals(8000L, app.zoneSurchargeCents)
            assertEquals(2500L, app.printSurchargeCents)
            assertEquals(10500L, app.totalSurchargeCents)

            // Transform parsing with default rotationDegrees=0 and malformed decimal rejections
            val defaultRotApps =
                """[{"zoneId":"${Designs.zoneId}","zoneSizeId":"${Designs.sizeId}","printVersionId":"${Designs.printVersion}","transform":{"centerXmm":"250","centerYmm":"430","widthMm":"120","heightMm":"120"}}]"""
            server.enqueue(response(Designs.json(applications = defaultRotApps)))
            val parsedDefault = repo.design(Designs.designId).getOrThrow().design
            assertEquals(0.0, parsedDefault.applications.single().transform!!.rotation, 0.001)

            for (badTransformJson in
                listOf(
                    """{"centerXmm":"1e2","centerYmm":"430","widthMm":"120","heightMm":"120"}""",
                    """{"centerXmm":"250.1234","centerYmm":"430","widthMm":"120","heightMm":"120"}""",
                    """{"centerXmm":"abc","centerYmm":"430","widthMm":"120","heightMm":"120"}""",
                    """{"centerXmm":"250","centerYmm":"430","widthMm":"0","heightMm":"120"}""",
                    """{"centerXmm":"250","centerYmm":"430","widthMm":"120","heightMm":"120","rotationDegrees":"181"}""",
                )) {
                val apps =
                    """[{"zoneId":"${Designs.zoneId}","zoneSizeId":"${Designs.sizeId}","printVersionId":"${Designs.printVersion}","transform":$badTransformJson}]"""
                server.enqueue(response(Designs.json(applications = apps)))
                val err = repo.design(Designs.designId).exceptionOrNull() as PersonalizationFailure
                assertEquals(PersonalizationFailureReason.INVALID_RESPONSE, err.reason)
            }
        }
    }
}
