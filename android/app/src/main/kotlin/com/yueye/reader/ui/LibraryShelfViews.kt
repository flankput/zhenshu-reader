package com.yueye.reader.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.rememberAsyncImagePainter
import coil.request.ImageRequest
import com.yueye.reader.data.Book
import com.yueye.reader.data.BookShelf
import com.yueye.reader.data.BookStatusFilter
import com.yueye.reader.data.sortAndFilterShelfBooks
import java.io.File
/**
 * 1.3.0 三页懒创建 + 保活容器：
 * 仅在首次访问 Tab 时初始化组合树，之后保活保留各自滚动状态；
 * 非活跃页不执行 measure/place，跳过绘制、不拦截触摸、移出辅助功能与 UIAutomator 树，切 Tab 瞬切无卡顿。
 */
@Composable
internal fun KeepAliveTabHost(
    activeTab: Int,
    visitedTabs: Set<Int>,
    modifier: Modifier = Modifier,
    content: @Composable (Int) -> Unit
) {
    val tabsOrder = remember(visitedTabs) { visitedTabs.sorted() }
    Layout(
        modifier = modifier,
        content = {
            for (tabIndex in tabsOrder) {
                key(tabIndex) {
                    Box(Modifier.fillMaxSize()) {
                        content(tabIndex)
                    }
                }
            }
        }
    ) { measurables, constraints ->
        val activeIdxInOrder = tabsOrder.indexOf(activeTab)
        val activePlaceable = if (activeIdxInOrder in measurables.indices) {
            measurables[activeIdxInOrder].measure(constraints)
        } else {
            null
        }
        layout(constraints.maxWidth, constraints.maxHeight) {
            activePlaceable?.placeRelative(0, 0)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ShelfTabContent(
    books: List<Book>,
    onFind: (String) -> Unit, onFollow: () -> Unit,
    shelves: List<BookShelf>,
    selectedShelfId: String?,
    statusFilter: BookStatusFilter,
    showStatusFilters: Boolean,
    batchMode: Boolean,
    selectedBatchIds: Set<String>,
    settings: ReaderSettings,
    colors: ReaderColors,
    btnStyle: ButtonStyle,
    isShelfActive: Boolean,
    playColdEntrance: Boolean,
    coldEntranceRevealed: Boolean,
    recentlyImportedBookId: String?,
    onClearRecentlyImported: () -> Unit,
    onOpen: (String, String) -> Unit,
    onSelectBook: (Book) -> Unit,
    onGoImport: () -> Unit,
    onSelectShelf: (String?) -> Unit,
    onSelectStatusFilter: (BookStatusFilter) -> Unit,
    onToggleStatusFiltersBar: () -> Unit,
    onCreateShelfClick: () -> Unit,
    onEditShelf: (BookShelf) -> Unit,
    onEnterBatchMode: () -> Unit,
    onExitBatchMode: () -> Unit,
    onToggleBatchSelect: (String) -> Unit,
    onSelectAllBatch: (List<String>) -> Unit,
    onBatchEditCover: () -> Unit = {}
) {
    var query by remember { mutableStateOf("") }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var recentFirst by remember { mutableStateOf(true) }
    var sortExpanded by remember { mutableStateOf(false) }

    val filtered = remember(books, query, selectedShelfId, statusFilter, recentFirst) {
        sortAndFilterShelfBooks(
            books = books,
            query = query,
            selectedShelfId = selectedShelfId,
            statusFilter = statusFilter,
            recentFirst = recentFirst
        )
    }
    val recent = remember(books) { books.filter { it.lastReadAt > 0 }.maxByOrNull { it.lastReadAt } }
    val showFilterCapsules = books.any { it.online != null } || shelves.isNotEmpty() || showStatusFilters || selectedShelfId != null || statusFilter != BookStatusFilter.ALL
    val gridState = rememberLazyGridState()
    val listState = rememberLazyListState()
    val isListMode = settings.libraryViewMode == "list"
    val animationsEnabled = rememberAnimationsEnabled()
    val navBarBottom = WindowInsets.navigationBarsIgnoringVisibility.asPaddingValues().calculateBottomPadding()
    val hasContinue = recent != null && query.isBlank() && selectedShelfId == null && statusFilter == BookStatusFilter.ALL && !batchMode
    val continueBook = if (hasContinue) recent else null

    // 1.6.3 单时钟冷启交错入场：所有槽位共享单一时钟，仅在 graphicsLayer 绘制阶段读取，
    // 永不通过布尔切换改变组合树结构，彻底消灭冷启 +916ms 的 37.7ms 重建尖峰。
    val entranceTotalMs = MotionTokens.LAUNCH_ENTRANCE_TOTAL_MS.toFloat()
    val entranceElapsedMs = remember {
        Animatable(if (playColdEntrance && animationsEnabled && !coldEntranceRevealed) 0f else entranceTotalMs)
    }
    val entranceElapsedProvider: () -> Float = remember(entranceElapsedMs) { { entranceElapsedMs.value } }
    val initialListMode = remember { isListMode }
    LaunchedEffect(isListMode) {
        if (isListMode != initialListMode && entranceElapsedMs.value < entranceTotalMs) {
            entranceElapsedMs.snapTo(entranceTotalMs)
        }
    }
    LaunchedEffect(coldEntranceRevealed, animationsEnabled) {
        if (!animationsEnabled) {
            if (entranceElapsedMs.value < entranceTotalMs) {
                entranceElapsedMs.snapTo(entranceTotalMs)
            }
            return@LaunchedEffect
        }
        if (coldEntranceRevealed && entranceElapsedMs.value < entranceTotalMs) {
            entranceElapsedMs.animateTo(
                targetValue = entranceTotalMs,
                animationSpec = tween(
                    durationMillis = MotionTokens.LAUNCH_ENTRANCE_TOTAL_MS,
                    easing = LinearEasing
                )
            )
        }
    }

    // 新书入架切回书架时自动平滑聚焦至新书槽位，确保用户清晰看到新书与落架脉冲
    LaunchedEffect(recentlyImportedBookId, isShelfActive, filtered.size, isListMode) {
        val targetId = recentlyImportedBookId ?: return@LaunchedEffect
        if (!isShelfActive) return@LaunchedEffect
        val bookIdx = filtered.indexOfFirst { it.id == targetId }
        if (bookIdx < 0) return@LaunchedEffect
        val headerOffset = 2 + (if (showFilterCapsules) 1 else 0) + (if (continueBook != null) 1 else 0)
        val lazyIdx = headerOffset + bookIdx
        if (isListMode) {
            val visible = listState.layoutInfo.visibleItemsInfo.any { it.index == lazyIdx }
            if (!visible) {
                if (animationsEnabled) listState.animateScrollToItem(lazyIdx) else listState.scrollToItem(lazyIdx)
            }
        } else {
            val visible = gridState.layoutInfo.visibleItemsInfo.any { it.index == lazyIdx }
            if (!visible) {
                if (animationsEnabled) gridState.animateScrollToItem(lazyIdx) else gridState.scrollToItem(lazyIdx)
            }
        }
    }

    val headerBlock: @Composable () -> Unit = {
        ShelfEntranceSlot(
            animateOnColdLaunch = playColdEntrance,
            elapsedMsProvider = entranceElapsedProvider,
            stepIndex = 0
        ) {
            if (batchMode) {
                val visibleIds = filtered.map { it.id }
                val allSelected = visibleIds.isNotEmpty() && visibleIds.all { it in selectedBatchIds }
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "已选 ${selectedBatchIds.size} 本",
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.text,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (selectedBatchIds.size == 1) {
                        TextButton(
                            onClick = onBatchEditCover,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text("换封面", color = colors.accent, maxLines = 1, softWrap = false)
                        }
                    }
                    TextButton(
                        onClick = { onSelectAllBatch(visibleIds) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(if (allSelected) "全不选" else "全选", maxLines = 1, softWrap = false)
                    }
                    TextButton(
                        onClick = onExitBatchMode,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text("完成", fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                    }
                }
            } else {
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        Modifier.weight(1f),
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            "我的书架",
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.text,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Text(
                            "${filtered.size} 本",
                            fontSize = 11.5.sp,
                            color = colors.secondary,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(bottom = 3.dp)
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        if (books.isNotEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = colors.surface,
                                border = BorderStroke(1.dp, colors.line),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable(onClick = onEnterBatchMode)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    AppIcon(
                                        AppIconToken.CHECKLIST,
                                        contentDescription = "批量整理",
                                        size = 13.5.dp,
                                        tint = colors.accent
                                    )
                                    Text(
                                        text = "整理",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = colors.text,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                        IconButton(
                            onClick = {
                                if (searchOpen && query.isNotEmpty()) {
                                    query = ""
                                } else {
                                    searchOpen = !searchOpen
                                }
                            },
                            modifier = Modifier.size(32.dp)
                        ) {
                            AppIcon(
                                AppIconToken.SEARCH,
                                "搜索书籍",
                                size = 19.dp,
                                tint = if (searchOpen || query.isNotEmpty()) colors.accent else colors.text,
                                active = searchOpen || query.isNotEmpty()
                            )
                        }
                        Box {
                            IconButton(
                                onClick = { sortExpanded = !sortExpanded },
                                modifier = Modifier.size(32.dp)
                            ) {
                                AppIcon(
                                    AppIconToken.SORT,
                                    "排序与整理",
                                    size = 19.dp,
                                    tint = if (sortExpanded) colors.accent else colors.text,
                                    active = sortExpanded
                                )
                            }
                            DropdownMenu(
                                expanded = sortExpanded,
                                onDismissRequest = { sortExpanded = false },
                                containerColor = colors.surface
                            ) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            "最近阅读",
                                            fontWeight = if (recentFirst) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (recentFirst) colors.accent else colors.text
                                        )
                                    },
                                    onClick = { recentFirst = true; sortExpanded = false }
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            "按书名",
                                            fontWeight = if (!recentFirst) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (!recentFirst) colors.accent else colors.text
                                        )
                                    },
                                    onClick = { recentFirst = false; sortExpanded = false }
                                )
                                HorizontalDivider(thickness = 1.dp, color = colors.line)
                                DropdownMenuItem(
                                    text = { Text("新建书单", color = colors.text) },
                                    leadingIcon = { AppIcon(AppIconToken.FOLDER_PLUS, null, size = 18.dp, tint = colors.accent) },
                                    onClick = { sortExpanded = false; onCreateShelfClick() }
                                )
                                if (shelves.isEmpty()) {
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                if (showStatusFilters) "隐藏状态筛选" else "按状态筛选",
                                                color = if (showStatusFilters) colors.accent else colors.text
                                            )
                                        },
                                        leadingIcon = {
                                            AppIcon(
                                                if (showStatusFilters) AppIconToken.CHECK else AppIconToken.SORT,
                                                null,
                                                size = 18.dp,
                                                tint = if (showStatusFilters) colors.accent else colors.secondary
                                            )
                                        },
                                        onClick = { sortExpanded = false; onToggleStatusFiltersBar() }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("批量整理", color = colors.text) },
                                    leadingIcon = { AppIcon(AppIconToken.CHECKLIST, null, size = 18.dp, tint = colors.secondary) },
                                    onClick = { sortExpanded = false; onEnterBatchMode() }
                                )
                            }
                        }
                        // 画廊 / 清单双视图切换器
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = colors.surface,
                            border = BorderStroke(1.dp, colors.line)
                        ) {
                            Row(
                                Modifier.padding(2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val gridSelected = !isListMode
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(if (gridSelected) colors.accent else Color.Transparent)
                                        .clickable { settings.updateLibraryViewMode("grid") }
                                        .padding(horizontal = 6.dp, vertical = 5.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    AppIcon(
                                        AppIconToken.GRID_VIEW,
                                        "画廊视图",
                                        size = 15.dp,
                                        tint = if (gridSelected) colors.onAccent else colors.secondary,
                                        active = gridSelected,
                                        onAccentBackground = gridSelected
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(if (isListMode) colors.accent else Color.Transparent)
                                        .clickable { settings.updateLibraryViewMode("list") }
                                        .padding(horizontal = 6.dp, vertical = 5.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    AppIcon(
                                        AppIconToken.LIST_VIEW,
                                        "清单视图",
                                        size = 15.dp,
                                        tint = if (isListMode) colors.onAccent else colors.secondary,
                                        active = isListMode,
                                        onAccentBackground = isListMode
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val capsulesBlock: @Composable (Boolean) -> Unit = { listModeSpacing ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(bottom = if (listModeSpacing) 10.dp else 0.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val isAll = selectedShelfId == null && statusFilter == BookStatusFilter.ALL
            ShelfFilterCapsule(
                label = "全部",
                selected = isAll,
                colors = colors,
                onClick = {
                    onSelectShelf(null)
                    onSelectStatusFilter(BookStatusFilter.ALL)
                }
            )
            if (books.any { it.online != null }) ShelfFilterCapsule("追更", false, colors, onFollow)
            shelves.forEach { shelf ->
                ShelfFilterCapsule(
                    label = shelf.name,
                    selected = selectedShelfId == shelf.id,
                    colors = colors,
                    onClick = { onSelectShelf(if (selectedShelfId == shelf.id) null else shelf.id) },
                    onLongClick = { onEditShelf(shelf) }
                )
            }
            ShelfFilterCapsule(
                label = "未读",
                selected = statusFilter == BookStatusFilter.UNREAD,
                colors = colors,
                onClick = {
                    onSelectStatusFilter(
                        if (statusFilter == BookStatusFilter.UNREAD) BookStatusFilter.ALL else BookStatusFilter.UNREAD
                    )
                }
            )
            ShelfFilterCapsule(
                label = "已读完",
                selected = statusFilter == BookStatusFilter.FINISHED,
                colors = colors,
                onClick = {
                    onSelectStatusFilter(
                        if (statusFilter == BookStatusFilter.FINISHED) BookStatusFilter.ALL else BookStatusFilter.FINISHED
                    )
                }
            )
            ShelfFilterCapsule(
                label = "+ 书单",
                selected = false,
                colors = colors,
                onClick = onCreateShelfClick
            )
        }
    }

    val searchBlock: @Composable () -> Unit = {
        AnimatedVisibility(
            visible = (searchOpen || query.isNotEmpty()) && !batchMode,
            enter = if (animationsEnabled) expandVertically(tween(MotionTokens.STANDARD_MS, easing = MotionTokens.PaperEase)) + fadeIn(tween(MotionTokens.MICRO_MS)) else EnterTransition.None,
            exit = if (animationsEnabled) shrinkVertically(tween(MotionTokens.MICRO_MS, easing = MotionTokens.PaperEase)) + fadeOut(tween(MotionTokens.MICRO_MS)) else ExitTransition.None
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                placeholder = { Text("搜索书名或作者", fontSize = 13.sp) },
                leadingIcon = { AppIcon(AppIconToken.SEARCH, null, size = 18.dp, tint = colors.secondary) },
                trailingIcon = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (query.isNotBlank()) TextButton(onClick = { onFind(query) }) { Text("去网站找") }
                    IconButton(onClick = { query = ""; searchOpen = false }) {
                        AppIcon(AppIconToken.CLOSE, "关闭搜索", size = 18.dp, tint = colors.secondary)
                    }
                    }
                },
                singleLine = true,
                shape = inputShape(btnStyle)
            )
        }
    }

    val emptyBlock: @Composable () -> Unit = {
        if (books.isEmpty()) {
            EmptyLibrary(onImport = onGoImport)
        } else {
            Column(
                Modifier.fillMaxWidth().padding(vertical = 44.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("当前筛选条件下暂无书籍", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = colors.text)
                TextButton(onClick = {
                    query = ""
                    onSelectShelf(null)
                    onSelectStatusFilter(BookStatusFilter.ALL)
                }) { Text("查看全部书籍") }
            }
        }
    }

    // 1.6.0 模块 4：画廊 ↔ 清单视图轻量 AnimatedContent 淡入微缩放过渡 + FLIP animateItem 重排
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val gridColumns = if (maxWidth >= 600.dp) 3 else 2
        AnimatedContent(
            targetState = isListMode,
            transitionSpec = {
                if (animationsEnabled) {
                    (fadeIn(tween(MotionTokens.STANDARD_MS, easing = MotionTokens.PaperEase)) +
                        scaleIn(
                            initialScale = 0.988f,
                            animationSpec = tween(MotionTokens.STANDARD_MS, easing = MotionTokens.PaperEase)
                        )) togetherWith fadeOut(tween(100, easing = MotionTokens.PaperEase))
                } else {
                    EnterTransition.None togetherWith ExitTransition.None
                }
            },
            label = "shelfViewModeTransition",
            modifier = Modifier.fillMaxSize()
        ) { listMode ->
            if (listMode) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp),
                    contentPadding = PaddingValues(top = 18.dp, bottom = 96.dp + navBarBottom)
                ) {
                    item(key = "shelf-title") { headerBlock() }
                    if (showFilterCapsules) {
                        item(key = "shelf-capsules") { capsulesBlock(true) }
                    }
                    item(key = "shelf-search") { searchBlock() }
                    if (continueBook != null) {
                        item(key = "shelf-continue") {
                            ShelfEntranceSlot(
                                animateOnColdLaunch = playColdEntrance,
                                elapsedMsProvider = entranceElapsedProvider,
                                stepIndex = 1
                            ) {
                                Box(Modifier.padding(bottom = 14.dp)) {
                                    ContinueCard(continueBook, colors, btnStyle) {
                                        onOpen(continueBook.id, "continue:${continueBook.id}")
                                    }
                                }
                            }
                        }
                    }
                    if (filtered.isEmpty()) {
                        item(key = "shelf-empty") { emptyBlock() }
                    } else {
                        itemsIndexed(
                            items = filtered,
                            key = { _, book -> book.id }
                        ) { idx, book ->
                            val checked = book.id in selectedBatchIds
                            val itemMod = if (animationsEnabled) {
                                Modifier.animateItem(
                                    fadeInSpec = tween(MotionTokens.STANDARD_MS, easing = MotionTokens.PaperEase),
                                    placementSpec = spring(
                                        dampingRatio = 0.84f,
                                        stiffness = 460f,
                                        visibilityThreshold = IntOffset.VisibilityThreshold
                                    ),
                                    fadeOutSpec = tween(MotionTokens.MICRO_MS, easing = MotionTokens.PaperEase)
                                )
                            } else Modifier
                            ShelfEntranceSlot(
                                animateOnColdLaunch = playColdEntrance,
                                elapsedMsProvider = entranceElapsedProvider,
                                stepIndex = (if (hasContinue) 2 else 1) + idx,
                                modifier = itemMod
                            ) {
                                BookListRow(
                                    book = book,
                                    colors = colors,
                                    batchMode = batchMode,
                                    batchSelected = checked,
                                    isRecentlyImported = isShelfActive && book.id == recentlyImportedBookId,
                                    onRecentlyImportedDone = onClearRecentlyImported,
                                    onClick = { if (batchMode) onToggleBatchSelect(book.id) else onOpen(book.id, book.id) },
                                    onMore = { if (batchMode) onToggleBatchSelect(book.id) else onSelectBook(book) }
                                )
                            }
                        }
                    }
                }
            } else {
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Fixed(gridColumns),
                    modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    contentPadding = PaddingValues(top = 18.dp, bottom = 96.dp + navBarBottom)
                ) {
                    item(key = "shelf-title", span = { GridItemSpan(maxLineSpan) }) { headerBlock() }
                    if (showFilterCapsules) {
                        item(key = "shelf-capsules", span = { GridItemSpan(maxLineSpan) }) { capsulesBlock(false) }
                    }
                    item(key = "shelf-search", span = { GridItemSpan(maxLineSpan) }) { searchBlock() }
                    if (continueBook != null) {
                        item(key = "shelf-continue", span = { GridItemSpan(maxLineSpan) }) {
                            ShelfEntranceSlot(
                                animateOnColdLaunch = playColdEntrance,
                                elapsedMsProvider = entranceElapsedProvider,
                                stepIndex = 1
                            ) {
                                ContinueCard(continueBook, colors, btnStyle) {
                                    onOpen(continueBook.id, "continue:${continueBook.id}")
                                }
                            }
                        }
                    }
                    if (filtered.isEmpty()) {
                        item(key = "shelf-empty", span = { GridItemSpan(maxLineSpan) }) { emptyBlock() }
                    } else {
                        itemsIndexed(
                            items = filtered,
                            key = { _, book -> book.id }
                        ) { idx, book ->
                            val checked = book.id in selectedBatchIds
                            val itemMod = if (animationsEnabled) {
                                Modifier.animateItem(
                                    fadeInSpec = tween(MotionTokens.STANDARD_MS, easing = MotionTokens.PaperEase),
                                    placementSpec = spring(
                                        dampingRatio = 0.84f,
                                        stiffness = 460f,
                                        visibilityThreshold = IntOffset.VisibilityThreshold
                                    ),
                                    fadeOutSpec = tween(MotionTokens.MICRO_MS, easing = MotionTokens.PaperEase)
                                )
                            } else Modifier
                            ShelfEntranceSlot(
                                animateOnColdLaunch = playColdEntrance,
                                elapsedMsProvider = entranceElapsedProvider,
                                stepIndex = (if (hasContinue) 2 else 1) + idx,
                                modifier = itemMod
                            ) {
                                BookItem(
                                    book = book,
                                    colors = colors,
                                    batchMode = batchMode,
                                    batchSelected = checked,
                                    isRecentlyImported = isShelfActive && book.id == recentlyImportedBookId,
                                    onRecentlyImportedDone = onClearRecentlyImported,
                                    onClick = { if (batchMode) onToggleBatchSelect(book.id) else onOpen(book.id, book.id) },
                                    onMore = { if (batchMode) onToggleBatchSelect(book.id) else onSelectBook(book) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ShelfFilterCapsule(
    label: String,
    selected: Boolean,
    colors: ReaderColors,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (selected) colors.accent else colors.surface,
        border = BorderStroke(1.dp, if (selected) colors.accent else colors.line),
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        Text(
            text = label,
            fontSize = 12.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) colors.onAccent else colors.text,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
        )
    }
}

@Composable
internal fun BookQuickActionTile(
    icon: AppIconToken,
    label: String,
    active: Boolean,
    colors: ReaderColors,
    btnStyle: ButtonStyle,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        shape = chipShape(btnStyle),
        color = if (active) colors.accent.copy(alpha = 0.12f) else colors.surface,
        border = BorderStroke(1.dp, if (active) colors.accent.copy(alpha = 0.45f) else colors.line),
        modifier = modifier
            .clip(chipShape(btnStyle))
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            AppIcon(
                token = icon,
                contentDescription = null,
                size = 18.dp,
                tint = if (active) colors.accent else colors.text
            )
            Text(
                text = label,
                fontSize = 11.sp,
                color = if (active) colors.accent else colors.text,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun BatchFloatingActionBar(
    selectedCount: Int,
    palette: ResolvedPalette,
    onMoveToShelf: () -> Unit,
    onMerge: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val enabled = selectedCount > 0
    val mergeEnabled = selectedCount >= 2
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = palette.navBg,
        border = BorderStroke(1.dp, palette.line),
        shadowElevation = 6.dp,
        modifier = modifier.height(54.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            TextButton(
                onClick = onMoveToShelf,
                enabled = enabled,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
            ) {
                AppIcon(
                    AppIconToken.FOLDER_PLUS,
                    contentDescription = null,
                    size = 17.dp,
                    tint = if (enabled) palette.accent else palette.secondary
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    "移入书单",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (enabled) palette.text else palette.secondary,
                    maxLines = 1,
                    softWrap = false
                )
            }
            Box(Modifier.width(1.dp).height(20.dp).background(palette.line))
            TextButton(
                onClick = onMerge,
                enabled = mergeEnabled,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
            ) {
                AppIcon(
                    AppIconToken.MERGE,
                    contentDescription = null,
                    size = 17.dp,
                    tint = if (mergeEnabled) palette.accent else palette.secondary.copy(alpha = 0.5f)
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    "合并",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (mergeEnabled) palette.text else palette.secondary.copy(alpha = 0.5f),
                    maxLines = 1,
                    softWrap = false
                )
            }
            Box(Modifier.width(1.dp).height(20.dp).background(palette.line))
            TextButton(
                onClick = onDelete,
                enabled = enabled,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
            ) {
                AppIcon(
                    AppIconToken.DELETE,
                    contentDescription = null,
                    size = 17.dp,
                    tint = if (enabled) MaterialTheme.colorScheme.error else palette.secondary,
                    forceNeutral = true
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    "删除",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (enabled) MaterialTheme.colorScheme.error else palette.secondary,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

@Composable
internal fun FloatingCapsuleNavBar(
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    palette: ResolvedPalette,
    modifier: Modifier = Modifier
) {
    val tabs = remember {
        listOf(
            "书库" to AppIconToken.LIBRARY,
            "找书" to AppIconToken.SEARCH,
            "导入" to AppIconToken.IMPORT,
            "设置" to AppIconToken.SETTINGS
        )
    }
    val animationsEnabled = rememberAnimationsEnabled()
    val indicatorProgressState = animateFloatAsState(
        targetValue = selectedIndex.toFloat(),
        animationSpec = if (animationsEnabled) {
            spring(dampingRatio = 0.78f, stiffness = 560f)
        } else {
            snap()
        },
        label = "navIndicator"
    )

    Surface(
        shape = RoundedCornerShape(999.dp),
        color = palette.navBg,
        border = BorderStroke(1.dp, palette.line),
        shadowElevation = 6.dp,
        modifier = modifier
            .width(268.dp)
            .height(54.dp)
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .padding(5.dp)
        ) {
            // 零重组零重排滑动弹簧指示器胶囊：仅在 GraphicsLayer 绘制阶段读取进度
            Box(
                Modifier
                    .fillMaxWidth(1f / tabs.size)
                    .fillMaxHeight()
                    .graphicsLayer {
                        translationX = indicatorProgressState.value * size.width
                    }
                    .clip(RoundedCornerShape(999.dp))
                    .background(palette.accent)
            )

            Row(Modifier.fillMaxSize()) {
                tabs.forEachIndexed { index, (label, token) ->
                    val selected = selectedIndex == index
                    val interaction = remember { MutableInteractionSource() }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .pressDamping(interaction, pressedScale = 0.94f)
                            .clip(RoundedCornerShape(999.dp))
                            .selectable(
                                selected = selected,
                                interactionSource = interaction,
                                indication = null,
                                role = Role.Tab,
                                onClick = { onSelect(index) }
                            )
                            .semantics { contentDescription = label },
                        contentAlignment = Alignment.Center
                    ) {
                        AppIcon(
                            token = token,
                            contentDescription = null,
                            size = 21.dp,
                            tint = if (selected) palette.onAccent else palette.secondary,
                            forceNeutral = !selected,
                            active = selected,
                            onAccentBackground = selected
                        )
                    }
                }
            }
        }
    }
}

private data class MonochromeCoverTone(
    val bg: Color,
    val fg: Color,
    val border: Color,
    val spineLine: Color
)

private val MONOCHROME_COVER_TONES = listOf(
    MonochromeCoverTone(
        bg = Color(0xFF141416),
        fg = Color(0xFFF5F5F7),
        border = Color(0xFF242428),
        spineLine = Color.White.copy(alpha = 0.14f)
    ),
    MonochromeCoverTone(
        bg = Color(0xFFF7F7F9),
        fg = Color(0xFF111111),
        border = Color(0xFFE2E2E8),
        spineLine = Color.Black.copy(alpha = 0.08f)
    ),
    MonochromeCoverTone(
        bg = Color(0xFFECECEF),
        fg = Color(0xFF161618),
        border = Color(0xFFDCDCE2),
        spineLine = Color.Black.copy(alpha = 0.09f)
    ),
    MonochromeCoverTone(
        bg = Color(0xFF26262A),
        fg = Color(0xFFF2F2F5),
        border = Color(0xFF36363C),
        spineLine = Color.White.copy(alpha = 0.14f)
    )
)

private fun toneForBook(book: Book): MonochromeCoverTone {
    val hash = book.id.fold(0) { acc, c -> acc + c.code }
    return MONOCHROME_COVER_TONES[kotlin.math.abs(hash) % MONOCHROME_COVER_TONES.size]
}

@Composable
private fun BookItem(
    book: Book,
    colors: ReaderColors,
    batchMode: Boolean = false,
    batchSelected: Boolean = false,
    isRecentlyImported: Boolean = false,
    onRecentlyImportedDone: () -> Unit = {},
    onClick: () -> Unit,
    onMore: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val boundsRegistry = LocalBookBoundsRegistry.current
    val boundsOwner = remember(book.id) { Any() }
    DisposableEffect(boundsRegistry, book.id, boundsOwner) {
        onDispose { boundsRegistry?.unregister(book.id, boundsOwner) }
    }
    Column(
        Modifier
            .pressDamping(interaction, pressedScale = 0.97f)
            .clip(RoundedCornerShape(8.dp))
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
                onLongClick = onMore
            )
            .padding(bottom = 4.dp)
    ) {
        NewBookDropPulseBox(
            active = isRecentlyImported,
            accentColor = colors.accent,
            cornerRadius = 10.dp,
            onPulseFinished = onRecentlyImportedDone,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .onGloballyPositioned { coords ->
                    val rect = coords.boundsInRoot()
                    if (rect.width > 4f && rect.height > 4f) {
                        boundsRegistry?.register(
                            key = book.id,
                            bounds = BookCoverBounds(
                                left = rect.left,
                                top = rect.top,
                                width = rect.width,
                                height = rect.height,
                                topStartCornerDp = 4f,
                                topEndCornerDp = 10f,
                                isMiniThumb = false
                            ),
                            owner = boundsOwner
                        )
                    }
                }
        ) {
            BookCover(
                book = book,
                colors = colors,
                modifier = Modifier.fillMaxSize()
            )
            book.online?.let { web ->
                Text(web.badge, Modifier.align(Alignment.BottomStart).background(colors.accent)
                    .padding(horizontal = 6.dp, vertical = 2.dp), color = colors.onAccent, fontSize = 11.sp)
            }
            if (batchMode) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(if (batchSelected) colors.accent else colors.background.copy(alpha = 0.85f))
                        .border(1.5.dp, if (batchSelected) colors.accent else colors.secondary, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    if (batchSelected) {
                        AppIcon(AppIconToken.CHECK, contentDescription = "已选", size = 14.dp, tint = colors.onAccent, forceNeutral = true)
                    }
                }
            } else if (book.pinnedAt > 0L) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(7.dp)
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(colors.background.copy(alpha = 0.82f))
                        .border(0.75.dp, colors.line, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    AppIcon(AppIconToken.PIN, contentDescription = "已置顶", size = 11.dp, tint = colors.accent, forceNeutral = true)
                }
            }
        }
        Text(
            book.title,
            Modifier.padding(top = 8.dp).fillMaxWidth(),
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            color = colors.text
        )
        Row(
            Modifier.fillMaxWidth().padding(top = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val state = when {
                book.missingImages.isNotEmpty() -> "缺 ${book.missingImages.size} 张图"
                book.finished -> "已读完"
                book.lastReadAt > 0 -> "读到 ${(book.percent * 100).toInt()}%"
                else -> "${book.chapters.size} 章 · 离线"
            }
            Text(
                state,
                Modifier.weight(1f),
                fontSize = 11.sp,
                color = colors.secondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!batchMode) {
                IconButton(
                    onClick = onMore,
                    modifier = Modifier.size(26.dp)
                ) {
                    AppIcon(AppIconToken.MORE_VERT, "更多操作", size = 16.dp, tint = colors.secondary, forceNeutral = true)
                }
            }
        }
    }
}

@Composable
private fun BookListRow(
    book: Book,
    colors: ReaderColors,
    batchMode: Boolean = false,
    batchSelected: Boolean = false,
    isRecentlyImported: Boolean = false,
    onRecentlyImportedDone: () -> Unit = {},
    onClick: () -> Unit,
    onMore: () -> Unit
) {
    val boundsRegistry = LocalBookBoundsRegistry.current
    val boundsOwner = remember(book.id) { Any() }
    DisposableEffect(boundsRegistry, book.id, boundsOwner) {
        onDispose { boundsRegistry?.unregister(book.id, boundsOwner) }
    }
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(onClick = onClick, onLongClick = onMore)
                .padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (batchMode) {
                Box(
                    modifier = Modifier
                        .padding(end = 10.dp)
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(if (batchSelected) colors.accent else Color.Transparent)
                        .border(1.5.dp, if (batchSelected) colors.accent else colors.secondary, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    if (batchSelected) {
                        AppIcon(AppIconToken.CHECK, contentDescription = "已选", size = 13.dp, tint = colors.onAccent, forceNeutral = true)
                    }
                }
            }
            NewBookDropPulseBox(
                active = isRecentlyImported,
                accentColor = colors.accent,
                cornerRadius = 5.dp,
                onPulseFinished = onRecentlyImportedDone
            ) {
                BookSpineThumb(
                    book = book,
                    modifier = Modifier
                        .width(32.dp)
                        .height(48.dp)
                        .onGloballyPositioned { coords ->
                            val rect = coords.boundsInRoot()
                            if (rect.width > 4f && rect.height > 4f) {
                                boundsRegistry?.register(
                                    key = book.id,
                                    bounds = BookCoverBounds(
                                        left = rect.left,
                                        top = rect.top,
                                        width = rect.width,
                                        height = rect.height,
                                        topStartCornerDp = 2f,
                                        topEndCornerDp = 5f,
                                        isMiniThumb = true
                                    ),
                                    owner = boundsOwner
                                )
                            }
                        }
                )
            }
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    if (book.pinnedAt > 0L) {
                        AppIcon(AppIconToken.PIN, contentDescription = "已置顶", size = 12.dp, tint = colors.accent, forceNeutral = true)
                    }
                    Text(
                        book.title,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
                val meta = buildString {
                    if (book.author.isNotBlank()) {
                        append(book.author)
                        append(" · ")
                    }
                    append(book.online?.badge ?: book.format)
                    append(" · ")
                    append("${book.chapters.size} 章")
                    if (book.missingImages.isNotEmpty()) {
                        append(" · 缺 ${book.missingImages.size} 图")
                    } else if (book.finished) {
                        append(" · 已读完")
                    } else if (book.lastReadAt > 0) {
                        append(" · ${(book.percent * 100).toInt()}%")
                    }
                }
                Text(
                    meta,
                    Modifier.padding(top = 3.dp),
                    fontSize = 11.5.sp,
                    color = colors.secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (book.lastReadAt > 0) {
                    LinearProgressIndicator(
                        progress = { book.percent.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp)
                            .height(2.5.dp)
                            .clip(RoundedCornerShape(99.dp)),
                        color = colors.accent,
                        trackColor = colors.line
                    )
                }
            }
            if (!batchMode) {
                IconButton(onClick = onMore, modifier = Modifier.size(34.dp)) {
                    AppIcon(AppIconToken.MORE_VERT, "更多操作", size = 18.dp, tint = colors.secondary, forceNeutral = true)
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = colors.line)
    }
}

@Composable
internal fun BookSpineThumb(book: Book, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val tone = toneForBook(book)
    val shape = RoundedCornerShape(topStart = 2.dp, topEnd = 5.dp, bottomEnd = 5.dp, bottomStart = 2.dp)
    Box(
        modifier
            .clip(shape)
            .background(tone.bg)
            .border(1.dp, tone.border, shape),
        contentAlignment = Alignment.Center
    ) {
        val coverPath = book.displayCover
        if (coverPath != null) {
            val coverFile = remember(book.dir, coverPath) { File(book.dir, coverPath) }
            val coverKey = "${coverFile.path}:${book.customCoverUpdatedAt}"
            val req = remember(coverKey) {
                ImageRequest.Builder(context)
                    .data(coverFile)
                    .memoryCacheKey(coverKey)
                    .diskCacheKey(coverKey)
                    .build()
            }
            Image(
                painter = rememberAsyncImagePainter(req),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Text(
                book.format.take(3),
                fontSize = 8.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.5.sp,
                color = tone.fg.copy(alpha = 0.78f),
                maxLines = 1,
                softWrap = false
            )
        }
        // 实体书脊压痕细线
        Box(
            Modifier
                .align(Alignment.CenterStart)
                .padding(start = 5.dp)
                .width(1.dp)
                .fillMaxHeight()
                .background(tone.spineLine)
        )
    }
}

@Composable
fun BookCover(book: Book, colors: ReaderColors, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val tone = toneForBook(book)
    val shape = RoundedCornerShape(topStart = 4.dp, topEnd = 10.dp, bottomEnd = 10.dp, bottomStart = 4.dp)
    Box(
        modifier
            .clip(shape)
            .background(tone.bg)
            .border(1.dp, tone.border, shape)
    ) {
        val coverPath = book.displayCover
        if (coverPath != null) {
            val coverFile = remember(book.dir, coverPath) { File(book.dir, coverPath) }
            val coverKey = "${coverFile.path}:${book.customCoverUpdatedAt}"
            val req = remember(coverKey) {
                ImageRequest.Builder(context)
                    .data(coverFile)
                    .memoryCacheKey(coverKey)
                    .diskCacheKey(coverKey)
                    .build()
            }
            Image(
                painter = rememberAsyncImagePainter(req),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Column(
                Modifier
                    .padding(start = 18.dp, end = 14.dp, top = 14.dp, bottom = 14.dp)
                    .fillMaxSize()
            ) {
                Text(
                    book.format.uppercase(),
                    fontSize = 9.sp,
                    letterSpacing = 1.2.sp,
                    color = tone.fg.copy(alpha = 0.58f),
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.weight(1f))
                Text(
                    book.title,
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Serif,
                    fontSize = 16.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = tone.fg,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
                if (book.author.isNotBlank()) {
                    Text(
                        book.author,
                        fontSize = 10.5.sp,
                        color = tone.fg.copy(alpha = 0.65f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
                Spacer(Modifier.weight(1f))
                Text(
                    "ZHENSHU",
                    fontSize = 8.5.sp,
                    letterSpacing = 1.4.sp,
                    color = tone.fg.copy(alpha = 0.48f)
                )
            }
        }
        // 实体书脊压痕细线
        Box(
            Modifier
                .padding(start = 9.dp)
                .width(1.dp)
                .fillMaxHeight()
                .background(tone.spineLine)
        )
    }
}

@Composable
private fun ContinueCard(book: Book, colors: ReaderColors, buttonStyle: ButtonStyle, onOpen: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val playInteraction = remember { MutableInteractionSource() }
    val playPressed by playInteraction.collectIsPressedAsState()
    val boundsRegistry = LocalBookBoundsRegistry.current
    val continueKey = "continue:${book.id}"
    val boundsOwner = remember(continueKey) { Any() }
    DisposableEffect(boundsRegistry, continueKey, boundsOwner) {
        onDispose { boundsRegistry?.unregister(continueKey, boundsOwner) }
    }
    Surface(
        shape = cardShape(buttonStyle),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.line),
        modifier = Modifier
            .fillMaxWidth()
            .pressDamping(interaction, pressedScale = 0.985f)
            .clickable(interactionSource = interaction, indication = null, onClick = onOpen)
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            BookSpineThumb(
                book = book,
                modifier = Modifier
                    .width(40.dp)
                    .height(60.dp)
                    .onGloballyPositioned { coords ->
                        val rect = coords.boundsInRoot()
                        if (rect.width > 4f && rect.height > 4f) {
                            boundsRegistry?.register(
                                key = continueKey,
                                bounds = BookCoverBounds(
                                    left = rect.left,
                                    top = rect.top,
                                    width = rect.width,
                                    height = rect.height,
                                    topStartCornerDp = 2f,
                                    topEndCornerDp = 5f,
                                    isMiniThumb = true
                                ),
                                owner = boundsOwner
                            )
                        }
                    }
            )
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(
                    book.title,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = colors.text
                )
                Text(
                    "${book.chapter.title} · ${(book.percent * 100).toInt()}%",
                    Modifier.padding(top = 3.dp),
                    fontSize = 11.5.sp,
                    color = colors.secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                LinearProgressIndicator(
                    progress = { book.percent.coerceIn(0f, 1f) },
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .height(3.dp)
                        .clip(RoundedCornerShape(99.dp)),
                    color = colors.accent,
                    trackColor = colors.line
                )
            }
            Surface(
                shape = buttonShape(buttonStyle),
                color = colors.accent,
                modifier = Modifier
                    .pressDamping(playInteraction, pressedScale = 0.94f)
                    .clickable(interactionSource = playInteraction, indication = null, onClick = onOpen)
            ) {
                Row(
                    Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    AppIcon(
                        AppIconToken.PLAY,
                        "继续阅读《${book.title}》",
                        size = 14.dp,
                        tint = colors.onAccent,
                        forceNeutral = true,
                        active = playPressed,
                        onAccentBackground = true
                    )
                    Text(
                        "继续",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onAccent,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyLibrary(onImport: () -> Unit) {
    val styleState = LocalAppearanceStyle.current
    Column(Modifier.fillMaxWidth().padding(vertical = 44.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        AppIcon(AppIconToken.EMPTY_SHELF, null, size = 52.dp, tint = styleState.palette.accent)
        Text("书架还是空的", Modifier.padding(top = 16.dp), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Text("导入 TXT / Markdown / EPUB / DOCX / PDF，开始离线阅读", Modifier.padding(top = 8.dp), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
        Button(onClick = onImport, shape = buttonShape(styleState.buttonStyle), modifier = Modifier.padding(top = 20.dp)) { Text("导入第一本书") }
    }
}
