package com.clusterjam.mobile.features.personalization.domain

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

data class ZoneSize(val id: String, val label: String, val widthMm: Double, val heightMm: Double)

data class PrintZone(
    val id: String,
    val code: String,
    val side: DesignSide,
    val x: Double,
    val y: Double,
    val width: Double,
    val height: Double,
    val sizes: List<ZoneSize>,
)

data class TemplateHeader(val id: String, val productId: String, val sizeId: Int, val number: Int)

data class DesignTemplate(
    val id: String,
    val productId: String,
    val sizeId: Int,
    val number: Int,
    val active: Boolean,
    val front: Dimensions,
    val back: Dimensions,
    val zones: List<PrintZone>,
) {
    fun dimensions(side: DesignSide) = if (side == DesignSide.FRONT) front else back
}

data class PrintArtwork(
    val id: String,
    val name: String,
    val versionId: String,
    val thumbnailId: String,
)

data class DesignSelection(
    val zoneId: String,
    val zoneSizeId: String,
    val fileId: String? = null,
    val printVersionId: String? = null,
)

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

data class OriginalImage(val id: String, val ownerId: String, val width: Int, val height: Int)

class UploadImage(val bytes: ByteArray, val mimeType: String) {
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

data class DesignAnalysis(
    val designId: String,
    val version: Int,
    val surchargeCents: Long,
    val resolutionStatuses: List<String>,
)

enum class PersonalizationFailureReason {
    NETWORK,
    SESSION,
    NOT_FOUND,
    CONFLICT,
    FROZEN,
    INCOMPATIBLE,
    INVALID_IMAGE,
    INVALID_RESPONSE,
    UNAVAILABLE,
}

class PersonalizationFailure(val reason: PersonalizationFailureReason) : Exception(reason.name)

interface PersonalizationRepository {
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
    a.sortedBy { it.zoneId } == b.sortedBy { it.zoneId }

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
): List<DesignSelection>? {
    val original = selections.find { it.zoneId == from } ?: return null
    if (from == to.id) return selections
    if (selections.any { it.zoneId == to.id }) return null
    val size = to.sizes.firstOrNull() ?: return null
    return selections.map {
        if (it.zoneId == from) original.copy(zoneId = to.id, zoneSizeId = size.id) else it
    }
}
