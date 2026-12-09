package com.yueye.reader.ui

import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.yueye.reader.core.Block
import com.yueye.reader.core.BlockKind
import com.yueye.reader.data.Book
import com.yueye.reader.data.BookRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

// Bounded, JVM-testable helpers shared by display, save and restore.
internal fun readerImageDecodeSize(): Pair<Int, Int> = 900 to 1350

internal fun readerBlockKey(chapter: Int, block: Int): String = "$chapter:$block"

internal fun safeReaderChapterIndex(index: Int, count: Int): Int =
    if (count <= 0) 0 else index.coerceIn(0, count - 1)

/** Every catalog selection dismisses the catalog, even when it targets the current chapter. */
internal fun readerChapterSelection(current: Int, selected: Int, count: Int, dismiss: () -> Unit): Int {
    dismiss()
    val target = safeReaderChapterIndex(selected, count)
    return if (target == current) current else target
}

/** scroll is a zero-based block index; one past the final block selects the footer. */
internal fun readerRestoreItem(saved: Int, blockCount: Int, headerCount: Int): Int =
    headerCount + saved.coerceIn(0, blockCount.coerceAtLeast(0))

/** Pager page 0 is the chapter title; body blocks occupy pages 1..N, then the footer. */
internal fun readerRestorePagerPage(savedBlock: Int, blockCount: Int): Int =
    if (blockCount <= 0) 0 else savedBlock.coerceIn(0, blockCount - 1) + 1

internal fun readerShouldWriteProgress(revision: Long, writtenRevision: Long): Boolean = revision >= writtenRevision

/** An exit write must finish even if the reader is cancelled while the user leaves. */
internal suspend fun <T> readerPersistUninterruptibly(save: suspend () -> T): T =
    withContext(NonCancellable) { save() }

internal suspend fun readerLeaveAfterSave(save: suspend () -> Boolean, onLeave: () -> Unit): Boolean {
    return try {
        if (!save()) return false
        onLeave()
        true
    } catch (failure: CancellationException) {
        throw failure
    } catch (_: Exception) {
        false
    }
}

internal fun readerProgressPercent(chapter: Int, chapterCount: Int, block: Int, blockCount: Int): Float =
    if (chapterCount <= 0) 0f else ((chapter + block.toFloat() / blockCount.coerceAtLeast(1)) / chapterCount).coerceIn(0f, 1f)

internal fun readerProgressBlock(saved: Int, blockCount: Int): Int =
    if (blockCount <= 0) 0 else saved.coerceIn(0, blockCount - 1)

/** Pager can report page -1 before its first layout; only body pages own blocks. */
internal fun readerPagerBlockAt(page: Int, blockCount: Int): Int? =
    if (page < 1 || page > blockCount) null else page - 1

/** Resolve an anchor to a chapter-local block position; Block.index is book-global. */
internal suspend fun readerAnchorBlock(savedBlock: Int, blocks: List<Block>, anchor: String, readText: suspend (Block) -> String): Int {
    var target = readerProgressBlock(savedBlock, blocks.size)
    val savedAnchor = anchor.trim()
    if (savedAnchor.isNotBlank() && !runCatching { blocks.getOrNull(target)?.let { readText(it) }?.trim().orEmpty().startsWith(savedAnchor) }.getOrDefault(false)) {
        blocks.withIndex().firstOrNull { (_, block) ->
            runCatching { readText(block).trim().startsWith(savedAnchor) }.getOrDefault(false)
        }?.let { target = it.index }
    }
    return target
}

internal data class ReaderPositionTarget(val bookId: String, val chapter: Int, val scrollMode: Boolean)

internal fun readerPositionSynchronized(actual: ReaderPositionTarget?, expected: ReaderPositionTarget, restored: Boolean): Boolean =
    restored && actual == expected

internal fun readerSaveTargetCurrent(captured: ReaderPositionTarget, latest: ReaderPositionTarget, synchronized: Boolean): Boolean =
    synchronized && captured == latest

internal data class ReaderBlockPosition(val block: Int, val offset: Int)

/** Ignore stale list/pager events until the requested chapter and mode are laid out. */
internal fun readerListPosition(synchronized: Boolean, first: Int, offset: Int, headerCount: Int, blockCount: Int): ReaderBlockPosition? {
    if (!synchronized) return null
    val block = first - headerCount
    return ReaderBlockPosition(
        readerProgressBlock(block, blockCount),
        if (block in 0 until blockCount) offset else 0
    )
}

internal fun readerPagerPosition(synchronized: Boolean, page: Int, blockCount: Int): ReaderBlockPosition? {
    if (!synchronized) return null
    val block = readerPagerBlockAt(page, blockCount)?.takeIf { it in 0 until blockCount } ?: return null
    return ReaderBlockPosition(block, 0)
}

internal const val READER_BLOCK_READ_ERROR = "⚠ 正文读取失败，可跳过本章或重新打开书籍"

internal fun readerBlockTextOrEmpty(source: File, block: Block): String = runCatching {
    com.yueye.reader.core.BookParser.readBlock(source, block)
}.getOrDefault("")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    bookId: String,
    repo: BookRepository,
    settings: ReaderSettings,
    readerMode: Boolean,
    onModeChange: (Boolean) -> Unit,
    onBack: () -> Unit,
    onDeleted: () -> Unit
) {
    val context = LocalContext.current
    var loadState by remember(bookId) { mutableStateOf<Pair<Boolean, Book?>>(Pair(true, null)) }
    LaunchedEffect(bookId) {
        loadState = Pair(false, runCatching { repo.book(bookId) }.getOrNull())
    }
    val loaded = loadState.second
    if (!loadState.first && loaded == null) {
        Box(Modifier.fillMaxSize().background(colorsFor(settings.theme).background), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                Text("书籍不存在或已删除", fontSize = 18.sp)
                Button(onClick = onBack, modifier = Modifier.padding(top = 16.dp)) { Text("返回书库") }
            }
        }
        return
    }
    if (loaded == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("正在打开书籍…") }
        return
    }
    if (loaded.chapters.isEmpty()) {
        Box(Modifier.fillMaxSize().background(colorsFor(settings.theme).background), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                Text("书籍没有可阅读章节", fontSize = 18.sp)
                Button(onClick = onBack, modifier = Modifier.padding(top = 16.dp)) { Text("返回书库") }
            }
        }
        return
    }

    val scope = rememberCoroutineScope()
    val colors = colorsFor(settings.theme)
    val streamIndex = remember(loaded.id, loaded.chapters, loaded.blocks, loaded.missingImages.size) {
        BookStreamIndex.build(loaded.chapters, loaded.blocks, loaded.missingImages.size)
    }

    var chapterIndex by remember(bookId) { mutableIntStateOf(safeReaderChapterIndex(loaded.chapterIndex, loaded.chapters.size)) }
    var currentBlock by remember(bookId) { mutableIntStateOf(0) }
    var currentOffset by remember(bookId) { mutableIntStateOf(0) }
    var restored by remember(bookId) { mutableStateOf(false) }
    var scrollSyncNonce by remember(bookId) { mutableIntStateOf(0) }
    var scrollReady by remember(bookId, readerMode, scrollSyncNonce) { mutableStateOf(false) }
    var pagerJumpToEnd by remember(bookId) { mutableStateOf(false) }

    val listState = rememberLazyListState()
    var showTools by remember { mutableStateOf(false) }
    var showCatalog by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var fullImage by remember { mutableStateOf<Pair<File, String>?>(null) }

    val saveMutex = remember { Mutex() }
    var saveRevision by remember(bookId) { mutableLongStateOf(0L) }
    var writtenRevision by remember(bookId) { mutableLongStateOf(0L) }
    var pendingSave by remember { mutableStateOf<Job?>(null) }
    var latestPercent by remember(bookId) { mutableFloatStateOf(loaded.percent.coerceIn(0f, 1f)) }
    var paginatedPageCounter by remember(bookId) { mutableStateOf("") }

    val chapter = loaded.chapters[safeReaderChapterIndex(chapterIndex, loaded.chapters.size)]
    val chapterBlocks = remember(loaded.id, chapterIndex) { loaded.blocks.filter { it.chapter == chapterIndex } }

    // Initial anchor restoration from persisted metadata
    LaunchedEffect(bookId) {
        val restoredChapter = safeReaderChapterIndex(loaded.chapterIndex, loaded.chapters.size)
        val restoredBlocks = loaded.blocks.filter { it.chapter == restoredChapter }
        val targetBlock = readerAnchorBlock(loaded.scroll, restoredBlocks, loaded.anchor) { block ->
            try { repo.text(loaded, block) } catch (_: Exception) { "" }
        }
        chapterIndex = restoredChapter
        currentBlock = targetBlock.coerceIn(0, restoredBlocks.lastIndex.coerceAtLeast(0))
        currentOffset = loaded.offset.coerceAtLeast(0)
        latestPercent = readerProgressPercent(restoredChapter, loaded.chapters.size, currentBlock, restoredBlocks.size)
        restored = true
    }

    DisposableEffect(settings.keepAwake, context) {
        val window = (context as? android.app.Activity)?.window
        if (settings.keepAwake) window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    suspend fun saveSnapshotNow(force: Boolean = false): Boolean {
        if (!restored && !force) return true
        val revision = ++saveRevision
        val snapChapter = safeReaderChapterIndex(chapterIndex, loaded.chapters.size)
        val snapBlocks = loaded.blocks.filter { it.chapter == snapChapter }
        val snapBlock = currentBlock.coerceIn(0, snapBlocks.lastIndex.coerceAtLeast(0))
        val snapOffset = currentOffset.coerceAtLeast(0)
        return readerPersistUninterruptibly {
            saveMutex.withLock {
                if (!readerShouldWriteProgress(revision, writtenRevision)) return@withLock true
                val anchor = if (snapBlocks.isNotEmpty()) {
                    runCatching { repo.text(loaded, snapBlocks[snapBlock]) }.getOrDefault("").take(120)
                } else ""
                val percent = readerProgressPercent(snapChapter, loaded.chapters.size, snapBlock, snapBlocks.size)
                repo.saveProgress(bookId, snapChapter, percent, anchor, snapBlock, snapOffset)
                writtenRevision = revision
                latestPercent = percent
            }
            true
        }
    }

    fun scheduleSave() {
        pendingSave?.cancel()
        pendingSave = scope.launch {
            delay(500)
            runCatching { saveSnapshotNow() }
        }
    }

    suspend fun exitReader() {
        pendingSave?.cancelAndJoin()
        runCatching { saveSnapshotNow(force = true) }
        onBack()
    }

    suspend fun goTo(index: Int, toEnd: Boolean = false) {
        val target = readerChapterSelection(chapterIndex, index, loaded.chapters.size) {
            showCatalog = false
            showTools = false
        }
        if (target == chapterIndex && !toEnd) {
            if (readerMode) {
                currentBlock = 0
                currentOffset = 0
                scrollSyncNonce++
            }
            return
        }
        pendingSave?.cancelAndJoin()
        runCatching { saveSnapshotNow() }
        val targetBlocks = loaded.blocks.filter { it.chapter == target }
        chapterIndex = target
        currentBlock = if (toEnd && targetBlocks.isNotEmpty()) targetBlocks.lastIndex else 0
        currentOffset = 0
        pagerJumpToEnd = toEnd
        latestPercent = readerProgressPercent(target, loaded.chapters.size, currentBlock, targetBlocks.size)
        if (readerMode) {
            scrollReady = false
            scrollSyncNonce++
        }
    }

    // Continuous scroll mode: race-free positioning on initial restore, mode switch, or explicit chapter jump
    LaunchedEffect(bookId, readerMode, restored, scrollSyncNonce) {
        if (!restored || !readerMode) return@LaunchedEffect
        scrollReady = false
        snapshotFlow { listState.layoutInfo.totalItemsCount }.first { it > 0 }
        val targetItem = streamIndex.itemIndexFor(chapterIndex, currentBlock, currentOffset)
        val targetOffset = if (currentBlock == 0 && currentOffset == 0) 0 else currentOffset.coerceAtLeast(0)
        listState.scrollToItem(targetItem, targetOffset)
        if (targetOffset > 0) {
            withFrameNanos { }
            if (listState.layoutInfo.visibleItemsInfo.none { it.index == targetItem }) {
                listState.scrollToItem(targetItem, 0)
            }
        }
        currentOffset = if (listState.firstVisibleItemIndex == targetItem) listState.firstVisibleItemScrollOffset else 0
        scrollReady = true
    }

    // Continuous scroll mode: track cross-chapter scroll position and debounce persist
    LaunchedEffect(listState, bookId, readerMode, restored, scrollReady) {
        if (!restored || !readerMode || !scrollReady) return@LaunchedEffect
        scheduleSave()
        snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
            .drop(1)
            .collect { (first, offset) ->
                val pos = streamIndex.positionAt(first, offset)
                chapterIndex = pos.chapterIndex
                currentBlock = pos.localBlockIndex
                currentOffset = pos.pixelOffset
                latestPercent = pos.percent
                scheduleSave()
            }
    }

    DisposableEffect(bookId) {
        onDispose {
            pendingSave?.cancel()
            val persistScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)
            persistScope.launch(Dispatchers.Main.immediate) { runCatching { saveSnapshotNow(force = true) } }
        }
    }

    BackHandler(fullImage != null) { fullImage = null }
    BackHandler(fullImage == null && (showCatalog || showSettings)) { showCatalog = false; showSettings = false }
    BackHandler(fullImage == null && !showCatalog && !showSettings) { scope.launch { exitReader() } }

    Box(Modifier.fillMaxSize().background(colors.background)) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (readerMode) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) { detectTapGestures(onTap = { showTools = !showTools }) },
                        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 18.dp)
                    ) {
                        items(streamIndex.items, key = { it.key }) { item ->
                            when (item) {
                                is StreamItem.MissingImageBanner -> {
                                    Text(
                                        "⚠ 本书缺少 ${item.missingCount} 张图片，已保留缺图占位",
                                        color = MaterialTheme.colorScheme.error,
                                        fontSize = 12.sp,
                                        modifier = Modifier.padding(bottom = 16.dp)
                                    )
                                }
                                is StreamItem.ChapterHeader -> {
                                    Column(Modifier.fillMaxWidth().padding(top = if (item.chapterIndex == 0) 8.dp else 28.dp, bottom = 22.dp)) {
                                        if (item.chapterIndex > 0) {
                                            HorizontalDivider(
                                                Modifier.padding(bottom = 24.dp),
                                                color = colors.text.copy(alpha = 0.12f)
                                            )
                                        }
                                        Text(
                                            item.title,
                                            Modifier.fillMaxWidth(),
                                            style = settings.bodyStyle().copy(
                                                fontSize = (settings.fontSize + 4).sp,
                                                fontWeight = FontWeight.Bold,
                                                fontFamily = FontFamily.Serif
                                            )
                                        )
                                    }
                                }
                                is StreamItem.ContentBlock -> {
                                    val skipTitle = if (item.localBlockIndex == 0 && item.block.kind == BlockKind.HEADING) {
                                        loaded.chapters.getOrNull(item.chapterIndex)?.title
                                    } else null
                                    ReaderBlock(
                                        chapter = item.chapterIndex,
                                        block = item.block,
                                        book = loaded,
                                        settings = settings,
                                        skipIfHeadingMatches = skipTitle,
                                        onImage = { path, alt -> fullImage = File(loaded.dir, path) to alt }
                                    )
                                }
                                is StreamItem.ChapterEnd -> {
                                    Text(
                                        if (item.isLastChapter) "—— 全书完 ——" else "—— 第 ${item.chapterIndex + 1} 章完 ——",
                                        Modifier.fillMaxWidth().padding(vertical = 20.dp),
                                        textAlign = TextAlign.Center,
                                        fontSize = 12.sp,
                                        color = colors.secondary
                                    )
                                }
                            }
                        }
                    }
                } else {
                    BoxWithConstraints(Modifier.fillMaxSize()) {
                        val skipLeadingHeading = chapterBlocks.firstOrNull()?.kind == BlockKind.HEADING
                        val pageGroups = remember(
                            loaded.id,
                            chapterIndex,
                            settings.fontSize,
                            settings.lineSpacing,
                            maxWidth,
                            maxHeight,
                            skipLeadingHeading
                        ) {
                            paginateChapterBlocks(
                                blocks = chapterBlocks,
                                fontSizeSp = settings.fontSize,
                                lineSpacing = settings.lineSpacing,
                                viewportHeightDp = maxHeight.value,
                                viewportWidthDp = maxWidth.value,
                                skipLeadingHeading = skipLeadingHeading
                            )
                        }
                        val contentPageCount = pageGroups.size.coerceAtLeast(1)
                        val totalPagerPages = contentPageCount + 1
                        val pagerState = key(loaded.id, chapterIndex, contentPageCount) {
                            val initial = if (pagerJumpToEnd) {
                                contentPageCount - 1
                            } else {
                                pageIndexForBlock(pageGroups, currentBlock).coerceIn(0, contentPageCount - 1)
                            }
                            rememberPagerState(initialPage = initial) { totalPagerPages }
                        }
                        var pagerReady by remember(loaded.id, chapterIndex, contentPageCount) { mutableStateOf(false) }

                        LaunchedEffect(loaded.id, chapterIndex, contentPageCount, restored) {
                            if (!restored) return@LaunchedEffect
                            pagerReady = false
                            snapshotFlow { pagerState.layoutInfo.visiblePagesInfo.size }.first { it > 0 }
                            val targetPage = if (pagerJumpToEnd) {
                                pagerJumpToEnd = false
                                contentPageCount - 1
                            } else {
                                pageIndexForBlock(pageGroups, currentBlock).coerceIn(0, contentPageCount - 1)
                            }
                            if (pagerState.currentPage != targetPage) {
                                pagerState.scrollToPage(targetPage)
                            }
                            val activePage = pagerState.currentPage.coerceIn(0, contentPageCount - 1)
                            paginatedPageCounter = "第 ${chapterIndex + 1}/${loaded.chapters.size} 章 · 第 ${activePage + 1}/$contentPageCount 页"
                            pagerReady = true
                        }

                        LaunchedEffect(pagerState, loaded.id, chapterIndex, contentPageCount, restored, pagerReady) {
                            if (!restored || !pagerReady) return@LaunchedEffect
                            scheduleSave()
                            snapshotFlow { pagerState.settledPage }.drop(1).collect { settled ->
                                if (settled in 0 until contentPageCount) {
                                    val firstBlock = firstBlockOfPage(pageGroups, settled) ?: 0
                                    currentBlock = firstBlock
                                    currentOffset = 0
                                    latestPercent = readerProgressPercent(
                                        chapterIndex,
                                        loaded.chapters.size,
                                        firstBlock,
                                        chapterBlocks.size
                                    )
                                    paginatedPageCounter = "第 ${chapterIndex + 1}/${loaded.chapters.size} 章 · 第 ${settled + 1}/$contentPageCount 页"
                                    scheduleSave()
                                } else {
                                    paginatedPageCounter = "第 ${chapterIndex + 1}/${loaded.chapters.size} 章 · 章尾"
                                }
                            }
                        }

                        HorizontalPager(
                            state = pagerState,
                            modifier = Modifier
                                .fillMaxSize()
                                .pointerInput(chapterIndex, contentPageCount) {
                                    detectTapGestures { offset ->
                                        when (resolveTapZone(offset.x, size.width.toFloat())) {
                                            TapZone.CENTER -> showTools = !showTools
                                            TapZone.PREVIOUS -> {
                                                showTools = false
                                                scope.launch {
                                                    if (pagerState.currentPage > 0) {
                                                        pagerState.animateScrollToPage(pagerState.currentPage - 1)
                                                    } else if (chapterIndex > 0) {
                                                        goTo(chapterIndex - 1, toEnd = true)
                                                    }
                                                }
                                            }
                                            TapZone.NEXT -> {
                                                showTools = false
                                                scope.launch {
                                                    if (pagerState.currentPage < contentPageCount - 1) {
                                                        pagerState.animateScrollToPage(pagerState.currentPage + 1)
                                                    } else if (chapterIndex < loaded.chapters.lastIndex) {
                                                        goTo(chapterIndex + 1, toEnd = false)
                                                    } else if (pagerState.currentPage < totalPagerPages - 1) {
                                                        pagerState.animateScrollToPage(totalPagerPages - 1)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                },
                            contentPadding = PaddingValues(0.dp)
                        ) { page ->
                            if (page >= contentPageCount) {
                                Box(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 14.dp)) {
                                    ChapterFooter(
                                        index = chapterIndex,
                                        count = loaded.chapters.size,
                                        percent = latestPercent,
                                        colors = colors,
                                        onPrevious = { scope.launch { goTo(chapterIndex - 1, toEnd = false) } },
                                        onNext = { scope.launch { goTo(chapterIndex + 1, toEnd = false) } }
                                    )
                                }
                            } else {
                                val group = pageGroups.getOrNull(page).orEmpty()
                                Column(
                                    Modifier
                                        .fillMaxSize()
                                        .padding(horizontal = 24.dp, vertical = 14.dp)
                                        .verticalScroll(rememberScrollState()),
                                    verticalArrangement = if (group.size == 1 && chapterBlocks.getOrNull(group[0])?.kind == BlockKind.IMAGE) {
                                        Arrangement.Center
                                    } else {
                                        Arrangement.Top
                                    }
                                ) {
                                    if (page == 0) {
                                        Text(
                                            chapter.title,
                                            Modifier.fillMaxWidth().padding(bottom = 18.dp, top = 4.dp),
                                            style = settings.bodyStyle().copy(
                                                fontSize = (settings.fontSize + 4).sp,
                                                fontWeight = FontWeight.Bold,
                                                fontFamily = FontFamily.Serif
                                            )
                                        )
                                        if (loaded.missingImages.isNotEmpty() && chapterIndex == 0) {
                                            Text(
                                                "⚠ 本书缺少 ${loaded.missingImages.size} 张图片，已保留缺图占位",
                                                color = MaterialTheme.colorScheme.error,
                                                fontSize = 12.sp,
                                                modifier = Modifier.padding(bottom = 12.dp)
                                            )
                                        }
                                    }
                                    if (group.isEmpty()) {
                                        Text("本章暂无内容", color = colors.secondary, modifier = Modifier.padding(top = 24.dp))
                                    } else {
                                        for (localIdx in group) {
                                            val block = chapterBlocks.getOrNull(localIdx) ?: continue
                                            val skipTitle = if (localIdx == 0 && block.kind == BlockKind.HEADING) chapter.title else null
                                            ReaderBlock(
                                                chapter = chapterIndex,
                                                block = block,
                                                book = loaded,
                                                settings = settings,
                                                skipIfHeadingMatches = skipTitle,
                                                onImage = { path, alt -> fullImage = File(loaded.dir, path) to alt }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Dedicated footer bar so text never overlaps page numbers or system navigation bar
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(34.dp)
                    .padding(horizontal = 24.dp),
                contentAlignment = Alignment.Center
            ) {
                val statusText = if (readerMode) {
                    "${chapter.title} · 第 ${chapterIndex + 1}/${loaded.chapters.size} 章 · 全书 ${(latestPercent * 100).toInt()}%"
                } else {
                    paginatedPageCounter.ifBlank { "第 ${chapterIndex + 1}/${loaded.chapters.size} 章" }
                }
                Text(
                    statusText,
                    color = colors.secondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (showTools) {
            Surface(color = colors.background.copy(alpha = 0.97f), shadowElevation = 4.dp) {
                Row(
                    Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { scope.launch { exitReader() } }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回书库") }
                    Column(Modifier.weight(1f)) {
                        Text(loaded.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                        Text(chapter.title, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = colors.secondary)
                    }
                    IconButton(onClick = { showCatalog = true }) { Icon(Icons.AutoMirrored.Filled.List, "章节目录") }
                    IconButton(onClick = { showSettings = true }) { Icon(Icons.Default.TextFields, "阅读设置") }
                }
            }
        }

        if (showCatalog) {
            ModalBottomSheet(onDismissRequest = { showCatalog = false }, containerColor = colors.background) {
                Catalog(loaded, chapterIndex, colors) { target ->
                    scope.launch { goTo(target, toEnd = false) }
                }
            }
        }

        if (showSettings) {
            val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
            ModalBottomSheet(
                onDismissRequest = { showSettings = false },
                sheetState = sheetState,
                containerColor = colors.background,
                scrimColor = Color.Black.copy(alpha = 0.25f)
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 24.dp, vertical = 8.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("阅读设置", Modifier.weight(1f), fontSize = 19.sp, fontWeight = FontWeight.Bold, color = colors.text)
                        TextButton(onClick = { showSettings = false }) { Text("完成") }
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("阅读模式", Modifier.weight(1f), color = colors.text)
                        ReadingModeSegmentedControl(
                            scrollMode = readerMode,
                            onSelect = { next ->
                                if (next != readerMode) {
                                    scope.launch {
                                        pendingSave?.cancelAndJoin()
                                        runCatching { saveSnapshotNow() }
                                        onModeChange(next)
                                        if (next) scrollSyncNonce++
                                    }
                                }
                            },
                            modifier = Modifier.width(210.dp)
                        )
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("字号", Modifier.weight(1f), color = colors.text)
                        IconButton(onClick = { settings.font(-1) }, enabled = canDecreaseFontSize(settings.fontSize)) {
                            Icon(Icons.Default.Remove, "减小字号")
                        }
                        Text("${settings.fontSize}sp", Modifier.width(56.dp), textAlign = TextAlign.Center, color = colors.text)
                        IconButton(onClick = { settings.font(1) }, enabled = canIncreaseFontSize(settings.fontSize)) {
                            Icon(Icons.Default.Add, "增大字号")
                        }
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("行距", Modifier.weight(1f), color = colors.text)
                        IconButton(onClick = { settings.spacing(-0.1f) }, enabled = canDecreaseLineSpacing(settings.lineSpacing)) {
                            Icon(Icons.Default.Remove, "减小行距")
                        }
                        Text("%.1f".format(settings.lineSpacing), Modifier.width(56.dp), textAlign = TextAlign.Center, color = colors.text)
                        IconButton(onClick = { settings.spacing(0.1f) }, enabled = canIncreaseLineSpacing(settings.lineSpacing)) {
                            Icon(Icons.Default.Add, "增大行距")
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemeMode.entries.forEach { mode ->
                            val label = when (mode) { ThemeMode.DAY -> "日间"; ThemeMode.EYE -> "护眼"; ThemeMode.NIGHT -> "夜间" }
                            FilterChip(
                                selected = settings.theme == mode,
                                onClick = { settings.updateTheme(mode) },
                                modifier = Modifier.weight(1f).height(48.dp),
                                label = { Text(label, maxLines = 1) }
                            )
                        }
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("屏幕常亮", Modifier.weight(1f), color = colors.text)
                        Switch(settings.keepAwake, settings::setAwake)
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }

    fullImage?.let { (file, alt) ->
        ZoomableImageLightbox(file = file, alt = alt, onDismiss = { fullImage = null })
    }
}

@Composable
private fun ZoomableImageLightbox(file: File, alt: String, onDismiss: () -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        var scale by remember(file) { mutableFloatStateOf(1f) }
        var offset by remember(file) { mutableStateOf(Offset.Zero) }
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.94f))
                .pointerInput(file) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val nextScale = (scale * zoom).coerceIn(1f, 4f)
                        scale = nextScale
                        offset = if (nextScale <= 1.01f) {
                            Offset.Zero
                        } else {
                            val maxX = size.width * (nextScale - 1f) / 2f
                            val maxY = size.height * (nextScale - 1f) / 2f
                            Offset(
                                x = (offset.x + pan.x).coerceIn(-maxX, maxX),
                                y = (offset.y + pan.y).coerceIn(-maxY, maxY)
                            )
                        }
                    }
                }
                .pointerInput(file) {
                    detectTapGestures(
                        onDoubleTap = {
                            if (scale > 1.05f) {
                                scale = 1f
                                offset = Offset.Zero
                            } else {
                                scale = 2.5f
                            }
                        }
                    )
                }
        ) {
            SubcomposeAsyncImage(
                model = ImageRequest.Builder(LocalContext.current).data(file).build(),
                contentDescription = alt,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
                    .graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offset.x,
                        translationY = offset.y
                    ),
                loading = { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Color.White) } },
                error = { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("⚠ 图片加载失败", color = Color.White) } }
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(12.dp)
                    .size(48.dp)
                    .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(24.dp))
            ) {
                Icon(Icons.Default.Close, contentDescription = "关闭大图", tint = Color.White)
            }
            if (alt.isNotBlank()) {
                Text(
                    "$alt · 双指缩放 ${"%.1f".format(scale)}x",
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 12.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(horizontal = 24.dp, vertical = 16.dp)
                )
            }
        }
    }
}

@Composable
private fun ChapterFooter(index: Int, count: Int, percent: Float, colors: ReaderColors, onPrevious: () -> Unit, onNext: () -> Unit) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = onPrevious, enabled = index > 0) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, null); Text("上一章") }
            TextButton(onClick = onNext, enabled = index < count - 1) { Text("下一章"); Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null) }
        }
        Text("${index + 1} / $count · 全书 ${(percent * 100).toInt()}%", color = colors.secondary, fontSize = 12.sp, modifier = Modifier.padding(top = 16.dp))
    }
}

@Composable
private fun ReaderBlock(
    chapter: Int,
    block: Block,
    book: Book,
    settings: ReaderSettings,
    skipIfHeadingMatches: String? = null,
    onImage: (String, String) -> Unit
) {
    var text by remember(chapter, block.index) { mutableStateOf("") }
    LaunchedEffect(chapter, book.source().path, block.index) {
        text = withContext(Dispatchers.IO) { readerBlockTextOrEmpty(book.source(), block) }
        if (text.isEmpty() && block.kind != BlockKind.RULE && block.kind != BlockKind.IMAGE) {
            text = READER_BLOCK_READ_ERROR
        }
    }
    val colors = colorsFor(settings.theme)
    when (block.kind) {
        BlockKind.HEADING -> {
            if (skipIfHeadingMatches != null && text.trim() == skipIfHeadingMatches.trim()) return
            if (text.isNotBlank()) {
                Text(
                    text,
                    Modifier.padding(top = 16.dp, bottom = 16.dp),
                    style = settings.bodyStyle().copy(fontWeight = FontWeight.Bold, fontSize = (settings.fontSize + 2).sp)
                )
            }
        }
        BlockKind.IMAGE -> {
            val path = block.imagePath
            if (path == null || !File(book.dir, path).isFile) {
                Surface(
                    Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    shape = RoundedCornerShape(8.dp),
                    color = colors.surface
                ) {
                    Text(
                        "⚠ 图片不可用：${block.imageAlt ?: path ?: "未知"}（${path ?: "路径无效"}）",
                        Modifier.padding(16.dp),
                        fontSize = 13.sp,
                        color = colors.secondary
                    )
                }
            } else {
                SampledImage(
                    file = File(book.dir, path),
                    alt = block.imageAlt ?: "插图",
                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp).clip(RoundedCornerShape(6.dp)),
                    background = colors.background
                ) { onImage(path, block.imageAlt ?: "插图") }
            }
        }
        BlockKind.RULE -> HorizontalDivider(Modifier.padding(vertical = 20.dp), color = colors.text.copy(alpha = 0.15f))
        BlockKind.QUOTE -> Surface(color = colors.accent.copy(alpha = 0.08f), modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
            Text(text, Modifier.padding(horizontal = 14.dp, vertical = 10.dp), style = settings.bodyStyle())
        }
        BlockKind.PARAGRAPH -> Text(text, Modifier.fillMaxWidth().padding(bottom = 12.dp), style = settings.bodyStyle())
    }
}

@Composable
private fun SampledImage(
    file: File,
    alt: String,
    modifier: Modifier,
    background: Color,
    onClick: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val (width, height) = readerImageDecodeSize()
    val click = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
    if (!file.isFile) {
        Box(modifier.fillMaxWidth().height(80.dp).background(background), contentAlignment = Alignment.Center) {
            Text("⚠ 图片文件不存在：$alt", Modifier.padding(20.dp), fontSize = 12.sp)
        }
        return
    }
    Box(
        modifier
            .heightIn(min = 64.dp, max = 460.dp)
            .then(click)
            .background(background),
        contentAlignment = Alignment.Center
    ) {
        SubcomposeAsyncImage(
            model = ImageRequest.Builder(context).data(file).size(width, height).build(),
            contentDescription = alt,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxWidth().heightIn(max = 460.dp),
            loading = { Box(Modifier.fillMaxWidth().height(80.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp) } },
            error = { Box(Modifier.fillMaxWidth().height(80.dp), contentAlignment = Alignment.Center) { Text("⚠ 图片加载失败 / 格式不支持", Modifier.padding(20.dp), fontSize = 12.sp) } }
        )
    }
}

@Composable
private fun Catalog(book: Book, current: Int, colors: ReaderColors, onSelect: (Int) -> Unit) {
    var query by remember { mutableStateOf("") }
    val filtered = book.chapters.filter { it.title.contains(query, true) }
    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 24.dp)) {
        Text("章节目录 · ${book.chapters.size} 章", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = colors.text)
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            placeholder = { Text("搜索章节") },
            leadingIcon = { Icon(Icons.Default.Search, null) },
            singleLine = true
        )
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 520.dp)) {
            itemsIndexed(filtered, key = { _, c -> c.index }) { _, chapter ->
                Surface(
                    color = if (chapter.index == current) colors.surface else Color.Transparent,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth().clickable { onSelect(chapter.index) }
                ) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (chapter.index == current) "✓" else "${chapter.index + 1}",
                            Modifier.width(40.dp),
                            fontSize = 12.sp,
                            color = if (chapter.index == current) colors.accent else colors.secondary
                        )
                        Text(
                            chapter.title,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            color = if (chapter.index == current) colors.accent else colors.text
                        )
                    }
                }
            }
            if (filtered.isEmpty()) item { Text("没有匹配的章节", Modifier.padding(24.dp), color = colors.secondary) }
        }
    }
}
