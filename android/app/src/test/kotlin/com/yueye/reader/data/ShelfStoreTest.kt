package com.yueye.reader.data

import com.yueye.reader.core.BookParser
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File

class ShelfStoreTest {
    @get:Rule val temp = TemporaryFolder()

    private suspend fun createDummyBook(repo: BookRepository, title: String, author: String = ""): Book {
        val stg = temp.newFolder("stg-${title.hashCode()}-${System.nanoTime()}")
        val parsed = BookParser.writeStructured(
            listOf(BookParser.StructuredChapter("第一章", listOf(BookParser.StructuredBlock.Paragraph("正文 $title")))),
            title,
            stg
        )
        val book = repo.commit(stg, parsed, title, "TXT", "$title.txt")
        if (author.isNotBlank()) {
            val metaFile = File(book.dir, "meta.json")
            val meta = JSONObject(metaFile.readText()).put("author", author)
            metaFile.writeText(meta.toString())
            return repo.book(book.id)!!
        }
        return book
    }

    @Test fun `shelf CRUD prevents duplicates and deleting shelf never deletes books`() = runBlocking {
        val root = temp.newFolder("shelf-root")
        val repo = BookRepository(root)
        val shelfRepo = ShelfRepository { root }

        val s1 = shelfRepo.createShelf("精读")
        val s2 = shelfRepo.createShelf("轻小说")
        assertEquals(2, shelfRepo.loadShelves().size)

        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { shelfRepo.createShelf("精读") }
        }

        val renamed = shelfRepo.renameShelf(s1.id, "经典文学")
        assertEquals("经典文学", renamed.first { it.id == s1.id }.name)

        val b1 = createDummyBook(repo, "白鹿原")
        repo.updateBookShelves(b1.id, listOf(s1.id, s2.id))
        assertEquals(listOf(s1.id, s2.id), repo.book(b1.id)!!.shelfIds)

        // Deleting s1 unlinks book but preserves book itself
        shelfRepo.deleteShelf(s1.id)
        repo.removeShelfFromAllBooks(s1.id)
        val afterDelete = repo.book(b1.id)
        assertNotNull(afterDelete)
        assertEquals(listOf(s2.id), afterDelete!!.shelfIds)
    }

    @Test fun `pinned books always sort first and status filters work accurately`() = runBlocking {
        val root = temp.newFolder("sort-root")
        val repo = BookRepository(root)

        val bA = createDummyBook(repo, "Alpha", author = "王安")
        val bB = createDummyBook(repo, "Beta", author = "李明")
        val bC = createDummyBook(repo, "Gamma", author = "张远")

        repo.saveProgress(bA.id, 0, 0.5f, "正文", 0, updatedAt = 5000L)
        repo.setFinished(bB.id, true)
        repo.setPinned(bC.id, true, now = 2000L)
        repo.setPinned(bB.id, true, now = 3000L)

        val all = repo.books()
        val byRecent = sortAndFilterShelfBooks(all, "", null, BookStatusFilter.ALL, recentFirst = true)
        assertEquals(listOf(bB.id, bC.id, bA.id), byRecent.map { it.id })

        val byTitle = sortAndFilterShelfBooks(all, "", null, BookStatusFilter.ALL, recentFirst = false)
        assertEquals(listOf(bB.id, bC.id, bA.id), byTitle.map { it.id })

        val unread = sortAndFilterShelfBooks(all, "", null, BookStatusFilter.UNREAD, recentFirst = true)
        assertEquals(listOf(bC.id), unread.map { it.id })

        val finished = sortAndFilterShelfBooks(all, "", null, BookStatusFilter.FINISHED, recentFirst = true)
        assertEquals(listOf(bB.id), finished.map { it.id })

        val byAuthor = sortAndFilterShelfBooks(all, "王安", null, BookStatusFilter.ALL, recentFirst = true)
        assertEquals(listOf(bA.id), byAuthor.map { it.id })
    }

    @Test fun `custom cover overrides default cover and clears cleanly`() = runBlocking {
        val root = temp.newFolder("cover-root")
        val repo = BookRepository(root)
        val book = createDummyBook(repo, "画集")
        File(book.dir, "cover.jpg").writeBytes(byteArrayOf(1, 2, 3, 4))
        val metaFile = File(book.dir, "meta.json")
        metaFile.writeText(JSONObject(metaFile.readText()).put("cover", "cover.jpg").toString())

        val before = repo.book(book.id)!!
        assertEquals("cover.jpg", before.displayCover)

        val validPng = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52
        )
        val validJpeg = byteArrayOf(
            0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(),
            0x00, 0x10, 0x4A, 0x46, 0x49, 0x46, 0x00, 0x01
        )

        val updated = repo.updateCustomCover(book.id, ByteArrayInputStream(validPng), now = 1000L)
        assertEquals(BookRepository.CUSTOM_COVER_FILE, updated.customCover)
        assertEquals(BookRepository.CUSTOM_COVER_FILE, updated.displayCover)
        assertEquals(1000L, updated.customCoverUpdatedAt)
        assertTrue(File(book.dir, BookRepository.CUSTOM_COVER_FILE).isFile)

        // Replacing custom cover a second time MUST advance customCoverUpdatedAt so Book != previous Book (Compose recomposes + Coil cache busts)
        val replaced = repo.updateCustomCover(book.id, ByteArrayInputStream(validJpeg), now = 1000L)
        assertTrue(replaced.customCoverUpdatedAt > updated.customCoverUpdatedAt)
        assertNotEquals(updated, replaced)
        assertEquals(replaced.customCoverUpdatedAt, repo.book(book.id)!!.customCoverUpdatedAt)

        // Oversized stream (> 16 MiB) must be rejected without allocating full unbounded payload
        val oversizedStream = object : java.io.InputStream() {
            private var remaining = BookRepository.MAX_CUSTOM_COVER_BYTES + 4096
            override fun read(): Int = if (remaining-- > 0) 0x2A else -1
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (remaining <= 0) return -1
                val n = minOf(len, remaining)
                remaining -= n
                return n
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { repo.updateCustomCover(book.id, oversizedStream) }
        }

        val restored = repo.clearCustomCover(book.id)
        assertNull(restored.customCover)
        assertEquals(0L, restored.customCoverUpdatedAt)
        assertEquals("cover.jpg", restored.displayCover)
        assertFalse(File(book.dir, BookRepository.CUSTOM_COVER_FILE).isFile)
    }

    @Test fun `legacy 1_4_0 meta json loads backward compatibly with default values`() = runBlocking {
        val root = temp.newFolder("legacy-root")
        val repo = BookRepository(root)
        val folder = File(root, "legacy-book-140").apply { mkdirs() }
        File(folder, "source.txt").writeBytes(byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + "旧版正文\n".toByteArray(Charsets.UTF_16LE))

        // 1.4.0 style meta.json without author / pinnedAt / shelfIds / finished / customCover
        val legacyMeta = JSONObject()
            .put("title", "旧版书")
            .put("format", "TXT")
            .put("sourceName", "old.txt")
            .put("images", JSONArray())
            .put("missingImages", JSONArray())
            .put("cover", "")
            .put("bytes", 128L)
            .put("createdAt", 1700000000000L)
            .put("parserVersion", BookParser.INDEX_VERSION)
            .put("chapters", JSONArray().put(JSONObject().put("index", 0).put("title", "第一章").put("start", 0L).put("end", 5L).put("blockStart", 0).put("blockEnd", 1)))
            .put("blocks", JSONArray().put(JSONObject().put("index", 0).put("chapter", 0).put("start", 0L).put("end", 4L).put("kind", "PARAGRAPH").put("imagePath", "").put("imageAlt", "")))
        File(folder, "meta.json").writeText(legacyMeta.toString())

        val loaded = repo.book("legacy-book-140")
        assertNotNull(loaded)
        assertEquals("旧版书", loaded!!.title)
        assertEquals("", loaded.author)
        assertEquals(0L, loaded.pinnedAt)
        assertTrue(loaded.shelfIds.isEmpty())
        assertFalse(loaded.finished)
        assertNull(loaded.customCover)
    }

    @Test fun `batch assign shelf and batch delete operate atomically`() = runBlocking {
        val root = temp.newFolder("batch-root")
        val repo = BookRepository(root)
        val b1 = createDummyBook(repo, "甲")
        val b2 = createDummyBook(repo, "乙")
        val b3 = createDummyBook(repo, "丙")

        repo.batchAssignShelf(listOf(b1.id, b2.id), "shelf-x")
        assertEquals(listOf("shelf-x"), repo.book(b1.id)!!.shelfIds)
        assertEquals(listOf("shelf-x"), repo.book(b2.id)!!.shelfIds)
        assertTrue(repo.book(b3.id)!!.shelfIds.isEmpty())

        repo.batchDelete(listOf(b1.id, b3.id))
        assertEquals(listOf(b2.id), repo.books().map { it.id })
    }

    @Test fun `custom cover rejects non-image payloads without overwriting existing cover`() = runBlocking {
        val root = temp.newFolder("invalid-cover-root")
        val repo = BookRepository(root)
        val book = createDummyBook(repo, "封面校验")

        val validPng = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52
        )
        val saved = repo.updateCustomCover(book.id, ByteArrayInputStream(validPng), now = 2000L)
        val coverFile = File(book.dir, BookRepository.CUSTOM_COVER_FILE)
        val savedBytes = coverFile.readBytes()

        val invalidSamples = listOf(
            ByteArray(0),
            "not an image at all".toByteArray(),
            "<html><body>fake</body></html>".toByteArray(),
            byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x14, 0x00), // ZIP header
            "%PDF-1.7\n".toByteArray(),
            byteArrayOf(0x42, 0x4D, 0x00), // Truncated BMP (< 14 bytes)
            byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47) // Truncated PNG
        )
        for (sample in invalidSamples) {
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking { repo.updateCustomCover(book.id, ByteArrayInputStream(sample), now = 3000L) }
            }
        }

        // Existing valid cover and metadata must remain completely intact
        assertArrayEquals(savedBytes, coverFile.readBytes())
        val after = repo.book(book.id)!!
        assertEquals(saved.customCover, after.customCover)
        assertEquals(saved.customCoverUpdatedAt, after.customCoverUpdatedAt)

        // Header helper supports common image formats and rejects non-images
        assertTrue(BookRepository.isSupportedImageHeader(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE1.toByte())))
        assertTrue(BookRepository.isSupportedImageHeader(validPng))
        assertTrue(BookRepository.isSupportedImageHeader("GIF89a......".toByteArray()))
        assertTrue(BookRepository.isSupportedImageHeader("RIFF1234WEBP".toByteArray()))
        assertTrue(BookRepository.isSupportedImageHeader(ByteArray(14).apply { this[0] = 'B'.code.toByte(); this[1] = 'M'.code.toByte() }))
        assertTrue(BookRepository.isSupportedImageHeader(byteArrayOf(0, 0, 0, 24) + "ftypheic".toByteArray()))
        assertTrue(BookRepository.isSupportedImageHeader(byteArrayOf(0, 0, 0, 24) + "ftypavif".toByteArray()))
        assertFalse(BookRepository.isSupportedImageHeader(byteArrayOf(0, 0, 0, 24) + "ftypmp42".toByteArray()))
    }

    @Test fun `custom cover rejects corrupted image on Android decode failure and bounds extreme dimensions`() = runBlocking {
        val root = temp.newFolder("corrupt-decode-root")
        val repo = BookRepository(root)
        val book = createDummyBook(repo, "解码保护")

        val validPngHeader = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52
        )
        val encodedJpeg = byteArrayOf(
            0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(),
            0x00, 0x10, 0x4A, 0x46, 0x49, 0x46, 0x00, 0x01, 0xFF.toByte(), 0xD9.toByte()
        )

        // Encoded output wins when decoder succeeds on Android
        val saved = repo.updateCustomCover(
            bookId = book.id,
            input = ByteArrayInputStream(validPngHeader),
            now = 5000L,
            coverEncoder = { encodedJpeg },
            sdkInt = 34
        )
        val coverFile = File(book.dir, BookRepository.CUSTOM_COVER_FILE)
        assertArrayEquals(encodedJpeg, coverFile.readBytes())

        // Valid image header with corrupted body (decoder returns null on Android SDK_INT > 0) must throw and preserve existing cover
        val err = assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                repo.updateCustomCover(
                    bookId = book.id,
                    input = ByteArrayInputStream(validPngHeader + byteArrayOf(0xDE.toByte(), 0xAD.toByte())),
                    now = 6000L,
                    coverEncoder = { null },
                    sdkInt = 34
                )
            }
        }
        assertEquals("封面图片损坏或无法解码", err.message)
        assertArrayEquals(encodedJpeg, coverFile.readBytes())
        assertEquals(saved.customCoverUpdatedAt, repo.book(book.id)!!.customCoverUpdatedAt)

        // Sample size must preserve quality for normal covers while bounding extreme aspect ratios against OOM
        assertEquals(1, BookRepository.computeCoverSampleSize(600, 900))
        assertEquals(4, BookRepository.computeCoverSampleSize(2400, 3600))
        val extremeWideSample = BookRepository.computeCoverSampleSize(32000, 200)
        assertTrue(32000 / extremeWideSample <= BookRepository.MAX_COVER_DECODE_EDGE)
        val extremeTallSample = BookRepository.computeCoverSampleSize(400, 40000)
        assertTrue(40000 / extremeTallSample <= BookRepository.MAX_COVER_DECODE_EDGE)
        val hugeSquareSample = BookRepository.computeCoverSampleSize(12000, 12000)
        assertTrue((12000L / hugeSquareSample) * (12000L / hugeSquareSample) <= BookRepository.MAX_COVER_DECODE_PIXELS)
    }
}
