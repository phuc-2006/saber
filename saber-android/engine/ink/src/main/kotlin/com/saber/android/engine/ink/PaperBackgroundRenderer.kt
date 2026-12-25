package com.saber.android.engine.ink

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import com.saber.android.core.model.NotePage
import com.saber.android.core.model.PaperTemplate
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Refined Notewise-grade vector stationery renderer supporting all 16 paper templates with
 * calibrated soft hairlines, stationery margins, structured study headers, dark-paper luminance
 * awareness, and smart HSL Dark Mode auto-inversion.
 */
object PaperBackgroundRenderer {

    fun drawPageBackground(
        canvas: Canvas,
        page: NotePage,
        invertForDarkMode: Boolean,
    ) {
        val rawBg = page.backgroundColorArgb.toInt()
        val alreadyDark = isDarkColor(rawBg)
        val bg = if (invertForDarkMode && !alreadyDark) invertColorSmart(rawBg) else rawBg
        val darkPaper = isDarkColor(bg)

        val bgPaint = Paint().apply {
            color = bg
            style = Paint.Style.FILL
        }
        canvas.drawRect(0f, 0f, page.width, page.height, bgPaint)

        if (page.paperTemplate == PaperTemplate.BLANK) return

        // Refined muted stationery guide palette (soft slate-blue + warm rose, never garish neon!)
        val guideBase = if (darkPaper) 0xFF8AA4C8.toInt() else 0xFF6B85A6.toInt()
        val marginBase = if (darkPaper) 0xFFE07A82.toInt() else 0xFFD46A73.toInt()
        val labelBase = if (darkPaper) 0xFF7D8FA8.toInt() else 0xFF8D99AE.toInt()

        val hairline = (page.lineThickness * 0.85f).coerceIn(0.65f, 1.5f)
        val primaryPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(guideBase, if (darkPaper) 62 else 68)
            strokeWidth = hairline
            style = Paint.Style.STROKE
        }
        val subtlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(guideBase, if (darkPaper) 34 else 38)
            strokeWidth = (hairline * 0.75f).coerceAtLeast(0.55f)
            style = Paint.Style.STROKE
        }
        val majorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(guideBase, if (darkPaper) 96 else 108)
            strokeWidth = hairline * 1.35f
            style = Paint.Style.STROKE
        }
        val marginPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(marginBase, if (darkPaper) 110 else 120)
            strokeWidth = hairline * 1.15f
            style = Paint.Style.STROKE
        }
        val headerRulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(guideBase, if (darkPaper) 115 else 125)
            strokeWidth = hairline * 1.5f
            style = Paint.Style.STROKE
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(labelBase, if (darkPaper) 150 else 165)
            textSize = 14f
            letterSpacing = 0.12f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }

        val spacing = page.lineSpacing.coerceIn(22f, 72f)
        val w = page.width
        val h = page.height
        val padX = (w * 0.048f).coerceIn(28f, 56f)
        val padY = (h * 0.042f).coerceIn(32f, 64f)

        when (page.paperTemplate) {
            PaperTemplate.BLANK -> Unit

            PaperTemplate.RULED -> {
                val topHeader = padY + spacing * 1.5f
                canvas.drawLine(padX, topHeader, w - padX, topHeader, headerRulePaint)
                drawHorizontalLines(canvas, padX, w - padX, topHeader + spacing, h - padY, spacing, primaryPaint)
            }

            PaperTemplate.NARROW_RULED -> {
                val narrowStep = (spacing * 0.72f).coerceAtLeast(22f)
                val topHeader = padY + narrowStep * 1.8f
                canvas.drawLine(padX, topHeader, w - padX, topHeader, headerRulePaint)
                drawHorizontalLines(canvas, padX, w - padX, topHeader + narrowStep, h - padY, narrowStep, primaryPaint)
            }

            PaperTemplate.COLLEGE_LTR -> {
                val topHeader = padY + spacing * 1.8f
                val marginX = (w * 0.125f).coerceIn(92f, 148f)
                // Full-width subtle rules + double top header rule + classic twin rose margin line
                canvas.drawLine(0f, topHeader - 4f, w, topHeader - 4f, primaryPaint)
                canvas.drawLine(0f, topHeader, w, topHeader, headerRulePaint)
                drawHorizontalLines(canvas, 0f, w, topHeader + spacing, h - padY * 0.6f, spacing, primaryPaint)
                canvas.drawLine(marginX, 0f, marginX, h, marginPaint)
                canvas.drawLine(marginX + 4.5f, 0f, marginX + 4.5f, h, withAlphaCopy(marginPaint, 62))
            }

            PaperTemplate.COLLEGE_RTL -> {
                val topHeader = padY + spacing * 1.8f
                val marginX = w - (w * 0.125f).coerceIn(92f, 148f)
                canvas.drawLine(0f, topHeader - 4f, w, topHeader - 4f, primaryPaint)
                canvas.drawLine(0f, topHeader, w, topHeader, headerRulePaint)
                drawHorizontalLines(canvas, 0f, w, topHeader + spacing, h - padY * 0.6f, spacing, primaryPaint)
                canvas.drawLine(marginX, 0f, marginX, h, marginPaint)
                canvas.drawLine(marginX - 4.5f, 0f, marginX - 4.5f, h, withAlphaCopy(marginPaint, 62))
            }

            PaperTemplate.GRID -> {
                val cell = (spacing * 0.75f).coerceIn(22f, 48f)
                val left = padX
                val top = padY
                val cols = ((w - padX * 2f) / cell).toInt().coerceAtLeast(4)
                val rows = ((h - padY * 2f) / cell).toInt().coerceAtLeast(4)
                val right = left + cols * cell
                val bottom = top + rows * cell

                for (r in 0..rows) {
                    val y = top + r * cell
                    val p = if (r == 0 || r == rows || r % 5 == 0) majorPaint else primaryPaint
                    canvas.drawLine(left, y, right, y, p)
                }
                for (c in 0..cols) {
                    val x = left + c * cell
                    val p = if (c == 0 || c == cols || c % 5 == 0) majorPaint else primaryPaint
                    canvas.drawLine(x, top, x, bottom, p)
                }
            }

            PaperTemplate.ENGINEERING_GRID -> {
                val engBase = if (darkPaper) 0xFF5FA88E.toInt() else 0xFF478E74.toInt()
                val engMinor = Paint(subtlePaint).apply {
                    color = withAlpha(engBase, if (darkPaper) 44 else 50)
                }
                val engMajor = Paint(majorPaint).apply {
                    color = withAlpha(engBase, if (darkPaper) 105 else 118)
                }
                val engBorder = Paint(majorPaint).apply {
                    color = withAlpha(engBase, if (darkPaper) 150 else 160)
                    strokeWidth = hairline * 1.8f
                }

                val sub = (spacing * 0.42f).coerceIn(14f, 24f)
                val left = padX
                val top = padY + 44f
                val cols = (((w - padX * 2f) / sub).toInt() / 5) * 5
                val rows = (((h - top - padY) / sub).toInt() / 5) * 5
                val right = left + cols * sub
                val bottom = top + rows * sub

                // Header engineering title boxes
                val headerRect = RectF(left, padY, right, top - 8f)
                canvas.drawRect(headerRect, engBorder)
                canvas.drawLine(left + (right - left) * 0.65f, padY, left + (right - left) * 0.65f, top - 8f, engMajor)
                canvas.drawLine(left + (right - left) * 0.84f, padY, left + (right - left) * 0.84f, top - 8f, engMajor)

                for (r in 0..rows) {
                    val y = top + r * sub
                    canvas.drawLine(left, y, right, y, if (r % 5 == 0) engMajor else engMinor)
                }
                for (c in 0..cols) {
                    val x = left + c * sub
                    canvas.drawLine(x, top, x, bottom, if (c % 5 == 0) engMajor else engMinor)
                }
                canvas.drawRect(left, top, right, bottom, engBorder)
            }

            PaperTemplate.DOT -> {
                val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = withAlpha(guideBase, if (darkPaper) 115 else 130)
                    style = Paint.Style.FILL
                }
                val step = (spacing * 0.8f).coerceIn(24f, 52f)
                val r = (hairline * 1.55f).coerceIn(1.3f, 2.4f)
                val cols = ((w - padX * 2f) / step).toInt().coerceAtLeast(4)
                val rows = ((h - padY * 2f) / step).toInt().coerceAtLeast(4)
                val startX = (w - cols * step) * 0.5f
                val startY = (h - rows * step) * 0.5f
                for (row in 0..rows) {
                    val y = startY + row * step
                    for (col in 0..cols) {
                        canvas.drawCircle(startX + col * step, y, r, dotPaint)
                    }
                }
            }

            PaperTemplate.HEXAGONAL_GRID -> {
                canvas.save()
                canvas.clipRect(padX, padY, w - padX, h - padY)
                drawHexGrid(canvas, padX, padY, w - padX, h - padY, radius = spacing * 0.78f, primaryPaint)
                canvas.restore()
                canvas.drawRect(padX, padY, w - padX, h - padY, majorPaint)
            }

            PaperTemplate.ISOMETRIC_GRID -> {
                canvas.save()
                canvas.clipRect(padX, padY, w - padX, h - padY)
                drawIsometricGrid(canvas, padX, padY, w - padX, h - padY, spacing = spacing * 1.0f, primaryPaint)
                canvas.restore()
                canvas.drawRect(padX, padY, w - padX, h - padY, majorPaint)
            }

            PaperTemplate.CORNELL_A, PaperTemplate.CORNELL_B -> {
                val isLeftCue = page.paperTemplate == PaperTemplate.CORNELL_A
                val headerY = padY + spacing * 2.6f
                val summaryY = h - padY - spacing * 5.2f
                val cueX = if (isLeftCue) padX + (w - padX * 2f) * 0.28f else w - padX - (w - padX * 2f) * 0.28f

                // Outer frame
                val frameRect = RectF(padX, padY, w - padX, h - padY)
                canvas.drawRoundRect(frameRect, 8f, 8f, majorPaint)

                // Header area with subtle Topic / Date guide
                canvas.drawText("TOPIC", padX + 16f, padY + 24f, labelPaint)
                canvas.drawText("DATE", w - padX - 180f, padY + 24f, labelPaint)
                canvas.drawLine(w - padX - 196f, padY + 8f, w - padX - 196f, headerY - 8f, subtlePaint)
                canvas.drawLine(padX, headerY, w - padX, headerY, marginPaint)

                // Vertical cue column divider (double line)
                canvas.drawLine(cueX, headerY, cueX, summaryY, marginPaint)
                canvas.drawLine(cueX + 4f, headerY, cueX + 4f, summaryY, withAlphaCopy(marginPaint, 55))

                // Section labels
                if (isLeftCue) {
                    canvas.drawText("CUES & KEYWORDS", padX + 14f, headerY + 24f, labelPaint)
                    canvas.drawText("NOTES", cueX + 18f, headerY + 24f, labelPaint)
                } else {
                    canvas.drawText("NOTES", padX + 14f, headerY + 24f, labelPaint)
                    canvas.drawText("CUES & KEYWORDS", cueX + 18f, headerY + 24f, labelPaint)
                }

                // Ruled lines inside Notes area
                val noteStart = if (isLeftCue) cueX + 16f else padX + 12f
                val noteEnd = if (isLeftCue) w - padX - 12f else cueX - 12f
                drawHorizontalLines(canvas, noteStart, noteEnd, headerY + spacing * 1.15f, summaryY - 8f, spacing, primaryPaint)

                // Summary footer with ruled lines
                canvas.drawLine(padX, summaryY, w - padX, summaryY, marginPaint)
                canvas.drawText("SUMMARY", padX + 16f, summaryY + 24f, labelPaint)
                drawHorizontalLines(canvas, padX + 12f, w - padX - 12f, summaryY + spacing * 1.1f, h - padY - 8f, spacing, primaryPaint)
            }

            PaperTemplate.CHECKLIST -> {
                val topHeader = padY + spacing * 1.8f
                canvas.drawText("CHECKLIST / TO-DO", padX + 4f, padY + 26f, labelPaint)
                canvas.drawLine(padX, topHeader, w - padX, topHeader, headerRulePaint)
                val checkSize = (spacing * 0.44f).coerceIn(14f, 22f)
                val boxX = padX + 12f
                val lineStart = boxX + checkSize + 18f
                var y = topHeader + spacing
                while (y < h - padY) {
                    val boxTop = y - checkSize - 4f
                    canvas.drawRoundRect(
                        RectF(boxX, boxTop, boxX + checkSize, boxTop + checkSize),
                        4f,
                        4f,
                        majorPaint,
                    )
                    canvas.drawLine(lineStart, y, w - padX, y, primaryPaint)
                    y += spacing
                }
            }

            PaperTemplate.WEEKLY_PLANNER -> {
                val topHeader = padY + 56f
                canvas.drawText("WEEKLY PLANNER", padX + 4f, padY + 24f, labelPaint)
                canvas.drawText("WEEK OF", w - padX - 210f, padY + 24f, labelPaint)
                canvas.drawLine(padX, topHeader, w - padX, topHeader, headerRulePaint)

                val days = listOf("MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY", "SUNDAY", "NOTES & GOALS")
                val cols = 2
                val rows = 4
                val gap = 16f
                val cellW = (w - padX * 2f - gap) / cols
                val cellH = (h - topHeader - padY - 16f - gap * (rows - 1)) / rows
                val cardStartY = topHeader + 16f

                val cardBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = withAlpha(guideBase, if (darkPaper) 22 else 18)
                    style = Paint.Style.FILL
                }
                for (idx in days.indices) {
                    val r = idx / cols
                    val c = idx % cols
                    val lx = padX + c * (cellW + gap)
                    val ty = cardStartY + r * (cellH + gap)
                    val rect = RectF(lx, ty, lx + cellW, ty + cellH)
                    canvas.drawRoundRect(rect, 10f, 10f, majorPaint)
                    // Subtle header ribbon
                    val ribbon = RectF(lx, ty, lx + cellW, ty + 32f)
                    canvas.drawRoundRect(ribbon, 10f, 10f, cardBgPaint)
                    canvas.drawLine(lx, ty + 32f, lx + cellW, ty + 32f, primaryPaint)
                    canvas.drawText(days[idx], lx + 12f, ty + 21f, labelPaint)
                    // Ruled writing lines inside each day card
                    val innerStep = (cellH - 44f) / 5f
                    if (innerStep >= 18f) {
                        var ly = ty + 32f + innerStep
                        while (ly < ty + cellH - 8f) {
                            canvas.drawLine(lx + 10f, ly, lx + cellW - 10f, ly, subtlePaint)
                            ly += innerStep
                        }
                    }
                }
            }

            PaperTemplate.MUSIC_SCORE, PaperTemplate.GUITAR_TABLATURE -> {
                val isTab = page.paperTemplate == PaperTemplate.GUITAR_TABLATURE
                val lines = if (isTab) 6 else 5
                val staffLineGap = (spacing * 0.34f).coerceIn(11f, 18f)
                val staffHeight = staffLineGap * (lines - 1)
                val blockGap = spacing * 2.15f
                val topHeader = padY + spacing * 1.9f

                // Title & composer line
                canvas.drawLine(w * 0.25f, padY + 34f, w * 0.75f, padY + 34f, primaryPaint)
                canvas.drawText(if (isTab) "GUITAR TABLATURE" else "MUSIC SCORE", padX, padY + 18f, labelPaint)

                val tabLabelPaint = Paint(labelPaint).apply {
                    textSize = (staffLineGap * 0.95f).coerceIn(11f, 16f)
                    textAlign = Paint.Align.CENTER
                }

                var top = topHeader
                while (top + staffHeight < h - padY) {
                    val left = padX
                    val right = w - padX
                    for (i in 0 until lines) {
                        val y = top + i * staffLineGap
                        canvas.drawLine(left, y, right, y, primaryPaint)
                    }
                    // Opening & closing double barlines + measure dividers
                    canvas.drawLine(left, top, left, top + staffHeight, majorPaint)
                    canvas.drawLine(right - 5f, top, right - 5f, top + staffHeight, primaryPaint)
                    canvas.drawLine(right, top, right, top + staffHeight, majorPaint)
                    val contentStart = if (isTab) left + 36f else left + 24f
                    val measureW = (right - contentStart) / 4f
                    for (m in 1..3) {
                        val mx = contentStart + m * measureW
                        canvas.drawLine(mx, top, mx, top + staffHeight, subtlePaint)
                    }
                    if (isTab) {
                        val tx = left + 18f
                        canvas.drawText("T", tx, top + staffHeight * 0.28f, tabLabelPaint)
                        canvas.drawText("A", tx, top + staffHeight * 0.60f, tabLabelPaint)
                        canvas.drawText("B", tx, top + staffHeight * 0.92f, tabLabelPaint)
                    }
                    top += staffHeight + blockGap
                }
            }
        }
    }

    private fun drawHorizontalLines(
        canvas: Canvas,
        startX: Float,
        endX: Float,
        startY: Float,
        endY: Float,
        spacing: Float,
        paint: Paint,
    ) {
        var y = startY
        while (y <= endY) {
            canvas.drawLine(startX, y, endX, y, paint)
            y += spacing
        }
    }

    private fun drawHexGrid(
        canvas: Canvas,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        radius: Float,
        paint: Paint,
    ) {
        val dx = radius * 1.5f
        val dy = radius * sqrt(3f)
        val path = Path()
        var col = 0
        var cx = left
        while (cx < right + radius) {
            var cy = top + if (col % 2 == 0) 0f else dy * 0.5f
            while (cy < bottom + radius) {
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

    private fun drawIsometricGrid(
        canvas: Canvas,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        spacing: Float,
        paint: Paint,
    ) {
        var x = left
        while (x <= right) {
            canvas.drawLine(x, top, x, bottom, paint)
            x += spacing
        }
        val slope = 0.57735027f
        val width = right - left
        val stepY = spacing * 2f * slope
        var y = top - width * slope
        while (y < bottom + width * slope) {
            canvas.drawLine(left, y, right, y + width * slope, paint)
            canvas.drawLine(left, y + width * slope, right, y, paint)
            y += stepY
        }
    }

    fun isDarkColor(argb: Int): Boolean {
        val lum = (0.299f * Color.red(argb) + 0.587f * Color.green(argb) + 0.114f * Color.blue(argb)) / 255f
        return lum < 0.45f
    }

    fun invertColorSmart(argb: Int): Int {
        val alpha = Color.alpha(argb)
        val r = Color.red(argb) / 255f
        val g = Color.green(argb) / 255f
        val b = Color.blue(argb) / 255f
        val maxC = maxOf(r, g, b)
        val minC = minOf(r, g, b)
        val l = (maxC + minC) * 0.5f
        val d = maxC - minC
        val s = if (d < 1e-5f) 0f else d / (1f - abs(2f * l - 1f))
        val h = when {
            d < 1e-5f -> 0f
            maxC == r -> 60f * (((g - b) / d) % 6f)
            maxC == g -> 60f * (((b - r) / d) + 2f)
            else -> 60f * (((r - g) / d) + 4f)
        }.let { if (it < 0f) it + 360f else it }

        val invertedL = (1f - l).coerceIn(0.06f, 0.96f)
        val c = (1f - abs(2f * invertedL - 1f)) * s
        val x = c * (1f - abs((h / 60f) % 2f - 1f))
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

    private fun withAlphaCopy(src: Paint, alpha: Int): Paint = Paint(src).apply { this.alpha = alpha }
}
