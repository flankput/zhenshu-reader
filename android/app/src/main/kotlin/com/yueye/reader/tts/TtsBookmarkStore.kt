package com.yueye.reader.tts

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import org.json.JSONObject

/**
 * 单本书籍的听书断点记录，按 bookId 持久化于 SharedPreferences("tts_bookmarks")。
 */
data class TtsResumePoint(
    val bookId: String,
    val chapterIndex: Int,
    val localBlockIndex: Int,
    val rawCharOffset: Int,
    val sentenceIndex: Int,
    val updatedAt: Long
) {
    fun toJson(): JSONObject = JSONObject()
        .put("bookId", bookId)
        .put("chapterIndex", chapterIndex)
        .put("localBlockIndex", localBlockIndex)
        .put("rawCharOffset", rawCharOffset)
        .put("sentenceIndex", sentenceIndex)
        .put("updatedAt", updatedAt)

    companion object {
        fun fromJson(bookId: String, rawJson: String?): TtsResumePoint? {
            if (rawJson.isNullOrBlank()) return null
            return runCatching {
                val obj = JSONObject(rawJson)
                TtsResumePoint(
                    bookId = obj.optString("bookId").ifBlank { bookId },
                    chapterIndex = obj.optInt("chapterIndex", 0).coerceAtLeast(0),
                    localBlockIndex = obj.optInt("localBlockIndex", 0).coerceAtLeast(0),
                    rawCharOffset = obj.optInt("rawCharOffset", 0).coerceAtLeast(0),
                    sentenceIndex = obj.optInt("sentenceIndex", 0).coerceAtLeast(0),
                    updatedAt = obj.optLong("updatedAt", 0L)
                )
            }.getOrNull()
        }
    }
}

/**
 * 智能续听起播位置解析结果。
 */
data class TtsStartResolution(
    val chapterIndex: Int,
    val localBlockIndex: Int,
    val rawCharOffset: Int,
    val resumedFromBookmark: Boolean
)

/**
 * 智能续听判定（纯函数，可 JVM 单测）：
 * - 若已存断点仍处于当前阅读章节与同块（或当前页块/切片）范围内，则从保存的 rawCharOffset 对应句首续播；
 * - 若用户已手动翻到其他章节、其他段落或同一超长段的其他分页切片，则从当前阅读位置（含 currentPageCharStart）开播。
 */
fun resolveTtsStartPosition(
    savedPoint: TtsResumePoint?,
    currentChapterIndex: Int,
    currentLocalBlockIndex: Int,
    currentPageCharStart: Int = 0,
    currentPageBlockEnd: Int = currentLocalBlockIndex,
    currentPageCharEnd: Int = Int.MAX_VALUE
): TtsStartResolution {
    val safeCh = currentChapterIndex.coerceAtLeast(0)
    val safeBlk = currentLocalBlockIndex.coerceAtLeast(0)
    val safeBlkEnd = currentPageBlockEnd.coerceAtLeast(safeBlk)
    val safeCharStart = currentPageCharStart.coerceAtLeast(0)
    val safeCharEnd = if (currentPageCharEnd <= safeCharStart) Int.MAX_VALUE else currentPageCharEnd

    if (savedPoint != null &&
        savedPoint.chapterIndex == safeCh &&
        savedPoint.localBlockIndex in safeBlk..safeBlkEnd
    ) {
        val withinCharWindow = if (savedPoint.localBlockIndex == safeBlk && safeCharStart > 0) {
            savedPoint.rawCharOffset in safeCharStart until safeCharEnd
        } else if (savedPoint.localBlockIndex == safeBlk && safeCharEnd < Int.MAX_VALUE) {
            savedPoint.rawCharOffset < safeCharEnd
        } else {
            true
        }
        if (withinCharWindow) {
            return TtsStartResolution(
                chapterIndex = savedPoint.chapterIndex,
                localBlockIndex = savedPoint.localBlockIndex,
                rawCharOffset = savedPoint.rawCharOffset.coerceAtLeast(0),
                resumedFromBookmark = true
            )
        }
    }

    return TtsStartResolution(
        chapterIndex = safeCh,
        localBlockIndex = safeBlk,
        rawCharOffset = safeCharStart,
        resumedFromBookmark = false
    )
}

/**
 * 基于 SharedPreferences("tts_bookmarks") 的听书断点持久化存储。
 */
class TtsBookmarkStore(private val prefs: SharedPreferences) {
    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    )

    fun save(point: TtsResumePoint) {
        if (point.bookId.isBlank()) return
        prefs.edit { putString(keyFor(point.bookId), point.toJson().toString()) }
    }

    fun load(bookId: String): TtsResumePoint? {
        if (bookId.isBlank()) return null
        return TtsResumePoint.fromJson(bookId, prefs.getString(keyFor(bookId), null))
    }

    fun remove(bookId: String) {
        if (bookId.isBlank()) return
        prefs.edit { remove(keyFor(bookId)) }
    }

    fun removeAll(bookIds: Collection<String>) {
        if (bookIds.isEmpty()) return
        prefs.edit {
            bookIds.forEach { id ->
                if (id.isNotBlank()) remove(keyFor(id))
            }
        }
    }

    /**
     * 目录编辑后同步重映射听书断点的 chapterIndex；若原章节被删则自动清理断点避免越界。
     */
    fun remapChapter(bookId: String, oldToNewMap: Map<Int, Int>) {
        if (bookId.isBlank()) return
        val point = load(bookId) ?: return
        val newIdx = oldToNewMap[point.chapterIndex]
        if (newIdx == null || newIdx < 0) {
            remove(bookId)
        } else if (newIdx != point.chapterIndex) {
            save(point.copy(chapterIndex = newIdx))
        }
    }

    private fun keyFor(bookId: String): String = "bm_$bookId"

    companion object {
        const val PREFS_NAME = "tts_bookmarks"
    }
}
