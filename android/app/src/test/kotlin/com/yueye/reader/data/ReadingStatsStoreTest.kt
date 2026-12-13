package com.yueye.reader.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ReadingStatsStoreTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun `records reading and listening durations per day and per book atomically`() = runBlocking {
        val repo = ReadingStatsRepository(rootDirProvider = { temp.root })

        repo.recordReadingSeconds("book-a", 180L, dateKey = "2026-12-10")
        repo.recordListeningSeconds("book-a", 120L, dateKey = "2026-12-10")
        repo.recordReadingSeconds("book-b", 300L, dateKey = "2026-12-11")
        repo.recordListeningSeconds("book-a", 240L, dateKey = "2026-12-11")

        val data = repo.load()
        assertEquals(300L, data.daily["2026-12-10"]?.totalSeconds)
        assertEquals(540L, data.daily["2026-12-11"]?.totalSeconds)
        assertEquals(540L, repo.bookTotalSeconds("book-a"))
        assertEquals(300L, repo.bookTotalSeconds("book-b"))

        val summary = repo.summary(todayDateKey = "2026-12-11")
        assertEquals(5, summary.todayReadingMinutes)
        assertEquals(4, summary.todayListeningMinutes)
        assertEquals(14, summary.last7DaysTotalMinutes)
        assertEquals(14, summary.allTimeTotalMinutes)
        assertEquals(2, summary.streakDays)
        assertEquals(2, summary.activeDays)
        assertTrue(File(temp.root, "reading_stats.json").isFile)
    }

    @Test fun `streak counts consecutive days and resets after gap`() {
        val continuousData = ReadingStatsData(
            daily = mapOf(
                "2026-12-08" to DailyReadingStat("2026-12-08", readingSeconds = 120L),
                "2026-12-09" to DailyReadingStat("2026-12-09", listeningSeconds = 60L),
                "2026-12-10" to DailyReadingStat("2026-12-10", readingSeconds = 240L),
                "2026-12-11" to DailyReadingStat("2026-12-11", readingSeconds = 90L)
            )
        )
        assertEquals(4, summarizeReadingStats(continuousData, "2026-12-11").streakDays)

        // If today hasn't been read yet, yesterday's streak is still preserved
        val yesterdayOnly = ReadingStatsData(
            daily = mapOf(
                "2026-12-09" to DailyReadingStat("2026-12-09", readingSeconds = 120L),
                "2026-12-10" to DailyReadingStat("2026-12-10", readingSeconds = 120L)
            )
        )
        assertEquals(2, summarizeReadingStats(yesterdayOnly, "2026-12-11").streakDays)

        // Gap of 1 full day (neither today nor yesterday active) resets streak to 0
        val brokenData = ReadingStatsData(
            daily = mapOf(
                "2026-12-08" to DailyReadingStat("2026-12-08", readingSeconds = 120L),
                "2026-12-09" to DailyReadingStat("2026-12-09", readingSeconds = 120L)
            )
        )
        assertEquals(0, summarizeReadingStats(brokenData, "2026-12-11").streakDays)

        // 7-day window excludes days older than 6 days ago
        val oldData = ReadingStatsData(
            daily = mapOf(
                "2026-12-01" to DailyReadingStat("2026-12-01", readingSeconds = 600L),
                "2026-12-11" to DailyReadingStat("2026-12-11", readingSeconds = 180L)
            )
        )
        val summary = summarizeReadingStats(oldData, "2026-12-11")
        assertEquals(3, summary.last7DaysTotalMinutes)
        assertEquals(13, summary.allTimeTotalMinutes)
    }

    @Test fun `corrupted stats file falls back cleanly without crashing`() = runBlocking {
        File(temp.root, "reading_stats.json").writeText("{corrupted-json")
        val repo = ReadingStatsRepository(rootDirProvider = { temp.root })
        val loaded = repo.load()
        assertTrue(loaded.daily.isEmpty())
        assertTrue(loaded.byBookSeconds.isEmpty())

        // Subsequent write recovers the file cleanly
        repo.recordReadingSeconds("book-x", 60L, dateKey = "2026-12-11")
        assertEquals(60L, repo.bookTotalSeconds("book-x"))
    }

    @Test fun `foreground reading timer deduplicates against active TTS playback and formats durations`() {
        assertTrue(shouldAccumulateForegroundReading(isInForeground = true, isTtsPlaying = false))
        assertFalse(shouldAccumulateForegroundReading(isInForeground = true, isTtsPlaying = true))
        assertFalse(shouldAccumulateForegroundReading(isInForeground = false, isTtsPlaying = false))
        assertFalse(shouldAccumulateForegroundReading(isInForeground = false, isTtsPlaying = true))

        assertEquals("0 分钟", formatReadingDuration(0L))
        assertEquals("< 1 分钟", formatReadingDuration(35L))
        assertEquals("12 分钟", formatReadingDuration(12 * 60L))
        assertEquals("2 小时", formatReadingDuration(2 * 3600L))
        assertEquals("1 小时 25 分钟", formatReadingDuration(3600L + 25 * 60L))
    }

    @Test fun `tracks per-book reading vs listening split stays compatible with 1_7_0 JSON and formats summary`() = runBlocking {
        val repo = ReadingStatsRepository(rootDirProvider = { temp.root })
        // Seed a 1.7.0 legacy reading_stats.json without byBookListeningSeconds
        File(temp.root, "reading_stats.json").writeText(
            """{"version":1,"daily":{"2026-12-10":{"readingSeconds":600,"listeningSeconds":0}},"byBookSeconds":{"legacy-book":600}}"""
        )

        val legacyDur = repo.bookDuration("legacy-book")
        assertEquals(600L, legacyDur.readingSeconds)
        assertEquals(0L, legacyDur.listeningSeconds)
        assertEquals(600L, legacyDur.totalSeconds)
        assertEquals("本书累计阅读 10 分钟", formatBookDurationSummary(legacyDur))

        // Record split reading & listening durations for a new book
        repo.recordReadingSeconds("book-split", 720L, dateKey = "2026-12-11")
        repo.recordListeningSeconds("book-split", 360L, dateKey = "2026-12-11")
        val splitDur = repo.bookDuration("book-split")
        assertEquals(720L, splitDur.readingSeconds)
        assertEquals(360L, splitDur.listeningSeconds)
        assertEquals(1080L, splitDur.totalSeconds)
        assertEquals(1080L, repo.bookTotalSeconds("book-split"))
        assertEquals("本书累计 18 分钟 · 阅读 12 分钟 · 听书 6 分钟", formatBookDurationSummary(splitDur))

        // Listening-only book & empty book
        repo.recordListeningSeconds("book-listen-only", 300L, dateKey = "2026-12-11")
        assertEquals("本书累计听书 5 分钟", formatBookDurationSummary(repo.bookDuration("book-listen-only")))
        assertEquals("", formatBookDurationSummary(repo.bookDuration("unknown-book")))
    }
}
