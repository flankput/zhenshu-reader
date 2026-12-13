package com.yueye.reader.core

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.charset.Charset

class BookParserTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun `txt recognizes only approved headings and no pseudo chapters`() {
        val file = File(temp.root, "book.txt").apply { writeText("前言\n123\n第一章 开端\n正文\n1\n第二回 转折\n结束\n第三节 不拆\n第四卷 新篇\n终") }
        val p = BookParser.parse(file.inputStream(), file.name, "书", temp.root)
        assertEquals(listOf("书", "第一章 开端", "第二回 转折", "第四卷 新篇"), p.chapters.map { it.title })
        assertEquals(3, p.chapters.size - 1)
        assertEquals("前言\n123", BookParser.readBlock(File(temp.root, "source.txt"), p.blocks.first()))
    }

    @Test fun `unheaded text is exactly one chapter`() {
        val file = File(temp.root, "plain.txt").apply { writeText("一行\n两行\n123\n没有标题") }
        val p = BookParser.parse(file.inputStream(), file.name, "整本", temp.root)
        assertEquals(1, p.chapters.size)
        assertEquals("整本", p.chapters.single().title)
    }

    @Test fun `markdown only h1 h2 split chapters while h3 and list become subheading and list item`() {
        val file = File(temp.root, "book.md").apply { writeText("# 书名\n序言正文\n### 不拆\n- 列表一\n![图](images/1.jpg)\n<img alt=\"二\" src='images/二.png'>\n[远](https://x/y.jpg)\n## 下一章\n内容") }
        val p = BookParser.parse(file.inputStream(), file.name, "书", temp.root)
        assertEquals(2, p.chapters.size)
        assertEquals(setOf("images/1.jpg", "images/二.png"), p.images)
        assertEquals(2, p.blocks.count { it.kind == BlockKind.IMAGE })
        assertEquals(1, p.blocks.count { it.kind == BlockKind.SUBHEADING })
        assertEquals(1, p.blocks.count { it.kind == BlockKind.LIST_ITEM })
        val headings = p.blocks.filter { it.kind == BlockKind.HEADING }.map { BookParser.readBlock(File(temp.root, "source.txt"), it) }
        assertEquals(listOf("书名", "下一章"), headings)
        val sub = p.blocks.first { it.kind == BlockKind.SUBHEADING }
        assertEquals("不拆", BookParser.readBlock(File(temp.root, "source.txt"), sub))
    }

    @Test fun `image path rejects traversal remote and absolute`() {
        assertNull(BookParser.normalizeRelativeImage("../secret.jpg"))
        assertNull(BookParser.normalizeRelativeImage("https://example.com/a.jpg"))
        assertNull(BookParser.normalizeRelativeImage("file:///etc/passwd"))
        assertNull(BookParser.normalizeRelativeImage("/abs.jpg"))
        assertEquals("images/a%20b.jpg", BookParser.normalizeRelativeImage("images/a%20b.jpg"))
    }

    @Test fun `markdown body after headings and images reads its own complete source range`() {
        val content = "序言\n\n## 第一章 开始\n第一段。\n![远山](images/hill.jpg)\n图片后的段落。\n\n## 第二章 转折\n最后一段。"
        val parsed = BookParser.parse(content.byteInputStream(), "illustrated.md", "图文", temp.root)
        val source = File(temp.root, "source.txt")
        val paragraphs = parsed.blocks.filter { it.kind == BlockKind.PARAGRAPH }
        assertEquals(listOf("序言", "第一段。", "图片后的段落。", "最后一段。"),
            paragraphs.map { BookParser.readBlock(source, it) })
        assertTrue(parsed.blocks.zipWithNext().all { (previous, next) -> previous.end <= next.start })
        val bytesBeforeRepair = source.readBytes()
        val repaired = BookParser.reindex(source, "图文", markdown = true)
        assertEquals(parsed.chapters, repaired.chapters)
        assertEquals(parsed.blocks, repaired.blocks)
        assertArrayEquals(bytesBeforeRepair, source.readBytes())
    }

    @Test fun `txt chapter blocks never cross blank lines into a neighboring chapter`() {
        val content = "序言\n\n第一章 开始\n\n第一章独有的段落。\n\n第一章末行。\n\n第二章 转折\n\n第二章独有的段落。\n\n第二章末行。"
        val parsed = BookParser.parse(content.byteInputStream(), "novel.txt", "小说", temp.root)
        val source = File(temp.root, "source.txt")
        val second = parsed.chapters.last()
        val blocks = parsed.blocks.subList(second.blockStart, second.blockEnd)
        assertTrue(blocks.all { it.start >= second.start && it.end <= second.end })
        assertEquals(listOf("第二章 转折", "第二章独有的段落。", "第二章末行。"),
            blocks.map { BookParser.readBlock(source, it) })
        assertEquals(parsed.blocks, BookParser.reindex(source, "小说", markdown = false).blocks)
    }

    @Test fun `long unheaded paragraph reads all characters including surrogate pairs`() {
        val body = "长".repeat(30_000) + "😀结束"
        val file = File(temp.root, "long.txt").apply { writeText(body) }
        val p = BookParser.parse(file.inputStream(), file.name, "长段落", temp.root)
        assertEquals(1, p.chapters.size)
        assertEquals(2, p.blocks.size)
        val source = File(temp.root, "source.txt")
        assertEquals(body, p.blocks.joinToString("") { BookParser.readBlock(source, it) })
        assertTrue(p.blocks.all { it.end - it.start <= 24 * 1024 })
        assertTrue(p.blocks.all { block -> block.start >= 0 && block.end <= source.readText(Charsets.UTF_16).length })
        assertEquals(24 * 1024, p.blocks.first().end - p.blocks.first().start)
    }

    @Test fun `utf8 probe boundary preserves a multibyte character`() {
        val body = "a".repeat(8191) + "中文结束"
        val p = BookParser.parse(body.byteInputStream(), "probe.txt", "探测", temp.root)
        val source = File(temp.root, "source.txt")
        val rebuilt = p.blocks.joinToString("") { BookParser.readBlock(source, it) }
        assertEquals(body, rebuilt)
    }

    @Test fun `utf8 probe ending at first byte of a character stays utf8`() {
        val body = "a".repeat(8191) + "中文结束"
        val p = BookParser.parse(body.byteInputStream(), "probe-edge.txt", "边界", temp.root)
        assertEquals(Charsets.UTF_8, p.charset.let { Charset.forName(it) })
        assertEquals(body, File(temp.root, "source.txt").readText(Charsets.UTF_16))
    }

    @Test fun `bom and emoji block boundaries preserve every character`() {
        val body = "长".repeat(24 * 1024 - 1) + "😀" + "尾".repeat(100)
        val bytes = byteArrayOf(0xef.toByte(), 0xbb.toByte(), 0xbf.toByte()) + body.toByteArray()
        val p = BookParser.parse(bytes.inputStream(), "emoji.txt", "边界", temp.root)
        val source = File(temp.root, "source.txt")
        assertEquals(body, p.blocks.joinToString("") { BookParser.readBlock(source, it) })
    }

    @Test fun `crlf and cr inputs preserve all positional block offsets`() {
        for (separator in listOf("\r\n", "\r")) {
            val body = "第一章 开始" + separator + "正文😀".repeat(12_000) + separator + "第二章 结束" + separator + "收尾"
            val dir = temp.newFolder()
            val parsed = BookParser.parse(body.byteInputStream(), "crlf.txt", "换行", dir)
            val source = File(dir, "source.txt")
            val normalized = body.replace("\r\n", "\n").replace("\r", "\n")
            val actual = source.readText(Charsets.UTF_16)
            if (actual != normalized) throw AssertionError("Normalized source mismatch for separator length ${separator.length}")
            assertEquals(normalized, actual)
            // TXT headings are paragraph blocks too; block reads reconstruct the
            // complete normalized source, including headings and trailing text.
            val expected = normalized
            val rebuilt = parsed.blocks.joinToString("") { BookParser.readBlock(source, it) }
            if (rebuilt != expected) {
                val diff = rebuilt.indices.firstOrNull { it >= expected.length || rebuilt[it] != expected[it] } ?: minOf(rebuilt.length, expected.length)
                throw AssertionError("rebuilt length=${rebuilt.length} expected=${expected.length} diffAt=$diff actualNear=${rebuilt.drop(diff).take(12).map { it.code }} expectedNear=${expected.drop(diff).take(12).map { it.code }} rebuiltTail=${rebuilt.takeLast(12).map { it.code }} expectedTail=${expected.takeLast(12).map { it.code }}")
            }
            assertEquals(2, parsed.chapters.size)
        }
    }

    @Test fun `source named zip body is not truncated while reading`() {
        val body = "第一章 原文\n" + "正文".repeat(10_000)
        val source = File(temp.root, "source.txt").apply { writeText(body) }
        // Parse through an independent stream: Windows cannot delete an open source file.
        val p = BookParser.parse(body.byteInputStream(), "source.txt", "同名", temp.root)
        assertEquals(body, p.blocks.joinToString("") { BookParser.readBlock(source, p.blocks.first()) } + p.blocks.drop(1).joinToString("") { BookParser.readBlock(source, it) })
    }

    @Test fun `body over twelve MiB is rejected`() {
        val bytes = ByteArray(12 * 1024 * 1024 + 1) { 'a'.code.toByte() }
        val error = runCatching { BookParser.parse(bytes.inputStream(), "huge.txt", "超限", temp.root) }.exceptionOrNull()
        assertTrue(error is IllegalStateException)
        assertTrue(error?.message.orEmpty().contains("12 MiB"))
    }

    @Test fun `gb18030 and bom decode`() {
        val gb = "第一章 开始\n中文测试".toByteArray(Charset.forName("GB18030"))
        val p = BookParser.parse(gb.inputStream(), "gb.txt", "编码", temp.root)
        assertEquals(Charset.forName("GB18030"), p.charset.let { Charset.forName(it) })
        assertEquals("第一章 开始\n中文测试", File(temp.root, "source.txt").readText(Charsets.UTF_16))
        val bom = byteArrayOf(0xef.toByte(), 0xbb.toByte(), 0xbf.toByte()) + "正文".toByteArray()
        BookParser.parse(bom.inputStream(), "bom.txt", "BOM", temp.root)
        assertFalse(File(temp.root, "source.txt").readText(Charsets.UTF_16).contains('\uFEFF'))
        val emptyBom = byteArrayOf(0xef.toByte(), 0xbb.toByte(), 0xbf.toByte())
        val error = runCatching { BookParser.parse(emptyBom.inputStream(), "empty.txt", "空", temp.root) }.exceptionOrNull()
        assertTrue("BOM-only error=${error?.javaClass?.simpleName}: ${error?.message}", error is IllegalArgumentException)
        val be = byteArrayOf(0xfe.toByte(), 0xff.toByte()) + "大字端".toByteArray(Charsets.UTF_16BE)
        BookParser.parse(be.inputStream(), "be.txt", "大端", temp.root)
        assertEquals("大字端", File(temp.root, "source.txt").readText(Charsets.UTF_16))
        val beLong = "第一章 长文\n" + "正文😀".repeat(12_000)
        val longBe = byteArrayOf(0xfe.toByte(), 0xff.toByte()) + beLong.toByteArray(Charsets.UTF_16BE)
        val parsedBe = BookParser.parse(longBe.inputStream(), "be-long.txt", "大端长文", temp.root)
        assertEquals(beLong, parsedBe.blocks.joinToString("") { BookParser.readBlock(File(temp.root, "source.txt"), it) })
    }

    @Test fun `writeStructured writes unescaped paragraphs images and single chapter titles at index version 6`() {
        assertEquals(6, BookParser.INDEX_VERSION)
        val dir = temp.newFolder("structured")
        val specs = listOf(
            BookParser.StructuredChapter(
                title = "第一章 开端",
                blocks = listOf(
                    BookParser.StructuredBlock.Paragraph("注意！[注1] *星号* _下划线_ `代码` > 引用"),
                    BookParser.StructuredBlock.Image("pdf-images/img-000001.jpg", "山谷插图"),
                    BookParser.StructuredBlock.Paragraph("插图后的正文。")
                )
            ),
            BookParser.StructuredChapter(
                title = "第二章 远行",
                blocks = listOf(
                    BookParser.StructuredBlock.Paragraph("第二章内容😀")
                )
            )
        )
        val parsed = BookParser.writeStructured(specs, "默认书名", dir)
        val source = File(dir, "source.txt")
        assertEquals(listOf("第一章 开端", "第二章 远行"), parsed.chapters.map { it.title })
        assertEquals(0, parsed.blocks.count { it.kind == BlockKind.HEADING })
        assertEquals(setOf("pdf-images/img-000001.jpg"), parsed.images)
        val ch0Blocks = parsed.blocks.filter { it.chapter == 0 }
        assertEquals(3, ch0Blocks.size)
        assertEquals("注意！[注1] *星号* _下划线_ `代码` > 引用", BookParser.readBlock(source, ch0Blocks[0]))
        assertEquals(BlockKind.IMAGE, ch0Blocks[1].kind)
        assertEquals("pdf-images/img-000001.jpg", ch0Blocks[1].imagePath)
        assertEquals("插图后的正文。", BookParser.readBlock(source, ch0Blocks[2]))
        val ch1Blocks = parsed.blocks.filter { it.chapter == 1 }
        assertEquals("第二章内容😀", BookParser.readBlock(source, ch1Blocks.single()))
    }
}
