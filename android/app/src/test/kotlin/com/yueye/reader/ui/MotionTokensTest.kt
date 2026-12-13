package com.yueye.reader.ui

import com.yueye.reader.core.Block
import com.yueye.reader.core.BlockKind
import com.yueye.reader.core.BookParser
import com.yueye.reader.core.Chapter
import com.yueye.reader.data.Book
import com.yueye.reader.data.ImportStage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionTokensTest {
    @Test
    fun `resolveMotionDuration zeros all durations when system animations disabled`() {
        assertEquals(MotionTokens.MICRO_MS, resolveMotionDuration(MotionTokens.MICRO_MS, animationsEnabled = true))
        assertEquals(MotionTokens.STANDARD_MS, resolveMotionDuration(MotionTokens.STANDARD_MS, animationsEnabled = true))
        assertEquals(MotionTokens.EMPHASIZED_MS, resolveMotionDuration(MotionTokens.EMPHASIZED_MS, animationsEnabled = true))
        assertEquals(0, resolveMotionDuration(MotionTokens.MICRO_MS, animationsEnabled = false))
        assertEquals(0, resolveMotionDuration(MotionTokens.LAUNCH_BRAND_MS, animationsEnabled = false))
        assertEquals(0, resolveMotionDuration(-50, animationsEnabled = true))
    }

    @Test
    fun `resolveLaunchStaggerMs steps by 35ms caps at 6 items and zeros when disabled`() {
        assertEquals(0, resolveLaunchStaggerMs(-2, animationsEnabled = true))
        assertEquals(0, resolveLaunchStaggerMs(0, animationsEnabled = true))
        assertEquals(35, resolveLaunchStaggerMs(1, animationsEnabled = true))
        assertEquals(70, resolveLaunchStaggerMs(2, animationsEnabled = true))
        assertEquals(175, resolveLaunchStaggerMs(5, animationsEnabled = true))
        assertEquals(210, resolveLaunchStaggerMs(6, animationsEnabled = true))
        assertEquals(210, resolveLaunchStaggerMs(7, animationsEnabled = true))
        assertEquals(210, resolveLaunchStaggerMs(100, animationsEnabled = true))

        assertEquals(0, resolveLaunchStaggerMs(3, animationsEnabled = false))
        assertEquals(0, resolveLaunchStaggerMs(6, animationsEnabled = false))
    }

    @Test
    fun `shouldPlayColdLaunchBrand and ColdLaunchMotionGate play once on cold start only`() {
        assertTrue(shouldPlayColdLaunchBrand(isColdStart = true, animationsEnabled = true))
        assertFalse(shouldPlayColdLaunchBrand(isColdStart = false, animationsEnabled = true))
        assertFalse(shouldPlayColdLaunchBrand(isColdStart = true, animationsEnabled = false))
        assertFalse(shouldPlayColdLaunchBrand(isColdStart = false, animationsEnabled = false))

        ColdLaunchMotionGate.resetForTest()
        assertTrue(ColdLaunchMotionGate.consumeColdLaunchBrand(animationsEnabled = true))
        // 热启或配置重建绝不重播
        assertFalse(ColdLaunchMotionGate.consumeColdLaunchBrand(animationsEnabled = true))
        assertTrue(ColdLaunchMotionGate.consumeShelfEntrance(animationsEnabled = true))
        assertFalse(ColdLaunchMotionGate.consumeShelfEntrance(animationsEnabled = true))

        // 冷启时若系统关闭动画，消费后也不补播
        ColdLaunchMotionGate.resetForTest()
        assertFalse(ColdLaunchMotionGate.consumeColdLaunchBrand(animationsEnabled = false))
        assertFalse(ColdLaunchMotionGate.consumeColdLaunchBrand(animationsEnabled = true))
        assertFalse(ColdLaunchMotionGate.consumeShelfEntrance(animationsEnabled = false))
        assertFalse(ColdLaunchMotionGate.consumeShelfEntrance(animationsEnabled = true))
    }

    @Test
    fun `import stage and multi-file overall fraction remain strictly monotonic and clamped`() {
        assertEquals(0f, computeOverallImportFraction(0, 0, 0.5f), 0.0001f)
        assertEquals(0f, computeOverallImportFraction(0, -1, 0.5f), 0.0001f)

        val totalFiles = 3
        var prev = -1f
        for (fileIdx in 0 until totalFiles) {
            for (stage in ImportStage.entries) {
                for (local in listOf(0f, 0.5f, 1f)) {
                    val stageFrac = computeImportStageFraction(stage, local)
                    val overall = computeOverallImportFraction(fileIdx, totalFiles, stageFrac)
                    assertTrue("progress must stay within [0,1]: $overall", overall in 0f..1f)
                    assertTrue("progress must be monotonic: prev=$prev cur=$overall", overall >= prev - 1e-6f)
                    prev = overall
                }
            }
        }
        assertEquals(1f, prev, 0.0001f)

        // 越界输入安全钳位
        assertEquals(0f, computeOverallImportFraction(-5, 3, -2f), 0.0001f)
        assertEquals(1f, computeOverallImportFraction(99, 3, 5f), 0.0001f)
    }

    @Test
    fun `BookBoundsRegistry validates viewport visibility and isolates owner tokens on view switch`() {
        val registry = BookBoundsRegistry()
        val ownerGrid = Any()
        val ownerList = Any()

        val validGridBounds = BookCoverBounds(left = 50f, top = 300f, width = 420f, height = 630f)
        val validListBounds = BookCoverBounds(left = 48f, top = 320f, width = 96f, height = 144f, isMiniThumb = true)
        val offscreenBounds = BookCoverBounds(left = 50f, top = -700f, width = 420f, height = 630f)

        // 正常注册与读取
        registry.register("book-1", validGridBounds, owner = ownerGrid)
        assertEquals(validGridBounds, registry.resolveUsable("book-1", "book-1", 1080f, 2460f))

        // 模拟视图切换：List 先注册新坐标，旧 Grid 退出动画完成后 dispose 不应误删新坐标
        registry.register("book-1", validListBounds, owner = ownerList)
        registry.unregister("book-1", owner = ownerGrid)
        assertEquals(validListBounds, registry.resolveUsable("book-1", "book-1", 1080f, 2460f))

        // 离屏坐标应自动拒绝，走降级路径
        registry.register("book-off", offscreenBounds, owner = ownerGrid)
        assertNull(registry.resolveUsable("book-off", "book-off", 1080f, 2460f))

        // 继续阅读卡主 key 离屏时回退到书架主 key
        registry.register("continue:book-1", offscreenBounds, owner = ownerGrid)
        val resolved = registry.resolveUsable("continue:book-1", "book-1", 1080f, 2460f)
        assertNotNull(resolved)
        assertEquals(validListBounds, resolved)

        // 正确 owner 注销后释放
        registry.unregister("book-1", owner = ownerList)
        assertNull(registry.resolveUsable("book-1", "book-1", 1080f, 2460f))

        // 窗口尺寸变化（分屏/旋屏）时 clear 彻底清空旧坐标
        registry.register("book-2", validGridBounds, owner = ownerGrid)
        assertNotNull(registry.resolveUsable("book-2", "book-2", 1080f, 2460f))
        registry.clear()
        assertNull(registry.resolveUsable("book-2", "book-2", 1080f, 2460f))
    }

    @Test
    fun `computeBookTransitionFrame guarantees zero reader edge peeking and compensated paper corners`() {
        val galleryBounds = BookCoverBounds(
            left = 562f,
            top = 810f,
            width = 463f,
            height = 695f,
            topStartCornerDp = 4f,
            topEndCornerDp = 10f,
            isMiniThumb = false
        )
        val miniThumbBounds = BookCoverBounds(
            left = 55f,
            top = 1200f,
            width = 96f,
            height = 144f,
            topStartCornerDp = 2f,
            topEndCornerDp = 5f,
            isMiniThumb = true
        )

        for (bounds in listOf(galleryBounds, miniThumbBounds)) {
            for (isOpening in listOf(true, false)) {
                for (step in 0..100) {
                    val t = step / 100f
                    val f = computeBookTransitionFrame(
                        isOpening = isOpening,
                        rawProgress = t,
                        bounds = bounds,
                        rootWidthPx = 1080f,
                        rootHeightPx = 2460f
                    )
                    // 严格不变量：只要纸面覆盖层尚未铺满全屏（geomT < 1），底层阅读器必须严格不可见
                    if (f.geomT < 0.9999f) {
                        assertEquals(
                            "reader must stay hidden while overlay is smaller than screen (isOpening=$isOpening, t=$t)",
                            0f,
                            f.readerAlpha,
                            0.0001f
                        )
                    }
                    // 严格不变量：底层阅读器可见时，纸面覆盖层必然已全屏贴合
                    if (f.readerAlpha > 0f) {
                        assertEquals("geomT must be 1 when reader is visible", 1f, f.geomT, 0.0001f)
                        assertEquals(0f, f.curLeft, 0.01f)
                        assertEquals(0f, f.curTop, 0.01f)
                    }
                    assertTrue(f.paperAlpha in 0f..1f)
                    assertTrue(f.coverAlpha in 0f..1f)
                }

                // t=0 时纸面底板补偿后的实际屏幕圆角不应小于封面圆角，避免直角露馅
                val startFrame = computeBookTransitionFrame(isOpening, 0f, bounds, 1080f, 2460f)
                val minScale = minOf(startFrame.paperScaleX, startFrame.paperScaleY)
                val visualTopEndDp = startFrame.paperTopEndCornerDp * minScale
                assertTrue(
                    "compensated visual corner ($visualTopEndDp) should match cover corner (${bounds.topEndCornerDp})",
                    visualTopEndDp >= bounds.topEndCornerDp - 0.1f
                )

                // t=1 时完全全屏、零圆角
                val endFrame = computeBookTransitionFrame(isOpening, 1f, bounds, 1080f, 2460f)
                assertEquals(1f, endFrame.geomT, 0.0001f)
                assertEquals(0f, endFrame.paperTopEndCornerDp, 0.0001f)
                assertEquals(0f, endFrame.visualCornerDp, 0.0001f)
                assertEquals(0f, endFrame.paperAlpha, 0.0001f)
                assertEquals(bounds.topEndCornerDp, startFrame.visualCornerDp, 0.0001f)
            }
        }
    }

    @Test
    fun `sliceChapterBlocks uses O1 subList on valid ranges and safely falls back on malformed metadata`() {
        val blocks = listOf(
            Block(0, 0, 0, 20, BlockKind.PARAGRAPH),
            Block(1, 0, 21, 50, BlockKind.PARAGRAPH),
            Block(2, 2, 51, 90, BlockKind.PARAGRAPH),
            Block(3, 2, 91, 130, BlockKind.PARAGRAPH),
            Block(4, 2, 131, 160, BlockKind.PARAGRAPH)
        )
        val chapters = listOf(
            Chapter(0, "第一章", 0, 50, blockStart = 0, blockEnd = 2),
            Chapter(1, "第二章（空章）", 50, 50, blockStart = 2, blockEnd = 2),
            Chapter(2, "第三章", 51, 160, blockStart = 2, blockEnd = 5)
        )

        assertEquals(listOf(blocks[0], blocks[1]), sliceChapterBlocks(chapters, blocks, 0))
        assertTrue(sliceChapterBlocks(chapters, blocks, 1).isEmpty())
        assertEquals(listOf(blocks[2], blocks[3], blocks[4]), sliceChapterBlocks(chapters, blocks, 2))
        assertTrue(sliceChapterBlocks(chapters, blocks, -1).isEmpty())
        assertTrue(sliceChapterBlocks(chapters, blocks, 99).isEmpty())
        assertTrue(sliceChapterBlocks(chapters, emptyList(), 0).isEmpty())

        // 畸形/旧版元数据（blockStart/blockEnd 越界或全为 0）：安全回退至 filter
        val brokenChapters = listOf(
            Chapter(0, "第一章", 0, 50, blockStart = 0, blockEnd = 0),
            Chapter(1, "第二章", 50, 50, blockStart = -5, blockEnd = 999),
            Chapter(2, "第三章", 51, 160, blockStart = 0, blockEnd = 0)
        )
        assertEquals(listOf(blocks[0], blocks[1]), sliceChapterBlocks(brokenChapters, blocks, 0))
        assertTrue(sliceChapterBlocks(brokenChapters, blocks, 1).isEmpty())
        assertEquals(listOf(blocks[2], blocks[3], blocks[4]), sliceChapterBlocks(brokenChapters, blocks, 2))

        // 乱序块列表且区间不匹配：依然通过回退返回准确块
        val interleaved = listOf(
            Block(0, 0, 0, 10, BlockKind.PARAGRAPH),
            Block(1, 1, 11, 20, BlockKind.PARAGRAPH),
            Block(2, 0, 21, 30, BlockKind.PARAGRAPH)
        )
        val interleavedChapters = listOf(
            Chapter(0, "第一章", 0, 30, blockStart = 0, blockEnd = 2),
            Chapter(1, "第二章", 11, 20, blockStart = 1, blockEnd = 2)
        )
        assertEquals(listOf(interleaved[0], interleaved[2]), sliceChapterBlocks(interleavedChapters, interleaved, 0))
        assertEquals(listOf(interleaved[1]), sliceChapterBlocks(interleavedChapters, interleaved, 1))
    }

    @Test
    fun `shouldDeferImmersiveBars defers during opening and closing transitions including mid-open back`() {
        assertTrue(shouldDeferImmersiveBars(isOpeningTransition = true))
        assertFalse(shouldDeferImmersiveBars(isOpeningTransition = false))
        assertTrue(shouldDeferImmersiveBars(isOpeningTransition = true, isClosingTransition = false))
        assertTrue(shouldDeferImmersiveBars(isOpeningTransition = false, isClosingTransition = true))
        assertTrue(shouldDeferImmersiveBars(isOpeningTransition = true, isClosingTransition = true))
        assertFalse(shouldDeferImmersiveBars(isOpeningTransition = false, isClosingTransition = false))
    }

    @Test
    fun `canUseInitialBookFastPath skips stale parserVersion books requiring migration`() {
        fun sampleBook(id: String, format: String, parserVersion: Int) = Book(
            id = id,
            title = "测试书",
            format = format,
            sourceName = "test.txt",
            chapters = listOf(Chapter(0, "第一章", 0, 20, 0, 1)),
            blocks = listOf(Block(0, 0, 0, 20, BlockKind.PARAGRAPH)),
            images = emptySet(),
            cover = null,
            missingImages = emptyList(),
            bytes = 20L,
            createdAt = 1L,
            lastReadAt = 1L,
            chapterIndex = 0,
            percent = 0f,
            anchor = "",
            scroll = 0,
            parserVersion = parserVersion
        )

        assertFalse(canUseInitialBookFastPath(null, "b1"))
        assertFalse(canUseInitialBookFastPath(sampleBook("b2", "TXT", BookParser.INDEX_VERSION), "b1"))
        assertTrue(canUseInitialBookFastPath(sampleBook("b1", "TXT", BookParser.INDEX_VERSION), "b1"))
        assertTrue(canUseInitialBookFastPath(sampleBook("b1", "MARKDOWN", BookParser.INDEX_VERSION), "b1"))
        assertTrue(canUseInitialBookFastPath(sampleBook("b1", "PDF", BookParser.INDEX_VERSION), "b1"))

        val oldVersion = (BookParser.INDEX_VERSION - 1).coerceAtLeast(0)
        if (oldVersion < BookParser.INDEX_VERSION) {
            assertFalse(canUseInitialBookFastPath(sampleBook("b1", "TXT", oldVersion), "b1"))
            assertFalse(canUseInitialBookFastPath(sampleBook("b1", "MARKDOWN", oldVersion), "b1"))
            assertFalse(canUseInitialBookFastPath(sampleBook("b1", "PDF", oldVersion), "b1"))
            assertTrue(canUseInitialBookFastPath(sampleBook("b1", "EPUB", oldVersion), "b1"))
            assertTrue(canUseInitialBookFastPath(sampleBook("b1", "DOCX", oldVersion), "b1"))
        }
    }

    @Test
    fun `computeStaggeredSlotProgress advances smoothly on single clock and caps stagger delay`() {
        // step 0 starts immediately at 0ms
        assertEquals(0f, computeStaggeredSlotProgress(0f, stepIndex = 0), 0.0001f)
        assertTrue(computeStaggeredSlotProgress(120f, stepIndex = 0) in 0.5f..0.99f)
        assertEquals(1f, computeStaggeredSlotProgress(MotionTokens.STANDARD_MS.toFloat(), stepIndex = 0), 0.0001f)

        // step 2 has 70ms delay
        assertEquals(0f, computeStaggeredSlotProgress(69f, stepIndex = 2), 0.0001f)
        assertEquals(0f, computeStaggeredSlotProgress(70f, stepIndex = 2), 0.0001f)
        assertTrue(computeStaggeredSlotProgress(150f, stepIndex = 2) > 0f)
        assertEquals(1f, computeStaggeredSlotProgress(70f + MotionTokens.STANDARD_MS, stepIndex = 2), 0.0001f)

        // step 10 capped at LAUNCH_STAGGER_MAX_ITEMS (6 -> 210ms)
        assertEquals(
            computeStaggeredSlotProgress(300f, stepIndex = MotionTokens.LAUNCH_STAGGER_MAX_ITEMS),
            computeStaggeredSlotProgress(300f, stepIndex = 10),
            0.0001f
        )
        // All slots complete at LAUNCH_ENTRANCE_TOTAL_MS
        for (idx in -1..12) {
            assertEquals(
                1f,
                computeStaggeredSlotProgress(MotionTokens.LAUNCH_ENTRANCE_TOTAL_MS.toFloat(), stepIndex = idx),
                0.0001f
            )
        }
        // Zero duration snaps cleanly at delay threshold
        assertEquals(0f, computeStaggeredSlotProgress(34f, stepIndex = 1, durationMs = 0), 0.0001f)
        assertEquals(1f, computeStaggeredSlotProgress(35f, stepIndex = 1, durationMs = 0), 0.0001f)
    }
}
