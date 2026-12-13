package com.yueye.reader.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import com.yueye.reader.ExternalImportMode
import com.yueye.reader.ExternalImportRequest
import com.yueye.reader.core.MatchConfidence
import com.yueye.reader.core.SeriesBookCandidate
import com.yueye.reader.core.SeriesTitleParser
import com.yueye.reader.data.AnnotationRepository
import com.yueye.reader.data.Book
import com.yueye.reader.data.BookRepository
import com.yueye.reader.data.BookShelf
import com.yueye.reader.data.BookStatusFilter
import com.yueye.reader.data.ImportProgress
import com.yueye.reader.data.ImportRepository
import com.yueye.reader.data.ImportStage
import com.yueye.reader.data.SegmentMeta
import com.yueye.reader.data.ShelfRepository
import com.yueye.reader.data.WebSiteBookmark
import com.yueye.reader.data.WebSiteRepository
import com.yueye.reader.sync.SyncCoordinator
import com.yueye.reader.tts.ReaderTtsManager
import com.yueye.reader.tts.TtsPlaybackState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class AutoMergedBanner(
    val targetBookId: String,
    val segmentId: String,
    val bookTitle: String,
    val detail: String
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
        val uris = req.uriStrings.mapNotNull { runCatching { it.toUri() }.getOrNull() }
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
        AmbiguousImportDialog(
            item = item,
            books = books,
            repo = repo,
            scope = scope,
            colors = colors,
            onPopItem = { pendingAmbiguousQueue = pendingAmbiguousQueue.drop(1) },
            onBookCreatedOrMerged = { bookId, notice ->
                recentlyImportedBookId = bookId
                if (tab == 2) selectTab(0)
                message = notice
            },
            onNotice = { message = it },
            onChanged = onChanged
        )
    }

    selected?.let { book ->
        BookDetailActionsBottomSheet(
            book = book,
            totalBooksCount = books.size,
            palette = palette,
            colors = colors,
            btnStyle = btnStyle,
            onDismiss = { selected = null },
            onOpenBook = {
                selected = null
                onOpen(book.id, book.id)
            },
            onOpenCoverOptions = {
                val target = book
                selected = null
                coverOptionsBook = target
            },
            onTogglePin = { nextPinned ->
                val target = book
                selected = null
                scope.launch {
                    runCatching { repo.setPinned(target.id, nextPinned) }
                        .onSuccess {
                            onChanged()
                            message = if (nextPinned) "已置顶《${target.title}》" else "已取消置顶"
                        }
                }
            },
            onAssignShelves = {
                assigningShelvesBook = book
                selected = null
            },
            onToggleFinished = { nextFinished ->
                val target = book
                selected = null
                scope.launch {
                    runCatching { repo.setFinished(target.id, nextFinished) }
                        .onSuccess {
                            onChanged()
                            message = if (nextFinished) "已标记为读完" else "已取消读完标记"
                        }
                }
            },
            onManageOnline = {
                selected = null
                find.open("追更管理", book.id)
                selectTab(1)
            },
            onOpenWebOrigin = {
                selected = null
                activeWebBrowserTitle = book.title
                activeWebBrowserUrl = book.webOrigin
            },
            onAppendChapters = {
                appendTargetBookId = book.id
                selected = null
                multiFilePicker.launch(arrayOf("*/*"))
            },
            onEditChapters = {
                editingChaptersBook = book
                selected = null
            },
            onManageSegments = {
                val target = book
                selected = null
                scope.launch {
                    managedSegments = repo.loadSegments(target.id)
                    managingSegmentsBook = target
                }
            },
            onMergeBook = {
                mergingBook = book
                selected = null
            },
            onRenameBook = {
                renamingBook = book
                renameInput = book.title
                selected = null
            },
            onDeleteBook = {
                pendingDelete = book
                selected = null
            }
        )
    }

    managingSegmentsBook?.let { book ->
        BookSegmentsManageDialog(
            book = book,
            segments = managedSegments,
            repo = repo,
            scope = scope,
            colors = colors,
            onSegmentsUpdated = { managedSegments = it },
            onNotice = { message = it },
            onChanged = onChanged,
            onDismiss = { managingSegmentsBook = null }
        )
    }

    mergingBook?.let { srcBook ->
        MergeToBookDialog(
            srcBook = srcBook,
            books = books,
            repo = repo,
            scope = scope,
            colors = colors,
            onNotice = { message = it },
            onChanged = onChanged,
            onDismiss = { mergingBook = null }
        )
    }

    renamingBook?.let { book ->
        RenameBookDialog(
            book = book,
            renameInput = renameInput,
            onInputChange = { renameInput = it },
            repo = repo,
            scope = scope,
            colors = colors,
            onNotice = { message = it },
            onChanged = onChanged,
            onDismiss = { renamingBook = null }
        )
    }

    pendingDelete?.let { book ->
        DeleteBookConfirmDialog(
            book = book,
            repo = repo,
            scope = scope,
            colors = colors,
            onNotice = { message = it },
            onChanged = onChanged,
            onDismiss = { pendingDelete = null }
        )
    }

    if (showCreateShelfDialog) {
        CreateShelfDialog(
            input = newShelfInput,
            onInputChange = { newShelfInput = it },
            shelfRepo = shelfRepo,
            scope = scope,
            colors = colors,
            btnStyle = btnStyle,
            onCreated = { createdName ->
                showCreateShelfDialog = false
                shelvesVersion++
                message = "已创建书单「$createdName」"
            },
            onNotice = { message = it },
            onDismiss = { showCreateShelfDialog = false }
        )
    }

    editingShelf?.let { shelf ->
        EditShelfDialog(
            shelf = shelf,
            input = editShelfInput,
            onInputChange = { editShelfInput = it },
            shelfRepo = shelfRepo,
            repo = repo,
            webSiteRepo = webSiteRepo,
            scope = scope,
            colors = colors,
            btnStyle = btnStyle,
            onRenamed = {
                editingShelf = null
                shelvesVersion++
                webSitesVersion++
                message = "已重命名书单"
            },
            onDeleted = {
                if (selectedShelfId == shelf.id) selectedShelfId = null
                editingShelf = null
                shelvesVersion++
                webSitesVersion++
                onChanged()
                message = "已删除书单「${shelf.name}」"
            },
            onNotice = { message = it },
            onDismiss = { editingShelf = null }
        )
    }

    assigningShelvesBook?.let { book ->
        AssignBookShelvesDialog(
            book = book,
            shelves = shelves,
            repo = repo,
            scope = scope,
            colors = colors,
            onRequestCreateShelf = {
                assigningShelvesBook = null
                newShelfInput = ""
                showCreateShelfDialog = true
            },
            onSaved = {
                assigningShelvesBook = null
                onChanged()
                message = "已更新所属书单"
            },
            onNotice = { message = it },
            onDismiss = { assigningShelvesBook = null }
        )
    }

    coverOptionsBook?.let { book ->
        CoverOptionsDialog(
            book = book,
            repo = repo,
            scope = scope,
            colors = colors,
            onPickFromGallery = {
                val targetId = book.id
                coverOptionsBook = null
                coverPickerTargetBookId = targetId
                coverImagePicker.launch("image/*")
            },
            onPickFromBookImages = {
                coverOptionsBook = null
                coverFromImagesBook = book
            },
            onCleared = {
                onChanged()
                message = "已恢复默认封面"
            },
            onNotice = { message = it },
            onDismiss = { coverOptionsBook = null }
        )
    }

    coverFromImagesBook?.let { book ->
        CoverFromImagesDialog(
            book = book,
            repo = repo,
            scope = scope,
            colors = colors,
            onSaved = {
                onChanged()
                message = "已将所选插图设为封面"
            },
            onNotice = { message = it },
            onDismiss = { coverFromImagesBook = null }
        )
    }

    if (showBatchMergeDialog) {
        val selectedBooks = remember(books, selectedBatchIds) {
            books.filter { it.id in selectedBatchIds }
        }
        BatchMergeBooksDialog(
            selectedBooks = selectedBooks,
            repo = repo,
            scope = scope,
            colors = colors,
            onMerged = { merged ->
                batchMode = false
                selectedBatchIds = emptySet()
                onChanged()
                recentlyImportedBookId = merged.id
                message = "已合并到《${merged.title}》（共 ${merged.chapters.size} 章），源书和记录已保留"
            },
            onNotice = { message = it },
            onDismiss = { showBatchMergeDialog = false }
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

    if (showAddWebSiteDialog) {
        EditWebSiteDialog(
            editing = editingWebSite,
            nameInput = webNameInput,
            urlInput = webUrlInput,
            noteInput = webNoteInput,
            onNameChange = { webNameInput = it },
            onUrlChange = { webUrlInput = it },
            onNoteChange = { webNoteInput = it },
            webSiteRepo = webSiteRepo,
            scope = scope,
            colors = colors,
            btnStyle = btnStyle,
            onSaved = {
                val wasEditing = editingWebSite != null
                showAddWebSiteDialog = false
                editingWebSite = null
                webSitesVersion++
                message = if (wasEditing) "已保存网站修改" else "已添加到常用找书网站"
            },
            onNotice = { message = it },
            onDismiss = { showAddWebSiteDialog = false; editingWebSite = null }
        )
    }

    if (showManageWebSitesDialog) {
        ManageWebSitesDialog(
            webSites = webSites,
            webSiteRepo = webSiteRepo,
            scope = scope,
            colors = colors,
            btnStyle = btnStyle,
            onExportFile = { webSitesJsonExporter.launch("zhenshu-websites-backup.json") },
            onPasteJson = {
                importWebSitesJsonInput = ""
                showImportWebSitesJsonDialog = true
            },
            onImportFile = { webSitesJsonImporter.launch(arrayOf("application/json", "text/plain", "*/*")) },
            onEditSite = { site ->
                editingWebSite = site
                webNameInput = site.name
                webUrlInput = site.url
                webNoteInput = site.note
                showAddWebSiteDialog = true
            },
            onAddSite = {
                editingWebSite = null
                webNameInput = ""
                webUrlInput = ""
                webNoteInput = ""
                showAddWebSiteDialog = true
            },
            onChanged = { webSitesVersion++ },
            onNotice = { message = it },
            onDismiss = { showManageWebSitesDialog = false }
        )
    }

    if (showImportWebSitesJsonDialog) {
        ImportWebSitesJsonDialog(
            jsonInput = importWebSitesJsonInput,
            onJsonChange = { importWebSitesJsonInput = it },
            shelves = shelves,
            webSiteRepo = webSiteRepo,
            scope = scope,
            colors = colors,
            btnStyle = btnStyle,
            onImported = { added ->
                showImportWebSitesJsonDialog = false
                webSitesVersion++
                message = if (added > 0) "已恢复并合并 $added 个常用网站" else "备份中的网址均已存在"
            },
            onNotice = { message = it },
            onDismiss = { showImportWebSitesJsonDialog = false }
        )
    }

    if (showBatchAssignShelfDialog) {
        BatchAssignShelfDialog(
            selectedBatchIds = selectedBatchIds,
            shelves = shelves,
            repo = repo,
            scope = scope,
            colors = colors,
            onRequestCreateShelf = {
                showBatchAssignShelfDialog = false
                newShelfInput = ""
                showCreateShelfDialog = true
            },
            onAssigned = { count, shelfName ->
                showBatchAssignShelfDialog = false
                batchMode = false
                selectedBatchIds = emptySet()
                onChanged()
                message = "已将 $count 本移入「$shelfName」"
            },
            onNotice = { message = it },
            onDismiss = { showBatchAssignShelfDialog = false }
        )
    }

    if (showBatchDeleteConfirm) {
        BatchDeleteBooksDialog(
            selectedBatchIds = selectedBatchIds,
            repo = repo,
            scope = scope,
            colors = colors,
            onCompleted = { success, count ->
                showBatchDeleteConfirm = false
                batchMode = false
                selectedBatchIds = emptySet()
                onChanged()
                message = if (success) "已删除 $count 本书籍" else "删除已中止，请核对书架和下载状态"
            },
            onDismiss = { showBatchDeleteConfirm = false }
        )
    }
}
