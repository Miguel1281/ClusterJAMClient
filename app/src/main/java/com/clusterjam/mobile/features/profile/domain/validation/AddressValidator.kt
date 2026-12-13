package com.clusterjam.mobile.features.profile.domain.validation

import com.clusterjam.mobile.core.validation.TextInputRules
import com.clusterjam.mobile.features.profile.domain.model.AddressFields
import com.clusterjam.mobile.features.profile.domain.model.DEFAULT_ADDRESS_COUNTRY
import java.util.Locale
import java.util.UUID

enum class AddressField(val limit: Int) {
    LABEL(30),
    RECIPIENT(80),
    STREET(100),
    EXTERIOR_NUMBER(10),
    INTERIOR_NUMBER(10),
    NEIGHBORHOOD(120),
    MUNICIPALITY(120),
    STATE(120),
    POSTAL_CODE(5),
}

object AddressValidator {
    fun isAddressId(value: String): Boolean =
        try {
            UUID.fromString(value).toString().equals(value, ignoreCase = true)
        } catch (_: IllegalArgumentException) {
            false
        }

    fun normalize(value: AddressFields): AddressFields =
        value.copy(
            label = TextInputRules.normalizeText(value.label),
            recipient = TextInputRules.normalizeText(value.recipient),
            street = TextInputRules.normalizeText(value.street),
            exteriorNumber = TextInputRules.normalizeText(value.exteriorNumber),
            interiorNumber =
                value.interiorNumber
                    ?.let(TextInputRules::normalizeText)
                    ?.takeIf(String::isNotEmpty),
            // Preserve geographic spellings and internal spaces from saved addresses.
            neighborhood = value.neighborhood.trim(),
            municipality = value.municipality.trim(),
            state = value.state.trim(),
            postalCode = value.postalCode.trim(),
            country =
                value.country.trim().uppercase(Locale.ROOT).ifEmpty { DEFAULT_ADDRESS_COUNTRY },
        )

    fun invalidField(value: AddressFields): AddressField? {
        val values =
            listOf(
                value.label,
                value.recipient,
                value.street,
                value.exteriorNumber,
                value.interiorNumber,
                value.neighborhood,
                value.municipality,
                value.state,
                value.postalCode,
            )
        for ((index, field) in AddressField.values().withIndex()) {
            val text = values[index]
            if (field == AddressField.INTERIOR_NUMBER && text == null) continue
            if (
                text == null ||
                    text.isBlank() ||
                    text.codePointCount(0, text.length) > field.limit ||
                    text.any(Char::isISOControl) ||
                    !validContent(field, text)
            )
                return field
        }
        return null
    }

    fun allowsInput(field: AddressField, value: String): Boolean =
        when (field) {
            AddressField.RECIPIENT,
            AddressField.STATE -> TextInputRules.allowsName(value)
            AddressField.EXTERIOR_NUMBER,
            AddressField.INTERIOR_NUMBER -> TextInputRules.allowsAddressNumber(value)
            AddressField.POSTAL_CODE -> value.all { it in '0'..'9' }
            else -> TextInputRules.allowsAddressText(value)
        }

    private fun validContent(field: AddressField, value: String): Boolean =
        when (field) {
            AddressField.RECIPIENT,
            AddressField.STATE -> TextInputRules.isName(value)
            AddressField.EXTERIOR_NUMBER,
            AddressField.INTERIOR_NUMBER -> TextInputRules.isAddressNumber(value)
            AddressField.POSTAL_CODE -> Regex("^[0-9]{5}$").matches(value)
            else -> TextInputRules.isAddressText(value)
        }
}
