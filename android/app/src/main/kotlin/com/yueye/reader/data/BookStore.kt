package com.yueye.reader.data

import android.content.Context
import com.yueye.reader.core.Block
import com.yueye.reader.core.BookParser
import com.yueye.reader.core.Chapter
import com.yueye.reader.core.ParsedBook
import com.yueye.reader.core.PdfImporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

data class Book(
    val id: String, val title: String, val format: String, val sourceName: String,
    val chapters: List<Chapter>, val blocks: List<Block>, val images: Set<String>,
    val cover: String?, val missingImages: List<String>, val bytes: Long,
    val createdAt: Long, val lastReadAt: Long, val chapterIndex: Int,
    val percent: Float, val anchor: String, val scroll: Int, val offset: Int = 0,
    val parserVersion: Int = 1, val pdfPipelineVersion: Int = 1
) {
    val dir: File get() = File(File(BookStore.root, id), "source.txt").let { it.parentFile!! }
    val chapter: Chapter get() = chapters[chapterIndex.coerceIn(0, chapters.lastIndex)]
    fun source() = File(dir, "source.txt")
    fun imageFile(path: String) = File(dir, path)
}

object BookStore {
    lateinit var root: File
        private set
    fun init(context: Context) { root = File(context.filesDir, "books") }
}

class BookRepository(private val context: Context) {
    private val prefs = context.getSharedPreferences("reader", Context.MODE_PRIVATE)
    private val io = Dispatchers.IO

    init { BookStore.init(context) }

    private fun booksBlocking(): List<Book> = synchronized(this) {
        val root = BookStore.root
        if (!root.exists()) return emptyList()
        root.listFiles()?.filter { it.isDirectory }?.mapNotNull { folder ->
            runCatching {
                val meta = JSONObject(File(folder, "meta.json").readText())
                val chapters = meta.getJSONArray("chapters").let { a -> (0 until a.length()).map { Chapter(a.getJSONObject(it).getInt("index"), a.getJSONObject(it).getString("title"), a.getJSONObject(it).getLong("start"), a.getJSONObject(it).getLong("end"), a.getJSONObject(it).getInt("blockStart"), a.getJSONObject(it).getInt("blockEnd")) } }
                val blocks = meta.getJSONArray("blocks").let { a -> (0 until a.length()).map { val b = a.getJSONObject(it); Block(b.getInt("index"), b.getInt("chapter"), b.getLong("start"), b.getLong("end"), com.yueye.reader.core.BlockKind.valueOf(b.getString("kind")), b.optString("imagePath").takeIf { it.isNotBlank() }, b.optString("imageAlt").takeIf { it.isNotBlank() }) } }
                val images = meta.getJSONArray("images").let { a -> (0 until a.length()).map { a.getString(it) }.toSet() }
                val progress = JSONObject(meta.optJSONObject("progress")?.toString() ?: "{}")
                Book(folder.name, meta.getString("title"), meta.getString("format"), meta.getString("sourceName"), chapters, blocks, images, meta.optString("cover").takeIf { it.isNotBlank() }, meta.getJSONArray("missingImages").let { a -> (0 until a.length()).map { a.getString(it) } }, meta.getLong("bytes"), meta.getLong("createdAt"), progress.optLong("updatedAt"), progress.optInt("chapterIndex"), progress.optDouble("percent").toFloat(), progress.optString("anchor"), progress.optInt("scroll"), progress.optInt("offset"), meta.optInt("parserVersion", 1), meta.optInt("pdfPipelineVersion", 1))
            }.getOrNull()
        }?.sortedByDescending { it.lastReadAt } ?: emptyList()
    }

    suspend fun books(): List<Book> = withContext(io) { booksBlocking() }

    suspend fun book(id: String): Book? = withContext(io) {
        synchronized(this) {
            val book = booksBlocking().firstOrNull { it.id == id } ?: return@synchronized null
            if (book.parserVersion >= BookParser.INDEX_VERSION || book.format !in setOf("TXT", "MARKDOWN", "PDF")) {
                return@synchronized book
            }
            if (book.format == "PDF" && book.pdfPipelineVersion >= 2) {
                return@synchronized book
            }
            val index = try {
                BookParser.reindex(book.source(), book.title, markdown = book.format != "TXT")
            } catch (_: IOException) {
                return@synchronized book
            }
            val file = File(book.dir, "meta.json")
            val meta = JSONObject(file.readText())
            writeIndex(meta, index)
            try {
                atomicJson(file, meta)
            } catch (_: IOException) {
                // Use the repaired index for this session and retry on the next open.
            }
            book.copy(chapters = index.chapters, blocks = index.blocks, parserVersion = BookParser.INDEX_VERSION)
        }
    }
    suspend fun chapters(id: String) = book(id)?.chapters.orEmpty()
    suspend fun text(book: Book, block: Block): String = withContext(io) { BookParser.readBlock(book.source(), block) }

    suspend fun saveProgress(bookId: String, chapterIndex: Int, percent: Float, anchor: String, scroll: Int, offset: Int = 0) = withContext(io) {
        synchronized(this) {
            val folder = File(BookStore.root, bookId)
            val file = File(folder, "meta.json")
            check(file.isFile) { "书籍元数据不存在，无法保存阅读进度" }
            val meta = JSONObject(file.readText())
            val p = JSONObject().put("chapterIndex", chapterIndex).put("percent", percent).put("anchor", anchor.take(120)).put("scroll", scroll).put("offset", offset.coerceAtLeast(0)).put("updatedAt", System.currentTimeMillis())
            meta.put("progress", p)
            atomicJson(file, meta)
        }
        Unit
    }

    suspend fun delete(book: Book) = withContext(io) {
        synchronized(this) { book.dir.parentFile?.deleteRecursively() }
    }

    suspend fun commit(staging: File, parsed: ParsedBook, title: String, format: String, sourceName: String, progress: JSONObject? = null, bodyName: String? = null, pdfPipelineVersion: Int = 1): Book = withContext(io) {
        synchronized(this) {
            val id = UUID.randomUUID().toString()
            val folder = File(BookStore.root, id)
            check(BookStore.root.isDirectory || BookStore.root.mkdirs()) { "无法创建书库目录" }
            check(staging.renameTo(folder)) { "无法保存书籍，请检查本机空间" }
            try {
            // Remove the original UTF-8 body; source.txt now holds normalized UTF-16 and must stay.
            val body = bodyName?.let { name -> File(folder, name).takeIf { it.isFile && it.name != "source.txt" } }
            body?.delete()
            val candidates = parsed.images.toList()
            val missing = candidates.filter { !File(folder, it).isFile }
            val cover = listOf("cover.jpg", "cover.png", "cover.jpeg", "cover.webp").firstOrNull { File(folder, it).isFile } ?: candidates.firstOrNull { File(folder, it).isFile }
            val bytes = folder.walkTopDown().filter { it.isFile }.sumOf { it.length() }
            val missingArray = JSONArray(missing)
            val imageArray = JSONArray(candidates)
            val meta = JSONObject().put("title", title).put("format", format).put("sourceName", sourceName).put("images", imageArray).put("missingImages", missingArray).put("cover", cover ?: "").put("bytes", bytes).put("createdAt", System.currentTimeMillis()).put("progress", progress ?: JSONObject()).put("pdfPipelineVersion", pdfPipelineVersion)
            writeIndex(meta, parsed)
            atomicJson(File(folder, "meta.json"), meta)
            booksBlocking().first { it.id == id }
            } catch (failure: Throwable) {
                folder.deleteRecursively()
                throw failure
            }
        }
    }

    private fun writeIndex(meta: JSONObject, index: ParsedBook) {
        val chapters = JSONArray()
        index.chapters.forEach { chapter ->
            chapters.put(JSONObject().put("index", chapter.index).put("title", chapter.title)
                .put("start", chapter.start).put("end", chapter.end)
                .put("blockStart", chapter.blockStart).put("blockEnd", chapter.blockEnd))
        }
        val blocks = JSONArray()
        index.blocks.forEach { block ->
            blocks.put(JSONObject().put("index", block.index).put("chapter", block.chapter)
                .put("start", block.start).put("end", block.end).put("kind", block.kind.name)
                .put("imagePath", block.imagePath.orEmpty()).put("imageAlt", block.imageAlt.orEmpty()))
        }
        meta.put("chapters", chapters).put("blocks", blocks).put("parserVersion", BookParser.INDEX_VERSION)
    }

    private fun atomicJson(file: File, value: JSONObject) {
        val temp = File(file.parentFile, file.name + ".tmp")
        temp.writeText(value.toString())
        try {
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: java.io.IOException) {
            val backup = File(file.parentFile, file.name + ".bak")
            if (file.exists()) Files.move(file.toPath(), backup.toPath(), StandardCopyOption.REPLACE_EXISTING)
            try { Files.move(temp.toPath(), file.toPath()) } catch (failure: Throwable) { if (backup.exists()) backup.copyTo(file, overwrite = true); throw failure }
            backup.delete()
        }
    }
}

internal fun importFormat(name: String): String? = when {
    name.endsWith(".pdf", true) -> "PDF"
    name.endsWith(".md", true) || name.endsWith(".markdown", true) -> "MARKDOWN"
    name.endsWith(".txt", true) -> "TXT"
    else -> null
}

class ImportRepository(private val context: Context, private val repository: BookRepository) {
    suspend fun importSingle(uri: android.net.Uri, preservePageLayout: Boolean = false, beforeCommit: suspend () -> Unit = {}): Book = withContext(Dispatchers.IO) {
        runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        val name = queryName(uri)
        val format = importFormat(name) ?: error("仅支持 TXT / Markdown / PDF 文件")
        val staging = File(context.cacheDir, "imports/${UUID.randomUUID()}")
        staging.mkdirs()
        try {
            val title = name.substringBeforeLast('.')
            val parsed = if (format == "PDF") {
                val pdf = File(staging, "input.pdf")
                var bytes = 0L
                val buffer = ByteArray(64 * 1024)
                (context.contentResolver.openInputStream(uri) ?: error("无法读取所选文件")).use { input ->
                    pdf.outputStream().use { output ->
                        while (true) {
                            coroutineContext.ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            bytes += count
                            require(bytes <= PdfImporter.MAX_INPUT_BYTES) { "PDF 文件超过 100 MiB 限制" }
                            output.write(buffer, 0, count)
                        }
                    }
                }
                val importContext = coroutineContext
                PdfImporter.import(context, pdf, title, staging, preservePageLayout = preservePageLayout, isCancelled = { !importContext.isActive })
                    .also { pdf.delete() }
            } else {
                context.contentResolver.openInputStream(uri)?.use { input -> BookParser.parse(input, name, title, staging) } ?: error("无法读取所选文件")
            }
            beforeCommit()
            coroutineContext.ensureActive()
            repository.commit(staging, parsed, title, format, name, pdfPipelineVersion = if (format == "PDF") 2 else 1)
        } catch (failure: Throwable) {
            withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) { staging.deleteRecursively() }
            throw failure
        }
    }

    suspend fun importZip(uri: android.net.Uri): Book = withContext(Dispatchers.IO) {
        val name = queryName(uri)
        val staging = File(context.cacheDir, "imports/${UUID.randomUUID()}")
        staging.mkdirs()
        try {
            var body: File? = null
            var total = 0L
            var entries = 0
            java.util.zip.ZipInputStream(context.contentResolver.openInputStream(uri) ?: error("无法读取 ZIP")).use { zip ->
                while (true) {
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
            val source = body ?: error("ZIP 根目录未找到正文；请将 TXT/Markdown 置于根目录，images 保持相对目录")
            val sourceName = source.name
            val title = sourceName.substringBeforeLast('.')
            val parsed = source.inputStream().use { BookParser.parse(it, sourceName, title, staging) }
            repository.commit(staging, parsed, title, if (sourceName.endsWith(".md", true) || sourceName.endsWith(".markdown", true)) "MARKDOWN" else "TXT", name, bodyName = sourceName)
        } catch (failure: Throwable) {
            withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) { staging.deleteRecursively() }
            throw failure
        }
    }

    private fun safeZipPath(name: String): String? {
        if (name.contains('\\') || name.contains('\u0000')) return null
        if (name.startsWith('/') || name.contains(':') || name.split('/').any { it == ".." }) return null
        return name.takeIf { it.isNotBlank() }
    }

    private fun queryName(uri: android.net.Uri): String {
        context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) return it.getString(0) }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "未命名.txt"
    }
}
