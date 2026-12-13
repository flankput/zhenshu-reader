package com.yueye.reader.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yueye.reader.data.BookAnnotations
import com.yueye.reader.online.SiteChapter
import com.yueye.reader.online.WebChapter
import com.yueye.reader.online.WebRecord
import com.yueye.reader.online.chapterNumber
import com.yueye.reader.online.stableLink
import com.yueye.reader.online.webOrigin
import com.yueye.reader.tts.TtsPlaybackState
import com.yueye.reader.tts.TtsScrollVisibleItem
import com.yueye.reader.tts.computeTtsScrollCenterOffsetPx
import com.yueye.reader.tts.isScrollItemInSafeTtsZone
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * 网页阅读器连续跨章无缝上下滚动视图（最多保留 [WEB_STREAM_MAX_CHAPTERS] 章滑动窗口）：
 * - 当最早一章被回收时，在偏移校正完成前暂停进度回写与预加载触发，杜绝索引错位与级联跳章；
 * - 滚动至当前流 >= 80% 时，对静态同源下一章发起单次去重预加载与拼接；
 * - 听书开启且允许自动跟随时，平滑居中滚动到当前朗读句。
 */
@Composable
internal fun WebStreamReaderView(
    scope: CoroutineScope,
    settings: ReaderSettings,
    palette: ResolvedPalette,
    colors: ReaderColors,
    btnStyle: ButtonStyle,
    bodyStyle: TextStyle,
    animationsEnabled: Boolean,
    activeChapter: WebChapter,
    activeKey: String,
    initialBlock: Int,
    initialOffset: Int,
    currentRecord: WebRecord?,
    marks: BookAnnotations,
    catalog: List<SiteChapter>,
    ready: Boolean,
    busy: Boolean,
    missing: Boolean,
    verify: SiteChapter?,
    showChrome: Boolean,
    streamChapters: List<WebStreamChapter>,
    streamLoadError: String?,
    streamPreloadingKey: String?,
    streamPendingEvictionDelta: Int,
    streamJumpRequest: Pair<String, Int>?,
    ttsActiveForWeb: Boolean,
    ttsAutoFollow: Boolean,
    ttsState: TtsPlaybackState,
    getPreload: () -> Pair<String, Deferred<Result<WebChapter>>?>,
    clearPreload: () -> Unit,
    fetchChapter: suspend (String, SiteChapter?) -> WebChapter,
    onUpdateStreamChapters: (List<WebStreamChapter>) -> Unit,
    onAddEvictionDelta: (Int) -> Unit,
    onConsumeEvictionDelta: () -> Unit,
    onConsumeJumpRequest: () -> Unit,
    onSetPreloadingKey: (String?) -> Unit,
    onSetPreloadJob: (Job?) -> Unit,
    onSetLoadError: (String?) -> Unit,
    onSetVerify: (SiteChapter?) -> Unit,
    onActivePositionChanged: (chapter: WebChapter, blockIndex: Int, pixelOffset: Int) -> Unit,
    onToggleChrome: (Boolean) -> Unit,
    onOpenAnnotation: (WebChapter, Int) -> Unit,
    onManualNextDynamic: () -> Unit,
    onRetryIncomplete: () -> Unit,
    onDynamicPage: () -> Unit,
    onOpenVerify: () -> Unit
) {
    val tailChapter = streamChapters.lastOrNull()?.chapter ?: activeChapter
    val tailPendingFrom = currentRecord?.book?.online?.pendingFrom ?: -1
    val tailEligibility = remember(tailChapter, catalog, tailPendingFrom, missing, streamLoadError) {
        evaluateWebStreamNextEligibility(tailChapter, catalog, tailPendingFrom, missing)
    }
    val tailState = remember(tailEligibility, streamPreloadingKey, streamLoadError, verify, tailChapter) {
        when {
            missing || !tailChapter.complete -> WebStreamTailState.IncompleteChapter(
                hasPageButton = tailChapter.button("page").isNotBlank(),
                canVerify = verify != null || tailChapter.page.isNotBlank()
            )
            streamLoadError != null -> WebStreamTailState.LoadFailed(
                reason = streamLoadError,
                canVerify = verify != null
            )
            streamPreloadingKey != null -> WebStreamTailState.LoadingNext(null)
            tailEligibility is WebStreamNextEligibility.StaticAutoEligible -> WebStreamTailState.ReadyForAutoAppend
            tailEligibility is WebStreamNextEligibility.DynamicOnly -> WebStreamTailState.DynamicNext
            tailEligibility is WebStreamNextEligibility.PendingVerify -> WebStreamTailState.LoadFailed(
                reason = "下一章需核验目录或网页登录状态",
                canVerify = true
            )
            else -> WebStreamTailState.EndOfCatalog
        }
    }
    val streamItems = remember(streamChapters, tailState) {
        buildWebStreamItems(streamChapters, tailState)
    }

    val initialItemIdx = remember(activeKey) {
        itemIndexForStreamChapterBlock(streamItems, activeKey, initialBlock)
            .coerceIn(0, (streamItems.size - 1).coerceAtLeast(0))
    }
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = initialItemIdx,
        initialFirstVisibleItemScrollOffset = initialOffset
    )

    val latestStreamChapters by rememberUpdatedState(streamChapters)
    val latestActiveChapter by rememberUpdatedState(activeChapter)
    val latestPendingDelta by rememberUpdatedState(streamPendingEvictionDelta)
    val latestLoadError by rememberUpdatedState(streamLoadError)
    val latestPreloadingKey by rememberUpdatedState(streamPreloadingKey)
    val latestBusy by rememberUpdatedState(busy)
    val latestCatalog by rememberUpdatedState(catalog)
    val latestPendingFrom by rememberUpdatedState(tailPendingFrom)
    val latestMissing by rememberUpdatedState(missing)

    // 当最早一章被回收时同步修正滚轴位置，保证视口 0 跳动
    LaunchedEffect(streamPendingEvictionDelta, streamItems.size) {
        val delta = streamPendingEvictionDelta
        if (delta > 0 && streamItems.isNotEmpty()) {
            val adjusted = adjustScrollIndexAfterEviction(
                currentFirstVisibleIndex = listState.firstVisibleItemIndex,
                evictedItemCount = delta,
                newTotalItems = streamItems.size
            )
            listState.scrollToItem(adjusted, listState.firstVisibleItemScrollOffset)
            onConsumeEvictionDelta()
        }
    }

    LaunchedEffect(streamJumpRequest, streamItems) {
        val req = streamJumpRequest ?: return@LaunchedEffect
        onConsumeJumpRequest()
        val idx = itemIndexForStreamChapterBlock(streamItems, req.first, req.second)
        if (idx in streamItems.indices) {
            listState.scrollToItem(idx, 0)
        }
    }

    fun launchStreamAppend(expectedEligibility: WebStreamNextEligibility.StaticAutoEligible, tailKey: String) {
        if (latestPreloadingKey != null || latestBusy) return
        onSetPreloadingKey(tailKey)
        onSetLoadError(null)
        val job = scope.launch {
            try {
                val (preUrl, preDeferred) = getPreload()
                val loaded = if (preDeferred != null && preUrl == expectedEligibility.nextUrl) {
                    val res = preDeferred.await()
                    clearPreload()
                    res.getOrElse { fetchChapter(expectedEligibility.nextUrl, expectedEligibility.expectedRef) }
                } else {
                    fetchChapter(expectedEligibility.nextUrl, expectedEligibility.expectedRef)
                }
                ensureActive()
                val currentWindow = latestStreamChapters
                val tailCh = currentWindow.lastOrNull()?.chapter ?: latestActiveChapter
                require(
                    loaded.entry != tailCh.entry &&
                        loaded.body != tailCh.body &&
                        webOrigin(loaded.url) == webOrigin(tailCh.url)
                )
                if (expectedEligibility.expectedRef != null) {
                    require(loaded.entry == expectedEligibility.expectedRef)
                }
                val nextLines = splitWebChapterLines(loaded.body)
                val nextStream = WebStreamChapter(
                    chapter = loaded,
                    lines = nextLines,
                    catalogIndex = latestCatalog.indexOf(loaded.entry)
                )
                val res = appendChapterToWindow(currentWindow, nextStream)
                if (res.appended) {
                    if (res.evictedItemCount > 0) {
                        onAddEvictionDelta(res.evictedItemCount)
                    }
                    onUpdateStreamChapters(res.window)
                }
                clearPreload()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                onSetLoadError("下一章加载失败，请重试或网页验证")
                val latestTail = latestStreamChapters.lastOrNull()?.chapter ?: latestActiveChapter
                val n = chapterNumber(latestTail.name)
                onSetVerify(
                    expectedEligibility.expectedRef ?: if (n != null) {
                        SiteChapter("第${n + 1}章", stableLink(expectedEligibility.nextUrl))
                    } else null
                )
            } finally {
                onSetPreloadingKey(null)
            }
        }
        onSetPreloadJob(job)
    }

    LaunchedEffect(listState, streamItems, ready) {
        if (!ready) return@LaunchedEffect
        snapshotFlow {
            Triple(
                listState.firstVisibleItemIndex,
                listState.firstVisibleItemScrollOffset,
                listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            )
        }.distinctUntilChanged().collect { (firstIdx, firstOff, lastVisibleIdx) ->
            // 回收偏移尚未完成校正前跳过本帧位置回写与预加载，防止索引错位与级联翻章
            if (latestPendingDelta > 0) return@collect
            val pos = resolveActiveStreamPosition(streamItems, firstIdx, firstOff)
            if (pos != null) {
                val matched = latestStreamChapters.firstOrNull { it.key == pos.chapterKey }
                if (matched != null) {
                    val maxLine = (matched.lines.size - 1).coerceAtLeast(0)
                    onActivePositionChanged(
                        matched.chapter,
                        pos.localBlockIndex.coerceIn(0, maxLine),
                        pos.pixelOffset
                    )
                }
            }
            // 滚动到加载流 >= 80% 时，对静态同源下一章发起单次去重预加载与拼接
            if (streamItems.isNotEmpty() && (lastVisibleIdx + 1) >= (streamItems.size * 0.8f)) {
                val tail = latestStreamChapters.lastOrNull()
                if (tail != null && latestLoadError == null && latestPreloadingKey == null) {
                    val elig = evaluateWebStreamNextEligibility(
                        tail.chapter,
                        latestCatalog,
                        latestPendingFrom,
                        latestMissing
                    )
                    if (elig is WebStreamNextEligibility.StaticAutoEligible) {
                        launchStreamAppend(elig, tail.key)
                    }
                }
            }
        }
    }

    // 滚动模式下 TTS 自动平滑居中跟随
    LaunchedEffect(
        ttsActiveForWeb,
        ttsAutoFollow,
        ttsState.webChapterKey,
        ttsState.localBlockIndex,
        ttsState.sentenceIndex,
        streamItems
    ) {
        if (!ttsActiveForWeb || !ttsAutoFollow || streamItems.isEmpty()) return@LaunchedEffect
        val targetIdx = itemIndexForStreamChapterBlock(
            streamItems,
            ttsState.webChapterKey,
            ttsState.localBlockIndex
        )
        val layoutInfo = listState.layoutInfo
        val viewportH = layoutInfo.viewportEndOffset - layoutInfo.viewportStartOffset
        if (viewportH <= 0) return@LaunchedEffect
        val visible = layoutInfo.visibleItemsInfo.map {
            TtsScrollVisibleItem(
                itemIndex = it.index,
                topPx = it.offset,
                bottomPx = it.offset + it.size
            )
        }
        val inSafeZone = isScrollItemInSafeTtsZone(
            visibleItems = visible,
            targetItemIndex = targetIdx,
            viewportHeightPx = viewportH,
            sentenceIndex = ttsState.sentenceIndex,
            sentenceCount = ttsState.sentenceCount
        )
        if (!inSafeZone) {
            val itemSize = layoutInfo.visibleItemsInfo.firstOrNull { it.index == targetIdx }?.size ?: 0
            val centerOffset = computeTtsScrollCenterOffsetPx(
                viewportHeightPx = viewportH,
                itemHeightPx = itemSize,
                sentenceIndex = ttsState.sentenceIndex,
                sentenceCount = ttsState.sentenceCount
            )
            if (animationsEnabled) {
                listState.animateScrollToItem(targetIdx, centerOffset)
            } else {
                listState.scrollToItem(targetIdx, centerOffset)
            }
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = settings.horizontalMarginDp.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 56.dp)
    ) {
        items(streamItems, key = { it.key }) { item ->
            when (item) {
                is WebStreamItem.ChapterHeader -> {
                    Text(
                        text = item.chapterTitle,
                        style = bodyStyle.copy(
                            fontSize = (settings.fontSize + 4).sp,
                            fontWeight = FontWeight.Bold
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp, bottom = 16.dp)
                    )
                }
                is WebStreamItem.Paragraph -> {
                    val owner = streamChapters.firstOrNull { it.key == item.chapterKey }
                    if (owner != null) {
                        WebParagraphText(
                            chapterItem = owner.chapter,
                            chapterLines = owner.lines,
                            localIdx = item.localBlockIndex,
                            settings = settings,
                            palette = palette,
                            colors = colors,
                            bodyStyle = bodyStyle,
                            currentRecord = currentRecord,
                            marks = marks,
                            ttsActiveForWeb = ttsActiveForWeb,
                            ttsState = ttsState,
                            onZoneTap = { zone ->
                                if (showChrome) onToggleChrome(false)
                                else if (zone == TapZone.CENTER) onToggleChrome(true)
                                else onToggleChrome(!showChrome)
                            },
                            onToggleChromeFallback = { onToggleChrome(!showChrome) },
                            onLongPressAnnotation = onOpenAnnotation
                        )
                    }
                }
                is WebStreamItem.ChapterSeparator -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        HorizontalDivider(thickness = 1.dp, color = colors.line)
                        Text(
                            text = "${item.chapterTitle} · 完",
                            fontSize = 11.5.sp,
                            color = colors.secondary
                        )
                    }
                }
                is WebStreamItem.TailCard -> {
                    WebStreamTailCard(
                        tailState = item.tailState,
                        colors = colors,
                        btnStyle = btnStyle,
                        busy = busy,
                        onManualNextDynamic = onManualNextDynamic,
                        onRetryIncomplete = onRetryIncomplete,
                        onDynamicPage = onDynamicPage,
                        onRetryNext = {
                            onSetLoadError(null)
                            val tail = latestStreamChapters.lastOrNull()
                            if (tail != null) {
                                val elig = evaluateWebStreamNextEligibility(
                                    tail.chapter,
                                    latestCatalog,
                                    latestPendingFrom,
                                    latestMissing
                                )
                                if (elig is WebStreamNextEligibility.StaticAutoEligible) {
                                    launchStreamAppend(elig, tail.key)
                                }
                            }
                        },
                        onOpenVerify = onOpenVerify
                    )
                }
            }
        }
    }
}
