package com.yueye.reader.ui

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.yueye.reader.LocalVolumeKeyDispatcher
import com.yueye.reader.data.AnnotationRepository
import com.yueye.reader.data.BookAnnotations
import com.yueye.reader.data.HighlightColor
import com.yueye.reader.online.Online
import com.yueye.reader.online.SiteChapter
import com.yueye.reader.online.Sites
import com.yueye.reader.online.WebChapter
import com.yueye.reader.online.WebFetch
import com.yueye.reader.online.WebRecord
import com.yueye.reader.online.WebRecords
import com.yueye.reader.online.chapterNumber
import com.yueye.reader.online.stableLink
import com.yueye.reader.online.webOrigin
import com.yueye.reader.tts.ReaderTtsManager
import com.yueye.reader.tts.WebTtsChapterData
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

private enum class WebSheetType {
    NONE,
    APPEARANCE,
    FULL_STUDIO,
    MORE,
    ANNOTATION,
    MARKS,
    TTS_OPTIONS
}

private data class WebAnnotationTarget(
    val chapter: WebChapter,
    val localBlockIndex: Int,
    val excerpt: String
)

@Composable
internal fun WebReader(s: WebSession, view: WebView, chapter: WebChapter, exit: (Boolean) -> Unit) {
    val lock = remember { Mutex() }
    WebChapterReader(s, view, chapter, s.settings, lock, exit)
}

@Composable
private fun WebChapterReader(
    s: WebSession,
    view: WebView,
    initialChapter: WebChapter,
    settings: ReaderSettings,
    lock: Mutex,
    exit: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val animationsEnabled = rememberAnimationsEnabled()
    val palette = settings.palette(forReader = true)
    val colors = palette.toReaderColors()
    val btnStyle = LocalAppearanceStyle.current.buttonStyle

    var activeChapter by remember { mutableStateOf(initialChapter) }
    val activeLines = remember(activeChapter.body) { splitWebChapterLines(activeChapter.body) }
    val activeKey = remember(activeChapter) { webChapterKey(activeChapter) }

    val annotation = remember { AnnotationRepository() }
    var marks by remember { mutableStateOf(BookAnnotations()) }

    var block by remember { mutableIntStateOf(s.startBlock) }
    var offset by remember { mutableIntStateOf(s.startOffset) }
    var pendingJumpToEnd by remember { mutableStateOf(s.startAtEnd) }
    var pendingCharOffset by remember { mutableIntStateOf(if (!settings.scrollMode && s.startOffset > 0) s.startOffset else -1) }
    var jumpVersion by remember { mutableIntStateOf(0) }

    var showChrome by remember { mutableStateOf(false) }
    var activeSheet by remember { mutableStateOf(WebSheetType.NONE) }
    var annotationTarget by remember { mutableStateOf<WebAnnotationTarget?>(null) }
    var noteDraft by remember { mutableStateOf("") }

    var status by remember { mutableStateOf("") }
    var statusJob by remember { mutableStateOf<Job?>(null) }
    fun showHint(msg: String) {
        statusJob?.cancel()
        status = msg
        if (msg.isNotBlank()) {
            statusJob = scope.launch {
                delay(2600)
                if (status == msg) status = ""
            }
        }
    }

    var turning by remember { mutableStateOf<Job?>(null) }
    var busy by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    var missing by remember { mutableStateOf(false) }
    var verify by remember { mutableStateOf<SiteChapter?>(null) }

    var catalog by remember { mutableStateOf(s.record?.book?.online?.takeIf { it.reliable }?.entries.orEmpty()) }
    var ready by remember { mutableStateOf(false) }
    var directoryAttempt by remember { mutableIntStateOf(0) }
    var saved by remember { mutableStateOf(false) }

    val current = s.record
    val index = catalog.indexOf(activeChapter.entry)
    val canWrite = !s.privateMode && !s.review
    val latest by rememberUpdatedState(activeChapter)

    // 原站末章的“下一章”可能实际指回目录，已定位时只认目录内相邻项。
    val nextUrl = if (index >= 0) catalog.getOrNull(index + 1)?.url.orEmpty() else activeChapter.next
    val prevUrl = if (index >= 0) catalog.getOrNull(index - 1)?.url.orEmpty() else activeChapter.prev
    var preload by remember { mutableStateOf<Deferred<Result<WebChapter>>?>(null) }
    var preloadUrl by remember { mutableStateOf("") }

    fun clearPreload(cancel: Boolean = false) {
        if (cancel) preload?.cancel()
        preload = null
        preloadUrl = ""
    }

    val rule = remember { s.savedRule(initialChapter) }
    val cookie = remember { CookieManager.getInstance().getCookie(initialChapter.url) }
    fun sameSession(targetUrl: String = activeChapter.url) = CookieManager.getInstance().getCookie(targetUrl) == cookie
    val epoch = remember { Sites.session() }

    // 连续跨章滚动 3 章滑动窗口状态
    var streamChapters by remember {
        mutableStateOf(
            listOf(
                WebStreamChapter(
                    chapter = initialChapter,
                    lines = splitWebChapterLines(initialChapter.body),
                    catalogIndex = catalog.indexOf(initialChapter.entry)
                )
            )
        )
    }
    var streamLoadError by remember { mutableStateOf<String?>(null) }
    var streamPreloadingKey by remember { mutableStateOf<String?>(null) }
    var streamPreloadJob by remember { mutableStateOf<Job?>(null) }
    var streamPendingEvictionDelta by remember { mutableIntStateOf(0) }
    var streamJumpRequest by remember { mutableStateOf<Pair<String, Int>?>(null) }

    // 网页听书状态
    val ttsState by ReaderTtsManager.state.collectAsState()
    val ttsActiveForWeb = ttsState.active && ttsState.isWebSession
    var ttsBarExpanded by remember { mutableStateOf(false) }
    var ttsAutoFollow by remember { mutableStateOf(true) }
    var notifPermissionPrompted by remember { mutableStateOf(false) }
    var pendingTtsStartTarget by remember { mutableStateOf<Pair<Int, Int>?>(null) }

    LaunchedEffect(activeChapter) {
        s.chapter = activeChapter
    }

    // 屏幕常亮与沉浸式系统栏适配
    DisposableEffect(settings.keepAwake, context) {
        val window = (context as? Activity)?.window
        if (settings.keepAwake) window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val shouldHideBars = settings.immersiveMode &&
        !showChrome &&
        drawerState.currentValue == DrawerValue.Closed &&
        drawerState.targetValue == DrawerValue.Closed &&
        activeSheet == WebSheetType.NONE

    DisposableEffect(shouldHideBars, palette.isDark, context) {
        val window = (context as? Activity)?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.isAppearanceLightStatusBars = !palette.isDark
            controller.isAppearanceLightNavigationBars = !palette.isDark
            if (shouldHideBars) {
                controller.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose { }
    }

    DisposableEffect(Unit) {
        onDispose {
            statusJob?.cancel()
            streamPreloadJob?.cancel()
            turning?.cancel()
            clearPreload(cancel = true)
            ReaderTtsManager.stopWebSession()
            if (s.privateMode) {
                streamChapters = emptyList()
            }
            val window = (context as? Activity)?.window
            if (window != null) {
                WindowCompat.getInsetsController(window, window.decorView)
                    .show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    suspend fun store(
        chapterToSave: WebChapter = latest,
        blockIdx: Int = block,
        offsetVal: Int = offset,
        shelf: Boolean = false,
        pin: Boolean = false
    ): WebRecord = lock.withLock {
        check(epoch == Sites.session() && sameSession(chapterToSave.url)) { "登录已变化" }
        val write = !s.privateMode && !s.review
        val r = WebRecords.save(
            s.repo,
            s.record,
            chapterToSave,
            catalog,
            shelf,
            s.privateMode,
            blockIdx,
            offsetVal,
            write,
            pin,
            !settings.scrollMode
        )
        s.record = r
        if (write) saved = true
        r
    }

    suspend fun persist(
        chapterToSave: WebChapter = latest,
        blockIdx: Int = block,
        offsetVal: Int = offset
    ) {
        if (!canWrite || !chapterToSave.complete || !ready) return
        if (!saved) {
            store(chapterToSave, blockIdx, offsetVal)
            return
        }
        lock.withLock {
            check(epoch == Sites.session() && sameSession(chapterToSave.url)) { "登录已变化" }
            val r = s.record ?: return
            val m = r.book.online ?: return
            val idx = m.entries.indexOf(chapterToSave.entry)
            if (idx !in m.entries.indices) {
                val updated = WebRecords.save(
                    s.repo, r, chapterToSave, catalog, r.shelved, s.privateMode,
                    blockIdx, offsetVal, true, false, !settings.scrollMode
                )
                s.record = updated
                return
            }
            WebRecords.move(s.repo, r, idx, m.entries.size, chapterToSave, blockIdx, offsetVal, !settings.scrollMode)
        }
    }

    fun finish(web: Boolean) {
        if (busy) return
        busy = true
        statusJob?.cancel()
        streamPreloadJob?.cancel()
        turning?.cancel()
        clearPreload(cancel = true)
        ReaderTtsManager.stopWebSession()
        if (s.privateMode) {
            streamChapters = emptyList()
        }
        scope.launch {
            runCatching { persist() }.onFailure {
                android.widget.Toast.makeText(view.context, "未保存本次进度，原数据已保留", android.widget.Toast.LENGTH_LONG).show()
            }
            exit(web)
        }
    }

    BackHandler {
        when {
            drawerState.isOpen -> scope.launch { drawerState.close() }
            activeSheet != WebSheetType.NONE -> activeSheet = WebSheetType.NONE
            showChrome -> showChrome = false
            turning?.isActive == true -> {
                turning?.cancel()
                showHint("已取消翻章")
            }
            else -> finish(false)
        }
    }

    LaunchedEffect(directoryAttempt) {
        if (catalog.isEmpty() && activeChapter.toc.isNotEmpty()) {
            catalog = runCatching { withContext(Dispatchers.IO) { WebFetch.directory(activeChapter.toc) } }
                .getOrDefault(emptyList()).takeIf { activeChapter.entry in it }.orEmpty()
        }
        ready = true
    }

    LaunchedEffect(current?.id) {
        if (current != null) marks = annotation.load(current.id)
    }

    LaunchedEffect(activeChapter.complete, activeKey, ready, canWrite, block, offset) {
        if (canWrite && activeChapter.complete && ready) {
            if (saved) delay(220)
            runCatching { persist() }.onFailure {
                if (isActive) showHint("进度保存失败，原版已保留。请检查空间或核对章节")
            }
        }
    }

    // 分页补全（同一章节未完整时连续补全）
    LaunchedEffect(retry, activeKey) {
        missing = false
        var part = latest
        while (!part.complete) {
            try {
                require(part.page.isNotBlank() && part.page !in part.visited)
                val more = withContext(Dispatchers.IO) { WebFetch.read(part.page, rule) }
                ensureActive()
                check(epoch == Sites.session() && sameSession(part.url))
                part = part.append(more)
                activeChapter = part
                s.chapter = part
                streamChapters = streamChapters.map { sc ->
                    if (sc.chapter.entry == part.entry) sc.copy(chapter = part, lines = splitWebChapterLines(part.body))
                    else sc
                }
            } catch (_: Exception) {
                ensureActive()
                missing = true
                if (part.page.isNotBlank()) verify = SiteChapter(part.name, stableLink(part.page))
                break
            }
        }
    }

    suspend fun fetchChapter(url: String, targetRef: SiteChapter? = null): WebChapter {
        check(epoch == Sites.session() && sameSession(url))
        val record = s.record
        val entries = record?.book?.online?.entries.orEmpty()
        val i = if (targetRef != null) entries.indexOf(targetRef) else entries.indices.singleOrNull { entries[it].url == url } ?: -1
        if (record != null && i >= 0) WebRecords.cached(record, i)?.let { return it }
        if (record != null && i >= 0 && record.book.online!!.pendingFrom in 0..i) {
            Online.checkUpdate(record.book)
            val updated = WebRecords.get(s.repo, record.id) ?: error("书籍已移除")
            check(updated.book.online!!.conflict.isBlank())
            s.record = updated
        }
        val result = withContext(Dispatchers.IO) { WebFetch.read(url, rule) }
        check(epoch == Sites.session() && sameSession(url))
        return result.copy(title = activeChapter.title, toc = activeChapter.toc)
    }

    // 预加载下一章（分页或滚动到 80% 均复用单次去重请求）
    fun triggerSinglePreload(targetUrl: String) {
        if (targetUrl.isBlank()) return
        if (preload != null && preloadUrl == targetUrl) return
        val curIdx = catalog.indexOf(activeChapter.entry)
        val pendingFrom = current?.book?.online?.pendingFrom ?: -1
        if (curIdx >= 0 && pendingFrom in 0..(curIdx + 1)) return
        if (activeChapter.button("next").isNotBlank()) return
        if (runCatching { stableLink(targetUrl) == targetUrl && webOrigin(targetUrl) == webOrigin(activeChapter.url) }.getOrDefault(false).not()) return
        if (targetUrl == activeChapter.url) return
        clearPreload(cancel = true)
        preloadUrl = targetUrl
        preload = scope.async { runCatching { fetchChapter(targetUrl) } }
    }

    suspend fun dynamicTurn(baseChapter: WebChapter, kind: String): WebChapter {
        val before = s.detect(view)
        require(before?.entry == baseChapter.entry)
        val selector = baseChapter.button(kind)
        require(selector.isNotBlank() && s.call(view, "click", JSONObject().put("kind", kind).put("selector", selector)) == "true")
        for (attempt in 0..35) {
            delay(280)
            val result = s.detect(view) ?: continue
            if (result.body == baseChapter.body || result.name == baseChapter.name || !result.high || result.title != baseChapter.title) continue
            val n = chapterNumber(baseChapter.name) ?: error("无法确认顺序")
            if (chapterNumber(result.name) == n + if (kind == "next") 1 else -1) return result
        }
        error("等待网站超时")
    }

    fun loadDynamicPage() {
        if (busy) return
        busy = true
        turning = scope.launch {
            try {
                val base = latest
                val selector = base.button("page")
                require(selector.isNotBlank() && s.call(view, "click", JSONObject().put("kind", "page").put("selector", selector)) == "true")
                repeat(32) {
                    delay(300)
                    val response = s.detect(view)
                    if (response != null && response.name == base.name &&
                        response.body !in base.chunks && response.high &&
                        response.title == base.title && sameSession(response.url)
                    ) {
                        val part = if (response.url in base.visited) {
                            response.copy(url = response.url + "#part" + base.chunks.size)
                        } else response
                        val appended = base.append(part)
                        activeChapter = appended
                        s.chapter = appended
                        streamChapters = streamChapters.map { sc ->
                            if (sc.chapter.entry == appended.entry) sc.copy(chapter = appended, lines = splitWebChapterLines(appended.body))
                            else sc
                        }
                        retry++
                        return@launch
                    }
                }
            } catch (_: Exception) {
                ensureActive()
            } finally {
                busy = false
            }
        }
    }

    fun switchReadingMode(nextScroll: Boolean) {
        if (nextScroll == settings.scrollMode) return
        if (nextScroll) {
            val pos = convertPaginatedToScrollPosition(
                chapterKey = activeKey,
                currentPageSlices = emptyList(),
                fallbackBlockIndex = block,
                lineCount = activeLines.size
            )
            block = pos.blockIndex
            offset = 0
            streamJumpRequest = activeKey to pos.blockIndex
        } else {
            val pos = convertScrollToPaginatedPosition(
                chapterKey = activeKey,
                firstVisibleBlockIndex = block,
                lineCount = activeLines.size
            )
            block = pos.blockIndex
            offset = pos.charOffset
            pendingCharOffset = pos.charOffset
        }
        settings.updateScrollMode(nextScroll)
        jumpVersion++
    }

    fun switchToLoadedChapter(
        loaded: WebChapter,
        targetBlock: Int? = null,
        toEnd: Boolean = false
    ) {
        val targetLines = splitWebChapterLines(loaded.body)
        val nextBlock = (targetBlock ?: 0).coerceIn(0, (targetLines.size - 1).coerceAtLeast(0))
        activeChapter = loaded
        s.chapter = loaded
        s.startBlock = nextBlock
        s.startOffset = 0
        s.startAtEnd = toEnd
        s.review = s.record?.reviewing(loaded) == true
        block = nextBlock
        offset = 0
        pendingJumpToEnd = toEnd
        pendingCharOffset = -1
        clearPreload(cancel = true)
        verify = null
        missing = false
        streamLoadError = null
        streamPreloadingKey = null
        streamPendingEvictionDelta = 0
        streamChapters = listOf(
            WebStreamChapter(
                chapter = loaded,
                lines = targetLines,
                catalogIndex = catalog.indexOf(loaded.entry)
            )
        )
        streamJumpRequest = webChapterKey(loaded) to nextBlock
        jumpVersion++
    }

    fun turn(kind: String, ref: SiteChapter? = null, position: Int? = null, toEnd: Boolean = false) {
        if (busy || !activeChapter.complete || !ready) return
        val url = ref?.url ?: if (kind == "next") nextUrl else prevUrl
        val expected = ref ?: catalog.singleOrNull { it.url == url }
        busy = true
        activeSheet = WebSheetType.NONE
        showChrome = false
        showHint("正在加载…")
        turning = scope.launch {
            try {
                persist()
                val loaded = when {
                    url.isBlank() -> dynamicTurn(activeChapter, kind)
                    url == nextUrl && preload != null && preloadUrl == url && expected?.url != activeChapter.url -> {
                        val preRes = preload!!.await()
                        clearPreload()
                        preRes.getOrElse { fetchChapter(url, expected) }
                    }
                    else -> fetchChapter(url, expected)
                }
                ensureActive()
                check(epoch == Sites.session() && sameSession(loaded.url))
                require(loaded.entry != activeChapter.entry && loaded.body != activeChapter.body && webOrigin(loaded.url) == webOrigin(activeChapter.url))
                if (expected != null) require(loaded.entry == expected)
                else {
                    val n = chapterNumber(activeChapter.name)
                    val m = chapterNumber(loaded.name)
                    require(loaded.name != activeChapter.name && (n == null || m == null || m == n + (if (kind == "next") 1 else -1)))
                }
                s.record = s.record?.let { WebRecords.get(s.repo, it.id) }
                status = ""
                switchToLoadedChapter(loaded, targetBlock = position, toEnd = toEnd)
            } catch (_: Exception) {
                ensureActive()
                val n = chapterNumber(activeChapter.name)
                verify = expected ?: if (n != null) {
                    SiteChapter("第" + (n + if (kind == "next") 1 else -1) + "章", stableLink(url.ifBlank { activeChapter.url }))
                } else null
                showHint("未能确认目标章节，原位置已保留")
                clearPreload(cancel = true)
            } finally {
                busy = false
            }
        }
    }

    fun openAnnotation(targetChapter: WebChapter, localIdx: Int) {
        val chLines = splitWebChapterLines(targetChapter.body)
        if (chLines.isEmpty()) return
        val safeIdx = localIdx.coerceIn(0, chLines.lastIndex)
        val chMarkIdx = s.record?.book?.online?.entries?.indexOf(targetChapter.entry) ?: -1
        annotationTarget = WebAnnotationTarget(targetChapter, safeIdx, chLines[safeIdx])
        noteDraft = marks.highlightAt(chMarkIdx, safeIdx)?.note.orEmpty()
        activeSheet = WebSheetType.ANNOTATION
    }

    fun saveAnnotationOrShelf(action: String) {
        if (busy) return
        val targetInfo = annotationTarget
        val targetChapter = targetInfo?.chapter ?: activeChapter
        val targetBlock = targetInfo?.localBlockIndex ?: block
        val targetLines = splitWebChapterLines(targetChapter.body)
        busy = true
        scope.launch {
            try {
                val r = store(targetChapter, targetBlock, offset, shelf = true, pin = action == "离线")
                val i = r.book.online!!.entries.indexOf(targetChapter.entry)
                check(i >= 0)
                val lineText = targetLines.getOrNull(targetBlock).orEmpty()
                when (action) {
                    "书签" -> marks = annotation.toggleBookmark(r.id, i, targetBlock, targetChapter.name, lineText).first
                    "划线", "笔记" -> marks = annotation.upsertHighlight(r.id, i, targetBlock, targetChapter.name, lineText, HighlightColor.SAND, noteDraft)
                    "移除" -> marks = annotation.removeHighlight(r.id, i, targetBlock)
                }
                showHint(if (action == "入架") "已加入书架" else "已保存 · $action")
                activeSheet = WebSheetType.NONE
            } catch (_: Exception) {
                showHint(if (s.record?.shelved == true) "已入架，操作未完成，请重试" else "未确认保存，请检查空间后重试")
            } finally {
                busy = false
            }
        }
    }

    val webTtsProvider = rememberWebTtsChapterProvider(
        scope = scope,
        getStreamChapters = { streamChapters },
        setStreamChapters = { streamChapters = it },
        addEvictionDelta = { streamPendingEvictionDelta += it },
        getActiveChapter = { activeChapter },
        setActiveChapter = { ch ->
            activeChapter = ch
            s.chapter = ch
        },
        getCatalog = { catalog },
        getPendingFrom = { s.record?.book?.online?.pendingFrom ?: -1 },
        isMissing = { missing },
        isScrollMode = { settings.scrollMode },
        isPrivateMode = { s.privateMode },
        isReviewMode = { s.review },
        getPreload = { preloadUrl to preload },
        clearPreload = { clearPreload() },
        fetchChapter = { url, ref -> fetchChapter(url, ref) },
        persistChapter = { ch, blk, off -> persist(ch, blk, off) },
        onSyncSwitchedUi = { _, chapterKey, localBlockIndex, rawCharOffset ->
            block = localBlockIndex
            offset = if (settings.scrollMode) 0 else rawCharOffset
            pendingCharOffset = if (settings.scrollMode) -1 else rawCharOffset
            if (settings.scrollMode) {
                streamJumpRequest = chapterKey to localBlockIndex
            } else {
                jumpVersion++
            }
        }
    )

    fun startWebTtsNow(startBlockIdx: Int, startChar: Int) {
        ttsAutoFollow = true
        ttsBarExpanded = true
        showChrome = false
        val chData = WebTtsChapterData(
            chapterKey = activeKey,
            bookTitle = activeChapter.title,
            chapterTitle = activeChapter.name,
            chapterIndex = catalog.indexOf(activeChapter.entry),
            lines = activeLines,
            isComplete = activeChapter.complete
        )
        ReaderTtsManager.startWeb(
            context = context,
            chapter = chData,
            privateMode = s.privateMode,
            speechRate = settings.ttsSpeechRate,
            voiceName = settings.ttsVoiceName,
            startLocalBlock = startBlockIdx,
            startRawCharOffset = startChar,
            pitch = settings.ttsPitch,
            provider = webTtsProvider
        )
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        val pending = pendingTtsStartTarget ?: (block to 0)
        pendingTtsStartTarget = null
        startWebTtsNow(pending.first, pending.second)
    }

    fun requestStartOrToggleTts() {
        if (ttsActiveForWeb) {
            showChrome = false
            ttsBarExpanded = true
            ReaderTtsManager.togglePlayPause()
            return
        }
        val startBlk = block.coerceIn(0, (activeLines.size - 1).coerceAtLeast(0))
        val startChar = if (settings.scrollMode) 0 else offset.coerceAtLeast(0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notifPermissionPrompted) {
            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notifPermissionPrompted = true
                pendingTtsStartTarget = startBlk to startChar
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        startWebTtsNow(startBlk, startChar)
    }

    // 网页听书播完末章/休眠到期时 stop() 会将 active/isWebSession 置 false，此处兼容消费末态提示
    LaunchedEffect(ttsState.statusMessage) {
        val msg = ttsState.statusMessage
        if (!msg.isNullOrBlank() && (ttsState.isWebSession || !ttsState.active)) {
            showHint(msg)
            ReaderTtsManager.clearStatusMessage()
        }
    }

    // 音量键翻页
    val volumeDispatcher = LocalVolumeKeyDispatcher.current
    var activeVolumeTurnHandler by remember { mutableStateOf<((Boolean) -> Unit)?>(null) }
    val canHandleVolume by rememberUpdatedState(
        settings.volumeKeyPaging &&
            !settings.scrollMode &&
            drawerState.isClosed &&
            activeSheet == WebSheetType.NONE
    )
    DisposableEffect(volumeDispatcher) {
        val handler: (Boolean) -> Boolean = { isDown ->
            val turnFn = activeVolumeTurnHandler
            if (canHandleVolume && turnFn != null) {
                turnFn(isDown)
                true
            } else {
                false
            }
        }
        volumeDispatcher?.handler = handler
        onDispose {
            if (volumeDispatcher?.handler === handler) volumeDispatcher.handler = null
        }
    }

    val entriesForDrawer = remember(catalog, s.record, activeChapter) {
        catalog.ifEmpty { s.record?.book?.online?.entries ?: listOf(activeChapter.entry) }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = drawerState.isOpen,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = colors.background,
                drawerContentColor = colors.text,
                modifier = Modifier.widthIn(max = 330.dp)
            ) {
                WebCatalogDrawerContent(
                    bookTitle = activeChapter.title,
                    activeChapter = activeChapter,
                    entries = entriesForDrawer,
                    hasFullCatalog = catalog.isNotEmpty(),
                    ready = ready,
                    busy = busy,
                    isDrawerOpen = drawerState.isOpen,
                    colors = colors,
                    btnStyle = btnStyle,
                    onClose = { scope.launch { drawerState.close() } },
                    onRetryDirectory = {
                        ready = false
                        directoryAttempt++
                    },
                    onSelectChapter = { ref ->
                        scope.launch { drawerState.close() }
                        turn("jump", ref)
                    }
                )
            }
        }
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = colors.background,
            contentColor = colors.text
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .paperTexture(palette.effectiveTexture, palette.isDark)
            ) {
                val statusPad = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
                val navPad = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                val bodyStyle = settings.bodyStyle()

                // 主阅读内容区
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = statusPad + 12.dp, bottom = navPad + 28.dp)
                ) {
                    val viewportWidthDp = maxWidth.value
                    val viewportHeightDp = maxHeight.value

                    if (settings.scrollMode) {
                        WebStreamReaderView(
                            scope = scope,
                            settings = settings,
                            palette = palette,
                            colors = colors,
                            btnStyle = btnStyle,
                            bodyStyle = bodyStyle,
                            animationsEnabled = animationsEnabled,
                            activeChapter = activeChapter,
                            activeKey = activeKey,
                            initialBlock = block,
                            initialOffset = offset,
                            currentRecord = current,
                            marks = marks,
                            catalog = catalog,
                            ready = ready,
                            busy = busy,
                            missing = missing,
                            verify = verify,
                            showChrome = showChrome,
                            streamChapters = streamChapters,
                            streamLoadError = streamLoadError,
                            streamPreloadingKey = streamPreloadingKey,
                            streamPendingEvictionDelta = streamPendingEvictionDelta,
                            streamJumpRequest = streamJumpRequest,
                            ttsActiveForWeb = ttsActiveForWeb,
                            ttsAutoFollow = ttsAutoFollow,
                            ttsState = ttsState,
                            getPreload = { preloadUrl to preload },
                            clearPreload = { clearPreload() },
                            fetchChapter = { url, ref -> fetchChapter(url, ref) },
                            onUpdateStreamChapters = { streamChapters = it },
                            onAddEvictionDelta = { streamPendingEvictionDelta += it },
                            onConsumeEvictionDelta = { streamPendingEvictionDelta = 0 },
                            onConsumeJumpRequest = { streamJumpRequest = null },
                            onSetPreloadingKey = { streamPreloadingKey = it },
                            onSetPreloadJob = { job ->
                                streamPreloadJob?.cancel()
                                streamPreloadJob = job
                            },
                            onSetLoadError = { streamLoadError = it },
                            onSetVerify = { verify = it },
                            onActivePositionChanged = { matchedChapter, localBlk, pxOff ->
                                if (matchedChapter.entry != activeChapter.entry) {
                                    activeChapter = matchedChapter
                                    s.chapter = matchedChapter
                                    s.review = s.record?.reviewing(matchedChapter) == true
                                }
                                block = localBlk
                                offset = pxOff
                            },
                            onToggleChrome = { showChrome = it },
                            onOpenAnnotation = ::openAnnotation,
                            onManualNextDynamic = { turn("next") },
                            onRetryIncomplete = {
                                verify = null
                                retry++
                            },
                            onDynamicPage = ::loadDynamicPage,
                            onOpenVerify = {
                                val ref = verify ?: SiteChapter(activeChapter.name, stableLink(activeChapter.url))
                                ReaderTtsManager.stopWebSession()
                                s.startBlock = block
                                s.startOffset = offset
                                s.waiting = ref
                                if (view.url != ref.url) view.loadUrl(ref.url)
                            }
                        )
                    } else {
                        WebPagedReaderView(
                            scope = scope,
                            settings = settings,
                            palette = palette,
                            colors = colors,
                            bodyStyle = bodyStyle,
                            animationsEnabled = animationsEnabled,
                            viewportWidthDp = viewportWidthDp,
                            viewportHeightDp = viewportHeightDp,
                            activeChapter = activeChapter,
                            activeLines = activeLines,
                            activeKey = activeKey,
                            catalog = catalog,
                            catalogIndex = index,
                            prevUrl = prevUrl,
                            nextUrl = nextUrl,
                            currentRecord = current,
                            marks = marks,
                            block = block,
                            offset = offset,
                            pendingJumpToEnd = pendingJumpToEnd,
                            pendingCharOffset = pendingCharOffset,
                            jumpVersion = jumpVersion,
                            showChrome = showChrome,
                            busy = busy,
                            ready = ready,
                            ttsActiveForWeb = ttsActiveForWeb,
                            ttsAutoFollow = ttsAutoFollow,
                            ttsState = ttsState,
                            onConsumeJumpTargets = {
                                pendingJumpToEnd = false
                                pendingCharOffset = -1
                            },
                            onPageSettled = { localBlk, charStart ->
                                block = localBlk
                                offset = charStart
                            },
                            onTriggerPreload = ::triggerSinglePreload,
                            onShowChromeChange = { showChrome = it },
                            onTurnChapter = { kind, toEnd -> turn(kind = kind, toEnd = toEnd) },
                            onShowHint = ::showHint,
                            onOpenAnnotation = ::openAnnotation,
                            onBindVolumeTurnHandler = { activeVolumeTurnHandler = it }
                        )
                    }
                }

                // 常驻极简状态提示胶囊（缺页/验证/提示信息，不影响正文）
                if (status.isNotBlank() || missing || verify != null || (s.review && !s.privateMode)) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = statusPad + if (showChrome) 70.dp else 8.dp, start = 14.dp, end = 14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (s.review && !s.privateMode) {
                            Surface(
                                shape = chipShape(btnStyle),
                                color = colors.surface,
                                border = BorderStroke(1.dp, colors.line)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("正在回看历史章", fontSize = 12.sp, color = colors.secondary)
                                    TextButton(onClick = { turn("jump", current?.entry) }) {
                                        Text("回原进度", color = colors.accent, fontSize = 12.sp)
                                    }
                                    TextButton(onClick = { s.review = false }) {
                                        Text("从此续读", color = colors.text, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                        if (status.isNotBlank() || missing || verify != null) {
                            Surface(
                                shape = chipShape(btnStyle),
                                color = colors.surface,
                                border = BorderStroke(1.dp, colors.line)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .horizontalScroll(rememberScrollState())
                                        .padding(horizontal = 10.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    TextButton(onClick = { status = "" }) {
                                        Text(
                                            text = if (missing) "本章未完整 · 缺页" else status,
                                            fontSize = 12.sp,
                                            color = colors.text
                                        )
                                    }
                                    if (missing) {
                                        TextButton(onClick = { verify = null; retry++ }) {
                                            Text("重试", fontSize = 12.sp, color = colors.accent)
                                        }
                                    }
                                    if (missing && activeChapter.button("page").isNotBlank()) {
                                        TextButton(enabled = !busy, onClick = ::loadDynamicPage) {
                                            Text("加载下页", fontSize = 12.sp, color = colors.accent)
                                        }
                                    }
                                    verify?.let { ref ->
                                        TextButton(onClick = {
                                            ReaderTtsManager.stopWebSession()
                                            s.startBlock = block
                                            s.startOffset = offset
                                            s.waiting = ref
                                            if (view.url != ref.url) view.loadUrl(ref.url)
                                        }) {
                                            Text("网页验证", fontSize = 12.sp, color = colors.accent)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 悬浮沉浸顶栏
                AnimatedVisibility(
                    visible = showChrome,
                    enter = if (animationsEnabled) {
                        slideInVertically(tween(MotionTokens.STANDARD_MS, easing = MotionTokens.PaperEase)) { -it } +
                            fadeIn(tween(MotionTokens.MICRO_MS + 40))
                    } else EnterTransition.None,
                    exit = if (animationsEnabled) {
                        slideOutVertically(tween(MotionTokens.MICRO_MS + 40, easing = MotionTokens.PaperEase)) { -it } +
                            fadeOut(tween(MotionTokens.MICRO_MS))
                    } else ExitTransition.None,
                    modifier = Modifier.align(Alignment.TopCenter)
                ) {
                    Surface(
                        color = colors.surface,
                        border = BorderStroke(1.dp, colors.line),
                        shadowElevation = 4.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = statusPad + 4.dp, bottom = 6.dp, start = 6.dp, end = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = { finish(false) }) {
                                AppIcon(AppIconToken.ARROW_BACK, contentDescription = "返回", tint = colors.text)
                            }
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (s.privateMode) {
                                        Surface(
                                            shape = chipShape(btnStyle),
                                            color = colors.background,
                                            border = BorderStroke(1.dp, colors.line)
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                                            ) {
                                                AppIcon(AppIconToken.VISIBILITY_OFF, contentDescription = null, size = 12.dp, tint = colors.accent)
                                                Text("无痕", fontSize = 10.5.sp, color = colors.accent, fontWeight = FontWeight.Medium)
                                            }
                                        }
                                    }
                                    Text(
                                        text = activeChapter.name,
                                        fontSize = 14.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.text,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = activeChapter.title,
                                    fontSize = 11.5.sp,
                                    color = colors.secondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (current?.shelved != true) {
                                TextButton(
                                    enabled = ready && !busy,
                                    onClick = {
                                        annotationTarget = null
                                        saveAnnotationOrShelf("入架")
                                    }
                                ) {
                                    Text("入架", color = colors.accent)
                                }
                            }
                            IconButton(onClick = { activeSheet = WebSheetType.MORE }) {
                                AppIcon(AppIconToken.MORE_VERT, contentDescription = "更多操作", tint = colors.text)
                            }
                        }
                    }
                }

                // 悬浮沉浸底栏
                AnimatedVisibility(
                    visible = showChrome,
                    enter = if (animationsEnabled) {
                        slideInVertically(tween(MotionTokens.STANDARD_MS, easing = MotionTokens.PaperEase)) { it } +
                            fadeIn(tween(MotionTokens.MICRO_MS + 40))
                    } else EnterTransition.None,
                    exit = if (animationsEnabled) {
                        slideOutVertically(tween(MotionTokens.MICRO_MS + 40, easing = MotionTokens.PaperEase)) { it } +
                            fadeOut(tween(MotionTokens.MICRO_MS))
                    } else ExitTransition.None,
                    modifier = Modifier.align(Alignment.BottomCenter)
                ) {
                    Surface(
                        shape = cardShape(btnStyle),
                        color = colors.surface,
                        border = BorderStroke(1.dp, colors.line),
                        shadowElevation = 8.dp,
                        modifier = Modifier
                            .widthIn(max = 460.dp)
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 14.dp, bottom = navPad + 8.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                val canPrev = ready && !busy && activeChapter.complete && (prevUrl.isNotBlank() || (index < 0 && activeChapter.button("prev").isNotBlank()))
                                val canNext = ready && !busy && activeChapter.complete && (nextUrl.isNotBlank() || (index < 0 && activeChapter.button("next").isNotBlank()))
                                TextButton(enabled = canPrev, onClick = { turn("prev") }) {
                                    Text("上一章", fontSize = 12.5.sp, color = if (canPrev) colors.text else colors.secondary.copy(alpha = 0.45f))
                                }
                                Text(
                                    text = if (index >= 0 && catalog.isNotEmpty()) "${index + 1} / ${catalog.size} 章" else activeChapter.name,
                                    fontSize = 12.sp,
                                    color = colors.secondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                    textAlign = TextAlign.Center
                                )
                                TextButton(enabled = canNext, onClick = { turn("next") }) {
                                    Text(
                                        text = when {
                                            !activeChapter.complete -> "补页中"
                                            index >= 0 && index == catalog.lastIndex -> "已到末章"
                                            else -> "下一章"
                                        },
                                        fontSize = 12.5.sp,
                                        color = if (canNext) colors.text else colors.secondary.copy(alpha = 0.45f)
                                    )
                                }
                            }
                            HorizontalDivider(thickness = 1.dp, color = colors.line)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                @Composable
                                fun DockItem(
                                    token: AppIconToken,
                                    label: String,
                                    active: Boolean = false,
                                    enabled: Boolean = true,
                                    onClick: () -> Unit
                                ) {
                                    val interaction = remember { MutableInteractionSource() }
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier
                                            .pressDamping(interaction, enabled = enabled, pressedScale = 0.94f)
                                            .clickable(interactionSource = interaction, indication = null, enabled = enabled, onClick = onClick)
                                            .padding(horizontal = 8.dp, vertical = 6.dp)
                                    ) {
                                        AppIcon(
                                            token = token,
                                            contentDescription = label,
                                            size = 19.dp,
                                            tint = if (active) colors.accent else null,
                                            active = active
                                        )
                                        Text(
                                            text = label,
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            softWrap = false,
                                            color = if (active) colors.accent else colors.text
                                        )
                                    }
                                }

                                DockItem(AppIconToken.TOC, "目录") {
                                    showChrome = false
                                    scope.launch { drawerState.open() }
                                }
                                DockItem(
                                    token = AppIconToken.HEADPHONES,
                                    label = if (ttsActiveForWeb && ttsState.isPlaying) "听书中" else "听书",
                                    active = ttsActiveForWeb
                                ) {
                                    requestStartOrToggleTts()
                                }
                                DockItem(
                                    token = if (settings.scrollMode) AppIconToken.PAGE_MODE else AppIconToken.SCROLL_MODE,
                                    label = if (settings.scrollMode) "切分页" else "切滚动"
                                ) {
                                    switchReadingMode(!settings.scrollMode)
                                }
                                DockItem(AppIconToken.TYPOGRAPHY, "外观") {
                                    showChrome = false
                                    activeSheet = WebSheetType.APPEARANCE
                                }
                                DockItem(AppIconToken.EDIT_NOTE, "标注", enabled = ready) {
                                    showChrome = false
                                    openAnnotation(activeChapter, block)
                                }
                            }
                        }
                    }
                }

                // 网页听书迷你播控条（非菜单展开时显示）
                WebTtsFloatingOverlay(
                    visible = ttsActiveForWeb && !showChrome,
                    animationsEnabled = animationsEnabled,
                    ttsState = ttsState,
                    expanded = ttsBarExpanded,
                    colors = colors,
                    btnStyle = btnStyle,
                    privateMode = s.privateMode,
                    navPad = navPad,
                    modifier = Modifier.align(Alignment.BottomCenter),
                    onToggleExpand = { ttsBarExpanded = !ttsBarExpanded },
                    onOpenOptions = { activeSheet = WebSheetType.TTS_OPTIONS }
                )
            }
        }
    }

    // 全部面板均为 Material 3 ModalBottomSheet（严格应用当前主题配色）
    when (activeSheet) {
        WebSheetType.APPEARANCE -> {
            WebAppearanceBottomSheet(
                settings = settings,
                palette = palette,
                colors = colors,
                btnStyle = btnStyle,
                onModeChange = ::switchReadingMode,
                onOpenFullStudio = { activeSheet = WebSheetType.FULL_STUDIO },
                onDismiss = { activeSheet = WebSheetType.NONE }
            )
        }
        WebSheetType.FULL_STUDIO -> {
            WebFullAppearanceBottomSheet(
                settings = settings,
                palette = palette,
                colors = colors,
                onDismiss = { activeSheet = WebSheetType.NONE }
            )
        }
        WebSheetType.MORE -> {
            WebMoreActionsBottomSheet(
                activeChapter = activeChapter,
                currentRecord = current,
                privateMode = s.privateMode,
                hasFullCatalog = catalog.isNotEmpty(),
                ready = ready,
                busy = busy,
                colors = colors,
                isDark = palette.isDark,
                btnStyle = btnStyle,
                onDismiss = { activeSheet = WebSheetType.NONE },
                onOpenOriginalWeb = {
                    activeSheet = WebSheetType.NONE
                    finish(true)
                },
                onOpenMarks = { activeSheet = WebSheetType.MARKS },
                onSaveShelf = {
                    annotationTarget = null
                    saveAnnotationOrShelf("入架")
                },
                onSaveOffline = {
                    annotationTarget = null
                    saveAnnotationOrShelf("离线")
                }
            )
        }
        WebSheetType.ANNOTATION -> {
            val targetInfo = annotationTarget ?: WebAnnotationTarget(
                chapter = activeChapter,
                localBlockIndex = block.coerceIn(0, (activeLines.size - 1).coerceAtLeast(0)),
                excerpt = activeLines.getOrNull(block).orEmpty()
            )
            val targetMarkIdx = s.record?.book?.online?.entries?.indexOf(targetInfo.chapter.entry) ?: -1
            WebAnnotationBottomSheet(
                excerpt = targetInfo.excerpt,
                note = noteDraft,
                onNoteChange = { noteDraft = it },
                isBookmarked = targetMarkIdx >= 0 && marks.hasBookmark(targetMarkIdx, targetInfo.localBlockIndex),
                hasHighlight = targetMarkIdx >= 0 && marks.highlightAt(targetMarkIdx, targetInfo.localBlockIndex) != null,
                isShelved = current?.shelved == true,
                privateMode = s.privateMode,
                ready = ready,
                busy = busy,
                status = status,
                colors = colors,
                isDark = palette.isDark,
                btnStyle = btnStyle,
                onDismiss = { activeSheet = WebSheetType.NONE },
                onSaveAction = { action -> saveAnnotationOrShelf(action) }
            )
        }
        WebSheetType.MARKS -> {
            WebMarksBottomSheet(
                marks = marks,
                colors = colors,
                isDark = palette.isDark,
                btnStyle = btnStyle,
                onDismiss = { activeSheet = WebSheetType.NONE },
                onJump = { chIdx, blkIdx ->
                    val ref = current?.book?.online?.entries?.getOrNull(chIdx) ?: return@WebMarksBottomSheet
                    val matchedStream = streamChapters.firstOrNull { it.chapter.entry == ref }
                    if (matchedStream != null) {
                        activeChapter = matchedStream.chapter
                        s.chapter = matchedStream.chapter
                        block = blkIdx.coerceIn(0, (matchedStream.lines.size - 1).coerceAtLeast(0))
                        offset = 0
                        pendingCharOffset = -1
                        streamJumpRequest = matchedStream.key to block
                        jumpVersion++
                        activeSheet = WebSheetType.NONE
                    } else {
                        turn("jump", ref, blkIdx)
                    }
                }
            )
        }
        WebSheetType.TTS_OPTIONS -> {
            TtsOptionsBottomSheet(
                state = ttsState,
                colors = colors,
                isDark = palette.isDark,
                btnStyle = btnStyle,
                onDismiss = { activeSheet = WebSheetType.NONE },
                onRateChange = { rate ->
                    settings.updateTtsSpeechRate(rate)
                    ReaderTtsManager.setSpeechRate(rate)
                },
                onPitchChange = { pitch ->
                    settings.updateTtsPitch(pitch)
                    ReaderTtsManager.setPitch(pitch)
                },
                onSleepOptionChange = { opt ->
                    ReaderTtsManager.setSleepOption(opt)
                },
                onVoiceChange = { voiceName ->
                    settings.updateTtsVoiceName(voiceName)
                    ReaderTtsManager.setVoice(voiceName)
                }
            )
        }
        WebSheetType.NONE -> Unit
    }
}
