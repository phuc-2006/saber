package com.saber.android.engine.ink

import com.saber.android.core.model.EraserFilter
import com.saber.android.core.model.EraserMode
import com.saber.android.core.model.FloatingTextBox
import com.saber.android.core.model.InkStroke
import com.saber.android.core.model.LassoMode
import com.saber.android.core.model.NotePage
import com.saber.android.core.model.RulerMode
import com.saber.android.core.model.ShapeKind
import com.saber.android.core.model.StrokePoint
import com.saber.android.core.model.StudyTapeItem
import com.saber.android.core.model.ToolType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

class InkEngineToolsTest {

    @Test
    fun oneEuroStabilizerPassthroughAtZeroAndDampsSlowJitter() {
        val passthrough = OneEuroStabilizer(stabilization = 0f)
        val (px, py) = passthrough.filter(123.5f, 456.25f, 100L)
        assertEquals(123.5f, px, 1e-4f)
        assertEquals(456.25f, py, 1e-4f)

        val stabilizer = OneEuroStabilizer(stabilization = 0.85f)
        stabilizer.filter(100f, 100f, 0L)
        var maxYDeviation = 0f
        for (i in 1..20) {
            val jitterY = if (i % 2 == 0) 104f else 96f
            val (_, fy) = stabilizer.filter(100f + i * 0.5f, jitterY, i * 16L)
            maxYDeviation = maxOf(maxYDeviation, abs(fy - 100f))
        }
        assertTrue("Expected One-Euro filter to damp +/-4px jitter, got $maxYDeviation", maxYDeviation < 3.5f)
    }

    @Test
    fun holdToDrawRecognizesLineCircleOvalRectangleAndTriangle() {
        // Horizontal slightly wobbly line -> snaps to straight horizontal line
        val linePoints = (0..15).map { i ->
            StrokePoint(x = 50f + i * 20f, y = 200f + (if (i % 2 == 0) 1.5f else -1.5f))
        }
        val lineShape = HoldToDrawRecognizer.recognize(linePoints)
        assertNotNull(lineShape)
        assertEquals(ShapeKind.LINE, lineShape!!.kind)
        assertEquals(2, lineShape.canonicalPoints.size)
        assertEquals(lineShape.canonicalPoints[0].y, lineShape.canonicalPoints[1].y, 2f)

        // Circle
        val circlePoints = (0..40).map { i ->
            val a = 2.0 * PI * i / 40.0
            StrokePoint(x = (300.0 + 80.0 * cos(a)).toFloat(), y = (300.0 + 80.0 * sin(a)).toFloat())
        }
        val circleShape = HoldToDrawRecognizer.recognize(circlePoints)
        assertNotNull(circleShape)
        assertEquals(ShapeKind.CIRCLE, circleShape!!.kind)

        // Oval (wide aspect ratio)
        val ovalPoints = (0..40).map { i ->
            val a = 2.0 * PI * i / 40.0
            StrokePoint(x = (300.0 + 160.0 * cos(a)).toFloat(), y = (300.0 + 60.0 * sin(a)).toFloat())
        }
        val ovalShape = HoldToDrawRecognizer.recognize(ovalPoints)
        assertNotNull(ovalShape)
        assertEquals(ShapeKind.OVAL, ovalShape!!.kind)

        // Rectangle
        val rectPoints = buildList {
            for (i in 0..10) add(StrokePoint(100f + i * 20f, 100f))
            for (i in 0..10) add(StrokePoint(300f, 100f + i * 15f))
            for (i in 0..10) add(StrokePoint(300f - i * 20f, 250f))
            for (i in 0..10) add(StrokePoint(100f, 250f - i * 15f))
        }
        val rectShape = HoldToDrawRecognizer.recognize(rectPoints)
        assertNotNull(rectShape)
        assertEquals(ShapeKind.RECTANGLE, rectShape!!.kind)
        assertEquals(5, rectShape.canonicalPoints.size)

        // Triangle
        val triPoints = buildList {
            for (i in 0..10) add(StrokePoint(200f + i * 10f, 100f + i * 18f))
            for (i in 0..10) add(StrokePoint(300f - i * 20f, 280f))
            for (i in 0..10) add(StrokePoint(100f + i * 10f, 280f - i * 18f))
        }
        val triShape = HoldToDrawRecognizer.recognize(triPoints)
        assertNotNull(triShape)
        assertEquals(ShapeKind.TRIANGLE, triShape!!.kind)
        assertEquals(4, triShape.canonicalPoints.size)
    }

    @Test
    fun scribbleToEraseDetectsZigZagAndIgnoresNormalLine() {
        val scribble = buildList {
            var x = 100f
            var y = 100f
            repeat(6) { idx ->
                val targetX = if (idx % 2 == 0) 200f else 100f
                val step = (targetX - x) / 4f
                repeat(4) {
                    x += step
                    y += 2.5f
                    add(StrokePoint(x, y))
                }
            }
        }
        assertTrue(ScribbleToEraseDetector.isScribbleGesture(scribble))

        val normalLine = (0..20).map { i -> StrokePoint(100f + i * 12f, 100f + i * 1.5f) }
        assertFalse(ScribbleToEraseDetector.isScribbleGesture(normalLine))

        val hitStroke = makeStroke("hit", listOf(StrokePoint(120f, 110f), StrokePoint(180f, 120f)))
        val farStroke = makeStroke("far", listOf(StrokePoint(600f, 600f), StrokePoint(700f, 600f)))
        val lockedStroke = makeStroke("locked", listOf(StrokePoint(130f, 115f), StrokePoint(170f, 115f)), isLocked = true)

        val toErase = ScribbleToEraseDetector.findStrokesToErase(scribble, listOf(hitStroke, farStroke, lockedStroke))
        assertEquals(setOf("hit"), toErase)
    }

    @Test
    fun smartEraserSupportsStrokeModePixelSplitFiltersAndLockedProtection() {
        val longStroke = makeStroke(
            id = "long-ink",
            points = (0..20).map { i -> StrokePoint(i * 20f, 100f) },
            toolType = ToolType.FOUNTAIN_PEN,
        )
        val highlighterStroke = makeStroke(
            id = "hl",
            points = listOf(StrokePoint(180f, 100f), StrokePoint(220f, 100f)),
            toolType = ToolType.HIGHLIGHTER,
        )
        val lockedStroke = makeStroke(
            id = "locked",
            points = listOf(StrokePoint(180f, 100f), StrokePoint(220f, 100f)),
            isLocked = true,
        )

        // Filter: erase highlighter only
        val hlOnly = SmartEraser.eraseAt(
            strokes = listOf(longStroke, highlighterStroke, lockedStroke),
            eraserX = 200f,
            eraserY = 100f,
            eraserRadius = 25f,
            mode = EraserMode.STROKE,
            filter = EraserFilter(eraseInk = false, eraseHighlighter = true, eraseShapes = false),
        )
        assertTrue(hlOnly.changed)
        assertEquals(listOf("long-ink", "locked"), hlOnly.remainingStrokes.map { it.id })

        // Pixel/Partial split mode splits longStroke into two segments around x=200
        val split = SmartEraser.eraseAt(
            strokes = listOf(longStroke, lockedStroke),
            eraserX = 200f,
            eraserY = 100f,
            eraserRadius = 35f,
            mode = EraserMode.PIXEL_PARTIAL,
            filter = EraserFilter(eraseInk = true, eraseHighlighter = true, eraseShapes = true),
        )
        assertTrue(split.changed)
        assertEquals(3, split.remainingStrokes.size) // 2 split segments + 1 locked stroke
        assertTrue(split.remainingStrokes.any { it.id == "locked" })
        val splitParts = split.remainingStrokes.filter { it.id != "locked" }
        assertEquals(2, splitParts.size)
        assertTrue(splitParts[0].points.last().x < 200f)
        assertTrue(splitParts[1].points.first().x > 200f)
    }

    @Test
    fun lassoSelectTransformAndHandwritingStraightenerWorkCorrectly() {
        // Create tilted handwriting (~15 degrees downward slope)
        val tiltedPoints = (0..15).map { i ->
            val x = 100f + i * 20f
            val y = 200f + i * 5.36f // ~15 degrees slope
            StrokePoint(x, y)
        }
        val tiltedStroke = makeStroke("tilted", tiltedPoints)
        val outsideStroke = makeStroke("outside", listOf(StrokePoint(800f, 800f), StrokePoint(860f, 800f)))

        val lassoPoly = listOf(
            StrokePoint(80f, 180f),
            StrokePoint(450f, 180f),
            StrokePoint(450f, 320f),
            StrokePoint(80f, 320f),
        )

        val freeformSelected = LassoEngine.selectStrokes(
            strokes = listOf(tiltedStroke, outsideStroke),
            lassoPath = lassoPoly,
            mode = LassoMode.FREEFORM,
        )
        assertEquals(setOf("tilted"), freeformSelected)

        val rectSelected = LassoEngine.selectStrokes(
            strokes = listOf(tiltedStroke, outsideStroke),
            lassoPath = lassoPoly,
            mode = LassoMode.RECTANGLE,
        )
        assertEquals(setOf("tilted"), rectSelected)

        // Straighten should level the tilted stroke so start and end Y are nearly equal
        val straightened = LassoEngine.straightenHandwriting(listOf(tiltedStroke))
        val pts = straightened.single().points
        val deltaYAfter = abs(pts.last().y - pts.first().y)
        assertTrue("Expected straightened handwriting deltaY < 2px, got $deltaYAfter", deltaYAfter < 2f)

        // Translate transform
        val moved = LassoEngine.transformStroke(
            stroke = tiltedStroke,
            pivotX = 200f,
            pivotY = 200f,
            translateX = 50f,
            translateY = -30f,
        )
        assertEquals(tiltedStroke.points.first().x + 50f, moved.points.first().x, 0.01f)
        assertEquals(tiltedStroke.points.first().y - 30f, moved.points.first().y, 0.01f)
    }

    @Test
    fun insertSpaceShiftsElementsBelowCutLineOnly() {
        val aboveStroke = makeStroke("above", listOf(StrokePoint(100f, 80f), StrokePoint(200f, 90f)))
        val belowStroke = makeStroke("below", listOf(StrokePoint(100f, 350f), StrokePoint(200f, 360f)))
        val tapeAbove = StudyTapeItem(id = "t1", pageIndex = 0, x = 50f, y = 100f, width = 120f, height = 30f)
        val tapeBelow = StudyTapeItem(id = "t2", pageIndex = 0, x = 50f, y = 400f, width = 120f, height = 30f)
        val textBelow = FloatingTextBox(id = "tb1", pageIndex = 0, x = 50f, y = 450f, text = "Hello")

        val page = NotePage(
            index = 0,
            height = 1414f,
            strokes = listOf(aboveStroke, belowStroke),
            studyTapes = listOf(tapeAbove, tapeBelow),
            textBoxes = listOf(textBelow),
        )

        val updated = InsertSpaceEngine.applyVerticalSpace(page, cutY = 250f, deltaY = 120f)

        assertEquals(1534f, updated.height, 0.01f)
        assertEquals(80f, updated.strokes.first { it.id == "above" }.points.first().y, 0.01f)
        assertEquals(470f, updated.strokes.first { it.id == "below" }.points.first().y, 0.01f)
        assertEquals(100f, updated.studyTapes.first { it.id == "t1" }.y, 0.01f)
        assertEquals(520f, updated.studyTapes.first { it.id == "t2" }.y, 0.01f)
        assertEquals(570f, updated.textBoxes.first { it.id == "tb1" }.y, 0.01f)
    }

    @Test
    fun rulerStateSnapsPointsNearStraightEdgeAndProtractorArc() {
        val straightRuler = RulerState(
            visible = true,
            mode = RulerMode.STRAIGHT_EDGE,
            centerX = 500f,
            centerY = 400f,
            angleDegrees = 0f,
            length = 600f,
            thickness = 100f,
        )
        // Top edge is at y = 350; point at y = 340 should snap onto y = 350
        val snapped = straightRuler.snapPointIfNearEdge(520f, 340f)
        assertNotNull(snapped)
        assertEquals(520f, snapped!!.first, 0.01f)
        assertEquals(350f, snapped.second, 0.01f)

        // Point far away should not snap
        assertNull(straightRuler.snapPointIfNearEdge(520f, 100f))

        // Protractor 360 arc snapping: radius = length * 0.35 = 210
        val protractor = straightRuler.copy(mode = RulerMode.PROTRACTOR_360)
        val arcSnap = protractor.snapPointIfNearEdge(500f + 220f, 400f)
        assertNotNull(arcSnap)
        val dist = hypot(arcSnap!!.first - 500f, arcSnap.second - 400f)
        assertEquals(210f, dist, 0.5f)
    }

    @Test
    fun viewportTransformClampsZoomAndRoundTripsCoordinates() {
        val viewport = ViewportTransformController(minScale = 0.25f, maxScale = 10f)
        viewport.fitPageToWidth(viewWidth = 1072f, pageWidth = 1000f, horizontalMargin = 36f, topOffset = 100f)
        assertEquals(1.0f, viewport.scale, 1e-4f)
        assertEquals(36f, viewport.offsetX, 1e-4f)
        assertEquals(100f, viewport.offsetY, 1e-4f)

        // Zoom around a focal point keeps the focal point anchored in page coordinates
        val focusViewX = 536f
        val focusViewY = 400f
        val (pageBeforeX, pageBeforeY) = viewport.viewToPage(focusViewX, focusViewY)
        viewport.zoomAround(focusViewX, focusViewY, factor = 2.5f)
        assertEquals(2.5f, viewport.scale, 1e-4f)
        val (pageAfterX, pageAfterY) = viewport.viewToPage(focusViewX, focusViewY)
        assertEquals(pageBeforeX, pageAfterX, 1e-3f)
        assertEquals(pageBeforeY, pageAfterY, 1e-3f)

        // Coordinate round-trip after pan
        viewport.panBy(42f, -18f)
        val (vx, vy) = viewport.pageToView(321.5f, 654.25f)
        val (px, py) = viewport.viewToPage(vx, vy)
        assertEquals(321.5f, px, 1e-3f)
        assertEquals(654.25f, py, 1e-3f)

        // Clamp upper & lower zoom bounds
        viewport.zoomAround(focusViewX, focusViewY, factor = 50f)
        assertEquals(10f, viewport.scale, 1e-4f)
        viewport.zoomAround(focusViewX, focusViewY, factor = 0.001f)
        assertEquals(0.25f, viewport.scale, 1e-4f)
    }

    @Test
    fun strokeOptimizerSmoothsJitterZeroPhasePreservesCornersAndTapers() {
        // Jittery curved line with alternating +/- 3px tremor
        val jittery = (0..40).map { i ->
            val x = 100f + i * 8f
            val y = 200f + (sin(i * 0.25) * 30.0).toFloat() + (if (i % 2 == 0) 3.2f else -3.2f)
            StrokePoint(x, y, pressure = 1.0f, timestampMs = i * 10L)
        }
        val optimized = StrokeOptimizer.optimize(
            rawPoints = jittery,
            toolType = ToolType.FOUNTAIN_PEN,
            strokeSize = 4f,
            strength = 0.75f,
            pressureEnabled = true,
        )
        assertTrue(optimized.size >= 10)
        // Endpoints pinned (zero phase shift!)
        assertEquals(jittery.first().x, optimized.first().x, 0.5f)
        assertEquals(jittery.last().x, optimized.last().x, 0.5f)
        // Velocity/taper pressure variation synthesized even when touch reports constant 1.0
        val pRange = optimized.maxOf { it.pressure } - optimized.minOf { it.pressure }
        assertTrue("Expected natural taper variation, got $pRange", pRange > 0.1f)

        // Sharp V-corner preservation
        val sharpV = buildList {
            for (i in 0..10) add(StrokePoint(100f + i * 10f, 100f + i * 15f, timestampMs = i * 10L))
            for (i in 1..10) add(StrokePoint(200f + i * 10f, 250f - i * 15f, timestampMs = (10 + i) * 10L))
        }
        val optV = StrokeOptimizer.optimize(sharpV, ToolType.BALLPOINT_PEN, 3.5f, strength = 0.7f)
        val maxY = optV.maxOf { it.y }
        assertTrue("Expected sharp V apex near y=250 to remain crisp (>244), got $maxY", maxY > 244f)
    }

    @Test
    fun rulerBodyHitTestSeparatesInnerDragFromOuterDrawingEdgeAndSnapsSetSquare() {
        val straight = RulerState(
            visible = true,
            mode = RulerMode.STRAIGHT_EDGE,
            centerX = 500f,
            centerY = 400f,
            angleDegrees = 0f,
            length = 600f,
            thickness = 100f,
        )
        assertTrue(straight.containsBodyPoint(500f, 400f))
        // Drawing right outside the top edge (y=346) MUST NOT be inside ruler body, and MUST snap to edge!
        assertFalse(straight.containsBodyPoint(500f, 346f))
        assertNotNull(straight.snapPointIfNearEdge(500f, 346f))

        // Set Square 45-degree triangle snapping on bottom & vertical legs
        val setSquare = straight.copy(mode = RulerMode.TRIANGLE_45)
        val (bl, br, tl) = setSquare.triangleVerticesLocal()
        val midBottomX = 500f + (bl.first + br.first) * 0.5f
        val midBottomY = 400f + bl.second + 10f
        val snappedTri = setSquare.snapPointIfNearEdge(midBottomX, midBottomY)
        assertNotNull("Expected Set Square bottom edge snap", snappedTri)
        assertEquals(400f + bl.second, snappedTri!!.second, 1f)
    }

    @Test
    fun lassoSmartSelectAndTapHitTestAllowReSelectingLockedStrokesForUnlock() {
        val locked = makeStroke("locked-1", listOf(StrokePoint(150f, 200f), StrokePoint(300f, 200f)), isLocked = true)
        val unlocked = makeStroke("free-1", listOf(StrokePoint(150f, 400f), StrokePoint(300f, 400f)), isLocked = false)

        // Lassoing ONLY over the locked stroke MUST select it so user can Unlock!
        val overLocked = listOf(
            StrokePoint(120f, 170f),
            StrokePoint(330f, 170f),
            StrokePoint(330f, 230f),
            StrokePoint(120f, 230f),
        )
        val smartHits = LassoEngine.selectStrokesSmart(listOf(locked, unlocked), overLocked, LassoMode.FREEFORM)
        assertEquals(setOf("locked-1"), smartHits)

        // Tapping directly on the locked stroke MUST also hit it!
        val tappedId = LassoEngine.hitTestStrokeAtPoint(listOf(locked, unlocked), 220f, 204f)
        assertEquals("locked-1", tappedId)
    }

    @Test
    fun multiPageLayoutContinuousVerticalAndHorizontalHitTestsCorrectPage() {
        val pages = listOf(
            NotePage(index = 0, width = 1000f, height = 1414f),
            NotePage(index = 1, width = 1000f, height = 1414f),
            NotePage(index = 2, width = 1000f, height = 1414f),
        )
        val vertical = MultiPageLayout(pages, com.saber.android.core.model.CanvasMode.PAGED_VERTICAL, pageGap = 44f)
        val (pIdx, lx, ly) = vertical.hitTestPage(250f, 1414f + 44f + 200f)
        assertEquals(1, pIdx)
        assertEquals(250f, lx, 0.1f)
        assertEquals(200f, ly, 0.1f)
        assertEquals(2, vertical.activePageForCenter(500f, 3200f))

        val horizontal = MultiPageLayout(pages, com.saber.android.core.model.CanvasMode.PAGED_HORIZONTAL, pageGap = 44f)
        val (hpIdx, hlx, hly) = horizontal.hitTestPage(1000f + 44f + 150f, 300f)
        assertEquals(1, hpIdx)
        assertEquals(150f, hlx, 0.1f)
        assertEquals(300f, hly, 0.1f)
    }

    @Test
    fun smartEraserRespectsEraseLockedToggleAndCircleToLassoDetectsLoopsOnly() {
        val locked = makeStroke("locked", listOf(StrokePoint(200f, 200f), StrokePoint(260f, 200f)), isLocked = true)
        val protectedRes = SmartEraser.eraseAt(
            strokes = listOf(locked),
            eraserX = 230f,
            eraserY = 200f,
            eraserRadius = 24f,
            mode = EraserMode.STROKE,
            filter = EraserFilter(eraseLocked = false),
        )
        assertFalse(protectedRes.changed)
        assertEquals(1, protectedRes.remainingStrokes.size)

        val unlockedRes = SmartEraser.eraseAt(
            strokes = listOf(locked),
            eraserX = 230f,
            eraserY = 200f,
            eraserRadius = 24f,
            mode = EraserMode.STROKE,
            filter = EraserFilter(eraseLocked = true),
        )
        assertTrue(unlockedRes.changed)
        assertTrue(unlockedRes.remainingStrokes.isEmpty())

        // Circle-to-Lasso: large closed loop around existing stroke triggers selection
        val existing = makeStroke("formula", listOf(StrokePoint(280f, 300f), StrokePoint(340f, 300f)))
        val bigLoop = (0..28).map { i ->
            val a = 2.0 * PI * i / 28.0
            StrokePoint(x = (310.0 + 70.0 * cos(a)).toFloat(), y = (300.0 + 55.0 * sin(a)).toFloat())
        }
        assertEquals(setOf("formula"), CircleToLassoDetector.findEnclosedStrokes(bigLoop, listOf(existing)))

        // Small handwritten letter 'o' MUST NOT trigger Circle-to-Lasso
        val tinyO = (0..16).map { i ->
            val a = 2.0 * PI * i / 16.0
            StrokePoint(x = (310.0 + 10.0 * cos(a)).toFloat(), y = (300.0 + 10.0 * sin(a)).toFloat())
        }
        assertTrue(CircleToLassoDetector.findEnclosedStrokes(tinyO, listOf(existing)).isEmpty())
    }

    @Test
    fun livePreviewSmoothingResamplesSlowThickCurveWithoutWildRibbonFlicker() {
        // Slow thick arc drawn at high digitizer rate: centre (200,200), radius 60,
        // ~0.35px sample spacing with perpendicular hand tremor. The raw live ribbon
        // fed these near-duplicate points straight into the outline builder, so its
        // normals (and tip tangent) swung wildly sample-to-sample -> visible flicker.
        val raw = buildList {
            val steps = 600
            for (i in 0..steps) {
                val a = (i.toDouble() / steps) * (PI * 0.9)
                val tremor = 1.4 * sin(i * 0.35) + 0.8 * sin(i * 1.7 + 1.3)
                val r = 60.0 + tremor
                add(
                    StrokePoint(
                        x = (200.0 + r * cos(a)).toFloat(),
                        y = (200.0 + r * sin(a)).toFloat(),
                        pressure = 1.0f,
                        timestampMs = i * 8L,
                    ),
                )
            }
        }
        val size = 12f

        val preview = CreativeBrushShaders.smoothPreviewPoints(
            points = raw,
            toolType = ToolType.FOUNTAIN_PEN,
            strokeSize = size,
            strength = 0.65f,
            pressureEnabled = true,
        )

        // Dedupe + arc-length resampling collapses the near-duplicate cluster; the preview
        // refinement may add back evenly spaced points, but the count stays well below the
        // raw dense sampling (and every spacing is arc-length based, not jitter based).
        assertTrue("preview size ${preview.size} should be < raw ${raw.size}", preview.size < raw.size)
        // Arc-length collapse: 601 raw samples (~0.35px apart) -> ~308 preview points
        // (~0.7px effective spacing after Chaikin), i.e. roughly half the dense count.
        assertTrue(
            "preview size ${preview.size} should be <= raw * 0.6 (${raw.size * 0.6})",
            preview.size <= raw.size * 0.6,
        )

        // Endpoints stay anchored to the real stroke ends (no phase shift / drift).
        assertTrue(
            "first endpoint drifted: ${hypot(preview.first().x - raw.first().x, preview.first().y - raw.first().y)}px",
            hypot(preview.first().x - raw.first().x, preview.first().y - raw.first().y) <= 2f,
        )
        assertTrue(
            "last endpoint drifted: ${hypot(preview.last().x - raw.last().x, preview.last().y - raw.last().y)}px",
            hypot(preview.last().x - raw.last().x, preview.last().y - raw.last().y) <= 2f,
        )

        // Tremor attenuated vs the raw samples (deviation from the ideal arc).
        // Endpoints are excluded: they are pinned by design and keep their tremor.
        // Mean/RMS are asserted (not just max): the raw tremor has a low-frequency lobe
        // the corner-preserving kernel intentionally retains, but the high-frequency
        // sample-to-sample jitter that made the ribbon flicker must drop materially.
        fun radialDeviations(pts: List<StrokePoint>): List<Double> {
            val interior = if (pts.size > 4) pts.subList(1, pts.lastIndex) else pts
            return interior.map { pt ->
                abs(hypot((pt.x - 200.0).toDouble(), (pt.y - 200.0).toDouble()) - 60.0)
            }
        }
        fun meanOf(values: List<Double>): Double = values.sum() / values.size
        fun rmsOf(values: List<Double>): Double =
            kotlin.math.sqrt(values.sumOf { it * it } / values.size)
        val rawDevs = radialDeviations(raw)
        val previewDevs = radialDeviations(preview)
        assertTrue(
            "preview mean deviation ${meanOf(previewDevs)} should be < raw ${meanOf(rawDevs)} * 0.85",
            meanOf(previewDevs) < meanOf(rawDevs) * 0.85,
        )
        assertTrue(
            "preview RMS deviation ${rmsOf(previewDevs)} should be < raw ${rmsOf(rawDevs)} * 0.9",
            rmsOf(previewDevs) < rmsOf(rawDevs) * 0.9,
        )
        assertTrue(
            "preview max deviation ${previewDevs.max()} should stay below raw ${rawDevs.max()}",
            previewDevs.max() < rawDevs.max(),
        )
        // No wild tangent reversals left in the preview centerline. Raw dense samples
        // reverse constantly (min turn cos ~ -0.85, ~50% of turns negative); the preview
        // must eliminate every reversal (min cos > 0.5, i.e. no turn sharper than ~60deg).
        fun minTurnCos(pts: List<StrokePoint>): Float {
            var worst = 1f
            for (i in 1 until pts.lastIndex) {
                val v1x = pts[i].x - pts[i - 1].x
                val v1y = pts[i].y - pts[i - 1].y
                val v2x = pts[i + 1].x - pts[i].x
                val v2y = pts[i + 1].y - pts[i].y
                val l1 = hypot(v1x, v1y)
                val l2 = hypot(v2x, v2y)
                if (l1 > 1e-4f && l2 > 1e-4f) {
                    worst = minOf(worst, (v1x * v2x + v1y * v2y) / (l1 * l2))
                }
            }
            return worst
        }
        assertTrue("raw baseline min turn cos ${minTurnCos(raw)} should be negative", minTurnCos(raw) < 0f)
        assertTrue("preview min turn cos ${minTurnCos(preview)} should stay > 0.5", minTurnCos(preview) > 0.5f)

        // Ribbon outline (the exact geometry drawLivePreviewStroke fills): finite,
        // bounded around the arc, and free of self-intersections.
        val outline = CreativeBrushShaders.ribbonOutlinePoints(preview, size, ToolType.FOUNTAIN_PEN)
        assertTrue(outline.isNotEmpty())
        for ((ox, oy) in outline) {
            assertTrue("non-finite outline point ($ox,$oy)", ox.isFinite() && oy.isFinite())
        }
        val minX = outline.minOf { it.first }
        val maxX = outline.maxOf { it.first }
        val minY = outline.minOf { it.second }
        val maxY = outline.maxOf { it.second }
        assertTrue("outline X bounds [$minX,$maxX] escaped arc+strokeSize", minX >= 200f - 60f - size && maxX <= 200f + 60f + size)
        assertTrue("outline Y bounds [$minY,$maxY] escaped arc+strokeSize", minY >= 200f - 60f - size && maxY <= 200f + 60f + size)
        assertEquals("ribbon outline self-intersects", 0, countSegmentCrossings(outline))
    }

    // Upstream #1669: the lightest real stylus touch must be able to
    // stay thin. Ribbon width at pressure 0.03 (lightest touch) must
    // be well under half the width at pressure 0.9 on the same pen.
    @Test
    fun fountainRibbonLightTouchIsMuchThinnerThanFirmTouch() {
        fun ribbonWidthAt(pressure: Float): Float {
            val pts = (0..20).map { i ->
                StrokePoint(x = 100f + i * 10f, y = 200f, pressure = pressure, timestampMs = i * 16L)
            }
            val outline = CreativeBrushShaders.ribbonOutlinePoints(pts, 5f, ToolType.FOUNTAIN_PEN)
            val ys = outline.map { it.second }
            return (ys.max() - ys.min())
        }
        val light = ribbonWidthAt(0.03f)
        val firm = ribbonWidthAt(0.9f)
        assertTrue(
            "Lightest touch ribbon ($light) must be <50% of firm ribbon ($firm)",
            light < firm * 0.5f,
        )
    }

    private fun countSegmentCrossings(polyline: List<Pair<Float, Float>>): Int {
        fun cross(ax: Float, ay: Float, bx: Float, by: Float, cx: Float, cy: Float): Float =
            (bx - ax) * (cy - ay) - (by - ay) * (cx - ax)
        var crossings = 0
        val segCount = polyline.size - 1
        for (i in 0 until segCount) {
            val (ax, ay) = polyline[i]
            val (bx, by) = polyline[i + 1]
            for (j in i + 2 until segCount) {
                if (i == 0 && j == segCount - 1) continue
                val (cx, cy) = polyline[j]
                val (dx, dy) = polyline[j + 1]
                val d1 = cross(cx, cy, dx, dy, ax, ay)
                val d2 = cross(cx, cy, dx, dy, bx, by)
                val d3 = cross(ax, ay, bx, by, cx, cy)
                val d4 = cross(ax, ay, bx, by, dx, dy)
                if (((d1 > 0 && d2 < 0) || (d1 < 0 && d2 > 0)) &&
                    ((d3 > 0 && d4 < 0) || (d3 < 0 && d4 > 0))
                ) {
                    crossings++
                }
            }
        }
        return crossings
    }

    private fun makeStroke(
        id: String,
        points: List<StrokePoint>,
        toolType: ToolType = ToolType.FOUNTAIN_PEN,
        isLocked: Boolean = false,
    ): InkStroke = InkStroke(
        id = id,
        pageIndex = 0,
        toolType = toolType,
        colorArgb = 0xFF1B1B1F,
        size = 4f,
        isLocked = isLocked,
        points = points,
    )
}
