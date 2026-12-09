package com.clusterjam.mobile.features.personalization

import androidx.lifecycle.SavedStateHandle
import com.clusterjam.mobile.app.di.ViewModelFactories
import com.clusterjam.mobile.features.auth.domain.model.*
import com.clusterjam.mobile.features.personalization.domain.*
import com.clusterjam.mobile.features.personalization.presentation.*
import com.clusterjam.mobile.testutils.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class PersonalizationWorkflowTest {
    @get:Rule val dispatcher = MainDispatcherRule()
    private val auth =
        FakeAuthRepository().apply {
            states.value =
                SessionState.Authenticated(
                    VerifiedIdentity(Designs.owner, "customer@example.test", AppRole.CLIENT),
                )
        }

    private fun model(
        repo: DesignRepositoryFake,
        state: SavedStateHandle = SavedStateHandle(),
        clear: () -> Unit = {},
    ) =
        PersonalizationViewModel(
            repo,
            auth,
            PersonalizationImageReader { Result.success(UploadImage(byteArrayOf(1), "image/png")) },
            state,
            clear,
            previewIntervalMillis = 10,
            previewAttempts = 2,
        )

    private fun open(
        repo: DesignRepositoryFake = DesignRepositoryFake(),
    ): PersonalizationViewModel =
        model(repo).apply {
            openDesign(Designs.designId)
            onVisible()
        }

    private fun new(repo: DesignRepositoryFake = DesignRepositoryFake()): PersonalizationViewModel =
        model(repo).apply {
            beginNew(Designs.product, Designs.variant, 1)
            onVisible()
        }

    private fun <T> failed(reason: PersonalizationFailureReason): Result<T> =
        Result.failure(PersonalizationFailure(reason))

    @Test
    fun libraryPaginatesDeduplicatesAndDoesNotExposeAnotherOwnersDesigns() = runTest {
        val repo = DesignRepositoryFake()
        repo.designPage = { cursor ->
            Result.success(
                DesignPage(
                    if (cursor == null) listOf(repo.document)
                    else listOf(repo.document, repo.document.copy(id = Designs.fileId)),
                    if (cursor == null) "next" else null,
                ),
            )
        }
        val vm = model(repo)
        vm.openLibrary()
        vm.onVisible()
        assertEquals(1, vm.uiState.value.designs.size)
        vm.loadMoreDesigns()
        assertEquals(2, vm.uiState.value.designs.size)
        assertNull(vm.uiState.value.designsCursor)
        repo.designPage = {
            Result.success(DesignPage(listOf(repo.document.copy(ownerId = Designs.product))))
        }
        vm.reload()
        assertEquals(PersonalizationFailureReason.INVALID_RESPONSE, vm.uiState.value.error)
        vm.onHidden()
    }

    @Test
    fun paginationFailuresRetainAlreadyLoadedResultsAndAllowRetry() = runTest {
        val repo = DesignRepositoryFake()
        repo.designPage = {
            if (it == null) Result.success(DesignPage(listOf(repo.document), "next"))
            else failed(PersonalizationFailureReason.NETWORK)
        }
        val vm = model(repo)
        vm.openLibrary()
        vm.onVisible()
        vm.loadMoreDesigns()
        assertEquals(PersonalizationFailureReason.NETWORK, vm.uiState.value.error)
        assertFalse(vm.uiState.value.busy)
        assertEquals(1, vm.uiState.value.designs.size)
        repo.designPage = {
            Result.success(DesignPage(listOf(repo.document.copy(ownerId = Designs.product))))
        }
        vm.loadMoreDesigns()
        assertEquals(PersonalizationFailureReason.INVALID_RESPONSE, vm.uiState.value.error)
        vm.onHidden()
    }

    @Test
    fun templateAndPrintPaginationDeduplicateAndReportFailures() = runTest {
        val repo = DesignRepositoryFake()
        val header = TemplateHeader(Designs.templateId, Designs.product, 1, 1)
        repo.templatePage = { Result.success(DesignPage(listOf(header), "templates-next")) }
        repo.printPage = { Result.success(DesignPage(listOf(Designs.print), "prints-next")) }
        val vm = new(repo)
        repo.templatePage = {
            Result.success(DesignPage(listOf(header, header.copy(id = Designs.fileId, number = 2))))
        }
        vm.loadMoreTemplates()
        assertEquals(2, vm.uiState.value.templates.size)
        repo.printPage = {
            Result.success(
                DesignPage(
                    listOf(
                        Designs.print,
                        Designs.print.copy(id = Designs.fileId, versionId = Designs.owner),
                    ),
                ),
            )
        }
        vm.loadMorePrints()
        assertEquals(2, vm.uiState.value.prints.size)
        vm.selectTemplate(Designs.fileId)
        assertEquals(Designs.templateId, vm.uiState.value.template?.id)
        // Reopen a draft to receive cursors again and exercise transient errors.
        repo.templatePage = { Result.success(DesignPage(listOf(header), "next")) }
        repo.printPage = { Result.success(DesignPage(listOf(Designs.print), "next")) }
        vm.beginNew(Designs.product, Designs.variant, 1)
        repo.templatePage = { failed(PersonalizationFailureReason.NETWORK) }
        vm.loadMoreTemplates()
        assertEquals(PersonalizationFailureReason.NETWORK, vm.uiState.value.error)
        repo.printPage = { failed(PersonalizationFailureReason.UNAVAILABLE) }
        vm.loadMorePrints()
        assertEquals(PersonalizationFailureReason.UNAVAILABLE, vm.uiState.value.error)
        vm.onHidden()
    }

    @Test
    fun emptyOrIncompatibleTemplatesNeverEnableSaving() = runTest {
        val repo = DesignRepositoryFake()
        repo.templatePage = { Result.success(DesignPage(emptyList())) }
        val vm = new(repo)
        assertEquals(PersonalizationFailureReason.NOT_FOUND, vm.uiState.value.error)
        assertFalse(vm.uiState.value.canSave)
        repo.templatePage = {
            Result.success(
                DesignPage(listOf(TemplateHeader(Designs.templateId, Designs.product, 1, 1))),
            )
        }
        repo.templateValue = Designs.template.copy(productId = Designs.fileId)
        vm.reload()
        assertEquals(PersonalizationFailureReason.INVALID_RESPONSE, vm.uiState.value.error)
        repo.templateValue = Designs.template.copy(sizeId = 2)
        vm.reload()
        assertEquals(PersonalizationFailureReason.INVALID_RESPONSE, vm.uiState.value.error)
        repo.readTemplate = { failed(PersonalizationFailureReason.NOT_FOUND) }
        vm.reload()
        assertNull(vm.uiState.value.template)
        assertFalse(vm.uiState.value.editable)
        vm.onHidden()
    }

    @Test
    fun sourceEditsUseOnlySelectedZonesAndSizesAndInvalidateOldAnalysis() = runTest {
        val vm = new()
        vm.chooseSize("unknown")
        assertTrue(vm.uiState.value.selections.isEmpty())
        vm.choosePrint(Designs.print)
        vm.chooseSize("unknown")
        assertEquals(Designs.sizeId, vm.uiState.value.selectedApplication?.zoneSizeId)
        vm.chooseSize(Designs.sizeId)
        vm.move(Designs.zoneId, Designs.secondZone)
        assertEquals(DesignSide.BACK, vm.uiState.value.side)
        assertEquals(Designs.secondSize, vm.uiState.value.selectedApplication?.zoneSizeId)
        vm.selectZone(Designs.zoneId)
        vm.choosePrint(Designs.print)
        vm.move(Designs.zoneId, Designs.secondZone)
        assertEquals(PersonalizationNotice.OCCUPIED_ZONE, vm.uiState.value.notice)
        vm.move(Designs.zoneId, "unknown")
        vm.selectZone("unknown")
        assertEquals(2, vm.uiState.value.selections.size)
        vm.removeSelection()
        assertEquals(1, vm.uiState.value.selections.size)
        vm.selectSide(DesignSide.BACK)
        vm.removeSelection()
        assertTrue(vm.uiState.value.dirty)
        assertTrue(vm.uiState.value.selections.isEmpty())
        vm.onHidden()
    }

    @Test
    fun successfulCreationAndAnalysisAreBoundToTheSavedVersion() = runTest {
        val repo = DesignRepositoryFake()
        val vm = new(repo)
        vm.save()
        assertEquals(0, repo.writes)
        vm.choosePrint(Designs.print)
        vm.save()
        assertEquals(1, repo.writes)
        assertEquals(PersonalizationNotice.SAVED, vm.uiState.value.notice)
        vm.analyze()
        assertEquals(1000L, vm.uiState.value.analysis?.surchargeCents)
        repo.analysisResult = {
            Result.success(DesignAnalysis(Designs.designId, 99, 1000, emptyList()))
        }
        vm.analyze()
        assertNull(vm.uiState.value.analysis)
        assertEquals(PersonalizationFailureReason.CONFLICT, vm.uiState.value.error)
        repo.analysisResult = { failed(PersonalizationFailureReason.NETWORK) }
        vm.analyze()
        assertEquals(PersonalizationFailureReason.NETWORK, vm.uiState.value.error)
        vm.onHidden()
    }

    @Test
    fun previewPollingIsBoundedAndManualRefreshRecoversAfterFailure() = runTest {
        val repo = DesignRepositoryFake()
        repo.previewResult = {
            Result.success(DesignPreviews(Designs.designId, 1, false, null, null))
        }
        val vm = open(repo)
        advanceUntilIdle()
        assertEquals(2, repo.previewReads)
        assertEquals(PersonalizationNotice.PREVIEW_PENDING, vm.uiState.value.notice)
        assertFalse(vm.uiState.value.previewChecking)
        repo.previewResult = { failed(PersonalizationFailureReason.NETWORK) }
        vm.checkPreviews()
        assertEquals(PersonalizationFailureReason.NETWORK, vm.uiState.value.error)
        repo.previewResult = {
            Result.success(
                DesignPreviews(Designs.designId, 1, true, Designs.fileId, Designs.fileId),
            )
        }
        vm.checkPreviews()
        assertTrue(vm.uiState.value.previews?.ready == true)
        vm.onHidden()
    }

    @Test
    fun copyOfFrozenDesignLoadsItsNewTemplateAndBecomesEditable() = runTest {
        val repo =
            DesignRepositoryFake().apply {
                document = document.copy(status = DesignStatus.CONGELADO)
            }
        val vm = open(repo)
        repo.copyResult = {
            Result.success(
                DesignRevision(
                    repo.document.copy(
                        id = Designs.fileId,
                        templateId = Designs.owner,
                        status = DesignStatus.BORRADOR,
                    ),
                    Designs.newTag,
                ),
            )
        }
        repo.readTemplate = {
            Result.success(Designs.template.copy(id = Designs.owner, zones = listOf(Designs.back)))
        }
        vm.copyDesign()
        assertEquals(Designs.fileId, vm.uiState.value.saved?.id)
        assertEquals(DesignSide.BACK, vm.uiState.value.side)
        assertTrue(vm.uiState.value.editable)
        assertEquals(PersonalizationNotice.COPIED, vm.uiState.value.notice)
        vm.onHidden()
    }

    @Test
    fun uncertainCopyCannotBeRetriedAndUnavailableTemplateStaysReadOnly() = runTest {
        val repo = DesignRepositoryFake()
        val vm = open(repo)
        repo.copyResult = { failed(PersonalizationFailureReason.NETWORK) }
        vm.copyDesign()
        vm.copyDesign()
        assertEquals(1, repo.copies)
        assertTrue(vm.uiState.value.uncertain)
        vm.reload(true)
        repo.copyResult = {
            Result.success(
                DesignRevision(
                    repo.document.copy(id = Designs.fileId, templateId = Designs.owner),
                    Designs.newTag,
                ),
            )
        }
        repo.readTemplate = { failed(PersonalizationFailureReason.NOT_FOUND) }
        vm.copyDesign()
        assertNull(vm.uiState.value.template)
        assertEquals(PersonalizationFailureReason.NOT_FOUND, vm.uiState.value.error)
        vm.onHidden()
    }

    @Test
    fun editRejectionsSeparateConflictsFromUncertainResults() = runTest {
        for (reason in
            listOf(
                PersonalizationFailureReason.CONFLICT,
                PersonalizationFailureReason.FROZEN,
                PersonalizationFailureReason.INCOMPATIBLE,
                PersonalizationFailureReason.INVALID_RESPONSE,
                PersonalizationFailureReason.UNAVAILABLE,
            )) {
            val repo = DesignRepositoryFake()
            val vm = open(repo)
            vm.removeSelection()
            repo.write = { failed(reason) }
            vm.save()
            assertEquals(reason, vm.uiState.value.error)
            assertEquals(
                reason in
                    setOf(
                        PersonalizationFailureReason.CONFLICT,
                        PersonalizationFailureReason.FROZEN,
                    ),
                vm.uiState.value.conflict,
            )
            assertEquals(
                reason in
                    setOf(
                        PersonalizationFailureReason.INVALID_RESPONSE,
                        PersonalizationFailureReason.UNAVAILABLE,
                    ),
                vm.uiState.value.uncertain,
            )
            vm.onHidden()
        }
    }

    @Test
    fun aDesignFrozenBeforeWriteIsNeverOverwritten() = runTest {
        val repo = DesignRepositoryFake()
        val vm = open(repo)
        vm.removeSelection()
        repo.document = repo.document.copy(status = DesignStatus.CONGELADO)
        vm.save()
        assertEquals(0, repo.writes)
        assertEquals(PersonalizationFailureReason.FROZEN, vm.uiState.value.error)
        vm.onHidden()
    }

    @Test
    fun restorationPreservesChoicesAndOwnershipWithoutSavingSignedLinks() = runTest {
        val state = SavedStateHandle()
        val repo = DesignRepositoryFake()
        val vm = model(repo, state)
        vm.beginNew(Designs.product, Designs.variant, 1)
        vm.onVisible()
        vm.choosePrint(Designs.print)
        vm.selectSide(DesignSide.BACK)
        vm.choosePrint(Designs.print)
        vm.onHidden()
        val restored = model(repo, state)
        restored.onVisible()
        assertTrue(restored.resumable(Designs.owner))
        assertEquals(2, restored.uiState.value.selections.size)
        assertEquals(DesignSide.BACK, restored.uiState.value.side)
        assertTrue(restored.uiState.value.dirty)
        assertTrue(state.keys().none { it.contains("url", true) || it.contains("token", true) })
        restored.openLibrary()
        assertTrue(state.keys().none { it.startsWith("personalization.e.") })
        restored.close()
        assertTrue(state.keys().isEmpty())
    }

    @Test
    fun malformedRestoredSelectionsAreDiscardedAndInvalidNavigationIsIgnored() = runTest {
        for (row in
            listOf(
                "broken",
                "${Designs.zoneId}|${Designs.sizeId}|-|-",
                "${Designs.zoneId}|${Designs.sizeId}|bad|${Designs.printVersion}",
            )) {
            val state =
                SavedStateHandle(
                    mapOf(
                        "personalization.editor" to true,
                        "personalization.e.selections" to arrayListOf(row),
                    ),
                )
            val vm = model(DesignRepositoryFake(), state)
            vm.onVisible()
            assertFalse(vm.uiState.value.editor)
            vm.beginNew("bad", Designs.variant, 1)
            vm.beginNew(Designs.product, "bad", 1)
            vm.beginNew(Designs.product, Designs.variant, 0)
            vm.openDesign("bad")
            assertFalse(vm.uiState.value.editor)
            assertFalse(vm.beginPhotoPick())
            vm.onPhotoPicked(null)
            vm.save()
            vm.copyDesign()
            vm.analyze()
            vm.loadMoreTemplates()
            vm.loadMorePrints()
            vm.loadMoreDesigns()
            vm.selectSide(DesignSide.BACK)
            vm.selectZone("bad")
            vm.removeSelection()
            vm.move("bad", "bad")
            vm.onHidden()
        }
    }

    @Test
    fun signedImageResolutionNeverSurvivesLogout() = runTest {
        val repo = DesignRepositoryFake()
        var clears = 0
        val vm = model(repo, clear = { clears++ })
        vm.openDesign(Designs.designId)
        vm.onVisible()
        assertTrue(vm.resolveArtwork(Designs.selection).isSuccess)
        assertTrue(
            vm.resolveArtwork(
                    Designs.selection.copy(fileId = Designs.fileId, printVersionId = null),
                )
                .isSuccess,
        )
        assertTrue(
            vm.resolveArtwork(Designs.selection.copy(printVersionId = Designs.owner)).isFailure,
        )
        assertTrue(vm.resolvePrint(Designs.print).isSuccess)
        assertTrue(vm.resolvePreview(Designs.designId, DesignSide.BACK, Designs.fileId).isSuccess)
        val before = repo.imageRequests.size
        auth.states.value = SessionState.Unauthenticated
        assertTrue(vm.resolveArtwork(Designs.selection).isFailure)
        assertTrue(vm.resolvePrint(Designs.print).isFailure)
        assertTrue(vm.resolvePreview(Designs.designId, DesignSide.FRONT, Designs.fileId).isFailure)
        assertEquals(before, repo.imageRequests.size)
        assertTrue(clears > 0)
    }

    @Test
    fun uploadRejectsDifferentOwnerAndCancelledPickerDoesNotWrite() = runTest {
        val repo = DesignRepositoryFake()
        val vm = new(repo)
        assertTrue(vm.beginPhotoPick())
        vm.onPhotoPicked(null)
        assertEquals(0, repo.uploads)
        repo.uploadResult = {
            Result.success(OriginalImage(Designs.fileId, Designs.product, 100, 100))
        }
        assertTrue(vm.beginPhotoPick())
        vm.onPhotoPicked("content://photo/1")
        assertEquals(PersonalizationFailureReason.INVALID_RESPONSE, vm.uiState.value.error)
        assertFalse(vm.uiState.value.uploading)
        assertTrue(vm.uiState.value.selections.isEmpty())
        vm.onHidden()
    }

    @Test
    fun hidingDuringWriteMarksItUncertainAndReloadRecognizesACommittedEdit() = runTest {
        val repo = DesignRepositoryFake()
        val vm = open(repo)
        val pending = CompletableDeferred<Result<DesignRevision>>()
        repo.write = { pending.await() }
        vm.removeSelection()
        vm.save()
        assertTrue(vm.uiState.value.busy)
        vm.onHidden()
        repo.document = repo.document.copy(version = 2, applications = emptyList())
        vm.onVisible()
        assertFalse(vm.uiState.value.uncertain)
        assertFalse(vm.uiState.value.dirty)
        assertEquals(2, vm.uiState.value.saved?.version)
        assertEquals(1, repo.writes)
        vm.onHidden()
    }

    @Test
    fun replacingTheSessionCancelsOldReadsAndDiscardsThePreviousDraft() = runTest {
        val repo = DesignRepositoryFake()
        val pending = CompletableDeferred<Result<DesignPage<SavedDesign>>>()
        repo.designPage = { pending.await() }
        val vm = model(repo)
        vm.openLibrary()
        vm.onVisible()
        auth.states.value = SessionState.Checking
        assertTrue(vm.uiState.value.loading)
        auth.states.value =
            SessionState.Authenticated(
                VerifiedIdentity(Designs.product, "other@example.test", AppRole.CLIENT),
            )
        pending.complete(Result.success(DesignPage(listOf(Designs.design))))
        runCurrent()
        assertTrue(vm.uiState.value.designs.isEmpty())
        assertFalse(vm.resumable(Designs.owner))
        vm.onHidden()
    }

    @Test
    fun factoryCreatesPersonalizationViewModelWithConfiguredDependencies() = runTest {
        var cleared = false
        val factory =
            ViewModelFactories(
                repository = auth,
                personalizationRepository = DesignRepositoryFake(),
                personalizationImageReader =
                    PersonalizationImageReader {
                        Result.success(UploadImage(byteArrayOf(1), "image/png"))
                    },
                onClearPersonalizationImages = { cleared = true },
            )
        val created = factory.create(PersonalizationViewModel::class.java)
        created.close()
        assertTrue(cleared)
    }
}
