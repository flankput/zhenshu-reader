package com.yueye.reader.data

import android.content.SharedPreferences
import com.yueye.reader.core.BookParser
import com.yueye.reader.core.ChapterEditItem
import com.yueye.reader.core.buildChapterRemap
import com.yueye.reader.core.resolveRemappedCurrentChapter
import com.yueye.reader.core.smartSortChapterEdits
import com.yueye.reader.tts.TtsBookmarkStore
import com.yueye.reader.tts.TtsResumePoint
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files

class ChapterOrderEditTest {

    private class FakePrefs : SharedPreferences {
        private val map = LinkedHashMap<String, Any?>()
        override fun getAll(): MutableMap<String, *> = HashMap(map)
        override fun getString(key: String?, defValue: String?): String? = (map[key] as? String) ?: defValue
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? = defValues
        override fun getInt(key: String?, defValue: Int): Int = (map[key] as? Int) ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = (map[key] as? Long) ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = (map[key] as? Float) ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = (map[key] as? Boolean) ?: defValue
        override fun contains(key: String?): Boolean = map.containsKey(key)
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = LinkedHashMap<String, Any?>()
            private val removed = HashSet<String>()
            override fun putString(key: String?, value: String?) = apply { if (key != null) pending[key] = value }
            override fun putStringSet(key: String?, values: MutableSet<String>?) = apply { }
            override fun putInt(key: String?, value: Int) = apply { if (key != null) pending[key] = value }
            override fun putLong(key: String?, value: Long) = apply { if (key != null) pending[key] = value }
            override fun putFloat(key: String?, value: Float) = apply { if (key != null) pending[key] = value }
            override fun putBoolean(key: String?, value: Boolean) = apply { if (key != null) pending[key] = value }
            override fun remove(key: String?) = apply { if (key != null) removed += key }
            override fun clear() = apply { map.clear() }
            override fun commit(): Boolean { apply(); return true }
            override fun apply() {
                removed.forEach { map.remove(it) }
                map.putAll(pending)
            }
        }
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    }

    @Test
    fun `smartSortChapterEdits sorts front matter, natural numbers, and trailing chapters`() {
        val items = listOf(
            ChapterEditItem(0, "小棠10"),
            ChapterEditItem(1, "后记"),
            ChapterEditItem(2, "小棠3"),
            ChapterEditItem(3, "序章"),
            ChapterEditItem(4, "小棠1"),
            ChapterEditItem(5, "小棠2")
        )
        val sorted = smartSortChapterEdits(items)
        assertEquals(
            listOf("序章", "小棠1", "小棠2", "小棠3", "小棠10", "后记"),
            sorted.map { it.title }
        )
    }

    @Test
    fun `buildChapterRemap and resolveRemappedCurrentChapter handle moved and deleted chapters`() {
        val edits = listOf(
            ChapterEditItem(2, "改名后的原第3章"),
            ChapterEditItem(0, "原第1章")
        )
        val remap = buildChapterRemap(4, edits)
        assertEquals(1, remap[0])
        assertEquals(-1, remap[1])
        assertEquals(0, remap[2])
        assertEquals(-1, remap[3])

        // 原在章 2 -> 保留并映射到新索引 0
        val kept = resolveRemappedCurrentChapter(oldChapterIndex = 2, originalCount = 4, edits = edits)
        assertEquals(0, kept.chapterIndex)
        assertTrue(kept.preservedExactChapter)

        // 原在章 1（已删）-> 落到后方最近保留章 2 的新索引 0
        val deletedMid = resolveRemappedCurrentChapter(oldChapterIndex = 1, originalCount = 4, edits = edits)
        assertEquals(0, deletedMid.chapterIndex)
        assertFalse(deletedMid.preservedExactChapter)

        // 原在章 3（末章已删）-> 向前落到最近保留章 2 的新索引 0
        val deletedTail = resolveRemappedCurrentChapter(oldChapterIndex = 3, originalCount = 4, edits = edits)
        assertEquals(0, deletedTail.chapterIndex)
        assertFalse(deletedTail.preservedExactChapter)
    }

    @Test
    fun `applyChapterEdits and resetChaptersToDefault sync BookStore, AnnotationStore, and TtsBookmarkStore`() = runBlocking {
        val root = Files.createTempDirectory("yueye-chapter-edit").toFile()
        try {
            val repo = BookRepository(root)
            val annRepo = AnnotationRepository { root }
            val ttsStore = TtsBookmarkStore(FakePrefs())

            val staging = File(root, "_stage").apply { mkdirs() }
            val txt = """
                第1章 废章广告

                关注公众号获取更多资源。

                第2章 初见

                第二章第一段。

                第二章第二段正文内容。

                第3章 远行

                第三章第一段正文内容。
            """.trimIndent()
            val parsed = BookParser.parse(ByteArrayInputStream(txt.toByteArray()), "demo.txt", "测试书", staging)
            val book = repo.commit(
                staging = staging,
                parsed = parsed,
                title = "测试书",
                format = "TXT",
                sourceName = "demo.txt"
            )
            assertEquals(3, book.chapters.size)

            // 模拟用户当前正在读原 index=1（第2章 初见）的第 2 块，并有书签、划线与听书断点
            repo.saveProgress(
                bookId = book.id,
                chapterIndex = 1,
                percent = 0.5f,
                anchor = "第二章第二段正文内容。",
                scroll = 1,
                offset = 42,
                updatedAt = 5000L,
                charOffset = 6
            )
            annRepo.toggleBookmark(book.id, chapterIndex = 0, localBlockIndex = 0, chapterTitle = "第1章 废章广告", excerpt = "广告")
            annRepo.toggleBookmark(book.id, chapterIndex = 1, localBlockIndex = 1, chapterTitle = "第2章 初见", excerpt = "第二章第二段")
            annRepo.upsertHighlight(book.id, chapterIndex = 2, localBlockIndex = 0, chapterTitle = "第3章 远行", excerpt = "第三章第一段", color = HighlightColor.SAND, note = "好句")
            ttsStore.save(TtsResumePoint(book.id, chapterIndex = 1, localBlockIndex = 1, rawCharOffset = 6, sentenceIndex = 1, updatedAt = 5000L))

            // 1) 删除第 0 章（废章广告），调换第 2 章与第 3 章顺序，并重命名
            val edits = listOf(
                ChapterEditItem(originalIndex = 2, title = "序幕·远行"),
                ChapterEditItem(originalIndex = 1, title = "初见（修订）")
            )
            val editRes = repo.applyChapterEdits(book.id, edits)
            val editedBook = editRes.book

            assertTrue(editedBook.customChapterOrder)
            assertEquals(listOf("序幕·远行", "初见（修订）"), editedBook.chapters.map { it.title })
            // 原 index=1 移至新 index=1，精准保留 scroll/offset/charOffset/anchor
            assertEquals(1, editedBook.chapterIndex)
            assertEquals(1, editedBook.scroll)
            assertEquals(42, editedBook.offset)
            assertEquals(6, editedBook.charOffset)
            assertEquals("第二章第二段正文内容。", editedBook.anchor)

            // 验证 source.txt 块内容真实重排且完整可读
            val newCh0Blocks = editedBook.blocks.filter { it.chapter == 0 }
            val newCh0Text = newCh0Blocks.joinToString("\n") { BookParser.readBlock(editedBook.source(), it) }
            assertTrue(newCh0Text.contains("第三章第一段正文内容。"))

            // 2) 同步重映射书签与划线（已删废章的书签自动清理，其余索引与标题同步更新）
            val remappedAnn = annRepo.remapChapters(book.id, editRes.oldToNewChapterMap, editRes.newTitlesByNewIndex)
            assertEquals(1, remappedAnn.bookmarks.size)
            assertEquals(1, remappedAnn.bookmarks[0].chapterIndex)
            assertEquals("初见（修订）", remappedAnn.bookmarks[0].chapterTitle)
            assertEquals(1, remappedAnn.highlights.size)
            assertEquals(0, remappedAnn.highlights[0].chapterIndex)
            assertEquals("序幕·远行", remappedAnn.highlights[0].chapterTitle)

            // 3) 同步重映射听书断点（保留）；再删除听书所在章后应自动清理断点
            ttsStore.remapChapter(book.id, editRes.oldToNewChapterMap)
            val keptTts = ttsStore.load(book.id)
            assertNotNull(keptTts)
            assertEquals(1, keptTts!!.chapterIndex)

            val deleteCurrentRes = repo.applyChapterEdits(book.id, listOf(ChapterEditItem(0, "序幕·远行")))
            assertEquals(0, deleteCurrentRes.book.chapterIndex)
            assertEquals(0, deleteCurrentRes.book.scroll)
            annRepo.remapChapters(book.id, deleteCurrentRes.oldToNewChapterMap, deleteCurrentRes.newTitlesByNewIndex)
            ttsStore.remapChapter(book.id, deleteCurrentRes.oldToNewChapterMap)
            assertNull(ttsStore.load(book.id))

            // 4) 恢复默认顺序：找回被删的 3 章、清除 customChapterOrder，且曾被重命名的「序幕·远行」必须按正文哈希精准映回第 3 章（index=2），
            //    确保书签、划线、听书断点与阅读进度均不因改名而丢失
            repo.saveProgress(
                bookId = book.id,
                chapterIndex = 0,
                percent = 0.2f,
                anchor = "",
                scroll = 0,
                offset = 0,
                updatedAt = 6000L,
                charOffset = 0
            )
            ttsStore.save(TtsResumePoint(book.id, chapterIndex = 0, localBlockIndex = 0, rawCharOffset = 3, sentenceIndex = 0, updatedAt = 6000L))
            val resetRes = repo.resetChaptersToDefault(book.id)
            assertFalse(resetRes.book.customChapterOrder)
            assertEquals(3, resetRes.book.chapters.size)
            assertEquals(listOf("第1章 废章广告", "第2章 初见", "第3章 远行"), resetRes.book.chapters.map { it.title })
            assertEquals(2, resetRes.oldToNewChapterMap[0])
            assertEquals(2, resetRes.book.chapterIndex)

            val restoredAnn = annRepo.remapChapters(book.id, resetRes.oldToNewChapterMap, resetRes.newTitlesByNewIndex)
            assertEquals(1, restoredAnn.highlights.size)
            assertEquals(2, restoredAnn.highlights[0].chapterIndex)
            assertEquals("第3章 远行", restoredAnn.highlights[0].chapterTitle)

            ttsStore.remapChapter(book.id, resetRes.oldToNewChapterMap)
            val restoredTts = ttsStore.load(book.id)
            assertNotNull(restoredTts)
            assertEquals(2, restoredTts!!.chapterIndex)
        } finally {
            root.deleteRecursively()
        }
    }
}
