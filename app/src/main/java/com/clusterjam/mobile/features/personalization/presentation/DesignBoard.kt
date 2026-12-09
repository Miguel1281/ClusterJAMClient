package com.clusterjam.mobile.features.personalization.presentation

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import com.clusterjam.mobile.R
import com.clusterjam.mobile.features.personalization.domain.*

@Composable
internal fun DesignBoard(
    state: PersonalizationUiState,
    imageLoader: ImageLoader?,
    resolve: suspend (DesignSelection) -> Result<SignedDesignImage>,
    onZone: (String) -> Unit,
    onMove: (String, String) -> Unit,
) {
    val template = state.template ?: return
    val dimensions = template.dimensions(state.side)
    val zones = template.zones.filter { it.side == state.side }
    val density = LocalDensity.current
    val accent = MaterialTheme.colorScheme.primary
    var dragFrom by remember(template.id, state.side) { mutableStateOf<String?>(null) }
    var dragPoint by remember(template.id, state.side) { mutableStateOf(Offset.Zero) }
    val currentMove by rememberUpdatedState(onMove)
    BoxWithConstraints(
        Modifier.fillMaxWidth()
            .height(330.dp)
            .background(Color(0xFFF0EDE7), RoundedCornerShape(20.dp))
            .padding(18.dp),
        contentAlignment = Alignment.Center,
    ) {
        val ratio = (dimensions.width / dimensions.height).toFloat()
        val width = minOf(maxWidth, maxHeight * ratio)
        val height = width / ratio
        val scale = with(density) { width.toPx() } / dimensions.width
        fun hit(point: Offset) = zones.find {
            point.x / scale >= it.x &&
                point.x / scale <= it.x + it.width &&
                point.y / scale >= it.y &&
                point.y / scale <= it.y + it.height
        }
        Box(
            Modifier.width(width).height(height).testTag("designBoard").pointerInput(
                template.id,
                state.side,
                state.selections,
                state.editable,
                width,
                height,
            ) {
                if (state.editable)
                    detectDragGesturesAfterLongPress(
                        onDragStart = { point ->
                            dragPoint = point
                            dragFrom =
                                hit(point)?.id?.takeIf { id ->
                                    state.selections.any { it.zoneId == id }
                                }
                        },
                        onDrag = { change, delta ->
                            if (dragFrom != null) {
                                change.consume()
                                dragPoint += delta
                            }
                        },
                        onDragEnd = {
                            val from = dragFrom
                            val to = hit(dragPoint)
                            if (from != null && to != null) currentMove(from, to.id)
                            dragFrom = null
                        },
                        onDragCancel = { dragFrom = null },
                    )
            },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                // A schematic outline, never presented as the real garment photograph.
                val w = size.width
                val h = size.height
                val shirt =
                    Path().apply {
                        moveTo(w * .30f, h * .08f)
                        lineTo(w * .39f, h * .045f)
                        cubicTo(w * .43f, h * .15f, w * .57f, h * .15f, w * .61f, h * .045f)
                        lineTo(w * .70f, h * .08f)
                        lineTo(w * .98f, h * .23f)
                        lineTo(w * .86f, h * .43f)
                        lineTo(w * .75f, h * .35f)
                        lineTo(w * .75f, h * .96f)
                        lineTo(w * .25f, h * .96f)
                        lineTo(w * .25f, h * .35f)
                        lineTo(w * .14f, h * .43f)
                        lineTo(w * .02f, h * .23f)
                        close()
                    }
                drawPath(shirt, Color(0xFFFAF9F6))
                drawPath(shirt, Color(0xFFD5CFC5), style = Stroke(2.dp.toPx()))
                zones.forEach { zone ->
                    val target = dragFrom != null && hit(dragPoint)?.id == zone.id
                    drawRect(
                        if (target) accent.copy(alpha = .12f) else Color.Transparent,
                        Offset((zone.x * scale).toFloat(), (zone.y * scale).toFloat()),
                        Size((zone.width * scale).toFloat(), (zone.height * scale).toFloat()),
                    )
                    drawRect(
                        if (zone.id == state.selectedZoneId || target) accent
                        else Color(0xFFB7B0A4),
                        Offset((zone.x * scale).toFloat(), (zone.y * scale).toFloat()),
                        Size((zone.width * scale).toFloat(), (zone.height * scale).toFloat()),
                        style =
                            Stroke(
                                if (zone.id == state.selectedZoneId) 2.dp.toPx() else 1.dp.toPx(),
                                pathEffect =
                                    PathEffect.dashPathEffect(
                                        floatArrayOf(7.dp.toPx(), 5.dp.toPx()),
                                    ),
                            ),
                    )
                }
                if (dragFrom != null) drawCircle(accent.copy(alpha = .4f), 12.dp.toPx(), dragPoint)
            }
            zones.forEachIndexed { index, zone ->
                val x = width * (zone.x / dimensions.width).toFloat()
                val y = height * (zone.y / dimensions.height).toFloat()
                val app = state.selections.find { it.zoneId == zone.id }
                Box(
                    Modifier.offset(x, y)
                        .width(width * (zone.width / dimensions.width).toFloat())
                        .height(height * (zone.height / dimensions.height).toFloat())
                        .clickable(
                            enabled = !state.busy,
                            role = Role.RadioButton,
                            onClick = { onZone(zone.id) },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    val selectedSize = zone.sizes.find { it.id == app?.zoneSizeId }
                    if (app != null && selectedSize != null) {
                        Box(
                            Modifier.width(
                                    width * (selectedSize.widthMm / dimensions.width).toFloat(),
                                )
                                .height(
                                    height * (selectedSize.heightMm / dimensions.height).toFloat(),
                                ),
                        ) {
                            DesignImage(
                                app.fileId ?: app.printVersionId.orEmpty(),
                                stringResource(R.string.design_artwork),
                                imageLoader,
                                { resolve(app) },
                                Modifier.fillMaxSize(),
                            )
                        }
                    } else
                        Text(
                            "${index+1}",
                            style = MaterialTheme.typography.labelLarge,
                            color = Color(0xFF7C7469),
                        )
                }
            }
        }
    }
}
