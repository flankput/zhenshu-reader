package com.yueye.reader.online

import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.nio.charset.CodingErrorAction

/** 只取公开页面给出的入口。路径格式用于约束站内链接，不能据此生成书籍、分卷或章节。 */
internal object Sudugu : SiteAdapter {
    override val host = "www.sudugu520.com"
    private val root = "https://$host"
    private val bookPath = Regex("""/(\d+)/""")
    private val chapterPath = Regex("""/(\d+)/(\d+)(?:-(\d+))?\.html""")
    private val txtPath = Regex("""/txt/\?id=(\d+)&p=(\d+)""")
    private val txtName = Regex("""(.+)\((\d+)-(\d+)章\)\.txt""")

    private fun reject(message: String = "页面结构已变化，请打开原页确认"): Nothing =
        throw SiteVerificationException(message)

    private fun Element.link(): String {
        val url = absUrl("href").substringBefore('#')
        if (!url.startsWith("$root/")) reject("网页链接已离开原站，请在浏览器中确认")
        return url
    }

    override fun searchUrl(query: String, page: Int): String =
        "$root/i/sor.aspx?key=" + URLEncoder.encode(query, "UTF-8") + if (page == 1) "" else "&p=$page"

    override fun results(document: Document, query: String, page: Int): SiteSearchPage {
        val heading = document.selectFirst(".container > h2") ?: reject()
        if (!heading.text().startsWith("搜索") || heading.selectFirst("a")?.text() != query) reject()
        val books = document.select(".container > .item").map { item ->
            val url = item.selectFirst(".itemtxt h3 a")?.link() ?: reject()
            if (!bookPath.matches(url.removePrefix(root))) reject()
            metadata(item, url)
        }
        val pager = document.selectFirst(".container > .page") ?: reject()
        if (books.isEmpty() && pager.text() != "共0本小说") reject()
        val more = pager.select("a").any { it.text() == "下一页" && it.attr("href").endsWith("&p=" + (page + 1)) }
        return SiteSearchPage(books.distinctBy { it.url }, if (more) page + 1 else null)
    }

    private fun metadata(item: Element, url: String): SiteBook {
        val title = item.selectFirst(".itemtxt h1 a, .itemtxt h3 a")?.text()?.takeIf { it.length in 1..300 } ?: reject()
        val author = item.select(".itemtxt p a").firstOrNull { it.text().startsWith("作者：") }
            ?.text()?.removePrefix("作者：")?.trim().orEmpty()
        if (author.length > 160) reject()
        val cover = item.selectFirst("img")?.absUrl("src")?.takeIf { it.startsWith("$root/files/cover/") && '?' !in it }.orEmpty()
        return SiteBook(title, author, url, item.selectFirst(".itemtxt li a")?.text().orEmpty(), cover)
    }

    override suspend fun detail(url: String, fetch: suspend (String) -> Document) = read(url, true, fetch)
    override suspend fun catalog(url: String, fetch: suspend (String) -> Document) = read(url, false, fetch)

    private suspend fun read(url: String, includeDownloads: Boolean, fetch: suspend (String) -> Document): SiteDetail {
        val canonical = url.substringBefore('#')
        val id = bookPath.matchEntire(canonical.removePrefix(root))?.groupValues?.get(1)
            ?: reject("请打开书籍的全文目录")
        val doc = fetch(canonical)
        val item = doc.selectFirst(".container > .item") ?: reject()
        if (item.selectFirst("a")?.link() != canonical) reject()
        val book = metadata(item, canonical).copy(intro = doc.selectFirst(".op + .des")?.text().orEmpty().take(5000))
        val chapters = mutableListOf<SiteChapter>()
        val seen = hashSetOf<String>()
        val pages = doc.select("#pages #pageSelect option").size.coerceAtLeast(1)
        if (pages > 100) reject("目录页数过多，请在原页确认")
        var part = doc
        for (page in 1..pages) {
            val header = part.selectFirst(".container > .item") ?: reject()
            val info = metadata(header, canonical)
            if (header.selectFirst("a")?.link() != canonical || info.title != book.title ||
                info.author != book.author || header.selectFirst(".itemtxt li a")?.link() != item.selectFirst(".itemtxt li a")?.link())
                reject("翻页时书籍或最新章节发生变化，请刷新目录")
            val options = part.select("#pages #pageSelect option")
            if ((pages > 1 || options.isNotEmpty()) && (options.size != pages ||
                    options.filter { it.hasAttr("selected") }.singleOrNull() != options[page-1]))
                reject("目录页码不连续，请刷新目录")
            val rows = part.select("#list > ul > li")
            if (rows.isEmpty()) reject()
            for (row in rows) {
                val link = row.select("a").singleOrNull() ?: reject()
                val href = link.link()
                val parts = chapterPath.matchEntire(href.removePrefix(root))?.groupValues ?: reject()
                if (id != parts[1] || parts[3].isNotEmpty() || link.text().length !in 1..500 ||
                    !seen.add(href)) reject("目录存在重复或异常章节，已保留原书")
                chapters.add(SiteChapter(link.text(), href))
            }
            val links = part.select("#pages a").filter { it.text() == "下一页" }
            if (page < pages) {
                val next = links.singleOrNull()?.link() ?: reject("缺少下一页目录")
                if (next != canonical + "p-" + (page + 1) + ".html") reject("目录翻页地址异常")
                part = fetch(next)
            } else if (links.isNotEmpty()) reject("目录末页尚未确认")
        }
        if (item.selectFirst(".itemtxt li a")?.link() != chapters.last().url ||
            doc.selectFirst(".op a")?.link() != chapters.first().url) {
            reject("目录不完整或存在重复章节，已保留原书")
        }
        // 下载页不可用时，完整的在线目录仍可正常阅读和追更。
        val online = SiteDetail(book, chapters, emptyList(), "原站没有提供 TXT 下载")
        if (!includeDownloads) return online
        val txt = doc.select(".op a").firstOrNull { it.text() == "TXT下载" } ?: return online
        return try {
            val link = txt.link()
            if (link != canonical + "txt.html") reject()
            val volumes = volumes(fetch(link), book, id, chapters)
            SiteDetail(book, chapters, volumes)
        } catch (e: IOException) {
            online.copy(downloadIssue = e.message ?: "下载页暂不可用")
        }
    }

    internal fun volumes(doc: Document, book: SiteBook, id: String, chapters: List<SiteChapter>): List<SiteVolume> {
        fun invalid(): Nothing = reject("下载分卷与目录不一致，请刷新或在原页确认")
        val copy = metadata(doc.selectFirst(".container > .item") ?: invalid(), book.url)
        if (copy.title != book.title || copy.author != book.author ||
            doc.selectFirst(".op a")?.link() != book.url) invalid()
        val list = doc.select("#list > ul > li").map { row ->
            val a = row.select("a").singleOrNull() ?: invalid()
            val name = txtName.matchEntire(a.text())?.groupValues ?: invalid()
            val link = a.link()
            val parts = txtPath.matchEntire(link.removePrefix(root))?.groupValues ?: invalid()
            val number = parts[2].toIntOrNull() ?: invalid()
            val first = name[2].toIntOrNull() ?: invalid()
            val last = name[3].toIntOrNull() ?: invalid()
            if (parts[1] != id || name[1] != book.title || first !in 1..last || last > chapters.size) invalid()
            SiteVolume(a.text(), link, number, first, last)
        }.sortedBy { it.number }
        // 校验整张清单后再切片，避免异常目录中大量重叠区间放大内存消耗。
        if (list.isEmpty() || list.first().first != 1 || list.last().last != chapters.size ||
            list.withIndex().any { (index, v) -> v.number != index + 1 } ||
            list.zipWithNext().any { (a, b) -> a.last + 1 != b.first }) invalid()
        return list.map { it.copy(headings = chapters.subList(it.first - 1, it.last).map { c -> c.title }) }
    }

    internal fun currentChapter(doc: Document): SiteChapter {
        val url = doc.location().substringBefore('#')
        val title = doc.selectFirst(".submenu h1")?.ownText()?.removePrefix(">")?.trim() ?: reject()
        if (chapterPath.matchEntire(url.removePrefix(root))?.groupValues?.get(3) != "") reject("请从该章首页开始识别")
        return SiteChapter(title, url)
    }

    override suspend fun chapter(ref: SiteChapter, fetch: suspend (String) -> Document): String {
        fun incomplete(): Nothing = reject("章节分页不完整或标题已变化，请打开原页确认")
        val identity = chapterPath.matchEntire(ref.url.removePrefix(root))?.groupValues ?: incomplete()
        val seen = HashSet<String>()
        val chunks = linkedSetOf<String>()
        var url = ref.url
        var previous = ""
        var chars = 0
        for (page in 1..64) {
            val parts = chapterPath.matchEntire(url.removePrefix(root))?.groupValues ?: incomplete()
            if (parts[1] != identity[1] || parts[2] != identity[2] ||
                parts[3] != (if (page == 1) "" else page.toString()) || !seen.add(url)) incomplete()
            val doc = fetch(url)
            val heading = doc.selectFirst(".submenu h1") ?: incomplete()
            val expected = if (page == 1) ref.title else ref.title + "($page)"
            if (heading.selectFirst("a")?.link() != root + "/" + identity[1] + "/" ||
                heading.ownText().removePrefix(">").trim() != expected) incomplete()
            val content = doc.select(".container > .con").singleOrNull() ?: incomplete()
            content.select("script,style,iframe,.ad,.ads,[hidden],.recommend").remove()
            if (content.ownText().isNotBlank() || content.children().any { it.tagName() != "p" } ||
                content.select("a,img,form,input").isNotEmpty()) incomplete()
            val text = content.children().map { it.wholeText().trim() }.filter { it.isNotEmpty() }.joinToString("\n")
            chars += text.length
            if (text.isBlank() || '\uFFFD' in text || chars > 500_000 || !chunks.add(text)) incomplete()
            val nav = doc.select(".container > .prenext").singleOrNull() ?: incomplete()
            val back = nav.select("a").filter { it.text() == "上一页" }
            if (page == 1 && back.isNotEmpty() || page > 1 && back.singleOrNull()?.link() != previous) incomplete()
            val forward = nav.select("a").singleOrNull { it.text() == "下一页" || it.text() == "下一章" } ?: incomplete()
            if (forward.text() == "下一章") {
                val next = forward.link().removePrefix(root)
                val nextParts = chapterPath.matchEntire(next)?.groupValues
                if (next != "/" + identity[1] + "/" &&
                    (nextParts == null || nextParts[1] != identity[1] || nextParts[2] == identity[2] || nextParts[3] != "")) incomplete()
                return chunks.joinToString("\n")
            }
            previous = url
            url = forward.link()
        }
        incomplete()
    }

    override fun normalize(file: File, book: SiteBook, part: SiteVolume, output: java.io.Writer?, valid: () -> Boolean) =
        inspectVolume(file, book, part, output, valid)

    override fun verifyVolume(volume: SiteVolume, file: File) {
        fun invalid(): Nothing = reject("TXT 书名、格式或结尾不符，请检查原页")
        val title = txtName.matchEntire(volume.title)?.groupValues?.get(1) ?: invalid()
        val decoder = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
        file.inputStream().use { stream ->
            val reader = java.io.InputStreamReader(stream, decoder).buffered()
            if (reader.readLine()?.removePrefix("\uFEFF") != "《$title》" ||
                reader.readLine()?.startsWith("作者：") != true || reader.readLine() != "来源：速读谷") invalid()
            var last = ""
            reader.forEachLine { line ->
                if ('\u0000' in line || '\uFFFD' in line) invalid()
                if (line.isNotBlank()) last = line.trim()
            }
            if (!last.startsWith("更多精彩小说，请访问：速读谷 ")) invalid()
        }
    }
}
