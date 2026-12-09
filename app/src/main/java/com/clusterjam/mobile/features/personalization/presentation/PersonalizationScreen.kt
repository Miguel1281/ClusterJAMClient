package com.clusterjam.mobile.features.personalization.presentation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import com.clusterjam.mobile.R
import com.clusterjam.mobile.features.catalog.domain.formatting.MxnPriceFormatter
import com.clusterjam.mobile.features.personalization.domain.*

class DesignActions(
    val back: () -> Unit = {},
    val catalog: () -> Unit = {},
    val reload: () -> Unit = {},
    val open: (String) -> Unit = {},
    val moreDesigns: () -> Unit = {},
    val template: (String) -> Unit = {},
    val moreTemplates: () -> Unit = {},
    val side: (DesignSide) -> Unit = {},
    val zone: (String) -> Unit = {},
    val move: (String, String) -> Unit = { _, _ -> },
    val size: (String) -> Unit = {},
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
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 700.dp).fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = actions.back, modifier = Modifier.testTag("designBack")) {
                    Icon(
                        painterResource(R.drawable.ic_arrow_back),
                        stringResource(R.string.design_back),
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(
                            if (state.editor) R.string.design_editor else R.string.design_library,
                        ),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    if (state.editor)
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
            } else if (state.editor)
                Editor(
                    state,
                    actions,
                    images,
                    cartAdding = cartAdding,
                    cartFeedbackRes = cartFeedbackRes,
                    cartFeedbackIsError = cartFeedbackIsError,
                )
            else Library(state, actions, images)
        }
    }
}

@Composable
private fun Library(state: PersonalizationUiState, actions: DesignActions, images: DesignImages) {
    LazyColumn(
        contentPadding = PaddingValues(24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        item {
            Text(
                stringResource(R.string.design_library_heading),
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(8.dp))
            Muted(stringResource(R.string.design_library_intro))
            Spacer(Modifier.height(20.dp))
            Button(
                onClick = actions.catalog,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            ) {
                Icon(painterResource(R.drawable.ic_tshirt), null, Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text(stringResource(R.string.design_start))
            }
        }
        item { Feedback(state, actions) }
        if (state.designs.isEmpty() && state.error == null)
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(24.dp),
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_tshirt),
                            null,
                            Modifier.size(64.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            stringResource(R.string.design_empty),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Muted(stringResource(R.string.design_empty_body))
                    }
                }
            }
        items(state.designs, key = { it.id }) { design ->
            Surface(
                onClick = { actions.open(design.id) },
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.testTag("designCard"),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Box(
                        Modifier.size(94.dp)
                            .background(
                                MaterialTheme.colorScheme.background,
                                RoundedCornerShape(12.dp),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        val id = design.frontPreviewId
                        if (id != null)
                            DesignImage(
                                "${design.id}:$id",
                                stringResource(R.string.design_preview),
                                images.loader,
                                { images.preview(design.id, DesignSide.FRONT, id) },
                                Modifier.fillMaxSize().padding(8.dp),
                            )
                        else
                            Icon(
                                painterResource(R.drawable.ic_tshirt),
                                null,
                                Modifier.size(46.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            stringResource(R.string.design_number, design.id.take(8).uppercase()),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Muted(stringResource(R.string.design_version, design.version))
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Editor(
    state: PersonalizationUiState,
    actions: DesignActions,
    images: DesignImages,
    cartAdding: Boolean = false,
    cartFeedbackRes: Int? = null,
    cartFeedbackIsError: Boolean = false,
) {
    var showPreview by remember(state.saved?.id) { mutableStateOf(false) }
    var cartQuantity by remember(state.saved?.id) { mutableIntStateOf(1) }
    Column(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.weight(1f).testTag("designEditorList"),
            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            item {
                Text(
                    stringResource(R.string.design_heading),
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(6.dp))
                Muted(stringResource(R.string.design_intro))
            }
            item { Feedback(state, actions) }
            if (state.template != null) {
                item {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        DesignSide.entries.forEach { side ->
                            FilterChip(
                                selected = state.side == side,
                                onClick = { actions.side(side) },
                                enabled = !state.busy,
                                label = { Text(sideLabel(side)) },
                                modifier = Modifier.heightIn(min = 48.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    DesignBoard(state, images.loader, images.artwork, actions.zone, actions.move)
                    Spacer(Modifier.height(8.dp))
                    Muted(stringResource(R.string.design_schematic), small = true)
                }
                if (!state.frozen)
                    item {
                        Text(
                            stringResource(R.string.design_zone_heading),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            state.template.zones
                                .filter { it.side == state.side }
                                .forEachIndexed { index, zone ->
                                    FilterChip(
                                        selected = zone.id == state.selectedZoneId,
                                        onClick = { actions.zone(zone.id) },
                                        enabled = !state.busy,
                                        label = {
                                            Text(
                                                stringResource(
                                                    R.string.design_zone,
                                                    index + 1,
                                                    zone.code,
                                                ),
                                            )
                                        },
                                        modifier = Modifier.heightIn(min = 48.dp),
                                    )
                                }
                        }
                        if (state.template.zones.none { it.side == state.side })
                            Muted(stringResource(R.string.design_no_zones))
                        state.selectedZone?.let { zone ->
                            if (state.selectedApplication != null) {
                                Spacer(Modifier.height(12.dp))
                                Text(
                                    stringResource(R.string.design_size_heading),
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    zone.sizes.forEach { size ->
                                        FilterChip(
                                            selected =
                                                size.id == state.selectedApplication?.zoneSizeId,
                                            onClick = { actions.size(size.id) },
                                            enabled = state.editable,
                                            label = { Text(sizeLabel(size)) },
                                            modifier = Modifier.heightIn(min = 48.dp),
                                        )
                                    }
                                }
                                state.selectedApplication?.let { selected ->
                                    val size = zone.sizes.find { it.id == selected.zoneSizeId }
                                    if (size != null)
                                        Muted(
                                            stringResource(
                                                R.string.design_dimensions,
                                                formatMm(size.widthMm),
                                                formatMm(size.heightMm),
                                            ),
                                            small = true,
                                        )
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
                if (!state.frozen)
                    item {
                        SectionLabel("02", stringResource(R.string.design_art_heading))
                        Spacer(Modifier.height(12.dp))
                        OutlinedButton(
                            onClick = actions.upload,
                            enabled = state.editable && state.selectedZone != null,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Icon(
                                painterResource(R.drawable.ic_design_upload),
                                null,
                                Modifier.size(22.dp),
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                stringResource(
                                    if (state.uploading) R.string.design_uploading
                                    else R.string.design_upload,
                                ),
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Muted(stringResource(R.string.design_upload_hint), small = true)
                        Spacer(Modifier.height(18.dp))
                        Text(
                            stringResource(R.string.design_prints),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Spacer(Modifier.height(10.dp))
                        if (state.prints.isEmpty())
                            Muted(stringResource(R.string.design_no_prints), small = true)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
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
                                    modifier = Modifier.width(112.dp),
                                ) {
                                    Column(
                                        Modifier.padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        DesignImage(
                                            print.versionId,
                                            print.name,
                                            images.loader,
                                            { images.print(print) },
                                            Modifier.fillMaxWidth().height(84.dp),
                                        )
                                        Text(
                                            print.name,
                                            style = MaterialTheme.typography.labelMedium,
                                            maxLines = 2,
                                        )
                                    }
                                }
                            }
                            if (state.printsCursor != null)
                                item {
                                    TextButton(
                                        onClick = actions.morePrints,
                                        enabled = !state.busy,
                                    ) {
                                        Text(stringResource(R.string.design_more_prints))
                                    }
                                }
                        }
                    }
                if (
                    state.saved == null &&
                        (state.templates.size > 1 || state.templatesCursor != null)
                )
                    item {
                        Text(
                            stringResource(R.string.design_template),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            state.templates.forEach { t ->
                                FilterChip(
                                    selected = t.id == state.template.id,
                                    onClick = { actions.template(t.id) },
                                    enabled = state.editable && state.selections.isEmpty(),
                                    label = {
                                        Text(
                                            stringResource(
                                                R.string.design_template_number,
                                                t.number,
                                            ),
                                        )
                                    },
                                )
                            }
                        }
                        if (state.templatesCursor != null)
                            TextButton(onClick = actions.moreTemplates, enabled = state.editable) {
                                Text(stringResource(R.string.design_more))
                            }
                    }
            }
            if (state.saved != null)
                item {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Spacer(Modifier.height(18.dp))
                    SectionLabel("03", stringResource(R.string.design_preview_heading))
                    Spacer(Modifier.height(10.dp))
                    when {
                        state.dirty -> Muted(stringResource(R.string.design_save_preview))
                        state.previewChecking -> {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                            Spacer(Modifier.height(8.dp))
                            Muted(stringResource(R.string.design_preview_generating))
                        }
                        state.previews?.ready == true && !state.conflict && !state.uncertain ->
                            OutlinedButton(
                                onClick = { showPreview = true },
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
                        TextButton(onClick = actions.analyze, enabled = !state.busy) {
                            Text(stringResource(R.string.design_analyze))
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
                            if (analysis.resolutionStatuses.any { it == "INSUFFICIENT" })
                                Text(
                                    stringResource(R.string.design_resolution_warning),
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                        }
                    }
                    if (!state.dirty && !state.conflict && !state.uncertain)
                        OutlinedButton(
                            onClick = actions.copy,
                            enabled = !state.busy,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(R.string.design_copy))
                        }
                }
        }
        Surface(shadowElevation = 6.dp, color = MaterialTheme.colorScheme.surface) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (state.busy || cartAdding) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (cartFeedbackRes != null) {
                    Surface(
                        color =
                            if (cartFeedbackIsError) MaterialTheme.colorScheme.errorContainer
                            else MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                stringResource(cartFeedbackRes),
                                style = MaterialTheme.typography.bodySmall,
                                color =
                                    if (cartFeedbackIsError) MaterialTheme.colorScheme.error
                                    else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            actions.openCart?.let { goCart ->
                                TextButton(onClick = goCart) {
                                    Text(stringResource(R.string.design_go_to_cart))
                                }
                            }
                        }
                    }
                }
                val savedDesign = state.saved
                if (savedDesign != null && state.readyForCart && actions.addToCart != null) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            OutlinedButton(
                                onClick = { if (cartQuantity > 1) cartQuantity-- },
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
                                onClick = { if (cartQuantity < 99) cartQuantity++ },
                                enabled = !cartAdding && cartQuantity < 99,
                                contentPadding = PaddingValues(0.dp),
                                modifier = Modifier.size(44.dp),
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Text("+")
                            }
                        }
                        Button(
                            onClick = {
                                actions.addToCart.invoke(
                                    savedDesign.variantId,
                                    savedDesign.id,
                                    cartQuantity,
                                )
                            },
                            enabled = !cartAdding && !state.busy,
                            modifier =
                                Modifier.weight(1f)
                                    .heightIn(min = 52.dp)
                                    .testTag("addDesignToCart"),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Text(
                                stringResource(
                                    if (cartAdding) R.string.design_adding_to_cart
                                    else R.string.design_add_to_cart,
                                ),
                            )
                        }
                    }
                    if (state.frozen) {
                        Muted(stringResource(R.string.design_frozen_hint), small = true)
                    }
                } else if (!state.frozen) {
                    Button(
                        onClick = actions.save,
                        enabled = state.canSave,
                        modifier =
                            Modifier.fillMaxWidth().heightIn(min = 54.dp).testTag("saveDesign"),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Text(
                            stringResource(
                                if (state.busy) R.string.design_working
                                else if (state.saved != null && !state.dirty)
                                    R.string.design_saved_button
                                else R.string.design_save,
                            ),
                        )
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
        }
    }
    if (showPreview) PreviewDialog(state, images) { showPreview = false }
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
                        text = { Text("${sideLabel(target.side)} · ${target.code}") },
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
private fun Feedback(state: PersonalizationUiState, actions: DesignActions) {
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
                    PersonalizationFailureReason.INCOMPATIBLE -> R.string.design_error_incompatible
                    PersonalizationFailureReason.FROZEN -> R.string.design_frozen_hint
                    else -> R.string.design_error_unavailable
                }
            notice == PersonalizationNotice.SAVED -> R.string.design_saved
            notice == PersonalizationNotice.COPIED -> R.string.design_copied
            notice == PersonalizationNotice.OCCUPIED_ZONE -> R.string.design_occupied
            notice == PersonalizationNotice.PREVIEW_PENDING -> R.string.design_preview_pending
            else -> R.string.design_frozen_hint
        }
    Surface(
        color =
            if (error != null) MaterialTheme.colorScheme.errorContainer
            else MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Column(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(stringResource(message), style = MaterialTheme.typography.bodyMedium)
            if (state.uncertain)
                TextButton(onClick = actions.back, enabled = !state.busy) {
                    Text(stringResource(R.string.design_review_library))
                }
            if (error != null && !state.uncertain)
                TextButton(onClick = actions.reload, enabled = !state.busy) {
                    Text(
                        stringResource(
                            if (state.conflict) R.string.design_load_current
                            else R.string.design_retry,
                        ),
                    )
                }
        }
    }
}

@Composable
private fun SectionLabel(number: String, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            number,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(label, style = MaterialTheme.typography.titleMedium)
    }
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

@Composable
private fun sizeLabel(size: ZoneSize) =
    stringResource(
        when (size.label) {
            "SMALL" -> R.string.design_small
            "MEDIUM" -> R.string.design_medium
            else -> R.string.design_large
        },
    )

private fun formatMm(value: Double) =
    java.math.BigDecimal.valueOf(value / 10).stripTrailingZeros().toPlainString()
