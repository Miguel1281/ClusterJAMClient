package com.clusterjam.mobile.features.personalization.data

import com.clusterjam.mobile.core.network.IsoInstantParser
import com.clusterjam.mobile.core.network.ProblemDetailsParser
import com.clusterjam.mobile.core.network.SessionAccess
import com.clusterjam.mobile.features.auth.domain.model.AuthFailure
import com.clusterjam.mobile.features.personalization.domain.*
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import java.io.IOException
import java.math.BigDecimal
import java.math.RoundingMode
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
    override suspend fun templateOptions(productId: String, sizeId: Int) = capture {
        id(productId)
        require(sizeId in 1..32767)
        val array = bodyArray(requestAny { api.templateOptions(it, productId, sizeId) })
        if (array.isEmpty) invalid()
        val parsed = array.map { item ->
            if (!item.isJsonObject) invalid()
            parseTemplate(item.asJsonObject).also { template ->
                if (
                    !template.productId.equals(productId, true) ||
                        template.sizeId != sizeId ||
                        !template.active
                )
                    invalid()
            }
        }
        if (parsed.map { it.id }.distinct().size != parsed.size) invalid()
        parsed
    }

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
                    value.optionalText("presetCode"),
                    value.optionalText("presetName"),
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
        parseTemplate(value).also { if (!it.id.equals(id, true)) invalid() }
    }

    private fun parseTemplate(value: JsonObject): DesignTemplate {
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
                                size.optionalInteger("surchargeCents", 0, 9_007_199_254_740_991),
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
        return DesignTemplate(
            id = value.uuid("id"),
            productId = value.uuid("productId"),
            sizeId = value.integer("sizeId", 1, 32767).toInt(),
            number = value.integer("number", 1).toInt(),
            active = value.flag("active"),
            front = front,
            back = back,
            zones = zones,
            presetCode = value.optionalText("presetCode"),
            presetName = value.optionalText("presetName"),
            presetRevision = value.optionalInteger("presetRevision", 1)?.toInt(),
        )
    }

    override suspend fun prints(cursor: String?) = capture {
        cursor(cursor)
        page(body(request { api.prints(it, cursor) })) { value ->
            val version = value.objectValue("version")
            val thumbnail = value.objectValue("thumbnail")
            PrintArtwork(
                id = value.uuid("id"),
                name = value.text("name"),
                versionId = version.uuid("id"),
                thumbnailId = thumbnail.uuid("id"),
                surchargeCents =
                    version.optionalInteger("surchargeCents", 0, 9_007_199_254_740_991) ?: 0L,
                thumbnailWidthPx = thumbnail.optionalInteger("widthPx", 1, 8192)?.toInt(),
                thumbnailHeightPx = thumbnail.optionalInteger("heightPx", 1, 8192)?.toInt(),
            )
        }
    }

    override suspend fun sourceGeometry(selection: DesignSelection) = capture {
        val payload = selection.copy(transform = null).wire()
        val geometry = body(request { api.sourceGeometry(it, payload) })
        ImageGeometry(
            geometry.integer("widthPx", 1, 8192).toInt(),
            geometry.integer("heightPx", 1, 8192).toInt(),
        )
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

    override suspend fun createPurchase(content: DesignContent) = capture {
        revision(request { api.createPurchase(it, content.wire()) }).also {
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
        val rawApplications = analysis.objects("applications")
        val statuses = rawApplications.map { it.text("resolutionStatus") }
        val detailed = rawApplications.mapNotNull { row ->
            val placementObj = row.optionalObject("placement") ?: return@mapNotNull null
            val zoneId = row.optionalId("zoneId") ?: return@mapNotNull null
            val zoneSizeId = row.optionalId("zoneSizeId") ?: return@mapNotNull null
            val side = row.optionalText("side")?.let(DesignSide::valueOf) ?: return@mapNotNull null
            AnalyzedApplication(
                zoneId = zoneId,
                zoneSizeId = zoneSizeId,
                fileId = row.optionalId("fileId"),
                printVersionId = row.optionalId("printVersionId"),
                side = side,
                imageWidthPx = row.integer("imageWidthPx", 1, 8192).toInt(),
                imageHeightPx = row.integer("imageHeightPx", 1, 8192).toInt(),
                placement = parseTransform(placementObj),
                resolutionStatus = row.text("resolutionStatus"),
                zoneSurchargeCents = row.integer("zoneSurchargeCents", 0, 9_007_199_254_740_991),
                printSurchargeCents = row.integer("printSurchargeCents", 0, 9_007_199_254_740_991),
                totalSurchargeCents = row.integer("totalSurchargeCents", 0, 9_007_199_254_740_991),
            )
        }
        DesignAnalysis(
            designId = id,
            version = value.integer("designVersion", 1).toInt(),
            surchargeCents =
                analysis.integer("personalizationSurchargeCents", 0, 9_007_199_254_740_991),
            resolutionStatuses = statuses,
            applications = detailed,
        )
    }

    private suspend fun request(call: (String) -> Call<JsonObject>): Response<JsonObject> =
        requestAny(call)

    private suspend fun <T> requestAny(call: (String) -> Call<T>): Response<T> {
        val response = session.execute(call).getOrThrow()
        if (!response.isSuccessful) {
            val problem = ProblemDetailsParser().parse(response.errorBody())
            throw status(response.code(), problem?.code)
        }
        return response
    }

    private fun body(response: Response<JsonObject>): JsonObject = response.body() ?: invalid()

    private fun bodyArray(response: Response<JsonArray>): JsonArray = response.body() ?: invalid()

    private fun revision(response: Response<JsonObject>) =
        DesignRevision(saved(body(response)), strongEtag(response.headers()["ETag"] ?: invalid()))

    private fun saved(value: JsonObject, summary: Boolean = false): SavedDesign {
        val selections =
            if (summary) emptyList()
            else
                value.objects("applications").map { row ->
                    DesignSelection(
                            zoneId = row.uuid("zoneId"),
                            zoneSizeId = row.uuid("zoneSizeId"),
                            fileId = row.optionalId("fileId"),
                            printVersionId = row.optionalId("printVersionId"),
                            transform = row.optionalObject("transform")?.let(::parseTransform),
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

    private fun parseTransform(obj: JsonObject): ImageTransform {
        val cx = obj.transformDecimal("centerXmm", min = BigDecimal.ZERO, max = BigDecimal("10000"))
        val cy = obj.transformDecimal("centerYmm", min = BigDecimal.ZERO, max = BigDecimal("10000"))
        val width =
            obj.transformDecimal(
                "widthMm",
                min = BigDecimal.ZERO,
                max = BigDecimal("10000"),
                exclusiveMin = true,
            )
        val height =
            obj.transformDecimal(
                "heightMm",
                min = BigDecimal.ZERO,
                max = BigDecimal("10000"),
                exclusiveMin = true,
            )
        val rotation =
            if (obj.has("rotationDegrees") && !obj.get("rotationDegrees").isJsonNull)
                obj.transformDecimal(
                    "rotationDegrees",
                    min = BigDecimal("-180"),
                    max = BigDecimal("180"),
                )
            else BigDecimal("0.000")
        return ImageTransform(cx, cy, width, height, rotation).normalized()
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
        applications.forEach { rows.add(it.wire()) }
        return JsonObject().apply {
            addProperty("variantId", variantId)
            addProperty("templateId", templateId)
            add("applications", rows)
        }
    }

    private fun DesignSelection.wire(): JsonObject {
        selection(this)
        return JsonObject().apply {
            addProperty("zoneId", zoneId)
            addProperty("zoneSizeId", zoneSizeId)
            fileId?.let { addProperty("fileId", it) }
            printVersionId?.let { addProperty("printVersionId", it) }
            transform?.normalized()?.let { t ->
                add(
                    "transform",
                    JsonObject().apply {
                        addProperty(
                            "centerXmm",
                            ImageTransformGeometry.formatMm(t.centerXmm),
                        )
                        addProperty(
                            "centerYmm",
                            ImageTransformGeometry.formatMm(t.centerYmm),
                        )
                        addProperty("widthMm", ImageTransformGeometry.formatMm(t.widthMm))
                        addProperty("heightMm", ImageTransformGeometry.formatMm(t.heightMm))
                        addProperty(
                            "rotationDegrees",
                            ImageTransformGeometry.formatMm(t.rotationDegrees),
                        )
                    },
                )
            }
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
        value.transform?.let { t ->
            val n = t.normalized()
            if (
                n.centerXmm < BigDecimal.ZERO ||
                    n.centerXmm > BigDecimal("10000") ||
                    n.centerYmm < BigDecimal.ZERO ||
                    n.centerYmm > BigDecimal("10000") ||
                    n.widthMm <= BigDecimal.ZERO ||
                    n.widthMm > BigDecimal("10000") ||
                    n.heightMm <= BigDecimal.ZERO ||
                    n.heightMm > BigDecimal("10000") ||
                    n.rotationDegrees < BigDecimal("-180") ||
                    n.rotationDegrees > BigDecimal("180")
            )
                invalid()
        }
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
                422 ->
                    when (problemCode) {
                        "INVALID_IMAGE_TRANSFORM" -> PersonalizationFailureReason.INVALID_TRANSFORM
                        "IMAGE_OUTSIDE_ZONE" -> PersonalizationFailureReason.IMAGE_OUTSIDE_ZONE
                        "IMAGE_ASPECT_RATIO_MISMATCH" ->
                            PersonalizationFailureReason.IMAGE_ASPECT_RATIO_MISMATCH
                        else -> PersonalizationFailureReason.INCOMPATIBLE
                    }
                400,
                413,
                415 -> PersonalizationFailureReason.INCOMPATIBLE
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

    private fun JsonObject.optionalText(key: String): String? =
        get(key)?.takeUnless { it.isJsonNull }?.let { text(key) }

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

    private fun JsonObject.optionalInteger(
        key: String,
        min: Long = 0,
        max: Long = Int.MAX_VALUE.toLong(),
    ): Long? = get(key)?.takeUnless { it.isJsonNull }?.let { integer(key, min, max) }

    private fun JsonObject.flag(key: String): Boolean =
        get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean
            ?: invalid()

    private fun JsonObject.decimal(key: String, zero: Boolean = false): Double =
        text(key).toDouble().also {
            if (!it.isFinite() || it > 10000 || (if (zero) it < 0 else it <= 0)) invalid()
        }

    private fun JsonObject.transformDecimal(
        key: String,
        min: BigDecimal,
        max: BigDecimal,
        exclusiveMin: Boolean = false,
    ): BigDecimal {
        val raw = text(key)
        if (raw.contains('e', ignoreCase = true)) invalid()
        val parsed =
            try {
                BigDecimal(raw)
            } catch (_: NumberFormatException) {
                invalid()
            }
        val quantized = parsed.setScale(3, RoundingMode.HALF_UP)
        if (parsed.compareTo(quantized) != 0) invalid()
        if (if (exclusiveMin) parsed <= min else parsed < min) invalid()
        if (parsed > max) invalid()
        return quantized
    }

    private fun JsonObject.dimensions() = Dimensions(decimal("widthMm"), decimal("heightMm"))
}
