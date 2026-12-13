package com.yueye.reader.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yueye.reader.data.Book
import com.yueye.reader.online.Online
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 仅在当前连续区间滚动。跨越未保存章节必须由用户从目录明确选择目标。 */
internal fun contiguousChapters(anchor: Int, count: Int, saved: (Int) -> Boolean): IntRange {
    if (anchor !in 0 until count || !saved(anchor)) return IntRange.EMPTY
    var start = anchor
    var end = anchor
    while (start > 0 && saved(start - 1)) start--
    while (end + 1 < count && saved(end + 1)) end++
    return start..end
}

internal fun Book.readyForReader(index: Int): Boolean = online == null ||
    index in 0 until online.local || (online.isSaved(index) && chapters.getOrNull(index)?.let { it.blockEnd > it.blockStart } == true)

internal suspend fun loadReaderChapter(book: Book, index: Int): Book = withContext(Dispatchers.IO) {
    val result = Online.ensureChapter(book, index)
    check(result.id == book.id && result.online != null && result.readyForReader(index)) {
        "本章没有完整正文"
    }
    result
}

internal data class ChapterJump(
    val index: Int, val toEnd: Boolean, val block: Int?, val following: Boolean
)

internal suspend fun chapterAttempt(
    fetch: suspend () -> Book,
    failed: (String) -> Unit
): Book? = try {
    fetch()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (error: Exception) {
    failed(error.message?.takeIf { it.isNotBlank() && !it.contains("://") }?.take(120)
        ?: "请检查网络和网站登录状态")
    null
}

/** 恢复期间不启动滚动及进度写入，断网时允许明确改选其他已保存章节。 */
@Composable
internal fun ReaderRestoreGate(
    book: Book,
    chapter: Int,
    colors: ReaderColors,
    onOpenWeb: (String) -> Unit,
    onReady: (Book) -> Unit,
    onSelectSaved: (Int) -> Unit,
    onBack: () -> Unit
) {
    var retry by remember { mutableIntStateOf(0) }
    var message by remember(retry) { mutableStateOf<String?>(null) }
    LaunchedEffect(book.id, chapter, retry) {
        chapterAttempt({ loadReaderChapter(book, chapter) }) { message = it }?.let(onReady)
    }
    BackHandler(onBack = onBack)
    Column(
        Modifier.fillMaxSize().background(colors.background).safeDrawingPadding().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(book.chapters[chapter].title, color = colors.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(12.dp))
        if (message == null) {
            LinearProgressIndicator(color = colors.accent)
            Text("正在读取章节…", color = colors.secondary, modifier = Modifier.padding(top = 8.dp))
        } else {
            Text("进度已保留 · $message", color = colors.secondary, fontSize = 14.sp)
            Row {
                TextButton(onClick = { retry++ }) { Text("重试", color = colors.accent) }
                book.online?.url(chapter)?.let { url ->
                    TextButton(onClick = { onOpenWeb(url) }) { Text("打开原页", color = colors.accent) }
                }
            }
            val saved = remember(book) { book.chapters.filter { book.readyForReader(it.index) } }
            if (saved.isNotEmpty()) {
                Text("改读已保存章节", color = colors.secondary)
                LazyColumn(Modifier.weight(1f, fill = false)) {
                    items(saved, key = { it.index }) { item ->
                        TextButton(onClick = { onSelectSaved(item.index) }) {
                            Text(item.title, color = colors.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        TextButton(onClick = onBack) { Text("返回书库", color = colors.accent) }
    }
}

/** 请求中保留旧页，只有完整章节返回后才提交跳转。退回、切书和重试会取消旧协程。 */
@Composable
internal fun ReaderChapterDialog(
    book: Book,
    jump: ChapterJump,
    colors: ReaderColors,
    onOpenWeb: (String) -> Unit,
    onFailure: (String) -> Unit,
    onReady: suspend (Book) -> Unit,
    dismiss: () -> Unit
) {
    var retry by remember(jump) { mutableIntStateOf(0) }
    var failure by remember(jump, retry) { mutableStateOf<String?>(null) }
    val commit by rememberUpdatedState(onReady)
    LaunchedEffect(book.id, jump, retry) {
        val fresh = chapterAttempt({ loadReaderChapter(book, jump.index) }) {
            failure = it
            onFailure(it)
        }
        if (fresh != null) commit(fresh)
    }
    AlertDialog(
        onDismissRequest = dismiss,
        containerColor = colors.surface,
        titleContentColor = colors.text,
        textContentColor = colors.secondary,
        title = { Text(book.chapters[jump.index].title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            if (failure == null) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("正在读取完整章节…")
                    LinearProgressIndicator(color = colors.accent)
                }
            } else {
                Text("本章加载失败，已保留原位置。\n$failure")
            }
        },
        confirmButton = {
            if (failure != null) {
                TextButton(onClick = { retry++ }) { Text("重试", color = colors.accent) }
            }
        },
        dismissButton = {
            Row {
                if (failure != null) book.online?.url(jump.index)?.let { url ->
                    TextButton(onClick = { dismiss(); onOpenWeb(url) }) { Text("打开原页", color = colors.accent) }
                }
                TextButton(onClick = dismiss) { Text("取消", color = colors.secondary) }
            }
        }
    )
}

@Composable
internal fun ReaderChapterBoundary(
    index: Int,
    previous: Boolean,
    loading: Boolean,
    error: String?,
    colors: ReaderColors,
    url: String?,
    onOpenWeb: (String) -> Unit,
    onGoTo: () -> Unit
) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (error != null) Text("加载失败 · $error", fontSize = 13.sp, color = colors.secondary)
        Row {
            val label = when {
                loading -> "正在读取第 ${index + 1} 章…"
                error != null -> "重试"
                previous -> "载入上一章"
                else -> "载入下一章"
            }
            TextButton(onClick = onGoTo, enabled = !loading) { Text(label, color = colors.accent) }
            if (error != null && url != null) {
                TextButton(onClick = { onOpenWeb(url) }) { Text("打开原页", color = colors.accent) }
            }
        }
    }
}

/** 搜索与目录只重新读取本地索引，打开时纳入后台任务已完成的章节。 */
@Composable
internal fun rememberSavedReaderBook(book: Book): Book {
    var snapshot by remember(book) { mutableStateOf(book) }
    LaunchedEffect(book) {
        if (book.online != null) {
            chapterAttempt({ Online.savedBook(book) }) { /* 使用打开时的已验证快照 */ }
                ?.let { snapshot = it }
        }
    }
    return snapshot
}

@Composable
internal fun ReaderTtsChapterNotice(
    index: Int,
    playing: Boolean,
    error: String?,
    url: String?,
    colors: ReaderColors,
    onOpenWeb: (String) -> Unit,
    onRetry: () -> Unit
) {
    Surface(shape = MaterialTheme.shapes.medium, color = colors.surface) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val status = when {
                error != null -> "第 ${index + 1} 章加载失败 · $error"
                playing -> "正在加载第 ${index + 1} 章…"
                else -> "等待载入第 ${index + 1} 章"
            }
            Text(status, Modifier.weight(1f), color = colors.text, fontSize = 13.sp,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!playing && error != null) {
                if (url != null) {
                    TextButton(onClick = { onOpenWeb(url) }) { Text("原页", color = colors.accent) }
                }
                TextButton(onClick = onRetry) { Text("重试", color = colors.accent) }
            }
        }
    }
}

/**
 * 翻页模式不分配流索引。连续阅读时，只在同书、同一版正文且当前章仍处于有效区间时
 * 短暂复用上个索引。手动跨缺章跳转时绝不让旧索引参与定位。
 */
@Composable
internal fun rememberReaderStreamIndex(
    book: Book, chapter: Int, scrolling: Boolean, revision: Int
): BookStreamIndex? {
    if (!scrolling) return null
    val range = remember(book, chapter) {
        if (book.online != null) {
            contiguousChapters(chapter, book.chapters.size, book::readyForReader)
        } else book.chapters.indices
    }
    fun build() = BookStreamIndex.build(
        book.chapters, book.blocks, book.missingImages.size, range, book.online != null
    )
    if (book.blocks.size <= 500 && book.chapters.size <= 500) {
        return remember(book, range) { build() }
    }
    var index by remember(book.id, revision) { mutableStateOf<BookStreamIndex?>(null) }
    LaunchedEffect(book, range) {
        index = withContext(Dispatchers.Default) { build() }
    }
    return index?.takeIf {
        chapter in it.range && it.range.first >= range.first && it.range.last <= range.last
    }
}
