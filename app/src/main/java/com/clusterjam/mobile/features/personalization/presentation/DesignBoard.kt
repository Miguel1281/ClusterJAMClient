package com.clusterjam.mobile.features.personalization.presentation

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import com.clusterjam.mobile.R
import com.clusterjam.mobile.features.personalization.domain.*
import kotlin.math.atan2
import kotlin.math.hypot

private fun DrawScope.drawGarmentSilhouette(strokeWidthPx: Float) {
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
    onMove: (String, String) -> Unit,
    onTransformCommit: (ImageTransform) -> Unit = {},
    onImageGeometry: (String, Int, Int) -> Unit = { _, _, _ -> },
    sideOverride: DesignSide? = null,
    interactive: Boolean = true,
    boardHeight: Dp = 330.dp,
) {
    val template = state.template ?: return
    val activeSide = sideOverride ?: state.side
    val dimensions = template.dimensions(activeSide)
    val zones = template.zones.filter { it.side == activeSide }
    val density = LocalDensity.current
    val accent = MaterialTheme.colorScheme.primary
    val zoneBorderActive = MaterialTheme.colorScheme.error

    var dragFrom by remember(template.id, activeSide) { mutableStateOf<String?>(null) }
    var dragPoint by remember(template.id, activeSide) { mutableStateOf(Offset.Zero) }
    var liveTransform by
        remember(template.id, activeSide, state.selectedZoneId, state.selectedApplication) {
            mutableStateOf<ImageTransform?>(null)
        }
    val currentState by rememberUpdatedState(state)
    val currentOnZone by rememberUpdatedState(onZone)
    val currentMove by rememberUpdatedState(onMove)
    val currentCommit by rememberUpdatedState(onTransformCommit)

    BoxWithConstraints(
        Modifier.fillMaxWidth()
            .height(boardHeight)
            .background(Color(0xFFF0EDE7), RoundedCornerShape(20.dp))
            .padding(if (interactive) 16.dp else 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        val ratio = (dimensions.width / dimensions.height).toFloat()
        val width = minOf(maxWidth, maxHeight * ratio)
        val height = width / ratio
        val widthPx = with(density) { width.toPx() }
        val scale = widthPx / dimensions.width

        fun hit(point: Offset) = zones.find {
            point.x / scale >= it.x &&
                point.x / scale <= it.x + it.width &&
                point.y / scale >= it.y &&
                point.y / scale <= it.y + it.height
        }

        val boardModifier =
            Modifier.width(width)
                .height(height)
                .then(
                    if (interactive)
                        Modifier.testTag("designBoard").pointerInput(
                            template.id,
                            activeSide,
                            width,
                            height,
                        ) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                if (down.isConsumed) return@awaitEachGesture
                                val snapshot = currentState
                                val startPos = down.position
                                val startZone = hit(startPos)
                                val startApp = startZone?.let { z ->
                                    snapshot.selections.find { it.zoneId == z.id }
                                }
                                val isSelectedOccupied =
                                    snapshot.editable &&
                                        startZone != null &&
                                        startApp != null &&
                                        startZone.id == snapshot.selectedZoneId
                                val canLongPressMove =
                                    snapshot.editable && startZone != null && startApp != null

                                var mode: String? = null
                                var panTransform: ImageTransform? = null
                                var lastPos = startPos

                                val preLongPress =
                                    withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                                        while (true) {
                                            val event = awaitPointerEvent()
                                            val change =
                                                event.changes.firstOrNull { it.id == down.id }
                                                    ?: return@withTimeoutOrNull "CANCEL"
                                            if (!change.pressed) {
                                                return@withTimeoutOrNull "TAP"
                                            }
                                            val elapsed = change.uptimeMillis - down.uptimeMillis
                                            if (
                                                elapsed >= viewConfiguration.longPressTimeoutMillis
                                            ) {
                                                if (canLongPressMove && startZone != null) {
                                                    mode = "MOVE"
                                                    dragFrom = startZone.id
                                                    dragPoint = change.position
                                                    lastPos = change.position
                                                    change.consume()
                                                    return@withTimeoutOrNull "MOVE"
                                                }
                                                return@withTimeoutOrNull "CANCEL"
                                            }
                                            val dist = (change.position - startPos).getDistance()
                                            if (dist > viewConfiguration.touchSlop) {
                                                if (
                                                    isSelectedOccupied &&
                                                        startZone != null &&
                                                        startApp != null
                                                ) {
                                                    mode = "PAN"
                                                    val sizeObj =
                                                        startZone.sizes.find {
                                                            it.id == startApp.zoneSizeId
                                                        } ?: startZone.defaultSize
                                                    val sourceKey =
                                                        startApp.fileId
                                                            ?: startApp.printVersionId.orEmpty()
                                                    val geo =
                                                        snapshot.imageGeometries[sourceKey]
                                                            ?: startApp.transform?.let(
                                                                ::transformAspectGeometry,
                                                            )
                                                    val initial =
                                                        liveTransform
                                                            ?: startApp.transform
                                                            ?: snapshot.analysis
                                                                ?.applications
                                                                ?.find { it.zoneId == startZone.id }
                                                                ?.placement
                                                            ?: ImageTransformGeometry
                                                                .initialTransform(
                                                                    startZone,
                                                                    sizeObj,
                                                                    geo,
                                                                    TransformSizePreset.LARGE,
                                                                )
                                                    val delta = change.position - startPos
                                                    val next =
                                                        ImageTransformGeometry.moveBy(
                                                            initial,
                                                            dxMm = delta.x / scale,
                                                            dyMm = delta.y / scale,
                                                            zone = startZone,
                                                            size = sizeObj,
                                                        )
                                                    panTransform = next
                                                    liveTransform = next
                                                    lastPos = change.position
                                                    change.consume()
                                                }
                                                return@withTimeoutOrNull "DRAG"
                                            }
                                        }
                                    }

                                when (preLongPress) {
                                    "TAP" -> {
                                        if (!snapshot.busy && startZone != null)
                                            currentOnZone(startZone.id)
                                        return@awaitEachGesture
                                    }
                                    "CANCEL" -> return@awaitEachGesture
                                    "MOVE" -> Unit
                                    null -> {
                                        if (canLongPressMove && startZone != null) {
                                            mode = "MOVE"
                                            dragFrom = startZone.id
                                            dragPoint = startPos
                                        } else {
                                            return@awaitEachGesture
                                        }
                                    }
                                }

                                val activeMode = mode ?: return@awaitEachGesture
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change =
                                        event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) {
                                        if (activeMode == "MOVE") {
                                            val from = dragFrom
                                            val to = hit(dragPoint)
                                            if (from != null && to != null) currentMove(from, to.id)
                                            dragFrom = null
                                        } else if (activeMode == "PAN") {
                                            panTransform?.let(currentCommit)
                                            liveTransform = null
                                        }
                                        break
                                    }
                                    val delta = change.position - lastPos
                                    lastPos = change.position
                                    change.consume()
                                    if (activeMode == "MOVE") {
                                        dragPoint = change.position
                                    } else if (
                                        activeMode == "PAN" && startZone != null && startApp != null
                                    ) {
                                        val cur = panTransform ?: continue
                                        val sizeObj =
                                            startZone.sizes.find { it.id == startApp.zoneSizeId }
                                                ?: startZone.defaultSize
                                        val next =
                                            ImageTransformGeometry.moveBy(
                                                cur,
                                                dxMm = delta.x / scale,
                                                dyMm = delta.y / scale,
                                                zone = startZone,
                                                size = sizeObj,
                                            )
                                        panTransform = next
                                        liveTransform = next
                                    }
                                }
                            }
                        }
                    else Modifier,
                )

        Box(boardModifier) {
            Canvas(Modifier.fillMaxSize()) {
                drawGarmentSilhouette(2.dp.toPx())
                zones.forEach { zone ->
                    val isSelected = interactive && zone.id == state.selectedZoneId
                    val target = interactive && dragFrom != null && hit(dragPoint)?.id == zone.id
                    drawRect(
                        if (target) accent.copy(alpha = .12f) else Color.Transparent,
                        Offset((zone.x * scale).toFloat(), (zone.y * scale).toFloat()),
                        Size((zone.width * scale).toFloat(), (zone.height * scale).toFloat()),
                    )
                    drawRect(
                        when {
                            target -> accent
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
                if (interactive && dragFrom != null)
                    drawCircle(accent.copy(alpha = .4f), 12.dp.toPx(), dragPoint)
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
                                Modifier.semantics {
                                    role = Role.RadioButton
                                    onClick {
                                        if (!state.busy) onZone(zone.id)
                                        true
                                    }
                                }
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
                val geometry =
                    state.imageGeometries[sourceKey]
                        ?: app.transform?.let { transformAspectGeometry(it) }
                val isSelected = interactive && zone.id == state.selectedZoneId
                val effectiveTransform =
                    (if (isSelected) liveTransform else null)
                        ?: app.transform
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
                        onIntrinsicSize = { w, h -> onImageGeometry(sourceKey, w, h) },
                    )

                    if (isSelected && state.editable) {
                        Canvas(Modifier.fillMaxSize()) {
                            drawRect(color = accent, style = Stroke(1.5.dp.toPx()))
                        }
                        // Corner resize handles
                        val handleAlignments =
                            listOf(
                                Alignment.TopStart,
                                Alignment.TopEnd,
                                Alignment.BottomStart,
                                Alignment.BottomEnd,
                            )
                        handleAlignments.forEach { corner ->
                            val signX =
                                if (corner == Alignment.TopStart || corner == Alignment.BottomStart)
                                    -1.0
                                else 1.0
                            val signY =
                                if (corner == Alignment.TopStart || corner == Alignment.TopEnd) -1.0
                                else 1.0
                            Box(
                                Modifier.align(corner).size(22.dp).pointerInput(
                                    zone.id,
                                    app,
                                    geometry,
                                    scale,
                                    corner,
                                ) {
                                    var startTransform = effectiveTransform
                                    var startHalfDiag =
                                        hypot(
                                            startTransform.width / 2.0,
                                            startTransform.height / 2.0,
                                        )
                                    var accX = 0.0
                                    var accY = 0.0
                                    detectDragGestures(
                                        onDragStart = {
                                            startTransform = liveTransform ?: effectiveTransform
                                            startHalfDiag =
                                                hypot(
                                                        startTransform.width / 2.0,
                                                        startTransform.height / 2.0,
                                                    )
                                                    .coerceAtLeast(1.0)
                                            accX = signX * startTransform.width / 2.0
                                            accY = signY * startTransform.height / 2.0
                                        },
                                        onDragEnd = {
                                            liveTransform?.let(currentCommit)
                                            liveTransform = null
                                        },
                                        onDragCancel = { liveTransform = null },
                                    ) { change, delta ->
                                        change.consume()
                                        accX += delta.x / scale
                                        accY += delta.y / scale
                                        val newDist = hypot(accX, accY).coerceAtLeast(1.0)
                                        val factor = newDist / startHalfDiag
                                        val next =
                                            ImageTransformGeometry.scaleBy(
                                                current = startTransform,
                                                factor = factor,
                                                zone = zone,
                                                size = sizeObj,
                                                geometry = geometry,
                                            )
                                        liveTransform = next
                                    }
                                },
                                contentAlignment = Alignment.Center,
                            ) {
                                Surface(
                                    color = Color.White,
                                    shape = RoundedCornerShape(3.dp),
                                    border =
                                        androidx.compose.foundation.BorderStroke(1.5.dp, accent),
                                    modifier = Modifier.size(10.dp),
                                ) {}
                            }
                        }

                        // Rotation handle at top-center
                        Box(
                            Modifier.align(Alignment.TopCenter)
                                .offset(y = (-22).dp)
                                .size(26.dp)
                                .pointerInput(zone.id, app, scale) {
                                    var baseTransform = effectiveTransform
                                    var accumX = 0.0
                                    var accumY = -baseTransform.height / 2.0
                                    var startAngle = Math.toDegrees(atan2(accumY, accumX))
                                    detectDragGestures(
                                        onDragStart = {
                                            baseTransform = liveTransform ?: effectiveTransform
                                            accumX = 0.0
                                            accumY = -(baseTransform.height / 2.0 + 18.0 / scale)
                                            startAngle = Math.toDegrees(atan2(accumY, accumX))
                                        },
                                        onDragEnd = {
                                            liveTransform?.let(currentCommit)
                                            liveTransform = null
                                        },
                                        onDragCancel = { liveTransform = null },
                                    ) { change, delta ->
                                        change.consume()
                                        accumX += delta.x / scale
                                        accumY += delta.y / scale
                                        val currentAngle = Math.toDegrees(atan2(accumY, accumX))
                                        val deltaDeg = currentAngle - startAngle
                                        val next =
                                            ImageTransformGeometry.rotateTo(
                                                current = baseTransform,
                                                newAngleDegrees = baseTransform.rotation + deltaDeg,
                                                zone = zone,
                                                size = sizeObj,
                                            )
                                        liveTransform = next
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Surface(
                                color = accent,
                                shape = CircleShape,
                                modifier = Modifier.size(16.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        "↻",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
