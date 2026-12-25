package com.saber.android.feature.editor

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.RotateLeft
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.automirrored.rounded.StickyNote2
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.BorderColor
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FormatAlignJustify
import androidx.compose.material.icons.rounded.Gesture
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Height
import androidx.compose.material.icons.rounded.Highlight
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.saber.android.core.designsystem.AnchoredPopoverContainer
import com.saber.android.core.designsystem.ColorSwatchDot
import com.saber.android.core.designsystem.FloatingPillSurface
import com.saber.android.core.designsystem.PillIconButton
import com.saber.android.core.designsystem.SaberMotion
import com.saber.android.core.designsystem.SaberRadius
import com.saber.android.core.model.EraserMode
import com.saber.android.core.model.LaserMode
import com.saber.android.core.model.LassoMode
import com.saber.android.core.model.LineStyle
import com.saber.android.core.model.PaperTemplate
import com.saber.android.core.model.RulerMode
import com.saber.android.core.model.ShapeKind
import com.saber.android.core.model.ToolConfiguration
import com.saber.android.core.model.ToolType
import com.saber.android.core.model.ToolboxDockPosition
import kotlin.math.PI
import kotlin.math.sin

/**
 * Top floating capsule bar with Back, Undo/Redo, Multi-Note Tabs, Page Overview, Bookmark, and Export.
 */
@Composable
fun EditorTopCapsuleBar(
    uiState: EditorUiState,
    onBack: () -> Unit,
    onSelectTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onToggleBookmark: () -> Unit,
    onOpenOverview: () -> Unit,
    onToggleExportMenu: () -> Unit,
    onTogglePageSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Left navigation & undo/redo capsule
        FloatingPillSurface(contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PillIconButton(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    onClick = onBack,
                    size = 32.dp,
                    iconSize = 18.dp,
                )
                PillIconButton(
                    icon = Icons.AutoMirrored.Rounded.Undo,
                    contentDescription = "Undo",
                    enabled = uiState.canUndo,
                    onClick = onUndo,
                    size = 32.dp,
                    iconSize = 18.dp,
                )
                PillIconButton(
                    icon = Icons.AutoMirrored.Rounded.Redo,
                    contentDescription = "Redo",
                    enabled = uiState.canRedo,
                    onClick = onRedo,
                    size = 32.dp,
                    iconSize = 18.dp,
                )
            }
        }

        // Center Multi-Note Tab Switcher
        LazyRow(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items(uiState.openTabs, key = { it.noteId }) { tab ->
                val isCurrent = tab.noteId == uiState.document.id
                Surface(
                    shape = CircleShape,
                    color = if (isCurrent) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.90f)
                    },
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable { if (!isCurrent) onSelectTab(tab.noteId) },
                ) {
                    Row(
                        modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = tab.title,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 152.dp),
                        )
                        if (uiState.openTabs.size > 1) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Close tab",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .size(15.dp)
                                    .clip(CircleShape)
                                    .clickable { onCloseTab(tab.noteId) },
                            )
                        }
                    }
                }
            }
        }

        // Right page overview, bookmark & export capsule
        FloatingPillSurface(contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PillIconButton(
                    icon = if (uiState.currentPage.isBookmarked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                    contentDescription = "Bookmark page",
                    selected = uiState.currentPage.isBookmarked,
                    onClick = onToggleBookmark,
                    size = 32.dp,
                    iconSize = 18.dp,
                )
                PillIconButton(
                    icon = Icons.Rounded.GridView,
                    contentDescription = "Page Overview",
                    onClick = onOpenOverview,
                    size = 32.dp,
                    iconSize = 18.dp,
                )
                PillIconButton(
                    icon = Icons.Rounded.IosShare,
                    contentDescription = "Export",
                    selected = uiState.activePopover == EditorPopover.EXPORT_MENU,
                    onClick = onToggleExportMenu,
                    size = 32.dp,
                    iconSize = 18.dp,
                )
                PillIconButton(
                    icon = Icons.Rounded.MoreVert,
                    contentDescription = "Page Settings",
                    selected = uiState.activePopover == EditorPopover.PAGE_SETTINGS,
                    onClick = onTogglePageSettings,
                    size = 32.dp,
                    iconSize = 18.dp,
                )
            }
        }
    }
}

/**
 * Notewise-style Floating Pill Toolbox + 1-Tap Quick Control Pill (zero canvas reflow).
 */
@Composable
fun FloatingToolboxPill(
    toolConfig: ToolConfiguration,
    activePopover: EditorPopover,
    rulerVisible: Boolean,
    zoomboxVisible: Boolean,
    onSelectTool: (ToolType) -> Unit,
    onSelectQuickColor: (Long) -> Unit,
    onSelectQuickSize: (Float) -> Unit,
    onToggleColorPalette: () -> Unit,
    onToggleStudyTools: () -> Unit,
    onToggleFingerDrawing: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val activeTool = toolConfig.activeTool
    val activeColor = if (activeTool == ToolType.HIGHLIGHTER) toolConfig.highlighterColorArgb else toolConfig.colorArgb
    val isPenSelected = activeTool == ToolType.FOUNTAIN_PEN || activeTool == ToolType.BALLPOINT_PEN || activeTool == ToolType.BRUSH_PEN
    val isCreativeSelected = activeTool == ToolType.PENCIL || activeTool == ToolType.WATERCOLOR || activeTool == ToolType.CALLIGRAPHY

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Primary Tools Pill
        FloatingPillSurface(contentPadding = PaddingValues(horizontal = 8.dp, vertical = 5.dp)) {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                PillIconButton(
                    icon = Icons.Rounded.Edit,
                    contentDescription = "Pen",
                    selected = isPenSelected,
                    onClick = { onSelectTool(if (isPenSelected) activeTool else ToolType.FOUNTAIN_PEN) },
                )
                PillIconButton(
                    icon = Icons.Rounded.Brush,
                    contentDescription = "Creative Brush",
                    selected = isCreativeSelected,
                    onClick = { onSelectTool(if (isCreativeSelected) activeTool else ToolType.PENCIL) },
                )
                PillIconButton(
                    icon = Icons.Rounded.BorderColor,
                    contentDescription = "Highlighter",
                    selected = activeTool == ToolType.HIGHLIGHTER,
                    onClick = { onSelectTool(ToolType.HIGHLIGHTER) },
                )
                PillIconButton(
                    icon = Icons.Rounded.CleaningServices,
                    contentDescription = "Eraser",
                    selected = activeTool == ToolType.ERASER,
                    onClick = { onSelectTool(ToolType.ERASER) },
                )
                PillIconButton(
                    icon = Icons.Rounded.SelectAll,
                    contentDescription = "Lasso Select",
                    selected = activeTool == ToolType.LASSO,
                    onClick = { onSelectTool(ToolType.LASSO) },
                )
                PillIconButton(
                    icon = Icons.Rounded.Category,
                    contentDescription = "Shapes",
                    selected = activeTool == ToolType.SHAPES,
                    onClick = { onSelectTool(ToolType.SHAPES) },
                )
                PillIconButton(
                    icon = Icons.Rounded.Straighten,
                    contentDescription = "Study Tools (Ruler, Tape, Zoombox, Space, Text)",
                    selected = activePopover == EditorPopover.STUDY_TOOLS || rulerVisible || zoomboxVisible ||
                        activeTool in listOf(ToolType.STUDY_TAPE, ToolType.INSERT_SPACE, ToolType.TEXT_BOX, ToolType.STICKY_NOTE, ToolType.LASER_POINTER),
                    onClick = onToggleStudyTools,
                )
                VerticalDivider(
                    modifier = Modifier
                        .height(22.dp)
                        .padding(horizontal = 4.dp),
                    color = MaterialTheme.colorScheme.outlineVariant,
                )
                // Quick 1-tap Color Swatches + Palette trigger
                toolConfig.quickColors.take(4).forEach { argb ->
                    ColorSwatchDot(
                        color = Color(argb),
                        selected = activeColor == argb,
                        diameter = 18.dp,
                        onClick = { onSelectQuickColor(argb) },
                    )
                }
                PillIconButton(
                    icon = Icons.Rounded.Palette,
                    contentDescription = "All Colors",
                    selected = activePopover == EditorPopover.COLOR_PALETTE,
                    onClick = onToggleColorPalette,
                    size = 34.dp,
                    iconSize = 18.dp,
                )
                VerticalDivider(
                    modifier = Modifier
                        .height(22.dp)
                        .padding(horizontal = 4.dp),
                    color = MaterialTheme.colorScheme.outlineVariant,
                )
                // Quick 1-tap Stroke Width Presets (S / M / L)
                toolConfig.quickSizes.forEach { presetSize ->
                    val currentSize = when (activeTool) {
                        ToolType.HIGHLIGHTER -> toolConfig.highlighterSize / 4f
                        ToolType.ERASER -> toolConfig.eraserSize / 4f
                        else -> toolConfig.strokeSize
                    }
                    val isSizeSelected = kotlin.math.abs(currentSize - presetSize) < 0.8f
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(
                                if (isSizeSelected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                            )
                            .clickable { onSelectQuickSize(presetSize) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size((presetSize * 1.4f + 4f).coerceIn(5f, 16f).dp)
                                .clip(CircleShape)
                                .background(
                                    if (isSizeSelected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                        )
                    }
                }
                PillIconButton(
                    icon = Icons.Rounded.TouchApp,
                    contentDescription = if (toolConfig.fingerDrawingEnabled) "Finger drawing ON" else "Stylus only (finger pans)",
                    selected = toolConfig.fingerDrawingEnabled,
                    onClick = onToggleFingerDrawing,
                    size = 34.dp,
                    iconSize = 18.dp,
                )
            }
        }
    }
}

/**
 * Anchored Zero-Reflow Tool Popover with Live Stroke Preview & full Notewise-grade controls.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditorAnchoredPopover(
    uiState: EditorUiState,
    onDismiss: () -> Unit,
    onSelectTool: (ToolType) -> Unit,
    onSelectColor: (Long) -> Unit,
    onUpdateConfig: ((ToolConfiguration) -> ToolConfiguration) -> Unit,
    onToggleRuler: (RulerMode?) -> Unit,
    onToggleZoombox: () -> Unit,
    onToggleAllTapes: () -> Unit,
    onSetTemplate: (PaperTemplate) -> Unit,
    onSetDock: (ToolboxDockPosition) -> Unit,
    onToggleDarkInvert: () -> Unit,
    onExportPdf: () -> Unit,
    onExportSbn2: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cfg = uiState.toolConfig
    AnchoredPopoverContainer(
        visible = uiState.activePopover != EditorPopover.NONE,
        modifier = modifier.widthIn(min = 300.dp, max = 380.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            when (uiState.activePopover) {
                EditorPopover.PEN_SETTINGS -> {
                    PopoverHeader("Pen & Smart Gestures", onDismiss)
                    LiveStrokePreview(
                        color = Color(cfg.colorArgb),
                        strokeWidth = cfg.strokeSize,
                        lineStyle = cfg.lineStyle,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(ToolType.FOUNTAIN_PEN, ToolType.BALLPOINT_PEN, ToolType.BRUSH_PEN).forEach { pen ->
                            FilterChip(
                                selected = cfg.activeTool == pen,
                                onClick = { onSelectTool(pen) },
                                label = { Text(pen.displayName) },
                            )
                        }
                    }
                    LabeledSlider(
                        label = "Stroke Width",
                        valueText = "${"%.1f".format(cfg.strokeSize)} mm",
                        value = cfg.strokeSize,
                        range = 0.8f..24f,
                        onChange = { v -> onUpdateConfig { it.copy(strokeSize = v) } },
                    )
                    LabeledSlider(
                        label = "Stabilization (One-Euro)",
                        valueText = "${(cfg.stabilization * 100).toInt()}%",
                        value = cfg.stabilization,
                        range = 0f..1f,
                        onChange = { v -> onUpdateConfig { it.copy(stabilization = v) } },
                    )
                    Text("Line Style", style = MaterialTheme.typography.labelMedium)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        LineStyle.entries.forEach { style ->
                            FilterChip(
                                selected = cfg.lineStyle == style,
                                onClick = { onUpdateConfig { it.copy(lineStyle = style) } },
                                label = { Text(style.displayName) },
                            )
                        }
                    }
                    PopoverSwitchRow("Pressure Sensitivity", cfg.pressureEnabled) { v ->
                        onUpdateConfig { it.copy(pressureEnabled = v) }
                    }
                    PopoverSwitchRow("Hold-to-Draw Shapes", cfg.holdToDrawEnabled) { v ->
                        onUpdateConfig { it.copy(holdToDrawEnabled = v) }
                    }
                    PopoverSwitchRow("Scribble-to-Erase", cfg.scribbleToEraseEnabled) { v ->
                        onUpdateConfig { it.copy(scribbleToEraseEnabled = v) }
                    }
                }

                EditorPopover.CREATIVE_BRUSH -> {
                    PopoverHeader("Creative Brushes (AGSL)", onDismiss)
                    LiveStrokePreview(
                        color = Color(cfg.colorArgb),
                        strokeWidth = cfg.strokeSize,
                        lineStyle = LineStyle.SOLID,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(ToolType.PENCIL, ToolType.WATERCOLOR, ToolType.CALLIGRAPHY).forEach { brush ->
                            FilterChip(
                                selected = cfg.activeTool == brush,
                                onClick = { onSelectTool(brush) },
                                label = { Text(brush.displayName) },
                            )
                        }
                    }
                    LabeledSlider(
                        label = "Brush Size",
                        valueText = "${"%.1f".format(cfg.strokeSize)} mm",
                        value = cfg.strokeSize,
                        range = 1.5f..32f,
                        onChange = { v -> onUpdateConfig { it.copy(strokeSize = v) } },
                    )
                    LabeledSlider(
                        label = "Stabilization",
                        valueText = "${(cfg.stabilization * 100).toInt()}%",
                        value = cfg.stabilization,
                        range = 0f..1f,
                        onChange = { v -> onUpdateConfig { it.copy(stabilization = v) } },
                    )
                }

                EditorPopover.HIGHLIGHTER_SETTINGS -> {
                    PopoverHeader("Overdraw-Clear Highlighter", onDismiss)
                    LiveStrokePreview(
                        color = Color(cfg.highlighterColorArgb).copy(alpha = 0.45f),
                        strokeWidth = cfg.highlighterSize * 0.6f,
                        lineStyle = LineStyle.SOLID,
                    )
                    LabeledSlider(
                        label = "Highlighter Width",
                        valueText = "${cfg.highlighterSize.toInt()} px",
                        value = cfg.highlighterSize,
                        range = 10f..56f,
                        onChange = { v -> onUpdateConfig { it.copy(highlighterSize = v) } },
                    )
                    val hlColors = listOf(0xFFFFE047L, 0xFF80F5A0L, 0xFF7FD8FFL, 0xFFFF9ECBL, 0xFFFFB86CL, 0xFFD2B4FFL)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        hlColors.forEach { argb ->
                            ColorSwatchDot(
                                color = Color(argb),
                                selected = cfg.highlighterColorArgb == argb,
                                onClick = { onSelectColor(argb) },
                            )
                        }
                    }
                }

                EditorPopover.ERASER_SETTINGS -> {
                    PopoverHeader("Smart Eraser", onDismiss)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        EraserMode.entries.forEach { mode ->
                            FilterChip(
                                selected = cfg.eraserMode == mode,
                                onClick = { onUpdateConfig { it.copy(eraserMode = mode) } },
                                label = { Text(mode.displayName) },
                            )
                        }
                    }
                    LabeledSlider(
                        label = "Eraser Radius",
                        valueText = "${cfg.eraserSize.toInt()} px",
                        value = cfg.eraserSize,
                        range = 8f..64f,
                        onChange = { v -> onUpdateConfig { it.copy(eraserSize = v) } },
                    )
                    Text("Erase Filter", style = MaterialTheme.typography.labelMedium)
                    PopoverSwitchRow("Erase Ink Strokes", cfg.eraserFilter.eraseInk) { v ->
                        onUpdateConfig { it.copy(eraserFilter = it.eraserFilter.copy(eraseInk = v)) }
                    }
                    PopoverSwitchRow("Erase Highlighter Only/Too", cfg.eraserFilter.eraseHighlighter) { v ->
                        onUpdateConfig { it.copy(eraserFilter = it.eraserFilter.copy(eraseHighlighter = v)) }
                    }
                    PopoverSwitchRow("Erase Shapes", cfg.eraserFilter.eraseShapes) { v ->
                        onUpdateConfig { it.copy(eraserFilter = it.eraserFilter.copy(eraseShapes = v)) }
                    }
                    PopoverSwitchRow("Auto-Deselect After Erasing", cfg.autoDeselectEraser) { v ->
                        onUpdateConfig { it.copy(autoDeselectEraser = v) }
                    }
                }

                EditorPopover.LASSO_SETTINGS -> {
                    PopoverHeader("Lasso Selection", onDismiss)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LassoMode.entries.forEach { mode ->
                            FilterChip(
                                selected = cfg.lassoMode == mode,
                                onClick = { onUpdateConfig { it.copy(lassoMode = mode) } },
                                label = { Text(mode.displayName) },
                            )
                        }
                    }
                }

                EditorPopover.SHAPE_SETTINGS -> {
                    PopoverHeader("Shapes & Arrows", onDismiss)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ShapeKind.entries.forEach { kind ->
                            FilterChip(
                                selected = cfg.activeShapeKind == kind,
                                onClick = { onUpdateConfig { it.copy(activeShapeKind = kind) } },
                                label = { Text(kind.displayName) },
                            )
                        }
                    }
                    LabeledSlider(
                        label = "Line Weight",
                        valueText = "${"%.1f".format(cfg.strokeSize)} mm",
                        value = cfg.strokeSize,
                        range = 1f..18f,
                        onChange = { v -> onUpdateConfig { it.copy(strokeSize = v) } },
                    )
                }

                EditorPopover.STUDY_TOOLS -> {
                    PopoverHeader("Study & Canvas Tools", onDismiss)
                    Text("Interactive Ruler", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        RulerMode.entries.forEach { mode ->
                            FilterChip(
                                selected = uiState.rulerState.visible && uiState.rulerState.mode == mode,
                                onClick = { onToggleRuler(mode) },
                                label = { Text(mode.displayName) },
                            )
                        }
                    }
                    HorizontalDivider()
                    StudyToolActionRow(Icons.Rounded.AutoFixHigh, "Study Tape (Cover & Reveal)") {
                        onSelectTool(ToolType.STUDY_TAPE)
                    }
                    StudyToolActionRow(
                        if (uiState.allTapesRevealed) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        if (uiState.allTapesRevealed) "Hide All Study Tapes" else "Reveal All Study Tapes",
                        onToggleAllTapes,
                    )
                    StudyToolActionRow(Icons.Rounded.ZoomIn, if (uiState.zoomboxVisible) "Close Zoombox" else "Open Zoombox Magnifier", onToggleZoombox)
                    StudyToolActionRow(Icons.Rounded.Height, "Insert Vertical Space") {
                        onSelectTool(ToolType.INSERT_SPACE)
                    }
                    StudyToolActionRow(Icons.Rounded.TextFields, "Add Floating Text Box") {
                        onSelectTool(ToolType.TEXT_BOX)
                    }
                    StudyToolActionRow(Icons.AutoMirrored.Rounded.StickyNote2, "Add Pastel Sticky Note") {
                        onSelectTool(ToolType.STICKY_NOTE)
                    }
                    StudyToolActionRow(Icons.Rounded.Highlight, "Laser Pointer (${cfg.laserMode.displayName})") {
                        onUpdateConfig {
                            it.copy(
                                activeTool = ToolType.LASER_POINTER,
                                laserMode = if (it.laserMode == LaserMode.LINE) LaserMode.DOT else LaserMode.LINE,
                            )
                        }
                        onDismiss()
                    }
                }

                EditorPopover.COLOR_PALETTE -> {
                    PopoverHeader("Color Palette", onDismiss)
                    val palette = listOf(
                        0xFF1B1B1FL, 0xFF525866L, 0xFF358DF1L, 0xFF00639CL, 0xFF2FA84FL,
                        0xFF80DC78L, 0xFFE53838L, 0xFFFF6A61L, 0xFFFF9200L, 0xFFFFC52FL,
                        0xFF9C4DF4L, 0xFFE371FFL, 0xFFB90063L, 0xFF00ACC1L, 0xFFFFFFFFL,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        palette.forEach { argb ->
                            ColorSwatchDot(
                                color = Color(argb),
                                selected = cfg.colorArgb == argb,
                                diameter = 28.dp,
                                onClick = {
                                    onSelectColor(argb)
                                    onDismiss()
                                },
                            )
                        }
                    }
                }

                EditorPopover.PAGE_SETTINGS -> {
                    PopoverHeader("Page & Workspace", onDismiss)
                    PopoverSwitchRow("Dark Mode Auto-Invert", uiState.document.darkModeAutoInvert) {
                        onToggleDarkInvert()
                    }
                    Text("Toolbox Dock", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(ToolboxDockPosition.TOP, ToolboxDockPosition.BOTTOM).forEach { pos ->
                            FilterChip(
                                selected = uiState.dockPosition == pos,
                                onClick = { onSetDock(pos) },
                                label = { Text(pos.name) },
                            )
                        }
                    }
                    Text("Paper Template", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PaperTemplate.entries.forEach { template ->
                            FilterChip(
                                selected = uiState.currentPage.paperTemplate == template,
                                onClick = { onSetTemplate(template) },
                                label = { Text(template.displayName) },
                            )
                        }
                    }
                }

                EditorPopover.EXPORT_MENU -> {
                    PopoverHeader("Export & Compatibility", onDismiss)
                    StudyToolActionRow(Icons.Rounded.PictureAsPdf, "Export as PDF") {
                        onDismiss()
                        onExportPdf()
                    }
                    StudyToolActionRow(Icons.Rounded.SaveAlt, "Export as Saber .sbn2 (BSON v19)") {
                        onDismiss()
                        onExportSbn2()
                    }
                }

                EditorPopover.NONE -> Unit
            }
        }
    }
}

/**
 * Floating contextual action bar displayed whenever strokes are selected with Lasso.
 */
@Composable
fun FloatingSelectionPill(
    selectedCount: Int,
    onRecolor: (Long) -> Unit,
    onStraighten: () -> Unit,
    onRotateLeft: () -> Unit,
    onRotateRight: () -> Unit,
    onDuplicate: () -> Unit,
    onToggleLock: () -> Unit,
    onDelete: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = selectedCount > 0,
        enter = fadeIn() + slideInVertically(SaberMotion.standardSpring()) { it },
        exit = fadeOut() + slideOutVertically { it },
        modifier = modifier,
    ) {
        FloatingPillSurface(contentPadding = PaddingValues(horizontal = 10.dp, vertical = 5.dp)) {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "$selectedCount",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 6.dp),
                )
                listOf(0xFF1B1B1FL, 0xFF358DF1L, 0xFFE53838L, 0xFF2FA84FL).forEach { argb ->
                    ColorSwatchDot(
                        color = Color(argb),
                        selected = false,
                        diameter = 16.dp,
                        onClick = { onRecolor(argb) },
                    )
                }
                PillIconButton(Icons.Rounded.FormatAlignJustify, "Straighten Handwriting", onStraighten, size = 34.dp, iconSize = 18.dp)
                PillIconButton(Icons.AutoMirrored.Rounded.RotateLeft, "Rotate -15°", onRotateLeft, size = 34.dp, iconSize = 18.dp)
                PillIconButton(Icons.AutoMirrored.Rounded.RotateRight, "Rotate +15°", onRotateRight, size = 34.dp, iconSize = 18.dp)
                PillIconButton(Icons.Rounded.ContentCopy, "Duplicate", onDuplicate, size = 34.dp, iconSize = 18.dp)
                PillIconButton(Icons.Rounded.Lock, "Lock/Unlock", onToggleLock, size = 34.dp, iconSize = 18.dp)
                PillIconButton(Icons.Rounded.Delete, "Delete", onDelete, tint = MaterialTheme.colorScheme.error, size = 34.dp, iconSize = 18.dp)
                PillIconButton(Icons.Rounded.Close, "Done", onClear, size = 34.dp, iconSize = 18.dp)
            }
        }
    }
}

@Composable
private fun LiveStrokePreview(color: Color, strokeWidth: Float, lineStyle: LineStyle) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp),
        shape = RoundedCornerShape(SaberRadius.Md),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Canvas(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            val path = Path()
            val steps = 40
            for (i in 0..steps) {
                val t = i.toFloat() / steps
                val x = size.width * t
                val y = size.height * 0.5f + sin(t * 2.0 * PI).toFloat() * (size.height * 0.34f)
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            val u = strokeWidth.coerceAtLeast(2f)
            val effect = when (lineStyle) {
                LineStyle.SOLID -> null
                LineStyle.DOTTED -> PathEffect.dashPathEffect(floatArrayOf(1f, u * 2.5f))
                LineStyle.SHORT_DASH -> PathEffect.dashPathEffect(floatArrayOf(u * 3f, u * 2.5f))
                LineStyle.LONG_DASH -> PathEffect.dashPathEffect(floatArrayOf(u * 7f, u * 3.5f))
                LineStyle.MIXED_DASH -> PathEffect.dashPathEffect(floatArrayOf(u * 6f, u * 2f, u * 2f, u * 2f))
                LineStyle.DOT_DASH -> PathEffect.dashPathEffect(floatArrayOf(u * 5f, u * 2f, 1f, u * 2f))
            }
            drawPath(
                path = path,
                color = color,
                style = Stroke(width = strokeWidth.coerceIn(1.5f, 22f), cap = StrokeCap.Round, pathEffect = effect),
            )
        }
    }
}

@Composable
private fun PopoverHeader(title: String, onDismiss: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        PillIconButton(Icons.Rounded.Close, "Close", onDismiss, size = 28.dp, iconSize = 16.dp)
    }
}

@Composable
private fun LabeledSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text(valueText, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            modifier = Modifier.height(34.dp),
        )
    }
}

@Composable
private fun PopoverSwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun StudyToolActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(SaberRadius.Sm))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}
