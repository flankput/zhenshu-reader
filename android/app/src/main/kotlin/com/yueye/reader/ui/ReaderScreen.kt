package com.yueye.reader.ui

import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import androidx.compose.foundation.Image
import androidx.compose.ui.window.Dialog
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(bookId: String, repo: BookRepository, settings: ReaderSettings, onBack: () -> Unit, onDeleted: () -> Unit) {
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
    val scope = rememberCoroutineScope()
    var chapterIndex by remember(bookId) { mutableIntStateOf(loaded.chapterIndex) }
    var restored by remember(bookId) { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val latestChapterIndex by rememberUpdatedState(chapterIndex)
    val latestChapterBlocks by rememberUpdatedState(loaded.blocks.filter { it.chapter == chapterIndex })
    val colors = colorsFor(settings.theme)
    var showTools by remember { mutableStateOf(false) }
    var showCatalog by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var fullImage by remember { mutableStateOf<Pair<File, String>?>(null) }
    val saveMutex = remember { Mutex() }
    var pendingSave by remember { mutableStateOf<Job?>(null) }
    val chapter = loaded.chapters[chapterIndex]
    val chapterBlocks = latestChapterBlocks
    val headerCount = if (loaded.missingImages.isNotEmpty()) 3 else 2

    suspend fun saveNow() {
        if (!restored) return
        // Capture an immutable snapshot before any suspension. Waiting for the mutex or IO
        // must never pair a newer chapter index with an older chapter's blocks/offset.
        val currentIndex = chapterIndex
        val currentBlocks = loaded.blocks.filter { it.chapter == currentIndex }
        val first = listState.firstVisibleItemIndex
        val offset = listState.firstVisibleItemScrollOffset
        saveMutex.withLock {
            val localBlock = (first - headerCount).coerceIn(0, currentBlocks.lastIndex.coerceAtLeast(0))
            val relative = ((first - headerCount.toFloat()) / currentBlocks.size.coerceAtLeast(1)).coerceIn(0f, 1f)
            val anchor = if (currentBlocks.isNotEmpty()) runCatching { repo.text(loaded, currentBlocks[localBlock]) }.getOrDefault("").take(120) else ""
            repo.saveProgress(bookId, currentIndex, ((currentIndex + relative) / loaded.chapters.size).coerceIn(0f, 1f), anchor, localBlock, offset)
            loadState = Pair(false, repo.book(bookId))
        }
    }
    suspend fun goTo(index: Int) {
        if (index == chapterIndex) return
        pendingSave?.cancel()
        saveNow()
        chapterIndex = index.coerceIn(0, loaded.chapters.lastIndex)
        listState.scrollToItem(headerCount)
        showCatalog = false
    }
    LaunchedEffect(bookId) {
        val restoredChapter = loaded.chapters[loaded.chapterIndex]
        val restoredBlocks = loaded.blocks.filter { it.chapter == loaded.chapterIndex }
        // Persisted scroll is chapter-local, independent of heading/missing-image items.
        var targetBlock = loaded.scroll.coerceIn(0, restoredBlocks.size)
        val savedAnchor = loaded.anchor.trim()
        if (savedAnchor.isNotBlank()) {
            val currentText = restoredBlocks.getOrNull(targetBlock)?.let { runCatching { repo.text(loaded, it).trim() }.getOrDefault("") }.orEmpty()
            if (!currentText.startsWith(savedAnchor)) {
                restoredBlocks.withIndex().firstOrNull { (_, block) ->
                    runCatching { repo.text(loaded, block).trim().startsWith(savedAnchor) }.getOrDefault(false)
                }?.let { targetBlock = it.index }
            }
        }
        listState.scrollToItem(headerCount + targetBlock, loaded.offset.coerceAtLeast(0))
        restored = true
    }
    DisposableEffect(settings.keepAwake, context) {
        val window = (context as? android.app.Activity)?.window
        if (settings.keepAwake) window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
    LaunchedEffect(listState, bookId, chapterIndex) {
        snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }.distinctUntilChanged().collect {
            pendingSave?.cancel()
            pendingSave = scope.launch { delay(500); saveNow() }
        }
    }
    DisposableEffect(bookId) {
        onDispose {
            // The repository coroutine scope remains alive when navigating back to the library.
            val persistScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)
            persistScope.launch { runCatching { saveNow() } }
        }
    }
    BackHandler(showCatalog || showSettings) { showCatalog = false; showSettings = false }
    BackHandler(!showCatalog && !showSettings) { scope.launch { saveNow(); onBack() } }

    Box(Modifier.fillMaxSize().background(colors.background)) {
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures(onTap = { showTools = !showTools }) }, contentPadding = PaddingValues(horizontal = 24.dp, vertical = 32.dp)) {
            item {
                Text(chapter.title, Modifier.fillMaxWidth().padding(bottom = 28.dp, top = 16.dp), style = settings.bodyStyle().copy(fontSize = (settings.fontSize + 4).sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Serif))
            }
            if (loaded.missingImages.isNotEmpty()) item { Text("⚠ 本书缺少 ${loaded.missingImages.size} 张图片，已保留缺图占位", color = MaterialTheme.colorScheme.error, fontSize = 12.sp, modifier = Modifier.padding(bottom = 16.dp)) }
            itemsIndexed(chapterBlocks, key = { _, block -> block.index }) { _, block ->
                ReaderBlock(block, loaded, settings, onImage = { path, alt -> fullImage = File(loaded.dir, path) to alt })
            }
            item { Spacer(Modifier.height(28.dp)); HorizontalDivider(color = colors.text.copy(alpha = 0.1f)); Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(enabled = chapterIndex > 0, onClick = { scope.launch { goTo(chapterIndex - 1) } }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, null); Text("上一章") }
                TextButton(enabled = chapterIndex < loaded.chapters.lastIndex, onClick = { scope.launch { goTo(chapterIndex + 1) } }) { Text("下一章"); Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null) }
            }; Text("${chapterIndex + 1} / ${loaded.chapters.size} · 全书 ${((loaded.percent) * 100).toInt()}%", Modifier.fillMaxWidth().padding(bottom = 16.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center, fontSize = 12.sp, color = colors.secondary) }
        }
        if (showTools) Surface(color = colors.background.copy(alpha = 0.97f), shadowElevation = 4.dp) {
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { scope.launch { saveNow(); onBack() } }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回书库") }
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
            ModalBottomSheet(onDismissRequest = { showSettings = false }, containerColor = colors.background) {
                Column(Modifier.padding(24.dp)) {
                    Text("阅读设置", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Row(Modifier.padding(top = 20.dp), verticalAlignment = Alignment.CenterVertically) { Text("字号", Modifier.weight(1f)); IconButton(onClick = { settings.font(-1) }, enabled = settings.fontSize > 14) { Icon(Icons.Default.Remove, "减小字号") }; Text("${settings.fontSize}sp", Modifier.width(56.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center); IconButton(onClick = { settings.font(1) }, enabled = settings.fontSize < 30) { Icon(Icons.Default.Add, "增大字号") } }
                    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) { Text("行距", Modifier.weight(1f)); IconButton(onClick = { settings.spacing(-0.1f) }, enabled = settings.lineSpacing > 1.3f) { Icon(Icons.Default.Remove, "减小行距") }; Text("%.1f".format(settings.lineSpacing), Modifier.width(56.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center); IconButton(onClick = { settings.spacing(0.1f) }, enabled = settings.lineSpacing < 2.5f) { Icon(Icons.Default.Add, "增大行距") }
                    Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { ThemeMode.entries.forEach { FilterChip(selected = settings.theme == it, onClick = { settings.updateTheme(it) }, label = { Text(when (it) { ThemeMode.DAY -> "日间"; ThemeMode.EYE -> "护眼"; ThemeMode.NIGHT -> "夜间" }) }) } }
                    Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) { Text("屏幕常亮", Modifier.weight(1f)); Switch(settings.keepAwake, settings::setAwake) }
                }
            }
        }
    }
    }
    fullImage?.let { (file, alt) -> Dialog(onDismissRequest = { fullImage = null }) { SampledImage(file, alt, Modifier.fillMaxWidth().heightIn(max = 600.dp), colors.background) } }
}

@Composable
private fun ReaderBlock(block: Block, book: Book, settings: ReaderSettings, onImage: (String, String) -> Unit) {
    var text by remember(block.index) { mutableStateOf("") }
    LaunchedEffect(book.source().path, block.index) {
        text = withContext(Dispatchers.IO) { com.yueye.reader.core.BookParser.readBlock(book.source(), block) }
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
    var image by remember(file.path) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(file.path) {
        image = withContext(Dispatchers.IO) {
            runCatching {
                // Coil applies SVG decoding and downsampling without loading a huge bitmap.
                val request = ImageRequest.Builder(context).data(file).size(1200, 1800).build()
                context.imageLoader.execute(request).drawable?.toBitmap()?.asImageBitmap()
            }.getOrNull()
        }
    }
    val click = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
    Box(modifier.heightIn(min = 80.dp).then(click).background(background), contentAlignment = Alignment.Center) {
        val bmp = image
        if (bmp != null) Image(bmp, alt, Modifier.fillMaxWidth(), contentScale = ContentScale.FillWidth)
        else Text("⚠ 图片加载失败 / 格式不支持", Modifier.padding(20.dp), fontSize = 12.sp)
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
