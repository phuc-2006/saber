package com.saber.android.core.sbncodec

import com.saber.android.core.model.InkStroke
import com.saber.android.core.model.NoteDocument
import com.saber.android.core.model.NotePage
import com.saber.android.core.model.PaperTemplate
import com.saber.android.core.model.StrokePoint
import com.saber.android.core.model.ToolType
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Sbn2CodecTest {

    @Test
    fun bsonCodecRoundTripsAllSupportedTypes() {
        val binaryPayload = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12)
        val input = linkedMapOf<String, Any?>(
            "doubleVal" to 3.14159,
            "stringVal" to "Xin chào Saber Native!",
            "boolTrue" to true,
            "boolFalse" to false,
            "int32Val" to 42,
            "int64Val" to 9_000_000_000L,
            "nullVal" to null,
            "binVal" to BsonCodec.BsonBinary(0x00, binaryPayload),
            "nested" to linkedMapOf<String, Any?>("k" to "v", "n" to 7),
            "array" to listOf("a", 123, false, linkedMapOf<String, Any?>("x" to 1.5)),
        )

        val encoded = BsonCodec.encodeDocument(input)
        val decoded = BsonCodec.decodeDocument(encoded)

        assertEquals(3.14159, decoded["doubleVal"] as Double, 1e-6)
        assertEquals("Xin chào Saber Native!", decoded["stringVal"])
        assertEquals(true, decoded["boolTrue"])
        assertEquals(false, decoded["boolFalse"])
        assertEquals(42, decoded["int32Val"])
        assertEquals(9_000_000_000L, decoded["int64Val"])
        assertEquals(null, decoded["nullVal"])
        val decodedBin = decoded["binVal"] as BsonCodec.BsonBinary
        assertArrayEquals(binaryPayload, decodedBin.data)
        @Suppress("UNCHECKED_CAST")
        val nested = decoded["nested"] as Map<String, Any?>
        assertEquals("v", nested["k"])
        assertEquals(7, nested["n"])
        val array = decoded["array"] as List<*>
        assertEquals(4, array.size)
        assertEquals("a", array[0])
        assertEquals(123, array[1])
        assertEquals(false, array[2])
    }

    @Test
    fun sbn2AndSbaRoundTripPreservesPagesStrokesAndMetadata() {
        val original = NoteDocument(
            id = "doc-roundtrip-1",
            title = "Physics Notes",
            lastViewedPageIndex = 1,
            pages = listOf(
                NotePage(
                    index = 0,
                    width = 1000f,
                    height = 1414f,
                    paperTemplate = PaperTemplate.GRID,
                    backgroundColorArgb = 0xFFFCFCFC,
                    lineSpacing = 40f,
                    lineThickness = 2f,
                    strokes = listOf(
                        InkStroke(
                            id = "s1",
                            pageIndex = 0,
                            toolType = ToolType.FOUNTAIN_PEN,
                            colorArgb = 0xFF358DF1,
                            size = 4.5f,
                            pressureEnabled = true,
                            points = listOf(
                                StrokePoint(10f, 20f, 0.3f),
                                StrokePoint(50.5f, 80.25f, 0.7f),
                                StrokePoint(120f, 140f, 0.9f),
                            ),
                        ),
                        InkStroke(
                            id = "s2",
                            pageIndex = 0,
                            toolType = ToolType.HIGHLIGHTER,
                            colorArgb = 0xFFFFE047,
                            size = 24f,
                            opacity = 0.38f,
                            pressureEnabled = false,
                            points = listOf(
                                StrokePoint(100f, 200f, 0.5f),
                                StrokePoint(400f, 200f, 0.5f),
                            ),
                        ),
                    ),
                ),
                NotePage(
                    index = 1,
                    width = 1000f,
                    height = 1414f,
                    paperTemplate = PaperTemplate.GRID,
                    backgroundColorArgb = 0xFFFCFCFC,
                    strokes = listOf(
                        InkStroke(
                            id = "s3",
                            pageIndex = 1,
                            toolType = ToolType.PENCIL,
                            colorArgb = 0xFF222222,
                            size = 3f,
                            points = listOf(
                                StrokePoint(15f, 25f, 0.6f),
                                StrokePoint(95f, 125f, 0.4f),
                            ),
                        ),
                    ),
                ),
            ),
        )

        val sbnBytes = Sbn2Codec.writeSbn2(original)
        val decoded = Sbn2Codec.readSbn2(sbnBytes, noteId = original.id, title = original.title)

        assertEquals(2, decoded.pages.size)
        assertEquals(1, decoded.lastViewedPageIndex)
        assertEquals(PaperTemplate.GRID, decoded.pages[0].paperTemplate)
        assertEquals(2, decoded.pages[0].strokes.size)
        assertEquals(1, decoded.pages[1].strokes.size)

        val s1 = decoded.pages[0].strokes[0]
        assertEquals(ToolType.FOUNTAIN_PEN, s1.toolType)
        assertEquals(0xFF358DF1, s1.colorArgb)
        assertEquals(4.5f, s1.size, 0.01f)
        assertEquals(3, s1.points.size)
        assertEquals(50.5f, s1.points[1].x, 0.01f)
        assertEquals(80.25f, s1.points[1].y, 0.01f)
        assertEquals(0.7f, s1.points[1].pressure, 0.01f)

        val s2 = decoded.pages[0].strokes[1]
        assertEquals(ToolType.HIGHLIGHTER, s2.toolType)
        assertEquals(0xFFFFE047, s2.colorArgb)

        val s3 = decoded.pages[1].strokes[0]
        assertEquals(ToolType.PENCIL, s3.toolType)

        // Verify .sba ZIP archive round-trip
        val sbaBytes = Sbn2Codec.writeSba(original)
        val fromSba = Sbn2Codec.readSba(sbaBytes, noteId = original.id, title = original.title)
        assertEquals(decoded.pages.size, fromSba.pages.size)
        assertEquals(decoded.pages[0].strokes.size, fromSba.pages[0].strokes.size)
        assertEquals(decoded.pages[1].strokes.size, fromSba.pages[1].strokes.size)
    }

    @Test
    fun parsesAndRoundTripsRealFlutterSaberSbn2SampleFiles() {
        val examplesDir = listOf(
            File("../../../test/sbn_examples"),
            File("../../test/sbn_examples"),
            File("../test/sbn_examples"),
            File("/home/antigravity/phuc-2006/saber/test/sbn_examples"),
        ).firstOrNull { it.isDirectory }

        assertNotNull("Expected real Saber .sbn2 examples directory to exist", examplesDir)
        val sampleFiles = examplesDir!!.listFiles { f -> f.isFile && f.name.endsWith(".sbn2") }
            ?.sortedBy { it.name }
            .orEmpty()
        assertTrue("Expected at least 5 real .sbn2 files", sampleFiles.size >= 5)

        var totalStrokesVerified = 0
        for (file in sampleFiles) {
            val rawBytes = file.readBytes()
            val doc = Sbn2Codec.readSbn2(rawBytes, title = file.nameWithoutExtension)
            assertTrue("${file.name} should have >= 1 page", doc.pages.isNotEmpty())

            val strokesInFile = doc.pages.sumOf { it.strokes.size }
            totalStrokesVerified += strokesInFile

            // Re-encode and re-read to guarantee lossless stroke/page preservation
            val reencoded = Sbn2Codec.writeSbn2(doc)
            val reparsed = Sbn2Codec.readSbn2(reencoded, title = doc.title)
            assertEquals("Page count mismatch for ${file.name}", doc.pages.size, reparsed.pages.size)
            doc.pages.forEachIndexed { idx, originalPage ->
                val newPage = reparsed.pages[idx]
                assertEquals(
                    "Stroke count mismatch on page $idx of ${file.name}",
                    originalPage.strokes.size,
                    newPage.strokes.size,
                )
                originalPage.strokes.zip(newPage.strokes).forEach { (origS, newS) ->
                    assertEquals(origS.points.size, newS.points.size)
                    assertEquals(origS.colorArgb, newS.colorArgb)
                    assertEquals(origS.size, newS.size, 0.01f)
                    if (origS.points.isNotEmpty()) {
                        assertEquals(origS.points.first().x, newS.points.first().x, 0.01f)
                        assertEquals(origS.points.first().y, newS.points.first().y, 0.01f)
                    }
                }
            }
        }
        assertTrue("Expected real .sbn2 samples to contain strokes", totalStrokesVerified > 0)
    }
}
