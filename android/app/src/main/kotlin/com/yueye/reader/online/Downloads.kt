package com.yueye.reader.online

import android.app.Application
import android.content.Context
import android.net.Uri
import android.os.Build
import com.yueye.reader.data.BookStore
import com.yueye.reader.online.DownloadStatus.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * 所有任务变更和快照写入在 serial 排队。网络和书库解析不占用此通道。
 * 旧执行者持有不可变快照，提交前比对对象身份，暂停后立即恢复也不会复用旧响应。
 */
object Downloads {
    // 删书会在持有书库锁的 IO 线程排队等待，独立串行线程避免耗尽共用 IO 池。
    // 此线程不得调用任何需要 BookStore 锁的入口。
    private val serial = Executors.newSingleThreadExecutor { command ->
        Thread(command, "download-records")
    }.asCoroutineDispatcher()
    private val commands = CoroutineScope(serial + SupervisorJob())
    private val worker = Mutex()
    private lateinit var app: Application
    private lateinit var store: DownloadStore
    private lateinit var scheduler: DownloadScheduler
    private val list = MutableStateFlow<List<DownloadTask>>(emptyList())
    internal val tasks: StateFlow<List<DownloadTask>> = list
    private val status = MutableStateFlow("")
    val summary: StateFlow<String> = status
    internal val warning = MutableStateFlow("")
    private val stopped = ConcurrentHashMap.newKeySet<String>()

    fun init(context: Context) {
        app = context.applicationContext as Application
        scheduler = DownloadScheduler(app)
        command {
            store = DownloadStore(File(app.filesDir, "reading-downloads"))
            publish(store.restore(Sites.session()) { warning.value = "有任务记录损坏，已保留原件并停止该任务" })
            runCatching { scheduler.observe() }
            schedule()
        }
    }

    private fun command(block: () -> Unit) {
        commands.launch {
            try {
                block()
            } catch (e: Exception) {
                warning.value = when (e) {
                    is IllegalArgumentException, is DownloadProblem -> e.message ?: "无法处理此任务"
                    else -> "无法更新下载记录，请检查存储空间并重试"
                }
                status.value = warning.value
            }
        }
    }

    private fun publish(current: List<DownloadTask>) {
        list.value = current
        val first = current.firstOrNull { it.state == RUNNING } ?: current.firstOrNull { !it.complete }
            ?: current.firstOrNull()
        status.value = if (first == null) "" else buildString {
            append(first.state.label)
            append(" · ").append(first.book.title.take(25))
            append("  ").append(first.done).append("/").append(first.total)
        }
    }

    private fun save(task: DownloadTask) {
        val current = tasks.value
        val existing = current.indexOfFirst { it.id == task.id }
        try {
            store.save(task)
        } catch (_: Exception) {
            // 磁盘已满时不能覆盖旧检查点，也不能在 RUNNING 上无限重试写入。
            val reason = "无法写入下载记录，请检查空间后重试"
            if (existing >= 0) publish(current.toMutableList().also {
                it[existing] = current[existing].copy(state = PAUSED, reason = reason)
            })
            if (!task.txt && existing >= 0) Online.notifyLibrary()
            warning.value = reason
            throw DownloadProblem(reason)
        }
        if (existing < 0) publish(listOf(task) + current)
        else publish(current.toMutableList().also { it[existing] = task })
        // 避免每完成一章都让书架重新读取整库，仅在一次批处理结束或停下时刷新。
        if (!task.txt && task.state != RUNNING && task.state != READY) Online.notifyLibrary()
        if (task.complete) {
            store.directory(task).listFiles()?.filter { it.name != "task.json" }?.forEach { it.delete() }
            tasks.value.filter { it.complete }.drop(30).forEach(::remove)
        }
    }

    private fun remove(task: DownloadTask) {
        store.remove(task)
        publish(tasks.value.filterNot { it.id == task.id })
        stopped.remove(task.id)
        if (!task.txt) Online.notifyLibrary()
    }

    fun txt(book: SiteBook, volumes: List<SiteVolume>, shelves: List<String>, publicCopy: Boolean,
            mobile: Boolean, appendTo: String = "") {
        val epoch = Sites.session()
        command {
            add(DownloadTask(book, epoch, mobile, orderedVolumes(volumes), shelves = shelves,
                publicCopy = publicCopy, appendTo = appendTo))
        }
    }

    fun offline(bookId: String, title: String, url: String, range: IntRange, mobile: Boolean) {
        val epoch = Sites.session()
        command {
            require(!range.isEmpty() && range.first >= 0 && range.last < Int.MAX_VALUE) { "请选择有效章节范围" }
            add(DownloadTask(SiteBook(title, "", url), epoch, mobile,
                bookId = bookId, first = range.first, total = range.last - range.first + 1))
        }
    }

    private fun add(task: DownloadTask) {
        if (tasks.value.any { !it.complete && it.sameRequest(task) }) {
            warning.value = "已有相同任务，请在列表中处理"
            return
        }
        save(task.restored(Sites.session()))
        schedule()
    }

    fun cancelBook(bookId: String, url: String = "") {
        fun matches(t: DownloadTask) = t.relatesTo(bookId, url)
        tasks.value.filter(::matches).forEach { stopped.add(it.id) }
        // 先等已提交的入队命令完成，依次删除可恢复记录后方可删除书库目录。
        runBlocking(serial) { tasks.value.filter(::matches).forEach(::remove) }
    }

    fun sessionChanged() {
        command {
            tasks.value.filter { !it.complete && it.session != Sites.session() }.forEach {
                save(it.copy(state = PAUSED, reason = "网页登录状态变化，请确认当前账号后继续"))
            }
        }
    }

    internal fun cancel(id: String) {
        stopped.add(id)
        command { tasks.value.find { it.id == id }?.let(::remove) }
    }

    internal fun pause(id: String) {
        stopped.add(id)
        command {
            try {
                tasks.value.find { it.id == id && it.runnable }?.let { save(it.copy(state = PAUSED, reason = "")) }
            } finally { stopped.remove(id) }
        }
    }

    internal fun resume(id: String, mobile: Boolean) {
        val epoch = Sites.session()
        command {
            val t = tasks.value.firstOrNull { it.id == id && !it.complete } ?: return@command
            save(t.resume(epoch, mobile).restored(Sites.session()))
            stopped.remove(id)
            schedule()
        }
    }

    internal fun networkChanged() {
        command {
            if (tasks.value.any { it.state == WAIT && scheduler.connected(it.mobile) }) schedule()
        }
    }

    internal fun afterJob() {
        // 等系统处理 jobFinished，避免 getPendingJob 命中刚结束的任务。
        commands.launch {
            delay(500)
            command { schedule() }
        }
    }

    private fun schedule() {
        val ready = tasks.value.filter { it.runnable && it.id !in stopped }
        if (ready.isEmpty()) return
        val waiting = ready.all { it.state == WAIT && !scheduler.connected(it.mobile) }
        if (!scheduler.schedule(waiting, ready.any { it.mobile })) {
            ready.forEach { save(it.copy(state = FAILED, reason = "系统未接收后台任务，请稍后重试")) }
        }
    }

    internal suspend fun drain() = worker.withLock {
        while (currentCoroutineContext().isActive) {
            val next = withContext(serial) {
                tasks.value.lastOrNull { t ->
                    t.runnable && t.id !in stopped && (t.state != WAIT || scheduler.connected(t.mobile))
                }?.let { task ->
                    if (task.state == RUNNING) task else task.copy(state = RUNNING, reason = "").also(::save)
                }
            } ?: break
            execute(next)
        }
    }

    private suspend fun execute(initial: DownloadTask) {
        var task = initial
        val job = currentCoroutineContext().job
        fun current() = job.isActive && task.id !in stopped && tasks.value.any { it === task }
        fun valid() = current() && task.session == Sites.session()
        suspend fun update(next: DownloadTask) {
            withContext(serial) {
                if (!current()) throw DownloadProblem("下载状态变化")
                save(next)
                // StateFlow 会合并内容相等的对象，以实际发布的快照身份进行后续判断。
                task = tasks.value.first { it.id == next.id }
            }
        }
        val dir = store.directory(task)
        fun route() = DownloadRoute(scheduler.route(task.mobile) ?: throw NetworkWait())
        try {
            if (!valid()) throw DownloadProblem("会话已变化")
            if (!task.txt) {
                while (task.done < task.total) {
                    val index = task.first + task.done
                    val cached = File(BookStore.root, task.bookId + "/web/$index")
                    if (cached.isDirectory) {
                        Online.cache(task.bookId, index, task.session) {
                            valid() && cached.isDirectory
                        }
                    } else withContext(route()) {
                        Online.cache(task.bookId, index, task.session, ::valid)
                    }
                    update(task.copy(done = task.done + 1))
                }
            } else if (task.bookId.isEmpty()) {
                dir.listFiles()?.filter { it.name.endsWith(".tmp") }?.forEach { it.delete() }
                val hashes = task.hashes.toMutableList()
                for ((i, volume) in task.parts.withIndex()) {
                    if (!valid()) throw DownloadProblem("任务已停止")
                    val file = File(dir, volume.number.toString() + ".txt")
                    if (i < hashes.size && file.isFile && downloadSha(file) == hashes[i]) continue
                    checkDownloadSpace(dir.usableSpace, 0)
                    if (file.exists() && !file.delete()) throw DownloadProblem("无法清理损坏的分卷")
                    withContext(route()) { Sites.download(volume, file) }
                    Sites.normalize(file, task.book, volume, null, ::valid)
                    val digest = downloadSha(file)
                    if (hashes.withIndex().any { (k, value) -> k != i && value == digest }) {
                        throw DownloadProblem("分卷内容重复，请刷新目录")
                    }
                    if (i < hashes.size) hashes[i] = digest else hashes.add(digest)
                    update(task.copy(done = hashes.size, hashes = hashes.toList()))
                }
                val file = mergeDownloads(dir, task.book, task.parts, hashes, ::valid)
                val id = Online.importTxt(task.book, file, task.shelves, task.session, task.appendTo,
                    hashes.singleOrNull().orEmpty(), ::valid)
                update(task.copy(bookId = id))
                file.delete()
            }
            while (task.needsExport) {
                if (Build.VERSION.SDK_INT < 29) {
                    update(task.copy(state = EXPORT, reason = "已入架，请选择下载目录另存原件"))
                    return
                }
                exportOriginal(app.contentResolver, dir, task, ::valid) { uri ->
                    update(task.copy(pendingUri = uri))
                }
                update(task.copy(exported = task.exported + 1, pendingUri = ""))
            }
            update(task.copy(state = COMPLETE))
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            if (!current()) return
            val (state, reason) = when {
                !valid() -> PAUSED to "网页登录状态变化，请确认当前账号后继续"
                failure is NetworkWait -> WAIT to if (task.mobile) "等待联网" else "等待 Wi-Fi"
                failure is DownloadSpace || failure.message.orEmpty().contains("空间不足") ||
                    failure.message.orEmpty().contains("ENOSPC") -> PAUSED to "空间不足，请清理存储后继续"
                task.needsExport -> FAILED to "已入架，另存失败。重试只处理未保存的原件"
                failure is SiteVerificationException -> CHECK to (failure.message ?: "请在原页完成验证")
                failure is DownloadProblem -> FAILED to failure.message.orEmpty()
                !scheduler.connected(task.mobile) -> WAIT to if (task.mobile) "等待联网" else "等待 Wi-Fi"
                else -> FAILED to safeFailure(failure)
            }
            withContext(serial) { if (current()) save(task.copy(state = state, reason = reason)) }
        }
    }

    internal fun saveSelected(id: String, uri: Uri) {
        commands.launch {
            val task = tasks.value.firstOrNull { it.id == id && it.state == EXPORT } ?: return@launch
            fun valid() = task.id !in stopped && tasks.value.any { it === task } && task.session == Sites.session()
            try {
                withContext(Dispatchers.IO) {
                    writeOriginal(app.contentResolver, uri, task.original(store.directory(task)), ::valid)
                }
                if (valid()) {
                    val next = task.copy(exported = task.exported + 1)
                    save(if (next.needsExport) next else next.copy(state = COMPLETE, reason = ""))
                }
            } catch (_: Exception) {
                warning.value = "另存失败，请检查位置和空间，重新选择文件"
            }
        }
    }
}

private class NetworkWait : Exception()

private fun safeFailure(failure: Exception): String {
    val message = failure.message.orEmpty()
    if (message.length in 1..100 && message.first() in '一'..'龥' &&
        !message.contains("://") && !message.contains("/") && !message.contains("?")
    ) return message
    return "下载或入架失败，请检查网络、目录和存储后重试"
}
