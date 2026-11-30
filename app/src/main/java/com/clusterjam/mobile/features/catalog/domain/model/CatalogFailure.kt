package com.clusterjam.mobile.features.catalog.domain.model

enum class CatalogValidationError {
    NAME_TOO_LONG,
    INVALID_MIN_PRICE,
    INVALID_MAX_PRICE,
    PRICE_RANGE_INVERTED,
    INVALID_FILTER_ID,
    INVALID_LIMIT,
    INVALID_CURSOR,
    INVALID_PRODUCT_ID,
}

class CatalogFailure(
    val code: String,
    val status: Int? = null,
    val validationErrors: List<String> = emptyList(),
    val traceId: String? = null,
    val retryAfterMillis: Long? = null,
    val validationError: CatalogValidationError? = null,
) : Exception(code)
