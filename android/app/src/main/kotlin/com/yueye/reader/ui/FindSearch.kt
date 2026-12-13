package com.yueye.reader.ui

import androidx.compose.runtime.*
import com.yueye.reader.data.WebSiteBookmark
import com.yueye.reader.online.*
import kotlinx.coroutines.*
import java.net.SocketTimeoutException
import java.net.UnknownHostException

internal data class SourcePage(
    val site: WebSiteBookmark,
    val next: Int? = 1,
    val loading: Boolean = false,
    val error: String? = null,
    val count: Int = 0
) {
    val more get() = next != null && error == null && !loading
    val label get() = when {
        loading -> if (next == 1) "搜索中…" else "加载中…"
        error != null -> error
        count == 0 -> "无匹配"
        else -> "$count 本"
    }
}

// 只在主线程推进页码。每次提交都创建独立实例，旧请求无法写入新列表。
internal class FindSearch(
    val keyword: String,
    sites: List<WebSiteBookmark>,
    scope: CoroutineScope,
    private val request: suspend (WebSiteBookmark, String, Int) -> SiteSearchPage
) {
    private val job = SupervisorJob(scope.coroutineContext[Job])
    private val workers = CoroutineScope(scope.coroutineContext + job)
    private val entries = mutableStateListOf<Pair<String, SiteBook>>()
    val groups by derivedStateOf { Sites.group(entries.map { it.second }) }
    val pages = mutableStateListOf<SourcePage>().apply { addAll(sites.map { SourcePage(it) }) }
    val busy get() = pages.any { it.loading }
    val failures get() = pages.count { it.error != null }
    val allFailed get() = pages.isNotEmpty() && failures == pages.size && entries.isEmpty()
    var expanded by mutableStateOf(false)

    fun cancel() = job.cancel()

    fun retain(enabled: List<WebSiteBookmark>) {
        val allowed = enabled.associate { it.id to it.url }
        pages.removeAll { allowed[it.site.id] != it.site.url }
        val remaining = pages.map { it.site.id }.toSet()
        entries.removeAll { it.first !in remaining }
    }

    fun loadMore() {
        if (busy) return
        pages.filter { it.more }.forEach { load(it) }
    }

    fun load(previous: SourcePage) {
        val page = previous.next ?: return
        val index = pages.indexOfFirst { it === previous }
        if (index < 0 || previous.loading || !job.isActive) return
        val pending = previous.copy(loading = true, error = null)
        pages[index] = pending
        workers.launch {
            val site = pending.site
            try {
                val answer = request(site, keyword, page)
                ensureActive()
                val slot = pages.indexOfFirst { it === pending }
                if (slot < 0) return@launch
                val urls = entries.asSequence().filter { it.first == site.id }.map { it.second.url }.toMutableSet()
                entries.addAll(answer.books.filter { urls.add(it.url) }.map { site.id to it })
                pages[slot] = SourcePage(site, answer.next?.takeIf { it > page }, count = urls.size)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ensureActive()
                val slot = pages.indexOfFirst { it === pending }
                if (slot < 0) return@launch
                val message = when (e) {
                    is UnknownHostException, is java.net.ConnectException, is java.net.NoRouteToHostException -> "无法连接，请检查网络"
                    is SocketTimeoutException -> "连接超时"
                    is SiteVerificationException -> e.message ?: "网站验证失败"
                    else -> "加载失败，请稍后重试"
                }
                pages[slot] = previous.copy(error = message)
                if (allFailed) expanded = true
            }
        }
    }
}
