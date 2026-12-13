package com.yueye.reader.online

import com.yueye.reader.core.*
import com.yueye.reader.data.*
import com.yueye.reader.tts.*
import com.yueye.reader.ui.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class OnlineBookTest {
    @get:Rule val temp = TemporaryFolder()
    private val title = SiteBook("小河", "甲", "https://example.org/7/")
    private val refs = (1..6).map { SiteChapter("第${it}章 细雨", title.url + it) }
    private val info = SiteDetail(title, refs, emptyList())
    private fun repo() = BookRepository(temp.newFolder("books")).also(Online::testRepository)
    private suspend fun add() = Online.follow(info, "清晨\n晨雾", listOf("架"), Sites.session())
    private fun store(book: Book, index: Int, keep: Boolean = false) {
        val part = OnlineIndex.prepare(temp.root, refs[index], "第二行\n河岸$index")
        OnlineIndex.commit(book.dir, index, part, keep)
    }

    @Test fun completeUnitRestartDuplicateAndOfflineSearch() = runBlocking {
        val repo = repo()
        val id = add()
        assertEquals(id, add())
        val b = repo.books().single()
        assertEquals(listOf("架"), b.shelfIds)
        assertEquals(6, b.chapters.size)
        assertEquals("清晨", repo.text(b, b.blocks[0]))
        store(b, 2)
        val saved = Online.ensureChapter(b, 2)
        assertEquals("河岸2", repo.text(saved, saved.blocks.last()))
        assertEquals(1, BookSearchEngine.search(saved.source(), saved.chapters, saved.blocks, "河岸",
            chapterSource = saved::source).hits.size)
        assertEquals(0..0, contiguousChapters(0, 6, saved.online!!::isSaved))
        assertEquals(2..2, contiguousChapters(2, 6, saved.online::isSaved))
        val stream = BookStreamIndex.build(saved.chapters, saved.blocks, 0, 0..0, true)
        assertEquals(-1, stream.itemIndexFor(2, 0))
        val map = saved.blocks.groupBy { it.chapter }
        assertEquals(TtsAdvanceOutcome.AwaitChapter(1), advanceTtsQueue(saved.chapters, map, 0, 1, TtsSleepOption.OFF, true))
        assertEquals(TtsAdvanceOutcome.StoppedAtChapterEnd,
            advanceTtsQueue(saved.chapters, map, 0, 1, TtsSleepOption.END_OF_CHAPTER, true))
    }

    @Test fun cleanupProtectsAllAnchorsAndLocalCopy() = runBlocking {
        val repo = repo()
        val b = repo.book(add())!!
        for (i in 1..5) store(b, i, i == 3)
        val ann = AnnotationRepository()
        ann.toggleBookmark(b.id, 1, 0, "标题", "原文")
        ann.upsertHighlight(b.id, 2, 1, "标题", "原文", HighlightColor.entries.first(), "笔记")
        val before = ann.load(b.id)
        assertEquals(1, OnlineIndex.clear(repo.book(b.id)!!, 4))
        val fresh = repo.book(b.id)!!
        assertEquals(setOf(0,1,2,3,4), fresh.online!!.saved)
        assertEquals(before, ann.load(b.id))
        assertTrue(File(b.dir, "web/5.sha").exists())
        val copy = repo.book(Online.copySaved(fresh))!!
        assertNull(copy.online)
        assertEquals(5, copy.chapters.size)
        assertEquals(before, ann.load(b.id))
    }

    @Test fun interruptedStagingAndLateRequests() = runBlocking {
        val repo = repo()
        val b = repo.book(add())!!
        OnlineIndex.prepare(temp.root, refs[1], "尚未提交")
        assertFalse(repo.book(b.id)!!.online!!.isSaved(1))
        val epoch = Sites.session()
        Sites.invalidate()
        assertTrue(runCatching { Online.cache(b.id, 0, epoch) { true } }.isFailure)
        assertTrue(runCatching { Online.cache(b.id, 0, Sites.session()) { false } }.isFailure)
        Online.cache(b.id, 0, Sites.session()) { true }
        assertTrue(repo.book(b.id)!!.online!!.offline.contains(0))
        Online.manage(b.id, false)
        assertTrue(runCatching { Online.ensureChapter(b, 1) }.isFailure)
        repo.delete(b)
        assertTrue(runCatching { Online.ensureChapter(b, 1) }.isFailure)
        assertFalse(b.dir.exists())
    }

    @Test fun safeUpdatesOnlyExtendExactPrefix() {
        val m = OnlineMeta(title.url, refs)
        val extra = SiteChapter("新章", title.url + "7")
        assertEquals("", m.compare(info.copy(chapters = refs + extra)))
        for (change in listOf(refs.drop(1), refs.dropLast(1), refs.reversed(), listOf(extra) + refs,
            refs + refs[0], refs.dropLast(1) + extra, refs.dropLast(1) + refs.last().copy(title = "改名"))) {
            assertTrue(m.compare(info.copy(chapters = change)).isNotEmpty())
        }
        assertTrue(continuousAfter("第9章 雨", listOf("第10章", "第11章")))
        assertFalse(continuousAfter("第9章 雨", listOf("第11章")))
    }

    @Test fun localLinkNeverChangesOriginal() = runBlocking {
        val repo = repo()
        val raw = temp.newFile("old.txt").apply { writeText("第1章 细雨\n本地段落\n") }
        val id = Online.importTxt(title, raw, listOf("a"), Sites.session(), "", "") { true }
        assertEquals(id, Online.importTxt(title, raw, listOf("b"), Sites.session(), "", "") { true })
        val b = repo.book(id)!!
        val originalBlock = repo.text(b, b.blocks.first())
        assertEquals("第1章 细雨\n本地段落", originalBlock)
        val hash = b.source().digest()
        repo.saveProgress(id, 0, 0.2f, "本地段落", 0)
        val metaHash = File(b.dir, "meta.json").digest()
        assertTrue(b.aligns(info))
        assertFalse(b.aligns(info.copy(book = title.copy(author = "乙"))))
        assertEquals(id, Online.follow(info, "预览", emptyList(), Sites.session(), id))
        val linked = repo.book(id)!!
        assertEquals(1, linked.online!!.local)
        assertEquals(originalBlock, repo.text(linked, linked.blocks.first()))
        assertEquals(listOf("a"), linked.shelfIds)
        assertTrue(runCatching { repo.resetChaptersToDefault(id) }.isFailure)
        assertTrue(runCatching { repo.reorganizeBook(id) }.isFailure)
        assertEquals(hash, b.source().digest())
        assertEquals(metaHash, File(b.dir, "meta.json").digest())
    }

    @Test fun updatingNeverMovesAnnotationsOrProgress() = runBlocking {
        val repo = repo()
        val b = repo.book(add())!!
        store(b, 3)
        val notes = AnnotationRepository()
        notes.upsertHighlight(b.id, 3, 0, "标题", "第二行", HighlightColor.entries.first(), "保留这段话")
        repo.saveProgress(b.id, 3, .5f, "第二行", 0, charOffset = 2)
        val hashes = listOf("annotations.json","meta.json","web/3/source.txt").map { File(b.dir, it).digest() }
        val extra = SiteChapter("第7章", title.url + "7")
        Online.refresh(b, false, { info.copy(chapters = refs + extra) }, { "第二行\n河岸3" })
        val after = repo.book(b.id)!!
        assertEquals(7, after.chapters.size)
        assertEquals(1, after.online!!.added)
        Online.refresh(after, false, { info.copy(chapters = refs.reversed()) }, { error("不应重抓") })
        assertTrue(repo.book(b.id)!!.online!!.conflict.isNotEmpty())
        Online.refresh(after, true, { info.copy(chapters = refs + extra) }, { "修改后的内容" })
        assertTrue(repo.book(b.id)!!.online!!.conflict.contains("正文变化"))
        repo.saveProgress(b.id, 0, 0f, "", 0, fromSync = true)
        assertEquals(hashes, listOf("annotations.json","meta.json","web/3/source.txt").map { File(b.dir, it).digest() })
        assertEquals(3, repo.book(b.id)!!.chapterIndex)
        assertEquals(2, repo.book(b.id)!!.charOffset)
    }

    @Test fun lateUpdateAfterDeletionOrSessionChangeIsDiscarded() = runBlocking {
        val repo = repo()
        val b = repo.book(add())!!
        val old = File(b.dir, "web.json").digest()
        assertTrue(runCatching { Online.refresh(b, false, { Sites.invalidate(); info }, { "内容不同" }) }.isFailure)
        assertEquals(old, File(b.dir, "web.json").digest())
        assertTrue(runCatching { Online.refresh(b, false, { repo.delete(b); info.copy(chapters = refs.reversed()) }, { "正文" }) }.isFailure)
        assertFalse(b.dir.exists())
    }

    @Test fun legacyFilesAndBadOnlineMetadataStayReadable() = runBlocking {
        val repo = repo()
        val raw = temp.newFile("legacy.txt").apply { writeText("第1章 细雨\n原书") }
        val old = ImportRepository(repo).stageFile(raw, temp.root)
        val local = repo.createBookFromSegment(old.copy(author = title.author), customTitle = title.title)
        old.cleanup()
        val hash = local.source().digest()
        File(local.dir, "web.json").writeText("{")
        val protected = repo.book(local.id)!!
        assertFalse(protected.online!!.following)
        assertFalse(protected.online.conflict.isEmpty())
        assertEquals(hash, protected.source().digest())
        assertTrue(runCatching { repo.resetChaptersToDefault(local.id) }.isFailure)
        val second = repo.book(add())!!
        store(second, 1)
        val part = second.source(1)
        part.writeBytes(part.readBytes().also { it[2] = (it[2].toInt() xor 4).toByte() })
        assertFalse(repo.book(second.id)!!.online!!.isSaved(1))
        assertTrue(runCatching { Online.ensureChapter(second, 1) }.isFailure)
    }

    @Test fun thousandsOfChaptersDoNotCreateEmptyBodyFiles() = runBlocking {
        val repo = repo()
        val big = info.copy(chapters = List(5000) { SiteChapter("章" + it, title.url + it) })
        val id = Online.follow(big, "正文", emptyList(), Sites.session())
        val b = repo.book(id)!!
        assertEquals(5000, b.chapters.size)
        val shelf = repo.shelfBooks().single()
        assertEquals(5000, shelf.chapters.size)
        assertTrue(shelf.blocks.isEmpty())
        assertEquals(1, Online.savedBook(shelf).blocks.size)
        assertEquals(1, b.blocks.size)
        assertEquals(setOf(0), b.online!!.saved)
        assertEquals(1, File(b.dir, "web").listFiles()!!.size)
    }

    @Test fun joinedAndPrimaryTitlesRespectHistory() = runBlocking {
        val repo = repo()
        val one = temp.newFile("first.txt").apply { writeText("第1章 细雨\n原文\n") }
        val two = temp.newFile("second.txt").apply { writeText("第2章 春风\n新文\n") }
        val gap = temp.newFile("gap.txt").apply { writeText("第4章 秋风\n跳章\n") }
        val id = Online.importTxt(title, one, emptyList(), Sites.session(), "", "") { true }
        Online.importTxt(title, two, emptyList(), Sites.session(), id, "") { true }
        val b = repo.book(id)!!
        assertEquals(2, b.chapters.size)
        assertEquals(title.url, b.webOrigin)
        assertTrue(runCatching { Online.importTxt(title, gap, emptyList(), Sites.session(), id, "") { true } }.isFailure)
        assertEquals(2, repo.book(id)!!.chapters.size)
        assertTrue(runCatching { Online.importTxt(title, gap, emptyList(), Sites.session(), "", "") { false } }.isFailure)
        assertEquals(1, repo.books().size)
    }

    @Test fun intersectionAndFallback() = runBlocking {
        val b = repo().book(add())!!
        val shelves = listOf("a","b","c").map { BookShelf(it,it,0L) }
        val a = b.copy(shelfIds = listOf("a", "b"))
        val c = b.copy(shelfIds = listOf("b","c"))
        assertEquals(listOf("b"), suggestedShelves(b.title, listOf(a,c), "c", shelves))
        assertEquals(listOf("c"), suggestedShelves(b.title, listOf(a,b), "c", shelves))
        assertEquals(emptyList<String>(), suggestedShelves(b.title, emptyList(), "x", shelves))
    }

    @Test fun defaultShelfMustBeUniqueAndCorruptBackupsArePreserved() = runBlocking {
        val old = temp.newFile("bookmarks.json")
        val repo = WebSiteRepository(old)
        val backup = """[{"url":"https://example.org/","defaultShelf":"同名书单","enabled":true}]"""
        val item = repo.importFromJson(backup, availableShelves = listOf("同名书单","同名书单")).first.single()
        assertEquals("", item.defaultShelf)
        assertFalse(item.enabled)
        old.writeText("broken")
        assertTrue(runCatching { repo.add("站","example.org") }.isFailure)
        assertEquals("broken", old.readText())
    }

    @Test fun oldAndRestoredBookmarksAreNotAuthorized() = runBlocking {
        val site = WebSiteRepository(temp.newFile())
        val old = site.add("站", "https://example.org/?password=secret")
        assertFalse(old.enabled)
        site.configure(old, true, "架")
        assertTrue(site.loadAll().single().enabled)
        val json = site.exportToJson()
        assertFalse(json.contains("secret"))
        val saved = importBookmarksJson(emptyList(), json).first.single()
        assertFalse(saved.enabled)
        assertEquals("架", saved.defaultShelf)
        assertFalse(importBookmarksJson(emptyList(), """[{"url":"https://example.org","enabled":true}]""").first.single().enabled)
    }
}
