package com.yueye.reader.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.yueye.reader.data.ImportProgress
import com.yueye.reader.data.ImportStage
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * 1.6.0 模块 2：极简装订进度卡片弹窗（方案 A）
 * - 显式绑定 containerColor = colors.surface，适配全部浅/深主题零 M3 紫偏。
 * - 左侧微型书页翻动装订动画（减弱动态时自动切换为静态书本图标）。
 * - 中部确定平滑进度条 + 4 阶段指示胶囊（读取 · 解析 · 封面 · 落架）。
 * - 底部细粒度阶段文案 + 取消导入按钮。
 */
@Composable
fun BindingImportProgressDialog(
    progress: ImportProgress,
    colors: ReaderColors,
    canCancel: Boolean,
    onCancel: () -> Unit
) {
    val animationsEnabled = rememberAnimationsEnabled()
    val animatedFraction by animateFloatAsState(
        targetValue = progress.overallFraction.coerceIn(0f, 1f),
        animationSpec = if (animationsEnabled) {
            tween(durationMillis = 180, easing = MotionTokens.PaperEase)
        } else {
            snap()
        },
        label = "importOverallFraction"
    )
    val percentText = "${(animatedFraction * 100f).toInt().coerceIn(0, 100)}%"
    val stages = remember { ImportStage.entries }
    val activeOrdinal = progress.stage.ordinal

    Dialog(
        onDismissRequest = { if (canCancel) onCancel() },
        properties = DialogProperties(
            dismissOnBackPress = canCancel,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = true
        )
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = colors.surface,
            border = BorderStroke(1.dp, colors.line),
            shadowElevation = 10.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // 顶部：左侧翻页装订图标 + 右侧标题/批量计数/文件名
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = colors.background,
                        border = BorderStroke(1.dp, colors.line),
                        modifier = Modifier.size(46.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (animationsEnabled && !progress.cancelling) {
                                MiniBookBindingCanvas(
                                    inkColor = colors.accent,
                                    paperColor = colors.surface,
                                    modifier = Modifier.size(30.dp)
                                )
                            } else {
                                AppIcon(
                                    token = AppIconToken.LIBRARY,
                                    contentDescription = null,
                                    size = 22.dp,
                                    tint = colors.accent,
                                    forceNeutral = true
                                )
                            }
                        }
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = if (progress.cancelling) "正在取消导入" else "正在装订入架",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.text,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            val countLabel = if (progress.totalFiles > 1) {
                                "${(progress.fileIndex + 1).coerceIn(1, progress.totalFiles)} / ${progress.totalFiles}"
                            } else {
                                percentText
                            }
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = colors.accentSoft,
                                border = BorderStroke(0.75.dp, colors.accent.copy(alpha = 0.25f))
                            ) {
                                Text(
                                    text = countLabel,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.accent,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = progress.fileName.ifBlank { "准备读取书籍…" },
                                fontSize = 12.5.sp,
                                color = colors.secondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (progress.totalFiles > 1) {
                                Text(
                                    text = percentText,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.secondary,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }

                // 中部：平滑确定进度条
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(99.dp))
                        .background(colors.line)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(animatedFraction.coerceIn(0.03f, 1f))
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(99.dp))
                            .background(colors.accent)
                    )
                }

                // 中部：4 阶段装订指示胶囊（读取 · 解析 · 封面 · 落架）
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    stages.forEachIndexed { idx, stage ->
                        val completed = idx < activeOrdinal
                        val active = idx == activeOrdinal && !progress.cancelling
                        val pillBg = when {
                            active -> colors.accent
                            completed -> colors.accentSoft
                            else -> colors.background
                        }
                        val pillBorder = when {
                            active -> colors.accent
                            completed -> colors.accent.copy(alpha = 0.32f)
                            else -> colors.line
                        }
                        val pillText = when {
                            active -> colors.onAccent
                            completed -> colors.accent
                            else -> colors.secondary.copy(alpha = 0.72f)
                        }
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = pillBg,
                            border = BorderStroke(0.85.dp, pillBorder),
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 5.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = stage.label,
                                    fontSize = 11.sp,
                                    fontWeight = if (active || completed) FontWeight.SemiBold else FontWeight.Normal,
                                    color = pillText,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }

                // 底部：实时细粒度说明 + 取消导入按钮
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = if (progress.cancelling) {
                            "正在安全清理临时文件…"
                        } else {
                            progress.detail.ifBlank { "正在处理…" }
                        },
                        fontSize = 12.sp,
                        color = colors.secondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (canCancel || progress.cancelling) {
                        TextButton(
                            onClick = onCancel,
                            enabled = canCancel && !progress.cancelling
                        ) {
                            Text(
                                text = "取消导入",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (canCancel && !progress.cancelling) colors.accent else colors.secondary
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 纯 Canvas 微型书页翻动装订微动画：
 * 仅在装订进度弹窗可见且系统开启动效时运行，弹窗关闭后自动销毁零后台消耗。
 */
@Composable
private fun MiniBookBindingCanvas(
    inkColor: Color,
    paperColor: Color,
    modifier: Modifier = Modifier
) {
    val infinite = rememberInfiniteTransition(label = "miniBookBinding")
    val flip by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 820, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pageFlip"
    )

    Canvas(modifier = modifier) {
        val cx = size.width * 0.5f
        val topY = size.height * 0.18f
        val bottomY = size.height * 0.84f
        val wingW = size.width * 0.39f
        val strokePx = 1.6.dp.toPx()

        // 书本底壳（左右固定页）
        val basePath = Path().apply {
            moveTo(cx - wingW, topY + 2f)
            lineTo(cx, topY + 4f)
            lineTo(cx + wingW, topY + 2f)
            lineTo(cx + wingW, bottomY)
            lineTo(cx, bottomY + 2f)
            lineTo(cx - wingW, bottomY)
            close()
        }
        drawPath(basePath, color = paperColor)
        drawPath(
            basePath,
            color = inkColor.copy(alpha = 0.88f),
            style = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        // 中轴书脊
        drawLine(
            color = inkColor,
            start = Offset(cx, topY + 4f),
            end = Offset(cx, bottomY + 2f),
            strokeWidth = strokePx,
            cap = StrokeCap.Round
        )

        // 连续向右->左翻折的动态纸页
        val eased = MotionTokens.PaperEase.transform(flip)
        val angle = eased * PI.toFloat()
        val tipX = cx + wingW * cos(angle)
        val liftY = sin(angle) * (size.height * 0.16f)
        val flipPath = Path().apply {
            moveTo(cx, topY + 4f)
            lineTo(tipX, topY + 2f - liftY)
            lineTo(tipX, bottomY - liftY * 0.5f)
            lineTo(cx, bottomY + 2f)
            close()
        }
        drawPath(flipPath, color = paperColor.copy(alpha = 0.92f))
        drawPath(
            flipPath,
            color = inkColor,
            style = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

/**
 * 1.6.0 模块 2：新书落架一次性脉冲容器（~650ms，播完自动清零绝不循环）。
 * 全程走 graphicsLayer 缩放与 drawWithContent 强调描边脉冲，零重组零重排。
 */
@Composable
fun NewBookDropPulseBox(
    active: Boolean,
    accentColor: Color,
    cornerRadius: Dp = 10.dp,
    onPulseFinished: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit
) {
    // 非脉冲态走零开销快速路径：不分配 Animatable、不启动协程、不挂额外绘制层
    if (!active) {
        Box(modifier = modifier, content = content)
        return
    }
    val animationsEnabled = rememberAnimationsEnabled()
    val scaleAnim = remember { Animatable(1f) }
    val ringAlphaAnim = remember { Animatable(0f) }

    LaunchedEffect(animationsEnabled) {
        if (!animationsEnabled) {
            scaleAnim.snapTo(1f)
            ringAlphaAnim.snapTo(0f)
            onPulseFinished()
            return@LaunchedEffect
        }
        scaleAnim.snapTo(0.94f)
        ringAlphaAnim.snapTo(0f)
        val scaleJob = launch {
            scaleAnim.animateTo(
                targetValue = 1.028f,
                animationSpec = tween(durationMillis = 240, easing = MotionTokens.PaperEase)
            )
            scaleAnim.animateTo(
                targetValue = 1f,
                animationSpec = MotionTokens.TactileSpring
            )
        }
        val ringJob = launch {
            ringAlphaAnim.animateTo(
                targetValue = 0.88f,
                animationSpec = tween(durationMillis = 200, easing = MotionTokens.PaperEase)
            )
            ringAlphaAnim.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 450, easing = MotionTokens.PaperEase)
            )
        }
        scaleJob.join()
        ringJob.join()
        onPulseFinished()
    }

    Box(
        modifier = modifier
            .graphicsLayer {
                val s = scaleAnim.value
                scaleX = s
                scaleY = s
            }
            .drawWithContent {
                drawContent()
                val a = ringAlphaAnim.value
                if (a > 0.01f) {
                    val strokePx = 2.5.dp.toPx()
                    val half = strokePx / 2f
                    val radiusPx = cornerRadius.toPx()
                    drawRoundRect(
                        color = accentColor.copy(alpha = a),
                        topLeft = Offset(half, half),
                        size = Size(size.width - strokePx, size.height - strokePx),
                        cornerRadius = CornerRadius(radiusPx, radiusPx),
                        style = Stroke(width = strokePx)
                    )
                }
            }
    ) {
        content()
    }
}
