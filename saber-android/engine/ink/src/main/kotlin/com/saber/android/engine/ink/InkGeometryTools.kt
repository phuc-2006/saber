package com.saber.android.engine.ink

import com.saber.android.core.model.CanvasMode
import com.saber.android.core.model.EraserFilter
import com.saber.android.core.model.EraserMode
import com.saber.android.core.model.InkStroke
import com.saber.android.core.model.LassoMode
import com.saber.android.core.model.NotePage
import com.saber.android.core.model.RectBounds
import com.saber.android.core.model.RulerMode
import com.saber.android.core.model.ShapeKind
import com.saber.android.core.model.StrokePoint
import java.util.UUID
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

data class RecognizedShape(
    val kind: ShapeKind,
    val canonicalPoints: List<StrokePoint>,
)

/**
 * Geometric Hold-to-Draw recognizer supporting Lines, Arrows, Circles, Ovals, Rectangles, and Triangles.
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

        if (endToEnd / pathLength > 0.90f) {
            val snapped = snapAngleIfClose(first, last)
            return RecognizedShape(ShapeKind.LINE, listOf(first, snapped))
        }

        val isClosed = endToEnd < diag * 0.38f
        if (!isClosed) {
            val maxPerp = maxDistanceFromSegment(rawPoints, first, last)
            if (maxPerp < endToEnd * 0.14f) {
                return RecognizedShape(ShapeKind.LINE, listOf(first, snapAngleIfClose(first, last)))
            }
            return null
        }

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

        val simplified = rdpSimplify(rawPoints, epsilon = diag * 0.065f)
        val corners = simplified.dropLast(1)
        if (corners.size == 3) {
            val closedTri = corners + corners.first()
            return RecognizedShape(ShapeKind.TRIANGLE, closedTri)
        }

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
            ShapeKind.RECTANGLE -> listOf(
                StrokePoint(left, top),
                StrokePoint(right, top),
                StrokePoint(right, bottom),
                StrokePoint(left, bottom),
                StrokePoint(left, top),
            )
            ShapeKind.ROUNDED_RECT -> generateRoundedRectPoints(left, top, right, bottom)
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

    private fun generateRoundedRectPoints(left: Float, top: Float, right: Float, bottom: Float): List<StrokePoint> {
        val r = min((right - left) * 0.2f, (bottom - top) * 0.2f).coerceIn(4f, 32f)
        val pts = mutableListOf<StrokePoint>()
        fun addArc(cx: Float, cy: Float, startDeg: Double, endDeg: Double) {
            val steps = 6
            for (i in 0..steps) {
                val rad = Math.toRadians(startDeg + (endDeg - startDeg) * i / steps)
                pts.add(StrokePoint((cx + r * cos(rad)).toFloat(), (cy + r * sin(rad)).toFloat()))
            }
        }
        addArc(right - r, top + r, -90.0, 0.0)
        addArc(right - r, bottom - r, 0.0, 90.0)
        addArc(left + r, bottom - r, 90.0, 180.0)
        addArc(left + r, top + r, 180.0, 270.0)
        pts.add(pts.first())
        return pts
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

    private fun generateEllipsePoints(cx: Float, cy: Float, rx: Float, ry: Float, segments: Int = 56): List<StrokePoint> =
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
            if ((stroke.isLocked && !filter.eraseLocked) || !matchesFilter(stroke, filter) || !stroke.bounds.intersects(eraserBox)) {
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
 * Lasso selection engine (Freeform + Rectangle + Tap-to-Select, including smart locked-item selection
 * so locked strokes can ALWAYS be re-selected and unlocked!), affine transforms, and Handwriting Straightener.
 */
object LassoEngine {

    /**
     * Selects strokes enclosed by [lassoPath].
     * When [includeLocked] is false, returns only unlocked strokes; use [selectStrokesSmart]
     * to prioritize unlocked strokes while still allowing locked strokes to be selected & unlocked!
     */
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
                hitCount > 0 && hitCount >= (stroke.points.size * 0.30f).toInt().coerceAtLeast(1)
            }
            .map { it.id }
            .toSet()
    }

    /**
     * Smart selection: prioritizes unlocked strokes when both unlocked and locked strokes overlap,
     * and falls back to selecting locked strokes if only locked strokes are inside the lasso —
     * solving the "locked items cannot be edited or unlocked" bug!
     */
    fun selectStrokesSmart(
        strokes: List<InkStroke>,
        lassoPath: List<StrokePoint>,
        mode: LassoMode,
    ): Set<String> {
        val unlockedHits = selectStrokes(strokes, lassoPath, mode, includeLocked = false)
        if (unlockedHits.isNotEmpty()) return unlockedHits
        return selectStrokes(strokes, lassoPath, mode, includeLocked = true)
    }

    /**
     * Tap-to-select a single stroke (unlocked or locked!) so users can tap any locked item
     * in Lasso mode to reveal the Unlock pill immediately.
     */
    fun hitTestStrokeAtPoint(
        strokes: List<InkStroke>,
        x: Float,
        y: Float,
        hitRadius: Float = 22f,
    ): String? {
        val box = RectBounds(x - hitRadius, y - hitRadius, x + hitRadius, y + hitRadius)
        // Prefer topmost (last drawn) stroke
        for (i in strokes.lastIndex downTo 0) {
            val s = strokes[i]
            if (!s.bounds.intersects(box)) continue
            val r = hitRadius + s.size * 0.5f
            val pts = s.points
            if (pts.size == 1 && hypot(pts[0].x - x, pts[0].y - y) <= r) return s.id
            for (k in 1 until pts.size) {
                if (pointToSegmentDistance(x, y, pts[k - 1].x, pts[k - 1].y, pts[k].x, pts[k].y) <= r) {
                    return s.id
                }
            }
        }
        return null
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
 * Vertical Insert Space tool: shifts all ink, study tapes, text boxes, tables, and images below [cutY].
 */
object InsertSpaceEngine {

    fun applyVerticalSpace(page: NotePage, cutY: Float, deltaY: Float): NotePage {
        if (abs(deltaY) < 1f) return page
        val updatedStrokes = page.strokes.map { stroke ->
            if (!stroke.isLocked && stroke.bounds.top >= cutY) stroke.shifted(0f, deltaY) else stroke
        }
        val updatedTapes = page.studyTapes.map { tape ->
            if (tape.y >= cutY) tape.copy(y = (tape.y + deltaY).coerceAtLeast(0f)) else tape
        }
        val updatedTexts = page.textBoxes.map { box ->
            if (!box.isLocked && box.y >= cutY) box.copy(y = (box.y + deltaY).coerceAtLeast(0f)) else box
        }
        val updatedTables = page.tables.map { table ->
            if (!table.isLocked && table.y >= cutY) table.copy(y = (table.y + deltaY).coerceAtLeast(0f)) else table
        }
        val updatedImages = page.images.map { img ->
            if (!img.isLocked && img.y >= cutY) img.copy(y = (img.y + deltaY).coerceAtLeast(0f)) else img
        }
        val newHeight = (page.height + deltaY).coerceAtLeast(400f)
        return page.copy(
            height = newHeight,
            strokes = updatedStrokes,
            studyTapes = updatedTapes,
            textBoxes = updatedTexts,
            tables = updatedTables,
            images = updatedImages,
        )
    }
}

/**
 * Interactive Ruler state with exact body hit-testing (so touches outside the ruler body and ALL
 * stylus strokes pass cleanly to the ink canvas!) and full edge-snap support for Straight Edge,
 * Protractor 180°/360°, and 30°/60° & 45° Set Squares.
 */
data class RulerState(
    val visible: Boolean = false,
    val mode: RulerMode = RulerMode.STRAIGHT_EDGE,
    val centerX: Float = 500f,
    val centerY: Float = 450f,
    val angleDegrees: Float = 0f,
    val length: Float = 720f,
    val thickness: Float = 104f,
) {
    /**
     * Returns true ONLY when (x, y) lies inside the ruler's interactive body (inset from outer
     * drawing edges so drawing right along the ruler edge NEVER accidentally drags the ruler!).
     */
    fun containsBodyPoint(x: Float, y: Float, edgeMargin: Float = 10f): Boolean {
        if (!visible) return false
        val (localX, localY) = toLocal(x, y)
        return when (mode) {
            RulerMode.STRAIGHT_EDGE -> {
                val halfLen = (length * 0.5f - edgeMargin).coerceAtLeast(24f)
                val halfThick = (thickness * 0.5f - edgeMargin).coerceAtLeast(18f)
                abs(localX) <= halfLen && abs(localY) <= halfThick
            }
            RulerMode.PROTRACTOR_180, RulerMode.PROTRACTOR_360 -> {
                val r = (length * 0.35f - edgeMargin).coerceAtLeast(24f)
                val dist = hypot(localX, localY)
                dist <= r && (mode == RulerMode.PROTRACTOR_360 || localY <= 8f)
            }
            RulerMode.TRIANGLE_30_60, RulerMode.TRIANGLE_45 -> {
                val (a, b, c) = triangleVerticesLocal()
                pointInTriangle(localX, localY, a.first, a.second, b.first, b.second, c.first, c.second)
            }
        }
    }

    /**
     * If point (x, y) is close to ANY drawing edge of the active ruler, projects it precisely onto that edge.
     */
    fun snapPointIfNearEdge(x: Float, y: Float, snapThreshold: Float = 34f): Pair<Float, Float>? {
        if (!visible) return null
        val rad = Math.toRadians(angleDegrees.toDouble())
        val cosA = cos(rad).toFloat()
        val sinA = sin(rad).toFloat()
        val (localX, localY) = toLocal(x, y)

        when (mode) {
            RulerMode.PROTRACTOR_180, RulerMode.PROTRACTOR_360 -> {
                val radius = length * 0.35f
                val distFromArc = abs(hypot(localX, localY) - radius)
                if (distFromArc <= snapThreshold && (mode == RulerMode.PROTRACTOR_360 || localY <= 12f)) {
                    val theta = atan2(localY.toDouble(), localX.toDouble())
                    val clampedTheta = if (mode == RulerMode.PROTRACTOR_180 && theta > 0.0) {
                        if (theta < PI * 0.5) 0.0 else -PI
                    } else {
                        theta
                    }
                    return toWorld((radius * cos(clampedTheta)).toFloat(), (radius * sin(clampedTheta)).toFloat(), cosA, sinA)
                }
                // Also snap along the flat bottom baseline of 180° protractor
                if (mode == RulerMode.PROTRACTOR_180 && abs(localY) <= snapThreshold && abs(localX) <= radius + 16f) {
                    return toWorld(localX.coerceIn(-radius, radius), 0f, cosA, sinA)
                }
                return null
            }

            RulerMode.TRIANGLE_30_60, RulerMode.TRIANGLE_45 -> {
                val (a, b, c) = triangleVerticesLocal()
                val edges = listOf(a to b, b to c, c to a)
                var bestDist = Float.POSITIVE_INFINITY
                var bestLocal: Pair<Float, Float>? = null
                for ((p1, p2) in edges) {
                    val proj = projectPointOntoSegment(localX, localY, p1.first, p1.second, p2.first, p2.second)
                    val d = hypot(localX - proj.first, localY - proj.second)
                    if (d < bestDist) {
                        bestDist = d
                        bestLocal = proj
                    }
                }
                return if (bestDist <= snapThreshold && bestLocal != null) {
                    toWorld(bestLocal.first, bestLocal.second, cosA, sinA)
                } else {
                    null
                }
            }

            RulerMode.STRAIGHT_EDGE -> {
                val halfLen = length * 0.5f
                val halfThick = thickness * 0.5f
                if (localX !in (-halfLen - 24f)..(halfLen + 24f)) return null
                val distTop = abs(localY + halfThick)
                val distBottom = abs(localY - halfThick)
                return when {
                    distTop <= snapThreshold && distTop <= distBottom ->
                        toWorld(localX.coerceIn(-halfLen, halfLen), -halfThick, cosA, sinA)
                    distBottom <= snapThreshold ->
                        toWorld(localX.coerceIn(-halfLen, halfLen), halfThick, cosA, sinA)
                    else -> null
                }
            }
        }
    }

    fun triangleVerticesLocal(): Triple<Pair<Float, Float>, Pair<Float, Float>, Pair<Float, Float>> {
        val base = length * 0.56f
        val height = if (mode == RulerMode.TRIANGLE_45) base else base * 0.57735f
        val bl = (-base * 0.5f) to (height * 0.5f)
        val br = (base * 0.5f) to (height * 0.5f)
        val tl = (-base * 0.5f) to (-height * 0.5f)
        return Triple(bl, br, tl)
    }

    private fun toLocal(x: Float, y: Float): Pair<Float, Float> {
        val rad = Math.toRadians(angleDegrees.toDouble())
        val cosA = cos(rad).toFloat()
        val sinA = sin(rad).toFloat()
        val dx = x - centerX
        val dy = y - centerY
        return (dx * cosA + dy * sinA) to (-dx * sinA + dy * cosA)
    }

    private fun toWorld(lx: Float, ly: Float, cosA: Float, sinA: Float): Pair<Float, Float> =
        (lx * cosA - ly * sinA + centerX) to (lx * sinA + ly * cosA + centerY)

    companion object {
        fun snapAngleIfNearMajor(rawDegrees: Float, tolerance: Float = 2.0f): Float {
            val normalized = ((rawDegrees % 360f) + 360f) % 360f
            val nearest15 = (normalized / 15f).roundToInt() * 15f
            return if (abs(normalized - nearest15) <= tolerance) nearest15 % 360f else normalized
        }
    }
}

/**
 * Multi-page continuous document layout engine supporting seamless vertical scrolling,
 * horizontal page flow, and infinite canvas.
 */
data class PagePlacement(
    val pageIndex: Int,
    val bounds: RectBounds,
)

class MultiPageLayout(
    val pages: List<NotePage>,
    val canvasMode: CanvasMode,
    val pageGap: Float = 44f,
) {
    val placements: List<PagePlacement>
    val totalBounds: RectBounds

    init {
        val list = ArrayList<PagePlacement>(pages.size)
        if (pages.isEmpty()) {
            placements = emptyList()
            totalBounds = RectBounds(0f, 0f, 1000f, 1414f)
        } else {
            val maxW = pages.maxOf { it.width }
            val maxH = pages.maxOf { it.height }
            when (canvasMode) {
                CanvasMode.PAGED_VERTICAL -> {
                    var cursorY = 0f
                    for ((i, page) in pages.withIndex()) {
                        val ox = (maxW - page.width) * 0.5f
                        list.add(PagePlacement(i, RectBounds(ox, cursorY, ox + page.width, cursorY + page.height)))
                        cursorY += page.height + pageGap
                    }
                    placements = list
                    totalBounds = RectBounds(0f, 0f, maxW, (cursorY - pageGap).coerceAtLeast(maxH))
                }
                CanvasMode.PAGED_HORIZONTAL -> {
                    var cursorX = 0f
                    for ((i, page) in pages.withIndex()) {
                        val oy = (maxH - page.height) * 0.5f
                        list.add(PagePlacement(i, RectBounds(cursorX, oy, cursorX + page.width, oy + page.height)))
                        cursorX += page.width + pageGap
                    }
                    placements = list
                    totalBounds = RectBounds(0f, 0f, (cursorX - pageGap).coerceAtLeast(maxW), maxH)
                }
                CanvasMode.INFINITE -> {
                    val p0 = pages.first()
                    list.add(PagePlacement(0, RectBounds(0f, 0f, p0.width, p0.height)))
                    placements = list
                    totalBounds = RectBounds(0f, 0f, p0.width, p0.height)
                }
            }
        }
    }

    fun placementOf(pageIndex: Int): PagePlacement =
        placements.getOrElse(pageIndex) { placements.firstOrNull() ?: PagePlacement(0, RectBounds(0f, 0f, 1000f, 1414f)) }

    /**
     * Maps a global document point to (pageIndex, localPageX, localPageY).
     */
    fun hitTestPage(docX: Float, docY: Float): Triple<Int, Float, Float> {
        if (placements.isEmpty()) return Triple(0, docX, docY)
        placements.firstOrNull { it.bounds.contains(docX, docY) }?.let { hit ->
            return Triple(hit.pageIndex, docX - hit.bounds.left, docY - hit.bounds.top)
        }
        // Nearest page fallback (e.g. touching slightly in page gap/margin)
        val nearest = placements.minByOrNull { p ->
            val clampedX = docX.coerceIn(p.bounds.left, p.bounds.right)
            val clampedY = docY.coerceIn(p.bounds.top, p.bounds.bottom)
            hypot(docX - clampedX, docY - clampedY)
        } ?: placements.first()
        return Triple(nearest.pageIndex, docX - nearest.bounds.left, docY - nearest.bounds.top)
    }

    fun activePageForCenter(docCenterX: Float, docCenterY: Float): Int {
        if (placements.isEmpty()) return 0
        return placements.minByOrNull { p ->
            when (canvasMode) {
                CanvasMode.PAGED_HORIZONTAL -> abs(docCenterX - p.bounds.centerX)
                else -> abs(docCenterY - p.bounds.centerY)
            }
        }?.pageIndex ?: 0
    }

    fun visiblePlacements(visibleDocRect: RectBounds): List<PagePlacement> =
        placements.filter { it.bounds.intersects(visibleDocRect) }

    fun addPageFooterRect(): RectBounds? {
        if (canvasMode == CanvasMode.INFINITE || placements.isEmpty()) return null
        val last = placements.last().bounds
        return when (canvasMode) {
            CanvasMode.PAGED_VERTICAL -> RectBounds(
                left = last.centerX - 180f,
                top = last.bottom + pageGap + 12f,
                right = last.centerX + 180f,
                bottom = last.bottom + pageGap + 88f,
            )
            CanvasMode.PAGED_HORIZONTAL -> RectBounds(
                left = last.right + pageGap + 12f,
                top = last.centerY - 90f,
                right = last.right + pageGap + 192f,
                bottom = last.centerY + 90f,
            )
            CanvasMode.INFINITE -> null
        }
    }
}

fun projectPointOntoSegment(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Pair<Float, Float> {
    val dx = bx - ax
    val dy = by - ay
    val lenSq = dx * dx + dy * dy
    if (lenSq < 1e-6f) return ax to ay
    val t = (((px - ax) * dx + (py - ay) * dy) / lenSq).coerceIn(0f, 1f)
    return (ax + t * dx) to (ay + t * dy)
}

fun pointToSegmentDistance(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
    val (projX, projY) = projectPointOntoSegment(px, py, ax, ay, bx, by)
    return hypot(px - projX, py - projY)
}

private fun pointInTriangle(
    px: Float,
    py: Float,
    ax: Float,
    ay: Float,
    bx: Float,
    by: Float,
    cx: Float,
    cy: Float,
): Boolean {
    fun sign(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float): Float =
        (x1 - x3) * (y2 - y3) - (x2 - x3) * (y1 - y3)
    val d1 = sign(px, py, ax, ay, bx, by)
    val d2 = sign(px, py, bx, by, cx, cy)
    val d3 = sign(px, py, cx, cy, ax, ay)
    val hasNeg = (d1 < 0f) || (d2 < 0f) || (d3 < 0f)
    val hasPos = (d1 > 0f) || (d2 > 0f) || (d3 > 0f)
    return !(hasNeg && hasPos)
}

/**
 * Pure-Kotlin viewport camera transform controller handling zoom clamping,
 * continuous scroll bounds, and exact document-space <-> view-space round-trips.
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

    fun fitPageToWidth(viewWidth: Float, pageWidth: Float, horizontalMargin: Float = 36f, topOffset: Float = 136f) {
        if (viewWidth <= 0f || pageWidth <= 0f) return
        scale = ((viewWidth - horizontalMargin * 2f) / pageWidth).coerceIn(0.3f, 2.5f)
        offsetX = (viewWidth - pageWidth * scale) * 0.5f
        offsetY = topOffset
    }

    fun setTransform(nextScale: Float, nextOffsetX: Float, nextOffsetY: Float) {
        scale = nextScale.coerceIn(minScale, maxScale)
        offsetX = nextOffsetX
        offsetY = nextOffsetY
    }

    fun scrollToPage(
        viewWidth: Float,
        placement: PagePlacement,
        topPadding: Float = 136f,
    ) {
        if (viewWidth <= 0f) return
        val pageScaledW = placement.bounds.width * scale
        offsetX = if (pageScaledW <= viewWidth) {
            (viewWidth - pageScaledW) * 0.5f - placement.bounds.left * scale
        } else {
            24f - placement.bounds.left * scale
        }
        offsetY = topPadding - placement.bounds.top * scale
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

    fun clampToDocument(
        viewWidth: Float,
        viewHeight: Float,
        docBounds: RectBounds,
        topMarginPx: Float = 160f,
    ) {
        if (viewWidth <= 0f || viewHeight <= 0f) return
        val scaledW = docBounds.width * scale
        val scaledH = docBounds.height * scale
        val marginX = viewWidth * 0.35f
        val marginTop = topMarginPx.coerceAtLeast(80f)
        val marginBottom = viewHeight * 0.45f

        offsetX = if (scaledW <= viewWidth - 40f) {
            // Gently allow slight lateral drift while keeping page accessible
            offsetX.coerceIn(-scaledW + marginX, viewWidth - marginX)
        } else {
            offsetX.coerceIn(viewWidth - scaledW - 120f, 120f)
        }
        val minOffsetY = viewHeight - scaledH - marginBottom
        val maxOffsetY = marginTop
        offsetY = if (minOffsetY > maxOffsetY) {
            offsetY.coerceIn(maxOffsetY - 120f, minOffsetY + 120f)
        } else {
            offsetY.coerceIn(minOffsetY, maxOffsetY)
        }
    }

    fun viewToPage(viewX: Float, viewY: Float): Pair<Float, Float> =
        ((viewX - offsetX) / scale) to ((viewY - offsetY) / scale)

    fun pageToView(pageX: Float, pageY: Float): Pair<Float, Float> =
        (pageX * scale + offsetX) to (pageY * scale + offsetY)

    fun visibleDocumentRect(viewWidth: Float, viewHeight: Float, paddingPx: Float = 80f): RectBounds {
        val (l, t) = viewToPage(-paddingPx, -paddingPx)
        val (r, b) = viewToPage(viewWidth + paddingPx, viewHeight + paddingPx)
        return RectBounds(l, t, r, b)
    }
}

/**
 * Detects Notewise-style "Circle-to-Lasso" while holding Pen:
 * if a drawn path forms a reasonably large closed loop enclosing >= 1 existing stroke,
 * returns the enclosed stroke IDs so the user can immediately manipulate them without switching tools!
 */
object CircleToLassoDetector {
    fun findEnclosedStrokes(
        rawPoints: List<StrokePoint>,
        existingStrokes: List<InkStroke>,
    ): Set<String> {
        if (rawPoints.size < 10 || existingStrokes.isEmpty()) return emptySet()
        val bounds = RectBounds.fromPoints(rawPoints)
        val maxDim = max(bounds.width, bounds.height)
        if (maxDim < 48f || min(bounds.width, bounds.height) < 24f) return emptySet()

        // Ensure loop is approximately closed (start & end close relative to loop size)
        val gap = hypot(rawPoints.last().x - rawPoints.first().x, rawPoints.last().y - rawPoints.first().y)
        if (gap > maxDim * 0.45f) return emptySet()

        var perimeter = 0f
        for (i in 1 until rawPoints.size) {
            perimeter += hypot(rawPoints[i].x - rawPoints[i - 1].x, rawPoints[i].y - rawPoints[i - 1].y)
        }
        if (perimeter < 150f) return emptySet()

        return LassoEngine.selectStrokesSmart(existingStrokes, rawPoints, LassoMode.FREEFORM)
    }
}
