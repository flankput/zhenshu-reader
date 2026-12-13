package com.yueye.reader.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class WebSiteStoreTest {

    @Test
    fun `normalizeBookmarkUrl adds https and rejects dangerous schemes`() {
        assertEquals("https://example.com", normalizeBookmarkUrl("  example.com  "))
        assertEquals("https://www.gutenberg.org/ebooks", normalizeBookmarkUrl("www.gutenberg.org/ebooks"))
        assertEquals("http://192.168.1.8:8080/books", normalizeBookmarkUrl("HTTP://192.168.1.8:8080/books"))
        assertEquals("https://localhost:3000/lib", normalizeBookmarkUrl("https://localhost:3000/lib"))
        assertEquals("https://localhost:8080/books", normalizeBookmarkUrl("localhost:8080/books"))
        assertEquals("https://books.example.com:8443/list", normalizeBookmarkUrl("books.example.com:8443/list"))

        // 严禁危险协议与畸形输入
        assertNull(normalizeBookmarkUrl(""))
        assertNull(normalizeBookmarkUrl("   "))
        assertNull(normalizeBookmarkUrl("javascript:alert(1)"))
        assertNull(normalizeBookmarkUrl("JAVASCRIPT:void(0)"))
        assertNull(normalizeBookmarkUrl("file:///etc/passwd"))
        assertNull(normalizeBookmarkUrl("content://com.android.providers/1"))
        assertNull(normalizeBookmarkUrl("data:text/html,<script>alert(1)</script>"))
        assertNull(normalizeBookmarkUrl("intent://scan/#Intent;end"))
        assertNull(normalizeBookmarkUrl("tel:10086"))
        assertNull(normalizeBookmarkUrl("mailto:test@example.com"))
        assertNull(normalizeBookmarkUrl("https://bad host.com"))
        assertNull(normalizeBookmarkUrl("justword"))
    }

    @Test
    fun `classifyWebNavigationUrl distinguishes webview, external scheme, and unsafe`() {
        assertEquals(WebNavigationDecision.ALLOW_IN_WEBVIEW, classifyWebNavigationUrl("https://example.com/a"))
        assertEquals(WebNavigationDecision.ALLOW_IN_WEBVIEW, classifyWebNavigationUrl("http://127.0.0.1:8080/book.txt"))

        assertEquals(WebNavigationDecision.BLOCK_EXTERNAL_SCHEME, classifyWebNavigationUrl("intent://open#Intent;scheme=app;end"))
        assertEquals(WebNavigationDecision.BLOCK_EXTERNAL_SCHEME, classifyWebNavigationUrl("market://details?id=com.example"))
        assertEquals(WebNavigationDecision.BLOCK_EXTERNAL_SCHEME, classifyWebNavigationUrl("weixin://dl/business"))
        assertEquals(WebNavigationDecision.BLOCK_EXTERNAL_SCHEME, classifyWebNavigationUrl("tbopen://m.taobao.com"))

        assertEquals(WebNavigationDecision.BLOCK_UNSAFE, classifyWebNavigationUrl("javascript:window.open('x')"))
        assertEquals(WebNavigationDecision.BLOCK_UNSAFE, classifyWebNavigationUrl("file:///sdcard/a.txt"))
        assertEquals(WebNavigationDecision.BLOCK_UNSAFE, classifyWebNavigationUrl("content://media/1"))
        assertEquals(WebNavigationDecision.BLOCK_UNSAFE, classifyWebNavigationUrl("data:text/html,hi"))
        assertEquals(WebNavigationDecision.BLOCK_UNSAFE, classifyWebNavigationUrl("blob:https://example.com/123"))
        assertEquals(WebNavigationDecision.BLOCK_UNSAFE, classifyWebNavigationUrl(""))
    }

    @Test
    fun `sortWebSiteBookmarks puts pinned descending first then sortOrder ascending`() {
        val list = listOf(
            WebSiteBookmark("a", "A", "https://a.com", sortOrder = 2, pinnedAt = 0L),
            WebSiteBookmark("b", "B", "https://b.com", sortOrder = 0, pinnedAt = 100L),
            WebSiteBookmark("c", "C", "https://c.com", sortOrder = 1, pinnedAt = 0L),
            WebSiteBookmark("d", "D", "https://d.com", sortOrder = 3, pinnedAt = 200L)
        )
        val sorted = sortWebSiteBookmarks(list)
        assertEquals(listOf("d", "b", "c", "a"), sorted.map { it.id })
    }

    @Test
    fun `export and import JSON deduplicates by normalized url and filters invalid entries`() {
        val initial = listOf(
            WebSiteBookmark("1", "古登堡", "https://www.gutenberg.org/", note = "公版书", sortOrder = 0, createdAt = 10L),
            WebSiteBookmark("2", "书库B", "https://books.example.org/list", sortOrder = 1, pinnedAt = 50L, createdAt = 20L)
        )
        val json = exportBookmarksJson(initial, exportedAt = 999L)
        assertTrue(json.contains("\"bookmarks\""))

        // 导入相同备份应新增 0 条
        val (sameList, addedZero) = importBookmarksJson(initial, json, now = 1000L)
        assertEquals(0, addedZero)
        assertEquals(2, sameList.size)

        // 混合导入：重复大小写 URL、合法新 URL、非法 javascript URL
        val incoming = """
            {
              "version": 1,
              "bookmarks": [
                {"name": "重复大小写", "url": "HTTPS://WWW.GUTENBERG.ORG"},
                {"name": "新站点", "url": "newbooks.example.net/txt", "note": "TXT"},
                {"name": "恶意协议", "url": "javascript:alert(1)"}
              ]
            }
        """.trimIndent()
        val (merged, added) = importBookmarksJson(initial, incoming, now = 2000L)
        assertEquals(1, added)
        assertEquals(3, merged.size)
        assertTrue(merged.any { it.url == "https://newbooks.example.net/txt" && it.name == "新站点" })
    }

    @Test
    fun `WebSiteRepository persists add, pin, move, update, delete and backup roundtrip`() = runBlocking {
        val dir = Files.createTempDirectory("yueye-web-sites").toFile()
        try {
            val file = File(dir, "web_bookmarks.json")
            val repo = WebSiteRepository(file)

            val s1 = repo.add("站点一", "one.example.com", "备注1", now = 100L)
            val s2 = repo.add("站点二", "two.example.com", "备注2", now = 200L)
            val s3 = repo.add("站点三", "three.example.com", "", now = 300L)
            assertEquals(listOf(s1.id, s2.id, s3.id), repo.loadAll().map { it.id })

            // 上移 s3 到 s2 之前
            repo.move(s3.id, -1, now = 400L)
            assertEquals(listOf(s1.id, s3.id, s2.id), repo.loadAll().map { it.id })

            // 置顶 s2
            repo.togglePin(s2.id, now = 500L)
            assertEquals(listOf(s2.id, s1.id, s3.id), repo.loadAll().map { it.id })

            // 编辑 s1
            repo.update(s1.id, "站点一改", "https://one-v2.example.com", "新备注", now = 600L)
            assertEquals("站点一改", repo.loadAll().first { it.id == s1.id }.name)

            // 导出后删空再导入恢复
            val backup = repo.exportToJson()
            repo.delete(s1.id)
            repo.delete(s2.id)
            repo.delete(s3.id)
            assertTrue(repo.loadAll().isEmpty())

            val (restored, added) = repo.importFromJson(backup, now = 700L)
            assertEquals(3, added)
            assertEquals(3, restored.size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `extractContentDispositionFileName decodes RFC 5987 UTF-8 and sanitizes paths`() {
        assertEquals(
            "小棠番外.txt",
            extractContentDispositionFileName("attachment; filename*=UTF-8''%E5%B0%8F%E6%A3%A0%E7%95%AA%E5%A4%96.txt")
        )
        assertEquals(
            "小棠番外.txt",
            extractContentDispositionFileName("attachment; filename=\"fallback.txt\"; filename*=utf-8''%E5%B0%8F%E6%A3%A0%E7%95%AA%E5%A4%96.txt")
        )
        assertEquals(
            "novel_01.epub",
            extractContentDispositionFileName("attachment; filename=\"novel_01.epub\"")
        )
        assertEquals("evil.txt", sanitizeDownloadFileName("../../evil.txt"))
        assertEquals("a_b_c.txt", sanitizeDownloadFileName("a:b*c.txt"))
    }

    @Test
    fun `togglePin after moving pinned items still places newly pinned site at top`() = runBlocking {
        val dir = Files.createTempDirectory("yueye-web-pin").toFile()
        try {
            val repo = WebSiteRepository(File(dir, "web_bookmarks.json"))
            val a = repo.add("A", "a.example.com", now = 100L)
            val b = repo.add("B", "b.example.com", now = 200L)
            val c = repo.add("C", "c.example.com", now = 300L)
            repo.togglePin(a.id, now = 400L)
            repo.togglePin(b.id, now = 500L)
            // 将置顶组内的 A 上移到 B 之前（会推高 pinnedAt）
            repo.move(a.id, -1, now = 500L)
            assertEquals(listOf(a.id, b.id, c.id), repo.loadAll().map { it.id })
            // 紧接着在相近时间戳置顶 C，C 必须跃居置顶组首位
            repo.togglePin(c.id, now = 500L)
            assertEquals(listOf(c.id, a.id, b.id), repo.loadAll().map { it.id })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `importBookmarksJson handles empty array, default port dedupe, and rejects malformed JSON`() {
        val initial = listOf(
            WebSiteBookmark("1", "示例", "https://example.com:443/books/", sortOrder = 0, createdAt = 10L)
        )
        val (sameAfterEmpty, addedEmpty) = importBookmarksJson(initial, "[]", now = 100L)
        assertEquals(0, addedEmpty)
        assertEquals(1, sameAfterEmpty.size)

        val (sameAfterPortDedupe, addedPort) = importBookmarksJson(
            initial,
            """[{"name":"重复端口","url":"https://EXAMPLE.COM/books"}]""",
            now = 200L
        )
        assertEquals(0, addedPort)
        assertEquals(1, sameAfterPortDedupe.size)

        var threw = false
        try {
            importBookmarksJson(initial, "{not-valid-json")
        } catch (_: IllegalArgumentException) {
            threw = true
        }
        assertTrue(threw)
    }
}
