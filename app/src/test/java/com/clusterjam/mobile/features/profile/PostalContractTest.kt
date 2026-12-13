package com.clusterjam.mobile.features.profile

import com.clusterjam.mobile.core.network.isProtectedProfileRequest
import com.clusterjam.mobile.features.profile.data.mapper.toRequest
import com.clusterjam.mobile.features.profile.data.remote.dto.*
import com.clusterjam.mobile.features.profile.domain.model.*
import com.google.gson.Gson
import okhttp3.Request
import org.junit.Assert.*
import org.junit.Test

class PostalContractTest {
    @Test
    fun onlyPostalGetOnConfiguredGatewayReceivesAuthorization() {
        val base = "https://gateway.example/"
        assertTrue(
            isProtectedProfileRequest(
                Request.Builder().url(base + "api/v1/profiles/postal-codes/06000").build(),
                base,
            ),
        )
        for (path in
            listOf(
                "api/v1/profiles/postal-codes/6000",
                "api/v1/profiles/postal-codes/abcde",
                "api/v1/internal/postal-codes/06000",
            )) assertFalse(
            isProtectedProfileRequest(Request.Builder().url(base + path).build(), base),
        )
        assertFalse(
            isProtectedProfileRequest(
                Request.Builder()
                    .url("https://other.example/api/v1/profiles/postal-codes/06000")
                    .build(),
                base,
            ),
        )
    }

    @Test
    fun missingNeighborhoodIsRequestOnlyAndRequiresExplicitFlag() {
        val fields =
            AddressFields(
                "Casa",
                "Ana",
                "Reforma",
                "1",
                null,
                "Nueva",
                "Cuauhtémoc",
                "Ciudad de México",
                "06000",
                isDefault = false,
            )
        val request = fields.toRequest()
        assertFalse(Gson().toJson(request).contains("neighborhoodNotListed"))
        val json = Gson().toJson(request.copy(neighborhoodNotListed = true))
        assertTrue(json.contains("\"neighborhoodNotListed\":true"))
        assertTrue(json.contains("\"interiorNumber\":null"))
        assertTrue(json.contains("\"postalCode\":\"06000\""))
    }

    @Test
    fun responseDistinguishesOutageFromMissingPostalCodeAndRejectsMismatchedCodes() {
        assertEquals(
            PostalStatus.MANUAL,
            PostalLookupDto("06000", "unavailable", true, emptyList()).toDomain("06000").status,
        )
        assertEquals(
            PostalStatus.NOT_FOUND,
            PostalLookupDto("06000", "not_found", false, emptyList()).toDomain("06000").status,
        )
        assertThrows(ProfileFailure::class.java) {
            PostalLookupDto("01000", "unavailable", true, emptyList()).toDomain("06000")
        }
        assertThrows(ProfileFailure::class.java) {
            PostalLookupDto("06000", "found", false, emptyList()).toDomain("06000")
        }
    }
}
