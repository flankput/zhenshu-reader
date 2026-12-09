package com.yueye.reader.ui

import com.yueye.reader.core.Block
import com.yueye.reader.core.BlockKind
import com.yueye.reader.core.Chapter
import org.junit.Assert.*
import org.junit.Test

class ReaderStreamModelTest {
    private fun sampleChaptersAndBlocks(chapterCount: Int, blocksPerChapter: Int): Pair<List<Chapter>, List<Block>> {
        val chapters = mutableListOf<Chapter>()
        val blocks = mutableListOf<Block>()
        var offset = 0L
        for (c in 0 until chapterCount) {
            val blockStart = blocks.size
            val chStart = offset
            for (b in 0 until blocksPerChapter) {
                blocks += Block(blocks.size, c, offset, offset + 40L, BlockKind.PARAGRAPH)
                offset += 41L
            }
            chapters += Chapter(c, "第${c + 1}章 标题", chStart, offset, blockStart, blocks.size)
        }
        return chapters to blocks
    }

    @Test fun `stream index flattens chapters with O1 chapter and block navigation`() {
        val (chapters, blocks) = sampleChaptersAndBlocks(chapterCount = 20, blocksPerChapter = 3)
        val index = BookStreamIndex.build(chapters, blocks, missingImageCount = 1)
        // 1 missing banner + 20 * (1 header + 3 blocks + 1 end) = 101 items
        assertEquals(101, index.items.size)
        assertTrue(index.items.first() is StreamItem.MissingImageBanner)

        // Block 0 with offset 0 lands on ChapterHeader so chapter title is visible
        val ch17HeaderIdx = index.itemIndexFor(16, 0, 0)
        val ch17Header = index.items[ch17HeaderIdx]
        assertTrue(ch17Header is StreamItem.ChapterHeader)
        assertEquals(16, (ch17Header as StreamItem.ChapterHeader).chapterIndex)

        // Block 0 with non-zero offset lands on first ContentBlock
        val ch17FirstBlockIdx = index.itemIndexFor(16, 0, 48)
        val ch17FirstBlock = index.items[ch17FirstBlockIdx]
        assertTrue(ch17FirstBlock is StreamItem.ContentBlock)
        assertEquals(16, (ch17FirstBlock as StreamItem.ContentBlock).chapterIndex)
        assertEquals(0, ch17FirstBlock.localBlockIndex)

        // Block 2 lands on 3rd ContentBlock
        val ch17Block2Idx = index.itemIndexFor(16, 2, 0)
        val ch17Block2 = index.items[ch17Block2Idx] as StreamItem.ContentBlock
        assertEquals(16, ch17Block2.chapterIndex)
        assertEquals(2, ch17Block2.localBlockIndex)
    }

    @Test fun `scrolling across chapter boundary updates active chapter and progress smoothly`() {
        val (chapters, blocks) = sampleChaptersAndBlocks(chapterCount = 20, blocksPerChapter = 2)
        val index = BookStreamIndex.build(chapters, blocks, missingImageCount = 0)
        val ch17LastBlockIdx = index.itemIndexFor(16, 1, 0)
        val pos17 = index.positionAt(ch17LastBlockIdx, 35)
        assertEquals(16, pos17.chapterIndex)
        assertEquals(1, pos17.localBlockIndex)
        assertEquals(35, pos17.pixelOffset)

        // Cross ChapterEnd(16) into ChapterHeader(17) and ContentBlock(17, 0)
        val ch18HeaderIdx = index.itemIndexFor(17, 0, 0)
        assertTrue(ch18HeaderIdx > ch17LastBlockIdx)
        val pos18Head = index.positionAt(ch18HeaderIdx, 0)
        assertEquals(17, pos18Head.chapterIndex)
        assertEquals(0, pos18Head.localBlockIndex)
        assertTrue(pos18Head.percent > pos17.percent)

        val pos18Block = index.positionAt(ch18HeaderIdx + 1, 20)
        assertEquals(17, pos18Block.chapterIndex)
        assertEquals(0, pos18Block.localBlockIndex)
        assertEquals(20, pos18Block.pixelOffset)
    }

    @Test fun `empty chapters in stream index map safely without crashing`() {
        val chapters = listOf(
            Chapter(0, "序言", 0, 0, 0, 0),
            Chapter(1, "第一章", 0, 40, 0, 1)
        )
        val blocks = listOf(Block(0, 1, 0, 40, BlockKind.PARAGRAPH))
        val index = BookStreamIndex.build(chapters, blocks, missingImageCount = 0)
        val emptyIdx = index.itemIndexFor(0, 5, 100)
        assertTrue(index.items[emptyIdx] is StreamItem.ChapterHeader)
        assertEquals(0, index.positionAt(emptyIdx, 0).chapterIndex)
        assertEquals(0, index.positionAt(emptyIdx, 0).localBlockIndex)
    }

    @Test fun `paginateChapterBlocks merges short paragraphs and isolates images and long paragraphs`() {
        val blocks = listOf(
            Block(0, 0, 0, 20, BlockKind.PARAGRAPH),    // short 1
            Block(1, 0, 21, 45, BlockKind.PARAGRAPH),   // short 2
            Block(2, 0, 46, 70, BlockKind.PARAGRAPH),   // short 3
            Block(3, 0, 71, 80, BlockKind.IMAGE, "pdf-images/img-000001.jpg", "插图"),
            Block(4, 0, 81, 110, BlockKind.PARAGRAPH),  // short after image
            Block(5, 0, 111, 2600, BlockKind.PARAGRAPH) // very long paragraph
        )
        val pages = paginateChapterBlocks(
            blocks = blocks,
            fontSizeSp = 18,
            lineSpacing = 1.8f,
            viewportHeightDp = 700f,
            viewportWidthDp = 380f
        )
        // First 3 short paragraphs should merge onto page 0
        assertEquals(listOf(0, 1, 2), pages[0])
        // Image must get its own standalone page
        assertEquals(listOf(3), pages[1])
        // Short paragraph after image
        assertEquals(listOf(4), pages[2])
        // Very long paragraph gets its own standalone page
        assertEquals(listOf(5), pages[3])

        assertEquals(0, pageIndexForBlock(pages, 1))
        assertEquals(1, pageIndexForBlock(pages, 3))
        assertEquals(3, pageIndexForBlock(pages, 5))
        assertEquals(0, firstBlockOfPage(pages, 0))
        assertEquals(3, firstBlockOfPage(pages, 1))
    }

    @Test fun `paginateChapterBlocks skips duplicate leading markdown heading`() {
        val blocks = listOf(
            Block(0, 0, 0, 12, BlockKind.HEADING),
            Block(1, 0, 13, 40, BlockKind.PARAGRAPH),
            Block(2, 0, 41, 70, BlockKind.PARAGRAPH)
        )
        val pages = paginateChapterBlocks(
            blocks = blocks,
            fontSizeSp = 18,
            lineSpacing = 1.8f,
            viewportHeightDp = 700f,
            viewportWidthDp = 380f,
            skipLeadingHeading = true
        )
        assertEquals(1, pages.size)
        assertEquals(listOf(1, 2), pages[0])
        // Mapping saved block 0 (the skipped heading) lands safely on page 0
        assertEquals(0, pageIndexForBlock(pages, 0))
    }

    @Test fun `three zone tap resolves previous center and next regions`() {
        assertEquals(TapZone.PREVIOUS, resolveTapZone(50f, 400f))
        assertEquals(TapZone.CENTER, resolveTapZone(200f, 400f))
        assertEquals(TapZone.NEXT, resolveTapZone(350f, 400f))
        assertEquals(TapZone.CENTER, resolveTapZone(0f, 0f))
    }
}
