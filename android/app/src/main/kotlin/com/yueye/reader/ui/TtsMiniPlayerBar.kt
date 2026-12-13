package com.yueye.reader.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yueye.reader.tts.TTS_MAX_PITCH
import com.yueye.reader.tts.TTS_MAX_RATE
import com.yueye.reader.tts.TTS_MIN_PITCH
import com.yueye.reader.tts.TTS_MIN_RATE
import com.yueye.reader.tts.TtsPlaybackState
import com.yueye.reader.tts.TtsSleepOption
import com.yueye.reader.tts.clampTtsPitch
import com.yueye.reader.tts.clampTtsSpeechRate
import com.yueye.reader.tts.formatSleepCountdown
import com.yueye.reader.tts.formatTtsSentenceProgress
import com.yueye.reader.tts.remainingSleepMillis
import kotlinx.coroutines.delay

/**
 * 1.7.0 书架/导入/设置页全局听书迷你胶囊条：
 * - 显式绑定 colors.surface 与 colors.line 描边，杜绝深色主题 M3 紫偏；
 * - 点击主体直达正在听的书籍进入阅读器；右侧支持播放/暂停与关闭。
 */
@Composable
fun TtsMiniPlayerBar(
    state: TtsPlaybackState,
    colors: ReaderColors,
    onOpenBook: (String) -> Unit,
    onTogglePlayPause: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activeBookId = state.bookId ?: return
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.line),
        shadowElevation = 6.dp,
        modifier = modifier
            .widthIn(max = 420.dp)
            .fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onOpenBook(activeBookId) }
                .padding(start = 14.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            AppIcon(
                token = AppIconToken.HEADPHONES,
                contentDescription = "正在听书",
                size = 18.dp,
                tint = colors.accent
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                Text(
                    text = state.bookTitle.ifBlank { "离线听书" },
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val sub = buildString {
                    if (state.chapterTitle.isNotBlank()) {
                        append(state.chapterTitle)
                        append(" · ")
                    }
                    append(if (state.isPlaying) "朗读中" else "已暂停")
                }
                Text(
                    text = sub,
                    fontSize = 11.sp,
                    color = colors.secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(
                onClick = onTogglePlayPause,
                modifier = Modifier.size(34.dp)
            ) {
                AppIcon(
                    token = if (state.isPlaying) AppIconToken.PAUSE else AppIconToken.PLAY,
                    contentDescription = if (state.isPlaying) "暂停听书" else "继续听书",
                    size = 19.dp,
                    tint = colors.accent
                )
            }
            IconButton(
                onClick = onStop,
                modifier = Modifier.size(32.dp)
            ) {
                AppIcon(
                    token = AppIconToken.CLOSE,
                    contentDescription = "关闭听书",
                    size = 16.dp,
                    tint = colors.secondary,
                    forceNeutral = true
                )
            }
        }
    }
}

/** 独立作用域倒计时徽标：每秒仅刷新自身，绝不触发正文列表重组；暂停时冻结显示剩余时间。 */
@Composable
internal fun TtsSleepCountdownBadge(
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
internal fun ReaderTtsFloatingBar(
    state: TtsPlaybackState,
    expanded: Boolean,
    colors: ReaderColors,
    btnStyle: ButtonStyle,
    modifier: Modifier = Modifier,
    showChapterControls: Boolean = true,
    subtitlePrefix: String? = null,
    onToggleExpand: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onPrevSentence: () -> Unit,
    onNextSentence: () -> Unit,
    onPrevChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onOpenOptions: () -> Unit,
    onStop: () -> Unit
) {
    val displayTitle = remember(state.chapterTitle, subtitlePrefix) {
        val base = state.chapterTitle.ifBlank { "离线听书" }
        if (subtitlePrefix.isNullOrBlank()) base else "$subtitlePrefix · $base"
    }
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
                    if (state.chapterTitle.isNotBlank() || !subtitlePrefix.isNullOrBlank()) {
                        Text(
                            text = displayTitle,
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
                            text = displayTitle,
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
                            if (showChapterControls) {
                                IconButton(onClick = onPrevChapter, modifier = Modifier.size(32.dp)) {
                                    AppIcon(AppIconToken.SKIP_PREV, contentDescription = "上一章", size = 19.dp, tint = colors.text)
                                }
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
                            if (showChapterControls) {
                                IconButton(onClick = onNextChapter, modifier = Modifier.size(32.dp)) {
                                    AppIcon(AppIconToken.SKIP_NEXT, contentDescription = "下一章", size = 19.dp, tint = colors.text)
                                }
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
internal fun TtsOptionsBottomSheet(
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
        SyncSheetSystemBars(isDark)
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
