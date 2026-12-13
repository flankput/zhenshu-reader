package com.yueye.reader.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import com.yueye.reader.core.Block
import com.yueye.reader.core.Chapter
import com.yueye.reader.data.ImportStage

/**
 * 枕书（Zhenshu）1.6.0 统一动效令牌（总基调：克制书卷物理流）
 * 所有新增位移、缩放、旋转、透明度动效强制走 graphicsLayer 合成层，
 * 并统一响应 LocalAnimationsEnabled，在系统关闭动画时自动零延迟瞬切。
 */
object MotionTokens {
    /** 纸页舒展减速曲线 */
    val PaperEase: Easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

    /** 快准稳无多余晃动的轻阻尼弹簧 */
    val TactileSpring: SpringSpec<Float> = spring(dampingRatio = 0.84f, stiffness = 480f)

    const val MICRO_MS: Int = 140
    const val STANDARD_MS: Int = 240
    const val EMPHASIZED_MS: Int = 320
    const val BOOK_OPEN_MS: Int = 300
    const val BOOK_CLOSE_MS: Int = 280
    const val LAUNCH_BRAND_MS: Int = 560
    const val LAUNCH_BRAND_UNFOLD_MS: Int = 280
    const val LAUNCH_BRAND_EXIT_MS: Int = 200
    const val LAUNCH_STAGGER_MS: Int = 35
    const val LAUNCH_STAGGER_MAX_ITEMS: Int = 6
    const val LAUNCH_ENTRANCE_TOTAL_MS: Int = LAUNCH_STAGGER_MAX_ITEMS * LAUNCH_STAGGER_MS + STANDARD_MS
}

/** 根据系统动效开关解析有效时长，关闭动效时全链路归零瞬切。 */
fun resolveMotionDuration(baseMs: Int, animationsEnabled: Boolean): Int =
    if (animationsEnabled) baseMs.coerceAtLeast(0) else 0

/** 计算冷启书架微距入场的交错延迟（35ms 步进，封顶 6 项，防长列表延迟）。 */
fun resolveLaunchStaggerMs(index: Int, animationsEnabled: Boolean): Int {
    if (!animationsEnabled || index <= 0) return 0
    val cappedIndex = index.coerceAtMost(MotionTokens.LAUNCH_STAGGER_MAX_ITEMS)
    return cappedIndex * MotionTokens.LAUNCH_STAGGER_MS
}

/** 仅冷启动且系统开启动效时播放极短书脊展页品牌幕。 */
fun shouldPlayColdLaunchBrand(isColdStart: Boolean, animationsEnabled: Boolean): Boolean =
    isColdStart && animationsEnabled

/** 将 4 个导入阶段及阶段内局部进度映射为单文件 [0f, 1f] 单调进度。 */
fun computeImportStageFraction(stage: ImportStage, localFraction: Float): Float {
    val clamped = localFraction.coerceIn(0f, 1f)
    val (start, end) = when (stage) {
        ImportStage.READING -> 0.00f to 0.25f
        ImportStage.PARSING -> 0.25f to 0.68f
        ImportStage.INDEXING -> 0.68f to 0.86f
        ImportStage.SAVING -> 0.86f to 1.00f
    }
    return (start + (end - start) * clamped).coerceIn(0f, 1f)
}

/** 跨多文件计算总体导入进度 [0f, 1f]，保证单调递增。 */
fun computeOverallImportFraction(fileIndex: Int, totalFiles: Int, stageFraction: Float): Float {
    if (totalFiles <= 0) return 0f
    val clampedIndex = fileIndex.coerceIn(0, totalFiles - 1)
    val clampedStage = stageFraction.coerceIn(0f, 1f)
    return ((clampedIndex.toFloat() + clampedStage) / totalFiles.toFloat()).coerceIn(0f, 1f)
}

/**
 * 进程级冷启一次性动效门禁：
 * 仅在冷启动首次消费时允许播放品牌幕与书架首帧微距入场；
 * 热启回前台、屏幕旋转或 Activity 配置重建绝不重播。
 */
object ColdLaunchMotionGate {
    @Volatile
    private var brandConsumed = false

    @Volatile
    private var shelfEntranceConsumed = false

    fun consumeColdLaunchBrand(animationsEnabled: Boolean): Boolean {
        val isColdStart = !brandConsumed
        brandConsumed = true
        return shouldPlayColdLaunchBrand(isColdStart = isColdStart, animationsEnabled = animationsEnabled)
    }

    fun consumeShelfEntrance(animationsEnabled: Boolean): Boolean {
        val isFirst = !shelfEntranceConsumed
        shelfEntranceConsumed = true
        return isFirst && animationsEnabled
    }

    internal fun resetForTest() {
        brandConsumed = false
        shelfEntranceConsumed = false
    }
}

/** 书封在屏幕根坐标系下的可视边界快照，用于封面共享容器展开与合书精准回位。 */
data class BookCoverBounds(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
    val topStartCornerDp: Float = 4f,
    val topEndCornerDp: Float = 10f,
    val isMiniThumb: Boolean = false
) {
    val right: Float get() = left + width
    val bottom: Float get() = top + height
}

enum class BookTransitionPhase {
    IDLE,
    OPENING,
    OPEN,
    CLOSING
}

data class BookTransitionSnapshot(
    val bookId: String,
    val sourceKey: String,
    val bounds: BookCoverBounds?,
    val phase: BookTransitionPhase
)

/** 校验封面坐标是否位于当前根容器可见区域内，防止合书动画飞往离屏坐标。 */
fun isCoverBoundsUsable(
    bounds: BookCoverBounds?,
    rootWidthPx: Float,
    rootHeightPx: Float
): Boolean {
    if (bounds == null) return false
    if (rootWidthPx <= 0f || rootHeightPx <= 0f) return false
    if (bounds.width < 8f || bounds.height < 8f) return false
    // 要求封面在可视视口内有有效可见交集
    val visibleLeft = maxOf(0f, bounds.left)
    val visibleRight = minOf(rootWidthPx, bounds.right)
    val visibleTop = maxOf(0f, bounds.top)
    val visibleBottom = minOf(rootHeightPx, bounds.bottom)
    val visibleW = visibleRight - visibleLeft
    val visibleH = visibleBottom - visibleTop
    return visibleW >= bounds.width * 0.25f && visibleH >= bounds.height * 0.25f
}

/** 轻量无重组书封坐标注册表（仅在点击开书/合书瞬间读取，不触发 Compose 状态重组；按 owner token 隔离防视图切换误删）。 */
class BookBoundsRegistry {
    private data class Entry(val owner: Any, val bounds: BookCoverBounds)

    private val map = HashMap<String, Entry>()

    fun register(key: String, bounds: BookCoverBounds, owner: Any = key) {
        map[key] = Entry(owner, bounds)
    }

    fun unregister(key: String, owner: Any = key) {
        val cur = map[key]
        if (cur != null && cur.owner === owner) {
            map.remove(key)
        }
    }

    fun clear() {
        map.clear()
    }

    fun resolveUsable(
        primaryKey: String,
        fallbackKey: String,
        rootWidthPx: Float,
        rootHeightPx: Float
    ): BookCoverBounds? {
        val primary = map[primaryKey]?.bounds
        if (isCoverBoundsUsable(primary, rootWidthPx, rootHeightPx)) return primary
        if (fallbackKey != primaryKey) {
            val fallback = map[fallbackKey]?.bounds
            if (isCoverBoundsUsable(fallback, rootWidthPx, rootHeightPx)) return fallback
        }
        return null
    }
}

/**
 * 封面共享容器展开/合书单帧纯计算模型（无副作用、可单测）：
 * 保证严格不变量：
 * - 开书（OPENING）：geomT 在 t = OPEN_FULL_T 时铺满全屏（1f），Reader 仅在 t >= OPEN_FULL_T 后显露，
 *   彻底杜绝覆盖层未铺满时阅读器边缘提前露馅。
 * - 合书（CLOSING）：t >= CLOSE_SHRINK_T 时覆盖层维持全屏（geomT == 1f）并从 0 淡入至 1；
 *   Reader 在 t <= CLOSE_SHRINK_T（覆盖层完全不透明且仍全屏）时隐藏，随后才开始缩回书封，零边缘闪烁。
 * - 纸面底板圆角按 1 / min(scaleX, scaleY) 补偿，杜绝缩放导致直角从封面圆角后方露出。
 */
data class BookTransitionFrame(
    val geomT: Float,
    val curLeft: Float,
    val curTop: Float,
    val curWidth: Float,
    val curHeight: Float,
    val paperScaleX: Float,
    val paperScaleY: Float,
    val paperAlpha: Float,
    val paperTopStartCornerDp: Float,
    val paperTopEndCornerDp: Float,
    val coverAlpha: Float,
    val readerAlpha: Float,
    val visualCornerDp: Float = 0f
)

internal const val BOOK_OPEN_FULL_T: Float = 0.64f
internal const val BOOK_CLOSE_SHRINK_T: Float = 0.82f

internal fun computeBookTransitionFrame(
    isOpening: Boolean,
    rawProgress: Float,
    bounds: BookCoverBounds,
    rootWidthPx: Float,
    rootHeightPx: Float
): BookTransitionFrame {
    val t = rawProgress.coerceIn(0f, 1f)
    val safeRootW = rootWidthPx.coerceAtLeast(1f)
    val safeRootH = rootHeightPx.coerceAtLeast(1f)
    val geomT = if (isOpening) {
        (t / BOOK_OPEN_FULL_T).coerceIn(0f, 1f)
    } else {
        (t / BOOK_CLOSE_SHRINK_T).coerceIn(0f, 1f)
    }
    val curLeft = bounds.left * (1f - geomT)
    val curTop = bounds.top * (1f - geomT)
    val curW = bounds.width + (safeRootW - bounds.width) * geomT
    val curH = bounds.height + (safeRootH - bounds.height) * geomT
    val paperScaleX = (curW / safeRootW).coerceAtLeast(0.01f)
    val paperScaleY = (curH / safeRootH).coerceAtLeast(0.01f)
    val paperAlpha = if (isOpening) {
        if (t <= BOOK_OPEN_FULL_T) 1f else ((1f - t) / (1f - BOOK_OPEN_FULL_T)).coerceIn(0f, 1f)
    } else {
        if (t >= BOOK_CLOSE_SHRINK_T) ((1f - t) / (1f - BOOK_CLOSE_SHRINK_T)).coerceIn(0f, 1f) else 1f
    }
    val readerAlpha = if (isOpening) {
        if (t >= BOOK_OPEN_FULL_T) 1f else 0f
    } else {
        if (t > BOOK_CLOSE_SHRINK_T) 1f else 0f
    }
    val coverAlpha = if (isOpening) {
        (1f - (t / 0.48f)).coerceIn(0f, 1f)
    } else {
        (1f - (t / 0.68f)).coerceIn(0f, 1f)
    }
    // 补偿 graphicsLayer 非等比缩放对本地圆角半径的压缩，避免 t≈0 时纸面底板直角从书封圆角后方露出
    val minScale = minOf(paperScaleX, paperScaleY).coerceAtLeast(0.05f)
    val cornerScaleCompensation = 1f / minScale
    val paperTopStartCornerDp = (bounds.topStartCornerDp * (1f - geomT) * cornerScaleCompensation).coerceIn(0f, 140f)
    val paperTopEndCornerDp = (bounds.topEndCornerDp * (1f - geomT) * cornerScaleCompensation).coerceIn(0f, 140f)
    val visualCornerDp = (bounds.topEndCornerDp * (1f - geomT)).coerceAtLeast(0f)
    return BookTransitionFrame(
        geomT = geomT,
        curLeft = curLeft,
        curTop = curTop,
        curWidth = curW,
        curHeight = curH,
        paperScaleX = paperScaleX,
        paperScaleY = paperScaleY,
        paperAlpha = paperAlpha,
        paperTopStartCornerDp = paperTopStartCornerDp,
        paperTopEndCornerDp = paperTopEndCornerDp,
        coverAlpha = coverAlpha,
        readerAlpha = readerAlpha,
        visualCornerDp = visualCornerDp
    )
}

/**
 * O(1) 章节块切片：优先校验 Chapter.blockStart..blockEnd 边界并直接返回 subList，
 * 若遇异常索引或旧元数据则安全回退全量过滤，消除大书高频 O(N) 扫描。
 */
fun sliceChapterBlocks(
    chapters: List<Chapter>,
    blocks: List<Block>,
    chapterIndex: Int
): List<Block> {
    if (blocks.isEmpty()) return emptyList()
    val chapter = chapters.getOrNull(chapterIndex)
    if (chapter != null) {
        val start = chapter.blockStart
        val end = chapter.blockEnd
        if (start in 0..blocks.size && end in start..blocks.size) {
            if (start < end) {
                val boundaryOk = blocks[start].chapter == chapterIndex &&
                    blocks[end - 1].chapter == chapterIndex &&
                    (start == 0 || blocks[start - 1].chapter != chapterIndex) &&
                    (end == blocks.size || blocks[end].chapter != chapterIndex)
                if (boundaryOk) {
                    return blocks.subList(start, end)
                }
            } else {
                // 空章节 O(1) 校验：确认相邻块顺序严格跨过 chapterIndex
                val prevBefore = start == 0 || blocks[start - 1].chapter < chapterIndex
                val nextAfter = end == blocks.size || blocks[end].chapter > chapterIndex
                if (prevBefore && nextAfter) {
                    return emptyList()
                }
            }
        }
    }
    return blocks.filter { it.chapter == chapterIndex }
}

/** 开书或合书转场动画期间暂缓调整系统栏，待 phase == OPEN 后再执行，避免动效期（含开书途中按返回打断）Insets 重排与状态栏闪隐。 */
fun shouldDeferImmersiveBars(
    isOpeningTransition: Boolean,
    isClosingTransition: Boolean = false
): Boolean = isOpeningTransition || isClosingTransition

/** 单时钟驱动的冷启书架交错入场进度 [0f, 1f]（纯函数，无副作用）。 */
fun computeStaggeredSlotProgress(
    elapsedMs: Float,
    stepIndex: Int,
    durationMs: Int = MotionTokens.STANDARD_MS
): Float {
    val delayMs = resolveLaunchStaggerMs(stepIndex, animationsEnabled = true).toFloat()
    if (durationMs <= 0) {
        return if (elapsedMs >= delayMs) 1f else 0f
    }
    val localFraction = ((elapsedMs - delayMs) / durationMs.toFloat()).coerceIn(0f, 1f)
    return MotionTokens.PaperEase.transform(localFraction).coerceIn(0f, 1f)
}
