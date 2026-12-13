package com.yueye.reader.core

import java.io.File

/**
 * 统一分章清洗引擎：
 * 1. 识别并剥离文前冗余「章节目录 / 目录 / Table of Contents」引导区块；
 * 2. 识别并剥离无引导头但连续出现的空目录条目（带字数后缀、点线页码或与后文正文章号重复）；
 * 3. 兜底禁止生成空章（无有效正文/图片/引用/列表块的章节）；
 * 4. 保护短日记、卷首序言与卷首插图不被误删。
 */
object ChapterSanitizer {
    private val tocHeaderPattern = Regex(
        """^(?:章节目录|目\s*录|contents|table\s+of\s+contents)\s*[:：]?\s*$""",
        RegexOption.IGNORE_CASE
    )
    private val tocSuffixPattern = Regex(
        """(?:（|\()\s*\d+\s*字\s*(?:）|\))\s*$|(?:…+|\.{2,}|·{3,}|—{2,})\s*\d+\s*$"""
    )
    private val tocLineCandidatePattern = Regex(
        """^(?:第\s*[0-9零〇一二三四五六七八九十百千万两]+\s*[章回卷篇节]|序章|序言|楔子|引子|尾声|后记|番外|Chapter\s+[0-9IVXLCDM]+|\d+[.、\s]+).+$""",
        RegexOption.IGNORE_CASE
    )
    private val dividerLinePattern = Regex("""^\s*(?:[-*_—–·•=]{3,})\s*$""")
    private val cnKeyPattern = Regex("""第\s*([0-9零〇一二三四五六七八九十百千万两]+)\s*([章回卷篇节])""")
    private val enKeyPattern = Regex("""^Chapter\s+([0-9IVXLCDM]+)\b""", RegexOption.IGNORE_CASE)
    private val specialKeyPattern = Regex("""^(序章|序言|楔子|引子|尾声|后记|番外)\b""")

    internal fun isTocHeaderLine(line: String): Boolean = tocHeaderPattern.matches(line.trim())

    internal fun hasTocStatsOrPageSuffix(line: String): Boolean = tocSuffixPattern.containsMatchIn(line.trim())

    internal fun extractChapterKey(title: String): String? {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) return null
        cnKeyPattern.find(trimmed)?.let { m ->
            return "cn:${m.groupValues[1]}:${m.groupValues[2]}"
        }
        enKeyPattern.find(trimmed)?.let { m ->
            return "en:${m.groupValues[1].lowercase()}"
        }
        specialKeyPattern.find(trimmed)?.let { m ->
            return "sp:${m.groupValues[1]}"
        }
        return null
    }

    private fun isStructuredBlockEffective(block: BookParser.StructuredBlock, chapterTitle: String): Boolean {
        return when (block) {
            is BookParser.StructuredBlock.Image,
            is BookParser.StructuredBlock.Quote,
            is BookParser.StructuredBlock.ListItem -> true
            is BookParser.StructuredBlock.Subheading,
            BookParser.StructuredBlock.Rule -> false
            is BookParser.StructuredBlock.Paragraph -> {
                val trimmed = block.text.trim()
                trimmed.isNotEmpty() && trimmed != chapterTitle.trim()
            }
        }
    }

    private fun stripInlineTocLinesFromLeadingChapter(
        chapter: BookParser.StructuredChapter,
        nextChaptersHaveBody: Boolean
    ): BookParser.StructuredChapter? {
        if (chapter.blocks.isEmpty()) {
            return if (isTocHeaderLine(chapter.title)) null else chapter
        }

        val cleanedBlocks = mutableListOf<BookParser.StructuredBlock>()
        var strippedToc = false

        for (block in chapter.blocks) {
            if (block !is BookParser.StructuredBlock.Paragraph) {
                cleanedBlocks += block
                continue
            }
            val lines = block.text.replace("\r\n", "\n").replace('\r', '\n').split('\n')
            val outLines = mutableListOf<String>()
            var inToc = false
            var removedInBlock = 0
            for (rawLine in lines) {
                val trimmed = rawLine.trim()
                if (!inToc) {
                    if (isTocHeaderLine(trimmed)) {
                        inToc = true
                        strippedToc = true
                        continue
                    }
                    outLines += rawLine
                } else {
                    val isCandidate = trimmed.isEmpty() ||
                        dividerLinePattern.matches(trimmed) ||
                        hasTocStatsOrPageSuffix(trimmed) ||
                        tocLineCandidatePattern.matches(trimmed) ||
                        PdfPages.isStandaloneChapter(trimmed)
                    if (isCandidate) {
                        if (trimmed.isNotEmpty()) removedInBlock++
                    } else {
                        inToc = false
                        outLines += rawLine
                    }
                }
            }
            val remaining = outLines.joinToString("\n").trim()
            if (remaining.isNotEmpty()) {
                cleanedBlocks += BookParser.StructuredBlock.Paragraph(remaining)
            } else if (removedInBlock > 0 || strippedToc) {
                strippedToc = true
            }
        }

        val effectiveAfter = cleanedBlocks.any { isStructuredBlockEffective(it, chapter.title) }
        if (isTocHeaderLine(chapter.title) && !effectiveAfter) return null
        if (strippedToc && !effectiveAfter && nextChaptersHaveBody) return null
        return chapter.copy(blocks = cleanedBlocks)
    }

    fun sanitizeStructured(
        chapters: List<BookParser.StructuredChapter>,
        fallbackTitle: String
    ): List<BookParser.StructuredChapter> {
        if (chapters.isEmpty()) return emptyList()
        val working = chapters.toMutableList()

        // 1. 先检查第 0 章是否内嵌「章节目录」文本清单并清理
        if (working.isNotEmpty()) {
            val restHasBody = working.drop(1).any { ch ->
                ch.blocks.any { isStructuredBlockEffective(it, ch.title) }
            }
            val cleanedFirst = stripInlineTocLinesFromLeadingChapter(working[0], restHasBody)
            if (cleanedFirst == null) {
                working.removeAt(0)
            } else {
                working[0] = cleanedFirst
            }
        }

        if (working.isEmpty()) {
            return fallbackStructured(chapters, fallbackTitle)
        }

        // 2. 计算每章是否含有效正文
        val hasBodyFlags = working.map { ch ->
            ch.blocks.any { isStructuredBlockEffective(it, ch.title) }
        }

        // 3. 识别文首连续无正文段落（情形 A：引导式目录；情形 B：无引导连排目录）
        var leadingEmptyCount = 0
        while (leadingEmptyCount < working.size && !hasBodyFlags[leadingEmptyCount]) {
            leadingEmptyCount++
        }

        var dropLeadingCount = 0
        if (leadingEmptyCount > 0) {
            val firstTitleIsToc = isTocHeaderLine(working[0].title)
            val laterBodyKeys = mutableSetOf<String>()
            val laterBodyTitles = mutableSetOf<String>()
            for (i in leadingEmptyCount until working.size) {
                if (hasBodyFlags[i]) {
                    laterBodyTitles += working[i].title.trim()
                    extractChapterKey(working[i].title)?.let { laterBodyKeys += it }
                }
            }

            if (firstTitleIsToc) {
                // 情形 A：目录引导标题 + 至少 1 个后续章节或目录项
                if (leadingEmptyCount >= 2 || laterBodyTitles.isNotEmpty()) {
                    dropLeadingCount = leadingEmptyCount
                }
            } else if (leadingEmptyCount >= 3) {
                // 情形 B：无引导头但连续 >= 3 条无正文目录项
                val leading = working.subList(0, leadingEmptyCount)
                val suffixMatches = leading.count { hasTocStatsOrPageSuffix(it.title) }
                val repeatMatches = leading.count { ch ->
                    val t = ch.title.trim()
                    val k = extractChapterKey(t)
                    t in laterBodyTitles || (k != null && k in laterBodyKeys)
                }
                if (suffixMatches >= 2 || repeatMatches >= 2) {
                    dropLeadingCount = leadingEmptyCount
                }
            }
        }

        val afterToc = if (dropLeadingCount > 0 && dropLeadingCount < working.size) {
            working.subList(dropLeadingCount, working.size)
        } else {
            working
        }

        // 4. 禁空章清洗 Pass：仅保留含有效内容块的章节
        val result = afterToc.filter { ch ->
            ch.blocks.any { isStructuredBlockEffective(it, ch.title) }
        }

        return if (result.isNotEmpty()) result else fallbackStructured(chapters, fallbackTitle)
    }

    private fun fallbackStructured(
        original: List<BookParser.StructuredChapter>,
        fallbackTitle: String
    ): List<BookParser.StructuredChapter> {
        val allBlocks = original.flatMap { it.blocks }
        if (allBlocks.isEmpty()) {
            return listOf(BookParser.StructuredChapter(fallbackTitle.ifBlank { "未命名" }, emptyList()))
        }
        val title = original.firstOrNull { it.title.isNotBlank() && !isTocHeaderLine(it.title) }?.title
            ?: fallbackTitle.ifBlank { "未命名" }
        return listOf(BookParser.StructuredChapter(title, allBlocks))
    }

    /**
     * 对已落盘 `source.txt` 的索引结构执行纯内存清洗（用于 BookParser.index 与 0.3.0 旧书迁移）。
     * 不会改动 `source.txt` 字节内容，仅重算 Chapter/Block 列表与下标。
     */
    fun sanitizeIndexed(
        chapters: List<Chapter>,
        blocks: List<Block>,
        source: File,
        fallbackTitle: String
    ): Pair<List<Chapter>, List<Block>> {
        if (chapters.isEmpty() || blocks.isEmpty()) return chapters to blocks

        val blocksByChapter = Array(chapters.size) { mutableListOf<Block>() }
        for (block in blocks) {
            if (block.chapter in chapters.indices) {
                blocksByChapter[block.chapter].add(block)
            }
        }

        fun readSnippet(block: Block): String = runCatching {
            BookParser.readBlock(source, block)
        }.getOrDefault("")

        fun isBlockEffective(block: Block, chapterTitle: String): Boolean {
            return when (block.kind) {
                BlockKind.IMAGE, BlockKind.QUOTE, BlockKind.LIST_ITEM -> true
                BlockKind.HEADING, BlockKind.SUBHEADING, BlockKind.RULE -> false
                BlockKind.PARAGRAPH -> {
                    val text = readSnippet(block).trim()
                    text.isNotEmpty() && text != chapterTitle.trim()
                }
            }
        }

        // 筛选出每章清洗后的块（若第 0 章开头包含「章节目录」纯文本行，先剔除对应纯目录块）
        val chapterWorking = chapters.mapIndexed { idx, ch ->
            val chBlocks = blocksByChapter[idx].toMutableList()
            if (idx == 0 && chBlocks.isNotEmpty()) {
                val firstEffective = chBlocks.firstOrNull { it.kind == BlockKind.PARAGRAPH }
                if (firstEffective != null) {
                    val text = readSnippet(firstEffective)
                    val lines = text.replace("\r\n", "\n").split('\n')
                    if (lines.any { isTocHeaderLine(it) }) {
                        var inToc = false
                        val kept = mutableListOf<String>()
                        for (line in lines) {
                            val t = line.trim()
                            if (!inToc && isTocHeaderLine(t)) {
                                inToc = true
                                continue
                            }
                            if (inToc) {
                                val isCandidate = t.isEmpty() ||
                                    dividerLinePattern.matches(t) ||
                                    hasTocStatsOrPageSuffix(t) ||
                                    tocLineCandidatePattern.matches(t) ||
                                    PdfPages.isStandaloneChapter(t)
                                if (!isCandidate) {
                                    inToc = false
                                    kept += line
                                }
                            } else {
                                kept += line
                            }
                        }
                        if (kept.all { it.isBlank() }) {
                            chBlocks.remove(firstEffective)
                        }
                    }
                }
            }
            ch to chBlocks
        }.toMutableList()

        val hasBodyFlags = chapterWorking.map { (ch, chBlocks) ->
            chBlocks.any { isBlockEffective(it, ch.title) }
        }

        var leadingEmptyCount = 0
        while (leadingEmptyCount < chapterWorking.size && !hasBodyFlags[leadingEmptyCount]) {
            leadingEmptyCount++
        }

        var dropLeadingCount = 0
        if (leadingEmptyCount > 0) {
            val firstTitleIsToc = isTocHeaderLine(chapterWorking[0].first.title)
            val laterBodyKeys = mutableSetOf<String>()
            val laterBodyTitles = mutableSetOf<String>()
            for (i in leadingEmptyCount until chapterWorking.size) {
                if (hasBodyFlags[i]) {
                    val t = chapterWorking[i].first.title.trim()
                    laterBodyTitles += t
                    extractChapterKey(t)?.let { laterBodyKeys += it }
                }
            }
            if (firstTitleIsToc) {
                if (leadingEmptyCount >= 2 || laterBodyTitles.isNotEmpty()) {
                    dropLeadingCount = leadingEmptyCount
                }
            } else if (leadingEmptyCount >= 3) {
                val leading = chapterWorking.subList(0, leadingEmptyCount)
                val suffixMatches = leading.count { hasTocStatsOrPageSuffix(it.first.title) }
                val repeatMatches = leading.count { (ch, _) ->
                    val t = ch.title.trim()
                    val k = extractChapterKey(t)
                    t in laterBodyTitles || (k != null && k in laterBodyKeys)
                }
                if (suffixMatches >= 2 || repeatMatches >= 2) {
                    dropLeadingCount = leadingEmptyCount
                }
            }
        }

        val afterToc = if (dropLeadingCount > 0 && dropLeadingCount < chapterWorking.size) {
            chapterWorking.subList(dropLeadingCount, chapterWorking.size)
        } else {
            chapterWorking
        }

        val nonEmptyChapters = afterToc.filter { (ch, chBlocks) ->
            chBlocks.any { isBlockEffective(it, ch.title) }
        }

        if (nonEmptyChapters.isEmpty()) {
            // 兜底：保留所有非空原始块为单章
            val keptBlocks = blocks.mapIndexed { idx, b -> b.copy(index = idx, chapter = 0) }
            val start = keptBlocks.firstOrNull()?.start ?: 0L
            val end = keptBlocks.lastOrNull()?.end ?: 0L
            val title = chapters.firstOrNull { !isTocHeaderLine(it.title) }?.title ?: fallbackTitle.ifBlank { "未命名" }
            return listOf(Chapter(0, title, start, end, 0, keptBlocks.size)) to keptBlocks
        }

        val newChapters = ArrayList<Chapter>(nonEmptyChapters.size)
        val newBlocks = ArrayList<Block>(blocks.size)
        for ((newChIdx, pair) in nonEmptyChapters.withIndex()) {
            val (oldCh, chBlocks) = pair
            val blockStart = newBlocks.size
            for (blk in chBlocks) {
                newBlocks += blk.copy(index = newBlocks.size, chapter = newChIdx)
            }
            val chStart = chBlocks.firstOrNull()?.start ?: oldCh.start
            val chEnd = chBlocks.lastOrNull()?.end ?: oldCh.end
            newChapters += Chapter(
                index = newChIdx,
                title = oldCh.title,
                start = chStart,
                end = chEnd,
                blockStart = blockStart,
                blockEnd = newBlocks.size
            )
        }
        return newChapters to newBlocks
    }
}
