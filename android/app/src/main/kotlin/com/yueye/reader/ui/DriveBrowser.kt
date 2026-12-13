package com.yueye.reader.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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

    val styleState = LocalAppearanceStyle.current
    Surface(
        shape = cardShape(styleState.buttonStyle),
        color = styleState.palette.surface,
        border = BorderStroke(1.dp, styleState.palette.line),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 54.dp)
                    .clickable(enabled = !importing && !importingFolder) {
                        status = null
                        folderPicker.launch(null)
                    }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AppIcon(AppIconToken.FOLDER, null, size = 22.dp, tint = styleState.palette.accent)
                Text(
                    "Google Drive / 系统文件夹",
                    modifier = Modifier.weight(1f).padding(horizontal = 14.dp),
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = styleState.palette.text,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                AppIcon(AppIconToken.CHEVRON_RIGHT, null, size = 18.dp, tint = styleState.palette.secondary)
            }
            if (status != null || importingFolder) {
                Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
                    status?.let {
                        Text(
                            it,
                            fontSize = 12.sp,
                            color = if (it.startsWith("已导入")) styleState.palette.accent else styleState.palette.secondary
                        )
                    }
                    if (importingFolder) {
                        LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = if (status != null) 8.dp else 0.dp))
                    }
                }
            }
        }
    }
}
