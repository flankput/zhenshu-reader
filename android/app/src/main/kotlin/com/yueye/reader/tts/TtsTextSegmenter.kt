package com.yueye.reader.tts

/**
 * 净化后的朗读文本与原文字符下标的双向映射表：
 * spoken[i] 对应原文 raw 的半开区间 [spokenToRawStart[i], spokenToRawEnd[i])。
 */
data class SpokenTextMap(
    val raw: String,
    val spoken: String,
    val spokenToRawStart: IntArray,
    val spokenToRawEnd: IntArray
) {
    /** 将朗读文本半开区间 [spokenStart, spokenEnd) 精确反投影回原文半开区间 Pair(rawStart, rawEnd)。 */
    fun mapSpokenToRawSpan(spokenStart: Int, spokenEnd: Int): Pair<Int, Int> {
        if (spoken.isEmpty() || spokenToRawStart.isEmpty()) return 0 to 0
        val safeStart = spokenStart.coerceIn(0, spoken.lastIndex)
        val safeEndIdx = (spokenEnd - 1).coerceIn(safeStart, spoken.lastIndex)
        val rawStart = spokenToRawStart[safeStart].coerceIn(0, raw.length)
        val rawEnd = spokenToRawEnd[safeEndIdx].coerceIn(rawStart, raw.length)
        return rawStart to rawEnd
    }

    /** 返回 Kotlin 闭区间 IntRange（用于高亮叠加，空区间返回 IntRange.EMPTY）。 */
    fun rawRangeForSpoken(spokenStart: Int, spokenEnd: Int): IntRange {
        val (s, e) = mapSpokenToRawSpan(spokenStart, spokenEnd)
        return if (e > s) s until e else IntRange.EMPTY
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SpokenTextMap) return false
        return raw == other.raw &&
            spoken == other.spoken &&
            spokenToRawStart.contentEquals(other.spokenToRawStart) &&
            spokenToRawEnd.contentEquals(other.spokenToRawEnd)
    }

    override fun hashCode(): Int {
        var result = raw.hashCode()
        result = 31 * result + spoken.hashCode()
        result = 31 * result + spokenToRawStart.contentHashCode()
        result = 31 * result + spokenToRawEnd.contentHashCode()
        return result
    }
}

/**
 * 句子级朗读切片：同时保留在净化朗读文本与原文中的半开字符区间 [start, end)。
 */
data class TtsSentence(
    val index: Int,
    val text: String,
    val spokenStart: Int,
    val spokenEnd: Int,
    val rawStart: Int,
    val rawEnd: Int
)

private const val SENTENCE_END_CHARS = "。！？!?；;\n"
private const val CLOSING_PAIR_CHARS = "”’』」）】》)\"'"
private const val CLAUSE_SPLIT_CHARS = "，、,：: "
private const val ESCAPABLE_MD_CHARS = "\\`*_{}[]()#+-.!>~"
private val PURE_DECORATIVE_LINE_REGEX = Regex("""^\s*(?:[-*_=\u2500\u2501~·•]{3,}|—{2,})\s*$""")
private val HEADING_PREFIX_REGEX = Regex("""^\s*#{1,6}\s+""")
private val QUOTE_PREFIX_REGEX = Regex("""^\s*>\s?""")
private val LIST_PREFIX_REGEX = Regex("""^\s*[-*+]\s+""")
private val URL_REGEX = Regex("""^https?://[^\s\u3000<>()\[\]{}"'，。！？；：]+""", RegexOption.IGNORE_CASE)
private val INLINE_DECORATIVE_REGEX = Regex("""^(?:-{3,}|={3,}|_{3,}|─{3,}|━{3,}|—{3,}|~{3,})""")

private class IntList(initialCapacity: Int = 64) {
    private var data = IntArray(initialCapacity.coerceAtLeast(8))
    var size: Int = 0
        private set

    fun add(value: Int) {
        if (size == data.size) {
            data = data.copyOf(data.size * 2)
        }
        data[size++] = value
    }

    operator fun get(index: Int): Int = data[index]

    fun removeLast() {
        if (size > 0) size--
    }

    fun toIntArray(): IntArray = data.copyOf(size)
}

private fun isCjkOrFullWidth(ch: Char): Boolean {
    val code = ch.code
    return code in 0x3000..0x9FFF ||
        code in 0xF900..0xFAFF ||
        code in 0xFF00..0xFFEF
}

private fun isHardLineBoundaryPrev(ch: Char): Boolean =
    ch in "。！？!?；;：:…”’』」）】"

private data class RawLineSlice(val start: Int, val end: Int, val newlineStart: Int, val newlineEnd: Int)

private fun splitRawLines(raw: String): List<RawLineSlice> {
    val result = mutableListOf<RawLineSlice>()
    var pos = 0
    val len = raw.length
    while (pos <= len) {
        var lineEnd = pos
        while (lineEnd < len && raw[lineEnd] != '\n' && raw[lineEnd] != '\r') {
            lineEnd++
        }
        val nlStart = lineEnd
        var nlEnd = lineEnd
        if (nlEnd < len) {
            if (raw[nlEnd] == '\r' && nlEnd + 1 < len && raw[nlEnd + 1] == '\n') {
                nlEnd += 2
            } else {
                nlEnd += 1
            }
        }
        result += RawLineSlice(pos, lineEnd, nlStart, nlEnd)
        if (nlEnd == len) {
            if (nlStart < len) {
                // trailing newline ended the string
                break
            }
            break
        }
        pos = nlEnd
    }
    return result
}

/**
 * 朗读文本智能净化，同时维护每个净化后字符与原文的精确映射 SpokenTextMap：
 * 1. 剥离 Markdown 标题/引用/列表前缀与行内强调/代码/删除线/链接语法；
 * 2. 折叠 PDF 生硬断行（中文断行无缝拼接、英文断行补空格，句末断行与空行保留边界）；
 * 3. 过滤纯装饰分割线（如 --- / *** / === / ——）与 http(s):// 链接。
 */
fun sanitizeTextForSpeech(raw: String): SpokenTextMap {
    if (raw.isBlank()) {
        return SpokenTextMap(raw = raw, spoken = "", spokenToRawStart = IntArray(0), spokenToRawEnd = IntArray(0))
    }

    val rawChars = StringBuilder(raw.length)
    val rawStarts = IntList(raw.length)
    val rawEnds = IntList(raw.length)

    fun appendChar(ch: Char, s: Int, e: Int) {
        rawChars.append(ch)
        rawStarts.add(s)
        rawEnds.add(e)
    }

    fun emitRange(start: Int, end: Int) {
        var i = start
        while (i < end) {
            val ch = raw[i]
            // 1. Backslash escape
            if (ch == '\\' && i + 1 < end && raw[i + 1] in ESCAPABLE_MD_CHARS) {
                appendChar(raw[i + 1], i, i + 2)
                i += 2
                continue
            }
            // 2. Markdown link [label](url)
            if (ch == '[') {
                val closeBracket = raw.indexOf(']', i + 1)
                if (closeBracket in (i + 2) until end && closeBracket + 1 < end && raw[closeBracket + 1] == '(') {
                    val closeParen = raw.indexOf(')', closeBracket + 2)
                    if (closeParen in (closeBracket + 2) until end) {
                        emitRange(i + 1, closeBracket)
                        i = closeParen + 1
                        continue
                    }
                }
            }
            // 3. Bare http(s):// URL
            if ((ch == 'h' || ch == 'H') && i + 7 < end) {
                val urlMatch = URL_REGEX.find(raw.substring(i, end))
                if (urlMatch != null) {
                    i += urlMatch.value.length
                    continue
                }
            }
            // 4. Inline emphasis / strike / code (check *** before ** before *)
            if (ch == '*' && i + 2 < end && raw[i + 1] == '*' && raw[i + 2] == '*') {
                val close = raw.indexOf("***", i + 3)
                if (close in (i + 4) until end) {
                    emitRange(i + 3, close)
                    i = close + 3
                    continue
                }
                // Standalone decorative ***
                var runEnd = i + 3
                while (runEnd < end && raw[runEnd] == '*') runEnd++
                i = runEnd
                continue
            }
            if (ch == '*' && i + 1 < end && raw[i + 1] == '*') {
                val close = raw.indexOf("**", i + 2)
                if (close in (i + 3) until end) {
                    emitRange(i + 2, close)
                    i = close + 2
                    continue
                }
            }
            if (ch == '*') {
                val close = raw.indexOf('*', i + 1)
                if (close in (i + 2) until end) {
                    emitRange(i + 1, close)
                    i = close + 1
                    continue
                }
            }
            if (ch == '~' && i + 1 < end && raw[i + 1] == '~') {
                val close = raw.indexOf("~~", i + 2)
                if (close in (i + 3) until end) {
                    emitRange(i + 2, close)
                    i = close + 2
                    continue
                }
            }
            if (ch == '`') {
                val close = raw.indexOf('`', i + 1)
                if (close in (i + 2) until end) {
                    for (k in (i + 1) until close) {
                        appendChar(raw[k], k, k + 1)
                    }
                    i = close + 1
                    continue
                }
            }
            // 5. Inline decorative divider runs (--- / === / ___ / ─── / ———, preserving standard Chinese ——)
            if (ch == '-' || ch == '=' || ch == '_' || ch == '─' || ch == '━' || ch == '—' || ch == '~') {
                val decMatch = INLINE_DECORATIVE_REGEX.find(raw.substring(i, end))
                if (decMatch != null) {
                    i += decMatch.value.length
                    continue
                }
            }
            appendChar(ch, i, i + 1)
            i++
        }
    }

    val lines = splitRawLines(raw)
    var hadGapSinceLastLine = false
    var lastNewlineStart = 0
    var lastNewlineEnd = 0
    var hasPreviousContent = false

    for (line in lines) {
        val lineText = raw.substring(line.start, line.end)
        if (lineText.isBlank() || PURE_DECORATIVE_LINE_REGEX.matches(lineText)) {
            if (hasPreviousContent) {
                hadGapSinceLastLine = true
                lastNewlineStart = line.newlineStart
                lastNewlineEnd = line.newlineEnd.coerceAtLeast(line.newlineStart)
            }
            continue
        }

        // Strip Markdown line prefixes while keeping exact raw index
        var bodyStart = line.start
        var prefixChanged = true
        while (prefixChanged && bodyStart < line.end) {
            prefixChanged = false
            val slice = raw.substring(bodyStart, line.end)
            val m = HEADING_PREFIX_REGEX.find(slice)
                ?: QUOTE_PREFIX_REGEX.find(slice)
                ?: LIST_PREFIX_REGEX.find(slice)
            if (m != null) {
                bodyStart += m.value.length
                prefixChanged = true
            }
        }
        while (bodyStart < line.end && (raw[bodyStart] == ' ' || raw[bodyStart] == '\t')) {
            bodyStart++
        }
        var bodyEnd = line.end
        while (bodyEnd > bodyStart && (raw[bodyEnd - 1] == ' ' || raw[bodyEnd - 1] == '\t')) {
            bodyEnd--
        }
        if (bodyStart >= bodyEnd) {
            if (hasPreviousContent) hadGapSinceLastLine = true
            continue
        }

        // Join with previous line: preserve boundary on blank line / sentence end; fold PDF hard wrap otherwise
        if (hasPreviousContent && rawChars.isNotEmpty()) {
            var lastIdx = rawChars.length - 1
            while (lastIdx >= 0 && (rawChars[lastIdx] == ' ' || rawChars[lastIdx] == '\t')) {
                lastIdx--
            }
            val prevChar = if (lastIdx >= 0) rawChars[lastIdx] else '\u0000'
            val nextChar = raw[bodyStart]
            val nlS = lastNewlineStart.coerceIn(0, raw.length)
            val nlE = lastNewlineEnd.coerceIn(nlS, raw.length)
            when {
                hadGapSinceLastLine || isHardLineBoundaryPrev(prevChar) -> {
                    appendChar('\n', nlS, nlE)
                }
                isCjkOrFullWidth(prevChar) || isCjkOrFullWidth(nextChar) -> {
                    // Fold PDF CJK hard wrap with zero space
                }
                else -> {
                    appendChar(' ', nlS, nlE)
                }
            }
        }

        val beforeLen = rawChars.length
        emitRange(bodyStart, bodyEnd)
        if (rawChars.length > beforeLen) {
            hasPreviousContent = true
            hadGapSinceLastLine = false
            lastNewlineStart = line.newlineStart
            lastNewlineEnd = line.newlineEnd.coerceAtLeast(line.newlineStart)
        }
    }

    // Normalize horizontal whitespace runs & trim around newlines / ends
    val outChars = StringBuilder(rawChars.length)
    val outStarts = IntList(rawChars.length)
    val outEnds = IntList(rawChars.length)

    var idx = 0
    val total = rawChars.length
    while (idx < total) {
        val c = rawChars[idx]
        if (c == '\n') {
            // Trim trailing spaces before newline while keeping parallel arrays aligned
            while (outChars.isNotEmpty() && outChars[outChars.length - 1] == ' ') {
                outChars.setLength(outChars.length - 1)
                outStarts.removeLast()
                outEnds.removeLast()
            }
            if (outChars.isNotEmpty() && outChars[outChars.length - 1] != '\n') {
                outChars.append('\n')
                outStarts.add(rawStarts[idx])
                outEnds.add(rawEnds[idx])
            }
            idx++
            continue
        }
        if (c == ' ' || c == '\t' || c == '\u00A0') {
            val runStart = rawStarts[idx]
            var runEnd = rawEnds[idx]
            while (idx + 1 < total && (rawChars[idx + 1] == ' ' || rawChars[idx + 1] == '\t' || rawChars[idx + 1] == '\u00A0')) {
                idx++
                runEnd = rawEnds[idx]
            }
            val nextNonSpaceIsNewline = (idx + 1 < total && rawChars[idx + 1] == '\n')
            val isAtEnd = idx + 1 >= total
            if (outChars.isNotEmpty() && outChars[outChars.length - 1] != '\n' && outChars[outChars.length - 1] != ' ' && !nextNonSpaceIsNewline && !isAtEnd) {
                outChars.append(' ')
                outStarts.add(runStart)
                outEnds.add(runEnd)
            }
            idx++
            continue
        }
        outChars.append(c)
        outStarts.add(rawStarts[idx])
        outEnds.add(rawEnds[idx])
        idx++
    }

    // Trim any trailing newline/space while keeping parallel arrays exact
    var finalLen = outChars.length
    while (finalLen > 0 && (outChars[finalLen - 1] == ' ' || outChars[finalLen - 1] == '\n')) {
        finalLen--
    }
    val spoken = outChars.substring(0, finalLen)
    return SpokenTextMap(
        raw = raw,
        spoken = spoken,
        spokenToRawStart = outStarts.toIntArray().copyOf(finalLen),
        spokenToRawEnd = outEnds.toIntArray().copyOf(finalLen)
    )
}

/**
 * 句子级切分（直接输入净化后文本）：
 * - 按中英文句末标点切分，成对引号/括号（如 。” ！）归属前句不拆分；
 * - 超长无标点段在 maxChars 限制内按逗号/空格折分，绝不拆裂 UTF-16 代理对。
 */
fun splitIntoSentences(cleanText: String, maxChars: Int = 220): List<TtsSentence> {
    if (cleanText.isBlank()) return emptyList()
    val identityStarts = IntArray(cleanText.length) { it }
    val identityEnds = IntArray(cleanText.length) { it + 1 }
    return splitIntoSentences(
        SpokenTextMap(cleanText, cleanText, identityStarts, identityEnds),
        maxChars = maxChars
    )
}

/**
 * 句子级切分（带 SpokenTextMap，自动反投影每句的原文 [rawStart, rawEnd) 区间）。
 */
fun splitIntoSentences(map: SpokenTextMap, maxChars: Int = 220): List<TtsSentence> {
    val text = map.spoken
    if (text.isBlank()) return emptyList()
    val safeMax = maxChars.coerceAtLeast(20)
    val result = mutableListOf<TtsSentence>()

    fun emitTrimmedSpan(spanStart: Int, spanEnd: Int) {
        var s = spanStart.coerceIn(0, text.length)
        var e = spanEnd.coerceIn(s, text.length)
        while (s < e && text[s].isWhitespace()) s++
        while (e > s && text[e - 1].isWhitespace()) e--
        if (s >= e) return

        // If within maxChars, emit directly; otherwise sub-split on clause/whitespace boundaries
        var cursor = s
        while (cursor < e) {
            if (e - cursor <= safeMax) {
                val (rawS, rawE) = map.mapSpokenToRawSpan(cursor, e)
                result += TtsSentence(
                    index = result.size,
                    text = text.substring(cursor, e),
                    spokenStart = cursor,
                    spokenEnd = e,
                    rawStart = rawS,
                    rawEnd = rawE
                )
                break
            }
            val hardEnd = (cursor + safeMax).coerceAtMost(e)
            val minSearch = (cursor + safeMax / 2).coerceAtLeast(cursor + 1)
            var splitPos = -1
            for (i in hardEnd - 1 downTo minSearch) {
                if (text[i] in CLAUSE_SPLIT_CHARS) {
                    splitPos = i + 1
                    break
                }
            }
            var pieceEnd = if (splitPos > cursor) splitPos else hardEnd
            // Respect UTF-16 surrogate pairs
            if (pieceEnd < e && pieceEnd > cursor &&
                Character.isHighSurrogate(text[pieceEnd - 1]) &&
                Character.isLowSurrogate(text[pieceEnd])
            ) {
                pieceEnd--
            }
            pieceEnd = pieceEnd.coerceAtLeast(cursor + 1)

            var pStart = cursor
            var pEnd = pieceEnd
            while (pStart < pEnd && text[pStart].isWhitespace()) pStart++
            while (pEnd > pStart && text[pEnd - 1].isWhitespace()) pEnd--
            if (pStart < pEnd) {
                val (rawS, rawE) = map.mapSpokenToRawSpan(pStart, pEnd)
                result += TtsSentence(
                    index = result.size,
                    text = text.substring(pStart, pEnd),
                    spokenStart = pStart,
                    spokenEnd = pEnd,
                    rawStart = rawS,
                    rawEnd = rawE
                )
            }
            cursor = pieceEnd
            while (cursor < e && text[cursor].isWhitespace()) cursor++
        }
    }

    var sentenceStart = 0
    var i = 0
    val len = text.length
    while (i < len) {
        val c = text[i]
        val isEnglishPeriodBoundary = c == '.' &&
            !(i > 0 && text[i - 1].isDigit() && i + 1 < len && text[i + 1].isDigit()) &&
            (i + 1 >= len || text[i + 1].isWhitespace() || text[i + 1] in CLOSING_PAIR_CHARS)
        val isBoundary = c in SENTENCE_END_CHARS || isEnglishPeriodBoundary

        if (isBoundary) {
            if (c == '\n') {
                emitTrimmedSpan(sentenceStart, i)
                i++
                sentenceStart = i
                continue
            }
            var end = i + 1
            // Keep consecutive sentence-ending marks together (e.g. ？！ / ...)
            while (end < len && text[end] in "。！？!?….") {
                end++
            }
            // Keep closing quotation marks / brackets attached to preceding sentence (e.g. 。”)
            while (end < len && text[end] in CLOSING_PAIR_CHARS) {
                end++
            }
            emitTrimmedSpan(sentenceStart, end)
            i = end
            sentenceStart = end
            continue
        }
        i++
    }
    if (sentenceStart < len) {
        emitTrimmedSpan(sentenceStart, len)
    }
    return result
}

/** 一步完成净化映射与句子级切分。 */
fun segmentBlockForSpeech(raw: String, maxChars: Int = 220): Pair<SpokenTextMap, List<TtsSentence>> {
    val map = sanitizeTextForSpeech(raw)
    return map to splitIntoSentences(map, maxChars = maxChars)
}

/** 根据原文字符偏移 rawCharOffset 精准定位对应起始句下标（始终返回合法索引）。 */
fun findSentenceIndexAtRawOffset(sentences: List<TtsSentence>, rawCharOffset: Int): Int {
    if (sentences.isEmpty()) return 0
    if (rawCharOffset <= 0) return 0
    for (i in sentences.indices) {
        val s = sentences[i]
        if (rawCharOffset < s.rawEnd) {
            return i
        }
    }
    return sentences.lastIndex
}

private fun isAsciiWordChar(ch: Char): Boolean =
    ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' || ch == '\''

/**
 * 将句内字符偏移安全对齐到可起播边界：
 * - 避开 UTF-16 代理对中间；
 * - 若落在英文单词或数字串内部，退回该词词首；
 * - 跳过前导空白字符。
 */
fun alignSafeSpokenOffset(sentenceText: String, rawOffset: Int): Int {
    val len = sentenceText.length
    if (len == 0 || rawOffset <= 0) return 0
    if (rawOffset >= len) return len
    var pos = rawOffset
    if (Character.isLowSurrogate(sentenceText[pos]) && pos > 0 && Character.isHighSurrogate(sentenceText[pos - 1])) {
        pos--
    }
    if (pos > 0 && pos < len && isAsciiWordChar(sentenceText[pos - 1]) && isAsciiWordChar(sentenceText[pos])) {
        while (pos > 0 && isAsciiWordChar(sentenceText[pos - 1])) {
            pos--
        }
    }
    while (pos < len && sentenceText[pos].isWhitespace()) {
        pos++
    }
    return pos.coerceIn(0, len)
}

/** 判断切片是否包含可朗读的实质字符（排除纯空白与纯句末标点）。 */
fun hasSpeakableContent(text: String): Boolean =
    text.any { it.isLetterOrDigit() }

/**
 * 将任意原文字符偏移 rawCharOffset 精准映射回 sentence.text 内的安全字符下标：
 * - 落在句首之前返回 0；超过句尾返回 sentence.text.length；
 * - 自动避开 UTF-16 代理对、英文单词中间与前导空白。
 */
fun findSpokenOffsetInSentenceForRawOffset(
    map: SpokenTextMap,
    sentence: TtsSentence,
    rawCharOffset: Int
): Int {
    if (sentence.text.isEmpty() || rawCharOffset <= sentence.rawStart) return 0
    if (rawCharOffset >= sentence.rawEnd) return sentence.text.length
    val mapSize = minOf(map.spokenToRawStart.size, map.spokenToRawEnd.size)
    val spokenStart = sentence.spokenStart.coerceIn(0, mapSize)
    val spokenEnd = sentence.spokenEnd.coerceIn(spokenStart, mapSize)
    if (spokenStart >= spokenEnd) return 0

    var localOffset = sentence.text.length
    for (absIdx in spokenStart until spokenEnd) {
        if (map.spokenToRawEnd[absIdx] > rawCharOffset) {
            localOffset = absIdx - spokenStart
            break
        }
    }
    return alignSafeSpokenOffset(sentence.text, localOffset)
}
