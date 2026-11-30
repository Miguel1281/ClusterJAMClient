package com.clusterjam.mobile.features.catalog.presentation

import com.clusterjam.mobile.R
import com.clusterjam.mobile.features.auth.domain.model.AuthFailure
import com.clusterjam.mobile.features.auth.presentation.AuthMessage
import com.clusterjam.mobile.features.auth.presentation.AuthMessageMapper
import com.clusterjam.mobile.features.catalog.domain.model.CatalogFailure
import com.clusterjam.mobile.features.catalog.domain.model.CatalogValidationError

object CatalogMessageMapper {
    fun failure(error: Throwable): AuthMessage {
        val failure = error as? CatalogFailure ?: return AuthMessage(R.string.auth_error_unexpected)
        failure.validationError?.let {
            return validation(it)
        }
        return when {
            failure.code == "NOT_FOUND" || failure.status == 404 ->
                AuthMessage(R.string.catalog_error_not_found)
            failure.code in setOf("VALIDATION_ERROR", "UNPROCESSABLE_ENTITY") ||
                failure.status == 422 -> AuthMessage(R.string.catalog_error_validation)
            else -> AuthMessageMapper.failure(AuthFailure(failure.code, failure.status))
        }
    }

    fun validation(error: CatalogValidationError): AuthMessage =
        AuthMessage(
            when (error) {
                CatalogValidationError.NAME_TOO_LONG -> R.string.catalog_error_name_too_long
                CatalogValidationError.INVALID_MIN_PRICE -> R.string.catalog_error_invalid_min_price
                CatalogValidationError.INVALID_MAX_PRICE -> R.string.catalog_error_invalid_max_price
                CatalogValidationError.PRICE_RANGE_INVERTED ->
                    R.string.catalog_error_price_range_inverted
                CatalogValidationError.INVALID_PRODUCT_ID -> R.string.catalog_error_not_found
                else -> R.string.catalog_error_validation
            },
        )
}
