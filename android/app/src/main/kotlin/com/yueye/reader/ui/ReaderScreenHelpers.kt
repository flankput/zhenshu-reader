package com.yueye.reader.ui

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.view.WindowInsetsCompat
import com.yueye.reader.core.Block
import com.yueye.reader.core.BlockKind
import com.yueye.reader.core.BookParser
import com.yueye.reader.core.Chapter
import com.yueye.reader.data.Book
import com.yueye.reader.tts.TTS_MAX_RATE
import com.yueye.reader.tts.TTS_MIN_RATE
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.ceil

// Bounded, JVM-testable helpers shared by display, save and restore.
internal fun readerImageDecodeSize(): Pair<Int, Int> = 900 to 1350

internal fun readerBlockKey(chapter: Int, block: Int): String = "$chapter:$block"

internal fun safeReaderChapterIndex(index: Int, count: Int): Int =
    if (count <= 0) 0 else index.coerceIn(0, count - 1)

/** Every catalog selection dismisses the catalog, even when it targets the current chapter. */
internal fun readerChapterSelection(current: Int, selected: Int, count: Int, dismiss: () -> Unit): Int {
    dismiss()
    val target = safeReaderChapterIndex(selected, count)
    return if (target == current) current else target
}

/** scroll is a zero-based block index; one past the final block selects the footer. */
internal fun readerRestoreItem(saved: Int, blockCount: Int, headerCount: Int): Int =
    headerCount + saved.coerceIn(0, blockCount.coerceAtLeast(0))

/** Pager page 0 is the chapter title; body blocks occupy pages 1..N, then the footer. */
internal fun readerRestorePagerPage(savedBlock: Int, blockCount: Int): Int =
    if (blockCount <= 0) 0 else savedBlock.coerceIn(0, blockCount - 1) + 1

internal fun readerShouldWriteProgress(revision: Long, writtenRevision: Long): Boolean = revision >= writtenRevision

/** An exit write must finish even if the reader is cancelled while the user leaves. */
internal suspend fun <T> readerPersistUninterruptibly(save: suspend () -> T): T =
    withContext(NonCancellable) { save() }

internal suspend fun readerLeaveAfterSave(save: suspend () -> Boolean, onLeave: () -> Unit): Boolean {
    return try {
        if (!save()) return false
        onLeave()
        true
    } catch (failure: CancellationException) {
        throw failure
    } catch (_: Exception) {
        false
    }
}

internal fun readerProgressPercent(chapter: Int, chapterCount: Int, block: Int, blockCount: Int): Float =
    if (chapterCount <= 0) 0f else ((chapter + block.toFloat() / blockCount.coerceAtLeast(1)) / chapterCount).coerceIn(0f, 1f)

internal fun readerWeightedProgressPercent(
    chapters: List<Chapter>,
    chapterIndex: Int,
    chapterBlocks: List<Block>,
    localBlockIndex: Int,
    equalChapterWeights: Boolean = false
): Float {
    if (chapters.isEmpty()) return 0f
    val safeCh = chapterIndex.coerceIn(0, chapters.lastIndex)
    // 无法提前知道未保存章节的字数，在线书用等权章进度，避免下载新章导致进度倒退。
    if (equalChapterWeights) return readerProgressPercent(safeCh, chapters.size, localBlockIndex, chapterBlocks.size)
    val totalSpan = chapters.sumOf { (it.end - it.start).coerceAtLeast(1L) }.coerceAtLeast(1L)
    var completedSpan = 0L
    for (i in 0 until safeCh) {
        completedSpan += (chapters[i].end - chapters[i].start).coerceAtLeast(1L)
    }
    val currentSpan = (chapters[safeCh].end - chapters[safeCh].start).coerceAtLeast(1L)
    val inChapterSpan = if (chapterBlocks.isEmpty()) {
        0L
    } else if (localBlockIndex >= chapterBlocks.size) {
        currentSpan
    } else {
        val safeBlk = localBlockIndex.coerceIn(0, chapterBlocks.lastIndex)
        (chapterBlocks[safeBlk].start - chapters[safeCh].start).coerceIn(0L, currentSpan)
    }
    return ((completedSpan + inChapterSpan).toFloat() / totalSpan.toFloat()).coerceIn(0f, 1f)
}

internal fun readerProgressBlock(saved: Int, blockCount: Int): Int =
    if (blockCount <= 0) 0 else saved.coerceIn(0, blockCount - 1)

/** Pager can report page -1 before its first layout; only body pages own blocks. */
internal fun readerPagerBlockAt(page: Int, blockCount: Int): Int? =
    if (page < 1 || page > blockCount) null else page - 1

/** Resolve an anchor to a chapter-local block position; Block.index is book-global. */
internal suspend fun readerAnchorBlock(savedBlock: Int, blocks: List<Block>, anchor: String, readText: suspend (Block) -> String): Int {
    var target = readerProgressBlock(savedBlock, blocks.size)
    val savedAnchor = anchor.trim()
    if (savedAnchor.isNotBlank() && !runCatching { blocks.getOrNull(target)?.let { readText(it) }?.trim().orEmpty().startsWith(savedAnchor) }.getOrDefault(false)) {
        blocks.withIndex().firstOrNull { (_, block) ->
            runCatching { readText(block).trim().startsWith(savedAnchor) }.getOrDefault(false)
        }?.let { target = it.index }
    }
    return target
}

internal data class ReaderPositionTarget(val bookId: String, val chapter: Int, val scrollMode: Boolean)

internal fun readerPositionSynchronized(actual: ReaderPositionTarget?, expected: ReaderPositionTarget, restored: Boolean): Boolean =
    restored && actual == expected

internal fun readerSaveTargetCurrent(captured: ReaderPositionTarget, latest: ReaderPositionTarget, synchronized: Boolean): Boolean =
    synchronized && captured == latest

internal data class ReaderBlockPosition(val block: Int, val offset: Int)

/** Ignore stale list/pager events until the requested chapter and mode are laid out. */
internal fun readerListPosition(synchronized: Boolean, first: Int, offset: Int, headerCount: Int, blockCount: Int): ReaderBlockPosition? {
    if (!synchronized) return null
    val block = first - headerCount
    return ReaderBlockPosition(
        readerProgressBlock(block, blockCount),
        if (block in 0 until blockCount) offset else 0
    )
}

internal fun readerPagerPosition(synchronized: Boolean, page: Int, blockCount: Int): ReaderBlockPosition? {
    if (!synchronized) return null
    val block = readerPagerBlockAt(page, blockCount)?.takeIf { it in 0 until blockCount } ?: return null
    return ReaderBlockPosition(block, 0)
}

internal const val READER_BLOCK_READ_ERROR = "⚠ 正文读取失败，可跳过本章或重新打开书籍"

internal fun readerBlockTextOrEmpty(source: File, block: Block): String = runCatching {
    BookParser.readBlock(source, block)
}.getOrDefault("")

/**
 * 判断沉浸式阅读器是否应隐藏系统状态栏与导航栏。
 * 综合考虑目录抽屉当前态、目标态与点击瞬间的 pending 状态，彻底消除“先藏后显”闪烁。
 */
internal fun shouldHideReaderSystemBars(
    immersiveMode: Boolean,
    showTools: Boolean,
    drawerCurrentOpen: Boolean,
    drawerTargetOpen: Boolean,
    pendingDrawerOpen: Boolean,
    showSettings: Boolean,
    showAppearanceSheet: Boolean,
    hasFullImage: Boolean,
    showSearchSheet: Boolean = false,
    showAnnotationSheet: Boolean = false,
    showTtsSheet: Boolean = false,
    showChapterOrderEditor: Boolean = false
): Boolean = immersiveMode &&
    !showTools &&
    !drawerCurrentOpen &&
    !drawerTargetOpen &&
    !pendingDrawerOpen &&
    !showSettings &&
    !showAppearanceSheet &&
    !hasFullImage &&
    !showSearchSheet &&
    !showAnnotationSheet &&
    !showTtsSheet &&
    !showChapterOrderEditor

@Immutable
internal data class StableReaderSafeInsets(
    val top: Dp,
    val bottom: Dp,
    val start: Dp,
    val end: Dp
)

/**
 * 解析单侧稳定安全区像素：
 * - displayCutout 硬件几何不随系统栏显隐坍塌，始终参与取大值；
 * - ignoringVisibility 系统栏读数非零时即时采纳（支持 3 键导航↔手势导航切换与旋屏更新），
 *   仅在 ROM 异常将 ignoringVisibility 归零时回退到本方向锁存值，避免 0px 跳动。
 */
internal fun resolveStableEdgeInsetPx(cutoutPx: Int, barRawPx: Int, latchedBarPx: Int): Int {
    val stableBarPx = if (barRawPx > 0) barRawPx else latchedBarPx.coerceAtLeast(0)
    return maxOf(cutoutPx.coerceAtLeast(0), stableBarPx)
}

private class ReaderBarInsetLatch(
    var top: Int,
    var bottom: Int,
    var start: Int,
    var end: Int
)

/**
 * 稳定纸面安全区 Insets（四边全覆盖，兼容横竖屏挖孔与三键/手势导航）：
 * 基于 ignoringVisibility + displayCutout，并按屏幕方向与物理旋转角锁存非零系统栏高度作为 ROM 兜底，
 * 确保系统栏显隐切换时正文、顶栏、底栏与目录抽屉 0px 位移且不触发误重分页，同时避免组合期写入快照状态。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun rememberStableReaderSafeInsets(): StableReaderSafeInsets {
    val density = LocalDensity.current
    val view = LocalView.current
    val layoutDirection = LocalLayoutDirection.current
    val orientation = LocalConfiguration.current.orientation
    val displayRotation = view.display?.rotation ?: -1
    val isRtl = layoutDirection == LayoutDirection.Rtl

    val latch = remember(orientation, displayRotation, layoutDirection, view) {
        val root = view.rootWindowInsets?.let { WindowInsetsCompat.toWindowInsetsCompat(it, view) }
        val status = root?.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.statusBars())
        val nav = root?.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars())
        ReaderBarInsetLatch(
            top = status?.top ?: 0,
            bottom = nav?.bottom ?: 0,
            start = (if (isRtl) nav?.right else nav?.left) ?: 0,
            end = (if (isRtl) nav?.left else nav?.right) ?: 0
        )
    }

    val statusTopRaw = WindowInsets.statusBarsIgnoringVisibility.getTop(density)
    val navBottomRaw = WindowInsets.navigationBarsIgnoringVisibility.getBottom(density)
    val navLeftRaw = WindowInsets.navigationBarsIgnoringVisibility.getLeft(density, layoutDirection)
    val navRightRaw = WindowInsets.navigationBarsIgnoringVisibility.getRight(density, layoutDirection)

    val cutout = WindowInsets.displayCutout
    val cutoutTop = cutout.getTop(density)
    val cutoutBottom = cutout.getBottom(density)
    val cutoutLeft = cutout.getLeft(density, layoutDirection)
    val cutoutRight = cutout.getRight(density, layoutDirection)

    val navStartRaw = if (isRtl) navRightRaw else navLeftRaw
    val navEndRaw = if (isRtl) navLeftRaw else navRightRaw
    val cutoutStart = if (isRtl) cutoutRight else cutoutLeft
    val cutoutEnd = if (isRtl) cutoutLeft else cutoutRight

    if (statusTopRaw > 0) latch.top = statusTopRaw
    if (navBottomRaw > 0) latch.bottom = navBottomRaw
    if (navStartRaw > 0) latch.start = navStartRaw
    if (navEndRaw > 0) latch.end = navEndRaw

    val topPx = resolveStableEdgeInsetPx(cutoutTop, statusTopRaw, latch.top)
    val bottomPx = resolveStableEdgeInsetPx(cutoutBottom, navBottomRaw, latch.bottom)
    val startPx = resolveStableEdgeInsetPx(cutoutStart, navStartRaw, latch.start)
    val endPx = resolveStableEdgeInsetPx(cutoutEnd, navEndRaw, latch.end)

    return with(density) {
        StableReaderSafeInsets(
            top = topPx.toDp(),
            bottom = bottomPx.toDp(),
            start = startPx.toDp(),
            end = endPx.toDp()
        )
    }
}

internal fun canUseInitialBookFastPath(book: Book?, bookId: String): Boolean {
    if (book == null || book.id != bookId) return false
    val needsMigration = book.parserVersion < BookParser.INDEX_VERSION &&
        book.format in setOf("TXT", "MARKDOWN", "PDF")
    return !needsMigration
}

/**
 * 音量键翻页拦截判定：
 * 听书播放中自动让位给系统媒体音量调节，暂停或退出听书后恢复音量键翻页。
 */
internal fun canReaderHandleVolumeKey(
    volumeKeyPaging: Boolean,
    drawerOpen: Boolean,
    showSettings: Boolean,
    showAppearanceSheet: Boolean,
    showSearchSheet: Boolean,
    hasSelectedBlock: Boolean,
    showTtsOptionsSheet: Boolean,
    hasFullImage: Boolean,
    isTtsPlaying: Boolean,
    showChapterOrderEditor: Boolean = false
): Boolean = volumeKeyPaging &&
    !drawerOpen &&
    !showSettings &&
    !showAppearanceSheet &&
    !showSearchSheet &&
    !hasSelectedBlock &&
    !showTtsOptionsSheet &&
    !hasFullImage &&
    !isTtsPlaying &&
    !showChapterOrderEditor

/** 构建当前章节各块字符数前缀和，供翻页时 O(1) 计算本章剩余字数。 */
internal fun buildChapterCharPrefixSums(blocks: List<Block>): IntArray {
    val prefix = IntArray(blocks.size + 1)
    for (i in blocks.indices) {
        val b = blocks[i]
        val chars = if (b.kind == BlockKind.IMAGE || b.kind == BlockKind.RULE) {
            0
        } else {
            (b.end - b.start).toInt().coerceAtLeast(0)
        }
        prefix[i + 1] = prefix[i] + chars
    }
    return prefix
}

internal fun computeChapterRemainingChars(
    prefixSums: IntArray,
    localBlockIndex: Int,
    charOffsetInBlock: Int = 0
): Int {
    if (prefixSums.size <= 1) return 0
    val total = prefixSums[prefixSums.lastIndex]
    val safeBlk = localBlockIndex.coerceIn(0, prefixSums.lastIndex - 1)
    val blockLen = (prefixSums[safeBlk + 1] - prefixSums[safeBlk]).coerceAtLeast(0)
    val consumed = prefixSums[safeBlk] + charOffsetInBlock.coerceIn(0, blockLen)
    return (total - consumed).coerceAtLeast(0)
}

/**
 * 估算本章剩余预计时长（分钟）：
 * - 阅读态按 350 字/分；
 * - 听书态按 230 * speechRate 字/分。
 */
internal fun estimateChapterRemainingMinutes(
    remainingChars: Int,
    isTtsActive: Boolean,
    speechRate: Float
): Int {
    if (remainingChars <= 0) return 0
    val safeRate = speechRate.coerceIn(TTS_MIN_RATE, TTS_MAX_RATE)
    val charsPerMinute = if (isTtsActive) 230.0 * safeRate else 350.0
    return ceil(remainingChars.toDouble() / charsPerMinute).toInt().coerceAtLeast(1)
}

internal fun formatChapterRemainingEstimate(minutes: Int): String =
    if (minutes <= 0) "约 1 分钟" else "约 $minutes 分钟"

private fun resolveRenderedHighlightSpan(
    base: AnnotatedString,
    rawFullText: String,
    rawDisplayText: String,
    sliceStart: Int,
    rawRange: IntRange,
    boundsStart: Int = 0,
    boundsEnd: Int = base.length
): Pair<Int, Int>? {
    if (rawRange.isEmpty() || base.isEmpty() || rawDisplayText.isEmpty()) return null
    val sliceEnd = sliceStart + rawDisplayText.length
    val overlapStart = maxOf(rawRange.first, sliceStart)
    val overlapEnd = minOf(rawRange.last + 1, sliceEnd)
    if (overlapEnd <= overlapStart) return null

    val safeBoundsStart = boundsStart.coerceIn(0, base.length)
    val safeBoundsEnd = boundsEnd.coerceIn(safeBoundsStart, base.length)
    if (safeBoundsEnd <= safeBoundsStart) return null

    val renderedStart: Int
    val renderedEnd: Int
    if (base.text.length == rawDisplayText.length) {
        renderedStart = (overlapStart - sliceStart).coerceIn(safeBoundsStart, safeBoundsEnd)
        renderedEnd = (overlapEnd - sliceStart).coerceIn(renderedStart, safeBoundsEnd)
    } else {
        val rawS = overlapStart.coerceIn(0, rawFullText.length)
        val rawE = overlapEnd.coerceIn(rawS, rawFullText.length)
        val rawSnippet = rawFullText.substring(rawS, rawE)
        val parsed = MarkdownInlineParser.parse(
            MarkdownInlineParser.stripListPrefix(MarkdownInlineParser.stripQuotePrefix(rawSnippet)),
            Color.Unspecified,
            Color.Unspecified
        ).text.trim()
        val approxIdx = (((overlapStart - sliceStart).toFloat() / rawDisplayText.length.coerceAtLeast(1)) * base.length)
            .toInt()
            .coerceIn(safeBoundsStart, (safeBoundsEnd - 1).coerceAtLeast(safeBoundsStart))
        val searchRegion = base.text.substring(safeBoundsStart, safeBoundsEnd)
        val localApprox = (approxIdx - safeBoundsStart - 12).coerceAtLeast(0)
        fun locateInRegion(candidate: String): Int {
            if (candidate.isEmpty()) return -1
            return searchRegion.indexOf(candidate, startIndex = localApprox)
                .takeIf { it >= 0 }
                ?: searchRegion.indexOf(candidate)
        }
        var matchedText = parsed
        var relFound = locateInRegion(matchedText)
        if (relFound < 0) {
            // 切片起点落在行内 Markdown（如 **粗体** / *斜体* / [链接](url)）中间时，剥离残余半开标记再精准定位
            val stripped = parsed
                .replace(Regex("""\]\([^)]*\)"""), "")
                .replace(Regex("""\*{1,3}|~~|`"""), "")
                .trim()
            if (stripped.isNotEmpty()) {
                matchedText = stripped
                relFound = locateInRegion(matchedText)
            }
        }
        if (relFound >= 0) {
            renderedStart = safeBoundsStart + relFound
            renderedEnd = (renderedStart + matchedText.length).coerceAtMost(safeBoundsEnd)
        } else if (safeBoundsStart > 0 || safeBoundsEnd < base.length) {
            val totalRatioStart = ((overlapStart - sliceStart).toFloat() / rawDisplayText.length.coerceAtLeast(1)).coerceIn(0f, 1f)
            val totalRatioEnd = ((overlapEnd - sliceStart).toFloat() / rawDisplayText.length.coerceAtLeast(1)).coerceIn(totalRatioStart, 1f)
            val fallbackStart = (base.length * totalRatioStart).toInt().coerceIn(safeBoundsStart, safeBoundsEnd)
            val fallbackEnd = (base.length * totalRatioEnd).toInt().coerceIn(fallbackStart, safeBoundsEnd)
            if (fallbackEnd <= fallbackStart) return null
            renderedStart = fallbackStart
            renderedEnd = fallbackEnd
        } else {
            return null
        }
    }
    return if (renderedEnd > renderedStart) renderedStart to renderedEnd else null
}

/**
 * 将原文朗读区间安全叠加到渲染用 AnnotatedString，兼容分页切片与 Markdown 剥离：
 * - 单层兼容模式（ttsRemainingRange == null）：整句叠加 highlightColor；
 * - 1.7.1 双层轻高亮模式（ttsRemainingRange != null）：
 *   已读前半句叠加浅底色（highlightColor，推荐 alpha = 0.12f），
 *   未读/待续播后半句叠加清晰底色（remainingHighlightColor，推荐 alpha = 0.26f），
 *   纯 SpanStyle(background) 零回流。
 */
internal fun applyTtsSentenceHighlight(
    base: AnnotatedString,
    rawFullText: String,
    rawDisplayText: String,
    sliceStart: Int,
    ttsHighlightRange: IntRange?,
    highlightColor: Color,
    ttsRemainingRange: IntRange? = null,
    remainingHighlightColor: Color = highlightColor
): AnnotatedString {
    if (ttsHighlightRange == null || ttsHighlightRange.isEmpty() || base.isEmpty() || rawDisplayText.isEmpty()) {
        return base
    }
    val (sentStart, sentEnd) = resolveRenderedHighlightSpan(
        base = base,
        rawFullText = rawFullText,
        rawDisplayText = rawDisplayText,
        sliceStart = sliceStart,
        rawRange = ttsHighlightRange
    ) ?: return base

    if (ttsRemainingRange == null) {
        return buildAnnotatedString {
            append(base)
            addStyle(
                style = SpanStyle(background = highlightColor),
                start = sentStart,
                end = sentEnd
            )
        }
    }

    val remainingSpan = if (ttsRemainingRange.isEmpty()) {
        null
    } else if (ttsRemainingRange.first <= ttsHighlightRange.first) {
        sentStart to sentEnd
    } else {
        resolveRenderedHighlightSpan(
            base = base,
            rawFullText = rawFullText,
            rawDisplayText = rawDisplayText,
            sliceStart = sliceStart,
            rawRange = ttsRemainingRange,
            boundsStart = sentStart,
            boundsEnd = sentEnd
        )
    }

    return buildAnnotatedString {
        append(base)
        if (remainingSpan == null) {
            addStyle(
                style = SpanStyle(background = highlightColor),
                start = sentStart,
                end = sentEnd
            )
        } else {
            val remStart = remainingSpan.first.coerceIn(sentStart, sentEnd)
            val remEnd = remainingSpan.second.coerceIn(remStart, sentEnd)
            if (remStart > sentStart) {
                addStyle(
                    style = SpanStyle(background = highlightColor),
                    start = sentStart,
                    end = remStart
                )
            }
            if (remEnd > remStart) {
                addStyle(
                    style = SpanStyle(background = remainingHighlightColor),
                    start = remStart,
                    end = remEnd
                )
            }
            if (sentEnd > remEnd) {
                addStyle(
                    style = SpanStyle(background = highlightColor),
                    start = remEnd,
                    end = sentEnd
                )
            }
        }
    }
}
