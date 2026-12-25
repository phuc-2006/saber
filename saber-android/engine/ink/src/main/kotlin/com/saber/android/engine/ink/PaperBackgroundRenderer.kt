package com.saber.android.engine.ink

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import com.saber.android.core.model.NotePage
import com.saber.android.core.model.PaperTemplate
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Vector paper template renderer supporting all 13 Notewise/Saber paper styles and smart Dark Mode
 * auto-inversion (inverts lightness while preserving hue).
 */
object PaperBackgroundRenderer {

    fun drawPageBackground(
        canvas: Canvas,
        page: NotePage,
        invertForDarkMode: Boolean,
        primaryGuideColor: Int = 0xFF358DF1.toInt(),
        secondaryGuideColor: Int = 0xFFE53838.toInt(),
    ) {
        val bg = if (invertForDarkMode) invertColorSmart(page.backgroundColorArgb.toInt()) else page.backgroundColorArgb.toInt()
        val bgPaint = Paint().apply {
            color = bg
            style = Paint.Style.FILL
        }
        canvas.drawRect(0f, 0f, page.width, page.height, bgPaint)

        if (page.paperTemplate == PaperTemplate.BLANK) return

        val primaryPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(if (invertForDarkMode) invertColorSmart(primaryGuideColor) else primaryGuideColor, 56)
            strokeWidth = page.lineThickness.coerceAtLeast(1f)
            style = Paint.Style.STROKE
        }
        val boldGridPaint = Paint(primaryPaint).apply {
            color = withAlpha(primaryPaint.color, 110)
            strokeWidth = page.lineThickness * 1.45f
        }
        val secondaryPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(if (invertForDarkMode) invertColorSmart(secondaryGuideColor) else secondaryGuideColor, 88)
            strokeWidth = (page.lineThickness * 1.2f).coerceAtLeast(1.2f)
            style = Paint.Style.STROKE
        }

        val spacing = page.lineSpacing.coerceAtLeast(16f)
        val w = page.width
        val h = page.height

        when (page.paperTemplate) {
            PaperTemplate.BLANK -> Unit
            PaperTemplate.RULED -> drawHorizontalLines(canvas, w, h, spacing, startY = spacing * 2f, primaryPaint)
            PaperTemplate.COLLEGE_LTR -> {
                drawHorizontalLines(canvas, w, h, spacing, startY = spacing * 2f, primaryPaint)
                canvas.drawLine(spacing * 2.5f, 0f, spacing * 2.5f, h, secondaryPaint)
            }
            PaperTemplate.COLLEGE_RTL -> {
                drawHorizontalLines(canvas, w, h, spacing, startY = spacing * 2f, primaryPaint)
                canvas.drawLine(w - spacing * 2.5f, 0f, w - spacing * 2.5f, h, secondaryPaint)
            }
            PaperTemplate.GRID -> {
                drawHorizontalLines(canvas, w, h, spacing, startY = spacing, primaryPaint)
                var x = spacing
                while (x < w) {
                    canvas.drawLine(x, 0f, x, h, primaryPaint)
                    x += spacing
                }
            }
            PaperTemplate.ENGINEERING_GRID -> {
                val sub = spacing * 0.5f
                var idx = 0
                var y = sub
                while (y < h) {
                    canvas.drawLine(0f, y, w, y, if (idx % 5 == 0) boldGridPaint else primaryPaint)
                    y += sub
                    idx++
                }
                idx = 0
                var x = sub
                while (x < w) {
                    canvas.drawLine(x, 0f, x, h, if (idx % 5 == 0) boldGridPaint else primaryPaint)
                    x += sub
                    idx++
                }
            }
            PaperTemplate.DOT -> {
                val dotPaint = Paint(primaryPaint).apply { style = Paint.Style.FILL }
                val r = (page.lineThickness * 1.3f).coerceIn(1.5f, 4f)
                var y = spacing
                while (y < h) {
                    var x = spacing
                    while (x < w) {
                        canvas.drawCircle(x, y, r, dotPaint)
                        x += spacing
                    }
                    y += spacing
                }
            }
            PaperTemplate.HEXAGONAL_GRID -> drawHexGrid(canvas, w, h, radius = spacing * 0.85f, primaryPaint)
            PaperTemplate.ISOMETRIC_GRID -> drawIsometricGrid(canvas, w, h, spacing = spacing * 1.15f, primaryPaint)
            PaperTemplate.CORNELL_A, PaperTemplate.CORNELL_B -> {
                val headerY = spacing * 3.5f
                val summaryY = h * 0.78f
                val cueX = if (page.paperTemplate == PaperTemplate.CORNELL_A) w * 0.30f else w * 0.70f
                canvas.drawLine(spacing, headerY, w - spacing, headerY, secondaryPaint)
                canvas.drawLine(cueX, headerY, cueX, summaryY, secondaryPaint)
                canvas.drawLine(spacing, summaryY, w - spacing, summaryY, secondaryPaint)

                val lineStartX = if (page.paperTemplate == PaperTemplate.CORNELL_A) cueX + 8f else spacing
                val lineEndX = if (page.paperTemplate == PaperTemplate.CORNELL_A) w - spacing else cueX - 8f
                var y = headerY + spacing
                while (y < summaryY) {
                    canvas.drawLine(lineStartX, y, lineEndX, y, primaryPaint)
                    y += spacing
                }
            }
            PaperTemplate.MUSIC_SCORE, PaperTemplate.GUITAR_TABLATURE -> {
                val lines = if (page.paperTemplate == PaperTemplate.MUSIC_SCORE) 5 else 6
                val staffLineGap = spacing * 0.42f
                val staffHeight = staffLineGap * (lines - 1)
                val blockGap = spacing * 2.1f
                var top = spacing * 2f
                while (top + staffHeight < h - spacing) {
                    for (i in 0 until lines) {
                        val y = top + i * staffLineGap
                        canvas.drawLine(spacing, y, w - spacing, y, primaryPaint)
                    }
                    canvas.drawLine(spacing, top, spacing, top + staffHeight, primaryPaint)
                    canvas.drawLine(w - spacing, top, w - spacing, top + staffHeight, primaryPaint)
                    top += staffHeight + blockGap
                }
            }
        }
    }

    private fun drawHorizontalLines(canvas: Canvas, w: Float, h: Float, spacing: Float, startY: Float, paint: Paint) {
        var y = startY
        while (y < h) {
            canvas.drawLine(0f, y, w, y, paint)
            y += spacing
        }
    }

    private fun drawHexGrid(canvas: Canvas, w: Float, h: Float, radius: Float, paint: Paint) {
        val dx = radius * 1.5f
        val dy = radius * sqrt(3f)
        val path = Path()
        var col = 0
        var cx = 0f
        while (cx < w + radius) {
            var cy = if (col % 2 == 0) 0f else dy * 0.5f
            while (cy < h + radius) {
                path.reset()
                for (i in 0 until 6) {
                    val angle = Math.toRadians(60.0 * i)
                    val px = (cx + radius * cos(angle)).toFloat()
                    val py = (cy + radius * sin(angle)).toFloat()
                    if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                }
                path.close()
                canvas.drawPath(path, paint)
                cy += dy
            }
            cx += dx
            col++
        }
    }

    private fun drawIsometricGrid(canvas: Canvas, w: Float, h: Float, spacing: Float, paint: Paint) {
        // Vertical lines
        var x = 0f
        while (x <= w) {
            canvas.drawLine(x, 0f, x, h, paint)
            x += spacing
        }
        // +30 deg and -30 deg diagonals
        val slope = 0.57735027f // tan(30 deg)
        val stepY = spacing * 2f * slope
        var y = -w * slope
        while (y < h + w * slope) {
            canvas.drawLine(0f, y, w, y + w * slope, paint)
            canvas.drawLine(0f, y + w * slope, w, y, paint)
            y += stepY
        }
    }

    /**
     * Inverts lightness in HSL space while keeping hue intact so colorful ink remains vivid
     * in True OLED Dark Mode (matching Saber's signature dark-mode auto-invert).
     */
    fun invertColorSmart(argb: Int): Int {
        val alpha = Color.alpha(argb)
        val r = Color.red(argb) / 255f
        val g = Color.green(argb) / 255f
        val b = Color.blue(argb) / 255f
        val maxC = maxOf(r, g, b)
        val minC = minOf(r, g, b)
        val l = (maxC + minC) * 0.5f
        val d = maxC - minC
        val s = if (d < 1e-5f) 0f else d / (1f - kotlin.math.abs(2f * l - 1f))
        val h = when {
            d < 1e-5f -> 0f
            maxC == r -> 60f * (((g - b) / d) % 6f)
            maxC == g -> 60f * (((b - r) / d) + 2f)
            else -> 60f * (((r - g) / d) + 4f)
        }.let { if (it < 0f) it + 360f else it }

        val invertedL = (1f - l).coerceIn(0.06f, 0.96f)
        val c = (1f - kotlin.math.abs(2f * invertedL - 1f)) * s
        val x = c * (1f - kotlin.math.abs((h / 60f) % 2f - 1f))
        val m = invertedL - c * 0.5f
        val (r1, g1, b1) = when {
            h < 60f -> Triple(c, x, 0f)
            h < 120f -> Triple(x, c, 0f)
            h < 180f -> Triple(0f, c, x)
            h < 240f -> Triple(0f, x, c)
            h < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        return Color.argb(
            alpha,
            ((r1 + m) * 255f).toInt().coerceIn(0, 255),
            ((g1 + m) * 255f).toInt().coerceIn(0, 255),
            ((b1 + m) * 255f).toInt().coerceIn(0, 255),
        )
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))
}
