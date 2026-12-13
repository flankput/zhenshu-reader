package com.yueye.reader.tts

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import com.yueye.reader.core.Block
import com.yueye.reader.core.BlockKind
import com.yueye.reader.core.Chapter
import com.yueye.reader.ui.MarkdownInlineParser
import com.yueye.reader.ui.PageSlice
import com.yueye.reader.ui.applyTtsSentenceHighlight
import com.yueye.reader.ui.pageIndexForBlockAndChar
import org.junit.Assert.*
import org.junit.Test

class TtsResumeAndControlTest {
    private val chapters = listOf(
        Chapter(0, "第一章 起风", 0L, 200L, 0, 4),
        Chapter(1, "第二章 夜行", 200L, 400L, 4, 6)
    )
    private val blocksByChapter = mapOf(
        0 to listOf(
            Block(0, 0, 0L, 10L, BlockKind.IMAGE, imagePath = "images/0.png"),
            Block(1, 0, 10L, 90L, BlockKind.PARAGRAPH),
            Block(2, 0, 90L, 95L, BlockKind.RULE),
            Block(3, 0, 95L, 180L, BlockKind.PARAGRAPH)
        ),
        1 to listOf(
            Block(4, 1, 200L, 210L, BlockKind.IMAGE, imagePath = "images/1.png"),
            Block(5, 1, 210L, 320L, BlockKind.PARAGRAPH)
        )
    )
    private val rawTexts = mapOf(
        1 to "第一句山风起。第二句云海翻涌。第三句夜幕降临。",
        3 to "第四句灯火初明。第五句行人归途。",
        5 to "第六句星河灿烂。第七句长夜安宁。"
    )

    @Test fun `pause and resume preserve exact sentence index and active raw range without resetting to 0`() {
        var clock = 100_000L
        val controller = TtsPlaybackController(
            chapters = chapters,
            blocksByChapter = blocksByChapter,
            readBlockRaw = { rawTexts[it.index].orEmpty() },
            nowMs = { clock }
        )

        val first = controller.start("book-1", "测试书", 0, 0, 1.0f, "")
        assertNotNull(first)
        assertEquals(0, controller.state.chapterIndex)
        assertEquals(1, controller.state.localBlockIndex)
        assertEquals(0, controller.state.sentenceIndex)
        assertEquals("第一句山风起。", first!!.text)

        // Advance to sentence index 2 ("第三句夜幕降临。")
        val s1 = controller.nextSentence()
        assertEquals("第二句云海翻涌。", s1?.text)
        val s2 = controller.nextSentence()
        assertEquals("第三句夜幕降临。", s2?.text)
        assertEquals(2, controller.state.sentenceIndex)
        val expectedRawStart = controller.state.activeRawCharStart

        // Pause -> freezes exact sentenceIndex & rawCharStart
        val bookmark = controller.pause()
        assertNotNull(bookmark)
        assertFalse(controller.state.isPlaying)
        assertEquals(2, controller.state.sentenceIndex)
        assertEquals(expectedRawStart, controller.state.activeRawCharStart)
        assertEquals(2, bookmark!!.sentenceIndex)
        assertEquals(expectedRawStart, bookmark.rawCharOffset)

        // Resume -> seamlessly continues from sentence 2, NEVER resets to 0
        clock += 15_000L
        val resumed = controller.resume()
        assertNotNull(resumed)
        assertTrue(controller.state.isPlaying)
        assertEquals(2, controller.state.sentenceIndex)
        assertEquals("第三句夜幕降临。", resumed!!.text)
    }

    @Test fun `rate pitch and voice updates replay current sentence without resetting to 0`() {
        val controller = TtsPlaybackController(
            chapters = chapters,
            blocksByChapter = blocksByChapter,
            readBlockRaw = { rawTexts[it.index].orEmpty() }
        )
        controller.start("book-1", "测试书", 0, 1, 1.0f, "")
        controller.nextSentence() // index 1: "第二句云海翻涌。"
        assertEquals(1, controller.state.sentenceIndex)

        val afterRate = controller.setSpeechRate(2.5f)
        assertEquals(2.5f, controller.state.speechRate, 0.001f)
        assertEquals(1, controller.state.sentenceIndex)
        assertEquals("第二句云海翻涌。", afterRate?.text)

        val afterPitch = controller.setPitch(1.3f)
        assertEquals(1.3f, controller.state.pitch, 0.001f)
        assertEquals(1, controller.state.sentenceIndex)
        assertEquals("第二句云海翻涌。", afterPitch?.text)

        val afterVoice = controller.setVoice("zh-cn-offline-2")
        assertEquals("zh-cn-offline-2", controller.state.voiceName)
        assertEquals(1, controller.state.sentenceIndex)
        assertEquals("第二句云海翻涌。", afterVoice?.text)

        // Clamping checks for pitch & expanded speech rate
        assertEquals(TTS_MIN_PITCH, clampTtsPitch(0.1f), 0.001f)
        assertEquals(TTS_MAX_PITCH, clampTtsPitch(2.0f), 0.001f)
        assertEquals(TTS_MIN_RATE, clampTtsSpeechRate(0.1f), 0.001f)
        assertEquals(TTS_MAX_RATE, clampTtsSpeechRate(3.0f), 0.001f)
    }

    @Test fun `previousSentence and nextSentence traverse blocks and chapters while skipping images and rules`() {
        val controller = TtsPlaybackController(
            chapters = chapters,
            blocksByChapter = blocksByChapter,
            readBlockRaw = { rawTexts[it.index].orEmpty() }
        )
        controller.start("book-1", "测试书", 0, 1, 1.0f, "")
        assertEquals("第二句云海翻涌。", controller.nextSentence()?.text)
        assertEquals("第三句夜幕降临。", controller.nextSentence()?.text)

        // Crossing RULE (localBlock 2) into block 3
        val blk3First = controller.nextSentence()
        assertEquals(0, controller.state.chapterIndex)
        assertEquals(3, controller.state.localBlockIndex)
        assertEquals(0, controller.state.sentenceIndex)
        assertEquals("第四句灯火初明。", blk3First?.text)

        assertEquals("第五句行人归途。", controller.nextSentence()?.text)

        // Crossing chapter 0 -> chapter 1, skipping IMAGE at (1, 0), landing on (1, 1) sentence 0
        val ch1First = controller.nextSentence()
        assertEquals(1, controller.state.chapterIndex)
        assertEquals(1, controller.state.localBlockIndex)
        assertEquals(0, controller.state.sentenceIndex)
        assertEquals("第六句星河灿烂。", ch1First?.text)

        // Going backwards crosses chapter 1 -> chapter 0 (skipping IMAGE), lands on LAST sentence of block 3
        val backToCh0 = controller.previousSentence()
        assertEquals(0, controller.state.chapterIndex)
        assertEquals(3, controller.state.localBlockIndex)
        assertEquals(1, controller.state.sentenceIndex)
        assertEquals("第五句行人归途。", backToCh0?.text)

        assertEquals("第四句灯火初明。", controller.previousSentence()?.text)
        // Going backwards crosses RULE -> lands on LAST sentence of block 1
        val backToBlk1 = controller.previousSentence()
        assertEquals(0, controller.state.chapterIndex)
        assertEquals(1, controller.state.localBlockIndex)
        assertEquals(2, controller.state.sentenceIndex)
        assertEquals("第三句夜幕降临。", backToBlk1?.text)
    }

    @Test fun `sleep timer freezes remaining milliseconds on pause and rebuilds deadline on resume`() {
        var clock = 1_000_000L
        val controller = TtsPlaybackController(
            chapters = chapters,
            blocksByChapter = blocksByChapter,
            readBlockRaw = { rawTexts[it.index].orEmpty() },
            nowMs = { clock }
        )
        controller.start("book-1", "测试书", 0, 1, 1.0f, "")
        controller.setSleepOption(TtsSleepOption.MIN_15)
        assertEquals(1_000_000L + 15 * 60_000L, controller.state.sleepDeadlineMs)
        assertEquals(0L, controller.state.sleepRemainingPausedMs)

        // 5 minutes pass, then pause
        clock += 5 * 60_000L
        controller.pause()
        assertEquals(0L, controller.state.sleepDeadlineMs)
        assertEquals(10 * 60_000L, controller.state.sleepRemainingPausedMs)

        // Paused for 20 minutes (wall clock passes original deadline, but timer was frozen!)
        clock += 20 * 60_000L
        val resumed = controller.resume()
        assertNotNull(resumed)
        assertTrue(controller.state.isPlaying)
        assertEquals(clock + 10 * 60_000L, controller.state.sleepDeadlineMs)
        assertEquals(0L, controller.state.sleepRemainingPausedMs)
    }

    @Test fun `resolveTtsStartPosition resumes saved bookmark in same block or starts at current page slice`() {
        val saved = TtsResumePoint(
            bookId = "b1",
            chapterIndex = 2,
            localBlockIndex = 4,
            rawCharOffset = 180,
            sentenceIndex = 3,
            updatedAt = 5000L
        )

        // Same chapter and same block -> resume from saved rawCharOffset
        val sameBlock = resolveTtsStartPosition(saved, currentChapterIndex = 2, currentLocalBlockIndex = 4)
        assertTrue(sameBlock.resumedFromBookmark)
        assertEquals(180, sameBlock.rawCharOffset)

        // Paginated page containing multiple blocks [3..5] -> resume from saved block 4 offset 180
        val samePageMulti = resolveTtsStartPosition(
            savedPoint = saved,
            currentChapterIndex = 2,
            currentLocalBlockIndex = 3,
            currentPageCharStart = 0,
            currentPageBlockEnd = 5
        )
        assertTrue(samePageMulti.resumedFromBookmark)
        assertEquals(4, samePageMulti.localBlockIndex)
        assertEquals(180, samePageMulti.rawCharOffset)

        // User manually turned to a different slice of the same long block [400..800) -> start at current page charStart 400
        val differentSlice = resolveTtsStartPosition(
            savedPoint = saved,
            currentChapterIndex = 2,
            currentLocalBlockIndex = 4,
            currentPageCharStart = 400,
            currentPageBlockEnd = 4,
            currentPageCharEnd = 800
        )
        assertFalse(differentSlice.resumedFromBookmark)
        assertEquals(400, differentSlice.rawCharOffset)

        // User manually navigated to chapter 5 -> start at chapter 5 block 1 offset 50
        val differentChapter = resolveTtsStartPosition(
            savedPoint = saved,
            currentChapterIndex = 5,
            currentLocalBlockIndex = 1,
            currentPageCharStart = 50
        )
        assertFalse(differentChapter.resumedFromBookmark)
        assertEquals(5, differentChapter.chapterIndex)
        assertEquals(1, differentChapter.localBlockIndex)
        assertEquals(50, differentChapter.rawCharOffset)
    }

    @Test fun `pageIndexForBlockAndChar tracks long paragraph sliced across multiple pages`() {
        val pages = listOf(
            listOf(PageSlice(localBlockIndex = 0, charStart = 0, charEnd = 200)),
            listOf(PageSlice(localBlockIndex = 0, charStart = 200, charEnd = 420)),
            listOf(PageSlice(localBlockIndex = 0, charStart = 420, charEnd = 650), PageSlice(localBlockIndex = 1, charStart = 0, charEnd = -1))
        )
        assertEquals(0, pageIndexForBlockAndChar(pages, localBlockIndex = 0, charOffset = 0))
        assertEquals(0, pageIndexForBlockAndChar(pages, localBlockIndex = 0, charOffset = 199))
        assertEquals(1, pageIndexForBlockAndChar(pages, localBlockIndex = 0, charOffset = 200))
        assertEquals(1, pageIndexForBlockAndChar(pages, localBlockIndex = 0, charOffset = 419))
        assertEquals(2, pageIndexForBlockAndChar(pages, localBlockIndex = 0, charOffset = 420))
        assertEquals(2, pageIndexForBlockAndChar(pages, localBlockIndex = 1, charOffset = 15))
    }

    @Test fun `multi-pause inside same sentence accumulates onRangeStart with zero drift and resumes exact char slice`() {
        val longBlockText = "春风吹过江南岸边的柳树轻轻摇曳在月光之下。第二句夜幕缓缓降临。"
        val chs = listOf(Chapter(0, "第一章", 0L, 100L, 0, 1))
        val blks = mapOf(0 to listOf(Block(0, 0, 0L, 100L, BlockKind.PARAGRAPH)))
        var clock = 10_000L
        val controller = TtsPlaybackController(
            chapters = chs,
            blocksByChapter = blks,
            readBlockRaw = { longBlockText },
            nowMs = { clock }
        )

        controller.start("book-char", "逐字测试", 0, 0, 1.0f, "")
        assertEquals("春风吹过江南岸边的柳树轻轻摇曳在月光之下。", controller.currentUtteranceText)
        assertEquals(0, controller.activeUtteranceBaseOffset)

        // First onRangeStart at offset 6 ("岸边...") -> Pause #1
        controller.onRangeStart(6)
        assertEquals(6, controller.state.spokenRawCharCursor)
        assertEquals(0, controller.state.activeRawCharStart)
        val bm1 = controller.pause()
        assertEquals(6, bm1!!.rawCharOffset)

        // Resume #1 -> speaks sliced tail starting at offset 6
        clock += 5_000L
        controller.resume()
        assertEquals(6, controller.activeUtteranceBaseOffset)
        assertEquals("岸边的柳树轻轻摇曳在月光之下。", controller.currentUtteranceText)

        // Second onRangeStart at relative offset 5 inside the sliced tail -> absolute 6 + 5 = 11 ("轻轻摇曳...") -> Pause #2
        controller.onRangeStart(5)
        assertEquals(11, controller.currentSpokenOffsetInSentence)
        assertEquals(11, controller.state.spokenRawCharCursor)
        val bm2 = controller.pause()
        assertEquals(11, bm2!!.rawCharOffset)

        // Resume #2 -> speaks sliced tail starting at 11 with zero drift
        clock += 3_000L
        controller.resume()
        assertEquals(11, controller.activeUtteranceBaseOffset)
        assertEquals("轻轻摇曳在月光之下。", controller.currentUtteranceText)

        // Rate, pitch, and voice changes mid-sentence keep exact char slice
        controller.onRangeStart(2) // absolute 13 ("摇曳在月光之下。")
        controller.setSpeechRate(1.5f)
        assertEquals(13, controller.activeUtteranceBaseOffset)
        assertEquals("摇曳在月光之下。", controller.currentUtteranceText)
        controller.setPitch(1.2f)
        assertEquals("摇曳在月光之下。", controller.currentUtteranceText)
        controller.setVoice("zh-offline-3")
        assertEquals("摇曳在月光之下。", controller.currentUtteranceText)

        // Cold restart using saved bookmark bm2 (rawCharOffset = 11) -> starts directly from "轻轻摇曳在月光之下。"
        val freshController = TtsPlaybackController(
            chapters = chs,
            blocksByChapter = blks,
            readBlockRaw = { longBlockText },
            nowMs = { clock }
        )
        freshController.start("book-char", "逐字测试", bm2.chapterIndex, bm2.localBlockIndex, 1.0f, "", startRawCharOffset = bm2.rawCharOffset)
        assertEquals(11, freshController.activeUtteranceBaseOffset)
        assertEquals(11, freshController.state.spokenRawCharCursor)
        assertEquals("轻轻摇曳在月光之下。", freshController.currentUtteranceText)
    }

    @Test fun `elapsed-time fallback estimates char offset when engine omits onRangeStart and calibrates via EMA`() {
        val longText = "一二三四五六七八九十十一十二。第二句测试英文 hello world boundary check。"
        val chs = listOf(Chapter(0, "第一章", 0L, 120L, 0, 1))
        val blks = mapOf(0 to listOf(Block(0, 0, 0L, 120L, BlockKind.PARAGRAPH)))
        var clock = 1_000L
        val controller = TtsPlaybackController(
            chapters = chs,
            blocksByChapter = blks,
            readBlockRaw = { longText },
            nowMs = { clock }
        )

        controller.start("book-fb", "兜底测试", 0, 0, 1.0f, "")
        controller.onUtteranceStarted()
        // Advance 2000ms without any onRangeStart callback: 2.0s * 4.2 cps * 1.0x = 8 chars
        clock += 2_000L
        val bm = controller.pause()
        assertNotNull(bm)
        assertEquals(8, bm!!.rawCharOffset)
        assertEquals(8, controller.state.spokenRawCharCursor)

        // Resume continues from estimated char offset 8
        controller.resume()
        assertEquals(8, controller.activeUtteranceBaseOffset)
        assertEquals("九十十一十二。", controller.currentUtteranceText)

        // Completing remaining 7 chars in 1000ms (observed 7.0 cps) calibrates EMA upward from 4.2f
        val cpsBefore = controller.calibratedCharsPerSec
        clock += 1_000L
        controller.onSentenceCompleted()
        assertTrue("EMA should adapt upward: before=$cpsBefore after=${controller.calibratedCharsPerSec}", controller.calibratedCharsPerSec > cpsBefore)

        // Direct fallback helper aligns mid-English word safely back to word start
        val engSentence = "Reading wonderful stories tonight."
        val est = estimateSpokenOffsetFallback(
            sentenceText = engSentence,
            baseOffset = 0,
            elapsedMs = 2_500L, // 2.5 * 4.2 = 10 -> inside "wonderful" (indices 8..16)
            speechRate = 1.0f,
            calibratedCharsPerSec = 4.2f
        )
        assertTrue("expected word start 'wonderful', got '${engSentence.substring(est)}'", engSentence.substring(est).startsWith("wonderful"))
    }

    @Test fun `applyTtsSentenceHighlight renders dual-layer read and unread spans cleanly without reflow`() {
        val text = "春风吹过江南岸边的柳树。"
        val base = AnnotatedString(text)
        val readColor = Color(0xFF3366FF).copy(alpha = 0.12f)
        val remainColor = Color(0xFF3366FF).copy(alpha = 0.26f)

        val dual = applyTtsSentenceHighlight(
            base = base,
            rawFullText = text,
            rawDisplayText = text,
            sliceStart = 0,
            ttsHighlightRange = 0 until text.length,
            highlightColor = readColor,
            ttsRemainingRange = 6 until text.length,
            remainingHighlightColor = remainColor
        )
        assertEquals(text, dual.text)
        assertEquals(2, dual.spanStyles.size)
        assertEquals(0, dual.spanStyles[0].start)
        assertEquals(6, dual.spanStyles[0].end)
        assertEquals(readColor, dual.spanStyles[0].item.background)
        assertEquals(6, dual.spanStyles[1].start)
        assertEquals(text.length, dual.spanStyles[1].end)
        assertEquals(remainColor, dual.spanStyles[1].item.background)

        // Legacy single-layer call (ttsRemainingRange = null) stays 100% compatible
        val legacy = applyTtsSentenceHighlight(
            base = base,
            rawFullText = text,
            rawDisplayText = text,
            sliceStart = 0,
            ttsHighlightRange = 0 until text.length,
            highlightColor = remainColor
        )
        assertEquals(1, legacy.spanStyles.size)
        assertEquals(0, legacy.spanStyles[0].start)
        assertEquals(text.length, legacy.spanStyles[0].end)
    }

    @Test fun `no-op rate pitch and voice updates do not interrupt or restart current utterance`() {
        val controller = TtsPlaybackController(
            chapters = chapters,
            blocksByChapter = blocksByChapter,
            readBlockRaw = { rawTexts[it.index].orEmpty() }
        )
        controller.start("book-noop", "防重入测试", 0, 1, 1.0f, "zh-v1", pitch = 1.0f)
        controller.onRangeStart(3)
        // Same clamped values return null (no restart, receivedRangeStartForUtterance stays true)
        assertNull(controller.setSpeechRate(1.02f)) // clamps to 1.0f
        assertNull(controller.setPitch(0.98f))      // clamps to 1.0f
        assertNull(controller.setVoice("zh-v1"))
        assertTrue(controller.receivedRangeStartForUtterance)
        assertEquals(3, controller.currentSpokenOffsetInSentence)
    }

    @Test fun `applyTtsSentenceHighlight preserves dual-layer unread highlight when cursor splits inline markdown`() {
        val readColor = Color(0xFF3366FF).copy(alpha = 0.12f)
        val remainColor = Color(0xFF3366FF).copy(alpha = 0.26f)

        // Case 1: cursor inside **bold** span -> rawRemaining = "摇曳**在月光之下。"
        val rawBold = "他说：**轻轻摇曳**在月光之下。"
        val parsedBold = MarkdownInlineParser.parse(rawBold, Color.Blue, Color.Gray)
        assertEquals("他说：轻轻摇曳在月光之下。", parsedBold.text)
        val cursorBold = rawBold.indexOf("摇曳")
        val dualBold = applyTtsSentenceHighlight(
            base = parsedBold,
            rawFullText = rawBold,
            rawDisplayText = rawBold,
            sliceStart = 0,
            ttsHighlightRange = 0 until rawBold.length,
            highlightColor = readColor,
            ttsRemainingRange = cursorBold until rawBold.length,
            remainingHighlightColor = remainColor
        )
        val bgSpansBold = dualBold.spanStyles.filter { it.item.background == readColor || it.item.background == remainColor }
        assertEquals(2, bgSpansBold.size)
        assertEquals("他说：轻轻", dualBold.text.substring(bgSpansBold[0].start, bgSpansBold[0].end))
        assertEquals(readColor, bgSpansBold[0].item.background)
        assertEquals("摇曳在月光之下。", dualBold.text.substring(bgSpansBold[1].start, bgSpansBold[1].end))
        assertEquals(remainColor, bgSpansBold[1].item.background)

        // Case 2: cursor inside [label](url) link -> rawRemaining = "风物志](https://example.org/x)全文。"
        val rawLink = "请阅读[江南风物志](https://example.org/x)全文。"
        val parsedLink = MarkdownInlineParser.parse(rawLink, Color.Blue, Color.Gray)
        assertEquals("请阅读江南风物志全文。", parsedLink.text)
        val cursorLink = rawLink.indexOf("风物志")
        val dualLink = applyTtsSentenceHighlight(
            base = parsedLink,
            rawFullText = rawLink,
            rawDisplayText = rawLink,
            sliceStart = 0,
            ttsHighlightRange = 0 until rawLink.length,
            highlightColor = readColor,
            ttsRemainingRange = cursorLink until rawLink.length,
            remainingHighlightColor = remainColor
        )
        val bgSpansLink = dualLink.spanStyles.filter { it.item.background == readColor || it.item.background == remainColor }
        assertEquals(2, bgSpansLink.size)
        assertEquals("请阅读江南", dualLink.text.substring(bgSpansLink[0].start, bgSpansLink[0].end))
        assertEquals("风物志全文。", dualLink.text.substring(bgSpansLink[1].start, bgSpansLink[1].end))
    }
}
