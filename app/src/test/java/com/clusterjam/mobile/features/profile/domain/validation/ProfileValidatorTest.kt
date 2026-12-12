package com.clusterjam.mobile.features.profile.domain.validation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileValidatorTest {
    @Test
    fun phoneRequiresExactlyTenAsciiDigits() {
        assertNull(ProfileValidator.phoneError("0123456789"))
        for (invalid in
            listOf(
                "",
                "123456789",
                "12345678901",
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
    fun phoneInputAllowsPartialDigitsButRejectsFormattedAndOverlongValues() {
        assertTrue(ProfileValidator.isPhoneInput(""))
        assertTrue(ProfileValidator.isPhoneInput("55"))
        assertFalse(ProfileValidator.isPhoneInput("55 "))
        assertFalse(ProfileValidator.isPhoneInput("12345678901"))
    }
}
