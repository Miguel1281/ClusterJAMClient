package com.clusterjam.mobile.features.profile.domain.validation

import com.clusterjam.mobile.features.profile.data.mapper.toRequest
import com.clusterjam.mobile.features.profile.data.remote.dto.AddressRequestDto
import com.clusterjam.mobile.features.profile.domain.model.AddressFields
import com.clusterjam.mobile.features.profile.domain.model.DEFAULT_ADDRESS_COUNTRY
import com.clusterjam.mobile.features.profile.presentation.addresses.AddressStage
import com.clusterjam.mobile.features.profile.presentation.addresses.AddressUiState
import com.clusterjam.mobile.features.profile.presentation.addresses.toFormValues
import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AddressValidatorTest {
    private val validValues =
        mapOf(
            AddressField.LABEL to "Casa",
            AddressField.RECIPIENT to "María López",
            AddressField.STREET to "Av. Reforma",
            AddressField.EXTERIOR_NUMBER to "123",
            AddressField.INTERIOR_NUMBER to "",
            AddressField.NEIGHBORHOOD to "Centro",
            AddressField.MUNICIPALITY to "Cuauhtémoc",
            AddressField.STATE to "Ciudad de México",
            AddressField.POSTAL_CODE to "06000",
        )

    @Test
    fun `editable address fields omit country and end with postal code`() {
        val fields = AddressField.values()
        assertEquals(9, fields.size)
        assertEquals(AddressField.POSTAL_CODE, fields.last())
    }

    @Test
    fun `ui state fields default country to MX without asking the user`() {
        val state =
            AddressUiState(stage = AddressStage.CREATE, values = validValues, isDefault = true)
        val fields = state.fields()

        assertEquals(DEFAULT_ADDRESS_COUNTRY, fields.country)
        assertNull(fields.interiorNumber)
        assertTrue(fields.isDefault)
        assertNull(AddressValidator.invalidField(fields))
        assertEquals(validValues, fields.toFormValues())
    }

    @Test
    fun `normalize defaults blank country to MX and trims editable fields`() {
        val raw =
            AddressFields(
                label = " Casa ",
                recipient = " María López ",
                street = " Reforma ",
                exteriorNumber = " 123 ",
                interiorNumber = "  ",
                neighborhood = " Centro ",
                municipality = " Cuauhtémoc ",
                state = " CDMX ",
                postalCode = " 06000 ",
                country = "  ",
                isDefault = false,
            )

        val normalized = AddressValidator.normalize(raw)

        assertEquals("MX", normalized.country)
        assertNull(normalized.interiorNumber)
        assertEquals("Casa", normalized.label)
        assertNull(AddressValidator.invalidField(normalized))
    }

    @Test
    fun `invalidField flags blank or oversized editable fields`() {
        val state =
            AddressUiState(
                stage = AddressStage.CREATE,
                values = validValues + (AddressField.POSTAL_CODE to "060001"),
            )
        assertEquals(AddressField.POSTAL_CODE, AddressValidator.invalidField(state.fields()))
    }

    @Test
    fun `request serializer includes default MX country and null interior number`() {
        val fields = AddressUiState(stage = AddressStage.CREATE, values = validValues).fields()
        val json = Gson().toJson(fields.toRequest(), AddressRequestDto::class.java)

        assertTrue(json.contains("\"country\":\"MX\""))
        assertTrue(json.contains("\"interiorNumber\":null"))
    }

    @Test
    fun `postal code requires five ASCII digits and preserves leading zeroes`() {
        val valid = AddressUiState(values = validValues).fields()
        for (postal in listOf("1234", "123456", "ABCDE", "12 45", "１２３４５")) {
            assertEquals(
                AddressField.POSTAL_CODE,
                AddressValidator.invalidField(valid.copy(postalCode = postal)),
            )
        }
        assertNull(AddressValidator.invalidField(valid.copy(postalCode = "00123")))
    }

    @Test
    fun `address numbers support letters slash and hyphen within ten characters`() {
        val valid = AddressUiState(values = validValues).fields()
        for (number in listOf("S/N", "12B", "4-A", "1234567890")) {
            assertNull(
                AddressValidator.invalidField(
                    valid.copy(exteriorNumber = number, interiorNumber = number),
                ),
            )
        }
        assertEquals(
            AddressField.EXTERIOR_NUMBER,
            AddressValidator.invalidField(valid.copy(exteriorNumber = "12345678901")),
        )
        assertEquals(
            AddressField.INTERIOR_NUMBER,
            AddressValidator.invalidField(valid.copy(interiorNumber = "#12")),
        )
    }

    @Test
    fun `recipient rejects digits but street and municipality accept numbered names`() {
        val valid = AddressUiState(values = validValues).fields()
        assertEquals(
            AddressField.RECIPIENT,
            AddressValidator.invalidField(valid.copy(recipient = "Juan123")),
        )
        assertNull(
            AddressValidator.invalidField(
                valid.copy(
                    recipient = "María O’Connor-López",
                    street = "5 de Mayo",
                    municipality = "115",
                ),
            ),
        )
        val normalized = AddressValidator.normalize(valid.copy(recipient = "  María   López  "))
        assertEquals("María López", normalized.recipient)
    }

    @Test
    fun `all editable text fields enforce the new boundaries`() {
        for (field in AddressField.values().filter { it != AddressField.POSTAL_CODE }) {
            val atLimit = validValues + (field to "A".repeat(field.limit))
            assertNull(AddressValidator.invalidField(AddressUiState(values = atLimit).fields()))
            val overLimit = validValues + (field to "A".repeat(field.limit + 1))
            assertEquals(
                field,
                AddressValidator.invalidField(AddressUiState(values = overLimit).fields()),
            )
        }
    }
}
