package com.yueye.reader.core

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Xml
import androidx.core.graphics.scale
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.Reader
import java.net.URLDecoder
import java.util.zip.ZipInputStream
import javax.xml.parsers.SAXParserFactory

data class EpubImportResult(
    val parsedBook: ParsedBook,
    val title: String,
    val author: String,
    val coverPath: String?
)

/**
 * 原生零重型依赖 EPUB 2/3 解析器：
 * 仅使用标准 ZipInputStream + XmlPullParser（JVM 单测回退 SAX）+ BitmapFactory。
 */
object EpubImporter {
    const val MAX_INPUT_BYTES = 100L * 1024 * 1024
    const val MAX_ENTRIES = 5000
    const val MAX_UNCOMPRESSED_BYTES = 512L * 1024 * 1024
    const val MAX_XML_BYTES = 32 * 1024 * 1024
    const val MAX_RENDER_EDGE = 1600
    const val MAX_IMAGE_BYTES = 8L * 1024 * 1024
    const val MAX_TOTAL_IMAGE_BYTES = 160L * 1024 * 1024

    const val DRM_ERROR_MESSAGE = "此 EPUB 受 DRM 加密保护，暂不支持导入"

    private val FONT_OBFUSCATION_ALGORITHMS = setOf(
        "http://www.idpf.org/2008/embedding",
        "http://ns.adobe.com/pdf/enc#rc"
    )

    private val HTML_ENTITIES = mapOf(
        "nbsp" to "\u00A0",
        "ensp" to " ",
        "emsp" to "\u3000",
        "thinsp" to " ",
        "mdash" to "—",
        "ndash" to "–",
        "ldquo" to "“",
        "rdquo" to "”",
        "lsquo" to "‘",
        "rsquo" to "’",
        "hellip" to "…",
        "middot" to "·",
        "bull" to "•",
        "copy" to "©",
        "reg" to "®",
        "trade" to "™",
        "times" to "×",
        "divide" to "÷",
        "laquo" to "«",
        "raquo" to "»",
        "sect" to "§",
        "deg" to "°",
        "plusmn" to "±",
        "rarr" to "→",
        "larr" to "←",
        "uarr" to "↑",
        "darr" to "↓",
        "lsaquo" to "‹",
        "rsaquo" to "›",
        "sbquo" to "‚",
        "bdquo" to "„",
        "dagger" to "†",
        "euro" to "€",
        "pound" to "£",
        "yen" to "¥",
        "cent" to "¢",
        "minus" to "−",
        "ne" to "≠",
        "le" to "≤",
        "ge" to "≥",
        "infin" to "∞",
        "zwj" to "\u200D",
        "zwnj" to "\u200C"
    )

    private val DOCTYPE_REGEX = Regex("""<!DOCTYPE\b[^>\[]*(?:\[[^\]]*])?\s*>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val XML_ENCODING_ATTR_REGEX = Regex("""(<\?xml\b[^?]*?\bencoding\s*=\s*["'])([^"']+)(["'])""", RegexOption.IGNORE_CASE)
    private val NAMED_ENTITY_REGEX = Regex("""&([a-zA-Z][a-zA-Z0-9]{1,15});""")
    private val XML_BUILTIN_ENTITIES = setOf("amp", "lt", "gt", "quot", "apos")

    internal fun safeZipPath(name: String): String? {
        if (name.contains('\\') || name.contains('\u0000')) return null
        if (name.startsWith('/') || name.contains(':')) return null
        val parts = name.split('/').filter { it.isNotEmpty() && it != "." }
        if (parts.isEmpty() || parts.any { it == ".." }) return null
        return parts.joinToString("/")
    }

    internal fun resolveRelativePath(baseFilePath: String, rawHref: String): String? {
        val noFragment = rawHref.trim().substringBefore('#').substringBefore('?').trim()
        if (noFragment.isEmpty()) return null
        if (noFragment.startsWith("http:", true) || noFragment.startsWith("https:", true) ||
            noFragment.startsWith("data:", true) || noFragment.startsWith("mailto:", true)
        ) {
            return null
        }
        val decoded = runCatching { URLDecoder.decode(noFragment, "UTF-8") }.getOrDefault(noFragment)
        if (decoded.contains('\\') || decoded.contains('\u0000') || decoded.contains(':')) return null
        val baseParts = if (decoded.startsWith('/')) {
            mutableListOf()
        } else {
            val slash = baseFilePath.lastIndexOf('/')
            if (slash > 0) baseFilePath.substring(0, slash).split('/').filter { it.isNotEmpty() }.toMutableList()
            else mutableListOf()
        }
        for (segment in decoded.trimStart('/').split('/')) {
            when (segment) {
                "", "." -> continue
                ".." -> {
                    if (baseParts.isEmpty()) return null
                    baseParts.removeAt(baseParts.lastIndex)
                }
                else -> baseParts.add(segment)
            }
        }
        return if (baseParts.isEmpty()) null else baseParts.joinToString("/")
    }

    internal fun decodeXmlBytes(rawBytes: ByteArray): String {
        if (rawBytes.isEmpty()) return ""
        val (charset, offset) = when {
            rawBytes.size >= 3 &&
                rawBytes[0] == 0xEF.toByte() &&
                rawBytes[1] == 0xBB.toByte() &&
                rawBytes[2] == 0xBF.toByte() -> Charsets.UTF_8 to 3
            rawBytes.size >= 2 &&
                rawBytes[0] == 0xFF.toByte() &&
                rawBytes[1] == 0xFE.toByte() -> Charsets.UTF_16LE to 2
            rawBytes.size >= 2 &&
                rawBytes[0] == 0xFE.toByte() &&
                rawBytes[1] == 0xFF.toByte() -> Charsets.UTF_16BE to 2
            else -> {
                val headAscii = String(rawBytes, 0, minOf(rawBytes.size, 256), Charsets.ISO_8859_1)
                val declared = XML_ENCODING_ATTR_REGEX.find(headAscii)?.groupValues?.getOrNull(2)?.trim()
                val resolved = if (!declared.isNullOrEmpty() && !declared.equals("UTF-8", ignoreCase = true)) {
                    runCatching { java.nio.charset.Charset.forName(declared) }.getOrNull() ?: Charsets.UTF_8
                } else {
                    Charsets.UTF_8
                }
                resolved to 0
            }
        }
        return String(rawBytes, offset, rawBytes.size - offset, charset)
    }

    internal fun preprocessXmlForPullParser(rawBytes: ByteArray): ByteArray {
        var text = decodeXmlBytes(rawBytes)
        if (text.startsWith("\uFEFF")) text = text.substring(1)
        text = XML_ENCODING_ATTR_REGEX.replace(text) { m -> "${m.groupValues[1]}UTF-8${m.groupValues[3]}" }
        text = DOCTYPE_REGEX.replace(text, "")
        text = NAMED_ENTITY_REGEX.replace(text) { m ->
            val name = m.groupValues[1]
            if (name in XML_BUILTIN_ENTITIES) m.value
            else HTML_ENTITIES[name.lowercase()] ?: ""
        }
        return text.toByteArray(Charsets.UTF_8)
    }

    internal fun newPullParser(): XmlPullParser {
        runCatching {
            XmlPullParserFactory.newInstance()?.apply { isNamespaceAware = false }?.newPullParser()
        }.getOrNull()?.let { return it }
        runCatching { Xml.newPullParser() }.getOrNull()?.let { return it }
        return SaxPullParserAdapter()
    }

    private class SaxPullParserAdapter : XmlPullParser {
        private data class Ev(
            val type: Int,
            val name: String? = null,
            val text: String? = null,
            val attrs: Map<String, String> = emptyMap()
        )
        private var events: List<Ev> = emptyList()
        private var index = -1

        private fun parseSource(source: InputSource) {
            val list = mutableListOf<Ev>()
            val factory = SAXParserFactory.newInstance().apply {
                isNamespaceAware = false
                runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
                runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
                runCatching { setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
            }
            factory.newSAXParser().parse(source, object : DefaultHandler() {
                override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes?) {
                    val map = LinkedHashMap<String, String>()
                    if (attributes != null) {
                        for (i in 0 until attributes.length) {
                            val k = attributes.getQName(i).ifEmpty { attributes.getLocalName(i) }
                            map[k] = attributes.getValue(i)
                        }
                    }
                    list += Ev(XmlPullParser.START_TAG, name = qName ?: localName, attrs = map)
                }

                override fun characters(ch: CharArray, start: Int, length: Int) {
                    if (length > 0) list += Ev(XmlPullParser.TEXT, text = String(ch, start, length))
                }

                override fun endElement(uri: String?, localName: String?, qName: String?) {
                    list += Ev(XmlPullParser.END_TAG, name = qName ?: localName)
                }
            })
            list += Ev(XmlPullParser.END_DOCUMENT)
            events = list
            index = -1
        }

        override fun setInput(inputStream: InputStream?, inputEncoding: String?) {
            val src = InputSource(inputStream)
            if (inputEncoding != null) src.encoding = inputEncoding
            parseSource(src)
        }

        override fun setInput(`in`: Reader?) {
            parseSource(InputSource(`in`))
        }

        override fun getEventType(): Int = if (index < 0) XmlPullParser.START_DOCUMENT else events.getOrNull(index)?.type ?: XmlPullParser.END_DOCUMENT
        override fun next(): Int {
            if (index + 1 < events.size) index++
            return eventType
        }
        override fun getName(): String? = events.getOrNull(index)?.name
        override fun getText(): String? = events.getOrNull(index)?.text
        override fun getAttributeValue(namespace: String?, name: String?): String? {
            if (name == null) return null
            val attrs = events.getOrNull(index)?.attrs ?: return null
            attrs[name]?.let { return it }
            val short = name.substringAfter(':')
            return attrs.entries.firstOrNull { it.key.substringAfter(':') == short }?.value
        }

        override fun getAttributeCount(): Int = events.getOrNull(index)?.attrs?.size ?: 0
        override fun getAttributeName(i: Int): String? = events.getOrNull(index)?.attrs?.keys?.elementAtOrNull(i)
        override fun getAttributeValue(i: Int): String? = events.getOrNull(index)?.attrs?.values?.elementAtOrNull(i)
        override fun getAttributeNamespace(i: Int): String? = null
        override fun getAttributePrefix(i: Int): String? = null
        override fun getAttributeType(i: Int): String = "CDATA"
        override fun isAttributeDefault(i: Int): Boolean = false
        override fun setFeature(name: String?, state: Boolean) {}
        override fun getFeature(name: String?): Boolean = false
        override fun setProperty(name: String?, value: Any?) {}
        override fun getProperty(name: String?): Any? = null
        override fun getInputEncoding(): String? = "UTF-8"
        override fun defineEntityReplacementText(entityName: String?, replacementText: String?) {}
        override fun getNamespaceCount(depth: Int): Int = 0
        override fun getNamespacePrefix(pos: Int): String? = null
        override fun getNamespaceUri(pos: Int): String? = null
        override fun getNamespace(prefix: String?): String? = null
        override fun getDepth(): Int = 0
        override fun getPositionDescription(): String = ""
        override fun getLineNumber(): Int = -1
        override fun getColumnNumber(): Int = -1
        override fun isWhitespace(): Boolean = text.isNullOrBlank()
        override fun getTextCharacters(holderForStartAndLength: IntArray?): CharArray = CharArray(0)
        override fun getNamespace(): String? = null
        override fun getPrefix(): String? = null
        override fun isEmptyElementTag(): Boolean = false
        override fun nextToken(): Int = next()
        override fun require(type: Int, namespace: String?, name: String?) {}
        override fun nextText(): String = ""
        override fun nextTag(): Int = next()
    }

    private data class ManifestItem(
        val id: String,
        val path: String,
        val mediaType: String,
        val properties: Set<String>
    )

    private data class OpfPackage(
        val title: String,
        val author: String,
        val manifest: Map<String, ManifestItem>,
        val spineIds: List<String>,
        val spineTocId: String?,
        val metaCoverId: String?,
        val guideCoverPath: String?
    )

    fun extract(file: File, fallbackTitle: String, staging: File): EpubImportResult {
        require(file.isFile && file.length() in 1..MAX_INPUT_BYTES) { "EPUB 文件无效或超过 100 MiB 限制" }
        return file.inputStream().use { extract(it, fallbackTitle, staging) }
    }

    fun extract(input: InputStream, fallbackTitle: String, staging: File): EpubImportResult {
        require(staging.isDirectory || staging.mkdirs()) { "无法创建导入目录" }

        val rawDir = File(staging, "epub-raw")
        rawDir.mkdirs()
        val filesByPath = LinkedHashMap<String, File>()
        val filesByLowerPath = LinkedHashMap<String, File>()

        var entries = 0
        var totalBytes = 0L
        val buffer = ByteArray(64 * 1024)

        try {
            val rawCanonicalPrefix = rawDir.canonicalPath + File.separator
            ZipInputStream(input).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    entries++
                    require(entries <= MAX_ENTRIES) { "EPUB 内条目数量超过 $MAX_ENTRIES 限制" }
                    val safePath = requireNotNull(safeZipPath(entry.name)) {
                        "EPUB 含非法路径（绝对路径、盘符或 ../），已取消导入"
                    }
                    if (entry.isDirectory) {
                        zip.closeEntry()
                        continue
                    }

                    val outFile = File(rawDir, safePath)
                    require(outFile.canonicalPath.startsWith(rawCanonicalPrefix)) {
                        "非法 EPUB 路径：$safePath"
                    }
                    outFile.parentFile?.mkdirs()

                    var entryBytes = 0L
                    outFile.outputStream().use { target ->
                        while (true) {
                            val n = zip.read(buffer)
                            if (n < 0) break
                            entryBytes += n
                            totalBytes += n
                            require(totalBytes <= MAX_UNCOMPRESSED_BYTES) { "EPUB 解压后超过 512 MiB 限制" }
                            if (safePath.endsWith(".xml", true) || safePath.endsWith(".opf", true) ||
                                safePath.endsWith(".ncx", true) || safePath.endsWith(".xhtml", true) ||
                                safePath.endsWith(".html", true) || safePath.endsWith(".htm", true)
                            ) {
                                require(entryBytes <= MAX_XML_BYTES) { "EPUB 文档单文件过大：$safePath" }
                            }
                            target.write(buffer, 0, n)
                        }
                    }
                    filesByPath[safePath] = outFile
                    filesByLowerPath[safePath.lowercase()] = outFile
                    zip.closeEntry()
                }
            }

            fun findFile(path: String?): File? {
                if (path.isNullOrBlank()) return null
                return filesByPath[path] ?: filesByLowerPath[path.lowercase()]
            }

            // 1. DRM 检测
            findFile("META-INF/encryption.xml")?.let { encFile ->
                if (hasNonFontDrm(encFile.readBytes())) {
                    throw IllegalArgumentException(DRM_ERROR_MESSAGE)
                }
            }

            // 2. 定位主 OPF
            val opfPath = findFile("META-INF/container.xml")
                ?.let { parseContainerOpfPath(it.readBytes()) }
                ?: filesByPath.keys.firstOrNull { it.endsWith(".opf", true) }
                ?: throw IllegalArgumentException("EPUB 缺少主描述文件（OPF），无法导入")
            val opfFile = findFile(opfPath)
                ?: throw IllegalArgumentException("EPUB 主描述文件缺失：$opfPath")

            // 3. 解析 OPF
            val pkg = parseOpf(opfFile.readBytes(), opfPath)
            val effectiveTitle = pkg.title.ifBlank { fallbackTitle.ifBlank { "未命名电子书" } }

            // 4. 解析目录映射：优先 EPUB 3 nav.xhtml，回退 EPUB 2 toc.ncx
            val navItem = pkg.manifest.values.firstOrNull { "nav" in it.properties }
            val tocTitleMap = LinkedHashMap<String, String>()
            if (navItem != null) {
                findFile(navItem.path)?.let { navFile ->
                    parseNavXhtml(navFile.readBytes(), navItem.path).forEach { (k, v) ->
                        tocTitleMap.putIfAbsent(k.lowercase(), v)
                    }
                }
            }
            if (tocTitleMap.isEmpty()) {
                val ncxItem = pkg.spineTocId?.let { pkg.manifest[it] }
                    ?: pkg.manifest.values.firstOrNull {
                        it.mediaType.equals("application/x-dtbncx+xml", true) || it.path.endsWith(".ncx", true)
                    }
                if (ncxItem != null) {
                    findFile(ncxItem.path)?.let { ncxFile ->
                        parseTocNcx(ncxFile.readBytes(), ncxItem.path).forEach { (k, v) ->
                            tocTitleMap.putIfAbsent(k.lowercase(), v)
                        }
                    }
                }
            }

            // 5. 提取封面图并落盘至 staging/cover.{jpg,png}
            val coverSourcePath = resolveCoverImagePath(pkg, ::findFile)
            var savedCoverRel: String? = null
            if (coverSourcePath != null) {
                val rawCover = findFile(coverSourcePath)
                if (rawCover != null && rawCover.isFile && rawCover.length() > 0L) {
                    savedCoverRel = saveCoverImage(rawCover, staging)
                }
            }

            // 6. 解析各 spine 正文与内嵌图片
            val imageDir = File(staging, "images")
            var imageCounter = 0
            var totalSavedImages = 0L
            val savedBySourcePath = LinkedHashMap<String, String>()

            fun resolveAndSaveInlineImage(xhtmlPath: String, rawSrc: String): String? {
                val resolved = resolveRelativePath(xhtmlPath, rawSrc) ?: return null
                val key = resolved.lowercase()
                savedBySourcePath[key]?.let { return it }
                val rawImg = findFile(resolved) ?: return null
                if (!rawImg.isFile || rawImg.length() == 0L) return null

                imageDir.mkdirs()
                imageCounter++
                val ext = rawImg.extension.lowercase().ifBlank { "jpg" }
                val relOut = saveProcessedImage(rawImg, imageDir, imageCounter, ext) ?: return null
                val outFile = File(staging, relOut)
                totalSavedImages += outFile.length()
                require(totalSavedImages <= MAX_TOTAL_IMAGE_BYTES) { "EPUB 图片总大小超过 160 MiB 限制" }
                savedBySourcePath[key] = relOut
                return relOut
            }

            val spineItems = pkg.spineIds.mapNotNull { pkg.manifest[it] }
                .ifEmpty {
                    pkg.manifest.values.filter {
                        it.mediaType.contains("html", true) || it.path.endsWith(".xhtml", true) || it.path.endsWith(".html", true)
                    }
                }

            val chapters = mutableListOf<BookParser.StructuredChapter>()
            for ((idx, item) in spineItems.withIndex()) {
                if (navItem != null && item.id == navItem.id && spineItems.size > 1) continue
                val xhtmlFile = findFile(item.path) ?: continue
                if (!xhtmlFile.isFile || xhtmlFile.length() == 0L) continue
                val tocTitle = tocTitleMap[item.path.lowercase()]
                val parsedChapter = parseXhtmlChapter(
                    xhtmlBytes = xhtmlFile.readBytes(),
                    xhtmlPath = item.path,
                    tocTitle = tocTitle,
                    fallbackChapterTitle = "第 ${idx + 1} 章",
                    resolveImage = { src -> resolveAndSaveInlineImage(item.path, src) }
                )
                if (parsedChapter != null) {
                    chapters += parsedChapter
                }
            }

            require(chapters.isNotEmpty()) { "EPUB 正文为空，未导入" }
            val sanitized = ChapterSanitizer.sanitizeStructured(chapters, effectiveTitle)
            val parsedBook = BookParser.writeStructured(sanitized, effectiveTitle, staging)
            return EpubImportResult(
                parsedBook = parsedBook,
                title = effectiveTitle,
                author = pkg.author,
                coverPath = savedCoverRel
            )
        } finally {
            rawDir.deleteRecursively()
        }
    }

    internal fun hasNonFontDrm(xmlBytes: ByteArray): Boolean {
        val parser = newPullParser()
        parser.setInput(ByteArrayInputStream(preprocessXmlForPullParser(xmlBytes)), "UTF-8")
        var inEncryptedData = false
        var currentAlgorithm = ""
        var currentUri = ""
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (localName(parser.name).lowercase()) {
                        "encrypteddata" -> {
                            inEncryptedData = true
                            currentAlgorithm = ""
                            currentUri = ""
                        }
                        "encryptionmethod" -> if (inEncryptedData) {
                            currentAlgorithm = attr(parser, "Algorithm").trim().lowercase()
                        }
                        "cipherreference" -> if (inEncryptedData) {
                            currentUri = attr(parser, "URI").trim().lowercase()
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (localName(parser.name).lowercase() == "encrypteddata" && inEncryptedData) {
                        val isFontAlg = currentAlgorithm in FONT_OBFUSCATION_ALGORITHMS
                        val isTextResource = currentUri.endsWith(".xhtml") || currentUri.endsWith(".html") ||
                            currentUri.endsWith(".htm") || currentUri.endsWith(".xml") ||
                            currentUri.endsWith(".opf") || currentUri.endsWith(".ncx")
                        if (!isFontAlg || isTextResource) {
                            return true
                        }
                        inEncryptedData = false
                    }
                }
            }
            event = parser.next()
        }
        return false
    }

    internal fun parseContainerOpfPath(xmlBytes: ByteArray): String? {
        val parser = newPullParser()
        parser.setInput(ByteArrayInputStream(preprocessXmlForPullParser(xmlBytes)), "UTF-8")
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG && localName(parser.name).equals("rootfile", true)) {
                val fullPath = attr(parser, "full-path").trim()
                if (fullPath.isNotEmpty()) {
                    return safeZipPath(fullPath)
                }
            }
            event = parser.next()
        }
        return null
    }

    private fun parseOpf(xmlBytes: ByteArray, opfPath: String): OpfPackage {
        val parser = newPullParser()
        parser.setInput(ByteArrayInputStream(preprocessXmlForPullParser(xmlBytes)), "UTF-8")

        var title = ""
        val creators = mutableListOf<String>()
        val manifest = LinkedHashMap<String, ManifestItem>()
        val spineIds = mutableListOf<String>()
        var spineTocId: String? = null
        var metaCoverId: String? = null
        var guideCoverPath: String? = null

        var inMetadata = false
        var inTitle = false
        var inCreator = false
        val textBuf = StringBuilder()

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val tag = localName(parser.name).lowercase()
                    when (tag) {
                        "metadata" -> inMetadata = true
                        "title" -> if (inMetadata) {
                            inTitle = true
                            textBuf.setLength(0)
                        }
                        "creator" -> if (inMetadata) {
                            inCreator = true
                            textBuf.setLength(0)
                        }
                        "meta" -> if (inMetadata) {
                            val name = attr(parser, "name").trim()
                            val content = attr(parser, "content").trim()
                            if (name.equals("cover", true) && content.isNotEmpty()) {
                                metaCoverId = content
                            }
                        }
                        "item" -> {
                            val id = attr(parser, "id").trim()
                            val href = attr(parser, "href").trim()
                            val mediaType = attr(parser, "media-type").trim()
                            val props = attr(parser, "properties").trim()
                                .split(Regex("\\s+")).filter { it.isNotEmpty() }.toSet()
                            val resolved = resolveRelativePath(opfPath, href)
                            if (id.isNotEmpty() && resolved != null) {
                                manifest[id] = ManifestItem(id, resolved, mediaType, props)
                            }
                        }
                        "spine" -> {
                            val toc = attr(parser, "toc").trim()
                            if (toc.isNotEmpty()) spineTocId = toc
                        }
                        "itemref" -> {
                            val idref = attr(parser, "idref").trim()
                            if (idref.isNotEmpty()) spineIds += idref
                        }
                        "reference" -> {
                            val type = attr(parser, "type").trim()
                            val href = attr(parser, "href").trim()
                            if (type.equals("cover", true) && guideCoverPath == null) {
                                guideCoverPath = resolveRelativePath(opfPath, href)
                            }
                        }
                    }
                }
                XmlPullParser.TEXT -> {
                    if (inTitle || inCreator) textBuf.append(parser.text)
                }
                XmlPullParser.END_TAG -> {
                    when (localName(parser.name).lowercase()) {
                        "metadata" -> inMetadata = false
                        "title" -> if (inTitle) {
                            val candidate = normalizeWhitespace(textBuf.toString())
                            if (title.isBlank() && candidate.isNotBlank()) title = candidate
                            inTitle = false
                        }
                        "creator" -> if (inCreator) {
                            val candidate = normalizeWhitespace(textBuf.toString())
                            if (candidate.isNotBlank() && candidate !in creators) creators += candidate
                            inCreator = false
                        }
                    }
                }
            }
            event = parser.next()
        }

        return OpfPackage(
            title = title,
            author = creators.joinToString(" / "),
            manifest = manifest,
            spineIds = spineIds,
            spineTocId = spineTocId,
            metaCoverId = metaCoverId,
            guideCoverPath = guideCoverPath
        )
    }

    internal fun parseNavXhtml(xmlBytes: ByteArray, navPath: String): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        val fallback = LinkedHashMap<String, String>()
        runCatching {
            val parser = newPullParser()
            parser.setInput(ByteArrayInputStream(preprocessXmlForPullParser(xmlBytes)), "UTF-8")
            var navDepth = 0
            var inTocNav = false
            var inLink = false
            var currentHref = ""
            val labelBuf = StringBuilder()

            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> {
                        val tag = localName(parser.name).lowercase()
                        when (tag) {
                            "nav" -> {
                                navDepth++
                                val epubType = attr(parser, "epub:type").ifBlank { attr(parser, "type") }
                                if (epubType.split(Regex("\\s+")).any { it.equals("toc", true) }) {
                                    inTocNav = true
                                }
                            }
                            "a" -> if (navDepth > 0) {
                                inLink = true
                                currentHref = attr(parser, "href")
                                labelBuf.setLength(0)
                            }
                        }
                    }
                    XmlPullParser.TEXT -> if (inLink) labelBuf.append(parser.text)
                    XmlPullParser.END_TAG -> {
                        when (localName(parser.name).lowercase()) {
                            "a" -> if (inLink) {
                                val resolved = resolveRelativePath(navPath, currentHref)
                                val label = normalizeWhitespace(labelBuf.toString())
                                if (resolved != null && label.isNotEmpty()) {
                                    if (inTocNav) result.putIfAbsent(resolved, label)
                                    else fallback.putIfAbsent(resolved, label)
                                }
                                inLink = false
                            }
                            "nav" -> {
                                if (navDepth > 0) navDepth--
                                if (navDepth == 0) inTocNav = false
                            }
                        }
                    }
                }
                event = parser.next()
            }
        }
        return if (result.isNotEmpty()) result else fallback
    }

    internal fun parseTocNcx(xmlBytes: ByteArray, ncxPath: String): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        runCatching {
            val parser = newPullParser()
            parser.setInput(ByteArrayInputStream(preprocessXmlForPullParser(xmlBytes)), "UTF-8")
            val labelStack = ArrayDeque<String>()
            var inNavLabel = false
            var inText = false
            val textBuf = StringBuilder()

            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> {
                        when (localName(parser.name).lowercase()) {
                            "navpoint" -> labelStack.addLast("")
                            "navlabel" -> inNavLabel = true
                            "text" -> if (inNavLabel) {
                                inText = true
                                textBuf.setLength(0)
                            }
                            "content" -> {
                                val src = attr(parser, "src")
                                val resolved = resolveRelativePath(ncxPath, src)
                                val label = labelStack.lastOrNull().orEmpty()
                                if (resolved != null && label.isNotEmpty()) {
                                    result.putIfAbsent(resolved, label)
                                }
                            }
                        }
                    }
                    XmlPullParser.TEXT -> if (inText) textBuf.append(parser.text)
                    XmlPullParser.END_TAG -> {
                        when (localName(parser.name).lowercase()) {
                            "text" -> if (inText) {
                                val clean = normalizeWhitespace(textBuf.toString())
                                if (labelStack.isNotEmpty() && clean.isNotEmpty()) {
                                    labelStack[labelStack.lastIndex] = clean
                                }
                                inText = false
                            }
                            "navlabel" -> inNavLabel = false
                            "navpoint" -> if (labelStack.isNotEmpty()) labelStack.removeLast()
                        }
                    }
                }
                event = parser.next()
            }
        }
        return result
    }

    private fun resolveCoverImagePath(pkg: OpfPackage, findFile: (String?) -> File?): String? {
        // 1. EPUB 3 properties="cover-image"
        pkg.manifest.values.firstOrNull { "cover-image" in it.properties }?.let { return it.path }

        // 2. EPUB 2 <meta name="cover" content="id"/>
        pkg.metaCoverId?.let { coverId ->
            val item = pkg.manifest[coverId]
                ?: pkg.manifest.values.firstOrNull { it.path.equals(coverId, true) }
            if (item != null) {
                if (item.mediaType.startsWith("image/", true) || isImagePath(item.path)) {
                    return item.path
                }
                findFirstImageInXhtml(findFile(item.path), item.path)?.let { return it }
            }
        }

        // 3. <guide><reference type="cover" href="..."/></guide>
        pkg.guideCoverPath?.let { path ->
            if (isImagePath(path)) return path
            findFirstImageInXhtml(findFile(path), path)?.let { return it }
        }

        // 4. First manifest image whose id or href contains "cover"
        pkg.manifest.values.firstOrNull { item ->
            (item.mediaType.startsWith("image/", true) || isImagePath(item.path)) &&
                (item.id.contains("cover", true) || item.path.contains("cover", true))
        }?.let { return it.path }

        return null
    }

    private fun findFirstImageInXhtml(file: File?, xhtmlPath: String): String? {
        if (file == null || !file.isFile) return null
        return runCatching {
            val parser = newPullParser()
            parser.setInput(ByteArrayInputStream(preprocessXmlForPullParser(file.readBytes())), "UTF-8")
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG) {
                    val tag = localName(parser.name).lowercase()
                    if (tag == "img") {
                        val src = attr(parser, "src")
                        resolveRelativePath(xhtmlPath, src)?.let { return@runCatching it }
                    } else if (tag == "image") {
                        val href = attr(parser, "xlink:href").ifBlank { attr(parser, "href") }
                        resolveRelativePath(xhtmlPath, href)?.let { return@runCatching it }
                    }
                }
                event = parser.next()
            }
            null
        }.getOrNull()
    }

    private fun isImagePath(path: String): Boolean {
        val ext = path.substringAfterLast('.', "").lowercase()
        return ext in setOf("jpg", "jpeg", "png", "webp", "gif", "svg")
    }

    private fun parseXhtmlChapter(
        xhtmlBytes: ByteArray,
        xhtmlPath: String,
        tocTitle: String?,
        fallbackChapterTitle: String,
        resolveImage: (String) -> String?
    ): BookParser.StructuredChapter? {
        val blocks = mutableListOf<BookParser.StructuredBlock>()
        var docTitle = ""
        var firstHeading = ""

        val parsedOk = runCatching {
            val parser = newPullParser()
            parser.setInput(ByteArrayInputStream(preprocessXmlForPullParser(xhtmlBytes)), "UTF-8")

            var inHead = false
            var inTitle = false
            var skipDepth = 0
            var boldDepth = 0
            var italicDepth = 0
            var quoteDepth = 0
            var headingLevel = 0
            var inListItem = false
            val titleBuf = StringBuilder()
            val textBuf = StringBuilder()

            fun flushTextBlock(forceKind: String? = null) {
                val content = cleanupInlineParagraph(textBuf.toString())
                textBuf.setLength(0)
                if (content.isBlank()) return

                val plain = stripInlineMarkdown(content)
                when {
                    headingLevel in 1..2 -> {
                        if (firstHeading.isBlank()) {
                            firstHeading = plain
                        }
                        val effectiveTitle = tocTitle?.takeIf { it.isNotBlank() } ?: firstHeading
                        if (!plain.equals(effectiveTitle.trim(), ignoreCase = true)) {
                            blocks += BookParser.StructuredBlock.Subheading(plain)
                        }
                    }
                    headingLevel in 3..6 -> {
                        blocks += BookParser.StructuredBlock.Subheading(plain)
                    }
                    forceKind == "li" || inListItem -> {
                        blocks += BookParser.StructuredBlock.ListItem("- $content")
                    }
                    quoteDepth > 0 -> {
                        blocks += BookParser.StructuredBlock.Quote(content)
                    }
                    else -> {
                        blocks += BookParser.StructuredBlock.Paragraph(content)
                    }
                }
            }

            fun appendStyledText(raw: String) {
                if (raw.isEmpty()) return
                val collapsed = raw.replace(Regex("[\\r\\n\\t]+"), " ")
                if (collapsed.isBlank()) {
                    if (textBuf.isNotEmpty() && !textBuf.last().isWhitespace()) textBuf.append(' ')
                    return
                }
                val leadingSpace = if (collapsed.first().isWhitespace() && textBuf.isNotEmpty() && !textBuf.last().isWhitespace()) " " else ""
                val trailingSpace = if (collapsed.last().isWhitespace()) " " else ""
                val core = collapsed.trim().replace(Regex(" {2,}"), " ")
                if (core.isEmpty()) return

                val styled = if (headingLevel > 0) {
                    core
                } else when {
                    boldDepth > 0 && italicDepth > 0 -> "***$core***"
                    boldDepth > 0 -> "**$core**"
                    italicDepth > 0 -> "*$core*"
                    else -> core
                }
                textBuf.append(leadingSpace).append(styled).append(trailingSpace)
            }

            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> {
                        val tag = localName(parser.name).lowercase()
                        if (skipDepth > 0) {
                            skipDepth++
                            event = parser.next()
                            continue
                        }
                        when (tag) {
                            "script", "style" -> skipDepth = 1
                            "head" -> inHead = true
                            "title" -> if (inHead) {
                                inTitle = true
                                titleBuf.setLength(0)
                            }
                            "h1", "h2", "h3", "h4", "h5", "h6" -> {
                                flushTextBlock()
                                headingLevel = tag[1] - '0'
                            }
                            "p" -> flushTextBlock()
                            "div", "section", "article" -> flushTextBlock()
                            "blockquote" -> {
                                flushTextBlock()
                                quoteDepth++
                            }
                            "li" -> {
                                flushTextBlock()
                                inListItem = true
                            }
                            "hr" -> {
                                flushTextBlock()
                                blocks += BookParser.StructuredBlock.Rule
                            }
                            "br" -> if (!inHead) textBuf.append('\n')
                            "strong", "b" -> boldDepth++
                            "em", "i" -> italicDepth++
                            "img" -> if (!inHead) {
                                val src = attr(parser, "src")
                                val alt = attr(parser, "alt").trim().ifBlank { "插图" }
                                flushTextBlock()
                                resolveImage(src)?.let { savedRel ->
                                    blocks += BookParser.StructuredBlock.Image(savedRel, alt)
                                }
                            }
                            "image" -> if (!inHead) {
                                val href = attr(parser, "xlink:href").ifBlank { attr(parser, "href") }
                                flushTextBlock()
                                resolveImage(href)?.let { savedRel ->
                                    blocks += BookParser.StructuredBlock.Image(savedRel, "插图")
                                }
                            }
                        }
                    }
                    XmlPullParser.TEXT -> {
                        val txt = parser.text.orEmpty()
                        if (inTitle) {
                            titleBuf.append(txt)
                        } else if (!inHead && skipDepth == 0) {
                            appendStyledText(txt)
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        val tag = localName(parser.name).lowercase()
                        if (skipDepth > 0) {
                            skipDepth--
                            event = parser.next()
                            continue
                        }
                        when (tag) {
                            "head" -> inHead = false
                            "title" -> if (inTitle) {
                                docTitle = normalizeWhitespace(titleBuf.toString())
                                inTitle = false
                            }
                            "h1", "h2", "h3", "h4", "h5", "h6" -> {
                                flushTextBlock()
                                headingLevel = 0
                            }
                            "p", "div", "section", "article" -> flushTextBlock()
                            "blockquote" -> {
                                flushTextBlock()
                                if (quoteDepth > 0) quoteDepth--
                            }
                            "li" -> {
                                flushTextBlock(forceKind = "li")
                                inListItem = false
                            }
                            "strong", "b" -> if (boldDepth > 0) boldDepth--
                            "em", "i" -> if (italicDepth > 0) italicDepth--
                        }
                    }
                }
                event = parser.next()
            }
            flushTextBlock()
        }.isSuccess

        if (!parsedOk) {
            // 容错回退：针对非良构 HTML 剥离标签并解码实体提取纯文本段落
            val rawText = decodeXmlBytes(xhtmlBytes)
            val bodyOnly = rawText.substringAfter("<body", rawText).substringAfter(">", rawText).substringBeforeLast("</body>", rawText)
            val stripped = bodyOnly
                .replace(Regex("(?is)<(script|style)[^>]*>.*?</\\1>"), "")
                .replace(Regex("(?i)</(p|div|h[1-6]|li|blockquote|br)[^>]*>"), "\n")
                .replace(Regex("<[^>]+>"), "")
                .let { s ->
                    NAMED_ENTITY_REGEX.replace(s) { m ->
                        when (val name = m.groupValues[1].lowercase()) {
                            "amp" -> "&"
                            "lt" -> "<"
                            "gt" -> ">"
                            "quot" -> "\""
                            "apos" -> "'"
                            else -> HTML_ENTITIES[name] ?: ""
                        }
                    }
                }
            stripped.split('\n').map { normalizeWhitespace(it) }.filter { it.isNotEmpty() }.forEach { line ->
                blocks += BookParser.StructuredBlock.Paragraph(line)
            }
        }

        if (blocks.isEmpty()) return null
        val chapterTitle = tocTitle?.trim()?.takeIf { it.isNotBlank() }
            ?: firstHeading.takeIf { it.isNotBlank() }
            ?: docTitle.takeIf { it.isNotBlank() && !it.equals("unknown", true) }
            ?: fallbackChapterTitle
        return BookParser.StructuredChapter(chapterTitle, blocks)
    }

    private fun saveCoverImage(rawFile: File, staging: File): String? {
        val origExt = rawFile.extension.lowercase().ifBlank { "jpg" }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val decodedBoundsOk = runCatching {
            BitmapFactory.decodeFile(rawFile.absolutePath, bounds)
            bounds.outWidth > 0 && bounds.outHeight > 0
        }.getOrDefault(false)

        if (!decodedBoundsOk) {
            if (rawFile.length() > MAX_IMAGE_BYTES) return null
            val outName = if (origExt == "png") "cover.png" else "cover.jpg"
            rawFile.copyTo(File(staging, outName), overwrite = true)
            return outName
        }

        val longest = maxOf(bounds.outWidth, bounds.outHeight)
        if (longest <= MAX_RENDER_EDGE && rawFile.length() <= MAX_IMAGE_BYTES) {
            val outName = if (origExt == "png") "cover.png" else "cover.jpg"
            rawFile.copyTo(File(staging, outName), overwrite = true)
            return outName
        }

        val scaled = decodeAndScaleBitmap(rawFile, longest) ?: return null
        return try {
            if (scaled.hasAlpha()) {
                val pngBytes = ByteArrayOutputStream().use { buf ->
                    if (scaled.compress(Bitmap.CompressFormat.PNG, 100, buf)) buf.toByteArray() else null
                }
                if (pngBytes != null && pngBytes.size <= MAX_IMAGE_BYTES) {
                    File(staging, "cover.png").writeBytes(pngBytes)
                    return "cover.png"
                }
            }
            for (quality in 90 downTo 40 step 10) {
                val jpgBytes = ByteArrayOutputStream().use { buf ->
                    if (scaled.compress(Bitmap.CompressFormat.JPEG, quality, buf)) buf.toByteArray() else null
                }
                if (jpgBytes != null && jpgBytes.size <= MAX_IMAGE_BYTES) {
                    File(staging, "cover.jpg").writeBytes(jpgBytes)
                    return "cover.jpg"
                }
            }
            null
        } finally {
            scaled.recycle()
        }
    }

    private fun saveProcessedImage(rawFile: File, imageDir: File, index: Int, origExt: String): String? {
        val baseName = "img-" + index.toString().padStart(6, '0')
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val decodedBoundsOk = runCatching {
            BitmapFactory.decodeFile(rawFile.absolutePath, bounds)
            bounds.outWidth > 0 && bounds.outHeight > 0
        }.getOrDefault(false)

        if (!decodedBoundsOk) {
            if (rawFile.length() > MAX_IMAGE_BYTES) return null
            val outName = "$baseName.$origExt"
            rawFile.copyTo(File(imageDir, outName), overwrite = true)
            return "images/$outName"
        }

        val longest = maxOf(bounds.outWidth, bounds.outHeight)
        if (longest <= MAX_RENDER_EDGE && rawFile.length() <= MAX_IMAGE_BYTES) {
            val outName = "$baseName.$origExt"
            rawFile.copyTo(File(imageDir, outName), overwrite = true)
            return "images/$outName"
        }

        val scaled = decodeAndScaleBitmap(rawFile, longest) ?: return null
        return try {
            if (scaled.hasAlpha()) {
                val pngOut = ByteArrayOutputStream().use { buf ->
                    if (scaled.compress(Bitmap.CompressFormat.PNG, 100, buf)) buf.toByteArray() else null
                }
                if (pngOut != null && pngOut.size <= MAX_IMAGE_BYTES) {
                    val outName = "$baseName.png"
                    File(imageDir, outName).writeBytes(pngOut)
                    return "images/$outName"
                }
            }
            for (quality in 90 downTo 35 step 5) {
                val jpgOut = ByteArrayOutputStream().use { buf ->
                    if (scaled.compress(Bitmap.CompressFormat.JPEG, quality, buf)) buf.toByteArray() else null
                }
                if (jpgOut != null && jpgOut.size <= MAX_IMAGE_BYTES) {
                    val outName = "$baseName.jpg"
                    File(imageDir, outName).writeBytes(jpgOut)
                    return "images/$outName"
                }
            }
            null
        } finally {
            scaled.recycle()
        }
    }

    private fun decodeAndScaleBitmap(rawFile: File, longest: Int): Bitmap? {
        var sample = 1
        while (longest / sample > MAX_RENDER_EDGE * 2) {
            sample *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = BitmapFactory.decodeFile(rawFile.absolutePath, decodeOpts) ?: return null
        val curLongest = maxOf(decoded.width, decoded.height)
        if (curLongest <= MAX_RENDER_EDGE) return decoded
        return try {
            val scale = MAX_RENDER_EDGE.toDouble() / curLongest.toDouble()
            val w = (decoded.width * scale).toInt().coerceAtLeast(1)
            val h = (decoded.height * scale).toInt().coerceAtLeast(1)
            val scaled = decoded.scale(w, h)
            if (scaled !== decoded) decoded.recycle()
            scaled
        } catch (t: Throwable) {
            decoded.recycle()
            throw t
        }
    }

    private fun attr(parser: XmlPullParser, name: String): String {
        parser.getAttributeValue(null, name)?.let { return it }
        val short = name.substringAfter(':')
        for (i in 0 until parser.attributeCount) {
            val k = parser.getAttributeName(i) ?: continue
            if (k.equals(name, ignoreCase = true) || k.substringAfter(':').equals(short, ignoreCase = true)) {
                return parser.getAttributeValue(i).orEmpty()
            }
        }
        return ""
    }

    private fun localName(rawName: String?): String {
        val name = rawName ?: return ""
        val idx = name.indexOf(':')
        return if (idx >= 0) name.substring(idx + 1) else name
    }

    private fun normalizeWhitespace(input: String): String =
        input.replace('\u00A0', ' ').replace(Regex("\\s+"), " ").trim()

    private fun cleanupInlineParagraph(input: String): String =
        input.split('\n')
            .map { it.replace('\u00A0', ' ').replace(Regex(" {2,}"), " ").trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
            .trim()

    private fun stripInlineMarkdown(input: String): String =
        input.replace("***", "").replace("**", "").replace("*", "").replace("~~", "").trim()
}
