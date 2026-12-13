package com.yueye.reader.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DocxImporterTest {
    @get:Rule val temp = TemporaryFolder()

    private fun buildZipBytes(entries: Map<String, ByteArray>): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            for ((name, data) in entries) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(data)
                zos.closeEntry()
            }
        }
        return baos.toByteArray()
    }

    @Test fun `safeZipPath rejects traversal drive letters and absolute paths`() {
        assertNull(DocxImporter.safeZipPath("../word/document.xml"))
        assertNull(DocxImporter.safeZipPath("/etc/passwd"))
        assertNull(DocxImporter.safeZipPath("C:\\windows\\win.ini"))
        assertNull(DocxImporter.safeZipPath("word\\document.xml"))
        assertEquals("word/document.xml", DocxImporter.safeZipPath("./word/document.xml"))
    }

    @Test fun `imports docx with headings inline styles quotes lists images and strips leading TOC`() {
        val relsXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="media/pic1.png"/>
            </Relationships>
        """.trimIndent().toByteArray()

        val stylesXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:style w:type="paragraph" w:styleId="Title1"><w:name w:val="heading 1"/></w:style>
              <w:style w:type="paragraph" w:styleId="Sub3"><w:name w:val="heading 3"/></w:style>
            </w:styles>
        """.trimIndent().toByteArray()

        val documentXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                        xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"
                        xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"
                        xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing">
              <w:body>
                <w:p><w:pPr><w:pStyle w:val="Title1"/></w:pPr><w:r><w:t>章节目录</w:t></w:r></w:p>
                <w:p><w:pPr><w:pStyle w:val="Heading2"/></w:pPr><w:r><w:t>第一章 初遇（500 字）</w:t></w:r></w:p>
                <w:p><w:pPr><w:pStyle w:val="Heading2"/></w:pPr><w:r><w:t>第二章 重逢（800 字）</w:t></w:r></w:p>

                <w:p><w:pPr><w:pStyle w:val="Title1"/></w:pPr><w:r><w:t>第一章 初遇</w:t></w:r></w:p>
                <w:p><w:pPr><w:pStyle w:val="Sub3"/></w:pPr><w:r><w:t>第一节 雨夜</w:t></w:r></w:p>
                <w:p>
                  <w:r><w:t>这是</w:t></w:r>
                  <w:r><w:rPr><w:b/></w:rPr><w:t>加粗</w:t></w:r>
                  <w:r><w:rPr><w:i/></w:rPr><w:t>斜体</w:t></w:r>
                  <w:r><w:rPr><w:strike/></w:rPr><w:t>删除</w:t></w:r>
                  <w:r><w:t>正文。</w:t></w:r>
                </w:p>
                <w:p><w:pPr><w:pStyle w:val="Quote"/></w:pPr><w:r><w:t>一段引用语录</w:t></w:r></w:p>
                <w:p><w:pPr><w:numPr><w:ilvl w:val="0"/></w:numPr></w:pPr><w:r><w:t>清单条目</w:t></w:r></w:p>
                <w:p><w:r><w:drawing><wp:docPr descr="风景图"/><a:blip r:embed="rId1"/></w:drawing></w:r></w:p>

                <w:p><w:pPr><w:pStyle w:val="Heading2"/></w:pPr><w:r><w:t>第二章 重逢</w:t></w:r></w:p>
                <w:p><w:r><w:t>第二章正文。</w:t></w:r></w:p>
              </w:body>
            </w:document>
        """.trimIndent().toByteArray()

        val fakePng = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val zipBytes = buildZipBytes(
            mapOf(
                "word/_rels/document.xml.rels" to relsXml,
                "word/styles.xml" to stylesXml,
                "word/document.xml" to documentXml,
                "word/media/pic1.png" to fakePng
            )
        )

        val staging = temp.newFolder("docx-stage")
        val parsed = DocxImporter.import(zipBytes.inputStream(), "测试文档", staging)
        val source = File(staging, "source.txt")

        assertEquals(listOf("第一章 初遇", "第二章 重逢"), parsed.chapters.map { it.title })
        assertEquals(setOf("docx-images/img-000001.png"), parsed.images)
        assertTrue(File(staging, "docx-images/img-000001.png").isFile)

        val ch0 = parsed.blocks.filter { it.chapter == 0 }
        assertEquals(BlockKind.SUBHEADING, ch0[0].kind)
        assertEquals("第一节 雨夜", BookParser.readBlock(source, ch0[0]))
        assertEquals(BlockKind.PARAGRAPH, ch0[1].kind)
        assertEquals("这是**加粗***斜体*~~删除~~正文。", BookParser.readBlock(source, ch0[1]))
        assertEquals(BlockKind.QUOTE, ch0[2].kind)
        assertEquals("一段引用语录", BookParser.readBlock(source, ch0[2]))
        assertEquals(BlockKind.LIST_ITEM, ch0[3].kind)
        assertEquals("- 清单条目", BookParser.readBlock(source, ch0[3]))
        assertEquals(BlockKind.IMAGE, ch0[4].kind)
        assertEquals("风景图", ch0[4].imageAlt)
    }

    @Test fun `rejects docx zip with path traversal`() {
        val badZip = buildZipBytes(
            mapOf(
                "../evil.txt" to "bad".toByteArray(),
                "word/document.xml" to "<w:document/>".toByteArray()
            )
        )
        val staging = temp.newFolder("docx-bad")
        val err = runCatching { DocxImporter.import(badZip.inputStream(), "恶意", staging) }.exceptionOrNull()
        assertTrue(err is IllegalArgumentException)
        assertTrue(err?.message.orEmpty().contains("非法路径"))
    }
}
