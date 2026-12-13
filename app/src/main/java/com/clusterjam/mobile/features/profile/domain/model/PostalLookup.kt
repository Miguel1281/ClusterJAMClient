package com.clusterjam.mobile.features.profile.domain.model

data class PostalSettlement(val state: String, val municipality: String, val neighborhood: String)

enum class PostalStatus {
    IDLE,
    LOADING,
    FOUND,
    NOT_FOUND,
    MANUAL,
}

data class PostalLookup(
    val postalCode: String,
    val status: PostalStatus,
    val settlements: List<PostalSettlement> = emptyList(),
)
