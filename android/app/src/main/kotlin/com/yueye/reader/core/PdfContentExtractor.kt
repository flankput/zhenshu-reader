package com.yueye.reader.core

import com.tom_roush.pdfbox.contentstream.PDFStreamEngine
import com.tom_roush.pdfbox.contentstream.operator.Operator
import com.tom_roush.pdfbox.contentstream.operator.state.Concatenate
import com.tom_roush.pdfbox.contentstream.operator.state.Restore
import com.tom_roush.pdfbox.contentstream.operator.state.Save
import com.tom_roush.pdfbox.contentstream.operator.state.SetGraphicsStateParameters
import com.tom_roush.pdfbox.contentstream.operator.state.SetMatrix
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImage
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDInlineImage
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import com.tom_roush.pdfbox.util.Matrix
import java.io.StringWriter
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Embedded image record extracted directly from a PDF content stream before disk persistence. */
data class RawPdfImage(
    val pageNumber: Int,
    val x: Float,
    val yTop: Float,
    val yBottom: Float,
    val displayWidth: Float,
    val displayHeight: Float,
    val pixelWidth: Int,
    val pixelHeight: Int,
    val pageWidth: Float,
    val pageHeight: Float,
    val contentHash: String,
    val isInline: Boolean,
    val pdImage: PDImage
) {
    val yMid: Float get() = (yTop + yBottom) / 2f
    val areaRatio: Float
        get() = if (pageWidth > 0f && pageHeight > 0f) (displayWidth * displayHeight) / (pageWidth * pageHeight) else 0f
}

data class RawPdfPage(
    val pageNumber: Int,
    val pageWidth: Float,
    val pageHeight: Float,
    val lines: List<PdfTextLine>,
    val images: List<RawPdfImage>
)

/**
 * Pure PDFBox-based text + embedded image extractor.
 * Works identically on JVM unit tests and Android runtime without requiring Android Bitmap during analysis.
 */
object PdfContentExtractor {
    const val MIN_IMAGE_PIXELS = 48
    const val MIN_IMAGE_DISPLAY_PT = 24f
    const val MAX_THIN_LINE_ASPECT = 15f
    const val MIN_FULL_PAGE_SCAN_AREA = 0.70f

    fun extractPages(document: PDDocument, isCancelled: () -> Boolean = { false }): List<RawPdfPage> {
        val count = document.numberOfPages
        require(count in 1..PdfPages.MAX_PAGES) { "PDF 页数必须在 1–${PdfPages.MAX_PAGES} 页之间" }
        val pages = ArrayList<RawPdfPage>(count)
        for (pageNumber in 1..count) {
            if (isCancelled()) throw kotlinx.coroutines.CancellationException("已取消 PDF 导入")
            val page = document.getPage(pageNumber - 1)
            val box = page.cropBox ?: page.mediaBox
            val pageWidth = box.width
            val pageHeight = box.height

            val textStripper = PositionedTextStripper(pageWidth, pageHeight).apply {
                sortByPosition = true
                startPage = pageNumber
                endPage = pageNumber
                lineSeparator = "\n"
                pageEnd = ""
            }
            textStripper.writeText(document, StringWriter())

            val imageEngine = EmbeddedImageEngine(page, pageNumber, box.lowerLeftX, box.lowerLeftY, pageWidth, pageHeight)
            runCatching { imageEngine.processPage(page) }

            pages += RawPdfPage(
                pageNumber = pageNumber,
                pageWidth = pageWidth,
                pageHeight = pageHeight,
                lines = textStripper.collectedLines,
                images = imageEngine.collectedImages
            )
        }
        return pages
    }

    fun shouldFilterImage(image: RawPdfImage): Boolean {
        if (image.pixelWidth < MIN_IMAGE_PIXELS || image.pixelHeight < MIN_IMAGE_PIXELS) return true
        if (image.displayWidth < MIN_IMAGE_DISPLAY_PT || image.displayHeight < MIN_IMAGE_DISPLAY_PT) return true
        val aspect = image.pixelWidth.toFloat() / image.pixelHeight.coerceAtLeast(1).toFloat()
        val minPx = min(image.pixelWidth, image.pixelHeight)
        val minPt = min(image.displayWidth, image.displayHeight)
        if ((aspect > MAX_THIN_LINE_ASPECT || aspect < 1f / MAX_THIN_LINE_ASPECT) && (minPx < 24 || minPt < 24f)) {
            return true
        }
        return false
    }

    fun detectRepeatedEdgeLogos(pages: List<RawPdfPage>): Set<String> {
        val hashPages = mutableMapOf<String, MutableSet<Int>>()
        for (page in pages) {
            if (page.pageHeight <= 0f) continue
            val topCutoff = page.pageHeight * 0.12f
            val bottomCutoff = page.pageHeight * 0.88f
            for (img in page.images) {
                if (img.areaRatio >= 0.08f) continue
                val inEdge = img.yMid <= topCutoff || img.yMid >= bottomCutoff
                if (inEdge) {
                    hashPages.getOrPut(img.contentHash) { HashSet() }.add(page.pageNumber)
                }
            }
        }
        return hashPages.filterValues { it.size >= 3 }.keys
    }

    fun findSingleFullPageScanImage(page: RawPdfPage): RawPdfImage? {
        val candidates = page.images.filter {
            it.pixelWidth >= MIN_IMAGE_PIXELS &&
                it.pixelHeight >= MIN_IMAGE_PIXELS &&
                it.areaRatio >= MIN_FULL_PAGE_SCAN_AREA
        }
        return candidates.singleOrNull()
    }

    /**
     * Checks whether sampled ARGB pixels represent a solid / near-solid uniform background mask.
     */
    fun isUniformBackgroundMask(samplePixels: IntArray): Boolean {
        if (samplePixels.isEmpty()) return true
        var sumR = 0.0
        var sumG = 0.0
        var sumB = 0.0
        var sumSqR = 0.0
        var sumSqG = 0.0
        var sumSqB = 0.0
        for (argb in samplePixels) {
            val r = ((argb ushr 16) and 0xFF).toDouble()
            val g = ((argb ushr 8) and 0xFF).toDouble()
            val b = (argb and 0xFF).toDouble()
            sumR += r; sumG += g; sumB += b
            sumSqR += r * r; sumSqG += g * g; sumSqB += b * b
        }
        val n = samplePixels.size.toDouble()
        val varR = (sumSqR / n) - (sumR / n) * (sumR / n)
        val varG = (sumSqG / n) - (sumG / n) * (sumG / n)
        val varB = (sumSqB / n) - (sumB / n) * (sumB / n)
        return (varR + varG + varB) < 12.0
    }

    private class PositionedTextStripper(
        private val pageWidth: Float,
        private val pageHeight: Float
    ) : PDFTextStripper() {
        val collectedLines = mutableListOf<PdfTextLine>()
        private val lineText = StringBuilder()
        private val linePositions = mutableListOf<TextPosition>()

        override fun writeString(text: String, textPositions: MutableList<TextPosition>) {
            if (text.isEmpty() && textPositions.isEmpty()) return
            lineText.append(text)
            linePositions.addAll(textPositions)
        }

        override fun writeLineSeparator() {
            flushLine()
        }

        override fun endPage(page: PDPage) {
            flushLine()
            super.endPage(page)
        }

        private fun flushLine() {
            val raw = lineText.toString()
            if (raw.isNotBlank() && linePositions.isNotEmpty()) {
                val visible = linePositions.filter { !it.unicode.isNullOrBlank() }.ifEmpty { linePositions }
                val minX = visible.minOf { it.xDirAdj }
                val maxX = visible.maxOf { it.xDirAdj + it.widthDirAdj }
                val maxYBottom = visible.maxOf { it.yDirAdj }
                val minYTop = visible.minOf { pos ->
                    val h = pos.heightDir.takeIf { it > 0f } ?: pos.fontSizeInPt.takeIf { it > 0f } ?: 12f
                    pos.yDirAdj - h
                }
                val fontSize = visible.mapNotNull { it.fontSizeInPt.takeIf { s -> s > 0f } }
                    .maxOrNull() ?: visible.mapNotNull { it.fontSize.takeIf { s -> s > 0f } }.maxOrNull() ?: 12f
                collectedLines += PdfTextLine(
                    text = raw.trim(),
                    x = minX,
                    yTop = minYTop,
                    yBottom = maxYBottom,
                    width = (maxX - minX).coerceAtLeast(0f),
                    fontSize = fontSize,
                    pageWidth = pageWidth,
                    pageHeight = pageHeight
                )
            }
            lineText.setLength(0)
            linePositions.clear()
        }
    }

    private class EmbeddedImageEngine(
        private val page: PDPage,
        private val pageNumber: Int,
        private val cropX: Float,
        private val cropY: Float,
        private val pageWidth: Float,
        private val pageHeight: Float
    ) : PDFStreamEngine() {
        val collectedImages = mutableListOf<RawPdfImage>()
        private var formDepth = 0

        init {
            addOperator(Concatenate())
            addOperator(Save())
            addOperator(Restore())
            addOperator(SetGraphicsStateParameters())
            addOperator(SetMatrix())
        }

        override fun processOperator(operator: Operator, operands: MutableList<COSBase>) {
            when (operator.name) {
                "Do" -> {
                    val name = operands.firstOrNull() as? COSName ?: return
                    val xObject = runCatching { resources?.getXObject(name) }.getOrNull() ?: return
                    when (xObject) {
                        is PDImageXObject -> recordImage(xObject, isInline = false)
                        is PDFormXObject -> {
                            if (formDepth < 8) {
                                formDepth++
                                try {
                                    showForm(xObject)
                                } finally {
                                    formDepth--
                                }
                            }
                        }
                    }
                }
                "BI" -> {
                    val params = operator.imageParameters ?: return
                    val data = operator.imageData ?: return
                    val inline = runCatching { PDInlineImage(params, data, resources) }.getOrNull() ?: return
                    recordImage(inline, isInline = true, inlineBytes = data)
                }
                else -> super.processOperator(operator, operands)
            }
        }

        private fun recordImage(image: PDImage, isInline: Boolean, inlineBytes: ByteArray? = null) {
            if (image.isStencil) return
            val pixelWidth = image.width
            val pixelHeight = image.height
            if (pixelWidth <= 0 || pixelHeight <= 0) return

            val ctm = graphicsState.currentTransformationMatrix
            val bounds = transformUnitSquare(ctm)
            val displayWidth = abs(bounds.maxX - bounds.minX)
            val displayHeight = abs(bounds.maxY - bounds.minY)
            // Convert bottom-left PDF coordinates (relative to cropBox) to top-down coordinates matching TextPosition.
            val topDownX = bounds.minX - cropX
            val topDownYTop = pageHeight - (bounds.maxY - cropY)
            val topDownYBottom = pageHeight - (bounds.minY - cropY)
            val hash = computeImageHash(image, inlineBytes)

            collectedImages += RawPdfImage(
                pageNumber = pageNumber,
                x = topDownX,
                yTop = topDownYTop,
                yBottom = topDownYBottom,
                displayWidth = displayWidth,
                displayHeight = displayHeight,
                pixelWidth = pixelWidth,
                pixelHeight = pixelHeight,
                pageWidth = pageWidth,
                pageHeight = pageHeight,
                contentHash = hash,
                isInline = isInline,
                pdImage = image
            )
        }

        private data class RectBounds(val minX: Float, val minY: Float, val maxX: Float, val maxY: Float)

        private fun transformUnitSquare(m: Matrix): RectBounds {
            val xs = FloatArray(4)
            val ys = FloatArray(4)
            val corners = arrayOf(0f to 0f, 1f to 0f, 0f to 1f, 1f to 1f)
            for (i in corners.indices) {
                val (ux, uy) = corners[i]
                xs[i] = ux * m.scaleX + uy * m.shearX + m.translateX
                ys[i] = ux * m.shearY + uy * m.scaleY + m.translateY
            }
            return RectBounds(
                minX = xs.minOrNull() ?: 0f,
                minY = ys.minOrNull() ?: 0f,
                maxX = xs.maxOrNull() ?: 0f,
                maxY = ys.maxOrNull() ?: 0f
            )
        }

        private fun computeImageHash(image: PDImage, inlineBytes: ByteArray?): String {
            val digest = MessageDigest.getInstance("SHA-256")
            digest.update("${image.width}x${image.height}:${image.bitsPerComponent}:".toByteArray())
            val bytes = inlineBytes ?: runCatching {
                when (image) {
                    is PDImageXObject -> image.stream.createInputStream().use { input ->
                        val buf = ByteArray(16 * 1024)
                        var readTotal = 0
                        val out = java.io.ByteArrayOutputStream()
                        while (readTotal < 256 * 1024) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            readTotal += n
                        }
                        out.toByteArray()
                    }
                    else -> image.createInputStream().use { it.readBytes().take(256 * 1024).toByteArray() }
                }
            }.getOrDefault(ByteArray(0))
            digest.update(bytes)
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
