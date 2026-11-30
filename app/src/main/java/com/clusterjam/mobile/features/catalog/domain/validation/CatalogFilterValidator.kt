package com.clusterjam.mobile.features.catalog.domain.validation

import com.clusterjam.mobile.features.catalog.domain.model.CatalogFilter
import com.clusterjam.mobile.features.catalog.domain.model.CatalogValidationError
import java.math.BigDecimal

object CatalogFilterValidator {
    const val MAX_NAME_LENGTH = 120
    const val MAX_SMALL_ID = 32767
    const val MIN_LIMIT = 1
    const val MAX_LIMIT = 100
    const val MAX_CURSOR_LENGTH = 512

    private val UUID_REGEX =
        Regex("^[a-fA-F0-9]{8}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{12}$")
    private val PESOS_REGEX = Regex("^\\d+(?:\\.\\d{1,2})?$")

    fun isValidUuid(value: String): Boolean = UUID_REGEX.matches(value)

    fun isValidSmallId(value: Int): Boolean = value in 1..MAX_SMALL_ID

    fun parsePesosToCents(input: String): Long? {
        val trimmed = input.trim()
        if (!PESOS_REGEX.matches(trimmed)) return null
        return try {
            val cents = BigDecimal(trimmed).movePointRight(2).longValueExact()
            cents.takeIf { it >= 0L }
        } catch (_: ArithmeticException) {
            null
        } catch (_: NumberFormatException) {
            null
        }
    }

    fun normalize(filter: CatalogFilter): CatalogFilter =
        filter.copy(name = filter.name?.trim()?.takeIf { it.isNotEmpty() })

    fun validateFilter(filter: CatalogFilter): CatalogValidationError? {
        val name = filter.name
        if (name != null && name.length > MAX_NAME_LENGTH) {
            return CatalogValidationError.NAME_TOO_LONG
        }
        if (filter.typeId != null && !isValidSmallId(filter.typeId)) {
            return CatalogValidationError.INVALID_FILTER_ID
        }
        if (filter.sizeId != null && !isValidSmallId(filter.sizeId)) {
            return CatalogValidationError.INVALID_FILTER_ID
        }
        if (filter.colorId != null && !isValidSmallId(filter.colorId)) {
            return CatalogValidationError.INVALID_FILTER_ID
        }
        if (filter.minPriceCents != null && filter.minPriceCents < 0L) {
            return CatalogValidationError.INVALID_MIN_PRICE
        }
        if (filter.maxPriceCents != null && filter.maxPriceCents < 0L) {
            return CatalogValidationError.INVALID_MAX_PRICE
        }
        if (
            filter.minPriceCents != null &&
                filter.maxPriceCents != null &&
                filter.minPriceCents > filter.maxPriceCents
        ) {
            return CatalogValidationError.PRICE_RANGE_INVERTED
        }
        return null
    }

    fun validatePagination(limit: Int, cursor: String?): CatalogValidationError? {
        if (limit !in MIN_LIMIT..MAX_LIMIT) return CatalogValidationError.INVALID_LIMIT
        if (cursor != null && (cursor.isBlank() || cursor.length > MAX_CURSOR_LENGTH)) {
            return CatalogValidationError.INVALID_CURSOR
        }
        return null
    }
}
