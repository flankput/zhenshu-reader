package com.yueye.reader.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext

data class BookSearchHit(
    val chapterIndex: Int,
    val chapterTitle: String,
    val localBlockIndex: Int,
    val globalBlockIndex: Int,
    val snippet: String,
    val matchStartInSnippet: Int,
    val matchEndInSnippet: Int
)

data class BookSearchResult(
    val query: String,
    val hits: List<BookSearchHit>,
    val reachedLimit: Boolean
)

/**
 * 书内流式全文检索引擎：
 * 复用 BookParser.readBlock 按块按需读取 source.txt，永不将整本 32 MiB 载入内存；
 * 支持协程随时取消、大小写无关匹配、命中前后上下文截取与单次上限保护。
 */
object BookSearchEngine {
    const val DEFAULT_MAX_HITS = 200
    private const val CONTEXT_BEFORE = 22
    private const val CONTEXT_AFTER = 38

    private val HEADING_PREFIX_REGEX = Regex("""^\s*#{1,6}\s+""", RegexOption.MULTILINE)
    private val QUOTE_PREFIX_REGEX = Regex("""^\s*>\s?""", RegexOption.MULTILINE)
    private val LIST_PREFIX_REGEX = Regex("""^\s*[-*+]\s+""", RegexOption.MULTILINE)
    private val BOLD_ITALIC_REGEX = Regex("""\*\*\*([^*]+)\*\*\*""")
    private val BOLD_REGEX = Regex("""\*\*([^*]+)\*\*""")
    private val ITALIC_REGEX = Regex("""\*([^*]+)\*""")
    private val STRIKE_REGEX = Regex("""~~([^~]+)~~""")
    private val CODE_REGEX = Regex("""`([^`]+)`""")
    private val ESCAPE_REGEX = Regex("""\\([\\`*_{}\[\]()#+\-.!>~])""")
    private val WHITESPACE_REGEX = Regex("""\s+""")

    /** 将块原始文本清洗为读者屏幕所见的纯文本，支持跨加粗/斜体边界检索且摘录无 Markdown 残留。 */
    internal fun normalizeForSearch(raw: String): String {
        if (raw.isBlank()) return ""
        return raw
            .replace(HEADING_PREFIX_REGEX, "")
            .replace(QUOTE_PREFIX_REGEX, "")
            .replace(LIST_PREFIX_REGEX, "")
            .replace(BOLD_ITALIC_REGEX, "$1")
            .replace(BOLD_REGEX, "$1")
            .replace(ITALIC_REGEX, "$1")
            .replace(STRIKE_REGEX, "$1")
            .replace(CODE_REGEX, "$1")
            .replace(ESCAPE_REGEX, "$1")
            .replace(WHITESPACE_REGEX, " ")
            .trim()
    }

    suspend fun search(
        source: File,
        chapters: List<Chapter>,
        blocks: List<Block>,
        query: String,
        maxHits: Int = DEFAULT_MAX_HITS,
        chapterSource: ((Int) -> File)? = null
    ): BookSearchResult = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty() || maxHits <= 0 || chapters.isEmpty() || blocks.isEmpty() || (chapterSource == null && !source.isFile)) {
            return@withContext BookSearchResult(cleanQuery, emptyList(), reachedLimit = false)
        }

        val hits = ArrayList<BookSearchHit>()
        var reachedLimit = false
        val localCounters = IntArray(chapters.size)

        for (block in blocks) {
            coroutineContext.ensureActive()
            val chIdx = block.chapter
            if (chIdx !in chapters.indices) continue
            val localIdx = localCounters[chIdx]
            localCounters[chIdx] = localIdx + 1

            if (block.kind == BlockKind.IMAGE || block.kind == BlockKind.RULE) continue

            val raw = runCatching { BookParser.readBlock(chapterSource?.invoke(chIdx) ?: source, block) }.getOrDefault("")
            if (raw.isEmpty()) continue

            val normalized = normalizeForSearch(raw)
            if (normalized.isEmpty()) continue
            var searchFrom = 0
            while (searchFrom < normalized.length) {
                coroutineContext.ensureActive()
                val matchIdx = normalized.indexOf(cleanQuery, startIndex = searchFrom, ignoreCase = true)
                if (matchIdx < 0) break

                if (hits.size >= maxHits) {
                    reachedLimit = true
                    break
                }

                val matchEnd = (matchIdx + cleanQuery.length).coerceAtMost(normalized.length)
                val snippetStart = (matchIdx - CONTEXT_BEFORE).coerceAtLeast(0)
                val snippetEnd = (matchEnd + CONTEXT_AFTER).coerceAtMost(normalized.length)
                val prefix = if (snippetStart > 0) "…" else ""
                val suffix = if (snippetEnd < normalized.length) "…" else ""
                val snippet = prefix + normalized.substring(snippetStart, snippetEnd) + suffix
                val startInSnippet = prefix.length + (matchIdx - snippetStart)
                val endInSnippet = (startInSnippet + (matchEnd - matchIdx)).coerceAtMost(snippet.length)

                hits += BookSearchHit(
                    chapterIndex = chIdx,
                    chapterTitle = chapters[chIdx].title,
                    localBlockIndex = localIdx,
                    globalBlockIndex = block.index,
                    snippet = snippet,
                    matchStartInSnippet = startInSnippet,
                    matchEndInSnippet = endInSnippet
                )
                searchFrom = matchEnd.coerceAtLeast(matchIdx + 1)
            }
            if (reachedLimit) break
        }

        BookSearchResult(
            query = cleanQuery,
            hits = hits,
            reachedLimit = reachedLimit
        )
    }
}
