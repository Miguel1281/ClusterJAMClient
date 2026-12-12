package com.clusterjam.mobile

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.clusterjam.mobile.app.navigation.MainScaffold
import com.clusterjam.mobile.app.navigation.Routes
import com.clusterjam.mobile.core.ui.components.BottomFeedbackHost
import com.clusterjam.mobile.core.ui.components.ProvideFeedbackHost
import com.clusterjam.mobile.core.ui.components.TransientFeedback
import com.clusterjam.mobile.core.ui.theme.ClusterJAMClientTheme
import com.clusterjam.mobile.core.ui.theme.JamColors
import com.clusterjam.mobile.features.auth.presentation.AuthMessage
import com.clusterjam.mobile.features.auth.presentation.login.*
import com.clusterjam.mobile.features.auth.presentation.recovery.*
import com.clusterjam.mobile.features.auth.presentation.registration.*
import com.clusterjam.mobile.features.catalog.domain.model.CatalogReferences
import com.clusterjam.mobile.features.catalog.domain.model.GarmentType
import com.clusterjam.mobile.features.catalog.domain.model.ProductCard
import com.clusterjam.mobile.features.catalog.presentation.CatalogScreen
import com.clusterjam.mobile.features.catalog.presentation.list.CatalogListStatus
import com.clusterjam.mobile.features.catalog.presentation.list.CatalogListUiState
import com.clusterjam.mobile.features.profile.presentation.ProfileFormMode
import com.clusterjam.mobile.features.profile.presentation.ProfileFormScreen
import com.clusterjam.mobile.features.profile.presentation.ProfileFormUiState
import com.clusterjam.mobile.features.profile.presentation.ProfileScreen
import com.clusterjam.mobile.features.profile.presentation.addresses.AddressFormScreen
import com.clusterjam.mobile.features.profile.presentation.addresses.AddressListScreen
import com.clusterjam.mobile.features.profile.presentation.addresses.AddressStage
import com.clusterjam.mobile.features.profile.presentation.addresses.AddressUiState
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ClientPresentationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun viewport(
        width: Int = 360,
        height: Int = 640,
        scale: Float = 1f,
        content: @Composable () -> Unit,
    ) {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, scale)) {
                ClusterJAMClientTheme {
                    Surface(Modifier.requiredSize(width.dp, height.dp)) { content() }
                }
            }
        }
    }

    @Test
    fun registrationActionIsVisibleWithoutScrollingOnCompactPhone() {
        var returns = 0
        viewport(width = 320, height = 520) { RegisterScreen({ returns++ }, { _, _ -> }) }
        compose
            .onNode(hasText("Crear cuenta") and hasClickAction())
            .assertIsDisplayed()
            .assertIsNotEnabled()
        compose.onNodeWithText("Revisa tus datos").assertDoesNotExist()
        compose.onNodeWithText("¿Ya tienes una cuenta? Inicia sesión").assertDoesNotExist()
        screenshot("register-320")
        compose.onNodeWithContentDescription("Volver").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, returns) }
    }

    @Test
    fun registrationFitsNormalPhoneAndActionIsVisible() {
        viewport(width = 390, height = 740) { RegisterScreen({}, { _, _ -> }) }
        compose.onNodeWithText("Correo de acceso").assertIsDisplayed()
        compose.onNodeWithText("Confirmar contraseña").assertIsDisplayed()
        compose.onNode(hasText("Crear cuenta") and hasClickAction()).assertIsDisplayed()
        screenshot("register-390")
    }

    @Test
    fun largeTextFormCanReachAllFieldsWhileActionStaysVisible() {
        viewport(width = 320, height = 520, scale = 2f) { RegisterScreen({}, { _, _ -> }) }
        compose.onNode(hasText("Crear cuenta") and hasClickAction()).assertIsDisplayed()
        compose.onNodeWithText("Confirmar contraseña").performScrollTo().assertIsDisplayed()
        screenshot("register-font-200")
    }

    @Test
    fun connectionErrorStaysAboveActionAfterScrollingAndDoesNotClearInput() {
        var error by mutableStateOf<AuthMessage?>(null)
        viewport(width = 320, height = 520) {
            var email by remember { mutableStateOf("cliente@ejemplo.com") }
            RegisterScreen(
                {},
                { _, _ -> },
                email = email,
                onEmailChange = { email = it },
                error = error,
            )
        }
        compose.onNodeWithText("Contraseña", substring = false).performTextInput("Password123!")
        compose
            .onNodeWithText("Confirmar contraseña")
            .performScrollTo()
            .performTextInput("Password123!")
        compose.runOnIdle { error = AuthMessage(R.string.auth_error_network) }
        val message =
            compose.onNodeWithText(compose.activity.getString(R.string.auth_error_network))
        val action = compose.onNode(hasText("Crear cuenta") and hasClickAction())
        message.assertIsDisplayed()
        action.assertIsDisplayed().assertIsEnabled()
        assertTrue(
            message.fetchSemanticsNode().boundsInRoot.bottom <=
                action.fetchSemanticsNode().boundsInRoot.top,
        )
        compose.onAllNodesWithContentDescription("Mostrar contraseña").assertCountEquals(2)
        screenshot("register-network-error")
    }

    @Test
    fun passwordToggleAndLoadingStateRemainAccessible() {
        var loading by mutableStateOf(false)
        viewport {
            LoginScreen(
                {},
                {},
                {},
                state =
                    LoginUiState(
                        email = "cliente@ejemplo.com",
                        password = "Password123!",
                        isLoading = loading,
                    ),
            )
        }
        compose.onNodeWithContentDescription("Mostrar contraseña").performClick()
        compose.onNodeWithContentDescription("Ocultar contraseña").assertIsDisplayed()
        compose.runOnIdle { loading = true }
        compose
            .onNode(hasText("Entrando…") and hasClickAction())
            .assertIsDisplayed()
            .assertIsNotEnabled()
        screenshot("login-loading")
    }

    @Test
    fun confirmationKeepsLeadingZeroAndDoesNotSendWithoutExplicitAction() {
        var requests = 0
        var returns = 0
        viewport {
            var state by remember {
                mutableStateOf(
                    RegistrationUiState(
                        email = "cliente@ejemplo.com",
                        step = RegistrationStep.WAITING_CODE,
                    ),
                )
            }
            EmailConfirmationScreen(
                state,
                { state = state.copy(email = it) },
                { state = state.copy(code = it) },
                { requests++ },
                { requests++ },
                { returns++ },
            )
        }
        compose.onNodeWithText("Código de seis dígitos").performTextInput("012345")
        compose.runOnIdle { assertEquals(0, requests) }
        compose.onNodeWithText("Confirmar y continuar").assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(1, requests) }
        compose.onNodeWithText("012345").assertExists()
        screenshot("confirmation")
        compose.onNodeWithText("Volver a iniciar sesión").assertDoesNotExist()
        compose.onNodeWithContentDescription("Volver").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, returns) }
    }

    @Test
    fun recoveryEmailValidationAppearsOnceBesideTheField() {
        viewport {
            PasswordRecoveryScreen(
                PasswordRecoveryUiState(
                    email = "invalido",
                    error = AuthMessage(R.string.auth_validation_email),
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
        }
        compose
            .onAllNodesWithText(compose.activity.getString(R.string.auth_validation_email))
            .assertCountEquals(1)
        compose.onNodeWithText("Solicitar código").assertIsDisplayed().assertIsNotEnabled()
    }

    @Test
    fun uncertainRecoveryExposesNewCodeActionAndErrorWithoutOldPasswordFields() {
        viewport(width = 320, height = 520) {
            PasswordRecoveryScreen(
                PasswordRecoveryUiState(
                    email = "cliente@ejemplo.com",
                    step = PasswordRecoveryStep.NEW_CODE_REQUIRED,
                    error = AuthMessage(R.string.auth_error_network),
                    notice = AuthMessage(R.string.auth_recovery_fresh_code),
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
        }
        compose
            .onNodeWithText(
                compose.activity.getString(R.string.auth_error_network),
                substring = true,
            )
            .assertIsDisplayed()
        compose.onNodeWithText("Solicitar otro código").assertIsDisplayed().assertIsEnabled()
        compose.onNodeWithText("Nueva contraseña").assertDoesNotExist()
        screenshot("recovery-new-code")
    }

    @Test
    fun signedInPasswordChangeHidesEmailInputAndEmailSwitch() {
        viewport {
            var state by remember {
                mutableStateOf(
                    PasswordRecoveryUiState(email = "cliente@ejemplo.com", isPasswordChange = true),
                )
            }
            PasswordRecoveryScreen(
                state,
                {},
                {},
                {},
                {},
                { state = state.copy(step = PasswordRecoveryStep.ENTER_CODE) },
                {},
                {},
                {},
            )
        }
        compose.onNodeWithText("Cambiar contraseña").assertIsDisplayed()
        compose.onNodeWithText("Correo de acceso").assertDoesNotExist()
        compose.onNodeWithText("Solicitar código").assertIsEnabled().performClick()
        compose.onNodeWithText("Código de seis dígitos").assertIsDisplayed()
        compose.onNodeWithText("Usar otro correo").assertDoesNotExist()
    }

    @Test
    fun rejectedPasswordChangeCodeShowsBlueFeedbackOnTheSameForm() {
        assertRejectedCodeStaysOnForm(isPasswordChange = true)
    }

    @Test
    fun rejectedPublicRecoveryCodeShowsBlueFeedbackAtTheBottomOfTheSameForm() {
        assertRejectedCodeStaysOnForm(isPasswordChange = false)
    }

    private fun assertRejectedCodeStaysOnForm(isPasswordChange: Boolean) {
        var resends = 0
        var exits = 0
        feedbackViewport {
            var state by remember {
                mutableStateOf(
                    PasswordRecoveryUiState(
                        email = "cliente@ejemplo.com",
                        code = "012345",
                        password = "NewPassword123!",
                        confirmation = "NewPassword123!",
                        step = PasswordRecoveryStep.ENTER_CODE,
                        isPasswordChange = isPasswordChange,
                    ),
                )
            }
            PasswordRecoveryScreen(
                state = state,
                onEmailChange = {},
                onCodeChange = { state = state.copy(code = it, error = null) },
                onPasswordChange = {},
                onConfirmationChange = {},
                onRequestCode = { resends++ },
                onRecoverPassword = {
                    state =
                        state.copy(
                            code = "",
                            error = AuthMessage(R.string.auth_error_recovery_code),
                        )
                },
                onChangeEmail = {},
                onBack = { exits++ },
            )
        }
        compose.onNodeWithText("Actualizar contraseña").assertIsEnabled().performClick()
        val warning = compose.activity.getString(R.string.auth_error_recovery_code)
        val warningBottom = compose.onNodeWithText(warning).getUnclippedBoundsInRoot().bottom
        val viewportBottom =
            compose.onNodeWithTag("feedbackViewport").getUnclippedBoundsInRoot().bottom
        assertTrue(viewportBottom - warningBottom in 0.dp..32.dp)
        val image =
            compose.onNodeWithText(warning).assertIsDisplayed().captureToImage().asAndroidBitmap()
        assertEquals(JamColors.InfoBackground.toArgb(), image.getPixel(image.width - 1, 0))
        compose.onNodeWithText("Código de seis dígitos").assertIsDisplayed()
        compose.onNodeWithText("Confirmar nueva contraseña").assertIsDisplayed()
        compose.onNodeWithText("Actualizar contraseña").assertIsNotEnabled()
        compose.onNodeWithText("Código de seis dígitos").performTextInput("654321")
        compose.onNodeWithText("Actualizar contraseña").assertIsEnabled()
        compose.onNodeWithText("Solicitar otro código").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(1, resends)
            assertEquals(0, exits)
        }
    }

    @Test
    fun onlyContactEditingAllowsReturningToProfile() {
        var mode by mutableStateOf(ProfileFormMode.ONBOARDING)
        var returns = 0
        viewport {
            ProfileFormScreen(
                state = ProfileFormUiState(mode = mode, isOpen = true),
                onNameChange = {},
                onPhoneChange = {},
                onEmailChange = {},
                onSave = {},
                onReload = {},
                onKeepDraft = {},
                onUseServer = {},
                onBack = { returns++ },
                onContinue = {},
            )
        }
        compose.onNodeWithText("Completa tu perfil").assertIsDisplayed()
        compose.onNodeWithText("Volver al perfil").assertDoesNotExist()
        compose.onNodeWithContentDescription("Volver").assertDoesNotExist()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.runOnIdle { assertEquals(0, returns) }

        compose.runOnIdle { mode = ProfileFormMode.EDIT }
        compose.onNodeWithText("Volver al perfil").assertDoesNotExist()
        compose.onNodeWithContentDescription("Volver").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, returns) }
    }

    @Test
    fun addressListAndFormNavigateFromTheUpperLeftArrow() {
        var editing by mutableStateOf(false)
        var returns = 0
        viewport {
            if (editing) {
                AddressFormScreen(
                    state = AddressUiState(stage = AddressStage.CREATE, dirty = true),
                    onChange = { _, _ -> },
                    onDefaultChange = {},
                    onSave = {},
                    onReload = {},
                    onKeepDraft = {},
                    onUseServer = {},
                    onBack = { editing = false },
                )
            } else {
                AddressListScreen(
                    state = AddressUiState(),
                    onCreate = {},
                    onEdit = {},
                    onDefault = {},
                    onPrepareDelete = {},
                    onConfirmDelete = {},
                    onCancelDelete = {},
                    onReload = {},
                    onBack = { returns++ },
                )
            }
        }
        val back = compose.onNodeWithContentDescription("Volver").assertIsDisplayed()
        val heading = compose.onNodeWithText("Mis direcciones").getUnclippedBoundsInRoot()
        assertTrue(back.getUnclippedBoundsInRoot().left < heading.left)
        compose.onNodeWithText("Volver al perfil").assertDoesNotExist()
        back.performClick()
        compose.runOnIdle {
            assertEquals(1, returns)
            editing = true
        }
        compose.onNodeWithText("Volver a direcciones").assertDoesNotExist()
        back.performClick()
        compose.onNodeWithText("Descartar cambios").performClick()
        compose.onNodeWithText("Mis direcciones").assertIsDisplayed()
    }

    @Test
    fun feedbackDisappearsWithoutConfirmation() {
        val message = "Datos de contacto guardados."
        compose.mainClock.autoAdvance = false
        feedbackViewport { TransientFeedback(message) }
        compose.mainClock.advanceTimeBy(300)
        compose.onNodeWithText(message).assertIsDisplayed()
        compose.onNodeWithText("Aceptar").assertDoesNotExist()
        compose.mainClock.advanceTimeBy(2_700)
        compose.onNodeWithText(message).assertIsDisplayed()
        compose.mainClock.advanceTimeBy(1_500)
        compose.onNodeWithText(message).assertDoesNotExist()
    }

    private fun feedbackViewport(content: @Composable () -> Unit) {
        viewport {
            ProvideFeedbackHost {
                Box(Modifier.fillMaxSize().testTag("feedbackViewport")) {
                    content()
                    BottomFeedbackHost(Modifier.align(Alignment.BottomCenter))
                }
            }
        }
    }

    @Test
    fun keyboardKeepsFocusedFieldFeedbackAndPrimaryActionVisible() {
        compose.runOnUiThread {
            compose.activity.enableEdgeToEdge(
                statusBarStyle =
                    SystemBarStyle.light(
                        android.graphics.Color.TRANSPARENT,
                        android.graphics.Color.TRANSPARENT,
                    ),
                navigationBarStyle =
                    SystemBarStyle.light(
                        android.graphics.Color.TRANSPARENT,
                        android.graphics.Color.TRANSPARENT,
                    ),
            )
            compose.activity.window.setSoftInputMode(
                android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE,
            )
        }
        var error by mutableStateOf<AuthMessage?>(null)
        compose.setContent {
            ClusterJAMClientTheme {
                Surface(
                    Modifier.fillMaxSize()
                        .windowInsetsPadding(
                            WindowInsets.systemBars.union(WindowInsets.displayCutout),
                        ),
                ) {
                    var email by remember { mutableStateOf("cliente@ejemplo.com") }
                    RegisterScreen(
                        {},
                        { _, _ -> },
                        email = email,
                        onEmailChange = { email = it },
                        error = error,
                    )
                }
            }
        }
        compose.waitUntil(10_000) { compose.activity.window.decorView.hasWindowFocus() }
        compose.onNodeWithText("Correo de acceso").performClick()
        compose.waitUntil(10_000) {
            ViewCompat.getRootWindowInsets(compose.activity.window.decorView)
                ?.isVisible(WindowInsetsCompat.Type.ime()) == true
        }
        compose.onNodeWithText("Correo de acceso").assertIsDisplayed()
        compose.onNode(hasText("Crear cuenta") and hasClickAction()).assertIsDisplayed()
        compose.onNodeWithText("Correo de acceso").performImeAction()
        compose.onNodeWithText("Contraseña", substring = false).assertIsFocused()
        compose.onNodeWithText("Contraseña", substring = false).performImeAction()
        compose.onNodeWithText("Confirmar contraseña").assertIsFocused()
        compose.runOnIdle { error = AuthMessage(R.string.auth_error_network) }
        compose
            .onNodeWithText(compose.activity.getString(R.string.auth_error_network))
            .assertIsDisplayed()
        compose.onNode(hasText("Crear cuenta") and hasClickAction()).assertIsDisplayed()
        screenshot("register-keyboard-error")
        val fullScreen = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        File(compose.activity.getExternalFilesDir(null), "redesign/register-keyboard-full.png")
            .outputStream()
            .use {
                fullScreen.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
    }

    @Test
    fun successfulRegistrationNoticeIsVisibleAndNotDuplicated() {
        viewport { LoginScreen({}, {}, {}, notice = AuthMessage(R.string.auth_registered_active)) }
        compose
            .onAllNodesWithText(compose.activity.getString(R.string.auth_registered_active))
            .assertCountEquals(1)
        compose
            .onNodeWithText(compose.activity.getString(R.string.auth_registered_active))
            .assertIsDisplayed()
        screenshot("login-success")
    }

    @Test
    fun catalogEnablesSearchFiltersAndRendersProducts() {
        viewport {
            MainScaffold(Routes.CATALOG, {}, {}) { padding ->
                Box(Modifier.padding(padding)) {
                    CatalogScreen(
                        state =
                            CatalogListUiState(
                                status = CatalogListStatus.CONTENT,
                                references =
                                    CatalogReferences(
                                        types = listOf(GarmentType(1, "Manga corta")),
                                    ),
                                items =
                                    listOf(
                                        ProductCard(
                                            id = "11111111-1111-4111-8111-111111111111",
                                            typeId = 1,
                                            name = "Playera Clásica",
                                            basePriceFromCents = 22_000L,
                                            currency = "MXN",
                                            available = true,
                                            cover = null,
                                        ),
                                    ),
                            ),
                    )
                }
            }
        }
        compose.onNodeWithText("Buscar prendas").assertIsEnabled()
        compose.onNodeWithText("Filtros").assertIsDisplayed()
        compose.onNodeWithText("Playera Clásica").assertIsDisplayed()
        compose.onNodeWithText("$220.00 MXN").assertIsDisplayed()
        screenshot("catalog")
    }

    @Test
    fun profileOffersOnlyImplementedAccountActions() {
        viewport {
            MainScaffold(Routes.PROFILE, {}, {}) { padding ->
                Box(Modifier.padding(padding)) { ProfileScreen({}, "cliente@ejemplo.com") }
            }
        }
        compose.onNodeWithText("cliente@ejemplo.com").assertIsDisplayed()
        compose.onNodeWithText("Cambiar contraseña").assertHasClickAction()
        compose.onNodeWithText("Guardar cambios").assertDoesNotExist()
        screenshot("profile")
    }

    private fun screenshot(name: String) {
        val folder = File(compose.activity.getExternalFilesDir(null), "redesign").apply { mkdirs() }
        File(folder, "$name.png").outputStream().use {
            compose
                .onRoot()
                .captureToImage()
                .asAndroidBitmap()
                .compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}
