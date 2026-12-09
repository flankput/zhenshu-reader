package com.yueye.reader.ui

import com.yueye.reader.core.Block
import com.yueye.reader.core.BlockKind
import com.yueye.reader.core.Chapter
import kotlin.math.ceil

sealed class StreamItem(val key: String) {
    data class MissingImageBanner(val missingCount: Int) : StreamItem("missing-banner")
    data class ChapterHeader(val chapterIndex: Int, val title: String) : StreamItem("ch-head-$chapterIndex")
    data class ContentBlock(val chapterIndex: Int, val localBlockIndex: Int, val block: Block) :
        StreamItem("blk-${block.chapter}-${block.index}")
    data class ChapterEnd(val chapterIndex: Int, val totalChapters: Int, val isLastChapter: Boolean) :
        StreamItem("ch-end-$chapterIndex")
}

data class StreamPosition(
    val chapterIndex: Int,
    val localBlockIndex: Int,
    val pixelOffset: Int,
    val percent: Float
)

/**
 * Lightweight whole-book virtual index for continuous cross-chapter scrolling.
 * Holds only metadata references; block text is still loaded lazily via BookParser.readBlock().
 */
class BookStreamIndex private constructor(
    val items: List<StreamItem>,
    private val chapterCount: Int,
    private val chapterToHeaderIndex: IntArray,
    private val chapterToFirstBlockIndex: IntArray,
    private val chapterBlockCounts: IntArray
) {
    fun itemIndexFor(chapterIndex: Int, localBlockIndex: Int, pixelOffset: Int = 0): Int {
        if (chapterCount <= 0 || items.isEmpty()) return 0
        val safeChapter = chapterIndex.coerceIn(0, chapterCount - 1)
        val count = chapterBlockCounts[safeChapter]
        if (count <= 0) return chapterToHeaderIndex[safeChapter]
        if (localBlockIndex <= 0 && pixelOffset <= 0) return chapterToHeaderIndex[safeChapter]
        val clampedLocal = localBlockIndex.coerceIn(0, count - 1)
        return (chapterToFirstBlockIndex[safeChapter] + clampedLocal).coerceIn(0, items.lastIndex)
    }

    fun positionAt(globalItemIndex: Int, pixelOffset: Int): StreamPosition {
        if (items.isEmpty() || chapterCount <= 0) return StreamPosition(0, 0, 0, 0f)
        val safeItem = globalItemIndex.coerceIn(0, items.lastIndex)
        return when (val item = items[safeItem]) {
            is StreamItem.MissingImageBanner -> StreamPosition(0, 0, 0, 0f)
            is StreamItem.ChapterHeader -> {
                val count = chapterBlockCounts[item.chapterIndex]
                StreamPosition(
                    chapterIndex = item.chapterIndex,
                    localBlockIndex = 0,
                    pixelOffset = 0,
                    percent = readerProgressPercent(item.chapterIndex, chapterCount, 0, count)
                )
            }
            is StreamItem.ContentBlock -> {
                val count = chapterBlockCounts[item.chapterIndex]
                StreamPosition(
                    chapterIndex = item.chapterIndex,
                    localBlockIndex = item.localBlockIndex,
                    pixelOffset = pixelOffset.coerceAtLeast(0),
                    percent = readerProgressPercent(item.chapterIndex, chapterCount, item.localBlockIndex, count)
                )
            }
            is StreamItem.ChapterEnd -> {
                val count = chapterBlockCounts[item.chapterIndex]
                val lastLocal = (count - 1).coerceAtLeast(0)
                val progressBlock = if (count > 0) count else 0
                StreamPosition(
                    chapterIndex = item.chapterIndex,
                    localBlockIndex = lastLocal,
                    pixelOffset = 0,
                    percent = readerProgressPercent(item.chapterIndex, chapterCount, progressBlock, count)
                )
            }
        }
    }

    companion object {
        fun build(chapters: List<Chapter>, blocks: List<Block>, missingImageCount: Int): BookStreamIndex {
            val chapterCount = chapters.size
            val chapterToHeader = IntArray(chapterCount)
            val chapterToFirstBlock = IntArray(chapterCount)
            val chapterBlockCounts = IntArray(chapterCount)
            val items = ArrayList<StreamItem>(blocks.size + chapterCount * 2 + 1)

            if (missingImageCount > 0) {
                items += StreamItem.MissingImageBanner(missingImageCount)
            }

            val blocksByChapter = Array(chapterCount) { mutableListOf<Block>() }
            for (block in blocks) {
                if (block.chapter in 0 until chapterCount) {
                    blocksByChapter[block.chapter].add(block)
                }
            }

            for (c in 0 until chapterCount) {
                val chapter = chapters[c]
                chapterToHeader[c] = items.size
                items += StreamItem.ChapterHeader(c, chapter.title)

                val chBlocks = blocksByChapter[c]
                chapterBlockCounts[c] = chBlocks.size
                chapterToFirstBlock[c] = if (chBlocks.isEmpty()) chapterToHeader[c] else items.size
                for (local in chBlocks.indices) {
                    items += StreamItem.ContentBlock(c, local, chBlocks[local])
                }
                items += StreamItem.ChapterEnd(c, chapterCount, isLastChapter = c == chapterCount - 1)
            }

            return BookStreamIndex(items, chapterCount, chapterToHeader, chapterToFirstBlock, chapterBlockCounts)
        }
    }
}

enum class TapZone { PREVIOUS, CENTER, NEXT }

fun resolveTapZone(tapX: Float, width: Float): TapZone {
    if (width <= 0f) return TapZone.CENTER
    val ratio = tapX / width
    return when {
        ratio < 0.28f -> TapZone.PREVIOUS
        ratio > 0.72f -> TapZone.NEXT
        else -> TapZone.CENTER
    }
}

/**
 * Merges consecutive short paragraphs into pages sized for the current font/spacing/viewport,
 * while keeping images and very long paragraphs on dedicated pages.
 */
fun paginateChapterBlocks(
    blocks: List<Block>,
    fontSizeSp: Int,
    lineSpacing: Float,
    viewportHeightDp: Float,
    viewportWidthDp: Float,
    skipLeadingHeading: Boolean = false
): List<List<Int>> {
    if (blocks.isEmpty()) return emptyList()
    val startIndex = if (skipLeadingHeading && blocks.first().kind == BlockKind.HEADING) 1 else 0
    if (startIndex >= blocks.size) return emptyList()

    val contentWidthDp = (viewportWidthDp - 48f).coerceAtLeast(180f)
    val fontDp = fontSizeSp.toFloat().coerceIn(14f, 30f)
    val charsPerLine = (contentWidthDp / fontDp).toInt().coerceAtLeast(10)
    val lineHeightDp = fontDp * lineSpacing.coerceIn(1.3f, 2.5f)
    val budgetHeightDp = (viewportHeightDp - 120f).coerceAtLeast(240f)
    val firstPageHeaderDp = (fontDp + 4f) * 1.4f + 28f
    val paragraphSpacingDp = 12f

    val pages = mutableListOf<List<Int>>()
    val current = mutableListOf<Int>()
    var usedHeight = firstPageHeaderDp

    fun flush() {
        if (current.isNotEmpty()) {
            pages += current.toList()
            current.clear()
            usedHeight = 0f
        }
    }

    for (localIndex in startIndex until blocks.size) {
        val block = blocks[localIndex]
        if (block.kind == BlockKind.IMAGE) {
            flush()
            pages += listOf(localIndex)
            usedHeight = 0f
            continue
        }
        val estimatedHeight = when (block.kind) {
            BlockKind.RULE -> 40f
            else -> {
                val chars = (block.end - block.start).toInt().coerceAtLeast(1)
                val lines = ceil(chars.toDouble() / charsPerLine.toDouble()).toInt().coerceAtLeast(1)
                lines * lineHeightDp + paragraphSpacingDp
            }
        }
        val isStandaloneLong = estimatedHeight >= budgetHeightDp * 0.85f
        if (isStandaloneLong) {
            flush()
            pages += listOf(localIndex)
            usedHeight = 0f
            continue
        }
        if (current.isNotEmpty() && usedHeight + estimatedHeight > budgetHeightDp) {
            flush()
        }
        current += localIndex
        usedHeight += estimatedHeight
    }
    flush()
    return pages
}

fun pageIndexForBlock(pages: List<List<Int>>, localBlockIndex: Int): Int {
    if (pages.isEmpty()) return 0
    for (i in pages.indices) {
        val group = pages[i]
        if (localBlockIndex in group) return i
        if (group.isNotEmpty() && localBlockIndex < group.first()) return i
    }
    return pages.lastIndex
}

fun firstBlockOfPage(pages: List<List<Int>>, pageIndex: Int): Int? =
    pages.getOrNull(pageIndex)?.firstOrNull()
