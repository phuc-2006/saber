package com.saber.android.feature.editor

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.KeyboardReturn
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.saber.android.core.designsystem.FloatingPillSurface
import com.saber.android.core.designsystem.PillIconButton
import com.saber.android.core.designsystem.SaberPalette
import com.saber.android.core.designsystem.SaberRadius
import com.saber.android.core.model.CanvasMode
import com.saber.android.core.model.FloatingTextBox
import com.saber.android.core.model.InkStroke
import com.saber.android.core.model.NotePage
import com.saber.android.core.model.NoteTable
import com.saber.android.core.model.PageImageItem
import com.saber.android.core.model.PaperTemplate
import com.saber.android.core.model.RectBounds
import com.saber.android.core.model.StrokePoint
import com.saber.android.core.model.ToolConfiguration
import com.saber.android.core.model.ToolType
import com.saber.android.engine.ink.MultiPageLayout
import com.saber.android.engine.ink.PaperBackgroundRenderer
import com.saber.android.engine.ink.RulerState
import com.saber.android.engine.ink.StrokeOptimizer
import java.util.UUID
import kotlin.math.roundToInt

/**
 * Compact, NON-BLOCKING floating angle + mode + close badge for the Interactive Ruler.
 * The ruler itself and all body-only drag/rotate + pen edge-snapping live directly inside
 * [LowLatencyInkCanvasView] so drawing with stylus or finger along the ruler NEVER gets blocked!
 */
@Composable
fun RulerFloatingBadge(
    rulerState: RulerState,
    viewportScale: Float,
    viewportOffsetX: Float,
    viewportOffsetY: Float,
    onCycleMode: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!rulerState.visible) return

    val density = LocalDensity.current.density
    val screenCenterX = viewportOffsetX + rulerState.centerX * viewportScale
    val screenCenterY = viewportOffsetY + rulerState.centerY * viewportScale
    val rulerClearancePx = rulerState.thickness * 0.5f * viewportScale + 44f * density
    val normalizedAngle = ((rulerState.angleDegrees % 360f) + 360f) % 360f

    FloatingPillSurface(
        modifier = modifier
            .offset {
                IntOffset(
                    x = (screenCenterX - 58f * density).roundToInt(),
                    y = (screenCenterY - rulerClearancePx).roundToInt().coerceAtLeast((116f * density).roundToInt()),
                )
            },
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            PillIconButton(
                icon = Icons.Rounded.Straighten,
                contentDescription = "Switch Ruler Style",
                onClick = onCycleMode,
                size = 24.dp,
                iconSize = 14.dp,
            )
            Text(
                text = "${"%.1f".format(normalizedAngle)}°",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            PillIconButton(
                icon = Icons.Rounded.Close,
                contentDescription = "Hide Ruler",
                onClick = onClose,
                size = 24.dp,
                iconSize = 14.dp,
            )
        }
    }
}

/**
 * Interactive Multi-Page Tables Overlay:
 * - When TABLE / TEXT_BOX / LASSO tool is active (or table is selected): enables cell typing,
 *   smooth drag move (via rememberUpdatedState!), resize grip, +Row/-Row/+Col/-Col, Lock/Unlock & Delete.
 * - When Pen/Highlighter/Eraser is active: renders clean non-blocking cell text while passing all
 *   drawing touches through to [LowLatencyInkCanvasView] so users can handwrite directly inside cells!
 */
@Composable
fun FloatingTablesOverlay(
    pages: List<NotePage>,
    canvasMode: CanvasMode,
    activeTool: ToolType,
    selectedTableId: String?,
    viewportScale: Float,
    viewportOffsetX: Float,
    viewportOffsetY: Float,
    isDarkTheme: Boolean,
    onSelectTable: (String?) -> Unit,
    onUpdateTable: (NoteTable) -> Unit,
    onDeleteTable: (Int, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val layout = remember(pages, canvasMode) { MultiPageLayout(pages, canvasMode) }
    val latestScale by rememberUpdatedState(viewportScale)
    val allowInteractiveEdit = activeTool == ToolType.TABLE ||
        activeTool == ToolType.TEXT_BOX ||
        activeTool == ToolType.LASSO

    Box(modifier = modifier.fillMaxSize()) {
        for (page in pages) {
            if (page.tables.isEmpty()) continue
            val origin = layout.placementOf(page.index).bounds
            for (table in page.tables) {
                val latestTable by rememberUpdatedState(table)
                val isSelected = selectedTableId == table.id && allowInteractiveEdit
                val sx = viewportOffsetX + (origin.left + table.x) * viewportScale
                val sy = viewportOffsetY + (origin.top + table.y) * viewportScale
                val swDp = with(density) { (table.width * viewportScale).coerceAtLeast(120f).toDp() }
                val shDp = with(density) { (table.height * viewportScale).coerceAtLeast(64f).toDp() }
                val textColor = if (isDarkTheme) Color(0xFFEAEBF2) else Color(0xFF1B1B1F)
                val cellFontSp = (14f * viewportScale.coerceIn(0.65f, 1.35f)).coerceIn(9f, 20f)

                Box(
                    modifier = Modifier
                        .offset { IntOffset(sx.roundToInt(), sy.roundToInt()) }
                        .size(width = swDp, height = shDp),
                ) {
                    // Interactive cell grid (only intercepts taps when in table/text/lasso edit mode)
                    Column(modifier = Modifier.fillMaxSize()) {
                        for (r in 0 until table.rows) {
                            Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                for (c in 0 until table.cols) {
                                    val cellText = table.cells.getOrNull(r)?.getOrNull(c).orEmpty()
                                    val isHeader = r == 0 && table.headerEnabled
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
                                            .padding(horizontal = 6.dp, vertical = 3.dp),
                                        contentAlignment = Alignment.CenterStart,
                                    ) {
                                        if (allowInteractiveEdit && !table.isLocked) {
                                            BasicTextField(
                                                value = cellText,
                                                onValueChange = { next ->
                                                    onSelectTable(latestTable.id)
                                                    onUpdateTable(latestTable.withCell(r, c, next))
                                                },
                                                textStyle = TextStyle(
                                                    color = textColor,
                                                    fontSize = cellFontSp.sp,
                                                    fontWeight = if (isHeader) FontWeight.SemiBold else FontWeight.Normal,
                                                ),
                                                modifier = Modifier.fillMaxWidth(),
                                            )
                                        } else if (cellText.isNotEmpty()) {
                                            Text(
                                                text = cellText,
                                                color = textColor,
                                                fontSize = cellFontSp.sp,
                                                fontWeight = if (isHeader) FontWeight.SemiBold else FontWeight.Normal,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Table manipulation chrome (visible in Table / Text / Lasso mode)
                    if (allowInteractiveEdit) {
                        FloatingPillSurface(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .offset(y = (-34).dp),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                            elevation = 4.dp,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DragIndicator,
                                    contentDescription = "Move Table",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .size(20.dp)
                                        .pointerInput(table.id) {
                                            detectDragGestures { change, drag ->
                                                if (latestTable.isLocked) return@detectDragGestures
                                                change.consume()
                                                onSelectTable(latestTable.id)
                                                onUpdateTable(
                                                    latestTable.copy(
                                                        x = (latestTable.x + drag.x / latestScale).coerceAtLeast(16f),
                                                        y = (latestTable.y + drag.y / latestScale).coerceAtLeast(16f),
                                                    ),
                                                )
                                            }
                                        },
                                )
                                if (!table.isLocked) {
                                    Text("R", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    PillIconButton(Icons.Rounded.Add, "Add Row", { onUpdateTable(latestTable.addRow()) }, size = 22.dp, iconSize = 13.dp)
                                    PillIconButton(Icons.Rounded.Remove, "Remove Row", { onUpdateTable(latestTable.removeRow()) }, size = 22.dp, iconSize = 13.dp)
                                    Text("C", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    PillIconButton(Icons.Rounded.Add, "Add Column", { onUpdateTable(latestTable.addColumn()) }, size = 22.dp, iconSize = 13.dp)
                                    PillIconButton(Icons.Rounded.Remove, "Remove Column", { onUpdateTable(latestTable.removeColumn()) }, size = 22.dp, iconSize = 13.dp)
                                }
                                PillIconButton(
                                    icon = if (table.isLocked) Icons.Rounded.LockOpen else Icons.Rounded.Lock,
                                    contentDescription = if (table.isLocked) "Unlock Table" else "Lock Table",
                                    selected = table.isLocked,
                                    onClick = { onUpdateTable(latestTable.copy(isLocked = !latestTable.isLocked)) },
                                    size = 22.dp,
                                    iconSize = 13.dp,
                                )
                                if (!table.isLocked) {
                                    PillIconButton(
                                        icon = Icons.Rounded.Delete,
                                        contentDescription = "Delete Table",
                                        tint = MaterialTheme.colorScheme.error,
                                        onClick = { onDeleteTable(latestTable.pageIndex, latestTable.id) },
                                        size = 22.dp,
                                        iconSize = 13.dp,
                                    )
                                }
                            }
                        }

                        // Bottom-right resize handle
                        if (!table.isLocked) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .offset(x = 8.dp, y = 8.dp)
                                    .size(20.dp)
                                    .pointerInput(table.id) {
                                        detectDragGestures { change, drag ->
                                            change.consume()
                                            onUpdateTable(
                                                latestTable.copy(
                                                    width = (latestTable.width + drag.x / latestScale).coerceIn(180f, 940f),
                                                    height = (latestTable.height + drag.y / latestScale).coerceIn(90f, 900f),
                                                ),
                                            )
                                        }
                                    },
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.OpenInFull,
                                    contentDescription = "Resize Table",
                                    tint = Color.White,
                                    modifier = Modifier.padding(3.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Multi-page Floating Text Boxes & Pastel Sticky Notes overlay with fixed smooth drag/resize
 * (uses rememberUpdatedState to prevent stale jump bugs!), pastel color cycling & Lock/Unlock.
 */
@Composable
fun FloatingTextBoxesOverlay(
    pages: List<NotePage>,
    canvasMode: CanvasMode,
    viewportScale: Float,
    viewportOffsetX: Float,
    viewportOffsetY: Float,
    isDarkTheme: Boolean = false,
    onUpdateBox: (FloatingTextBox) -> Unit,
    onDeleteBox: (Int, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val layout = remember(pages, canvasMode) { MultiPageLayout(pages, canvasMode) }
    val latestScale by rememberUpdatedState(viewportScale)
    val stickyPastels = remember {
        listOf(0xFFFFF3B0L, 0xFFD4F1FFL, 0xFFE2F7B0L, 0xFFFFD6E6L, 0xFFE4E2FFL, 0xFFFFD4BCL)
    }

    Box(modifier = modifier.fillMaxSize()) {
        for (page in pages) {
            if (page.textBoxes.isEmpty()) continue
            val origin = layout.placementOf(page.index).bounds
            for (box in page.textBoxes) {
                val latestBox by rememberUpdatedState(box)
                val sx = viewportOffsetX + (origin.left + box.x) * viewportScale
                val sy = viewportOffsetY + (origin.top + box.y) * viewportScale
                val swPx = box.width * viewportScale
                val shPx = box.height * viewportScale
                val boxWidthDp = with(density) { swPx.toDp() }.coerceIn(148.dp, 480.dp)
                val boxHeightDp = with(density) { shPx.toDp() }.coerceIn(96.dp, 360.dp)

                val bg = if (box.isStickyNote) {
                    resolveStickyBackground(box.backgroundColorArgb, isDarkTheme)
                } else {
                    MaterialTheme.colorScheme.surface.copy(alpha = 0.86f)
                }
                val textColor = if (isDarkTheme) Color(0xFFEAEBF2) else Color(box.textColorArgb)
                val adaptiveFontSp = (box.fontSizeSp * viewportScale.coerceIn(0.82f, 1.15f)).coerceIn(12f, 20f)

                Surface(
                    modifier = Modifier
                        .offset { IntOffset(sx.roundToInt(), sy.roundToInt()) }
                        .size(width = boxWidthDp, height = boxHeightDp),
                    shape = RoundedCornerShape(if (box.isStickyNote) 14.dp else 10.dp),
                    color = bg,
                    border = BorderStroke(
                        width = 1.dp,
                        color = if (box.isLocked) {
                            Color(0xFFFF9200)
                        } else if (box.isStickyNote) {
                            if (isDarkTheme) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.08f)
                        } else {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                        },
                    ),
                    shadowElevation = if (box.isStickyNote) 6.dp else 2.dp,
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        Column(modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 6.dp)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .pointerInput(box.id) {
                                        detectDragGestures { change, dragAmount ->
                                            if (latestBox.isLocked) return@detectDragGestures
                                            change.consume()
                                            onUpdateBox(
                                                latestBox.copy(
                                                    x = (latestBox.x + dragAmount.x / latestScale).coerceAtLeast(8f),
                                                    y = (latestBox.y + dragAmount.y / latestScale).coerceAtLeast(8f),
                                                ),
                                            )
                                        }
                                    },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DragIndicator,
                                    contentDescription = "Move",
                                    tint = textColor.copy(alpha = 0.45f),
                                    modifier = Modifier.size(16.dp),
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    if (box.isStickyNote && !box.isLocked) {
                                        Icon(
                                            imageVector = Icons.Rounded.Palette,
                                            contentDescription = "Change Sticky Color",
                                            tint = textColor.copy(alpha = 0.55f),
                                            modifier = Modifier
                                                .size(15.dp)
                                                .clickable {
                                                    val idx = stickyPastels.indexOf(latestBox.backgroundColorArgb)
                                                    val nextColor = stickyPastels[(idx + 1) % stickyPastels.size]
                                                    onUpdateBox(latestBox.copy(backgroundColorArgb = nextColor))
                                                },
                                        )
                                    }
                                    Icon(
                                        imageVector = if (box.isLocked) Icons.Rounded.LockOpen else Icons.Rounded.Lock,
                                        contentDescription = if (box.isLocked) "Unlock" else "Lock",
                                        tint = if (box.isLocked) Color(0xFFFF9200) else textColor.copy(alpha = 0.45f),
                                        modifier = Modifier
                                            .size(15.dp)
                                            .clickable { onUpdateBox(latestBox.copy(isLocked = !latestBox.isLocked)) },
                                    )
                                    if (!box.isLocked) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Delete",
                                            tint = textColor.copy(alpha = 0.55f),
                                            modifier = Modifier
                                                .size(16.dp)
                                                .clickable { onDeleteBox(latestBox.pageIndex, latestBox.id) },
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            BasicTextField(
                                value = box.text,
                                onValueChange = { if (!latestBox.isLocked) onUpdateBox(latestBox.copy(text = it)) },
                                readOnly = box.isLocked,
                                textStyle = TextStyle(
                                    color = textColor,
                                    fontSize = adaptiveFontSp.sp,
                                    lineHeight = (adaptiveFontSp * 1.32f).sp,
                                ),
                                modifier = Modifier.fillMaxSize(),
                            )
                        }

                        // Bottom-right resize grip
                        if (!box.isLocked) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .size(18.dp)
                                    .pointerInput(box.id) {
                                        detectDragGestures { change, drag ->
                                            change.consume()
                                            onUpdateBox(
                                                latestBox.copy(
                                                    width = (latestBox.width + drag.x / latestScale).coerceIn(180f, 880f),
                                                    height = (latestBox.height + drag.y / latestScale).coerceIn(96f, 640f),
                                                ),
                                            )
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.OpenInFull,
                                    contentDescription = "Resize",
                                    tint = textColor.copy(alpha = 0.38f),
                                    modifier = Modifier.size(12.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Interactive drag/resize/delete handles for embedded [PageImageItem]s when IMAGE or LASSO tool is active.
 * Passes touches straight through during Pen/Highlighter drawing so users can annotate on top of photos.
 */
@Composable
fun FloatingImagesOverlay(
    pages: List<NotePage>,
    canvasMode: CanvasMode,
    activeTool: ToolType,
    viewportScale: Float,
    viewportOffsetX: Float,
    viewportOffsetY: Float,
    onUpdateImage: (PageImageItem) -> Unit,
    onDeleteImage: (Int, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (activeTool != ToolType.IMAGE && activeTool != ToolType.LASSO) return
    val density = LocalDensity.current
    val layout = remember(pages, canvasMode) { MultiPageLayout(pages, canvasMode) }
    val latestScale by rememberUpdatedState(viewportScale)

    Box(modifier = modifier.fillMaxSize()) {
        for (page in pages) {
            if (page.images.isEmpty()) continue
            val origin = layout.placementOf(page.index).bounds
            for (img in page.images) {
                val latestImg by rememberUpdatedState(img)
                val sx = viewportOffsetX + (origin.left + img.x) * viewportScale
                val sy = viewportOffsetY + (origin.top + img.y) * viewportScale
                val swDp = with(density) { (img.width * viewportScale).coerceAtLeast(64f).toDp() }
                val shDp = with(density) { (img.height * viewportScale).coerceAtLeast(64f).toDp() }

                Box(
                    modifier = Modifier
                        .offset { IntOffset(sx.roundToInt(), sy.roundToInt()) }
                        .size(width = swDp, height = shDp)
                        .pointerInput(img.id) {
                            detectDragGestures { change, drag ->
                                if (latestImg.isLocked) return@detectDragGestures
                                change.consume()
                                onUpdateImage(
                                    latestImg.copy(
                                        x = (latestImg.x + drag.x / latestScale).coerceAtLeast(8f),
                                        y = (latestImg.y + drag.y / latestScale).coerceAtLeast(8f),
                                    ),
                                )
                            }
                        },
                ) {
                    FloatingPillSurface(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(4.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                        elevation = 4.dp,
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            PillIconButton(
                                icon = if (img.isLocked) Icons.Rounded.LockOpen else Icons.Rounded.Lock,
                                contentDescription = if (img.isLocked) "Unlock Image" else "Lock Image",
                                selected = img.isLocked,
                                onClick = { onUpdateImage(latestImg.copy(isLocked = !latestImg.isLocked)) },
                                size = 22.dp,
                                iconSize = 13.dp,
                            )
                            if (!img.isLocked) {
                                PillIconButton(
                                    icon = Icons.Rounded.Delete,
                                    contentDescription = "Delete Image",
                                    tint = MaterialTheme.colorScheme.error,
                                    onClick = { onDeleteImage(latestImg.pageIndex, latestImg.id) },
                                    size = 22.dp,
                                    iconSize = 13.dp,
                                )
                            }
                        }
                    }

                    if (!img.isLocked) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .size(20.dp)
                                .pointerInput(img.id) {
                                    detectDragGestures { change, drag ->
                                        change.consume()
                                        onUpdateImage(
                                            latestImg.copy(
                                                width = (latestImg.width + drag.x / latestScale).coerceIn(80f, 920f),
                                                height = (latestImg.height + drag.y / latestScale).coerceIn(80f, 920f),
                                            ),
                                        )
                                    }
                                },
                        ) {
                            Icon(Icons.Rounded.OpenInFull, "Resize Image", tint = Color.White, modifier = Modifier.padding(3.dp))
                        }
                    }
                }
            }
        }
    }
}

private fun resolveStickyBackground(lightArgb: Long, isDarkTheme: Boolean): Color {
    if (!isDarkTheme) return Color(lightArgb)
    return when (lightArgb) {
        0xFFFFF3B0L -> SaberPalette.StickyYellowDark
        0xFFD4F1FFL -> SaberPalette.StickyBlueDark
        0xFFE2F7B0L -> SaberPalette.StickyGreenDark
        0xFFFFD6E6L -> SaberPalette.StickyPinkDark
        0xFFE4E2FFL -> SaberPalette.StickyPurpleDark
        0xFFFFD4BCL -> SaberPalette.StickyOrangeDark
        else -> SaberPalette.StickyYellowDark
    }
}

/**
 * Upgraded Zoombox Magnifier docked cleanly at the bottom of the screen with Dark Auto-Invert,
 * smooth quadratic rendering, and [StrokeOptimizer] post-smoothing on committed strokes.
 */
@Composable
fun ZoomboxPanel(
    visible: Boolean,
    region: RectBounds,
    page: NotePage,
    toolConfig: ToolConfiguration,
    invertForDarkMode: Boolean,
    onStrokeDrawnInZoombox: (InkStroke) -> Unit,
    onAdvanceNext: () -> Unit,
    onAdvanceNextLine: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!visible) return

    val activePoints = remember { mutableStateListOf<StrokePoint>() }
    val bgInt = if (invertForDarkMode && !PaperBackgroundRenderer.isDarkColor(page.backgroundColorArgb.toInt())) {
        PaperBackgroundRenderer.invertColorSmart(page.backgroundColorArgb.toInt())
    } else {
        page.backgroundColorArgb.toInt()
    }
    val liveInkInt = if (invertForDarkMode) {
        PaperBackgroundRenderer.invertColorSmart(toolConfig.colorArgb.toInt())
    } else {
        toolConfig.colorArgb.toInt()
    }

    FloatingPillSurface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        shape = RoundedCornerShape(SaberRadius.Lg),
        elevation = 14.dp,
        contentPadding = PaddingValues(10.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Zoombox • Page ${page.index + 1}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    PillIconButton(Icons.AutoMirrored.Rounded.ArrowForward, "Advance Right", onAdvanceNext, size = 30.dp, iconSize = 16.dp)
                    PillIconButton(Icons.AutoMirrored.Rounded.KeyboardReturn, "Next Line", onAdvanceNextLine, size = 30.dp, iconSize = 16.dp)
                    PillIconButton(Icons.Rounded.Close, "Close Zoombox", onClose, size = 30.dp, iconSize = 16.dp)
                }
            }

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(148.dp)
                    .clip(RoundedCornerShape(SaberRadius.Md))
                    .pointerInput(region, toolConfig) {
                        detectDragGestures(
                            onDragStart = { offset ->
                                activePoints.clear()
                                val px = region.left + (offset.x / size.width) * region.width
                                val py = region.top + (offset.y / size.height) * region.height
                                activePoints.add(StrokePoint(px, py, 0.6f, timestampMs = System.currentTimeMillis()))
                            },
                            onDrag = { change, _ ->
                                change.consume()
                                val px = region.left + (change.position.x / size.width) * region.width
                                val py = region.top + (change.position.y / size.height) * region.height
                                activePoints.add(StrokePoint(px, py, 0.6f, timestampMs = System.currentTimeMillis()))
                            },
                            onDragEnd = {
                                if (activePoints.size >= 2) {
                                    val optimized = StrokeOptimizer.optimize(
                                        rawPoints = activePoints.toList(),
                                        toolType = toolConfig.lastDrawingTool,
                                        strokeSize = toolConfig.strokeSize,
                                        strength = toolConfig.postStrokeSmoothing,
                                        pressureEnabled = toolConfig.pressureEnabled,
                                    )
                                    onStrokeDrawnInZoombox(
                                        InkStroke(
                                            id = UUID.randomUUID().toString(),
                                            pageIndex = page.index,
                                            toolType = toolConfig.lastDrawingTool,
                                            colorArgb = toolConfig.colorArgb,
                                            size = toolConfig.strokeSize,
                                            lineStyle = toolConfig.lineStyle,
                                            pressureEnabled = toolConfig.pressureEnabled,
                                            points = optimized,
                                        ),
                                    )
                                }
                                activePoints.clear()
                            },
                        )
                    },
                color = Color(bgInt),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val sx = size.width / region.width.coerceAtLeast(1f)
                    val sy = size.height / region.height.coerceAtLeast(1f)

                    drawLine(
                        color = Color(0x33358DF1),
                        start = Offset(0f, size.height * 0.72f),
                        end = Offset(size.width, size.height * 0.72f),
                        strokeWidth = 1.5f,
                    )

                    val orderedStrokes = page.strokes.sortedBy { if (it.toolType == ToolType.HIGHLIGHTER) 0 else 1 }
                    for (stroke in orderedStrokes) {
                        if (!stroke.bounds.intersects(region) || stroke.points.size < 2) continue
                        val path = Path()
                        val pts = stroke.points
                        path.moveTo((pts[0].x - region.left) * sx, (pts[0].y - region.top) * sy)
                        for (i in 1 until pts.lastIndex) {
                            val x1 = (pts[i].x - region.left) * sx
                            val y1 = (pts[i].y - region.top) * sy
                            val mx = ((pts[i].x + pts[i + 1].x) * 0.5f - region.left) * sx
                            val my = ((pts[i].y + pts[i + 1].y) * 0.5f - region.top) * sy
                            path.quadraticTo(x1, y1, mx, my)
                        }
                        path.lineTo((pts.last().x - region.left) * sx, (pts.last().y - region.top) * sy)
                        val strokeColorInt = if (invertForDarkMode) {
                            PaperBackgroundRenderer.invertColorSmart(stroke.colorArgb.toInt())
                        } else {
                            stroke.colorArgb.toInt()
                        }
                        val strokeAlpha = if (stroke.toolType == ToolType.HIGHLIGHTER) 0.38f else stroke.opacity
                        drawPath(
                            path = path,
                            color = Color(strokeColorInt).copy(alpha = strokeAlpha),
                            style = Stroke(width = (stroke.size * sx).coerceAtLeast(2f), cap = StrokeCap.Round),
                        )
                    }

                    if (activePoints.size >= 2) {
                        val path = Path()
                        path.moveTo((activePoints[0].x - region.left) * sx, (activePoints[0].y - region.top) * sy)
                        for (i in 1 until activePoints.lastIndex) {
                            val x1 = (activePoints[i].x - region.left) * sx
                            val y1 = (activePoints[i].y - region.top) * sy
                            val mx = ((activePoints[i].x + activePoints[i + 1].x) * 0.5f - region.left) * sx
                            val my = ((activePoints[i].y + activePoints[i + 1].y) * 0.5f - region.top) * sy
                            path.quadraticTo(x1, y1, mx, my)
                        }
                        path.lineTo((activePoints.last().x - region.left) * sx, (activePoints.last().y - region.top) * sy)
                        drawPath(
                            path = path,
                            color = Color(liveInkInt),
                            style = Stroke(width = (toolConfig.strokeSize * sx).coerceAtLeast(2f), cap = StrokeCap.Round),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Page Overview Sheet with REAL miniature vector page previews (paper template + strokes + tables + sticky notes),
 * bookmark filter, reordering, duplication, addition, and deletion.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PageOverviewSheet(
    pages: List<NotePage>,
    currentPageIndex: Int,
    onDismiss: () -> Unit,
    onSelectPage: (Int) -> Unit,
    onAddPage: () -> Unit,
    onDuplicatePage: (Int) -> Unit,
    onMovePage: (from: Int, to: Int) -> Unit,
    onDeletePage: (Int) -> Unit,
) {
    var bookmarksOnly by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Pages (${pages.size})", style = MaterialTheme.typography.headlineSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(
                        selected = bookmarksOnly,
                        onClick = { bookmarksOnly = !bookmarksOnly },
                        label = { Text("Bookmarked") },
                        leadingIcon = { Icon(Icons.Rounded.Bookmark, null, Modifier.size(16.dp)) },
                    )
                    PillIconButton(
                        icon = Icons.Rounded.Add,
                        contentDescription = "Add Page",
                        selected = true,
                        onClick = onAddPage,
                        size = 36.dp,
                    )
                }
            }

            val visiblePages = if (bookmarksOnly) pages.filter { it.isBookmarked } else pages
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 132.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(380.dp),
            ) {
                itemsIndexed(visiblePages, key = { _, p -> p.index }) { _, page ->
                    val isCurrent = page.index == currentPageIndex
                    Surface(
                        shape = RoundedCornerShape(SaberRadius.Md),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(
                            width = if (isCurrent) 2.dp else 1.dp,
                            color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        ),
                        modifier = Modifier
                            .clip(RoundedCornerShape(SaberRadius.Md))
                            .clickable {
                                onSelectPage(page.index)
                                onDismiss()
                            },
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio((page.width / page.height).coerceIn(0.62f, 1.5f))
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(page.backgroundColorArgb)),
                            ) {
                                RealPageMiniatureCanvas(page = page, modifier = Modifier.fillMaxSize())
                                if (page.isBookmarked) {
                                    Icon(
                                        imageVector = Icons.Rounded.Bookmark,
                                        contentDescription = "Bookmarked",
                                        tint = Color(0xFFC53939),
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(4.dp)
                                            .size(18.dp),
                                    )
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "Page ${page.index + 1}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                )
                                Row {
                                    if (page.index > 0) {
                                        IconButton(
                                            onClick = { onMovePage(page.index, page.index - 1) },
                                            modifier = Modifier.size(24.dp),
                                        ) {
                                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Move Left", Modifier.size(14.dp))
                                        }
                                    }
                                    if (page.index < pages.lastIndex) {
                                        IconButton(
                                            onClick = { onMovePage(page.index, page.index + 1) },
                                            modifier = Modifier.size(24.dp),
                                        ) {
                                            Icon(Icons.AutoMirrored.Rounded.ArrowForward, "Move Right", Modifier.size(14.dp))
                                        }
                                    }
                                    IconButton(
                                        onClick = { onDuplicatePage(page.index) },
                                        modifier = Modifier.size(24.dp),
                                    ) {
                                        Icon(Icons.Rounded.ContentCopy, "Duplicate", Modifier.size(14.dp))
                                    }
                                    if (pages.size > 1) {
                                        IconButton(
                                            onClick = { onDeletePage(page.index) },
                                            modifier = Modifier.size(24.dp),
                                        ) {
                                            Icon(Icons.Rounded.Delete, "Delete", Modifier.size(14.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun RealPageMiniatureCanvas(page: NotePage, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val sx = size.width / page.width.coerceAtLeast(1f)
        val sy = size.height / page.height.coerceAtLeast(1f)
        val guideColor = Color(0x406B85A6)

        // Subtle template lines
        if (page.paperTemplate != PaperTemplate.BLANK) {
            val step = (page.lineSpacing * sy).coerceAtLeast(6f)
            var y = step * 2f
            while (y < size.height - 4f) {
                drawLine(guideColor, Offset(4f, y), Offset(size.width - 4f, y), 0.7f)
                y += step
            }
        }

        // Tables miniature
        for (table in page.tables) {
            drawRect(
                color = Color(table.headerColorArgb).copy(alpha = 0.75f),
                topLeft = Offset(table.x * sx, table.y * sy),
                size = Size(table.width * sx, (table.height / table.rows.coerceAtLeast(1)) * sy),
            )
            drawRect(
                color = Color(table.borderColorArgb),
                topLeft = Offset(table.x * sx, table.y * sy),
                size = Size(table.width * sx, table.height * sy),
                style = Stroke(1f),
            )
        }

        // Sticky notes / text boxes miniature
        for (box in page.textBoxes) {
            val fill = if (box.isStickyNote) Color(box.backgroundColorArgb) else Color(0x22358DF1)
            drawRect(
                color = fill,
                topLeft = Offset(box.x * sx, box.y * sy),
                size = Size(box.width * sx, box.height * sy),
            )
        }

        // Committed strokes miniature
        for (stroke in page.strokes) {
            if (stroke.points.size < 2) continue
            val p = Path()
            p.moveTo(stroke.points[0].x * sx, stroke.points[0].y * sy)
            for (i in 1 until stroke.points.size) {
                p.lineTo(stroke.points[i].x * sx, stroke.points[i].y * sy)
            }
            val alpha = if (stroke.toolType == ToolType.HIGHLIGHTER) 0.35f else 1f
            drawPath(
                path = p,
                color = Color(stroke.colorArgb).copy(alpha = alpha),
                style = Stroke(width = (stroke.size * sx).coerceAtLeast(1f), cap = StrokeCap.Round),
            )
        }
    }
}
