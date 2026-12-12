package com.clusterjam.mobile.features.profile.domain.validation

import org.junit.Assert.*
import org.junit.Test

class ProfileValidatorTest {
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
    fun phonesRequireBetweenSevenAndFifteenAsciiDigits() {
        for (phone in listOf("0012345", "521234567890123")) assertNull(
            ProfileValidator.phoneError(phone),
        )
        for (phone in
            listOf(
                "123456",
                "1".repeat(16),
                "123ABC4567",
                "+525512345678",
                "55 12345678",
                "１２３４５６７",
            )) {
            assertEquals(ProfileValidationError.INVALID_PHONE, ProfileValidator.phoneError(phone))
        }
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
