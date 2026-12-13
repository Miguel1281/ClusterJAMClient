package com.clusterjam.mobile.core.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.input.KeyboardType
import com.clusterjam.mobile.core.ui.theme.ClusterJAMClientTheme
import com.clusterjam.mobile.features.auth.presentation.components.AuthField
import com.clusterjam.mobile.features.auth.presentation.recovery.PasswordRecoveryScreen
import com.clusterjam.mobile.features.auth.presentation.recovery.PasswordRecoveryStep
import com.clusterjam.mobile.features.auth.presentation.recovery.PasswordRecoveryUiState
import com.clusterjam.mobile.features.auth.presentation.registration.EmailConfirmationScreen
import com.clusterjam.mobile.features.auth.presentation.registration.RegisterScreen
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
        compose.onNodeWithText("Máximo 5 caracteres", substring = true).assertDoesNotExist()
        compose.onNodeWithText("5/5", substring = true).assertDoesNotExist()
        compose
            .onNodeWithText("Código postal")
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Error))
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
    fun addressSummaryIsCompactWithoutDisplayingCountryOrAnEmptyInterior() {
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
        for (text in listOf("María López", "5 de Mayo · S/N", "Centro, Cuauhtémoc, CDMX, 00123")) {
            compose.onNodeWithText(text).assertExists()
        }
        compose.onNodeWithText("Nombre del destinatario:", substring = true).assertDoesNotExist()
        compose.onNodeWithText("País", substring = true).assertDoesNotExist()
        compose.onNodeWithText("MX", substring = false).assertDoesNotExist()
        compose.onNodeWithText("Número interior", substring = true).assertDoesNotExist()
    }

    @Test
    fun registrationAndRecoveryKeepOnlyTheOriginalBriefPasswordHint() {
        var recovering by mutableStateOf(false)
        compose.setContent {
            ClusterJAMClientTheme {
                if (recovering)
                    PasswordRecoveryScreen(
                        PasswordRecoveryUiState(
                            email = "cliente@ejemplo.com",
                            step = PasswordRecoveryStep.ENTER_CODE,
                        ),
                        {},
                        {},
                        {},
                        {},
                        {},
                        {},
                        {},
                        {},
                    )
                else RegisterScreen({}, { _, _ -> })
            }
        }
        fun assertClean() {
            compose.onNodeWithText("Al menos 8 caracteres.").assertExists()
            for (text in
                listOf(
                    "0/64",
                    "○",
                    "✓",
                    "Al menos una mayúscula",
                    "Al menos un carácter especial",
                )) compose.onNodeWithText(text, substring = true).assertDoesNotExist()
        }
        assertClean()
        compose.runOnIdle { recovering = true }
        assertClean()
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
        compose.onNodeWithText("Puedes cambiar el correo", substring = true).assertDoesNotExist()
    }
}
