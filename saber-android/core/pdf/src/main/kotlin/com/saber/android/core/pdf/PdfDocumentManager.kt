package com.saber.android.core.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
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

/**
 * Off-main-thread Android PdfRenderer wrapper with LRU tile caching for crisp zoomed PDF
 * backgrounds and vector/stroke PDF export.
 */
@Singleton
class PdfDocumentManager @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val mutex = Mutex()
    private val pdfsDir: File get() = File(context.filesDir, "pdfs").apply { mkdirs() }
    private val exportsDir: File get() = File(context.cacheDir, "exports").apply { mkdirs() }

    private val tileCache = object : LruCache<String, Bitmap>(32 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    suspend fun importPdfFromUri(uri: Uri): PdfImportResult = withContext(Dispatchers.IO) {
        val dest = File(pdfsDir, "${UUID.randomUUID()}.pdf")
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(dest).use { output -> input.copyTo(output) }
        } ?: throw IllegalStateException("Cannot open PDF URI: $uri")

        inspectPdfFile(dest.absolutePath)
    }

    suspend fun inspectPdfFile(localPath: String): PdfImportResult = withContext(Dispatchers.IO) {
        mutex.withLock {
            val file = File(localPath)
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    val sizes = (0 until renderer.pageCount).map { idx ->
                        renderer.openPage(idx).use { page ->
                            val scale = 1000f / page.width.coerceAtLeast(1)
                            1000f to (page.height * scale)
                        }
                    }
                    PdfImportResult(
                        localPath = localPath,
                        pageCount = renderer.pageCount,
                        pageSizes = sizes,
                    )
                }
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

            val rendered = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    if (pageIndex !in 0 until renderer.pageCount) return@use null
                    renderer.openPage(pageIndex).use { page ->
                        val aspect = page.height.toFloat() / page.width.coerceAtLeast(1)
                        val heightPx = (clampedWidth * aspect).toInt().coerceAtLeast(1)
                        val bitmap = Bitmap.createBitmap(clampedWidth, heightPx, Bitmap.Config.ARGB_8888)
                        bitmap.eraseColor(Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        if (invertForDarkMode) invertBitmapSmart(bitmap) else bitmap
                    }
                }
            } ?: return@withContext null

            tileCache.put(cacheKey, rendered)
            rendered
        }
    }

    suspend fun exportNoteToPdf(document: NoteDocument): File = withContext(Dispatchers.IO) {
        val safeName = document.title.replace(Regex("[^a-zA-Z0-9._\\- ]"), "_").ifBlank { document.id }
        val outFile = File(exportsDir, "$safeName.pdf")
        val pdfDoc = PdfDocument()

        try {
            val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = 22f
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

                // Draw underlying PDF background if linked
                val pdfSrc = document.pdfSourcePath
                val pdfIdx = page.pdfPageIndex
                if (pdfSrc != null && pdfIdx != null) {
                    renderPageBitmap(pdfSrc, pdfIdx, page.width.toInt(), invertForDarkMode = false)?.let { bmp ->
                        canvas.drawBitmap(bmp, 0f, 0f, null)
                    }
                }

                // Draw strokes (highlighters below ink)
                val sorted = page.strokes.sortedBy { if (it.toolType == ToolType.HIGHLIGHTER) 0 else 1 }
                for (stroke in sorted) {
                    if (stroke.points.isEmpty()) continue
                    strokePaint.color = stroke.colorArgb.toInt()
                    strokePaint.alpha = if (stroke.toolType == ToolType.HIGHLIGHTER) 96 else (stroke.opacity * 255).toInt()
                    strokePaint.strokeWidth = stroke.size
                    path.reset()
                    path.moveTo(stroke.points.first().x, stroke.points.first().y)
                    for (i in 1 until stroke.points.size) {
                        path.lineTo(stroke.points[i].x, stroke.points[i].y)
                    }
                    canvas.drawPath(path, strokePaint)
                }

                // Draw text boxes
                for (box in page.textBoxes) {
                    if (box.backgroundColorArgb != 0L) {
                        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = box.backgroundColorArgb.toInt()
                            style = Paint.Style.FILL
                        }
                        canvas.drawRoundRect(
                            box.x,
                            box.y,
                            box.x + box.width,
                            box.y + box.height,
                            16f,
                            16f,
                            bgPaint,
                        )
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

            FileOutputStream(outFile).use { fos ->
                pdfDoc.writeTo(fos)
            }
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
