package com.yueye.reader.online

import android.content.ContentResolver
import android.content.ContentValues
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import java.io.File

internal fun DownloadTask.suggestedName(): String {
    val part = parts[exported]
    val title = book.title.replace(Regex("""[\\/:*?"<>|\p{Cc}]"""), "_")
        .trim(' ', '.').take(50).ifBlank { "枕书" }
    return title + "（" + part.first + "-" + part.last + "）.txt"
}

internal fun DownloadTask.original(dir: File): File {
    val source = File(dir, parts[exported].number.toString() + ".txt")
    if (!source.isFile || downloadSha(source) != hashes[exported]) {
        throw DownloadProblem("已入架，另存原件损坏，请重新下载")
    }
    return source
}

internal fun writeOriginal(
    resolver: ContentResolver, uri: Uri, source: File, valid: () -> Boolean
) {
    if (!valid() || uri.scheme != ContentResolver.SCHEME_CONTENT) throw DownloadProblem("另存已中止")
    val out = resolver.openOutputStream(uri, "wt") ?: throw DownloadProblem("无法打开保存位置")
    out.use { to ->
        source.inputStream().use { input ->
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n == -1) break
                if (!valid()) throw DownloadProblem("另存已中止")
                to.write(buffer, 0, n)
            }
        }
    }
}

/** 在公开文件可见前记录 URI。发布后即使进程终止，也能识别已完成的分卷。 */
@RequiresApi(29)
internal suspend fun exportOriginal(
    resolver: ContentResolver, dir: File, task: DownloadTask,
    valid: () -> Boolean, checkpoint: suspend (String) -> Unit
) {
    val content = MediaStore.Downloads.EXTERNAL_CONTENT_URI
    val pending = MediaStore.Downloads.IS_PENDING
    val source = task.original(dir)
    val saved = task.pendingUri.takeIf { it.startsWith("$content/") }?.let(Uri::parse)
    if (saved != null) {
        val published = resolver.query(saved, arrayOf(pending), null, null, null)?.use {
            if (it.moveToFirst()) it.getInt(0) == 0 else null
        }
        if (published == true) return
        if (published == false) resolver.delete(saved, null, null)
    }
    if (!valid()) throw DownloadProblem("已停止另存")
    val uri = resolver.insert(content, ContentValues().apply {
        put(MediaStore.Downloads.DISPLAY_NAME, task.suggestedName())
        put(MediaStore.Downloads.MIME_TYPE, "text/plain")
        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/枕书")
        put(pending, 1)
    }) ?: throw DownloadProblem("无法在下载目录内创建文件")
    try {
        checkpoint(uri.toString())
        writeOriginal(resolver, uri, source, valid)
        if (!valid()) throw DownloadProblem("已停止另存")
        check(resolver.update(uri, ContentValues().apply { put(pending, 0) }, null, null) == 1)
    } catch (failure: Exception) {
        runCatching { resolver.delete(uri, null, null) }
        throw failure
    }
}
