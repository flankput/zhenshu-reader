package com.yueye.reader.core

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class PdfPagesTest {
    @Test fun `seventeen pages produce ordered unique image references`() {
        val pageText = List(17) { "正文 ${it + 1}" }
        val pages = PdfPages.markdown(pageText)
        val refs = Regex("""!\[.*?]\(([^)]+)\)""").findAll(pages).map { it.groupValues[1] }.toList()
        assertEquals(List(17) { "pdf-pages/page-${(it + 1).toString().padStart(6, '0')}.jpg" }, refs)
        assertEquals(refs.toSet().size, refs.size)
        val parsed = parse(pageText)
        assertEquals(1, parsed.chapters.size)
        assertEquals(17, parsed.blocks.count { it.kind == BlockKind.IMAGE })
    }

    @Test fun `chapter continuation and multiple headings on one page keep source order`() {
        val pages = listOf(
            "第一章 开端\n正文",
            "第一章续页\n还是第一章",
            "第二章 转折\n正文\n第三章 结局\n正文",
            "尾声"
        )
        val parsed = parse(pages)
        assertEquals(listOf("第一章 开端", "第二章 转折", "第三章 结局", "尾声"), parsed.chapters.map { it.title })
        val images = parsed.blocks.filter { it.kind == BlockKind.IMAGE }
        assertEquals(listOf(0, 0, 2, 3), images.map { it.chapter })
        assertEquals(parsed.chapters.map { it.title }, parsed.chapters.sortedBy { it.start }.map { it.title })
    }

    @Test fun `empty pages are retained between headings`() {
        val parsed = parse(listOf("", "第一章 甲", "", "第二章 乙"))
        assertEquals(listOf("书", "第一章 甲", "第二章 乙"), parsed.chapters.map { it.title })
        assertEquals(4, parsed.blocks.count { it.kind == BlockKind.IMAGE })
        val eighteen = parse(List(18) { "第${it + 1}章 边界${it + 1}" } + "")
        assertEquals(18, eighteen.chapters.size)
        assertEquals("第18章 边界18", eighteen.chapters.last().title)
        assertEquals(19, eighteen.images.size)
        assertEquals(listOf("pdf-pages/page-000001.jpg", "pdf-pages/page-000002.jpg", "pdf-pages/page-000003.jpg", "pdf-pages/page-000004.jpg"), parsed.images.toList())
    }

    @Test fun `repeated import produces identical safe paths without collisions`() {
        val input = List(20) { "第${it + 1}章 标题${it + 1}" }
        assertEquals(PdfPages.markdown(input), PdfPages.markdown(input))
        val parsed = parse(input)
        assertEquals(20, parsed.chapters.size)
        assertEquals(input, parsed.chapters.map { it.title })
        val paths = Regex("""!\[.*?]\(([^)]+)\)""").findAll(PdfPages.markdown(input)).map { it.groupValues[1] }.toList()
        paths.forEach { assertEquals(it, BookParser.normalizeRelativeImage(it)) }
    }

    @Test fun `page limits reject zero negative and excessive documents`() {
        listOf(0, -1, PdfPages.MAX_PAGES + 1).forEach {
            assertThrows(IllegalArgumentException::class.java) { PdfPages.markdown(List(it) { "" }) }
        }
    }

    @Test fun `page file path rejects traversal and malformed page numbers`() {
        listOf(-1, 0, PdfPages.MAX_PAGES + 1).forEach { assertThrows(IllegalArgumentException::class.java) { PdfPages.pagePath(it) } }
        assertEquals("pdf-pages/page-000017.jpg", PdfPages.pagePath(17))
        assertTrue(PdfPages.pagePath(17).let { File(it).invariantSeparatorsPath == it })
    }

    @Test fun `headings are escaped so text cannot inject images or extra headings`() {
        val pages = listOf("第一章 [假](https://evil/x)\n正文")
        val parsed = parse(pages)
        assertEquals(1, parsed.chapters.size)
        assertEquals(1, parsed.images.size)
        assertEquals("pdf-pages/page-000001.jpg", parsed.images.single())
    }

    @Test fun `eighteenth chapter is retained after seventeen predecessors`() {
        val parsed = parse(List(18) { "第${it + 1}章 标题${it + 1}\n正文" })
        assertEquals(List(18) { "第${it + 1}章 标题${it + 1}" }, parsed.chapters.map { it.title })
        assertEquals(17, parsed.chapters.last().index)
        assertEquals(17, parsed.blocks.last().chapter)
    }

    @Test fun `plain text cannot inject markdown images or headings`() {
        val parsed = parse(listOf("# 假标题\n![假](https://evil/x)\n> 引用\n*斜体*"))
        assertEquals(1, parsed.chapters.size)
        assertEquals(1, parsed.images.size)
    }

    @Test fun `chapter body markers remain body on chapters seventeen and eighteen`() {
        val pages = List(20) { index -> "第${index + 1}章 标题${index + 1}\n正文${index + 1}" }.toMutableList()
        pages[16] += "\n第17章正文开始。"
        pages[16] += "\n第17章正文结束。"
        pages[17] += "\n第18章正文开始。"
        val dir = java.nio.file.Files.createTempDirectory("pdf-marker-test").toFile()
        try {
            val markdown = PdfPages.markdown(pages)
            assertTrue(markdown.contains("第17章正文开始。"))
            assertTrue(markdown.contains("第17章正文结束。"))
            assertTrue(markdown.contains("第18章正文开始。"))
            val parsed = BookParser.parse(markdown.byteInputStream(), "book.pdf.md", "书", dir)
            assertEquals(20, parsed.chapters.size)
            val chapter17 = parsed.chapters[16]
            val chapter18 = parsed.chapters[17]
            val text17 = parsed.blocks.filter { it.chapter == 16 && it.kind == BlockKind.PARAGRAPH }
                .joinToString("") { BookParser.readBlock(File(dir, "source.txt"), it) }
            val text18 = parsed.blocks.filter { it.chapter == 17 && it.kind == BlockKind.PARAGRAPH }
                .joinToString("") { BookParser.readBlock(File(dir, "source.txt"), it) }
            assertTrue(text17.contains("第17章正文开始。"))
            assertTrue(text17.contains("第17章正文结束。"))
            assertTrue(text18.contains("第18章正文开始。"))
            assertEquals(19, parsed.chapters.last().index)
            assertEquals(20, parsed.images.size)
        } finally { dir.deleteRecursively() }
    }

    @Test fun `extracted PDF text limit uses UTF-8 bytes`() {
        val pageOverhead = PdfPages.markdown(listOf("")).toByteArray(Charsets.UTF_8).size.toLong()
        val limit = pageOverhead + 41L // Includes the actual page-image Markdown path and separators.
        val exact = "x".repeat(41)
        assertTrue(PdfPages.markdown(listOf(exact), limit).isNotEmpty())
        val failure = assertThrows(IllegalArgumentException::class.java) {
            PdfPages.markdown(listOf(exact + "中"), limit)
        }
        assertTrue(failure.message.orEmpty().contains("12 MiB"))
    }

    @Test fun `standalone chapter heading validates subtitle group and supports prologue epilogue and English chapters`() {
        assertTrue(PdfPages.isStandaloneChapter("第一章 开端"))
        assertTrue(PdfPages.isStandaloneChapter("第12节 山谷"))
        assertTrue(PdfPages.isStandaloneChapter("序言"))
        assertTrue(PdfPages.isStandaloneChapter("序章 迷雾"))
        assertTrue(PdfPages.isStandaloneChapter("楔子"))
        assertTrue(PdfPages.isStandaloneChapter("引子 旧信"))
        assertTrue(PdfPages.isStandaloneChapter("尾声"))
        assertTrue(PdfPages.isStandaloneChapter("后记 致谢"))
        assertTrue(PdfPages.isStandaloneChapter("番外 远行"))
        assertTrue(PdfPages.isStandaloneChapter("Chapter 12: A New Road"))
        assertTrue(PdfPages.isStandaloneChapter("Chapter IV"))
        assertTrue(PdfPages.isStandaloneChapter("第 123 章 · 副标题"))
        assertTrue(PdfPages.isStandaloneChapter("第123章·副标题"))
        assertTrue(PdfPages.isStandaloneChapter("第 2 章：A、B"))
        assertTrue(PdfPages.isStandaloneChapter("序章 · 黎明前"))
        // Bug regression: groupValues[2] subtitle must reject punctuation and body markers
        assertFalse(PdfPages.isStandaloneChapter("第17章 正文开始"))
        assertFalse(PdfPages.isStandaloneChapter("第17章 插图说明"))
        assertFalse(PdfPages.isStandaloneChapter("第17章 旅人沿着河流走去，心里记下停顿。"))
        assertFalse(PdfPages.isStandaloneChapter("第17章正文开始。"))
        assertFalse(PdfPages.isStandaloneChapter("序言：这是一段带着冒号和逗号的正文，不是标题"))
    }

    private fun parse(pages: List<String>): ParsedBook {
        val dir = java.nio.file.Files.createTempDirectory("pdf-plan-test").toFile()
        return try { BookParser.parse(PdfPages.markdown(pages).byteInputStream(), "book.pdf.md", "书", dir) } finally { dir.deleteRecursively() }
    }
}
