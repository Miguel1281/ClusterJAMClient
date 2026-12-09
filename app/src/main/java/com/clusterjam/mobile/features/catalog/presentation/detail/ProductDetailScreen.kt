package com.clusterjam.mobile.features.catalog.presentation.detail

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import com.clusterjam.mobile.R
import com.clusterjam.mobile.core.ui.components.FeedbackTone
import com.clusterjam.mobile.core.ui.components.JamPanel
import com.clusterjam.mobile.core.ui.components.PrimaryButton
import com.clusterjam.mobile.core.ui.components.StatusMessage
import com.clusterjam.mobile.core.ui.theme.ClusterJAMClientTheme
import com.clusterjam.mobile.core.ui.theme.JamColors
import com.clusterjam.mobile.core.ui.theme.JamSpacing
import com.clusterjam.mobile.features.catalog.domain.formatting.MxnPriceFormatter
import com.clusterjam.mobile.features.catalog.domain.model.CatalogReferences
import com.clusterjam.mobile.features.catalog.domain.model.GarmentColor
import com.clusterjam.mobile.features.catalog.domain.model.GarmentSize
import com.clusterjam.mobile.features.catalog.domain.model.GarmentType
import com.clusterjam.mobile.features.catalog.domain.model.PhotoLinks
import com.clusterjam.mobile.features.catalog.domain.model.PhotoReference
import com.clusterjam.mobile.features.catalog.domain.model.PhotoSide
import com.clusterjam.mobile.features.catalog.domain.model.PhotoSlot
import com.clusterjam.mobile.features.catalog.domain.model.ProductVariant
import com.clusterjam.mobile.features.catalog.presentation.components.CatalogPhotoImage
import java.util.Locale

@Composable
fun ProductDetailScreen(
    state: ProductDetailUiState,
    imageLoader: ImageLoader? = null,
    onResolvePhotoLinks: suspend (PhotoSlot, Boolean) -> Result<PhotoLinks> = { _, _ ->
        Result.failure(IllegalStateException("Photo loader unavailable"))
    },
    onSelectColor: (Int) -> Unit = {},
    onSelectSize: (Int) -> Unit = {},
    onSelectSide: (PhotoSide) -> Unit = {},
    onLoadMoreVariants: () -> Unit = {},
    onRetry: () -> Unit = {},
    onBack: () -> Unit = {},
    onPersonalize: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = JamSpacing.ContentWidth).fillMaxSize(),
        ) {
            DetailTopBar(onBack = onBack)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            when (state.status) {
                ProductDetailStatus.IDLE,
                ProductDetailStatus.LOADING -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(JamSpacing.Medium),
                        ) {
                            CircularProgressIndicator()
                            Text(
                                stringResource(R.string.catalog_detail_loading),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                ProductDetailStatus.NOT_FOUND -> {
                    Column(
                        Modifier.fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(JamSpacing.Page),
                        verticalArrangement = Arrangement.Center,
                    ) {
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
                                    stringResource(R.string.catalog_detail_not_found_title),
                                    style = MaterialTheme.typography.titleLarge,
                                )
                                Text(
                                    stringResource(R.string.catalog_detail_not_found_body),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                PrimaryButton(
                                    text = stringResource(R.string.catalog_detail_back),
                                    onClick = onBack,
                                )
                            }
                        }
                    }
                }
                ProductDetailStatus.ERROR -> {
                    Column(
                        Modifier.fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(JamSpacing.Page),
                        verticalArrangement = Arrangement.spacedBy(JamSpacing.Large),
                    ) {
                        StatusMessage(
                            message =
                                state.error?.resolve(context)
                                    ?: stringResource(R.string.auth_error_unexpected),
                            tone = FeedbackTone.Error,
                        )
                        PrimaryButton(
                            text = stringResource(R.string.auth_retry),
                            onClick = onRetry,
                        )
                    }
                }
                ProductDetailStatus.CONTENT -> {
                    DetailContent(
                        state = state,
                        imageLoader = imageLoader,
                        onResolvePhotoLinks = onResolvePhotoLinks,
                        onSelectColor = onSelectColor,
                        onSelectSize = onSelectSize,
                        onSelectSide = onSelectSide,
                        onLoadMoreVariants = onLoadMoreVariants,
                        onPersonalize = onPersonalize,
                    )
                }
            }
        }
    }
}

@Composable
private fun DetailTopBar(onBack: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .padding(horizontal = JamSpacing.Medium, vertical = JamSpacing.Small),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(
            onClick = onBack,
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            Icon(
                painterResource(R.drawable.ic_arrow_back),
                contentDescription = null,
                modifier = Modifier.size(JamSpacing.Icon),
            )
            Spacer(Modifier.size(JamSpacing.Small))
            Text(
                stringResource(R.string.catalog_detail_back),
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailContent(
    state: ProductDetailUiState,
    imageLoader: ImageLoader?,
    onResolvePhotoLinks: suspend (PhotoSlot, Boolean) -> Result<PhotoLinks>,
    onSelectColor: (Int) -> Unit,
    onSelectSize: (Int) -> Unit,
    onSelectSide: (PhotoSide) -> Unit,
    onLoadMoreVariants: () -> Unit,
    onPersonalize: (() -> Unit)?,
) {
    val context = LocalContext.current
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(JamSpacing.Page),
        verticalArrangement = Arrangement.spacedBy(JamSpacing.Page),
    ) {
        JamPanel {
            Column(
                Modifier.padding(JamSpacing.Medium),
                verticalArrangement = Arrangement.spacedBy(JamSpacing.Medium),
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.background,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp).aspectRatio(1f),
                ) {
                    CatalogPhotoImage(
                        photo = state.activePhoto,
                        imageLoader = imageLoader,
                        resolveLinks = onResolvePhotoLinks,
                        preferThumbnail = false,
                        contentDescription = state.productName,
                        placeholderIconSize = 72.dp,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                if (state.hasFrontPhoto || state.hasBackPhoto) {
                    PhotoSideToggle(
                        selectedSide = state.activePhoto?.side ?: state.selectedSide,
                        hasFront = state.hasFrontPhoto,
                        hasBack = state.hasBackPhoto,
                        onSelectSide = onSelectSide,
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(JamSpacing.Small)) {
            state.typeName?.let { typeLabel ->
                Text(
                    typeLabel.uppercase(Locale.ROOT),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                state.productName,
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.semantics { heading() },
            )
            val selectedVariant = state.selectedVariant
            val priceText =
                when {
                    selectedVariant != null ->
                        MxnPriceFormatter.format(
                            selectedVariant.basePriceCents,
                            selectedVariant.currency,
                        )
                    state.minPriceCents != null ->
                        "${stringResource(R.string.catalog_from_price)} ${
                            MxnPriceFormatter.format(state.minPriceCents!!, state.currency)
                        }"
                    else -> ""
                }
            if (priceText.isNotEmpty()) {
                Text(priceText, style = MaterialTheme.typography.titleLarge)
            }
            AvailabilityBadge(variant = selectedVariant)
        }

        if (state.colorOptions.isNotEmpty()) {
            JamPanel {
                Column(
                    Modifier.fillMaxWidth().padding(JamSpacing.Large),
                    verticalArrangement = Arrangement.spacedBy(JamSpacing.Medium),
                ) {
                    val activeColorName =
                        state.selectedColorOption?.let { option ->
                            option.name
                                ?: stringResource(
                                    R.string.catalog_detail_color_fallback,
                                    option.colorId,
                                )
                        }
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(R.string.catalog_detail_color),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        if (activeColorName != null) {
                            Text(
                                activeColorName,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(JamSpacing.Small),
                        verticalArrangement = Arrangement.spacedBy(JamSpacing.Small),
                    ) {
                        state.colorOptions.forEach { option ->
                            ColorSwatchButton(
                                option = option,
                                selected = option.colorId == state.selectedColorId,
                                onClick = { onSelectColor(option.colorId) },
                            )
                        }
                    }
                }
            }
        }

        if (state.sizeOptions.isNotEmpty()) {
            JamPanel {
                Column(
                    Modifier.fillMaxWidth().padding(JamSpacing.Large),
                    verticalArrangement = Arrangement.spacedBy(JamSpacing.Medium),
                ) {
                    Text(
                        stringResource(R.string.catalog_detail_size),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(JamSpacing.Small),
                        verticalArrangement = Arrangement.spacedBy(JamSpacing.Small),
                    ) {
                        state.sizeOptions.forEach { option ->
                            val label =
                                option.code
                                    ?: stringResource(
                                        R.string.catalog_detail_size_fallback,
                                        option.sizeId,
                                    )
                            val isSelected = option.sizeId == state.selectedSizeId
                            FilterChip(
                                selected = isSelected,
                                enabled = option.availableForColor,
                                onClick = { onSelectSize(option.sizeId) },
                                label = { Text(label) },
                                modifier =
                                    Modifier.heightIn(min = 48.dp)
                                        .alpha(
                                            if (option.availableForColor && !option.inStockForColor)
                                                0.6f
                                            else 1f,
                                        ),
                                shape = MaterialTheme.shapes.small,
                                colors =
                                    FilterChipDefaults.filterChipColors(
                                        containerColor = MaterialTheme.colorScheme.surface,
                                        labelColor = MaterialTheme.colorScheme.onSurface,
                                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                        disabledContainerColor =
                                            MaterialTheme.colorScheme.surfaceVariant,
                                        disabledLabelColor =
                                            MaterialTheme.colorScheme.onSurfaceVariant,
                                    ),
                            )
                        }
                    }
                }
            }
        }

        if (state.hasMoreVariants || state.isLoadingMoreVariants || state.loadMoreError != null) {
            Column(
                Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(JamSpacing.Small),
            ) {
                state.loadMoreError?.let { error ->
                    StatusMessage(error.resolve(context), FeedbackTone.Error)
                }
                if (state.isLoadingMoreVariants) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                    Text(
                        stringResource(R.string.catalog_detail_loading_more_variants),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else if (state.hasMoreVariants) {
                    OutlinedButton(
                        onClick = onLoadMoreVariants,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.catalog_detail_load_more_variants))
                    }
                }
            }
        }

        onPersonalize?.let { personalize ->
            PrimaryButton(
                text = stringResource(R.string.design_personalize),
                onClick = personalize,
                enabled = state.selectedVariant != null,
            )
        }
        val description = state.description
        val sku = state.selectedVariant?.sku
        if (!description.isNullOrBlank() || !sku.isNullOrBlank()) {
            JamPanel {
                Column(
                    Modifier.fillMaxWidth().padding(JamSpacing.Large),
                    verticalArrangement = Arrangement.spacedBy(JamSpacing.Medium),
                ) {
                    if (!description.isNullOrBlank()) {
                        Text(
                            stringResource(R.string.catalog_detail_description),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            description,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    if (!sku.isNullOrBlank()) {
                        if (!description.isNullOrBlank()) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                        Text(
                            stringResource(R.string.catalog_detail_sku, sku),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(JamSpacing.Large))
    }
}

@Composable
private fun PhotoSideToggle(
    selectedSide: PhotoSide,
    hasFront: Boolean,
    hasBack: Boolean,
    onSelectSide: (PhotoSide) -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(JamSpacing.ExtraSmall),
            horizontalArrangement = Arrangement.spacedBy(JamSpacing.ExtraSmall),
        ) {
            SideSegmentButton(
                label = stringResource(R.string.catalog_detail_photo_front),
                selected = selectedSide == PhotoSide.FRONT,
                enabled = hasFront,
                onClick = { onSelectSide(PhotoSide.FRONT) },
                modifier = Modifier.weight(1f),
            )
            SideSegmentButton(
                label = stringResource(R.string.catalog_detail_photo_back),
                selected = selectedSide == PhotoSide.BACK,
                enabled = hasBack,
                onClick = { onSelectSide(PhotoSide.BACK) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun SideSegmentButton(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = MaterialTheme.shapes.extraSmall,
        color = if (selected) MaterialTheme.colorScheme.surface else Color.Transparent,
        border =
            if (selected) BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant) else null,
        modifier = modifier.heightIn(min = 44.dp),
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(JamSpacing.Small)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color =
                    when {
                        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                        selected -> MaterialTheme.colorScheme.onSurface
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
            )
        }
    }
}

@Composable
private fun AvailabilityBadge(variant: ProductVariant?) {
    val (background, foreground, label) =
        when {
            variant == null ->
                Triple(
                    MaterialTheme.colorScheme.surfaceVariant,
                    MaterialTheme.colorScheme.onSurfaceVariant,
                    stringResource(R.string.catalog_detail_select_combination),
                )
            variant.isAvailable ->
                Triple(
                    JamColors.SuccessBackground,
                    JamColors.Success,
                    stringResource(
                        R.string.catalog_detail_available_count,
                        variant.availableQuantity,
                    ),
                )
            else ->
                Triple(
                    MaterialTheme.colorScheme.surfaceVariant,
                    MaterialTheme.colorScheme.onSurfaceVariant,
                    stringResource(R.string.catalog_detail_out_of_stock),
                )
        }
    Surface(color = background, shape = MaterialTheme.shapes.extraSmall) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = foreground,
            modifier =
                Modifier.padding(horizontal = JamSpacing.Medium, vertical = JamSpacing.ExtraSmall),
        )
    }
}

@Composable
private fun ColorSwatchButton(
    option: ColorOption,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val label =
        option.name ?: stringResource(R.string.catalog_detail_color_fallback, option.colorId)
    val swatchColor = remember(option.hex) { parseDetailHexColor(option.hex) }
    val ringColor = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent

    Box(
        contentAlignment = Alignment.Center,
        modifier =
            Modifier.size(48.dp)
                .clip(CircleShape)
                .clickable(role = Role.RadioButton, onClick = onClick)
                .semantics {
                    contentDescription = label
                    this.selected = selected
                },
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier =
                Modifier.size(38.dp)
                    .border(2.dp, ringColor, CircleShape)
                    .padding(4.dp)
                    .alpha(if (option.hasStock) 1f else 0.5f),
        ) {
            Box(
                modifier =
                    Modifier.fillMaxSize()
                        .clip(CircleShape)
                        .background(swatchColor)
                        .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
            )
        }
    }
}

private fun parseDetailHexColor(hex: String?): Color {
    if (hex.isNullOrBlank()) return Color.Transparent
    val clean = hex.removePrefix("#")
    val rgb = clean.toLongOrNull(16) ?: return Color.Transparent
    return if (clean.length == 6) Color(0xFF000000L or rgb) else Color.Transparent
}

@Preview(showBackground = true, widthDp = 390, heightDp = 844)
@Preview(
    name = "Texto grande",
    showBackground = true,
    widthDp = 320,
    heightDp = 568,
    fontScale = 2f,
)
@Composable
fun ProductDetailScreenPreview() {
    val productId = "11111111-1111-4111-8111-111111111111"
    ClusterJAMClientTheme {
        ProductDetailScreen(
            state =
                ProductDetailUiState(
                    productId = productId,
                    status = ProductDetailStatus.CONTENT,
                    productName = "Playera Manga Corta Clásica",
                    typeName = "Manga corta",
                    description = "Algodón peinado 100%, corte regular ideal para impresión DTF.",
                    references =
                        CatalogReferences(
                            types = listOf(GarmentType(1, "Manga corta")),
                            sizes =
                                listOf(
                                    GarmentSize(1, "S", 10),
                                    GarmentSize(2, "M", 20),
                                    GarmentSize(3, "L", 30),
                                ),
                            colors =
                                listOf(
                                    GarmentColor(1, "Negro", "#000000"),
                                    GarmentColor(2, "Blanco", "#FFFFFF"),
                                ),
                        ),
                    variants =
                        listOf(
                            ProductVariant(
                                id = "v1",
                                productId = productId,
                                sizeId = 1,
                                colorId = 1,
                                sku = "CJ-MC-NEG-S",
                                basePriceCents = 22_000L,
                                currency = "MXN",
                                availableQuantity = 12,
                            ),
                            ProductVariant(
                                id = "v2",
                                productId = productId,
                                sizeId = 2,
                                colorId = 1,
                                sku = "CJ-MC-NEG-M",
                                basePriceCents = 22_000L,
                                currency = "MXN",
                                availableQuantity = 0,
                            ),
                            ProductVariant(
                                id = "v3",
                                productId = productId,
                                sizeId = 2,
                                colorId = 2,
                                sku = "CJ-MC-BLA-M",
                                basePriceCents = 24_000L,
                                currency = "MXN",
                                availableQuantity = 5,
                            ),
                        ),
                    photos =
                        listOf(
                            PhotoReference(productId, 1, PhotoSide.FRONT),
                            PhotoReference(productId, 1, PhotoSide.BACK),
                        ),
                    selectedColorId = 1,
                    selectedSizeId = 1,
                    selectedSide = PhotoSide.FRONT,
                ),
        )
    }
}
