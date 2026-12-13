package com.clusterjam.mobile.features.personalization

import com.clusterjam.mobile.features.personalization.domain.*
import java.math.BigDecimal
import java.util.Locale
import org.junit.Assert.*
import org.junit.Test

class ImageTransformGeometryTest {
    private val smallZone =
        PrintZone(
            id = Designs.zoneId,
            code = "front-upper-left",
            side = DesignSide.FRONT,
            x = 90.0,
            y = 150.0,
            width = 100.0,
            height = 100.0,
            sizes = listOf(ZoneSize(Designs.sizeId, "LARGE", 100.0, 100.0, 1000L)),
        )

    private val lowerZone =
        PrintZone(
            id = Designs.secondZone,
            code = "front-lower",
            side = DesignSide.FRONT,
            x = 100.0,
            y = 280.0,
            width = 300.0,
            height = 300.0,
            sizes = listOf(ZoneSize(Designs.secondSize, "LARGE", 300.0, 300.0, 8000L)),
        )

    private val backLargeZone =
        PrintZone(
            id = Designs.fileId,
            code = "back-large",
            side = DesignSide.BACK,
            x = 75.0,
            y = 100.0,
            width = 350.0,
            height = 400.0,
            sizes = listOf(ZoneSize(Designs.printVersion, "LARGE", 350.0, 400.0, 10000L)),
        )

    @Test
    fun initialPlacementCentersProportionallyAndPreservesAspectRatio() {
        val landscape = ImageGeometry(1600, 900)
        val portrait = ImageGeometry(900, 1600)
        val square = ImageGeometry(1000, 1000)

        for (geo in listOf(landscape, portrait, square)) {
            val transform =
                ImageTransformGeometry.initialTransform(
                    lowerZone,
                    lowerZone.defaultSize,
                    geo,
                    TransformSizePreset.MEDIUM,
                )
            assertEquals(250.0, transform.centerX, 0.001)
            assertEquals(430.0, transform.centerY, 0.001)
            assertEquals(0.0, transform.rotation, 0.001)
            assertTrue(
                ImageTransformGeometry.fitsInZone(transform, lowerZone, lowerZone.defaultSize),
            )
            assertTrue(ImageTransformGeometry.matchesAspectRatio(transform, geo))
        }
    }

    @Test
    fun rotatedFourCornersAreEnforcedAt0_45_And90Degrees() {
        val square = ImageGeometry(1000, 1000)
        val fullSquare =
            ImageTransformGeometry.initialTransform(
                smallZone,
                smallZone.defaultSize,
                square,
                TransformSizePreset.LARGE,
            )
        // 0° and 90° fit a 100x100 square inside a 100x100 zone.
        assertTrue(
            ImageTransformGeometry.canRotateTo(fullSquare, 0.0, smallZone, smallZone.defaultSize),
        )
        assertTrue(
            ImageTransformGeometry.canRotateTo(fullSquare, 90.0, smallZone, smallZone.defaultSize),
        )
        // 45° rotated diagonal is 100*sqrt(2) ≈ 141.42mm > 100mm -> must be rejected!
        assertFalse(
            ImageTransformGeometry.canRotateTo(fullSquare, 45.0, smallZone, smallZone.defaultSize),
        )
        assertEquals(
            fullSquare,
            ImageTransformGeometry.rotateTo(fullSquare, 45.0, smallZone, smallZone.defaultSize),
        )

        // A 70x70 square rotated by 45° has bounding box 70*sqrt(2) ≈ 98.995mm <= 100mm -> fits!
        val mediumSquare =
            ImageTransformGeometry.initialTransform(
                smallZone,
                smallZone.defaultSize,
                square,
                TransformSizePreset.MEDIUM,
            )
        val rotated45 =
            ImageTransformGeometry.rotateTo(mediumSquare, 45.0, smallZone, smallZone.defaultSize)
        assertEquals(45.0, rotated45.rotation, 0.001)
        assertTrue(ImageTransformGeometry.fitsInZone(rotated45, smallZone, smallZone.defaultSize))

        // Dragging way past the right/bottom edge clamps center so corners remain inside zone.
        val moved =
            ImageTransformGeometry.moveBy(rotated45, 500.0, 500.0, smallZone, smallZone.defaultSize)
        assertTrue(ImageTransformGeometry.fitsInZone(moved, smallZone, smallZone.defaultSize))

        // Scaling up at 45° never exceeds the 45°-rotated diagonal limit.
        val scaledUp =
            ImageTransformGeometry.scaleBy(
                rotated45,
                factor = 5.0,
                zone = smallZone,
                size = smallZone.defaultSize,
                geometry = square,
            )
        assertTrue(ImageTransformGeometry.fitsInZone(scaledUp, smallZone, smallZone.defaultSize))
        assertTrue(ImageTransformGeometry.matchesAspectRatio(scaledUp, square))
        assertTrue(scaledUp.width <= 70.72)
    }

    @Test
    fun rectangularImageAt90DegreesRespectsZoneWidthAndHeight() {
        val wide = ImageGeometry(2000, 1000)
        // Inside 350x400 back-large zone, a 350x175 image fits at 0° and also fits at 90° (175x350
        // <= 350x400)
        val fullBack =
            ImageTransformGeometry.initialTransform(
                backLargeZone,
                backLargeZone.defaultSize,
                wide,
                TransformSizePreset.LARGE,
            )
        assertTrue(
            ImageTransformGeometry.canRotateTo(
                fullBack,
                90.0,
                backLargeZone,
                backLargeZone.defaultSize,
            ),
        )
        // Inside 300x150 upper zone, a 300x150 image fits at 0° but NOT at 90° (height becomes 300
        // > 150)
        val upperZone =
            PrintZone(
                id = Designs.owner,
                code = "front-upper",
                side = DesignSide.FRONT,
                x = 100.0,
                y = 150.0,
                width = 300.0,
                height = 150.0,
                sizes = listOf(ZoneSize(Designs.printId, "LARGE", 300.0, 150.0, 2500L)),
            )
        val fullUpper =
            ImageTransformGeometry.initialTransform(
                upperZone,
                upperZone.defaultSize,
                wide,
                TransformSizePreset.LARGE,
            )
        assertFalse(
            ImageTransformGeometry.canRotateTo(fullUpper, 90.0, upperZone, upperZone.defaultSize),
        )
    }

    @Test
    fun presetsChangeVisualTransformOnlyAndFormattingUsesDotDecimalRegardlessOfLocale() {
        val originalLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            val geo = ImageGeometry(1200, 800)
            val small =
                ImageTransformGeometry.applyPreset(
                    null,
                    TransformSizePreset.SMALL,
                    lowerZone,
                    lowerZone.defaultSize,
                    geo,
                )
            val medium =
                ImageTransformGeometry.applyPreset(
                    small,
                    TransformSizePreset.MEDIUM,
                    lowerZone,
                    lowerZone.defaultSize,
                    geo,
                )
            val large =
                ImageTransformGeometry.applyPreset(
                    medium,
                    TransformSizePreset.LARGE,
                    lowerZone,
                    lowerZone.defaultSize,
                    geo,
                )
            assertTrue(small.width < medium.width)
            assertTrue(medium.width < large.width)
            assertTrue(ImageTransformGeometry.matchesAspectRatio(small, geo))
            assertTrue(ImageTransformGeometry.matchesAspectRatio(medium, geo))
            assertTrue(ImageTransformGeometry.matchesAspectRatio(large, geo))

            val formatted = ImageTransformGeometry.formatMm(BigDecimal("120.5"))
            assertEquals("120.500", formatted)
            assertFalse(formatted.contains(','))
            assertFalse(formatted.contains('E', ignoreCase = true))
        } finally {
            Locale.setDefault(originalLocale)
        }
    }

    @Test
    fun boundsValidationAngleNormalizationPresetsCenteringAndDomainHelpersCoverEdgeCases() {
        val valid =
            ImageTransform(
                BigDecimal("250.000"),
                BigDecimal("430.000"),
                BigDecimal("100.000"),
                BigDecimal("100.000"),
                BigDecimal("-0.000"),
            )
        assertEquals(BigDecimal("0.000"), valid.normalized().rotationDegrees)
        assertTrue(ImageTransformGeometry.fitsInZone(valid, lowerZone, lowerZone.defaultSize))

        // Reject out-of-range coordinates, dimensions, and angles
        val invalidTransforms =
            listOf(
                valid.copy(centerXmm = BigDecimal("-1.000")),
                valid.copy(centerXmm = BigDecimal("10001.000")),
                valid.copy(centerYmm = BigDecimal("-1.000")),
                valid.copy(centerYmm = BigDecimal("10001.000")),
                valid.copy(widthMm = BigDecimal("0.000")),
                valid.copy(widthMm = BigDecimal("10001.000")),
                valid.copy(heightMm = BigDecimal("0.000")),
                valid.copy(heightMm = BigDecimal("10001.000")),
                valid.copy(rotationDegrees = BigDecimal("-181.000")),
                valid.copy(rotationDegrees = BigDecimal("181.000")),
                valid.copy(centerXmm = BigDecimal("100.000")), // left edge outside
                valid.copy(centerYmm = BigDecimal("280.000")), // top edge outside
                valid.copy(centerXmm = BigDecimal("400.000")), // right edge outside
                valid.copy(centerYmm = BigDecimal("580.000")), // bottom edge outside
            )
        for (bad in invalidTransforms) {
            assertFalse(ImageTransformGeometry.fitsInZone(bad, lowerZone, lowerZone.defaultSize))
        }
        // Reject when size cap is smaller than zone
        val tinySize = ZoneSize(Designs.sizeId, "SMALL", 50.0, 50.0)
        assertFalse(ImageTransformGeometry.fitsInZone(valid, lowerZone, tinySize))

        // Angle normalization edge cases
        assertEquals(BigDecimal("0.000"), ImageTransformGeometry.normalizeAngle(Double.NaN))
        assertEquals(
            BigDecimal("0.000"),
            ImageTransformGeometry.normalizeAngle(Double.POSITIVE_INFINITY),
        )
        assertEquals(BigDecimal("-90.000"), ImageTransformGeometry.normalizeAngle(270.0))
        assertEquals(BigDecimal("90.000"), ImageTransformGeometry.normalizeAngle(-270.0))
        assertEquals(BigDecimal("180.000"), ImageTransformGeometry.normalizeAngle(180.0))
        assertEquals(BigDecimal("-180.000"), ImageTransformGeometry.normalizeAngle(-180.0))
        assertEquals(1.0 to 0.0, ImageTransformGeometry.cosSinAbs(BigDecimal("180.000")))
        assertEquals(0.0 to 1.0, ImageTransformGeometry.cosSinAbs(BigDecimal("90.000")))

        // Center, rotateBy, scaleBy invalid factors, closestPreset
        val shifted =
            ImageTransformGeometry.moveBy(valid, 40.0, -30.0, lowerZone, lowerZone.defaultSize)
        val centered =
            ImageTransformGeometry.centerInZone(shifted, lowerZone, lowerZone.defaultSize)
        assertEquals(250.0, centered.centerX, 0.001)
        assertEquals(430.0, centered.centerY, 0.001)
        val rotated =
            ImageTransformGeometry.rotateBy(centered, 15.0, lowerZone, lowerZone.defaultSize)
        assertEquals(15.0, rotated.rotation, 0.001)
        assertEquals(
            rotated,
            ImageTransformGeometry.scaleBy(rotated, 0.0, lowerZone, lowerZone.defaultSize),
        )
        assertEquals(
            rotated,
            ImageTransformGeometry.scaleBy(rotated, Double.NaN, lowerZone, lowerZone.defaultSize),
        )
        val smallT =
            ImageTransformGeometry.applyPreset(
                null,
                TransformSizePreset.SMALL,
                lowerZone,
                lowerZone.defaultSize,
            )
        val largeT =
            ImageTransformGeometry.applyPreset(
                null,
                TransformSizePreset.LARGE,
                lowerZone,
                lowerZone.defaultSize,
            )
        assertEquals(
            TransformSizePreset.SMALL,
            ImageTransformGeometry.closestPreset(smallT, lowerZone, lowerZone.defaultSize),
        )
        assertEquals(
            TransformSizePreset.LARGE,
            ImageTransformGeometry.closestPreset(largeT, lowerZone, lowerZone.defaultSize),
        )

        // Domain helpers coverage
        assertThrows(IllegalArgumentException::class.java) { ImageGeometry(0, 10) }
        assertThrows(IllegalArgumentException::class.java) { ImageGeometry(10, -1) }
        assertNull(OriginalImage(Designs.fileId, Designs.owner, 0, 100).geometry())
        assertEquals(
            ImageGeometry(100, 200),
            OriginalImage(Designs.fileId, Designs.owner, 100, 200).geometry(),
        )
        assertNull(Designs.print.geometry())
        assertEquals(
            ImageGeometry(600, 400),
            Designs.print.copy(thumbnailWidthPx = 600, thumbnailHeightPx = 400).geometry(),
        )
        assertEquals("Plantilla 1", Designs.template.displayName())
        assertEquals("Plantilla 3", Designs.template.copy(presetName = "Plantilla 3").displayName())
        assertEquals(Designs.template.id, Designs.template.header().id)
        val analyzed =
            AnalyzedApplication(
                zoneId = lowerZone.id,
                zoneSizeId = lowerZone.defaultSize!!.id,
                fileId = Designs.fileId,
                printVersionId = null,
                side = DesignSide.FRONT,
                imageWidthPx = 800,
                imageHeightPx = 600,
                placement = valid,
                resolutionStatus = "SUFFICIENT",
                zoneSurchargeCents = 8000L,
                printSurchargeCents = 0L,
                totalSurchargeCents = 8000L,
            )
        assertEquals(ImageGeometry(800, 600), analyzed.geometry())
        assertNull(analyzed.copy(imageWidthPx = 0).geometry())

        // moveSelection with transform & geometry
        val initialSel =
            DesignSelection(
                zoneId = smallZone.id,
                zoneSizeId = smallZone.defaultSize!!.id,
                fileId = Designs.fileId,
                transform =
                    ImageTransformGeometry.initialTransform(
                        smallZone,
                        smallZone.defaultSize,
                        ImageGeometry(1000, 500),
                    ),
            )
        assertEquals(listOf(initialSel), moveSelection(listOf(initialSel), smallZone.id, smallZone))
        val movedList =
            moveSelection(
                listOf(initialSel),
                smallZone.id,
                lowerZone,
                ImageGeometry(1000, 500),
            )
        assertNotNull(movedList)
        assertEquals(lowerZone.id, movedList!!.single().zoneId)
        assertNotNull(movedList.single().transform)
        assertTrue(
            ImageTransformGeometry.fitsInZone(
                movedList.single().transform!!,
                lowerZone,
                lowerZone.defaultSize,
            ),
        )
    }
}
