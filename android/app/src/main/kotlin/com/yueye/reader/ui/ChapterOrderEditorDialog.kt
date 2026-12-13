package com.yueye.reader.ui

import android.graphics.Color as AndroidColor
import android.view.ViewGroup
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.zIndex
import androidx.core.graphics.drawable.toDrawable
import androidx.core.view.WindowCompat
import com.yueye.reader.core.Chapter
import com.yueye.reader.core.ChapterEditItem
import com.yueye.reader.core.smartSortChapterEdits
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 目录自定义排序 / 重命名 / 删除废章全屏编辑器（阅读器目录抽屉 & 书架单书详情双入口共享）。
 * 纯 Compose pointerInput 拖拽实现（零外部依赖），显式绑定 colors.background / colors.surface 杜绝紫偏。
 */
@Composable
fun ChapterOrderEditorDialog(
    bookTitle: String,
    chapters: List<Chapter>,
    currentChapterIndex: Int,
    colors: ReaderColors,
    isDark: Boolean,
    btnStyle: ButtonStyle,
    onDismiss: () -> Unit,
    onSave: suspend (List<ChapterEditItem>) -> Result<Unit>,
    onResetDefault: suspend () -> Result<Unit>
) {
    val initialItems = remember(chapters) {
        chapters.map { ChapterEditItem(originalIndex = it.index, title = it.title) }
    }
    var items by remember(chapters) { mutableStateOf(initialItems) }
    val hasChanges = remember(items, initialItems) { items != initialItems }

    var saving by remember { mutableStateOf(false) }
    var statusTip by remember { mutableStateOf<String?>(null) }
    var renamingItem by remember { mutableStateOf<ChapterEditItem?>(null) }
    var renameInput by remember { mutableStateOf("") }
    var showResetConfirm by remember { mutableStateOf(false) }

    var draggingOrigIndex by remember { mutableStateOf<Int?>(null) }
    var draggingOffsetY by remember { mutableFloatStateOf(0f) }

    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val itemSpacingPx = remember(density) { with(density) { 6.dp.toPx() } }
    val edgeScrollZonePx = remember(density) { with(density) { 80.dp.toPx() } }
    val dragHandleHitWidthPx = remember(density) { with(density) { 56.dp.toPx() } }

    fun moveItem(fromIndex: Int, toIndex: Int, preserveTopAnchor: Boolean = false) {
        if (fromIndex == toIndex || fromIndex !in items.indices || toIndex !in items.indices) return
        val firstIdx = listState.firstVisibleItemIndex
        val firstOff = listState.firstVisibleItemScrollOffset
        val mutable = items.toMutableList()
        val moved = mutable.removeAt(fromIndex)
        mutable.add(toIndex, moved)
        items = mutable
        if (preserveTopAnchor && (fromIndex == firstIdx || toIndex == firstIdx)) {
            listState.requestScrollToItem(firstIdx, firstOff)
        }
    }

    fun trySwapDraggedItem(): Boolean {
        val activeKey = draggingOrigIndex ?: return false
        val curPos = items.indexOfFirst { it.originalIndex == activeKey }
        if (curPos < 0) return false
        val visible = listState.layoutInfo.visibleItemsInfo
        val curInfo = visible.firstOrNull { it.key == activeKey } ?: return false
        // 等待 LazyColumn 完成上一次 swap 后的真实重排再评估下一次换位，彻底杜绝旧 layoutInfo 引发的不等高行来回乒乓锁死
        if (curInfo.index != curPos) return false
        val draggedCenter = curInfo.offset + curInfo.size / 2f + draggingOffsetY

        val nextInfo = visible.firstOrNull { it.index == curPos + 1 }
        if (nextInfo != null && curPos < items.lastIndex && draggedCenter > nextInfo.offset + nextInfo.size * 0.5f) {
            moveItem(curPos, curPos + 1, preserveTopAnchor = true)
            draggingOffsetY -= (nextInfo.size + itemSpacingPx)
            return true
        }
        val prevInfo = visible.firstOrNull { it.index == curPos - 1 }
        if (prevInfo != null && curPos > 0 && draggedCenter < prevInfo.offset + prevInfo.size * 0.5f) {
            moveItem(curPos, curPos - 1, preserveTopAnchor = true)
            draggingOffsetY += (prevInfo.size + itemSpacingPx)
            return true
        }
        return false
    }

    // 拖拽靠近列表上下边界时持续平滑自动滚动，并同步抵消偏移量触发跨屏换位
    LaunchedEffect(draggingOrigIndex) {
        val activeKey = draggingOrigIndex ?: return@LaunchedEffect
        while (isActive && draggingOrigIndex == activeKey) {
            val layout = listState.layoutInfo
            val curInfo = layout.visibleItemsInfo.firstOrNull { it.key == activeKey }
            if (curInfo != null) {
                val itemMid = curInfo.offset + curInfo.size / 2f + draggingOffsetY
                val viewportStart = layout.viewportStartOffset.toFloat()
                val viewportEnd = layout.viewportEndOffset.toFloat()
                val distBottom = (itemMid - (viewportEnd - edgeScrollZonePx)).coerceAtLeast(0f)
                val distTop = ((viewportStart + edgeScrollZonePx) - itemMid).coerceAtLeast(0f)
                val scrollStep = when {
                    distBottom > 0f && listState.canScrollForward -> {
                        val factor = (distBottom / edgeScrollZonePx).coerceIn(0.25f, 1.5f)
                        18f * factor
                    }
                    distTop > 0f && listState.canScrollBackward -> {
                        val factor = (distTop / edgeScrollZonePx).coerceIn(0.25f, 1.5f)
                        -18f * factor
                    }
                    else -> 0f
                }
                if (scrollStep != 0f) {
                    val consumed = listState.scrollBy(scrollStep)
                    if (consumed != 0f) {
                        draggingOffsetY += consumed
                        trySwapDraggedItem()
                    }
                }
            }
            delay(16L)
        }
    }

    Dialog(
        onDismissRequest = { if (!saving) onDismiss() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        val dialogView = LocalView.current
        LaunchedEffect(isDark, colors.background, dialogView) {
            (dialogView.parent as? DialogWindowProvider)?.window?.let { dialogWindow ->
                WindowCompat.setDecorFitsSystemWindows(dialogWindow, false)
                dialogWindow.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                val bgArgb = colors.background.toArgb()
                dialogWindow.setBackgroundDrawable(bgArgb.toDrawable())
                @Suppress("DEPRECATION")
                dialogWindow.statusBarColor = AndroidColor.TRANSPARENT
                @Suppress("DEPRECATION")
                dialogWindow.navigationBarColor = AndroidColor.TRANSPARENT
                val ctrl = WindowCompat.getInsetsController(dialogWindow, dialogView)
                ctrl.isAppearanceLightStatusBars = !isDark
                ctrl.isAppearanceLightNavigationBars = !isDark
            }
        }

        Surface(
            color = colors.background,
            modifier = Modifier.fillMaxSize()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                // 顶栏
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        enabled = !saving,
                        onClick = onDismiss
                    ) {
                        Text("取消", color = colors.secondary, fontSize = 14.sp)
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "整理目录（共 ${items.size} 章）",
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = bookTitle,
                            fontSize = 11.sp,
                            color = colors.secondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    TextButton(
                        enabled = hasChanges && !saving && items.isNotEmpty(),
                        onClick = {
                            scope.launch {
                                saving = true
                                statusTip = null
                                val res = onSave(items)
                                saving = false
                                res.onSuccess {
                                    onDismiss()
                                }.onFailure { err ->
                                    statusTip = err.message ?: "保存失败，请重试"
                                }
                            }
                        }
                    ) {
                        Text(
                            text = if (saving) "保存中…" else "保存",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (hasChanges && !saving) colors.accent else colors.secondary.copy(alpha = 0.45f)
                        )
                    }
                }

                HorizontalDivider(thickness = 1.dp, color = colors.line)

                // 快捷工具栏：按数字智能重排 + 恢复默认顺序
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        enabled = !saving && items.size > 1,
                        shape = buttonShape(btnStyle),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.weight(1f).height(40.dp),
                        onClick = {
                            val sorted = smartSortChapterEdits(items)
                            if (sorted == items) {
                                statusTip = "当前章节已按自然数字有序排列"
                            } else {
                                items = sorted
                                statusTip = "已按数字智能重排，点击右上角「保存」生效"
                            }
                        }
                    ) {
                        AppIcon(AppIconToken.SORT, null, size = 16.dp, tint = colors.accent)
                        Spacer(Modifier.width(5.dp))
                        Text("按数字智能重排", fontSize = 12.5.sp, color = colors.text, maxLines = 1, softWrap = false)
                    }
                    OutlinedButton(
                        enabled = !saving,
                        shape = buttonShape(btnStyle),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.height(40.dp),
                        onClick = { showResetConfirm = true }
                    ) {
                        AppIcon(AppIconToken.REFRESH, null, size = 16.dp, tint = colors.secondary, forceNeutral = true)
                        Spacer(Modifier.width(5.dp))
                        Text("恢复默认顺序", fontSize = 12.5.sp, color = colors.text, maxLines = 1, softWrap = false)
                    }
                }

                if (statusTip != null) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = colors.surface,
                        border = BorderStroke(1.dp, colors.line),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 14.dp, bottom = 8.dp)
                    ) {
                        Text(
                            text = statusTip!!,
                            fontSize = 12.sp,
                            color = colors.accent,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }

                Text(
                    text = "拖动左侧手柄可上下调整顺序，点击右侧「⋮」可置顶、重命名或删除废章",
                    fontSize = 11.5.sp,
                    color = colors.secondary,
                    modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 6.dp)
                )

                HorizontalDivider(thickness = 1.dp, color = colors.line)

                // 章节列表（在静态 LazyColumn 容器层以 Initial Pass 捕获左侧手柄拖拽，避免行重排/回收中断手势）
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .pointerInput(saving) {
                            if (saving) return@pointerInput
                            awaitEachGesture {
                                val down = awaitFirstDown(
                                    requireUnconsumed = false,
                                    pass = PointerEventPass.Initial
                                )
                                // 仅当落点位于左侧拖拽手柄区域（含水平内边距 12dp + 38dp 手柄）时接管拖拽，其余区域保持列表正常滚动
                                if (down.position.x > dragHandleHitWidthPx) return@awaitEachGesture
                                val hitY = down.position.y.toInt() - listState.layoutInfo.beforeContentPadding
                                val hitInfo = listState.layoutInfo.visibleItemsInfo.firstOrNull { info ->
                                    hitY in info.offset..(info.offset + info.size)
                                } ?: return@awaitEachGesture
                                val activeKey = hitInfo.key as? Int ?: return@awaitEachGesture

                                val startY = down.position.y
                                var lastY = startY
                                var started = false
                                val slop = (viewConfiguration.touchSlop * 0.35f).coerceAtLeast(4f)
                                try {
                                    while (true) {
                                        val event = awaitPointerEvent(PointerEventPass.Initial)
                                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                        if (!change.pressed) {
                                            if (started) change.consume()
                                            break
                                        }
                                        val curY = change.position.y
                                        val dy = curY - lastY
                                        lastY = curY
                                        if (!started) {
                                            if (kotlin.math.abs(curY - startY) >= slop) {
                                                started = true
                                                draggingOrigIndex = activeKey
                                                draggingOffsetY = curY - startY
                                                change.consume()
                                                trySwapDraggedItem()
                                            }
                                        } else {
                                            change.consume()
                                            draggingOffsetY += dy
                                            trySwapDraggedItem()
                                        }
                                    }
                                } finally {
                                    if (started) {
                                        draggingOrigIndex = null
                                        draggingOffsetY = 0f
                                    }
                                }
                            }
                        },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    itemsIndexed(items, key = { _, item -> item.originalIndex }) { idx, item ->
                        val isDragging = draggingOrigIndex == item.originalIndex
                        val isCurrent = item.originalIndex == currentChapterIndex
                        var rowMenuOpen by remember(item.originalIndex) { mutableStateOf(false) }

                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = colors.surface,
                            border = BorderStroke(
                                width = if (isDragging) 1.5.dp else 1.dp,
                                color = if (isDragging) colors.accent else colors.line
                            ),
                            shadowElevation = if (isDragging) 6.dp else 0.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .zIndex(if (isDragging) 2f else 0f)
                                .graphicsLayer {
                                    if (isDragging) {
                                        translationY = draggingOffsetY
                                        scaleX = 1.015f
                                        scaleY = 1.015f
                                    }
                                }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // 左侧拖拽手柄（由外层静态 LazyColumn 统一捕获手势，杜绝跨行重排丢手势）
                                Box(
                                    modifier = Modifier.size(38.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    AppIcon(
                                        token = AppIconToken.DRAG_HANDLE,
                                        contentDescription = "拖拽调整顺序",
                                        size = 20.dp,
                                        tint = if (isDragging) colors.accent else colors.secondary,
                                        forceNeutral = !isDragging
                                    )
                                }

                                Text(
                                    text = "${idx + 1}",
                                    fontSize = 12.sp,
                                    color = if (isCurrent) colors.accent else colors.secondary,
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                    modifier = Modifier.width(32.dp)
                                )

                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = item.title,
                                            fontSize = 14.sp,
                                            fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (isCurrent) colors.accent else colors.text,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (isCurrent) {
                                            Surface(
                                                shape = RoundedCornerShape(6.dp),
                                                color = colors.accent.copy(alpha = 0.14f)
                                            ) {
                                                Text(
                                                    text = "当前",
                                                    fontSize = 10.sp,
                                                    color = colors.accent,
                                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                                )
                                            }
                                        }
                                    }
                                }

                                Box {
                                    IconButton(
                                        enabled = !saving,
                                        onClick = { rowMenuOpen = true },
                                        modifier = Modifier.size(34.dp)
                                    ) {
                                        AppIcon(
                                            token = AppIconToken.MORE_VERT,
                                            contentDescription = "章节操作",
                                            size = 18.dp,
                                            tint = colors.secondary,
                                            forceNeutral = true
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = rowMenuOpen,
                                        onDismissRequest = { rowMenuOpen = false },
                                        containerColor = colors.surface
                                    ) {
                                        if (idx > 0) {
                                            DropdownMenuItem(
                                                text = { Text("移至顶部", color = colors.text) },
                                                leadingIcon = { AppIcon(AppIconToken.ARROW_UP, null, size = 16.dp, tint = colors.text) },
                                                onClick = {
                                                    rowMenuOpen = false
                                                    moveItem(idx, 0)
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("上移一位", color = colors.text) },
                                                onClick = {
                                                    rowMenuOpen = false
                                                    moveItem(idx, idx - 1)
                                                }
                                            )
                                        }
                                        if (idx < items.lastIndex) {
                                            DropdownMenuItem(
                                                text = { Text("下移一位", color = colors.text) },
                                                onClick = {
                                                    rowMenuOpen = false
                                                    moveItem(idx, idx + 1)
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("移至底部", color = colors.text) },
                                                leadingIcon = { AppIcon(AppIconToken.ARROW_DOWN, null, size = 16.dp, tint = colors.text) },
                                                onClick = {
                                                    rowMenuOpen = false
                                                    moveItem(idx, items.lastIndex)
                                                }
                                            )
                                        }
                                        DropdownMenuItem(
                                            text = { Text("重命名", color = colors.text) },
                                            leadingIcon = { AppIcon(AppIconToken.EDIT, null, size = 16.dp, tint = colors.accent) },
                                            onClick = {
                                                rowMenuOpen = false
                                                renamingItem = item
                                                renameInput = item.title
                                            }
                                        )
                                        HorizontalDivider(thickness = 1.dp, color = colors.line)
                                        DropdownMenuItem(
                                            enabled = items.size > 1,
                                            text = {
                                                Text(
                                                    "删除本章",
                                                    color = if (items.size > 1) MaterialTheme.colorScheme.error else colors.secondary.copy(alpha = 0.45f)
                                                )
                                            },
                                            leadingIcon = {
                                                AppIcon(
                                                    AppIconToken.DELETE,
                                                    null,
                                                    size = 16.dp,
                                                    tint = if (items.size > 1) MaterialTheme.colorScheme.error else colors.secondary.copy(alpha = 0.45f),
                                                    forceNeutral = true
                                                )
                                            },
                                            onClick = {
                                                rowMenuOpen = false
                                                if (items.size > 1) {
                                                    items = items.filterNot { it.originalIndex == item.originalIndex }
                                                }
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

    // 重命名章节弹窗
    renamingItem?.let { target ->
        AlertDialog(
            onDismissRequest = { renamingItem = null },
            containerColor = colors.surface,
            title = { Text("重命名章节", color = colors.text) },
            text = {
                OutlinedTextField(
                    value = renameInput,
                    onValueChange = { renameInput = it },
                    singleLine = true,
                    label = { Text("章节标题") },
                    shape = inputShape(btnStyle),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    enabled = renameInput.trim().isNotEmpty(),
                    onClick = {
                        val clean = renameInput.trim()
                        items = items.map { cur ->
                            if (cur.originalIndex == target.originalIndex) cur.copy(title = clean) else cur
                        }
                        renamingItem = null
                    }
                ) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { renamingItem = null }) { Text("取消") }
            }
        )
    }

    // 恢复默认顺序二次确认弹窗
    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            containerColor = colors.surface,
            title = { Text("恢复默认章节顺序？", color = colors.text) },
            text = {
                Text(
                    "将基于原始导入分段重建默认目录顺序，之前重排、改名或删除的章节将全部恢复。",
                    fontSize = 13.sp,
                    color = colors.secondary
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !saving,
                    onClick = {
                        showResetConfirm = false
                        scope.launch {
                            saving = true
                            val res = onResetDefault()
                            saving = false
                            res.onSuccess {
                                onDismiss()
                            }.onFailure { err ->
                                statusTip = err.message ?: "恢复默认顺序失败"
                            }
                        }
                    }
                ) { Text("恢复默认", color = colors.accent, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) { Text("取消") }
            }
        )
    }
}
