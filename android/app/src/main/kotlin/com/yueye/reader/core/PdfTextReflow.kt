package com.yueye.reader.core

/** Visual line extracted from a PDF page in top-down page coordinates (points). */
data class PdfTextLine(
    val text: String,
    val x: Float,
    val yTop: Float,
    val yBottom: Float,
    val width: Float,
    val fontSize: Float,
    val pageWidth: Float,
    val pageHeight: Float
) {
    val right: Float get() = x + width
    val yMid: Float get() = (yTop + yBottom) / 2f
}

/** Embedded or fallback page image positioned in top-down page coordinates (points). */
data class PdfEmbeddedImage(
    val relativePath: String,
    val alt: String,
    val x: Float,
    val yTop: Float,
    val yBottom: Float,
    val displayWidth: Float,
    val displayHeight: Float,
    val pixelWidth: Int,
    val pixelHeight: Int,
    val pageWidth: Float,
    val pageHeight: Float,
    val contentHash: String
) {
    val yMid: Float get() = (yTop + yBottom) / 2f
    val areaRatio: Float
        get() = if (pageWidth > 0f && pageHeight > 0f) (displayWidth * displayHeight) / (pageWidth * pageHeight) else 0f
}

data class PdfPageInput(
    val pageNumber: Int,
    val pageWidth: Float,
    val pageHeight: Float,
    val lines: List<PdfTextLine>,
    val images: List<PdfEmbeddedImage>
)

sealed class ReflowBlock {
    data class Heading(val text: String, val pageNumber: Int = 0) : ReflowBlock()
    data class Paragraph(val text: String) : ReflowBlock()
    data class Image(val relativePath: String, val alt: String, val pageNumber: Int = 0) : ReflowBlock()
}

/**
 * Pure PDF text cleaning, paragraph reflow, cross-page continuation, and image interleaving.
 * Isolated from Android APIs so every rule is exhaustively JVM-testable.
 */
object PdfTextReflow {
    const val MIN_TEXT_PAGE_CHARS = 10

    private val isolatedNumberPattern = Regex("""^\s*[-—–·•]?\s*\d{1,4}\s*[-—–·•]?\s*$""")
    private val cnPageNumberPattern = Regex("""^第\s*\d+\s*页(?:\s*/\s*共\s*\d+\s*页)?$""")
    private val ratioPageNumberPattern = Regex("""^\d{1,4}\s*/\s*\d{1,4}$""")
    private val listOrDialoguePattern = Regex("""^(?:[「“]|——|\d+[.、)）]|[•·●▪]\s*)""")

    private const val SENTENCE_END_CHARS = "。！？!?…\"”’》）】」"
    private const val STRONG_SENTENCE_END_CHARS = "。！？!?…」”"

    fun isIsolatedPageNumber(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return false
        return isolatedNumberPattern.matches(trimmed) ||
            cnPageNumberPattern.matches(trimmed) ||
            ratioPageNumberPattern.matches(trimmed)
    }

    fun effectiveCharCount(lines: List<PdfTextLine>): Int =
        lines.sumOf { line -> line.text.count { !it.isWhitespace() } }

    fun stripEdgeNoise(pages: List<PdfPageInput>): List<List<PdfTextLine>> {
        val topCounts = mutableMapOf<String, Int>()
        val bottomCounts = mutableMapOf<String, Int>()

        if (pages.size >= 4) {
            for (page in pages) {
                val topZone = page.pageHeight * 0.08f
                val bottomZone = page.pageHeight * 0.92f
                val seenTop = HashSet<String>()
                val seenBottom = HashSet<String>()
                for (line in page.lines) {
                    val trimmed = line.text.trim()
                    if (trimmed.isEmpty() || trimmed.length > 40) continue
                    val key = normalizeEdgeKey(trimmed)
                    if (page.pageHeight > 0f && line.yMid <= topZone) seenTop += key
                    if (page.pageHeight > 0f && line.yMid >= bottomZone) seenBottom += key
                }
                seenTop.forEach { topCounts[it] = (topCounts[it] ?: 0) + 1 }
                seenBottom.forEach { bottomCounts[it] = (bottomCounts[it] ?: 0) + 1 }
            }
        }

        val threshold = (pages.size * 0.40f)
        val repeatedTop = topCounts.filterValues { it >= threshold }.keys
        val repeatedBottom = bottomCounts.filterValues { it >= threshold }.keys

        return pages.map { page ->
            val topZone = page.pageHeight * 0.08f
            val bottomZone = page.pageHeight * 0.92f
            page.lines.filter { line ->
                val trimmed = line.text.trim()
                if (trimmed.isEmpty()) return@filter false
                if (isIsolatedPageNumber(trimmed)) return@filter false
                val key = normalizeEdgeKey(trimmed)
                if (trimmed.length <= 40 && page.pageHeight > 0f) {
                    if (line.yMid <= topZone && key in repeatedTop) return@filter false
                    if (line.yMid >= bottomZone && key in repeatedBottom) return@filter false
                }
                true
            }
        }
    }

    fun joinLines(prev: String, next: String): String {
        val left = prev.trimEnd()
        val right = next.trimStart()
        if (left.isEmpty()) return right
        if (right.isEmpty()) return left
        if (left.length >= 2 && left.last() == '-' && left[left.length - 2].isAsciiLetter() && right.first() in 'a'..'z') {
            return left.dropLast(1) + right
        }
        val leftChar = left.last()
        val rightChar = right.first()
        if (isCjkOrCjkPunct(leftChar) || isCjkOrCjkPunct(rightChar)) {
            return left + right
        }
        return "$left $right"
    }

    fun reflowPagesToBlocks(pages: List<PdfPageInput>): List<ReflowBlock> {
        if (pages.isEmpty()) return emptyList()
        val cleanedByPage = stripEdgeNoise(pages)
        val allCleanedLines = cleanedByPage.flatten()
        val docMetrics = computeBodyMetrics(allCleanedLines)

        val result = mutableListOf<ReflowBlock>()
        var prevPageTailParagraph: PageParagraphTail? = null

        for (pageIndex in pages.indices) {
            val page = pages[pageIndex]
            val lines = cleanedByPage[pageIndex]
            val pageMetrics = computeBodyMetrics(lines, fallback = docMetrics)
            val elements = buildList<PageElement>(lines.size + page.images.size) {
                lines.forEachIndexed { idx, line -> add(PageElement.Text(line, idx)) }
                page.images.forEachIndexed { idx, img -> add(PageElement.Img(img, lines.size + idx)) }
            }.sortedWith(compareBy<PageElement> { it.yMid }.thenBy { it.yTop }.thenBy { it.x }.thenBy { it.order })

            if (elements.isEmpty()) {
                prevPageTailParagraph = null
                continue
            }

            val pageBlocks = mutableListOf<ReflowBlock>()
            var pageFirstParaMeta: PageParagraphHead? = null
            var pageLastParaMeta: PageParagraphTail? = null
            var hasSeenImageOnPage = false
            var currentText = StringBuilder()
            var prevLine: PdfTextLine? = null
            var currentFirstLine: PdfTextLine? = null
            var currentLastLine: PdfTextLine? = null

            fun flushParagraph() {
                val text = currentText.toString().trim()
                if (text.isNotEmpty()) {
                    val block = ReflowBlock.Paragraph(text)
                    if (pageBlocks.isEmpty() && !hasSeenImageOnPage && currentFirstLine != null) {
                        pageFirstParaMeta = PageParagraphHead(
                            firstLine = currentFirstLine!!,
                            metrics = pageMetrics
                        )
                    }
                    pageBlocks += block
                    pageLastParaMeta = currentLastLine?.let {
                        PageParagraphTail(
                            lastLine = it,
                            metrics = pageMetrics,
                            blockText = text
                        )
                    }
                }
                currentText.setLength(0)
                prevLine = null
                currentFirstLine = null
                currentLastLine = null
            }

            for (element in elements) {
                when (element) {
                    is PageElement.Img -> {
                        flushParagraph()
                        hasSeenImageOnPage = true
                        pageBlocks += ReflowBlock.Image(element.image.relativePath, element.image.alt, page.pageNumber)
                        pageLastParaMeta = null
                    }
                    is PageElement.Text -> {
                        val line = element.line
                        val trimmed = line.text.trim()
                        if (trimmed.isEmpty()) continue
                        if (PdfPages.isStandaloneChapter(trimmed)) {
                            flushParagraph()
                            pageBlocks += ReflowBlock.Heading(trimmed, page.pageNumber)
                            pageLastParaMeta = null
                            continue
                        }
                        val previous = prevLine
                        if (previous == null) {
                            currentText.append(trimmed)
                            currentFirstLine = line
                            currentLastLine = line
                            prevLine = line
                        } else if (shouldBreakParagraph(previous, line, pageMetrics)) {
                            flushParagraph()
                            currentText.append(trimmed)
                            currentFirstLine = line
                            currentLastLine = line
                            prevLine = line
                        } else {
                            val merged = joinLines(currentText.toString(), trimmed)
                            currentText.setLength(0)
                            currentText.append(merged)
                            currentLastLine = line
                            prevLine = line
                        }
                    }
                }
            }
            flushParagraph()

            // Cross-page paragraph continuation
            val canContinue = prevPageTailParagraph != null &&
                pageFirstParaMeta != null &&
                pageBlocks.firstOrNull() is ReflowBlock.Paragraph &&
                result.lastOrNull() is ReflowBlock.Paragraph &&
                shouldContinueAcrossPages(prevPageTailParagraph!!, pageFirstParaMeta!!)

            if (canContinue) {
                val prevParagraph = result.removeAt(result.lastIndex) as ReflowBlock.Paragraph
                val nextParagraph = pageBlocks.removeAt(0) as ReflowBlock.Paragraph
                val mergedText = joinLines(prevParagraph.text, nextParagraph.text)
                result += ReflowBlock.Paragraph(mergedText)
                if (pageBlocks.isEmpty() && pageLastParaMeta != null) {
                    pageLastParaMeta = pageLastParaMeta!!.copy(blockText = mergedText)
                }
            }
            result += pageBlocks
            prevPageTailParagraph = if (result.lastOrNull() is ReflowBlock.Paragraph) pageLastParaMeta else null
        }

        return result
    }

    fun reflowDocument(pages: List<PdfPageInput>, fallbackTitle: String): List<BookParser.StructuredChapter> {
        val reflowBlocks = reflowPagesToBlocks(pages)
        val pureImagePages = reflowBlocks
            .filter { it !is ReflowBlock.Paragraph }
            .let { _ ->
                val pageKinds = HashMap<Int, Pair<Boolean, Boolean>>()
                for (b in reflowBlocks) {
                    when (b) {
                        is ReflowBlock.Image -> if (b.pageNumber > 0) {
                            val prev = pageKinds[b.pageNumber] ?: (false to false)
                            pageKinds[b.pageNumber] = true to prev.second
                        }
                        is ReflowBlock.Heading -> if (b.pageNumber > 0) {
                            val prev = pageKinds[b.pageNumber] ?: (false to false)
                            pageKinds[b.pageNumber] = prev.first to true
                        }
                        is ReflowBlock.Paragraph -> Unit
                    }
                }
                // Also exclude any page that has non-empty text lines after edge-noise stripping
                val cleanedLines = stripEdgeNoise(pages)
                val pagesWithText = pages.indices
                    .filter { idx -> cleanedLines[idx].any { it.text.trim().isNotEmpty() } }
                    .map { pages[it].pageNumber }
                    .toSet()
                pageKinds.filter { (pageNum, flags) -> flags.first && !flags.second && pageNum !in pagesWithText }.keys
            }

        data class RawSection(
            val title: String,
            val hasHeading: Boolean,
            val headingPageNumber: Int,
            val items: MutableList<ReflowBlock>
        )

        val sections = mutableListOf<RawSection>()
        var currentSection: RawSection? = null
        val leadingItems = mutableListOf<ReflowBlock>()

        for (item in reflowBlocks) {
            when (item) {
                is ReflowBlock.Heading -> {
                    val sec = RawSection(
                        title = item.text,
                        hasHeading = true,
                        headingPageNumber = item.pageNumber,
                        items = mutableListOf()
                    )
                    sections += sec
                    currentSection = sec
                }
                is ReflowBlock.Paragraph, is ReflowBlock.Image -> {
                    val active = currentSection
                    if (active != null) {
                        active.items += item
                    } else {
                        leadingItems += item
                    }
                }
            }
        }

        // Rule A: Leading image-only section before the first Heading attaches to the top of the first Heading chapter
        val hasLeadingParagraph = leadingItems.any { it is ReflowBlock.Paragraph && it.text.isNotBlank() }
        if (leadingItems.isNotEmpty()) {
            if (!hasLeadingParagraph && sections.isNotEmpty()) {
                sections[0].items.addAll(0, leadingItems)
            } else {
                sections.add(
                    0,
                    RawSection(
                        title = fallbackTitle.ifBlank { "未命名" },
                        hasHeading = false,
                        headingPageNumber = 0,
                        items = leadingItems
                    )
                )
            }
        }

        // Rule B: Trailing images at the end of chapter i that belong to chapter (i+1)'s page or a pure-image page immediately before it
        for (i in 0 until sections.size - 1) {
            val cur = sections[i]
            val next = sections[i + 1]
            if (!next.hasHeading) continue
            val absorbed = mutableListOf<ReflowBlock.Image>()
            while (cur.items.isNotEmpty()) {
                val last = cur.items.last() as? ReflowBlock.Image ?: break
                val samePageAboveHeading = next.headingPageNumber > 0 && last.pageNumber == next.headingPageNumber
                val fromPureImagePage = last.pageNumber > 0 && last.pageNumber in pureImagePages
                if (samePageAboveHeading || fromPureImagePage) {
                    cur.items.removeAt(cur.items.lastIndex)
                    absorbed.add(0, last)
                } else {
                    break
                }
            }
            if (absorbed.isNotEmpty()) {
                next.items.addAll(0, absorbed)
            }
        }

        val chapters = sections
            .filter { it.items.isNotEmpty() || it.hasHeading }
            .map { sec ->
                val structuredBlocks = sec.items.mapNotNull { blk ->
                    when (blk) {
                        is ReflowBlock.Paragraph -> BookParser.StructuredBlock.Paragraph(blk.text)
                        is ReflowBlock.Image -> BookParser.StructuredBlock.Image(blk.relativePath, blk.alt)
                        is ReflowBlock.Heading -> null
                    }
                }
                BookParser.StructuredChapter(sec.title, structuredBlocks)
            }
            .ifEmpty {
                listOf(BookParser.StructuredChapter(fallbackTitle.ifBlank { "未命名" }, emptyList()))
            }

        return ChapterSanitizer.sanitizeStructured(chapters, fallbackTitle)
    }

    private data class BodyMetrics(
        val medianFontSize: Float,
        val medianLineGap: Float,
        val medianBaselineGap: Float,
        val bodyLeft: Float,
        val bodyRight: Float
    )

    private data class PageParagraphHead(val firstLine: PdfTextLine, val metrics: BodyMetrics)
    private data class PageParagraphTail(val lastLine: PdfTextLine, val metrics: BodyMetrics, val blockText: String)

    private sealed class PageElement(val yMid: Float, val yTop: Float, val x: Float, val order: Int) {
        class Text(val line: PdfTextLine, order: Int) : PageElement(line.yMid, line.yTop, line.x, order)
        class Img(val image: PdfEmbeddedImage, order: Int) : PageElement(image.yMid, image.yTop, image.x, order)
    }

    private fun computeBodyMetrics(lines: List<PdfTextLine>, fallback: BodyMetrics? = null): BodyMetrics {
        if (lines.isEmpty()) {
            return fallback ?: BodyMetrics(12f, 6f, 18f, 72f, 520f)
        }
        val fontSizes = lines.mapNotNull { it.fontSize.takeIf { s -> s > 0f } }.sorted()
        val medianFont = percentile(fontSizes, 0.5f) ?: fallback?.medianFontSize ?: 12f

        val sortedByY = lines.sortedWith(compareBy<PdfTextLine> { it.yTop }.thenBy { it.x })
        val lineGaps = mutableListOf<Float>()
        val baselineGaps = mutableListOf<Float>()
        for (i in 1 until sortedByY.size) {
            val prev = sortedByY[i - 1]
            val curr = sortedByY[i]
            val dy = curr.yBottom - prev.yBottom
            if (dy > medianFont * 0.4f && dy < medianFont * 5f) {
                baselineGaps += dy
                val gap = curr.yTop - prev.yBottom
                if (gap >= -medianFont * 0.2f && gap < medianFont * 4f) {
                    lineGaps += gap.coerceAtLeast(0f)
                }
            }
        }
        lineGaps.sort()
        baselineGaps.sort()

        val xs = lines.map { it.x }.sorted()
        val rights = lines.map { it.right }.sorted()
        val medianGap = percentile(lineGaps, 0.5f) ?: fallback?.medianLineGap ?: (medianFont * 0.5f)
        val medianBaseline = percentile(baselineGaps, 0.5f) ?: fallback?.medianBaselineGap ?: (medianFont * 1.5f)
        val bodyLeft = if (xs.size >= 3) percentile(xs, 0.20f)!! else minOf(xs.first(), fallback?.bodyLeft ?: xs.first())
        val bodyRight = if (rights.size >= 3) percentile(rights, 0.85f)!! else maxOf(rights.last(), fallback?.bodyRight ?: rights.last())

        return BodyMetrics(medianFont, medianGap, medianBaseline, bodyLeft, bodyRight)
    }

    private fun shouldBreakParagraph(prev: PdfTextLine, curr: PdfTextLine, metrics: BodyMetrics): Boolean {
        val font = metrics.medianFontSize.coerceAtLeast(6f)
        val lineGap = curr.yTop - prev.yBottom
        val baselineGap = curr.yBottom - prev.yBottom

        val isLargeGap = if (metrics.medianLineGap > 1f) {
            lineGap > metrics.medianLineGap * 1.45f && lineGap > font * 0.35f
        } else {
            metrics.medianBaselineGap > 1f && baselineGap > metrics.medianBaselineGap * 1.45f
        }
        if (isLargeGap) return true

        val hasIndent = (curr.x - metrics.bodyLeft) >= font * 1.2f
        if (hasIndent) return true

        val prevTrimmed = prev.text.trimEnd()
        val prevShort = prev.right < metrics.bodyRight - font * 2.5f
        if (prevShort && prevTrimmed.isNotEmpty() && prevTrimmed.last() in SENTENCE_END_CHARS) {
            return true
        }

        val currTrimmed = curr.text.trimStart()
        val prevNotFull = prev.right < metrics.bodyRight - font * 1.2f
        if (prevNotFull && listOrDialoguePattern.containsMatchIn(currTrimmed)) {
            return true
        }

        return false
    }

    private fun shouldContinueAcrossPages(tail: PageParagraphTail, head: PageParagraphHead): Boolean {
        val lastText = tail.lastLine.text.trimEnd()
        if (lastText.isEmpty()) return false
        if (lastText.last() in STRONG_SENTENCE_END_CHARS) return false
        val tailSpan = (tail.metrics.bodyRight - tail.metrics.bodyLeft).coerceAtLeast(tail.metrics.medianFontSize * 6f)
        val looksLikeShortTitle = lastText.length < 14 && tail.lastLine.width < tailSpan * 0.45f && tail.blockText.length < 24
        if (looksLikeShortTitle) return false
        val headIndented = (head.firstLine.x - head.metrics.bodyLeft) >= head.metrics.medianFontSize.coerceAtLeast(6f) * 1.2f
        if (headIndented) return false
        return true
    }

    private fun normalizeEdgeKey(text: String): String =
        text.trim().replace(Regex("\\d+"), "#").replace(Regex("\\s+"), " ")

    private fun percentile(sorted: List<Float>, p: Float): Float? {
        if (sorted.isEmpty()) return null
        val index = ((sorted.size - 1) * p).toInt().coerceIn(0, sorted.lastIndex)
        return sorted[index]
    }

    private fun Char.isAsciiLetter(): Boolean = this in 'A'..'Z' || this in 'a'..'z'

    private fun isCjkOrCjkPunct(ch: Char): Boolean {
        val code = ch.code
        return code in 0x4E00..0x9FFF ||
            code in 0x3400..0x4DBF ||
            code in 0x3000..0x303F ||
            code in 0xFF00..0xFFEF ||
            code in 0x2000..0x206F && ch in "“”‘’—…"
    }
}
