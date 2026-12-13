package com.yueye.reader.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AnnotationStoreTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun `bookmarks toggle deduplicate and persist atomically`() = runBlocking {
        val root = temp.newFolder("ann-books")
        val repo = AnnotationRepository { root }
        val bookId = "book-001"

        assertTrue(repo.load(bookId).bookmarks.isEmpty())

        val (afterAdd, added) = repo.toggleBookmark(bookId, 2, 5, "第三章 夜雨", "屋檐滴水声不断。", now = 1000L)
        assertTrue(added)
        assertEquals(1, afterAdd.bookmarks.size)
        assertTrue(afterAdd.hasBookmark(2, 5))

        // Reload with fresh instance
        val reloaded = AnnotationRepository { root }.load(bookId)
        assertEquals(1, reloaded.bookmarks.size)
        assertEquals("第三章 夜雨", reloaded.bookmarks[0].chapterTitle)

        // Toggling same (chapter, localBlock) removes instead of duplicating
        val (afterToggleOff, addedAgain) = repo.toggleBookmark(bookId, 2, 5, "第三章 夜雨", "屋檐滴水声不断。")
        assertFalse(addedAgain)
        assertTrue(afterToggleOff.bookmarks.isEmpty())
        assertFalse(afterToggleOff.hasBookmark(2, 5))
    }

    @Test fun `highlights support four morandi colors note editing and deletion`() = runBlocking {
        val root = temp.newFolder("hl-books")
        val repo = AnnotationRepository { root }
        val bookId = "book-002"

        assertEquals(4, HighlightColor.entries.size)
        assertEquals(HighlightColor.SAGE, HighlightColor.fromWire("sage"))
        assertEquals(HighlightColor.ROSE, HighlightColor.fromWire("ROSE"))
        assertEquals(HighlightColor.SAND, HighlightColor.fromWire("unknown"))

        repo.upsertHighlight(bookId, 0, 1, "第一章", "春风吹过江南岸。", HighlightColor.MIST, note = "", now = 100L)
        val updated = repo.upsertHighlight(bookId, 0, 1, "第一章", "春风吹过江南岸。", HighlightColor.SAGE, note = "意境极佳", now = 200L)
        assertEquals(1, updated.highlights.size)
        assertEquals(HighlightColor.SAGE, updated.highlightAt(0, 1)?.color)
        assertEquals("意境极佳", updated.highlightAt(0, 1)?.note)

        val reloaded = AnnotationRepository { root }.load(bookId)
        assertEquals(1, reloaded.highlights.size)
        assertEquals("意境极佳", reloaded.highlights[0].note)

        val cleared = repo.removeHighlight(bookId, 0, 1)
        assertTrue(cleared.highlights.isEmpty())
    }

    @Test fun `exportToMarkdown groups highlights by chapter and appends bookmarks`() = runBlocking {
        val root = temp.newFolder("md-books")
        val repo = AnnotationRepository { root }
        val bookId = "book-003"

        repo.upsertHighlight(bookId, 1, 3, "第二章 远行", "孤舟蓑笠翁，独钓寒江雪。", HighlightColor.MIST, note = "寂寥之美")
        repo.upsertHighlight(bookId, 0, 0, "第一章 初见", "山色空蒙雨亦奇。", HighlightColor.SAND, note = "")
        repo.toggleBookmark(bookId, 0, 2, "第一章 初见", "湖畔小亭留步。")

        val all = repo.load(bookId)
        val md = repo.exportToMarkdown("西湖记", "周明", all)

        assertTrue(md.contains("# 《西湖记》阅读书摘"))
        assertTrue(md.contains("作者：周明"))
        val ch1Pos = md.indexOf("## 第一章 初见")
        val ch2Pos = md.indexOf("## 第二章 远行")
        assertTrue(ch1Pos in 0 until ch2Pos)
        assertTrue(md.contains("> 孤舟蓑笠翁，独钓寒江雪。"))
        assertTrue(md.contains("- 标记：云蓝"))
        assertTrue(md.contains("- 批注：寂寥之美"))
        assertTrue(md.contains("## 书签"))
        assertTrue(md.contains("**第一章 初见**：湖畔小亭留步。"))
    }
}
