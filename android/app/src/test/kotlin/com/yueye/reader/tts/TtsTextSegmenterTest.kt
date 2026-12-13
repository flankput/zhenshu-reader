package com.yueye.reader.tts

import org.junit.Assert.*
import org.junit.Test

class TtsTextSegmenterTest {

    @Test fun `splits Chinese and English sentences and keeps closing quotes attached`() {
        val text = "他说：“今天天气真好。”然后转身问：“你去吗？”Yes! Let's go. 1.7 版本很稳。"
        val sentences = splitIntoSentences(text)
        assertEquals(5, sentences.size)
        assertEquals("他说：“今天天气真好。”", sentences[0].text)
        assertEquals("然后转身问：“你去吗？”", sentences[1].text)
        assertEquals("Yes!", sentences[2].text)
        assertEquals("Let's go.", sentences[3].text)
        assertEquals("1.7 版本很稳。", sentences[4].text)
        // Each sentence's spoken span matches clean text substring
        sentences.forEachIndexed { idx, s ->
            assertEquals(idx, s.index)
            assertEquals(s.text, text.substring(s.spokenStart, s.spokenEnd))
        }
    }

    @Test fun `sanitizes markdown PDF hard wraps decorative dividers and long URLs while preserving raw map`() {
        val raw = "> **静夜思**\n床前明月光\n疑是地上霜。\n---\n详情参见 https://example.com/books/chapter/1234567890 后记。"
        val map = sanitizeTextForSpeech(raw)
        assertFalse(map.spoken.contains("**"))
        assertFalse(map.spoken.contains("---"))
        assertFalse(map.spoken.contains("https://"))
        assertTrue(map.spoken.contains("静夜思"))
        assertTrue(map.spoken.contains("床前明月光疑是地上霜。"))
        assertTrue(map.spoken.contains("详情参见"))
        assertTrue(map.spoken.contains("后记。"))
        assertEquals(map.spoken.length, map.spokenToRawStart.size)
        assertEquals(map.spoken.length, map.spokenToRawEnd.size)

        val sentences = splitIntoSentences(map)
        assertTrue(sentences.size >= 2)
        // Verify raw projection covers original characters accurately
        val moonSentence = sentences.first { it.text.contains("床前明月光") }
        val rawSlice = raw.substring(moonSentence.rawStart, moonSentence.rawEnd)
        assertTrue(rawSlice.contains("床前明月光"))
        assertTrue(rawSlice.contains("疑是地上霜。"))

        val postSentence = sentences.last()
        val postRaw = raw.substring(postSentence.rawStart, postSentence.rawEnd)
        assertTrue(postRaw.contains("后记。"))
    }

    @Test fun `splits overlong unpunctuated paragraph on clause boundaries without breaking surrogates`() {
        val clause = "春风吹过江南岸边的柳树😀，"
        val longText = clause.repeat(20)
        val sentences = splitIntoSentences(longText, maxChars = 60)
        assertTrue("expected multiple pieces, got ${sentences.size}", sentences.size >= 4)
        sentences.forEach { s ->
            assertTrue("piece length ${s.text.length} exceeded maxChars", s.text.length <= 60)
            // Never split inside UTF-16 surrogate pair
            assertFalse(Character.isHighSurrogate(s.text.last()))
            assertFalse(Character.isLowSurrogate(s.text.first()))
        }
        assertEquals(longText, sentences.joinToString("") { it.text })
    }

    @Test fun `findSentenceIndexAtRawOffset maps exact offsets and gaps to expected sentence`() {
        val raw = "第一句晨雾微凉。\n第二句山路蜿蜒。\n第三句松涛阵阵。"
        val (_, sentences) = segmentBlockForSpeech(raw)
        assertEquals(3, sentences.size)
        assertEquals(0, findSentenceIndexAtRawOffset(sentences, 0))
        assertEquals(0, findSentenceIndexAtRawOffset(sentences, sentences[0].rawStart + 2))
        assertEquals(1, findSentenceIndexAtRawOffset(sentences, sentences[1].rawStart))
        assertEquals(1, findSentenceIndexAtRawOffset(sentences, sentences[1].rawStart + 4))
        assertEquals(2, findSentenceIndexAtRawOffset(sentences, sentences[2].rawStart))
        // Offset past end clamps safely to last sentence
        assertEquals(2, findSentenceIndexAtRawOffset(sentences, raw.length + 50))
        // Empty list returns 0 safely
        assertEquals(0, findSentenceIndexAtRawOffset(emptyList(), 100))
    }

    @Test fun `markdown links retain label text and exact raw span`() {
        val raw = "请阅读[江南风物志](https://example.org/jiangnan)全文。"
        val map = sanitizeTextForSpeech(raw)
        assertEquals("请阅读江南风物志全文。", map.spoken)
        val labelIdx = map.spoken.indexOf("江南风物志")
        val (rawS, rawE) = map.mapSpokenToRawSpan(labelIdx, labelIdx + 5)
        assertEquals("江南风物志", raw.substring(rawS, rawE))
    }

    @Test fun `findSpokenOffsetInSentenceForRawOffset maps raw offsets safely across markdown english words and surrogates`() {
        val raw = "请阅读**江南风物志** hello world😀尾声。"
        val (map, sentences) = segmentBlockForSpeech(raw)
        assertEquals(1, sentences.size)
        val sentence = sentences[0]

        // Exact CJK character inside stripped bold markdown
        val rawFeng = raw.indexOf("风物")
        val spokenFeng = findSpokenOffsetInSentenceForRawOffset(map, sentence, rawFeng)
        assertTrue(sentence.text.substring(spokenFeng).startsWith("风物志"))

        // Mid-English word aligns back to word start ("world")
        val rawMidWorld = raw.indexOf("rld")
        val spokenWorld = findSpokenOffsetInSentenceForRawOffset(map, sentence, rawMidWorld)
        assertTrue("expected word start, got: ${sentence.text.substring(spokenWorld)}", sentence.text.substring(spokenWorld).startsWith("world"))

        // Low surrogate inside emoji aligns back to high surrogate without splitting UTF-16 pair
        val rawEmojiHigh = raw.indexOf("\uD83D\uDE00")
        val spokenEmoji = findSpokenOffsetInSentenceForRawOffset(map, sentence, rawEmojiHigh + 1)
        assertFalse(Character.isLowSurrogate(sentence.text[spokenEmoji]))

        // Out-of-bounds offsets clamp cleanly
        assertEquals(0, findSpokenOffsetInSentenceForRawOffset(map, sentence, -10))
        assertEquals(sentence.text.length, findSpokenOffsetInSentenceForRawOffset(map, sentence, raw.length + 20))

        // Trailing punctuation only -> sliceSentenceForUtterance returns null so engine advances smoothly
        assertNull(sliceSentenceForUtterance("春风吹过江南岸。", startOffsetInSentence = 7))
        assertEquals(3 to "过江南岸。", sliceSentenceForUtterance("春风吹过江南岸。", startOffsetInSentence = 3))
    }
}
