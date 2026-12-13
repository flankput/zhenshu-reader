package com.yueye.reader.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Build
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.yueye.reader.LocalVolumeKeyDispatcher
import com.yueye.reader.core.Block
import com.yueye.reader.core.BlockKind
import com.yueye.reader.core.BookParser
import com.yueye.reader.core.BookSearchEngine
import com.yueye.reader.core.BookSearchResult
import com.yueye.reader.data.AnnotationRepository
import com.yueye.reader.data.Book
import com.yueye.reader.data.BookAnnotations
import com.yueye.reader.data.BookRepository
import com.yueye.reader.data.HighlightColor
import com.yueye.reader.data.HighlightEntry
import com.yueye.reader.data.ReadingStatsRepository
import com.yueye.reader.data.shouldAccumulateForegroundReading
import com.yueye.reader.sync.SyncCoordinator
import com.yueye.reader.tts.ReaderTtsManager
import com.yueye.reader.tts.TTS_MAX_PITCH
import com.yueye.reader.tts.TTS_MAX_RATE
import com.yueye.reader.tts.TTS_MIN_PITCH
import com.yueye.reader.tts.TTS_MIN_RATE
import com.yueye.reader.tts.TtsPlaybackState
import com.yueye.reader.tts.TtsScrollVisibleItem
import com.yueye.reader.tts.TtsSleepOption
import com.yueye.reader.tts.clampTtsPitch
import com.yueye.reader.tts.clampTtsSpeechRate
import com.yueye.reader.tts.computeTtsScrollCenterOffsetPx
import com.yueye.reader.tts.formatSleepCountdown
import com.yueye.reader.tts.formatTtsSentenceProgress
import com.yueye.reader.tts.isScrollItemInSafeTtsZone
import com.yueye.reader.tts.isUserViewingTtsPosition
import com.yueye.reader.tts.remainingSleepMillis
import com.yueye.reader.tts.resolveFollowAfterUserNavigation
import com.yueye.reader.tts.resolvePaginatedFollowTargetPage
import com.yueye.reader.tts.resolvePaginatedRestoreTargetPage
import com.yueye.reader.tts.resolveReaderInitialAnchor
import com.yueye.reader.tts.resolveTtsStartPosition
import com.yueye.reader.tts.shouldAnchorContinuousScrollToBlockItem
import com.yueye.reader.tts.shouldRestartTtsAtCurrentView
import com.yueye.reader.tts.shouldShowTtsFollowDetachedBar
import com.yueye.reader.tts.shouldUseImmediatePagerJump
import com.yueye.reader.tts.stripMarkdownForSpeech
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.ceil
import kotlin.math.roundToInt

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
    chapters: List<com.yueye.reader.core.Chapter>,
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
    com.yueye.reader.core.BookParser.readBlock(source, block)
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

// 分开编译状态、进度和界面，避免 R8 在超大 Compose 方法中生成 ART 无法验证的寄存器。
@Composable
private fun ReaderSection(content: @Composable () -> Unit) = content()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    bookId: String,
    repo: BookRepository,
    settings: ReaderSettings,
    sync: SyncCoordinator? = null,
    readerMode: Boolean,
    onModeChange: (Boolean) -> Unit,
    onBack: () -> Unit,
    onDeleted: () -> Unit,
    onOpenWeb: (String) -> Unit,
    initialBook: Book? = null,
    isOpeningTransition: Boolean = false,
    isClosingTransition: Boolean = false,
    pendingExitSaveJob: Job? = null,
    onRegisterExitSaveJob: ((Job) -> Unit)? = null,
    onBookModified: () -> Unit = {}
) {
    val context = LocalContext.current
    val initialMatched = initialBook?.takeIf { it.online == null && canUseInitialBookFastPath(it, bookId) }
    var loadState by remember(bookId) {
        mutableStateOf(
            if (initialMatched != null) Pair(false, initialMatched) else Pair(true, null)
        )
    }
    LaunchedEffect(bookId) {
        if (loadState.second == null) {
            runCatching { pendingExitSaveJob?.join() }
            runCatching { ReaderTtsManager.pendingPersistJob?.join() }
            loadState = Pair(false, runCatching { repo.book(bookId) }.getOrNull())
        }
    }
    val loaded = loadState.second
    if (!loadState.first && loaded == null) {
        BackHandler { onBack() }
        val fallbackBg = settings.palette(forReader = true).background
        Box(Modifier.fillMaxSize().background(fallbackBg), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                Text("书籍不存在或已删除", fontSize = 18.sp)
                Button(onClick = onBack, modifier = Modifier.padding(top = 16.dp)) { Text("返回书库") }
            }
        }
        return
    }
    if (loaded == null) {
        BackHandler { onBack() }
        val fallbackBg = settings.palette(forReader = true).background
        Box(Modifier.fillMaxSize().background(fallbackBg), contentAlignment = Alignment.Center) { Text("正在打开书籍…") }
        return
    }
    if (loaded.chapters.isEmpty()) {
        BackHandler { onBack() }
        val fallbackBg = settings.palette(forReader = true).background
        Box(Modifier.fillMaxSize().background(fallbackBg), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                Text("书籍没有可阅读章节", fontSize = 18.sp)
                Button(onClick = onBack, modifier = Modifier.padding(top = 16.dp)) { Text("返回书库") }
            }
        }
        return
    }

    val scope = rememberCoroutineScope()
    val palette = settings.palette(forReader = true)
    val colors = remember(palette) { palette.toReaderColors() }
    val bodyStyle = settings.bodyStyle()
    val btnStyle = settings.buttonStyle
    val safeInsets = rememberStableReaderSafeInsets()
    var bookContentRevision by remember(bookId) { mutableIntStateOf(0) }
    val initialAnchor = remember(bookId) {
        resolveReaderInitialAnchor(
            bookId = loaded.id,
            chapterCount = loaded.chapters.size,
            savedChapterIndex = loaded.chapterIndex,
            savedBlockIndex = loaded.scroll,
            savedOffset = loaded.offset,
            ttsState = ReaderTtsManager.state.value,
            savedCharOffset = loaded.charOffset,
            savedProgressUpdatedAt = loaded.progressUpdatedAt,
            savedTtsBookmark = ReaderTtsManager.loadBookmark(context, loaded.id)
        )
    }
    var selectedSaved by remember(bookId) { mutableStateOf<Int?>(null) }
    var chapterIndex by remember(bookId) { mutableIntStateOf(initialAnchor.chapterIndex) }
    if (!loaded.readyForReader(chapterIndex)) {
        ReaderRestoreGate(
            loaded, chapterIndex, colors, onOpenWeb,
            onReady = { loadState = false to it },
            onSelectSaved = { selectedSaved = it; chapterIndex = it },
            onBack = onBack
        )
        return
    }
    val failedChapters = remember(bookId) { mutableStateMapOf<Int, String>() }
    var chapterJump by remember(bookId) { mutableStateOf<ChapterJump?>(null) }
    var prefetching by remember(bookId) { mutableStateOf<Int?>(null) }
    val currentBook by rememberUpdatedState(loaded)
    // 前一章补齐会修改全书块下标。缓存依赖稳定的章内偏移，文件路径则读取最新快照。

    val blockCache = remember(loaded.id, bookContentRevision) {
        BlockTextCache(source = { currentBook.source(it) })
    }
    DisposableEffect(blockCache) {
        onDispose { blockCache.clear() }
    }
    val streamIndex = rememberReaderStreamIndex(loaded, chapterIndex, readerMode, bookContentRevision)

    var currentBlock by remember(bookId) { mutableIntStateOf(initialAnchor.localBlockIndex) }
    var currentOffset by remember(bookId) { mutableIntStateOf(initialAnchor.pixelOffset) }
    var restored by remember(bookId) { mutableStateOf(false) }
    var scrollSyncNonce by remember(bookId) { mutableIntStateOf(0) }
    var scrollReady by remember(bookId, readerMode, scrollSyncNonce) { mutableStateOf(false) }
    var pagerJumpToEnd by remember(bookId) { mutableStateOf(false) }

    val listState = rememberLazyListState()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    var pendingDrawerOpen by remember { mutableStateOf(false) }
    var showTools by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showQuickThemeStrip by remember { mutableStateOf(false) }
    var showAppearanceSheet by remember { mutableStateOf(false) }
    var showSearchSheet by remember { mutableStateOf(false) }
    var showTtsOptionsSheet by remember { mutableStateOf(false) }
    var showChapterOrderEditor by remember { mutableStateOf(false) }
    var ttsBarExpanded by remember { mutableStateOf(true) }
    var selectedBlockTarget by remember { mutableStateOf<SelectedBlockTarget?>(null) }
    var pulsedLocation by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var pagerJumpNonce by remember(bookId) { mutableIntStateOf(0) }
    var lastLightTheme by remember { mutableStateOf(ThemeMode.DAY) }
    var lastDarkTheme by remember { mutableStateOf(ThemeMode.NIGHT) }
    var fullImageIndex by remember { mutableStateOf<Int?>(null) }
    var scrollViewportHeightPx by remember { mutableIntStateOf(0) }
    var activePageTurnHandler by remember { mutableStateOf<((Boolean) -> Unit)?>(null) }

    val annotationRepo = remember { AnnotationRepository() }
    var annotations by remember(loaded.id) { mutableStateOf(BookAnnotations()) }
    LaunchedEffect(loaded.id) {
        annotations = annotationRepo.load(loaded.id)
    }
    val highlightMap = remember(annotations.highlights) {
        annotations.highlights.associateBy { it.chapterIndex to it.localBlockIndex }
    }

    val ttsState by ReaderTtsManager.state.collectAsState()
    // 使用 derivedStateOf 确保在 pointerInput / DisposableEffect / settledPage 协程闭包中始终读取最新活跃态，杜绝陈旧闭包捕获
    val ttsActiveForBook by remember(loaded.id) {
        derivedStateOf { ttsState.active && ttsState.bookId == loaded.id }
    }
    var notifPermissionPrompted by remember { mutableStateOf(false) }
    var pendingTtsStartTarget by remember(bookId) { mutableStateOf<Triple<Int, Int, Int>?>(null) }
    var currentPageCharStart by remember(bookId) { mutableIntStateOf(0) }
    var currentPageBlockEnd by remember(bookId) { mutableIntStateOf(0) }
    var currentPageCharEnd by remember(bookId) { mutableIntStateOf(Int.MAX_VALUE) }
    var pendingTtsCharOffset by remember(bookId) { mutableIntStateOf(initialAnchor.rawCharOffset) }
    var paginatedPagerReady by remember(bookId) { mutableStateOf(false) }
    // 1.7.1 听书智能跟随解耦状态：用户主动翻离后解锁不拽回，翻回时静默重衔接
    var ttsAutoFollowEnabled by remember(bookId) { mutableStateOf(true) }
    var isProgrammaticTtsJump by remember(bookId) { mutableStateOf(false) }
    var programmaticPagerTargetPage by remember(bookId) { mutableIntStateOf(-1) }
    var currentPaginatedPage by remember(bookId) { mutableIntStateOf(0) }
    var currentPageGroupsSnapshot by remember(bookId) { mutableStateOf<List<List<PageSlice>>>(emptyList()) }
    var currentPageGroupsChapter by remember(bookId) { mutableIntStateOf(-1) }
    var activePagerJumpHandler by remember { mutableStateOf<((Int, Boolean) -> Unit)?>(null) }
    var userScrollInteracted by remember(bookId) { mutableStateOf(false) }
    val isListDragged by listState.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(isListDragged) {
        if (isListDragged) userScrollInteracted = true
    }
    LaunchedEffect(ttsActiveForBook) {
        if (!ttsActiveForBook) {
            ttsAutoFollowEnabled = true
            isProgrammaticTtsJump = false
            programmaticPagerTargetPage = -1
        }
    }

    // 1.7.0 前台阅读时长精准去重统计（正在播放听书时由 ReaderTtsManager 结算听书时长，不重复计费）
    val lifecycleOwner = LocalLifecycleOwner.current
    var isReaderForeground by remember { mutableStateOf(true) }
    val readingStartElapsedRef = remember(loaded.id) { AtomicLong(0L) }
    fun flushForegroundReadingStats(stopClock: Boolean) {
        val startedAt = if (stopClock) readingStartElapsedRef.getAndSet(0L) else {
            val prev = readingStartElapsedRef.get()
            if (prev > 0L) {
                val now = SystemClock.elapsedRealtime()
                readingStartElapsedRef.set(now)
                prev
            } else 0L
        }
        if (startedAt <= 0L) return
        val deltaSec = ((SystemClock.elapsedRealtime() - startedAt) / 1000L).coerceAtLeast(0L)
        if (deltaSec > 0L) {
            val statsScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)
            statsScope.launch {
                runCatching { ReadingStatsRepository.default.recordReadingSeconds(loaded.id, deltaSec) }
            }
        }
    }
    DisposableEffect(lifecycleOwner, loaded.id) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> isReaderForeground = true
                Lifecycle.Event.ON_PAUSE -> {
                    isReaderForeground = false
                    flushForegroundReadingStats(stopClock = true)
                }
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            flushForegroundReadingStats(stopClock = true)
        }
    }
    val shouldCountReading = shouldAccumulateForegroundReading(isReaderForeground, ttsState.isPlaying)
    LaunchedEffect(loaded.id, shouldCountReading) {
        if (shouldCountReading) {
            if (readingStartElapsedRef.get() <= 0L) {
                readingStartElapsedRef.set(SystemClock.elapsedRealtime())
            }
            while (true) {
                delay(60_000L)
                flushForegroundReadingStats(stopClock = false)
            }
        } else {
            flushForegroundReadingStats(stopClock = true)
        }
    }

    val drawerVisible = drawerState.currentValue != DrawerValue.Closed ||
        drawerState.targetValue != DrawerValue.Closed ||
        pendingDrawerOpen
    var illustrationsState by remember(loaded.id, loaded.chapters, loaded.blocks) { mutableStateOf<List<BookIllustration>?>(null) }
    var chapterImageCountsState by remember(loaded.id, loaded.chapters, loaded.blocks) { mutableStateOf<Map<Int, Int>?>(null) }
    var pendingLightboxTarget by remember(loaded.id, loaded.chapters, loaded.blocks) { mutableStateOf<Pair<Int, String>?>(null) }
    val needIllustrationData = drawerVisible || fullImageIndex != null || pendingLightboxTarget != null
    LaunchedEffect(loaded.id, loaded.chapters, loaded.blocks, needIllustrationData, pendingLightboxTarget) {
        if (!needIllustrationData) return@LaunchedEffect
        if (illustrationsState == null || chapterImageCountsState == null) {
            val (computedIllus, computedCounts) = withContext(Dispatchers.Default) {
                buildBookIllustrations(loaded.chapters, loaded.blocks) to
                    buildChapterImageCounts(loaded.chapters, loaded.blocks)
            }
            illustrationsState = computedIllus
            chapterImageCountsState = computedCounts
        }
        pendingLightboxTarget?.let { (chIdx, path) ->
            val illus = illustrationsState.orEmpty()
            val idx = illus.indexOfFirst { it.chapterIndex == chIdx && it.imagePath == path }
                .takeIf { it >= 0 }
                ?: illus.indexOfFirst { it.imagePath == path }
            if (idx >= 0) fullImageIndex = idx
            pendingLightboxTarget = null
        }
    }
    var currentTimeText by remember { mutableStateOf(SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())) }
    var batteryPercent by remember(context) { mutableStateOf<Int?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            currentTimeText = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
            delay(30_000L)
        }
    }
    LaunchedEffect(context) {
        while (true) {
            val batteryIntent = runCatching {
                context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            }.getOrNull()
            if (batteryIntent != null) {
                val level = batteryIntent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = batteryIntent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                if (level >= 0 && scale > 0) {
                    batteryPercent = ((level * 100) / scale).coerceIn(0, 100)
                }
            }
            delay(60_000L)
        }
    }

    val saveMutex = remember { Mutex() }
    val saveRevision = remember(bookId) { AtomicLong(0L) }
    val writtenRevision = remember(bookId) { AtomicLong(0L) }
    val exitSaveStarted = remember(bookId) { AtomicBoolean(false) }
    var pendingSave by remember { mutableStateOf<Job?>(null) }
    var latestPercent by remember(bookId) { mutableFloatStateOf(loaded.percent.coerceIn(0f, 1f)) }
    var paginatedPageCounter by remember(bookId) { mutableStateOf("") }
    var syncToast by remember(bookId) { mutableStateOf<String?>(null) }
    var toastJob by remember { mutableStateOf<Job?>(null) }
    fun showToast(msg: String) {
        toastJob?.cancel()
        syncToast = msg
        toastJob = scope.launch {
            delay(2400)
            syncToast = null
        }
    }

    LaunchedEffect(ttsState.statusMessage) {
        val msg = ttsState.statusMessage
        if (!msg.isNullOrBlank()) {
            showToast(msg)
            ReaderTtsManager.clearStatusMessage()
        }
    }

    LaunchedEffect(pulsedLocation) {
        if (pulsedLocation != null) {
            delay(1300)
            pulsedLocation = null
        }
    }

    fun isCurrentViewAtTtsPosition(): Boolean {
        if (!ttsActiveForBook) return true
        val targetCh = ttsState.chapterIndex.coerceIn(0, loaded.chapters.lastIndex)
        val targetBlk = ttsState.localBlockIndex.coerceAtLeast(0)
        val targetChar = maxOf(ttsState.activeRawCharStart, ttsState.spokenRawCharCursor).coerceAtLeast(0)
        val isScrollVisible = if (readerMode) {
            val idx = streamIndex
            if (idx != null) {
                val targetItem = idx.itemIndexForBlock(targetCh, targetBlk)
                listState.layoutInfo.visibleItemsInfo.any { it.index == targetItem }
            } else {
                chapterIndex == targetCh && currentBlock == targetBlk
            }
        } else false
        val ttsPage = if (!readerMode && currentPageGroupsChapter == chapterIndex && currentPageGroupsSnapshot.isNotEmpty() && chapterIndex == targetCh) {
            pageIndexForBlockAndChar(currentPageGroupsSnapshot, targetBlk, targetChar)
                .coerceIn(0, currentPageGroupsSnapshot.lastIndex)
        } else -1
        return isUserViewingTtsPosition(
            readerMode = readerMode,
            currentChapterIndex = chapterIndex,
            ttsChapterIndex = targetCh,
            currentPaginatedPage = currentPaginatedPage,
            ttsPaginatedPage = ttsPage,
            isTtsItemVisibleInScroll = isScrollVisible
        )
    }

    fun startTtsNow(explicitTarget: Triple<Int, Int, Int>? = null) {
        ttsAutoFollowEnabled = true
        ttsBarExpanded = true
        showTools = false
        showQuickThemeStrip = false
        val target = explicitTarget ?: run {
            val saved = ReaderTtsManager.loadBookmark(context, loaded.id)
            val resolved = resolveTtsStartPosition(
                savedPoint = saved,
                currentChapterIndex = chapterIndex,
                currentLocalBlockIndex = currentBlock,
                currentPageCharStart = if (readerMode) 0 else currentPageCharStart,
                currentPageBlockEnd = if (readerMode) currentBlock else currentPageBlockEnd,
                currentPageCharEnd = if (readerMode) Int.MAX_VALUE else currentPageCharEnd
            )
            Triple(resolved.chapterIndex, resolved.localBlockIndex, resolved.rawCharOffset)
        }
        ReaderTtsManager.start(
            context = context,
            book = loaded,
            repo = repo,
            startChapter = target.first,
            startLocalBlock = target.second,
            speechRate = settings.ttsSpeechRate,
            voiceName = settings.ttsVoiceName,
            startRawCharOffset = target.third,
            pitch = settings.ttsPitch
        )
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        val pending = pendingTtsStartTarget
        pendingTtsStartTarget = null
        startTtsNow(pending)
    }

    fun requestAndStartTts(explicitTarget: Triple<Int, Int, Int>? = null) {
        var resolvedExplicitTarget = explicitTarget
        if (resolvedExplicitTarget == null && ttsActiveForBook) {
            val atTts = isCurrentViewAtTtsPosition()
            if (shouldRestartTtsAtCurrentView(
                    ttsActiveForBook = true,
                    isTtsPlaying = ttsState.isPlaying,
                    isUserAtTtsPosition = atTts
                )
            ) {
                resolvedExplicitTarget = Triple(
                    chapterIndex,
                    currentBlock,
                    if (readerMode) 0 else currentPageCharStart
                )
            } else {
                showTools = false
                showQuickThemeStrip = false
                ttsBarExpanded = true
                if (!ttsState.isPlaying) {
                    ttsAutoFollowEnabled = true
                }
                ReaderTtsManager.togglePlayPause()
                return
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notifPermissionPrompted) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notifPermissionPrompted = true
                pendingTtsStartTarget = resolvedExplicitTarget
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        startTtsNow(resolvedExplicitTarget)
    }

    val chapter = loaded.chapters[safeReaderChapterIndex(chapterIndex, loaded.chapters.size)]
    val chapterBlocks = remember(loaded.id, loaded.chapters, loaded.blocks, chapterIndex) {
        sliceChapterBlocks(loaded.chapters, loaded.blocks, chapterIndex)
    }
    val chapterCharPrefixSums = remember(loaded.id, chapterIndex, chapterBlocks) {
        buildChapterCharPrefixSums(chapterBlocks)
    }

    // 连续滚动模式首屏预取：与异步 BookStreamIndex 构建并行预热可见段文本缓存
    LaunchedEffect(readerMode, loaded.id, chapterIndex) {
        if (readerMode) {
            blockCache.prefetchAround(chapterBlocks, currentBlock, radius = 8)
        }
    }

    // Initial anchor restoration from active TTS (if listening to this book) or persisted metadata + fast remote sync
    LaunchedEffect(bookId) {
        val savedBookmark = ReaderTtsManager.loadBookmark(context, loaded.id)
        val liveAnchor = resolveReaderInitialAnchor(
            bookId = loaded.id,
            chapterCount = loaded.chapters.size,
            savedChapterIndex = loaded.chapterIndex,
            savedBlockIndex = loaded.scroll,
            savedOffset = loaded.offset,
            ttsState = ReaderTtsManager.state.value,
            savedCharOffset = loaded.charOffset,
            savedProgressUpdatedAt = loaded.progressUpdatedAt,
            savedTtsBookmark = savedBookmark
        )
        val fromFreshBookmark = !liveAnchor.fromActiveTts &&
            savedBookmark != null &&
            savedBookmark.bookId == loaded.id &&
            savedBookmark.updatedAt > loaded.progressUpdatedAt
        val restoredChapter = selectedSaved ?: liveAnchor.chapterIndex.takeIf(loaded::readyForReader)
            ?: chapterIndex
        val restoredBlocks = sliceChapterBlocks(loaded.chapters, loaded.blocks, restoredChapter)
        val targetBlock = if (selectedSaved != null) {
            0
        } else if (liveAnchor.fromActiveTts || fromFreshBookmark) {
            liveAnchor.localBlockIndex.coerceIn(0, restoredBlocks.lastIndex.coerceAtLeast(0))
        } else {
            readerAnchorBlock(loaded.scroll, restoredBlocks, loaded.anchor) { block ->
                runCatching { blockCache.getOrLoad(block) }.getOrDefault("")
            }
        }
        chapterIndex = restoredChapter
        currentBlock = targetBlock.coerceIn(0, restoredBlocks.lastIndex.coerceAtLeast(0))
        currentOffset = if (selectedSaved == null) liveAnchor.pixelOffset else 0
        if (selectedSaved != null) pendingTtsCharOffset = 0
        else if (liveAnchor.rawCharOffset >= 0) {
            pendingTtsCharOffset = liveAnchor.rawCharOffset
        }
        latestPercent = readerWeightedProgressPercent(loaded.chapters, restoredChapter, restoredBlocks, currentBlock, loaded.online != null)
        restored = true

        if (loaded.online != null || liveAnchor.fromActiveTts || fromFreshBookmark) return@LaunchedEffect

        // Non-blocking quick remote sync (2s timeout): never stalls offline opening
        val remote = sync?.quickPullBookProgress(loaded)
        if (remote != null && !ttsActiveForBook) {
            val remoteChapter = safeReaderChapterIndex(remote.chapterIndex, loaded.chapters.size)
            val remoteBlocks = sliceChapterBlocks(loaded.chapters, loaded.blocks, remoteChapter)
            val remoteTargetBlock = readerAnchorBlock(remote.scrollBlock, remoteBlocks, remote.anchor) { block ->
                runCatching { blockCache.getOrLoad(block) }.getOrDefault("")
            }
            chapterIndex = remoteChapter
            currentBlock = remoteTargetBlock.coerceIn(0, remoteBlocks.lastIndex.coerceAtLeast(0))
            currentOffset = remote.scrollOffset.coerceAtLeast(0)
            latestPercent = readerWeightedProgressPercent(loaded.chapters, remoteChapter, remoteBlocks, currentBlock)
            scrollSyncNonce++
            val chapterTitle = loaded.chapters.getOrNull(remoteChapter)?.title ?: "第 ${remoteChapter + 1} 章"
            syncToast = "已同步最新进度：$chapterTitle"
            delay(3200)
            syncToast = null
        }
    }

    DisposableEffect(settings.keepAwake, context) {
        val window = (context as? android.app.Activity)?.window
        if (settings.keepAwake) window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    // 阅读器独立亮度控制，退出阅读器自动恢复跟随系统
    DisposableEffect(settings.readerBrightness, context) {
        val window = (context as? android.app.Activity)?.window
        if (window != null) {
            val lp = window.attributes
            lp.screenBrightness = if (settings.readerBrightness < 0f) {
                WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            } else {
                settings.readerBrightness.coerceIn(0.05f, 1.0f)
            }
            window.attributes = lp
        }
        onDispose { }
    }
    DisposableEffect(context) {
        onDispose {
            val window = (context as? android.app.Activity)?.window ?: return@onDispose
            val lp = window.attributes
            if (lp.screenBrightness != WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE) {
                lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                window.attributes = lp
            }
        }
    }

    val shouldHideBars = shouldHideReaderSystemBars(
        immersiveMode = settings.immersiveMode,
        showTools = showTools,
        drawerCurrentOpen = drawerState.currentValue != DrawerValue.Closed,
        drawerTargetOpen = drawerState.targetValue != DrawerValue.Closed,
        pendingDrawerOpen = pendingDrawerOpen,
        showSettings = showSettings,
        showAppearanceSheet = showAppearanceSheet,
        hasFullImage = fullImageIndex != null,
        showSearchSheet = showSearchSheet,
        showAnnotationSheet = selectedBlockTarget != null,
        showTtsSheet = showTtsOptionsSheet,
        showChapterOrderEditor = showChapterOrderEditor
    )
    fun openCatalogDrawer() {
        if (pendingDrawerOpen || drawerState.isOpen) {
            showTools = false
            showQuickThemeStrip = false
            return
        }
        pendingDrawerOpen = true
        showTools = false
        showQuickThemeStrip = false
        scope.launch {
            try {
                drawerState.open()
            } finally {
                pendingDrawerOpen = false
            }
        }
    }
    val deferImmersiveBars = shouldDeferImmersiveBars(
        isOpeningTransition = isOpeningTransition,
        isClosingTransition = isClosingTransition
    )
    DisposableEffect(shouldHideBars, deferImmersiveBars, context) {
        if (!deferImmersiveBars) {
            val window = (context as? android.app.Activity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                if (shouldHideBars) {
                    controller.hide(WindowInsetsCompat.Type.systemBars())
                } else {
                    controller.show(WindowInsetsCompat.Type.systemBars())
                }
            }
        }
        onDispose { }
    }
    DisposableEffect(context) {
        onDispose {
            val window = (context as? android.app.Activity)?.window ?: return@onDispose
            WindowCompat.getInsetsController(window, window.decorView)
                .show(WindowInsetsCompat.Type.systemBars())
        }
    }

    val volumeDispatcher = LocalVolumeKeyDispatcher.current
    val canHandleVolume by rememberUpdatedState(
        canReaderHandleVolumeKey(
            volumeKeyPaging = settings.volumeKeyPaging,
            drawerOpen = drawerState.isOpen,
            showSettings = showSettings,
            showAppearanceSheet = showAppearanceSheet,
            showSearchSheet = showSearchSheet,
            hasSelectedBlock = selectedBlockTarget != null,
            showTtsOptionsSheet = showTtsOptionsSheet,
            hasFullImage = fullImageIndex != null,
            isTtsPlaying = ttsState.isPlaying,
            showChapterOrderEditor = showChapterOrderEditor
        )
    )
    DisposableEffect(volumeDispatcher, readerMode, scrollViewportHeightPx) {
        volumeDispatcher?.handler = { isVolumeDown ->
            if (!canHandleVolume) {
                false
            } else if (readerMode) {
                userScrollInteracted = true
                val delta = (scrollViewportHeightPx.coerceAtLeast(400) * 0.8f) * if (isVolumeDown) 1f else -1f
                scope.launch { listState.animateScrollBy(delta) }
                true
            } else {
                val handler = activePageTurnHandler
                if (handler != null) {
                    handler(isVolumeDown)
                    true
                } else {
                    false
                }
            }
        }
        onDispose { volumeDispatcher?.handler = null }
    }

    ReaderSection {
        suspend fun persistSnapshot(
            revision: Long,
            snapChapter: Int,
            snapBlocks: List<Block>,
            snapBlock: Int,
            snapOffset: Int,
            snapCharOffset: Int = 0,
            updateUiPercent: Boolean = true
        ): Boolean {
            if (loaded.online != null && snapBlocks.isEmpty()) return true
            return readerPersistUninterruptibly {
                withContext(Dispatchers.IO) {
                    saveMutex.withLock {
                        if (!readerShouldWriteProgress(revision, writtenRevision.get())) return@withLock true
                        val anchor = if (snapBlocks.isNotEmpty()) {
                            blockCache.getIfPresent(snapBlocks[snapBlock])
                                ?: runCatching { repo.text(loaded, snapBlocks[snapBlock]) }.getOrDefault("")
                        } else ""
                        val trimmedAnchor = anchor.take(120)
                        val percent = readerWeightedProgressPercent(loaded.chapters, snapChapter, snapBlocks, snapBlock, loaded.online != null)
                        val savedAt = repo.saveProgress(
                            bookId = bookId,
                            chapterIndex = snapChapter,
                            percent = percent,
                            anchor = trimmedAnchor,
                            scroll = snapBlock,
                            offset = snapOffset,
                            charOffset = snapCharOffset.coerceAtLeast(0)
                        )
                        writtenRevision.set(revision)
                        if (loaded.online == null) sync?.pushBookProgressAsync(
                            book = loaded,
                            chapterIndex = snapChapter,
                            scrollBlock = snapBlock,
                            scrollOffset = snapOffset,
                            percent01 = percent,
                            anchor = trimmedAnchor,
                            updatedAt = savedAt
                        )
                        if (updateUiPercent) {
                            withContext(Dispatchers.Main.immediate) {
                                latestPercent = percent
                            }
                        }
                        true
                    }
                }
            }
        }

        fun captureCurrentProgressTriple(): Triple<Int, Int, Pair<Int, Int>> {
            val liveTts = ReaderTtsManager.state.value
            val useLiveTts = liveTts.active && liveTts.bookId == loaded.id && ttsAutoFollowEnabled
            val snapChapter = safeReaderChapterIndex(
                if (useLiveTts) liveTts.chapterIndex else chapterIndex,
                loaded.chapters.size
            )
            val snapBlocks = sliceChapterBlocks(loaded.chapters, loaded.blocks, snapChapter)
            val rawBlock = if (useLiveTts) liveTts.localBlockIndex else currentBlock
            val snapBlock = rawBlock.coerceIn(0, snapBlocks.lastIndex.coerceAtLeast(0))
            val snapOffset = if (useLiveTts || !readerMode) 0 else currentOffset.coerceAtLeast(0)
            val snapCharOffset = if (useLiveTts) {
                maxOf(liveTts.activeRawCharStart, liveTts.spokenRawCharCursor).coerceAtLeast(0)
            } else if (!readerMode) {
                currentPageCharStart.coerceAtLeast(0)
            } else 0
            return Triple(snapChapter, snapBlock, snapOffset to snapCharOffset)
        }

        suspend fun saveSnapshotNow(force: Boolean = false): Boolean {
            if (!restored && !force) return true
            val revision = saveRevision.incrementAndGet()
            val (snapChapter, snapBlock, offsets) = captureCurrentProgressTriple()
            val snapBlocks = sliceChapterBlocks(loaded.chapters, loaded.blocks, snapChapter)
            return persistSnapshot(
                revision = revision,
                snapChapter = snapChapter,
                snapBlocks = snapBlocks,
                snapBlock = snapBlock,
                snapOffset = offsets.first,
                snapCharOffset = offsets.second,
                updateUiPercent = true
            )
        }

        fun scheduleSave() {
            pendingSave?.cancel()
            pendingSave = scope.launch {
                delay(500)
                runCatching { saveSnapshotNow() }
            }
        }

        fun persistBeforeLeaving(): Boolean {
            if (!exitSaveStarted.compareAndSet(false, true)) return false
            pendingSave?.cancel()
            if (restored) {
                val revision = saveRevision.incrementAndGet()
                val (snapChapter, snapBlock, offsets) = captureCurrentProgressTriple()
                val snapBlocks = sliceChapterBlocks(loaded.chapters, loaded.blocks, snapChapter)
                val persistScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)
                val saveJob = persistScope.launch {
                    runCatching {
                        persistSnapshot(
                            revision = revision,
                            snapChapter = snapChapter,
                            snapBlocks = snapBlocks,
                            snapBlock = snapBlock,
                            snapOffset = offsets.first,
                            snapCharOffset = offsets.second,
                            updateUiPercent = false
                        )
                    }
                }
                onRegisterExitSaveJob?.invoke(saveJob)
            }
            return true
        }

        fun exitReader() {
            if (persistBeforeLeaving()) onBack()
        }

        suspend fun goTo(
            index: Int,
            toEnd: Boolean = false,
            targetBlock: Int? = null,
            fromTtsAutoFollow: Boolean = false,
            fetched: Book? = null
        ) {
            if (fromTtsAutoFollow && fetched == null && chapterJump != null) return
            val target = readerChapterSelection(chapterIndex, index, currentBook.chapters.size) {
                showTools = false
            }
            val destination = fetched ?: currentBook
            if (!destination.readyForReader(target)) {
                scope.launch { drawerState.close() }
                chapterJump = ChapterJump(target, toEnd, targetBlock, fromTtsAutoFollow)
                return
            }
            val targetBlocks = sliceChapterBlocks(destination.chapters, destination.blocks, target)
            val effectiveDestBlock = when {
                targetBlock != null -> targetBlock.coerceIn(0, targetBlocks.lastIndex.coerceAtLeast(0))
                toEnd && targetBlocks.isNotEmpty() -> targetBlocks.lastIndex
                else -> 0
            }
            if (!fromTtsAutoFollow && ttsActiveForBook) {
                val leavingTtsChapter = target != ttsState.chapterIndex
                val sameChapterNoOpInPaginated = !readerMode && target == chapterIndex && !toEnd && targetBlock == null
                val leavingTtsBlock = !sameChapterNoOpInPaginated && effectiveDestBlock != ttsState.localBlockIndex
                if (leavingTtsChapter || leavingTtsBlock) {
                    ttsAutoFollowEnabled = false
                }
            }
            scope.launch { drawerState.close() }
            if (target == chapterIndex && !toEnd && targetBlock == null) {
                if (readerMode) {
                    currentBlock = 0
                    currentOffset = 0
                    scrollSyncNonce++
                }
                return
            }
            pendingSave?.cancelAndJoin()
            runCatching { saveSnapshotNow() }
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if (fetched != null) {
                loadState = false to fetched
                failedChapters.remove(target)
            }
            chapterIndex = target
            currentBlock = effectiveDestBlock
            currentOffset = 0
            pagerJumpToEnd = toEnd && targetBlock == null
            latestPercent = readerWeightedProgressPercent(destination.chapters, target, targetBlocks, currentBlock, destination.online != null)
            if (readerMode) {
                scrollReady = false
                scrollSyncNonce++
            } else {
                pagerJumpNonce++
            }
        }

        chapterJump?.let { jump ->
            ReaderChapterDialog(
                loaded, jump, colors, onOpenWeb,
                onFailure = { failedChapters[jump.index] = it },
                onReady = { fresh ->
                    goTo(jump.index, jump.toEnd, jump.block, jump.following, fresh)
                    chapterJump = null
                },
                dismiss = {
                    if (jump.following) ttsAutoFollowEnabled = false
                    chapterJump = null
                }
            )
        }

        // 只提前取下一章。失败留在章末，等待用户重试，不能因为后面有离线章就越过缺章。
        LaunchedEffect(bookId, chapterIndex, restored, isReaderForeground) {
            val next = chapterIndex + 1
            if (loaded.online == null || !loaded.online.following || loaded.online.conflict.isNotEmpty() ||
                !restored || !isReaderForeground ||
                next !in loaded.chapters.indices || loaded.readyForReader(next) || next in failedChapters
            ) return@LaunchedEffect
            prefetching = next
            try {
                val fresh = chapterAttempt({ loadReaderChapter(loaded, next) }) { failedChapters[next] = it }
                if (fresh != null && chapterJump == null && currentBook === loaded && next == chapterIndex + 1) {
                    loadState = false to fresh
                    failedChapters.remove(next)
                }
            } finally {
                if (prefetching == next) prefetching = null
            }
        }

        fun returnToTtsPosition() {
            if (!ttsActiveForBook) return
            ttsAutoFollowEnabled = true
            val targetCh = ttsState.chapterIndex.coerceIn(0, loaded.chapters.lastIndex)
            val targetBlk = ttsState.localBlockIndex.coerceAtLeast(0)
            val targetChar = maxOf(ttsState.activeRawCharStart, ttsState.spokenRawCharCursor).coerceAtLeast(0)
            scope.launch {
                if (readerMode) {
                    val idx = streamIndex ?: return@launch
                    if (targetCh !in idx.range) {
                        goTo(targetCh, targetBlock = targetBlk, fromTtsAutoFollow = true)
                        return@launch
                    }
                    val useBlockItem = shouldAnchorContinuousScrollToBlockItem(
                        anchorToActiveTts = true,
                        localBlockIndex = targetBlk,
                        sentenceIndex = ttsState.sentenceIndex,
                        rawCharOffset = targetChar
                    )
                    val targetItem = if (useBlockItem) idx.itemIndexForBlock(targetCh, targetBlk) else idx.itemIndexFor(targetCh, targetBlk, 0)
                    isProgrammaticTtsJump = true
                    userScrollInteracted = false
                    try {
                        val targetHeight = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == targetItem }?.size ?: 0
                        val centerOffset = computeTtsScrollCenterOffsetPx(
                            viewportHeightPx = scrollViewportHeightPx,
                            itemHeightPx = targetHeight,
                            sentenceIndex = ttsState.sentenceIndex,
                            sentenceCount = ttsState.sentenceCount
                        )
                        runCatching { listState.animateScrollToItem(targetItem, centerOffset) }
                    } finally {
                        isProgrammaticTtsJump = false
                    }
                } else if (targetCh != chapterIndex) {
                    pendingTtsCharOffset = targetChar
                    isProgrammaticTtsJump = true
                    try {
                        goTo(targetCh, toEnd = false, targetBlock = targetBlk, fromTtsAutoFollow = true)
                    } finally {
                        isProgrammaticTtsJump = false
                    }
                } else if (currentPageGroupsChapter == chapterIndex && currentPageGroupsSnapshot.isNotEmpty()) {
                    val targetPage = pageIndexForBlockAndChar(currentPageGroupsSnapshot, targetBlk, targetChar)
                        .coerceIn(0, currentPageGroupsSnapshot.lastIndex)
                    activePagerJumpHandler?.invoke(targetPage, false)
                }
            }
        }

        // 1.7.3 前台回归即时同步：从桌面/锁屏/其他应用切回阅读器时，立即无延迟对齐最新实时听书页，
        // 彻底消除后台跨页或跨章期间动画挂起造成的回落章首问题。
        var wasReaderBackgrounded by remember(bookId) { mutableStateOf(false) }
        LaunchedEffect(isReaderForeground, ttsActiveForBook, ttsAutoFollowEnabled, restored) {
            if (!isReaderForeground) {
                wasReaderBackgrounded = true
                return@LaunchedEffect
            }
            if (!wasReaderBackgrounded) return@LaunchedEffect
            wasReaderBackgrounded = false
            if (!ttsActiveForBook || !ttsAutoFollowEnabled || !restored) return@LaunchedEffect
            val liveTts = ReaderTtsManager.state.value
            if (!liveTts.active || liveTts.bookId != loaded.id) return@LaunchedEffect
            val targetCh = liveTts.chapterIndex.coerceIn(0, loaded.chapters.lastIndex)
            val targetBlk = liveTts.localBlockIndex.coerceAtLeast(0)
            val targetChar = maxOf(liveTts.activeRawCharStart, liveTts.spokenRawCharCursor).coerceAtLeast(0)
            if (readerMode) {
                val idx = streamIndex
                if (idx != null && targetCh in idx.range && scrollReady && !isListDragged) {
                    val useBlockItem = shouldAnchorContinuousScrollToBlockItem(
                        anchorToActiveTts = true,
                        localBlockIndex = targetBlk,
                        sentenceIndex = liveTts.sentenceIndex,
                        rawCharOffset = targetChar
                    )
                    val targetItem = if (useBlockItem) idx.itemIndexForBlock(targetCh, targetBlk) else idx.itemIndexFor(targetCh, targetBlk, 0)
                    val rawVisible = listState.layoutInfo.visibleItemsInfo
                    val visibleItems = rawVisible.map { TtsScrollVisibleItem(it.index, it.offset, it.offset + it.size) }
                    val inSafeZone = isScrollItemInSafeTtsZone(
                        visibleItems = visibleItems,
                        targetItemIndex = targetItem,
                        viewportHeightPx = scrollViewportHeightPx,
                        sentenceIndex = liveTts.sentenceIndex,
                        sentenceCount = liveTts.sentenceCount
                    )
                    if (!inSafeZone) {
                        isProgrammaticTtsJump = true
                        userScrollInteracted = false
                        try {
                            val targetHeight = rawVisible.firstOrNull { it.index == targetItem }?.size ?: 0
                            val centerOffset = computeTtsScrollCenterOffsetPx(
                                viewportHeightPx = scrollViewportHeightPx,
                                itemHeightPx = targetHeight,
                                sentenceIndex = liveTts.sentenceIndex,
                                sentenceCount = liveTts.sentenceCount
                            )
                            runCatching { listState.scrollToItem(targetItem, centerOffset) }
                        } finally {
                            isProgrammaticTtsJump = false
                        }
                    }
                }
            } else {
                if (targetCh != chapterIndex) {
                    pendingTtsCharOffset = targetChar
                    isProgrammaticTtsJump = true
                    try {
                        goTo(targetCh, toEnd = false, targetBlock = targetBlk, fromTtsAutoFollow = true)
                    } finally {
                        isProgrammaticTtsJump = false
                    }
                } else if (paginatedPagerReady && currentPageGroupsChapter == chapterIndex && currentPageGroupsSnapshot.isNotEmpty()) {
                    val targetPage = pageIndexForBlockAndChar(currentPageGroupsSnapshot, targetBlk, targetChar)
                        .coerceIn(0, currentPageGroupsSnapshot.lastIndex)
                    if (targetPage != currentPaginatedPage) {
                        activePagerJumpHandler?.invoke(targetPage, true)
                    }
                }
            }
        }

        fun startTtsFromCurrentView() {
            ttsAutoFollowEnabled = true
            val target = Triple(
                chapterIndex,
                currentBlock,
                if (readerMode) 0 else currentPageCharStart
            )
            requestAndStartTts(explicitTarget = target)
        }

        // 1.7.1 / 1.7.3 听书前台智能跟随：
        // - 仅在 ttsAutoFollowEnabled == true 时执行，用户主动翻离后绝不自动拽回；
        // - 连续滚动复用全书 BookStreamIndex 平滑居中偏上（避开底部播控条遮挡），跨章零硬跳；
        // - 分页模式同页换句零 pagerJumpNonce++、零 pagerReady 抖动，后台自动走瞬跳不挂起动画。
        LaunchedEffect(
            ttsActiveForBook,
            ttsAutoFollowEnabled,
            restored,
            ttsState.chapterIndex,
            ttsState.localBlockIndex,
            ttsState.sentenceIndex,
            ttsState.sentenceCount,
            ttsState.activeRawCharStart,
            ttsState.spokenRawCharCursor,
            readerMode,
            streamIndex,
            scrollReady,
            scrollViewportHeightPx,
            paginatedPagerReady,
            currentPageGroupsChapter,
            currentPageGroupsSnapshot
        ) {
            if (!ttsActiveForBook || !ttsAutoFollowEnabled || !restored) return@LaunchedEffect
            val targetCh = ttsState.chapterIndex.coerceIn(0, loaded.chapters.lastIndex)
            val targetBlk = ttsState.localBlockIndex.coerceAtLeast(0)
            val targetChar = maxOf(ttsState.activeRawCharStart, ttsState.spokenRawCharCursor).coerceAtLeast(0)
            if (readerMode) {
                if (isListDragged || !scrollReady) return@LaunchedEffect
                val idx = streamIndex ?: return@LaunchedEffect
                if (targetCh !in idx.range) {
                    if (chapterJump == null) goTo(targetCh, targetBlock = targetBlk, fromTtsAutoFollow = true)
                    return@LaunchedEffect
                }
                val useBlockItem = shouldAnchorContinuousScrollToBlockItem(
                    anchorToActiveTts = true,
                    localBlockIndex = targetBlk,
                    sentenceIndex = ttsState.sentenceIndex,
                    rawCharOffset = targetChar
                )
                val targetItem = if (useBlockItem) idx.itemIndexForBlock(targetCh, targetBlk) else idx.itemIndexFor(targetCh, targetBlk, 0)
                val rawVisible = listState.layoutInfo.visibleItemsInfo
                val visibleItems = rawVisible.map {
                    TtsScrollVisibleItem(it.index, it.offset, it.offset + it.size)
                }
                val inSafeZone = isScrollItemInSafeTtsZone(
                    visibleItems = visibleItems,
                    targetItemIndex = targetItem,
                    viewportHeightPx = scrollViewportHeightPx,
                    sentenceIndex = ttsState.sentenceIndex,
                    sentenceCount = ttsState.sentenceCount
                )
                if (!inSafeZone) {
                    isProgrammaticTtsJump = true
                    userScrollInteracted = false
                    try {
                        val targetHeight = rawVisible.firstOrNull { it.index == targetItem }?.size ?: 0
                        val centerOffset = computeTtsScrollCenterOffsetPx(
                            viewportHeightPx = scrollViewportHeightPx,
                            itemHeightPx = targetHeight,
                            sentenceIndex = ttsState.sentenceIndex,
                            sentenceCount = ttsState.sentenceCount
                        )
                        if (isReaderForeground) {
                            runCatching { listState.animateScrollToItem(targetItem, centerOffset) }
                        } else {
                            runCatching { listState.scrollToItem(targetItem, centerOffset) }
                        }
                    } finally {
                        isProgrammaticTtsJump = false
                    }
                }
            } else {
                if (targetCh != chapterIndex) {
                    pendingTtsCharOffset = targetChar
                    isProgrammaticTtsJump = true
                    try {
                        goTo(targetCh, toEnd = false, targetBlock = targetBlk, fromTtsAutoFollow = true)
                    } finally {
                        isProgrammaticTtsJump = false
                    }
                } else if (paginatedPagerReady && currentPageGroupsChapter == chapterIndex && currentPageGroupsSnapshot.isNotEmpty()) {
                    val targetPage = pageIndexForBlockAndChar(currentPageGroupsSnapshot, targetBlk, targetChar)
                    val nextPage = resolvePaginatedFollowTargetPage(
                        currentPage = currentPaginatedPage,
                        targetPage = targetPage,
                        pageCount = currentPageGroupsSnapshot.size
                    )
                    if (nextPage != null) {
                        activePagerJumpHandler?.invoke(nextPage, !isReaderForeground)
                    }
                }
            }
        }

        // 连续滚动模式检测用户主动拖动/音量键滚动，翻离朗读区立即解锁跟随，翻回时静默重新衔接
        LaunchedEffect(listState, ttsActiveForBook, readerMode, restored, scrollReady, streamIndex) {
            val idx = streamIndex
            if (!ttsActiveForBook || !readerMode || !restored || !scrollReady || idx == null) return@LaunchedEffect
            snapshotFlow {
                Triple(
                    listState.firstVisibleItemIndex,
                    listState.layoutInfo.visibleItemsInfo.map { it.index },
                    listState.isScrollInProgress
                )
            }.collect { (_, visibleIndices, scrolling) ->
                if (isProgrammaticTtsJump) return@collect
                if (userScrollInteracted || isListDragged) {
                    val targetCh = ttsState.chapterIndex.coerceIn(0, loaded.chapters.lastIndex)
                    val targetBlk = ttsState.localBlockIndex.coerceAtLeast(0)
                    val targetItem = idx.itemIndexFor(targetCh, targetBlk, 0)
                    val isVisible = targetItem in visibleIndices
                    ttsAutoFollowEnabled = resolveFollowAfterUserNavigation(
                        ttsActiveForBook = true,
                        isUserAtTtsPosition = isVisible
                    )
                    if (!scrolling && !isListDragged) {
                        userScrollInteracted = false
                    }
                }
            }
        }

        // Continuous scroll mode: race-free positioning on initial restore, mode switch, or explicit chapter jump
        LaunchedEffect(bookId, readerMode, restored, scrollSyncNonce, streamIndex) {
            val idx = streamIndex
            if (!restored || !readerMode || idx == null) return@LaunchedEffect
            // 后台补齐章节时 LazyColumn 依靠稳定的 key 原地续排，避免重置首段内偏移。
            if (loaded.online != null && scrollReady && chapterIndex in idx.range) return@LaunchedEffect
            scrollReady = false
            snapshotFlow { listState.layoutInfo.totalItemsCount }.first { it > 0 }
            val liveTts = ReaderTtsManager.state.value
            val anchorToActiveTts = liveTts.active &&
                liveTts.bookId == loaded.id &&
                liveTts.chapterIndex in idx.range &&
                ttsAutoFollowEnabled
            val effectiveCh = if (anchorToActiveTts) {
                liveTts.chapterIndex.coerceIn(0, loaded.chapters.lastIndex)
            } else {
                chapterIndex
            }
            val effectiveBlk = if (anchorToActiveTts) {
                liveTts.localBlockIndex.coerceAtLeast(0)
            } else {
                currentBlock
            }
            val effectiveChar = if (anchorToActiveTts) {
                maxOf(liveTts.activeRawCharStart, liveTts.spokenRawCharCursor).coerceAtLeast(0)
            } else 0
            if (anchorToActiveTts) {
                chapterIndex = effectiveCh
                currentBlock = effectiveBlk
                currentOffset = 0
            }
            val useBlockItem = shouldAnchorContinuousScrollToBlockItem(
                anchorToActiveTts = anchorToActiveTts,
                localBlockIndex = effectiveBlk,
                sentenceIndex = if (anchorToActiveTts) liveTts.sentenceIndex else 0,
                rawCharOffset = effectiveChar
            )
            val targetItem = if (useBlockItem) {
                idx.itemIndexForBlock(effectiveCh, effectiveBlk)
            } else {
                idx.itemIndexFor(effectiveCh, effectiveBlk, currentOffset)
            }
            val targetOffset = if (anchorToActiveTts) {
                if (scrollViewportHeightPx > 0) {
                    computeTtsScrollCenterOffsetPx(
                        viewportHeightPx = scrollViewportHeightPx,
                        sentenceIndex = liveTts.sentenceIndex,
                        sentenceCount = liveTts.sentenceCount
                    )
                } else 0
            } else if (effectiveBlk == 0 && currentOffset == 0) {
                0
            } else {
                currentOffset.coerceAtLeast(0)
            }
            listState.scrollToItem(targetItem, targetOffset)
            if (anchorToActiveTts && liveTts.sentenceCount > 1 && liveTts.sentenceIndex > 0 && scrollViewportHeightPx > 0) {
                withFrameNanos { }
                val measuredHeight = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == targetItem }?.size ?: 0
                if (measuredHeight > (scrollViewportHeightPx * 0.68f).toInt()) {
                    val exactOffset = computeTtsScrollCenterOffsetPx(
                        viewportHeightPx = scrollViewportHeightPx,
                        itemHeightPx = measuredHeight,
                        sentenceIndex = liveTts.sentenceIndex,
                        sentenceCount = liveTts.sentenceCount
                    )
                    listState.scrollToItem(targetItem, exactOffset)
                }
            } else if (targetOffset > 0) {
                withFrameNanos { }
                if (listState.layoutInfo.visibleItemsInfo.none { it.index == targetItem }) {
                    listState.scrollToItem(targetItem, 0)
                }
            }
            currentOffset = if (listState.firstVisibleItemIndex == targetItem) listState.firstVisibleItemScrollOffset else 0
            if (ttsActiveForBook && !isProgrammaticTtsJump && !ttsAutoFollowEnabled) {
                withFrameNanos { }
                val ttsCh = ttsState.chapterIndex.coerceIn(0, loaded.chapters.lastIndex)
                val ttsBlk = ttsState.localBlockIndex.coerceAtLeast(0)
                val ttsItem = idx.itemIndexForBlock(ttsCh, ttsBlk)
                if (listState.layoutInfo.visibleItemsInfo.any { it.index == ttsItem }) {
                    ttsAutoFollowEnabled = true
                }
            }
            scrollReady = true
        }

        // Continuous scroll mode: track cross-chapter scroll position, prefetch ±8 blocks and debounce persist
        LaunchedEffect(listState, bookId, readerMode, restored, scrollReady, streamIndex) {
            val idx = streamIndex
            if (!restored || !readerMode || !scrollReady || idx == null) return@LaunchedEffect
            scheduleSave()
            blockCache.prefetchAround(chapterBlocks, currentBlock, radius = 8)
            snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
                .drop(1)
                .collect { (first, offset) ->
                    val pos = idx.positionAt(first, offset)
                    chapterIndex = pos.chapterIndex
                    currentBlock = pos.localBlockIndex
                    currentOffset = pos.pixelOffset
                    latestPercent = pos.percent
                    val activeChBlocks = sliceChapterBlocks(loaded.chapters, loaded.blocks, pos.chapterIndex)
                    scope.launch { blockCache.prefetchAround(activeChBlocks, pos.localBlockIndex, radius = 8) }
                    scheduleSave()
                }
        }

        val saveOnDispose by rememberUpdatedState<() -> Boolean> { persistBeforeLeaving() }
        DisposableEffect(bookId) {
            onDispose { saveOnDispose() }
        }

        BackHandler(fullImageIndex != null) { fullImageIndex = null }
        BackHandler(
            fullImageIndex == null &&
                (drawerState.isOpen || showSettings || showAppearanceSheet || showSearchSheet || selectedBlockTarget != null || showTtsOptionsSheet)
        ) {
            showSettings = false
            showAppearanceSheet = false
            showSearchSheet = false
            selectedBlockTarget = null
            showTtsOptionsSheet = false
            scope.launch { drawerState.close() }
        }
        BackHandler(
            fullImageIndex == null &&
                !drawerState.isOpen &&
                !showSettings &&
                !showAppearanceSheet &&
                !showSearchSheet &&
                selectedBlockTarget == null &&
                !showTtsOptionsSheet
        ) { exitReader() }

        fun openImageLightbox(chIdx: Int, path: String) {
            val illus = illustrationsState
            if (illus != null) {
                val idx = illus.indexOfFirst { it.chapterIndex == chIdx && it.imagePath == path }
                    .takeIf { it >= 0 }
                    ?: illus.indexOfFirst { it.imagePath == path }
                if (idx >= 0) fullImageIndex = idx
            } else {
                pendingLightboxTarget = chIdx to path
            }
        }

        val drawerWidth = minOf(320f, LocalConfiguration.current.screenWidthDp * 0.86f).dp

        ModalNavigationDrawer(
            drawerState = drawerState,
            gesturesEnabled = drawerState.isOpen,
            drawerContent = {
                ModalDrawerSheet(
                    modifier = Modifier.width(drawerWidth + safeInsets.start),
                    drawerContainerColor = colors.background,
                    windowInsets = WindowInsets(0, 0, 0, 0)
                ) {
                    if (drawerVisible) {
                        ReaderCatalogGalleryDrawerContent(
                            book = loaded,
                            currentChapterIndex = chapterIndex,
                            illustrations = illustrationsState.orEmpty(),
                            chapterImageCounts = chapterImageCountsState.orEmpty(),
                            colors = colors,
                            isOpen = drawerState.isOpen,
                            isDark = palette.isDark,
                            annotations = annotations,
                            safeTopPadding = safeInsets.top,
                            safeBottomPadding = safeInsets.bottom,
                            safeStartPadding = safeInsets.start,
                            onClose = { scope.launch { drawerState.close() } },
                            onSelectChapter = { target ->
                                scope.launch { goTo(target, toEnd = false) }
                            },
                            onOpenIllustration = { idx ->
                                scope.launch { drawerState.close() }
                                fullImageIndex = idx
                            },
                            onJumpToLocation = { targetCh, targetBlk ->
                                scope.launch {
                                    goTo(targetCh, toEnd = false, targetBlock = targetBlk)
                                    pulsedLocation = targetCh to targetBlk
                                }
                            },
                            onRemoveBookmark = { bmId ->
                                scope.launch {
                                    annotations = annotationRepo.removeBookmark(loaded.id, bmId)
                                    showToast("已删除书签")
                                }
                            },
                            onEditHighlight = { hl ->
                                scope.launch { drawerState.close() }
                                selectedBlockTarget = SelectedBlockTarget(
                                    chapterIndex = hl.chapterIndex,
                                    localBlockIndex = hl.localBlockIndex,
                                    chapterTitle = hl.chapterTitle,
                                    text = hl.excerpt
                                )
                            },
                            onRemoveHighlight = { hlId ->
                                scope.launch {
                                    annotations = annotationRepo.removeHighlightById(loaded.id, hlId)
                                    showToast("已删除划线与批注")
                                }
                            },
                            onExportMarkdown = {
                                val md = annotationRepo.exportToMarkdown(loaded.title, loaded.author, annotations)
                                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_SUBJECT, "《${loaded.title}》阅读书摘")
                                    putExtra(Intent.EXTRA_TEXT, md)
                                }
                                runCatching {
                                    context.startActivity(Intent.createChooser(shareIntent, "导出 Markdown 书摘"))
                                }.onFailure {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    cm?.setPrimaryClip(ClipData.newPlainText("阅读书摘", md))
                                    showToast("已复制 Markdown 书摘到剪贴板")
                                }
                            },
                            onCopyMarkdown = {
                                val md = annotationRepo.exportToMarkdown(loaded.title, loaded.author, annotations)
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                cm?.setPrimaryClip(ClipData.newPlainText("阅读书摘", md))
                                showToast("已复制 Markdown 书摘")
                            },
                            failedChapters = failedChapters,
                            onEditChapters = if (loaded.online != null) null else ({
                                scope.launch { drawerState.close() }
                                showChapterOrderEditor = true
                            })
                        )
                    } else {
                        Box(Modifier.fillMaxSize())
                    }
                }
            }
        ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(palette.background)
                .paperTexture(palette.effectiveTexture, palette.isDark)
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(
                        top = safeInsets.top,
                        bottom = safeInsets.bottom,
                        start = safeInsets.start,
                        end = safeInsets.end
                    )
            ) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    if (readerMode) {
                        val activeStream = streamIndex
                        if (activeStream == null) {
                            Box(Modifier.fillMaxSize())
                        } else {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .onSizeChanged { scrollViewportHeightPx = it.height }
                                .pointerInput(Unit) { detectTapGestures(onTap = { showTools = !showTools }) },
                            contentPadding = PaddingValues(horizontal = settings.horizontalMarginDp.dp, vertical = 18.dp)
                        ) {
                            items(activeStream.items, key = { it.key }) { item ->
                                when (item) {
                                    is StreamItem.MissingImageBanner -> {
                                        Text(
                                            "⚠ 本书缺少 ${item.missingCount} 张图片，已保留缺图占位",
                                            color = MaterialTheme.colorScheme.error,
                                            fontSize = 12.sp,
                                            modifier = Modifier.padding(bottom = 16.dp)
                                        )
                                    }
                                    is StreamItem.ChapterHeader -> {
                                        Column(Modifier.fillMaxWidth().padding(top = if (item.chapterIndex == 0) 8.dp else 28.dp, bottom = 22.dp)) {
                                            if (item.chapterIndex == activeStream.range.first && item.chapterIndex > 0) {
                                                val before = item.chapterIndex - 1
                                                ReaderChapterBoundary(
                                                    before, true, false, failedChapters[before], colors,
                                                    loaded.online?.url(before), onOpenWeb
                                                ) { scope.launch { goTo(before, toEnd = true) } }
                                            }
                                            if (item.chapterIndex > 0) {
                                                HorizontalDivider(
                                                    Modifier.padding(bottom = 24.dp),
                                                    color = colors.text.copy(alpha = 0.12f)
                                                )
                                            }
                                            Text(
                                                item.title,
                                                Modifier.fillMaxWidth(),
                                                style = bodyStyle.copy(
                                                    fontSize = (settings.fontSize + 4).sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            )
                                        }
                                    }
                                    is StreamItem.ContentBlock -> {
                                        val skipTitle = if (item.localBlockIndex == 0 && item.block.kind == BlockKind.HEADING) {
                                            loaded.chapters.getOrNull(item.chapterIndex)?.title
                                        } else null
                                        val hl = highlightMap[item.chapterIndex to item.localBlockIndex]
                                        val isPulsed = pulsedLocation == (item.chapterIndex to item.localBlockIndex)
                                        val isSpeaking = ttsActiveForBook &&
                                            ttsState.chapterIndex == item.chapterIndex &&
                                            ttsState.localBlockIndex == item.localBlockIndex
                                        val sentenceHighlightRange = if (isSpeaking && ttsState.activeRawCharEnd > ttsState.activeRawCharStart) {
                                            ttsState.activeRawCharStart until ttsState.activeRawCharEnd
                                        } else null
                                        val remainingHighlightRange = if (sentenceHighlightRange != null) {
                                            val cursor = ttsState.spokenRawCharCursor.coerceIn(ttsState.activeRawCharStart, ttsState.activeRawCharEnd)
                                            if (cursor < ttsState.activeRawCharEnd) cursor until ttsState.activeRawCharEnd else IntRange.EMPTY
                                        } else null
                                        ReaderBlock(
                                            chapter = item.chapterIndex,
                                            block = item.block,
                                            book = loaded,
                                            settings = settings,
                                            colors = colors,
                                            isDark = palette.isDark,
                                            bodyStyle = bodyStyle,
                                            blockCache = blockCache,
                                            skipIfHeadingMatches = skipTitle,
                                            highlight = hl,
                                            isPulsed = isPulsed,
                                            isTtsSpeaking = isSpeaking,
                                            ttsHighlightRange = sentenceHighlightRange,
                                            ttsRemainingRange = remainingHighlightRange,
                                            onBodyTap = { showTools = !showTools },
                                            onBodyLongPress = { blkText ->
                                                selectedBlockTarget = SelectedBlockTarget(
                                                    chapterIndex = item.chapterIndex,
                                                    localBlockIndex = item.localBlockIndex,
                                                    chapterTitle = loaded.chapters.getOrNull(item.chapterIndex)?.title.orEmpty(),
                                                    text = blkText
                                                )
                                            },
                                            onNoteBadgeClick = { blkText ->
                                                selectedBlockTarget = SelectedBlockTarget(
                                                    chapterIndex = item.chapterIndex,
                                                    localBlockIndex = item.localBlockIndex,
                                                    chapterTitle = loaded.chapters.getOrNull(item.chapterIndex)?.title.orEmpty(),
                                                    text = blkText
                                                )
                                            },
                                            onImage = { path, _ -> openImageLightbox(item.chapterIndex, path) }
                                        )
                                    }
                                    is StreamItem.ChapterEnd -> {
                                        Text(
                                            when {
                                                !item.isLastChapter -> "—— 本章完 ——"
                                                loaded.online != null -> "—— 已读至最新章 ——"
                                                else -> "—— 全书完 ——"
                                            },
                                            Modifier.fillMaxWidth().padding(vertical = 20.dp),
                                            textAlign = TextAlign.Center,
                                            fontSize = 12.sp,
                                            color = colors.secondary
                                        )
                                        if (item.chapterIndex == activeStream.range.last && !item.isLastChapter) {
                                            val next = item.chapterIndex + 1
                                            ReaderChapterBoundary(
                                                next, false, prefetching == next, failedChapters[next], colors,
                                                loaded.online?.url(next), onOpenWeb
                                            ) { scope.launch { goTo(next) } }
                                        }
                                    }
                                }
                            }
                        }
                        }
                    } else {
                        var pagerLeftInRootPx by remember { mutableFloatStateOf(0f) }
                        BoxWithConstraints(
                            Modifier
                                .fillMaxSize()
                                .onGloballyPositioned { coords ->
                                    pagerLeftInRootPx = coords.positionInRoot().x
                                }
                        ) {
                            val pagerWidthPx = with(LocalDensity.current) { maxWidth.toPx() }
                            val skipLeadingHeading = chapterBlocks.firstOrNull()?.kind == BlockKind.HEADING
                            var pageGroupsState by remember(loaded.id, chapterBlocks, chapterIndex) {
                                mutableStateOf<List<List<PageSlice>>?>(null)
                            }
                            LaunchedEffect(
                                loaded.id,
                                chapterBlocks,
                                chapterIndex,
                                settings.fontSize,
                                settings.lineSpacing,
                                settings.paragraphSpacingDp,
                                settings.horizontalMarginDp,
                                maxWidth,
                                maxHeight,
                                skipLeadingHeading
                            ) {
                                paginatedPagerReady = false
                                val sourceFile = loaded.source(chapterIndex)
                                val initialJumpToEnd = pagerJumpToEnd
                                val initialTargetBlock = currentBlock
                                val initialTtsCharOffset = pendingTtsCharOffset
                                val computed = withContext(Dispatchers.IO) {
                                    val pages = paginateChapterSlices(
                                        blocks = chapterBlocks,
                                        fontSizeSp = settings.fontSize,
                                        lineSpacing = settings.lineSpacing,
                                        viewportHeightDp = maxHeight.value,
                                        viewportWidthDp = maxWidth.value,
                                        paragraphSpacingDp = settings.paragraphSpacingDp,
                                        horizontalMarginDp = settings.horizontalMarginDp,
                                        skipLeadingHeading = skipLeadingHeading,
                                        readBlockText = { block ->
                                            blockCache.getIfPresent(block)
                                                ?: readerBlockTextOrEmpty(sourceFile, block).also {
                                                    blockCache.put(block, it)
                                                }
                                        }
                                    )
                                    // 预热目标首屏及相邻页（±1页）文本缓存，避免 HorizontalPager 挂载后二次重排
                                    if (pages.isNotEmpty()) {
                                        val liveTts = ReaderTtsManager.state.value
                                        val liveTtsForBook = liveTts.active && liveTts.bookId == loaded.id
                                        val approxTarget = resolvePaginatedRestoreTargetPage(
                                            pageCount = pages.size,
                                            pagerJumpToEnd = initialJumpToEnd,
                                            ttsActiveForBook = liveTtsForBook,
                                            ttsAutoFollowEnabled = ttsAutoFollowEnabled,
                                            currentChapterIndex = chapterIndex,
                                            ttsChapterIndex = liveTts.chapterIndex,
                                            ttsLocalBlockIndex = liveTts.localBlockIndex,
                                            ttsCharOffset = maxOf(liveTts.activeRawCharStart, liveTts.spokenRawCharCursor),
                                            currentBlock = initialTargetBlock,
                                            pendingCharOffset = initialTtsCharOffset,
                                            currentPageCharStart = currentPageCharStart,
                                            findPageByBlockAndChar = { blk, ch -> pageIndexForBlockAndChar(pages, blk, ch) },
                                            findPageByBlock = { blk -> pageIndexForBlockSlices(pages, blk) }
                                        )
                                        val fromPage = (approxTarget - 1).coerceAtLeast(0)
                                        val toPage = (approxTarget + 1).coerceAtMost(pages.lastIndex)
                                        for (p in fromPage..toPage) {
                                            for (slice in pages[p]) {
                                                val b = chapterBlocks.getOrNull(slice.localBlockIndex) ?: continue
                                                if (b.kind != BlockKind.RULE && b.kind != BlockKind.IMAGE && blockCache.getIfPresent(b) == null) {
                                                    blockCache.put(b, readerBlockTextOrEmpty(sourceFile, b))
                                                }
                                            }
                                        }
                                    }
                                    pages
                                }
                                pageGroupsState = computed
                                currentPageGroupsSnapshot = computed
                                currentPageGroupsChapter = chapterIndex
                            }

                            val pageGroups = pageGroupsState
                            if (pageGroups == null) {
                                Box(Modifier.fillMaxSize())
                            } else {
                            val contentPageCount = pageGroups.size.coerceAtLeast(1)
                            val pagerState = key(loaded.id, chapterIndex, contentPageCount) {
                                val initial = resolvePaginatedRestoreTargetPage(
                                    pageCount = contentPageCount,
                                    pagerJumpToEnd = pagerJumpToEnd,
                                    ttsActiveForBook = ttsActiveForBook,
                                    ttsAutoFollowEnabled = ttsAutoFollowEnabled,
                                    currentChapterIndex = chapterIndex,
                                    ttsChapterIndex = ttsState.chapterIndex,
                                    ttsLocalBlockIndex = ttsState.localBlockIndex,
                                    ttsCharOffset = maxOf(ttsState.activeRawCharStart, ttsState.spokenRawCharCursor),
                                    currentBlock = currentBlock,
                                    pendingCharOffset = pendingTtsCharOffset,
                                    currentPageCharStart = currentPageCharStart,
                                    findPageByBlockAndChar = { blk, ch -> pageIndexForBlockAndChar(pageGroups, blk, ch) },
                                    findPageByBlock = { blk -> pageIndexForBlockSlices(pageGroups, blk) }
                                )
                                rememberPagerState(initialPage = initial) { contentPageCount }
                            }
                            var pagerReady by remember(loaded.id, chapterIndex, contentPageCount) { mutableStateOf(false) }
                            var activePagerJumpJob by remember(loaded.id, chapterIndex, contentPageCount) { mutableStateOf<Job?>(null) }
                            var programmaticJumpGen by remember(loaded.id, chapterIndex, contentPageCount) { mutableLongStateOf(0L) }
                            val isPagerDragged by pagerState.interactionSource.collectIsDraggedAsState()

                            LaunchedEffect(isPagerDragged, pagerState.currentPage, ttsActiveForBook, chapterIndex, contentPageCount) {
                                if (isPagerDragged && ttsActiveForBook) {
                                    val ttsChar = maxOf(ttsState.activeRawCharStart, ttsState.spokenRawCharCursor).coerceAtLeast(0)
                                    val ttsPage = if (chapterIndex == ttsState.chapterIndex) {
                                        pageIndexForBlockAndChar(pageGroups, ttsState.localBlockIndex, ttsChar)
                                            .coerceIn(0, contentPageCount - 1)
                                    } else -1
                                    if (pagerState.currentPage != ttsPage) {
                                        programmaticPagerTargetPage = -1
                                        ttsAutoFollowEnabled = false
                                    }
                                }
                            }

                            fun handlePagerTapZone(zone: TapZone, centerAction: (() -> Unit)? = null) {
                                when (zone) {
                                    TapZone.CENTER -> {
                                        if (centerAction != null) centerAction()
                                        else showTools = !showTools
                                    }
                                    TapZone.PREVIOUS -> {
                                        showTools = false
                                        programmaticPagerTargetPage = -1
                                        scope.launch {
                                            if (pagerState.currentPage > 0) {
                                                val destPage = pagerState.currentPage - 1
                                                if (ttsActiveForBook) {
                                                    val ttsChar = maxOf(ttsState.activeRawCharStart, ttsState.spokenRawCharCursor).coerceAtLeast(0)
                                                    val ttsPage = if (chapterIndex == ttsState.chapterIndex) {
                                                        pageIndexForBlockAndChar(pageGroups, ttsState.localBlockIndex, ttsChar)
                                                            .coerceIn(0, contentPageCount - 1)
                                                    } else -1
                                                    ttsAutoFollowEnabled = resolveFollowAfterUserNavigation(
                                                        ttsActiveForBook = true,
                                                        isUserAtTtsPosition = (chapterIndex == ttsState.chapterIndex && destPage == ttsPage)
                                                    )
                                                }
                                                pagerState.animateScrollToPage(destPage)
                                            } else if (chapterIndex > 0) {
                                                goTo(chapterIndex - 1, toEnd = true)
                                            }
                                        }
                                    }
                                    TapZone.NEXT -> {
                                        showTools = false
                                        programmaticPagerTargetPage = -1
                                        scope.launch {
                                            if (pagerState.currentPage < contentPageCount - 1) {
                                                val destPage = pagerState.currentPage + 1
                                                if (ttsActiveForBook) {
                                                    val ttsChar = maxOf(ttsState.activeRawCharStart, ttsState.spokenRawCharCursor).coerceAtLeast(0)
                                                    val ttsPage = if (chapterIndex == ttsState.chapterIndex) {
                                                        pageIndexForBlockAndChar(pageGroups, ttsState.localBlockIndex, ttsChar)
                                                            .coerceIn(0, contentPageCount - 1)
                                                    } else -1
                                                    ttsAutoFollowEnabled = resolveFollowAfterUserNavigation(
                                                        ttsActiveForBook = true,
                                                        isUserAtTtsPosition = (chapterIndex == ttsState.chapterIndex && destPage == ttsPage)
                                                    )
                                                }
                                                pagerState.animateScrollToPage(destPage)
                                            } else if (chapterIndex < loaded.chapters.lastIndex) {
                                                goTo(chapterIndex + 1, toEnd = false)
                                            }
                                        }
                                    }
                                }
                            }

                            fun syncCurrentPageSliceMeta(pageIdx: Int) {
                                val slices = pageGroups.getOrNull(pageIdx).orEmpty()
                                val first = slices.firstOrNull()
                                val last = slices.lastOrNull()
                                currentPageCharStart = first?.charStart?.coerceAtLeast(0) ?: 0
                                currentPageBlockEnd = last?.localBlockIndex ?: currentBlock
                                currentPageCharEnd = if (first != null && first.charEnd >= 0) first.charEnd else Int.MAX_VALUE
                            }

                            LaunchedEffect(loaded.id, chapterIndex, contentPageCount, restored, pagerJumpNonce) {
                                if (!restored) return@LaunchedEffect
                                val jumpToEndNow = pagerJumpToEnd
                                val pendingCharNow = pendingTtsCharOffset
                                fun resolveLiveTarget(): Int {
                                    val liveTts = ReaderTtsManager.state.value
                                    val liveTtsForBook = liveTts.active && liveTts.bookId == loaded.id
                                    return resolvePaginatedRestoreTargetPage(
                                        pageCount = contentPageCount,
                                        pagerJumpToEnd = jumpToEndNow,
                                        ttsActiveForBook = liveTtsForBook,
                                        ttsAutoFollowEnabled = ttsAutoFollowEnabled,
                                        currentChapterIndex = chapterIndex,
                                        ttsChapterIndex = liveTts.chapterIndex,
                                        ttsLocalBlockIndex = liveTts.localBlockIndex,
                                        ttsCharOffset = maxOf(liveTts.activeRawCharStart, liveTts.spokenRawCharCursor),
                                        currentBlock = currentBlock,
                                        pendingCharOffset = pendingCharNow,
                                        currentPageCharStart = currentPageCharStart,
                                        findPageByBlockAndChar = { blk, ch -> pageIndexForBlockAndChar(pageGroups, blk, ch) },
                                        findPageByBlock = { blk -> pageIndexForBlockSlices(pageGroups, blk) }
                                    )
                                }
                                val initialTargetPage = resolveLiveTarget()
                                if (pagerReady && pagerState.currentPage == initialTargetPage) {
                                    if (jumpToEndNow) pagerJumpToEnd = false
                                    if (pendingCharNow >= 0 && !(ttsActiveForBook && ttsAutoFollowEnabled && chapterIndex == ttsState.chapterIndex)) {
                                        pendingTtsCharOffset = -1
                                    }
                                    currentPaginatedPage = initialTargetPage
                                    paginatedPageCounter = "${initialTargetPage + 1}/$contentPageCount 页"
                                    syncCurrentPageSliceMeta(initialTargetPage)
                                    paginatedPagerReady = true
                                    return@LaunchedEffect
                                }
                                pagerReady = false
                                paginatedPagerReady = false
                                snapshotFlow { pagerState.layoutInfo.visiblePagesInfo.size }.first { it > 0 }
                                // 布局完成后再次以实时 ttsState 重算目标页：防止后台挂起期间听书已前进多页，醒来仍滚回旧页/章首
                                val finalTargetPage = resolveLiveTarget()
                                if (jumpToEndNow) pagerJumpToEnd = false
                                if (pendingCharNow >= 0 && !(ttsActiveForBook && ttsAutoFollowEnabled && chapterIndex == ttsState.chapterIndex)) {
                                    pendingTtsCharOffset = -1
                                }
                                if (pagerState.currentPage != finalTargetPage) {
                                    pagerState.scrollToPage(finalTargetPage)
                                }
                                val activePage = pagerState.currentPage.coerceIn(0, contentPageCount - 1)
                                currentPaginatedPage = activePage
                                val liveTtsAfter = ReaderTtsManager.state.value
                                val anchoredToLiveTts = liveTtsAfter.active &&
                                    liveTtsAfter.bookId == loaded.id &&
                                    ttsAutoFollowEnabled &&
                                    chapterIndex == liveTtsAfter.chapterIndex
                                if (anchoredToLiveTts) {
                                    val safeBlk = liveTtsAfter.localBlockIndex.coerceIn(0, chapterBlocks.lastIndex.coerceAtLeast(0))
                                    currentBlock = safeBlk
                                    currentOffset = 0
                                    latestPercent = readerWeightedProgressPercent(loaded.chapters, chapterIndex, chapterBlocks, safeBlk, loaded.online != null)
                                } else {
                                    val pageFirstBlock = firstBlockOfPageSlices(pageGroups, activePage)
                                    if (pageFirstBlock != null) {
                                        currentBlock = pageFirstBlock
                                        currentOffset = 0
                                        latestPercent = readerWeightedProgressPercent(loaded.chapters, chapterIndex, chapterBlocks, pageFirstBlock, loaded.online != null)
                                    }
                                }
                                paginatedPageCounter = "${activePage + 1}/$contentPageCount 页"
                                syncCurrentPageSliceMeta(activePage)
                                if (ttsActiveForBook && !isProgrammaticTtsJump && !ttsAutoFollowEnabled && chapterIndex == ttsState.chapterIndex) {
                                    val ttsChar = maxOf(ttsState.activeRawCharStart, ttsState.spokenRawCharCursor).coerceAtLeast(0)
                                    val ttsPage = pageIndexForBlockAndChar(pageGroups, ttsState.localBlockIndex, ttsChar)
                                        .coerceIn(0, contentPageCount - 1)
                                    if (activePage == ttsPage) {
                                        ttsAutoFollowEnabled = true
                                    }
                                }
                                pagerReady = true
                                paginatedPagerReady = true
                            }

                            DisposableEffect(loaded.id, chapterIndex, contentPageCount, pagerState) {
                                activePageTurnHandler = { isNext ->
                                    handlePagerTapZone(if (isNext) TapZone.NEXT else TapZone.PREVIOUS)
                                }
                                activePagerJumpHandler = { targetPage, forceImmediate ->
                                    val safeTarget = targetPage.coerceIn(0, contentPageCount - 1)
                                    activePagerJumpJob?.cancel()
                                    val myGen = ++programmaticJumpGen
                                    activePagerJumpJob = scope.launch {
                                        if (isPagerDragged) return@launch
                                        if (pagerState.currentPage == safeTarget) {
                                            currentPaginatedPage = safeTarget
                                            val landedBlock = firstBlockOfPageSlices(pageGroups, safeTarget)
                                            if (landedBlock != null) {
                                                currentBlock = landedBlock
                                                currentOffset = 0
                                            }
                                            syncCurrentPageSliceMeta(safeTarget)
                                            paginatedPageCounter = "${safeTarget + 1}/$contentPageCount 页"
                                            return@launch
                                        }
                                        programmaticPagerTargetPage = safeTarget
                                        isProgrammaticTtsJump = true
                                        try {
                                            val immediate = forceImmediate || shouldUseImmediatePagerJump(
                                                isReaderForeground = isReaderForeground,
                                                currentPage = pagerState.currentPage,
                                                targetPage = safeTarget
                                            )
                                            if (immediate) {
                                                pagerState.scrollToPage(safeTarget)
                                            } else {
                                                pagerState.animateScrollToPage(safeTarget)
                                            }
                                            val landedPage = pagerState.currentPage.coerceIn(0, contentPageCount - 1)
                                            currentPaginatedPage = landedPage
                                            val landedBlock = firstBlockOfPageSlices(pageGroups, landedPage)
                                            if (landedBlock != null) {
                                                currentBlock = landedBlock
                                                currentOffset = 0
                                                latestPercent = readerWeightedProgressPercent(
                                                    loaded.chapters,
                                                    chapterIndex,
                                                    chapterBlocks,
                                                    landedBlock, loaded.online != null
                                                )
                                            }
                                            syncCurrentPageSliceMeta(landedPage)
                                            paginatedPageCounter = "${landedPage + 1}/$contentPageCount 页"
                                        } finally {
                                            if (programmaticJumpGen == myGen) {
                                                isProgrammaticTtsJump = false
                                            }
                                        }
                                    }
                                }
                                onDispose {
                                    activePagerJumpJob?.cancel()
                                    activePagerJumpJob = null
                                    activePageTurnHandler = null
                                    activePagerJumpHandler = null
                                    paginatedPagerReady = false
                                }
                            }

                            LaunchedEffect(pagerState, loaded.id, chapterIndex, contentPageCount, restored, pagerReady) {
                                if (!restored || !pagerReady) return@LaunchedEffect
                                scheduleSave()
                                snapshotFlow { pagerState.settledPage }.drop(1).collect { settled ->
                                    if (settled in 0 until contentPageCount) {
                                        currentPaginatedPage = settled
                                        val firstBlock = firstBlockOfPageSlices(pageGroups, settled) ?: 0
                                        currentBlock = firstBlock
                                        currentOffset = 0
                                        syncCurrentPageSliceMeta(settled)
                                        if (settled == programmaticPagerTargetPage) {
                                            programmaticPagerTargetPage = -1
                                        } else if (ttsActiveForBook && !isProgrammaticTtsJump) {
                                            val ttsChar = maxOf(ttsState.activeRawCharStart, ttsState.spokenRawCharCursor).coerceAtLeast(0)
                                            val ttsPage = if (chapterIndex == ttsState.chapterIndex) {
                                                pageIndexForBlockAndChar(pageGroups, ttsState.localBlockIndex, ttsChar)
                                                    .coerceIn(0, contentPageCount - 1)
                                            } else -1
                                            val atTts = isUserViewingTtsPosition(
                                                readerMode = false,
                                                currentChapterIndex = chapterIndex,
                                                ttsChapterIndex = ttsState.chapterIndex,
                                                currentPaginatedPage = settled,
                                                ttsPaginatedPage = ttsPage,
                                                isTtsItemVisibleInScroll = false
                                            )
                                            ttsAutoFollowEnabled = resolveFollowAfterUserNavigation(
                                                ttsActiveForBook = true,
                                                isUserAtTtsPosition = atTts
                                            )
                                        }
                                        latestPercent = readerWeightedProgressPercent(
                                            loaded.chapters,
                                            chapterIndex,
                                            chapterBlocks,
                                            firstBlock, loaded.online != null
                                        )
                                        paginatedPageCounter = "${settled + 1}/$contentPageCount 页"
                                        scope.launch(Dispatchers.IO) {
                                            val source = loaded.source(chapter.index)
                                            val fromP = (settled - 1).coerceAtLeast(0)
                                            val toP = (settled + 1).coerceAtMost(pageGroups.lastIndex)
                                            for (p in fromP..toP) {
                                                for (slice in pageGroups[p]) {
                                                    val b = chapterBlocks.getOrNull(slice.localBlockIndex) ?: continue
                                                    if (b.kind != BlockKind.RULE && b.kind != BlockKind.IMAGE && blockCache.getIfPresent(b) == null) {
                                                        blockCache.put(b, readerBlockTextOrEmpty(source, b))
                                                    }
                                                }
                                            }
                                        }
                                        scheduleSave()
                                    }
                                }
                            }

                            HorizontalPager(
                                state = pagerState,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .pointerInput(chapterIndex, contentPageCount) {
                                        detectTapGestures { offset ->
                                            handlePagerTapZone(resolveTapZone(offset.x, size.width.toFloat()))
                                        }
                                    },
                                contentPadding = PaddingValues(0.dp)
                            ) { page ->
                                val group = pageGroups.getOrNull(page).orEmpty()
                                val isSingleImage = group.size == 1 && chapterBlocks.getOrNull(group[0].localBlockIndex)?.kind == BlockKind.IMAGE
                                val isBookLastPage = chapterIndex == loaded.chapters.lastIndex && page == contentPageCount - 1
                                Column(
                                    Modifier
                                        .fillMaxSize()
                                        .padding(horizontal = settings.horizontalMarginDp.dp, vertical = 14.dp),
                                    verticalArrangement = if (isSingleImage) Arrangement.Center else Arrangement.Top
                                ) {
                                    if (page == 0) {
                                        Text(
                                            chapter.title,
                                            Modifier.fillMaxWidth().padding(bottom = 18.dp, top = 4.dp),
                                            style = bodyStyle.copy(
                                                fontSize = (settings.fontSize + 4).sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        )
                                        if (loaded.missingImages.isNotEmpty() && chapterIndex == 0) {
                                            Text(
                                                "⚠ 本书缺少 ${loaded.missingImages.size} 张图片，已保留缺图占位",
                                                color = MaterialTheme.colorScheme.error,
                                                fontSize = 12.sp,
                                                modifier = Modifier.padding(bottom = 12.dp)
                                            )
                                        }
                                    }
                                    if (group.isEmpty()) {
                                        Text("本章暂无内容", color = colors.secondary, modifier = Modifier.padding(top = 24.dp))
                                    } else {
                                        for (slice in group) {
                                            val block = chapterBlocks.getOrNull(slice.localBlockIndex) ?: continue
                                            val skipTitle = if (slice.localBlockIndex == 0 && block.kind == BlockKind.HEADING) chapter.title else null
                                            val hl = highlightMap[chapterIndex to slice.localBlockIndex]
                                            val isPulsed = pulsedLocation == (chapterIndex to slice.localBlockIndex)
                                            val isSpeaking = ttsActiveForBook &&
                                                ttsState.chapterIndex == chapterIndex &&
                                                ttsState.localBlockIndex == slice.localBlockIndex
                                            val sentenceHighlightRange = if (isSpeaking && ttsState.activeRawCharEnd > ttsState.activeRawCharStart) {
                                                ttsState.activeRawCharStart until ttsState.activeRawCharEnd
                                            } else null
                                            val remainingHighlightRange = if (sentenceHighlightRange != null) {
                                                val cursor = ttsState.spokenRawCharCursor.coerceIn(ttsState.activeRawCharStart, ttsState.activeRawCharEnd)
                                                if (cursor < ttsState.activeRawCharEnd) cursor until ttsState.activeRawCharEnd else IntRange.EMPTY
                                            } else null
                                            ReaderBlock(
                                                chapter = chapterIndex,
                                                block = block,
                                                book = loaded,
                                                settings = settings,
                                                colors = colors,
                                                isDark = palette.isDark,
                                                bodyStyle = bodyStyle,
                                                blockCache = blockCache,
                                                slice = slice,
                                                skipIfHeadingMatches = skipTitle,
                                                highlight = hl,
                                                isPulsed = isPulsed,
                                                isTtsSpeaking = isSpeaking,
                                                ttsHighlightRange = sentenceHighlightRange,
                                                ttsRemainingRange = remainingHighlightRange,
                                                pagerViewportWidthPx = pagerWidthPx,
                                                pagerLeftInRootPx = pagerLeftInRootPx,
                                                onBodyZoneTap = { zone -> handlePagerTapZone(zone) },
                                                onBodyLongPress = { blkText ->
                                                    selectedBlockTarget = SelectedBlockTarget(
                                                        chapterIndex = chapterIndex,
                                                        localBlockIndex = slice.localBlockIndex,
                                                        chapterTitle = chapter.title,
                                                        text = blkText
                                                    )
                                                },
                                                onNoteBadgeClick = { blkText ->
                                                    selectedBlockTarget = SelectedBlockTarget(
                                                        chapterIndex = chapterIndex,
                                                        localBlockIndex = slice.localBlockIndex,
                                                        chapterTitle = chapter.title,
                                                        text = blkText
                                                    )
                                                },
                                                onImage = { path, _ -> openImageLightbox(chapterIndex, path) },
                                                onImageZoneClick = { zone, path, _ ->
                                                    handlePagerTapZone(zone) {
                                                        openImageLightbox(chapterIndex, path)
                                                    }
                                                }
                                            )
                                        }
                                    }
                                    if (isBookLastPage) {
                                        Spacer(Modifier.weight(1f, fill = false))
                                        Column(
                                            Modifier.fillMaxWidth().padding(top = 18.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally
                                        ) {
                                            Text(if (loaded.online == null) "—— 全书完 ——" else "—— 已读至最新章 ——", color = colors.secondary, fontSize = 12.sp)
                                            TextButton(onClick = { exitReader() }) {
                                                Text("返回书库")
                                            }
                                        }
                                    }
                                }
                            }
                            }
                        }
                    }
                }

                // Dedicated compact footer bar: Time & Battery | Chapter & Page | Total % & Chapter ETA
                // 控制栏/底部 Dock 呼出时淡出隐藏，严格维持 30.dp 固定高度与 ΔY = 0px 安全区，杜绝正文重新分页与 Dock 压字
                val animationsEnabled = rememberAnimationsEnabled()
                val footerAlphaState = animateFloatAsState(
                    targetValue = if (showTools) 0f else 1f,
                    animationSpec = tween(durationMillis = if (animationsEnabled) 160 else 0),
                    label = "readerFooterAlpha"
                )
                val charOffsetForEta = if (ttsActiveForBook && ttsState.chapterIndex == chapterIndex && ttsState.localBlockIndex == currentBlock) {
                    ttsState.activeRawCharStart
                } else if (!readerMode) {
                    currentPageCharStart
                } else 0
                val remainingChapterChars = computeChapterRemainingChars(
                    prefixSums = chapterCharPrefixSums,
                    localBlockIndex = currentBlock,
                    charOffsetInBlock = charOffsetForEta
                )
                val remainingChapterMinutes = estimateChapterRemainingMinutes(
                    remainingChars = remainingChapterChars,
                    isTtsActive = ttsActiveForBook,
                    speechRate = ttsState.speechRate
                )
                val leftFooterText = if (batteryPercent != null) {
                    "$currentTimeText · $batteryPercent%"
                } else {
                    currentTimeText
                }
                val rightFooterText = "${(latestPercent * 100).toInt()}% · ${formatChapterRemainingEstimate(remainingChapterMinutes)}"
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(30.dp)
                        .padding(horizontal = 20.dp)
                        .graphicsLayer { alpha = footerAlphaState.value },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        leftFooterText,
                        color = colors.secondary,
                        fontSize = 11.sp,
                        maxLines = 1,
                        softWrap = false
                    )
                    val centerStatus = if (readerMode) {
                        "${chapter.title} · ${chapterIndex + 1}/${loaded.chapters.size} 章"
                    } else {
                        val pagePart = paginatedPageCounter.ifBlank { "${chapterIndex + 1}/${loaded.chapters.size} 章" }
                        "${chapter.title} · $pagePart"
                    }
                    Text(
                        centerStatus,
                        color = colors.secondary,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
                    )
                    Text(
                        rightFooterText,
                        color = colors.secondary,
                        fontSize = 11.sp,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            // 1.6.0 模块 4：阅读器轻提示横幅弹簧浮现与柔和淡出
            val animationsEnabled = rememberAnimationsEnabled()
            var lastToastText by remember(bookId) { mutableStateOf<String?>(null) }
            if (syncToast != null) lastToastText = syncToast
            AnimatedVisibility(
                visible = syncToast != null,
                enter = if (animationsEnabled) {
                    slideInVertically(
                        animationSpec = spring(
                            dampingRatio = 0.82f,
                            stiffness = 460f,
                            visibilityThreshold = IntOffset.VisibilityThreshold
                        )
                    ) { -it / 2 } + fadeIn(tween(MotionTokens.MICRO_MS, easing = MotionTokens.PaperEase))
                } else EnterTransition.None,
                exit = if (animationsEnabled) {
                    slideOutVertically(
                        animationSpec = tween(MotionTokens.MICRO_MS, easing = MotionTokens.PaperEase)
                    ) { -it / 2 } + fadeOut(tween(MotionTokens.MICRO_MS, easing = MotionTokens.PaperEase))
                } else ExitTransition.None,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(
                        top = safeInsets.top + 12.dp,
                        start = safeInsets.start + 24.dp,
                        end = safeInsets.end + 24.dp
                    )
            ) {
                lastToastText?.let { toastText ->
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = colors.accent,
                        shadowElevation = 4.dp
                    ) {
                        Text(
                            toastText,
                            color = palette.onAccent,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // 1.2.0 / 1.6.0 极简全幅顶栏（MotionTokens.PaperEase 阻尼滑入滑出，遵循系统动画缩放无障碍设置，ΔY = 0px）
            AnimatedVisibility(
                visible = showTools,
                enter = if (animationsEnabled) {
                    slideInVertically(tween(MotionTokens.STANDARD_MS, easing = MotionTokens.PaperEase)) { -it } +
                        fadeIn(tween(MotionTokens.MICRO_MS + 40, easing = MotionTokens.PaperEase))
                } else EnterTransition.None,
                exit = if (animationsEnabled) {
                    slideOutVertically(tween(MotionTokens.MICRO_MS + 40, easing = MotionTokens.PaperEase)) { -it } +
                        fadeOut(tween(MotionTokens.MICRO_MS, easing = MotionTokens.PaperEase))
                } else ExitTransition.None,
                modifier = Modifier.align(Alignment.TopCenter)
            ) {
                val backInteraction = remember { MutableInteractionSource() }
                val backPressed by backInteraction.collectIsPressedAsState()
                val topSearchInteraction = remember { MutableInteractionSource() }
                val topSearchPressed by topSearchInteraction.collectIsPressedAsState()
                val topBookmarkInteraction = remember { MutableInteractionSource() }
                val isBookmarkedHere = annotations.hasBookmark(chapterIndex, currentBlock)
                var bookmarkPulseNonce by remember { mutableIntStateOf(0) }
                val bookmarkPulseScale = remember { Animatable(1f) }
                LaunchedEffect(bookmarkPulseNonce) {
                    if (bookmarkPulseNonce == 0) return@LaunchedEffect
                    if (!animationsEnabled) {
                        bookmarkPulseScale.snapTo(1f)
                        return@LaunchedEffect
                    }
                    bookmarkPulseScale.snapTo(0.88f)
                    bookmarkPulseScale.animateTo(
                        targetValue = 1.22f,
                        animationSpec = tween(durationMillis = 120, easing = MotionTokens.PaperEase)
                    )
                    bookmarkPulseScale.animateTo(
                        targetValue = 1f,
                        animationSpec = MotionTokens.TactileSpring
                    )
                }
                Surface(color = colors.background, shadowElevation = 2.dp) {
                    Column {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(
                                    top = safeInsets.top,
                                    start = safeInsets.start,
                                    end = safeInsets.end
                                )
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = { exitReader() },
                                interactionSource = backInteraction,
                                modifier = Modifier.pressDamping(backInteraction, pressedScale = 0.92f)
                            ) {
                                AppIcon(AppIconToken.ARROW_BACK, "返回书库", active = backPressed)
                            }
                            Column(Modifier.weight(1f)) {
                                Text(
                                    loaded.title,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 15.sp,
                                    color = colors.text
                                )
                                Text(
                                    chapter.title,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = colors.secondary
                                )
                            }
                            IconButton(
                                onClick = {
                                    showTools = false
                                    showQuickThemeStrip = false
                                    showSearchSheet = true
                                },
                                interactionSource = topSearchInteraction,
                                modifier = Modifier.pressDamping(topSearchInteraction, pressedScale = 0.92f)
                            ) {
                                AppIcon(AppIconToken.SEARCH, "书内搜索", active = topSearchPressed || showSearchSheet)
                            }
                            IconButton(
                                onClick = {
                                    scope.launch {
                                        val targetBlk = chapterBlocks.getOrNull(currentBlock)
                                        val rawExcerpt = if (targetBlk != null) {
                                            blockCache.getIfPresent(targetBlk)
                                                ?: runCatching { repo.text(loaded, targetBlk) }.getOrDefault("")
                                        } else ""
                                        val excerpt = stripMarkdownForSpeech(rawExcerpt)
                                        val (updated, added) = annotationRepo.toggleBookmark(
                                            bookId = loaded.id,
                                            chapterIndex = chapterIndex,
                                            localBlockIndex = currentBlock,
                                            chapterTitle = chapter.title,
                                            excerpt = excerpt
                                        )
                                        annotations = updated
                                        bookmarkPulseNonce++
                                        showToast(if (added) "已添加书签" else "已取消书签")
                                    }
                                },
                                interactionSource = topBookmarkInteraction,
                                modifier = Modifier.pressDamping(topBookmarkInteraction, pressedScale = 0.92f)
                            ) {
                                AppIcon(
                                    token = if (isBookmarkedHere) AppIconToken.BOOKMARK_FILLED else AppIconToken.BOOKMARK,
                                    contentDescription = if (isBookmarkedHere) "取消书签" else "添加书签",
                                    tint = if (isBookmarkedHere) colors.accent else null,
                                    modifier = Modifier.graphicsLayer {
                                        val s = bookmarkPulseScale.value
                                        scaleX = s
                                        scaleY = s
                                    }
                                )
                            }
                        }
                        HorizontalDivider(thickness = 1.dp, color = colors.line)
                    }
                }
            }

            // 1.2.0 底部居中收束悬浮胶囊 Dock（适配手势导航安全区 + 窄屏按钮不折行）
            var sliderDragging by remember(chapterIndex) { mutableStateOf(false) }
            var sliderDraft by remember(chapterIndex) { mutableFloatStateOf(chapterIndex.toFloat()) }
            val maxChap = (loaded.chapters.size - 1).coerceAtLeast(1)
            val previewIdx = if (sliderDragging) sliderDraft.roundToInt().coerceIn(0, loaded.chapters.lastIndex) else chapterIndex
            val previewChapter = loaded.chapters.getOrNull(previewIdx)

            AnimatedVisibility(
                visible = showTools,
                enter = if (animationsEnabled) {
                    slideInVertically(tween(MotionTokens.STANDARD_MS, easing = MotionTokens.PaperEase)) { it } +
                        fadeIn(tween(MotionTokens.MICRO_MS + 40, easing = MotionTokens.PaperEase))
                } else EnterTransition.None,
                exit = if (animationsEnabled) {
                    slideOutVertically(tween(MotionTokens.MICRO_MS + 40, easing = MotionTokens.PaperEase)) { it } +
                        fadeOut(tween(MotionTokens.MICRO_MS, easing = MotionTokens.PaperEase))
                } else ExitTransition.None,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            bottom = safeInsets.bottom + 10.dp,
                            start = safeInsets.start,
                            end = safeInsets.end
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (sliderDragging && previewChapter != null) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = palette.navBg,
                            border = BorderStroke(1.dp, colors.line),
                            shadowElevation = 6.dp,
                            modifier = Modifier.padding(bottom = 8.dp, start = 24.dp, end = 24.dp)
                        ) {
                            val previewPct = if (loaded.chapters.size <= 1) 100 else ((previewIdx + 1) * 100 / loaded.chapters.size)
                            Text(
                                "${previewChapter.title} · $previewPct%",
                                color = colors.text,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                            )
                        }
                    }
                    AnimatedVisibility(
                        visible = showQuickThemeStrip,
                        enter = if (animationsEnabled) {
                            fadeIn(tween(MotionTokens.MICRO_MS + 40, easing = MotionTokens.PaperEase)) +
                                scaleIn(initialScale = 0.96f, animationSpec = tween(MotionTokens.MICRO_MS + 40, easing = MotionTokens.PaperEase))
                        } else EnterTransition.None,
                        exit = if (animationsEnabled) {
                            fadeOut(tween(MotionTokens.MICRO_MS, easing = MotionTokens.PaperEase)) +
                                scaleOut(targetScale = 0.96f, animationSpec = tween(MotionTokens.MICRO_MS, easing = MotionTokens.PaperEase))
                        } else ExitTransition.None
                    ) {
                        ReaderQuickThemeStrip(
                            settings = settings,
                            palette = palette,
                            lastLightTheme = lastLightTheme,
                            lastDarkTheme = lastDarkTheme,
                            onSelectTheme = { nextTheme ->
                                if (palette.isDark) lastDarkTheme = settings.theme else lastLightTheme = settings.theme
                                settings.updateTheme(nextTheme)
                            },
                            onApplyCustom = { slot ->
                                settings.applyCustomTheme(slot)
                            },
                            onOpenStudio = {
                                showQuickThemeStrip = false
                                showTools = false
                                showAppearanceSheet = true
                            }
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = colors.background,
                        border = BorderStroke(1.dp, colors.line),
                        shadowElevation = 8.dp,
                        modifier = Modifier
                            .widthIn(max = 440.dp)
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 4.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                TextButton(
                                    onClick = { scope.launch { goTo(chapterIndex - 1) } },
                                    enabled = chapterIndex > 0,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text("上一章", fontSize = 12.sp, maxLines = 1, softWrap = false)
                                }
                                Slider(
                                    value = if (sliderDragging) sliderDraft else chapterIndex.toFloat(),
                                    onValueChange = {
                                        sliderDragging = true
                                        sliderDraft = it
                                    },
                                    onValueChangeFinished = {
                                        val target = sliderDraft.roundToInt().coerceIn(0, loaded.chapters.lastIndex)
                                        sliderDragging = false
                                        scope.launch { goTo(target) }
                                    },
                                    valueRange = 0f..maxChap.toFloat(),
                                    enabled = loaded.chapters.size > 1,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    onClick = { scope.launch { goTo(chapterIndex + 1) } },
                                    enabled = chapterIndex < loaded.chapters.lastIndex,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text("下一章", fontSize = 12.sp, maxLines = 1, softWrap = false)
                                }
                            }
                            HorizontalDivider(thickness = 1.dp, color = colors.line)
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                                horizontalArrangement = Arrangement.SpaceEvenly
                            ) {
                                val dockTocInteraction = remember { MutableInteractionSource() }
                                val dockTocPressed by dockTocInteraction.collectIsPressedAsState()
                                val dockTtsInteraction = remember { MutableInteractionSource() }
                                val dockPaletteInteraction = remember { MutableInteractionSource() }
                                val dockPalettePressed by dockPaletteInteraction.collectIsPressedAsState()
                                val dockTypoInteraction = remember { MutableInteractionSource() }
                                val dockTypoPressed by dockTypoInteraction.collectIsPressedAsState()

                                TextButton(
                                    onClick = { openCatalogDrawer() },
                                    interactionSource = dockTocInteraction,
                                    modifier = Modifier.pressDamping(dockTocInteraction, pressedScale = 0.94f),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        AppIcon(AppIconToken.TOC, contentDescription = null, size = 19.dp, active = dockTocPressed || drawerState.isOpen)
                                        Text("目录", fontSize = 11.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                                TextButton(
                                    onClick = { requestAndStartTts() },
                                    interactionSource = dockTtsInteraction,
                                    modifier = Modifier.pressDamping(dockTtsInteraction, pressedScale = 0.94f),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        AppIcon(
                                            AppIconToken.HEADPHONES,
                                            contentDescription = null,
                                            size = 19.dp,
                                            tint = if (ttsActiveForBook) colors.accent else null
                                        )
                                        Text(
                                            if (ttsActiveForBook && ttsState.isPlaying) "听书中" else "听书",
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis,
                                            color = if (ttsActiveForBook) colors.accent else colors.text
                                        )
                                    }
                                }
                                TextButton(
                                    onClick = { showQuickThemeStrip = !showQuickThemeStrip },
                                    interactionSource = dockPaletteInteraction,
                                    modifier = Modifier.pressDamping(dockPaletteInteraction, pressedScale = 0.94f),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        AppIcon(
                                            AppIconToken.PALETTE,
                                            contentDescription = null,
                                            size = 19.dp,
                                            tint = if (showQuickThemeStrip) colors.accent else null,
                                            active = showQuickThemeStrip || dockPalettePressed
                                        )
                                        Text(
                                            settings.theme.displayName,
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis,
                                            color = if (showQuickThemeStrip) colors.accent else colors.text
                                        )
                                    }
                                }
                                TextButton(
                                    onClick = { showQuickThemeStrip = false; showSettings = true },
                                    interactionSource = dockTypoInteraction,
                                    modifier = Modifier.pressDamping(dockTypoInteraction, pressedScale = 0.94f),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        AppIcon(AppIconToken.TYPOGRAPHY, contentDescription = null, size = 19.dp, active = dockTypoPressed || showSettings)
                                        Text("排版", fontSize = 11.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 听书悬浮播控条 + 1.7.1 解锁跟随双向快捷胶囊（绝对定位浮层，严格维持阅读器正文 ΔY = 0px）
            AnimatedVisibility(
                visible = ttsActiveForBook && !showTools,
                enter = if (animationsEnabled) {
                    slideInVertically(tween(MotionTokens.STANDARD_MS, easing = MotionTokens.PaperEase)) { it } +
                        fadeIn(tween(MotionTokens.MICRO_MS + 40, easing = MotionTokens.PaperEase))
                } else EnterTransition.None,
                exit = if (animationsEnabled) {
                    slideOutVertically(tween(MotionTokens.MICRO_MS + 40, easing = MotionTokens.PaperEase)) { it } +
                        fadeOut(tween(MotionTokens.MICRO_MS, easing = MotionTokens.PaperEase))
                } else ExitTransition.None,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            bottom = safeInsets.bottom + 34.dp,
                            start = safeInsets.start + 14.dp,
                            end = safeInsets.end + 14.dp
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AnimatedVisibility(
                        visible = shouldShowTtsFollowDetachedBar(
                            ttsActiveForBook = ttsActiveForBook,
                            autoFollowEnabled = ttsAutoFollowEnabled,
                            showTools = showTools
                        ),
                        enter = if (animationsEnabled) {
                            slideInVertically(tween(MotionTokens.MICRO_MS + 40, easing = MotionTokens.PaperEase)) { it / 2 } +
                                fadeIn(tween(MotionTokens.MICRO_MS, easing = MotionTokens.PaperEase))
                        } else EnterTransition.None,
                        exit = if (animationsEnabled) {
                            slideOutVertically(tween(MotionTokens.MICRO_MS, easing = MotionTokens.PaperEase)) { it / 2 } +
                                fadeOut(tween(MotionTokens.MICRO_MS, easing = MotionTokens.PaperEase))
                        } else ExitTransition.None
                    ) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = colors.surface,
                            border = BorderStroke(1.dp, colors.line),
                            shadowElevation = 5.dp
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .clickable(onClick = ::returnToTtsPosition)
                                        .padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    AppIcon(
                                        token = AppIconToken.HEADPHONES,
                                        contentDescription = null,
                                        size = 13.dp,
                                        tint = colors.accent
                                    )
                                    Text(
                                        text = "回到朗读处",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = colors.accent,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .width(1.dp)
                                        .height(14.dp)
                                        .background(colors.line)
                                )
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .clickable(onClick = ::startTtsFromCurrentView)
                                        .padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    AppIcon(
                                        token = AppIconToken.PLAY,
                                        contentDescription = null,
                                        size = 13.dp,
                                        tint = colors.text
                                    )
                                    Text(
                                        text = "从本页开听",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = colors.text,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }
                    if (ttsActiveForBook) {
                        ttsState.waitingChapter?.let { waiting ->
                            ReaderTtsChapterNotice(
                                waiting, ttsState.isPlaying, ttsState.chapterError,
                                loaded.online?.url(waiting), colors, onOpenWeb
                            ) { ReaderTtsManager.resume() }
                        }
                    }
                    ReaderTtsFloatingBar(
                        state = ttsState,
                        expanded = ttsBarExpanded,
                        colors = colors,
                        btnStyle = btnStyle,
                        onToggleExpand = { ttsBarExpanded = !ttsBarExpanded },
                        onTogglePlayPause = { ReaderTtsManager.togglePlayPause() },
                        onPrevSentence = { ReaderTtsManager.previousSentence() },
                        onNextSentence = { ReaderTtsManager.nextSentence() },
                        onPrevChapter = { ReaderTtsManager.previousChapter() },
                        onNextChapter = { ReaderTtsManager.nextChapter() },
                        onOpenOptions = { showTtsOptionsSheet = true },
                        onStop = { ReaderTtsManager.stop() }
                    )
                }
            }

            if (showSettings) {
                val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
                ModalBottomSheet(
                    onDismissRequest = { showSettings = false },
                    sheetState = sheetState,
                    containerColor = colors.background,
                    scrimColor = Color.Black.copy(alpha = 0.25f)
                ) {
                    val sheetView = LocalView.current
                    LaunchedEffect(palette.isDark, sheetView) {
                        (sheetView.parent as? DialogWindowProvider)?.window?.let { dialogWindow ->
                            val ctrl = WindowCompat.getInsetsController(dialogWindow, sheetView)
                            ctrl.isAppearanceLightStatusBars = !palette.isDark
                            ctrl.isAppearanceLightNavigationBars = !palette.isDark
                        }
                    }
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 24.dp, vertical = 8.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("阅读设置", Modifier.weight(1f), fontSize = 19.sp, fontWeight = FontWeight.Bold, color = colors.text)
                            TextButton(onClick = { showSettings = false }) { Text("完成") }
                        }
                        // 1.5.0 阅读器独立亮度行（亮度图标 + Slider + 跟随系统开关）
                        val followSystemBrightness = settings.readerBrightness < 0f
                        val sliderBrightness = if (followSystemBrightness) 0.55f else settings.readerBrightness
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AppIcon(AppIconToken.BRIGHTNESS, contentDescription = "屏幕亮度", size = 20.dp, tint = colors.accent)
                            Slider(
                                value = sliderBrightness,
                                onValueChange = { settings.updateReaderBrightness(it) },
                                valueRange = 0.05f..1.0f,
                                modifier = Modifier.weight(1f)
                            )
                            Text("跟随系统", fontSize = 12.sp, color = colors.secondary, maxLines = 1, softWrap = false)
                            Switch(
                                checked = followSystemBrightness,
                                onCheckedChange = { follow ->
                                    settings.updateReaderBrightness(if (follow) -1f else sliderBrightness)
                                },
                                colors = appSwitchColors(colors)
                            )
                        }
                        HorizontalDivider(thickness = 1.dp, color = colors.line)
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("阅读模式", Modifier.weight(1f), color = colors.text)
                            ReadingModeSegmentedControl(
                                scrollMode = readerMode,
                                onSelect = { next ->
                                    if (next != readerMode) {
                                        scope.launch {
                                            pendingSave?.cancelAndJoin()
                                            runCatching { saveSnapshotNow() }
                                            onModeChange(next)
                                            if (next) scrollSyncNonce++
                                        }
                                    }
                                },
                                modifier = Modifier.width(210.dp)
                            )
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("字号", Modifier.weight(1f), color = colors.text)
                            IconButton(onClick = { settings.font(-1) }, enabled = canDecreaseFontSize(settings.fontSize)) {
                                AppIcon(AppIconToken.REMOVE, "减小字号", size = 20.dp)
                            }
                            Text("${settings.fontSize}sp", Modifier.width(56.dp), textAlign = TextAlign.Center, color = colors.text)
                            IconButton(onClick = { settings.font(1) }, enabled = canIncreaseFontSize(settings.fontSize)) {
                                AppIcon(AppIconToken.ADD, "增大字号", size = 20.dp)
                            }
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("行距", Modifier.weight(1f), color = colors.text)
                            IconButton(onClick = { settings.spacing(-0.1f) }, enabled = canDecreaseLineSpacing(settings.lineSpacing)) {
                                AppIcon(AppIconToken.REMOVE, "减小行距", size = 20.dp)
                            }
                            Text("%.1f".format(settings.lineSpacing), Modifier.width(56.dp), textAlign = TextAlign.Center, color = colors.text)
                            IconButton(onClick = { settings.spacing(0.1f) }, enabled = canIncreaseLineSpacing(settings.lineSpacing)) {
                                AppIcon(AppIconToken.ADD, "增大行距", size = 20.dp)
                            }
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("段距", Modifier.weight(1f), color = colors.text)
                            IconButton(onClick = { settings.paragraphSpacing(-4) }, enabled = canDecreaseParagraphSpacing(settings.paragraphSpacingDp)) {
                                AppIcon(AppIconToken.REMOVE, "减小段距", size = 20.dp)
                            }
                            Text("${settings.paragraphSpacingDp}dp", Modifier.width(56.dp), textAlign = TextAlign.Center, color = colors.text)
                            IconButton(onClick = { settings.paragraphSpacing(4) }, enabled = canIncreaseParagraphSpacing(settings.paragraphSpacingDp)) {
                                AppIcon(AppIconToken.ADD, "增大段距", size = 20.dp)
                            }
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("首行缩进", Modifier.weight(1f), color = colors.text)
                            Switch(settings.firstLineIndent, settings::updateFirstLineIndent, colors = appSwitchColors(colors))
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(16 to "紧凑边距", 22 to "标准边距", 30 to "宽松边距").forEach { (dp, label) ->
                                FilterChip(
                                    selected = settings.horizontalMarginDp == dp,
                                    onClick = { settings.updateHorizontalMargin(dp) },
                                    shape = chipShape(btnStyle),
                                    modifier = Modifier.weight(1f).height(44.dp),
                                    label = { Text(label, fontSize = 12.sp, maxLines = 1) }
                                )
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("sans" to "默认无衬线", "serif" to "衬线宋体").forEach { (key, label) ->
                                FilterChip(
                                    selected = settings.fontFamily == key,
                                    onClick = { settings.updateFontFamily(key) },
                                    shape = chipShape(btnStyle),
                                    modifier = Modifier.weight(1f).height(44.dp),
                                    label = { Text(label, maxLines = 1) }
                                )
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(ThemeMode.DAY, ThemeMode.EYE, ThemeMode.NIGHT, ThemeMode.OLED).forEach { mode ->
                                FilterChip(
                                    selected = settings.theme == mode,
                                    onClick = { settings.updateTheme(mode) },
                                    shape = chipShape(btnStyle),
                                    modifier = Modifier.weight(1f).height(44.dp),
                                    label = {
                                        Text(
                                            mode.displayName,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis,
                                            textAlign = TextAlign.Center,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                showSettings = false
                                showAppearanceSheet = true
                            },
                            shape = buttonShape(btnStyle),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            AppIcon(AppIconToken.PALETTE, null, size = 18.dp, tint = colors.accent)
                            Spacer(Modifier.width(6.dp))
                            Text("展开全部 8 套主题、自由配色与纸纹定制")
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("屏幕常亮", Modifier.weight(1f), color = colors.text)
                            Switch(settings.keepAwake, settings::setAwake, colors = appSwitchColors(colors))
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("音量键翻页", Modifier.weight(1f), color = colors.text)
                            Switch(settings.volumeKeyPaging, settings::updateVolumeKeyPaging, colors = appSwitchColors(colors))
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("沉浸式全屏阅读", Modifier.weight(1f), color = colors.text)
                            Switch(settings.immersiveMode, settings::updateImmersiveMode, colors = appSwitchColors(colors))
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                }
            }

            if (showAppearanceSheet) {
                val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
                ModalBottomSheet(
                    onDismissRequest = { showAppearanceSheet = false },
                    sheetState = sheetState,
                    containerColor = palette.surface,
                    scrimColor = Color.Black.copy(alpha = 0.14f)
                ) {
                    val sheetView = LocalView.current
                    LaunchedEffect(palette.isDark, sheetView) {
                        (sheetView.parent as? DialogWindowProvider)?.window?.let { dialogWindow ->
                            val ctrl = WindowCompat.getInsetsController(dialogWindow, sheetView)
                            ctrl.isAppearanceLightStatusBars = !palette.isDark
                            ctrl.isAppearanceLightNavigationBars = !palette.isDark
                        }
                    }
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 20.dp, vertical = 6.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("外观与自由配色", Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = colors.text)
                            TextButton(onClick = { showAppearanceSheet = false }) { Text("完成") }
                        }
                        AppearanceStudioContent(settings = settings, isSheet = true)
                        Spacer(Modifier.height(16.dp))
                    }
                }
            }

            if (showSearchSheet) {
                ReaderSearchBottomSheet(
                    book = loaded,
                    colors = colors,
                    isDark = palette.isDark,
                    btnStyle = btnStyle,
                    onDismiss = { showSearchSheet = false },
                    onJumpToHit = { targetCh, targetBlk ->
                        showSearchSheet = false
                        scope.launch {
                            goTo(targetCh, toEnd = false, targetBlock = targetBlk)
                            pulsedLocation = targetCh to targetBlk
                        }
                    }
                )
            }

            selectedBlockTarget?.let { target ->
                val existingHl = highlightMap[target.chapterIndex to target.localBlockIndex]
                val bookmarked = annotations.hasBookmark(target.chapterIndex, target.localBlockIndex)
                ParagraphAnnotationBottomSheet(
                    target = target,
                    existingHighlight = existingHl,
                    isBookmarked = bookmarked,
                    colors = colors,
                    isDark = palette.isDark,
                    btnStyle = btnStyle,
                    onDismiss = { selectedBlockTarget = null },
                    onSaveHighlight = { color, note ->
                        scope.launch {
                            annotations = annotationRepo.upsertHighlight(
                                bookId = loaded.id,
                                chapterIndex = target.chapterIndex,
                                localBlockIndex = target.localBlockIndex,
                                chapterTitle = target.chapterTitle,
                                excerpt = stripMarkdownForSpeech(target.text),
                                color = color,
                                note = note
                            )
                            selectedBlockTarget = null
                            showToast(if (note.isNotBlank()) "已保存划线与批注" else "已划线标记")
                        }
                    },
                    onClearHighlight = {
                        scope.launch {
                            annotations = annotationRepo.removeHighlight(loaded.id, target.chapterIndex, target.localBlockIndex)
                            selectedBlockTarget = null
                            showToast("已清除划线")
                        }
                    },
                    onToggleBookmark = {
                        scope.launch {
                            val (updated, added) = annotationRepo.toggleBookmark(
                                bookId = loaded.id,
                                chapterIndex = target.chapterIndex,
                                localBlockIndex = target.localBlockIndex,
                                chapterTitle = target.chapterTitle,
                                excerpt = stripMarkdownForSpeech(target.text)
                            )
                            annotations = updated
                            showToast(if (added) "已添加书签" else "已取消书签")
                        }
                    },
                    onCopyText = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("段落内容", stripMarkdownForSpeech(target.text)))
                        selectedBlockTarget = null
                        showToast("已复制段落")
                    },
                    onStartTtsFromHere = {
                        val ch = target.chapterIndex
                        val blk = target.localBlockIndex
                        selectedBlockTarget = null
                        requestAndStartTts(explicitTarget = Triple(ch, blk, 0))
                    }
                )
            }

            if (showTtsOptionsSheet) {
                TtsOptionsBottomSheet(
                    state = ttsState,
                    colors = colors,
                    isDark = palette.isDark,
                    btnStyle = btnStyle,
                    onDismiss = { showTtsOptionsSheet = false },
                    onRateChange = { rate ->
                        settings.updateTtsSpeechRate(rate)
                        ReaderTtsManager.setSpeechRate(rate)
                    },
                    onPitchChange = { pitch ->
                        settings.updateTtsPitch(pitch)
                        ReaderTtsManager.setPitch(pitch)
                    },
                    onSleepOptionChange = { opt ->
                        ReaderTtsManager.setSleepOption(opt)
                    },
                    onVoiceChange = { voiceName ->
                        settings.updateTtsVoiceName(voiceName)
                        ReaderTtsManager.setVoice(voiceName)
                    }
                )
            }
        }
        }

        if (showChapterOrderEditor) {
            ChapterOrderEditorDialog(
                bookTitle = loaded.title,
                chapters = loaded.chapters,
                currentChapterIndex = chapterIndex,
                colors = colors,
                isDark = palette.isDark,
                btnStyle = btnStyle,
                onDismiss = { showChapterOrderEditor = false },
                onSave = { edits ->
                    runCatching {
                        // 先落盘当前页阅读进度再执行目录重映射，确保重排后原地停留在原章节新索引
                        pendingSave?.cancel()
                        val (snapCh, snapBlk, offsets) = captureCurrentProgressTriple()
                        val snapBlocks = sliceChapterBlocks(loaded.chapters, loaded.blocks, snapCh)
                        val curPercent = readerWeightedProgressPercent(loaded.chapters, snapCh, snapBlocks, snapBlk, loaded.online != null)
                        val curAnchor = snapBlocks.getOrNull(snapBlk)?.let { blk ->
                            blockCache.getIfPresent(blk) ?: readerBlockTextOrEmpty(loaded.source(blk.chapter), blk)
                        }?.trim()?.take(120).orEmpty()
                        repo.saveProgress(
                            bookId = loaded.id,
                            chapterIndex = snapCh,
                            percent = curPercent,
                            anchor = curAnchor,
                            scroll = snapBlk,
                            offset = offsets.first,
                            charOffset = offsets.second
                        )
                        ReaderTtsManager.stopIfActiveForBook(loaded.id)
                        val res = repo.applyChapterEdits(loaded.id, edits)
                        val updatedAnn = annotationRepo.remapChapters(
                            bookId = loaded.id,
                            oldToNewMap = res.oldToNewChapterMap,
                            newTitlesByNewIndex = res.newTitlesByNewIndex
                        )
                        ReaderTtsManager.stopAndRemapChaptersIfNeeded(loaded.id, res.oldToNewChapterMap, context)
                        blockCache.clear()
                        bookContentRevision++
                        loadState = Pair(false, res.book)
                        annotations = updatedAnn
                        chapterIndex = res.book.chapterIndex.coerceIn(0, res.book.chapters.lastIndex)
                        currentBlock = res.book.scroll
                        currentOffset = res.book.offset
                        pendingTtsCharOffset = res.book.charOffset
                        latestPercent = res.book.percent.coerceIn(0f, 1f)
                        scrollSyncNonce++
                        pagerJumpNonce++
                        onBookModified()
                        showToast("目录已保存（共 ${res.book.chapters.size} 章）")
                    }
                },
                onResetDefault = {
                    runCatching {
                        pendingSave?.cancel()
                        val (snapCh, snapBlk, offsets) = captureCurrentProgressTriple()
                        val snapBlocks = sliceChapterBlocks(loaded.chapters, loaded.blocks, snapCh)
                        val curPercent = readerWeightedProgressPercent(loaded.chapters, snapCh, snapBlocks, snapBlk, loaded.online != null)
                        val curAnchor = snapBlocks.getOrNull(snapBlk)?.let { blk ->
                            blockCache.getIfPresent(blk) ?: readerBlockTextOrEmpty(loaded.source(blk.chapter), blk)
                        }?.trim()?.take(120).orEmpty()
                        repo.saveProgress(
                            bookId = loaded.id,
                            chapterIndex = snapCh,
                            percent = curPercent,
                            anchor = curAnchor,
                            scroll = snapBlk,
                            offset = offsets.first,
                            charOffset = offsets.second
                        )
                        ReaderTtsManager.stopIfActiveForBook(loaded.id)
                        val res = repo.resetChaptersToDefault(loaded.id)
                        val updatedAnn = annotationRepo.remapChapters(
                            bookId = loaded.id,
                            oldToNewMap = res.oldToNewChapterMap,
                            newTitlesByNewIndex = res.newTitlesByNewIndex
                        )
                        ReaderTtsManager.stopAndRemapChaptersIfNeeded(loaded.id, res.oldToNewChapterMap, context)
                        blockCache.clear()
                        bookContentRevision++
                        loadState = Pair(false, res.book)
                        annotations = updatedAnn
                        chapterIndex = res.book.chapterIndex.coerceIn(0, res.book.chapters.lastIndex)
                        currentBlock = res.book.scroll
                        currentOffset = res.book.offset
                        pendingTtsCharOffset = res.book.charOffset
                        latestPercent = res.book.percent.coerceIn(0f, 1f)
                        scrollSyncNonce++
                        pagerJumpNonce++
                        onBookModified()
                        showToast("已恢复默认目录顺序（共 ${res.book.chapters.size} 章）")
                    }
                }
            )
        }

        fullImageIndex?.let { imgIdx ->
            val illus = illustrationsState.orEmpty()
            if (illus.isNotEmpty()) {
                GalleryImageLightbox(
                    book = loaded,
                    illustrations = illus,
                    initialIndex = imgIdx.coerceIn(0, illus.lastIndex),
                    onDismiss = { fullImageIndex = null },
                    onJumpToChapter = { targetChapter, targetLocalBlock ->
                        scope.launch { goTo(targetChapter, toEnd = false, targetBlock = targetLocalBlock) }
                    }
                )
            }
        }
    }
}

private data class SelectedBlockTarget(
    val chapterIndex: Int,
    val localBlockIndex: Int,
    val chapterTitle: String,
    val text: String
)

@Composable
private fun ReaderBlock(
    chapter: Int,
    block: Block,
    book: Book,
    settings: ReaderSettings,
    colors: ReaderColors,
    isDark: Boolean = false,
    bodyStyle: TextStyle,
    blockCache: BlockTextCache? = null,
    slice: PageSlice? = null,
    skipIfHeadingMatches: String? = null,
    highlight: HighlightEntry? = null,
    isPulsed: Boolean = false,
    isTtsSpeaking: Boolean = false,
    ttsHighlightRange: IntRange? = null,
    ttsRemainingRange: IntRange? = null,
    pagerViewportWidthPx: Float = 0f,
    pagerLeftInRootPx: Float = 0f,
    onBodyTap: (() -> Unit)? = null,
    onBodyZoneTap: ((TapZone) -> Unit)? = null,
    onBodyLongPress: ((String) -> Unit)? = null,
    onNoteBadgeClick: ((String) -> Unit)? = null,
    onImage: (String, String) -> Unit,
    onImageZoneClick: ((TapZone, String, String) -> Unit)? = null
) {
    var text by remember(chapter, block.index, block.start, block.end, blockCache) {
        mutableStateOf(blockCache?.getIfPresent(block) ?: "")
    }
    LaunchedEffect(chapter, book.source(chapter).path, block.index, block.start, block.end, blockCache) {
        if (text.isEmpty() && block.kind != BlockKind.RULE && block.kind != BlockKind.IMAGE) {
            text = blockCache?.getOrLoad(block)
                ?: withContext(Dispatchers.IO) { readerBlockTextOrEmpty(book.source(chapter), block) }
            if (text.isEmpty()) {
                text = READER_BLOCK_READ_ERROR
            }
        }
    }
    val displayText = if (slice != null && text.isNotEmpty()) {
        val start = slice.charStart.coerceIn(0, text.length)
        val end = if (slice.charEnd < 0) text.length else slice.charEnd.coerceIn(start, text.length)
        text.substring(start, end)
    } else {
        text
    }
    val isFirstSlice = slice == null || slice.charStart == 0
    val codeBg = colors.accent.copy(alpha = 0.12f)

    // 搜索跳转脉冲高亮（约 1.2s 自动淡出；仅在 drawBehind 绘制阶段读取，零逐帧重组与零文字回流）
    val pulseAlpha = remember(chapter, block.index) { Animatable(0f) }
    LaunchedEffect(isPulsed) {
        if (isPulsed) {
            pulseAlpha.snapTo(0.30f)
            pulseAlpha.animateTo(0f, animationSpec = tween(durationMillis = 1200))
        } else if (pulseAlpha.value > 0f) {
            pulseAlpha.snapTo(0f)
        }
    }

    val supportsAnnotate = block.kind == BlockKind.PARAGRAPH || block.kind == BlockKind.QUOTE || block.kind == BlockKind.LIST_ITEM
    var blockLeftInRootPx by remember { mutableFloatStateOf(0f) }
    val latestText by rememberUpdatedState(text)
    val latestOnTap by rememberUpdatedState(onBodyTap)
    val latestOnZoneTap by rememberUpdatedState(onBodyZoneTap)
    val latestOnLongPress by rememberUpdatedState(onBodyLongPress)
    val latestPagerW by rememberUpdatedState(pagerViewportWidthPx)
    val latestPagerLeft by rememberUpdatedState(pagerLeftInRootPx)

    val annotateGestureModifier = if (supportsAnnotate && onBodyLongPress != null) {
        Modifier
            .onGloballyPositioned { coords ->
                blockLeftInRootPx = coords.positionInRoot().x
            }
            .pointerInput(chapter, block.index, slice?.charStart ?: 0) {
                detectTapGestures(
                    onTap = { localOffset ->
                        val zoneCb = latestOnZoneTap
                        if (zoneCb != null && latestPagerW > 0f) {
                            val xInPager = (blockLeftInRootPx - latestPagerLeft) + localOffset.x
                            zoneCb(resolveTapZone(xInPager, latestPagerW))
                        } else {
                            latestOnTap?.invoke()
                        }
                    },
                    onLongPress = {
                        val content = latestText.trim()
                        if (content.isNotEmpty() && content != READER_BLOCK_READ_ERROR) {
                            latestOnLongPress?.invoke(content)
                        }
                    }
                )
            }
    } else {
        Modifier
    }

    val highlightBgColor = when {
        highlight != null -> if (isDark) Color(highlight.color.darkBgArgb) else Color(highlight.color.lightBgArgb)
        else -> Color.Transparent
    }
    val ttsReadHighlightColor = colors.accent.copy(alpha = 0.12f)
    val ttsRemainingHighlightColor = colors.accent.copy(alpha = 0.26f)
    val sliceStartOffset = slice?.charStart ?: 0

    @Composable
    fun AnnotatableContainer(content: @Composable () -> Unit) {
        val showWrapper = highlightBgColor != Color.Transparent || (highlight != null && highlight.note.isNotBlank())
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(annotateGestureModifier)
                .drawBehind {
                    val a = pulseAlpha.value
                    if (a > 0.005f) {
                        val r = 8.dp.toPx()
                        drawRoundRect(
                            color = colors.accent.copy(alpha = a),
                            cornerRadius = CornerRadius(r, r)
                        )
                    }
                    // 1.7.0 听书左侧提示细线走 drawBehind 绘于页边距区：零水平内缩与零文字回流
                    if (isTtsSpeaking) {
                        val barW = 2.5.dp.toPx()
                        val barX = -8.dp.toPx()
                        val topY = 3.dp.toPx()
                        val barH = (size.height - 8.dp.toPx()).coerceAtLeast(12.dp.toPx())
                        drawRoundRect(
                            color = colors.accent.copy(alpha = 0.78f),
                            topLeft = Offset(barX, topY),
                            size = Size(barW, barH),
                            cornerRadius = CornerRadius(barW, barW)
                        )
                    }
                }
                .then(
                    if (showWrapper) {
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(highlightBgColor)
                    } else {
                        Modifier
                    }
                )
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = if (highlight != null) 6.dp else 0.dp)
            ) {
                content()
            }
            if (highlight != null && highlight.note.isNotBlank() && isFirstSlice) {
                Row(
                    modifier = Modifier
                        .padding(start = 6.dp, end = 6.dp, bottom = 6.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(highlight.color.accentBarArgb).copy(alpha = 0.16f))
                        .clickable { onNoteBadgeClick?.invoke(text) }
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    AppIcon(
                        token = AppIconToken.EDIT_NOTE,
                        contentDescription = "查看批注",
                        size = 13.dp,
                        tint = Color(highlight.color.accentBarArgb),
                        forceNeutral = true
                    )
                    Text(
                        text = highlight.note,
                        fontSize = 11.5.sp,
                        color = colors.text.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }

    when (block.kind) {
        BlockKind.HEADING -> {
            if (skipIfHeadingMatches != null && displayText.trim() == skipIfHeadingMatches.trim()) return
            if (displayText.isNotBlank()) {
                val headingText = remember(displayText) { MarkdownInlineParser.unescape(displayText) }
                Text(
                    headingText,
                    Modifier.padding(top = 16.dp, bottom = 16.dp),
                    style = bodyStyle.copy(fontWeight = FontWeight.Bold, fontSize = (settings.fontSize + 2).sp)
                )
            }
        }
        BlockKind.IMAGE -> {
            val path = block.imagePath
            if (path == null || !File(book.dir, path).isFile) {
                Surface(
                    Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    shape = RoundedCornerShape(8.dp),
                    color = colors.surface
                ) {
                    Text(
                        "⚠ 图片不可用：${block.imageAlt ?: path ?: "未知"}（${path ?: "路径无效"}）",
                        Modifier.padding(16.dp),
                        fontSize = 13.sp,
                        color = colors.secondary
                    )
                }
            } else {
                val altText = block.imageAlt ?: "插图"
                SampledImage(
                    file = File(book.dir, path),
                    alt = altText,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp).clip(RoundedCornerShape(6.dp)),
                    background = colors.background,
                    onClick = if (onImageZoneClick == null) ({ onImage(path, altText) }) else null,
                    onZoneClick = if (onImageZoneClick != null) ({ zone -> onImageZoneClick(zone, path, altText) }) else null
                )
            }
        }
        BlockKind.RULE -> HorizontalDivider(Modifier.padding(vertical = 20.dp), color = colors.text.copy(alpha = 0.15f))
        BlockKind.QUOTE -> {
            val quoteText = remember(displayText) { MarkdownInlineParser.stripQuotePrefix(displayText) }
            if (quoteText.isNotBlank()) {
                val parsedQuote = remember(quoteText, colors.accent, codeBg) {
                    MarkdownInlineParser.parse(quoteText, colors.accent, codeBg)
                }
                val highlightedQuote = remember(parsedQuote, text, displayText, sliceStartOffset, ttsHighlightRange, ttsRemainingRange, ttsReadHighlightColor, ttsRemainingHighlightColor) {
                    applyTtsSentenceHighlight(
                        base = parsedQuote,
                        rawFullText = text,
                        rawDisplayText = displayText,
                        sliceStart = sliceStartOffset,
                        ttsHighlightRange = ttsHighlightRange,
                        highlightColor = ttsReadHighlightColor,
                        ttsRemainingRange = ttsRemainingRange,
                        remainingHighlightColor = ttsRemainingHighlightColor
                    )
                }
                AnnotatableContainer {
                    Surface(color = colors.accent.copy(alpha = 0.08f), modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        Row(Modifier.fillMaxWidth()) {
                            Box(Modifier.width(3.dp).heightIn(min = 32.dp).background(colors.accent.copy(alpha = 0.7f)))
                            Text(
                                highlightedQuote,
                                Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                style = bodyStyle.copy(color = colors.secondary, lineBreak = LineBreak.Paragraph)
                            )
                        }
                    }
                }
            }
        }
        BlockKind.SUBHEADING -> {
            if (displayText.isNotBlank()) {
                val subheadingText = remember(displayText) { MarkdownInlineParser.unescape(displayText) }
                val highlightedSubheading = remember(subheadingText, text, displayText, sliceStartOffset, ttsHighlightRange, ttsRemainingRange, ttsReadHighlightColor, ttsRemainingHighlightColor) {
                    applyTtsSentenceHighlight(
                        base = AnnotatedString(subheadingText),
                        rawFullText = text,
                        rawDisplayText = displayText,
                        sliceStart = sliceStartOffset,
                        ttsHighlightRange = ttsHighlightRange,
                        highlightColor = ttsReadHighlightColor,
                        ttsRemainingRange = ttsRemainingRange,
                        remainingHighlightColor = ttsRemainingHighlightColor
                    )
                }
                Text(
                    highlightedSubheading,
                    Modifier.padding(top = 14.dp, bottom = 10.dp),
                    style = bodyStyle.copy(fontWeight = FontWeight.Bold, fontSize = (settings.fontSize + 2).sp)
                )
            }
        }
        BlockKind.LIST_ITEM -> {
            val itemText = remember(displayText) { MarkdownInlineParser.stripListPrefix(displayText) }
            val parsedItem = remember(itemText, colors.accent, codeBg) {
                MarkdownInlineParser.parse(itemText, colors.accent, codeBg)
            }
            val highlightedItem = remember(parsedItem, text, displayText, sliceStartOffset, ttsHighlightRange, ttsRemainingRange, ttsReadHighlightColor, ttsRemainingHighlightColor) {
                applyTtsSentenceHighlight(
                    base = parsedItem,
                    rawFullText = text,
                    rawDisplayText = displayText,
                    sliceStart = sliceStartOffset,
                    ttsHighlightRange = ttsHighlightRange,
                    highlightColor = ttsReadHighlightColor,
                    ttsRemainingRange = ttsRemainingRange,
                    remainingHighlightColor = ttsRemainingHighlightColor
                )
            }
            AnnotatableContainer {
                Row(Modifier.fillMaxWidth().padding(start = 10.dp, bottom = (settings.paragraphSpacingDp * 0.7f).dp)) {
                    Text("•  ", style = bodyStyle.copy(color = colors.accent, fontWeight = FontWeight.Bold))
                    Text(
                        highlightedItem,
                        Modifier.weight(1f),
                        style = bodyStyle.copy(lineBreak = LineBreak.Paragraph)
                    )
                }
            }
        }
        BlockKind.PARAGRAPH -> {
            val indent = if (MarkdownInlineParser.shouldApplyFirstLineIndent(displayText, block.kind, settings.firstLineIndent, isFirstSlice)) {
                TextIndent(firstLine = (settings.fontSize * 2).sp)
            } else {
                TextIndent.None
            }
            val parsedParagraph = remember(displayText, colors.accent, codeBg) {
                MarkdownInlineParser.parse(displayText, colors.accent, codeBg)
            }
            val highlightedParagraph = remember(parsedParagraph, text, displayText, sliceStartOffset, ttsHighlightRange, ttsRemainingRange, ttsReadHighlightColor, ttsRemainingHighlightColor) {
                applyTtsSentenceHighlight(
                    base = parsedParagraph,
                    rawFullText = text,
                    rawDisplayText = displayText,
                    sliceStart = sliceStartOffset,
                    ttsHighlightRange = ttsHighlightRange,
                    highlightColor = ttsReadHighlightColor,
                    ttsRemainingRange = ttsRemainingRange,
                    remainingHighlightColor = ttsRemainingHighlightColor
                )
            }
            AnnotatableContainer {
                Text(
                    highlightedParagraph,
                    Modifier.fillMaxWidth().padding(
                        top = if (highlight != null) 4.dp else 0.dp,
                        bottom = settings.paragraphSpacingDp.dp
                    ),
                    style = bodyStyle.copy(
                        textIndent = indent,
                        lineBreak = LineBreak.Paragraph
                    )
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderSearchBottomSheet(
    book: Book,
    colors: ReaderColors,
    isDark: Boolean,
    btnStyle: ButtonStyle,
    onDismiss: () -> Unit,
    onJumpToHit: (chapterIndex: Int, localBlockIndex: Int) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<BookSearchResult?>(null) }

    val snapshot = rememberSavedReaderBook(book)
    LaunchedEffect(snapshot, query) {
        val clean = query.trim()
        if (clean.isEmpty()) {
            searching = false
            result = null
            return@LaunchedEffect
        }
        searching = true
        result = null
        delay(300)
        result = BookSearchEngine.search(
            source = snapshot.source(),
            chapters = snapshot.chapters,
            blocks = snapshot.blocks,
            query = clean,
            chapterSource = if (snapshot.online != null) snapshot::source else null
        )
        searching = false
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        scrimColor = Color.Black.copy(alpha = 0.25f)
    ) {
        val sheetView = LocalView.current
        LaunchedEffect(isDark, sheetView) {
            (sheetView.parent as? DialogWindowProvider)?.window?.let { dialogWindow ->
                val ctrl = WindowCompat.getInsetsController(dialogWindow, sheetView)
                ctrl.isAppearanceLightStatusBars = !isDark
                ctrl.isAppearanceLightNavigationBars = !isDark
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.76f)
                .navigationBarsPadding()
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("书内全文搜索", Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = colors.text)
                TextButton(onClick = onDismiss) { Text("关闭") }
            }
            snapshot.online?.let { online ->
                val saved = online.local + online.saved.size
                Text("仅搜索已保存的 $saved / ${snapshot.chapters.size} 章", color = colors.secondary, fontSize = 13.sp)
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("输入关键词搜索正文", fontSize = 13.5.sp) },
                leadingIcon = { AppIcon(AppIconToken.SEARCH, null, size = 20.dp, tint = colors.secondary) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            AppIcon(AppIconToken.CLOSE, "清空", size = 18.dp, tint = colors.secondary)
                        }
                    }
                },
                singleLine = true,
                shape = inputShape(btnStyle)
            )
            if (searching) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            val currentResult = result
            if (currentResult != null) {
                val summary = if (currentResult.reachedLimit) {
                    "找到 ${currentResult.hits.size}+ 处匹配（显示前 ${BookSearchEngine.DEFAULT_MAX_HITS} 处）"
                } else {
                    "找到 ${currentResult.hits.size} 处匹配"
                }
                Text(summary, fontSize = 12.sp, color = colors.secondary)
                if (currentResult.hits.isEmpty()) {
                    Box(Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) {
                        Text("未找到包含「${currentResult.query}」的正文", color = colors.secondary, fontSize = 13.5.sp)
                    }
                } else {
                    val grouped = remember(currentResult) { currentResult.hits.groupBy { it.chapterIndex } }
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 16.dp)
                    ) {
                        grouped.forEach { (chIdx, chHits) ->
                            val chTitle = chHits.firstOrNull()?.chapterTitle ?: "第 ${chIdx + 1} 章"
                            item(key = "search-hdr-$chIdx") {
                                Text(
                                    text = "$chTitle（${chHits.size}）",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.accent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 6.dp)
                                )
                            }
                            items(chHits.size, key = { idx -> "hit-$chIdx-$idx" }) { idx ->
                                val hit = chHits[idx]
                                val annotated = remember(hit, colors.accent) {
                                    buildAnnotatedString {
                                        append(hit.snippet)
                                        val s = hit.matchStartInSnippet.coerceIn(0, hit.snippet.length)
                                        val e = hit.matchEndInSnippet.coerceIn(s, hit.snippet.length)
                                        if (e > s) {
                                            addStyle(
                                                SpanStyle(
                                                    color = colors.accent,
                                                    background = colors.accent.copy(alpha = 0.20f),
                                                    fontWeight = FontWeight.SemiBold
                                                ),
                                                start = s,
                                                end = e
                                            )
                                        }
                                    }
                                }
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = colors.background,
                                    border = BorderStroke(1.dp, colors.line),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onJumpToHit(hit.chapterIndex, hit.localBlockIndex) }
                                ) {
                                    Text(
                                        text = annotated,
                                        fontSize = 13.5.sp,
                                        lineHeight = 20.sp,
                                        color = colors.text,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            } else if (!searching) {
                Box(Modifier.fillMaxWidth().padding(vertical = 28.dp), contentAlignment = Alignment.Center) {
                    Text("输入关键词即可流式检索整本书正文", fontSize = 13.sp, color = colors.secondary)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ParagraphAnnotationBottomSheet(
    target: SelectedBlockTarget,
    existingHighlight: HighlightEntry?,
    isBookmarked: Boolean,
    colors: ReaderColors,
    isDark: Boolean,
    btnStyle: ButtonStyle,
    onDismiss: () -> Unit,
    onSaveHighlight: (HighlightColor, String) -> Unit,
    onClearHighlight: () -> Unit,
    onToggleBookmark: () -> Unit,
    onCopyText: () -> Unit,
    onStartTtsFromHere: () -> Unit
) {
    var chosenColor by remember(target) { mutableStateOf(existingHighlight?.color ?: HighlightColor.SAND) }
    var noteDraft by remember(target) { mutableStateOf(existingHighlight?.note ?: "") }
    var showNoteEditor by remember(target) { mutableStateOf(existingHighlight?.note?.isNotBlank() == true) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        scrimColor = Color.Black.copy(alpha = 0.25f)
    ) {
        val sheetView = LocalView.current
        LaunchedEffect(isDark, sheetView) {
            (sheetView.parent as? DialogWindowProvider)?.window?.let { dialogWindow ->
                val ctrl = WindowCompat.getInsetsController(dialogWindow, sheetView)
                ctrl.isAppearanceLightStatusBars = !isDark
                ctrl.isAppearanceLightNavigationBars = !isDark
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 22.dp, vertical = 6.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = stripMarkdownForSpeech(target.text),
                fontSize = 13.5.sp,
                lineHeight = 20.sp,
                color = colors.secondary,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )

            // 4 色莫兰迪高亮圆点 + 清除高亮
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                HighlightColor.entries.forEach { colorOption ->
                    val isSelected = chosenColor == colorOption
                    val dotColor = Color(colorOption.accentBarArgb)
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                            .border(
                                width = if (isSelected) 2.5.dp else 1.dp,
                                color = if (isSelected) colors.text else colors.line,
                                shape = CircleShape
                            )
                            .clickable {
                                chosenColor = colorOption
                                if (!showNoteEditor) {
                                    onSaveHighlight(colorOption, noteDraft)
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (isSelected) {
                            AppIcon(AppIconToken.CHECK, contentDescription = colorOption.displayName, size = 16.dp, tint = Color.White, forceNeutral = true)
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                if (existingHighlight != null) {
                    TextButton(onClick = onClearHighlight) {
                        Text("清除高亮", color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                    }
                }
            }

            if (showNoteEditor) {
                OutlinedTextField(
                    value = noteDraft,
                    onValueChange = { noteDraft = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("批注内容") },
                    placeholder = { Text("写下此刻的阅读想法…") },
                    minLines = 2,
                    maxLines = 5,
                    shape = inputShape(btnStyle)
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Button(
                        onClick = { onSaveHighlight(chosenColor, noteDraft) },
                        shape = buttonShape(btnStyle)
                    ) {
                        Text("保存划线与批注")
                    }
                }
            }

            HorizontalDivider(thickness = 1.dp, color = colors.line)

            OutlinedButton(
                onClick = onStartTtsFromHere,
                shape = buttonShape(btnStyle),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                AppIcon(AppIconToken.HEADPHONES, null, size = 17.dp, tint = colors.accent)
                Spacer(Modifier.width(6.dp))
                Text("从此处听书", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = colors.text)
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { showNoteEditor = !showNoteEditor },
                    shape = buttonShape(btnStyle),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    AppIcon(AppIconToken.EDIT_NOTE, null, size = 16.dp, tint = colors.accent)
                    Spacer(Modifier.width(4.dp))
                    Text(
                        if (existingHighlight?.note?.isNotBlank() == true) "改批注" else "写批注",
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = onToggleBookmark,
                    shape = buttonShape(btnStyle),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    AppIcon(if (isBookmarked) AppIconToken.BOOKMARK_FILLED else AppIconToken.BOOKMARK, null, size = 16.dp, tint = colors.accent)
                    Spacer(Modifier.width(4.dp))
                    Text(
                        if (isBookmarked) "取消书签" else "存书签",
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = onCopyText,
                    shape = buttonShape(btnStyle),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    AppIcon(AppIconToken.COPY, null, size = 16.dp, tint = colors.secondary, forceNeutral = true)
                    Spacer(Modifier.width(4.dp))
                    Text(
                        "复制",
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/** 独立作用域倒计时徽标：每秒仅刷新自身，绝不触发正文列表重组；暂停时冻结显示剩余时间。 */
@Composable
private fun TtsSleepCountdownBadge(
    sleepOption: TtsSleepOption,
    sleepDeadlineMs: Long,
    sleepRemainingPausedMs: Long,
    isPlaying: Boolean,
    colors: ReaderColors
) {
    if (sleepOption == TtsSleepOption.OFF) return
    if (sleepOption == TtsSleepOption.END_OF_CHAPTER) {
        Text(
            text = "本章后停",
            fontSize = 11.sp,
            color = colors.accent,
            maxLines = 1,
            softWrap = false
        )
        return
    }
    if (!isPlaying && sleepRemainingPausedMs > 0L) {
        Text(
            text = formatSleepCountdown(sleepRemainingPausedMs),
            fontSize = 11.sp,
            color = colors.secondary,
            maxLines = 1,
            softWrap = false
        )
        return
    }
    var remainingMs by remember(sleepDeadlineMs) {
        mutableLongStateOf(remainingSleepMillis(sleepDeadlineMs, System.currentTimeMillis()))
    }
    LaunchedEffect(sleepDeadlineMs) {
        while (sleepDeadlineMs > 0L) {
            val left = remainingSleepMillis(sleepDeadlineMs, System.currentTimeMillis())
            remainingMs = left
            if (left <= 0L) break
            delay(1000L)
        }
    }
    if (remainingMs > 0L) {
        Text(
            text = formatSleepCountdown(remainingMs),
            fontSize = 11.sp,
            color = colors.accent,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun ReaderTtsFloatingBar(
    state: TtsPlaybackState,
    expanded: Boolean,
    colors: ReaderColors,
    btnStyle: ButtonStyle,
    modifier: Modifier = Modifier,
    onToggleExpand: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onPrevSentence: () -> Unit,
    onNextSentence: () -> Unit,
    onPrevChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onOpenOptions: () -> Unit,
    onStop: () -> Unit
) {
    Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        if (!expanded) {
            val compactProgress = formatTtsSentenceProgress(state.sentenceIndex, state.sentenceCount, compact = true)
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = colors.surface,
                border = BorderStroke(1.dp, colors.line),
                shadowElevation = 5.dp
            ) {
                Row(
                    modifier = Modifier
                        .clickable(onClick = onToggleExpand)
                        .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AppIcon(AppIconToken.HEADPHONES, null, size = 15.dp, tint = colors.accent)
                    Text(
                        text = if (state.isPlaying) "朗读" else "暂停",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (state.isPlaying) colors.accent else colors.secondary,
                        maxLines = 1,
                        softWrap = false
                    )
                    if (state.chapterTitle.isNotBlank()) {
                        Text(
                            text = state.chapterTitle,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 120.dp)
                        )
                    }
                    if (compactProgress.isNotEmpty()) {
                        Text(
                            text = compactProgress,
                            fontSize = 11.sp,
                            color = colors.secondary,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    TtsSleepCountdownBadge(
                        sleepOption = state.sleepOption,
                        sleepDeadlineMs = state.sleepDeadlineMs,
                        sleepRemainingPausedMs = state.sleepRemainingPausedMs,
                        isPlaying = state.isPlaying,
                        colors = colors
                    )
                    IconButton(onClick = onTogglePlayPause, modifier = Modifier.size(28.dp)) {
                        AppIcon(
                            if (state.isPlaying) AppIconToken.PAUSE else AppIconToken.PLAY,
                            contentDescription = if (state.isPlaying) "暂停听书" else "继续听书",
                            size = 16.dp,
                            tint = colors.accent
                        )
                    }
                    IconButton(onClick = onStop, modifier = Modifier.size(26.dp)) {
                        AppIcon(AppIconToken.CLOSE, contentDescription = "退出听书", size = 14.dp, tint = colors.secondary, forceNeutral = true)
                    }
                }
            }
        } else {
            val expandedProgress = formatTtsSentenceProgress(state.sentenceIndex, state.sentenceCount, compact = false)
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = colors.surface,
                border = BorderStroke(1.dp, colors.line),
                shadowElevation = 8.dp,
                modifier = Modifier.widthIn(max = 440.dp).fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        AppIcon(AppIconToken.HEADPHONES, null, size = 17.dp, tint = colors.accent)
                        Text(
                            text = state.chapterTitle.ifBlank { "离线听书" },
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (expandedProgress.isNotEmpty()) {
                            Text(
                                text = expandedProgress,
                                fontSize = 11.sp,
                                color = colors.secondary,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                        TtsSleepCountdownBadge(
                            sleepOption = state.sleepOption,
                            sleepDeadlineMs = state.sleepDeadlineMs,
                            sleepRemainingPausedMs = state.sleepRemainingPausedMs,
                            isPlaying = state.isPlaying,
                            colors = colors
                        )
                        IconButton(onClick = onToggleExpand, modifier = Modifier.size(28.dp)) {
                            AppIcon(AppIconToken.EXPAND_MORE, contentDescription = "折叠播控条", size = 18.dp, tint = colors.secondary, forceNeutral = true)
                        }
                        IconButton(onClick = onStop, modifier = Modifier.size(28.dp)) {
                            AppIcon(AppIconToken.CLOSE, contentDescription = "退出听书", size = 17.dp, tint = colors.secondary, forceNeutral = true)
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            IconButton(onClick = onPrevChapter, modifier = Modifier.size(32.dp)) {
                                AppIcon(AppIconToken.SKIP_PREV, contentDescription = "上一章", size = 19.dp, tint = colors.text)
                            }
                            IconButton(onClick = onPrevSentence, modifier = Modifier.size(32.dp)) {
                                AppIcon(AppIconToken.PREV_SENTENCE, contentDescription = "上一句", size = 19.dp, tint = colors.text)
                            }
                            Surface(
                                shape = CircleShape,
                                color = colors.accent,
                                modifier = Modifier.size(38.dp).clickable(onClick = onTogglePlayPause)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    AppIcon(
                                        token = if (state.isPlaying) AppIconToken.PAUSE else AppIconToken.PLAY,
                                        contentDescription = if (state.isPlaying) "暂停听书" else "继续听书",
                                        size = 20.dp,
                                        tint = colors.onAccent,
                                        forceNeutral = true,
                                        onAccentBackground = true
                                    )
                                }
                            }
                            IconButton(onClick = onNextSentence, modifier = Modifier.size(32.dp)) {
                                AppIcon(AppIconToken.NEXT_SENTENCE, contentDescription = "下一句", size = 19.dp, tint = colors.text)
                            }
                            IconButton(onClick = onNextChapter, modifier = Modifier.size(32.dp)) {
                                AppIcon(AppIconToken.SKIP_NEXT, contentDescription = "下一章", size = 19.dp, tint = colors.text)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Surface(
                                shape = chipShape(btnStyle),
                                color = colors.background,
                                border = BorderStroke(1.dp, colors.line),
                                modifier = Modifier.clickable(onClick = onOpenOptions)
                            ) {
                                Text(
                                    text = "%.1fx".format(state.speechRate),
                                    fontSize = 12.sp,
                                    color = colors.text,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                                )
                            }
                            Surface(
                                shape = chipShape(btnStyle),
                                color = colors.background,
                                border = BorderStroke(1.dp, colors.line),
                                modifier = Modifier.clickable(onClick = onOpenOptions)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    AppIcon(AppIconToken.TIMER, contentDescription = null, size = 14.dp, tint = colors.accent)
                                    Text(
                                        text = "设置",
                                        fontSize = 12.sp,
                                        color = colors.text,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TtsOptionsBottomSheet(
    state: TtsPlaybackState,
    colors: ReaderColors,
    isDark: Boolean,
    btnStyle: ButtonStyle,
    onDismiss: () -> Unit,
    onRateChange: (Float) -> Unit,
    onPitchChange: (Float) -> Unit,
    onSleepOptionChange: (TtsSleepOption) -> Unit,
    onVoiceChange: (String) -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        scrimColor = Color.Black.copy(alpha = 0.25f)
    ) {
        val sheetView = LocalView.current
        LaunchedEffect(isDark, sheetView) {
            (sheetView.parent as? DialogWindowProvider)?.window?.let { dialogWindow ->
                val ctrl = WindowCompat.getInsetsController(dialogWindow, sheetView)
                ctrl.isAppearanceLightStatusBars = !isDark
                ctrl.isAppearanceLightNavigationBars = !isDark
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 22.dp, vertical = 6.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("听书设置", Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = colors.text)
                TextButton(onClick = onDismiss) { Text("完成") }
            }

            var draggingRate by remember { mutableStateOf(false) }
            var rateDraft by remember(state.speechRate) {
                mutableFloatStateOf(state.speechRate.coerceIn(TTS_MIN_RATE, TTS_MAX_RATE))
            }
            val displayedRate = if (draggingRate) clampTtsSpeechRate(rateDraft) else state.speechRate.coerceIn(TTS_MIN_RATE, TTS_MAX_RATE)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("朗读语速", Modifier.weight(1f), fontWeight = FontWeight.Medium, color = colors.text)
                    Text("%.1fx".format(displayedRate), fontWeight = FontWeight.SemiBold, color = colors.accent)
                }
                Slider(
                    value = if (draggingRate) rateDraft else state.speechRate.coerceIn(TTS_MIN_RATE, TTS_MAX_RATE),
                    onValueChange = {
                        draggingRate = true
                        rateDraft = it
                    },
                    onValueChangeFinished = {
                        val committed = clampTtsSpeechRate(rateDraft)
                        draggingRate = false
                        onRateChange(committed)
                    },
                    valueRange = TTS_MIN_RATE..TTS_MAX_RATE,
                    steps = 19
                )
            }

            var draggingPitch by remember { mutableStateOf(false) }
            var pitchDraft by remember(state.pitch) {
                mutableFloatStateOf(state.pitch.coerceIn(TTS_MIN_PITCH, TTS_MAX_PITCH))
            }
            val displayedPitch = if (draggingPitch) clampTtsPitch(pitchDraft) else state.pitch.coerceIn(TTS_MIN_PITCH, TTS_MAX_PITCH)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("朗读音调", Modifier.weight(1f), fontWeight = FontWeight.Medium, color = colors.text)
                    Text("%.1fx".format(displayedPitch), fontWeight = FontWeight.SemiBold, color = colors.accent)
                }
                Slider(
                    value = if (draggingPitch) pitchDraft else state.pitch.coerceIn(TTS_MIN_PITCH, TTS_MAX_PITCH),
                    onValueChange = {
                        draggingPitch = true
                        pitchDraft = it
                    },
                    onValueChangeFinished = {
                        val committed = clampTtsPitch(pitchDraft)
                        draggingPitch = false
                        onPitchChange(committed)
                    },
                    valueRange = TTS_MIN_PITCH..TTS_MAX_PITCH,
                    steps = 6
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("定时休眠", fontWeight = FontWeight.Medium, color = colors.text)
                val rows = TtsSleepOption.entries.chunked(3)
                rows.forEach { rowOpts ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        rowOpts.forEach { opt ->
                            FilterChip(
                                selected = state.sleepOption == opt,
                                onClick = { onSleepOptionChange(opt) },
                                shape = chipShape(btnStyle),
                                modifier = Modifier.weight(1f).heightIn(min = 40.dp),
                                label = {
                                    Text(
                                        opt.label,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            )
                        }
                    }
                }
            }

            if (state.availableVoices.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("离线音色", fontWeight = FontWeight.Medium, color = colors.text)
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = colors.background,
                        border = BorderStroke(1.dp, colors.line),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column {
                            state.availableVoices.forEachIndexed { idx, voice ->
                                val selected = state.voiceName == voice.name || (state.voiceName.isBlank() && idx == 0)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onVoiceChange(voice.name) }
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        voice.label,
                                        fontSize = 13.5.sp,
                                        color = if (selected) colors.accent else colors.text,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (selected) {
                                        AppIcon(AppIconToken.CHECK, null, size = 18.dp, tint = colors.accent)
                                    }
                                }
                                if (idx < state.availableVoices.lastIndex) {
                                    HorizontalDivider(thickness = 1.dp, color = colors.line)
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun SampledImage(
    file: File,
    alt: String,
    modifier: Modifier,
    background: Color,
    onClick: (() -> Unit)? = null,
    onZoneClick: ((TapZone) -> Unit)? = null
) {
    val context = LocalContext.current
    val (width, height) = readerImageDecodeSize()
    val clickModifier = when {
        onZoneClick != null -> Modifier.pointerInput(file) {
            detectTapGestures { offset ->
                onZoneClick(resolveTapZone(offset.x, size.width.toFloat()))
            }
        }
        onClick != null -> Modifier.clickable(onClick = onClick)
        else -> Modifier
    }
    if (!file.isFile) {
        Box(modifier.fillMaxWidth().height(80.dp).background(background), contentAlignment = Alignment.Center) {
            Text("⚠ 图片文件不存在：$alt", Modifier.padding(20.dp), fontSize = 12.sp)
        }
        return
    }
    Box(
        modifier
            .heightIn(min = 64.dp, max = 460.dp)
            .then(clickModifier)
            .background(background),
        contentAlignment = Alignment.Center
    ) {
        SubcomposeAsyncImage(
            model = ImageRequest.Builder(context).data(file).size(width, height).build(),
            contentDescription = alt,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxWidth().heightIn(max = 460.dp),
            loading = { Box(Modifier.fillMaxWidth().height(80.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp) } },
            error = { Box(Modifier.fillMaxWidth().height(80.dp), contentAlignment = Alignment.Center) { Text("⚠ 图片加载失败 / 格式不支持", Modifier.padding(20.dp), fontSize = 12.sp) } }
        )
    }
}
