package com.yueye.reader.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BookSegmentMergerTest {
    private fun paraChapter(title: String, vararg paragraphs: String): BookParser.StructuredChapter =
        BookParser.StructuredChapter(
            title = title,
            blocks = paragraphs.map { BookParser.StructuredBlock.Paragraph(it) }
        )

    @Test
    fun `out-of-order segments sort by chapter number, update revised chapter, and preserve old chapter when new is blank`() {
        val seg1 = SegmentSnapshot(
            segmentId = "s1",
            sourceName = "星海纪元 第1-3章.docx",
            format = "DOCX",
            sha256 = "sha1",
            importedAt = 100L,
            chapters = listOf(
                paraChapter("第1章 启程", "第一章正文。"),
                paraChapter("第2章 暗流", "第二章原始完整正文，绝不能被空白覆盖。"),
                paraChapter("第3章 初遇", "第三章初版正文。")
            )
        )
        val seg2 = SegmentSnapshot(
            segmentId = "s2",
            sourceName = "星海纪元 第7-9章.md",
            format = "MARKDOWN",
            sha256 = "sha2",
            importedAt = 200L,
            chapters = listOf(
                paraChapter("第7章 跃迁", "第七章正文。"),
                paraChapter("第8章 星门", "第八章正文。")
            )
        )
        val seg3 = SegmentSnapshot(
            segmentId = "s3",
            sourceName = "星海纪元 第4-6章.txt",
            format = "TXT",
            sha256 = "sha3",
            importedAt = 300L,
            chapters = listOf(
                // 新章实质空白：仅重复标题和分隔线，必须保旧
                BookParser.StructuredChapter(
                    title = "第2章 暗流",
                    blocks = listOf(
                        BookParser.StructuredBlock.Paragraph("第2章 暗流"),
                        BookParser.StructuredBlock.Rule
                    )
                ),
                // 第三章修订版：非空且内容变化，覆盖更新
                paraChapter("第3章 初遇", "第三章修订版正文。"),
                paraChapter("第4章 航路", "第四章正文。"),
                paraChapter("第5章 风暴", "第五章正文。")
            )
        )

        val result = BookSegmentMerger.merge(listOf(seg2, seg1, seg3), "星海纪元")
        assertEquals(
            listOf("第1章 启程", "第2章 暗流", "第3章 初遇", "第4章 航路", "第5章 风暴", "第7章 跃迁", "第8章 星门"),
            result.chapters.map { it.title }
        )
        // 验证第2章保旧
        val ch2 = result.chapters[1]
        assertEquals("第二章原始完整正文，绝不能被空白覆盖。", (ch2.blocks.first() as BookParser.StructuredBlock.Paragraph).text)
        // 验证第3章更新
        val ch3 = result.chapters[2]
        assertEquals("第三章修订版正文。", (ch3.blocks.first() as BookParser.StructuredBlock.Paragraph).text)
        // 验证统计
        assertEquals(7, result.stats.added)
        assertEquals(1, result.stats.updated)
        assertEquals(1, result.stats.skippedBlank)
        assertEquals(0, result.stats.skipped)
    }

    @Test
    fun `chapter with image is not treated as effectively empty`() {
        val imgCh = BookParser.StructuredChapter(
            title = "第1章 插图",
            blocks = listOf(BookParser.StructuredBlock.Image("seg_s1/images/1.png", "插图"))
        )
        assertFalse(BookSegmentMerger.isEffectivelyEmpty(imgCh))
        val blankCh = BookParser.StructuredChapter(
            title = "第1章 插图",
            blocks = listOf(BookParser.StructuredBlock.Paragraph("第1章 插图"), BookParser.StructuredBlock.Rule)
        )
        assertTrue(BookSegmentMerger.isEffectivelyEmpty(blankCh))
    }

    @Test
    fun `image prefix rewriting isolates per segment`() {
        val ch = BookParser.StructuredChapter(
            title = "第1章",
            blocks = listOf(BookParser.StructuredBlock.Image("images/image1.png", "图1"))
        )
        val rewritten = BookSegmentMerger.rewriteImagePrefix(listOf(ch), "seg_abc")
        val img = rewritten[0].blocks[0] as BookParser.StructuredBlock.Image
        assertEquals("seg_abc/images/image1.png", img.path)
    }

    @Test
    fun `reorganizeSnapshotChapters absorbs image-only pseudo chapters into following numbered chapter`() {
        val chapters = listOf(
            BookParser.StructuredChapter("云山图志1", listOf(BookParser.StructuredBlock.Image("seg_1/p1.jpg", "图1"))),
            paraChapter("第1章 初雪", "第一章正文。"),
            BookParser.StructuredChapter("云山图志2", listOf(BookParser.StructuredBlock.Image("seg_1/p2.jpg", "图2"))),
            paraChapter("第2章 渡口", "第二章正文。"),
            BookParser.StructuredChapter("封底", listOf(BookParser.StructuredBlock.Image("seg_1/back.jpg", "封底")))
        )
        val reorganized = BookSegmentMerger.reorganizeSnapshotChapters(chapters)
        assertEquals(listOf("第1章 初雪", "第2章 渡口", "封底"), reorganized.map { it.title })
        assertEquals("seg_1/p1.jpg", (reorganized[0].blocks[0] as BookParser.StructuredBlock.Image).path)
        assertEquals("seg_1/p2.jpg", (reorganized[1].blocks[0] as BookParser.StructuredBlock.Image).path)
        assertEquals("seg_1/back.jpg", (reorganized[2].blocks[0] as BookParser.StructuredBlock.Image).path)
    }

    @Test
    fun `merge anchors unnumbered chapters adjacent to numbered chapters in source segment`() {
        val seg = SegmentSnapshot(
            segmentId = "s1",
            sourceName = "云山.pdf",
            format = "PDF",
            sha256 = "sha",
            importedAt = 100L,
            chapters = listOf(
                paraChapter("序言", "卷首序言。"),
                paraChapter("第1章 启程", "正文1"),
                paraChapter("幕间插画", "插画说明文字"),
                paraChapter("第2章 归来", "正文2"),
                paraChapter("后记", "后记正文")
            )
        )
        val merged = BookSegmentMerger.merge(listOf(seg), "云山")
        assertEquals(
            listOf("序言", "第1章 启程", "幕间插画", "第2章 归来", "后记"),
            merged.chapters.map { it.title }
        )
    }

    @Test
    fun `parseFallbackChapterOrder extracts natural numeric order and protects years and front matter`() {
        assertEquals(2, BookSegmentMerger.parseFallbackChapterOrder("02 风起"))
        assertEquals(2, BookSegmentMerger.parseFallbackChapterOrder("2. 启程"))
        assertEquals(2, BookSegmentMerger.parseFallbackChapterOrder("二、重逢"))
        assertEquals(2, BookSegmentMerger.parseFallbackChapterOrder("小棠(2)"))
        assertEquals(2, BookSegmentMerger.parseFallbackChapterOrder("小棠（二）"))
        assertEquals(2, BookSegmentMerger.parseFallbackChapterOrder("小棠2"))
        assertEquals(3, BookSegmentMerger.parseFallbackChapterOrder("小棠_03"))
        assertEquals(3, BookSegmentMerger.parseFallbackChapterOrder("小棠三"))
        assertEquals(10, BookSegmentMerger.parseFallbackChapterOrder("小棠10"))
        assertEquals(null, BookSegmentMerger.parseFallbackChapterOrder("1984"))
        assertEquals(null, BookSegmentMerger.parseFallbackChapterOrder("小棠2025"))
        assertEquals(null, BookSegmentMerger.parseFallbackChapterOrder("序章"))
        assertEquals(null, BookSegmentMerger.parseFallbackChapterOrder("第3章 已有显式章号"))
    }

    @Test
    fun `merge sorts unnumbered natural-number chapters numerically without overwriting distinct titles`() {
        val seg3 = SegmentSnapshot("s3", "小棠10.txt", "TXT", "sha10", importedAt = 100L, chapters = listOf(paraChapter("小棠10", "第十篇正文")))
        val seg1 = SegmentSnapshot("s1", "小棠2.txt", "TXT", "sha2", importedAt = 200L, chapters = listOf(paraChapter("小棠2", "第二篇正文")))
        val seg2 = SegmentSnapshot("s2", "小棠1.txt", "TXT", "sha1", importedAt = 300L, chapters = listOf(paraChapter("小棠1", "第一篇正文")))
        val seg4 = SegmentSnapshot("s4", "小棠3.txt", "TXT", "sha3", importedAt = 400L, chapters = listOf(paraChapter("小棠3", "第三篇正文")))
        val segExtra = SegmentSnapshot("s5", "番外1.txt", "TXT", "sha5", importedAt = 500L, chapters = listOf(paraChapter("番外1", "番外正文")))

        val merged = BookSegmentMerger.merge(listOf(seg3, seg1, seg2, seg4, segExtra), "小棠1")
        assertEquals(
            listOf("小棠1", "番外1", "小棠2", "小棠3", "小棠10"),
            merged.chapters.map { it.title }
        )
    }

    @Test
    fun `backfillSingleChapterTitle keeps readable title for pure numeric segmentLabel`() {
        val raw = listOf(paraChapter("正文", "小棠第二篇内容"))
        val kept = BookSegmentMerger.backfillSingleChapterTitle(raw, rawFileTitle = "小棠2", segmentLabel = "2")
        assertEquals("小棠2", kept[0].title)

        val explicit = BookSegmentMerger.backfillSingleChapterTitle(raw, rawFileTitle = "星海纪元 第4章", segmentLabel = "第4章")
        assertEquals("第4章", explicit[0].title)
    }
}
