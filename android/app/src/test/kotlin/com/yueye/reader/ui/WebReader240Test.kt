package com.yueye.reader.ui

import com.yueye.reader.online.SiteChapter
import com.yueye.reader.online.WebChapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebReader240Test {
    private val base = "https://a.test"
    private val catalog = (1..5).map { SiteChapter("第${it}章", "$base/b/$it") }

    private fun webChapter(
        n: Int,
        next: String = if (n < 5) "$base/b/${n + 1}" else "",
        prev: String = if (n > 1) "$base/b/${n - 1}" else "",
        page: String = "",
        selectors: String = "{}"
    ): WebChapter = WebChapter(
        title = "测试书",
        url = "$base/b/$n",
        name = "第${n}章",
        body = "第一段内容\n第二段内容\n第三段内容",
        toc = "$base/toc",
        prev = prev,
        next = next,
        page = page,
        selectors = selectors,
        high = true
    )

    @Test
    fun tapZoneDividesWidthIntoStrictThirds() {
        assertEquals(TapZone.PREVIOUS, resolveWebTapZone(100f, 900f))
        assertEquals(TapZone.PREVIOUS, resolveWebTapZone(299f, 900f))
        assertEquals(TapZone.CENTER, resolveWebTapZone(300f, 900f))
        assertEquals(TapZone.CENTER, resolveWebTapZone(450f, 900f))
        assertEquals(TapZone.CENTER, resolveWebTapZone(600f, 900f))
        assertEquals(TapZone.NEXT, resolveWebTapZone(601f, 900f))
        assertEquals(TapZone.NEXT, resolveWebTapZone(899f, 900f))
    }

    @Test
    fun pagerTapAndEdgeSwipeRespectMenuAndChapterBoundaries() {
        // 菜单展开时点击任意区域先收起菜单
        assertEquals(
            WebPagerTapAction.HideChrome,
            resolveWebPagerTapAction(
                zone = TapZone.NEXT,
                chromeVisible = true,
                currentPage = 0,
                pageCount = 3,
                isBusy = false,
                isReady = true,
                isChapterComplete = true,
                canGoPrevStatic = true,
                canGoNextStatic = true,
                hasPrevDynamic = false,
                hasNextDynamic = false,
                isLastCatalogChapter = false
            )
        )

        // 中央 1/3 显隐菜单
        assertEquals(
            WebPagerTapAction.ShowChrome,
            resolveWebPagerTapAction(
                zone = TapZone.CENTER,
                chromeVisible = false,
                currentPage = 1,
                pageCount = 3,
                isBusy = false,
                isReady = true,
                isChapterComplete = true,
                canGoPrevStatic = true,
                canGoNextStatic = true,
                hasPrevDynamic = false,
                hasNextDynamic = false,
                isLastCatalogChapter = false
            )
        )

        // 章内前后翻页
        assertEquals(
            WebPagerTapAction.GoToPage(0),
            resolveWebPagerTapAction(
                zone = TapZone.PREVIOUS,
                chromeVisible = false,
                currentPage = 1,
                pageCount = 3,
                isBusy = false,
                isReady = true,
                isChapterComplete = true,
                canGoPrevStatic = true,
                canGoNextStatic = true,
                hasPrevDynamic = false,
                hasNextDynamic = false,
                isLastCatalogChapter = false
            )
        )

        // 章首页左点切回上一章末页
        assertEquals(
            WebPagerTapAction.TurnChapter(-1, toEnd = true),
            resolveWebPagerTapAction(
                zone = TapZone.PREVIOUS,
                chromeVisible = false,
                currentPage = 0,
                pageCount = 3,
                isBusy = false,
                isReady = true,
                isChapterComplete = true,
                canGoPrevStatic = true,
                canGoNextStatic = true,
                hasPrevDynamic = false,
                hasNextDynamic = false,
                isLastCatalogChapter = false
            )
        )

        // 章末页右点切入下一章
        assertEquals(
            WebPagerTapAction.TurnChapter(1, toEnd = false),
            resolveWebPagerTapAction(
                zone = TapZone.NEXT,
                chromeVisible = false,
                currentPage = 2,
                pageCount = 3,
                isBusy = false,
                isReady = true,
                isChapterComplete = true,
                canGoPrevStatic = true,
                canGoNextStatic = true,
                hasPrevDynamic = false,
                hasNextDynamic = false,
                isLastCatalogChapter = false
            )
        )

        // 末章止步提示「已到末章」
        assertEquals(
            WebPagerTapAction.ShowHint("已到末章"),
            resolveWebPagerTapAction(
                zone = TapZone.NEXT,
                chromeVisible = false,
                currentPage = 2,
                pageCount = 3,
                isBusy = false,
                isReady = true,
                isChapterComplete = true,
                canGoPrevStatic = true,
                canGoNextStatic = false,
                hasPrevDynamic = false,
                hasNextDynamic = false,
                isLastCatalogChapter = true
            )
        )

        // 边缘左滑切下一章、右滑回上一章末页、缺页阻止跨章
        assertEquals(
            WebPagerTapAction.TurnChapter(1, toEnd = false),
            resolveWebPagerEdgeSwipe(
                direction = 1,
                isBusy = false,
                isReady = true,
                isChapterComplete = true,
                canGoPrevStatic = true,
                canGoNextStatic = true,
                hasPrevDynamic = false,
                hasNextDynamic = false,
                isLastCatalogChapter = false
            )
        )
        assertTrue(
            resolveWebPagerEdgeSwipe(
                direction = 1,
                isBusy = false,
                isReady = true,
                isChapterComplete = false,
                canGoPrevStatic = true,
                canGoNextStatic = true,
                hasPrevDynamic = false,
                hasNextDynamic = false,
                isLastCatalogChapter = false
            ) is WebPagerTapAction.ShowHint
        )
    }

    @Test
    fun catalogKeywordFilterPreservesOriginalIndices() {
        val entries = listOf(
            SiteChapter("第1章 初入江湖", "$base/1"),
            SiteChapter("第2章 夜雨", "$base/2"),
            SiteChapter("第3章 江湖夜话", "$base/3")
        )
        val hits = filterWebCatalogEntries(entries, "江湖")
        assertEquals(listOf(0, 2), hits.map { it.index })
        assertEquals(3, filterWebCatalogEntries(entries, "").size)
    }

    @Test
    fun streamWindowEnforcesMax3ChaptersAndAdjustsScrollOffsetOnEviction() {
        val c1 = WebStreamChapter(webChapter(1), listOf("a1", "a2", "a3"), 0)
        val c2 = WebStreamChapter(webChapter(2), listOf("b1", "b2"), 1)
        val c3 = WebStreamChapter(webChapter(3), listOf("c1", "c2", "c3", "c4"), 2)
        val c4 = WebStreamChapter(webChapter(4), listOf("d1"), 3)

        var win = listOf(c1)
        assertFalse(appendChapterToWindow(win, c1).appended) // 去重

        win = appendChapterToWindow(win, c2).window
        win = appendChapterToWindow(win, c3).window
        assertEquals(3, win.size)

        // 拼接第 4 章时自动回收 c1（itemCount = 1 + 3 + 1 = 5）
        val res4 = appendChapterToWindow(win, c4)
        assertTrue(res4.appended)
        assertEquals(3, res4.window.size)
        assertEquals(c1, res4.evictedChapter)
        assertEquals(5, res4.evictedItemCount)
        assertEquals(listOf(c2, c3, c4), res4.window)

        // 原视口在第 2 章第 1 段（原下标 = 5 + 1 + 1 = 7），回收后应精准调整至 7 - 5 = 2
        val itemsAfter = buildWebStreamItems(res4.window, WebStreamTailState.ReadyForAutoAppend)
        val adjusted = adjustScrollIndexAfterEviction(
            currentFirstVisibleIndex = 7,
            evictedItemCount = res4.evictedItemCount,
            newTotalItems = itemsAfter.size
        )
        assertEquals(2, adjusted)
        val pos = resolveActiveStreamPosition(itemsAfter, adjusted, 12)!!
        assertEquals(c2.key, pos.chapterKey)
        assertEquals(1, pos.localBlockIndex)
    }

    @Test
    fun streamNextEligibilityStopsOnDynamicIncompleteVerifyAndEnd() {
        val staticOk = evaluateWebStreamNextEligibility(webChapter(2), catalog, pendingFrom = -1, missingPages = false)
        assertTrue(staticOk is WebStreamNextEligibility.StaticAutoEligible)

        val incomplete = evaluateWebStreamNextEligibility(
            webChapter(3, page = "$base/b/3?page=2"),
            catalog,
            pendingFrom = -1,
            missingPages = true
        )
        assertEquals(WebStreamNextEligibility.Incomplete, incomplete)

        val dynamicOnly = evaluateWebStreamNextEligibility(
            WebChapter("测试书", "$base/dyn", "第3章", "正文".repeat(30), selectors = """{"nextButton":"button"}"""),
            emptyList(),
            pendingFrom = -1,
            missingPages = false
        )
        assertEquals(WebStreamNextEligibility.DynamicOnly, dynamicOnly)

        val pendingVerify = evaluateWebStreamNextEligibility(webChapter(2), catalog, pendingFrom = 2, missingPages = false)
        assertEquals(WebStreamNextEligibility.PendingVerify, pendingVerify)

        val end = evaluateWebStreamNextEligibility(webChapter(5, next = ""), catalog, pendingFrom = -1, missingPages = false)
        assertEquals(WebStreamNextEligibility.EndOfCatalog, end)
    }

    @Test
    fun readingModePositionConversionPreservesChapterBlockAndCharOffset() {
        val slice = PageSlice(localBlockIndex = 4, charStart = 36, charEnd = 90)
        val toScroll = convertPaginatedToScrollPosition("k1", listOf(slice), fallbackBlockIndex = 0, lineCount = 10)
        assertEquals("k1", toScroll.chapterKey)
        assertEquals(4, toScroll.blockIndex)
        assertEquals(36, toScroll.charOffset)

        val toPaged = convertScrollToPaginatedPosition("k1", firstVisibleBlockIndex = 4, lineCount = 10)
        assertEquals("k1", toPaged.chapterKey)
        assertEquals(4, toPaged.blockIndex)
        assertEquals(0, toPaged.charOffset)
    }

    @Test
    fun coreMonochromeThemesAndVisibilityIconAreConsistent() {
        val expectedCore = mapOf(
            ThemeMode.DAY to Triple("#FFFFFF", "#0F0F10", "#111111"),
            ThemeMode.EYE to Triple("#F7F2E7", "#1F1D18", "#1F1D18"),
            ThemeMode.NIGHT to Triple("#121214", "#F5F5F7", "#F5F5F7"),
            ThemeMode.OLED to Triple("#000000", "#EAEAEF", "#FFFFFF")
        )
        expectedCore.forEach { (mode, triple) ->
            val pal = ThemeEngine.resolvePaletteHex(AppearanceInput(theme = mode), forReader = true)
            assertEquals(triple.first, pal.background)
            assertEquals(triple.second, pal.text)
            assertEquals(triple.third, pal.accent)
        }
        assertTrue(AppIconToken.entries.contains(AppIconToken.VISIBILITY_OFF))
    }
}
