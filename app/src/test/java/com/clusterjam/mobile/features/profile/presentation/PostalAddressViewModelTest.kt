package com.clusterjam.mobile.features.profile.presentation

import androidx.lifecycle.SavedStateHandle
import com.clusterjam.mobile.features.auth.domain.model.*
import com.clusterjam.mobile.features.profile.domain.model.*
import com.clusterjam.mobile.features.profile.domain.repository.ProfileRepository
import com.clusterjam.mobile.features.profile.domain.validation.AddressField
import com.clusterjam.mobile.features.profile.presentation.addresses.*
import com.clusterjam.mobile.testutils.FakeAuthRepository
import com.clusterjam.mobile.testutils.MainDispatcherRule
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PostalAddressViewModelTest {
    @get:Rule val main = MainDispatcherRule()
    private val id = "11111111-1111-4111-8111-111111111111"
    private val first = PostalSettlement("Ciudad de México", "Cuauhtémoc", "Centro")
    private val second = first.copy(neighborhood = "Otra")
    private val fields =
        AddressFields(
            "Casa",
            "Ana López",
            "Reforma",
            "1",
            null,
            "Colonia  antigua",
            "Municipio anterior",
            "Estado  anterior",
            "06000",
            isDefault = false,
        )

    private fun start(
        repo: Repository,
        savedState: SavedStateHandle = SavedStateHandle(),
    ): Pair<AddressViewModel, FakeAuthRepository> {
        val auth = FakeAuthRepository()
        auth.states.value =
            SessionState.Authenticated(VerifiedIdentity(id, "ana@example.com", AppRole.CLIENT))
        val vm = AddressViewModel(repo, auth, savedState)
        vm.onVisible()
        return vm to auth
    }

    @Test
    fun lookupSelectsNeighborhoodAndOnlySendsExceptionWhenExplicit() = runTest {
        val repo = Repository()
        val (vm) = start(repo)
        vm.beginCreate()
        vm.change(AddressField.POSTAL_CODE, "06000")
        advanceUntilIdle()
        assertEquals(listOf("06000"), repo.calls)
        assertEquals(PostalStatus.FOUND, vm.uiState.value.postalStatus)
        assertEquals(first.state, vm.uiState.value.values[AddressField.STATE])
        assertEquals("", vm.uiState.value.values[AddressField.NEIGHBORHOOD])
        vm.selectSettlement(second)
        assertEquals("Otra", vm.uiState.value.values[AddressField.NEIGHBORHOOD])
        vm.changeNeighborhoodNotListed(true)
        vm.change(AddressField.NEIGHBORHOOD, "Nueva colonia")
        fillManual(vm)
        vm.save()
        advanceUntilIdle()
        assertTrue(repo.savedNotListed)
        assertEquals("Nueva colonia", repo.saved?.neighborhood)
    }

    @Test
    fun providerFailureAllowsManualSaveButUnknownPostalCodeDoesNot() = runTest {
        val repo = Repository()
        repo.lookup = { PostalLookup(it, PostalStatus.MANUAL) }
        val (vm) = start(repo)
        vm.beginCreate()
        vm.change(AddressField.POSTAL_CODE, "06000")
        advanceUntilIdle()
        assertEquals(PostalStatus.MANUAL, vm.uiState.value.postalStatus)
        fillManual(vm)
        vm.change(AddressField.STATE, "Ciudad de México")
        vm.change(AddressField.MUNICIPALITY, "Cuauhtémoc")
        vm.change(AddressField.NEIGHBORHOOD, "Colonia manual")
        assertTrue(vm.uiState.value.canSave)
        vm.save()
        advanceUntilIdle()
        assertEquals("Colonia manual", repo.saved?.neighborhood)
        assertFalse(repo.savedNotListed)
        vm.beginCreate()
        repo.lookup = { PostalLookup(it, PostalStatus.NOT_FOUND) }
        vm.change(AddressField.POSTAL_CODE, "99999")
        advanceUntilIdle()
        assertFalse(vm.uiState.value.canSave)
    }

    @Test
    fun openingExistingAddressDoesNotLookupAndChangingOnlyStreetPreservesGeography() = runTest {
        val repo = Repository()
        val (vm) = start(repo)
        vm.beginEdit(id)
        advanceUntilIdle()
        assertFalse(vm.uiState.value.postalActive)
        assertTrue(repo.calls.isEmpty())
        vm.change(AddressField.STREET, "Calle nueva")
        vm.save()
        advanceUntilIdle()
        assertTrue(repo.calls.isEmpty())
        assertEquals("Colonia  antigua", repo.saved?.neighborhood)
        assertEquals("Estado  anterior", repo.saved?.state)
        vm.beginEdit(id)
        vm.change(AddressField.POSTAL_CODE, "01000")
        advanceUntilIdle()
        assertEquals(listOf("01000"), repo.calls)
    }

    @Test
    fun changingPostalCodeAndLeavingScreenDiscardLateResponses() = runTest {
        val repo = Repository()
        repo.lookup = { cp ->
            if (cp == "06000") withContext(NonCancellable) { delay(1000) }
            PostalLookup(cp, PostalStatus.FOUND, listOf(if (cp == "06000") first else second))
        }
        val (vm) = start(repo)
        vm.beginCreate()
        vm.change(AddressField.POSTAL_CODE, "06000")
        advanceTimeBy(350)
        vm.change(AddressField.POSTAL_CODE, "01000")
        advanceUntilIdle()
        assertEquals("01000", vm.uiState.value.values[AddressField.POSTAL_CODE])
        assertEquals("Otra", vm.uiState.value.values[AddressField.NEIGHBORHOOD])
        vm.change(AddressField.POSTAL_CODE, "06000")
        advanceTimeBy(350)
        vm.onHidden()
        advanceUntilIdle()
        assertEquals(PostalStatus.IDLE, vm.uiState.value.postalStatus)
        assertEquals("", vm.uiState.value.values[AddressField.NEIGHBORHOOD])
    }

    private fun fillManual(vm: AddressViewModel) {
        vm.change(AddressField.LABEL, "Casa")
        vm.change(AddressField.RECIPIENT, "Ana López")
        vm.change(AddressField.STREET, "Reforma")
        vm.change(AddressField.EXTERIOR_NUMBER, "1")
    }

    @Test
    fun networkFailureKeepsManualDraftAndRetryRequiresARealCatalogSelection() = runTest {
        val repo = Repository()
        repo.lookupFailure = ProfileFailure("NETWORK_ERROR")
        val (vm) = start(repo)
        vm.beginCreate()
        vm.change(AddressField.POSTAL_CODE, "06000")
        advanceUntilIdle()
        assertEquals(PostalStatus.MANUAL, vm.uiState.value.postalStatus)
        assertNotNull(vm.uiState.value.error)
        fillManual(vm)
        vm.change(AddressField.STATE, "Estado manual")
        vm.change(AddressField.MUNICIPALITY, "Municipio manual")
        vm.change(AddressField.NEIGHBORHOOD, "Colonia manual")

        repo.lookupFailure = null
        vm.lookupPostalCode()
        advanceUntilIdle()
        assertEquals(PostalStatus.FOUND, vm.uiState.value.postalStatus)
        assertEquals("Reforma", vm.uiState.value.values[AddressField.STREET])
        assertEquals(first.state, vm.uiState.value.values[AddressField.STATE])
        assertEquals("", vm.uiState.value.values[AddressField.NEIGHBORHOOD])
        vm.selectSettlement(second)
        vm.lookupPostalCode()
        advanceUntilIdle()
        assertEquals(second.neighborhood, vm.uiState.value.values[AddressField.NEIGHBORHOOD])

        vm.changeNeighborhoodNotListed(true)
        vm.change(AddressField.NEIGHBORHOOD, "Nueva colonia")
        vm.lookupPostalCode()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.neighborhoodNotListed)
        assertEquals("Nueva colonia", vm.uiState.value.values[AddressField.NEIGHBORHOOD])
        vm.changeNeighborhoodNotListed(false)
        assertEquals("", vm.uiState.value.values[AddressField.NEIGHBORHOOD])
        assertFalse(vm.uiState.value.neighborhoodNotListed)
    }

    @Test
    fun restoringPostalDraftRequeriesWithoutLosingExplicitMissingNeighborhood() = runTest {
        val repo = Repository()
        val saved = SavedStateHandle()
        val (original) = start(repo, saved)
        original.beginCreate()
        original.change(AddressField.POSTAL_CODE, "06000")
        advanceUntilIdle()
        original.changeNeighborhoodNotListed(true)
        original.change(AddressField.NEIGHBORHOOD, "Nueva colonia")
        original.changeDefault(true)
        original.onHidden()

        val (restored) = start(repo, saved)
        advanceUntilIdle()
        assertEquals(listOf("06000", "06000"), repo.calls)
        assertTrue(restored.uiState.value.postalActive)
        assertTrue(restored.uiState.value.neighborhoodNotListed)
        assertTrue(restored.uiState.value.isDefault)
        assertTrue(restored.uiState.value.needsReview)
        restored.keepDraft()
        assertFalse(restored.uiState.value.needsReview)
        assertEquals("Nueva colonia", restored.uiState.value.values[AddressField.NEIGHBORHOOD])
        restored.onHidden()
    }

    @Test
    fun usingServerValuesCancelsPostalChangesAndRestoresTheOriginalAddress() = runTest {
        val repo = Repository()
        val (vm) = start(repo)
        vm.beginEdit(id)
        vm.change(AddressField.POSTAL_CODE, "01000")
        advanceUntilIdle()
        vm.changeNeighborhoodNotListed(true)
        vm.change(AddressField.NEIGHBORHOOD, "Nueva colonia")
        vm.useServerValues()
        assertEquals(fields, vm.uiState.value.fields())
        assertFalse(vm.uiState.value.postalActive)
        assertFalse(vm.uiState.value.neighborhoodNotListed)
        assertEquals(PostalStatus.IDLE, vm.uiState.value.postalStatus)
        assertTrue(vm.uiState.value.postalSettlements.isEmpty())
        assertFalse(vm.uiState.value.dirty)
    }

    @Test
    fun loggingOutClearsPostalDraftAndIgnoresThePreviousOwnersResponse() = runTest {
        val repo = Repository()
        repo.lookup = { cp ->
            withContext(NonCancellable) { delay(1000) }
            PostalLookup(cp, PostalStatus.FOUND, listOf(first))
        }
        val saved = SavedStateHandle()
        val (vm, auth) = start(repo, saved)
        vm.beginCreate()
        vm.change(AddressField.POSTAL_CODE, "06000")
        advanceTimeBy(350)
        auth.states.value = SessionState.Unauthenticated
        advanceUntilIdle()
        assertEquals(AddressStage.LIST, vm.uiState.value.stage)
        assertFalse(vm.uiState.value.postalActive)
        assertTrue(vm.uiState.value.values.isEmpty())
        assertFalse(saved.contains("address.postalActive"))
        assertFalse(saved.contains("address.neighborhoodNotListed"))
        assertFalse(saved.contains("address.field.POSTAL_CODE"))
    }

    private inner class Repository : ProfileRepository {
        val calls = mutableListOf<String>()
        var lookup: suspend (String) -> PostalLookup = {
            PostalLookup(it, PostalStatus.FOUND, listOf(first, second))
        }
        var saved: AddressFields? = null
        var savedNotListed = false
        var lookupFailure: ProfileFailure? = null

        override suspend fun lookupPostalCode(postalCode: String): Result<PostalLookup> {
            calls += postalCode
            lookupFailure?.let {
                return Result.failure(it)
            }
            return Result.success(lookup(postalCode))
        }

        override suspend fun getMyAddresses() =
            Result.success(AddressBookSnapshot(emptyList(), "book"))

        override suspend fun getMyAddress(id: String) =
            Result.success(AddressSnapshot(CustomerAddress(id, fields), "item"))

        override suspend fun createMyAddress(fields: AddressFields, revision: String) =
            createMyAddress(fields, revision, false)

        override suspend fun createMyAddress(
            fields: AddressFields,
            revision: String,
            neighborhoodNotListed: Boolean,
        ): Result<AddressSnapshot> {
            saved = fields
            savedNotListed = neighborhoodNotListed
            return Result.success(AddressSnapshot(CustomerAddress(id, fields), "new"))
        }

        override suspend fun updateMyAddress(id: String, fields: AddressFields, revision: String) =
            updateMyAddress(id, fields, revision, false)

        override suspend fun updateMyAddress(
            id: String,
            fields: AddressFields,
            revision: String,
            neighborhoodNotListed: Boolean,
        ) = createMyAddress(fields, revision, neighborhoodNotListed)

        override suspend fun setDefaultAddress(id: String, revision: String) = error("unused")

        override suspend fun deleteMyAddress(id: String, revision: String) = error("unused")

        override suspend fun getMyProfile() = error("unused")

        override suspend fun updateMyProfile(changes: ProfileChanges, revision: String) =
            error("unused")
    }
}
