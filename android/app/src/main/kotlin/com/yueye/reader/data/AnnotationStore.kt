package com.yueye.reader.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/** 4 套适配明暗双主题的雅致莫兰迪高亮色。 */
enum class HighlightColor(
    val wireKey: String,
    val displayName: String,
    val lightBgArgb: Long,
    val darkBgArgb: Long,
    val accentBarArgb: Long
) {
    SAND("sand", "暖沙", 0x45D9B36C, 0x48C9A258, 0xFFC59642),
    SAGE("sage", "竹青", 0x3D7CA688, 0x456A9B78, 0xFF5A8D69),
    MIST("mist", "云蓝", 0x3D789CC2, 0x45658CB8, 0xFF567FA8),
    ROSE("rose", "胭脂", 0x3DD48894, 0x45C57482, 0xFFC26A78);

    companion object {
        fun fromWire(value: String?): HighlightColor =
            entries.firstOrNull { it.wireKey.equals(value, ignoreCase = true) || it.name.equals(value, ignoreCase = true) }
                ?: SAND
    }
}

data class BookmarkEntry(
    val id: String,
    val chapterIndex: Int,
    val localBlockIndex: Int,
    val chapterTitle: String,
    val excerpt: String,
    val createdAt: Long
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("chapterIndex", chapterIndex)
        .put("localBlockIndex", localBlockIndex)
        .put("chapterTitle", chapterTitle)
        .put("excerpt", excerpt)
        .put("createdAt", createdAt)

    companion object {
        fun fromJson(obj: JSONObject): BookmarkEntry = BookmarkEntry(
            id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
            chapterIndex = obj.optInt("chapterIndex", 0).coerceAtLeast(0),
            localBlockIndex = obj.optInt("localBlockIndex", 0).coerceAtLeast(0),
            chapterTitle = obj.optString("chapterTitle"),
            excerpt = obj.optString("excerpt"),
            createdAt = obj.optLong("createdAt", 0L)
        )
    }
}

data class HighlightEntry(
    val id: String,
    val chapterIndex: Int,
    val localBlockIndex: Int,
    val chapterTitle: String,
    val excerpt: String,
    val color: HighlightColor,
    val note: String = "",
    val createdAt: Long,
    val updatedAt: Long = createdAt
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("chapterIndex", chapterIndex)
        .put("localBlockIndex", localBlockIndex)
        .put("chapterTitle", chapterTitle)
        .put("excerpt", excerpt)
        .put("color", color.wireKey)
        .put("note", note)
        .put("createdAt", createdAt)
        .put("updatedAt", updatedAt)

    companion object {
        fun fromJson(obj: JSONObject): HighlightEntry = HighlightEntry(
            id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
            chapterIndex = obj.optInt("chapterIndex", 0).coerceAtLeast(0),
            localBlockIndex = obj.optInt("localBlockIndex", 0).coerceAtLeast(0),
            chapterTitle = obj.optString("chapterTitle"),
            excerpt = obj.optString("excerpt"),
            color = HighlightColor.fromWire(obj.optString("color")),
            note = obj.optString("note"),
            createdAt = obj.optLong("createdAt", 0L),
            updatedAt = obj.optLong("updatedAt", obj.optLong("createdAt", 0L))
        )
    }
}

data class BookAnnotations(
    val bookmarks: List<BookmarkEntry> = emptyList(),
    val highlights: List<HighlightEntry> = emptyList()
) {
    fun hasBookmark(chapterIndex: Int, localBlockIndex: Int): Boolean =
        bookmarks.any { it.chapterIndex == chapterIndex && it.localBlockIndex == localBlockIndex }

    fun highlightAt(chapterIndex: Int, localBlockIndex: Int): HighlightEntry? =
        highlights.firstOrNull { it.chapterIndex == chapterIndex && it.localBlockIndex == localBlockIndex }
}

/**
 * 每本书独立懒加载的书签 / 划线 / 批注仓储（books/<bookId>/annotations.json），
 * 绝不在书架首屏加载，支持原子持久化与整洁 Markdown 书摘导出。
 */
class AnnotationRepository(
    private val rootDirProvider: () -> File = { BookStore.root }
) {
    private val io = Dispatchers.IO

    private fun annotationsFile(bookId: String): File =
        File(File(rootDirProvider(), bookId), "annotations.json")

    private fun loadLocked(bookId: String): BookAnnotations {
        val file = annotationsFile(bookId)
        if (!file.isFile) return BookAnnotations()
        return runCatching {
            val root = JSONObject(file.readText())
            val bmArr = root.optJSONArray("bookmarks")
            val bookmarks = if (bmArr == null) emptyList() else (0 until bmArr.length()).map {
                BookmarkEntry.fromJson(bmArr.getJSONObject(it))
            }
            val hlArr = root.optJSONArray("highlights")
            val highlights = if (hlArr == null) emptyList() else (0 until hlArr.length()).map {
                HighlightEntry.fromJson(hlArr.getJSONObject(it))
            }
            BookAnnotations(bookmarks = bookmarks, highlights = highlights)
        }.getOrDefault(BookAnnotations())
    }

    private fun saveLocked(bookId: String, annotations: BookAnnotations) {
        val file = annotationsFile(bookId)
        file.parentFile?.mkdirs()
        val obj = JSONObject()
            .put("version", 1)
            .put("bookmarks", JSONArray().apply { annotations.bookmarks.forEach { put(it.toJson()) } })
            .put("highlights", JSONArray().apply { annotations.highlights.forEach { put(it.toJson()) } })
        atomicWriteJson(file, obj)
    }

    suspend fun load(bookId: String): BookAnnotations = withContext(io) {
        synchronized(BookStore) { loadLocked(bookId) }
    }

    suspend fun toggleBookmark(
        bookId: String,
        chapterIndex: Int,
        localBlockIndex: Int,
        chapterTitle: String,
        excerpt: String,
        now: Long = System.currentTimeMillis()
    ): Pair<BookAnnotations, Boolean> = withContext(io) {
        synchronized(BookStore) {
            val current = loadLocked(bookId)
            val existing = current.bookmarks.firstOrNull {
                it.chapterIndex == chapterIndex && it.localBlockIndex == localBlockIndex
            }
            val (next, added) = if (existing != null) {
                current.copy(bookmarks = current.bookmarks.filterNot { it.id == existing.id }) to false
            } else {
                val entry = BookmarkEntry(
                    id = UUID.randomUUID().toString(),
                    chapterIndex = chapterIndex.coerceAtLeast(0),
                    localBlockIndex = localBlockIndex.coerceAtLeast(0),
                    chapterTitle = chapterTitle.trim(),
                    excerpt = excerpt.replace(Regex("\\s+"), " ").trim().take(120),
                    createdAt = now
                )
                current.copy(bookmarks = listOf(entry) + current.bookmarks) to true
            }
            saveLocked(bookId, next)
            next to added
        }
    }

    suspend fun removeBookmark(bookId: String, bookmarkId: String): BookAnnotations = withContext(io) {
        synchronized(BookStore) {
            val current = loadLocked(bookId)
            val next = current.copy(bookmarks = current.bookmarks.filterNot { it.id == bookmarkId })
            saveLocked(bookId, next)
            next
        }
    }

    suspend fun upsertHighlight(
        bookId: String,
        chapterIndex: Int,
        localBlockIndex: Int,
        chapterTitle: String,
        excerpt: String,
        color: HighlightColor,
        note: String = "",
        now: Long = System.currentTimeMillis()
    ): BookAnnotations = withContext(io) {
        synchronized(BookStore) {
            val current = loadLocked(bookId)
            val cleanExcerpt = excerpt.replace(Regex("\\s+"), " ").trim().take(360)
            val cleanNote = note.trim()
            val existing = current.highlights.firstOrNull {
                it.chapterIndex == chapterIndex && it.localBlockIndex == localBlockIndex
            }
            val updatedList = if (existing != null) {
                current.highlights.map { item ->
                    if (item.id == existing.id) {
                        item.copy(
                            chapterTitle = chapterTitle.trim().ifBlank { item.chapterTitle },
                            excerpt = cleanExcerpt.ifBlank { item.excerpt },
                            color = color,
                            note = cleanNote,
                            updatedAt = now
                        )
                    } else item
                }
            } else {
                val entry = HighlightEntry(
                    id = UUID.randomUUID().toString(),
                    chapterIndex = chapterIndex.coerceAtLeast(0),
                    localBlockIndex = localBlockIndex.coerceAtLeast(0),
                    chapterTitle = chapterTitle.trim(),
                    excerpt = cleanExcerpt,
                    color = color,
                    note = cleanNote,
                    createdAt = now,
                    updatedAt = now
                )
                current.highlights + entry
            }
            val sorted = updatedList.sortedWith(compareBy<HighlightEntry> { it.chapterIndex }.thenBy { it.localBlockIndex })
            val next = current.copy(highlights = sorted)
            saveLocked(bookId, next)
            next
        }
    }

    suspend fun removeHighlight(bookId: String, chapterIndex: Int, localBlockIndex: Int): BookAnnotations = withContext(io) {
        synchronized(BookStore) {
            val current = loadLocked(bookId)
            val next = current.copy(
                highlights = current.highlights.filterNot {
                    it.chapterIndex == chapterIndex && it.localBlockIndex == localBlockIndex
                }
            )
            saveLocked(bookId, next)
            next
        }
    }

    suspend fun removeHighlightById(bookId: String, highlightId: String): BookAnnotations = withContext(io) {
        synchronized(BookStore) {
            val current = loadLocked(bookId)
            val next = current.copy(highlights = current.highlights.filterNot { it.id == highlightId })
            saveLocked(bookId, next)
            next
        }
    }

    /**
     * 目录重排、重命名或删章后同步重映射本书书签与划线的 chapterIndex 与 chapterTitle，
     * 并自动清理指向已删除章节（oldToNewMap[old] < 0）的条目。
     */
    suspend fun remapChapters(
        bookId: String,
        oldToNewMap: Map<Int, Int>,
        newTitlesByNewIndex: Map<Int, String> = emptyMap()
    ): BookAnnotations = withContext(io) {
        synchronized(BookStore) {
            val current = loadLocked(bookId)
            if (current.bookmarks.isEmpty() && current.highlights.isEmpty()) return@synchronized current
            val nextBookmarks = current.bookmarks.mapNotNull { bm ->
                val newIdx = oldToNewMap[bm.chapterIndex] ?: return@mapNotNull null
                if (newIdx < 0) return@mapNotNull null
                bm.copy(
                    chapterIndex = newIdx,
                    chapterTitle = newTitlesByNewIndex[newIdx]?.takeIf { it.isNotBlank() } ?: bm.chapterTitle
                )
            }
            val nextHighlights = current.highlights.mapNotNull { hl ->
                val newIdx = oldToNewMap[hl.chapterIndex] ?: return@mapNotNull null
                if (newIdx < 0) return@mapNotNull null
                hl.copy(
                    chapterIndex = newIdx,
                    chapterTitle = newTitlesByNewIndex[newIdx]?.takeIf { it.isNotBlank() } ?: hl.chapterTitle
                )
            }.sortedWith(compareBy<HighlightEntry> { it.chapterIndex }.thenBy { it.localBlockIndex })
            val next = BookAnnotations(bookmarks = nextBookmarks, highlights = nextHighlights)
            if (next != current) {
                saveLocked(bookId, next)
            }
            next
        }
    }

    fun exportToMarkdown(
        bookTitle: String,
        author: String = "",
        annotations: BookAnnotations
    ): String {
        val sb = StringBuilder()
        sb.append("# 《").append(bookTitle.ifBlank { "未命名书籍" }).append("》阅读书摘\n")
        if (author.isNotBlank()) {
            sb.append("\n作者：").append(author.trim()).append("\n")
        }
        if (annotations.highlights.isEmpty() && annotations.bookmarks.isEmpty()) {
            sb.append("\n暂无划线、批注或书签。\n")
            return sb.toString()
        }
        if (annotations.highlights.isNotEmpty()) {
            val grouped = annotations.highlights
                .sortedWith(compareBy<HighlightEntry> { it.chapterIndex }.thenBy { it.localBlockIndex })
                .groupBy { it.chapterIndex }
            for ((chIdx, entries) in grouped) {
                val chTitle = entries.firstOrNull()?.chapterTitle?.ifBlank { "第 ${chIdx + 1} 章" } ?: "第 ${chIdx + 1} 章"
                sb.append("\n## ").append(chTitle).append("\n\n")
                for (entry in entries) {
                    sb.append("> ").append(entry.excerpt.replace("\n", "\n> ")).append("\n")
                    sb.append("\n- 标记：").append(entry.color.displayName)
                    if (entry.note.isNotBlank()) {
                        sb.append("\n- 批注：").append(entry.note)
                    }
                    sb.append("\n\n")
                }
            }
        }
        if (annotations.bookmarks.isNotEmpty()) {
            sb.append("\n## 书签\n\n")
            val sortedBm = annotations.bookmarks.sortedWith(compareBy<BookmarkEntry> { it.chapterIndex }.thenBy { it.localBlockIndex })
            for (bm in sortedBm) {
                val title = bm.chapterTitle.ifBlank { "第 ${bm.chapterIndex + 1} 章" }
                sb.append("- **").append(title).append("**")
                if (bm.excerpt.isNotBlank()) {
                    sb.append("：").append(bm.excerpt)
                }
                sb.append("\n")
            }
        }
        return sb.toString().trimEnd() + "\n"
    }

    private fun atomicWriteJson(file: File, value: JSONObject) {
        val temp = File(file.parentFile, file.name + ".tmp")
        temp.writeText(value.toString())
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
}
