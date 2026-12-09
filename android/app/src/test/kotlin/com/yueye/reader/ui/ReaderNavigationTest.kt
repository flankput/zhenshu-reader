package com.yueye.reader.ui

import com.yueye.reader.core.Block
import com.yueye.reader.core.BlockKind
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.ByteArrayInputStream
import com.yueye.reader.core.BookParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

class ReaderNavigationTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun `position gate rejects stale chapter and mode events until layout confirmed`() {
        val target = ReaderPositionTarget("book", 16, true)
        val staleChapter = ReaderPositionTarget("book", 15, true)
        val staleMode = ReaderPositionTarget("book", 16, false)
        assertNull(readerListPosition(readerPositionSynchronized(staleChapter, target, true), 2, 67, 2, 5))
        assertNull(readerListPosition(readerPositionSynchronized(staleMode, target, true), 2, 67, 2, 5))
        assertNull(readerListPosition(readerPositionSynchronized(null, target, true), 2, 67, 2, 5))
        assertNull(readerListPosition(readerPositionSynchronized(target, target, false), 2, 67, 2, 5))
        assertNull(readerPagerPosition(readerPositionSynchronized(null, target, false), 1, 5))
        assertNull(readerPagerPosition(false, 0, 5))
        assertNull(readerPagerPosition(false, 99, 5))
        assertTrue(readerPositionSynchronized(target, target, true))
        assertTrue(readerSaveTargetCurrent(target, target, true))
        assertFalse(readerSaveTargetCurrent(staleChapter, target, true))
        assertFalse(readerSaveTargetCurrent(staleMode, target, true))
        assertFalse(readerSaveTargetCurrent(target, target, false))
        assertEquals(ReaderBlockPosition(0, 0), readerListPosition(true, 2, 0, 2, 0))
        assertEquals(ReaderBlockPosition(0, 0), readerListPosition(true, -4, 12, 2, 0))
        assertEquals(ReaderBlockPosition(0, 67), readerListPosition(true, 2, 67, 2, 5))
        assertEquals(ReaderBlockPosition(1, 0), readerPagerPosition(true, 2, 5))
        assertEquals(ReaderBlockPosition(4, 0), readerListPosition(true, 99, 12, 2, 5))
        assertNull(readerPagerPosition(true, 0, 5))
        assertNull(readerPagerPosition(true, 6, 5))
    }

    @Test fun `reopening a book does not revert anchored block to earlier similar text`() {
        val blocks = listOf(Block(80, 16, 0, 10, BlockKind.PARAGRAPH), Block(81, 16, 10, 20, BlockKind.PARAGRAPH), Block(82, 16, 20, 30, BlockKind.PARAGRAPH))
        val driftBefore = "识到这句相似的开头"
        val driftAfter = "识到另一段正文，然后去一条原本坚信的线索。"
        val texts = mapOf(blocks[0] to "去一条原本坚信的线索。他意", blocks[1] to driftBefore, blocks[2] to driftAfter)
        val savedBefore = kotlinx.coroutines.runBlocking { readerAnchorBlock(1, blocks, driftBefore) { texts.getValue(it) } }
        val savedAfter = kotlinx.coroutines.runBlocking { readerAnchorBlock(0, blocks, driftAfter) { texts.getValue(it) } }
        assertEquals(1, savedBefore)
        assertEquals(2, savedAfter)
        val restoredAfter = kotlinx.coroutines.runBlocking { readerAnchorBlock(savedAfter, blocks, driftAfter) { texts.getValue(it) } }
        assertEquals(savedAfter, restoredAfter)
        assertTrue(texts.getValue(blocks[1]).startsWith("识到"))
        assertTrue(texts.getValue(blocks[2]).startsWith("识到"))
        assertNotEquals(savedBefore, restoredAfter)
    }

    @Test fun `seventeen chapter images use bounded painter decode instead of full copies`() {
        val (width, height) = readerImageDecodeSize()
        assertTrue("decode ${width}x$height must stay under 5 MiB per image", width.toLong() * height * 4L < 5L * 1024 * 1024)
        assertTrue("17 images must not retain the legacy 130+ MiB", 17L * width * height * 4L < 80L * 1024 * 1024)
    }

    @Test fun `stale chapter and block progress never index outside restored lists`() {
        val restoredChapter = safeReaderChapterIndex(16, 17)
        val restoredBlock = readerProgressBlock(5, 20)
        assertEquals(16, restoredChapter)
        assertEquals(5, restoredBlock)
        assertEquals(7, readerRestoreItem(restoredBlock, 20, 2))
        assertNotEquals(readerBlockKey(0, 3), readerBlockKey(1, 3))
        assertEquals("1:3", readerBlockKey(1, 3))
        assertEquals(16, safeReaderChapterIndex(17, 17))
        assertEquals(0, safeReaderChapterIndex(-3, 17))
        assertEquals(0, safeReaderChapterIndex(5, 0))
        assertEquals(2, readerRestoreItem(0, 12, 2))
        assertEquals(15, readerRestoreItem(13, 13, 2))
        assertEquals(2, readerRestoreItem(-4, 0, 2))
        // Every chapter starts at its title, independent of the old chapter size.
        // Deferring until recomposition avoids applying this target to stale items.
        assertEquals(0, readerRestorePagerPage(0, 0))
        assertEquals(1, readerRestorePagerPage(0, 200))
        assertEquals(2, readerRestoreItem(0, 0, 2))
        assertEquals(2, readerRestoreItem(0, 200, 2))
        assertEquals(202, readerRestoreItem(200, 200, 2))
    }

    @Test fun `legacy restored chapter and block expressions fail where safe navigation survives`() {
        val blocks = List(5) { Block(it, 16, it * 10L, it * 10L + 10L, BlockKind.PARAGRAPH) }
        assertThrows(IndexOutOfBoundsException::class.java) { blocks[17] }
        assertThrows(IndexOutOfBoundsException::class.java) { blocks[5] }
        assertEquals(4, readerProgressBlock(17, 5))
        assertEquals(4, readerProgressBlock(5, 5))
        assertEquals(0, readerProgressBlock(-1, 0))
        repeat(17) { chapter ->
            val next = chapter + 1
            val restored = safeReaderChapterIndex(next, 17)
            assertTrue(restored in 0..16)
            assertEquals(6, readerRestoreItem(4, 5, 2))
            assertEquals(2, readerRestoreItem(readerProgressBlock(0, 5), 5, 2))
        }
        assertTrue(readerShouldWriteProgress(2, 1))
        assertFalse(readerShouldWriteProgress(1, 2))
        assertTrue(readerShouldWriteProgress(2, 2))
        assertEquals(0f, readerProgressPercent(0, 17, 0, 5), 0.0001f)
        assertEquals(0.98823524f, readerProgressPercent(16, 17, 4, 5), 0.0001f)
        assertEquals(1f, readerProgressPercent(16, 17, 5, 5), 0.0001f)
        assertEquals(0f, readerProgressPercent(5, 0, 0, 0), 0.0001f)
        assertEquals(146_880_000L, 17L * 1200 * 1800 * 4)
        assertTrue(17L * 1200 * 1800 * 4 > 140L * 1024 * 1024)
    }

    @Test fun `seventeen chapter anchor restores chapter local block despite global indices`() {
        // TXT parsing merges consecutive lines; construct the exact contract independently.
        // The separate parser test proves real UTF-16/emoji offsets and chapter ownership.
        val blocks = List(5) { local -> Block(200 + local, 16, local * 10L, local * 10L + 10L, BlockKind.PARAGRAPH) }
        val expected = 2
        val readText: (Block) -> String = { block ->
            val local = blocks.indexOf(block)
            "第17章第${local + 1}段😀"
        }
        val restored = kotlinx.coroutines.runBlocking { readerAnchorBlock(0, blocks, "第17章第3段") { readText(it) } }
        assertEquals(expected, restored)
        assertEquals(expected + 1, readerRestorePagerPage(restored, blocks.size))
        val legacyGlobalIndex = blocks.first { readText(it).contains("第17章第3段") }.index
        assertTrue(legacyGlobalIndex >= blocks.size)
        assertEquals(blocks.lastIndex, legacyGlobalIndex.coerceIn(0, blocks.lastIndex))
        assertNotEquals(blocks.lastIndex, restored)
    }

    @Test fun `unmeasured pager negative page and empty chapter never index body blocks`() {
        val blocks = List(2) { Block(it, 0, it * 10L, it * 10L + 10L, BlockKind.PARAGRAPH) }
        // Reproduces the FATAL: first measurement reports page -1 before layout completes.
        assertThrows(IndexOutOfBoundsException::class.java) { blocks[-1 - 2] }
        assertNull(readerPagerBlockAt(-1, blocks.size))
        assertNull(readerPagerBlockAt(0, blocks.size))
        assertEquals(0, readerPagerBlockAt(1, blocks.size))
        assertEquals(1, readerPagerBlockAt(2, blocks.size))
        assertNull(readerPagerBlockAt(3, blocks.size))
        assertNull(readerPagerBlockAt(Int.MAX_VALUE, blocks.size))
        assertNull(readerPagerBlockAt(-1, 0))
        assertNull(readerPagerBlockAt(1, 0))
        assertNull(readerPagerBlockAt(Int.MAX_VALUE, 0))
        assertNull(readerPagerBlockAt(0, 0))
        // A full two-block chapter is title, body 1, body 2, footer: no blank hole.
        assertEquals(1, readerRestorePagerPage(0, 2))
        assertEquals(0, readerPagerBlockAt(1, 2))
        assertEquals(1, readerPagerBlockAt(2, 2))
        assertNull(readerPagerBlockAt(3, 2))
        assertEquals(0, readerPagerBlockAt(1, 1))
        assertNull(readerPagerBlockAt(2, 1))
        assertEquals(1, readerRestorePagerPage(0, 2))
        assertEquals(2, readerRestorePagerPage(1, 2))
    }

    @Test fun `pager title body and footer mapping stays bounded for empty chapters`() {
        assertEquals(0, readerRestorePagerPage(0, 0))
        assertEquals(1, readerRestorePagerPage(0, 1))
        assertEquals(5, readerRestorePagerPage(5, 5))
        assertEquals(5, readerRestorePagerPage(4, 5))
        assertEquals(15, readerRestoreItem(13, 13, 2))
    }

    @Test fun `seventeen parsed chapters keep UTF16 offsets and surrogate pairs across jumps`() {
        val chapters = (1..17).map { number ->
            val title = if (number == 17) "第17章 结尾" else "第${number}章"
            title + "\r\n正文" + number + "😀结束\r\n"
        }
        val raw = ("\uFEFF" + chapters.joinToString("")).toByteArray(Charsets.UTF_16LE)
        val parsed = BookParser.parse(ByteArrayInputStream(raw), "seventeen.txt", "测试", temp.root)
        assertEquals(17, parsed.chapters.size)
        repeat(17) { chapter ->
            val blocks = parsed.blocks.filter { it.chapter == chapter }
            assertTrue(blocks.isNotEmpty())
            blocks.forEach { block ->
                val text = BookParser.readBlock(File(temp.root, "source.txt"), block)
                assertTrue("chapter=$chapter block=${block.index} offset=${block.start}..${block.end}", text.contains("正文${chapter + 1}😀结束"))
            }
            val restored = safeReaderChapterIndex(chapter, parsed.chapters.size)
            assertEquals(chapter, restored)
        }
    }

    @Test fun `catalog selection always dismisses and preserves same chapter`() {
        var dismissals = 0
        val dismiss: () -> Unit = { dismissals++ }
        assertEquals(16, readerChapterSelection(16, 16, 111, dismiss))
        assertEquals(1, dismissals)
        assertEquals(17, readerChapterSelection(16, 17, 111, dismiss))
        assertEquals(2, dismissals)
        assertEquals(110, readerChapterSelection(16, Int.MAX_VALUE, 111, dismiss))
        assertEquals(0, readerChapterSelection(16, Int.MIN_VALUE, 111, dismiss))
        assertEquals(4, dismissals)
    }

    @Test fun `leaving reader waits for successful persistence`() = kotlinx.coroutines.runBlocking {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        var leaves = 0
        val exiting = CoroutineScope(coroutineContext).launch {
            assertTrue(readerLeaveAfterSave({ gate.await(); true }) { leaves++ })
        }
        kotlinx.coroutines.yield()
        assertEquals(0, leaves)
        gate.complete(Unit)
        exiting.join()
        assertEquals(1, leaves)
    }

    @Test fun `failed persistence never leaves reader`() = kotlinx.coroutines.runBlocking {
        var leaves = 0
        assertFalse(readerLeaveAfterSave({ throw java.io.IOException("disk full") }) { leaves++ })
        assertEquals(0, leaves)
        assertFalse(readerLeaveAfterSave({ false }) { leaves++ })
        assertEquals(0, leaves)
    }

    @Test fun `cancelling exit cannot cancel the in flight write`() = kotlinx.coroutines.runBlocking {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        var persisted = false
        val exiting = CoroutineScope(coroutineContext).launch {
            readerPersistUninterruptibly { gate.await(); persisted = true }
        }
        kotlinx.coroutines.yield()
        exiting.cancel()
        kotlinx.coroutines.yield()
        assertFalse(persisted)
        gate.complete(Unit)
        exiting.join()
        assertTrue(persisted)
    }

    @Test fun `unreadable block returns empty helper with explicit UI placeholder constant`() {
        val source = File(temp.root, "source.txt")
        val block = Block(0, 16, 0, 100, BlockKind.PARAGRAPH)
        assertEquals("", readerBlockTextOrEmpty(source, block))
        assertTrue(READER_BLOCK_READ_ERROR.contains("读取失败"))
        assertEquals("下一章正文", readerBlockTextOrEmpty(source, block.copy(start = 0, end = 5)).takeIf { it.isNotEmpty() } ?: run {
            source.writeBytes(byteArrayOf(0xff.toByte(), 0xfe.toByte()) + "下一章正文".toByteArray(Charsets.UTF_16LE))
            readerBlockTextOrEmpty(source, block.copy(start = 0, end = 5))
        })
    }

    @Test fun `stepper enabled range helpers enable both buttons in default range and clamp at bounds`() {
        assertTrue(canDecreaseFontSize(18))
        assertTrue(canIncreaseFontSize(18))
        assertFalse(canDecreaseFontSize(14))
        assertTrue(canIncreaseFontSize(14))
        assertTrue(canDecreaseFontSize(30))
        assertFalse(canIncreaseFontSize(30))

        assertTrue(canDecreaseLineSpacing(1.8f))
        assertTrue(canIncreaseLineSpacing(1.8f))
        assertFalse(canDecreaseLineSpacing(1.3f))
        assertTrue(canIncreaseLineSpacing(1.3f))
        assertTrue(canDecreaseLineSpacing(2.5f))
        assertFalse(canIncreaseLineSpacing(2.5f))
    }
}
