package com.yueye.reader.ui

import com.yueye.reader.core.Block
import com.yueye.reader.core.BlockKind
import com.yueye.reader.core.Chapter
import kotlin.math.ceil

sealed class StreamItem(val key: String) {
    data class MissingImageBanner(val missingCount: Int) : StreamItem("missing-banner")
    data class ChapterHeader(val chapterIndex: Int, val title: String) : StreamItem("ch-head-$chapterIndex")
    data class ContentBlock(val chapterIndex: Int, val localBlockIndex: Int, val block: Block) :
        StreamItem("blk-$chapterIndex-$localBlockIndex")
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
    val range: IntRange,
    private val equalChapterWeights: Boolean,
    private val chapters: List<Chapter>,
    private val blocksByChapter: Array<List<Block>>,
    private val chapterToHeaderIndex: IntArray,
    private val chapterToFirstBlockIndex: IntArray,
    private val chapterBlockCounts: IntArray
) {
    private val chapterCount: Int get() = chapters.size

    fun itemIndexFor(chapterIndex: Int, localBlockIndex: Int, pixelOffset: Int = 0): Int {
        if (chapterCount <= 0 || items.isEmpty()) return 0
        if (chapterIndex in chapters.indices && chapterIndex !in range) return -1
        val safeChapter = chapterIndex.coerceIn(0, chapterCount - 1)
        val count = chapterBlockCounts[safeChapter]
        if (count <= 0) return chapterToHeaderIndex[safeChapter]
        if (localBlockIndex <= 0 && pixelOffset <= 0) return chapterToHeaderIndex[safeChapter]
        val clampedLocal = localBlockIndex.coerceIn(0, count - 1)
        return (chapterToFirstBlockIndex[safeChapter] + clampedLocal).coerceIn(0, items.lastIndex)
    }

    /** 直接定位到指定正文块条目（不退回章首标题 Header，供超长首段内句级定位使用）。 */
    fun itemIndexForBlock(chapterIndex: Int, localBlockIndex: Int): Int {
        if (chapterCount <= 0 || items.isEmpty()) return 0
        if (chapterIndex in chapters.indices && chapterIndex !in range) return -1
        val safeChapter = chapterIndex.coerceIn(0, chapterCount - 1)
        val count = chapterBlockCounts[safeChapter]
        if (count <= 0) return chapterToHeaderIndex[safeChapter]
        val clampedLocal = localBlockIndex.coerceIn(0, count - 1)
        return (chapterToFirstBlockIndex[safeChapter] + clampedLocal).coerceIn(0, items.lastIndex)
    }

    fun positionAt(globalItemIndex: Int, pixelOffset: Int): StreamPosition {
        if (items.isEmpty() || chapterCount <= 0) return StreamPosition(0, 0, 0, 0f)
        val safeItem = globalItemIndex.coerceIn(0, items.lastIndex)
        return when (val item = items[safeItem]) {
            is StreamItem.MissingImageBanner -> StreamPosition(0, 0, 0, 0f)
            is StreamItem.ChapterHeader -> {
                StreamPosition(
                    chapterIndex = item.chapterIndex,
                    localBlockIndex = 0,
                    pixelOffset = 0,
                    percent = readerWeightedProgressPercent(chapters, item.chapterIndex, blocksByChapter[item.chapterIndex], 0, equalChapterWeights)
                )
            }
            is StreamItem.ContentBlock -> {
                StreamPosition(
                    chapterIndex = item.chapterIndex,
                    localBlockIndex = item.localBlockIndex,
                    pixelOffset = pixelOffset.coerceAtLeast(0),
                    percent = readerWeightedProgressPercent(chapters, item.chapterIndex, blocksByChapter[item.chapterIndex], item.localBlockIndex, equalChapterWeights)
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
                    percent = readerWeightedProgressPercent(chapters, item.chapterIndex, blocksByChapter[item.chapterIndex], progressBlock, equalChapterWeights)
                )
            }
        }
    }

    companion object {
        fun build(
            chapters: List<Chapter>,
            blocks: List<Block>,
            missingImageCount: Int,
            range: IntRange = chapters.indices,
            equalChapterWeights: Boolean = false
        ): BookStreamIndex {
            val chapterCount = chapters.size
            val chapterToHeader = IntArray(chapterCount)
            val chapterToFirstBlock = IntArray(chapterCount)
            val chapterBlockCounts = IntArray(chapterCount)
            if (equalChapterWeights) {
                // 已保存的块可能有几十万项。仅构造每章一个切片视图，按可见行生成流条目。
                val byChapter = Array<List<Block>>(chapterCount) { emptyList() }
                val banner = missingImageCount > 0 && range.first == 0
                var itemCount = if (banner) 1 else 0
                for (c in range) {
                    val part = sliceChapterBlocks(chapters, blocks, c)
                    byChapter[c] = part
                    chapterBlockCounts[c] = part.size
                    chapterToHeader[c] = itemCount
                    chapterToFirstBlock[c] = itemCount + if (part.isEmpty()) 0 else 1
                    itemCount += part.size + 2
                }
                val virtual = object : AbstractList<StreamItem>() {
                    override val size = itemCount

                    override fun get(index: Int): StreamItem {
                        if (index !in 0 until size) throw IndexOutOfBoundsException(index.toString())
                        if (index == 0 && banner) return StreamItem.MissingImageBanner(missingImageCount)
                        val found = chapterToHeader.binarySearch(index, range.first, range.last + 1)
                        if (found >= 0) return StreamItem.ChapterHeader(found, chapters[found].title)
                        val chapter = -found - 2
                        val local = index - chapterToHeader[chapter] - 1
                        val part = byChapter[chapter]
                        return if (local == part.size) {
                            StreamItem.ChapterEnd(chapter, chapterCount, chapter == chapterCount - 1)
                        } else StreamItem.ContentBlock(chapter, local, part[local])
                    }
                }
                return BookStreamIndex(virtual, range, true, chapters, byChapter, chapterToHeader,
                    chapterToFirstBlock, chapterBlockCounts)
            }
            val items = ArrayList<StreamItem>(blocks.size + chapterCount * 2 + 1)

            if (missingImageCount > 0 && range.first == 0) {
                items += StreamItem.MissingImageBanner(missingImageCount)
            }

            val blocksByChapter = Array(chapterCount) { mutableListOf<Block>() }
            for (block in blocks) {
                if (block.chapter in range) {
                    blocksByChapter[block.chapter].add(block)
                }
            }

            for (c in range) {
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

            return BookStreamIndex(
                items = items,
                range = range,
                equalChapterWeights = equalChapterWeights,
                chapters = chapters,
                blocksByChapter = Array(chapterCount) { blocksByChapter[it].toList() },
                chapterToHeaderIndex = chapterToHeader,
                chapterToFirstBlockIndex = chapterToFirstBlock,
                chapterBlockCounts = chapterBlockCounts
            )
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

data class PageSlice(
    val localBlockIndex: Int,
    val charStart: Int = 0,
    val charEnd: Int = -1
)

private const val SLICE_SENTENCE_ENDS = "。！？!?…\n"
private const val SLICE_CLOSING_QUOTES = "”’』」）】\"'"
private const val SLICE_CLAUSE_ENDS = "，；、,;："

/**
 * 分页切片器：支持将超长自然段按中文句末标点自动切分为多页 PageSlice，
 * 消除分页模式下单页内嵌上下滚动的割裂感。
 */
fun paginateChapterSlices(
    blocks: List<Block>,
    fontSizeSp: Int,
    lineSpacing: Float,
    viewportHeightDp: Float,
    viewportWidthDp: Float,
    paragraphSpacingDp: Int = 12,
    horizontalMarginDp: Int = 22,
    skipLeadingHeading: Boolean = false,
    readBlockText: (Block) -> String
): List<List<PageSlice>> {
    if (blocks.isEmpty()) return emptyList()
    val startIndex = if (skipLeadingHeading && blocks.first().kind == BlockKind.HEADING) 1 else 0
    if (startIndex >= blocks.size) return emptyList()

    val contentWidthDp = (viewportWidthDp - horizontalMarginDp * 2f).coerceAtLeast(180f)
    val fontDp = fontSizeSp.toFloat().coerceIn(14f, 30f)
    val charsPerLine = (contentWidthDp / fontDp).toInt().coerceAtLeast(10)
    val lineHeightDp = fontDp * lineSpacing.coerceIn(1.3f, 2.5f)
    val budgetHeightDp = (viewportHeightDp - 88f).coerceAtLeast(220f)
    val firstPageHeaderDp = (fontDp + 4f) * 1.4f + 24f
    val paraGapDp = paragraphSpacingDp.toFloat().coerceIn(4f, 28f)

    val pages = mutableListOf<List<PageSlice>>()
    val current = mutableListOf<PageSlice>()
    var usedHeight = firstPageHeaderDp

    fun flush() {
        if (current.isNotEmpty()) {
            pages += current.toList()
            current.clear()
            usedHeight = 0f
        }
    }

    fun findSentenceBreak(text: String, start: Int, maxChars: Int): Int {
        val hardEnd = (start + maxChars).coerceAtMost(text.length)
        if (hardEnd >= text.length) return text.length
        val minSearch = (start + (maxChars * 0.55f).toInt()).coerceAtLeast(start + 1)

        var bestStrong = -1
        for (i in hardEnd - 1 downTo minSearch) {
            if (text[i] in SLICE_SENTENCE_ENDS) {
                var end = i + 1
                while (end < text.length && end < hardEnd + 2 && text[end] in SLICE_CLOSING_QUOTES) {
                    end++
                }
                bestStrong = end.coerceAtMost(text.length)
                break
            }
        }
        if (bestStrong > start) return adjustSurrogateBoundary(text, start, bestStrong)

        for (i in hardEnd - 1 downTo minSearch) {
            if (text[i] in SLICE_CLAUSE_ENDS) {
                return adjustSurrogateBoundary(text, start, i + 1)
            }
        }
        return adjustSurrogateBoundary(text, start, hardEnd)
    }

    for (localIndex in startIndex until blocks.size) {
        val block = blocks[localIndex]
        if (block.kind == BlockKind.IMAGE) {
            flush()
            pages += listOf(PageSlice(localIndex, 0, -1))
            usedHeight = 0f
            continue
        }
        if (block.kind == BlockKind.RULE) {
            val h = 40f
            if (current.isNotEmpty() && usedHeight + h > budgetHeightDp) flush()
            current += PageSlice(localIndex, 0, -1)
            usedHeight += h
            continue
        }

        val chars = (block.end - block.start).toInt().coerceAtLeast(1)
        val extraMargin = if (block.kind == BlockKind.SUBHEADING) 14f else 0f
        val lines = ceil(chars.toDouble() / charsPerLine.toDouble()).toInt().coerceAtLeast(1)
        val estimatedHeight = lines * lineHeightDp + paraGapDp + extraMargin

        if (estimatedHeight <= budgetHeightDp * 0.90f) {
            if (current.isNotEmpty() && usedHeight + estimatedHeight > budgetHeightDp) {
                flush()
            }
            current += PageSlice(localIndex, 0, -1)
            usedHeight += estimatedHeight
            continue
        }

        // 超长自然段：读取真实文本并按句末标点自动切片
        val fullText = readBlockText(block)
        if (fullText.isEmpty()) {
            if (current.isNotEmpty() && usedHeight + estimatedHeight > budgetHeightDp) flush()
            current += PageSlice(localIndex, 0, -1)
            usedHeight += estimatedHeight
            continue
        }

        var pos = 0
        while (pos < fullText.length) {
            val availDp = budgetHeightDp - usedHeight - paraGapDp
            val availLines = (availDp / lineHeightDp).toInt()
            if (availLines < 2 && current.isNotEmpty()) {
                flush()
                continue
            }
            val effectiveLines = availLines.coerceAtLeast(3)
            val maxChars = (effectiveLines * charsPerLine * 0.85f).toInt().coerceAtLeast(charsPerLine * 2)
            val end = findSentenceBreak(fullText, pos, maxChars)
            current += PageSlice(localIndex, pos, end)
            pos = end
            if (pos < fullText.length) {
                flush()
            } else {
                val sliceLines = ceil((end - (if (current.last().charStart > 0) current.last().charStart else 0)).toDouble() / charsPerLine.toDouble()).toInt().coerceAtLeast(1)
                usedHeight += sliceLines * lineHeightDp + paraGapDp
            }
        }
    }
    flush()
    return pages
}

private fun adjustSurrogateBoundary(text: String, start: Int, candidate: Int): Int {
    var end = candidate.coerceIn(start + 1, text.length)
    if (end < text.length && end > start && Character.isHighSurrogate(text[end - 1]) && Character.isLowSurrogate(text[end])) {
        end--
    }
    return end.coerceAtLeast(start + 1)
}

fun pageIndexForBlockSlices(pages: List<List<PageSlice>>, localBlockIndex: Int): Int {
    if (pages.isEmpty()) return 0
    for (i in pages.indices) {
        val group = pages[i]
        if (group.any { it.localBlockIndex == localBlockIndex }) return i
        if (group.isNotEmpty() && localBlockIndex < group.first().localBlockIndex) return i
    }
    return pages.lastIndex
}

/**
 * 精准定位长段跨多页切片的所在页下标：
 * 听书朗读推进到同一长段的后续页句子时，返回包含 charOffset 的具体切片页。
 */
fun pageIndexForBlockAndChar(
    pages: List<List<PageSlice>>,
    localBlockIndex: Int,
    charOffset: Int
): Int {
    if (pages.isEmpty()) return 0
    val safeChar = charOffset.coerceAtLeast(0)
    var lastMatchingPage = -1
    for (i in pages.indices) {
        val group = pages[i]
        for (slice in group) {
            if (slice.localBlockIndex == localBlockIndex) {
                lastMatchingPage = i
                val sliceEnd = if (slice.charEnd < 0) Int.MAX_VALUE else slice.charEnd
                if (safeChar >= slice.charStart && safeChar < sliceEnd) {
                    return i
                }
            }
        }
    }
    if (lastMatchingPage >= 0) return lastMatchingPage
    return pageIndexForBlockSlices(pages, localBlockIndex)
}

fun firstBlockOfPageSlices(pages: List<List<PageSlice>>, pageIndex: Int): Int? =
    pages.getOrNull(pageIndex)?.firstOrNull()?.localBlockIndex

fun firstBlockOfPage(pages: List<List<Int>>, pageIndex: Int): Int? =
    pages.getOrNull(pageIndex)?.firstOrNull()
