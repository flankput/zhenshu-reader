package com.yueye.reader.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.os.ParcelFileDescriptor
import android.graphics.pdf.PdfRenderer
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

/** Imports text-based PDFs without splitting their rendered page layout. */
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
        onProgress: (Int, Int) -> Unit = { _, _ -> },
        isCancelled: () -> Boolean = { false }
    ): ParsedBook {
        require(file.isFile && file.length() in 1..MAX_INPUT_BYTES) { "PDF 文件无效或超过 100 MiB 限制" }
        require(staging.isDirectory || staging.mkdirs()) { "无法创建导入目录" }
        PDFBoxResourceLoader.init(context)
        val pages = file.inputStream().use { input ->
            PDDocument.load(input).use { document -> PdfTextPages.extract(document, isCancelled) }
        }
        val imageDir = File(staging, "pdf-pages")
        require(imageDir.mkdirs() || imageDir.isDirectory) { "无法创建 PDF 页面目录" }
        var totalImages = 0L
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
            PdfRenderer(descriptor).use { renderer ->
                for (page in pages.indices) {
                    checkCancelled(isCancelled)
                    val relative = PdfPages.pagePath(page + 1)
                    val output = File(staging, relative)
                    require(output.canonicalFile.parentFile == imageDir.canonicalFile) { "非法 PDF 页面路径" }
                    renderer.openPage(page).use { pdfPage ->
                        val scale = minOf(1.0, MAX_RENDER_EDGE.toDouble() / maxOf(pdfPage.width, pdfPage.height))
                        val width = (pdfPage.width * scale).toInt().coerceAtLeast(1)
                        val height = (pdfPage.height * scale).toInt().coerceAtLeast(1)
                        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                        try {
                            bitmap.eraseColor(Color.WHITE)
                            pdfPage.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                            writeImage(bitmap, output, relative)
                            totalImages += output.length()
                            require(totalImages <= MAX_TOTAL_IMAGE_BYTES) { "PDF 页面渲染结果超过 160 MiB 限制" }
                        } finally {
                            bitmap.recycle()
                        }
                    }
                    onProgress(page + 1, pages.size)
                }
            }
        }
        checkCancelled(isCancelled)
        val markdown = PdfPages.markdown(pages, BookParser.MAX_BODY_BYTES)
        return markdown.byteInputStream().use {
            BookParser.parse(it, "pdf-rendered.md", title, staging)
        }
    }

    private fun writeImage(bitmap: Bitmap, output: File, relative: String) {
        for (quality in 90 downTo 35 step 5) {
            val bytes = ByteArrayOutputStream().use { buffer ->
                check(bitmap.compress(Bitmap.CompressFormat.JPEG, quality, buffer)) { "无法编码 PDF 页面：" + relative }
                buffer.toByteArray()
            }
            if (bytes.size <= MAX_IMAGE_BYTES) {
                output.writeBytes(bytes)
                return
            }
        }
        throw IOException("PDF 单页渲染结果超过 8 MiB 限制：" + relative)
    }

    private fun checkCancelled(isCancelled: () -> Boolean) {
        if (isCancelled()) throw kotlinx.coroutines.CancellationException("已取消 PDF 导入")
    }
}
