package com.yueye.reader.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yueye.reader.data.Book
import com.yueye.reader.online.*
import kotlinx.coroutines.*

@Composable
internal fun FollowList(state: FindState, books: List<Book>, browser: (String) -> Unit, open: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val messages = remember { mutableStateMapOf<String, String>() }
    val active = remember { mutableStateMapOf<String, Job>() }
    val prefs = androidx.compose.ui.platform.LocalContext.current.getSharedPreferences("web-reading",0)
    val cache = state.page == "缓存管理"
    val list = books.filter { it.online != null && (state.selectedId.isEmpty() || it.id == state.selectedId) }
    var batch by remember { mutableStateOf(false) }
    fun run(book: Book, task: suspend () -> String) {
        if (active.containsKey(book.id)) return
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try { messages[book.id] = task() }
            catch (cancel: CancellationException) { messages[book.id] = "已停止"; throw cancel }
            catch (e: Exception) { messages[book.id] = e.message ?: "请重试" }
            finally { active.remove(book.id) }
        }
        active[book.id] = job
        job.start()
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (list.isEmpty()) item { Text("还没有在线书籍") }
        if (!cache && state.selectedId.isBlank() && list.any { it.online?.following == true }) item {
            Button(enabled = !batch && active.isEmpty(), onClick = {
                batch = true
                scope.launch {
                    try {
                        for (book in list.filter { it.online?.following == true }) {
                            ensureActive()
                            messages[book.id] = "正在检查…"
                            messages[book.id] = runCatching { Online.checkUpdate(book) }.getOrElse { it.message ?: "检查失败" }
                        }
                    } finally { batch = false }
                }
            }) { Text(if (batch) "逐本检查中…" else "检查全部更新") }
        }
        items(list, key = { it.id }) { b ->
            val m = requireNotNull(b.online)
            var expanded by remember { mutableStateOf(state.selectedId.isNotEmpty()) }
            val available = !active.containsKey(b.id) && !batch
            Column {
                HorizontalDivider()
                Text(b.title, Modifier.padding(top = 12.dp), fontWeight = FontWeight.Bold)
                Muted(m.badge + " · 已缓存 ${m.saved.size - m.offline.size} · 已离线 ${m.offline.size} · 共 ${m.entries.size} 章" +
                    if (m.following) "" else " · 已停更")
                if (runCatching { prefs.getBoolean("login:" + webOrigin(m.origin),false) }.getOrDefault(false)) Muted("需要登录 · 请打开原页验证")
                if (!m.reliable) Muted("目录尚未确认，可从网页继续阅读")
                if (m.pendingFrom >= 0) Muted("新增章节待核验")
                if (m.conflict.isNotEmpty()) Text(m.conflict, color = MaterialTheme.colorScheme.error)
                if (m.origin.isEmpty()) {
                    if (m.local > 0) TextButton(onClick = { open(b.id) }) { Text("阅读原书") }
                    return@Column
                }
                messages[b.id]?.let { Text(it) }
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    TextButton(onClick = { open(b.id) }) { Text("阅读") }
                    if (m.following && !cache) TextButton(enabled = available, onClick = {
                        run(b) { Online.checkUpdate(b) }
                    }) { Text("检查更新") }
                    TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "收起" else "离线与管理") }
                    TextButton(onClick = { browser(m.origin) }) { Text("原页") }
                    if (m.added > 0) TextButton(onClick = { run(b) { Online.manage(b.id) } }) { Text("清除新章标记") }
                }
                active[b.id]?.let { work ->
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    TextButton(onClick = { work.cancel() }) { Text("停止操作") }
                }
                if (expanded || cache) {
                    if ((m.following || m.rendered) && m.reliable && m.conflict.isBlank() && !cache) OfflineRange(b, state)
                    if (m.following && !cache && m.saved.isNotEmpty()) TextButton(enabled = available, onClick = {
                        run(b) { Online.checkUpdate(b, true) }
                    }) { Text("联网逐章核对已保存的 " + m.saved.size + " 章") }
                    Muted("清理仅移除临时章节，保留本地原书、离线章节、标注和当前进度。")
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        TextButton(enabled = available && m.saved.size > m.offline.size, onClick = {
                            run(b) { Online.manage(b.id, clear = true) }
                        }) { Text("清理临时缓存") }
                        TextButton(enabled = available && m.saved.isNotEmpty(), onClick = {
                            run(b) { Online.copySaved(b); "已保存在线章节副本，不含标注" }
                        }) { Text("另存已存章节") }
                        if (!cache && m.reliable) TextButton(enabled = available, onClick = {
                            run(b) { Online.manage(b.id, !m.following) }
                        }) { Text(if (m.following) "停止追更" else "恢复追更") }
                    }
                }
            }
        }
    }
}

@Composable
private fun OfflineRange(b: Book, state: FindState) {
    val m = requireNotNull(b.online)
    val start = maxOf(b.chapterIndex, m.local).coerceAtMost(m.entries.lastIndex) + 1
    var from by remember { mutableStateOf(start.toString()) }
    var to by remember { mutableStateOf(minOf(start + 9, m.entries.size).toString()) }
    var mobile by remember { mutableStateOf(false) }
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        listOf(1, 10, 50, 100, 0).forEach { n ->
            TextButton(onClick = {
                val first = if (n==0) m.local+1 else if(n==1) start else maxOf(m.local+1,b.chapterIndex+2)
                from = first.toString()
                to = if (n == 0) m.entries.size.toString() else minOf(first + n - 1, m.entries.size).toString()
            }) { Text(if (n == 0) "全部在线章" else if (n == 1) "当前章" else "接下来 $n 章") }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(from, { from = it.take(7) }, Modifier.weight(1f), label = { Text("起始章") }, singleLine = true)
        OutlinedTextField(to, { to = it.take(7) }, Modifier.weight(1f), label = { Text("结束章") }, singleLine = true)
    }
    Option("本次允许移动网络", mobile) { mobile = it }
    val a = from.toIntOrNull() ?: 0
    val z = to.toIntOrNull() ?: 0
    Button(enabled = a > m.local && z in a..m.entries.size, onClick = {
        Downloads.offline(b.id, b.title, m.origin, a - 1 until z, mobile)
        state.queue()
    }) { Text("保存离线章节") }
}
