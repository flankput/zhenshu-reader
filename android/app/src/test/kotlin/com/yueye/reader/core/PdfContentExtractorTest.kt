package com.yueye.reader.core

import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import org.junit.Assert.*
import org.junit.Test

class PdfContentExtractorTest {
    private fun rgbImage(document: PDDocument, width: Int, height: Int, r: Int, g: Int, b: Int): PDImageXObject {
        val raw = ByteArray(width * height * 3)
        for (i in 0 until width * height) {
            raw[i * 3] = r.toByte()
            raw[i * 3 + 1] = g.toByte()
            raw[i * 3 + 2] = b.toByte()
        }
        return PDImageXObject(document, raw.inputStream(), COSName.FLATE_DECODE, width, height, 8, PDDeviceRGB.INSTANCE)
    }

    @Test fun `extracts text sorted by visual position and image coordinates in top-down order`() {
        PDDocument().use { document ->
            val page = PDPage(PDRectangle.A4)
            document.addPage(page)
            val illustration = rgbImage(document, 120, 80, 200, 40, 40)
            PDPageContentStream(document, page).use { stream ->
                // Draw bottom text FIRST in PDF stream, then top text, to verify sortByPosition = true
                stream.beginText()
                stream.setFont(PDType1Font.HELVETICA, 12f)
                stream.newLineAtOffset(72f, 200f)
                stream.showText("Bottom paragraph after image.")
                stream.endText()

                stream.beginText()
                stream.setFont(PDType1Font.HELVETICA, 12f)
                stream.newLineAtOffset(72f, 750f)
                stream.showText("Top paragraph before image.")
                stream.endText()

                // Draw image between top (y=750) and bottom (y=200): PDF bottom-left y=400, height=160 -> top-down yTop ~ 282, yBottom ~ 442
                stream.drawImage(illustration, 100f, 400f, 240f, 160f)
            }
            val extracted = PdfContentExtractor.extractPages(document)
            assertEquals(1, extracted.size)
            val rawPage = extracted.single()
            assertEquals(2, rawPage.lines.size)
            assertEquals("Top paragraph before image.", rawPage.lines[0].text.trim())
            assertEquals("Bottom paragraph after image.", rawPage.lines[1].text.trim())
            assertTrue(rawPage.lines[0].yTop < rawPage.lines[1].yTop)

            assertEquals(1, rawPage.images.size)
            val img = rawPage.images.single()
            assertEquals(120, img.pixelWidth)
            assertEquals(80, img.pixelHeight)
            assertTrue("image should lie between top and bottom text", img.yTop > rawPage.lines[0].yBottom && img.yBottom < rawPage.lines[1].yTop)
            assertFalse(PdfContentExtractor.shouldFilterImage(img))
        }
    }

    @Test fun `extracts images nested inside PDFormXObject and filters tiny noise and repeated edge logos`() {
        PDDocument().use { document ->
            val logo = rgbImage(document, 64, 64, 30, 120, 90)
            val tinyNoise = rgbImage(document, 16, 16, 10, 10, 10)
            val realPhoto = rgbImage(document, 200, 150, 80, 90, 200)

            // Create a FormXObject containing realPhoto
            val form = PDFormXObject(document).apply {
                bBox = PDRectangle(0f, 0f, 200f, 150f)
                resources = com.tom_roush.pdfbox.pdmodel.PDResources()
            }
            PDPageContentStream(document, form, form.stream.createOutputStream()).use { formStream ->
                formStream.drawImage(realPhoto, 0f, 0f, 200f, 150f)
            }

            repeat(4) { pageIdx ->
                val page = PDPage(PDRectangle.A4)
                document.addPage(page)
                PDPageContentStream(document, page).use { stream ->
                    // Repeated small logo at top edge (top 12% of A4 height 842 => PDF y > 740)
                    stream.drawImage(logo, 40f, 770f, 40f, 40f)
                    // Tiny noise pixel
                    stream.drawImage(tinyNoise, 200f, 500f, 10f, 10f)
                    // Real photo inside form on page 0
                    if (pageIdx == 0) {
                        stream.saveGraphicsState()
                        stream.transform(com.tom_roush.pdfbox.util.Matrix.getTranslateInstance(100f, 350f))
                        stream.drawForm(form)
                        stream.restoreGraphicsState()
                    }
                }
            }

            val pages = PdfContentExtractor.extractPages(document)
            assertEquals(4, pages.size)
            val repeatedLogos = PdfContentExtractor.detectRepeatedEdgeLogos(pages)
            assertEquals(1, repeatedLogos.size)

            val page0Kept = pages[0].images.filterNot { PdfContentExtractor.shouldFilterImage(it) || it.contentHash in repeatedLogos }
            assertEquals(1, page0Kept.size)
            assertEquals(200, page0Kept.single().pixelWidth)
            assertEquals(150, page0Kept.single().pixelHeight)
        }
    }

    @Test fun `identifies scanned page with single full-page image for direct extraction`() {
        PDDocument().use { document ->
            val page = PDPage(PDRectangle.A4)
            document.addPage(page)
            val scan = rgbImage(document, 600, 840, 240, 240, 235)
            PDPageContentStream(document, page).use { stream ->
                stream.drawImage(scan, 0f, 0f, PDRectangle.A4.width, PDRectangle.A4.height)
            }
            val rawPage = PdfContentExtractor.extractPages(document).single()
            assertEquals(0, PdfTextReflow.effectiveCharCount(rawPage.lines))
            val fullScan = PdfContentExtractor.findSingleFullPageScanImage(rawPage)
            assertNotNull(fullScan)
            assertEquals(600, fullScan!!.pixelWidth)
        }
    }

    @Test fun `uniform background mask detector rejects solid white background and keeps varied photo`() {
        val pureWhite = IntArray(64) { 0xFFFFFFFF.toInt() }
        assertTrue(PdfContentExtractor.isUniformBackgroundMask(pureWhite))
        val varied = IntArray(64) { idx -> if (idx % 2 == 0) 0xFF203040.toInt() else 0xFFE0C0A0.toInt() }
        assertFalse(PdfContentExtractor.isUniformBackgroundMask(varied))
    }
}
