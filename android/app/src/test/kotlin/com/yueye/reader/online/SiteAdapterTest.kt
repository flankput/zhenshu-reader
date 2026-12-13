package com.yueye.reader.online

import kotlinx.coroutines.runBlocking
import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.util.Base64

class SiteAdapterTest {
    private val base = "https://www.sudugu520.com"
    private val book = SiteBook("海边", "小山", "$base/42/")
    private val ref = SiteChapter("初见", "$base/42/681.html")
    private val chapters = listOf(ref, SiteChapter("再见", "$base/42/701.html"))

    @Test fun withdrawnPermissionStopsQueuedSearchBeforeConnecting() {
        val error = assertThrows(SiteVerificationException::class.java) {
            runBlocking { Sites.searchPage(base, "海边", 1) { false } }
        }
        assertEquals("搜索授权已取消", error.message)
    }

    @Test fun staleSessionCannotPublish() {
        val old = SiteHttp(base, Sites.session())
        Sites.invalidate()
        assertThrows(SiteVerificationException::class.java) { runBlocking { old.ensureValid() } }
    }

    @Test fun originAndKeywordAreConstrained() {
        assertTrue(Sites.supports("$base/42/txt.html"))
        assertTrue(Sites.supports("$base:443/"))
        for (url in listOf("$base.example/", "$base:8443/", "https://a@www.sudugu520.com/", base.replace("https", "http"), "file:///tmp")) {
            assertFalse(Sites.supports(url))
        }
        assertEquals("$base/i/sor.aspx?key=%E6%B5%B7%26p%3D2", Sudugu.searchUrl("海&p=2", 1))
        assertFalse(sameOrigin(checkedUri(base), checkedUri("$base.example/")))
        assertFalse(sameOrigin(checkedUri(base), checkedUri("$base:8443/")))
        assertTrue(sameOrigin(checkedUri(base), checkedUri("$base:443/x")))
        assertThrows(SiteVerificationException::class.java) { checkedUri("https://a:b@example.org/x") }
    }

    @Test fun exactBookAndAuthorOnly() {
        val other = book.copy(url = "https://example.org/books")
        val unknown = book.copy(url = "$base/11/", author = "")
        val groups = Sites.group(listOf(book, book, other, unknown, unknown.copy(url = "$base/12/"),
            book.copy(url = "$base/13/", author = "大山")))
        assertEquals(listOf(2, 1, 1, 1), groups.map { it.size })
        assertEquals(listOf(book, other), groups.first())
    }

    private fun search(key: String, href: String = "/42/") = Jsoup.parse("""
        <div class=container><h2>搜索：<a>$key</a></h2>
        <div class=item><img src='https://unrelated.example/pixel'>
        <div class=itemtxt><h3><a href='$href'>海边</a></h3>
        <p><a>作者：小山</a></p><ul><li><a>再见</a></li></ul></div></div>
        <div class=page><a href='?key=$key&p=2'>下一页</a></div></div>
    """, base)

    @Test fun titleAndAuthorAndPagination() {
        for (key in listOf("海边", "小山")) {
            val result = Sudugu.results(search(key), key, 1)
            assertEquals(listOf(book.copy(latest = "再见")), result.books)
            assertEquals(2, result.next)
        }
        assertThrows(SiteVerificationException::class.java) { Sudugu.results(search("海边", "https://example.org/42/"), "海边", 1) }
        assertThrows(SiteVerificationException::class.java) { Sudugu.results(search("小山"), "海边", 1) }
    }

    private fun listing(download: Boolean, rows: String) = Jsoup.parse("""
        <div class=container><div class=item><a href='/42/#dir'></a>
        <div class=itemtxt><h1><a>海边</a></h1><p><a>作者：小山</a></p>
        <ul><li><a href='/42/701.html'>再见</a></li></ul></div></div>
        <h2 class=op><a href='/42/${if(download) "" else "681.html"}'>入口</a>
        <a href='/42/txt.html#dir'>TXT下载</a></h2>
        <div class=des>简介</div><div id=list><ul>$rows</ul></div></div>
        <div class=related><li><a href='/999/'>推荐</a></li></div>
    """, base)

    private fun paged(n: Int) = listing(false, if (n == 1) "<li><a href='/42/681.html'>初见</a></li>"
        else "<li><a href='/42/701.html'>再见</a></li>").apply {
        setBaseUri(book.url)
        body().append("<div id=pages><select id=pageSelect><option>第1页</option><option>第2页</option></select></div>")
        select("option")[n-1].attr("selected","selected")
        if (n==1) selectFirst("#pages")!!.append("<a href='p-2.html#dir'>下一页</a>")
    }

    @Test fun catalogFollowsOnlyPublishedDirectoryLinks() = runBlocking {
        val requests = mutableListOf<String>()
        val result = Sudugu.catalog(book.url) { requests.add(it); paged(requests.size) }
        assertEquals(listOf(book.url,book.url+"p-2.html"), requests)
        assertEquals(chapters,result.chapters)
    }

    @Test fun rejectSkippedRepeatedOrForeignPages() {
        for (href in listOf("p-3.html","p-1.html","/43/p-2.html","https://example.org/42/p-2.html","txt.html")) {
            assertThrows(SiteVerificationException::class.java) {
                runBlocking { Sudugu.catalog(book.url) {
                    assertEquals(book.url,it)
                    paged(1).apply { select("#pages a").attr("href",href) }
                } }
            }
        }
    }

    @Test fun rejectInconsistentPageAndIncompleteRows() {
        for (second in listOf(paged(1),paged(2).apply {select("#list a").attr("href","/42/681.html")},
            paged(2).apply { selectFirst("h1 a")!!.text("另一本书") },paged(2).apply {select("#list li").remove()})) {
            assertThrows(SiteVerificationException::class.java) {
                runBlocking { Sudugu.catalog(book.url) { if(it==book.url) paged(1) else second } }
            }
        }
    }

    @Test fun expandingCatalogPreservesOldIndexesAndExplicitFollowSetting() {
        val old=OnlineMeta(book.url,listOf(ref),rendered=true,reliable=false,following=false,saved=setOf(0))
        assertEquals(old.copy(entries=chapters,reliable=true),old.expandCatalog(book.url,chapters))
        assertSame(old,old.expandCatalog(book.url,chapters.reversed()))
        assertSame(old,old.expandCatalog(book.url,listOf(ref,ref)))
        assertSame(old,old.expandCatalog("$base/43/",chapters))
    }

    private fun volume(number: Int, first: Int, last: Int, id: Int = 42) =
        "<li><a href='/txt/?id=$id&p=$number'>海边($first-${last}章).txt</a></li>"

    @Test fun directoryAndSortedPartsFromLinks() = runBlocking {
        val rows = "<li><a href=' /42/681.html'>初见</a></li><li><a href='/42/701.html'>再见</a></li>"
        val detail = Sudugu.detail(book.url) {
            if (it == book.url) listing(false, rows)
            else listing(true, volume(2, 2, 2) + volume(1, 1, 1))
        }
        assertEquals(chapters, detail.chapters)
        assertEquals("简介", detail.book.intro)
        assertEquals(listOf(1, 2), detail.volumes.map { it.number })
        assertEquals(listOf("初见", "再见"), detail.volumes.flatMap { it.headings })
        val failed = Sudugu.detail(book.url) { if (it == book.url) listing(false, rows) else throw IOException("站点离线") }
        assertEquals("站点离线", failed.downloadIssue)
        assertEquals(chapters, failed.chapters)
        assertTrue(failed.volumes.isEmpty())
    }

    @Test fun missingOverlappingDuplicatedAndForeignVolumesAreRejected() {
        listOf(volume(1, 1, 1), volume(2, 1, 2), volume(1, 1, 2) + volume(2, 2, 2),
            volume(1, 1, 1) + volume(1, 2, 2), volume(1, 1, 2, 33)).forEach {
            assertThrows(SiteVerificationException::class.java) { Sudugu.volumes(listing(true, it), book, "42", chapters) }
        }
    }

    private fun page(n: Int, body: String, next: String = "/42/701.html", label: String = "下一章",
                     title: String = "初见", back: String = "/42/681.html") = Jsoup.parse("""
        <div class=container><div class=submenu><h1><a href='/42/'>海边</a> > $title${if(n==1) "" else "($n)"}</h1></div>
        <div class=con><p>$body</p><script>bad()</script><div class=ad>广告</div></div>
        <div class=prenext>${if(n==1) "" else "<a href='$back'>上一页</a>"}<a href='/42/#dir'>目录</a>
        <a href='$next'>$label</a></div></div><div class=related>推荐</div>
    """, base)

    @Test fun chapterJoinsOnlyConfirmedPages() = runBlocking {
        val urls = mutableListOf<String>()
        val text = Sudugu.chapter(ref) {
            urls += it
            if (it == ref.url) page(1, "第一段", "/42/681-2.html", "下一页") else page(2, "第二段")
        }
        assertEquals(listOf(ref.url, "$base/42/681-2.html"), urls)
        assertEquals("第一段\n第二段", text)
    }

    @Test fun loopWrongTitleGapCrossChapterDuplicateAndBadBacklinkRejectWholeChapter() {
        val first = page(1, "开头", "/42/681-2.html", "下一页")
        listOf(
            page(1, "开头", "/42/681.html", "下一页") to null,
            page(1, "开头", "/42/681-3.html", "下一页") to null,
            page(1, "开头", "/42/701.html", "下一页") to null,
            page(1, "开头", label = "继续") to null,
            first to page(2, "结尾", title = "另一本"),
            first to page(2, "结尾", back = "/42/999.html"),
            first to page(2, "开头"),
            first to page(2, "")
        ).forEach { (a, b) ->
            assertThrows(SiteVerificationException::class.java) {
                runBlocking { Sudugu.chapter(ref) { if (it == ref.url) a else checkNotNull(b) } }
            }
        }
    }

    @Test fun genericReaderExcludesNavigationAndRejectsUnknownSplit() {
        val body = "夜色渐深。".repeat(24)
        val html = "<h1>书摘</h1><article><nav>分类</nav><p>$body</p><aside>相关推荐</aside></article>"
        assertEquals("书摘" to body, genericArticle(Jsoup.parse(html)))
        assertThrows(SiteVerificationException::class.java) { genericArticle(Jsoup.parse("$html<a href='2'>下一页</a>")) }
    }

    @Test fun disguisedResponsesAndDigestMismatchAreRejected() {
        assertTrue(validTxtResponse("application/octet-stream", "attachment;filename=海边(1-2章).txt"))
        assertFalse(validTxtResponse("text/html", "attachment;filename=海边.txt"))
        assertFalse(validTxtResponse("application/octet-stream", "attachment;filename=海边.txt.exe"))
        val sha = ByteArray(32) { it.toByte() }
        val encoded = Base64.getEncoder().encodeToString(sha)
        verifyDigest(sha, null) { if (it == "Content-Digest") "sha-256=:$encoded:" else null }
        assertThrows(IOException::class.java) {
            verifyDigest(sha, null) { if (it == "Digest") "SHA-256=bad" else null }
        }
    }
}
