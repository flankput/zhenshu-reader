package com.yueye.reader.online

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DownloadList(onOpen: (String) -> Unit, onBrowser: (String) -> Unit) {
    val tasks by Downloads.tasks.collectAsState()
    val warning by Downloads.warning.collectAsState()
    var saving by rememberSaveable { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) {
        if (it != null) Downloads.saveSelected(saving, it)
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (warning.isNotEmpty()) item {
            TextButton(onClick = { Downloads.warning.value = "" }) { Text(warning) }
        }
        if (tasks.isEmpty()) item { Text("还没有下载任务") }
        items(tasks, key = { it.id }) { t ->
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(t.book.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text("${t.state.label} · 第 ${t.range.first}–${t.range.last} 章 · ${t.done}/${t.total}" +
                    if (t.txt) " 卷" else " 章", style = MaterialTheme.typography.bodySmall)
                LinearProgressIndicator(progress = { t.done.toFloat() / t.total }, modifier = Modifier.fillMaxWidth())
                if (t.reason.isNotBlank()) Text(t.reason, style = MaterialTheme.typography.bodyMedium)
                FlowRow(Modifier.fillMaxWidth()) {
                    if (t.bookId.isNotEmpty()) TextButton(onClick = { onOpen(t.bookId) }) { Text("开始阅读") }
                    when {
                        t.complete -> Unit
                        t.state == DownloadStatus.EXPORT && t.session == Sites.session() ->
                            TextButton(onClick = { saving = t.id; picker.launch(t.suggestedName()) }) { Text("选择保存位置") }
                        t.runnable -> TextButton(onClick = { Downloads.pause(t.id) }) { Text("暂停") }
                        else -> TextButton(onClick = { Downloads.resume(t.id, t.mobile) }) { Text("确认并重试") }
                    }
                    if (!t.mobile && !t.complete && t.state != DownloadStatus.RUNNING && !t.needsExport)
                        TextButton(onClick = { Downloads.resume(t.id, true) }) { Text("允许本次用流量") }
                    if (!t.complete) TextButton(onClick = { onBrowser(t.book.url) }) { Text("原页验证") }
                    TextButton(onClick = { Downloads.cancel(t.id) }) { Text(if (t.complete) "移除记录" else "取消") }
                }
                HorizontalDivider()
            }
        }
    }
}
