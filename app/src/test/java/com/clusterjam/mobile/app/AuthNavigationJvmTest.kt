package com.clusterjam.mobile.app

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import com.clusterjam.mobile.R
import com.clusterjam.mobile.app.di.ViewModelFactories
import com.clusterjam.mobile.features.auth.domain.model.*
import com.clusterjam.mobile.features.profile.domain.model.*
import com.clusterjam.mobile.features.profile.domain.repository.ProfileRepository
import com.clusterjam.mobile.features.profile.presentation.ProfileFormViewModel
import com.clusterjam.mobile.features.profile.presentation.ProfileViewModel
import com.clusterjam.mobile.features.profile.presentation.addresses.AddressViewModel
import com.clusterjam.mobile.testutils.FakeAuthRepository
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "es-rMX-w412dp-h915dp")
class AuthNavigationJvmTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val repository = FakeAuthRepository()
    private val email = "client@example.com"
    private val password = "NewPassword123!"
    private lateinit var appViewModel: AppViewModel

    @Test
    fun backgroundVerificationRestoresTheSameScreenDraftAndBackStack() {
        val profiles = ProfileResponses(OnboardingStatus.COMPLETED)
        val customer = VerifiedIdentity("client", email, AppRole.CLIENT)
        authenticate(customer)
        launch(profiles)
        click(R.string.nav_profile)
        click(R.string.profile_edit_title)
        fill(R.string.profile_phone, "5599998888")
        val verified = CompletableDeferred<Unit>()
        compose.runOnIdle {
            appViewModel.onForeground()
            repository.restore = {
                verified.await()
                repository.states.value = SessionState.Authenticated(customer)
                Result.success(customer)
            }
            appViewModel.onBackground()
        }
        node(R.string.auth_checking_session).assertIsDisplayed()
        node(R.string.profile_edit_title).assertDoesNotExist()
        compose.runOnIdle { appViewModel.onForeground() }
        node(R.string.auth_checking_session).assertIsDisplayed()
        compose.runOnIdle { verified.complete(Unit) }
        node(R.string.profile_edit_title).assertIsDisplayed()
        compose.onNode(hasText("5599998888") and hasSetTextAction()).assertExists()
        compose.onNodeWithContentDescription(label(R.string.nav_back)).performClick()
        click(R.string.profile_discard)
        compose.mainClock.advanceTimeBy(350)
        compose.onNodeWithText("Mi perfil").assertIsDisplayed()
    }

    @Test
    fun recoverableVerificationErrorKeepsNavigationUntilRetrySucceeds() {
        val profiles = ProfileResponses(OnboardingStatus.COMPLETED)
        val customer = VerifiedIdentity("client", email, AppRole.CLIENT)
        authenticate(customer)
        launch(profiles)
        click(R.string.nav_profile)
        compose.runOnIdle {
            repository.states.value = SessionState.Checking
        }
        node(R.string.auth_checking_session).assertIsDisplayed()
        compose.runOnIdle {
            repository.states.value = SessionState.RecoverableError(AuthFailure("NETWORK_ERROR"))
        }
        node(R.string.auth_retry).assertIsDisplayed()
        click(R.string.auth_retry)
        compose.onNodeWithText("Mi perfil").assertIsDisplayed()
    }

    @Test
    fun signedOutAndDeniedSessionsDiscardPreviouslySavedPrivateNavigation() {
        val profiles = ProfileResponses(OnboardingStatus.COMPLETED)
        val customer = VerifiedIdentity("client", email, AppRole.CLIENT)
        authenticate(customer)
        launch(profiles)
        click(R.string.nav_profile)
        compose.runOnIdle { repository.states.value = SessionState.Checking }
        node(R.string.auth_checking_session).assertIsDisplayed()
        compose.runOnIdle {
            repository.states.value =
                SessionState.AccessDenied(AuthFailure("CLIENT_APP_ACCESS_DENIED"))
        }
        node(R.string.auth_access_denied).assertIsDisplayed()
        compose.runOnIdle { repository.states.value = SessionState.Authenticated(customer) }
        compose.onNodeWithText("Mi perfil").assertDoesNotExist()
        click(R.string.nav_profile)
        compose.runOnIdle { repository.states.value = SessionState.Unauthenticated }
        node(R.string.auth_login_title).assertIsDisplayed()
        compose.runOnIdle { repository.states.value = SessionState.Authenticated(customer) }
        compose.onNodeWithText("Mi perfil").assertDoesNotExist()
    }

    @Test
    fun registrationReturnsFromConfirmationAndShowsTheResultOnLogin() {
        repository.registerAction = {
            Result.success(
                RegistrationResult(
                    AuthIdentity("client", it.email),
                    RegistrationStatus.PENDING_EMAIL_CONFIRMATION,
                ),
            )
        }
        var confirmationAttempts = 0
        repository.confirmationAction = { address, code ->
            assertEquals(email, address)
            assertEquals("012345", code)
            if (confirmationAttempts++ == 0) {
                Result.failure(AuthFailure("INVALID_EMAIL_CONFIRMATION_CODE"))
            } else Result.success(Unit)
        }
        launch()
        click(R.string.auth_register_link)
        compose.onNodeWithContentDescription(label(R.string.nav_back)).performClick()
        node(R.string.auth_login_title).assertIsDisplayed()
        click(R.string.auth_register_link)
        fill(R.string.auth_email_label, email)
        fill(R.string.auth_password_label, password)
        fill(R.string.auth_confirm_password_label, password)
        click(R.string.auth_register_submit)
        node(R.string.auth_confirmation_email).assertIsDisplayed()
        fill(R.string.auth_confirmation_code, "012345")
        click(R.string.auth_confirmation_submit)
        assertNotice(R.string.auth_error_confirmation_code)
        compose.onNodeWithText("Solicitar otro código en", substring = true).assertIsNotEnabled()
        fill(R.string.auth_confirmation_code, "012345")
        click(R.string.auth_confirmation_submit)
        node(R.string.auth_login_title).assertIsDisplayed()
        assertNotice(R.string.auth_confirmation_processed)
    }

    @Test
    fun unconfirmedLoginOpensReadOnlyConfirmationAndArrowReturnsToLogin() {
        repository.loginAction = { Result.failure(AuthFailure("EMAIL_NOT_CONFIRMED")) }
        launch()
        fill(R.string.auth_email_label, email)
        fill(R.string.auth_password_label, password)
        click(R.string.auth_login_submit)
        click(R.string.auth_confirmation_title)
        compose.onNode(hasText(email) and hasSetTextAction()).assertDoesNotExist()
        node(R.string.auth_confirmation_email).assertIsDisplayed()
        compose.onNodeWithContentDescription(label(R.string.nav_back)).performClick()
        node(R.string.auth_login_title).assertIsDisplayed()
    }

    @Test
    fun recoveryKeepsAnInvalidCodeOnTheFormThenReturnsToLoginAfterSuccess() {
        var attempts = 0
        repository.recoveryAction = { address, code, newPassword ->
            assertEquals(email, address)
            assertEquals(password, newPassword)
            if (attempts++ == 0) {
                assertEquals("000001", code)
                Result.failure(AuthFailure("INVALID_RECOVERY_CODE"))
            } else {
                assertEquals("012345", code)
                Result.success(PasswordRecoveryResult())
            }
        }
        launch()
        click(R.string.auth_forgot_password)
        compose.onNodeWithContentDescription(label(R.string.nav_back)).performClick()
        node(R.string.auth_login_title).assertIsDisplayed()
        click(R.string.auth_forgot_password)
        fill(R.string.auth_recovery_email, email)
        click(R.string.auth_recovery_request)
        fill(R.string.auth_recovery_code, "000001")
        fill(R.string.auth_recovery_password, password)
        fill(R.string.auth_recovery_confirmation, password)
        click(R.string.auth_recovery_update)
        assertNotice(R.string.auth_error_recovery_code)
        node(R.string.auth_recovery_email).assertDoesNotExist()
        fill(R.string.auth_recovery_code, "012345")
        click(R.string.auth_recovery_update)
        node(R.string.auth_login_title).assertIsDisplayed()
        assertNotice(R.string.auth_password_updated)
        compose.mainClock.advanceTimeBy(4_000)
        node(R.string.auth_password_updated).assertDoesNotExist()
    }

    @Test
    fun identityFailuresOfferRetryAndAccountSwitchWhileKeepingLoginHidden() {
        val result = CompletableDeferred<Unit>()
        val temporary = AuthFailure("NETWORK_ERROR")
        repository.restore = {
            result.await()
            repository.states.value = SessionState.RecoverableError(temporary)
            Result.failure(temporary)
        }
        launch()
        node(R.string.auth_checking_session).assertIsDisplayed()
        result.complete(Unit)
        node(R.string.auth_login_title).assertDoesNotExist()
        assertNotice(R.string.auth_error_network)
        val denied = AuthFailure("CLIENT_APP_ACCESS_DENIED")
        repository.restore = {
            repository.states.value =
                SessionState.AccessDenied(denied, AuthFailure("STORAGE_ERROR"))
            Result.failure(denied)
        }
        click(R.string.auth_retry)
        node(R.string.auth_access_denied).assertIsDisplayed()
        click(R.string.auth_use_another_account)
        node(R.string.auth_login_title).assertIsDisplayed()
    }

    @Test
    fun authenticatedProfileSeparatesRejectedUpdatesFromSuccessfulNavigation() {
        val profiles = ProfileResponses(OnboardingStatus.COMPLETED)
        val customer = VerifiedIdentity("client", email, AppRole.CLIENT)
        authenticate(customer)
        launch(profiles)
        click(R.string.nav_profile)
        click(R.string.profile_edit_title)
        fill(R.string.profile_phone, "123456789")
        click(R.string.profile_save)
        node(R.string.profile_validation_phone).assertIsDisplayed()
        assertEquals(emptyList<String>(), profiles.writtenPhones)
        fill(R.string.profile_phone, "5511112222")
        profiles.rejection = ProfileFailure("VALIDATION_ERROR", status = 422)
        click(R.string.profile_save)
        node(R.string.profile_edit_title).assertIsDisplayed()
        assertEquals(listOf("5511112222"), profiles.writtenPhones)
        profiles.rejection = null
        click(R.string.profile_save)
        compose.onNodeWithText("Mi perfil").assertIsDisplayed()
        assertNotice(R.string.profile_edit_saved)

        click(R.string.auth_change_password_title)
        node(R.string.auth_change_password_title).assertIsDisplayed()
        node(R.string.auth_recovery_email).assertDoesNotExist()
        compose.onNodeWithContentDescription(label(R.string.nav_back)).performClick()
        compose.mainClock.advanceTimeBy(350)
        compose.onNodeWithText("Mi perfil").assertIsDisplayed()
    }

    @Test
    fun pendingProfileEntersCatalogAndCompletesOnboardingFromProfile() {
        val profiles = ProfileResponses(OnboardingStatus.PENDING)
        authenticate(VerifiedIdentity("client", email, AppRole.CLIENT))
        launch(profiles)
        compose
            .onNode(hasText(label(R.string.nav_catalog)) and hasClickAction())
            .assertIsDisplayed()
        click(R.string.nav_profile)
        node(R.string.profile_pending).assertIsDisplayed()
        click(R.string.profile_onboarding_title)
        node(R.string.profile_onboarding_title).assertIsDisplayed()
        compose.onNodeWithContentDescription(label(R.string.nav_back)).assertIsDisplayed()
        click(R.string.profile_save)
        assertNotice(R.string.profile_saved_pending)
        node(R.string.profile_continue).assertDoesNotExist()
        profiles.nextStatus = OnboardingStatus.COMPLETED
        click(R.string.profile_save)
        click(R.string.profile_continue)
        compose.onNodeWithText("Mi perfil").assertIsDisplayed()
        node(R.string.profile_completed).assertDoesNotExist()
    }

    private fun authenticate(customer: VerifiedIdentity) {
        repository.restore = {
            repository.states.value = SessionState.Authenticated(customer)
            Result.success(customer)
        }
    }

    private fun launch(profiles: ProfileRepository? = null) {
        val factory = ViewModelFactories(repository, profileRepository = profiles)
        compose.runOnUiThread {
            appViewModel = ViewModelProvider(compose.activity, factory)[AppViewModel::class.java]
        }
        if (profiles != null) {
            compose.runOnUiThread {
                val provider = ViewModelProvider(compose.activity, factory)
                provider[ProfileViewModel::class.java]
                provider[ProfileFormViewModel::class.java]
                provider[AddressViewModel::class.java]
            }
        }
        compose.setContent {
            ClusterJamApp(
                appViewModel = appViewModel,
                recoveryViewModel = viewModel(factory = factory),
                loginViewModel = viewModel(factory = factory),
                registrationViewModel = viewModel(factory = factory),
            )
        }
    }

    private fun label(id: Int) = compose.activity.getString(id)

    private fun node(id: Int) = compose.onNodeWithText(label(id))

    private fun assertNotice(id: Int) {
        compose.mainClock.advanceTimeBy(500)
        node(id).assertExists()
    }

    private fun click(id: Int) {
        compose
            .onNode(hasText(label(id)) and hasClickAction())
            .assertIsEnabled()
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.mainClock.advanceTimeBy(350)
    }

    private fun fill(id: Int, text: String) {
        compose.onNode(hasText(label(id)) and hasSetTextAction()).performTextReplacement(text)
    }

    private class ProfileResponses(initialStatus: OnboardingStatus) : ProfileRepository {
        var nextStatus = initialStatus
        var rejection: ProfileFailure? = null
        val writtenPhones = mutableListOf<String>()
        private var snapshot =
            ProfileSnapshot(
                CustomerProfile(
                    "client",
                    "Ana López",
                    "5512345678",
                    "client@example.com",
                    initialStatus,
                    "",
                    "",
                ),
                "\"initial\"",
            )

        override suspend fun getMyProfile() = Result.success(snapshot)

        override suspend fun updateMyProfile(
            changes: ProfileChanges,
            revision: String,
        ): Result<ProfileSnapshot> {
            assertEquals(snapshot.revision, revision)
            writtenPhones += requireNotNull(changes.phone)
            rejection?.let {
                return Result.failure(it)
            }
            snapshot =
                ProfileSnapshot(
                    snapshot.profile.copy(
                        fullName = changes.fullName,
                        phone = changes.phone,
                        contactEmail = changes.contactEmail,
                        onboardingStatus = nextStatus,
                    ),
                    "\"saved-${writtenPhones.size}\"",
                )
            return Result.success(snapshot)
        }

        override suspend fun getMyAddresses() = error("Este recorrido no consulta direcciones")

        override suspend fun getMyAddress(id: String) =
            error("Este recorrido no consulta direcciones")

        override suspend fun createMyAddress(fields: AddressFields, revision: String) =
            error("Este recorrido no modifica direcciones")

        override suspend fun updateMyAddress(id: String, fields: AddressFields, revision: String) =
            error("Este recorrido no modifica direcciones")

        override suspend fun setDefaultAddress(id: String, revision: String) =
            error("Este recorrido no modifica direcciones")

        override suspend fun deleteMyAddress(id: String, revision: String) =
            error("Este recorrido no modifica direcciones")
    }
}
