package com.saber.android.engine.ink

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RuntimeShader
import android.os.Build
import android.util.LruCache
import androidx.ink.brush.Brush
import androidx.ink.brush.StockBrushes
import com.saber.android.core.model.InkStroke
import com.saber.android.core.model.LineStyle
import com.saber.android.core.model.RectBounds
import com.saber.android.core.model.StrokePoint
import com.saber.android.core.model.ToolType
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * High-precision vector brush renderer bridging Jetpack Ink 1.0 [StockBrushes] for ~4ms wet ink
 * and hardware-accelerated GPU vector outline ribbons + AGSL RuntimeShaders for razor-sharp
 * committed dry ink at EVERY zoom level (25%–1000%, zero blurry bitmap upscaling!).
 */
object CreativeBrushShaders {

    private data class CachedStrokeGeometry(
        val path: Path,
        val isFilledRibbon: Boolean,
    )

    // Pre-built GPU vector Path cache so drawing hundreds of committed strokes takes < 1ms
    private val pathCache = LruCache<String, CachedStrokeGeometry>(1800)

    private const val PENCIL_AGSL = """
        uniform vec4 uColor;
        float hash(vec2 p) {
            vec3 p3 = fract(vec3(p.xyx) * 0.1031);
            p3 += dot(p3, p3.yzx + 33.33);
            return fract((p3.x + p3.y) * p3.z);
        }
        float noise(vec2 p) {
            vec2 i = floor(p);
            vec2 f = fract(p);
            vec2 u = f * f * (3.0 - 2.0 * f);
            return mix(
                mix(hash(i), hash(i + vec2(1.0, 0.0)), u.x),
                mix(hash(i + vec2(0.0, 1.0)), hash(i + vec2(1.0, 1.0)), u.x),
                u.y
            );
        }
        half4 main(float2 coord) {
            float n = noise(coord * 0.65) * 0.65 + noise(coord * 1.8) * 0.35;
            float grain = smoothstep(0.24, 0.82, n) * 0.85;
            return half4(uColor.rgb * grain, uColor.a * grain);
        }
    """

    private const val WATERCOLOR_AGSL = """
        uniform vec4 uColor;
        float hash(vec2 p) {
            return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453);
        }
        float noise(vec2 p) {
            vec2 i = floor(p);
            vec2 f = fract(p);
            vec2 u = f * f * (3.0 - 2.0 * f);
            return mix(
                mix(hash(i), hash(i + vec2(1.0, 0.0)), u.x),
                mix(hash(i + vec2(0.0, 1.0)), hash(i + vec2(1.0, 1.0)), u.x),
                u.y
            );
        }
        half4 main(float2 coord) {
            float pigment = 0.58 + 0.34 * noise(coord * 0.08);
            float alpha = uColor.a * 0.45 * pigment;
            return half4(uColor.rgb * alpha, alpha);
        }
    """

    fun clearCache() {
        pathCache.evictAll()
    }

    fun createJetpackInkBrush(
        toolType: ToolType,
        colorIntArgb: Int,
        size: Float,
        lineStyle: LineStyle,
    ): Brush {
        val family = when {
            toolType == ToolType.HIGHLIGHTER -> StockBrushes.highlighter()
            lineStyle != LineStyle.SOLID -> StockBrushes.dashedLine()
            toolType == ToolType.FOUNTAIN_PEN || toolType == ToolType.BRUSH_PEN || toolType == ToolType.CALLIGRAPHY ->
                StockBrushes.pressurePen()
            else -> StockBrushes.marker()
        }
        return Brush.createWithColorIntArgb(
            family = family,
            colorIntArgb = colorIntArgb,
            size = size.coerceAtLeast(1f),
            epsilon = 0.08f,
        )
    }

    /**
     * Renders committed dry strokes directly as razor-sharp vector paths onto [canvas]
     * (with optional [visiblePageRect] frustum culling for 120fps on large pages).
     * Highlighters composite in an overdraw-clear offscreen layer per color so overlapping
     * strokes never double-darken text.
     */
    fun drawCommittedStrokes(
        canvas: Canvas,
        strokes: List<InkStroke>,
        pageWidth: Float,
        pageHeight: Float,
        invertForDarkMode: Boolean,
        selectedStrokeIds: Set<String> = emptySet(),
        selectionHighlightColor: Int = 0xFF358DF1.toInt(),
        visiblePageRect: RectBounds? = null,
    ) {
        if (strokes.isEmpty()) return

        // 1. Highlighters below ink — grouped by color with overdraw-clear saveLayer
        val highlighters = strokes.filter {
            it.toolType == ToolType.HIGHLIGHTER &&
                (visiblePageRect == null || it.bounds.intersects(visiblePageRect))
        }
        if (highlighters.isNotEmpty()) {
            val grouped = highlighters.groupBy { it.colorArgb }
            val layerPaint = Paint().apply {
                alpha = 98
                xfermode = PorterDuffXfermode(
                    if (invertForDarkMode) PorterDuff.Mode.LIGHTEN else PorterDuff.Mode.DARKEN,
                )
            }
            val hlPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.SQUARE
                strokeJoin = Paint.Join.ROUND
            }
            val layerLeft = visiblePageRect?.left?.coerceAtLeast(0f) ?: 0f
            val layerTop = visiblePageRect?.top?.coerceAtLeast(0f) ?: 0f
            val layerRight = visiblePageRect?.right?.coerceAtMost(pageWidth) ?: pageWidth
            val layerBottom = visiblePageRect?.bottom?.coerceAtMost(pageHeight) ?: pageHeight

            for ((colorArgb, group) in grouped) {
                val saveCount = canvas.saveLayer(layerLeft, layerTop, layerRight, layerBottom, layerPaint)
                val baseColor = resolveColor(colorArgb.toInt(), invertForDarkMode)
                hlPaint.color = Color.argb(255, Color.red(baseColor), Color.green(baseColor), Color.blue(baseColor))
                for (stroke in group) {
                    hlPaint.strokeWidth = stroke.size
                    hlPaint.pathEffect = createDashEffect(stroke.lineStyle, stroke.size)
                    drawStrokeVector(canvas, stroke, hlPaint, forceCenterline = true)
                }
                canvas.restoreToCount(saveCount)
            }
        }

        // 2. All non-highlighter ink, creative brushes, and geometric shapes (crisp GPU vector!)
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
            style = Paint.Style.FILL
        }

        for (stroke in strokes) {
            if (stroke.toolType == ToolType.HIGHLIGHTER) continue
            if (visiblePageRect != null && !stroke.bounds.intersects(visiblePageRect)) continue

            val rawColor = resolveColor(stroke.colorArgb.toInt(), invertForDarkMode)
            val color = if (stroke.id in selectedStrokeIds) {
                blendColors(rawColor, selectionHighlightColor, 0.42f)
            } else {
                rawColor
            }
            val alphaInt = (stroke.opacity * 255f).toInt().coerceIn(20, 255)

            val geom = getOrBuildGeometry(stroke)
            if (geom.isFilledRibbon) {
                fillPaint.shader = null
                fillPaint.maskFilter = null
                fillPaint.color = color
                fillPaint.alpha = alphaInt
                when (stroke.toolType) {
                    ToolType.PENCIL -> applyPencilAppearance(fillPaint, color, stroke.size)
                    ToolType.WATERCOLOR -> applyWatercolorAppearance(fillPaint, color, stroke.size)
                    else -> Unit
                }
                canvas.drawPath(geom.path, fillPaint)
            } else {
                strokePaint.shader = null
                strokePaint.maskFilter = null
                strokePaint.color = color
                strokePaint.alpha = alphaInt
                strokePaint.strokeWidth = stroke.size
                strokePaint.strokeCap = if (stroke.toolType == ToolType.CALLIGRAPHY) Paint.Cap.BUTT else Paint.Cap.ROUND
                strokePaint.pathEffect = createDashEffect(stroke.lineStyle, stroke.size)
                when (stroke.toolType) {
                    ToolType.PENCIL -> applyPencilAppearance(strokePaint, color, stroke.size)
                    ToolType.WATERCOLOR -> applyWatercolorAppearance(strokePaint, color, stroke.size)
                    else -> Unit
                }
                if (stroke.points.size == 1) {
                    fillPaint.shader = strokePaint.shader
                    fillPaint.maskFilter = strokePaint.maskFilter
                    fillPaint.color = color
                    fillPaint.alpha = alphaInt
                    canvas.drawCircle(stroke.points[0].x, stroke.points[0].y, stroke.size * 0.5f, fillPaint)
                } else {
                    canvas.drawPath(geom.path, strokePaint)
                }
            }
        }
    }

    /**
     * Draws a single live/in-progress stroke smoothly without caching.
     */
    fun drawLivePreviewStroke(
        canvas: Canvas,
        points: List<StrokePoint>,
        toolType: ToolType,
        colorInt: Int,
        strokeSize: Float,
        lineStyle: LineStyle,
        pressureEnabled: Boolean,
        smoothingStrength: Float = 0.65f,
    ) {
        if (points.isEmpty()) return
        if (points.size == 1) {
            val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = colorInt
            }
            canvas.drawCircle(points[0].x, points[0].y, strokeSize * 0.5f, dotPaint)
            return
        }

        // Slow strokes arrive as dense near-duplicate samples whose raw normals/tangents
        // swing wildly and make the ribbon flicker. Run the same dedupe/resample/smooth
        // pipeline the committed stroke uses so the preview matches the dry ink.
        val previewPoints = if (points.size >= 3) {
            smoothPreviewPoints(points, toolType, strokeSize, smoothingStrength, pressureEnabled)
        } else {
            points
        }

        val useRibbon = pressureEnabled &&
            lineStyle == LineStyle.SOLID &&
            previewPoints.size >= 3 &&
            (toolType == ToolType.FOUNTAIN_PEN || toolType == ToolType.BRUSH_PEN || toolType == ToolType.CALLIGRAPHY)

        if (useRibbon) {
            val ribbon = buildVariableWidthRibbonPath(previewPoints, strokeSize, toolType, liveTip = true)
            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = colorInt
            }
            canvas.drawPath(ribbon, fillPaint)
        } else {
            val path = buildSmoothCenterlinePath(previewPoints, isAngularShape = false)
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeCap = if (toolType == ToolType.HIGHLIGHTER) Paint.Cap.SQUARE else Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                color = colorInt
                strokeWidth = strokeSize
                pathEffect = createDashEffect(lineStyle, strokeSize)
            }
            canvas.drawPath(path, p)
        }
    }

    /**
     * Smoothed/resampled point list used for the live preview ribbon. Pure (no Android
     * graphics types) so plain unit tests can assert preview geometry. Delegates to
     * [StrokeOptimizer.smoothPreviewPoints]: identical dedupe/resample/smooth pipeline
     * as committed strokes, minus pressure synthesis and end taper.
     */
    fun smoothPreviewPoints(
        points: List<StrokePoint>,
        toolType: ToolType,
        strokeSize: Float,
        strength: Float = 0.65f,
        pressureEnabled: Boolean = true,
    ): List<StrokePoint> = StrokeOptimizer.smoothPreviewPoints(
        rawPoints = points,
        toolType = toolType,
        strokeSize = strokeSize,
        strength = strength,
        pressureEnabled = pressureEnabled,
    )

    /**
     * Closed outline vertices (left edge -> tip -> right edge -> start) matching the
     * polygon [buildVariableWidthRibbonPath] fills. Pure helper for unit tests so the
     * preview ribbon can be bounds/self-intersection checked without a Canvas.
     * Uses the live-preview round tip (see [buildVariableWidthRibbonPath] `liveTip`).
     */
    fun ribbonOutlinePoints(
        pts: List<StrokePoint>,
        baseSize: Float,
        toolType: ToolType,
    ): List<Pair<Float, Float>> {
        val n = pts.size
        if (n < 2) return emptyList()

        var lastNx = 0f
        var lastNy = 1f
        val leftX = FloatArray(n)
        val leftY = FloatArray(n)
        val rightX = FloatArray(n)
        val rightY = FloatArray(n)
        val radii = FloatArray(n)
        for (i in 0 until n) {
            val prev = pts[(i - 1).coerceAtLeast(0)]
            val next = pts[(i + 1).coerceAtMost(n - 1)]
            val dx = next.x - prev.x
            val dy = next.y - prev.y
            val len = hypot(dx, dy)
            val nx: Float
            val ny: Float
            if (len > 1e-4f) {
                nx = -dy / len
                ny = dx / len
                lastNx = nx
                lastNy = ny
            } else {
                nx = lastNx
                ny = lastNy
            }
            val halfW = ribbonHalfWidth(pts[i].pressure, baseSize, toolType, dx, dy)
            radii[i] = halfW
            leftX[i] = pts[i].x + nx * halfW
            leftY[i] = pts[i].y + ny * halfW
            rightX[i] = pts[i].x - nx * halfW
            rightY[i] = pts[i].y - ny * halfW
        }

        val out = ArrayList<Pair<Float, Float>>(2 * n + 2)
        for (i in 0 until n) out.add(leftX[i] to leftY[i])
        val end = pts[n - 1]
        if (toolType != ToolType.CALLIGRAPHY) {
            // Round live tip: semicircle sampled around the endpoint normal.
            val endPrev = pts[n - 2]
            var tx = end.x - endPrev.x
            var ty = end.y - endPrev.y
            val elen = hypot(tx, ty)
            if (elen > 1e-4f) {
                tx /= elen
                ty /= elen
            } else {
                tx = lastNy
                ty = -lastNx
            }
            val endR = radii[n - 1]
            val nx = -ty
            val ny = tx
            val steps = 6
            for (s in 1 until steps) {
                val a = PI * s.toDouble() / steps
                val ca = cos(a).toFloat()
                val sa = sin(a).toFloat()
                // Point = end + R*(ca*tangent + sa*normal), sweeping left -> tip -> right.
                out.add((end.x + endR * (ca * tx + sa * nx)) to (end.y + endR * (ca * ty + sa * ny)))
            }
        }
        for (i in n - 1 downTo 0) out.add(rightX[i] to rightY[i])
        if (toolType != ToolType.CALLIGRAPHY) {
            out.add(leftX[0] to leftY[0])
        }
        return out
    }

    private fun ribbonHalfWidth(
        pressure: Float,
        baseSize: Float,
        toolType: ToolType,
        dx: Float,
        dy: Float,
    ): Float {
        val p = pressure.coerceIn(0.15f, 1.25f)
        val widthMultiplier = when (toolType) {
            ToolType.BRUSH_PEN -> 0.34f + p * 1.18f
            ToolType.CALLIGRAPHY -> {
                val angle = atan2(dy.toDouble(), dx.toDouble())
                val nib = 0.32f + 0.88f * abs(sin(angle - PI / 4.0)).toFloat()
                nib * (0.72f + p * 0.48f)
            }
            else -> 0.52f + p * 0.78f // Fountain Pen
        }
        return (baseSize * widthMultiplier * 0.5f).coerceAtLeast(0.45f)
    }

    private fun drawStrokeVector(
        canvas: Canvas,
        stroke: InkStroke,
        paint: Paint,
        forceCenterline: Boolean,
    ) {
        val pts = stroke.points
        if (pts.isEmpty()) return
        if (pts.size == 1) {
            val dotPaint = Paint(paint).apply { style = Paint.Style.FILL }
            canvas.drawCircle(pts[0].x, pts[0].y, stroke.size * 0.5f, dotPaint)
            return
        }
        val geom = if (forceCenterline) {
            CachedStrokeGeometry(buildSmoothCenterlinePath(pts, stroke.shapeKind != null), false)
        } else {
            getOrBuildGeometry(stroke)
        }
        canvas.drawPath(geom.path, paint)
    }

    private fun getOrBuildGeometry(stroke: InkStroke): CachedStrokeGeometry {
        val first = stroke.points.firstOrNull()
        val last = stroke.points.lastOrNull()
        val key = buildString {
            append(stroke.id)
            append('#')
            append(stroke.points.size)
            append('#')
            append(stroke.size.toBits())
            append('#')
            append(stroke.toolType.ordinal)
            append('#')
            append(stroke.lineStyle.ordinal)
            append('#')
            append(stroke.pressureEnabled)
            append('#')
            append(first?.x?.toBits() ?: 0)
            append(',')
            append(first?.y?.toBits() ?: 0)
            append(',')
            append(last?.x?.toBits() ?: 0)
            append(',')
            append(last?.y?.toBits() ?: 0)
        }
        pathCache.get(key)?.let { return it }

        val useVariableRibbon = stroke.pressureEnabled &&
            stroke.shapeKind == null &&
            stroke.lineStyle == LineStyle.SOLID &&
            stroke.points.size >= 3 &&
            (stroke.toolType == ToolType.FOUNTAIN_PEN ||
                stroke.toolType == ToolType.BRUSH_PEN ||
                stroke.toolType == ToolType.CALLIGRAPHY)

        val built = if (useVariableRibbon) {
            CachedStrokeGeometry(
                path = buildVariableWidthRibbonPath(stroke.points, stroke.size, stroke.toolType),
                isFilledRibbon = true,
            )
        } else {
            CachedStrokeGeometry(
                path = buildSmoothCenterlinePath(stroke.points, isAngularShape = stroke.shapeKind != null),
                isFilledRibbon = false,
            )
        }
        pathCache.put(key, built)
        return built
    }

    /**
     * Builds a single smooth quadratic midpoint Bézier centerline path (for Ballpoint, Shapes,
     * Dashed lines, Pencil, Watercolor, and Highlighters).
     */
    fun buildSmoothCenterlinePath(pts: List<StrokePoint>, isAngularShape: Boolean): Path {
        val path = Path()
        if (pts.isEmpty()) return path
        path.moveTo(pts[0].x, pts[0].y)
        if (isAngularShape || pts.size == 2) {
            for (i in 1 until pts.size) {
                path.lineTo(pts[i].x, pts[i].y)
            }
        } else {
            for (i in 1 until pts.lastIndex) {
                val midX = (pts[i].x + pts[i + 1].x) * 0.5f
                val midY = (pts[i].y + pts[i + 1].y) * 0.5f
                path.quadTo(pts[i].x, pts[i].y, midX, midY)
            }
            path.lineTo(pts.last().x, pts.last().y)
        }
        return path
    }

    /**
     * Builds a smooth, continuous variable-width filled outline polygon ribbon with rounded caps.
     * Eliminates choppy straight segments & joint knots on Fountain, Brush, and Calligraphy pens
     * while staying 100% razor-sharp vector at any zoom level.
     */
    fun buildVariableWidthRibbonPath(
        pts: List<StrokePoint>,
        baseSize: Float,
        toolType: ToolType,
        liveTip: Boolean = false,
    ): Path {
        val n = pts.size
        if (n < 2) return Path()

        val leftX = FloatArray(n)
        val leftY = FloatArray(n)
        val rightX = FloatArray(n)
        val rightY = FloatArray(n)
        val radii = FloatArray(n)

        var lastNx = 0f
        var lastNy = 1f

        for (i in 0 until n) {
            val prev = pts[(i - 1).coerceAtLeast(0)]
            val next = pts[(i + 1).coerceAtMost(n - 1)]
            val dx = next.x - prev.x
            val dy = next.y - prev.y
            val len = hypot(dx, dy)

            val nx: Float
            val ny: Float
            if (len > 1e-4f) {
                nx = -dy / len
                ny = dx / len
                lastNx = nx
                lastNy = ny
            } else {
                nx = lastNx
                ny = lastNy
            }

            val halfW = ribbonHalfWidth(pts[i].pressure, baseSize, toolType, dx, dy)
            radii[i] = halfW

            leftX[i] = pts[i].x + nx * halfW
            leftY[i] = pts[i].y + ny * halfW
            rightX[i] = pts[i].x - nx * halfW
            rightY[i] = pts[i].y - ny * halfW
        }

        val path = Path()
        path.moveTo(leftX[0], leftY[0])

        // Smooth left edge using quadratic midpoint interpolation
        for (i in 1 until n - 1) {
            val mx = (leftX[i] + leftX[i + 1]) * 0.5f
            val my = (leftY[i] + leftY[i + 1]) * 0.5f
            path.quadTo(leftX[i], leftY[i], mx, my)
        }
        path.lineTo(leftX[n - 1], leftY[n - 1])

        // Endcap around final point (unless Calligraphy flat nib). Committed strokes keep
        // the tangent-extension cap below. The live preview instead anchors a round cap on
        // the endpoint normal: extending along the noisiest last-segment tangent makes the
        // wet tip jump/flicker, especially on slow strokes.
        if (toolType != ToolType.CALLIGRAPHY) {
            val endPt = pts[n - 1]
            val endPrev = pts[n - 2]
            var edx = endPt.x - endPrev.x
            var edy = endPt.y - endPrev.y
            val elen = hypot(edx, edy)
            if (liveTip) {
                if (elen > 1e-4f) {
                    edx /= elen
                    edy /= elen
                } else {
                    edx = lastNy
                    edy = -lastNx
                }
                val endR = radii[n - 1]
                val nx = -edy
                val ny = edx
                val tipX = endPt.x + edx * endR
                val tipY = endPt.y + edy * endR
                // Control points stay on the cap circle (end +/- R*normal, tip +/- R*tangent
                // offsets collapse to the semicircle through the tip), so the quad bulge is
                // centred on the endpoint instead of chasing the raw tangent.
                path.quadTo(
                    endPt.x + nx * endR + edx * endR * 0.55f,
                    endPt.y + ny * endR + edy * endR * 0.55f,
                    tipX, tipY,
                )
                path.quadTo(
                    endPt.x - nx * endR + edx * endR * 0.55f,
                    endPt.y - ny * endR + edy * endR * 0.55f,
                    rightX[n - 1], rightY[n - 1],
                )
            } else {
                val l = elen.coerceAtLeast(1e-4f)
                val tx = edx / l
                val ty = edy / l
                val endR = radii[n - 1]
                val tipX = endPt.x + tx * endR
                val tipY = endPt.y + ty * endR
                path.quadTo(leftX[n - 1] + tx * endR, leftY[n - 1] + ty * endR, tipX, tipY)
                path.quadTo(rightX[n - 1] + tx * endR, rightY[n - 1] + ty * endR, rightX[n - 1], rightY[n - 1])
            }
        } else {
            path.lineTo(rightX[n - 1], rightY[n - 1])
        }

        // Smooth right edge back to start
        for (i in n - 2 downTo 1) {
            val mx = (rightX[i] + rightX[i - 1]) * 0.5f
            val my = (rightY[i] + rightY[i - 1]) * 0.5f
            path.quadTo(rightX[i], rightY[i], mx, my)
        }
        path.lineTo(rightX[0], rightY[0])

        // Smooth rounded startcap around initial point
        if (toolType != ToolType.CALLIGRAPHY) {
            val startPt = pts[0]
            val startNext = pts[1]
            val sdx = startPt.x - startNext.x
            val sdy = startPt.y - startNext.y
            val slen = hypot(sdx, sdy).coerceAtLeast(1e-4f)
            val tx = sdx / slen
            val ty = sdy / slen
            val startR = radii[0]
            val tipX = startPt.x + tx * startR
            val tipY = startPt.y + ty * startR
            path.quadTo(rightX[0] + tx * startR, rightY[0] + ty * startR, tipX, tipY)
            path.quadTo(leftX[0] + tx * startR, leftY[0] + ty * startR, leftX[0], leftY[0])
        }
        path.close()
        return path
    }

    private fun applyPencilAppearance(paint: Paint, color: Int, size: Float) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val shader = RuntimeShader(PENCIL_AGSL)
            shader.setFloatUniform(
                "uColor",
                Color.red(color) / 255f,
                Color.green(color) / 255f,
                Color.blue(color) / 255f,
                0.94f,
            )
            paint.shader = shader
            paint.maskFilter = BlurMaskFilter((size * 0.10f).coerceIn(0.3f, 1.2f), BlurMaskFilter.Blur.NORMAL)
        } else {
            paint.alpha = 195
            paint.maskFilter = BlurMaskFilter((size * 0.12f).coerceIn(0.4f, 1.4f), BlurMaskFilter.Blur.NORMAL)
        }
    }

    private fun applyWatercolorAppearance(paint: Paint, color: Int, size: Float) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val shader = RuntimeShader(WATERCOLOR_AGSL)
            shader.setFloatUniform(
                "uColor",
                Color.red(color) / 255f,
                Color.green(color) / 255f,
                Color.blue(color) / 255f,
                1f,
            )
            paint.shader = shader
            paint.maskFilter = BlurMaskFilter((size * 0.30f).coerceIn(0.8f, 5f), BlurMaskFilter.Blur.NORMAL)
        } else {
            paint.alpha = 115
            paint.maskFilter = BlurMaskFilter((size * 0.30f).coerceIn(0.8f, 5f), BlurMaskFilter.Blur.NORMAL)
        }
    }

    private fun createDashEffect(style: LineStyle, strokeSize: Float): DashPathEffect? {
        val u = strokeSize.coerceAtLeast(2f)
        return when (style) {
            LineStyle.SOLID -> null
            LineStyle.DOTTED -> DashPathEffect(floatArrayOf(0.5f, u * 2.2f), 0f)
            LineStyle.SHORT_DASH -> DashPathEffect(floatArrayOf(u * 2.5f, u * 2.2f), 0f)
            LineStyle.LONG_DASH -> DashPathEffect(floatArrayOf(u * 6f, u * 3f), 0f)
            LineStyle.MIXED_DASH -> DashPathEffect(floatArrayOf(u * 5f, u * 2f, u * 2f, u * 2f), 0f)
            LineStyle.DOT_DASH -> DashPathEffect(floatArrayOf(u * 4.5f, u * 2f, 0.5f, u * 2f), 0f)
        }
    }

    private fun resolveColor(color: Int, invert: Boolean): Int =
        if (invert) PaperBackgroundRenderer.invertColorSmart(color) else color

    private fun blendColors(c1: Int, c2: Int, ratio: Float): Int {
        val inv = 1f - ratio
        return Color.argb(
            Color.alpha(c1),
            (Color.red(c1) * inv + Color.red(c2) * ratio).toInt(),
            (Color.green(c1) * inv + Color.green(c2) * ratio).toInt(),
            (Color.blue(c1) * inv + Color.blue(c2) * ratio).toInt(),
        )
    }
}
