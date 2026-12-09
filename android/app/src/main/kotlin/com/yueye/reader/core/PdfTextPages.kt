package com.yueye.reader.core

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper

/** Per-page text extraction, isolated from Android so PDFs can be verified on the JVM. */
internal object PdfTextPages {
    fun extract(document: PDDocument, isCancelled: () -> Boolean = { false }): List<String> {
        val count = document.numberOfPages
        require(count in 1..PdfPages.MAX_PAGES) { "PDF 页数必须在 1–${PdfPages.MAX_PAGES} 页之间" }
        val pages = ArrayList<String>(count)
        for (page in 1..count) {
            if (isCancelled()) throw kotlinx.coroutines.CancellationException("已取消 PDF 导入")
            val stripper = PDFTextStripper().apply {
                sortByPosition = true
                startPage = page
                endPage = page
                lineSeparator = "\n"
                pageEnd = "\n"
            }
            pages += stripper.getText(document)
        }
        return pages
    }
}
