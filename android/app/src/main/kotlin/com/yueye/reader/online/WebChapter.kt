package com.yueye.reader.online

import org.json.JSONObject
import org.jsoup.nodes.Document
import java.net.URI

internal fun webOrigin(url: String) = checkedUri(url).let { it.scheme + "://" + it.rawAuthority.lowercase() }

internal fun stableLink(url: String): String {
    val uri = checkedUri(url.substringBefore('#'))
    val query = uri.rawQuery?.split("&").orEmpty().filter {
        it.matches(Regex("(?i)(id|bid|cid|chapter|book|page|p|bookid|chapterid|chapter_id|book_id)=[\\w.-]{1,60}"))
    }
    return webOrigin(url) + uri.rawPath + if (query.isEmpty()) "" else "?" + query.joinToString("&")
}

internal fun chapterNumber(name: String) = Regex("""(?i)(?:第\s*|chapter\s*)(\d+)\s*(?:章|回|節|节|話|\b)""")
    .find(name)?.groupValues?.get(1)?.toIntOrNull()

internal fun matchesHeading(a: String, b: String) =
    a.filterNot(Char::isWhitespace) == b.filterNot(Char::isWhitespace)

internal data class WebChapter(
    val title: String, val url: String, val name: String, val body: String,
    val toc: String = "", val prev: String = "", val next: String = "", val page: String = "",
    val selectors: String = "{}", val high: Boolean = false, val stale: Boolean = false,
    val visited: Set<String> = setOf(url), val chunks: Set<String> = setOf(body)
) {
    val entry get() = SiteChapter(name, stableLink(url))
    val origin get() = stableLink(toc.ifBlank { url })
    fun button(key: String) = JSONObject(selectors).optString(key + "Button")
    val complete get() = page.isBlank() && button("page").isBlank()
    fun rule() = JSONObject().apply {
        val raw = JSONObject(selectors)
        for (key in listOf("layout","body","prevSel","nextSel","tocSel","pageSel")) {
            val value = raw.optString(key)
            if (value.isNotEmpty() && value.length <= 512 && value.matches(Regex("""[\w.#:()> |\-]+""")))
                put(key.removeSuffix("Sel"), value)
        }
    }
    fun append(part: WebChapter): WebChapter {
        require(webOrigin(part.url) == webOrigin(url) && part.url !in visited && part.body !in chunks &&
            matchesHeading(part.name, name) && part.body.isNotBlank() && visited.size < 40 &&
            body.length + part.body.length < 800000 && (page.isBlank() || part.url == page))
        return copy(body = body + "\n" + part.body, visited = visited + part.url, chunks = chunks + part.body,
            next = part.next.ifBlank { next }, page = part.page, selectors = part.selectors)
    }
    companion object {
        fun rendered(j: JSONObject, actual: String): WebChapter {
            val url = j.getString("url")
            require(url == actual && j.getString("text").length in 50..400000)
            fun link(k: String) = j.optString(k).takeIf {
                it.isNotBlank() && runCatching { webOrigin(it) == webOrigin(url) }.getOrDefault(false)
            }.orEmpty()
            require(j.getString("text").isNotBlank())
            val name = j.getString("heading").take(150).ifBlank { "正文" }
            val book = j.optString("book").take(120).ifBlank { name }
            val attrs = JSONObject()
            for (key in listOf("layout","body","prevSel","nextSel","tocSel","pageSel","nextButton","prevButton","pageButton","tocButton"))
                attrs.put(key, j.optString(key).take(512))
            return WebChapter(book,url,name,j.getString("text"),link("toc"),link("prev"),link("next"),link("page"),
                attrs.toString(),j.optBoolean("high"),j.optBoolean("stale"))
        }
    }
}

internal object WebFetch {
    private val heading = Regex("""(?i)第.{1,20}[章回節节話]|chapter\s+\d""")
    fun catalog(doc: Document): List<SiteChapter> {
        val list = doc.select("a[href]").mapNotNull {
            val name = it.text().trim()
            val url = it.absUrl("href")
            if (name.length !in 2..180 || !heading.containsMatchIn(name) || '#' in url ||
                runCatching { webOrigin(url) != webOrigin(doc.location()) || stableLink(url) != url }.getOrDefault(true)) null
            else SiteChapter(name,url)
        }.distinct()
        require(list.size in 2..20000 && list.distinctBy { it.url }.size == list.size &&
            list.zipWithNext().all { (a,b) ->
                val n = chapterNumber(a.title)
                val m = chapterNumber(b.title)
                n == null || m == null || m == n + 1
            }) { "目录不连续或有重复，已保留在线入口" }
        return list
    }

    suspend fun directory(url: String): List<SiteChapter> = if (Sites.supports(url)) Sites.catalog(url).chapters
        else catalog(SiteHttp(url,Sites.session()).html(url))

    fun parse(doc: Document, rule: JSONObject = JSONObject()): WebChapter {
        val url = doc.location()
        val sudugu = doc.selectFirst(".submenu h1")
        val title = if (sudugu != null && Sites.supports(url)) {
            val raw = sudugu.ownText().removePrefix(">").trim()
            val page = Regex("""-(\d+)\.html$""").find(url)?.groupValues?.get(1)
            if (page == null) raw else raw.removeSuffix("($page)").trim()
        } else (sudugu?.ownText()?.removePrefix(">") ?: doc.selectFirst("#firstHeading,.chapter-title,h1,h2")?.text()
            ?: doc.title().substringBefore(" - ")).substringAfterLast('/').trim().replace(Regex("""[（(]\d+(?:/\d+)?[）)]$"""),"").trim()
        val root = if (rule.optString("body").isNotBlank()) doc.selectFirst(rule.getString("body"))
            else doc.selectFirst(".container > .con,.mw-parser-output,#chaptercontent,#chapterContent,.chapter-content,.read-content,.book-content,article,[itemprop=articleBody]")
                ?: doc.selectFirst("#content,.content,main")
        requireNotNull(root) { "请打开网页重新识别" }
        fun link(key: String, pattern: String): String {
            val explicit = rule.optString(key).takeIf(String::isNotBlank)?.let { doc.selectFirst(it) }
            val a = explicit?.takeIf { it.text().matches(Regex(pattern,RegexOption.IGNORE_CASE)) }
                ?: doc.select("a[href]").firstOrNull { it.text().trim().matches(Regex(pattern, RegexOption.IGNORE_CASE)) }
            if (a == null || a.hasAttr("onclick") || a.hasAttr("download")) return ""
            val target = a.absUrl("href")
            return target.takeIf { runCatching { webOrigin(url) == webOrigin(it) && '#' !in it && stableLink(it) == it }.getOrDefault(false) }.orEmpty()
        }
        // 文库导航常用「第二回」等标题。仅接受同书路径的相邻回目，不拼接网址。
        fun adjacent(delta: Int): String {
            val current = checkedUri(url)
            if (!current.host.endsWith(".wikisource.org")) return ""
            val number = chapterNumber(title) ?: return ""
            val parent = current.path.substringBeforeLast('/')
            return doc.select("a[href]").mapNotNull { a ->
                val href=a.absUrl("href")
                runCatching {
                    val target=checkedUri(href)
                    val leaf=target.path.substringAfterLast('/')
                    href.takeIf { sameOrigin(current,target) && target.path.substringBeforeLast('/')==parent &&
                        target.query==null && target.fragment==null && chapterNumber(leaf)==number+delta }
                }.getOrNull()
            }.distinct().singleOrNull().orEmpty()
        }
        val next = link("next","下一[章回节節]|next chapter").ifBlank { adjacent(1) }
        val prev = link("prev","上一[章回节節]|previous chapter").ifBlank { adjacent(-1) }
        val page = link("page","下一[页頁]|next page")
        val copy = root.clone()
        require(root.parents().none { it.hasAttr("hidden") } && !root.hasAttr("hidden"))
        require(!root.select("input[type=password],form[action*=login],.paywall,.captcha").any())
        if (root.select("a[href]").size>20 && !root.hasClass("mw-parser-output")) error("目录或多个选区")
        if (doc.select("a,button").any { it.text().trim() in listOf("下一页","下一頁") } && page.isBlank())
            error("分页需要在网页中确认")

        copy.select("script,style,iframe,form,button,nav,footer,header,.ad,.ads,.comments,.comment,.recommend,.prenext,[hidden],.noprint,table,.mw-editsection,.reference,h1,h2, [style*=display:none], [style*=display: none]").remove()
        copy.select("a[href]").filter { it.text().trim().matches(Regex("上[一]?[章回页頁]|下[一]?[章回页頁]|目录|目錄")) }.forEach { it.remove() }
        copy.select("p,div,section,li").forEach { it.appendText("\n") }
        val text = copy.wholeText().lineSequence().map(String::trim).filter { it.isNotEmpty() && it != title }.joinToString("\n")
        require(title.isNotBlank() && text.length in 80..400000 && !Regex("付费解锁|购买本章|订阅后|登录后|请先登录|验证码|付费阅读|需要权限").containsMatchIn(text))
        return WebChapter("",url,title,text,prev=prev,next=next,page=page,high=true)
    }

    suspend fun read(url: String, rule: JSONObject = JSONObject()) =
        parse(SiteHttp(url,Sites.session()).html(url),rule)

    suspend fun full(ref: SiteChapter): String {
        if (Sites.supports(ref.url)) return Sites.chapter(ref)
        var part = read(ref.url)
        require(matchesHeading(part.name,ref.title)) { "章节身份变化，请核对网站" }
        while (!part.complete) part = part.append(read(part.page))
        return part.body
    }
}
