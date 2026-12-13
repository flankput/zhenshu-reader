package com.yueye.reader.online

import com.yueye.reader.core.*
import com.yueye.reader.data.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.*
import java.security.MessageDigest
import java.util.UUID

data class OnlineMeta(
    val origin: String,
    val entries: List<SiteChapter>,
    val local: Int = 0,
    val following: Boolean = true,
    val added: Int = 0,
    val conflict: String = "",
    val saved: Set<Int> = emptySet(),
    val offline: Set<Int> = emptySet(),
    val failed: Set<Int> = emptySet(),
    val rendered: Boolean = false,
    val reliable: Boolean = true,
    val pendingFrom: Int = -1
) {
    fun isSaved(ch: Int) = ch in 0 until local || ch in saved
    fun status(ch: Int) = when {
        ch < local -> "本地"
        ch in offline -> "已离线"
        ch in saved -> "已缓存"
        ch in failed -> "加载失败"
        else -> "未下载"
    }
    fun url(ch: Int) = entries.getOrNull(ch)?.url
    fun source(dir: File, ch: Int) = if (ch < local) null else File(dir, "web/$ch/source.txt")
    val damaged get() = origin.isBlank()
    val badge get() = (if (local == 0) "在线" else "已关联") + if (added > 0) " • $added 新章" else ""
}

internal fun File.publish(text: String, validate: () -> Unit = {}) {
    val tmp = File(parentFile, "$name.tmp")
    FileOutputStream(tmp).use { it.write(text.toByteArray()); it.fd.sync() }
    validate()
    Files.move(tmp.toPath(), toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
}

internal fun File.digest(): String {
    val d = MessageDigest.getInstance("SHA-256")
    inputStream().buffered().use {
        val buf = ByteArray(32768)
        while (true) {
            val n = it.read(buf)
            if (n < 0) break
            d.update(buf, 0, n)
        }
    }
    return d.digest().joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
}

internal fun OnlineMeta.compare(detail: SiteDetail): String {
    if (detail.book.url != origin) return "来源编号变化，保留原书"
    val next = detail.chapters
    if (next.distinctBy { it.url }.size != next.size) return "网站目录存在重复链接"
    val diffs = entries.indices.filter { entries[it] != next.getOrNull(it) }
    return diffs.take(8).joinToString("\n") { i ->
        "第 " + (i + 1) + " 项 · 原「" + entries[i].title + "」 → " +
            (next.getOrNull(i)?.let { if (it.title == entries[i].title) "网址变化" else "网站「" + it.title + "」" } ?: "网站已缺失")
    } + if (diffs.size > 8) "\n共 " + diffs.size + " 处变化" else ""
}

// 调用者持有 BookStore 锁。目录是只追加的身份表，分章目录的原子更名是正文的提交点。
internal object OnlineIndex {
    private val catalogs = object : LinkedHashMap<File, OnlineMeta>(8, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<File, OnlineMeta>) = size > 8
    }
    private val blocks = object : LinkedHashMap<File, List<Block>>(128, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<File, List<Block>>) = size > 4096
    }

    fun write(dir: File, meta: OnlineMeta, validate: () -> Unit = {}) {
        val json = JSONObject().put("origin", meta.origin).put("local", meta.local)
            .put("following", meta.following).put("added", meta.added).put("conflict", meta.conflict)
            .put("rendered",meta.rendered).put("reliable",meta.reliable).put("pendingFrom",meta.pendingFrom)
            .put("entries", JSONArray().apply {
                meta.entries.forEach { put(JSONArray().put(it.title).put(it.url)) }
            })
        File(dir, "web.json").publish(json.toString(), validate)
        catalogs.remove(dir)
    }

    fun read(dir: File): OnlineMeta = catalogs.getOrPut(dir) {
        val j = JSONObject(File(dir, "web.json").readText())
        val a = j.getJSONArray("entries")
        val entries = List(a.length()) { i ->
            val item = a.getJSONArray(i)
            SiteChapter(item.getString(0), item.getString(1))
        }
        require(entries.isNotEmpty() && j.getInt("local") in 0..entries.size)
        OnlineMeta(j.getString("origin"), entries, j.getInt("local"), j.getBoolean("following"),
            j.optInt("added"), j.optString("conflict"), rendered = j.optBoolean("rendered"),
            reliable = j.optBoolean("reliable",true), pendingFrom = j.optInt("pendingFrom",-1))
    }

    fun attach(base: Book, shelfOnly: Boolean = false): Book {
        val dir = base.dir
        if (!File(dir, "web.json").exists() && base.format != "WEB") return base
        val meta = try {
            read(dir).also { check(base.chapters.size == it.local) }
        } catch (_: Exception) {
            // 关联索引独立于旧书，不可因附加文件损坏而让本地书消失或重新参与合并。
            val reason = "在线目录损坏，原文件已保留。请勿删除或重新关联"
            return base.copy(online = OnlineMeta("", base.chapters.map { SiteChapter(it.title, "") },
                local = base.chapters.size, following = false, conflict = reason))
        }
        val chapters = base.chapters.toMutableList()
        val all = base.blocks.toMutableList()
        val saved = mutableSetOf<Int>()
        val pinned = mutableSetOf<Int>()
        val failed = mutableSetOf<Int>()
        val files = File(dir, "web").list()?.toHashSet().orEmpty()
        for (i in meta.local until meta.entries.size) {
            val start = all.size
            val part = File(dir, "web/$i")
            if ("$i" in files) {
                val list = if (shelfOnly) emptyList() else runCatching { blocks.getOrPut(part) { loadBlocks(part, i) } }.getOrNull()
                if (list != null) {
                    saved += i
                    if (File(part, "keep").exists()) pinned += i
                    list.forEach { all.add(it.copy(index = all.size)) }
                } else failed += i
            } else if ("$i.failed" in files) failed += i
            chapters += Chapter(i, meta.entries[i].title, 0L, if (all.size > start) all.last().end else 0L, start, all.size)
        }
        return base.copy(chapters = chapters, blocks = all,
            online = meta.copy(saved = saved, offline = pinned, failed = failed))
    }

    private fun loadBlocks(part: File, i: Int): List<Block> {
        val source = File(part, "source.txt")
        val index = JSONObject(File(part, "index").readText())
        val bytes = source.length()
        check(bytes == index.getLong("bytes") && source.digest() == index.getString("sha"))
        val a = index.getJSONArray("spans")
        require(a.length() > 0)
        return List(a.length()) {
            val pair = a.getJSONArray(it)
            require(pair.getLong(0) >= 0 && pair.getLong(1) > pair.getLong(0) && (pair.getLong(1) + 1) * 2 <= bytes)
            Block(it, i, pair.getLong(0), pair.getLong(1), BlockKind.PARAGRAPH)
        }
    }

    fun forget(dir: File) {
        catalogs.remove(dir)
        blocks.keys.removeAll { it.parentFile?.parentFile == dir }
    }

    fun verify(part: File) {
        val hash = JSONObject(File(part, "index").readText()).getString("sha")
        check(hash == File(part, "source.txt").digest()) { "缓存校验失败，原件已保留" }
    }

    fun prepare(parent: File, chapter: SiteChapter, text: String): File {
        val temp = File(parent, "part-" + UUID.randomUUID())
        check(temp.mkdirs()) { "无法创建暂存目录，请检查空间" }
        try {
            val lines = text.lineSequence().map { it.trim() }.filter { it.isNotBlank() }.map {
                BookParser.StructuredBlock.Paragraph(it)
            }.toList()
            require(lines.isNotEmpty()) { "未找到完整正文" }
            val parsed = BookParser.writeStructured(listOf(BookParser.StructuredChapter(chapter.title, lines)), chapter.title, temp)
            val source = File(temp, "source.txt")
            val hash = source.digest()
            File(temp, "index").publish(JSONObject().put("sha", hash).put("bytes", source.length())
                .put("spans", JSONArray().apply {
                    parsed.blocks.forEach { put(JSONArray().put(it.start).put(it.end)) }
                }).toString())
            return temp
        } catch (t: Throwable) {
            temp.deleteRecursively()
            throw t
        }
    }

    fun commit(dir: File, i: Int, temp: File, keep: Boolean, validate: () -> Unit = {}) {
        check(dir.isDirectory)
        val part = File(dir, "web/$i")
        part.parentFile!!.mkdirs()
        if (keep) File(temp, "keep").publish("1")
        validate()
        check(!part.exists() && temp.renameTo(part)) { "无法发布整章，已保留原件" }
        blocks.remove(part)
        File(dir, "web/$i.failed").delete()
    }

    fun clear(book: Book, tts: Int? = null): Int {
        val meta = requireNotNull(book.online)
        val protected = mutableSetOf(book.chapterIndex)
        tts?.let { protected.add(it) }
        val file = File(book.dir, "annotations.json")
        if (file.exists()) {
            val annotations = JSONObject(file.readText())
            for (key in listOf("bookmarks", "highlights")) {
                val a = annotations.getJSONArray(key)
                repeat(a.length()) { protected += a.getJSONObject(it).getInt("chapterIndex") }
            }
        }
        var count = 0
        for (i in meta.saved - meta.offline - protected) {
            val part = File(book.dir, "web/$i")
            if (File(part, "keep").exists()) continue
            verify(part)
            File(part.parentFile, "$i.sha").publish(File(part, "source.txt").digest())
            val trash = File(part.parentFile, "cleared-$i")
            if (part.renameTo(trash)) {
                blocks.remove(part)
                trash.deleteRecursively()
                count++
            }
        }
        return count
    }
}
