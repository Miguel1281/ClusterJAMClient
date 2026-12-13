package com.clusterjam.mobile.features.personalization.domain

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.UUID

enum class DesignSide {
    FRONT,
    BACK,
}

enum class DesignStatus {
    BORRADOR,
    CONGELADO,
}

data class DesignPage<T>(val items: List<T>, val nextCursor: String? = null)

data class Dimensions(val width: Double, val height: Double)

data class ImageGeometry(val widthPx: Int, val heightPx: Int) {
    init {
        require(widthPx > 0 && heightPx > 0)
    }
}

data class ImageTransform(
    val centerXmm: BigDecimal,
    val centerYmm: BigDecimal,
    val widthMm: BigDecimal,
    val heightMm: BigDecimal,
    val rotationDegrees: BigDecimal = BigDecimal.ZERO.setScale(3, RoundingMode.HALF_UP),
) {
    val centerX: Double
        get() = centerXmm.toDouble()

    val centerY: Double
        get() = centerYmm.toDouble()

    val width: Double
        get() = widthMm.toDouble()

    val height: Double
        get() = heightMm.toDouble()

    val rotation: Double
        get() = rotationDegrees.toDouble()

    fun normalized(): ImageTransform =
        ImageTransform(
            centerXmm = normalizeTransformDecimal(centerXmm),
            centerYmm = normalizeTransformDecimal(centerYmm),
            widthMm = normalizeTransformDecimal(widthMm),
            heightMm = normalizeTransformDecimal(heightMm),
            rotationDegrees = normalizeTransformDecimal(rotationDegrees),
        )
}

data class ZoneSize(
    val id: String,
    val label: String,
    val widthMm: Double,
    val heightMm: Double,
    val surchargeCents: Long? = null,
)

data class PrintZone(
    val id: String,
    val code: String,
    val side: DesignSide,
    val x: Double,
    val y: Double,
    val width: Double,
    val height: Double,
    val sizes: List<ZoneSize>,
) {
    val defaultSize: ZoneSize?
        get() = sizes.firstOrNull()
}

data class TemplateHeader(
    val id: String,
    val productId: String,
    val sizeId: Int,
    val number: Int,
    val presetCode: String? = null,
    val presetName: String? = null,
)

data class DesignTemplate(
    val id: String,
    val productId: String,
    val sizeId: Int,
    val number: Int,
    val active: Boolean,
    val front: Dimensions,
    val back: Dimensions,
    val zones: List<PrintZone>,
    val presetCode: String? = null,
    val presetName: String? = null,
    val presetRevision: Int? = null,
) {
    fun dimensions(side: DesignSide) = if (side == DesignSide.FRONT) front else back

    fun displayName(): String = presetName?.takeIf(String::isNotBlank) ?: "Plantilla $number"

    fun header(): TemplateHeader =
        TemplateHeader(id, productId, sizeId, number, presetCode, presetName)
}

data class PrintArtwork(
    val id: String,
    val name: String,
    val versionId: String,
    val thumbnailId: String,
    val surchargeCents: Long = 0L,
    val thumbnailWidthPx: Int? = null,
    val thumbnailHeightPx: Int? = null,
) {
    fun geometry(): ImageGeometry? =
        if (
            thumbnailWidthPx != null &&
                thumbnailHeightPx != null &&
                thumbnailWidthPx > 0 &&
                thumbnailHeightPx > 0
        )
            ImageGeometry(thumbnailWidthPx, thumbnailHeightPx)
        else null
}

data class DesignSelection(
    val zoneId: String,
    val zoneSizeId: String,
    val fileId: String? = null,
    val printVersionId: String? = null,
    val transform: ImageTransform? = null,
) {
    fun normalized(): DesignSelection = copy(transform = transform?.normalized())
}

data class DesignContent(
    val variantId: String,
    val templateId: String,
    val applications: List<DesignSelection>,
)

data class SavedDesign(
    val id: String,
    val ownerId: String,
    val variantId: String,
    val templateId: String,
    val status: DesignStatus,
    val version: Int,
    val applications: List<DesignSelection>,
    val frontPreviewId: String?,
    val backPreviewId: String?,
) {
    fun content() = DesignContent(variantId, templateId, applications)
}

data class DesignRevision(val design: SavedDesign, val etag: String)

data class OriginalImage(val id: String, val ownerId: String, val width: Int, val height: Int) {
    fun geometry(): ImageGeometry? =
        if (width > 0 && height > 0) ImageGeometry(width, height) else null
}

class UploadImage(
    val bytes: ByteArray,
    val mimeType: String,
    val widthPx: Int? = null,
    val heightPx: Int? = null,
) {
    override fun toString() = "UploadImage(redacted)"
}

class SignedDesignImage(val fileId: String, val url: String, val expiresAtMillis: Long) {
    override fun toString() = "SignedDesignImage(redacted)"
}

data class DesignPreviews(
    val designId: String,
    val version: Int,
    val ready: Boolean,
    val frontId: String?,
    val backId: String?,
)

data class AnalyzedApplication(
    val zoneId: String,
    val zoneSizeId: String,
    val fileId: String?,
    val printVersionId: String?,
    val side: DesignSide,
    val imageWidthPx: Int,
    val imageHeightPx: Int,
    val placement: ImageTransform,
    val resolutionStatus: String,
    val zoneSurchargeCents: Long,
    val printSurchargeCents: Long,
    val totalSurchargeCents: Long,
) {
    fun geometry(): ImageGeometry? =
        if (imageWidthPx > 0 && imageHeightPx > 0) ImageGeometry(imageWidthPx, imageHeightPx)
        else null
}

data class DesignAnalysis(
    val designId: String,
    val version: Int,
    val surchargeCents: Long,
    val resolutionStatuses: List<String>,
    val applications: List<AnalyzedApplication> = emptyList(),
)

enum class PersonalizationFailureReason {
    NETWORK,
    SESSION,
    NOT_FOUND,
    CONFLICT,
    FROZEN,
    INCOMPATIBLE,
    INVALID_TRANSFORM,
    IMAGE_OUTSIDE_ZONE,
    IMAGE_ASPECT_RATIO_MISMATCH,
    INVALID_IMAGE,
    INVALID_RESPONSE,
    UNAVAILABLE,
}

class PersonalizationFailure(val reason: PersonalizationFailureReason) : Exception(reason.name)

interface PersonalizationRepository {
    suspend fun templateOptions(productId: String, sizeId: Int): Result<List<DesignTemplate>> {
        val page =
            templates(productId, sizeId).getOrElse {
                return Result.failure(it)
            }
        val loaded = mutableListOf<DesignTemplate>()
        for (header in page.items) {
            val full =
                template(header.id).getOrElse {
                    return Result.failure(it)
                }
            loaded.add(full)
        }
        return Result.success(loaded)
    }

    suspend fun templates(
        productId: String,
        sizeId: Int,
        cursor: String? = null,
    ): Result<DesignPage<TemplateHeader>>

    suspend fun template(id: String): Result<DesignTemplate>

    suspend fun prints(cursor: String? = null): Result<DesignPage<PrintArtwork>>

    suspend fun designs(cursor: String? = null): Result<DesignPage<SavedDesign>>

    suspend fun design(id: String): Result<DesignRevision>

    suspend fun create(content: DesignContent): Result<DesignRevision>

    suspend fun replace(id: String, etag: String, content: DesignContent): Result<DesignRevision>

    suspend fun copy(id: String): Result<DesignRevision>

    suspend fun upload(image: UploadImage): Result<OriginalImage>

    suspend fun fileImage(id: String): Result<SignedDesignImage>

    suspend fun printImage(print: PrintArtwork): Result<SignedDesignImage>

    suspend fun previews(id: String): Result<DesignPreviews>

    suspend fun previewImage(
        id: String,
        side: DesignSide,
        expectedFileId: String,
    ): Result<SignedDesignImage>

    suspend fun analyze(id: String): Result<DesignAnalysis>
}

fun interface PersonalizationImageReader {
    suspend fun read(uri: String): Result<UploadImage>
}

fun validDesignId(value: String): Boolean =
    try {
        UUID.fromString(value).toString().equals(value, true)
    } catch (_: IllegalArgumentException) {
        false
    }

fun equivalentSelections(a: List<DesignSelection>, b: List<DesignSelection>): Boolean =
    a.map(DesignSelection::normalized).sortedBy { it.zoneId } ==
        b.map(DesignSelection::normalized).sortedBy { it.zoneId }

data class PlacementBounds(val x: Double, val y: Double, val width: Double, val height: Double)

fun selectionBounds(zone: PrintZone, size: ZoneSize): PlacementBounds =
    PlacementBounds(
        zone.x + (zone.width - size.widthMm) / 2,
        zone.y + (zone.height - size.heightMm) / 2,
        size.widthMm,
        size.heightMm,
    )

fun moveSelection(
    selections: List<DesignSelection>,
    from: String,
    to: PrintZone,
    geometry: ImageGeometry? = null,
): List<DesignSelection>? {
    val original = selections.find { it.zoneId == from } ?: return null
    if (from == to.id) return selections
    if (selections.any { it.zoneId == to.id }) return null
    val size = to.sizes.firstOrNull() ?: return null
    val nextTransform =
        if (original.transform != null || geometry != null) {
            val effectiveGeometry =
                geometry ?: original.transform?.let { transformAspectGeometry(it) }
            ImageTransformGeometry.initialTransform(
                to,
                size,
                effectiveGeometry,
                scalePreset = TransformSizePreset.MEDIUM,
            )
        } else null
    return selections.map {
        if (it.zoneId == from)
            original.copy(zoneId = to.id, zoneSizeId = size.id, transform = nextTransform)
        else it
    }
}
