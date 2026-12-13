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
}
