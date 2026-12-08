package com.yueye.reader.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yueye.reader.data.BookRepository
import com.yueye.reader.data.importDocumentFolder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Google Drive access uses Android's system document provider through SAF.
 * No Google account, OAuth client, client secret or broad storage permission is used.
 */
@Composable
fun DriveImportSection(repo: BookRepository, onChanged: () -> Unit, importing: Boolean, setImporting: (Boolean) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var importingFolder by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) scope.launch {
            importingFolder = true
            setImporting(true)
            status = "正在通过系统文件提供方读取并保存到本机…"
            try {
                val book = importDocumentFolder(context, repo, uri)
                status = "已导入《${book.title}》" + if (book.missingImages.isEmpty()) "" else "，缺少 ${book.missingImages.size} 张图片（已标记）"
                onChanged()
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                status = t.message ?: "导入失败，请检查 Drive 是否已安装并登录后重试"
            } finally {
                importingFolder = false
                setImporting(false)
            }
        }
    }

    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
        Column(Modifier.fillMaxWidth().padding(20.dp)) {
            Text("Google Drive / 系统文件夹", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Text("打开安卓系统文件选择器，选择 Drive 中的小说文件夹。只授权选中的文件夹，不需要 Google Cloud OAuth；导入后整本离线可读。", Modifier.padding(top = 8.dp), fontSize = 13.sp)
            Text("文件夹根目录需恰有一个 TXT/Markdown 正文，图片保留 images/ 等相对路径。若选择器中没有 Drive，请先在手机上安装并登录 Google Drive。", Modifier.padding(top = 8.dp), fontSize = 12.sp)
            Row(
                Modifier.fillMaxWidth().clickable(enabled = !importing && !importingFolder) {
                    status = null
                    folderPicker.launch(null)
                }.padding(vertical = 16.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
            ) {
                androidx.compose.material3.Icon(Icons.Default.Folder, null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.primary)
                Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
                    Text("从 Drive/系统选择文件夹", fontWeight = FontWeight.SemiBold)
                    Text("正文 + 相对路径图片 · 通过系统提供方授权", Modifier.padding(top = 4.dp), fontSize = 12.sp)
                }
                Icon(Icons.Default.ChevronRight, null)
            }
            status?.let { Text(it, fontSize = 12.sp, color = if (it.startsWith("已导入")) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)) }
            if (importingFolder) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 12.dp))
        }
    }
}
