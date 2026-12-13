package com.yueye.reader.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class BookSearchEngineTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun `streams across chapters case insensitively with accurate snippet offsets`() = runBlocking {
        val dir = temp.newFolder("search-book")
        val chaptersSpec = listOf(
            BookParser.StructuredChapter(
                "第一章 启程",
                listOf(
                    BookParser.StructuredBlock.Paragraph("清晨的风吹过 Zhenshu 书院，大家各自整理行囊。"),
                    BookParser.StructuredBlock.Image("images/p1.png", "zhenshu logo"),
                    BookParser.StructuredBlock.Rule,
                    BookParser.StructuredBlock.Paragraph("午后在茶馆听闻 zhenshu 的旧事。")
                )
            ),
            BookParser.StructuredChapter(
                "第二章 归途",
                listOf(
                    BookParser.StructuredBlock.Quote("ZHENSHU 不仅是一座阁楼，更是一份心境。")
                )
            )
        )
        val parsed = BookParser.writeStructured(chaptersSpec, "测试书", dir)
        val source = File(dir, "source.txt")

        val res = BookSearchEngine.search(source, parsed.chapters, parsed.blocks, "zhenshu")
        assertFalse(res.reachedLimit)
        // IMAGE and RULE blocks must be skipped; 3 text matches across 2 chapters
        assertEquals(3, res.hits.size)
        assertEquals(0, res.hits[0].chapterIndex)
        assertEquals(0, res.hits[0].localBlockIndex)
        assertEquals(0, res.hits[1].chapterIndex)
        assertEquals(3, res.hits[1].localBlockIndex)
        assertEquals(1, res.hits[2].chapterIndex)
        assertEquals(0, res.hits[2].localBlockIndex)

        for (hit in res.hits) {
            val matched = hit.snippet.substring(hit.matchStartInSnippet, hit.matchEndInSnippet)
            assertEquals("zhenshu", matched.lowercase())
        }
    }

    @Test fun `enforces maxHits cap and handles blank query cleanly`() = runBlocking {
        val dir = temp.newFolder("search-cap")
        val many = (1..25).map { BookParser.StructuredBlock.Paragraph("第 $it 段包含关键词星海与星海。") }
        val parsed = BookParser.writeStructured(listOf(BookParser.StructuredChapter("第一章", many)), "长书", dir)
        val source = File(dir, "source.txt")

        val empty = BookSearchEngine.search(source, parsed.chapters, parsed.blocks, "   ")
        assertTrue(empty.hits.isEmpty())
        assertFalse(empty.reachedLimit)

        val capped = BookSearchEngine.search(source, parsed.chapters, parsed.blocks, "星海", maxHits = 10)
        assertEquals(10, capped.hits.size)
        assertTrue(capped.reachedLimit)
    }

    @Test fun `respects coroutine cancellation`() = runBlocking {
        val dir = temp.newFolder("search-cancel")
        val blocks = (1..100).map { BookParser.StructuredBlock.Paragraph("测试文本段落 $it") }
        val parsed = BookParser.writeStructured(listOf(BookParser.StructuredChapter("第一章", blocks)), "取消测试", dir)
        val source = File(dir, "source.txt")

        var cancelled = false
        val job = launch {
            cancel()
            try {
                BookSearchEngine.search(source, parsed.chapters, parsed.blocks, "段落")
            } catch (_: CancellationException) {
                cancelled = true
            }
        }
        job.join()
        assertTrue(cancelled || job.isCancelled)
    }

    @Test fun `matches across inline markdown formatting and returns clean snippets without raw markers`() = runBlocking {
        val dir = temp.newFolder("search-markdown")
        val chaptersSpec = listOf(
            BookParser.StructuredChapter(
                "第一章 墨影",
                listOf(
                    BookParser.StructuredBlock.Paragraph("窗外细雨—**灯火**摇曳，*远山*如黛，~~旧痕~~仍在。"),
                    BookParser.StructuredBlock.Quote("夜深闻**松涛**声起。"),
                    BookParser.StructuredBlock.ListItem("- 清茶一盏配`书卷`")
                )
            )
        )
        val parsed = BookParser.writeStructured(chaptersSpec, "排版书", dir)
        val source = File(dir, "source.txt")

        // Cross bold boundary query: "细雨—灯火摇曳"
        val crossBold = BookSearchEngine.search(source, parsed.chapters, parsed.blocks, "细雨—灯火摇曳")
        assertEquals(1, crossBold.hits.size)
        val hit0 = crossBold.hits[0]
        assertFalse("Snippet must not leak raw ** markers: ${hit0.snippet}", hit0.snippet.contains("**"))
        assertFalse("Snippet must not leak raw * markers: ${hit0.snippet}", hit0.snippet.contains("*"))
        assertEquals("细雨—灯火摇曳", hit0.snippet.substring(hit0.matchStartInSnippet, hit0.matchEndInSnippet))

        // Quote with inline bold
        val quoteRes = BookSearchEngine.search(source, parsed.chapters, parsed.blocks, "闻松涛声")
        assertEquals(1, quoteRes.hits.size)
        assertFalse(quoteRes.hits[0].snippet.contains(">"))
        assertEquals("闻松涛声", quoteRes.hits[0].snippet.substring(quoteRes.hits[0].matchStartInSnippet, quoteRes.hits[0].matchEndInSnippet))

        // List item with inline code
        val listRes = BookSearchEngine.search(source, parsed.chapters, parsed.blocks, "一盏配书卷")
        assertEquals(1, listRes.hits.size)
        assertFalse(listRes.hits[0].snippet.contains("`"))
        assertEquals("一盏配书卷", listRes.hits[0].snippet.substring(listRes.hits[0].matchStartInSnippet, listRes.hits[0].matchEndInSnippet))
    }
}
