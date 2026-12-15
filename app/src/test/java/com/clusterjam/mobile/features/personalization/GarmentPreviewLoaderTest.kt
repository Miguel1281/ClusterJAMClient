package com.clusterjam.mobile.features.personalization

import com.clusterjam.mobile.features.personalization.domain.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class GarmentPreviewLoaderTest {
    @Test
    fun loadsSummaryDetailsAndPreservesEditorTransformWithoutServerPreviews() = runTest {
        val repository = DesignRepositoryFake()
        val transform =
            ImageTransformGeometry.initialTransform(
                Designs.zone,
                Designs.small,
                ImageGeometry(1200, 600),
                TransformSizePreset.MEDIUM,
            )
        repository.document =
            Designs.design.copy(
                applications = listOf(Designs.selection.copy(transform = transform)),
            )
        repository.geometryResult = { error("Explicit transforms need no extra geometry request") }
        var detailReads = 0
        repository.read = {
            detailReads++
            Result.success(DesignRevision(repository.document, Designs.etag))
        }
        val loader = GarmentPreviewLoader(repository)
        val summary = repository.document.copy(applications = emptyList())
        val preview = loader.load(Designs.owner, summary).getOrThrow()
        assertEquals(transform, preview.selections.single().transform)
        assertEquals(listOf(DesignSide.FRONT), preview.sides)
        assertEquals(preview, loader.load(Designs.owner, summary).getOrThrow())
        assertEquals(1, detailReads)
        assertEquals(0, repository.previewReads)
    }

    @Test
    fun loadsLegacyGeometryOnceAndShowsOnlyPersonalizedSides() = runTest {
        val repository = DesignRepositoryFake()
        var geometryReads = 0
        repository.geometryResult = {
            geometryReads++
            Result.success(ImageGeometry(800, 400))
        }
        val loader = GarmentPreviewLoader(repository)
        val back =
            Designs.selection.copy(zoneId = Designs.secondZone, zoneSizeId = Designs.secondSize)
        val document = Designs.design.copy(applications = listOf(Designs.selection, back))
        val preview = loader.load(Designs.owner, document, readDetails = false).getOrThrow()
        assertEquals(listOf(DesignSide.FRONT, DesignSide.BACK), preview.sides)
        assertEquals(ImageGeometry(800, 400), preview.imageGeometries[Designs.printVersion])
        assertEquals(1, geometryReads)
        assertEquals(listOf(DesignSide.BACK), preview.copy(selections = listOf(back)).sides)
    }

    @Test
    fun resolvesUploadedAndCatalogArtworkWithSignedUrlsAndNoRenderedPreview() = runTest {
        val repository = DesignRepositoryFake()
        var pages = 0
        repository.printPage = { cursor ->
            pages++
            Result.success(
                if (cursor == null) DesignPage(emptyList(), "next")
                else DesignPage(listOf(Designs.print)),
            )
        }
        val loader = GarmentPreviewLoader(repository)
        val uploaded = Designs.selection.copy(printVersionId = null, fileId = Designs.owner)
        assertEquals(Designs.owner, loader.artwork(uploaded).getOrThrow().fileId)
        assertEquals(Designs.fileId, loader.artwork(Designs.selection).getOrThrow().fileId)
        loader.artwork(Designs.selection).getOrThrow()
        assertEquals(2, pages)
        assertEquals(listOf(Designs.owner, Designs.fileId), repository.imageRequests)
        assertEquals(0, repository.previewReads)
    }

    @Test
    fun rejectsForeignOwnershipEvenWhenPreviewIsCached() = runTest {
        val repository = DesignRepositoryFake()
        val loader = GarmentPreviewLoader(repository)
        loader.load(Designs.owner, Designs.design, readDetails = false).getOrThrow()
        assertTrue(loader.load(Designs.variant, Designs.design).isFailure)
        repository.document = Designs.design.copy(ownerId = Designs.variant, version = 2)
        assertTrue(loader.load(Designs.owner, Designs.design.copy(version = 2)).isFailure)
    }

    @Test(expected = CancellationException::class)
    fun propagatesCancellationWhenThumbnailLeavesComposition() = runTest {
        val repository = DesignRepositoryFake()
        repository.read = { throw CancellationException() }
        GarmentPreviewLoader(repository).load(Designs.owner, Designs.design)
        Unit
    }
}
