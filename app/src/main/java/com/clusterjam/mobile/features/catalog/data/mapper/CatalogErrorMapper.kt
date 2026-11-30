package com.clusterjam.mobile.features.catalog.data.mapper

import com.clusterjam.mobile.features.auth.domain.model.AuthFailure
import com.clusterjam.mobile.features.catalog.domain.model.CatalogFailure
import java.io.IOException

internal fun mapCatalogError(error: Exception): CatalogFailure =
    when (error) {
        is CatalogFailure -> error
        is AuthFailure ->
            CatalogFailure(
                code = error.code,
                status = error.status,
                validationErrors = error.validationErrors,
                traceId = error.traceId,
                retryAfterMillis = error.retryAfterMillis,
            )
        is IOException -> CatalogFailure("NETWORK_ERROR")
        else -> CatalogFailure("UNEXPECTED_ERROR")
    }
