package com.clusterjam.mobile.features.auth.domain.validation

import com.clusterjam.mobile.core.validation.TextInputRules

enum class AuthValidationError {
    INVALID_EMAIL,
    PASSWORD_REQUIRED,
    PASSWORD_TOO_SHORT,
    INVALID_CODE,
    RECOVERY_CODE_REQUIRED,
}

object AuthValidator {
    const val MAX_EMAIL_LENGTH = 128
    const val MAX_EXISTING_EMAIL_LENGTH = 254
    const val MIN_PASSWORD_LENGTH = 8

    // Existing accounts must remain accessible through login and recovery.
    fun emailError(email: String, maximum: Int = MAX_EXISTING_EMAIL_LENGTH): AuthValidationError? =
        if (
            email.length > maximum ||
                !Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$").matches(email) ||
                email.any(Char::isISOControl)
        ) {
            AuthValidationError.INVALID_EMAIL
        } else {
            null
        }

    fun passwordError(password: String): AuthValidationError? =
        if (TextInputRules.length(password) < MIN_PASSWORD_LENGTH) {
            AuthValidationError.PASSWORD_TOO_SHORT
        } else {
            null
        }

    fun codeError(code: String): AuthValidationError? =
        if (!Regex("^[0-9]{6}$").matches(code)) AuthValidationError.INVALID_CODE else null
}
