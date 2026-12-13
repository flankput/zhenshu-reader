package com.yueye.reader.online

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

internal enum class DownloadStatus(val label: String) {
    READY("等待中"), WAIT("等待网络"), RUNNING("进行中"), PAUSED("已暂停"),
    CHECK("待验证"), FAILED("失败"), EXPORT("待另存"), COMPLETE("已完成")
}

private fun JSONArray.strings() = List(length()) { getString(it) }

/** 单独持久化每份任务。分卷只在原文件落盘并验证后记账，章节只在整章发布后记账。 */
internal data class DownloadTask(
    val book: SiteBook, val session: Long, val mobile: Boolean,
    val parts: List<SiteVolume> = emptyList(),
    val bookId: String = "", val first: Int = 0, val total: Int = parts.size,
    val shelves: List<String> = emptyList(), val publicCopy: Boolean = false,
    val appendTo: String = "",
    val done: Int = 0, val hashes: List<String> = emptyList(), val exported: Int = 0,
    val pendingUri: String = "",
    val state: DownloadStatus = DownloadStatus.READY, val reason: String = "",
    val id: String = UUID.randomUUID().toString(), val created: Long = System.currentTimeMillis()
) {
    val txt get() = parts.isNotEmpty()
    val needsExport get() = txt && publicCopy && bookId.isNotBlank() && exported < total
    val runnable get() = state in setOf(DownloadStatus.READY, DownloadStatus.WAIT, DownloadStatus.RUNNING)
    val complete get() = state == DownloadStatus.COMPLETE
    val range get() = if (txt) parts.first().first..parts.last().last else first + 1..first + total

    fun sameRequest(other: DownloadTask): Boolean =
        txt == other.txt && range == other.range &&
            (if (txt) book.url == other.book.url && appendTo == other.appendTo else bookId == other.bookId)

    fun relatesTo(id: String, origin: String): Boolean =
        (id.isNotBlank() && (bookId == id || appendTo == id)) ||
            (origin.isNotBlank() && txt && book.url == origin && bookId.isBlank())

    fun restored(current: Long): DownloadTask = when {
        !runnable -> this
        session != current -> copy(state = DownloadStatus.PAUSED, reason = "网页登录状态变化，请确认后继续")
        else -> copy(state = DownloadStatus.READY, reason = "")
    }

    fun resume(current: Long, allowMobile: Boolean): DownloadTask {
        val reset = txt && session != current && bookId.isEmpty()
        return copy(
            state = DownloadStatus.READY, session = current, mobile = allowMobile, reason = "",
            hashes = if (reset) emptyList() else hashes, done = if (reset) 0 else done
        )
    }

    fun encode(): String = JSONObject()
        .put("id", id).put("created", created).put("session", session).put("mobile", mobile)
        .put("title", book.title).put("author", book.author).put("url", book.url)
        .put("parts", JSONArray().apply {
            parts.forEach { part ->
                put(JSONObject().put("title", part.title).put("url", part.url).put("number", part.number)
                    .put("first", part.first).put("last", part.last).put("headings", JSONArray(part.headings)))
            }
        })
        .put("bookId", bookId).put("first", first).put("total", total)
        .put("shelves", JSONArray(shelves)).put("public", publicCopy).put("append", appendTo)
        .put("done", done).put("hashes", JSONArray(hashes)).put("exported", exported)
        .put("pending", pendingUri).put("state", state.name).put("reason", reason).toString()

    companion object {
        fun decode(raw: String): DownloadTask = with(JSONObject(raw)) {
            val parts = getJSONArray("parts")
            DownloadTask(
                book = SiteBook(getString("title"), getString("author"), getString("url")),
                session = getLong("session"), mobile = getBoolean("mobile"),
                parts = List(parts.length()) { i ->
                    val p = parts.getJSONObject(i)
                    SiteVolume(p.getString("title"), p.getString("url"), p.getInt("number"),
                        p.getInt("first"), p.getInt("last"), p.getJSONArray("headings").strings())
                },
                bookId = getString("bookId"), first = getInt("first"), total = getInt("total"),
                shelves = getJSONArray("shelves").strings(), publicCopy = getBoolean("public"),
                appendTo = getString("append"), done = getInt("done"), hashes = getJSONArray("hashes").strings(),
                exported = getInt("exported"), pendingUri = getString("pending"),
                state = DownloadStatus.valueOf(getString("state")), reason = getString("reason"),
                id = getString("id"), created = getLong("created")
            ).also { task ->
                require(UUID.fromString(task.id).toString() == task.id)
                require(task.total > 0 && task.done in 0..task.total && task.exported in 0..task.done)
                require(task.bookId.none { it in "/\\" } && task.bookId != ".." && task.bookId != ".")
                require(task.appendTo.none { it in "/\\" } && task.appendTo != ".." && task.appendTo != ".")
                if (task.txt) {
                    require(task.parts == orderedVolumes(task.parts) && task.total == task.parts.size)
                    require(task.done == task.hashes.size)
                } else require(task.bookId.isNotBlank() && task.first >= 0)
            }
        }
    }
}

internal class DownloadStore(private val root: File) {
    fun directory(task: DownloadTask) = File(root, task.id)

    /** 先移除唯一恢复入口，再清理分卷。删除失败须中断上层删书。 */
    fun remove(task: DownloadTask) {
        val dir = directory(task)
        val marker = File(dir, "task.json")
        try {
            Files.deleteIfExists(marker.toPath())
        } catch (_: java.io.IOException) {
            throw DownloadProblem("无法停止关联下载，请检查存储后重试")
        }
        dir.deleteRecursively()
    }
    fun save(task: DownloadTask) {
        val dir = directory(task)
        check(dir.isDirectory || dir.mkdirs())
        val temp = File(dir, "task.new")
        temp.outputStream().use {
            it.write(task.encode().toByteArray())
            it.fd.sync()
        }
        Files.move(temp.toPath(), File(dir, "task.json").toPath(),
            StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }

    fun restore(session: Long, damaged: () -> Unit): List<DownloadTask> =
        root.listFiles().orEmpty().mapNotNull { dir ->
            val file = File(dir, "task.json")
            if (!file.isFile) return@mapNotNull null
            runCatching {
                DownloadTask.decode(file.readText()).also { require(it.id == dir.name) }.restored(session)
            }.getOrElse { damaged(); null }
        }.sortedByDescending { it.created }
}
