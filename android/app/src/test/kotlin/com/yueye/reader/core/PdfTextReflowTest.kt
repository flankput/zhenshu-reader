package com.yueye.reader.core

import org.junit.Assert.*
import org.junit.Test

class PdfTextReflowTest {
    private fun line(
        text: String,
        x: Float = 72f,
        yTop: Float,
        height: Float = 12f,
        width: Float = 450f,
        fontSize: Float = 12f,
        pageWidth: Float = 595f,
        pageHeight: Float = 842f
    ) = PdfTextLine(text, x, yTop, yTop + height, width, fontSize, pageWidth, pageHeight)

    private fun image(
        path: String,
        yTop: Float,
        height: Float = 180f,
        x: Float = 100f,
        width: Float = 360f,
        pixelWidth: Int = 800,
        pixelHeight: Int = 600,
        hash: String = path,
        pageWidth: Float = 595f,
        pageHeight: Float = 842f
    ) = PdfEmbeddedImage(
        relativePath = path,
        alt = "插图",
        x = x,
        yTop = yTop,
        yBottom = yTop + height,
        displayWidth = width,
        displayHeight = height,
        pixelWidth = pixelWidth,
        pixelHeight = pixelHeight,
        pageWidth = pageWidth,
        pageHeight = pageHeight,
        contentHash = hash
    )

    @Test fun `strips repeated headers footers and isolated page numbers across pages`() {
        val pages = (1..5).map { p ->
            PdfPageInput(
                pageNumber = p,
                pageWidth = 595f,
                pageHeight = 842f,
                lines = listOf(
                    line("山海行记 · 第 $p 页", x = 200f, yTop = 24f, width = 120f),
                    line("这是第${p}页的正文内容，应当被完整保留下来。", x = 72f, yTop = 120f, width = 440f),
                    line("- $p -", x = 280f, yTop = 810f, width = 30f)
                ),
                images = emptyList()
            )
        }
        val cleaned = PdfTextReflow.stripEdgeNoise(pages)
        assertEquals(5, cleaned.size)
        cleaned.forEachIndexed { idx, lines ->
            assertEquals(listOf("这是第${idx + 1}页的正文内容，应当被完整保留下来。"), lines.map { it.text })
        }
        assertTrue(PdfTextReflow.isIsolatedPageNumber("- 12 -"))
        assertTrue(PdfTextReflow.isIsolatedPageNumber("第 3 页 / 共 20 页"))
        assertTrue(PdfTextReflow.isIsolatedPageNumber("12 / 42"))
        assertFalse(PdfTextReflow.isIsolatedPageNumber("第3章 山谷"))
    }

    @Test fun `merges hard wrapped CJK lines and preserves paragraph breaks by indent gap and short sentence end`() {
        val page = PdfPageInput(
            pageNumber = 1,
            pageWidth = 595f,
            pageHeight = 842f,
            lines = listOf(
                line("第一章 晨光", x = 72f, yTop = 80f, width = 100f),
                // Paragraph 1: indented first line + wrapped continuation + short ended line
                line("山镇的灯火在暮色里一盏盏亮起，旅人沿", x = 96f, yTop = 110f, width = 426f),
                line("着河流缓缓向前走去，心里记下每一次", x = 72f, yTop = 128f, width = 450f),
                line("微小的停顿。", x = 72f, yTop = 146f, width = 110f),
                // Paragraph 2: starts after short sentence end AND indent
                line("远处传来钟声，回荡在山谷之间，", x = 96f, yTop = 164f, width = 426f),
                line("久久没有散去。", x = 72f, yTop = 182f, width = 120f),
                // Paragraph 3: separated by large vertical gap (no indent)
                line("风从北面吹来，带来一点潮湿的草木气息。", x = 72f, yTop = 220f, width = 440f)
            ),
            images = emptyList()
        )
        val chapters = PdfTextReflow.reflowDocument(listOf(page), "默认书名")
        assertEquals(1, chapters.size)
        assertEquals("第一章 晨光", chapters[0].title)
        val texts = chapters[0].blocks.filterIsInstance<BookParser.StructuredBlock.Paragraph>().map { it.text }
        assertEquals(
            listOf(
                "山镇的灯火在暮色里一盏盏亮起，旅人沿着河流缓缓向前走去，心里记下每一次微小的停顿。",
                "远处传来钟声，回荡在山谷之间，久久没有散去。",
                "风从北面吹来，带来一点潮湿的草木气息。"
            ),
            texts
        )
    }

    @Test fun `joins hyphenated English words and inserts spaces between Latin words`() {
        assertEquals("extraordinary", PdfTextReflow.joinLines("extra-", "ordinary"))
        assertEquals("hello world", PdfTextReflow.joinLines("hello", "world"))
        assertEquals("旅人沿着河流", PdfTextReflow.joinLines("旅人沿", "着河流"))
        assertEquals("使用PDF阅读", PdfTextReflow.joinLines("使用PDF", "阅读"))
    }

    @Test fun `continues unfinished paragraph across page boundary but stops on punctuation indent or image`() {
        val page1 = PdfPageInput(
            pageNumber = 1,
            pageWidth = 595f,
            pageHeight = 842f,
            lines = listOf(
                line("第一章 远行", x = 72f, yTop = 80f, width = 100f),
                line("旅人背起行囊走向长桥，水面映出微弱的", x = 96f, yTop = 110f, width = 426f),
                line("灯影，他一边走一边回想起昨夜的约定", x = 72f, yTop = 128f, width = 450f)
            ),
            images = emptyList()
        )
        val page2 = PdfPageInput(
            pageNumber = 2,
            pageWidth = 595f,
            pageHeight = 842f,
            lines = listOf(
                line("并且决定在天亮前赶到渡口。", x = 72f, yTop = 100f, width = 260f),
                line("渡口边停着一艘小木船。", x = 96f, yTop = 118f, width = 220f)
            ),
            images = emptyList()
        )
        val page3 = PdfPageInput(
            pageNumber = 3,
            pageWidth = 595f,
            pageHeight = 842f,
            lines = listOf(
                line("船夫抬头看了他一眼。", x = 72f, yTop = 100f, width = 200f)
            ),
            images = emptyList()
        )
        val chapters = PdfTextReflow.reflowDocument(listOf(page1, page2, page3), "书")
        val texts = chapters.single().blocks.filterIsInstance<BookParser.StructuredBlock.Paragraph>().map { it.text }
        assertEquals(
            listOf(
                "旅人背起行囊走向长桥，水面映出微弱的灯影，他一边走一边回想起昨夜的约定并且决定在天亮前赶到渡口。",
                "渡口边停着一艘小木船。",
                "船夫抬头看了他一眼。"
            ),
            texts
        )
    }

    @Test fun `interleaves embedded images in vertical reading order without breaking across image`() {
        val page = PdfPageInput(
            pageNumber = 1,
            pageWidth = 595f,
            pageHeight = 842f,
            lines = listOf(
                line("第一章 插图", x = 72f, yTop = 80f, width = 100f),
                line("插图之前的说明文字，这里讲了前半段故事", x = 72f, yTop = 110f, width = 450f),
                line("插图之后的继续说明，讲述后半段故事。", x = 72f, yTop = 400f, width = 450f)
            ),
            images = listOf(image("pdf-images/img-000001.jpg", yTop = 160f, height = 200f))
        )
        val chapters = PdfTextReflow.reflowDocument(listOf(page), "图册")
        assertEquals(1, chapters.size)
        val blocks = chapters[0].blocks
        assertEquals(3, blocks.size)
        assertTrue(blocks[0] is BookParser.StructuredBlock.Paragraph)
        assertTrue(blocks[1] is BookParser.StructuredBlock.Image)
        assertTrue(blocks[2] is BookParser.StructuredBlock.Paragraph)
        assertEquals("pdf-images/img-000001.jpg", (blocks[1] as BookParser.StructuredBlock.Image).path)
    }

    @Test fun `preserves punctuation characters without markdown backslash escapes`() {
        val page = PdfPageInput(
            pageNumber = 1,
            pageWidth = 595f,
            pageHeight = 842f,
            lines = listOf(
                line("注意！[注1] *星号* _下划线_ `代码` > 引用 #标签", x = 72f, yTop = 100f, width = 450f)
            ),
            images = emptyList()
        )
        val chapters = PdfTextReflow.reflowDocument(listOf(page), "符号")
        val text = (chapters.single().blocks.single() as BookParser.StructuredBlock.Paragraph).text
        assertEquals("注意！[注1] *星号* _下划线_ `代码` > 引用 #标签", text)
        assertFalse(text.contains("\\"))
    }

    @Test fun `attaches leading pure-image page and pre-heading images to target chapter top without losing mid or tail images`() {
        val page1 = PdfPageInput(
            pageNumber = 1,
            pageWidth = 595f,
            pageHeight = 842f,
            lines = emptyList(),
            images = listOf(image("pdf-images/lead.jpg", yTop = 80f, height = 300f))
        )
        val page2 = PdfPageInput(
            pageNumber = 2,
            pageWidth = 595f,
            pageHeight = 842f,
            lines = listOf(
                line("第 1 章 · 初雪", x = 72f, yTop = 80f, width = 120f),
                line("第一章正文第一段。", x = 72f, yTop = 130f, width = 200f),
                line("第一章正文第二段。", x = 72f, yTop = 420f, width = 200f)
            ),
            images = listOf(image("pdf-images/mid.jpg", yTop = 180f, height = 200f))
        )
        val page3 = PdfPageInput(
            pageNumber = 3,
            pageWidth = 595f,
            pageHeight = 842f,
            lines = emptyList(),
            images = listOf(image("pdf-images/pre2-pure.jpg", yTop = 80f, height = 300f))
        )
        val page4 = PdfPageInput(
            pageNumber = 4,
            pageWidth = 595f,
            pageHeight = 842f,
            lines = listOf(
                line("第 2 章：林间、渡口", x = 72f, yTop = 360f, width = 160f),
                line("第二章正文内容。", x = 72f, yTop = 400f, width = 200f)
            ),
            images = listOf(image("pdf-images/pre2-samepage.jpg", yTop = 80f, height = 220f))
        )
        val page5 = PdfPageInput(
            pageNumber = 5,
            pageWidth = 595f,
            pageHeight = 842f,
            lines = listOf(
                line("第 3 章 归途", x = 72f, yTop = 80f, width = 120f),
                line("第三章正文内容。", x = 72f, yTop = 120f, width = 200f)
            ),
            images = listOf(image("pdf-images/tail.jpg", yTop = 200f, height = 200f))
        )

        val chapters = PdfTextReflow.reflowDocument(listOf(page1, page2, page3, page4, page5), "云山图志")
        assertEquals(listOf("第 1 章 · 初雪", "第 2 章：林间、渡口", "第 3 章 归途"), chapters.map { it.title })

        val ch1Images = chapters[0].blocks.filterIsInstance<BookParser.StructuredBlock.Image>().map { it.path }
        assertEquals(listOf("pdf-images/lead.jpg", "pdf-images/mid.jpg"), ch1Images)
        assertTrue(chapters[0].blocks.first() is BookParser.StructuredBlock.Image)

        val ch2Images = chapters[1].blocks.filterIsInstance<BookParser.StructuredBlock.Image>().map { it.path }
        assertEquals(listOf("pdf-images/pre2-pure.jpg", "pdf-images/pre2-samepage.jpg"), ch2Images)
        assertTrue(chapters[1].blocks[0] is BookParser.StructuredBlock.Image)
        assertTrue(chapters[1].blocks[1] is BookParser.StructuredBlock.Image)

        val ch3Images = chapters[2].blocks.filterIsInstance<BookParser.StructuredBlock.Image>().map { it.path }
        assertEquals(listOf("pdf-images/tail.jpg"), ch3Images)
    }

    @Test fun `pure-image pdf without headings retains all images in single fallback chapter`() {
        val pages = listOf(
            PdfPageInput(1, 595f, 842f, emptyList(), listOf(image("pdf-images/p1.jpg", 80f))),
            PdfPageInput(2, 595f, 842f, emptyList(), listOf(image("pdf-images/p2.jpg", 80f)))
        )
        val chapters = PdfTextReflow.reflowDocument(pages, "纯图绘本")
        assertEquals(1, chapters.size)
        assertEquals("纯图绘本", chapters[0].title)
        assertEquals(2, chapters[0].blocks.filterIsInstance<BookParser.StructuredBlock.Image>().size)
    }
}
