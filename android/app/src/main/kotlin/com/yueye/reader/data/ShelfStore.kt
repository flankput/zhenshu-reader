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

data class BookShelf(
    val id: String,
    val name: String,
    val createdAt: Long
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("name", name)
        .put("createdAt", createdAt)

    companion object {
        fun fromJson(obj: JSONObject): BookShelf = BookShelf(
            id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
            name = obj.optString("name").trim(),
            createdAt = obj.optLong("createdAt", 0L)
        )
    }
}

enum class BookStatusFilter {
    ALL,
    UNREAD,
    FINISHED
}

/**
 * 书架统一筛选与置顶排序：
 * - 置顶书（pinnedAt > 0）始终按 pinnedAt 倒序排在最前；
 * - 其余书籍按最近阅读倒序或按书名升序排列。
 */
fun sortAndFilterShelfBooks(
    books: List<Book>,
    query: String,
    selectedShelfId: String?,
    statusFilter: BookStatusFilter,
    recentFirst: Boolean
): List<Book> {
    val cleanQuery = query.trim()
    val filtered = books.filter { book ->
        val matchesQuery = cleanQuery.isEmpty() ||
            book.title.contains(cleanQuery, ignoreCase = true) ||
            book.author.contains(cleanQuery, ignoreCase = true)
        val matchesShelf = selectedShelfId == null || selectedShelfId in book.shelfIds
        val matchesStatus = when (statusFilter) {
            BookStatusFilter.ALL -> true
            BookStatusFilter.UNREAD -> !book.finished && book.lastReadAt <= 0L
            BookStatusFilter.FINISHED -> book.finished
        }
        matchesQuery && matchesShelf && matchesStatus
    }
    val pinned = filtered.filter { it.pinnedAt > 0L }.sortedByDescending { it.pinnedAt }
    val unpinned = filtered.filter { it.pinnedAt <= 0L }.let { list ->
        if (recentFirst) list.sortedByDescending { it.lastReadAt }
        else list.sortedBy { it.title.lowercase() }
    }
    return pinned + unpinned
}

/**
 * 全局自定义书单仓储（books/shelves.json），支持原子写与增删改。
 * 删除书单仅解除书籍关联，绝不删除任何书籍。
 */
class ShelfRepository(
    private val rootDirProvider: () -> File = { BookStore.root }
) {
    private val io = Dispatchers.IO

    private fun shelvesFile(): File = File(rootDirProvider(), "shelves.json")

    private fun loadLocked(): List<BookShelf> {
        val file = shelvesFile()
        if (!file.isFile) return emptyList()
        return runCatching {
            val root = JSONObject(file.readText())
            val arr = root.optJSONArray("shelves") ?: return emptyList()
            (0 until arr.length()).mapNotNull { i ->
                val shelf = BookShelf.fromJson(arr.getJSONObject(i))
                shelf.takeIf { it.name.isNotBlank() }
            }
        }.getOrDefault(emptyList())
    }

    private fun saveLocked(shelves: List<BookShelf>) {
        val file = shelvesFile()
        file.parentFile?.mkdirs()
        val root = JSONObject()
            .put("version", 1)
            .put("shelves", JSONArray().apply { shelves.forEach { put(it.toJson()) } })
        val temp = File(file.parentFile, file.name + ".tmp")
        temp.writeText(root.toString())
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

    suspend fun loadShelves(): List<BookShelf> = withContext(io) {
        synchronized(this) { loadLocked() }
    }

    suspend fun createShelf(name: String, now: Long = System.currentTimeMillis()): BookShelf = withContext(io) {
        synchronized(this) {
            val clean = name.trim()
            require(clean.isNotEmpty()) { "书单名称不能为空" }
            require(clean.length <= 24) { "书单名称最多 24 字" }
            val current = loadLocked()
            require(current.none { it.name.equals(clean, ignoreCase = true) }) { "已存在同名书单" }
            val created = BookShelf(
                id = UUID.randomUUID().toString().replace("-", "").take(12),
                name = clean,
                createdAt = now
            )
            saveLocked(current + created)
            created
        }
    }

    suspend fun renameShelf(shelfId: String, newName: String): List<BookShelf> = withContext(io) {
        synchronized(this) {
            val clean = newName.trim()
            require(clean.isNotEmpty()) { "书单名称不能为空" }
            require(clean.length <= 24) { "书单名称最多 24 字" }
            val current = loadLocked()
            require(current.any { it.id == shelfId }) { "书单不存在" }
            require(current.none { it.id != shelfId && it.name.equals(clean, ignoreCase = true) }) { "已存在同名书单" }
            val next = current.map { if (it.id == shelfId) it.copy(name = clean) else it }
            saveLocked(next)
            next
        }
    }

    suspend fun deleteShelf(shelfId: String): List<BookShelf> = withContext(io) {
        synchronized(this) {
            val current = loadLocked()
            val next = current.filterNot { it.id == shelfId }
            saveLocked(next)
            next
        }
    }
}
