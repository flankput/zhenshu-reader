package com.yueye.reader.online

import com.yueye.reader.core.BookParser
import com.yueye.reader.data.*
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

internal data class WebRecord(val book: Book, val shelved: Boolean, val generation: Long) {
    val entry get() = book.online!!.entries[book.chapterIndex]
    val id get() = book.id
    fun reviewing(ch: WebChapter): Boolean {
        if (book.lastReadAt == 0L || ch.entry == entry) return false
        val index = book.online!!.entries.indexOf(ch.entry)
        if (index >= 0 && book.online.reliable) return index < book.chapterIndex
        val current = chapterNumber(entry.title)
        val target = chapterNumber(ch.name)
        return current == null || target == null || current >= target
    }
}

// 缓存、标注和进度按章节下标保存。只有旧下标完全有效时才原位补全。
internal fun OnlineMeta.expandCatalog(source: String, catalog: List<SiteChapter>): OnlineMeta {
    if (reliable || !rendered || origin != source || catalog.size < 2 || entries.size > catalog.size ||
        catalog.take(entries.size) != entries || catalog.distinctBy { it.url }.size != catalog.size ||
        catalog.any { webOrigin(it.url) != webOrigin(source) }) return this
    return copy(entries = catalog, reliable = true)
}

internal object WebRecords {
    private val versions = mutableMapOf<String,Long>()
    private val stage get() = File(BookStore.root.parentFile,"web-staging")
    private fun dir(id: String): File {
        require(id.matches(Regex("[a-zA-Z0-9_-]+")))
        return File(BookStore.root,id)
    }
    private fun read(repo: BookRepository, folder: File): WebRecord? {
        val book = repo.parseBookFolder(folder,true) ?: return null
        if (book.online == null || book.chapterIndex !in book.online.entries.indices) return null
        return WebRecord(book,!File(folder,"unshelved").exists(),versions[book.id] ?: 0L)
    }
    private suspend fun <T> locked(action: () -> T) = withContext(Dispatchers.IO) {
        synchronized(BookStore) { ensureActive(); action() }
    }
    suspend fun list(repo: BookRepository) = locked {
        BookStore.root.listFiles().orEmpty().filter { File(it,"history").exists() }
            .mapNotNull { read(repo,it) }.sortedByDescending { it.book.lastReadAt }
    }
    suspend fun get(repo: BookRepository, id: String) = locked { read(repo,dir(id)) }
    suspend fun find(repo: BookRepository, ch: WebChapter) = locked {
        BookStore.root.listFiles().orEmpty().filter { File(it,"web.json").exists() }.mapNotNull { folder ->
            val m = runCatching { OnlineIndex.read(folder) }.getOrNull() ?: return@mapNotNull null
            if (m.origin == ch.origin || ch.entry in m.entries ||
                (!m.reliable && webOrigin(m.origin)==webOrigin(ch.url) && ch.title!=ch.name &&
                    runCatching { JSONObject(File(folder,"meta.json").readText()).getString("title")==ch.title }.getOrDefault(false)))
                read(repo,folder) else null
        }.singleOrNull()
    }
    suspend fun delete(records: List<WebRecord>) = locked {
        for (record in records) {
            val folder = dir(record.id)
            versions[record.id] = (versions[record.id] ?: 0L) + 1
            if (File(folder,"unshelved").exists() && record.id.startsWith("web-")) {
                val trash = File(BookStore.root.parentFile,"removed-" + UUID.randomUUID())
                check(folder.renameTo(trash))
                OnlineIndex.forget(folder)
                check(trash.deleteRecursively())
            } else {
                val history = File(folder,"history")
                check(!history.exists() || history.delete())
            }
        }
        Online.notifyLibrary()
    }
    suspend fun cached(record: WebRecord, index: Int = record.book.chapterIndex) = locked {
        val m = record.book.online!!
        if (index !in m.saved) return@locked null
        val part = File(record.book.dir,"web/$index")
        runCatching {
            OnlineIndex.verify(part)
            val ref = m.entries[index]
            val raw = File(part,"source.txt").readText(Charsets.UTF_16LE).removePrefix("\uFEFF")
            val spans = JSONObject(File(part,"index").readText()).getJSONArray("spans")
            val text = List(spans.length()) { i ->
                val pair = spans.getJSONArray(i)
                raw.substring(pair.getInt(0),pair.getInt(1))
            }.joinToString("\n")
            val links = File(part,"links")
            val j = if (links.exists()) JSONObject(links.readText()) else JSONObject()
            WebChapter(record.book.title,ref.url,ref.title,text,if (m.reliable || Sites.supports(m.origin) && m.origin != ref.url) m.origin else "",
                if (m.reliable) m.url(index-1).orEmpty() else j.optString("prev"),
                if (m.reliable) m.url(index+1).orEmpty() else j.optString("next"),high=true)
        }.getOrNull()
    }

    private fun create(folder: File, ch: WebChapter, catalog: List<SiteChapter>, shelf: Boolean, privateMode: Boolean) {
        val tmp = File(stage,folder.name)
        check(tmp.mkdirs())
        try {
            val meta = JSONObject().put("title",ch.title).put("author","").put("format","WEB")
                .put("sourceName",extractDisplayHost(ch.url)).put("createdAt",System.currentTimeMillis())
                .put("parserVersion",BookParser.INDEX_VERSION).put("bytes",0)
            for (key in listOf("chapters","blocks","images","missingImages")) meta.put(key,JSONArray())
            File(tmp,"meta.json").publish(meta.toString())
            if (!shelf) File(tmp,"unshelved").publish("1")
            val reliable = catalog.size > 1 && catalog.count { it==ch.entry }==1 &&
                catalog.distinctBy { it.url }.size==catalog.size && catalog.all { webOrigin(it.url)==webOrigin(ch.url) }
            OnlineIndex.write(tmp,OnlineMeta(ch.origin, if (reliable) catalog else listOf(ch.entry),
                following=shelf && reliable && !privateMode, rendered=true,reliable=reliable))
            BookStore.root.mkdirs()
            check(tmp.renameTo(folder))
        } finally { tmp.deleteRecursively() }
    }
    private fun cache(folder: File, index: Int, ch: WebChapter, pin: Boolean) {
        val part = File(folder,"web/$index")
        val temp = OnlineIndex.prepare(stage,ch.entry,ch.body)
        try {
            val sha = File(temp,"source.txt").digest()
            val anchor = File(folder,"web/$index.sha")
            check(!anchor.exists() || anchor.readText()==sha) { "原文有变化，已保留原版" }
            if (part.exists()) {
                OnlineIndex.verify(part)
                check(File(part,"source.txt").digest()==sha) { "缓存与网页不同，已保留原版" }
                if (pin) File(part,"keep").publish("1")
            } else {
                fun safe(url: String) = if (url.isBlank()) "" else stableLink(url)
                File(temp,"links").publish(JSONObject().put("prev",safe(ch.prev)).put("next",safe(ch.next)).toString())
                OnlineIndex.commit(folder,index,temp,pin)
            }
        } finally { temp.deleteRecursively() }
    }
    suspend fun save(repo: BookRepository, old: WebRecord?, ch: WebChapter, catalog: List<SiteChapter>,
                     shelf: Boolean, privateMode: Boolean, block: Int, offset: Int, progress: Boolean,
                     pin: Boolean = false, paged: Boolean = false): WebRecord {
        require(!privateMode || shelf && !progress && !pin)
        val existing = old ?: find(repo,ch)
        val id = existing?.id ?: "web-" + UUID.randomUUID()
        val folder = dir(id)
        val ref = ch.entry
        val (index,count) = locked {
            check(existing==null || existing.generation==(versions[id] ?: 0L) && File(folder,"meta.json").exists())
            if (existing==null) create(folder,ch,catalog,shelf,privateMode)
            var m = OnlineIndex.read(folder)
            val expanded = m.expandCatalog(ch.origin, catalog)
            if (expanded !== m) {
                OnlineIndex.write(folder,expanded)
                m = expanded
            }
            val hidden = File(folder,"unshelved")
            if (ref !in m.entries) {
                check(!m.reliable && webOrigin(m.origin)==webOrigin(ch.url))
                m = m.copy(entries=m.entries+ref)
                OnlineIndex.write(folder,m)
            }
            val i = m.entries.indexOf(ref)
            if (!privateMode && ch.complete && (progress || pin) && i>=m.local) cache(folder,i,ch,pin)
            if (shelf && hidden.exists()) {
                OnlineIndex.write(folder,m.copy(following=m.reliable && !privateMode))
                check(hidden.delete())
            }
            if (progress) File(folder,"history").createNewFile()
            i to m.entries.size
        }
        if (progress) move(repo,requireNotNull(get(repo,id)),index,count,ch,block,offset,paged)
        return requireNotNull(get(repo,id)).also { if (shelf || it.shelved) Online.notifyLibrary() }
    }
    suspend fun move(repo: BookRepository, record: WebRecord, index: Int, count: Int, ch: WebChapter, block: Int, offset: Int, paged: Boolean=false) {
        val job = currentCoroutineContext().job
        val percent = (index + block.toFloat() / (ch.body.count { it=='\n' }+1)) / count
        repo.saveProgress(record.id,index,percent,"",block,if(paged) 0 else offset,charOffset=if(paged) offset else 0,beforeCommit={
            check((versions[record.id] ?: 0L)==record.generation && File(record.book.dir,"history").exists())
            job.ensureActive()
        })
    }
}
