package com.yueye.reader.data

import com.yueye.reader.core.BookParser
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files

class BookStoreSegmentTest {
    private suspend fun stageChapter(root: File, repo: BookRepository, n: Int): StagedSegment {
        val file = File(root, "第${n}章.txt").apply { writeText("第${n}章\n正文内容$n") }
        return ImportRepository(repo).stageFile(file, root, displayName = file.name)
    }

    @Test
    fun failedMetadataWriteRollsBackNewBody() = runBlocking {
        val root = Files.createTempDirectory("rewrite-io").toFile()
        try {
            val repo = BookRepository(root)
            val book = repo.createBookFromSegment(stageChapter(root, repo, 1))
            val before = book.source().readBytes()
            val meta = File(book.dir, "meta.json")
            val original = meta.readText()
            // Force the metadata writer to fail after the new source has been installed.
            assertTrue(File(book.dir, "meta.json.tmp").mkdir())
            val failure = runCatching { repo.appendSegment(book.id, stageChapter(root, repo, 2)) }.exceptionOrNull()
            assertTrue(failure is java.io.IOException)
            assertTrue(before.contentEquals(book.source().readBytes()))
            assertEquals(original, meta.readText())
            assertEquals(1, repo.book(book.id)!!.chapters.size)
        } finally { root.deleteRecursively() }
    }

    @Test
    fun interruptedRewriteRestoresBothFilesAndSnapshot() = runBlocking {
        val root = Files.createTempDirectory("rewrite").toFile()
        try {
            val repo = BookRepository(root)
            val first = stageChapter(root, repo, 1)
            val book = repo.createBookFromSegment(first)
            val stage = File(root, ".rewrite-v21/${book.id}").apply { mkdirs() }
            val snap = "segments/${first.segmentId}.json"
            val files = listOf("meta.json", snap, "source.txt").associateWith { File(book.dir, it).readBytes() }
            files.forEach { (name, bytes) ->
                val backup = File(stage, if (name == "source.txt") "previous.txt" else name)
                backup.parentFile!!.mkdirs()
                backup.writeBytes(bytes)
                File(book.dir, name).writeText("partial")
            }
            assertNotNull(BookRepository(root).book(book.id))
            files.forEach { (name, bytes) -> assertTrue(bytes.contentEquals(File(book.dir, name).readBytes())) }
            assertFalse(stage.exists())
        } finally { root.deleteRecursively() }
    }

    @Test
    fun protectAnnotationsAndCustomDirectory() = runBlocking {
        val root = Files.createTempDirectory("protected").toFile()
        try {
            val repo = BookRepository(root)
            val book = repo.createBookFromSegment(stageChapter(root, repo, 2))
            val notes = File(book.dir, "annotations.json")
            notes.writeText("""{"bookmarks":[{"chapterIndex":0,"localBlockIndex":0}]}""")
            repo.appendSegment(book.id, stageChapter(root, repo, 3))
            val original = book.source().readBytes()
            assertTrue(runCatching { repo.appendSegment(book.id, stageChapter(root, repo, 1)) }.isFailure)
            assertTrue(original.contentEquals(book.source().readBytes()))
            notes.delete()
            repo.applyChapterEdits(book.id, listOf(com.yueye.reader.core.ChapterEditItem(0, "保留标题")))
            assertTrue(runCatching { repo.reorganizeBook(book.id) }.isFailure)
            assertTrue(runCatching { repo.appendSegment(book.id, stageChapter(root, repo, 4)) }.isFailure)
            assertEquals("保留标题", repo.book(book.id)!!.chapters.first().title)
            assertFalse(repo.resetChaptersToDefault(book.id).book.customChapterOrder)
        } finally { root.deleteRecursively() }
    }

    @Test
    fun `detaching a folder import preserves its original illustration`() = runBlocking {
        val root = Files.createTempDirectory("folder-illustration").toFile()
        try {
            val repo = BookRepository(root)
            val staging = File(root, "staging").apply { mkdirs() }
            val relativeImage = "images/scene.png"
            val image = File(staging, relativeImage)
            image.parentFile!!.mkdirs()
            val bytes = byteArrayOf(1, 2, 3)
            image.writeBytes(bytes)
            val chapters = listOf(BookParser.StructuredChapter("第1章", listOf(
                BookParser.StructuredBlock.Paragraph("第一章的内容"),
                BookParser.StructuredBlock.Image(relativeImage, "插图")
            )))
            val original = repo.commit(staging, BookParser.writeStructured(chapters, "画册", staging), "画册", "MARKDOWN", "画册.md")
            repo.appendSegment(original.id, stageChapter(root, repo, 2))
            val detached = repo.detachSegmentToNewBook(original.id, original.segments.single().id).second
            assertTrue(bytes.contentEquals(File(detached.dir, relativeImage).readBytes()))
            assertTrue(detached.missingImages.isEmpty())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `damaged or missing snapshot cannot replace a readable book`() = runBlocking {
        val root = Files.createTempDirectory("snapshot-recovery").toFile()
        try {
            val repo = BookRepository(root)
            val first = stageChapter(root, repo, 1)
            val book = repo.createBookFromSegment(first)
            val joined = repo.appendSegment(book.id, stageChapter(root, repo, 2)).book
            val snapshot = File(joined.dir, "segments/${first.segmentId}.json")
            val meta = File(joined.dir, "meta.json")
            val originalMeta = meta.readText()
            val originalBody = joined.source().readBytes()
            for (damaged in listOf("{broken", null)) {
                if (damaged == null) snapshot.delete() else snapshot.writeText(damaged)
                assertTrue("incomplete rebuild must fail", runCatching { repo.reorganizeBook(book.id) }.isFailure)
                assertEquals(originalMeta, meta.readText())
                assertTrue(originalBody.contentEquals(joined.source().readBytes()))
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `unread progress is zero and a removed first segment can be imported again`() = runBlocking {
        val root = Files.createTempDirectory("segment-reimport").toFile()
        try {
            val repo = BookRepository(root)
            val first = stageChapter(root, repo, 1)
            val book = repo.createBookFromSegment(first)
            assertEquals(0f, book.percent, 0f)
            repo.appendSegment(book.id, stageChapter(root, repo, 2))
            repo.removeSegment(book.id, first.segmentId)
            assertFalse(repo.appendSegment(book.id, stageChapter(root, repo, 1)).duplicate)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `extractStructuredChapters preserves blocks for legacy lazy snapshot`() {
        val dir = Files.createTempDirectory("yueye-legacy-test").toFile()
        try {
            val content = "第1章 初见\n\n第一段正文内容。\n\n第2章 告别\n\n第二段正文内容。"
            val parsed = BookParser.parse(ByteArrayInputStream(content.toByteArray()), "sample.txt", "示例书", dir)
            assertEquals(2, parsed.chapters.size)
            val structured = BookParser.extractStructuredChapters(File(dir, "source.txt"), parsed.chapters, parsed.blocks)
            assertEquals(2, structured.size)
            assertEquals("第1章 初见", structured[0].title)
            assertEquals("第一段正文内容。", (structured[0].blocks[0] as BookParser.StructuredBlock.Paragraph).text)
            assertEquals("第2章 告别", structured[1].title)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `writeStructured supports 32 MiB limit override`() {
        val dir = Files.createTempDirectory("yueye-limit-test").toFile()
        try {
            val ch = BookParser.StructuredChapter(
                title = "第1章",
                blocks = listOf(BookParser.StructuredBlock.Paragraph("测试正文内容。"))
            )
            val parsed = BookParser.writeStructured(listOf(ch), "测试", dir, maxBytes = BookParser.MAX_MERGED_BODY_BYTES)
            assertEquals(1, parsed.chapters.size)
            assertFalse(parsed.blocks.isEmpty())
            assertTrue(File(dir, "source.txt").isFile)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `SegmentMeta roundtrips JSON cleanly`() {
        val meta = SegmentMeta(
            id = "seg1",
            sourceName = "星海纪元 第1-3章.docx",
            format = "DOCX",
            sha256 = "deadbeef",
            remoteBookId = "r1",
            importedAt = 12345L,
            chapterCount = 3,
            firstChapterTitle = "第1章",
            lastChapterTitle = "第3章"
        )
        val decoded = SegmentMeta.fromJson(meta.toJson())
        assertEquals(meta, decoded)
        assertNotNull(decoded.remoteBookId)
    }

    @Test
    fun `reorganizeBook absorbs image-only pseudo chapters and preserves reading progress`() = runBlocking {
        val root = Files.createTempDirectory("yueye-reorg-test").toFile()
        try {
            val repo = BookRepository(root)
            val bookId = "book-reorg-1"
            val bookDir = File(root, bookId).apply { mkdirs() }
            val imgDir = File(bookDir, "pdf-images").apply { mkdirs() }
            File(imgDir, "lead.jpg").writeBytes(byteArrayOf(1, 2, 3))
            File(imgDir, "mid.jpg").writeBytes(byteArrayOf(4, 5, 6))

            val legacyChapters = listOf(
                BookParser.StructuredChapter("云山图志1", listOf(BookParser.StructuredBlock.Image("pdf-images/lead.jpg", "封面图"))),
                BookParser.StructuredChapter("第1章 初雪", listOf(BookParser.StructuredBlock.Paragraph("第一章第一段正文内容。"))),
                BookParser.StructuredChapter("云山图志2", listOf(BookParser.StructuredBlock.Image("pdf-images/mid.jpg", "插图2"))),
                BookParser.StructuredChapter("第2章 渡口", listOf(BookParser.StructuredBlock.Paragraph("第二章锚点正文内容。")))
            )
            val parsed = BookParser.writeStructured(legacyChapters, "云山图志", bookDir)
            val meta = JSONObject()
                .put("title", "云山图志")
                .put("format", "PDF")
                .put("sourceName", "云山图志.pdf")
                .put("images", org.json.JSONArray(parsed.images.toList()))
                .put("missingImages", org.json.JSONArray())
                .put("cover", "")
                .put("bytes", 1024L)
                .put("createdAt", 1000L)
                .put("pdfPipelineVersion", 2)
                .put("parserVersion", BookParser.INDEX_VERSION)
                .put(
                    "progress",
                    JSONObject()
                        .put("chapterIndex", 3)
                        .put("scroll", 0)
                        .put("percent", 0.75)
                        .put("anchor", "第二章锚点正文内容。")
                        .put("updatedAt", 2000L)
                )
            val chArr = org.json.JSONArray()
            parsed.chapters.forEach { ch ->
                chArr.put(
                    JSONObject().put("index", ch.index).put("title", ch.title)
                        .put("start", ch.start).put("end", ch.end)
                        .put("blockStart", ch.blockStart).put("blockEnd", ch.blockEnd)
                )
            }
            val blkArr = org.json.JSONArray()
            parsed.blocks.forEach { blk ->
                blkArr.put(
                    JSONObject().put("index", blk.index).put("chapter", blk.chapter)
                        .put("start", blk.start).put("end", blk.end)
                        .put("kind", blk.kind.name)
                        .put("imagePath", blk.imagePath.orEmpty())
                        .put("imageAlt", blk.imageAlt.orEmpty())
                )
            }
            meta.put("chapters", chArr).put("blocks", blkArr)
            File(bookDir, "meta.json").writeText(meta.toString())

            val result = repo.reorganizeBook(bookId)
            assertEquals(4, result.beforeChapters)
            assertEquals(2, result.afterChapters)
            assertEquals(2, result.absorbedChapters)
            assertEquals(listOf("第1章 初雪", "第2章 渡口"), result.book.chapters.map { it.title })
            assertEquals(1, result.book.chapterIndex)
            assertEquals("第2章 渡口", result.book.chapter.title)
        } finally {
            root.deleteRecursively()
        }
    }
}
