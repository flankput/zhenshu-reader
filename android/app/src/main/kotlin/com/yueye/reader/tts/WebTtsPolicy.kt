package com.yueye.reader.tts

import com.yueye.reader.online.SiteChapter
import com.yueye.reader.online.WebChapter
import com.yueye.reader.online.stableLink
import com.yueye.reader.online.webOrigin

/**
 * 网页阅读接入听书（TTS）的内存章节数据快照与边界策略（纯 Kotlin，可 JVM 单测）。
 */
data class WebTtsChapterData(
    val chapterKey: String,
    val bookTitle: String,
    val chapterTitle: String,
    val chapterIndex: Int,
    val lines: List<String>,
    val isComplete: Boolean
)

sealed class WebTtsNextChapterResult {
    data class Loaded(val chapter: WebTtsChapterData) : WebTtsNextChapterResult()
    data class Blocked(val reason: String, val endOfCatalog: Boolean = false) : WebTtsNextChapterResult()
}

interface WebTtsChapterProvider {
    suspend fun loadNextChapter(currentKey: String): WebTtsNextChapterResult
    suspend fun loadPreviousChapter(currentKey: String): WebTtsNextChapterResult
    fun onChapterSwitched(chapterKey: String, localBlockIndex: Int, rawCharOffset: Int)
    fun onProgressUpdate(chapterKey: String, localBlockIndex: Int, rawCharOffset: Int)
}

internal sealed class WebTtsBoundaryDecision {
    data class AutoFetchStatic(val nextUrl: String, val expectedRef: SiteChapter?) : WebTtsBoundaryDecision()
    data class PauseDynamicSite(val reason: String) : WebTtsBoundaryDecision()
    data class PauseIncompleteChapter(val reason: String) : WebTtsBoundaryDecision()
    data class PauseNeedsVerification(val reason: String) : WebTtsBoundaryDecision()
    data class StopEndOfCatalog(val reason: String) : WebTtsBoundaryDecision()
}

internal fun evaluateWebTtsNextChapterBoundary(
    current: WebChapter,
    catalog: List<SiteChapter>,
    pendingFrom: Int,
    missingPages: Boolean
): WebTtsBoundaryDecision {
    if (missingPages || !current.complete) {
        return WebTtsBoundaryDecision.PauseIncompleteChapter("当前章存在缺页，已安全暂停听书")
    }
    val idx = catalog.indexOf(current.entry)
    if (idx >= 0 && idx == catalog.lastIndex) {
        return WebTtsBoundaryDecision.StopEndOfCatalog("已到目录末章，听书结束")
    }
    if (idx < 0 && current.button("next").isNotBlank()) {
        return WebTtsBoundaryDecision.PauseDynamicSite("动态翻章站点需手动操作，已暂停听书")
    }
    val expectedRef = if (idx >= 0) catalog.getOrNull(idx + 1) else null
    val nextUrl = expectedRef?.url ?: current.next
    if (nextUrl.isBlank()) {
        return if (current.button("next").isNotBlank()) {
            WebTtsBoundaryDecision.PauseDynamicSite("动态翻章站点需手动操作，已暂停听书")
        } else {
            WebTtsBoundaryDecision.StopEndOfCatalog("已到末章，听书结束")
        }
    }
    if (idx >= 0 && pendingFrom in 0..(idx + 1)) {
        return WebTtsBoundaryDecision.PauseNeedsVerification("下一章需要网页核验或登录，已暂停听书")
    }
    val curOrigin = runCatching { webOrigin(current.url) }.getOrNull()
    val nextOrigin = runCatching { webOrigin(nextUrl) }.getOrNull()
    val stableNext = runCatching { stableLink(nextUrl) }.getOrNull()
    if (curOrigin == null || nextOrigin != curOrigin || stableNext != nextUrl || nextUrl == current.url) {
        return WebTtsBoundaryDecision.PauseNeedsVerification("下一章需要网页验证，已暂停听书")
    }
    return WebTtsBoundaryDecision.AutoFetchStatic(nextUrl = nextUrl, expectedRef = expectedRef)
}

internal fun shouldPersistWebTtsProgress(
    privateMode: Boolean,
    reviewMode: Boolean,
    chapterComplete: Boolean
): Boolean = !privateMode && !reviewMode && chapterComplete

internal fun shouldWriteTtsBookmark(
    isWebSession: Boolean,
    isPrivateSession: Boolean
): Boolean = !isWebSession && !isPrivateSession

internal fun shouldRecordTtsListeningStats(isPrivateSession: Boolean): Boolean = !isPrivateSession

/**
 * 纯 Kotlin 网页听书状态机（用于单测验证普通连读、无痕不落盘、动态/缺页安全暂停、退出即停）。
 */
internal class WebTtsSessionStateMachine(
    val privateMode: Boolean,
    val reviewMode: Boolean = false
) {
    var active: Boolean = false
        private set
    var isPlaying: Boolean = false
        private set
    var currentChapterKey: String = ""
        private set
    var currentBlockIndex: Int = 0
        private set
    var pauseNotice: String? = null
        private set
    var bookmarkWrites: Int = 0
        private set
    var progressWrites: Int = 0
        private set
    var cacheWrites: Int = 0
        private set
    var statsWrites: Int = 0
        private set
    val inMemoryChapters: MutableList<String> = mutableListOf()

    fun start(chapterKey: String, blockIndex: Int = 0) {
        active = true
        isPlaying = true
        currentChapterKey = chapterKey
        currentBlockIndex = blockIndex.coerceAtLeast(0)
        pauseNotice = null
        if (chapterKey !in inMemoryChapters) inMemoryChapters.add(chapterKey)
        recordEffects(chapterComplete = true)
    }

    fun onChapterEnd(
        decision: WebTtsBoundaryDecision,
        fetchedNextKey: String? = null,
        fetchedComplete: Boolean = true
    ) {
        if (!active) return
        when (decision) {
            is WebTtsBoundaryDecision.AutoFetchStatic -> {
                if (!fetchedNextKey.isNullOrBlank()) {
                    currentChapterKey = fetchedNextKey
                    currentBlockIndex = 0
                    if (fetchedNextKey !in inMemoryChapters) inMemoryChapters.add(fetchedNextKey)
                    recordEffects(chapterComplete = fetchedComplete)
                } else {
                    isPlaying = false
                    pauseNotice = "下一章加载失败，已安全暂停"
                }
            }
            is WebTtsBoundaryDecision.PauseDynamicSite -> {
                isPlaying = false
                pauseNotice = decision.reason
            }
            is WebTtsBoundaryDecision.PauseIncompleteChapter -> {
                isPlaying = false
                pauseNotice = decision.reason
            }
            is WebTtsBoundaryDecision.PauseNeedsVerification -> {
                isPlaying = false
                pauseNotice = decision.reason
            }
            is WebTtsBoundaryDecision.StopEndOfCatalog -> {
                active = false
                isPlaying = false
                pauseNotice = decision.reason
            }
        }
    }

    fun exitWebReader() {
        active = false
        isPlaying = false
        currentChapterKey = ""
        currentBlockIndex = 0
        if (privateMode) {
            inMemoryChapters.clear()
        }
    }

    private fun recordEffects(chapterComplete: Boolean) {
        if (shouldWriteTtsBookmark(isWebSession = true, isPrivateSession = privateMode)) {
            bookmarkWrites++
        }
        if (shouldPersistWebTtsProgress(privateMode, reviewMode, chapterComplete)) {
            progressWrites++
            cacheWrites++
        }
        if (shouldRecordTtsListeningStats(privateMode)) {
            statsWrites++
        }
    }
}
