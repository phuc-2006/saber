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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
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
        // Continuous Multi-Page GPU Vector Ink Surface (zero blurry bitmap upscaling, non-blocking Ruler!)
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
                        override fun onLassoCompleted(pageIndex: Int, lassoPoints: List<StrokePoint>) =
                            viewModel.completeLasso(pageIndex, lassoPoints)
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

        // Top Floating Chrome (Zero Reflow)
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            EditorTopCapsuleBar(
                uiState = uiState,
                onBack = {
                    viewModel.flushPendingSave()
                    onNavigateBack()
                },
                onSelectTab = { tabId -> viewModel.openNote(tabId, isDarkTheme) },
                onCloseTab = { tabId -> viewModel.closeTab(tabId, onNavigateBack) },
                onRenameActiveNote = { showRenameDialog = true },
                onUndo = viewModel::undo,
                onRedo = viewModel::redo,
                onToggleBookmark = viewModel::toggleCurrentPageBookmark,
                onOpenOverview = { viewModel.setShowPageOverview(true) },
                onToggleExportMenu = { viewModel.togglePopover(EditorPopover.EXPORT_MENU) },
                onTogglePageSettings = { viewModel.togglePopover(EditorPopover.PAGE_SETTINGS) },
            )

            if (uiState.dockPosition == ToolboxDockPosition.TOP) {
                FloatingToolboxPill(
                    toolConfig = uiState.toolConfig,
                    activePopover = uiState.activePopover,
                    rulerVisible = uiState.rulerState.visible,
                    zoomboxVisible = uiState.zoomboxVisible,
                    onSelectTool = viewModel::selectTool,
                    onToggleRuler = { viewModel.toggleRuler() },
                    onToggleZoombox = viewModel::toggleZoombox,
                    onInsertImageClick = { imagePicker.launch(arrayOf("image/*")) },
                    onSelectQuickColor = viewModel::selectQuickColor,
                    onSelectQuickSize = viewModel::selectQuickSize,
                    onToggleColorPalette = { viewModel.togglePopover(EditorPopover.COLOR_PALETTE) },
                    onToggleFingerDrawing = {
                        viewModel.updateToolConfig { it.copy(fingerDrawingEnabled = !it.fingerDrawingEnabled) }
                    },
                )
            }

            EditorAnchoredPopover(
                uiState = uiState,
                onDismiss = viewModel::dismissPopover,
                onSelectTool = viewModel::selectTool,
                onSelectColor = viewModel::selectQuickColor,
                onUpdateConfig = viewModel::updateToolConfig,
                onToggleRuler = viewModel::toggleRuler,
                onToggleZoombox = viewModel::toggleZoombox,
                onToggleAllTapes = viewModel::toggleAllStudyTapes,
                onUpdatePendingTable = viewModel::updatePendingTableConfig,
                onInsertTableNow = { viewModel.addTable() },
                onPasteClipboard = viewModel::pasteCopiedStrokes,
                onSetTemplate = viewModel::setCurrentPageTemplate,
                onSetPaperColor = viewModel::setCurrentPageColor,
                onSetLineSpacing = viewModel::setCurrentPageLineSpacing,
                onToggleOrientation = viewModel::toggleCurrentPageOrientation,
                onSetCanvasMode = viewModel::setCanvasMode,
                onSetDock = viewModel::setDockPosition,
                onToggleDarkInvert = viewModel::toggleDarkModeAutoInvert,
                onExportPdf = { viewModel.exportToPdf { shareFile(it, "application/pdf") } },
                onExportSbn2 = { viewModel.exportToSbn2 { shareFile(it, "application/octet-stream") } },
            )
        }

        // Bottom Floating Chrome: Selection Pill (with Unlock!), Zoombox, Bottom Toolbox, Page & Zoom HUD
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(bottom = 10.dp),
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

            if (uiState.dockPosition == ToolboxDockPosition.BOTTOM) {
                FloatingToolboxPill(
                    toolConfig = uiState.toolConfig,
                    activePopover = uiState.activePopover,
                    rulerVisible = uiState.rulerState.visible,
                    zoomboxVisible = uiState.zoomboxVisible,
                    onSelectTool = viewModel::selectTool,
                    onToggleRuler = { viewModel.toggleRuler() },
                    onToggleZoombox = viewModel::toggleZoombox,
                    onInsertImageClick = { imagePicker.launch(arrayOf("image/*")) },
                    onSelectQuickColor = viewModel::selectQuickColor,
                    onSelectQuickSize = viewModel::selectQuickSize,
                    onToggleColorPalette = { viewModel.togglePopover(EditorPopover.COLOR_PALETTE) },
                    onToggleFingerDrawing = {
                        viewModel.updateToolConfig { it.copy(fingerDrawingEnabled = !it.fingerDrawingEnabled) }
                    },
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
            }

            // Compact Page Jump + Zoom % HUD Capsule (also tracks live continuous scroll!)
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FloatingPillSurface(contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PillIconButton(
                            icon = Icons.Rounded.ChevronLeft,
                            contentDescription = "Previous Page",
                            enabled = uiState.currentPageIndex > 0,
                            onClick = {
                                val target = (uiState.currentPageIndex - 1).coerceAtLeast(0)
                                viewModel.selectPage(target)
                                canvasViewRef?.scrollToPage(target)
                            },
                            size = 28.dp,
                            iconSize = 18.dp,
                        )
                        Text(
                            text = "${uiState.currentPageIndex + 1} / ${uiState.document.pages.size}",
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier
                                .clickable { viewModel.setShowPageOverview(true) }
                                .padding(horizontal = 6.dp),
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
                            size = 28.dp,
                            iconSize = 18.dp,
                        )
                        PillIconButton(
                            icon = Icons.Rounded.Add,
                            contentDescription = "Insert Page",
                            onClick = {
                                val nextIdx = uiState.currentPageIndex + 1
                                viewModel.addNewPageAfterCurrent()
                                canvasViewRef?.post { canvasViewRef?.scrollToPage(nextIdx) }
                            },
                            size = 28.dp,
                            iconSize = 16.dp,
                        )
                    }
                }

                FloatingPillSurface(contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val baseFit = (canvasViewRef?.baseFitScale ?: 1f).coerceAtLeast(0.1f)
                        val zoomPercent = kotlin.math.round((uiState.viewportScale / baseFit) * 100f).toInt()
                        Text(
                            text = "$zoomPercent%",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.clickable { canvasViewRef?.resetZoom() },
                        )
                        PillIconButton(
                            icon = if (uiState.zoomLocked) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                            contentDescription = "Toggle Zoom Lock",
                            selected = uiState.zoomLocked,
                            onClick = viewModel::toggleZoomLock,
                            size = 26.dp,
                            iconSize = 14.dp,
                        )
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(bottom = 124.dp),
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
                val nextIdx = uiState.currentPageIndex + 1
                viewModel.addNewPageAfterCurrent()
                canvasViewRef?.post { canvasViewRef?.scrollToPage(nextIdx) }
            },
            onDuplicatePage = viewModel::duplicatePage,
            onMovePage = viewModel::movePage,
            onDeletePage = viewModel::deletePage,
        )
    }
}
