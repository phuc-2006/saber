package com.saber.android.feature.editor

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.saber.android.core.database.NoteRepository
import com.saber.android.core.database.PreferencesRepository
import com.saber.android.core.model.CanvasMode
import com.saber.android.core.model.EraserFilter
import com.saber.android.core.model.EraserMode
import com.saber.android.core.model.FloatingTextBox
import com.saber.android.core.model.InkStroke
import com.saber.android.core.model.LaserMode
import com.saber.android.core.model.LassoMode
import com.saber.android.core.model.LineStyle
import com.saber.android.core.model.NoteDocument
import com.saber.android.core.model.NotePage
import com.saber.android.core.model.PaperTemplate
import com.saber.android.core.model.RectBounds
import com.saber.android.core.model.RulerMode
import com.saber.android.core.model.ShapeKind
import com.saber.android.core.model.StrokePoint
import com.saber.android.core.model.StudyTapeItem
import com.saber.android.core.model.ToolConfiguration
import com.saber.android.core.model.ToolType
import com.saber.android.core.model.ToolboxDockPosition
import com.saber.android.core.pdf.PdfDocumentManager
import com.saber.android.engine.ink.InsertSpaceEngine
import com.saber.android.engine.ink.LassoEngine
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
    STUDY_TOOLS,
    COLOR_PALETTE,
    PAGE_SETTINGS,
    EXPORT_MENU,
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
    val toolConfig: ToolConfiguration = ToolConfiguration(),
    val dockPosition: ToolboxDockPosition = ToolboxDockPosition.TOP,
    val activePopover: EditorPopover = EditorPopover.NONE,
    val selectedStrokeIds: Set<String> = emptySet(),
    val rulerState: RulerState = RulerState(),
    val zoomboxVisible: Boolean = false,
    val zoomboxRegion: RectBounds = RectBounds(80f, 140f, 460f, 300f),
    val viewportScale: Float = 1f,
    val viewportOffsetX: Float = 0f,
    val viewportOffsetY: Float = 0f,
    val zoomLocked: Boolean = false,
    val twoFingerUndoEnabled: Boolean = true,
    val showPageOverview: Boolean = false,
    val pdfPageBitmap: Bitmap? = null,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val isSaving: Boolean = false,
    val allTapesRevealed: Boolean = false,
    val statusMessage: String? = null,
) {
    val currentPage: NotePage
        get() = document.pages.getOrElse(currentPageIndex) { document.pages.firstOrNull() ?: NotePage(0) }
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
    private var autoSaveJob: Job? = null
    private var darkModeActive = false
    private var hasRecordedDragUndo = false

    fun openNote(noteId: String, isDarkMode: Boolean) {
        darkModeActive = isDarkMode
        viewModelScope.launch {
            flushPendingSave()
            val prefs = preferencesRepository.preferences.first()
            val doc = repository.loadDocument(noteId)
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
                    openTabs = tabs,
                    dockPosition = prefs.toolboxDockPosition,
                    twoFingerUndoEnabled = prefs.twoFingerUndoEnabled,
                    selectedStrokeIds = emptySet(),
                    activePopover = EditorPopover.NONE,
                    canUndo = false,
                    canRedo = false,
                    toolConfig = state.toolConfig.copy(
                        fingerDrawingEnabled = prefs.fingerDrawingEnabled,
                        stabilization = prefs.stabilization,
                        holdToDrawEnabled = prefs.holdToDrawEnabled,
                        scribbleToEraseEnabled = prefs.scribbleToEraseEnabled,
                        autoDeselectEraser = prefs.autoDeselectEraser,
                    ),
                )
            }
            loadPdfBackgroundIfNeeded()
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
            loadPdfBackgroundIfNeeded()
        }
    }

    fun selectTool(tool: ToolType) {
        _uiState.update { state ->
            val current = state.toolConfig.activeTool
            if (current == tool) {
                // Tapping active tool toggles its anchored popover (zero canvas reflow)
                val targetPopover = popoverForTool(tool)
                state.copy(
                    activePopover = if (state.activePopover == targetPopover) EditorPopover.NONE else targetPopover,
                )
            } else {
                val lastDraw = if (isDrawingTool(tool)) tool else state.toolConfig.lastDrawingTool
                state.copy(
                    toolConfig = state.toolConfig.copy(activeTool = tool, lastDrawingTool = lastDraw),
                    activePopover = EditorPopover.NONE,
                    selectedStrokeIds = if (tool == ToolType.LASSO) state.selectedStrokeIds else emptySet(),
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
        _uiState.update { it.copy(activePopover = EditorPopover.NONE) }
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
        // If strokes are selected via Lasso, recolor them immediately
        if (_uiState.value.selectedStrokeIds.isNotEmpty()) {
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
            val next = transform(state.toolConfig)
            state.copy(toolConfig = next)
        }
        val cfg = _uiState.value.toolConfig
        viewModelScope.launch {
            preferencesRepository.setFingerDrawing(cfg.fingerDrawingEnabled)
            preferencesRepository.setStabilization(cfg.stabilization)
            preferencesRepository.setHoldToDraw(cfg.holdToDrawEnabled)
            preferencesRepository.setScribbleToErase(cfg.scribbleToEraseEnabled)
            preferencesRepository.setAutoDeselectEraser(cfg.autoDeselectEraser)
        }
    }

    fun setDockPosition(position: ToolboxDockPosition) {
        _uiState.update { it.copy(dockPosition = position) }
        viewModelScope.launch { preferencesRepository.setToolboxDock(position) }
    }

    fun toggleRuler(mode: RulerMode? = null) {
        _uiState.update { state ->
            val nextVisible = if (mode != null) true else !state.rulerState.visible
            state.copy(
                rulerState = state.rulerState.copy(
                    visible = nextVisible,
                    mode = mode ?: state.rulerState.mode,
                ),
                activePopover = EditorPopover.NONE,
            )
        }
    }

    fun updateRuler(transform: (RulerState) -> RulerState) {
        _uiState.update { it.copy(rulerState = transform(it.rulerState)) }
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
        _uiState.update {
            it.copy(viewportScale = scale, viewportOffsetX = offsetX, viewportOffsetY = offsetY)
        }
    }

    // ---- Stroke & Page Mutations (all Undo/Redo tracked) ----

    fun commitStroke(stroke: InkStroke) {
        mutateCurrentPage(recordUndo = true) { page ->
            val updated = page.copy(strokes = page.strokes + stroke)
            // In Infinite Canvas mode, auto-expand page dimensions if stroke approaches edges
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

    fun replacePageStrokesAfterErase(remaining: List<InkStroke>) {
        mutateCurrentPage(recordUndo = true) { page ->
            page.copy(strokes = remaining)
        }
        val cfg = _uiState.value.toolConfig
        if (cfg.autoDeselectEraser && cfg.activeTool == ToolType.ERASER) {
            _uiState.update {
                it.copy(toolConfig = it.toolConfig.copy(activeTool = cfg.lastDrawingTool))
            }
        }
    }

    fun completeLasso(lassoPoints: List<StrokePoint>) {
        val state = _uiState.value
        val selected = LassoEngine.selectStrokes(
            strokes = state.currentPage.strokes,
            lassoPath = lassoPoints,
            mode = state.toolConfig.lassoMode,
        )
        _uiState.update { it.copy(selectedStrokeIds = selected) }
    }

    fun dragSelection(dx: Float, dy: Float) {
        val ids = _uiState.value.selectedStrokeIds
        if (ids.isEmpty()) return
        val recordFirst = !hasRecordedDragUndo
        if (recordFirst) hasRecordedDragUndo = true
        mutateCurrentPage(recordUndo = recordFirst) { page ->
            page.copy(
                strokes = page.strokes.map { s ->
                    if (s.id in ids) s.shifted(dx, dy) else s
                },
            )
        }
    }

    fun finishSelectionDrag() {
        hasRecordedDragUndo = false
        scheduleAutoSave()
    }

    fun duplicateSelectedStrokes() {
        val ids = _uiState.value.selectedStrokeIds
        if (ids.isEmpty()) return
        val newIds = mutableSetOf<String>()
        mutateCurrentPage(recordUndo = true) { page ->
            val clones = page.strokes
                .filter { it.id in ids }
                .map { s ->
                    val newId = UUID.randomUUID().toString()
                    newIds.add(newId)
                    s.copy(id = newId).shifted(28f, 28f)
                }
            page.copy(strokes = page.strokes + clones)
        }
        _uiState.update { it.copy(selectedStrokeIds = newIds) }
    }

    fun deleteSelectedStrokes() {
        val ids = _uiState.value.selectedStrokeIds
        if (ids.isEmpty()) return
        mutateCurrentPage(recordUndo = true) { page ->
            page.copy(strokes = page.strokes.filterNot { it.id in ids })
        }
        _uiState.update { it.copy(selectedStrokeIds = emptySet()) }
    }

    fun recolorSelectedStrokes(argb: Long) {
        val ids = _uiState.value.selectedStrokeIds
        if (ids.isEmpty()) return
        mutateCurrentPage(recordUndo = true) { page ->
            page.copy(
                strokes = page.strokes.map { s ->
                    if (s.id in ids) s.copy(colorArgb = argb) else s
                },
            )
        }
    }

    fun transformSelectedStrokes(scale: Float = 1f, rotationDegrees: Float = 0f) {
        val ids = _uiState.value.selectedStrokeIds
        if (ids.isEmpty()) return
        val selected = _uiState.value.currentPage.strokes.filter { it.id in ids }
        if (selected.isEmpty()) return
        val union = selected.map { it.bounds }.reduce { a, b -> a.union(b) }
        val rad = Math.toRadians(rotationDegrees.toDouble()).toFloat()
        mutateCurrentPage(recordUndo = true) { page ->
            page.copy(
                strokes = page.strokes.map { s ->
                    if (s.id in ids) {
                        LassoEngine.transformStroke(s, union.centerX, union.centerY, scale = scale, rotationRad = rad)
                    } else {
                        s
                    }
                },
            )
        }
    }

    fun straightenSelectedHandwriting() {
        val ids = _uiState.value.selectedStrokeIds
        if (ids.isEmpty()) return
        mutateCurrentPage(recordUndo = true) { page ->
            val selected = page.strokes.filter { it.id in ids }
            val straightenedMap = LassoEngine.straightenHandwriting(selected).associateBy { it.id }
            page.copy(strokes = page.strokes.map { straightenedMap[it.id] ?: it })
        }
        _uiState.update { it.copy(statusMessage = "Handwriting straightened") }
    }

    fun toggleLockSelectedStrokes() {
        val ids = _uiState.value.selectedStrokeIds
        if (ids.isEmpty()) return
        mutateCurrentPage(recordUndo = true) { page ->
            val anyUnlocked = page.strokes.any { it.id in ids && !it.isLocked }
            page.copy(
                strokes = page.strokes.map { s ->
                    if (s.id in ids) s.copy(isLocked = anyUnlocked) else s
                },
            )
        }
        _uiState.update { it.copy(selectedStrokeIds = emptySet()) }
    }

    fun clearSelection() {
        _uiState.update { it.copy(selectedStrokeIds = emptySet()) }
    }

    // ---- Study Tools: Study Tape, Insert Space, Floating TextBox / Sticky Notes ----

    fun addStudyTape(bounds: RectBounds) {
        val tape = StudyTapeItem(
            id = UUID.randomUUID().toString(),
            pageIndex = _uiState.value.currentPageIndex,
            x = bounds.left,
            y = bounds.top,
            width = bounds.width,
            height = bounds.height,
            colorArgb = _uiState.value.toolConfig.colorArgb,
        )
        mutateCurrentPage(recordUndo = true) { page ->
            page.copy(studyTapes = page.studyTapes + tape)
        }
    }

    fun toggleStudyTape(tapeId: String) {
        mutateCurrentPage(recordUndo = false) { page ->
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

    fun applyInsertSpace(cutY: Float, deltaY: Float) {
        mutateCurrentPage(recordUndo = true) { page ->
            InsertSpaceEngine.applyVerticalSpace(page, cutY, deltaY)
        }
    }

    fun addFloatingTextBox(x: Float, y: Float, isStickyNote: Boolean) {
        val box = FloatingTextBox(
            id = UUID.randomUUID().toString(),
            pageIndex = _uiState.value.currentPageIndex,
            x = x.coerceAtLeast(24f),
            y = y.coerceAtLeast(24f),
            width = if (isStickyNote) 260f else 320f,
            height = if (isStickyNote) 200f else 120f,
            text = if (isStickyNote) "Sticky note…" else "",
            backgroundColorArgb = if (isStickyNote) 0xFFFFF3B0 else 0x00000000,
            isStickyNote = isStickyNote,
        )
        mutateCurrentPage(recordUndo = true) { page ->
            page.copy(textBoxes = page.textBoxes + box)
        }
    }

    fun updateTextBox(updated: FloatingTextBox) {
        mutateCurrentPage(recordUndo = false) { page ->
            page.copy(textBoxes = page.textBoxes.map { if (it.id == updated.id) updated else it })
        }
    }

    fun deleteTextBox(boxId: String) {
        mutateCurrentPage(recordUndo = true) { page ->
            page.copy(textBoxes = page.textBoxes.filterNot { it.id == boxId })
        }
    }

    // ---- Pages, Templates, Bookmarks, Undo/Redo, Export ----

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

    fun selectPage(index: Int) {
        val clamped = index.coerceIn(0, _uiState.value.document.pages.lastIndex.coerceAtLeast(0))
        _uiState.update {
            it.copy(
                currentPageIndex = clamped,
                selectedStrokeIds = emptySet(),
                document = it.document.copy(lastViewedPageIndex = clamped),
            )
        }
        loadPdfBackgroundIfNeeded()
        scheduleAutoSave()
    }

    fun addNewPageAfterCurrent() {
        val state = _uiState.value
        val template = state.currentPage.paperTemplate
        val w = state.currentPage.width
        val h = state.currentPage.height
        val insertIdx = (state.currentPageIndex + 1).coerceIn(0, state.document.pages.size)
        pushUndoSnapshot(state.document)
        val newPages = state.document.pages.toMutableList().apply {
            add(insertIdx, NotePage(index = insertIdx, width = w, height = h, paperTemplate = template))
        }.mapIndexed { idx, p -> p.copy(index = idx) }
        _uiState.update {
            it.copy(
                document = it.document.copy(pages = newPages, lastViewedPageIndex = insertIdx),
                currentPageIndex = insertIdx,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
            )
        }
        loadPdfBackgroundIfNeeded()
        scheduleAutoSave()
    }

    fun duplicatePage(pageIndex: Int) {
        val state = _uiState.value
        val src = state.document.pages.getOrNull(pageIndex) ?: return
        pushUndoSnapshot(state.document)
        val clone = src.copy(
            strokes = src.strokes.map { it.copy(id = UUID.randomUUID().toString()) },
            studyTapes = src.studyTapes.map { it.copy(id = UUID.randomUUID().toString()) },
            textBoxes = src.textBoxes.map { it.copy(id = UUID.randomUUID().toString()) },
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
        loadPdfBackgroundIfNeeded()
        scheduleAutoSave()
    }

    fun toggleCurrentPageBookmark() {
        mutateCurrentPage(recordUndo = false) { page ->
            page.copy(isBookmarked = !page.isBookmarked)
        }
    }

    fun setCurrentPageTemplate(template: PaperTemplate) {
        mutateCurrentPage(recordUndo = true) { page ->
            page.copy(paperTemplate = template)
        }
    }

    fun toggleDarkModeAutoInvert() {
        _uiState.update { state ->
            state.copy(document = state.document.copy(darkModeAutoInvert = !state.document.darkModeAutoInvert))
        }
        loadPdfBackgroundIfNeeded()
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

    private fun mutateCurrentPage(recordUndo: Boolean, transform: (NotePage) -> NotePage) {
        val state = _uiState.value
        if (recordUndo) pushUndoSnapshot(state.document)
        val idx = state.currentPageIndex
        val updatedPages = state.document.pages.mapIndexed { i, p ->
            if (i == idx) transform(p) else p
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

    private fun loadPdfBackgroundIfNeeded() {
        val state = _uiState.value
        val pdfPath = state.document.pdfSourcePath
        val pdfIdx = state.currentPage.pdfPageIndex
        if (pdfPath == null || pdfIdx == null) {
            _uiState.update { it.copy(pdfPageBitmap = null) }
            return
        }
        val invert = darkModeActive && state.document.darkModeAutoInvert
        viewModelScope.launch {
            val bmp = pdfManager.renderPageBitmap(
                localPath = pdfPath,
                pageIndex = pdfIdx,
                targetWidthPx = 1400,
                invertForDarkMode = invert,
            )
            _uiState.update { it.copy(pdfPageBitmap = bmp) }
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
        else -> EditorPopover.STUDY_TOOLS
    }

    override fun onCleared() {
        flushPendingSave()
        super.onCleared()
    }
}
