package com.clusterjam.mobile.features.personalization

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import coil.ImageLoader
import com.clusterjam.mobile.R
import com.clusterjam.mobile.core.ui.theme.ClusterJAMClientTheme
import com.clusterjam.mobile.features.auth.domain.model.*
import com.clusterjam.mobile.features.personalization.domain.*
import com.clusterjam.mobile.features.personalization.presentation.*
import com.clusterjam.mobile.testutils.FakeAuthRepository
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "es-rMX-w412dp-h915dp")
class PersonalizationRouteJvmTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun model(repo: DesignRepositoryFake) =
        PersonalizationViewModel(
            repo,
            FakeAuthRepository().apply {
                states.value =
                    SessionState.Authenticated(
                        VerifiedIdentity(Designs.owner, "customer@example.test", AppRole.CLIENT),
                    )
            },
            PersonalizationImageReader { Result.success(UploadImage(byteArrayOf(1), "image/png")) },
        )

    private fun label(id: Int) = compose.activity.getString(id)

    private fun click(id: Int) {
        val text = label(id)
        compose.onAllNodes(hasScrollToNodeAction())[0].performScrollToNode(hasText(text))
        compose.onNodeWithText(text).performClick()
    }

    private fun show(
        vm: PersonalizationViewModel,
        back: () -> Unit = {},
        catalog: () -> Unit = {},
        photo: () -> Unit = {},
    ) {
        val client =
            OkHttpClient.Builder()
                .addInterceptor { chain ->
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(404)
                        .message("Not available")
                        .body("".toResponseBody())
                        .build()
                }
                .build()
        val loader = ImageLoader.Builder(compose.activity).okHttpClient(client).build()
        compose.setContent {
            ClusterJAMClientTheme {
                Surface(Modifier.fillMaxSize()) {
                    PersonalizationRoute(vm, loader, back, catalog, photo)
                }
            }
        }
    }

    @Test
    fun unsavedChangesRequireExplicitConfirmationBeforeLeavingTheEditor() {
        val vm = model(DesignRepositoryFake())
        vm.beginNew(Designs.product, Designs.variant, 1)
        var back = false
        show(vm, back = { back = true })
        compose.runOnIdle { vm.choosePrint(Designs.print) }
        compose.onNodeWithTag("designBack").performClick()
        compose.onNodeWithText(label(R.string.design_leave_title)).assertExists()
        compose.onNodeWithText(label(R.string.design_keep_editing)).performClick()
        compose.onNodeWithTag("saveDesign").assertIsEnabled()
        compose.onNodeWithTag("designBack").performClick()
        compose.onNodeWithText(label(R.string.design_discard)).performClick()
        compose.onNodeWithTag("saveDesign").assertDoesNotExist()
        compose.onNodeWithTag("designBack").performClick()
        assertTrue(back)
        assertFalse(vm.resumable(Designs.owner))
    }

    @Test
    fun libraryNavigationLoadsTheEditorAndConnectsSaveCopyAnalysisAndPhotoActions() {
        val repo = DesignRepositoryFake()
        val vm = model(repo)
        vm.openLibrary()
        var picked = false
        show(vm, photo = { picked = true })
        compose.onNodeWithTag("designCard").performClick()
        compose.onNodeWithTag("saveDesign").assertIsNotEnabled()
        click(R.string.design_analyze)
        compose.runOnIdle { assertNotNull(vm.uiState.value.analysis) }
        click(R.string.design_copy)
        compose.runOnIdle { assertEquals(1, repo.copies) }
        click(R.string.design_upload)
        assertTrue(picked)
        click(R.string.design_remove)
        compose.onNodeWithTag("saveDesign").performClick()
        compose.runOnIdle {
            assertEquals(1, repo.writes)
            assertFalse(vm.uiState.value.dirty)
        }
    }

    @Test
    fun uncertainWriteWarnsBeforeReviewingLibraryAndCatalogNavigationClosesSession() {
        val repo = DesignRepositoryFake()
        val vm = model(repo)
        vm.beginNew(Designs.product, Designs.variant, 1)
        var catalog = false
        show(vm, catalog = { catalog = true })
        compose.runOnIdle {
            vm.choosePrint(Designs.print)
            repo.write = {
                Result.failure(PersonalizationFailure(PersonalizationFailureReason.NETWORK))
            }
        }
        compose.onNodeWithTag("saveDesign").performClick()
        click(R.string.design_review_library)
        compose.onNodeWithText(label(R.string.design_leave_uncertain)).assertExists()
        compose.onNodeWithText(label(R.string.design_discard)).performClick()
        click(R.string.design_start)
        assertTrue(catalog)
        assertFalse(vm.resumable(Designs.owner))
    }
}
