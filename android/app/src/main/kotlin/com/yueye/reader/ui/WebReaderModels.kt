package com.yueye.reader.ui

import com.yueye.reader.online.SiteChapter
import com.yueye.reader.online.WebChapter
import com.yueye.reader.online.stableLink
import com.yueye.reader.online.webOrigin

internal const val WEB_STREAM_MAX_CHAPTERS = 3

internal fun webChapterKey(ch: WebChapter): String = "${ch.entry.url}#${ch.entry.title}"

internal fun splitWebChapterLines(body: String): List<String> =
    body.lines().filter { it.isNotBlank() }

/**
 * 严格 1/3 三区点击判定：
 * - [0, 1/3) -> PREVIOUS
 * - [1/3, 2/3] -> CENTER
 * - (2/3, 1] -> NEXT
 */
internal fun resolveWebTapZone(tapX: Float, width: Float): TapZone {
    if (width <= 0f) return TapZone.CENTER
    val ratio = tapX / width
    return when {
        ratio < (1f / 3f) -> TapZone.PREVIOUS
        ratio > (2f / 3f) -> TapZone.NEXT
        else -> TapZone.CENTER
    }
}

internal sealed class WebPagerTapAction {
    data object ShowChrome : WebPagerTapAction()
    data object HideChrome : WebPagerTapAction()
    data class GoToPage(val page: Int) : WebPagerTapAction()
    data class TurnChapter(val direction: Int, val toEnd: Boolean) : WebPagerTapAction()
    data class ShowHint(val message: String) : WebPagerTapAction()
    data object NoOp : WebPagerTapAction()
}

internal fun resolveWebPagerTapAction(
    zone: TapZone,
    chromeVisible: Boolean,
    currentPage: Int,
    pageCount: Int,
    isBusy: Boolean,
    isReady: Boolean,
    isChapterComplete: Boolean,
    canGoPrevStatic: Boolean,
    canGoNextStatic: Boolean,
    hasPrevDynamic: Boolean,
    hasNextDynamic: Boolean,
    isLastCatalogChapter: Boolean
): WebPagerTapAction {
    if (chromeVisible) return WebPagerTapAction.HideChrome
    if (zone == TapZone.CENTER) return WebPagerTapAction.ShowChrome

    if (zone == TapZone.PREVIOUS) {
        if (currentPage > 0) {
            return WebPagerTapAction.GoToPage((currentPage - 1).coerceAtLeast(0))
        }
        if (isBusy || !isReady) return WebPagerTapAction.NoOp
        if (!isChapterComplete) return WebPagerTapAction.ShowHint("本章未完整 · 缺页，请先补页")
        return when {
            canGoPrevStatic -> WebPagerTapAction.TurnChapter(direction = -1, toEnd = true)
            hasPrevDynamic -> WebPagerTapAction.ShowHint("动态翻章站请点击底栏「上一章」")
            else -> WebPagerTapAction.ShowHint("已到首章")
        }
    }

    // TapZone.NEXT
    val lastPage = (pageCount - 1).coerceAtLeast(0)
    if (currentPage < lastPage) {
        return WebPagerTapAction.GoToPage((currentPage + 1).coerceAtMost(lastPage))
    }
    if (isBusy || !isReady) return WebPagerTapAction.NoOp
    if (!isChapterComplete) return WebPagerTapAction.ShowHint("本章未完整 · 缺页，请先补页")
    if (isLastCatalogChapter) return WebPagerTapAction.ShowHint("已到末章")
    return when {
        canGoNextStatic -> WebPagerTapAction.TurnChapter(direction = 1, toEnd = false)
        hasNextDynamic -> WebPagerTapAction.ShowHint("动态翻章站请点击底栏「下一章」")
        else -> WebPagerTapAction.ShowHint("已到末章")
    }
}

/**
 * 分页边缘左/右滑跨章边界判定：
 * - direction = -1（章首页右滑）：切回上一章末页（toEnd = true）
 * - direction = +1（章末页左滑）：切入下一章首页（toEnd = false）
 */
internal fun resolveWebPagerEdgeSwipe(
    direction: Int,
    isBusy: Boolean,
    isReady: Boolean,
    isChapterComplete: Boolean,
    canGoPrevStatic: Boolean,
    canGoNextStatic: Boolean,
    hasPrevDynamic: Boolean,
    hasNextDynamic: Boolean,
    isLastCatalogChapter: Boolean
): WebPagerTapAction {
    if (direction == 0 || isBusy || !isReady) return WebPagerTapAction.NoOp
    if (!isChapterComplete) return WebPagerTapAction.ShowHint("本章未完整 · 缺页，请先补页")
    return if (direction < 0) {
        when {
            canGoPrevStatic -> WebPagerTapAction.TurnChapter(direction = -1, toEnd = true)
            hasPrevDynamic -> WebPagerTapAction.ShowHint("动态翻章站请点击底栏「上一章」")
            else -> WebPagerTapAction.ShowHint("已到首章")
        }
    } else {
        if (isLastCatalogChapter) return WebPagerTapAction.ShowHint("已到末章")
        when {
            canGoNextStatic -> WebPagerTapAction.TurnChapter(direction = 1, toEnd = false)
            hasNextDynamic -> WebPagerTapAction.ShowHint("动态翻章站请点击底栏「下一章」")
            else -> WebPagerTapAction.ShowHint("已到末章")
        }
    }
}

/**
 * 网页目录关键词筛选（保留原始目录索引）。
 */
internal fun filterWebCatalogEntries(
    entries: List<SiteChapter>,
    query: String
): List<IndexedValue<SiteChapter>> {
    val clean = query.trim()
    if (clean.isEmpty()) return entries.withIndex().toList()
    return entries.withIndex().filter { it.value.title.contains(clean, ignoreCase = true) }
}

internal data class WebStreamChapter(
    val chapter: WebChapter,
    val lines: List<String>,
    val catalogIndex: Int
) {
    val key: String get() = webChapterKey(chapter)
}

internal sealed class WebStreamTailState {
    data object ReadyForAutoAppend : WebStreamTailState()
    data class LoadingNext(val title: String?) : WebStreamTailState()
    data object DynamicNext : WebStreamTailState()
    data class IncompleteChapter(val hasPageButton: Boolean, val canVerify: Boolean) : WebStreamTailState()
    data class LoadFailed(val reason: String, val canVerify: Boolean) : WebStreamTailState()
    data object EndOfCatalog : WebStreamTailState()
}

internal sealed class WebStreamItem(val key: String) {
    data class ChapterHeader(val chapterKey: String, val chapterTitle: String, val catalogIndex: Int) :
        WebStreamItem("wh-$chapterKey")

    data class Paragraph(val chapterKey: String, val localBlockIndex: Int, val text: String) :
        WebStreamItem("wp-$chapterKey-$localBlockIndex")

    data class ChapterSeparator(val chapterKey: String, val chapterTitle: String) :
        WebStreamItem("ws-$chapterKey")

    data class TailCard(val chapterKey: String, val tailState: WebStreamTailState) :
        WebStreamItem("wt-$chapterKey")
}

internal sealed class WebStreamNextEligibility {
    data class StaticAutoEligible(val nextUrl: String, val expectedRef: SiteChapter?) : WebStreamNextEligibility()
    data object DynamicOnly : WebStreamNextEligibility()
    data object Incomplete : WebStreamNextEligibility()
    data object PendingVerify : WebStreamNextEligibility()
    data object EndOfCatalog : WebStreamNextEligibility()
}

internal fun evaluateWebStreamNextEligibility(
    tail: WebChapter,
    catalog: List<SiteChapter>,
    pendingFrom: Int,
    missingPages: Boolean
): WebStreamNextEligibility {
    if (missingPages || !tail.complete) return WebStreamNextEligibility.Incomplete
    val idx = catalog.indexOf(tail.entry)
    if (idx >= 0 && idx == catalog.lastIndex) return WebStreamNextEligibility.EndOfCatalog
    if (idx < 0 && tail.button("next").isNotBlank()) return WebStreamNextEligibility.DynamicOnly
    val expectedRef = if (idx >= 0) catalog.getOrNull(idx + 1) else null
    val nextUrl = expectedRef?.url ?: tail.next
    if (nextUrl.isBlank()) {
        return if (tail.button("next").isNotBlank()) WebStreamNextEligibility.DynamicOnly
        else WebStreamNextEligibility.EndOfCatalog
    }
    if (idx >= 0 && pendingFrom in 0..(idx + 1)) {
        return WebStreamNextEligibility.PendingVerify
    }
    val tailOrigin = runCatching { webOrigin(tail.url) }.getOrNull()
    val nextOrigin = runCatching { webOrigin(nextUrl) }.getOrNull()
    val stableNext = runCatching { stableLink(nextUrl) }.getOrNull()
    if (tailOrigin == null || nextOrigin != tailOrigin || stableNext != nextUrl || nextUrl == tail.url) {
        return WebStreamNextEligibility.PendingVerify
    }
    return WebStreamNextEligibility.StaticAutoEligible(nextUrl = nextUrl, expectedRef = expectedRef)
}

internal fun itemCountForStreamChapter(ch: WebStreamChapter): Int = 1 + ch.lines.size + 1

internal data class WebWindowAppendResult(
    val window: List<WebStreamChapter>,
    val appended: Boolean,
    val evictedChapter: WebStreamChapter? = null,
    val evictedItemCount: Int = 0
)

internal fun appendChapterToWindow(
    window: List<WebStreamChapter>,
    next: WebStreamChapter,
    maxChapters: Int = WEB_STREAM_MAX_CHAPTERS
): WebWindowAppendResult {
    if (window.any { it.chapter.entry == next.chapter.entry || it.key == next.key }) {
        return WebWindowAppendResult(window = window, appended = false)
    }
    val safeMax = maxChapters.coerceAtLeast(1)
    val mutable = window.toMutableList()
    mutable.add(next)
    var evicted: WebStreamChapter? = null
    var evictedItems = 0
    while (mutable.size > safeMax) {
        val first = mutable.removeAt(0)
        if (evicted == null) evicted = first
        evictedItems += itemCountForStreamChapter(first)
    }
    return WebWindowAppendResult(
        window = mutable.toList(),
        appended = true,
        evictedChapter = evicted,
        evictedItemCount = evictedItems
    )
}

internal fun adjustScrollIndexAfterEviction(
    currentFirstVisibleIndex: Int,
    evictedItemCount: Int,
    newTotalItems: Int
): Int {
    if (newTotalItems <= 0) return 0
    val adjusted = (currentFirstVisibleIndex - evictedItemCount.coerceAtLeast(0)).coerceAtLeast(0)
    return adjusted.coerceAtMost(newTotalItems - 1)
}

internal fun buildWebStreamItems(
    window: List<WebStreamChapter>,
    tailState: WebStreamTailState
): List<WebStreamItem> {
    if (window.isEmpty()) return emptyList()
    val items = ArrayList<WebStreamItem>(window.sumOf { itemCountForStreamChapter(it) } + 1)
    window.forEachIndexed { idx, ch ->
        items += WebStreamItem.ChapterHeader(ch.key, ch.chapter.name, ch.catalogIndex)
        ch.lines.forEachIndexed { lineIdx, line ->
            items += WebStreamItem.Paragraph(ch.key, lineIdx, line)
        }
        items += WebStreamItem.ChapterSeparator(ch.key, ch.chapter.name)
        if (idx == window.lastIndex) {
            items += WebStreamItem.TailCard(ch.key, tailState)
        }
    }
    return items
}

internal data class WebActiveStreamPosition(
    val chapterKey: String,
    val localBlockIndex: Int,
    val pixelOffset: Int
)

internal fun resolveActiveStreamPosition(
    items: List<WebStreamItem>,
    firstVisibleItemIndex: Int,
    firstVisibleOffset: Int
): WebActiveStreamPosition? {
    if (items.isEmpty()) return null
    val idx = firstVisibleItemIndex.coerceIn(0, items.lastIndex)
    return when (val item = items[idx]) {
        is WebStreamItem.ChapterHeader -> WebActiveStreamPosition(item.chapterKey, 0, 0)
        is WebStreamItem.Paragraph -> WebActiveStreamPosition(
            item.chapterKey,
            item.localBlockIndex,
            firstVisibleOffset.coerceAtLeast(0)
        )
        is WebStreamItem.ChapterSeparator -> WebActiveStreamPosition(item.chapterKey, Int.MAX_VALUE, 0)
        is WebStreamItem.TailCard -> WebActiveStreamPosition(item.chapterKey, Int.MAX_VALUE, 0)
    }
}

internal fun itemIndexForStreamChapterBlock(
    items: List<WebStreamItem>,
    chapterKey: String,
    localBlockIndex: Int
): Int {
    if (items.isEmpty()) return 0
    if (localBlockIndex <= 0) {
        val headerIdx = items.indexOfFirst { it is WebStreamItem.ChapterHeader && it.chapterKey == chapterKey }
        if (headerIdx >= 0) return headerIdx
    }
    val paraIdx = items.indexOfFirst {
        it is WebStreamItem.Paragraph && it.chapterKey == chapterKey && it.localBlockIndex == localBlockIndex
    }
    if (paraIdx >= 0) return paraIdx
    return items.indexOfFirst {
        (it is WebStreamItem.ChapterHeader && it.chapterKey == chapterKey) ||
            (it is WebStreamItem.Paragraph && it.chapterKey == chapterKey)
    }.coerceAtLeast(0)
}

internal data class WebReadingPosition(
    val chapterKey: String,
    val blockIndex: Int,
    val charOffset: Int,
    val scrollPixelOffset: Int
)

internal fun convertPaginatedToScrollPosition(
    chapterKey: String,
    currentPageSlices: List<PageSlice>,
    fallbackBlockIndex: Int,
    lineCount: Int
): WebReadingPosition {
    val first = currentPageSlices.firstOrNull()
    val maxIdx = (lineCount - 1).coerceAtLeast(0)
    val safeBlock = (first?.localBlockIndex ?: fallbackBlockIndex).coerceIn(0, maxIdx)
    val safeChar = (first?.charStart ?: 0).coerceAtLeast(0)
    return WebReadingPosition(
        chapterKey = chapterKey,
        blockIndex = safeBlock,
        charOffset = safeChar,
        scrollPixelOffset = 0
    )
}

internal fun convertScrollToPaginatedPosition(
    chapterKey: String,
    firstVisibleBlockIndex: Int,
    lineCount: Int
): WebReadingPosition {
    val maxIdx = (lineCount - 1).coerceAtLeast(0)
    return WebReadingPosition(
        chapterKey = chapterKey,
        blockIndex = firstVisibleBlockIndex.coerceIn(0, maxIdx),
        charOffset = 0,
        scrollPixelOffset = 0
    )
}
