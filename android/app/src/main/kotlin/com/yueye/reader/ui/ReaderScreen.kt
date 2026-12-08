package com.yueye.reader.ui

import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yueye.reader.core.Block
import com.yueye.reader.core.BlockKind
import com.yueye.reader.data.Book
import com.yueye.reader.data.BookRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.io.File
import androidx.compose.foundation.layout.PaddingValues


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
fun ReaderScreen(bookId: String, repo: BookRepository, settings: ReaderSettings, readerMode: Boolean, onModeChange: (Boolean) -> Unit, onBack: () -> Unit, onDeleted: () -> Unit) {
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
    if (loaded == null) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("正在打开书籍…") }; return }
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
    var chapterIndex by remember(bookId) { mutableIntStateOf(safeReaderChapterIndex(loaded.chapterIndex, loaded.chapters.size)) }
    var restored by remember(bookId) { mutableStateOf(false) }
    val positionTarget = remember(bookId, chapterIndex, readerMode) { ReaderPositionTarget(bookId, chapterIndex, readerMode) }
    val latestPositionTarget by rememberUpdatedState(positionTarget)
    // A new chapter/mode starts with a different identity, so collectors are closed
    // during the very first recomposition, before any old layout event can arrive.
    var synchronizedTarget by remember(positionTarget) { mutableStateOf<ReaderPositionTarget?>(null) }
    val positionSynced = readerPositionSynchronized(synchronizedTarget, positionTarget, restored)
    val listState = rememberLazyListState()
    val latestChapterBlocks by rememberUpdatedState(loaded.blocks.filter { it.chapter == chapterIndex })
    var currentBlock by remember(bookId) { mutableIntStateOf(readerProgressBlock(loaded.scroll, latestChapterBlocks.size)) }
    var currentOffset by remember(bookId) { mutableIntStateOf(0) }
    // A chapter owns a fresh pager: never inherit the previous chapter's measurements or fling.
    val pagerState = key(chapterIndex) {
        rememberPagerState(initialPage = readerRestorePagerPage(currentBlock, latestChapterBlocks.size)) { latestChapterBlocks.size + 2 }
    }
    val colors = colorsFor(settings.theme)
    var showTools by remember { mutableStateOf(false) }
    var showCatalog by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var fullImage by remember { mutableStateOf<Pair<File, String>?>(null) }
    val saveMutex = remember { Mutex() }
    var saveRevision by remember(bookId) { mutableLongStateOf(0L) }
    var writtenRevision by remember(bookId) { mutableLongStateOf(0L) }
    var pendingSave by remember { mutableStateOf<Job?>(null) }
    var latestPercent by remember(bookId) { mutableFloatStateOf(loaded.percent.coerceIn(0f, 1f)) }
    val latestPercentForDisplay by rememberUpdatedState(latestPercent)
    val chapter = loaded.chapters[chapterIndex]
    val chapterBlocks = latestChapterBlocks
    val headerCount = if (loaded.missingImages.isNotEmpty()) 2 else 1

    DisposableEffect(positionTarget) {
        // A delayed save from the previous chapter/mode must not survive this gate.
        onDispose { pendingSave?.cancel() }
    }

    suspend fun saveNow(): Boolean {
        if (!restored) return true
        // Old composition closures capture the old gate/target; never save them against new state.
        if (!readerSaveTargetCurrent(positionTarget, latestPositionTarget, positionSynced)) return false
        // Capture an immutable snapshot before any suspension. Waiting for the mutex or IO
        // must never pair a newer chapter index with an older chapter's blocks/offset.
        val revision = ++saveRevision
        val currentIndex = chapterIndex
        val currentBlocks = loaded.blocks.filter { it.chapter == currentIndex }
        val offset = currentOffset
        val localBlock = currentBlock.coerceIn(0, currentBlocks.lastIndex.coerceAtLeast(0))
        return readerPersistUninterruptibly {
        saveMutex.withLock {
            if (!readerShouldWriteProgress(revision, writtenRevision)) return@withLock true
            val anchor = if (currentBlocks.isNotEmpty()) runCatching { repo.text(loaded, currentBlocks[localBlock]) }.getOrDefault("").take(120) else ""
            val percent = readerProgressPercent(currentIndex, loaded.chapters.size, localBlock, currentBlocks.size)
            repo.saveProgress(bookId, currentIndex, percent, anchor, localBlock, offset)
            // The loaded metadata/chapter list is immutable. Re-reading it here used to
            // restore stale progress and pair it with the newly selected chapter index.
            writtenRevision = revision
            latestPercent = percent
        }
        true
        }
    }
    fun scheduleSave() {
        pendingSave?.cancel()
        pendingSave = scope.launch { delay(500); runCatching { saveNow() } }
    }
    suspend fun exitReader() {
        pendingSave?.cancelAndJoin()
        val left = runCatching { readerLeaveAfterSave({ saveNow() }, onBack) }.getOrDefault(false)
        if (!left) android.widget.Toast.makeText(context, "保存阅读进度失败，请重试", android.widget.Toast.LENGTH_LONG).show()
    }
    suspend fun goTo(index: Int) {
        val target = readerChapterSelection(chapterIndex, index, loaded.chapters.size) {
            showCatalog = false
            showTools = false
        }
        if (target == chapterIndex) return
        pendingSave?.cancelAndJoin()
        if (positionSynced) saveNow()
        synchronizedTarget = null
        chapterIndex = target
        currentBlock = 0
        currentOffset = 0
        // The recomposed list/pager now owns the new chapter. Scrolling in this same
        // frame would still use the previous chapter's item/page count.
    }
    LaunchedEffect(bookId) {
        val restoredChapter = loaded.chapters[safeReaderChapterIndex(loaded.chapterIndex, loaded.chapters.size)]
        val restoredBlocks = loaded.blocks.filter { it.chapter == restoredChapter.index }
        // Persisted scroll is chapter-local, independent of heading/missing-image items.
        val targetBlock = readerAnchorBlock(loaded.scroll, restoredBlocks, loaded.anchor) { block ->
            // repo.text is suspend; an explicit try/catch keeps this callback non-inline.
            try { repo.text(loaded, block) } catch (_: Exception) { "" }
        }
        // Resolve the saved anchor independently of which view is currently mounted.
        currentBlock = targetBlock.coerceIn(0, restoredBlocks.lastIndex.coerceAtLeast(0))
        currentOffset = loaded.offset.coerceAtLeast(0)
        restored = true
    }
    DisposableEffect(settings.keepAwake, context) {
        val window = (context as? android.app.Activity)?.window
        if (settings.keepAwake) window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
    LaunchedEffect(positionTarget, restored) {
        if (!readerMode) snapshotFlow { pagerState.layoutInfo.visiblePagesInfo.size }.first { it > 0 }
        if (!restored) return@LaunchedEffect
        val targetBlock = currentBlock
        val targetOffset = currentOffset
        if (!readerMode) {
            val targetPage = readerRestorePagerPage(targetBlock, chapterBlocks.size)
            pagerState.scrollToPage(targetPage)
            if (targetBlock >= 0 && targetBlock < chapterBlocks.size) {
                snapshotFlow { pagerState.settledPage }.first { it == targetPage }
            } else {
                snapshotFlow { pagerState.layoutInfo.visiblePagesInfo }.first { pages ->
                    pages.any { it.index == 0 } && pages.all { it.index in 0..chapterBlocks.size + 1 }
                }
            }
        } else {
            val targetItem = readerRestoreItem(targetBlock, chapterBlocks.size, headerCount)
            listState.scrollToItem(targetItem, targetOffset)
            // An offset saved with different text metrics can push the requested
            // item above the viewport. Keep the block and discard that offset.
            if (targetOffset > 0 && listState.layoutInfo.visibleItemsInfo.none { it.index == targetItem }) {
                listState.scrollToItem(targetItem)
            }
            currentOffset = if (listState.firstVisibleItemIndex == targetItem) listState.firstVisibleItemScrollOffset else 0
        }
        synchronizedTarget = positionTarget
    }
    LaunchedEffect(listState, bookId, chapterIndex, restored, readerMode, synchronizedTarget) {
        if (!restored || !readerMode || !positionSynced) return@LaunchedEffect
        scheduleSave()
        snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }.drop(1).collect { (first, offset) ->
            val position = readerListPosition(positionSynced, first, offset, headerCount, chapterBlocks.size) ?: return@collect
            currentBlock = position.block
            currentOffset = position.offset
            scheduleSave()
        }
    }
    LaunchedEffect(pagerState, bookId, chapterIndex, restored, readerMode, synchronizedTarget) {
        if (!restored || readerMode || !positionSynced) return@LaunchedEffect
        scheduleSave()
        snapshotFlow { pagerState.settledPage }.drop(1).collect { page ->
            val position = readerPagerPosition(positionSynced, page, chapterBlocks.size) ?: return@collect
            currentBlock = position.block
            currentOffset = position.offset
            scheduleSave()
        }
    }
    DisposableEffect(bookId) {
        onDispose {
            // The repository coroutine scope remains alive when navigating back to the library.
            val persistScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)
            persistScope.launch(Dispatchers.Main.immediate) { runCatching { saveNow() } }
        }
    }
    BackHandler(showCatalog || showSettings) { showCatalog = false; showSettings = false }
    BackHandler(!showCatalog && !showSettings) { scope.launch { exitReader() } }

    Box(Modifier.fillMaxSize().background(colors.background)) {
        if (readerMode) LazyColumn(state = listState, modifier = Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures(onTap = { showTools = !showTools }) }, contentPadding = PaddingValues(horizontal = 24.dp, vertical = 32.dp)) {
            item {
                Text(chapter.title, Modifier.fillMaxWidth().padding(bottom = 28.dp, top = 16.dp), style = settings.bodyStyle().copy(fontSize = (settings.fontSize + 4).sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Serif))
            }
            if (loaded.missingImages.isNotEmpty()) item { Text("⚠ 本书缺少 ${loaded.missingImages.size} 张图片，已保留缺图占位", color = MaterialTheme.colorScheme.error, fontSize = 12.sp, modifier = Modifier.padding(bottom = 16.dp)) }
            itemsIndexed(chapterBlocks, key = { _, block -> readerBlockKey(block.chapter, block.index) }) { _, block ->
                ReaderBlock(block.chapter, block, loaded, settings, onImage = { path, alt -> fullImage = File(loaded.dir, path) to alt })
            }
            item { Spacer(Modifier.height(28.dp)); HorizontalDivider(color = colors.text.copy(alpha = 0.1f)); Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(enabled = chapterIndex > 0, onClick = { scope.launch { goTo(chapterIndex - 1) } }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, null); Text("上一章") }
                TextButton(enabled = chapterIndex < loaded.chapters.lastIndex, onClick = { scope.launch { goTo(chapterIndex + 1) } }) { Text("下一章"); Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null) }
            }; Text("${chapterIndex + 1} / ${loaded.chapters.size} · 全书 ${(latestPercentForDisplay * 100).toInt()}%", Modifier.fillMaxWidth().padding(bottom = 16.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center, fontSize = 12.sp, color = colors.secondary) }
        }
        else HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures(onTap = { showTools = !showTools }) }, contentPadding = PaddingValues(horizontal = 24.dp, vertical = 32.dp)) { page ->
            when {
                page == 0 -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(chapter.title, style = settings.bodyStyle().copy(fontSize = (settings.fontSize + 4).sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Serif), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    if (loaded.missingImages.isNotEmpty()) Text("⚠ 本书缺少 ${loaded.missingImages.size} 张图片，已保留缺图占位", color = MaterialTheme.colorScheme.error, fontSize = 12.sp, modifier = Modifier.padding(top = 16.dp))
                }
                page == chapterBlocks.size + 1 -> ChapterFooter(chapterIndex, loaded.chapters.size, latestPercentForDisplay, colors, onPrevious = { scope.launch { goTo(chapterIndex - 1) } }, onNext = { scope.launch { goTo(chapterIndex + 1) } })
                else -> {
                    val blockIndex = readerPagerBlockAt(page, chapterBlocks.size)
                    if (blockIndex == null || blockIndex !in chapterBlocks.indices) {
                        if (chapterBlocks.isEmpty()) ChapterFooter(chapterIndex, loaded.chapters.size, latestPercentForDisplay, colors, onPrevious = { scope.launch { goTo(chapterIndex - 1) } }, onNext = { scope.launch { goTo(chapterIndex + 1) } })
                        else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("正在准备正文…", color = colors.secondary) }
                    } else Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) { ReaderBlock(chapterIndex, chapterBlocks[blockIndex], loaded, settings, onImage = { path, alt -> fullImage = File(loaded.dir, path) to alt }) }
                }
            }
        }
        if (showTools) Surface(color = colors.background.copy(alpha = 0.97f), shadowElevation = 4.dp) {
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { scope.launch { exitReader() } }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回书库") }
                Column(Modifier.weight(1f)) { Text(loaded.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold); Text(chapter.title, fontSize = 11.sp, maxLines = 1, color = colors.secondary) }
                IconButton(onClick = { showCatalog = true }) { Icon(Icons.Default.List, "章节目录") }
                IconButton(onClick = { showSettings = true }) { Icon(Icons.Default.TextFields, "阅读设置") }
            }
        }
        if (showCatalog) {
            ModalBottomSheet(onDismissRequest = { showCatalog = false }, containerColor = colors.background) {
                Catalog(loaded, chapterIndex, colors) { scope.launch { goTo(it); showTools = false } }
            }
        }
        if (showSettings) {
            Dialog(onDismissRequest = { showSettings = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
                Surface(Modifier.fillMaxSize().background(colors.background), color = colors.background) {
                LazyColumn(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(24.dp)) {
                    item {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("阅读设置", Modifier.weight(1f), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                            TextButton(onClick = { showSettings = false }) { Text("关闭") }
                        }
                    }
                    item {
                        Row(Modifier.fillMaxWidth().padding(top = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("字号", Modifier.weight(1f))
                            IconButton(onClick = { settings.font(-1) }, enabled = settings.fontSize > 14) { Icon(Icons.Default.Remove, "减小字号") }
                            Text("${settings.fontSize}sp", Modifier.width(56.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                            IconButton(onClick = { settings.font(1) }, enabled = settings.fontSize < 30) { Icon(Icons.Default.Add, "增大字号") }
                        }
                    }
                    item {
                        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("行距", Modifier.weight(1f))
                            IconButton(onClick = { settings.spacing(-0.1f) }, enabled = settings.lineSpacing > 1.3f) { Icon(Icons.Default.Remove, "减小行距") }
                            Text("%.1f".format(settings.lineSpacing), Modifier.width(56.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                            IconButton(onClick = { settings.spacing(0.1f) }, enabled = settings.lineSpacing < 2.5f) { Icon(Icons.Default.Add, "增大行距") }
                        }
                    }
                    item {
                        Row(Modifier.fillMaxWidth().height(64.dp).padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            ThemeMode.entries.forEach { mode ->
                                val label = when (mode) { ThemeMode.DAY -> "日间"; ThemeMode.EYE -> "护眼"; ThemeMode.NIGHT -> "夜间" }
                                FilterChip(selected = settings.theme == mode, onClick = { settings.updateTheme(mode) }, modifier = Modifier.height(48.dp), label = { Text(label, maxLines = 1) })
                            }
                        }
                    }
                    item {
                        Row(Modifier.fillMaxWidth().height(64.dp).padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("滚动模式", Modifier.weight(1f))
                            Switch(readerMode, onModeChange)
                        }
                    }
                    item {
                        Row(Modifier.fillMaxWidth().height(64.dp).padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("屏幕常亮", Modifier.weight(1f))
                            Switch(settings.keepAwake, settings::setAwake)
                        }
                    }
                }
                }
            }
        }
    }
    if (!readerMode) {
        val chapterCounter = "${chapterIndex + 1} / ${loaded.chapters.size}"
        val pageCounter = readerPagerBlockAt(pagerState.currentPage, chapterBlocks.size)
            ?.takeIf { it in chapterBlocks.indices }
            ?.let { "${it + 1} / ${chapterBlocks.size}" }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            Text(
                if (pageCounter == null) chapterCounter else "$chapterCounter · $pageCounter",
                color = colors.secondary,
                fontSize = 11.sp,
                modifier = Modifier.padding(bottom = 8.dp)
            )
        }
    }
    fullImage?.let { (file, alt) -> Dialog(onDismissRequest = { fullImage = null }) { SampledImage(file, alt, Modifier.fillMaxWidth().heightIn(max = 600.dp), colors.background) } }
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
private fun ReaderBlock(chapter: Int, block: Block, book: Book, settings: ReaderSettings, onImage: (String, String) -> Unit) {
    var text by remember(chapter, block.index) { mutableStateOf("") }
    LaunchedEffect(chapter, book.source().path, block.index) {
        text = withContext(Dispatchers.IO) { readerBlockTextOrEmpty(book.source(), block) }
        if (text.isEmpty() && block.kind != BlockKind.RULE) text = READER_BLOCK_READ_ERROR
    }
    val colors = colorsFor(settings.theme)
    when (block.kind) {
        BlockKind.HEADING -> Text(text, Modifier.padding(top = 16.dp, bottom = 16.dp), style = settings.bodyStyle().copy(fontWeight = FontWeight.Bold, fontSize = (settings.fontSize + 2).sp))
        BlockKind.IMAGE -> {
            val path = block.imagePath
            if (path == null || !File(book.dir, path).isFile) Surface(Modifier.fillMaxWidth().padding(vertical = 12.dp), shape = RoundedCornerShape(8.dp), color = colors.surface) { Text("⚠ 图片不可用：${block.imageAlt ?: path ?: "未知"}（${path ?: "路径无效"}）", Modifier.padding(16.dp), fontSize = 13.sp, color = colors.secondary) } else SampledImage(File(book.dir, path), block.imageAlt ?: "插图", Modifier.fillMaxWidth().padding(vertical = 12.dp).clip(RoundedCornerShape(6.dp)), colors.background) { onImage(path, block.imageAlt ?: "插图") }
        }
        BlockKind.RULE -> HorizontalDivider(Modifier.padding(vertical = 20.dp), color = colors.text.copy(alpha = 0.15f))
        BlockKind.QUOTE -> Surface(color = colors.accent.copy(alpha = 0.08f), modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) { Text(text, Modifier.padding(horizontal = 14.dp, vertical = 10.dp), style = settings.bodyStyle()) }
        BlockKind.PARAGRAPH -> Text(text, Modifier.fillMaxWidth().padding(bottom = 10.dp), style = settings.bodyStyle())
    }
}

@Composable
private fun SampledImage(file: File, alt: String, modifier: Modifier, background: androidx.compose.ui.graphics.Color, onClick: (() -> Unit)? = null) {
    val context = LocalContext.current
    val (width, height) = readerImageDecodeSize()
    val click = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
    if (!file.isFile) {
        Box(modifier.fillMaxWidth().height(80.dp).background(background), contentAlignment = Alignment.Center) { Text("⚠ 图片文件不存在：$alt", Modifier.padding(20.dp), fontSize = 12.sp) }
        return
    }
    Box(modifier.heightIn(min = 80.dp).then(click).background(background), contentAlignment = Alignment.Center) {
        // AsyncImage owns the decoded bitmap and releases it when the lazy item is
        // disposed. Do not copy its drawable into an unowned, never-recycled Bitmap.
        SubcomposeAsyncImage(
            model = ImageRequest.Builder(context).data(file).size(width, height).build(),
            contentDescription = alt,
            contentScale = ContentScale.FillWidth,
            modifier = Modifier.fillMaxWidth(),
            loading = { Box(Modifier.fillMaxWidth().height(80.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp) } },
            error = { Box(Modifier.fillMaxWidth().height(80.dp), contentAlignment = Alignment.Center) { Text("⚠ 图片加载失败 / 格式不支持", Modifier.padding(20.dp), fontSize = 12.sp) } }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Catalog(book: Book, current: Int, colors: ReaderColors, onSelect: (Int) -> Unit) {
    var query by remember { mutableStateOf("") }
    val filtered = book.chapters.filter { it.title.contains(query, true) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
        Text("章节目录 · ${book.chapters.size} 章", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        OutlinedTextField(value = query, onValueChange = { query = it }, Modifier.fillMaxWidth().padding(vertical = 12.dp), placeholder = { Text("搜索章节") }, leadingIcon = { Icon(Icons.Default.Search, null) }, singleLine = true)
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 520.dp)) {
            itemsIndexed(filtered, key = { _, c -> c.index }) { _, chapter ->
                Surface(color = if (chapter.index == current) colors.surface else androidx.compose.ui.graphics.Color.Transparent, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth().clickable { onSelect(chapter.index) }) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (chapter.index == current) "✓" else "${chapter.index + 1}", Modifier.width(40.dp), fontSize = 12.sp, color = if (chapter.index == current) colors.accent else colors.secondary)
                        Text(chapter.title, maxLines = 2, overflow = TextOverflow.Ellipsis, color = if (chapter.index == current) colors.accent else colors.text)
                    }
                }
            }
            if (filtered.isEmpty()) item { Text("没有匹配的章节", Modifier.padding(24.dp), color = colors.secondary) }
        }
    }
}
