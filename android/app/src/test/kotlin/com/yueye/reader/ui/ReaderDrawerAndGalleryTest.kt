package com.yueye.reader.ui

import com.yueye.reader.core.Block
import com.yueye.reader.core.BlockKind
import com.yueye.reader.core.Chapter
import org.junit.Assert.assertEquals
import org.junit.Test

class ReaderDrawerAndGalleryTest {
    private val chapters = listOf(
        Chapter(0, "第1章 初雪", 0, 100, 0, 2),
        Chapter(1, "第2章 渡口", 100, 200, 2, 3),
        Chapter(2, "第3章 归途", 200, 300, 3, 5)
    )
    private val blocks = listOf(
        Block(0, 0, 0, 20, BlockKind.IMAGE, "pdf-images/img-1.jpg", "雪景"),
        Block(1, 0, 20, 100, BlockKind.PARAGRAPH),
        Block(2, 1, 100, 200, BlockKind.PARAGRAPH),
        Block(3, 2, 200, 220, BlockKind.IMAGE, "pdf-images/img-2.jpg", "渡船"),
        Block(4, 2, 220, 300, BlockKind.IMAGE, "pdf-images/img-3.jpg", "归途")
    )

    @Test
    fun `buildChapterImageCounts and buildBookIllustrations compute indices and counts`() {
        val counts = buildChapterImageCounts(chapters, blocks)
        assertEquals(mapOf(0 to 1, 2 to 2), counts)

        val illustrations = buildBookIllustrations(chapters, blocks)
        assertEquals(3, illustrations.size)
        assertEquals(0, illustrations[0].globalIndex)
        assertEquals(0, illustrations[0].chapterIndex)
        assertEquals(0, illustrations[0].localBlockIndex)
        assertEquals(2, illustrations[1].chapterIndex)
        assertEquals(0, illustrations[1].localBlockIndex)
        assertEquals(1, illustrations[2].localBlockIndex)
    }

    @Test
    fun `filterAndOrderCatalog handles search, onlyWithImages, and reverse`() {
        val counts = buildChapterImageCounts(chapters, blocks)
        assertEquals(listOf(0, 2), filterAndOrderCatalog(chapters, counts, "", onlyWithImages = true, reversed = false).map { it.index })
        assertEquals(listOf(2, 0), filterAndOrderCatalog(chapters, counts, "", onlyWithImages = true, reversed = true).map { it.index })
        assertEquals(listOf(2), filterAndOrderCatalog(chapters, counts, "归途", onlyWithImages = true, reversed = false).map { it.index })
        assertEquals(listOf(2, 1, 0), filterAndOrderCatalog(chapters, counts, "", onlyWithImages = false, reversed = true).map { it.index })
    }
}
