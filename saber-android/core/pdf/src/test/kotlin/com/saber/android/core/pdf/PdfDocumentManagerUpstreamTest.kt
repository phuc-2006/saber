package com.saber.android.core.pdf

import android.content.Context
import androidx.core.net.toUri
import androidx.test.core.app.ApplicationProvider
import com.saber.android.core.model.NoteDocument
import com.saber.android.core.model.NotePage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Upstream regressions verifiable on the JVM:
 *  #1520 export must fail loudly instead of silently writing blank
 *        pages when a stored PDF background cannot be rendered.
 *
 * #1645 (single-file storage) and #1617 (zoom-scaled rendering) need a
 * real PdfRenderer, which Robolectric's shadow does not provide for
 * these fixtures (pageCount reads back 0). They are covered by
 * instrumented journeys in app/src/androidTest instead.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], manifest = Config.NONE)
class PdfDocumentManagerUpstreamTest {

    @Test
    fun exportFailsLoudlyWhenBackgroundMissing_upstream1520() = runBlocking {
        val context: Context = ApplicationProvider.getApplicationContext()
        val manager = PdfDocumentManager(context)
        val doc = NoteDocument(
            id = "export-missing-bg",
            title = "Missing BG Export",
            pdfSourcePath = File(context.filesDir, "pdfs/does-not-exist.pdf").absolutePath,
            pages = listOf(
                NotePage(index = 0, width = 1000f, height = 1294f, pdfPageIndex = 0),
                NotePage(index = 1, width = 1000f, height = 1294f, pdfPageIndex = 1),
            ),
        )
        var threw = false
        try {
            manager.exportNoteToPdf(doc)
        } catch (e: Exception) {
            threw = true
        }
        assertTrue(
            "Export with an unrenderable PDF background must fail loudly, not write blank pages",
            threw,
        )
        val exported = File(context.cacheDir, "exports/Missing_BG_Export.pdf")
        if (exported.exists()) {
            assertEquals(
                "A failed export must not leave a partial/blank PDF behind",
                0L, exported.length(),
            )
        }
    }

    @Test
    fun importCopiesSourceExactlyOnce_upstream1645() = runBlocking {
        val context: Context = ApplicationProvider.getApplicationContext()
        val manager = PdfDocumentManager(context)
        val fixture = File("src/test/resources/upstream-multipage.pdf")
        assertTrue("fixture missing: ${fixture.absolutePath}", fixture.exists())
        val src = File.createTempFile("upstream-src", ".pdf").apply {
            writeBytes(fixture.readBytes())
        }
        val before = File(context.filesDir, "pdfs").listFiles().orEmpty().size
        // importPdfFromUri copies once, then inspects. Even if the
        // Robolectric PdfRenderer shadow cannot count pages, the copy
        // itself must happen exactly once with identical bytes.
        runCatching { manager.importPdfFromUri(src.toUri()) }
        val pdfs = File(context.filesDir, "pdfs").listFiles().orEmpty()
        assertEquals(before + 1, pdfs.size)
        val copied = pdfs.maxByOrNull { it.lastModified() }!!
        assertEquals(src.length(), copied.length())
    }
    // Upstream #1516/#1266: inspect sizing must be O(1) in page count
    // (first page stands in for all) and never produce an empty list.
    @Test
    fun pageSizesForScalesWithoutOpeningEveryPage() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val manager = PdfDocumentManager(context)
        val sizes = manager.pageSizesFor(750, 612f, 792f)
        assertEquals(750, sizes.size)
        assertEquals(1000f, sizes.first().first, 0.001f)
        assertEquals(792f * 1000f / 612f, sizes.first().second, 0.001f)
        assertEquals(1, manager.pageSizesFor(0, 612f, 792f).size)
    }

    // Upstream #1780: PNG export must produce a real PNG file on disk.
    @Test
    fun exportPageBitmapToPngWritesPngFile() = runBlocking {
        val context: Context = ApplicationProvider.getApplicationContext()
        val manager = PdfDocumentManager(context)
        val bmp = android.graphics.Bitmap.createBitmap(64, 48, android.graphics.Bitmap.Config.ARGB_8888)
        bmp.eraseColor(android.graphics.Color.WHITE)
        val doc = NoteDocument(
            id = "png-export",
            title = "PNG Export",
            pages = listOf(NotePage(index = 0, width = 1000f, height = 1294f)),
        )
        val out = manager.exportPageBitmapToPng(doc, 0, bmp)
        assertTrue(out.exists() && out.length() > 0)
        val decoded = android.graphics.BitmapFactory.decodeFile(out.absolutePath)
        assertTrue(decoded != null && decoded.width == 64 && decoded.height == 48)
    }
    // Upstream #1672: export decode must downsample large images.
    @Test
    fun sampleSizeForBoundsDecodedImage() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val manager = PdfDocumentManager(context)
        assertEquals(1, manager.sampleSizeFor(400, 300, 400, 300))
        assertEquals(8, manager.sampleSizeFor(4000, 3000, 500, 375))
        assertEquals(16, manager.sampleSizeFor(8000, 6000, 500, 375))
        assertEquals(1, manager.sampleSizeFor(0, 0, 100, 100))
    }
}
