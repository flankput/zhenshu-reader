package com.yueye.reader.data

import com.yueye.reader.online.*
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.graphics.scale
import com.yueye.reader.core.Block
import com.yueye.reader.core.BookParser
import com.yueye.reader.core.BookSegmentMerger
import com.yueye.reader.core.Chapter
import com.yueye.reader.core.ChapterEditItem
import com.yueye.reader.core.ChapterSanitizer
import com.yueye.reader.core.DocxImporter
import com.yueye.reader.core.EpubImporter
import com.yueye.reader.core.MergeStats
import com.yueye.reader.core.ParsedBook
import com.yueye.reader.core.ParsedSeriesName
import com.yueye.reader.core.PdfImporter
import com.yueye.reader.core.SegmentSnapshot
import com.yueye.reader.core.SeriesTitleParser
import com.yueye.reader.core.buildChapterRemap
import com.yueye.reader.core.resolveRemappedCurrentChapter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID
import kotlin.coroutines.coroutineContext

data class SegmentMeta(
    val id: String,
    val sourceName: String,
    val format: String,
    val sha256: String,
    val remoteBookId: String?,
    val importedAt: Long,
    val chapterCount: Int,
    val firstChapterTitle: String,
    val lastChapterTitle: String
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("sourceName", sourceName)
        .put("format", format)
        .put("sha256", sha256)
        .put("remoteBookId", remoteBookId ?: "")
        .put("importedAt", importedAt)
        .put("chapterCount", chapterCount)
        .put("firstChapterTitle", firstChapterTitle)
        .put("lastChapterTitle", lastChapterTitle)

    companion object {
        fun fromJson(obj: JSONObject): SegmentMeta = SegmentMeta(
            id = obj.getString("id"),
            sourceName = obj.optString("sourceName"),
            format = obj.optString("format", "TXT"),
            sha256 = obj.optString("sha256"),
            remoteBookId = obj.optString("remoteBookId").takeIf { it.isNotBlank() },
            importedAt = obj.optLong("importedAt", 0L),
            chapterCount = obj.optInt("chapterCount", 0),
            firstChapterTitle = obj.optString("firstChapterTitle"),
            lastChapterTitle = obj.optString("lastChapterTitle")
        )
    }
}

data class Book(
    val id: String, val title: String, val format: String, val sourceName: String,
    val chapters: List<Chapter>, val blocks: List<Block>, val images: Set<String>,
    val cover: String?, val missingImages: List<String>, val bytes: Long,
    val createdAt: Long, val lastReadAt: Long, val chapterIndex: Int,
    val percent: Float, val anchor: String, val scroll: Int, val offset: Int = 0,
    val parserVersion: Int = 1, val pdfPipelineVersion: Int = 1,
    val contentSha256: String? = null,
    val remoteBookId: String? = null,
    val progressUpdatedAt: Long = lastReadAt,
    val seriesKey: String = "",
    val segments: List<SegmentMeta> = emptyList(),
    val author: String = "",
    val pinnedAt: Long = 0L,
    val shelfIds: List<String> = emptyList(),
    val finished: Boolean = false,
    val customCover: String? = null,
    val customCoverUpdatedAt: Long = 0L,
    val charOffset: Int = 0,
    val customChapterOrder: Boolean = false,
    val online: OnlineMeta? = null,
    val webOrigin: String = ""
) {
    val dir: File get() = File(BookStore.root, id)
    val chapter: Chapter get() = chapters[chapterIndex.coerceIn(0, chapters.lastIndex)]
    val displayCover: String?
        get() = customCover?.takeIf { it.isNotBlank() }
            ?: cover?.takeIf { it.isNotBlank() }
    fun source(chapter: Int) = online?.source(dir, chapter) ?: source()
    fun source() = File(dir, "source.txt")
    fun imageFile(path: String) = File(dir, path)
}

data class AppendSegmentResult(
    val book: Book,
    val stats: MergeStats,
    val duplicate: Boolean = false
)

data class ReorganizeBookResult(
    val book: Book,
    val beforeChapters: Int,
    val afterChapters: Int,
    val absorbedChapters: Int
)

data class ChapterEditResult(
    val book: Book,
    val oldToNewChapterMap: Map<Int, Int>,
    val newTitlesByNewIndex: Map<Int, String>
)

data class StagedSegment(
    val segmentId: String,
    val stagingDir: File,
    val snapshot: SegmentSnapshot,
    val parsedSeries: ParsedSeriesName,
    val rawTitle: String,
    val format: String,
    val sourceName: String,
    val sha256: String,
    val remoteBookId: String?,
    val imageRelPaths: List<String>,
    val pdfPipelineVersion: Int,
    val author: String = "",
    val coverRelPath: String? = null
) {
    fun cleanup() {
        stagingDir.deleteRecursively()
    }
}

object BookStore {
    lateinit var root: File
        private set
    fun init(context: Context) { root = File(context.filesDir, "books") }
    fun initForTest(dir: File) { root = dir }
}

class BookRepository private constructor() {
    private val io = Dispatchers.IO

    constructor(context: Context) : this() {
        BookStore.init(context)
    }

    internal constructor(testRoot: File) : this() {
        BookStore.initForTest(testRoot)
    }

    internal fun parseBookFolder(folder: File, shelfOnly: Boolean = false): Book? = runCatching {
        recoverRewrite(folder)
        val meta = JSONObject(File(folder, "meta.json").readText())
        val chapters = meta.getJSONArray("chapters").let { a ->
            (0 until a.length()).map {
                val c = a.getJSONObject(it)
                Chapter(c.getInt("index"), c.getString("title"), c.getLong("start"), c.getLong("end"), c.getInt("blockStart"), c.getInt("blockEnd"))
            }
        }
        val blocks = meta.getJSONArray("blocks").let { a ->
            (0 until a.length()).map {
                val b = a.getJSONObject(it)
                Block(
                    b.getInt("index"),
                    b.getInt("chapter"),
                    b.getLong("start"),
                    b.getLong("end"),
                    com.yueye.reader.core.BlockKind.valueOf(b.getString("kind")),
                    b.optString("imagePath").takeIf { p -> p.isNotBlank() },
                    b.optString("imageAlt").takeIf { p -> p.isNotBlank() }
                )
            }
        }
        val images = meta.getJSONArray("images").let { a -> (0 until a.length()).map { a.getString(it) }.toSet() }
        val progress = JSONObject(meta.optJSONObject("progress")?.toString() ?: "{}")
        val updatedAt = progress.optLong("updatedAt", 0L)
        val title = meta.getString("title")
        val seriesKey = meta.optString("seriesKey").takeIf { it.isNotBlank() }
            ?: SeriesTitleParser.seriesKeyFromTitle(title)
        val segArr = meta.optJSONArray("segments")
        val segments = if (segArr == null) emptyList() else (0 until segArr.length()).map {
            SegmentMeta.fromJson(segArr.getJSONObject(it))
        }
        val shelfArr = meta.optJSONArray("shelfIds")
        val shelfIds = if (shelfArr == null) emptyList() else (0 until shelfArr.length()).mapNotNull {
            shelfArr.optString(it).takeIf { id -> id.isNotBlank() }
        }.distinct()
        Book(
            id = folder.name,
            title = title,
            format = meta.getString("format"),
            sourceName = meta.getString("sourceName"),
            chapters = chapters,
            blocks = blocks,
            images = images,
            cover = meta.optString("cover").takeIf { it.isNotBlank() },
            missingImages = meta.getJSONArray("missingImages").let { a -> (0 until a.length()).map { a.getString(it) } },
            bytes = meta.getLong("bytes"),
            createdAt = meta.getLong("createdAt"),
            lastReadAt = updatedAt,
            chapterIndex = progress.optInt("chapterIndex"),
            percent = progress.optDouble("percent", 0.0).toFloat(),
            anchor = progress.optString("anchor"),
            scroll = progress.optInt("scroll"),
            offset = progress.optInt("offset"),
            parserVersion = meta.optInt("parserVersion", 1),
            pdfPipelineVersion = meta.optInt("pdfPipelineVersion", 1),
            contentSha256 = meta.optString("contentSha256").takeIf { it.isNotBlank() },
            remoteBookId = meta.optString("remoteBookId").takeIf { it.isNotBlank() },
            progressUpdatedAt = updatedAt,
            seriesKey = seriesKey,
            segments = segments,
            author = meta.optString("author", ""),
            pinnedAt = meta.optLong("pinnedAt", 0L),
            shelfIds = shelfIds,
            finished = meta.optBoolean("finished", false),
            customCover = meta.optString("customCover").takeIf { it.isNotBlank() && File(folder, it).isFile },
            customCoverUpdatedAt = meta.optLong("customCoverUpdatedAt", 0L),
            charOffset = progress.optInt("charOffset", 0).coerceAtLeast(0),
            customChapterOrder = meta.optBoolean("customChapterOrder", false),
            webOrigin = meta.optString("webOrigin")
        ).let { OnlineIndex.attach(it, shelfOnly) }
    }.getOrNull()

    private fun booksBlocking(shelfOnly: Boolean = false): List<Book> = synchronized(BookStore) {
        val root = BookStore.root
        if (!root.exists()) return emptyList()
        root.listFiles()?.filter { it.isDirectory && !File(it, "unshelved").exists() }?.mapNotNull { parseBookFolder(it, shelfOnly) }
            ?.sortedByDescending { it.lastReadAt } ?: emptyList()
    }

    // 书架不加载所有在线书的逐段索引。阅读器按书重新获取完整索引。
    suspend fun shelfBooks(): List<Book> = withContext(io) { booksBlocking(shelfOnly = true) }

    suspend fun books(): List<Book> = withContext(io) { booksBlocking() }

    suspend fun book(id: String): Book? = withContext(io) {
        synchronized(BookStore) {
            val folder = File(BookStore.root, id)
            val book = parseBookFolder(folder) ?: return@synchronized null
            if (book.online != null || book.parserVersion >= BookParser.INDEX_VERSION || book.format !in setOf("TXT", "MARKDOWN", "PDF")) {
                return@synchronized book
            }
            val index: ParsedBook = if (book.format == "PDF" && book.pdfPipelineVersion >= 2) {
                val (cleanChapters, cleanBlocks) = try {
                    ChapterSanitizer.sanitizeIndexed(book.chapters, book.blocks, book.source(), book.title)
                } catch (_: IOException) {
                    return@synchronized book
                }
                ParsedBook(cleanChapters, cleanBlocks, book.images, Charsets.UTF_16LE.name())
            } else {
                try {
                    BookParser.reindex(book.source(), book.title, markdown = book.format != "TXT")
                } catch (_: IOException) {
                    return@synchronized book
                }
            }

            val oldChapterTitle = book.chapters.getOrNull(book.chapterIndex)?.title?.trim().orEmpty()
            val savedAnchor = book.anchor.trim()
            val (newChapterIndex, newScroll, newPercent) = realignProgress(
                source = book.source(),
                chapters = index.chapters,
                blocks = index.blocks,
                oldChapterTitle = oldChapterTitle,
                oldChapterIndex = book.chapterIndex,
                oldScroll = book.scroll,
                savedAnchor = savedAnchor
            )

            val file = File(book.dir, "meta.json")
            val meta = JSONObject(file.readText())
            writeIndex(meta, index)
            val progressObj = meta.optJSONObject("progress") ?: JSONObject()
            if (book.lastReadAt > 0L || book.chapterIndex > 0 || book.scroll > 0 || savedAnchor.isNotBlank()) {
                progressObj
                    .put("chapterIndex", newChapterIndex)
                    .put("scroll", newScroll)
                    .put("percent", newPercent)
                meta.put("progress", progressObj)
            }
            try {
                atomicJson(file, meta)
            } catch (_: IOException) {
                // Retry on next open.
            }
            book.copy(
                chapters = index.chapters,
                blocks = index.blocks,
                chapterIndex = newChapterIndex,
                scroll = newScroll,
                percent = newPercent,
                parserVersion = BookParser.INDEX_VERSION
            )
        }
    }

    suspend fun chapters(id: String) = book(id)?.chapters.orEmpty()
    suspend fun text(book: Book, block: Block): String = withContext(io) { BookParser.readBlock(book.source(block.chapter), block) }

    suspend fun saveProgress(
        bookId: String,
        chapterIndex: Int,
        percent: Float,
        anchor: String,
        scroll: Int,
        offset: Int = 0,
        updatedAt: Long = System.currentTimeMillis(),
        charOffset: Int = 0,
        fromSync: Boolean = false,
        beforeCommit: () -> Unit = {}
    ): Long = withContext(io) {
        synchronized(BookStore) {
            beforeCommit()
            val folder = File(BookStore.root, bookId)
            recoverRewrite(folder)
            if (File(folder, "web.json").exists()) {
                if (fromSync || runCatching { OnlineIndex.read(folder) }.isFailure) return@synchronized
            }
            val file = File(folder, "meta.json")
            check(file.isFile) { "书籍元数据不存在，无法保存阅读进度" }
            val meta = JSONObject(file.readText())
            val p = JSONObject()
                .put("chapterIndex", chapterIndex)
                .put("percent", percent)
                .put("anchor", anchor.take(120))
                .put("scroll", scroll)
                .put("offset", offset.coerceAtLeast(0))
                .put("charOffset", charOffset.coerceAtLeast(0))
                .put("updatedAt", updatedAt)
            meta.put("progress", p)
            atomicJson(file, meta)
        }
        updatedAt
    }

    suspend fun delete(book: Book) = withContext(io) {
        batchDelete(listOf(book.id))
    }

    suspend fun setPinned(bookId: String, pinned: Boolean, now: Long = System.currentTimeMillis()): Book = withContext(io) {
        synchronized(BookStore) {
            val folder = File(BookStore.root, bookId)
            val book = parseBookFolder(folder) ?: error("书籍不存在")
            val metaFile = File(folder, "meta.json")
            val meta = JSONObject(metaFile.readText())
            val nextPinnedAt = if (pinned) now.coerceAtLeast(1L) else 0L
            meta.put("pinnedAt", nextPinnedAt)
            atomicJson(metaFile, meta)
            book.copy(pinnedAt = nextPinnedAt)
        }
    }

    suspend fun setFinished(bookId: String, finished: Boolean): Book = withContext(io) {
        synchronized(BookStore) {
            val folder = File(BookStore.root, bookId)
            val book = parseBookFolder(folder) ?: error("书籍不存在")
            val metaFile = File(folder, "meta.json")
            val meta = JSONObject(metaFile.readText())
            meta.put("finished", finished)
            atomicJson(metaFile, meta)
            book.copy(finished = finished)
        }
    }

    suspend fun updateBookShelves(bookId: String, shelfIds: List<String>): Book = withContext(io) {
        synchronized(BookStore) {
            val folder = File(BookStore.root, bookId)
            val book = parseBookFolder(folder) ?: error("书籍不存在")
            val cleanIds = shelfIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            val metaFile = File(folder, "meta.json")
            val meta = JSONObject(metaFile.readText())
            meta.put("shelfIds", JSONArray(cleanIds))
            atomicJson(metaFile, meta)
            book.copy(shelfIds = cleanIds)
        }
    }

    suspend fun removeShelfFromAllBooks(shelfId: String) = withContext(io) {
        synchronized(BookStore) {
            val root = BookStore.root
            if (!root.isDirectory) return@synchronized
            root.listFiles()?.filter { it.isDirectory }?.forEach { folder ->
                val metaFile = File(folder, "meta.json")
                if (!metaFile.isFile) return@forEach
                runCatching {
                    val meta = JSONObject(metaFile.readText())
                    val arr = meta.optJSONArray("shelfIds") ?: return@runCatching
                    val kept = (0 until arr.length()).mapNotNull { arr.optString(it).takeIf(String::isNotBlank) }
                        .filterNot { it == shelfId }
                    if (kept.size != arr.length()) {
                        meta.put("shelfIds", JSONArray(kept))
                        atomicJson(metaFile, meta)
                    }
                }
            }
        }
    }

    suspend fun updateCustomCover(context: Context, bookId: String, uri: android.net.Uri): Book = withContext(io) {
        val stream = context.contentResolver.openInputStream(uri) ?: error("无法读取所选图片")
        stream.use { updateCustomCover(bookId, it) }
    }

    suspend fun updateCustomCover(bookId: String, input: InputStream, now: Long = System.currentTimeMillis()): Book =
        updateCustomCover(
            bookId = bookId,
            input = input,
            now = now,
            coverEncoder = ::encodeCoverJpeg2x3,
            sdkInt = android.os.Build.VERSION.SDK_INT
        )

    internal suspend fun updateCustomCover(
        bookId: String,
        input: InputStream,
        now: Long = System.currentTimeMillis(),
        coverEncoder: (ByteArray) -> ByteArray?,
        sdkInt: Int
    ): Book = withContext(io) {
        val maxBytes = MAX_CUSTOM_COVER_BYTES
        val rawBytes = readBoundedBytes(input, maxBytes)
            ?: throw IllegalArgumentException("封面图片超过 16 MiB 限制")
        require(rawBytes.isNotEmpty()) { "封面图片无效" }
        require(isSupportedImageHeader(rawBytes)) { "所选文件不是有效的图片格式" }
        synchronized(BookStore) {
            val folder = File(BookStore.root, bookId)
            val book = parseBookFolder(folder) ?: error("书籍不存在")
            val targetFile = File(folder, CUSTOM_COVER_FILE)
            val payload = resolveCustomCoverPayload(rawBytes, coverEncoder(rawBytes), sdkInt)
            val temp = File(folder, "$CUSTOM_COVER_FILE.tmp")
            try {
                temp.writeBytes(payload)
                Files.move(temp.toPath(), targetFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
            } catch (failure: Throwable) {
                temp.delete()
                throw failure
            }
            File(folder, CUSTOM_COVER_SVG_FILE).delete()
            val metaFile = File(folder, "meta.json")
            val meta = JSONObject(metaFile.readText())
            val updatedStamp = maxOf(now, book.customCoverUpdatedAt + 1L)
            meta.put("customCover", CUSTOM_COVER_FILE)
            meta.put("customCoverUpdatedAt", updatedStamp)
            atomicJson(metaFile, meta)
            book.copy(customCover = CUSTOM_COVER_FILE, customCoverUpdatedAt = updatedStamp)
        }
    }

    private fun readBoundedBytes(input: InputStream, maxBytes: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > maxBytes) return null
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    suspend fun clearCustomCover(bookId: String): Book = withContext(io) {
        synchronized(BookStore) {
            val folder = File(BookStore.root, bookId)
            val book = parseBookFolder(folder) ?: error("书籍不存在")
            File(folder, CUSTOM_COVER_FILE).delete()
            File(folder, CUSTOM_COVER_SVG_FILE).delete()
            book.customCover?.takeIf { it.isNotBlank() }?.let { File(folder, it).delete() }
            val metaFile = File(folder, "meta.json")
            val meta = JSONObject(metaFile.readText())
            meta.remove("customCover")
            meta.remove("customCoverUpdatedAt")
            atomicJson(metaFile, meta)
            book.copy(customCover = null, customCoverUpdatedAt = 0L)
        }
    }

    /**
     * 直接从书籍已有插图（book.images）裁切编码为 2:3 自定义封面（custom_cover.jpg）。
     */
    suspend fun setCustomCoverFromBookImage(
        bookId: String,
        imageRelPath: String,
        now: Long = System.currentTimeMillis()
    ): Book = setCustomCoverFromBookImage(
        bookId = bookId,
        imageRelPath = imageRelPath,
        now = now,
        coverEncoder = ::encodeCoverJpeg2x3,
        sdkInt = android.os.Build.VERSION.SDK_INT
    )

    internal suspend fun setCustomCoverFromBookImage(
        bookId: String,
        imageRelPath: String,
        now: Long = System.currentTimeMillis(),
        coverEncoder: (ByteArray) -> ByteArray?,
        sdkInt: Int
    ): Book = withContext(io) {
        val cleanRel = imageRelPath.trim().trimStart('/')
        require(cleanRel.isNotEmpty() && !cleanRel.contains("..") && !cleanRel.contains('\\')) { "插图路径无效" }
        val folder = File(BookStore.root, bookId)
        val imgFile = File(folder, cleanRel)
        require(imgFile.isFile) { "所选书籍插图不存在" }
        require(imgFile.canonicalPath.startsWith(folder.canonicalPath + File.separator)) { "插图路径非法" }
        if (cleanRel.endsWith(".svg", ignoreCase = true)) {
            return@withContext synchronized(BookStore) {
                val book = parseBookFolder(folder) ?: error("书籍不存在")
                val targetFile = File(folder, CUSTOM_COVER_SVG_FILE)
                val temp = File(folder, "$CUSTOM_COVER_SVG_FILE.tmp")
                try {
                    imgFile.copyTo(temp, overwrite = true)
                    Files.move(temp.toPath(), targetFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
                } catch (failure: Throwable) {
                    temp.delete()
                    throw failure
                }
                File(folder, CUSTOM_COVER_FILE).delete()
                val metaFile = File(folder, "meta.json")
                val meta = JSONObject(metaFile.readText())
                val updatedStamp = maxOf(now, book.customCoverUpdatedAt + 1L)
                meta.put("customCover", CUSTOM_COVER_SVG_FILE)
                meta.put("customCoverUpdatedAt", updatedStamp)
                atomicJson(metaFile, meta)
                book.copy(customCover = CUSTOM_COVER_SVG_FILE, customCoverUpdatedAt = updatedStamp)
            }
        }
        imgFile.inputStream().use { stream ->
            updateCustomCover(
                bookId = bookId,
                input = stream,
                now = now,
                coverEncoder = coverEncoder,
                sdkInt = sdkInt
            )
        }
    }

    suspend fun batchDelete(bookIds: Collection<String>) = withContext(io) {
        synchronized(BookStore) {
            for (id in bookIds) {
                require(id.isNotBlank() && id != "." && id != ".." && File(id).name == id)
                val dir = File(BookStore.root, id)
                val book = parseBookFolder(dir, shelfOnly = true)
                check(book != null || !dir.exists()) { "目录损坏，已保留文件" }
                check(book?.online?.damaged != true) { "在线目录不可用，已保留原件" }
                Online.beforeDelete(id, book?.online?.origin ?: book?.webOrigin.orEmpty())
                if (dir.isDirectory) {
                    val trash = File(BookStore.root.parentFile, "removed-" + UUID.randomUUID())
                    check(dir.renameTo(trash)) { "无法安全移除书籍" }
                    trash.deleteRecursively()
                }
            }
        }
    }

    suspend fun batchAssignShelf(bookIds: Collection<String>, shelfId: String) = withContext(io) {
        val cleanShelf = shelfId.trim()
        if (cleanShelf.isEmpty()) return@withContext
        synchronized(BookStore) {
            for (id in bookIds) {
                val folder = File(BookStore.root, id)
                val metaFile = File(folder, "meta.json")
                if (!metaFile.isFile) continue
                runCatching {
                    val meta = JSONObject(metaFile.readText())
                    val arr = meta.optJSONArray("shelfIds")
                    val existing = if (arr == null) mutableListOf() else (0 until arr.length())
                        .mapNotNull { arr.optString(it).takeIf(String::isNotBlank) }.toMutableList()
                    if (cleanShelf !in existing) {
                        existing += cleanShelf
                        meta.put("shelfIds", JSONArray(existing))
                        atomicJson(metaFile, meta)
                    }
                }
            }
        }
    }

    private fun encodeCoverJpeg2x3(rawBytes: ByteArray): ByteArray? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val ok = runCatching {
            BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
            bounds.outWidth > 0 && bounds.outHeight > 0
        }.getOrDefault(false)
        if (!ok) return null

        val targetW = 600
        val targetH = 900
        val sample = computeCoverSampleSize(bounds.outWidth, bounds.outHeight, targetW, targetH)
        val decoded = runCatching {
            BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, BitmapFactory.Options().apply {
                inSampleSize = sample
            })
        }.getOrNull() ?: return null
        if (decoded.width <= 0 || decoded.height <= 0) {
            decoded.recycle()
            return null
        }

        var cropped: Bitmap? = null
        var scaled: Bitmap? = null
        return try {
            val srcW = decoded.width
            val srcH = decoded.height
            val targetRatio = targetW.toFloat() / targetH.toFloat() // 2:3
            val srcRatio = srcW.toFloat() / srcH.toFloat()
            val (cropX, cropY, cropW, cropH) = if (srcRatio > targetRatio) {
                val w = (srcH * targetRatio).toInt().coerceIn(1, srcW)
                listOf((srcW - w) / 2, 0, w, srcH)
            } else {
                val h = (srcW / targetRatio).toInt().coerceIn(1, srcH)
                listOf(0, (srcH - h) / 2, srcW, h)
            }
            cropped = Bitmap.createBitmap(decoded, cropX, cropY, cropW, cropH)
            scaled = cropped.scale(targetW, targetH)
            ByteArrayOutputStream().use { out ->
                if (scaled.compress(Bitmap.CompressFormat.JPEG, 88, out)) out.toByteArray() else null
            }
        } catch (_: Throwable) {
            null
        } finally {
            if (scaled != null && scaled !== cropped && scaled !== decoded) scaled.recycle()
            if (cropped != null && cropped !== decoded) cropped.recycle()
            decoded.recycle()
        }
    }

    suspend fun loadSegments(bookId: String): List<SegmentMeta> = withContext(io) {
        synchronized(BookStore) {
            val folder = File(BookStore.root, bookId)
            val book = parseBookFolder(folder) ?: return@synchronized emptyList()
            ensureLegacySegmentLocked(book).segments
        }
    }

    // 下载的完整 TXT 复用流式索引。仅在首次手动编辑时才物化分段快照，与旧书兼容。
    internal fun publishTxt(stage: File, parsed: ParsedBook, book: SiteBook, shelves: List<String>,
                            sha: String, raw: String, guard: () -> Unit): String {
        require(parsed.chapters.isNotEmpty() && parsed.blocks.isNotEmpty()) { "正文为空，未入架" }
        writeFullMetaLocked(stage, parsed, book.title, "TXT", sanitizeDownloadFileName(book.title) + ".txt",
            JSONObject(), 1, sha, null, SeriesTitleParser.seriesKeyFromTitle(book.title), emptyList(),
            author = book.author, shelfIds = shelves, webOrigin = book.url)
        if (raw.isNotBlank()) File(stage, "original.sha256").publish(raw)
        return synchronized(BookStore) {
            guard()
            val all = booksBlocking(shelfOnly = true)
            val duplicate = all.firstOrNull { saved ->
                val hashes = setOf(sha, raw).filter(String::isNotBlank)
                val stored = File(saved.dir, "original.sha256")
                saved.contentSha256 in hashes || saved.segments.any { it.sha256 in hashes } ||
                    (stored.isFile && stored.readText() in hashes)
            }
            if (duplicate != null) return@synchronized duplicate.id
            val id = UUID.randomUUID().toString()
            BookStore.root.mkdirs()
            guard()
            check(stage.renameTo(File(BookStore.root, id))) { "入架失败，请检查剩余空间" }
            id
        }
    }

    suspend fun createBookFromSegment(
        staged: StagedSegment,
        customTitle: String? = null,
        customSeriesKey: String? = null,
        initialProgress: JSONObject? = null,
        beforeCommit: () -> Unit = {}
    ): Book = withContext(io) {
        synchronized(BookStore) {
            beforeCommit()
            val id = UUID.randomUUID().toString()
            val folder = File(BookStore.root, id)
            check(BookStore.root.isDirectory || BookStore.root.mkdirs()) { "无法创建书库目录" }
            check(folder.mkdirs()) { "无法创建书籍目录" }
            try {
                val keepRawTitleForTightTail = !staged.parsedSeries.isPureSegmentName &&
                    !staged.parsedSeries.hasExplicitSegmentWord &&
                    staged.parsedSeries.isTightNumericTail &&
                    staged.rawTitle.isNotBlank()
                val title = (customTitle?.takeIf { it.isNotBlank() }
                    ?: if (keepRawTitleForTightTail) staged.rawTitle else staged.parsedSeries.baseTitle.takeIf { it.isNotBlank() }
                    ?: staged.rawTitle).trim().ifBlank { "未命名" }
                val seriesKey = customSeriesKey?.takeIf { it.isNotBlank() }
                    ?: staged.parsedSeries.seriesKey.takeIf { it.isNotBlank() && customTitle.isNullOrBlank() }
                    ?: SeriesTitleParser.seriesKeyFromTitle(title)

                copyStagedImagesLocked(staged, folder)
                copyStagedCoverLocked(staged, folder)
                val segDir = File(folder, "segments").apply { mkdirs() }
                atomicJson(File(segDir, "${staged.segmentId}.json"), staged.snapshot.toJson())

                val parsed = BookParser.writeStructured(
                    chaptersSpec = staged.snapshot.chapters,
                    fallbackTitle = title,
                    destination = folder,
                    maxBytes = BookParser.MAX_MERGED_BODY_BYTES
                )
                val segMeta = snapshotToMeta(staged.snapshot)
                writeFullMetaLocked(
                    folder = folder,
                    parsed = parsed,
                    title = title,
                    format = staged.format,
                    sourceName = staged.sourceName,
                    progress = initialProgress ?: JSONObject(),
                    pdfPipelineVersion = staged.pdfPipelineVersion,
                    contentSha256 = staged.sha256,
                    remoteBookId = staged.remoteBookId,
                    seriesKey = seriesKey,
                    segments = listOf(segMeta),
                    author = staged.author
                )
                beforeCommit()
                parseBookFolder(folder) ?: error("保存书籍失败")
            } catch (failure: Throwable) {
                folder.deleteRecursively()
                throw failure
            }
        }
    }

    suspend fun appendSegment(
        targetBookId: String,
        staged: StagedSegment,
        initialProgress: JSONObject? = null,
        beforeCommit: () -> Unit = {},
        validateTarget: (Book) -> Unit = {}
    ): AppendSegmentResult = withContext(io) {
        synchronized(BookStore) {
            beforeCommit()
            val folder = File(BookStore.root, targetBookId)
            val existingBook = parseBookFolder(folder) ?: error("目标书籍不存在")
            checkDefaultDirectory(existingBook)
            validateTarget(existingBook)
            val upgraded = ensureLegacySegmentLocked(existingBook)
            if (staged.sha256.isNotBlank() &&
                (upgraded.contentSha256 == staged.sha256 || upgraded.segments.any { it.sha256 == staged.sha256 })
            ) {
                return@synchronized AppendSegmentResult(book = upgraded, stats = MergeStats(), duplicate = true)
            }

            val snapshots = loadSnapshotsLocked(folder, upgraded.segments) + staged.snapshot
            val bookWithAuthor = if (upgraded.author.isBlank() && staged.author.isNotBlank()) {
                upgraded.copy(author = staged.author)
            } else upgraded
            val (updatedBook, stats) = rematerializeLocked(
                book = bookWithAuthor,
                snapshots = snapshots,
                initialProgress = initialProgress
            ) {
                copyStagedImagesLocked(staged, folder)
                if (upgraded.cover.isNullOrBlank()) copyStagedCoverLocked(staged, folder)
                val segDir = File(folder, "segments").apply { mkdirs() }
                val segFile = File(segDir, "${staged.segmentId}.json")
                atomicJson(segFile, staged.snapshot.toJson())
                beforeCommit()
            }
            AppendSegmentResult(book = updatedBook, stats = stats, duplicate = false)
        }
    }

    suspend fun removeSegment(bookId: String, segmentId: String): Book? = withContext(io) {
        synchronized(BookStore) {
            val folder = File(BookStore.root, bookId)
            val book = parseBookFolder(folder) ?: error("书籍不存在")
            val upgraded = ensureLegacySegmentLocked(book)
            if (upgraded.segments.size <= 1) return@synchronized null

            val remainingSnaps = loadSnapshotsLocked(folder, upgraded.segments)
                .filterNot { it.segmentId == segmentId }
            if (remainingSnaps.size == upgraded.segments.size) return@synchronized null

            val updated = rematerializeLocked(book = upgraded, snapshots = remainingSnaps).first
            File(folder, "segments/$segmentId.json").delete()
            File(folder, "seg_$segmentId").deleteRecursively()
            updated
        }
    }

    suspend fun detachSegmentToNewBook(bookId: String, segmentId: String): Pair<Book, Book> = withContext(io) {
        synchronized(BookStore) {
            val folder = File(BookStore.root, bookId)
            val book = parseBookFolder(folder) ?: error("书籍不存在")
            checkDefaultDirectory(book)
            val upgraded = ensureLegacySegmentLocked(book)
            require(upgraded.segments.size > 1) { "仅剩 1 个分段时无法拆出" }

            val allSnaps = loadSnapshotsLocked(folder, upgraded.segments)
            val targetSnap = allSnaps.firstOrNull { it.segmentId == segmentId } ?: error("分段不存在")
            val remainingSnaps = allSnaps.filterNot { it.segmentId == segmentId }

            val parsedName = SeriesTitleParser.parseFileName(targetSnap.sourceName)
            val newTitle = parsedName.baseTitle.ifBlank {
                targetSnap.sourceName.substringBeforeLast('.').ifBlank { "${upgraded.title} - 分段" }
            }
            val newBookId = UUID.randomUUID().toString()
            val newFolder = File(BookStore.root, newBookId)
            check(newFolder.mkdirs()) { "无法创建新书目录" }
            try {
                val srcImgDir = File(folder, "seg_$segmentId")
                val newSegDir = File(newFolder, "segments").apply { mkdirs() }
                atomicJson(File(newSegDir, "${targetSnap.segmentId}.json"), targetSnap.toJson())

                val newParsed = BookParser.writeStructured(
                    chaptersSpec = targetSnap.chapters,
                    fallbackTitle = newTitle,
                    destination = newFolder,
                    maxBytes = BookParser.MAX_MERGED_BODY_BYTES
                )
                for (path in newParsed.images) {
                    val original = File(folder, path)
                    val copy = File(newFolder, path)
                    if (original.isFile && !copy.exists()) {
                        copy.parentFile?.mkdirs()
                        original.copyTo(copy)
                    }
                }
                writeFullMetaLocked(
                    folder = newFolder,
                    parsed = newParsed,
                    title = newTitle,
                    format = targetSnap.format,
                    sourceName = targetSnap.sourceName,
                    progress = JSONObject(),
                    pdfPipelineVersion = if (targetSnap.format == "PDF") 2 else 1,
                    contentSha256 = targetSnap.sha256,
                    remoteBookId = targetSnap.remoteBookId,
                    seriesKey = SeriesTitleParser.seriesKeyFromTitle(newTitle),
                    segments = listOf(snapshotToMeta(targetSnap)),
                    author = upgraded.author
                )
                val detachedBook = parseBookFolder(newFolder) ?: error("拆出新书失败")

                val updatedOriginal = rematerializeLocked(book = upgraded, snapshots = remainingSnaps).first
                File(folder, "segments/$segmentId.json").delete()
                srcImgDir.deleteRecursively()
                updatedOriginal to detachedBook
            } catch (failure: Throwable) {
                newFolder.deleteRecursively()
                throw failure
            }
        }
    }

    suspend fun mergeBooks(sourceBookId: String, targetBookId: String): Book =
        mergeBooks(listOf(sourceBookId), targetBookId)

    suspend fun mergeBooks(sourceIds: List<String>, targetBookId: String): Book = withContext(io) {
        synchronized(BookStore) {
            require(sourceIds.isNotEmpty() && targetBookId !in sourceIds) { "请选择不同的书籍" }
            val dstBook = parseBookFolder(File(BookStore.root, targetBookId)) ?: error("目标书籍不存在")
            checkDefaultDirectory(dstBook)
            val sources = sourceIds.distinct().map { id ->
                val book = parseBookFolder(File(BookStore.root, id)) ?: error("源书籍不存在")
                checkDefaultDirectory(book)
                ensureLegacySegmentLocked(book)
            }
            val upgradedDst = ensureLegacySegmentLocked(dstBook)
            val copies = mutableListOf<() -> Unit>()
            val dstSegDir = File(upgradedDst.dir, "segments").apply { mkdirs() }
            val existingIds = upgradedDst.segments.map { it.id }.toMutableSet()
            val existingShas = upgradedDst.segments.mapNotNull { it.sha256.takeIf(String::isNotBlank) }.toMutableSet()
            val srcSnapshots = sources.flatMap { src ->
                loadSnapshotsLocked(src.dir, src.segments).map { src to it }
            }
            val addedSnapshots = mutableListOf<SegmentSnapshot>()

            for ((upgradedSrc, snap) in srcSnapshots) {
                if (snap.sha256.isNotBlank() && snap.sha256 in existingShas) continue
                var newSegId = snap.segmentId
                if (newSegId in existingIds || newSegId == "legacy") {
                    newSegId = UUID.randomUUID().toString().replace("-", "").take(12)
                }
                existingIds += newSegId
                if (snap.sha256.isNotBlank()) existingShas += snap.sha256

                val oldImgDir = File(upgradedSrc.dir, "seg_${snap.segmentId}")
                val newPrefix = "seg_$newSegId"
                val rewrittenChapters = if (oldImgDir.isDirectory) {
                    copies += { oldImgDir.copyRecursively(File(upgradedDst.dir, newPrefix), overwrite = true) }
                    if (newSegId != snap.segmentId) {
                        snap.chapters.map { ch ->
                            ch.copy(blocks = ch.blocks.map { blk ->
                                if (blk is BookParser.StructuredBlock.Image && blk.path.startsWith("seg_${snap.segmentId}/")) {
                                    blk.copy(path = "$newPrefix/" + blk.path.removePrefix("seg_${snap.segmentId}/"))
                                } else blk
                            })
                        }
                    } else snap.chapters
                } else {
                    // Legacy images stored directly under book dir (e.g. images/1.png or pdf-images/1.jpg)
                    val legacyImages = snap.chapters.flatMap { it.blocks }
                        .filterIsInstance<BookParser.StructuredBlock.Image>()
                        .map { it.path }
                        .filter { it.isNotBlank() && !it.startsWith("seg_") }
                    if (legacyImages.isNotEmpty()) {
                        for (rel in legacyImages) {
                            val srcImg = File(upgradedSrc.dir, rel)
                            if (srcImg.isFile) {
                                val dstImg = File(upgradedDst.dir, "$newPrefix/$rel")
                                copies += {
                                    dstImg.parentFile?.mkdirs()
                                    srcImg.copyTo(dstImg, overwrite = true)
                                }
                            }
                        }
                        BookSegmentMerger.rewriteImagePrefix(snap.chapters, newPrefix)
                    } else snap.chapters
                }

                val copiedSnap = snap.copy(segmentId = newSegId, chapters = rewrittenChapters)
                copies += { atomicJson(File(dstSegDir, "$newSegId.json"), copiedSnap.toJson()) }
                addedSnapshots += copiedSnap
            }

            val allSnapshots = loadSnapshotsLocked(upgradedDst.dir, upgradedDst.segments) + addedSnapshots
            if (addedSnapshots.isEmpty()) return@synchronized upgradedDst
            val author = upgradedDst.author.ifBlank { sources.firstOrNull { it.author.isNotBlank() }?.author.orEmpty() }
            rematerializeLocked(upgradedDst.copy(author = author), allSnapshots) {
                copies.forEach { it() }
            }.first
        }
    }

    suspend fun renameBook(bookId: String, newTitle: String): Book = withContext(io) {
        synchronized(BookStore) {
            val cleanTitle = newTitle.trim()
            require(cleanTitle.isNotEmpty()) { "书名不能为空" }
            val folder = File(BookStore.root, bookId)
            val book = parseBookFolder(folder) ?: error("书籍不存在")
            val metaFile = File(folder, "meta.json")
            val meta = JSONObject(metaFile.readText())
            val newSeriesKey = SeriesTitleParser.seriesKeyFromTitle(cleanTitle)
            meta.put("title", cleanTitle)
            meta.put("seriesKey", newSeriesKey)
            atomicJson(metaFile, meta)
            book.copy(title = cleanTitle, seriesKey = newSeriesKey)
        }
    }

    suspend fun reorganizeBook(bookId: String): ReorganizeBookResult = withContext(io) {
        synchronized(BookStore) {
            val folder = File(BookStore.root, bookId)
            val book = parseBookFolder(folder) ?: error("书籍不存在")
            val beforeChapters = book.chapters.size
            checkDefaultDirectory(book)
            val upgraded = ensureLegacySegmentLocked(book)
            val snapshots = loadSnapshotsLocked(upgraded.dir, upgraded.segments)
            if (snapshots.isEmpty()) {
                return@synchronized ReorganizeBookResult(
                    book = upgraded,
                    beforeChapters = beforeChapters,
                    afterChapters = upgraded.chapters.size,
                    absorbedChapters = 0
                )
            }
            val reorganized = snapshots.map { snap ->
                val updatedChapters = BookSegmentMerger.reorganizeSnapshotChapters(snap.chapters)
                if (updatedChapters != snap.chapters) {
                    val nextSnap = snap.copy(chapters = updatedChapters)
                    nextSnap
                } else {
                    snap
                }
            }
            val changes = reorganized.filterIndexed { i, snap -> snap != snapshots[i] }
            val (rebuilt, _) = rematerializeLocked(book = upgraded, snapshots = reorganized, changes = changes)
            val afterChapters = rebuilt.chapters.size
            ReorganizeBookResult(
                book = rebuilt,
                beforeChapters = beforeChapters,
                afterChapters = afterChapters,
                absorbedChapters = (beforeChapters - afterChapters).coerceAtLeast(0)
            )
        }
    }

    /**
     * 保存用户自定义章节排序、重命名与删废章：
     * - 先保护原始 segments 分段快照不被破坏，确保随时可「恢复默认顺序」；
     * - 原子重建物化 source.txt 与 meta.json，并精准重映射阅读进度（保留原章进度或安全落到邻近保留章首）。
     */
    suspend fun applyChapterEdits(
        bookId: String,
        edits: List<ChapterEditItem>
    ): ChapterEditResult = withContext(io) {
        synchronized(BookStore) {
            require(edits.isNotEmpty()) { "至少需要保留 1 个章节" }
            val folder = File(BookStore.root, bookId)
            val book = parseBookFolder(folder) ?: error("书籍不存在")
            val upgraded = ensureLegacySegmentLocked(book)
            val currentStructured = BookParser.extractStructuredChapters(
                upgraded.source(),
                upgraded.chapters,
                upgraded.blocks
            )
            require(currentStructured.isNotEmpty()) { "书籍暂无可编辑章节" }
            val seenOrig = HashSet<Int>(edits.size)
            val validatedEdits = edits.filter { item ->
                item.originalIndex in currentStructured.indices && seenOrig.add(item.originalIndex)
            }
            require(validatedEdits.isNotEmpty()) { "至少需要保留 1 个有效章节" }

            val updatedChapters = validatedEdits.map { edit ->
                val src = currentStructured[edit.originalIndex]
                val cleanTitle = edit.title.trim().ifBlank { src.title }
                src.copy(title = cleanTitle)
            }
            val oldToNewMap = buildChapterRemap(currentStructured.size, validatedEdits)
            rewrite(upgraded.dir, emptyList()) { stage ->
                val parsed = BookParser.writeStructured(
                    chaptersSpec = updatedChapters,
                    fallbackTitle = upgraded.title,
                    destination = stage,
                    maxBytes = BookParser.MAX_MERGED_BODY_BYTES
                )

                installSource(stage, upgraded.dir)
                val remappedTarget = resolveRemappedCurrentChapter(
                    oldChapterIndex = upgraded.chapterIndex,
                    originalCount = currentStructured.size,
                    edits = validatedEdits
                )
                val newChIdx = remappedTarget.chapterIndex.coerceIn(0, parsed.chapters.lastIndex.coerceAtLeast(0))
                val newChBlocks = parsed.blocks.filter { it.chapter == newChIdx }

                val metaFile = File(upgraded.dir, "meta.json")
                val existingMeta = if (metaFile.isFile) JSONObject(metaFile.readText()) else JSONObject()
                val progressObj = existingMeta.optJSONObject("progress") ?: JSONObject()
                val hasLocalProgress = upgraded.lastReadAt > 0L || upgraded.chapterIndex > 0 || upgraded.scroll > 0 || upgraded.anchor.isNotBlank()
                if (hasLocalProgress) {
                    val newScroll = if (remappedTarget.preservedExactChapter) {
                        upgraded.scroll.coerceIn(0, newChBlocks.lastIndex.coerceAtLeast(0))
                    } else {
                        0
                    }
                    val newOffset = if (remappedTarget.preservedExactChapter) upgraded.offset.coerceAtLeast(0) else 0
                    val newCharOffset = if (remappedTarget.preservedExactChapter) upgraded.charOffset.coerceAtLeast(0) else 0
                    val newAnchor = if (remappedTarget.preservedExactChapter) upgraded.anchor else ""
                    val newPercent = computeChapterProgressPercent(parsed.chapters, newChBlocks, newChIdx, newScroll)
                    progressObj
                        .put("chapterIndex", newChIdx)
                        .put("scroll", newScroll)
                        .put("offset", newOffset)
                        .put("charOffset", newCharOffset)
                        .put("anchor", newAnchor)
                        .put("percent", newPercent)
                }

                writeFullMetaLocked(
                    folder = upgraded.dir,
                    parsed = parsed,
                    title = upgraded.title,
                    format = upgraded.format,
                    sourceName = upgraded.sourceName,
                    progress = progressObj,
                    pdfPipelineVersion = upgraded.pdfPipelineVersion,
                    contentSha256 = upgraded.contentSha256,
                    remoteBookId = upgraded.remoteBookId,
                    seriesKey = upgraded.seriesKey.ifBlank { SeriesTitleParser.seriesKeyFromTitle(upgraded.title) },
                    segments = upgraded.segments,
                    author = upgraded.author,
                    pinnedAt = upgraded.pinnedAt,
                    shelfIds = upgraded.shelfIds,
                    finished = upgraded.finished,
                    customCover = upgraded.customCover,
                    customCoverUpdatedAt = upgraded.customCoverUpdatedAt,
                    createdAt = upgraded.createdAt.takeIf { it > 0L } ?: System.currentTimeMillis(),
                    customChapterOrder = true
                )
            }
            val refreshed = parseBookFolder(upgraded.dir) ?: error("保存目录编辑失败")
            ChapterEditResult(
                book = refreshed,
                oldToNewChapterMap = oldToNewMap,
                newTitlesByNewIndex = refreshed.chapters.associate { it.index to it.title }
            )
        }
    }

    /**
     * 基于原始 segments 分段快照重建默认合并顺序（同时可找回之前删除的章节），清除 customChapterOrder 标记。
     */
    suspend fun resetChaptersToDefault(bookId: String): ChapterEditResult = withContext(io) {
        synchronized(BookStore) {
            val folder = File(BookStore.root, bookId)
            val book = parseBookFolder(folder) ?: error("书籍不存在")
            val upgraded = ensureLegacySegmentLocked(book)
            val oldStructured = runCatching {
                BookParser.extractStructuredChapters(upgraded.source(), upgraded.chapters, upgraded.blocks)
            }.getOrDefault(emptyList())
            val oldHashes = oldStructured.map { BookSegmentMerger.chapterContentHash(it) }
            val oldBodyHashes = oldStructured.map { BookSegmentMerger.chapterBodyHash(it) }
            val oldTitles = upgraded.chapters.map { it.title.trim() }

            val snapshots = loadSnapshotsLocked(upgraded.dir, upgraded.segments)
            require(snapshots.isNotEmpty()) { "未找到原始分段快照，无法恢复默认顺序" }
            val (rebuiltRaw, _) = rematerializeLocked(
                book = upgraded.copy(customChapterOrder = false),
                explicitReset = true,
                snapshots = snapshots
            )
            val newStructured = runCatching {
                BookParser.extractStructuredChapters(rebuiltRaw.source(), rebuiltRaw.chapters, rebuiltRaw.blocks)
            }.getOrDefault(emptyList())
            val newHashes = newStructured.map { BookSegmentMerger.chapterContentHash(it) }
            val newBodyHashes = newStructured.map { BookSegmentMerger.chapterBodyHash(it) }
            val newTitles = rebuiltRaw.chapters.map { it.title.trim() }

            val usedNew = HashSet<Int>()
            val oldToNewMap = LinkedHashMap<Int, Int>(oldTitles.size)
            for (oldIdx in oldTitles.indices) {
                var matched = -1
                val oldHash = oldHashes.getOrNull(oldIdx)
                if (oldHash != null) {
                    matched = newHashes.indices.firstOrNull { it !in usedNew && newHashes[it] == oldHash } ?: -1
                }
                if (matched < 0) {
                    val oldBody = oldBodyHashes.getOrNull(oldIdx)
                    if (oldBody != null) {
                        matched = newBodyHashes.indices.firstOrNull { it !in usedNew && newBodyHashes[it] == oldBody } ?: -1
                    }
                }
                if (matched < 0) {
                    val t = oldTitles[oldIdx]
                    if (t.isNotEmpty()) {
                        matched = newTitles.indices.firstOrNull { it !in usedNew && newTitles[it] == t } ?: -1
                    }
                }
                if (matched >= 0) usedNew += matched
                oldToNewMap[oldIdx] = matched
            }

            // 若当前阅读章曾被重命名，rematerializeLocked 仅按旧标题可能无法对齐，这里按正文哈希映射精确修正阅读进度
            var rebuilt = rebuiltRaw
            val mappedCurrent = oldToNewMap[upgraded.chapterIndex]
            val hasLocalProgress = upgraded.lastReadAt > 0L || upgraded.chapterIndex > 0 || upgraded.scroll > 0 || upgraded.anchor.isNotBlank()
            if (hasLocalProgress && mappedCurrent != null && mappedCurrent in rebuilt.chapters.indices && mappedCurrent != rebuilt.chapterIndex) {
                val chBlocks = rebuilt.blocks.filter { it.chapter == mappedCurrent }
                val newScroll = upgraded.scroll.coerceIn(0, chBlocks.lastIndex.coerceAtLeast(0))
                val newPercent = computeChapterProgressPercent(rebuilt.chapters, chBlocks, mappedCurrent, newScroll)
                val metaFile = File(rebuilt.dir, "meta.json")
                if (metaFile.isFile) {
                    val meta = JSONObject(metaFile.readText())
                    val progressObj = meta.optJSONObject("progress") ?: JSONObject()
                    progressObj
                        .put("chapterIndex", mappedCurrent)
                        .put("scroll", newScroll)
                        .put("offset", upgraded.offset.coerceAtLeast(0))
                        .put("charOffset", upgraded.charOffset.coerceAtLeast(0))
                        .put("anchor", upgraded.anchor)
                        .put("percent", newPercent)
                    meta.put("progress", progressObj)
                    atomicJson(metaFile, meta)
                    rebuilt = parseBookFolder(rebuilt.dir) ?: rebuilt
                }
            }

            ChapterEditResult(
                book = rebuilt,
                oldToNewChapterMap = oldToNewMap,
                newTitlesByNewIndex = rebuilt.chapters.associate { it.index to it.title }
            )
        }
    }

    private fun computeChapterProgressPercent(
        chapters: List<Chapter>,
        chapterBlocks: List<Block>,
        chapterIndex: Int,
        scroll: Int
    ): Float {
        if (chapters.isEmpty()) return 0f
        val safeCh = chapterIndex.coerceIn(0, chapters.lastIndex)
        val totalSpan = chapters.sumOf { (it.end - it.start).coerceAtLeast(1L) }.coerceAtLeast(1L)
        var completedSpan = 0L
        for (i in 0 until safeCh) {
            completedSpan += (chapters[i].end - chapters[i].start).coerceAtLeast(1L)
        }
        val curCh = chapters[safeCh]
        val inChSpan = if (chapterBlocks.isNotEmpty()) {
            val safeBlk = scroll.coerceIn(0, chapterBlocks.lastIndex)
            (chapterBlocks[safeBlk].start - curCh.start).coerceIn(0L, (curCh.end - curCh.start).coerceAtLeast(1L))
        } else 0L
        return ((completedSpan + inChSpan).toFloat() / totalSpan.toFloat()).coerceIn(0f, 1f)
    }

    suspend fun commit(
        staging: File,
        parsed: ParsedBook,
        title: String,
        format: String,
        sourceName: String,
        progress: JSONObject? = null,
        bodyName: String? = null,
        pdfPipelineVersion: Int = 1,
        contentSha256: String? = null,
        remoteBookId: String? = null,
        seriesKey: String? = null
    ): Book = withContext(io) {
        synchronized(BookStore) {
            val id = UUID.randomUUID().toString()
            val folder = File(BookStore.root, id)
            check(BookStore.root.isDirectory || BookStore.root.mkdirs()) { "无法创建书库目录" }
            check(staging.renameTo(folder)) { "无法保存书籍，请检查本机空间" }
            try {
                val body = bodyName?.let { name -> File(folder, name).takeIf { it.isFile && it.name != "source.txt" } }
                body?.delete()
                val effectiveSeriesKey = seriesKey?.takeIf { it.isNotBlank() } ?: SeriesTitleParser.seriesKeyFromTitle(title)
                val segId = UUID.randomUUID().toString().replace("-", "").take(12)
                val structuredChapters = BookParser.extractStructuredChapters(
                    File(folder, "source.txt"),
                    parsed.chapters,
                    parsed.blocks
                )
                val snap = SegmentSnapshot(
                    segmentId = segId,
                    sourceName = sourceName,
                    format = format,
                    sha256 = contentSha256.orEmpty(),
                    remoteBookId = remoteBookId,
                    importedAt = System.currentTimeMillis(),
                    segmentLabel = SeriesTitleParser.parseFileName(sourceName).segmentLabel,
                    chapters = structuredChapters
                )
                val segDir = File(folder, "segments").apply { mkdirs() }
                atomicJson(File(segDir, "$segId.json"), snap.toJson())

                writeFullMetaLocked(
                    folder = folder,
                    parsed = parsed,
                    title = title,
                    format = format,
                    sourceName = sourceName,
                    progress = progress ?: JSONObject(),
                    pdfPipelineVersion = pdfPipelineVersion,
                    contentSha256 = contentSha256,
                    remoteBookId = remoteBookId,
                    seriesKey = effectiveSeriesKey,
                    segments = listOf(snapshotToMeta(snap))
                )
                parseBookFolder(folder) ?: error("保存书籍失败")
            } catch (failure: Throwable) {
                folder.deleteRecursively()
                throw failure
            }
        }
    }

    private fun ensureLegacySegmentLocked(book: Book): Book {
        require(book.online == null) { "在线或已关联的目录受保护，请先另存副本" }
        val segDir = File(book.dir, "segments")
        if (book.segments.isNotEmpty()) {
            check(book.segments.all { File(segDir, "${it.id}.json").isFile }) { "书籍分段快照缺失，无法编辑" }
            return book
        }
        val legacyChapters = BookParser.extractStructuredChapters(book.source(), book.chapters, book.blocks)
        val snap = SegmentSnapshot(
            segmentId = "legacy",
            sourceName = book.sourceName,
            format = book.format,
            sha256 = book.contentSha256.orEmpty(),
            remoteBookId = book.remoteBookId,
            importedAt = book.createdAt.takeIf { it > 0L } ?: System.currentTimeMillis(),
            segmentLabel = SeriesTitleParser.parseFileName(book.sourceName).segmentLabel,
            chapters = legacyChapters
        )
        segDir.mkdirs()
        atomicJson(File(segDir, "legacy.json"), snap.toJson())
        val segMeta = snapshotToMeta(snap)
        val metaFile = File(book.dir, "meta.json")
        if (metaFile.isFile) {
            val meta = JSONObject(metaFile.readText())
            val effectiveKey = book.seriesKey.ifBlank { SeriesTitleParser.seriesKeyFromTitle(book.title) }
            meta.put("seriesKey", effectiveKey)
            meta.put("segments", JSONArray().apply { put(segMeta.toJson()) })
            atomicJson(metaFile, meta)
            return book.copy(seriesKey = effectiveKey, segments = listOf(segMeta))
        }
        return book.copy(segments = listOf(segMeta))
    }

    private fun loadSnapshotsLocked(folder: File, metas: List<SegmentMeta>): List<SegmentSnapshot> {
        val segDir = File(folder, "segments")
        return metas.map { meta ->
            val f = File(segDir, "${meta.id}.json")
            val snapshot = try {
                SegmentSnapshot.fromJson(JSONObject(f.readText()))
            } catch (e: org.json.JSONException) {
                throw IOException("无法读取分段快照：${meta.sourceName}", e)
            }
            check(snapshot.segmentId == meta.id && snapshot.chapters.isNotEmpty()) { "分段快照与书籍目录不符" }
            snapshot
        }
    }

    private fun checkDefaultDirectory(book: Book) {
        require(book.online == null) { "在线或已关联的目录受保护，请先另存副本" }
        check(!book.customChapterOrder) { "《${book.title}》有自定义目录，请先在目录编辑中恢复默认顺序再操作" }
    }

    private fun checkAnnotations(book: Book, stage: File, parsed: ParsedBook, explicitReset: Boolean) {
        val file = File(book.dir, "annotations.json")
        if (!file.isFile) return
        val data = JSONObject(file.readText())
        val old by lazy { BookParser.extractStructuredChapters(book.source(), book.chapters, book.blocks) }
        val next by lazy { BookParser.extractStructuredChapters(File(stage, "source.txt"), parsed.chapters, parsed.blocks) }
        // Explicit reset uses the existing chapter remapper. Only accept unique, exact bodies.
        val oldCounts by lazy { old.groupingBy { it.blocks }.eachCount() }
        val newCounts by lazy { next.groupingBy { it.blocks }.eachCount() }
        val checked = mutableSetOf<Int>()
        for (key in listOf("bookmarks", "highlights")) {
            if (!data.has(key)) continue
            val entries = data.getJSONArray(key)
            for (i in 0 until entries.length()) {
                val item = entries.getJSONObject(i)
                val ch = item.getInt("chapterIndex")
                val block = item.getInt("localBlockIndex")
                check(ch in old.indices && block in old[ch].blocks.indices &&
                    (!checked.add(ch) || if (explicitReset) {
                        oldCounts[old[ch].blocks] == 1 && newCounts[old[ch].blocks] == 1
                    } else old[ch] == next.getOrNull(ch))) {
                    "无法确认书签、划线或笔记的位置，已停止重建并保留原书"
                }
            }
        }
    }

    // Old source is the commit marker. Restore it last so interrupted recovery is repeatable.
    private fun moveFile(from: File, to: File) {
        Files.move(from.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }

    private fun recoverRewrite(folder: File) {
        val stage = File(BookStore.root, ".rewrite-v21/${folder.name}")
        if (!stage.isDirectory) return
        val old = File(stage, "previous.txt")
        if (old.exists()) {
            val backup = File(stage, "meta.json")
            if (backup.exists()) moveFile(backup, File(folder, "meta.json"))
            val segments = File(stage, "segments")
            if (segments.exists()) {
                val files = segments.listFiles() ?: throw IOException("无法恢复分段")
                files.forEach { moveFile(it, File(folder, "segments/${it.name}")) }
            }
            moveFile(old, File(folder, "source.txt"))
        }
        stage.deleteRecursively()
    }

    private fun installSource(stage: File, folder: File) {
        moveFile(File(folder, "source.txt"), File(stage, "previous.txt"))
        moveFile(File(stage, "source.txt"), File(folder, "source.txt"))
    }

    private fun rewrite(folder: File, changes: List<SegmentSnapshot>, write: (File) -> Unit) {
        val stage = File(BookStore.root, ".rewrite-v21/${folder.name}")
        check(stage.mkdirs()) { "无法准备重建，请检查剩余空间" }
        try {
            File(folder, "meta.json").copyTo(File(stage, "meta.json"))
            changes.forEach {
                val name = "segments/${it.segmentId}.json"
                File(folder, name).copyTo(File(stage, name))
            }
            write(stage)
            Files.delete(File(stage, "previous.txt").toPath())
        } catch (failure: IOException) {
            throw IOException("书籍写入失败，请检查剩余空间后重试", failure)
        } finally {
            recoverRewrite(folder)
        }
    }

    private fun rematerializeLocked(
        book: Book,
        snapshots: List<SegmentSnapshot>,
        titleOverride: String? = null,
        seriesKeyOverride: String? = null,
        initialProgress: JSONObject? = null,
        changes: List<SegmentSnapshot> = emptyList(),
        explicitReset: Boolean = false,
        prepare: () -> Unit = {}
    ): Pair<Book, MergeStats> {
        val targetTitle = titleOverride?.takeIf { it.isNotBlank() } ?: book.title
        val targetSeriesKey = seriesKeyOverride?.takeIf { it.isNotBlank() }
            ?: book.seriesKey.ifBlank { SeriesTitleParser.seriesKeyFromTitle(targetTitle) }

        val merged = BookSegmentMerger.merge(snapshots, targetTitle)
        checkDefaultDirectory(book)
        rewrite(book.dir, changes) { stage ->
            val parsed = BookParser.writeStructured(
                chaptersSpec = merged.chapters,
                fallbackTitle = targetTitle,
                destination = stage,
                maxBytes = BookParser.MAX_MERGED_BODY_BYTES
            )

            checkAnnotations(book, stage, parsed, explicitReset)
            prepare()
            installSource(stage, book.dir)
            changes.forEach { atomicJson(File(book.dir, "segments/${it.segmentId}.json"), it.toJson()) }
            val oldChapterTitle = book.chapters.getOrNull(book.chapterIndex)?.title?.trim().orEmpty()
            val savedAnchor = book.anchor.trim()
            val (newChapterIndex, newScroll, newPercent) = realignProgress(
                source = book.source(),
                chapters = parsed.chapters,
                blocks = parsed.blocks,
                oldChapterTitle = oldChapterTitle,
                oldChapterIndex = book.chapterIndex,
                oldScroll = book.scroll,
                savedAnchor = savedAnchor
            )

            val metaFile = File(book.dir, "meta.json")
            val existingMeta = if (metaFile.isFile) JSONObject(metaFile.readText()) else JSONObject()
            val progressObj = existingMeta.optJSONObject("progress") ?: JSONObject()
            val hasLocalProgress = book.lastReadAt > 0L || book.chapterIndex > 0 || book.scroll > 0 || savedAnchor.isNotBlank()
            if (hasLocalProgress) {
                progressObj
                    .put("chapterIndex", newChapterIndex)
                    .put("scroll", newScroll)
                    .put("percent", newPercent)
            } else if (initialProgress != null && initialProgress.length() > 0) {
                val initIdx = initialProgress.optInt("chapterIndex", 0).coerceIn(0, parsed.chapters.lastIndex.coerceAtLeast(0))
                progressObj
                    .put("chapterIndex", initIdx)
                    .put("scroll", initialProgress.optInt("scroll", 0))
                    .put("offset", initialProgress.optInt("offset", 0))
                    .put("percent", initialProgress.optDouble("percent", 0.0))
                    .put("anchor", initialProgress.optString("anchor", ""))
                    .put("updatedAt", initialProgress.optLong("updatedAt", 0L))
            }

            val distinctFormats = snapshots.map { it.format }.distinct()
            val mergedFormat = if (distinctFormats.size == 1) distinctFormats.first() else "MIXED"
            val sortedMetas = snapshots.sortedBy { it.importedAt }.map { snapshotToMeta(it) }

            writeFullMetaLocked(
                folder = book.dir,
                parsed = parsed,
                title = targetTitle,
                format = mergedFormat,
                sourceName = sortedMetas.firstOrNull()?.sourceName ?: book.sourceName,
                progress = progressObj,
                pdfPipelineVersion = maxOf(book.pdfPipelineVersion, if (distinctFormats.contains("PDF")) 2 else 1),
                contentSha256 = sortedMetas.firstOrNull()?.sha256,
                remoteBookId = sortedMetas.firstOrNull()?.remoteBookId,
                seriesKey = targetSeriesKey,
                segments = sortedMetas,
                author = book.author,
                pinnedAt = book.pinnedAt,
                shelfIds = book.shelfIds,
                finished = book.finished,
                customCover = book.customCover,
                customCoverUpdatedAt = book.customCoverUpdatedAt,
                createdAt = book.createdAt.takeIf { it > 0L } ?: System.currentTimeMillis(),
                customChapterOrder = false, webOrigin = book.webOrigin
            )
        }
        val refreshed = parseBookFolder(book.dir) ?: error("重建物化书籍失败")
        return refreshed to merged.stats
    }

    private fun copyStagedImagesLocked(staged: StagedSegment, targetFolder: File) {
        if (staged.imageRelPaths.isEmpty()) return
        for (rel in staged.imageRelPaths) {
            val clean = rel.trimStart('/')
            if (clean.isEmpty()) continue
            val src = File(staged.stagingDir, clean)
            if (!src.isFile) continue
            val dstRel = if (clean.startsWith("seg_")) clean else "seg_${staged.segmentId}/$clean"
            val dst = File(targetFolder, dstRel)
            dst.parentFile?.mkdirs()
            src.copyTo(dst, overwrite = true)
        }
    }

    private fun copyStagedCoverLocked(staged: StagedSegment, targetFolder: File) {
        val coverRel = staged.coverRelPath?.trimStart('/')?.takeIf { it.isNotBlank() } ?: return
        val src = File(staged.stagingDir, coverRel)
        if (!src.isFile) return
        val dst = File(targetFolder, coverRel)
        dst.parentFile?.mkdirs()
        src.copyTo(dst, overwrite = true)
    }

    private fun writeFullMetaLocked(
        folder: File,
        parsed: ParsedBook,
        title: String,
        format: String,
        sourceName: String,
        progress: JSONObject,
        pdfPipelineVersion: Int,
        contentSha256: String?,
        remoteBookId: String?,
        seriesKey: String,
        segments: List<SegmentMeta>,
        author: String = "",
        pinnedAt: Long = 0L,
        shelfIds: List<String> = emptyList(),
        finished: Boolean = false,
        customCover: String? = null,
        customCoverUpdatedAt: Long = 0L,
        createdAt: Long = System.currentTimeMillis(),
        customChapterOrder: Boolean = false,
        webOrigin: String = ""
    ) {
        val candidates = parsed.images.toList()
        val missing = candidates.filter { !File(folder, it).isFile }
        val cover = listOf("cover.jpg", "cover.png", "cover.jpeg", "cover.webp")
            .firstOrNull { File(folder, it).isFile }
            ?: candidates.firstOrNull { File(folder, it).isFile }
        val bytes = folder.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        val segArr = JSONArray().apply { segments.forEach { put(it.toJson()) } }
        val meta = JSONObject()
            .put("title", title)
            .put("webOrigin", webOrigin)
            .put("format", format)
            .put("sourceName", sourceName)
            .put("images", JSONArray(candidates))
            .put("missingImages", JSONArray(missing))
            .put("cover", cover ?: "")
            .put("bytes", bytes)
            .put("createdAt", createdAt)
            .put("progress", progress)
            .put("pdfPipelineVersion", pdfPipelineVersion)
            .put("seriesKey", seriesKey)
            .put("segments", segArr)
            .put("author", author)
            .put("pinnedAt", pinnedAt)
            .put("shelfIds", JSONArray(shelfIds))
            .put("finished", finished)
        if (!customCover.isNullOrBlank()) {
            meta.put("customCover", customCover)
            if (customCoverUpdatedAt > 0L) meta.put("customCoverUpdatedAt", customCoverUpdatedAt)
        }
        if (customChapterOrder) {
            meta.put("customChapterOrder", true)
        }
        if (!contentSha256.isNullOrBlank()) meta.put("contentSha256", contentSha256)
        if (!remoteBookId.isNullOrBlank()) meta.put("remoteBookId", remoteBookId)
        writeIndex(meta, parsed)
        atomicJson(File(folder, "meta.json"), meta)
    }

    companion object {
        const val CUSTOM_COVER_FILE = "custom_cover.jpg"
        const val CUSTOM_COVER_SVG_FILE = "custom_cover.svg"
        const val MAX_CUSTOM_COVER_BYTES = 16 * 1024 * 1024
        const val MAX_COVER_DECODE_PIXELS = 16_000_000L
        const val MAX_COVER_DECODE_EDGE = 4096

        private val HEIF_AVIF_BRANDS = setOf("heic", "heix", "hevc", "hevx", "mif1", "msf1", "avif", "avis")

        internal fun resolveCustomCoverPayload(rawBytes: ByteArray, encoded: ByteArray?, sdkInt: Int): ByteArray =
            when {
                encoded != null -> encoded
                sdkInt == 0 -> rawBytes
                else -> throw IllegalArgumentException("封面图片损坏或无法解码")
            }

        internal fun computeCoverSampleSize(
            srcWidth: Int,
            srcHeight: Int,
            targetW: Int = 600,
            targetH: Int = 900,
            maxPixels: Long = MAX_COVER_DECODE_PIXELS,
            maxEdge: Int = MAX_COVER_DECODE_EDGE
        ): Int {
            if (srcWidth <= 0 || srcHeight <= 0) return 1
            var sample = 1
            while (srcWidth / (sample * 2) >= targetW && srcHeight / (sample * 2) >= targetH) {
                sample *= 2
            }
            while (
                (srcWidth / sample).toLong() * (srcHeight / sample).toLong() > maxPixels ||
                maxOf(srcWidth / sample, srcHeight / sample) > maxEdge
            ) {
                sample *= 2
            }
            return sample
        }

        internal fun isSupportedImageHeader(bytes: ByteArray): Boolean {
            // JPEG: FF D8 FF
            if (bytes.size >= 3 &&
                bytes[0] == 0xFF.toByte() &&
                bytes[1] == 0xD8.toByte() &&
                bytes[2] == 0xFF.toByte()
            ) return true
            // PNG: 89 50 4E 47 0D 0A 1A 0A
            if (bytes.size >= 8 &&
                bytes[0] == 0x89.toByte() &&
                bytes[1] == 0x50.toByte() &&
                bytes[2] == 0x4E.toByte() &&
                bytes[3] == 0x47.toByte() &&
                bytes[4] == 0x0D.toByte() &&
                bytes[5] == 0x0A.toByte() &&
                bytes[6] == 0x1A.toByte() &&
                bytes[7] == 0x0A.toByte()
            ) return true
            // GIF: GIF87a / GIF89a
            if (bytes.size >= 6 &&
                bytes[0] == 'G'.code.toByte() &&
                bytes[1] == 'I'.code.toByte() &&
                bytes[2] == 'F'.code.toByte() &&
                bytes[3] == '8'.code.toByte() &&
                (bytes[4] == '7'.code.toByte() || bytes[4] == '9'.code.toByte()) &&
                bytes[5] == 'a'.code.toByte()
            ) return true
            // WebP: RIFF....WEBP
            if (bytes.size >= 12 &&
                bytes[0] == 'R'.code.toByte() &&
                bytes[1] == 'I'.code.toByte() &&
                bytes[2] == 'F'.code.toByte() &&
                bytes[3] == 'F'.code.toByte() &&
                bytes[8] == 'W'.code.toByte() &&
                bytes[9] == 'E'.code.toByte() &&
                bytes[10] == 'B'.code.toByte() &&
                bytes[11] == 'P'.code.toByte()
            ) return true
            // BMP: BM + 14-byte file header
            if (bytes.size >= 14 &&
                bytes[0] == 'B'.code.toByte() &&
                bytes[1] == 'M'.code.toByte()
            ) return true
            // HEIF / HEIC / AVIF: ....ftyp<brand>
            if (bytes.size >= 12 &&
                bytes[4] == 'f'.code.toByte() &&
                bytes[5] == 't'.code.toByte() &&
                bytes[6] == 'y'.code.toByte() &&
                bytes[7] == 'p'.code.toByte()
            ) {
                val brand = String(bytes, 8, 4, Charsets.US_ASCII)
                if (brand in HEIF_AVIF_BRANDS) return true
            }
            return false
        }
    }

    private fun snapshotToMeta(snap: SegmentSnapshot): SegmentMeta = SegmentMeta(
        id = snap.segmentId,
        sourceName = snap.sourceName,
        format = snap.format,
        sha256 = snap.sha256,
        remoteBookId = snap.remoteBookId,
        importedAt = snap.importedAt,
        chapterCount = snap.chapters.size,
        firstChapterTitle = snap.chapters.firstOrNull()?.title.orEmpty(),
        lastChapterTitle = snap.chapters.lastOrNull()?.title.orEmpty()
    )

    private fun realignProgress(
        source: File,
        chapters: List<Chapter>,
        blocks: List<Block>,
        oldChapterTitle: String,
        oldChapterIndex: Int,
        oldScroll: Int,
        savedAnchor: String
    ): Triple<Int, Int, Float> {
        if (chapters.isEmpty()) return Triple(0, 0, 0f)
        var newChapterIndex = chapters.indexOfFirst {
            oldChapterTitle.isNotBlank() && it.title.trim() == oldChapterTitle
        }
        if (newChapterIndex < 0 && oldChapterTitle.isNotBlank()) {
            val oldNums = BookSegmentMerger.parseChapterNumbers(oldChapterTitle)
            if (oldNums.chapterNum != null) {
                newChapterIndex = chapters.indexOfFirst {
                    BookSegmentMerger.parseChapterNumbers(it.title) == oldNums
                }
            }
        }
        if (newChapterIndex < 0 && savedAnchor.isNotBlank()) {
            val matchedBlk = blocks.firstOrNull { blk ->
                runCatching { BookParser.readBlock(source, blk).trim().startsWith(savedAnchor) }.getOrDefault(false)
            }
            if (matchedBlk != null) newChapterIndex = matchedBlk.chapter
        }
        if (newChapterIndex < 0) {
            newChapterIndex = oldChapterIndex.coerceIn(0, chapters.lastIndex)
        }

        val chBlocks = blocks.filter { it.chapter == newChapterIndex }
        var newScroll = oldScroll.coerceIn(0, chBlocks.lastIndex.coerceAtLeast(0))
        if (savedAnchor.isNotBlank()) {
            val anchorIdx = chBlocks.indexOfFirst { blk ->
                runCatching { BookParser.readBlock(source, blk).trim().startsWith(savedAnchor) }.getOrDefault(false)
            }
            if (anchorIdx >= 0) newScroll = anchorIdx
        }

        val totalSpan = chapters.sumOf { (it.end - it.start).coerceAtLeast(1L) }.coerceAtLeast(1L)
        var completedSpan = 0L
        for (i in 0 until newChapterIndex) {
            completedSpan += (chapters[i].end - chapters[i].start).coerceAtLeast(1L)
        }
        val curCh = chapters.getOrNull(newChapterIndex)
        val inChSpan = if (curCh != null && chBlocks.isNotEmpty()) {
            (chBlocks[newScroll].start - curCh.start).coerceIn(0L, (curCh.end - curCh.start).coerceAtLeast(1L))
        } else 0L
        val newPercent = ((completedSpan + inChSpan).toFloat() / totalSpan.toFloat()).coerceIn(0f, 1f)
        return Triple(newChapterIndex, newScroll, newPercent)
    }

    private fun writeIndex(meta: JSONObject, index: ParsedBook) {
        val chapters = JSONArray()
        index.chapters.forEach { chapter ->
            chapters.put(
                JSONObject().put("index", chapter.index).put("title", chapter.title)
                    .put("start", chapter.start).put("end", chapter.end)
                    .put("blockStart", chapter.blockStart).put("blockEnd", chapter.blockEnd)
            )
        }
        val blocks = JSONArray()
        index.blocks.forEach { block ->
            blocks.put(
                JSONObject().put("index", block.index).put("chapter", block.chapter)
                    .put("start", block.start).put("end", block.end).put("kind", block.kind.name)
                    .put("imagePath", block.imagePath.orEmpty()).put("imageAlt", block.imageAlt.orEmpty())
            )
        }
        meta.put("chapters", chapters).put("blocks", blocks).put("parserVersion", BookParser.INDEX_VERSION)
    }

    private fun atomicJson(file: File, value: JSONObject) {
        val temp = File(file.parentFile, file.name + ".tmp")
        temp.writeText(value.toString())
        try {
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: IOException) {
            val backup = File(file.parentFile, file.name + ".bak")
            if (file.exists()) Files.move(file.toPath(), backup.toPath(), StandardCopyOption.REPLACE_EXISTING)
            try {
                Files.move(temp.toPath(), file.toPath())
            } catch (failure: Throwable) {
                if (backup.exists()) backup.copyTo(file, overwrite = true)
                throw failure
            }
            backup.delete()
        }
    }
}

enum class ImportStage(val label: String) {
    READING("读取"),
    PARSING("解析"),
    INDEXING("封面"),
    SAVING("落架")
}

data class ImportProgress(
    val fileIndex: Int,
    val totalFiles: Int,
    val fileName: String,
    val stage: ImportStage,
    val stageFraction: Float,
    val overallFraction: Float,
    val detail: String,
    val cancelling: Boolean = false
)

internal fun importFormat(name: String): String? = when {
    name.endsWith(".epub", true) -> "EPUB"
    name.endsWith(".pdf", true) -> "PDF"
    name.endsWith(".docx", true) -> "DOCX"
    name.endsWith(".md", true) || name.endsWith(".markdown", true) -> "MARKDOWN"
    name.endsWith(".txt", true) -> "TXT"
    name.endsWith(".zip", true) -> "ZIP"
    else -> null
}

class ImportRepository private constructor(
    private val repository: BookRepository,
    private val context: Context?
) {
    constructor(context: Context, repository: BookRepository) : this(repository, context)

    internal constructor(repository: BookRepository) : this(repository, null)

    private fun requireContext(): Context = requireNotNull(context) { "Android Context 未提供" }

    suspend fun stageUri(
        uri: android.net.Uri,
        preservePageLayout: Boolean = false,
        onProgress: (ImportStage, Float, String) -> Unit = { _, _, _ -> }
    ): StagedSegment = withContext(Dispatchers.IO) {
        val ctx = requireContext()
        runCatching { ctx.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        val name = queryName(uri)
        val expectedSize = querySize(uri)
        val format = importFormat(name) ?: error("仅支持 TXT / Markdown / EPUB / PDF / DOCX / ZIP 文件")
        val staging = File(ctx.cacheDir, "imports/${UUID.randomUUID()}")
        staging.mkdirs()
        try {
            onProgress(ImportStage.READING, 0.05f, "正在读取原文件…")
            val localFile = File(staging, "input.bin")
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(64 * 1024)
            var bytes = 0L
            var lastEmitBytes = 0L
            (ctx.contentResolver.openInputStream(uri) ?: error("无法读取所选文件")).use { input ->
                localFile.outputStream().use { output ->
                    while (true) {
                        coroutineContext.ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        bytes += count
                        if (format == "EPUB") require(bytes <= EpubImporter.MAX_INPUT_BYTES) { "EPUB 文件超过 100 MiB 限制" }
                        if (format == "PDF") require(bytes <= PdfImporter.MAX_INPUT_BYTES) { "PDF 文件超过 100 MiB 限制" }
                        if (format == "DOCX") require(bytes <= DocxImporter.MAX_INPUT_BYTES) { "DOCX 文件超过 100 MiB 限制" }
                        output.write(buffer, 0, count)
                        digest.update(buffer, 0, count)
                        if (bytes - lastEmitBytes >= 128 * 1024L) {
                            lastEmitBytes = bytes
                            val readFrac = if (expectedSize > 0L) {
                                (bytes.toFloat() / expectedSize.toFloat()).coerceIn(0.08f, 0.95f)
                            } else {
                                (0.15f + 0.75f * (1f - 1f / (1f + bytes / (512f * 1024f)))).coerceIn(0.15f, 0.92f)
                            }
                            onProgress(ImportStage.READING, readFrac, "正在读取原文件（${bytes / 1024} KB）…")
                        }
                    }
                }
            }
            onProgress(ImportStage.READING, 1f, "原文件读取完成")
            val sha = digest.digest().joinToString("") { "%02x".format(it) }
            val staged = parseLocalFileToStaged(
                localFile = localFile,
                staging = staging,
                displayName = name,
                preferredTitle = "",
                remoteFormat = format,
                contentSha256 = sha,
                remoteBookId = null,
                preservePageLayout = preservePageLayout,
                onProgress = onProgress
            )
            localFile.delete()
            staged
        } catch (failure: Throwable) {
            withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) { staging.deleteRecursively() }
            throw failure
        }
    }

    internal suspend fun stageFile(
        sourceFile: File,
        stagingParent: File,
        displayName: String = sourceFile.name,
        preservePageLayout: Boolean = false,
        onProgress: (ImportStage, Float, String) -> Unit = { _, _, _ -> }
    ): StagedSegment = withContext(Dispatchers.IO) {
        val format = importFormat(displayName) ?: error("仅支持 TXT / Markdown / EPUB / PDF / DOCX / ZIP 文件")
        val staging = File(stagingParent, "imports/${UUID.randomUUID()}")
        staging.mkdirs()
        try {
            onProgress(ImportStage.READING, 0.05f, "正在读取原文件…")
            val localFile = File(staging, "input.bin")
            val expectedSize = sourceFile.length().coerceAtLeast(1L)
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(64 * 1024)
            var bytes = 0L
            sourceFile.inputStream().use { input ->
                localFile.outputStream().use { output ->
                    while (true) {
                        coroutineContext.ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        bytes += count
                        if (format == "EPUB") require(bytes <= EpubImporter.MAX_INPUT_BYTES) { "EPUB 文件超过 100 MiB 限制" }
                        if (format == "PDF") require(bytes <= PdfImporter.MAX_INPUT_BYTES) { "PDF 文件超过 100 MiB 限制" }
                        if (format == "DOCX") require(bytes <= DocxImporter.MAX_INPUT_BYTES) { "DOCX 文件超过 100 MiB 限制" }
                        output.write(buffer, 0, count)
                        digest.update(buffer, 0, count)
                        val frac = (bytes.toFloat() / expectedSize.toFloat()).coerceIn(0.08f, 0.95f)
                        onProgress(ImportStage.READING, frac, "正在读取原文件（${bytes / 1024} KB）…")
                    }
                }
            }
            onProgress(ImportStage.READING, 1f, "原文件读取完成")
            val sha = digest.digest().joinToString("") { "%02x".format(it) }
            val staged = parseLocalFileToStaged(
                localFile = localFile,
                staging = staging,
                displayName = displayName,
                preferredTitle = "",
                remoteFormat = format,
                contentSha256 = sha,
                remoteBookId = null,
                preservePageLayout = preservePageLayout,
                onProgress = onProgress
            )
            localFile.delete()
            staged
        } catch (failure: Throwable) {
            withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) { staging.deleteRecursively() }
            throw failure
        }
    }

    suspend fun stageDownloadedFile(
        downloadedFile: File,
        displayName: String,
        preferredTitle: String,
        remoteFormat: String,
        contentSha256: String,
        remoteBookId: String?,
        preservePageLayout: Boolean = false
    ): StagedSegment = withContext(Dispatchers.IO) {
        val staging = File(requireContext().cacheDir, "imports/${UUID.randomUUID()}")
        staging.mkdirs()
        try {
            parseLocalFileToStaged(
                localFile = downloadedFile,
                staging = staging,
                displayName = displayName,
                preferredTitle = preferredTitle,
                remoteFormat = remoteFormat,
                contentSha256 = contentSha256,
                remoteBookId = remoteBookId,
                preservePageLayout = preservePageLayout
            )
        } catch (failure: Throwable) {
            withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) { staging.deleteRecursively() }
            throw failure
        }
    }

    private suspend fun parseLocalFileToStaged(
        localFile: File,
        staging: File,
        displayName: String,
        preferredTitle: String,
        remoteFormat: String,
        contentSha256: String,
        remoteBookId: String?,
        preservePageLayout: Boolean,
        onProgress: (ImportStage, Float, String) -> Unit = { _, _, _ -> }
    ): StagedSegment {
        coroutineContext.ensureActive()
        val fmt = remoteFormat.uppercase()
        var rawTitle = preferredTitle.ifBlank { displayName.substringBeforeLast('.') }
        var actualFormat = fmt
        var pdfPipe = 1
        var extractedAuthor = ""
        var extractedCoverRel: String? = null
        var epubMetaTitle = ""

        onProgress(ImportStage.PARSING, 0.12f, "正在解析 $fmt 章节结构…")
        val parsed: ParsedBook = if (fmt == "EPUB" || displayName.endsWith(".epub", true)) {
            require(localFile.length() <= EpubImporter.MAX_INPUT_BYTES) { "EPUB 文件超过 100 MiB 限制" }
            actualFormat = "EPUB"
            val epubResult = EpubImporter.extract(localFile, rawTitle, staging)
            extractedAuthor = epubResult.author
            extractedCoverRel = epubResult.coverPath
            if (preferredTitle.isBlank() && epubResult.title.isNotBlank()) {
                epubMetaTitle = epubResult.title
            }
            epubResult.parsedBook
        } else if (fmt == "ZIP" || displayName.endsWith(".zip", true)) {
            var body: File? = null
            var total = 0L
            var entries = 0
            java.util.zip.ZipInputStream(localFile.inputStream()).use { zip ->
                while (true) {
                    coroutineContext.ensureActive()
                    val entry = zip.nextEntry ?: break
                    entries++
                    require(entries <= 5000) { "ZIP 文件数量超过限制" }
                    val path = requireNotNull(safeZipPath(entry.name)) { "ZIP 含非法路径（绝对路径、盘符或 ../），已取消导入" }
                    val out = File(staging, path)
                    if (entry.isDirectory) { out.mkdirs(); zip.closeEntry(); continue }
                    require(out.canonicalPath.startsWith(staging.canonicalPath + File.separator)) { "非法 ZIP 路径" }
                    out.parentFile?.mkdirs()
                    var entryBytes = 0L
                    out.outputStream().use { target ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            coroutineContext.ensureActive()
                            val n = zip.read(buffer); if (n < 0) break
                            entryBytes += n
                            total += n
                            require(entryBytes <= BookParser.MAX_BODY_BYTES) { "ZIP 中的单个文件必须不超过 12 MiB：$path" }
                            require(total <= 512L * 1024 * 1024) { "ZIP 解压后超过 512 MB 限制" }
                            target.write(buffer, 0, n)
                        }
                    }
                    if (out.canonicalFile.parentFile == staging.canonicalFile && (path.endsWith(".txt", true) || path.endsWith(".md", true) || path.endsWith(".markdown", true))) {
                        require(body == null) { "ZIP 根目录必须且只能包含一个 TXT/Markdown 正文；images 可放在子目录" }
                        body = out
                    }
                    zip.closeEntry()
                }
            }
            onProgress(ImportStage.PARSING, 0.65f, "正在整理压缩包正文…")
            val source = body ?: error("ZIP 根目录未找到正文；请将 TXT/Markdown 置于根目录，images 保持相对目录")
            val sourceName = source.name
            actualFormat = if (sourceName.endsWith(".md", true) || sourceName.endsWith(".markdown", true)) "MARKDOWN" else "TXT"
            source.inputStream().use { BookParser.parse(it, sourceName, rawTitle, staging) }
                .also { source.delete() }
        } else if (fmt == "PDF" || displayName.endsWith(".pdf", true)) {
            require(localFile.length() <= PdfImporter.MAX_INPUT_BYTES) { "PDF 文件超过 100 MiB 限制" }
            actualFormat = "PDF"
            pdfPipe = 2
            val importContext = coroutineContext
            PdfImporter.import(
                context = requireContext(),
                file = localFile,
                title = rawTitle,
                staging = staging,
                preservePageLayout = preservePageLayout,
                onProgress = { done, total ->
                    if (total > 0) {
                        val frac = (0.15f + 0.80f * (done.toFloat() / total.toFloat())).coerceIn(0.15f, 0.95f)
                        onProgress(ImportStage.PARSING, frac, "正在解析 PDF 第 $done / $total 页…")
                    }
                },
                isCancelled = { !importContext.isActive }
            )
        } else if (fmt == "DOCX" || displayName.endsWith(".docx", true)) {
            require(localFile.length() <= DocxImporter.MAX_INPUT_BYTES) { "DOCX 文件超过 100 MiB 限制" }
            actualFormat = "DOCX"
            DocxImporter.import(localFile, rawTitle, staging)
        } else {
            actualFormat = if (fmt == "MARKDOWN" || displayName.endsWith(".md", true) || displayName.endsWith(".markdown", true)) "MARKDOWN" else "TXT"
            localFile.inputStream().use { BookParser.parse(it, displayName, rawTitle, staging) }
        }

        coroutineContext.ensureActive()
        onProgress(ImportStage.PARSING, 1f, "已解析 ${parsed.chapters.size} 章正文")
        onProgress(ImportStage.INDEXING, 0.25f, "正在索引封面与插图资源…")

        val initialParsedSeries = SeriesTitleParser.parseFileName(displayName)
        val parsedSeries = if (initialParsedSeries.segmentLabel.isBlank() && !initialParsedSeries.isPureSegmentName && epubMetaTitle.isNotBlank()) {
            rawTitle = epubMetaTitle
            SeriesTitleParser.parseFileName("$epubMetaTitle.epub")
        } else {
            initialParsedSeries
        }
        val segId = UUID.randomUUID().toString().replace("-", "").take(12)
        val extractedChapters = BookParser.extractStructuredChapters(File(staging, "source.txt"), parsed.chapters, parsed.blocks)
        val backfilled = BookSegmentMerger.backfillSingleChapterTitle(extractedChapters, rawTitle, parsedSeries.segmentLabel)
        val isolatedChapters = BookSegmentMerger.rewriteImagePrefix(backfilled, "seg_$segId")
        val snapshot = SegmentSnapshot(
            segmentId = segId,
            sourceName = displayName,
            format = actualFormat,
            sha256 = contentSha256,
            remoteBookId = remoteBookId,
            importedAt = System.currentTimeMillis(),
            segmentLabel = parsedSeries.segmentLabel,
            chapters = isolatedChapters
        )

        coroutineContext.ensureActive()
        val imgCount = parsed.images.size
        val indexDetail = when {
            extractedCoverRel != null && imgCount > 0 -> "已索引封面与 $imgCount 张插图"
            extractedCoverRel != null -> "已索引封面与目录"
            imgCount > 0 -> "已索引 $imgCount 张插图"
            else -> "已完成目录与封面索引"
        }
        onProgress(ImportStage.INDEXING, 1f, indexDetail)

        return StagedSegment(
            segmentId = segId,
            stagingDir = staging,
            snapshot = snapshot,
            parsedSeries = parsedSeries,
            rawTitle = rawTitle,
            format = actualFormat,
            sourceName = displayName,
            sha256 = contentSha256,
            remoteBookId = remoteBookId,
            imageRelPaths = parsed.images.toList(),
            pdfPipelineVersion = pdfPipe,
            author = extractedAuthor,
            coverRelPath = extractedCoverRel
        )
    }

    suspend fun importSingle(
        uri: android.net.Uri,
        preservePageLayout: Boolean = false,
        beforeCommit: suspend () -> Unit = {},
        onProgress: (ImportStage, Float, String) -> Unit = { _, _, _ -> }
    ): Book {
        val staged = stageUri(uri, preservePageLayout, onProgress)
        return commitStagedSegment(staged, beforeCommit, onProgress)
    }

    internal suspend fun importFile(
        sourceFile: File,
        stagingParent: File,
        displayName: String = sourceFile.name,
        preservePageLayout: Boolean = false,
        beforeCommit: suspend () -> Unit = {},
        onProgress: (ImportStage, Float, String) -> Unit = { _, _, _ -> }
    ): Book {
        val staged = stageFile(sourceFile, stagingParent, displayName, preservePageLayout, onProgress)
        return commitStagedSegment(staged, beforeCommit, onProgress)
    }

    private suspend fun commitStagedSegment(
        staged: StagedSegment,
        beforeCommit: suspend () -> Unit,
        onProgress: (ImportStage, Float, String) -> Unit
    ): Book = try {
        beforeCommit()
        coroutineContext.ensureActive()
        onProgress(ImportStage.SAVING, 0.3f, "正在装订写入书库…")
        val created = repository.createBookFromSegment(staged)
        onProgress(ImportStage.SAVING, 1f, "已完成装订入架")
        created
    } finally {
        withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) { staged.cleanup() }
    }

    suspend fun importZip(uri: android.net.Uri): Book = importSingle(uri, preservePageLayout = false)

    suspend fun importDownloadedFile(
        downloadedFile: File,
        displayName: String,
        preferredTitle: String,
        remoteFormat: String,
        contentSha256: String,
        remoteBookId: String?,
        initialProgress: JSONObject? = null,
        preservePageLayout: Boolean = false
    ): Book {
        val staged = stageDownloadedFile(
            downloadedFile = downloadedFile,
            displayName = displayName,
            preferredTitle = preferredTitle,
            remoteFormat = remoteFormat,
            contentSha256 = contentSha256,
            remoteBookId = remoteBookId,
            preservePageLayout = preservePageLayout
        )
        return try {
            repository.createBookFromSegment(staged, initialProgress = initialProgress)
        } finally {
            withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) { staged.cleanup() }
        }
    }

    private fun safeZipPath(name: String): String? {
        if (name.contains('\\') || name.contains('\u0000')) return null
        if (name.startsWith('/') || name.contains(':') || name.split('/').any { it == ".." }) return null
        return name.takeIf { it.isNotBlank() }
    }

    private fun queryName(uri: android.net.Uri): String {
        requireContext().contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) return it.getString(0) }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "未命名.txt"
    }

    internal fun queryDisplayName(uri: android.net.Uri): String = queryName(uri)

    private fun querySize(uri: android.net.Uri): Long = runCatching {
        requireContext().contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.SIZE), null, null, null)?.use {
            if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else -1L
        } ?: -1L
    }.getOrDefault(-1L)
}
