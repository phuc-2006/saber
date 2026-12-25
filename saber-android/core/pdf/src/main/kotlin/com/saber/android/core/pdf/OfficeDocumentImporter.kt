package com.saber.android.core.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.util.Xml
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.UUID
import java.util.zip.ZipInputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 100% Native Offline OpenXML Importer for Word (.docx) and PowerPoint (.pptx) documents.
 * Converts Word documents (headings, paragraphs, bullet lists, tables, embedded images) and
 * PowerPoint decks (slides, backgrounds, titles, bullets, positioned boxes, embedded images)
 * into crisp multi-page PDF backgrounds so users can annotate, highlight, zoom, and scroll
 * seamlessly inside Saber without any server or internet connection.
 */
@Singleton
class OfficeDocumentImporter @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val pdfsDir: File get() = File(context.filesDir, "pdfs").apply { mkdirs() }

    suspend fun importOfficeUri(uri: Uri, fileNameHint: String): PdfImportResult = withContext(Dispatchers.IO) {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IllegalStateException("Cannot open Office document URI: $uri")
        importOfficeBytes(bytes, fileNameHint)
    }

    suspend fun importOfficeBytes(bytes: ByteArray, fileNameHint: String): PdfImportResult = withContext(Dispatchers.IO) {
        val entries = unzipEntries(ByteArrayInputStream(bytes))
        val lower = fileNameHint.lowercase()
        val isPptx = lower.endsWith(".pptx") || entries.keys.any { it.startsWith("ppt/slides/slide") }
        val isDocx = lower.endsWith(".docx") || entries.containsKey("word/document.xml")

        val outPdf = File(pdfsDir, "${UUID.randomUUID()}.pdf")
        when {
            isPptx -> renderPptxToPdf(entries, outPdf)
            isDocx -> renderDocxToPdf(entries, outPdf)
            else -> throw IllegalArgumentException("Unsupported Office format (expected .docx or .pptx)")
        }
    }

    private fun unzipEntries(input: InputStream): Map<String, ByteArray> {
        val map = LinkedHashMap<String, ByteArray>()
        ZipInputStream(input).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    // Cap individual media/XML entry at 16MB for safety
                    val data = zis.readBytes()
                    if (data.size <= 16 * 1024 * 1024) {
                        map[entry.name] = data
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        return map
    }

    // =========================================================================
    // WORD (.docx) PARSER & PAGINATED PDF RENDERER
    // =========================================================================

    private sealed interface DocxBlock {
        data class Paragraph(
            val text: String,
            val headingLevel: Int = 0, // 0=body, 1..3=heading
            val isBullet: Boolean = false,
            val isBold: Boolean = false,
        ) : DocxBlock

        data class Table(val rows: List<List<String>>) : DocxBlock
        data class Image(val bytes: ByteArray) : DocxBlock
    }

    private fun renderDocxToPdf(entries: Map<String, ByteArray>, outPdf: File): PdfImportResult {
        val docXml = entries["word/document.xml"]
            ?: throw IllegalArgumentException("Invalid .docx: missing word/document.xml")
        val rels = entries["word/_rels/document.xml.rels"]?.let { parseRelationships(it) } ?: emptyMap()
        val blocks = parseDocxBlocks(docXml, rels, entries)

        val pageW = 1000
        val pageH = 1414
        val marginX = 72f
        val marginTop = 76f
        val marginBottom = 76f
        val contentW = pageW - marginX * 2f

        val pdfDoc = PdfDocument()
        val nativePdfSupported = runCatching {
            val probe = pdfDoc.startPage(PdfDocument.PageInfo.Builder(10, 10, 1).create())
            pdfDoc.finishPage(probe)
            true
        }.getOrDefault(false)
        pdfDoc.close()

        val activePdfDoc = if (nativePdfSupported) PdfDocument() else null
        val fallbackBitmaps = mutableListOf<Bitmap>()
        val pageSizes = mutableListOf<Pair<Float, Float>>()
        var pageNum = 0
        var currentPdfPage: PdfDocument.Page? = null
        var canvas: Canvas? = null
        var cursorY = marginTop

        fun startNewPage() {
            currentPdfPage?.let { activePdfDoc?.finishPage(it) }
            pageNum++
            if (activePdfDoc != null) {
                val info = PdfDocument.PageInfo.Builder(pageW, pageH, pageNum).create()
                val page = activePdfDoc.startPage(info)
                currentPdfPage = page
                canvas = page.canvas.apply { drawColor(Color.WHITE) }
            } else {
                val bmp = Bitmap.createBitmap(pageW, pageH, Bitmap.Config.ARGB_8888)
                fallbackBitmaps.add(bmp)
                canvas = Canvas(bmp).apply { drawColor(Color.WHITE) }
            }
            pageSizes.add(pageW.toFloat() to pageH.toFloat())
            cursorY = marginTop
        }

        fun ensureSpace(neededHeight: Float) {
            if (canvas == null || cursorY + neededHeight > pageH - marginBottom) {
                startNewPage()
            }
        }

        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF1F2329.toInt()
            textSize = 23f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val boldPaint = Paint(bodyPaint).apply {
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val h1Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF111827.toInt()
            textSize = 36f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val h2Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF1E3A5F.toInt()
            textSize = 29f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val h3Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF2B4C7E.toInt()
            textSize = 25f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val tableHeaderBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFE6F0FD.toInt()
            style = Paint.Style.FILL
        }
        val tableBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFB8C7DC.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
        }

        try {
            startNewPage()
            if (blocks.isEmpty()) {
                canvas?.drawText("(Empty Word Document)", marginX, cursorY + 28f, bodyPaint)
            }
            for (block in blocks) {
                when (block) {
                    is DocxBlock.Paragraph -> {
                        val paint = when (block.headingLevel) {
                            1 -> h1Paint
                            2 -> h2Paint
                            3 -> h3Paint
                            else -> if (block.isBold) boldPaint else bodyPaint
                        }
                        val lineH = paint.textSize * 1.42f
                        val indentX = if (block.isBullet) marginX + 26f else marginX
                        val availW = pageW - indentX - marginX
                        val textToWrap = if (block.isBullet) "•  ${block.text}" else block.text
                        val wrapped = wrapTextLines(textToWrap, paint, availW)
                        if (block.headingLevel > 0) cursorY += 10f
                        for (line in wrapped) {
                            ensureSpace(lineH)
                            canvas?.drawText(line, indentX, cursorY + paint.textSize, paint)
                            cursorY += lineH
                        }
                        cursorY += if (block.headingLevel > 0) 14f else 10f
                    }

                    is DocxBlock.Table -> {
                        val colCount = block.rows.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: continue
                        val colW = contentW / colCount
                        val cellPad = 10f
                        val cellPaint = Paint(bodyPaint).apply { textSize = 20f }
                        val cellLineH = cellPaint.textSize * 1.35f

                        for ((rowIdx, row) in block.rows.withIndex()) {
                            val wrappedCols = (0 until colCount).map { c ->
                                wrapTextLines(row.getOrElse(c) { "" }, cellPaint, (colW - cellPad * 2f).coerceAtLeast(40f))
                            }
                            val maxLines = wrappedCols.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1
                            val rowH = maxLines * cellLineH + cellPad * 2f
                            ensureSpace(rowH)

                            val c = canvas ?: continue
                            if (rowIdx == 0) {
                                c.drawRect(marginX, cursorY, marginX + contentW, cursorY + rowH, tableHeaderBg)
                            }
                            for (colIdx in 0 until colCount) {
                                val lx = marginX + colIdx * colW
                                c.drawRect(lx, cursorY, lx + colW, cursorY + rowH, tableBorderPaint)
                                var ty = cursorY + cellPad + cellPaint.textSize
                                for (line in wrappedCols[colIdx]) {
                                    c.drawText(line, lx + cellPad, ty, cellPaint)
                                    ty += cellLineH
                                }
                            }
                            cursorY += rowH
                        }
                        cursorY += 18f
                    }

                    is DocxBlock.Image -> {
                        val bmp = decodeBitmapBounded(block.bytes, maxDim = 900) ?: continue
                        val scale = minOf(contentW / bmp.width.coerceAtLeast(1), 460f / bmp.height.coerceAtLeast(1), 1f)
                        val drawW = bmp.width * scale
                        val drawH = bmp.height * scale
                        ensureSpace(drawH + 16f)
                        val left = marginX + (contentW - drawW) * 0.5f
                        canvas?.drawBitmap(bmp, null, RectF(left, cursorY, left + drawW, cursorY + drawH), null)
                        bmp.recycle()
                        cursorY += drawH + 18f
                    }
                }
            }
            if (activePdfDoc != null) {
                currentPdfPage?.let { activePdfDoc.finishPage(it) }
                FileOutputStream(outPdf).use { activePdfDoc.writeTo(it) }
            } else {
                writeBitmapsAsPdf14AndSidecars(fallbackBitmaps, outPdf)
            }
        } finally {
            activePdfDoc?.close()
            fallbackBitmaps.forEach { it.recycle() }
        }

        return PdfImportResult(
            localPath = outPdf.absolutePath,
            pageCount = pageSizes.size.coerceAtLeast(1),
            pageSizes = pageSizes,
        )
    }

    private fun parseDocxBlocks(
        docXml: ByteArray,
        rels: Map<String, String>,
        entries: Map<String, ByteArray>,
    ): List<DocxBlock> {
        val blocks = mutableListOf<DocxBlock>()
        val parser = Xml.newPullParser().apply {
            setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            setInput(ByteArrayInputStream(docXml), "UTF-8")
        }

        var inTable = false
        var currentTableRows = mutableListOf<MutableList<String>>()
        var currentRow = mutableListOf<String>()
        var currentCellText = StringBuilder()
        var inCell = false

        var inParagraph = false
        var paraText = StringBuilder()
        var headingLevel = 0
        var isBullet = false
        var isBold = false
        val pendingImageIds = mutableListOf<String>()

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            val tag = localName(parser.name)
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (tag) {
                        "tbl" -> {
                            inTable = true
                            currentTableRows = mutableListOf()
                        }
                        "tr" -> if (inTable) currentRow = mutableListOf()
                        "tc" -> if (inTable) {
                            inCell = true
                            currentCellText = StringBuilder()
                        }
                        "p" -> if (!inTable) {
                            inParagraph = true
                            paraText = StringBuilder()
                            headingLevel = 0
                            isBullet = false
                            isBold = false
                            pendingImageIds.clear()
                        }
                        "pStyle" -> if (inParagraph) {
                            val styleVal = attrValue(parser, "val").lowercase()
                            headingLevel = when {
                                styleVal.contains("title") || styleVal == "heading1" || styleVal == "1" -> 1
                                styleVal == "heading2" || styleVal == "2" -> 2
                                styleVal == "heading3" || styleVal == "3" -> 3
                                else -> headingLevel
                            }
                            if (styleVal.contains("list")) isBullet = true
                        }
                        "numPr" -> if (inParagraph) isBullet = true
                        "b" -> if (inParagraph) {
                            val v = attrValue(parser, "val")
                            if (v != "0" && v != "false") isBold = true
                        }
                        "br" -> {
                            if (inCell) currentCellText.append("\n")
                            else if (inParagraph) paraText.append("\n")
                        }
                        "tab" -> {
                            if (inCell) currentCellText.append("  ")
                            else if (inParagraph) paraText.append("    ")
                        }
                        "blip" -> {
                            val embed = attrValue(parser, "embed")
                            if (embed.isNotBlank()) pendingImageIds.add(embed)
                        }
                        "t" -> {
                            val txt = runCatching { parser.nextText() }.getOrDefault("")
                            if (inCell) currentCellText.append(txt)
                            else if (inParagraph) paraText.append(txt)
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (tag) {
                        "p" -> if (!inTable && inParagraph) {
                            val cleaned = paraText.toString().trim()
                            if (cleaned.isNotEmpty()) {
                                blocks.add(DocxBlock.Paragraph(cleaned, headingLevel, isBullet, isBold))
                            }
                            for (rid in pendingImageIds) {
                                val target = rels[rid] ?: continue
                                val normalized = if (target.startsWith("word/")) target else "word/${target.removePrefix("/")}"
                                entries[normalized]?.let { blocks.add(DocxBlock.Image(it)) }
                            }
                            inParagraph = false
                        } else if (inCell && currentCellText.isNotEmpty()) {
                            currentCellText.append(" ")
                        }
                        "tc" -> if (inTable && inCell) {
                            currentRow.add(currentCellText.toString().trim())
                            inCell = false
                        }
                        "tr" -> if (inTable) {
                            if (currentRow.isNotEmpty()) currentTableRows.add(currentRow)
                        }
                        "tbl" -> if (inTable) {
                            if (currentTableRows.isNotEmpty()) blocks.add(DocxBlock.Table(currentTableRows))
                            inTable = false
                        }
                    }
                }
            }
            event = parser.next()
        }
        return blocks
    }

    // =========================================================================
    // POWERPOINT (.pptx) PARSER & MULTI-SLIDE PDF RENDERER
    // =========================================================================

    private data class SlideShape(
        val isTitle: Boolean,
        val isSubtitle: Boolean,
        val paragraphs: List<Pair<Int, String>>, // (indentLevel, text)
        val xFrac: Float?,
        val yFrac: Float?,
        val wFrac: Float?,
        val hFrac: Float?,
    )

    private data class SlideImage(
        val bytes: ByteArray,
        val xFrac: Float?,
        val yFrac: Float?,
        val wFrac: Float?,
        val hFrac: Float?,
    )

    private data class ParsedSlide(
        val index: Int,
        val bgColor: Int,
        val shapes: List<SlideShape>,
        val images: List<SlideImage>,
    )

    private fun renderPptxToPdf(entries: Map<String, ByteArray>, outPdf: File): PdfImportResult {
        val (slideEmuW, slideEmuH) = entries["ppt/presentation.xml"]?.let { parseSlideDimensionsEmu(it) }
            ?: (9144000L to 5143500L) // Default 16:9 widescreen

        val aspect = (slideEmuH.toDouble() / slideEmuW.coerceAtLeast(1L).toDouble()).toFloat().coerceIn(0.45f, 1.2f)
        val pageW = 1280
        val pageH = (pageW * aspect).toInt().coerceIn(560, 1280)

        val slideRegex = Regex("""ppt/slides/slide(\d+)\.xml""")
        val slideFiles = entries.keys
            .mapNotNull { key -> slideRegex.matchEntire(key)?.let { m -> m.groupValues[1].toInt() to key } }
            .sortedBy { it.first }

        if (slideFiles.isEmpty()) {
            throw IllegalArgumentException("Invalid .pptx: no slides found under ppt/slides/")
        }

        val probeDoc = PdfDocument()
        val nativePdfSupported = runCatching {
            val probe = probeDoc.startPage(PdfDocument.PageInfo.Builder(10, 10, 1).create())
            probeDoc.finishPage(probe)
            true
        }.getOrDefault(false)
        probeDoc.close()

        val activePdfDoc = if (nativePdfSupported) PdfDocument() else null
        val fallbackBitmaps = mutableListOf<Bitmap>()
        val pageSizes = mutableListOf<Pair<Float, Float>>()

        try {
            for ((idx, pair) in slideFiles.withIndex()) {
                val (slideNum, slidePath) = pair
                val slideBytes = entries[slidePath] ?: continue
                val relsPath = "ppt/slides/_rels/slide$slideNum.xml.rels"
                val rels = entries[relsPath]?.let { parseRelationships(it) } ?: emptyMap()
                val slide = parsePptxSlide(slideNum, slideBytes, rels, entries, slideEmuW, slideEmuH)

                if (activePdfDoc != null) {
                    val info = PdfDocument.PageInfo.Builder(pageW, pageH, idx + 1).create()
                    val pdfPage = activePdfDoc.startPage(info)
                    drawSlideToCanvas(pdfPage.canvas, slide, pageW.toFloat(), pageH.toFloat())
                    activePdfDoc.finishPage(pdfPage)
                } else {
                    val bmp = Bitmap.createBitmap(pageW, pageH, Bitmap.Config.ARGB_8888)
                    drawSlideToCanvas(Canvas(bmp), slide, pageW.toFloat(), pageH.toFloat())
                    fallbackBitmaps.add(bmp)
                }
                pageSizes.add(pageW.toFloat() to pageH.toFloat())
            }
            if (activePdfDoc != null) {
                FileOutputStream(outPdf).use { activePdfDoc.writeTo(it) }
            } else {
                writeBitmapsAsPdf14AndSidecars(fallbackBitmaps, outPdf)
            }
        } finally {
            activePdfDoc?.close()
            fallbackBitmaps.forEach { it.recycle() }
        }

        return PdfImportResult(
            localPath = outPdf.absolutePath,
            pageCount = pageSizes.size.coerceAtLeast(1),
            pageSizes = pageSizes,
        )
    }

    private fun drawSlideToCanvas(canvas: Canvas, slide: ParsedSlide, w: Float, h: Float) {
        canvas.drawColor(slide.bgColor)
        val isDarkBg = (0.299f * Color.red(slide.bgColor) + 0.587f * Color.green(slide.bgColor) + 0.114f * Color.blue(slide.bgColor)) < 120f
        val primaryText = if (isDarkBg) 0xFFF3F4F6.toInt() else 0xFF1A1D24.toInt()
        val mutedText = if (isDarkBg) 0xFFB0BAC9.toInt() else 0xFF525D70.toInt()

        // Subtle top accent bar
        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF358DF1.toInt() }
        canvas.drawRect(0f, 0f, w, 8f, accentPaint)

        // Draw slide images first (behind text annotations)
        for (img in slide.images) {
            val bmp = decodeBitmapBounded(img.bytes, maxDim = 1000) ?: continue
            val ix = (img.xFrac ?: 0.55f) * w
            val iy = (img.yFrac ?: 0.22f) * h
            val iw = ((img.wFrac ?: 0.38f) * w).coerceIn(80f, w - 40f)
            val ih = ((img.hFrac ?: 0.55f) * h).coerceIn(80f, h - 40f)
            canvas.drawBitmap(bmp, null, RectF(ix, iy, ix + iw, iy + ih), null)
            bmp.recycle()
        }

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = primaryText
            textSize = 44f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = mutedText
            textSize = 28f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = primaryText
            textSize = 25f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }

        var fallbackY = 92f
        for (shape in slide.shapes) {
            if (shape.paragraphs.isEmpty()) continue
            val paint = when {
                shape.isTitle -> titlePaint
                shape.isSubtitle -> subtitlePaint
                else -> bodyPaint
            }
            val startX = if (shape.xFrac != null) (shape.xFrac * w).coerceIn(40f, w - 120f) else 68f
            val startY = if (shape.yFrac != null) (shape.yFrac * h).coerceIn(48f, h - 80f) else fallbackY
            val boxW = if (shape.wFrac != null) (shape.wFrac * w).coerceIn(180f, w - startX - 32f) else (w - 136f)
            val lineH = paint.textSize * 1.38f
            var y = startY

            for ((level, rawLine) in shape.paragraphs) {
                val indent = if (!shape.isTitle && !shape.isSubtitle) (level * 26f) else 0f
                val prefix = if (!shape.isTitle && !shape.isSubtitle && shape.paragraphs.size > 1) "•  " else ""
                val wrapped = wrapTextLines("$prefix$rawLine", paint, (boxW - indent).coerceAtLeast(120f))
                for (wl in wrapped) {
                    if (y + paint.textSize < h - 24f) {
                        canvas.drawText(wl, startX + indent, y + paint.textSize, paint)
                    }
                    y += lineH
                }
                y += 8f
            }
            if (shape.yFrac == null) {
                fallbackY = (y + 18f).coerceAtMost(h - 80f)
            }
        }

        // Clean slide number badge at bottom-right
        val numPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = mutedText
            textSize = 18f
            textAlign = Paint.Align.RIGHT
        }
        canvas.drawText("${slide.index}", w - 28f, h - 20f, numPaint)
    }

    private fun parseSlideDimensionsEmu(presentationXml: ByteArray): Pair<Long, Long> {
        val parser = Xml.newPullParser().apply {
            setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            setInput(ByteArrayInputStream(presentationXml), "UTF-8")
        }
        var ev = parser.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG && localName(parser.name) == "sldSz") {
                val cx = attrValue(parser, "cx").toLongOrNull() ?: 9144000L
                val cy = attrValue(parser, "cy").toLongOrNull() ?: 5143500L
                return cx to cy
            }
            ev = parser.next()
        }
        return 9144000L to 5143500L
    }

    private fun parsePptxSlide(
        slideNum: Int,
        slideXml: ByteArray,
        rels: Map<String, String>,
        entries: Map<String, ByteArray>,
        slideW: Long,
        slideH: Long,
    ): ParsedSlide {
        var bgColor = Color.WHITE
        val shapes = mutableListOf<SlideShape>()
        val images = mutableListOf<SlideImage>()

        val parser = Xml.newPullParser().apply {
            setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            setInput(ByteArrayInputStream(slideXml), "UTF-8")
        }

        var inBg = false
        var inSp = false
        var inPic = false
        var isTitle = false
        var isSubtitle = false
        var xFrac: Float? = null
        var yFrac: Float? = null
        var wFrac: Float? = null
        var hFrac: Float? = null
        var paragraphs = mutableListOf<Pair<Int, String>>()
        var curPara = StringBuilder()
        var curLvl = 0
        var inPara = false
        var picEmbedId: String? = null

        var ev = parser.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            val tag = localName(parser.name)
            when (ev) {
                XmlPullParser.START_TAG -> {
                    when (tag) {
                        "bg" -> inBg = true
                        "srgbClr" -> if (inBg) {
                            val hex = attrValue(parser, "val")
                            if (hex.length == 6) {
                                runCatching { bgColor = Color.parseColor("#$hex") }
                            }
                        }
                        "sp" -> {
                            inSp = true
                            isTitle = false
                            isSubtitle = false
                            xFrac = null; yFrac = null; wFrac = null; hFrac = null
                            paragraphs = mutableListOf()
                        }
                        "pic" -> {
                            inPic = true
                            xFrac = null; yFrac = null; wFrac = null; hFrac = null
                            picEmbedId = null
                        }
                        "ph" -> if (inSp) {
                            val phType = attrValue(parser, "type").lowercase()
                            if (phType == "title" || phType == "ctrtitle") isTitle = true
                            if (phType == "subtitle") isSubtitle = true
                        }
                        "off" -> if (inSp || inPic) {
                            val ox = attrValue(parser, "x").toLongOrNull()
                            val oy = attrValue(parser, "y").toLongOrNull()
                            if (ox != null && oy != null && slideW > 0 && slideH > 0) {
                                xFrac = ox.toFloat() / slideW.toFloat()
                                yFrac = oy.toFloat() / slideH.toFloat()
                            }
                        }
                        "ext" -> if (inSp || inPic) {
                            val cx = attrValue(parser, "cx").toLongOrNull()
                            val cy = attrValue(parser, "cy").toLongOrNull()
                            if (cx != null && cy != null && slideW > 0 && slideH > 0) {
                                wFrac = cx.toFloat() / slideW.toFloat()
                                hFrac = cy.toFloat() / slideH.toFloat()
                            }
                        }
                        "p" -> if (inSp) {
                            inPara = true
                            curPara = StringBuilder()
                            curLvl = 0
                        }
                        "pPr" -> if (inPara) {
                            curLvl = attrValue(parser, "lvl").toIntOrNull() ?: 0
                        }
                        "t" -> if (inSp && inPara) {
                            curPara.append(runCatching { parser.nextText() }.getOrDefault(""))
                        }
                        "blip" -> if (inPic) {
                            val id = attrValue(parser, "embed")
                            if (id.isNotBlank()) picEmbedId = id
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (tag) {
                        "bg" -> inBg = false
                        "p" -> if (inSp && inPara) {
                            val txt = curPara.toString().trim()
                            if (txt.isNotEmpty()) paragraphs.add(curLvl to txt)
                            inPara = false
                        }
                        "sp" -> if (inSp) {
                            if (paragraphs.isNotEmpty()) {
                                shapes.add(SlideShape(isTitle, isSubtitle, paragraphs, xFrac, yFrac, wFrac, hFrac))
                            }
                            inSp = false
                        }
                        "pic" -> if (inPic) {
                            picEmbedId?.let { rid ->
                                val target = rels[rid]
                                if (target != null) {
                                    val normalized = resolvePptMediaPath(target)
                                    entries[normalized]?.let { imgBytes ->
                                        images.add(SlideImage(imgBytes, xFrac, yFrac, wFrac, hFrac))
                                    }
                                }
                            }
                            inPic = false
                        }
                    }
                }
            }
            ev = parser.next()
        }
        return ParsedSlide(slideNum, bgColor, shapes, images)
    }

    private fun resolvePptMediaPath(target: String): String {
        val clean = target.removePrefix("../").removePrefix("/")
        return if (clean.startsWith("ppt/")) clean else "ppt/$clean"
    }

    private fun parseRelationships(relsXml: ByteArray): Map<String, String> {
        val map = mutableMapOf<String, String>()
        val parser = Xml.newPullParser().apply {
            setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            setInput(ByteArrayInputStream(relsXml), "UTF-8")
        }
        var ev = parser.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG && localName(parser.name) == "Relationship") {
                val id = attrValue(parser, "Id")
                val target = attrValue(parser, "Target")
                if (id.isNotBlank() && target.isNotBlank()) map[id] = target
            }
            ev = parser.next()
        }
        return map
    }

    private fun wrapTextLines(text: String, paint: Paint, maxWidth: Float): List<String> {
        val out = mutableListOf<String>()
        for (rawPara in text.split("\n")) {
            val words = rawPara.split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (words.isEmpty()) {
                out.add("")
                continue
            }
            var current = words.first()
            for (i in 1 until words.size) {
                val candidate = "$current ${words[i]}"
                if (paint.measureText(candidate) <= maxWidth) {
                    current = candidate
                } else {
                    out.add(current)
                    current = words[i]
                }
            }
            out.add(current)
        }
        return out
    }

    private fun decodeBitmapBounded(bytes: ByteArray, maxDim: Int): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        val longest = maxOf(opts.outWidth, opts.outHeight)
        if (longest <= 0) return null
        var sample = 1
        while (longest / sample > maxDim) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    private fun localName(raw: String?): String = raw?.substringAfter(':') ?: ""

    private fun attrValue(parser: XmlPullParser, localAttr: String): String {
        for (i in 0 until parser.attributeCount) {
            if (localName(parser.getAttributeName(i)) == localAttr) {
                return parser.getAttributeValue(i) ?: ""
            }
        }
        return ""
    }

    /**
     * Standards-compliant ISO PDF 1.4 writer embedding JPEG-compressed page bitmaps plus sidecar PNGs
     * for environments where Android's native PdfDocument backend is unavailable.
     */
    private fun writeBitmapsAsPdf14AndSidecars(bitmaps: List<Bitmap>, outPdf: File) {
        if (bitmaps.isEmpty()) return
        // Write crisp PNG sidecars so headless preview / fallback renderers can display pages immediately
        bitmaps.forEachIndexed { idx, bmp ->
            val sidecar = File("${outPdf.absolutePath}.page_$idx.png")
            FileOutputStream(sidecar).use { bmp.compress(Bitmap.CompressFormat.PNG, 95, it) }
        }

        val jpegPages = bitmaps.map { bmp ->
            val baos = java.io.ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, 92, baos)
            Triple(bmp.width, bmp.height, baos.toByteArray())
        }

        // Objects: 1=Catalog, 2=Pages, then per page i: (3+3i)=Page, (4+3i)=Image XObject, (5+3i)=Content stream
        val totalObjects = 2 + jpegPages.size * 3
        val offsets = LongArray(totalObjects + 1)
        val out = java.io.ByteArrayOutputStream()
        fun writeAscii(s: String) = out.write(s.toByteArray(Charsets.US_ASCII))

        writeAscii("%PDF-1.4\n%\u00E2\u00E3\u00CF\u00D3\n")
        offsets[1] = out.size().toLong()
        writeAscii("1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")

        val kids = (jpegPages.indices).joinToString(" ") { "${3 + it * 3} 0 R" }
        offsets[2] = out.size().toLong()
        writeAscii("2 0 obj\n<< /Type /Pages /Kids [$kids] /Count ${jpegPages.size} >>\nendobj\n")

        jpegPages.forEachIndexed { idx, (w, h, jpeg) ->
            val pageObj = 3 + idx * 3
            val imgObj = pageObj + 1
            val contentObj = pageObj + 2
            val contentStream = "q $w 0 0 $h 0 0 cm /Im0 Do Q\n".toByteArray(Charsets.US_ASCII)

            offsets[pageObj] = out.size().toLong()
            writeAscii(
                "$pageObj 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $w $h] " +
                    "/Resources << /XObject << /Im0 $imgObj 0 R >> >> /Contents $contentObj 0 R >>\nendobj\n",
            )

            offsets[imgObj] = out.size().toLong()
            writeAscii(
                "$imgObj 0 obj\n<< /Type /XObject /Subtype /Image /Width $w /Height $h " +
                    "/ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length ${jpeg.size} >>\nstream\n",
            )
            out.write(jpeg)
            writeAscii("\nendstream\nendobj\n")

            offsets[contentObj] = out.size().toLong()
            writeAscii("$contentObj 0 obj\n<< /Length ${contentStream.size} >>\nstream\n")
            out.write(contentStream)
            writeAscii("endstream\nendobj\n")
        }

        val xrefPos = out.size().toLong()
        writeAscii("xref\n0 ${totalObjects + 1}\n")
        writeAscii("0000000000 65535 f \n")
        for (id in 1..totalObjects) {
            writeAscii("%010d 00000 n \n".format(offsets[id]))
        }
        writeAscii("trailer\n<< /Size ${totalObjects + 1} /Root 1 0 R >>\nstartxref\n$xrefPos\n%%EOF\n")

        FileOutputStream(outPdf).use { it.write(out.toByteArray()) }
    }
}
