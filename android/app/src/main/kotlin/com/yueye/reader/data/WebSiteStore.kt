package com.yueye.reader.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/**
 * 常用找书网站收藏条目（纯本地无账号，持久化于 filesDir/web_bookmarks.json）。
 */
data class WebSiteBookmark(
    val id: String,
    val name: String,
    val url: String,
    val note: String = "",
    val pinnedAt: Long = 0L,
    val sortOrder: Int = 0,
    val createdAt: Long = 0L,
    val updatedAt: Long = createdAt,
    val enabled: Boolean = false,
    val defaultShelf: String = ""
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("name", name)
        .put("url", url)
        .put("note", note)
        .put("pinnedAt", pinnedAt)
        .put("sortOrder", sortOrder)
        .put("createdAt", createdAt)
        .put("updatedAt", updatedAt)
        .put("enabled", enabled)
        .put("defaultShelf", defaultShelf)

    companion object {
        fun fromJson(obj: JSONObject): WebSiteBookmark? {
            val normalizedUrl = normalizeBookmarkUrl(obj.optString("url")) ?: return null
            val createdAt = obj.optLong("createdAt", 0L)
            return WebSiteBookmark(
                id = obj.optString("id").ifBlank { UUID.randomUUID().toString().replace("-", "").take(12) },
                name = obj.optString("name").trim().ifBlank { extractDisplayHost(normalizedUrl) },
                url = normalizedUrl,
                note = obj.optString("note").trim(),
                pinnedAt = obj.optLong("pinnedAt", 0L).coerceAtLeast(0L),
                sortOrder = obj.optInt("sortOrder", 0),
                createdAt = createdAt,
                updatedAt = obj.optLong("updatedAt", createdAt),
                enabled = obj.optBoolean("enabled", false),
                defaultShelf = obj.optString("defaultShelf")
            )
        }
    }
}

/**
 * 内置 WebView 导航安全分级：
 * - ALLOW_IN_WEBVIEW：仅放行 http / https；
 * - BLOCK_EXTERNAL_SCHEME：拦截 intent://、market:// 等第三方应用外跳，需用户二次确认；
 * - BLOCK_UNSAFE：严格拦截 javascript:、file:、content:、data: 等危险或非直链协议。
 */
enum class WebNavigationDecision {
    ALLOW_IN_WEBVIEW,
    BLOCK_EXTERNAL_SCHEME,
    BLOCK_UNSAFE
}

private val EXPLICIT_SCHEME_REGEX = Regex("""^([a-zA-Z][a-zA-Z0-9+.\-]*):""")
private val HOST_PORT_SUFFIX_REGEX = Regex("""^\d{1,5}(?:[/?#].*)?$""")
private val RFC5987_FILENAME_REGEX = Regex("""filename\*\s*=\s*(?:([^']*)'[^']*'([^;\r\n]+))""", RegexOption.IGNORE_CASE)
private val QUOTED_FILENAME_REGEX = Regex("""filename\s*=\s*"([^"\r\n]+)"""", RegexOption.IGNORE_CASE)
private val BARE_FILENAME_REGEX = Regex("""filename\s*=\s*([^;\r\n]+)""", RegexOption.IGNORE_CASE)
private val UNSAFE_WEB_SCHEMES = setOf(
    "javascript",
    "file",
    "content",
    "data",
    "vbscript",
    "about",
    "blob",
    "chrome",
    "chrome-extension"
)

/**
 * 规范化书签网址：
 * - 去首尾空白；
 * - 无协议头时自动补全 https://；
 * - 严格拒绝 javascript:、file:、content:、data:、intent: 等非 HTTP/HTTPS 协议；
 * - 校验合法主机名（禁止控制字符、空白或空 Host）。
 */
fun normalizeBookmarkUrl(raw: String): String? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null
    if (trimmed.any { it.isWhitespace() || it.code < 0x20 }) return null

    val schemeMatch = EXPLICIT_SCHEME_REGEX.find(trimmed)
    val candidate = if (schemeMatch != null) {
        val scheme = schemeMatch.groupValues[1].lowercase()
        val rest = trimmed.substring(schemeMatch.range.last + 1)
        val isImplicitHostPort = !rest.startsWith("//") &&
            (scheme == "localhost" || scheme.contains('.')) &&
            HOST_PORT_SUFFIX_REGEX.matches(rest)
        when {
            isImplicitHostPort -> "https://$trimmed"
            scheme == "http" || scheme == "https" -> {
                if (!rest.startsWith("//")) return null
                "$scheme:$rest"
            }
            else -> return null
        }
    } else {
        if (trimmed.startsWith("//")) return null
        "https://$trimmed"
    }

    val uri = runCatching { URI(candidate) }.getOrNull() ?: return null
    if (uri.rawUserInfo != null) return null
    val scheme = uri.scheme?.lowercase() ?: return null
    if (scheme != "http" && scheme != "https") return null
    val host = uri.host?.trim().orEmpty()
    if (host.isEmpty()) return null
    val validHost = host.equals("localhost", ignoreCase = true) ||
        host.contains('.') ||
        host.startsWith("[")
    if (!validHost) return null
    return uri.toASCIIString()
}

/**
 * 提取用于顶栏与列表展示的域名（纯 JVM 实现，不依赖 android.net.Uri）。
 */
fun extractDisplayHost(url: String): String {
    val trimmed = url.trim()
    if (trimmed.isEmpty()) return ""
    val parsed = runCatching { URI(trimmed) }.getOrNull()
    val host = parsed?.host?.trim().orEmpty()
    if (host.isNotEmpty()) return host
    return trimmed
        .removePrefix("https://")
        .removePrefix("http://")
        .substringBefore('/')
        .substringBefore('?')
        .substringBefore('#')
}

/**
 * 判断 WebView 导航目标的放行策略。
 */
fun classifyWebNavigationUrl(url: String): WebNavigationDecision {
    val trimmed = url.trim()
    if (trimmed.isEmpty()) return WebNavigationDecision.BLOCK_UNSAFE
    val match = EXPLICIT_SCHEME_REGEX.find(trimmed) ?: return WebNavigationDecision.BLOCK_UNSAFE
    val scheme = match.groupValues[1].lowercase()
    return when {
        scheme == "http" || scheme == "https" -> WebNavigationDecision.ALLOW_IN_WEBVIEW
        scheme in UNSAFE_WEB_SCHEMES -> WebNavigationDecision.BLOCK_UNSAFE
        else -> WebNavigationDecision.BLOCK_EXTERNAL_SCHEME
    }
}

/**
 * 从 HTTP Content-Disposition 响应头解析真实文件名，优先支持 RFC 5987 (`filename*=UTF-8''...`)，
 * 避免 Android 原生 `URLUtil.guessFileName` 忽略 UTF-8 中文编码文件名。
 */
fun extractContentDispositionFileName(contentDisposition: String?): String? {
    val raw = contentDisposition?.trim().orEmpty()
    if (raw.isEmpty()) return null
    RFC5987_FILENAME_REGEX.find(raw)?.let { m ->
        val charsetName = m.groupValues[1].trim().ifBlank { "UTF-8" }
        val encoded = m.groupValues[2].trim().trim('"')
        val decoded = runCatching {
            val charset = runCatching { java.nio.charset.Charset.forName(charsetName) }.getOrDefault(Charsets.UTF_8)
            java.net.URLDecoder.decode(encoded.replace("+", "%2B"), charset.name())
        }.getOrNull()?.trim()
        if (!decoded.isNullOrBlank()) return decoded
    }
    QUOTED_FILENAME_REGEX.find(raw)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
    BARE_FILENAME_REGEX.find(raw)?.groupValues?.getOrNull(1)?.trim()?.trim('"')?.takeIf { it.isNotEmpty() }?.let { return it }
    return null
}

/**
 * 清洗下载文件名，移除路径分隔符与非法字符，保证安全写入系统 Download 目录。
 */
fun sanitizeDownloadFileName(raw: String, fallbackPrefix: String = "book"): String {
    val base = raw.substringAfterLast('/').substringAfterLast('\\')
    val cleaned = base
        .replace(Regex("""[\\/:*?"<>|\r\n\u0000-\u001F]+"""), "_")
        .trim()
        .trim('.')
    return cleaned.ifBlank { "${fallbackPrefix}_${System.currentTimeMillis()}.txt" }.take(120)
}

/**
 * 常用找书网站排序规则：置顶优先（按 pinnedAt 降序），其余按 sortOrder 升序、创建时间升序。
 */
fun sortWebSiteBookmarks(list: List<WebSiteBookmark>): List<WebSiteBookmark> {
    val pinned = list.filter { it.pinnedAt > 0L }
        .sortedWith(compareByDescending<WebSiteBookmark> { it.pinnedAt }.thenBy { it.sortOrder }.thenBy { it.createdAt })
    val unpinned = list.filter { it.pinnedAt <= 0L }
        .sortedWith(compareBy<WebSiteBookmark> { it.sortOrder }.thenBy { it.createdAt })
    return pinned + unpinned
}

private fun canonicalUrlDedupeKey(normalizedUrl: String): String {
    val uri = runCatching { URI(normalizedUrl) }.getOrNull() ?: return normalizedUrl.lowercase()
    val scheme = uri.scheme?.lowercase().orEmpty()
    val host = uri.host?.lowercase().orEmpty()
    val portPart = if (uri.port > 0 && !((scheme == "http" && uri.port == 80) || (scheme == "https" && uri.port == 443))) {
        ":${uri.port}"
    } else ""
    val path = (uri.rawPath ?: "").let { p -> if (p == "/") "" else p.trimEnd('/') }
    val query = uri.rawQuery?.let { "?$it" }.orEmpty()
    return "$scheme://$host$portPart$path$query"
}

/**
 * 导出整洁 JSON 备份文本（不含隐私或账号数据）。
 */
fun exportBookmarksJson(list: List<WebSiteBookmark>, exportedAt: Long = System.currentTimeMillis()): String {
    val sorted = sortWebSiteBookmarks(list)
    val arr = JSONArray()
    sorted.forEach {
        val uri = URI(it.url)
        val safe = URI(uri.scheme, null, uri.host, uri.port, uri.path, null, null)
        arr.put(it.copy(url = safe.toASCIIString(), enabled = false).toJson())
    }
    return JSONObject()
        .put("version", 1)
        .put("exportedAt", exportedAt)
        .put("bookmarks", arr)
        .toString(2)
}

/**
 * 导入恢复 JSON 备份，按规范化 URL 自动去重合并，返回（合并后列表, 新增条数）。
 * 支持 `{ "bookmarks": [...] }` 对象格式与直接 `[...]` 数组格式。
 */
fun importBookmarksJson(
    existing: List<WebSiteBookmark>,
    rawJson: String,
    now: Long = System.currentTimeMillis()
): Pair<List<WebSiteBookmark>, Int> {
    val trimmed = rawJson.trim()
    require(trimmed.isNotEmpty()) { "导入内容不能为空" }
    val arr: JSONArray = when {
        trimmed.startsWith("[") -> runCatching { JSONArray(trimmed) }.getOrNull()
        trimmed.startsWith("{") -> runCatching { JSONObject(trimmed).optJSONArray("bookmarks") }.getOrNull()
        else -> null
    } ?: throw IllegalArgumentException("JSON 格式无效，请粘贴枕书导出的网站备份 JSON")

    val seenKeys = existing.mapTo(HashSet(existing.size)) { canonicalUrlDedupeKey(it.url) }
    val existingIds = existing.mapTo(HashSet(existing.size)) { it.id }
    var nextOrder = (existing.maxOfOrNull { it.sortOrder } ?: -1) + 1
    val merged = existing.toMutableList()
    var added = 0

    for (i in 0 until arr.length()) {
        val obj = arr.optJSONObject(i) ?: continue
        val parsed = WebSiteBookmark.fromJson(obj) ?: continue
        val dedupeKey = canonicalUrlDedupeKey(parsed.url)
        if (!seenKeys.add(dedupeKey)) continue
        val safeId = if (parsed.id in existingIds) {
            UUID.randomUUID().toString().replace("-", "").take(12)
        } else {
            parsed.id
        }
        existingIds += safeId
        val created = parsed.createdAt.takeIf { it > 0L } ?: (now + added)
        merged += parsed.copy(
            id = safeId, enabled = false,
            sortOrder = nextOrder++,
            createdAt = created,
            updatedAt = parsed.updatedAt.takeIf { it > 0L } ?: created
        )
        added++
    }
    return sortWebSiteBookmarks(merged) to added
}

/**
 * 常用找书网站本地仓储（filesDir/web_bookmarks.json，原子写持久化）。
 */
class WebSiteRepository private constructor(
    private val fileProvider: () -> File
) {
    private val io = Dispatchers.IO

    constructor(context: Context) : this({ File(context.applicationContext.filesDir, FILE_NAME) })

    internal constructor(file: File) : this({ file })

    private fun loadLocked(): List<WebSiteBookmark> {
        val file = fileProvider()
        val backup = File(file.parentFile, file.name + ".bak")
        if (!file.isFile && backup.isFile) Files.move(backup.toPath(), file.toPath())
        if (!file.isFile) return emptyList()
        return runCatching {
            val root = JSONObject(file.readText())
            val arr = root.optJSONArray("bookmarks") ?: return emptyList()
            val list = (0 until arr.length()).mapNotNull { idx ->
                arr.optJSONObject(idx)?.let { WebSiteBookmark.fromJson(it) }
            }
            sortWebSiteBookmarks(list)
        }.getOrDefault(emptyList())
    }

    private fun saveLocked(list: List<WebSiteBookmark>) {
        val file = fileProvider()
        file.parentFile?.mkdirs()
        if (file.isFile && file.length() > 0) {
            // 无法解析的旧收藏不可被一次新增或恢复操作静默覆盖。
            val stored = JSONObject(file.readText()).getJSONArray("bookmarks")
            require(stored.length() == loadLocked().size) { "旧收藏有异常，已保留原件" }
        }
        val sorted = sortWebSiteBookmarks(list)
        val root = JSONObject()
            .put("version", 1)
            .put("bookmarks", JSONArray().apply { sorted.forEach { put(it.toJson()) } })
        val temp = File(file.parentFile, file.name + ".tmp")
        temp.writeText(root.toString())
        try {
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: IOException) {
            val backup = File(file.parentFile, file.name + ".bak")
            if (file.exists()) Files.move(file.toPath(), backup.toPath(), StandardCopyOption.REPLACE_EXISTING)
            try {
                Files.move(temp.toPath(), file.toPath())
            } catch (failure: Throwable) {
                if (backup.exists()) backup.copyTo(file, overwrite = true)
                throw failure
            }
            backup.delete()
        }
    }

    suspend fun loadAll(): List<WebSiteBookmark> = withContext(io) {
        synchronized(WebSiteRepository::class.java) { loadLocked() }
    }

    suspend fun add(
        name: String,
        rawUrl: String,
        note: String = "",
        now: Long = System.currentTimeMillis()
    ): WebSiteBookmark = withContext(io) {
        synchronized(WebSiteRepository::class.java) {
            val normalizedUrl = normalizeBookmarkUrl(rawUrl)
                ?: throw IllegalArgumentException("请输入有效的 http/https 网址")
            val current = loadLocked()
            val newKey = canonicalUrlDedupeKey(normalizedUrl)
            require(current.none { canonicalUrlDedupeKey(it.url) == newKey }) { "该网址已在常用网站列表中" }
            val cleanName = name.trim().ifBlank { extractDisplayHost(normalizedUrl) }
            val nextOrder = (current.maxOfOrNull { it.sortOrder } ?: -1) + 1
            val created = WebSiteBookmark(
                id = UUID.randomUUID().toString().replace("-", "").take(12),
                name = cleanName.take(40),
                url = normalizedUrl,
                note = note.trim().take(80),
                pinnedAt = 0L,
                sortOrder = nextOrder,
                createdAt = now,
                updatedAt = now
            )
            saveLocked(current + created)
            created
        }
    }

    suspend fun update(
        id: String,
        name: String,
        rawUrl: String,
        note: String = "",
        now: Long = System.currentTimeMillis()
    ): List<WebSiteBookmark> = withContext(io) {
        synchronized(WebSiteRepository::class.java) {
            val normalizedUrl = normalizeBookmarkUrl(rawUrl)
                ?: throw IllegalArgumentException("请输入有效的 http/https 网址")
            val current = loadLocked()
            require(current.any { it.id == id }) { "网站条目不存在" }
            val newKey = canonicalUrlDedupeKey(normalizedUrl)
            require(current.none { it.id != id && canonicalUrlDedupeKey(it.url) == newKey }) { "已存在相同网址的收藏" }
            val cleanName = name.trim().ifBlank { extractDisplayHost(normalizedUrl) }
            val next = current.map { item ->
                if (item.id == id) {
                    item.copy(
                        name = cleanName.take(40),
                        url = normalizedUrl,
                        enabled = item.enabled && item.url == normalizedUrl,
                        note = note.trim().take(80),
                        updatedAt = now
                    )
                } else item
            }
            saveLocked(next)
            sortWebSiteBookmarks(next)
        }
    }

    suspend fun remapShelf(old: String, name: String) = withContext(io) {
        synchronized(WebSiteRepository::class.java) {
            val sites = loadLocked()
            if (sites.any { it.defaultShelf == old }) saveLocked(sites.map {
                if (it.defaultShelf == old) it.copy(defaultShelf = name) else it
            })
        }
    }

    suspend fun configure(site: WebSiteBookmark, enabled: Boolean, shelf: String) = withContext(io) {
        synchronized(WebSiteRepository::class.java) {
            val all = loadLocked()
            check(all.any { it.id == site.id && it.url == site.url }) { "收藏已变化，请重试" }
            saveLocked(all.map { if (it.id == site.id) it.copy(enabled = enabled, defaultShelf = shelf) else it })
        }
    }

    suspend fun delete(id: String): List<WebSiteBookmark> = withContext(io) {
        synchronized(WebSiteRepository::class.java) {
            val next = loadLocked().filterNot { it.id == id }
            saveLocked(next)
            next
        }
    }

    suspend fun togglePin(id: String, now: Long = System.currentTimeMillis()): List<WebSiteBookmark> = withContext(io) {
        synchronized(WebSiteRepository::class.java) {
            val current = loadLocked()
            val nextPinStamp = maxOf(now.coerceAtLeast(1L), (current.maxOfOrNull { it.pinnedAt } ?: 0L) + 1L)
            val next = current.map { item ->
                if (item.id == id) {
                    item.copy(
                        pinnedAt = if (item.pinnedAt > 0L) 0L else nextPinStamp,
                        updatedAt = now
                    )
                } else item
            }
            val sorted = sortWebSiteBookmarks(next)
            saveLocked(sorted)
            sorted
        }
    }

    /**
     * 在同分组（置顶组内或未置顶组内）上移/下移排序，保证排序立即落盘。
     */
    suspend fun move(id: String, delta: Int, now: Long = System.currentTimeMillis()): List<WebSiteBookmark> = withContext(io) {
        synchronized(WebSiteRepository::class.java) {
            val sorted = loadLocked().toMutableList()
            val idx = sorted.indexOfFirst { it.id == id }
            if (idx < 0) return@synchronized sorted
            val targetIdx = (idx + delta).coerceIn(0, sorted.lastIndex)
            if (targetIdx == idx) return@synchronized sorted
            val moving = sorted[idx]
            val neighbor = sorted[targetIdx]
            // 仅在同置顶状态内交换，避免跨过置顶分区造成错乱
            if ((moving.pinnedAt > 0L) != (neighbor.pinnedAt > 0L)) return@synchronized sorted
            sorted.removeAt(idx)
            sorted.add(targetIdx, moving)
            val reindexed = if (moving.pinnedAt > 0L) {
                val pinnedItems = sorted.filter { it.pinnedAt > 0L }
                val basePin = maxOf(now, pinnedItems.maxOfOrNull { it.pinnedAt } ?: now) + pinnedItems.size
                var pinCursor = basePin
                sorted.mapIndexed { pos, item ->
                    if (item.pinnedAt > 0L) {
                        item.copy(pinnedAt = pinCursor--, sortOrder = pos, updatedAt = now)
                    } else {
                        item.copy(sortOrder = pos)
                    }
                }
            } else {
                sorted.mapIndexed { pos, item ->
                    item.copy(sortOrder = pos, updatedAt = if (item.id == id) now else item.updatedAt)
                }
            }
            val finalSorted = sortWebSiteBookmarks(reindexed)
            saveLocked(finalSorted)
            finalSorted
        }
    }

    suspend fun exportToJson(): String = withContext(io) {
        synchronized(WebSiteRepository::class.java) { exportBookmarksJson(loadLocked()) }
    }

    suspend fun importFromJson(rawJson: String, now: Long = System.currentTimeMillis(), availableShelves: List<String>? = null): Pair<List<WebSiteBookmark>, Int> = withContext(io) {
        synchronized(WebSiteRepository::class.java) {
            val current = loadLocked()
            val (incoming, added) = importBookmarksJson(current, rawJson, now)
            val known = current.map { it.id }.toSet()
            val merged = incoming.map { site ->
                if (site.id !in known && availableShelves != null &&
                    availableShelves.count { it == site.defaultShelf } != 1) site.copy(defaultShelf = "") else site
            }
            if (added > 0) saveLocked(merged)
            merged to added
        }
    }

    companion object {
        const val FILE_NAME = "web_bookmarks.json"
    }
}
