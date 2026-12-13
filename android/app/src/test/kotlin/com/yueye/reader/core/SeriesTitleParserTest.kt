package com.yueye.reader.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SeriesTitleParserTest {
    private val expectedStarSeaKey = "series:d49f3746bbcc98eb"

    @Test
    fun `cross-platform test vectors match exact specification`() {
        val cases = listOf(
            Triple("星海纪元 第1-3章.docx", "星海纪元", "第1-3章" to false),
            Triple("星海纪元_02.txt", "星海纪元", "02" to false),
            Triple("星海纪元（番外一）.md", "星海纪元", "番外一" to false),
            Triple("《星海纪元》-Part 2.pdf", "星海纪元", "Part 2" to false),
            Triple("星海纪元-上.txt", "星海纪元", "上" to false),
            Triple("三体.txt", "三体", "" to false),
            Triple("第6-10章.docx", "", "第6-10章" to true),
            Triple("03.txt", "", "03" to true)
        )

        for ((input, expBase, expRest) in cases) {
            val (expLabel, expPure) = expRest
            val parsed = SeriesTitleParser.parseFileName(input)
            assertEquals("baseTitle for $input", expBase, parsed.baseTitle)
            assertEquals("segmentLabel for $input", expLabel, parsed.segmentLabel)
            assertEquals("isPureSegmentName for $input", expPure, parsed.isPureSegmentName)
            if (expBase == "星海纪元") {
                assertEquals("seriesKey for $input", expectedStarSeaKey, parsed.seriesKey)
            }
            if (expPure) {
                assertEquals("", parsed.seriesKey)
            }
        }
    }

    @Test
    fun `matchTargetBook resolves EXACT, AMBIGUOUS and NONE`() {
        val candidates = listOf(
            SeriesBookCandidate("b1", "星海纪元", expectedStarSeaKey),
            SeriesBookCandidate("b2", "三体全集", SeriesTitleParser.seriesKeyFromTitle("三体全集"))
        )

        val exact = SeriesTitleParser.matchTargetBook(SeriesTitleParser.parseFileName("星海纪元 第4-6章.txt"), candidates)
        assertEquals(MatchConfidence.EXACT, exact.confidence)
        assertEquals("b1", exact.targetBookId)

        val pure = SeriesTitleParser.matchTargetBook(SeriesTitleParser.parseFileName("第6-10章.docx"), candidates)
        assertEquals(MatchConfidence.AMBIGUOUS, pure.confidence)
        assertEquals(2, pure.candidates.size)

        val fuzzy = SeriesTitleParser.matchTargetBook(SeriesTitleParser.parseFileName("三体.txt"), candidates)
        assertEquals(MatchConfidence.AMBIGUOUS, fuzzy.confidence)
        assertEquals(listOf("b2"), fuzzy.candidates.map { it.id })

        val none = SeriesTitleParser.matchTargetBook(SeriesTitleParser.parseFileName("未知新书.txt"), candidates)
        assertEquals(MatchConfidence.NONE, none.confidence)
        assertTrue(none.candidates.isEmpty())
    }

    @Test
    fun `tight arabic tail and chinese numeral tails parse cleanly while protecting years and short prefixes`() {
        val xt1 = SeriesTitleParser.parseFileName("小棠1.txt")
        val xt2 = SeriesTitleParser.parseFileName("小棠2.txt")
        val xt03 = SeriesTitleParser.parseFileName("小棠03.txt")
        val xt12 = SeriesTitleParser.parseFileName("小棠12.txt")
        assertEquals("小棠", xt1.baseTitle)
        assertEquals("1", xt1.segmentLabel)
        assertEquals(1, xt1.orderNumber)
        assertFalse(xt1.hasExplicitSegmentWord)
        assertTrue(xt1.isTightNumericTail)
        assertEquals(xt1.seriesKey, xt2.seriesKey)
        assertEquals(xt1.seriesKey, xt03.seriesKey)
        assertEquals(xt1.seriesKey, xt12.seriesKey)
        assertEquals(3, xt03.orderNumber)
        assertEquals(12, xt12.orderNumber)

        val cnBracket = SeriesTitleParser.parseFileName("小棠（二）.txt")
        assertEquals("小棠", cnBracket.baseTitle)
        assertEquals("二", cnBracket.segmentLabel)
        assertEquals(2, cnBracket.orderNumber)
        assertEquals(xt1.seriesKey, cnBracket.seriesKey)

        val cnSep = SeriesTitleParser.parseFileName("小棠_三.txt")
        assertEquals("小棠", cnSep.baseTitle)
        assertEquals("三", cnSep.segmentLabel)
        assertEquals(3, cnSep.orderNumber)
        assertEquals(xt1.seriesKey, cnSep.seriesKey)

        // 年份与短前缀防误切保护
        val y1984 = SeriesTitleParser.parseFileName("1984.txt")
        assertEquals("1984", y1984.baseTitle)
        assertEquals("", y1984.segmentLabel)
        assertFalse(y1984.isPureSegmentName)

        val y2025 = SeriesTitleParser.parseFileName("小棠2025.txt")
        assertEquals("小棠2025", y2025.baseTitle)
        assertEquals("", y2025.segmentLabel)

        val shortA1 = SeriesTitleParser.parseFileName("A1.txt")
        assertEquals("A1", shortA1.baseTitle)
        assertEquals("", shortA1.segmentLabel)
    }

    @Test
    fun `matchTargetBook matches legacy 1_7_3 shelf book titled 小棠1 with 小棠2`() {
        // 模拟 1.7.3 旧书架已存在的《小棠1》（其 seriesKey 为整串 "小棠1" 的哈希）
        val legacyCandidates = listOf(
            SeriesBookCandidate("legacy-xt1", "小棠1", SeriesTitleParser.seriesKeyFromTitle("小棠1"))
        )
        val match2 = SeriesTitleParser.matchTargetBook(SeriesTitleParser.parseFileName("小棠2.txt"), legacyCandidates)
        assertEquals(MatchConfidence.EXACT, match2.confidence)
        assertEquals("legacy-xt1", match2.targetBookId)

        val match3 = SeriesTitleParser.matchTargetBook(SeriesTitleParser.parseFileName("小棠3.txt"), legacyCandidates)
        assertEquals(MatchConfidence.EXACT, match3.confidence)
        assertEquals("legacy-xt1", match3.targetBookId)
    }

    @Test
    fun `compareNaturalFileNames orders multi-selected series files numerically`() {
        val raw = listOf("小棠10.txt", "小棠3.txt", "小棠1.txt", "小棠2.txt")
        val sorted = raw.sortedWith(SeriesTitleParser::compareNaturalFileNames)
        assertEquals(listOf("小棠1.txt", "小棠2.txt", "小棠3.txt", "小棠10.txt"), sorted)
    }
}
