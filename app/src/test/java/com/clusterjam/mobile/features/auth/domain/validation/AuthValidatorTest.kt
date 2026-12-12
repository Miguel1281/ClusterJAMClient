package com.clusterjam.mobile.features.auth.domain.validation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AuthValidatorTest {
    @Test
    fun emailMustHaveValidFormatAndAtMost254Characters() {
        assertNull(AuthValidator.emailError("client@example.com"))
        assertNull(AuthValidator.emailError("a".repeat(242) + "@example.com"))
        val invalidEmails =
            listOf(
                "",
                "no-at-sign",
                "client @example.com",
                "a".repeat(243) + "@example.com",
            )
        for (email in invalidEmails) {
            assertEquals(AuthValidationError.INVALID_EMAIL, AuthValidator.emailError(email))
        }
    }

    @Test
    fun passwordMustMeetLengthCaseDigitAndSpecialCharacterRules() {
        assertEquals(AuthValidationError.PASSWORD_TOO_SHORT, AuthValidator.passwordError("Ab1!567"))
        assertNull(AuthValidator.passwordError("Abcdef1!"))
        assertEquals(
            AuthValidationError.PASSWORD_MISSING_CASE,
            AuthValidator.passwordError("12345678!"),
        )
        assertEquals(
            AuthValidationError.PASSWORD_MISSING_CASE,
            AuthValidator.passwordError("abcdef1!"),
        )
        assertEquals(
            AuthValidationError.PASSWORD_MISSING_CASE,
            AuthValidator.passwordError("ABCDEF1!"),
        )
        assertEquals(
            AuthValidationError.PASSWORD_MISSING_CASE,
            AuthValidator.passwordError("        "),
        )
        assertEquals(
            AuthValidationError.PASSWORD_MISSING_DIGIT,
            AuthValidator.passwordError("Abcdefg!"),
        )
        assertEquals(
            AuthValidationError.PASSWORD_MISSING_SPECIAL,
            AuthValidator.passwordError("Abcdefg1"),
        )
        assertEquals(
            AuthValidationError.PASSWORD_MISSING_SPECIAL,
            AuthValidator.passwordError("Abcdef 1"),
        )
        assertNull(AuthValidator.passwordError("A1!" + "b".repeat(61)))
        assertEquals(
            AuthValidationError.PASSWORD_TOO_LONG,
            AuthValidator.passwordError("A1!" + "b".repeat(62)),
        )
    }

    @Test
    fun newEmailLimitIs128WhileExistingAccountAccessKeeps254() {
        val boundary = "a".repeat(116) + "@example.com"
        assertNull(AuthValidator.emailError(boundary, AuthValidator.MAX_EMAIL_LENGTH))
        assertEquals(
            AuthValidationError.INVALID_EMAIL,
            AuthValidator.emailError("a$boundary", AuthValidator.MAX_EMAIL_LENGTH),
        )
        assertNull(AuthValidator.emailError("a$boundary"))
    }

    @Test
    fun codeKeepsLeadingZeroAndRequiresExactlySixAsciiDigits() {
        assertNull(AuthValidator.codeError("012345"))
        for (code in listOf("12345", "1234567", "12a456", " 12345", "１２３４５６")) {
            assertEquals(AuthValidationError.INVALID_CODE, AuthValidator.codeError(code))
        }
    }
}
