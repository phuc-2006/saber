package com.saber.android.feature.editor

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.NoteAdd
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Gesture
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.PanTool
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.saber.android.core.designsystem.FloatingPillSurface
import com.saber.android.core.designsystem.PillIconButton
import com.saber.android.core.designsystem.SaberMotion
import com.saber.android.core.designsystem.SaberRadius
import com.saber.android.core.model.InsertPagePosition
import com.saber.android.core.model.OneFingerMode
import com.saber.android.core.model.StylusButtonAction
import com.saber.android.core.model.StylusHoldAction
import com.saber.android.core.model.StylusTailAction
import com.saber.android.core.model.ToolConfiguration
import com.saber.android.core.model.ToolType
import com.saber.android.core.model.ToolboxDockPosition

/**
 * Notewise-style "Stylus & Finger" settings panel:
 * - Section 1: Stylus Latency, Primary/Secondary button actions, Hold-button action, Tail eraser action
 * - Section 2: One-Finger Behavior Radio Group (Scroll & Pan / Draw / Ignore)
 * - Section 3: Auto-detect Stylus, Palm Rejection, Hover Cursor, 2-Finger Undo / 3-Finger Redo
 */
@Composable
fun StylusAndFingerPopoverContent(
    uiState: EditorUiState,
    onDismiss: () -> Unit,
    onSetOneFingerMode: (OneFingerMode) -> Unit,
    onUpdateConfig: ((ToolConfiguration) -> ToolConfiguration) -> Unit,
    onToggleTwoFingerUndo: () -> Unit,
) {
    val cfg = uiState.toolConfig
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text("Stylus & Finger", style = MaterialTheme.typography.titleMedium)
        PillIconButton(Icons.Rounded.Close, "Close", onDismiss, size = 28.dp, iconSize = 16.dp)
    }

    // Section 1: One Finger Mode (Radio Group matching Notewise Screenshot #3!)
    SectionCard(icon = Icons.Rounded.TouchApp, title = "One Finger") {
        OneFingerMode.entries.forEach { mode ->
            val selected = cfg.oneFingerMode == mode
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(SaberRadius.Sm))
                    .clickable { onSetOneFingerMode(mode) }
                    .padding(vertical = 4.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                RadioButton(
                    selected = selected,
                    onClick = { onSetOneFingerMode(mode) },
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = mode.displayName,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = mode.subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    // Section 2: Stylus Hardware & Latency (matching Notewise Screenshot #3!)
    SectionCard(icon = Icons.Rounded.Draw, title = "Stylus") {
        CompactSwitchRow("Low-Latency Ink (4ms)", cfg.fastLatencyMode) { v ->
            onUpdateConfig { it.copy(fastLatencyMode = v) }
        }
        EnumCycleRow(
            label = "Primary Button",
            valueText = cfg.stylusPrimaryAction.displayName,
            onClick = {
                val entries = StylusButtonAction.entries
                val next = entries[(entries.indexOf(cfg.stylusPrimaryAction) + 1) % entries.size]
                onUpdateConfig { it.copy(stylusPrimaryAction = next) }
            },
        )
        EnumCycleRow(
            label = "Secondary Button",
            valueText = cfg.stylusSecondaryAction.displayName,
            onClick = {
                val entries = StylusButtonAction.entries
                val next = entries[(entries.indexOf(cfg.stylusSecondaryAction) + 1) % entries.size]
                onUpdateConfig { it.copy(stylusSecondaryAction = next) }
            },
        )
        EnumCycleRow(
            label = "Hold Primary Button",
            valueText = cfg.stylusHoldAction.displayName,
            onClick = {
                val entries = StylusHoldAction.entries
                val next = entries[(entries.indexOf(cfg.stylusHoldAction) + 1) % entries.size]
                onUpdateConfig { it.copy(stylusHoldAction = next) }
            },
        )
        EnumCycleRow(
            label = "Stylus Tail Eraser",
            valueText = cfg.stylusTailAction.displayName,
            onClick = {
                val entries = StylusTailAction.entries
                val next = entries[(entries.indexOf(cfg.stylusTailAction) + 1) % entries.size]
                onUpdateConfig { it.copy(stylusTailAction = next) }
            },
        )
    }

    // Section 3: Palm Rejection & Touch Gestures
    SectionCard(icon = Icons.Rounded.Gesture, title = "Palm Rejection & Gestures") {
        CompactSwitchRow("Palm Rejection", cfg.palmRejectionEnabled) { v ->
            onUpdateConfig { it.copy(palmRejectionEnabled = v) }
        }
        CompactSwitchRow("Auto-Detect Stylus", cfg.autoDetectStylus) { v ->
            onUpdateConfig { it.copy(autoDetectStylus = v) }
        }
        CompactSwitchRow("Stylus Hover Cursor", cfg.stylusHoverCursorEnabled) { v ->
            onUpdateConfig { it.copy(stylusHoverCursorEnabled = v) }
        }
        CompactSwitchRow("2-Finger Undo / 3-Finger Redo", uiState.twoFingerUndoEnabled) {
            onToggleTwoFingerUndo()
        }
    }
}

/**
 * Notewise-style rich `•••` More Actions Menu (Screenshot #2):
 * Miniature header + 3 quick action tiles (Export, Rename, Favorite) + Workspace Settings rows.
 */
@Composable
fun MoreMenuPopoverContent(
    uiState: EditorUiState,
    onDismiss: () -> Unit,
    onOpenExport: () -> Unit,
    onRename: () -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleBookmark: () -> Unit,
    onToggleReadOnly: () -> Unit,
    onOpenGoToPage: () -> Unit,
    onOpenPaperSettings: () -> Unit,
    onOpenStylusSettings: () -> Unit,
    onOpenCustomizeToolbar: () -> Unit,
    onClearCurrentPage: () -> Unit,
) {
    // Note header card with miniature page preview
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .width(38.dp)
                .aspectRatio(0.72f)
                .clip(RoundedCornerShape(6.dp))
                .background(Color(uiState.currentPage.backgroundColorArgb)),
        ) {
            RealPageMiniatureCanvas(page = uiState.currentPage, modifier = Modifier.fillMaxSize())
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = uiState.document.title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${uiState.document.pages.size} pages • Page ${uiState.currentPageIndex + 1}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        PillIconButton(Icons.Rounded.Close, "Close", onDismiss, size = 28.dp, iconSize = 16.dp)
    }

    // 3 Quick Icon Action Tiles (Export / Rename / Favorite)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        QuickActionTile(
            icon = Icons.Rounded.IosShare,
            label = "Export",
            onClick = onOpenExport,
            modifier = Modifier.weight(1f),
        )
        QuickActionTile(
            icon = Icons.Rounded.DriveFileRenameOutline,
            label = "Rename",
            onClick = {
                onDismiss()
                onRename()
            },
            modifier = Modifier.weight(1f),
        )
        QuickActionTile(
            icon = if (uiState.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarOutline,
            label = "Favorite",
            active = uiState.isFavorite,
            onClick = onToggleFavorite,
            modifier = Modifier.weight(1f),
        )
    }

    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

    MoreActionRow(
        icon = if (uiState.currentPage.isBookmarked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
        label = if (uiState.currentPage.isBookmarked) "Remove Page Bookmark" else "Bookmark Current Page",
        onClick = {
            onToggleBookmark()
            onDismiss()
        },
    )
    MoreActionRow(
        icon = if (uiState.isReadOnly) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
        label = if (uiState.isReadOnly) "Unlock Note (Exit Read-Only)" else "Lock Note (Read-Only)",
        onClick = onToggleReadOnly,
    )
    MoreActionRow(
        icon = Icons.Rounded.SwapHoriz,
        label = "Go to Page…",
        onClick = {
            onDismiss()
            onOpenGoToPage()
        },
    )
    MoreActionRow(
        icon = Icons.Rounded.GridOn,
        label = "Paper Template & Layout",
        onClick = onOpenPaperSettings,
    )
    MoreActionRow(
        icon = Icons.Rounded.Draw,
        label = "Stylus & Finger",
        trailingText = uiState.toolConfig.oneFingerMode.displayName,
        onClick = onOpenStylusSettings,
    )
    MoreActionRow(
        icon = Icons.Rounded.Tune,
        label = "Customize Toolbar",
        onClick = onOpenCustomizeToolbar,
    )

    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

    MoreActionRow(
        icon = Icons.Rounded.DeleteSweep,
        label = "Clear Current Page",
        tint = MaterialTheme.colorScheme.error,
        onClick = onClearCurrentPage,
    )
}

/**
 * Notewise-style `+` Insert Page & Media Menu (Screenshot #5) with 4 page placement targets.
 */
@Composable
fun InsertMenuPopoverContent(
    selectedPosition: InsertPagePosition,
    onSelectPosition: (InsertPagePosition) -> Unit,
    onInsertNewPage: () -> Unit,
    onInsertImage: () -> Unit,
    onOpenExport: () -> Unit,
    onDismiss: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text("Insert Page & Media", style = MaterialTheme.typography.titleMedium)
        PillIconButton(Icons.Rounded.Close, "Close", onDismiss, size = 28.dp, iconSize = 16.dp)
    }

    MoreActionRow(Icons.AutoMirrored.Rounded.NoteAdd, "New Page", onClick = onInsertNewPage)
    MoreActionRow(Icons.Rounded.Image, "Insert Image", onClick = {
        onDismiss()
        onInsertImage()
    })
    MoreActionRow(Icons.Rounded.IosShare, "Export PDF / .sbn2", onClick = onOpenExport)

    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Text(
        text = "Insert Position",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    InsertPagePosition.entries.forEach { pos ->
        val selected = pos == selectedPosition
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(SaberRadius.Sm))
                .clickable { onSelectPosition(pos) }
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = pos.displayName,
                style = MaterialTheme.typography.bodyMedium,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
            if (selected) {
                Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
            }
        }
    }
}

/**
 * Notewise-style Quick Switcher (`Chuyển nhanh`, Screenshot #6): jump across open tabs & recent notes in 1 tap.
 */
@Composable
fun QuickSwitcherPopoverContent(
    uiState: EditorUiState,
    onSelectNote: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text("Quick Switch", style = MaterialTheme.typography.titleMedium)
        PillIconButton(Icons.Rounded.Close, "Close", onDismiss, size = 28.dp, iconSize = 16.dp)
    }

    if (uiState.openTabs.isNotEmpty()) {
        Text("Open Notes", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        uiState.openTabs.forEach { tab ->
            val active = tab.noteId == uiState.document.id
            Surface(
                shape = RoundedCornerShape(SaberRadius.Sm),
                color = if (active) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f) else Color.Transparent,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(SaberRadius.Sm))
                    .clickable {
                        if (!active) onSelectNote(tab.noteId)
                        onDismiss()
                    },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        Icons.Rounded.Description,
                        null,
                        tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = tab.title,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (uiState.openTabs.size > 1) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = "Close tab",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .size(16.dp)
                                .clip(CircleShape)
                                .clickable { onCloseTab(tab.noteId) },
                        )
                    }
                }
            }
        }
    }

    val otherRecent = uiState.recentNotes.filter { note -> uiState.openTabs.none { it.noteId == note.id } }
    if (otherRecent.isNotEmpty()) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Text("Recent", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        otherRecent.take(6).forEach { note ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(SaberRadius.Sm))
                    .clickable {
                        onSelectNote(note.id)
                        onDismiss()
                    }
                    .padding(horizontal = 8.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Rounded.Description, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(note.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${note.pageCount} pages", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/**
 * Notewise-style Customize Toolbar Panel (Screenshot #1): Dock position + show/hide individual tools.
 */
@Composable
fun CustomizeToolbarPopoverContent(
    uiState: EditorUiState,
    onSetDock: (ToolboxDockPosition) -> Unit,
    onToggleToolVisible: (ToolType) -> Unit,
    onDismiss: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text("Customize Toolbar", style = MaterialTheme.typography.titleMedium)
        PillIconButton(Icons.Rounded.Close, "Close", onDismiss, size = 28.dp, iconSize = 16.dp)
    }

    Text("Toolbox Position", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(ToolboxDockPosition.TOP to "Top", ToolboxDockPosition.BOTTOM to "Bottom").forEach { (pos, label) ->
            FilterChip(
                selected = uiState.dockPosition == pos,
                onClick = { onSetDock(pos) },
                label = { Text(label) },
            )
        }
    }

    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Text("Show / Hide Tools", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

    val customizableTools = listOf(
        ToolType.PENCIL to "Creative Brush",
        ToolType.HIGHLIGHTER to "Highlighter",
        ToolType.STUDY_TAPE to "Study Tape",
        ToolType.LASSO to "Lasso Select",
        ToolType.SHAPES to "Shapes",
        ToolType.IMAGE to "Insert Image",
        ToolType.TEXT_BOX to "Text Box",
        ToolType.STICKY_NOTE to "Sticky Note",
        ToolType.TABLE to "Table",
        ToolType.INSERT_SPACE to "Insert Space",
        ToolType.ZOOMBOX to "Zoombox",
        ToolType.RULER to "Ruler",
        ToolType.LASER_POINTER to "Laser Pointer",
        ToolType.HAND_PAN to "Hand / Scroll",
    )

    customizableTools.forEach { (tool, label) ->
        val isVisible = tool !in uiState.toolConfig.hiddenTools
        Surface(
            shape = RoundedCornerShape(SaberRadius.Sm),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(SaberRadius.Sm))
                .clickable { onToggleToolVisible(tool) },
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isVisible) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Icon(
                    imageVector = if (isVisible) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                    contentDescription = if (isVisible) "Hide $label" else "Show $label",
                    tint = if (isVisible) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

/**
 * Notewise-style Collapsible Left Document Sidebar (Screenshot #8):
 * Shows Note Title (tap to rename), Favorite toggle, Page Count & real vertical page miniatures!
 */
@Composable
fun NoteLeftSidebarPanel(
    visible: Boolean,
    uiState: EditorUiState,
    onClose: () -> Unit,
    onRename: () -> Unit,
    onToggleFavorite: () -> Unit,
    onSelectPage: (Int) -> Unit,
    onAddPage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + slideInHorizontally(SaberMotion.standardSpring()) { -it },
        exit = fadeOut() + slideOutHorizontally { -it },
        modifier = modifier,
    ) {
        Surface(
            modifier = Modifier
                .fillMaxHeight()
                .widthIn(min = 220.dp, max = 264.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
            tonalElevation = 6.dp,
            shadowElevation = 12.dp,
            shape = RoundedCornerShape(topEnd = 22.dp, bottomEnd = 22.dp),
            border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = uiState.document.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(onClick = onRename),
                    )
                    PillIconButton(Icons.Rounded.Close, "Close Sidebar", onClose, size = 28.dp, iconSize = 16.dp)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "${uiState.document.pages.size} pages",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        PillIconButton(
                            icon = if (uiState.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                            contentDescription = "Favorite",
                            selected = uiState.isFavorite,
                            onClick = onToggleFavorite,
                            size = 30.dp,
                            iconSize = 16.dp,
                        )
                        PillIconButton(
                            icon = Icons.Rounded.Add,
                            contentDescription = "Add Page",
                            onClick = onAddPage,
                            size = 30.dp,
                            iconSize = 16.dp,
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                    items(uiState.document.pages, key = { it.index }) { page ->
                        val isCurrent = page.index == uiState.currentPageIndex
                        Surface(
                            shape = RoundedCornerShape(SaberRadius.Md),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(
                                width = if (isCurrent) 2.dp else 1.dp,
                                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(SaberRadius.Md))
                                .clickable { onSelectPage(page.index) },
                        ) {
                            Column(
                                modifier = Modifier.padding(8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio((page.width / page.height).coerceIn(0.65f, 1.5f))
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color(page.backgroundColorArgb)),
                                ) {
                                    RealPageMiniatureCanvas(page = page, modifier = Modifier.fillMaxSize())
                                }
                                Text(
                                    text = "Page ${page.index + 1}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun GoToPageDialog(
    currentPageNumber: Int,
    totalPages: Int,
    onDismiss: () -> Unit,
    onGoToPage: (Int) -> Unit,
) {
    var input by remember { mutableStateOf(currentPageNumber.toString()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Go to Page") },
        text = {
            OutlinedTextField(
                value = input,
                onValueChange = { s -> input = s.filter { it.isDigit() } },
                label = { Text("Page number (1–$totalPages)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            Button(
                onClick = {
                    val num = input.toIntOrNull()?.coerceIn(1, totalPages) ?: currentPageNumber
                    onGoToPage(num - 1)
                    onDismiss()
                },
            ) { Text("Go") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun SectionCard(
    icon: ImageVector,
    title: String,
    content: @Composable () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(SaberRadius.Md),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(bottom = 2.dp),
            ) {
                Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
            }
            content()
        }
    }
}

@Composable
private fun CompactSwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun EnumCycleRow(label: String, valueText: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(SaberRadius.Sm))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
        ) {
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun QuickActionTile(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
) {
    Surface(
        shape = RoundedCornerShape(SaberRadius.Md),
        color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier
            .clip(RoundedCornerShape(SaberRadius.Md))
            .clickable(onClick = onClick),
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun MoreActionRow(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    trailingText: String? = null,
    tint: Color = MaterialTheme.colorScheme.onSurface,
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
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(19.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, color = tint, modifier = Modifier.weight(1f))
        if (trailingText != null) {
            Text(trailingText, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        }
    }
}
