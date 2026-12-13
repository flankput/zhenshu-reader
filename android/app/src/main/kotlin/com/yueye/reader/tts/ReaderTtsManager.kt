package com.yueye.reader.tts

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Bundle
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import androidx.core.content.ContextCompat
import com.yueye.reader.core.Block
import com.yueye.reader.core.BlockKind
import com.yueye.reader.core.BookParser
import com.yueye.reader.core.Chapter
import com.yueye.reader.data.Book
import com.yueye.reader.data.BookRepository
import com.yueye.reader.data.ReadingStatsRepository
import com.yueye.reader.ui.readerWeightedProgressPercent
import com.yueye.reader.ui.sliceChapterBlocks
import com.yueye.reader.online.Online
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

enum class TtsSleepOption(val minutes: Int?, val label: String) {
    OFF(null, "关闭"),
    MIN_15(15, "15 分钟"),
    MIN_30(30, "30 分钟"),
    MIN_45(45, "45 分钟"),
    MIN_60(60, "60 分钟"),
    END_OF_CHAPTER(0, "播完本章停止")
}

data class TtsVoiceInfo(
    val name: String,
    val label: String,
    val localeTag: String,
    val isOffline: Boolean
)

data class TtsPlaybackState(
    val active: Boolean = false,
    val isPlaying: Boolean = false,
    val bookId: String? = null,
    val bookTitle: String = "",
    val chapterIndex: Int = 0,
    val chapterTitle: String = "",
    val localBlockIndex: Int = 0,
    val sentenceIndex: Int = 0,
    val sentenceCount: Int = 0,
    val activeRawCharStart: Int = 0,
    val activeRawCharEnd: Int = 0,
    val spokenRawCharCursor: Int = 0,
    val speechRate: Float = 1.0f,
    val pitch: Float = 1.0f,
    val voiceName: String = "",
    val availableVoices: List<TtsVoiceInfo> = emptyList(),
    val sleepOption: TtsSleepOption = TtsSleepOption.OFF,
    val sleepDeadlineMs: Long = 0L,
    val sleepRemainingPausedMs: Long = 0L,
    val statusMessage: String? = null,
    val waitingChapter: Int? = null,
    val chapterError: String? = null,
    val isWebSession: Boolean = false,
    val isPrivateSession: Boolean = false,
    val webChapterKey: String = ""
)

data class TtsQueuePosition(
    val chapterIndex: Int,
    val localBlockIndex: Int
)

sealed class TtsAdvanceOutcome {
    data class Next(val position: TtsQueuePosition, val crossedChapter: Boolean) : TtsAdvanceOutcome()
    data class AwaitChapter(val index: Int) : TtsAdvanceOutcome()
    data object StoppedAtChapterEnd : TtsAdvanceOutcome()
    data object EndOfBook : TtsAdvanceOutcome()
}

data class TtsSleepTimerSnapshot(
    val sleepOption: TtsSleepOption,
    val sleepDeadlineMs: Long,
    val sleepRemainingPausedMs: Long
)

const val TTS_MIN_RATE = 0.5f
const val TTS_MAX_RATE = 2.5f
const val TTS_MIN_PITCH = 0.7f
const val TTS_MAX_PITCH = 1.4f
const val TTS_MAX_UTTERANCE_CHARS = 3200
const val TTS_MAX_CONSECUTIVE_ERRORS = 3
const val TTS_DEFAULT_CHARS_PER_SEC = 4.2f
const val TTS_MIN_CALIBRATED_CPS = 2.0f
const val TTS_MAX_CALIBRATED_CPS = 9.0f
const val TTS_CALIBRATION_EMA_ALPHA = 0.25f

fun shouldStopOnTtsError(consecutiveErrors: Int): Boolean =
    consecutiveErrors >= TTS_MAX_CONSECUTIVE_ERRORS

/**
 * 随完整句朗读耗时 EMA 平滑自校准本机引擎 1.0x 语速下的字/秒速率（用于无 onRangeStart 回调时的兜底估算）。
 */
fun updateCalibratedCharsPerSec(
    currentCps: Float,
    spokenChars: Int,
    elapsedMs: Long,
    speechRate: Float
): Float {
    val safeCurrent = currentCps.coerceIn(TTS_MIN_CALIBRATED_CPS, TTS_MAX_CALIBRATED_CPS)
    if (spokenChars < 4 || elapsedMs < 300L) return safeCurrent
    val safeRate = speechRate.coerceIn(TTS_MIN_RATE, TTS_MAX_RATE)
    val observedCps = (spokenChars / (elapsedMs / 1000f)) / safeRate
    val clampedObserved = observedCps.coerceIn(TTS_MIN_CALIBRATED_CPS, TTS_MAX_CALIBRATED_CPS)
    return (safeCurrent * (1f - TTS_CALIBRATION_EMA_ALPHA) + clampedObserved * TTS_CALIBRATION_EMA_ALPHA)
        .coerceIn(TTS_MIN_CALIBRATED_CPS, TTS_MAX_CALIBRATED_CPS)
}

/**
 * 引擎未触发 onRangeStart 时的计时兜底字偏移推算：
 * 按 (elapsedMs / 1000f) * calibratedCharsPerSec * speechRate 推算，并安全对齐英文词首与 UTF-16 代理对边界。
 */
fun estimateSpokenOffsetFallback(
    sentenceText: String,
    baseOffset: Int,
    elapsedMs: Long,
    speechRate: Float,
    calibratedCharsPerSec: Float = TTS_DEFAULT_CHARS_PER_SEC
): Int {
    val len = sentenceText.length
    if (len == 0) return 0
    val safeBase = baseOffset.coerceIn(0, len)
    if (elapsedMs <= 0L || safeBase >= len) return safeBase
    val safeRate = speechRate.coerceIn(TTS_MIN_RATE, TTS_MAX_RATE)
    val safeCps = calibratedCharsPerSec.coerceIn(TTS_MIN_CALIBRATED_CPS, TTS_MAX_CALIBRATED_CPS)
    val delta = ((elapsedMs / 1000f) * safeCps * safeRate).toInt().coerceAtLeast(0)
    if (delta == 0) return safeBase
    val maxBeforeEnd = (len - 1).coerceAtLeast(safeBase)
    val rawTarget = (safeBase + delta).coerceIn(safeBase, maxBeforeEnd)
    val aligned = alignSafeSpokenOffset(sentenceText, rawTarget)
    return aligned.coerceIn(safeBase, len)
}

/**
 * 将句子按 startOffsetInSentence 切片送入 tts.speak(...)：
 * - 自动对齐 UTF-16 代理对、英文单词词首与前导空白；
 * - 若剩余仅为纯空白或纯标点（无实质可朗读内容），返回 null 交由调用方平滑进入下一句。
 */
fun sliceSentenceForUtterance(
    sentenceText: String,
    startOffsetInSentence: Int
): Pair<Int, String>? {
    if (sentenceText.isBlank()) return null
    val safeOffset = alignSafeSpokenOffset(sentenceText, startOffsetInSentence)
    if (safeOffset >= sentenceText.length) return null
    val slice = sentenceText.substring(safeOffset)
    if (slice.isBlank()) return null
    if (safeOffset > 0 && !hasSpeakableContent(slice)) return null
    return safeOffset to slice
}

internal fun mapSentenceSpokenOffsetToRaw(
    map: SpokenTextMap?,
    sentence: TtsSentence,
    spokenOffsetInSentence: Int
): Int {
    if (spokenOffsetInSentence <= 0) return sentence.rawStart
    if (spokenOffsetInSentence >= sentence.text.length) return sentence.rawEnd
    if (map == null || map.spokenToRawStart.isEmpty()) {
        return (sentence.rawStart + spokenOffsetInSentence).coerceIn(sentence.rawStart, sentence.rawEnd)
    }
    val maxIdx = (sentence.spokenEnd - 1).coerceAtLeast(sentence.spokenStart)
    val absSpoken = (sentence.spokenStart + spokenOffsetInSentence).coerceIn(sentence.spokenStart, maxIdx)
    val (rawS, _) = map.mapSpokenToRawSpan(absSpoken, absSpoken + 1)
    return rawS.coerceIn(sentence.rawStart, sentence.rawEnd)
}

fun isSleepDeadlineExpired(deadlineMs: Long, nowMs: Long): Boolean =
    deadlineMs > 0L && nowMs >= deadlineMs

fun clampTtsSpeechRate(rate: Float): Float =
    ((rate * 10f).roundToInt() / 10f).coerceIn(TTS_MIN_RATE, TTS_MAX_RATE)

fun clampTtsPitch(pitch: Float): Float =
    ((pitch * 10f).roundToInt() / 10f).coerceIn(TTS_MIN_PITCH, TTS_MAX_PITCH)

fun isSpeakableBlockKind(kind: BlockKind): Boolean =
    kind != BlockKind.IMAGE && kind != BlockKind.RULE

/** 兼容既有接口的 Markdown 净化函数，同时委托给 1.7.0 文本净化管线。 */
fun stripMarkdownForSpeech(raw: String): String {
    if (raw.isBlank()) return ""
    return sanitizeTextForSpeech(raw).spoken.replace('\n', ' ').replace(Regex("""\s+"""), " ").trim()
}

fun splitTextForUtterance(text: String, maxChars: Int = TTS_MAX_UTTERANCE_CHARS): List<String> {
    val clean = text.trim()
    if (clean.isEmpty()) return emptyList()
    if (clean.length <= maxChars) return listOf(clean)
    val chunks = mutableListOf<String>()
    var start = 0
    val sentenceEnds = "。！？!?；;\n"
    while (start < clean.length) {
        val hardEnd = (start + maxChars).coerceAtMost(clean.length)
        if (hardEnd >= clean.length) {
            chunks += clean.substring(start).trim()
            break
        }
        val minSearch = (start + maxChars / 2).coerceAtLeast(start + 1)
        var split = -1
        for (i in hardEnd - 1 downTo minSearch) {
            if (clean[i] in sentenceEnds) {
                split = i + 1
                break
            }
        }
        val end = if (split > start) split else hardEnd
        val piece = clean.substring(start, end).trim()
        if (piece.isNotEmpty()) chunks += piece
        start = end
    }
    return chunks
}

/**
 * 从指定章节与局部块下标开始查找第一个可朗读块（自动跳过 IMAGE 与 RULE，跨章推进）。
 */
fun findSpeakableAtOrAfter(
    chapters: List<Chapter>,
    blocksByChapter: Map<Int, List<Block>>,
    startChapter: Int,
    startLocalBlock: Int
): TtsQueuePosition? {
    if (chapters.isEmpty()) return null
    val safeStartCh = startChapter.coerceIn(0, chapters.lastIndex)
    for (chIdx in safeStartCh until chapters.size) {
        val chBlocks = blocksByChapter[chIdx].orEmpty()
        val firstIdx = if (chIdx == safeStartCh) startLocalBlock.coerceAtLeast(0) else 0
        for (localIdx in firstIdx until chBlocks.size) {
            if (isSpeakableBlockKind(chBlocks[localIdx].kind)) {
                return TtsQueuePosition(chIdx, localIdx)
            }
        }
    }
    return null
}

/**
 * 向前查找上一个可朗读块（跳过 IMAGE 与 RULE，支持跨章回退）。
 */
fun findPreviousSpeakable(
    chapters: List<Chapter>,
    blocksByChapter: Map<Int, List<Block>>,
    currentChapter: Int,
    currentLocalBlock: Int
): TtsQueuePosition? {
    if (chapters.isEmpty()) return null
    val safeCh = currentChapter.coerceIn(0, chapters.lastIndex)
    for (chIdx in safeCh downTo 0) {
        val chBlocks = blocksByChapter[chIdx].orEmpty()
        if (chBlocks.isEmpty()) continue
        val startIdx = if (chIdx == safeCh) (currentLocalBlock - 1).coerceAtMost(chBlocks.lastIndex) else chBlocks.lastIndex
        for (localIdx in startIdx downTo 0) {
            if (isSpeakableBlockKind(chBlocks[localIdx].kind)) {
                return TtsQueuePosition(chIdx, localIdx)
            }
        }
    }
    return null
}

/**
 * 向后查找下一个可朗读块（跳过 IMAGE 与 RULE，支持跨章前进，不受播完本章限制）。
 */
fun findNextSpeakable(
    chapters: List<Chapter>,
    blocksByChapter: Map<Int, List<Block>>,
    currentChapter: Int,
    currentLocalBlock: Int
): TtsQueuePosition? {
    return when (val out = advanceTtsQueue(chapters, blocksByChapter, currentChapter, currentLocalBlock, TtsSleepOption.OFF)) {
        is TtsAdvanceOutcome.Next -> out.position
        else -> null
    }
}

/**
 * 推进至下一个可朗读块；支持“播完本章停止”与跨章切换判定。
 */
fun advanceTtsQueue(
    chapters: List<Chapter>,
    blocksByChapter: Map<Int, List<Block>>,
    currentChapter: Int,
    currentLocalBlock: Int,
    sleepOption: TtsSleepOption,
    chapterByChapter: Boolean = false
): TtsAdvanceOutcome {
    if (chapters.isEmpty()) return TtsAdvanceOutcome.EndOfBook
    val safeCh = currentChapter.coerceIn(0, chapters.lastIndex)
    val curBlocks = blocksByChapter[safeCh].orEmpty()
    for (localIdx in (currentLocalBlock + 1).coerceAtLeast(0) until curBlocks.size) {
        if (isSpeakableBlockKind(curBlocks[localIdx].kind)) {
            return TtsAdvanceOutcome.Next(TtsQueuePosition(safeCh, localIdx), crossedChapter = false)
        }
    }
    if (sleepOption == TtsSleepOption.END_OF_CHAPTER) {
        return TtsAdvanceOutcome.StoppedAtChapterEnd
    }
    if (safeCh + 1 >= chapters.size) {
        return TtsAdvanceOutcome.EndOfBook
    }
    // 在线书必须先确认相邻章，即使更远处有已缓存、可朗读的段落。
    if (chapterByChapter) return TtsAdvanceOutcome.AwaitChapter(safeCh + 1)
    val nextPos = findSpeakableAtOrAfter(chapters, blocksByChapter, safeCh + 1, 0)
        ?: return TtsAdvanceOutcome.EndOfBook
    return TtsAdvanceOutcome.Next(nextPos, crossedChapter = true)
}

fun findChapterSpeakableStart(
    chapters: List<Chapter>,
    blocksByChapter: Map<Int, List<Block>>,
    targetChapter: Int
): TtsQueuePosition? {
    if (chapters.isEmpty() || targetChapter !in chapters.indices) return null
    val chBlocks = blocksByChapter[targetChapter].orEmpty()
    for (localIdx in chBlocks.indices) {
        if (isSpeakableBlockKind(chBlocks[localIdx].kind)) {
            return TtsQueuePosition(targetChapter, localIdx)
        }
    }
    return null
}

fun computeSleepDeadlineMs(option: TtsSleepOption, nowMs: Long): Long {
    val mins = option.minutes ?: return 0L
    if (mins <= 0) return 0L
    return nowMs + mins * 60_000L
}

fun remainingSleepMillis(deadlineMs: Long, nowMs: Long): Long =
    if (deadlineMs <= 0L) 0L else (deadlineMs - nowMs).coerceAtLeast(0L)

/** 暂停听书时挂起定时休眠倒计时，冻结剩余毫秒数至 sleepRemainingPausedMs。 */
fun freezeSleepTimerOnPause(
    option: TtsSleepOption,
    deadlineMs: Long,
    existingPausedMs: Long,
    nowMs: Long
): TtsSleepTimerSnapshot {
    val mins = option.minutes
    if (mins == null || mins <= 0) {
        return TtsSleepTimerSnapshot(option, sleepDeadlineMs = 0L, sleepRemainingPausedMs = 0L)
    }
    val frozen = if (deadlineMs > 0L) remainingSleepMillis(deadlineMs, nowMs) else existingPausedMs.coerceAtLeast(0L)
    return TtsSleepTimerSnapshot(option, sleepDeadlineMs = 0L, sleepRemainingPausedMs = frozen)
}

/** 恢复听书时按冻结剩余时间重建 sleepDeadlineMs。 */
fun restoreSleepTimerOnResume(
    option: TtsSleepOption,
    deadlineMs: Long,
    pausedMs: Long,
    nowMs: Long
): TtsSleepTimerSnapshot {
    val mins = option.minutes
    if (mins == null || mins <= 0) {
        return TtsSleepTimerSnapshot(option, sleepDeadlineMs = 0L, sleepRemainingPausedMs = 0L)
    }
    if (pausedMs > 0L) {
        return TtsSleepTimerSnapshot(option, sleepDeadlineMs = nowMs + pausedMs, sleepRemainingPausedMs = 0L)
    }
    return TtsSleepTimerSnapshot(option, sleepDeadlineMs = deadlineMs, sleepRemainingPausedMs = 0L)
}

fun formatSleepCountdown(remainingMs: Long): String {
    val totalSec = ((remainingMs + 999L) / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return "%02d:%02d".format(mins, secs)
}

/**
 * 纯 Kotlin 句子级听书状态机（零 Android 框架依赖，供 ReaderTtsManager 与 JVM 单元测试共享）：
 * 统一封装逐字/词首精准暂停续播、多次暂停累加零漂移、无 onRangeStart 自校准兜底、
 * 调速/调音调/换音色字级无缝续播、上一句/下一句跨段跨章、休眠倒计时冻结与重建。
 */
internal class TtsPlaybackController(
    private val chapters: List<Chapter>,
    private val blocksByChapter: Map<Int, List<Block>>,
    private val readBlockRaw: (Block) -> String,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val elapsedMs: () -> Long = nowMs
) {
    var state: TtsPlaybackState = TtsPlaybackState()
        private set

    var currentSpokenMap: SpokenTextMap? = null
        private set
    var currentSentences: List<TtsSentence> = emptyList()
        private set
    var currentSentenceIndex: Int = 0
        private set
    var currentIntraSentenceRawOffset: Int = 0
        private set
    var currentSpokenOffsetInSentence: Int = 0
        private set
    var activeUtteranceBaseOffset: Int = 0
        private set
    var activeUtteranceStartElapsedMs: Long = 0L
        private set
    var activeUtteranceSpokenLength: Int = 0
        private set
    var receivedRangeStartForUtterance: Boolean = false
        private set
    var calibratedCharsPerSec: Float = TTS_DEFAULT_CHARS_PER_SEC
        private set
    var currentUtteranceText: String = ""
        private set

    fun start(
        bookId: String,
        bookTitle: String,
        startChapter: Int,
        startLocalBlock: Int,
        speechRate: Float,
        voiceName: String,
        startRawCharOffset: Int = 0,
        pitch: Float = 1.0f
    ): TtsSentence? {
        val firstPos = findSpeakableAtOrAfter(chapters, blocksByChapter, startChapter, startLocalBlock)
            ?: return null
        val effectiveOffset = if (firstPos.chapterIndex == startChapter && firstPos.localBlockIndex == startLocalBlock) {
            startRawCharOffset.coerceAtLeast(0)
        } else 0
        currentSpokenOffsetInSentence = 0
        activeUtteranceBaseOffset = 0
        activeUtteranceStartElapsedMs = 0L
        activeUtteranceSpokenLength = 0
        receivedRangeStartForUtterance = false
        currentUtteranceText = ""
        state = state.copy(
            active = true,
            isPlaying = true,
            bookId = bookId,
            bookTitle = bookTitle,
            speechRate = clampTtsSpeechRate(speechRate),
            pitch = clampTtsPitch(pitch),
            voiceName = voiceName,
            sleepRemainingPausedMs = 0L,
            statusMessage = null
        )
        return loadBlockAt(firstPos, startRawCharOffset = effectiveOffset, jumpToLastSentence = false)
    }

    fun pause(statusNotice: String? = null): TtsResumePoint? {
        val cur = state
        if (!cur.active) return null
        if (cur.isPlaying) {
            snapshotCurrentOffsetForInterrupt()
        }
        activeUtteranceStartElapsedMs = 0L
        val latest = state
        val frozen = freezeSleepTimerOnPause(latest.sleepOption, latest.sleepDeadlineMs, latest.sleepRemainingPausedMs, nowMs())
        state = latest.copy(
            isPlaying = false,
            sleepDeadlineMs = frozen.sleepDeadlineMs,
            sleepRemainingPausedMs = frozen.sleepRemainingPausedMs,
            statusMessage = statusNotice ?: latest.statusMessage
        )
        return currentResumePoint()
    }

    fun resume(): TtsSentence? {
        val cur = state
        if (!cur.active) return null
        val restored = restoreSleepTimerOnResume(cur.sleepOption, cur.sleepDeadlineMs, cur.sleepRemainingPausedMs, nowMs())
        val mins = cur.sleepOption.minutes
        if ((mins != null && mins > 0 && restored.sleepDeadlineMs <= 0L) ||
            isSleepDeadlineExpired(restored.sleepDeadlineMs, nowMs())
        ) {
            state = cur.copy(
                active = false,
                isPlaying = false,
                sleepOption = TtsSleepOption.OFF,
                sleepDeadlineMs = 0L,
                sleepRemainingPausedMs = 0L,
                statusMessage = "定时休眠已到，已停止听书"
            )
            return null
        }
        state = cur.copy(
            isPlaying = true,
            sleepDeadlineMs = restored.sleepDeadlineMs,
            sleepRemainingPausedMs = 0L,
            statusMessage = null
        )
        return prepareSentenceUtterance(currentSentenceIndex, currentSpokenOffsetInSentence)
    }

    fun setSpeechRate(rate: Float): TtsSentence? {
        val clamped = clampTtsSpeechRate(rate)
        if (kotlin.math.abs(clamped - state.speechRate) < 0.001f) return null
        if (state.active && state.isPlaying) {
            snapshotCurrentOffsetForInterrupt()
        }
        state = state.copy(speechRate = clamped)
        return if (state.active && state.isPlaying) {
            prepareSentenceUtterance(currentSentenceIndex, currentSpokenOffsetInSentence)
        } else null
    }

    fun setPitch(pitch: Float): TtsSentence? {
        val clamped = clampTtsPitch(pitch)
        if (kotlin.math.abs(clamped - state.pitch) < 0.001f) return null
        if (state.active && state.isPlaying) {
            snapshotCurrentOffsetForInterrupt()
        }
        state = state.copy(pitch = clamped)
        return if (state.active && state.isPlaying) {
            prepareSentenceUtterance(currentSentenceIndex, currentSpokenOffsetInSentence)
        } else null
    }

    fun setVoice(voiceName: String): TtsSentence? {
        if (voiceName == state.voiceName) return null
        if (state.active && state.isPlaying) {
            snapshotCurrentOffsetForInterrupt()
        }
        state = state.copy(voiceName = voiceName)
        return if (state.active && state.isPlaying) {
            prepareSentenceUtterance(currentSentenceIndex, currentSpokenOffsetInSentence)
        } else null
    }

    fun setSleepOption(option: TtsSleepOption) {
        val mins = option.minutes
        if (state.active && !state.isPlaying && mins != null && mins > 0) {
            state = state.copy(
                sleepOption = option,
                sleepDeadlineMs = 0L,
                sleepRemainingPausedMs = mins * 60_000L
            )
        } else {
            val deadline = computeSleepDeadlineMs(option, nowMs())
            state = state.copy(
                sleepOption = option,
                sleepDeadlineMs = deadline,
                sleepRemainingPausedMs = 0L
            )
        }
    }

    fun onUtteranceStarted() {
        if (!receivedRangeStartForUtterance) {
            activeUtteranceStartElapsedMs = elapsedMs()
        }
    }

    fun onRangeStart(spokenOffsetInUtterance: Int) {
        val sentence = currentSentences.getOrNull(currentSentenceIndex) ?: return
        receivedRangeStartForUtterance = true
        val absInSentence = (activeUtteranceBaseOffset + spokenOffsetInUtterance.coerceAtLeast(0))
            .coerceIn(activeUtteranceBaseOffset, sentence.text.length)
        currentSpokenOffsetInSentence = absInSentence
        val rawS = mapSentenceSpokenOffsetToRaw(currentSpokenMap, sentence, absInSentence)
        currentIntraSentenceRawOffset = rawS
        state = state.copy(spokenRawCharCursor = rawS)
    }

    fun previousSentence(): TtsSentence? {
        val cur = state
        if (!cur.active) return null
        if (currentSentences.isNotEmpty() && currentSentenceIndex > 0) {
            return prepareSentenceUtterance(currentSentenceIndex - 1, startOffsetInSentence = 0)
        }
        var searchPos = TtsQueuePosition(cur.chapterIndex, cur.localBlockIndex)
        while (true) {
            val prevPos = findPreviousSpeakable(chapters, blocksByChapter, searchPos.chapterIndex, searchPos.localBlockIndex)
                ?: return null
            val loaded = loadBlockAt(prevPos, startRawCharOffset = 0, jumpToLastSentence = true)
            if (loaded != null) return loaded
            searchPos = prevPos
        }
    }

    fun nextSentence(): TtsSentence? {
        val cur = state
        if (!cur.active) return null
        if (currentSentences.isNotEmpty() && currentSentenceIndex + 1 < currentSentences.size) {
            return prepareSentenceUtterance(currentSentenceIndex + 1, startOffsetInSentence = 0)
        }
        var searchPos = TtsQueuePosition(cur.chapterIndex, cur.localBlockIndex)
        while (true) {
            val nextPos = findNextSpeakable(chapters, blocksByChapter, searchPos.chapterIndex, searchPos.localBlockIndex)
                ?: return null
            val loaded = loadBlockAt(nextPos, startRawCharOffset = 0, jumpToLastSentence = false)
            if (loaded != null) return loaded
            searchPos = nextPos
        }
    }

    fun onSentenceCompleted(): Pair<TtsSentence?, TtsAdvanceOutcome?> {
        if (!state.active) return null to null
        if (activeUtteranceStartElapsedMs > 0L && activeUtteranceSpokenLength >= 4) {
            val elapsed = (elapsedMs() - activeUtteranceStartElapsedMs).coerceAtLeast(0L)
            calibratedCharsPerSec = updateCalibratedCharsPerSec(
                currentCps = calibratedCharsPerSec,
                spokenChars = activeUtteranceSpokenLength,
                elapsedMs = elapsed,
                speechRate = state.speechRate
            )
        }
        activeUtteranceStartElapsedMs = 0L
        if (currentSentences.isNotEmpty() && currentSentenceIndex + 1 < currentSentences.size) {
            return prepareSentenceUtterance(currentSentenceIndex + 1, startOffsetInSentence = 0) to null
        }
        var curCh = state.chapterIndex
        var curBlk = state.localBlockIndex
        while (true) {
            when (val outcome = advanceTtsQueue(chapters, blocksByChapter, curCh, curBlk, state.sleepOption)) {
                is TtsAdvanceOutcome.Next -> {
                    val loaded = loadBlockAt(outcome.position, startRawCharOffset = 0, jumpToLastSentence = false)
                    if (loaded != null) return loaded to outcome
                    curCh = outcome.position.chapterIndex
                    curBlk = outcome.position.localBlockIndex
                }
                is TtsAdvanceOutcome.AwaitChapter -> return null to outcome
                TtsAdvanceOutcome.StoppedAtChapterEnd -> return null to TtsAdvanceOutcome.StoppedAtChapterEnd
                TtsAdvanceOutcome.EndOfBook -> return null to TtsAdvanceOutcome.EndOfBook
            }
        }
    }

    fun currentResumePoint(): TtsResumePoint? {
        val bid = state.bookId ?: return null
        val cursorRaw = state.spokenRawCharCursor.coerceAtLeast(state.activeRawCharStart)
        return TtsResumePoint(
            bookId = bid,
            chapterIndex = state.chapterIndex,
            localBlockIndex = state.localBlockIndex,
            rawCharOffset = cursorRaw,
            sentenceIndex = currentSentenceIndex,
            updatedAt = nowMs()
        )
    }

    private fun snapshotCurrentOffsetForInterrupt() {
        val sentence = currentSentences.getOrNull(currentSentenceIndex) ?: return
        if (receivedRangeStartForUtterance || activeUtteranceStartElapsedMs <= 0L) return
        val elapsed = (elapsedMs() - activeUtteranceStartElapsedMs).coerceAtLeast(0L)
        val estimated = estimateSpokenOffsetFallback(
            sentenceText = sentence.text,
            baseOffset = activeUtteranceBaseOffset,
            elapsedMs = elapsed,
            speechRate = state.speechRate,
            calibratedCharsPerSec = calibratedCharsPerSec
        )
        if (estimated > currentSpokenOffsetInSentence) {
            currentSpokenOffsetInSentence = estimated
            val rawS = mapSentenceSpokenOffsetToRaw(currentSpokenMap, sentence, estimated)
            currentIntraSentenceRawOffset = rawS
            state = state.copy(spokenRawCharCursor = rawS)
        }
    }

    private fun prepareSentenceUtterance(index: Int, startOffsetInSentence: Int): TtsSentence? {
        if (currentSentences.isEmpty()) return null
        val safeIdx = index.coerceIn(0, currentSentences.lastIndex)
        val sentence = currentSentences[safeIdx]
        val sliced = sliceSentenceForUtterance(sentence.text, startOffsetInSentence)
        if (sliced == null) {
            currentSentenceIndex = safeIdx
            activeUtteranceStartElapsedMs = 0L
            return onSentenceCompleted().first
        }
        val (safeOffset, utteranceText) = sliced
        currentSentenceIndex = safeIdx
        activeUtteranceBaseOffset = safeOffset
        currentSpokenOffsetInSentence = safeOffset
        currentUtteranceText = utteranceText
        activeUtteranceSpokenLength = utteranceText.length
        receivedRangeStartForUtterance = false
        activeUtteranceStartElapsedMs = if (state.isPlaying) elapsedMs() else 0L
        val rawCursor = mapSentenceSpokenOffsetToRaw(currentSpokenMap, sentence, safeOffset)
        currentIntraSentenceRawOffset = rawCursor
        state = state.copy(
            sentenceIndex = safeIdx,
            sentenceCount = currentSentences.size,
            activeRawCharStart = sentence.rawStart,
            activeRawCharEnd = sentence.rawEnd,
            spokenRawCharCursor = rawCursor
        )
        return sentence
    }

    private fun loadBlockAt(pos: TtsQueuePosition, startRawCharOffset: Int, jumpToLastSentence: Boolean): TtsSentence? {
        val blk = blocksByChapter[pos.chapterIndex]?.getOrNull(pos.localBlockIndex) ?: return null
        if (!isSpeakableBlockKind(blk.kind)) return null
        val (map, sentences) = segmentBlockForSpeech(readBlockRaw(blk))
        if (sentences.isEmpty()) return null
        currentSpokenMap = map
        currentSentences = sentences
        val targetIdx = when {
            jumpToLastSentence -> sentences.lastIndex
            startRawCharOffset > 0 -> findSentenceIndexAtRawOffset(sentences, startRawCharOffset)
            else -> 0
        }
        val chosen = sentences[targetIdx]
        val initialOffset = if (!jumpToLastSentence && startRawCharOffset > chosen.rawStart) {
            findSpokenOffsetInSentenceForRawOffset(map, chosen, startRawCharOffset)
        } else 0
        val chTitle = chapters.getOrNull(pos.chapterIndex)?.title.orEmpty()
        state = state.copy(
            chapterIndex = pos.chapterIndex,
            chapterTitle = chTitle,
            localBlockIndex = pos.localBlockIndex
        )
        return prepareSentenceUtterance(targetIdx, initialOffset)
    }
}

/**
 * 进程内单例离线听书管理器（1.7.0 句子级内核）：
 * - 句子级切分与 SpokenTextMap 原文区间反投影，支持句级高亮与精确断点；
 * - 覆盖 API 26+ onRangeStart 实时追踪句内偏移，暂停/调速/调音调/换音色/短暂失焦恢复均零回滚；
 * - 暂停冻结休眠倒计时，恢复按剩余时间重建；
 * - 联动 TtsBookmarkStore 持久化续听断点与 ReadingStatsRepository 按播放段结算听书时长；
 * - 联动 ReaderTtsService（含 MediaSession 与防外放监听）实现后台/锁屏/耳机线控完整体验。
 */
object ReaderTtsManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(TtsPlaybackState())
    val state: StateFlow<TtsPlaybackState> = _state.asStateFlow()
    private val _progressRevision = MutableStateFlow(0L)
    val progressRevision: StateFlow<Long> = _progressRevision.asStateFlow()
    @Volatile
    var pendingPersistJob: Job? = null
        private set
    private var lastProgressPersistElapsedMs: Long = 0L

    private var appContext: Context? = null
    private var bookmarkStore: TtsBookmarkStore? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var ttsInitializing = false

    private var currentBook: Book? = null
    private var currentRepo: BookRepository? = null
    private var blocksByChapter: Map<Int, List<Block>> = emptyMap()

    private var loadedBlockKey: Pair<Int, Int>? = null
    private var currentSpokenMap: SpokenTextMap? = null
    private var currentSentences: List<TtsSentence> = emptyList()
    private var currentSentenceIndex = 0
    private var currentIntraSentenceRawOffset = 0
    private var currentSpokenOffsetInSentence = 0
    private var activeUtteranceBaseOffset = 0
    private var activeUtteranceStartElapsedMs = 0L
    private var activeUtteranceSpokenLength = 0
    private var receivedRangeStartForUtterance = false
    private var calibratedCharsPerSec = TTS_DEFAULT_CHARS_PER_SEC
    private var pendingStartRawCharOffset = 0
    private var pendingJumpToLastSentence = false

    private var activeUtteranceId: String? = null
    private var consecutiveErrors = 0
    private var speakJob: Job? = null
    private var sleepJob: Job? = null
    private var prefetchJob: Job? = null
    private data class ChapterRequest(val index: Int, val lastSentence: Boolean, val automatic: Boolean)
    private var pendingChapter: ChapterRequest? = null

    private var playingSegmentStartElapsedMs: Long = 0L
    private var statsFlushJob: Job? = null

    private var webSessionActive = false
    private var webPrivateMode = false
    private var webChapterData: WebTtsChapterData? = null
    private var webProvider: WebTtsChapterProvider? = null
    private var webChapterJob: Job? = null

    private var audioManager: AudioManager? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var resumeAfterTransientLoss = false

    private val focusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                resumeAfterTransientLoss = false
                if (_state.value.isPlaying) pause()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                if (_state.value.isPlaying) {
                    resumeAfterTransientLoss = true
                    snapshotCurrentOffsetForInterrupt()
                    val book = currentBook
                    val cur = _state.value
                    if (book != null && cur.active) {
                        val cursorRaw = cur.spokenRawCharCursor.coerceAtLeast(cur.activeRawCharStart)
                        saveBookmarkNow(book.id, cur.chapterIndex, cur.localBlockIndex, cursorRaw, currentSentenceIndex)
                    }
                    pauseInternal(keepFocus = true)
                }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                if (resumeAfterTransientLoss && _state.value.active && !_state.value.isPlaying) {
                    resumeAfterTransientLoss = false
                    resume()
                }
            }
        }
    }

    private fun ensureBookmarkStore(context: Context): TtsBookmarkStore {
        return bookmarkStore ?: TtsBookmarkStore(context.applicationContext).also { bookmarkStore = it }
    }

    fun loadBookmark(context: Context, bookId: String): TtsResumePoint? =
        ensureBookmarkStore(context).load(bookId)

    fun start(
        context: Context,
        book: Book,
        repo: BookRepository,
        startChapter: Int,
        startLocalBlock: Int,
        speechRate: Float,
        voiceName: String,
        startRawCharOffset: Int = 0,
        pitch: Float = 1.0f
    ) {
        val ctx = context.applicationContext
        appContext = ctx
        ensureBookmarkStore(ctx)
        webChapterJob?.cancel()
        webChapterJob = null
        webSessionActive = false
        webPrivateMode = false
        webChapterData = null
        webProvider = null
        val blocks = if (book.online == null) book.blocks.groupBy { it.chapter } else
            mapOf(startChapter to sliceChapterBlocks(book.chapters, book.blocks, startChapter))
        val firstPos = findSpeakableAtOrAfter(book.chapters, blocks, startChapter, startLocalBlock)
        if (firstPos == null) {
            _state.value = _state.value.copy(statusMessage = "当前位置之后没有可朗读的正文")
            return
        }

        flushListeningStats(stopTimer = true)
        currentBook = book
        currentRepo = repo
        consecutiveErrors = 0
        blocksByChapter = blocks
        pendingChapter = null
        prefetchJob?.cancel()
        val effectiveOffset = if (firstPos.chapterIndex == startChapter && firstPos.localBlockIndex == startLocalBlock) {
            startRawCharOffset.coerceAtLeast(0)
        } else 0

        // 立即终止旧朗读任务并清空 activeUtteranceId，防止切换起播页（「从本页开听」）时旧句 onDone 竞态跳过目标段
        activeUtteranceId = null
        speakJob?.cancel()
        runCatching { tts?.stop() }

        loadedBlockKey = null
        currentSpokenMap = null
        currentSentences = emptyList()
        currentSentenceIndex = 0
        currentIntraSentenceRawOffset = effectiveOffset
        currentSpokenOffsetInSentence = 0
        activeUtteranceBaseOffset = 0
        activeUtteranceStartElapsedMs = 0L
        activeUtteranceSpokenLength = 0
        receivedRangeStartForUtterance = false
        pendingStartRawCharOffset = effectiveOffset
        pendingJumpToLastSentence = false

        val clampedRate = clampTtsSpeechRate(speechRate)
        val clampedPitch = clampTtsPitch(pitch)
        val chTitle = book.chapters.getOrNull(firstPos.chapterIndex)?.title.orEmpty()

        val prev = _state.value
        val restoredSleep = restoreSleepTimerOnResume(
            prev.sleepOption,
            prev.sleepDeadlineMs,
            prev.sleepRemainingPausedMs,
            System.currentTimeMillis()
        )
        _state.value = prev.copy(
            active = true,
            isPlaying = true,
            bookId = book.id,
            bookTitle = book.title,
            chapterIndex = firstPos.chapterIndex,
            chapterTitle = chTitle,
            localBlockIndex = firstPos.localBlockIndex,
            sentenceIndex = 0,
            sentenceCount = 0,
            activeRawCharStart = effectiveOffset,
            activeRawCharEnd = effectiveOffset,
            spokenRawCharCursor = effectiveOffset,
            speechRate = clampedRate,
            pitch = clampedPitch,
            voiceName = voiceName,
            sleepDeadlineMs = restoredSleep.sleepDeadlineMs,
            sleepRemainingPausedMs = 0L,
            statusMessage = null,
            waitingChapter = null,
            chapterError = null,
            isWebSession = false,
            isPrivateSession = false,
            webChapterKey = ""
        )
        if (restoredSleep.sleepDeadlineMs > 0L) {
            scheduleSleepJob(restoredSleep.sleepDeadlineMs)
        }
        startListeningStatsTimer()
        prefetchNext()
        ensureEngineAndSpeak(ctx)
    }

    private fun buildWebChapterSyntheticBook(data: WebTtsChapterData): Pair<Book, Map<Int, List<Block>>> {
        val blocks = data.lines.indices.map { idx ->
            Block(index = idx, chapter = 0, start = 0L, end = data.lines[idx].length.toLong(), kind = BlockKind.PARAGRAPH)
        }
        val chapters = listOf(Chapter(index = 0, title = data.chapterTitle, start = 0L, end = 0L, blockStart = 0, blockEnd = blocks.size))
        val book = Book(
            id = "web-tts:${data.chapterKey}",
            title = data.bookTitle.ifBlank { data.chapterTitle },
            format = "WEB",
            sourceName = "web",
            chapters = chapters,
            blocks = blocks,
            images = emptySet(),
            cover = null,
            missingImages = emptyList(),
            bytes = 0L,
            createdAt = 0L,
            lastReadAt = 0L,
            chapterIndex = 0,
            percent = 0f,
            anchor = "",
            scroll = 0
        )
        return book to mapOf(0 to blocks)
    }

    fun startWeb(
        context: Context,
        chapter: WebTtsChapterData,
        privateMode: Boolean,
        speechRate: Float,
        voiceName: String,
        startLocalBlock: Int = 0,
        startRawCharOffset: Int = 0,
        pitch: Float = 1.0f,
        provider: WebTtsChapterProvider
    ) {
        val ctx = context.applicationContext
        appContext = ctx
        webChapterJob?.cancel()
        webChapterJob = null
        flushListeningStats(stopTimer = true)

        val (syntheticBook, blocks) = buildWebChapterSyntheticBook(chapter)
        val firstPos = findSpeakableAtOrAfter(syntheticBook.chapters, blocks, 0, startLocalBlock)
        if (firstPos == null) {
            _state.value = _state.value.copy(statusMessage = "当前章节没有可朗读的正文")
            return
        }

        webSessionActive = true
        webPrivateMode = privateMode
        webChapterData = chapter
        webProvider = provider
        currentBook = syntheticBook
        currentRepo = null
        consecutiveErrors = 0
        blocksByChapter = blocks
        pendingChapter = null
        prefetchJob?.cancel()

        val effectiveOffset = if (firstPos.localBlockIndex == startLocalBlock) {
            startRawCharOffset.coerceAtLeast(0)
        } else 0

        activeUtteranceId = null
        speakJob?.cancel()
        runCatching { tts?.stop() }

        loadedBlockKey = null
        currentSpokenMap = null
        currentSentences = emptyList()
        currentSentenceIndex = 0
        currentIntraSentenceRawOffset = effectiveOffset
        currentSpokenOffsetInSentence = 0
        activeUtteranceBaseOffset = 0
        activeUtteranceStartElapsedMs = 0L
        activeUtteranceSpokenLength = 0
        receivedRangeStartForUtterance = false
        pendingStartRawCharOffset = effectiveOffset
        pendingJumpToLastSentence = false

        val clampedRate = clampTtsSpeechRate(speechRate)
        val clampedPitch = clampTtsPitch(pitch)
        val prev = _state.value
        val restoredSleep = restoreSleepTimerOnResume(
            prev.sleepOption,
            prev.sleepDeadlineMs,
            prev.sleepRemainingPausedMs,
            System.currentTimeMillis()
        )
        _state.value = prev.copy(
            active = true,
            isPlaying = true,
            bookId = syntheticBook.id,
            bookTitle = chapter.bookTitle.ifBlank { chapter.chapterTitle },
            chapterIndex = 0,
            chapterTitle = chapter.chapterTitle,
            localBlockIndex = firstPos.localBlockIndex,
            sentenceIndex = 0,
            sentenceCount = 0,
            activeRawCharStart = effectiveOffset,
            activeRawCharEnd = effectiveOffset,
            spokenRawCharCursor = effectiveOffset,
            speechRate = clampedRate,
            pitch = clampedPitch,
            voiceName = voiceName,
            sleepDeadlineMs = restoredSleep.sleepDeadlineMs,
            sleepRemainingPausedMs = 0L,
            statusMessage = null,
            waitingChapter = null,
            chapterError = null,
            isWebSession = true,
            isPrivateSession = privateMode,
            webChapterKey = chapter.chapterKey
        )
        if (restoredSleep.sleepDeadlineMs > 0L) {
            scheduleSleepJob(restoredSleep.sleepDeadlineMs)
        }
        startListeningStatsTimer()
        ensureEngineAndSpeak(ctx)
    }

    fun stopWebSession() {
        webChapterJob?.cancel()
        webChapterJob = null
        if (webSessionActive || _state.value.isWebSession) {
            stop(statusNotice = null, persistProgress = false)
            currentBook = null
            blocksByChapter = emptyMap()
        } else if (!_state.value.active && _state.value.statusMessage != null) {
            clearStatusMessage()
        }
        webSessionActive = false
        webPrivateMode = false
        webChapterData = null
        webProvider = null
    }

    fun togglePlayPause() {
        val cur = _state.value
        if (!cur.active) return
        if (cur.isPlaying) pause() else resume()
    }

    fun pauseForBecomingNoisy() {
        if (_state.value.active && _state.value.isPlaying) {
            pause(statusNotice = "耳机已断开，已自动暂停")
        }
    }

    private fun snapshotCurrentOffsetForInterrupt() {
        val sentence = currentSentences.getOrNull(currentSentenceIndex) ?: return
        if (receivedRangeStartForUtterance || activeUtteranceStartElapsedMs <= 0L) return
        val elapsed = (SystemClock.elapsedRealtime() - activeUtteranceStartElapsedMs).coerceAtLeast(0L)
        val estimated = estimateSpokenOffsetFallback(
            sentenceText = sentence.text,
            baseOffset = activeUtteranceBaseOffset,
            elapsedMs = elapsed,
            speechRate = _state.value.speechRate,
            calibratedCharsPerSec = calibratedCharsPerSec
        )
        if (estimated > currentSpokenOffsetInSentence) {
            currentSpokenOffsetInSentence = estimated
            val rawCursor = mapSentenceSpokenOffsetToRaw(currentSpokenMap, sentence, estimated)
            currentIntraSentenceRawOffset = rawCursor
            if (_state.value.spokenRawCharCursor != rawCursor) {
                _state.value = _state.value.copy(spokenRawCharCursor = rawCursor)
            }
        }
    }

    fun pause(statusNotice: String? = null) {
        resumeAfterTransientLoss = false
        if (_state.value.active && _state.value.isPlaying) {
            snapshotCurrentOffsetForInterrupt()
        }
        val book = currentBook
        val cur = _state.value
        if (book != null && cur.active) {
            val cursorRaw = cur.spokenRawCharCursor.coerceAtLeast(cur.activeRawCharStart)
            saveBookmarkNow(book.id, cur.chapterIndex, cur.localBlockIndex, cursorRaw, currentSentenceIndex)
            persistCurrentProgress(book, TtsQueuePosition(cur.chapterIndex, cur.localBlockIndex), rawCharOffset = cursorRaw)
        }
        pauseInternal(keepFocus = false, statusNotice = statusNotice)
    }

    private fun pauseInternal(keepFocus: Boolean, statusNotice: String? = null) {
        prefetchJob?.cancel()
        if (_state.value.active && _state.value.isPlaying) {
            snapshotCurrentOffsetForInterrupt()
        }
        activeUtteranceStartElapsedMs = 0L
        flushListeningStats(stopTimer = true)
        activeUtteranceId = null
        speakJob?.cancel()
        sleepJob?.cancel()
        sleepJob = null
        runCatching { tts?.stop() }
        if (!keepFocus) abandonAudioFocus()
        val cur = _state.value
        if (cur.active) {
            val frozen = freezeSleepTimerOnPause(
                option = cur.sleepOption,
                deadlineMs = cur.sleepDeadlineMs,
                existingPausedMs = cur.sleepRemainingPausedMs,
                nowMs = System.currentTimeMillis()
            )
            _state.value = cur.copy(
                isPlaying = false,
                sleepDeadlineMs = frozen.sleepDeadlineMs,
                sleepRemainingPausedMs = frozen.sleepRemainingPausedMs,
                statusMessage = statusNotice ?: cur.statusMessage
            )
        }
    }

    fun resume() {
        val cur = _state.value
        val ctx = appContext ?: return
        if (!cur.active || currentBook == null) return
        val now = System.currentTimeMillis()
        val restored = restoreSleepTimerOnResume(
            option = cur.sleepOption,
            deadlineMs = cur.sleepDeadlineMs,
            pausedMs = cur.sleepRemainingPausedMs,
            nowMs = now
        )
        val mins = cur.sleepOption.minutes
        if ((mins != null && mins > 0 && restored.sleepDeadlineMs <= 0L) ||
            isSleepDeadlineExpired(restored.sleepDeadlineMs, now)
        ) {
            stop(statusNotice = "定时休眠已到，已停止听书")
            return
        }
        consecutiveErrors = 0
        _state.value = cur.copy(
            isPlaying = true,
            sleepDeadlineMs = restored.sleepDeadlineMs,
            sleepRemainingPausedMs = 0L,
            statusMessage = null
        )
        if (restored.sleepDeadlineMs > 0L) {
            scheduleSleepJob(restored.sleepDeadlineMs)
        }
        startListeningStatsTimer()
        prefetchNext()
        ensureEngineAndSpeak(ctx)
    }

    fun stop(statusNotice: String? = null, persistProgress: Boolean = true) {
        pendingChapter = null
        webChapterJob?.cancel()
        webChapterJob = null
        prefetchJob?.cancel()
        resumeAfterTransientLoss = false
        consecutiveErrors = 0
        if (persistProgress && !webSessionActive && !webPrivateMode && _state.value.active && _state.value.isPlaying) {
            snapshotCurrentOffsetForInterrupt()
        }
        flushListeningStats(stopTimer = true)
        val prev = _state.value
        val book = currentBook
        if (persistProgress && !webSessionActive && !webPrivateMode && book != null && prev.active) {
            val cursorRaw = prev.spokenRawCharCursor.coerceAtLeast(prev.activeRawCharStart)
            saveBookmarkNow(book.id, prev.chapterIndex, prev.localBlockIndex, cursorRaw, currentSentenceIndex)
            persistCurrentProgress(book, TtsQueuePosition(prev.chapterIndex, prev.localBlockIndex), rawCharOffset = cursorRaw)
        } else if (!persistProgress) {
            pendingPersistJob?.cancel()
            pendingPersistJob = null
        }
        webSessionActive = false
        webPrivateMode = false
        webChapterData = null
        webProvider = null
        activeUtteranceId = null
        speakJob?.cancel()
        sleepJob?.cancel()
        sleepJob = null
        runCatching { tts?.stop() }
        abandonAudioFocus()
        loadedBlockKey = null
        currentSpokenMap = null
        currentSentences = emptyList()
        currentSentenceIndex = 0
        currentIntraSentenceRawOffset = 0
        currentSpokenOffsetInSentence = 0
        activeUtteranceBaseOffset = 0
        activeUtteranceStartElapsedMs = 0L
        activeUtteranceSpokenLength = 0
        receivedRangeStartForUtterance = false
        pendingStartRawCharOffset = 0
        pendingJumpToLastSentence = false
        _state.value = TtsPlaybackState(
            active = false,
            isPlaying = false,
            speechRate = prev.speechRate,
            pitch = prev.pitch,
            voiceName = prev.voiceName,
            availableVoices = prev.availableVoices,
            sleepOption = TtsSleepOption.OFF,
            sleepDeadlineMs = 0L,
            sleepRemainingPausedMs = 0L,
            statusMessage = statusNotice
        )
        appContext?.let { ctx ->
            runCatching {
                val stopIntent = Intent(ctx, ReaderTtsService::class.java)
                ctx.stopService(stopIntent)
            }
        }
    }

    fun stopIfBookDeleted(deletedBookIds: Collection<String>, context: Context? = null) {
        val ctx = context ?: appContext
        if (ctx != null) {
            ensureBookmarkStore(ctx).removeAll(deletedBookIds)
        }
        val activeId = _state.value.bookId ?: return
        if (_state.value.active && activeId in deletedBookIds) {
            stop(statusNotice = null, persistProgress = false)
            currentBook = null
            blocksByChapter = emptyMap()
        }
    }

    /**
     * 保存目录排序/改名/删章前调用：若当前书正在听书则安全停止，并同步重映射听书断点索引。
     */
    fun stopAndRemapChaptersIfNeeded(
        bookId: String,
        oldToNewMap: Map<Int, Int>,
        context: Context? = null
    ) {
        if (_state.value.active && _state.value.bookId == bookId) {
            stop(statusNotice = null, persistProgress = false)
            currentBook = null
            blocksByChapter = emptyMap()
        }
        val ctx = context ?: appContext
        if (ctx != null) {
            ensureBookmarkStore(ctx).remapChapter(bookId, oldToNewMap)
        }
    }

    fun stopIfActiveForBook(bookId: String) {
        if (_state.value.active && _state.value.bookId == bookId) {
            stop(statusNotice = null, persistProgress = false)
            currentBook = null
            blocksByChapter = emptyMap()
        }
    }

    fun previousSentence() {
        val book = currentBook ?: return
        val cur = _state.value
        if (!cur.active) return
        val blockKey = cur.chapterIndex to cur.localBlockIndex
        if (loadedBlockKey == blockKey && currentSentences.isNotEmpty() && currentSentenceIndex > 0) {
            val targetIdx = currentSentenceIndex - 1
            val sentence = currentSentences[targetIdx]
            currentSentenceIndex = targetIdx
            currentIntraSentenceRawOffset = sentence.rawStart
            currentSpokenOffsetInSentence = 0
            activeUtteranceBaseOffset = 0
            activeUtteranceStartElapsedMs = 0L
            receivedRangeStartForUtterance = false
            activeUtteranceId = null
            speakJob?.cancel()
            runCatching { tts?.stop() }
            if (pendingChapter != null && cur.isPlaying) startListeningStatsTimer()
            pendingChapter = null
            _state.value = cur.copy(
                waitingChapter = null,
                chapterError = null,
                sentenceIndex = targetIdx,
                sentenceCount = currentSentences.size,
                activeRawCharStart = sentence.rawStart,
                activeRawCharEnd = sentence.rawEnd,
                spokenRawCharCursor = sentence.rawStart
            )
            saveBookmarkNow(book.id, cur.chapterIndex, cur.localBlockIndex, sentence.rawStart, targetIdx)
            if (_state.value.isPlaying) {
                speakSentenceAt(targetIdx, startOffsetInSentence = 0)
            }
            return
        }
        val prevPos = findPreviousSpeakable(book.chapters, blocksByChapter, cur.chapterIndex, cur.localBlockIndex)
        if (prevPos == null) {
            if (webSessionActive) {
                requestWebChapter(forward = false, jumpToLastSentence = true, automatic = false)
            } else if (book.online != null) {
                requestChapter(ChapterRequest(cur.chapterIndex - 1, true, false))
            }
            return
        }
        jumpToPosition(prevPos, persistProgress = true, jumpToLastSentence = true)
    }

    fun nextSentence() {
        val book = currentBook ?: return
        val cur = _state.value
        if (!cur.active) return
        val blockKey = cur.chapterIndex to cur.localBlockIndex
        if (loadedBlockKey == blockKey && currentSentences.isNotEmpty() && currentSentenceIndex + 1 < currentSentences.size) {
            val targetIdx = currentSentenceIndex + 1
            val sentence = currentSentences[targetIdx]
            currentSentenceIndex = targetIdx
            currentIntraSentenceRawOffset = sentence.rawStart
            currentSpokenOffsetInSentence = 0
            activeUtteranceBaseOffset = 0
            activeUtteranceStartElapsedMs = 0L
            receivedRangeStartForUtterance = false
            activeUtteranceId = null
            speakJob?.cancel()
            runCatching { tts?.stop() }
            if (pendingChapter != null && cur.isPlaying) startListeningStatsTimer()
            pendingChapter = null
            _state.value = cur.copy(
                waitingChapter = null,
                chapterError = null,
                sentenceIndex = targetIdx,
                sentenceCount = currentSentences.size,
                activeRawCharStart = sentence.rawStart,
                activeRawCharEnd = sentence.rawEnd,
                spokenRawCharCursor = sentence.rawStart
            )
            saveBookmarkNow(book.id, cur.chapterIndex, cur.localBlockIndex, sentence.rawStart, targetIdx)
            if (_state.value.isPlaying) {
                speakSentenceAt(targetIdx, startOffsetInSentence = 0)
            }
            return
        }
        val nextPos = findNextSpeakable(book.chapters, blocksByChapter, cur.chapterIndex, cur.localBlockIndex)
        if (nextPos == null) {
            if (webSessionActive) {
                requestWebChapter(forward = true, jumpToLastSentence = false, automatic = false)
            } else if (book.online != null) {
                requestChapter(ChapterRequest(cur.chapterIndex + 1, false, false))
            }
            return
        }
        jumpToPosition(nextPos, persistProgress = true, jumpToLastSentence = false)
    }

    fun previousChapter() {
        val book = currentBook ?: return
        val cur = _state.value
        if (!cur.active) return
        if (webSessionActive) {
            requestWebChapter(forward = false, jumpToLastSentence = false, automatic = false)
            return
        }
        if (book.online != null) return requestChapter(ChapterRequest(cur.chapterIndex - 1, false, false))
        for (target in (cur.chapterIndex - 1) downTo 0) {
            val pos = findChapterSpeakableStart(book.chapters, blocksByChapter, target)
            if (pos != null) {
                jumpToPosition(pos, persistProgress = true, jumpToLastSentence = false)
                return
            }
        }
    }

    fun nextChapter() {
        val book = currentBook ?: return
        val cur = _state.value
        if (!cur.active) return
        if (webSessionActive) {
            requestWebChapter(forward = true, jumpToLastSentence = false, automatic = false)
            return
        }
        if (book.online != null) return requestChapter(ChapterRequest(cur.chapterIndex + 1, false, false))
        for (target in (cur.chapterIndex + 1) until book.chapters.size) {
            val pos = findChapterSpeakableStart(book.chapters, blocksByChapter, target)
            if (pos != null) {
                jumpToPosition(pos, persistProgress = true, jumpToLastSentence = false)
                return
            }
        }
    }

    fun setSpeechRate(rate: Float) {
        val clamped = clampTtsSpeechRate(rate)
        if (kotlin.math.abs(clamped - _state.value.speechRate) < 0.001f) return
        if (_state.value.active && _state.value.isPlaying) {
            snapshotCurrentOffsetForInterrupt()
        }
        _state.value = _state.value.copy(speechRate = clamped)
        runCatching { tts?.setSpeechRate(clamped) }
        if (_state.value.active && _state.value.isPlaying) {
            speakCurrentPosition(preserveSentenceIndex = true)
        }
    }

    fun setPitch(pitch: Float) {
        val clamped = clampTtsPitch(pitch)
        if (kotlin.math.abs(clamped - _state.value.pitch) < 0.001f) return
        if (_state.value.active && _state.value.isPlaying) {
            snapshotCurrentOffsetForInterrupt()
        }
        _state.value = _state.value.copy(pitch = clamped)
        runCatching { tts?.setPitch(clamped) }
        if (_state.value.active && _state.value.isPlaying) {
            speakCurrentPosition(preserveSentenceIndex = true)
        }
    }

    fun setVoice(voiceName: String) {
        if (voiceName == _state.value.voiceName) return
        if (_state.value.active && _state.value.isPlaying) {
            snapshotCurrentOffsetForInterrupt()
        }
        _state.value = _state.value.copy(voiceName = voiceName)
        applySelectedVoice(voiceName)
        if (_state.value.active && _state.value.isPlaying) {
            speakCurrentPosition(preserveSentenceIndex = true)
        }
    }

    fun setSleepOption(option: TtsSleepOption) {
        if (option == TtsSleepOption.END_OF_CHAPTER && pendingChapter?.automatic == true) {
            stop(statusNotice = "本章朗读完毕，已自动停止")
            return
        }
        sleepJob?.cancel()
        sleepJob = null
        val cur = _state.value
        val mins = option.minutes
        if (cur.active && !cur.isPlaying && mins != null && mins > 0) {
            _state.value = cur.copy(
                sleepOption = option,
                sleepDeadlineMs = 0L,
                sleepRemainingPausedMs = mins * 60_000L
            )
            return
        }
        val deadline = computeSleepDeadlineMs(option, System.currentTimeMillis())
        _state.value = cur.copy(
            sleepOption = option,
            sleepDeadlineMs = deadline,
            sleepRemainingPausedMs = 0L
        )
        if (deadline > 0L) {
            scheduleSleepJob(deadline)
        }
    }

    fun clearStatusMessage() {
        if (_state.value.statusMessage != null) {
            _state.value = _state.value.copy(statusMessage = null)
        }
    }

    private fun scheduleSleepJob(deadlineMs: Long) {
        sleepJob?.cancel()
        sleepJob = scope.launch {
            val waitMs = remainingSleepMillis(deadlineMs, System.currentTimeMillis())
            if (waitMs > 0L) delay(waitMs)
            if (_state.value.active && _state.value.isPlaying) {
                stop(statusNotice = "定时休眠已到，已停止听书")
            }
        }
    }

    private fun startListeningStatsTimer() {
        playingSegmentStartElapsedMs = SystemClock.elapsedRealtime()
        statsFlushJob?.cancel()
        statsFlushJob = scope.launch {
            while (isActive && _state.value.active && _state.value.isPlaying) {
                delay(60_000L)
                flushListeningStats(stopTimer = false)
            }
        }
    }

    private fun flushListeningStats(stopTimer: Boolean) {
        val startMs = playingSegmentStartElapsedMs
        val bookId = _state.value.bookId ?: currentBook?.id
        if (stopTimer) {
            statsFlushJob?.cancel()
            statsFlushJob = null
            playingSegmentStartElapsedMs = 0L
        }
        if (startMs <= 0L || !shouldRecordTtsListeningStats(webPrivateMode)) return
        val now = SystemClock.elapsedRealtime()
        val deltaSec = ((now - startMs) / 1000L).coerceAtLeast(0L)
        if (!stopTimer) {
            playingSegmentStartElapsedMs = now
        }
        if (deltaSec > 0L && !bookId.isNullOrBlank()) {
            scope.launch(Dispatchers.IO) {
                runCatching { ReadingStatsRepository.default.recordListeningSeconds(bookId, deltaSec) }
            }
        }
    }

    private fun requestWebChapter(forward: Boolean, jumpToLastSentence: Boolean, automatic: Boolean) {
        val provider = webProvider ?: return
        val curData = webChapterData ?: return
        val curState = _state.value
        if (!curState.active || !webSessionActive) return
        if (automatic && curState.sleepOption == TtsSleepOption.END_OF_CHAPTER) {
            stop(statusNotice = "本章朗读完毕，已自动停止", persistProgress = false)
            return
        }
        if (isSleepDeadlineExpired(curState.sleepDeadlineMs, System.currentTimeMillis())) {
            stop(statusNotice = "定时休眠已到，已停止听书", persistProgress = false)
            return
        }
        activeUtteranceId = null
        activeUtteranceStartElapsedMs = 0L
        speakJob?.cancel()
        runCatching { tts?.stop() }
        webChapterJob?.cancel()
        webChapterJob = scope.launch {
            val result = try {
                if (forward) provider.loadNextChapter(curData.chapterKey)
                else provider.loadPreviousChapter(curData.chapterKey)
            } catch (e: CancellationException) {
                throw e
            } catch (err: Exception) {
                val msg = err.message?.takeIf { it.isNotBlank() && !it.contains("://") }?.take(100)
                    ?: "章节加载失败，已暂停听书"
                WebTtsNextChapterResult.Blocked(msg, endOfCatalog = false)
            }
            if (!isActive || !webSessionActive || !_state.value.active) return@launch
            when (result) {
                is WebTtsNextChapterResult.Loaded -> {
                    val nextData = result.chapter
                    val (syntheticBook, blocks) = buildWebChapterSyntheticBook(nextData)
                    val targetPos = if (jumpToLastSentence) {
                        findPreviousSpeakable(syntheticBook.chapters, blocks, 0, blocks[0]?.size ?: 0)
                    } else {
                        findSpeakableAtOrAfter(syntheticBook.chapters, blocks, 0, 0)
                    }
                    if (targetPos == null) {
                        pause(statusNotice = "目标章节没有可朗读正文，已暂停听书")
                        return@launch
                    }
                    webChapterData = nextData
                    currentBook = syntheticBook
                    blocksByChapter = blocks
                    _state.value = _state.value.copy(
                        bookId = syntheticBook.id,
                        bookTitle = nextData.bookTitle.ifBlank { nextData.chapterTitle },
                        chapterTitle = nextData.chapterTitle,
                        webChapterKey = nextData.chapterKey,
                        statusMessage = null
                    )
                    provider.onChapterSwitched(nextData.chapterKey, targetPos.localBlockIndex, 0)
                    jumpToPosition(targetPos, persistProgress = !webPrivateMode, jumpToLastSentence = jumpToLastSentence)
                }
                is WebTtsNextChapterResult.Blocked -> {
                    if (result.endOfCatalog) {
                        stop(statusNotice = result.reason, persistProgress = false)
                    } else {
                        pause(statusNotice = result.reason)
                    }
                }
            }
        }
    }

    private fun prefetchNext() {
        val book = currentBook ?: return
        val meta = book.online ?: return
        val cur = _state.value
        val next = cur.chapterIndex + 1
        if (!cur.isPlaying || pendingChapter != null || next !in book.chapters.indices ||
            meta.isSaved(next) || !meta.following || meta.conflict.isNotEmpty()) return
        prefetchJob?.cancel()
        prefetchJob = scope.launch {
            try {
                Online.ensureChapter(book, next)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 预取失败不打断本章。到达章末后按正常加载流程确认，失败则暂停。
            }
        }
    }

    /** 朗读位置一直停在已确认的最后一句，重试成功后才提交相邻章。 */
    private fun requestChapter(request: ChapterRequest) {
        val book = currentBook ?: return
        val cur = _state.value
        if (!cur.active || book.online == null || request.index !in book.chapters.indices) return
        activeUtteranceId = null
        activeUtteranceStartElapsedMs = 0L
        speakJob?.cancel()
        runCatching { tts?.stop() }
        flushListeningStats(stopTimer = true)
        pendingChapter = request
        _state.value = cur.copy(waitingChapter = request.index, chapterError = null, statusMessage = null)
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val next = Online.ensureChapter(book, request.index)
                val blocks = sliceChapterBlocks(next.chapters, next.blocks, request.index)
                val block = if (request.lastSentence) blocks.indexOfLast { isSpeakableBlockKind(it.kind) }
                    else blocks.indexOfFirst { isSpeakableBlockKind(it.kind) }
                check(block >= 0) { "本章没有可朗读的正文" }
                if (!isActive || pendingChapter !== request || currentBook !== book || !_state.value.active) return@launch
                if (request.automatic && _state.value.sleepOption == TtsSleepOption.END_OF_CHAPTER) {
                    stop(statusNotice = "本章朗读完毕，已自动停止")
                    return@launch
                }
                if (isSleepDeadlineExpired(_state.value.sleepDeadlineMs, System.currentTimeMillis())) {
                    stop(statusNotice = "定时休眠已到，已停止听书")
                    return@launch
                }
                if (_state.value.isPlaying) startListeningStatsTimer()
                currentBook = next
                blocksByChapter = mapOf(request.index to blocks)
                jumpToPosition(TtsQueuePosition(request.index, block), true, request.lastSentence)
            } catch (e: CancellationException) {
                throw e
            } catch (error: Exception) {
                if (!isActive || pendingChapter !== request || currentBook !== book) return@launch
                val reason = error.message?.takeIf { it.isNotBlank() && !it.contains("://") }?.take(100)
                    ?: "请检查网络和登录状态"
                _state.value = _state.value.copy(chapterError = reason)
                pause(statusNotice = "章节加载失败，播放键可重试")
            }
        }
        speakJob = job
        job.start()
    }

    private fun jumpToPosition(
        pos: TtsQueuePosition,
        persistProgress: Boolean,
        jumpToLastSentence: Boolean
    ) {
        val book = currentBook ?: return
        val chTitle = book.chapters.getOrNull(pos.chapterIndex)?.title.orEmpty()
        val changedChapter = pos.chapterIndex != _state.value.chapterIndex
        pendingChapter = null
        consecutiveErrors = 0
        activeUtteranceId = null
        speakJob?.cancel()
        runCatching { tts?.stop() }

        loadedBlockKey = null
        currentSpokenMap = null
        currentSentences = emptyList()
        currentSentenceIndex = 0
        currentIntraSentenceRawOffset = 0
        currentSpokenOffsetInSentence = 0
        activeUtteranceBaseOffset = 0
        activeUtteranceStartElapsedMs = 0L
        activeUtteranceSpokenLength = 0
        receivedRangeStartForUtterance = false
        pendingStartRawCharOffset = 0
        pendingJumpToLastSentence = jumpToLastSentence

        _state.value = _state.value.copy(
            waitingChapter = null,
            chapterError = null,
            chapterIndex = pos.chapterIndex,
            chapterTitle = chTitle,
            localBlockIndex = pos.localBlockIndex,
            sentenceIndex = 0,
            sentenceCount = 0,
            activeRawCharStart = 0,
            activeRawCharEnd = 0,
            spokenRawCharCursor = 0
        )
        if (_state.value.isPlaying && playingSegmentStartElapsedMs == 0L) startListeningStatsTimer()
        if (changedChapter) prefetchNext()
        if (persistProgress) {
            persistCurrentProgress(book, pos)
        }
        if (_state.value.isPlaying) {
            speakCurrentPosition(preserveSentenceIndex = false)
        } else {
            // Even when paused, load target block's sentences so sentence highlight & bookmark update accurately
            loadPausedBlockTarget(book, pos, jumpToLastSentence)
        }
    }

    private suspend fun readSpeechBlock(book: Book, block: Block): Pair<SpokenTextMap, List<TtsSentence>>? =
        try {
            withContext(Dispatchers.IO) {
                val raw = if (webSessionActive) {
                    webChapterData?.lines?.getOrNull(block.index).orEmpty()
                } else {
                    BookParser.readBlock(book.source(block.chapter), block)
                }
                segmentBlockForSpeech(raw)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            pause(statusNotice = "正文读取失败，已保留听书位置，请检查缓存后重试")
            null
        }

    private fun loadPausedBlockTarget(book: Book, pos: TtsQueuePosition, jumpToLastSentence: Boolean) {
        speakJob?.cancel()
        speakJob = scope.launch {
            val chBlocks = blocksByChapter[pos.chapterIndex].orEmpty()
            val block = chBlocks.getOrNull(pos.localBlockIndex) ?: return@launch
            val (map, sentences) = readSpeechBlock(book, block) ?: return@launch
            if (!_state.value.active || _state.value.isPlaying) return@launch
            if (sentences.isEmpty()) {
                val fallbackPos = if (jumpToLastSentence) {
                    findPreviousSpeakable(book.chapters, blocksByChapter, pos.chapterIndex, pos.localBlockIndex)
                } else {
                    findNextSpeakable(book.chapters, blocksByChapter, pos.chapterIndex, pos.localBlockIndex)
                }
                if (fallbackPos != null) {
                    jumpToPosition(fallbackPos, persistProgress = true, jumpToLastSentence = jumpToLastSentence)
                }
                return@launch
            }
            loadedBlockKey = pos.chapterIndex to pos.localBlockIndex
            currentSpokenMap = map
            currentSentences = sentences
            val idx = if (jumpToLastSentence) sentences.lastIndex else 0
            val sentence = sentences[idx]
            currentSentenceIndex = idx
            currentIntraSentenceRawOffset = sentence.rawStart
            currentSpokenOffsetInSentence = 0
            activeUtteranceBaseOffset = 0
            activeUtteranceStartElapsedMs = 0L
            receivedRangeStartForUtterance = false
            pendingJumpToLastSentence = false
            _state.value = _state.value.copy(
                sentenceIndex = idx,
                sentenceCount = sentences.size,
                activeRawCharStart = sentence.rawStart,
                activeRawCharEnd = sentence.rawEnd,
                spokenRawCharCursor = sentence.rawStart
            )
            saveBookmarkNow(book.id, pos.chapterIndex, pos.localBlockIndex, sentence.rawStart, idx)
        }
    }

    private fun ensureEngineAndSpeak(context: Context) {
        if (ttsReady && tts != null) {
            refreshVoicesList()
            applySelectedVoice(_state.value.voiceName)
            runCatching { tts?.setSpeechRate(_state.value.speechRate) }
            runCatching { tts?.setPitch(_state.value.pitch) }
            startForegroundServiceSafe(context)
            speakCurrentPosition(preserveSentenceIndex = true)
            return
        }
        if (ttsInitializing) return
        ttsInitializing = true
        tts = TextToSpeech(context) { status ->
            scope.launch {
                ttsInitializing = false
                if (status != TextToSpeech.SUCCESS) {
                    ttsReady = false
                    stop(statusNotice = "本机语音引擎初始化失败，请检查系统文字转语音设置")
                    return@launch
                }
                ttsReady = true
                setupUtteranceListener()
                configureDefaultLanguage()
                refreshVoicesList()
                applySelectedVoice(_state.value.voiceName)
                runCatching { tts?.setSpeechRate(_state.value.speechRate) }
                runCatching { tts?.setPitch(_state.value.pitch) }
                if (_state.value.active && _state.value.isPlaying) {
                    startForegroundServiceSafe(context)
                    speakCurrentPosition(preserveSentenceIndex = true)
                }
            }
        }
    }

    private fun configureDefaultLanguage() {
        val engine = tts ?: return
        val preferred = listOf(Locale.SIMPLIFIED_CHINESE, Locale.CHINA, Locale.CHINESE, Locale.getDefault())
        for (loc in preferred) {
            val res = runCatching { engine.setLanguage(loc) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
            if (res >= TextToSpeech.LANG_AVAILABLE) return
        }
    }

    private fun refreshVoicesList() {
        val engine = tts ?: return
        val rawVoices: Set<Voice> = runCatching { engine.voices }.getOrNull().orEmpty()
        val offlineVoices = rawVoices
            .filter { !it.isNetworkConnectionRequired }
            .sortedWith(
                compareByDescending<Voice> { it.locale.language.equals("zh", true) }
                    .thenBy { it.locale.toLanguageTag() }
                    .thenBy { it.name }
            )
            .take(16)
            .mapIndexed { idx, v ->
                val langLabel = v.locale.getDisplayName(Locale.SIMPLIFIED_CHINESE).ifBlank { v.locale.toLanguageTag() }
                TtsVoiceInfo(
                    name = v.name,
                    label = "$langLabel · 离线音色 ${idx + 1}",
                    localeTag = v.locale.toLanguageTag(),
                    isOffline = true
                )
            }
        _state.value = _state.value.copy(availableVoices = offlineVoices)
    }

    private fun applySelectedVoice(voiceName: String) {
        val engine = tts ?: return
        val voices = runCatching { engine.voices }.getOrNull().orEmpty()
        if (voiceName.isNotBlank()) {
            voices.firstOrNull { it.name == voiceName }?.let { chosen ->
                runCatching { engine.voice = chosen }
                return
            }
        }
        voices.firstOrNull {
            !it.isNetworkConnectionRequired && it.locale.language.equals("zh", true)
        }?.let { offlineZh ->
            runCatching { engine.voice = offlineZh }
        }
    }

    private fun setupUtteranceListener() {
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                scope.launch {
                    if (utteranceId != null && utteranceId == activeUtteranceId) {
                        consecutiveErrors = 0
                        if (!receivedRangeStartForUtterance) {
                            activeUtteranceStartElapsedMs = SystemClock.elapsedRealtime()
                        }
                    }
                }
            }

            override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
                scope.launch {
                    if (utteranceId == null || utteranceId != activeUtteranceId) return@launch
                    if (!_state.value.active || !_state.value.isPlaying) return@launch
                    val sentence = currentSentences.getOrNull(currentSentenceIndex) ?: return@launch
                    receivedRangeStartForUtterance = true
                    val absInSentence = (activeUtteranceBaseOffset + start.coerceAtLeast(0))
                        .coerceIn(activeUtteranceBaseOffset, sentence.text.length)
                    currentSpokenOffsetInSentence = absInSentence
                    val rawCursor = mapSentenceSpokenOffsetToRaw(currentSpokenMap, sentence, absInSentence)
                    currentIntraSentenceRawOffset = rawCursor
                    if (_state.value.spokenRawCharCursor != rawCursor) {
                        _state.value = _state.value.copy(spokenRawCharCursor = rawCursor)
                    }
                }
            }

            override fun onDone(utteranceId: String?) {
                scope.launch {
                    if (utteranceId == null || utteranceId != activeUtteranceId) return@launch
                    if (!_state.value.active || !_state.value.isPlaying) return@launch
                    consecutiveErrors = 0
                    if (activeUtteranceStartElapsedMs > 0L && activeUtteranceSpokenLength >= 4) {
                        val elapsed = (SystemClock.elapsedRealtime() - activeUtteranceStartElapsedMs).coerceAtLeast(0L)
                        calibratedCharsPerSec = updateCalibratedCharsPerSec(
                            currentCps = calibratedCharsPerSec,
                            spokenChars = activeUtteranceSpokenLength,
                            elapsedMs = elapsed,
                            speechRate = _state.value.speechRate
                        )
                    }
                    activeUtteranceStartElapsedMs = 0L
                    onCurrentSentenceFinished()
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                handleUtteranceError(utteranceId)
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                handleUtteranceError(utteranceId)
            }
        })
    }

    private fun handleUtteranceError(utteranceId: String?) {
        scope.launch {
            if (utteranceId == null || utteranceId != activeUtteranceId) return@launch
            if (!_state.value.active || !_state.value.isPlaying) return@launch
            consecutiveErrors++
            if (shouldStopOnTtsError(consecutiveErrors)) {
                stop(statusNotice = "朗读连续出错，已停止听书")
                return@launch
            }
            onCurrentSentenceFinished()
        }
    }

    private fun speakCurrentPosition(preserveSentenceIndex: Boolean) {
        val book = currentBook ?: return
        val cur = _state.value
        if (!cur.active || !cur.isPlaying) return
        if (isSleepDeadlineExpired(cur.sleepDeadlineMs, System.currentTimeMillis())) {
            stop(statusNotice = "定时休眠已到，已停止听书")
            return
        }

        pendingChapter?.let { return requestChapter(it) }
        val blockKey = cur.chapterIndex to cur.localBlockIndex
        if (preserveSentenceIndex && loadedBlockKey == blockKey && currentSentences.isNotEmpty()) {
            val safeIdx = currentSentenceIndex.coerceIn(0, currentSentences.lastIndex)
            speakJob?.cancel()
            speakSentenceAt(safeIdx, startOffsetInSentence = currentSpokenOffsetInSentence)
            return
        }

        speakJob?.cancel()
        speakJob = scope.launch {
            val chBlocks = blocksByChapter[cur.chapterIndex].orEmpty()
            val block = chBlocks.getOrNull(cur.localBlockIndex)
            if (block == null || !isSpeakableBlockKind(block.kind)) {
                advanceToNextBlock()
                return@launch
            }

            val (map, sentences) = readSpeechBlock(book, block) ?: return@launch
            if (!_state.value.active || !_state.value.isPlaying) return@launch
            if (sentences.isEmpty()) {
                if (pendingJumpToLastSentence) {
                    pendingJumpToLastSentence = false
                    val prevPos = findPreviousSpeakable(book.chapters, blocksByChapter, cur.chapterIndex, cur.localBlockIndex)
                    if (prevPos != null) {
                        jumpToPosition(prevPos, persistProgress = true, jumpToLastSentence = true)
                    }
                } else {
                    advanceToNextBlock()
                }
                return@launch
            }

            loadedBlockKey = blockKey
            currentSpokenMap = map
            currentSentences = sentences
            var startOffsetInSentence = 0
            val targetIdx = when {
                pendingJumpToLastSentence -> {
                    pendingJumpToLastSentence = false
                    sentences.lastIndex
                }
                pendingStartRawCharOffset > 0 -> {
                    val requestedRaw = pendingStartRawCharOffset
                    pendingStartRawCharOffset = 0
                    val found = findSentenceIndexAtRawOffset(sentences, requestedRaw)
                    val chosen = sentences[found]
                    if (requestedRaw > chosen.rawStart) {
                        startOffsetInSentence = findSpokenOffsetInSentenceForRawOffset(map, chosen, requestedRaw)
                    }
                    found
                }
                preserveSentenceIndex -> {
                    startOffsetInSentence = currentSpokenOffsetInSentence
                    currentSentenceIndex.coerceIn(0, sentences.lastIndex)
                }
                else -> 0
            }
            speakSentenceAt(targetIdx, startOffsetInSentence = startOffsetInSentence)
        }
    }

    private fun speakSentenceAt(index: Int, startOffsetInSentence: Int = 0) {
        val engine = tts ?: return
        val sentence = currentSentences.getOrNull(index) ?: return
        val cur = _state.value
        if (!cur.active || !cur.isPlaying) return

        val sliced = sliceSentenceForUtterance(sentence.text, startOffsetInSentence)
        if (sliced == null) {
            currentSentenceIndex = index
            activeUtteranceStartElapsedMs = 0L
            onCurrentSentenceFinished()
            return
        }
        val (safeOffset, utteranceText) = sliced
        val rawCursor = mapSentenceSpokenOffsetToRaw(currentSpokenMap, sentence, safeOffset)

        currentSentenceIndex = index
        activeUtteranceBaseOffset = safeOffset
        currentSpokenOffsetInSentence = safeOffset
        activeUtteranceSpokenLength = utteranceText.length
        receivedRangeStartForUtterance = false
        activeUtteranceStartElapsedMs = SystemClock.elapsedRealtime()
        currentIntraSentenceRawOffset = rawCursor
        _state.value = cur.copy(
            sentenceIndex = index,
            sentenceCount = currentSentences.size,
            activeRawCharStart = sentence.rawStart,
            activeRawCharEnd = sentence.rawEnd,
            spokenRawCharCursor = rawCursor
        )
        cur.bookId?.let { bid ->
            saveBookmarkNow(bid, cur.chapterIndex, cur.localBlockIndex, rawCursor, index)
        }

        if (!requestAudioFocus()) {
            pause()
            return
        }

        val uid = "zhenshu-${UUID.randomUUID()}"
        activeUtteranceId = uid
        val params = Bundle().apply {
            putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC)
        }
        runCatching { engine.setSpeechRate(_state.value.speechRate) }
        runCatching { engine.setPitch(_state.value.pitch) }
        val result = runCatching {
            engine.speak(utteranceText, TextToSpeech.QUEUE_FLUSH, params, uid)
        }.getOrDefault(TextToSpeech.ERROR)
        if (result == TextToSpeech.ERROR) {
            stop(statusNotice = "朗读出错，已停止听书")
        }
    }

    private fun onCurrentSentenceFinished() {
        val nextIdx = currentSentenceIndex + 1
        if (nextIdx < currentSentences.size) {
            speakSentenceAt(nextIdx, startOffsetInSentence = 0)
        } else {
            advanceToNextBlock()
        }
    }

    private fun advanceToNextBlock() {
        val book = currentBook ?: return
        val cur = _state.value
        if (isSleepDeadlineExpired(cur.sleepDeadlineMs, System.currentTimeMillis())) {
            stop(statusNotice = "定时休眠已到，已停止听书")
            return
        }
        when (val outcome = advanceTtsQueue(book.chapters, blocksByChapter, cur.chapterIndex,
            cur.localBlockIndex, cur.sleepOption, chapterByChapter = book.online != null)) {
            is TtsAdvanceOutcome.AwaitChapter -> requestChapter(ChapterRequest(outcome.index, false, true))
            is TtsAdvanceOutcome.Next -> {
                val chTitle = book.chapters.getOrNull(outcome.position.chapterIndex)?.title.orEmpty()
                loadedBlockKey = null
                currentSpokenMap = null
                currentSentences = emptyList()
                currentSentenceIndex = 0
                currentIntraSentenceRawOffset = 0
                currentSpokenOffsetInSentence = 0
                activeUtteranceBaseOffset = 0
                activeUtteranceStartElapsedMs = 0L
                activeUtteranceSpokenLength = 0
                receivedRangeStartForUtterance = false
                pendingStartRawCharOffset = 0
                pendingJumpToLastSentence = false
                _state.value = cur.copy(
                    chapterIndex = outcome.position.chapterIndex,
                    chapterTitle = chTitle,
                    localBlockIndex = outcome.position.localBlockIndex,
                    sentenceIndex = 0,
                    sentenceCount = 0,
                    activeRawCharStart = 0,
                    activeRawCharEnd = 0,
                    spokenRawCharCursor = 0
                )
                val nowElapsed = SystemClock.elapsedRealtime()
                if (outcome.crossedChapter || lastProgressPersistElapsedMs <= 0L || (nowElapsed - lastProgressPersistElapsedMs) >= 8_000L) {
                    persistCurrentProgress(book, outcome.position, rawCharOffset = 0)
                }
                speakCurrentPosition(preserveSentenceIndex = false)
            }
            TtsAdvanceOutcome.StoppedAtChapterEnd -> {
                stop(statusNotice = "本章朗读完毕，已自动停止")
            }
            TtsAdvanceOutcome.EndOfBook -> {
                if (webSessionActive) {
                    requestWebChapter(forward = true, jumpToLastSentence = false, automatic = true)
                } else {
                    stop(statusNotice = "全书朗读完毕")
                }
            }
        }
    }

    private fun saveBookmarkNow(
        bookId: String,
        chapterIndex: Int,
        localBlockIndex: Int,
        rawCharOffset: Int,
        sentenceIndex: Int
    ) {
        if (!shouldWriteTtsBookmark(webSessionActive, webPrivateMode)) return
        val store = bookmarkStore ?: appContext?.let { ensureBookmarkStore(it) } ?: return
        runCatching {
            store.save(
                TtsResumePoint(
                    bookId = bookId,
                    chapterIndex = chapterIndex,
                    localBlockIndex = localBlockIndex,
                    rawCharOffset = rawCharOffset.coerceAtLeast(0),
                    sentenceIndex = sentenceIndex.coerceAtLeast(0),
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
    }

    private fun persistCurrentProgress(book: Book, pos: TtsQueuePosition, rawCharOffset: Int = 0) {
        if (webSessionActive) {
            if (!webPrivateMode) {
                val key = webChapterData?.chapterKey ?: _state.value.webChapterKey
                if (key.isNotBlank()) {
                    webProvider?.onProgressUpdate(key, pos.localBlockIndex, rawCharOffset.coerceAtLeast(0))
                }
            }
            return
        }
        val repo = currentRepo ?: return
        lastProgressPersistElapsedMs = SystemClock.elapsedRealtime()
        val chBlocks = blocksByChapter[pos.chapterIndex].orEmpty()
        val previous = pendingPersistJob
        val job = scope.launch(Dispatchers.IO) {
            previous?.join()
            val blk = chBlocks.getOrNull(pos.localBlockIndex)
            val anchor = if (blk != null) runCatching { BookParser.readBlock(book.source(blk.chapter), blk) }.getOrDefault("").take(120) else ""
            val pct = readerWeightedProgressPercent(book.chapters, pos.chapterIndex, chBlocks, pos.localBlockIndex, book.online != null)
            runCatching {
                repo.saveProgress(
                    bookId = book.id,
                    chapterIndex = pos.chapterIndex,
                    percent = pct,
                    anchor = anchor,
                    scroll = pos.localBlockIndex,
                    offset = 0,
                    charOffset = rawCharOffset.coerceAtLeast(0)
                )
            }.onSuccess {
                _progressRevision.value = _progressRevision.value + 1L
            }
        }
        pendingPersistJob = job
        job.invokeOnCompletion {
            if (pendingPersistJob === job) pendingPersistJob = null
        }
    }

    private fun requestAudioFocus(): Boolean {
        val ctx = appContext ?: return true
        val am = audioManager ?: (ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager).also { audioManager = it }
            ?: return true
        val req = audioFocusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setOnAudioFocusChangeListener(focusChangeListener)
            .build()
            .also { audioFocusRequest = it }
        return runCatching {
            am.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }.getOrDefault(true)
    }

    private fun abandonAudioFocus() {
        val am = audioManager ?: return
        val req = audioFocusRequest ?: return
        runCatching { am.abandonAudioFocusRequest(req) }
    }

    private fun startForegroundServiceSafe(context: Context) {
        if (ReaderTtsService.isForegroundRunning) return
        runCatching {
            val intent = Intent(context, ReaderTtsService::class.java).apply {
                action = ReaderTtsService.ACTION_START
            }
            ContextCompat.startForegroundService(context, intent)
        }
    }
}
