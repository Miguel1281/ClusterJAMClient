package com.clusterjam.mobile.features.profile.data.remote.dto

import com.clusterjam.mobile.features.profile.domain.model.*

data class PostalSettlementDto(
    val state: String?,
    val municipality: String?,
    val neighborhood: String?,
)

data class PostalLookupDto(
    val postalCode: String?,
    val status: String?,
    val manualEntryAllowed: Boolean?,
    val settlements: List<PostalSettlementDto>?,
) {
    fun toDomain(expected: String): PostalLookup {
        if (postalCode != expected) throw ProfileFailure("INVALID_RESPONSE")
        val resolved =
            when (status) {
                "found" -> PostalStatus.FOUND
                "not_found" -> PostalStatus.NOT_FOUND
                "unavailable" -> PostalStatus.MANUAL
                else -> throw ProfileFailure("INVALID_RESPONSE")
            }
        if (manualEntryAllowed != (resolved == PostalStatus.MANUAL))
            throw ProfileFailure("INVALID_RESPONSE")
        val rows = settlements ?: throw ProfileFailure("INVALID_RESPONSE")
        val mapped = rows.map {
            fun required(value: String?): String =
                value?.takeIf { text ->
                    text.isNotBlank() &&
                        text.codePointCount(0, text.length) <= 120 &&
                        !text.any(Char::isISOControl)
                } ?: throw ProfileFailure("INVALID_RESPONSE")
            PostalSettlement(
                required(it.state),
                required(it.municipality),
                required(it.neighborhood),
            )
        }
        if ((resolved == PostalStatus.FOUND) != mapped.isNotEmpty())
            throw ProfileFailure("INVALID_RESPONSE")
        return PostalLookup(expected, resolved, mapped)
    }
}
