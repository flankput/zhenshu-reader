package com.yueye.reader.ui

import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.pager.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yueye.reader.core.Block
import com.yueye.reader.core.BlockKind
import com.yueye.reader.data.*
import com.yueye.reader.online.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

@Composable
internal fun WebReader(s: WebSession, view: WebView, chapter: WebChapter, exit: (Boolean)->Unit) {
    val settings=s.settings
    val lock=remember { Mutex() }
    key(chapter.entry) { ChapterReader(s,view,chapter,settings,lock,exit) }
}

@Composable
private fun ChapterReader(s: WebSession, view: WebView, ch: WebChapter, settings: ReaderSettings,
                          lock: Mutex, exit: (Boolean)->Unit) {
    val scope=rememberCoroutineScope()
    val colors=settings.palette(true).toReaderColors()
    val lines=remember(ch.body) {ch.body.lines().filter { it.isNotBlank() }}
    val annotation=remember {AnnotationRepository()}
    var marks by remember {mutableStateOf(BookAnnotations())}
    var block by remember {mutableIntStateOf(s.startBlock)}
    var offset by remember {mutableIntStateOf(s.startOffset)}
    var status by remember {mutableStateOf("")}
    var dialog by remember {mutableStateOf("")}
    var turning by remember {mutableStateOf<Job?>(null)}
    var busy by remember {mutableStateOf(false)}
    var note by remember {mutableStateOf("")}
    var jumpVersion by remember {mutableIntStateOf(0)}
    var target by remember {mutableIntStateOf(0)}
    var retry by remember {mutableIntStateOf(0)}
    var missing by remember {mutableStateOf(false)}
    var verify by remember {mutableStateOf<SiteChapter?>(null)}
    var catalog by remember {mutableStateOf(s.record?.book?.online?.takeIf {it.reliable}?.entries.orEmpty())}
    var ready by remember {mutableStateOf(false)}
    var directoryAttempt by remember {mutableIntStateOf(0)}
    var saved by remember {mutableStateOf(false)}
    val index=catalog.indexOf(ch.entry)
    val current=s.record
    val markIndex=current?.book?.online?.entries?.indexOf(ch.entry) ?: -1
    val canWrite=!s.privateMode && !s.review
    val latest by rememberUpdatedState(ch)
    // 原站末章的“下一章”可能实际指回目录。已定位时只认目录内的相邻项。
    val next=if (index>=0) catalog.getOrNull(index+1)?.url.orEmpty() else ch.next
    val prev=if (index>=0) catalog.getOrNull(index-1)?.url.orEmpty() else ch.prev
    var preload by remember {mutableStateOf<Deferred<Result<WebChapter>>?>(null)}
    val rule=remember { s.savedRule(ch) }
    val cookie=remember { android.webkit.CookieManager.getInstance().getCookie(ch.url) }
    fun sameSession() = android.webkit.CookieManager.getInstance().getCookie(ch.url)==cookie
    val epoch=remember { Sites.session() }

    suspend fun store(shelf: Boolean=false, pin: Boolean=false): WebRecord = lock.withLock {
        check(epoch==Sites.session() && sameSession()) { "登录已变化" }
        val write=!s.privateMode && !s.review
        val chapter=latest
        val r=WebRecords.save(s.repo,s.record,chapter,catalog,shelf,s.privateMode,block,offset,write,pin,!settings.scrollMode)
        s.record=r
        if (write) saved=true
        r
    }
    suspend fun persist() {
        if (!canWrite || !latest.complete || !ready) return
        if (!saved) { store();return }
        lock.withLock {
            val r=s.record ?: return
            val m=r.book.online!!
            WebRecords.move(s.repo,r,m.entries.indexOf(ch.entry),m.entries.size,latest,block,offset,!settings.scrollMode)
        }
    }
    fun finish(web: Boolean) {
        if (busy) return
        busy=true
        scope.launch {
            runCatching { persist() }.onFailure {
                android.widget.Toast.makeText(view.context,"未保存本次进度，原数据已保留",android.widget.Toast.LENGTH_LONG).show()
            }
            exit(web)
        }
    }
    BackHandler {
        if (turning?.isActive==true) {
            turning?.cancel()
            status="已取消翻章"
        } else finish(false)
    }
    LaunchedEffect(directoryAttempt) {
        if (catalog.isEmpty() && ch.toc.isNotEmpty()) {
            catalog=runCatching { withContext(Dispatchers.IO) { WebFetch.directory(ch.toc) } }
                .getOrDefault(emptyList()).takeIf { ch.entry in it }.orEmpty()
        }
        ready=true
    }
    LaunchedEffect(current?.id) { if (current!=null) marks=annotation.load(current.id) }
    LaunchedEffect(ch.complete,ready,canWrite,block,offset) {
        if (canWrite && ch.complete && ready) {
            if (saved) delay(220)
            runCatching { persist() }.onFailure { if (isActive) status="进度保存失败，原版已保留。请检查空间或核对章节" }
        }
    }
    LaunchedEffect(retry) {
        missing=false
        var part=latest
        while (!part.complete) {
            try {
                require(part.page.isNotBlank() && part.page !in part.visited)
                val more=withContext(Dispatchers.IO) { WebFetch.read(part.page,rule) }
                ensureActive()
                check(epoch==Sites.session() && sameSession())
                part=part.append(more)
                s.chapter=part
            } catch (e: Exception) {
                ensureActive()
                missing=true
                if (part.page.isNotBlank()) verify=SiteChapter(ch.name,stableLink(part.page))
                break
            }
        }
    }
    suspend fun fetch(url: String, targetRef: SiteChapter?=null): WebChapter {
        check(epoch==Sites.session() && sameSession())
        val record=s.record
        val entries=record?.book?.online?.entries.orEmpty()
        val i=if (targetRef!=null) entries.indexOf(targetRef) else entries.indices.singleOrNull { entries[it].url==url } ?: -1
        if (record!=null && i>=0) WebRecords.cached(record,i)?.let { return it }
        if (record!=null && i>=0 && record.book.online!!.pendingFrom in 0..i) {
            Online.checkUpdate(record.book)
            val updated=WebRecords.get(s.repo,record.id) ?: error("书籍已移除")
            check(updated.book.online!!.conflict.isBlank())
            s.record=updated
        }
        val result=withContext(Dispatchers.IO) { WebFetch.read(url,rule) }
        check(epoch==Sites.session() && sameSession())
        return result.copy(title=ch.title,toc=ch.toc)
    }
    var reached by remember { mutableStateOf(false) }
    LaunchedEffect(reached,ch.complete,next,ready) {
        if (ready && reached && ch.complete && next.isNotBlank() && preload==null &&
            current?.book?.online?.pendingFrom?.let { it<0 || index+1<it }!=false &&
            ch.button("next").isBlank() && stableLink(next)==next && next!=ch.url && webOrigin(next)==webOrigin(ch.url)) {
            preload=scope.async {runCatching {fetch(next)}}
        }
    }
    suspend fun dynamic(kind: String): WebChapter {
        val before=s.detect(view)
        require(before?.entry==ch.entry)
        val selector=ch.button(kind)
        require(selector.isNotBlank() && s.call(view,"click",JSONObject().put("kind",kind).put("selector",selector))=="true")
        for (attempt in 0..35) {
            delay(280)
            val result=s.detect(view) ?: continue
            if (result.body==ch.body || result.name==ch.name || !result.high || result.title!=ch.title) continue
            val n=chapterNumber(ch.name) ?: error("无法确认顺序")
            if (chapterNumber(result.name)==n+if(kind=="next") 1 else -1) return result
        }
        error("等待网站超时")
    }
    fun turn(kind: String, ref: SiteChapter?=null, position: Int?=null) {
        if (busy || !ch.complete || !ready) return
        val url=ref?.url ?: if(kind=="next") next else prev
        val expected=ref ?: catalog.singleOrNull { it.url==url }
        busy=true
        dialog=""
        status="正在加载…"
        turning=scope.launch {
            try {
                persist()
                val loaded=when {
                    url.isBlank() -> dynamic(kind)
                    url==next && preload!=null && expected?.url!=ch.url -> preload!!.await().getOrElse { fetch(url) }
                    else -> fetch(url,expected)
                }
                ensureActive()
                check(epoch==Sites.session() && sameSession())
                require(loaded.entry!=ch.entry && loaded.body!=ch.body && webOrigin(loaded.url)==webOrigin(ch.url))
                if (expected!=null) require(loaded.entry==expected)
                else {
                    val n=chapterNumber(ch.name)
                    val m=chapterNumber(loaded.name)
                    require(loaded.name!=ch.name && (n==null || m==null || m==n+(if(kind=="next") 1 else -1)))
                }
                val fresh=s.record?.let { WebRecords.get(s.repo,it.id) }
                s.enter(loaded,fresh,position)
            } catch (e: Exception) {
                ensureActive()
                val n=chapterNumber(ch.name)
                verify=expected ?: if (n!=null) SiteChapter("第"+(n+if(kind=="next") 1 else -1)+"章",stableLink(url.ifBlank {ch.url})) else null
                status="未能确认目标章节，原位置已保留"
                preload=null
            } finally { busy=false }
        }
    }
    fun mark(i: Int) {
        target=i
        note=marks.highlightAt(markIndex,i)?.note.orEmpty()
        dialog="标注"
    }
    fun save(action: String) {
        if (busy) return
        busy=true
        scope.launch {
            try {
                val r=store(true,action=="离线")
                val i=r.book.online!!.entries.indexOf(ch.entry)
                check(i>=0)
                when(action) {
                    "书签" -> marks=annotation.toggleBookmark(r.id,i,target,ch.name,lines[target]).first
                    "划线","笔记" -> marks=annotation.upsertHighlight(r.id,i,target,ch.name,lines[target],HighlightColor.SAND,note)
                    "移除" -> marks=annotation.removeHighlight(r.id,i,target)
                }
                status=if(action=="入架") "已加入书架" else "已保存 · $action"
                dialog=""
            } catch (e: Exception) {
                status=if(s.record?.shelved==true) "已入架，操作未完成，请重试" else "未确认保存，请检查空间后重试"
            } finally {busy=false}
        }
    }

    Surface(Modifier.fillMaxSize(),color=colors.background,contentColor=colors.text) {
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                TextButton(onClick={finish(false)}) { Text("返回") }
                Column(Modifier.weight(1f)) {
                    Text((if(s.privateMode)"无痕 · " else "")+ch.name,maxLines=1,overflow=TextOverflow.Ellipsis)
                    Muted(ch.title.take(22))
                }
                if(current?.shelved!=true) TextButton(enabled=ready && !busy,onClick={save("入架")}) {Text("入架")}
                TextButton(onClick={dialog="更多"}) {Text("更多")}
            }
            if(s.review && !s.privateMode) Row(Modifier.horizontalScroll(rememberScrollState())) {
                TextButton(onClick={turn("jump",current?.entry)}) {Text("返回原进度")}
                TextButton(onClick={s.review=false}) {Text("从这里继续阅读")}
            }
            if (status.isNotBlank() || missing || verify!=null) {
                Row(Modifier.horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically) {
                    TextButton(onClick={status=""}) {Text(if(missing)"本章未完整 · 缺页" else status)}
                    if (missing) TextButton(onClick={verify=null;retry++}) {Text("重试")}
                    if (missing && ch.button("page").isNotBlank()) TextButton(enabled=!busy,onClick={
                        busy=true
                        scope.launch {
                            try {
                                val selector=ch.button("page")
                                require(s.call(view,"click",JSONObject().put("kind","page").put("selector",selector))=="true")
                                repeat(32) {
                                    delay(300)
                                    val response=s.detect(view)
                                    if (response!=null && response.name==ch.name && response.body !in ch.chunks &&
                                        response.high && response.title==ch.title && sameSession()) {
                                        val part=if (response.url in ch.visited) response.copy(url=response.url+"#part"+ch.chunks.size) else response
                                        s.chapter=ch.append(part)
                                        retry++
                                        return@launch
                                    }
                                }
                            } catch (e:Exception) { ensureActive() }
                            finally { busy=false }
                        }
                    }) { Text("加载下页") }
                    verify?.let { ref ->
                        TextButton(onClick={
                            s.startBlock=block
                            s.startOffset=offset
                            s.waiting=ref
                            if (view.url!=ref.url) view.loadUrl(ref.url)
                        }) {Text("网页验证")}
                    }
                }
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                @Composable fun paragraph(slice: PageSlice) {
                    val i=slice.localBlockIndex
                    val text=lines[i]
                    val excerpt=text.substring(slice.charStart,if(slice.charEnd<0)text.length else slice.charEnd)
                    val marked=marks.highlightAt(markIndex,i)!=null
                    Text((if(marks.hasBookmark(markIndex,i))"◆ " else "")+
                        (if(settings.firstLineIndent && slice.charStart==0)"　　" else "")+excerpt,
                        style=settings.bodyStyle(),modifier=Modifier.fillMaxWidth()
                            .background(if(marked)colors.accent.copy(alpha=.18f) else colors.background)
                            .combinedClickable(onClick={},onLongClick={mark(i)})
                            .padding(bottom=settings.paragraphSpacingDp.dp))
                }
                val margin=Modifier.fillMaxSize().padding(horizontal=settings.horizontalMarginDp.dp)
                if (settings.scrollMode) {
                    val list=rememberLazyListState(block.coerceIn(lines.indices),offset)
                    LaunchedEffect(jumpVersion) { if(jumpVersion>0) list.scrollToItem(block,offset) }
                    LaunchedEffect(list,lines.size) {
                        snapshotFlow { Triple(list.firstVisibleItemIndex,list.firstVisibleItemScrollOffset,
                            list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) }.collect { (b,o,last) ->
                            block=b;offset=o
                            if (last+1>=lines.size*.8) reached=true
                        }
                    }
                    LazyColumn(margin,state=list) { items(lines.size) { paragraph(PageSlice(it)) } }
                } else {
                    val width=maxWidth.value
                    val height=maxHeight.value
                    val pages=remember(lines,width,height,settings.fontSize) {
                        paginateChapterSlices(lines.mapIndexed { i,str ->Block(i,0,0,str.length.toLong(),BlockKind.PARAGRAPH) },
                            settings.fontSize,settings.lineSpacing,height+62f,width,settings.paragraphSpacingDp,settings.horizontalMarginDp) { lines[it.index] }
                    }
                    val pager=rememberPagerState(initialPage=pageIndexForBlockAndChar(pages,block,offset).coerceIn(pages.indices)) {pages.size}
                    LaunchedEffect(pages,jumpVersion) {
                        pager.scrollToPage(pageIndexForBlockAndChar(pages,block,offset).coerceIn(pages.indices))
                        snapshotFlow { pager.settledPage }.collect { page ->
                            val slice=pages.getOrNull(page)?.firstOrNull() ?: return@collect
                            block=slice.localBlockIndex;offset=slice.charStart
                            if(page+1>=pages.size*.8) reached=true
                        }
                    }
                    Text((pager.currentPage+1).toString()+" / "+pages.size,Modifier.align(Alignment.BottomCenter),color=colors.secondary)
                    HorizontalPager(pager,Modifier.fillMaxSize().padding(bottom=22.dp)) { p ->
                        Column(margin.verticalScroll(rememberScrollState())) { pages[p].forEach {paragraph(it)} }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly,verticalAlignment=Alignment.CenterVertically) {
                TextButton(enabled=ready && !busy && ch.complete && (prev.isNotBlank() || index<0 && ch.button("prev").isNotBlank()),onClick={turn("prev")}) {Text("上一章")}
                TextButton(onClick={dialog="目录"}) {Text("目录")}
                TextButton(enabled=ready,onClick={mark(block.coerceIn(lines.indices))}) {Text("标注")}
                TextButton(enabled=ready && !busy && ch.complete && (next.isNotBlank() || index<0 && ch.button("next").isNotBlank()),onClick={turn("next")}) {
                    Text(when {
                        !ch.complete -> "补页中"
                        index>=0 && index==catalog.lastIndex -> "已到末章"
                        else -> "下一章"
                    })
                }
            }
        }
    }
    if(dialog.isNotEmpty()) {
        fun dismiss() {if(!busy) dialog=""}
        AlertDialog(onDismissRequest=::dismiss,title={Text(dialog)},text={
            when(dialog) {
                "目录" -> Column {
                        val entries=catalog.ifEmpty { current?.book?.online?.entries ?: listOf(ch.entry) }
                        val position=entries.indexOf(ch.entry).coerceAtLeast(0)
                        val scroll=rememberLazyListState()
                        LaunchedEffect(entries.size) { scroll.scrollToItem(position) }
                            Text(when {
                                !ready -> "正在读取目录…"
                                catalog.isEmpty() -> "已确认 ${entries.size} 条，完整目录暂不可用"
                                else -> "目录共 ${entries.size} 条 · 当前第 ${index+1} 条"
                            })
                        if (ready && catalog.isEmpty() && ch.toc.isNotBlank()) {
                            TextButton(onClick={ready=false;directoryAttempt++}) {Text("重新读取目录")}
                        }
                        if (entries.size>12) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                            for ((label,i) in listOf("开头" to 0,"当前" to position,"末尾" to entries.lastIndex)) {
                                TextButton(onClick={scope.launch { scroll.scrollToItem(i) }}) { Text(label) }
                            }
                        }
                        LazyColumn(state=scroll) {
                            items(entries) { ref ->
                                TextButton(enabled=ref==ch.entry || ready && ch.complete && !busy,
                                    onClick={ if(ref==ch.entry) dismiss() else turn("jump",ref) }) {
                                    Text(if (ref==ch.entry) "当前 · "+ref.title else ref.title)
                                }
                            }
                        }
                }
                "书签与笔记" -> LazyColumn {
                        fun jump(i: Int,b: Int) {
                            val ref=current?.book?.online?.entries?.getOrNull(i) ?: return
                            if(ref==ch.entry) {
                                block=b.coerceIn(lines.indices)
                                offset=0
                                jumpVersion++
                                dialog=""
                            } else turn("jump",ref,b)
                        }
                        if(marks.bookmarks.isEmpty() && marks.highlights.isEmpty()) item {Text("暂无标注")}
                        items(marks.bookmarks) { b -> TextButton(onClick={ jump(b.chapterIndex,b.localBlockIndex) }) {Text(b.chapterTitle+" · "+b.excerpt)} }
                        items(marks.highlights) { h -> TextButton(onClick={ jump(h.chapterIndex,h.localBlockIndex) }) {Text(h.chapterTitle+" · "+h.note.ifBlank {h.excerpt})} }
                }
                "更多" -> Column(Modifier.verticalScroll(rememberScrollState())) {
                    TextButton(onClick={finish(true)}) {Text("查看当前章节原网页")}
                    TextButton(onClick={dialog="书签与笔记"}) {Text("书签与笔记")}
                    TextButton(onClick={offset=0;settings.updateScrollMode(!settings.scrollMode);dismiss()}) {Text(if(settings.scrollMode)"切换分页" else "切换滚动")}
                    Row {
                        TextButton(onClick={settings.font(-1)}) {Text("小字")}
                        TextButton(onClick={settings.font(1)}) {Text("大字")}
                    }
                    if (!s.privateMode) TextButton(enabled=ch.complete && ready && !busy,onClick={save("离线")}) {
                        Text(if(current?.shelved==true)"离线保存当前章" else "入架并离线保存当前章")
                    }
                    if(catalog.isNotEmpty()) Text("范围下载和追更可在入架后从追更管理操作")
                }
                else -> Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(lines[target].take(160))
                    OutlinedTextField(note,{note=it},label={Text("笔记（选填）")})
                    if(current?.shelved!=true) Text("加入书架并保存 · 不下载整书")
                    if(s.privateMode) Text("无痕阅读中保存会留下书籍信息、位置、摘录或笔记，不保存本次进度和整章正文。")
                    if(status.isNotBlank()) Text(status)
                    TextButton(enabled=ready && !busy,onClick={save("书签")}) {Text(if(marks.hasBookmark(markIndex,target))"取消书签" else "确认保存书签")}
                    TextButton(enabled=ready && !busy,onClick={save(if(note.isBlank())"划线" else "笔记")}) {Text(if(note.isBlank())"确认划线" else "确认保存笔记")}
                    if(marks.highlightAt(markIndex,target)!=null) TextButton(enabled=!busy,onClick={save("移除")}) {Text("移除划线与笔记")}
                }
            }
        },confirmButton={TextButton(onClick=::dismiss){Text("关闭")}})
    }
}
