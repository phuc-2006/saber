package com.saber.android.engine.ink

import com.saber.android.core.model.StrokePoint
import com.saber.android.core.model.ToolType
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Post-stroke handwriting optimizer producing silky-smooth, zero-phase-shift strokes
 * with sharp corner preservation, uniform arc-length resampling, natural velocity-based
 * fountain/brush pressure tapering, and Catmull-Rom curve refinement.
 */
object StrokeOptimizer {

    fun optimize(
        rawPoints: List<StrokePoint>,
        toolType: ToolType,
        strokeSize: Float,
        strength: Float = 0.65f,
        pressureEnabled: Boolean = true,
        isRulerSnapped: Boolean = false,
    ): List<StrokePoint> {
        if (rawPoints.size <= 2) return rawPoints
        if (isRulerSnapped) {
            // Keep ruler-guided lines mathematically straight/clean with minimal endpoints
            return simplifyNearlyCollinear(rawPoints, tolerance = 0.45f)
        }

        val clampedStrength = strength.coerceIn(0f, 1f)

        // 1. Remove duplicate/sub-pixel jitter clusters before resampling
        val deduped = deduplicate(rawPoints, minDist = 0.5f)
        if (deduped.size <= 2) return deduped

        // 2. Resample uniformly by arc length so curvature & smoothing behave consistently
        // regardless of touch digitizer rate (60Hz vs 240Hz) or writing speed.
        val targetStep = (strokeSize * 0.45f).coerceIn(1.2f, 3.2f)
        val resampled = resampleByArcLength(deduped, targetStep)

        // 3. Corner-preserving zero-phase bidirectional Gaussian smoothing
        // Smooths hand micro-tremor WITHOUT shifting stroke center or blunting crisp corners
        // (crucial for letters like 'M', 'W', 'V', '7', and Vietnamese diacritics).
        val passes = when {
            clampedStrength < 0.05f -> 0
            clampedStrength < 0.4f -> 1
            clampedStrength < 0.78f -> 2
            else -> 3
        }
        var smoothed = resampled
        repeat(passes) {
            smoothed = zeroPhaseCornerPreservingSmooth(smoothed, alpha = 0.34f + clampedStrength * 0.36f)
        }

        // 4. Synthesize velocity-adaptive natural pressure for touch / non-pressure styluses,
        // smooth pressure transitions, and apply subtle fountain/brush start-end taper.
        val withPressure = optimizePressureProfile(
            points = smoothed,
            toolType = toolType,
            pressureEnabled = pressureEnabled,
        )

        // 5. Ultra-fine adaptive thinning preserving silky roundness even at 400% zoom
        return adaptiveThin(withPressure, maxDev = 0.09f + (1f - clampedStrength) * 0.06f)
    }

    /**
     * Live-preview variant of [optimize]: same dedupe + arc-length resample + corner-preserving
     * smoothing, but pressure is only lightly box-smoothed (no velocity synthesis and no end
     * taper — the live tip must extend to the newest sample at full width, and the committed
     * stroke re-derives its pressure profile anyway). Endpoints are pinned exactly.
     */
    fun smoothPreviewPoints(
        rawPoints: List<StrokePoint>,
        toolType: ToolType,
        strokeSize: Float,
        strength: Float = 0.65f,
        pressureEnabled: Boolean = true,
    ): List<StrokePoint> {
        if (rawPoints.size <= 2) return rawPoints
        val clampedStrength = strength.coerceIn(0f, 1f)
        if (clampedStrength < 0.05f) return rawPoints

        val deduped = deduplicate(rawPoints, minDist = 0.5f)
        if (deduped.size <= 2) return deduped

        val targetStep = (strokeSize * 0.45f).coerceIn(1.2f, 3.2f)
        val resampled = resampleByArcLength(deduped, targetStep)
        if (resampled.size <= 2) return resampled

        val passes = when {
            clampedStrength < 0.4f -> 1
            clampedStrength < 0.78f -> 2
            else -> 3
        }
        var smoothed = resampled
        repeat(passes) {
            smoothed = zeroPhaseCornerPreservingSmooth(smoothed, alpha = 0.34f + clampedStrength * 0.36f)
        }

        val refined = if (smoothed.size >= 4) chaikinCornerCut(smoothed) else smoothed
        // Ribbon outlines fold wherever the centreline wiggles at a scale below the stroke
        // width. Enforce a minimum segment length tied to the half-width (same idea as
        // adaptiveThin for committed strokes, but spacing-based) so the preview outline
        // stays a simple polygon.
        val thinned = thinByMinSegment(refined, minSegment = (strokeSize * 0.42f).coerceIn(2.5f, 6f))

        return smoothPressureLight(thinned, pressureEnabled)
    }

    private fun thinByMinSegment(points: List<StrokePoint>, minSegment: Float): List<StrokePoint> {
        if (points.size <= 2) return points
        val out = ArrayList<StrokePoint>(points.size)
        out.add(points.first())
        for (i in 1 until points.lastIndex) {
            val cur = points[i]
            val prev = out.last()
            if (hypot(cur.x - prev.x, cur.y - prev.y) >= minSegment) {
                out.add(cur)
            }
        }
        val last = points.last()
        if (hypot(last.x - out.last().x, last.y - out.last().y) >= 0.1f || out.size == 1) {
            out.add(last)
        }
        return out
    }

    /**
     * One Chaikin corner-cutting refinement for live preview only. The zero-phase Gaussian
     * passes above are tuned for committed strokes (corner preservation), but on slow dense
     * strokes the resampled centreline keeps residual micro-reversals whose normals make
     * the ribbon flicker. A single 3/4-1/4 corner cut removes those reversals while
     * pinning both endpoints exactly; committed geometry never goes through here.
     */
    private fun chaikinCornerCut(points: List<StrokePoint>): List<StrokePoint> {
        val out = ArrayList<StrokePoint>(points.size * 2)
        out.add(points.first())
        for (i in 0 until points.lastIndex) {
            val a = points[i]
            val b = points[i + 1]
            out.add(
                a.copy(
                    x = a.x * 0.75f + b.x * 0.25f,
                    y = a.y * 0.75f + b.y * 0.25f,
                    pressure = a.pressure * 0.75f + b.pressure * 0.25f,
                    tilt = a.tilt * 0.75f + b.tilt * 0.25f,
                    orientation = a.orientation * 0.75f + b.orientation * 0.25f,
                    timestampMs = a.timestampMs + ((b.timestampMs - a.timestampMs) * 0.25f).toLong(),
                ),
            )
            out.add(
                a.copy(
                    x = a.x * 0.25f + b.x * 0.75f,
                    y = a.y * 0.25f + b.y * 0.75f,
                    pressure = a.pressure * 0.25f + b.pressure * 0.75f,
                    tilt = a.tilt * 0.25f + b.tilt * 0.75f,
                    orientation = a.orientation * 0.25f + b.orientation * 0.75f,
                    timestampMs = a.timestampMs + ((b.timestampMs - a.timestampMs) * 0.75f).toLong(),
                ),
            )
        }
        out.add(points.last())
        return out
    }

    private fun smoothPressureLight(
        points: List<StrokePoint>,
        pressureEnabled: Boolean,
    ): List<StrokePoint> {
        if (!pressureEnabled || points.size < 3) return points
        val raw = FloatArray(points.size) { points[it].pressure.coerceIn(0.03f, 1.25f) }
        val sm = raw.copyOf()
        repeat(2) {
            val prev = sm.copyOf()
            for (i in 1 until points.lastIndex) {
                sm[i] = (prev[i - 1] + 2f * prev[i] + prev[i + 1]) * 0.25f
            }
        }
        // Keep the live tip at full width: no end taper here.
        sm[points.lastIndex] = raw[points.lastIndex]
        return points.mapIndexed { idx, pt -> pt.copy(pressure = sm[idx]) }
    }

    private fun deduplicate(points: List<StrokePoint>, minDist: Float): List<StrokePoint> {
        val out = ArrayList<StrokePoint>(points.size)
        out.add(points.first())
        for (i in 1 until points.lastIndex) {
            val prev = out.last()
            val cur = points[i]
            if (hypot(cur.x - prev.x, cur.y - prev.y) >= minDist) {
                out.add(cur)
            }
        }
        val last = points.last()
        if (hypot(last.x - out.last().x, last.y - out.last().y) >= 0.1f || out.size == 1) {
            out.add(last)
        }
        return out
    }

    private fun resampleByArcLength(points: List<StrokePoint>, step: Float): List<StrokePoint> {
        if (points.size < 2) return points
        val out = ArrayList<StrokePoint>(points.size)
        out.add(points.first())

        var carry = 0f
        var prev = points.first()
        for (i in 1 until points.size) {
            var cur = points[i]
            var d = hypot(cur.x - prev.x, cur.y - prev.y)
            while (carry + d >= step && d > 1e-4f) {
                val remain = step - carry
                val t = (remain / d).coerceIn(0f, 1f)
                val interp = StrokePoint(
                    x = prev.x + (cur.x - prev.x) * t,
                    y = prev.y + (cur.y - prev.y) * t,
                    pressure = prev.pressure + (cur.pressure - prev.pressure) * t,
                    tilt = prev.tilt + (cur.tilt - prev.tilt) * t,
                    orientation = prev.orientation + (cur.orientation - prev.orientation) * t,
                    timestampMs = prev.timestampMs + ((cur.timestampMs - prev.timestampMs) * t).toLong(),
                )
                out.add(interp)
                prev = interp
                d = hypot(cur.x - prev.x, cur.y - prev.y)
                carry = 0f
            }
            carry += d
            prev = cur
        }
        val last = points.last()
        if (hypot(last.x - out.last().x, last.y - out.last().y) > 0.25f) {
            out.add(last)
        } else if (out.size >= 2) {
            out[out.lastIndex] = last
        }
        return out
    }

    private fun zeroPhaseCornerPreservingSmooth(
        points: List<StrokePoint>,
        alpha: Float,
    ): List<StrokePoint> {
        if (points.size < 5) return points
        val n = points.size
        val out = ArrayList<StrokePoint>(n)
        out.add(points.first())

        for (i in 1 until n - 1) {
            val prev = points[i - 1]
            val cur = points[i]
            val next = points[i + 1]

            val v1x = cur.x - prev.x
            val v1y = cur.y - prev.y
            val v2x = next.x - cur.x
            val v2y = next.y - cur.y
            val l1 = hypot(v1x, v1y)
            val l2 = hypot(v2x, v2y)

            // Cosine of turn angle: +1 = straight line, 0 = 90deg corner, -1 = 180deg reversal
            val dot = if (l1 > 1e-4f && l2 > 1e-4f) {
                ((v1x * v2x + v1y * v2y) / (l1 * l2)).coerceIn(-1f, 1f)
            } else {
                1f
            }
            // Sharp corners (dot < 0.35) get almost zero smoothing so handwriting stays crisp
            val cornerPreserve = ((dot + 1f) * 0.5f).pow(2.4f)
            val localAlpha = (alpha * cornerPreserve).coerceIn(0f, 0.72f)

            // Symmetric 5-tap Gaussian kernel (zero phase shift!)
            val p2 = points[(i - 2).coerceAtLeast(0)]
            val n2 = points[(i + 2).coerceAtMost(n - 1)]
            val gx = (p2.x + 4f * prev.x + 6f * cur.x + 4f * next.x + n2.x) / 16f
            val gy = (p2.y + 4f * prev.y + 6f * cur.y + 4f * next.y + n2.y) / 16f

            out.add(
                cur.copy(
                    x = cur.x + (gx - cur.x) * localAlpha,
                    y = cur.y + (gy - cur.y) * localAlpha,
                ),
            )
        }
        out.add(points.last())
        return out
    }

    private fun optimizePressureProfile(
        points: List<StrokePoint>,
        toolType: ToolType,
        pressureEnabled: Boolean,
    ): List<StrokePoint> {
        if (points.size < 3) return points
        val isExpressivePen = toolType == ToolType.FOUNTAIN_PEN ||
            toolType == ToolType.BRUSH_PEN ||
            toolType == ToolType.CALLIGRAPHY
        if (!pressureEnabled || !isExpressivePen) return points

        // Check if hardware stylus supplied genuine pressure dynamics
        var minP = Float.POSITIVE_INFINITY
        var maxP = Float.NEGATIVE_INFINITY
        for (p in points) {
            minP = min(minP, p.pressure)
            maxP = max(maxP, p.pressure)
        }
        val hasRealPressure = (maxP - minP) > 0.06f

        val rawPressures = FloatArray(points.size)
        if (hasRealPressure) {
            for (i in points.indices) rawPressures[i] = points[i].pressure.coerceIn(0.03f, 1.0f)
        } else {
            // Synthesize natural velocity-responsive ink flow (slower = fuller, faster = sleeker)
            for (i in points.indices) {
                val pPrev = points[(i - 1).coerceAtLeast(0)]
                val pNext = points[(i + 1).coerceAtMost(points.lastIndex)]
                val dist = hypot(pNext.x - pPrev.x, pNext.y - pPrev.y)
                val dtMs = abs(pNext.timestampMs - pPrev.timestampMs).coerceAtLeast(4L)
                val speed = dist / dtMs // page-pt per ms (typical writing 0.15..1.8)
                val speedNorm = (speed / 1.6f).coerceIn(0f, 1f)
                rawPressures[i] = (0.78f - speedNorm * 0.42f).coerceIn(0.32f, 0.85f)
            }
        }

        // Smooth pressure with 2-pass symmetric box filter to prevent width beads/knots
        val smoothedP = rawPressures.copyOf()
        repeat(2) {
            val prev = smoothedP.copyOf()
            for (i in 1 until points.lastIndex) {
                smoothedP[i] = (prev[i - 1] + 2f * prev[i] + prev[i + 1]) * 0.25f
            }
        }

        // Subtle natural entry/exit taper on Fountain & Brush pens
        if (points.size >= 6) {
            smoothedP[0] = (smoothedP[0] * 0.62f).coerceAtLeast(0.22f)
            smoothedP[1] = (smoothedP[1] * 0.82f).coerceAtLeast(0.28f)
            val last = points.lastIndex
            smoothedP[last] = (smoothedP[last] * 0.48f).coerceAtLeast(0.18f)
            smoothedP[last - 1] = (smoothedP[last - 1] * 0.72f).coerceAtLeast(0.24f)
            smoothedP[last - 2] = (smoothedP[last - 2] * 0.88f).coerceAtLeast(0.30f)
        }

        return points.mapIndexed { idx, pt -> pt.copy(pressure = smoothedP[idx]) }
    }

    private fun adaptiveThin(points: List<StrokePoint>, maxDev: Float): List<StrokePoint> {
        if (points.size <= 4) return points
        val out = ArrayList<StrokePoint>(points.size)
        out.add(points.first())
        var anchor = points.first()
        for (i in 1 until points.lastIndex) {
            val cur = points[i]
            val next = points[i + 1]
            val dev = pointToSegmentDistance(cur.x, cur.y, anchor.x, anchor.y, next.x, next.y)
            val pDiff = abs(cur.pressure - anchor.pressure)
            val segLen = hypot(cur.x - anchor.x, cur.y - anchor.y)
            if (dev > maxDev || pDiff > 0.08f || segLen > 14f) {
                out.add(cur)
                anchor = cur
            }
        }
        out.add(points.last())
        return out
    }

    private fun simplifyNearlyCollinear(points: List<StrokePoint>, tolerance: Float): List<StrokePoint> {
        if (points.size <= 2) return points
        val out = mutableListOf(points.first())
        var anchor = points.first()
        for (i in 1 until points.lastIndex) {
            val cur = points[i]
            val next = points[i + 1]
            if (pointToSegmentDistance(cur.x, cur.y, anchor.x, anchor.y, next.x, next.y) > tolerance) {
                out.add(cur)
                anchor = cur
            }
        }
        out.add(points.last())
        return out
    }
}
