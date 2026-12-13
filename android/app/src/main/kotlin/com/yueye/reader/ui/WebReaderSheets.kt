package com.yueye.reader.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.yueye.reader.data.BookAnnotations
import com.yueye.reader.online.SiteChapter
import com.yueye.reader.online.WebChapter
import com.yueye.reader.online.WebRecord
import kotlinx.coroutines.launch

@Composable
internal fun SyncSheetSystemBars(isDark: Boolean) {
    val sheetView = LocalView.current
    LaunchedEffect(isDark, sheetView) {
        (sheetView.parent as? DialogWindowProvider)?.window?.let { dialogWindow ->
            val ctrl = WindowCompat.getInsetsController(dialogWindow, sheetView)
            ctrl.isAppearanceLightStatusBars = !isDark
            ctrl.isAppearanceLightNavigationBars = !isDark
        }
    }
}

@Composable
internal fun WebCatalogDrawerContent(
    bookTitle: String,
    activeChapter: WebChapter,
    entries: List<SiteChapter>,
    hasFullCatalog: Boolean,
    ready: Boolean,
    busy: Boolean,
    isDrawerOpen: Boolean,
    colors: ReaderColors,
    btnStyle: ButtonStyle,
    onClose: () -> Unit,
    onRetryDirectory: () -> Unit,
    onSelectChapter: (SiteChapter) -> Unit
) {
    var query by remember(bookTitle) { mutableStateOf("") }
    val filtered = remember(entries, query) { filterWebCatalogEntries(entries, query) }
    val currentOriginalIndex = remember(entries, activeChapter.entry) {
        entries.indexOf(activeChapter.entry).coerceAtLeast(0)
    }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    LaunchedEffect(isDrawerOpen) {
        if (!isDrawerOpen) {
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
        }
    }

    LaunchedEffect(isDrawerOpen, currentOriginalIndex, filtered.size) {
        if (isDrawerOpen && filtered.isNotEmpty()) {
            val pos = filtered.indexOfFirst { it.index == currentOriginalIndex }.coerceAtLeast(0)
            listState.scrollToItem(pos)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .fillMaxWidth()
            .background(colors.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = bookTitle.ifBlank { activeChapter.name },
                    color = colors.text,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = when {
                        !ready -> "正在读取目录…"
                        !hasFullCatalog -> "已确认 ${entries.size} 章 · 完整目录暂不可用"
                        else -> "目录共 ${entries.size} 章 · 当前第 ${currentOriginalIndex + 1} 章"
                    },
                    color = colors.secondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onClose) {
                AppIcon(AppIconToken.CLOSE, contentDescription = "关闭目录抽屉", tint = colors.text)
            }
        }

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            placeholder = { Text("筛选章节名称…", fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = { AppIcon(AppIconToken.SEARCH, contentDescription = null, size = 19.dp, tint = colors.secondary) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = "" }) {
                        AppIcon(AppIconToken.CLOSE, contentDescription = "清空筛选", size = 17.dp, tint = colors.secondary)
                    }
                }
            },
            shape = inputShape(btnStyle),
            singleLine = true
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val locateTargets = listOf(
                "开头" to 0,
                "当前" to filtered.indexOfFirst { it.index == currentOriginalIndex }.coerceAtLeast(0),
                "末尾" to (filtered.lastIndex).coerceAtLeast(0)
            )
            locateTargets.forEach { (label, idx) ->
                Surface(
                    shape = chipShape(btnStyle),
                    color = colors.surface,
                    border = BorderStroke(1.dp, colors.line),
                    modifier = Modifier
                        .weight(1f)
                        .clickable(enabled = filtered.isNotEmpty()) {
                            scope.launch { listState.animateScrollToItem(idx) }
                        }
                ) {
                    Text(
                        text = label,
                        fontSize = 12.sp,
                        color = colors.text,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(vertical = 7.dp)
                    )
                }
            }
            if (ready && !hasFullCatalog && activeChapter.toc.isNotBlank()) {
                IconButton(onClick = onRetryDirectory, modifier = Modifier.size(34.dp)) {
                    AppIcon(AppIconToken.REFRESH, contentDescription = "重新读取目录", size = 18.dp, tint = colors.accent)
                }
            }
        }

        HorizontalDivider(thickness = 1.dp, color = colors.line)

        if (filtered.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("没有匹配的章节", color = colors.secondary, fontSize = 13.5.sp)
                    if (query.isNotEmpty()) {
                        TextButton(onClick = { query = "" }) {
                            Text("清空筛选", color = colors.accent)
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                items(filtered, key = { "${it.index}:${it.value.url}" }) { item ->
                    val ref = item.value
                    val isCurrent = ref == activeChapter.entry
                    Surface(
                        color = if (isCurrent) colors.surface else Color.Transparent,
                        border = if (isCurrent) BorderStroke(1.dp, colors.line) else null,
                        shape = cardShape(btnStyle),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = isCurrent || (ready && activeChapter.complete && !busy)) {
                                if (isCurrent) onClose() else onSelectChapter(ref)
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (isCurrent) "✓" else "${item.index + 1}",
                                modifier = Modifier.width(34.dp),
                                fontSize = 12.sp,
                                color = if (isCurrent) colors.accent else colors.secondary
                            )
                            Text(
                                text = ref.title,
                                modifier = Modifier.weight(1f),
                                fontSize = 14.sp,
                                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                color = if (isCurrent) colors.accent else colors.text
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WebAppearanceBottomSheet(
    settings: ReaderSettings,
    palette: ResolvedPalette,
    colors: ReaderColors,
    btnStyle: ButtonStyle,
    onModeChange: (Boolean) -> Unit,
    onOpenFullStudio: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.background,
        contentColor = colors.text,
        scrimColor = Color.Black.copy(alpha = 0.25f)
    ) {
        SyncSheetSystemBars(palette.isDark)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 22.dp, vertical = 8.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("阅读设置", Modifier.weight(1f), fontSize = 19.sp, fontWeight = FontWeight.Bold, color = colors.text)
                TextButton(onClick = onDismiss) { Text("完成") }
            }

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("阅读模式", Modifier.weight(1f), color = colors.text)
                ReadingModeSegmentedControl(
                    scrollMode = settings.scrollMode,
                    onSelect = onModeChange,
                    modifier = Modifier.width(210.dp)
                )
            }

            HorizontalDivider(thickness = 1.dp, color = colors.line)

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("字号", Modifier.weight(1f), color = colors.text)
                IconButton(onClick = { settings.font(-1) }, enabled = canDecreaseFontSize(settings.fontSize)) {
                    AppIcon(AppIconToken.REMOVE, "减小字号", size = 20.dp)
                }
                Text("${settings.fontSize}sp", Modifier.width(56.dp), textAlign = TextAlign.Center, color = colors.text)
                IconButton(onClick = { settings.font(1) }, enabled = canIncreaseFontSize(settings.fontSize)) {
                    AppIcon(AppIconToken.ADD, "增大字号", size = 20.dp)
                }
            }

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("行距", Modifier.weight(1f), color = colors.text)
                IconButton(onClick = { settings.spacing(-0.1f) }, enabled = canDecreaseLineSpacing(settings.lineSpacing)) {
                    AppIcon(AppIconToken.REMOVE, "减小行距", size = 20.dp)
                }
                Text("%.1f".format(settings.lineSpacing), Modifier.width(56.dp), textAlign = TextAlign.Center, color = colors.text)
                IconButton(onClick = { settings.spacing(0.1f) }, enabled = canIncreaseLineSpacing(settings.lineSpacing)) {
                    AppIcon(AppIconToken.ADD, "增大行距", size = 20.dp)
                }
            }

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("段距", Modifier.weight(1f), color = colors.text)
                IconButton(onClick = { settings.paragraphSpacing(-4) }, enabled = canDecreaseParagraphSpacing(settings.paragraphSpacingDp)) {
                    AppIcon(AppIconToken.REMOVE, "减小段距", size = 20.dp)
                }
                Text("${settings.paragraphSpacingDp}dp", Modifier.width(56.dp), textAlign = TextAlign.Center, color = colors.text)
                IconButton(onClick = { settings.paragraphSpacing(4) }, enabled = canIncreaseParagraphSpacing(settings.paragraphSpacingDp)) {
                    AppIcon(AppIconToken.ADD, "增大段距", size = 20.dp)
                }
            }

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("首行缩进", Modifier.weight(1f), color = colors.text)
                Switch(settings.firstLineIndent, settings::updateFirstLineIndent, colors = appSwitchColors(colors))
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(16 to "紧凑边距", 22 to "标准边距", 30 to "宽松边距").forEach { (dp, label) ->
                    FilterChip(
                        selected = settings.horizontalMarginDp == dp,
                        onClick = { settings.updateHorizontalMargin(dp) },
                        shape = chipShape(btnStyle),
                        modifier = Modifier.weight(1f).height(44.dp),
                        label = { Text(label, fontSize = 12.sp, maxLines = 1) }
                    )
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("sans" to "默认无衬线", "serif" to "衬线宋体").forEach { (key, label) ->
                    FilterChip(
                        selected = settings.fontFamily == key,
                        onClick = { settings.updateFontFamily(key) },
                        shape = chipShape(btnStyle),
                        modifier = Modifier.weight(1f).height(44.dp),
                        label = { Text(label, maxLines = 1) }
                    )
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(ThemeMode.DAY, ThemeMode.EYE, ThemeMode.NIGHT, ThemeMode.OLED).forEach { mode ->
                    FilterChip(
                        selected = settings.theme == mode,
                        onClick = { settings.updateTheme(mode) },
                        shape = chipShape(btnStyle),
                        modifier = Modifier.weight(1f).height(44.dp),
                        label = {
                            Text(
                                mode.displayName,
                                fontSize = 12.sp,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    )
                }
            }

            if (settings.customThemes.isNotEmpty()) {
                val input = settings.appearanceInput()
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(settings.customThemes, key = { it.id }) { slot ->
                        val active = ThemeEngine.isCustomThemeActive(input, slot)
                        FilterChip(
                            selected = active,
                            onClick = { settings.applyCustomTheme(slot) },
                            shape = chipShape(btnStyle),
                            label = {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
                                            .clip(CircleShape)
                                            .background(ThemeEngine.hexToComposeColor(slot.bgHex))
                                    )
                                    Text(slot.name, fontSize = 12.sp, maxLines = 1)
                                }
                            }
                        )
                    }
                }
            }

            OutlinedButton(
                onClick = onOpenFullStudio,
                shape = buttonShape(btnStyle),
                modifier = Modifier.fillMaxWidth()
            ) {
                AppIcon(AppIconToken.PALETTE, null, size = 18.dp, tint = colors.accent)
                Spacer(Modifier.width(6.dp))
                Text("展开全部 8 套主题、自由配色与纸纹定制")
            }

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("屏幕常亮", Modifier.weight(1f), color = colors.text)
                Switch(settings.keepAwake, settings::setAwake, colors = appSwitchColors(colors))
            }

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("音量键翻页", Modifier.weight(1f), color = colors.text)
                Switch(settings.volumeKeyPaging, settings::updateVolumeKeyPaging, colors = appSwitchColors(colors))
            }

            Spacer(Modifier.height(8.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WebFullAppearanceBottomSheet(
    settings: ReaderSettings,
    palette: ResolvedPalette,
    colors: ReaderColors,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.surface,
        contentColor = colors.text,
        scrimColor = Color.Black.copy(alpha = 0.14f)
    ) {
        SyncSheetSystemBars(palette.isDark)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 6.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("外观与自由配色", Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = colors.text)
                TextButton(onClick = onDismiss) { Text("完成") }
            }
            AppearanceStudioContent(settings = settings, isSheet = true)
            Spacer(Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WebMoreActionsBottomSheet(
    activeChapter: WebChapter,
    currentRecord: WebRecord?,
    privateMode: Boolean,
    hasFullCatalog: Boolean,
    ready: Boolean,
    busy: Boolean,
    colors: ReaderColors,
    isDark: Boolean,
    btnStyle: ButtonStyle,
    onDismiss: () -> Unit,
    onOpenOriginalWeb: () -> Unit,
    onOpenMarks: () -> Unit,
    onSaveShelf: () -> Unit,
    onSaveOffline: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        contentColor = colors.text,
        scrimColor = Color.Black.copy(alpha = 0.25f)
    ) {
        SyncSheetSystemBars(isDark)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 22.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("更多操作", Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = colors.text)
                TextButton(onClick = onDismiss) { Text("关闭") }
            }

            if (privateMode) {
                Surface(
                    shape = cardShape(btnStyle),
                    color = colors.background,
                    border = BorderStroke(1.dp, colors.line),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AppIcon(AppIconToken.VISIBILITY_OFF, contentDescription = null, size = 18.dp, tint = colors.accent)
                        Text(
                            text = "无痕阅读中：不记录浏览历史、主阅读进度与整章正文缓存；网页自身登录态仍由浏览器保留。",
                            fontSize = 12.5.sp,
                            color = colors.secondary,
                            lineHeight = 18.sp
                        )
                    }
                }
            }

            @Composable
            fun ActionRow(token: AppIconToken, label: String, sub: String? = null, enabled: Boolean = true, onClick: () -> Unit) {
                val interaction = remember { MutableInteractionSource() }
                Surface(
                    shape = cardShape(btnStyle),
                    color = colors.background,
                    border = BorderStroke(1.dp, colors.line),
                    modifier = Modifier
                        .fillMaxWidth()
                        .pressDamping(interaction, enabled = enabled)
                        .clickable(interactionSource = interaction, indication = null, enabled = enabled, onClick = onClick)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        AppIcon(token, contentDescription = null, size = 20.dp, tint = if (enabled) colors.accent else colors.secondary)
                        Column(Modifier.weight(1f)) {
                            Text(label, fontSize = 14.5.sp, fontWeight = FontWeight.Medium, color = if (enabled) colors.text else colors.secondary)
                            if (!sub.isNullOrBlank()) {
                                Text(sub, fontSize = 12.sp, color = colors.secondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        AppIcon(AppIconToken.CHEVRON_RIGHT, contentDescription = null, size = 18.dp, tint = colors.secondary, forceNeutral = true)
                    }
                }
            }

            ActionRow(
                token = AppIconToken.PUBLIC,
                label = "查看当前章节原网页",
                sub = "退出阅读器覆盖层并切回当前章网页",
                onClick = onOpenOriginalWeb
            )
            ActionRow(
                token = AppIconToken.BOOKMARK,
                label = "书签与笔记",
                sub = "查看或跳转已保存的网页标注",
                onClick = onOpenMarks
            )
            if (currentRecord?.shelved != true) {
                ActionRow(
                    token = AppIconToken.LIBRARY,
                    label = "加入书架",
                    sub = if (hasFullCatalog) "入架后可在追更管理中开启范围下载与追更" else "加入书架并记录当前章节",
                    enabled = ready && !busy,
                    onClick = onSaveShelf
                )
            } else if (hasFullCatalog) {
                Surface(
                    shape = cardShape(btnStyle),
                    color = colors.background,
                    border = BorderStroke(1.dp, colors.line),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "本书已在书架 · 范围下载和追更可在书架长按「追更管理」操作",
                        fontSize = 12.5.sp,
                        color = colors.secondary,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                    )
                }
            }
            if (!privateMode) {
                ActionRow(
                    token = AppIconToken.DOWNLOAD,
                    label = if (currentRecord?.shelved == true) "离线保存当前章" else "入架并离线保存当前章",
                    sub = if (activeChapter.complete) "固定保留本章离线缓存，不受自动清理影响" else "需先完成本章补页",
                    enabled = activeChapter.complete && ready && !busy,
                    onClick = onSaveOffline
                )
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WebAnnotationBottomSheet(
    excerpt: String,
    note: String,
    onNoteChange: (String) -> Unit,
    isBookmarked: Boolean,
    hasHighlight: Boolean,
    isShelved: Boolean,
    privateMode: Boolean,
    ready: Boolean,
    busy: Boolean,
    status: String,
    colors: ReaderColors,
    isDark: Boolean,
    btnStyle: ButtonStyle,
    onDismiss: () -> Unit,
    onSaveAction: (String) -> Unit
) {
    var pendingPrivateAction by remember(excerpt) { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = { if (!busy) onDismiss() },
        containerColor = colors.surface,
        contentColor = colors.text,
        scrimColor = Color.Black.copy(alpha = 0.25f)
    ) {
        SyncSheetSystemBars(isDark)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 22.dp, vertical = 8.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("段落标注", Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = colors.text)
                TextButton(enabled = !busy, onClick = onDismiss) { Text("关闭") }
            }

            Surface(
                shape = cardShape(btnStyle),
                color = colors.background,
                border = BorderStroke(1.dp, colors.line),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = excerpt.take(200),
                    fontSize = 13.5.sp,
                    lineHeight = 20.sp,
                    color = colors.text,
                    modifier = Modifier.padding(12.dp)
                )
            }

            OutlinedTextField(
                value = note,
                onValueChange = onNoteChange,
                label = { Text("笔记（选填）") },
                shape = inputShape(btnStyle),
                modifier = Modifier.fillMaxWidth(),
                minLines = 2,
                maxLines = 4
            )

            if (!isShelved) {
                Text(
                    text = "首次标注将自动加入书架并保存 · 不下载整书",
                    fontSize = 12.sp,
                    color = colors.secondary
                )
            }
            if (privateMode) {
                Text(
                    text = "无痕阅读中保存标注会留下书籍信息、位置与摘录/笔记，但不会保存本次阅读进度与整章正文。",
                    fontSize = 12.sp,
                    color = colors.secondary
                )
            }
            if (status.isNotBlank()) {
                Text(status, fontSize = 12.5.sp, color = colors.accent)
            }

            if (pendingPrivateAction != null) {
                Surface(
                    shape = cardShape(btnStyle),
                    color = colors.background,
                    border = BorderStroke(1.dp, colors.accent),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "无痕隐私二次确认",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.text
                        )
                        Text(
                            text = "确认在无痕模式下保存此标注？将建立书架条目并写入位置与摘录，仍不保存本次阅读进度和正文缓存。",
                            fontSize = 12.5.sp,
                            color = colors.secondary
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { pendingPrivateAction = null },
                                shape = buttonShape(btnStyle),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("取消")
                            }
                            Button(
                                enabled = ready && !busy,
                                onClick = {
                                    val action = pendingPrivateAction ?: return@Button
                                    pendingPrivateAction = null
                                    onSaveAction(action)
                                },
                                shape = buttonShape(btnStyle),
                                colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("确认保存")
                            }
                        }
                    }
                }
            } else {
                fun triggerSave(action: String) {
                    if (privateMode && action != "移除") {
                        pendingPrivateAction = action
                    } else {
                        onSaveAction(action)
                    }
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        enabled = ready && !busy,
                        onClick = { triggerSave("书签") },
                        shape = buttonShape(btnStyle),
                        modifier = Modifier.weight(1f)
                    ) {
                        AppIcon(
                            token = if (isBookmarked) AppIconToken.BOOKMARK_FILLED else AppIconToken.BOOKMARK,
                            contentDescription = null,
                            size = 16.dp,
                            tint = colors.accent
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(if (isBookmarked) "取消书签" else "保存书签", maxLines = 1, softWrap = false)
                    }
                    Button(
                        enabled = ready && !busy,
                        onClick = { triggerSave(if (note.isBlank()) "划线" else "笔记") },
                        shape = buttonShape(btnStyle),
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                        modifier = Modifier.weight(1f)
                    ) {
                        AppIcon(AppIconToken.EDIT_NOTE, contentDescription = null, size = 16.dp, tint = colors.onAccent, forceNeutral = true, onAccentBackground = true)
                        Spacer(Modifier.width(5.dp))
                        Text(if (note.isBlank()) "保存划线" else "保存笔记", maxLines = 1, softWrap = false)
                    }
                }
                if (hasHighlight) {
                    TextButton(
                        enabled = !busy,
                        onClick = { onSaveAction("移除") },
                        modifier = Modifier.align(Alignment.End)
                    ) {
                        Text("移除划线与笔记", color = colors.secondary)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WebMarksBottomSheet(
    marks: BookAnnotations,
    colors: ReaderColors,
    isDark: Boolean,
    btnStyle: ButtonStyle,
    onDismiss: () -> Unit,
    onJump: (chapterIndex: Int, localBlockIndex: Int) -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        contentColor = colors.text,
        scrimColor = Color.Black.copy(alpha = 0.25f)
    ) {
        SyncSheetSystemBars(isDark)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.65f)
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("书签与笔记", Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = colors.text)
                TextButton(onClick = onDismiss) { Text("关闭") }
            }
            if (marks.bookmarks.isEmpty() && marks.highlights.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text("暂无书签或划线笔记", color = colors.secondary, fontSize = 14.sp)
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 14.dp)
                ) {
                    if (marks.bookmarks.isNotEmpty()) {
                        item(key = "bm-header") {
                            Text("书签（${marks.bookmarks.size}）", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.accent)
                        }
                        items(marks.bookmarks, key = { "bm-${it.id}" }) { bm ->
                            Surface(
                                shape = cardShape(btnStyle),
                                color = colors.background,
                                border = BorderStroke(1.dp, colors.line),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onJump(bm.chapterIndex, bm.localBlockIndex) }
                            ) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(bm.chapterTitle, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (bm.excerpt.isNotBlank()) {
                                        Text(bm.excerpt, fontSize = 12.sp, color = colors.secondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                    if (marks.highlights.isNotEmpty()) {
                        item(key = "hl-header") {
                            Text("划线与笔记（${marks.highlights.size}）", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.accent, modifier = Modifier.padding(top = 6.dp))
                        }
                        items(marks.highlights, key = { "hl-${it.id}" }) { hl ->
                            Surface(
                                shape = cardShape(btnStyle),
                                color = colors.background,
                                border = BorderStroke(1.dp, colors.line),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onJump(hl.chapterIndex, hl.localBlockIndex) }
                            ) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(hl.chapterTitle, fontSize = 12.sp, color = colors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(hl.excerpt, fontSize = 13.sp, color = colors.text, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                    if (hl.note.isNotBlank()) {
                                        Text("笔记：${hl.note}", fontSize = 12.sp, color = colors.accent)
                                    }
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
internal fun WebStreamTailCard(
    tailState: WebStreamTailState,
    colors: ReaderColors,
    btnStyle: ButtonStyle,
    busy: Boolean,
    onManualNextDynamic: () -> Unit,
    onRetryIncomplete: () -> Unit,
    onDynamicPage: () -> Unit,
    onRetryNext: () -> Unit,
    onOpenVerify: () -> Unit
) {
    Surface(
        shape = cardShape(btnStyle),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.line),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 18.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            when (tailState) {
                is WebStreamTailState.ReadyForAutoAppend -> {
                    Text("继续下滑自动加载下一章", fontSize = 13.sp, color = colors.secondary)
                }
                is WebStreamTailState.LoadingNext -> {
                    Text(
                        text = tailState.title?.let { "正在加载 $it…" } ?: "正在加载下一章…",
                        fontSize = 13.sp,
                        color = colors.text
                    )
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = colors.accent)
                }
                is WebStreamTailState.DynamicNext -> {
                    Text("当前为动态翻章站点，需主动点击加载下一章", fontSize = 13.sp, color = colors.secondary, textAlign = TextAlign.Center)
                    Button(
                        enabled = !busy,
                        onClick = onManualNextDynamic,
                        shape = buttonShape(btnStyle),
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent)
                    ) {
                        Text("点此加载下一章（动态站）")
                    }
                }
                is WebStreamTailState.IncompleteChapter -> {
                    Text("本章存在缺页，已停止自动拼接", fontSize = 13.sp, color = colors.secondary, textAlign = TextAlign.Center)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(enabled = !busy, onClick = onRetryIncomplete, shape = buttonShape(btnStyle)) {
                            Text("重试补页")
                        }
                        if (tailState.hasPageButton) {
                            OutlinedButton(enabled = !busy, onClick = onDynamicPage, shape = buttonShape(btnStyle)) {
                                Text("加载下页")
                            }
                        }
                        if (tailState.canVerify) {
                            OutlinedButton(enabled = !busy, onClick = onOpenVerify, shape = buttonShape(btnStyle)) {
                                Text("网页验证")
                            }
                        }
                    }
                }
                is WebStreamTailState.LoadFailed -> {
                    Text(tailState.reason, fontSize = 13.sp, color = colors.secondary, textAlign = TextAlign.Center)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(enabled = !busy, onClick = onRetryNext, shape = buttonShape(btnStyle)) {
                            Text("重试加载下一章")
                        }
                        if (tailState.canVerify) {
                            OutlinedButton(enabled = !busy, onClick = onOpenVerify, shape = buttonShape(btnStyle)) {
                                Text("网页验证")
                            }
                        }
                    }
                }
                is WebStreamTailState.EndOfCatalog -> {
                    Text("已到末章", fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = colors.secondary)
                }
            }
        }
    }
}
