package com.saber.android.core.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.util.LruCache
import com.saber.android.core.model.NoteDocument
import com.saber.android.core.model.ToolType
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class PdfImportResult(
    val localPath: String,
    val pageCount: Int,
    val pageSizes: List<Pair<Float, Float>>,
)

data class ImportedImageResult(
    val localPath: String,
    val width: Int,
    val height: Int,
)

/**
 * Off-main-thread Android PdfRenderer wrapper with LRU tile caching for crisp zoomed PDF
 * backgrounds, image asset importer, and full-fidelity vector PDF export (including tables & images).
 */
@Singleton
class PdfDocumentManager @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val mutex = Mutex()
    private val pdfsDir: File get() = File(context.filesDir, "pdfs").apply { mkdirs() }
    private val imagesDir: File get() = File(context.filesDir, "images").apply { mkdirs() }
    private val exportsDir: File get() = File(context.cacheDir, "exports").apply { mkdirs() }

    private val tileCache = object : LruCache<String, Bitmap>(48 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }

    suspend fun importPdfFromUri(uri: Uri): PdfImportResult = withContext(Dispatchers.IO) {
        val dest = File(pdfsDir, "${UUID.randomUUID()}.pdf")
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(dest).use { output -> input.copyTo(output) }
        } ?: throw IllegalStateException("Cannot open PDF URI: $uri")

        inspectPdfFile(dest.absolutePath)
    }

    suspend fun importImageFromUri(uri: Uri): ImportedImageResult = withContext(Dispatchers.IO) {
        val dest = File(imagesDir, "${UUID.randomUUID()}.png")
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(dest).use { output -> input.copyTo(output) }
        } ?: throw IllegalStateException("Cannot open image URI: $uri")

        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(dest.absolutePath, opts)
        val w = opts.outWidth.coerceAtLeast(240)
        val h = opts.outHeight.coerceAtLeast(180)
        ImportedImageResult(localPath = dest.absolutePath, width = w, height = h)
    }

    /**
     * Pure sizing helper (upstream #1516/#1266): inspect must not open
     * every page of a 500+ page PDF just to learn page sizes. The first
     * page's normalised size stands in for all pages; rendering uses
     * each page's real aspect at draw time.
     */
    internal fun pageSizesFor(pageCount: Int, firstPageWidth: Float, firstPageHeight: Float): List<Pair<Float, Float>> {
        val w = firstPageWidth.coerceAtLeast(1f)
        val scale = 1000f / w
        val size = 1000f to (firstPageHeight * scale)
        return List(pageCount.coerceAtLeast(1)) { size }
    }
    /** Largest power-of-two sample size keeping decoded dims >= destination (upstream #1672). */
    internal fun sampleSizeFor(srcW: Int, srcH: Int, dstW: Int, dstH: Int): Int {
        var sample = 1
        while (srcW / (sample * 2) >= dstW.coerceAtLeast(1) && srcH / (sample * 2) >= dstH.coerceAtLeast(1)) {
            sample *= 2
        }
        return sample
    }

    suspend fun inspectPdfFile(localPath: String): PdfImportResult = withContext(Dispatchers.IO) {
        mutex.withLock {
            val file = File(localPath)
            // Upstream #1266: a renderer-rejected page must degrade to a
            // default A4 size instead of failing the whole import.
            runCatching {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    PdfRenderer(pfd).use { renderer ->
                        val count = renderer.pageCount
                        val sizes = if (count > 0) {
                            renderer.openPage(0).use { first ->
                                pageSizesFor(count, first.width.toFloat(), first.height.toFloat())
                            }
                        } else {
                            pageSizesFor(1, 612f, 792f)
                        }
                        PdfImportResult(localPath = localPath, pageCount = count.coerceAtLeast(1), pageSizes = sizes)
                    }
                }
            }.getOrElse {
                PdfImportResult(localPath = localPath, pageCount = 1, pageSizes = pageSizesFor(1, 612f, 792f))
            }
        }
    }

    suspend fun renderPageBitmap(
        localPath: String,
        pageIndex: Int,
        targetWidthPx: Int,
        invertForDarkMode: Boolean = false,
    ): Bitmap? = withContext(Dispatchers.IO) {
        val clampedWidth = targetWidthPx.coerceIn(320, 2400)
        val cacheKey = "$localPath#$pageIndex@$clampedWidth#inv=$invertForDarkMode"
        tileCache.get(cacheKey)?.let { return@withContext it }

        mutex.withLock {
            tileCache.get(cacheKey)?.let { return@withContext it }
            val file = File(localPath)
            if (!file.exists()) return@withContext null

            val rendered = runCatching {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    PdfRenderer(pfd).use { renderer ->
                        if (pageIndex !in 0 until renderer.pageCount) return@use null
                        renderer.openPage(pageIndex).use { page ->
                            val aspect = page.height.toFloat() / page.width.coerceAtLeast(1)
                            // Upstream #1750: an extreme-aspect page at the width
                            // cap could allocate a gigantic bitmap and OOM.
                            // Bound total pixels (~12MP) by shrinking height first.
                            val maxPixels = 12_000_000L
                            var heightPx = (clampedWidth * aspect).toInt().coerceAtLeast(1)
                            if (clampedWidth.toLong() * heightPx > maxPixels) {
                                heightPx = (maxPixels / clampedWidth).toInt().coerceAtLeast(1)
                            }
                            val bitmap = Bitmap.createBitmap(clampedWidth, heightPx, Bitmap.Config.ARGB_8888)
                            bitmap.eraseColor(Color.WHITE)
                            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            if (invertForDarkMode) invertBitmapSmart(bitmap) else bitmap
                        }
                    }
                }
            }.getOrNull() ?: run {
                val sidecar = File("$localPath.page_$pageIndex.png")
                if (sidecar.exists()) {
                    BitmapFactory.decodeFile(sidecar.absolutePath)?.let { bmp ->
                        if (invertForDarkMode) invertBitmapSmart(bmp) else bmp
                    }
                } else {
                    null
                }
            } ?: return@withContext null

            tileCache.put(cacheKey, rendered)
            rendered
        }
    }
    /**
     * Upstream #1780: PNG export path. Renders the given page bitmap
     * (or a fresh render of its PDF background) to a PNG file in the
     * exports dir so callers can share/save it like PDF/.sbn2.
     */
    suspend fun exportPageBitmapToPng(
        document: NoteDocument,
        pageIndex: Int,
        fallbackBitmap: Bitmap?,
        invertForDarkMode: Boolean = false,
    ): File = withContext(Dispatchers.IO) {
        val page = document.pages.getOrElse(pageIndex) { document.pages.first() }
        val bmp = fallbackBitmap ?: document.pdfSourcePath?.let { src ->
            page.pdfPageIndex?.let { pdfIdx ->
                renderPageBitmap(src, pdfIdx, page.width.toInt().coerceAtLeast(1600), invertForDarkMode)
            }
        } ?: throw IllegalStateException("No rendered page available to export as PNG")
        val safe = document.title.replace(Regex("[^a-zA-Z0-9._\\- ]"), "_").ifBlank { document.id }
        val out = File(exportsDir, "${safe}_p${pageIndex + 1}.png")
        FileOutputStream(out).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        out
    }

    suspend fun exportNoteToPdf(document: NoteDocument): File = withContext(Dispatchers.IO) {
        // Upstream #1409: display-off/suspend mid-export must not kill
        // the CPU work. Hold a partial wakelock for the export with a
        // hard timeout so a stuck export can never drain the battery.
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK, "saber:pdf-export",
        ).apply { setReferenceCounted(false); acquire(5 * 60 * 1000L) }
        try {
            exportNoteToPdfLocked(document)
        } finally {
            if (wakeLock.isHeld) wakeLock.release()
        }
    }

    private suspend fun exportNoteToPdfLocked(document: NoteDocument): File = withContext(Dispatchers.IO) {
        val safeName = document.title.replace(Regex("[^a-zA-Z0-9._\\- ]"), "_").ifBlank { document.id }
        val outFile = File(exportsDir, "$safeName.pdf")
        val pdfDoc = PdfDocument()

        try {
            val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 22f }
            val tableHeaderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
            val tableBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 1.6f
            }
            val path = Path()

            for ((idx, page) in document.pages.withIndex()) {
                val pageInfo = PdfDocument.PageInfo.Builder(
                    page.width.toInt().coerceAtLeast(100),
                    page.height.toInt().coerceAtLeast(100),
                    idx + 1,
                ).create()
                val pdfPage = pdfDoc.startPage(pageInfo)
                val canvas = pdfPage.canvas
                canvas.drawColor(page.backgroundColorArgb.toInt())

                // 1. Underlying PDF / imported Office document background.
                // Upstream #1520: a missing/unrenderable background must
                // fail loudly — silently skipping it writes blank pages.
                val pdfSrc = document.pdfSourcePath
                val pdfIdx = page.pdfPageIndex
                if (pdfSrc != null && pdfIdx != null) {
                    val bmp = renderPageBitmap(
                        pdfSrc, pdfIdx, page.width.toInt().coerceAtLeast(1600),
                        invertForDarkMode = false,
                    ) ?: throw IllegalStateException(
                        "Cannot render PDF page $pdfIdx from $pdfSrc for export",
                    )
                    canvas.drawBitmap(bmp, null, RectF(0f, 0f, page.width, page.height), null)
                }

                // 2. Embedded images — decode bounded to the destination
                // rect (upstream #1672: full-size decode OOMs on image-heavy notes)
                for (img in page.images) {
                    val file = File(img.localPath)
                    if (file.exists()) {
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeFile(file.absolutePath, bounds)
                        val sample = sampleSizeFor(
                            srcW = bounds.outWidth, srcH = bounds.outHeight,
                            dstW = img.width.toInt().coerceAtLeast(1), dstH = img.height.toInt().coerceAtLeast(1),
                        )
                        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                        BitmapFactory.decodeFile(file.absolutePath, opts)?.let { bmp ->
                            canvas.drawBitmap(bmp, null, RectF(img.x, img.y, img.x + img.width, img.y + img.height), null)
                            bmp.recycle()
                        }
                    }
                }

                // 3. Tables (grid + header + cell text)
                for (table in page.tables) {
                    val rowH = table.height / table.rows.coerceAtLeast(1)
                    val colW = table.width / table.cols.coerceAtLeast(1)
                    if (table.headerEnabled) {
                        tableHeaderPaint.color = table.headerColorArgb.toInt()
                        canvas.drawRect(table.x, table.y, table.x + table.width, table.y + rowH, tableHeaderPaint)
                    }
                    tableBorderPaint.color = table.borderColorArgb.toInt()
                    canvas.drawRect(table.x, table.y, table.x + table.width, table.y + table.height, tableBorderPaint)
                    for (r in 1 until table.rows) {
                        val y = table.y + r * rowH
                        canvas.drawLine(table.x, y, table.x + table.width, y, tableBorderPaint)
                    }
                    for (c in 1 until table.cols) {
                        val x = table.x + c * colW
                        canvas.drawLine(x, table.y, x, table.y + table.height, tableBorderPaint)
                    }
                    textPaint.color = 0xFF1B1B1F.toInt()
                    textPaint.textSize = 18f
                    for (r in 0 until table.rows) {
                        for (c in 0 until table.cols) {
                            val cellText = table.cells.getOrNull(r)?.getOrNull(c).orEmpty()
                            if (cellText.isNotEmpty()) {
                                canvas.drawText(
                                    cellText,
                                    table.x + c * colW + 10f,
                                    table.y + r * rowH + rowH * 0.6f,
                                    textPaint,
                                )
                            }
                        }
                    }
                }

                // 4. Smooth quadratic strokes (highlighters below ink)
                val sorted = page.strokes.sortedBy { if (it.toolType == ToolType.HIGHLIGHTER) 0 else 1 }
                for (stroke in sorted) {
                    if (stroke.points.isEmpty()) continue
                    strokePaint.color = stroke.colorArgb.toInt()
                    strokePaint.alpha = if (stroke.toolType == ToolType.HIGHLIGHTER) 96 else (stroke.opacity * 255).toInt()
                    strokePaint.strokeWidth = stroke.size
                    path.reset()
                    path.moveTo(stroke.points.first().x, stroke.points.first().y)
                    if (stroke.points.size == 2 || stroke.shapeKind != null) {
                        for (i in 1 until stroke.points.size) path.lineTo(stroke.points[i].x, stroke.points[i].y)
                    } else {
                        for (i in 1 until stroke.points.lastIndex) {
                            val mx = (stroke.points[i].x + stroke.points[i + 1].x) * 0.5f
                            val my = (stroke.points[i].y + stroke.points[i + 1].y) * 0.5f
                            path.quadTo(stroke.points[i].x, stroke.points[i].y, mx, my)
                        }
                        path.lineTo(stroke.points.last().x, stroke.points.last().y)
                    }
                    canvas.drawPath(path, strokePaint)
                }

                // 5. Floating Text Boxes & Sticky Notes
                for (box in page.textBoxes) {
                    if (box.backgroundColorArgb != 0L) {
                        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = box.backgroundColorArgb.toInt()
                            style = Paint.Style.FILL
                        }
                        canvas.drawRoundRect(box.x, box.y, box.x + box.width, box.y + box.height, 16f, 16f, bgPaint)
                    }
                    textPaint.color = box.textColorArgb.toInt()
                    textPaint.textSize = box.fontSizeSp * 1.4f
                    var yOffset = box.y + textPaint.textSize + 12f
                    for (line in box.text.split("\n")) {
                        canvas.drawText(line, box.x + 16f, yOffset, textPaint)
                        yOffset += textPaint.textSize * 1.35f
                    }
                }

                pdfDoc.finishPage(pdfPage)
            }

            FileOutputStream(outFile).use { fos -> pdfDoc.writeTo(fos) }
        } finally {
            pdfDoc.close()
        }
        outFile
    }

    private fun invertBitmapSmart(src: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val matrix = ColorMatrix(
            floatArrayOf(
                -1f, 0f, 0f, 0f, 255f,
                0f, -1f, 0f, 0f, 255f,
                0f, 0f, -1f, 0f, 255f,
                0f, 0f, 0f, 1f, 0f,
            ),
        )
        val paint = Paint().apply { colorFilter = ColorMatrixColorFilter(matrix) }
        canvas.drawBitmap(src, 0f, 0f, paint)
        src.recycle()
        return out
    }
}
