package com.saber.android.core.model

import kotlinx.serialization.Serializable
import kotlin.math.max
import kotlin.math.min

@Serializable
enum class ToolType(val displayName: String) {
    BALLPOINT_PEN("Ballpoint"),
    FOUNTAIN_PEN("Fountain"),
    BRUSH_PEN("Brush"),
    PENCIL("Pencil"),
    WATERCOLOR("Watercolor"),
    CALLIGRAPHY("Calligraphy"),
    HIGHLIGHTER("Highlighter"),
    ERASER("Eraser"),
    LASSO("Lasso"),
    SHAPES("Shapes"),
    LASER_POINTER("Laser"),
    TEXT_BOX("Text Box"),
    STICKY_NOTE("Sticky Note"),
    TABLE("Table"),
    IMAGE("Image"),
    STUDY_TAPE("Study Tape"),
    INSERT_SPACE("Insert Space"),
    RULER("Ruler"),
    ZOOMBOX("Zoombox"),
    HAND_PAN("Hand / Pan"),
}

@Serializable
enum class LineStyle(val displayName: String) {
    SOLID("Solid"),
    DOTTED("Dotted"),
    SHORT_DASH("Short Dash"),
    LONG_DASH("Long Dash"),
    MIXED_DASH("Mixed Dash"),
    DOT_DASH("Dot & Dash"),
}

@Serializable
enum class EraserMode(val displayName: String) {
    STROKE("Stroke Eraser"),
    PIXEL_PARTIAL("Precision Eraser"),
}

@Serializable
data class EraserFilter(
    val eraseInk: Boolean = true,
    val eraseHighlighter: Boolean = true,
    val eraseShapes: Boolean = true,
    val eraseLocked: Boolean = false,
)

@Serializable
enum class OneFingerMode(val displayName: String, val subtitle: String) {
    SCROLL("Scroll & Pan", "1 finger scrolls; stylus draws"),
    DRAW("Draw", "1 finger draws; 2 fingers pan/zoom"),
    IGNORE("Ignore", "Palm-proof; 2 fingers pan/zoom"),
}

@Serializable
enum class StylusButtonAction(val displayName: String) {
    SWITCH_ERASER("Switch to Eraser"),
    SWITCH_LASSO("Switch to Lasso"),
    LAST_TOOL("Last Used Tool"),
    UNDO("Undo"),
    NONE("None"),
}

@Serializable
enum class StylusHoldAction(val displayName: String) {
    TEMP_ERASER("Hold to Erase"),
    TEMP_LASSO("Hold for Lasso"),
    NONE("None"),
}

@Serializable
enum class StylusTailAction(val displayName: String) {
    ERASER("Eraser"),
    LASSO("Lasso"),
    HIGHLIGHTER("Highlighter"),
    NONE("None"),
}

@Serializable
enum class InsertPagePosition(val displayName: String) {
    AFTER_CURRENT("After current page"),
    BEFORE_CURRENT("Before current page"),
    FIRST("First page"),
    LAST("Last page"),
}

@Serializable
enum class LassoMode(val displayName: String) {
    FREEFORM("Freeform"),
    RECTANGLE("Rectangle"),
}

@Serializable
enum class ShapeKind(val displayName: String) {
    LINE("Line"),
    ARROW("Arrow"),
    DOUBLE_ARROW("Double Arrow"),
    RECTANGLE("Rectangle"),
    ROUNDED_RECT("Rounded Rect"),
    CIRCLE("Circle"),
    OVAL("Oval"),
    TRIANGLE("Triangle"),
    POLYGON("Polygon"),
    POLYLINE("Polyline"),
}

@Serializable
enum class RulerMode(val displayName: String) {
    STRAIGHT_EDGE("Straight Edge"),
    PROTRACTOR_180("Protractor 180°"),
    PROTRACTOR_360("Protractor 360°"),
    TRIANGLE_30_60("30°/60° Set Square"),
    TRIANGLE_45("45° Set Square"),
}

@Serializable
enum class LaserMode(val displayName: String) {
    LINE("Trail"),
    DOT("Dot"),
}

@Serializable
data class StrokePoint(
    val x: Float,
    val y: Float,
    val pressure: Float = 0.5f,
    val tilt: Float = 0f,
    val orientation: Float = 0f,
    val timestampMs: Long = 0L,
)

@Serializable
data class RectBounds(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) * 0.5f
    val centerY: Float get() = (top + bottom) * 0.5f

    fun expanded(padding: Float): RectBounds = RectBounds(
        left = left - padding,
        top = top - padding,
        right = right + padding,
        bottom = bottom + padding,
    )

    fun intersects(other: RectBounds): Boolean =
        left <= other.right && right >= other.left && top <= other.bottom && bottom >= other.top

    fun contains(x: Float, y: Float): Boolean =
        x in left..right && y in top..bottom

    fun translate(dx: Float, dy: Float): RectBounds = RectBounds(
        left = left + dx,
        top = top + dy,
        right = right + dx,
        bottom = bottom + dy,
    )

    fun union(other: RectBounds): RectBounds = RectBounds(
        left = min(left, other.left),
        top = min(top, other.top),
        right = max(right, other.right),
        bottom = max(bottom, other.bottom),
    )

    companion object {
        val EMPTY = RectBounds(0f, 0f, 0f, 0f)

        fun fromPoints(points: List<StrokePoint>, padding: Float = 0f): RectBounds {
            if (points.isEmpty()) return EMPTY
            var minX = Float.POSITIVE_INFINITY
            var minY = Float.POSITIVE_INFINITY
            var maxX = Float.NEGATIVE_INFINITY
            var maxY = Float.NEGATIVE_INFINITY
            for (p in points) {
                if (p.x < minX) minX = p.x
                if (p.y < minY) minY = p.y
                if (p.x > maxX) maxX = p.x
                if (p.y > maxY) maxY = p.y
            }
            return RectBounds(
                left = minX - padding,
                top = minY - padding,
                right = maxX + padding,
                bottom = maxY + padding,
            )
        }
    }
}

@Serializable
data class InkStroke(
    val id: String,
    val pageIndex: Int,
    val toolType: ToolType,
    val colorArgb: Long,
    val size: Float,
    val opacity: Float = 1f,
    val lineStyle: LineStyle = LineStyle.SOLID,
    val pressureEnabled: Boolean = true,
    val isLocked: Boolean = false,
    val shapeKind: ShapeKind? = null,
    val points: List<StrokePoint>,
    val bounds: RectBounds = RectBounds.fromPoints(points, padding = size),
) {
    fun shifted(dx: Float, dy: Float): InkStroke = copy(
        points = points.map { it.copy(x = it.x + dx, y = it.y + dy) },
        bounds = bounds.translate(dx, dy),
    )

    fun isHighlighter(): Boolean = toolType == ToolType.HIGHLIGHTER
    fun isShape(): Boolean = shapeKind != null || toolType == ToolType.SHAPES
}

@Serializable
data class StudyTapeItem(
    val id: String,
    val pageIndex: Int,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val colorArgb: Long = 0xFF358DF1,
    val patternIndex: Int = 0,
    val isRevealed: Boolean = false,
) {
    val bounds: RectBounds get() = RectBounds(x, y, x + width, y + height)
}

@Serializable
data class FloatingTextBox(
    val id: String,
    val pageIndex: Int,
    val x: Float,
    val y: Float,
    val width: Float = 280f,
    val height: Float = 140f,
    val text: String = "",
    val fontSizeSp: Float = 16f,
    val textColorArgb: Long = 0xFF1B1B1F,
    val backgroundColorArgb: Long = 0x00000000,
    val isStickyNote: Boolean = false,
    val isLocked: Boolean = false,
) {
    val bounds: RectBounds get() = RectBounds(x, y, x + width, y + height)
}

@Serializable
data class NoteTable(
    val id: String,
    val pageIndex: Int,
    val x: Float,
    val y: Float,
    val width: Float = 560f,
    val height: Float = 240f,
    val rows: Int = 3,
    val cols: Int = 3,
    val cells: List<List<String>> = List(3) { List(3) { "" } },
    val headerEnabled: Boolean = true,
    val headerColorArgb: Long = 0xFFE6F0FD,
    val borderColorArgb: Long = 0xFF8FA8C8,
    val isLocked: Boolean = false,
) {
    val bounds: RectBounds get() = RectBounds(x, y, x + width, y + height)

    fun withCell(row: Int, col: Int, value: String): NoteTable {
        if (row !in cells.indices || col !in 0 until cols) return this
        val nextCells = cells.mapIndexed { r, rowList ->
            if (r == row) rowList.mapIndexed { c, old -> if (c == col) value else old } else rowList
        }
        return copy(cells = nextCells)
    }

    fun addRow(): NoteTable {
        val nextRows = (rows + 1).coerceAtMost(12)
        if (nextRows == rows) return this
        val rowHeight = height / rows.coerceAtLeast(1)
        return copy(
            rows = nextRows,
            height = height + rowHeight,
            cells = cells + listOf(List(cols) { "" }),
        )
    }

    fun removeRow(): NoteTable {
        if (rows <= 1) return this
        val rowHeight = height / rows
        return copy(
            rows = rows - 1,
            height = (height - rowHeight).coerceAtLeast(72f),
            cells = cells.dropLast(1),
        )
    }

    fun addColumn(): NoteTable {
        val nextCols = (cols + 1).coerceAtMost(8)
        if (nextCols == cols) return this
        val colWidth = width / cols.coerceAtLeast(1)
        return copy(
            cols = nextCols,
            width = (width + colWidth).coerceAtMost(940f),
            cells = cells.map { it + "" },
        )
    }

    fun removeColumn(): NoteTable {
        if (cols <= 1) return this
        val colWidth = width / cols
        return copy(
            cols = cols - 1,
            width = (width - colWidth).coerceAtLeast(140f),
            cells = cells.map { it.dropLast(1) },
        )
    }
}

@Serializable
data class PageImageItem(
    val id: String,
    val pageIndex: Int,
    val localPath: String,
    val x: Float,
    val y: Float,
    val width: Float = 360f,
    val height: Float = 270f,
    val rotationDegrees: Float = 0f,
    val isLocked: Boolean = false,
) {
    val bounds: RectBounds get() = RectBounds(x, y, x + width, y + height)
}

@Serializable
data class NotePage(
    val index: Int,
    val width: Float = PaperSize.A4.widthPt,
    val height: Float = PaperSize.A4.heightPt,
    val paperTemplate: PaperTemplate = PaperTemplate.RULED,
    val backgroundColorArgb: Long = 0xFFFFFFFF,
    val lineSpacing: Float = 40f,
    val lineThickness: Float = 1.0f,
    val pdfPageIndex: Int? = null,
    val isBookmarked: Boolean = false,
    val bookmarkLabel: String? = null,
    val strokes: List<InkStroke> = emptyList(),
    val studyTapes: List<StudyTapeItem> = emptyList(),
    val textBoxes: List<FloatingTextBox> = emptyList(),
    val tables: List<NoteTable> = emptyList(),
    val images: List<PageImageItem> = emptyList(),
)

@Serializable
data class NoteDocument(
    val id: String,
    val title: String,
    val canvasMode: CanvasMode = CanvasMode.PAGED_VERTICAL,
    val darkModeAutoInvert: Boolean = true,
    val pdfSourcePath: String? = null,
    val lastViewedPageIndex: Int = 0,
    val pages: List<NotePage> = listOf(NotePage(index = 0)),
)

@Serializable
data class ToolConfiguration(
    val activeTool: ToolType = ToolType.FOUNTAIN_PEN,
    val lastDrawingTool: ToolType = ToolType.FOUNTAIN_PEN,
    val colorArgb: Long = 0xFF1B1B1F,
    val highlighterColorArgb: Long = 0xFFFFE047,
    val strokeSize: Float = 3.5f,
    val highlighterSize: Float = 22f,
    val eraserSize: Float = 20f,
    val lineStyle: LineStyle = LineStyle.SOLID,
    val pressureEnabled: Boolean = true,
    val stabilization: Float = 0.35f,
    val postStrokeSmoothing: Float = 0.65f,
    val holdToDrawEnabled: Boolean = true,
    val scribbleToEraseEnabled: Boolean = true,
    val circleToLassoEnabled: Boolean = true,
    val eraserMode: EraserMode = EraserMode.STROKE,
    val eraserFilter: EraserFilter = EraserFilter(),
    val autoDeselectEraser: Boolean = false,
    val lassoMode: LassoMode = LassoMode.FREEFORM,
    val activeShapeKind: ShapeKind = ShapeKind.RECTANGLE,
    val rulerMode: RulerMode = RulerMode.STRAIGHT_EDGE,
    val laserMode: LaserMode = LaserMode.LINE,
    val oneFingerMode: OneFingerMode = OneFingerMode.SCROLL,
    val autoDetectStylus: Boolean = true,
    val palmRejectionEnabled: Boolean = true,
    val stylusHoverCursorEnabled: Boolean = true,
    val fastLatencyMode: Boolean = true,
    val stylusPrimaryAction: StylusButtonAction = StylusButtonAction.SWITCH_ERASER,
    val stylusSecondaryAction: StylusButtonAction = StylusButtonAction.LAST_TOOL,
    val stylusHoldAction: StylusHoldAction = StylusHoldAction.TEMP_ERASER,
    val stylusTailAction: StylusTailAction = StylusTailAction.ERASER,
    val hiddenTools: Set<ToolType> = emptySet(),
    val quickColors: List<Long> = listOf(
        0xFF1B1B1F,
        0xFF358DF1,
        0xFFE53838,
        0xFF2FA84F,
        0xFF9C4DF4,
    ),
    val quickSizes: List<Float> = listOf(2.0f, 4.0f, 7.5f),
) {
    val fingerDrawingEnabled: Boolean get() = oneFingerMode == OneFingerMode.DRAW
}
