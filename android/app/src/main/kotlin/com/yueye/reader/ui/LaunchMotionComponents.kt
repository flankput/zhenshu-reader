package com.yueye.reader.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 1.6.3 极短书脊展页品牌幕（零跳帧分阶段编排）
 * - 仅进程冷启动且系统开启动效时播放一次；热启、旋屏或配置重建绝不重播。
 * - 起跑前 2 帧预热避开冷启首帧着色器编译抖动；
 * - 280ms 独享 144Hz 展页（复用 Path.rewind() 零每帧分配）；
 * - 静定后回调 onPrepareShelf() 单次挂载主书架，待首帧布局完成后 200ms 丝滑淡出并同步书架单时钟接力。
 */
@Composable
fun ColdLaunchBrandOverlay(
    palette: ResolvedPalette,
    shelfPrepared: Boolean,
    onPrepareShelf: () -> Unit,
    onRevealStart: () -> Unit,
    onFinished: () -> Unit
) {
    val openProgress = remember { Animatable(0f) }
    val wordmarkProgress = remember { Animatable(0f) }
    val exitProgress = remember { Animatable(0f) }
    val latestShelfPrepared by rememberUpdatedState(shelfPrepared)
    val density = LocalDensity.current
    val leftPath = remember { Path() }
    val rightPath = remember { Path() }
    val lineFracs = remember { floatArrayOf(0.36f, 0.54f, 0.72f) }
    val strokePx = remember(density) { with(density) { 2.0.dp.toPx() } }
    val thinStrokePx = remember(density) { with(density) { 1.1.dp.toPx() } }
    val pageStrokeStyle = remember(strokePx) {
        Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
    }

    LaunchedEffect(Unit) {
        // 2 帧预热：避开冷启首帧 EGL/着色器编译尖峰
        withFrameNanos { }
        withFrameNanos { }
        val openJob = launch {
            openProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = MotionTokens.LAUNCH_BRAND_UNFOLD_MS,
                    easing = MotionTokens.PaperEase
                )
            )
        }
        val wordJob = launch {
            delay(60)
            wordmarkProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = MotionTokens.LAUNCH_BRAND_UNFOLD_MS - 60,
                    easing = MotionTokens.PaperEase
                )
            )
        }
        openJob.join()
        wordJob.join()
        // 展页静定停顿：通知宿主单次挂载主书架并等待首帧落位
        onPrepareShelf()
        withTimeoutOrNull(180L) {
            snapshotFlow { latestShelfPrepared }.first { it }
        }
        withFrameNanos { }
        // 品牌幕开始轻盈上浮淡出的同时触发书架单时钟入场接力
        onRevealStart()
        exitProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = MotionTokens.LAUNCH_BRAND_EXIT_MS,
                easing = MotionTokens.PaperEase
            )
        )
        onFinished()
    }

    val ink = palette.text
    val subtle = palette.secondary

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        if (exitProgress.value < 0.05f) {
                            event.changes.forEach { it.consume() }
                        }
                    }
                }
            }
            .graphicsLayer {
                val e = exitProgress.value
                alpha = (1f - e).coerceIn(0f, 1f)
                translationY = -12.dp.toPx() * e
            }
            .background(palette.background),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            // 纯矢量书脊展页徽记：中轴书脊自然衔接系统 SplashScreen 竖线，向两侧优雅展页
            Canvas(modifier = Modifier.size(width = 104.dp, height = 74.dp)) {
                val p = openProgress.value.coerceIn(0f, 1f)
                val cx = size.width / 2f
                val topY = size.height * 0.14f
                val bottomY = size.height * 0.86f
                val pageHeight = bottomY - topY
                val maxWingW = size.width * 0.40f
                val wingW = maxWingW * p
                val liftY = pageHeight * 0.08f * (1f - 0.35f * p)

                // 中轴书脊线（始终先立起）
                val spineExtend = (0.55f + 0.45f * p).coerceIn(0f, 1f)
                val halfH = pageHeight * 0.5f * spineExtend
                val midY = (topY + bottomY) * 0.5f
                drawLine(
                    color = ink,
                    start = Offset(cx, midY - halfH),
                    end = Offset(cx, midY + halfH),
                    strokeWidth = strokePx,
                    cap = StrokeCap.Round
                )

                if (wingW > 1f) {
                    val wingAlpha = (p * 1.25f).coerceIn(0f, 1f)
                    val pageFill = palette.surface.copy(alpha = 0.65f * wingAlpha)
                    val pageStroke = ink.copy(alpha = 0.92f * wingAlpha)

                    // 左页优雅舒展轮廓（复用 Path.rewind() 零每帧分配）
                    leftPath.rewind()
                    leftPath.moveTo(cx, topY + liftY * 0.35f)
                    leftPath.quadraticTo(
                        cx - wingW * 0.52f,
                        topY - liftY * 0.55f,
                        cx - wingW,
                        topY + liftY * 0.45f
                    )
                    leftPath.lineTo(cx - wingW, bottomY - liftY * 0.15f)
                    leftPath.quadraticTo(
                        cx - wingW * 0.52f,
                        bottomY - liftY * 0.85f,
                        cx,
                        bottomY
                    )
                    leftPath.close()

                    // 右页优雅舒展轮廓（复用 Path.rewind() 零每帧分配）
                    rightPath.rewind()
                    rightPath.moveTo(cx, topY + liftY * 0.35f)
                    rightPath.quadraticTo(
                        cx + wingW * 0.52f,
                        topY - liftY * 0.55f,
                        cx + wingW,
                        topY + liftY * 0.45f
                    )
                    rightPath.lineTo(cx + wingW, bottomY - liftY * 0.15f)
                    rightPath.quadraticTo(
                        cx + wingW * 0.52f,
                        bottomY - liftY * 0.85f,
                        cx,
                        bottomY
                    )
                    rightPath.close()

                    drawPath(leftPath, color = pageFill)
                    drawPath(rightPath, color = pageFill)
                    drawPath(leftPath, color = pageStroke, style = pageStrokeStyle)
                    drawPath(rightPath, color = pageStroke, style = pageStrokeStyle)

                    // 页内极细书纹横线（舒展过半后柔和浮现）
                    val lineAlpha = ((p - 0.35f) / 0.65f).coerceIn(0f, 1f) * 0.32f
                    if (lineAlpha > 0.01f) {
                        val lineColor = subtle.copy(alpha = lineAlpha)
                        val insetInner = wingW * 0.22f
                        val insetOuter = wingW * 0.78f
                        for (i in lineFracs.indices) {
                            val y = topY + pageHeight * lineFracs[i]
                            drawLine(
                                color = lineColor,
                                start = Offset(cx - insetInner, y),
                                end = Offset(cx - insetOuter, y),
                                strokeWidth = thinStrokePx,
                                cap = StrokeCap.Round
                            )
                            drawLine(
                                color = lineColor,
                                start = Offset(cx + insetInner, y),
                                end = Offset(cx + insetOuter, y),
                                strokeWidth = thinStrokePx,
                                cap = StrokeCap.Round
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            // 品牌字标微距浮现
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.graphicsLayer {
                    val w = wordmarkProgress.value
                    alpha = w
                    translationY = 8.dp.toPx() * (1f - w)
                }
            ) {
                Text(
                    text = "枕书",
                    fontFamily = FontFamily.Serif,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 5.sp,
                    color = ink
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = "ZHENSHU",
                    fontSize = 9.sp,
                    letterSpacing = 2.6.sp,
                    color = subtle.copy(alpha = 0.68f)
                )
            }
        }
    }
}

/**
 * 书架首帧微距入场交错容器（1.6.3 单时钟零重建版本）：
 * - 生命周期内锁定初始门禁 slotAnimated，永不在动画结束后切换组合树早返回分支，彻底消灭子树销毁重建卡顿；
 * - 仅在 graphicsLayer 绘制阶段读取父级单时钟 elapsedMsProvider，推进过程零 Compose 重组；
 * - 关闭动画或非首次入场走零开销直通路径。
 */
@Composable
fun ShelfEntranceSlot(
    animateOnColdLaunch: Boolean,
    elapsedMsProvider: () -> Float,
    stepIndex: Int,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val animationsEnabled = rememberAnimationsEnabled()
    val slotAnimated = remember { animateOnColdLaunch && animationsEnabled }
    if (!slotAnimated) {
        Box(modifier = modifier) { content() }
        return
    }
    Box(
        modifier = modifier.graphicsLayer {
            val v = computeStaggeredSlotProgress(
                elapsedMs = elapsedMsProvider(),
                stepIndex = stepIndex,
                durationMs = MotionTokens.STANDARD_MS
            )
            if (v < 0.999f) {
                alpha = v
                translationY = 12.dp.toPx() * (1f - v)
            } else {
                alpha = 1f
                translationY = 0f
            }
        }
    ) {
        content()
    }
}
