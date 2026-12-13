package com.yueye.reader.core

import java.security.MessageDigest

data class ParsedSeriesName(
    val rawName: String,
    val baseTitle: String,
    val normalizedTitle: String,
    val seriesKey: String,
    val segmentLabel: String,
    val isPureSegmentName: Boolean,
    val hasExplicitSegmentWord: Boolean = false,
    val orderNumber: Int? = null,
    val isTightNumericTail: Boolean = false
)

enum class MatchConfidence { EXACT, AMBIGUOUS, NONE }

data class SeriesBookCandidate(
    val id: String,
    val title: String,
    val seriesKey: String
)

data class SeriesMatchResult(
    val confidence: MatchConfidence,
    val targetBookId: String? = null,
    val candidates: List<SeriesBookCandidate> = emptyList()
)

object SeriesTitleParser {
    private val extPattern = Regex("""\.(?:txt|md|markdown|epub|pdf|docx|zip)$""", RegexOption.IGNORE_CASE)
    private val multiSpacePattern = Regex("""\s+""")
    private const val CN = "[0-9零〇一二三四五六七八九十百千万两]+"
    private const val CN_ONLY = "[零〇一二三四五六七八九十百千万两]+"

    private data class TailPatternRule(
        val regex: Regex,
        val explicitWord: Boolean,
        val tightNumeric: Boolean = false,
        val minPrefixLength: Int = 0
    )

    private val bracketRules: List<TailPatternRule> = listOf(
        TailPatternRule(Regex("""\s*[\(\[]\s*(第\s*$CN\s*[-~至到]\s*第?\s*$CN\s*[章回卷节篇话集])\s*[\)\]]$"""), explicitWord = true),
        TailPatternRule(Regex("""\s*[\(\[]\s*([0-9]+\s*[-~至到]\s*[0-9]+\s*[章回卷节篇话集])\s*[\)\]]$"""), explicitWord = true),
        TailPatternRule(Regex("""\s*[\(\[]\s*(第\s*$CN\s*[章回卷节篇话集部册])\s*[\)\]]$"""), explicitWord = true),
        TailPatternRule(Regex("""\s*[\(\[]\s*((?:卷|部|篇)\s*$CN)\s*[\)\]]$"""), explicitWord = true),
        TailPatternRule(Regex("""\s*[\(\[]\s*((?:Part|Pt|Vol|Volume|Ch|Chapter|Book|Ep)\s*\.?\s*[0-9]+(?:\s*[-~]\s*[0-9]+)?)\s*[\)\]]$""", RegexOption.IGNORE_CASE), explicitWord = true),
        TailPatternRule(Regex("""\s*[\(\[]\s*(上|中|下|终|完结|大结局|序章|序言|楔子|尾声|后记|番外[0-9一二三四五六七八九十]*|续[0-9一二三四五六七八九十]*)\s*[\)\]]$"""), explicitWord = true),
        TailPatternRule(Regex("""\s*[\(\[]\s*([0-9]{1,3})\s*[\)\]]$"""), explicitWord = false),
        TailPatternRule(Regex("""\s*[\(\[]\s*([一二三四五六七八九十百千万两]{1,4})\s*[\)\]]$"""), explicitWord = false, minPrefixLength = 2)
    )

    private val tailRules: List<TailPatternRule> = listOf(
        TailPatternRule(Regex("""(?:^|[\s_\-·]*)(第\s*$CN\s*[-~至到]\s*第?\s*$CN\s*[章回卷节篇话集])$"""), explicitWord = true),
        TailPatternRule(Regex("""(?:^|[\s_\-·]+)([0-9]+\s*[-~至到]\s*[0-9]+\s*[章回卷节篇话集])$"""), explicitWord = true),
        TailPatternRule(Regex("""(?:^|[\s_\-·]*)(第\s*$CN\s*[章回卷节篇话集部册])$"""), explicitWord = true),
        TailPatternRule(Regex("""(?:^|[\s_\-·]+)((?:卷|部|篇)\s*$CN)$"""), explicitWord = true),
        TailPatternRule(Regex("""(?:^|[\s_\-·]+)((?:Part|Pt|Vol|Volume|Ch|Chapter|Book|Ep)\s*\.?\s*[0-9]+(?:\s*[-~]\s*[0-9]+)?)$""", RegexOption.IGNORE_CASE), explicitWord = true),
        TailPatternRule(Regex("""(?:^|[\s_\-·]+)(上|中|下|终|完结|大结局|序章|序言|楔子|尾声|后记|番外[0-9一二三四五六七八九十]*|续[0-9一二三四五六七八九十]*)$"""), explicitWord = true),
        TailPatternRule(Regex("""(?:^|[\s_\-·]+)([0-9]{1,3})$"""), explicitWord = false),
        TailPatternRule(Regex("""[\s_\-·]+([一二三四五六七八九十两]{1,4})$"""), explicitWord = false, minPrefixLength = 2)
    )

    private val tightArabicTailRegex = Regex("""^(.*?\D)([0-9]{1,3})$""")
    private val firstArabicRegex = Regex("""([0-9]{1,6})""")
    private val firstChineseNumRegex = Regex("""($CN_ONLY)""")
    private val naturalChunkRegex = Regex("""([0-9]+|[^0-9]+)""")

    private val normStripPattern = Regex("""[\s《》·\-_:：]""")
    private val trailingSepPattern = Regex("""[\s_\-·]+$""")

    fun stripExtAndNormalize(raw: String): String {
        val noExt = extPattern.replace(raw.trim(), "")
        val sb = StringBuilder(noExt.length)
        for (ch in noExt) {
            sb.append(
                when (ch) {
                    '\u3000' -> ' '
                    '（' -> '('
                    '）' -> ')'
                    '【' -> '['
                    '】' -> ']'
                    '～' -> '~'
                    '—', '–', '－' -> '-'
                    else -> ch
                }
            )
        }
        return multiSpacePattern.replace(sb.toString(), " ").trim()
    }

    fun normalizeTitle(title: String): String =
        normStripPattern.replace(title, "").lowercase()

    fun sha256Hex(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun seriesKeyFromNormalized(normalizedTitle: String): String =
        if (normalizedTitle.isEmpty()) "" else "series:" + sha256Hex(normalizedTitle).substring(0, 16)

    fun seriesKeyFromTitle(title: String): String =
        seriesKeyFromNormalized(normalizeTitle(title))

    private fun extractOrderNumberFromSegment(label: String): Int? {
        val trimmed = label.trim()
        if (trimmed.isEmpty()) return null
        when (trimmed) {
            "序章", "序言", "楔子" -> return 0
            "上" -> return 1
            "中" -> return 2
            "下" -> return 3
        }
        BookSegmentMerger.parseChapterNumbers(trimmed).chapterNum?.let { return it }
        firstArabicRegex.find(trimmed)?.groupValues?.get(1)?.toIntOrNull()?.let { return it }
        firstChineseNumRegex.find(trimmed)?.groupValues?.get(1)?.let { token ->
            BookSegmentMerger.parseChineseNumber(token)?.let { return it }
        }
        return null
    }

    fun parseFileName(rawName: String): ParsedSeriesName {
        val cleaned = stripExtAndNormalize(rawName)
        var current = cleaned
        val stripped = mutableListOf<String>()
        var hasExplicitWord = false
        var isTightNumericTail = false

        for (round in 0 until 4) {
            if (current.isEmpty()) break
            var matched = false
            for (rule in bracketRules + tailRules) {
                val match = rule.regex.find(current)
                if (match != null) {
                    val candidatePrefix = trailingSepPattern.replace(current.substring(0, match.range.first), "").trim()
                    if (rule.minPrefixLength > 0 && normalizeTitle(candidatePrefix).length < rule.minPrefixLength) {
                        continue
                    }
                    val label = match.groupValues[1].trim()
                    if (label.isNotEmpty()) {
                        stripped += label
                    }
                    if (rule.explicitWord) hasExplicitWord = true
                    current = candidatePrefix
                    matched = true
                    break
                }
            }
            if (!matched) {
                val tight = tightArabicTailRegex.matchEntire(current)
                if (tight != null) {
                    val rawPrefix = trailingSepPattern.replace(tight.groupValues[1], "").trim()
                    val digits = tight.groupValues[2]
                    val normPrefix = normalizeTitle(rawPrefix)
                    // 仅当前缀有效长度 >= 2 且尾号为 1~3 位紧贴数字（自动避开 4 位年份如 1984/2025 与纯数字）时剥离
                    if (normPrefix.length >= 2 && digits.length in 1..3) {
                        stripped += digits
                        isTightNumericTail = true
                        current = rawPrefix
                        matched = true
                    }
                }
            }
            if (!matched) break
        }

        val baseTitle = current.trim { it.isWhitespace() || it == '-' || it == '_' || it == '·' || it == '《' || it == '》' }
        val normalizedTitle = normalizeTitle(baseTitle)
        val isPureSegmentName = normalizedTitle.isEmpty()
        val seriesKey = seriesKeyFromNormalized(normalizedTitle)
        val segmentLabel = stripped.reversed().joinToString(" ")
        val orderNumber = extractOrderNumberFromSegment(segmentLabel)

        return ParsedSeriesName(
            rawName = rawName,
            baseTitle = baseTitle,
            normalizedTitle = normalizedTitle,
            seriesKey = seriesKey,
            segmentLabel = segmentLabel,
            isPureSegmentName = isPureSegmentName,
            hasExplicitSegmentWord = hasExplicitWord,
            orderNumber = orderNumber,
            isTightNumericTail = isTightNumericTail
        )
    }

    fun compareNaturalFileNames(a: String, b: String): Int {
        val pa = parseFileName(a)
        val pb = parseFileName(b)
        if (!pa.isPureSegmentName && !pb.isPureSegmentName && pa.normalizedTitle == pb.normalizedTitle) {
            val oa = pa.orderNumber
            val ob = pb.orderNumber
            if (oa != null && ob != null && oa != ob) {
                return oa.compareTo(ob)
            }
        }
        val chunksA = naturalChunkRegex.findAll(stripExtAndNormalize(a)).map { it.value }.toList()
        val chunksB = naturalChunkRegex.findAll(stripExtAndNormalize(b)).map { it.value }.toList()
        val len = minOf(chunksA.size, chunksB.size)
        for (i in 0 until len) {
            val ca = chunksA[i]
            val cb = chunksB[i]
            val na = ca.toLongOrNull()
            val nb = cb.toLongOrNull()
            val cmp = if (na != null && nb != null) {
                na.compareTo(nb)
            } else {
                ca.compareTo(cb, ignoreCase = true)
            }
            if (cmp != 0) return cmp
        }
        return chunksA.size.compareTo(chunksB.size).takeIf { it != 0 } ?: a.compareTo(b, ignoreCase = true)
    }

    fun matchTargetBook(
        parsed: ParsedSeriesName,
        candidates: List<SeriesBookCandidate>,
        explicitTargetId: String? = null
    ): SeriesMatchResult {
        if (!explicitTargetId.isNullOrBlank()) {
            val target = candidates.firstOrNull { it.id == explicitTargetId }
            if (target != null) {
                return SeriesMatchResult(
                    confidence = MatchConfidence.EXACT,
                    targetBookId = target.id,
                    candidates = listOf(target)
                )
            }
        }

        if (parsed.isPureSegmentName) {
            return SeriesMatchResult(
                confidence = MatchConfidence.AMBIGUOUS,
                candidates = candidates
            )
        }

        val exactMatches = candidates.filter { cand ->
            val candBaseParsed = parseFileName(cand.title)
            val candBaseKey = if (!candBaseParsed.isPureSegmentName) candBaseParsed.seriesKey else ""
            (cand.seriesKey.isNotBlank() && cand.seriesKey == parsed.seriesKey) ||
                normalizeTitle(cand.title) == parsed.normalizedTitle ||
                seriesKeyFromTitle(cand.title) == parsed.seriesKey ||
                (candBaseKey.isNotBlank() && candBaseKey == parsed.seriesKey)
        }
        if (exactMatches.size == 1) {
            return SeriesMatchResult(
                confidence = MatchConfidence.EXACT,
                targetBookId = exactMatches[0].id,
                candidates = exactMatches
            )
        }
        if (exactMatches.size > 1) {
            return SeriesMatchResult(
                confidence = MatchConfidence.AMBIGUOUS,
                candidates = exactMatches
            )
        }

        val fuzzyMatches = candidates.filter { cand ->
            val normCand = normalizeTitle(cand.title)
            val minLen = minOf(normCand.length, parsed.normalizedTitle.length)
            minLen >= 2 && (normCand.startsWith(parsed.normalizedTitle) || parsed.normalizedTitle.startsWith(normCand))
        }
        if (fuzzyMatches.isNotEmpty()) {
            return SeriesMatchResult(
                confidence = MatchConfidence.AMBIGUOUS,
                candidates = fuzzyMatches
            )
        }

        return SeriesMatchResult(confidence = MatchConfidence.NONE)
    }
}
