package com.saber.android.core.pdf

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Verifies 100% offline Word (.docx) and PowerPoint (.pptx) import into multi-page PDF files.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], manifest = Config.NONE)
class OfficeDocumentImporterTest {

    @Test
    fun importsRealDocxWithHeadingsBulletsVietnameseAndTable() = runBlocking {
        val context: Context = ApplicationProvider.getApplicationContext()
        val importer = OfficeDocumentImporter(context)

        val docxBytes = buildZip(
            "word/document.xml" to """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                  <w:body>
                    <w:p>
                      <w:pPr><w:pStyle w:val="Heading1"/></w:pPr>
                      <w:r><w:t>Bài Giảng Giải Tích III</w:t></w:r>
                    </w:p>
                    <w:p>
                      <w:r><w:t>Đây là tài liệu Word mẫu với tiếng Việt đầy đủ dấu để kiểm tra nhập offline.</w:t></w:r>
                    </w:p>
                    <w:p>
                      <w:pPr><w:numPr><w:ilvl w:val="0"/></w:numPr></w:pPr>
                      <w:r><w:t>Ý chính thứ nhất: Tích phân đường loại 2</w:t></w:r>
                    </w:p>
                    <w:tbl>
                      <w:tr>
                        <w:tc><w:p><w:r><w:t>Chủ đề</w:t></w:r></w:p></w:tc>
                        <w:tc><w:p><w:r><w:t>Trạng thái</w:t></w:r></w:p></w:tc>
                      </w:tr>
                      <w:tr>
                        <w:tc><w:p><w:r><w:t>Định lý Green</w:t></w:r></w:p></w:tc>
                        <w:tc><w:p><w:r><w:t>Đã ôn tập</w:t></w:r></w:p></w:tc>
                      </w:tr>
                    </w:tbl>
                  </w:body>
                </w:document>
            """.trimIndent().toByteArray(),
        )

        val result = importer.importOfficeBytes(docxBytes, "BaiGiang.docx")
        assertTrue(File(result.localPath).exists())
        assertTrue(File(result.localPath).length() > 500)
        assertTrue(result.pageCount >= 1)
        assertEquals(1000f, result.pageSizes.first().first, 1f)
    }

    @Test
    fun importsRealPptxWidescreenMultiSlideDeck() = runBlocking {
        val context: Context = ApplicationProvider.getApplicationContext()
        val importer = OfficeDocumentImporter(context)

        val pptxBytes = buildZip(
            "ppt/presentation.xml" to """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <p:presentation xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">
                  <p:sldSz cx="12192000" cy="6858000"/>
                </p:presentation>
            """.trimIndent().toByteArray(),
            "ppt/slides/slide1.xml" to """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                       xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
                  <p:cSld>
                    <p:spTree>
                      <p:sp>
                        <p:nvSpPr><p:nvPr><p:ph type="ctrTitle"/></p:nvPr></p:nvSpPr>
                        <p:txBody><a:p><a:r><a:t>Saber Native Android Architecture</a:t></a:r></a:p></p:txBody>
                      </p:sp>
                      <p:sp>
                        <p:nvSpPr><p:nvPr><p:ph type="subTitle"/></p:nvPr></p:nvSpPr>
                        <p:txBody><a:p><a:r><a:t>100% Offline PPTX Annotation</a:t></a:r></a:p></p:txBody>
                      </p:sp>
                    </p:spTree>
                  </p:cSld>
                </p:sld>
            """.trimIndent().toByteArray(),
            "ppt/slides/slide2.xml" to """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                       xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
                  <p:cSld>
                    <p:bg><p:bgPr><a:solidFill><a:srgbClr val="F4F6FA"/></a:solidFill></p:bgPr></p:bg>
                    <p:spTree>
                      <p:sp>
                        <p:nvSpPr><p:nvPr><p:ph type="title"/></p:nvPr></p:nvSpPr>
                        <p:txBody><a:p><a:r><a:t>Key Performance Metrics</a:t></a:r></a:p></p:txBody>
                      </p:sp>
                      <p:sp>
                        <p:txBody>
                          <a:p><a:r><a:t>Razor-sharp vector strokes at 400% zoom</a:t></a:r></a:p>
                          <a:p><a:r><a:t>Continuous multi-page scroll with fling physics</a:t></a:r></a:p>
                        </p:txBody>
                      </p:sp>
                    </p:spTree>
                  </p:cSld>
                </p:sld>
            """.trimIndent().toByteArray(),
        )

        val result = importer.importOfficeBytes(pptxBytes, "ArchitectureDeck.pptx")
        assertTrue(File(result.localPath).exists())
        assertTrue(File(result.localPath).length() > 500)
        assertEquals(2, result.pageCount)
        assertEquals(2, result.pageSizes.size)
        // Verify landscape 16:9 slide proportions (width > height)
        assertTrue(result.pageSizes.first().first > result.pageSizes.first().second)
    }

    private fun buildZip(vararg entries: Pair<String, ByteArray>): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            for ((name, data) in entries) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(data)
                zos.closeEntry()
            }
        }
        return baos.toByteArray()
    }
}
