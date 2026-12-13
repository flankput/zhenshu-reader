package com.yueye.reader.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ChapterSanitizerTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun `strips guided TOC with word-count suffixes in markdown`() {
        val md = buildString {
            appendLine("# 章节目录")
            appendLine("## 第 1 章 晨雾（1681 字）")
            appendLine("## 第 2 章 渡口（2040 字）")
            appendLine("## 第 3 章 归途（1890 字）")
            appendLine("## 第 1 章 晨雾")
            appendLine("第一章正文开始，太阳从江面升起。")
            appendLine("## 第 2 章 渡口")
            appendLine("第二章正文开始，船家解开了缆绳。")
            appendLine("## 第 3 章 归途")
            appendLine("第三章正文开始，夜色慢慢落下来。")
        }
        val parsed = BookParser.parse(md.byteInputStream(), "toc.md", "目录测试", temp.root)
        assertEquals(listOf("第 1 章 晨雾", "第 2 章 渡口", "第 3 章 归途"), parsed.chapters.map { it.title })
        assertTrue(parsed.chapters.all { it.blockEnd > it.blockStart })
    }

    @Test fun `strips unguided consecutive TOC entries matching later chapters`() {
        val specs = listOf(
            BookParser.StructuredChapter("第 112 章 初雪", emptyList()),
            BookParser.StructuredChapter("第 113 章 炉火", emptyList()),
            BookParser.StructuredChapter("第 114 章 长街", emptyList()),
            BookParser.StructuredChapter("第 112 章 初雪", listOf(BookParser.StructuredBlock.Paragraph("第 112 章正文。"))),
            BookParser.StructuredChapter("第 113 章 炉火", listOf(BookParser.StructuredBlock.Paragraph("第 113 章正文。"))),
            BookParser.StructuredChapter("第 114 章 长街", listOf(BookParser.StructuredBlock.Paragraph("第 114 章正文。")))
        )
        val cleaned = ChapterSanitizer.sanitizeStructured(specs, "测试")
        assertEquals(3, cleaned.size)
        assertEquals(listOf("第 112 章 初雪", "第 113 章 炉火", "第 114 章 长街"), cleaned.map { it.title })
    }

    @Test fun `strips inline plain-text TOC block inside leading chapter`() {
        val md = """
            章节目录
            第 1 章 起风（1200 字）
            第 2 章 落雨（1500 字）

            ## 第 1 章 起风
            风从山谷吹来。

            ## 第 2 章 落雨
            雨点打在屋檐上。
        """.trimIndent()
        val parsed = BookParser.parse(md.byteInputStream(), "inline-toc.md", "内联目录", temp.root)
        assertEquals(listOf("第 1 章 起风", "第 2 章 落雨"), parsed.chapters.map { it.title })
    }

    @Test fun `preserves short diary entries and leading cover image`() {
        val specs = listOf(
            BookParser.StructuredChapter("卷首插图", listOf(BookParser.StructuredBlock.Image("images/cover.png", "封面"))),
            BookParser.StructuredChapter("第 1 章 12月1日", listOf(BookParser.StructuredBlock.Paragraph("晴。"))),
            BookParser.StructuredChapter("第 2 章 12月2日", listOf(BookParser.StructuredBlock.Paragraph("微风。"))),
            BookParser.StructuredChapter("第 3 章 12月3日", listOf(BookParser.StructuredBlock.Paragraph("小雨。")))
        )
        val cleaned = ChapterSanitizer.sanitizeStructured(specs, "日记")
        assertEquals(4, cleaned.size)
        assertEquals("卷首插图", cleaned[0].title)
    }

    @Test fun `pdf reflow document strips leading TOC and empty chapters`() {
        val pages = listOf(
            PdfPageInput(
                pageNumber = 1,
                pageWidth = 595f,
                pageHeight = 842f,
                lines = listOf(
                    PdfTextLine("章节目录", 72f, 80f, 94f, 80f, 16f, 595f, 842f),
                    PdfTextLine("第 1 章 开端", 72f, 110f, 124f, 100f, 12f, 595f, 842f),
                    PdfTextLine("第 2 章 转折", 72f, 130f, 144f, 100f, 12f, 595f, 842f),
                    PdfTextLine("第 3 章 尾声", 72f, 150f, 164f, 100f, 12f, 595f, 842f)
                ),
                images = emptyList()
            ),
            PdfPageInput(
                pageNumber = 2,
                pageWidth = 595f,
                pageHeight = 842f,
                lines = listOf(
                    PdfTextLine("第 1 章 开端", 72f, 80f, 94f, 100f, 16f, 595f, 842f),
                    PdfTextLine("正文第一段内容。", 72f, 115f, 129f, 200f, 12f, 595f, 842f),
                    PdfTextLine("第 2 章 转折", 72f, 155f, 169f, 100f, 16f, 595f, 842f),
                    PdfTextLine("正文第二段内容。", 72f, 190f, 204f, 200f, 12f, 595f, 842f)
                ),
                images = emptyList()
            )
        )
        val chapters = PdfTextReflow.reflowDocument(pages, "PDF测试")
        assertEquals(listOf("第 1 章 开端", "第 2 章 转折"), chapters.map { it.title })
    }
}
