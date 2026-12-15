package com.clusterjam.mobile.features.personalization

import androidx.lifecycle.SavedStateHandle
import com.clusterjam.mobile.features.auth.domain.model.*
import com.clusterjam.mobile.features.personalization.domain.*
import com.clusterjam.mobile.features.personalization.presentation.*
import com.clusterjam.mobile.testutils.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class PersonalizationViewModelTest {
    @get:Rule val dispatcher = MainDispatcherRule()

    private fun auth() =
        FakeAuthRepository().apply {
            states.value =
                SessionState.Authenticated(
                    VerifiedIdentity(Designs.owner, "customer@example.com", AppRole.CLIENT),
                )
        }

    private class Repository : PersonalizationRepository {
        var document = Designs.design
        var etag = Designs.etag
        var writes = 0
        var uploads = 0
        var usedEtag: String? = null
        var write: suspend (DesignContent) -> Result<DesignRevision> = { content ->
            document =
                document.copy(version = document.version + 1, applications = content.applications)
            Result.success(DesignRevision(document, Designs.newTag))
        }
        var previewVersion = 1
        var previewsReady = true

        override suspend fun templates(productId: String, sizeId: Int, cursor: String?) =
            Result.success(
                DesignPage(listOf(TemplateHeader(Designs.templateId, Designs.product, 1, 1))),
            )

        override suspend fun template(id: String) = Result.success(Designs.template)

        override suspend fun sourceGeometry(selection: DesignSelection) =
            Result.success(ImageGeometry(1000, 1000))

        override suspend fun prints(cursor: String?) =
            Result.success(DesignPage(listOf(Designs.print)))

        override suspend fun designs(cursor: String?) = Result.success(DesignPage(listOf(document)))

        override suspend fun design(id: String) = Result.success(DesignRevision(document, etag))

        override suspend fun create(content: DesignContent): Result<DesignRevision> {
            writes++
            return write(content)
        }

        override suspend fun createPurchase(content: DesignContent) =
            Result.success(
                DesignRevision(
                    document.copy(id = Designs.fileId, applications = content.applications),
                    etag,
                ),
            )

        override suspend fun replace(
            id: String,
            etag: String,
            content: DesignContent,
        ): Result<DesignRevision> {
            writes++
            usedEtag = etag
            return write(content)
        }

        override suspend fun copy(id: String) =
            Result.success(DesignRevision(document.copy(id = Designs.fileId), etag))

        override suspend fun upload(image: UploadImage): Result<OriginalImage> {
            uploads++
            return Result.success(OriginalImage(Designs.fileId, Designs.owner, 100, 100))
        }

        override suspend fun fileImage(id: String) =
            Result.success(
                SignedDesignImage(id, "https://storage.example.com/image", Long.MAX_VALUE),
            )

        override suspend fun printImage(print: PrintArtwork) = fileImage(print.thumbnailId)

        override suspend fun previews(id: String) =
            Result.success(
                DesignPreviews(id, previewVersion, previewsReady, Designs.fileId, Designs.fileId),
            )

        override suspend fun previewImage(id: String, side: DesignSide, expectedFileId: String) =
            fileImage(expectedFileId)

        override suspend fun analyze(id: String) =
            Result.success(DesignAnalysis(id, document.version, 1000, emptyList()))
    }

    private fun vm(
        repo: Repository,
        auth: FakeAuthRepository = auth(),
        saved: SavedStateHandle = SavedStateHandle(),
    ) =
        PersonalizationViewModel(
            repo,
            auth,
            PersonalizationImageReader { Result.success(UploadImage(byteArrayOf(1), "image/png")) },
            saved,
        )

    @Test
    fun refreshingAWorkerEtagDoesNotOverwriteConcurrentContentAndSaveIsSentOnce() = runTest {
        val repo = Repository()
        val model = vm(repo)
        model.openDesign(Designs.designId)
        model.onVisible()
        model.choosePrint(Designs.print)
        repo.etag = Designs.newTag
        val pending = CompletableDeferred<Result<DesignRevision>>()
        repo.write = { pending.await() }
        model.save()
        model.save()
        assertEquals(1, repo.writes)
        assertEquals(Designs.newTag, repo.usedEtag)
        pending.complete(
            Result.success(DesignRevision(Designs.design.copy(version = 2), Designs.newTag)),
        )
        runCurrent()
        assertFalse(model.uiState.value.dirty)
        model.onHidden()
    }

    @Test
    fun anotherContentVersionRequiresExplicitReloadAndRetainsTheDraft() = runTest {
        val repo = Repository()
        val model = vm(repo)
        model.openDesign(Designs.designId)
        model.onVisible()
        model.removeSelection()
        model.choosePrint(Designs.print)
        repo.document = repo.document.copy(version = 2)
        model.save()
        assertEquals(0, repo.writes)
        assertTrue(model.uiState.value.conflict)
        assertTrue(model.uiState.value.dirty)
        assertFalse(model.uiState.value.canSave)
        model.reload(true)
        assertFalse(model.uiState.value.dirty)
        assertEquals(2, model.uiState.value.saved?.version)
        model.onHidden()
    }

    @Test
    fun photoSelectionWaitsForTheSameVerifiedOwnerAfterForegroundChecking() = runTest {
        val repo = Repository()
        val auth = auth()
        val model = vm(repo, auth)
        model.beginNew(Designs.product, Designs.variant, 1)
        model.onVisible()
        assertTrue(model.beginPhotoPick())
        model.onHidden()
        auth.states.value = SessionState.Checking
        model.onPhotoPicked("content://photos/selected")
        assertEquals(0, repo.uploads)
        auth.states.value =
            SessionState.Authenticated(
                VerifiedIdentity(Designs.owner, "customer@example.com", AppRole.CLIENT),
            )
        model.onVisible()
        runCurrent()
        assertEquals(1, repo.uploads)
        assertEquals(Designs.fileId, model.uiState.value.selectedApplication?.fileId)
        auth.states.value = SessionState.Unauthenticated
        assertFalse(model.resumable(Designs.owner))
        assertTrue(model.uiState.value.selections.isEmpty())
    }

    @Test
    fun pickerResultCannotBeAppliedToANewSessionOwner() = runTest {
        val repo = Repository()
        val auth = auth()
        val model = vm(repo, auth)
        model.beginNew(Designs.product, Designs.variant, 1)
        model.onVisible()
        assertTrue(model.beginPhotoPick())
        auth.states.value = SessionState.Unauthenticated
        auth.states.value =
            SessionState.Authenticated(
                VerifiedIdentity(Designs.product, "other@example.com", AppRole.CLIENT),
            )
        model.onPhotoPicked("content://photos/previous-owner")
        assertEquals(0, repo.uploads)
        assertTrue(model.uiState.value.selections.isEmpty())
        model.onHidden()
    }

    @Test
    fun uncertainCreationIsNotAutomaticallyReplayedAndSavedStateContainsOnlyChoices() = runTest {
        val repo = Repository()
        val state = SavedStateHandle()
        val model = vm(repo, saved = state)
        model.beginNew(Designs.product, Designs.variant, 1)
        model.onVisible()
        model.choosePrint(Designs.print)
        repo.write = {
            Result.failure(PersonalizationFailure(PersonalizationFailureReason.NETWORK))
        }
        model.save()
        model.save()
        model.reload()
        model.save()
        assertEquals(1, repo.writes)
        assertTrue(model.uiState.value.uncertain)
        assertFalse(model.uiState.value.canSave)
        assertTrue(state.keys().none { it.contains("token") || it.contains("url") })
        model.onHidden()
    }

    @Test
    fun frozenDesignsNeverEnableEditing() = runTest {
        val repo = Repository()
        repo.document = repo.document.copy(status = DesignStatus.CONGELADO)
        val model = vm(repo)
        model.openDesign(Designs.designId)
        model.onVisible()
        assertFalse(model.uiState.value.editable)
        model.choosePrint(Designs.print)
        model.save()
        assertEquals(0, repo.writes)
        assertTrue(model.uiState.value.readyForCart)
        model.onHidden()
    }

    @Test
    fun aRejectedPhotoKeepsTheSavedDesignAvailableWithoutPreviews() = runTest {
        val repo = Repository().apply { previewsReady = false }
        val model =
            PersonalizationViewModel(
                repo,
                auth(),
                PersonalizationImageReader {
                    Result.failure(
                        PersonalizationFailure(PersonalizationFailureReason.INVALID_IMAGE),
                    )
                },
            )
        model.openDesign(Designs.designId)
        model.onVisible()
        assertTrue(model.uiState.value.readyForCart)
        assertTrue(model.beginPhotoPick())
        model.onPhotoPicked("content://photos/rejected")
        assertEquals(PersonalizationFailureReason.INVALID_IMAGE, model.uiState.value.error)
        assertTrue(model.uiState.value.readyForCart)
        model.onHidden()
    }

    @Test
    fun movingOnlyUsesAllowedZoneAndSizeIdentitiesAndDoesNotReplaceAnOccupiedZone() {
        val moved = moveSelection(listOf(Designs.selection), Designs.zoneId, Designs.back)!!
        assertEquals(Designs.secondZone, moved.single().zoneId)
        assertEquals(Designs.secondSize, moved.single().zoneSizeId)
        assertEquals(Designs.printVersion, moved.single().printVersionId)
        assertNull(
            moveSelection(listOf(Designs.selection, moved.single()), Designs.zoneId, Designs.back),
        )
        val bounds = selectionBounds(Designs.zone, Designs.small)
        assertEquals(190.0, bounds.x, 0.001)
        assertEquals(230.0, bounds.y, 0.001)
    }
}
