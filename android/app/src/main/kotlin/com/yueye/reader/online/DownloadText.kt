package com.yueye.reader.online

import com.yueye.reader.core.BookParser
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.io.Writer
import java.nio.charset.CharacterCodingException
import java.security.MessageDigest

internal class DownloadProblem(message: String) : IOException(message)
internal class DownloadSpace : IOException("空间不足，请清理存储后重试")

internal fun checkDownloadSpace(available: Long, expected: Long) {
    if (available < expected + 8L * 1024 * 1024) throw DownloadSpace()
}

/** 仅按目录位置校验。作者有时重复章号或插入无编号的公告。 */
internal fun orderedVolumes(selected: List<SiteVolume>): List<SiteVolume> {
    val result = selected.sortedBy { it.number }
    require(result.isNotEmpty()) { "请选择要下载的分卷" }
    require(result.all { it.number > 0 } && result.distinctBy { it.url }.size == result.size) { "分卷链接重复或卷号无效" }
    require(result.all {
        it.first > 0 && it.last >= it.first && it.headings.size == it.last - it.first + 1 &&
            it.headings.none(String::isBlank)
    }) { "缺少可核对的目录，请刷新详情" }
    require(result.zipWithNext().all { (a, b) -> b.number == a.number + 1 && b.first == a.last + 1 }) {
        "分卷重复或不连续，请选择连续范围"
    }
    return result
}

internal fun downloadSha(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().buffered().use { input ->
        val buf = ByteArray(32 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            digest.update(buf, 0, n)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

private val numbered = Regex("""^(第\s*[0-9零〇一二三四五六七八九十百千万两]+\s*[章回卷篇])\s*[：:]?\s*(.*)$""")
internal fun normalizedTxtHeading(position: Int, title: String): String {
    val match = numbered.matchEntire(title) ?: return "第${position}篇 $title"
    return (match.groupValues[1] + " " + match.groupValues[2]).trimEnd()
}
private val html = Regex("""<\s*(?:!DOCTYPE|html|head|title|form|script|iframe|body|div|input|meta)\b""", RegexOption.IGNORE_CASE)
private val ad = Regex("""^(?:更新不易，)?(?:请记住我们|看无错完整本，请移步)[，\s]*速读谷(?:520)?\s*(?:https?://)?www\.sudugu520\.com/?$""")
private val whitespace = Regex("""[\s　]+""")
private fun key(value: String) = value.replace(whitespace, "")

/** 公共另存保留原件。仅将逐章比对、清除站点固定模板的正文交给本地导入器。 */
internal fun inspectVolume(
    file: File, book: SiteBook, part: SiteVolume, output: Writer? = null,
    valid: () -> Boolean = { true }
) {
    if (file.length() !in 1..BookParser.MAX_BODY_BYTES) throw DownloadProblem("分卷为空或超过 12 MiB")
    fun reject(message: String): Nothing = throw SiteVerificationException(message)
    var count = 0
    var hasBody = false
    var ended = false
    try {
        InputStreamReader(file.inputStream(), Charsets.UTF_8.newDecoder()).buffered().use { input ->
            val title = input.readLine()?.removePrefix("\uFEFF")?.trim()
            if (title != "《" + book.title + "》") reject("书名不一致或响应并非 TXT")
            val author = input.readLine()?.trim().orEmpty()
            if (!author.startsWith("作者：") || (book.author.isNotBlank() && key(author.substringAfter("：")) != key(book.author))) {
                reject("下载作者与详情不一致")
            }
            if (input.readLine()?.trim() != "来源：速读谷" ||
                input.readLine()?.trim()?.matches(Regex("""网址：https?://www\.sudugu520\.com/?""")) != true
            ) reject("文件来源无法确认")
            while (true) {
                val raw = input.readLine() ?: break
                if (!valid()) throw DownloadProblem("任务已中止")
                val line = raw.trim()
                if (line.isEmpty()) continue
                if (ended || line.length > 100_000 || html.containsMatchIn(line) ||
                    line.any { it == '\uFFFD' || (it.isISOControl() && it != '\t') } ||
                    line.startsWith("请输入验证码") || line.startsWith("请先登录") || line.startsWith("访问过于频繁")
                ) reject("文件内有验证提示、网页或异常内容")
                if (line.startsWith("更多精彩小说，请访问：速读谷 ") && line.contains("www.sudugu520.com")) {
                    ended = true
                    continue
                }
                if (line == "：" || ad.matches(line)) continue
                if (!raw.first().isWhitespace()) {
                    if (count > 0 && !hasBody) reject("章节正文为空，未入架")
                    val expected = part.headings.getOrNull(count) ?: reject("文件超出所选范围，请刷新目录")
                    if (key(expected) != key(line)) reject("目录第 " + (part.first + count) + " 项与文件不符，请刷新详情")
                    val heading = normalizedTxtHeading(part.first + count, line)
                    output?.write("$heading\n")
                    count++
                    hasBody = false
                } else {
                    if (count == 0) reject("正文缺少章名")
                    hasBody = true
                    output?.write("$raw\n")
                }
            }
        }
    } catch (_: CharacterCodingException) {
        reject("文字编码异常或文件损坏")
    }
    if (count == 0 || count != part.headings.size || !hasBody || !ended) reject("文件不完整，核对原网页后重试")
}

internal fun mergeDownloads(
    folder: File, book: SiteBook, selected: List<SiteVolume>, hashes: List<String>,
    valid: () -> Boolean
): File {
    val volumes = orderedVolumes(selected)
    require(hashes.size == volumes.size && hashes.distinct().size == hashes.size) { "分卷缺失或内容重复" }
    val originals = volumes.map { File(folder, it.number.toString() + ".txt") }
    val size = originals.sumOf { it.length() }
    if (size > BookParser.MAX_BODY_BYTES) throw DownloadProblem("合并超过单次导入的 12 MiB 限制，请缩小分卷范围")
    checkDownloadSpace(folder.usableSpace, size * 5)
    val target = File(folder, "merged.txt")
    target.bufferedWriter().use { out ->
        volumes.forEachIndexed { i, part ->
            if (downloadSha(originals[i]) != hashes[i]) throw DownloadProblem("已下载的文件校验未通过，请重试")
            Sites.normalize(originals[i], book, part, out, valid)
        }
    }
    return target
}
