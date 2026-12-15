package com.clusterjam.mobile.features.personalization.domain

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Data for the same local garment composition used by the editor. No rendered preview is needed.
 */
data class GarmentPreview(
    val template: DesignTemplate,
    val selections: List<DesignSelection>,
    val imageGeometries: Map<String, ImageGeometry> = emptyMap(),
) {
    val sides: List<DesignSide>
        get() =
            DesignSide.entries
                .filter { side ->
                    template.zones.any { zone ->
                        zone.side == side && selections.any { it.zoneId == zone.id }
                    }
                }
                .ifEmpty { listOf(DesignSide.FRONT) }
}

/** Session-scoped metadata cache. Signed URLs stay in memory and expire normally. */
class GarmentPreviewLoader(private val repository: PersonalizationRepository) {
    private val mutex = Mutex()
    private val templates = mutableMapOf<String, DesignTemplate>()
    private val previews = mutableMapOf<Triple<String, String, Int>, GarmentPreview>()
    private val geometry = mutableMapOf<String, ImageGeometry>()
    private val prints = mutableMapOf<String, PrintArtwork>()
    private val images = mutableMapOf<String, SignedDesignImage>()

    suspend fun load(
        owner: String,
        design: SavedDesign,
        readDetails: Boolean = true,
    ): Result<GarmentPreview> = guarded {
        mutex.withLock {
            requireOwner(owner, design)
            val key = Triple(owner, design.id, design.version)
            previews[key]?.let {
                return@withLock it
            }
            val full = if (readDetails) repository.design(design.id).getOrThrow().design else design
            requireOwner(owner, full)
            if (full.id != design.id || full.version != design.version) invalidResponse()
            val template =
                templates[full.templateId]
                    ?: repository.template(full.templateId).getOrThrow().also {
                        if (it.id != full.templateId) invalidResponse()
                        templates[it.id] = it
                    }
            val sizes = mutableMapOf<String, ImageGeometry>()
            for (selection in full.applications.filter { it.transform == null }) {
                val source = selection.fileId ?: selection.printVersionId ?: continue
                val size =
                    geometry[source]
                        ?: repository.sourceGeometry(selection).getOrThrow().also {
                            geometry[source] = it
                        }
                sizes[source] = size
            }
            GarmentPreview(template, full.applications, sizes).also { previews[key] = it }
        }
    }

    suspend fun artwork(
        selection: DesignSelection,
        knownPrints: List<PrintArtwork> = emptyList(),
    ): Result<SignedDesignImage> = guarded {
        mutex.withLock {
            val key =
                selection.fileId?.let { "file:$it" }
                    ?: selection.printVersionId?.let { "print:$it" }
                    ?: invalidResponse()
            images[key]
                ?.takeIf { it.expiresAtMillis > System.currentTimeMillis() + 30_000L }
                ?.let {
                    return@withLock it
                }
            val image =
                if (selection.fileId != null) {
                    repository.fileImage(selection.fileId).getOrThrow()
                } else {
                    knownPrints.forEach { prints[it.versionId] = it }
                    val versionId = selection.printVersionId!!
                    if (prints[versionId] == null) {
                        var cursor: String? = null
                        val seen = mutableSetOf<String?>()
                        do {
                            if (!seen.add(cursor)) invalidResponse()
                            val page = repository.prints(cursor).getOrThrow()
                            page.items.forEach { prints[it.versionId] = it }
                            cursor = page.nextCursor
                        } while (prints[versionId] == null && cursor != null)
                    }
                    val print =
                        prints[versionId]
                            ?: throw PersonalizationFailure(PersonalizationFailureReason.NOT_FOUND)
                    repository.printImage(print).getOrThrow()
                }
            image.also { images[key] = it }
        }
    }

    private fun requireOwner(owner: String, design: SavedDesign) {
        if (design.ownerId != owner) invalidResponse()
    }

    private fun invalidResponse(): Nothing =
        throw PersonalizationFailure(PersonalizationFailureReason.INVALID_RESPONSE)

    private suspend fun <T> guarded(block: suspend () -> T): Result<T> =
        try {
            Result.success(block())
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Result.failure(error)
        }
}
