package com.clusterjam.mobile.features.personalization.presentation

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import com.clusterjam.mobile.R
import com.clusterjam.mobile.features.personalization.domain.*

@Composable
internal fun SavedDesignThumbnail(
    design: SavedDesign,
    images: DesignImages,
    modifier: Modifier = Modifier,
) {
    var preview by remember(design.id, design.version) { mutableStateOf<GarmentPreview?>(null) }
    var loading by remember(design.id, design.version) { mutableStateOf(true) }
    val load by rememberUpdatedState(images.thumbnail)
    LaunchedEffect(design.id, design.version) {
        loading = true
        preview = load(design).getOrNull()
        loading = false
    }
    GarmentThumbnail(preview, images.loader, images.artwork, modifier, loading)
}

@Composable
internal fun GarmentThumbnail(
    preview: GarmentPreview?,
    imageLoader: ImageLoader?,
    resolve: suspend (DesignSelection) -> Result<SignedDesignImage>,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
) {
    BoxWithConstraints(
        modifier.background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(14.dp)),
        contentAlignment = Alignment.Center,
    ) {
        if (preview == null) {
            if (loading) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            } else {
                Column(Modifier.padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Canvas(Modifier.size(36.dp)) { drawGarmentSilhouette(1.dp.toPx()) }
                    Text(
                        stringResource(R.string.design_thumbnail_unavailable),
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        } else {
            val boardHeight = (maxHeight - 20.dp).coerceAtLeast(1.dp)
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                preview.sides.forEach { side ->
                    Column(
                        Modifier.weight(1f).testTag("garmentThumbnail_$side"),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        DesignBoard(
                            state =
                                PersonalizationUiState(
                                    template = preview.template,
                                    selections = preview.selections,
                                    imageGeometries = preview.imageGeometries,
                                ),
                            imageLoader = imageLoader,
                            resolve = resolve,
                            onZone = {},
                            sideOverride = side,
                            interactive = false,
                            boardHeight = boardHeight,
                            compact = true,
                        )
                        Text(
                            stringResource(
                                if (side == DesignSide.FRONT) R.string.design_front
                                else R.string.design_back_side,
                            ),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
        }
    }
}
