package com.yueye.reader.online

import android.webkit.CookieManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest
import java.util.Base64
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/** 后台仅 Wi-Fi 任务把每一次分页请求都固定到已选网络，避免默认网络切换时偷跑流量。 */
internal class DownloadRoute(val network: android.net.Network) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<DownloadRoute>
}

/** 每次操作只允许访问一个来源。所有跳转交回浏览器处理，不在日志或错误中回显地址。 */
internal class SiteHttp(origin: String, private val epoch: Long) {
    private val scope = checkedUri(origin)

    suspend fun ensureValid() {
        currentCoroutineContext().ensureActive()
        if (epoch != Sites.session()) throw SiteVerificationException("网页登录状态已变化，请重新确认")
    }

    suspend fun html(url: String, allowed: suspend () -> Boolean = { true }): Document = request(url, allowed) { connection ->
        val mime = connection.contentType.orEmpty().substringBefore(';').trim().lowercase()
        if (mime != "text/html" && mime != "application/xhtml+xml") {
            throw SiteVerificationException("网站未返回网页，请打开原页确认")
        }
        val bytes = ByteArrayOutputStream()
        transfer(connection, bytes, 2 * 1024 * 1024)
        val doc = Jsoup.parse(bytes.toByteArray().inputStream(), null, url)
        if (doc.select("input[type=password],input[name*=captcha],iframe[src*=captcha]").isNotEmpty() ||
            challenge.containsMatchIn(doc.title()) || challenge.containsMatchIn(doc.body().text().take(300))) {
            throw SiteVerificationException("需要登录或完成验证，请打开原页后重试")
        }
        doc
    }

    suspend fun download(volume: SiteVolume, file: File, verify: (File) -> Unit) {
        request(volume.url) { connection ->
            val mime = connection.contentType.orEmpty().substringBefore(';').trim().lowercase()
            val disposition = connection.getHeaderField("Content-Disposition").orEmpty()
            if (!validTxtResponse(mime, disposition)) throw SiteVerificationException("网站未返回 TXT 文件，请打开原页确认")
            val dir = file.absoluteFile.parentFile ?: throw IOException("下载目录不可用")
            if (dir.usableSpace < connection.contentLengthLong.coerceAtLeast(0L) + RESERVE) throw IOException("存储空间不足，请清理后重试")
            val temp = File.createTempFile("site-", ".tmp", dir)
            try {
                temp.outputStream().use { output ->
                    transfer(connection, output, 12 * 1024 * 1024, dir)
                    output.fd.sync()
                }
                verify(temp)
                ensureValid()
                if (file.exists() || !temp.renameTo(file)) throw IOException("未能保存分卷，请检查空间并重试")
            } finally {
                temp.delete()
            }
        }
    }

    private suspend fun transfer(connection: HttpURLConnection, output: OutputStream, limit: Int, dir: File? = null) {
        val expected = connection.contentLengthLong
        if (expected > limit) throw IOException("文件超过 " + limit / 1024 / 1024 + " MiB 安全限制")
        val sha = MessageDigest.getInstance("SHA-256")
        val md5 = connection.getHeaderField("Content-MD5")?.let { MessageDigest.getInstance("MD5") }
        var size = 0L
        connection.inputStream.use { input ->
            val buffer = ByteArray(32768)
            while (true) {
                ensureValid()
                val n = input.read(buffer)
                if (n < 0) break
                if (dir != null && dir.usableSpace < RESERVE + n) throw IOException("存储空间不足，请清理后重试")
                size += n
                if (size > limit) throw IOException("网站响应超过大小限制")
                output.write(buffer, 0, n)
                sha.update(buffer, 0, n)
                md5?.update(buffer, 0, n)
            }
        }
        if (size == 0L || (expected >= 0 && size != expected)) throw IOException("文件不完整，请重试")
        verifyDigest(sha.digest(), md5?.digest(), connection::getHeaderField)
    }

    private suspend fun <T> request(
        url: String, allowed: suspend () -> Boolean = { true }, read: suspend (HttpURLConnection) -> T
    ): T {
        val uri = checkedUri(url)
        if (!sameOrigin(scope, uri)) throw SiteVerificationException("网址来源不一致，请打开原页确认")
        return permits.withPermit {
            throttle.withLock {
                val now = System.nanoTime()
                delay((450L - (now - lastStarted) / 1_000_000).coerceAtLeast(0))
                lastStarted = System.nanoTime()
            }
            ensureValid()
            val route = currentCoroutineContext()[DownloadRoute]
            val connection = try {
                (route?.network?.openConnection(uri.toURL()) ?: uri.toURL().openConnection()) as HttpURLConnection
            } catch (_: IOException) {
                throw IOException("选定的网络不可用，请稍后重试")
            }
            try {
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                connection.connectTimeout = 12_000
                connection.readTimeout = 20_000
                connection.setRequestProperty("Accept-Encoding", "identity")
                val cookie = cookies(url)
                if (!cookie.isNullOrBlank()) connection.setRequestProperty("Cookie", cookie)
                // 即使请求已排队，用户关闭参与搜索后也不能再发出关键字。
                if (!allowed()) throw SiteVerificationException("搜索授权已取消")
                ensureValid()
                when (val code = connection.responseCode) {
                    200 -> Unit
                    401, 403, 429, in 300..399 -> throw SiteVerificationException("网站要求跳转或验证（HTTP $code），请在原页确认")
                    else -> throw IOException("网站返回 HTTP $code，请稍后重试")
                }
                val value = read(connection)
                ensureValid()
                if (cookies(url) != cookie) throw SiteVerificationException("网页登录状态已变化，请重新确认")
                value
            } catch (e: CancellationException) {
                throw e
            } catch (e: SiteVerificationException) {
                throw e
            } catch (e: Exception) {
                ensureValid()
                val message = e.message.orEmpty()
                when {
                    e is IOException && message.startsWith("网站返回 HTTP ") -> throw e
                    e is IOException && message in safeErrors -> throw e
                    message.contains("ENOSPC") -> throw IOException("存储空间不足，请清理后重试")
                    else -> throw IOException("网页访问失败，请检查网络或打开原页后重试")
                }
            } finally {
                connection.disconnect()
            }
        }
    }

    private fun cookies(url: String): String? {
        if (scope.scheme != "https" || scope.port !in setOf(-1, 443)) return null
        return CookieManager.getInstance()?.getCookie(url)
    }

    companion object {
        private const val RESERVE = 4L * 1024 * 1024
        private val permits = Semaphore(2)
        private val throttle = Mutex()
        private var lastStarted = System.nanoTime() - 500_000_000L
        private val challenge = Regex("请输入验证码|安全验证|人机验证|请先登录|登录后阅读|请订阅后阅读|访问过于频繁|just a moment|verify you are human", RegexOption.IGNORE_CASE)
        private val safeErrors = setOf(
            "文件不完整，请重试", "网页摘要不符，请重试", "网站响应超过大小限制", "存储空间不足，请清理后重试",
            "未能保存分卷，请检查空间并重试", "文件超过 12 MiB 安全限制", "文件超过 2 MiB 安全限制"
        )
    }
}

internal fun checkedUri(raw: String): URI {
    val url = runCatching { URI(raw) }.getOrNull()
    if (url == null || url.host.isNullOrBlank() || url.rawUserInfo != null ||
        url.scheme !in setOf("https", "http") || raw.length > 4096 || url.port !in -1..65535) {
        throw SiteVerificationException("网址无效，请重新选择网站")
    }
    return url
}

internal fun sameOrigin(a: URI, b: URI) = a.scheme == b.scheme && a.host.equals(b.host, true) &&
    a.toURL().let { if (it.port < 0) it.defaultPort else it.port } == b.toURL().let { if (it.port < 0) it.defaultPort else it.port }

internal fun validTxtResponse(mime: String, disposition: String): Boolean {
    if (mime != "application/octet-stream" && mime != "text/plain") return false
    return disposition.isBlank() && mime == "text/plain" ||
        Regex("""(?i)(?:^|;)\s*filename\*?\s*=\s*"?[^";]+\.txt"?\s*(;|$)""").containsMatchIn(disposition)
}

internal fun verifyDigest(sha: ByteArray, md5: ByteArray?, header: (String) -> String?) {
    val hex by lazy { sha.joinToString("") { "%02x".format(it) } }
    fun reject(): Nothing = throw IOException("网页摘要不符，请重试")
    for (key in listOf("X-Checksum-Sha256", "X-SHA256")) {
        header(key)?.let { if (!it.trim().equals(hex, true)) reject() }
    }
    for (key in listOf("Digest", "Content-Digest")) {
        header(key)?.split(',')?.map { it.trim() }?.filter { it.substringBefore('=').trim().equals("sha-256", true) }?.forEach {
            if (it.substringAfter('=').trim(' ', ':', '"') != Base64.getEncoder().encodeToString(sha)) reject()
        }
    }
    if (md5 != null && header("Content-MD5")?.trim() != Base64.getEncoder().encodeToString(md5)) reject()
}
