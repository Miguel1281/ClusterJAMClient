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
import com.clusterjam.mobile.features.orders.domain.OrdersFailure
import com.clusterjam.mobile.features.orders.domain.OrdersFailureReason
import com.clusterjam.mobile.features.personalization.domain.*
import com.clusterjam.mobile.features.personalization.presentation.*
import com.clusterjam.mobile.testutils.FakeAuthRepository
import kotlinx.coroutines.CompletableDeferred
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
        onAddToCart: (suspend (String, String, Int) -> Result<Unit>)? = null,
        onOpenCart: (() -> Unit)? = null,
        onPayNow: (suspend (String, String, Int) -> Result<Unit>)? = null,
        onOpenCheckout: (() -> Unit)? = null,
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
                    PersonalizationRoute(
                        vm,
                        loader,
                        back,
                        catalog,
                        photo,
                        onAddToCart = onAddToCart,
                        onOpenCart = onOpenCart,
                        onPayNow = onPayNow,
                        onOpenCheckout = onOpenCheckout,
                    )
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
        compose.waitForIdle()
        assertTrue(back)
        assertFalse(vm.resumable(Designs.owner))
    }

    @Test
    fun libraryNavigationLoadsAutomaticEstimateAndConnectsSaveAndPhotoActions() {
        val repo = DesignRepositoryFake()
        val vm = model(repo)
        vm.openLibrary()
        var picked = false
        var back = false
        show(vm, back = { back = true }, photo = { picked = true })
        compose.onNodeWithTag("designCard").performClick()
        compose.onNodeWithTag("saveDesign").assertIsNotEnabled()
        compose.runOnIdle { assertNotNull(vm.uiState.value.analysis) }
        compose.onNodeWithText(label(R.string.design_analyze)).assertDoesNotExist()
        compose.onNodeWithText(label(R.string.design_copy)).assertDoesNotExist()
        click(R.string.design_upload)
        assertTrue(picked)
        click(R.string.design_remove)
        compose.onNodeWithTag("saveDesign").performClick()
        compose.runOnIdle {
            assertEquals(1, repo.writes)
            assertFalse(vm.uiState.value.dirty)
        }
        compose.onNodeWithTag("designBack").performClick()
        compose.onNodeWithTag("designCard").assertExists()
        assertFalse(back)
        compose.onNodeWithTag("designBack").performClick()
        assertTrue(back)
    }

    @Test
    fun uncertainWriteWarnsBeforeReviewingLibraryAndCatalogNavigationClosesSession() {
        val repo = DesignRepositoryFake()
        val vm = model(repo)
        vm.openLibrary()
        var catalog = false
        show(vm, catalog = { catalog = true })
        compose.onNodeWithTag("designCard").performClick()
        compose.runOnIdle {
            vm.choosePrint(Designs.print)
            repo.write = {
                Result.failure(PersonalizationFailure(PersonalizationFailureReason.NETWORK))
            }
        }
        compose.onNodeWithTag("saveDesign").performClick()
        compose.onNodeWithTag("designBack").performClick()
        compose.onNodeWithText(label(R.string.design_leave_uncertain)).assertExists()
        compose.onNodeWithText(label(R.string.design_discard)).performClick()
        click(R.string.design_start)
        assertTrue(catalog)
        assertFalse(vm.resumable(Designs.owner))
    }

    @Test
    fun addToCartMapsOrderErrorsAndNavigatesToCartOnSuccessOrOpenCart() {
        val repo = DesignRepositoryFake()
        val vm = model(repo)
        vm.openLibrary()
        var nextResult: Result<Unit> = Result.failure(OrdersFailure(OrdersFailureReason.CONFLICT))
        var openedCart = 0
        show(
            vm,
            onAddToCart = { _, _, _ -> nextResult },
            onOpenCart = { openedCart++ },
        )
        compose.onNodeWithTag("designCard").performClick()
        compose.waitForIdle()
        compose.waitForIdle()

        compose.onNodeWithTag("addDesignToCart").performClick()
        compose.waitForIdle()
        compose.onNodeWithText(label(R.string.design_cart_duplicate)).assertExists()

        nextResult = Result.failure(OrdersFailure(OrdersFailureReason.DESIGN_NOT_READY))
        compose.onNodeWithTag("addDesignToCart").performClick()
        compose.waitForIdle()
        compose.onNodeWithText(label(R.string.design_cart_not_ready)).assertExists()

        nextResult = Result.failure(OrdersFailure(OrdersFailureReason.NETWORK))
        compose.onNodeWithTag("addDesignToCart").performClick()
        compose.waitForIdle()
        compose.onNodeWithText(label(R.string.orders_error_network)).assertExists()

        nextResult = Result.failure(OrdersFailure(OrdersFailureReason.UNAVAILABLE))
        compose.onNodeWithTag("addDesignToCart").performClick()
        compose.waitForIdle()
        compose.onNodeWithText(label(R.string.orders_error_unavailable)).assertExists()

        nextResult = Result.success(Unit)
        compose.onNodeWithTag("addDesignToCart").performClick()
        compose.waitForIdle()
        assertEquals(1, openedCart)

        // Open library again, trigger duplicate feedback, and verify direct "Ir al carrito" action
        vm.openLibrary()
        compose.waitForIdle()
        compose.onNodeWithTag("designCard").performClick()
        compose.waitForIdle()
        compose.waitForIdle()
        nextResult = Result.failure(OrdersFailure(OrdersFailureReason.CONFLICT))
        compose.onNodeWithTag("addDesignToCart").performClick()
        compose.waitForIdle()
        compose.onNodeWithText(label(R.string.design_go_to_cart)).performClick()
        assertEquals(2, openedCart)
    }

    @Test
    fun payNowSubmitsAnIndependentPurchaseSnapshotOnceAndOpensCheckoutAfterSuccess() {
        val repo = DesignRepositoryFake()
        val vm = model(repo)
        vm.openLibrary()
        val pending = CompletableDeferred<Result<Unit>>()
        var submitted = 0
        var opened = 0
        show(
            vm,
            onAddToCart = { _, _, _ ->
                fail("Wrong action")
                Result.success(Unit)
            },
            onPayNow = { variant, design, quantity ->
                assertEquals(Designs.variant, variant)
                assertEquals(Designs.fileId, design)
                assertEquals(1, quantity)
                submitted++
                pending.await()
            },
            onOpenCheckout = { opened++ },
        )
        compose.onNodeWithTag("designCard").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("payForDesign").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("payForDesign").assertIsNotEnabled()
        compose.onNodeWithTag("addDesignToCart").assertIsNotEnabled()
        assertEquals(1, submitted)
        assertEquals(0, opened)
        compose.runOnIdle { pending.complete(Result.success(Unit)) }
        compose.waitForIdle()
        assertEquals(1, opened)
        assertFalse(vm.resumable(Designs.owner))
    }

    @Test
    fun payingWithoutSavingRegistersAPurchaseAndDoesNotSubmitWhenRegistrationFails() {
        val repo = DesignRepositoryFake()
        val success = repo.purchaseWrite
        repo.purchaseWrite = {
            Result.failure(PersonalizationFailure(PersonalizationFailureReason.NETWORK))
        }
        val vm = model(repo)
        vm.beginNew(Designs.product, Designs.variant, 1)
        var submitted = 0
        var opened = 0
        show(
            vm,
            onAddToCart = { _, _, _ -> Result.success(Unit) },
            onPayNow = { variant, design, _ ->
                assertEquals(Designs.variant, variant)
                assertEquals(Designs.fileId, design)
                submitted++
                Result.success(Unit)
            },
            onOpenCheckout = { opened++ },
        )
        compose.waitForIdle()
        compose.runOnIdle { vm.choosePrint(Designs.print) }
        compose.onNodeWithTag("payForDesign").performClick()
        compose.waitForIdle()
        assertEquals(0, submitted)
        assertEquals(0, opened)
        assertEquals(0, repo.writes)
        compose.runOnIdle { repo.purchaseWrite = success }
        compose.onNodeWithTag("payForDesign").performClick()
        compose.waitForIdle()
        assertEquals(1, submitted)
        assertEquals(1, opened)
        assertEquals(0, repo.writes)
        assertEquals(2, repo.purchaseWrites)
    }

    @Test
    fun fixedTemplateStepsNavigateBetweenChooserEditorAndReviewWithBackButton() {
        val repo = DesignRepositoryFake()
        val opt1 =
            Designs.template.copy(
                id = Designs.templateId,
                presetCode = "template-1",
                presetName = "Plantilla 1",
            )
        val opt2 =
            opt1.copy(
                id = Designs.fileId,
                number = 2,
                presetCode = "template-2",
                presetName = "Plantilla 2",
            )
        repo.readTemplateOptions = { _, _ -> Result.success(listOf(opt1, opt2)) }
        val vm = model(repo)
        vm.beginNew(Designs.product, Designs.variant, 1)
        var exited = false
        show(vm, back = { exited = true })
        compose.onNodeWithTag("templateOption_template-2").performClick()
        compose.onNodeWithTag("confirmTemplateChoice").performClick()
        compose.runOnIdle { assertEquals(EditorStep.EDIT, vm.uiState.value.step) }
        compose.runOnIdle { vm.choosePrint(Designs.print) }
        compose.onNodeWithTag("reviewDesign").performClick()
        compose.runOnIdle { assertEquals(EditorStep.REVIEW, vm.uiState.value.step) }
        // Back from REVIEW returns directly to EDIT without discarding edits
        compose.onNodeWithTag("designBack").performClick()
        compose.runOnIdle { assertEquals(EditorStep.EDIT, vm.uiState.value.step) }
        // Discard edits and return to CHOOSE_TEMPLATE, then back exits route
        compose.onNodeWithTag("designBack").performClick()
        compose.onNodeWithText(label(R.string.design_discard)).performClick()
        compose.runOnIdle { assertEquals(EditorStep.CHOOSE_TEMPLATE, vm.uiState.value.step) }
        compose.onNodeWithTag("designBack").performClick()
        assertTrue(exited)
    }
}
