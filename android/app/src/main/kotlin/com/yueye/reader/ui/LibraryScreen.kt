package com.yueye.reader.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import coil.compose.rememberAsyncImagePainter
import coil.request.ImageRequest
import com.yueye.reader.ExternalImportMode
import com.yueye.reader.ExternalImportRequest
import com.yueye.reader.core.MatchConfidence
import com.yueye.reader.core.SeriesBookCandidate
import com.yueye.reader.core.SeriesTitleParser
import com.yueye.reader.data.AnnotationRepository
import com.yueye.reader.data.Book
import com.yueye.reader.data.BookReadingDuration
import com.yueye.reader.data.BookRepository
import com.yueye.reader.data.BookShelf
import com.yueye.reader.data.BookStatusFilter
import com.yueye.reader.data.ImportProgress
import com.yueye.reader.data.ImportRepository
import com.yueye.reader.data.ImportStage
import com.yueye.reader.data.ReadingStatsRepository
import com.yueye.reader.data.ReadingStatsSummary
import com.yueye.reader.data.SegmentMeta
import com.yueye.reader.data.ShelfRepository
import com.yueye.reader.data.StagedSegment
import com.yueye.reader.data.WebSiteBookmark
import com.yueye.reader.data.WebSiteRepository
import com.yueye.reader.data.extractDisplayHost
import com.yueye.reader.data.formatBookDurationSummary
import com.yueye.reader.data.formatReadingDuration
import com.yueye.reader.data.normalizeBookmarkUrl
import com.yueye.reader.data.sortAndFilterShelfBooks
import com.yueye.reader.sync.SyncCoordinator
import com.yueye.reader.tts.ReaderTtsManager
import com.yueye.reader.tts.TtsPlaybackState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class AutoMergedBanner(
    val targetBookId: String,
    val segmentId: String,
    val bookTitle: String,
    val detail: String
)

private data class PendingAmbiguousItem(
    val staged: StagedSegment,
    val candidates: List<SeriesBookCandidate>
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun LibraryScreen(
    books: List<Book>,
    repo: BookRepository,
    settings: ReaderSettings,
    sync: SyncCoordinator,
    onOpen: (String, String) -> Unit,
    onChanged: () -> Unit,
    importer: ImportRepository,
    playColdEntrance: Boolean = false,
    coldEntranceRevealed: Boolean = true,
    externalImportRequest: ExternalImportRequest? = null,
    onConsumeExternalImport: (Long) -> Unit = {}
) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var visitedTabs by remember { mutableStateOf(setOf(tab)) }
    var expandSyncRequestId by remember { mutableIntStateOf(0) }
    val selectTab: (Int) -> Unit = { next ->
        if (next !in visitedTabs) visitedTabs = visitedTabs + next
        tab = next
    }
    LaunchedEffect(tab) {
        if (tab !in visitedTabs) visitedTabs = visitedTabs + tab
    }
    var showRemoteLibrary by rememberSaveable { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Book?>(null) }
    var importing by remember { mutableStateOf(false) }
    var importProgress by remember { mutableStateOf<ImportProgress?>(null) }
    var activeImportSession by remember { mutableIntStateOf(0) }
    var recentlyImportedBookId by remember { mutableStateOf<String?>(null) }
    var preservePdfLayout by rememberSaveable { mutableStateOf(false) }
    var fileImportJob by remember { mutableStateOf<Job?>(null) }
    var canCancelFile by remember { mutableStateOf(false) }
    var cancellingFile by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(message) {
        if (message != null) {
            kotlinx.coroutines.delay(3500)
            message = null
        }
    }
    LaunchedEffect(sync.session) {
        if (sync.session != null && message == "请先在设置页登录电脑书库") {
            message = null
        }
    }
    var autoMergedBanner by remember { mutableStateOf<AutoMergedBanner?>(null) }
    var pendingAmbiguousQueue by remember { mutableStateOf<List<PendingAmbiguousItem>>(emptyList()) }
    var appendTargetBookId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingDelete by remember { mutableStateOf<Book?>(null) }

    // Book management dialogs
    var managingSegmentsBook by remember { mutableStateOf<Book?>(null) }
    var managedSegments by remember { mutableStateOf<List<SegmentMeta>>(emptyList()) }
    var mergingBook by remember { mutableStateOf<Book?>(null) }
    var renamingBook by remember { mutableStateOf<Book?>(null) }
    var renameInput by remember { mutableStateOf("") }

    // 1.5.0 书架进阶管理状态（书单、状态筛选、自定义封面、批量整理）
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val shelfRepo = remember { ShelfRepository() }
    var shelves by remember { mutableStateOf<List<BookShelf>>(emptyList()) }
    var shelvesVersion by remember { mutableIntStateOf(0) }
    LaunchedEffect(shelvesVersion) {
        shelves = shelfRepo.loadShelves()
    }
    var selectedShelfId by rememberSaveable { mutableStateOf<String?>(null) }
    var statusFilter by remember { mutableStateOf(BookStatusFilter.ALL) }
    var showStatusFilters by rememberSaveable { mutableStateOf(false) }
    var batchMode by remember { mutableStateOf(false) }
    var selectedBatchIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showCreateShelfDialog by remember { mutableStateOf(false) }
    var newShelfInput by remember { mutableStateOf("") }
    var editingShelf by remember { mutableStateOf<BookShelf?>(null) }
    var editShelfInput by remember { mutableStateOf("") }
    var assigningShelvesBook by remember { mutableStateOf<Book?>(null) }
    var showBatchAssignShelfDialog by remember { mutableStateOf(false) }
    var showBatchMergeDialog by remember { mutableStateOf(false) }
    var showBatchDeleteConfirm by remember { mutableStateOf(false) }
    var coverPickerTargetBookId by rememberSaveable { mutableStateOf<String?>(null) }
    var coverOptionsBook by remember { mutableStateOf<Book?>(null) }
    var coverFromImagesBook by remember { mutableStateOf<Book?>(null) }

    // 2.0.0 目录编辑与常用找书网站 / 内置浏览器状态
    val annotationRepo = remember { AnnotationRepository() }
    var editingChaptersBook by remember { mutableStateOf<Book?>(null) }
    val find = rememberFindState(context)
    val webSiteRepo = remember { WebSiteRepository(context) }
    var webSites by remember { mutableStateOf<List<WebSiteBookmark>>(emptyList()) }
    var webSitesVersion by remember { mutableIntStateOf(0) }
    LaunchedEffect(webSitesVersion) {
        runCatching { webSiteRepo.loadAll() }.onSuccess { loaded ->
            webSites = loaded
            find.search?.retain(loaded.filter { it.enabled })
        }.onFailure { message = "收藏不可用，已保留原件" }
    }
    var activeWebBrowserUrl by remember { mutableStateOf<String?>(null) }
    var activeWebBrowserTitle by remember { mutableStateOf("") }
    var showAddWebSiteDialog by remember { mutableStateOf(false) }
    var editingWebSite by remember { mutableStateOf<WebSiteBookmark?>(null) }
    var webNameInput by remember { mutableStateOf("") }
    var webUrlInput by remember { mutableStateOf("") }
    var webNoteInput by remember { mutableStateOf("") }
    var showManageWebSitesDialog by remember { mutableStateOf(false) }
    var showImportWebSitesJsonDialog by remember { mutableStateOf(false) }
    var importWebSitesJsonInput by remember { mutableStateOf("") }

    val webSitesJsonExporter = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    val json = webSiteRepo.exportToJson()
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(json.toByteArray(Charsets.UTF_8))
                        } ?: error("无法写入目标文件")
                    }
                }.onSuccess {
                    message = "已导出常用网站备份 JSON 文件"
                }.onFailure { err ->
                    message = err.message ?: "导出备份文件失败"
                }
            }
        }
    }

    val webSitesJsonImporter = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    val raw = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                            ?: error("无法读取所选 JSON 文件")
                    }
                    webSiteRepo.importFromJson(raw, availableShelves = shelves.map { it.name })
                }.onSuccess { (_, added) ->
                    webSitesVersion++
                    message = if (added > 0) "已恢复并合并 $added 个常用网站" else "所选备份中的网址均已存在"
                }.onFailure { err ->
                    message = err.message ?: "导入 JSON 备份失败"
                }
            }
        }
    }

    val coverImagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val targetId = coverPickerTargetBookId
        coverPickerTargetBookId = null
        if (uri != null && targetId != null) {
            scope.launch {
                runCatching { repo.updateCustomCover(context, targetId, uri) }
                    .onSuccess {
                        onChanged()
                        message = "已更换自定义封面"
                    }
                    .onFailure { err ->
                        message = err.message ?: "更换封面失败"
                    }
            }
        }
    }

    LaunchedEffect(shelves) {
        if (selectedShelfId != null && shelves.none { it.id == selectedShelfId }) {
            selectedShelfId = null
        }
    }
    LaunchedEffect(books) {
        if (selectedBatchIds.isNotEmpty()) {
            val validIds = books.mapTo(HashSet(books.size)) { it.id }
            val pruned = selectedBatchIds.filterTo(HashSet()) { it in validIds }
            if (pruned.size != selectedBatchIds.size) {
                selectedBatchIds = pruned
            }
        }
    }
    LaunchedEffect(selectedShelfId, statusFilter) {
        if (batchMode && selectedBatchIds.isNotEmpty()) {
            selectedBatchIds = emptySet()
        }
    }
    LaunchedEffect(tab) {
        if (tab != 0 && batchMode) {
            batchMode = false
            selectedBatchIds = emptySet()
        }
    }

    val palette = settings.palette(forReader = false)
    val colors = remember(palette) { palette.toReaderColors() }
    val btnStyle = settings.buttonStyle
    val cancelFile: () -> Unit = {
        if (canCancelFile) {
            canCancelFile = false
            cancellingFile = true
            importProgress = importProgress?.copy(
                cancelling = true,
                detail = "正在安全清理临时文件…"
            )
            fileImportJob?.cancel()
        }
    }

    fun handleMultiUriSelection(
        uris: List<android.net.Uri>,
        explicitTargetId: String?,
        autoOpenSingleResult: Boolean = false
    ) {
        if (uris.isEmpty() || importing) return
        val sessionId = activeImportSession + 1
        activeImportSession = sessionId
        importing = true
        canCancelFile = true
        message = null
        autoMergedBanner = null
        val totalFiles = uris.size
        importProgress = ImportProgress(
            fileIndex = 0,
            totalFiles = totalFiles,
            fileName = "准备读取文件…",
            stage = ImportStage.READING,
            stageFraction = 0.02f,
            overallFraction = 0.02f,
            detail = "正在读取原文件…",
            cancelling = false
        )
        val keepLayout = preservePdfLayout
        fileImportJob = scope.launch {
            val ambiguousList = mutableListOf<PendingAmbiguousItem>()
            var lastAuto: AutoMergedBanner? = null
            var lastImportedBookId: String? = null
            var resolvedSingleBookId: String? = null
            var lastCreatedTitle: String? = null
            var createdCount = 0
            var mergedCount = 0
            var duplicateCount = 0
            try {
                // 2.0.0 多选导入自然数字预排序：确保一次选中 小棠3/小棠1/小棠2 时按 1→2→3 顺序建书与归并
                val orderedUrisWithNames = withContext(Dispatchers.IO) {
                    uris.map { uri ->
                        uri to runCatching { importer.queryDisplayName(uri) }.getOrDefault("书籍文件")
                    }.sortedWith { a, b ->
                        SeriesTitleParser.compareNaturalFileNames(a.second, b.second)
                    }
                }
                orderedUrisWithNames.forEachIndexed { fileIdx, (uri, displayName) ->
                    fun updateStage(stage: ImportStage, localFrac: Float, detail: String) {
                        // 防乱序/取消后覆盖/收尾后回写：仅接受当前会话且未取消的单调推进
                        if (activeImportSession != sessionId || !importing || cancellingFile) return
                        val prev = importProgress
                        if (prev != null) {
                            if (fileIdx < prev.fileIndex) return
                            if (fileIdx == prev.fileIndex && stage.ordinal < prev.stage.ordinal) return
                        }
                        val fileFrac = computeImportStageFraction(stage, localFrac)
                        val rawOverall = computeOverallImportFraction(fileIdx, totalFiles, fileFrac)
                        val overall = if (prev != null) maxOf(prev.overallFraction, rawOverall) else rawOverall
                        importProgress = ImportProgress(
                            fileIndex = fileIdx,
                            totalFiles = totalFiles,
                            fileName = displayName,
                            stage = stage,
                            stageFraction = localFrac.coerceIn(0f, 1f),
                            overallFraction = overall,
                            detail = detail,
                            cancelling = false
                        )
                    }
                    updateStage(ImportStage.READING, 0.04f, "正在读取原文件…")
                    val staged = importer.stageUri(
                        uri = uri,
                        preservePageLayout = keepLayout,
                        onProgress = { stage, frac, detail ->
                            scope.launch(Dispatchers.Main.immediate) {
                                updateStage(stage, frac, detail)
                            }
                        }
                    )
                    var keepStagedForDialog = false
                    try {
                        updateStage(ImportStage.SAVING, 0.25f, "正在装订并归类写入书架…")
                        val currentBooks = repo.books()
                        val candidates = currentBooks.filter { it.online == null }.map {
                            SeriesBookCandidate(it.id, it.title, it.seriesKey)
                        }
                        val match = SeriesTitleParser.matchTargetBook(
                            parsed = staged.parsedSeries,
                            candidates = candidates,
                            explicitTargetId = explicitTargetId
                        )
                        when (match.confidence) {
                            MatchConfidence.EXACT -> {
                                val targetId = match.targetBookId!!
                                val res = repo.appendSegment(targetId, staged)
                                resolvedSingleBookId = res.book.id
                                if (res.duplicate) {
                                    duplicateCount++
                                } else {
                                    mergedCount++
                                    lastImportedBookId = res.book.id
                                    val statsText = "新增 ${res.stats.added} 章" +
                                        (if (res.stats.updated > 0) " · 更新 ${res.stats.updated} 章" else "") +
                                        (if (res.stats.skippedBlank > 0) " · 跳过空白 ${res.stats.skippedBlank} 章" else "")
                                    lastAuto = AutoMergedBanner(
                                        targetBookId = res.book.id,
                                        segmentId = staged.segmentId,
                                        bookTitle = res.book.title,
                                        detail = statsText
                                    )
                                }
                                updateStage(ImportStage.SAVING, 1f, "已完成装订入架")
                            }
                            MatchConfidence.NONE -> {
                                val created = repo.createBookFromSegment(staged)
                                createdCount++
                                lastImportedBookId = created.id
                                resolvedSingleBookId = created.id
                                lastCreatedTitle = created.title
                                updateStage(ImportStage.SAVING, 1f, "《${created.title}》已装订落架")
                            }
                            MatchConfidence.AMBIGUOUS -> {
                                keepStagedForDialog = true
                                ambiguousList += PendingAmbiguousItem(staged, match.candidates)
                                updateStage(ImportStage.SAVING, 0.9f, "等待确认归属书籍…")
                            }
                        }
                    } finally {
                        if (!keepStagedForDialog) {
                            staged.cleanup()
                        }
                    }
                }
                withContext(Dispatchers.Main) {
                    canCancelFile = false
                    onChanged()
                    if (ambiguousList.isNotEmpty()) {
                        pendingAmbiguousQueue = pendingAmbiguousQueue + ambiguousList
                    }
                    if (autoOpenSingleResult && ambiguousList.isEmpty() && resolvedSingleBookId != null) {
                        val openId = resolvedSingleBookId!!
                        recentlyImportedBookId = openId
                        onOpen(openId, openId)
                        return@withContext
                    }
                    if (lastImportedBookId != null) {
                        recentlyImportedBookId = lastImportedBookId
                        if (tab != 0 && ambiguousList.isEmpty()) {
                            selectTab(0)
                        }
                    }
                    if (lastAuto != null) {
                        autoMergedBanner = lastAuto
                    } else if (duplicateCount > 0 && createdCount == 0 && mergedCount == 0) {
                        message = "所选文件已导入过，已跳过重复分段"
                    } else if (createdCount > 0 && uris.size > 1) {
                        message = "已导入 $createdCount 本书" + (if (mergedCount > 0) "，合并 $mergedCount 份分段" else "")
                    } else if (createdCount == 1 && !lastCreatedTitle.isNullOrBlank()) {
                        message = "《$lastCreatedTitle》已装订入架"
                    }
                }
            } catch (cancelled: CancellationException) {
                ambiguousList.forEach { it.staged.cleanup() }
                message = "已取消导入，未保存剩余文件"
                throw cancelled
            } catch (err: Exception) {
                ambiguousList.forEach { it.staged.cleanup() }
                message = err.message ?: "导入失败，书籍未保存"
            } finally {
                appendTargetBookId = null
                fileImportJob = null
                canCancelFile = false
                cancellingFile = false
                importProgress = null
                importing = false
            }
        }
    }

    // 1.7.0 系统「用枕书打开 / 分享导入」直达处理
    LaunchedEffect(externalImportRequest?.id, importing) {
        val req = externalImportRequest ?: return@LaunchedEffect
        if (importing) return@LaunchedEffect
        onConsumeExternalImport(req.id)
        val uris = req.uriStrings.mapNotNull { runCatching { android.net.Uri.parse(it) }.getOrNull() }
        if (uris.isNotEmpty()) {
            val autoOpen = req.mode == ExternalImportMode.VIEW_AND_OPEN && uris.size == 1
            if (!autoOpen && tab != 0) {
                selectTab(0)
            }
            handleMultiUriSelection(uris, explicitTargetId = null, autoOpenSingleResult = autoOpen)
        }
    }

    val multiFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val explicit = appendTargetBookId
        if (uris.isNotEmpty()) {
            handleMultiUriSelection(uris, explicit)
        } else {
            appendTargetBookId = null
        }
    }

    if (showRemoteLibrary) {
        RemoteLibraryScreen(
            sync = sync,
            localBooks = books,
            colors = colors,
            preservePdfLayout = preservePdfLayout,
            onBack = { showRemoteLibrary = false },
            onImportedAndOpen = { bookId ->
                showRemoteLibrary = false
                onChanged()
                onOpen(bookId, bookId)
            },
            onLibraryChanged = onChanged
        )
        return
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(palette.background)
            .paperTexture(palette.effectiveTexture, palette.isDark)
    ) {
        // 使用 ignoringVisibility 稳定顶部状态栏安全区，确保从沉浸阅读器合书退回时底层书架 0px 跳动
        val stableStatusTop = WindowInsets.statusBarsIgnoringVisibility.asPaddingValues().calculateTopPadding()
        Box(
            Modifier
                .fillMaxSize()
                .padding(top = stableStatusTop)
        ) {
            KeepAliveTabHost(
                activeTab = tab,
                visitedTabs = visitedTabs,
                modifier = Modifier.fillMaxSize()
            ) { tabIndex ->
                when (tabIndex) {
                    0 -> ShelfTabContent(
                        books = books,
                        shelves = shelves,
                        selectedShelfId = selectedShelfId,
                        statusFilter = statusFilter,
                        showStatusFilters = showStatusFilters,
                        batchMode = batchMode,
                        selectedBatchIds = selectedBatchIds,
                        settings = settings,
                        colors = colors,
                        btnStyle = btnStyle,
                        isShelfActive = tab == 0,
                        playColdEntrance = playColdEntrance,
                        coldEntranceRevealed = coldEntranceRevealed,
                        recentlyImportedBookId = recentlyImportedBookId,
                        onClearRecentlyImported = { recentlyImportedBookId = null },
                        onOpen = onOpen,
                        onSelectBook = { selected = it },
                        onFind = { find.query = it; find.page = "找书"; find.launchSearch = true; selectTab(1) },
                        onFollow = { find.open("追更管理"); selectTab(1) },
                        onGoImport = { selectTab(2) },
                        onSelectShelf = { shelfId ->
                            selectedShelfId = shelfId
                            if (shelfId != null) statusFilter = BookStatusFilter.ALL
                        },
                        onSelectStatusFilter = { filter ->
                            statusFilter = filter
                            if (filter != BookStatusFilter.ALL) selectedShelfId = null
                        },
                        onToggleStatusFiltersBar = {
                            showStatusFilters = !showStatusFilters
                            if (!showStatusFilters) {
                                statusFilter = BookStatusFilter.ALL
                                selectedShelfId = null
                            }
                        },
                        onCreateShelfClick = {
                            newShelfInput = ""
                            showCreateShelfDialog = true
                        },
                        onEditShelf = { shelf ->
                            editingShelf = shelf
                            editShelfInput = shelf.name
                        },
                        onEnterBatchMode = {
                            batchMode = true
                            selectedBatchIds = emptySet()
                        },
                        onExitBatchMode = {
                            batchMode = false
                            selectedBatchIds = emptySet()
                        },
                        onToggleBatchSelect = { bookId ->
                            selectedBatchIds = if (bookId in selectedBatchIds) {
                                selectedBatchIds - bookId
                            } else {
                                selectedBatchIds + bookId
                            }
                        },
                        onSelectAllBatch = { visibleIds ->
                            selectedBatchIds = if (visibleIds.all { it in selectedBatchIds }) {
                                emptySet()
                            } else {
                                visibleIds.toSet()
                            }
                        },
                        onBatchEditCover = {
                            if (selectedBatchIds.size == 1) {
                                val targetId = selectedBatchIds.first()
                                books.firstOrNull { it.id == targetId }?.let { target ->
                                    coverOptionsBook = target
                                }
                            }
                        }
                    )
                    1 -> FindWorkspace(find, tab == 1 && activeWebBrowserUrl == null, books, webSites, shelves,
                        webSiteRepo, { webSitesVersion++ },
                        { editingWebSite = null; webNameInput = ""; webUrlInput = ""; webNoteInput = ""; showAddWebSiteDialog = true },
                        { showManageWebSitesDialog = true }, { showManageWebSitesDialog = true },
                        { activeWebBrowserTitle = ""; activeWebBrowserUrl = it },
                        { id -> onOpen(id, id) })
                    2 -> ImportScreen(
                        colors = colors,
                        buttonStyle = btnStyle,
                        repo = repo,
                        sync = sync,
                        importing = importing,
                        setImporting = { importing = it },
                        preservePdfLayout = preservePdfLayout,
                        onPreservePdfLayoutChange = { preservePdfLayout = it },
                        webSites = webSites.take(3),
                        onOpenWebSite = { site ->
                            activeWebBrowserTitle = site.name
                            activeWebBrowserUrl = site.url
                        },
                        onAddWebSite = {
                            editingWebSite = null
                            webNameInput = ""
                            webUrlInput = ""
                            webNoteInput = ""
                            showAddWebSiteDialog = true
                        },
                        onManageWebSites = { showManageWebSitesDialog = true },
                        onOpenRemoteLibrary = {
                            if (sync.session != null) {
                                showRemoteLibrary = true
                            } else {
                                expandSyncRequestId++
                                selectTab(3)
                                message = "请先在设置页登录电脑书库"
                            }
                        },
                        onFile = {
                            appendTargetBookId = null
                            multiFilePicker.launch(arrayOf("text/*", "application/octet-stream", "*/*"))
                        },
                        onEpub = {
                            appendTargetBookId = null
                            multiFilePicker.launch(arrayOf("application/epub+zip", "application/octet-stream", "*/*"))
                        },
                        onDocx = {
                            appendTargetBookId = null
                            multiFilePicker.launch(
                                arrayOf(
                                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                                    "application/octet-stream"
                                )
                            )
                        },
                        onPdf = {
                            appendTargetBookId = null
                            multiFilePicker.launch(arrayOf("application/pdf"))
                        },
                        onZip = {
                            appendTargetBookId = null
                            multiFilePicker.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
                        },
                        onChanged = onChanged
                    )
                    3 -> SettingsScreen(
                        findState = find, onCache = { find.open("缓存管理"); selectTab(1) },
                        settings = settings,
                        repo = repo,
                        books = books,
                        sync = sync,
                        onChanged = onChanged,
                        expandSyncRequestId = expandSyncRequestId
                    )
                }
            }
        }

        // 高置信自动归入快捷撤销 / 另存新书提示条（1.6.0 升级为 AnimatedVisibility 弹簧滑入与柔和淡出）
        val animationsEnabled = rememberAnimationsEnabled()
        // 仅订阅迷你条所需字段，避免 1.7.1 逐字 onRangeStart 在后台保活书架上触发高频无效重组
        val ttsMiniFlow = remember {
            ReaderTtsManager.state.distinctUntilChanged { old, new ->
                old.active == new.active &&
                    old.isPlaying == new.isPlaying &&
                    old.bookId == new.bookId &&
                    old.bookTitle == new.bookTitle &&
                    old.chapterTitle == new.chapterTitle
            }
        }
        val ttsState by ttsMiniFlow.collectAsState(initial = remember { TtsPlaybackState() })
        val showBatchBar = batchMode && tab == 0
        val showTtsMiniBar = ttsState.active && !ttsState.bookId.isNullOrBlank() && !showBatchBar
        val bannerBottomPad = if (showTtsMiniBar) 144.dp else 84.dp
        var lastAutoBanner by remember { mutableStateOf<AutoMergedBanner?>(null) }
        if (autoMergedBanner != null) lastAutoBanner = autoMergedBanner
        AnimatedVisibility(
            visible = autoMergedBanner != null,
            enter = if (animationsEnabled) {
                slideInVertically(
                    animationSpec = spring(dampingRatio = 0.82f, stiffness = 460f, visibilityThreshold = IntOffset.VisibilityThreshold)
                ) { it / 2 } + fadeIn(tween(MotionTokens.MICRO_MS, easing = MotionTokens.PaperEase))
            } else EnterTransition.None,
            exit = if (animationsEnabled) {
                slideOutVertically(
                    animationSpec = tween(MotionTokens.MICRO_MS, easing = MotionTokens.PaperEase)
                ) { it / 2 } + fadeOut(tween(MotionTokens.MICRO_MS, easing = MotionTokens.PaperEase))
            } else ExitTransition.None,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility)
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = bannerBottomPad)
        ) {
            lastAutoBanner?.let { banner ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = colors.surface,
                    border = BorderStroke(1.dp, colors.accent.copy(alpha = 0.45f)),
                    shadowElevation = 6.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        Text(
                            "已自动归入《${banner.bookTitle}》",
                            color = colors.text,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp
                        )
                        Text(
                            banner.detail,
                            color = colors.secondary,
                            fontSize = 12.sp
                        )
                        Row(
                            Modifier.fillMaxWidth().padding(top = 6.dp),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(onClick = {
                                scope.launch {
                                    runCatching { repo.removeSegment(banner.targetBookId, banner.segmentId) }
                                    autoMergedBanner = null
                                    onChanged()
                                    message = "已撤销本次分段归入"
                                }
                            }) {
                                Text("撤销", color = colors.accent)
                            }
                            TextButton(onClick = {
                                scope.launch {
                                    runCatching { repo.detachSegmentToNewBook(banner.targetBookId, banner.segmentId) }
                                        .onSuccess { (_, detached) ->
                                            autoMergedBanner = null
                                            onChanged()
                                            recentlyImportedBookId = detached.id
                                            message = "已另存为新书《${detached.title}》"
                                        }
                                        .onFailure { err ->
                                            autoMergedBanner = null
                                            message = err.message ?: "另存新书失败"
                                        }
                                }
                            }) {
                                Text("另存新书", color = colors.accent, fontWeight = FontWeight.SemiBold)
                            }
                            TextButton(onClick = { autoMergedBanner = null }) {
                                Text("关闭", color = colors.secondary)
                            }
                        }
                    }
                }
            }
        }

        var lastMessage by remember { mutableStateOf<String?>(null) }
        if (message != null) lastMessage = message
        AnimatedVisibility(
            visible = autoMergedBanner == null && message != null,
            enter = if (animationsEnabled) {
                slideInVertically(
                    animationSpec = spring(dampingRatio = 0.82f, stiffness = 460f, visibilityThreshold = IntOffset.VisibilityThreshold)
                ) { it / 2 } + fadeIn(tween(MotionTokens.MICRO_MS, easing = MotionTokens.PaperEase))
            } else EnterTransition.None,
            exit = if (animationsEnabled) {
                slideOutVertically(
                    animationSpec = tween(MotionTokens.MICRO_MS, easing = MotionTokens.PaperEase)
                ) { it / 2 } + fadeOut(tween(MotionTokens.MICRO_MS, easing = MotionTokens.PaperEase))
            } else ExitTransition.None,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility)
                .padding(start = 16.dp, end = 16.dp, bottom = bannerBottomPad)
        ) {
            lastMessage?.let { text ->
                Snackbar(
                    action = {
                        TextButton(onClick = { message = null }) {
                            Text(
                                "知道了",
                                color = MaterialTheme.colorScheme.inverseOnSurface,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                ) { Text(text) }
            }
        }

        // 1.7.0 书架/导入/设置全局听书迷你胶囊条（浮现于底部导航胶囊上方，点击直达听书阅读器）
        AnimatedVisibility(
            visible = showTtsMiniBar,
            enter = if (animationsEnabled) {
                slideInVertically(tween(MotionTokens.STANDARD_MS, easing = MotionTokens.PaperEase)) { it / 2 } +
                    fadeIn(tween(MotionTokens.MICRO_MS + 40, easing = MotionTokens.PaperEase))
            } else EnterTransition.None,
            exit = if (animationsEnabled) {
                slideOutVertically(tween(MotionTokens.MICRO_MS + 40, easing = MotionTokens.PaperEase)) { it / 2 } +
                    fadeOut(tween(MotionTokens.MICRO_MS, easing = MotionTokens.PaperEase))
            } else ExitTransition.None,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility)
                .padding(start = 16.dp, end = 16.dp, bottom = 74.dp)
        ) {
            TtsMiniPlayerBar(
                state = ttsState,
                colors = colors,
                onOpenBook = { activeId -> onOpen(activeId, activeId) },
                onTogglePlayPause = { ReaderTtsManager.togglePlayPause() },
                onStop = { ReaderTtsManager.stop() }
            )
        }

        // 1.3.0 / 1.5.0 底部居中悬浮胶囊（批量多选时平滑切换为紧凑批量操作条，退出无缝还原三纯图标短药丸）
        AnimatedContent(
            targetState = showBatchBar,
            transitionSpec = {
                if (animationsEnabled) {
                    fadeIn(tween(MotionTokens.MICRO_MS, easing = MotionTokens.PaperEase)) togetherWith
                        fadeOut(tween(MotionTokens.MICRO_MS, easing = MotionTokens.PaperEase))
                } else {
                    EnterTransition.None togetherWith ExitTransition.None
                }
            },
            label = "bottomCapsuleMorph",
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility)
                .padding(horizontal = 24.dp, vertical = 12.dp)
        ) { inBatch ->
            if (inBatch) {
                BatchFloatingActionBar(
                    selectedCount = selectedBatchIds.size,
                    palette = palette,
                    onMoveToShelf = {
                        if (selectedBatchIds.isNotEmpty()) {
                            showBatchAssignShelfDialog = true
                        }
                    },
                    onMerge = {
                        if (books.any { it.id in selectedBatchIds && it.online != null }) message = "请从合并选择中移除在线书和关联书" else
                        if (selectedBatchIds.size >= 2) {
                            showBatchMergeDialog = true
                        }
                    },
                    onDelete = {
                        if (selectedBatchIds.isNotEmpty()) {
                            showBatchDeleteConfirm = true
                        }
                    }
                )
            } else {
                FloatingCapsuleNavBar(
                    selectedIndex = tab,
                    onSelect = selectTab,
                    palette = palette
                )
            }
        }
        // BookTransitionHost 只放置书架根节点。网页必须在该根内，位于导航栏之上。
        activeWebBrowserUrl?.let { targetUrl ->
            WebSiteBrowserScreen(
                initialUrl = targetUrl,
                sharedSettings = settings,
                initialTitle = activeWebBrowserTitle,
                colors = colors,
                favoriteHosts = webSites.map { com.yueye.reader.data.extractDisplayHost(it.url) }.toSet(),
                onRecognize = { url, full ->
                    activeWebBrowserUrl = null
                    selectTab(1)
                    if (full) {
                        find.group = listOf(com.yueye.reader.online.SiteBook("", "", url))
                        find.source = 0
                        find.page = "书籍详情"
                    } else {
                        find.article = url
                        find.page = "单篇预览"
                    }
                },
                onBack = { activeWebBrowserUrl = null },
                onBookmarkCurrentPage = { pageTitle, pageUrl, onResult ->
                    scope.launch {
                        runCatching { webSiteRepo.add(pageTitle, pageUrl) }
                            .onSuccess {
                                webSitesVersion++
                                onResult("已收藏到常用找书网站")
                            }
                            .onFailure { err ->
                                onResult(err.message ?: "收藏失败")
                            }
                    }
                }
            )
        }
    }

    if (importing) {
        val activeProgress = importProgress ?: ImportProgress(
            fileIndex = 0,
            totalFiles = 1,
            fileName = "正在整理书库资源…",
            stage = ImportStage.PARSING,
            stageFraction = 0.5f,
            overallFraction = 0.45f,
            detail = if (cancellingFile) "正在安全清理临时文件…" else "正在流式解析并装订保存到本机…",
            cancelling = cancellingFile
        )
        BindingImportProgressDialog(
            progress = activeProgress,
            colors = colors,
            canCancel = canCancelFile,
            onCancel = cancelFile
        )
    }

    // 模糊/纯章节名选书弹窗
    pendingAmbiguousQueue.firstOrNull()?.let { item ->
        val popItem: () -> Unit = {
            pendingAmbiguousQueue = pendingAmbiguousQueue.drop(1)
        }
        val dialogCandidates = item.candidates.ifEmpty {
            books.filter { it.online == null }.map { SeriesBookCandidate(it.id, it.title, it.seriesKey) }
        }
        AlertDialog(
            onDismissRequest = {
                item.staged.cleanup()
                popItem()
            },
            containerColor = colors.surface,
            title = { Text("选择归属书籍", color = colors.text) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "文件「${item.staged.sourceName}」无法自动确定归属书籍，请选择要并入的书籍或新建：",
                        fontSize = 13.sp,
                        color = colors.secondary
                    )
                    LazyColumn(modifier = Modifier.heightIn(max = 240.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(dialogCandidates, key = { it.id }) { cand ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = colors.surface,
                                modifier = Modifier.fillMaxWidth().clickable {
                                    scope.launch {
                                        runCatching {
                                            val res = repo.appendSegment(cand.id, item.staged)
                                            if (!res.duplicate) {
                                                recentlyImportedBookId = res.book.id
                                                if (tab == 2) selectTab(0)
                                                message = "已归入《${res.book.title}》（新增 ${res.stats.added} 章）"
                                            } else {
                                                message = "《${cand.title}》已包含该分段"
                                            }
                                        }.onFailure { err ->
                                            message = err.message ?: "归入失败"
                                        }
                                        item.staged.cleanup()
                                        popItem()
                                        onChanged()
                                    }
                                }
                            ) {
                                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    AppIcon(AppIconToken.LIBRARY, null, size = 18.dp, tint = colors.accent)
                                    Spacer(Modifier.width(10.dp))
                                    Text(cand.title, fontWeight = FontWeight.Medium, color = colors.text)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        runCatching {
                            val created = repo.createBookFromSegment(item.staged)
                            recentlyImportedBookId = created.id
                            if (tab == 2) selectTab(0)
                            message = "已新建书籍《${created.title}》"
                        }.onFailure { err ->
                            message = err.message ?: "新建书籍失败"
                        }
                        item.staged.cleanup()
                        popItem()
                        onChanged()
                    }
                }) {
                    Text("新建为独立书籍")
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    item.staged.cleanup()
                    popItem()
                }) {
                    Text("取消")
                }
            }
        )
    }

    selected?.let { book ->
        ModalBottomSheet(onDismissRequest = { selected = null }, containerColor = colors.background) {
            val sheetView = LocalView.current
            LaunchedEffect(palette.isDark, sheetView) {
                (sheetView.parent as? DialogWindowProvider)?.window?.let { dialogWindow ->
                    val ctrl = WindowCompat.getInsetsController(dialogWindow, sheetView)
                    ctrl.isAppearanceLightStatusBars = !palette.isDark
                    ctrl.isAppearanceLightNavigationBars = !palette.isDark
                }
            }
            Column(
                Modifier
                    .padding(horizontal = 24.dp, vertical = 12.dp)
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .width(56.dp)
                            .height(84.dp)
                            .clickable {
                                val target = book
                                selected = null
                                coverOptionsBook = target
                            }
                    ) {
                        BookCover(
                            book = book,
                            colors = colors,
                            modifier = Modifier.fillMaxSize()
                        )
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(3.dp)
                                .size(20.dp)
                                .clip(CircleShape)
                                .background(colors.accent)
                                .border(1.dp, colors.background, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            AppIcon(
                                token = AppIconToken.EDIT,
                                contentDescription = "更换封面",
                                size = 11.dp,
                                tint = colors.onAccent,
                                forceNeutral = true
                            )
                        }
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            book.title,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.text,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (book.author.isNotBlank()) {
                            Text(
                                book.author,
                                fontSize = 13.sp,
                                color = colors.secondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        val segCount = book.segments.size.coerceAtLeast(1)
                        val statusLabel = buildString {
                            append("${book.format} · ${book.chapters.size} 章 · $segCount 份分段 · ${book.bytes / 1024} KB")
                            if (book.finished) append(" · 已读完")
                        }
                        Text(
                            statusLabel,
                            fontSize = 12.sp,
                            color = colors.secondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                val segCount = book.segments.size.coerceAtLeast(1)
                val sheetStatsVersion by ReadingStatsRepository.default.version.collectAsState()
                var bookDuration by remember(book.id) { mutableStateOf(BookReadingDuration()) }
                LaunchedEffect(book.id, sheetStatsVersion) {
                    bookDuration = ReadingStatsRepository.default.bookDuration(book.id)
                }
                val durationSummary = formatBookDurationSummary(bookDuration)
                if (durationSummary.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = colors.surface,
                        border = BorderStroke(1.dp, colors.line),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            AppIcon(
                                token = AppIconToken.TIMER,
                                contentDescription = null,
                                size = 14.dp,
                                tint = colors.accent
                            )
                            Text(
                                text = durationSummary,
                                fontSize = 12.sp,
                                color = colors.secondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                // 1.5.0 紧凑快捷操作行：置顶 / 加入书单 / 更换封面 / 标记读完
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val isPinned = book.pinnedAt > 0L
                    BookQuickActionTile(
                        icon = AppIconToken.PIN,
                        label = if (isPinned) "取消置顶" else "置顶",
                        active = isPinned,
                        colors = colors,
                        btnStyle = btnStyle,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            val target = book
                            selected = null
                            scope.launch {
                                runCatching { repo.setPinned(target.id, !isPinned) }
                                    .onSuccess {
                                        onChanged()
                                        message = if (!isPinned) "已置顶《${target.title}》" else "已取消置顶"
                                    }
                            }
                        }
                    )
                    BookQuickActionTile(
                        icon = AppIconToken.FOLDER_PLUS,
                        label = "加入书单",
                        active = book.shelfIds.isNotEmpty(),
                        colors = colors,
                        btnStyle = btnStyle,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            assigningShelvesBook = book
                            selected = null
                        }
                    )
                    BookQuickActionTile(
                        icon = AppIconToken.IMAGE,
                        label = "换封面",
                        active = book.customCover != null,
                        colors = colors,
                        btnStyle = btnStyle,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            val target = book
                            selected = null
                            coverOptionsBook = target
                        }
                    )
                    BookQuickActionTile(
                        icon = AppIconToken.DONE_ALL,
                        label = if (book.finished) "取消读完" else "标为读完",
                        active = book.finished,
                        colors = colors,
                        btnStyle = btnStyle,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            val target = book
                            selected = null
                            scope.launch {
                                runCatching { repo.setFinished(target.id, !target.finished) }
                                    .onSuccess {
                                        onChanged()
                                        message = if (!target.finished) "已标记为读完" else "已取消读完标记"
                                    }
                            }
                        }
                    )
                }
                if (book.format == "PDF" && book.pdfPipelineVersion < 2) {
                    Surface(shape = RoundedCornerShape(10.dp), color = colors.surface, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "此 PDF 由旧版本导入，重新导入可启用新版图文排版",
                            fontSize = 12.sp,
                            color = colors.accent,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                        )
                    }
                }
                if (book.missingImages.isNotEmpty()) {
                    Text("缺少 ${book.missingImages.size} 张本地图片", color = MaterialTheme.colorScheme.error)
                }
                Button(onClick = { selected = null; onOpen(book.id, book.id) }, shape = buttonShape(btnStyle), modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) { Text("继续阅读") }
                if (book.online != null) {
                    Button(onClick = { selected = null; find.open("追更管理", book.id); selectTab(1) },
                        modifier = Modifier.fillMaxWidth()) { Text("管理追更与离线章节") }
                } else {
                if (book.webOrigin.isNotEmpty()) TextButton(onClick = {
                    selected = null; activeWebBrowserTitle = book.title; activeWebBrowserUrl = book.webOrigin
                }) { Text("打开来源网页") }
                OutlinedButton(
                    onClick = {
                        appendTargetBookId = book.id
                        selected = null
                        multiFilePicker.launch(arrayOf("*/*"))
                    },
                    shape = buttonShape(btnStyle),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("追加章节（TXT / MD / EPUB / DOCX / PDF / ZIP）") }
                OutlinedButton(
                    onClick = {
                        editingChaptersBook = book
                        selected = null
                    },
                    shape = buttonShape(btnStyle),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("章节排序与整理（共 ${book.chapters.size} 章）") }
                OutlinedButton(
                    onClick = {
                        val target = book
                        selected = null
                        scope.launch {
                            managedSegments = repo.loadSegments(target.id)
                            managingSegmentsBook = target
                        }
                    },
                    shape = buttonShape(btnStyle),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("已导入分段管理 ($segCount)") }
                if (books.size >= 2) {
                    OutlinedButton(
                        onClick = {
                            mergingBook = book
                            selected = null
                        },
                        shape = buttonShape(btnStyle),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("合并到其他书") }
                }
                OutlinedButton(
                    onClick = {
                        renamingBook = book
                        renameInput = book.title
                        selected = null
                    },
                    shape = buttonShape(btnStyle),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("重命名书籍") }
                }
                OutlinedButton(onClick = { pendingDelete = book; selected = null }, shape = buttonShape(btnStyle), modifier = Modifier.fillMaxWidth()) {
                    Text("删除书籍", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }

    managingSegmentsBook?.let { book ->
        AlertDialog(
            onDismissRequest = { managingSegmentsBook = null },
            containerColor = colors.surface,
            title = { Text("分段管理 · 《${book.title}》", color = colors.text) },
            text = {
                if (managedSegments.isEmpty()) {
                    Text("暂无分段记录")
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 300.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(managedSegments, key = { it.id }) { seg ->
                            Surface(shape = RoundedCornerShape(10.dp), color = colors.surface, modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(seg.sourceName, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = colors.text)
                                    Text(
                                        "${seg.format} · ${seg.chapterCount} 章（${seg.firstChapterTitle} … ${seg.lastChapterTitle}）",
                                        fontSize = 11.sp,
                                        color = colors.secondary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (managedSegments.size > 1) {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                            TextButton(onClick = {
                                                scope.launch {
                                                    runCatching { repo.detachSegmentToNewBook(book.id, seg.id) }
                                                        .onSuccess { (_, detached) ->
                                                            managedSegments = repo.loadSegments(book.id)
                                                            onChanged()
                                                            message = "已拆出为独立书籍《${detached.title}》"
                                                        }
                                                        .onFailure { err -> message = err.message ?: "拆出失败" }
                                                }
                                            }) { Text("拆为新书") }
                                            TextButton(onClick = {
                                                scope.launch {
                                                    runCatching { repo.removeSegment(book.id, seg.id) }
                                                        .onSuccess { updated ->
                                                            if (updated != null) {
                                                                managedSegments = repo.loadSegments(book.id)
                                                                onChanged()
                                                                message = "已删除分段，剩余 ${updated.chapters.size} 章"
                                                            }
                                                        }
                                                        .onFailure { err -> message = err.message ?: "删除失败" }
                                                }
                                            }) { Text("删除", color = MaterialTheme.colorScheme.error) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { managingSegmentsBook = null }) { Text("完成") }
            },
            dismissButton = {
                TextButton(onClick = {
                    scope.launch {
                        runCatching { repo.reorganizeBook(book.id) }
                            .onSuccess { res ->
                                managedSegments = repo.loadSegments(book.id)
                                onChanged()
                                message = if (res.absorbedChapters > 0) {
                                    "已重整：吸收 ${res.absorbedChapters} 个游离插图章，现共 ${res.afterChapters} 章"
                                } else {
                                    "已完成章节与插图重整（共 ${res.afterChapters} 章）"
                                }
                            }
                            .onFailure { err -> message = err.message ?: "重整失败" }
                    }
                }) { Text("重整章节与插图") }
            }
        )
    }

    mergingBook?.let { srcBook ->
        val others = books.filter { it.online == null && it.id != srcBook.id }
        AlertDialog(
            onDismissRequest = { mergingBook = null },
            containerColor = colors.surface,
            title = { Text("保留源书，将《${srcBook.title}》合并到…", color = colors.text) },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 260.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(others, key = { it.id }) { target ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = colors.surface,
                            modifier = Modifier.fillMaxWidth().clickable {
                                scope.launch {
                                    runCatching {
                                        ReaderTtsManager.stopIfActiveForBook(target.id)
                                        repo.mergeBooks(srcBook.id, target.id)
                                    }
                                        .onSuccess { merged ->
                                            mergingBook = null
                                            onChanged()
                                            message = "已合并到《${merged.title}》（共 ${merged.chapters.size} 章），源书和记录已保留"
                                        }
                                        .onFailure { err ->
                                            mergingBook = null
                                            message = err.message ?: "合并失败"
                                        }
                                }
                            }
                        ) {
                            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                AppIcon(AppIconToken.LIBRARY, null, size = 18.dp, tint = colors.accent)
                                Spacer(Modifier.width(10.dp))
                                Text("${target.title}（${target.chapters.size} 章）", color = colors.text)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { mergingBook = null }) { Text("取消") }
            }
        )
    }

    renamingBook?.let { book ->
        AlertDialog(
            onDismissRequest = { renamingBook = null },
            containerColor = colors.surface,
            title = { Text("重命名书籍", color = colors.text) },
            text = {
                OutlinedTextField(
                    value = renameInput,
                    onValueChange = { renameInput = it },
                    singleLine = true,
                    label = { Text("新书名") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    enabled = renameInput.trim().isNotEmpty(),
                    onClick = {
                        scope.launch {
                            runCatching { repo.renameBook(book.id, renameInput) }
                                .onSuccess { updated ->
                                    renamingBook = null
                                    onChanged()
                                    message = "已重命名为《${updated.title}》"
                                }
                                .onFailure { err -> message = err.message ?: "重命名失败" }
                        }
                    }
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { renamingBook = null }) { Text("取消") }
            }
        )
    }

    pendingDelete?.let { book ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            containerColor = colors.surface,
            title = { Text("删除《${book.title}》？", color = colors.text) },
            text = { Text("将停止下载和听书。本机原文、缓存、图片、书签、划线、笔记与阅读进度将一并删除，此操作不可撤销。", color = colors.secondary) },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        ReaderTtsManager.stopIfActiveForBook(book.id)
                        runCatching { repo.delete(book) }.onSuccess { ReaderTtsManager.stopIfBookDeleted(listOf(book.id), context) }.onFailure { message = "删除已中止，请检查存储及下载状态" }
                        pendingDelete = null
                        onChanged()
                    }
                }) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("取消") } }
        )
    }

    // 1.5.0 新建书单弹窗
    if (showCreateShelfDialog) {
        AlertDialog(
            onDismissRequest = { showCreateShelfDialog = false },
            containerColor = colors.surface,
            title = { Text("新建书单", color = colors.text) },
            text = {
                OutlinedTextField(
                    value = newShelfInput,
                    onValueChange = { newShelfInput = it },
                    singleLine = true,
                    label = { Text("书单名称") },
                    placeholder = { Text("如：精读、文学、轻小说") },
                    shape = inputShape(btnStyle),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    enabled = newShelfInput.trim().isNotEmpty(),
                    onClick = {
                        scope.launch {
                            runCatching { shelfRepo.createShelf(newShelfInput) }
                                .onSuccess { created ->
                                    showCreateShelfDialog = false
                                    shelvesVersion++
                                    message = "已创建书单「${created.name}」"
                                }
                                .onFailure { err -> message = err.message ?: "创建书单失败" }
                        }
                    }
                ) { Text("创建") }
            },
            dismissButton = {
                TextButton(onClick = { showCreateShelfDialog = false }) { Text("取消") }
            }
        )
    }

    // 1.5.0 编辑/删除书单弹窗（删除书单仅解除关联，不删书）
    editingShelf?.let { shelf ->
        AlertDialog(
            onDismissRequest = { editingShelf = null },
            containerColor = colors.surface,
            title = { Text("管理书单", color = colors.text) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = editShelfInput,
                        onValueChange = { editShelfInput = it },
                        singleLine = true,
                        label = { Text("书单名称") },
                        shape = inputShape(btnStyle),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("删除书单仅解除书籍分类关联，不会删除书架中的任何书籍。", fontSize = 12.sp, color = colors.secondary)
                }
            },
            confirmButton = {
                TextButton(
                    enabled = editShelfInput.trim().isNotEmpty(),
                    onClick = {
                        scope.launch {
                            runCatching { shelfRepo.renameShelf(shelf.id, editShelfInput)
                                webSiteRepo.remapShelf(shelf.name, editShelfInput.trim()); webSitesVersion++ }
                                .onSuccess {
                                    editingShelf = null
                                    shelvesVersion++
                                    message = "已重命名书单"
                                }
                                .onFailure { err -> message = err.message ?: "重命名失败" }
                        }
                    }
                ) { Text("保存") }
            },
            dismissButton = {
                Row {
                    TextButton(
                        onClick = {
                            scope.launch {
                                runCatching {
                                    shelfRepo.deleteShelf(shelf.id)
                                    repo.removeShelfFromAllBooks(shelf.id)
                                    webSiteRepo.remapShelf(shelf.name, ""); webSitesVersion++
                                }.onSuccess {
                                    if (selectedShelfId == shelf.id) selectedShelfId = null
                                    editingShelf = null
                                    shelvesVersion++
                                    onChanged()
                                    message = "已删除书单「${shelf.name}」"
                                }.onFailure { err -> message = err.message ?: "删除失败" }
                            }
                        }
                    ) { Text("删除书单", color = MaterialTheme.colorScheme.error) }
                    TextButton(onClick = { editingShelf = null }) { Text("取消") }
                }
            }
        )
    }

    // 1.5.0 单本书籍加入书单弹窗
    assigningShelvesBook?.let { book ->
        var checkedIds by remember(book.id) { mutableStateOf(book.shelfIds.toSet()) }
        AlertDialog(
            onDismissRequest = { assigningShelvesBook = null },
            containerColor = colors.surface,
            title = { Text("加入书单 · 《${book.title}》", color = colors.text) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (shelves.isEmpty()) {
                        Text("尚未创建自定义书单，请先新建一个书单。", fontSize = 13.sp, color = colors.secondary)
                    } else {
                        LazyColumn(modifier = Modifier.heightIn(max = 240.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(shelves, key = { it.id }) { shelf ->
                                val isChecked = shelf.id in checkedIds
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = colors.background,
                                    border = BorderStroke(1.dp, if (isChecked) colors.accent else colors.line),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            checkedIds = if (isChecked) checkedIds - shelf.id else checkedIds + shelf.id
                                        }
                                ) {
                                    Row(
                                        Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(shelf.name, Modifier.weight(1f), color = colors.text, fontWeight = FontWeight.Medium)
                                        if (isChecked) {
                                            AppIcon(AppIconToken.CHECK, null, size = 18.dp, tint = colors.accent)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    TextButton(
                        onClick = {
                            assigningShelvesBook = null
                            newShelfInput = ""
                            showCreateShelfDialog = true
                        }
                    ) {
                        AppIcon(AppIconToken.ADD, null, size = 16.dp, tint = colors.accent)
                        Spacer(Modifier.width(4.dp))
                        Text("新建书单")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        runCatching { repo.updateBookShelves(book.id, checkedIds.toList()) }
                            .onSuccess {
                                assigningShelvesBook = null
                                onChanged()
                                message = "已更新所属书单"
                            }
                            .onFailure { err -> message = err.message ?: "更新失败" }
                    }
                }) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { assigningShelvesBook = null }) { Text("取消") }
            }
        )
    }

    // 2.0.0 封面设置弹窗（支持相册选图、从本书插图选择、恢复默认封面）
    coverOptionsBook?.let { book ->
        val selectableBookImages = remember(book.id, book.images) {
            book.images.filter { rel ->
                rel.isNotBlank() && File(book.dir, rel).isFile
            }.sorted()
        }
        AlertDialog(
            onDismissRequest = { coverOptionsBook = null },
            containerColor = colors.surface,
            title = { Text("封面设置 · 《${book.title}》", color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = colors.background,
                        border = BorderStroke(1.dp, colors.line),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val targetId = book.id
                                coverOptionsBook = null
                                coverPickerTargetBookId = targetId
                                coverImagePicker.launch("image/*")
                            }
                    ) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            AppIcon(AppIconToken.IMAGE, null, size = 18.dp, tint = colors.accent)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text("从相册选择图片", fontWeight = FontWeight.Medium, color = colors.text, fontSize = 14.sp)
                                Text("自动居中裁切为 2:3 精致封面", fontSize = 11.5.sp, color = colors.secondary)
                            }
                        }
                    }
                    if (selectableBookImages.isNotEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = colors.background,
                            border = BorderStroke(1.dp, colors.line),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    coverOptionsBook = null
                                    coverFromImagesBook = book
                                }
                        ) {
                            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                AppIcon(AppIconToken.GRID_VIEW, null, size = 18.dp, tint = colors.accent)
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text("从本书插图选择（${selectableBookImages.size} 张）", fontWeight = FontWeight.Medium, color = colors.text, fontSize = 14.sp)
                                    Text("直接选用书中内嵌图片作为封面", fontSize = 11.5.sp, color = colors.secondary)
                                }
                            }
                        }
                    }
                    if (book.customCover != null) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = colors.background,
                            border = BorderStroke(1.dp, colors.line),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val targetId = book.id
                                    coverOptionsBook = null
                                    scope.launch {
                                        runCatching { repo.clearCustomCover(targetId) }
                                            .onSuccess {
                                                onChanged()
                                                message = "已恢复默认封面"
                                            }
                                            .onFailure { err -> message = err.message ?: "恢复失败" }
                                    }
                                }
                        ) {
                            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                AppIcon(AppIconToken.REFRESH, null, size = 18.dp, tint = MaterialTheme.colorScheme.error, forceNeutral = true)
                                Spacer(Modifier.width(10.dp))
                                Text("恢复默认封面", fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.error, fontSize = 14.sp)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { coverOptionsBook = null }) { Text("关闭") }
            }
        )
    }

    // 2.0.0 从本书插图网格点选封面
    coverFromImagesBook?.let { book ->
        val localImages = remember(book.id, book.images) {
            book.images.filter { rel -> rel.isNotBlank() && File(book.dir, rel).isFile }.sorted()
        }
        AlertDialog(
            onDismissRequest = { coverFromImagesBook = null },
            containerColor = colors.surface,
            title = { Text("选择本书插图作为封面", color = colors.text) },
            text = {
                if (localImages.isEmpty()) {
                    Text("本书暂无可用本地插图", color = colors.secondary, fontSize = 13.sp)
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(localImages, key = { it }) { relPath ->
                            val imgFile = File(book.dir, relPath)
                            Box(
                                modifier = Modifier
                                    .aspectRatio(2f / 3f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(colors.background)
                                    .border(1.dp, colors.line, RoundedCornerShape(8.dp))
                                    .clickable {
                                        val targetBookId = book.id
                                        coverFromImagesBook = null
                                        scope.launch {
                                            runCatching { repo.setCustomCoverFromBookImage(targetBookId, relPath) }
                                                .onSuccess {
                                                    onChanged()
                                                    message = "已将所选插图设为封面"
                                                }
                                                .onFailure { err ->
                                                    message = err.message ?: "设置封面失败"
                                                }
                                        }
                                    }
                            ) {
                                Image(
                                    painter = rememberAsyncImagePainter(
                                        ImageRequest.Builder(context).data(imgFile).size(240, 360).build()
                                    ),
                                    contentDescription = relPath,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { coverFromImagesBook = null }) { Text("取消") }
            }
        )
    }

    // 2.0.0 批量合并选主书弹窗
    if (showBatchMergeDialog) {
        val selectedBooks = remember(books, selectedBatchIds) {
            books.filter { it.id in selectedBatchIds }
        }
        AlertDialog(
            onDismissRequest = { showBatchMergeDialog = false },
            containerColor = colors.surface,
            title = { Text("将已选 ${selectedBooks.size} 本合并到主书", color = colors.text) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "源书和记录将保留。请选择主书（将保留其书名、封面与阅读进度，其余书籍章节将自动按自然数字顺序合并入内）：",
                        fontSize = 12.5.sp,
                        color = colors.secondary
                    )
                    LazyColumn(modifier = Modifier.heightIn(max = 260.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(selectedBooks, key = { it.id }) { mainBook ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = colors.background,
                                border = BorderStroke(1.dp, colors.line),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        val others = selectedBooks.filter { it.id != mainBook.id }
                                        showBatchMergeDialog = false
                                        scope.launch {
                                            runCatching {
                                                ReaderTtsManager.stopIfActiveForBook(mainBook.id)
                                                repo.mergeBooks(others.map { it.id }, mainBook.id)
                                            }.onSuccess { merged ->
                                                batchMode = false
                                                selectedBatchIds = emptySet()
                                                onChanged()
                                                recentlyImportedBookId = merged.id
                                                message = "已合并到《${merged.title}》（共 ${merged.chapters.size} 章），源书和记录已保留"
                                            }.onFailure { err ->
                                                message = err.message ?: "批量合并失败"
                                            }
                                        }
                                    }
                            ) {
                                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    AppIcon(AppIconToken.MERGE, null, size = 18.dp, tint = colors.accent)
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(mainBook.title, color = colors.text, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("${mainBook.format} · ${mainBook.chapters.size} 章", fontSize = 11.5.sp, color = colors.secondary)
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showBatchMergeDialog = false }) { Text("取消") }
            }
        )
    }

    // 2.0.0 书架详情入口：目录章节自定义排序 / 重命名 / 删除废章编辑器
    editingChaptersBook?.let { targetBook ->
        ChapterOrderEditorDialog(
            bookTitle = targetBook.title,
            chapters = targetBook.chapters,
            currentChapterIndex = targetBook.chapterIndex,
            colors = colors,
            isDark = palette.isDark,
            btnStyle = btnStyle,
            onDismiss = { editingChaptersBook = null },
            onSave = { edits ->
                runCatching {
                    ReaderTtsManager.stopIfActiveForBook(targetBook.id)
                    val res = repo.applyChapterEdits(targetBook.id, edits)
                    annotationRepo.remapChapters(
                        bookId = targetBook.id,
                        oldToNewMap = res.oldToNewChapterMap,
                        newTitlesByNewIndex = res.newTitlesByNewIndex
                    )
                    ReaderTtsManager.stopAndRemapChaptersIfNeeded(targetBook.id, res.oldToNewChapterMap, context)
                    onChanged()
                    message = "已更新《${res.book.title}》目录（共 ${res.book.chapters.size} 章）"
                }
            },
            onResetDefault = {
                runCatching {
                    ReaderTtsManager.stopIfActiveForBook(targetBook.id)
                    val res = repo.resetChaptersToDefault(targetBook.id)
                    annotationRepo.remapChapters(
                        bookId = targetBook.id,
                        oldToNewMap = res.oldToNewChapterMap,
                        newTitlesByNewIndex = res.newTitlesByNewIndex
                    )
                    ReaderTtsManager.stopAndRemapChaptersIfNeeded(targetBook.id, res.oldToNewChapterMap, context)
                    onChanged()
                    message = "已恢复《${res.book.title}》默认目录顺序（共 ${res.book.chapters.size} 章）"
                }
            }
        )
    }

    // 2.0.0 添加 / 编辑常用找书网站弹窗
    if (showAddWebSiteDialog) {
        val editing = editingWebSite
        AlertDialog(
            onDismissRequest = { showAddWebSiteDialog = false; editingWebSite = null },
            containerColor = colors.surface,
            title = { Text(if (editing != null) "编辑常用网站" else "添加常用找书网站", color = colors.text) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = webNameInput,
                        onValueChange = { webNameInput = it },
                        singleLine = true,
                        label = { Text("网站名称（可选）") },
                        placeholder = { Text("如：古登堡计划 / 个人书源") },
                        shape = inputShape(btnStyle),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = webUrlInput,
                        onValueChange = { webUrlInput = it },
                        singleLine = true,
                        label = { Text("网址（仅支持 http / https）") },
                        placeholder = { Text("https://example.com") },
                        shape = inputShape(btnStyle),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = webNoteInput,
                        onValueChange = { webNoteInput = it },
                        singleLine = true,
                        label = { Text("备注（可选）") },
                        placeholder = { Text("如：TXT 下载、免登录") },
                        shape = inputShape(btnStyle),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = normalizeBookmarkUrl(webUrlInput) != null,
                    onClick = {
                        scope.launch {
                            runCatching {
                                if (editing != null) {
                                    webSiteRepo.update(editing.id, webNameInput, webUrlInput, webNoteInput)
                                } else {
                                    webSiteRepo.add(webNameInput, webUrlInput, webNoteInput)
                                }
                            }.onSuccess {
                                showAddWebSiteDialog = false
                                editingWebSite = null
                                webSitesVersion++
                                message = if (editing != null) "已保存网站修改" else "已添加到常用找书网站"
                            }.onFailure { err ->
                                message = err.message ?: "保存网站失败"
                            }
                        }
                    }
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { showAddWebSiteDialog = false; editingWebSite = null }) { Text("取消") }
            }
        )
    }

    // 2.0.0 管理常用找书网站弹窗（置顶、上下排序、编辑、删除、JSON 导出与恢复）
    if (showManageWebSitesDialog) {
        AlertDialog(
            onDismissRequest = { showManageWebSitesDialog = false },
            containerColor = colors.surface,
            title = { Text("管理常用找书网站", color = colors.text) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Muted("导出前请检查网址路径和备注。备份移除查询参数，恢复后需重新开启找书。")
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            enabled = webSites.isNotEmpty(),
                            shape = buttonShape(btnStyle),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f),
                            onClick = {
                                scope.launch {
                                    runCatching {
                                        val json = webSiteRepo.exportToJson()
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        cm?.setPrimaryClip(ClipData.newPlainText("常用找书网站备份", json))
                                        json
                                    }.onSuccess {
                                        message = "已复制 ${webSites.size} 个网站备份 JSON 到剪贴板"
                                    }
                                }
                            }
                        ) {
                            AppIcon(AppIconToken.COPY, null, size = 14.dp, tint = colors.accent)
                            Spacer(Modifier.width(4.dp))
                            Text("复制备份", fontSize = 11.5.sp, maxLines = 1, softWrap = false)
                        }
                        OutlinedButton(
                            enabled = webSites.isNotEmpty(),
                            shape = buttonShape(btnStyle),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f),
                            onClick = { webSitesJsonExporter.launch("zhenshu-websites-backup.json") }
                        ) {
                            AppIcon(AppIconToken.DOWNLOAD, null, size = 14.dp, tint = colors.accent)
                            Spacer(Modifier.width(4.dp))
                            Text("导出文件", fontSize = 11.5.sp, maxLines = 1, softWrap = false)
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            shape = buttonShape(btnStyle),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f),
                            onClick = {
                                importWebSitesJsonInput = ""
                                showImportWebSitesJsonDialog = true
                            }
                        ) {
                            Text("粘贴 JSON 恢复", fontSize = 11.5.sp, maxLines = 1, softWrap = false)
                        }
                        OutlinedButton(
                            shape = buttonShape(btnStyle),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f),
                            onClick = {
                                webSitesJsonImporter.launch(arrayOf("application/json", "text/plain", "*/*"))
                            }
                        ) {
                            Text("从文件导入", fontSize = 11.5.sp, maxLines = 1, softWrap = false)
                        }
                    }
                    HorizontalDivider(thickness = 1.dp, color = colors.line)
                    if (webSites.isEmpty()) {
                        Text("暂无收藏网站，可先添加或导入 JSON 备份。", fontSize = 12.5.sp, color = colors.secondary)
                    } else {
                        LazyColumn(
                            modifier = Modifier.heightIn(max = 280.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            itemsIndexed(webSites, key = { _, item -> item.id }) { idx, site ->
                                val isPinned = site.pinnedAt > 0L
                                val canMoveUp = idx > 0 && (webSites[idx - 1].pinnedAt > 0L) == isPinned
                                val canMoveDown = idx < webSites.lastIndex && (webSites[idx + 1].pinnedAt > 0L) == isPinned
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = colors.background,
                                    border = BorderStroke(1.dp, colors.line),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            if (isPinned) {
                                                AppIcon(AppIconToken.PIN, null, size = 13.dp, tint = colors.accent)
                                                Spacer(Modifier.width(4.dp))
                                            }
                                            Text(
                                                site.name,
                                                fontSize = 13.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = colors.text,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                        Text(
                                            extractDisplayHost(site.url) + if (site.note.isNotBlank()) " · ${site.note}" else "",
                                            fontSize = 11.sp,
                                            color = colors.secondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.End,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            IconButton(
                                                onClick = {
                                                    scope.launch {
                                                        webSiteRepo.togglePin(site.id)
                                                        webSitesVersion++
                                                    }
                                                },
                                                modifier = Modifier.size(32.dp)
                                            ) {
                                                AppIcon(
                                                    AppIconToken.PIN,
                                                    if (isPinned) "取消置顶" else "置顶",
                                                    size = 16.dp,
                                                    tint = if (isPinned) colors.accent else colors.secondary
                                                )
                                            }
                                            IconButton(
                                                enabled = canMoveUp,
                                                onClick = {
                                                    scope.launch {
                                                        webSiteRepo.move(site.id, -1)
                                                        webSitesVersion++
                                                    }
                                                },
                                                modifier = Modifier.size(32.dp)
                                            ) {
                                                AppIcon(
                                                    AppIconToken.ARROW_UP,
                                                    "上移",
                                                    size = 16.dp,
                                                    tint = if (canMoveUp) colors.text else colors.secondary.copy(alpha = 0.3f)
                                                )
                                            }
                                            IconButton(
                                                enabled = canMoveDown,
                                                onClick = {
                                                    scope.launch {
                                                        webSiteRepo.move(site.id, 1)
                                                        webSitesVersion++
                                                    }
                                                },
                                                modifier = Modifier.size(32.dp)
                                            ) {
                                                AppIcon(
                                                    AppIconToken.ARROW_DOWN,
                                                    "下移",
                                                    size = 16.dp,
                                                    tint = if (canMoveDown) colors.text else colors.secondary.copy(alpha = 0.3f)
                                                )
                                            }
                                            IconButton(
                                                onClick = {
                                                    editingWebSite = site
                                                    webNameInput = site.name
                                                    webUrlInput = site.url
                                                    webNoteInput = site.note
                                                    showAddWebSiteDialog = true
                                                },
                                                modifier = Modifier.size(32.dp)
                                            ) {
                                                AppIcon(AppIconToken.EDIT, "编辑", size = 16.dp, tint = colors.accent)
                                            }
                                            IconButton(
                                                onClick = {
                                                    scope.launch {
                                                        webSiteRepo.delete(site.id)
                                                        webSitesVersion++
                                                    }
                                                },
                                                modifier = Modifier.size(32.dp)
                                            ) {
                                                AppIcon(AppIconToken.DELETE, "删除", size = 16.dp, tint = MaterialTheme.colorScheme.error, forceNeutral = true)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showManageWebSitesDialog = false }) { Text("完成") }
            },
            dismissButton = {
                TextButton(onClick = {
                    editingWebSite = null
                    webNameInput = ""
                    webUrlInput = ""
                    webNoteInput = ""
                    showAddWebSiteDialog = true
                }) { Text("+ 添加网站") }
            }
        )
    }

    // 2.0.0 粘贴 JSON 导入常用网站弹窗
    if (showImportWebSitesJsonDialog) {
        AlertDialog(
            onDismissRequest = { showImportWebSitesJsonDialog = false },
            containerColor = colors.surface,
            title = { Text("粘贴 JSON 恢复常用网站", color = colors.text) },
            text = {
                OutlinedTextField(
                    value = importWebSitesJsonInput,
                    onValueChange = { importWebSitesJsonInput = it },
                    minLines = 4,
                    maxLines = 8,
                    label = { Text("备份 JSON 内容") },
                    placeholder = { Text("粘贴枕书导出的常用网站 JSON…") },
                    shape = inputShape(btnStyle),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    enabled = importWebSitesJsonInput.trim().isNotEmpty(),
                    onClick = {
                        scope.launch {
                            runCatching { webSiteRepo.importFromJson(importWebSitesJsonInput, availableShelves = shelves.map { it.name }) }
                                .onSuccess { (_, added) ->
                                    showImportWebSitesJsonDialog = false
                                    webSitesVersion++
                                    message = if (added > 0) "已恢复并合并 $added 个常用网站" else "备份中的网址均已存在"
                                }
                                .onFailure { err ->
                                    message = err.message ?: "导入失败"
                                }
                        }
                    }
                ) { Text("导入合并") }
            },
            dismissButton = {
                TextButton(onClick = { showImportWebSitesJsonDialog = false }) { Text("取消") }
            }
        )
    }

    // 1.5.0 批量移入书单弹窗
    if (showBatchAssignShelfDialog) {
        AlertDialog(
            onDismissRequest = { showBatchAssignShelfDialog = false },
            containerColor = colors.surface,
            title = { Text("将已选 ${selectedBatchIds.size} 本移入书单", color = colors.text) },
            text = {
                if (shelves.isEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("暂无自定义书单，请先新建书单。", fontSize = 13.sp, color = colors.secondary)
                        TextButton(onClick = {
                            showBatchAssignShelfDialog = false
                            newShelfInput = ""
                            showCreateShelfDialog = true
                        }) { Text("+ 新建书单") }
                    }
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 240.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(shelves, key = { it.id }) { shelf ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = colors.background,
                                border = BorderStroke(1.dp, colors.line),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        val ids = selectedBatchIds.toList()
                                        scope.launch {
                                            runCatching { repo.batchAssignShelf(ids, shelf.id) }
                                                .onSuccess {
                                                    showBatchAssignShelfDialog = false
                                                    batchMode = false
                                                    selectedBatchIds = emptySet()
                                                    onChanged()
                                                    message = "已将 ${ids.size} 本移入「${shelf.name}」"
                                                }
                                                .onFailure { err -> message = err.message ?: "移入失败" }
                                        }
                                    }
                            ) {
                                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    AppIcon(AppIconToken.FOLDER_PLUS, null, size = 18.dp, tint = colors.accent)
                                    Spacer(Modifier.width(10.dp))
                                    Text(shelf.name, color = colors.text, fontWeight = FontWeight.Medium)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showBatchAssignShelfDialog = false }) { Text("关闭") }
            }
        )
    }

    // 1.5.0 批量删除确认弹窗
    if (showBatchDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showBatchDeleteConfirm = false },
            containerColor = colors.surface,
            title = { Text("删除已选 ${selectedBatchIds.size} 本书籍？", color = colors.text) },
            text = { Text("将停止下载和听书。所选书籍的本机原文、缓存、图片、书签、划线、笔记与阅读进度将一并删除，此操作不可撤销。", color = colors.secondary) },
            confirmButton = {
                TextButton(onClick = {
                    val ids = selectedBatchIds.toList()
                    scope.launch {
                        ids.forEach { ReaderTtsManager.stopIfActiveForBook(it) }
                        val outcome = runCatching { repo.batchDelete(ids) }
                        if (outcome.isSuccess) ReaderTtsManager.stopIfBookDeleted(ids, context)
                        showBatchDeleteConfirm = false
                        batchMode = false
                        selectedBatchIds = emptySet()
                        onChanged()
                        message = if (outcome.isSuccess) "已删除 ${ids.size} 本书籍" else "删除已中止，请核对书架和下载状态"
                    }
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showBatchDeleteConfirm = false }) { Text("取消") }
            }
        )
    }
}

/**
 * 1.3.0 三页懒创建 + 保活容器：
 * 仅在首次访问 Tab 时初始化组合树，之后保活保留各自滚动状态；
 * 非活跃页不执行 measure/place，跳过绘制、不拦截触摸、移出辅助功能与 UIAutomator 树，切 Tab 瞬切无卡顿。
 */
@Composable
private fun KeepAliveTabHost(
    activeTab: Int,
    visitedTabs: Set<Int>,
    modifier: Modifier = Modifier,
    content: @Composable (Int) -> Unit
) {
    val tabsOrder = remember(visitedTabs) { visitedTabs.sorted() }
    Layout(
        modifier = modifier,
        content = {
            for (tabIndex in tabsOrder) {
                key(tabIndex) {
                    Box(Modifier.fillMaxSize()) {
                        content(tabIndex)
                    }
                }
            }
        }
    ) { measurables, constraints ->
        val activeIdxInOrder = tabsOrder.indexOf(activeTab)
        val activePlaceable = if (activeIdxInOrder in measurables.indices) {
            measurables[activeIdxInOrder].measure(constraints)
        } else {
            null
        }
        layout(constraints.maxWidth, constraints.maxHeight) {
            activePlaceable?.placeRelative(0, 0)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShelfTabContent(
    books: List<Book>,
    onFind: (String) -> Unit, onFollow: () -> Unit,
    shelves: List<BookShelf>,
    selectedShelfId: String?,
    statusFilter: BookStatusFilter,
    showStatusFilters: Boolean,
    batchMode: Boolean,
    selectedBatchIds: Set<String>,
    settings: ReaderSettings,
    colors: ReaderColors,
    btnStyle: ButtonStyle,
    isShelfActive: Boolean,
    playColdEntrance: Boolean,
    coldEntranceRevealed: Boolean,
    recentlyImportedBookId: String?,
    onClearRecentlyImported: () -> Unit,
    onOpen: (String, String) -> Unit,
    onSelectBook: (Book) -> Unit,
    onGoImport: () -> Unit,
    onSelectShelf: (String?) -> Unit,
    onSelectStatusFilter: (BookStatusFilter) -> Unit,
    onToggleStatusFiltersBar: () -> Unit,
    onCreateShelfClick: () -> Unit,
    onEditShelf: (BookShelf) -> Unit,
    onEnterBatchMode: () -> Unit,
    onExitBatchMode: () -> Unit,
    onToggleBatchSelect: (String) -> Unit,
    onSelectAllBatch: (List<String>) -> Unit,
    onBatchEditCover: () -> Unit = {}
) {
    var query by remember { mutableStateOf("") }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var recentFirst by remember { mutableStateOf(true) }
    var sortExpanded by remember { mutableStateOf(false) }

    val filtered = remember(books, query, selectedShelfId, statusFilter, recentFirst) {
        sortAndFilterShelfBooks(
            books = books,
            query = query,
            selectedShelfId = selectedShelfId,
            statusFilter = statusFilter,
            recentFirst = recentFirst
        )
    }
    val recent = remember(books) { books.filter { it.lastReadAt > 0 }.maxByOrNull { it.lastReadAt } }
    val showFilterCapsules = books.any { it.online != null } || shelves.isNotEmpty() || showStatusFilters || selectedShelfId != null || statusFilter != BookStatusFilter.ALL
    val gridState = rememberLazyGridState()
    val listState = rememberLazyListState()
    val isListMode = settings.libraryViewMode == "list"
    val animationsEnabled = rememberAnimationsEnabled()
    val navBarBottom = WindowInsets.navigationBarsIgnoringVisibility.asPaddingValues().calculateBottomPadding()
    val hasContinue = recent != null && query.isBlank() && selectedShelfId == null && statusFilter == BookStatusFilter.ALL && !batchMode
    val continueBook = if (hasContinue) recent else null

    // 1.6.3 单时钟冷启交错入场：所有槽位共享单一时钟，仅在 graphicsLayer 绘制阶段读取，
    // 永不通过布尔切换改变组合树结构，彻底消灭冷启 +916ms 的 37.7ms 重建尖峰。
    val entranceTotalMs = MotionTokens.LAUNCH_ENTRANCE_TOTAL_MS.toFloat()
    val entranceElapsedMs = remember {
        Animatable(if (playColdEntrance && animationsEnabled && !coldEntranceRevealed) 0f else entranceTotalMs)
    }
    val entranceElapsedProvider: () -> Float = remember(entranceElapsedMs) { { entranceElapsedMs.value } }
    val initialListMode = remember { isListMode }
    LaunchedEffect(isListMode) {
        if (isListMode != initialListMode && entranceElapsedMs.value < entranceTotalMs) {
            entranceElapsedMs.snapTo(entranceTotalMs)
        }
    }
    LaunchedEffect(coldEntranceRevealed, animationsEnabled) {
        if (!animationsEnabled) {
            if (entranceElapsedMs.value < entranceTotalMs) {
                entranceElapsedMs.snapTo(entranceTotalMs)
            }
            return@LaunchedEffect
        }
        if (coldEntranceRevealed && entranceElapsedMs.value < entranceTotalMs) {
            entranceElapsedMs.animateTo(
                targetValue = entranceTotalMs,
                animationSpec = tween(
                    durationMillis = MotionTokens.LAUNCH_ENTRANCE_TOTAL_MS,
                    easing = LinearEasing
                )
            )
        }
    }

    // 新书入架切回书架时自动平滑聚焦至新书槽位，确保用户清晰看到新书与落架脉冲
    LaunchedEffect(recentlyImportedBookId, isShelfActive, filtered.size, isListMode) {
        val targetId = recentlyImportedBookId ?: return@LaunchedEffect
        if (!isShelfActive) return@LaunchedEffect
        val bookIdx = filtered.indexOfFirst { it.id == targetId }
        if (bookIdx < 0) return@LaunchedEffect
        val headerOffset = 2 + (if (showFilterCapsules) 1 else 0) + (if (continueBook != null) 1 else 0)
        val lazyIdx = headerOffset + bookIdx
        if (isListMode) {
            val visible = listState.layoutInfo.visibleItemsInfo.any { it.index == lazyIdx }
            if (!visible) {
                if (animationsEnabled) listState.animateScrollToItem(lazyIdx) else listState.scrollToItem(lazyIdx)
            }
        } else {
            val visible = gridState.layoutInfo.visibleItemsInfo.any { it.index == lazyIdx }
            if (!visible) {
                if (animationsEnabled) gridState.animateScrollToItem(lazyIdx) else gridState.scrollToItem(lazyIdx)
            }
        }
    }

    val headerBlock: @Composable () -> Unit = {
        ShelfEntranceSlot(
            animateOnColdLaunch = playColdEntrance,
            elapsedMsProvider = entranceElapsedProvider,
            stepIndex = 0
        ) {
            if (batchMode) {
                val visibleIds = filtered.map { it.id }
                val allSelected = visibleIds.isNotEmpty() && visibleIds.all { it in selectedBatchIds }
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "已选 ${selectedBatchIds.size} 本",
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.text,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (selectedBatchIds.size == 1) {
                        TextButton(
                            onClick = onBatchEditCover,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text("换封面", color = colors.accent, maxLines = 1, softWrap = false)
                        }
                    }
                    TextButton(
                        onClick = { onSelectAllBatch(visibleIds) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(if (allSelected) "全不选" else "全选", maxLines = 1, softWrap = false)
                    }
                    TextButton(
                        onClick = onExitBatchMode,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text("完成", fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                    }
                }
            } else {
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        Modifier.weight(1f),
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            "我的书架",
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.text,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Text(
                            "${filtered.size} 本",
                            fontSize = 11.5.sp,
                            color = colors.secondary,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(bottom = 3.dp)
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        if (books.isNotEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = colors.surface,
                                border = BorderStroke(1.dp, colors.line),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable(onClick = onEnterBatchMode)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    AppIcon(
                                        AppIconToken.CHECKLIST,
                                        contentDescription = "批量整理",
                                        size = 13.5.dp,
                                        tint = colors.accent
                                    )
                                    Text(
                                        text = "整理",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = colors.text,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                        IconButton(
                            onClick = {
                                if (searchOpen && query.isNotEmpty()) {
                                    query = ""
                                } else {
                                    searchOpen = !searchOpen
                                }
                            },
                            modifier = Modifier.size(32.dp)
                        ) {
                            AppIcon(
                                AppIconToken.SEARCH,
                                "搜索书籍",
                                size = 19.dp,
                                tint = if (searchOpen || query.isNotEmpty()) colors.accent else colors.text,
                                active = searchOpen || query.isNotEmpty()
                            )
                        }
                        Box {
                            IconButton(
                                onClick = { sortExpanded = !sortExpanded },
                                modifier = Modifier.size(32.dp)
                            ) {
                                AppIcon(
                                    AppIconToken.SORT,
                                    "排序与整理",
                                    size = 19.dp,
                                    tint = if (sortExpanded) colors.accent else colors.text,
                                    active = sortExpanded
                                )
                            }
                            DropdownMenu(
                                expanded = sortExpanded,
                                onDismissRequest = { sortExpanded = false },
                                containerColor = colors.surface
                            ) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            "最近阅读",
                                            fontWeight = if (recentFirst) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (recentFirst) colors.accent else colors.text
                                        )
                                    },
                                    onClick = { recentFirst = true; sortExpanded = false }
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            "按书名",
                                            fontWeight = if (!recentFirst) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (!recentFirst) colors.accent else colors.text
                                        )
                                    },
                                    onClick = { recentFirst = false; sortExpanded = false }
                                )
                                HorizontalDivider(thickness = 1.dp, color = colors.line)
                                DropdownMenuItem(
                                    text = { Text("新建书单", color = colors.text) },
                                    leadingIcon = { AppIcon(AppIconToken.FOLDER_PLUS, null, size = 18.dp, tint = colors.accent) },
                                    onClick = { sortExpanded = false; onCreateShelfClick() }
                                )
                                if (shelves.isEmpty()) {
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                if (showStatusFilters) "隐藏状态筛选" else "按状态筛选",
                                                color = if (showStatusFilters) colors.accent else colors.text
                                            )
                                        },
                                        leadingIcon = {
                                            AppIcon(
                                                if (showStatusFilters) AppIconToken.CHECK else AppIconToken.SORT,
                                                null,
                                                size = 18.dp,
                                                tint = if (showStatusFilters) colors.accent else colors.secondary
                                            )
                                        },
                                        onClick = { sortExpanded = false; onToggleStatusFiltersBar() }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("批量整理", color = colors.text) },
                                    leadingIcon = { AppIcon(AppIconToken.CHECKLIST, null, size = 18.dp, tint = colors.secondary) },
                                    onClick = { sortExpanded = false; onEnterBatchMode() }
                                )
                            }
                        }
                        // 画廊 / 清单双视图切换器
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = colors.surface,
                            border = BorderStroke(1.dp, colors.line)
                        ) {
                            Row(
                                Modifier.padding(2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val gridSelected = !isListMode
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(if (gridSelected) colors.accent else Color.Transparent)
                                        .clickable { settings.updateLibraryViewMode("grid") }
                                        .padding(horizontal = 6.dp, vertical = 5.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    AppIcon(
                                        AppIconToken.GRID_VIEW,
                                        "画廊视图",
                                        size = 15.dp,
                                        tint = if (gridSelected) colors.onAccent else colors.secondary,
                                        active = gridSelected,
                                        onAccentBackground = gridSelected
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(if (isListMode) colors.accent else Color.Transparent)
                                        .clickable { settings.updateLibraryViewMode("list") }
                                        .padding(horizontal = 6.dp, vertical = 5.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    AppIcon(
                                        AppIconToken.LIST_VIEW,
                                        "清单视图",
                                        size = 15.dp,
                                        tint = if (isListMode) colors.onAccent else colors.secondary,
                                        active = isListMode,
                                        onAccentBackground = isListMode
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val capsulesBlock: @Composable (Boolean) -> Unit = { listModeSpacing ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(bottom = if (listModeSpacing) 10.dp else 0.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val isAll = selectedShelfId == null && statusFilter == BookStatusFilter.ALL
            ShelfFilterCapsule(
                label = "全部",
                selected = isAll,
                colors = colors,
                onClick = {
                    onSelectShelf(null)
                    onSelectStatusFilter(BookStatusFilter.ALL)
                }
            )
            if (books.any { it.online != null }) ShelfFilterCapsule("追更", false, colors, onFollow)
            shelves.forEach { shelf ->
                ShelfFilterCapsule(
                    label = shelf.name,
                    selected = selectedShelfId == shelf.id,
                    colors = colors,
                    onClick = { onSelectShelf(if (selectedShelfId == shelf.id) null else shelf.id) },
                    onLongClick = { onEditShelf(shelf) }
                )
            }
            ShelfFilterCapsule(
                label = "未读",
                selected = statusFilter == BookStatusFilter.UNREAD,
                colors = colors,
                onClick = {
                    onSelectStatusFilter(
                        if (statusFilter == BookStatusFilter.UNREAD) BookStatusFilter.ALL else BookStatusFilter.UNREAD
                    )
                }
            )
            ShelfFilterCapsule(
                label = "已读完",
                selected = statusFilter == BookStatusFilter.FINISHED,
                colors = colors,
                onClick = {
                    onSelectStatusFilter(
                        if (statusFilter == BookStatusFilter.FINISHED) BookStatusFilter.ALL else BookStatusFilter.FINISHED
                    )
                }
            )
            ShelfFilterCapsule(
                label = "+ 书单",
                selected = false,
                colors = colors,
                onClick = onCreateShelfClick
            )
        }
    }

    val searchBlock: @Composable () -> Unit = {
        AnimatedVisibility(
            visible = (searchOpen || query.isNotEmpty()) && !batchMode,
            enter = if (animationsEnabled) expandVertically(tween(MotionTokens.STANDARD_MS, easing = MotionTokens.PaperEase)) + fadeIn(tween(MotionTokens.MICRO_MS)) else EnterTransition.None,
            exit = if (animationsEnabled) shrinkVertically(tween(MotionTokens.MICRO_MS, easing = MotionTokens.PaperEase)) + fadeOut(tween(MotionTokens.MICRO_MS)) else ExitTransition.None
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                placeholder = { Text("搜索书名或作者", fontSize = 13.sp) },
                leadingIcon = { AppIcon(AppIconToken.SEARCH, null, size = 18.dp, tint = colors.secondary) },
                trailingIcon = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (query.isNotBlank()) TextButton(onClick = { onFind(query) }) { Text("去网站找") }
                    IconButton(onClick = { query = ""; searchOpen = false }) {
                        AppIcon(AppIconToken.CLOSE, "关闭搜索", size = 18.dp, tint = colors.secondary)
                    }
                    }
                },
                singleLine = true,
                shape = inputShape(btnStyle)
            )
        }
    }

    val emptyBlock: @Composable () -> Unit = {
        if (books.isEmpty()) {
            EmptyLibrary(onImport = onGoImport)
        } else {
            Column(
                Modifier.fillMaxWidth().padding(vertical = 44.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("当前筛选条件下暂无书籍", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = colors.text)
                TextButton(onClick = {
                    query = ""
                    onSelectShelf(null)
                    onSelectStatusFilter(BookStatusFilter.ALL)
                }) { Text("查看全部书籍") }
            }
        }
    }

    // 1.6.0 模块 4：画廊 ↔ 清单视图轻量 AnimatedContent 淡入微缩放过渡 + FLIP animateItem 重排
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val gridColumns = if (maxWidth >= 600.dp) 3 else 2
        AnimatedContent(
            targetState = isListMode,
            transitionSpec = {
                if (animationsEnabled) {
                    (fadeIn(tween(MotionTokens.STANDARD_MS, easing = MotionTokens.PaperEase)) +
                        scaleIn(
                            initialScale = 0.988f,
                            animationSpec = tween(MotionTokens.STANDARD_MS, easing = MotionTokens.PaperEase)
                        )) togetherWith fadeOut(tween(100, easing = MotionTokens.PaperEase))
                } else {
                    EnterTransition.None togetherWith ExitTransition.None
                }
            },
            label = "shelfViewModeTransition",
            modifier = Modifier.fillMaxSize()
        ) { listMode ->
            if (listMode) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp),
                    contentPadding = PaddingValues(top = 18.dp, bottom = 96.dp + navBarBottom)
                ) {
                    item(key = "shelf-title") { headerBlock() }
                    if (showFilterCapsules) {
                        item(key = "shelf-capsules") { capsulesBlock(true) }
                    }
                    item(key = "shelf-search") { searchBlock() }
                    if (continueBook != null) {
                        item(key = "shelf-continue") {
                            ShelfEntranceSlot(
                                animateOnColdLaunch = playColdEntrance,
                                elapsedMsProvider = entranceElapsedProvider,
                                stepIndex = 1
                            ) {
                                Box(Modifier.padding(bottom = 14.dp)) {
                                    ContinueCard(continueBook, colors, btnStyle) {
                                        onOpen(continueBook.id, "continue:${continueBook.id}")
                                    }
                                }
                            }
                        }
                    }
                    if (filtered.isEmpty()) {
                        item(key = "shelf-empty") { emptyBlock() }
                    } else {
                        itemsIndexed(
                            items = filtered,
                            key = { _, book -> book.id }
                        ) { idx, book ->
                            val checked = book.id in selectedBatchIds
                            val itemMod = if (animationsEnabled) {
                                Modifier.animateItem(
                                    fadeInSpec = tween(MotionTokens.STANDARD_MS, easing = MotionTokens.PaperEase),
                                    placementSpec = spring(
                                        dampingRatio = 0.84f,
                                        stiffness = 460f,
                                        visibilityThreshold = IntOffset.VisibilityThreshold
                                    ),
                                    fadeOutSpec = tween(MotionTokens.MICRO_MS, easing = MotionTokens.PaperEase)
                                )
                            } else Modifier
                            ShelfEntranceSlot(
                                animateOnColdLaunch = playColdEntrance,
                                elapsedMsProvider = entranceElapsedProvider,
                                stepIndex = (if (hasContinue) 2 else 1) + idx,
                                modifier = itemMod
                            ) {
                                BookListRow(
                                    book = book,
                                    colors = colors,
                                    batchMode = batchMode,
                                    batchSelected = checked,
                                    isRecentlyImported = isShelfActive && book.id == recentlyImportedBookId,
                                    onRecentlyImportedDone = onClearRecentlyImported,
                                    onClick = { if (batchMode) onToggleBatchSelect(book.id) else onOpen(book.id, book.id) },
                                    onMore = { if (batchMode) onToggleBatchSelect(book.id) else onSelectBook(book) }
                                )
                            }
                        }
                    }
                }
            } else {
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Fixed(gridColumns),
                    modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    contentPadding = PaddingValues(top = 18.dp, bottom = 96.dp + navBarBottom)
                ) {
                    item(key = "shelf-title", span = { GridItemSpan(maxLineSpan) }) { headerBlock() }
                    if (showFilterCapsules) {
                        item(key = "shelf-capsules", span = { GridItemSpan(maxLineSpan) }) { capsulesBlock(false) }
                    }
                    item(key = "shelf-search", span = { GridItemSpan(maxLineSpan) }) { searchBlock() }
                    if (continueBook != null) {
                        item(key = "shelf-continue", span = { GridItemSpan(maxLineSpan) }) {
                            ShelfEntranceSlot(
                                animateOnColdLaunch = playColdEntrance,
                                elapsedMsProvider = entranceElapsedProvider,
                                stepIndex = 1
                            ) {
                                ContinueCard(continueBook, colors, btnStyle) {
                                    onOpen(continueBook.id, "continue:${continueBook.id}")
                                }
                            }
                        }
                    }
                    if (filtered.isEmpty()) {
                        item(key = "shelf-empty", span = { GridItemSpan(maxLineSpan) }) { emptyBlock() }
                    } else {
                        itemsIndexed(
                            items = filtered,
                            key = { _, book -> book.id }
                        ) { idx, book ->
                            val checked = book.id in selectedBatchIds
                            val itemMod = if (animationsEnabled) {
                                Modifier.animateItem(
                                    fadeInSpec = tween(MotionTokens.STANDARD_MS, easing = MotionTokens.PaperEase),
                                    placementSpec = spring(
                                        dampingRatio = 0.84f,
                                        stiffness = 460f,
                                        visibilityThreshold = IntOffset.VisibilityThreshold
                                    ),
                                    fadeOutSpec = tween(MotionTokens.MICRO_MS, easing = MotionTokens.PaperEase)
                                )
                            } else Modifier
                            ShelfEntranceSlot(
                                animateOnColdLaunch = playColdEntrance,
                                elapsedMsProvider = entranceElapsedProvider,
                                stepIndex = (if (hasContinue) 2 else 1) + idx,
                                modifier = itemMod
                            ) {
                                BookItem(
                                    book = book,
                                    colors = colors,
                                    batchMode = batchMode,
                                    batchSelected = checked,
                                    isRecentlyImported = isShelfActive && book.id == recentlyImportedBookId,
                                    onRecentlyImportedDone = onClearRecentlyImported,
                                    onClick = { if (batchMode) onToggleBatchSelect(book.id) else onOpen(book.id, book.id) },
                                    onMore = { if (batchMode) onToggleBatchSelect(book.id) else onSelectBook(book) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ShelfFilterCapsule(
    label: String,
    selected: Boolean,
    colors: ReaderColors,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (selected) colors.accent else colors.surface,
        border = BorderStroke(1.dp, if (selected) colors.accent else colors.line),
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        Text(
            text = label,
            fontSize = 12.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) colors.onAccent else colors.text,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun BookQuickActionTile(
    icon: AppIconToken,
    label: String,
    active: Boolean,
    colors: ReaderColors,
    btnStyle: ButtonStyle,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        shape = chipShape(btnStyle),
        color = if (active) colors.accent.copy(alpha = 0.12f) else colors.surface,
        border = BorderStroke(1.dp, if (active) colors.accent.copy(alpha = 0.45f) else colors.line),
        modifier = modifier
            .clip(chipShape(btnStyle))
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            AppIcon(
                token = icon,
                contentDescription = null,
                size = 18.dp,
                tint = if (active) colors.accent else colors.text
            )
            Text(
                text = label,
                fontSize = 11.sp,
                color = if (active) colors.accent else colors.text,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun BatchFloatingActionBar(
    selectedCount: Int,
    palette: ResolvedPalette,
    onMoveToShelf: () -> Unit,
    onMerge: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val enabled = selectedCount > 0
    val mergeEnabled = selectedCount >= 2
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = palette.navBg,
        border = BorderStroke(1.dp, palette.line),
        shadowElevation = 6.dp,
        modifier = modifier.height(54.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            TextButton(
                onClick = onMoveToShelf,
                enabled = enabled,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
            ) {
                AppIcon(
                    AppIconToken.FOLDER_PLUS,
                    contentDescription = null,
                    size = 17.dp,
                    tint = if (enabled) palette.accent else palette.secondary
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    "移入书单",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (enabled) palette.text else palette.secondary,
                    maxLines = 1,
                    softWrap = false
                )
            }
            Box(Modifier.width(1.dp).height(20.dp).background(palette.line))
            TextButton(
                onClick = onMerge,
                enabled = mergeEnabled,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
            ) {
                AppIcon(
                    AppIconToken.MERGE,
                    contentDescription = null,
                    size = 17.dp,
                    tint = if (mergeEnabled) palette.accent else palette.secondary.copy(alpha = 0.5f)
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    "合并",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (mergeEnabled) palette.text else palette.secondary.copy(alpha = 0.5f),
                    maxLines = 1,
                    softWrap = false
                )
            }
            Box(Modifier.width(1.dp).height(20.dp).background(palette.line))
            TextButton(
                onClick = onDelete,
                enabled = enabled,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
            ) {
                AppIcon(
                    AppIconToken.DELETE,
                    contentDescription = null,
                    size = 17.dp,
                    tint = if (enabled) MaterialTheme.colorScheme.error else palette.secondary,
                    forceNeutral = true
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    "删除",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (enabled) MaterialTheme.colorScheme.error else palette.secondary,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

@Composable
private fun FloatingCapsuleNavBar(
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    palette: ResolvedPalette,
    modifier: Modifier = Modifier
) {
    val tabs = remember {
        listOf(
            "书库" to AppIconToken.LIBRARY,
            "找书" to AppIconToken.SEARCH,
            "导入" to AppIconToken.IMPORT,
            "设置" to AppIconToken.SETTINGS
        )
    }
    val animationsEnabled = rememberAnimationsEnabled()
    val indicatorProgressState = animateFloatAsState(
        targetValue = selectedIndex.toFloat(),
        animationSpec = if (animationsEnabled) {
            spring(dampingRatio = 0.78f, stiffness = 560f)
        } else {
            snap()
        },
        label = "navIndicator"
    )

    Surface(
        shape = RoundedCornerShape(999.dp),
        color = palette.navBg,
        border = BorderStroke(1.dp, palette.line),
        shadowElevation = 6.dp,
        modifier = modifier
            .width(268.dp)
            .height(54.dp)
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .padding(5.dp)
        ) {
            // 零重组零重排滑动弹簧指示器胶囊：仅在 GraphicsLayer 绘制阶段读取进度
            Box(
                Modifier
                    .fillMaxWidth(1f / tabs.size)
                    .fillMaxHeight()
                    .graphicsLayer {
                        translationX = indicatorProgressState.value * size.width
                    }
                    .clip(RoundedCornerShape(999.dp))
                    .background(palette.accent)
            )

            Row(Modifier.fillMaxSize()) {
                tabs.forEachIndexed { index, (label, token) ->
                    val selected = selectedIndex == index
                    val interaction = remember { MutableInteractionSource() }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .pressDamping(interaction, pressedScale = 0.94f)
                            .clip(RoundedCornerShape(999.dp))
                            .selectable(
                                selected = selected,
                                interactionSource = interaction,
                                indication = null,
                                role = Role.Tab,
                                onClick = { onSelect(index) }
                            )
                            .semantics { contentDescription = label },
                        contentAlignment = Alignment.Center
                    ) {
                        AppIcon(
                            token = token,
                            contentDescription = null,
                            size = 21.dp,
                            tint = if (selected) palette.onAccent else palette.secondary,
                            forceNeutral = !selected,
                            active = selected,
                            onAccentBackground = selected
                        )
                    }
                }
            }
        }
    }
}

private data class MonochromeCoverTone(
    val bg: Color,
    val fg: Color,
    val border: Color,
    val spineLine: Color
)

private val MONOCHROME_COVER_TONES = listOf(
    MonochromeCoverTone(
        bg = Color(0xFF141416),
        fg = Color(0xFFF5F5F7),
        border = Color(0xFF242428),
        spineLine = Color.White.copy(alpha = 0.14f)
    ),
    MonochromeCoverTone(
        bg = Color(0xFFF7F7F9),
        fg = Color(0xFF111111),
        border = Color(0xFFE2E2E8),
        spineLine = Color.Black.copy(alpha = 0.08f)
    ),
    MonochromeCoverTone(
        bg = Color(0xFFECECEF),
        fg = Color(0xFF161618),
        border = Color(0xFFDCDCE2),
        spineLine = Color.Black.copy(alpha = 0.09f)
    ),
    MonochromeCoverTone(
        bg = Color(0xFF26262A),
        fg = Color(0xFFF2F2F5),
        border = Color(0xFF36363C),
        spineLine = Color.White.copy(alpha = 0.14f)
    )
)

private fun toneForBook(book: Book): MonochromeCoverTone {
    val hash = book.id.fold(0) { acc, c -> acc + c.code }
    return MONOCHROME_COVER_TONES[kotlin.math.abs(hash) % MONOCHROME_COVER_TONES.size]
}

@Composable
private fun BookItem(
    book: Book,
    colors: ReaderColors,
    batchMode: Boolean = false,
    batchSelected: Boolean = false,
    isRecentlyImported: Boolean = false,
    onRecentlyImportedDone: () -> Unit = {},
    onClick: () -> Unit,
    onMore: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val boundsRegistry = LocalBookBoundsRegistry.current
    val boundsOwner = remember(book.id) { Any() }
    DisposableEffect(boundsRegistry, book.id, boundsOwner) {
        onDispose { boundsRegistry?.unregister(book.id, boundsOwner) }
    }
    Column(
        Modifier
            .pressDamping(interaction, pressedScale = 0.97f)
            .clip(RoundedCornerShape(8.dp))
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
                onLongClick = onMore
            )
            .padding(bottom = 4.dp)
    ) {
        NewBookDropPulseBox(
            active = isRecentlyImported,
            accentColor = colors.accent,
            cornerRadius = 10.dp,
            onPulseFinished = onRecentlyImportedDone,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .onGloballyPositioned { coords ->
                    val rect = coords.boundsInRoot()
                    if (rect.width > 4f && rect.height > 4f) {
                        boundsRegistry?.register(
                            key = book.id,
                            bounds = BookCoverBounds(
                                left = rect.left,
                                top = rect.top,
                                width = rect.width,
                                height = rect.height,
                                topStartCornerDp = 4f,
                                topEndCornerDp = 10f,
                                isMiniThumb = false
                            ),
                            owner = boundsOwner
                        )
                    }
                }
        ) {
            BookCover(
                book = book,
                colors = colors,
                modifier = Modifier.fillMaxSize()
            )
            book.online?.let { web ->
                Text(web.badge, Modifier.align(Alignment.BottomStart).background(colors.accent)
                    .padding(horizontal = 6.dp, vertical = 2.dp), color = colors.onAccent, fontSize = 11.sp)
            }
            if (batchMode) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(if (batchSelected) colors.accent else colors.background.copy(alpha = 0.85f))
                        .border(1.5.dp, if (batchSelected) colors.accent else colors.secondary, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    if (batchSelected) {
                        AppIcon(AppIconToken.CHECK, contentDescription = "已选", size = 14.dp, tint = colors.onAccent, forceNeutral = true)
                    }
                }
            } else if (book.pinnedAt > 0L) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(7.dp)
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(colors.background.copy(alpha = 0.82f))
                        .border(0.75.dp, colors.line, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    AppIcon(AppIconToken.PIN, contentDescription = "已置顶", size = 11.dp, tint = colors.accent, forceNeutral = true)
                }
            }
        }
        Text(
            book.title,
            Modifier.padding(top = 8.dp).fillMaxWidth(),
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            color = colors.text
        )
        Row(
            Modifier.fillMaxWidth().padding(top = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val state = when {
                book.missingImages.isNotEmpty() -> "缺 ${book.missingImages.size} 张图"
                book.finished -> "已读完"
                book.lastReadAt > 0 -> "读到 ${(book.percent * 100).toInt()}%"
                else -> "${book.chapters.size} 章 · 离线"
            }
            Text(
                state,
                Modifier.weight(1f),
                fontSize = 11.sp,
                color = colors.secondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!batchMode) {
                IconButton(
                    onClick = onMore,
                    modifier = Modifier.size(26.dp)
                ) {
                    AppIcon(AppIconToken.MORE_VERT, "更多操作", size = 16.dp, tint = colors.secondary, forceNeutral = true)
                }
            }
        }
    }
}

@Composable
private fun BookListRow(
    book: Book,
    colors: ReaderColors,
    batchMode: Boolean = false,
    batchSelected: Boolean = false,
    isRecentlyImported: Boolean = false,
    onRecentlyImportedDone: () -> Unit = {},
    onClick: () -> Unit,
    onMore: () -> Unit
) {
    val boundsRegistry = LocalBookBoundsRegistry.current
    val boundsOwner = remember(book.id) { Any() }
    DisposableEffect(boundsRegistry, book.id, boundsOwner) {
        onDispose { boundsRegistry?.unregister(book.id, boundsOwner) }
    }
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(onClick = onClick, onLongClick = onMore)
                .padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (batchMode) {
                Box(
                    modifier = Modifier
                        .padding(end = 10.dp)
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(if (batchSelected) colors.accent else Color.Transparent)
                        .border(1.5.dp, if (batchSelected) colors.accent else colors.secondary, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    if (batchSelected) {
                        AppIcon(AppIconToken.CHECK, contentDescription = "已选", size = 13.dp, tint = colors.onAccent, forceNeutral = true)
                    }
                }
            }
            NewBookDropPulseBox(
                active = isRecentlyImported,
                accentColor = colors.accent,
                cornerRadius = 5.dp,
                onPulseFinished = onRecentlyImportedDone
            ) {
                BookSpineThumb(
                    book = book,
                    modifier = Modifier
                        .width(32.dp)
                        .height(48.dp)
                        .onGloballyPositioned { coords ->
                            val rect = coords.boundsInRoot()
                            if (rect.width > 4f && rect.height > 4f) {
                                boundsRegistry?.register(
                                    key = book.id,
                                    bounds = BookCoverBounds(
                                        left = rect.left,
                                        top = rect.top,
                                        width = rect.width,
                                        height = rect.height,
                                        topStartCornerDp = 2f,
                                        topEndCornerDp = 5f,
                                        isMiniThumb = true
                                    ),
                                    owner = boundsOwner
                                )
                            }
                        }
                )
            }
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    if (book.pinnedAt > 0L) {
                        AppIcon(AppIconToken.PIN, contentDescription = "已置顶", size = 12.dp, tint = colors.accent, forceNeutral = true)
                    }
                    Text(
                        book.title,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
                val meta = buildString {
                    if (book.author.isNotBlank()) {
                        append(book.author)
                        append(" · ")
                    }
                    append(book.online?.badge ?: book.format)
                    append(" · ")
                    append("${book.chapters.size} 章")
                    if (book.missingImages.isNotEmpty()) {
                        append(" · 缺 ${book.missingImages.size} 图")
                    } else if (book.finished) {
                        append(" · 已读完")
                    } else if (book.lastReadAt > 0) {
                        append(" · ${(book.percent * 100).toInt()}%")
                    }
                }
                Text(
                    meta,
                    Modifier.padding(top = 3.dp),
                    fontSize = 11.5.sp,
                    color = colors.secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (book.lastReadAt > 0) {
                    LinearProgressIndicator(
                        progress = { book.percent.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp)
                            .height(2.5.dp)
                            .clip(RoundedCornerShape(99.dp)),
                        color = colors.accent,
                        trackColor = colors.line
                    )
                }
            }
            if (!batchMode) {
                IconButton(onClick = onMore, modifier = Modifier.size(34.dp)) {
                    AppIcon(AppIconToken.MORE_VERT, "更多操作", size = 18.dp, tint = colors.secondary, forceNeutral = true)
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = colors.line)
    }
}

@Composable
internal fun BookSpineThumb(book: Book, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val tone = toneForBook(book)
    val shape = RoundedCornerShape(topStart = 2.dp, topEnd = 5.dp, bottomEnd = 5.dp, bottomStart = 2.dp)
    Box(
        modifier
            .clip(shape)
            .background(tone.bg)
            .border(1.dp, tone.border, shape),
        contentAlignment = Alignment.Center
    ) {
        val coverPath = book.displayCover
        if (coverPath != null) {
            val coverFile = remember(book.dir, coverPath) { File(book.dir, coverPath) }
            val coverKey = "${coverFile.path}:${book.customCoverUpdatedAt}"
            val req = remember(coverKey) {
                ImageRequest.Builder(context)
                    .data(coverFile)
                    .memoryCacheKey(coverKey)
                    .diskCacheKey(coverKey)
                    .build()
            }
            Image(
                painter = rememberAsyncImagePainter(req),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Text(
                book.format.take(3),
                fontSize = 8.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.5.sp,
                color = tone.fg.copy(alpha = 0.78f),
                maxLines = 1,
                softWrap = false
            )
        }
        // 实体书脊压痕细线
        Box(
            Modifier
                .align(Alignment.CenterStart)
                .padding(start = 5.dp)
                .width(1.dp)
                .fillMaxHeight()
                .background(tone.spineLine)
        )
    }
}

@Composable
fun BookCover(book: Book, colors: ReaderColors, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val tone = toneForBook(book)
    val shape = RoundedCornerShape(topStart = 4.dp, topEnd = 10.dp, bottomEnd = 10.dp, bottomStart = 4.dp)
    Box(
        modifier
            .clip(shape)
            .background(tone.bg)
            .border(1.dp, tone.border, shape)
    ) {
        val coverPath = book.displayCover
        if (coverPath != null) {
            val coverFile = remember(book.dir, coverPath) { File(book.dir, coverPath) }
            val coverKey = "${coverFile.path}:${book.customCoverUpdatedAt}"
            val req = remember(coverKey) {
                ImageRequest.Builder(context)
                    .data(coverFile)
                    .memoryCacheKey(coverKey)
                    .diskCacheKey(coverKey)
                    .build()
            }
            Image(
                painter = rememberAsyncImagePainter(req),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Column(
                Modifier
                    .padding(start = 18.dp, end = 14.dp, top = 14.dp, bottom = 14.dp)
                    .fillMaxSize()
            ) {
                Text(
                    book.format.uppercase(),
                    fontSize = 9.sp,
                    letterSpacing = 1.2.sp,
                    color = tone.fg.copy(alpha = 0.58f),
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.weight(1f))
                Text(
                    book.title,
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Serif,
                    fontSize = 16.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = tone.fg,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
                if (book.author.isNotBlank()) {
                    Text(
                        book.author,
                        fontSize = 10.5.sp,
                        color = tone.fg.copy(alpha = 0.65f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
                Spacer(Modifier.weight(1f))
                Text(
                    "ZHENSHU",
                    fontSize = 8.5.sp,
                    letterSpacing = 1.4.sp,
                    color = tone.fg.copy(alpha = 0.48f)
                )
            }
        }
        // 实体书脊压痕细线
        Box(
            Modifier
                .padding(start = 9.dp)
                .width(1.dp)
                .fillMaxHeight()
                .background(tone.spineLine)
        )
    }
}

@Composable
private fun ContinueCard(book: Book, colors: ReaderColors, buttonStyle: ButtonStyle, onOpen: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val playInteraction = remember { MutableInteractionSource() }
    val playPressed by playInteraction.collectIsPressedAsState()
    val boundsRegistry = LocalBookBoundsRegistry.current
    val continueKey = "continue:${book.id}"
    val boundsOwner = remember(continueKey) { Any() }
    DisposableEffect(boundsRegistry, continueKey, boundsOwner) {
        onDispose { boundsRegistry?.unregister(continueKey, boundsOwner) }
    }
    Surface(
        shape = cardShape(buttonStyle),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.line),
        modifier = Modifier
            .fillMaxWidth()
            .pressDamping(interaction, pressedScale = 0.985f)
            .clickable(interactionSource = interaction, indication = null, onClick = onOpen)
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            BookSpineThumb(
                book = book,
                modifier = Modifier
                    .width(40.dp)
                    .height(60.dp)
                    .onGloballyPositioned { coords ->
                        val rect = coords.boundsInRoot()
                        if (rect.width > 4f && rect.height > 4f) {
                            boundsRegistry?.register(
                                key = continueKey,
                                bounds = BookCoverBounds(
                                    left = rect.left,
                                    top = rect.top,
                                    width = rect.width,
                                    height = rect.height,
                                    topStartCornerDp = 2f,
                                    topEndCornerDp = 5f,
                                    isMiniThumb = true
                                ),
                                owner = boundsOwner
                            )
                        }
                    }
            )
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(
                    book.title,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = colors.text
                )
                Text(
                    "${book.chapter.title} · ${(book.percent * 100).toInt()}%",
                    Modifier.padding(top = 3.dp),
                    fontSize = 11.5.sp,
                    color = colors.secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                LinearProgressIndicator(
                    progress = { book.percent.coerceIn(0f, 1f) },
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .height(3.dp)
                        .clip(RoundedCornerShape(99.dp)),
                    color = colors.accent,
                    trackColor = colors.line
                )
            }
            Surface(
                shape = buttonShape(buttonStyle),
                color = colors.accent,
                modifier = Modifier
                    .pressDamping(playInteraction, pressedScale = 0.94f)
                    .clickable(interactionSource = playInteraction, indication = null, onClick = onOpen)
            ) {
                Row(
                    Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    AppIcon(
                        AppIconToken.PLAY,
                        "继续阅读《${book.title}》",
                        size = 14.dp,
                        tint = colors.onAccent,
                        forceNeutral = true,
                        active = playPressed,
                        onAccentBackground = true
                    )
                    Text(
                        "继续",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onAccent,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyLibrary(onImport: () -> Unit) {
    val styleState = LocalAppearanceStyle.current
    Column(Modifier.fillMaxWidth().padding(vertical = 44.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        AppIcon(AppIconToken.EMPTY_SHELF, null, size = 52.dp, tint = styleState.palette.accent)
        Text("书架还是空的", Modifier.padding(top = 16.dp), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Text("导入 TXT / Markdown / EPUB / DOCX / PDF，开始离线阅读", Modifier.padding(top = 8.dp), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
        Button(onClick = onImport, shape = buttonShape(styleState.buttonStyle), modifier = Modifier.padding(top = 20.dp)) { Text("导入第一本书") }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ImportScreen(
    colors: ReaderColors,
    buttonStyle: ButtonStyle = ButtonStyle.SOFT,
    repo: BookRepository,
    sync: SyncCoordinator,
    importing: Boolean,
    setImporting: (Boolean) -> Unit,
    preservePdfLayout: Boolean,
    onPreservePdfLayoutChange: (Boolean) -> Unit,
    webSites: List<WebSiteBookmark> = emptyList(),
    onOpenWebSite: (WebSiteBookmark) -> Unit = {},
    onAddWebSite: () -> Unit = {},
    onManageWebSites: () -> Unit = {},
    onOpenRemoteLibrary: () -> Unit,
    onFile: () -> Unit,
    onEpub: () -> Unit,
    onDocx: () -> Unit,
    onPdf: () -> Unit,
    onZip: () -> Unit,
    onChanged: () -> Unit
) {
    val navBarBottom = WindowInsets.navigationBarsIgnoringVisibility.asPaddingValues().calculateBottomPadding()
    val listState = rememberLazyListState()
    var showHelpDialog by remember { mutableStateOf(false) }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(top = 18.dp, bottom = 96.dp + navBarBottom)
    ) {
        item(key = "import-header") {
            Row(
                Modifier.fillMaxWidth().padding(bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "导入书籍",
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.text,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = { showHelpDialog = true },
                    modifier = Modifier.size(36.dp)
                ) {
                    AppIcon(
                        token = AppIconToken.HELP,
                        contentDescription = "导入说明",
                        size = 20.dp,
                        tint = colors.secondary,
                        forceNeutral = true
                    )
                }
            }
        }
        item(key = "import-web-sites") {
            Surface(
                shape = cardShape(buttonStyle),
                color = colors.surface,
                border = BorderStroke(1.dp, colors.line),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AppIcon(AppIconToken.PUBLIC, null, size = 20.dp, tint = colors.accent)
                        Text(
                            text = "常用找书网站",
                            modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        TextButton(
                            onClick = onManageWebSites,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text("管理", fontSize = 12.5.sp, color = colors.secondary, maxLines = 1, softWrap = false)
                        }
                        TextButton(
                            onClick = onAddWebSite,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text("+ 添加", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = colors.accent, maxLines = 1, softWrap = false)
                        }
                    }
                    if (webSites.isEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 16.dp, bottom = 14.dp, top = 2.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "可在「找书」添加收藏并选择允许搜索的网站。",
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                                color = colors.secondary
                            )
                        }
                    } else {
                        webSites.forEachIndexed { idx, site ->
                            HorizontalDivider(
                                modifier = Modifier.padding(start = if (idx == 0) 0.dp else 16.dp),
                                thickness = 1.dp,
                                color = colors.line
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 50.dp)
                                    .clickable(enabled = !importing) { onOpenWebSite(site) }
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        if (site.pinnedAt > 0L) {
                                            AppIcon(AppIconToken.PIN, contentDescription = "已置顶", size = 12.dp, tint = colors.accent)
                                        }
                                        Text(
                                            text = site.name,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = colors.text,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    val sub = buildString {
                                        append(extractDisplayHost(site.url))
                                        if (site.note.isNotBlank()) {
                                            append(" · ")
                                            append(site.note)
                                        }
                                    }
                                    Text(
                                        text = sub,
                                        fontSize = 11.5.sp,
                                        color = colors.secondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                AppIcon(AppIconToken.CHEVRON_RIGHT, null, size = 18.dp, tint = colors.secondary)
                            }
                        }
                    }
                }
            }
        }
        item(key = "import-remote") {
            val connected = sync.session != null
            Surface(
                shape = cardShape(buttonStyle),
                color = colors.surface,
                border = BorderStroke(1.dp, colors.line),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 54.dp)
                        .clickable(enabled = !importing, onClick = onOpenRemoteLibrary)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AppIcon(AppIconToken.CLOUD_DOWNLOAD, null, size = 22.dp, tint = colors.accent)
                    Text(
                        "从我的电脑书库导入",
                        modifier = Modifier.weight(1f).padding(horizontal = 14.dp),
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.text,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        if (connected) "已连接" else "未登录",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (connected) colors.accent else colors.secondary,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(end = 4.dp)
                    )
                    AppIcon(AppIconToken.CHEVRON_RIGHT, null, size = 18.dp, tint = colors.secondary)
                }
            }
        }
        item(key = "import-local-title") {
            Text(
                "本机文件导入",
                modifier = Modifier.padding(top = 4.dp),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.secondary
            )
        }
        item(key = "import-local-group") {
            val dividerStart = if (LocalAppearanceStyle.current.iconStyle == IconStyle.TWOTONE) 54.dp else 52.dp
            Surface(
                shape = cardShape(buttonStyle),
                color = colors.surface,
                border = BorderStroke(1.dp, colors.line),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.fillMaxWidth()) {
                    ImportGroupRow(AppIconToken.DESCRIPTION, "TXT / Markdown", colors, onFile, !importing)
                    HorizontalDivider(modifier = Modifier.padding(start = dividerStart), thickness = 1.dp, color = colors.line)
                    ImportGroupRow(AppIconToken.EPUB, "EPUB 电子书", colors, onEpub, !importing)
                    HorizontalDivider(modifier = Modifier.padding(start = dividerStart), thickness = 1.dp, color = colors.line)
                    ImportGroupRow(AppIconToken.ARTICLE, "Word / DOCX", colors, onDocx, !importing)
                    HorizontalDivider(modifier = Modifier.padding(start = dividerStart), thickness = 1.dp, color = colors.line)
                    ImportGroupRow(AppIconToken.PDF, "PDF", colors, onPdf, !importing)
                    HorizontalDivider(modifier = Modifier.padding(start = dividerStart), thickness = 1.dp, color = colors.line)
                    ImportGroupRow(AppIconToken.ZIP, "ZIP 图片包", colors, onZip, !importing)
                }
            }
        }
        item(key = "import-pdf-layout") {
            Surface(
                shape = cardShape(buttonStyle),
                color = colors.surface,
                border = BorderStroke(1.dp, colors.line),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 54.dp)
                        .toggleable(
                            value = preservePdfLayout,
                            enabled = !importing,
                            role = Role.Switch,
                            onValueChange = onPreservePdfLayoutChange
                        )
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "PDF 保留逐页原版面图",
                        modifier = Modifier.weight(1f).padding(end = 12.dp),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.text
                    )
                    Switch(
                        checked = preservePdfLayout,
                        onCheckedChange = null,
                        enabled = !importing,
                        colors = appSwitchColors(colors)
                    )
                }
            }
        }
        item(key = "import-drive") { DriveImportSection(repo, onChanged, importing, setImporting) }
    }

    if (showHelpDialog) {
        AlertDialog(
            onDismissRequest = { showHelpDialog = false },
            containerColor = colors.surface,
            title = { Text("导入说明", color = colors.text) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("多选自动归类合并", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = colors.text)
                        Text(
                            "本机导入均支持多选，系统会自动按书名与章节编号归类合并；所有书籍与图片均离线保存在本机私有空间，断网可读，缺失图片会明确标记。",
                            fontSize = 12.5.sp,
                            lineHeight = 19.sp,
                            color = colors.secondary
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("格式与体积限制", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = colors.text)
                        Text(
                            "单文件正文上限 12 MiB，合并后整书正文上限 32 MiB；EPUB 2/3 原生解析目录、作者、封面、排版样式与内嵌插图（受 DRM 加密保护的 EPUB 暂不支持）；DOCX 原生解析标题层级与无损内嵌插图；PDF 上限 100 MiB、最多 600 页（默认提取文字与插图，纯扫描页自动保图，复杂双栏或表格可开启「PDF 保留逐页原版面图」）；ZIP 最多 5,000 项、解压后 512 MB，正文放根目录、图片保持相对路径。",
                            fontSize = 12.5.sp,
                            lineHeight = 19.sp,
                            color = colors.secondary
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Google Drive / 系统文件夹", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = colors.text)
                        Text(
                            "通过安卓系统文件提供方（SAF）仅授权所选文件夹，无需 Google Cloud OAuth。文件夹根目录需恰有一个 TXT / Markdown 正文，图片保留 images/ 等相对路径；若选择器中未显示 Drive，请先在手机安装并登录 Google Drive。",
                            fontSize = 12.5.sp,
                            lineHeight = 19.sp,
                            color = colors.secondary
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showHelpDialog = false }) { Text("知道了") }
            }
        )
    }
}

@Composable
private fun ImportGroupRow(
    icon: AppIconToken,
    title: String,
    colors: ReaderColors,
    onClick: () -> Unit,
    enabled: Boolean
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 54.dp)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AppIcon(icon, null, size = 22.dp, tint = colors.accent)
        Text(
            title,
            modifier = Modifier.weight(1f).padding(horizontal = 14.dp),
            fontSize = 14.5.sp,
            fontWeight = FontWeight.Medium,
            color = colors.text,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        AppIcon(AppIconToken.CHEVRON_RIGHT, null, size = 18.dp, tint = colors.secondary)
    }
}

internal enum class SettingsGroup(val title: String, val icon: AppIconToken) {
    TYPE("阅读排版", AppIconToken.TYPOGRAPHY),
    READING("阅读操作", AppIconToken.PAGE_MODE),
    APPEARANCE("外观", AppIconToken.PALETTE),
    FIND("找书与下载", AppIconToken.SEARCH),
    SYNC("电脑书库同步", AppIconToken.SYNC),
    STATS("阅读统计", AppIconToken.CHECKLIST),
    LOCAL("本地数据", AppIconToken.FOLDER);

    // 展开目标组时，其前面只有页面标题和各组标题。
    val headerIndex get() = ordinal + 1
    fun toggle(current: SettingsGroup?): SettingsGroup? = if (current == this) null else this
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SettingsScreen(
    findState: FindState, onCache: () -> Unit,
    settings: ReaderSettings,
    repo: BookRepository,
    books: List<Book>,
    sync: SyncCoordinator,
    onChanged: () -> Unit,
    expandSyncRequestId: Int = 0
) {
    val palette = settings.palette(forReader = false)
    val colors = remember(palette) { palette.toReaderColors() }
    val btnStyle = settings.buttonStyle
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val studioState = rememberAppearanceStudioState(settings = settings, isSheet = false)
    val animationsEnabled = rememberAnimationsEnabled()
    var resetDialog by remember { mutableStateOf(false) }
    var selectedGroup by rememberSaveable { mutableStateOf<SettingsGroup?>(null) }
    var serverUrlInput by rememberSaveable { mutableStateOf(sync.lastServerUrl.ifBlank { "http://192.168.1.8:8080" }) }
    var usernameInput by rememberSaveable { mutableStateOf(sync.lastUsername.ifBlank { "admin" }) }
    var passwordInput by rememberSaveable { mutableStateOf("") }
    val statsVersion by ReadingStatsRepository.default.version.collectAsState()
    var statsSummary by remember { mutableStateOf(ReadingStatsSummary()) }
    LaunchedEffect(statsVersion, books.size) {
        statsSummary = ReadingStatsRepository.default.summary()
    }

    LaunchedEffect(expandSyncRequestId) {
        if (expandSyncRequestId > 0) {
            selectedGroup = SettingsGroup.SYNC
            withFrameNanos { }
            listState.animateScrollToItem(SettingsGroup.SYNC.headerIndex)
        }
    }

    val navBarBottom = WindowInsets.navigationBarsIgnoringVisibility.asPaddingValues().calculateBottomPadding()
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        contentPadding = PaddingValues(top = 18.dp, bottom = 96.dp + navBarBottom)
    ) {
        item(key = "settings-header") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                Text("设置", Modifier.weight(1f), fontSize = 26.sp, fontWeight = FontWeight.Bold, color = colors.text)
                Text("v${com.yueye.reader.BuildConfig.VERSION_NAME}", fontSize = 12.sp, color = colors.secondary, modifier = Modifier.padding(bottom = 3.dp))
            }
        }
        SettingsGroup.entries.forEach { group ->
            val expanded = selectedGroup == group
            item(key = group.name) {
                Column(if (animationsEnabled) Modifier.animateItem() else Modifier) {
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            val next = group.toggle(selectedGroup)
                            selectedGroup = next
                            if (next != null) listState.requestScrollToItem(next.headerIndex)
                        }.heightIn(min = 56.dp).padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        AppIcon(group.icon, null, size = 21.dp, tint = colors.text, active = expanded)
                        Text(group.title, Modifier.weight(1f), fontSize = 16.sp, color = colors.text)
                        if (group == SettingsGroup.SYNC) {
                            Text(if (sync.session == null) "未登录" else "已连接", color = colors.secondary, fontSize = 12.sp)
                        }
                        AppIcon(AppIconToken.EXPAND_MORE, if (expanded) "收起" else "展开",
                            size = 20.dp, tint = colors.secondary, active = expanded)
                    }
                    if (group == SettingsGroup.SYNC && !expanded) sync.errorMessage?.let {
                        Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.error, maxLines = 2)
                    }
                    HorizontalDivider(color = colors.line)
                }
            }
            if (expanded) when (group) {
                SettingsGroup.TYPE -> item(key = "settings-typography") {
                    Column {
                        Stepper(
                            label = "字号",
                            value = "${settings.fontSize}sp",
                            minus = { settings.font(-1) },
                            plus = { settings.font(1) },
                            minusEnabled = canDecreaseFontSize(settings.fontSize),
                            plusEnabled = canIncreaseFontSize(settings.fontSize)
                        )
                        Stepper(
                            label = "行距",
                            value = "%.1f".format(settings.lineSpacing),
                            minus = { settings.spacing(-0.1f) },
                            plus = { settings.spacing(0.1f) },
                            minusEnabled = canDecreaseLineSpacing(settings.lineSpacing),
                            plusEnabled = canIncreaseLineSpacing(settings.lineSpacing)
                        )
                        Stepper(
                            label = "段距",
                            value = "${settings.paragraphSpacingDp}dp",
                            minus = { settings.paragraphSpacing(-4) },
                            plus = { settings.paragraphSpacing(4) },
                            minusEnabled = canDecreaseParagraphSpacing(settings.paragraphSpacingDp),
                            plusEnabled = canIncreaseParagraphSpacing(settings.paragraphSpacingDp)
                        )
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(top = 12.dp)
                                .heightIn(min = 48.dp)
                                .toggleable(
                                    value = settings.firstLineIndent,
                                    role = Role.Switch,
                                    onValueChange = settings::updateFirstLineIndent
                                ),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("首行缩进", color = colors.text, modifier = Modifier.weight(1f).padding(end = 12.dp))
                            Switch(checked = settings.firstLineIndent, onCheckedChange = null, colors = appSwitchColors(colors))
                        }
                        Text("页边距", Modifier.padding(top = 14.dp), fontWeight = FontWeight.Medium, color = colors.text)
                        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(16 to "紧凑", 22 to "标准", 30 to "宽松").forEach { (dp, label) ->
                                FilterChip(
                                    selected = settings.horizontalMarginDp == dp,
                                    onClick = { settings.updateHorizontalMargin(dp) },
                                    shape = chipShape(btnStyle),
                                    label = { Text(label) },
                                    modifier = Modifier.weight(1f).height(42.dp)
                                )
                            }
                        }
                        Text("字体", Modifier.padding(top = 14.dp), fontWeight = FontWeight.Medium, color = colors.text)
                        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("sans" to "默认无衬线", "serif" to "衬线宋体").forEach { (key, label) ->
                                FilterChip(
                                    selected = settings.fontFamily == key,
                                    onClick = { settings.updateFontFamily(key) },
                                    shape = chipShape(btnStyle),
                                    label = { Text(label) },
                                    modifier = Modifier.weight(1f).height(42.dp)
                                )
                            }
                        }
                    }
                }
                SettingsGroup.READING -> item(key = "settings-reading") {
                    Column {
                        Text("阅读模式", Modifier.padding(top = 14.dp), fontWeight = FontWeight.Medium, color = colors.text)
                        ReadingModeSegmentedControl(
                            scrollMode = settings.scrollMode,
                            onSelect = settings::updateScrollMode,
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                        )
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(top = 12.dp)
                                .heightIn(min = 48.dp)
                                .toggleable(
                                    value = settings.keepAwake,
                                    role = Role.Switch,
                                    onValueChange = { settings.setAwake(it) }
                                ),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("屏幕常亮", color = colors.text, modifier = Modifier.weight(1f).padding(end = 12.dp))
                            Switch(checked = settings.keepAwake, onCheckedChange = null, colors = appSwitchColors(colors))
                        }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp)
                                .heightIn(min = 48.dp)
                                .toggleable(
                                    value = settings.volumeKeyPaging,
                                    role = Role.Switch,
                                    onValueChange = settings::updateVolumeKeyPaging
                                ),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("音量键翻页", color = colors.text, modifier = Modifier.weight(1f).padding(end = 12.dp))
                            Switch(checked = settings.volumeKeyPaging, onCheckedChange = null, colors = appSwitchColors(colors))
                        }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp)
                                .heightIn(min = 48.dp)
                                .toggleable(
                                    value = settings.immersiveMode,
                                    role = Role.Switch,
                                    onValueChange = settings::updateImmersiveMode
                                ),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("沉浸式全屏阅读", color = colors.text, modifier = Modifier.weight(1f).padding(end = 12.dp))
                            Switch(checked = settings.immersiveMode, onCheckedChange = null, colors = appSwitchColors(colors))
                        }
                    }
                }
                SettingsGroup.APPEARANCE -> {
                    appearanceStudioItems(settings = settings, state = studioState)
                    item(key = "settings-reset") {
                        OutlinedButton(
                            onClick = { resetDialog = true },
                            shape = buttonShape(btnStyle),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("恢复默认显示与外观设置") }
                    }
                }
                SettingsGroup.FIND -> item(key = "find") { FindSettings(findState, onCache) }
                SettingsGroup.SYNC -> item(key = "settings-sync") {
                    val activeSession = sync.session
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (activeSession == null) {
                            OutlinedTextField(
                                value = serverUrlInput,
                                onValueChange = { serverUrlInput = it },
                                modifier = Modifier.fillMaxWidth(),
                                shape = inputShape(btnStyle),
                                label = { Text("电脑服务地址") },
                                placeholder = { Text("http://192.168.1.8:8080") },
                                singleLine = true,
                                enabled = !sync.syncing
                            )
                            OutlinedTextField(
                                value = usernameInput,
                                onValueChange = { usernameInput = it },
                                modifier = Modifier.fillMaxWidth(),
                                shape = inputShape(btnStyle),
                                label = { Text("用户名") },
                                singleLine = true,
                                enabled = !sync.syncing
                            )
                            OutlinedTextField(
                                value = passwordInput,
                                onValueChange = { passwordInput = it },
                                modifier = Modifier.fillMaxWidth(),
                                shape = inputShape(btnStyle),
                                label = { Text("密码") },
                                singleLine = true,
                                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                                enabled = !sync.syncing
                            )
                            Button(
                                onClick = {
                                    scope.launch {
                                        val ok = sync.connectAndLogin(serverUrlInput, usernameInput, passwordInput, onChanged)
                                        if (ok) passwordInput = ""
                                    }
                                },
                                enabled = !sync.syncing,
                                shape = buttonShape(btnStyle),
                                modifier = Modifier.fillMaxWidth().height(48.dp)
                            ) {
                                Text(if (sync.syncing) "连接中…" else "测试连通并登录")
                            }
                        } else {
                            Text("服务地址：${activeSession.serverUrl}", fontSize = 13.sp, color = colors.text)
                            Text("当前账号：${activeSession.username} (${activeSession.role})", fontSize = 13.sp, color = colors.text)
                            val syncTimeText = if (activeSession.lastSyncAt > 0L) {
                                SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(activeSession.lastSyncAt))
                            } else "尚未同步"
                            Text("上次同步：$syncTimeText", fontSize = 12.sp, color = colors.secondary)
                            if (sync.pendingCount > 0) {
                                Text(
                                    "离线待补传队列：${sync.pendingCount} 项（连上电脑后自动补传）",
                                    fontSize = 12.sp,
                                    color = colors.accent
                                )
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(
                                    onClick = { scope.launch { sync.syncNow(onChanged) } },
                                    enabled = !sync.syncing,
                                    shape = buttonShape(btnStyle),
                                    modifier = Modifier.weight(1f).height(48.dp)
                                ) {
                                    Text(if (sync.syncing) "同步中…" else "立即同步进度与设置")
                                }
                                OutlinedButton(
                                    onClick = { scope.launch { sync.logout() } },
                                    enabled = !sync.syncing,
                                    shape = buttonShape(btnStyle),
                                    modifier = Modifier.height(48.dp)
                                ) {
                                    Text("退出登录")
                                }
                            }
                        }
                        sync.statusMessage?.let { msg ->
                            Text(msg, fontSize = 12.sp, color = colors.accent)
                        }
                        sync.errorMessage?.let { err ->
                            Text(err, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
                SettingsGroup.STATS -> item(key = "settings-reading-stats") {
                    ReadingStatsCard(summary = statsSummary, colors = colors, btnStyle = btnStyle)
                }
                SettingsGroup.LOCAL -> item(key = "settings-local") {
                    Text("${books.size} 本离线书籍 · ${books.sumOf { it.bytes } / 1024 / 1024} MB", color = colors.secondary, fontSize = 13.sp)
                }
            }
        }
    }
    AppearanceSaveThemeDialog(settings = settings, state = studioState)
    if (resetDialog) {
        AlertDialog(
            onDismissRequest = { resetDialog = false },
            containerColor = colors.surface,
            title = { Text("恢复默认显示与外观？", color = colors.text) },
            text = { Text("将重置字号、行距、段距、主题、自定义配色、纸纹、图标与按键风格，不会删除书籍、进度或已保存的自定义方案。") },
            confirmButton = { TextButton(onClick = { settings.reset(); resetDialog = false }) { Text("恢复") } },
            dismissButton = { TextButton(onClick = { resetDialog = false }) { Text("取消") } }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReadingModeSegmentedControl(
    scrollMode: Boolean,
    onSelect: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    SingleChoiceSegmentedButtonRow(modifier = modifier.height(48.dp)) {
        SegmentedButton(
            selected = !scrollMode,
            onClick = { onSelect(false) },
            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
            label = { Text("左右分页") }
        )
        SegmentedButton(
            selected = scrollMode,
            onClick = { onSelect(true) },
            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
            label = { Text("上下滚动") }
        )
    }
}

@Composable
private fun Stepper(label: String, value: String, minus: () -> Unit, plus: () -> Unit, minusEnabled: Boolean, plusEnabled: Boolean) {
    Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        FilledTonalIconButton(onClick = minus, enabled = minusEnabled) { AppIcon(AppIconToken.REMOVE, "减小$label", size = 18.dp) }
        Text(value, Modifier.width(64.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        FilledTonalIconButton(onClick = plus, enabled = plusEnabled) { AppIcon(AppIconToken.ADD, "增大$label", size = 18.dp) }
    }
}

@Composable
private fun ReadingStatsCard(
    summary: ReadingStatsSummary,
    colors: ReaderColors,
    btnStyle: ButtonStyle
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "阅读统计",
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.text,
                modifier = Modifier.weight(1f)
            )
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = if (summary.streakDays > 0) colors.accent.copy(alpha = 0.14f) else colors.surface,
                border = BorderStroke(1.dp, if (summary.streakDays > 0) colors.accent.copy(alpha = 0.35f) else colors.line)
            ) {
                Text(
                    text = if (summary.streakDays > 0) "连续 ${summary.streakDays} 天" else "今日待启",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (summary.streakDays > 0) colors.accent else colors.secondary,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
        Surface(
            shape = cardShape(btnStyle),
            color = colors.surface,
            border = BorderStroke(1.dp, colors.line),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ReadingStatMetricCell(
                        label = "今日阅读",
                        value = formatReadingDuration(summary.todayReadingSeconds),
                        colors = colors,
                        modifier = Modifier.weight(1f)
                    )
                    ReadingStatMetricCell(
                        label = "今日听书",
                        value = formatReadingDuration(summary.todayListeningSeconds),
                        colors = colors,
                        modifier = Modifier.weight(1f)
                    )
                }
                HorizontalDivider(thickness = 1.dp, color = colors.line)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ReadingStatMetricCell(
                        label = "近 7 日合计",
                        value = formatReadingDuration(summary.last7DaysTotalSeconds),
                        colors = colors,
                        modifier = Modifier.weight(1f)
                    )
                    ReadingStatMetricCell(
                        label = "累计总时长",
                        value = formatReadingDuration(summary.allTimeTotalSeconds),
                        colors = colors,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun ReadingStatMetricCell(
    label: String,
    value: String,
    colors: ReaderColors,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(
            text = label,
            fontSize = 11.5.sp,
            color = colors.secondary,
            maxLines = 1,
            softWrap = false
        )
        Text(
            text = value,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = colors.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
