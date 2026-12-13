package com.yueye.reader.tts

/**
 * 连续滚动视口中可见条目的精简几何描述（无 Compose 依赖，便于 JVM 单测）。
 */
data class TtsScrollVisibleItem(
    val itemIndex: Int,
    val topPx: Int,
    val bottomPx: Int
)

/**
 * 判断连续滚动模式下，目标朗读段落（或超长段内的当前朗读句估算区间）是否已落入「安全可视区」
 * （避开顶部边界与底部悬浮播控条区域）。默认底部预留 32% 高度，确保朗读行不会贴底被播控条遮挡。
 */
fun isScrollItemInSafeTtsZone(
    visibleItems: List<TtsScrollVisibleItem>,
    targetItemIndex: Int,
    viewportHeightPx: Int,
    bottomAvoidFraction: Float = 0.32f,
    sentenceIndex: Int = 0,
    sentenceCount: Int = 0
): Boolean {
    if (viewportHeightPx <= 0 || targetItemIndex < 0) return false
    val item = visibleItems.firstOrNull { it.itemIndex == targetItemIndex } ?: return false
    val safeTop = 0
    val safeBottom = (viewportHeightPx * (1f - bottomAvoidFraction.coerceIn(0f, 0.6f))).toInt()
    if (safeBottom <= safeTop) return false
    val itemHeight = (item.bottomPx - item.topPx).coerceAtLeast(0)
    if (itemHeight > safeBottom && sentenceCount > 1) {
        val safeIdx = sentenceIndex.coerceIn(0, sentenceCount - 1)
        val estTop = item.topPx + (itemHeight * (safeIdx.toFloat() / sentenceCount.toFloat())).toInt()
        val estBottom = item.topPx + (itemHeight * ((safeIdx + 1).toFloat() / sentenceCount.toFloat())).toInt()
        return estTop in safeTop until safeBottom && estBottom > safeTop
    }
    val visibleTop = item.topPx.coerceAtLeast(safeTop)
    val visibleBottom = item.bottomPx.coerceAtMost(safeBottom)
    return item.topPx in safeTop until safeBottom && (visibleBottom - visibleTop) > 0
}

/**
 * 计算连续滚动自动跟随时的平滑居中偏上偏移量：
 * - 普通段落：负 scrollOffset 将目标项顶部置于距视口顶部约 28% 处，避开底部播控条遮挡；
 * - 超长单段（高度超过安全视口区且含多句）：按段内句序比例估算朗读行垂直偏移，
 *   避免朗读至段尾时被反复拉回段首。
 */
fun computeTtsScrollCenterOffsetPx(
    viewportHeightPx: Int,
    topAnchorFraction: Float = 0.28f,
    itemHeightPx: Int = 0,
    sentenceIndex: Int = 0,
    sentenceCount: Int = 0
): Int {
    if (viewportHeightPx <= 0) return 0
    val anchorPx = (viewportHeightPx * topAnchorFraction.coerceIn(0.1f, 0.45f)).toInt()
    val safeZoneHeight = (viewportHeightPx * 0.68f).toInt()
    if (itemHeightPx > safeZoneHeight && sentenceCount > 1 && sentenceIndex > 0) {
        val safeIdx = sentenceIndex.coerceIn(0, sentenceCount - 1)
        val estSentenceOffset = (itemHeightPx * (safeIdx.toFloat() / sentenceCount.toFloat())).toInt()
        val maxOffset = (itemHeightPx - anchorPx).coerceAtLeast(0)
        return (estSentenceOffset - anchorPx).coerceAtMost(maxOffset)
    }
    return -anchorPx
}

/**
 * 分页模式自动跟随目标页解析：
 * - 若朗读位置仍停留在当前页（同页换句），返回 null，杜绝无谓的 pagerJumpNonce++ 与页面抖动；
 * - 仅当确实跨页时返回需要跳转的目标页码。
 */
fun resolvePaginatedFollowTargetPage(
    currentPage: Int,
    targetPage: Int,
    pageCount: Int
): Int? {
    if (pageCount <= 0) return null
    val safeTarget = targetPage.coerceIn(0, pageCount - 1)
    return if (safeTarget != currentPage) safeTarget else null
}

/**
 * 判断用户当前浏览位置是否与听书当前朗读位置一致：
 * - 连续滚动模式全书同流展示（顶部首项可能属于上一章尾，而朗读段位于视口中上部），
 *   因此直接以目标朗读项是否处于视口可见为准；
 * - 分页模式按单章渲染，以章节一致且当前页码与朗读目标页码一致为准。
 */
fun isUserViewingTtsPosition(
    readerMode: Boolean,
    currentChapterIndex: Int,
    ttsChapterIndex: Int,
    currentPaginatedPage: Int,
    ttsPaginatedPage: Int,
    isTtsItemVisibleInScroll: Boolean
): Boolean {
    return if (readerMode) {
        isTtsItemVisibleInScroll
    } else {
        currentChapterIndex == ttsChapterIndex && currentPaginatedPage == ttsPaginatedPage
    }
}

/**
 * 用户主动翻页/拖动/切章/搜索跳转后的跟随状态更新判定：
 * - 翻离朗读章/页/可视区时立即返回 false 解锁，此后无论读完多少句都不自动拽回屏幕；
 * - 用户手动翻回到朗读所在位置时返回 true 静默重新衔接跟随。
 */
fun resolveFollowAfterUserNavigation(
    ttsActiveForBook: Boolean,
    isUserAtTtsPosition: Boolean
): Boolean {
    if (!ttsActiveForBook) return true
    return isUserAtTtsPosition
}

/**
 * 暂停态点击底栏「听书」按钮时，判断是否应从当前浏览章/页/段重新起播：
 * - 播放中返回 false（维持点击暂停行为）；
 * - 暂停态且用户已离开原暂停位置（不同章、不同页或不同可视区）返回 true，直接从当前页起播，不拉回旧章。
 */
fun shouldRestartTtsAtCurrentView(
    ttsActiveForBook: Boolean,
    isTtsPlaying: Boolean,
    isUserAtTtsPosition: Boolean
): Boolean {
    if (!ttsActiveForBook || isTtsPlaying) return false
    return !isUserAtTtsPosition
}

/**
 * 听书解锁跟随后双向快捷胶囊（「回到朗读处」/「从本页开听」）显隐判定。
 */
fun shouldShowTtsFollowDetachedBar(
    ttsActiveForBook: Boolean,
    autoFollowEnabled: Boolean,
    showTools: Boolean
): Boolean = ttsActiveForBook && !autoFollowEnabled && !showTools

/**
 * 阅读器打开/重进书籍时的初始定位锚点（无 Compose 依赖，便于 JVM 单测）。
 * - rawCharOffset >= 0 表示需按字偏移精确定位分页切片（用于长段跨页或活跃听书重进）；
 * - fromActiveTts == true 表示当前本书正处于听书活跃态（播放中或暂停中），应直达听书位置，
 *   严禁被陈旧的书籍元数据（如当前章首页 block=0）或异步云端旧进度覆盖。
 */
data class ReaderInitialAnchor(
    val chapterIndex: Int,
    val localBlockIndex: Int,
    val pixelOffset: Int,
    val rawCharOffset: Int,
    val fromActiveTts: Boolean
)

/**
 * 解析阅读器打开/重进书籍时的初始锚点（1.7.3 全链路加固）：
 * 1. 若本书正处于听书活跃态（ttsState.active && ttsState.bookId == bookId），直接锚定到
 *    ttsState.chapterIndex / ttsState.localBlockIndex / maxOf(activeRawCharStart, spokenRawCharCursor)，
 *    首帧直达当前朗读字所在页，彻底消除「听书时重进书籍回到当前章首页」；
 * 2. 若听书非活跃（例如系统回收进程、或停止听书后异步落盘尚未完成便秒点重进），且持久化听书断点
 *    savedTtsBookmark.updatedAt 晚于书籍元数据 savedProgressUpdatedAt，则优先采纳更新鲜的听书断点；
 * 3. 否则按书籍持久化进度（含分页模式超长段 savedCharOffset）恢复，避免超长单段章节重进回章首。
 */
fun resolveReaderInitialAnchor(
    bookId: String,
    chapterCount: Int,
    savedChapterIndex: Int,
    savedBlockIndex: Int,
    savedOffset: Int,
    ttsState: TtsPlaybackState,
    savedCharOffset: Int = 0,
    savedProgressUpdatedAt: Long = 0L,
    savedTtsBookmark: TtsResumePoint? = null
): ReaderInitialAnchor {
    val safeSavedCh = if (chapterCount <= 0) 0 else savedChapterIndex.coerceIn(0, chapterCount - 1)
    if (ttsState.active && ttsState.bookId == bookId && chapterCount > 0) {
        val liveChar = maxOf(ttsState.activeRawCharStart, ttsState.spokenRawCharCursor).coerceAtLeast(0)
        return ReaderInitialAnchor(
            chapterIndex = ttsState.chapterIndex.coerceIn(0, chapterCount - 1),
            localBlockIndex = ttsState.localBlockIndex.coerceAtLeast(0),
            pixelOffset = 0,
            rawCharOffset = liveChar,
            fromActiveTts = true
        )
    }
    if (savedTtsBookmark != null &&
        savedTtsBookmark.bookId == bookId &&
        chapterCount > 0 &&
        savedTtsBookmark.updatedAt > 0L &&
        savedTtsBookmark.updatedAt > savedProgressUpdatedAt
    ) {
        return ReaderInitialAnchor(
            chapterIndex = savedTtsBookmark.chapterIndex.coerceIn(0, chapterCount - 1),
            localBlockIndex = savedTtsBookmark.localBlockIndex.coerceAtLeast(0),
            pixelOffset = 0,
            rawCharOffset = savedTtsBookmark.rawCharOffset.coerceAtLeast(0),
            fromActiveTts = false
        )
    }
    val safeChar = savedCharOffset.coerceAtLeast(0)
    return ReaderInitialAnchor(
        chapterIndex = safeSavedCh,
        localBlockIndex = savedBlockIndex.coerceAtLeast(0),
        pixelOffset = savedOffset.coerceAtLeast(0),
        rawCharOffset = if (safeChar > 0) safeChar else -1,
        fromActiveTts = false
    )
}

/**
 * 分页模式目标页定位的权威策略（1.7.3）：
 * 统一用于 rememberPagerState(initialPage) 与分页恢复 LaunchedEffect（布局前/后双重校验）：
 * - 当本书处于听书活跃态且自动跟随开启、且处于同一章节时，始终以实时 ttsState 的块与字偏移为唯一真相源，
 *   彻底杜绝 pendingTtsCharOffset 被一次性消费后因重排/Insets 微调/后台挂起醒来而跌回章首；
 * - 普通阅读重排时优先使用 pendingCharOffset 或当前页已记录的 currentPageCharStart，避免超长段重排回段首。
 */
fun resolvePaginatedRestoreTargetPage(
    pageCount: Int,
    pagerJumpToEnd: Boolean,
    ttsActiveForBook: Boolean,
    ttsAutoFollowEnabled: Boolean,
    currentChapterIndex: Int,
    ttsChapterIndex: Int,
    ttsLocalBlockIndex: Int,
    ttsCharOffset: Int,
    currentBlock: Int,
    pendingCharOffset: Int,
    currentPageCharStart: Int,
    findPageByBlockAndChar: (localBlock: Int, charOffset: Int) -> Int,
    findPageByBlock: (localBlock: Int) -> Int
): Int {
    if (pageCount <= 0) return 0
    val lastIdx = pageCount - 1
    if (pagerJumpToEnd) return lastIdx
    if (ttsActiveForBook && ttsAutoFollowEnabled && currentChapterIndex == ttsChapterIndex) {
        return findPageByBlockAndChar(ttsLocalBlockIndex.coerceAtLeast(0), ttsCharOffset.coerceAtLeast(0))
            .coerceIn(0, lastIdx)
    }
    if (pendingCharOffset >= 0) {
        return findPageByBlockAndChar(currentBlock.coerceAtLeast(0), pendingCharOffset)
            .coerceIn(0, lastIdx)
    }
    if (currentPageCharStart > 0) {
        return findPageByBlockAndChar(currentBlock.coerceAtLeast(0), currentPageCharStart)
            .coerceIn(0, lastIdx)
    }
    return findPageByBlock(currentBlock.coerceAtLeast(0)).coerceIn(0, lastIdx)
}

/**
 * 分页模式听书自动跟随是否应使用无动画瞬跳（scrollToPage）：
 * - 应用处于后台时无渲染帧时钟，使用 animateScrollToPage 会挂起并引发并发取消污染跟随状态，必须直接 scrollToPage；
 * - 跨越超过 1 页（例如后台推进多页后切回前台）也直接瞬跳，避免慢速多页滚动或闪回章首。
 */
fun shouldUseImmediatePagerJump(
    isReaderForeground: Boolean,
    currentPage: Int,
    targetPage: Int
): Boolean = !isReaderForeground || kotlin.math.abs(targetPage - currentPage) > 1

/**
 * 连续滚动模式下，听书首段（localBlockIndex == 0）若已朗读至后续句或段内字偏移 > 0，
 * 应直接定位正文块（而非章首标题 Header），避免超长单段章重进时落回章首标题上方。
 */
fun shouldAnchorContinuousScrollToBlockItem(
    anchorToActiveTts: Boolean,
    localBlockIndex: Int,
    sentenceIndex: Int,
    rawCharOffset: Int
): Boolean = anchorToActiveTts && (localBlockIndex > 0 || sentenceIndex > 0 || rawCharOffset > 0)

/**
 * 格式化当前段内句序微标：
 * - 展开态（compact = false）：如「第 3/8 句」
 * - 收起态（compact = true）：如「3/8」
 * - sentenceCount <= 0 时返回空串。
 */
fun formatTtsSentenceProgress(
    sentenceIndex: Int,
    sentenceCount: Int,
    compact: Boolean = false
): String {
    if (sentenceCount <= 0) return ""
    val current = (sentenceIndex + 1).coerceIn(1, sentenceCount)
    return if (compact) "$current/$sentenceCount" else "第 $current/$sentenceCount 句"
}
