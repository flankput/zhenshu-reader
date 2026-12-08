package com.yueye.reader.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import com.yueye.reader.core.BookParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * Imports a user-selected document tree without any Google account setup.
 * Google Drive appears in the system document picker as a provider; Drive itself
 * grants access only to the selected tree. No token or broad storage permission
 * is used. Relative paths inside the selected folder are preserved.
 */
suspend fun importDocumentFolder(context: Context, repository: BookRepository, treeUri: Uri): Book = withContext(Dispatchers.IO) {
    runCatching { context.contentResolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    val tree = DocumentFile.fromTreeUri(context, treeUri) ?: error("无法读取所选文件夹")
    require(tree.isDirectory) { "请选择一个小说文件夹" }
    val staging = File(context.cacheDir, "imports/${UUID.randomUUID()}")
    check(staging.mkdirs()) { "无法创建导入临时目录" }
    try {
        var body: DocumentFile? = null
        var total = 0L
        var entries = 0
        val rootPath = File(staging.canonicalPath).path + File.separator

        fun visit(directory: DocumentFile, relative: String) {
            for (entry in directory.listFiles()) {
                entries++
                require(entries <= 5000) { "文件夹项目超过 5000 个，请分批导入" }
                val name = entry.name ?: continue
                require(name != "." && name != ".." && !name.contains('/') && !name.contains('\\') && !name.contains('\u0000')) { "文件夹含非法名称：$name" }
                val path = if (relative.isBlank()) name else "$relative/$name"
                if (entry.isDirectory) {
                    visit(entry, path)
                    continue
                }
                if (!entry.isFile) continue
                require(entry.length() <= BookParser.MAX_BODY_BYTES) { "文件夹中的单个文件不能超过 12 MiB：$path" }
                val output = File(staging, path)
                require(output.canonicalPath.startsWith(rootPath)) { "非法文件夹路径：$path" }
                output.parentFile?.mkdirs()
                context.contentResolver.openInputStream(entry.uri)?.use { input -> output.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    var fileBytes = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        fileBytes += count
                        total += count
                        require(fileBytes <= BookParser.MAX_BODY_BYTES) { "文件夹中的单个文件不能超过 12 MiB：$path" }
                        require(total <= 512L * 1024 * 1024) { "文件夹解压后超过 512 MB 限制" }
                        out.write(buffer, 0, count)
                    }
                } } ?: error("无法读取：$path")
                if (relative.isBlank() && (name.endsWith(".txt", true) || name.endsWith(".md", true) || name.endsWith(".markdown", true))) {
                    require(body == null) { "根目录必须且只能包含一个 TXT/Markdown 正文；图片请放在 images 等子目录" }
                    body = entry
                }
            }
        }

        visit(tree, "")
        val source = body ?: error("文件夹根目录未找到 TXT/Markdown 正文；请保持图片在相对子目录")
        val sourceName = source.name ?: source.uri.lastPathSegment ?: "未命名.txt"
        val sourceFile = File(staging, sourceName)
        require(sourceFile.isFile) { "正文读取失败，请重新选择文件夹" }
        val parsed = sourceFile.inputStream().use { BookParser.parse(it, sourceName, tree.name?.takeIf { it.isNotBlank() } ?: sourceName.substringBeforeLast('.'), staging) }
        repository.commit(staging, parsed, tree.name?.takeIf { it.isNotBlank() } ?: sourceName.substringBeforeLast('.'), if (sourceName.endsWith(".md", true) || sourceName.endsWith(".markdown", true)) "MARKDOWN" else "TXT", "tree:$treeUri", bodyName = sourceName)
    } catch (failure: Throwable) {
        withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) { staging.deleteRecursively() }
        throw failure
    }
}
