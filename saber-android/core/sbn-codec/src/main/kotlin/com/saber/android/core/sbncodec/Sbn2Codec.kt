package com.saber.android.core.sbncodec

import com.saber.android.core.model.CanvasMode
import com.saber.android.core.model.InkStroke
import com.saber.android.core.model.NoteDocument
import com.saber.android.core.model.NotePage
import com.saber.android.core.model.PaperSize
import com.saber.android.core.model.PaperTemplate
import com.saber.android.core.model.ShapeKind
import com.saber.android.core.model.StrokePoint
import com.saber.android.core.model.ToolType
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.math.cos
import kotlin.math.sin

/**
 * Full Saber `.sbn2` (BSON v19) and `.sba` archive reader/writer ensuring backward and forward
 * compatibility with existing Saber notes.
 */
object Sbn2Codec {
    const val SBN_VERSION = 19

    fun readSbn2(bytes: ByteArray, noteId: String = UUID.randomUUID().toString(), title: String = "Imported Note"): NoteDocument {
        val root = BsonCodec.decodeDocument(bytes)
        val fileVersion = (root["v"] as? Number)?.toInt() ?: SBN_VERSION
        val bgColor = (root["b"] as? Number)?.toLong()?.and(0xFFFFFFFFL) ?: 0xFFFCFCFC
        val pattern = parsePattern(root["p"] as? String)
        val lineHeight = (root["l"] as? Number)?.toFloat() ?: 40f
        val lineThickness = (root["lt"] as? Number)?.toFloat() ?: 1.5f
        val initialPage = (root["c"] as? Number)?.toInt() ?: 0

        val rawPages = root["z"] as? List<*> ?: emptyList<Any?>()
        val pages = rawPages.mapIndexed { pageIdx, entry ->
            parsePage(
                raw = entry,
                pageIndex = pageIdx,
                fileVersion = fileVersion,
                defaultPattern = pattern,
                defaultBg = bgColor,
                lineSpacing = lineHeight,
                lineThickness = lineThickness,
            )
        }.ifEmpty {
            listOf(
                NotePage(
                    index = 0,
                    paperTemplate = pattern,
                    backgroundColorArgb = bgColor,
                    lineSpacing = lineHeight,
                    lineThickness = lineThickness,
                ),
            )
        }

        // Legacy v<8 top-level strokes fallback
        val legacyStrokes = (root["s"] as? List<*>)?.mapNotNull {
            @Suppress("UNCHECKED_CAST")
            (it as? Map<String, Any?>)?.let { map -> parseStroke(map, fileVersion, fallbackPageIndex = 0) }
        }.orEmpty()

        val finalPages = if (legacyStrokes.isEmpty()) {
            pages
        } else {
            val grouped = legacyStrokes.groupBy { it.pageIndex }
            val maxPage = maxOf(pages.lastIndex, grouped.keys.maxOrNull() ?: 0)
            (0..maxPage).map { idx ->
                val base = pages.getOrElse(idx) {
                    NotePage(index = idx, paperTemplate = pattern, backgroundColorArgb = bgColor)
                }
                base.copy(strokes = base.strokes + grouped[idx].orEmpty())
            }
        }

        return NoteDocument(
            id = noteId,
            title = title,
            canvasMode = CanvasMode.PAGED_VERTICAL,
            lastViewedPageIndex = initialPage.coerceIn(0, finalPages.lastIndex),
            pages = finalPages,
        )
    }

    fun writeSbn2(document: NoteDocument): ByteArray {
        val firstPage = document.pages.firstOrNull()
        val root = LinkedHashMap<String, Any?>()
        root["v"] = SBN_VERSION
        root["ni"] = 0
        root["b"] = firstPage?.backgroundColorArgb?.toInt()
        root["p"] = encodePattern(firstPage?.paperTemplate ?: PaperTemplate.BLANK)
        root["l"] = (firstPage?.lineSpacing ?: 40f).toInt()
        root["lt"] = (firstPage?.lineThickness ?: 1.5f).toInt().coerceAtLeast(1)
        root["z"] = document.pages.map { encodePage(it) }
        root["c"] = document.lastViewedPageIndex
        return BsonCodec.encodeDocument(root)
    }

    fun readSba(zipBytes: ByteArray, noteId: String = UUID.randomUUID().toString(), title: String = "Imported Archive"): NoteDocument {
        var mainSbn2: ByteArray? = null
        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (entry.name.endsWith(".sbn2")) {
                    mainSbn2 = zis.readBytes()
                    break
                }
                entry = zis.nextEntry
            }
        }
        val payload = mainSbn2 ?: throw IllegalArgumentException("No .sbn2 file found inside .sba archive")
        return readSbn2(payload, noteId = noteId, title = title)
    }

    fun writeSba(document: NoteDocument): ByteArray {
        val sbnBytes = writeSbn2(document)
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(ZipEntry("main.sbn2"))
            zos.write(sbnBytes)
            zos.closeEntry()
        }
        return baos.toByteArray()
    }

    @Suppress("UNCHECKED_CAST")
    private fun parsePage(
        raw: Any?,
        pageIndex: Int,
        fileVersion: Int,
        defaultPattern: PaperTemplate,
        defaultBg: Long,
        lineSpacing: Float,
        lineThickness: Float,
    ): NotePage {
        if (raw is List<*> && raw.size >= 2) {
            return NotePage(
                index = pageIndex,
                width = (raw[0] as? Number)?.toFloat() ?: PaperSize.A4.widthPt,
                height = (raw[1] as? Number)?.toFloat() ?: PaperSize.A4.heightPt,
                paperTemplate = defaultPattern,
                backgroundColorArgb = defaultBg,
                lineSpacing = lineSpacing,
                lineThickness = lineThickness,
            )
        }
        val map = raw as? Map<String, Any?> ?: return NotePage(index = pageIndex)
        val width = (map["w"] as? Number)?.toFloat() ?: PaperSize.A4.widthPt
        val height = (map["h"] as? Number)?.toFloat() ?: PaperSize.A4.heightPt
        val rawStrokes = map["s"] as? List<*> ?: emptyList<Any?>()
        val strokes = rawStrokes.mapNotNull { item ->
            (item as? Map<String, Any?>)?.let { parseStroke(it, fileVersion, pageIndex) }
        }
        return NotePage(
            index = pageIndex,
            width = width,
            height = height,
            paperTemplate = defaultPattern,
            backgroundColorArgb = defaultBg,
            lineSpacing = lineSpacing,
            lineThickness = lineThickness,
            strokes = strokes,
        )
    }

    private fun encodePage(page: NotePage): Map<String, Any?> {
        val map = LinkedHashMap<String, Any?>()
        map["w"] = page.width.toDouble()
        map["h"] = page.height.toDouble()
        if (page.strokes.isNotEmpty()) {
            map["s"] = page.strokes.map { encodeStroke(it) }
        }
        return map
    }

    private fun parseStroke(map: Map<String, Any?>, fileVersion: Int, fallbackPageIndex: Int): InkStroke? {
        val pageIdx = (map["i"] as? Number)?.toInt() ?: fallbackPageIndex
        val colorArgb = (map["c"] as? Number)?.toLong()?.and(0xFFFFFFFFL) ?: 0xFF000000
        val size = (map["s"] as? Number)?.toFloat() ?: 4f
        val pressureEnabled = map["pe"] as? Boolean ?: true
        val toolType = parseToolType(map["ty"] as? String)
        val shapeTag = map["shape"] as? String

        val offsetX = (map["ox"] as? Number)?.toFloat() ?: 0f
        val offsetY = (map["oy"] as? Number)?.toFloat() ?: 0f

        val (shapeKind, points) = when (shapeTag) {
            "circle" -> {
                val r = (map["r"] as? Number)?.toFloat() ?: 20f
                val cx = (map["cx"] as? Number)?.toFloat() ?: 0f
                val cy = (map["cy"] as? Number)?.toFloat() ?: 0f
                val circlePts = (0..36).map { deg ->
                    val rad = Math.toRadians(deg * 10.0)
                    StrokePoint(
                        x = (cx + r * cos(rad)).toFloat(),
                        y = (cy + r * sin(rad)).toFloat(),
                        pressure = 0.5f,
                    )
                }
                ShapeKind.CIRCLE to circlePts
            }
            "rect" -> {
                val rl = (map["rl"] as? Number)?.toFloat() ?: 0f
                val rt = (map["rt"] as? Number)?.toFloat() ?: 0f
                val rr = (map["rr"] as? Number)?.toFloat() ?: 0f
                val rb = (map["rb"] as? Number)?.toFloat() ?: 0f
                ShapeKind.RECTANGLE to listOf(
                    StrokePoint(rl, rt),
                    StrokePoint(rr, rt),
                    StrokePoint(rr, rb),
                    StrokePoint(rl, rb),
                    StrokePoint(rl, rt),
                )
            }
            else -> {
                val rawPoints = map["p"] as? List<*> ?: emptyList<Any?>()
                val parsed = rawPoints.mapNotNull { pt ->
                    when (pt) {
                        is BsonCodec.BsonBinary -> decodeFloat32Point(pt.data, offsetX, offsetY)
                        is Map<*, *> -> {
                            val x = (pt["x"] as? Number)?.toFloat() ?: return@mapNotNull null
                            val y = (pt["y"] as? Number)?.toFloat() ?: return@mapNotNull null
                            val p = (pt["p"] as? Number)?.toFloat() ?: 0.5f
                            StrokePoint(x + offsetX, y + offsetY, p)
                        }
                        else -> null
                    }
                }
                null to parsed
            }
        }

        if (points.isEmpty()) return null
        return InkStroke(
            id = UUID.randomUUID().toString(),
            pageIndex = pageIdx,
            toolType = toolType,
            colorArgb = colorArgb,
            size = size,
            opacity = if (toolType == ToolType.HIGHLIGHTER) 0.38f else 1f,
            pressureEnabled = pressureEnabled,
            shapeKind = shapeKind,
            points = points,
        )
    }

    private fun encodeStroke(stroke: InkStroke): Map<String, Any?> {
        val map = LinkedHashMap<String, Any?>()
        map["shape"] = null
        map["p"] = stroke.points.map { encodeFloat32Point(it) }
        map["i"] = stroke.pageIndex
        map["ty"] = encodeToolType(stroke.toolType)
        map["pe"] = stroke.pressureEnabled
        map["c"] = stroke.colorArgb.toInt()
        map["s"] = stroke.size.toDouble()
        map["th"] = if (stroke.pressureEnabled) 0.5 else 0.0
        map["sm"] = 0.0
        map["st"] = 0.5
        map["sp"] = false
        map["ic"] = true
        return map
    }

    private fun decodeFloat32Point(data: ByteArray, offsetX: Float, offsetY: Float): StrokePoint? {
        if (data.size < 8) return null
        val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val x = buf.float
        val y = buf.float
        val pressure = if (data.size >= 12) buf.float else 0.5f
        if (!x.isFinite() || !y.isFinite()) return null
        return StrokePoint(x + offsetX, y + offsetY, pressure.coerceIn(0f, 1f))
    }

    private fun encodeFloat32Point(pt: StrokePoint): BsonCodec.BsonBinary {
        val buf = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
        buf.putFloat(pt.x)
        buf.putFloat(pt.y)
        buf.putFloat(pt.pressure)
        return BsonCodec.BsonBinary(0x00, buf.array())
    }

    private fun parseToolType(id: String?): ToolType = when (id) {
        "Highlighter" -> ToolType.HIGHLIGHTER
        "ballpointPen" -> ToolType.BALLPOINT_PEN
        "Pencil" -> ToolType.PENCIL
        "ShapePen" -> ToolType.SHAPES
        "fountainPen", "Pen", null -> ToolType.FOUNTAIN_PEN
        else -> ToolType.FOUNTAIN_PEN
    }

    private fun encodeToolType(tool: ToolType): String = when (tool) {
        ToolType.HIGHLIGHTER -> "Highlighter"
        ToolType.BALLPOINT_PEN -> "ballpointPen"
        ToolType.PENCIL -> "Pencil"
        ToolType.SHAPES -> "ShapePen"
        else -> "fountainPen"
    }

    private fun parsePattern(name: String?): PaperTemplate = when (name) {
        "college" -> PaperTemplate.COLLEGE_LTR
        "college-rtl" -> PaperTemplate.COLLEGE_RTL
        "lined" -> PaperTemplate.RULED
        "grid" -> PaperTemplate.GRID
        "dots" -> PaperTemplate.DOT
        "staffs" -> PaperTemplate.MUSIC_SCORE
        "tablature" -> PaperTemplate.GUITAR_TABLATURE
        "cornell" -> PaperTemplate.CORNELL_A
        else -> PaperTemplate.BLANK
    }

    private fun encodePattern(template: PaperTemplate): String = when (template) {
        PaperTemplate.COLLEGE_LTR -> "college"
        PaperTemplate.COLLEGE_RTL -> "college-rtl"
        PaperTemplate.RULED, PaperTemplate.NARROW_RULED, PaperTemplate.CHECKLIST -> "lined"
        PaperTemplate.GRID, PaperTemplate.ENGINEERING_GRID, PaperTemplate.HEXAGONAL_GRID,
        PaperTemplate.ISOMETRIC_GRID, PaperTemplate.WEEKLY_PLANNER -> "grid"
        PaperTemplate.DOT -> "dots"
        PaperTemplate.MUSIC_SCORE -> "staffs"
        PaperTemplate.GUITAR_TABLATURE -> "tablature"
        PaperTemplate.CORNELL_A, PaperTemplate.CORNELL_B -> "cornell"
        PaperTemplate.BLANK -> ""
    }
}
