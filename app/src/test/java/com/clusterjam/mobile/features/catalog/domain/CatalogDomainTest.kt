package com.clusterjam.mobile.features.catalog.domain

import com.clusterjam.mobile.core.network.IsoInstantParser
import com.clusterjam.mobile.features.catalog.domain.formatting.MxnPriceFormatter
import com.clusterjam.mobile.features.catalog.domain.model.CatalogFilter
import com.clusterjam.mobile.features.catalog.domain.model.CatalogValidationError
import com.clusterjam.mobile.features.catalog.domain.validation.CatalogFilterValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogDomainTest {
    @Test
    fun filterInputsEnforceSearchAndPriceLimitsWithoutChangingCents() {
        assertNull(CatalogFilterValidator.validateFilter(CatalogFilter(name = "A".repeat(60))))
        assertEquals(
            CatalogValidationError.NAME_TOO_LONG,
            CatalogFilterValidator.validateFilter(CatalogFilter(name = "A".repeat(61))),
        )
        assertEquals(99_999_999L, CatalogFilterValidator.parsePesosToCents("999999.99"))
        for (value in listOf("1000000", "1.234", "-1", "12a", "1,234.00")) {
            assertNull(CatalogFilterValidator.parsePesosToCents(value))
            assertFalse(CatalogFilterValidator.allowsPriceInput(value))
        }
        for (value in listOf("", "0", "0.", "0.0", "999999.99")) {
            assertTrue(CatalogFilterValidator.allowsPriceInput(value))
        }
        assertEquals(
            CatalogValidationError.INVALID_MAX_PRICE,
            CatalogFilterValidator.validateFilter(CatalogFilter(maxPriceCents = 100_000_000L)),
        )
    }

    @Test
    fun mxnPriceFormatterConvertsCentsExactlyWithoutFloatingPointDrift() {
        assertEquals("$0.00 MXN", MxnPriceFormatter.format(0L))
        assertEquals("$0.99 MXN", MxnPriceFormatter.format(99L))
        assertEquals("$220.00 MXN", MxnPriceFormatter.format(22_000L))
        assertEquals("$220.50 MXN", MxnPriceFormatter.format(22_050L))
        assertEquals("$1,250.99 MXN", MxnPriceFormatter.format(125_099L))
        assertEquals("$100,000.00 MXN", MxnPriceFormatter.format(10_000_000L))
    }

    @Test
    fun filterValidatorAndIsoInstantParserValidateBoundaryInputs() {
        assertEquals(22_000L, CatalogFilterValidator.parsePesosToCents("220"))
        assertEquals(22_050L, CatalogFilterValidator.parsePesosToCents("220.5"))
        assertEquals(22_050L, CatalogFilterValidator.parsePesosToCents("220.50"))
        assertNull(CatalogFilterValidator.parsePesosToCents("-10"))
        assertNull(CatalogFilterValidator.parsePesosToCents("12.345"))
        assertNull(CatalogFilterValidator.parsePesosToCents("abc"))

        assertEquals(
            CatalogValidationError.PRICE_RANGE_INVERTED,
            CatalogFilterValidator.validateFilter(
                CatalogFilter(minPriceCents = 30_000L, maxPriceCents = 20_000L),
            ),
        )
        assertNull(
            CatalogFilterValidator.validateFilter(
                CatalogFilter(
                    name = "Playera",
                    typeId = 1,
                    minPriceCents = 20_000L,
                    maxPriceCents = 20_000L,
                ),
            ),
        )

        // 2023-11-14T22:13:20Z == 1_700_000_000_000L
        assertEquals(1_700_000_000_000L, IsoInstantParser.parseEpochMillis("2023-11-14T22:13:20Z"))
        assertEquals(
            1_700_000_000_123L,
            IsoInstantParser.parseEpochMillis("2023-11-14T22:13:20.123456789Z"),
        )
        assertEquals(
            1_700_000_000_000L,
            IsoInstantParser.parseEpochMillis("2023-11-14T16:13:20-06:00"),
        )
        assertNull(IsoInstantParser.parseEpochMillis("not-a-timestamp"))
    }
}
