package com.saber.android.feature.editor

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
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
    var canvasViewRef by remember { mutableStateOf<LowLatencyInkCanvasView?>(null) }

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
        // Layer 1–3: Native 4ms Front-Buffered Ink Canvas bleeding edge-to-edge
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                LowLatencyInkCanvasView(ctx).apply {
                    callbacks = object : InkCanvasCallbacks {
                        override fun onStrokeCommitted(stroke: InkStroke) = viewModel.commitStroke(stroke)
                        override fun onStrokesErased(updatedStrokes: List<InkStroke>) =
                            viewModel.replacePageStrokesAfterErase(updatedStrokes)
                        override fun onLassoCompleted(lassoPoints: List<StrokePoint>) =
                            viewModel.completeLasso(lassoPoints)
                        override fun onSelectionDragged(dx: Float, dy: Float) = viewModel.dragSelection(dx, dy)
                        override fun onSelectionDragEnded() = viewModel.finishSelectionDrag()
                        override fun onStudyTapeAdded(rect: RectBounds) = viewModel.addStudyTape(rect)
                        override fun onStudyTapeTapped(tapeId: String) = viewModel.toggleStudyTape(tapeId)
                        override fun onInsertSpaceDragged(cutY: Float, deltaY: Float) =
                            viewModel.applyInsertSpace(cutY, deltaY)
                        override fun onTextBoxRequested(x: Float, y: Float, isStickyNote: Boolean) =
                            viewModel.addFloatingTextBox(x, y, isStickyNote)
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
                    page = uiState.currentPage,
                    pdfPageBitmap = uiState.pdfPageBitmap,
                    toolConfiguration = uiState.toolConfig,
                    invertDark = invertCanvas,
                    selectedIds = uiState.selectedStrokeIds,
                    ruler = uiState.rulerState,
                    twoFingerUndo = uiState.twoFingerUndoEnabled,
                    isZoomLocked = uiState.zoomLocked,
                    surroundColor = surroundColor,
                )
            },
        )

        // Draggable Floating Text Boxes & Pastel Sticky Notes
        FloatingTextBoxesOverlay(
            textBoxes = uiState.currentPage.textBoxes,
            viewportScale = uiState.viewportScale,
            viewportOffsetX = uiState.viewportOffsetX,
            viewportOffsetY = uiState.viewportOffsetY,
            isDarkTheme = isDarkTheme,
            onUpdateBox = viewModel::updateTextBox,
            onDeleteBox = viewModel::deleteTextBox,
        )

        // Interactive Ruler / Protractor / Set Square Overlay
        InteractiveRulerOverlay(
            rulerState = uiState.rulerState,
            viewportScale = uiState.viewportScale,
            viewportOffsetX = uiState.viewportOffsetX,
            viewportOffsetY = uiState.viewportOffsetY,
            onUpdateRuler = viewModel::updateRuler,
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
                    onSelectQuickColor = viewModel::selectQuickColor,
                    onSelectQuickSize = viewModel::selectQuickSize,
                    onToggleColorPalette = { viewModel.togglePopover(EditorPopover.COLOR_PALETTE) },
                    onToggleStudyTools = { viewModel.togglePopover(EditorPopover.STUDY_TOOLS) },
                    onToggleFingerDrawing = {
                        viewModel.updateToolConfig { it.copy(fingerDrawingEnabled = !it.fingerDrawingEnabled) }
                    },
                )
            }

            // Anchored Popover floats directly beneath the top chrome
            EditorAnchoredPopover(
                uiState = uiState,
                onDismiss = viewModel::dismissPopover,
                onSelectTool = viewModel::selectTool,
                onSelectColor = viewModel::selectQuickColor,
                onUpdateConfig = viewModel::updateToolConfig,
                onToggleRuler = viewModel::toggleRuler,
                onToggleZoombox = viewModel::toggleZoombox,
                onToggleAllTapes = viewModel::toggleAllStudyTapes,
                onSetTemplate = viewModel::setCurrentPageTemplate,
                onSetDock = viewModel::setDockPosition,
                onToggleDarkInvert = viewModel::toggleDarkModeAutoInvert,
                onExportPdf = { viewModel.exportToPdf { shareFile(it, "application/pdf") } },
                onExportSbn2 = { viewModel.exportToSbn2 { shareFile(it, "application/octet-stream") } },
            )
        }

        // Bottom Floating Chrome: Selection Pill, Zoombox, Docked-Bottom Toolbox, Page & Zoom HUD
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
                onRecolor = viewModel::recolorSelectedStrokes,
                onStraighten = viewModel::straightenSelectedHandwriting,
                onRotateLeft = { viewModel.transformSelectedStrokes(rotationDegrees = -15f) },
                onRotateRight = { viewModel.transformSelectedStrokes(rotationDegrees = 15f) },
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
                onStrokeDrawnInZoombox = viewModel::commitStroke,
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
                    onSelectQuickColor = viewModel::selectQuickColor,
                    onSelectQuickSize = viewModel::selectQuickSize,
                    onToggleColorPalette = { viewModel.togglePopover(EditorPopover.COLOR_PALETTE) },
                    onToggleStudyTools = { viewModel.togglePopover(EditorPopover.STUDY_TOOLS) },
                    onToggleFingerDrawing = {
                        viewModel.updateToolConfig { it.copy(fingerDrawingEnabled = !it.fingerDrawingEnabled) }
                    },
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
            }

            // Compact Page Switcher + Zoom % HUD Capsule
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
                            onClick = { viewModel.selectPage(uiState.currentPageIndex - 1) },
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
                            onClick = { viewModel.selectPage(uiState.currentPageIndex + 1) },
                            size = 28.dp,
                            iconSize = 18.dp,
                        )
                        PillIconButton(
                            icon = Icons.Rounded.Add,
                            contentDescription = "Insert Page",
                            onClick = viewModel::addNewPageAfterCurrent,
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
                        Text(
                            text = "${(uiState.viewportScale * 100).toInt()}%",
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
                .padding(bottom = 60.dp),
        )
    }

    if (uiState.showPageOverview) {
        PageOverviewSheet(
            pages = uiState.document.pages,
            currentPageIndex = uiState.currentPageIndex,
            onDismiss = { viewModel.setShowPageOverview(false) },
            onSelectPage = viewModel::selectPage,
            onAddPage = viewModel::addNewPageAfterCurrent,
            onDuplicatePage = viewModel::duplicatePage,
            onMovePage = viewModel::movePage,
            onDeletePage = viewModel::deletePage,
        )
    }
}
