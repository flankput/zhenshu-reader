package com.yueye.reader.online

import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class DownloadTest {
    @get:Rule val root = TemporaryFolder()
    val book = SiteBook("测试", "作者", "https://www.sudugu520.com/42/")
    private fun part(n: Int) = SiteVolume("测试($n-${n}章).txt", "https://www.sudugu520.com/txt/?id=42&p=$n",
        n, n, n, listOf("第${n}章：测试"))
    private fun body(n: Int) = "《测试》\n作者：作者\n来源：速读谷\n网址：https://www.sudugu520.com/\n第${n}章：测试\n　　正文$n\n更多精彩小说，请访问：速读谷 www.sudugu520.com"
    @Test fun orderAndMerge() {
        val parts = listOf(part(2), part(1))
        val ordered = orderedVolumes(parts)
        assertEquals(listOf(part(1), part(2)), ordered)
        val files = (1..2).map { root.newFile("$it.txt").apply { writeText(body(it)) } }
        val hashes = files.map { it.digest() }
        val merged = mergeDownloads(root.root, book, parts, hashes) { true }
        assertEquals("第1章 测试\n　　正文1\n第2章 测试\n　　正文2\n", merged.readText())
        assertTrue(runCatching { mergeDownloads(root.root, book, parts, hashes) { false } }.isFailure)
        assertTrue(runCatching { mergeDownloads(root.root, book, parts, listOf("x","x")) { true } }.isFailure)
        files.first().appendText("变更")
        assertTrue(runCatching { mergeDownloads(root.root, book, parts, hashes) { true } }.isFailure)
    }
    @Test fun rejectGapsAndLowStorage() {
        for (other in listOf(part(1), part(3), part(2).copy(first = 1), part(2).copy(url = part(1).url))) {
            assertTrue(runCatching { orderedVolumes(listOf(part(1), other)) }.isFailure)
        }
        assertThrows(DownloadSpace::class.java) { checkDownloadSpace(100, 1) }
    }
    @Test fun rejectHtmlTruncationAndWrongBook() {
        val file = root.newFile()
        for (bad in listOf("<html>验证</html>", body(1).dropLast(18), body(2), body(1).replace("正文1", "请输入验证码"),
            body(1).replace("正文1","<form>"), body(1).replace("《测试》","《其他》"))) {
            file.writeText(bad)
            assertThrows(SiteVerificationException::class.java) { inspectVolume(file, book, part(1)) }
        }
    }
    @Test fun persistedQueueCheckpointsAndSession() {
        val store = DownloadStore(root.root)
        val task = DownloadTask(book, 100, false, listOf(part(1), part(2)), done = 1,
            hashes = listOf("x"), state = DownloadStatus.RUNNING)
        store.save(task)
        File(store.directory(task), "task.new").writeText("partial")
        val resumed = store.restore(100) { fail() }.single()
        assertEquals(1, resumed.done)
        assertEquals(DownloadStatus.READY, resumed.state)
        val switched = store.restore(101) { fail() }.single()
        assertEquals(DownloadStatus.PAUSED, switched.state)
        assertEquals(0, switched.resume(101, true).done)
        assertTrue(task.sameRequest(switched))
        assertFalse(task.sameRequest(task.copy(appendTo = "other")))
        val paused = task.copy(state = DownloadStatus.PAUSED)
        assertEquals(paused, DownloadTask.decode(paused.encode()).restored(100))
        assertTrue(task.relatesTo("id", book.url))
        assertFalse(task.relatesTo("id", "https://elsewhere.org/"))
        assertTrue(task.copy(appendTo = "id").relatesTo("id", ""))
        store.remove(task)
        assertTrue(store.restore(100) { fail() }.isEmpty())
    }
}
