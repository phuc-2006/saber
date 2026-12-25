package com.saber.android.engine.ink

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.FrameLayout
import androidx.ink.authoring.InProgressStrokeId
import androidx.ink.authoring.InProgressStrokesFinishedListener
import androidx.ink.authoring.InProgressStrokesView
import androidx.ink.strokes.Stroke
import androidx.input.motionprediction.MotionEventPredictor
import com.saber.android.core.model.InkStroke
import com.saber.android.core.model.LaserMode
import com.saber.android.core.model.NotePage
import com.saber.android.core.model.RectBounds
import com.saber.android.core.model.StrokePoint
import com.saber.android.core.model.ToolConfiguration
import com.saber.android.core.model.ToolType
import java.util.UUID
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

interface InkCanvasCallbacks {
    fun onStrokeCommitted(stroke: InkStroke)
    fun onStrokesErased(updatedStrokes: List<InkStroke>)
    fun onLassoCompleted(lassoPoints: List<StrokePoint>)
    fun onSelectionDragged(dx: Float, dy: Float)
    fun onSelectionDragEnded()
    fun onStudyTapeAdded(rect: RectBounds)
    fun onStudyTapeTapped(tapeId: String)
    fun onInsertSpaceDragged(cutY: Float, deltaY: Float)
    fun onTextBoxRequested(x: Float, y: Float, isStickyNote: Boolean)
    fun onTwoFingerTapUndo()
    fun onThreeFingerTapRedo()
    fun onViewportChanged(scale: Float, offsetX: Float, offsetY: Float)
}

/**
 * 3-Layer High-Performance Native Android Ink Surface:
 * - Layer 1: Static vector paper background + async PDF page bitmap
 * - Layer 2: Cached Dry Ink offscreen bitmap (NEVER repaints during active drawing)
 * - Layer 3: Jetpack Ink 1.0 [InProgressStrokesView] front-buffered ~4ms Wet Ink overlay +
 *            lightweight live overlay for Hold-to-Draw ghost, Lasso marquee, Laser trail & Insert Space guide.
 */
@SuppressLint("ViewConstructor")
class LowLatencyInkCanvasView(
    context: Context,
) : FrameLayout(context) {

    var callbacks: InkCanvasCallbacks? = null

    private var currentPage: NotePage = NotePage(index = 0)
    private var pdfBitmap: Bitmap? = null
    private var toolConfig: ToolConfiguration = ToolConfiguration()
    private var invertForDarkMode: Boolean = false
    private var selectedStrokeIds: Set<String> = emptySet()
    private var rulerState: RulerState = RulerState()
    private var twoFingerUndoEnabled: Boolean = true
    private var zoomLocked: Boolean = false
    private var canvasSurroundColor: Int = 0xFFF0F2F7.toInt()

    // Viewport transform: page-space -> view-space
    private val viewport = ViewportTransformController(minScale = 0.25f, maxScale = 10f)
    private val scaleFactor: Float get() = viewport.scale
    private val offsetX: Float get() = viewport.offsetX
    private val offsetY: Float get() = viewport.offsetY
    private var hasInitializedViewport = false

    // Dry ink offscreen bitmap cache (rebuilt ONLY on commit/erase/page change)
    private var dryCacheBitmap: Bitmap? = null
    private var dryCacheDirty: Boolean = true

    // Live interaction state
    private val inProgressStrokesView: InProgressStrokesView?
    private val dryCanvasView: DryInkLayerView
    private val predictor: MotionEventPredictor?
    private val mainHandler = Handler(Looper.getMainLooper())

    private var activePointerId: Int = MotionEvent.INVALID_POINTER_ID
    private var activeJetpackStrokeId: InProgressStrokeId? = null
    private var activeRawPoints = mutableListOf<StrokePoint>()
    private var activeStabilizer = OneEuroStabilizer(0.35f)
    private var activeHoldShape: RecognizedShape? = null
    private var isDraggingSelection = false
    private var lastDragPageX = 0f
    private var lastDragPageY = 0f
    private var insertSpaceStartY: Float? = null
    private var insertSpaceCurrentY: Float? = null
    private var shapeStartPoint: StrokePoint? = null
    private var shapeCurrentPoint: StrokePoint? = null
    private var laserTrailPoints = mutableListOf<StrokePoint>()
    private var eraserCursorPagePos: Pair<Float, Float>? = null

    // Multi-touch pan / pinch / 2-finger undo / 3-finger redo tracking
    private var isPanningOrZooming = false
    private var lastPanFocusX = 0f
    private var lastPanFocusY = 0f
    private var multiTouchMaxPointers = 0
    private var multiTouchDownTime = 0L
    private var multiTouchMovedDistance = 0f

    private val holdToDrawRunnable = Runnable {
        if (toolConfig.holdToDrawEnabled && isDrawingPen(toolConfig.activeTool) && activeRawPoints.size >= 4) {
            val recognized = HoldToDrawRecognizer.recognize(activeRawPoints)
            if (recognized != null) {
                activeHoldShape = recognized
                activeJetpackStrokeId?.let {
                    inProgressStrokesView?.cancelStroke(it)
                    activeJetpackStrokeId = null
                }
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                dryCanvasView.invalidate()
            }
        }
    }

    private val laserFadeRunnable = object : Runnable {
        override fun run() {
            if (laserTrailPoints.isNotEmpty()) {
                val drop = max(1, laserTrailPoints.size / 6)
                repeat(drop) { if (laserTrailPoints.isNotEmpty()) laserTrailPoints.removeAt(0) }
                dryCanvasView.invalidate()
                if (laserTrailPoints.isNotEmpty()) {
                    mainHandler.postDelayed(this, 32L)
                }
            }
        }
    }

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                if (zoomLocked) return false
                viewport.zoomAround(detector.focusX, detector.focusY, detector.scaleFactor)
                dryCanvasView.invalidate()
                callbacks?.onViewportChanged(scaleFactor, offsetX, offsetY)
                return true
            }
        },
    )

    private val finishedListener = object : InProgressStrokesFinishedListener {
        override fun onStrokesFinished(strokes: Map<InProgressStrokeId, Stroke>) {
            if (strokes.isNotEmpty()) {
                inProgressStrokesView?.removeFinishedStrokes(strokes.keys)
            }
        }
    }

    init {
        setWillNotDraw(true)
        dryCanvasView = DryInkLayerView(context).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        }
        addView(dryCanvasView)
        inProgressStrokesView = runCatching {
            InProgressStrokesView(context).apply {
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
                addFinishedStrokesListener(finishedListener)
            }
        }.getOrNull()
        inProgressStrokesView?.let { addView(it) }
        predictor = runCatching { MotionEventPredictor.newInstance(this) }.getOrNull()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        runCatching { inProgressStrokesView?.eagerInit() }
    }

    override fun onDetachedFromWindow() {
        mainHandler.removeCallbacks(holdToDrawRunnable)
        mainHandler.removeCallbacks(laserFadeRunnable)
        dryCacheBitmap?.recycle()
        dryCacheBitmap = null
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (!hasInitializedViewport && w > 0 && h > 0) {
            fitPageToWidth(w.toFloat())
            hasInitializedViewport = true
        }
    }

    fun fitPageToWidth(viewWidth: Float = width.toFloat()) {
        if (viewWidth <= 0f || currentPage.width <= 0f) return
        viewport.fitPageToWidth(viewWidth = viewWidth, pageWidth = currentPage.width, horizontalMargin = 36f, topOffset = 120f)
        dryCanvasView.invalidate()
        callbacks?.onViewportChanged(scaleFactor, offsetX, offsetY)
    }

    fun resetZoom() = fitPageToWidth()

    fun updateState(
        page: NotePage,
        pdfPageBitmap: Bitmap?,
        toolConfiguration: ToolConfiguration,
        invertDark: Boolean,
        selectedIds: Set<String>,
        ruler: RulerState,
        twoFingerUndo: Boolean,
        isZoomLocked: Boolean,
        surroundColor: Int,
    ) {
        val needsDryRebuild = currentPage.index != page.index ||
            currentPage.strokes != page.strokes ||
            currentPage.paperTemplate != page.paperTemplate ||
            currentPage.backgroundColorArgb != page.backgroundColorArgb ||
            currentPage.width != page.width ||
            currentPage.height != page.height ||
            invertForDarkMode != invertDark ||
            selectedStrokeIds != selectedIds ||
            pdfBitmap != pdfPageBitmap

        val pageSwitched = currentPage.index != page.index
        currentPage = page
        pdfBitmap = pdfPageBitmap
        toolConfig = toolConfiguration
        invertForDarkMode = invertDark
        selectedStrokeIds = selectedIds
        rulerState = ruler
        twoFingerUndoEnabled = twoFingerUndo
        zoomLocked = isZoomLocked
        canvasSurroundColor = surroundColor

        if (pageSwitched && width > 0) {
            fitPageToWidth(width.toFloat())
        }
        if (needsDryRebuild) {
            dryCacheDirty = true
        }
        dryCanvasView.invalidate()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        predictor?.record(event)
        scaleDetector.onTouchEvent(event)

        val actionMasked = event.actionMasked
        val pointerCount = event.pointerCount

        // Multi-touch panning / zooming / 2-finger Undo / 3-finger Redo
        if (pointerCount >= 2) {
            if (actionMasked == MotionEvent.ACTION_POINTER_DOWN) {
                cancelActiveDrawing(event)
                isPanningOrZooming = true
                multiTouchMaxPointers = max(multiTouchMaxPointers, pointerCount)
                if (multiTouchDownTime == 0L) {
                    multiTouchDownTime = event.eventTime
                    multiTouchMovedDistance = 0f
                }
                val (fx, fy) = focusPoint(event)
                lastPanFocusX = fx
                lastPanFocusY = fy
            } else if (actionMasked == MotionEvent.ACTION_MOVE && isPanningOrZooming) {
                val (fx, fy) = focusPoint(event)
                val dx = fx - lastPanFocusX
                val dy = fy - lastPanFocusY
                multiTouchMovedDistance += hypot(dx, dy)
                viewport.panBy(dx, dy)
                lastPanFocusX = fx
                lastPanFocusY = fy
                dryCanvasView.invalidate()
                callbacks?.onViewportChanged(scaleFactor, offsetX, offsetY)
            }
            return true
        }

        if (isPanningOrZooming) {
            if (actionMasked == MotionEvent.ACTION_UP || actionMasked == MotionEvent.ACTION_CANCEL) {
                val elapsed = event.eventTime - multiTouchDownTime
                if (twoFingerUndoEnabled && elapsed < 260L && multiTouchMovedDistance < 28f) {
                    if (multiTouchMaxPointers == 2) callbacks?.onTwoFingerTapUndo()
                    else if (multiTouchMaxPointers >= 3) callbacks?.onThreeFingerTapRedo()
                }
                isPanningOrZooming = false
                multiTouchMaxPointers = 0
                multiTouchDownTime = 0L
                multiTouchMovedDistance = 0f
            }
            return true
        }

        val toolTypeHardware = event.getToolType(0)
        val isStylus = toolTypeHardware == MotionEvent.TOOL_TYPE_STYLUS ||
            toolTypeHardware == MotionEvent.TOOL_TYPE_ERASER
        val isHardwareEraser = toolTypeHardware == MotionEvent.TOOL_TYPE_ERASER ||
            (event.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY) != 0

        // Single-finger pan when Finger Drawing is disabled (Stylus-only mode)
        if (!isStylus && !toolConfig.fingerDrawingEnabled) {
            handleSingleFingerPan(event)
            return true
        }

        val effectiveTool = if (isHardwareEraser) ToolType.ERASER else toolConfig.activeTool
        val (pageX, pageY) = viewToPage(event.x, event.y)

        when (actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                requestUnbufferedDispatch(event)
                activePointerId = event.getPointerId(0)
                handlePrimaryDown(event, effectiveTool, pageX, pageY)
            }
            MotionEvent.ACTION_MOVE -> {
                val idx = event.findPointerIndex(activePointerId)
                if (idx >= 0) {
                    handlePrimaryMove(event, idx, effectiveTool)
                }
            }
            MotionEvent.ACTION_UP -> {
                val isPalmCanceled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    (event.flags and MotionEvent.FLAG_CANCELED) != 0
                if (isPalmCanceled) {
                    cancelActiveDrawing(event)
                } else {
                    handlePrimaryUp(event, effectiveTool, pageX, pageY)
                }
                activePointerId = MotionEvent.INVALID_POINTER_ID
            }
            MotionEvent.ACTION_CANCEL -> {
                cancelActiveDrawing(event)
                activePointerId = MotionEvent.INVALID_POINTER_ID
            }
        }
        return true
    }

    private fun handleSingleFingerPan(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastPanFocusX = event.x
                lastPanFocusY = event.y
            }
            MotionEvent.ACTION_MOVE -> {
                viewport.panBy(event.x - lastPanFocusX, event.y - lastPanFocusY)
                lastPanFocusX = event.x
                lastPanFocusY = event.y
                dryCanvasView.invalidate()
                callbacks?.onViewportChanged(scaleFactor, offsetX, offsetY)
            }
        }
    }

    private fun handlePrimaryDown(event: MotionEvent, tool: ToolType, pageX: Float, pageY: Float) {
        // Check tapping an existing study tape first (when not actively erasing)
        if (tool != ToolType.ERASER && tool != ToolType.STUDY_TAPE) {
            val tappedTape = currentPage.studyTapes.firstOrNull { it.bounds.contains(pageX, pageY) }
            if (tappedTape != null) {
                callbacks?.onStudyTapeTapped(tappedTape.id)
                activePointerId = MotionEvent.INVALID_POINTER_ID
                return
            }
        }

        when {
            tool == ToolType.TEXT_BOX || tool == ToolType.STICKY_NOTE -> {
                callbacks?.onTextBoxRequested(pageX, pageY, tool == ToolType.STICKY_NOTE)
                activePointerId = MotionEvent.INVALID_POINTER_ID
            }
            tool == ToolType.INSERT_SPACE -> {
                insertSpaceStartY = pageY
                insertSpaceCurrentY = pageY
                dryCanvasView.invalidate()
            }
            tool == ToolType.SHAPES || tool == ToolType.STUDY_TAPE -> {
                val pt = StrokePoint(pageX, pageY, 0.5f, timestampMs = event.eventTime)
                shapeStartPoint = pt
                shapeCurrentPoint = pt
                dryCanvasView.invalidate()
            }
            tool == ToolType.LASSO -> {
                val selBounds = computeSelectionBounds()
                if (selBounds != null && selBounds.expanded(18f).contains(pageX, pageY)) {
                    isDraggingSelection = true
                    lastDragPageX = pageX
                    lastDragPageY = pageY
                } else {
                    isDraggingSelection = false
                    activeRawPoints = mutableListOf(StrokePoint(pageX, pageY, 0.5f, timestampMs = event.eventTime))
                }
                dryCanvasView.invalidate()
            }
            tool == ToolType.ERASER -> {
                eraserCursorPagePos = pageX to pageY
                performEraseStep(pageX, pageY)
                dryCanvasView.invalidate()
            }
            tool == ToolType.LASER_POINTER -> {
                mainHandler.removeCallbacks(laserFadeRunnable)
                laserTrailPoints = mutableListOf(StrokePoint(pageX, pageY, 0.5f, timestampMs = event.eventTime))
                dryCanvasView.invalidate()
            }
            isDrawingPen(tool) -> {
                activeHoldShape = null
                activeStabilizer = OneEuroStabilizer(toolConfig.stabilization)
                val snapped = rulerState.snapPointIfNearEdge(pageX, pageY)
                val sx = snapped?.first ?: pageX
                val sy = snapped?.second ?: pageY
                val (fx, fy) = activeStabilizer.filter(sx, sy, event.eventTime)
                val pressure = event.pressure.coerceIn(0.05f, 1f)
                val tilt = event.getAxisValue(MotionEvent.AXIS_TILT)
                val orient = event.getAxisValue(MotionEvent.AXIS_ORIENTATION)
                activeRawPoints = mutableListOf(StrokePoint(fx, fy, pressure, tilt, orient, event.eventTime))

                // Start ~4ms front-buffered wet ink via Jetpack Ink 1.0 when freehand drawing
                if (snapped == null) {
                    val colorInt = resolveWetColor(tool)
                    val brushSize = if (tool == ToolType.HIGHLIGHTER) toolConfig.highlighterSize else toolConfig.strokeSize
                    val brush = CreativeBrushShaders.createJetpackInkBrush(
                        toolType = tool,
                        colorIntArgb = colorInt,
                        size = (brushSize * scaleFactor).coerceAtLeast(1.5f),
                        lineStyle = toolConfig.lineStyle,
                    )
                    activeJetpackStrokeId = runCatching {
                        inProgressStrokesView?.startStroke(
                            event = event,
                            pointerId = activePointerId,
                            brush = brush,
                        )
                    }.getOrNull()
                }
                scheduleHoldToDraw()
                dryCanvasView.invalidate()
            }
        }
    }

    private fun handlePrimaryMove(event: MotionEvent, pointerIndex: Int, tool: ToolType) {
        val (pageX, pageY) = viewToPage(event.getX(pointerIndex), event.getY(pointerIndex))

        when {
            tool == ToolType.INSERT_SPACE -> {
                insertSpaceCurrentY = pageY
                dryCanvasView.invalidate()
            }
            tool == ToolType.SHAPES || tool == ToolType.STUDY_TAPE -> {
                shapeCurrentPoint = StrokePoint(pageX, pageY, 0.5f, timestampMs = event.eventTime)
                dryCanvasView.invalidate()
            }
            tool == ToolType.LASSO -> {
                if (isDraggingSelection) {
                    val dx = pageX - lastDragPageX
                    val dy = pageY - lastDragPageY
                    lastDragPageX = pageX
                    lastDragPageY = pageY
                    callbacks?.onSelectionDragged(dx, dy)
                } else {
                    activeRawPoints.add(StrokePoint(pageX, pageY, 0.5f, timestampMs = event.eventTime))
                }
                dryCanvasView.invalidate()
            }
            tool == ToolType.ERASER -> {
                eraserCursorPagePos = pageX to pageY
                for (h in 0 until event.historySize) {
                    val (hx, hy) = viewToPage(event.getHistoricalX(pointerIndex, h), event.getHistoricalY(pointerIndex, h))
                    performEraseStep(hx, hy)
                }
                performEraseStep(pageX, pageY)
                dryCanvasView.invalidate()
            }
            tool == ToolType.LASER_POINTER -> {
                if (toolConfig.laserMode == LaserMode.DOT) {
                    laserTrailPoints = mutableListOf(StrokePoint(pageX, pageY, 0.5f, timestampMs = event.eventTime))
                } else {
                    laserTrailPoints.add(StrokePoint(pageX, pageY, 0.5f, timestampMs = event.eventTime))
                    if (laserTrailPoints.size > 40) laserTrailPoints.removeAt(0)
                }
                dryCanvasView.invalidate()
            }
            isDrawingPen(tool) -> {
                if (activeHoldShape != null) {
                    // Allow resizing/rotating the snapped Hold-to-Draw shape live before lifting stylus
                    val origin = activeRawPoints.firstOrNull() ?: return
                    val currentPt = StrokePoint(pageX, pageY, 0.5f, timestampMs = event.eventTime)
                    activeHoldShape = activeHoldShape?.let { shape ->
                        RecognizedShape(
                            kind = shape.kind,
                            canonicalPoints = HoldToDrawRecognizer.generateShapePoints(shape.kind, origin, currentPt),
                        )
                    }
                    dryCanvasView.invalidate()
                    return
                }

                // Process historical high-frequency stylus points (120–240Hz)
                for (h in 0 until event.historySize) {
                    val (hx, hy) = viewToPage(event.getHistoricalX(pointerIndex, h), event.getHistoricalY(pointerIndex, h))
                    appendDrawingSample(
                        hx,
                        hy,
                        event.getHistoricalPressure(pointerIndex, h),
                        event.getHistoricalAxisValue(MotionEvent.AXIS_TILT, pointerIndex, h),
                        event.getHistoricalAxisValue(MotionEvent.AXIS_ORIENTATION, pointerIndex, h),
                        event.getHistoricalEventTime(h),
                    )
                }
                appendDrawingSample(
                    pageX,
                    pageY,
                    event.getPressure(pointerIndex),
                    event.getAxisValue(MotionEvent.AXIS_TILT, pointerIndex),
                    event.getAxisValue(MotionEvent.AXIS_ORIENTATION, pointerIndex),
                    event.eventTime,
                )

                // Feed real + predicted MotionEvent into Jetpack Ink 1.0 front-buffered overlay
                activeJetpackStrokeId?.let { id ->
                    val predicted = predictor?.predict()
                    runCatching {
                        inProgressStrokesView?.addToStroke(event, activePointerId, id, predicted)
                    }
                    predicted?.recycle()
                } ?: dryCanvasView.invalidate()

                // Reschedule Hold-to-Draw timer if pointer moved meaningfully
                val prev = activeRawPoints.getOrNull(activeRawPoints.lastIndex - 1)
                if (prev == null || hypot(pageX - prev.x, pageY - prev.y) > 4f) {
                    scheduleHoldToDraw()
                }
            }
        }
    }

    private fun handlePrimaryUp(event: MotionEvent, tool: ToolType, pageX: Float, pageY: Float) {
        mainHandler.removeCallbacks(holdToDrawRunnable)

        when {
            tool == ToolType.INSERT_SPACE -> {
                val startY = insertSpaceStartY
                val endY = insertSpaceCurrentY
                insertSpaceStartY = null
                insertSpaceCurrentY = null
                if (startY != null && endY != null && kotlin.math.abs(endY - startY) > 10f) {
                    callbacks?.onInsertSpaceDragged(startY, endY - startY)
                }
                dryCanvasView.invalidate()
            }
            tool == ToolType.STUDY_TAPE -> {
                val s = shapeStartPoint
                val e = shapeCurrentPoint
                shapeStartPoint = null
                shapeCurrentPoint = null
                if (s != null && e != null) {
                    val rect = RectBounds(
                        left = min(s.x, e.x),
                        top = min(s.y, e.y),
                        right = max(s.x, e.x),
                        bottom = max(s.y, e.y),
                    )
                    if (rect.width > 20f && rect.height > 14f) {
                        callbacks?.onStudyTapeAdded(rect)
                    }
                }
                dryCanvasView.invalidate()
            }
            tool == ToolType.SHAPES -> {
                val s = shapeStartPoint
                val e = shapeCurrentPoint
                shapeStartPoint = null
                shapeCurrentPoint = null
                if (s != null && e != null && hypot(e.x - s.x, e.y - s.y) > 10f) {
                    val pts = HoldToDrawRecognizer.generateShapePoints(toolConfig.activeShapeKind, s, e)
                    callbacks?.onStrokeCommitted(
                        InkStroke(
                            id = UUID.randomUUID().toString(),
                            pageIndex = currentPage.index,
                            toolType = ToolType.SHAPES,
                            colorArgb = toolConfig.colorArgb,
                            size = toolConfig.strokeSize,
                            lineStyle = toolConfig.lineStyle,
                            pressureEnabled = false,
                            shapeKind = toolConfig.activeShapeKind,
                            points = pts,
                        ),
                    )
                }
                dryCanvasView.invalidate()
            }
            tool == ToolType.LASSO -> {
                if (isDraggingSelection) {
                    isDraggingSelection = false
                    callbacks?.onSelectionDragEnded()
                } else if (activeRawPoints.size >= 3) {
                    callbacks?.onLassoCompleted(activeRawPoints.toList())
                }
                activeRawPoints.clear()
                dryCanvasView.invalidate()
            }
            tool == ToolType.ERASER -> {
                eraserCursorPagePos = null
                dryCanvasView.invalidate()
            }
            tool == ToolType.LASER_POINTER -> {
                mainHandler.postDelayed(laserFadeRunnable, 220L)
            }
            isDrawingPen(tool) -> {
                activeJetpackStrokeId?.let { id ->
                    runCatching { inProgressStrokesView?.finishStroke(event, activePointerId, id) }
                    activeJetpackStrokeId = null
                }

                val snappedShape = activeHoldShape
                activeHoldShape = null
                val rawCopy = activeRawPoints.toList()
                activeRawPoints.clear()

                // Check Scribble-to-Erase before committing
                if (snappedShape == null &&
                    toolConfig.scribbleToEraseEnabled &&
                    tool != ToolType.HIGHLIGHTER &&
                    ScribbleToEraseDetector.isScribbleGesture(rawCopy)
                ) {
                    val victims = ScribbleToEraseDetector.findStrokesToErase(rawCopy, currentPage.strokes)
                    if (victims.isNotEmpty()) {
                        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        callbacks?.onStrokesErased(currentPage.strokes.filterNot { it.id in victims })
                        dryCanvasView.invalidate()
                        return
                    }
                }

                val finalPoints = snappedShape?.canonicalPoints ?: rawCopy
                if (finalPoints.isNotEmpty()) {
                    val isHl = tool == ToolType.HIGHLIGHTER
                    val stroke = InkStroke(
                        id = UUID.randomUUID().toString(),
                        pageIndex = currentPage.index,
                        toolType = tool,
                        colorArgb = if (isHl) toolConfig.highlighterColorArgb else toolConfig.colorArgb,
                        size = if (isHl) toolConfig.highlighterSize else toolConfig.strokeSize,
                        opacity = if (isHl) 0.38f else 1f,
                        lineStyle = toolConfig.lineStyle,
                        pressureEnabled = toolConfig.pressureEnabled && snappedShape == null,
                        shapeKind = snappedShape?.kind,
                        points = finalPoints,
                    )
                    callbacks?.onStrokeCommitted(stroke)
                }
                dryCanvasView.invalidate()
            }
        }
    }

    private fun cancelActiveDrawing(event: MotionEvent) {
        mainHandler.removeCallbacks(holdToDrawRunnable)
        activeJetpackStrokeId?.let { id ->
            runCatching { inProgressStrokesView?.cancelStroke(id, event) }
            activeJetpackStrokeId = null
        }
        activeRawPoints.clear()
        activeHoldShape = null
        shapeStartPoint = null
        shapeCurrentPoint = null
        insertSpaceStartY = null
        insertSpaceCurrentY = null
        eraserCursorPagePos = null
        isDraggingSelection = false
        dryCanvasView.invalidate()
    }

    private fun appendDrawingSample(
        pageX: Float,
        pageY: Float,
        pressure: Float,
        tilt: Float,
        orient: Float,
        timestampMs: Long,
    ) {
        val snapped = rulerState.snapPointIfNearEdge(pageX, pageY)
        val sx = snapped?.first ?: pageX
        val sy = snapped?.second ?: pageY
        val (fx, fy) = activeStabilizer.filter(sx, sy, timestampMs)
        activeRawPoints.add(
            StrokePoint(
                x = fx,
                y = fy,
                pressure = pressure.coerceIn(0.05f, 1f),
                tilt = tilt,
                orientation = orient,
                timestampMs = timestampMs,
            ),
        )
    }

    private fun performEraseStep(pageX: Float, pageY: Float) {
        val result = SmartEraser.eraseAt(
            strokes = currentPage.strokes,
            eraserX = pageX,
            eraserY = pageY,
            eraserRadius = toolConfig.eraserSize,
            mode = toolConfig.eraserMode,
            filter = toolConfig.eraserFilter,
        )
        if (result.changed) {
            currentPage = currentPage.copy(strokes = result.remainingStrokes)
            dryCacheDirty = true
            callbacks?.onStrokesErased(result.remainingStrokes)
        }
    }

    private fun scheduleHoldToDraw() {
        mainHandler.removeCallbacks(holdToDrawRunnable)
        if (toolConfig.holdToDrawEnabled) {
            mainHandler.postDelayed(holdToDrawRunnable, 420L)
        }
    }

    private fun resolveWetColor(tool: ToolType): Int {
        val raw = if (tool == ToolType.HIGHLIGHTER) toolConfig.highlighterColorArgb.toInt() else toolConfig.colorArgb.toInt()
        val resolved = if (invertForDarkMode) PaperBackgroundRenderer.invertColorSmart(raw) else raw
        return if (tool == ToolType.HIGHLIGHTER) {
            Color.argb(96, Color.red(resolved), Color.green(resolved), Color.blue(resolved))
        } else {
            resolved
        }
    }

    private fun isDrawingPen(tool: ToolType): Boolean = when (tool) {
        ToolType.BALLPOINT_PEN,
        ToolType.FOUNTAIN_PEN,
        ToolType.BRUSH_PEN,
        ToolType.PENCIL,
        ToolType.WATERCOLOR,
        ToolType.CALLIGRAPHY,
        ToolType.HIGHLIGHTER -> true
        else -> false
    }

    private fun viewToPage(vx: Float, vy: Float): Pair<Float, Float> = viewport.viewToPage(vx, vy)

    private fun focusPoint(event: MotionEvent): Pair<Float, Float> {
        var sx = 0f
        var sy = 0f
        val count = event.pointerCount.coerceAtLeast(1)
        for (i in 0 until count) {
            sx += event.getX(i)
            sy += event.getY(i)
        }
        return (sx / count) to (sy / count)
    }

    private fun computeSelectionBounds(): RectBounds? {
        if (selectedStrokeIds.isEmpty()) return null
        val selected = currentPage.strokes.filter { it.id in selectedStrokeIds }
        if (selected.isEmpty()) return null
        return selected.map { it.bounds }.reduce { acc, b -> acc.union(b) }
    }

    private fun ensureDryCache() {
        val targetW = currentPage.width.toInt().coerceIn(200, 2600)
        val targetH = currentPage.height.toInt().coerceIn(200, 3600)
        val existing = dryCacheBitmap
        if (!dryCacheDirty && existing != null && existing.width == targetW && existing.height == targetH) {
            return
        }
        val bmp = if (existing != null && existing.width == targetW && existing.height == targetH) {
            existing.eraseColor(Color.TRANSPARENT)
            existing
        } else {
            existing?.recycle()
            Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        }
        val c = Canvas(bmp)
        c.scale(targetW / currentPage.width, targetH / currentPage.height)
        PaperBackgroundRenderer.drawPageBackground(c, currentPage, invertForDarkMode)
        pdfBitmap?.let { pdf ->
            val dst = RectF(0f, 0f, currentPage.width, currentPage.height)
            c.drawBitmap(pdf, null, dst, null)
        }
        CreativeBrushShaders.drawCommittedStrokes(
            canvas = c,
            strokes = currentPage.strokes,
            pageWidth = currentPage.width,
            pageHeight = currentPage.height,
            invertForDarkMode = invertForDarkMode,
            selectedStrokeIds = selectedStrokeIds,
        )
        dryCacheBitmap = bmp
        dryCacheDirty = false
    }

    /**
     * Renders Layer 1 & 2 (cached dry page) + lightweight live overlays (Hold-to-Draw ghost,
     * Ruler-snapped preview, Study Tape, Lasso marquee, Selection bounds, Laser, Insert Space).
     */
    private inner class DryInkLayerView(context: Context) : View(context) {
        private val pageShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            setShadowLayer(18f, 0f, 6f, 0x26000000)
        }
        private val lassoFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x1E358DF1
            style = Paint.Style.FILL
        }
        private val lassoStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF358DF1.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 3f
            pathEffect = DashPathEffect(floatArrayOf(12f, 10f), 0f)
        }
        private val previewPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val tapePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        private val tapeStripePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x44FFFFFF
            strokeWidth = 4f
        }
        private val laserOuterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x99FF2D55.toInt()
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val laserCorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val guidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF358DF1.toInt()
            strokeWidth = 3f
            pathEffect = DashPathEffect(floatArrayOf(16f, 10f), 0f)
        }
        private val scratchPath = Path()
        private val pageRect = RectF()

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            canvas.drawColor(canvasSurroundColor)

            ensureDryCache()
            val bmp = dryCacheBitmap ?: return

            canvas.save()
            canvas.translate(offsetX, offsetY)
            canvas.scale(scaleFactor, scaleFactor)

            pageRect.set(0f, 0f, currentPage.width, currentPage.height)
            canvas.drawRoundRect(pageRect, 8f, 8f, pageShadowPaint)
            canvas.drawBitmap(bmp, null, pageRect, null)

            // Draw Study Tapes on page
            for (tape in currentPage.studyTapes) {
                tapePaint.color = tape.colorArgb.toInt()
                tapePaint.alpha = if (tape.isRevealed) 48 else 242
                val r = RectF(tape.x, tape.y, tape.x + tape.width, tape.y + tape.height)
                canvas.drawRoundRect(r, 8f, 8f, tapePaint)
                if (!tape.isRevealed) {
                    var sx = r.left + 12f
                    while (sx < r.right) {
                        canvas.drawLine(sx, r.top + 4f, sx - 10f, r.bottom - 4f, tapeStripePaint)
                        sx += 20f
                    }
                }
            }

            // Draw active non-Jetpack live stroke (e.g., ruler-snapped or Hold-to-Draw ghost)
            val ghost = activeHoldShape
            if (ghost != null && ghost.canonicalPoints.size >= 2) {
                previewPaint.color = resolveWetColor(toolConfig.activeTool)
                previewPaint.strokeWidth = toolConfig.strokeSize
                scratchPath.reset()
                scratchPath.moveTo(ghost.canonicalPoints.first().x, ghost.canonicalPoints.first().y)
                for (i in 1 until ghost.canonicalPoints.size) {
                    scratchPath.lineTo(ghost.canonicalPoints[i].x, ghost.canonicalPoints[i].y)
                }
                canvas.drawPath(scratchPath, previewPaint)
            } else if (activeJetpackStrokeId == null && isDrawingPen(toolConfig.activeTool) && activeRawPoints.size >= 2) {
                previewPaint.color = resolveWetColor(toolConfig.activeTool)
                previewPaint.strokeWidth = if (toolConfig.activeTool == ToolType.HIGHLIGHTER) toolConfig.highlighterSize else toolConfig.strokeSize
                scratchPath.reset()
                scratchPath.moveTo(activeRawPoints.first().x, activeRawPoints.first().y)
                for (i in 1 until activeRawPoints.size) {
                    scratchPath.lineTo(activeRawPoints[i].x, activeRawPoints[i].y)
                }
                canvas.drawPath(scratchPath, previewPaint)
            }

            // Active Shape or Study Tape drag preview
            val sPt = shapeStartPoint
            val ePt = shapeCurrentPoint
            if (sPt != null && ePt != null) {
                if (toolConfig.activeTool == ToolType.STUDY_TAPE) {
                    tapePaint.color = 0xCC358DF1.toInt()
                    canvas.drawRoundRect(
                        min(sPt.x, ePt.x),
                        min(sPt.y, ePt.y),
                        max(sPt.x, ePt.x),
                        max(sPt.y, ePt.y),
                        8f,
                        8f,
                        tapePaint,
                    )
                } else {
                    val pts = HoldToDrawRecognizer.generateShapePoints(toolConfig.activeShapeKind, sPt, ePt)
                    if (pts.size >= 2) {
                        previewPaint.color = resolveWetColor(ToolType.SHAPES)
                        previewPaint.strokeWidth = toolConfig.strokeSize
                        scratchPath.reset()
                        scratchPath.moveTo(pts.first().x, pts.first().y)
                        for (i in 1 until pts.size) scratchPath.lineTo(pts[i].x, pts[i].y)
                        canvas.drawPath(scratchPath, previewPaint)
                    }
                }
            }

            // Active Lasso Marquee
            if (toolConfig.activeTool == ToolType.LASSO && !isDraggingSelection && activeRawPoints.size >= 2) {
                scratchPath.reset()
                scratchPath.moveTo(activeRawPoints.first().x, activeRawPoints.first().y)
                for (i in 1 until activeRawPoints.size) scratchPath.lineTo(activeRawPoints[i].x, activeRawPoints[i].y)
                scratchPath.close()
                canvas.drawPath(scratchPath, lassoFillPaint)
                canvas.drawPath(scratchPath, lassoStrokePaint)
            }

            // Selected Strokes Bounding Box
            computeSelectionBounds()?.let { sel ->
                val expanded = sel.expanded(10f)
                val r = RectF(expanded.left, expanded.top, expanded.right, expanded.bottom)
                canvas.drawRoundRect(r, 10f, 10f, lassoFillPaint)
                canvas.drawRoundRect(r, 10f, 10f, lassoStrokePaint)
            }

            // Eraser Cursor Ring
            eraserCursorPagePos?.let { (ex, ey) ->
                canvas.drawCircle(ex, ey, toolConfig.eraserSize, lassoStrokePaint)
            }

            // Insert Vertical Space horizontal guide band
            val cutStart = insertSpaceStartY
            val cutNow = insertSpaceCurrentY
            if (cutStart != null && cutNow != null) {
                canvas.drawRect(0f, min(cutStart, cutNow), currentPage.width, max(cutStart, cutNow), lassoFillPaint)
                canvas.drawLine(0f, cutStart, currentPage.width, cutStart, guidePaint)
                canvas.drawLine(0f, cutNow, currentPage.width, cutNow, guidePaint)
            }

            // Laser Pointer glowing trail
            if (laserTrailPoints.isNotEmpty()) {
                laserOuterPaint.strokeWidth = 14f
                laserCorePaint.strokeWidth = 5f
                if (laserTrailPoints.size == 1) {
                    val p = laserTrailPoints.first()
                    canvas.drawCircle(p.x, p.y, 10f, laserOuterPaint)
                    canvas.drawCircle(p.x, p.y, 4f, laserCorePaint)
                } else {
                    scratchPath.reset()
                    scratchPath.moveTo(laserTrailPoints.first().x, laserTrailPoints.first().y)
                    for (i in 1 until laserTrailPoints.size) {
                        scratchPath.lineTo(laserTrailPoints[i].x, laserTrailPoints[i].y)
                    }
                    canvas.drawPath(scratchPath, laserOuterPaint)
                    canvas.drawPath(scratchPath, laserCorePaint)
                }
            }

            canvas.restore()
        }
    }
}
