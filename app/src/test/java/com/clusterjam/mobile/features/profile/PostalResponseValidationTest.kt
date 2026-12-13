package com.clusterjam.mobile.features.profile

import com.clusterjam.mobile.features.profile.data.remote.dto.*
import com.clusterjam.mobile.features.profile.domain.model.*
import org.junit.Assert.*
import org.junit.Test

class PostalResponseValidationTest {
    private val row = PostalSettlementDto("Ciudad de México", "Cuauhtémoc", "Centro")
    private val found = PostalLookupDto("06000", "found", false, listOf(row))

    @Test
    fun validCatalogPreservesUnicodeNamesAndAllNeighborhoods() {
        val second = row.copy(neighborhood = "San José (Área 2)")
        val result = found.copy(settlements = listOf(row, second)).toDomain("06000")
        assertEquals(PostalStatus.FOUND, result.status)
        assertEquals(
            listOf("Centro", "San José (Área 2)"),
            result.settlements.map { it.neighborhood },
        )
        assertEquals("Cuauhtémoc", result.settlements[1].municipality)
    }

    @Test
    fun incompleteOrContradictoryEnvelopesCannotEnableManualEntryOrClaimAMatch() {
        val invalid =
            listOf(
                found.copy(postalCode = null),
                found.copy(postalCode = "01000"),
                found.copy(status = null),
                found.copy(status = "unknown"),
                found.copy(manualEntryAllowed = null),
                found.copy(manualEntryAllowed = true),
                found.copy(settlements = null),
                found.copy(settlements = emptyList()),
                found.copy(status = "not_found"),
                found.copy(status = "unavailable", manualEntryAllowed = true),
                found.copy(status = "unavailable", settlements = emptyList()),
                found.copy(
                    status = "not_found",
                    manualEntryAllowed = true,
                    settlements = emptyList(),
                ),
            )
        for (response in invalid) {
            val failure = assertThrows(ProfileFailure::class.java) { response.toDomain("06000") }
            assertEquals("INVALID_RESPONSE", failure.code)
        }
    }

    @Test
    fun eachGeographicFieldRejectsMissingBlankOversizedOrControlText() {
        for (text in listOf(null, "", "  ", "x".repeat(121), "Centro\nSur", "Centro\u0000")) {
            for (invalid in
                listOf(
                    row.copy(state = text),
                    row.copy(municipality = text),
                    row.copy(neighborhood = text),
                )) {
                assertThrows(ProfileFailure::class.java) {
                    found.copy(settlements = listOf(invalid)).toDomain("06000")
                }
            }
        }
    }

    @Test
    fun geographicNamesAtTheDatabaseLimitAreAcceptedWithoutTruncation() {
        val longest = row.copy(neighborhood = "Á".repeat(120))
        assertEquals(
            longest.neighborhood,
            found
                .copy(settlements = listOf(longest))
                .toDomain("06000")
                .settlements
                .single()
                .neighborhood,
        )
    }
}
