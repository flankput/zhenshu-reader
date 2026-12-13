package com.yueye.reader.ui

import com.yueye.reader.core.Block
import com.yueye.reader.core.BlockKind
import com.yueye.reader.core.BookParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 单书有界块文本内存缓存：
 * - 最多缓存 256 个 Block，且总字符数控制在 1,000,000 以内（< 2 MB UTF-16）；
 * - 命中时供 ReaderBlock 首帧同步排版，避免 LazyColumn 快速滑动时高度跳动；
 * - 未命中时按当前可见块前后 ±8 块异步预取。
 */
class BlockTextCache(
    private val source: (Int) -> File,
    private val maxEntries: Int = 256,
    private val maxTotalChars: Int = 1_000_000
) {
    private val lock = Any()
    // 缓存前面的章节会改变全书块编号，分章文件之间也会出现相同的偏移。
    private data class Key(val chapter: Int, val start: Long, val end: Long)
    private val entries = LinkedHashMap<Key, String>(64, 0.75f, true)
    private var totalChars = 0

    fun getIfPresent(block: Block): String? =
        synchronized(lock) { entries[Key(block.chapter, block.start, block.end)] }

    fun put(block: Block, text: String) {
        if (text.isEmpty()) return
        val blockIndex = Key(block.chapter, block.start, block.end)
        synchronized(lock) {
            val prev = entries.remove(blockIndex)
            if (prev != null) totalChars -= prev.length
            entries[blockIndex] = text
            totalChars += text.length
            val iter = entries.entries.iterator()
            while ((entries.size > maxEntries || totalChars > maxTotalChars) && iter.hasNext()) {
                val eldest = iter.next()
                totalChars -= eldest.value.length
                iter.remove()
            }
        }
    }

    suspend fun getOrLoad(block: Block): String {
        getIfPresent(block)?.let { return it }
        if (block.kind == BlockKind.RULE || block.kind == BlockKind.IMAGE) return ""
        val loaded = withContext(Dispatchers.IO) {
            runCatching { BookParser.readBlock(source(block.chapter), block) }.getOrDefault("")
        }
        put(block, loaded)
        return loaded
    }

    suspend fun prefetchAround(blocks: List<Block>, centerLocalIndex: Int, radius: Int = 8) {
        if (blocks.isEmpty()) return
        val from = (centerLocalIndex - radius).coerceAtLeast(0)
        val to = (centerLocalIndex + radius).coerceAtMost(blocks.lastIndex)
        val missing = ArrayList<Block>(radius * 2 + 1)
        for (i in from..to) {
            val b = blocks[i]
            if (b.kind != BlockKind.RULE && b.kind != BlockKind.IMAGE && getIfPresent(b) == null) {
                missing += b
            }
        }
        if (missing.isEmpty()) return
        withContext(Dispatchers.IO) {
            for (b in missing) {
                if (getIfPresent(b) == null) {
                    val loaded = runCatching { BookParser.readBlock(source(b.chapter), b) }.getOrDefault("")
                    put(b, loaded)
                }
            }
        }
    }

    fun clear() {
        synchronized(lock) {
            entries.clear()
            totalChars = 0
        }
    }
}
