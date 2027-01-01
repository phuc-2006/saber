package com.saber.android.feature.editor

import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.saber.android.core.database.NoteRepository
import com.saber.android.core.database.PreferencesRepository
import com.saber.android.core.model.CanvasMode
import com.saber.android.core.model.FloatingTextBox
import com.saber.android.core.model.InkStroke
import com.saber.android.core.model.InsertPagePosition
import com.saber.android.core.model.NoteDocument
import com.saber.android.core.model.NotePage
import com.saber.android.core.model.NoteSummary
import com.saber.android.core.model.NoteTable
import com.saber.android.core.model.OneFingerMode
import com.saber.android.core.model.PageImageItem
import com.saber.android.core.model.PaperTemplate
import com.saber.android.core.model.RectBounds
import com.saber.android.core.model.RulerMode
import com.saber.android.core.model.StrokePoint
import com.saber.android.core.model.StudyTapeItem
import com.saber.android.core.model.StylusButtonAction
import com.saber.android.core.model.ToolConfiguration
import com.saber.android.core.model.ToolType
import com.saber.android.core.model.ToolboxDockPosition
import com.saber.android.core.pdf.PdfDocumentManager
import com.saber.android.engine.ink.InsertSpaceEngine
import com.saber.android.engine.ink.LassoEngine
import com.saber.android.engine.ink.MultiPageLayout
import com.saber.android.engine.ink.RulerState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID
import javax.inject.Inject

enum class EditorPopover {
    NONE,
    PEN_SETTINGS,
    CREATIVE_BRUSH,
    HIGHLIGHTER_SETTINGS,
    ERASER_SETTINGS,
    LASSO_SETTINGS,
    SHAPE_SETTINGS,
    TABLE_SETTINGS,
    STUDY_TOOLS,
    COLOR_PALETTE,
    PAGE_SETTINGS,
    EXPORT_MENU,
    INSERT_MENU,
    QUICK_SWITCHER,
    MORE_MENU,
    STYLUS_SETTINGS,
    CUSTOMIZE_TOOLBAR,
}

data class OpenNoteTab(
    val noteId: String,
    val title: String,
)

data class EditorUiState(
    val document: NoteDocument = NoteDocument(id = "", title = "Loading…"),
    val isLoaded: Boolean = false,
    val currentPageIndex: Int = 0,
    val openTabs: List<OpenNoteTab> = emptyList(),
    val recentNotes: List<NoteSummary> = emptyList(),
    val isFavorite: Boolean = false,
    val isReadOnly: Boolean = false,
    val isToolbarCollapsed: Boolean = false,
    val showSidebar: Boolean = false,
    val insertPagePosition: InsertPagePosition = InsertPagePosition.AFTER_CURRENT,
    val stylusDetected: Boolean = false,
    val toolConfig: ToolConfiguration = ToolConfiguration(),
    val dockPosition: ToolboxDockPosition = ToolboxDockPosition.TOP,
    val activePopover: EditorPopover = EditorPopover.NONE,
    val selectedStrokeIds: Set<String> = emptySet(),
    val selectedPageIndex: Int = 0,
    val hasClipboardStrokes: Boolean = false,
    val selectedTableId: String? = null,
    val pendingTableRows: Int = 3,
    val pendingTableCols: Int = 3,
    val pendingTableHeader: Boolean = true,
    val rulerState: RulerState = RulerState(),
    val zoomboxVisible: Boolean = false,
    val zoomboxRegion: RectBounds = RectBounds(80f, 140f, 460f, 300f),
    val viewportScale: Float = 1f,
    val viewportOffsetX: Float = 0f,
    val viewportOffsetY: Float = 0f,
    val zoomLocked: Boolean = false,
    val twoFingerUndoEnabled: Boolean = true,
    val showPageOverview: Boolean = false,
    val pdfPageBitmaps: Map<Int, Bitmap> = emptyMap(),
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val isSaving: Boolean = false,
    val allTapesRevealed: Boolean = false,
    val statusMessage: String? = null,
) {
    val currentPage: NotePage
        get() = document.pages.getOrElse(currentPageIndex) { document.pages.firstOrNull() ?: NotePage(0) }

    val pdfPageBitmap: Bitmap?
        get() = pdfPageBitmaps[currentPageIndex]

    val selectedStrokesAllLocked: Boolean
        get() {
            if (selectedStrokeIds.isEmpty()) return false
            val page = document.pages.getOrElse(selectedPageIndex) { return false }
            val selected = page.strokes.filter { it.id in selectedStrokeIds }
            return selected.isNotEmpty() && selected.all { it.isLocked }
        }
}

@HiltViewModel
class EditorViewModel @Inject constructor(
    private val repository: NoteRepository,
    private val preferencesRepository: PreferencesRepository,
    private val pdfManager: PdfDocumentManager,
) : ViewModel() {

    private val _uiState = MutableStateFlow(EditorUiState())
    val uiState: StateFlow<EditorUiState> = _uiState.asStateFlow()

    private val undoStack = ArrayDeque<NoteDocument>()
    private val redoStack = ArrayDeque<NoteDocument>()
    private var copiedStrokesClipboard: List<InkStroke> = emptyList()
    private var autoSaveJob: Job? = null
    private var pdfPrefetchJob: Job? = null
    private var lastPdfRenderBucket: Int = 1800
    private var darkModeActive = false
    private var hasRecordedDragUndo = false

    fun openNote(noteId: String, isDarkMode: Boolean) {
        darkModeActive = isDarkMode
        viewModelScope.launch {
            flushPendingSave()
            val prefs = preferencesRepository.preferences.first()
            val doc = repository.loadDocument(noteId)
            val allRecent = runCatching { repository.observeActiveNotes().first() }.getOrDefault(emptyList())
            val isFav = allRecent.firstOrNull { it.id == noteId }?.isFavorite ?: false
            undoStack.clear()
            redoStack.clear()

            val tabIds = (prefs.openTabIds + noteId).distinct().takeLast(8)
            preferencesRepository.setOpenTabIds(tabIds)
            val tabs = tabIds.map { id ->
                if (id == doc.id) OpenNoteTab(id, doc.title)
                else OpenNoteTab(id, repository.loadDocument(id).title)
            }

            val pageIndex = doc.lastViewedPageIndex.coerceIn(0, doc.pages.lastIndex.coerceAtLeast(0))
            _uiState.update { state ->
                state.copy(
                    document = doc,
                    isLoaded = true,
                    currentPageIndex = pageIndex,
                    selectedPageIndex = pageIndex,
                    openTabs = tabs,
                    recentNotes = allRecent.take(12),
                    isFavorite = isFav,
                    dockPosition = prefs.toolboxDockPosition,
                    twoFingerUndoEnabled = prefs.twoFingerUndoEnabled,
                    selectedStrokeIds = emptySet(),
                    selectedTableId = null,
                    activePopover = EditorPopover.NONE,
                    pdfPageBitmaps = emptyMap(),
                    canUndo = false,
                    canRedo = false,
                    toolConfig = state.toolConfig.copy(
                        oneFingerMode = prefs.oneFingerMode,
                        autoDetectStylus = prefs.autoDetectStylus,
                        palmRejectionEnabled = prefs.palmRejectionEnabled,
                        stylusHoverCursorEnabled = prefs.stylusHoverCursorEnabled,
                        fastLatencyMode = prefs.fastLatencyMode,
                        stylusPrimaryAction = prefs.stylusPrimaryAction,
                        stylusSecondaryAction = prefs.stylusSecondaryAction,
                        stylusHoldAction = prefs.stylusHoldAction,
                        stylusTailAction = prefs.stylusTailAction,
                        stabilization = prefs.stabilization,
                        holdToDrawEnabled = prefs.holdToDrawEnabled,
                        scribbleToEraseEnabled = prefs.scribbleToEraseEnabled,
                        circleToLassoEnabled = prefs.circleToLassoEnabled,
                        autoDeselectEraser = prefs.autoDeselectEraser,
                        hiddenTools = prefs.hiddenTools,
                        colorArgb = prefs.colorArgb,
                        highlighterColorArgb = prefs.highlighterColorArgb,
                    ),
                )
            }
            prefetchPdfWindowAround(pageIndex)
        }
    }

    fun closeTab(noteId: String, onAllTabsClosed: () -> Unit) {
        viewModelScope.launch {
            flushPendingSave()
            val remaining = _uiState.value.openTabs.filterNot { it.noteId == noteId }
            preferencesRepository.setOpenTabIds(remaining.map { it.noteId })
            if (remaining.isEmpty()) {
                onAllTabsClosed()
            } else if (_uiState.value.document.id == noteId) {
                openNote(remaining.last().noteId, darkModeActive)
            } else {
                _uiState.update { it.copy(openTabs = remaining) }
            }
        }
    }

    fun updateDarkMode(isDark: Boolean) {
        if (darkModeActive != isDark) {
            darkModeActive = isDark
            _uiState.update { it.copy(pdfPageBitmaps = emptyMap()) }
            prefetchPdfWindowAround(_uiState.value.currentPageIndex)
        }
    }

    fun selectTool(tool: ToolType) {
        _uiState.update { state ->
            val current = state.toolConfig.activeTool
            if (current == tool) {
                val targetPopover = popoverForTool(tool)
                state.copy(
                    activePopover = if (state.activePopover == targetPopover) EditorPopover.NONE else targetPopover,
                )
            } else {
                val lastDraw = if (isDrawingTool(tool)) tool else state.toolConfig.lastDrawingTool
                val nextPopover = if (tool == ToolType.TABLE) EditorPopover.TABLE_SETTINGS else EditorPopover.NONE
                state.copy(
                    toolConfig = state.toolConfig.copy(activeTool = tool, lastDrawingTool = lastDraw),
                    activePopover = nextPopover,
                    selectedStrokeIds = if (tool == ToolType.LASSO) state.selectedStrokeIds else emptySet(),
                    selectedTableId = if (tool == ToolType.TABLE || tool == ToolType.LASSO || tool == ToolType.TEXT_BOX) state.selectedTableId else null,
                )
            }
        }
    }

    fun togglePopover(popover: EditorPopover) {
        _uiState.update {
            it.copy(activePopover = if (it.activePopover == popover) EditorPopover.NONE else popover)
        }
    }

    fun dismissPopover() {
        if (_uiState.value.activePopover != EditorPopover.NONE) {
            _uiState.update { it.copy(activePopover = EditorPopover.NONE) }
        }
    }

    fun selectQuickColor(argb: Long) {
        _uiState.update { state ->
            val cfg = state.toolConfig
            val updated = if (cfg.activeTool == ToolType.HIGHLIGHTER) {
                cfg.copy(highlighterColorArgb = argb)
            } else {
                cfg.copy(colorArgb = argb)
            }
            state.copy(toolConfig = updated)
        }
        // Upstream #1057: colours must survive restart/update — persist
        // with the same tool split the UiState update used.
        val cfg = _uiState.value.toolConfig
        viewModelScope.launch {
            if (cfg.activeTool == ToolType.HIGHLIGHTER) {
                preferencesRepository.setHighlighterColorArgb(argb)
            } else {
                preferencesRepository.setColorArgb(argb)
            }
        }
        if (_uiState.value.selectedStrokeIds.isNotEmpty() && !_uiState.value.selectedStrokesAllLocked) {
            recolorSelectedStrokes(argb)
        }
    }

    fun selectQuickSize(size: Float) {
        _uiState.update { state ->
            val cfg = state.toolConfig
            val updated = when (cfg.activeTool) {
                ToolType.HIGHLIGHTER -> cfg.copy(highlighterSize = (size * 4f).coerceIn(10f, 64f))
                ToolType.ERASER -> cfg.copy(eraserSize = (size * 4f).coerceIn(8f, 64f))
                else -> cfg.copy(strokeSize = size.coerceIn(0.8f, 32f))
            }
            state.copy(toolConfig = updated)
        }
    }

    fun updateToolConfig(transform: (ToolConfiguration) -> ToolConfiguration) {
        _uiState.update { state ->
            state.copy(toolConfig = transform(state.toolConfig))
        }
        val cfg = _uiState.value.toolConfig
        viewModelScope.launch {
            preferencesRepository.setOneFingerMode(cfg.oneFingerMode)
            preferencesRepository.setAutoDetectStylus(cfg.autoDetectStylus)
            preferencesRepository.setPalmRejection(cfg.palmRejectionEnabled)
            preferencesRepository.setStylusHoverCursor(cfg.stylusHoverCursorEnabled)
            preferencesRepository.setFastLatencyMode(cfg.fastLatencyMode)
            preferencesRepository.setStylusPrimaryAction(cfg.stylusPrimaryAction)
            preferencesRepository.setStylusSecondaryAction(cfg.stylusSecondaryAction)
            preferencesRepository.setStylusHoldAction(cfg.stylusHoldAction)
            preferencesRepository.setStylusTailAction(cfg.stylusTailAction)
            preferencesRepository.setStabilization(cfg.stabilization)
            preferencesRepository.setHoldToDraw(cfg.holdToDrawEnabled)
            preferencesRepository.setScribbleToErase(cfg.scribbleToEraseEnabled)
            preferencesRepository.setCircleToLasso(cfg.circleToLassoEnabled)
            preferencesRepository.setAutoDeselectEraser(cfg.autoDeselectEraser)
            preferencesRepository.setHiddenTools(cfg.hiddenTools)
        }
    }

    fun setOneFingerMode(mode: OneFingerMode) {
        updateToolConfig { it.copy(oneFingerMode = mode) }
        val msg = when (mode) {
            OneFingerMode.SCROLL -> "1 finger scrolls • Stylus writes"
            OneFingerMode.DRAW -> "1 finger draws • 2 fingers pan/zoom"
            OneFingerMode.IGNORE -> "1 finger ignored (Palm-proof)"
        }
        _uiState.update { it.copy(statusMessage = msg) }
    }

    fun cycleOneFingerMode() {
        val modes = OneFingerMode.entries
        val cur = _uiState.value.toolConfig.oneFingerMode
        val next = modes[(modes.indexOf(cur) + 1) % modes.size]
        setOneFingerMode(next)
    }

    fun onStylusAutoDetected() {
        val state = _uiState.value
        _uiState.update { it.copy(stylusDetected = true) }
        if (state.toolConfig.autoDetectStylus && state.toolConfig.oneFingerMode == OneFingerMode.DRAW) {
            setOneFingerMode(OneFingerMode.SCROLL)
        }
    }

    fun onStylusButtonAction(action: StylusButtonAction) {
        val state = _uiState.value
        when (action) {
            StylusButtonAction.SWITCH_ERASER -> {
                val target = if (state.toolConfig.activeTool == ToolType.ERASER) state.toolConfig.lastDrawingTool else ToolType.ERASER
                selectTool(target)
            }
            StylusButtonAction.SWITCH_LASSO -> {
                val target = if (state.toolConfig.activeTool == ToolType.LASSO) state.toolConfig.lastDrawingTool else ToolType.LASSO
                selectTool(target)
            }
            StylusButtonAction.LAST_TOOL -> selectTool(state.toolConfig.lastDrawingTool)
            StylusButtonAction.UNDO -> undo()
            StylusButtonAction.NONE -> Unit
        }
    }

    fun toggleReadOnlyMode() {
        _uiState.update { state ->
            val next = !state.isReadOnly
            state.copy(
                isReadOnly = next,
                activePopover = EditorPopover.NONE,
                selectedStrokeIds = emptySet(),
                statusMessage = if (next) "Read-only view mode enabled" else "Editing enabled",
            )
        }
    }

    fun toggleToolbarCollapsed() {
        _uiState.update { it.copy(isToolbarCollapsed = !it.isToolbarCollapsed, activePopover = EditorPopover.NONE) }
    }

    fun toggleSidebar() {
        _uiState.update { it.copy(showSidebar = !it.showSidebar, activePopover = EditorPopover.NONE) }
    }

    fun toggleTwoFingerUndo() {
        val next = !_uiState.value.twoFingerUndoEnabled
        _uiState.update { it.copy(twoFingerUndoEnabled = next) }
        viewModelScope.launch { preferencesRepository.setTwoFingerUndo(next) }
    }

    fun toggleFavorite() {
        val docId = _uiState.value.document.id
        if (docId.isBlank()) return
        val nextFav = !_uiState.value.isFavorite
        _uiState.update {
            it.copy(
                isFavorite = nextFav,
                statusMessage = if (nextFav) "Added to Favorites" else "Removed from Favorites",
            )
        }
        viewModelScope.launch { repository.setFavorite(docId, nextFav) }
    }

    fun toggleToolVisibility(tool: ToolType) {
        updateToolConfig { cfg ->
            val next = if (tool in cfg.hiddenTools) cfg.hiddenTools - tool else cfg.hiddenTools + tool
            cfg.copy(hiddenTools = next)
        }
    }

    fun setInsertPagePosition(position: InsertPagePosition) {
        _uiState.update { it.copy(insertPagePosition = position) }
    }

    fun clearCurrentPage() {
        val page = _uiState.value.currentPage
        if (page.strokes.isEmpty() && page.studyTapes.isEmpty() && page.textBoxes.isEmpty() && page.tables.isEmpty()) return
        mutateCurrentPage(recordUndo = true) { p ->
            p.copy(strokes = emptyList(), studyTapes = emptyList(), textBoxes = emptyList(), tables = emptyList(), images = emptyList())
        }
        _uiState.update { it.copy(selectedStrokeIds = emptySet(), activePopover = EditorPopover.NONE, statusMessage = "Cleared page ${page.index + 1} (tap Undo to restore)") }
    }

    fun setDockPosition(position: ToolboxDockPosition) {
        _uiState.update { it.copy(dockPosition = position) }
        viewModelScope.launch { preferencesRepository.setToolboxDock(position) }
    }

    fun toggleRuler(mode: RulerMode? = null) {
        _uiState.update { state ->
            val nextVisible = if (mode != null) true else !state.rulerState.visible
            val layout = MultiPageLayout(state.document.pages, state.document.canvasMode)
            val activePlacement = layout.placementOf(state.currentPageIndex).bounds
            // Place newly revealed ruler cleanly on the user's current visible page center
            val nextRuler = if (nextVisible && !state.rulerState.visible) {
                state.rulerState.copy(
                    visible = true,
                    mode = mode ?: state.rulerState.mode,
                    centerX = activePlacement.centerX,
                    centerY = activePlacement.top + activePlacement.height * 0.38f,
                )
            } else {
                state.rulerState.copy(
                    visible = nextVisible,
                    mode = mode ?: state.rulerState.mode,
                )
            }
            state.copy(rulerState = nextRuler, activePopover = EditorPopover.NONE)
        }
    }

    fun cycleRulerMode() {
        val entries = RulerMode.entries
        _uiState.update { state ->
            val nextIdx = (entries.indexOf(state.rulerState.mode) + 1) % entries.size
            state.copy(rulerState = state.rulerState.copy(visible = true, mode = entries[nextIdx]))
        }
    }

    fun updateRuler(transform: (RulerState) -> RulerState) {
        _uiState.update { it.copy(rulerState = transform(it.rulerState)) }
    }

    fun onRulerMoved(ruler: RulerState) {
        _uiState.update { it.copy(rulerState = ruler) }
    }

    fun toggleZoombox() {
        _uiState.update { it.copy(zoomboxVisible = !it.zoomboxVisible, activePopover = EditorPopover.NONE) }
    }

    fun advanceZoombox(nextLine: Boolean) {
        _uiState.update { state ->
            val page = state.currentPage
            val r = state.zoomboxRegion
            val next = if (nextLine) {
                val ny = (r.top + r.height * 0.85f).coerceAtMost((page.height - r.height).coerceAtLeast(0f))
                RectBounds(60f, ny, 60f + r.width, ny + r.height)
            } else {
                val nx = r.left + r.width * 0.72f
                if (nx + r.width <= page.width) {
                    RectBounds(nx, r.top, nx + r.width, r.bottom)
                } else {
                    val ny = (r.top + r.height * 0.85f).coerceAtMost((page.height - r.height).coerceAtLeast(0f))
                    RectBounds(60f, ny, 60f + r.width, ny + r.height)
                }
            }
            state.copy(zoomboxRegion = next)
        }
    }

    fun toggleZoomLock() {
        _uiState.update { it.copy(zoomLocked = !it.zoomLocked) }
    }

    fun onViewportChanged(scale: Float, offsetX: Float, offsetY: Float) {
        _uiState.update { state ->
            if (kotlin.math.abs(state.viewportScale - scale) < 0.002f &&
                kotlin.math.abs(state.viewportOffsetX - offsetX) < 0.5f &&
                kotlin.math.abs(state.viewportOffsetY - offsetY) < 0.5f
            ) {
                state
            } else {
                state.copy(viewportScale = scale, viewportOffsetX = offsetX, viewportOffsetY = offsetY)
            }
        }
        // Upstream #1617: re-render the visible page at higher resolution
        // when zooming in instead of stretching the fixed 1800px bitmap.
        // Bucketed by scale so pinch gestures don't re-render every frame;
        // PdfRenderer LRU (keyed by width) makes repeat visits cheap.
        val bucket = when {
            scale >= 3.0f -> 2400
            scale >= 1.8f -> 2000
            else -> 1800
        }
        if (bucket != lastPdfRenderBucket) {
            lastPdfRenderBucket = bucket
            prefetchPdfWindowAround(_uiState.value.currentPageIndex, targetWidthPx = bucket)
        }
    }

    fun onActivePageScrolled(pageIndex: Int) {
        val clamped = pageIndex.coerceIn(0, _uiState.value.document.pages.lastIndex.coerceAtLeast(0))
        if (_uiState.value.currentPageIndex == clamped) return
        _uiState.update {
            it.copy(
                currentPageIndex = clamped,
                document = it.document.copy(lastViewedPageIndex = clamped),
            )
        }
        prefetchPdfWindowAround(clamped)
    }

    // ---- Stroke & Page Mutations (all page-indexed & Undo/Redo tracked) ----

    fun commitStroke(stroke: InkStroke) = commitStroke(_uiState.value.currentPageIndex, stroke)

    fun commitStroke(pageIndex: Int, stroke: InkStroke) {
        val targetIdx = pageIndex.coerceIn(0, _uiState.value.document.pages.lastIndex.coerceAtLeast(0))
        mutatePage(targetIdx, recordUndo = true) { page ->
            val updated = page.copy(strokes = page.strokes + stroke.copy(pageIndex = targetIdx))
            if (_uiState.value.document.canvasMode == CanvasMode.INFINITE) {
                updated.copy(
                    width = maxOf(updated.width, stroke.bounds.right + 400f),
                    height = maxOf(updated.height, stroke.bounds.bottom + 400f),
                )
            } else {
                updated
            }
        }
    }

    fun replacePageStrokesAfterErase(remaining: List<InkStroke>) =
        replacePageStrokesAfterErase(_uiState.value.currentPageIndex, remaining)

    fun replacePageStrokesAfterErase(pageIndex: Int, remaining: List<InkStroke>) {
        mutatePage(pageIndex, recordUndo = true) { page ->
            page.copy(strokes = remaining)
        }
    }

    fun onEraserStrokeFinished() {
        // Upstream #1918: read lastDrawingTool from the LATEST state
        // inside the update — a snapshot taken before it can be stale
        // (e.g. FOUNTAIN_PEN default instead of the pencil just used).
        _uiState.update { state ->
            val cfg = state.toolConfig
            if (cfg.autoDeselectEraser && cfg.activeTool == ToolType.ERASER) {
                state.copy(toolConfig = cfg.copy(activeTool = cfg.lastDrawingTool))
            } else {
                state
            }
        }
    }

    fun onCircleToLassoTriggered(pageIndex: Int, strokeIds: Set<String>) {
        if (strokeIds.isEmpty()) return
        _uiState.update { state ->
            state.copy(
                toolConfig = state.toolConfig.copy(activeTool = ToolType.LASSO),
                selectedStrokeIds = strokeIds,
                selectedPageIndex = pageIndex,
                currentPageIndex = pageIndex,
                activePopover = EditorPopover.NONE,
            )
        }
    }

    // ---- Lasso Selection, Locking & Unlocking ----

    fun completeLasso(lassoPoints: List<StrokePoint>) =
        completeLasso(_uiState.value.currentPageIndex, lassoPoints)

    fun completeLasso(pageIndex: Int, lassoPoints: List<StrokePoint>) {
        val state = _uiState.value
        val page = state.document.pages.getOrNull(pageIndex) ?: return
        val selected = LassoEngine.selectStrokesSmart(
            strokes = page.strokes,
            lassoPath = lassoPoints,
            mode = state.toolConfig.lassoMode,
        )
        _uiState.update {
            it.copy(
                selectedStrokeIds = selected,
                selectedPageIndex = pageIndex,
                currentPageIndex = pageIndex,
            )
        }
    }

    fun tapLassoAt(pageIndex: Int, x: Float, y: Float) {
        val page = _uiState.value.document.pages.getOrNull(pageIndex) ?: return
        val hitId = LassoEngine.hitTestStrokeAtPoint(page.strokes, x, y)
        _uiState.update {
            it.copy(
                selectedStrokeIds = if (hitId != null) setOf(hitId) else emptySet(),
                selectedPageIndex = pageIndex,
                currentPageIndex = pageIndex,
            )
        }
    }

    fun dragSelection(dx: Float, dy: Float) {
        val state = _uiState.value
        val ids = state.selectedStrokeIds
        if (ids.isEmpty() || state.selectedStrokesAllLocked) return
        val recordFirst = !hasRecordedDragUndo
        if (recordFirst) hasRecordedDragUndo = true
        mutatePage(state.selectedPageIndex, recordUndo = recordFirst) { page ->
            page.copy(
                strokes = page.strokes.map { s ->
                    if (s.id in ids && !s.isLocked) s.shifted(dx, dy) else s
                },
            )
        }
    }

    fun transformSelectionLive(scaleDelta: Float, rotationDeltaRad: Float) {
        val state = _uiState.value
        val ids = state.selectedStrokeIds
        if (ids.isEmpty() || state.selectedStrokesAllLocked) return
        val page = state.document.pages.getOrNull(state.selectedPageIndex) ?: return
        val selected = page.strokes.filter { it.id in ids && !it.isLocked }
        if (selected.isEmpty()) return
        val union = selected.map { it.bounds }.reduce { a, b -> a.union(b) }
        val recordFirst = !hasRecordedDragUndo
        if (recordFirst) hasRecordedDragUndo = true
        mutatePage(state.selectedPageIndex, recordUndo = recordFirst) { p ->
            p.copy(
                strokes = p.strokes.map { s ->
                    if (s.id in ids && !s.isLocked) {
                        LassoEngine.transformStroke(
                            stroke = s,
                            pivotX = union.centerX,
                            pivotY = union.centerY,
                            scale = scaleDelta,
                            rotationRad = rotationDeltaRad,
                        )
                    } else {
                        s
                    }
                },
            )
        }
    }

    fun finishSelectionDrag() {
        hasRecordedDragUndo = false
        scheduleAutoSave()
    }

    fun copySelectedStrokes() {
        val state = _uiState.value
        val ids = state.selectedStrokeIds
        if (ids.isEmpty()) return
        val page = state.document.pages.getOrNull(state.selectedPageIndex) ?: return
        copiedStrokesClipboard = page.strokes.filter { it.id in ids }
        _uiState.update {
            it.copy(
                hasClipboardStrokes = copiedStrokesClipboard.isNotEmpty(),
                statusMessage = "Copied ${copiedStrokesClipboard.size} stroke(s)",
            )
        }
    }

    fun pasteCopiedStrokes() {
        if (copiedStrokesClipboard.isEmpty()) return
        val targetPage = _uiState.value.currentPageIndex
        val newIds = mutableSetOf<String>()
        mutatePage(targetPage, recordUndo = true) { page ->
            val pasted = copiedStrokesClipboard.map { s ->
                val newId = UUID.randomUUID().toString()
                newIds.add(newId)
                s.copy(id = newId, pageIndex = targetPage, isLocked = false).shifted(32f, 32f)
            }
            page.copy(strokes = page.strokes + pasted)
        }
        _uiState.update {
            it.copy(
                selectedStrokeIds = newIds,
                selectedPageIndex = targetPage,
                statusMessage = "Pasted ${newIds.size} stroke(s)",
            )
        }
    }

    fun duplicateSelectedStrokes() {
        val state = _uiState.value
        val ids = state.selectedStrokeIds
        if (ids.isEmpty()) return
        val newIds = mutableSetOf<String>()
        mutatePage(state.selectedPageIndex, recordUndo = true) { page ->
            val clones = page.strokes
                .filter { it.id in ids }
                .map { s ->
                    val newId = UUID.randomUUID().toString()
                    newIds.add(newId)
                    s.copy(id = newId, isLocked = false).shifted(28f, 28f)
                }
            page.copy(strokes = page.strokes + clones)
        }
        _uiState.update { it.copy(selectedStrokeIds = newIds) }
    }

    fun deleteSelectedStrokes() {
        val state = _uiState.value
        val ids = state.selectedStrokeIds
        if (ids.isEmpty()) return
        if (state.selectedStrokesAllLocked) {
            _uiState.update { it.copy(statusMessage = "Selection is locked — tap Unlock first") }
            return
        }
        mutatePage(state.selectedPageIndex, recordUndo = true) { page ->
            page.copy(strokes = page.strokes.filterNot { it.id in ids && !it.isLocked })
        }
        _uiState.update { it.copy(selectedStrokeIds = emptySet()) }
    }

    fun recolorSelectedStrokes(argb: Long) {
        val state = _uiState.value
        val ids = state.selectedStrokeIds
        if (ids.isEmpty() || state.selectedStrokesAllLocked) return
        mutatePage(state.selectedPageIndex, recordUndo = true) { page ->
            page.copy(
                strokes = page.strokes.map { s ->
                    if (s.id in ids && !s.isLocked) s.copy(colorArgb = argb) else s
                },
            )
        }
    }

    fun transformSelectedStrokes(scale: Float = 1f, rotationDegrees: Float = 0f) {
        val state = _uiState.value
        val ids = state.selectedStrokeIds
        if (ids.isEmpty() || state.selectedStrokesAllLocked) return
        val page = state.document.pages.getOrNull(state.selectedPageIndex) ?: return
        val selected = page.strokes.filter { it.id in ids && !it.isLocked }
        if (selected.isEmpty()) return
        val union = selected.map { it.bounds }.reduce { a, b -> a.union(b) }
        val rad = Math.toRadians(rotationDegrees.toDouble()).toFloat()
        mutatePage(state.selectedPageIndex, recordUndo = true) { p ->
            p.copy(
                strokes = p.strokes.map { s ->
                    if (s.id in ids && !s.isLocked) {
                        LassoEngine.transformStroke(s, union.centerX, union.centerY, scale = scale, rotationRad = rad)
                    } else {
                        s
                    }
                },
            )
        }
    }

    fun straightenSelectedHandwriting() {
        val state = _uiState.value
        val ids = state.selectedStrokeIds
        if (ids.isEmpty() || state.selectedStrokesAllLocked) return
        mutatePage(state.selectedPageIndex, recordUndo = true) { page ->
            val selected = page.strokes.filter { it.id in ids && !it.isLocked }
            val straightenedMap = LassoEngine.straightenHandwriting(selected).associateBy { it.id }
            page.copy(strokes = page.strokes.map { straightenedMap[it.id] ?: it })
        }
        _uiState.update { it.copy(statusMessage = "Handwriting straightened") }
    }

    /**
     * Toggles lock/unlock cleanly on selected strokes:
     * - Locking locks the strokes and keeps them highlighted (or shows locked badge) so user sees confirmation.
     * - Unlocking unlocks the strokes AND keeps them selected so user can immediately move/edit them!
     */
    fun toggleLockSelectedStrokes() {
        val state = _uiState.value
        val ids = state.selectedStrokeIds
        if (ids.isEmpty()) return
        val page = state.document.pages.getOrNull(state.selectedPageIndex) ?: return
        val shouldLock = page.strokes.any { it.id in ids && !it.isLocked }
        mutatePage(state.selectedPageIndex, recordUndo = true) { p ->
            p.copy(
                strokes = p.strokes.map { s ->
                    if (s.id in ids) s.copy(isLocked = shouldLock) else s
                },
            )
        }
        _uiState.update {
            it.copy(
                selectedStrokeIds = if (shouldLock) emptySet() else ids,
                statusMessage = if (shouldLock) {
                    "Locked ${ids.size} stroke(s) — tap or lasso again to Unlock"
                } else {
                    "Unlocked ${ids.size} stroke(s)"
                },
            )
        }
    }

    fun clearSelection() {
        _uiState.update { it.copy(selectedStrokeIds = emptySet(), selectedTableId = null) }
    }

    // ---- Study Tools: Study Tape, Insert Space, Floating TextBox / Sticky Notes, Tables, Images ----

    fun addStudyTape(bounds: RectBounds) = addStudyTape(_uiState.value.currentPageIndex, bounds)

    fun addStudyTape(pageIndex: Int, bounds: RectBounds) {
        val tape = StudyTapeItem(
            id = UUID.randomUUID().toString(),
            pageIndex = pageIndex,
            x = bounds.left,
            y = bounds.top,
            width = bounds.width,
            height = bounds.height,
            colorArgb = _uiState.value.toolConfig.colorArgb,
        )
        mutatePage(pageIndex, recordUndo = true) { page ->
            page.copy(studyTapes = page.studyTapes + tape)
        }
    }

    fun toggleStudyTape(tapeId: String) = toggleStudyTape(_uiState.value.currentPageIndex, tapeId)

    fun toggleStudyTape(pageIndex: Int, tapeId: String) {
        mutatePage(pageIndex, recordUndo = false) { page ->
            page.copy(
                studyTapes = page.studyTapes.map { t ->
                    if (t.id == tapeId) t.copy(isRevealed = !t.isRevealed) else t
                },
            )
        }
    }

    fun toggleAllStudyTapes() {
        val next = !_uiState.value.allTapesRevealed
        mutateCurrentPage(recordUndo = false) { page ->
            page.copy(studyTapes = page.studyTapes.map { it.copy(isRevealed = next) })
        }
        _uiState.update { it.copy(allTapesRevealed = next) }
    }

    fun applyInsertSpace(cutY: Float, deltaY: Float) =
        applyInsertSpace(_uiState.value.currentPageIndex, cutY, deltaY)

    fun applyInsertSpace(pageIndex: Int, cutY: Float, deltaY: Float) {
        mutatePage(pageIndex, recordUndo = true) { page ->
            InsertSpaceEngine.applyVerticalSpace(page, cutY, deltaY)
        }
    }

    fun addFloatingTextBox(x: Float, y: Float, isStickyNote: Boolean) =
        addFloatingTextBox(_uiState.value.currentPageIndex, x, y, isStickyNote)

    fun addFloatingTextBox(pageIndex: Int, x: Float, y: Float, isStickyNote: Boolean) {
        val box = FloatingTextBox(
            id = UUID.randomUUID().toString(),
            pageIndex = pageIndex,
            x = x.coerceAtLeast(24f),
            y = y.coerceAtLeast(24f),
            width = if (isStickyNote) 280f else 340f,
            height = if (isStickyNote) 200f else 124f,
            text = if (isStickyNote) "Sticky note…" else "",
            backgroundColorArgb = if (isStickyNote) 0xFFFFF3B0 else 0x00000000,
            isStickyNote = isStickyNote,
        )
        mutatePage(pageIndex, recordUndo = true) { page ->
            page.copy(textBoxes = page.textBoxes + box)
        }
    }

    fun updateTextBox(updated: FloatingTextBox) {
        mutatePage(updated.pageIndex, recordUndo = false) { page ->
            page.copy(textBoxes = page.textBoxes.map { if (it.id == updated.id) updated else it })
        }
    }

    fun deleteTextBox(pageIndex: Int, boxId: String) {
        mutatePage(pageIndex, recordUndo = true) { page ->
            page.copy(textBoxes = page.textBoxes.filterNot { it.id == boxId })
        }
    }

    fun deleteTextBox(boxId: String) = deleteTextBox(_uiState.value.currentPageIndex, boxId)

    // ---- Interactive Tables ----

    fun updatePendingTableConfig(rows: Int? = null, cols: Int? = null, headerEnabled: Boolean? = null) {
        _uiState.update { state ->
            state.copy(
                pendingTableRows = (rows ?: state.pendingTableRows).coerceIn(1, 10),
                pendingTableCols = (cols ?: state.pendingTableCols).coerceIn(1, 8),
                pendingTableHeader = headerEnabled ?: state.pendingTableHeader,
            )
        }
    }

    fun addTable(pageIndex: Int = _uiState.value.currentPageIndex, x: Float? = null, y: Float? = null) {
        val state = _uiState.value
        val page = state.document.pages.getOrElse(pageIndex) { state.currentPage }
        val rows = state.pendingTableRows
        val cols = state.pendingTableCols
        val tableW = (cols * 150f).coerceIn(280f, (page.width - 96f).coerceAtLeast(280f))
        val tableH = (rows * 68f).coerceIn(140f, (page.height - 160f).coerceAtLeast(180f))
        val placeX = (x ?: ((page.width - tableW) * 0.5f)).coerceIn(28f, (page.width - tableW - 28f).coerceAtLeast(28f))
        val placeY = (y ?: 180f).coerceIn(48f, (page.height - tableH - 48f).coerceAtLeast(48f))
        val table = NoteTable(
            id = UUID.randomUUID().toString(),
            pageIndex = pageIndex,
            x = placeX,
            y = placeY,
            width = tableW,
            height = tableH,
            rows = rows,
            cols = cols,
            cells = List(rows) { r -> List(cols) { c -> if (r == 0 && state.pendingTableHeader) "Col ${c + 1}" else "" } },
            headerEnabled = state.pendingTableHeader,
        )
        mutatePage(pageIndex, recordUndo = true) { p ->
            p.copy(tables = p.tables + table)
        }
        _uiState.update {
            it.copy(
                selectedTableId = table.id,
                activePopover = EditorPopover.NONE,
                statusMessage = "Inserted ${rows}×${cols} table",
            )
        }
    }

    fun selectTable(tableId: String?) {
        _uiState.update { it.copy(selectedTableId = tableId) }
    }

    fun updateTable(updated: NoteTable) {
        mutatePage(updated.pageIndex, recordUndo = false) { page ->
            page.copy(tables = page.tables.map { if (it.id == updated.id) updated else it })
        }
    }

    fun deleteTable(pageIndex: Int, tableId: String) {
        mutatePage(pageIndex, recordUndo = true) { page ->
            page.copy(tables = page.tables.filterNot { it.id == tableId })
        }
        _uiState.update { if (it.selectedTableId == tableId) it.copy(selectedTableId = null) else it }
    }

    // ---- Embedded Images ----

    fun importImageToCurrentPage(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                val imported = pdfManager.importImageFromUri(uri)
                val pageIdx = _uiState.value.currentPageIndex
                val page = _uiState.value.currentPage
                val maxW = (page.width * 0.52f).coerceIn(240f, 520f)
                val aspect = imported.height.toFloat() / imported.width.coerceAtLeast(1)
                val drawW = maxW
                val drawH = (drawW * aspect).coerceIn(140f, page.height * 0.55f)
                val item = PageImageItem(
                    id = UUID.randomUUID().toString(),
                    pageIndex = pageIdx,
                    localPath = imported.localPath,
                    x = ((page.width - drawW) * 0.5f).coerceAtLeast(32f),
                    y = 180f,
                    width = drawW,
                    height = drawH,
                )
                mutatePage(pageIdx, recordUndo = true) { p ->
                    p.copy(images = p.images + item)
                }
                _uiState.update { it.copy(statusMessage = "Image added to Page ${pageIdx + 1}") }
            }.onFailure {
                _uiState.update { st -> st.copy(statusMessage = "Failed to insert image: ${it.localizedMessage}") }
            }
        }
    }

    fun updateImage(updated: PageImageItem) {
        mutatePage(updated.pageIndex, recordUndo = false) { page ->
            page.copy(images = page.images.map { if (it.id == updated.id) updated else it })
        }
    }

    fun deleteImage(pageIndex: Int, imageId: String) {
        mutatePage(pageIndex, recordUndo = true) { page ->
            page.copy(images = page.images.filterNot { it.id == imageId })
        }
    }

    // ---- Pages, Refined Templates, Bookmarks, Undo/Redo, Export ----

    fun renameDocument(newTitle: String) {
        val clean = newTitle.trim().ifEmpty { "Untitled Note" }
        _uiState.update { state ->
            val updatedDoc = state.document.copy(title = clean)
            val updatedTabs = state.openTabs.map { tab ->
                if (tab.noteId == updatedDoc.id) tab.copy(title = clean) else tab
            }
            state.copy(document = updatedDoc, openTabs = updatedTabs)
        }
        scheduleAutoSave()
    }

    fun setCanvasMode(mode: CanvasMode) {
        _uiState.update { state ->
            state.copy(document = state.document.copy(canvasMode = mode))
        }
        scheduleAutoSave()
    }

    fun selectPage(index: Int) {
        val clamped = index.coerceIn(0, _uiState.value.document.pages.lastIndex.coerceAtLeast(0))
        _uiState.update {
            it.copy(
                currentPageIndex = clamped,
                selectedStrokeIds = emptySet(),
                document = it.document.copy(lastViewedPageIndex = clamped),
            )
        }
        prefetchPdfWindowAround(clamped)
        scheduleAutoSave()
    }

    fun addNewPageAfterCurrent() {
        insertPageAt(InsertPagePosition.AFTER_CURRENT)
    }

    fun insertPageAtSelectedPosition(): Int = insertPageAt(_uiState.value.insertPagePosition)

    fun insertPageAt(position: InsertPagePosition): Int {
        val state = _uiState.value
        val cur = state.currentPage
        val insertIdx = when (position) {
            InsertPagePosition.AFTER_CURRENT -> (state.currentPageIndex + 1).coerceIn(0, state.document.pages.size)
            InsertPagePosition.BEFORE_CURRENT -> state.currentPageIndex.coerceIn(0, state.document.pages.size)
            InsertPagePosition.FIRST -> 0
            InsertPagePosition.LAST -> state.document.pages.size
        }
        pushUndoSnapshot(state.document)
        val newPage = NotePage(
            index = insertIdx,
            width = cur.width,
            height = cur.height,
            paperTemplate = cur.paperTemplate,
            backgroundColorArgb = cur.backgroundColorArgb,
            lineSpacing = cur.lineSpacing,
            lineThickness = cur.lineThickness,
        )
        val newPages = state.document.pages.toMutableList().apply {
            add(insertIdx, newPage)
        }.mapIndexed { idx, p -> p.copy(index = idx) }
        _uiState.update {
            it.copy(
                document = it.document.copy(pages = newPages, lastViewedPageIndex = insertIdx),
                currentPageIndex = insertIdx,
                activePopover = EditorPopover.NONE,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
            )
        }
        prefetchPdfWindowAround(insertIdx)
        scheduleAutoSave()
        return insertIdx
    }

    fun duplicatePage(pageIndex: Int) {
        val state = _uiState.value
        val src = state.document.pages.getOrNull(pageIndex) ?: return
        pushUndoSnapshot(state.document)
        val clone = src.copy(
            strokes = src.strokes.map { it.copy(id = UUID.randomUUID().toString()) },
            studyTapes = src.studyTapes.map { it.copy(id = UUID.randomUUID().toString()) },
            textBoxes = src.textBoxes.map { it.copy(id = UUID.randomUUID().toString()) },
            tables = src.tables.map { it.copy(id = UUID.randomUUID().toString()) },
            images = src.images.map { it.copy(id = UUID.randomUUID().toString()) },
        )
        val newPages = state.document.pages.toMutableList().apply {
            add(pageIndex + 1, clone)
        }.mapIndexed { idx, p -> p.copy(index = idx) }
        _uiState.update {
            it.copy(
                document = it.document.copy(pages = newPages),
                currentPageIndex = pageIndex + 1,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
            )
        }
        scheduleAutoSave()
    }

    fun movePage(fromIndex: Int, toIndex: Int) {
        val pages = _uiState.value.document.pages
        if (fromIndex !in pages.indices || toIndex !in pages.indices || fromIndex == toIndex) return
        pushUndoSnapshot(_uiState.value.document)
        val mutable = pages.toMutableList()
        val item = mutable.removeAt(fromIndex)
        mutable.add(toIndex, item)
        val reindexed = mutable.mapIndexed { idx, p -> p.copy(index = idx) }
        _uiState.update {
            it.copy(
                document = it.document.copy(pages = reindexed),
                currentPageIndex = toIndex,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
            )
        }
        scheduleAutoSave()
    }

    fun deletePage(pageIndex: Int) {
        val pages = _uiState.value.document.pages
        if (pages.size <= 1 || pageIndex !in pages.indices) return
        pushUndoSnapshot(_uiState.value.document)
        val remaining = pages.filterIndexed { i, _ -> i != pageIndex }.mapIndexed { idx, p -> p.copy(index = idx) }
        val nextIdx = _uiState.value.currentPageIndex.coerceIn(0, remaining.lastIndex)
        _uiState.update {
            it.copy(
                document = it.document.copy(pages = remaining),
                currentPageIndex = nextIdx,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
            )
        }
        prefetchPdfWindowAround(nextIdx)
        scheduleAutoSave()
    }

    fun toggleCurrentPageBookmark() {
        mutateCurrentPage(recordUndo = false) { page ->
            page.copy(isBookmarked = !page.isBookmarked)
        }
    }

    fun setCurrentPageTemplate(template: PaperTemplate, applyToAll: Boolean = false) {
        if (applyToAll) {
            mutateAllPages(recordUndo = true) { it.copy(paperTemplate = template) }
        } else {
            mutateCurrentPage(recordUndo = true) { it.copy(paperTemplate = template) }
        }
    }

    fun setCurrentPageColor(colorArgb: Long, applyToAll: Boolean = false) {
        if (applyToAll) {
            mutateAllPages(recordUndo = true) { it.copy(backgroundColorArgb = colorArgb) }
        } else {
            mutateCurrentPage(recordUndo = true) { it.copy(backgroundColorArgb = colorArgb) }
        }
    }

    fun setCurrentPageLineSpacing(spacing: Float, applyToAll: Boolean = false) {
        val clamped = spacing.coerceIn(22f, 72f)
        if (applyToAll) {
            mutateAllPages(recordUndo = true) { it.copy(lineSpacing = clamped) }
        } else {
            mutateCurrentPage(recordUndo = true) { it.copy(lineSpacing = clamped) }
        }
    }

    fun toggleCurrentPageOrientation() {
        mutateCurrentPage(recordUndo = true) { page ->
            page.copy(width = page.height, height = page.width)
        }
    }

    fun toggleDarkModeAutoInvert() {
        _uiState.update { state ->
            state.copy(
                document = state.document.copy(darkModeAutoInvert = !state.document.darkModeAutoInvert),
                pdfPageBitmaps = emptyMap(),
            )
        }
        prefetchPdfWindowAround(_uiState.value.currentPageIndex)
        scheduleAutoSave()
    }

    fun setShowPageOverview(show: Boolean) {
        _uiState.update { it.copy(showPageOverview = show, activePopover = EditorPopover.NONE) }
    }

    fun undo() {
        val previous = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(_uiState.value.document)
        val nextIdx = _uiState.value.currentPageIndex.coerceIn(0, previous.pages.lastIndex.coerceAtLeast(0))
        _uiState.update {
            it.copy(
                document = previous,
                currentPageIndex = nextIdx,
                selectedStrokeIds = emptySet(),
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
            )
        }
        scheduleAutoSave()
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(_uiState.value.document)
        val nextIdx = _uiState.value.currentPageIndex.coerceIn(0, next.pages.lastIndex.coerceAtLeast(0))
        _uiState.update {
            it.copy(
                document = next,
                currentPageIndex = nextIdx,
                selectedStrokeIds = emptySet(),
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
            )
        }
        scheduleAutoSave()
    }

    fun exportToSbn2(onReady: (File) -> Unit) {
        viewModelScope.launch {
            runCatching {
                val file = repository.exportSbn2(_uiState.value.document)
                _uiState.update { it.copy(statusMessage = "Exported ${file.name}") }
                onReady(file)
            }.onFailure {
                _uiState.update { st -> st.copy(statusMessage = "Export failed: ${it.localizedMessage}") }
            }
        }
    }

    fun exportToPdf(onReady: (File) -> Unit) {
        viewModelScope.launch {
            runCatching {
                val file = pdfManager.exportNoteToPdf(_uiState.value.document)
                _uiState.update { it.copy(statusMessage = "Exported ${file.name}") }
                onReady(file)
            }.onFailure {
                _uiState.update { st -> st.copy(statusMessage = "PDF export failed: ${it.localizedMessage}") }
            }
        }
    }
    // Upstream #1780: PNG export did not exist; the share sheet never
    // appeared. Export the current page bitmap (PDF background if the
    // page has one, else a paper-coloured canvas with ink re-drawn by
    // the caller-visible page bitmaps map) as PNG and hand it to the
    // same share path as PDF/.sbn2.
    fun exportToPng(onReady: (File) -> Unit) {
        viewModelScope.launch {
            runCatching {
                val state = _uiState.value
                val file = pdfManager.exportPageBitmapToPng(
                    document = state.document,
                    pageIndex = state.currentPageIndex,
                    fallbackBitmap = state.pdfPageBitmap,
                    invertForDarkMode = darkModeActive && state.document.darkModeAutoInvert,
                )
                _uiState.update { it.copy(statusMessage = "Exported ${file.name}") }
                onReady(file)
            }.onFailure {
                _uiState.update { st -> st.copy(statusMessage = "PNG export failed: ${it.localizedMessage}") }
            }
        }
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    fun flushPendingSave() {
        autoSaveJob?.cancel()
        val state = _uiState.value
        if (!state.isLoaded || state.document.id.isBlank()) return
        val snapshot = state.document
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            repository.saveDocument(snapshot)
        }
    }

    private fun mutateCurrentPage(recordUndo: Boolean, transform: (NotePage) -> NotePage) =
        mutatePage(_uiState.value.currentPageIndex, recordUndo, transform)

    private fun mutatePage(pageIndex: Int, recordUndo: Boolean, transform: (NotePage) -> NotePage) {
        val state = _uiState.value
        if (recordUndo) pushUndoSnapshot(state.document)
        val clamped = pageIndex.coerceIn(0, state.document.pages.lastIndex.coerceAtLeast(0))
        val updatedPages = state.document.pages.mapIndexed { i, p ->
            if (i == clamped) transform(p) else p
        }
        _uiState.update {
            it.copy(
                document = it.document.copy(pages = updatedPages),
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
            )
        }
        scheduleAutoSave()
    }

    private fun mutateAllPages(recordUndo: Boolean, transform: (NotePage) -> NotePage) {
        val state = _uiState.value
        if (recordUndo) pushUndoSnapshot(state.document)
        val updatedPages = state.document.pages.map(transform)
        _uiState.update {
            it.copy(
                document = it.document.copy(pages = updatedPages),
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
            )
        }
        scheduleAutoSave()
    }

    private fun pushUndoSnapshot(doc: NoteDocument) {
        undoStack.addLast(doc)
        if (undoStack.size > 60) undoStack.removeFirst()
        redoStack.clear()
    }

    private fun scheduleAutoSave() {
        autoSaveJob?.cancel()
        autoSaveJob = viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true) }
            delay(650L)
            val doc = _uiState.value.document
            if (doc.id.isNotBlank()) {
                repository.saveDocument(doc)
            }
            _uiState.update { it.copy(isSaving = false) }
        }
    }

    private fun prefetchPdfWindowAround(centerPageIndex: Int, targetWidthPx: Int = 1800) {
        val state = _uiState.value
        val pdfPath = state.document.pdfSourcePath ?: return
        val invert = darkModeActive && state.document.darkModeAutoInvert
        val windowIndices = ((centerPageIndex - 1)..(centerPageIndex + 2))
            .filter { it in state.document.pages.indices }
        pdfPrefetchJob?.cancel()
        pdfPrefetchJob = viewModelScope.launch {
            // Upstream #1209: keep only the current window. Previously
            // entries were only ever added, so scrolling a large PDF
            // accumulated ~17MB bitmaps per visited page until OOM.
            // We drop references (never recycle(): the same Bitmap
            // instances are shared with PdfDocumentManager's tile LRU).
            val updated = _uiState.value.pdfPageBitmaps
                .filterKeys { it in windowIndices }
                .toMutableMap()
            var changed = updated.size != _uiState.value.pdfPageBitmaps.size
            // Zoom re-render (#1617): entries already present were rendered
            // at the previous bucket width — evict them so this pass
            // re-renders at targetWidthPx instead of keeping blurry bitmaps.
            if (targetWidthPx != 1800) {
                updated.keys.removeAll(windowIndices.toSet())
                changed = true
            }
            for (pageIdx in windowIndices) {
                val pdfIdx = state.document.pages[pageIdx].pdfPageIndex ?: continue
                if (updated.containsKey(pageIdx)) continue
                val bmp = pdfManager.renderPageBitmap(
                    localPath = pdfPath,
                    pageIndex = pdfIdx,
                    targetWidthPx = targetWidthPx,
                    invertForDarkMode = invert,
                )
                if (bmp != null) {
                    updated[pageIdx] = bmp
                    changed = true
                }
            }
            if (changed) {
                _uiState.update { it.copy(pdfPageBitmaps = updated) }
            }
        }
    }

    private fun isDrawingTool(tool: ToolType): Boolean = when (tool) {
        ToolType.BALLPOINT_PEN,
        ToolType.FOUNTAIN_PEN,
        ToolType.BRUSH_PEN,
        ToolType.PENCIL,
        ToolType.WATERCOLOR,
        ToolType.CALLIGRAPHY,
        ToolType.HIGHLIGHTER,
        ToolType.SHAPES -> true
        else -> false
    }

    private fun popoverForTool(tool: ToolType): EditorPopover = when (tool) {
        ToolType.BALLPOINT_PEN, ToolType.FOUNTAIN_PEN, ToolType.BRUSH_PEN -> EditorPopover.PEN_SETTINGS
        ToolType.PENCIL, ToolType.WATERCOLOR, ToolType.CALLIGRAPHY -> EditorPopover.CREATIVE_BRUSH
        ToolType.HIGHLIGHTER -> EditorPopover.HIGHLIGHTER_SETTINGS
        ToolType.ERASER -> EditorPopover.ERASER_SETTINGS
        ToolType.LASSO -> EditorPopover.LASSO_SETTINGS
        ToolType.SHAPES -> EditorPopover.SHAPE_SETTINGS
        ToolType.TABLE -> EditorPopover.TABLE_SETTINGS
        else -> EditorPopover.STUDY_TOOLS
    }

    override fun onCleared() {
        flushPendingSave()
        super.onCleared()
    }
}
