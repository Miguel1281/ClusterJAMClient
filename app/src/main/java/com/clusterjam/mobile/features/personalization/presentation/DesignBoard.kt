package com.clusterjam.mobile.features.personalization.presentation

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import com.clusterjam.mobile.R
import com.clusterjam.mobile.features.personalization.domain.*

internal fun DrawScope.drawGarmentSilhouette(strokeWidthPx: Float) {
    val w = size.width
    val h = size.height
    val shirt =
        Path().apply {
            // The fixed templates include 350 mm wide back zones on a 500 mm canvas.
            // Keep the torso wider than that printable area, with visible fabric at either side.
            moveTo(w * .18f, h * .08f)
            lineTo(w * .39f, h * .045f)
            cubicTo(w * .43f, h * .15f, w * .57f, h * .15f, w * .61f, h * .045f)
            lineTo(w * .82f, h * .08f)
            lineTo(w * .98f, h * .23f)
            lineTo(w * .94f, h * .43f)
            lineTo(w * .88f, h * .35f)
            lineTo(w * .88f, h * .96f)
            lineTo(w * .12f, h * .96f)
            lineTo(w * .12f, h * .35f)
            lineTo(w * .06f, h * .43f)
            lineTo(w * .02f, h * .23f)
            close()
        }
    drawPath(shirt, Color(0xFFFAF9F6))
    drawPath(shirt, Color(0xFFD5CFC5), style = Stroke(strokeWidthPx))
}

/** Compact schematic preview used in the 2x2 fixed template picker. */
@Composable
internal fun TemplateMiniPreview(
    template: DesignTemplate,
    side: DesignSide,
    modifier: Modifier = Modifier,
) {
    val dimensions = template.dimensions(side)
    val zones = template.zones.filter { it.side == side }
    val zoneColor = MaterialTheme.colorScheme.error.copy(alpha = 0.75f)
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val ratio = (dimensions.width / dimensions.height).toFloat().coerceAtLeast(0.1f)
        val width = minOf(maxWidth, maxHeight * ratio)
        val height = width / ratio
        Canvas(Modifier.width(width).height(height)) {
            drawGarmentSilhouette(1.2.dp.toPx())
            val scale = size.width / dimensions.width.toFloat()
            zones.forEach { zone ->
                drawRect(
                    color = zoneColor,
                    topLeft = Offset((zone.x * scale).toFloat(), (zone.y * scale).toFloat()),
                    size = Size((zone.width * scale).toFloat(), (zone.height * scale).toFloat()),
                    style = Stroke(1.2.dp.toPx()),
                )
            }
        }
    }
}

@Composable
internal fun DesignBoard(
    state: PersonalizationUiState,
    imageLoader: ImageLoader?,
    resolve: suspend (DesignSelection) -> Result<SignedDesignImage>,
    onZone: (String) -> Unit,
    sideOverride: DesignSide? = null,
    interactive: Boolean = true,
    boardHeight: Dp = 330.dp,
    compact: Boolean = false,
) {
    val template = state.template ?: return
    val activeSide = sideOverride ?: state.side
    val dimensions = template.dimensions(activeSide)
    val zones = template.zones.filter { it.side == activeSide }
    val density = LocalDensity.current
    val zoneBorderActive = MaterialTheme.colorScheme.error

    BoxWithConstraints(
        Modifier.fillMaxWidth()
            .height(boardHeight)
            .background(Color(0xFFF0EDE7), RoundedCornerShape(20.dp))
            .padding(if (compact) 4.dp else if (interactive) 16.dp else 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        val ratio = (dimensions.width / dimensions.height).toFloat()
        val width = minOf(maxWidth, maxHeight * ratio)
        val height = width / ratio
        val widthPx = with(density) { width.toPx() }
        val scale = widthPx / dimensions.width

        val boardModifier =
            Modifier.width(width)
                .height(height)
                .then(if (interactive) Modifier.testTag("designBoard") else Modifier)

        Box(boardModifier) {
            Canvas(Modifier.fillMaxSize()) {
                drawGarmentSilhouette((if (compact) 1.dp else 2.dp).toPx())
                if (!compact)
                    zones.forEach { zone ->
                        val isSelected = interactive && zone.id == state.selectedZoneId
                        drawRect(
                            when {
                                isSelected -> zoneBorderActive
                                else -> Color(0xFFB7B0A4)
                            },
                            Offset((zone.x * scale).toFloat(), (zone.y * scale).toFloat()),
                            Size((zone.width * scale).toFloat(), (zone.height * scale).toFloat()),
                            style =
                                Stroke(
                                    if (isSelected) 2.dp.toPx() else 1.dp.toPx(),
                                    pathEffect =
                                        PathEffect.dashPathEffect(
                                            floatArrayOf(7.dp.toPx(), 5.dp.toPx()),
                                        ),
                                ),
                        )
                    }
            }

            // Accessible zone markers & empty zone numbers
            zones.forEachIndexed { index, zone ->
                val zx = width * (zone.x / dimensions.width).toFloat()
                val zy = height * (zone.y / dimensions.height).toFloat()
                val zw = width * (zone.width / dimensions.width).toFloat()
                val zh = height * (zone.height / dimensions.height).toFloat()
                val app = state.selections.find { it.zoneId == zone.id }
                Box(
                    Modifier.offset(zx, zy)
                        .width(zw)
                        .height(zh)
                        .then(
                            if (interactive)
                                Modifier.selectable(
                                    selected = zone.id == state.selectedZoneId,
                                    enabled = !state.busy,
                                    role = Role.RadioButton,
                                    onClick = { onZone(zone.id) },
                                )
                            else Modifier,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (app == null && interactive) {
                        Text(
                            "${index + 1}",
                            style = MaterialTheme.typography.labelLarge,
                            color = Color(0xFF7C7469),
                        )
                    }
                }
            }

            // Placed images with true uniform-scale mm transform (no clipping of out-of-bounds)
            zones.forEach { zone ->
                val app = state.selections.find { it.zoneId == zone.id } ?: return@forEach
                val sizeObj = zone.sizes.find { it.id == app.zoneSizeId } ?: zone.defaultSize
                val sourceKey = app.fileId ?: app.printVersionId.orEmpty()
                val geometry = state.imageGeometries[sourceKey]
                val effectiveTransform =
                    app.transform
                        ?: state.analysis?.applications?.find { it.zoneId == zone.id }?.placement
                        ?: ImageTransformGeometry.initialTransform(
                            zone = zone,
                            size = sizeObj,
                            geometry = geometry,
                            scalePreset = TransformSizePreset.LARGE,
                        )

                val leftDp =
                    width *
                        ((effectiveTransform.centerX - effectiveTransform.width / 2.0) /
                                dimensions.width)
                            .toFloat()
                val topDp =
                    height *
                        ((effectiveTransform.centerY - effectiveTransform.height / 2.0) /
                                dimensions.height)
                            .toFloat()
                val imgWidthDp = width * (effectiveTransform.width / dimensions.width).toFloat()
                val imgHeightDp = height * (effectiveTransform.height / dimensions.height).toFloat()

                Box(
                    Modifier.offset(leftDp, topDp)
                        .width(imgWidthDp)
                        .height(imgHeightDp)
                        .graphicsLayer { rotationZ = effectiveTransform.rotation.toFloat() },
                ) {
                    DesignImage(
                        imageKey = sourceKey,
                        description = stringResource(R.string.design_artwork),
                        loader = imageLoader,
                        resolve = { resolve(app) },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
}
