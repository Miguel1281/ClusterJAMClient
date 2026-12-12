package com.clusterjam.mobile.features.profile.domain.validation

import com.clusterjam.mobile.core.validation.TextInputRules
import com.clusterjam.mobile.features.auth.domain.validation.AuthValidator
import com.clusterjam.mobile.features.profile.domain.model.ProfileChanges

enum class ProfileValidationError {
    INVALID_NAME,
    INVALID_PHONE,
    INVALID_CONTACT_EMAIL,
    EMPTY_UPDATE,
}

object ProfileValidator {
    const val MAX_NAME_LENGTH = 80
    const val MAX_PHONE_LENGTH = 15

    fun nameError(value: String): ProfileValidationError? {
        val text = value.trim()
        return ProfileValidationError.INVALID_NAME.takeIf {
            TextInputRules.length(text) > MAX_NAME_LENGTH || !TextInputRules.isName(text)
        }
    }

    fun phoneError(value: String): ProfileValidationError? {
        val text = value.trim()
        return ProfileValidationError.INVALID_PHONE.takeIf {
            !Regex("^[0-9]{7,15}$").matches(text)
        }
    }

    fun contactEmailError(value: String): ProfileValidationError? =
        ProfileValidationError.INVALID_CONTACT_EMAIL.takeIf {
            AuthValidator.emailError(value.trim(), AuthValidator.MAX_EMAIL_LENGTH) != null
        }

    fun changesError(changes: ProfileChanges): ProfileValidationError? {
        if (changes.fullName == null && changes.phone == null && changes.contactEmail == null)
            return ProfileValidationError.EMPTY_UPDATE
        return changes.fullName?.let(::nameError)
            ?: changes.phone?.let(::phoneError)
            ?: changes.contactEmail?.let(::contactEmailError)
    }
}
