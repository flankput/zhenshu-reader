package com.yueye.reader.ui

import com.yueye.reader.data.WebSiteBookmark
import com.yueye.reader.online.SiteBook
import com.yueye.reader.online.SiteSearchPage
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import java.net.SocketTimeoutException
import java.net.UnknownHostException

@OptIn(ExperimentalCoroutinesApi::class)
class FindSearchTest {
    private val sites = listOf("a", "b", "c").map { WebSiteBookmark(it, it, "https://$it.test", enabled = true) }
    private fun book(id: String, title: String, author: String = "甲") = SiteBook(title, author, "https://$id.test/$title")

    @Test fun unifiedAndSingleShareLocksAndAppendInArrivalOrder() = runTest {
        val calls = mutableListOf<String>()
        val run = FindSearch("书", sites, backgroundScope) { site, _, page ->
            val id = site.id
            calls += "$id$page"
            if (id == "a") delay(100)
            val books = when {
                page == 2 -> listOf(book(id, "新书"), book(id, "同名"))
                id == "c" -> listOf(book(id, "同名", "乙"))
                id == "b" -> listOf(book(id, "同名"))
                else -> listOf(book(id, "另一本"))
            }
            SiteSearchPage(books, if (id != "c" && page == 1) 2 else null)
        }
        run.loadMore()
        run.loadMore()
        advanceTimeBy(101)
        assertEquals(listOf("同名", "同名", "另一本"), run.groups.map { it.first().title })
        val stale = run.pages.first()
        run.loadMore()
        run.load(stale)
        runCurrent()
        run.loadMore()
        advanceTimeBy(101)
        run.loadMore()
        runCurrent()
        assertEquals(listOf("a1", "b1", "c1", "a2", "b2"), calls)
        assertEquals(listOf("同名", "同名", "另一本", "新书"), run.groups.map { it.first().title })
        assertEquals(listOf(2, 1, 1, 2), run.groups.map { it.size })
        assertFalse(run.pages.any { it.more })
    }

    @Test fun timeoutPreservesPageAndOnlyRetriesFailedSource() = runTest {
        val calls = mutableListOf<String>()
        val run = FindSearch("书", sites.take(2), backgroundScope) { site, _, page ->
            val key = site.id + page
            calls += key
            if (key == "a2" && calls.count { it == key } == 1) throw SocketTimeoutException()
            SiteSearchPage(listOf(book(site.id, "书$page")), if (page == 1) 2 else null)
        }
        run.loadMore()
        runCurrent()
        run.loadMore()
        runCurrent()
        assertEquals(1, run.failures)
        assertFalse(run.expanded)
        assertEquals(2, run.groups.size)
        assertEquals(2, run.pages.first().next)
        run.load(run.pages.first())
        runCurrent()
        assertEquals(listOf("a1","b1","a2","b2","a2"), calls)
        assertEquals(2, run.groups.last().size)
        assertEquals(0, run.failures)
    }

    @Test fun allOfflineExpandsButEmptySuccessDoesNot() = runTest {
        var offline = true
        val run = FindSearch("空", sites, backgroundScope) { _, _, _ ->
            if (offline) throw UnknownHostException()
            SiteSearchPage(emptyList())
        }
        run.loadMore()
        runCurrent()
        assertTrue(run.expanded && run.allFailed)
        offline = false
        run.expanded = false
        run.pages.toList().forEach(run::load)
        runCurrent()
        assertFalse(run.expanded || run.allFailed || run.busy)
        assertTrue(run.groups.isEmpty())
        assertTrue(run.pages.all { it.label == "无匹配" })
    }

    @Test fun cancelledKeywordAndRevokedSiteCannotPublish() = runTest {
        fun search(q: String) = FindSearch(q, sites, backgroundScope) { site, key, _ ->
            withContext(NonCancellable) { delay(100) }
            SiteSearchPage(listOf(book(site.id, key)))
        }.also { it.loadMore() }
        val old = search("旧")
        runCurrent()
        old.cancel()
        val fresh = search("新")
        runCurrent()
        fresh.retain(sites.take(1))
        advanceTimeBy(101)
        assertTrue(old.groups.isEmpty())
        assertEquals("新", fresh.groups.single().single().title)
        fresh.retain(emptyList())
        assertTrue(fresh.groups.isEmpty() && fresh.pages.isEmpty())
        assertFalse(fresh.allFailed)
    }
}
