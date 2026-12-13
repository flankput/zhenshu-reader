package com.yueye.reader.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yueye.reader.core.Block
import com.yueye.reader.core.BlockKind
import com.yueye.reader.data.BookAnnotations
import com.yueye.reader.online.SiteChapter
import com.yueye.reader.online.WebChapter
import com.yueye.reader.online.WebRecord
import com.yueye.reader.tts.TtsPlaybackState
import com.yueye.reader.tts.resolvePaginatedFollowTargetPage
import com.yueye.reader.tts.shouldUseImmediatePagerJump
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * 网页阅读器段落渲染单元（分页与滚动模式复用）：
 * - 支持首行缩进、书签菱形前缀、划线底色、TTS 句级/字级双层高亮与左侧朗读条；
 * - 支持三区点击映射与长按唤起段落标注面板。
 */
@Composable
internal fun WebParagraphText(
    chapterItem: WebChapter,
    chapterLines: List<String>,
    localIdx: Int,
    settings: ReaderSettings,
    palette: ResolvedPalette,
    colors: ReaderColors,
    bodyStyle: TextStyle,
    currentRecord: WebRecord?,
    marks: BookAnnotations,
    ttsActiveForWeb: Boolean,
    ttsState: TtsPlaybackState,
    slice: PageSlice? = null,
    onZoneTap: ((TapZone) -> Unit)? = null,
    onToggleChromeFallback: () -> Unit = {},
    onLongPressAnnotation: (WebChapter, Int) -> Unit,
    pagerLeftInRootPx: Float = 0f,
    pagerWidthPx: Float = 0f
) {
    val rawLine = chapterLines.getOrNull(localIdx) ?: return
    val sStart = slice?.charStart?.coerceIn(0, rawLine.length) ?: 0
    val sEnd = if (slice == null || slice.charEnd < 0) rawLine.length else slice.charEnd.coerceIn(sStart, rawLine.length)
    val excerpt = rawLine.substring(sStart, sEnd)
    val indentPrefix = if (settings.firstLineIndent && sStart == 0) "　　" else ""
    val displayStr = indentPrefix + excerpt
    val chKey = webChapterKey(chapterItem)
    val chMarkIdx = currentRecord?.book?.online?.entries?.indexOf(chapterItem.entry) ?: -1
    val hl = if (chMarkIdx >= 0) marks.highlightAt(chMarkIdx, localIdx) else null
    val bookmarked = if (chMarkIdx >= 0) marks.hasBookmark(chMarkIdx, localIdx) else false
    val isSpeaking = ttsActiveForWeb &&
        ttsState.webChapterKey == chKey &&
        ttsState.localBlockIndex == localIdx

    val highlightRange = if (isSpeaking && ttsState.activeRawCharEnd > ttsState.activeRawCharStart) {
        ttsState.activeRawCharStart until ttsState.activeRawCharEnd
    } else null
    val remainingRange = if (highlightRange != null) {
        val cursor = ttsState.spokenRawCharCursor.coerceIn(ttsState.activeRawCharStart, ttsState.activeRawCharEnd)
        if (cursor < ttsState.activeRawCharEnd) cursor until ttsState.activeRawCharEnd else IntRange.EMPTY
    } else null

    val annotated = remember(
        displayStr, rawLine, sStart, indentPrefix.length,
        highlightRange, remainingRange, colors.accent
    ) {
        val base = AnnotatedString(displayStr)
        if (highlightRange == null) base
        else {
            val adjustedRange = (highlightRange.first + indentPrefix.length)..(highlightRange.last + indentPrefix.length)
            val adjustedRem = remainingRange?.let {
                if (it.isEmpty()) IntRange.EMPTY else (it.first + indentPrefix.length)..(it.last + indentPrefix.length)
            }
            applyTtsSentenceHighlight(
                base = base,
                rawFullText = indentPrefix + rawLine,
                rawDisplayText = displayStr,
                sliceStart = if (sStart == 0) 0 else sStart + indentPrefix.length,
                ttsHighlightRange = adjustedRange,
                highlightColor = colors.accent.copy(alpha = 0.14f),
                ttsRemainingRange = adjustedRem,
                remainingHighlightColor = colors.accent.copy(alpha = 0.28f)
            )
        }
    }

    var blockLeftInRootPx by remember { mutableFloatStateOf(0f) }
    val latestOnZoneTap by rememberUpdatedState(onZoneTap)
    val latestFallback by rememberUpdatedState(onToggleChromeFallback)
    val latestLongPress by rememberUpdatedState(onLongPressAnnotation)
    val latestChapterItem by rememberUpdatedState(chapterItem)
    val latestPagerW by rememberUpdatedState(pagerWidthPx)
    val latestPagerLeft by rememberUpdatedState(pagerLeftInRootPx)

    val hlBg = when {
        hl != null -> if (palette.isDark) Color(hl.color.darkBgArgb) else Color(hl.color.lightBgArgb)
        else -> Color.Transparent
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned { coords ->
                blockLeftInRootPx = coords.positionInRoot().x
            }
            .pointerInput(chKey, localIdx, sStart) {
                detectTapGestures(
                    onTap = { localOffset ->
                        val zoneCb = latestOnZoneTap
                        if (zoneCb != null && latestPagerW > 0f) {
                            val xInPager = (blockLeftInRootPx - latestPagerLeft) + localOffset.x
                            zoneCb(resolveWebTapZone(xInPager, latestPagerW))
                        } else {
                            latestFallback()
                        }
                    },
                    onLongPress = {
                        latestLongPress(latestChapterItem, localIdx)
                    }
                )
            }
            .drawBehind {
                if (isSpeaking) {
                    val barW = 2.5.dp.toPx()
                    val barX = -8.dp.toPx()
                    val topY = 3.dp.toPx()
                    val barH = (size.height - 8.dp.toPx()).coerceAtLeast(12.dp.toPx())
                    drawRoundRect(
                        color = colors.accent.copy(alpha = 0.80f),
                        topLeft = Offset(barX, topY),
                        size = Size(barW, barH),
                        cornerRadius = CornerRadius(barW, barW)
                    )
                }
            }
            .then(
                if (hlBg != Color.Transparent) {
                    Modifier
                        .background(hlBg, RoundedCornerShape(6.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                } else {
                    Modifier
                }
            )
            .padding(bottom = settings.paragraphSpacingDp.dp)
    ) {
        Text(
            text = if (bookmarked && sStart == 0) AnnotatedString("◆ ") + annotated else annotated,
            style = bodyStyle
        )
    }
}

/**
 * 网页阅读器左右分页视图：
 * - 三区点击（左 1/3 上一页、中 1/3 显隐顶底栏、右 1/3 下一页）与边缘左/右滑跨章；
 * - 翻至 80% 触发下一章单次去重预加载；
 * - 支持音量键翻页与听书自动跟随翻页。
 */
@Composable
internal fun WebPagedReaderView(
    scope: CoroutineScope,
    settings: ReaderSettings,
    palette: ResolvedPalette,
    colors: ReaderColors,
    bodyStyle: TextStyle,
    animationsEnabled: Boolean,
    viewportWidthDp: Float,
    viewportHeightDp: Float,
    activeChapter: WebChapter,
    activeLines: List<String>,
    activeKey: String,
    catalog: List<SiteChapter>,
    catalogIndex: Int,
    prevUrl: String,
    nextUrl: String,
    currentRecord: WebRecord?,
    marks: BookAnnotations,
    block: Int,
    offset: Int,
    pendingJumpToEnd: Boolean,
    pendingCharOffset: Int,
    jumpVersion: Int,
    showChrome: Boolean,
    busy: Boolean,
    ready: Boolean,
    ttsActiveForWeb: Boolean,
    ttsAutoFollow: Boolean,
    ttsState: TtsPlaybackState,
    onConsumeJumpTargets: () -> Unit,
    onPageSettled: (localBlockIndex: Int, charStart: Int) -> Unit,
    onTriggerPreload: (String) -> Unit,
    onShowChromeChange: (Boolean) -> Unit,
    onTurnChapter: (kind: String, toEnd: Boolean) -> Unit,
    onShowHint: (String) -> Unit,
    onOpenAnnotation: (WebChapter, Int) -> Unit,
    onBindVolumeTurnHandler: (((Boolean) -> Unit)?) -> Unit
) {
    val blocks = remember(activeLines) {
        activeLines.mapIndexed { i, str ->
            Block(i, 0, 0, str.length.toLong(), BlockKind.PARAGRAPH)
        }
    }
    val pages = remember(
        activeLines,
        viewportWidthDp,
        viewportHeightDp,
        settings.fontSize,
        settings.lineSpacing,
        settings.paragraphSpacingDp,
        settings.horizontalMarginDp
    ) {
        paginateChapterSlices(
            blocks = blocks,
            fontSizeSp = settings.fontSize,
            lineSpacing = settings.lineSpacing,
            viewportHeightDp = (viewportHeightDp - 12f).coerceAtLeast(220f),
            viewportWidthDp = viewportWidthDp,
            paragraphSpacingDp = settings.paragraphSpacingDp,
            horizontalMarginDp = settings.horizontalMarginDp
        ) { activeLines[it.index] }
    }
    val pageCount = pages.size.coerceAtLeast(1)
    val initialPage = remember(activeKey, pages.size) {
        when {
            pendingJumpToEnd -> (pageCount - 1).coerceAtLeast(0)
            pendingCharOffset >= 0 -> pageIndexForBlockAndChar(pages, block, pendingCharOffset).coerceIn(0, pageCount - 1)
            else -> pageIndexForBlockAndChar(pages, block, offset).coerceIn(0, pageCount - 1)
        }
    }
    val pagerState = rememberPagerState(initialPage = initialPage) { pageCount }

    var pagerLeftInRootPx by remember { mutableFloatStateOf(0f) }
    var pagerWidthPx by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(activeKey, pages.size, jumpVersion) {
        val targetPage = when {
            pendingJumpToEnd -> (pageCount - 1).coerceAtLeast(0)
            pendingCharOffset >= 0 -> pageIndexForBlockAndChar(pages, block, pendingCharOffset).coerceIn(0, pageCount - 1)
            else -> pageIndexForBlockAndChar(pages, block, offset).coerceIn(0, pageCount - 1)
        }
        onConsumeJumpTargets()
        if (pagerState.currentPage != targetPage) {
            pagerState.scrollToPage(targetPage)
        }
    }

    LaunchedEffect(pagerState, activeKey, pages.size) {
        snapshotFlow { pagerState.settledPage }.collect { page ->
            val slice = pages.getOrNull(page)?.firstOrNull() ?: return@collect
            onPageSettled(slice.localBlockIndex, slice.charStart)
            if (page + 1 >= pageCount * 0.8f && nextUrl.isNotBlank()) {
                onTriggerPreload(nextUrl)
            }
        }
    }

    // 分页模式 TTS 自动跟随翻页
    LaunchedEffect(
        ttsActiveForWeb,
        ttsAutoFollow,
        ttsState.webChapterKey,
        ttsState.localBlockIndex,
        ttsState.spokenRawCharCursor,
        ttsState.activeRawCharStart,
        activeKey,
        pageCount
    ) {
        if (!ttsActiveForWeb || !ttsAutoFollow || ttsState.webChapterKey != activeKey) return@LaunchedEffect
        val ttsChar = maxOf(ttsState.activeRawCharStart, ttsState.spokenRawCharCursor).coerceAtLeast(0)
        val targetPage = pageIndexForBlockAndChar(pages, ttsState.localBlockIndex, ttsChar)
        val pageToJump = resolvePaginatedFollowTargetPage(pagerState.currentPage, targetPage, pageCount)
            ?: return@LaunchedEffect
        if (shouldUseImmediatePagerJump(isReaderForeground = true, currentPage = pagerState.currentPage, targetPage = pageToJump)) {
            pagerState.scrollToPage(pageToJump)
        } else {
            pagerState.animateScrollToPage(pageToJump)
        }
    }

    fun handleAction(action: WebPagerTapAction) {
        when (action) {
            WebPagerTapAction.ShowChrome -> onShowChromeChange(true)
            WebPagerTapAction.HideChrome -> onShowChromeChange(false)
            is WebPagerTapAction.GoToPage -> {
                scope.launch {
                    if (animationsEnabled) pagerState.animateScrollToPage(action.page)
                    else pagerState.scrollToPage(action.page)
                }
            }
            is WebPagerTapAction.TurnChapter -> {
                onTurnChapter(if (action.direction > 0) "next" else "prev", action.toEnd)
            }
            is WebPagerTapAction.ShowHint -> onShowHint(action.message)
            WebPagerTapAction.NoOp -> Unit
        }
    }

    fun dispatchTapZone(zone: TapZone) {
        val act = resolveWebPagerTapAction(
            zone = zone,
            chromeVisible = showChrome,
            currentPage = pagerState.currentPage,
            pageCount = pageCount,
            isBusy = busy,
            isReady = ready,
            isChapterComplete = activeChapter.complete,
            canGoPrevStatic = prevUrl.isNotBlank(),
            canGoNextStatic = nextUrl.isNotBlank(),
            hasPrevDynamic = catalogIndex < 0 && activeChapter.button("prev").isNotBlank(),
            hasNextDynamic = catalogIndex < 0 && activeChapter.button("next").isNotBlank(),
            isLastCatalogChapter = catalogIndex >= 0 && catalogIndex == catalog.lastIndex
        )
        handleAction(act)
    }

    DisposableEffect(activeKey, pageCount) {
        onBindVolumeTurnHandler { isDown ->
            dispatchTapZone(if (isDown) TapZone.NEXT else TapZone.PREVIOUS)
        }
        onDispose { onBindVolumeTurnHandler(null) }
    }

    val swipeThresholdPx = with(LocalDensity.current) { 56.dp.toPx() }
    var edgeDragAccumPx by remember(activeKey) { mutableFloatStateOf(0f) }
    val edgeSwipeConnection = remember(
        activeKey, pageCount, busy, ready, activeChapter.complete, prevUrl, nextUrl, catalogIndex, catalog.size
    ) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput) {
                    if ((pagerState.currentPage == 0 && available.x > 0f) ||
                        (pagerState.currentPage == pageCount - 1 && available.x < 0f)
                    ) {
                        edgeDragAccumPx += available.x
                    } else {
                        edgeDragAccumPx = 0f
                    }
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.x != 0f) {
                    edgeDragAccumPx += available.x
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                val dir = when {
                    pagerState.currentPage == 0 && edgeDragAccumPx > swipeThresholdPx -> -1
                    pagerState.currentPage == pageCount - 1 && edgeDragAccumPx < -swipeThresholdPx -> 1
                    else -> 0
                }
                edgeDragAccumPx = 0f
                if (dir != 0) {
                    val act = resolveWebPagerEdgeSwipe(
                        direction = dir,
                        isBusy = busy,
                        isReady = ready,
                        isChapterComplete = activeChapter.complete,
                        canGoPrevStatic = prevUrl.isNotBlank(),
                        canGoNextStatic = nextUrl.isNotBlank(),
                        hasPrevDynamic = catalogIndex < 0 && activeChapter.button("prev").isNotBlank(),
                        hasNextDynamic = catalogIndex < 0 && activeChapter.button("next").isNotBlank(),
                        isLastCatalogChapter = catalogIndex >= 0 && catalogIndex == catalog.lastIndex
                    )
                    handleAction(act)
                }
                return Velocity.Zero
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = 24.dp)
                .onGloballyPositioned { coords ->
                    pagerLeftInRootPx = coords.positionInRoot().x
                    pagerWidthPx = coords.size.width.toFloat()
                }
                .nestedScroll(edgeSwipeConnection)
                .pointerInput(activeKey, pageCount) {
                    detectTapGestures { pos ->
                        dispatchTapZone(resolveWebTapZone(pos.x, size.width.toFloat()))
                    }
                }
        ) { p ->
            val pageSlices = pages.getOrNull(p).orEmpty()
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = settings.horizontalMarginDp.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                if (p == 0) {
                    Text(
                        text = activeChapter.name,
                        style = bodyStyle.copy(
                            fontSize = (settings.fontSize + 4).sp,
                            fontWeight = FontWeight.Bold
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp, bottom = 16.dp)
                    )
                }
                pageSlices.forEach { slice ->
                    WebParagraphText(
                        chapterItem = activeChapter,
                        chapterLines = activeLines,
                        localIdx = slice.localBlockIndex,
                        settings = settings,
                        palette = palette,
                        colors = colors,
                        bodyStyle = bodyStyle,
                        currentRecord = currentRecord,
                        marks = marks,
                        ttsActiveForWeb = ttsActiveForWeb,
                        ttsState = ttsState,
                        slice = slice,
                        onZoneTap = { zone -> dispatchTapZone(zone) },
                        onToggleChromeFallback = { onShowChromeChange(!showChrome) },
                        onLongPressAnnotation = onOpenAnnotation,
                        pagerLeftInRootPx = pagerLeftInRootPx,
                        pagerWidthPx = pagerWidthPx
                    )
                }
            }
        }

        // 底部极简页码指示
        Text(
            text = "${pagerState.currentPage + 1} / $pageCount",
            fontSize = 11.sp,
            color = colors.secondary,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 2.dp)
        )
    }
}
