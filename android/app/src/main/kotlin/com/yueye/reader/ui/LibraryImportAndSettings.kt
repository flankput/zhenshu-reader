package com.yueye.reader.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yueye.reader.data.Book
import com.yueye.reader.data.BookRepository
import com.yueye.reader.data.ReadingStatsRepository
import com.yueye.reader.data.ReadingStatsSummary
import com.yueye.reader.data.WebSiteBookmark
import com.yueye.reader.data.extractDisplayHost
import com.yueye.reader.data.formatReadingDuration
import com.yueye.reader.sync.SyncCoordinator
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ImportScreen(
    colors: ReaderColors,
    buttonStyle: ButtonStyle = ButtonStyle.SOFT,
    repo: BookRepository,
    sync: SyncCoordinator,
    importing: Boolean,
    setImporting: (Boolean) -> Unit,
    preservePdfLayout: Boolean,
    onPreservePdfLayoutChange: (Boolean) -> Unit,
    webSites: List<WebSiteBookmark> = emptyList(),
    onOpenWebSite: (WebSiteBookmark) -> Unit = {},
    onAddWebSite: () -> Unit = {},
    onManageWebSites: () -> Unit = {},
    onOpenRemoteLibrary: () -> Unit,
    onFile: () -> Unit,
    onEpub: () -> Unit,
    onDocx: () -> Unit,
    onPdf: () -> Unit,
    onZip: () -> Unit,
    onChanged: () -> Unit
) {
    val navBarBottom = WindowInsets.navigationBarsIgnoringVisibility.asPaddingValues().calculateBottomPadding()
    val listState = rememberLazyListState()
    var showHelpDialog by remember { mutableStateOf(false) }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(top = 18.dp, bottom = 96.dp + navBarBottom)
    ) {
        item(key = "import-header") {
            Row(
                Modifier.fillMaxWidth().padding(bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "导入书籍",
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.text,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = { showHelpDialog = true },
                    modifier = Modifier.size(36.dp)
                ) {
                    AppIcon(
                        token = AppIconToken.HELP,
                        contentDescription = "导入说明",
                        size = 20.dp,
                        tint = colors.secondary,
                        forceNeutral = true
                    )
                }
            }
        }
        item(key = "import-web-sites") {
            Surface(
                shape = cardShape(buttonStyle),
                color = colors.surface,
                border = BorderStroke(1.dp, colors.line),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AppIcon(AppIconToken.PUBLIC, null, size = 20.dp, tint = colors.accent)
                        Text(
                            text = "常用找书网站",
                            modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        TextButton(
                            onClick = onManageWebSites,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text("管理", fontSize = 12.5.sp, color = colors.secondary, maxLines = 1, softWrap = false)
                        }
                        TextButton(
                            onClick = onAddWebSite,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text("+ 添加", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = colors.accent, maxLines = 1, softWrap = false)
                        }
                    }
                    if (webSites.isEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 16.dp, bottom = 14.dp, top = 2.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "可在「找书」添加收藏并选择允许搜索的网站。",
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                                color = colors.secondary
                            )
                        }
                    } else {
                        webSites.forEachIndexed { idx, site ->
                            HorizontalDivider(
                                modifier = Modifier.padding(start = if (idx == 0) 0.dp else 16.dp),
                                thickness = 1.dp,
                                color = colors.line
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 50.dp)
                                    .clickable(enabled = !importing) { onOpenWebSite(site) }
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        if (site.pinnedAt > 0L) {
                                            AppIcon(AppIconToken.PIN, contentDescription = "已置顶", size = 12.dp, tint = colors.accent)
                                        }
                                        Text(
                                            text = site.name,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = colors.text,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    val sub = buildString {
                                        append(extractDisplayHost(site.url))
                                        if (site.note.isNotBlank()) {
                                            append(" · ")
                                            append(site.note)
                                        }
                                    }
                                    Text(
                                        text = sub,
                                        fontSize = 11.5.sp,
                                        color = colors.secondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                AppIcon(AppIconToken.CHEVRON_RIGHT, null, size = 18.dp, tint = colors.secondary)
                            }
                        }
                    }
                }
            }
        }
        item(key = "import-remote") {
            val connected = sync.session != null
            Surface(
                shape = cardShape(buttonStyle),
                color = colors.surface,
                border = BorderStroke(1.dp, colors.line),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 54.dp)
                        .clickable(enabled = !importing, onClick = onOpenRemoteLibrary)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AppIcon(AppIconToken.CLOUD_DOWNLOAD, null, size = 22.dp, tint = colors.accent)
                    Text(
                        "从我的电脑书库导入",
                        modifier = Modifier.weight(1f).padding(horizontal = 14.dp),
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.text,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        if (connected) "已连接" else "未登录",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (connected) colors.accent else colors.secondary,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(end = 4.dp)
                    )
                    AppIcon(AppIconToken.CHEVRON_RIGHT, null, size = 18.dp, tint = colors.secondary)
                }
            }
        }
        item(key = "import-local-title") {
            Text(
                "本机文件导入",
                modifier = Modifier.padding(top = 4.dp),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.secondary
            )
        }
        item(key = "import-local-group") {
            val dividerStart = if (LocalAppearanceStyle.current.iconStyle == IconStyle.TWOTONE) 54.dp else 52.dp
            Surface(
                shape = cardShape(buttonStyle),
                color = colors.surface,
                border = BorderStroke(1.dp, colors.line),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.fillMaxWidth()) {
                    ImportGroupRow(AppIconToken.DESCRIPTION, "TXT / Markdown", colors, onFile, !importing)
                    HorizontalDivider(modifier = Modifier.padding(start = dividerStart), thickness = 1.dp, color = colors.line)
                    ImportGroupRow(AppIconToken.EPUB, "EPUB 电子书", colors, onEpub, !importing)
                    HorizontalDivider(modifier = Modifier.padding(start = dividerStart), thickness = 1.dp, color = colors.line)
                    ImportGroupRow(AppIconToken.ARTICLE, "Word / DOCX", colors, onDocx, !importing)
                    HorizontalDivider(modifier = Modifier.padding(start = dividerStart), thickness = 1.dp, color = colors.line)
                    ImportGroupRow(AppIconToken.PDF, "PDF", colors, onPdf, !importing)
                    HorizontalDivider(modifier = Modifier.padding(start = dividerStart), thickness = 1.dp, color = colors.line)
                    ImportGroupRow(AppIconToken.ZIP, "ZIP 图片包", colors, onZip, !importing)
                }
            }
        }
        item(key = "import-pdf-layout") {
            Surface(
                shape = cardShape(buttonStyle),
                color = colors.surface,
                border = BorderStroke(1.dp, colors.line),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 54.dp)
                        .toggleable(
                            value = preservePdfLayout,
                            enabled = !importing,
                            role = Role.Switch,
                            onValueChange = onPreservePdfLayoutChange
                        )
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "PDF 保留逐页原版面图",
                        modifier = Modifier.weight(1f).padding(end = 12.dp),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.text
                    )
                    Switch(
                        checked = preservePdfLayout,
                        onCheckedChange = null,
                        enabled = !importing,
                        colors = appSwitchColors(colors)
                    )
                }
            }
        }
        item(key = "import-drive") { DriveImportSection(repo, onChanged, importing, setImporting) }
    }

    if (showHelpDialog) {
        AlertDialog(
            onDismissRequest = { showHelpDialog = false },
            containerColor = colors.surface,
            title = { Text("导入说明", color = colors.text) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("多选自动归类合并", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = colors.text)
                        Text(
                            "本机导入均支持多选，系统会自动按书名与章节编号归类合并；所有书籍与图片均离线保存在本机私有空间，断网可读，缺失图片会明确标记。",
                            fontSize = 12.5.sp,
                            lineHeight = 19.sp,
                            color = colors.secondary
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("格式与体积限制", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = colors.text)
                        Text(
                            "单文件正文上限 12 MiB，合并后整书正文上限 32 MiB；EPUB 2/3 原生解析目录、作者、封面、排版样式与内嵌插图（受 DRM 加密保护的 EPUB 暂不支持）；DOCX 原生解析标题层级与无损内嵌插图；PDF 上限 100 MiB、最多 600 页（默认提取文字与插图，纯扫描页自动保图，复杂双栏或表格可开启「PDF 保留逐页原版面图」）；ZIP 最多 5,000 项、解压后 512 MB，正文放根目录、图片保持相对路径。",
                            fontSize = 12.5.sp,
                            lineHeight = 19.sp,
                            color = colors.secondary
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Google Drive / 系统文件夹", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = colors.text)
                        Text(
                            "通过安卓系统文件提供方（SAF）仅授权所选文件夹，无需 Google Cloud OAuth。文件夹根目录需恰有一个 TXT / Markdown 正文，图片保留 images/ 等相对路径；若选择器中未显示 Drive，请先在手机安装并登录 Google Drive。",
                            fontSize = 12.5.sp,
                            lineHeight = 19.sp,
                            color = colors.secondary
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showHelpDialog = false }) { Text("知道了") }
            }
        )
    }
}

@Composable
private fun ImportGroupRow(
    icon: AppIconToken,
    title: String,
    colors: ReaderColors,
    onClick: () -> Unit,
    enabled: Boolean
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 54.dp)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AppIcon(icon, null, size = 22.dp, tint = colors.accent)
        Text(
            title,
            modifier = Modifier.weight(1f).padding(horizontal = 14.dp),
            fontSize = 14.5.sp,
            fontWeight = FontWeight.Medium,
            color = colors.text,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        AppIcon(AppIconToken.CHEVRON_RIGHT, null, size = 18.dp, tint = colors.secondary)
    }
}

internal enum class SettingsGroup(val title: String, val icon: AppIconToken) {
    TYPE("阅读排版", AppIconToken.TYPOGRAPHY),
    READING("阅读操作", AppIconToken.PAGE_MODE),
    APPEARANCE("外观", AppIconToken.PALETTE),
    FIND("找书与下载", AppIconToken.SEARCH),
    SYNC("电脑书库同步", AppIconToken.SYNC),
    STATS("阅读统计", AppIconToken.CHECKLIST),
    LOCAL("本地数据", AppIconToken.FOLDER);

    // 展开目标组时，其前面只有页面标题和各组标题。
    val headerIndex get() = ordinal + 1
    fun toggle(current: SettingsGroup?): SettingsGroup? = if (current == this) null else this
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SettingsScreen(
    findState: FindState, onCache: () -> Unit,
    settings: ReaderSettings,
    repo: BookRepository,
    books: List<Book>,
    sync: SyncCoordinator,
    onChanged: () -> Unit,
    expandSyncRequestId: Int = 0
) {
    val palette = settings.palette(forReader = false)
    val colors = remember(palette) { palette.toReaderColors() }
    val btnStyle = settings.buttonStyle
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val studioState = rememberAppearanceStudioState(settings = settings, isSheet = false)
    val animationsEnabled = rememberAnimationsEnabled()
    var resetDialog by remember { mutableStateOf(false) }
    var selectedGroup by rememberSaveable { mutableStateOf<SettingsGroup?>(null) }
    var serverUrlInput by rememberSaveable { mutableStateOf(sync.lastServerUrl.ifBlank { "http://192.168.1.8:8080" }) }
    var usernameInput by rememberSaveable { mutableStateOf(sync.lastUsername.ifBlank { "admin" }) }
    var passwordInput by rememberSaveable { mutableStateOf("") }
    val statsVersion by ReadingStatsRepository.default.version.collectAsState()
    var statsSummary by remember { mutableStateOf(ReadingStatsSummary()) }
    LaunchedEffect(statsVersion, books.size) {
        statsSummary = ReadingStatsRepository.default.summary()
    }

    LaunchedEffect(expandSyncRequestId) {
        if (expandSyncRequestId > 0) {
            selectedGroup = SettingsGroup.SYNC
            withFrameNanos { }
            listState.animateScrollToItem(SettingsGroup.SYNC.headerIndex)
        }
    }

    val navBarBottom = WindowInsets.navigationBarsIgnoringVisibility.asPaddingValues().calculateBottomPadding()
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        contentPadding = PaddingValues(top = 18.dp, bottom = 96.dp + navBarBottom)
    ) {
        item(key = "settings-header") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                Text("设置", Modifier.weight(1f), fontSize = 26.sp, fontWeight = FontWeight.Bold, color = colors.text)
                Text("v${com.yueye.reader.BuildConfig.VERSION_NAME}", fontSize = 12.sp, color = colors.secondary, modifier = Modifier.padding(bottom = 3.dp))
            }
        }
        SettingsGroup.entries.forEach { group ->
            val expanded = selectedGroup == group
            item(key = group.name) {
                Column(if (animationsEnabled) Modifier.animateItem() else Modifier) {
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            val next = group.toggle(selectedGroup)
                            selectedGroup = next
                            if (next != null) listState.requestScrollToItem(next.headerIndex)
                        }.heightIn(min = 56.dp).padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        AppIcon(group.icon, null, size = 21.dp, tint = colors.text, active = expanded)
                        Text(group.title, Modifier.weight(1f), fontSize = 16.sp, color = colors.text)
                        if (group == SettingsGroup.SYNC) {
                            Text(if (sync.session == null) "未登录" else "已连接", color = colors.secondary, fontSize = 12.sp)
                        }
                        AppIcon(AppIconToken.EXPAND_MORE, if (expanded) "收起" else "展开",
                            size = 20.dp, tint = colors.secondary, active = expanded)
                    }
                    if (group == SettingsGroup.SYNC && !expanded) sync.errorMessage?.let {
                        Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.error, maxLines = 2)
                    }
                    HorizontalDivider(color = colors.line)
                }
            }
            if (expanded) when (group) {
                SettingsGroup.TYPE -> item(key = "settings-typography") {
                    Column {
                        Stepper(
                            label = "字号",
                            value = "${settings.fontSize}sp",
                            minus = { settings.font(-1) },
                            plus = { settings.font(1) },
                            minusEnabled = canDecreaseFontSize(settings.fontSize),
                            plusEnabled = canIncreaseFontSize(settings.fontSize)
                        )
                        Stepper(
                            label = "行距",
                            value = "%.1f".format(settings.lineSpacing),
                            minus = { settings.spacing(-0.1f) },
                            plus = { settings.spacing(0.1f) },
                            minusEnabled = canDecreaseLineSpacing(settings.lineSpacing),
                            plusEnabled = canIncreaseLineSpacing(settings.lineSpacing)
                        )
                        Stepper(
                            label = "段距",
                            value = "${settings.paragraphSpacingDp}dp",
                            minus = { settings.paragraphSpacing(-4) },
                            plus = { settings.paragraphSpacing(4) },
                            minusEnabled = canDecreaseParagraphSpacing(settings.paragraphSpacingDp),
                            plusEnabled = canIncreaseParagraphSpacing(settings.paragraphSpacingDp)
                        )
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(top = 12.dp)
                                .heightIn(min = 48.dp)
                                .toggleable(
                                    value = settings.firstLineIndent,
                                    role = Role.Switch,
                                    onValueChange = settings::updateFirstLineIndent
                                ),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("首行缩进", color = colors.text, modifier = Modifier.weight(1f).padding(end = 12.dp))
                            Switch(checked = settings.firstLineIndent, onCheckedChange = null, colors = appSwitchColors(colors))
                        }
                        Text("页边距", Modifier.padding(top = 14.dp), fontWeight = FontWeight.Medium, color = colors.text)
                        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(16 to "紧凑", 22 to "标准", 30 to "宽松").forEach { (dp, label) ->
                                FilterChip(
                                    selected = settings.horizontalMarginDp == dp,
                                    onClick = { settings.updateHorizontalMargin(dp) },
                                    shape = chipShape(btnStyle),
                                    label = { Text(label) },
                                    modifier = Modifier.weight(1f).height(42.dp)
                                )
                            }
                        }
                        Text("字体", Modifier.padding(top = 14.dp), fontWeight = FontWeight.Medium, color = colors.text)
                        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("sans" to "默认无衬线", "serif" to "衬线宋体").forEach { (key, label) ->
                                FilterChip(
                                    selected = settings.fontFamily == key,
                                    onClick = { settings.updateFontFamily(key) },
                                    shape = chipShape(btnStyle),
                                    label = { Text(label) },
                                    modifier = Modifier.weight(1f).height(42.dp)
                                )
                            }
                        }
                    }
                }
                SettingsGroup.READING -> item(key = "settings-reading") {
                    Column {
                        Text("阅读模式", Modifier.padding(top = 14.dp), fontWeight = FontWeight.Medium, color = colors.text)
                        ReadingModeSegmentedControl(
                            scrollMode = settings.scrollMode,
                            onSelect = settings::updateScrollMode,
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                        )
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(top = 12.dp)
                                .heightIn(min = 48.dp)
                                .toggleable(
                                    value = settings.keepAwake,
                                    role = Role.Switch,
                                    onValueChange = { settings.setAwake(it) }
                                ),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("屏幕常亮", color = colors.text, modifier = Modifier.weight(1f).padding(end = 12.dp))
                            Switch(checked = settings.keepAwake, onCheckedChange = null, colors = appSwitchColors(colors))
                        }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp)
                                .heightIn(min = 48.dp)
                                .toggleable(
                                    value = settings.volumeKeyPaging,
                                    role = Role.Switch,
                                    onValueChange = settings::updateVolumeKeyPaging
                                ),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("音量键翻页", color = colors.text, modifier = Modifier.weight(1f).padding(end = 12.dp))
                            Switch(checked = settings.volumeKeyPaging, onCheckedChange = null, colors = appSwitchColors(colors))
                        }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp)
                                .heightIn(min = 48.dp)
                                .toggleable(
                                    value = settings.immersiveMode,
                                    role = Role.Switch,
                                    onValueChange = settings::updateImmersiveMode
                                ),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("沉浸式全屏阅读", color = colors.text, modifier = Modifier.weight(1f).padding(end = 12.dp))
                            Switch(checked = settings.immersiveMode, onCheckedChange = null, colors = appSwitchColors(colors))
                        }
                    }
                }
                SettingsGroup.APPEARANCE -> {
                    appearanceStudioItems(settings = settings, state = studioState)
                    item(key = "settings-reset") {
                        OutlinedButton(
                            onClick = { resetDialog = true },
                            shape = buttonShape(btnStyle),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("恢复默认显示与外观设置") }
                    }
                }
                SettingsGroup.FIND -> item(key = "find") { FindSettings(findState, onCache) }
                SettingsGroup.SYNC -> item(key = "settings-sync") {
                    val activeSession = sync.session
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (activeSession == null) {
                            OutlinedTextField(
                                value = serverUrlInput,
                                onValueChange = { serverUrlInput = it },
                                modifier = Modifier.fillMaxWidth(),
                                shape = inputShape(btnStyle),
                                label = { Text("电脑服务地址") },
                                placeholder = { Text("http://192.168.1.8:8080") },
                                singleLine = true,
                                enabled = !sync.syncing
                            )
                            OutlinedTextField(
                                value = usernameInput,
                                onValueChange = { usernameInput = it },
                                modifier = Modifier.fillMaxWidth(),
                                shape = inputShape(btnStyle),
                                label = { Text("用户名") },
                                singleLine = true,
                                enabled = !sync.syncing
                            )
                            OutlinedTextField(
                                value = passwordInput,
                                onValueChange = { passwordInput = it },
                                modifier = Modifier.fillMaxWidth(),
                                shape = inputShape(btnStyle),
                                label = { Text("密码") },
                                singleLine = true,
                                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                                enabled = !sync.syncing
                            )
                            Button(
                                onClick = {
                                    scope.launch {
                                        val ok = sync.connectAndLogin(serverUrlInput, usernameInput, passwordInput, onChanged)
                                        if (ok) passwordInput = ""
                                    }
                                },
                                enabled = !sync.syncing,
                                shape = buttonShape(btnStyle),
                                modifier = Modifier.fillMaxWidth().height(48.dp)
                            ) {
                                Text(if (sync.syncing) "连接中…" else "测试连通并登录")
                            }
                        } else {
                            Text("服务地址：${activeSession.serverUrl}", fontSize = 13.sp, color = colors.text)
                            Text("当前账号：${activeSession.username} (${activeSession.role})", fontSize = 13.sp, color = colors.text)
                            val syncTimeText = if (activeSession.lastSyncAt > 0L) {
                                SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(activeSession.lastSyncAt))
                            } else "尚未同步"
                            Text("上次同步：$syncTimeText", fontSize = 12.sp, color = colors.secondary)
                            if (sync.pendingCount > 0) {
                                Text(
                                    "离线待补传队列：${sync.pendingCount} 项（连上电脑后自动补传）",
                                    fontSize = 12.sp,
                                    color = colors.accent
                                )
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(
                                    onClick = { scope.launch { sync.syncNow(onChanged) } },
                                    enabled = !sync.syncing,
                                    shape = buttonShape(btnStyle),
                                    modifier = Modifier.weight(1f).height(48.dp)
                                ) {
                                    Text(if (sync.syncing) "同步中…" else "立即同步进度与设置")
                                }
                                OutlinedButton(
                                    onClick = { scope.launch { sync.logout() } },
                                    enabled = !sync.syncing,
                                    shape = buttonShape(btnStyle),
                                    modifier = Modifier.height(48.dp)
                                ) {
                                    Text("退出登录")
                                }
                            }
                        }
                        sync.statusMessage?.let { msg ->
                            Text(msg, fontSize = 12.sp, color = colors.accent)
                        }
                        sync.errorMessage?.let { err ->
                            Text(err, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
                SettingsGroup.STATS -> item(key = "settings-reading-stats") {
                    ReadingStatsCard(summary = statsSummary, colors = colors, btnStyle = btnStyle)
                }
                SettingsGroup.LOCAL -> item(key = "settings-local") {
                    Text("${books.size} 本离线书籍 · ${books.sumOf { it.bytes } / 1024 / 1024} MB", color = colors.secondary, fontSize = 13.sp)
                }
            }
        }
    }
    AppearanceSaveThemeDialog(settings = settings, state = studioState)
    if (resetDialog) {
        AlertDialog(
            onDismissRequest = { resetDialog = false },
            containerColor = colors.surface,
            title = { Text("恢复默认显示与外观？", color = colors.text) },
            text = { Text("将重置字号、行距、段距、主题、自定义配色、纸纹、图标与按键风格，不会删除书籍、进度或已保存的自定义方案。") },
            confirmButton = { TextButton(onClick = { settings.reset(); resetDialog = false }) { Text("恢复") } },
            dismissButton = { TextButton(onClick = { resetDialog = false }) { Text("取消") } }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReadingModeSegmentedControl(
    scrollMode: Boolean,
    onSelect: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    SingleChoiceSegmentedButtonRow(modifier = modifier.height(48.dp)) {
        SegmentedButton(
            selected = !scrollMode,
            onClick = { onSelect(false) },
            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
            label = { Text("左右分页") }
        )
        SegmentedButton(
            selected = scrollMode,
            onClick = { onSelect(true) },
            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
            label = { Text("上下滚动") }
        )
    }
}

@Composable
private fun Stepper(label: String, value: String, minus: () -> Unit, plus: () -> Unit, minusEnabled: Boolean, plusEnabled: Boolean) {
    Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        FilledTonalIconButton(onClick = minus, enabled = minusEnabled) { AppIcon(AppIconToken.REMOVE, "减小$label", size = 18.dp) }
        Text(value, Modifier.width(64.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        FilledTonalIconButton(onClick = plus, enabled = plusEnabled) { AppIcon(AppIconToken.ADD, "增大$label", size = 18.dp) }
    }
}

@Composable
private fun ReadingStatsCard(
    summary: ReadingStatsSummary,
    colors: ReaderColors,
    btnStyle: ButtonStyle
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "阅读统计",
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.text,
                modifier = Modifier.weight(1f)
            )
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = if (summary.streakDays > 0) colors.accent.copy(alpha = 0.14f) else colors.surface,
                border = BorderStroke(1.dp, if (summary.streakDays > 0) colors.accent.copy(alpha = 0.35f) else colors.line)
            ) {
                Text(
                    text = if (summary.streakDays > 0) "连续 ${summary.streakDays} 天" else "今日待启",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (summary.streakDays > 0) colors.accent else colors.secondary,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
        Surface(
            shape = cardShape(btnStyle),
            color = colors.surface,
            border = BorderStroke(1.dp, colors.line),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ReadingStatMetricCell(
                        label = "今日阅读",
                        value = formatReadingDuration(summary.todayReadingSeconds),
                        colors = colors,
                        modifier = Modifier.weight(1f)
                    )
                    ReadingStatMetricCell(
                        label = "今日听书",
                        value = formatReadingDuration(summary.todayListeningSeconds),
                        colors = colors,
                        modifier = Modifier.weight(1f)
                    )
                }
                HorizontalDivider(thickness = 1.dp, color = colors.line)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ReadingStatMetricCell(
                        label = "近 7 日合计",
                        value = formatReadingDuration(summary.last7DaysTotalSeconds),
                        colors = colors,
                        modifier = Modifier.weight(1f)
                    )
                    ReadingStatMetricCell(
                        label = "累计总时长",
                        value = formatReadingDuration(summary.allTimeTotalSeconds),
                        colors = colors,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun ReadingStatMetricCell(
    label: String,
    value: String,
    colors: ReaderColors,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(
            text = label,
            fontSize = 11.5.sp,
            color = colors.secondary,
            maxLines = 1,
            softWrap = false
        )
        Text(
            text = value,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = colors.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
