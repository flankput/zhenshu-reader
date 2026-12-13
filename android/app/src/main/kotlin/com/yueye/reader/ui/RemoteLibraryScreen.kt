package com.yueye.reader.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yueye.reader.data.Book
import com.yueye.reader.sync.RemoteBook
import com.yueye.reader.sync.RemoteSeries
import com.yueye.reader.sync.SyncCoordinator
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RemoteLibraryScreen(
    sync: SyncCoordinator,
    localBooks: List<Book>,
    colors: ReaderColors,
    preservePdfLayout: Boolean,
    onBack: () -> Unit,
    onImportedAndOpen: (String) -> Unit,
    onLibraryChanged: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var format by remember { mutableStateOf("ALL") }
    var groupBySeries by remember { mutableStateOf(true) }
    var books by remember { mutableStateOf<List<RemoteBook>>(emptyList()) }
    var seriesList by remember { mutableStateOf<List<RemoteSeries>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var rescanning by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var banner by remember { mutableStateOf<String?>(null) }
    var downloadingId by remember { mutableStateOf<String?>(null) }
    var downloadStatus by remember { mutableStateOf("") }

    val localBySha = remember(localBooks) {
        buildMap<String, Book> {
            for (b in localBooks) {
                if (b.online != null) continue
                b.contentSha256?.takeIf { it.isNotBlank() }?.let { put(it, b) }
                for (seg in b.segments) {
                    if (seg.sha256.isNotBlank()) put(seg.sha256, b)
                }
            }
        }
    }
    val localBySeriesKey = remember(localBooks) {
        localBooks.filter { it.online == null && it.seriesKey.isNotBlank() }.associateBy { it.seriesKey }
    }

    fun reload(currentQuery: String = query, currentFormat: String = format) {
        scope.launch {
            loading = true
            error = null
            runCatching { sync.fetchRemoteBooks(currentQuery, currentFormat) }
                .onSuccess {
                    books = it.books
                    seriesList = it.series
                }
                .onFailure { error = it.message ?: "无法读取电脑书库，请检查电脑服务是否运行" }
            loading = false
        }
    }

    LaunchedEffect(query, format) {
        reload(query, format)
    }

    Scaffold(
        containerColor = colors.background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("我的电脑书库", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        sync.session?.let {
                            Text(
                                "${it.serverUrl} · 局域网/Tailscale 直连",
                                fontSize = 11.sp,
                                color = colors.secondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        AppIcon(AppIconToken.ARROW_BACK, "返回")
                    }
                },
                actions = {
                    IconButton(
                        enabled = !rescanning && downloadingId == null,
                        onClick = {
                            scope.launch {
                                rescanning = true
                                error = null
                                runCatching { sync.triggerRemoteRescan() }
                                    .onSuccess { res ->
                                        banner = "刷新扫描完成：共 ${res.total} 份文件（新增 ${res.added}，更新 ${res.updated}）"
                                        reload()
                                    }
                                    .onFailure { error = it.message ?: "触发扫描失败" }
                                rescanning = false
                            }
                        }
                    ) {
                        AppIcon(AppIconToken.REFRESH, "刷新扫描电脑目录")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.background,
                    titleContentColor = colors.text,
                    navigationIconContentColor = colors.text,
                    actionIconContentColor = colors.text
                )
            )
        }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 20.dp)
        ) {
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
            ) {
                SegmentedButton(
                    selected = groupBySeries,
                    onClick = { groupBySeries = true },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                    label = { Text("按书分组 (${seriesList.size})") }
                )
                SegmentedButton(
                    selected = !groupBySeries,
                    onClick = { groupBySeries = false },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                    label = { Text("按文件 (${books.size})") }
                )
            }

            val styleState = LocalAppearanceStyle.current
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                placeholder = { Text("搜索电脑书库书名或路径") },
                leadingIcon = { AppIcon(AppIconToken.SEARCH, null, size = 20.dp) },
                singleLine = true,
                shape = inputShape(styleState.buttonStyle)
            )

            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 10.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("ALL" to "全部", "DOCX" to "DOCX", "PDF" to "PDF", "TXT" to "TXT", "MARKDOWN" to "Markdown", "ZIP" to "图文/ZIP").forEach { (key, label) ->
                    FilterChip(
                        selected = format == key,
                        onClick = { format = key },
                        shape = chipShape(styleState.buttonStyle),
                        label = { Text(label) }
                    )
                }
            }

            if (rescanning || downloadingId != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = colors.surface,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            if (rescanning) "正在重新扫描电脑书库目录…" else downloadStatus.ifBlank { "正在下载并导入离线书库…" },
                            fontSize = 13.sp,
                            color = colors.text
                        )
                        LinearProgressIndicator(Modifier.fillMaxWidth(), color = colors.accent)
                    }
                }
            }

            banner?.let { msg ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = colors.surface,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
                ) {
                    Row(
                        Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(msg, Modifier.weight(1f), fontSize = 12.sp, color = colors.accent)
                        TextButton(onClick = { banner = null }) { Text("知道了") }
                    }
                }
            }

            error?.let { err ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
                ) {
                    Text(
                        err,
                        Modifier.padding(14.dp),
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }

            if (loading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = colors.accent)
                }
            } else if ((groupBySeries && seriesList.isEmpty()) || (!groupBySeries && books.isEmpty())) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("未找到匹配的电脑书籍", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = colors.text)
                        Text("确认电脑书库目录已有书籍后可点击右上角刷新扫描", Modifier.padding(top = 6.dp), fontSize = 12.sp, color = colors.secondary)
                    }
                }
            } else if (groupBySeries) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    items(seriesList, key = { it.seriesKey }) { series ->
                        val localBook = localBySeriesKey[series.seriesKey]
                        val knownShas = remember(localBook) {
                            buildSet {
                                localBook?.contentSha256?.takeIf { it.isNotBlank() }?.let { add(it) }
                                localBook?.segments?.mapNotNull { it.sha256.takeIf(String::isNotBlank) }?.forEach { add(it) }
                            }
                        }
                        val missingSegments = series.segments.filter { it.sha256.isBlank() || it.sha256 !in knownShas }
                        val isBusy = downloadingId == series.seriesKey

                        Surface(
                            shape = cardShape(styleState.buttonStyle),
                            color = colors.surface,
                            border = BorderStroke(1.dp, colors.line),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    series.title,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.text,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    "${series.segmentCount} 份分段 · ${series.formats.joinToString("/")} · ${formatBytes(series.totalBytes)}",
                                    fontSize = 12.sp,
                                    color = colors.secondary
                                )
                                series.progress?.let { rp ->
                                    val chText = rp.chapterTitle.takeIf { it.isNotBlank() } ?: "第 ${rp.chapterIndex + 1} 章"
                                    Text(
                                        "云端进度：$chText · ${rp.percent.toInt()}%",
                                        fontSize = 11.sp,
                                        color = colors.accent
                                    )
                                }
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    when {
                                        localBook != null && missingSegments.isEmpty() -> {
                                            StatusPill("已全部同步", colors, AppIconToken.CLOUD_DONE, styleState.buttonStyle)
                                            Spacer(Modifier.weight(1f))
                                            Button(
                                                onClick = { onImportedAndOpen(localBook.id) },
                                                enabled = downloadingId == null,
                                                shape = buttonShape(styleState.buttonStyle)
                                            ) {
                                                Text("打开离线阅读")
                                            }
                                        }
                                        localBook != null && missingSegments.isNotEmpty() -> {
                                            StatusPill("有 ${missingSegments.size} 份新章节", colors, AppIconToken.SYNC, styleState.buttonStyle)
                                            Spacer(Modifier.weight(1f))
                                            Button(
                                                enabled = downloadingId == null,
                                                shape = buttonShape(styleState.buttonStyle),
                                                onClick = {
                                                    scope.launch {
                                                        downloadingId = series.seriesKey
                                                        downloadStatus = "正在增量拉取《${series.title}》…"
                                                        error = null
                                                        runCatching {
                                                            sync.syncRemoteSeries(series, preservePdfLayout) { st ->
                                                                downloadStatus = st
                                                            }
                                                        }.onSuccess { res ->
                                                            onLibraryChanged()
                                                            banner = "《${res.book.title}》已增量同步 ${res.downloadedCount} 份分段（新增 ${res.stats.added} 章，更新 ${res.stats.updated} 章）"
                                                        }.onFailure { err ->
                                                            error = "增量同步失败：${err.message ?: "请检查网络"}"
                                                        }
                                                        downloadingId = null
                                                        downloadStatus = ""
                                                    }
                                                }
                                            ) {
                                                AppIcon(AppIconToken.CLOUD_DOWNLOAD, null, size = 18.dp, forceNeutral = true)
                                                Spacer(Modifier.width(6.dp))
                                                Text(if (isBusy) "同步中…" else "增量拉取 (${missingSegments.size})")
                                            }
                                        }
                                        else -> {
                                            StatusPill("未离线", colors, AppIconToken.CLOUD_DOWNLOAD, styleState.buttonStyle)
                                            Spacer(Modifier.weight(1f))
                                            Button(
                                                enabled = downloadingId == null,
                                                shape = buttonShape(styleState.buttonStyle),
                                                onClick = {
                                                    scope.launch {
                                                        downloadingId = series.seriesKey
                                                        downloadStatus = "正在下载《${series.title}》…"
                                                        error = null
                                                        runCatching {
                                                            sync.syncRemoteSeries(series, preservePdfLayout) { st ->
                                                                downloadStatus = st
                                                            }
                                                        }.onSuccess { res ->
                                                            onLibraryChanged()
                                                            banner = "《${res.book.title}》已下载并合并 ${res.downloadedCount} 份分段"
                                                        }.onFailure { err ->
                                                            error = "下载导入失败：${err.message ?: "请检查网络"}"
                                                        }
                                                        downloadingId = null
                                                        downloadStatus = ""
                                                    }
                                                }
                                            ) {
                                                AppIcon(AppIconToken.CLOUD_DOWNLOAD, null, size = 18.dp, forceNeutral = true)
                                                Spacer(Modifier.width(6.dp))
                                                Text(if (isBusy) "下载中…" else "全部下载离线")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    items(books, key = { it.id }) { item ->
                        val localMatch = localBySha[item.sha256]
                        val isBusy = downloadingId == item.id
                        Surface(
                            shape = cardShape(styleState.buttonStyle),
                            color = colors.surface,
                            border = BorderStroke(1.dp, colors.line),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            item.title,
                                            fontSize = 16.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.text,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        val kindTag = if (item.entryKind == "FOLDER_ZIP") "图文文件夹(ZIP)" else item.format
                                        Text(
                                            "$kindTag · ${formatBytes(item.sizeBytes)} · ${item.relPath}",
                                            Modifier.padding(top = 4.dp),
                                            fontSize = 12.sp,
                                            color = colors.secondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        item.progress?.let { rp ->
                                            Text(
                                                "云端进度：${rp.chapterTitle.ifBlank { "第 ${rp.chapterIndex + 1} 章" }} · ${rp.percent.toInt()}%",
                                                Modifier.padding(top = 3.dp),
                                                fontSize = 11.sp,
                                                color = colors.accent
                                            )
                                        }
                                    }
                                }
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (localMatch != null) {
                                        StatusPill("已离线", colors, AppIconToken.CLOUD_DONE, styleState.buttonStyle)
                                        Spacer(Modifier.weight(1f))
                                        Button(
                                            onClick = { onImportedAndOpen(localMatch.id) },
                                            enabled = downloadingId == null,
                                            shape = buttonShape(styleState.buttonStyle)
                                        ) {
                                            Text("打开离线阅读")
                                        }
                                    } else {
                                        Spacer(Modifier.weight(1f))
                                        Button(
                                            enabled = downloadingId == null,
                                            shape = buttonShape(styleState.buttonStyle),
                                            onClick = {
                                                scope.launch {
                                                    downloadingId = item.id
                                                    downloadStatus = "正在从电脑下载《${item.title}》…"
                                                    error = null
                                                    runCatching {
                                                        sync.downloadAndImportRemoteBook(
                                                            remoteBook = item,
                                                            preservePdfLayout = preservePdfLayout,
                                                            onDownloadProgress = { done, total ->
                                                                downloadStatus = if (total > 0) {
                                                                    val pct = ((done * 100) / total).coerceIn(0, 100)
                                                                    "正在下载《${item.title}》($pct%)，下载后自动解析离线入库…"
                                                                } else {
                                                                    "正在下载《${item.title}》(${formatBytes(done)})…"
                                                                }
                                                            }
                                                        )
                                                    }.onSuccess { imported ->
                                                        onLibraryChanged()
                                                        banner = "《${imported.title}》已下载并离线保存，断网也能阅读"
                                                    }.onFailure { err ->
                                                        error = "下载导入失败：${err.message ?: "请检查网络或文件格式"}"
                                                    }
                                                    downloadingId = null
                                                    downloadStatus = ""
                                                }
                                            }
                                        ) {
                                            AppIcon(AppIconToken.CLOUD_DOWNLOAD, null, size = 18.dp, forceNeutral = true)
                                            Spacer(Modifier.width(6.dp))
                                            Text(if (isBusy) "下载中…" else "下载离线 (${formatBytes(item.sizeBytes)})")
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
}

@Composable
private fun StatusPill(
    label: String,
    colors: ReaderColors,
    icon: AppIconToken,
    buttonStyle: ButtonStyle = ButtonStyle.SOFT
) {
    Surface(
        shape = chipShape(buttonStyle),
        color = colors.accentSoft,
        border = BorderStroke(1.dp, colors.line)
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            AppIcon(icon, null, size = 16.dp, tint = colors.accent)
            Text(label, fontSize = 12.sp, color = colors.accent, fontWeight = FontWeight.Medium)
        }
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return "%.1f KB".format(kb)
    return "%.1f MB".format(kb / 1024.0)
}
