package com.yueye.reader.core

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PdfBoxTextPagesTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun pdfBoxTextAndEmbeddedImagePreserveTwentyChaptersAndPageOrder() {
        val expectedPages = ArrayList<String>()
        repeat(19) { index ->
            expectedPages += "Chapter " + (index + 1) + " Title\nBody " + (index + 1)
        }
        expectedPages += "Chapter 20 Title\nBody 20\nChapter 19 continues"
        expectedPages += "Chapter 2 Across Pages\nContinuation"
        expectedPages += ""
        val pdf = samplePdf(expectedPages)
        pdf.inputStream().use { input -> PDDocument.load(input).use { document ->
            assertEquals(22, document.numberOfPages)
            assertEquals(2, document.pages.flatMap { it.resources.xObjectNames.toList() }.size)
            val extracted = PdfTextPages.extract(document)
            assertEquals(expectedPages.size, extracted.size)
            extracted.forEachIndexed { index, text ->
                expectedPages[index].lineSequence().filter { it.isNotBlank() }.forEach {
                    assertTrue("page " + index + " missing " + it, text.contains(it))
                }
            }
            assertTrue(extracted[19].trim().endsWith("Chapter 19 continues"))
            val parsed = PdfPages.markdown(extracted).byteInputStream().use {
                BookParser.parse(it, "pdf-rendered.md", "Test", temporary.newFolder())
            }
            assertEquals(22, parsed.images.size)
            // Standard Helvetica cannot encode the Chinese chapter headings. This real
            // PDFBox fixture verifies extracted text and page order; PdfPagesTest covers
            // Chinese chapter detection with the same Markdown/BookParser path.
            assertEquals(1, parsed.chapters.size)
            assertEquals("Test", parsed.chapters.single().title)
            assertEquals(0, parsed.chapters.single().index)
            val imageBlocks = parsed.blocks.filter { it.kind == BlockKind.IMAGE }
            assertEquals((0..21).map { PdfPages.pagePath(it + 1) }, imageBlocks.map { it.imagePath })
        } }
    }

    @Test fun extractionRejectsExcessPagesAndCancellation() {
        PDDocument().use { document ->
            repeat(PdfPages.MAX_PAGES + 1) { document.addPage(PDPage()) }
            assertThrows(IllegalArgumentException::class.java) { PdfTextPages.extract(document) }
        }
        PDDocument().use { document ->
            document.addPage(PDPage())
            assertThrows(kotlinx.coroutines.CancellationException::class.java) {
                PdfTextPages.extract(document) { true }
            }
        }
    }

    private fun samplePdf(pages: List<String>): File {
        val file = temporary.newFile("sample.pdf")
        PDDocument().use { document ->
            pages.forEachIndexed { index, text ->
                val page = PDPage(PDRectangle.A4)
                document.addPage(page)
                PDPageContentStream(document, page).use { stream ->
                    stream.beginText()
                    stream.setFont(PDType1Font.HELVETICA, 12f)
                    stream.newLineAtOffset(40f, 780f)
                    text.lineSequence().forEach { line ->
                        stream.showText(line)
                        stream.newLineAtOffset(0f, -18f)
                    }
                    stream.endText()
                    if (index == 0 || index == 19) {
                        val redPixel = ByteArray(16 * 16 * 3) { index ->
                            if (index % 3 == 0) 0xff.toByte() else 0
                        }
                        val embedded = PDImageXObject(
                            document, redPixel.inputStream(), COSName.FLATE_DECODE, 16, 16, 8, PDDeviceRGB.INSTANCE
                        )
                        stream.drawImage(embedded, 300f, 600f, 80f, 80f)
                    }
                }
            }
            document.save(file)
        }
        return file
    }
}
