package com.yueye.reader.core

/**
 * 目录自定义排序/重命名/删除编辑项（纯 Kotlin，可 JVM 单测）。
 */
data class ChapterEditItem(
    val originalIndex: Int,
    val title: String
)

/**
 * 目录编辑后当前阅读章节的重映射结果。
 */
data class RemappedProgressTarget(
    val chapterIndex: Int,
    val preservedExactChapter: Boolean
)

/**
 * 一键按章节号 + 无「第x章」自然数字重排目录：
 * - 卷首/序章等前置内容归组 0；
 * - 含显式章节号或兜底自然数字的章节归组 1，按 (volumeNum, chapterOrder, 原顺序) 升序；
 * - 其余无序号章节归组 2，保持原相对顺序。
 */
fun smartSortChapterEdits(items: List<ChapterEditItem>): List<ChapterEditItem> {
    if (items.size <= 1) return items
    data class SortKey(
        val item: ChapterEditItem,
        val group: Int,
        val volumeNum: Int,
        val chapterOrder: Int,
        val position: Int
    )
    return items.mapIndexed { pos, item ->
        val trimmed = item.title.trim()
        val nums = BookSegmentMerger.parseChapterNumbers(trimmed)
        val fallback = if (nums.chapterNum == null) BookSegmentMerger.parseFallbackChapterOrder(trimmed) else null
        when {
            nums.chapterNum != null -> SortKey(
                item = item,
                group = 1,
                volumeNum = nums.volumeNum ?: 0,
                chapterOrder = nums.chapterNum,
                position = pos
            )
            BookSegmentMerger.isFrontMatterTitle(trimmed) -> SortKey(
                item = item,
                group = 0,
                volumeNum = 0,
                chapterOrder = 0,
                position = pos
            )
            fallback != null -> SortKey(
                item = item,
                group = 1,
                volumeNum = nums.volumeNum ?: 0,
                chapterOrder = fallback,
                position = pos
            )
            else -> SortKey(
                item = item,
                group = 2,
                volumeNum = 0,
                chapterOrder = 0,
                position = pos
            )
        }
    }.sortedWith(
        compareBy<SortKey> { it.group }
            .thenBy { it.volumeNum }
            .thenBy { it.chapterOrder }
            .thenBy { it.position }
    ).map { it.item }
}

/**
 * 构建旧章节索引 -> 新章节索引映射表（被删除的章节映射为 -1）。
 */
fun buildChapterRemap(originalCount: Int, edits: List<ChapterEditItem>): Map<Int, Int> {
    val result = LinkedHashMap<Int, Int>(originalCount.coerceAtLeast(0))
    for (i in 0 until originalCount) {
        result[i] = -1
    }
    edits.forEachIndexed { newIdx, item ->
        if (item.originalIndex in 0 until originalCount) {
            result[item.originalIndex] = newIdx
        }
    }
    return result
}

/**
 * 根据目录编辑方案计算重映射后的当前阅读章节索引：
 * - 若原阅读章保留，精准返回其新索引并标记 preservedExactChapter = true；
 * - 若原阅读章被删除，优先落到后方最近保留章，否则落到前方最近保留章，最后兜底 0。
 */
fun resolveRemappedCurrentChapter(
    oldChapterIndex: Int,
    originalCount: Int,
    edits: List<ChapterEditItem>
): RemappedProgressTarget {
    if (edits.isEmpty() || originalCount <= 0) {
        return RemappedProgressTarget(chapterIndex = 0, preservedExactChapter = false)
    }
    val remap = buildChapterRemap(originalCount, edits)
    val safeOld = oldChapterIndex.coerceIn(0, originalCount - 1)
    val direct = remap[safeOld]
    if (direct != null && direct >= 0) {
        return RemappedProgressTarget(chapterIndex = direct, preservedExactChapter = true)
    }
    for (i in (safeOld + 1) until originalCount) {
        val next = remap[i]
        if (next != null && next >= 0) {
            return RemappedProgressTarget(chapterIndex = next, preservedExactChapter = false)
        }
    }
    for (i in (safeOld - 1) downTo 0) {
        val prev = remap[i]
        if (prev != null && prev >= 0) {
            return RemappedProgressTarget(chapterIndex = prev, preservedExactChapter = false)
        }
    }
    return RemappedProgressTarget(chapterIndex = 0, preservedExactChapter = false)
}
