package com.yueye.reader.tts

import com.yueye.reader.online.SiteChapter
import com.yueye.reader.online.WebChapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebTtsStateTest {
    private val base = "https://a.test"
    private val catalog = (1..4).map { SiteChapter("第${it}章", "$base/b/$it") }

    private fun chapter(
        n: Int,
        next: String = if (n < 4) "$base/b/${n + 1}" else "",
        page: String = "",
        selectors: String = "{}"
    ): WebChapter = WebChapter(
        title = "测试小说",
        url = "$base/b/$n",
        name = "第${n}章",
        body = "第一句。第二句。",
        toc = "$base/toc",
        next = next,
        page = page,
        selectors = selectors,
        high = true
    )

    @Test
    fun boundaryEvaluationHandlesStaticDynamicIncompleteVerifyAndEnd() {
        val staticRes = evaluateWebTtsNextChapterBoundary(chapter(1), catalog, pendingFrom = -1, missingPages = false)
        assertTrue(staticRes is WebTtsBoundaryDecision.AutoFetchStatic)
        assertEquals("$base/b/2", (staticRes as WebTtsBoundaryDecision.AutoFetchStatic).nextUrl)

        val dynamicRes = evaluateWebTtsNextChapterBoundary(
            WebChapter("测试小说", "$base/dyn", "第3章", "正文".repeat(30), selectors = """{"nextButton":"button"}"""),
            emptyList(),
            pendingFrom = -1,
            missingPages = false
        )
        assertTrue(dynamicRes is WebTtsBoundaryDecision.PauseDynamicSite)

        val incompleteRes = evaluateWebTtsNextChapterBoundary(
            chapter(2, page = "$base/b/2?page=2"),
            catalog,
            pendingFrom = -1,
            missingPages = true
        )
        assertTrue(incompleteRes is WebTtsBoundaryDecision.PauseIncompleteChapter)

        val verifyRes = evaluateWebTtsNextChapterBoundary(chapter(2), catalog, pendingFrom = 2, missingPages = false)
        assertTrue(verifyRes is WebTtsBoundaryDecision.PauseNeedsVerification)

        val endRes = evaluateWebTtsNextChapterBoundary(chapter(4, next = ""), catalog, pendingFrom = -1, missingPages = false)
        assertTrue(endRes is WebTtsBoundaryDecision.StopEndOfCatalog)
    }

    @Test
    fun normalModeAutoAdvancesAndPersistsWhileIncognitoWritesZeroDiskState() {
        // 普通模式：自动连读下一章并落盘进度，但不写本地 TtsBookmarkStore
        val normal = WebTtsSessionStateMachine(privateMode = false, reviewMode = false)
        normal.start("k1", blockIndex = 2)
        assertTrue(normal.active && normal.isPlaying)
        assertEquals(0, normal.bookmarkWrites)
        assertEquals(1, normal.progressWrites)
        assertEquals(1, normal.cacheWrites)
        assertEquals(1, normal.statsWrites)

        normal.onChapterEnd(
            evaluateWebTtsNextChapterBoundary(chapter(1), catalog, -1, false),
            fetchedNextKey = "k2",
            fetchedComplete = true
        )
        assertTrue(normal.active && normal.isPlaying)
        assertEquals("k2", normal.currentChapterKey)
        assertEquals(2, normal.progressWrites)

        // 遇动态站自动安全暂停
        normal.onChapterEnd(WebTtsBoundaryDecision.PauseDynamicSite("动态站暂停"))
        assertTrue(normal.active)
        assertFalse(normal.isPlaying)
        assertEquals("动态站暂停", normal.pauseNotice)

        // 退出 WebReader 立即停止
        normal.exitWebReader()
        assertFalse(normal.active)
        assertFalse(normal.isPlaying)

        // 无痕模式：可内存态连读下一章，但 0 书签、0 进度、0 缓存、0 统计落盘
        val incognito = WebTtsSessionStateMachine(privateMode = true, reviewMode = false)
        incognito.start("k1", blockIndex = 0)
        incognito.onChapterEnd(
            evaluateWebTtsNextChapterBoundary(chapter(1), catalog, -1, false),
            fetchedNextKey = "k2",
            fetchedComplete = true
        )
        assertTrue(incognito.active && incognito.isPlaying)
        assertEquals(listOf("k1", "k2"), incognito.inMemoryChapters)
        assertEquals(0, incognito.bookmarkWrites)
        assertEquals(0, incognito.progressWrites)
        assertEquals(0, incognito.cacheWrites)
        assertEquals(0, incognito.statsWrites)

        // 退出 WebReader 时无痕内存现场立刻清空
        incognito.exitWebReader()
        assertFalse(incognito.active)
        assertTrue(incognito.inMemoryChapters.isEmpty())
    }
}
