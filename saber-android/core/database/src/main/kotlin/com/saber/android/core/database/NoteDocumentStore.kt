package com.saber.android.core.database

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.LruCache
import com.saber.android.core.model.NoteDocument
import com.saber.android.core.model.PaperTemplate
import com.saber.android.core.model.ToolType
import com.saber.android.core.sbncodec.Sbn2Codec
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Atomic off-main-thread storage for [NoteDocument] files and async LRU-cached note thumbnails.
 * Eliminates all synchronous disk I/O during Home scrolling.
 */
@Singleton
class NoteDocumentStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val notesDir: File get() = File(context.filesDir, "notes").apply { mkdirs() }
    private val thumbsDir: File get() = File(context.filesDir, "thumbnails").apply { mkdirs() }
    private val exportsDir: File get() = File(context.cacheDir, "exports").apply { mkdirs() }

    private val thumbnailMemCache = object : LruCache<String, Bitmap>(16 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    private fun noteFile(noteId: String): File = File(notesDir, "$noteId.saber.json")
    private fun thumbFile(noteId: String): File = File(thumbsDir, "$noteId.jpg")

    suspend fun saveDocument(document: NoteDocument): String? = withContext(Dispatchers.IO) {
        // Resolve the directory once and create it immediately before
        // writing. Resolving notesDir twice raced with external cleanup
        // (test teardown deleting files/notes/) and produced ENOENT on
        // the .tmp file even though the getter calls mkdirs().
        val dir = notesDir
        val target = File(dir, "${document.id}.saber.json")
        val tmp = File(dir, "${document.id}.saber.json.tmp")
        tmp.writeText(json.encodeToString(document))
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
        renderAndCacheThumbnail(document)
    }

    suspend fun loadDocument(noteId: String): NoteDocument? = withContext(Dispatchers.IO) {
        val file = noteFile(noteId)
        if (!file.exists()) return@withContext null
        runCatching { json.decodeFromString<NoteDocument>(file.readText()) }.getOrNull()
    }

    suspend fun deleteDocumentFiles(noteId: String) = withContext(Dispatchers.IO) {
        noteFile(noteId).delete()
        thumbFile(noteId).delete()
        thumbnailMemCache.remove(noteId)
    }

    suspend fun loadThumbnailBitmap(noteId: String): Bitmap? = withContext(Dispatchers.IO) {
        thumbnailMemCache.get(noteId)?.let { return@withContext it }
        val file = thumbFile(noteId)
        if (!file.exists()) return@withContext null
        val bmp = BitmapFactory.decodeFile(file.absolutePath) ?: return@withContext null
        thumbnailMemCache.put(noteId, bmp)
        bmp
    }

    suspend fun exportToSbn2File(document: NoteDocument): File = withContext(Dispatchers.IO) {
        val safeName = document.title.replace(Regex("[^a-zA-Z0-9._\\- ]"), "_").ifBlank { document.id }
        val out = File(exportsDir, "$safeName.sbn2")
        out.writeBytes(Sbn2Codec.writeSbn2(document))
        out
    }

    suspend fun importFromSbn2Bytes(bytes: ByteArray, noteId: String, title: String): NoteDocument =
        withContext(Dispatchers.IO) {
            val isZipArchive = bytes.size >= 4 &&
                bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte() &&
                bytes[2] == 3.toByte() && bytes[3] == 4.toByte()
            val doc = if (isZipArchive) {
                Sbn2Codec.readSba(bytes, noteId = noteId, title = title)
            } else {
                Sbn2Codec.readSbn2(bytes, noteId = noteId, title = title)
            }
            saveDocument(doc)
            doc
        }

    private fun renderAndCacheThumbnail(document: NoteDocument): String? {
        val firstPage = document.pages.firstOrNull() ?: return null
        val thumbWidth = 360
        val aspect = (firstPage.height / firstPage.width).coerceIn(0.6f, 1.8f)
        val thumbHeight = (thumbWidth * aspect).toInt().coerceAtLeast(200)
        val bmp = Bitmap.createBitmap(thumbWidth, thumbHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val scaleX = thumbWidth / firstPage.width
        val scaleY = thumbHeight / firstPage.height

        // Paper background
        canvas.drawColor(firstPage.backgroundColorArgb.toInt())

        // Crisp template lines for all 13 paper styles
        val guidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x38358DF1
            strokeWidth = 1f
            style = Paint.Style.STROKE
        }
        val marginPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x55E53838
            strokeWidth = 1.2f
            style = Paint.Style.STROKE
        }
        val stepY = (firstPage.lineSpacing * scaleY).coerceAtLeast(10f)
        when (firstPage.paperTemplate) {
            PaperTemplate.BLANK -> Unit
            PaperTemplate.RULED, PaperTemplate.NARROW_RULED -> {
                val rStep = if (firstPage.paperTemplate == PaperTemplate.NARROW_RULED) (stepY * 0.72f).coerceAtLeast(8f) else stepY
                var y = rStep * 2f
                while (y < thumbHeight) {
                    canvas.drawLine(14f, y, thumbWidth - 14f, y, guidePaint)
                    y += rStep
                }
            }
            PaperTemplate.COLLEGE_LTR, PaperTemplate.COLLEGE_RTL -> {
                var y = stepY * 2f
                while (y < thumbHeight) {
                    canvas.drawLine(0f, y, thumbWidth.toFloat(), y, guidePaint)
                    y += stepY
                }
                val mx = if (firstPage.paperTemplate == PaperTemplate.COLLEGE_LTR) thumbWidth * 0.16f else thumbWidth * 0.84f
                canvas.drawLine(mx, 0f, mx, thumbHeight.toFloat(), marginPaint)
            }
            PaperTemplate.CORNELL_A, PaperTemplate.CORNELL_B -> {
                val headerY = thumbHeight * 0.14f
                val summaryY = thumbHeight * 0.78f
                val cueX = if (firstPage.paperTemplate == PaperTemplate.CORNELL_A) thumbWidth * 0.30f else thumbWidth * 0.70f
                canvas.drawLine(14f, headerY, thumbWidth - 14f, headerY, marginPaint)
                canvas.drawLine(cueX, headerY, cueX, summaryY, marginPaint)
                canvas.drawLine(14f, summaryY, thumbWidth - 14f, summaryY, marginPaint)
                val sx = if (firstPage.paperTemplate == PaperTemplate.CORNELL_A) cueX + 4f else 14f
                val ex = if (firstPage.paperTemplate == PaperTemplate.CORNELL_A) thumbWidth - 14f else cueX - 4f
                var y = headerY + stepY
                while (y < summaryY) {
                    canvas.drawLine(sx, y, ex, y, guidePaint)
                    y += stepY
                }
            }
            PaperTemplate.CHECKLIST -> {
                var y = stepY * 2f
                while (y < thumbHeight - 12f) {
                    canvas.drawRect(16f, y - 6f, 22f, y, guidePaint)
                    canvas.drawLine(28f, y, thumbWidth - 14f, y, guidePaint)
                    y += stepY
                }
            }
            PaperTemplate.WEEKLY_PLANNER -> {
                val gap = 8f
                val cw = (thumbWidth - 28f - gap) / 2f
                val ch = (thumbHeight - 40f - gap * 3f) / 4f
                for (r in 0..3) {
                    for (c in 0..1) {
                        val lx = 14f + c * (cw + gap)
                        val ty = 24f + r * (ch + gap)
                        canvas.drawRect(lx, ty, lx + cw, ty + ch, guidePaint)
                    }
                }
            }
            PaperTemplate.GRID, PaperTemplate.ENGINEERING_GRID -> {
                val gStep = if (firstPage.paperTemplate == PaperTemplate.ENGINEERING_GRID) (stepY * 0.7f).coerceAtLeast(8f) else stepY
                var y = gStep
                while (y < thumbHeight) {
                    canvas.drawLine(0f, y, thumbWidth.toFloat(), y, guidePaint)
                    y += gStep
                }
                var x = gStep
                while (x < thumbWidth) {
                    canvas.drawLine(x, 0f, x, thumbHeight.toFloat(), guidePaint)
                    x += gStep
                }
            }
            PaperTemplate.DOT -> {
                val dotPaint = Paint(guidePaint).apply { style = Paint.Style.FILL }
                var y = stepY
                while (y < thumbHeight) {
                    var x = stepY
                    while (x < thumbWidth) {
                        canvas.drawCircle(x, y, 1.3f, dotPaint)
                        x += stepY
                    }
                    y += stepY
                }
            }
            PaperTemplate.HEXAGONAL_GRID -> {
                val r = (stepY * 0.9f).coerceAtLeast(11f)
                val dx = r * 1.5f
                val dy = r * 1.732f
                val hexPath = Path()
                var col = 0
                var cx = 0f
                while (cx < thumbWidth + r) {
                    var cy = if (col % 2 == 0) 0f else dy * 0.5f
                    while (cy < thumbHeight + r) {
                        hexPath.reset()
                        for (i in 0 until 6) {
                            val angle = Math.toRadians(60.0 * i)
                            val px = (cx + r * kotlin.math.cos(angle)).toFloat()
                            val py = (cy + r * kotlin.math.sin(angle)).toFloat()
                            if (i == 0) hexPath.moveTo(px, py) else hexPath.lineTo(px, py)
                        }
                        hexPath.close()
                        canvas.drawPath(hexPath, guidePaint)
                        cy += dy
                    }
                    cx += dx
                    col++
                }
            }
            PaperTemplate.ISOMETRIC_GRID -> {
                val isoStep = (stepY * 1.15f).coerceAtLeast(14f)
                var x = 0f
                while (x <= thumbWidth) {
                    canvas.drawLine(x, 0f, x, thumbHeight.toFloat(), guidePaint)
                    x += isoStep
                }
                val slope = 0.57735f
                val dy = isoStep * 2f * slope
                var y = -thumbWidth * slope
                while (y < thumbHeight + thumbWidth * slope) {
                    canvas.drawLine(0f, y, thumbWidth.toFloat(), y + thumbWidth * slope, guidePaint)
                    canvas.drawLine(0f, y + thumbWidth * slope, thumbWidth.toFloat(), y, guidePaint)
                    y += dy
                }
            }
            PaperTemplate.MUSIC_SCORE, PaperTemplate.GUITAR_TABLATURE -> {
                val lineCount = if (firstPage.paperTemplate == PaperTemplate.MUSIC_SCORE) 5 else 6
                val lineGap = 6.5f
                var top = 28f
                while (top + lineGap * lineCount < thumbHeight - 16f) {
                    for (i in 0 until lineCount) {
                        val y = top + i * lineGap
                        canvas.drawLine(14f, y, thumbWidth - 14f, y, guidePaint)
                    }
                    top += lineGap * (lineCount - 1) + 28f
                }
            }
        }

        // Tables preview
        for (table in firstPage.tables) {
            val l = table.x * scaleX
            val t = table.y * scaleY
            val r = (table.x + table.width) * scaleX
            val b = (table.y + table.height) * scaleY
            canvas.drawRect(l, t, r, b, guidePaint)
        }

        // Strokes preview
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val path = Path()
        for (stroke in firstPage.strokes) {
            if (stroke.points.isEmpty()) continue
            strokePaint.color = stroke.colorArgb.toInt()
            strokePaint.alpha = if (stroke.toolType == ToolType.HIGHLIGHTER) 90 else 255
            strokePaint.strokeWidth = (stroke.size * scaleX).coerceAtLeast(1.2f)
            path.reset()
            val first = stroke.points.first()
            path.moveTo(first.x * scaleX, first.y * scaleY)
            for (i in 1 until stroke.points.size) {
                val p = stroke.points[i]
                path.lineTo(p.x * scaleX, p.y * scaleY)
            }
            if (stroke.points.size == 1) {
                canvas.drawPoint(first.x * scaleX, first.y * scaleY, strokePaint)
            } else {
                canvas.drawPath(path, strokePaint)
            }
        }

        val outFile = thumbFile(document.id)
        FileOutputStream(outFile).use { fos ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 86, fos)
        }
        thumbnailMemCache.put(document.id, bmp)
        return outFile.absolutePath
    }
}
