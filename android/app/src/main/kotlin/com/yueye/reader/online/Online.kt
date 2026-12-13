package com.yueye.reader.online

import android.content.Context
import androidx.core.content.edit
import com.yueye.reader.core.*
import com.yueye.reader.data.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

internal fun suggestedShelves(title: String, books: List<Book>, defaultName: String, shelves: List<BookShelf>): List<String> {
    val key = SeriesTitleParser.seriesKeyFromTitle(title)
    val matches = books.filter { key.isNotEmpty() && it.seriesKey == key }
    val valid = shelves.map { it.id }.toSet()
    return matches.map { it.shelfIds.toSet() }.reduceOrNull { a, b -> a intersect b }
        .orEmpty().intersect(valid).toList().ifEmpty {
            listOfNotNull(shelves.singleOrNull { it.name == defaultName }?.id)
        }
}

internal fun Book.aligns(detail: SiteDetail): Boolean =
    online == null && !customChapterOrder && title == detail.book.title &&
        author.isNotBlank() && author == detail.book.author && chapters.isNotEmpty() &&
        chapters.size <= detail.chapters.size && chapters.map { it.title }.distinct().size == chapters.size &&
        chapters.all { it.title == detail.chapters[it.index].title ||
            it.title == normalizedTxtHeading(it.index + 1, detail.chapters[it.index].title) }

internal fun continuousAfter(last: String, titles: List<String>): Boolean {
    val pattern = Regex("""^第\s*(\d+)\s*章""")
    fun number(t: String) = pattern.find(t)?.groupValues?.get(1)?.toIntOrNull()
    val start = number(last) ?: return false
    return titles.isNotEmpty() && titles.withIndex().all { (i, title) -> number(title) == start + i + 1 }
}

object Online {
    private var ttsMarks: com.yueye.reader.tts.TtsBookmarkStore? = null
    private lateinit var repo: BookRepository
    private var checkPrefs: android.content.SharedPreferences? = null
    private var initialized = false
    private val importLock = Mutex()
    private val locks = Array(64) { Mutex() }
    val revision = MutableStateFlow(0)
    fun init(context: Context) {
        ttsMarks = com.yueye.reader.tts.TtsBookmarkStore(context.applicationContext)
        repo = BookRepository(context.applicationContext)
        checkPrefs = context.getSharedPreferences("web-reading",0)
        initialized = true
    }

    internal fun testRepository(repository: BookRepository) { repo = repository }
    fun notifyLibrary() = changed()
    private fun changed() = revision.update { it + 1 }
    fun sessionChanged() {
        if (!initialized) return
        Sites.invalidate()
        Downloads.sessionChanged()
    }
    fun beforeDelete(id: String, url: String) {
        if (initialized) Downloads.cancelBook(id, url)
    }

    private fun folder(id: String): File {
        require(id.matches(Regex("[A-Za-z0-9_-]+")))
        return File(BookStore.root, id).also { check(File(it, "meta.json").isFile) { "书籍已删除" } }
    }
    private fun checkActive(epoch: Long, valid: () -> Boolean) {
        if (Sites.session() != epoch) throw SiteVerificationException("登录状态变化，请重新确认")
        check(valid()) { "任务已结束" }
    }
    private val staging get() = File(BookStore.root.parentFile, "web-staging")
    private fun space() {
        check(BookStore.root.parentFile!!.usableSpace > 16L * 1024 * 1024) { "空间不足，请清理后重试" }
    }

    suspend fun follow(detail: SiteDetail, text: String, shelves: List<String>, epoch: Long, link: String? = null): String =
        withContext(Dispatchers.IO) {
            val book = detail.book
            val entries = detail.chapters
            require(entries.isNotEmpty() && entries.distinctBy { it.url }.size == entries.size)
            require(text.isNotBlank())
            space()
            val temp = if (link == null) OnlineIndex.prepare(staging, entries.first(), text) else null
            val job = coroutineContext.job
            try {
                synchronized(BookStore) {
                    checkActive(epoch) { job.isActive }
                    val root = BookStore.root.apply { mkdirs() }
                    root.listFiles()?.firstOrNull { dir ->
                        !File(dir, "unshelved").exists() && File(dir, "web.json").isFile && runCatching { OnlineIndex.read(dir).origin == book.url }.getOrDefault(false)
                    }?.let { return@synchronized it.name }
                    if (link == null) {
                        // 从找书详情入架也沿用同源、同一目录的在线记录，保留缓存与续读位置。
                        val prior = root.listFiles().orEmpty().singleOrNull { dir ->
                            File(dir,"unshelved").exists() && runCatching {
                                val old = OnlineIndex.read(dir).expandCatalog(book.url,entries)
                                old.origin==book.url && old.reliable && old.compare(detail).isEmpty()
                            }.getOrDefault(false)
                        }
                        if (prior!=null) {
                            val metaFile=File(prior,"meta.json")
                            val metadata=JSONObject(metaFile.readText()).put("shelfIds",JSONArray(shelves))
                                .put("title",book.title).put("author",book.author)
                            metaFile.publish(metadata.toString())
                            val privateMode=checkPrefs?.getBoolean("private:" + webOrigin(book.url),false)==true
                            OnlineIndex.write(prior,OnlineIndex.read(prior).copy(entries=entries,reliable=true,following=!privateMode))
                            checkActive(epoch) { job.isActive }
                            check(File(prior,"unshelved").delete())
                            changed()
                            return@synchronized prior.name
                        }
                    }
                    if (link != null) {
                        val dir = folder(link)
                        val local = requireNotNull(repo.parseBookFolder(dir))
                        require(local.aligns(detail)) { "本地目录不能可靠对应，请单独入架" }
                        OnlineIndex.write(dir, OnlineMeta(book.url, entries, local.chapters.size)) { checkActive(epoch) { job.isActive } }
                        changed()
                        return@synchronized link
                    }
                    val id = UUID.randomUUID().toString()
                    val dir = File(staging, id)
                    check(dir.mkdirs())
                    try {
                        val meta = JSONObject().put("title", book.title).put("author", book.author)
                            .put("format", "WEB").put("sourceName", extractDisplayHost(book.url))
                            .put("createdAt", System.currentTimeMillis()).put("bytes", 0)
                            .put("shelfIds", JSONArray(shelves)).put("parserVersion", BookParser.INDEX_VERSION)
                        for (k in listOf("chapters","blocks","images","missingImages")) meta.put(k, JSONArray())
                        File(dir, "meta.json").publish(meta.toString())
                        val privateMode=checkPrefs?.getBoolean("private:" + webOrigin(book.url),false)==true
                        OnlineIndex.write(dir, OnlineMeta(book.url, entries,following=!privateMode))
                        OnlineIndex.commit(dir, 0, requireNotNull(temp), false)
                        checkActive(epoch) { job.isActive }
                        check(dir.renameTo(File(root, id))) { "无法入架，请检查空间" }
                        changed()
                        id
                    } finally { dir.deleteRecursively() }
                }
            } finally { temp?.deleteRecursively() }
        }

    suspend fun savedBook(book: Book): Book = if (book.online == null) book else
        requireNotNull(repo.book(book.id)) { "已移除书籍" }

    suspend fun ensureChapter(book: Book, chapter: Int): Book {
        if (book.online == null || chapter < book.online.local) return book
        if (book.online.pendingFrom in 0..chapter && chapter !in book.online.saved) {
            checkUpdate(book)
            check(savedBook(book).online?.conflict.isNullOrEmpty()) { "目录或原文有变化，请核对原版" }
        }
        load(book.id, chapter, Sites.session(), false) { true }
        return savedBook(book)
    }
    suspend fun cache(bookId: String, index: Int, session: Long, valid: () -> Boolean) =
        load(bookId, index, session, true, valid)

    private suspend fun load(id: String, i: Int, epoch: Long, pin: Boolean, valid: () -> Boolean): Unit =
        withContext(Dispatchers.IO) {
            val job = coroutineContext.job
            val guard = { checkActive(epoch) { job.isActive && valid() } }
            locks[(id.hashCode() + i) and 63].withLock {
                val entry = synchronized(BookStore) {
                    guard()
                    val dir = folder(id)
                    val m = OnlineIndex.read(dir)
                    require(i in m.entries.indices)
                    if (i < m.local) return@withContext
                    val part = File(dir, "web/$i")
                    if (part.isDirectory) {
                        OnlineIndex.verify(part)
                        if (pin && !File(part, "keep").exists()) File(part, "keep").publish("1")
                        return@withContext
                    }
                    check((m.following || m.rendered && m.reliable) && m.conflict.isBlank()) { "已停止追更或目录有变化，请在追更管理中核对" }
                    m.entries[i]
                }
                try {
                    space()
                    val body = WebFetch.full(entry)
                    val temp = OnlineIndex.prepare(staging, entry, body)
                    try {
                        synchronized(BookStore) {
                            val dir = folder(id)
                            val m = OnlineIndex.read(dir)
                            check((m.following || m.rendered && m.reliable) && m.conflict.isEmpty() && m.entries[i] == entry)
                            guard()
                            val anchor = File(dir, "web/$i.sha")
                            if (anchor.exists()) check(anchor.readText() == File(temp, "source.txt").digest()) {
                                "原网站已改章，暂不覆盖旧版位置"
                            }
                            OnlineIndex.commit(dir, i, temp, pin, guard)
                        }
                    } finally { temp.deleteRecursively() }
                } catch (e: Exception) {
                    synchronized(BookStore) {
                        if (job.isActive && epoch == Sites.session() && valid()) runCatching {
                            val dir = folder(id)
                            File(dir, "web").mkdirs()
                            File(dir, "web/$i.failed").createNewFile()
                        }
                    }
                    throw e
                }
            }
        }

    private val updateLock = Mutex()
    internal fun due(now: Long, last: Long) = last <= 0 || now - last >= 6 * 60 * 60 * 1000L

    suspend fun checkDue(context: Context) = withContext(Dispatchers.IO) {
        val prefs = context.getSharedPreferences("web-reading",0)
        val epoch = Sites.session()
        for (book in repo.shelfBooks()) {
            ensureActive()
            if (Sites.session() != epoch) break
            val m = book.online ?: continue
            if (!m.following || !m.reliable || m.damaged || m.conflict.isNotEmpty()) continue
            val origin = runCatching { webOrigin(m.origin) }.getOrNull() ?: continue
            updateLock.withLock {
                val key = "checked:" + book.id
                val now = System.currentTimeMillis()
                if (!due(now,prefs.getLong(key,0)) || prefs.getBoolean("login:" + origin,false)) return@withLock
                val current = repo.book(book.id)?.online ?: return@withLock
                if (!current.following || current.entries != m.entries || epoch != Sites.session()) return@withLock
                try {
                    refresh(book,false,{ directory(book,it) },WebFetch::full,true)
                    prefs.edit { putLong(key,now) }
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    if (epoch == Sites.session() && e is SiteVerificationException &&
                        Regex("登录|跳转或验证").containsMatchIn(e.message.orEmpty())) {
                        prefs.edit { putBoolean("login:" + origin,true) }
                        changed()
                    }
                }
            }
        }
    }

    private suspend fun directory(book: Book, url: String) = if (Sites.supports(url)) Sites.catalog(url)
        else SiteDetail(SiteBook(book.title,book.author,url), WebFetch.directory(url),emptyList())

    suspend fun checkUpdate(book: Book, verifyAll: Boolean = false): String = updateLock.withLock {
        refresh(book, verifyAll, { directory(book,it) }, WebFetch::full).also {
            checkPrefs?.edit {
                putLong("checked:" + book.id, System.currentTimeMillis())
                remove("login:" + webOrigin(book.online!!.origin))
            }
        }
    }

    internal suspend fun refresh(book: Book, verifyAll: Boolean,
                                 detail: suspend (String) -> SiteDetail,
                                 chapter: suspend (SiteChapter) -> String, automatic: Boolean = false): String = withContext(Dispatchers.IO) {
        val old = requireNotNull(savedBook(book).online)
        require(old.origin.isNotBlank()) { "在线目录损坏，已保留本地原文" }
        val epoch = Sites.session()
        val next = detail(old.origin)
        var difference = old.compare(next)
        if (book.title != next.book.title) difference = "网站书名变化，保留原版"
        if (book.author.isNotBlank() && book.author != next.book.author) difference = "作者变化，请核对原页"
        // 默认抽查最后已保存章。用户可主动逐一比对全部已保存在线正文，中途取消不提交部分目录。
        val samples = if (automatic) emptyList() else if (verifyAll) old.saved.sortedDescending() else listOfNotNull(old.saved.maxOrNull())
        val job = coroutineContext.job
        for (sample in samples) {
            if (difference.isNotEmpty()) break
            checkActive(epoch) { job.isActive }
            val entry = old.entries[sample]
            val temp = OnlineIndex.prepare(staging, entry, chapter(entry))
            try {
                if (File(temp, "source.txt").digest() != book.source(sample).digest())
                    difference = "正文变化 · " + entry.title + "（保留原版，可打开网站对照）"
            } finally { temp.deleteRecursively() }
        }
        synchronized(BookStore) {
            val dir = folder(book.id)
            val current = OnlineIndex.read(dir)
            checkActive(epoch) { job.isActive }
            check(current.following && old.entries == current.entries) { "状态已变化，请刷新" }
            val count = next.chapters.size - current.entries.size
            val updated = if (difference.isEmpty()) current.copy(entries = next.chapters,
                added = current.added + count, conflict = "", pendingFrom = when {
                    !automatic -> -1
                    current.pendingFrom >= 0 || count == 0 -> current.pendingFrom
                    else -> current.entries.size
                }) else current.copy(conflict = difference)
            if (updated != current) {
                OnlineIndex.write(dir, updated) { checkActive(epoch) { job.isActive } }
                changed()
            }
            difference.ifEmpty { (if (count == 0) "目录已是最新" else "新增 $count 章") + if (samples.isNotEmpty()) " · 已核对 ${samples.size} 章正文" else "" }
        }
    }

    suspend fun manage(id: String, following: Boolean? = null, clear: Boolean = false): String = withContext(Dispatchers.IO) {
        synchronized(BookStore) {
            val dir = folder(id)
            val current = OnlineIndex.read(dir)
            val result = when {
                clear -> {
                    val ttsChapter = ttsMarks?.let {
                        check(com.yueye.reader.tts.ReaderTtsManager.state.value.bookId != id) { "请先停止听书" }
                        it.load(id)?.chapterIndex
                    }
                    val n = OnlineIndex.clear(requireNotNull(repo.parseBookFolder(dir)), ttsChapter)
                    "已清理 $n 章，保留离线、当前章和标注"
                }
                following != null -> {
                    if (!following) beforeDelete(id, current.origin)
                    OnlineIndex.write(dir, current.copy(following = following))
                    if (following) "已恢复追更" else "已停止，已存章节仍可读"
                }
                else -> {
                    OnlineIndex.write(dir, current.copy(added = 0))
                    "已标为已读"
                }
            }
            changed()
            result
        }
    }

    suspend fun importTxt(book: SiteBook, file: File, shelves: List<String>, session: Long,
                          appendTo: String, rawSha: String, valid: () -> Boolean): String =
        withContext(Dispatchers.IO) {
            val job = coroutineContext.job
            val guard = { checkActive(session) { job.isActive && valid() } }
            importLock.withLock {
                guard()
                space()
                if (appendTo.isBlank()) {
                    val dir = File(staging, UUID.randomUUID().toString())
                    check(dir.mkdirs()) { "无法创建临时目录" }
                    try {
                        val sha = file.digest()
                        val parsed = file.inputStream().use { BookParser.parse(it, "download.txt", book.title, dir) }
                        guard()
                        check(sha == file.digest()) { "待入架文件已变化" }
                        val id = repo.publishTxt(dir, parsed, book, shelves, sha, rawSha, guard)
                        changed()
                        return@withLock id
                    } finally { dir.deleteRecursively() }
                }
                val staged = ImportRepository(repo).stageFile(file, staging,
                    sanitizeDownloadFileName(book.title) + ".txt").copy(author = book.author)
                try {
                    val hashes = setOf(staged.sha256, rawSha).filter { it.isNotEmpty() }
                    val all = repo.books()
                    val duplicate = all.firstOrNull { it.contentSha256 in hashes || it.segments.any { seg -> seg.sha256 in hashes } }
                    guard()
                    if (duplicate != null) return@withLock duplicate.id
                    val id = repo.appendSegment(appendTo, staged, beforeCommit = guard, validateTarget = { local ->
                            check(local.title == book.title && local.author.isNotBlank() && local.author == book.author &&
                                local.format == "TXT" && continuousAfter(local.chapters.last().title, staged.snapshot.chapters.map { it.title })) {
                                "无法确认是连续的新章，请以独立版本入架"
                            }
                        }).book.id
                    changed()
                    id
                } finally { staged.cleanup() }
            }
        }

    suspend fun article(title: String, url: String, body: String, shelves: List<String>, epoch: Long): String =
        withContext(Dispatchers.IO) {
            staging.mkdirs()
            val f = File.createTempFile("article", ".txt", staging)
            try {
                f.writeText(body)
                importTxt(SiteBook(title, "", url), f, shelves, epoch, "", "") { true }
            } finally { f.delete() }
        }

    suspend fun copySaved(book: Book): String = withContext(Dispatchers.IO) {
        val b = savedBook(book)
        val m = requireNotNull(b.online)
        val epoch = Sites.session()
        staging.mkdirs()
        val f = File.createTempFile("copy", ".txt", staging)
        try {
            f.bufferedWriter().use { out ->
                var count = 0
                for (i in m.saved.sorted()) {
                    ensureActive()
                    val ch = b.chapters[i]
                    OnlineIndex.verify(b.source(i).parentFile!!)
                    out.appendLine("第" + (++count) + "篇 " + ch.title)
                    for (k in ch.blockStart until ch.blockEnd)
                        out.appendLine(BookParser.readBlock(b.source(i), b.blocks[k], true))
                }
                check(count > 0) { "暂无已存在线章节" }
            }
            importTxt(SiteBook(b.title + "（离线副本）", b.author, m.origin), f, b.shelfIds, epoch, "", "") {
                File(b.dir, "meta.json").isFile
            }
        } finally { f.delete() }
    }
}
