package com.yueye.reader.core

import com.yueye.reader.data.BookRepository
import com.yueye.reader.data.StagedSegment
import com.yueye.reader.data.importFormat
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class EpubImporterTest {
    @get:Rule val temp = TemporaryFolder()

    private fun buildZip(entries: Map<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            for ((name, bytes) in entries) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private val tinyPng = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
        0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
        0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01,
        0x08, 0x02, 0x00, 0x00, 0x00, 0x90.toByte(), 0x77, 0x53, 0xDE.toByte()
    )

    @Test fun `extracts EPUB 2 with toc ncx cover author inline formatting and relative images`() {
        val epubBytes = buildZip(
            linkedMapOf(
                "mimetype" to "application/epub+zip".toByteArray(),
                "META-INF/container.xml" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
                      <rootfiles>
                        <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
                      </rootfiles>
                    </container>
                """.trimIndent().toByteArray(),
                "OEBPS/content.opf" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <package version="2.0" xmlns="http://www.idpf.org/2007/opf">
                      <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                        <dc:title>山海夜话</dc:title>
                        <dc:creator>林青松</dc:creator>
                        <meta name="cover" content="cover-img"/>
                      </metadata>
                      <manifest>
                        <item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>
                        <item id="cover-img" href="Images/cover.png" media-type="image/png"/>
                        <item id="fig1" href="Images/fig1.png" media-type="image/png"/>
                        <item id="ch1" href="Text/ch1.xhtml" media-type="application/xhtml+xml"/>
                        <item id="ch2" href="Text/ch2.xhtml" media-type="application/xhtml+xml"/>
                      </manifest>
                      <spine toc="ncx">
                        <itemref idref="ch1"/>
                        <itemref idref="ch2"/>
                      </spine>
                    </package>
                """.trimIndent().toByteArray(),
                "OEBPS/toc.ncx" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" version="2005-1">
                      <navMap>
                        <navPoint id="np1" playOrder="1">
                          <navLabel><text>第一章 雨夜山亭</text></navLabel>
                          <content src="Text/ch1.xhtml#top"/>
                          <navPoint id="np2" playOrder="2">
                            <navLabel><text>第二章 松风旧梦</text></navLabel>
                            <content src="Text/ch2.xhtml"/>
                          </navPoint>
                        </navPoint>
                      </navMap>
                    </ncx>
                """.trimIndent().toByteArray(),
                "OEBPS/Text/ch1.xhtml" to """
                    <!DOCTYPE html PUBLIC "-//W3C//DTD XHTML 1.1//EN" "http://www.w3.org/TR/xhtml11/DTD/xhtml11.dtd">
                    <html xmlns="http://www.w3.org/1999/xhtml">
                    <head><title>Chapter 1</title></head>
                    <body>
                      <h1>第一章 雨夜山亭</h1>
                      <p>窗外细雨&mdash;<strong>灯火</strong>摇曳，<em>远山</em>如黛。</p>
                      <blockquote>夜深闻松涛，心境自澄明。</blockquote>
                      <ul><li>清茶一盏</li></ul>
                      <hr/>
                      <p><img src="../Images/fig1.png" alt="山亭插图"/></p>
                    </body>
                    </html>
                """.trimIndent().toByteArray(),
                "OEBPS/Text/ch2.xhtml" to """
                    <html xmlns="http://www.w3.org/1999/xhtml">
                    <body>
                      <h2>第二章 松风旧梦</h2>
                      <p>次日清晨，云海翻涌。</p>
                    </body>
                    </html>
                """.trimIndent().toByteArray(),
                "OEBPS/Images/cover.png" to tinyPng,
                "OEBPS/Images/fig1.png" to tinyPng
            )
        )

        val staging = temp.newFolder("epub2")
        val result = EpubImporter.extract(ByteArrayInputStream(epubBytes), "fallback", staging)

        assertEquals("山海夜话", result.title)
        assertEquals("林青松", result.author)
        assertEquals("cover.png", result.coverPath)
        assertTrue(File(staging, "cover.png").isFile)
        assertEquals(2, result.parsedBook.chapters.size)
        assertEquals("第一章 雨夜山亭", result.parsedBook.chapters[0].title)
        assertEquals("第二章 松风旧梦", result.parsedBook.chapters[1].title)

        val source = File(staging, "source.txt")
        val ch0Blocks = result.parsedBook.blocks.filter { it.chapter == 0 }
        val texts = ch0Blocks.map { BookParser.readBlock(source, it) }
        assertTrue(texts.any { it.contains("**灯火**") && it.contains("*远山*") && it.contains("—") })
        assertTrue(ch0Blocks.any { it.kind == BlockKind.QUOTE })
        assertTrue(ch0Blocks.any { it.kind == BlockKind.LIST_ITEM })
        assertTrue(ch0Blocks.any { it.kind == BlockKind.RULE })
        val imgBlock = ch0Blocks.firstOrNull { it.kind == BlockKind.IMAGE }
        assertNotNull(imgBlock)
        assertEquals("山亭插图", imgBlock!!.imageAlt)
        assertTrue(File(staging, imgBlock.imagePath!!).isFile)
    }

    @Test fun `extracts EPUB 3 with nav xhtml cover-image property and svg image`() {
        val epubBytes = buildZip(
            linkedMapOf(
                "META-INF/container.xml" to """
                    <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
                      <rootfiles><rootfile full-path="EPUB/package.opf"/></rootfiles>
                    </container>
                """.trimIndent().toByteArray(),
                "EPUB/package.opf" to """
                    <package version="3.0" xmlns="http://www.idpf.org/2007/opf">
                      <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                        <dc:title>云海纪行</dc:title>
                        <dc:creator>苏晚</dc:creator>
                      </metadata>
                      <manifest>
                        <item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
                        <item id="cov" href="img/hero.png" media-type="image/png" properties="cover-image"/>
                        <item id="pic" href="img/map.png" media-type="image/png"/>
                        <item id="c1" href="ch1.xhtml" media-type="application/xhtml+xml"/>
                      </manifest>
                      <spine>
                        <itemref idref="nav"/>
                        <itemref idref="c1"/>
                      </spine>
                    </package>
                """.trimIndent().toByteArray(),
                "EPUB/nav.xhtml" to """
                    <html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops">
                      <body>
                        <nav epub:type="toc"><ol><li><a href="ch1.xhtml#s1">卷一 启程</a></li></ol></nav>
                      </body>
                    </html>
                """.trimIndent().toByteArray(),
                "EPUB/ch1.xhtml" to """
                    <html xmlns="http://www.w3.org/1999/xhtml" xmlns:xlink="http://www.w3.org/1999/xlink">
                      <body>
                        <svg><image xlink:href="img/map.png"/></svg>
                        <div>清晨出发，行囊轻便。</div>
                      </body>
                    </html>
                """.trimIndent().toByteArray(),
                "EPUB/img/hero.png" to tinyPng,
                "EPUB/img/map.png" to tinyPng
            )
        )

        val staging = temp.newFolder("epub3")
        val result = EpubImporter.extract(ByteArrayInputStream(epubBytes), "fallback", staging)
        assertEquals("云海纪行", result.title)
        assertEquals("苏晚", result.author)
        assertEquals("cover.png", result.coverPath)
        assertEquals(1, result.parsedBook.chapters.size)
        assertEquals("卷一 启程", result.parsedBook.chapters[0].title)
        assertTrue(result.parsedBook.blocks.any { it.kind == BlockKind.IMAGE })
    }

    @Test fun `rejects ZIP Slip traversal entries`() {
        val malicious = buildZip(mapOf("../escape.xml" to "evil".toByteArray()))
        val staging = temp.newFolder("zipslip")
        val err = assertThrows(IllegalArgumentException::class.java) {
            EpubImporter.extract(ByteArrayInputStream(malicious), "bad", staging)
        }
        assertTrue(err.message.orEmpty().contains("非法路径"))
        assertNull(EpubImporter.safeZipPath("../a"))
        assertNull(EpubImporter.safeZipPath("/abs/a.xml"))
        assertNull(EpubImporter.safeZipPath("a\\b.xml"))
    }

    @Test fun `rejects DRM encrypted EPUB while permitting font obfuscation`() {
        val drmXml = """
            <encryption xmlns="urn:oasis:names:tc:opendocument:xmlns:container"
                        xmlns:enc="http://www.w3.org/2001/04/xmlenc#">
              <enc:EncryptedData>
                <enc:EncryptionMethod Algorithm="http://www.w3.org/2001/04/xmlenc#aes128-cbc"/>
                <enc:CipherData><enc:CipherReference URI="OEBPS/ch1.xhtml"/></enc:CipherData>
              </enc:EncryptedData>
            </encryption>
        """.trimIndent().toByteArray()
        assertTrue(EpubImporter.hasNonFontDrm(drmXml))

        val fontOnlyXml = """
            <encryption xmlns="urn:oasis:names:tc:opendocument:xmlns:container"
                        xmlns:enc="http://www.w3.org/2001/04/xmlenc#">
              <enc:EncryptedData>
                <enc:EncryptionMethod Algorithm="http://www.idpf.org/2008/embedding"/>
                <enc:CipherData><enc:CipherReference URI="OEBPS/Fonts/serif.ttf"/></enc:CipherData>
              </enc:EncryptedData>
            </encryption>
        """.trimIndent().toByteArray()
        assertFalse(EpubImporter.hasNonFontDrm(fontOnlyXml))

        val drmEpub = buildZip(mapOf("META-INF/encryption.xml" to drmXml))
        val staging = temp.newFolder("drm")
        val err = assertThrows(IllegalArgumentException::class.java) {
            EpubImporter.extract(ByteArrayInputStream(drmEpub), "drm", staging)
        }
        assertEquals(EpubImporter.DRM_ERROR_MESSAGE, err.message)
    }

    @Test fun `multi-volume EPUB segments merge into single book preserving author and cover`() = runBlocking {
        assertEquals("EPUB", importFormat("雪山笔记 第1卷.epub"))
        val p1 = SeriesTitleParser.parseFileName("雪山笔记 第1卷.epub")
        val p2 = SeriesTitleParser.parseFileName("雪山笔记 第2卷.epub")
        assertEquals("雪山笔记", p1.baseTitle)
        assertEquals(p1.seriesKey, p2.seriesKey)

        val root = temp.newFolder("books-root")
        val repo = BookRepository(root)

        fun makeStaged(segId: String, fileName: String, chTitle: String, body: String, withCover: Boolean): StagedSegment {
            val stg = temp.newFolder("stg-$segId")
            if (withCover) File(stg, "cover.png").writeBytes(tinyPng)
            val parsedSeries = SeriesTitleParser.parseFileName(fileName)
            val snap = SegmentSnapshot(
                segmentId = segId,
                sourceName = fileName,
                format = "EPUB",
                sha256 = "sha-$segId",
                remoteBookId = null,
                importedAt = System.currentTimeMillis(),
                segmentLabel = parsedSeries.segmentLabel,
                chapters = listOf(BookParser.StructuredChapter(chTitle, listOf(BookParser.StructuredBlock.Paragraph(body))))
            )
            return StagedSegment(
                segmentId = segId,
                stagingDir = stg,
                snapshot = snap,
                parsedSeries = parsedSeries,
                rawTitle = "雪山笔记",
                format = "EPUB",
                sourceName = fileName,
                sha256 = "sha-$segId",
                remoteBookId = null,
                imageRelPaths = emptyList(),
                pdfPipelineVersion = 1,
                author = "陈远",
                coverRelPath = if (withCover) "cover.png" else null
            )
        }

        val book1 = repo.createBookFromSegment(makeStaged("s1", "雪山笔记 第1卷.epub", "第一章 初入雪岭", "第一卷正文内容。", withCover = true))
        assertEquals("雪山笔记", book1.title)
        assertEquals("陈远", book1.author)
        assertEquals("cover.png", book1.cover)
        assertTrue(File(book1.dir, "cover.png").isFile)

        val merged = repo.appendSegment(book1.id, makeStaged("s2", "雪山笔记 第2卷.epub", "第二章 风雪归途", "第二卷正文内容。", withCover = false))
        assertFalse(merged.duplicate)
        assertEquals(2, merged.book.chapters.size)
        assertEquals("陈远", merged.book.author)
        assertEquals("cover.png", merged.book.cover)
    }

    @Test fun `handles DOCTYPE internal DTD subsets GBK and UTF16LE XML encodings and mixed DRM`() {
        // 1. DOCTYPE with internal DTD subset containing '>' inside <!ENTITY ...>
        val dtdXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE html PUBLIC "-//W3C//DTD XHTML 1.1//EN" "http://www.w3.org/TR/xhtml11/DTD/xhtml11.dtd" [
              <!ENTITY nbsp "&#160;">
              <!ENTITY mdash "&#8212;">
            ]>
            <html xmlns="http://www.w3.org/1999/xhtml">
            <body><h1>第一章</h1><p>青松&mdash;明月&euro;。</p></body>
            </html>
        """.trimIndent().toByteArray(Charsets.UTF_8)
        val preprocessedDtd = EpubImporter.preprocessXmlForPullParser(dtdXml).toString(Charsets.UTF_8)
        assertFalse("Internal DTD subset must be fully stripped without dangling ]>", preprocessedDtd.contains("]>"))
        assertTrue(preprocessedDtd.contains("青松—明月€。"))

        // 2. GBK declared XML encoding + UTF-16LE BOM XHTML inside EPUB
        val gbkCharset = java.nio.charset.Charset.forName("GBK")
        val opfGbk = """
            <?xml version="1.0" encoding="GBK"?>
            <package version="2.0" xmlns="http://www.idpf.org/2007/opf">
              <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                <dc:title>古籍孤本</dc:title>
                <dc:creator>宋清</dc:creator>
              </metadata>
              <manifest>
                <item id="c1" href="ch1.xhtml" media-type="application/xhtml+xml"/>
              </manifest>
              <spine><itemref idref="c1"/></spine>
            </package>
        """.trimIndent().toByteArray(gbkCharset)
        val ch1Utf16Le = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + """
            <?xml version="1.0" encoding="UTF-16"?>
            <!DOCTYPE html [<!ENTITY copy "&#169;">]>
            <html xmlns="http://www.w3.org/1999/xhtml">
            <body><div><div><p>双层嵌套&mdash;<strong>清晰呈现</strong>。</p></div></div></body>
            </html>
        """.trimIndent().toByteArray(Charsets.UTF_16LE)

        val epubBytes = buildZip(
            linkedMapOf(
                "META-INF/container.xml" to """
                    <container version="1.0"><rootfiles><rootfile full-path="content.opf"/></rootfiles></container>
                """.trimIndent().toByteArray(),
                "content.opf" to opfGbk,
                "ch1.xhtml" to ch1Utf16Le
            )
        )
        val staging = temp.newFolder("epub-encodings")
        val res = EpubImporter.extract(ByteArrayInputStream(epubBytes), "fallback", staging)
        assertEquals("古籍孤本", res.title)
        assertEquals("宋清", res.author)
        val bodyText = BookParser.readBlock(File(staging, "source.txt"), res.parsedBook.blocks.first())
        assertTrue("Expected formatted text from UTF-16LE XHTML, got: $bodyText", bodyText.contains("双层嵌套—**清晰呈现**。"))

        // 3. Mixed encryption.xml: font obfuscation + encrypted XHTML must still be rejected as DRM
        val mixedEncXml = """
            <encryption xmlns="urn:oasis:names:tc:opendocument:xmlns:container"
                        xmlns:enc="http://www.w3.org/2001/04/xmlenc#">
              <enc:EncryptedData>
                <enc:EncryptionMethod Algorithm="http://www.idpf.org/2008/embedding"/>
                <enc:CipherData><enc:CipherReference URI="Fonts/a.otf"/></enc:CipherData>
              </enc:EncryptedData>
              <enc:EncryptedData>
                <enc:EncryptionMethod Algorithm="http://www.w3.org/2001/04/xmlenc#aes128-cbc"/>
                <enc:CipherData><enc:CipherReference URI="Text/ch1.xhtml"/></enc:CipherData>
              </enc:EncryptedData>
            </encryption>
        """.trimIndent().toByteArray()
        assertTrue(EpubImporter.hasNonFontDrm(mixedEncXml))
    }
}
