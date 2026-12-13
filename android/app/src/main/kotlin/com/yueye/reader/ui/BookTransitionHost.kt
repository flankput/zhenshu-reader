package com.yueye.reader.ui

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.yueye.reader.data.Book

val LocalBookBoundsRegistry = compositionLocalOf<BookBoundsRegistry?> { null }

/**
 * 1.6.0 / 1.7.1 书架 ↔ 阅读器转场宿主：
 * - 1.7.1 默认直进开书（animateOpen = false）：点击书封/继续阅读/听书迷你条 1 帧直入正文，零开书延迟与覆盖层叠绘；
 * - 稳定阅读态（phase == OPEN）下底层书架零 place / 零绘制 / 零触摸，保持安全区 ΔY = 0px；
 * - 完整保留退出阅读器返回书架的平滑合书动画（~280ms PaperEase 缩回原封面坐标 / 离屏优雅降级 / 系统关闭动画时瞬切）。
 */
@Composable
fun BookTransitionHost(
    activeBookId: String?,
    activeSourceKey: String,
    activeBook: Book?,
    readerPalette: ResolvedPalette,
    libraryPalette: ResolvedPalette,
    closeRequestNonce: Int,
    closeWasDeleted: Boolean,
    onCloseAnimationFinished: () -> Unit,
    boundsRegistry: BookBoundsRegistry,
    animateOpen: Boolean = false,
    libraryContent: @Composable () -> Unit,
    readerContent: @Composable (bookId: String, isOpeningTransition: Boolean, isClosingTransition: Boolean) -> Unit
) {
    val animationsEnabled = rememberAnimationsEnabled()
    val context = LocalContext.current
    val density = LocalDensity.current
    var rootWidthPx by remember { mutableFloatStateOf(0f) }
    var rootHeightPx by remember { mutableFloatStateOf(0f) }

    var phase by remember {
        mutableStateOf(if (activeBookId != null) BookTransitionPhase.OPEN else BookTransitionPhase.IDLE)
    }
    var transitionBounds by remember { mutableStateOf<BookCoverBounds?>(null) }
    var transitionBook by remember { mutableStateOf<Book?>(null) }
    var handledCloseNonce by remember { mutableIntStateOf(closeRequestNonce) }
    var closedBookIdGuard by remember { mutableStateOf<String?>(null) }
    val progress = remember { Animatable(if (activeBookId != null) 1f else 0f) }

    // 响应开书
    LaunchedEffect(activeBookId, animateOpen) {
        if (activeBookId == null) {
            phase = BookTransitionPhase.IDLE
            transitionBounds = null
            transitionBook = null
            closedBookIdGuard = null
            progress.snapTo(0f)
            return@LaunchedEffect
        }
        closedBookIdGuard = null
        if (phase == BookTransitionPhase.OPEN && progress.value >= 0.99f) {
            transitionBook = activeBook
            return@LaunchedEffect
        }
        val shouldAnimateOpen = animationsEnabled && animateOpen
        val resolvedBounds = if (shouldAnimateOpen) {
            boundsRegistry.resolveUsable(
                primaryKey = activeSourceKey,
                fallbackKey = activeBookId,
                rootWidthPx = rootWidthPx,
                rootHeightPx = rootHeightPx
            )
        } else null
        transitionBounds = resolvedBounds
        transitionBook = activeBook

        if (!shouldAnimateOpen) {
            progress.snapTo(1f)
            phase = BookTransitionPhase.OPEN
            return@LaunchedEffect
        }

        phase = BookTransitionPhase.OPENING
        progress.snapTo(0f)
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = MotionTokens.BOOK_OPEN_MS,
                easing = MotionTokens.PaperEase
            )
        )
        if (phase == BookTransitionPhase.OPENING) {
            phase = BookTransitionPhase.OPEN
        }
    }

    // 响应合书返回 / 删书退出（防重入连按、开书中途打断无缝回退）
    LaunchedEffect(closeRequestNonce) {
        if (closeRequestNonce == handledCloseNonce) return@LaunchedEffect
        handledCloseNonce = closeRequestNonce
        if (phase == BookTransitionPhase.CLOSING) {
            return@LaunchedEffect
        }
        val currentId = activeBookId ?: run {
            (context as? Activity)?.window?.let { win ->
                WindowCompat.getInsetsController(win, win.decorView).show(WindowInsetsCompat.Type.systemBars())
            }
            phase = BookTransitionPhase.IDLE
            onCloseAnimationFinished()
            return@LaunchedEffect
        }
        // 直进开书首帧即返回时，确保从 progress=1f 开始平滑合书
        if (phase == BookTransitionPhase.IDLE) {
            if (!animateOpen || !animationsEnabled) {
                progress.snapTo(1f)
            } else {
                return@LaunchedEffect
            }
        }
        if (!animationsEnabled) {
            progress.snapTo(0f)
            closedBookIdGuard = currentId
            phase = BookTransitionPhase.IDLE
            transitionBounds = null
            transitionBook = null
            (context as? Activity)?.window?.let { win ->
                WindowCompat.getInsetsController(win, win.decorView).show(WindowInsetsCompat.Type.systemBars())
            }
            onCloseAnimationFinished()
            return@LaunchedEffect
        }
        val targetBounds = if (closeWasDeleted) {
            null
        } else {
            boundsRegistry.resolveUsable(
                primaryKey = activeSourceKey,
                fallbackKey = currentId,
                rootWidthPx = rootWidthPx,
                rootHeightPx = rootHeightPx
            )
        }
        val startProgress = progress.value.coerceIn(0f, 1f)
        transitionBounds = targetBounds
        transitionBook = if (closeWasDeleted) null else (activeBook ?: transitionBook)
        phase = BookTransitionPhase.CLOSING
        val baseCloseMs = if (targetBounds != null) MotionTokens.BOOK_CLOSE_MS else 220
        val effectiveCloseMs = (baseCloseMs * startProgress).toInt().coerceAtLeast(80)
        if (startProgress > 0.001f) {
            progress.animateTo(
                targetValue = 0f,
                animationSpec = tween(
                    durationMillis = effectiveCloseMs,
                    easing = MotionTokens.PaperEase
                )
            )
        } else {
            progress.snapTo(0f)
        }
        // 合书落位后再恢复系统栏：LibraryScreen 顶/底均已使用 ignoringVisibility 锁定 0px 稳定安全区，
        // 延后 show(systemBars) 可彻底避免合书 280ms 期间与系统栏动画并发竞争 GPU 与 Insets 分发。
        (context as? Activity)?.window?.let { win ->
            WindowCompat.getInsetsController(win, win.decorView).show(WindowInsetsCompat.Type.systemBars())
        }
        closedBookIdGuard = currentId
        phase = BookTransitionPhase.IDLE
        transitionBounds = null
        transitionBook = null
        onCloseAnimationFinished()
    }

    // 合书退场期间吞掉冗余系统返回事件，避免快速双击返回在转场中途误退出应用或重启退场
    BackHandler(enabled = phase == BookTransitionPhase.CLOSING) {}

    // 直进开书首帧即视作 OPEN：零延迟、零底层书架叠绘、零转场覆盖层
    val effectivePhase = if (
        activeBookId != null &&
        activeBookId != closedBookIdGuard &&
        phase == BookTransitionPhase.IDLE &&
        (!animateOpen || !animationsEnabled)
    ) {
        BookTransitionPhase.OPEN
    } else {
        phase
    }
    val isTransitioning = effectivePhase == BookTransitionPhase.OPENING || effectivePhase == BookTransitionPhase.CLOSING
    val showLibrary = effectivePhase != BookTransitionPhase.OPEN
    val hasSharedBounds = transitionBounds != null && transitionBook != null && rootWidthPx > 0f && rootHeightPx > 0f

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { sz ->
                val newW = sz.width.toFloat()
                val newH = sz.height.toFloat()
                if (phase == BookTransitionPhase.OPEN &&
                    rootWidthPx > 0f && rootHeightPx > 0f &&
                    (kotlin.math.abs(newW - rootWidthPx) > 2f || kotlin.math.abs(newH - rootHeightPx) > 2f)
                ) {
                    // 稳定阅读态发生分屏/窗口尺寸变化时，旧书架坐标已失效，清空走优雅降级
                    boundsRegistry.clear()
                }
                rootWidthPx = newW
                rootHeightPx = newH
            }
    ) {
        // 1. 底层书架保活宿主：始终调用 measure 以保留 Compose Measure Cache（合书首帧 O(1) 零重测），
        //    稳定阅读态跳过 place/draw（零绘制、不拦截触摸、移出无障碍树）；
        //    覆盖层已铺满全屏（geomT >= 0.999）时置 alpha=0 彻底避免与阅读器双全屏叠绘。
        Layout(
            modifier = Modifier.fillMaxSize(),
            content = libraryContent
        ) { measurables, constraints ->
            val placeable = measurables.firstOrNull()?.measure(constraints)
            layout(constraints.maxWidth, constraints.maxHeight) {
                if (showLibrary && placeable != null) {
                    if (isTransitioning) {
                        val opening = phase == BookTransitionPhase.OPENING
                        placeable.placeWithLayer(0, 0) {
                            val t = progress.value.coerceIn(0f, 1f)
                            val geomT = if (hasSharedBounds) {
                                if (opening) (t / BOOK_OPEN_FULL_T).coerceIn(0f, 1f)
                                else (t / BOOK_CLOSE_SHRINK_T).coerceIn(0f, 1f)
                            } else {
                                0f
                            }
                            if (hasSharedBounds && geomT >= 0.999f) {
                                alpha = 0f
                            } else {
                                alpha = 1f
                                val s = 1f - 0.03f * t
                                scaleX = s
                                scaleY = s
                            }
                        }
                    } else {
                        placeable.placeRelative(0, 0)
                    }
                }
            }
        }

        // 降级转场（无共享书封边界时）的轻柔底层遮罩
        if (isTransitioning && !hasSharedBounds) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val t = progress.value.coerceIn(0f, 1f)
                drawRect(color = Color.Black.copy(alpha = t * 0.14f))
            }
        }

        // 2. 中层阅读器：始终保持全屏固定布局约束，严禁改变安全区与排版尺寸
        if (effectivePhase != BookTransitionPhase.IDLE && activeBookId != null) {
            val activeBounds = transitionBounds
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val t = progress.value.coerceIn(0f, 1f)
                        when {
                            effectivePhase == BookTransitionPhase.OPEN -> {
                                alpha = 1f
                                scaleX = 1f
                                scaleY = 1f
                            }
                            hasSharedBounds && activeBounds != null &&
                                (effectivePhase == BookTransitionPhase.OPENING || effectivePhase == BookTransitionPhase.CLOSING) -> {
                                // 与覆盖层共享同一帧判定函数：覆盖层未铺满全屏时阅读器严格保持 alpha=0，杜绝边缘露馅
                                val frame = computeBookTransitionFrame(
                                    isOpening = effectivePhase == BookTransitionPhase.OPENING,
                                    rawProgress = t,
                                    bounds = activeBounds,
                                    rootWidthPx = rootWidthPx,
                                    rootHeightPx = rootHeightPx
                                )
                                alpha = frame.readerAlpha
                                scaleX = 1f
                                scaleY = 1f
                            }
                            else -> {
                                // 优雅降级：原书封离屏或书籍被删除时轻缩淡出/淡入，绝不飞往错误坐标
                                val s = 0.94f + 0.06f * t
                                scaleX = s
                                scaleY = s
                                alpha = t
                            }
                        }
                    }
            ) {
                readerContent(
                    activeBookId,
                    effectivePhase == BookTransitionPhase.OPENING,
                    effectivePhase == BookTransitionPhase.CLOSING
                )
            }
        }

        // 3. 顶层封面共享容器展开/缩回覆盖层（单层 Canvas 零阴影轮廓三角化 + 封面层等比缩放）
        val bounds = transitionBounds
        val book = transitionBook
        if (isTransitioning && bounds != null && book != null && rootWidthPx > 0f && rootHeightPx > 0f) {
            val coverColors = remember(libraryPalette) { libraryPalette.toReaderColors() }
            val coverWdp = with(density) { bounds.width.toDp() }
            val coverHdp = with(density) { bounds.height.toDp() }
            val isOpening = phase == BookTransitionPhase.OPENING
            val borderStroke = remember(density) { Stroke(width = with(density) { 1.dp.toPx() }) }
            val paperBgColor = readerPalette.background
            val paperEdgeColor = readerPalette.line

            // 单层 Canvas 合并绘制微遮罩 + 真实屏幕像素圆角纸面 + 1.dp 书页边缘描边，
            // 彻底消除全屏动态 shadowElevation / RoundedCornerShape 轮廓重算带来的 GPU DrawCmd 尖峰。
            Canvas(modifier = Modifier.fillMaxSize()) {
                val t = progress.value.coerceIn(0f, 1f)
                val frame = computeBookTransitionFrame(
                    isOpening = isOpening,
                    rawProgress = t,
                    bounds = bounds,
                    rootWidthPx = rootWidthPx,
                    rootHeightPx = rootHeightPx
                )
                if (frame.geomT < 0.999f) {
                    drawRect(color = Color.Black.copy(alpha = t * 0.14f))
                }
                if (frame.paperAlpha > 0.001f) {
                    val rPx = frame.visualCornerDp.dp.toPx()
                    val topLeft = Offset(frame.curLeft, frame.curTop)
                    val rectSize = Size(frame.curWidth, frame.curHeight)
                    val cornerRadius = CornerRadius(rPx, rPx)
                    drawRoundRect(
                        color = paperBgColor.copy(alpha = frame.paperAlpha),
                        topLeft = topLeft,
                        size = rectSize,
                        cornerRadius = cornerRadius
                    )
                    if (frame.geomT < 0.99f) {
                        drawRoundRect(
                            color = paperEdgeColor.copy(alpha = frame.paperAlpha * 0.65f),
                            topLeft = topLeft,
                            size = rectSize,
                            cornerRadius = cornerRadius,
                            style = borderStroke
                        )
                    }
                }
            }

            // 封面视觉层：按封面原始尺寸固定测量，等比平滑缩放与淡出/复原，文字插图零拉扁变形
            Box(
                modifier = Modifier
                    .size(width = coverWdp, height = coverHdp)
                    .graphicsLayer {
                        val frame = computeBookTransitionFrame(
                            isOpening = isOpening,
                            rawProgress = progress.value,
                            bounds = bounds,
                            rootWidthPx = rootWidthPx,
                            rootHeightPx = rootHeightPx
                        )
                        val sx = (frame.curWidth / bounds.width).coerceAtLeast(0.01f)
                        val sy = (frame.curHeight / bounds.height).coerceAtLeast(0.01f)
                        // 取较小比例保持封面比例协调，水平居中在展开容器内
                        val uniform = minOf(sx, sy)
                        val centeredDx = (frame.curWidth - bounds.width * uniform) * 0.5f
                        val centeredDy = (frame.curHeight - bounds.height * uniform) * 0.5f
                        transformOrigin = TransformOrigin(0f, 0f)
                        translationX = frame.curLeft + centeredDx
                        translationY = frame.curTop + centeredDy
                        scaleX = uniform
                        scaleY = uniform
                        alpha = frame.coverAlpha
                        compositingStrategy = CompositingStrategy.Offscreen
                    }
                    .clip(
                        RoundedCornerShape(
                            topStart = bounds.topStartCornerDp.dp,
                            topEnd = bounds.topEndCornerDp.dp,
                            bottomEnd = bounds.topEndCornerDp.dp,
                            bottomStart = bounds.topStartCornerDp.dp
                        )
                    )
            ) {
                if (bounds.isMiniThumb) {
                    BookSpineThumb(
                        book = book,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    BookCover(
                        book = book,
                        colors = coverColors,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }

        // 转场期间拦截误触，防止快速连点引发重入竞态
        if (isTransitioning) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent()
                                event.changes.forEach { it.consume() }
                            }
                        }
                    }
            )
        }
    }
}
