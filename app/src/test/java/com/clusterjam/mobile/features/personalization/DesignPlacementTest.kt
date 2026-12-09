package com.clusterjam.mobile.features.personalization

import com.clusterjam.mobile.features.personalization.domain.*
import org.junit.Assert.*
import org.junit.Test

class DesignPlacementTest {
    @Test
    fun movingArtworkPreservesTheSourceAndDoesNotInventAnAllowedSize() {
        assertNull(moveSelection(emptyList(), Designs.zoneId, Designs.back))
        assertNull(
            moveSelection(
                listOf(Designs.selection),
                Designs.zoneId,
                Designs.back.copy(sizes = emptyList()),
            ),
        )
        assertEquals(
            listOf(Designs.selection),
            moveSelection(listOf(Designs.selection), Designs.zoneId, Designs.zone),
        )
        val other = DesignSelection(Designs.owner, Designs.sizeId, fileId = Designs.fileId)
        val result = moveSelection(listOf(Designs.selection, other), Designs.zoneId, Designs.back)!!
        assertEquals(other, result[1])
        assertEquals(Designs.printVersion, result[0].printVersionId)
        assertEquals(Designs.secondSize, result[0].zoneSizeId)
    }

    @Test
    fun selectionsAreComparedWithoutDependingOnArrayOrder() {
        val second =
            Designs.selection.copy(zoneId = Designs.secondZone, zoneSizeId = Designs.secondSize)
        assertTrue(
            equivalentSelections(
                listOf(Designs.selection, second),
                listOf(second, Designs.selection),
            ),
        )
        assertFalse(equivalentSelections(listOf(Designs.selection), listOf(second)))
        assertFalse(validDesignId("1000"))
        assertFalse(validDesignId("invalid"))
        assertTrue(validDesignId(Designs.designId.uppercase()))
    }
}
