package com.clusterjam.mobile.features.personalization

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.clusterjam.mobile.R
import com.clusterjam.mobile.core.ui.theme.ClusterJAMClientTheme
import com.clusterjam.mobile.features.personalization.domain.*
import com.clusterjam.mobile.features.personalization.presentation.*
import com.clusterjam.mobile.testutils.pullToRefresh
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "es-rMX-w412dp-h915dp")
class PersonalizationScreenJvmTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val medium = Designs.small.copy(id = Designs.owner, label = "MEDIUM", widthMm = 150.0)
    private val large = Designs.small.copy(id = Designs.product, label = "LARGE", widthMm = 180.0)
    private val template =
        Designs.template.copy(
            zones =
                listOf(
                    Designs.zone.copy(sizes = listOf(Designs.small, medium, large)),
                    Designs.back,
                ),
        )
    private val editor =
        PersonalizationUiState(
            editor = true,
            template = template,
            selectedZoneId = Designs.zoneId,
            selections = listOf(Designs.selection),
            imageGeometries = mapOf(Designs.printVersion to ImageGeometry(1000, 1000)),
            prints = listOf(Designs.print),
            dirty = true,
        )

    private fun label(id: Int) = compose.activity.getString(id)

    private fun show(
        state: () -> PersonalizationUiState,
        actions: DesignActions = DesignActions(),
        images: DesignImages = DesignImages(),
    ) {
        compose.setContent {
            ClusterJAMClientTheme {
                Surface(Modifier.fillMaxSize()) { PersonalizationScreen(state(), actions, images) }
            }
        }
    }

    private fun scroll(text: String) {
        compose.onAllNodes(hasScrollToNodeAction())[0].performScrollToNode(hasText(text))
    }

    private fun click(id: Int) {
        val text = label(id)
        scroll(text)
        compose.onNodeWithText(text).performClick()
    }

    @Test
    fun emptyLibraryOffersCatalogAndBackNavigation() {
        var catalog = false
        var back = false
        show(
            { PersonalizationUiState() },
            DesignActions(catalog = { catalog = true }, back = { back = true }),
        )
        compose.onNodeWithText(label(R.string.design_empty)).assertIsDisplayed()
        click(R.string.design_start)
        compose.onNodeWithTag("designBack").performClick()
        assertTrue(catalog)
        assertTrue(back)
    }

    @Test
    fun libraryOpensDraftAndFrozenCardsAndLoadsAnotherPage() {
        var opened: String? = null
        var more = false
        val draft = Designs.design.copy(frontPreviewId = Designs.fileId)
        show(
            {
                PersonalizationUiState(
                    designs =
                        listOf(
                            draft,
                            draft.copy(
                                id = Designs.owner,
                                status = DesignStatus.CONGELADO,
                                frontPreviewId = null,
                            ),
                        ),
                    designsCursor = "next",
                )
            },
            DesignActions(open = { opened = it }, moreDesigns = { more = true }),
        )
        compose.onAllNodesWithTag("designCard")[0].performClick()
        assertEquals(Designs.designId, opened)
        scroll(label(R.string.design_frozen_badge))
        compose.onAllNodesWithTag("designCard").onLast().performClick()
        assertEquals(Designs.owner, opened)
        click(R.string.design_more)
        assertTrue(more)
    }

    @Test
    fun loadingAndMissingTemplateDoNotOfferAnEnabledSave() {
        var state by mutableStateOf(PersonalizationUiState(loading = true))
        show({ state })
        compose.onNodeWithText(label(R.string.design_loading)).assertIsDisplayed()
        compose.runOnIdle {
            state =
                PersonalizationUiState(
                    editor = true,
                    error = PersonalizationFailureReason.NOT_FOUND,
                )
        }
        compose.onNodeWithTag("saveDesign").assertIsNotEnabled()
        compose.onNodeWithText(label(R.string.design_error_template)).assertExists()
    }

    @Test
    fun editorAdjustsVisualSizePresetsUploadsRemovesAndSaves() {
        var preset: TransformSizePreset? = null
        var rotated = 0.0
        var centered = false
        var uploaded = false
        var removed = false
        var saved = false
        var print = ""
        var more = false
        show(
            { editor.copy(printsCursor = "next") },
            DesignActions(
                sizePreset = { preset = it },
                rotateBy = { rotated = it },
                center = { centered = true },
                upload = { uploaded = true },
                remove = { removed = true },
                save = { saved = true },
                print = { print = it.id },
                morePrints = { more = true },
            ),
        )
        click(R.string.design_medium)
        assertEquals(TransformSizePreset.MEDIUM, preset)
        click(R.string.design_large)
        assertEquals(TransformSizePreset.LARGE, preset)
        click(R.string.design_small)
        assertEquals(TransformSizePreset.SMALL, preset)
        click(R.string.design_rotate)
        assertEquals(15.0, rotated, 0.001)
        click(R.string.design_center)
        assertTrue(centered)
        click(R.string.design_remove)
        assertTrue(removed)
        click(R.string.design_upload)
        assertTrue(uploaded)
        scroll(Designs.print.name)
        compose.onNodeWithText(Designs.print.name).performClick()
        assertEquals(Designs.printId, print)
        click(R.string.design_more_prints)
        assertTrue(more)
        compose.onNodeWithTag("saveDesign").assertIsEnabled().performClick()
        assertTrue(saved)
    }

    @Test
    fun sideZoneAndMoveControlsSendOnlyAllowedIdentities() {
        var state by mutableStateOf(editor)
        var moved: Pair<String, String>? = null
        show(
            { state },
            DesignActions(
                side = {
                    state =
                        state.copy(
                            side = it,
                            selectedZoneId =
                                if (it == DesignSide.BACK) Designs.secondZone else Designs.zoneId,
                        )
                },
                zone = { state = state.copy(selectedZoneId = it) },
                move = { from, to -> moved = from to to },
            ),
        )
        click(R.string.design_back_side)
        assertEquals(DesignSide.BACK, state.side)
        compose.onNodeWithTag("designEditorList").performScrollToNode(hasText("1 · ESPALDA"))
        compose.onNodeWithText("1 · ESPALDA").performClick()
        assertEquals(Designs.secondZone, state.selectedZoneId)
        click(R.string.design_front)
        click(R.string.design_move)
        compose.onNodeWithText("Espalda · ESPALDA").performClick()
        assertEquals(Designs.zoneId to Designs.secondZone, moved)
    }

    @Test
    fun templateChooserAndReviewStepDisplayFixedOptionsAndSummary() {
        var chosen = ""
        var entered = false
        var backToEdit = false
        val opt1 =
            template.copy(
                id = Designs.templateId,
                presetCode = "template-1",
                presetName = "Plantilla 1",
            )
        val opt2 =
            template.copy(
                id = Designs.fileId,
                number = 2,
                presetCode = "template-2",
                presetName = "Plantilla 2",
            )
        var state by
            mutableStateOf(
                editor.copy(
                    step = EditorStep.CHOOSE_TEMPLATE,
                    template = opt1,
                    templateOptions = listOf(opt1, opt2),
                    selections = emptyList(),
                ),
            )
        show(
            { state },
            DesignActions(
                template = { chosen = it },
                enterEditor = { entered = true },
                backFromReview = { backToEdit = true },
            ),
        )
        compose.onNodeWithTag("templateOption_template-2").performClick()
        assertEquals(Designs.fileId, chosen)
        compose.onNodeWithTag("confirmTemplateChoice").performClick()
        assertTrue(entered)

        compose.runOnIdle {
            state =
                editor.copy(
                    step = EditorStep.REVIEW,
                    template = opt1,
                    templateOptions = listOf(opt1, opt2),
                )
        }
        compose.onNodeWithText(label(R.string.design_review_ready_badge)).assertExists()
        compose.onNodeWithText(label(R.string.design_review_continue_editing)).performClick()
        assertTrue(backToEdit)
    }

    @Test
    fun previewsCanBeRefreshedViewedOnBothSidesAndClosed() {
        var refresh = false
        var state by mutableStateOf(editor.copy(saved = Designs.design, dirty = false))
        show({ state }, DesignActions(previews = { refresh = true }))
        click(R.string.design_check_preview)
        assertTrue(refresh)
        compose.runOnIdle {
            state =
                state.copy(
                    previews =
                        DesignPreviews(Designs.designId, 1, true, Designs.fileId, Designs.owner),
                )
        }
        click(R.string.design_view_preview)
        compose.onNodeWithText(label(R.string.design_preview)).assertExists()
        compose.onAllNodesWithText(label(R.string.design_back_side)).onLast().performClick()
        compose.onAllNodesWithText(label(R.string.design_front)).onLast().performClick()
        compose.onNodeWithText(label(R.string.design_close)).performClick()
        compose.onNodeWithText(label(R.string.design_close)).assertDoesNotExist()
    }

    @Test
    fun analysisIsAutomaticWithRetryAndDraftsRemainEditableWithoutCopying() {
        var state by mutableStateOf(editor.copy(saved = Designs.design, dirty = false))
        show(
            { state },
            DesignActions(
                analyze = {
                    state =
                        state.copy(
                            analysis =
                                DesignAnalysis(Designs.designId, 1, 1000, listOf("INSUFFICIENT")),
                        )
                },
            ),
        )
        click(R.string.design_analyze)
        compose.onNodeWithText(label(R.string.design_analyze)).assertDoesNotExist()
        compose.onNodeWithText(label(R.string.design_copy)).assertDoesNotExist()
        scroll(label(R.string.design_estimate_hint))
        compose.onNodeWithText(label(R.string.design_estimate_hint)).assertIsDisplayed()
        compose.onNodeWithText(label(R.string.design_resolution_warning)).assertIsDisplayed()
    }

    @Test
    fun frozenBusyAndUncertainStatesPreventEditsAndOfferRecovery() {
        var state by
            mutableStateOf(
                editor.copy(
                    saved = Designs.design.copy(status = DesignStatus.CONGELADO),
                    dirty = false,
                ),
            )
        var copied = false
        var reviewed = false
        show({ state }, DesignActions(copy = { copied = true }, back = { reviewed = true }))
        compose.onNodeWithTag("saveDesign").assertDoesNotExist()
        compose.onNodeWithText(label(R.string.design_frozen_badge)).assertExists()
        click(R.string.design_copy)
        assertTrue(copied)
        compose.runOnIdle { state = editor.copy(busy = true, uploading = true) }
        compose.onNodeWithTag("saveDesign").assertIsNotEnabled()
        scroll(label(R.string.design_uploading))
        compose.onNodeWithText(label(R.string.design_uploading)).assertIsNotEnabled()
        compose.runOnIdle {
            state = editor.copy(uncertain = true, notice = PersonalizationNotice.UNCERTAIN)
        }
        compose.onNodeWithTag("designBack").performClick()
        assertTrue(reviewed)
        compose.onNodeWithTag("saveDesign").assertIsNotEnabled()
    }

    @Test
    fun failuresAndNoticesExposeSafeRecoveryWithoutServerDetails() {
        var state by
            mutableStateOf(PersonalizationUiState(error = PersonalizationFailureReason.NETWORK))
        var retries = 0
        show({ state }, DesignActions(reload = { retries++ }))
        val messages =
            mapOf(
                PersonalizationFailureReason.NETWORK to R.string.design_error_network,
                PersonalizationFailureReason.SESSION to R.string.design_error_session,
                PersonalizationFailureReason.NOT_FOUND to R.string.design_error_not_found,
                PersonalizationFailureReason.INVALID_IMAGE to R.string.design_error_image,
                PersonalizationFailureReason.INVALID_TRANSFORM to
                    R.string.design_error_invalid_transform,
                PersonalizationFailureReason.IMAGE_OUTSIDE_ZONE to
                    R.string.design_error_outside_zone,
                PersonalizationFailureReason.IMAGE_ASPECT_RATIO_MISMATCH to
                    R.string.design_error_aspect_ratio,
                PersonalizationFailureReason.INCOMPATIBLE to R.string.design_error_incompatible,
                PersonalizationFailureReason.FROZEN to R.string.design_frozen_hint,
                PersonalizationFailureReason.UNAVAILABLE to R.string.design_error_unavailable,
                PersonalizationFailureReason.INVALID_RESPONSE to R.string.design_error_unavailable,
            )
        for ((reason, message) in messages) {
            compose.runOnIdle { state = PersonalizationUiState(error = reason) }
            compose.onNodeWithText(label(message)).assertExists()
            compose.pullToRefresh()
        }
        assertEquals(messages.size, retries)
        compose.runOnIdle {
            state = editor.copy(error = PersonalizationFailureReason.CONFLICT, conflict = true)
        }
        compose.pullToRefresh()
        assertEquals(messages.size + 1, retries)
        for ((notice, message) in
            mapOf(
                PersonalizationNotice.SAVED to R.string.design_saved,
                PersonalizationNotice.COPIED to R.string.design_copied,
                PersonalizationNotice.OCCUPIED_ZONE to R.string.design_occupied,
                PersonalizationNotice.PREVIEW_PENDING to R.string.design_preview_pending,
            )) {
            compose.runOnIdle { state = PersonalizationUiState(notice = notice) }
            compose.onNodeWithText(label(message)).assertExists()
        }
    }

    @Test
    fun missingBackZonesAndPendingPreviewsRemainUnderstandable() {
        var state by
            mutableStateOf(
                editor.copy(
                    side = DesignSide.BACK,
                    selectedZoneId = null,
                    template = template.copy(zones = listOf(Designs.zone)),
                    selections = emptyList(),
                    prints = emptyList(),
                    saved = Designs.design,
                    dirty = false,
                    previewChecking = true,
                ),
            )
        show({ state })
        scroll(label(R.string.design_no_zones))
        compose.onNodeWithText(label(R.string.design_no_zones)).assertExists()
        scroll(label(R.string.design_no_prints))
        compose.onNodeWithText(label(R.string.design_no_prints)).assertExists()
        scroll(label(R.string.design_preview_generating))
        compose.onNodeWithText(label(R.string.design_preview_generating)).assertExists()
        compose.runOnIdle { state = state.copy(dirty = true, previewChecking = false) }
        scroll(label(R.string.design_save_preview))
        compose.onNodeWithText(label(R.string.design_save_preview)).assertExists()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun boardSupportsLongPressDragOnlyBetweenTemplateZones() {
        val target =
            Designs.back.copy(
                side = DesignSide.FRONT,
                x = 150.0,
                y = 460.0,
                height = 170.0,
                sizes = listOf(Designs.small.copy(id = Designs.secondSize)),
            )
        var moved: Pair<String, String>? = null
        var selected = ""
        var state by
            mutableStateOf(
                editor.copy(template = template.copy(zones = listOf(Designs.zone, target))),
            )
        compose.setContent {
            ClusterJAMClientTheme {
                DesignBoard(
                    state,
                    null,
                    { Result.failure(IllegalStateException()) },
                    { selected = it },
                    { from, to -> moved = from to to },
                )
            }
        }
        compose.onNodeWithTag("designBoard").performTouchInput {
            click(Offset(width * .5f, height * .45f))
        }
        assertEquals(Designs.zoneId, selected)
        compose.onNodeWithTag("designBoard").performTouchInput {
            down(Offset(width * .5f, height * .45f))
            advanceEventTime(800)
            moveTo(Offset(width * .5f, height * .80f), 200)
            up()
        }
        assertEquals(Designs.zoneId to target.id, moved)
        // Dragging from an empty zone or when read-only does not emit a move.
        moved = null
        compose.onNodeWithTag("designBoard").performTouchInput {
            down(Offset(width * .5f, height * .80f))
            advanceEventTime(800)
            moveTo(Offset(width * .5f, height * .45f), 200)
            up()
        }
        assertNull(moved)
        compose.runOnIdle { state = state.copy(busy = true) }
        compose.onNodeWithTag("designBoard").performTouchInput {
            down(Offset(width * .5f, height * .45f))
            advanceEventTime(800)
            moveTo(Offset(width * .5f, height * .80f), 200)
            up()
        }
        assertNull(moved)
    }

    @Test
    fun boardGesturesCommitPanResizeAndRotationWithinZoneLimits() {
        val lowerZone =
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
        val initialTransform =
            ImageTransform(
                java.math.BigDecimal("250.000"),
                java.math.BigDecimal("430.000"),
                java.math.BigDecimal("120.000"),
                java.math.BigDecimal("120.000"),
                java.math.BigDecimal("0.000"),
            )
        val committed = mutableListOf<ImageTransform>()
        val boardState =
            PersonalizationUiState(
                editor = true,
                template =
                    Designs.template.copy(
                        front = Dimensions(500.0, 700.0),
                        back = Dimensions(500.0, 700.0),
                        zones = listOf(lowerZone),
                    ),
                selectedZoneId = lowerZone.id,
                selections = listOf(Designs.selection.copy(transform = initialTransform)),
                imageGeometries = mapOf(Designs.printVersion to ImageGeometry(1000, 1000)),
                dirty = true,
            )
        compose.setContent {
            ClusterJAMClientTheme {
                DesignBoard(
                    state = boardState,
                    imageLoader = null,
                    resolve = { Result.failure(IllegalStateException()) },
                    onZone = {},
                    onMove = { _, _ -> },
                    onTransformCommit = { committed.add(it) },
                )
            }
        }
        // 1. Immediate drag pans image inside zone
        compose.onNodeWithTag("designBoard").performTouchInput {
            swipe(
                start = Offset(width * 0.5f, height * 0.614f),
                end = Offset(width * 0.65f, height * 0.65f),
                durationMillis = 120,
            )
        }
        assertTrue(committed.isNotEmpty())
        assertTrue(
            ImageTransformGeometry.fitsInZone(committed.last(), lowerZone, lowerZone.defaultSize),
        )

        // 2. Corner resize handle scales proportionally within zone
        val beforeResize = committed.size
        compose.onNodeWithTag("resizeHandle_BottomEnd").performTouchInput {
            swipe(start = center, end = center + Offset(24f, 24f), durationMillis = 120)
        }
        assertTrue(committed.size > beforeResize)
        assertTrue(
            ImageTransformGeometry.fitsInZone(committed.last(), lowerZone, lowerZone.defaultSize),
        )

        // 3. Rotation handle rotates around center within zone
        val beforeRotate = committed.size
        compose.onNodeWithTag("rotateHandle").performTouchInput {
            swipe(start = center, end = center + Offset(28f, 12f), durationMillis = 120)
        }
        assertTrue(committed.size > beforeRotate)
        assertTrue(
            ImageTransformGeometry.fitsInZone(committed.last(), lowerZone, lowerZone.defaultSize),
        )
    }

    @Test
    fun editorFineControlsTemplateSwitchDialogZoneNamesAndReviewSurchargeWork() {
        var scaled = 0.0
        var nudged: Pair<Double, Double>? = null
        var switched = ""
        var confirmed = false
        var canceled = false
        var reviewed = false
        val allZones =
            listOf(
                PrintZone(
                    "10000000-0000-4000-8000-000000000001",
                    "front-upper-left",
                    DesignSide.FRONT,
                    90.0,
                    150.0,
                    100.0,
                    100.0,
                    listOf(ZoneSize(Designs.sizeId, "LARGE", 100.0, 100.0, 1000L)),
                ),
                PrintZone(
                    "10000000-0000-4000-8000-000000000002",
                    "front-upper-center",
                    DesignSide.FRONT,
                    200.0,
                    150.0,
                    100.0,
                    100.0,
                    listOf(ZoneSize(Designs.sizeId, "LARGE", 100.0, 100.0, 1000L)),
                ),
                PrintZone(
                    "10000000-0000-4000-8000-000000000003",
                    "front-upper-right",
                    DesignSide.FRONT,
                    310.0,
                    150.0,
                    100.0,
                    100.0,
                    listOf(ZoneSize(Designs.sizeId, "LARGE", 100.0, 100.0, 1000L)),
                ),
                PrintZone(
                    "10000000-0000-4000-8000-000000000004",
                    "front-upper",
                    DesignSide.FRONT,
                    100.0,
                    150.0,
                    300.0,
                    150.0,
                    listOf(ZoneSize(Designs.sizeId, "LARGE", 300.0, 150.0, 2500L)),
                ),
                PrintZone(
                    Designs.zoneId,
                    "front-lower",
                    DesignSide.FRONT,
                    100.0,
                    280.0,
                    300.0,
                    300.0,
                    listOf(ZoneSize(Designs.sizeId, "LARGE", 300.0, 300.0, 8000L)),
                ),
                PrintZone(
                    "10000000-0000-4000-8000-000000000005",
                    "back-upper",
                    DesignSide.BACK,
                    75.0,
                    100.0,
                    350.0,
                    150.0,
                    listOf(ZoneSize(Designs.secondSize, "LARGE", 350.0, 150.0, 2500L)),
                ),
                PrintZone(
                    "10000000-0000-4000-8000-000000000006",
                    "back-lower",
                    DesignSide.BACK,
                    75.0,
                    280.0,
                    350.0,
                    300.0,
                    listOf(ZoneSize(Designs.secondSize, "LARGE", 350.0, 300.0, 8000L)),
                ),
                PrintZone(
                    Designs.secondZone,
                    "back-large",
                    DesignSide.BACK,
                    75.0,
                    100.0,
                    350.0,
                    400.0,
                    listOf(ZoneSize(Designs.secondSize, "LARGE", 350.0, 400.0, 10000L)),
                ),
            )
        val opt1 =
            Designs.template.copy(
                id = Designs.templateId,
                presetCode = "template-1",
                presetName = "Plantilla 1",
                front = Dimensions(500.0, 700.0),
                back = Dimensions(500.0, 700.0),
                zones = allZones,
            )
        val opt2 =
            opt1.copy(
                id = Designs.fileId,
                number = 2,
                presetCode = "template-2",
                presetName = "Plantilla 2",
            )
        val selFront =
            DesignSelection(
                zoneId = Designs.zoneId,
                zoneSizeId = Designs.sizeId,
                printVersionId = Designs.printVersion,
                transform =
                    ImageTransform(
                        java.math.BigDecimal("250.000"),
                        java.math.BigDecimal("430.000"),
                        java.math.BigDecimal("120.000"),
                        java.math.BigDecimal("120.000"),
                        java.math.BigDecimal("12.000"),
                    ),
            )
        val selBack =
            DesignSelection(
                zoneId = Designs.secondZone,
                zoneSizeId = Designs.secondSize,
                printVersionId = Designs.printVersion,
            )
        var state by
            mutableStateOf(
                PersonalizationUiState(
                    editor = true,
                    step = EditorStep.EDIT,
                    template = opt1,
                    templateOptions = listOf(opt1, opt2),
                    selectedZoneId = Designs.zoneId,
                    selections = listOf(selFront, selBack),
                    imageGeometries = mapOf(Designs.printVersion to ImageGeometry(1000, 1000)),
                    prints = listOf(Designs.print),
                    dirty = true,
                    notice = PersonalizationNotice.ROTATION_BLOCKED,
                ),
            )
        show(
            { state },
            DesignActions(
                template = { switched = it },
                confirmTemplateSwitch = { confirmed = true },
                cancelTemplateSwitch = { canceled = true },
                openReview = { reviewed = true },
                scaleBy = { scaled = it },
                moveBy = { dx, dy -> nudged = dx to dy },
            ),
        )
        compose.onNodeWithTag("switchTemplate_2").performClick()
        assertEquals(Designs.fileId, switched)
        compose.onNodeWithText(label(R.string.design_rotation_blocked)).assertExists()
        compose
            .onNodeWithContentDescription(label(R.string.design_zoom_out))
            .performScrollTo()
            .performClick()
        assertEquals(0.9, scaled, 0.001)
        compose
            .onNodeWithContentDescription(label(R.string.design_zoom_in))
            .performScrollTo()
            .performClick()
        assertEquals(1.1, scaled, 0.001)
        compose
            .onNodeWithContentDescription(label(R.string.design_nudge_up))
            .performScrollTo()
            .performClick()
        assertEquals(0.0 to -5.0, nudged)
        compose
            .onNodeWithContentDescription(label(R.string.design_nudge_right))
            .performScrollTo()
            .performClick()
        assertEquals(5.0 to 0.0, nudged)
        compose.onNodeWithTag("reviewDesign").performClick()
        assertTrue(reviewed)

        // Show template switch confirmation dialog
        compose.runOnIdle { state = state.copy(pendingTemplateSwitchId = Designs.fileId) }
        compose.onNodeWithText(label(R.string.design_switch_template_confirm)).performClick()
        assertTrue(confirmed)
        compose.onNodeWithText(label(R.string.design_keep_editing)).performClick()
        assertTrue(canceled)

        // Review step with both sides & surcharge summary
        compose.runOnIdle {
            state = state.copy(pendingTemplateSwitchId = null, step = EditorStep.REVIEW)
        }
        compose.onNodeWithText(label(R.string.design_review_zone_surcharge)).assertExists()
        compose.onNodeWithText(label(R.string.design_review_separate_charges)).assertExists()
        compose.onNodeWithText(label(R.string.design_review_admin_note)).assertExists()
    }
}
