package com.saber.android.engine.ink

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.LruCache
import android.view.HapticFeedbackConstants
import android.view.InputDevice
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.VelocityTracker
import android.view.View
import android.widget.FrameLayout
import android.widget.OverScroller
import androidx.ink.authoring.InProgressStrokeId
import androidx.ink.authoring.InProgressStrokesFinishedListener
import androidx.ink.authoring.InProgressStrokesView
import androidx.ink.strokes.Stroke
import androidx.input.motionprediction.MotionEventPredictor
import com.saber.android.core.model.CanvasMode
import com.saber.android.core.model.InkStroke
import com.saber.android.core.model.LaserMode
import com.saber.android.core.model.LassoMode
import com.saber.android.core.model.LineStyle
import com.saber.android.core.model.NotePage
import com.saber.android.core.model.OneFingerMode
import com.saber.android.core.model.PageImageItem
import com.saber.android.core.model.RectBounds
import com.saber.android.core.model.RulerMode
import com.saber.android.core.model.StrokePoint
import com.saber.android.core.model.StylusButtonAction
import com.saber.android.core.model.StylusHoldAction
import com.saber.android.core.model.StylusTailAction
import com.saber.android.core.model.ToolConfiguration
import com.saber.android.core.model.ToolType
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

interface InkCanvasCallbacks {
    fun onCanvasTouchStarted() {}
    fun onStrokeCommitted(pageIndex: Int, stroke: InkStroke)
    fun onStrokesErased(pageIndex: Int, updatedStrokes: List<InkStroke>)
    fun onEraserStrokeFinished() {}
    fun onLassoCompleted(pageIndex: Int, lassoPoints: List<StrokePoint>)
    fun onCircleToLassoTriggered(pageIndex: Int, strokeIds: Set<String>) {}
    fun onLassoTapped(pageIndex: Int, x: Float, y: Float) {}
    fun onSelectionDragged(dx: Float, dy: Float)
    fun onSelectionTransformed(scaleDelta: Float, rotationDeltaRad: Float) {}
    fun onSelectionDragEnded()
    fun onStudyTapeAdded(pageIndex: Int, rect: RectBounds)
    fun onStudyTapeTapped(pageIndex: Int, tapeId: String)
    fun onInsertSpaceDragged(pageIndex: Int, cutY: Float, deltaY: Float)
    fun onTextBoxRequested(pageIndex: Int, x: Float, y: Float, isStickyNote: Boolean)
    fun onTableRequested(pageIndex: Int, x: Float, y: Float) {}
    fun onRulerMoved(rulerState: RulerState) {}
    fun onActivePageChanged(pageIndex: Int) {}
    fun onAddPageRequested() {}
    fun onStylusAutoDetected() {}
    fun onStylusButtonAction(action: StylusButtonAction) {}
    fun onTwoFingerTapUndo()
    fun onThreeFingerTapRedo()
    fun onViewportChanged(scale: Float, offsetX: Float, offsetY: Float)
}

private enum class SelectionHandle {
    NONE,
    BODY,
    TOP_LEFT,
    TOP_RIGHT,
    BOTTOM_LEFT,
    BOTTOM_RIGHT,
    ROTATE,
}

/**
 * High-Precision Native Android Continuous Multi-Page Vector Ink Canvas:
 * - True multi-pointer Stylus vs Finger differentiation & hardware Palm Rejection (palm can rest
 *   continuously on glass while writing multiple letters; 1 finger scrolls seamlessly while Pen is active!)
 * - Direct hardware-accelerated GPU vector rendering (zero blurry low-res bitmap upscaling at any zoom!)
 * - Continuous multi-page vertical/horizontal scrolling with native OverScroller fling physics
 * - Jetpack Ink 1.0 (~4ms) wet ink + post-stroke [StrokeOptimizer] + Hover Cursor + Circle-to-Lasso
 */
@SuppressLint("ViewConstructor")
class LowLatencyInkCanvasView(
    context: Context,
) : FrameLayout(context) {

    var callbacks: InkCanvasCallbacks? = null

    private var pages: List<NotePage> = listOf(NotePage(index = 0))
    private var canvasMode: CanvasMode = CanvasMode.PAGED_VERTICAL
    private var currentPageIndex: Int = 0
    private var pageLayout: MultiPageLayout = MultiPageLayout(pages, canvasMode)
    private var pdfBitmaps: Map<Int, Bitmap> = emptyMap()
    private var toolConfig: ToolConfiguration = ToolConfiguration()
    private var invertForDarkMode: Boolean = false
    private var isReadOnlyMode: Boolean = false
    private var isDocumentLoaded: Boolean = true
    private var selectedStrokeIds: Set<String> = emptySet()
    private var selectedPageIndex: Int = 0
    private var rulerState: RulerState = RulerState()
    private var zoomboxVisible: Boolean = false
    private var zoomboxRegion: RectBounds = RectBounds(80f, 140f, 460f, 300f)
    private var twoFingerUndoEnabled: Boolean = true
    private var zoomLocked: Boolean = false
    private var canvasSurroundColor: Int = 0xFFECEFF4.toInt()
    private var primaryAccentColor: Int = 0xFF358DF1.toInt()
    private var pillSurfaceColor: Int = 0xF0FFFFFF.toInt()

    // Viewport camera transform (global document space -> view space)
    private val viewport = ViewportTransformController(minScale = 0.25f, maxScale = 10f)
    val scaleFactor: Float get() = viewport.scale
    val offsetX: Float get() = viewport.offsetX
    val offsetY: Float get() = viewport.offsetY
    var baseFitScale: Float = 1f
        private set
    private var hasInitializedViewport = false

    // Async image decoder cache for embedded PageImageItem bitmaps
    private val imageLoader = Executors.newSingleThreadExecutor { r ->
        Thread(r, "saber-image-loader").apply { isDaemon = true }
    }
    private val imageBitmapCache = object : LruCache<String, Bitmap>(24 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }
    private val pendingImageLoads = mutableSetOf<String>()

    // Native fling momentum for smooth continuous page scrolling
    private val scroller = OverScroller(context)
    private var velocityTracker: VelocityTracker? = null
    private var lastFlingX = 0
    private var lastFlingY = 0
    private var lastNotifiedActivePage = 0

    // View hierarchy
    private val inProgressStrokesView: InProgressStrokesView?
    private val vectorCanvasView: VectorInkLayerView
    private val predictor: MotionEventPredictor?
    private val mainHandler = Handler(Looper.getMainLooper())

    // Active stroke / tool state
    private var activePointerId: Int = MotionEvent.INVALID_POINTER_ID
    private var activePointerTool: ToolType = ToolType.FOUNTAIN_PEN
    private var activeStrokePageIndex: Int = 0
    private var activeJetpackStrokeId: InProgressStrokeId? = null
    private var jetpackInkNativeAvailable: Boolean = true
    private var activeRawPoints = mutableListOf<StrokePoint>()
    private var activeStabilizer = OneEuroStabilizer(0.35f)
    private var activeStrokeUsedRuler = false
    private var activeRulerSnapPoint: Pair<Float, Float>? = null
    private var activeHoldShape: RecognizedShape? = null
    private var activeSelectionHandle: SelectionHandle = SelectionHandle.NONE
    private var lastDragPageX = 0f
    private var lastDragPageY = 0f
    private var lastHandleDist = 1f
    private var lastHandleAngle = 0f
    private var lassoDownPoint: StrokePoint? = null
    private var lassoMovedDistance = 0f
    private var insertSpaceStartY: Float? = null
    private var insertSpaceCurrentY: Float? = null
    private var shapeStartPoint: StrokePoint? = null
    private var shapeCurrentPoint: StrokePoint? = null
    private var laserTrailPoints = mutableListOf<StrokePoint>()
    private var laserPageIndex = 0
    private var eraserCursorPos: Triple<Int, Float, Float>? = null
    private var eraserHasMutated = false

    // Stylus detection, hover cursor & pro palm-rejection state
    private var hasDetectedStylus = false
    private var stylusSessionLockedOutFingers = false
    private var palmRejectedGesture = false
    private var lastStylusHoverTimeMs = 0L
    private var lastStylusUpTimeMs = 0L
    private var stylusHoverViewPos: Pair<Float, Float>? = null
    private var prevHoverButtonState = 0
    private var prevTouchButtonState = 0
    // Upstream #1692: set while the barrel button is held after a hover
    // edge already fired a non-eraser button action (e.g. UNDO); the
    // held press must not re-resolve as TEMP_ERASER on the next tip-down.
    private var hoverButtonPressConsumed = false

    // Interactive Ruler drag / 2-finger rotate state (strictly body-only for fingers!)
    private var isDraggingRuler = false
    private var rulerDragLastViewX = 0f
    private var rulerDragLastViewY = 0f
    private var rulerTwoFingerPrevAngle = 0f
    private var rulerTwoFingerActive = false

    // Multi-touch pan / pinch / 2-finger undo / 3-finger redo tracking
    private var isPanningOrZooming = false
    private var isSingleFingerPanning = false
    private var lastPanFocusX = 0f
    private var lastPanFocusY = 0f
    private var multiTouchMaxPointers = 0
    private var multiTouchDownTime = 0L
    private var multiTouchMovedDistance = 0f
    private var multiTouchScaleChanged = false

    private val holdToDrawRunnable = Runnable {
        if (!activeStrokeUsedRuler && isDrawingPen(activePointerTool) && activeRawPoints.size >= 4) {
            // 1. Check Notewise-style Circle-to-Lasso (closed loop enclosing existing strokes + brief hold)
            if (toolConfig.circleToLassoEnabled && activePointerTool != ToolType.HIGHLIGHTER) {
                val page = pages.getOrElse(activeStrokePageIndex) { null }
                if (page != null && page.strokes.isNotEmpty()) {
                    val enclosed = CircleToLassoDetector.findEnclosedStrokes(activeRawPoints, page.strokes)
                    if (enclosed.isNotEmpty()) {
                        activeJetpackStrokeId?.let {
                            runCatching { inProgressStrokesView?.cancelStroke(it) }
                            activeJetpackStrokeId = null
                        }
                        activeRawPoints.clear()
                        activeHoldShape = null
                        activePointerId = MotionEvent.INVALID_POINTER_ID
                        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        callbacks?.onCircleToLassoTriggered(activeStrokePageIndex, enclosed)
                        vectorCanvasView.invalidate()
                        return@Runnable
                    }
                }
            }
            // 2. Otherwise check Hold-to-Draw canonical shape snap
            if (toolConfig.holdToDrawEnabled) {
                val recognized = HoldToDrawRecognizer.recognize(activeRawPoints)
                if (recognized != null) {
                    activeHoldShape = recognized
                    activeJetpackStrokeId?.let {
                        runCatching { inProgressStrokesView?.cancelStroke(it) }
                        activeJetpackStrokeId = null
                    }
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    vectorCanvasView.invalidate()
                }
            }
        }
    }

    private val laserFadeRunnable = object : Runnable {
        override fun run() {
            if (laserTrailPoints.isNotEmpty()) {
                val drop = max(1, laserTrailPoints.size / 6)
                repeat(drop) { if (laserTrailPoints.isNotEmpty()) laserTrailPoints.removeAt(0) }
                vectorCanvasView.invalidate()
                if (laserTrailPoints.isNotEmpty()) {
                    mainHandler.postDelayed(this, 32L)
                }
            }
        }
    }

    private val flingRunnable = object : Runnable {
        override fun run() {
            if (scroller.computeScrollOffset()) {
                val dx = (scroller.currX - lastFlingX).toFloat()
                val dy = (scroller.currY - lastFlingY).toFloat()
                lastFlingX = scroller.currX
                lastFlingY = scroller.currY
                viewport.panBy(dx, dy)
                viewport.clampToDocument(width.toFloat(), height.toFloat(), pageLayout.totalBounds, topMarginPx = topOffsetPx())
                notifyViewportAndActivePage()
                vectorCanvasView.invalidate()
                postOnAnimation(this)
            }
        }
    }

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                if (zoomLocked || isDraggingRuler || stylusSessionLockedOutFingers) return false
                // A symmetric pinch keeps focus stationary, so focus travel
                // alone cannot distinguish zoom from a 2-finger tap.
                // Any real scale change must veto tap-undo (#643/#1020).
                if (kotlin.math.abs(detector.scaleFactor - 1f) > 0.01f) {
                    multiTouchScaleChanged = true
                }
                viewport.zoomAround(detector.focusX, detector.focusY, detector.scaleFactor)
                viewport.clampToDocument(width.toFloat(), height.toFloat(), pageLayout.totalBounds, topMarginPx = topOffsetPx())
                notifyViewportAndActivePage()
                vectorCanvasView.invalidate()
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
        vectorCanvasView = VectorInkLayerView(context).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        }
        addView(vectorCanvasView)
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
        removeCallbacks(flingRunnable)
        velocityTracker?.recycle()
        velocityTracker = null
        imageLoader.shutdownNow()
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (!hasInitializedViewport && w > 0 && h > 0) {
            fitPageToWidth(w.toFloat())
            hasInitializedViewport = true
        }
    }

    fun getPageLayout(): MultiPageLayout = pageLayout

    private fun topOffsetPx(viewWidth: Float = width.toFloat()): Float {
        val d = resources.displayMetrics.density.coerceAtLeast(1f)
        val isCompact = viewWidth > 0f && (viewWidth / d) < 600f
        return (if (isCompact) 82f else 74f) * d
    }

    fun fitPageToWidth(viewWidth: Float = width.toFloat()) {
        val target = pages.getOrElse(currentPageIndex) { pages.firstOrNull() ?: return }
        if (viewWidth <= 0f || target.width <= 0f) return
        val d = resources.displayMetrics.density.coerceAtLeast(1f)
        val topOffset = topOffsetPx(viewWidth)
        val marginPx = 16f * d
        viewport.fitPageToWidth(viewWidth = viewWidth, pageWidth = target.width, horizontalMargin = marginPx, topOffset = topOffset)
        baseFitScale = viewport.scale.coerceAtLeast(0.1f)
        if (currentPageIndex > 0) {
            viewport.scrollToPage(viewWidth, pageLayout.placementOf(currentPageIndex), topPadding = topOffset)
        }
        notifyViewportAndActivePage()
        vectorCanvasView.invalidate()
    }

    fun scrollToPage(pageIndex: Int) {
        if (width <= 0 || pageIndex !in pages.indices) return
        stopFling()
        currentPageIndex = pageIndex
        lastNotifiedActivePage = pageIndex
        viewport.scrollToPage(width.toFloat(), pageLayout.placementOf(pageIndex), topPadding = topOffsetPx())
        notifyViewportAndActivePage()
        vectorCanvasView.invalidate()
    }

    fun zoomToScale(targetScale: Float, focusDocX: Float? = null, focusDocY: Float? = null) {
        val clamped = targetScale.coerceIn(viewport.minScale, viewport.maxScale)
        if (focusDocX != null && focusDocY != null && width > 0 && height > 0) {
            val nextOx = width * 0.5f - focusDocX * clamped
            val nextOy = height * 0.5f - focusDocY * clamped
            viewport.setTransform(clamped, nextOx, nextOy)
        } else {
            val fx = width * 0.5f
            val fy = height * 0.5f
            viewport.zoomAround(fx, fy, clamped / viewport.scale)
        }
        notifyViewportAndActivePage()
        vectorCanvasView.invalidate()
    }

    fun resetZoom() = fitPageToWidth()

    fun updateState(
        documentPages: List<NotePage>,
        mode: CanvasMode,
        activePageIndex: Int,
        pdfPageBitmaps: Map<Int, Bitmap>,
        toolConfiguration: ToolConfiguration,
        invertDark: Boolean,
        selectedIds: Set<String>,
        selectedOnPageIndex: Int,
        ruler: RulerState,
        isZoomboxVisible: Boolean,
        zoomboxRect: RectBounds,
        twoFingerUndo: Boolean,
        isZoomLocked: Boolean,
        surroundColor: Int,
        accentColor: Int = primaryAccentColor,
        pillColor: Int = pillSurfaceColor,
        readOnlyMode: Boolean = false,
        isLoaded: Boolean = true,
    ) {
        val pagesChanged = pages !== documentPages || canvasMode != mode
        val visualChanged = pagesChanged ||
            pdfBitmaps !== pdfPageBitmaps ||
            invertForDarkMode != invertDark ||
            isReadOnlyMode != readOnlyMode ||
            selectedStrokeIds != selectedIds ||
            selectedPageIndex != selectedOnPageIndex ||
            rulerState != ruler ||
            zoomboxVisible != isZoomboxVisible ||
            zoomboxRegion != zoomboxRect ||
            canvasSurroundColor != surroundColor ||
            toolConfig != toolConfiguration

        pages = documentPages.ifEmpty { listOf(NotePage(0)) }
        canvasMode = mode
        currentPageIndex = activePageIndex.coerceIn(0, pages.lastIndex)
        if (pagesChanged) {
            pageLayout = MultiPageLayout(pages, canvasMode)
            preloadPageImages()
        }
        pdfBitmaps = pdfPageBitmaps
        toolConfig = toolConfiguration
        invertForDarkMode = invertDark
        isReadOnlyMode = readOnlyMode
        isDocumentLoaded = isLoaded
        selectedStrokeIds = selectedIds
        selectedPageIndex = selectedOnPageIndex.coerceIn(0, pages.lastIndex)
        if (!isDraggingRuler) {
            rulerState = ruler
        }
        zoomboxVisible = isZoomboxVisible
        zoomboxRegion = zoomboxRect
        twoFingerUndoEnabled = twoFingerUndo
        zoomLocked = isZoomLocked
        canvasSurroundColor = surroundColor
        primaryAccentColor = accentColor
        pillSurfaceColor = pillColor

        if (visualChanged) {
            vectorCanvasView.invalidate()
        }
    }

    private fun preloadPageImages() {
        for (page in pages) {
            for (img in page.images) {
                if (imageBitmapCache.get(img.localPath) == null && pendingImageLoads.add(img.localPath)) {
                    imageLoader.execute {
                        val file = File(img.localPath)
                        if (file.exists()) {
                            runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()?.let { bmp ->
                                imageBitmapCache.put(img.localPath, bmp)
                                mainHandler.post { vectorCanvasView.invalidate() }
                            }
                        }
                        mainHandler.post { pendingImageLoads.remove(img.localPath) }
                    }
                }
            }
        }
    }

    private fun isStylusPointer(event: MotionEvent, index: Int): Boolean {
        if (index !in 0 until event.pointerCount) return false
        val tt = event.getToolType(index)
        if (tt == MotionEvent.TOOL_TYPE_STYLUS || tt == MotionEvent.TOOL_TYPE_ERASER) return true
        if (tt == MotionEvent.TOOL_TYPE_UNKNOWN && event.isFromSource(InputDevice.SOURCE_STYLUS)) return true
        return false
    }

    private fun findStylusPointerIndex(event: MotionEvent): Int {
        if (activePointerId != MotionEvent.INVALID_POINTER_ID) {
            val activeIdx = event.findPointerIndex(activePointerId)
            if (activeIdx >= 0 && isStylusPointer(event, activeIdx)) return activeIdx
        }
        for (i in 0 until event.pointerCount) {
            if (isStylusPointer(event, i)) return i
        }
        return -1
    }

    private fun markStylusDetected() {
        if (!hasDetectedStylus) {
            hasDetectedStylus = true
            if (toolConfig.autoDetectStylus && toolConfig.oneFingerMode == OneFingerMode.DRAW) {
                callbacks?.onStylusAutoDetected()
            }
        }
    }

    private fun resolveStylusTool(event: MotionEvent, stylusIdx: Int): ToolType? {
        if (isReadOnlyMode) return null
        val hardwareType = event.getToolType(stylusIdx)
        if (hardwareType == MotionEvent.TOOL_TYPE_ERASER) {
            return when (toolConfig.stylusTailAction) {
                StylusTailAction.ERASER -> ToolType.ERASER
                StylusTailAction.LASSO -> ToolType.LASSO
                StylusTailAction.HIGHLIGHTER -> ToolType.HIGHLIGHTER
                StylusTailAction.NONE -> null
            }
        }
        if ((event.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY) != 0 && !hoverButtonPressConsumed) {
            return when (toolConfig.stylusHoldAction) {
                StylusHoldAction.TEMP_ERASER -> ToolType.ERASER
                StylusHoldAction.TEMP_LASSO -> ToolType.LASSO
                StylusHoldAction.NONE -> toolConfig.activeTool
            }
        }
        return toolConfig.activeTool
    }

    override fun onHoverEvent(event: MotionEvent): Boolean {
        val isStylusHover = isStylusPointer(event, 0) || event.isFromSource(InputDevice.SOURCE_STYLUS)
        if (!isStylusHover) return super.onHoverEvent(event)

        markStylusDetected()

        // Handle stylus barrel button click transitions while hovering
        val buttons = event.buttonState
        val newlyPressed = buttons and prevHoverButtonState.inv()
        prevHoverButtonState = buttons
        if ((buttons and MotionEvent.BUTTON_STYLUS_PRIMARY) == 0) hoverButtonPressConsumed = false
        if ((newlyPressed and MotionEvent.BUTTON_STYLUS_PRIMARY) != 0 &&
            toolConfig.stylusPrimaryAction != StylusButtonAction.NONE
        ) {
            callbacks?.onStylusButtonAction(toolConfig.stylusPrimaryAction)
            hoverButtonPressConsumed = true
        } else if ((newlyPressed and MotionEvent.BUTTON_STYLUS_SECONDARY) != 0 &&
            toolConfig.stylusSecondaryAction != StylusButtonAction.NONE
        ) {
            callbacks?.onStylusButtonAction(toolConfig.stylusSecondaryAction)
        }

        when (event.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> {
                lastStylusHoverTimeMs = SystemClock.uptimeMillis()
                stylusHoverViewPos = event.x to event.y
                if (toolConfig.stylusHoverCursorEnabled) {
                    vectorCanvasView.invalidate()
                }
            }
            MotionEvent.ACTION_HOVER_EXIT -> {
                lastStylusHoverTimeMs = SystemClock.uptimeMillis()
                stylusHoverViewPos = null
                prevHoverButtonState = 0
                if (toolConfig.stylusHoverCursorEnabled) {
                    vectorCanvasView.invalidate()
                }
            }
        }
        return true
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        // Upstream #907: while openNote() is still loading, ink input must
        // not start a stroke that the late load then overwrites.
        if (!isDocumentLoaded) return false
        predictor?.record(event)
        val actionMasked = event.actionMasked
        val pointerCount = event.pointerCount

        if (actionMasked == MotionEvent.ACTION_DOWN) {
            parent?.requestDisallowInterceptTouchEvent(true)
            stopFling()
            callbacks?.onCanvasTouchStarted()
        }

        // =========================================================================
        // PRIORITY 1: TRUE MULTI-POINTER STYLUS PRIORITY & CONTINUOUS PALM SUPPORT
        // Even if the user's palm rests on glass BEFORE, DURING, or AFTER stylus
        // touches (pointerCount >= 2 with palm + stylus), Stylus ALWAYS wins cleanly!
        // =========================================================================
        val stylusIdx = findStylusPointerIndex(event)
        if (stylusIdx >= 0) {
            markStylusDetected()
            stylusHoverViewPos = null
            palmRejectedGesture = false

            // Abort any accidental palm pan/zoom/ruler drag started milliseconds before stylus landed
            if (isSingleFingerPanning) {
                stopFling()
                velocityTracker?.recycle()
                velocityTracker = null
                isSingleFingerPanning = false
            }
            if (isPanningOrZooming) {
                isPanningOrZooming = false
                multiTouchMaxPointers = 0
                multiTouchDownTime = 0L
                multiTouchMovedDistance = 0f
            }
            if (isDraggingRuler) {
                isDraggingRuler = false
                rulerTwoFingerActive = false
            }

            stylusSessionLockedOutFingers = true
            handleStylusTouchEvent(event, stylusIdx)
            if (actionMasked == MotionEvent.ACTION_UP || actionMasked == MotionEvent.ACTION_CANCEL) {
                stylusSessionLockedOutFingers = false
            }
            return true
        }

        // =========================================================================
        // PRIORITY 2: LINGERING PALM LOCKOUT
        // After stylus lifts while user's wrist stays resting on glass, swallow the
        // remaining palm contact until all touches lift so it never jumps the page!
        // =========================================================================
        if (stylusSessionLockedOutFingers) {
            if (actionMasked == MotionEvent.ACTION_UP || actionMasked == MotionEvent.ACTION_CANCEL) {
                stylusSessionLockedOutFingers = false
            }
            return true
        }

        // =========================================================================
        // PRIORITY 3: HOVER / LARGE-PALM REJECTION (when Palm Rejection enabled)
        // =========================================================================
        if (toolConfig.palmRejectionEnabled && pointerCount == 1 && actionMasked == MotionEvent.ACTION_DOWN) {
            val now = SystemClock.uptimeMillis()
            val d = resources.displayMetrics.density.coerceAtLeast(1f)
            val stylusActivelyHovering = stylusHoverViewPos != null
            val largePalmContact = (now - lastStylusUpTimeMs) < 180L && event.touchMajor > (44f * d)
            if (stylusActivelyHovering || largePalmContact) {
                val (dx, dy) = viewport.viewToPage(event.x, event.y)
                val onFooter = pageLayout.addPageFooterRect()?.contains(dx, dy) == true
                val onRuler = rulerState.visible && rulerState.containsBodyPoint(dx, dy)
                if (!onFooter && !onRuler) {
                    palmRejectedGesture = true
                    return true
                }
            }
        }
        if (palmRejectedGesture) {
            if (actionMasked == MotionEvent.ACTION_UP || actionMasked == MotionEvent.ACTION_CANCEL) {
                palmRejectedGesture = false
            }
            return true
        }

        // =========================================================================
        // PRIORITY 4: INTERACTIVE RULER BODY DRAG / 2-FINGER ROTATE (Fingers only!)
        // =========================================================================
        if (isDraggingRuler) {
            handleRulerGesture(event)
            return true
        }

        if (actionMasked == MotionEvent.ACTION_POINTER_DOWN && pointerCount == 2 && rulerState.visible) {
            val (fx, fy) = focusPoint(event)
            val (docFx, docFy) = viewport.viewToPage(fx, fy)
            if (rulerState.containsBodyPoint(docFx, docFy, edgeMargin = -24f)) {
                cancelActiveDrawing(event)
                isSingleFingerPanning = false
                isDraggingRuler = true
                rulerTwoFingerActive = true
                rulerDragLastViewX = fx
                rulerDragLastViewY = fy
                rulerTwoFingerPrevAngle = atan2(
                    (event.getY(1) - event.getY(0)).toDouble(),
                    (event.getX(1) - event.getX(0)).toDouble(),
                ).toFloat()
                return true
            }
        }

        // =========================================================================
        // PRIORITY 5: 2+ FINGERS CONTINUOUS PAN + PINCH-ZOOM + 2F UNDO / 3F REDO
        // Strictly fingers only — works EVEN WHEN Pen tool & Finger-Draw are active!
        // =========================================================================
        scaleDetector.onTouchEvent(event)

        if (pointerCount >= 2) {
            when (actionMasked) {
                MotionEvent.ACTION_POINTER_DOWN -> {
                    cancelActiveDrawing(event)
                    stopFling()
                    velocityTracker?.recycle()
                    velocityTracker = null
                    isSingleFingerPanning = false
                    isPanningOrZooming = true
                    multiTouchMaxPointers = max(multiTouchMaxPointers, pointerCount)
                    if (multiTouchDownTime == 0L) {
                        multiTouchDownTime = event.eventTime
                        multiTouchMovedDistance = 0f
                        multiTouchScaleChanged = false
                    }
                    val (fx, fy) = focusPoint(event)
                    lastPanFocusX = fx
                    lastPanFocusY = fy
                }
                MotionEvent.ACTION_MOVE -> {
                    if (isPanningOrZooming) {
                        val (fx, fy) = focusPoint(event)
                        val dx = fx - lastPanFocusX
                        val dy = fy - lastPanFocusY
                        multiTouchMovedDistance += hypot(dx, dy)
                        viewport.panBy(dx, dy)
                        viewport.clampToDocument(width.toFloat(), height.toFloat(), pageLayout.totalBounds, topMarginPx = topOffsetPx())
                        lastPanFocusX = fx
                        lastPanFocusY = fy
                        notifyViewportAndActivePage()
                        vectorCanvasView.invalidate()
                    }
                }
                MotionEvent.ACTION_POINTER_UP -> {
                    // Re-anchor focus to the remaining fingers so lifting 1 finger never jumps!
                    val (remFx, remFy) = focusPointExcluding(event, event.actionIndex)
                    lastPanFocusX = remFx
                    lastPanFocusY = remFy
                }
            }
            return true
        }

        if (isPanningOrZooming) {
            when (actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    // Smooth 1-finger follow-through if user lifted 1 of 2 fingers mid-pan
                    val dx = event.x - lastPanFocusX
                    val dy = event.y - lastPanFocusY
                    multiTouchMovedDistance += hypot(dx, dy)
                    viewport.panBy(dx, dy)
                    viewport.clampToDocument(width.toFloat(), height.toFloat(), pageLayout.totalBounds, topMarginPx = topOffsetPx())
                    lastPanFocusX = event.x
                    lastPanFocusY = event.y
                    notifyViewportAndActivePage()
                    vectorCanvasView.invalidate()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    // Upstream #643/#1020: a real pinch (scale changed) or a
                    // system CANCEL is never a deliberate 2-finger tap-undo.
                    val elapsed = event.eventTime - multiTouchDownTime
                    val tapSlop = 28f * resources.displayMetrics.density.coerceAtLeast(1f)
                    if (actionMasked == MotionEvent.ACTION_UP &&
                        twoFingerUndoEnabled &&
                        !multiTouchScaleChanged &&
                        elapsed < 280L &&
                        multiTouchMovedDistance < tapSlop
                    ) {
                        if (multiTouchMaxPointers == 2) callbacks?.onTwoFingerTapUndo()
                        else if (multiTouchMaxPointers >= 3) callbacks?.onThreeFingerTapRedo()
                    }
                    isPanningOrZooming = false
                    multiTouchMaxPointers = 0
                    multiTouchDownTime = 0L
                    multiTouchMovedDistance = 0f
                    multiTouchScaleChanged = false
                }
            }
            return true
        }

        // =========================================================================
        // PRIORITY 6: SINGLE FINGER (Respects Read-Only, Hand/Pan & OneFingerMode!)
        // =========================================================================
        val (docX, docY) = viewport.viewToPage(event.x, event.y)

        if (actionMasked == MotionEvent.ACTION_DOWN) {
            pageLayout.addPageFooterRect()?.let { footer ->
                if (!isReadOnlyMode && footer.contains(docX, docY)) {
                    callbacks?.onAddPageRequested()
                    return true
                }
            }
            if (!isReadOnlyMode && rulerState.visible && rulerState.containsBodyPoint(docX, docY)) {
                isDraggingRuler = true
                rulerTwoFingerActive = false
                rulerDragLastViewX = event.x
                rulerDragLastViewY = event.y
                return true
            }
            // In Read-Only / Scroll / Hand mode, tapping a Study Tape still flips it for active recall!
            val fingerIsScrollingOrReading = isReadOnlyMode ||
                toolConfig.activeTool == ToolType.HAND_PAN ||
                toolConfig.oneFingerMode != OneFingerMode.DRAW
            if (fingerIsScrollingOrReading) {
                val (hitPageIdx, lx, ly) = pageLayout.hitTestPage(docX, docY)
                val tappedTape = pages.getOrNull(hitPageIdx)?.studyTapes?.firstOrNull { it.bounds.contains(lx, ly) }
                if (tappedTape != null) {
                    callbacks?.onStudyTapeTapped(hitPageIdx, tappedTape.id)
                    return true
                }
            }
        }

        val shouldPanWithSingleFinger = isReadOnlyMode ||
            toolConfig.activeTool == ToolType.HAND_PAN ||
            toolConfig.oneFingerMode == OneFingerMode.SCROLL
        if (shouldPanWithSingleFinger) {
            handleSingleFingerPanWithFling(event)
            return true
        }

        if (toolConfig.oneFingerMode == OneFingerMode.IGNORE) {
            return true
        }

        // Single-finger Drawing / Tool Interaction (OneFingerMode.DRAW)
        val effectiveTool = toolConfig.activeTool
        dispatchToolPointerEvent(event, pointerIndex = 0, tool = effectiveTool)
        return true
    }

    /**
     * Handles the active stylus pointer cleanly even when 1+ resting palm pointers are simultaneously
     * present in [event] (supports ACTION_DOWN, ACTION_POINTER_DOWN, ACTION_MOVE, ACTION_POINTER_UP,
     * ACTION_UP, and ACTION_CANCEL!).
     */
    private fun handleStylusTouchEvent(event: MotionEvent, stylusIdx: Int) {
        val actionMasked = event.actionMasked
        val actionIdx = event.actionIndex
        val stylusPointerId = event.getPointerId(stylusIdx)

        // Stylus in Read-Only mode scrolls smoothly or taps Study Tapes
        if (isReadOnlyMode) {
            if (actionMasked == MotionEvent.ACTION_DOWN || (actionMasked == MotionEvent.ACTION_POINTER_DOWN && actionIdx == stylusIdx)) {
                val (docX, docY) = viewport.viewToPage(event.getX(stylusIdx), event.getY(stylusIdx))
                val (hitPageIdx, lx, ly) = pageLayout.hitTestPage(docX, docY)
                val tappedTape = pages.getOrNull(hitPageIdx)?.studyTapes?.firstOrNull { it.bounds.contains(lx, ly) }
                if (tappedTape != null) {
                    callbacks?.onStudyTapeTapped(hitPageIdx, tappedTape.id)
                    return
                }
            }
            handleSingleFingerPanWithFling(event, pointerIndex = stylusIdx)
            return
        }

        val isStylusDownAction = actionMasked == MotionEvent.ACTION_DOWN ||
            (actionMasked == MotionEvent.ACTION_POINTER_DOWN && actionIdx == stylusIdx)
        val isStylusUpAction = actionMasked == MotionEvent.ACTION_UP ||
            (actionMasked == MotionEvent.ACTION_POINTER_UP && actionIdx == stylusIdx)

        if (isStylusDownAction) {
            val resolvedTool = resolveStylusTool(event, stylusIdx) ?: return
            if (resolvedTool == ToolType.HAND_PAN) {
                activePointerId = stylusPointerId
                activePointerTool = ToolType.HAND_PAN
                handleSingleFingerPanWithFling(event, pointerIndex = stylusIdx)
                return
            }
            requestUnbufferedDispatch(event)
            prevTouchButtonState = event.buttonState
            activePointerId = stylusPointerId
            activePointerTool = resolvedTool
            val (docX, docY) = viewport.viewToPage(event.getX(stylusIdx), event.getY(stylusIdx))
            val (hitPageIdx, localX, localY) = pageLayout.hitTestPage(docX, docY)
            activeStrokePageIndex = hitPageIdx
            handlePrimaryDown(event, stylusIdx, resolvedTool, hitPageIdx, localX, localY, docX, docY)
            return
        }

        // If stylus was already down and another palm pointer went down/up, ignore the palm transition!
        if (actionMasked == MotionEvent.ACTION_POINTER_DOWN || (actionMasked == MotionEvent.ACTION_POINTER_UP && actionIdx != stylusIdx)) {
            return
        }

        if (activePointerTool == ToolType.HAND_PAN && activePointerId == stylusPointerId) {
            handleSingleFingerPanWithFling(event, pointerIndex = stylusIdx)
            if (isStylusUpAction || actionMasked == MotionEvent.ACTION_CANCEL) {
                activePointerId = MotionEvent.INVALID_POINTER_ID
                lastStylusUpTimeMs = SystemClock.uptimeMillis()
            }
            return
        }
        when {

            actionMasked == MotionEvent.ACTION_MOVE -> {
                if (activePointerId == stylusPointerId) {
                    // Upstream #1410: pressing the barrel button after
                    // tip-down must switch to erase mid-stroke instead of
                    // silently continuing to draw with the tool cached at DOWN.
                    val newlyPressed = event.buttonState and prevTouchButtonState.inv()
                    prevTouchButtonState = event.buttonState
                    if ((event.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY) == 0) hoverButtonPressConsumed = false
                    val wantsErase = (newlyPressed and MotionEvent.BUTTON_STYLUS_PRIMARY) != 0 &&
                        !hoverButtonPressConsumed &&
                        toolConfig.stylusHoldAction == StylusHoldAction.TEMP_ERASER
                    if (wantsErase && activePointerTool != ToolType.ERASER) {
                        cancelActiveDrawing(event)
                        activePointerTool = ToolType.ERASER
                        eraserHasMutated = false
                        val (eDocX, eDocY) = viewport.viewToPage(event.getX(stylusIdx), event.getY(stylusIdx))
                        val (ePage, eLocalX, eLocalY) = pageLayout.hitTestPage(eDocX, eDocY)
                        activeStrokePageIndex = ePage
                        eraserCursorPos = Triple(ePage, eLocalX, eLocalY)
                        performEraseStep(ePage, eLocalX, eLocalY)
                        vectorCanvasView.invalidate()
                        return
                    }
                    handlePrimaryMove(event, stylusIdx, activePointerTool)
                }
            }
            isStylusUpAction -> {
                if (activePointerId == stylusPointerId) {
                    val isCanceled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        (event.flags and MotionEvent.FLAG_CANCELED) != 0
                    if (isCanceled) {
                        cancelActiveDrawing(event)
                    } else {
                        val (docX, docY) = viewport.viewToPage(event.getX(stylusIdx), event.getY(stylusIdx))
                        val placement = pageLayout.placementOf(activeStrokePageIndex)
                        val localX = docX - placement.bounds.left
                        val localY = docY - placement.bounds.top
                        handlePrimaryUp(event, activePointerTool, activeStrokePageIndex, localX, localY)
                    }
                    activePointerId = MotionEvent.INVALID_POINTER_ID
                    lastStylusUpTimeMs = SystemClock.uptimeMillis()
                }
            }
            actionMasked == MotionEvent.ACTION_CANCEL -> {
                cancelActiveDrawing(event)
                activePointerId = MotionEvent.INVALID_POINTER_ID
                lastStylusUpTimeMs = SystemClock.uptimeMillis()
            }
        }
    }

    private fun dispatchToolPointerEvent(event: MotionEvent, pointerIndex: Int, tool: ToolType) {
        val (docX, docY) = viewport.viewToPage(event.getX(pointerIndex), event.getY(pointerIndex))
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                requestUnbufferedDispatch(event)
                activePointerId = event.getPointerId(pointerIndex)
                activePointerTool = tool
                val (hitPageIdx, localX, localY) = pageLayout.hitTestPage(docX, docY)
                activeStrokePageIndex = hitPageIdx
                handlePrimaryDown(event, pointerIndex, tool, hitPageIdx, localX, localY, docX, docY)
            }
            MotionEvent.ACTION_MOVE -> {
                val idx = event.findPointerIndex(activePointerId)
                if (idx >= 0) {
                    handlePrimaryMove(event, idx, activePointerTool)
                }
            }
            MotionEvent.ACTION_UP -> {
                val isPalmCanceled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    (event.flags and MotionEvent.FLAG_CANCELED) != 0
                if (isPalmCanceled) {
                    cancelActiveDrawing(event)
                } else if (activePointerId != MotionEvent.INVALID_POINTER_ID) {
                    val placement = pageLayout.placementOf(activeStrokePageIndex)
                    val localX = docX - placement.bounds.left
                    val localY = docY - placement.bounds.top
                    handlePrimaryUp(event, activePointerTool, activeStrokePageIndex, localX, localY)
                }
                activePointerId = MotionEvent.INVALID_POINTER_ID
            }
            MotionEvent.ACTION_CANCEL -> {
                cancelActiveDrawing(event)
                activePointerId = MotionEvent.INVALID_POINTER_ID
            }
        }
    }

    private fun handleRulerGesture(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (event.pointerCount >= 2) {
                    rulerTwoFingerActive = true
                    val (fx, fy) = focusPoint(event)
                    rulerDragLastViewX = fx
                    rulerDragLastViewY = fy
                    rulerTwoFingerPrevAngle = atan2(
                        (event.getY(1) - event.getY(0)).toDouble(),
                        (event.getX(1) - event.getX(0)).toDouble(),
                    ).toFloat()
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount >= 2) {
                    val (fx, fy) = focusPoint(event)
                    val dxDoc = (fx - rulerDragLastViewX) / scaleFactor
                    val dyDoc = (fy - rulerDragLastViewY) / scaleFactor
                    rulerDragLastViewX = fx
                    rulerDragLastViewY = fy

                    val curAngle = atan2(
                        (event.getY(1) - event.getY(0)).toDouble(),
                        (event.getX(1) - event.getX(0)).toDouble(),
                    ).toFloat()
                    val deltaDeg = Math.toDegrees((curAngle - rulerTwoFingerPrevAngle).toDouble()).toFloat()
                    rulerTwoFingerPrevAngle = curAngle

                    val nextDeg = RulerState.snapAngleIfNearMajor(rulerState.angleDegrees + deltaDeg, tolerance = 1.6f)
                    rulerState = rulerState.copy(
                        centerX = rulerState.centerX + dxDoc,
                        centerY = rulerState.centerY + dyDoc,
                        angleDegrees = nextDeg,
                    )
                } else {
                    val dxDoc = (event.x - rulerDragLastViewX) / scaleFactor
                    val dyDoc = (event.y - rulerDragLastViewY) / scaleFactor
                    rulerDragLastViewX = event.x
                    rulerDragLastViewY = event.y
                    rulerState = rulerState.copy(
                        centerX = rulerState.centerX + dxDoc,
                        centerY = rulerState.centerY + dyDoc,
                    )
                }
                callbacks?.onRulerMoved(rulerState)
                vectorCanvasView.invalidate()
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (event.pointerCount <= 2) {
                    val remainingIdx = if (event.actionIndex == 0) 1 else 0
                    if (remainingIdx < event.pointerCount) {
                        rulerDragLastViewX = event.getX(remainingIdx)
                        rulerDragLastViewY = event.getY(remainingIdx)
                    }
                    rulerTwoFingerActive = false
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                isDraggingRuler = false
                rulerTwoFingerActive = false
                callbacks?.onRulerMoved(rulerState)
            }
        }
    }

    private fun handleSingleFingerPanWithFling(event: MotionEvent, pointerIndex: Int = 0) {
        val px = event.getX(pointerIndex.coerceIn(0, event.pointerCount - 1))
        val py = event.getY(pointerIndex.coerceIn(0, event.pointerCount - 1))
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                stopFling()
                velocityTracker?.recycle()
                velocityTracker = VelocityTracker.obtain().apply { addMovement(event) }
                isSingleFingerPanning = true
                lastPanFocusX = px
                lastPanFocusY = py
            }
            MotionEvent.ACTION_MOVE -> {
                if (!isSingleFingerPanning) return
                velocityTracker?.addMovement(event)
                val dx = px - lastPanFocusX
                val dy = py - lastPanFocusY
                viewport.panBy(dx, dy)
                viewport.clampToDocument(width.toFloat(), height.toFloat(), pageLayout.totalBounds, topMarginPx = topOffsetPx())
                lastPanFocusX = px
                lastPanFocusY = py
                notifyViewportAndActivePage()
                vectorCanvasView.invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                if (isSingleFingerPanning) {
                    velocityTracker?.let { vt ->
                        vt.addMovement(event)
                        vt.computeCurrentVelocity(1000, 9000f)
                        val vx = vt.xVelocity.toInt()
                        val vy = vt.yVelocity.toInt()
                        if (abs(vx) > 220 || abs(vy) > 220) {
                            lastFlingX = 0
                            lastFlingY = 0
                            scroller.fling(0, 0, vx, vy, -4000, 4000, -12000, 12000)
                            postOnAnimation(flingRunnable)
                        }
                    }
                }
                velocityTracker?.recycle()
                velocityTracker = null
                isSingleFingerPanning = false
            }
            MotionEvent.ACTION_CANCEL -> {
                velocityTracker?.recycle()
                velocityTracker = null
                isSingleFingerPanning = false
            }
        }
    }

    private fun stopFling() {
        if (!scroller.isFinished) {
            scroller.abortAnimation()
        }
        removeCallbacks(flingRunnable)
    }

    private fun handlePrimaryDown(
        event: MotionEvent,
        pointerIndex: Int,
        tool: ToolType,
        pageIndex: Int,
        pageX: Float,
        pageY: Float,
        docX: Float,
        docY: Float,
    ) {
        val page = pages.getOrElse(pageIndex) { return }

        // Check tapping an existing study tape first (when not erasing/drawing new tape)
        if (tool != ToolType.ERASER && tool != ToolType.STUDY_TAPE && tool != ToolType.LASSO) {
            val tappedTape = page.studyTapes.firstOrNull { it.bounds.contains(pageX, pageY) }
            if (tappedTape != null) {
                callbacks?.onStudyTapeTapped(pageIndex, tappedTape.id)
                activePointerId = MotionEvent.INVALID_POINTER_ID
                return
            }
        }

        when {
            tool == ToolType.TEXT_BOX || tool == ToolType.STICKY_NOTE -> {
                callbacks?.onTextBoxRequested(pageIndex, pageX, pageY, tool == ToolType.STICKY_NOTE)
                activePointerId = MotionEvent.INVALID_POINTER_ID
            }
            tool == ToolType.TABLE -> {
                callbacks?.onTableRequested(pageIndex, pageX, pageY)
                activePointerId = MotionEvent.INVALID_POINTER_ID
            }
            tool == ToolType.INSERT_SPACE -> {
                insertSpaceStartY = pageY
                insertSpaceCurrentY = pageY
                vectorCanvasView.invalidate()
            }
            tool == ToolType.SHAPES || tool == ToolType.STUDY_TAPE -> {
                val pt = StrokePoint(pageX, pageY, 0.5f, timestampMs = event.eventTime)
                shapeStartPoint = pt
                shapeCurrentPoint = pt
                vectorCanvasView.invalidate()
            }
            tool == ToolType.LASSO -> {
                activeStrokePageIndex = pageIndex
                lassoDownPoint = StrokePoint(pageX, pageY, 0.5f, timestampMs = event.eventTime)
                lassoMovedDistance = 0f
                val selInfo = computeSelectionBoundsWithLock()
                if (selInfo != null && selectedPageIndex == pageIndex) {
                    val (selBounds, isLocked) = selInfo
                    val handle = hitTestSelectionHandle(selBounds, pageX, pageY, isLocked)
                    if (handle != SelectionHandle.NONE) {
                        activeSelectionHandle = handle
                        lastDragPageX = pageX
                        lastDragPageY = pageY
                        lastHandleDist = hypot(pageX - selBounds.centerX, pageY - selBounds.centerY).coerceAtLeast(12f)
                        lastHandleAngle = atan2((pageY - selBounds.centerY).toDouble(), (pageX - selBounds.centerX).toDouble()).toFloat()
                        vectorCanvasView.invalidate()
                        return
                    }
                }
                activeSelectionHandle = SelectionHandle.NONE
                activeRawPoints = mutableListOf(StrokePoint(pageX, pageY, 0.5f, timestampMs = event.eventTime))
                vectorCanvasView.invalidate()
            }
            tool == ToolType.ERASER -> {
                eraserHasMutated = false
                eraserCursorPos = Triple(pageIndex, pageX, pageY)
                performEraseStep(pageIndex, pageX, pageY)
                vectorCanvasView.invalidate()
            }
            tool == ToolType.LASER_POINTER -> {
                mainHandler.removeCallbacks(laserFadeRunnable)
                laserPageIndex = pageIndex
                laserTrailPoints = mutableListOf(StrokePoint(pageX, pageY, 0.5f, timestampMs = event.eventTime))
                vectorCanvasView.invalidate()
            }
            isDrawingPen(tool) -> {
                activeHoldShape = null
                activeStabilizer = OneEuroStabilizer(toolConfig.stabilization)
                val snappedDoc = rulerState.snapPointIfNearEdge(docX, docY)
                activeStrokeUsedRuler = snappedDoc != null
                activeRulerSnapPoint = snappedDoc

                val placement = pageLayout.placementOf(pageIndex)
                val targetX = if (snappedDoc != null) snappedDoc.first - placement.bounds.left else pageX
                val targetY = if (snappedDoc != null) snappedDoc.second - placement.bounds.top else pageY
                val (fx, fy) = if (snappedDoc != null) targetX to targetY else activeStabilizer.filter(targetX, targetY, event.eventTime)
                val pressure = event.getPressure(pointerIndex).coerceIn(0.05f, 1f)
                val tilt = event.getAxisValue(MotionEvent.AXIS_TILT, pointerIndex)
                val orient = event.getAxisValue(MotionEvent.AXIS_ORIENTATION, pointerIndex)
                activeRawPoints = mutableListOf(StrokePoint(fx, fy, pressure, tilt, orient, event.eventTime))

                // Use Jetpack Ink 1.0 (~4ms front-buffered wet ink) for fast freehand solid strokes
                // when fastLatencyMode is enabled, ruler is not snapping & stabilization isn't heavy.
                val useJetpackWet = toolConfig.fastLatencyMode &&
                    !activeStrokeUsedRuler &&
                    jetpackInkNativeAvailable &&
                    toolConfig.lineStyle == LineStyle.SOLID &&
                    toolConfig.stabilization <= 0.45f
                if (useJetpackWet) {
                    val colorInt = resolveWetColor(tool)
                    val brushSize = if (tool == ToolType.HIGHLIGHTER) toolConfig.highlighterSize else toolConfig.strokeSize
                    activeJetpackStrokeId = runCatching {
                        val brush = CreativeBrushShaders.createJetpackInkBrush(
                            toolType = tool,
                            colorIntArgb = colorInt,
                            size = (brushSize * scaleFactor).coerceAtLeast(1.5f),
                            lineStyle = toolConfig.lineStyle,
                        )
                        inProgressStrokesView?.startStroke(
                            event = event,
                            pointerId = activePointerId,
                            brush = brush,
                        )
                    }.onFailure { err ->
                        if (err is UnsatisfiedLinkError || err is NoClassDefFoundError) {
                            jetpackInkNativeAvailable = false
                        }
                    }.getOrNull()
                } else {
                    activeJetpackStrokeId = null
                }
                scheduleHoldToDraw()
                vectorCanvasView.invalidate()
            }
        }
    }

    private fun handlePrimaryMove(event: MotionEvent, pointerIndex: Int, tool: ToolType) {
        val (docX, docY) = viewport.viewToPage(event.getX(pointerIndex), event.getY(pointerIndex))
        val placement = pageLayout.placementOf(activeStrokePageIndex)
        val pageX = docX - placement.bounds.left
        val pageY = docY - placement.bounds.top

        when {
            tool == ToolType.INSERT_SPACE -> {
                insertSpaceCurrentY = pageY
                vectorCanvasView.invalidate()
            }
            tool == ToolType.SHAPES || tool == ToolType.STUDY_TAPE -> {
                shapeCurrentPoint = StrokePoint(pageX, pageY, 0.5f, timestampMs = event.eventTime)
                vectorCanvasView.invalidate()
            }
            tool == ToolType.LASSO -> {
                lassoDownPoint?.let { down ->
                    lassoMovedDistance = max(lassoMovedDistance, hypot(pageX - down.x, pageY - down.y))
                }
                if (activeSelectionHandle != SelectionHandle.NONE) {
                    val selInfo = computeSelectionBoundsWithLock()
                    if (selInfo != null && !selInfo.second) {
                        val sel = selInfo.first
                        when (activeSelectionHandle) {
                            SelectionHandle.BODY -> {
                                val dx = pageX - lastDragPageX
                                val dy = pageY - lastDragPageY
                                lastDragPageX = pageX
                                lastDragPageY = pageY
                                callbacks?.onSelectionDragged(dx, dy)
                            }
                            SelectionHandle.TOP_LEFT, SelectionHandle.TOP_RIGHT,
                            SelectionHandle.BOTTOM_LEFT, SelectionHandle.BOTTOM_RIGHT -> {
                                val dist = hypot(pageX - sel.centerX, pageY - sel.centerY).coerceAtLeast(16f)
                                val scaleDelta = (dist / lastHandleDist).coerceIn(0.85f, 1.18f)
                                lastHandleDist = dist
                                callbacks?.onSelectionTransformed(scaleDelta, 0f)
                            }
                            SelectionHandle.ROTATE -> {
                                val angle = atan2((pageY - sel.centerY).toDouble(), (pageX - sel.centerX).toDouble()).toFloat()
                                val deltaRad = angle - lastHandleAngle
                                lastHandleAngle = angle
                                callbacks?.onSelectionTransformed(1f, deltaRad)
                            }
                            SelectionHandle.NONE -> Unit
                        }
                    }
                } else {
                    activeRawPoints.add(StrokePoint(pageX, pageY, 0.5f, timestampMs = event.eventTime))
                }
                vectorCanvasView.invalidate()
            }
            tool == ToolType.ERASER -> {
                val (hitPageIdx, localX, localY) = pageLayout.hitTestPage(docX, docY)
                activeStrokePageIndex = hitPageIdx
                eraserCursorPos = Triple(hitPageIdx, localX, localY)
                for (h in 0 until event.historySize) {
                    val (hDocX, hDocY) = viewport.viewToPage(event.getHistoricalX(pointerIndex, h), event.getHistoricalY(pointerIndex, h))
                    val (hp, hx, hy) = pageLayout.hitTestPage(hDocX, hDocY)
                    performEraseStep(hp, hx, hy)
                }
                performEraseStep(hitPageIdx, localX, localY)
                vectorCanvasView.invalidate()
            }
            tool == ToolType.LASER_POINTER -> {
                if (toolConfig.laserMode == LaserMode.DOT) {
                    laserTrailPoints = mutableListOf(StrokePoint(pageX, pageY, 0.5f, timestampMs = event.eventTime))
                } else {
                    laserTrailPoints.add(StrokePoint(pageX, pageY, 0.5f, timestampMs = event.eventTime))
                    if (laserTrailPoints.size > 40) laserTrailPoints.removeAt(0)
                }
                vectorCanvasView.invalidate()
            }
            isDrawingPen(tool) -> {
                if (activeHoldShape != null) {
                    val origin = activeRawPoints.firstOrNull() ?: return
                    val currentPt = StrokePoint(pageX, pageY, 0.5f, timestampMs = event.eventTime)
                    activeHoldShape = activeHoldShape?.let { shape ->
                        RecognizedShape(
                            kind = shape.kind,
                            canonicalPoints = HoldToDrawRecognizer.generateShapePoints(shape.kind, origin, currentPt),
                        )
                    }
                    vectorCanvasView.invalidate()
                    return
                }

                for (h in 0 until event.historySize) {
                    val (hDocX, hDocY) = viewport.viewToPage(event.getHistoricalX(pointerIndex, h), event.getHistoricalY(pointerIndex, h))
                    appendDrawingSample(
                        docX = hDocX,
                        docY = hDocY,
                        placement = placement,
                        pressure = event.getHistoricalPressure(pointerIndex, h),
                        tilt = event.getHistoricalAxisValue(MotionEvent.AXIS_TILT, pointerIndex, h),
                        orient = event.getHistoricalAxisValue(MotionEvent.AXIS_ORIENTATION, pointerIndex, h),
                        timestampMs = event.getHistoricalEventTime(h),
                    )
                }
                appendDrawingSample(
                    docX = docX,
                    docY = docY,
                    placement = placement,
                    pressure = event.getPressure(pointerIndex),
                    tilt = event.getAxisValue(MotionEvent.AXIS_TILT, pointerIndex),
                    orient = event.getAxisValue(MotionEvent.AXIS_ORIENTATION, pointerIndex),
                    timestampMs = event.eventTime,
                )

                activeJetpackStrokeId?.let { id ->
                    val predicted = predictor?.predict()
                    runCatching {
                        inProgressStrokesView?.addToStroke(event, activePointerId, id, predicted)
                    }
                    predicted?.recycle()
                } ?: vectorCanvasView.invalidate()

                val prev = activeRawPoints.getOrNull(activeRawPoints.lastIndex - 1)
                if (prev == null || hypot(pageX - prev.x, pageY - prev.y) > 4f) {
                    scheduleHoldToDraw()
                }
            }
        }
    }

    private fun handlePrimaryUp(event: MotionEvent, tool: ToolType, pageIndex: Int, pageX: Float, pageY: Float) {
        mainHandler.removeCallbacks(holdToDrawRunnable)

        when {
            tool == ToolType.INSERT_SPACE -> {
                val startY = insertSpaceStartY
                val endY = insertSpaceCurrentY
                insertSpaceStartY = null
                insertSpaceCurrentY = null
                if (startY != null && endY != null && abs(endY - startY) > 10f) {
                    callbacks?.onInsertSpaceDragged(pageIndex, startY, endY - startY)
                }
                vectorCanvasView.invalidate()
            }
            tool == ToolType.STUDY_TAPE -> {
                val s = shapeStartPoint
                val e = shapeCurrentPoint
                shapeStartPoint = null
                shapeCurrentPoint = null
                if (s != null && e != null) {
                    val rect = RectBounds(min(s.x, e.x), min(s.y, e.y), max(s.x, e.x), max(s.y, e.y))
                    if (rect.width > 20f && rect.height > 14f) {
                        callbacks?.onStudyTapeAdded(pageIndex, rect)
                    }
                }
                vectorCanvasView.invalidate()
            }
            tool == ToolType.SHAPES -> {
                val s = shapeStartPoint
                val e = shapeCurrentPoint
                shapeStartPoint = null
                shapeCurrentPoint = null
                if (s != null && e != null && hypot(e.x - s.x, e.y - s.y) > 10f) {
                    val pts = HoldToDrawRecognizer.generateShapePoints(toolConfig.activeShapeKind, s, e)
                    callbacks?.onStrokeCommitted(
                        pageIndex,
                        InkStroke(
                            id = UUID.randomUUID().toString(),
                            pageIndex = pageIndex,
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
                vectorCanvasView.invalidate()
            }
            tool == ToolType.LASSO -> {
                if (activeSelectionHandle != SelectionHandle.NONE) {
                    activeSelectionHandle = SelectionHandle.NONE
                    callbacks?.onSelectionDragEnded()
                } else if (lassoMovedDistance < 14f) {
                    // Quick tap in Lasso mode -> tap-select stroke (works for LOCKED strokes too!)
                    callbacks?.onLassoTapped(pageIndex, pageX, pageY)
                } else if (activeRawPoints.size >= 3) {
                    callbacks?.onLassoCompleted(pageIndex, activeRawPoints.toList())
                }
                lassoDownPoint = null
                activeRawPoints.clear()
                vectorCanvasView.invalidate()
            }
            tool == ToolType.ERASER -> {
                eraserCursorPos = null
                if (eraserHasMutated) {
                    eraserHasMutated = false
                    if (toolConfig.autoDeselectEraser) {
                        callbacks?.onEraserStrokeFinished()
                    }
                }
                vectorCanvasView.invalidate()
            }
            tool == ToolType.LASER_POINTER -> {
                mainHandler.postDelayed(laserFadeRunnable, 220L)
            }
            isDrawingPen(tool) -> {
                val snappedShape = activeHoldShape
                activeHoldShape = null
                val rawCopy = activeRawPoints.toList()
                val usedRuler = activeStrokeUsedRuler
                activeRawPoints.clear()
                activeStrokeUsedRuler = false
                activeRulerSnapPoint = null

                // Check Scribble-to-Erase before committing
                if (snappedShape == null &&
                    !usedRuler &&
                    toolConfig.scribbleToEraseEnabled &&
                    tool != ToolType.HIGHLIGHTER &&
                    ScribbleToEraseDetector.isScribbleGesture(rawCopy)
                ) {
                    activeJetpackStrokeId?.let { id ->
                        runCatching { inProgressStrokesView?.cancelStroke(id, event) }
                        activeJetpackStrokeId = null
                    }
                    val page = pages.getOrElse(pageIndex) { return }
                    val victims = ScribbleToEraseDetector.findStrokesToErase(rawCopy, page.strokes)
                    if (victims.isNotEmpty()) {
                        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        callbacks?.onStrokesErased(pageIndex, page.strokes.filterNot { it.id in victims })
                        vectorCanvasView.invalidate()
                        return
                    }
                }

                val isHl = tool == ToolType.HIGHLIGHTER
                val brushSize = if (isHl) toolConfig.highlighterSize else toolConfig.strokeSize
                val finalPoints = snappedShape?.canonicalPoints ?: StrokeOptimizer.optimize(
                    rawPoints = rawCopy,
                    toolType = tool,
                    strokeSize = brushSize,
                    strength = toolConfig.postStrokeSmoothing,
                    pressureEnabled = toolConfig.pressureEnabled,
                    isRulerSnapped = usedRuler,
                )

                if (finalPoints.isNotEmpty()) {
                    val stroke = InkStroke(
                        id = UUID.randomUUID().toString(),
                        pageIndex = pageIndex,
                        toolType = tool,
                        colorArgb = if (isHl) toolConfig.highlighterColorArgb else toolConfig.colorArgb,
                        size = brushSize,
                        opacity = if (isHl) 0.38f else 1f,
                        lineStyle = toolConfig.lineStyle,
                        pressureEnabled = toolConfig.pressureEnabled && snappedShape == null && !usedRuler,
                        shapeKind = snappedShape?.kind,
                        points = finalPoints,
                    )
                    // Optimistically append to local page list BEFORE finishing wet stroke -> zero blink!
                    pages = pages.mapIndexed { idx, p ->
                        if (idx == pageIndex) p.copy(strokes = p.strokes + stroke) else p
                    }
                    callbacks?.onStrokeCommitted(pageIndex, stroke)
                }

                vectorCanvasView.invalidate()
                activeJetpackStrokeId?.let { id ->
                    runCatching { inProgressStrokesView?.finishStroke(event, activePointerId, id) }
                    activeJetpackStrokeId = null
                }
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
        activeStrokeUsedRuler = false
        activeRulerSnapPoint = null
        shapeStartPoint = null
        shapeCurrentPoint = null
        insertSpaceStartY = null
        insertSpaceCurrentY = null
        eraserCursorPos = null
        activeSelectionHandle = SelectionHandle.NONE
        vectorCanvasView.invalidate()
    }

    private fun appendDrawingSample(
        docX: Float,
        docY: Float,
        placement: PagePlacement,
        pressure: Float,
        tilt: Float,
        orient: Float,
        timestampMs: Long,
    ) {
        val snappedDoc = rulerState.snapPointIfNearEdge(docX, docY)
        if (snappedDoc != null) {
            activeStrokeUsedRuler = true
            activeRulerSnapPoint = snappedDoc
            activeJetpackStrokeId?.let {
                runCatching { inProgressStrokesView?.cancelStroke(it) }
                activeJetpackStrokeId = null
            }
        }
        val lx = (snappedDoc?.first ?: docX) - placement.bounds.left
        val ly = (snappedDoc?.second ?: docY) - placement.bounds.top
        val (fx, fy) = if (snappedDoc != null) lx to ly else activeStabilizer.filter(lx, ly, timestampMs)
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

    private fun performEraseStep(pageIndex: Int, pageX: Float, pageY: Float) {
        val page = pages.getOrElse(pageIndex) { return }
        val result = SmartEraser.eraseAt(
            strokes = page.strokes,
            eraserX = pageX,
            eraserY = pageY,
            eraserRadius = toolConfig.eraserSize,
            mode = toolConfig.eraserMode,
            filter = toolConfig.eraserFilter,
        )
        if (result.changed) {
            eraserHasMutated = true
            pages = pages.mapIndexed { idx, p ->
                if (idx == pageIndex) p.copy(strokes = result.remainingStrokes) else p
            }
            callbacks?.onStrokesErased(pageIndex, result.remainingStrokes)
        }
    }

    private fun scheduleHoldToDraw() {
        mainHandler.removeCallbacks(holdToDrawRunnable)
        if (toolConfig.holdToDrawEnabled && !activeStrokeUsedRuler) {
            mainHandler.postDelayed(holdToDrawRunnable, 420L)
        }
    }

    private fun notifyViewportAndActivePage() {
        callbacks?.onViewportChanged(scaleFactor, offsetX, offsetY)
        if (width > 0 && height > 0) {
            val (centerDocX, centerDocY) = viewport.viewToPage(width * 0.5f, height * 0.48f)
            val nextPage = pageLayout.activePageForCenter(centerDocX, centerDocY)
            if (nextPage != lastNotifiedActivePage) {
                lastNotifiedActivePage = nextPage
                currentPageIndex = nextPage
                callbacks?.onActivePageChanged(nextPage)
            }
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

    private fun focusPointExcluding(event: MotionEvent, excludeIndex: Int): Pair<Float, Float> {
        var sx = 0f
        var sy = 0f
        var included = 0
        for (i in 0 until event.pointerCount) {
            if (i == excludeIndex) continue
            sx += event.getX(i)
            sy += event.getY(i)
            included++
        }
        return if (included > 0) (sx / included) to (sy / included) else focusPoint(event)
    }

    private fun computeSelectionBoundsWithLock(): Pair<RectBounds, Boolean>? {
        if (selectedStrokeIds.isEmpty()) return null
        val page = pages.getOrElse(selectedPageIndex) { return null }
        val selected = page.strokes.filter { it.id in selectedStrokeIds }
        if (selected.isEmpty()) return null
        val bounds = selected.map { it.bounds }.reduce { acc, b -> acc.union(b) }
        val allLocked = selected.all { it.isLocked }
        return bounds to allLocked
    }

    private fun hitTestSelectionHandle(sel: RectBounds, x: Float, y: Float, isLocked: Boolean): SelectionHandle {
        val exp = sel.expanded(12f)
        val handleR = (26f / scaleFactor).coerceIn(14f, 40f)
        if (!isLocked) {
            val rotX = exp.centerX
            val rotY = exp.top - (32f / scaleFactor).coerceIn(20f, 48f)
            if (hypot(x - rotX, y - rotY) <= handleR) return SelectionHandle.ROTATE
            if (hypot(x - exp.left, y - exp.top) <= handleR) return SelectionHandle.TOP_LEFT
            if (hypot(x - exp.right, y - exp.top) <= handleR) return SelectionHandle.TOP_RIGHT
            if (hypot(x - exp.left, y - exp.bottom) <= handleR) return SelectionHandle.BOTTOM_LEFT
            if (hypot(x - exp.right, y - exp.bottom) <= handleR) return SelectionHandle.BOTTOM_RIGHT
        }
        if (exp.expanded(10f).contains(x, y)) return SelectionHandle.BODY
        return SelectionHandle.NONE
    }

    /**
     * Razor-sharp GPU Vector Rendering Layer:
     * Renders ALL visible pages in continuous layout, crisp vector paper templates, PDF backgrounds,
     * embedded images, tables, cached GPU vector stroke paths/ribbons, study tapes, Lasso handles,
     * and the translucent Interactive Ruler.
     */
    private inner class VectorInkLayerView(context: Context) : View(context) {

        private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val pageShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x18000000
            style = Paint.Style.FILL
        }
        private val pageBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x1A000000
            style = Paint.Style.STROKE
            strokeWidth = 1.2f
        }
        private val lassoFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x1C358DF1
            style = Paint.Style.FILL
        }
        private val lassoStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF358DF1.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 2.6f
            pathEffect = DashPathEffect(floatArrayOf(12f, 8f), 0f)
        }
        private val lockedStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFF9200.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 2.6f
            pathEffect = DashPathEffect(floatArrayOf(10f, 6f), 0f)
        }
        private val handleFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        private val handleRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF358DF1.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
        }
        private val previewPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val tapePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val hoverRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        private val hoverDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
            strokeWidth = 2.8f
            pathEffect = DashPathEffect(floatArrayOf(16f, 10f), 0f)
        }
        private val footerBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x16358DF1
            style = Paint.Style.FILL
        }
        private val footerBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x66358DF1
            style = Paint.Style.STROKE
            strokeWidth = 2f
            pathEffect = DashPathEffect(floatArrayOf(10f, 8f), 0f)
        }
        private val footerTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF358DF1.toInt()
            textSize = 24f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        private val pageNumberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x8864748B.toInt()
            textSize = 18f
            textAlign = Paint.Align.RIGHT
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        private val scratchPath = Path()
        private val scratchRect = RectF()

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            canvas.drawColor(canvasSurroundColor)
            if (width <= 0 || height <= 0) return

            val visibleDocRect = viewport.visibleDocumentRect(width.toFloat(), height.toFloat(), paddingPx = 96f)
            val visiblePages = pageLayout.visiblePlacements(visibleDocRect)

            canvas.save()
            canvas.translate(offsetX, offsetY)
            canvas.scale(scaleFactor, scaleFactor)

            for (placement in visiblePages) {
                val page = pages.getOrNull(placement.pageIndex) ?: continue
                canvas.save()
                canvas.translate(placement.bounds.left, placement.bounds.top)

                // Soft offset drop shadow + crisp vector page sheet
                scratchRect.set(4f, 6f, page.width + 4f, page.height + 8f)
                canvas.drawRoundRect(scratchRect, 10f, 10f, pageShadowPaint)

                scratchRect.set(0f, 0f, page.width, page.height)
                canvas.save()
                scratchPath.reset()
                scratchPath.addRoundRect(scratchRect, 8f, 8f, Path.Direction.CW)
                canvas.clipPath(scratchPath)

                // 1. Crisp vector paper template (never rasterized to low-res bitmap!)
                PaperBackgroundRenderer.drawPageBackground(canvas, page, invertForDarkMode)

                // 2. High-DPI PDF background bitmap (if present for this page)
                pdfBitmaps[page.index]?.let { pdf ->
                    canvas.drawBitmap(pdf, null, scratchRect, bitmapPaint)
                }

                // 3. Embedded images (below ink so you can annotate right on top of photos!)
                for (img in page.images) {
                    val bmp = imageBitmapCache.get(img.localPath)
                    if (bmp != null) {
                        canvas.save()
                        val cx = img.x + img.width * 0.5f
                        val cy = img.y + img.height * 0.5f
                        if (img.rotationDegrees != 0f) canvas.rotate(img.rotationDegrees, cx, cy)
                        val dst = RectF(img.x, img.y, img.x + img.width, img.y + img.height)
                        canvas.drawBitmap(bmp, null, dst, bitmapPaint)
                        canvas.restore()
                    }
                }

                // 4. Crisp vector table backgrounds (strokes render ON TOP so you can write inside cells!)
                drawPageTablesVector(canvas, page)

                // 5. Committed Dry Ink — razor-sharp GPU vector paths & variable-width ribbons!
                val localVisible = RectBounds(
                    left = (visibleDocRect.left - placement.bounds.left).coerceAtLeast(-40f),
                    top = (visibleDocRect.top - placement.bounds.top).coerceAtLeast(-40f),
                    right = (visibleDocRect.right - placement.bounds.left).coerceAtMost(page.width + 40f),
                    bottom = (visibleDocRect.bottom - placement.bounds.top).coerceAtMost(page.height + 40f),
                )
                CreativeBrushShaders.drawCommittedStrokes(
                    canvas = canvas,
                    strokes = page.strokes,
                    pageWidth = page.width,
                    pageHeight = page.height,
                    invertForDarkMode = invertForDarkMode,
                    selectedStrokeIds = if (page.index == selectedPageIndex) selectedStrokeIds else emptySet(),
                    selectionHighlightColor = primaryAccentColor,
                    visiblePageRect = localVisible,
                )

                // 6. Study Tapes
                for (tape in page.studyTapes) {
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

                // 7. Zoombox active target box highlight on current page
                if (zoomboxVisible && page.index == currentPageIndex) {
                    val zr = RectF(zoomboxRegion.left, zoomboxRegion.top, zoomboxRegion.right, zoomboxRegion.bottom)
                    canvas.drawRoundRect(zr, 6f, 6f, lassoFillPaint)
                    canvas.drawRoundRect(zr, 6f, 6f, lassoStrokePaint)
                }

                // 8. Live preview overlays on active drawing page
                if (page.index == activeStrokePageIndex) {
                    drawActivePageOverlays(canvas, page)
                }

                // 9. Selection Bounding Box + Corner Resize & Rotate Handles (or Locked Badge!)
                if (page.index == selectedPageIndex) {
                    drawSelectionOverlay(canvas)
                }

                // 10. Laser pointer trail
                if (page.index == laserPageIndex && laserTrailPoints.isNotEmpty()) {
                    drawLaserTrail(canvas)
                }

                canvas.restore() // end page clip
                canvas.drawRoundRect(scratchRect, 8f, 8f, pageBorderPaint)

                // Subtle page number label at bottom-right margin when multiple pages exist
                if (pages.size > 1) {
                    canvas.drawText(
                        "Page ${page.index + 1}",
                        page.width - 14f,
                        page.height + 26f,
                        pageNumberPaint,
                    )
                }

                canvas.restore() // end page translate
            }

            // Continuous Scroll "+ Add Page N" footer button below last page
            pageLayout.addPageFooterRect()?.let { footer ->
                if (footer.intersects(visibleDocRect)) {
                    val r = RectF(footer.left, footer.top, footer.right, footer.bottom)
                    canvas.drawRoundRect(r, 18f, 18f, footerBgPaint)
                    canvas.drawRoundRect(r, 18f, 18f, footerBorderPaint)
                    canvas.drawText("+ Add Page ${pages.size + 1}", r.centerX(), r.centerY() + 8f, footerTextPaint)
                }
            }

            // 11. Interactive Ruler rendered cleanly in document space (non-blocking for stylus/pen!)
            if (rulerState.visible) {
                drawInteractiveRuler(canvas)
            }

            canvas.restore()

            // 12. Stylus Hover Cursor (subtle nib preview ring in view space)
            if (toolConfig.stylusHoverCursorEnabled && !isReadOnlyMode) {
                stylusHoverViewPos?.let { (hx, hy) ->
                    val isEraser = toolConfig.activeTool == ToolType.ERASER
                    val radius = if (isEraser) {
                        (toolConfig.eraserSize * scaleFactor).coerceIn(10f, 64f)
                    } else {
                        val base = if (toolConfig.activeTool == ToolType.HIGHLIGHTER) toolConfig.highlighterSize else toolConfig.strokeSize
                        (base * 0.5f * scaleFactor).coerceIn(5f, 34f)
                    }
                    val ringColor = if (isEraser) 0xAA6B7280.toInt() else {
                        val c = if (toolConfig.activeTool == ToolType.HIGHLIGHTER) toolConfig.highlighterColorArgb.toInt() else toolConfig.colorArgb.toInt()
                        val resolved = if (invertForDarkMode) PaperBackgroundRenderer.invertColorSmart(c) else c
                        Color.argb(175, Color.red(resolved), Color.green(resolved), Color.blue(resolved))
                    }
                    hoverRingPaint.color = ringColor
                    canvas.drawCircle(hx, hy, radius, hoverRingPaint)
                    if (!isEraser) {
                        hoverDotPaint.color = ringColor
                        canvas.drawCircle(hx, hy, 2.2f, hoverDotPaint)
                    }
                }
            }
        }

        private fun drawPageTablesVector(canvas: Canvas, page: NotePage) {
            if (page.tables.isEmpty()) return
            val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 1.6f
            }
            for (table in page.tables) {
                val r = RectF(table.x, table.y, table.x + table.width, table.y + table.height)
                val rowH = table.height / table.rows.coerceAtLeast(1)
                val colW = table.width / table.cols.coerceAtLeast(1)
                if (table.headerEnabled) {
                    val hdrColor = if (invertForDarkMode) {
                        PaperBackgroundRenderer.invertColorSmart(table.headerColorArgb.toInt())
                    } else {
                        table.headerColorArgb.toInt()
                    }
                    headerPaint.color = hdrColor
                    canvas.drawRect(table.x, table.y, table.x + table.width, table.y + rowH, headerPaint)
                }
                borderPaint.color = if (invertForDarkMode) {
                    PaperBackgroundRenderer.invertColorSmart(table.borderColorArgb.toInt())
                } else {
                    table.borderColorArgb.toInt()
                }
                for (row in 1 until table.rows) {
                    val y = table.y + row * rowH
                    canvas.drawLine(table.x, y, table.x + table.width, y, borderPaint)
                }
                for (col in 1 until table.cols) {
                    val x = table.x + col * colW
                    canvas.drawLine(x, table.y, x, table.y + table.height, borderPaint)
                }
                canvas.drawRoundRect(r, 6f, 6f, borderPaint)
            }
        }

        private fun drawActivePageOverlays(canvas: Canvas, page: NotePage) {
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
            } else if (activeJetpackStrokeId == null && isDrawingPen(toolConfig.activeTool) && activeRawPoints.isNotEmpty()) {
                val brushSize = if (toolConfig.activeTool == ToolType.HIGHLIGHTER) toolConfig.highlighterSize else toolConfig.strokeSize
                CreativeBrushShaders.drawLivePreviewStroke(
                    canvas = canvas,
                    points = activeRawPoints,
                    toolType = toolConfig.activeTool,
                    colorInt = resolveWetColor(toolConfig.activeTool),
                    strokeSize = brushSize,
                    lineStyle = toolConfig.lineStyle,
                    pressureEnabled = toolConfig.pressureEnabled && !activeStrokeUsedRuler,
                    smoothingStrength = toolConfig.postStrokeSmoothing,
                )
            }

            // Active Shape or Study Tape drag preview
            val sPt = shapeStartPoint
            val ePt = shapeCurrentPoint
            if (sPt != null && ePt != null) {
                if (toolConfig.activeTool == ToolType.STUDY_TAPE) {
                    tapePaint.color = 0xCC358DF1.toInt()
                    canvas.drawRoundRect(
                        min(sPt.x, ePt.x), min(sPt.y, ePt.y),
                        max(sPt.x, ePt.x), max(sPt.y, ePt.y),
                        8f, 8f, tapePaint,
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

            // Active Lasso Marquee (proper Rectangle preview in RECTANGLE mode, polygon in FREEFORM!)
            if (toolConfig.activeTool == ToolType.LASSO &&
                activeSelectionHandle == SelectionHandle.NONE &&
                activeRawPoints.size >= 2
            ) {
                if (toolConfig.lassoMode == LassoMode.RECTANGLE) {
                    val b = RectBounds.fromPoints(activeRawPoints)
                    val r = RectF(b.left, b.top, b.right, b.bottom)
                    canvas.drawRect(r, lassoFillPaint)
                    canvas.drawRect(r, lassoStrokePaint)
                } else {
                    scratchPath.reset()
                    scratchPath.moveTo(activeRawPoints.first().x, activeRawPoints.first().y)
                    for (i in 1 until activeRawPoints.size) scratchPath.lineTo(activeRawPoints[i].x, activeRawPoints[i].y)
                    scratchPath.close()
                    canvas.drawPath(scratchPath, lassoFillPaint)
                    canvas.drawPath(scratchPath, lassoStrokePaint)
                }
            }

            // Eraser cursor ring
            eraserCursorPos?.let { (ep, ex, ey) ->
                if (ep == page.index) {
                    canvas.drawCircle(ex, ey, toolConfig.eraserSize, lassoStrokePaint)
                }
            }

            // Insert Vertical Space guide band
            val cutStart = insertSpaceStartY
            val cutNow = insertSpaceCurrentY
            if (cutStart != null && cutNow != null) {
                canvas.drawRect(0f, min(cutStart, cutNow), page.width, max(cutStart, cutNow), lassoFillPaint)
                canvas.drawLine(0f, cutStart, page.width, cutStart, guidePaint)
                canvas.drawLine(0f, cutNow, page.width, cutNow, guidePaint)
            }
        }

        private fun drawSelectionOverlay(canvas: Canvas) {
            val (sel, isLocked) = computeSelectionBoundsWithLock() ?: return
            val exp = sel.expanded(12f)
            val r = RectF(exp.left, exp.top, exp.right, exp.bottom)
            canvas.drawRoundRect(r, 10f, 10f, lassoFillPaint)
            canvas.drawRoundRect(r, 10f, 10f, if (isLocked) lockedStrokePaint else lassoStrokePaint)

            val hr = (8.5f / scaleFactor).coerceIn(5.5f, 14f)
            if (!isLocked) {
                // 4 interactive Corner Resize handles
                val corners = listOf(
                    exp.left to exp.top,
                    exp.right to exp.top,
                    exp.left to exp.bottom,
                    exp.right to exp.bottom,
                )
                for ((cx, cy) in corners) {
                    canvas.drawCircle(cx, cy, hr, handleFillPaint)
                    canvas.drawCircle(cx, cy, hr, handleRingPaint)
                }
                // Top Rotate handle stem + circle
                val rotY = exp.top - (32f / scaleFactor).coerceIn(20f, 48f)
                canvas.drawLine(exp.centerX, exp.top, exp.centerX, rotY, handleRingPaint)
                canvas.drawCircle(exp.centerX, rotY, hr * 1.1f, handleFillPaint)
                canvas.drawCircle(exp.centerX, rotY, hr * 1.1f, handleRingPaint)
            } else {
                // Clear "LOCKED" visual badge on top edge so user immediately sees it can be unlocked
                val badgeW = (104f / scaleFactor).coerceIn(72f, 130f)
                val badgeH = (26f / scaleFactor).coerceIn(18f, 32f)
                val br = RectF(exp.centerX - badgeW * 0.5f, exp.top - badgeH - 6f, exp.centerX + badgeW * 0.5f, exp.top - 6f)
                val badgeBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFF9200.toInt() }
                val badgeTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.WHITE
                    textSize = (14f / scaleFactor).coerceIn(11f, 18f)
                    textAlign = Paint.Align.CENTER
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                }
                canvas.drawRoundRect(br, badgeH * 0.5f, badgeH * 0.5f, badgeBg)
                canvas.drawText("LOCKED", br.centerX(), br.centerY() + badgeTxt.textSize * 0.34f, badgeTxt)
            }
        }

        private fun drawLaserTrail(canvas: Canvas) {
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

        private fun drawInteractiveRuler(canvas: Canvas) {
            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(
                    208,
                    Color.red(pillSurfaceColor),
                    Color.green(pillSurfaceColor),
                    Color.blue(pillSurfaceColor),
                )
                style = Paint.Style.FILL
            }
            val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = primaryAccentColor
                style = Paint.Style.STROKE
                strokeWidth = (2.2f / scaleFactor).coerceIn(1.2f, 3.5f)
            }
            val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(
                    210,
                    Color.red(primaryAccentColor),
                    Color.green(primaryAccentColor),
                    Color.blue(primaryAccentColor),
                )
                strokeWidth = (1.4f / scaleFactor).coerceIn(0.8f, 2.2f)
            }
            val numPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = primaryAccentColor
                textSize = 14f
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }

            canvas.save()
            canvas.translate(rulerState.centerX, rulerState.centerY)
            canvas.rotate(rulerState.angleDegrees)

            when (rulerState.mode) {
                RulerMode.PROTRACTOR_180, RulerMode.PROTRACTOR_360 -> {
                    val r = rulerState.length * 0.35f
                    val sweep = if (rulerState.mode == RulerMode.PROTRACTOR_360) 360f else 180f
                    val arcRect = RectF(-r, -r, r, r)
                    canvas.drawArc(arcRect, 180f, sweep, true, fillPaint)
                    canvas.drawArc(arcRect, 180f, sweep, true, edgePaint)
                    val maxDeg = if (rulerState.mode == RulerMode.PROTRACTOR_360) 360 else 180
                    for (deg in 0..maxDeg step 5) {
                        val rad = Math.toRadians(180.0 + deg)
                        val tickLen = if (deg % 30 == 0) 22f else if (deg % 10 == 0) 14f else 8f
                        val ox = (r * cos(rad)).toFloat()
                        val oy = (r * sin(rad)).toFloat()
                        val ix = ((r - tickLen) * cos(rad)).toFloat()
                        val iy = ((r - tickLen) * sin(rad)).toFloat()
                        canvas.drawLine(ix, iy, ox, oy, tickPaint)
                    }
                }
                RulerMode.TRIANGLE_30_60, RulerMode.TRIANGLE_45 -> {
                    val (a, b, c) = rulerState.triangleVerticesLocal()
                    scratchPath.reset()
                    scratchPath.moveTo(a.first, a.second)
                    scratchPath.lineTo(b.first, b.second)
                    scratchPath.lineTo(c.first, c.second)
                    scratchPath.close()
                    canvas.drawPath(scratchPath, fillPaint)
                    canvas.drawPath(scratchPath, edgePaint)
                }
                RulerMode.STRAIGHT_EDGE -> {
                    val hl = rulerState.length * 0.5f
                    val ht = rulerState.thickness * 0.5f
                    val rect = RectF(-hl, -ht, hl, ht)
                    canvas.drawRoundRect(rect, 8f, 8f, fillPaint)
                    canvas.drawRoundRect(rect, 8f, 8f, edgePaint)

                    val step = 12f
                    var idx = 0
                    var tx = -hl + 16f
                    while (tx <= hl - 16f) {
                        val isCm = idx % 5 == 0
                        val tickH = if (isCm) 20f else 11f
                        canvas.drawLine(tx, -ht, tx, -ht + tickH, tickPaint)
                        canvas.drawLine(tx, ht, tx, ht - tickH, tickPaint)
                        if (isCm && idx > 0) {
                            canvas.drawText("${idx / 5}", tx, -ht + 35f, numPaint)
                        }
                        tx += step
                        idx++
                    }
                }
            }
            canvas.restore()

            // Live glowing snap point dot when actively snapping along ruler edge!
            activeRulerSnapPoint?.let { (sx, sy) ->
                val snapPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0xAA358DF1.toInt()
                    style = Paint.Style.FILL
                }
                canvas.drawCircle(sx, sy, (8f / scaleFactor).coerceIn(4f, 12f), snapPaint)
            }
        }
    }
}
