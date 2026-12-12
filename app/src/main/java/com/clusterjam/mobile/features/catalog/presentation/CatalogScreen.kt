package com.clusterjam.mobile.features.catalog.presentation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import com.clusterjam.mobile.R
import com.clusterjam.mobile.core.ui.components.BottomFeedbackHost
import com.clusterjam.mobile.core.ui.components.FeedbackTone
import com.clusterjam.mobile.core.ui.components.JamPanel
import com.clusterjam.mobile.core.ui.components.PrimaryButton
import com.clusterjam.mobile.core.ui.components.ProvideFeedbackHost
import com.clusterjam.mobile.core.ui.components.ScreenHeading
import com.clusterjam.mobile.core.ui.components.TransientFeedback
import com.clusterjam.mobile.core.ui.components.jamFieldColors
import com.clusterjam.mobile.core.ui.theme.ClusterJAMClientTheme
import com.clusterjam.mobile.core.ui.theme.JamSpacing
import com.clusterjam.mobile.core.validation.TextInputRules
import com.clusterjam.mobile.features.catalog.domain.formatting.MxnPriceFormatter
import com.clusterjam.mobile.features.catalog.domain.model.CatalogFilter
import com.clusterjam.mobile.features.catalog.domain.model.CatalogReferences
import com.clusterjam.mobile.features.catalog.domain.model.GarmentColor
import com.clusterjam.mobile.features.catalog.domain.model.GarmentSize
import com.clusterjam.mobile.features.catalog.domain.model.GarmentType
import com.clusterjam.mobile.features.catalog.domain.model.PhotoLinks
import com.clusterjam.mobile.features.catalog.domain.model.PhotoSlot
import com.clusterjam.mobile.features.catalog.domain.model.ProductCard
import com.clusterjam.mobile.features.catalog.domain.validation.CatalogFilterValidator
import com.clusterjam.mobile.features.catalog.presentation.components.CatalogPhotoImage
import com.clusterjam.mobile.features.catalog.presentation.list.CatalogListStatus
import com.clusterjam.mobile.features.catalog.presentation.list.CatalogListUiState
import kotlinx.coroutines.flow.distinctUntilChanged

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CatalogScreen(
    state: CatalogListUiState = CatalogListUiState(),
    imageLoader: ImageLoader? = null,
    onResolvePhotoLinks: suspend (PhotoSlot, Boolean) -> Result<PhotoLinks> = { _, _ ->
        Result.failure(IllegalStateException("Photo loader unavailable"))
    },
    onSearchQueryChange: (String) -> Unit = {},
    onSearchSubmit: () -> Unit = {},
    onClearSearch: () -> Unit = {},
    onTypeSelected: (Int?) -> Unit = {},
    onApplyAdvancedFilters: (Int?, Int?, Long?, Long?) -> Unit = { _, _, _, _ -> },
    onClearAllFilters: () -> Unit = {},
    onRefresh: () -> Unit = {},
    onLoadMore: () -> Unit = {},
    onProductClick: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val gridState = rememberLazyGridState()
    var showFiltersSheet by remember { mutableStateOf(false) }
    val feedback =
        if (state.status == CatalogListStatus.ERROR)
            state.error?.resolve(context) ?: stringResource(R.string.auth_error_unexpected)
        else state.loadMoreError?.resolve(context)
    TransientFeedback(feedback, tone = FeedbackTone.Error)

    LaunchedEffect(
        gridState,
        state.status,
        state.hasMore,
        state.isLoadingMore,
        state.loadMoreError,
        state.items.size,
    ) {
        snapshotFlow {
            val layoutInfo = gridState.layoutInfo
            val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            val total = layoutInfo.totalItemsCount
            total > 0 && lastVisible >= total - 4
        }
            .distinctUntilChanged()
            .collect { nearEnd ->
                if (
                    nearEnd &&
                        state.status == CatalogListStatus.CONTENT &&
                        state.hasMore &&
                        !state.isLoadingMore &&
                        state.loadMoreError == null
                ) {
                    onLoadMore()
                }
            }
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyVerticalGrid(
            state = gridState,
            columns =
                GridCells.Adaptive(if (LocalDensity.current.fontScale >= 1.5f) 240.dp else 144.dp),
            modifier = Modifier.widthIn(max = JamSpacing.ContentWidth).fillMaxSize(),
            contentPadding = PaddingValues(JamSpacing.Page),
            horizontalArrangement = Arrangement.spacedBy(JamSpacing.Large),
            verticalArrangement = Arrangement.spacedBy(JamSpacing.Large),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                ScreenHeading(
                    stringResource(R.string.catalog_title),
                    stringResource(R.string.catalog_subtitle),
                )
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(JamSpacing.Small)) {
                    OutlinedTextField(
                        value = state.searchQuery,
                        onValueChange = {
                            if (
                                TextInputRules.withinLimit(
                                    state.searchQuery,
                                    it,
                                    CatalogFilterValidator.MAX_NAME_LENGTH,
                                ) && !it.any(Char::isISOControl)
                            )
                                onSearchQueryChange(it)
                        },
                        singleLine = true,
                        isError = state.searchError != null,
                        label = { Text(stringResource(R.string.catalog_search_label)) },
                        placeholder = { Text(stringResource(R.string.catalog_search_placeholder)) },
                        leadingIcon = {
                            Icon(painterResource(R.drawable.ic_search), contentDescription = null)
                        },
                        trailingIcon =
                            if (state.searchQuery.isNotEmpty()) {
                                {
                                    IconButton(onClick = onClearSearch) {
                                        Icon(
                                            painterResource(R.drawable.ic_close),
                                            contentDescription =
                                                stringResource(R.string.catalog_search_clear),
                                            modifier = Modifier.size(JamSpacing.Icon),
                                        )
                                    }
                                }
                            } else null,
                        supportingText = {
                            Column {
                                state.searchError?.let { Text(it.resolve(context)) }
                                Text(
                                    stringResource(
                                        R.string.input_character_count,
                                        TextInputRules.length(state.searchQuery),
                                        CatalogFilterValidator.MAX_NAME_LENGTH,
                                    ),
                                )
                            }
                        },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions =
                            KeyboardActions(
                                onSearch = {
                                    focusManager.clearFocus()
                                    onSearchSubmit()
                                },
                            ),
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        colors = jamFieldColors(),
                    )
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(JamSpacing.Small),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val advancedCount = state.appliedFilter.activeAdvancedFilterCount
                        FilterChip(
                            selected = advancedCount > 0,
                            onClick = { showFiltersSheet = true },
                            label = {
                                Text(
                                    if (advancedCount > 0)
                                        stringResource(
                                            R.string.catalog_filters_button_count,
                                            advancedCount,
                                        )
                                    else stringResource(R.string.catalog_filters_button),
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    painterResource(R.drawable.ic_filter),
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                            modifier = Modifier.heightIn(min = 48.dp),
                            shape = MaterialTheme.shapes.small,
                            colors = catalogChipColors(),
                        )
                        FilterChip(
                            selected = state.appliedFilter.typeId == null,
                            onClick = { onTypeSelected(null) },
                            label = { Text(stringResource(R.string.catalog_filter_all)) },
                            modifier = Modifier.heightIn(min = 48.dp),
                            shape = MaterialTheme.shapes.small,
                            colors = catalogChipColors(),
                        )
                        state.references.types.forEach { type ->
                            FilterChip(
                                selected = state.appliedFilter.typeId == type.id,
                                onClick = { onTypeSelected(type.id) },
                                label = { Text(type.name) },
                                modifier = Modifier.heightIn(min = 48.dp),
                                shape = MaterialTheme.shapes.small,
                                colors = catalogChipColors(),
                            )
                        }
                    }
                    if (state.hasActiveFilters) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            TextButton(onClick = onClearAllFilters) {
                                Text(stringResource(R.string.catalog_filters_clear))
                            }
                        }
                    }
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(JamSpacing.ExtraSmall)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(R.string.catalog_section_products),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        TextButton(
                            onClick = onRefresh,
                            enabled =
                                !state.isRefreshing && state.status != CatalogListStatus.LOADING,
                        ) {
                            Text(stringResource(R.string.catalog_refresh))
                        }
                    }
                    if (state.isRefreshing) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                }
            }

            when (state.status) {
                CatalogListStatus.IDLE,
                CatalogListStatus.LOADING -> {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Column(
                            Modifier.fillMaxWidth().padding(vertical = JamSpacing.Section),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(JamSpacing.Medium),
                        ) {
                            CircularProgressIndicator()
                            Text(
                                stringResource(R.string.catalog_loading),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                CatalogListStatus.ERROR -> {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        PrimaryButton(
                            text = stringResource(R.string.auth_retry),
                            onClick = onRefresh,
                        )
                    }
                }
                CatalogListStatus.EMPTY -> {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        CatalogEmptyCard(
                            filtered = state.hasActiveFilters,
                            onAction = if (state.hasActiveFilters) onClearAllFilters else onRefresh,
                        )
                    }
                }
                CatalogListStatus.CONTENT -> {
                    items(state.items, key = { it.id }) { card ->
                        CatalogProductCard(
                            product = card,
                            imageLoader = imageLoader,
                            onResolvePhotoLinks = onResolvePhotoLinks,
                            onClick = { onProductClick(card.id) },
                        )
                    }
                    if (state.isLoadingMore || state.loadMoreError != null || state.hasMore) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            CatalogPaginationFooter(
                                isLoadingMore = state.isLoadingMore,
                                hasLoadMoreError = state.loadMoreError != null,
                                cursorExpired = state.cursorExpiredOnLoadMore,
                                hasMore = state.hasMore,
                                onLoadMore = onLoadMore,
                                onRefresh = onRefresh,
                            )
                        }
                    }
                }
            }
        }
    }

    if (showFiltersSheet) {
        CatalogFiltersBottomSheet(
            references = state.references,
            appliedFilter = state.appliedFilter,
            onDismiss = { showFiltersSheet = false },
            onApply = { colorId, sizeId, minCents, maxCents ->
                showFiltersSheet = false
                onApplyAdvancedFilters(colorId, sizeId, minCents, maxCents)
            },
            onClear = {
                showFiltersSheet = false
                onApplyAdvancedFilters(null, null, null, null)
            },
        )
    }
}

@Composable
private fun catalogChipColors() =
    FilterChipDefaults.filterChipColors(
        containerColor = MaterialTheme.colorScheme.surface,
        labelColor = MaterialTheme.colorScheme.onSurface,
        iconColor = MaterialTheme.colorScheme.onSurfaceVariant,
        selectedContainerColor = MaterialTheme.colorScheme.primary,
        selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
        selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary,
    )

@Composable
private fun CatalogProductCard(
    product: ProductCard,
    imageLoader: ImageLoader?,
    onResolvePhotoLinks: suspend (PhotoSlot, Boolean) -> Result<PhotoLinks>,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column {
            Surface(
                color = MaterialTheme.colorScheme.background,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.padding(JamSpacing.Small).fillMaxWidth().aspectRatio(1f),
            ) {
                Box(Modifier.fillMaxSize()) {
                    CatalogPhotoImage(
                        photo = product.cover,
                        imageLoader = imageLoader,
                        resolveLinks = onResolvePhotoLinks,
                        preferThumbnail = true,
                        contentDescription = product.name,
                        modifier = Modifier.fillMaxSize(),
                    )
                    if (!product.available) {
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = MaterialTheme.shapes.extraSmall,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.align(Alignment.TopStart).padding(JamSpacing.Small),
                        ) {
                            Text(
                                text = stringResource(R.string.catalog_unavailable_badge),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier =
                                    Modifier.padding(
                                        horizontal = JamSpacing.Small,
                                        vertical = JamSpacing.ExtraSmall,
                                    ),
                            )
                        }
                    }
                }
            }
            Column(
                Modifier.padding(
                    start = JamSpacing.Medium,
                    end = JamSpacing.Medium,
                    bottom = JamSpacing.Medium,
                ),
                verticalArrangement = Arrangement.spacedBy(JamSpacing.ExtraSmall),
            ) {
                Text(
                    product.name,
                    style = MaterialTheme.typography.titleSmall,
                    minLines = 2,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    stringResource(R.string.catalog_from_price),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    MxnPriceFormatter.format(product.basePriceFromCents, product.currency),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }
    }
}

@Composable
private fun CatalogEmptyCard(filtered: Boolean, onAction: () -> Unit) {
    JamPanel {
        Column(
            Modifier.fillMaxWidth().padding(JamSpacing.Page),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(JamSpacing.Medium),
        ) {
            Icon(
                painterResource(R.drawable.ic_tshirt),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(48.dp),
            )
            Text(
                stringResource(
                    if (filtered) R.string.catalog_empty_filtered_title
                    else R.string.catalog_empty_title,
                ),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                stringResource(
                    if (filtered) R.string.catalog_empty_filtered_body
                    else R.string.catalog_empty_body,
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(
                onClick = onAction,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(
                    stringResource(
                        if (filtered) R.string.catalog_filters_clear else R.string.catalog_refresh,
                    ),
                )
            }
        }
    }
}

@Composable
private fun CatalogPaginationFooter(
    isLoadingMore: Boolean,
    hasLoadMoreError: Boolean,
    cursorExpired: Boolean,
    hasMore: Boolean,
    onLoadMore: () -> Unit,
    onRefresh: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = JamSpacing.Small),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(JamSpacing.Medium),
    ) {
        when {
            isLoadingMore -> {
                CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                Text(
                    stringResource(R.string.catalog_loading_more),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            hasLoadMoreError ->
                TextButton(onClick = if (cursorExpired) onRefresh else onLoadMore) {
                    Text(
                        stringResource(
                            if (cursorExpired) R.string.catalog_refresh else R.string.auth_retry,
                        ),
                    )
                }
            hasMore -> {
                OutlinedButton(
                    onClick = onLoadMore,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.catalog_load_more))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun CatalogFiltersBottomSheet(
    references: CatalogReferences,
    appliedFilter: CatalogFilter,
    onDismiss: () -> Unit,
    onApply: (colorId: Int?, sizeId: Int?, minPriceCents: Long?, maxPriceCents: Long?) -> Unit,
    onClear: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedColorId by remember(appliedFilter) { mutableStateOf(appliedFilter.colorId) }
    var selectedSizeId by remember(appliedFilter) { mutableStateOf(appliedFilter.sizeId) }
    var minPriceText by
        remember(appliedFilter) { mutableStateOf(formatCentsForInput(appliedFilter.minPriceCents)) }
    var maxPriceText by
        remember(appliedFilter) { mutableStateOf(formatCentsForInput(appliedFilter.maxPriceCents)) }

    val minParsed =
        if (minPriceText.isBlank()) null else CatalogFilterValidator.parsePesosToCents(minPriceText)
    val maxParsed =
        if (maxPriceText.isBlank()) null else CatalogFilterValidator.parsePesosToCents(maxPriceText)
    val minInvalid = minPriceText.isNotBlank() && minParsed == null
    val maxInvalid = maxPriceText.isNotBlank() && maxParsed == null
    val rangeInverted = minParsed != null && maxParsed != null && minParsed > maxParsed
    val canApply = !minInvalid && !maxInvalid && !rangeInverted
    val priceErrorRes =
        when {
            minInvalid -> R.string.catalog_error_invalid_min_price
            maxInvalid -> R.string.catalog_error_invalid_max_price
            rangeInverted -> R.string.catalog_error_price_range_inverted
            else -> null
        }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        dragHandle = {
            BottomSheetDefaults.DragHandle(color = MaterialTheme.colorScheme.outlineVariant)
        },
    ) {
        ProvideFeedbackHost {
            Box {
                TransientFeedback(
                    priceErrorRes?.let { stringResource(it) },
                    tone = FeedbackTone.Error,
                )
                Column(
                    Modifier.fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = JamSpacing.Page, vertical = JamSpacing.Small),
                    verticalArrangement = Arrangement.spacedBy(JamSpacing.Large),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(R.string.catalog_filters_title),
                            style = MaterialTheme.typography.titleLarge,
                        )
                        IconButton(onClick = onDismiss) {
                            Icon(
                                painterResource(R.drawable.ic_close),
                                contentDescription = stringResource(R.string.catalog_filters_close),
                                modifier = Modifier.size(JamSpacing.Icon),
                            )
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    if (references.colors.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(JamSpacing.Small)) {
                            Text(
                                stringResource(R.string.catalog_filters_color),
                                style = MaterialTheme.typography.titleSmall,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(JamSpacing.Small),
                                verticalArrangement = Arrangement.spacedBy(JamSpacing.Small),
                            ) {
                                references.colors.forEach { color ->
                                    val selected = selectedColorId == color.id
                                    FilterChip(
                                        selected = selected,
                                        onClick = {
                                            selectedColorId = if (selected) null else color.id
                                        },
                                        label = { Text(color.name) },
                                        leadingIcon = { ColorSwatchDot(color.hex) },
                                        modifier = Modifier.heightIn(min = 48.dp),
                                        shape = MaterialTheme.shapes.small,
                                        colors = catalogChipColors(),
                                    )
                                }
                            }
                        }
                    }

                    if (references.sizes.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(JamSpacing.Small)) {
                            Text(
                                stringResource(R.string.catalog_filters_size),
                                style = MaterialTheme.typography.titleSmall,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(JamSpacing.Small),
                                verticalArrangement = Arrangement.spacedBy(JamSpacing.Small),
                            ) {
                                references.sizes.forEach { size ->
                                    val selected = selectedSizeId == size.id
                                    FilterChip(
                                        selected = selected,
                                        onClick = {
                                            selectedSizeId = if (selected) null else size.id
                                        },
                                        label = { Text(size.code) },
                                        modifier = Modifier.heightIn(min = 48.dp),
                                        shape = MaterialTheme.shapes.small,
                                        colors = catalogChipColors(),
                                    )
                                }
                            }
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(JamSpacing.Small)) {
                        Text(
                            stringResource(R.string.catalog_filters_price),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(JamSpacing.Medium),
                        ) {
                            OutlinedTextField(
                                value = minPriceText,
                                onValueChange = {
                                    if (CatalogFilterValidator.allowsPriceInput(it))
                                        minPriceText = it
                                },
                                singleLine = true,
                                isError = minInvalid || rangeInverted,
                                label = {
                                    Text(stringResource(R.string.catalog_filters_price_min))
                                },
                                supportingText = {
                                    Text(stringResource(R.string.catalog_price_input_hint))
                                },
                                prefix = { Text("$") },
                                keyboardOptions =
                                    KeyboardOptions(
                                        keyboardType = KeyboardType.Decimal,
                                        imeAction = ImeAction.Next,
                                    ),
                                modifier = Modifier.weight(1f),
                                shape = MaterialTheme.shapes.medium,
                                colors = jamFieldColors(),
                            )
                            OutlinedTextField(
                                value = maxPriceText,
                                onValueChange = {
                                    if (CatalogFilterValidator.allowsPriceInput(it))
                                        maxPriceText = it
                                },
                                singleLine = true,
                                isError = maxInvalid || rangeInverted,
                                label = {
                                    Text(stringResource(R.string.catalog_filters_price_max))
                                },
                                supportingText = {
                                    Text(stringResource(R.string.catalog_price_input_hint))
                                },
                                prefix = { Text("$") },
                                keyboardOptions =
                                    KeyboardOptions(
                                        keyboardType = KeyboardType.Decimal,
                                        imeAction = ImeAction.Done,
                                    ),
                                modifier = Modifier.weight(1f),
                                shape = MaterialTheme.shapes.medium,
                                colors = jamFieldColors(),
                            )
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(JamSpacing.Small)) {
                        PrimaryButton(
                            text = stringResource(R.string.catalog_filters_apply),
                            onClick = {
                                onApply(selectedColorId, selectedSizeId, minParsed, maxParsed)
                            },
                            enabled = canApply,
                        )
                        TextButton(
                            onClick = onClear,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) {
                            Text(stringResource(R.string.catalog_filters_clear))
                        }
                    }
                    Spacer(Modifier.height(JamSpacing.Large))
                }
                BottomFeedbackHost(Modifier.align(Alignment.BottomCenter))
            }
        }
    }
}

@Composable
private fun ColorSwatchDot(hex: String) {
    val swatchColor = remember(hex) { parseHexColorOrFallback(hex) }
    Box(
        modifier =
            Modifier.size(16.dp)
                .clip(CircleShape)
                .background(swatchColor)
                .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
    )
}

private fun parseHexColorOrFallback(hex: String): Color {
    val clean = hex.removePrefix("#")
    val rgb = clean.toLongOrNull(16) ?: return Color.Transparent
    return if (clean.length == 6) Color(0xFF000000L or rgb) else Color.Transparent
}

private fun formatCentsForInput(cents: Long?): String {
    if (cents == null) return ""
    val pesos = cents / 100L
    val rem = cents % 100L
    return if (rem == 0L) pesos.toString() else "$pesos.${rem.toString().padStart(2, '0')}"
}

@Preview(showBackground = true, widthDp = 390, heightDp = 844)
@Preview(name = "Tablet", showBackground = true, widthDp = 800, heightDp = 1000)
@Preview(
    name = "Texto grande",
    showBackground = true,
    widthDp = 320,
    heightDp = 568,
    fontScale = 2f,
)
@Composable
fun CatalogScreenPreview() {
    ClusterJAMClientTheme {
        CatalogScreen(
            state =
                CatalogListUiState(
                    status = CatalogListStatus.CONTENT,
                    references =
                        CatalogReferences(
                            types =
                                listOf(
                                    GarmentType(1, "Manga corta"),
                                    GarmentType(2, "Manga larga"),
                                    GarmentType(3, "Sudadera"),
                                ),
                            sizes = listOf(GarmentSize(1, "S", 10), GarmentSize(2, "M", 20)),
                            colors =
                                listOf(
                                    GarmentColor(1, "Negro", "#000000"),
                                    GarmentColor(2, "Blanco", "#FFFFFF"),
                                ),
                        ),
                    items =
                        listOf(
                            ProductCard(
                                id = "11111111-1111-4111-8111-111111111111",
                                typeId = 1,
                                name = "Playera Manga Corta Clásica",
                                basePriceFromCents = 22_000L,
                                currency = "MXN",
                                available = true,
                                cover = null,
                            ),
                            ProductCard(
                                id = "22222222-2222-4222-8222-222222222222",
                                typeId = 3,
                                name = "Sudadera Con Capucha",
                                basePriceFromCents = 45_000L,
                                currency = "MXN",
                                available = false,
                                cover = null,
                            ),
                        ),
                ),
        )
    }
}
