package com.yueye.reader.ui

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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yueye.reader.core.Chapter
import com.yueye.reader.data.Book
import com.yueye.reader.tts.ReaderTtsManager
import com.yueye.reader.tts.TtsPlaybackState
import com.yueye.reader.tts.shouldShowTtsFollowDetachedBar
import kotlin.math.roundToInt

/** 底部固定 30.dp 极简状态栏：时间/电量 | 章节/页码 | 总进度/预计时长。 */
@Composable
internal fun ReaderCompactFooterBar(
    showTools: Boolean,
    readerMode: Boolean,
    chapter: Chapter,
    chapterIndex: Int,
    totalChapters: Int,
    paginatedPageCounter: String,
    chapterCharPrefixSums: IntArray,
    currentBlock: Int,
    currentPageCharStart: Int,
    latestPercent: Float,
    batteryPercent: Int?,
    currentTimeText: String,
    ttsActiveForBook: Boolean,
    ttsState: TtsPlaybackState,
    colors: ReaderColors
) {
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
            "${chapter.title} · ${chapterIndex + 1}/$totalChapters 章"
        } else {
            val pagePart = paginatedPageCounter.ifBlank { "${chapterIndex + 1}/$totalChapters 章" }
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

/** 1.6.0 模块 4：阅读器轻提示横幅弹簧浮现与柔和淡出。 */
@Composable
internal fun ReaderToastBanner(
    bookId: String,
    syncToast: String?,
    safeInsets: StableReaderSafeInsets,
    palette: ResolvedPalette,
    colors: ReaderColors,
    animationsEnabled: Boolean,
    modifier: Modifier = Modifier
) {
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
        modifier = modifier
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
}

/** 1.2.0 / 1.6.0 极简全幅悬浮顶栏（ΔY = 0px）。 */
@Composable
internal fun ReaderTopBarOverlay(
    visible: Boolean,
    animationsEnabled: Boolean,
    bookTitle: String,
    chapterTitle: String,
    safeInsets: StableReaderSafeInsets,
    colors: ReaderColors,
    showSearchSheet: Boolean,
    isBookmarkedHere: Boolean,
    onExitReader: () -> Unit,
    onOpenSearch: () -> Unit,
    onToggleBookmark: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = visible,
        enter = if (animationsEnabled) {
            slideInVertically(tween(MotionTokens.STANDARD_MS, easing = MotionTokens.PaperEase)) { -it } +
                fadeIn(tween(MotionTokens.MICRO_MS + 40, easing = MotionTokens.PaperEase))
        } else EnterTransition.None,
        exit = if (animationsEnabled) {
            slideOutVertically(tween(MotionTokens.MICRO_MS + 40, easing = MotionTokens.PaperEase)) { -it } +
                fadeOut(tween(MotionTokens.MICRO_MS, easing = MotionTokens.PaperEase))
        } else ExitTransition.None,
        modifier = modifier
    ) {
        val backInteraction = remember { MutableInteractionSource() }
        val backPressed by backInteraction.collectIsPressedAsState()
        val topSearchInteraction = remember { MutableInteractionSource() }
        val topSearchPressed by topSearchInteraction.collectIsPressedAsState()
        val topBookmarkInteraction = remember { MutableInteractionSource() }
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
                        onClick = onExitReader,
                        interactionSource = backInteraction,
                        modifier = Modifier.pressDamping(backInteraction, pressedScale = 0.92f)
                    ) {
                        AppIcon(AppIconToken.ARROW_BACK, "返回书库", active = backPressed)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            bookTitle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp,
                            color = colors.text
                        )
                        Text(
                            chapterTitle,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = colors.secondary
                        )
                    }
                    IconButton(
                        onClick = onOpenSearch,
                        interactionSource = topSearchInteraction,
                        modifier = Modifier.pressDamping(topSearchInteraction, pressedScale = 0.92f)
                    ) {
                        AppIcon(AppIconToken.SEARCH, "书内搜索", active = topSearchPressed || showSearchSheet)
                    }
                    IconButton(
                        onClick = {
                            bookmarkPulseNonce++
                            onToggleBookmark()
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
}

/** 1.2.0 底部居中收束悬浮胶囊 Dock（章节滑块 + 快捷主题条 + 4 项工具按钮）。 */
@Composable
internal fun ReaderBottomDockOverlay(
    visible: Boolean,
    animationsEnabled: Boolean,
    chapters: List<Chapter>,
    chapterIndex: Int,
    settings: ReaderSettings,
    palette: ResolvedPalette,
    colors: ReaderColors,
    safeInsets: StableReaderSafeInsets,
    showQuickThemeStrip: Boolean,
    lastLightTheme: ThemeMode,
    lastDarkTheme: ThemeMode,
    drawerIsOpen: Boolean,
    showSettings: Boolean,
    ttsActiveForBook: Boolean,
    ttsState: TtsPlaybackState,
    onSelectTheme: (ThemeMode) -> Unit,
    onApplyCustomTheme: (CustomThemePreset) -> Unit,
    onOpenStudio: () -> Unit,
    onJumpToChapter: (Int) -> Unit,
    onOpenCatalog: () -> Unit,
    onToggleTts: () -> Unit,
    onToggleQuickThemeStrip: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    var sliderDragging by remember(chapterIndex) { mutableStateOf(false) }
    var sliderDraft by remember(chapterIndex) { mutableFloatStateOf(chapterIndex.toFloat()) }
    val maxChap = (chapters.size - 1).coerceAtLeast(1)
    val previewIdx = if (sliderDragging) sliderDraft.roundToInt().coerceIn(0, chapters.lastIndex) else chapterIndex
    val previewChapter = chapters.getOrNull(previewIdx)

    AnimatedVisibility(
        visible = visible,
        enter = if (animationsEnabled) {
            slideInVertically(tween(MotionTokens.STANDARD_MS, easing = MotionTokens.PaperEase)) { it } +
                fadeIn(tween(MotionTokens.MICRO_MS + 40, easing = MotionTokens.PaperEase))
        } else EnterTransition.None,
        exit = if (animationsEnabled) {
            slideOutVertically(tween(MotionTokens.MICRO_MS + 40, easing = MotionTokens.PaperEase)) { it } +
                fadeOut(tween(MotionTokens.MICRO_MS, easing = MotionTokens.PaperEase))
        } else ExitTransition.None,
        modifier = modifier.fillMaxWidth()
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
                    val previewPct = if (chapters.size <= 1) 100 else ((previewIdx + 1) * 100 / chapters.size)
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
                    onSelectTheme = onSelectTheme,
                    onApplyCustom = onApplyCustomTheme,
                    onOpenStudio = onOpenStudio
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
                            onClick = { onJumpToChapter(chapterIndex - 1) },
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
                                val target = sliderDraft.roundToInt().coerceIn(0, chapters.lastIndex)
                                sliderDragging = false
                                onJumpToChapter(target)
                            },
                            valueRange = 0f..maxChap.toFloat(),
                            enabled = chapters.size > 1,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = { onJumpToChapter(chapterIndex + 1) },
                            enabled = chapterIndex < chapters.lastIndex,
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
                            onClick = onOpenCatalog,
                            interactionSource = dockTocInteraction,
                            modifier = Modifier.pressDamping(dockTocInteraction, pressedScale = 0.94f),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                AppIcon(AppIconToken.TOC, contentDescription = null, size = 19.dp, active = dockTocPressed || drawerIsOpen)
                                Text("目录", fontSize = 11.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        TextButton(
                            onClick = onToggleTts,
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
                            onClick = onToggleQuickThemeStrip,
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
                            onClick = onOpenSettings,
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
}

/** 听书悬浮播控条 + 1.7.1 解锁跟随双向快捷胶囊（绝对定位浮层，严格维持正文 ΔY = 0px）。 */
@Composable
internal fun ReaderTtsOverlayBar(
    loaded: Book,
    ttsActiveForBook: Boolean,
    ttsAutoFollowEnabled: Boolean,
    showTools: Boolean,
    ttsBarExpanded: Boolean,
    ttsState: TtsPlaybackState,
    animationsEnabled: Boolean,
    safeInsets: StableReaderSafeInsets,
    colors: ReaderColors,
    btnStyle: ButtonStyle,
    onReturnToTtsPosition: () -> Unit,
    onStartTtsFromCurrentView: () -> Unit,
    onOpenWeb: (String) -> Unit,
    onToggleExpand: () -> Unit,
    onOpenOptions: () -> Unit,
    modifier: Modifier = Modifier
) {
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
        modifier = modifier.fillMaxWidth()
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
                                .clickable(onClick = onReturnToTtsPosition)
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
                                .clickable(onClick = onStartTtsFromCurrentView)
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
                onToggleExpand = onToggleExpand,
                onTogglePlayPause = { ReaderTtsManager.togglePlayPause() },
                onPrevSentence = { ReaderTtsManager.previousSentence() },
                onNextSentence = { ReaderTtsManager.nextSentence() },
                onPrevChapter = { ReaderTtsManager.previousChapter() },
                onNextChapter = { ReaderTtsManager.nextChapter() },
                onOpenOptions = onOpenOptions,
                onStop = { ReaderTtsManager.stop() }
            )
        }
    }
}
