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
    fun passwordRequiresAtLeastEightCharacters() {
        assertEquals(AuthValidationError.PASSWORD_TOO_SHORT, AuthValidator.passwordError("1234567"))
        assertNull(AuthValidator.passwordError("12345678"))
        assertNull(AuthValidator.passwordError("abcdefgh"))
        assertNull(AuthValidator.passwordError("ABCDEFGH"))
        assertNull(AuthValidator.passwordError("        "))
        assertNull(AuthValidator.passwordError("a".repeat(65)))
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
