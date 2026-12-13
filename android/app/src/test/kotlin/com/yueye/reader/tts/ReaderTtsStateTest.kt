package com.yueye.reader.tts

import com.yueye.reader.core.Block
import com.yueye.reader.core.BlockKind
import com.yueye.reader.core.Chapter
import org.junit.Assert.*
import org.junit.Test

class ReaderTtsStateTest {
    private val chapters = listOf(
        Chapter(0, "第一章", 0L, 100L, 0, 4),
        Chapter(1, "第二章", 100L, 200L, 4, 6)
    )
    private val blocksByChapter = mapOf(
        0 to listOf(
            Block(0, 0, 0L, 10L, BlockKind.IMAGE, imagePath = "images/1.png"),
            Block(1, 0, 10L, 40L, BlockKind.PARAGRAPH),
            Block(2, 0, 40L, 43L, BlockKind.RULE),
            Block(3, 0, 43L, 80L, BlockKind.QUOTE)
        ),
        1 to listOf(
            Block(4, 1, 100L, 110L, BlockKind.IMAGE, imagePath = "images/2.png"),
            Block(5, 1, 110L, 180L, BlockKind.PARAGRAPH)
        )
    )

    @Test fun `queue skips images and rules and transitions across chapters`() {
        val start = findSpeakableAtOrAfter(chapters, blocksByChapter, 0, 0)
        assertEquals(TtsQueuePosition(0, 1), start)

        // From block 1, should skip RULE at block 2 and land on QUOTE at block 3
        val step1 = advanceTtsQueue(chapters, blocksByChapter, 0, 1, TtsSleepOption.OFF)
        assertEquals(TtsAdvanceOutcome.Next(TtsQueuePosition(0, 3), crossedChapter = false), step1)

        // From last block of ch0, should cross chapter and skip ch1 IMAGE at index 0 -> land on (1, 1)
        val step2 = advanceTtsQueue(chapters, blocksByChapter, 0, 3, TtsSleepOption.OFF)
        assertEquals(TtsAdvanceOutcome.Next(TtsQueuePosition(1, 1), crossedChapter = true), step2)

        // From last block of book -> EndOfBook
        val step3 = advanceTtsQueue(chapters, blocksByChapter, 1, 1, TtsSleepOption.OFF)
        assertEquals(TtsAdvanceOutcome.EndOfBook, step3)
    }

    @Test fun `end of chapter sleep option stops at chapter boundary`() {
        val withinChapter = advanceTtsQueue(chapters, blocksByChapter, 0, 1, TtsSleepOption.END_OF_CHAPTER)
        assertTrue(withinChapter is TtsAdvanceOutcome.Next)

        val atBoundary = advanceTtsQueue(chapters, blocksByChapter, 0, 3, TtsSleepOption.END_OF_CHAPTER)
        assertEquals(TtsAdvanceOutcome.StoppedAtChapterEnd, atBoundary)
    }

    @Test fun `speech rate clamping and sleep timer formatting stay bounded`() {
        assertEquals(TTS_MIN_RATE, clampTtsSpeechRate(0.2f), 0.001f)
        assertEquals(TTS_MAX_RATE, clampTtsSpeechRate(3.5f), 0.001f)
        assertEquals(1.3f, clampTtsSpeechRate(1.26f), 0.001f)

        assertEquals(0L, computeSleepDeadlineMs(TtsSleepOption.OFF, 10_000L))
        assertEquals(0L, computeSleepDeadlineMs(TtsSleepOption.END_OF_CHAPTER, 10_000L))
        assertEquals(10_000L + 15 * 60_000L, computeSleepDeadlineMs(TtsSleepOption.MIN_15, 10_000L))
        assertEquals(0L, remainingSleepMillis(5_000L, 10_000L))
        assertEquals("05:00", formatSleepCountdown(300_000L))
        assertEquals("00:01", formatSleepCountdown(100L))
    }

    @Test fun `strips markdown markup and chunks long paragraphs on sentence boundaries`() {
        val clean = stripMarkdownForSpeech("> **静夜思** —— *床前明月光*，~~旧注~~ `code`。")
        assertEquals("静夜思 —— 床前明月光，旧注 code。", clean)

        val longText = "第一句话很长很长。第二句话也很长很长！第三句话收尾。"
        val chunks = splitTextForUtterance(longText, maxChars = 12)
        assertTrue(chunks.size >= 2)
        assertEquals(longText, chunks.joinToString(""))
    }

    @Test fun `consecutive error circuit breaker and wall clock sleep deadline guards work accurately`() {
        assertFalse(shouldStopOnTtsError(0))
        assertFalse(shouldStopOnTtsError(1))
        assertFalse(shouldStopOnTtsError(2))
        assertTrue(shouldStopOnTtsError(TTS_MAX_CONSECUTIVE_ERRORS))
        assertTrue(shouldStopOnTtsError(TTS_MAX_CONSECUTIVE_ERRORS + 2))

        assertFalse(isSleepDeadlineExpired(0L, 1000L))
        assertFalse(isSleepDeadlineExpired(5000L, 4999L))
        assertTrue(isSleepDeadlineExpired(5000L, 5000L))
        assertTrue(isSleepDeadlineExpired(5000L, 6500L))
    }
}
