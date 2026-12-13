package com.yueye.reader.data

import com.yueye.reader.ui.computeImportStageFraction
import com.yueye.reader.ui.computeOverallImportFraction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ImportProgressTest {
    private fun writeSyntheticEpub(dest: File) {
        ZipOutputStream(FileOutputStream(dest)).use { zip ->
            fun add(name: String, content: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            add("mimetype", "application/epub+zip")
            add(
                "META-INF/container.xml",
                """<?xml version="1.0" encoding="UTF-8"?>
<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
  <rootfiles>
    <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
  </rootfiles>
</container>"""
            )
            add(
                "OEBPS/content.opf",
                """<?xml version="1.0" encoding="UTF-8"?>
<package xmlns="http://www.idpf.org/2007/opf" version="3.0">
  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
    <dc:title>山谷夜话</dc:title>
    <dc:creator>林深</dc:creator>
    <dc:language>zh</dc:language>
  </metadata>
  <manifest>
    <item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
    <item id="ch1" href="ch1.xhtml" media-type="application/xhtml+xml"/>
    <item id="ch2" href="ch2.xhtml" media-type="application/xhtml+xml"/>
  </manifest>
  <spine>
    <itemref idref="ch1"/>
    <itemref idref="ch2"/>
  </spine>
</package>"""
            )
            add(
                "OEBPS/nav.xhtml",
                """<?xml version="1.0" encoding="UTF-8"?>
<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops">
<body><nav epub:type="toc"><ol>
  <li><a href="ch1.xhtml">第一章 夜雨</a></li>
  <li><a href="ch2.xhtml">第二章 晓雾</a></li>
</ol></nav></body></html>"""
            )
            add(
                "OEBPS/ch1.xhtml",
                """<?xml version="1.0" encoding="UTF-8"?>
<html xmlns="http://www.w3.org/1999/xhtml"><body><h1>第一章 夜雨</h1><p>檐下细雨敲打青瓦，书页翻过一章。</p></body></html>"""
            )
            add(
                "OEBPS/ch2.xhtml",
                """<?xml version="1.0" encoding="UTF-8"?>
<html xmlns="http://www.w3.org/1999/xhtml"><body><h1>第二章 晓雾</h1><p>清晨薄雾漫过林梢，书香依旧清朗。</p></body></html>"""
            )
        }
    }

    @Test
    fun `synthetic epub import emits ordered READING PARSING INDEXING SAVING stages monotonically`() = runBlocking {
        val root = Files.createTempDirectory("yueye-import-progress-epub").toFile()
        val stagingParent = Files.createTempDirectory("yueye-import-staging-epub").toFile()
        try {
            val repo = BookRepository(root)
            val importer = ImportRepository(repo)
            val epubFile = File(stagingParent, "mountain_tales.epub")
            writeSyntheticEpub(epubFile)

            val events = mutableListOf<Triple<ImportStage, Float, String>>()
            val created = importer.importFile(
                sourceFile = epubFile,
                stagingParent = stagingParent,
                displayName = epubFile.name,
                onProgress = { stage, frac, detail ->
                    events += Triple(stage, frac, detail)
                }
            )

            assertEquals("山谷夜话", created.title)
            assertEquals("林深", created.author)
            assertEquals(2, created.chapters.size)

            // 校验 ImportRepository 真实回调按序触发全部 4 阶段（绝非测试伪造）
            val distinctStages = events.map { it.first }.distinct()
            assertEquals(
                listOf(ImportStage.READING, ImportStage.PARSING, ImportStage.INDEXING, ImportStage.SAVING),
                distinctStages
            )
            // 校验阶段序号和整体进度严格单调不回退
            var prevOrdinal = -1
            var prevOverall = -1f
            for ((stage, frac, detail) in events) {
                assertTrue("stage ordinal must not regress", stage.ordinal >= prevOrdinal)
                assertTrue("detail must not be blank", detail.isNotBlank())
                val overall = computeOverallImportFraction(0, 1, computeImportStageFraction(stage, frac))
                assertTrue("overall progress must be monotonic: prev=$prevOverall cur=$overall", overall >= prevOverall - 1e-6f)
                prevOrdinal = stage.ordinal
                prevOverall = overall
            }
            assertEquals(1f, prevOverall, 0.0001f)
            // 校验导入完成后 staging 临时目录已彻底清理
            val importsDir = File(stagingParent, "imports")
            assertTrue("staging dir must be cleaned after import", importsDir.listFiles()?.isEmpty() != false)
        } finally {
            root.deleteRecursively()
            stagingParent.deleteRecursively()
        }
    }

    @Test
    fun `txt import without progress callback preserves backwards compatibility`() = runBlocking {
        val root = Files.createTempDirectory("yueye-import-compat").toFile()
        val stagingParent = Files.createTempDirectory("yueye-import-compat-stage").toFile()
        try {
            val repo = BookRepository(root)
            val importer = ImportRepository(repo)
            val txtFile = File(stagingParent, "compat_book.txt")
            txtFile.writeText("第1章 开篇\n\n这是向后兼容测试正文。\n\n第2章 尾声\n\n第二章内容。")

            // 省略 onProgress 默认参数调用
            val staged = importer.stageFile(txtFile, stagingParent)
            try {
                val book = repo.createBookFromSegment(staged)
                assertEquals("compat_book", book.title)
                assertEquals(2, book.chapters.size)
            } finally {
                staged.cleanup()
            }
        } finally {
            root.deleteRecursively()
            stagingParent.deleteRecursively()
        }
    }

    @Test
    fun `cancelling import cleans up staging directory completely`() = runBlocking {
        val root = Files.createTempDirectory("yueye-import-cancel-root").toFile()
        val stagingParent = Files.createTempDirectory("yueye-import-cancel-stage").toFile()
        try {
            val repo = BookRepository(root)
            val importer = ImportRepository(repo)
            val largeTxt = File(stagingParent, "cancel_test.txt")
            // 构造大于单次 64KB 缓冲的文本以确保取消点在读取阶段触发
            largeTxt.writeText("第1章 取消测试\n\n" + "这是一段用于测试中途取消并自动清理临时文件的正文内容。".repeat(4000))

            var caughtCancel = false
            val job = launch {
                try {
                    importer.stageFile(
                        sourceFile = largeTxt,
                        stagingParent = stagingParent,
                        onProgress = { stage, _, _ ->
                            if (stage == ImportStage.READING) {
                                this.cancel(CancellationException("user cancelled import"))
                            }
                        }
                    )
                } catch (_: CancellationException) {
                    caughtCancel = true
                }
            }
            job.join()

            assertTrue("expected import coroutine to observe CancellationException", caughtCancel)
            val importsDir = File(stagingParent, "imports")
            val residualDirs = importsDir.listFiles()?.toList().orEmpty()
            assertTrue("staging directory must be cleaned up on cancel, found=$residualDirs", residualDirs.isEmpty())
            assertFalse("no book should be persisted when cancelled", repo.books().isNotEmpty())
        } finally {
            root.deleteRecursively()
            stagingParent.deleteRecursively()
        }
    }
}
