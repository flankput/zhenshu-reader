package com.yueye.reader.ui

import android.content.Context
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.yueye.reader.data.BookRepository
import com.yueye.reader.online.*
import kotlinx.coroutines.*
import org.json.*
import kotlin.coroutines.resume

internal suspend fun WebView.evaluate(code: String): String = suspendCancellableCoroutine { c ->
    evaluateJavascript(code) { if (c.isActive) c.resume(it ?: "null") }
}

internal class WebSession(context: Context, val resumeId: String?, val settings: ReaderSettings) {
    val repo = BookRepository(context)
    private val prefs = context.getSharedPreferences("web-reading",0)
    private val js = context.assets.open("reading.js").bufferedReader().use { it.readText() }
    var origin by mutableStateOf("")
    var mode by mutableStateOf("")
    var privateMode by mutableStateOf(false)
    var edit by mutableStateOf(false)
    var preference by mutableStateOf(false)
    var scan by mutableIntStateOf(0)
    var chapter by mutableStateOf<WebChapter?>(null)
    var record by mutableStateOf<WebRecord?>(null)
    var preview by mutableStateOf<WebChapter?>(null)
    var review by mutableStateOf(false)
    var message by mutableStateOf("")
    var waiting by mutableStateOf<SiteChapter?>(null)
    var suppressed by mutableStateOf(false)
    var startBlock = 0
    var startOffset = 0
    var startAtEnd = false
    var draft by mutableStateOf(JSONObject())
    fun site(url: String) {
        origin = runCatching { webOrigin(url) }.getOrDefault("")
        mode = prefs.getString("mode:$origin","").orEmpty()
        privateMode = prefs.getBoolean("private:$origin",false)
    }
    fun privacy(value: Boolean) {
        privateMode = value
        prefs.edit().putBoolean("private:$origin",value).apply()
    }
    fun choose(value: String) {
        mode = value
        prefs.edit().putString("mode:$origin",value).apply()
    }
    fun savedRule(ch: WebChapter): JSONObject {
        val rules = rules()
        val layout = ch.rule().optString("layout")
        for (i in 0 until rules.length()) {
            val rule = rules.getJSONObject(i)
            if (rule.optString("layout")==layout) return rule
        }
        return JSONObject()
    }
    private fun rules() = JSONArray(prefs.getString("rules:$origin","[]"))
    fun saveRule(ch: WebChapter) {
        val list = rules()
        val rule = ch.rule()
        require(rule.has("body") && rule.has("layout"))
        val keep = JSONArray()
        for (i in 0 until list.length()) {
            val old = list.getJSONObject(i)
            if (old.optString("layout") != rule.getString("layout")) keep.put(old)
        }
        prefs.edit().putString("rules:$origin",keep.put(rule).toString()).apply()
    }
    suspend fun call(view: WebView, action: String, args: JSONObject = JSONObject()) =
        view.evaluate("$js('$action',"+rules().toString()+",$args)")
    suspend fun detect(view: WebView, args: JSONObject = JSONObject()): WebChapter? {
        val actual = view.url ?: return null
        if (runCatching { webOrigin(actual) }.getOrNull()!=origin) return null
        val raw = call(view,"read",args)
        if (actual!=view.url || raw.length>1800000) return null
        return runCatching { WebChapter.rendered(JSONObject(raw),actual) }.getOrNull()
    }
    suspend fun enter(ch: WebChapter, resume: WebRecord? = null, block: Int? = null, toEnd: Boolean = false) {
        val r = resume ?: WebRecords.find(repo,ch)
        val same = r?.entry == ch.entry
        startBlock = block ?: if (same) r!!.book.scroll else 0
        startOffset = if (same && block==null) (if(settings.scrollMode) r!!.book.offset else r!!.book.charOffset) else 0
        startAtEnd = toEnd
        review = r?.reviewing(ch)==true
        record = r
        preview = null
        edit = false
        message = ""
        suppressed = true
        chapter = ch
        if (resume==null || waiting!=null) prefs.edit().remove("login:$origin").apply()
        waiting=null
    }
}

@Composable
internal fun BrowserReading(s: WebSession, view: WebView, url: String, navigation: Int,
                            loading: Boolean, failure: String?, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    var picking by remember { mutableStateOf("") }
    var handled by remember { mutableIntStateOf(0) }
    var recoveryTried by remember { mutableStateOf(false) }
    var returning by remember { mutableStateOf(false) }
    var restoring by remember { mutableStateOf(s.resumeId!=null) }
    val ch = s.chapter
    LaunchedEffect(s.resumeId) {
        val id = s.resumeId ?: return@LaunchedEffect
        val r = WebRecords.get(s.repo,id)
        if (r==null) { close(); return@LaunchedEffect }
        val original = r.entry.url
        s.site(original)
        val cache = WebRecords.cached(r)
        if (cache!=null) s.enter(cache,r)
        else {
            s.record = r
            s.waiting = r.entry
            view.loadUrl(original)
        }
        restoring=false
    }
    LaunchedEffect(navigation) {
        if (s.chapter==null && !restoring && s.waiting==null) {
            s.preview=null
            s.suppressed=returning
            returning=false
            s.edit=false
            picking=""
            s.draft=JSONObject()
        }
    }
    LaunchedEffect(url,loading,failure,navigation,s.scan,s.waiting,s.chapter==null,restoring) {
        if (restoring || loading || (s.chapter!=null && s.waiting==null)) return@LaunchedEffect
        if (failure!=null && s.waiting==null) return@LaunchedEffect
        if (s.waiting==null) s.site(url)
        val manual = handled!=s.scan
        handled=s.scan
        if (!manual && s.waiting==null && (s.suppressed || s.mode=="manual")) return@LaunchedEffect
        val expected = s.waiting
        repeat(if (manual) 1 else if (expected!=null) 60 else 9) { attempt ->
            if (!manual) delay(if (attempt==0) 350 else 1000)
            if (s.edit || s.preview!=null) return@LaunchedEffect
            val found = if (failure==null) s.detect(view) else null
            if (expected!=null) {
                val targetMatches=found!=null && found.high && stableLink(found.url)==expected.url &&
                    (matchesHeading(found.name,expected.title) ||
                        expected.title.matches(Regex("第\\d+章")) && chapterNumber(found.name)==chapterNumber(expected.title))
                val known=s.record
                val sameBook=known==null || found==null || found.title==known.book.title ||
                    (found.toc.isNotBlank() && found.origin==known.book.online?.origin) ||
                    (known.book.online?.reliable==true && expected in known.book.online.entries)
                if (found!=null && targetMatches && sameBook) {
                    val prior=s.chapter
                    if (prior!=null && prior.page.isNotEmpty() && stableLink(prior.page)==expected.url) {
                        val combined=runCatching { prior.append(found) }.getOrNull() ?: return@LaunchedEffect
                        s.chapter=combined
                        s.waiting=null
                    } else {
                        val restored=if (recoveryTried && known!=null && matchesHeading(known.entry.title,found.name))
                            found.copy(url=known.entry.url) else found
                        s.enter(restored,s.record)
                    }
                    return@LaunchedEffect
                }
                if (attempt==2 && !recoveryTried && s.record?.book?.online?.reliable==true && s.chapter==null) {
                    recoveryTried=true
                    val link = runCatching { withContext(Dispatchers.IO) {
                        WebFetch.directory(s.record!!.book.online!!.origin).singleOrNull { matchesHeading(it.title,expected.title) }
                    } }.getOrNull()
                    if (link!=null && link.url!=expected.url) {
                        s.waiting=link
                        view.loadUrl(link.url)
                        return@LaunchedEffect
                    }
                }
            } else if (found!=null) {
                s.suppressed=true
                if (found.high && (manual || s.mode=="auto") && !found.stale) s.enter(found)
                else s.preview=found
                return@LaunchedEffect
            }
        }
        if (manual && expected==null) { s.message="未确认正文，请点选正文区域"; s.edit=true }
    }
    fun stopPicking() {
        view.evaluateJavascript("window.__zsEnd?.()",null)
        picking=""
    }
    fun cancelWait() {
        s.waiting=null
        s.suppressed=true
        if (s.chapter==null) s.message="未恢复上次位置，原进度已保留。请从目录选章"
    }
    if (s.waiting!=null || s.edit || s.message.isNotBlank()) {
        Box(Modifier.fillMaxSize().navigationBarsPadding().padding(bottom=54.dp),contentAlignment=Alignment.BottomCenter) {
            Surface(tonalElevation=8.dp) {
                Column(Modifier.fillMaxWidth().padding(horizontal=12.dp)) {
                    if (s.waiting!=null) {
                        Text("等待验证或选章 · " + s.waiting!!.title)
                        Row {
                            TextButton(onClick={ if (!loading) s.scan++ }) { Text("重新核对") }
                            TextButton(onClick={ view.loadUrl(s.waiting!!.url) }) { Text("目标原页") }
                            TextButton(onClick=::cancelWait) { Text("取消") }
                        }
                    } else {
                        if (s.message.isNotBlank()) TextButton(onClick={s.message=""}) { Text(s.message+"  ×") }
                        if (s.edit) {
                            Row(Modifier.horizontalScroll(rememberScrollState())) {
                                if (picking.isEmpty()) {
                                    TextButton(onClick={ s.edit=false;s.draft=JSONObject() }) { Text("取消") }
                                    TextButton(onClick={
                                        scope.launch {
                                            val result=s.detect(view,s.draft)
                                            if (result==null || !s.draft.has("body")) s.message="请先点选有效正文"
                                            else { s.preview=result; s.message="" }
                                        }
                                    }) { Text("预览") }
                                    for ((k,v) in mapOf("body" to "正文","prev" to "上一章","next" to "下一章","toc" to "目录","page" to "下一页")) {
                                        TextButton(onClick={ picking=k; scope.launch { s.call(view,"pick") } }) {
                                            Text(v+if(s.draft.has(k)) " ✓" else "")
                                        }
                                    }
                                } else {
                                    TextButton(onClick=::stopPicking) { Text("取消") }
                                    TextButton(onClick={view.evaluateJavascript("window.__zsResize(true)",null)}) { Text("扩大") }
                                    TextButton(onClick={view.evaluateJavascript("window.__zsResize(false)",null)}) { Text("缩小") }
                                    TextButton(onClick={
                                        scope.launch {
                                            val choice=runCatching { JSONTokener(view.evaluate("window.__zsChoice")).nextValue() as String }.getOrDefault("")
                                            if (choice.isNotBlank() && choice.length<=512) {
                                                s.draft=JSONObject(s.draft.toString()).put(picking,choice)
                                                stopPicking()
                                            } else s.message="请点选网页元素"
                                        }
                                    }) { Text("确认选区") }
                                }
                            }
                        }
                    }
                }
            }
        }
        BackHandler(s.waiting!=null || s.edit) {
            if (s.waiting!=null) cancelWait() else {stopPicking();s.edit=false}
        }
    }
    val preview=s.preview
    if (preview!=null || s.preference) {
        fun cancel() {s.preview=null;s.preference=false;s.suppressed=true}
        fun accept(mode: String) {
            if (preview!=null && (s.edit || preview.stale)) {
                if (runCatching { s.saveRule(preview) }.isFailure) {s.message="无法保存选区，请重新选择";cancel();return}
            }
            s.choose(mode)
            s.preference=false
            if (preview!=null) scope.launch { s.enter(preview) }
        }
        AlertDialog(onDismissRequest=::cancel,title={ Text(when {
            preview==null -> "本站阅读偏好"
            preview.stale -> "版式变化 · 核对后更新规则"
            s.edit -> "确认规则并阅读"
            else -> "进入枕书阅读器？"
        }) },text={
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(s.origin)
                if (preview!=null) {
                    Text(preview.title+" · "+preview.name)
                    Text(preview.body.take(100)+"\n…\n"+preview.body.takeLast(80))
                    if (s.edit || preview.stale) for ((k,v) in mapOf("prev" to "上一章","next" to "下一章","toc" to "目录","page" to "下一页")) {
                        val selector=preview.rule().optString(k)
                        if (selector.isNotEmpty()) Text("$v  $selector")
                    }
                    TextButton(onClick={ s.preview=null;s.edit=true;s.draft=preview.rule() }) { Text("调整选区") }
                }
                if (s.privateMode) Text("无痕阅读 · 网站仍可能记录访问")
            }
        }, confirmButton={
            Column {
                TextButton(onClick={accept("auto")}) { Text(if(preview==null) "以后自动进入" else "阅读并记住自动进入") }
                TextButton(onClick={accept("manual")}) { Text(if(preview==null) "手动进入" else "阅读并保留手动切换") }
            }
        },dismissButton={TextButton(onClick=::cancel){Text("取消")}})
    }
    if (ch!=null && s.waiting==null) {
        WebReader(s,view,ch) { current ->
            val latestUrl = s.chapter?.url ?: ch.url
            s.suppressed=true
            s.chapter=null
            if (current) {
                returning=true
                if(view.url!=latestUrl) view.loadUrl(latestUrl)
            } else if (s.resumeId!=null) close()
        }
    }
}

@Composable
internal fun WebHistory(open: (String)->Unit) {
    val context=androidx.compose.ui.platform.LocalContext.current
    val repo=remember { BookRepository(context) }
    val scope=rememberCoroutineScope()
    var records by remember { mutableStateOf<List<WebRecord>>(emptyList()) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var deleting by remember { mutableStateOf<List<WebRecord>>(emptyList()) }
    var error by remember { mutableStateOf("") }
    val version by Online.revision.collectAsState()
    LaunchedEffect(version) { records=WebRecords.list(repo) }
    Column {
        if (records.isEmpty()) Text("暂无在线阅读记录")
        else Row {
            TextButton(enabled=selected.isNotEmpty(),onClick={deleting=records.filter{it.id in selected}}) { Text("删除所选 ("+selected.size+")") }
            TextButton(onClick={deleting=records}) { Text("清空记录") }
        }
        Text(error)
        LazyColumn {
            items(records,key={it.id}) { r ->
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Checkbox(r.id in selected,{ selected=if(it) selected+r.id else selected-r.id })
                    Column(Modifier.weight(1f).clickable { open("history:"+r.id) }.padding(vertical=12.dp)) {
                        Text(r.book.title)
                        Muted(r.entry.title+" · "+r.book.sourceName+if(r.shelved)" · 已入架" else "")
                    }
                    TextButton(onClick={deleting=listOf(r)}) {Text("删除")}
                }
            }
        }
    }
    if (deleting.isNotEmpty()) {
        val count=deleting.count {it.shelved}
        AlertDialog(onDismissRequest={deleting=emptyList()},title={Text("删除在线记录？")},
            text={Text("已入架 $count 本仅移除记录，保留书籍、进度、离线与标注。未入架 "+(deleting.size-count)+" 本同时清除进度和缓存。登录与规则不变。")},
            confirmButton={TextButton(onClick={
                val targets=deleting
                deleting=emptyList()
                scope.launch {
                    runCatching { WebRecords.delete(targets) }.onFailure {error="部分记录无法删除，请重试"}
                    selected=emptySet()
                    records=WebRecords.list(repo)
                }
            }){Text("确认删除")}},dismissButton={TextButton(onClick={deleting=emptyList()}){Text("取消")}})
    }
}
