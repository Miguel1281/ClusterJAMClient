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
    fun fixedTemplateOptionsAndPrintPaginationSupportSafeTemplateSwitching() = runTest {
        val repo = DesignRepositoryFake()
        val option1 =
            Designs.template.copy(
                id = Designs.templateId,
                presetCode = "template-1",
                presetName = "Plantilla 1",
                presetRevision = 1,
            )
        val option2 =
            Designs.template.copy(
                id = Designs.fileId,
                number = 2,
                presetCode = "template-2",
                presetName = "Plantilla 2",
                presetRevision = 1,
                zones =
                    listOf(
                        Designs.zone.copy(
                            id = Designs.secondZone,
                            code = "front-upper",
                            sizes = listOf(Designs.small.copy(id = Designs.secondSize)),
                        ),
                    ),
            )
        repo.readTemplateOptions = { _, _ -> Result.success(listOf(option1, option2)) }
        repo.printPage = { Result.success(DesignPage(listOf(Designs.print), "prints-next")) }
        val vm = new(repo)
        assertEquals(EditorStep.CHOOSE_TEMPLATE, vm.uiState.value.step)
        assertEquals(2, vm.uiState.value.templateOptions.size)
        vm.selectTemplate(option2.id)
        assertEquals(option2.id, vm.uiState.value.template?.id)
        vm.enterEditor()
        assertEquals(EditorStep.EDIT, vm.uiState.value.step)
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
        // Switching template after placing artwork requires confirmation and clears old zone IDs.
        vm.choosePrint(Designs.print)
        assertEquals(1, vm.uiState.value.selections.size)
        vm.selectTemplate(option1.id)
        assertEquals(option1.id, vm.uiState.value.pendingTemplateSwitchId)
        assertEquals(option2.id, vm.uiState.value.template?.id)
        vm.confirmTemplateSwitch()
        assertNull(vm.uiState.value.pendingTemplateSwitchId)
        assertEquals(option1.id, vm.uiState.value.template?.id)
        assertTrue(vm.uiState.value.selections.isEmpty())
        // Reopen with error on print pagination
        repo.printPage = { Result.success(DesignPage(listOf(Designs.print), "next")) }
        vm.beginNew(Designs.product, Designs.variant, 1)
        repo.printPage = { failed(PersonalizationFailureReason.UNAVAILABLE) }
        vm.loadMorePrints()
        assertEquals(PersonalizationFailureReason.UNAVAILABLE, vm.uiState.value.error)
        vm.onHidden()
    }

    @Test
    fun transformEditsReviewStepAndSavedStatePreservePositionScaleAndRotation() = runTest {
        val repo = DesignRepositoryFake()
        val lower =
            PrintZone(
                id = Designs.zoneId,
                code = "front-lower",
                side = DesignSide.FRONT,
                x = 100.0,
                y = 280.0,
                width = 300.0,
                height = 300.0,
                sizes = listOf(ZoneSize(Designs.sizeId, "LARGE", 300.0, 300.0, 8000L)),
            )
        val template =
            Designs.template.copy(
                presetCode = "template-1",
                presetName = "Plantilla 1",
                front = Dimensions(500.0, 700.0),
                back = Dimensions(500.0, 700.0),
                zones = listOf(lower),
            )
        repo.readTemplateOptions = { _, _ -> Result.success(listOf(template)) }
        val squarePrint = Designs.print.copy(thumbnailWidthPx = 1000, thumbnailHeightPx = 1000)
        repo.printPage = { Result.success(DesignPage(listOf(squarePrint))) }
        val savedHandle = SavedStateHandle()
        val vm = model(repo, state = savedHandle)
        vm.beginNew(Designs.product, Designs.variant, 1)
        vm.onVisible()
        vm.choosePrint(squarePrint)
        vm.applySizePreset(TransformSizePreset.SMALL)
        vm.rotateSelectedBy(15.0)
        vm.moveSelectedBy(10.0, -10.0)
        val edited = vm.uiState.value.selectedApplication?.transform
        assertNotNull(edited)
        assertEquals(15.0, edited!!.rotation, 0.001)
        assertEquals(Designs.sizeId, vm.uiState.value.selectedApplication?.zoneSizeId)
        assertEquals(8000L, vm.uiState.value.zoneSurchargeSumCents)

        vm.openReview()
        assertEquals(EditorStep.REVIEW, vm.uiState.value.step)
        vm.save()
        assertEquals(1, repo.writes)
        assertEquals(edited, repo.document.applications.single().transform)

        // Restore from SavedStateHandle preserves transform values
        val restored = model(repo, state = savedHandle)
        restored.onVisible()
        assertEquals(edited, restored.uiState.value.selectedApplication?.transform)
        restored.onHidden()
        vm.onHidden()
    }

    @Test
    fun resizedCatalogAndRotatedPhotoUseOriginalDimensionsThroughSaveAndRestore() = runTest {
        for (photo in listOf(false, true)) {
            val repo = DesignRepositoryFake()
            val original = if (photo) ImageGeometry(800, 1200) else ImageGeometry(1200, 800)
            repo.geometryResult = { selection ->
                assertEquals(photo, selection.fileId != null)
                Result.success(original)
            }
            repo.uploadResult = {
                Result.success(OriginalImage(Designs.fileId, Designs.owner, 1200, 800))
            }
            val state = SavedStateHandle()
            val vm = model(repo, state)
            vm.beginNew(Designs.product, Designs.variant, 1)
            vm.onVisible()
            if (photo) {
                assertTrue(vm.beginPhotoPick())
                vm.onPhotoPicked("content://gallery/portrait")
            } else {
                vm.choosePrint(Designs.print.copy(thumbnailWidthPx = 320, thumbnailHeightPx = 213))
            }
            vm.applySizePreset(TransformSizePreset.SMALL)
            vm.scaleSelectedBy(1.23)
            vm.moveSelectedBy(2.0, 1.0)
            val edited = requireNotNull(vm.uiState.value.selectedApplication?.transform)
            assertTrue(ImageTransformGeometry.matchesAspectRatio(edited, original))
            vm.onHidden()

            val restored = model(repo, state)
            restored.onVisible()
            assertEquals(original, restored.uiState.value.selectedGeometry)
            restored.scaleSelectedBy(0.82)
            restored.save()
            assertEquals(1, repo.writes)
            val saved = requireNotNull(repo.document.applications.single().transform)
            assertTrue(ImageTransformGeometry.matchesAspectRatio(saved, original))
            restored.onHidden()
        }
    }

    @Test
    fun restoredUnsavedTransformFromThumbnailIsFittedToTheOriginalBeforeSave() = runTest {
        val repo = DesignRepositoryFake()
        val original = ImageGeometry(1200, 800)
        repo.geometryResult = { Result.success(original) }
        val state = SavedStateHandle()
        val vm = model(repo, state)
        vm.beginNew(Designs.product, Designs.variant, 1)
        vm.onVisible()
        vm.choosePrint(Designs.print)
        vm.onHidden()
        val key = "personalization.e.selections"
        val row = requireNotNull(state.get<ArrayList<String>>(key)).single()
        val values = row.substringAfterLast('|').split(',').toMutableList()
        values[3] = values[2]
        state[key] = arrayListOf(row.substringBeforeLast('|') + "|" + values.joinToString(","))

        val restored = model(repo, state)
        restored.onVisible()
        val repaired = requireNotNull(restored.uiState.value.selectedApplication?.transform)
        assertTrue(ImageTransformGeometry.matchesAspectRatio(repaired, original))
        restored.save()
        assertEquals(repaired, repo.document.applications.single().transform)
        restored.onHidden()
    }

    @Test
    fun unavailableGeometryKeepsTheSourceAndAllowsOnlyAutomaticFitUntilRetry() = runTest {
        val repo = DesignRepositoryFake()
        repo.geometryResult = { failed(PersonalizationFailureReason.UNAVAILABLE) }
        val vm = new(repo)
        vm.choosePrint(Designs.print.copy(thumbnailWidthPx = 320, thumbnailHeightPx = 213))
        vm.applySizePreset(TransformSizePreset.SMALL)
        assertNull(vm.uiState.value.selectedApplication?.transform)
        assertEquals(Designs.printVersion, vm.uiState.value.selectedApplication?.printVersionId)
        repo.geometryResult = { Result.success(ImageGeometry(1200, 800)) }
        vm.reload()
        vm.applySizePreset(TransformSizePreset.SMALL)
        assertTrue(
            ImageTransformGeometry.matchesAspectRatio(
                requireNotNull(vm.uiState.value.selectedApplication?.transform),
                ImageGeometry(1200, 800),
            ),
        )
        vm.onHidden()
    }

    @Test
    fun transformControlsStepNavigationTemplateCancelAndGeometryHydrationWorkEndToEnd() = runTest {
        val repo = DesignRepositoryFake()
        val squareZone =
            PrintZone(
                id = Designs.zoneId,
                code = "front-upper-left",
                side = DesignSide.FRONT,
                x = 90.0,
                y = 150.0,
                width = 100.0,
                height = 100.0,
                sizes = listOf(ZoneSize(Designs.sizeId, "LARGE", 100.0, 100.0, 1000L)),
            )
        val option1 =
            Designs.template.copy(
                id = Designs.templateId,
                presetCode = "template-1",
                presetName = "Plantilla 1",
                front = Dimensions(500.0, 700.0),
                back = Dimensions(500.0, 700.0),
                zones = listOf(squareZone),
            )
        val option2 =
            option1.copy(
                id = Designs.fileId,
                number = 2,
                presetCode = "template-2",
                presetName = "Plantilla 2",
            )
        repo.readTemplateOptions = { _, _ -> Result.success(listOf(option1, option2)) }
        val squarePrint = Designs.print.copy(thumbnailWidthPx = 1000, thumbnailHeightPx = 1000)
        repo.printPage = { Result.success(DesignPage(listOf(squarePrint))) }

        val vm =
            PersonalizationViewModel(
                repo,
                auth,
                PersonalizationImageReader {
                    Result.success(UploadImage(byteArrayOf(1), "image/png"))
                },
            )
        vm.beginNew(Designs.product, Designs.variant, 1)
        vm.onVisible()
        assertEquals(EditorStep.CHOOSE_TEMPLATE, vm.uiState.value.step)
        vm.enterEditor()
        assertEquals(EditorStep.EDIT, vm.uiState.value.step)
        assertTrue(vm.backToTemplateChooser())
        assertEquals(EditorStep.CHOOSE_TEMPLATE, vm.uiState.value.step)
        vm.enterEditor()

        vm.choosePrint(squarePrint)
        assertEquals(ImageGeometry(1000, 1000), vm.uiState.value.selectedGeometry)
        // Cancel template switch preserves selection & template
        vm.selectTemplate(option2.id)
        assertEquals(option2.id, vm.uiState.value.pendingTemplateSwitchId)
        vm.cancelTemplateSwitch()
        assertNull(vm.uiState.value.pendingTemplateSwitchId)
        assertEquals(option1.id, vm.uiState.value.template?.id)

        // Scale up to LARGE (100x100 in 100x100 zone) -> rotating 45° must be blocked with notice!
        vm.applySizePreset(TransformSizePreset.LARGE)
        vm.rotateSelectedBy(45.0)
        assertEquals(PersonalizationNotice.ROTATION_BLOCKED, vm.uiState.value.notice)

        // Scale down via scaleSelectedBy, move, then centerSelected
        vm.scaleSelectedBy(0.6)
        vm.moveSelectedBy(10.0, 10.0)
        vm.centerSelected()
        assertEquals(140.0, vm.uiState.value.selectedTransform!!.centerX, 0.001)
        assertEquals(200.0, vm.uiState.value.selectedTransform!!.centerY, 0.001)

        // updateSelectedTransform accepts valid in-bounds transform, rejects out-of-bounds & bad
        // ratio
        val validCommit =
            ImageTransform(
                java.math.BigDecimal("140.000"),
                java.math.BigDecimal("200.000"),
                java.math.BigDecimal("50.000"),
                java.math.BigDecimal("50.000"),
                java.math.BigDecimal("30.000"),
            )
        vm.updateSelectedTransform(validCommit)
        assertEquals(validCommit, vm.uiState.value.selectedApplication?.transform)
        vm.updateSelectedTransform(validCommit.copy(centerXmm = java.math.BigDecimal("500.000")))
        assertEquals(validCommit, vm.uiState.value.selectedApplication?.transform)
        vm.updateSelectedTransform(validCommit.copy(widthMm = java.math.BigDecimal("80.000")))
        assertEquals(validCommit, vm.uiState.value.selectedApplication?.transform)

        // Review step round-trip + save + analyze hydrating imageGeometries
        vm.openReview()
        assertEquals(EditorStep.REVIEW, vm.uiState.value.step)
        vm.backFromReview()
        assertEquals(EditorStep.EDIT, vm.uiState.value.step)
        vm.save()
        repo.analysisResult = {
            Result.success(
                DesignAnalysis(
                    designId = repo.document.id,
                    version = repo.document.version,
                    surchargeCents = 2500L,
                    resolutionStatuses = listOf("SUFFICIENT"),
                    applications =
                        listOf(
                            AnalyzedApplication(
                                zoneId = squareZone.id,
                                zoneSizeId = Designs.sizeId,
                                fileId = null,
                                printVersionId = Designs.printVersion,
                                side = DesignSide.FRONT,
                                imageWidthPx = 1200,
                                imageHeightPx = 1200,
                                placement = validCommit,
                                resolutionStatus = "SUFFICIENT",
                                zoneSurchargeCents = 1000L,
                                printSurchargeCents = 1500L,
                                totalSurchargeCents = 2500L,
                            ),
                        ),
                ),
            )
        }
        vm.analyze()
        assertEquals(
            ImageGeometry(1200, 1200),
            vm.uiState.value.imageGeometries[Designs.printVersion],
        )
        vm.loadMoreTemplates()

        // Photo pick with oriented dimensions creates transform automatically
        assertTrue(vm.beginPhotoPick())
        vm.onPhotoPicked("content://photos/square")
        runCurrent()
        assertEquals(Designs.fileId, vm.uiState.value.selectedApplication?.fileId)
        assertNotNull(vm.uiState.value.selectedApplication?.transform)
        vm.onHidden()
    }

    @Test
    fun existingManualPhotoCannotBeResavedWithoutValidOriginalGeometry() = runTest {
        for (unavailable in listOf(true, false)) {
            val repo = DesignRepositoryFake()
            val placement =
                requireNotNull(
                    ImageTransformGeometry.initialTransform(
                        Designs.zone,
                        Designs.small,
                        ImageGeometry(1000, 1000),
                    ),
                )
            val photo =
                Designs.selection.copy(
                    fileId = Designs.fileId,
                    printVersionId = null,
                    transform = placement,
                )
            repo.document = repo.document.copy(applications = listOf(photo))
            repo.geometryResult = { selection ->
                if (selection.fileId == null) Result.success(ImageGeometry(1000, 1000))
                else if (unavailable) failed(PersonalizationFailureReason.UNAVAILABLE)
                else Result.success(ImageGeometry(1200, 800))
            }
            val vm = open(repo)
            vm.selectSide(DesignSide.BACK)
            vm.choosePrint(Designs.print)
            assertTrue(vm.uiState.value.canSave)
            vm.save()
            assertEquals(0, repo.writes)
            assertEquals(
                if (unavailable) PersonalizationFailureReason.UNAVAILABLE
                else PersonalizationFailureReason.IMAGE_ASPECT_RATIO_MISMATCH,
                vm.uiState.value.error,
            )
            assertEquals(photo, vm.uiState.value.selections.first())
            assertTrue(vm.uiState.value.dirty)
            vm.onHidden()
        }
    }

    @Test
    fun restoredManualPhotoKeepsItsPlacementWhenGeometryIsUnavailableUntilRetry() = runTest {
        val repo = DesignRepositoryFake()
        val state = SavedStateHandle()
        val original = model(repo, state)
        original.beginNew(Designs.product, Designs.variant, 1)
        original.onVisible()
        assertTrue(original.beginPhotoPick())
        original.onPhotoPicked("content://photos/original")
        val placement = requireNotNull(original.uiState.value.selectedApplication?.transform)
        original.onHidden()

        repo.geometryResult = { failed(PersonalizationFailureReason.NETWORK) }
        val restored = model(repo, state)
        restored.onVisible()
        assertEquals(PersonalizationFailureReason.NETWORK, restored.uiState.value.error)
        assertNull(restored.uiState.value.selectedGeometry)
        restored.moveSelectedBy(10.0, 10.0)
        restored.centerSelected()
        restored.rotateSelectedBy(15.0)
        restored.scaleSelectedBy(0.5)
        restored.updateSelectedTransform(placement)
        restored.move(Designs.zoneId, Designs.secondZone)
        assertEquals(placement, restored.uiState.value.selectedApplication?.transform)
        assertEquals(Designs.zoneId, restored.uiState.value.selectedZoneId)
        restored.save()
        assertEquals(0, repo.writes)
        assertEquals(PersonalizationFailureReason.UNAVAILABLE, restored.uiState.value.error)

        repo.geometryResult = { Result.success(ImageGeometry(1000, 1000)) }
        restored.reload()
        assertNull(restored.uiState.value.error)
        assertEquals(placement, restored.uiState.value.selectedApplication?.transform)
        restored.save()
        assertEquals(1, repo.writes)
        assertEquals(placement, repo.document.applications.single().transform)
        restored.onHidden()
    }

    @Test
    fun interruptedPhotoGeometryLookupRestoresUploadedSourceAndAutomaticAnalysisDoesNotDuplicate() =
        runTest {
            val repo = DesignRepositoryFake()
            val state = SavedStateHandle()
            val geometry = CompletableDeferred<Result<ImageGeometry>>()
            repo.geometryResult = { geometry.await() }
            val vm = model(repo, state)
            vm.beginNew(Designs.product, Designs.variant, 1)
            vm.onVisible()
            assertTrue(vm.beginPhotoPick())
            vm.onPhotoPicked("content://photos/interrupted")
            assertEquals(1, repo.uploads)
            assertTrue(vm.uiState.value.busy)
            vm.onHidden()

            repo.geometryResult = { Result.success(ImageGeometry(800, 1200)) }
            val restored = model(repo, state)
            restored.onVisible()
            assertEquals(Designs.fileId, restored.uiState.value.selectedApplication?.fileId)
            assertEquals(ImageGeometry(800, 1200), restored.uiState.value.selectedGeometry)
            assertNull(restored.uiState.value.selectedApplication?.transform)
            restored.applySizePreset(TransformSizePreset.SMALL)
            val analysis = CompletableDeferred<Result<DesignAnalysis>>()
            var analyses = 0
            repo.analysisResult = {
                analyses++
                analysis.await()
            }
            restored.save()
            assertEquals(1, analyses)
            assertTrue(restored.uiState.value.busy)
            restored.analyze()
            assertEquals(1, analyses)
            analysis.complete(
                Result.success(
                    DesignAnalysis(repo.document.id, repo.document.version, 2500, emptyList()),
                ),
            )
            runCurrent()
            assertEquals(2500L, restored.uiState.value.analysis?.surchargeCents)
            restored.choosePrint(Designs.print)
            restored.analyze()
            assertEquals(1, analyses)
            assertNull(restored.uiState.value.analysis)
            restored.onHidden()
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
    fun openingSavingAndCopyingDoNotRequestPreviewsOrBlockPurchase() = runTest {
        val repo = DesignRepositoryFake()
        repo.previewResult = { failed(PersonalizationFailureReason.UNAVAILABLE) }
        val vm = open(repo)
        advanceUntilIdle()
        assertEquals(0, repo.previewReads)
        assertTrue(vm.uiState.value.readyForCart)
        vm.choosePrint(Designs.print)
        assertTrue(vm.uiState.value.readyForCart)
        vm.save()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.readyForCart)
        vm.copyDesign()
        advanceUntilIdle()
        vm.reload()
        advanceUntilIdle()
        assertEquals(0, repo.previewReads)
        assertTrue(vm.uiState.value.readyForCart)
        vm.onHidden()
    }

    @Test
    fun duplicateIsLocalAndOnlySavingAddsItToTheLibrary() = runTest {
        val repo =
            DesignRepositoryFake().apply {
                document = document.copy(status = DesignStatus.CONGELADO)
            }
        val original = repo.document
        val vm = open(repo)
        vm.copyDesign()
        vm.copyDesign()
        assertEquals(0, repo.copies)
        assertEquals(0, repo.writes)
        assertNull(vm.uiState.value.saved)
        assertTrue(vm.uiState.value.dirty)
        assertTrue(vm.uiState.value.editable)
        assertEquals(original.applications, vm.uiState.value.selections)
        assertEquals(PersonalizationNotice.COPIED, vm.uiState.value.notice)
        repo.write = { content ->
            Result.success(
                DesignRevision(
                    original.copy(
                        id = Designs.fileId,
                        status = DesignStatus.BORRADOR,
                        applications = content.applications,
                    ),
                    Designs.newTag,
                ),
            )
        }
        vm.save()
        assertEquals(1, repo.writes)
        assertEquals(Designs.fileId, vm.uiState.value.saved?.id)
        assertEquals(original, repo.document)
        vm.onHidden()
    }

    @Test
    fun buyingWithoutSavingUsesAHiddenSnapshotAndReusesItOnRetry() = runTest {
        val repo = DesignRepositoryFake()
        val vm = new(repo)
        vm.choosePrint(Designs.print)
        assertNull(vm.uiState.value.saved)
        assertTrue(vm.uiState.value.readyForCart)
        val purchase = vm.preparePurchase().getOrThrow()
        assertEquals(Designs.fileId, purchase.id)
        assertEquals(vm.uiState.value.selections, purchase.applications)
        assertEquals(0, repo.writes)
        assertEquals(1, repo.purchaseWrites)
        assertNull(vm.uiState.value.saved)
        assertTrue(vm.uiState.value.dirty)
        assertEquals(purchase, vm.preparePurchase().getOrThrow())
        assertEquals(1, repo.purchaseWrites)
        vm.scaleSelectedBy(0.9)
        vm.preparePurchase().getOrThrow()
        assertEquals(2, repo.purchaseWrites)
        vm.onHidden()
    }

    @Test
    fun buyingUnsavedChangesLeavesTheLibraryDesignUnchangedAndEditable() = runTest {
        val repo = DesignRepositoryFake()
        val original = repo.document
        val vm = open(repo)
        vm.scaleSelectedBy(0.9)
        val purchase = vm.preparePurchase().getOrThrow()
        assertNotEquals(original.id, purchase.id)
        assertEquals(vm.uiState.value.selections, purchase.applications)
        assertEquals(original, vm.uiState.value.saved)
        assertEquals(original, repo.document)
        assertEquals(0, repo.writes)
        assertTrue(vm.uiState.value.editable)
        assertTrue(vm.uiState.value.dirty)
        vm.onHidden()
    }

    @Test
    fun purchaseRegistrationFailureCanBeRetriedWithoutSavingInTheLibrary() = runTest {
        val repo = DesignRepositoryFake()
        val success = repo.purchaseWrite
        repo.purchaseWrite = { failed(PersonalizationFailureReason.NETWORK) }
        val vm = new(repo)
        vm.choosePrint(Designs.print)
        assertTrue(vm.preparePurchase().isFailure)
        assertEquals(PersonalizationFailureReason.NETWORK, vm.uiState.value.error)
        assertFalse(vm.uiState.value.uncertain)
        assertFalse(vm.uiState.value.busy)
        repo.purchaseWrite = success
        assertTrue(vm.preparePurchase().isSuccess)
        assertEquals(0, repo.writes)
        assertEquals(2, repo.purchaseWrites)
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
        val before = repo.imageRequests.size
        auth.states.value = SessionState.Unauthenticated
        assertTrue(vm.resolveArtwork(Designs.selection).isFailure)
        assertTrue(vm.resolvePrint(Designs.print).isFailure)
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
