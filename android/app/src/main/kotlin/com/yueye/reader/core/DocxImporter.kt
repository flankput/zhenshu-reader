package com.yueye.reader.core

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Xml
import androidx.core.graphics.scale
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.Reader
import java.util.zip.ZipInputStream
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler

/**
 * 零重型依赖原生 DOCX 解析器：
 * 仅使用标准 ZipInputStream + XmlPullParser 解析 Google Docs / Word 导出的 .docx 文件。
 */
object DocxImporter {
    const val MAX_INPUT_BYTES = 100L * 1024 * 1024
    const val MAX_ENTRIES = 5000
    const val MAX_UNCOMPRESSED_BYTES = 512L * 1024 * 1024
    const val MAX_XML_BYTES = 32 * 1024 * 1024
    const val MAX_RENDER_EDGE = 1600
    const val MAX_IMAGE_BYTES = 8L * 1024 * 1024
    const val MAX_TOTAL_IMAGE_BYTES = 160L * 1024 * 1024

    internal fun safeZipPath(name: String): String? {
        if (name.contains('\\') || name.contains('\u0000')) return null
        if (name.startsWith('/') || name.contains(':')) return null
        val parts = name.split('/').filter { it.isNotEmpty() && it != "." }
        if (parts.isEmpty() || parts.any { it == ".." }) return null
        return parts.joinToString("/")
    }

    internal fun newPullParser(): XmlPullParser {
        runCatching { XmlPullParserFactory.newInstance()?.apply { isNamespaceAware = false }?.newPullParser() }
            .getOrNull()?.let { return it }
        runCatching { Xml.newPullParser() }.getOrNull()?.let { return it }
        return SaxPullParserAdapter()
    }

    /** 仅在 Android JVM 桩测试（Xml.newPullParser() 返回 null）时使用标准 SAX 适配 XmlPullParser。 */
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
            val factory = SAXParserFactory.newInstance().apply { isNamespaceAware = false }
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

    fun import(file: File, title: String, staging: File): ParsedBook {
        require(file.isFile && file.length() in 1..MAX_INPUT_BYTES) { "DOCX 文件无效或超过 100 MiB 限制" }
        return file.inputStream().use { import(it, title, staging) }
    }

    fun import(input: InputStream, title: String, staging: File): ParsedBook {
        require(staging.isDirectory || staging.mkdirs()) { "无法创建导入目录" }

        var documentXml: ByteArray? = null
        var relsXml: ByteArray? = null
        var stylesXml: ByteArray? = null
        val rawMediaDir = File(staging, "docx-raw-media")
        val mediaFiles = LinkedHashMap<String, File>()

        var entries = 0
        var totalBytes = 0L
        val buffer = ByteArray(64 * 1024)

        try {
            ZipInputStream(input).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    entries++
                    require(entries <= MAX_ENTRIES) { "DOCX 内条目数量超过 $MAX_ENTRIES 限制" }
                    val safePath = requireNotNull(safeZipPath(entry.name)) {
                        "DOCX 含非法路径（绝对路径、盘符或 ../），已取消导入"
                    }
                    if (entry.isDirectory) {
                        zip.closeEntry()
                        continue
                    }

                    val lower = safePath.lowercase()
                    when {
                        lower == "word/document.xml" || lower == "word/_rels/document.xml.rels" || lower == "word/styles.xml" -> {
                            val out = ByteArrayOutputStream()
                            var entryBytes = 0L
                            while (true) {
                                val n = zip.read(buffer)
                                if (n < 0) break
                                entryBytes += n
                                totalBytes += n
                                require(entryBytes <= MAX_XML_BYTES) { "DOCX XML 文件过大：$safePath" }
                                require(totalBytes <= MAX_UNCOMPRESSED_BYTES) { "DOCX 解压后超过 512 MB 限制" }
                                out.write(buffer, 0, n)
                            }
                            when (lower) {
                                "word/document.xml" -> documentXml = out.toByteArray()
                                "word/_rels/document.xml.rels" -> relsXml = out.toByteArray()
                                "word/styles.xml" -> stylesXml = out.toByteArray()
                            }
                        }
                        lower.startsWith("word/media/") -> {
                            rawMediaDir.mkdirs()
                            val safeName = safePath.removePrefix("word/media/").replace('/', '_')
                            val outFile = File(rawMediaDir, safeName)
                            require(outFile.canonicalPath.startsWith(rawMediaDir.canonicalPath + File.separator)) {
                                "非法 DOCX 图片路径：$safePath"
                            }
                            var entryBytes = 0L
                            outFile.outputStream().use { target ->
                                while (true) {
                                    val n = zip.read(buffer)
                                    if (n < 0) break
                                    entryBytes += n
                                    totalBytes += n
                                    require(entryBytes <= MAX_TOTAL_IMAGE_BYTES) { "DOCX 内嵌图片超过限制" }
                                    require(totalBytes <= MAX_UNCOMPRESSED_BYTES) { "DOCX 解压后超过 512 MB 限制" }
                                    target.write(buffer, 0, n)
                                }
                            }
                            mediaFiles[safePath] = outFile
                        }
                        else -> {
                            var entryBytes = 0L
                            while (true) {
                                val n = zip.read(buffer)
                                if (n < 0) break
                                entryBytes += n
                                totalBytes += n
                                require(totalBytes <= MAX_UNCOMPRESSED_BYTES) { "DOCX 解压后超过 512 MB 限制" }
                            }
                        }
                    }
                    zip.closeEntry()
                }
            }

            val docBytes = requireNotNull(documentXml) { "DOCX 缺少 word/document.xml，无法导入" }
            val relsMap = relsXml?.let { parseRelationships(it) } ?: emptyMap()
            val styleNames = stylesXml?.let { parseStyles(it) } ?: emptyMap()

            val imageDir = File(staging, "docx-images")
            var imageCounter = 0
            var totalSavedImages = 0L
            val savedByMediaPath = LinkedHashMap<String, String>()

            fun resolveAndSaveImage(rId: String): String? {
                val targetPath = relsMap[rId] ?: return null
                savedByMediaPath[targetPath]?.let { return it }
                val rawFile = mediaFiles[targetPath]
                    ?: mediaFiles.entries.firstOrNull { it.key.equals(targetPath, ignoreCase = true) }?.value
                    ?: return null
                if (!rawFile.isFile || rawFile.length() == 0L) return null

                imageDir.mkdirs()
                imageCounter++
                val ext = rawFile.extension.lowercase().ifBlank { "png" }
                val relOut = saveProcessedImage(rawFile, imageDir, imageCounter, ext) ?: return null
                val outFile = File(staging, relOut)
                totalSavedImages += outFile.length()
                require(totalSavedImages <= MAX_TOTAL_IMAGE_BYTES) { "DOCX 图片总大小超过 160 MiB 限制" }
                savedByMediaPath[targetPath] = relOut
                return relOut
            }

            val parsedElements = parseDocumentXml(docBytes, styleNames)
            val fallbackTitle = title.ifBlank { "未命名文档" }
            val chapters = buildChapters(parsedElements, fallbackTitle, ::resolveAndSaveImage)
            val sanitized = ChapterSanitizer.sanitizeStructured(chapters, fallbackTitle)
            return BookParser.writeStructured(sanitized, fallbackTitle, staging)
        } finally {
            rawMediaDir.deleteRecursively()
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
            // 纯 JVM 单元测试环境下 BitmapFactory 为桩实现：直接拷贝原始有效图片字节
            if (rawFile.length() > MAX_IMAGE_BYTES) return null
            val outName = "$baseName.$origExt"
            rawFile.copyTo(File(imageDir, outName), overwrite = true)
            return "docx-images/$outName"
        }

        val longest = maxOf(bounds.outWidth, bounds.outHeight)
        if (longest <= MAX_RENDER_EDGE && rawFile.length() <= MAX_IMAGE_BYTES) {
            val outName = "$baseName.$origExt"
            rawFile.copyTo(File(imageDir, outName), overwrite = true)
            return "docx-images/$outName"
        }

        var sample = 1
        while (longest / sample > MAX_RENDER_EDGE * 2) {
            sample *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = BitmapFactory.decodeFile(rawFile.absolutePath, decodeOpts) ?: return null
        val scaled = try {
            val curLongest = maxOf(decoded.width, decoded.height)
            if (curLongest > MAX_RENDER_EDGE) {
                val scale = MAX_RENDER_EDGE.toDouble() / curLongest.toDouble()
                val w = (decoded.width * scale).toInt().coerceAtLeast(1)
                val h = (decoded.height * scale).toInt().coerceAtLeast(1)
                decoded.scale(w, h)
            } else {
                decoded
            }
        } catch (t: Throwable) {
            decoded.recycle()
            throw t
        }

        try {
            if (scaled.hasAlpha()) {
                val pngOut = ByteArrayOutputStream().use { buf ->
                    if (scaled.compress(Bitmap.CompressFormat.PNG, 100, buf)) buf.toByteArray() else null
                }
                if (pngOut != null && pngOut.size <= MAX_IMAGE_BYTES) {
                    val outName = "$baseName.png"
                    File(imageDir, outName).writeBytes(pngOut)
                    return "docx-images/$outName"
                }
            }
            for (quality in 90 downTo 35 step 5) {
                val jpgOut = ByteArrayOutputStream().use { buf ->
                    if (scaled.compress(Bitmap.CompressFormat.JPEG, quality, buf)) buf.toByteArray() else null
                }
                if (jpgOut != null && jpgOut.size <= MAX_IMAGE_BYTES) {
                    val outName = "$baseName.jpg"
                    File(imageDir, outName).writeBytes(jpgOut)
                    return "docx-images/$outName"
                }
            }
            return null
        } finally {
            if (scaled !== decoded) scaled.recycle()
            decoded.recycle()
        }
    }

    internal fun parseRelationships(xmlBytes: ByteArray): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        val parser = newPullParser()
        parser.setInput(ByteArrayInputStream(xmlBytes), "UTF-8")
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG && localName(parser.name) == "Relationship") {
                val id = parser.getAttributeValue(null, "Id")
                val target = parser.getAttributeValue(null, "Target")
                val type = parser.getAttributeValue(null, "Type").orEmpty()
                if (!id.isNullOrBlank() && !target.isNullOrBlank() &&
                    (type.isEmpty() || type.contains("image", ignoreCase = true))
                ) {
                    val clean = target.trim().removePrefix("/").removePrefix("./")
                    val normalized = if (clean.startsWith("word/", ignoreCase = true)) clean else "word/$clean"
                    safeZipPath(normalized)?.let { result[id] = it }
                }
            }
            event = parser.next()
        }
        return result
    }

    internal fun parseStyles(xmlBytes: ByteArray): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        val parser = newPullParser()
        parser.setInput(ByteArrayInputStream(xmlBytes), "UTF-8")
        var currentStyleId: String? = null
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (localName(parser.name)) {
                        "style" -> {
                            currentStyleId = parser.getAttributeValue(null, "w:styleId")
                                ?: parser.getAttributeValue(null, "styleId")
                        }
                        "name" -> {
                            val nameVal = parser.getAttributeValue(null, "w:val")
                                ?: parser.getAttributeValue(null, "val")
                            if (!currentStyleId.isNullOrBlank() && !nameVal.isNullOrBlank()) {
                                result[currentStyleId] = nameVal
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (localName(parser.name) == "style") currentStyleId = null
                }
            }
            event = parser.next()
        }
        return result
    }

    private sealed class DocElement {
        data class Paragraph(
            val role: ParagraphRole,
            val text: String,
            val plainText: String,
            val images: List<Pair<String, String>>
        ) : DocElement()
    }

    private enum class ParagraphRole {
        CHAPTER_HEADING, SUBHEADING, QUOTE, LIST_ITEM, BODY
    }

    private fun classifyParagraphRole(
        styleId: String?,
        styleNames: Map<String, String>,
        outlineLvl: Int?,
        hasNumPr: Boolean
    ): ParagraphRole {
        val candidates = listOfNotNull(styleId, styleId?.let { styleNames[it] })
            .map { it.trim().lowercase().replace(Regex("\\s+"), "") }

        for (c in candidates) {
            if (c == "heading1" || c == "heading2" || c == "1" || c == "2" ||
                c == "标题1" || c == "标题2" || c == "title" || c == "subtitle"
            ) {
                return ParagraphRole.CHAPTER_HEADING
            }
            if (c.startsWith("heading") || c.startsWith("标题")) {
                val num = c.removePrefix("heading").removePrefix("标题").toIntOrNull()
                if (num != null) {
                    return if (num <= 2) ParagraphRole.CHAPTER_HEADING else ParagraphRole.SUBHEADING
                }
            }
            if (c.contains("quote") || c.contains("引用")) {
                return ParagraphRole.QUOTE
            }
            if (c.contains("list") || c.contains("列表")) {
                return ParagraphRole.LIST_ITEM
            }
        }
        if (outlineLvl != null) {
            return if (outlineLvl <= 1) ParagraphRole.CHAPTER_HEADING else ParagraphRole.SUBHEADING
        }
        if (hasNumPr) return ParagraphRole.LIST_ITEM
        return ParagraphRole.BODY
    }

    private fun parseDocumentXml(xmlBytes: ByteArray, styleNames: Map<String, String>): List<DocElement> {
        val elements = mutableListOf<DocElement>()
        val parser = newPullParser()
        parser.setInput(ByteArrayInputStream(xmlBytes), "UTF-8")

        var inParagraph = false
        var inPPr = false
        var inRun = false
        var inRPr = false
        var inText = false

        var styleId: String? = null
        var outlineLvl: Int? = null
        var hasNumPr = false

        var bold = false
        var italic = false
        var strike = false
        val runText = StringBuilder()

        val styledBuf = StringBuilder()
        val plainBuf = StringBuilder()
        val images = mutableListOf<Pair<String, String>>()
        var lastDocPrAlt = ""

        fun flushRun(applyInlineMarkup: Boolean) {
            if (runText.isEmpty()) return
            val raw = runText.toString()
            runText.setLength(0)
            plainBuf.append(raw)
            if (!applyInlineMarkup || (!bold && !italic && !strike) || raw.isBlank()) {
                styledBuf.append(raw)
                return
            }
            val leading = raw.takeWhile { it.isWhitespace() }
            val trailing = raw.takeLastWhile { it.isWhitespace() }
            val core = raw.substring(leading.length, raw.length - trailing.length)
            if (core.isEmpty()) {
                styledBuf.append(raw)
                return
            }
            var formatted = core
            if (bold && italic) formatted = "***$formatted***"
            else if (bold) formatted = "**$formatted**"
            else if (italic) formatted = "*$formatted*"
            if (strike) formatted = "~~$formatted~~"
            styledBuf.append(leading).append(formatted).append(trailing)
        }

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val tag = localName(parser.name)
                    when (tag) {
                        "p" -> {
                            inParagraph = true
                            styleId = null
                            outlineLvl = null
                            hasNumPr = false
                            styledBuf.setLength(0)
                            plainBuf.setLength(0)
                            images.clear()
                            lastDocPrAlt = ""
                        }
                        "pPr" -> if (inParagraph) inPPr = true
                        "pStyle" -> if (inPPr) {
                            styleId = parser.getAttributeValue(null, "w:val")
                                ?: parser.getAttributeValue(null, "val")
                        }
                        "outlineLvl" -> if (inPPr) {
                            val raw = parser.getAttributeValue(null, "w:val")
                                ?: parser.getAttributeValue(null, "val")
                            outlineLvl = raw?.toIntOrNull()
                        }
                        "numPr" -> if (inPPr) hasNumPr = true
                        "r" -> if (inParagraph) {
                            inRun = true
                            bold = false
                            italic = false
                            strike = false
                            runText.setLength(0)
                        }
                        "rPr" -> if (inRun) inRPr = true
                        "b" -> if (inRPr) {
                            val v = parser.getAttributeValue(null, "w:val")
                                ?: parser.getAttributeValue(null, "val")
                            bold = v == null || (v != "0" && !v.equals("false", ignoreCase = true))
                        }
                        "i" -> if (inRPr) {
                            val v = parser.getAttributeValue(null, "w:val")
                                ?: parser.getAttributeValue(null, "val")
                            italic = v == null || (v != "0" && !v.equals("false", ignoreCase = true))
                        }
                        "strike", "dstrike" -> if (inRPr) {
                            val v = parser.getAttributeValue(null, "w:val")
                                ?: parser.getAttributeValue(null, "val")
                            strike = v == null || (v != "0" && !v.equals("false", ignoreCase = true))
                        }
                        "t" -> if (inRun) inText = true
                        "br" -> if (inRun) runText.append('\n')
                        "tab" -> if (inRun) runText.append('\t')
                        "docPr" -> if (inParagraph) {
                            val descr = parser.getAttributeValue(null, "descr").orEmpty().trim()
                            val nameAttr = parser.getAttributeValue(null, "name").orEmpty().trim()
                            lastDocPrAlt = descr.ifBlank { nameAttr }
                        }
                        "blip" -> if (inParagraph) {
                            val rId = parser.getAttributeValue(null, "r:embed")
                                ?: parser.getAttributeValue(null, "embed")
                                ?: parser.getAttributeValue(null, "r:link")
                            if (!rId.isNullOrBlank()) {
                                images += rId to lastDocPrAlt.ifBlank { "插图" }
                            }
                        }
                        "imagedata" -> if (inParagraph) {
                            val rId = parser.getAttributeValue(null, "r:id")
                                ?: parser.getAttributeValue(null, "id")
                            if (!rId.isNullOrBlank()) {
                                images += rId to lastDocPrAlt.ifBlank { "插图" }
                            }
                        }
                    }
                }
                XmlPullParser.TEXT -> {
                    if (inText) runText.append(parser.text)
                }
                XmlPullParser.END_TAG -> {
                    val tag = localName(parser.name)
                    when (tag) {
                        "t" -> inText = false
                        "rPr" -> inRPr = false
                        "r" -> {
                            if (inRun) {
                                val prelimRole = classifyParagraphRole(styleId, styleNames, outlineLvl, hasNumPr)
                                flushRun(applyInlineMarkup = prelimRole != ParagraphRole.CHAPTER_HEADING)
                                inRun = false
                            }
                        }
                        "pPr" -> inPPr = false
                        "p" -> {
                            if (inParagraph) {
                                val role = classifyParagraphRole(styleId, styleNames, outlineLvl, hasNumPr)
                                val text = styledBuf.toString().trim()
                                val plain = plainBuf.toString().trim()
                                if (text.isNotEmpty() || images.isNotEmpty()) {
                                    elements += DocElement.Paragraph(role, text, plain, images.toList())
                                }
                                inParagraph = false
                            }
                        }
                    }
                }
            }
            event = parser.next()
        }
        return elements
    }

    private fun buildChapters(
        elements: List<DocElement>,
        fallbackTitle: String,
        resolveImage: (String) -> String?
    ): List<BookParser.StructuredChapter> {
        val hasStyledChapters = elements.any {
            it is DocElement.Paragraph && it.role == ParagraphRole.CHAPTER_HEADING
        }

        val chapters = mutableListOf<BookParser.StructuredChapter>()
        var currentTitle = fallbackTitle
        var currentBlocks = mutableListOf<BookParser.StructuredBlock>()
        var hasHeading = false

        fun flushChapter() {
            if (currentBlocks.isNotEmpty() || hasHeading) {
                chapters += BookParser.StructuredChapter(currentTitle, currentBlocks.toList())
            }
            currentBlocks = mutableListOf()
        }

        for (el in elements) {
            if (el !is DocElement.Paragraph) continue
            val isTextFallbackHeading = !hasStyledChapters &&
                el.role == ParagraphRole.BODY &&
                el.images.isEmpty() &&
                PdfPages.isStandaloneChapter(el.plainText)

            if (el.role == ParagraphRole.CHAPTER_HEADING || isTextFallbackHeading) {
                if (currentBlocks.isNotEmpty() || hasHeading) {
                    flushChapter()
                }
                hasHeading = true
                currentTitle = el.plainText.ifBlank { fallbackTitle }
            } else {
                if (el.text.isNotBlank()) {
                    currentBlocks += when (el.role) {
                        ParagraphRole.SUBHEADING -> BookParser.StructuredBlock.Subheading(el.plainText)
                        ParagraphRole.QUOTE -> BookParser.StructuredBlock.Quote(el.text)
                        ParagraphRole.LIST_ITEM -> BookParser.StructuredBlock.ListItem("- ${el.text}")
                        else -> BookParser.StructuredBlock.Paragraph(el.text)
                    }
                }
                for ((rId, alt) in el.images) {
                    val savedRel = resolveImage(rId) ?: continue
                    currentBlocks += BookParser.StructuredBlock.Image(savedRel, alt)
                }
            }
        }
        flushChapter()
        if (chapters.isEmpty()) {
            chapters += BookParser.StructuredChapter(fallbackTitle, emptyList())
        }
        return chapters
    }

    private fun localName(rawName: String?): String {
        val name = rawName ?: return ""
        val idx = name.indexOf(':')
        return if (idx >= 0) name.substring(idx + 1) else name
    }
}
