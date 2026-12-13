package com.yueye.reader.core

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

data class SegmentSnapshot(
    val segmentId: String,
    val sourceName: String,
    val format: String,
    val sha256: String,
    val remoteBookId: String? = null,
    val importedAt: Long,
    val segmentLabel: String = "",
    val chapters: List<BookParser.StructuredChapter>
) {
    fun toJson(): JSONObject {
        val chArr = JSONArray()
        for (ch in chapters) {
            val blkArr = JSONArray()
            for (blk in ch.blocks) {
                val obj = JSONObject()
                when (blk) {
                    is BookParser.StructuredBlock.Paragraph -> obj.put("kind", "PARAGRAPH").put("text", blk.text)
                    is BookParser.StructuredBlock.Subheading -> obj.put("kind", "SUBHEADING").put("text", blk.text)
                    is BookParser.StructuredBlock.ListItem -> obj.put("kind", "LIST_ITEM").put("text", blk.text)
                    is BookParser.StructuredBlock.Quote -> obj.put("kind", "QUOTE").put("text", blk.text)
                    is BookParser.StructuredBlock.Image -> obj.put("kind", "IMAGE").put("path", blk.path).put("alt", blk.alt)
                    BookParser.StructuredBlock.Rule -> obj.put("kind", "RULE")
                }
                blkArr.put(obj)
            }
            chArr.put(JSONObject().put("title", ch.title).put("blocks", blkArr))
        }
        return JSONObject()
            .put("segmentId", segmentId)
            .put("sourceName", sourceName)
            .put("format", format)
            .put("sha256", sha256)
            .put("remoteBookId", remoteBookId ?: "")
            .put("importedAt", importedAt)
            .put("segmentLabel", segmentLabel)
            .put("chapters", chArr)
    }

    companion object {
        fun fromJson(obj: JSONObject): SegmentSnapshot {
            val chArr = obj.getJSONArray("chapters")
            val chapters = ArrayList<BookParser.StructuredChapter>(chArr.length())
            for (i in 0 until chArr.length()) {
                val chObj = chArr.getJSONObject(i)
                val blkArr = chObj.getJSONArray("blocks")
                val blocks = ArrayList<BookParser.StructuredBlock>(blkArr.length())
                for (j in 0 until blkArr.length()) {
                    val b = blkArr.getJSONObject(j)
                    when (b.optString("kind")) {
                        "PARAGRAPH" -> blocks += BookParser.StructuredBlock.Paragraph(b.optString("text"))
                        "SUBHEADING" -> blocks += BookParser.StructuredBlock.Subheading(b.optString("text"))
                        "LIST_ITEM" -> blocks += BookParser.StructuredBlock.ListItem(b.optString("text"))
                        "QUOTE" -> blocks += BookParser.StructuredBlock.Quote(b.optString("text"))
                        "IMAGE" -> blocks += BookParser.StructuredBlock.Image(b.optString("path"), b.optString("alt"))
                        "RULE" -> blocks += BookParser.StructuredBlock.Rule
                        else -> throw org.json.JSONException("未知分段正文类型")
                    }
                }
                chapters += BookParser.StructuredChapter(chObj.optString("title"), blocks)
            }
            return SegmentSnapshot(
                segmentId = obj.getString("segmentId"),
                sourceName = obj.optString("sourceName"),
                format = obj.optString("format", "TXT"),
                sha256 = obj.optString("sha256"),
                remoteBookId = obj.optString("remoteBookId").takeIf { it.isNotBlank() },
                importedAt = obj.optLong("importedAt", 0L),
                segmentLabel = obj.optString("segmentLabel"),
                chapters = chapters
            )
        }
    }
}

data class MergeStats(
    val added: Int = 0,
    val updated: Int = 0,
    val skipped: Int = 0,
    val skippedBlank: Int = 0
)

data class MergeResult(
    val chapters: List<BookParser.StructuredChapter>,
    val stats: MergeStats
)

data class ParsedChapterNum(val volumeNum: Int?, val chapterNum: Int?)

object BookSegmentMerger {
    private const val CN_DIGITS = "零〇一二三四五六七八九十百千万两"
    private val cnVolumeRegex = Regex("""(?:第\s*([0-9$CN_DIGITS]+)\s*[卷部册]|卷\s*([0-9$CN_DIGITS]+))""")
    private val enVolumeRegex = Regex("""\b(?:Vol|Volume|Book)\.?\s*([0-9]+)\b""", RegexOption.IGNORE_CASE)
    private val cnChapterRegex = Regex("""第\s*([0-9$CN_DIGITS]+)\s*[章回节篇话集]""")
    private val enChapterRegex = Regex("""\b(?:Ch|Chapter|Ep)\.?\s*([0-9]+)\b""", RegexOption.IGNORE_CASE)
    private val frontMatterRegex = Regex("""^(?:卷首插图|封面|序章|序言|自序|前言|楔子|引子|扉页)\b""")
    private val pureNumberLabelRegex = Regex("""^(?:[0-9]+|[$CN_DIGITS]+)$""")
    private val pureArabicOrderRegex = Regex("""^([0-9]{1,6})$""")
    private val pureChineseOrderRegex = Regex("""^([$CN_DIGITS]{1,6})$""")
    private val leadingArabicOrderRegex = Regex("""^[\(\[]?\s*([0-9]{1,5})\s*[\)\]]?(?:[\s\.、:：\-_·]+.*)$""")
    private val leadingChineseOrderRegex = Regex("""^[\(\[]?\s*([$CN_DIGITS]{1,5})\s*[\)\]]?(?:[\s\.、:：\-_·]+.*)$""")
    private val bracketArabicOrderRegex = Regex("""[\(\[]\s*([0-9]{1,5})\s*[\)\]]\s*$""")
    private val bracketChineseOrderRegex = Regex("""[\(\[]\s*([$CN_DIGITS]{1,5})\s*[\)\]]\s*$""")
    private val trailingArabicOrderRegex = Regex("""(?:^|\D)([0-9]{1,5})$""")
    private val trailingSepChineseOrderRegex = Regex("""[\s_\-·]+([$CN_DIGITS]{1,5})$""")
    private val trailingTightChineseOrderRegex = Regex("""^[^\s0-9$CN_DIGITS]{2,}([一二三四五六七八九十两]{1,4})$""")

    fun isFrontMatterTitle(title: String): Boolean = frontMatterRegex.containsMatchIn(title.trim())

    private fun Int?.validFallbackOrder(rejectYear: Boolean = true): Int? =
        this?.takeIf { it >= 0 && (!rejectYear || it !in 1900..2099) }

    fun parseFallbackChapterOrder(title: String): Int? {
        val raw = title.trim()
        if (raw.isEmpty()) return null
        if (isFrontMatterTitle(raw)) return null
        if (parseChapterNumbers(raw).chapterNum != null) return null

        val normalized = buildString(raw.length) {
            for (ch in raw) {
                append(
                    when (ch) {
                        '\u3000' -> ' '
                        '（' -> '('
                        '）' -> ')'
                        '【' -> '['
                        '】' -> ']'
                        '—', '–', '－' -> '-'
                        else -> ch
                    }
                )
            }
        }.trim()

        // 1. 纯数字 / 纯中文数字
        pureArabicOrderRegex.matchEntire(normalized)?.let { m ->
            return m.groupValues[1].toIntOrNull().validFallbackOrder(rejectYear = true)
        }
        pureChineseOrderRegex.matchEntire(normalized)?.let { m ->
            return parseChineseNumber(m.groupValues[1]).validFallbackOrder(rejectYear = true)
        }

        // 2. 开头序号（02 标题、2. 标题、二、标题）
        leadingArabicOrderRegex.matchEntire(normalized)?.let { m ->
            m.groupValues[1].toIntOrNull().validFallbackOrder(rejectYear = true)?.let { return it }
        }
        leadingChineseOrderRegex.matchEntire(normalized)?.let { m ->
            parseChineseNumber(m.groupValues[1]).validFallbackOrder(rejectYear = true)?.let { return it }
        }

        // 3. 括号序号（小棠(2)、小棠（二））
        bracketArabicOrderRegex.find(normalized)?.let { m ->
            m.groupValues[1].toIntOrNull().validFallbackOrder(rejectYear = true)?.let { return it }
        }
        bracketChineseOrderRegex.find(normalized)?.let { m ->
            parseChineseNumber(m.groupValues[1]).validFallbackOrder(rejectYear = true)?.let { return it }
        }

        // 4. 末尾序号（小棠2、小棠_03、小棠三，避开 4 位年份 1900..2099）
        trailingArabicOrderRegex.find(normalized)?.let { m ->
            m.groupValues[1].toIntOrNull().validFallbackOrder(rejectYear = true)?.let { return it }
        }
        trailingSepChineseOrderRegex.find(normalized)?.let { m ->
            parseChineseNumber(m.groupValues[1]).validFallbackOrder(rejectYear = true)?.let { return it }
        }
        trailingTightChineseOrderRegex.matchEntire(normalized)?.let { m ->
            parseChineseNumber(m.groupValues[1]).validFallbackOrder(rejectYear = true)?.let { return it }
        }

        return null
    }

    private val cnDigitMap = mapOf(
        '零' to 0, '〇' to 0, '一' to 1, '二' to 2, '两' to 2,
        '三' to 3, '四' to 4, '五' to 5, '六' to 6, '七' to 7,
        '八' to 8, '九' to 9
    )
    private val cnUnitMap = mapOf('十' to 10, '百' to 100, '千' to 1000, '万' to 10000)

    fun parseChineseNumber(raw: String): Int? {
        val s = raw.trim()
        if (s.isEmpty()) return null
        s.toIntOrNull()?.let { return it }

        val hasUnit = s.any { it in cnUnitMap }
        if (!hasUnit) {
            var acc = 0
            for (ch in s) {
                val d = cnDigitMap[ch] ?: return null
                acc = acc * 10 + d
            }
            return acc
        }

        var total = 0
        var section = 0
        var num = 0
        for (ch in s) {
            val d = cnDigitMap[ch]
            if (d != null) {
                num = d
                continue
            }
            val unit = cnUnitMap[ch] ?: return null
            if (unit == 10000) {
                section = (section + num).let { if (it == 0) 1 else it }
                total += section * unit
                section = 0
                num = 0
            } else {
                val v = if (num == 0 && unit == 10 && section == 0) 1 else num
                section += v * unit
                num = 0
            }
        }
        return total + section + num
    }

    fun parseChapterNumbers(title: String): ParsedChapterNum {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) return ParsedChapterNum(null, null)

        var vol: Int? = null
        cnVolumeRegex.find(trimmed)?.let { m ->
            val token = m.groupValues[1].ifEmpty { m.groupValues[2] }
            vol = parseChineseNumber(token)
        } ?: enVolumeRegex.find(trimmed)?.let { m ->
            vol = m.groupValues[1].toIntOrNull()
        }

        var chap: Int? = null
        cnChapterRegex.find(trimmed)?.let { m ->
            chap = parseChineseNumber(m.groupValues[1])
        } ?: enChapterRegex.find(trimmed)?.let { m ->
            chap = m.groupValues[1].toIntOrNull()
        }

        return ParsedChapterNum(vol, chap)
    }

    fun dedupeKey(title: String): String {
        val nums = parseChapterNumbers(title)
        return if (nums.chapterNum != null) {
            "chap:${nums.volumeNum ?: 0}:${nums.chapterNum}"
        } else {
            "title:${SeriesTitleParser.normalizeTitle(title)}"
        }
    }

    fun isEffectivelyEmpty(chapter: BookParser.StructuredChapter): Boolean {
        val trimmedTitle = chapter.title.trim()
        var nonWhitespaceChars = 0
        for (block in chapter.blocks) {
            when (block) {
                is BookParser.StructuredBlock.Image -> return false
                BookParser.StructuredBlock.Rule -> continue
                is BookParser.StructuredBlock.Paragraph,
                is BookParser.StructuredBlock.Quote,
                is BookParser.StructuredBlock.Subheading,
                is BookParser.StructuredBlock.ListItem -> {
                    val text = when (block) {
                        is BookParser.StructuredBlock.Paragraph -> block.text
                        is BookParser.StructuredBlock.Quote -> block.text
                        is BookParser.StructuredBlock.Subheading -> block.text
                        is BookParser.StructuredBlock.ListItem -> block.text
                        else -> ""
                    }.trim()
                    if (text.isEmpty() || text == trimmedTitle) continue
                    nonWhitespaceChars += text.count { !it.isWhitespace() }
                    if (nonWhitespaceChars > 0) return false
                }
            }
        }
        return nonWhitespaceChars == 0
    }

    fun chapterContentHash(chapter: BookParser.StructuredChapter): String {
        val md = MessageDigest.getInstance("SHA-256")
        md.update(chapter.title.trim().toByteArray(Charsets.UTF_8))
        md.update('\n'.code.toByte())
        updateBlocksHash(md, chapter.blocks)
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * 仅对章节正文块计算内容哈希（忽略章节标题），用于在「恢复默认顺序」时精准找回曾被重命名章节的索引映射。
     */
    fun chapterBodyHash(chapter: BookParser.StructuredChapter): String {
        val md = MessageDigest.getInstance("SHA-256")
        updateBlocksHash(md, chapter.blocks)
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun updateBlocksHash(md: MessageDigest, blocks: List<BookParser.StructuredBlock>) {
        for (block in blocks) {
            val line = when (block) {
                is BookParser.StructuredBlock.Paragraph -> "P:${block.text.trim()}"
                is BookParser.StructuredBlock.Subheading -> "H:${block.text.trim()}"
                is BookParser.StructuredBlock.ListItem -> "L:${block.text.trim()}"
                is BookParser.StructuredBlock.Quote -> "Q:${block.text.trim()}"
                is BookParser.StructuredBlock.Image -> "I:${block.path.trim()}|${block.alt.trim()}"
                BookParser.StructuredBlock.Rule -> "R:"
            }
            md.update(line.toByteArray(Charsets.UTF_8))
            md.update('\n'.code.toByte())
        }
    }

    fun rewriteImagePrefix(
        chapters: List<BookParser.StructuredChapter>,
        segDirPrefix: String
    ): List<BookParser.StructuredChapter> {
        val cleanPrefix = segDirPrefix.trim('/')
        if (cleanPrefix.isEmpty()) return chapters
        return chapters.map { ch ->
            val updatedBlocks = ch.blocks.map { blk ->
                if (blk is BookParser.StructuredBlock.Image) {
                    val cleanPath = blk.path.trimStart('/')
                    if (cleanPath.isEmpty() || cleanPath.startsWith("seg_")) blk
                    else blk.copy(path = "$cleanPrefix/$cleanPath")
                } else blk
            }
            ch.copy(blocks = updatedBlocks)
        }
    }

    fun backfillSingleChapterTitle(
        chapters: List<BookParser.StructuredChapter>,
        rawFileTitle: String,
        segmentLabel: String
    ): List<BookParser.StructuredChapter> {
        if (chapters.size != 1 || segmentLabel.isBlank()) return chapters
        val first = chapters[0]
        val trimmedTitle = first.title.trim()
        val trimmedRaw = rawFileTitle.trim()
        val trimmedLabel = segmentLabel.trim()
        if (trimmedTitle == trimmedRaw || trimmedTitle == "正文") {
            val targetTitle = if (pureNumberLabelRegex.matches(trimmedLabel) && trimmedRaw.isNotBlank()) {
                trimmedRaw
            } else {
                trimmedLabel
            }
            return listOf(first.copy(title = targetTitle))
        }
        return chapters
    }

    enum class AnchorSide { BEFORE, AFTER }

    data class ChapterAnchor(
        val volumeNum: Int,
        val chapterNum: Int,
        val side: AnchorSide
    )

    private data class IndexedEntry(
        val key: String,
        val chapter: BookParser.StructuredChapter,
        val hash: String,
        val empty: Boolean,
        val nums: ParsedChapterNum,
        val fallbackOrder: Int?,
        val group: Int,
        val anchor: ChapterAnchor?,
        val importOrder: Int
    )

    private fun isImageOnlyChapter(chapter: BookParser.StructuredChapter): Boolean {
        val nums = parseChapterNumbers(chapter.title)
        if (nums.chapterNum != null) return false
        if (frontMatterRegex.containsMatchIn(chapter.title.trim())) return false
        val trimmedTitle = chapter.title.trim()
        var hasImage = false
        for (block in chapter.blocks) {
            when (block) {
                is BookParser.StructuredBlock.Image -> hasImage = true
                BookParser.StructuredBlock.Rule -> continue
                is BookParser.StructuredBlock.Quote,
                is BookParser.StructuredBlock.ListItem -> return false
                is BookParser.StructuredBlock.Paragraph -> {
                    val t = block.text.trim()
                    if (t.isNotEmpty() && t != trimmedTitle) return false
                }
                is BookParser.StructuredBlock.Subheading -> {
                    val t = block.text.trim()
                    if (t.isNotEmpty() && t != trimmedTitle) return false
                }
            }
        }
        return hasImage
    }

    fun reorganizeSnapshotChapters(
        chapters: List<BookParser.StructuredChapter>
    ): List<BookParser.StructuredChapter> {
        if (chapters.size <= 1) return chapters
        val result = mutableListOf<BookParser.StructuredChapter>()
        val pendingImageChapters = mutableListOf<BookParser.StructuredChapter>()

        for (ch in chapters) {
            if (isImageOnlyChapter(ch)) {
                pendingImageChapters += ch
                continue
            }
            val nums = parseChapterNumbers(ch.title)
            if (pendingImageChapters.isNotEmpty()) {
                if (nums.chapterNum != null) {
                    val absorbedImages = pendingImageChapters.flatMap { pending ->
                        pending.blocks.filterIsInstance<BookParser.StructuredBlock.Image>()
                    }
                    result += ch.copy(blocks = absorbedImages + ch.blocks)
                } else {
                    result += pendingImageChapters
                    result += ch
                }
                pendingImageChapters.clear()
            } else {
                result += ch
            }
        }
        if (pendingImageChapters.isNotEmpty()) {
            result += pendingImageChapters
        }
        return result
    }

    private fun sortGroup(title: String, nums: ParsedChapterNum, fallbackOrder: Int?, anchor: ChapterAnchor?): Int {
        if (nums.chapterNum != null) return 1
        if (frontMatterRegex.containsMatchIn(title.trim())) return 0
        if (fallbackOrder != null) return 1
        if (anchor != null) return 1
        return 2
    }

    fun merge(snapshots: List<SegmentSnapshot>, fallbackTitle: String): MergeResult {
        val orderedSnapshots = snapshots.sortedBy { it.importedAt }
        val map = LinkedHashMap<String, IndexedEntry>()
        var added = 0
        var updated = 0
        var skipped = 0
        var skippedBlank = 0
        var orderCounter = 0

        for (snap in orderedSnapshots) {
            val snapNums = snap.chapters.map { parseChapterNumbers(it.title) }
            for ((idx, rawCh) in snap.chapters.withIndex()) {
                val ch = rawCh.copy(title = rawCh.title.trim().ifBlank { fallbackTitle.ifBlank { "正文" } })
                val key = dedupeKey(ch.title)
                val empty = isEffectivelyEmpty(ch)
                val hash = chapterContentHash(ch)
                val nums = snapNums[idx]
                val fallbackOrder = if (nums.chapterNum == null) parseFallbackChapterOrder(ch.title) else null
                val anchor: ChapterAnchor? = if (nums.chapterNum == null && fallbackOrder == null && !frontMatterRegex.containsMatchIn(ch.title.trim())) {
                    var found: ChapterAnchor? = null
                    for (j in idx + 1 until snap.chapters.size) {
                        val nextChap = snapNums[j].chapterNum
                        if (nextChap != null) {
                            found = ChapterAnchor(snapNums[j].volumeNum ?: 0, nextChap, AnchorSide.BEFORE)
                            break
                        }
                    }
                    if (found == null) {
                        for (j in idx - 1 downTo 0) {
                            val prevChap = snapNums[j].chapterNum
                            if (prevChap != null) {
                                found = ChapterAnchor(snapNums[j].volumeNum ?: 0, prevChap, AnchorSide.AFTER)
                                break
                            }
                        }
                    }
                    found
                } else null
                val group = sortGroup(ch.title, nums, fallbackOrder, anchor)
                val existing = map[key]
                if (existing == null) {
                    map[key] = IndexedEntry(key, ch, hash, empty, nums, fallbackOrder, group, anchor, orderCounter++)
                    added++
                } else if (empty && !existing.empty) {
                    skippedBlank++
                } else if (existing.hash == hash) {
                    skipped++
                } else {
                    map[key] = existing.copy(
                        chapter = ch,
                        hash = hash,
                        empty = empty,
                        nums = nums,
                        fallbackOrder = fallbackOrder,
                        group = group,
                        anchor = anchor ?: existing.anchor
                    )
                    updated++
                }
            }
        }

        val sorted = map.values.sortedWith(
            compareBy<IndexedEntry> { it.group }
                .thenBy { entry ->
                    when {
                        entry.group != 1 -> 0
                        entry.nums.chapterNum != null -> entry.nums.volumeNum ?: 0
                        entry.fallbackOrder != null -> entry.nums.volumeNum ?: 0
                        else -> entry.anchor?.volumeNum ?: 0
                    }
                }
                .thenBy { entry ->
                    when {
                        entry.group != 1 -> 0
                        entry.nums.chapterNum != null -> entry.nums.chapterNum
                        entry.fallbackOrder != null -> entry.fallbackOrder
                        else -> entry.anchor?.chapterNum ?: 0
                    }
                }
                .thenBy { entry ->
                    when {
                        entry.group != 1 -> 0
                        entry.nums.chapterNum != null || entry.fallbackOrder != null -> 0
                        entry.anchor?.side == AnchorSide.BEFORE -> -1
                        entry.anchor?.side == AnchorSide.AFTER -> 1
                        else -> 0
                    }
                }
                .thenBy { it.importOrder }
        ).map { it.chapter }

        return MergeResult(
            chapters = sorted,
            stats = MergeStats(added = added, updated = updated, skipped = skipped, skippedBlank = skippedBlank)
        )
    }
}
