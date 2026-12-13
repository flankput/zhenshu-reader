package com.yueye.reader.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.LocalDate
import java.time.format.DateTimeFormatter

data class DailyReadingStat(
    val dateKey: String,
    val readingSeconds: Long = 0L,
    val listeningSeconds: Long = 0L
) {
    val totalSeconds: Long get() = readingSeconds + listeningSeconds
}

data class ReadingStatsData(
    val version: Int = 1,
    val daily: Map<String, DailyReadingStat> = emptyMap(),
    val byBookSeconds: Map<String, Long> = emptyMap(),
    val byBookListeningSeconds: Map<String, Long> = emptyMap()
)

data class BookReadingDuration(
    val readingSeconds: Long = 0L,
    val listeningSeconds: Long = 0L
) {
    val totalSeconds: Long get() = readingSeconds + listeningSeconds
    val hasRecord: Boolean get() = totalSeconds > 0L
}

data class ReadingStatsSummary(
    val todayReadingSeconds: Long = 0L,
    val todayListeningSeconds: Long = 0L,
    val last7DaysTotalSeconds: Long = 0L,
    val allTimeTotalSeconds: Long = 0L,
    val streakDays: Int = 0,
    val activeDays: Int = 0
) {
    val todayReadingMinutes: Int get() = (todayReadingSeconds / 60L).toInt()
    val todayListeningMinutes: Int get() = (todayListeningSeconds / 60L).toInt()
    val last7DaysTotalMinutes: Int get() = (last7DaysTotalSeconds / 60L).toInt()
    val allTimeTotalMinutes: Int get() = (allTimeTotalSeconds / 60L).toInt()
}

private val DATE_FMT: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE

fun currentReadingDateKey(): String = LocalDate.now().format(DATE_FMT)

/** 前台阅读去重门禁：仅阅读器处于前台且当前未在播放听书时计入「阅读时长」，避免与「听书时长」重复计费。 */
fun shouldAccumulateForegroundReading(isInForeground: Boolean, isTtsPlaying: Boolean): Boolean =
    isInForeground && !isTtsPlaying

/** 格式化阅读/听书时长展示文案。 */
fun formatReadingDuration(totalSeconds: Long): String {
    val safe = totalSeconds.coerceAtLeast(0L)
    if (safe == 0L) return "0 分钟"
    if (safe < 60L) return "< 1 分钟"
    val totalMinutes = safe / 60L
    val hours = totalMinutes / 60L
    val mins = totalMinutes % 60L
    return when {
        hours <= 0L -> "$mins 分钟"
        mins == 0L -> "$hours 小时"
        else -> "$hours 小时 $mins 分钟"
    }
}

/** 计算单书累计阅读与听书拆分时长（100% 兼容 1.7.0 仅含 byBookSeconds 的旧 JSON）。 */
fun bookDurationOf(data: ReadingStatsData, bookId: String): BookReadingDuration {
    if (bookId.isBlank()) return BookReadingDuration()
    val total = (data.byBookSeconds[bookId] ?: 0L).coerceAtLeast(0L)
    val rawListen = (data.byBookListeningSeconds[bookId] ?: 0L).coerceAtLeast(0L)
    val listen = rawListen.coerceAtMost(total)
    val read = (total - listen).coerceAtLeast(0L)
    return BookReadingDuration(readingSeconds = read, listeningSeconds = listen)
}

/** 格式化单书详情弹窗中的累计阅读/听书时长摘要；无记录时返回空串。 */
fun formatBookDurationSummary(duration: BookReadingDuration): String {
    if (!duration.hasRecord) return ""
    return when {
        duration.readingSeconds > 0L && duration.listeningSeconds > 0L ->
            "本书累计 ${formatReadingDuration(duration.totalSeconds)} · 阅读 ${formatReadingDuration(duration.readingSeconds)} · 听书 ${formatReadingDuration(duration.listeningSeconds)}"
        duration.listeningSeconds > 0L ->
            "本书累计听书 ${formatReadingDuration(duration.listeningSeconds)}"
        else ->
            "本书累计阅读 ${formatReadingDuration(duration.readingSeconds)}"
    }
}

/**
 * 纯函数聚合阅读与听书统计：今日阅读/听书、近 7 日合计、累计总时长、连续打卡天数（streakDays）。
 */
fun summarizeReadingStats(
    data: ReadingStatsData,
    todayDateKey: String = currentReadingDateKey()
): ReadingStatsSummary {
    val today = runCatching { LocalDate.parse(todayDateKey, DATE_FMT) }.getOrElse { LocalDate.now() }
    val todayStat = data.daily[today.format(DATE_FMT)]
    val todayReadingSec = todayStat?.readingSeconds?.coerceAtLeast(0L) ?: 0L
    val todayListeningSec = todayStat?.listeningSeconds?.coerceAtLeast(0L) ?: 0L

    var last7Sec = 0L
    for (offset in 0L..6L) {
        val key = today.minusDays(offset).format(DATE_FMT)
        last7Sec += data.daily[key]?.totalSeconds?.coerceAtLeast(0L) ?: 0L
    }

    var allTimeSec = 0L
    var activeDays = 0
    for (stat in data.daily.values) {
        val total = stat.totalSeconds.coerceAtLeast(0L)
        allTimeSec += total
        if (total > 0L) activeDays++
    }

    // 连续天数：今日已有记录则从今日向前连续计数；今日尚未记录但昨日有记录则保留至昨日的连续天数；否则断签归零
    val streakAnchor = when {
        (data.daily[today.format(DATE_FMT)]?.totalSeconds ?: 0L) > 0L -> today
        (data.daily[today.minusDays(1).format(DATE_FMT)]?.totalSeconds ?: 0L) > 0L -> today.minusDays(1)
        else -> null
    }
    var streak = 0
    if (streakAnchor != null) {
        var cursor: LocalDate = streakAnchor
        while (true) {
            val sec = data.daily[cursor.format(DATE_FMT)]?.totalSeconds ?: 0L
            if (sec <= 0L) break
            streak++
            cursor = cursor.minusDays(1)
        }
    }

    return ReadingStatsSummary(
        todayReadingSeconds = todayReadingSec,
        todayListeningSeconds = todayListeningSec,
        last7DaysTotalSeconds = last7Sec,
        allTimeTotalSeconds = allTimeSec,
        streakDays = streak,
        activeDays = activeDays
    )
}

/**
 * 轻量化纯离线阅读与听书时长统计存储（books/reading_stats.json），支持原子写入与损坏兜底。
 */
class ReadingStatsRepository(
    private val rootDirProvider: () -> File = { BookStore.root }
) {
    private val io = Dispatchers.IO
    private val lock = Any()
    private val _version = MutableStateFlow(0L)
    val version: StateFlow<Long> = _version.asStateFlow()

    private fun statsFile(): File = File(rootDirProvider(), "reading_stats.json")

    private fun parseData(raw: String): ReadingStatsData {
        val root = JSONObject(raw)
        val dailyObj = root.optJSONObject("daily")
        val dailyMap = LinkedHashMap<String, DailyReadingStat>()
        if (dailyObj != null) {
            val keys = dailyObj.keys()
            while (keys.hasNext()) {
                val dateKey = keys.next()
                val item = dailyObj.optJSONObject(dateKey) ?: continue
                val readSec = item.optLong("readingSeconds", 0L).coerceAtLeast(0L)
                val listenSec = item.optLong("listeningSeconds", 0L).coerceAtLeast(0L)
                if (readSec > 0L || listenSec > 0L) {
                    dailyMap[dateKey] = DailyReadingStat(dateKey, readSec, listenSec)
                }
            }
        }
        val bookObj = root.optJSONObject("byBookSeconds")
        val byBookMap = LinkedHashMap<String, Long>()
        if (bookObj != null) {
            val keys = bookObj.keys()
            while (keys.hasNext()) {
                val bid = keys.next()
                val sec = bookObj.optLong(bid, 0L).coerceAtLeast(0L)
                if (bid.isNotBlank() && sec > 0L) {
                    byBookMap[bid] = sec
                }
            }
        }
        val bookListenObj = root.optJSONObject("byBookListeningSeconds")
        val byBookListenMap = LinkedHashMap<String, Long>()
        if (bookListenObj != null) {
            val keys = bookListenObj.keys()
            while (keys.hasNext()) {
                val bid = keys.next()
                val sec = bookListenObj.optLong(bid, 0L).coerceAtLeast(0L)
                if (bid.isNotBlank() && sec > 0L) {
                    byBookListenMap[bid] = sec
                }
            }
        }
        return ReadingStatsData(
            version = root.optInt("version", 1),
            daily = dailyMap,
            byBookSeconds = byBookMap,
            byBookListeningSeconds = byBookListenMap
        )
    }

    private fun serializeData(data: ReadingStatsData): JSONObject {
        val dailyObj = JSONObject()
        for ((dateKey, stat) in data.daily) {
            dailyObj.put(
                dateKey,
                JSONObject()
                    .put("readingSeconds", stat.readingSeconds.coerceAtLeast(0L))
                    .put("listeningSeconds", stat.listeningSeconds.coerceAtLeast(0L))
            )
        }
        val bookObj = JSONObject()
        for ((bid, sec) in data.byBookSeconds) {
            if (bid.isNotBlank() && sec > 0L) {
                bookObj.put(bid, sec)
            }
        }
        val bookListenObj = JSONObject()
        for ((bid, sec) in data.byBookListeningSeconds) {
            if (bid.isNotBlank() && sec > 0L) {
                bookListenObj.put(bid, sec)
            }
        }
        return JSONObject()
            .put("version", data.version)
            .put("daily", dailyObj)
            .put("byBookSeconds", bookObj)
            .put("byBookListeningSeconds", bookListenObj)
    }

    private fun loadLocked(): ReadingStatsData {
        val file = statsFile()
        if (!file.isFile) return ReadingStatsData()
        return runCatching { parseData(file.readText()) }.getOrDefault(ReadingStatsData())
    }

    private fun saveLocked(data: ReadingStatsData) {
        val file = statsFile()
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, file.name + ".tmp")
        temp.writeText(serializeData(data).toString())
        try {
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: IOException) {
            val backup = File(file.parentFile, file.name + ".bak")
            if (file.exists()) Files.move(file.toPath(), backup.toPath(), StandardCopyOption.REPLACE_EXISTING)
            try {
                Files.move(temp.toPath(), file.toPath())
            } catch (failure: Throwable) {
                if (backup.exists()) backup.copyTo(file, overwrite = true)
                throw failure
            }
            backup.delete()
        }
    }

    private fun recordLocked(bookId: String?, deltaSeconds: Long, isListening: Boolean, dateKey: String): ReadingStatsData {
        val safeDelta = deltaSeconds.coerceAtLeast(0L)
        val current = loadLocked()
        if (safeDelta <= 0L) return current

        val nextDaily = LinkedHashMap(current.daily)
        val existingDay = nextDaily[dateKey] ?: DailyReadingStat(dateKey)
        nextDaily[dateKey] = if (isListening) {
            existingDay.copy(listeningSeconds = existingDay.listeningSeconds + safeDelta)
        } else {
            existingDay.copy(readingSeconds = existingDay.readingSeconds + safeDelta)
        }

        val nextBooks = LinkedHashMap(current.byBookSeconds)
        val nextBookListen = LinkedHashMap(current.byBookListeningSeconds)
        if (!bookId.isNullOrBlank()) {
            nextBooks[bookId] = (nextBooks[bookId] ?: 0L) + safeDelta
            if (isListening) {
                nextBookListen[bookId] = (nextBookListen[bookId] ?: 0L) + safeDelta
            }
        }

        val updated = current.copy(
            daily = nextDaily,
            byBookSeconds = nextBooks,
            byBookListeningSeconds = nextBookListen
        )
        saveLocked(updated)
        _version.value = _version.value + 1L
        return updated
    }

    suspend fun load(): ReadingStatsData = withContext(io) {
        synchronized(lock) { loadLocked() }
    }

    suspend fun recordReadingSeconds(
        bookId: String?,
        deltaSeconds: Long,
        dateKey: String = currentReadingDateKey()
    ): ReadingStatsData = withContext(io) {
        synchronized(lock) { recordLocked(bookId, deltaSeconds, isListening = false, dateKey = dateKey) }
    }

    suspend fun recordListeningSeconds(
        bookId: String?,
        deltaSeconds: Long,
        dateKey: String = currentReadingDateKey()
    ): ReadingStatsData = withContext(io) {
        synchronized(lock) { recordLocked(bookId, deltaSeconds, isListening = true, dateKey = dateKey) }
    }

    suspend fun summary(todayDateKey: String = currentReadingDateKey()): ReadingStatsSummary =
        summarizeReadingStats(load(), todayDateKey)

    suspend fun bookTotalSeconds(bookId: String): Long =
        load().byBookSeconds[bookId] ?: 0L

    suspend fun bookDuration(bookId: String): BookReadingDuration =
        bookDurationOf(load(), bookId)

    companion object {
        val default: ReadingStatsRepository = ReadingStatsRepository()
    }
}
