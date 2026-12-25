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
        val target = noteFile(document.id)
        val tmp = File(notesDir, "${document.id}.saber.json.tmp")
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
            val doc = Sbn2Codec.readSbn2(bytes, noteId = noteId, title = title)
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

        // Subtle template lines
        val guidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x30358DF1
            strokeWidth = 1f
        }
        val stepY = (firstPage.lineSpacing * scaleY).coerceAtLeast(10f)
        when (firstPage.paperTemplate) {
            PaperTemplate.RULED, PaperTemplate.COLLEGE_LTR, PaperTemplate.COLLEGE_RTL,
            PaperTemplate.CORNELL_A, PaperTemplate.CORNELL_B -> {
                var y = stepY * 2f
                while (y < thumbHeight) {
                    canvas.drawLine(0f, y, thumbWidth.toFloat(), y, guidePaint)
                    y += stepY
                }
            }
            PaperTemplate.GRID, PaperTemplate.ENGINEERING_GRID -> {
                var y = stepY
                while (y < thumbHeight) {
                    canvas.drawLine(0f, y, thumbWidth.toFloat(), y, guidePaint)
                    y += stepY
                }
                var x = stepY
                while (x < thumbWidth) {
                    canvas.drawLine(x, 0f, x, thumbHeight.toFloat(), guidePaint)
                    x += stepY
                }
            }
            PaperTemplate.DOT -> {
                var y = stepY
                while (y < thumbHeight) {
                    var x = stepY
                    while (x < thumbWidth) {
                        canvas.drawCircle(x, y, 1.2f, guidePaint)
                        x += stepY
                    }
                    y += stepY
                }
            }
            else -> Unit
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
