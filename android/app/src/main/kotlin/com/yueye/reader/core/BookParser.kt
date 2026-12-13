package com.yueye.reader.core

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.io.SequenceInputStream
import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.file.Files
import java.nio.file.StandardCopyOption

data class Chapter(val index: Int, val title: String, val start: Long, val end: Long, val blockStart: Int, val blockEnd: Int)
enum class BlockKind { PARAGRAPH, HEADING, SUBHEADING, IMAGE, QUOTE, LIST_ITEM, RULE }
data class Block(val index: Int, val chapter: Int, val start: Long, val end: Long, val kind: BlockKind, val imagePath: String? = null, val imageAlt: String? = null)
data class ParsedBook(val chapters: List<Chapter>, val blocks: List<Block>, val images: Set<String>, val charset: String)

object BookParser {
    private val txtHeading = Regex("^第\\s*[0-9零〇一二三四五六七八九十百千万两]+\\s*[章回卷篇](?:\\s.*)?$")
    private val mdHeading = Regex("^(#{1,2})\\s+(.+?)\\s*#*\\s*$")
    private val mdSubheading = Regex("^(#{3,6})\\s+(.+?)\\s*#*\\s*$")
    private val mdListItem = Regex("^\\s*(?:[-*+]\\s+|\\d+[.、]\\s+)(.+)$")
    private val mdImage = Regex("^!\\[([^\\]]*)]\\(([^)]+)\\)\\s*$")
    private val htmlImage = Regex("""^<img\s+[^>]*src=["']([^"']+)["'][^>]*>$""", RegexOption.IGNORE_CASE)
    private val maxBlock = 24 * 1024

    fun detectEncoding(bytes: ByteArray): Charset {
        if (bytes.size >= 3 && bytes[0] == 0xef.toByte() && bytes[1] == 0xbb.toByte() && bytes[2] == 0xbf.toByte()) return Charsets.UTF_8
        if (bytes.size >= 2 && bytes[0] == 0xff.toByte() && bytes[1] == 0xfe.toByte()) return Charset.forName("UTF-16LE")
        if (bytes.size >= 2 && bytes[0] == 0xfe.toByte() && bytes[1] == 0xff.toByte()) return Charset.forName("UTF-16BE")
        return try {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(java.nio.ByteBuffer.wrap(bytes))
            Charsets.UTF_8
        } catch (_: java.nio.charset.CharacterCodingException) {
            // The 8 KiB sampling window can end inside a code point. Validate the
            // complete prefix without that at-most-three-byte suffix; short files
            // are complete inputs and must never receive this tolerance.
            val partial = bytes.size == 8192 && (1..3).any { skipped ->
                runCatching {
                    Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT)
                        .decode(java.nio.ByteBuffer.wrap(bytes, 0, bytes.size - skipped))
                }.isSuccess
            }
            if (partial) Charsets.UTF_8 else Charset.forName("GB18030")
        }
    }

    const val MAX_BODY_BYTES = 12L * 1024 * 1024
    const val MAX_MERGED_BODY_BYTES = 32L * 1024 * 1024
    const val INDEX_VERSION = 6

    data class StructuredChapter(val title: String, val blocks: List<StructuredBlock>)
    sealed class StructuredBlock {
        data class Paragraph(val text: String) : StructuredBlock()
        data class Subheading(val text: String) : StructuredBlock()
        data class ListItem(val text: String) : StructuredBlock()
        data class Image(val path: String, val alt: String) : StructuredBlock()
        data class Quote(val text: String) : StructuredBlock()
        data object Rule : StructuredBlock()
    }
    private class LimitedInput(private val input: InputStream) : InputStream() {
        var total = 0L
        override fun read(): Int { val b = input.read(); if (b >= 0) { total++; check(total <= MAX_BODY_BYTES) { "正文超过 12 MiB 单文件限制" } }; return b }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = input.read(b, off, len)
            if (n > 0) { total += n; check(total <= MAX_BODY_BYTES) { "正文超过 12 MiB 单文件限制" } }
            return n
        }
    }

    /** Streams/transcodes into a normalized UTF-16 source, returning only the index, never the whole book. */
    fun parse(rawInput: InputStream, sourceName: String, title: String, destination: File): ParsedBook {
        val input = LimitedInput(rawInput)
        val probe = ByteArray(8192)
        val count = input.read(probe)
        val charset = detectEncoding(if (count > 0) probe.copyOf(count) else byteArrayOf())
        val decoder = charset.newDecoder().onMalformedInput(CodingErrorAction.REPLACE).onUnmappableCharacter(CodingErrorAction.REPLACE)
        // Strip the input BOM ourselves so normalized offsets start at the first real character.
        val bomBytes = when {
            charset == Charset.forName("UTF-16LE") || charset == Charset.forName("UTF-16BE") -> 2
            count >= 3 && probe[0] == 0xef.toByte() && probe[1] == 0xbb.toByte() && probe[2] == 0xbf.toByte() -> 3
            else -> 0
        }
        val prefix = if (count > bomBytes) probe.copyOfRange(bomBytes.coerceAtMost(count), count) else byteArrayOf()
        // Never overwrite a ZIP body that happens to be named source.txt while it is open.
        val normalized = File.createTempFile("source-", ".tmp", destination)
        val probed = SequenceInputStream(ByteArrayInputStream(prefix), input)
        val text = InputStreamReader(probed, decoder)
        // Fixed-width UTF-16 allows positional block reads without scanning from the start.
        // Always normalize to BOM + little-endian UTF-16 so positional block reads
        // use one byte order, regardless of whether the source was LE or BE.
        Files.newOutputStream(normalized.toPath()).use { raw ->
            raw.write(byteArrayOf(0xff.toByte(), 0xfe.toByte()))
            OutputStreamWriter(raw, Charsets.UTF_16LE).use { out ->
                // Normalize CRLF/CR to LF so every indexed line consumes length + 1.
                java.io.PushbackReader(text, 1).use { reader ->
                    val line = StringBuilder()
                    while (true) {
                        val c = reader.read()
                        if (c < 0) { out.write(line.toString()); break }
                        if (c == '\n'.code || c == '\r'.code) {
                            out.write(line.toString())
                            out.write(10)
                            line.setLength(0)
                            if (c == '\r'.code) {
                                val next = reader.read()
                                if (next >= 0 && next != '\n'.code) reader.unread(next)
                            }
                        } else line.append(c.toChar())
                    }
                }
            }
        }
        if (normalized.length() > MAX_BODY_BYTES * 2L + 4L) throw IllegalStateException("正文超过 12 MiB 单文件限制")
        if (normalized.length() <= 2L) throw IllegalArgumentException("正文为空，未导入")
        val source = File(destination, "source.txt")
        Files.move(normalized.toPath(), source.toPath(), StandardCopyOption.REPLACE_EXISTING)
        val markdown = sourceName.endsWith(".md", true) || sourceName.endsWith(".markdown", true)
        return index(source, title.ifBlank { sourceName.substringBeforeLast('.') }, markdown, charset.name())
    }

    internal fun reindex(source: File, title: String, markdown: Boolean): ParsedBook =
        index(source, title, markdown, Charsets.UTF_16LE.name())

    /**
     * Writes pre-structured chapters/blocks directly into BOM + UTF-16LE source.txt
     * without Markdown escaping or duplicate HEADING blocks.
     */
    fun writeStructured(
        chaptersSpec: List<StructuredChapter>,
        fallbackTitle: String,
        destination: File,
        maxBytes: Long = MAX_BODY_BYTES
    ): ParsedBook {
        require(chaptersSpec.isNotEmpty()) { "正文为空，未导入" }
        val normalized = File.createTempFile("source-", ".tmp", destination)
        val chapters = mutableListOf<Chapter>()
        val blocks = mutableListOf<Block>()
        val images = linkedSetOf<String>()
        var position = 0L
        var utf8Bytes = 0L

        fun checkLimit(chunk: String) {
            utf8Bytes += chunk.toByteArray(Charsets.UTF_8).size + 1L
            check(utf8Bytes <= maxBytes) {
                if (maxBytes > MAX_BODY_BYTES) "合并后正文超过 32 MiB 上限" else "正文超过 12 MiB 单文件限制"
            }
        }

        try {
            Files.newOutputStream(normalized.toPath()).use { raw ->
                raw.write(byteArrayOf(0xff.toByte(), 0xfe.toByte()))
                OutputStreamWriter(raw, Charsets.UTF_16LE).use { out ->
                    for (spec in chaptersSpec) {
                        val chapterIndex = chapters.size
                        val chapterStart = position
                        val blockStart = blocks.size
                        for (block in spec.blocks) {
                            when (block) {
                                is StructuredBlock.Paragraph,
                                is StructuredBlock.Quote,
                                is StructuredBlock.Subheading,
                                is StructuredBlock.ListItem -> {
                                    val kind = when (block) {
                                        is StructuredBlock.Quote -> BlockKind.QUOTE
                                        is StructuredBlock.Subheading -> BlockKind.SUBHEADING
                                        is StructuredBlock.ListItem -> BlockKind.LIST_ITEM
                                        else -> BlockKind.PARAGRAPH
                                    }
                                    val rawText = when (block) {
                                        is StructuredBlock.Paragraph -> block.text
                                        is StructuredBlock.Quote -> block.text
                                        is StructuredBlock.Subheading -> block.text
                                        is StructuredBlock.ListItem -> block.text
                                        else -> ""
                                    }.replace("\r\n", "\n").replace('\r', '\n').trim('\n')
                                    if (rawText.isBlank()) continue
                                    var offset = 0
                                    while (offset < rawText.length) {
                                        var end = (offset + maxBlock).coerceAtMost(rawText.length)
                                        if (end < rawText.length) {
                                            val preferred = rawText.indexOf('\n', (end - 1024).coerceAtLeast(offset))
                                            if (preferred in (end - 1024).coerceAtLeast(offset)..end) end = preferred
                                            if (end > offset && end < rawText.length &&
                                                Character.isHighSurrogate(rawText[end - 1]) &&
                                                Character.isLowSurrogate(rawText[end])
                                            ) {
                                                end--
                                            }
                                        }
                                        val chunk = rawText.substring(offset, end)
                                        if (chunk.isNotBlank()) {
                                            checkLimit(chunk)
                                            out.write(chunk)
                                            out.write(10)
                                            blocks += Block(blocks.size, chapterIndex, position, position + chunk.length, kind)
                                            position += chunk.length + 1L
                                        }
                                        offset = end
                                    }
                                }
                                is StructuredBlock.Image -> {
                                    val safePath = normalizeRelativeImage(block.path) ?: continue
                                    val marker = block.alt.replace("\r\n", " ").replace('\r', ' ').replace('\n', ' ').trim().ifBlank { "插图" }
                                    checkLimit(marker)
                                    out.write(marker)
                                    out.write(10)
                                    images += safePath
                                    blocks += Block(
                                        index = blocks.size,
                                        chapter = chapterIndex,
                                        start = position,
                                        end = position + marker.length,
                                        kind = BlockKind.IMAGE,
                                        imagePath = safePath,
                                        imageAlt = marker
                                    )
                                    position += marker.length + 1L
                                }
                                StructuredBlock.Rule -> {
                                    checkLimit("---")
                                    out.write("---\n")
                                    blocks += Block(blocks.size, chapterIndex, position, position + 3L, BlockKind.RULE)
                                    position += 4L
                                }
                            }
                        }
                        chapters += Chapter(
                            index = chapterIndex,
                            title = spec.title.trim().ifBlank { fallbackTitle },
                            start = chapterStart,
                            end = position,
                            blockStart = blockStart,
                            blockEnd = blocks.size
                        )
                    }
                }
            }
            if (position <= 0L || blocks.isEmpty()) throw IllegalArgumentException("正文为空，未导入")
            val source = File(destination, "source.txt")
            Files.move(normalized.toPath(), source.toPath(), StandardCopyOption.REPLACE_EXISTING)
            return ParsedBook(chapters, blocks, images, Charsets.UTF_16LE.name())
        } catch (failure: Throwable) {
            normalized.delete()
            throw failure
        }
    }

    private fun index(source: File, title: String, markdown: Boolean, charset: String): ParsedBook {
        val chapters = mutableListOf<Chapter>()
        val blocks = mutableListOf<Block>()
        val images = linkedSetOf<String>()
        var position = 0L
        var currentStart = 0L
        var currentTitle = title
        var blockStart = 0
        var pendingText = StringBuilder()
        var pendingKind = BlockKind.PARAGRAPH
        var pendingAt = 0L
        var hasHeading = false

        fun flushText(keepTrailingBreak: Boolean = false) {
            if (pendingText.isBlank()) { pendingText.setLength(0); return }
            val text = pendingText.toString().let { if (keepTrailingBreak) it else it.trimEnd('\n') }
            var split = if (text.length > maxBlock) {
                // Prefer a nearby paragraph boundary; never split a surrogate pair.
                text.indexOf('\n', maxBlock - 1024).takeIf { it in (maxBlock - 1024)..maxBlock } ?: maxBlock
            } else text.length
            if (split > 0 && split < text.length && Character.isHighSurrogate(text[split - 1]) && Character.isLowSurrogate(text[split])) split--
            // Keep offsets equal to normalized source positions, even for whitespace.
            val raw = text.substring(0, split).trim('\n')
            if (raw.isNotBlank()) blocks += Block(blocks.size, chapters.size, pendingAt, pendingAt + split, pendingKind)
            pendingText.delete(0, split)
            pendingAt += split
            if (pendingText.isNotBlank()) flushText(keepTrailingBreak)
            else pendingText.setLength(0)
        }
        fun endChapter(end: Long, keepTrailingBreak: Boolean = false) {
            flushText(keepTrailingBreak)
            if (chapters.isNotEmpty() || currentStart < end || blocks.isNotEmpty()) {
                chapters += Chapter(chapters.size, currentTitle, currentStart, end, blockStart, blocks.size)
            }
        }
        Files.newBufferedReader(source.toPath(), Charsets.UTF_16).use { reader ->
            while (true) {
                val raw = reader.readLine() ?: break
                val line = if (raw.isEmpty() && reader.ready().not() && position == source.length() / 2L - 3L) break else raw
                val heading = if (markdown) mdHeading.matchEntire(line) else txtHeading.matchEntire(line)
                if (heading != null) {
                    endChapter(position, keepTrailingBreak = !markdown && hasHeading)
                    hasHeading = true
                    currentStart = position
                    currentTitle = if (markdown) heading.groupValues[2] else line
                    blockStart = blocks.size
                    if (markdown) blocks += Block(blocks.size, chapters.size, position, position + line.length + 1, BlockKind.HEADING)
                    else {
                        pendingAt = position
                        pendingKind = BlockKind.PARAGRAPH
                        pendingText.append(line).append('\n')
                    }
                } else {
                    if (pendingText.isEmpty()) { pendingAt = position; pendingKind = BlockKind.PARAGRAPH }
                    val img = mdImage.matchEntire(line) ?: htmlImage.matchEntire(line)
                    if (img != null) {
                        flushText()
                        val rawPath = img.groupValues.last()
                        val path = normalizeRelativeImage(rawPath)
                        if (path != null) {
                            images += path
                            blocks += Block(blocks.size, chapters.size, position, position + line.length + 1, BlockKind.IMAGE, path, img.groupValues[1])
                        } else blocks += Block(blocks.size, chapters.size, position, position + line.length + 1, BlockKind.PARAGRAPH)
                    } else if (line.isBlank()) {
                        flushText()
                    } else if (markdown && mdSubheading.matches(line)) {
                        flushText()
                        blocks += Block(blocks.size, chapters.size, position, position + line.length + 1, BlockKind.SUBHEADING)
                    } else if (markdown && mdListItem.matches(line)) {
                        flushText()
                        blocks += Block(blocks.size, chapters.size, position, position + line.length + 1, BlockKind.LIST_ITEM)
                    } else if (line.trim() == "---") {
                        flushText()
                        blocks += Block(blocks.size, chapters.size, position, position + line.length + 1, BlockKind.RULE)
                    } else {
                        if (line.startsWith(">")) pendingKind = BlockKind.QUOTE
                        pendingText.append(line).append('\n')
                    }
                }
                position += line.length + 1L
            }
        }
        endChapter(position)
        if (!hasHeading) {
            // No pseudo-chapters: collapse the whole book to exactly one chapter.
            if (chapters.isEmpty()) chapters += Chapter(0, currentTitle, 0, position, 0, blocks.size)
            else {
                val first = chapters.first()
                chapters.clear()
                blocks.forEach { if (it.chapter != 0) blocks[it.index] = it.copy(chapter = 0) }
                chapters += first.copy(title = currentTitle, end = position, blockEnd = blocks.size)
            }
        }
        val (sanitizedChapters, sanitizedBlocks) = ChapterSanitizer.sanitizeIndexed(chapters, blocks, source, title)
        return ParsedBook(sanitizedChapters, sanitizedBlocks, images, charset)
    }

    fun normalizeRelativeImage(raw: String): String? {
        val noQuery = raw.trim().substringBefore('?').substringBefore('#')
        if (noQuery.isBlank() || noQuery.startsWith("/") || noQuery.startsWith("file:", true) || Regex("^[a-zA-Z]+:").containsMatchIn(noQuery)) return null
        // Validate the decoded path, but keep URI escapes: metadata and extracted filenames
        // may contain either literal spaces or %20 and must resolve to the same local file.
        val decoded = try { java.net.URLDecoder.decode(noQuery, "UTF-8") } catch (_: IllegalArgumentException) { return null }
        if (decoded.contains('\\')) return null
        val parts = decoded.split('/').filter { it.isNotEmpty() && it != "." }
        if (parts.any { it == ".." }) return null
        return noQuery.split('/').filter { it.isNotEmpty() && it != "." }.joinToString("/").takeIf { it.isNotBlank() }
    }

    fun extractStructuredChapters(
        source: File,
        chapters: List<Chapter>,
        blocks: List<Block>
    ): List<StructuredChapter> {
        if (chapters.isEmpty()) return emptyList()
        val byChapter = blocks.groupBy { it.chapter }
        return chapters.map { ch ->
            val chBlocks = byChapter[ch.index].orEmpty()
            val structured = ArrayList<StructuredBlock>(chBlocks.size)
            var isFirstText = true
            for (blk in chBlocks) {
                when (blk.kind) {
                    BlockKind.HEADING -> continue
                    BlockKind.IMAGE -> {
                        val path = blk.imagePath?.takeIf { it.isNotBlank() } ?: continue
                        val alt = blk.imageAlt?.takeIf { it.isNotBlank() } ?: "插图"
                        structured += StructuredBlock.Image(path, alt)
                    }
                    BlockKind.RULE -> structured += StructuredBlock.Rule
                    BlockKind.PARAGRAPH, BlockKind.QUOTE, BlockKind.SUBHEADING, BlockKind.LIST_ITEM -> {
                        val text = readBlock(source, blk, requireComplete = true).trimEnd('\n')
                        if (text.isBlank()) continue
                        if (isFirstText && blk.kind == BlockKind.PARAGRAPH && text.trim() == ch.title.trim()) {
                            isFirstText = false
                            continue
                        }
                        isFirstText = false
                        structured += when (blk.kind) {
                            BlockKind.QUOTE -> StructuredBlock.Quote(text)
                            BlockKind.SUBHEADING -> StructuredBlock.Subheading(text)
                            BlockKind.LIST_ITEM -> StructuredBlock.ListItem(text)
                            else -> StructuredBlock.Paragraph(text)
                        }
                    }
                }
            }
            StructuredChapter(ch.title, structured)
        }
    }

    fun readBlock(source: File, block: Block, requireComplete: Boolean = false): String {
        val length = ((block.end - block.start) * 2L).coerceAtMost(maxBlock.toLong() * 2L).toInt()
        if (length <= 0) return ""
        return Files.newByteChannel(source.toPath()).use { channel ->
            val buffer = ByteBuffer.allocate(length)
            // Normalized output is BOM + UTF-16LE; indices count UTF-16 code units.
            channel.position(2L + block.start * 2L)
            while (buffer.hasRemaining() && channel.read(buffer) >= 0) {}
            if (requireComplete && buffer.hasRemaining()) throw java.io.EOFException("书籍正文与索引长度不符")
            buffer.flip()
            Charsets.UTF_16LE.newDecoder().decode(buffer).toString().let {
                // Markdown heading blocks retain source offsets; presentation strips markup.
                when (block.kind) {
                    BlockKind.PARAGRAPH, BlockKind.QUOTE -> it
                    BlockKind.HEADING -> it.trimEnd('\n').replace(Regex("^#{1,2}\\s+"), "").replace(Regex("\\s+#+$"), "")
                    BlockKind.SUBHEADING -> it.trimEnd('\n').replace(Regex("^#{3,6}\\s+"), "").replace(Regex("\\s+#+$"), "")
                    BlockKind.LIST_ITEM -> it.trimEnd('\n')
                    else -> it.trimEnd('\n')
                }
            }
        }
    }
}
