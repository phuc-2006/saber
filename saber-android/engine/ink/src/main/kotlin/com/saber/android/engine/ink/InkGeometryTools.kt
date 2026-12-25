package com.saber.android.engine.ink

import com.saber.android.core.model.EraserFilter
import com.saber.android.core.model.EraserMode
import com.saber.android.core.model.FloatingTextBox
import com.saber.android.core.model.InkStroke
import com.saber.android.core.model.LassoMode
import com.saber.android.core.model.NotePage
import com.saber.android.core.model.RectBounds
import com.saber.android.core.model.RulerMode
import com.saber.android.core.model.ShapeKind
import com.saber.android.core.model.StrokePoint
import com.saber.android.core.model.StudyTapeItem
import java.util.UUID
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

data class RecognizedShape(
    val kind: ShapeKind,
    val canonicalPoints: List<StrokePoint>,
)

/**
 * Geometric Hold-to-Draw recognizer supporting Lines, Arrows, Circles, Ovals, Rectangles, and Triangles.
 * Designed for zero-latency on-device execution when the user pauses their stylus at stroke end.
 */
object HoldToDrawRecognizer {

    fun recognize(rawPoints: List<StrokePoint>): RecognizedShape? {
        if (rawPoints.size < 4) return null
        val bounds = RectBounds.fromPoints(rawPoints)
        val diag = hypot(bounds.width, bounds.height)
        if (diag < 20f) return null

        val first = rawPoints.first()
        val last = rawPoints.last()
        val pathLength = computePathLength(rawPoints)
        if (pathLength <= 1f) return null

        val endToEnd = hypot(last.x - first.x, last.y - first.y)

        // 1. Straight line check (high straightness ratio)
        if (endToEnd / pathLength > 0.90f) {
            val snapped = snapAngleIfClose(first, last)
            return RecognizedShape(ShapeKind.LINE, listOf(first, snapped))
        }

        // Closed shape threshold: start and end reasonably close relative to bounding diagonal
        val isClosed = endToEnd < diag * 0.38f
        if (!isClosed) {
            // Check for simple polyline / arrow? Fallback to snapped line if mostly linear
            val maxPerp = maxDistanceFromSegment(rawPoints, first, last)
            if (maxPerp < endToEnd * 0.14f) {
                return RecognizedShape(ShapeKind.LINE, listOf(first, snapAngleIfClose(first, last)))
            }
            return null
        }

        // 2. Circle / Oval radial fit check
        val cx = bounds.centerX
        val cy = bounds.centerY
        val rx = (bounds.width * 0.5f).coerceAtLeast(1f)
        val ry = (bounds.height * 0.5f).coerceAtLeast(1f)
        val ellipseErrors = rawPoints.map { p ->
            val nx = (p.x - cx) / rx
            val ny = (p.y - cy) / ry
            abs(hypot(nx, ny) - 1f)
        }
        val avgEllipseErr = ellipseErrors.average().toFloat()
        if (avgEllipseErr < 0.16f) {
            val aspect = min(rx, ry) / max(rx, ry)
            val isCircle = aspect > 0.80f
            val finalRx = if (isCircle) (rx + ry) * 0.5f else rx
            val finalRy = if (isCircle) finalRx else ry
            val pts = generateEllipsePoints(cx, cy, finalRx, finalRy)
            return RecognizedShape(if (isCircle) ShapeKind.CIRCLE else ShapeKind.OVAL, pts)
        }

        // 3. Polygon simplification via Ramer-Douglas-Peucker to distinguish Triangle vs Rectangle
        val simplified = rdpSimplify(rawPoints, epsilon = diag * 0.065f)
        val corners = simplified.dropLast(1)
        if (corners.size == 3) {
            val closedTri = corners + corners.first()
            return RecognizedShape(ShapeKind.TRIANGLE, closedTri)
        }

        // 4. Default closed angular shape -> clean axis-aligned Rectangle
        val rectPts = listOf(
            StrokePoint(bounds.left, bounds.top),
            StrokePoint(bounds.right, bounds.top),
            StrokePoint(bounds.right, bounds.bottom),
            StrokePoint(bounds.left, bounds.bottom),
            StrokePoint(bounds.left, bounds.top),
        )
        return RecognizedShape(ShapeKind.RECTANGLE, rectPts)
    }

    fun generateShapePoints(kind: ShapeKind, start: StrokePoint, end: StrokePoint): List<StrokePoint> {
        val left = min(start.x, end.x)
        val right = max(start.x, end.x)
        val top = min(start.y, end.y)
        val bottom = max(start.y, end.y)
        val cx = (left + right) * 0.5f
        val cy = (top + bottom) * 0.5f
        val rx = (right - left) * 0.5f
        val ry = (bottom - top) * 0.5f

        return when (kind) {
            ShapeKind.LINE, ShapeKind.POLYLINE -> listOf(start, snapAngleIfClose(start, end))
            ShapeKind.ARROW -> generateArrowPoints(start, end, doubleEnded = false)
            ShapeKind.DOUBLE_ARROW -> generateArrowPoints(start, end, doubleEnded = true)
            ShapeKind.RECTANGLE, ShapeKind.ROUNDED_RECT -> listOf(
                StrokePoint(left, top),
                StrokePoint(right, top),
                StrokePoint(right, bottom),
                StrokePoint(left, bottom),
                StrokePoint(left, top),
            )
            ShapeKind.CIRCLE -> {
                val r = max(rx, ry)
                generateEllipsePoints(cx, cy, r, r)
            }
            ShapeKind.OVAL -> generateEllipsePoints(cx, cy, rx, ry)
            ShapeKind.TRIANGLE -> listOf(
                StrokePoint(cx, top),
                StrokePoint(right, bottom),
                StrokePoint(left, bottom),
                StrokePoint(cx, top),
            )
            ShapeKind.POLYGON -> generateRegularPolygon(cx, cy, max(rx, ry), sides = 6)
        }
    }

    private fun generateArrowPoints(start: StrokePoint, end: StrokePoint, doubleEnded: Boolean): List<StrokePoint> {
        val angle = atan2((end.y - start.y).toDouble(), (end.x - start.x).toDouble())
        val len = hypot(end.x - start.x, end.y - start.y)
        val headLen = (len * 0.22f).coerceIn(14f, 44f)
        val spread = Math.toRadians(28.0)

        val head1 = StrokePoint(
            (end.x - headLen * cos(angle - spread)).toFloat(),
            (end.y - headLen * sin(angle - spread)).toFloat(),
        )
        val head2 = StrokePoint(
            (end.x - headLen * cos(angle + spread)).toFloat(),
            (end.y - headLen * sin(angle + spread)).toFloat(),
        )
        val list = mutableListOf(start, end, head1, end, head2)
        if (doubleEnded) {
            val revAngle = angle + PI
            val tail1 = StrokePoint(
                (start.x - headLen * cos(revAngle - spread)).toFloat(),
                (start.y - headLen * sin(revAngle - spread)).toFloat(),
            )
            val tail2 = StrokePoint(
                (start.x - headLen * cos(revAngle + spread)).toFloat(),
                (start.y - headLen * sin(revAngle + spread)).toFloat(),
            )
            list.addAll(listOf(end, start, tail1, start, tail2))
        }
        return list
    }

    private fun generateEllipsePoints(cx: Float, cy: Float, rx: Float, ry: Float, segments: Int = 48): List<StrokePoint> =
        (0..segments).map { i ->
            val theta = (2.0 * PI * i) / segments
            StrokePoint(
                x = (cx + rx * cos(theta)).toFloat(),
                y = (cy + ry * sin(theta)).toFloat(),
            )
        }

    private fun generateRegularPolygon(cx: Float, cy: Float, r: Float, sides: Int): List<StrokePoint> =
        (0..sides).map { i ->
            val theta = (2.0 * PI * i) / sides - PI / 2.0
            StrokePoint(
                x = (cx + r * cos(theta)).toFloat(),
                y = (cy + r * sin(theta)).toFloat(),
            )
        }

    private fun snapAngleIfClose(start: StrokePoint, end: StrokePoint): StrokePoint {
        val dx = end.x - start.x
        val dy = end.y - start.y
        val len = hypot(dx, dy)
        if (len < 1f) return end
        val deg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble()))
        val nearest45 = Math.round(deg / 45.0) * 45.0
        if (abs(deg - nearest45) <= 6.0) {
            val rad = Math.toRadians(nearest45)
            return StrokePoint(
                x = (start.x + len * cos(rad)).toFloat(),
                y = (start.y + len * sin(rad)).toFloat(),
                pressure = end.pressure,
            )
        }
        return end
    }

    private fun computePathLength(pts: List<StrokePoint>): Float {
        var total = 0f
        for (i in 1 until pts.size) {
            total += hypot(pts[i].x - pts[i - 1].x, pts[i].y - pts[i - 1].y)
        }
        return total
    }

    private fun maxDistanceFromSegment(pts: List<StrokePoint>, a: StrokePoint, b: StrokePoint): Float {
        var maxD = 0f
        for (p in pts) {
            maxD = max(maxD, pointToSegmentDistance(p.x, p.y, a.x, a.y, b.x, b.y))
        }
        return maxD
    }

    private fun rdpSimplify(points: List<StrokePoint>, epsilon: Float): List<StrokePoint> {
        if (points.size < 3) return points
        var maxDist = 0f
        var index = 0
        val start = points.first()
        val end = points.last()
        for (i in 1 until points.lastIndex) {
            val d = pointToSegmentDistance(points[i].x, points[i].y, start.x, start.y, end.x, end.y)
            if (d > maxDist) {
                maxDist = d
                index = i
            }
        }
        return if (maxDist > epsilon) {
            val left = rdpSimplify(points.subList(0, index + 1), epsilon)
            val right = rdpSimplify(points.subList(index, points.size), epsilon)
            left.dropLast(1) + right
        } else {
            listOf(start, end)
        }
    }
}

/**
 * Fast on-device Scribble-to-Erase gesture detector.
 * Detects rapid zig-zag direction reversals overlapping existing strokes.
 */
object ScribbleToEraseDetector {

    fun isScribbleGesture(points: List<StrokePoint>): Boolean {
        if (points.size < 12) return false
        val bounds = RectBounds.fromPoints(points)
        val diag = hypot(bounds.width, bounds.height)
        if (diag < 25f) return false

        var pathLen = 0f
        var sharpReversals = 0
        var prevDx = 0f
        var prevDy = 0f
        var hasPrevVec = false

        for (i in 1 until points.size) {
            val dx = points[i].x - points[i - 1].x
            val dy = points[i].y - points[i - 1].y
            val segLen = hypot(dx, dy)
            if (segLen < 4f) continue
            pathLen += segLen

            if (hasPrevVec) {
                val prevLen = hypot(prevDx, prevDy)
                if (prevLen > 0f) {
                    val dot = (dx * prevDx + dy * prevDy) / (segLen * prevLen)
                    if (dot < -0.55f) {
                        sharpReversals++
                    }
                }
            }
            prevDx = dx
            prevDy = dy
            hasPrevVec = true
        }

        // High ink density inside compact bounding box + >= 3 sharp reversals
        val densityRatio = pathLen / diag
        return sharpReversals >= 3 && densityRatio >= 2.8f
    }

    fun findStrokesToErase(scribblePoints: List<StrokePoint>, existing: List<InkStroke>): Set<String> {
        val scribbleBounds = RectBounds.fromPoints(scribblePoints, padding = 10f)
        return existing
            .filter { !it.isLocked && it.bounds.intersects(scribbleBounds) }
            .filter { stroke ->
                stroke.points.any { p -> scribbleBounds.contains(p.x, p.y) }
            }
            .map { it.id }
            .toSet()
    }
}

data class EraseResult(
    val remainingStrokes: List<InkStroke>,
    val changed: Boolean,
)

/**
 * Smart Eraser supporting both Stroke Eraser and Precision/Pixel-Split Eraser with type filters.
 */
object SmartEraser {

    fun eraseAt(
        strokes: List<InkStroke>,
        eraserX: Float,
        eraserY: Float,
        eraserRadius: Float,
        mode: EraserMode,
        filter: EraserFilter,
    ): EraseResult {
        val eraserBox = RectBounds(
            left = eraserX - eraserRadius,
            top = eraserY - eraserRadius,
            right = eraserX + eraserRadius,
            bottom = eraserY + eraserRadius,
        )
        var changed = false
        val out = ArrayList<InkStroke>(strokes.size)

        for (stroke in strokes) {
            if (stroke.isLocked || !matchesFilter(stroke, filter) || !stroke.bounds.intersects(eraserBox)) {
                out.add(stroke)
                continue
            }

            val hitRadius = eraserRadius + stroke.size * 0.5f
            when (mode) {
                EraserMode.STROKE -> {
                    if (intersectsStroke(stroke.points, eraserX, eraserY, hitRadius)) {
                        changed = true
                    } else {
                        out.add(stroke)
                    }
                }
                EraserMode.PIXEL_PARTIAL -> {
                    val split = splitStrokeAroundEraser(stroke, eraserX, eraserY, hitRadius)
                    if (split == null) {
                        out.add(stroke)
                    } else {
                        changed = true
                        out.addAll(split)
                    }
                }
            }
        }
        return EraseResult(out, changed)
    }

    private fun matchesFilter(stroke: InkStroke, filter: EraserFilter): Boolean = when {
        stroke.isHighlighter() -> filter.eraseHighlighter
        stroke.isShape() -> filter.eraseShapes
        else -> filter.eraseInk
    }

    private fun intersectsStroke(points: List<StrokePoint>, x: Float, y: Float, radius: Float): Boolean {
        if (points.size == 1) {
            return hypot(points[0].x - x, points[0].y - y) <= radius
        }
        for (i in 1 until points.size) {
            val d = pointToSegmentDistance(x, y, points[i - 1].x, points[i - 1].y, points[i].x, points[i].y)
            if (d <= radius) return true
        }
        return false
    }

    private fun splitStrokeAroundEraser(
        stroke: InkStroke,
        x: Float,
        y: Float,
        radius: Float,
    ): List<InkStroke>? {
        val pts = stroke.points
        if (pts.isEmpty()) return null
        var anyErased = false
        val segments = mutableListOf<MutableList<StrokePoint>>()
        var current = mutableListOf<StrokePoint>()

        for (pt in pts) {
            val inside = hypot(pt.x - x, pt.y - y) <= radius
            if (inside) {
                anyErased = true
                if (current.size >= 2) {
                    segments.add(current)
                }
                current = mutableListOf()
            } else {
                current.add(pt)
            }
        }
        if (current.size >= 2) {
            segments.add(current)
        }
        if (!anyErased) return null

        return segments.map { segPts ->
            stroke.copy(
                id = UUID.randomUUID().toString(),
                shapeKind = null,
                points = segPts,
                bounds = RectBounds.fromPoints(segPts, padding = stroke.size),
            )
        }
    }
}

/**
 * Lasso selection engine (Freeform polygon + Rectangle), affine transforms (move/scale/rotate),
 * and Handwriting Straightener (estimates baseline tilt angle via linear regression and levels ink).
 */
object LassoEngine {

    fun selectStrokes(
        strokes: List<InkStroke>,
        lassoPath: List<StrokePoint>,
        mode: LassoMode,
        includeLocked: Boolean = false,
    ): Set<String> {
        if (lassoPath.size < 2) return emptySet()
        val lassoBounds = RectBounds.fromPoints(lassoPath)
        return strokes
            .filter { (includeLocked || !it.isLocked) && it.bounds.intersects(lassoBounds) }
            .filter { stroke ->
                val hitCount = stroke.points.count { pt ->
                    when (mode) {
                        LassoMode.RECTANGLE -> lassoBounds.contains(pt.x, pt.y)
                        LassoMode.FREEFORM -> pointInPolygon(pt.x, pt.y, lassoPath)
                    }
                }
                hitCount > 0 && hitCount >= (stroke.points.size * 0.35f).toInt().coerceAtLeast(1)
            }
            .map { it.id }
            .toSet()
    }

    fun transformStroke(
        stroke: InkStroke,
        pivotX: Float,
        pivotY: Float,
        translateX: Float = 0f,
        translateY: Float = 0f,
        scale: Float = 1f,
        rotationRad: Float = 0f,
    ): InkStroke {
        val cosR = cos(rotationRad.toDouble()).toFloat()
        val sinR = sin(rotationRad.toDouble()).toFloat()
        val transformed = stroke.points.map { p ->
            val dx = (p.x - pivotX) * scale
            val dy = (p.y - pivotY) * scale
            val rx = dx * cosR - dy * sinR + pivotX + translateX
            val ry = dx * sinR + dy * cosR + pivotY + translateY
            p.copy(x = rx, y = ry)
        }
        return stroke.copy(
            size = (stroke.size * scale).coerceIn(0.8f, 80f),
            points = transformed,
            bounds = RectBounds.fromPoints(transformed, padding = stroke.size * scale),
        )
    }

    /**
     * Estimates the dominant tilt angle of selected handwritten strokes via least-squares baseline
     * regression and rotates them to level horizontal alignment.
     */
    fun straightenHandwriting(strokes: List<InkStroke>): List<InkStroke> {
        if (strokes.isEmpty()) return strokes
        val allPoints = strokes.flatMap { it.points }
        if (allPoints.size < 4) return strokes

        val meanX = allPoints.map { it.x.toDouble() }.average()
        val meanY = allPoints.map { it.y.toDouble() }.average()

        var covXY = 0.0
        var varX = 0.0
        for (p in allPoints) {
            val dx = p.x - meanX
            val dy = p.y - meanY
            covXY += dx * dy
            varX += dx * dx
        }
        if (varX < 1e-3) return strokes

        val slope = covXY / varX
        val angleRad = atan2(slope, 1.0)
        // Guard against rotating near-vertical drawings excessively
        if (abs(Math.toDegrees(angleRad)) > 35.0) return strokes

        return strokes.map { stroke ->
            transformStroke(
                stroke = stroke,
                pivotX = meanX.toFloat(),
                pivotY = meanY.toFloat(),
                rotationRad = (-angleRad).toFloat(),
            )
        }
    }

    fun pointInPolygon(x: Float, y: Float, polygon: List<StrokePoint>): Boolean {
        if (polygon.size < 3) return false
        var inside = false
        var j = polygon.lastIndex
        for (i in polygon.indices) {
            val xi = polygon[i].x
            val yi = polygon[i].y
            val xj = polygon[j].x
            val yj = polygon[j].y
            val intersect = ((yi > y) != (yj > y)) &&
                (x < (xj - xi) * (y - yi) / ((yj - yi).takeIf { abs(it) > 1e-6f } ?: 1e-6f) + xi)
            if (intersect) inside = !inside
            j = i
        }
        return inside
    }
}

/**
 * Vertical Insert Space tool: shifts all ink, study tapes, and text boxes below [cutY] by [deltaY].
 */
object InsertSpaceEngine {

    fun applyVerticalSpace(page: NotePage, cutY: Float, deltaY: Float): NotePage {
        if (abs(deltaY) < 1f) return page
        val updatedStrokes = page.strokes.map { stroke ->
            if (stroke.bounds.top >= cutY) stroke.shifted(0f, deltaY) else stroke
        }
        val updatedTapes = page.studyTapes.map { tape ->
            if (tape.y >= cutY) tape.copy(y = (tape.y + deltaY).coerceAtLeast(0f)) else tape
        }
        val updatedTexts = page.textBoxes.map { box ->
            if (box.y >= cutY) box.copy(y = (box.y + deltaY).coerceAtLeast(0f)) else box
        }
        val newHeight = (page.height + deltaY).coerceAtLeast(400f)
        return page.copy(
            height = newHeight,
            strokes = updatedStrokes,
            studyTapes = updatedTapes,
            textBoxes = updatedTexts,
        )
    }
}

/**
 * Interactive Ruler state and snap projection (Straight Edge / Protractor / Set Square).
 */
data class RulerState(
    val visible: Boolean = false,
    val mode: RulerMode = RulerMode.STRAIGHT_EDGE,
    val centerX: Float = 500f,
    val centerY: Float = 450f,
    val angleDegrees: Float = 0f,
    val length: Float = 680f,
    val thickness: Float = 96f,
) {
    /**
     * If point (x, y) is close to the ruler's drawing edge, returns the snapped point on the edge.
     */
    fun snapPointIfNearEdge(x: Float, y: Float, snapThreshold: Float = 32f): Pair<Float, Float>? {
        if (!visible) return null
        val rad = Math.toRadians(angleDegrees.toDouble())
        val cosA = cos(rad).toFloat()
        val sinA = sin(rad).toFloat()

        // Transform into ruler-local coordinates
        val dx = x - centerX
        val dy = y - centerY
        val localX = dx * cosA + dy * sinA
        val localY = -dx * sinA + dy * cosA

        if (mode == RulerMode.PROTRACTOR_180 || mode == RulerMode.PROTRACTOR_360) {
            val radius = length * 0.35f
            val distFromArc = abs(hypot(localX, localY) - radius)
            if (distFromArc <= snapThreshold && (mode == RulerMode.PROTRACTOR_360 || localY <= 0f)) {
                val theta = atan2(localY.toDouble(), localX.toDouble())
                val snappedLocalX = (radius * cos(theta)).toFloat()
                val snappedLocalY = (radius * sin(theta)).toFloat()
                return toWorld(snappedLocalX, snappedLocalY, cosA, sinA)
            }
            return null
        }

        val halfLen = length * 0.5f
        val halfThick = thickness * 0.5f
        if (localX !in (-halfLen - 20f)..(halfLen + 20f)) return null

        val distTop = abs(localY + halfThick)
        val distBottom = abs(localY - halfThick)
        return when {
            distTop <= snapThreshold -> toWorld(localX.coerceIn(-halfLen, halfLen), -halfThick, cosA, sinA)
            distBottom <= snapThreshold -> toWorld(localX.coerceIn(-halfLen, halfLen), halfThick, cosA, sinA)
            else -> null
        }
    }

    private fun toWorld(lx: Float, ly: Float, cosA: Float, sinA: Float): Pair<Float, Float> {
        val wx = lx * cosA - ly * sinA + centerX
        val wy = lx * sinA + ly * cosA + centerY
        return wx to wy
    }
}

fun pointToSegmentDistance(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
    val dx = bx - ax
    val dy = by - ay
    val lenSq = dx * dx + dy * dy
    if (lenSq < 1e-6f) return hypot(px - ax, py - ay)
    val t = (((px - ax) * dx + (py - ay) * dy) / lenSq).coerceIn(0f, 1f)
    val projX = ax + t * dx
    val projY = ay + t * dy
    return hypot(px - projX, py - projY)
}

/**
 * Pure-Kotlin viewport camera transform controller handling zoom clamping and
 * exact page-space <-> view-space coordinate round-trips.
 */
class ViewportTransformController(
    val minScale: Float = 0.25f,
    val maxScale: Float = 10f,
) {
    var scale: Float = 1f
        private set
    var offsetX: Float = 0f
        private set
    var offsetY: Float = 0f
        private set

    fun fitPageToWidth(viewWidth: Float, pageWidth: Float, horizontalMargin: Float = 36f, topOffset: Float = 120f) {
        if (viewWidth <= 0f || pageWidth <= 0f) return
        scale = ((viewWidth - horizontalMargin * 2f) / pageWidth).coerceIn(0.3f, 2.5f)
        offsetX = (viewWidth - pageWidth * scale) * 0.5f
        offsetY = topOffset
    }

    fun zoomAround(focusViewX: Float, focusViewY: Float, factor: Float) {
        val prevScale = scale
        val nextScale = (scale * factor).coerceIn(minScale, maxScale)
        val ratio = nextScale / prevScale
        offsetX = focusViewX - (focusViewX - offsetX) * ratio
        offsetY = focusViewY - (focusViewY - offsetY) * ratio
        scale = nextScale
    }

    fun panBy(dx: Float, dy: Float) {
        offsetX += dx
        offsetY += dy
    }

    fun viewToPage(viewX: Float, viewY: Float): Pair<Float, Float> =
        ((viewX - offsetX) / scale) to ((viewY - offsetY) / scale)

    fun pageToView(pageX: Float, pageY: Float): Pair<Float, Float> =
        (pageX * scale + offsetX) to (pageY * scale + offsetY)
}

