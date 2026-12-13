package com.yueye.reader.data

import com.yueye.reader.core.BookParser
import com.yueye.reader.core.MatchConfidence
import com.yueye.reader.core.SeriesBookCandidate
import com.yueye.reader.core.SeriesTitleParser
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class BookStoreTest {

    @Test
    fun `setCustomCoverFromBookImage sets custom cover from book illustration`() = runBlocking {
        val root = Files.createTempDirectory("yueye-cover-from-img").toFile()
        try {
            val repo = BookRepository(root)
            val staging = File(root, "_stage").apply { mkdirs() }
            val imgDir = File(staging, "images").apply { mkdirs() }
            // Minimal valid PNG header + bytes
            val pngBytes = byteArrayOf(
                0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
                0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52
            )
            File(imgDir, "illus1.png").writeBytes(pngBytes)

            val chapters = listOf(
                BookParser.StructuredChapter(
                    title = "第1章 插画",
                    blocks = listOf(
                        BookParser.StructuredBlock.Paragraph("正文第一段。"),
                        BookParser.StructuredBlock.Image("images/illus1.png", "插图1")
                    )
                )
            )
            val parsed = BookParser.writeStructured(chapters, "画册", staging)
            val book = repo.commit(staging, parsed, "画册", "MARKDOWN", "album.md")
            assertTrue("images/illus1.png" in book.images)

            val updated = repo.setCustomCoverFromBookImage(
                bookId = book.id,
                imageRelPath = "images/illus1.png",
                now = 123456L,
                coverEncoder = { null },
                sdkInt = 0
            )
            assertEquals(BookRepository.CUSTOM_COVER_FILE, updated.customCover)
            assertTrue(File(updated.dir, BookRepository.CUSTOM_COVER_FILE).isFile)
            assertNotNull(updated.displayCover)

            // 验证 SVG 书内插图设为自定义封面与恢复默认
            File(updated.dir, "images/vector.svg").writeText("<svg xmlns='http://www.w3.org/2000/svg' width='10' height='15'></svg>")
            val svgCoverBook = repo.setCustomCoverFromBookImage(
                bookId = book.id,
                imageRelPath = "images/vector.svg",
                now = 123457L,
                coverEncoder = { null },
                sdkInt = 0
            )
            assertEquals(BookRepository.CUSTOM_COVER_SVG_FILE, svgCoverBook.customCover)
            assertTrue(File(svgCoverBook.dir, BookRepository.CUSTOM_COVER_SVG_FILE).isFile)
            val cleared = repo.clearCustomCover(book.id)
            assertEquals(null, cleared.customCover)
            assertTrue(!File(cleared.dir, BookRepository.CUSTOM_COVER_SVG_FILE).exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `batch merge multiple books consolidates chapters in natural numeric order and retains sources`() = runBlocking {
        val root = Files.createTempDirectory("yueye-batch-merge").toFile()
        val stagingParent = Files.createTempDirectory("yueye-batch-stage").toFile()
        try {
            val repo = BookRepository(root)
            val importer = ImportRepository(repo)

            fun createRawBook(fileName: String, body: String): Book = runBlocking {
                val src = File(stagingParent, fileName).apply { writeText(body) }
                val staged = importer.stageFile(src, stagingParent, displayName = fileName)
                try {
                    repo.createBookFromSegment(staged)
                } finally {
                    staged.cleanup()
                }
            }

            // 模拟三本分散导入的无「第x章」文件（小棠1、小棠3、小棠2）
            val b1 = createRawBook("小棠1.txt", "小棠第一篇故事正文内容。")
            val b3 = createRawBook("小棠3.txt", "小棠第三篇故事正文内容。")
            val b2 = createRawBook("小棠2.txt", "小棠第二篇故事正文内容。")

            // 校验首本紧贴数字建书命名策略：标题保留《小棠1》，seriesKey 归一化为 "小棠"
            assertEquals("小棠1", b1.title)
            assertEquals(SeriesTitleParser.seriesKeyFromNormalized("小棠"), b1.seriesKey)

            val merged = repo.mergeBooks(listOf(b3.id, b2.id), b1.id)
            assertEquals(merged.segments, repo.mergeBooks(b2.id, b1.id).segments)

            assertEquals("小棠1", merged.title)
            assertEquals(listOf("小棠1", "小棠2", "小棠3"), merged.chapters.map { it.title })
            assertEquals(setOf(b1.id, b2.id, b3.id), repo.books().map { it.id }.toSet())
        } finally {
            root.deleteRecursively()
            stagingParent.deleteRecursively()
        }
    }

    @Test
    fun `auto series merge appends 小棠3 and 小棠2 into existing 小棠1 in natural order`() = runBlocking {
        val root = Files.createTempDirectory("yueye-xt-auto").toFile()
        val stagingParent = Files.createTempDirectory("yueye-xt-stage").toFile()
        try {
            val repo = BookRepository(root)
            val importer = ImportRepository(repo)

            val f1 = File(stagingParent, "小棠1.txt").apply { writeText("第一篇正文内容。") }
            val s1 = importer.stageFile(f1, stagingParent, "小棠1.txt")
            val book1 = try { repo.createBookFromSegment(s1) } finally { s1.cleanup() }
            assertEquals("小棠1", book1.title)

            for ((name, text) in listOf("小棠3.txt" to "第三篇正文内容。", "小棠2.txt" to "第二篇正文内容。")) {
                val f = File(stagingParent, name).apply { writeText(text) }
                val staged = importer.stageFile(f, stagingParent, name)
                try {
                    val candidates = repo.books().map { SeriesBookCandidate(it.id, it.title, it.seriesKey) }
                    val match = SeriesTitleParser.matchTargetBook(staged.parsedSeries, candidates)
                    assertEquals("Expected EXACT for $name", MatchConfidence.EXACT, match.confidence)
                    assertEquals(book1.id, match.targetBookId)
                    repo.appendSegment(match.targetBookId!!, staged)
                } finally {
                    staged.cleanup()
                }
            }

            val finalBook = repo.book(book1.id)!!
            assertEquals(listOf("小棠1", "小棠2", "小棠3"), finalBook.chapters.map { it.title })
        } finally {
            root.deleteRecursively()
            stagingParent.deleteRecursively()
        }
    }
}
