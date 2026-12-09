package com.clusterjam.mobile.features.personalization.data

import com.clusterjam.mobile.core.network.IsoInstantParser
import com.clusterjam.mobile.core.network.ProblemDetailsParser
import com.clusterjam.mobile.core.network.SessionAccess
import com.clusterjam.mobile.features.auth.domain.model.AuthFailure
import com.clusterjam.mobile.features.personalization.domain.*
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.Call
import retrofit2.HttpException
import retrofit2.Response

class PersonalizationRepositoryImpl(
    private val api: PersonalizationApi,
    private val session: SessionAccess,
) : PersonalizationRepository {
    override suspend fun templates(productId: String, sizeId: Int, cursor: String?) = capture {
        id(productId)
        require(sizeId in 1..32767)
        cursor(cursor)
        val response = request { api.templates(it, productId, sizeId, cursor) }
        page(body(response)) { value ->
            TemplateHeader(
                    value.uuid("id"),
                    value.uuid("productId"),
                    value.integer("sizeId", 1, 32767).toInt(),
                    value.integer("number", 1).toInt(),
                )
                .also {
                    if (
                        !it.productId.equals(productId, true) ||
                            it.sizeId != sizeId ||
                            !value.flag("active")
                    )
                        invalid()
                }
        }
    }

    override suspend fun template(id: String) = capture {
        id(id)
        val value = body(request { api.template(it, id) })
        val front = value.objectValue("front").dimensions()
        val back = value.objectValue("back").dimensions()
        val zones =
            value.objects("zones").map { z ->
                val side = DesignSide.valueOf(z.text("side"))
                val bounds = if (side == DesignSide.FRONT) front else back
                val zone =
                    PrintZone(
                        z.uuid("id"),
                        z.text("code"),
                        side,
                        z.decimal("xMm", true),
                        z.decimal("yMm", true),
                        z.decimal("widthMm"),
                        z.decimal("heightMm"),
                        z.objects("sizes").map { size ->
                            ZoneSize(
                                size.uuid("id"),
                                size.text("label").also {
                                    require(it in setOf("SMALL", "MEDIUM", "LARGE"))
                                },
                                size.decimal("widthMm"),
                                size.decimal("heightMm"),
                            )
                        },
                    )
                if (
                    zone.x + zone.width > bounds.width + 0.000001 ||
                        zone.y + zone.height > bounds.height + 0.000001 ||
                        zone.sizes.any { it.widthMm > zone.width || it.heightMm > zone.height } ||
                        zone.sizes.map { it.id }.distinct().size != zone.sizes.size
                )
                    invalid()
                zone
            }
        if (zones.size > 20 || zones.map { it.id }.distinct().size != zones.size) invalid()
        DesignTemplate(
                value.uuid("id"),
                value.uuid("productId"),
                value.integer("sizeId", 1, 32767).toInt(),
                value.integer("number", 1).toInt(),
                value.flag("active"),
                front,
                back,
                zones,
            )
            .also { if (!it.id.equals(id, true)) invalid() }
    }

    override suspend fun prints(cursor: String?) = capture {
        cursor(cursor)
        page(body(request { api.prints(it, cursor) })) { value ->
            PrintArtwork(
                value.uuid("id"),
                value.text("name"),
                value.objectValue("version").uuid("id"),
                value.objectValue("thumbnail").uuid("id"),
            )
        }
    }

    override suspend fun designs(cursor: String?) = capture {
        cursor(cursor)
        page(body(request { api.designs(it, cursor) })) { saved(it, summary = true) }
    }

    override suspend fun design(id: String) = capture {
        id(id)
        revision(request { api.design(it, id) }).also {
            if (!it.design.id.equals(id, true)) invalid()
        }
    }

    override suspend fun create(content: DesignContent) = capture {
        revision(request { api.create(it, content.wire()) }).also {
            verifyContent(it.design, content)
        }
    }

    override suspend fun replace(id: String, etag: String, content: DesignContent) = capture {
        id(id)
        strongEtag(etag)
        revision(request { api.replace(it, id, etag, content.wire()) }).also {
            if (!it.design.id.equals(id, true)) invalid()
            verifyContent(it.design, content)
        }
    }

    override suspend fun copy(id: String) = capture {
        id(id)
        revision(request { api.copy(it, id) }).also {
            if (it.design.id.equals(id, true) || it.design.status != DesignStatus.BORRADOR)
                invalid()
        }
    }

    override suspend fun upload(image: UploadImage) = capture {
        if (
            image.bytes.isEmpty() ||
                image.bytes.size > 10_000_000 ||
                image.mimeType !in setOf("image/png", "image/jpeg")
        )
            throw PersonalizationFailure(PersonalizationFailureReason.INVALID_IMAGE)
        val extension = if (image.mimeType == "image/png") "png" else "jpg"
        val part =
            MultipartBody.Part.createFormData(
                "file",
                "image." + extension,
                image.bytes.toRequestBody(image.mimeType.toMediaType()),
            )
        val value = body(request { api.upload(it, part) })
        if (value.text("state") != "DISPONIBLE")
            throw PersonalizationFailure(PersonalizationFailureReason.UNAVAILABLE)
        OriginalImage(
            value.uuid("id"),
            value.uuid("ownerId"),
            value.integer("widthPx", 1, 8192).toInt(),
            value.integer("heightPx", 1, 8192).toInt(),
        )
    }

    override suspend fun fileImage(id: String) = capture {
        id(id)
        signed(body(request { api.fileImage(it, id) }), id)
    }

    override suspend fun printImage(print: PrintArtwork) = capture {
        id(print.id)
        id(print.versionId)
        signed(body(request { api.printImage(it, print.id, print.versionId) }), print.thumbnailId)
    }

    override suspend fun previews(id: String) = capture {
        id(id)
        val value = body(request { api.previews(it, id) })
        if (!value.uuid("designId").equals(id, true)) invalid()
        val ready =
            value.text("status").also { require(it in setOf("PENDING", "READY")) } == "READY"
        val front = value.optionalObject("front")?.uuid("id")
        val back = value.optionalObject("back")?.uuid("id")
        if (ready && (front == null || back == null)) invalid()
        DesignPreviews(id, value.integer("designVersion", 1).toInt(), ready, front, back)
    }

    override suspend fun previewImage(id: String, side: DesignSide, expectedFileId: String) =
        capture {
            id(id)
            id(expectedFileId)
            signed(body(request { api.previewImage(it, id, side.name) }), expectedFileId)
        }

    override suspend fun analyze(id: String) = capture {
        id(id)
        val value = body(request { api.analyze(it, id) })
        val analysis = value.objectValue("analysis")
        if (
            !value.uuid("designId").equals(id, true) ||
                analysis.text("currency") != "MXN" ||
                !analysis.flag("diagnosticOnly")
        )
            invalid()
        DesignAnalysis(
            id,
            value.integer("designVersion", 1).toInt(),
            analysis.integer("personalizationSurchargeCents", 0, 9_007_199_254_740_991),
            analysis.objects("applications").map { it.text("resolutionStatus") },
        )
    }

    private suspend fun request(call: (String) -> Call<JsonObject>): Response<JsonObject> {
        val response = session.execute(call).getOrThrow()
        if (!response.isSuccessful) {
            val problem = ProblemDetailsParser().parse(response.errorBody())
            throw status(response.code(), problem?.code)
        }
        return response
    }

    private fun body(response: Response<JsonObject>): JsonObject = response.body() ?: invalid()

    private fun revision(response: Response<JsonObject>) =
        DesignRevision(saved(body(response)), strongEtag(response.headers()["ETag"] ?: invalid()))

    private fun saved(value: JsonObject, summary: Boolean = false): SavedDesign {
        val selections =
            if (summary) emptyList()
            else
                value.objects("applications").map { row ->
                    DesignSelection(
                            row.uuid("zoneId"),
                            row.uuid("zoneSizeId"),
                            row.optionalId("fileId"),
                            row.optionalId("printVersionId"),
                        )
                        .also(::selection)
                }
        if (selections.size > 20 || selections.map { it.zoneId }.distinct().size != selections.size)
            invalid()
        return SavedDesign(
            value.uuid("id"),
            value.uuid("ownerId"),
            value.uuid("variantId"),
            value.uuid("templateId"),
            DesignStatus.valueOf(value.text("state")),
            value.integer("version", 1).toInt(),
            selections,
            value.optionalId("frontPreviewId"),
            value.optionalId("backPreviewId"),
        )
    }

    private fun signed(value: JsonObject, expected: String): SignedDesignImage {
        val file = value.uuid("fileId")
        if (!file.equals(expected, true)) invalid()
        val raw = value.text("downloadUrl")
        val url = raw.toHttpUrlOrNull() ?: invalid()
        val expiration = IsoInstantParser.parseEpochMillis(value.text("expiresAt")) ?: invalid()
        if (
            url.scheme != "https" ||
                url.username.isNotEmpty() ||
                url.password.isNotEmpty() ||
                url.fragment != null ||
                expiration <= System.currentTimeMillis()
        )
            invalid()
        return SignedDesignImage(file, raw, expiration)
    }

    private fun DesignContent.wire(): JsonObject {
        id(variantId)
        id(templateId)
        if (
            applications.size > 20 ||
                applications.map { it.zoneId }.distinct().size != applications.size
        )
            invalid()
        val rows = JsonArray()
        applications.forEach { selected ->
            selection(selected)
            rows.add(
                JsonObject().apply {
                    addProperty("zoneId", selected.zoneId)
                    addProperty("zoneSizeId", selected.zoneSizeId)
                    selected.fileId?.let { addProperty("fileId", it) }
                    selected.printVersionId?.let { addProperty("printVersionId", it) }
                },
            )
        }
        return JsonObject().apply {
            addProperty("variantId", variantId)
            addProperty("templateId", templateId)
            add("applications", rows)
        }
    }

    private fun verifyContent(design: SavedDesign, content: DesignContent) {
        if (
            design.status != DesignStatus.BORRADOR ||
                design.variantId != content.variantId.lowercase() ||
                design.templateId != content.templateId.lowercase() ||
                !equivalentSelections(design.applications, content.applications)
        )
            invalid()
    }

    private fun selection(value: DesignSelection) {
        id(value.zoneId)
        id(value.zoneSizeId)
        value.fileId?.let(::id)
        value.printVersionId?.let(::id)
        if ((value.fileId == null) == (value.printVersionId == null)) invalid()
    }

    private fun <T> page(value: JsonObject, mapper: (JsonObject) -> T) =
        DesignPage(
            value.objects("items").map(mapper),
            value
                .get("nextCursor")
                ?.takeUnless { it.isJsonNull }
                ?.let { it.asString.also(::cursor) },
        )

    private fun cursor(value: String?) {
        if (value != null && (value.isBlank() || value.length > 256)) invalid()
    }

    private fun id(value: String) {
        if (!validDesignId(value)) invalid()
    }

    private fun strongEtag(value: String): String {
        if (!Regex("^\"[0-9a-f]{64}\"$").matches(value)) invalid()
        return value
    }

    private fun invalid(): Nothing =
        throw PersonalizationFailure(PersonalizationFailureReason.INVALID_RESPONSE)

    private fun status(code: Int, problemCode: String? = null) =
        PersonalizationFailure(
            when (code) {
                401,
                403 -> PersonalizationFailureReason.SESSION
                404 -> PersonalizationFailureReason.NOT_FOUND
                412,
                428 -> PersonalizationFailureReason.CONFLICT
                409 ->
                    when (problemCode) {
                        "DESIGN_NOT_EDITABLE" -> PersonalizationFailureReason.FROZEN
                        "DESIGN_VERSION_LIMIT" -> PersonalizationFailureReason.CONFLICT
                        else -> PersonalizationFailureReason.INCOMPATIBLE
                    }
                400,
                413,
                415,
                422 -> PersonalizationFailureReason.INCOMPATIBLE
                else -> PersonalizationFailureReason.UNAVAILABLE
            },
        )

    private suspend fun <T> capture(block: suspend () -> T): Result<T> =
        withContext(Dispatchers.IO) {
            try {
                Result.success(block())
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Result.failure(
                    when (error) {
                        is PersonalizationFailure -> error
                        is AuthFailure ->
                            error.status?.let { status(it, error.code) }
                                ?: PersonalizationFailure(
                                    if (error.code == "NETWORK_ERROR")
                                        PersonalizationFailureReason.NETWORK
                                    else PersonalizationFailureReason.SESSION,
                                )
                        is HttpException -> {
                            val problem =
                                ProblemDetailsParser().parse(error.response()?.errorBody())
                            status(error.code(), problem?.code)
                        }
                        is IOException ->
                            PersonalizationFailure(PersonalizationFailureReason.NETWORK)
                        else ->
                            PersonalizationFailure(PersonalizationFailureReason.INVALID_RESPONSE)
                    },
                )
            }
        }

    private fun JsonObject.text(key: String): String =
        get(key)
            ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
            ?.asString
            ?.takeIf { it.isNotBlank() } ?: invalid()

    private fun JsonObject.uuid(key: String) = text(key).also(::id).lowercase()

    private fun JsonObject.optionalId(key: String): String? =
        get(key)?.takeUnless { it.isJsonNull }?.let { uuid(key) }

    private fun JsonObject.objectValue(key: String): JsonObject =
        get(key)?.takeIf { it.isJsonObject }?.asJsonObject ?: invalid()

    private fun JsonObject.optionalObject(key: String): JsonObject? =
        get(key)?.takeUnless { it.isJsonNull }?.let { objectValue(key) }

    private fun JsonObject.objects(key: String): List<JsonObject> =
        get(key)
            ?.takeIf { it.isJsonArray }
            ?.asJsonArray
            ?.map {
                if (!it.isJsonObject) invalid()
                it.asJsonObject
            } ?: invalid()

    private fun JsonObject.integer(
        key: String,
        min: Long = 0,
        max: Long = Int.MAX_VALUE.toLong(),
    ): Long {
        val field =
            get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber } ?: invalid()
        return field.asBigDecimal.toBigIntegerExact().longValueExact().also {
            if (it !in min..max) invalid()
        }
    }

    private fun JsonObject.flag(key: String): Boolean =
        get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean
            ?: invalid()

    private fun JsonObject.decimal(key: String, zero: Boolean = false): Double =
        text(key).toDouble().also {
            if (!it.isFinite() || it > 10000 || (if (zero) it < 0 else it <= 0)) invalid()
        }

    private fun JsonObject.dimensions() = Dimensions(decimal("widthMm"), decimal("heightMm"))
}
