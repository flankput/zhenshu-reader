package com.yueye.reader.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.rememberAsyncImagePainter
import coil.request.ImageRequest
import com.yueye.reader.core.SeriesBookCandidate
import com.yueye.reader.data.Book
import com.yueye.reader.data.BookReadingDuration
import com.yueye.reader.data.BookRepository
import com.yueye.reader.data.BookShelf
import com.yueye.reader.data.ReadingStatsRepository
import com.yueye.reader.data.SegmentMeta
import com.yueye.reader.data.ShelfRepository
import com.yueye.reader.data.StagedSegment
import com.yueye.reader.data.WebSiteBookmark
import com.yueye.reader.data.WebSiteRepository
import com.yueye.reader.data.extractDisplayHost
import com.yueye.reader.data.formatBookDurationSummary
import com.yueye.reader.data.normalizeBookmarkUrl
import com.yueye.reader.tts.ReaderTtsManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.io.File

internal data class PendingAmbiguousItem(
    val staged: StagedSegment,
    val candidates: List<SeriesBookCandidate>
)

@Composable
internal fun AmbiguousImportDialog(
    item: PendingAmbiguousItem,
    books: List<Book>,
    repo: BookRepository,
    scope: CoroutineScope,
    colors: ReaderColors,
    onPopItem: () -> Unit,
    onBookCreatedOrMerged: (bookId: String, notice: String) -> Unit,
    onNotice: (String) -> Unit,
    onChanged: () -> Unit
) {
    val dialogCandidates = item.candidates.ifEmpty {
        books.filter { it.online == null }.map { SeriesBookCandidate(it.id, it.title, it.seriesKey) }
    }
    AlertDialog(
        onDismissRequest = {
            item.staged.cleanup()
            onPopItem()
        },
        containerColor = colors.surface,
        title = { Text("选择归属书籍", color = colors.text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "文件「${item.staged.sourceName}」无法自动确定归属书籍，请选择要并入的书籍或新建：",
                    fontSize = 13.sp,
                    color = colors.secondary
                )
                LazyColumn(modifier = Modifier.heightIn(max = 240.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(dialogCandidates, key = { it.id }) { cand ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = colors.surface,
                            modifier = Modifier.fillMaxWidth().clickable {
                                scope.launch {
                                    runCatching {
                                        val res = repo.appendSegment(cand.id, item.staged)
                                        if (!res.duplicate) {
                                            onBookCreatedOrMerged(
                                                res.book.id,
                                                "已归入《${res.book.title}》（新增 ${res.stats.added} 章）"
                                            )
                                        } else {
                                            onNotice("《${cand.title}》已包含该分段")
                                        }
                                    }.onFailure { err ->
                                        onNotice(err.message ?: "归入失败")
                                    }
                                    item.staged.cleanup()
                                    onPopItem()
                                    onChanged()
                                }
                            }
                        ) {
                            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                AppIcon(AppIconToken.LIBRARY, null, size = 18.dp, tint = colors.accent)
                                Spacer(Modifier.width(10.dp))
                                Text(cand.title, fontWeight = FontWeight.Medium, color = colors.text)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                scope.launch {
                    runCatching {
                        val created = repo.createBookFromSegment(item.staged)
                        onBookCreatedOrMerged(created.id, "已新建书籍《${created.title}》")
                    }.onFailure { err ->
                        onNotice(err.message ?: "新建书籍失败")
                    }
                    item.staged.cleanup()
                    onPopItem()
                    onChanged()
                }
            }) {
                Text("新建为独立书籍")
            }
        },
        dismissButton = {
            TextButton(onClick = {
                item.staged.cleanup()
                onPopItem()
            }) {
                Text("取消")
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BookDetailActionsBottomSheet(
    book: Book,
    totalBooksCount: Int,
    palette: ResolvedPalette,
    colors: ReaderColors,
    btnStyle: ButtonStyle,
    onDismiss: () -> Unit,
    onOpenBook: () -> Unit,
    onOpenCoverOptions: () -> Unit,
    onTogglePin: (Boolean) -> Unit,
    onAssignShelves: () -> Unit,
    onToggleFinished: (Boolean) -> Unit,
    onManageOnline: () -> Unit,
    onOpenWebOrigin: () -> Unit,
    onAppendChapters: () -> Unit,
    onEditChapters: () -> Unit,
    onManageSegments: () -> Unit,
    onMergeBook: () -> Unit,
    onRenameBook: () -> Unit,
    onDeleteBook: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = colors.background) {
        SyncSheetSystemBars(palette.isDark)
        Column(
            Modifier
                .padding(horizontal = 24.dp, vertical = 12.dp)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .width(56.dp)
                        .height(84.dp)
                        .clickable(onClick = onOpenCoverOptions)
                ) {
                    BookCover(
                        book = book,
                        colors = colors,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(3.dp)
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(colors.accent)
                            .border(1.dp, colors.background, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        AppIcon(
                            token = AppIconToken.EDIT,
                            contentDescription = "更换封面",
                            size = 11.dp,
                            tint = colors.onAccent,
                            forceNeutral = true
                        )
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        book.title,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.text,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (book.author.isNotBlank()) {
                        Text(
                            book.author,
                            fontSize = 13.sp,
                            color = colors.secondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    val segCount = book.segments.size.coerceAtLeast(1)
                    val statusLabel = buildString {
                        append("${book.format} · ${book.chapters.size} 章 · $segCount 份分段 · ${book.bytes / 1024} KB")
                        if (book.finished) append(" · 已读完")
                    }
                    Text(
                        statusLabel,
                        fontSize = 12.sp,
                        color = colors.secondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            val segCount = book.segments.size.coerceAtLeast(1)
            val sheetStatsVersion by ReadingStatsRepository.default.version.collectAsState()
            var bookDuration by remember(book.id) { mutableStateOf(BookReadingDuration()) }
            LaunchedEffect(book.id, sheetStatsVersion) {
                bookDuration = ReadingStatsRepository.default.bookDuration(book.id)
            }
            val durationSummary = formatBookDurationSummary(bookDuration)
            if (durationSummary.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = colors.surface,
                    border = BorderStroke(1.dp, colors.line),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AppIcon(
                            token = AppIconToken.TIMER,
                            contentDescription = null,
                            size = 14.dp,
                            tint = colors.accent
                        )
                        Text(
                            text = durationSummary,
                            fontSize = 12.sp,
                            color = colors.secondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val isPinned = book.pinnedAt > 0L
                BookQuickActionTile(
                    icon = AppIconToken.PIN,
                    label = if (isPinned) "取消置顶" else "置顶",
                    active = isPinned,
                    colors = colors,
                    btnStyle = btnStyle,
                    modifier = Modifier.weight(1f),
                    onClick = { onTogglePin(!isPinned) }
                )
                BookQuickActionTile(
                    icon = AppIconToken.FOLDER_PLUS,
                    label = "加入书单",
                    active = book.shelfIds.isNotEmpty(),
                    colors = colors,
                    btnStyle = btnStyle,
                    modifier = Modifier.weight(1f),
                    onClick = onAssignShelves
                )
                BookQuickActionTile(
                    icon = AppIconToken.IMAGE,
                    label = "换封面",
                    active = book.customCover != null,
                    colors = colors,
                    btnStyle = btnStyle,
                    modifier = Modifier.weight(1f),
                    onClick = onOpenCoverOptions
                )
                BookQuickActionTile(
                    icon = AppIconToken.DONE_ALL,
                    label = if (book.finished) "取消读完" else "标为读完",
                    active = book.finished,
                    colors = colors,
                    btnStyle = btnStyle,
                    modifier = Modifier.weight(1f),
                    onClick = { onToggleFinished(!book.finished) }
                )
            }
            if (book.format == "PDF" && book.pdfPipelineVersion < 2) {
                Surface(shape = RoundedCornerShape(10.dp), color = colors.surface, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "此 PDF 由旧版本导入，重新导入可启用新版图文排版",
                        fontSize = 12.sp,
                        color = colors.accent,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                    )
                }
            }
            if (book.missingImages.isNotEmpty()) {
                Text("缺少 ${book.missingImages.size} 张本地图片", color = MaterialTheme.colorScheme.error)
            }
            Button(onClick = onOpenBook, shape = buttonShape(btnStyle), modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) { Text("继续阅读") }
            if (book.online != null) {
                Button(onClick = onManageOnline, modifier = Modifier.fillMaxWidth()) { Text("管理追更与离线章节") }
            } else {
                if (book.webOrigin.isNotEmpty()) {
                    TextButton(onClick = onOpenWebOrigin) { Text("打开来源网页") }
                }
                OutlinedButton(onClick = onAppendChapters, shape = buttonShape(btnStyle), modifier = Modifier.fillMaxWidth()) {
                    Text("追加章节（TXT / MD / EPUB / DOCX / PDF / ZIP）")
                }
                OutlinedButton(onClick = onEditChapters, shape = buttonShape(btnStyle), modifier = Modifier.fillMaxWidth()) {
                    Text("章节排序与整理（共 ${book.chapters.size} 章）")
                }
                OutlinedButton(onClick = onManageSegments, shape = buttonShape(btnStyle), modifier = Modifier.fillMaxWidth()) {
                    Text("已导入分段管理 ($segCount)")
                }
                if (totalBooksCount >= 2) {
                    OutlinedButton(onClick = onMergeBook, shape = buttonShape(btnStyle), modifier = Modifier.fillMaxWidth()) {
                        Text("合并到其他书")
                    }
                }
                OutlinedButton(onClick = onRenameBook, shape = buttonShape(btnStyle), modifier = Modifier.fillMaxWidth()) {
                    Text("重命名书籍")
                }
            }
            OutlinedButton(onClick = onDeleteBook, shape = buttonShape(btnStyle), modifier = Modifier.fillMaxWidth()) {
                Text("删除书籍", color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
internal fun BookSegmentsManageDialog(
    book: Book,
    segments: List<SegmentMeta>,
    repo: BookRepository,
    scope: CoroutineScope,
    colors: ReaderColors,
    onSegmentsUpdated: (List<SegmentMeta>) -> Unit,
    onNotice: (String) -> Unit,
    onChanged: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = { Text("分段管理 · 《${book.title}》", color = colors.text) },
        text = {
            if (segments.isEmpty()) {
                Text("暂无分段记录")
            } else {
                LazyColumn(modifier = Modifier.heightIn(max = 300.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(segments, key = { it.id }) { seg ->
                        Surface(shape = RoundedCornerShape(10.dp), color = colors.surface, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(seg.sourceName, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = colors.text)
                                Text(
                                    "${seg.format} · ${seg.chapterCount} 章（${seg.firstChapterTitle} … ${seg.lastChapterTitle}）",
                                    fontSize = 11.sp,
                                    color = colors.secondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (segments.size > 1) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                        TextButton(onClick = {
                                            scope.launch {
                                                runCatching { repo.detachSegmentToNewBook(book.id, seg.id) }
                                                    .onSuccess { (_, detached) ->
                                                        onSegmentsUpdated(repo.loadSegments(book.id))
                                                        onChanged()
                                                        onNotice("已拆出为独立书籍《${detached.title}》")
                                                    }
                                                    .onFailure { err -> onNotice(err.message ?: "拆出失败") }
                                            }
                                        }) { Text("拆为新书") }
                                        TextButton(onClick = {
                                            scope.launch {
                                                runCatching { repo.removeSegment(book.id, seg.id) }
                                                    .onSuccess { updated ->
                                                        if (updated != null) {
                                                            onSegmentsUpdated(repo.loadSegments(book.id))
                                                            onChanged()
                                                            onNotice("已删除分段，剩余 ${updated.chapters.size} 章")
                                                        }
                                                    }
                                                    .onFailure { err -> onNotice(err.message ?: "删除失败") }
                                            }
                                        }) { Text("删除", color = MaterialTheme.colorScheme.error) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("完成") }
        },
        dismissButton = {
            TextButton(onClick = {
                scope.launch {
                    runCatching { repo.reorganizeBook(book.id) }
                        .onSuccess { res ->
                            onSegmentsUpdated(repo.loadSegments(book.id))
                            onChanged()
                            onNotice(
                                if (res.absorbedChapters > 0) {
                                    "已重整：吸收 ${res.absorbedChapters} 个游离插图章，现共 ${res.afterChapters} 章"
                                } else {
                                    "已完成章节与插图重整（共 ${res.afterChapters} 章）"
                                }
                            )
                        }
                        .onFailure { err -> onNotice(err.message ?: "重整失败") }
                }
            }) { Text("重整章节与插图") }
        }
    )
}

@Composable
internal fun MergeToBookDialog(
    srcBook: Book,
    books: List<Book>,
    repo: BookRepository,
    scope: CoroutineScope,
    colors: ReaderColors,
    onNotice: (String) -> Unit,
    onChanged: () -> Unit,
    onDismiss: () -> Unit
) {
    val others = books.filter { it.online == null && it.id != srcBook.id }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = { Text("保留源书，将《${srcBook.title}》合并到…", color = colors.text) },
        text = {
            LazyColumn(modifier = Modifier.heightIn(max = 260.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(others, key = { it.id }) { target ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = colors.surface,
                        modifier = Modifier.fillMaxWidth().clickable {
                            scope.launch {
                                runCatching {
                                    ReaderTtsManager.stopIfActiveForBook(target.id)
                                    repo.mergeBooks(srcBook.id, target.id)
                                }
                                    .onSuccess { merged ->
                                        onDismiss()
                                        onChanged()
                                        onNotice("已合并到《${merged.title}》（共 ${merged.chapters.size} 章），源书和记录已保留")
                                    }
                                    .onFailure { err ->
                                        onDismiss()
                                        onNotice(err.message ?: "合并失败")
                                    }
                            }
                        }
                    ) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            AppIcon(AppIconToken.LIBRARY, null, size = 18.dp, tint = colors.accent)
                            Spacer(Modifier.width(10.dp))
                            Text("${target.title}（${target.chapters.size} 章）", color = colors.text)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
internal fun RenameBookDialog(
    book: Book,
    renameInput: String,
    onInputChange: (String) -> Unit,
    repo: BookRepository,
    scope: CoroutineScope,
    colors: ReaderColors,
    onNotice: (String) -> Unit,
    onChanged: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = { Text("重命名书籍", color = colors.text) },
        text = {
            OutlinedTextField(
                value = renameInput,
                onValueChange = onInputChange,
                singleLine = true,
                label = { Text("新书名") },
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(
                enabled = renameInput.trim().isNotEmpty(),
                onClick = {
                    scope.launch {
                        runCatching { repo.renameBook(book.id, renameInput) }
                            .onSuccess { updated ->
                                onDismiss()
                                onChanged()
                                onNotice("已重命名为《${updated.title}》")
                            }
                            .onFailure { err -> onNotice(err.message ?: "重命名失败") }
                    }
                }
            ) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
internal fun DeleteBookConfirmDialog(
    book: Book,
    repo: BookRepository,
    scope: CoroutineScope,
    colors: ReaderColors,
    onNotice: (String) -> Unit,
    onChanged: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = { Text("删除《${book.title}》？", color = colors.text) },
        text = { Text("将停止下载和听书。本机原文、缓存、图片、书签、划线、笔记与阅读进度将一并删除，此操作不可撤销。", color = colors.secondary) },
        confirmButton = {
            TextButton(onClick = {
                scope.launch {
                    ReaderTtsManager.stopIfActiveForBook(book.id)
                    runCatching { repo.delete(book) }
                        .onSuccess { ReaderTtsManager.stopIfBookDeleted(listOf(book.id), context) }
                        .onFailure { onNotice("删除已中止，请检查存储及下载状态") }
                    onDismiss()
                    onChanged()
                }
            }) {
                Text("删除", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
internal fun CreateShelfDialog(
    input: String,
    onInputChange: (String) -> Unit,
    shelfRepo: ShelfRepository,
    scope: CoroutineScope,
    colors: ReaderColors,
    btnStyle: ButtonStyle,
    onCreated: (String) -> Unit,
    onNotice: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = { Text("新建书单", color = colors.text) },
        text = {
            OutlinedTextField(
                value = input,
                onValueChange = onInputChange,
                singleLine = true,
                label = { Text("书单名称") },
                placeholder = { Text("如：精读、文学、轻小说") },
                shape = inputShape(btnStyle),
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(
                enabled = input.trim().isNotEmpty(),
                onClick = {
                    scope.launch {
                        runCatching { shelfRepo.createShelf(input) }
                            .onSuccess { created -> onCreated(created.name) }
                            .onFailure { err -> onNotice(err.message ?: "创建书单失败") }
                    }
                }
            ) { Text("创建") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
internal fun EditShelfDialog(
    shelf: BookShelf,
    input: String,
    onInputChange: (String) -> Unit,
    shelfRepo: ShelfRepository,
    repo: BookRepository,
    webSiteRepo: WebSiteRepository,
    scope: CoroutineScope,
    colors: ReaderColors,
    btnStyle: ButtonStyle,
    onRenamed: () -> Unit,
    onDeleted: () -> Unit,
    onNotice: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = { Text("管理书单", color = colors.text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = input,
                    onValueChange = onInputChange,
                    singleLine = true,
                    label = { Text("书单名称") },
                    shape = inputShape(btnStyle),
                    modifier = Modifier.fillMaxWidth()
                )
                Text("删除书单仅解除书籍分类关联，不会删除书架中的任何书籍。", fontSize = 12.sp, color = colors.secondary)
            }
        },
        confirmButton = {
            TextButton(
                enabled = input.trim().isNotEmpty(),
                onClick = {
                    scope.launch {
                        runCatching {
                            shelfRepo.renameShelf(shelf.id, input)
                            webSiteRepo.remapShelf(shelf.name, input.trim())
                        }
                            .onSuccess { onRenamed() }
                            .onFailure { err -> onNotice(err.message ?: "重命名失败") }
                    }
                }
            ) { Text("保存") }
        },
        dismissButton = {
            Row {
                TextButton(
                    onClick = {
                        scope.launch {
                            runCatching {
                                shelfRepo.deleteShelf(shelf.id)
                                repo.removeShelfFromAllBooks(shelf.id)
                                webSiteRepo.remapShelf(shelf.name, "")
                            }
                                .onSuccess { onDeleted() }
                                .onFailure { err -> onNotice(err.message ?: "删除失败") }
                        }
                    }
                ) { Text("删除书单", color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        }
    )
}

@Composable
internal fun AssignBookShelvesDialog(
    book: Book,
    shelves: List<BookShelf>,
    repo: BookRepository,
    scope: CoroutineScope,
    colors: ReaderColors,
    onRequestCreateShelf: () -> Unit,
    onSaved: () -> Unit,
    onNotice: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var checkedIds by remember(book.id) { mutableStateOf(book.shelfIds.toSet()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = { Text("加入书单 · 《${book.title}》", color = colors.text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (shelves.isEmpty()) {
                    Text("尚未创建自定义书单，请先新建一个书单。", fontSize = 13.sp, color = colors.secondary)
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 240.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(shelves, key = { it.id }) { shelf ->
                            val isChecked = shelf.id in checkedIds
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = colors.background,
                                border = BorderStroke(1.dp, if (isChecked) colors.accent else colors.line),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        checkedIds = if (isChecked) checkedIds - shelf.id else checkedIds + shelf.id
                                    }
                            ) {
                                Row(
                                    Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(shelf.name, Modifier.weight(1f), color = colors.text, fontWeight = FontWeight.Medium)
                                    if (isChecked) {
                                        AppIcon(AppIconToken.CHECK, null, size = 18.dp, tint = colors.accent)
                                    }
                                }
                            }
                        }
                    }
                }
                TextButton(onClick = onRequestCreateShelf) {
                    AppIcon(AppIconToken.ADD, null, size = 16.dp, tint = colors.accent)
                    Spacer(Modifier.width(4.dp))
                    Text("新建书单")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                scope.launch {
                    runCatching { repo.updateBookShelves(book.id, checkedIds.toList()) }
                        .onSuccess { onSaved() }
                        .onFailure { err -> onNotice(err.message ?: "更新失败") }
                }
            }) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
internal fun CoverOptionsDialog(
    book: Book,
    repo: BookRepository,
    scope: CoroutineScope,
    colors: ReaderColors,
    onPickFromGallery: () -> Unit,
    onPickFromBookImages: () -> Unit,
    onCleared: () -> Unit,
    onNotice: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val selectableBookImages = remember(book.id, book.images) {
        book.images.filter { rel -> rel.isNotBlank() && File(book.dir, rel).isFile }.sorted()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = { Text("封面设置 · 《${book.title}》", color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = colors.background,
                    border = BorderStroke(1.dp, colors.line),
                    modifier = Modifier.fillMaxWidth().clickable(onClick = onPickFromGallery)
                ) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        AppIcon(AppIconToken.IMAGE, null, size = 18.dp, tint = colors.accent)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text("从相册选择图片", fontWeight = FontWeight.Medium, color = colors.text, fontSize = 14.sp)
                            Text("自动居中裁切为 2:3 精致封面", fontSize = 11.5.sp, color = colors.secondary)
                        }
                    }
                }
                if (selectableBookImages.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = colors.background,
                        border = BorderStroke(1.dp, colors.line),
                        modifier = Modifier.fillMaxWidth().clickable(onClick = onPickFromBookImages)
                    ) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            AppIcon(AppIconToken.GRID_VIEW, null, size = 18.dp, tint = colors.accent)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text("从本书插图选择（${selectableBookImages.size} 张）", fontWeight = FontWeight.Medium, color = colors.text, fontSize = 14.sp)
                                Text("直接选用书中内嵌图片作为封面", fontSize = 11.5.sp, color = colors.secondary)
                            }
                        }
                    }
                }
                if (book.customCover != null) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = colors.background,
                        border = BorderStroke(1.dp, colors.line),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val targetId = book.id
                                onDismiss()
                                scope.launch {
                                    runCatching { repo.clearCustomCover(targetId) }
                                        .onSuccess { onCleared() }
                                        .onFailure { err -> onNotice(err.message ?: "恢复失败") }
                                }
                            }
                    ) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            AppIcon(AppIconToken.REFRESH, null, size = 18.dp, tint = MaterialTheme.colorScheme.error, forceNeutral = true)
                            Spacer(Modifier.width(10.dp))
                            Text("恢复默认封面", fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.error, fontSize = 14.sp)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    )
}

@Composable
internal fun CoverFromImagesDialog(
    book: Book,
    repo: BookRepository,
    scope: CoroutineScope,
    colors: ReaderColors,
    onSaved: () -> Unit,
    onNotice: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val localImages = remember(book.id, book.images) {
        book.images.filter { rel -> rel.isNotBlank() && File(book.dir, rel).isFile }.sorted()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = { Text("选择本书插图作为封面", color = colors.text) },
        text = {
            if (localImages.isEmpty()) {
                Text("本书暂无可用本地插图", color = colors.secondary, fontSize = 13.sp)
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(localImages, key = { it }) { relPath ->
                        val imgFile = File(book.dir, relPath)
                        Box(
                            modifier = Modifier
                                .aspectRatio(2f / 3f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(colors.background)
                                .border(1.dp, colors.line, RoundedCornerShape(8.dp))
                                .clickable {
                                    val targetBookId = book.id
                                    onDismiss()
                                    scope.launch {
                                        runCatching { repo.setCustomCoverFromBookImage(targetBookId, relPath) }
                                            .onSuccess { onSaved() }
                                            .onFailure { err -> onNotice(err.message ?: "设置封面失败") }
                                    }
                                }
                        ) {
                            Image(
                                painter = rememberAsyncImagePainter(
                                    ImageRequest.Builder(context).data(imgFile).size(240, 360).build()
                                ),
                                contentDescription = relPath,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
internal fun BatchMergeBooksDialog(
    selectedBooks: List<Book>,
    repo: BookRepository,
    scope: CoroutineScope,
    colors: ReaderColors,
    onMerged: (Book) -> Unit,
    onNotice: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = { Text("将已选 ${selectedBooks.size} 本合并到主书", color = colors.text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "源书和记录将保留。请选择主书（将保留其书名、封面与阅读进度，其余书籍章节将自动按自然数字顺序合并入内）：",
                    fontSize = 12.5.sp,
                    color = colors.secondary
                )
                LazyColumn(modifier = Modifier.heightIn(max = 260.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(selectedBooks, key = { it.id }) { mainBook ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = colors.background,
                            border = BorderStroke(1.dp, colors.line),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val others = selectedBooks.filter { it.id != mainBook.id }
                                    onDismiss()
                                    scope.launch {
                                        runCatching {
                                            ReaderTtsManager.stopIfActiveForBook(mainBook.id)
                                            repo.mergeBooks(others.map { it.id }, mainBook.id)
                                        }.onSuccess { merged ->
                                            onMerged(merged)
                                        }.onFailure { err ->
                                            onNotice(err.message ?: "批量合并失败")
                                        }
                                    }
                                }
                        ) {
                            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                AppIcon(AppIconToken.MERGE, null, size = 18.dp, tint = colors.accent)
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(mainBook.title, color = colors.text, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${mainBook.format} · ${mainBook.chapters.size} 章", fontSize = 11.5.sp, color = colors.secondary)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
internal fun EditWebSiteDialog(
    editing: WebSiteBookmark?,
    nameInput: String,
    urlInput: String,
    noteInput: String,
    onNameChange: (String) -> Unit,
    onUrlChange: (String) -> Unit,
    onNoteChange: (String) -> Unit,
    webSiteRepo: WebSiteRepository,
    scope: CoroutineScope,
    colors: ReaderColors,
    btnStyle: ButtonStyle,
    onSaved: () -> Unit,
    onNotice: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = { Text(if (editing != null) "编辑常用网站" else "添加常用找书网站", color = colors.text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = onNameChange,
                    singleLine = true,
                    label = { Text("网站名称（可选）") },
                    placeholder = { Text("如：古登堡计划 / 个人书源") },
                    shape = inputShape(btnStyle),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = onUrlChange,
                    singleLine = true,
                    label = { Text("网址（仅支持 http / https）") },
                    placeholder = { Text("https://example.com") },
                    shape = inputShape(btnStyle),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = noteInput,
                    onValueChange = onNoteChange,
                    singleLine = true,
                    label = { Text("备注（可选）") },
                    placeholder = { Text("如：TXT 下载、免登录") },
                    shape = inputShape(btnStyle),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = normalizeBookmarkUrl(urlInput) != null,
                onClick = {
                    scope.launch {
                        runCatching {
                            if (editing != null) {
                                webSiteRepo.update(editing.id, nameInput, urlInput, noteInput)
                            } else {
                                webSiteRepo.add(nameInput, urlInput, noteInput)
                            }
                        }.onSuccess {
                            onSaved()
                        }.onFailure { err ->
                            onNotice(err.message ?: "保存网站失败")
                        }
                    }
                }
            ) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
internal fun ManageWebSitesDialog(
    webSites: List<WebSiteBookmark>,
    webSiteRepo: WebSiteRepository,
    scope: CoroutineScope,
    colors: ReaderColors,
    btnStyle: ButtonStyle,
    onExportFile: () -> Unit,
    onPasteJson: () -> Unit,
    onImportFile: () -> Unit,
    onEditSite: (WebSiteBookmark) -> Unit,
    onAddSite: () -> Unit,
    onChanged: () -> Unit,
    onNotice: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = { Text("管理常用找书网站", color = colors.text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Muted("导出前请检查网址路径和备注。备份移除查询参数，恢复后需重新开启找书。")
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        enabled = webSites.isNotEmpty(),
                        shape = buttonShape(btnStyle),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.weight(1f),
                        onClick = {
                            scope.launch {
                                runCatching {
                                    val json = webSiteRepo.exportToJson()
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    cm?.setPrimaryClip(ClipData.newPlainText("常用找书网站备份", json))
                                    json
                                }.onSuccess {
                                    onNotice("已复制 ${webSites.size} 个网站备份 JSON 到剪贴板")
                                }
                            }
                        }
                    ) {
                        AppIcon(AppIconToken.COPY, null, size = 14.dp, tint = colors.accent)
                        Spacer(Modifier.width(4.dp))
                        Text("复制备份", fontSize = 11.5.sp, maxLines = 1, softWrap = false)
                    }
                    OutlinedButton(
                        enabled = webSites.isNotEmpty(),
                        shape = buttonShape(btnStyle),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.weight(1f),
                        onClick = onExportFile
                    ) {
                        AppIcon(AppIconToken.DOWNLOAD, null, size = 14.dp, tint = colors.accent)
                        Spacer(Modifier.width(4.dp))
                        Text("导出文件", fontSize = 11.5.sp, maxLines = 1, softWrap = false)
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        shape = buttonShape(btnStyle),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.weight(1f),
                        onClick = onPasteJson
                    ) {
                        Text("粘贴 JSON 恢复", fontSize = 11.5.sp, maxLines = 1, softWrap = false)
                    }
                    OutlinedButton(
                        shape = buttonShape(btnStyle),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.weight(1f),
                        onClick = onImportFile
                    ) {
                        Text("从文件导入", fontSize = 11.5.sp, maxLines = 1, softWrap = false)
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = colors.line)
                if (webSites.isEmpty()) {
                    Text("暂无收藏网站，可先添加或导入 JSON 备份。", fontSize = 12.5.sp, color = colors.secondary)
                } else {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 280.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        itemsIndexed(webSites, key = { _, item -> item.id }) { idx, site ->
                            val isPinned = site.pinnedAt > 0L
                            val canMoveUp = idx > 0 && (webSites[idx - 1].pinnedAt > 0L) == isPinned
                            val canMoveDown = idx < webSites.lastIndex && (webSites[idx + 1].pinnedAt > 0L) == isPinned
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = colors.background,
                                border = BorderStroke(1.dp, colors.line),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (isPinned) {
                                            AppIcon(AppIconToken.PIN, null, size = 13.dp, tint = colors.accent)
                                            Spacer(Modifier.width(4.dp))
                                        }
                                        Text(
                                            site.name,
                                            fontSize = 13.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.text,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    Text(
                                        extractDisplayHost(site.url) + if (site.note.isNotBlank()) " · ${site.note}" else "",
                                        fontSize = 11.sp,
                                        color = colors.secondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        IconButton(
                                            onClick = {
                                                scope.launch {
                                                    webSiteRepo.togglePin(site.id)
                                                    onChanged()
                                                }
                                            },
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            AppIcon(
                                                AppIconToken.PIN,
                                                if (isPinned) "取消置顶" else "置顶",
                                                size = 16.dp,
                                                tint = if (isPinned) colors.accent else colors.secondary
                                            )
                                        }
                                        IconButton(
                                            enabled = canMoveUp,
                                            onClick = {
                                                scope.launch {
                                                    webSiteRepo.move(site.id, -1)
                                                    onChanged()
                                                }
                                            },
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            AppIcon(
                                                AppIconToken.ARROW_UP,
                                                "上移",
                                                size = 16.dp,
                                                tint = if (canMoveUp) colors.text else colors.secondary.copy(alpha = 0.3f)
                                            )
                                        }
                                        IconButton(
                                            enabled = canMoveDown,
                                            onClick = {
                                                scope.launch {
                                                    webSiteRepo.move(site.id, 1)
                                                    onChanged()
                                                }
                                            },
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            AppIcon(
                                                AppIconToken.ARROW_DOWN,
                                                "下移",
                                                size = 16.dp,
                                                tint = if (canMoveDown) colors.text else colors.secondary.copy(alpha = 0.3f)
                                            )
                                        }
                                        IconButton(
                                            onClick = { onEditSite(site) },
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            AppIcon(AppIconToken.EDIT, "编辑", size = 16.dp, tint = colors.accent)
                                        }
                                        IconButton(
                                            onClick = {
                                                scope.launch {
                                                    webSiteRepo.delete(site.id)
                                                    onChanged()
                                                }
                                            },
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            AppIcon(AppIconToken.DELETE, "删除", size = 16.dp, tint = MaterialTheme.colorScheme.error, forceNeutral = true)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("完成") }
        },
        dismissButton = {
            TextButton(onClick = onAddSite) { Text("+ 添加网站") }
        }
    )
}

@Composable
internal fun ImportWebSitesJsonDialog(
    jsonInput: String,
    onJsonChange: (String) -> Unit,
    shelves: List<BookShelf>,
    webSiteRepo: WebSiteRepository,
    scope: CoroutineScope,
    colors: ReaderColors,
    btnStyle: ButtonStyle,
    onImported: (added: Int) -> Unit,
    onNotice: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = { Text("粘贴 JSON 恢复常用网站", color = colors.text) },
        text = {
            OutlinedTextField(
                value = jsonInput,
                onValueChange = onJsonChange,
                minLines = 4,
                maxLines = 8,
                label = { Text("备份 JSON 内容") },
                placeholder = { Text("粘贴枕书导出的常用网站 JSON…") },
                shape = inputShape(btnStyle),
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(
                enabled = jsonInput.trim().isNotEmpty(),
                onClick = {
                    scope.launch {
                        runCatching { webSiteRepo.importFromJson(jsonInput, availableShelves = shelves.map { it.name }) }
                            .onSuccess { (_, added) -> onImported(added) }
                            .onFailure { err -> onNotice(err.message ?: "导入失败") }
                    }
                }
            ) { Text("导入合并") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
internal fun BatchAssignShelfDialog(
    selectedBatchIds: Set<String>,
    shelves: List<BookShelf>,
    repo: BookRepository,
    scope: CoroutineScope,
    colors: ReaderColors,
    onRequestCreateShelf: () -> Unit,
    onAssigned: (count: Int, shelfName: String) -> Unit,
    onNotice: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = { Text("将已选 ${selectedBatchIds.size} 本移入书单", color = colors.text) },
        text = {
            if (shelves.isEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("暂无自定义书单，请先新建书单。", fontSize = 13.sp, color = colors.secondary)
                    TextButton(onClick = onRequestCreateShelf) { Text("+ 新建书单") }
                }
            } else {
                LazyColumn(modifier = Modifier.heightIn(max = 240.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(shelves, key = { it.id }) { shelf ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = colors.background,
                            border = BorderStroke(1.dp, colors.line),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val ids = selectedBatchIds.toList()
                                    scope.launch {
                                        runCatching { repo.batchAssignShelf(ids, shelf.id) }
                                            .onSuccess { onAssigned(ids.size, shelf.name) }
                                            .onFailure { err -> onNotice(err.message ?: "移入失败") }
                                    }
                                }
                        ) {
                            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                AppIcon(AppIconToken.FOLDER_PLUS, null, size = 18.dp, tint = colors.accent)
                                Spacer(Modifier.width(10.dp))
                                Text(shelf.name, color = colors.text, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    )
}

@Composable
internal fun BatchDeleteBooksDialog(
    selectedBatchIds: Set<String>,
    repo: BookRepository,
    scope: CoroutineScope,
    colors: ReaderColors,
    onCompleted: (success: Boolean, count: Int) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = { Text("删除已选 ${selectedBatchIds.size} 本书籍？", color = colors.text) },
        text = { Text("将停止下载和听书。所选书籍的本机原文、缓存、图片、书签、划线、笔记与阅读进度将一并删除，此操作不可撤销。", color = colors.secondary) },
        confirmButton = {
            TextButton(onClick = {
                val ids = selectedBatchIds.toList()
                scope.launch {
                    ids.forEach { ReaderTtsManager.stopIfActiveForBook(it) }
                    val outcome = runCatching { repo.batchDelete(ids) }
                    if (outcome.isSuccess) ReaderTtsManager.stopIfBookDeleted(ids, context)
                    onCompleted(outcome.isSuccess, ids.size)
                }
            }) { Text("删除", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
