package com.yueye.reader.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.yueye.reader.online.SiteChapter
import com.yueye.reader.online.WebChapter
import com.yueye.reader.online.webOrigin
import com.yueye.reader.tts.ReaderTtsManager
import com.yueye.reader.tts.TtsPlaybackState
import com.yueye.reader.tts.WebTtsBoundaryDecision
import com.yueye.reader.tts.WebTtsChapterData
import com.yueye.reader.tts.WebTtsChapterProvider
import com.yueye.reader.tts.WebTtsNextChapterResult
import com.yueye.reader.tts.evaluateWebTtsNextChapterBoundary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.launch

/**
 * 网页阅读器与 [ReaderTtsManager] 之间的章节桥接提供方：
 * - 使用 [rememberUpdatedState] 始终读取最新会话状态，避免长驻闭包捕获陈旧值；
 * - 普通模式更新窗口、同步落盘进度与缓存；无痕模式仅在内存切换，严格零落盘；
 * - 上一章与下一章加载后均保证目标章节纳入窗口，确保 UI 高亮与翻页同步。
 */
@Composable
internal fun rememberWebTtsChapterProvider(
    scope: CoroutineScope,
    getStreamChapters: () -> List<WebStreamChapter>,
    setStreamChapters: (List<WebStreamChapter>) -> Unit,
    addEvictionDelta: (Int) -> Unit,
    getActiveChapter: () -> WebChapter,
    setActiveChapter: (WebChapter) -> Unit,
    getCatalog: () -> List<SiteChapter>,
    getPendingFrom: () -> Int,
    isMissing: () -> Boolean,
    isScrollMode: () -> Boolean,
    isPrivateMode: () -> Boolean,
    isReviewMode: () -> Boolean,
    getPreload: () -> Pair<String, Deferred<Result<WebChapter>>?>,
    clearPreload: () -> Unit,
    fetchChapter: suspend (String, SiteChapter?) -> WebChapter,
    persistChapter: suspend (WebChapter, Int, Int) -> Unit,
    onSyncSwitchedUi: (chapter: WebChapter, chapterKey: String, localBlockIndex: Int, rawCharOffset: Int) -> Unit
): WebTtsChapterProvider {
    val latestGetStream by rememberUpdatedState(getStreamChapters)
    val latestSetStream by rememberUpdatedState(setStreamChapters)
    val latestAddEviction by rememberUpdatedState(addEvictionDelta)
    val latestGetActive by rememberUpdatedState(getActiveChapter)
    val latestSetActive by rememberUpdatedState(setActiveChapter)
    val latestGetCatalog by rememberUpdatedState(getCatalog)
    val latestGetPendingFrom by rememberUpdatedState(getPendingFrom)
    val latestIsMissing by rememberUpdatedState(isMissing)
    val latestIsScrollMode by rememberUpdatedState(isScrollMode)
    val latestIsPrivate by rememberUpdatedState(isPrivateMode)
    val latestIsReview by rememberUpdatedState(isReviewMode)
    val latestGetPreload by rememberUpdatedState(getPreload)
    val latestClearPreload by rememberUpdatedState(clearPreload)
    val latestFetch by rememberUpdatedState(fetchChapter)
    val latestPersist by rememberUpdatedState(persistChapter)
    val latestSyncSwitched by rememberUpdatedState(onSyncSwitchedUi)

    return remember(scope) {
        object : WebTtsChapterProvider {
            override suspend fun loadNextChapter(currentKey: String): WebTtsNextChapterResult {
                val stream = latestGetStream()
                val curCh = stream.firstOrNull { it.key == currentKey }?.chapter ?: latestGetActive()
                val catalog = latestGetCatalog()
                val pendingFrom = latestGetPendingFrom()
                return when (val decision = evaluateWebTtsNextChapterBoundary(curCh, catalog, pendingFrom, latestIsMissing())) {
                    is WebTtsBoundaryDecision.AutoFetchStatic -> {
                        try {
                            val (preUrl, preDeferred) = latestGetPreload()
                            val loaded = if (preDeferred != null && preUrl == decision.nextUrl) {
                                val res = preDeferred.await()
                                latestClearPreload()
                                res.getOrElse { latestFetch(decision.nextUrl, decision.expectedRef) }
                            } else {
                                latestFetch(decision.nextUrl, decision.expectedRef)
                            }
                            if (loaded.entry == curCh.entry ||
                                loaded.body == curCh.body ||
                                webOrigin(loaded.url) != webOrigin(curCh.url)
                            ) {
                                return WebTtsNextChapterResult.Blocked("章节校验未通过，已暂停听书")
                            }
                            val nextLines = splitWebChapterLines(loaded.body)
                            val nextIdx = catalog.indexOf(loaded.entry)
                            val nextStream = WebStreamChapter(loaded, nextLines, nextIdx)
                            if (latestIsScrollMode()) {
                                val res = appendChapterToWindow(latestGetStream(), nextStream)
                                if (res.appended) {
                                    if (res.evictedItemCount > 0) latestAddEviction(res.evictedItemCount)
                                    latestSetStream(res.window)
                                }
                            } else {
                                latestSetStream(listOf(nextStream))
                            }
                            if (!latestIsPrivate() && !latestIsReview() && loaded.complete) {
                                runCatching { latestPersist(loaded, 0, 0) }
                            }
                            WebTtsNextChapterResult.Loaded(
                                WebTtsChapterData(
                                    chapterKey = webChapterKey(loaded),
                                    bookTitle = loaded.title,
                                    chapterTitle = loaded.name,
                                    chapterIndex = nextIdx,
                                    lines = nextLines,
                                    isComplete = loaded.complete
                                )
                            )
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            WebTtsNextChapterResult.Blocked("下一章加载失败，已安全暂停")
                        }
                    }
                    is WebTtsBoundaryDecision.PauseDynamicSite -> WebTtsNextChapterResult.Blocked(decision.reason)
                    is WebTtsBoundaryDecision.PauseIncompleteChapter -> WebTtsNextChapterResult.Blocked(decision.reason)
                    is WebTtsBoundaryDecision.PauseNeedsVerification -> WebTtsNextChapterResult.Blocked(decision.reason)
                    is WebTtsBoundaryDecision.StopEndOfCatalog -> WebTtsNextChapterResult.Blocked(decision.reason, endOfCatalog = true)
                }
            }

            override suspend fun loadPreviousChapter(currentKey: String): WebTtsNextChapterResult {
                val stream = latestGetStream()
                val curCh = stream.firstOrNull { it.key == currentKey }?.chapter ?: latestGetActive()
                val catalog = latestGetCatalog()
                val curIdx = catalog.indexOf(curCh.entry)
                val targetRef = if (curIdx > 0) catalog[curIdx - 1] else null
                val targetUrl = targetRef?.url ?: curCh.prev
                if (targetUrl.isBlank()) {
                    return WebTtsNextChapterResult.Blocked(
                        if (curCh.button("prev").isNotBlank()) "动态翻章站点需手动操作，已暂停听书" else "已到首章"
                    )
                }
                return try {
                    val loaded = latestFetch(targetUrl, targetRef)
                    if (loaded.entry == curCh.entry ||
                        loaded.body == curCh.body ||
                        webOrigin(loaded.url) != webOrigin(curCh.url)
                    ) {
                        return WebTtsNextChapterResult.Blocked("章节校验未通过，已暂停听书")
                    }
                    val prevLines = splitWebChapterLines(loaded.body)
                    val prevIdx = catalog.indexOf(loaded.entry)
                    val prevStream = WebStreamChapter(loaded, prevLines, prevIdx)
                    val currentWindow = latestGetStream()
                    if (latestIsScrollMode()) {
                        if (currentWindow.none { it.key == prevStream.key || it.chapter.entry == loaded.entry }) {
                            val combined = (listOf(prevStream) + currentWindow).take(WEB_STREAM_MAX_CHAPTERS)
                            latestSetStream(combined)
                        }
                    } else {
                        latestSetStream(listOf(prevStream))
                    }
                    if (!latestIsPrivate() && !latestIsReview() && loaded.complete) {
                        runCatching { latestPersist(loaded, 0, 0) }
                    }
                    WebTtsNextChapterResult.Loaded(
                        WebTtsChapterData(
                            chapterKey = webChapterKey(loaded),
                            bookTitle = loaded.title,
                            chapterTitle = loaded.name,
                            chapterIndex = prevIdx,
                            lines = prevLines,
                            isComplete = loaded.complete
                        )
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    WebTtsNextChapterResult.Blocked("上一章加载失败，已安全暂停")
                }
            }

            override fun onChapterSwitched(chapterKey: String, localBlockIndex: Int, rawCharOffset: Int) {
                val targetStream = latestGetStream().firstOrNull { it.key == chapterKey } ?: return
                latestSetActive(targetStream.chapter)
                latestSyncSwitched(targetStream.chapter, chapterKey, localBlockIndex, rawCharOffset)
            }

            override fun onProgressUpdate(chapterKey: String, localBlockIndex: Int, rawCharOffset: Int) {
                val targetCh = latestGetStream().firstOrNull { it.key == chapterKey }?.chapter ?: latestGetActive()
                if (!latestIsPrivate() && !latestIsReview() && targetCh.complete) {
                    scope.launch {
                        runCatching {
                            latestPersist(targetCh, localBlockIndex, if (latestIsScrollMode()) 0 else rawCharOffset)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun WebTtsFloatingOverlay(
    visible: Boolean,
    animationsEnabled: Boolean,
    ttsState: TtsPlaybackState,
    expanded: Boolean,
    colors: ReaderColors,
    btnStyle: ButtonStyle,
    privateMode: Boolean,
    navPad: Dp,
    modifier: Modifier = Modifier,
    onToggleExpand: () -> Unit,
    onOpenOptions: () -> Unit
) {
    AnimatedVisibility(
        visible = visible,
        enter = if (animationsEnabled) {
            slideInVertically(tween(MotionTokens.STANDARD_MS, easing = MotionTokens.PaperEase)) { it } +
                fadeIn(tween(MotionTokens.MICRO_MS + 40))
        } else EnterTransition.None,
        exit = if (animationsEnabled) {
            slideOutVertically(tween(MotionTokens.MICRO_MS + 40, easing = MotionTokens.PaperEase)) { it } +
                fadeOut(tween(MotionTokens.MICRO_MS))
        } else ExitTransition.None,
        modifier = modifier.fillMaxWidth()
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 14.dp, bottom = navPad + 28.dp),
            contentAlignment = Alignment.Center
        ) {
            ReaderTtsFloatingBar(
                state = ttsState,
                expanded = expanded,
                colors = colors,
                btnStyle = btnStyle,
                subtitlePrefix = if (privateMode) "无痕" else null,
                onToggleExpand = onToggleExpand,
                onTogglePlayPause = { ReaderTtsManager.togglePlayPause() },
                onPrevSentence = { ReaderTtsManager.previousSentence() },
                onNextSentence = { ReaderTtsManager.nextSentence() },
                onPrevChapter = { ReaderTtsManager.previousChapter() },
                onNextChapter = { ReaderTtsManager.nextChapter() },
                onOpenOptions = onOpenOptions,
                onStop = { ReaderTtsManager.stopWebSession() }
            )
        }
    }
}
