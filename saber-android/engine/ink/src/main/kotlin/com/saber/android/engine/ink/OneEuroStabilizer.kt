package com.saber.android.engine.ink

import kotlin.math.PI
import kotlin.math.abs

/**
 * Velocity-adaptive One-Euro filter (Casiez et al., CHI 2012) for stylus stroke stabilization.
 *
 * At low writing speeds, jitter is aggressively smoothed; at high speeds, cutoff rises
 * automatically so the ink stays tightly glued to the stylus tip with zero rubber-band lag.
 */
class OneEuroStabilizer(
    stabilization: Float = 0.35f,
) {
    private val strength = stabilization.coerceIn(0f, 1f)
    private val minCutoff: Double = 1.0 + (1.0 - strength) * 14.0
    private val beta: Double = 0.005 + (1.0 - strength) * 0.12
    private val dCutoff: Double = 1.0

    private var prevX: Double? = null
    private var prevY: Double? = null
    private var prevDx: Double = 0.0
    private var prevDy: Double = 0.0
    private var prevTimeMs: Long = 0L

    fun reset() {
        prevX = null
        prevY = null
        prevDx = 0.0
        prevDy = 0.0
        prevTimeMs = 0L
    }

    fun filter(x: Float, y: Float, timestampMs: Long): Pair<Float, Float> {
        if (strength <= 0.001f) return x to y
        val px = prevX
        val py = prevY
        if (px == null || py == null) {
            prevX = x.toDouble()
            prevY = y.toDouble()
            prevTimeMs = timestampMs
            return x to y
        }

        val dtSec = ((timestampMs - prevTimeMs).coerceAtLeast(1L)) / 1000.0
        prevTimeMs = timestampMs

        val dx = (x - px) / dtSec
        val dy = (y - py) / dtSec

        val aD = smoothingFactor(dtSec, dCutoff)
        val edx = exponentialSmoothing(aD, dx, prevDx)
        val edy = exponentialSmoothing(aD, dy, prevDy)
        prevDx = edx
        prevDy = edy

        val cutoffX = minCutoff + beta * abs(edx)
        val cutoffY = minCutoff + beta * abs(edy)
        val ax = smoothingFactor(dtSec, cutoffX)
        val ay = smoothingFactor(dtSec, cutoffY)

        val fx = exponentialSmoothing(ax, x.toDouble(), px)
        val fy = exponentialSmoothing(ay, y.toDouble(), py)
        prevX = fx
        prevY = fy
        return fx.toFloat() to fy.toFloat()
    }

    private fun smoothingFactor(dt: Double, cutoff: Double): Double {
        val r = 2.0 * PI * cutoff * dt
        return r / (r + 1.0)
    }

    private fun exponentialSmoothing(alpha: Double, current: Double, previous: Double): Double =
        alpha * current + (1.0 - alpha) * previous
}
