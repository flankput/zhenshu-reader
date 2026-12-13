package com.yueye.reader.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.yueye.reader.data.*
import com.yueye.reader.online.*
import kotlinx.coroutines.*

@Composable
internal fun FindDetail(state: FindState, books: List<Book>, sites: List<WebSiteBookmark>, shelves: List<BookShelf>,
                        browser: (String) -> Unit, open: (String) -> Unit) {
    val source = state.group.getOrNull(state.source) ?: return
    var attempt by remember { mutableIntStateOf(0) }
    key(source.url, attempt) {
        var detail by remember { mutableStateOf(state.loadedDetail?.takeIf {
            attempt == 0 && state.detailEpoch == Sites.session() && it.book.url == source.url
        }) }
        var error by remember { mutableStateOf("") }
        val epoch = remember { Sites.session() }
        LaunchedEffect(Unit) {
            if (detail != null) return@LaunchedEffect
            try {
                val found = Sites.detail(source.url)
                ensureActive()
                check(source.title.isBlank() || (source.title == found.book.title &&
                    (source.author.isBlank() || source.author == found.book.author))) { "来源信息有变化，请重新搜索" }
                state.loadedDetail = found
                state.detailEpoch = epoch
                detail = found
            } catch (e: Exception) { error = e.message ?: "暂时无法读取" }
        }
        val info = detail
        if (info == null) {
            if (error.isBlank()) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                TextButton(onClick = { browser(source.url) }) { Text("书籍原页") }
            } else {
                Text(error)
                Row {
                    TextButton(onClick = { attempt++ }) { Text("重试") }
                    TextButton(onClick = { browser(source.url) }) { Text("书籍原页") }
                }
            }
        } else {
        val b = info.book
        val same = remember(books, b) { books.filter { it.title == b.title } }
        val matches = remember(same, info) { same.filter { it.aligns(info) } }
        val existing = books.find { it.online?.origin == b.url }
        val default = sites.firstOrNull { it.enabled && extractDisplayHost(it.url) == extractDisplayHost(b.url) }?.defaultShelf.orEmpty()
        var chosen by remember { mutableStateOf(suggestedShelves(b.title, books, default, shelves)) }
        var selected by remember { mutableStateOf(info.volumes) }
        var mobile by remember { mutableStateOf(false) }
        var preview by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(false) }
        var expand by remember { mutableStateOf(false) }
        var confirm by remember { mutableStateOf<Book?>(null) }
        var append by remember { mutableStateOf<Book?>(null) }
        val scope = rememberCoroutineScope()
        fun work(block: suspend () -> Unit) {
            if (busy) return
            busy = true
            error = ""
            scope.launch {
                try {
                    check(epoch == Sites.session()) { "请刷新详情，重新确认当前账号" }
                    block()
                } catch (e: Exception) { error = e.message ?: "操作失败" }
                finally { busy = false }
            }
        }
        fun enqueue(target: String = "") {
            work {
                Downloads.txt(b, orderedVolumes(selected), chosen, state.publicCopy, mobile, target)
                state.queue()
            }
        }
        val rememberedPreview = remember(preview) { preview.lines() }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    if (b.cover.isNotBlank()) AsyncImage(b.cover, "封面", Modifier.size(76.dp, 108.dp))
                    Column {
                        Text(b.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(b.author.ifBlank { "未知作者" })
                        Muted("${info.chapters.size} 章 · 最新 ${info.chapters.last().title}")
                        TextButton(onClick = { browser(source.url) }) { Text("书籍原页") }
                    }
                }
                if (b.intro.isNotBlank()) Text(b.intro, Modifier.clickable { expand = !expand },
                    maxLines = if (expand) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis)
            }
            if (state.group.size > 1) itemsIndexed(state.group) { index, item ->
                FilterChip(index == state.source, { state.source = index }, {
                    Text(extractDisplayHost(item.url) + " · " + item.latest, maxLines = 2)
                })
            }
            item {
                Text("预计书单", fontWeight = FontWeight.SemiBold)
                ShelfChoices(shelves, chosen) { chosen = it }
                if (same.isNotEmpty()) Muted("书架已有同名书。相同内容跳过，不同内容默认另存。")
            }
            items(same) { local ->
                Muted("${local.author.ifBlank { "作者未知" }} · ${local.chapters.firstOrNull()?.title} — ${local.chapters.lastOrNull()?.title}")
                if (local.online == null && !local.customChapterOrder && local.format == "TXT" &&
                    local.author.isNotBlank() && local.author == b.author && selected.isNotEmpty()) {
                    TextButton(onClick = { append = local }) { Text("手动追加所选连续新章") }
                }
            }
            item {
                HorizontalDivider()
                Text("TXT 下载", Modifier.padding(top = 10.dp), fontWeight = FontWeight.SemiBold)
                if (info.volumes.isEmpty()) Muted(info.downloadIssue.ifBlank { "网站未提供可验证的 TXT" })
            }
            items(info.volumes) { part ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(part in selected, { selected = if (it) selected + part else selected - part })
                    Text(part.title)
                }
            }
            if (info.volumes.isNotEmpty()) item {
                Option("另存原文件到手机「下载」", state.publicCopy) { state.publicCopy = it; state.save() }
                Muted("内部数据随卸载清除。原文件不含阅读进度与笔记。")
                Option("本次允许移动网络", mobile) { mobile = it }
                val valid = runCatching { orderedVolumes(selected) }
                valid.exceptionOrNull()?.message?.let { Muted(it) }
                Button({ enqueue() }, Modifier.fillMaxWidth(), enabled = !busy && valid.isSuccess) { Text("下载入架") }
            }
            item {
                HorizontalDivider()
                Text("在线追更 · 目录预览", Modifier.padding(top = 12.dp), fontWeight = FontWeight.SemiBold)
                info.chapters.take(4).forEach { Muted(it.title) }
                if (info.chapters.size > 4) Muted("… " + info.chapters.last().title)
                if (existing != null) {
                    Button({ open(existing.id) }, Modifier.fillMaxWidth()) { Text("继续阅读") }
                    OutlinedButton({ state.open("追更管理", existing.id) }, Modifier.fillMaxWidth()) { Text("检查更新与离线") }
                } else if (preview.isBlank()) {
                    OutlinedButton({ work { preview = Sites.chapter(info.chapters.first()) } }, Modifier.fillMaxWidth(), enabled = !busy) {
                        Text("预览首章")
                    }
                } else {
                    Button({ work { open(Online.follow(info, preview, chosen, epoch)) } }, Modifier.fillMaxWidth(), enabled = !busy) {
                        Text("确认单独入架并追更")
                    }
                    matches.forEach { local ->
                        OutlinedButton({ confirm = local }, Modifier.fillMaxWidth()) { Text("关联本地版 · ${local.chapters.size} 章") }
                    }
                    if (same.isNotEmpty() && matches.isEmpty()) Muted("无法确认同作者及目录完整对应，仅支持独立入架。")
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            if (preview.isNotBlank()) items(rememberedPreview) { Text(it) }
        }
        val target = confirm ?: append
        if (target != null) AlertDialog(onDismissRequest = { confirm = null; append = null },
            title = { Text(if (confirm != null) "确认关联本地书？" else "确认手动追加？") },
            text = { Text("《${target.title}》 · ${target.author} · ${target.chapters.last().title}\n" +
                if (confirm != null) "本地章节和标注不变，新增内容单独存放。关联后目录锁定。" else
                    "仅接受可确认连续的新章。原书目录或标注无法保持时将停止。") },
            confirmButton = { TextButton(onClick = {
                if (confirm == null) enqueue(target.id) else work { open(Online.follow(info, preview, chosen, epoch, target.id)) }
                confirm = null; append = null
            }) { Text("确认") } })
        if (error.isNotEmpty()) AlertDialog(onDismissRequest = { error = "" }, text = { Text(error) },
            confirmButton = { TextButton(onClick = { attempt++ }) { Text("刷新详情") } },
            dismissButton = { TextButton(onClick = { error = ""; browser(source.url) }) { Text("书籍原页") } })
        }
    }
}

@Composable
internal fun ArticlePreview(url: String, shelves: List<BookShelf>, browser: (String) -> Unit, open: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var chosen by remember { mutableStateOf(emptyList<String>()) }
    var attempt by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf("") }
    var content by remember { mutableStateOf<Pair<String, String>?>(null) }
    var busy by remember { mutableStateOf(false) }
    val epoch = remember(attempt) { Sites.session() }
    LaunchedEffect(url, attempt) {
        error = ""; content = null
        runCatching { Sites.preview(url) }.onSuccess { content = it }.onFailure { error = it.message ?: "正文无法确认" }
    }
    if (error.isNotBlank()) {
        Text(error)
        Row {
            TextButton(onClick = { attempt++ }) { Text("重试") }
            TextButton(onClick = { browser(url) }) { Text("浏览原页") }
        }
    } else if (content == null) LinearProgressIndicator()
    else content?.let { (title, body) ->
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Text(title, style = MaterialTheme.typography.titleLarge)
                Muted("仅保存本页，请检查章节、广告与结尾是否完整。")
                ShelfChoices(shelves, chosen) { chosen = it }
            }
            items(body.lines()) { Text(it) }
            item {
                Button(onClick = {
                    busy = true
                    scope.launch {
                        runCatching { Online.article(title, url.substringBefore('?').substringBefore('#'), body, chosen, epoch) }
                            .onSuccess(open).onFailure { error = it.message ?: "入架失败" }
                        busy = false
                    }
                }, enabled = !busy) { Text("确认完整，存为单篇") }
            }
        }
    }
}
