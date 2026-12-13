package com.yueye.reader.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.core.graphics.createBitmap
import androidx.core.graphics.get
import androidx.core.graphics.scale
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

/**
 * Adaptive PDF importer:
 * - Default mode extracts positioned text lines + real embedded images (filtering noise/logos)
 *   and falls back to full-page image extraction/rendering only for scanned/non-text pages.
 * - Optional preservePageLayout mode keeps per-page rendered layout images alongside reflowed text.
 */
object PdfImporter {
    const val MAX_INPUT_BYTES = 100L * 1024 * 1024
    const val MAX_RENDER_EDGE = 1600
    const val MAX_IMAGE_BYTES = 8L * 1024 * 1024
    const val MAX_TOTAL_IMAGE_BYTES = 160L * 1024 * 1024

    fun import(
        context: Context,
        file: File,
        title: String,
        staging: File,
        preservePageLayout: Boolean = false,
        onProgress: (Int, Int) -> Unit = { _, _ -> },
        isCancelled: () -> Boolean = { false }
    ): ParsedBook {
        require(file.isFile && file.length() in 1..MAX_INPUT_BYTES) { "PDF 文件无效或超过 100 MiB 限制" }
        require(staging.isDirectory || staging.mkdirs()) { "无法创建导入目录" }
        PDFBoxResourceLoader.init(context)

        val imageDir = File(staging, "pdf-images")
        val legacyPageDir = File(staging, "pdf-pages")
        var totalImages = 0L
        var embeddedCounter = 0
        val savedByHash = LinkedHashMap<String, String>()
        val uniformHashes = HashSet<String>()

        var descriptor: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        fun requireRenderer(): PdfRenderer {
            renderer?.let { return it }
            val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            descriptor = fd
            return PdfRenderer(fd).also { renderer = it }
        }

        fun ensureDir(dir: File) {
            require(dir.isDirectory || dir.mkdirs()) { "无法创建 PDF 图片目录" }
        }

        fun saveBitmap(bitmap: Bitmap, relative: String, preferPng: Boolean = false): Long {
            val output = File(staging, relative)
            val parent = output.parentFile ?: error("非法 PDF 图片路径")
            ensureDir(parent)
            require(output.canonicalFile.parentFile == parent.canonicalFile) { "非法 PDF 图片路径" }
            val scaled = downsampleIfNeeded(bitmap)
            try {
                if (preferPng && scaled.hasAlpha()) {
                    val pngBytes = ByteArrayOutputStream().use { buffer ->
                        if (scaled.compress(Bitmap.CompressFormat.PNG, 100, buffer)) buffer.toByteArray() else null
                    }
                    if (pngBytes != null && pngBytes.size <= MAX_IMAGE_BYTES) {
                        output.writeBytes(pngBytes)
                        return output.length()
                    }
                }
                writeJpeg(scaled, output, relative)
                return output.length()
            } finally {
                if (scaled !== bitmap) scaled.recycle()
            }
        }

        fun renderPageToFile(pageIndex: Int, relative: String): Pair<Int, Int> {
            val activeRenderer = requireRenderer()
            activeRenderer.openPage(pageIndex).use { pdfPage ->
                val scale = minOf(1.0, MAX_RENDER_EDGE.toDouble() / maxOf(pdfPage.width, pdfPage.height))
                val width = (pdfPage.width * scale).toInt().coerceAtLeast(1)
                val height = (pdfPage.height * scale).toInt().coerceAtLeast(1)
                val bitmap = createBitmap(width, height)
                try {
                    bitmap.eraseColor(Color.WHITE)
                    pdfPage.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                    totalImages += saveBitmap(bitmap, relative)
                    require(totalImages <= MAX_TOTAL_IMAGE_BYTES) { "PDF 图片结果超过 160 MiB 限制" }
                    return width to height
                } finally {
                    bitmap.recycle()
                }
            }
        }

        val pageInputs: List<PdfPageInput> = try {
            file.inputStream().use { input ->
                PDDocument.load(input).use { document ->
                    val rawPages = PdfContentExtractor.extractPages(document, isCancelled)
                    val preInputs = rawPages.map {
                        PdfPageInput(it.pageNumber, it.pageWidth, it.pageHeight, it.lines, emptyList())
                    }
                    val cleanedLinesByPage = PdfTextReflow.stripEdgeNoise(preInputs)
                    val repeatedLogos = PdfContentExtractor.detectRepeatedEdgeLogos(rawPages)

                    rawPages.mapIndexed { pageIdx, rawPage ->
                        checkCancelled(isCancelled)
                        val cleanedLines = cleanedLinesByPage[pageIdx]
                        val effectiveChars = PdfTextReflow.effectiveCharCount(cleanedLines)
                        val hasStandaloneHeading = cleanedLines.any { PdfPages.isStandaloneChapter(it.text) }
                        val pageNumber = rawPage.pageNumber

                        val resolvedImages = mutableListOf<PdfEmbeddedImage>()
                        val pageLines: List<PdfTextLine>

                        if (preservePageLayout) {
                            pageLines = rawPage.lines
                            val relative = PdfPages.pagePath(pageNumber)
                            ensureDir(legacyPageDir)
                            val (w, h) = renderPageToFile(pageIdx, relative)
                            resolvedImages += PdfEmbeddedImage(
                                relativePath = relative,
                                alt = "PDF 第 $pageNumber 页（原版面）",
                                x = 0f,
                                yTop = rawPage.pageHeight + 1f,
                                yBottom = rawPage.pageHeight + 2f,
                                displayWidth = rawPage.pageWidth,
                                displayHeight = rawPage.pageHeight,
                                pixelWidth = w,
                                pixelHeight = h,
                                pageWidth = rawPage.pageWidth,
                                pageHeight = rawPage.pageHeight,
                                contentHash = "layout-$pageNumber"
                            )
                        } else if (effectiveChars >= PdfTextReflow.MIN_TEXT_PAGE_CHARS || hasStandaloneHeading) {
                            pageLines = rawPage.lines
                            for (rawImg in rawPage.images) {
                                checkCancelled(isCancelled)
                                if (PdfContentExtractor.shouldFilterImage(rawImg)) continue
                                if (rawImg.contentHash in repeatedLogos) continue
                                if (rawImg.contentHash in uniformHashes) continue

                                val existingPath = savedByHash[rawImg.contentHash]
                                val savedPath = if (existingPath != null) {
                                    existingPath
                                } else {
                                    val bitmap = runCatching { rawImg.pdImage.getImage() }.getOrNull() ?: continue
                                    try {
                                        if (rawImg.areaRatio >= 0.60f &&
                                            PdfContentExtractor.isUniformBackgroundMask(sampleBitmapGrid(bitmap))
                                        ) {
                                            uniformHashes += rawImg.contentHash
                                            continue
                                        }
                                        embeddedCounter++
                                        val ext = if (bitmap.hasAlpha()) "png" else "jpg"
                                        val rel = "pdf-images/img-" + embeddedCounter.toString().padStart(6, '0') + "." + ext
                                        ensureDir(imageDir)
                                        totalImages += saveBitmap(bitmap, rel, preferPng = bitmap.hasAlpha())
                                        require(totalImages <= MAX_TOTAL_IMAGE_BYTES) { "PDF 图片结果超过 160 MiB 限制" }
                                        savedByHash[rawImg.contentHash] = rel
                                        rel
                                    } finally {
                                        bitmap.recycle()
                                    }
                                }

                                resolvedImages += PdfEmbeddedImage(
                                    relativePath = savedPath,
                                    alt = "PDF 第 $pageNumber 页插图",
                                    x = rawImg.x,
                                    yTop = rawImg.yTop,
                                    yBottom = rawImg.yBottom,
                                    displayWidth = rawImg.displayWidth,
                                    displayHeight = rawImg.displayHeight,
                                    pixelWidth = rawImg.pixelWidth,
                                    pixelHeight = rawImg.pixelHeight,
                                    pageWidth = rawPage.pageWidth,
                                    pageHeight = rawPage.pageHeight,
                                    contentHash = rawImg.contentHash
                                )
                            }
                            if (hasStandaloneHeading &&
                                effectiveChars < PdfTextReflow.MIN_TEXT_PAGE_CHARS &&
                                resolvedImages.isEmpty()
                            ) {
                                val relative = "pdf-images/page-" + pageNumber.toString().padStart(6, '0') + ".jpg"
                                ensureDir(imageDir)
                                val directScan = PdfContentExtractor.findSingleFullPageScanImage(rawPage)
                                var savedDirectly = false
                                var pw = rawPage.pageWidth.toInt().coerceAtLeast(1)
                                var ph = rawPage.pageHeight.toInt().coerceAtLeast(1)
                                if (directScan != null) {
                                    val bitmap = runCatching { directScan.pdImage.getImage() }.getOrNull()
                                    if (bitmap != null) {
                                        try {
                                            pw = bitmap.width
                                            ph = bitmap.height
                                            totalImages += saveBitmap(bitmap, relative)
                                            require(totalImages <= MAX_TOTAL_IMAGE_BYTES) { "PDF 图片结果超过 160 MiB 限制" }
                                            savedDirectly = true
                                        } finally {
                                            bitmap.recycle()
                                        }
                                    }
                                }
                                if (!savedDirectly) {
                                    val rendered = renderPageToFile(pageIdx, relative)
                                    pw = rendered.first
                                    ph = rendered.second
                                }
                                resolvedImages += PdfEmbeddedImage(
                                    relativePath = relative,
                                    alt = "PDF 第 $pageNumber 页（版面图）",
                                    x = 0f,
                                    yTop = 0f,
                                    yBottom = rawPage.pageHeight,
                                    displayWidth = rawPage.pageWidth,
                                    displayHeight = rawPage.pageHeight,
                                    pixelWidth = pw,
                                    pixelHeight = ph,
                                    pageWidth = rawPage.pageWidth,
                                    pageHeight = rawPage.pageHeight,
                                    contentHash = "scan-$pageNumber"
                                )
                            }
                        } else {
                            // Scanned / non-text page fallback
                            pageLines = emptyList()
                            val relative = "pdf-images/page-" + pageNumber.toString().padStart(6, '0') + ".jpg"
                            ensureDir(imageDir)
                            val directScan = PdfContentExtractor.findSingleFullPageScanImage(rawPage)
                            var savedDirectly = false
                            var pw = rawPage.pageWidth.toInt().coerceAtLeast(1)
                            var ph = rawPage.pageHeight.toInt().coerceAtLeast(1)

                            if (directScan != null) {
                                val bitmap = runCatching { directScan.pdImage.getImage() }.getOrNull()
                                if (bitmap != null) {
                                    try {
                                        pw = bitmap.width
                                        ph = bitmap.height
                                        totalImages += saveBitmap(bitmap, relative)
                                        require(totalImages <= MAX_TOTAL_IMAGE_BYTES) { "PDF 图片结果超过 160 MiB 限制" }
                                        savedDirectly = true
                                    } finally {
                                        bitmap.recycle()
                                    }
                                }
                            }
                            if (!savedDirectly) {
                                val rendered = renderPageToFile(pageIdx, relative)
                                pw = rendered.first
                                ph = rendered.second
                            }
                            resolvedImages += PdfEmbeddedImage(
                                relativePath = relative,
                                alt = "PDF 第 $pageNumber 页（版面图）",
                                x = 0f,
                                yTop = 0f,
                                yBottom = rawPage.pageHeight,
                                displayWidth = rawPage.pageWidth,
                                displayHeight = rawPage.pageHeight,
                                pixelWidth = pw,
                                pixelHeight = ph,
                                pageWidth = rawPage.pageWidth,
                                pageHeight = rawPage.pageHeight,
                                contentHash = "scan-$pageNumber"
                            )
                        }

                        onProgress(pageNumber, rawPages.size)
                        PdfPageInput(
                            pageNumber = pageNumber,
                            pageWidth = rawPage.pageWidth,
                            pageHeight = rawPage.pageHeight,
                            lines = pageLines,
                            images = resolvedImages
                        )
                    }
                }
            }
        } finally {
            runCatching { renderer?.close() }
            runCatching { descriptor?.close() }
        }

        checkCancelled(isCancelled)
        val chapters = PdfTextReflow.reflowDocument(pageInputs, title)
        return BookParser.writeStructured(chapters, title, staging)
    }

    private fun downsampleIfNeeded(bitmap: Bitmap): Bitmap {
        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest <= MAX_RENDER_EDGE) return bitmap
        val scale = MAX_RENDER_EDGE.toDouble() / longest.toDouble()
        val width = (bitmap.width * scale).toInt().coerceAtLeast(1)
        val height = (bitmap.height * scale).toInt().coerceAtLeast(1)
        return bitmap.scale(width, height)
    }

    private fun sampleBitmapGrid(bitmap: Bitmap, grid: Int = 8): IntArray {
        val w = bitmap.width.coerceAtLeast(1)
        val h = bitmap.height.coerceAtLeast(1)
        val samples = IntArray(grid * grid)
        var idx = 0
        for (gy in 0 until grid) {
            val y = ((gy + 0.5f) * h / grid).toInt().coerceIn(0, h - 1)
            for (gx in 0 until grid) {
                val x = ((gx + 0.5f) * w / grid).toInt().coerceIn(0, w - 1)
                samples[idx++] = bitmap[x, y]
            }
        }
        return samples
    }

    private fun writeJpeg(bitmap: Bitmap, output: File, relative: String) {
        for (quality in 90 downTo 35 step 5) {
            val bytes = ByteArrayOutputStream().use { buffer ->
                check(bitmap.compress(Bitmap.CompressFormat.JPEG, quality, buffer)) { "无法编码 PDF 图片：$relative" }
                buffer.toByteArray()
            }
            if (bytes.size <= MAX_IMAGE_BYTES) {
                output.writeBytes(bytes)
                return
            }
        }
        throw IOException("PDF 单张图片结果超过 8 MiB 限制：$relative")
    }

    private fun checkCancelled(isCancelled: () -> Boolean) {
        if (isCancelled()) throw kotlinx.coroutines.CancellationException("已取消 PDF 导入")
    }
}
