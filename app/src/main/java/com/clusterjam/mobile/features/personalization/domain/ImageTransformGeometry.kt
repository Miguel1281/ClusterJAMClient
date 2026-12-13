package com.clusterjam.mobile.features.personalization.domain

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

enum class TransformSizePreset(val fraction: Double) {
    SMALL(0.45),
    MEDIUM(0.70),
    LARGE(1.0),
}

internal fun normalizeTransformDecimal(value: BigDecimal): BigDecimal {
    val scaled = value.setScale(3, RoundingMode.HALF_UP)
    return if (scaled.compareTo(BigDecimal.ZERO) == 0) BigDecimal("0.000") else scaled
}

internal fun transformAspectGeometry(transform: ImageTransform): ImageGeometry {
    val w = max(1, (transform.width * 1000.0).roundToInt())
    val h = max(1, (transform.height * 1000.0).roundToInt())
    return ImageGeometry(w, h)
}

object ImageTransformGeometry {
    private val QUANTUM = BigDecimal("0.001")
    private val MAX_COORD = BigDecimal("10000")
    private val MIN_ANGLE = BigDecimal("-180")
    private val MAX_ANGLE = BigDecimal("180")
    private val NINETY = BigDecimal("90")
    private val ONE_EIGHTY = BigDecimal("180")
    private const val EPSILON = 1e-7

    fun quantize(value: Double): BigDecimal {
        require(value.isFinite())
        val scaled = BigDecimal.valueOf(value).setScale(3, RoundingMode.HALF_UP)
        return if (scaled.compareTo(BigDecimal.ZERO) == 0) BigDecimal("0.000") else scaled
    }

    fun formatMm(value: BigDecimal): String = normalizeTransformDecimal(value).toPlainString()

    fun cosSinAbs(angleDegrees: BigDecimal): Pair<Double, Double> {
        val norm = normalizeTransformDecimal(angleDegrees)
        return if (norm.remainder(NINETY).compareTo(BigDecimal.ZERO) == 0) {
            if (norm.remainder(ONE_EIGHTY).compareTo(BigDecimal.ZERO) == 0) 1.0 to 0.0
            else 0.0 to 1.0
        } else {
            val radians = Math.toRadians(norm.toDouble())
            abs(cos(radians)) to abs(sin(radians))
        }
    }

    fun rotatedHalfExtents(
        widthMm: Double,
        heightMm: Double,
        angleDegrees: BigDecimal,
    ): Pair<Double, Double> {
        val (cosine, sine) = cosSinAbs(angleDegrees)
        val halfWidth = (widthMm * cosine + heightMm * sine) / 2.0
        val halfHeight = (widthMm * sine + heightMm * cosine) / 2.0
        return halfWidth to halfHeight
    }

    fun fitsInZone(
        transform: ImageTransform,
        zone: PrintZone,
        size: ZoneSize? = zone.defaultSize,
        tolerance: Double = EPSILON,
    ): Boolean {
        val t = transform.normalized()
        if (
            t.centerXmm < BigDecimal.ZERO ||
                t.centerXmm > MAX_COORD ||
                t.centerYmm < BigDecimal.ZERO ||
                t.centerYmm > MAX_COORD ||
                t.widthMm <= BigDecimal.ZERO ||
                t.widthMm > MAX_COORD ||
                t.heightMm <= BigDecimal.ZERO ||
                t.heightMm > MAX_COORD ||
                t.rotationDegrees < MIN_ANGLE ||
                t.rotationDegrees > MAX_ANGLE
        ) {
            return false
        }
        val (halfWidth, halfHeight) = rotatedHalfExtents(t.width, t.height, t.rotationDegrees)
        val cx = t.centerX
        val cy = t.centerY
        val maxW = size?.widthMm ?: zone.width
        val maxH = size?.heightMm ?: zone.height
        return cx - halfWidth >= zone.x - tolerance &&
            cy - halfHeight >= zone.y - tolerance &&
            cx + halfWidth <= zone.x + zone.width + tolerance &&
            cy + halfHeight <= zone.y + zone.height + tolerance &&
            2.0 * halfWidth <= maxW + tolerance &&
            2.0 * halfHeight <= maxH + tolerance
    }

    fun matchesAspectRatio(transform: ImageTransform, geometry: ImageGeometry): Boolean {
        val w = transform.widthMm
        val h = transform.heightMm
        val imgW = BigDecimal.valueOf(geometry.widthPx.toLong())
        val imgH = BigDecimal.valueOf(geometry.heightPx.toLong())
        val error = w.multiply(imgH).subtract(h.multiply(imgW)).abs()
        val limit =
            QUANTUM.multiply(BigDecimal.valueOf(max(geometry.widthPx, geometry.heightPx).toLong()))
        return error <= limit
    }

    fun normalizeAngle(degrees: Double): BigDecimal {
        if (!degrees.isFinite()) return BigDecimal("0.000")
        var wrapped = degrees % 360.0
        if (wrapped > 180.0) wrapped -= 360.0
        if (wrapped < -180.0) wrapped += 360.0
        return quantize(wrapped.coerceIn(-180.0, 180.0))
    }

    fun maxDimensionsForAngle(
        zone: PrintZone,
        size: ZoneSize? = zone.defaultSize,
        geometry: ImageGeometry?,
        angleDegrees: BigDecimal,
    ): Pair<Double, Double> {
        val maxW = min(zone.width, size?.widthMm ?: zone.width)
        val maxH = min(zone.height, size?.heightMm ?: zone.height)
        val uW = (geometry?.widthPx ?: 1).toDouble()
        val uH = (geometry?.heightPx ?: 1).toDouble()
        val (cosine, sine) = cosSinAbs(angleDegrees)
        val rotW = uW * cosine + uH * sine
        val rotH = uW * sine + uH * cosine
        val maxScale = min(maxW / rotW, maxH / rotH)
        return (uW * maxScale) to (uH * maxScale)
    }

    fun initialTransform(
        zone: PrintZone,
        size: ZoneSize? = zone.defaultSize,
        geometry: ImageGeometry? = null,
        scalePreset: TransformSizePreset = TransformSizePreset.MEDIUM,
    ): ImageTransform {
        val zeroAngle = BigDecimal("0.000")
        val (maxW, maxH) = maxDimensionsForAngle(zone, size, geometry, zeroAngle)
        val fraction = scalePreset.fraction.coerceIn(0.1, 1.0)
        val (w, h) =
            quantizedDimensionsFitting(
                targetWidth = maxW * fraction,
                targetHeight = maxH * fraction,
                zone = zone,
                size = size,
                geometry = geometry,
                angleDegrees = zeroAngle,
            )
        val cx = quantize(zone.x + zone.width / 2.0)
        val cy = quantize(zone.y + zone.height / 2.0)
        return clampCenter(ImageTransform(cx, cy, w, h, zeroAngle), zone, size)
    }

    fun applyPreset(
        current: ImageTransform?,
        preset: TransformSizePreset,
        zone: PrintZone,
        size: ZoneSize? = zone.defaultSize,
        geometry: ImageGeometry? = null,
    ): ImageTransform {
        val effectiveGeometry = geometry ?: current?.let(::transformAspectGeometry)
        val angle = current?.rotationDegrees ?: BigDecimal("0.000")
        val (maxW, maxH) = maxDimensionsForAngle(zone, size, effectiveGeometry, angle)
        val (w, h) =
            quantizedDimensionsFitting(
                targetWidth = maxW * preset.fraction,
                targetHeight = maxH * preset.fraction,
                zone = zone,
                size = size,
                geometry = effectiveGeometry,
                angleDegrees = angle,
            )
        val cx = current?.centerXmm ?: quantize(zone.x + zone.width / 2.0)
        val cy = current?.centerYmm ?: quantize(zone.y + zone.height / 2.0)
        return clampCenter(ImageTransform(cx, cy, w, h, angle), zone, size)
    }

    fun closestPreset(
        transform: ImageTransform,
        zone: PrintZone,
        size: ZoneSize? = zone.defaultSize,
        geometry: ImageGeometry? = null,
    ): TransformSizePreset {
        val effectiveGeometry = geometry ?: transformAspectGeometry(transform)
        val (maxW, _) =
            maxDimensionsForAngle(zone, size, effectiveGeometry, transform.rotationDegrees)
        if (maxW <= 0.0) return TransformSizePreset.MEDIUM
        val ratio = transform.width / maxW
        return TransformSizePreset.entries.minBy { abs(it.fraction - ratio) }
    }

    fun moveBy(
        current: ImageTransform,
        dxMm: Double,
        dyMm: Double,
        zone: PrintZone,
        size: ZoneSize? = zone.defaultSize,
    ): ImageTransform {
        val nextCx = quantize(current.centerX + dxMm)
        val nextCy = quantize(current.centerY + dyMm)
        return clampCenter(current.copy(centerXmm = nextCx, centerYmm = nextCy), zone, size)
    }

    fun centerInZone(
        current: ImageTransform,
        zone: PrintZone,
        size: ZoneSize? = zone.defaultSize,
    ): ImageTransform =
        clampCenter(
            current.copy(
                centerXmm = quantize(zone.x + zone.width / 2.0),
                centerYmm = quantize(zone.y + zone.height / 2.0),
            ),
            zone,
            size,
        )

    fun scaleBy(
        current: ImageTransform,
        factor: Double,
        zone: PrintZone,
        size: ZoneSize? = zone.defaultSize,
        geometry: ImageGeometry? = null,
    ): ImageTransform {
        if (!factor.isFinite() || factor <= 0.0) return current
        val effectiveGeometry = geometry ?: transformAspectGeometry(current)
        val (w, h) =
            quantizedDimensionsFitting(
                targetWidth = current.width * factor,
                targetHeight = current.height * factor,
                zone = zone,
                size = size,
                geometry = effectiveGeometry,
                angleDegrees = current.rotationDegrees,
            )
        return clampCenter(current.copy(widthMm = w, heightMm = h), zone, size)
    }

    fun rotateTo(
        current: ImageTransform,
        newAngleDegrees: Double,
        zone: PrintZone,
        size: ZoneSize? = zone.defaultSize,
    ): ImageTransform {
        val angle = normalizeAngle(newAngleDegrees)
        val candidate = current.copy(rotationDegrees = angle)
        if (fitsInZone(candidate, zone, size, tolerance = 0.0)) return candidate.normalized()
        // Never allow a rotation that pushes any of the 4 corners outside the zone.
        return current
    }

    fun rotateBy(
        current: ImageTransform,
        deltaDegrees: Double,
        zone: PrintZone,
        size: ZoneSize? = zone.defaultSize,
    ): ImageTransform = rotateTo(current, current.rotation + deltaDegrees, zone, size)

    fun canRotateTo(
        current: ImageTransform,
        newAngleDegrees: Double,
        zone: PrintZone,
        size: ZoneSize? = zone.defaultSize,
    ): Boolean {
        val angle = normalizeAngle(newAngleDegrees)
        return fitsInZone(current.copy(rotationDegrees = angle), zone, size, tolerance = 0.0)
    }

    fun clampCenter(
        transform: ImageTransform,
        zone: PrintZone,
        size: ZoneSize? = zone.defaultSize,
    ): ImageTransform {
        val t = transform.normalized()
        val (halfWidth, halfHeight) = rotatedHalfExtents(t.width, t.height, t.rotationDegrees)
        val minCx = zone.x + halfWidth
        val maxCx = zone.x + zone.width - halfWidth
        val minCy = zone.y + halfHeight
        val maxCy = zone.y + zone.height - halfHeight
        val zoneCenterX = zone.x + zone.width / 2.0
        val zoneCenterY = zone.y + zone.height / 2.0
        var cx =
            quantize(
                if (minCx > maxCx) zoneCenterX else t.centerX.coerceIn(minCx, maxCx),
            )
        var cy =
            quantize(
                if (minCy > maxCy) zoneCenterY else t.centerY.coerceIn(minCy, maxCy),
            )
        // Guard against 0.0005mm rounding pushing a corner slightly past the zone edge.
        var result = t.copy(centerXmm = cx, centerYmm = cy)
        var attempts = 0
        while (!fitsInZone(result, zone, size, tolerance = 0.0) && attempts < 4) {
            if (result.centerX - halfWidth < zone.x) cx = cx.add(QUANTUM)
            else if (result.centerX + halfWidth > zone.x + zone.width) cx = cx.subtract(QUANTUM)
            if (result.centerY - halfHeight < zone.y) cy = cy.add(QUANTUM)
            else if (result.centerY + halfHeight > zone.y + zone.height) cy = cy.subtract(QUANTUM)
            result =
                result.copy(
                    centerXmm = normalizeTransformDecimal(cx),
                    centerYmm = normalizeTransformDecimal(cy),
                )
            attempts++
        }
        return result.normalized()
    }

    private fun quantizedDimensionsFitting(
        targetWidth: Double,
        targetHeight: Double,
        zone: PrintZone,
        size: ZoneSize?,
        geometry: ImageGeometry?,
        angleDegrees: BigDecimal,
    ): Pair<BigDecimal, BigDecimal> {
        val maxW = min(zone.width, size?.widthMm ?: zone.width)
        val maxH = min(zone.height, size?.heightMm ?: zone.height)
        val uW = (geometry?.widthPx ?: 1).toDouble()
        val uH = (geometry?.heightPx ?: 1).toDouble()
        val (cosine, sine) = cosSinAbs(angleDegrees)
        val rotW = uW * cosine + uH * sine
        val rotH = uW * sine + uH * cosine
        val maxScale = min(maxW / rotW, maxH / rotH)
        val minLongestMm = min(15.0, min(maxW, maxH) * 0.2).coerceAtLeast(1.0)
        val minScale = (minLongestMm / max(uW, uH)).coerceAtMost(maxScale)
        val requestedScale = min(targetWidth / uW, targetHeight / uH)
        var scale = requestedScale.coerceIn(minScale, maxScale)

        repeat(16) {
            val w = quantize(uW * scale).coerceAtLeast(QUANTUM)
            val h = quantize(uH * scale).coerceAtLeast(QUANTUM)
            val (halfW, halfH) = rotatedHalfExtents(w.toDouble(), h.toDouble(), angleDegrees)
            val fitsBox = 2.0 * halfW <= maxW && 2.0 * halfH <= maxH
            val ratioOk =
                geometry == null ||
                    matchesAspectRatio(
                        ImageTransform(BigDecimal.ZERO, BigDecimal.ZERO, w, h, angleDegrees),
                        geometry,
                    )
            if (fitsBox && ratioOk) return w to h
            scale *= 0.999
        }
        val safeScale = maxScale * 0.995
        return quantize(uW * safeScale).coerceAtLeast(QUANTUM) to
            quantize(uH * safeScale).coerceAtLeast(QUANTUM)
    }
}
