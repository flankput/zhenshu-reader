package com.yueye.reader.ui

import android.content.Context
import androidx.core.content.edit
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import coil.compose.SubcomposeAsyncImage
import android.webkit.CookieManager
import android.webkit.WebStorage
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.viewModelScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yueye.reader.data.*
import com.yueye.reader.online.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import org.json.JSONArray

@Composable
internal fun rememberFindState(context: Context): FindState =
    androidx.lifecycle.viewmodel.compose.viewModel { FindState(context.applicationContext) }

internal class FindState(context: Context) : androidx.lifecycle.ViewModel() {
    private val prefs = context.getSharedPreferences("find", Context.MODE_PRIVATE)
    var history by mutableStateOf(prefs.getBoolean("history", false))
    var publicCopy by mutableStateOf(prefs.getBoolean("public", false))
    var recent by mutableStateOf(runCatching {
        val a = JSONArray(prefs.getString("recent", "[]") ?: "[]")
        List(minOf(20, a.length())) { a.getString(it) }
    }.getOrDefault(emptyList()))
    fun save() {
        prefs.edit {
            putBoolean("history", history)
            putBoolean("public", publicCopy)
            putString("recent", JSONArray(recent).toString())
        }
    }

    var page by mutableStateOf("找书")
    var returnTo by mutableStateOf("找书")
    var query by mutableStateOf("")
    var group by mutableStateOf<List<SiteBook>>(emptyList())
    var source by mutableIntStateOf(0)
    var article by mutableStateOf("")
    var selectedId by mutableStateOf("")
    var launchSearch by mutableStateOf(false)
    var search by mutableStateOf<FindSearch?>(null)
        private set

    fun submit(keyword: String, sites: List<WebSiteBookmark>, repo: WebSiteRepository) {
        search?.cancel()
        page = "搜索结果"
        if (history) {
            recent = (listOf(keyword) + recent.filterNot { it == keyword }).take(20)
            save()
        }
        val run = FindSearch(keyword, sites, viewModelScope) { site, q, number ->
            val epoch = Sites.session()
            suspend fun allowed() = repo.loadAll().any { it.id == site.id && it.url == site.url && it.enabled }
            val answer = Sites.searchPage(site.url, q, number) { allowed() }
            if (!allowed() || epoch != Sites.session()) throw SiteVerificationException("网站或登录状态已变化，请重试")
            answer
        }
        search = run
        run.loadMore()
    }

    var loadedDetail by mutableStateOf<SiteDetail?>(null)
    var detailEpoch by mutableLongStateOf(-1L)
    fun open(pageName: String, id: String = "") {
        page = pageName
        selectedId = id
    }
    fun queue() {
        returnTo = page
        page = "下载管理"
    }
    fun back() {
        page = when (page) {
            "下载管理" -> returnTo
            "书籍详情" -> if (search == null) "找书" else "搜索结果"
            "搜索结果" -> { search?.cancel(); search = null; "找书" }
            else -> "找书"
        }
    }
}

@Composable
internal fun FindSettings(state: FindState, onCache: () -> Unit) {
    var clear by remember { mutableStateOf(false) }
    Column {
        Option("本机记录最近 20 条搜索", state.history) {
            state.history = it
            if (!it) state.recent = emptyList()
            state.save()
        }
        Option("默认另存原文件至手机「下载」", state.publicCopy) { state.publicCopy = it; state.save() }
        Row {
            TextButton(onClick = onCache) { Text("缓存管理") }
            TextButton(onClick = { clear = true }) { Text("清除网页登录数据") }
        }
    }
    if (clear) AlertDialog(onDismissRequest = { clear = false },
        title = { Text("退出所有网站？") },
        text = { Text("清除网站 Cookie 和网页存储，暂停旧任务。书架和已保存章节会保留。") },
        confirmButton = { TextButton(onClick = {
            Online.sessionChanged()
            WebStorage.getInstance().deleteAllData()
            CookieManager.getInstance().removeAllCookies {
                CookieManager.getInstance().flush()
                Online.sessionChanged()
                clear = false
            }
        }) { Text("确认清除") } }, dismissButton = { TextButton(onClick = { clear = false }) { Text("取消") } })
}

@Composable
internal fun Option(title: String, active: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!active) }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(active, onChange)
    }
}

@Composable
internal fun Muted(text: String, lines: Int = 5) {
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
        maxLines = lines, overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun ShelfChoices(shelves: List<BookShelf>, selected: List<String>, onChange: (List<String>) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected.isEmpty(), { onChange(emptyList()) }, { Text("待整理") })
        shelves.forEach { s ->
            FilterChip(s.id in selected, { onChange(if (s.id in selected) selected - s.id else selected + s.id) }, { Text(s.name) })
        }
    }
}

@Composable
internal fun FindWorkspace(state: FindState, active: Boolean, books: List<Book>, sites: List<WebSiteBookmark>,
    shelves: List<BookShelf>, repo: WebSiteRepository, refresh: () -> Unit, add: () -> Unit, restore: () -> Unit,
    manage: () -> Unit, browser: (String) -> Unit, open: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val summary by Downloads.summary.collectAsState()
    val tasks by Downloads.tasks.collectAsState()
    val sources = remember(sites) {
        sites.filter { it.enabled && Sites.supports(it.url) }.distinctBy { extractDisplayHost(it.url).lowercase() }
    }
    val run = state.search
    val searching = state.page == "搜索结果"
    val managing = state.page == "网站管理"
    val range = state.page == "搜索范围"
    val common = rememberLazyListState()
    val results = rememberLazyListState()
    val home = rememberLazyListState()
    val management = rememberLazyListState()
    val ranges = rememberLazyListState()
    var showHistory by rememberSaveable { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    val canBack = state.page != "找书"
    BackHandler(active && canBack) { state.back() }
    fun search() {
        focus.clearFocus()
        val keyword = state.query.trim()
        if (keyword.isEmpty()) return
        if (sources.isEmpty()) {
            state.page = if (sites.isEmpty()) "网站管理" else "搜索范围"
            return
        }
        if (run?.keyword == keyword && run.busy) return
        state.submit(keyword, sources, repo)
        results.requestScrollToItem(0)
    }
    LaunchedEffect(state.launchSearch, active) {
        if (active && state.launchSearch) { state.launchSearch = false; search() }
    }
    fun configure(site: WebSiteBookmark, value: Boolean, shelf: String) {
        scope.launch {
            runCatching { repo.configure(site, value, shelf) }.onSuccess { refresh() }
                .onFailure { notice = it.message ?: "保存失败" }
        }
    }
    val playing by remember { com.yueye.reader.tts.ReaderTtsManager.state
        .map { it.active }.distinctUntilChanged() }.collectAsState(initial = false)
    val keyboard = WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0
    Column(Modifier.fillMaxSize().navigationBarsPadding().imePadding().padding(horizontal = 18.dp)
        .padding(bottom = if (keyboard) 0.dp else if (playing) 148.dp else 80.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
            if (canBack) IconButton(onClick = { focus.clearFocus(); state.back() }) {
                AppIcon(AppIconToken.ARROW_BACK, "返回")
            }
            if (searching) {
                FindInput(state, ::search, Modifier.weight(1f))
            } else {
                Text(state.page, Modifier.weight(1f), fontWeight = FontWeight.Bold,
                    fontSize = if (canBack) 20.sp else 26.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!canBack) {
                    TextButton(onClick = { state.page = "在线记录" }) { Text("在线记录") }
                    TextButton(onClick = { focus.clearFocus(); state.page = "搜索范围" }) {
                        Text("搜索范围", maxLines = 1)
                        AppIcon(AppIconToken.EXPAND_MORE, null, size = 18.dp)
                    }
                    IconButton(onClick = state::queue) { AppIcon(AppIconToken.DOWNLOAD, "下载管理") }
                } else if (state.page != "下载管理" && !managing && !range && (sites.isNotEmpty() || tasks.isNotEmpty()))
                    TextButton(onClick = state::queue) { Text("下载") }
            }
        }
        if (summary.isNotBlank() && state.page != "下载管理" && (tasks.any { !it.complete } || tasks.isEmpty()))
            Text(summary, Modifier.fillMaxWidth().clickable(onClick = state::queue).padding(vertical = 6.dp),
                color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (notice.isNotBlank()) TextButton(onClick = { notice = "" }) { Text(notice) }
        when (state.page) {
            "在线记录" -> WebHistory(open)
            "下载管理" -> DownloadList(open, browser)
            "书籍详情" -> FindDetail(state, books, sites, shelves, browser, open)
            "单篇预览" -> ArticlePreview(state.article, shelves, browser, open)
            "追更管理", "缓存管理" -> FollowList(state, books, browser, open)
            "搜索结果" -> if (run != null) {
                SearchResults(run, results, sites, browser, { state.page = "搜索范围" }) { group ->
                    state.group = group
                    state.source = 0
                    state.page = "书籍详情"
                }
            }
            "搜索范围" -> LazyColumn(state = ranges) {
                item { Muted(if (sources.isEmpty()) "未选择可搜索的网站" else "已选择 ${sources.size} 个来源") }
                items(sites.filter { Sites.supports(it.url) }, key = { it.id }) { site ->
                    Option(site.name, site.enabled) { configure(site, it, site.defaultShelf) }
                }
                item {
                    if (sites.none { Sites.supports(it.url) }) Muted("暂时没有支持站内搜索的收藏，仍可直接浏览网站。")
                    TextButton(onClick = { state.page = "网站管理" }) { Text("全部收藏") }
                }
            }
            else -> {
                LazyColumn(state = if (managing) management else home, modifier = Modifier.weight(1f)) {
                    if (!managing) {
                        item {
                            FindInput(state, ::search, Modifier.fillMaxWidth().padding(vertical = 8.dp))
                            if (sources.isEmpty() && sites.isNotEmpty()) {
                                TextButton(onClick = { state.page = "搜索范围" }) { Text("未选择可搜索的网站 · 选择范围") }
                            }
                            Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("常用网站", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                                if (sites.isNotEmpty()) TextButton(onClick = { state.page = "网站管理" }) {
                                    Text("全部 ›")
                                }
                            }
                            if (sites.isEmpty()) Row {
                                TextButton(onClick = add) { Text("添加网站") }
                                TextButton(onClick = restore) { Text("恢复收藏") }
                            } else LazyRow(state = common, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                items(sites, key = { it.id }) { site ->
                                    Surface(onClick = { browser(site.url) }, shape = RoundedCornerShape(10.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        modifier = Modifier.widthIn(max = 190.dp).heightIn(min = 48.dp)) {
                                        Box(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                                            Text(site.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                                style = MaterialTheme.typography.bodyMedium)
                                        }
                                    }
                                }
                            }
                            Spacer(Modifier.height(18.dp))
                        }
                        if (state.history && state.recent.isNotEmpty()) {
                            item {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("最近搜索", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                                    TextButton(onClick = { state.recent = emptyList(); state.save() }) { Text("清空") }
                                }
                            }
                            items(if (showHistory) state.recent else state.recent.take(3)) { q ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(q, Modifier.weight(1f).clickable { state.query = q; search() }.padding(vertical = 10.dp),
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    IconButton(onClick = { state.recent = state.recent - q; state.save() }) {
                                        AppIcon(AppIconToken.CLOSE, "删除记录", size = 16.dp)
                                    }
                                }
                            }
                            if (state.recent.size > 3) item {
                                TextButton(onClick = { showHistory = !showHistory }) { Text(if (showHistory) "收起" else "全部记录") }
                            }
                        }
                    } else {
                        item {
                            if (sites.isEmpty()) {
                                Button(add, Modifier.fillMaxWidth()) { Text("添加网站") }
                                OutlinedButton(restore, Modifier.fillMaxWidth()) { Text("恢复收藏") }
                            } else {
                                Text("我的收藏 · ${sites.size} 个", fontWeight = FontWeight.SemiBold)
                                Row(Modifier.horizontalScroll(rememberScrollState())) {
                                    TextButton(onClick = add) { Text("添加网站") }
                                    TextButton(onClick = manage) { Text("编辑与备份") }
                                }
                            }
                        }
                        items(sites, key = { it.id }) { site ->
                            HorizontalDivider()
                            Column(Modifier.padding(vertical = 10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f).clickable { browser(site.url) }) {
                                        Text(site.name, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        Muted(extractDisplayHost(site.url) + if (Sites.supports(site.url)) " · 可搜索" else " · 手动浏览与单篇识别")
                                    }
                                    TextButton(onClick = { browser(site.url) }) { Text("网站首页") }
                                }
                                Option("参与找书", site.enabled) { configure(site, it, site.defaultShelf) }
                                if (site.enabled) {
                                    Muted("默认书单")
                                    ShelfChoices(shelves, listOfNotNull(shelves.singleOrNull { it.name == site.defaultShelf }?.id)) { ids ->
                                        configure(site, true, shelves.find { it.id == ids.lastOrNull() }?.name.orEmpty())
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchCover(book: SiteBook) {
    val fallback: @Composable () -> Unit = {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant).padding(6.dp),
            contentAlignment = Alignment.Center) {
            Text(book.title, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
        }
    }
    Box(Modifier.size(62.dp, 88.dp).clip(RoundedCornerShape(5.dp))) {
        if (book.cover.isBlank()) fallback()
        else SubcomposeAsyncImage(model = book.cover, contentDescription = null, modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop, loading = { fallback() }, error = { fallback() })
    }
}

@Composable
private fun FindInput(state: FindState, submit: () -> Unit, modifier: Modifier) {
    OutlinedTextField(state.query, { state.query = it.take(100) }, modifier,
        singleLine = true, shape = MaterialTheme.shapes.large,
        placeholder = { Text("输入书名或作者", maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = if (state.page == "找书") ({ AppIcon(AppIconToken.SEARCH, null, size = 20.dp) }) else null,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { submit() }),
        trailingIcon = {
            TextButton(onClick = submit, enabled = state.query.isNotBlank()) {
                Text("搜索", fontWeight = FontWeight.SemiBold)
            }
        })
}

@Composable
private fun SearchResults(
    run: FindSearch, position: LazyListState, sites: List<WebSiteBookmark>, browser: (String) -> Unit,
    choose: () -> Unit, detail: (List<SiteBook>) -> Unit
) {
    val groups = run.groups
    val busy = run.busy
    val failed = run.failures
    val names = remember(sites) { sites.associate { extractDisplayHost(it.url) to it.name } }
    val manual = remember(sites) { sites.filter { it.enabled && !Sites.supports(it.url) } }
    LazyColumn(state = position, modifier = Modifier.fillMaxSize()) {
        if (run.pages.isEmpty()) {
            item { TextButton(onClick = choose) { Text("未选择可搜索的网站 · 选择范围") } }
            return@LazyColumn
        }
        item(key = "summary") {
            Row(Modifier.fillMaxWidth().clickable { run.expanded = !run.expanded }.heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(buildList {
                    add("${groups.size} 本")
                    add("${run.pages.size} 个来源")
                    if (failed > 0) add("$failed 个失败")
                    if (busy) add(if (groups.isEmpty()) "搜索中…" else "加载中…")
                }.joinToString(" · "), Modifier.weight(1f, fill = false),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                AppIcon(AppIconToken.EXPAND_MORE, "搜索来源", size = 18.dp, active = run.expanded)
            }
        }
        if (run.expanded) {
            items(run.pages, key = { "site:" + it.site.id }) { page ->
                Column(Modifier.padding(vertical = 4.dp)) {
                    Text(page.site.name, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Muted(page.label)
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        TextButton(onClick = { browser(page.site.url) }) { Text("网站首页") }
                        if (page.next != null && !page.loading) TextButton(onClick = { run.load(page) }) {
                            Text(if (page.error != null) "重试" else "本站更多")
                        }
                    }
                }
            }
            items(manual, key = { "manual:" + it.id }) { site ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(site.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Muted("仅手动浏览")
                    }
                    TextButton(onClick = { browser(site.url) }) { Text("网站首页") }
                }
            }
        }
        if (groups.isEmpty()) item {
            Box(Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) {
                when {
                    busy -> CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 2.dp)
                    run.allFailed -> Muted(if (run.expanded) "所有来源搜索失败" else "所有来源搜索失败，请展开来源重试")
                    failed > 0 -> Muted("已完成的来源中没有匹配结果")
                    else -> Muted("没有匹配的书籍，试试其他书名或作者")
                }
            }
        }
        items(groups, key = { "book:" + it.first().url }) { group ->
            val first = group.first()
            Row(Modifier.fillMaxWidth().clickable { detail(group) }.padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                SearchCover(group.firstOrNull { it.cover.isNotBlank() } ?: first)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(first.title, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val host = extractDisplayHost(first.url)
                    val source = if (group.size == 1) names[host] ?: host else "${group.size} 个来源"
                    Muted(first.author.ifBlank { "作者未知" } + " · " + source, 2)
                    group.firstOrNull { it.latest.isNotBlank() }?.let { Muted("最新 · " + it.latest, 2) }
                }
            }
        }
        if (run.pages.any { it.more || (it.loading && it.next != 1) }) item(key = "more") {
            TextButton(onClick = run::loadMore, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text(if (busy) "加载中…" else "加载更多")
            }
        }
    }
}
