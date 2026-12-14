package com.clusterjam.mobile.features.personalization.presentation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import com.clusterjam.mobile.R
import com.clusterjam.mobile.core.ui.components.BackNavigationButton
import com.clusterjam.mobile.core.ui.components.FeedbackTone
import com.clusterjam.mobile.core.ui.components.RefreshableContent
import com.clusterjam.mobile.core.ui.components.TransientFeedback
import com.clusterjam.mobile.core.ui.theme.JamColors
import com.clusterjam.mobile.features.catalog.domain.formatting.MxnPriceFormatter
import com.clusterjam.mobile.features.personalization.domain.*
import java.math.BigDecimal
import java.math.RoundingMode

class DesignActions(
    val back: () -> Unit = {},
    val catalog: () -> Unit = {},
    val reload: () -> Unit = {},
    val open: (String) -> Unit = {},
    val moreDesigns: () -> Unit = {},
    val template: (String) -> Unit = {},
    val confirmTemplateSwitch: () -> Unit = {},
    val cancelTemplateSwitch: () -> Unit = {},
    val enterEditor: () -> Unit = {},
    val openReview: () -> Unit = {},
    val backFromReview: () -> Unit = {},
    val moreTemplates: () -> Unit = {},
    val side: (DesignSide) -> Unit = {},
    val zone: (String) -> Unit = {},
    val move: (String, String) -> Unit = { _, _ -> },
    val size: (String) -> Unit = {},
    val sizePreset: (TransformSizePreset) -> Unit = {},
    val scaleBy: (Double) -> Unit = {},
    val moveBy: (Double, Double) -> Unit = { _, _ -> },
    val rotateBy: (Double) -> Unit = {},
    val center: () -> Unit = {},
    val transformCommit: (ImageTransform) -> Unit = {},
    val print: (PrintArtwork) -> Unit = {},
    val morePrints: () -> Unit = {},
    val upload: () -> Unit = {},
    val remove: () -> Unit = {},
    val save: () -> Unit = {},
    val copy: () -> Unit = {},
    val analyze: () -> Unit = {},
    val previews: () -> Unit = {},
    val addToCart: ((variantId: String, designId: String, quantity: Int) -> Unit)? = null,
    val openCart: (() -> Unit)? = null,
    val payNow: ((variantId: String, designId: String, quantity: Int) -> Unit)? = null,
)

class DesignImages(
    val loader: ImageLoader? = null,
    val artwork: suspend (DesignSelection) -> Result<SignedDesignImage> = {
        Result.failure(IllegalStateException())
    },
    val print: suspend (PrintArtwork) -> Result<SignedDesignImage> = {
        Result.failure(IllegalStateException())
    },
    val preview: suspend (String, DesignSide, String) -> Result<SignedDesignImage> = { _, _, _ ->
        Result.failure(IllegalStateException())
    },
)

@Composable
fun PersonalizationScreen(
    state: PersonalizationUiState,
    actions: DesignActions = DesignActions(),
    images: DesignImages = DesignImages(),
    cartAdding: Boolean = false,
    cartFeedbackRes: Int? = null,
    cartFeedbackIsError: Boolean = false,
) {
    if (!state.loading) {
        DesignFeedback(state)
        if (state.editor) {
            TransientFeedback(
                cartFeedbackRes?.let { stringResource(it) },
                tone = if (cartFeedbackIsError) FeedbackTone.Error else FeedbackTone.Success,
            )
        }
    }
    RefreshableContent(
        Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
        isRefreshing = state.loading,
        onRefresh = actions.reload,
        enabled =
            !state.busy &&
                !state.loading &&
                (!state.editor || (state.error != null && !state.uncertain)),
    ) {
        Column(Modifier.widthIn(max = 700.dp).fillMaxSize()) {
            val headerTitle =
                when {
                    !state.editor -> R.string.design_library
                    state.step == EditorStep.CHOOSE_TEMPLATE ->
                        R.string.design_choose_template_title
                    state.step == EditorStep.REVIEW -> R.string.design_review_title
                    else -> R.string.design_editor
                }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BackNavigationButton(actions.back, modifier = Modifier.testTag("designBack"))
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(headerTitle),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    if (state.editor && state.step != EditorStep.CHOOSE_TEMPLATE)
                        Text(
                            stringResource(
                                if (state.frozen) R.string.design_frozen_badge
                                else if (state.dirty) R.string.design_unsaved
                                else R.string.design_draft_badge,
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            if (state.loading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        CircularProgressIndicator()
                        Text(stringResource(R.string.design_loading))
                    }
                }
            } else if (!state.editor) {
                Library(state, actions, images)
            } else {
                when (state.step) {
                    EditorStep.CHOOSE_TEMPLATE -> TemplateChooser(state, actions)
                    EditorStep.EDIT ->
                        Editor(
                            state,
                            actions,
                            images,
                            cartAdding = cartAdding,
                            cartFeedbackRes = cartFeedbackRes,
                        )
                    EditorStep.REVIEW ->
                        ReviewDesign(
                            state,
                            actions,
                            images,
                            cartAdding = cartAdding,
                            cartFeedbackRes = cartFeedbackRes,
                        )
                }
            }
        }
    }
    if (state.pendingTemplateSwitchId != null) {
        AlertDialog(
            onDismissRequest = actions.cancelTemplateSwitch,
            title = { Text(stringResource(R.string.design_switch_template_title)) },
            text = { Text(stringResource(R.string.design_switch_template_body)) },
            confirmButton = {
                TextButton(onClick = actions.confirmTemplateSwitch) {
                    Text(stringResource(R.string.design_switch_template_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = actions.cancelTemplateSwitch) {
                    Text(stringResource(R.string.design_keep_editing))
                }
            },
        )
    }
}

@Composable
private fun Library(state: PersonalizationUiState, actions: DesignActions, images: DesignImages) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        item {
            Text(
                stringResource(R.string.design_library_heading),
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(6.dp))
            Muted(stringResource(R.string.design_library_intro))
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = actions.catalog,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                shape = RoundedCornerShape(14.dp),
            ) {
                Icon(painterResource(R.drawable.ic_tshirt), null, Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text(stringResource(R.string.design_start))
            }
        }
        if (state.designs.isEmpty() && state.error == null) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        Modifier.padding(28.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            stringResource(R.string.design_empty),
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Muted(stringResource(R.string.design_empty_body))
                    }
                }
            }
        }
        items(state.designs, key = { it.id }) { design ->
            Surface(
                onClick = { actions.open(design.id) },
                enabled = !state.busy,
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth().testTag("designCard"),
            ) {
                Row(
                    Modifier.padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(72.dp)
                            .background(
                                MaterialTheme.colorScheme.surfaceVariant,
                                RoundedCornerShape(14.dp),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        val preview = design.frontPreviewId
                        if (preview != null)
                            DesignImage(
                                "${design.id}:$preview",
                                stringResource(R.string.design_preview),
                                images.loader,
                                { images.preview(design.id, DesignSide.FRONT, preview) },
                                Modifier.fillMaxSize().padding(6.dp),
                            )
                        else
                            Icon(
                                painterResource(R.drawable.ic_tshirt),
                                null,
                                Modifier.size(30.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                    }
                    Column(
                        Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            stringResource(
                                R.string.design_number,
                                design.id.take(8).uppercase(),
                            ),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Muted(
                            stringResource(R.string.design_version, design.version),
                            small = true,
                        )
                        Text(
                            stringResource(
                                if (design.status == DesignStatus.CONGELADO)
                                    R.string.design_frozen_badge
                                else R.string.design_draft_badge,
                            ),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                    Icon(painterResource(R.drawable.ic_chevron), null, Modifier.size(18.dp))
                }
            }
        }
        if (state.designsCursor != null)
            item {
                TextButton(
                    onClick = actions.moreDesigns,
                    enabled = !state.busy,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.design_more))
                }
            }
        if (state.busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
    }
}

@Composable
private fun TemplateChooser(state: PersonalizationUiState, actions: DesignActions) {
    val options = state.templateOptions
    val selected = state.template
    Column(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.weight(1f).testTag("templateChooserList"),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Text(
                    stringResource(R.string.design_choose_template_title),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(4.dp))
                Muted(stringResource(R.string.design_choose_template_subtitle))
            }
            val rows = options.chunked(2)
            items(rows.size) { rowIndex ->
                val pair = rows[rowIndex]
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    pair.forEach { option ->
                        TemplateOptionCard(
                            template = option,
                            selected = option.id == selected?.id,
                            onClick = { actions.template(option.id) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        Surface(shadowElevation = 6.dp, color = MaterialTheme.colorScheme.surface) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (selected != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Box(
                            Modifier.padding(vertical = 8.dp, horizontal = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                stringResource(
                                    R.string.design_template_selected,
                                    selected.displayName(),
                                ),
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                }
                Button(
                    onClick = actions.enterEditor,
                    enabled = selected != null && !state.busy,
                    modifier =
                        Modifier.fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .testTag("confirmTemplateChoice"),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Text(stringResource(R.string.design_continue_personalize))
                }
            }
        }
    }
}

@Composable
private fun TemplateOptionCard(
    template: DesignTemplate,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val borderColor =
        if (selected) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.outlineVariant
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(if (selected) 2.dp else 1.dp, borderColor),
        color = MaterialTheme.colorScheme.surface,
        modifier = modifier.testTag("templateOption_${template.presetCode ?: template.id}"),
    ) {
        Column(
            Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    template.displayName(),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (selected) {
                    Surface(
                        color = MaterialTheme.colorScheme.primary,
                        shape = CircleShape,
                        modifier = Modifier.size(20.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                "✓",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                        }
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Column(
                    Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    TemplateMiniPreview(
                        template,
                        DesignSide.FRONT,
                        Modifier.height(74.dp).fillMaxWidth(),
                    )
                    Text(
                        stringResource(R.string.design_front),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Column(
                    Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    TemplateMiniPreview(
                        template,
                        DesignSide.BACK,
                        Modifier.height(74.dp).fillMaxWidth(),
                    )
                    Text(
                        stringResource(R.string.design_back_side),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            val frontSummary =
                summarizeSideZones(template.zones.filter { it.side == DesignSide.FRONT })
            val backSummary =
                summarizeSideZones(template.zones.filter { it.side == DesignSide.BACK })
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    "${stringResource(R.string.design_front)}: $frontSummary",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "${stringResource(R.string.design_back_side)}: $backSummary",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(Modifier.padding(vertical = 5.dp), contentAlignment = Alignment.Center) {
                    Text(
                        stringResource(R.string.design_zones_count, template.zones.size),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Editor(
    state: PersonalizationUiState,
    actions: DesignActions,
    images: DesignImages,
    cartAdding: Boolean = false,
    cartFeedbackRes: Int? = null,
) {
    var showPreview by remember(state.saved?.id) { mutableStateOf(false) }
    var cartQuantity by remember(state.saved?.id) { mutableIntStateOf(1) }
    if (
        !state.dirty &&
            !state.conflict &&
            !state.uncertain &&
            state.analysis?.resolutionStatuses?.any { it == "INSUFFICIENT" } == true
    ) {
        TransientFeedback(
            stringResource(R.string.design_resolution_warning),
            tone = FeedbackTone.Info,
        )
    }
    Column(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.weight(1f).testTag("designEditorList"),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (state.template != null) {
                // Top quick template switcher (1 | 2 | 3 | 4  |  Plantilla N)
                if (!state.frozen && state.templateOptions.size > 1) {
                    item {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            state.templateOptions.forEachIndexed { idx, option ->
                                val isCurrent = option.id == state.template.id
                                Surface(
                                    onClick = { actions.template(option.id) },
                                    enabled = state.editable,
                                    shape = CircleShape,
                                    color =
                                        if (isCurrent) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.surfaceVariant,
                                    modifier =
                                        Modifier.size(36.dp).testTag("switchTemplate_${idx + 1}"),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            "${idx + 1}",
                                            style = MaterialTheme.typography.labelLarge,
                                            color =
                                                if (isCurrent) MaterialTheme.colorScheme.onPrimary
                                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.width(4.dp))
                            Text(
                                state.template.displayName(),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                // Segmented Frente / Espalda + Interactive DesignBoard
                item {
                    Row(
                        Modifier.fillMaxWidth()
                            .background(
                                MaterialTheme.colorScheme.surfaceVariant,
                                RoundedCornerShape(50),
                            )
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        DesignSide.entries.forEach { side ->
                            val selected = state.side == side
                            Surface(
                                onClick = { actions.side(side) },
                                enabled = !state.busy,
                                shape = RoundedCornerShape(50),
                                color =
                                    if (selected) MaterialTheme.colorScheme.primary
                                    else Color.Transparent,
                                modifier = Modifier.weight(1f).heightIn(min = 40.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        sideLabel(side),
                                        style = MaterialTheme.typography.labelLarge,
                                        color =
                                            if (selected) MaterialTheme.colorScheme.onPrimary
                                            else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    DesignBoard(
                        state = state,
                        imageLoader = images.loader,
                        resolve = images.artwork,
                        onZone = actions.zone,
                        onMove = actions.move,
                        onTransformCommit = actions.transformCommit,
                    )
                    Spacer(Modifier.height(6.dp))
                    Muted(stringResource(R.string.design_schematic), small = true)
                }

                // Zone selector + Selected zone info & Transform controls
                if (!state.frozen) {
                    item {
                        val sideZones = state.template.zones.filter { it.side == state.side }
                        if (sideZones.isEmpty()) {
                            Muted(stringResource(R.string.design_no_zones))
                        } else {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                sideZones.forEachIndexed { index, zone ->
                                    val occupied = state.selections.any { it.zoneId == zone.id }
                                    FilterChip(
                                        selected = zone.id == state.selectedZoneId,
                                        onClick = { actions.zone(zone.id) },
                                        enabled = !state.busy,
                                        label = {
                                            Text(
                                                (if (occupied) "✓ " else "") +
                                                    "${index + 1} · ${zoneDisplayName(zone.code)}",
                                            )
                                        },
                                        modifier = Modifier.heightIn(min = 44.dp),
                                    )
                                }
                            }
                        }

                        state.selectedZone?.let { zone ->
                            Spacer(Modifier.height(10.dp))
                            ZoneInfoBanner(zone)

                            val app = state.selectedApplication
                            if (app != null) {
                                val transform = state.selectedTransform
                                val sizeObj =
                                    zone.sizes.find { it.id == app.zoneSizeId } ?: zone.defaultSize
                                Spacer(Modifier.height(10.dp))

                                if (state.editable && state.selectedGeometry == null) {
                                    Text(stringResource(R.string.design_geometry_unavailable))
                                    TextButton(onClick = actions.reload) {
                                        Text(stringResource(R.string.design_retry))
                                    }
                                }
                                if (
                                    transform != null &&
                                        (state.frozen || state.selectedGeometry != null)
                                ) {
                                    Text(
                                        stringResource(
                                            R.string.design_real_size_rotation,
                                            formatCm(transform.width),
                                            formatCm(transform.height),
                                            formatDegrees(transform.rotationDegrees),
                                        ),
                                        style = MaterialTheme.typography.labelLarge,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    Spacer(Modifier.height(8.dp))

                                    // Visual size presets (Chico / Mediano / Grande) - modifies
                                    // transform, not zoneSizeId
                                    val activePreset =
                                        ImageTransformGeometry.closestPreset(
                                            transform,
                                            zone,
                                            sizeObj,
                                            state.selectedGeometry,
                                        )
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        listOf(
                                                TransformSizePreset.SMALL to R.string.design_small,
                                                TransformSizePreset.MEDIUM to
                                                    R.string.design_medium,
                                                TransformSizePreset.LARGE to R.string.design_large,
                                            )
                                            .forEach { (preset, labelRes) ->
                                                val chosen = preset == activePreset
                                                FilterChip(
                                                    selected = chosen,
                                                    onClick = { actions.sizePreset(preset) },
                                                    enabled = state.editable,
                                                    label = { Text(stringResource(labelRes)) },
                                                    modifier =
                                                        Modifier.weight(1f).heightIn(min = 44.dp),
                                                )
                                            }
                                    }
                                    Spacer(Modifier.height(8.dp))

                                    // Fine adjustment controls: - | + | Girar | Centrar
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        val zoomOutLabel = stringResource(R.string.design_zoom_out)
                                        val zoomInLabel = stringResource(R.string.design_zoom_in)
                                        OutlinedButton(
                                            onClick = { actions.scaleBy(0.9) },
                                            enabled = state.editable,
                                            contentPadding = PaddingValues(horizontal = 8.dp),
                                            modifier =
                                                Modifier.heightIn(min = 44.dp).semantics {
                                                    contentDescription = zoomOutLabel
                                                },
                                            shape = RoundedCornerShape(12.dp),
                                        ) {
                                            Text("−", style = MaterialTheme.typography.titleMedium)
                                        }
                                        OutlinedButton(
                                            onClick = { actions.scaleBy(1.1) },
                                            enabled = state.editable,
                                            contentPadding = PaddingValues(horizontal = 8.dp),
                                            modifier =
                                                Modifier.heightIn(min = 44.dp).semantics {
                                                    contentDescription = zoomInLabel
                                                },
                                            shape = RoundedCornerShape(12.dp),
                                        ) {
                                            Text(
                                                "＋",
                                                style = MaterialTheme.typography.titleMedium,
                                            )
                                        }
                                        OutlinedButton(
                                            onClick = { actions.rotateBy(15.0) },
                                            enabled = state.editable,
                                            contentPadding = PaddingValues(horizontal = 10.dp),
                                            modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                                            shape = RoundedCornerShape(12.dp),
                                        ) {
                                            Text(
                                                stringResource(R.string.design_rotate),
                                                maxLines = 1,
                                            )
                                        }
                                        OutlinedButton(
                                            onClick = actions.center,
                                            enabled = state.editable,
                                            contentPadding = PaddingValues(horizontal = 10.dp),
                                            modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                                            shape = RoundedCornerShape(12.dp),
                                        ) {
                                            Text(
                                                stringResource(R.string.design_center),
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(6.dp))

                                    // Nudge directional controls: ↑ ↓ ← →
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        val nudgeButtons =
                                            listOf(
                                                Triple("↑", R.string.design_nudge_up, 0.0 to -5.0),
                                                Triple("↓", R.string.design_nudge_down, 0.0 to 5.0),
                                                Triple(
                                                    "←",
                                                    R.string.design_nudge_left,
                                                    -5.0 to 0.0,
                                                ),
                                                Triple(
                                                    "→",
                                                    R.string.design_nudge_right,
                                                    5.0 to 0.0,
                                                ),
                                            )
                                        nudgeButtons.forEach { (glyph, descRes, delta) ->
                                            val desc = stringResource(descRes)
                                            OutlinedButton(
                                                onClick = {
                                                    actions.moveBy(delta.first, delta.second)
                                                },
                                                enabled = state.editable,
                                                contentPadding = PaddingValues(0.dp),
                                                modifier =
                                                    Modifier.weight(1f)
                                                        .heightIn(min = 42.dp)
                                                        .semantics { contentDescription = desc },
                                                shape = RoundedCornerShape(12.dp),
                                            ) {
                                                Text(glyph)
                                            }
                                        }
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Muted(stringResource(R.string.design_adjust_hint), small = true)
                                }

                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    MoveMenu(state, actions)
                                    TextButton(onClick = actions.remove, enabled = state.editable) {
                                        Text(stringResource(R.string.design_remove))
                                    }
                                }
                            }
                        }
                    }

                    // Compact artwork picker strip (Prints + Subir imagen)
                    item {
                        Text(
                            stringResource(R.string.design_art_heading),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Spacer(Modifier.height(8.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            item {
                                Surface(
                                    onClick = actions.upload,
                                    enabled = state.editable && state.selectedZone != null,
                                    shape = RoundedCornerShape(14.dp),
                                    border =
                                        BorderStroke(
                                            1.dp,
                                            MaterialTheme.colorScheme.outlineVariant,
                                        ),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier.width(104.dp).height(126.dp),
                                ) {
                                    Column(
                                        Modifier.fillMaxSize().padding(10.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center,
                                    ) {
                                        Icon(
                                            painterResource(R.drawable.ic_design_upload),
                                            null,
                                            Modifier.size(24.dp),
                                        )
                                        Spacer(Modifier.height(6.dp))
                                        Text(
                                            stringResource(
                                                if (state.uploading) R.string.design_uploading
                                                else R.string.design_upload,
                                            ),
                                            style = MaterialTheme.typography.labelMedium,
                                            maxLines = 2,
                                        )
                                    }
                                }
                            }
                            items(state.prints, key = { it.versionId }) { print ->
                                val selected =
                                    state.selectedApplication?.printVersionId == print.versionId
                                Surface(
                                    onClick = { actions.print(print) },
                                    enabled = state.editable && state.selectedZone != null,
                                    shape = RoundedCornerShape(14.dp),
                                    border =
                                        BorderStroke(
                                            if (selected) 2.dp else 1.dp,
                                            if (selected) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.outlineVariant,
                                        ),
                                    modifier = Modifier.width(104.dp),
                                ) {
                                    Column(
                                        Modifier.padding(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        DesignImage(
                                            print.versionId,
                                            print.name,
                                            images.loader,
                                            { images.print(print) },
                                            Modifier.fillMaxWidth().height(76.dp),
                                        )
                                        Text(
                                            print.name,
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                            if (state.printsCursor != null) {
                                item {
                                    Box(
                                        Modifier.height(126.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        TextButton(
                                            onClick = actions.morePrints,
                                            enabled = !state.busy,
                                        ) {
                                            Text(stringResource(R.string.design_more_prints))
                                        }
                                    }
                                }
                            }
                        }
                        if (state.prints.isEmpty()) {
                            Spacer(Modifier.height(6.dp))
                            Muted(stringResource(R.string.design_no_prints), small = true)
                        }
                    }
                }
            }

            if (state.saved != null) {
                item {
                    SavedDesignSection(state, actions) { showPreview = true }
                }
            }
        }

        // Sticky bottom bar
        EditorBottomBar(
            state = state,
            actions = actions,
            cartAdding = cartAdding,
            cartFeedbackRes = cartFeedbackRes,
            cartQuantity = cartQuantity,
            onQuantityChange = { cartQuantity = it },
            showReviewButton = true,
        )
    }
    if (showPreview) PreviewDialog(state, images) { showPreview = false }
}

@Composable
private fun ReviewDesign(
    state: PersonalizationUiState,
    actions: DesignActions,
    images: DesignImages,
    cartAdding: Boolean = false,
    cartFeedbackRes: Int? = null,
) {
    var showPreview by remember(state.saved?.id) { mutableStateOf(false) }
    var cartQuantity by remember(state.saved?.id) { mutableIntStateOf(1) }
    val template = state.template
    Column(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.weight(1f).testTag("designReviewList"),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (template != null) {
                item {
                    Text(
                        template.displayName(),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                item {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(
                            Modifier.weight(1f),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            DesignBoard(
                                state = state,
                                imageLoader = images.loader,
                                resolve = images.artwork,
                                onZone = {},
                                onMove = { _, _ -> },
                                sideOverride = DesignSide.FRONT,
                                interactive = false,
                                boardHeight = 190.dp,
                            )
                            Text(
                                stringResource(R.string.design_front),
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                        Column(
                            Modifier.weight(1f),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            DesignBoard(
                                state = state,
                                imageLoader = images.loader,
                                resolve = images.artwork,
                                onZone = {},
                                onMove = { _, _ -> },
                                sideOverride = DesignSide.BACK,
                                interactive = false,
                                boardHeight = 190.dp,
                            )
                            Text(
                                stringResource(R.string.design_back_side),
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                }

                // Summary card of placed zones, real size, rotation & surcharges
                item {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            DesignSide.entries.forEach { side ->
                                val sideSelections =
                                    state.selections.mapNotNull { sel ->
                                        val z = template.zones.find { it.id == sel.zoneId }
                                        if (z != null && z.side == side) z to sel else null
                                    }
                                if (sideSelections.isEmpty()) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            sideLabel(side),
                                            style = MaterialTheme.typography.titleSmall,
                                        )
                                        Muted(
                                            stringResource(R.string.design_review_empty_side),
                                            small = true,
                                        )
                                    }
                                } else {
                                    sideSelections.forEach { (zone, sel) ->
                                        val transform =
                                            sel.transform
                                                ?: state.analysis
                                                    ?.applications
                                                    ?.find { it.zoneId == zone.id }
                                                    ?.placement
                                        Row(
                                            Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Column(Modifier.weight(1f)) {
                                                Text(
                                                    sideLabel(side),
                                                    style = MaterialTheme.typography.titleSmall,
                                                )
                                                Muted(zoneDisplayName(zone.code), small = true)
                                            }
                                            Text(
                                                if (transform != null)
                                                    "${formatCm(transform.width)} × ${formatCm(transform.height)} cm · ${formatDegrees(transform.rotationDegrees)}°"
                                                else
                                                    "${formatCm(zone.width)} × ${formatCm(zone.height)} cm",
                                                style = MaterialTheme.typography.bodyMedium,
                                            )
                                        }
                                    }
                                }
                            }
                            val displayCents =
                                state.analysis?.surchargeCents ?: state.zoneSurchargeSumCents
                            if (displayCents != null) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        stringResource(R.string.design_review_zone_surcharge),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        MxnPriceFormatter.format(displayCents, "MXN"),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                                Muted(
                                    stringResource(R.string.design_review_separate_charges),
                                    small = true,
                                )
                            }
                        }
                    }
                }

                item {
                    Surface(
                        color = JamColors.SuccessBackground,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                "✓",
                                color = JamColors.Success,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                stringResource(
                                    if (state.saved != null && !state.dirty) R.string.design_saved
                                    else R.string.design_review_ready_badge,
                                ),
                                color = JamColors.Success,
                                style = MaterialTheme.typography.titleSmall,
                            )
                        }
                    }
                }

                if (state.saved != null) {
                    item {
                        SavedDesignSection(state, actions) { showPreview = true }
                    }
                }

                item {
                    Muted(stringResource(R.string.design_review_admin_note), small = true)
                }
            }
        }

        Surface(shadowElevation = 6.dp, color = MaterialTheme.colorScheme.surface) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                EditorBottomBarContent(
                    state = state,
                    actions = actions,
                    cartAdding = cartAdding,
                    cartFeedbackRes = cartFeedbackRes,
                    cartQuantity = cartQuantity,
                    onQuantityChange = { cartQuantity = it },
                    showReviewButton = false,
                )
                OutlinedButton(
                    onClick = actions.backFromReview,
                    enabled = !state.busy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Text(stringResource(R.string.design_review_continue_editing))
                }
            }
        }
    }
    if (showPreview) PreviewDialog(state, images) { showPreview = false }
}

@Composable
private fun ZoneInfoBanner(zone: PrintZone) {
    val surcharge = zone.defaultSize?.surchargeCents
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                stringResource(
                    R.string.design_zone_header,
                    zoneDisplayName(zone.code),
                    formatCm(zone.width),
                    formatCm(zone.height),
                ),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
            if (surcharge != null) {
                Text(
                    stringResource(
                        R.string.design_zone_surcharge,
                        MxnPriceFormatter.format(surcharge, "MXN"),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SavedDesignSection(
    state: PersonalizationUiState,
    actions: DesignActions,
    onShowPreview: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Text(
            stringResource(R.string.design_preview_heading),
            style = MaterialTheme.typography.titleMedium,
        )
        when {
            state.dirty -> Muted(stringResource(R.string.design_save_preview))
            state.previewChecking -> {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Muted(stringResource(R.string.design_preview_generating))
            }
            state.previews?.ready == true && !state.conflict && !state.uncertain ->
                OutlinedButton(
                    onClick = onShowPreview,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.design_view_preview))
                }
            else ->
                OutlinedButton(
                    onClick = actions.previews,
                    enabled = !state.uncertain && !state.conflict && !state.busy,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.design_check_preview))
                }
        }
        if (!state.dirty && !state.conflict && !state.uncertain) {
            if (state.analysis == null) {
                TextButton(onClick = actions.analyze, enabled = !state.busy) {
                    Text(stringResource(R.string.design_analyze))
                }
            }
            state.analysis?.let { analysis ->
                Text(
                    stringResource(
                        R.string.design_estimate,
                        MxnPriceFormatter.format(analysis.surchargeCents, "MXN"),
                    ),
                    style = MaterialTheme.typography.titleSmall,
                )
                Muted(stringResource(R.string.design_estimate_hint), small = true)
            }
            if (state.frozen)
                OutlinedButton(
                    onClick = actions.copy,
                    enabled = !state.busy,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.design_copy))
                }
        }
    }
}

@Composable
private fun EditorBottomBar(
    state: PersonalizationUiState,
    actions: DesignActions,
    cartAdding: Boolean,
    cartFeedbackRes: Int?,
    cartQuantity: Int,
    onQuantityChange: (Int) -> Unit,
    showReviewButton: Boolean,
) {
    Surface(shadowElevation = 6.dp, color = MaterialTheme.colorScheme.surface) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            EditorBottomBarContent(
                state = state,
                actions = actions,
                cartAdding = cartAdding,
                cartFeedbackRes = cartFeedbackRes,
                cartQuantity = cartQuantity,
                onQuantityChange = onQuantityChange,
                showReviewButton = showReviewButton,
            )
        }
    }
}

@Composable
private fun EditorBottomBarContent(
    state: PersonalizationUiState,
    actions: DesignActions,
    cartAdding: Boolean,
    cartFeedbackRes: Int?,
    cartQuantity: Int,
    onQuantityChange: (Int) -> Unit,
    showReviewButton: Boolean,
) {
    if (state.busy || cartAdding) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (cartFeedbackRes != null)
        actions.openCart?.let { goCart ->
            TextButton(onClick = goCart) { Text(stringResource(R.string.design_go_to_cart)) }
        }
    val savedDesign = state.saved
    if (savedDesign != null && state.readyForCart && actions.addToCart != null) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(stringResource(R.string.design_quantity_label), modifier = Modifier.weight(1f))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                OutlinedButton(
                    onClick = { if (cartQuantity > 1) onQuantityChange(cartQuantity - 1) },
                    enabled = !cartAdding && cartQuantity > 1,
                    contentPadding = PaddingValues(0.dp),
                    modifier = Modifier.size(44.dp),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text("-")
                }
                Text(
                    cartQuantity.toString(),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 6.dp),
                )
                OutlinedButton(
                    onClick = { if (cartQuantity < 99) onQuantityChange(cartQuantity + 1) },
                    enabled = !cartAdding && cartQuantity < 99,
                    contentPadding = PaddingValues(0.dp),
                    modifier = Modifier.size(44.dp),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text("+")
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(
                onClick = {
                    actions.addToCart.invoke(savedDesign.variantId, savedDesign.id, cartQuantity)
                },
                enabled = !cartAdding && !state.busy,
                modifier = Modifier.weight(1f).heightIn(min = 52.dp).testTag("addDesignToCart"),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text(stringResource(R.string.design_add_to_cart))
            }
            actions.payNow?.let { pay ->
                Button(
                    onClick = { pay(savedDesign.variantId, savedDesign.id, cartQuantity) },
                    enabled = !cartAdding && !state.busy,
                    modifier = Modifier.weight(1f).heightIn(min = 52.dp).testTag("payForDesign"),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Text(stringResource(R.string.design_pay_now))
                }
            }
        }
        if (showReviewButton && state.canReview) {
            OutlinedButton(
                onClick = actions.openReview,
                enabled = !state.busy && !cartAdding,
                modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).testTag("reviewDesign"),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text(stringResource(R.string.design_review_button))
            }
        }
        if (state.frozen) {
            Muted(stringResource(R.string.design_frozen_hint), small = true)
        }
    } else if (!state.frozen) {
        if (showReviewButton && state.canReview) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = actions.openReview,
                    enabled = !state.busy,
                    modifier = Modifier.weight(1f).heightIn(min = 52.dp).testTag("reviewDesign"),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Text(stringResource(R.string.design_review_button), maxLines = 1)
                }
                Button(
                    onClick = actions.save,
                    enabled = state.canSave,
                    modifier = Modifier.weight(1f).heightIn(min = 52.dp).testTag("saveDesign"),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Text(
                        stringResource(
                            if (state.busy) R.string.design_working
                            else if (state.saved != null && !state.dirty)
                                R.string.design_saved_button
                            else R.string.design_save,
                        ),
                        maxLines = 1,
                    )
                }
            }
        } else {
            Button(
                onClick = actions.save,
                enabled = state.canSave,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("saveDesign"),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text(
                    stringResource(
                        if (state.busy) R.string.design_working
                        else if (state.saved != null && !state.dirty) R.string.design_saved_button
                        else R.string.design_save,
                    ),
                )
            }
        }
        if (
            savedDesign != null &&
                !state.dirty &&
                !state.conflict &&
                !state.uncertain &&
                actions.addToCart != null
        ) {
            Muted(stringResource(R.string.design_cart_not_ready), small = true)
        }
    } else {
        Muted(stringResource(R.string.design_frozen_hint), small = true)
    }
}

@Composable
private fun MoveMenu(state: PersonalizationUiState, actions: DesignActions) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { expanded = true }, enabled = state.editable) {
            Text(stringResource(R.string.design_move))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            state.template
                ?.zones
                ?.filter { it.id != state.selectedZoneId }
                ?.forEach { target ->
                    DropdownMenuItem(
                        text = {
                            Text("${sideLabel(target.side)} · ${zoneDisplayName(target.code)}")
                        },
                        enabled =
                            state.selections.none { it.zoneId == target.id } &&
                                target.sizes.isNotEmpty(),
                        onClick = {
                            expanded = false
                            state.selectedZoneId?.let { actions.move(it, target.id) }
                        },
                    )
                }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PreviewDialog(
    state: PersonalizationUiState,
    images: DesignImages,
    onDismiss: () -> Unit,
) {
    var side by remember { mutableStateOf(DesignSide.FRONT) }
    val previews = state.previews ?: return
    val design = state.saved ?: return
    val id = if (side == DesignSide.FRONT) previews.frontId else previews.backId
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.design_preview)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DesignSide.entries.forEach { s ->
                        FilterChip(
                            selected = s == side,
                            onClick = { side = s },
                            label = { Text(sideLabel(s)) },
                        )
                    }
                }
                if (id != null)
                    DesignImage(
                        "${design.id}:$id",
                        stringResource(R.string.design_preview),
                        images.loader,
                        { images.preview(design.id, side, id) },
                        Modifier.fillMaxWidth().height(280.dp),
                    )
                Muted(stringResource(R.string.design_schematic), small = true)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.design_close)) }
        },
    )
}

@Composable
private fun DesignFeedback(state: PersonalizationUiState) {
    val error = state.error
    val notice = state.notice
    if (error == null && notice == null && !state.frozen) return
    val message =
        when {
            state.uncertain -> R.string.design_uncertain
            state.conflict -> R.string.design_conflict
            error != null ->
                when (error) {
                    PersonalizationFailureReason.NETWORK -> R.string.design_error_network
                    PersonalizationFailureReason.NOT_FOUND ->
                        if (state.editor) R.string.design_error_template
                        else R.string.design_error_not_found
                    PersonalizationFailureReason.SESSION -> R.string.design_error_session
                    PersonalizationFailureReason.INVALID_IMAGE -> R.string.design_error_image
                    PersonalizationFailureReason.INVALID_TRANSFORM ->
                        R.string.design_error_invalid_transform
                    PersonalizationFailureReason.IMAGE_OUTSIDE_ZONE ->
                        R.string.design_error_outside_zone
                    PersonalizationFailureReason.IMAGE_ASPECT_RATIO_MISMATCH ->
                        R.string.design_error_aspect_ratio
                    PersonalizationFailureReason.INCOMPATIBLE -> R.string.design_error_incompatible
                    PersonalizationFailureReason.FROZEN -> R.string.design_frozen_hint
                    else -> R.string.design_error_unavailable
                }
            notice == PersonalizationNotice.SAVED -> R.string.design_saved
            notice == PersonalizationNotice.COPIED -> R.string.design_copied
            notice == PersonalizationNotice.OCCUPIED_ZONE -> R.string.design_occupied
            notice == PersonalizationNotice.PREVIEW_PENDING -> R.string.design_preview_pending
            notice == PersonalizationNotice.ROTATION_BLOCKED -> R.string.design_rotation_blocked
            else -> R.string.design_frozen_hint
        }
    TransientFeedback(
        stringResource(message),
        tone =
            when {
                error != null -> FeedbackTone.Error
                notice == PersonalizationNotice.SAVED || notice == PersonalizationNotice.COPIED ->
                    FeedbackTone.Success
                else -> FeedbackTone.Info
            },
    )
}

@Composable
private fun Muted(text: String, small: Boolean = false) {
    Text(
        text,
        style =
            if (small) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun sideLabel(side: DesignSide) =
    stringResource(
        if (side == DesignSide.FRONT) R.string.design_front else R.string.design_back_side,
    )

private fun zoneDisplayName(code: String): String =
    when (code.lowercase()) {
        "front-upper-left" -> "frente sup. izq."
        "front-upper-center" -> "frente sup. centro"
        "front-upper-right" -> "frente sup. der."
        "front-upper" -> "frente superior"
        "front-lower" -> "frente inferior"
        "back-upper" -> "espalda superior"
        "back-lower" -> "espalda inferior"
        "back-large" -> "espalda grande"
        else -> code
    }

private fun summarizeSideZones(zones: List<PrintZone>): String {
    if (zones.isEmpty()) return "—"
    return zones
        .groupBy { "${formatCm(it.width)}×${formatCm(it.height)}" }
        .entries
        .joinToString(", ") { (dim, list) -> "${list.size}×$dim cm" }
}

private fun formatCm(mm: Double): String =
    BigDecimal.valueOf(mm / 10.0)
        .setScale(1, RoundingMode.HALF_UP)
        .stripTrailingZeros()
        .toPlainString()

private fun formatDegrees(deg: BigDecimal): String =
    deg.setScale(0, RoundingMode.HALF_UP).toPlainString()
