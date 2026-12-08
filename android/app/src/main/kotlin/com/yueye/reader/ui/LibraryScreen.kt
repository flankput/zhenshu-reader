package com.yueye.reader.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.rememberAsyncImagePainter
import com.yueye.reader.data.Book
import com.yueye.reader.data.BookRepository
import com.yueye.reader.data.ImportRepository
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(books: List<Book>, repo: BookRepository, settings: ReaderSettings, onOpen: (String) -> Unit, onChanged: () -> Unit, importer: ImportRepository) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var recentFirst by remember { mutableStateOf(true) }
    var selected by remember { mutableStateOf<Book?>(null) }
    var importing by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var pendingDelete by remember { mutableStateOf<Book?>(null) }
    val scope = rememberCoroutineScope()
    val colors = colorsFor(settings.theme)
    val filtered = books.filter { it.title.contains(query, true) }.let { if (recentFirst) it else it.sortedBy { it.title } }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            importing = true
            message = runCatching { importer.importSingle(uri); null }.getOrElse { it.message ?: "导入失败" }
            importing = false; onChanged()
        }
    }
    val zipPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            importing = true
            message = runCatching { importer.importZip(uri); null }.getOrElse { it.message ?: "导入失败" }
            importing = false; onChanged()
        }
    }

    Scaffold(
        containerColor = colors.background,
        topBar = {
            TopAppBar(title = { Text("阅页", fontSize = 24.sp, fontWeight = FontWeight.Bold) }, actions = { IconButton(onClick = { tab = 2 }) { Icon(Icons.Default.Person, "我的设置") } }, colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.background, titleContentColor = colors.text, actionIconContentColor = colors.text))
        },
        bottomBar = {
            NavigationBar(containerColor = colors.background, contentColor = colors.accent) {
                listOf("书库" to Icons.Default.MenuBook, "导入" to Icons.Default.FileUpload, "设置" to Icons.Default.Settings).forEachIndexed { i, (label, icon) ->
                    NavigationBarItem(selected = tab == i, onClick = { tab = i }, icon = { Icon(icon, label) }, label = { Text(label) }, colors = NavigationBarItemDefaults.colors(selectedTextColor = colors.accent, indicatorColor = colors.surface, unselectedTextColor = colors.secondary, unselectedIconColor = colors.secondary))
                }
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (tab) {
                0 -> Column(Modifier.fillMaxSize().padding(horizontal = 22.dp)) {
                    var expanded by remember { mutableStateOf(false) }
                    Row(Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("我的书架", Modifier.weight(1f), fontSize = 26.sp, fontWeight = FontWeight.Bold, color = colors.text)
                        TextButton(onClick = { expanded = !expanded }) { Text(if (recentFirst) "最近阅读" else "按书名", color = colors.accent) }
                    }
                    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        DropdownMenuItem(text = { Text("最近阅读") }, onClick = { recentFirst = true; expanded = false })
                        DropdownMenuItem(text = { Text("按书名") }, onClick = { recentFirst = false; expanded = false })
                    }
                    OutlinedTextField(value = query, onValueChange = { query = it }, modifier = Modifier.fillMaxWidth(), placeholder = { Text("搜索书名") }, leadingIcon = { Icon(Icons.Default.Search, null) }, singleLine = true, shape = RoundedCornerShape(14.dp))
                    val recent = books.firstOrNull { it.lastReadAt > 0 }
                    if (recent != null && query.isBlank()) {
                        ContinueCard(recent, colors) { onOpen(recent.id) }
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("全部书籍", Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = colors.text)
                        Text("${filtered.size} 本 · 离线可读", fontSize = 12.sp, color = colors.secondary)
                    }
                    if (filtered.isEmpty()) EmptyLibrary { tab = 1 }
                    else LazyVerticalGrid(columns = GridCells.Fixed(2), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(24.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
                        items(filtered, key = { it.id }) { book -> BookItem(book, colors, onClick = { onOpen(book.id) }, onLongClick = { selected = book }) }
                    }
                }
                1 -> ImportScreen(colors, repo, importing, { importing = it }, { filePicker.launch(arrayOf("text/plain", "text/markdown", "text/*", "application/octet-stream")) }, { zipPicker.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) }, onChanged)
                2 -> SettingsScreen(settings, repo, books)
            }
            message?.let { text -> Snackbar(modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp), action = { TextButton(onClick = { message = null }) { Text("知道了") } }) { Text(text) } }
            if (importing) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.25f)), contentAlignment = Alignment.Center) { Surface(shape = RoundedCornerShape(16.dp)) { Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) { CircularProgressIndicator(); Spacer(Modifier.height(12.dp)); Text("正在流式解析并保存到本机…") } } }
        }
    }
    selected?.let { book ->
        ModalBottomSheet(onDismissRequest = { selected = null }) {
            Column(Modifier.padding(24.dp)) {
                Text(book.title, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text("${book.format} · ${book.chapters.size} 章 · ${book.bytes / 1024} KB", color = colors.secondary)
                if (book.missingImages.isNotEmpty()) Text("缺少 ${book.missingImages.size} 张本地图片", color = MaterialTheme.colorScheme.error)
                Button(onClick = { selected = null; onOpen(book.id) }, modifier = Modifier.fillMaxWidth().padding(top = 16.dp)) { Text("继续阅读") }
                OutlinedButton(onClick = { pendingDelete = book; selected = null }, modifier = Modifier.fillMaxWidth()) { Text("删除离线书籍", color = MaterialTheme.colorScheme.error) }
            }
        }
    }
    pendingDelete?.let { book ->
        AlertDialog(onDismissRequest = { pendingDelete = null }, title = { Text("删除《${book.title}》？") }, text = { Text("本机原文、图片与阅读进度将一并删除，此操作不可撤销。") }, confirmButton = { TextButton(onClick = { scope.launch { repo.delete(book); pendingDelete = null; onChanged() } }) { Text("删除", color = MaterialTheme.colorScheme.error) } }, dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("取消") } })
    }
}

@Composable
private fun BookItem(book: Book, colors: ReaderColors, onClick: () -> Unit, onLongClick: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(6.dp)).combinedClickable(onClick = onClick, onLongClick = onLongClick).padding(bottom = 4.dp)) {
        BookCover(book, colors, Modifier.fillMaxWidth().height(146.dp))
        Text(book.title, Modifier.padding(top = 8.dp).fillMaxWidth(), fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, color = colors.text)
        val state = if (book.missingImages.isNotEmpty()) "缺 ${book.missingImages.size} 张图" else if (book.lastReadAt > 0) "读到 ${(book.percent * 100).toInt()}%" else "已离线"
        Text(state, Modifier.padding(top = 3.dp), fontSize = 11.sp, color = colors.secondary)
    }
}

@Composable
fun BookCover(book: Book, colors: ReaderColors, modifier: Modifier = Modifier) {
    val palette = listOf(Color(0xFFD8E5DD), Color(0xFFEBD3C2), Color(0xFFCEDFE4), Color(0xFFE8DCA8))
    val bg = palette[(book.title.hashCode().and(Int.MAX_VALUE)) % palette.size]
    Box(modifier.clip(RoundedCornerShape(topStart = 5.dp, topEnd = 10.dp, bottomEnd = 10.dp, bottomStart = 5.dp)).background(bg)) {
        book.cover?.let { cover ->
            Image(painter = rememberAsyncImagePainter(File(book.dir, cover)), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } ?: Column(Modifier.padding(16.dp).fillMaxSize(), verticalArrangement = Arrangement.Center) {
            Text("阅页 · 本地藏书", fontSize = 9.sp, color = colors.accent, fontWeight = FontWeight.Bold)
            Text(book.title, Modifier.padding(top = 10.dp), fontFamily = androidx.compose.ui.text.font.FontFamily.Serif, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color(0xFF24362E), maxLines = 3, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.weight(1f))
            Text("YUEYE", fontSize = 9.sp, color = Color(0xFF50645A))
        }
        Box(Modifier.width(3.dp).fillMaxHeight().background(Color.Black.copy(alpha = 0.08f)))
    }
}

@Composable
private fun ContinueCard(book: Book, colors: ReaderColors, onOpen: () -> Unit) {
    Surface(shape = RoundedCornerShape(14.dp), color = colors.surface, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            BookCover(book, colors, Modifier.width(52.dp).height(74.dp))
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text("上次读到 · ${book.chapter.title}", fontSize = 11.sp, color = colors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(book.title, Modifier.padding(top = 5.dp), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = colors.text)
                Text("已读 ${(book.percent * 100).toInt()}% · 离线继续", Modifier.padding(top = 6.dp), fontSize = 11.sp, color = colors.secondary)
                LinearProgressIndicator(progress = { book.percent }, Modifier.fillMaxWidth().padding(top = 10.dp).height(4.dp), color = colors.accent, trackColor = colors.accent.copy(alpha = 0.15f))
            }
            IconButton(onClick = onOpen) { Icon(Icons.Default.PlayArrow, "继续阅读《${book.title}》", tint = colors.accent) }
        }
    }
}

@Composable
private fun EmptyLibrary(onImport: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 44.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Default.LibraryBooks, null, Modifier.size(52.dp), tint = MaterialTheme.colorScheme.primary)
        Text("书架还是空的", Modifier.padding(top = 16.dp), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Text("导入 TXT / Markdown，开始离线阅读", Modifier.padding(top = 8.dp), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
        Button(onClick = onImport, Modifier.padding(top = 20.dp)) { Text("导入第一本书") }
    }
}

@Composable
fun ImportScreen(colors: ReaderColors, repo: BookRepository, importing: Boolean, setImporting: (Boolean) -> Unit, onFile: () -> Unit, onZip: () -> Unit, onChanged: () -> Unit) {
    LazyColumn(Modifier.fillMaxSize().padding(22.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item { Text("导入", Modifier.padding(top = 20.dp, bottom = 8.dp), fontSize = 26.sp, fontWeight = FontWeight.Bold, color = colors.text) }
        item { Surface(shape = RoundedCornerShape(14.dp), color = colors.surface) { Column(Modifier.padding(20.dp)) { Text("从本机导入", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = colors.text); Text("使用系统文件选择器；原文与图片保存到应用私有空间，不申请全盘存储权限。", Modifier.padding(top = 8.dp), fontSize = 13.sp, color = colors.secondary) } } }
        item { ImportAction(Icons.Default.Description, "TXT / Markdown 单文件", "仅正文；相对路径图片请使用 ZIP 包", onFile, !importing) }
        item { ImportAction(Icons.Default.FolderZip, "ZIP 图片包", "正文放 ZIP 根目录，images 保持相对路径", onZip, !importing) }
        item { DriveImportSection(repo, onChanged, importing, setImporting) }
        item { Text("导入限制：正文/单文件不超过 12 MiB；ZIP 最多 5,000 项、解压后 512 MB；ZIP 根目录仅一个 TXT/Markdown 正文。导入后断网可读，缺失图片会明确标记。", fontSize = 12.sp, color = colors.secondary) }
    }
}

@Composable
private fun ImportAction(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String, onClick: () -> Unit, enabled: Boolean) {
    Surface(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick)) {
        Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f).padding(horizontal = 16.dp)) { Text(title, fontWeight = FontWeight.SemiBold); Text(subtitle, Modifier.padding(top = 4.dp), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)) }
            Icon(Icons.Default.ChevronRight, null)
        }
    }
}

@Composable
fun SettingsScreen(settings: ReaderSettings, repo: BookRepository, books: List<Book>) {
    val colors = colorsFor(settings.theme)
    var resetDialog by remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize().padding(22.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item { Text("设置", Modifier.padding(top = 20.dp, bottom = 8.dp), fontSize = 26.sp, fontWeight = FontWeight.Bold, color = colors.text) }
        item { Surface(shape = RoundedCornerShape(14.dp), color = colors.surface) { Column(Modifier.padding(20.dp)) {
            Text("阅读显示", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Stepper("字号", "${settings.fontSize}sp", { settings.font(-1) }, { settings.font(1) }, settings.fontSize <= 14, settings.fontSize >= 30)
            Stepper("行距", "%.1f".format(settings.lineSpacing), { settings.spacing(-0.1f) }, { settings.spacing(0.1f) }, settings.lineSpacing <= 1.3f, settings.lineSpacing >= 2.5f)
            Text("主题", Modifier.padding(top = 12.dp), fontWeight = FontWeight.Medium)
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ThemeMode.entries.forEach { mode -> FilterChip(selected = settings.theme == mode, onClick = { settings.updateTheme(mode) }, label = { Text(when (mode) { ThemeMode.DAY -> "日间"; ThemeMode.EYE -> "护眼"; ThemeMode.NIGHT -> "夜间" }) }, modifier = Modifier.weight(1f)) }
            }
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text("屏幕常亮"); Text("仅在阅读界面保持点亮", fontSize = 12.sp, color = colors.secondary) }; Switch(settings.keepAwake, { settings.setAwake(it) }) }
        } } }
        item { Surface(shape = RoundedCornerShape(14.dp), color = colors.surface) { Column(Modifier.padding(20.dp)) { Text("本地数据", fontSize = 18.sp, fontWeight = FontWeight.SemiBold); Text("${books.size} 本离线书籍 · ${books.sumOf { it.bytes } / 1024 / 1024} MB", Modifier.padding(top = 8.dp), color = colors.secondary); Text("阅读位置与设置保存在本机，不跨设备同步。", Modifier.padding(top = 8.dp), fontSize = 12.sp, color = colors.secondary) } } }
        item { OutlinedButton(onClick = { resetDialog = true }, modifier = Modifier.fillMaxWidth()) { Text("恢复默认显示设置") } }
        item { Text("阅页 MVP 0.1.0 · 包名 com.yueye.reader", Modifier.padding(bottom = 24.dp), fontSize = 12.sp, color = colors.secondary) }
    }
    if (resetDialog) AlertDialog(onDismissRequest = { resetDialog = false }, title = { Text("恢复默认显示？") }, text = { Text("不会删除书籍或进度。") }, confirmButton = { TextButton(onClick = { settings.reset(); resetDialog = false }) { Text("恢复") } }, dismissButton = { TextButton(onClick = { resetDialog = false }) { Text("取消") } })
}

@Composable
private fun Stepper(label: String, value: String, minus: () -> Unit, plus: () -> Unit, minusEnabled: Boolean, plusEnabled: Boolean) {
    Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        FilledTonalIconButton(onClick = minus, enabled = minusEnabled) { Icon(Icons.Default.Remove, "减小$label") }
        Text(value, Modifier.width(64.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        FilledTonalIconButton(onClick = plus, enabled = plusEnabled) { Icon(Icons.Default.Add, "增大$label") }
    }
}
