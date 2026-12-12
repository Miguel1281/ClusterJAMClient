package com.clusterjam.mobile.core.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.input.KeyboardType
import com.clusterjam.mobile.R
import com.clusterjam.mobile.core.ui.theme.ClusterJAMClientTheme
import com.clusterjam.mobile.features.auth.presentation.components.AuthField
import com.clusterjam.mobile.features.auth.presentation.components.PasswordRequirements
import com.clusterjam.mobile.features.auth.presentation.registration.EmailConfirmationScreen
import com.clusterjam.mobile.features.auth.presentation.registration.RegistrationStep
import com.clusterjam.mobile.features.auth.presentation.registration.RegistrationUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "es-rMX-w412dp-h915dp")
class InputFieldsJvmTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun pastedPostalTextKeepsOnlyDigitsAndRefusesAnOverlongReplacement() {
        var value by mutableStateOf("")
        compose.setContent {
            ClusterJAMClientTheme {
                AuthField(
                    value,
                    { value = it },
                    "Código postal",
                    maxLength = 5,
                    digitsOnly = true,
                    keyboardType = KeyboardType.Number,
                )
            }
        }
        compose.onNodeWithText("Código postal").performTextReplacement("0a0123")
        compose.runOnIdle { assertEquals("00123", value) }
        compose.onNodeWithText("Código postal").performTextReplacement("123456")
        compose.runOnIdle { assertEquals("00123", value) }
        compose
            .onNodeWithText(compose.activity.getString(R.string.input_max_length, 5))
            .assertExists()
    }

    @Test
    fun overlongPasswordPasteDoesNotTruncateOrReplaceTheExistingSecret() {
        var value by mutableStateOf("Abcdefgh")
        compose.setContent {
            ClusterJAMClientTheme {
                AuthField(value, { value = it }, "Contraseña", password = true, maxLength = 64)
            }
        }
        compose.onNodeWithText("Contraseña").performTextReplacement("A" + "b".repeat(64))
        compose.runOnIdle { assertEquals("Abcdefgh", value) }
    }

    @Test
    fun addressSummaryLabelsEveryValueWithoutDisplayingCountryOrAnEmptyInterior() {
        compose.setContent {
            ClusterJAMClientTheme {
                AddressDetails(
                    recipient = "María López",
                    street = "5 de Mayo",
                    exteriorNumber = "S/N",
                    interiorNumber = null,
                    neighborhood = "Centro",
                    municipality = "Cuauhtémoc",
                    state = "CDMX",
                    postalCode = "00123",
                )
            }
        }
        for (text in
            listOf(
                "Nombre del destinatario: María López",
                "Calle: 5 de Mayo",
                "Número exterior: S/N",
                "Colonia: Centro",
                "Municipio: Cuauhtémoc",
                "Estado: CDMX",
                "Código postal: 00123",
            )) {
            compose.onNodeWithText(text).assertExists()
        }
        compose.onNodeWithText("País", substring = true).assertDoesNotExist()
        compose.onNodeWithText("MX", substring = false).assertDoesNotExist()
        compose.onNodeWithText("Número interior", substring = true).assertDoesNotExist()
    }

    @Test
    fun passwordRequirementsTrackLengthCaseDigitAndSpecialCharacter() {
        var password by mutableStateOf("Abcdefgh")
        compose.setContent { ClusterJAMClientTheme { PasswordRequirements(password) } }
        compose.onNodeWithText("✓ Entre 8 y 64 caracteres").assertExists()
        compose.onNodeWithText("✓ Al menos una mayúscula").assertExists()
        compose.onNodeWithText("✓ Al menos una minúscula").assertExists()
        compose.onNodeWithText("○ Al menos un número").assertExists()
        compose.onNodeWithText("○ Al menos un carácter especial").assertExists()

        compose.runOnIdle { password = "Abcdef1!" }
        compose.onNodeWithText("✓ Al menos un número").assertExists()
        compose.onNodeWithText("✓ Al menos un carácter especial").assertExists()
    }

    @Test
    fun emailConfirmationDisplaysReadOnlyEmailWithoutChangeHint() {
        compose.setContent {
            ClusterJAMClientTheme {
                EmailConfirmationScreen(
                    state =
                        RegistrationUiState(
                            email = "cliente@ejemplo.com",
                            step = RegistrationStep.WAITING_CODE,
                        ),
                    onCodeChange = {},
                    onConfirm = {},
                    onResend = {},
                    onBackToLogin = {},
                )
            }
        }
        compose.onNodeWithText("Correo pendiente de confirmar").assertExists()
        compose.onNodeWithText("cliente@ejemplo.com").assertExists()
        compose.onNode(hasText("cliente@ejemplo.com") and hasSetTextAction()).assertDoesNotExist()
        compose
            .onNodeWithText("Puedes cambiar el correo", substring = true)
            .assertDoesNotExist()
    }
}
