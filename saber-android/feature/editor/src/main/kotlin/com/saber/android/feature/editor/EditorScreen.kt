package com.saber.android.feature.editor

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.saber.android.core.designsystem.FloatingPillSurface
import com.saber.android.core.designsystem.PillIconButton
import com.saber.android.core.designsystem.SaberThemeExtras
import com.saber.android.core.model.InkStroke
import com.saber.android.core.model.RectBounds
import com.saber.android.core.model.StrokePoint
import com.saber.android.core.model.StylusButtonAction
import com.saber.android.core.model.ToolboxDockPosition
import com.saber.android.engine.ink.InkCanvasCallbacks
import com.saber.android.engine.ink.LowLatencyInkCanvasView
import com.saber.android.engine.ink.RulerState
import java.io.File

@Composable
fun EditorScreen(
    noteId: String,
    isDarkTheme: Boolean = isSystemInDarkTheme(),
    onNavigateBack: () -> Unit,
    viewModel: EditorViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val surroundColor = SaberThemeExtras.colors.canvasSurround.toArgb()
    val primaryColorInt = MaterialTheme.colorScheme.primary.toArgb()
    val pillBgInt = SaberThemeExtras.colors.pillBackground.toArgb()
    var canvasViewRef by remember { mutableStateOf<LowLatencyInkCanvasView?>(null) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showGoToPageDialog by remember { mutableStateOf(false) }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            viewModel.importImageToCurrentPage(uri)
        }
    }

    LaunchedEffect(noteId) {
        viewModel.openNote(noteId, isDarkTheme)
    }

    LaunchedEffect(isDarkTheme) {
        viewModel.updateDarkMode(isDarkTheme)
    }

    LaunchedEffect(uiState.statusMessage) {
        uiState.statusMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusMessage()
        }
    }

    DisposableEffect(Unit) {
        onDispose { viewModel.flushPendingSave() }
    }

    fun shareFile(file: File, mimeType: String) {
        runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "Share ${file.name}"))
        }
    }

    val invertCanvas = isDarkTheme && uiState.document.darkModeAutoInvert

    Box(modifier = Modifier.fillMaxSize()) {
        // Continuous Multi-Page GPU Vector Ink Surface (true Stylus vs Finger + Palm Rejection!)
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                LowLatencyInkCanvasView(ctx).apply {
                    callbacks = object : InkCanvasCallbacks {
                        override fun onCanvasTouchStarted() = viewModel.dismissPopover()
                        override fun onStrokeCommitted(pageIndex: Int, stroke: InkStroke) =
                            viewModel.commitStroke(pageIndex, stroke)
                        override fun onStrokesErased(pageIndex: Int, updatedStrokes: List<InkStroke>) =
                            viewModel.replacePageStrokesAfterErase(pageIndex, updatedStrokes)
                        override fun onEraserStrokeFinished() = viewModel.onEraserStrokeFinished()
                        override fun onLassoCompleted(pageIndex: Int, lassoPoints: List<StrokePoint>) =
                            viewModel.completeLasso(pageIndex, lassoPoints)
                        override fun onCircleToLassoTriggered(pageIndex: Int, strokeIds: Set<String>) =
                            viewModel.onCircleToLassoTriggered(pageIndex, strokeIds)
                        override fun onLassoTapped(pageIndex: Int, x: Float, y: Float) =
                            viewModel.tapLassoAt(pageIndex, x, y)
                        override fun onSelectionDragged(dx: Float, dy: Float) = viewModel.dragSelection(dx, dy)
                        override fun onSelectionTransformed(scaleDelta: Float, rotationDeltaRad: Float) =
                            viewModel.transformSelectionLive(scaleDelta, rotationDeltaRad)
                        override fun onSelectionDragEnded() = viewModel.finishSelectionDrag()
                        override fun onStudyTapeAdded(pageIndex: Int, rect: RectBounds) =
                            viewModel.addStudyTape(pageIndex, rect)
                        override fun onStudyTapeTapped(pageIndex: Int, tapeId: String) =
                            viewModel.toggleStudyTape(pageIndex, tapeId)
                        override fun onInsertSpaceDragged(pageIndex: Int, cutY: Float, deltaY: Float) =
                            viewModel.applyInsertSpace(pageIndex, cutY, deltaY)
                        override fun onTextBoxRequested(pageIndex: Int, x: Float, y: Float, isStickyNote: Boolean) =
                            viewModel.addFloatingTextBox(pageIndex, x, y, isStickyNote)
                        override fun onTableRequested(pageIndex: Int, x: Float, y: Float) =
                            viewModel.addTable(pageIndex, x, y)
                        override fun onRulerMoved(rulerState: RulerState) = viewModel.onRulerMoved(rulerState)
                        override fun onActivePageChanged(pageIndex: Int) = viewModel.onActivePageScrolled(pageIndex)
                        override fun onAddPageRequested() {
                            viewModel.addNewPageAfterCurrent()
                        }
                        override fun onStylusAutoDetected() = viewModel.onStylusAutoDetected()
                        override fun onStylusButtonAction(action: StylusButtonAction) =
                            viewModel.onStylusButtonAction(action)
                        override fun onTwoFingerTapUndo() = viewModel.undo()
                        override fun onThreeFingerTapRedo() = viewModel.redo()
                        override fun onViewportChanged(scale: Float, offsetX: Float, offsetY: Float) =
                            viewModel.onViewportChanged(scale, offsetX, offsetY)
                    }
                    canvasViewRef = this
                }
            },
            update = { view ->
                view.updateState(
                    documentPages = uiState.document.pages,
                    mode = uiState.document.canvasMode,
                    activePageIndex = uiState.currentPageIndex,
                    pdfPageBitmaps = uiState.pdfPageBitmaps,
                    toolConfiguration = uiState.toolConfig,
                    invertDark = invertCanvas,
                    selectedIds = uiState.selectedStrokeIds,
                    selectedOnPageIndex = uiState.selectedPageIndex,
                    ruler = uiState.rulerState,
                    isZoomboxVisible = uiState.zoomboxVisible,
                    zoomboxRect = uiState.zoomboxRegion,
                    twoFingerUndo = uiState.twoFingerUndoEnabled,
                    isZoomLocked = uiState.zoomLocked,
                    surroundColor = surroundColor,
                    accentColor = primaryColorInt,
                    pillColor = pillBgInt,
                    readOnlyMode = uiState.isReadOnly,
                    isLoaded = uiState.isLoaded,
                )
            },
        )

        // Multi-Page Interactive Tables Overlay (non-blocking during Pen drawing!)
        FloatingTablesOverlay(
            pages = uiState.document.pages,
            canvasMode = uiState.document.canvasMode,
            activeTool = uiState.toolConfig.activeTool,
            selectedTableId = uiState.selectedTableId,
            viewportScale = uiState.viewportScale,
            viewportOffsetX = uiState.viewportOffsetX,
            viewportOffsetY = uiState.viewportOffsetY,
            isDarkTheme = isDarkTheme,
            onSelectTable = viewModel::selectTable,
            onUpdateTable = viewModel::updateTable,
            onDeleteTable = viewModel::deleteTable,
        )

        // Multi-Page Embedded Image Handles Overlay (only active during Image / Lasso tools)
        FloatingImagesOverlay(
            pages = uiState.document.pages,
            canvasMode = uiState.document.canvasMode,
            activeTool = uiState.toolConfig.activeTool,
            viewportScale = uiState.viewportScale,
            viewportOffsetX = uiState.viewportOffsetX,
            viewportOffsetY = uiState.viewportOffsetY,
            onUpdateImage = viewModel::updateImage,
            onDeleteImage = viewModel::deleteImage,
        )

        // Multi-Page Draggable & Resizable Floating Text Boxes + Pastel Sticky Notes
        FloatingTextBoxesOverlay(
            pages = uiState.document.pages,
            canvasMode = uiState.document.canvasMode,
            viewportScale = uiState.viewportScale,
            viewportOffsetX = uiState.viewportOffsetX,
            viewportOffsetY = uiState.viewportOffsetY,
            isDarkTheme = isDarkTheme,
            onUpdateBox = viewModel::updateTextBox,
            onDeleteBox = viewModel::deleteTextBox,
        )

        // Compact NON-BLOCKING Ruler Angle / Mode / Close Badge (leaves canvas 100% drawable!)
        RulerFloatingBadge(
            rulerState = uiState.rulerState,
            viewportScale = uiState.viewportScale,
            viewportOffsetX = uiState.viewportOffsetX,
            viewportOffsetY = uiState.viewportOffsetY,
            onCycleMode = viewModel::cycleRulerMode,
            onClose = { viewModel.toggleRuler() },
        )

        // Collapsible Left Document Sidebar (Notewise Screenshot #8)
        NoteLeftSidebarPanel(
            visible = uiState.showSidebar,
            uiState = uiState,
            onClose = viewModel::toggleSidebar,
            onRename = { showRenameDialog = true },
            onToggleFavorite = viewModel::toggleFavorite,
            onSelectPage = { idx ->
                viewModel.selectPage(idx)
                canvasViewRef?.scrollToPage(idx)
            },
            onAddPage = {
                val idx = viewModel.insertPageAtSelectedPosition()
                canvasViewRef?.post { canvasViewRef?.scrollToPage(idx) }
            },
            modifier = Modifier.align(Alignment.CenterStart),
        )

        // Right-Edge Quick Page Stepper Pill (Notewise Screenshot #7)
        if (uiState.document.pages.size > 1) {
            FloatingPillSurface(
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 2.dp, vertical = 4.dp),
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 6.dp),
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    PillIconButton(
                        icon = Icons.Rounded.KeyboardArrowUp,
                        contentDescription = "Quick Previous Page",
                        enabled = uiState.currentPageIndex > 0,
                        onClick = {
                            val target = (uiState.currentPageIndex - 1).coerceAtLeast(0)
                            viewModel.selectPage(target)
                            canvasViewRef?.scrollToPage(target)
                        },
                        size = 26.dp,
                        iconSize = 18.dp,
                    )
                    PillIconButton(
                        icon = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Quick Next Page",
                        enabled = uiState.currentPageIndex < uiState.document.pages.lastIndex,
                        onClick = {
                            val target = (uiState.currentPageIndex + 1).coerceAtMost(uiState.document.pages.lastIndex)
                            viewModel.selectPage(target)
                            canvasViewRef?.scrollToPage(target)
                        },
                        size = 26.dp,
                        iconSize = 18.dp,
                    )
                }
            }
        }

        // Single-Row Notewise Floating Top Chrome + Anchored Popovers (Zero Reflow!)
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            NotewiseSingleRowTopChrome(
                uiState = uiState,
                onBack = {
                    viewModel.flushPendingSave()
                    onNavigateBack()
                },
                onToggleSidebar = viewModel::toggleSidebar,
                onOpenOverview = { viewModel.setShowPageOverview(true) },
                onToggleInsertMenu = { viewModel.togglePopover(EditorPopover.INSERT_MENU) },
                onToggleQuickSwitcher = { viewModel.togglePopover(EditorPopover.QUICK_SWITCHER) },
                onRenameActiveNote = { showRenameDialog = true },
                onUndo = viewModel::undo,
                onRedo = viewModel::redo,
                onSelectTool = viewModel::selectTool,
                onToggleRuler = { viewModel.toggleRuler() },
                onToggleZoombox = viewModel::toggleZoombox,
                onInsertImageClick = { imagePicker.launch(arrayOf("image/*")) },
                onSelectQuickColor = viewModel::selectQuickColor,
                onSelectQuickSize = viewModel::selectQuickSize,
                onToggleColorPalette = { viewModel.togglePopover(EditorPopover.COLOR_PALETTE) },
                onOpenStylusSettings = { viewModel.togglePopover(EditorPopover.STYLUS_SETTINGS) },
                onOpenCustomizeToolbar = { viewModel.togglePopover(EditorPopover.CUSTOMIZE_TOOLBAR) },
                onToggleToolbarCollapsed = viewModel::toggleToolbarCollapsed,
                onToggleReadOnly = viewModel::toggleReadOnlyMode,
                onToggleMoreMenu = { viewModel.togglePopover(EditorPopover.MORE_MENU) },
            )

            val popoverAlignment = when (uiState.activePopover) {
                EditorPopover.INSERT_MENU, EditorPopover.QUICK_SWITCHER -> Alignment.Start
                EditorPopover.MORE_MENU, EditorPopover.EXPORT_MENU, EditorPopover.PAGE_SETTINGS -> Alignment.End
                else -> Alignment.CenterHorizontally
            }
            EditorAnchoredPopover(
                uiState = uiState,
                onDismiss = viewModel::dismissPopover,
                onSelectTool = viewModel::selectTool,
                onSelectColor = viewModel::selectQuickColor,
                onUpdateConfig = viewModel::updateToolConfig,
                onSetOneFingerMode = viewModel::setOneFingerMode,
                onToggleTwoFingerUndo = viewModel::toggleTwoFingerUndo,
                onToggleRuler = viewModel::toggleRuler,
                onToggleZoombox = viewModel::toggleZoombox,
                onToggleAllTapes = viewModel::toggleAllStudyTapes,
                onUpdatePendingTable = viewModel::updatePendingTableConfig,
                onInsertTableNow = { viewModel.addTable() },
                onPasteClipboard = viewModel::pasteCopiedStrokes,
                onClearCurrentPage = viewModel::clearCurrentPage,
                onSetTemplate = viewModel::setCurrentPageTemplate,
                onSetPaperColor = viewModel::setCurrentPageColor,
                onSetLineSpacing = viewModel::setCurrentPageLineSpacing,
                onToggleOrientation = viewModel::toggleCurrentPageOrientation,
                onSetCanvasMode = viewModel::setCanvasMode,
                onSetDock = viewModel::setDockPosition,
                onToggleToolVisible = viewModel::toggleToolVisibility,
                onToggleDarkInvert = viewModel::toggleDarkModeAutoInvert,
                onToggleBookmark = viewModel::toggleCurrentPageBookmark,
                onToggleFavorite = viewModel::toggleFavorite,
                onToggleReadOnly = viewModel::toggleReadOnlyMode,
                onRenameNote = { showRenameDialog = true },
                onOpenGoToPage = { showGoToPageDialog = true },
                onOpenPopover = { viewModel.togglePopover(it) },
                onSelectInsertPosition = viewModel::setInsertPagePosition,
                onInsertNewPage = {
                    val idx = viewModel.insertPageAtSelectedPosition()
                    canvasViewRef?.post { canvasViewRef?.scrollToPage(idx) }
                },
                onInsertImage = { imagePicker.launch(arrayOf("image/*")) },
                onSelectNote = { targetId -> viewModel.openNote(targetId, isDarkTheme) },
                onCloseTab = { tabId -> viewModel.closeTab(tabId, onNavigateBack) },
                onExportPdf = { viewModel.exportToPdf { shareFile(it, "application/pdf") } },
                onExportSbn2 = { viewModel.exportToSbn2 { shareFile(it, "application/octet-stream") } },
                onExportPng = { viewModel.exportToPng { shareFile(it, "image/png") } },
                modifier = Modifier.align(popoverAlignment),
            )
        }

        // Bottom-Center Contextual Chrome: Selection Pill (with Unlock!), Zoombox, Bottom Docked Toolbox
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(bottom = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FloatingSelectionPill(
                selectedCount = uiState.selectedStrokeIds.size,
                isLocked = uiState.selectedStrokesAllLocked,
                onRecolor = viewModel::recolorSelectedStrokes,
                onStraighten = viewModel::straightenSelectedHandwriting,
                onScaleDown = { viewModel.transformSelectedStrokes(scale = 0.88f) },
                onScaleUp = { viewModel.transformSelectedStrokes(scale = 1.14f) },
                onRotateLeft = { viewModel.transformSelectedStrokes(rotationDegrees = -15f) },
                onRotateRight = { viewModel.transformSelectedStrokes(rotationDegrees = 15f) },
                onCopy = viewModel::copySelectedStrokes,
                onDuplicate = viewModel::duplicateSelectedStrokes,
                onToggleLock = viewModel::toggleLockSelectedStrokes,
                onDelete = viewModel::deleteSelectedStrokes,
                onClear = viewModel::clearSelection,
            )

            ZoomboxPanel(
                visible = uiState.zoomboxVisible,
                region = uiState.zoomboxRegion,
                page = uiState.currentPage,
                toolConfig = uiState.toolConfig,
                invertForDarkMode = invertCanvas,
                onStrokeDrawnInZoombox = { stroke -> viewModel.commitStroke(uiState.currentPageIndex, stroke) },
                onAdvanceNext = { viewModel.advanceZoombox(nextLine = false) },
                onAdvanceNextLine = { viewModel.advanceZoombox(nextLine = true) },
                onClose = viewModel::toggleZoombox,
            )

            if (uiState.dockPosition == ToolboxDockPosition.BOTTOM && !uiState.isReadOnly && !uiState.isToolbarCollapsed) {
                FloatingToolboxPill(
                    toolConfig = uiState.toolConfig,
                    activePopover = uiState.activePopover,
                    rulerVisible = uiState.rulerState.visible,
                    zoomboxVisible = uiState.zoomboxVisible,
                    canUndo = uiState.canUndo,
                    canRedo = uiState.canRedo,
                    onUndo = viewModel::undo,
                    onRedo = viewModel::redo,
                    onSelectTool = viewModel::selectTool,
                    onToggleRuler = { viewModel.toggleRuler() },
                    onToggleZoombox = viewModel::toggleZoombox,
                    onInsertImageClick = { imagePicker.launch(arrayOf("image/*")) },
                    onSelectQuickColor = viewModel::selectQuickColor,
                    onSelectQuickSize = viewModel::selectQuickSize,
                    onToggleColorPalette = { viewModel.togglePopover(EditorPopover.COLOR_PALETTE) },
                    onOpenStylusSettings = { viewModel.togglePopover(EditorPopover.STYLUS_SETTINGS) },
                    onOpenCustomizeToolbar = { viewModel.togglePopover(EditorPopover.CUSTOMIZE_TOOLBAR) },
                    onToggleCollapsed = viewModel::toggleToolbarCollapsed,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
            }
        }

        // Bottom-Right Compact Notewise HUD Pill: [ < 1 / 3 > | 100% 🔒 ] (hidden while Zoombox open on phones)
        if (!uiState.zoomboxVisible) {
            FloatingPillSurface(
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(end = 12.dp, bottom = 12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    PillIconButton(
                        icon = Icons.Rounded.ChevronLeft,
                        contentDescription = "Previous Page",
                        enabled = uiState.currentPageIndex > 0,
                        onClick = {
                            val target = (uiState.currentPageIndex - 1).coerceAtLeast(0)
                            viewModel.selectPage(target)
                            canvasViewRef?.scrollToPage(target)
                        },
                        size = 24.dp,
                        iconSize = 16.dp,
                    )
                    Text(
                        text = "${uiState.currentPageIndex + 1} / ${uiState.document.pages.size}",
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier
                            .clickable { viewModel.setShowPageOverview(true) }
                            .padding(horizontal = 4.dp),
                    )
                    PillIconButton(
                        icon = Icons.Rounded.ChevronRight,
                        contentDescription = "Next Page",
                        enabled = uiState.currentPageIndex < uiState.document.pages.lastIndex,
                        onClick = {
                            val target = (uiState.currentPageIndex + 1).coerceAtMost(uiState.document.pages.lastIndex)
                            viewModel.selectPage(target)
                            canvasViewRef?.scrollToPage(target)
                        },
                        size = 24.dp,
                        iconSize = 16.dp,
                    )
                    val baseFit = (canvasViewRef?.baseFitScale ?: 1f).coerceAtLeast(0.1f)
                    val zoomPercent = kotlin.math.round((uiState.viewportScale / baseFit) * 100f).toInt()
                    Text(
                        text = "$zoomPercent%",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .clickable { canvasViewRef?.resetZoom() }
                            .padding(horizontal = 6.dp),
                    )
                    PillIconButton(
                        icon = if (uiState.zoomLocked) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                        contentDescription = "Toggle Zoom Lock",
                        selected = uiState.zoomLocked,
                        onClick = viewModel::toggleZoomLock,
                        size = 24.dp,
                        iconSize = 13.dp,
                    )
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(bottom = 96.dp),
        )
    }

    if (showRenameDialog) {
        var draftTitle by remember(uiState.document.id) { mutableStateOf(uiState.document.title) }
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text("Rename Note") },
            text = {
                OutlinedTextField(
                    value = draftTitle,
                    onValueChange = { draftTitle = it },
                    label = { Text("Note title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.renameDocument(draftTitle)
                        showRenameDialog = false
                    },
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) { Text("Cancel") }
            },
        )
    }

    if (showGoToPageDialog) {
        GoToPageDialog(
            currentPageNumber = uiState.currentPageIndex + 1,
            totalPages = uiState.document.pages.size,
            onDismiss = { showGoToPageDialog = false },
            onGoToPage = { idx ->
                viewModel.selectPage(idx)
                canvasViewRef?.scrollToPage(idx)
            },
        )
    }

    if (uiState.showPageOverview) {
        PageOverviewSheet(
            pages = uiState.document.pages,
            currentPageIndex = uiState.currentPageIndex,
            onDismiss = { viewModel.setShowPageOverview(false) },
            onSelectPage = { idx ->
                viewModel.selectPage(idx)
                canvasViewRef?.scrollToPage(idx)
            },
            onAddPage = {
                val nextIdx = viewModel.insertPageAtSelectedPosition()
                canvasViewRef?.post { canvasViewRef?.scrollToPage(nextIdx) }
            },
            onDuplicatePage = viewModel::duplicatePage,
            onMovePage = viewModel::movePage,
            onDeletePage = viewModel::deletePage,
        )
    }
}
