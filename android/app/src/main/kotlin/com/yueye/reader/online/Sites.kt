package com.yueye.reader.online

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.nodes.Document
import java.io.File
import java.net.URI

data class SiteSearchPage(val books: List<SiteBook>, val next: Int? = null)

internal interface SiteAdapter {
    val host: String
    fun searchUrl(query: String, page: Int): String
    fun results(document: Document, query: String, page: Int): SiteSearchPage
    suspend fun detail(url: String, fetch: suspend (String) -> Document): SiteDetail
    suspend fun catalog(url: String, fetch: suspend (String) -> Document): SiteDetail
    suspend fun chapter(ref: SiteChapter, fetch: suspend (String) -> Document): String
    fun verifyVolume(volume: SiteVolume, file: File)
    fun normalize(file: File, book: SiteBook, part: SiteVolume, output: java.io.Writer?, valid: () -> Boolean)
}

object Sites {
    private val adapters = listOf<SiteAdapter>(Sudugu).associateBy { it.host }
    private var preferences: SharedPreferences? = null
    @Volatile private var epoch = 0L

    @Synchronized
    fun init(context: Context) {
        if (preferences != null) return
        val store = context.applicationContext.getSharedPreferences("site_session", Context.MODE_PRIVATE)
        epoch = store.getLong("epoch", 0L)
        if (epoch == 0L) {
            epoch = System.currentTimeMillis()
            store.edit { putLong("epoch", epoch) }
        }
        preferences = store
    }

    @Synchronized
    fun invalidate() {
        epoch = maxOf(epoch + 1L, System.currentTimeMillis())
        preferences?.edit { putLong("epoch", epoch) }
    }

    fun session(): Long = epoch

    private fun adapter(url: String): SiteAdapter? {
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        if (uri.rawUserInfo != null || !uri.scheme.equals("https", true) ||
            (uri.port != -1 && uri.port != 443)) return null
        return adapters[uri.host?.lowercase() ?: return null]
    }

    private fun requireAdapter(url: String) = adapter(url)
        ?: throw SiteVerificationException("该网址暂未适配，请在网站中浏览")

    fun supports(url: String) = adapter(url) != null

    fun group(books: List<SiteBook>): List<List<SiteBook>> {
        val groups = linkedMapOf<Pair<String, String>, MutableList<SiteBook>>()
        return buildList {
            books.distinctBy { it.url }.forEach { book ->
                val key = book.title.trim() to book.author.trim()
                if (listOf(key.first, key.second).any { it.isBlank() || it in setOf("未知", "未知作者", "佚名", "匿名") }) {
                    add(listOf(book))
                } else {
                    groups.getOrPut(key) { mutableListOf<SiteBook>().also { add(it) } }.add(book)
                }
            }
        }
    }

    suspend fun search(siteUrl: String, query: String) = searchPage(siteUrl, query, 1).books

    suspend fun searchPage(
        siteUrl: String, query: String, page: Int = 1, allowed: suspend () -> Boolean = { true }
    ): SiteSearchPage = withSite(siteUrl) { a, http ->
        val key = query.trim()
        require(key.length in 1..120 && page > 0) { "请输入 1 至 120 个字符的书名或作者" }
        a.results(http.html(a.searchUrl(key, page), allowed), key, page)
    }

    suspend fun catalog(url: String) = withSite(url) { a, http ->
        a.catalog(url) { target -> http.html(target) }
    }
    suspend fun detail(url: String) = withSite(url) { a, http -> a.detail(url) { http.html(it) } }

    suspend fun chapter(chapter: SiteChapter) = withSite(chapter.url) { a, http -> a.chapter(chapter) { http.html(it) } }

    suspend fun download(volume: SiteVolume, file: File) = withSite(volume.url) { a, http ->
        http.download(volume, file) { a.verifyVolume(volume, it) }
    }

    fun normalize(
        file: File, book: SiteBook, part: SiteVolume, output: java.io.Writer? = null,
        valid: () -> Boolean = { true }
    ) = requireAdapter(book.url).normalize(file, book, part, output, valid)

    /** 未适配站点只识别用户打开的这一页。已适配站点仍须校验所有分页。 */
    suspend fun preview(url: String): Pair<String, String> = withContext(Dispatchers.IO) {
        val http = SiteHttp(url, session())
        val document = http.html(url)
        val preview = when (adapter(url)) {
            Sudugu -> {
                val ref = Sudugu.currentChapter(document)
                ref.title to Sudugu.chapter(ref) { if (it == ref.url) document else http.html(it) }
            }
            else -> genericArticle(document)
        }
        http.ensureValid()
        preview
    }

    private suspend fun <T> withSite(url: String, block: suspend (SiteAdapter, SiteHttp) -> T): T {
        val a = requireAdapter(url)
        val http = SiteHttp("https://${a.host}", session())
        return withContext(Dispatchers.IO) {
            val value = block(a, http)
            http.ensureValid()
            value
        }
    }
}

internal fun genericArticle(doc: Document): Pair<String, String> {
    if (doc.select("link[rel=next],a[rel=next],.pagination,.pager").isNotEmpty() ||
        doc.select("a,button").any { it.text() in setOf("上一页", "上页", "下一页", "下页", "继续阅读", "展开全文", "阅读全文") } ||
        doc.text().contains("本章未完")) {
        throw SiteVerificationException("检测到分页，不能确认当前章节完整，请打开原页")
    }
    val title = doc.selectFirst("h1")?.text().orEmpty().ifBlank { doc.title() }
    doc.select("script,style,noscript,aside,nav,header,footer,form,iframe,button,h1,.ad,.ads,.recommend,.related,.comment,[hidden],[aria-hidden=true],[style*=display:none]").remove()
    val body = doc.select("article,main,#content,#chaptercontent,.content,.chapter-content,.read-content,.article-content")
        .filter { node -> node.select("a").text().length * 8 < node.text().length }
        .maxByOrNull { it.select("p").size * 10000L + it.text().length }
        ?: throw SiteVerificationException("没有识别到可靠正文，请打开原页")
    body.select("p,div,li,blockquote").forEach { it.appendText("\n") }
    val text = body.wholeText().lineSequence().map { it.trim() }.filter { it.isNotBlank() }.joinToString("\n")
    if (title.isBlank() || text.length !in 100..500_000 || text.contains('\uFFFD')) {
        throw SiteVerificationException("无法确认正文完整，请打开原页")
    }
    return title.take(200) to text
}
