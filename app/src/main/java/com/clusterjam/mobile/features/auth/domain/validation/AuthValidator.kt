package com.clusterjam.mobile.features.auth.domain.validation

import com.clusterjam.mobile.core.validation.TextInputRules

enum class AuthValidationError {
    INVALID_EMAIL,
    PASSWORD_REQUIRED,
    PASSWORD_TOO_SHORT,
    PASSWORD_TOO_LONG,
    PASSWORD_MISSING_CASE,
    PASSWORD_MISSING_DIGIT,
    PASSWORD_MISSING_SPECIAL,
    INVALID_CODE,
    RECOVERY_CODE_REQUIRED,
}

object AuthValidator {
    const val MAX_EMAIL_LENGTH = 128
    const val MAX_EXISTING_EMAIL_LENGTH = 254
    const val MIN_PASSWORD_LENGTH = 8
    const val MAX_PASSWORD_LENGTH = 64

    fun hasDigit(password: String): Boolean = password.any { it in '0'..'9' }

    fun hasSpecialCharacter(password: String): Boolean = password.any {
        !it.isLetterOrDigit() && !it.isWhitespace() && !it.isISOControl()
    }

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
        when {
            TextInputRules.length(password) < MIN_PASSWORD_LENGTH ->
                AuthValidationError.PASSWORD_TOO_SHORT
            TextInputRules.length(password) > MAX_PASSWORD_LENGTH ->
                AuthValidationError.PASSWORD_TOO_LONG
            !password.any(Char::isUpperCase) || !password.any(Char::isLowerCase) ->
                AuthValidationError.PASSWORD_MISSING_CASE
            !hasDigit(password) -> AuthValidationError.PASSWORD_MISSING_DIGIT
            !hasSpecialCharacter(password) -> AuthValidationError.PASSWORD_MISSING_SPECIAL
            else -> null
        }

    fun codeError(code: String): AuthValidationError? =
        if (!Regex("^[0-9]{6}$").matches(code)) AuthValidationError.INVALID_CODE else null
}
