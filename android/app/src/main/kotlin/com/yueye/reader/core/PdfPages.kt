package com.yueye.reader.core

/** Pure page-planning and path rules shared by PDF import and JVM tests. */
object PdfPages {
    const val MAX_PAGES = 600

    fun pagePath(page: Int): String {
        require(page in 1..MAX_PAGES) { "PDF 页码超出限制" }
        return "pdf-pages/page-" + page.toString().padStart(6, '0') + ".jpg"
    }

    fun markdown(pages: List<String>, maxBodyBytes: Long = Long.MAX_VALUE): String {
        require(pages.size in 1..MAX_PAGES) { "PDF 页数必须在 1–$MAX_PAGES 页之间" }
        val markdown = buildString {
            for ((index, page) in pages.withIndex()) {
                if (index > 0) append('\n')
                page.lineSequence().forEach { line ->
                    if (isStandaloneChapter(line)) {
                        append("## ").append(escape(line.trim())).append('\n')
                    } else {
                        append(escape(line)).append('\n')
                    }
                }
                append("![PDF 第 ").append(index + 1).append(" 页](").append(pagePath(index + 1)).append(')')
                append('\n')
            }
        }
        require(markdown.toByteArray(Charsets.UTF_8).size <= maxBodyBytes) { "PDF 提取正文超过 12 MiB 限制，请减小文件" }
        return markdown
    }

    /** Same chapter forms as the TXT reader; PDF pages retain their visual order after each page image. */
    private val chapterLine = Regex("""^(第\s*[0-9零〇一二三四五六七八九十百千万两]+\s*[章回卷篇])(?:\s+([^\r\n]{0,34}))?$""")
    private val bodyMarker = Regex("""^(?:正文|插图|图片|开始|结束|续|续表|待续|本章正文|本章开始|本章结束)(?:[：:，,、.。!！?？\s].*)?$""")

    private fun isStandaloneChapter(line: String): Boolean {
        val heading = chapterLine.matchEntire(line.trim()) ?: return false
        val detail = heading.groupValues[1].trim()
        return heading.value.trim().length <= 40 &&
            detail.none { it in "，,。.；;：:！!？?…" } && !bodyMarker.matches(detail)
    }

    private fun escape(text: String): String = buildString(text.length) {
        for (char in text) {
            if (char in "![]#`>*_~\\") append('\\')
            append(char)
        }
    }
}
