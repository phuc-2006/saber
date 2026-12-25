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
import androidx.ink.brush.Brush
import androidx.ink.brush.StockBrushes
import com.saber.android.core.model.InkStroke
import com.saber.android.core.model.LineStyle
import com.saber.android.core.model.ToolType
import kotlin.math.hypot

/**
 * Brush factory bridging Jetpack Ink 1.0 [StockBrushes] for 4ms front-buffered wet ink and
 * AGSL RuntimeShader (Android 13+) / high-precision Canvas rendering for Dry Ink creative brushes.
 */
object CreativeBrushShaders {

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
            float grain = smoothstep(0.24, 0.82, n) * 0.82;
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
            float pigment = 0.55 + 0.35 * noise(coord * 0.08);
            float alpha = uColor.a * 0.45 * pigment;
            return half4(uColor.rgb * alpha, alpha);
        }
    """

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
            epsilon = 0.1f,
        )
    }

    /**
     * Renders committed dry strokes on [canvas], compositing highlighters in an overdraw-clear
     * offscreen layer per color so overlapping strokes never double-darken text.
     */
    fun drawCommittedStrokes(
        canvas: Canvas,
        strokes: List<InkStroke>,
        pageWidth: Float,
        pageHeight: Float,
        invertForDarkMode: Boolean,
        selectedStrokeIds: Set<String> = emptySet(),
        selectionHighlightColor: Int = 0xFF358DF1.toInt(),
    ) {
        // 1. Highlighters below ink — grouped by color with overdraw-clear saveLayer
        val highlighters = strokes.filter { it.toolType == ToolType.HIGHLIGHTER }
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
            for ((colorArgb, group) in grouped) {
                val saveCount = canvas.saveLayer(0f, 0f, pageWidth, pageHeight, layerPaint)
                val baseColor = resolveColor(colorArgb.toInt(), invertForDarkMode)
                hlPaint.color = Color.argb(255, Color.red(baseColor), Color.green(baseColor), Color.blue(baseColor))
                for (stroke in group) {
                    hlPaint.strokeWidth = stroke.size
                    hlPaint.pathEffect = createDashEffect(stroke.lineStyle, stroke.size)
                    drawSmoothStrokePath(canvas, stroke, hlPaint, variablePressure = false)
                }
                canvas.restoreToCount(saveCount)
            }
        }

        // 2. All non-highlighter ink, brushes, and shapes
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        for (stroke in strokes) {
            if (stroke.toolType == ToolType.HIGHLIGHTER) continue
            val rawColor = resolveColor(stroke.colorArgb.toInt(), invertForDarkMode)
            val color = if (stroke.id in selectedStrokeIds) {
                blendColors(rawColor, selectionHighlightColor, 0.45f)
            } else {
                rawColor
            }

            paint.shader = null
            paint.maskFilter = null
            paint.color = color
            paint.alpha = (stroke.opacity * 255f).toInt().coerceIn(20, 255)
            paint.strokeWidth = stroke.size
            paint.strokeCap = if (stroke.toolType == ToolType.CALLIGRAPHY) Paint.Cap.BUTT else Paint.Cap.ROUND
            paint.pathEffect = createDashEffect(stroke.lineStyle, stroke.size)

            when (stroke.toolType) {
                ToolType.PENCIL -> applyPencilAppearance(paint, color, stroke.size)
                ToolType.WATERCOLOR -> applyWatercolorAppearance(paint, color, stroke.size)
                else -> Unit
            }

            val useVariablePressure = stroke.pressureEnabled &&
                stroke.shapeKind == null &&
                stroke.lineStyle == LineStyle.SOLID &&
                (stroke.toolType == ToolType.FOUNTAIN_PEN || stroke.toolType == ToolType.BRUSH_PEN || stroke.toolType == ToolType.CALLIGRAPHY)

            drawSmoothStrokePath(canvas, stroke, paint, variablePressure = useVariablePressure)
        }
    }

    private fun applyPencilAppearance(paint: Paint, color: Int, size: Float) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val shader = RuntimeShader(PENCIL_AGSL)
            shader.setFloatUniform(
                "uColor",
                Color.red(color) / 255f,
                Color.green(color) / 255f,
                Color.blue(color) / 255f,
                0.92f,
            )
            paint.shader = shader
            paint.maskFilter = BlurMaskFilter((size * 0.14f).coerceIn(0.4f, 1.8f), BlurMaskFilter.Blur.NORMAL)
        } else {
            paint.alpha = 185
            paint.maskFilter = BlurMaskFilter((size * 0.18f).coerceIn(0.5f, 2f), BlurMaskFilter.Blur.NORMAL)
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
            paint.maskFilter = BlurMaskFilter((size * 0.35f).coerceIn(1f, 6f), BlurMaskFilter.Blur.NORMAL)
        } else {
            paint.alpha = 115
            paint.maskFilter = BlurMaskFilter((size * 0.35f).coerceIn(1f, 6f), BlurMaskFilter.Blur.NORMAL)
        }
    }

    private fun drawSmoothStrokePath(
        canvas: Canvas,
        stroke: InkStroke,
        paint: Paint,
        variablePressure: Boolean,
    ) {
        val pts = stroke.points
        if (pts.isEmpty()) return
        if (pts.size == 1) {
            val dotPaint = Paint(paint).apply { style = Paint.Style.FILL }
            canvas.drawCircle(pts[0].x, pts[0].y, stroke.size * 0.5f, dotPaint)
            return
        }

        if (variablePressure && pts.size >= 3) {
            // Segment-by-segment quadratic interpolation with pressure-modulated width
            for (i in 1 until pts.size) {
                val p0 = pts[i - 1]
                val p1 = pts[i]
                val avgP = ((p0.pressure + p1.pressure) * 0.5f).coerceIn(0.15f, 1.3f)
                val pressureFactor = when (stroke.toolType) {
                    ToolType.BRUSH_PEN -> 0.35f + avgP * 1.25f
                    ToolType.CALLIGRAPHY -> {
                        val angle = kotlin.math.atan2((p1.y - p0.y).toDouble(), (p1.x - p0.x).toDouble())
                        val nibFactor = 0.35f + 0.85f * kotlin.math.abs(kotlin.math.sin(angle - Math.PI / 4.0)).toFloat()
                        nibFactor * (0.7f + avgP * 0.5f)
                    }
                    else -> 0.55f + avgP * 0.85f
                }
                paint.strokeWidth = (stroke.size * pressureFactor).coerceAtLeast(0.8f)
                canvas.drawLine(p0.x, p0.y, p1.x, p1.y, paint)
            }
            return
        }

        val path = Path()
        path.moveTo(pts[0].x, pts[0].y)
        if (stroke.shapeKind != null || pts.size == 2) {
            for (i in 1 until pts.size) {
                path.lineTo(pts[i].x, pts[i].y)
            }
        } else {
            // Smooth quadratic midpoint Bézier curve
            for (i in 1 until pts.lastIndex) {
                val midX = (pts[i].x + pts[i + 1].x) * 0.5f
                val midY = (pts[i].y + pts[i + 1].y) * 0.5f
                path.quadTo(pts[i].x, pts[i].y, midX, midY)
            }
            path.lineTo(pts.last().x, pts.last().y)
        }
        canvas.drawPath(path, paint)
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
