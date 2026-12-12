package com.clusterjam.mobile.features.profile.domain.validation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileValidatorTest {
    @Test
    fun phoneRequiresExactlyTenAsciiDigits() {
        for (valid in listOf("0123456789", "5512345678")) {
            assertNull(ProfileValidator.phoneError(valid))
        }
        for (invalid in
            listOf(
                "",
                "0012345",
                "123456789",
                "12345678901",
                "521234567890123",
                "1".repeat(16),
                "123ABC4567",
                " 0123456789",
                "0123456789 ",
                "55 12345678",
                "55-12345678",
                "(55)12345678",
                "+525512345678",
                "０123456789",
            )) {
            assertEquals(ProfileValidationError.INVALID_PHONE, ProfileValidator.phoneError(invalid))
        }
    }

    @Test
    fun namesSupportAccentsAndCompoundNamesButRejectDigitsAndBlankText() {
        for (name in listOf("María José", "O’Connor", "Ana-María", "A".repeat(80))) {
            assertNull(ProfileValidator.nameError(name))
        }
        for (name in listOf(" ", "Juan123", "Juan@", "---", "Ana\nMaría", "A".repeat(81))) {
            assertEquals(ProfileValidationError.INVALID_NAME, ProfileValidator.nameError(name))
        }
    }

    @Test
    fun phoneInputAllowsPartialDigitsButRejectsFormattedAndOverlongValues() {
        assertTrue(ProfileValidator.isPhoneInput(""))
        assertTrue(ProfileValidator.isPhoneInput("55"))
        assertFalse(ProfileValidator.isPhoneInput("55 "))
        assertFalse(ProfileValidator.isPhoneInput("12345678901"))
    }

    @Test
    fun contactEmailUsesTheNewLimitAndRejectsWhitespace() {
        assertNull(ProfileValidator.contactEmailError("client@example.com"))
        assertEquals(
            ProfileValidationError.INVALID_CONTACT_EMAIL,
            ProfileValidator.contactEmailError("client @example.com"),
        )
        assertEquals(
            ProfileValidationError.INVALID_CONTACT_EMAIL,
            ProfileValidator.contactEmailError("a".repeat(117) + "@example.com"),
        )
    }
}
