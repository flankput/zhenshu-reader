package com.yueye.reader.online

import com.yueye.reader.data.*
import kotlinx.coroutines.runBlocking
import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** 仅在请求 siteReplay 的隔离构建中运行，不把网站原文打包进应用或版本库。 */
class SiteReplayTest {
    @get:Rule val tmp = TemporaryFolder()
    private val dir = File(requireNotNull(System.getenv("ZHENSHU_SITE_SAMPLE")))
    private val root = "https://www.sudugu520.com"
    private fun page(name: String, url: String) = Jsoup.parse(File(dir, name), "UTF-8", url)

    @Test fun publicSearchToLibrary() = runBlocking {
        val repo = BookRepository(tmp.newFolder("books"))
        Online.testRepository(repo)
        fun search(q: String) = Sudugu.results(page(q, Sudugu.searchUrl(q, 1)), q, 1).books
        val book = search("神宠供应商").single()
        assertTrue(search(book.author).any { it.url == book.url })
        val info = Sudugu.detail(book.url) { page(if (it.endsWith("txt.html")) "txt" else "book", it) }
        val large = Sudugu.detail("$root/773/") { page(if (it.endsWith("txt.html")) "largeTxt" else "large", it) }
        assertTrue(large.volumes.size > 1)
        val part = info.volumes.single()
        val txt = File(dir,"down")
        Sudugu.verifyVolume(part, txt)
        assertEquals("098c2be2d60c718983ef1d0690a4ab1a44b507c40e55a078188b2063376f83fe", txt.digest())
        val f = tmp.newFile("source.txt")
        f.bufferedWriter().use { Sites.normalize(txt, book, part, it) }
        val id = Online.importTxt(book, f, emptyList(), Sites.session(), "", txt.digest()) { true }
        val saved = repo.book(id)!!
        assertEquals(info.chapters.size, saved.chapters.size)
        assertTrue(saved.aligns(info))
        assertTrue(repo.text(saved, saved.blocks.first()).isNotBlank())
        val pages = listOf("one","two","three","four").iterator()
        val body = Sudugu.chapter(info.chapters.last()) { page(pages.next(), it) }
        assertFalse(pages.hasNext())
        assertEquals(99, body.lines().size)
        val chapter = saved.chapters.last()
        val stored = saved.blocks.subList(chapter.blockStart,chapter.blockEnd).map { repo.text(saved,it) }.joinToString("")
        fun compact(s: String) = s.filterNot { it.isWhitespace() }
        assertTrue(compact(stored).contains(compact(body)))
        var n = 0
        val first = Sudugu.chapter(info.chapters.first()) { page("first" + (++n), it) }
        assertEquals(4, n)
        val onlineId = Online.follow(info, first, emptyList(), Sites.session())
        val b = repo.book(onlineId)!!
        OnlineIndex.commit(b.dir, chapter.index, OnlineIndex.prepare(tmp.root, info.chapters.last(), body), false)
        val fresh = Online.ensureChapter(b,chapter.index)
        val last = fresh.chapters.last()
        val actual = fresh.blocks.subList(last.blockStart,last.blockEnd).map { repo.text(fresh,it) }.joinToString("\n")
        assertEquals(body, actual)
        val next = Sudugu.detail(book.url) { page(if (it.endsWith("txt.html")) "newTxt" else "newBook", it) }
        assertEquals(268, next.chapters.size)
        val lastVolume = next.volumes.single()
        val latest = File(dir, "live.txt")
        Sudugu.verifyVolume(lastVolume, latest)
        Sites.normalize(latest, next.book, lastVolume)
        repo.saveProgress(onlineId, 263, .98f, "锚点", 31)
        Online.refresh(fresh, true, { next }, { if (it == info.chapters.first()) first else body })
        val updated = repo.book(onlineId)!!
        assertEquals(268, updated.chapters.size)
        assertEquals(4, updated.online!!.added)
        assertEquals(263, updated.chapterIndex)
        assertEquals(31, updated.scroll)
        assertEquals("锚点", updated.anchor)
        assertEquals(body, updated.blocks.filter { it.chapter == 263 }.map { repo.text(updated,it) }.joinToString("\n"))
        println("TXT chapters=${saved.chapters.size}, blocks=${saved.blocks.size}, online paragraphs=${body.lines().size}, large=${large.chapters.size}/${large.volumes.size}")
    }
}
