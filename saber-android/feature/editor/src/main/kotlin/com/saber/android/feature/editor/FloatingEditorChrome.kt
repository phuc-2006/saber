package com.saber.android.feature.editor

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.material.icons.automirrored.rounded.ViewSidebar
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddBox
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.BorderColor
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Create
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FormatAlignJustify
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Height
import androidx.compose.material.icons.rounded.Highlight
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PanTool
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material3.Button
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.saber.android.core.designsystem.AnchoredPopoverContainer
import com.saber.android.core.designsystem.ColorSwatchDot
import com.saber.android.core.designsystem.FloatingPillSurface
import com.saber.android.core.designsystem.PillIconButton
import com.saber.android.core.designsystem.SaberMotion
import com.saber.android.core.designsystem.SaberRadius
import com.saber.android.core.model.CanvasMode
import com.saber.android.core.model.EraserMode
import com.saber.android.core.model.InsertPagePosition
import com.saber.android.core.model.LaserMode
import com.saber.android.core.model.LassoMode
import com.saber.android.core.model.LineStyle
import com.saber.android.core.model.OneFingerMode
import com.saber.android.core.model.PaperColorPreset
import com.saber.android.core.model.PaperTemplate
import com.saber.android.core.model.RulerMode
import com.saber.android.core.model.ShapeKind
import com.saber.android.core.model.ToolConfiguration
import com.saber.android.core.model.ToolType
import com.saber.android.core.model.ToolboxDockPosition
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Notewise-inspired SINGLE-ROW Maximum-Canvas Top Floating Workspace Chrome:
 *  ( ← )  [ Sidebar | Pages | Insert + | Quick Switch ]  [ Undo | Redo | Tools + Quick Colors/Sizes | Stylus/Finger | ⚙️ | ⌄ ]  [ 👁 Read-Only | ••• More ]
 * Reclaims +60dp of precious writing paper compared to stacked dual-row toolbars!
 */
@Composable
fun NotewiseSingleRowTopChrome(
    uiState: EditorUiState,
    onBack: () -> Unit,
    onToggleSidebar: () -> Unit,
    onOpenOverview: () -> Unit,
    onToggleInsertMenu: () -> Unit,
    onToggleQuickSwitcher: () -> Unit,
    onRenameActiveNote: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onSelectTool: (ToolType) -> Unit,
    onToggleRuler: () -> Unit,
    onToggleZoombox: () -> Unit,
    onInsertImageClick: () -> Unit,
    onSelectQuickColor: (Long) -> Unit,
    onSelectQuickSize: (Float) -> Unit,
    onToggleColorPalette: () -> Unit,
    onOpenStylusSettings: () -> Unit,
    onOpenCustomizeToolbar: () -> Unit,
    onToggleToolbarCollapsed: () -> Unit,
    onToggleReadOnly: () -> Unit,
    onToggleMoreMenu: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isCompactPhone = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 600
    if (isCompactPhone) {
        Column(
            modifier = modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FloatingPillSurface(shape = CircleShape, contentPadding = PaddingValues(3.dp)) {
                        PillIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onBack, size = 30.dp, iconSize = 17.dp)
                    }
                    FloatingPillSurface(contentPadding = PaddingValues(horizontal = 3.dp, vertical = 3.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            PillIconButton(Icons.AutoMirrored.Rounded.ViewSidebar, "Document Sidebar", onToggleSidebar, selected = uiState.showSidebar, size = 30.dp, iconSize = 17.dp)
                            PillIconButton(Icons.Rounded.GridView, "Page Overview", onOpenOverview, size = 30.dp, iconSize = 17.dp)
                            PillIconButton(Icons.Rounded.AddBox, "Insert Menu", onToggleInsertMenu, selected = uiState.activePopover == EditorPopover.INSERT_MENU, size = 30.dp, iconSize = 17.dp)
                            PillIconButton(Icons.Rounded.Layers, "Quick Switcher", onToggleQuickSwitcher, selected = uiState.activePopover == EditorPopover.QUICK_SWITCHER, size = 30.dp, iconSize = 17.dp)
                        }
                    }
                }
                FloatingPillSurface(contentPadding = PaddingValues(horizontal = 3.dp, vertical = 3.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PillIconButton(
                            icon = if (uiState.isReadOnly) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            contentDescription = if (uiState.isReadOnly) "Exit Read-Only" else "Read-Only Mode",
                            selected = uiState.isReadOnly,
                            onClick = onToggleReadOnly,
                            size = 30.dp,
                            iconSize = 17.dp,
                        )
                        PillIconButton(
                            icon = Icons.Rounded.MoreHoriz,
                            contentDescription = "More Options",
                            selected = uiState.activePopover == EditorPopover.MORE_MENU,
                            onClick = onToggleMoreMenu,
                            size = 30.dp,
                            iconSize = 17.dp,
                        )
                    }
                }
            }
            if (!uiState.isReadOnly && !uiState.isToolbarCollapsed && uiState.dockPosition == ToolboxDockPosition.TOP) {
                FloatingToolboxPill(
                    toolConfig = uiState.toolConfig,
                    activePopover = uiState.activePopover,
                    rulerVisible = uiState.rulerState.visible,
                    zoomboxVisible = uiState.zoomboxVisible,
                    canUndo = uiState.canUndo,
                    canRedo = uiState.canRedo,
                    onUndo = onUndo,
                    onRedo = onRedo,
                    onSelectTool = onSelectTool,
                    onToggleRuler = onToggleRuler,
                    onToggleZoombox = onToggleZoombox,
                    onInsertImageClick = onInsertImageClick,
                    onSelectQuickColor = onSelectQuickColor,
                    onSelectQuickSize = onSelectQuickSize,
                    onToggleColorPalette = onToggleColorPalette,
                    onOpenStylusSettings = onOpenStylusSettings,
                    onOpenCustomizeToolbar = onOpenCustomizeToolbar,
                    onToggleCollapsed = onToggleToolbarCollapsed,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        return
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // 1. Standalone circular Back button (exact Notewise geometry)
        FloatingPillSurface(
            shape = CircleShape,
            contentPadding = PaddingValues(3.dp),
        ) {
            PillIconButton(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "Back",
                onClick = onBack,
                size = 30.dp,
                iconSize = 17.dp,
            )
        }

        // 2. Left Document Utility Pill: Sidebar, Page Grid, Insert +, Quick Switcher
        FloatingPillSurface(contentPadding = PaddingValues(horizontal = 3.dp, vertical = 3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PillIconButton(
                    icon = Icons.AutoMirrored.Rounded.ViewSidebar,
                    contentDescription = "Document Sidebar",
                    selected = uiState.showSidebar,
                    onClick = onToggleSidebar,
                    size = 30.dp,
                    iconSize = 17.dp,
                )
                PillIconButton(
                    icon = Icons.Rounded.GridView,
                    contentDescription = "Page Overview",
                    onClick = onOpenOverview,
                    size = 30.dp,
                    iconSize = 17.dp,
                )
                PillIconButton(
                    icon = Icons.Rounded.AddBox,
                    contentDescription = "Insert Menu",
                    selected = uiState.activePopover == EditorPopover.INSERT_MENU,
                    onClick = onToggleInsertMenu,
                    size = 30.dp,
                    iconSize = 17.dp,
                )
                PillIconButton(
                    icon = Icons.Rounded.Layers,
                    contentDescription = "Quick Switcher",
                    selected = uiState.activePopover == EditorPopover.QUICK_SWITCHER,
                    onClick = onToggleQuickSwitcher,
                    size = 30.dp,
                    iconSize = 17.dp,
                )
            }
        }

        // 3. Center Main Floating Pill: Full Toolbox (when docked TOP), Read-Only banner, or Compact Title
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.Center,
        ) {
            when {
                uiState.isReadOnly -> {
                    FloatingPillSurface(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.clickable(onClick = onToggleReadOnly),
                        ) {
                            Icon(Icons.Rounded.Visibility, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                            Text(
                                text = "${uiState.document.title} • Read-Only",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                uiState.isToolbarCollapsed -> {
                    FloatingPillSurface(contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = uiState.document.title,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .widthIn(max = 180.dp)
                                    .clickable(onClick = onRenameActiveNote),
                            )
                            PillIconButton(
                                icon = Icons.Rounded.ExpandMore,
                                contentDescription = "Expand Toolbar",
                                onClick = onToggleToolbarCollapsed,
                                size = 28.dp,
                                iconSize = 18.dp,
                            )
                        }
                    }
                }
                uiState.dockPosition == ToolboxDockPosition.TOP -> {
                    FloatingToolboxPill(
                        toolConfig = uiState.toolConfig,
                        activePopover = uiState.activePopover,
                        rulerVisible = uiState.rulerState.visible,
                        zoomboxVisible = uiState.zoomboxVisible,
                        canUndo = uiState.canUndo,
                        canRedo = uiState.canRedo,
                        onUndo = onUndo,
                        onRedo = onRedo,
                        onSelectTool = onSelectTool,
                        onToggleRuler = onToggleRuler,
                        onToggleZoombox = onToggleZoombox,
                        onInsertImageClick = onInsertImageClick,
                        onSelectQuickColor = onSelectQuickColor,
                        onSelectQuickSize = onSelectQuickSize,
                        onToggleColorPalette = onToggleColorPalette,
                        onOpenStylusSettings = onOpenStylusSettings,
                        onOpenCustomizeToolbar = onOpenCustomizeToolbar,
                        onToggleCollapsed = onToggleToolbarCollapsed,
                    )
                }
                else -> {
                    // When toolbox is docked BOTTOM, top center holds Undo/Redo + Note Title
                    FloatingPillSurface(contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            PillIconButton(Icons.AutoMirrored.Rounded.Undo, "Undo", onUndo, enabled = uiState.canUndo, size = 30.dp, iconSize = 17.dp)
                            PillIconButton(Icons.AutoMirrored.Rounded.Redo, "Redo", onRedo, enabled = uiState.canRedo, size = 30.dp, iconSize = 17.dp)
                            Text(
                                text = uiState.document.title,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .widthIn(max = 200.dp)
                                    .padding(horizontal = 6.dp)
                                    .clickable(onClick = onRenameActiveNote),
                            )
                        }
                    }
                }
            }
        }

        // 4. Right Utility Pill: Read-Only Eye + More Menu (•••)
        FloatingPillSurface(contentPadding = PaddingValues(horizontal = 3.dp, vertical = 3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PillIconButton(
                    icon = if (uiState.isReadOnly) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                    contentDescription = if (uiState.isReadOnly) "Exit Read-Only" else "Read-Only Mode",
                    selected = uiState.isReadOnly,
                    onClick = onToggleReadOnly,
                    size = 30.dp,
                    iconSize = 17.dp,
                )
                PillIconButton(
                    icon = Icons.Rounded.MoreHoriz,
                    contentDescription = "More Options",
                    selected = uiState.activePopover == EditorPopover.MORE_MENU,
                    onClick = onToggleMoreMenu,
                    size = 30.dp,
                    iconSize = 17.dp,
                )
            }
        }
    }
}

/**
 * Full Notewise-grade Floating Pill Toolbox with Undo/Redo, 16 tools (respecting Customize Toolbar),
 * Quick Colors, Stylus & Finger settings button, Customize ⚙️ & Collapse ⌄ — tuned so ALL buttons
 * fit cleanly in ONE row on tablets without horizontal clipping!
 */
@Composable
fun FloatingToolboxPill(
    toolConfig: ToolConfiguration,
    activePopover: EditorPopover,
    rulerVisible: Boolean,
    zoomboxVisible: Boolean,
    canUndo: Boolean,
    canRedo: Boolean,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onSelectTool: (ToolType) -> Unit,
    onToggleRuler: () -> Unit,
    onToggleZoombox: () -> Unit,
    onInsertImageClick: () -> Unit,
    onSelectQuickColor: (Long) -> Unit,
    @Suppress("UNUSED_PARAMETER") onSelectQuickSize: (Float) -> Unit,
    onToggleColorPalette: () -> Unit,
    onOpenStylusSettings: () -> Unit,
    onOpenCustomizeToolbar: () -> Unit,
    onToggleCollapsed: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val activeTool = toolConfig.activeTool
    val hidden = toolConfig.hiddenTools
    val activeColor = if (activeTool == ToolType.HIGHLIGHTER) toolConfig.highlighterColorArgb else toolConfig.colorArgb
    val isPenSelected = activeTool == ToolType.FOUNTAIN_PEN || activeTool == ToolType.BALLPOINT_PEN || activeTool == ToolType.BRUSH_PEN
    val isCreativeSelected = activeTool == ToolType.PENCIL || activeTool == ToolType.WATERCOLOR || activeTool == ToolType.CALLIGRAPHY

    FloatingPillSurface(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 5.dp, vertical = 3.dp),
    ) {
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            // 0. Undo / Redo + Hand / Pan right at the start of the Notewise pill
            PillIconButton(Icons.AutoMirrored.Rounded.Undo, "Undo", onUndo, enabled = canUndo, size = 29.dp, iconSize = 16.dp)
            PillIconButton(Icons.AutoMirrored.Rounded.Redo, "Redo", onRedo, enabled = canRedo, size = 29.dp, iconSize = 16.dp)

            if (ToolType.HAND_PAN !in hidden) {
                PillIconButton(
                    icon = Icons.Rounded.PanTool,
                    contentDescription = "Hand / Scroll Mode",
                    selected = activeTool == ToolType.HAND_PAN,
                    onClick = { onSelectTool(ToolType.HAND_PAN) },
                    size = 29.dp,
                    iconSize = 16.dp,
                )
            }

            VerticalDivider(modifier = Modifier.height(18.dp).padding(horizontal = 2.dp), color = MaterialTheme.colorScheme.outlineVariant)

            // 1. Drawing & Editing Tools
            PillIconButton(
                icon = Icons.Rounded.Edit,
                contentDescription = "Pen",
                selected = isPenSelected,
                onClick = { onSelectTool(if (isPenSelected) activeTool else ToolType.FOUNTAIN_PEN) },
                size = 29.dp,
                iconSize = 16.dp,
            )
            if (ToolType.PENCIL !in hidden) {
                PillIconButton(
                    icon = Icons.Rounded.Brush,
                    contentDescription = "Creative Brush",
                    selected = isCreativeSelected,
                    onClick = { onSelectTool(if (isCreativeSelected) activeTool else ToolType.PENCIL) },
                    size = 29.dp,
                    iconSize = 16.dp,
                )
            }
            if (ToolType.HIGHLIGHTER !in hidden) {
                PillIconButton(
                    icon = Icons.Rounded.BorderColor,
                    contentDescription = "Highlighter",
                    selected = activeTool == ToolType.HIGHLIGHTER,
                    onClick = { onSelectTool(ToolType.HIGHLIGHTER) },
                    size = 29.dp,
                    iconSize = 16.dp,
                )
            }
            PillIconButton(
                icon = Icons.Rounded.CleaningServices,
                contentDescription = "Eraser",
                selected = activeTool == ToolType.ERASER,
                onClick = { onSelectTool(ToolType.ERASER) },
                size = 29.dp,
                iconSize = 16.dp,
            )
            if (ToolType.STUDY_TAPE !in hidden) {
                PillIconButton(
                    icon = Icons.Rounded.AutoFixHigh,
                    contentDescription = "Study Tape",
                    selected = activeTool == ToolType.STUDY_TAPE,
                    onClick = { onSelectTool(ToolType.STUDY_TAPE) },
                    size = 29.dp,
                    iconSize = 16.dp,
                )
            }
            if (ToolType.LASSO !in hidden) {
                PillIconButton(
                    icon = Icons.Rounded.SelectAll,
                    contentDescription = "Lasso Select",
                    selected = activeTool == ToolType.LASSO,
                    onClick = { onSelectTool(ToolType.LASSO) },
                    size = 29.dp,
                    iconSize = 16.dp,
                )
            }
            if (ToolType.SHAPES !in hidden) {
                PillIconButton(
                    icon = Icons.Rounded.Category,
                    contentDescription = "Shapes",
                    selected = activeTool == ToolType.SHAPES,
                    onClick = { onSelectTool(ToolType.SHAPES) },
                    size = 29.dp,
                    iconSize = 16.dp,
                )
            }

            // 2. Content & Object Tools
            if (ToolType.IMAGE !in hidden) {
                PillIconButton(
                    icon = Icons.Rounded.Image,
                    contentDescription = "Insert Image",
                    selected = activeTool == ToolType.IMAGE,
                    onClick = onInsertImageClick,
                    size = 29.dp,
                    iconSize = 16.dp,
                )
            }
            if (ToolType.TEXT_BOX !in hidden) {
                PillIconButton(
                    icon = Icons.Rounded.TextFields,
                    contentDescription = "Text Box",
                    selected = activeTool == ToolType.TEXT_BOX,
                    onClick = { onSelectTool(ToolType.TEXT_BOX) },
                    size = 29.dp,
                    iconSize = 16.dp,
                )
            }
            if (ToolType.STICKY_NOTE !in hidden) {
                PillIconButton(
                    icon = Icons.AutoMirrored.Rounded.StickyNote2,
                    contentDescription = "Sticky Note",
                    selected = activeTool == ToolType.STICKY_NOTE,
                    onClick = { onSelectTool(ToolType.STICKY_NOTE) },
                    size = 29.dp,
                    iconSize = 16.dp,
                )
            }
            if (ToolType.TABLE !in hidden) {
                PillIconButton(
                    icon = Icons.Rounded.TableChart,
                    contentDescription = "Table",
                    selected = activeTool == ToolType.TABLE || activePopover == EditorPopover.TABLE_SETTINGS,
                    onClick = { onSelectTool(ToolType.TABLE) },
                    size = 29.dp,
                    iconSize = 16.dp,
                )
            }

            // 3. Precision & Study Tools
            if (ToolType.INSERT_SPACE !in hidden) {
                PillIconButton(
                    icon = Icons.Rounded.Height,
                    contentDescription = "Insert Space",
                    selected = activeTool == ToolType.INSERT_SPACE,
                    onClick = { onSelectTool(ToolType.INSERT_SPACE) },
                    size = 29.dp,
                    iconSize = 16.dp,
                )
            }
            if (ToolType.ZOOMBOX !in hidden) {
                PillIconButton(
                    icon = Icons.Rounded.ZoomIn,
                    contentDescription = "Zoombox",
                    selected = zoomboxVisible,
                    onClick = onToggleZoombox,
                    size = 29.dp,
                    iconSize = 16.dp,
                )
            }
            if (ToolType.RULER !in hidden) {
                PillIconButton(
                    icon = Icons.Rounded.Straighten,
                    contentDescription = "Ruler",
                    selected = rulerVisible,
                    onClick = onToggleRuler,
                    size = 29.dp,
                    iconSize = 16.dp,
                )
            }
            if (ToolType.LASER_POINTER !in hidden) {
                PillIconButton(
                    icon = Icons.Rounded.Highlight,
                    contentDescription = "Laser Pointer",
                    selected = activeTool == ToolType.LASER_POINTER,
                    onClick = { onSelectTool(ToolType.LASER_POINTER) },
                    size = 29.dp,
                    iconSize = 16.dp,
                )
            }

            VerticalDivider(modifier = Modifier.height(18.dp).padding(horizontal = 2.dp), color = MaterialTheme.colorScheme.outlineVariant)

            // 4. Compact 3 Favorite Color Swatches + Palette
            toolConfig.quickColors.take(3).forEach { argb ->
                Box(modifier = Modifier.padding(horizontal = 1.dp)) {
                    ColorSwatchDot(
                        color = Color(argb),
                        selected = activeColor == argb,
                        diameter = 15.dp,
                        onClick = { onSelectQuickColor(argb) },
                    )
                }
            }
            PillIconButton(
                icon = Icons.Rounded.Palette,
                contentDescription = "All Colors",
                selected = activePopover == EditorPopover.COLOR_PALETTE,
                onClick = onToggleColorPalette,
                size = 28.dp,
                iconSize = 16.dp,
            )

            VerticalDivider(modifier = Modifier.height(18.dp).padding(horizontal = 2.dp), color = MaterialTheme.colorScheme.outlineVariant)

            // 5. Direct Stylus & Finger Settings, Customize ⚙️ & Collapse ⌄ (100% visible on tablet!)
            PillIconButton(
                icon = if (toolConfig.oneFingerMode == OneFingerMode.DRAW) Icons.Rounded.TouchApp else Icons.Rounded.Draw,
                contentDescription = "Stylus & Finger Settings",
                selected = activePopover == EditorPopover.STYLUS_SETTINGS || toolConfig.oneFingerMode == OneFingerMode.SCROLL,
                onClick = onOpenStylusSettings,
                size = 29.dp,
                iconSize = 16.dp,
            )
            PillIconButton(
                icon = Icons.Rounded.Settings,
                contentDescription = "Customize Toolbar",
                selected = activePopover == EditorPopover.CUSTOMIZE_TOOLBAR,
                onClick = onOpenCustomizeToolbar,
                size = 29.dp,
                iconSize = 16.dp,
            )
            PillIconButton(
                icon = Icons.Rounded.ExpandLess,
                contentDescription = "Collapse Toolbar",
                onClick = onToggleCollapsed,
                size = 28.dp,
                iconSize = 16.dp,
            )
        }
    }
}

/**
 * Anchored Zero-Reflow Tool & Workspace Popovers (modeled directly on the 10 Notewise reference screenshots).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditorAnchoredPopover(
    uiState: EditorUiState,
    onDismiss: () -> Unit,
    onSelectTool: (ToolType) -> Unit,
    onSelectColor: (Long) -> Unit,
    onUpdateConfig: ((ToolConfiguration) -> ToolConfiguration) -> Unit,
    onSetOneFingerMode: (OneFingerMode) -> Unit,
    onToggleTwoFingerUndo: () -> Unit,
    onToggleRuler: (RulerMode?) -> Unit,
    onToggleZoombox: () -> Unit,
    onToggleAllTapes: () -> Unit,
    onUpdatePendingTable: (rows: Int?, cols: Int?, header: Boolean?) -> Unit,
    onInsertTableNow: () -> Unit,
    onPasteClipboard: () -> Unit,
    onClearCurrentPage: () -> Unit,
    onSetTemplate: (PaperTemplate, Boolean) -> Unit,
    onSetPaperColor: (Long, Boolean) -> Unit,
    onSetLineSpacing: (Float, Boolean) -> Unit,
    onToggleOrientation: () -> Unit,
    onSetCanvasMode: (CanvasMode) -> Unit,
    onSetDock: (ToolboxDockPosition) -> Unit,
    onToggleToolVisible: (ToolType) -> Unit,
    onToggleDarkInvert: () -> Unit,
    onToggleBookmark: () -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleReadOnly: () -> Unit,
    onRenameNote: () -> Unit,
    onOpenGoToPage: () -> Unit,
    onOpenPopover: (EditorPopover) -> Unit,
    onSelectInsertPosition: (InsertPagePosition) -> Unit,
    onInsertNewPage: () -> Unit,
    onInsertImage: () -> Unit,
    onSelectNote: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onExportPdf: () -> Unit,
    onExportSbn2: () -> Unit,
    onExportPng: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val cfg = uiState.toolConfig
    var applyPaperToAllPages by remember { mutableStateOf(false) }

    AnchoredPopoverContainer(
        visible = uiState.activePopover != EditorPopover.NONE,
        modifier = modifier.widthIn(min = 300.dp, max = 384.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            when (uiState.activePopover) {
                EditorPopover.PEN_SETTINGS -> {
                    PopoverHeader("Pen & Handwriting Optimizer", onDismiss)
                    DottedLiveStrokePreview(
                        color = Color(cfg.colorArgb),
                        strokeWidth = cfg.strokeSize,
                        lineStyle = cfg.lineStyle,
                    )
                    // 3 Notewise-style visual nib cards (Fountain / Ballpoint / Brush)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(
                            Triple(ToolType.FOUNTAIN_PEN, "Fountain", Icons.Rounded.Create),
                            Triple(ToolType.BALLPOINT_PEN, "Ballpoint", Icons.Rounded.Edit),
                            Triple(ToolType.BRUSH_PEN, "Brush", Icons.Rounded.Draw),
                        ).forEach { (pen, label, icon) ->
                            val selected = cfg.activeTool == pen
                            Surface(
                                shape = RoundedCornerShape(SaberRadius.Md),
                                color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                                else MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(
                                    width = if (selected) 1.5.dp else 0.75.dp,
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(SaberRadius.Md))
                                    .clickable { onSelectTool(pen) },
                            ) {
                                Column(
                                    modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        icon,
                                        null,
                                        tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                        }
                    }

                    StepperSlider(
                        label = "Thickness",
                        valueText = "${"%.1f".format(cfg.strokeSize)}",
                        value = cfg.strokeSize,
                        range = 0.8f..24f,
                        step = 0.5f,
                        onChange = { v -> onUpdateConfig { it.copy(strokeSize = v) } },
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
                    PopoverSwitchRow("Hold-to-Draw Shapes", cfg.holdToDrawEnabled) { v ->
                        onUpdateConfig { it.copy(holdToDrawEnabled = v) }
                    }
                    PopoverSwitchRow("Scribble-to-Erase", cfg.scribbleToEraseEnabled) { v ->
                        onUpdateConfig { it.copy(scribbleToEraseEnabled = v) }
                    }
                    PopoverSwitchRow("Circle-to-Lasso", cfg.circleToLassoEnabled) { v ->
                        onUpdateConfig { it.copy(circleToLassoEnabled = v) }
                    }
                    PopoverSwitchRow("Pressure & Velocity Taper", cfg.pressureEnabled) { v ->
                        onUpdateConfig { it.copy(pressureEnabled = v) }
                    }
                    LabeledSlider(
                        label = "Live Stabilization (One-Euro)",
                        valueText = "${(cfg.stabilization * 100).roundToInt()}%",
                        value = cfg.stabilization,
                        range = 0f..1f,
                        onChange = { v -> onUpdateConfig { it.copy(stabilization = v) } },
                    )
                    LabeledSlider(
                        label = "Post-Stroke Smoothing",
                        valueText = "${(cfg.postStrokeSmoothing * 100).roundToInt()}%",
                        value = cfg.postStrokeSmoothing,
                        range = 0f..1f,
                        onChange = { v -> onUpdateConfig { it.copy(postStrokeSmoothing = v) } },
                    )
                    // Quick colors row matching Notewise Screenshot #9 bottom strip
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val quickDots = listOf(0xFF1B1B1FL, 0xFFE53838L, 0xFF358DF1L, 0xFF2FA84FL, 0xFFFFC52FL, 0xFFFF9200L, 0xFF9C4DF4L)
                        quickDots.forEach { argb ->
                            ColorSwatchDot(
                                color = Color(argb),
                                selected = cfg.colorArgb == argb,
                                diameter = 22.dp,
                                onClick = { onSelectColor(argb) },
                            )
                        }
                        PillIconButton(
                            icon = Icons.Rounded.Palette,
                            contentDescription = "Color Wheel",
                            onClick = { onOpenPopover(EditorPopover.COLOR_PALETTE) },
                            size = 28.dp,
                            iconSize = 16.dp,
                        )
                    }
                }

                EditorPopover.CREATIVE_BRUSH -> {
                    PopoverHeader("Creative Brushes (AGSL)", onDismiss)
                    DottedLiveStrokePreview(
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
                    StepperSlider(
                        label = "Brush Size",
                        valueText = "${"%.1f".format(cfg.strokeSize)}",
                        value = cfg.strokeSize,
                        range = 1.5f..32f,
                        step = 1f,
                        onChange = { v -> onUpdateConfig { it.copy(strokeSize = v) } },
                    )
                    LabeledSlider(
                        label = "Post-Stroke Smoothing",
                        valueText = "${(cfg.postStrokeSmoothing * 100).roundToInt()}%",
                        value = cfg.postStrokeSmoothing,
                        range = 0f..1f,
                        onChange = { v -> onUpdateConfig { it.copy(postStrokeSmoothing = v) } },
                    )
                }

                EditorPopover.HIGHLIGHTER_SETTINGS -> {
                    PopoverHeader("Overdraw-Clear Highlighter", onDismiss)
                    DottedLiveStrokePreview(
                        color = Color(cfg.highlighterColorArgb).copy(alpha = 0.45f),
                        strokeWidth = cfg.highlighterSize * 0.55f,
                        lineStyle = LineStyle.SOLID,
                    )
                    StepperSlider(
                        label = "Highlighter Width",
                        valueText = "${cfg.highlighterSize.roundToInt()}",
                        value = cfg.highlighterSize,
                        range = 10f..56f,
                        step = 2f,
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
                    DottedEraserRadiusPreview(radiusPx = cfg.eraserSize)
                    StepperSlider(
                        label = "Size",
                        valueText = "${cfg.eraserSize.roundToInt()}",
                        value = cfg.eraserSize,
                        range = 8f..64f,
                        step = 2f,
                        onChange = { v -> onUpdateConfig { it.copy(eraserSize = v) } },
                    )
                    PopoverSwitchRow(
                        label = "Erase Entire Stroke",
                        checked = cfg.eraserMode == EraserMode.STROKE,
                    ) { entire ->
                        onUpdateConfig {
                            it.copy(eraserMode = if (entire) EraserMode.STROKE else EraserMode.PIXEL_PARTIAL)
                        }
                    }
                    PopoverSwitchRow("Erase Locked Objects", cfg.eraserFilter.eraseLocked) { v ->
                        onUpdateConfig { it.copy(eraserFilter = it.eraserFilter.copy(eraseLocked = v)) }
                    }
                    PopoverSwitchRow("Auto-Deselect After Erasing", cfg.autoDeselectEraser) { v ->
                        onUpdateConfig { it.copy(autoDeselectEraser = v) }
                    }
                    Text("Erase Filter", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = cfg.eraserFilter.eraseInk,
                            onClick = { onUpdateConfig { it.copy(eraserFilter = it.eraserFilter.copy(eraseInk = !it.eraserFilter.eraseInk)) } },
                            label = { Text("Ink") },
                        )
                        FilterChip(
                            selected = cfg.eraserFilter.eraseHighlighter,
                            onClick = { onUpdateConfig { it.copy(eraserFilter = it.eraserFilter.copy(eraseHighlighter = !it.eraserFilter.eraseHighlighter)) } },
                            label = { Text("Highlighter") },
                        )
                        FilterChip(
                            selected = cfg.eraserFilter.eraseShapes,
                            onClick = { onUpdateConfig { it.copy(eraserFilter = it.eraserFilter.copy(eraseShapes = !it.eraserFilter.eraseShapes)) } },
                            label = { Text("Shapes") },
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(SaberRadius.Sm))
                            .clickable(onClick = onClearCurrentPage)
                            .padding(horizontal = 8.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Rounded.DeleteSweep, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(19.dp))
                        Text("Clear Current Page", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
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
                    Text(
                        text = "Tip: Tap or lasso any locked stroke to reveal Unlock. Drag corners to resize or top handle to rotate.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (uiState.hasClipboardStrokes) {
                        StudyToolActionRow(Icons.Rounded.ContentPaste, "Paste Copied Strokes onto Current Page") {
                            onDismiss()
                            onPasteClipboard()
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
                    StepperSlider(
                        label = "Line Weight",
                        valueText = "${"%.1f".format(cfg.strokeSize)}",
                        value = cfg.strokeSize,
                        range = 1f..18f,
                        step = 0.5f,
                        onChange = { v -> onUpdateConfig { it.copy(strokeSize = v) } },
                    )
                }

                EditorPopover.TABLE_SETTINGS -> {
                    PopoverHeader("Insert Table", onDismiss)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Rows", style = MaterialTheme.typography.bodyMedium)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PillIconButton(Icons.Rounded.Remove, "Fewer rows", { onUpdatePendingTable(uiState.pendingTableRows - 1, null, null) }, size = 28.dp, iconSize = 16.dp)
                            Text("${uiState.pendingTableRows}", style = MaterialTheme.typography.titleMedium)
                            PillIconButton(Icons.Rounded.Add, "More rows", { onUpdatePendingTable(uiState.pendingTableRows + 1, null, null) }, size = 28.dp, iconSize = 16.dp)
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Columns", style = MaterialTheme.typography.bodyMedium)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PillIconButton(Icons.Rounded.Remove, "Fewer cols", { onUpdatePendingTable(null, uiState.pendingTableCols - 1, null) }, size = 28.dp, iconSize = 16.dp)
                            Text("${uiState.pendingTableCols}", style = MaterialTheme.typography.titleMedium)
                            PillIconButton(Icons.Rounded.Add, "More cols", { onUpdatePendingTable(null, uiState.pendingTableCols + 1, null) }, size = 28.dp, iconSize = 16.dp)
                        }
                    }
                    PopoverSwitchRow("Highlight Header Row", uiState.pendingTableHeader) { v ->
                        onUpdatePendingTable(null, null, v)
                    }
                    Button(
                        onClick = onInsertTableNow,
                        modifier = Modifier.fillMaxWidth(),
                        shape = CircleShape,
                    ) {
                        Icon(Icons.Rounded.TableChart, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Insert ${uiState.pendingTableRows}×${uiState.pendingTableCols} Table")
                    }
                    Text(
                        text = "Or tap anywhere on the page while Table tool is active.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                EditorPopover.STUDY_TOOLS -> {
                    PopoverHeader("Study & Precision Tools", onDismiss)
                    Text("Interactive Ruler Style", style = MaterialTheme.typography.labelMedium)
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
                    StudyToolActionRow(
                        if (uiState.allTapesRevealed) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        if (uiState.allTapesRevealed) "Hide All Study Tapes" else "Reveal All Study Tapes",
                        onToggleAllTapes,
                    )
                    StudyToolActionRow(Icons.Rounded.ZoomIn, if (uiState.zoomboxVisible) "Close Zoombox" else "Open Zoombox Magnifier", onToggleZoombox)
                    StudyToolActionRow(Icons.Rounded.Highlight, "Laser Mode: ${cfg.laserMode.displayName} (tap to toggle)") {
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
                    PopoverHeader("Paper & Workspace", onDismiss)
                    Text("Scroll Direction", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            CanvasMode.PAGED_VERTICAL to "Vertical",
                            CanvasMode.PAGED_HORIZONTAL to "Horizontal",
                            CanvasMode.INFINITE to "Infinite",
                        ).forEach { (mode, label) ->
                            FilterChip(
                                selected = uiState.document.canvasMode == mode,
                                onClick = { onSetCanvasMode(mode) },
                                label = { Text(label) },
                            )
                        }
                    }
                    PopoverSwitchRow("Dark Mode Auto-Invert", uiState.document.darkModeAutoInvert) {
                        onToggleDarkInvert()
                    }
                    HorizontalDivider()
                    PopoverSwitchRow("Apply Paper Changes to All Pages", applyPaperToAllPages) {
                        applyPaperToAllPages = it
                    }
                    Text("Paper Color", style = MaterialTheme.typography.labelMedium)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        PaperColorPreset.entries.forEach { preset ->
                            ColorSwatchDot(
                                color = Color(preset.argb),
                                selected = uiState.currentPage.backgroundColorArgb == preset.argb,
                                diameter = 26.dp,
                                onClick = { onSetPaperColor(preset.argb, applyPaperToAllPages) },
                            )
                        }
                    }
                    Text("Line Spacing & Orientation", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(28f to "Narrow", 40f to "Medium", 54f to "Wide").forEach { (sp, label) ->
                            FilterChip(
                                selected = kotlin.math.abs(uiState.currentPage.lineSpacing - sp) < 4f,
                                onClick = { onSetLineSpacing(sp, applyPaperToAllPages) },
                                label = { Text(label) },
                            )
                        }
                        PillIconButton(
                            icon = Icons.Rounded.ScreenRotation,
                            contentDescription = "Rotate Page Portrait/Landscape",
                            onClick = onToggleOrientation,
                            size = 34.dp,
                            iconSize = 18.dp,
                        )
                    }
                    Text("Paper Template (16)", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PaperTemplate.entries.forEach { template ->
                            FilterChip(
                                selected = uiState.currentPage.paperTemplate == template,
                                onClick = { onSetTemplate(template, applyPaperToAllPages) },
                                label = { Text(template.displayName) },
                            )
                        }
                    }
                }

                EditorPopover.EXPORT_MENU -> {
                    PopoverHeader("Export & Compatibility", onDismiss)
                    StudyToolActionRow(Icons.Rounded.PictureAsPdf, "Export as Vector PDF") {
                        onDismiss()
                        onExportPdf()
                    }
                    StudyToolActionRow(Icons.Rounded.SaveAlt, "Export as Saber .sbn2 (BSON v19)") {
                        onDismiss()
                        onExportSbn2()
                    }
                    StudyToolActionRow(Icons.Rounded.Image, "Export Current Page as PNG") {
                        onDismiss()
                        onExportPng()
                    }
                }

                EditorPopover.STYLUS_SETTINGS -> StylusAndFingerPopoverContent(
                    uiState = uiState,
                    onDismiss = onDismiss,
                    onSetOneFingerMode = onSetOneFingerMode,
                    onUpdateConfig = onUpdateConfig,
                    onToggleTwoFingerUndo = onToggleTwoFingerUndo,
                )

                EditorPopover.MORE_MENU -> MoreMenuPopoverContent(
                    uiState = uiState,
                    onDismiss = onDismiss,
                    onOpenExport = { onOpenPopover(EditorPopover.EXPORT_MENU) },
                    onRename = onRenameNote,
                    onToggleFavorite = onToggleFavorite,
                    onToggleBookmark = onToggleBookmark,
                    onToggleReadOnly = onToggleReadOnly,
                    onOpenGoToPage = onOpenGoToPage,
                    onOpenPaperSettings = { onOpenPopover(EditorPopover.PAGE_SETTINGS) },
                    onOpenStylusSettings = { onOpenPopover(EditorPopover.STYLUS_SETTINGS) },
                    onOpenCustomizeToolbar = { onOpenPopover(EditorPopover.CUSTOMIZE_TOOLBAR) },
                    onClearCurrentPage = onClearCurrentPage,
                )

                EditorPopover.INSERT_MENU -> InsertMenuPopoverContent(
                    selectedPosition = uiState.insertPagePosition,
                    onSelectPosition = onSelectInsertPosition,
                    onInsertNewPage = onInsertNewPage,
                    onInsertImage = onInsertImage,
                    onOpenExport = { onOpenPopover(EditorPopover.EXPORT_MENU) },
                    onDismiss = onDismiss,
                )

                EditorPopover.QUICK_SWITCHER -> QuickSwitcherPopoverContent(
                    uiState = uiState,
                    onSelectNote = onSelectNote,
                    onCloseTab = onCloseTab,
                    onDismiss = onDismiss,
                )

                EditorPopover.CUSTOMIZE_TOOLBAR -> CustomizeToolbarPopoverContent(
                    uiState = uiState,
                    onSetDock = onSetDock,
                    onToggleToolVisible = onToggleToolVisible,
                    onDismiss = onDismiss,
                )

                EditorPopover.NONE -> Unit
            }
        }
    }
}

/**
 * Floating contextual action bar displayed whenever strokes are selected with Lasso —
 * with dedicated 1-tap Unlock mode for locked items, scale +/-, rotate, copy, duplicate, straighten & delete!
 */
@Composable
fun FloatingSelectionPill(
    selectedCount: Int,
    isLocked: Boolean,
    onRecolor: (Long) -> Unit,
    onStraighten: () -> Unit,
    onScaleDown: () -> Unit,
    onScaleUp: () -> Unit,
    onRotateLeft: () -> Unit,
    onRotateRight: () -> Unit,
    onCopy: () -> Unit,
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
                if (isLocked) {
                    Text(
                        text = "$selectedCount locked",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color(0xFFFF9200),
                        modifier = Modifier.padding(horizontal = 6.dp),
                    )
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(onClick = onToggleLock),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(Icons.Rounded.LockOpen, "Unlock", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                            Text("Unlock", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    PillIconButton(Icons.Rounded.ContentCopy, "Copy", onCopy, size = 32.dp, iconSize = 17.dp)
                    PillIconButton(Icons.Rounded.Close, "Done", onClear, size = 32.dp, iconSize = 17.dp)
                } else {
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
                    PillIconButton(Icons.Rounded.FormatAlignJustify, "Straighten Handwriting", onStraighten, size = 32.dp, iconSize = 17.dp)
                    PillIconButton(Icons.Rounded.ZoomOut, "Scale Smaller", onScaleDown, size = 32.dp, iconSize = 17.dp)
                    PillIconButton(Icons.Rounded.ZoomIn, "Scale Larger", onScaleUp, size = 32.dp, iconSize = 17.dp)
                    PillIconButton(Icons.AutoMirrored.Rounded.RotateLeft, "Rotate -15°", onRotateLeft, size = 32.dp, iconSize = 17.dp)
                    PillIconButton(Icons.AutoMirrored.Rounded.RotateRight, "Rotate +15°", onRotateRight, size = 32.dp, iconSize = 17.dp)
                    PillIconButton(Icons.Rounded.ContentCopy, "Copy / Duplicate", onDuplicate, size = 32.dp, iconSize = 17.dp)
                    PillIconButton(Icons.Rounded.Lock, "Lock Selection", onToggleLock, size = 32.dp, iconSize = 17.dp)
                    PillIconButton(Icons.Rounded.Delete, "Delete", onDelete, tint = MaterialTheme.colorScheme.error, size = 32.dp, iconSize = 17.dp)
                    PillIconButton(Icons.Rounded.Close, "Done", onClear, size = 32.dp, iconSize = 17.dp)
                }
            }
        }
    }
}

@Composable
private fun DottedLiveStrokePreview(color: Color, strokeWidth: Float, lineStyle: LineStyle) {
    val dotTint = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp),
        shape = RoundedCornerShape(SaberRadius.Md),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp)) {
            // Subtle stationery dot grid backdrop (Notewise Screenshot #9)
            val step = 14.dp.toPx()
            var y = step * 0.5f
            while (y < size.height) {
                var x = step * 0.5f
                while (x < size.width) {
                    drawCircle(dotTint, radius = 1.2f, center = Offset(x, y))
                    x += step
                }
                y += step
            }
            val path = Path()
            val steps = 40
            for (i in 0..steps) {
                val t = i.toFloat() / steps
                val x = size.width * (0.12f + t * 0.76f)
                val yPos = size.height * 0.5f - sin(t * 2.0 * PI).toFloat() * (size.height * 0.34f)
                if (i == 0) path.moveTo(x, yPos) else path.lineTo(x, yPos)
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
private fun DottedEraserRadiusPreview(radiusPx: Float) {
    val dotTint = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
    val accent = MaterialTheme.colorScheme.primary
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp),
        shape = RoundedCornerShape(SaberRadius.Md),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val step = 14.dp.toPx()
            var y = step * 0.5f
            while (y < size.height) {
                var x = step * 0.5f
                while (x < size.width) {
                    drawCircle(dotTint, radius = 1.2f, center = Offset(x, y))
                    x += step
                }
                y += step
            }
            val r = (radiusPx * 0.45f).coerceIn(7f, size.height * 0.38f)
            drawCircle(color = Color.White, radius = r, center = center)
            drawCircle(color = accent, radius = r, center = center, style = Stroke(width = 2.4.dp.toPx()))
        }
    }
}

@Composable
private fun StepperSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    step: Float,
    onChange: (Float) -> Unit,
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Text(
                    text = valueText,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp),
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            PillIconButton(
                icon = Icons.Rounded.Remove,
                contentDescription = "Decrease $label",
                onClick = { onChange((value - step).coerceIn(range.start, range.endInclusive)) },
                size = 26.dp,
                iconSize = 15.dp,
            )
            Slider(
                value = value.coerceIn(range.start, range.endInclusive),
                onValueChange = onChange,
                valueRange = range,
                modifier = Modifier.weight(1f).height(34.dp),
            )
            PillIconButton(
                icon = Icons.Rounded.Add,
                contentDescription = "Increase $label",
                onClick = { onChange((value + step).coerceIn(range.start, range.endInclusive)) },
                size = 26.dp,
                iconSize = 15.dp,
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
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun StudyToolActionRow(
    icon: ImageVector,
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
