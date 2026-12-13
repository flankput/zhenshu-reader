package com.yueye.reader.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Build
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.yueye.reader.LocalVolumeKeyDispatcher
import com.yueye.reader.core.Block
import com.yueye.reader.core.BlockKind
import com.yueye.reader.data.AnnotationRepository
import com.yueye.reader.data.Book
import com.yueye.reader.data.BookAnnotations
import com.yueye.reader.data.BookRepository
import com.yueye.reader.data.ReadingStatsRepository
import com.yueye.reader.data.shouldAccumulateForegroundReading
import com.yueye.reader.sync.SyncCoordinator
import com.yueye.reader.tts.ReaderTtsManager
import com.yueye.reader.tts.TtsScrollVisibleItem
import com.yueye.reader.tts.computeTtsScrollCenterOffsetPx
import com.yueye.reader.tts.isScrollItemInSafeTtsZone
import com.yueye.reader.tts.isUserViewingTtsPosition
import com.yueye.reader.tts.resolveFollowAfterUserNavigation
import com.yueye.reader.tts.resolvePaginatedFollowTargetPage
import com.yueye.reader.tts.resolvePaginatedRestoreTargetPage
import com.yueye.reader.tts.resolveReaderInitialAnchor
import com.yueye.reader.tts.resolveTtsStartPosition
import com.yueye.reader.tts.shouldAnchorContinuousScrollToBlockItem
import com.yueye.reader.tts.shouldRestartTtsAtCurrentView
import com.yueye.reader.tts.shouldUseImmediatePagerJump
import com.yueye.reader.tts.stripMarkdownForSpeech
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

// 分开编译状态、进度和界面，避免 R8 在超大 Compose 方法中生成 ART 无法验证的寄存器。
@Composable
private fun ReaderSection(content: @Composable () -> Unit) = content()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    bookId: String,
    repo: BookRepository,
    settings: ReaderSettings,
    sync: SyncCoordinator? = null,
    readerMode: Boolean,
    onModeChange: (Boolean) -> Unit,
    onBack: () -> Unit,
    onDeleted: () -> Unit,
    onOpenWeb: (String) -> Unit,
    initialBook: Book? = null,
    isOpeningTransition: Boolean = false,
    isClosingTransition: Boolean = false,
    pendingExitSaveJob: Job? = null,
    onRegisterExitSaveJob: ((Job) -> Unit)? = null,
    onBookModified: () -> Unit = {}
) {
    val context = LocalContext.current
    val initialMatched = initialBook?.takeIf { it.online == null && canUseInitialBookFastPath(it, bookId) }
    var loadState by remember(bookId) {
        mutableStateOf(
            if (initialMatched != null) Pair(false, initialMatched) else Pair(true, null)
        )
    }
    LaunchedEffect(bookId) {
        if (loadState.second == null) {
            runCatching { pendingExitSaveJob?.join() }
            runCatching { ReaderTtsManager.pendingPersistJob?.join() }
            loadState = Pair(false, runCatching { repo.book(bookId) }.getOrNull())
        }
    }
    val loaded = loadState.second
    if (!loadState.first && loaded == null) {
        BackHandler { onBack() }
        val fallbackBg = settings.palette(forReader = true).background
        Box(Modifier.fillMaxSize().background(fallbackBg), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                Text("书籍不存在或已删除", fontSize = 18.sp)
                Button(onClick = onBack, modifier = Modifier.padding(top = 16.dp)) { Text("返回书库") }
            }
        }
        return
    }
    if (loaded == null) {
        BackHandler { onBack() }
        val fallbackBg = settings.palette(forReader = true).background
        Box(Modifier.fillMaxSize().background(fallbackBg), contentAlignment = Alignment.Center) { Text("正在打开书籍…") }
        return
    }
    if (loaded.chapters.isEmpty()) {
        BackHandler { onBack() }
        val fallbackBg = settings.palette(forReader = true).background
        Box(Modifier.fillMaxSize().background(fallbackBg), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                Text("书籍没有可阅读章节", fontSize = 18.sp)
                Button(onClick = onBack, modifier = Modifier.padding(top = 16.dp)) { Text("返回书库") }
            }
        }
        return
    }

    val scope = rememberCoroutineScope()
    val palette = settings.palette(forReader = true)
    val colors = remember(palette) { palette.toReaderColors() }
    val bodyStyle = settings.bodyStyle()
    val btnStyle = settings.buttonStyle
    val safeInsets = rememberStableReaderSafeInsets()
    var bookContentRevision by remember(bookId) { mutableIntStateOf(0) }
    val initialAnchor = remember(bookId) {
        resolveReaderInitialAnchor(
            bookId = loaded.id,
            chapterCount = loaded.chapters.size,
            savedChapterIndex = loaded.chapterIndex,
            savedBlockIndex = loaded.scroll,
            savedOffset = loaded.offset,
            ttsState = ReaderTtsManager.state.value,
            savedCharOffset = loaded.charOffset,
            savedProgressUpdatedAt = loaded.progressUpdatedAt,
            savedTtsBookmark = ReaderTtsManager.loadBookmark(context, loaded.id)
        )
    }
    var selectedSaved by remember(bookId) { mutableStateOf<Int?>(null) }
    var chapterIndex by remember(bookId) { mutableIntStateOf(initialAnchor.chapterIndex) }
    if (!loaded.readyForReader(chapterIndex)) {
        ReaderRestoreGate(
            loaded, chapterIndex, colors, onOpenWeb,
            onReady = { loadState = false to it },
            onSelectSaved = { selectedSaved = it; chapterIndex = it },
            onBack = onBack
        )
        return
    }
    val failedChapters = remember(bookId) { mutableStateMapOf<Int, String>() }
    var chapterJump by remember(bookId) { mutableStateOf<ChapterJump?>(null) }
    var prefetching by remember(bookId) { mutableStateOf<Int?>(null) }
    val currentBook by rememberUpdatedState(loaded)
    // 前一章补齐会修改全书块下标。缓存依赖稳定的章内偏移，文件路径则读取最新快照。

    val blockCache = remember(loaded.id, bookContentRevision) {
        BlockTextCache(source = { currentBook.source(it) })
    }
    DisposableEffect(blockCache) {
        onDispose { blockCache.clear() }
    }
    val streamIndex = rememberReaderStreamIndex(loaded, chapterIndex, readerMode, bookContentRevision)

    var currentBlock by remember(bookId) { mutableIntStateOf(initialAnchor.localBlockIndex) }
    var currentOffset by remember(bookId) { mutableIntStateOf(initialAnchor.pixelOffset) }
    var restored by remember(bookId) { mutableStateOf(false) }
    var scrollSyncNonce by remember(bookId) { mutableIntStateOf(0) }
    var scrollReady by remember(bookId, readerMode, scrollSyncNonce) { mutableStateOf(false) }
    var pagerJumpToEnd by remember(bookId) { mutableStateOf(false) }

    val listState = rememberLazyListState()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    var pendingDrawerOpen by remember { mutableStateOf(false) }
    var showTools by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showQuickThemeStrip by remember { mutableStateOf(false) }
    var showAppearanceSheet by remember { mutableStateOf(false) }
    var showSearchSheet by remember { mutableStateOf(false) }
    var showTtsOptionsSheet by remember { mutableStateOf(false) }
    var showChapterOrderEditor by remember { mutableStateOf(false) }
    var ttsBarExpanded by remember { mutableStateOf(true) }
    var selectedBlockTarget by remember { mutableStateOf<SelectedBlockTarget?>(null) }
    var pulsedLocation by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var pagerJumpNonce by remember(bookId) { mutableIntStateOf(0) }
    var lastLightTheme by remember { mutableStateOf(ThemeMode.DAY) }
    var lastDarkTheme by remember { mutableStateOf(ThemeMode.NIGHT) }
    var fullImageIndex by remember { mutableStateOf<Int?>(null) }
    var scrollViewportHeightPx by remember { mutableIntStateOf(0) }
    var activePageTurnHandler by remember { mutableStateOf<((Boolean) -> Unit)?>(null) }

    val annotationRepo = remember { AnnotationRepository() }
    var annotations by remember(loaded.id) { mutableStateOf(BookAnnotations()) }
    LaunchedEffect(loaded.id) {
        annotations = annotationRepo.load(loaded.id)
    }
    val highlightMap = remember(annotations.highlights) {
        annotations.highlights.associateBy { it.chapterIndex to it.localBlockIndex }
    }

    val ttsState by ReaderTtsManager.state.collectAsState()
    // 使用 derivedStateOf 确保在 pointerInput / DisposableEffect / settledPage 协程闭包中始终读取最新活跃态，杜绝陈旧闭包捕获
    val ttsActiveForBook by remember(loaded.id) {
        derivedStateOf { ttsState.active && ttsState.bookId == loaded.id }
    }
    var notifPermissionPrompted by remember { mutableStateOf(false) }
    var pendingTtsStartTarget by remember(bookId) { mutableStateOf<Triple<Int, Int, Int>?>(null) }
    var currentPageCharStart by remember(bookId) { mutableIntStateOf(0) }
    var currentPageBlockEnd by remember(bookId) { mutableIntStateOf(0) }
    var currentPageCharEnd by remember(bookId) { mutableIntStateOf(Int.MAX_VALUE) }
    var pendingTtsCharOffset by remember(bookId) { mutableIntStateOf(initialAnchor.rawCharOffset) }
    var paginatedPagerReady by remember(bookId) { mutableStateOf(false) }
    // 1.7.1 听书智能跟随解耦状态：用户主动翻离后解锁不拽回，翻回时静默重衔接
    var ttsAutoFollowEnabled by remember(bookId) { mutableStateOf(true) }
    var isProgrammaticTtsJump by remember(bookId) { mutableStateOf(false) }
    var programmaticPagerTargetPage by remember(bookId) { mutableIntStateOf(-1) }
    var currentPaginatedPage by remember(bookId) { mutableIntStateOf(0) }
    var currentPageGroupsSnapshot by remember(bookId) { mutableStateOf<List<List<PageSlice>>>(emptyList()) }
    var currentPageGroupsChapter by remember(bookId) { mutableIntStateOf(-1) }
    var activePagerJumpHandler by remember { mutableStateOf<((Int, Boolean) -> Unit)?>(null) }
    var userScrollInteracted by remember(bookId) { mutableStateOf(false) }
    val isListDragged by listState.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(isListDragged) {
        if (isListDragged) userScrollInteracted = true
    }
    LaunchedEffect(ttsActiveForBook) {
        if (!ttsActiveForBook) {
            ttsAutoFollowEnabled = true
            isProgrammaticTtsJump = false
            programmaticPagerTargetPage = -1
        }
    }

    // 1.7.0 前台阅读时长精准去重统计（正在播放听书时由 ReaderTtsManager 结算听书时长，不重复计费）
    val lifecycleOwner = LocalLifecycleOwner.current
    var isReaderForeground by remember { mutableStateOf(true) }
    val readingStartElapsedRef = remember(loaded.id) { AtomicLong(0L) }
    fun flushForegroundReadingStats(stopClock: Boolean) {
        val startedAt = if (stopClock) readingStartElapsedRef.getAndSet(0L) else {
            val prev = readingStartElapsedRef.get()
            if (prev > 0L) {
                val now = SystemClock.elapsedRealtime()
                readingStartElapsedRef.set(now)
                prev
            } else 0L
        }
        if (startedAt <= 0L) return
        val deltaSec = ((SystemClock.elapsedRealtime() - startedAt) / 1000L).coerceAtLeast(0L)
        if (deltaSec > 0L) {
            val statsScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)
            statsScope.launch {
                runCatching { ReadingStatsRepository.default.recordReadingSeconds(loaded.id, deltaSec) }
            }
        }
    }
    DisposableEffect(lifecycleOwner, loaded.id) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> isReaderForeground = true
                Lifecycle.Event.ON_PAUSE -> {
                    isReaderForeground = false
                    flushForegroundReadingStats(stopClock = true)
                }
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            flushForegroundReadingStats(stopClock = true)
        }
    }
    val shouldCountReading = shouldAccumulateForegroundReading(isReaderForeground, ttsState.isPlaying)
    LaunchedEffect(loaded.id, shouldCountReading) {
        if (shouldCountReading) {
            if (readingStartElapsedRef.get() <= 0L) {
                readingStartElapsedRef.set(SystemClock.elapsedRealtime())
            }
            while (true) {
                delay(60_000L)
                flushForegroundReadingStats(stopClock = false)
            }
        } else {
            flushForegroundReadingStats(stopClock = true)
        }
    }

    val drawerVisible = drawerState.currentValue != DrawerValue.Closed ||
        drawerState.targetValue != DrawerValue.Closed ||
        pendingDrawerOpen
    var illustrationsState by remember(loaded.id, loaded.chapters, loaded.blocks) { mutableStateOf<List<BookIllustration>?>(null) }
    var chapterImageCountsState by remember(loaded.id, loaded.chapters, loaded.blocks) { mutableStateOf<Map<Int, Int>?>(null) }
    var pendingLightboxTarget by remember(loaded.id, loaded.chapters, loaded.blocks) { mutableStateOf<Pair<Int, String>?>(null) }
    val needIllustrationData = drawerVisible || fullImageIndex != null || pendingLightboxTarget != null
    LaunchedEffect(loaded.id, loaded.chapters, loaded.blocks, needIllustrationData, pendingLightboxTarget) {
        if (!needIllustrationData) return@LaunchedEffect
        if (illustrationsState == null || chapterImageCountsState == null) {
            val (computedIllus, computedCounts) = withContext(Dispatchers.Default) {
                buildBookIllustrations(loaded.chapters, loaded.blocks) to
                    buildChapterImageCounts(loaded.chapters, loaded.blocks)
            }
            illustrationsState = computedIllus
            chapterImageCountsState = computedCounts
        }
        pendingLightboxTarget?.let { (chIdx, path) ->
            val illus = illustrationsState.orEmpty()
            val idx = illus.indexOfFirst { it.chapterIndex == chIdx && it.imagePath == path }
                .takeIf { it >= 0 }
                ?: illus.indexOfFirst { it.imagePath == path }
            if (idx >= 0) fullImageIndex = idx
            pendingLightboxTarget = null
        }
    }
    var currentTimeText by remember { mutableStateOf(SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())) }
    var batteryPercent by remember(context) { mutableStateOf<Int?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            currentTimeText = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
            delay(30_000L)
        }
    }
    LaunchedEffect(context) {
        while (true) {
            val batteryIntent = runCatching {
                context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            }.getOrNull()
            if (batteryIntent != null) {
                val level = batteryIntent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = batteryIntent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                if (level >= 0 && scale > 0) {
                    batteryPercent = ((level * 100) / scale).coerceIn(0, 100)
                }
            }
            delay(60_000L)
        }
    }

    val saveMutex = remember { Mutex() }
    val saveRevision = remember(bookId) { AtomicLong(0L) }
    val writtenRevision = remember(bookId) { AtomicLong(0L) }
    val exitSaveStarted = remember(bookId) { AtomicBoolean(false) }
    var pendingSave by remember { mutableStateOf<Job?>(null) }
    var latestPercent by remember(bookId) { mutableFloatStateOf(loaded.percent.coerceIn(0f, 1f)) }
    var paginatedPageCounter by remember(bookId) { mutableStateOf("") }
    var syncToast by remember(bookId) { mutableStateOf<String?>(null) }
    var toastJob by remember { mutableStateOf<Job?>(null) }
    fun showToast(msg: String) {
        toastJob?.cancel()
        syncToast = msg
        toastJob = scope.launch {
            delay(2400)
            syncToast = null
        }
    }

    LaunchedEffect(ttsState.statusMessage) {
        val msg = ttsState.statusMessage
        if (!msg.isNullOrBlank()) {
            showToast(msg)
            ReaderTtsManager.clearStatusMessage()
        }
    }

    LaunchedEffect(pulsedLocation) {
        if (pulsedLocation != null) {
            delay(1300)
            pulsedLocation = null
        }
    }

    fun isCurrentViewAtTtsPosition(): Boolean {
        if (!ttsActiveForBook) return true
        val targetCh = ttsState.chapterIndex.coerceIn(0, loaded.chapters.lastIndex)
        val targetBlk = ttsState.localBlockIndex.coerceAtLeast(0)
        val targetChar = maxOf(ttsState.activeRawCharStart, ttsState.spokenRawCharCursor).coerceAtLeast(0)
        val isScrollVisible = if (readerMode) {
            val idx = streamIndex
            if (idx != null) {
                val targetItem = idx.itemIndexForBlock(targetCh, targetBlk)
                listState.layoutInfo.visibleItemsInfo.any { it.index == targetItem }
            } else {
                chapterIndex == targetCh && currentBlock == targetBlk
            }
        } else false
        val ttsPage = if (!readerMode && currentPageGroupsChapter == chapterIndex && currentPageGroupsSnapshot.isNotEmpty() && chapterIndex == targetCh) {
            pageIndexForBlockAndChar(currentPageGroupsSnapshot, targetBlk, targetChar)
                .coerceIn(0, currentPageGroupsSnapshot.lastIndex)
        } else -1
        return isUserViewingTtsPosition(
            readerMode = readerMode,
            currentChapterIndex = chapterIndex,
            ttsChapterIndex = targetCh,
            currentPaginatedPage = currentPaginatedPage,
            ttsPaginatedPage = ttsPage,
            isTtsItemVisibleInScroll = isScrollVisible
        )
    }

    fun startTtsNow(explicitTarget: Triple<Int, Int, Int>? = null) {
        ttsAutoFollowEnabled = true
        ttsBarExpanded = true
        showTools = false
        showQuickThemeStrip = false
        val target = explicitTarget ?: run {
            val saved = ReaderTtsManager.loadBookmark(context, loaded.id)
            val resolved = resolveTtsStartPosition(
                savedPoint = saved,
                currentChapterIndex = chapterIndex,
                currentLocalBlockIndex = currentBlock,
                currentPageCharStart = if (readerMode) 0 else currentPageCharStart,
                currentPageBlockEnd = if (readerMode) currentBlock else currentPageBlockEnd,
                currentPageCharEnd = if (readerMode) Int.MAX_VALUE else currentPageCharEnd
            )
            Triple(resolved.chapterIndex, resolved.localBlockIndex, resolved.rawCharOffset)
        }
        ReaderTtsManager.start(
            context = context,
            book = loaded,
            repo = repo,
            startChapter = target.first,
            startLocalBlock = target.second,
            speechRate = settings.ttsSpeechRate,
            voiceName = settings.ttsVoiceName,
            startRawCharOffset = target.third,
            pitch = settings.ttsPitch
        )
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        val pending = pendingTtsStartTarget
        pendingTtsStartTarget = null
        startTtsNow(pending)
    }

    fun requestAndStartTts(explicitTarget: Triple<Int, Int, Int>? = null) {
        var resolvedExplicitTarget = explicitTarget
        if (resolvedExplicitTarget == null && ttsActiveForBook) {
            val atTts = isCurrentViewAtTtsPosition()
            if (shouldRestartTtsAtCurrentView(
                    ttsActiveForBook = true,
                    isTtsPlaying = ttsState.isPlaying,
                    isUserAtTtsPosition = atTts
                )
            ) {
                resolvedExplicitTarget = Triple(
                    chapterIndex,
                    currentBlock,
                    if (readerMode) 0 else currentPageCharStart
                )
            } else {
                showTools = false
                showQuickThemeStrip = false
                ttsBarExpanded = true
                if (!ttsState.isPlaying) {
                    ttsAutoFollowEnabled = true
                }
                ReaderTtsManager.togglePlayPause()
                return
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notifPermissionPrompted) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notifPermissionPrompted = true
                pendingTtsStartTarget = resolvedExplicitTarget
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        startTtsNow(resolvedExplicitTarget)
    }

    val chapter = loaded.chapters[safeReaderChapterIndex(chapterIndex, loaded.chapters.size)]
    val chapterBlocks = remember(loaded.id, loaded.chapters, loaded.blocks, chapterIndex) {
        sliceChapterBlocks(loaded.chapters, loaded.blocks, chapterIndex)
    }
    val chapterCharPrefixSums = remember(loaded.id, chapterIndex, chapterBlocks) {
        buildChapterCharPrefixSums(chapterBlocks)
    }

    // 连续滚动模式首屏预取：与异步 BookStreamIndex 构建并行预热可见段文本缓存
    LaunchedEffect(readerMode, loaded.id, chapterIndex) {
        if (readerMode) {
            blockCache.prefetchAround(chapterBlocks, currentBlock, radius = 8)
        }
    }

    // Initial anchor restoration from active TTS (if listening to this book) or persisted metadata + fast remote sync
    LaunchedEffect(bookId) {
        val savedBookmark = ReaderTtsManager.loadBookmark(context, loaded.id)
        val liveAnchor = resolveReaderInitialAnchor(
            bookId = loaded.id,
            chapterCount = loaded.chapters.size,
            savedChapterIndex = loaded.chapterIndex,
            savedBlockIndex = loaded.scroll,
            savedOffset = loaded.offset,
            ttsState = ReaderTtsManager.state.value,
            savedCharOffset = loaded.charOffset,
            savedProgressUpdatedAt = loaded.progressUpdatedAt,
            savedTtsBookmark = savedBookmark
        )
        val fromFreshBookmark = !liveAnchor.fromActiveTts &&
            savedBookmark != null &&
            savedBookmark.bookId == loaded.id &&
            savedBookmark.updatedAt > loaded.progressUpdatedAt
        val restoredChapter = selectedSaved ?: liveAnchor.chapterIndex.takeIf(loaded::readyForReader)
            ?: chapterIndex
        val restoredBlocks = sliceChapterBlocks(loaded.chapters, loaded.blocks, restoredChapter)
        val targetBlock = if (selectedSaved != null) {
            0
        } else if (liveAnchor.fromActiveTts || fromFreshBookmark) {
            liveAnchor.localBlockIndex.coerceIn(0, restoredBlocks.lastIndex.coerceAtLeast(0))
        } else {
            readerAnchorBlock(loaded.scroll, restoredBlocks, loaded.anchor) { block ->
                runCatching { blockCache.getOrLoad(block) }.getOrDefault("")
            }
        }
        chapterIndex = restoredChapter
        currentBlock = targetBlock.coerceIn(0, restoredBlocks.lastIndex.coerceAtLeast(0))
        currentOffset = if (selectedSaved == null) liveAnchor.pixelOffset else 0
        if (selectedSaved != null) pendingTtsCharOffset = 0
        else if (liveAnchor.rawCharOffset >= 0) {
            pendingTtsCharOffset = liveAnchor.rawCharOffset
        }
        latestPercent = readerWeightedProgressPercent(loaded.chapters, restoredChapter, restoredBlocks, currentBlock, loaded.online != null)
        restored = true

        if (loaded.online != null || liveAnchor.fromActiveTts || fromFreshBookmark) return@LaunchedEffect

        // Non-blocking quick remote sync (2s timeout): never stalls offline opening
        val remote = sync?.quickPullBookProgress(loaded)
        if (remote != null && !ttsActiveForBook) {
            val remoteChapter = safeReaderChapterIndex(remote.chapterIndex, loaded.chapters.size)
            val remoteBlocks = sliceChapterBlocks(loaded.chapters, loaded.blocks, remoteChapter)
            val remoteTargetBlock = readerAnchorBlock(remote.scrollBlock, remoteBlocks, remote.anchor) { block ->
                runCatching { blockCache.getOrLoad(block) }.getOrDefault("")
            }
            chapterIndex = remoteChapter
            currentBlock = remoteTargetBlock.coerceIn(0, remoteBlocks.lastIndex.coerceAtLeast(0))
            currentOffset = remote.scrollOffset.coerceAtLeast(0)
            latestPercent = readerWeightedProgressPercent(loaded.chapters, remoteChapter, remoteBlocks, currentBlock)
            scrollSyncNonce++
            val chapterTitle = loaded.chapters.getOrNull(remoteChapter)?.title ?: "第 ${remoteChapter + 1} 章"
            syncToast = "已同步最新进度：$chapterTitle"
            delay(3200)
            syncToast = null
        }
    }

    DisposableEffect(settings.keepAwake, context) {
        val window = (context as? android.app.Activity)?.window
        if (settings.keepAwake) window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    // 阅读器独立亮度控制，退出阅读器自动恢复跟随系统
    DisposableEffect(settings.readerBrightness, context) {
        val window = (context as? android.app.Activity)?.window
        if (window != null) {
            val lp = window.attributes
            lp.screenBrightness = if (settings.readerBrightness < 0f) {
                WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            } else {
                settings.readerBrightness.coerceIn(0.05f, 1.0f)
            }
            window.attributes = lp
        }
        onDispose { }
    }
    DisposableEffect(context) {
        onDispose {
            val window = (context as? android.app.Activity)?.window ?: return@onDispose
            val lp = window.attributes
            if (lp.screenBrightness != WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE) {
                lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                window.attributes = lp
            }
        }
    }

    val shouldHideBars = shouldHideReaderSystemBars(
        immersiveMode = settings.immersiveMode,
        showTools = showTools,
        drawerCurrentOpen = drawerState.currentValue != DrawerValue.Closed,
        drawerTargetOpen = drawerState.targetValue != DrawerValue.Closed,
        pendingDrawerOpen = pendingDrawerOpen,
        showSettings = showSettings,
        showAppearanceSheet = showAppearanceSheet,
        hasFullImage = fullImageIndex != null,
        showSearchSheet = showSearchSheet,
        showAnnotationSheet = selectedBlockTarget != null,
        showTtsSheet = showTtsOptionsSheet,
        showChapterOrderEditor = showChapterOrderEditor
    )
    fun openCatalogDrawer() {
        if (pendingDrawerOpen || drawerState.isOpen) {
            showTools = false
            showQuickThemeStrip = false
            return
        }
        pendingDrawerOpen = true
        showTools = false
        showQuickThemeStrip = false
        scope.launch {
            try {
                drawerState.open()
            } finally {
                pendingDrawerOpen = false
            }
        }
    }
    val deferImmersiveBars = shouldDeferImmersiveBars(
        isOpeningTransition = isOpeningTransition,
        isClosingTransition = isClosingTransition
    )
    DisposableEffect(shouldHideBars, deferImmersiveBars, context) {
        if (!deferImmersiveBars) {
            val window = (context as? android.app.Activity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                if (shouldHideBars) {
                    controller.hide(WindowInsetsCompat.Type.systemBars())
                } else {
                    controller.show(WindowInsetsCompat.Type.systemBars())
                }
            }
        }
        onDispose { }
    }
    DisposableEffect(context) {
        onDispose {
            val window = (context as? android.app.Activity)?.window ?: return@onDispose
            WindowCompat.getInsetsController(window, window.decorView)
                .show(WindowInsetsCompat.Type.systemBars())
        }
    }

    val volumeDispatcher = LocalVolumeKeyDispatcher.current
    val canHandleVolume by rememberUpdatedState(
        canReaderHandleVolumeKey(
            volumeKeyPaging = settings.volumeKeyPaging,
            drawerOpen = drawerState.isOpen,
            showSettings = showSettings,
            showAppearanceSheet = showAppearanceSheet,
            showSearchSheet = showSearchSheet,
            hasSelectedBlock = selectedBlockTarget != null,
            showTtsOptionsSheet = showTtsOptionsSheet,
            hasFullImage = fullImageIndex != null,
            isTtsPlaying = ttsState.isPlaying,
            showChapterOrderEditor = showChapterOrderEditor
        )
    )
    DisposableEffect(volumeDispatcher, readerMode, scrollViewportHeightPx) {
        volumeDispatcher?.handler = { isVolumeDown ->
            if (!canHandleVolume) {
                false
            } else if (readerMode) {
                userScrollInteracted = true
                val delta = (scrollViewportHeightPx.coerceAtLeast(400) * 0.8f) * if (isVolumeDown) 1f else -1f
                scope.launch { listState.animateScrollBy(delta) }
                true
            } else {
                val handler = activePageTurnHandler
                if (handler != null) {
                    handler(isVolumeDown)
                    true
                } else {
                    false
                }
            }
        }
        onDispose { volumeDispatcher?.handler = null }
    }

    ReaderSection {
        suspend fun persistSnapshot(
            revision: Long,
            snapChapter: Int,
            snapBlocks: List<Block>,
            snapBlock: Int,
            snapOffset: Int,
            snapCharOffset: Int = 0,
            updateUiPercent: Boolean = true
        ): Boolean {
            if (loaded.online != null && snapBlocks.isEmpty()) return true
            return readerPersistUninterruptibly {
                withContext(Dispatchers.IO) {
                    saveMutex.withLock {
                        if (!readerShouldWriteProgress(revision, writtenRevision.get())) return@withLock true
                        val anchor = if (snapBlocks.isNotEmpty()) {
                            blockCache.getIfPresent(snapBlocks[snapBlock])
                                ?: runCatching { repo.text(loaded, snapBlocks[snapBlock]) }.getOrDefault("")
                        } else ""
                        val trimmedAnchor = anchor.take(120)
                        val percent = readerWeightedProgressPercent(loaded.chapters, snapChapter, snapBlocks, snapBlock, loaded.online != null)
                        val savedAt = repo.saveProgress(
                            bookId = bookId,
                            chapterIndex = snapChapter,
                            percent = percent,
                            anchor = trimmedAnchor,
                            scroll = snapBlock,
                            offset = snapOffset,
                            charOffset = snapCharOffset.coerceAtLeast(0)
                        )
                        writtenRevision.set(revision)
                        if (loaded.online == null) sync?.pushBookProgressAsync(
                            book = loaded,
                            chapterIndex = snapChapter,
                            scrollBlock = snapBlock,
                            scrollOffset = snapOffset,
                            percent01 = percent,
                            anchor = trimmedAnchor,
                            updatedAt = savedAt
                        )
                        if (updateUiPercent) {
                            withContext(Dispatchers.Main.immediate) {
                                latestPercent = percent
                            }
                        }
                        true
                    }
                }
            }
        }

        fun captureCurrentProgressTriple(): Triple<Int, Int, Pair<Int, Int>> {
            val liveTts = ReaderTtsManager.state.value
            val useLiveTts = liveTts.active && liveTts.bookId == loaded.id && ttsAutoFollowEnabled
            val snapChapter = safeReaderChapterIndex(
                if (useLiveTts) liveTts.chapterIndex else chapterIndex,
                loaded.chapters.size
            )
            val snapBlocks = sliceChapterBlocks(loaded.chapters, loaded.blocks, snapChapter)
            val rawBlock = if (useLiveTts) liveTts.localBlockIndex else currentBlock
            val snapBlock = rawBlock.coerceIn(0, snapBlocks.lastIndex.coerceAtLeast(0))
            val snapOffset = if (useLiveTts || !readerMode) 0 else currentOffset.coerceAtLeast(0)
            val snapCharOffset = if (useLiveTts) {
                maxOf(liveTts.activeRawCharStart, liveTts.spokenRawCharCursor).coerceAtLeast(0)
            } else if (!readerMode) {
                currentPageCharStart.coerceAtLeast(0)
            } else 0
            return Triple(snapChapter, snapBlock, snapOffset to snapCharOffset)
        }

        suspend fun saveSnapshotNow(force: Boolean = false): Boolean {
            if (!restored && !force) return true
            val revision = saveRevision.incrementAndGet()
            val (snapChapter, snapBlock, offsets) = captureCurrentProgressTriple()
            val snapBlocks = sliceChapterBlocks(loaded.chapters, loaded.blocks, snapChapter)
            return persistSnapshot(
                revision = revision,
                snapChapter = snapChapter,
                snapBlocks = snapBlocks,
                snapBlock = snapBlock,
                snapOffset = offsets.first,
                snapCharOffset = offsets.second,
                updateUiPercent = true
            )
        }

        fun scheduleSave() {
            pendingSave?.cancel()
            pendingSave = scope.launch {
                delay(500)
                runCatching { saveSnapshotNow() }
            }
        }

        fun persistBeforeLeaving(): Boolean {
            if (!exitSaveStarted.compareAndSet(false, true)) return false
            pendingSave?.cancel()
            if (restored) {
                val revision = saveRevision.incrementAndGet()
                val (snapChapter, snapBlock, offsets) = captureCurrentProgressTriple()
                val snapBlocks = sliceChapterBlocks(loaded.chapters, loaded.blocks, snapChapter)
                val persistScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)
                val saveJob = persistScope.launch {
                    runCatching {
                        persistSnapshot(
                            revision = revision,
                            snapChapter = snapChapter,
                            snapBlocks = snapBlocks,
                            snapBlock = snapBlock,
                            snapOffset = offsets.first,
                            snapCharOffset = offsets.second,
                            updateUiPercent = false
                        )
                    }
                }
                onRegisterExitSaveJob?.invoke(saveJob)
            }
            return true
        }

        fun exitReader() {
            if (persistBeforeLeaving()) onBack()
        }

        suspend fun goTo(
            index: Int,
            toEnd: Boolean = false,
            targetBlock: Int? = null,
            fromTtsAutoFollow: Boolean = false,
            fetched: Book? = null
        ) {
            if (fromTtsAutoFollow && fetched == null && chapterJump != null) return
            val target = readerChapterSelection(chapterIndex, index, currentBook.chapters.size) {
                showTools = false
            }
            val destination = fetched ?: currentBook
            if (!destination.readyForReader(target)) {
                scope.launch { drawerState.close() }
                chapterJump = ChapterJump(target, toEnd, targetBlock, fromTtsAutoFollow)
                return
            }
            val targetBlocks = sliceChapterBlocks(destination.chapters, destination.blocks, target)
            val effectiveDestBlock = when {
                targetBlock != null -> targetBlock.coerceIn(0, targetBlocks.lastIndex.coerceAtLeast(0))
                toEnd && targetBlocks.isNotEmpty() -> targetBlocks.lastIndex
                else -> 0
            }
            if (!fromTtsAutoFollow && ttsActiveForBook) {
                val leavingTtsChapter = target != ttsState.chapterIndex
                val sameChapterNoOpInPaginated = !readerMode && target == chapterIndex && !toEnd && targetBlock == null
                val leavingTtsBlock = !sameChapterNoOpInPaginated && effectiveDestBlock != ttsState.localBlockIndex
                if (leavingTtsChapter || leavingTtsBlock) {
                    ttsAutoFollowEnabled = false
                }
            }
            scope.launch { drawerState.close() }
            if (target == chapterIndex && !toEnd && targetBlock == null) {
                if (readerMode) {
                    currentBlock = 0
                    currentOffset = 0
                    scrollSyncNonce++
                }
                return
            }
            pendingSave?.cancelAndJoin()
            runCatching { saveSnapshotNow() }
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if (fetched != null) {
                loadState = false to fetched
                failedChapters.remove(target)
            }
            chapterIndex = target
            currentBlock = effectiveDestBlock
            currentOffset = 0
            pagerJumpToEnd = toEnd && targetBlock == null
            latestPercent = readerWeightedProgressPercent(destination.chapters, target, targetBlocks, currentBlock, destination.online != null)
            if (readerMode) {
                scrollReady = false
                scrollSyncNonce++
            } else {
                pagerJumpNonce++
            }
        }

        chapterJump?.let { jump ->
            ReaderChapterDialog(
                loaded, jump, colors, onOpenWeb,
                onFailure = { failedChapters[jump.index] = it },
                onReady = { fresh ->
                    goTo(jump.index, jump.toEnd, jump.block, jump.following, fresh)
                    chapterJump = null
                },
                dismiss = {
                    if (jump.following) ttsAutoFollowEnabled = false
                    chapterJump = null
                }
            )
        }

        // 只提前取下一章。失败留在章末，等待用户重试，不能因为后面有离线章就越过缺章。
        LaunchedEffect(bookId, chapterIndex, restored, isReaderForeground) {
            val next = chapterIndex + 1
            if (loaded.online == null || !loaded.online.following || loaded.online.conflict.isNotEmpty() ||
                !restored || !isReaderForeground ||
                next !in loaded.chapters.indices || loaded.readyForReader(next) || next in failedChapters
            ) return@LaunchedEffect
            prefetching = next
            try {
                val fresh = chapterAttempt({ loadReaderChapter(loaded, next) }) { failedChapters[next] = it }
                if (fresh != null && chapterJump == null && currentBook === loaded && next == chapterIndex + 1) {
                    loadState = false to fresh
                    failedChapters.remove(next)
                }
            } finally {
                if (prefetching == next) prefetching = null
            }
        }

        fun returnToTtsPosition() {
            if (!ttsActiveForBook) return
            ttsAutoFollowEnabled = true
            val targetCh = ttsState.chapterIndex.coerceIn(0, loaded.chapters.lastIndex)
            val targetBlk = ttsState.localBlockIndex.coerceAtLeast(0)
            val targetChar = maxOf(ttsState.activeRawCharStart, ttsState.spokenRawCharCursor).coerceAtLeast(0)
            scope.launch {
                if (readerMode) {
                    val idx = streamIndex ?: return@launch
                    if (targetCh !in idx.range) {
                        goTo(targetCh, targetBlock = targetBlk, fromTtsAutoFollow = true)
                        return@launch
                    }
                    val useBlockItem = shouldAnchorContinuousScrollToBlockItem(
                        anchorToActiveTts = true,
                        localBlockIndex = targetBlk,
                        sentenceIndex = ttsState.sentenceIndex,
                        rawCharOffset = targetChar
                    )
                    val targetItem = if (useBlockItem) idx.itemIndexForBlock(targetCh, targetBlk) else idx.itemIndexFor(targetCh, targetBlk, 0)
                    isProgrammaticTtsJump = true
                    userScrollInteracted = false
                    try {
                        val targetHeight = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == targetItem }?.size ?: 0
                        val centerOffset = computeTtsScrollCenterOffsetPx(
                            viewportHeightPx = scrollViewportHeightPx,
                            itemHeightPx = targetHeight,
                            sentenceIndex = ttsState.sentenceIndex,
                            sentenceCount = ttsState.sentenceCount
                        )
                        runCatching { listState.animateScrollToItem(targetItem, centerOffset) }
                    } finally {
                        isProgrammaticTtsJump = false
                    }
                } else if (targetCh != chapterIndex) {
                    pendingTtsCharOffset = targetChar
                    isProgrammaticTtsJump = true
                    try {
                        goTo(targetCh, toEnd = false, targetBlock = targetBlk, fromTtsAutoFollow = true)
                    } finally {
                        isProgrammaticTtsJump = false
                    }
                } else if (currentPageGroupsChapter == chapterIndex && currentPageGroupsSnapshot.isNotEmpty()) {
                    val targetPage = pageIndexForBlockAndChar(currentPageGroupsSnapshot, targetBlk, targetChar)
                        .coerceIn(0, currentPageGroupsSnapshot.lastIndex)
                    activePagerJumpHandler?.invoke(targetPage, false)
                }
            }
        }

        // 1.7.3 前台回归即时同步：从桌面/锁屏/其他应用切回阅读器时，立即无延迟对齐最新实时听书页，
        // 彻底消除后台跨页或跨章期间动画挂起造成的回落章首问题。
        var wasReaderBackgrounded by remember(bookId) { mutableStateOf(false) }
        LaunchedEffect(isReaderForeground, ttsActiveForBook, ttsAutoFollowEnabled, restored) {
            if (!isReaderForeground) {
                wasReaderBackgrounded = true
                return@LaunchedEffect
            }
            if (!wasReaderBackgrounded) return@LaunchedEffect
            wasReaderBackgrounded = false
            if (!ttsActiveForBook || !ttsAutoFollowEnabled || !restored) return@LaunchedEffect
            val liveTts = ReaderTtsManager.state.value
            if (!liveTts.active || liveTts.bookId != loaded.id) return@LaunchedEffect
            val targetCh = liveTts.chapterIndex.coerceIn(0, loaded.chapters.lastIndex)
            val targetBlk = liveTts.localBlockIndex.coerceAtLeast(0)
            val targetChar = maxOf(liveTts.activeRawCharStart, liveTts.spokenRawCharCursor).coerceAtLeast(0)
            if (readerMode) {
                val idx = streamIndex
                if (idx != null && targetCh in idx.range && scrollReady && !isListDragged) {
                    val useBlockItem = shouldAnchorContinuousScrollToBlockItem(
                        anchorToActiveTts = true,
                        localBlockIndex = targetBlk,
                        sentenceIndex = liveTts.sentenceIndex,
                        rawCharOffset = targetChar
                    )
                    val targetItem = if (useBlockItem) idx.itemIndexForBlock(targetCh, targetBlk) else idx.itemIndexFor(targetCh, targetBlk, 0)
                    val rawVisible = listState.layoutInfo.visibleItemsInfo
                    val visibleItems = rawVisible.map { TtsScrollVisibleItem(it.index, it.offset, it.offset + it.size) }
                    val inSafeZone = isScrollItemInSafeTtsZone(
                        visibleItems = visibleItems,
                        targetItemIndex = targetItem,
                        viewportHeightPx = scrollViewportHeightPx,
                        sentenceIndex = liveTts.sentenceIndex,
                        sentenceCount = liveTts.sentenceCount
                    )
                    if (!inSafeZone) {
                        isProgrammaticTtsJump = true
                        userScrollInteracted = false
                        try {
                            val targetHeight = rawVisible.firstOrNull { it.index == targetItem }?.size ?: 0
                            val centerOffset = computeTtsScrollCenterOffsetPx(
                                viewportHeightPx = scrollViewportHeightPx,
                                itemHeightPx = targetHeight,
                                sentenceIndex = liveTts.sentenceIndex,
                                sentenceCount = liveTts.sentenceCount
                            )
                            runCatching { listState.scrollToItem(targetItem, centerOffset) }
                        } finally {
                            isProgrammaticTtsJump = false
                        }
                    }
                }
            } else {
                if (targetCh != chapterIndex) {
                    pendingTtsCharOffset = targetChar
                    isProgrammaticTtsJump = true
                    try {
                        goTo(targetCh, toEnd = false, targetBlock = targetBlk, fromTtsAutoFollow = true)
                    } finally {
                        isProgrammaticTtsJump = false
                    }
                } else if (paginatedPagerReady && currentPageGroupsChapter == chapterIndex && currentPageGroupsSnapshot.isNotEmpty()) {
                    val targetPage = pageIndexForBlockAndChar(currentPageGroupsSnapshot, targetBlk, targetChar)
                        .coerceIn(0, currentPageGroupsSnapshot.lastIndex)
                    if (targetPage != currentPaginatedPage) {
                        activePagerJumpHandler?.invoke(targetPage, true)
                    }
                }
            }
        }

        fun startTtsFromCurrentView() {
            ttsAutoFollowEnabled = true
            val target = Triple(
                chapterIndex,
                currentBlock,
                if (readerMode) 0 else currentPageCharStart
            )
            requestAndStartTts(explicitTarget = target)
        }

        // 1.7.1 / 1.7.3 听书前台智能跟随：
        // - 仅在 ttsAutoFollowEnabled == true 时执行，用户主动翻离后绝不自动拽回；
        // - 连续滚动复用全书 BookStreamIndex 平滑居中偏上（避开底部播控条遮挡），跨章零硬跳；
        // - 分页模式同页换句零 pagerJumpNonce++、零 pagerReady 抖动，后台自动走瞬跳不挂起动画。
        LaunchedEffect(
            ttsActiveForBook,
            ttsAutoFollowEnabled,
            restored,
            ttsState.chapterIndex,
            ttsState.localBlockIndex,
            ttsState.sentenceIndex,
            ttsState.sentenceCount,
            ttsState.activeRawCharStart,
            ttsState.spokenRawCharCursor,
            readerMode,
            streamIndex,
            scrollReady,
            scrollViewportHeightPx,
            paginatedPagerReady,
            currentPageGroupsChapter,
            currentPageGroupsSnapshot
        ) {
            if (!ttsActiveForBook || !ttsAutoFollowEnabled || !restored) return@LaunchedEffect
            val targetCh = ttsState.chapterIndex.coerceIn(0, loaded.chapters.lastIndex)
            val targetBlk = ttsState.localBlockIndex.coerceAtLeast(0)
            val targetChar = maxOf(ttsState.activeRawCharStart, ttsState.spokenRawCharCursor).coerceAtLeast(0)
            if (readerMode) {
                if (isListDragged || !scrollReady) return@LaunchedEffect
                val idx = streamIndex ?: return@LaunchedEffect
                if (targetCh !in idx.range) {
                    if (chapterJump == null) goTo(targetCh, targetBlock = targetBlk, fromTtsAutoFollow = true)
                    return@LaunchedEffect
                }
                val useBlockItem = shouldAnchorContinuousScrollToBlockItem(
                    anchorToActiveTts = true,
                    localBlockIndex = targetBlk,
                    sentenceIndex = ttsState.sentenceIndex,
                    rawCharOffset = targetChar
                )
                val targetItem = if (useBlockItem) idx.itemIndexForBlock(targetCh, targetBlk) else idx.itemIndexFor(targetCh, targetBlk, 0)
                val rawVisible = listState.layoutInfo.visibleItemsInfo
                val visibleItems = rawVisible.map {
                    TtsScrollVisibleItem(it.index, it.offset, it.offset + it.size)
                }
                val inSafeZone = isScrollItemInSafeTtsZone(
                    visibleItems = visibleItems,
                    targetItemIndex = targetItem,
                    viewportHeightPx = scrollViewportHeightPx,
                    sentenceIndex = ttsState.sentenceIndex,
                    sentenceCount = ttsState.sentenceCount
                )
                if (!inSafeZone) {
                    isProgrammaticTtsJump = true
                    userScrollInteracted = false
                    try {
                        val targetHeight = rawVisible.firstOrNull { it.index == targetItem }?.size ?: 0
                        val centerOffset = computeTtsScrollCenterOffsetPx(
                            viewportHeightPx = scrollViewportHeightPx,
                            itemHeightPx = targetHeight,
                            sentenceIndex = ttsState.sentenceIndex,
                            sentenceCount = ttsState.sentenceCount
                        )
                        if (isReaderForeground) {
                            runCatching { listState.animateScrollToItem(targetItem, centerOffset) }
                        } else {
                            runCatching { listState.scrollToItem(targetItem, centerOffset) }
                        }
                    } finally {
                        isProgrammaticTtsJump = false
                    }
                }
            } else {
                if (targetCh != chapterIndex) {
                    pendingTtsCharOffset = targetChar
                    isProgrammaticTtsJump = true
                    try {
                        goTo(targetCh, toEnd = false, targetBlock = targetBlk, fromTtsAutoFollow = true)
                    } finally {
                        isProgrammaticTtsJump = false
                    }
                } else if (paginatedPagerReady && currentPageGroupsChapter == chapterIndex && currentPageGroupsSnapshot.isNotEmpty()) {
                    val targetPage = pageIndexForBlockAndChar(currentPageGroupsSnapshot, targetBlk, targetChar)
                    val nextPage = resolvePaginatedFollowTargetPage(
                        currentPage = currentPaginatedPage,
                        targetPage = targetPage,
                        pageCount = currentPageGroupsSnapshot.size
                    )
                    if (nextPage != null) {
                        activePagerJumpHandler?.invoke(nextPage, !isReaderForeground)
                    }
                }
            }
        }

        // 连续滚动模式检测用户主动拖动/音量键滚动，翻离朗读区立即解锁跟随，翻回时静默重新衔接
        LaunchedEffect(listState, ttsActiveForBook, readerMode, restored, scrollReady, streamIndex) {
            val idx = streamIndex
            if (!ttsActiveForBook || !readerMode || !restored || !scrollReady || idx == null) return@LaunchedEffect
            snapshotFlow {
                Triple(
                    listState.firstVisibleItemIndex,
                    listState.layoutInfo.visibleItemsInfo.map { it.index },
                    listState.isScrollInProgress
                )
            }.collect { (_, visibleIndices, scrolling) ->
                if (isProgrammaticTtsJump) return@collect
                if (userScrollInteracted || isListDragged) {
                    val targetCh = ttsState.chapterIndex.coerceIn(0, loaded.chapters.lastIndex)
                    val targetBlk = ttsState.localBlockIndex.coerceAtLeast(0)
                    val targetItem = idx.itemIndexFor(targetCh, targetBlk, 0)
                    val isVisible = targetItem in visibleIndices
                    ttsAutoFollowEnabled = resolveFollowAfterUserNavigation(
                        ttsActiveForBook = true,
                        isUserAtTtsPosition = isVisible
                    )
                    if (!scrolling && !isListDragged) {
                        userScrollInteracted = false
                    }
                }
            }
        }

        // Continuous scroll mode: race-free positioning on initial restore, mode switch, or explicit chapter jump
        LaunchedEffect(bookId, readerMode, restored, scrollSyncNonce, streamIndex) {
            val idx = streamIndex
            if (!restored || !readerMode || idx == null) return@LaunchedEffect
            // 后台补齐章节时 LazyColumn 依靠稳定的 key 原地续排，避免重置首段内偏移。
            if (loaded.online != null && scrollReady && chapterIndex in idx.range) return@LaunchedEffect
            scrollReady = false
            snapshotFlow { listState.layoutInfo.totalItemsCount }.first { it > 0 }
            val liveTts = ReaderTtsManager.state.value
            val anchorToActiveTts = liveTts.active &&
                liveTts.bookId == loaded.id &&
                liveTts.chapterIndex in idx.range &&
                ttsAutoFollowEnabled
            val effectiveCh = if (anchorToActiveTts) {
                liveTts.chapterIndex.coerceIn(0, loaded.chapters.lastIndex)
            } else {
                chapterIndex
            }
            val effectiveBlk = if (anchorToActiveTts) {
                liveTts.localBlockIndex.coerceAtLeast(0)
            } else {
                currentBlock
            }
            val effectiveChar = if (anchorToActiveTts) {
                maxOf(liveTts.activeRawCharStart, liveTts.spokenRawCharCursor).coerceAtLeast(0)
            } else 0
            if (anchorToActiveTts) {
                chapterIndex = effectiveCh
                currentBlock = effectiveBlk
                currentOffset = 0
            }
            val useBlockItem = shouldAnchorContinuousScrollToBlockItem(
                anchorToActiveTts = anchorToActiveTts,
                localBlockIndex = effectiveBlk,
                sentenceIndex = if (anchorToActiveTts) liveTts.sentenceIndex else 0,
                rawCharOffset = effectiveChar
            )
            val targetItem = if (useBlockItem) {
                idx.itemIndexForBlock(effectiveCh, effectiveBlk)
            } else {
                idx.itemIndexFor(effectiveCh, effectiveBlk, currentOffset)
            }
            val targetOffset = if (anchorToActiveTts) {
                if (scrollViewportHeightPx > 0) {
                    computeTtsScrollCenterOffsetPx(
                        viewportHeightPx = scrollViewportHeightPx,
                        sentenceIndex = liveTts.sentenceIndex,
                        sentenceCount = liveTts.sentenceCount
                    )
                } else 0
            } else if (effectiveBlk == 0 && currentOffset == 0) {
                0
            } else {
                currentOffset.coerceAtLeast(0)
            }
            listState.scrollToItem(targetItem, targetOffset)
            if (anchorToActiveTts && liveTts.sentenceCount > 1 && liveTts.sentenceIndex > 0 && scrollViewportHeightPx > 0) {
                withFrameNanos { }
                val measuredHeight = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == targetItem }?.size ?: 0
                if (measuredHeight > (scrollViewportHeightPx * 0.68f).toInt()) {
                    val exactOffset = computeTtsScrollCenterOffsetPx(
                        viewportHeightPx = scrollViewportHeightPx,
                        itemHeightPx = measuredHeight,
                        sentenceIndex = liveTts.sentenceIndex,
                        sentenceCount = liveTts.sentenceCount
                    )
                    listState.scrollToItem(targetItem, exactOffset)
                }
            } else if (targetOffset > 0) {
                withFrameNanos { }
                if (listState.layoutInfo.visibleItemsInfo.none { it.index == targetItem }) {
                    listState.scrollToItem(targetItem, 0)
                }
            }
            currentOffset = if (listState.firstVisibleItemIndex == targetItem) listState.firstVisibleItemScrollOffset else 0
            if (ttsActiveForBook && !isProgrammaticTtsJump && !ttsAutoFollowEnabled) {
                withFrameNanos { }
                val ttsCh = ttsState.chapterIndex.coerceIn(0, loaded.chapters.lastIndex)
                val ttsBlk = ttsState.localBlockIndex.coerceAtLeast(0)
                val ttsItem = idx.itemIndexForBlock(ttsCh, ttsBlk)
                if (listState.layoutInfo.visibleItemsInfo.any { it.index == ttsItem }) {
                    ttsAutoFollowEnabled = true
                }
            }
            scrollReady = true
        }

        // Continuous scroll mode: track cross-chapter scroll position, prefetch ±8 blocks and debounce persist
        LaunchedEffect(listState, bookId, readerMode, restored, scrollReady, streamIndex) {
            val idx = streamIndex
            if (!restored || !readerMode || !scrollReady || idx == null) return@LaunchedEffect
            scheduleSave()
            blockCache.prefetchAround(chapterBlocks, currentBlock, radius = 8)
            snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
                .drop(1)
                .collect { (first, offset) ->
                    val pos = idx.positionAt(first, offset)
                    chapterIndex = pos.chapterIndex
                    currentBlock = pos.localBlockIndex
                    currentOffset = pos.pixelOffset
                    latestPercent = pos.percent
                    val activeChBlocks = sliceChapterBlocks(loaded.chapters, loaded.blocks, pos.chapterIndex)
                    scope.launch { blockCache.prefetchAround(activeChBlocks, pos.localBlockIndex, radius = 8) }
                    scheduleSave()
                }
        }

        val saveOnDispose by rememberUpdatedState<() -> Boolean> { persistBeforeLeaving() }
        DisposableEffect(bookId) {
            onDispose { saveOnDispose() }
        }

        BackHandler(fullImageIndex != null) { fullImageIndex = null }
        BackHandler(
            fullImageIndex == null &&
                (drawerState.isOpen || showSettings || showAppearanceSheet || showSearchSheet || selectedBlockTarget != null || showTtsOptionsSheet)
        ) {
            showSettings = false
            showAppearanceSheet = false
            showSearchSheet = false
            selectedBlockTarget = null
            showTtsOptionsSheet = false
            scope.launch { drawerState.close() }
        }
        BackHandler(
            fullImageIndex == null &&
                !drawerState.isOpen &&
                !showSettings &&
                !showAppearanceSheet &&
                !showSearchSheet &&
                selectedBlockTarget == null &&
                !showTtsOptionsSheet
        ) { exitReader() }

        fun openImageLightbox(chIdx: Int, path: String) {
            val illus = illustrationsState
            if (illus != null) {
                val idx = illus.indexOfFirst { it.chapterIndex == chIdx && it.imagePath == path }
                    .takeIf { it >= 0 }
                    ?: illus.indexOfFirst { it.imagePath == path }
                if (idx >= 0) fullImageIndex = idx
            } else {
                pendingLightboxTarget = chIdx to path
            }
        }

        val windowWidthDp = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp().value }
        val drawerWidth = minOf(320f, windowWidthDp * 0.86f).dp

        ModalNavigationDrawer(
            drawerState = drawerState,
            gesturesEnabled = drawerState.isOpen,
            drawerContent = {
                ModalDrawerSheet(
                    modifier = Modifier.width(drawerWidth + safeInsets.start),
                    drawerContainerColor = colors.background,
                    windowInsets = WindowInsets(0, 0, 0, 0)
                ) {
                    if (drawerVisible) {
                        ReaderCatalogGalleryDrawerContent(
                            book = loaded,
                            currentChapterIndex = chapterIndex,
                            illustrations = illustrationsState.orEmpty(),
                            chapterImageCounts = chapterImageCountsState.orEmpty(),
                            colors = colors,
                            isOpen = drawerState.isOpen,
                            isDark = palette.isDark,
                            annotations = annotations,
                            safeTopPadding = safeInsets.top,
                            safeBottomPadding = safeInsets.bottom,
                            safeStartPadding = safeInsets.start,
                            onClose = { scope.launch { drawerState.close() } },
                            onSelectChapter = { target ->
                                scope.launch { goTo(target, toEnd = false) }
                            },
                            onOpenIllustration = { idx ->
                                scope.launch { drawerState.close() }
                                fullImageIndex = idx
                            },
                            onJumpToLocation = { targetCh, targetBlk ->
                                scope.launch {
                                    goTo(targetCh, toEnd = false, targetBlock = targetBlk)
                                    pulsedLocation = targetCh to targetBlk
                                }
                            },
                            onRemoveBookmark = { bmId ->
                                scope.launch {
                                    annotations = annotationRepo.removeBookmark(loaded.id, bmId)
                                    showToast("已删除书签")
                                }
                            },
                            onEditHighlight = { hl ->
                                scope.launch { drawerState.close() }
                                selectedBlockTarget = SelectedBlockTarget(
                                    chapterIndex = hl.chapterIndex,
                                    localBlockIndex = hl.localBlockIndex,
                                    chapterTitle = hl.chapterTitle,
                                    text = hl.excerpt
                                )
                            },
                            onRemoveHighlight = { hlId ->
                                scope.launch {
                                    annotations = annotationRepo.removeHighlightById(loaded.id, hlId)
                                    showToast("已删除划线与批注")
                                }
                            },
                            onExportMarkdown = {
                                val md = annotationRepo.exportToMarkdown(loaded.title, loaded.author, annotations)
                                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_SUBJECT, "《${loaded.title}》阅读书摘")
                                    putExtra(Intent.EXTRA_TEXT, md)
                                }
                                runCatching {
                                    context.startActivity(Intent.createChooser(shareIntent, "导出 Markdown 书摘"))
                                }.onFailure {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    cm?.setPrimaryClip(ClipData.newPlainText("阅读书摘", md))
                                    showToast("已复制 Markdown 书摘到剪贴板")
                                }
                            },
                            onCopyMarkdown = {
                                val md = annotationRepo.exportToMarkdown(loaded.title, loaded.author, annotations)
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                cm?.setPrimaryClip(ClipData.newPlainText("阅读书摘", md))
                                showToast("已复制 Markdown 书摘")
                            },
                            failedChapters = failedChapters,
                            onEditChapters = if (loaded.online != null) null else ({
                                scope.launch { drawerState.close() }
                                showChapterOrderEditor = true
                            })
                        )
                    } else {
                        Box(Modifier.fillMaxSize())
                    }
                }
            }
        ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(palette.background)
                .paperTexture(palette.effectiveTexture, palette.isDark)
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(
                        top = safeInsets.top,
                        bottom = safeInsets.bottom,
                        start = safeInsets.start,
                        end = safeInsets.end
                    )
            ) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    if (readerMode) {
                        val activeStream = streamIndex
                        if (activeStream == null) {
                            Box(Modifier.fillMaxSize())
                        } else {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .onSizeChanged { scrollViewportHeightPx = it.height }
                                .pointerInput(Unit) { detectTapGestures(onTap = { showTools = !showTools }) },
                            contentPadding = PaddingValues(horizontal = settings.horizontalMarginDp.dp, vertical = 18.dp)
                        ) {
                            items(activeStream.items, key = { it.key }) { item ->
                                when (item) {
                                    is StreamItem.MissingImageBanner -> {
                                        Text(
                                            "⚠ 本书缺少 ${item.missingCount} 张图片，已保留缺图占位",
                                            color = MaterialTheme.colorScheme.error,
                                            fontSize = 12.sp,
                                            modifier = Modifier.padding(bottom = 16.dp)
                                        )
                                    }
                                    is StreamItem.ChapterHeader -> {
                                        Column(Modifier.fillMaxWidth().padding(top = if (item.chapterIndex == 0) 8.dp else 28.dp, bottom = 22.dp)) {
                                            if (item.chapterIndex == activeStream.range.first && item.chapterIndex > 0) {
                                                val before = item.chapterIndex - 1
                                                ReaderChapterBoundary(
                                                    before, true, false, failedChapters[before], colors,
                                                    loaded.online?.url(before), onOpenWeb
                                                ) { scope.launch { goTo(before, toEnd = true) } }
                                            }
                                            if (item.chapterIndex > 0) {
                                                HorizontalDivider(
                                                    Modifier.padding(bottom = 24.dp),
                                                    color = colors.text.copy(alpha = 0.12f)
                                                )
                                            }
                                            Text(
                                                item.title,
                                                Modifier.fillMaxWidth(),
                                                style = bodyStyle.copy(
                                                    fontSize = (settings.fontSize + 4).sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            )
                                        }
                                    }
                                    is StreamItem.ContentBlock -> {
                                        val skipTitle = if (item.localBlockIndex == 0 && item.block.kind == BlockKind.HEADING) {
                                            loaded.chapters.getOrNull(item.chapterIndex)?.title
                                        } else null
                                        val hl = highlightMap[item.chapterIndex to item.localBlockIndex]
                                        val isPulsed = pulsedLocation == (item.chapterIndex to item.localBlockIndex)
                                        val isSpeaking = ttsActiveForBook &&
                                            ttsState.chapterIndex == item.chapterIndex &&
                                            ttsState.localBlockIndex == item.localBlockIndex
                                        val sentenceHighlightRange = if (isSpeaking && ttsState.activeRawCharEnd > ttsState.activeRawCharStart) {
                                            ttsState.activeRawCharStart until ttsState.activeRawCharEnd
                                        } else null
                                        val remainingHighlightRange = if (sentenceHighlightRange != null) {
                                            val cursor = ttsState.spokenRawCharCursor.coerceIn(ttsState.activeRawCharStart, ttsState.activeRawCharEnd)
                                            if (cursor < ttsState.activeRawCharEnd) cursor until ttsState.activeRawCharEnd else IntRange.EMPTY
                                        } else null
                                        ReaderBlock(
                                            chapter = item.chapterIndex,
                                            block = item.block,
                                            book = loaded,
                                            settings = settings,
                                            colors = colors,
                                            isDark = palette.isDark,
                                            bodyStyle = bodyStyle,
                                            blockCache = blockCache,
                                            skipIfHeadingMatches = skipTitle,
                                            highlight = hl,
                                            isPulsed = isPulsed,
                                            isTtsSpeaking = isSpeaking,
                                            ttsHighlightRange = sentenceHighlightRange,
                                            ttsRemainingRange = remainingHighlightRange,
                                            onBodyTap = { showTools = !showTools },
                                            onBodyLongPress = { blkText ->
                                                selectedBlockTarget = SelectedBlockTarget(
                                                    chapterIndex = item.chapterIndex,
                                                    localBlockIndex = item.localBlockIndex,
                                                    chapterTitle = loaded.chapters.getOrNull(item.chapterIndex)?.title.orEmpty(),
                                                    text = blkText
                                                )
                                            },
                                            onNoteBadgeClick = { blkText ->
                                                selectedBlockTarget = SelectedBlockTarget(
                                                    chapterIndex = item.chapterIndex,
                                                    localBlockIndex = item.localBlockIndex,
                                                    chapterTitle = loaded.chapters.getOrNull(item.chapterIndex)?.title.orEmpty(),
                                                    text = blkText
                                                )
                                            },
                                            onImage = { path, _ -> openImageLightbox(item.chapterIndex, path) }
                                        )
                                    }
                                    is StreamItem.ChapterEnd -> {
                                        Text(
                                            when {
                                                !item.isLastChapter -> "—— 本章完 ——"
                                                loaded.online != null -> "—— 已读至最新章 ——"
                                                else -> "—— 全书完 ——"
                                            },
                                            Modifier.fillMaxWidth().padding(vertical = 20.dp),
                                            textAlign = TextAlign.Center,
                                            fontSize = 12.sp,
                                            color = colors.secondary
                                        )
                                        if (item.chapterIndex == activeStream.range.last && !item.isLastChapter) {
                                            val next = item.chapterIndex + 1
                                            ReaderChapterBoundary(
                                                next, false, prefetching == next, failedChapters[next], colors,
                                                loaded.online?.url(next), onOpenWeb
                                            ) { scope.launch { goTo(next) } }
                                        }
                                    }
                                }
                            }
                        }
                        }
                    } else {
                        var pagerLeftInRootPx by remember { mutableFloatStateOf(0f) }
                        BoxWithConstraints(
                            Modifier
                                .fillMaxSize()
                                .onGloballyPositioned { coords ->
                                    pagerLeftInRootPx = coords.positionInRoot().x
                                }
                        ) {
                            val pagerWidthPx = with(LocalDensity.current) { maxWidth.toPx() }
                            val skipLeadingHeading = chapterBlocks.firstOrNull()?.kind == BlockKind.HEADING
                            var pageGroupsState by remember(loaded.id, chapterBlocks, chapterIndex) {
                                mutableStateOf<List<List<PageSlice>>?>(null)
                            }
                            LaunchedEffect(
                                loaded.id,
                                chapterBlocks,
                                chapterIndex,
                                settings.fontSize,
                                settings.lineSpacing,
                                settings.paragraphSpacingDp,
                                settings.horizontalMarginDp,
                                maxWidth,
                                maxHeight,
                                skipLeadingHeading
                            ) {
                                paginatedPagerReady = false
                                val sourceFile = loaded.source(chapterIndex)
                                val initialJumpToEnd = pagerJumpToEnd
                                val initialTargetBlock = currentBlock
                                val initialTtsCharOffset = pendingTtsCharOffset
                                val computed = withContext(Dispatchers.IO) {
                                    val pages = paginateChapterSlices(
                                        blocks = chapterBlocks,
                                        fontSizeSp = settings.fontSize,
                                        lineSpacing = settings.lineSpacing,
                                        viewportHeightDp = maxHeight.value,
                                        viewportWidthDp = maxWidth.value,
                                        paragraphSpacingDp = settings.paragraphSpacingDp,
                                        horizontalMarginDp = settings.horizontalMarginDp,
                                        skipLeadingHeading = skipLeadingHeading,
                                        readBlockText = { block ->
                                            blockCache.getIfPresent(block)
                                                ?: readerBlockTextOrEmpty(sourceFile, block).also {
                                                    blockCache.put(block, it)
                                                }
                                        }
                                    )
                                    // 预热目标首屏及相邻页（±1页）文本缓存，避免 HorizontalPager 挂载后二次重排
                                    if (pages.isNotEmpty()) {
                                        val liveTts = ReaderTtsManager.state.value
                                        val liveTtsForBook = liveTts.active && liveTts.bookId == loaded.id
                                        val approxTarget = resolvePaginatedRestoreTargetPage(
                                            pageCount = pages.size,
                                            pagerJumpToEnd = initialJumpToEnd,
                                            ttsActiveForBook = liveTtsForBook,
                                            ttsAutoFollowEnabled = ttsAutoFollowEnabled,
                                            currentChapterIndex = chapterIndex,
                                            ttsChapterIndex = liveTts.chapterIndex,
                                            ttsLocalBlockIndex = liveTts.localBlockIndex,
                                            ttsCharOffset = maxOf(liveTts.activeRawCharStart, liveTts.spokenRawCharCursor),
                                            currentBlock = initialTargetBlock,
                                            pendingCharOffset = initialTtsCharOffset,
                                            currentPageCharStart = currentPageCharStart,
                                            findPageByBlockAndChar = { blk, ch -> pageIndexForBlockAndChar(pages, blk, ch) },
                                            findPageByBlock = { blk -> pageIndexForBlockSlices(pages, blk) }
                                        )
                                        val fromPage = (approxTarget - 1).coerceAtLeast(0)
                                        val toPage = (approxTarget + 1).coerceAtMost(pages.lastIndex)
                                        for (p in fromPage..toPage) {
                                            for (slice in pages[p]) {
                                                val b = chapterBlocks.getOrNull(slice.localBlockIndex) ?: continue
                                                if (b.kind != BlockKind.RULE && b.kind != BlockKind.IMAGE && blockCache.getIfPresent(b) == null) {
                                                    blockCache.put(b, readerBlockTextOrEmpty(sourceFile, b))
                                                }
                                            }
                                        }
                                    }
                                    pages
                                }
                                pageGroupsState = computed
                                currentPageGroupsSnapshot = computed
                                currentPageGroupsChapter = chapterIndex
                            }

                            val pageGroups = pageGroupsState
                            if (pageGroups == null) {
                                Box(Modifier.fillMaxSize())
                            } else {
                            val contentPageCount = pageGroups.size.coerceAtLeast(1)
                            val pagerState = key(loaded.id, chapterIndex, contentPageCount) {
                                val initial = resolvePaginatedRestoreTargetPage(
                                    pageCount = contentPageCount,
                                    pagerJumpToEnd = pagerJumpToEnd,
                                    ttsActiveForBook = ttsActiveForBook,
                                    ttsAutoFollowEnabled = ttsAutoFollowEnabled,
                                    currentChapterIndex = chapterIndex,
                                    ttsChapterIndex = ttsState.chapterIndex,
                                    ttsLocalBlockIndex = ttsState.localBlockIndex,
                                    ttsCharOffset = maxOf(ttsState.activeRawCharStart, ttsState.spokenRawCharCursor),
                                    currentBlock = currentBlock,
                                    pendingCharOffset = pendingTtsCharOffset,
                                    currentPageCharStart = currentPageCharStart,
                                    findPageByBlockAndChar = { blk, ch -> pageIndexForBlockAndChar(pageGroups, blk, ch) },
                                    findPageByBlock = { blk -> pageIndexForBlockSlices(pageGroups, blk) }
                                )
                                rememberPagerState(initialPage = initial) { contentPageCount }
                            }
                            var pagerReady by remember(loaded.id, chapterIndex, contentPageCount) { mutableStateOf(false) }
                            var activePagerJumpJob by remember(loaded.id, chapterIndex, contentPageCount) { mutableStateOf<Job?>(null) }
                            var programmaticJumpGen by remember(loaded.id, chapterIndex, contentPageCount) { mutableLongStateOf(0L) }
                            val isPagerDragged by pagerState.interactionSource.collectIsDraggedAsState()

                            LaunchedEffect(isPagerDragged, pagerState.currentPage, ttsActiveForBook, chapterIndex, contentPageCount) {
                                if (isPagerDragged && ttsActiveForBook) {
                                    val ttsChar = maxOf(ttsState.activeRawCharStart, ttsState.spokenRawCharCursor).coerceAtLeast(0)
                                    val ttsPage = if (chapterIndex == ttsState.chapterIndex) {
                                        pageIndexForBlockAndChar(pageGroups, ttsState.localBlockIndex, ttsChar)
                                            .coerceIn(0, contentPageCount - 1)
                                    } else -1
                                    if (pagerState.currentPage != ttsPage) {
                                        programmaticPagerTargetPage = -1
                                        ttsAutoFollowEnabled = false
                                    }
                                }
                            }

                            fun handlePagerTapZone(zone: TapZone, centerAction: (() -> Unit)? = null) {
                                when (zone) {
                                    TapZone.CENTER -> {
                                        if (centerAction != null) centerAction()
                                        else showTools = !showTools
                                    }
                                    TapZone.PREVIOUS -> {
                                        showTools = false
                                        programmaticPagerTargetPage = -1
                                        scope.launch {
                                            if (pagerState.currentPage > 0) {
                                                val destPage = pagerState.currentPage - 1
                                                if (ttsActiveForBook) {
                                                    val ttsChar = maxOf(ttsState.activeRawCharStart, ttsState.spokenRawCharCursor).coerceAtLeast(0)
                                                    val ttsPage = if (chapterIndex == ttsState.chapterIndex) {
                                                        pageIndexForBlockAndChar(pageGroups, ttsState.localBlockIndex, ttsChar)
                                                            .coerceIn(0, contentPageCount - 1)
                                                    } else -1
                                                    ttsAutoFollowEnabled = resolveFollowAfterUserNavigation(
                                                        ttsActiveForBook = true,
                                                        isUserAtTtsPosition = (chapterIndex == ttsState.chapterIndex && destPage == ttsPage)
                                                    )
                                                }
                                                pagerState.animateScrollToPage(destPage)
                                            } else if (chapterIndex > 0) {
                                                goTo(chapterIndex - 1, toEnd = true)
                                            }
                                        }
                                    }
                                    TapZone.NEXT -> {
                                        showTools = false
                                        programmaticPagerTargetPage = -1
                                        scope.launch {
                                            if (pagerState.currentPage < contentPageCount - 1) {
                                                val destPage = pagerState.currentPage + 1
                                                if (ttsActiveForBook) {
                                                    val ttsChar = maxOf(ttsState.activeRawCharStart, ttsState.spokenRawCharCursor).coerceAtLeast(0)
                                                    val ttsPage = if (chapterIndex == ttsState.chapterIndex) {
                                                        pageIndexForBlockAndChar(pageGroups, ttsState.localBlockIndex, ttsChar)
                                                            .coerceIn(0, contentPageCount - 1)
                                                    } else -1
                                                    ttsAutoFollowEnabled = resolveFollowAfterUserNavigation(
                                                        ttsActiveForBook = true,
                                                        isUserAtTtsPosition = (chapterIndex == ttsState.chapterIndex && destPage == ttsPage)
                                                    )
                                                }
                                                pagerState.animateScrollToPage(destPage)
                                            } else if (chapterIndex < loaded.chapters.lastIndex) {
                                                goTo(chapterIndex + 1, toEnd = false)
                                            }
                                        }
                                    }
                                }
                            }

                            fun syncCurrentPageSliceMeta(pageIdx: Int) {
                                val slices = pageGroups.getOrNull(pageIdx).orEmpty()
                                val first = slices.firstOrNull()
                                val last = slices.lastOrNull()
                                currentPageCharStart = first?.charStart?.coerceAtLeast(0) ?: 0
                                currentPageBlockEnd = last?.localBlockIndex ?: currentBlock
                                currentPageCharEnd = if (first != null && first.charEnd >= 0) first.charEnd else Int.MAX_VALUE
                            }

                            LaunchedEffect(loaded.id, chapterIndex, contentPageCount, restored, pagerJumpNonce) {
                                if (!restored) return@LaunchedEffect
                                val jumpToEndNow = pagerJumpToEnd
                                val pendingCharNow = pendingTtsCharOffset
                                fun resolveLiveTarget(): Int {
                                    val liveTts = ReaderTtsManager.state.value
                                    val liveTtsForBook = liveTts.active && liveTts.bookId == loaded.id
                                    return resolvePaginatedRestoreTargetPage(
                                        pageCount = contentPageCount,
                                        pagerJumpToEnd = jumpToEndNow,
                                        ttsActiveForBook = liveTtsForBook,
                                        ttsAutoFollowEnabled = ttsAutoFollowEnabled,
                                        currentChapterIndex = chapterIndex,
                                        ttsChapterIndex = liveTts.chapterIndex,
                                        ttsLocalBlockIndex = liveTts.localBlockIndex,
                                        ttsCharOffset = maxOf(liveTts.activeRawCharStart, liveTts.spokenRawCharCursor),
                                        currentBlock = currentBlock,
                                        pendingCharOffset = pendingCharNow,
                                        currentPageCharStart = currentPageCharStart,
                                        findPageByBlockAndChar = { blk, ch -> pageIndexForBlockAndChar(pageGroups, blk, ch) },
                                        findPageByBlock = { blk -> pageIndexForBlockSlices(pageGroups, blk) }
                                    )
                                }
                                val initialTargetPage = resolveLiveTarget()
                                if (pagerReady && pagerState.currentPage == initialTargetPage) {
                                    if (jumpToEndNow) pagerJumpToEnd = false
                                    if (pendingCharNow >= 0 && !(ttsActiveForBook && ttsAutoFollowEnabled && chapterIndex == ttsState.chapterIndex)) {
                                        pendingTtsCharOffset = -1
                                    }
                                    currentPaginatedPage = initialTargetPage
                                    paginatedPageCounter = "${initialTargetPage + 1}/$contentPageCount 页"
                                    syncCurrentPageSliceMeta(initialTargetPage)
                                    paginatedPagerReady = true
                                    return@LaunchedEffect
                                }
                                pagerReady = false
                                paginatedPagerReady = false
                                snapshotFlow { pagerState.layoutInfo.visiblePagesInfo.size }.first { it > 0 }
                                // 布局完成后再次以实时 ttsState 重算目标页：防止后台挂起期间听书已前进多页，醒来仍滚回旧页/章首
                                val finalTargetPage = resolveLiveTarget()
                                if (jumpToEndNow) pagerJumpToEnd = false
                                if (pendingCharNow >= 0 && !(ttsActiveForBook && ttsAutoFollowEnabled && chapterIndex == ttsState.chapterIndex)) {
                                    pendingTtsCharOffset = -1
                                }
                                if (pagerState.currentPage != finalTargetPage) {
                                    pagerState.scrollToPage(finalTargetPage)
                                }
                                val activePage = pagerState.currentPage.coerceIn(0, contentPageCount - 1)
                                currentPaginatedPage = activePage
                                val liveTtsAfter = ReaderTtsManager.state.value
                                val anchoredToLiveTts = liveTtsAfter.active &&
                                    liveTtsAfter.bookId == loaded.id &&
                                    ttsAutoFollowEnabled &&
                                    chapterIndex == liveTtsAfter.chapterIndex
                                if (anchoredToLiveTts) {
                                    val safeBlk = liveTtsAfter.localBlockIndex.coerceIn(0, chapterBlocks.lastIndex.coerceAtLeast(0))
                                    currentBlock = safeBlk
                                    currentOffset = 0
                                    latestPercent = readerWeightedProgressPercent(loaded.chapters, chapterIndex, chapterBlocks, safeBlk, loaded.online != null)
                                } else {
                                    val pageFirstBlock = firstBlockOfPageSlices(pageGroups, activePage)
                                    if (pageFirstBlock != null) {
                                        currentBlock = pageFirstBlock
                                        currentOffset = 0
                                        latestPercent = readerWeightedProgressPercent(loaded.chapters, chapterIndex, chapterBlocks, pageFirstBlock, loaded.online != null)
                                    }
                                }
                                paginatedPageCounter = "${activePage + 1}/$contentPageCount 页"
                                syncCurrentPageSliceMeta(activePage)
                                if (ttsActiveForBook && !isProgrammaticTtsJump && !ttsAutoFollowEnabled && chapterIndex == ttsState.chapterIndex) {
                                    val ttsChar = maxOf(ttsState.activeRawCharStart, ttsState.spokenRawCharCursor).coerceAtLeast(0)
                                    val ttsPage = pageIndexForBlockAndChar(pageGroups, ttsState.localBlockIndex, ttsChar)
                                        .coerceIn(0, contentPageCount - 1)
                                    if (activePage == ttsPage) {
                                        ttsAutoFollowEnabled = true
                                    }
                                }
                                pagerReady = true
                                paginatedPagerReady = true
                            }

                            DisposableEffect(loaded.id, chapterIndex, contentPageCount, pagerState) {
                                activePageTurnHandler = { isNext ->
                                    handlePagerTapZone(if (isNext) TapZone.NEXT else TapZone.PREVIOUS)
                                }
                                activePagerJumpHandler = { targetPage, forceImmediate ->
                                    val safeTarget = targetPage.coerceIn(0, contentPageCount - 1)
                                    activePagerJumpJob?.cancel()
                                    val myGen = ++programmaticJumpGen
                                    activePagerJumpJob = scope.launch {
                                        if (isPagerDragged) return@launch
                                        if (pagerState.currentPage == safeTarget) {
                                            currentPaginatedPage = safeTarget
                                            val landedBlock = firstBlockOfPageSlices(pageGroups, safeTarget)
                                            if (landedBlock != null) {
                                                currentBlock = landedBlock
                                                currentOffset = 0
                                            }
                                            syncCurrentPageSliceMeta(safeTarget)
                                            paginatedPageCounter = "${safeTarget + 1}/$contentPageCount 页"
                                            return@launch
                                        }
                                        programmaticPagerTargetPage = safeTarget
                                        isProgrammaticTtsJump = true
                                        try {
                                            val immediate = forceImmediate || shouldUseImmediatePagerJump(
                                                isReaderForeground = isReaderForeground,
                                                currentPage = pagerState.currentPage,
                                                targetPage = safeTarget
                                            )
                                            if (immediate) {
                                                pagerState.scrollToPage(safeTarget)
                                            } else {
                                                pagerState.animateScrollToPage(safeTarget)
                                            }
                                            val landedPage = pagerState.currentPage.coerceIn(0, contentPageCount - 1)
                                            currentPaginatedPage = landedPage
                                            val landedBlock = firstBlockOfPageSlices(pageGroups, landedPage)
                                            if (landedBlock != null) {
                                                currentBlock = landedBlock
                                                currentOffset = 0
                                                latestPercent = readerWeightedProgressPercent(
                                                    loaded.chapters,
                                                    chapterIndex,
                                                    chapterBlocks,
                                                    landedBlock, loaded.online != null
                                                )
                                            }
                                            syncCurrentPageSliceMeta(landedPage)
                                            paginatedPageCounter = "${landedPage + 1}/$contentPageCount 页"
                                        } finally {
                                            if (programmaticJumpGen == myGen) {
                                                isProgrammaticTtsJump = false
                                            }
                                        }
                                    }
                                }
                                onDispose {
                                    activePagerJumpJob?.cancel()
                                    activePagerJumpJob = null
                                    activePageTurnHandler = null
                                    activePagerJumpHandler = null
                                    paginatedPagerReady = false
                                }
                            }

                            LaunchedEffect(pagerState, loaded.id, chapterIndex, contentPageCount, restored, pagerReady) {
                                if (!restored || !pagerReady) return@LaunchedEffect
                                scheduleSave()
                                snapshotFlow { pagerState.settledPage }.drop(1).collect { settled ->
                                    if (settled in 0 until contentPageCount) {
                                        currentPaginatedPage = settled
                                        val firstBlock = firstBlockOfPageSlices(pageGroups, settled) ?: 0
                                        currentBlock = firstBlock
                                        currentOffset = 0
                                        syncCurrentPageSliceMeta(settled)
                                        if (settled == programmaticPagerTargetPage) {
                                            programmaticPagerTargetPage = -1
                                        } else if (ttsActiveForBook && !isProgrammaticTtsJump) {
                                            val ttsChar = maxOf(ttsState.activeRawCharStart, ttsState.spokenRawCharCursor).coerceAtLeast(0)
                                            val ttsPage = if (chapterIndex == ttsState.chapterIndex) {
                                                pageIndexForBlockAndChar(pageGroups, ttsState.localBlockIndex, ttsChar)
                                                    .coerceIn(0, contentPageCount - 1)
                                            } else -1
                                            val atTts = isUserViewingTtsPosition(
                                                readerMode = false,
                                                currentChapterIndex = chapterIndex,
                                                ttsChapterIndex = ttsState.chapterIndex,
                                                currentPaginatedPage = settled,
                                                ttsPaginatedPage = ttsPage,
                                                isTtsItemVisibleInScroll = false
                                            )
                                            ttsAutoFollowEnabled = resolveFollowAfterUserNavigation(
                                                ttsActiveForBook = true,
                                                isUserAtTtsPosition = atTts
                                            )
                                        }
                                        latestPercent = readerWeightedProgressPercent(
                                            loaded.chapters,
                                            chapterIndex,
                                            chapterBlocks,
                                            firstBlock, loaded.online != null
                                        )
                                        paginatedPageCounter = "${settled + 1}/$contentPageCount 页"
                                        scope.launch(Dispatchers.IO) {
                                            val source = loaded.source(chapter.index)
                                            val fromP = (settled - 1).coerceAtLeast(0)
                                            val toP = (settled + 1).coerceAtMost(pageGroups.lastIndex)
                                            for (p in fromP..toP) {
                                                for (slice in pageGroups[p]) {
                                                    val b = chapterBlocks.getOrNull(slice.localBlockIndex) ?: continue
                                                    if (b.kind != BlockKind.RULE && b.kind != BlockKind.IMAGE && blockCache.getIfPresent(b) == null) {
                                                        blockCache.put(b, readerBlockTextOrEmpty(source, b))
                                                    }
                                                }
                                            }
                                        }
                                        scheduleSave()
                                    }
                                }
                            }

                            HorizontalPager(
                                state = pagerState,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .pointerInput(chapterIndex, contentPageCount) {
                                        detectTapGestures { offset ->
                                            handlePagerTapZone(resolveTapZone(offset.x, size.width.toFloat()))
                                        }
                                    },
                                contentPadding = PaddingValues(0.dp)
                            ) { page ->
                                val group = pageGroups.getOrNull(page).orEmpty()
                                val isSingleImage = group.size == 1 && chapterBlocks.getOrNull(group[0].localBlockIndex)?.kind == BlockKind.IMAGE
                                val isBookLastPage = chapterIndex == loaded.chapters.lastIndex && page == contentPageCount - 1
                                Column(
                                    Modifier
                                        .fillMaxSize()
                                        .padding(horizontal = settings.horizontalMarginDp.dp, vertical = 14.dp),
                                    verticalArrangement = if (isSingleImage) Arrangement.Center else Arrangement.Top
                                ) {
                                    if (page == 0) {
                                        Text(
                                            chapter.title,
                                            Modifier.fillMaxWidth().padding(bottom = 18.dp, top = 4.dp),
                                            style = bodyStyle.copy(
                                                fontSize = (settings.fontSize + 4).sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        )
                                        if (loaded.missingImages.isNotEmpty() && chapterIndex == 0) {
                                            Text(
                                                "⚠ 本书缺少 ${loaded.missingImages.size} 张图片，已保留缺图占位",
                                                color = MaterialTheme.colorScheme.error,
                                                fontSize = 12.sp,
                                                modifier = Modifier.padding(bottom = 12.dp)
                                            )
                                        }
                                    }
                                    if (group.isEmpty()) {
                                        Text("本章暂无内容", color = colors.secondary, modifier = Modifier.padding(top = 24.dp))
                                    } else {
                                        for (slice in group) {
                                            val block = chapterBlocks.getOrNull(slice.localBlockIndex) ?: continue
                                            val skipTitle = if (slice.localBlockIndex == 0 && block.kind == BlockKind.HEADING) chapter.title else null
                                            val hl = highlightMap[chapterIndex to slice.localBlockIndex]
                                            val isPulsed = pulsedLocation == (chapterIndex to slice.localBlockIndex)
                                            val isSpeaking = ttsActiveForBook &&
                                                ttsState.chapterIndex == chapterIndex &&
                                                ttsState.localBlockIndex == slice.localBlockIndex
                                            val sentenceHighlightRange = if (isSpeaking && ttsState.activeRawCharEnd > ttsState.activeRawCharStart) {
                                                ttsState.activeRawCharStart until ttsState.activeRawCharEnd
                                            } else null
                                            val remainingHighlightRange = if (sentenceHighlightRange != null) {
                                                val cursor = ttsState.spokenRawCharCursor.coerceIn(ttsState.activeRawCharStart, ttsState.activeRawCharEnd)
                                                if (cursor < ttsState.activeRawCharEnd) cursor until ttsState.activeRawCharEnd else IntRange.EMPTY
                                            } else null
                                            ReaderBlock(
                                                chapter = chapterIndex,
                                                block = block,
                                                book = loaded,
                                                settings = settings,
                                                colors = colors,
                                                isDark = palette.isDark,
                                                bodyStyle = bodyStyle,
                                                blockCache = blockCache,
                                                slice = slice,
                                                skipIfHeadingMatches = skipTitle,
                                                highlight = hl,
                                                isPulsed = isPulsed,
                                                isTtsSpeaking = isSpeaking,
                                                ttsHighlightRange = sentenceHighlightRange,
                                                ttsRemainingRange = remainingHighlightRange,
                                                pagerViewportWidthPx = pagerWidthPx,
                                                pagerLeftInRootPx = pagerLeftInRootPx,
                                                onBodyZoneTap = { zone -> handlePagerTapZone(zone) },
                                                onBodyLongPress = { blkText ->
                                                    selectedBlockTarget = SelectedBlockTarget(
                                                        chapterIndex = chapterIndex,
                                                        localBlockIndex = slice.localBlockIndex,
                                                        chapterTitle = chapter.title,
                                                        text = blkText
                                                    )
                                                },
                                                onNoteBadgeClick = { blkText ->
                                                    selectedBlockTarget = SelectedBlockTarget(
                                                        chapterIndex = chapterIndex,
                                                        localBlockIndex = slice.localBlockIndex,
                                                        chapterTitle = chapter.title,
                                                        text = blkText
                                                    )
                                                },
                                                onImage = { path, _ -> openImageLightbox(chapterIndex, path) },
                                                onImageZoneClick = { zone, path, _ ->
                                                    handlePagerTapZone(zone) {
                                                        openImageLightbox(chapterIndex, path)
                                                    }
                                                }
                                            )
                                        }
                                    }
                                    if (isBookLastPage) {
                                        Spacer(Modifier.weight(1f, fill = false))
                                        Column(
                                            Modifier.fillMaxWidth().padding(top = 18.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally
                                        ) {
                                            Text(if (loaded.online == null) "—— 全书完 ——" else "—— 已读至最新章 ——", color = colors.secondary, fontSize = 12.sp)
                                            TextButton(onClick = { exitReader() }) {
                                                Text("返回书库")
                                            }
                                        }
                                    }
                                }
                            }
                            }
                        }
                    }
                }

                ReaderCompactFooterBar(
                    showTools = showTools,
                    readerMode = readerMode,
                    chapter = chapter,
                    chapterIndex = chapterIndex,
                    totalChapters = loaded.chapters.size,
                    paginatedPageCounter = paginatedPageCounter,
                    chapterCharPrefixSums = chapterCharPrefixSums,
                    currentBlock = currentBlock,
                    currentPageCharStart = currentPageCharStart,
                    latestPercent = latestPercent,
                    batteryPercent = batteryPercent,
                    currentTimeText = currentTimeText,
                    ttsActiveForBook = ttsActiveForBook,
                    ttsState = ttsState,
                    colors = colors
                )
            }

            val animationsEnabled = rememberAnimationsEnabled()
            ReaderToastBanner(
                bookId = bookId,
                syncToast = syncToast,
                safeInsets = safeInsets,
                palette = palette,
                colors = colors,
                animationsEnabled = animationsEnabled,
                modifier = Modifier.align(Alignment.TopCenter)
            )

            ReaderTopBarOverlay(
                visible = showTools,
                animationsEnabled = animationsEnabled,
                bookTitle = loaded.title,
                chapterTitle = chapter.title,
                safeInsets = safeInsets,
                colors = colors,
                showSearchSheet = showSearchSheet,
                isBookmarkedHere = annotations.hasBookmark(chapterIndex, currentBlock),
                onExitReader = { exitReader() },
                onOpenSearch = {
                    showTools = false
                    showQuickThemeStrip = false
                    showSearchSheet = true
                },
                onToggleBookmark = {
                    scope.launch {
                        val targetBlk = chapterBlocks.getOrNull(currentBlock)
                        val rawExcerpt = if (targetBlk != null) {
                            blockCache.getIfPresent(targetBlk)
                                ?: runCatching { repo.text(loaded, targetBlk) }.getOrDefault("")
                        } else ""
                        val excerpt = stripMarkdownForSpeech(rawExcerpt)
                        val (updated, added) = annotationRepo.toggleBookmark(
                            bookId = loaded.id,
                            chapterIndex = chapterIndex,
                            localBlockIndex = currentBlock,
                            chapterTitle = chapter.title,
                            excerpt = excerpt
                        )
                        annotations = updated
                        showToast(if (added) "已添加书签" else "已取消书签")
                    }
                },
                modifier = Modifier.align(Alignment.TopCenter)
            )

            ReaderBottomDockOverlay(
                visible = showTools,
                animationsEnabled = animationsEnabled,
                chapters = loaded.chapters,
                chapterIndex = chapterIndex,
                settings = settings,
                palette = palette,
                colors = colors,
                safeInsets = safeInsets,
                showQuickThemeStrip = showQuickThemeStrip,
                lastLightTheme = lastLightTheme,
                lastDarkTheme = lastDarkTheme,
                drawerIsOpen = drawerState.isOpen,
                showSettings = showSettings,
                ttsActiveForBook = ttsActiveForBook,
                ttsState = ttsState,
                onSelectTheme = { nextTheme ->
                    if (palette.isDark) lastDarkTheme = settings.theme else lastLightTheme = settings.theme
                    settings.updateTheme(nextTheme)
                },
                onApplyCustomTheme = { slot -> settings.applyCustomTheme(slot) },
                onOpenStudio = {
                    showQuickThemeStrip = false
                    showTools = false
                    showAppearanceSheet = true
                },
                onJumpToChapter = { target -> scope.launch { goTo(target) } },
                onOpenCatalog = { openCatalogDrawer() },
                onToggleTts = { requestAndStartTts() },
                onToggleQuickThemeStrip = { showQuickThemeStrip = !showQuickThemeStrip },
                onOpenSettings = { showQuickThemeStrip = false; showSettings = true },
                modifier = Modifier.align(Alignment.BottomCenter)
            )

            ReaderTtsOverlayBar(
                loaded = loaded,
                ttsActiveForBook = ttsActiveForBook,
                ttsAutoFollowEnabled = ttsAutoFollowEnabled,
                showTools = showTools,
                ttsBarExpanded = ttsBarExpanded,
                ttsState = ttsState,
                animationsEnabled = animationsEnabled,
                safeInsets = safeInsets,
                colors = colors,
                btnStyle = btnStyle,
                onReturnToTtsPosition = ::returnToTtsPosition,
                onStartTtsFromCurrentView = ::startTtsFromCurrentView,
                onOpenWeb = onOpenWeb,
                onToggleExpand = { ttsBarExpanded = !ttsBarExpanded },
                onOpenOptions = { showTtsOptionsSheet = true },
                modifier = Modifier.align(Alignment.BottomCenter)
            )

            if (showSettings) {
                ReaderSettingsBottomSheet(
                    settings = settings,
                    readerMode = readerMode,
                    palette = palette,
                    colors = colors,
                    btnStyle = btnStyle,
                    onSelectMode = { next ->
                        if (next != readerMode) {
                            scope.launch {
                                pendingSave?.cancelAndJoin()
                                runCatching { saveSnapshotNow() }
                                onModeChange(next)
                                if (next) scrollSyncNonce++
                            }
                        }
                    },
                    onOpenAppearanceStudio = {
                        showSettings = false
                        showAppearanceSheet = true
                    },
                    onDismiss = { showSettings = false }
                )
            }

            if (showAppearanceSheet) {
                ReaderAppearanceBottomSheet(
                    settings = settings,
                    palette = palette,
                    colors = colors,
                    onDismiss = { showAppearanceSheet = false }
                )
            }

            if (showSearchSheet) {
                ReaderSearchBottomSheet(
                    book = loaded,
                    colors = colors,
                    isDark = palette.isDark,
                    btnStyle = btnStyle,
                    onDismiss = { showSearchSheet = false },
                    onJumpToHit = { targetCh, targetBlk ->
                        showSearchSheet = false
                        scope.launch {
                            goTo(targetCh, toEnd = false, targetBlock = targetBlk)
                            pulsedLocation = targetCh to targetBlk
                        }
                    }
                )
            }

            selectedBlockTarget?.let { target ->
                val existingHl = highlightMap[target.chapterIndex to target.localBlockIndex]
                val bookmarked = annotations.hasBookmark(target.chapterIndex, target.localBlockIndex)
                ParagraphAnnotationBottomSheet(
                    target = target,
                    existingHighlight = existingHl,
                    isBookmarked = bookmarked,
                    colors = colors,
                    isDark = palette.isDark,
                    btnStyle = btnStyle,
                    onDismiss = { selectedBlockTarget = null },
                    onSaveHighlight = { color, note ->
                        scope.launch {
                            annotations = annotationRepo.upsertHighlight(
                                bookId = loaded.id,
                                chapterIndex = target.chapterIndex,
                                localBlockIndex = target.localBlockIndex,
                                chapterTitle = target.chapterTitle,
                                excerpt = stripMarkdownForSpeech(target.text),
                                color = color,
                                note = note
                            )
                            selectedBlockTarget = null
                            showToast(if (note.isNotBlank()) "已保存划线与批注" else "已划线标记")
                        }
                    },
                    onClearHighlight = {
                        scope.launch {
                            annotations = annotationRepo.removeHighlight(loaded.id, target.chapterIndex, target.localBlockIndex)
                            selectedBlockTarget = null
                            showToast("已清除划线")
                        }
                    },
                    onToggleBookmark = {
                        scope.launch {
                            val (updated, added) = annotationRepo.toggleBookmark(
                                bookId = loaded.id,
                                chapterIndex = target.chapterIndex,
                                localBlockIndex = target.localBlockIndex,
                                chapterTitle = target.chapterTitle,
                                excerpt = stripMarkdownForSpeech(target.text)
                            )
                            annotations = updated
                            showToast(if (added) "已添加书签" else "已取消书签")
                        }
                    },
                    onCopyText = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("段落内容", stripMarkdownForSpeech(target.text)))
                        selectedBlockTarget = null
                        showToast("已复制段落")
                    },
                    onStartTtsFromHere = {
                        val ch = target.chapterIndex
                        val blk = target.localBlockIndex
                        selectedBlockTarget = null
                        requestAndStartTts(explicitTarget = Triple(ch, blk, 0))
                    }
                )
            }

            if (showTtsOptionsSheet) {
                TtsOptionsBottomSheet(
                    state = ttsState,
                    colors = colors,
                    isDark = palette.isDark,
                    btnStyle = btnStyle,
                    onDismiss = { showTtsOptionsSheet = false },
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
        }
        }

        if (showChapterOrderEditor) {
            ChapterOrderEditorDialog(
                bookTitle = loaded.title,
                chapters = loaded.chapters,
                currentChapterIndex = chapterIndex,
                colors = colors,
                isDark = palette.isDark,
                btnStyle = btnStyle,
                onDismiss = { showChapterOrderEditor = false },
                onSave = { edits ->
                    runCatching {
                        // 先落盘当前页阅读进度再执行目录重映射，确保重排后原地停留在原章节新索引
                        pendingSave?.cancel()
                        val (snapCh, snapBlk, offsets) = captureCurrentProgressTriple()
                        val snapBlocks = sliceChapterBlocks(loaded.chapters, loaded.blocks, snapCh)
                        val curPercent = readerWeightedProgressPercent(loaded.chapters, snapCh, snapBlocks, snapBlk, loaded.online != null)
                        val curAnchor = snapBlocks.getOrNull(snapBlk)?.let { blk ->
                            blockCache.getIfPresent(blk) ?: readerBlockTextOrEmpty(loaded.source(blk.chapter), blk)
                        }?.trim()?.take(120).orEmpty()
                        repo.saveProgress(
                            bookId = loaded.id,
                            chapterIndex = snapCh,
                            percent = curPercent,
                            anchor = curAnchor,
                            scroll = snapBlk,
                            offset = offsets.first,
                            charOffset = offsets.second
                        )
                        ReaderTtsManager.stopIfActiveForBook(loaded.id)
                        val res = repo.applyChapterEdits(loaded.id, edits)
                        val updatedAnn = annotationRepo.remapChapters(
                            bookId = loaded.id,
                            oldToNewMap = res.oldToNewChapterMap,
                            newTitlesByNewIndex = res.newTitlesByNewIndex
                        )
                        ReaderTtsManager.stopAndRemapChaptersIfNeeded(loaded.id, res.oldToNewChapterMap, context)
                        blockCache.clear()
                        bookContentRevision++
                        loadState = Pair(false, res.book)
                        annotations = updatedAnn
                        chapterIndex = res.book.chapterIndex.coerceIn(0, res.book.chapters.lastIndex)
                        currentBlock = res.book.scroll
                        currentOffset = res.book.offset
                        pendingTtsCharOffset = res.book.charOffset
                        latestPercent = res.book.percent.coerceIn(0f, 1f)
                        scrollSyncNonce++
                        pagerJumpNonce++
                        onBookModified()
                        showToast("目录已保存（共 ${res.book.chapters.size} 章）")
                    }
                },
                onResetDefault = {
                    runCatching {
                        pendingSave?.cancel()
                        val (snapCh, snapBlk, offsets) = captureCurrentProgressTriple()
                        val snapBlocks = sliceChapterBlocks(loaded.chapters, loaded.blocks, snapCh)
                        val curPercent = readerWeightedProgressPercent(loaded.chapters, snapCh, snapBlocks, snapBlk, loaded.online != null)
                        val curAnchor = snapBlocks.getOrNull(snapBlk)?.let { blk ->
                            blockCache.getIfPresent(blk) ?: readerBlockTextOrEmpty(loaded.source(blk.chapter), blk)
                        }?.trim()?.take(120).orEmpty()
                        repo.saveProgress(
                            bookId = loaded.id,
                            chapterIndex = snapCh,
                            percent = curPercent,
                            anchor = curAnchor,
                            scroll = snapBlk,
                            offset = offsets.first,
                            charOffset = offsets.second
                        )
                        ReaderTtsManager.stopIfActiveForBook(loaded.id)
                        val res = repo.resetChaptersToDefault(loaded.id)
                        val updatedAnn = annotationRepo.remapChapters(
                            bookId = loaded.id,
                            oldToNewMap = res.oldToNewChapterMap,
                            newTitlesByNewIndex = res.newTitlesByNewIndex
                        )
                        ReaderTtsManager.stopAndRemapChaptersIfNeeded(loaded.id, res.oldToNewChapterMap, context)
                        blockCache.clear()
                        bookContentRevision++
                        loadState = Pair(false, res.book)
                        annotations = updatedAnn
                        chapterIndex = res.book.chapterIndex.coerceIn(0, res.book.chapters.lastIndex)
                        currentBlock = res.book.scroll
                        currentOffset = res.book.offset
                        pendingTtsCharOffset = res.book.charOffset
                        latestPercent = res.book.percent.coerceIn(0f, 1f)
                        scrollSyncNonce++
                        pagerJumpNonce++
                        onBookModified()
                        showToast("已恢复默认目录顺序（共 ${res.book.chapters.size} 章）")
                    }
                }
            )
        }

        fullImageIndex?.let { imgIdx ->
            val illus = illustrationsState.orEmpty()
            if (illus.isNotEmpty()) {
                GalleryImageLightbox(
                    book = loaded,
                    illustrations = illus,
                    initialIndex = imgIdx.coerceIn(0, illus.lastIndex),
                    onDismiss = { fullImageIndex = null },
                    onJumpToChapter = { targetChapter, targetLocalBlock ->
                        scope.launch { goTo(targetChapter, toEnd = false, targetBlock = targetLocalBlock) }
                    }
                )
            }
        }
    }
}
