package com.yueye.reader.ui

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.yueye.reader.core.Block
import com.yueye.reader.core.BlockKind
import com.yueye.reader.core.Chapter
import com.yueye.reader.data.Book
import com.yueye.reader.data.BookAnnotations
import com.yueye.reader.data.HighlightEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

data class BookIllustration(
    val globalIndex: Int,
    val chapterIndex: Int,
    val chapterTitle: String,
    val localBlockIndex: Int,
    val imagePath: String,
    val alt: String
)

fun buildChapterImageCounts(chapters: List<Chapter>, blocks: List<Block>): Map<Int, Int> {
    if (chapters.isEmpty() || blocks.isEmpty()) return emptyMap()
    val counts = LinkedHashMap<Int, Int>()
    for (block in blocks) {
        if (block.kind == BlockKind.IMAGE && !block.imagePath.isNullOrBlank() && block.chapter in chapters.indices) {
            counts[block.chapter] = (counts[block.chapter] ?: 0) + 1
        }
    }
    return counts
}

fun buildBookIllustrations(chapters: List<Chapter>, blocks: List<Block>): List<BookIllustration> {
    if (chapters.isEmpty() || blocks.isEmpty()) return emptyList()
    val localCounter = IntArray(chapters.size)
    val result = mutableListOf<BookIllustration>()
    for (block in blocks) {
        val ch = block.chapter
        if (ch !in chapters.indices) continue
        val localIdx = localCounter[ch]
        localCounter[ch] = localIdx + 1
        val path = block.imagePath
        if (block.kind == BlockKind.IMAGE && !path.isNullOrBlank()) {
            result += BookIllustration(
                globalIndex = result.size,
                chapterIndex = ch,
                chapterTitle = chapters[ch].title,
                localBlockIndex = localIdx,
                imagePath = path,
                alt = block.imageAlt?.takeIf { it.isNotBlank() } ?: "插图 ${result.size + 1}"
            )
        }
    }
    return result
}

fun filterAndOrderCatalog(
    chapters: List<Chapter>,
    imageCounts: Map<Int, Int>,
    query: String,
    onlyWithImages: Boolean,
    reversed: Boolean
): List<Chapter> {
    val trimmed = query.trim()
    val filtered = chapters.filter { ch ->
        val matchesQuery = trimmed.isEmpty() || ch.title.contains(trimmed, ignoreCase = true)
        val matchesImg = !onlyWithImages || (imageCounts[ch.index] ?: 0) > 0
        matchesQuery && matchesImg
    }
    return if (reversed) filtered.asReversed() else filtered
}

@Composable
fun ReaderCatalogGalleryDrawerContent(
    book: Book,
    currentChapterIndex: Int,
    illustrations: List<BookIllustration>,
    chapterImageCounts: Map<Int, Int>,
    colors: ReaderColors,
    isOpen: Boolean,
    isDark: Boolean = false,
    annotations: BookAnnotations = BookAnnotations(),
    safeTopPadding: Dp = 0.dp,
    safeBottomPadding: Dp = 0.dp,
    safeStartPadding: Dp = 0.dp,
    onClose: () -> Unit,
    onSelectChapter: (Int) -> Unit,
    onOpenIllustration: (Int) -> Unit,
    onJumpToLocation: (chapterIndex: Int, localBlockIndex: Int) -> Unit = { ch, _ -> onSelectChapter(ch) },
    onRemoveBookmark: (String) -> Unit = {},
    onEditHighlight: (HighlightEntry) -> Unit = {},
    onRemoveHighlight: (String) -> Unit = {},
    onExportMarkdown: () -> Unit = {},
    onCopyMarkdown: () -> Unit = {},
    failedChapters: Map<Int, String> = emptyMap(),
    onEditChapters: (() -> Unit)? = null
) {
    val catalog = rememberSavedReaderBook(book).online
    var activeTab by remember(book.id) { mutableIntStateOf(0) }
    var query by remember(book.id) { mutableStateOf("") }
    var onlyWithImages by remember(book.id) { mutableStateOf(false) }
    var reversed by remember(book.id) { mutableStateOf(false) }

    val filteredChapters = remember(book.chapters, chapterImageCounts, query, onlyWithImages, reversed) {
        filterAndOrderCatalog(book.chapters, chapterImageCounts, query, onlyWithImages, reversed)
    }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    LaunchedEffect(isOpen, activeTab, currentChapterIndex, filteredChapters) {
        if (isOpen && activeTab == 0 && filteredChapters.isNotEmpty()) {
            val targetPos = filteredChapters.indexOfFirst { it.index == currentChapterIndex }
            listState.scrollToItem(targetPos.coerceAtLeast(0))
        }
    }

    val groupedIllustrations = remember(illustrations) {
        illustrations.groupBy { it.chapterIndex }
    }
    val btnStyle = LocalAppearanceStyle.current.buttonStyle
    val dateFmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .fillMaxWidth()
            .background(colors.background)
            .padding(top = safeTopPadding, bottom = safeBottomPadding, start = safeStartPadding)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = book.title,
                color = colors.text,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onClose) {
                AppIcon(AppIconToken.CLOSE, contentDescription = "关闭目录抽屉", tint = colors.text)
            }
        }

        val drawerTabs = listOf("目录", "书签", "笔记", "插图")
        TabRow(
            selectedTabIndex = activeTab,
            containerColor = colors.background,
            contentColor = colors.accent,
            divider = { HorizontalDivider(thickness = 1.dp, color = colors.line) }
        ) {
            drawerTabs.forEachIndexed { idx, label ->
                Tab(
                    selected = activeTab == idx,
                    onClick = { activeTab = idx },
                    modifier = Modifier.heightIn(min = 42.dp)
                ) {
                    Text(
                        text = label,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        fontSize = 12.sp,
                        fontWeight = if (activeTab == idx) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (activeTab == idx) colors.accent else colors.secondary,
                        modifier = Modifier.padding(horizontal = 2.dp, vertical = 10.dp)
                    )
                }
            }
        }

        when (activeTab) {
            0 -> {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    placeholder = { Text("搜索章节（共 ${book.chapters.size} 章）", fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingIcon = { AppIcon(AppIconToken.SEARCH, contentDescription = null, size = 20.dp) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) {
                                AppIcon(AppIconToken.CLOSE, contentDescription = "清除搜索", size = 18.dp)
                            }
                        }
                    },
                    shape = inputShape(btnStyle),
                    singleLine = true
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = reversed,
                        onClick = { reversed = !reversed },
                        shape = chipShape(btnStyle),
                        label = { Text(if (reversed) "倒序" else "正序", fontSize = 11.sp, maxLines = 1, softWrap = false) },
                        leadingIcon = { AppIcon(AppIconToken.SWAP_VERT, contentDescription = null, size = 14.dp) }
                    )
                    FilterChip(
                        selected = onlyWithImages,
                        onClick = { onlyWithImages = !onlyWithImages },
                        shape = chipShape(btnStyle),
                        label = { Text("仅看含图", fontSize = 11.sp, maxLines = 1, softWrap = false) },
                        leadingIcon = { AppIcon(AppIconToken.IMAGE, contentDescription = null, size = 14.dp) }
                    )
                    if (onEditChapters != null) {
                        FilterChip(
                            selected = false,
                            onClick = onEditChapters,
                            shape = chipShape(btnStyle),
                            label = { Text("编辑", fontSize = 11.sp, maxLines = 1, softWrap = false) },
                            leadingIcon = { AppIcon(AppIconToken.EDIT, contentDescription = "排序与编辑目录", size = 14.dp, tint = colors.accent) }
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton(
                        onClick = {
                            val pos = filteredChapters.indexOfFirst { it.index == currentChapterIndex }
                            if (pos >= 0) {
                                scope.launch { listState.animateScrollToItem(pos) }
                            }
                        }
                    ) {
                        AppIcon(AppIconToken.LOCATE, contentDescription = "定位当前章节", tint = colors.accent)
                    }
                }

                HorizontalDivider(thickness = 1.dp, color = colors.line)

                if (filteredChapters.isEmpty()) {
                    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("没有匹配的章节", color = colors.secondary, fontSize = 13.sp)
                            if (query.isNotEmpty() || onlyWithImages) {
                                TextButton(onClick = { query = ""; onlyWithImages = false }) {
                                    Text("重置筛选")
                                }
                            }
                        }
                    }
                } else {
                    Row(Modifier.fillMaxSize()) {
                        val scrollable by remember { derivedStateOf { listState.canScrollForward || listState.canScrollBackward } }
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            items(filteredChapters, key = { it.index }) { ch ->
                                val isCurrent = ch.index == currentChapterIndex
                                val imgCount = chapterImageCounts[ch.index] ?: 0
                                Surface(
                                    color = if (isCurrent) colors.surface else Color.Transparent,
                                    border = if (isCurrent) BorderStroke(1.dp, colors.line) else null,
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onSelectChapter(ch.index) }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = if (isCurrent) "✓" else "${ch.index + 1}",
                                            modifier = Modifier.width(32.dp),
                                            fontSize = 12.sp,
                                            color = if (isCurrent) colors.accent else colors.secondary
                                        )
                                        Text(
                                            text = ch.title,
                                            modifier = Modifier.weight(1f),
                                            fontSize = 14.sp,
                                            fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            color = if (isCurrent) colors.accent else colors.text
                                        )
                                        if (catalog != null) {
                                            val status = if (ch.index in failedChapters && !catalog.isSaved(ch.index)) {
                                                "加载失败"
                                            } else catalog.status(ch.index)
                                            Text(
                                                status, modifier = Modifier.padding(start = 6.dp), fontSize = 11.sp,
                                                color = if (status == "已离线") colors.accent else colors.secondary
                                            )
                                        }
                                        if (imgCount > 0) {
                                            Surface(
                                                shape = RoundedCornerShape(10.dp),
                                                color = colors.accent.copy(alpha = 0.14f),
                                                modifier = Modifier.padding(start = 6.dp)
                                            ) {
                                                Text(
                                                    text = "${imgCount}图",
                                                    fontSize = 10.sp,
                                                    color = colors.accent,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        if (scrollable) CatalogRail(filteredChapters, listState, colors)
                    }
                }
            }
            1 -> {
                if (annotations.bookmarks.isEmpty()) {
                    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            AppIcon(AppIconToken.BOOKMARK, contentDescription = null, tint = colors.secondary, size = 36.dp)
                            Text("暂无书签", color = colors.secondary, fontSize = 14.sp)
                            Text("点击阅读顶栏书签图标即可收藏当前位置", color = colors.secondary.copy(alpha = 0.75f), fontSize = 12.sp)
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(annotations.bookmarks, key = { it.id }) { bm ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = colors.surface,
                                border = BorderStroke(1.dp, colors.line),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onJumpToLocation(bm.chapterIndex, bm.localBlockIndex) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            text = bm.chapterTitle.ifBlank { "第 ${bm.chapterIndex + 1} 章" },
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.text,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (bm.excerpt.isNotBlank()) {
                                            Text(
                                                text = bm.excerpt,
                                                fontSize = 12.sp,
                                                color = colors.secondary,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        if (bm.createdAt > 0L) {
                                            Text(
                                                text = dateFmt.format(Date(bm.createdAt)),
                                                fontSize = 10.5.sp,
                                                color = colors.secondary.copy(alpha = 0.7f)
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = { onRemoveBookmark(bm.id) },
                                        modifier = Modifier.size(34.dp)
                                    ) {
                                        AppIcon(AppIconToken.DELETE, contentDescription = "删除书签", size = 16.dp, tint = colors.secondary, forceNeutral = true)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            2 -> {
                if (annotations.highlights.isEmpty()) {
                    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            AppIcon(AppIconToken.EDIT_NOTE, contentDescription = null, tint = colors.secondary, size = 36.dp)
                            Text("暂无划线与批注", color = colors.secondary, fontSize = 14.sp)
                            Text("长按正文段落即可划线着底色或添加批注", color = colors.secondary.copy(alpha = 0.75f), fontSize = 12.sp)
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = onExportMarkdown,
                            shape = buttonShape(btnStyle),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f).heightIn(min = 38.dp)
                        ) {
                            AppIcon(AppIconToken.SHARE, contentDescription = null, size = 15.dp, tint = colors.accent)
                            Spacer(Modifier.width(5.dp))
                            Text("导出 Markdown", fontSize = 12.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            onClick = onCopyMarkdown,
                            shape = buttonShape(btnStyle),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.heightIn(min = 38.dp)
                        ) {
                            AppIcon(AppIconToken.COPY, contentDescription = null, size = 15.dp, tint = colors.secondary, forceNeutral = true)
                            Spacer(Modifier.width(4.dp))
                            Text("复制", fontSize = 12.sp, maxLines = 1, softWrap = false)
                        }
                    }
                    HorizontalDivider(thickness = 1.dp, color = colors.line)
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(annotations.highlights, key = { it.id }) { hl ->
                            val barColor = Color(hl.color.accentBarArgb)
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = colors.surface,
                                border = BorderStroke(1.dp, colors.line),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onJumpToLocation(hl.chapterIndex, hl.localBlockIndex) }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(IntrinsicSize.Min)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .width(4.dp)
                                            .fillMaxHeight()
                                            .background(barColor)
                                    )
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(start = 10.dp, top = 10.dp, bottom = 8.dp, end = 8.dp),
                                        verticalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = hl.chapterTitle.ifBlank { "第 ${hl.chapterIndex + 1} 章" },
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = colors.secondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            IconButton(
                                                onClick = { onEditHighlight(hl) },
                                                modifier = Modifier.size(28.dp)
                                            ) {
                                                AppIcon(AppIconToken.EDIT_NOTE, contentDescription = "编辑批注", size = 15.dp, tint = colors.secondary, forceNeutral = true)
                                            }
                                            IconButton(
                                                onClick = { onRemoveHighlight(hl.id) },
                                                modifier = Modifier.size(28.dp)
                                            ) {
                                                AppIcon(AppIconToken.DELETE, contentDescription = "删除划线", size = 15.dp, tint = colors.secondary, forceNeutral = true)
                                            }
                                        }
                                        Text(
                                            text = hl.excerpt,
                                            fontSize = 13.sp,
                                            lineHeight = 19.sp,
                                            color = colors.text,
                                            maxLines = 4,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (hl.note.isNotBlank()) {
                                            Surface(
                                                shape = RoundedCornerShape(6.dp),
                                                color = if (isDark) Color(hl.color.darkBgArgb) else Color(hl.color.lightBgArgb),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Text(
                                                    text = hl.note,
                                                    fontSize = 12.sp,
                                                    lineHeight = 17.sp,
                                                    color = colors.text,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            else -> {
                if (illustrations.isEmpty()) {
                    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            AppIcon(AppIconToken.IMAGE, contentDescription = null, tint = colors.secondary, size = 40.dp)
                            Spacer(Modifier.height(10.dp))
                            Text("本书暂未包含插图", color = colors.secondary, fontSize = 14.sp)
                        }
                    }
                } else {
                    val context = LocalContext.current
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        groupedIllustrations.forEach { (chIdx, chIlls) ->
                            val chTitle = chIlls.firstOrNull()?.chapterTitle ?: "第 ${chIdx + 1} 章"
                            item(key = "header-$chIdx", span = { GridItemSpan(3) }) {
                                Text(
                                    text = "$chTitle（${chIlls.size}）",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.secondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
                                )
                            }
                            items(chIlls, key = { "ill-${it.globalIndex}" }) { ill ->
                                val file = File(book.dir, ill.imagePath)
                                Box(
                                    modifier = Modifier
                                        .aspectRatio(0.75f)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(colors.surface)
                                        .border(1.dp, colors.line, RoundedCornerShape(6.dp))
                                        .clickable { onOpenIllustration(ill.globalIndex) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    SubcomposeAsyncImage(
                                        model = ImageRequest.Builder(context)
                                            .data(file)
                                            .size(300, 300)
                                            .build(),
                                        contentDescription = ill.alt,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                        error = {
                                            Text("缺图", fontSize = 11.sp, color = colors.secondary)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun GalleryImageLightbox(
    book: Book,
    illustrations: List<BookIllustration>,
    initialIndex: Int,
    onDismiss: () -> Unit,
    onJumpToChapter: (chapterIndex: Int, localBlockIndex: Int) -> Unit
) {
    if (illustrations.isEmpty()) {
        onDismiss()
        return
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val safeInitial = initialIndex.coerceIn(0, illustrations.lastIndex)
    val pagerState = rememberPagerState(initialPage = safeInitial) { illustrations.size }
    val scaleMap = remember(illustrations) { mutableStateMapOf<Int, Float>() }
    val activeScale = scaleMap[pagerState.currentPage] ?: 1f
    var showChrome by remember { mutableStateOf(true) }
    var saveMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(saveMessage) {
        if (saveMessage != null) {
            delay(2500)
            saveMessage = null
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.96f))
        ) {
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = activeScale <= 1.05f,
                modifier = Modifier.fillMaxSize()
            ) { pageIdx ->
                val ill = illustrations[pageIdx]
                val file = File(book.dir, ill.imagePath)
                var scale by remember(pageIdx) { mutableFloatStateOf(1f) }
                var offset by remember(pageIdx) { mutableStateOf(Offset.Zero) }

                LaunchedEffect(scale) {
                    scaleMap[pageIdx] = scale
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(pageIdx) {
                            detectTapGestures(
                                onTap = { showChrome = !showChrome },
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
                        .pointerInput(pageIdx) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                do {
                                    val event = awaitPointerEvent()
                                    val zoom = event.calculateZoom()
                                    val pan = event.calculatePan()
                                    val isZooming = abs(zoom - 1f) > 0.01f
                                    if (isZooming || scale > 1.05f) {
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
                                        event.changes.forEach { if (it.pressed) it.consume() }
                                    }
                                } while (event.changes.any { it.pressed })
                            }
                        }
                ) {
                    SubcomposeAsyncImage(
                        model = ImageRequest.Builder(context).data(file).build(),
                        contentDescription = ill.alt,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(12.dp)
                            .graphicsLayer(
                                scaleX = scale,
                                scaleY = scale,
                                translationX = offset.x,
                                translationY = offset.y
                            ),
                        loading = {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(color = Color.White)
                            }
                        },
                        error = {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text("⚠ 图片加载失败", color = Color.White)
                            }
                        }
                    )
                }
            }

            val currentIll = illustrations[pagerState.currentPage.coerceIn(0, illustrations.lastIndex)]
            if (showChrome) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .background(Color.Black.copy(alpha = 0.58f))
                        .statusBarsPadding()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "第 ${pagerState.currentPage + 1}/${illustrations.size} 张 · ${currentIll.chapterTitle}",
                        color = Color.White,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onDismiss) {
                        AppIcon(AppIconToken.CLOSE, contentDescription = "关闭大图", tint = Color.White, forceNeutral = true)
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(Color.Black.copy(alpha = 0.62f))
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = {
                            onDismiss()
                            onJumpToChapter(currentIll.chapterIndex, currentIll.localBlockIndex)
                        },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("跳至此章")
                    }
                    Button(
                        onClick = {
                            scope.launch {
                                val result = saveImageToGallery(context, File(book.dir, currentIll.imagePath))
                                saveMessage = result.fold(
                                    onSuccess = { "已保存到相册 Pictures/Zhenshu" },
                                    onFailure = { "保存失败：${it.message ?: "未知错误"}" }
                                )
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        AppIcon(AppIconToken.DOWNLOAD, contentDescription = null, size = 16.dp, forceNeutral = true)
                        Spacer(Modifier.width(6.dp))
                        Text("保存到相册")
                    }
                }
            }

            saveMessage?.let { msg ->
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = Color.White.copy(alpha = 0.92f),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(top = 64.dp)
                ) {
                    Text(
                        text = msg,
                        color = Color.Black,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }
            }
        }
    }
}

private suspend fun saveImageToGallery(context: Context, sourceFile: File): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
        require(sourceFile.isFile) { "源文件不存在" }
        val ext = sourceFile.extension.lowercase().ifBlank { "jpg" }
        val mime = when (ext) {
            "png" -> "image/png"
            "webp" -> "image/webp"
            else -> "image/jpeg"
        }
        val displayName = "zhenshu_${System.currentTimeMillis()}.$ext"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Images.Media.MIME_TYPE, mime)
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Zhenshu")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("无法创建相册条目")
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    sourceFile.inputStream().use { input -> input.copyTo(out) }
                } ?: error("无法写入相册")
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            } catch (err: Throwable) {
                resolver.delete(uri, null, null)
                throw err
            }
        } else {
            val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES), "Zhenshu")
            dir.mkdirs()
            sourceFile.copyTo(File(dir, displayName), overwrite = true)
        }
        Unit
    }
}
