package com.yueye.reader.ui

import com.yueye.reader.core.Block
import com.yueye.reader.core.BlockKind
import com.yueye.reader.core.BookParser
import com.yueye.reader.core.BookSearchEngine
import com.yueye.reader.core.Chapter
import com.yueye.reader.tts.TtsAdvanceOutcome
import com.yueye.reader.tts.TtsQueuePosition
import com.yueye.reader.tts.TtsSleepOption
import com.yueye.reader.tts.advanceTtsQueue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ReaderOnlineTest {
    @get:Rule val temp = TemporaryFolder()
    private val chapters = List(5) { Chapter(it, "第$it 章", 0, 3, it, it + 1) }
    private val blocks = chapters.map { Block(it.index, it.index, 0, 3, BlockKind.PARAGRAPH) }

    @Test fun gapStopsContinuousScrollUntilAdjacentChapterIsRestored() {
        val saved = setOf(0, 2, 3)
        val range = contiguousChapters(2, 5, saved::contains)
        assertEquals(2..3, range)
        val stream = BookStreamIndex.build(chapters, blocks, 0, range, true)
        assertEquals(listOf(2, 3), stream.items.filterIsInstance<StreamItem.ContentBlock>().map { it.chapterIndex })
        assertEquals(-1, stream.itemIndexForBlock(0, 0))
        assertEquals(-1, stream.itemIndexFor(4, 0))
        assertEquals(3, stream.positionAt(stream.items.lastIndex, 0).chapterIndex)
        assertEquals(0.8f, stream.positionAt(stream.items.lastIndex, 0).percent, 0.0001f)
        assertTrue(contiguousChapters(1, 5, saved::contains).isEmpty())
        assertEquals(0..3, contiguousChapters(2, 5) { it in saved || it == 1 })
    }

    @Test fun virtualStreamMatchesMaterializedIncludingImagesAndEmptyChapters() {
        val empty = Chapter(0, "无正文", 0, 0, 0, 0)
        val table = listOf(empty) + chapters.map { it.copy(index = it.index + 1) }
        val parts = blocks.map { it.copy(chapter = it.chapter + 1) }
        for (range in listOf(0..5, 1..1, 4..5, 0..0)) {
            val reference = BookStreamIndex.build(table, parts, 3, range)
            val virtual = BookStreamIndex.build(table, parts, 3, range, equalChapterWeights = true)
            assertEquals(reference.items, virtual.items)
            for (index in virtual.items.indices) {
                assertEquals(reference.positionAt(index, 0).chapterIndex, virtual.positionAt(index, 0).chapterIndex)
            }
        }
    }

    @Test fun equalChapterProgressDoesNotChangeWhenCacheGrows() {
        val short = chapters.map { it.copy(end = 0) }
        val long = chapters.map { it.copy(end = 20_000L) }
        val current = listOf(blocks[3], blocks[3].copy(start = 4, end = 6))
        for (snapshot in listOf(short, long)) {
            assertEquals(0.7f, readerWeightedProgressPercent(snapshot, 3, current, 1, true), 0.0001f)
        }
    }

    @Test fun cacheResolvesSeparateChapterFilesAndSurvivesEarlierDownloads() = runTest {
        val files = listOf("三月雨", "四月雪").mapIndexed { i, text ->
            val dir = temp.newFolder("part$i")
            BookParser.writeStructured(
                listOf(BookParser.StructuredChapter("章", listOf(BookParser.StructuredBlock.Paragraph(text)))),
                "正文", dir
            )
            File(dir, "source.txt")
        }
        val cache = BlockTextCache(source = files::get)
        val later = blocks[1].copy(index = 0)
        assertEquals("四月雪", cache.getOrLoad(later))
        assertEquals("三月雨", cache.getOrLoad(blocks[0]))
        assertEquals("四月雪", cache.getIfPresent(blocks[1]))
        assertEquals("三月雨", cache.getIfPresent(blocks[0]))
        val before = BookStreamIndex.build(chapters, listOf(later), 0, 1..1)
        val after = BookStreamIndex.build(chapters, blocks.take(2), 0, 0..1)
        assertEquals(before.items[before.itemIndexForBlock(1, 0)].key, after.items[after.itemIndexForBlock(1, 0)].key)
    }

    @Test fun searchOnlyOpensSavedFilesAndReturnsOriginalChapterAndLocalBlock() = runTest {
        val files = mutableMapOf<Int, File>()
        val saved = mutableListOf<Block>()
        for (index in listOf(0, 3)) {
            val dir = temp.newFolder("saved$index")
            val parsed = BookParser.writeStructured(
                listOf(BookParser.StructuredChapter("章", listOf(
                    BookParser.StructuredBlock.Paragraph("首段"),
                    BookParser.StructuredBlock.Paragraph("星光 $index")
                ))), "书", dir
            )
            files[index] = File(dir, "source.txt")
            parsed.blocks.forEach { saved.add(it.copy(index = saved.size, chapter = index)) }
        }
        val opened = mutableSetOf<Int>()
        val result = BookSearchEngine.search(
            File(temp.root, "nonexistent"), chapters, saved, "星光", chapterSource = {
                opened.add(it)
                files.getValue(it)
            }
        )
        assertEquals(setOf(0, 3), opened)
        assertEquals(listOf(0, 3), result.hits.map { it.chapterIndex })
        assertEquals(listOf(1, 1), result.hits.map { it.localBlockIndex })
        assertTrue(result.hits.last().snippet.contains("星光 3"))
    }

    @Test fun sleepTimerPrecedesChapterLoadAndMissingChaptersCannotBeSkipped() {
        val partial = mapOf(0 to listOf(blocks[0]), 3 to listOf(blocks[3]))
        assertEquals(TtsAdvanceOutcome.StoppedAtChapterEnd,
            advanceTtsQueue(chapters, partial, 0, 0, TtsSleepOption.END_OF_CHAPTER, true))
        assertEquals(TtsAdvanceOutcome.AwaitChapter(1),
            advanceTtsQueue(chapters, partial, 0, 0, TtsSleepOption.OFF, true))
        assertEquals(TtsAdvanceOutcome.Next(TtsQueuePosition(3, 0), true),
            advanceTtsQueue(chapters, partial, 0, 0, TtsSleepOption.OFF))
        assertEquals(TtsAdvanceOutcome.EndOfBook,
            advanceTtsQueue(chapters, partial, 4, 0, TtsSleepOption.OFF, true))
    }

    @Test fun failedAttemptReturnsNoBookAndDoesNotExposeSensitiveUrl() = runTest {
        var message = ""
        val result = chapterAttempt({ error("未登录 https://example.test/x?token=secret") }) { message = it }
        assertNull(result)
        assertTrue(message.isNotEmpty())
        assertFalse(message.contains("secret"))
        try {
            chapterAttempt({ throw CancellationException("已离开阅读器") }) { fail("取消不应显示重试") }
            fail("取消必须继续传播")
        } catch (e: CancellationException) {
            assertEquals("已离开阅读器", e.message)
        }
    }

    @Test fun longOfflineNovelKeepsBoundariesAndPaginationStable() {
        val all = contiguousChapters(2999, 5000) { true }
        assertEquals(0..4999, all)
        val long = "长段落跨页！".repeat(500)
        val block = blocks[2].copy(end = long.length.toLong())
        val pages = paginateChapterSlices(listOf(block), 18, 1.7f, 460f, 320f) { long }
        assertTrue(pages.size > 1)
        val slices = pages.flatten()
        assertEquals(long, slices.joinToString("") { long.substring(it.charStart, it.charEnd) })
        assertEquals(pages.lastIndex, pageIndexForBlockAndChar(pages, 0, long.lastIndex))
    }
}
