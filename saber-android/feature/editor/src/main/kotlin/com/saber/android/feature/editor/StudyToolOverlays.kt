package com.saber.android.feature.editor

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.saber.android.core.designsystem.FloatingPillSurface
import com.saber.android.core.designsystem.PillIconButton
import com.saber.android.core.designsystem.SaberPalette
import com.saber.android.core.designsystem.SaberRadius
import com.saber.android.core.designsystem.SaberThemeExtras
import com.saber.android.core.model.FloatingTextBox
import com.saber.android.core.model.InkStroke
import com.saber.android.core.model.NotePage
import com.saber.android.core.model.RectBounds
import com.saber.android.core.model.RulerMode
import com.saber.android.core.model.StrokePoint
import com.saber.android.core.model.ToolConfiguration
import com.saber.android.core.model.ToolType
import com.saber.android.engine.ink.RulerState
import java.util.UUID
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Interactive translucent Ruler / Protractor / Set Square overlay supporting drag + 2-finger rotate
 * with live tabular angle readout and snap synchronization with [LowLatencyInkCanvasView].
 */
@Composable
fun InteractiveRulerOverlay(
    rulerState: RulerState,
    viewportScale: Float,
    viewportOffsetX: Float,
    viewportOffsetY: Float,
    onUpdateRuler: ((RulerState) -> RulerState) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!rulerState.visible) return

    val screenCenterX = viewportOffsetX + rulerState.centerX * viewportScale
    val screenCenterY = viewportOffsetY + rulerState.centerY * viewportScale
    val screenLen = (rulerState.length * viewportScale).coerceIn(240f, 1400f)
    val screenThick = (rulerState.thickness * viewportScale).coerceIn(64f, 160f)
    val primaryColor = MaterialTheme.colorScheme.primary
    val surfaceColor = SaberThemeExtras.colors.pillBackground

    Box(modifier = modifier.fillMaxSize()) {
        // Translucent draggable + rotatable ruler surface
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(viewportScale) {
                    detectTransformGestures { _, pan, _, rotation ->
                        onUpdateRuler { st ->
                            st.copy(
                                centerX = st.centerX + pan.x / viewportScale,
                                centerY = st.centerY + pan.y / viewportScale,
                                angleDegrees = (st.angleDegrees + rotation) % 360f,
                            )
                        }
                    }
                },
        ) {
            val pivot = Offset(screenCenterX, screenCenterY)
            rotate(degrees = rulerState.angleDegrees, pivot = pivot) {
                when (rulerState.mode) {
                    RulerMode.PROTRACTOR_180, RulerMode.PROTRACTOR_360 -> {
                        val r = screenLen * 0.35f
                        val sweep = if (rulerState.mode == RulerMode.PROTRACTOR_360) 360f else 180f
                        drawArc(
                            color = surfaceColor.copy(alpha = 0.78f),
                            startAngle = 180f,
                            sweepAngle = sweep,
                            useCenter = true,
                            topLeft = Offset(pivot.x - r, pivot.y - r),
                            size = Size(r * 2f, r * 2f),
                        )
                        drawArc(
                            color = primaryColor,
                            startAngle = 180f,
                            sweepAngle = sweep,
                            useCenter = true,
                            topLeft = Offset(pivot.x - r, pivot.y - r),
                            size = Size(r * 2f, r * 2f),
                            style = Stroke(width = 2.5f),
                        )
                        val maxDeg = if (rulerState.mode == RulerMode.PROTRACTOR_360) 360 else 180
                        for (deg in 0..maxDeg step 5) {
                            val rad = Math.toRadians(180.0 + deg)
                            val tickLen = if (deg % 30 == 0) 20f else if (deg % 10 == 0) 13f else 7f
                            val ox = pivot.x + (r * cos(rad)).toFloat()
                            val oy = pivot.y + (r * sin(rad)).toFloat()
                            val ix = pivot.x + ((r - tickLen) * cos(rad)).toFloat()
                            val iy = pivot.y + ((r - tickLen) * sin(rad)).toFloat()
                            drawLine(primaryColor.copy(alpha = 0.85f), Offset(ix, iy), Offset(ox, oy), strokeWidth = 1.6f)
                        }
                    }
                    RulerMode.TRIANGLE_30_60, RulerMode.TRIANGLE_45 -> {
                        val base = screenLen * 0.55f
                        val height = if (rulerState.mode == RulerMode.TRIANGLE_45) base else base * 0.58f
                        val path = Path().apply {
                            moveTo(pivot.x - base * 0.5f, pivot.y + height * 0.5f)
                            lineTo(pivot.x + base * 0.5f, pivot.y + height * 0.5f)
                            lineTo(pivot.x - base * 0.5f, pivot.y - height * 0.5f)
                            close()
                        }
                        drawPath(path, surfaceColor.copy(alpha = 0.78f))
                        drawPath(path, primaryColor, style = Stroke(width = 2.5f))
                    }
                    RulerMode.STRAIGHT_EDGE -> {
                        val left = pivot.x - screenLen * 0.5f
                        val top = pivot.y - screenThick * 0.5f
                        drawRect(
                            color = surfaceColor.copy(alpha = 0.80f),
                            topLeft = Offset(left, top),
                            size = Size(screenLen, screenThick),
                        )
                        drawRect(
                            color = primaryColor,
                            topLeft = Offset(left, top),
                            size = Size(screenLen, screenThick),
                            style = Stroke(width = 2.2f),
                        )
                        // Metric-style graduation ticks along top & bottom edges
                        val stepPx = (14f * viewportScale).coerceAtLeast(8f)
                        var i = 0
                        var tx = left + stepPx
                        while (tx < left + screenLen - stepPx) {
                            val tickH = if (i % 5 == 0) 20f else 11f
                            drawLine(primaryColor.copy(alpha = 0.78f), Offset(tx, top), Offset(tx, top + tickH), 1.5f)
                            drawLine(primaryColor.copy(alpha = 0.78f), Offset(tx, top + screenThick), Offset(tx, top + screenThick - tickH), 1.5f)
                            tx += stepPx
                            i++
                        }
                    }
                }
            }
        }

        // Angle badge + close capsule floating cleanly near ruler center
        FloatingPillSurface(
            modifier = Modifier
                .offset { IntOffset((screenCenterX - 58f).roundToInt(), (screenCenterY - 22f).roundToInt()) },
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val normalizedAngle = ((rulerState.angleDegrees % 360f) + 360f) % 360f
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
}

/**
 * Notewise-style Zoombox Magnifier docked cleanly at the bottom of the screen for crisp writing
 * on phones or dense pages, with Next Line / Advance controls.
 */
@Composable
fun ZoomboxPanel(
    visible: Boolean,
    region: RectBounds,
    page: NotePage,
    toolConfig: ToolConfiguration,
    onStrokeDrawnInZoombox: (InkStroke) -> Unit,
    onAdvanceNext: () -> Unit,
    onAdvanceNextLine: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!visible) return

    val activePoints = remember { mutableStateListOf<StrokePoint>() }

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
                    text = "Zoombox (${region.left.toInt()}, ${region.top.toInt()})",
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
                                activePoints.add(StrokePoint(px, py, 0.6f))
                            },
                            onDrag = { change, _ ->
                                change.consume()
                                val px = region.left + (change.position.x / size.width) * region.width
                                val py = region.top + (change.position.y / size.height) * region.height
                                activePoints.add(StrokePoint(px, py, 0.6f))
                            },
                            onDragEnd = {
                                if (activePoints.size >= 2) {
                                    onStrokeDrawnInZoombox(
                                        InkStroke(
                                            id = UUID.randomUUID().toString(),
                                            pageIndex = page.index,
                                            toolType = toolConfig.lastDrawingTool,
                                            colorArgb = toolConfig.colorArgb,
                                            size = toolConfig.strokeSize,
                                            lineStyle = toolConfig.lineStyle,
                                            pressureEnabled = toolConfig.pressureEnabled,
                                            points = activePoints.toList(),
                                        ),
                                    )
                                }
                                activePoints.clear()
                            },
                        )
                    },
                color = Color(page.backgroundColorArgb),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val sx = size.width / region.width.coerceAtLeast(1f)
                    val sy = size.height / region.height.coerceAtLeast(1f)

                    // Draw guide lines inside zoombox
                    drawLine(
                        color = Color(0x33358DF1),
                        start = Offset(0f, size.height * 0.7f),
                        end = Offset(size.width, size.height * 0.7f),
                        strokeWidth = 1.5f,
                    )

                    // Render existing page strokes overlapping zoombox region (highlighters beneath ink)
                    val orderedStrokes = page.strokes.sortedBy { if (it.toolType == ToolType.HIGHLIGHTER) 0 else 1 }
                    for (stroke in orderedStrokes) {
                        if (!stroke.bounds.intersects(region) || stroke.points.size < 2) continue
                        val path = Path()
                        stroke.points.forEachIndexed { idx, pt ->
                            val vx = (pt.x - region.left) * sx
                            val vy = (pt.y - region.top) * sy
                            if (idx == 0) path.moveTo(vx, vy) else path.lineTo(vx, vy)
                        }
                        val strokeAlpha = if (stroke.toolType == ToolType.HIGHLIGHTER) 0.38f else stroke.opacity
                        drawPath(
                            path = path,
                            color = Color(stroke.colorArgb).copy(alpha = strokeAlpha),
                            style = Stroke(width = (stroke.size * sx).coerceAtLeast(2f), cap = StrokeCap.Round),
                        )
                    }

                    // Render live stroke in zoombox
                    if (activePoints.size >= 2) {
                        val path = Path()
                        activePoints.forEachIndexed { idx, pt ->
                            val vx = (pt.x - region.left) * sx
                            val vy = (pt.y - region.top) * sy
                            if (idx == 0) path.moveTo(vx, vy) else path.lineTo(vx, vy)
                        }
                        drawPath(
                            path = path,
                            color = Color(toolConfig.colorArgb),
                            style = Stroke(width = (toolConfig.strokeSize * sx).coerceAtLeast(2f), cap = StrokeCap.Round),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Overlay rendering draggable, editable Floating Text Boxes and Pastel Sticky Notes mapped to page coordinates.
 */
@Composable
fun FloatingTextBoxesOverlay(
    textBoxes: List<FloatingTextBox>,
    viewportScale: Float,
    viewportOffsetX: Float,
    viewportOffsetY: Float,
    isDarkTheme: Boolean = false,
    onUpdateBox: (FloatingTextBox) -> Unit,
    onDeleteBox: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    Box(modifier = modifier.fillMaxSize()) {
        for (box in textBoxes) {
            val sx = viewportOffsetX + box.x * viewportScale
            val sy = viewportOffsetY + box.y * viewportScale
            val swPx = box.width * viewportScale
            val shPx = box.height * viewportScale
            val boxWidthDp = with(density) { swPx.toDp() }.coerceIn(148.dp, 360.dp)
            val boxHeightDp = with(density) { shPx.toDp() }.coerceIn(104.dp, 280.dp)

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
                    color = if (box.isStickyNote) {
                        if (isDarkTheme) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.08f)
                    } else {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                    },
                ),
                shadowElevation = if (box.isStickyNote) 6.dp else 2.dp,
            ) {
                Column(modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 8.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .pointerInput(box.id, viewportScale) {
                                detectDragGestures { change, dragAmount ->
                                    change.consume()
                                    onUpdateBox(
                                        box.copy(
                                            x = (box.x + dragAmount.x / viewportScale).coerceAtLeast(0f),
                                            y = (box.y + dragAmount.y / viewportScale).coerceAtLeast(0f),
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
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Delete",
                            tint = textColor.copy(alpha = 0.55f),
                            modifier = Modifier
                                .size(16.dp)
                                .clickable { onDeleteBox(box.id) },
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    BasicTextField(
                        value = box.text,
                        onValueChange = { onUpdateBox(box.copy(text = it)) },
                        textStyle = TextStyle(
                            color = textColor,
                            fontSize = adaptiveFontSp.sp,
                            lineHeight = (adaptiveFontSp * 1.32f).sp,
                        ),
                        modifier = Modifier.fillMaxSize(),
                    )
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
 * Page Overview Sheet with Bookmark filter, page reordering, duplication, addition, and deletion.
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
                                    .aspectRatio(0.75f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(page.backgroundColorArgb)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "${page.strokes.size} strokes",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.DarkGray,
                                )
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
