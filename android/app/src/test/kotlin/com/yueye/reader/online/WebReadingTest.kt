package com.yueye.reader.online

import com.yueye.reader.data.*
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.jsoup.Jsoup
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import java.io.File

class WebReadingTest {
    @get:Rule val temp=TemporaryFolder()
    private lateinit var repo: BookRepository
    private val base="https://a.test"
    private val entries=(1..130).map {SiteChapter("第"+it+"章","$base/b/$it")}
    private fun chapter(n: Int) = WebChapter("书名","$base/b/$n","第"+n+"章","旅途".repeat(100)+"\n下一段\n下一段","$base/toc")
    @Before fun init() {
        repo=BookRepository(temp.newFolder("books"))
        Online.testRepository(repo)
    }
    @Test fun siteIsolationAndSecrets() {
        assertEquals("$base/1?id=2",stableLink("$base/1?id=2&token=hidden#test"))
        assertThrows(Exception::class.java) {stableLink("javascript:alert(0)")}
        assertThrows(Exception::class.java) {stableLink("https://u:p@a.test/")}
        val raw=JSONObject().put("heading","第3章").put("url",base).put("text","a".repeat(200))
            .put("next","https://b.test/b").put("body","#chapter").put("layout","body|h1|article")
        val result=WebChapter.rendered(raw,base)
        assertEquals("",result.next)
        assertFalse(result.rule().has("text"))
        assertThrows(Exception::class.java) {WebChapter.rendered(raw,"https://b.test")}
    }
    @Test fun paginationKeepsIntentionalRepeats() {
        val ch=chapter(3).copy(page="$base/p2")
        val part=WebChapter("","$base/p2",ch.name,"第二段\n第二段")
        assertFalse(ch.complete)
        val combined=ch.append(part)
        assertTrue(combined.complete)
        assertTrue(combined.body.endsWith("第二段\n第二段"))
        assertThrows(Exception::class.java) {combined.append(part)}
        assertThrows(Exception::class.java) {ch.append(part.copy(name="第4章"))}
        assertThrows(Exception::class.java) {ch.append(part.copy(body=ch.body))}
    }
    @Test fun extractStaticAndRejectPaid() {
        fun parse(s: String) = WebFetch.parse(Jsoup.parse("<h1>第3章</h1><article><p>$s</p><nav>广告</nav></article><a href='/4'>下一章</a>",base))
        val ch=parse("正文".repeat(90))
        assertEquals("$base/4",ch.next)
        assertFalse(ch.body.contains("广告"))
        assertThrows(Exception::class.java) {parse("订阅后阅读".repeat(90))}
    }
    @Test fun refusesCatalogGaps() {
        fun toc(n: Int)=WebFetch.catalog(Jsoup.parse("<a href='/1'>第1章</a><a href='/2'>第"+n+"章</a>",base))
        assertEquals(2,toc(2).size)
        assertThrows(Exception::class.java) {toc(3)}
    }
    @Test fun recordOnlyAndReview() = runBlocking {
        val r=WebRecords.save(repo,null,chapter(120),entries,false,false,1,9,true)
        assertTrue(repo.shelfBooks().isEmpty())
        assertTrue(r.reviewing(chapter(30)))
        assertFalse(r.reviewing(chapter(121)))
        assertEquals(chapter(120).body,WebRecords.cached(r)!!.body)
        assertEquals(9,WebRecords.list(repo).single().book.offset)
        val second=WebRecords.save(repo,r,chapter(30),entries,false,false,0,0,true)
        assertEquals(29,second.book.chapterIndex)
    }
    @Test fun mixedDeletePreservesShelfAndStopsOldWork() = runBlocking {
        val old=WebRecords.save(repo,null,chapter(128),entries,false,false,1,9,true)
        val r=WebRecords.save(repo,old,chapter(128),entries,true,false,1,9,true,true)
        assertTrue(r.book.online!!.following)
        val other=WebRecords.save(repo,null,chapter(1).copy(url="https://b.test/1",toc=""),emptyList(),false,false,0,0,true)
        assertNotEquals(other.id,r.id)
        AnnotationRepository().toggleBookmark(r.id,127,1,"第128章","测试")
        WebRecords.delete(listOf(old,other))
        assertTrue(WebRecords.list(repo).isEmpty())
        assertFalse(other.book.dir.exists())
        assertTrue(runCatching { WebRecords.save(repo,old,chapter(128),entries,false,false,0,0,true) }.isFailure)
        assertEquals(127,repo.shelfBooks().single().chapterIndex)
        assertTrue(127 in repo.book(r.id)!!.online!!.offline)
        assertEquals(1,AnnotationRepository().load(r.id).bookmarks.size)
    }
    @Test fun incognitoNewShelfHasNoCacheOrProgress() = runBlocking {
        val r=WebRecords.save(repo,null,chapter(20),entries,true,true,5,0,false)
        assertFalse(r.book.online!!.following)
        assertEquals(0L,r.book.lastReadAt)
        assertTrue(WebRecords.list(repo).isEmpty())
        assertFalse(File(r.book.dir,"web").exists())
    }
    @Test fun incognitoAnnotationDoesNotAdvance() = runBlocking {
        val old=WebRecords.save(repo,null,chapter(10),entries,true,false,1,2,true)
        val r=WebRecords.save(repo,old,chapter(20),entries,true,true,0,0,false)
        val ann=AnnotationRepository()
        ann.upsertHighlight(r.id,19,0,chapter(20).name,"摘录",HighlightColor.SAND,"笔记")
        assertEquals(19,ann.load(r.id).highlights.single().chapterIndex)
        assertEquals(9,r.book.chapterIndex)
        assertEquals(setOf(9),r.book.online!!.saved)
        assertTrue(r.book.online.following)
    }
    @Test fun directoryOnlyDoesNotReadBodyOrDoubleCount() = runBlocking {
        val r=WebRecords.save(repo,null,chapter(10),entries,true,false,1,2,true)
        val detail=SiteDetail(SiteBook("书名","","$base/toc"),entries+SiteChapter("第131章","$base/131"),emptyList())
        repeat(2) { Online.refresh(r.book,false,{detail},{error("不应获取正文")},true) }
        val m=repo.book(r.id)!!.online!!
        assertEquals(1,m.added)
        assertEquals(130,m.pendingFrom)
        assertEquals(setOf(9),m.saved)
        assertFalse(Online.due(21600000,1))
        assertTrue(Online.due(21600001,1))
    }
    @Test fun dynamicFixedUrlAndNoReliableCatalog() = runBlocking {
        val r=WebRecords.save(repo,null,chapter(3).copy(toc=""),emptyList(),true,false,0,0,true)
        val next=WebRecords.save(repo,r,chapter(4).copy(toc="",url=chapter(3).url),emptyList(),false,false,0,0,true)
        assertFalse(next.book.online!!.following)
        assertEquals(1,next.book.chapterIndex)
        assertEquals("第4章",WebRecords.cached(next)!!.name)
    }
    @Test fun fixedAddressRetains128DistinctChaptersAfterColdRead() = runBlocking {
        var current: WebRecord? = null
        fun part(n:Int)=chapter(n).copy(url="$base/same",toc="",body="正文$n\n"+"风".repeat(100))
        for(n in 1..128) current=WebRecords.save(repo,current,part(n),emptyList(),false,false,0,0,true)
        val record=requireNotNull(current)
        OnlineIndex.forget(record.book.dir)
        val recovered=WebRecords.get(repo,record.id)!!
        assertEquals(127,recovered.book.chapterIndex)
        assertEquals(128,recovered.book.online!!.saved.size)
        for(n in 1..128) assertEquals(part(n).body,WebRecords.cached(recovered,n-1)!!.body)
        assertTrue(recovered.reviewing(part(1)))
    }
    @Test fun failedAnnotationWriteKeepsOriginalAndAllowsRetry() = runBlocking {
        val r=WebRecords.save(repo,null,chapter(3),entries,true,true,0,0,false)
        val ann=AnnotationRepository()
        ann.toggleBookmark(r.id,2,0,"第三章","摘录")
        val file=File(r.book.dir,"annotations.json")
        val before=file.readBytes()
        val obstacle=File(r.book.dir,"annotations.json.tmp")
        assertTrue(obstacle.mkdir())
        assertTrue(runCatching { ann.toggleBookmark(r.id,3,0,"第四章","摘录") }.isFailure)
        assertArrayEquals(before,file.readBytes())
        assertTrue(obstacle.delete())
        ann.toggleBookmark(r.id,3,0,"第四章","摘录")
        assertEquals(2,ann.load(r.id).bookmarks.size)
        assertFalse(File(r.book.dir,"web").exists())
        assertTrue(WebRecords.list(repo).isEmpty())
    }
    @Test fun sessionChangeDuringDirectoryFetchCancelsCommit() = runBlocking {
        val r=WebRecords.save(repo,null,chapter(1),entries,true,false,0,0,true)
        val before=File(r.book.dir,"web.json").readBytes()
        val detail=SiteDetail(SiteBook("书名","","$base/toc"),entries+chapter(131).entry,emptyList())
        val result=runCatching { Online.refresh(r.book,false,{ Sites.invalidate();detail },{error("正文")},true) }
        assertTrue(result.exceptionOrNull() is SiteVerificationException)
        assertArrayEquals(before,File(r.book.dir,"web.json").readBytes())
    }
    @Test fun lostConnectionAndReorderPreserveAnchors() = runBlocking {
        val r=WebRecords.save(repo,null,chapter(3),entries,true,false,1,3,true,true)
        val ann=AnnotationRepository()
        ann.toggleBookmark(r.id,2,1,"第三章","摘录")
        assertTrue(runCatching { Online.refresh(r.book,false,{throw java.io.IOException("断网")},{error("正文")},true) }.isFailure)
        val detail=SiteDetail(SiteBook("书名","","$base/toc"),entries.reversed(),emptyList())
        Online.refresh(r.book,false,{detail},{error("正文")},true)
        val fresh=repo.book(r.id)!!
        assertEquals(entries,fresh.online!!.entries)
        assertTrue(fresh.online.conflict.isNotBlank())
        assertEquals(2,fresh.chapterIndex)
        assertEquals(2,ann.load(r.id).bookmarks.single().chapterIndex)
        assertEquals(setOf(2),fresh.online.offline)
    }
    @Test fun shelfDefaultsForBothManualAndAnnotationPaths() = runBlocking {
        for(privateMode in listOf(true,false)) for(mark in listOf(true,false)) {
            val site="https://s${if(privateMode) 1 else 0}${if(mark) 1 else 0}.test"
            val ch=chapter(1).copy(url="$site/b/1",toc="$site/toc")
            val list=entries.map {it.copy(url=it.url.replace(base,site))}
            val r=WebRecords.save(repo,null,ch,list,true,privateMode,0,0,!privateMode)
            if(mark) AnnotationRepository().toggleBookmark(r.id,0,0,ch.name,"正文")
            OnlineIndex.forget(r.book.dir)
            val saved=repo.book(r.id)!!
            assertEquals(!privateMode,saved.online!!.following)
            assertEquals(!privateMode,saved.online.saved.isNotEmpty())
            assertEquals(mark,AnnotationRepository().load(r.id).bookmarks.isNotEmpty())
        }
    }
    @Test fun numberedNavigationUsesOnlySameBookLinks() {
        val doc=Jsoup.parse("""<h1 id="firstHeading">西遊記/第002回</h1>
            <a href="/wiki/西遊記/第001回">第一回</a><a href="/wiki/西遊記/第003回">第三回</a>
            <a href="/wiki/别书/第003回">第三回</a><article><p>"""+"正文".repeat(80)+"</p></article>",
            "https://zh.wikisource.org/wiki/西遊記/第002回")
        val parsed=WebFetch.parse(doc)
        assertEquals(1,chapterNumber(java.net.URI(parsed.prev).path))
        assertEquals(3,chapterNumber(java.net.URI(parsed.next).path))
    }
    @Test fun sameUrlChapterKeepsItsOwnCache() = runBlocking {
        val first=chapter(3).copy(toc="")
        val r=WebRecords.save(repo,null,first,emptyList(),false,false,0,0,true)
        val next=chapter(4).copy(toc="",url=first.url,body="后续".repeat(60))
        val saved=WebRecords.save(repo,r,next,emptyList(),true,false,0,0,true)
        assertEquals(first.body,WebRecords.cached(saved,0)!!.body)
        assertEquals(next.body,WebRecords.cached(saved,1)!!.body)
    }
    @Test fun detailPromotesIncompletePrefixWithoutDuplicateBook() = runBlocking {
        val first=WebRecords.save(repo,null,chapter(1),emptyList(),false,false,0,0,true)
        val second=WebRecords.save(repo,first,chapter(2),emptyList(),false,false,1,3,true)
        val info=SiteDetail(SiteBook("书名","作者","$base/toc"),entries,emptyList())
        assertEquals(second.id,Online.follow(info,"预览内容",emptyList(),Sites.session()))
        val saved=repo.shelfBooks().single()
        assertTrue(saved.online!!.reliable)
        assertEquals(entries,saved.online.entries)
        assertEquals(1,saved.chapterIndex)
        assertEquals(3,WebRecords.list(repo).single().book.offset)
    }
    @Test fun suduguKeepsPunctuationAndOnlyRemovesActualPageSuffix() {
        val title="第23章 甲-乙/丙(2)"
        for (p in listOf("", "-2")) {
            val name=title+if(p.isBlank()) "" else "(2)"
            val doc=Jsoup.parse("<div class=submenu><h1><a>测试</a> &gt; $name</h1></div><article>"+"正文".repeat(60)+"</article>",
                "https://www.sudugu520.com/42/701$p.html")
            assertEquals(title,WebFetch.parse(doc).name)
        }
    }
    @Test fun detailFollowsExistingHistoryWithoutLosingProgress() = runBlocking {
        val old=WebRecords.save(repo,null,chapter(128),entries,false,false,1,7,true)
        val info=SiteDetail(SiteBook("书名","作者","$base/toc"),entries,emptyList())
        assertEquals(old.id,Online.follow(info,"预览内容",emptyList(),Sites.session()))
        assertEquals(127,repo.shelfBooks().single().chapterIndex)
        assertEquals(7,WebRecords.list(repo).single().book.offset)
    }
    @Test fun incompletePageNeverPinned() = runBlocking {
        val r=WebRecords.save(repo,null,chapter(1).copy(page="$base/page2"),entries,true,false,0,0,false,true)
        assertTrue(r.book.online!!.saved.isEmpty())
        assertTrue(r.book.online.offline.isEmpty())
    }
    @Test fun cleanupProtectsOfflineChapters() = runBlocking {
        val old=WebRecords.save(repo,null,chapter(1),entries,true,false,0,0,true,true)
        val next=WebRecords.save(repo,old,chapter(2),entries,false,false,0,0,true)
        val last=WebRecords.save(repo,next,chapter(3),entries,false,false,0,0,true)
        Online.manage(old.id,clear=true)
        assertEquals(setOf(0,2),repo.book(last.id)!!.online!!.saved)
    }
}
