package com.yueye.reader.sync

import android.content.Context
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.yueye.reader.core.BookSegmentMerger
import com.yueye.reader.core.MergeStats
import com.yueye.reader.data.Book
import com.yueye.reader.data.BookRepository
import com.yueye.reader.data.ImportRepository
import com.yueye.reader.ui.ReaderSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class SyncSeriesResult(
    val book: Book,
    val downloadedCount: Int,
    val stats: MergeStats
)

class SyncCoordinator(
    private val context: Context,
    private val repo: BookRepository,
    private val importer: ImportRepository,
    private val settings: ReaderSettings,
    private val sessionStore: SyncSessionStore = SyncSessionStore(context),
    private val api: SyncApiClient = SyncApiClient()
) {
    private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var settingsDebounceJob: Job? = null

    var session by mutableStateOf(sessionStore.loadSession())
        private set
    var syncing by mutableStateOf(false)
        private set
    var statusMessage by mutableStateOf<String?>(null)
        private set
    var errorMessage by mutableStateOf<String?>(null)
        private set
    var pendingCount by mutableIntStateOf(sessionStore.loadPendingProgress().size + if (sessionStore.isSettingsDirty()) 1 else 0)
        private set

    val lastServerUrl: String get() = session?.serverUrl ?: sessionStore.lastServerUrl()
    val lastUsername: String get() = session?.username ?: sessionStore.lastUsername()
    val deviceName: String get() = "${Build.MODEL.orEmpty().ifBlank { "Android" }} (${Build.DEVICE.orEmpty().ifBlank { "mobile" }})"

    init {
        settings.onLocalChange = {
            if (session != null) {
                sessionStore.setSettingsDirty(true)
                refreshPendingCount()
                // 600ms debounce 防抖，拖动 HSV 取色滑块时避免触发请求风暴
                settingsDebounceJob?.cancel()
                settingsDebounceJob = bgScope.launch {
                    delay(600L)
                    pushSettingsBestEffort()
                }
            }
        }
    }

    private fun refreshPendingCount() {
        bgScope.launch(Dispatchers.Main) {
            pendingCount = sessionStore.loadPendingProgress().size + if (sessionStore.isSettingsDirty()) 1 else 0
        }
    }

    @Volatile private var generation = 0L

    @Synchronized
    private fun invalidateRequests(): Long {
        settingsDebounceJob?.cancel()
        return ++generation
    }

    private fun ensureCurrent(epoch: Long) {
        check(epoch == generation) { "同步账号已变更，操作已停止" }
    }

    @Synchronized
    private fun publishSession(epoch: Long, updated: SyncSession, previous: SyncSession? = null) {
        ensureCurrent(epoch)
        if (previous != null) {
            check(session?.refreshToken == previous.refreshToken) { "登录凭据已更新，请重试" }
        } else {
            val old = session
            if (old != null && (old.serverUrl != updated.serverUrl || old.userId != updated.userId)) {
                com.yueye.reader.online.Online.sessionChanged()
            sessionStore.clearSession()
            }
        }
        sessionStore.saveSession(updated)
        session = updated
    }

    @Synchronized
    private fun request(): SyncRequest? = session?.let { current ->
        SyncRequest(generation, current, { generation }, { session }, ::publishSession)
    }

    internal fun progressSyncKey(book: Book): String? =
        if (book.online != null) null else book.seriesKey.takeIf { it.isNotBlank() } ?: book.contentSha256?.takeIf { it.isNotBlank() }

    private fun findMatchingRemoteProgress(book: Book, remoteByKey: Map<String, RemoteProgress>): RemoteProgress? {
        if (book.online != null) return null
        if (book.seriesKey.isNotBlank()) {
            remoteByKey[book.seriesKey]?.let { return it }
        }
        if (!book.contentSha256.isNullOrBlank()) {
            remoteByKey[book.contentSha256]?.let { return it }
        }
        for (seg in book.segments) {
            if (seg.sha256.isNotBlank()) {
                remoteByKey[seg.sha256]?.let { return it }
            }
        }
        return null
    }

    private fun resolveRemoteChapterIndex(book: Book, remote: RemoteProgress): Int {
        val title = remote.chapterTitle.trim()
        if (title.isNotBlank()) {
            val exactIdx = book.chapters.indexOfFirst { it.title.trim() == title }
            if (exactIdx >= 0) return exactIdx
            val nums = BookSegmentMerger.parseChapterNumbers(title)
            if (nums.chapterNum != null) {
                val numIdx = book.chapters.indexOfFirst { BookSegmentMerger.parseChapterNumbers(it.title) == nums }
                if (numIdx >= 0) return numIdx
            }
        }
        return remote.chapterIndex.coerceIn(0, book.chapters.lastIndex.coerceAtLeast(0))
    }

    suspend fun connectAndLogin(serverUrl: String, username: String, password: String, onBooksUpdated: () -> Unit): Boolean {
        val cleanUrl = normalizeServerUrl(serverUrl)
        if (cleanUrl.isBlank()) {
            errorMessage = "请输入电脑书库服务地址，例如 http://192.168.1.8:8080"
            return false
        }
        if (username.isBlank() || password.isBlank()) {
            errorMessage = "请输入用户名和密码"
            return false
        }
        val epoch = invalidateRequests()
        syncing = true
        errorMessage = null
        statusMessage = "正在测试电脑连通性…"
        return try {
            val health = api.health(cleanUrl)
            ensureCurrent(epoch)
            statusMessage = "已连接 v${health.version}，正在登录…"
            val loggedIn = api.login(cleanUrl, username, password, deviceName)
            synchronized(this) {
                ensureCurrent(epoch)
                com.yueye.reader.online.Online.sessionChanged()
                publishSession(invalidateRequests(), loggedIn)
            }
            val loginEpoch = generation
            syncing = false
            syncNow(onBooksUpdated)
            generation == loginEpoch
        } catch (err: Exception) {
            if (epoch != generation) return false
            errorMessage = err.message ?: "连接或登录失败，请检查局域网地址与账号密码"
            statusMessage = null
            false
        } finally {
            if (epoch == generation) syncing = false
        }
    }

    suspend fun logout() {
        val active = synchronized(this) {
            invalidateRequests()
            val old = session
            sessionStore.clearSession()
            session = null
            syncing = false
            old
        }
        errorMessage = null
        statusMessage = "已退出电脑书库同步（离线书籍不受影响）"
        pendingCount = 0
        if (active != null) {
            withContext(Dispatchers.IO) { api.logout(active) }
        }
    }

    suspend fun syncNow(onBooksUpdated: () -> Unit): Boolean {
        val req = request() ?: return false
        syncing = true
        errorMessage = null
        return try {
            val onUpdate = req::update

            // 1. Flush offline pending progress queue
            req.checkCurrent()
            val pendingMap = sessionStore.loadPendingProgress()
            for (item in pendingMap.values) {
                req.checkCurrent()
                val res = api.putProgress(
                    req.active,
                    RemoteProgress(
                        bookKey = item.bookKey,
                        chapterIndex = item.chapterIndex,
                        chapterTitle = item.chapterTitle,
                        scrollBlock = item.scrollBlock,
                        scrollOffset = item.scrollOffset,
                        percent = item.percent,
                        anchor = item.anchor,
                        deviceName = deviceName,
                        updatedAt = item.updatedAt
                    ),
                    deviceName = deviceName,
                    onSessionUpdated = onUpdate
                )
                synchronized(this@SyncCoordinator) {
                    req.checkCurrent()
                    sessionStore.removePendingProgress(item.bookKey, item.updatedAt)
                }
                if (!res.applied) {
                    applyRemoteProgressToMatchingBooks(res.progress, req)
                }
            }

            // 2. Push local settings if dirty
            if (sessionStore.isSettingsDirty() && settings.updatedAt > 0L) {
                req.checkCurrent()
                val res = api.putSettings(
                    req.active,
                    buildRemoteSettingsPayload(),
                    deviceName = deviceName,
                    onSessionUpdated = onUpdate
                )
                synchronized(this@SyncCoordinator) {
                    req.checkCurrent()
                    sessionStore.setSettingsDirty(false)
                }
                if (!res.applied) {
                    applyRemoteSettingsOnMain(res.settings, req)
                }
            }

            // 3. Pull full state and reconcile local books + settings
            val state = api.getSyncState(req.active, sinceMs = 0L, deviceName = deviceName, onSessionUpdated = onUpdate)
            req.checkCurrent()
            state.settings?.let { remoteSet ->
                if (remoteSet.updatedAt > settings.updatedAt) {
                    applyRemoteSettingsOnMain(remoteSet, req)
                } else if (settings.updatedAt > remoteSet.updatedAt && settings.updatedAt > 0L) {
                    api.putSettings(
                        req.active,
                        buildRemoteSettingsPayload(),
                        deviceName = deviceName,
                        onSessionUpdated = onUpdate
                    )
                }
            } ?: run {
                if (settings.updatedAt > 0L) {
                    api.putSettings(
                        req.active,
                        buildRemoteSettingsPayload(),
                        deviceName = deviceName,
                        onSessionUpdated = onUpdate
                    )
                }
            }

            val remoteByKey = state.progress.associateBy { it.bookKey }
            val localBooks = repo.shelfBooks().filter { it.online == null }
            var pulledCount = 0
            var pushedCount = 0
            for (book in localBooks) {
                req.checkCurrent()
                val key = progressSyncKey(book) ?: continue
                val remote = findMatchingRemoteProgress(book, remoteByKey)
                if (remote != null && remote.updatedAt > book.progressUpdatedAt) {
                    val resolvedIdx = resolveRemoteChapterIndex(book, remote)
                    req.checkCurrent()
                    repo.saveProgress(
                        bookId = book.id,
                        chapterIndex = resolvedIdx,
                        percent = remote.percent01(),
                        anchor = remote.anchor,
                        scroll = remote.scrollBlock.coerceAtLeast(0),
                        offset = remote.scrollOffset.coerceAtLeast(0),
                        updatedAt = remote.updatedAt,
                        fromSync = true, beforeCommit = req::checkCurrent
                    )
                    pulledCount++
                } else if (book.progressUpdatedAt > 0L && (remote == null || book.progressUpdatedAt > remote.updatedAt)) {
                    val chTitle = book.chapters.getOrNull(book.chapterIndex)?.title.orEmpty()
                    api.putProgress(
                        req.active,
                        RemoteProgress(
                            bookKey = key,
                            chapterIndex = book.chapterIndex,
                            chapterTitle = chTitle,
                            scrollBlock = book.scroll,
                            scrollOffset = book.offset,
                            percent = (book.percent * 100.0).coerceIn(0.0, 100.0),
                            anchor = book.anchor,
                            deviceName = deviceName,
                            updatedAt = book.progressUpdatedAt
                        ),
                        deviceName = deviceName,
                        onSessionUpdated = onUpdate
                    )
                    pushedCount++
                }
            }

            val stamped = req.active.copy(lastSyncAt = System.currentTimeMillis())
            req.update(stamped)
            refreshPendingCount()
            if (pulledCount > 0) {
                withContext(Dispatchers.Main) { onBooksUpdated() }
            }
            req.checkCurrent()
            statusMessage = "同步完成（拉取 $pulledCount 条进度，上报 ${pushedCount + pendingMap.size} 条）"
            true
        } catch (err: Exception) {
            if (generation != req.epoch) return false
            errorMessage = "同步失败（电脑离线或网络不可达）：${err.message ?: "请稍后重试"}"
            false
        } finally {
            if (generation == req.epoch) syncing = false
        }
    }

    /** Fast non-blocking check (2s timeout) when opening a book; never slows down offline reading. */
    suspend fun quickPullBookProgress(book: Book): RemoteProgress? {
        val req = request() ?: return null
        if (progressSyncKey(book) == null) return null
        return runCatching {
            val state = api.getSyncState(
                session = req.active,
                sinceMs = 0L,
                deviceName = deviceName,
                timeoutMs = 2000,
                onSessionUpdated = req::update
            )
            req.checkCurrent()
            state.settings?.let {
                if (it.updatedAt > settings.updatedAt) applyRemoteSettingsOnMain(it, req)
            }
            val remoteByKey = state.progress.associateBy { it.bookKey }
            val remote = findMatchingRemoteProgress(book, remoteByKey) ?: return@runCatching null
            val resolvedChapter = resolveRemoteChapterIndex(book, remote)
            if (shouldApplyRemoteProgress(
                    localUpdatedAt = book.progressUpdatedAt,
                    remoteUpdatedAt = remote.updatedAt,
                    localChapter = book.chapterIndex,
                    remoteChapter = resolvedChapter,
                    localBlock = book.scroll,
                    remoteBlock = remote.scrollBlock
                )
            ) {
                req.checkCurrent()
                repo.saveProgress(
                    bookId = book.id,
                    chapterIndex = resolvedChapter,
                    percent = remote.percent01(),
                    anchor = remote.anchor,
                    scroll = remote.scrollBlock.coerceAtLeast(0),
                    offset = remote.scrollOffset.coerceAtLeast(0),
                    updatedAt = remote.updatedAt,
                    fromSync = true, beforeCommit = req::checkCurrent
                )
                remote.copy(chapterIndex = resolvedChapter)
            } else {
                null
            }
        }.getOrNull()
    }

    /** Asynchronous silent progress upload; queues locally when server is unreachable. */
    fun pushBookProgressAsync(
        book: Book,
        chapterIndex: Int,
        scrollBlock: Int,
        scrollOffset: Int,
        percent01: Float,
        anchor: String,
        updatedAt: Long
    ) {
        val req = request() ?: return
        val key = progressSyncKey(book) ?: return
        val chTitle = book.chapters.getOrNull(chapterIndex)?.title.orEmpty()
        val pending = PendingProgressPush(
            bookKey = key,
            chapterIndex = chapterIndex,
            chapterTitle = chTitle,
            scrollBlock = scrollBlock,
            scrollOffset = scrollOffset,
            percent = (percent01 * 100.0).coerceIn(0.0, 100.0),
            anchor = anchor.take(120),
            updatedAt = updatedAt
        )
        synchronized(this) {
            if (generation != req.epoch) return
            sessionStore.enqueuePendingProgress(pending)
        }
        refreshPendingCount()

        bgScope.launch {
            runCatching {
                api.putProgress(
                    session = req.active,
                    progress = RemoteProgress(
                        bookKey = pending.bookKey,
                        chapterIndex = pending.chapterIndex,
                        chapterTitle = pending.chapterTitle,
                        scrollBlock = pending.scrollBlock,
                        scrollOffset = pending.scrollOffset,
                        percent = pending.percent,
                        anchor = pending.anchor,
                        deviceName = deviceName,
                        updatedAt = pending.updatedAt
                    ),
                    deviceName = deviceName,
                    timeoutMs = 3500,
                    onSessionUpdated = req::update
                )
                synchronized(this@SyncCoordinator) {
                    req.checkCurrent()
                    sessionStore.removePendingProgress(pending.bookKey, pending.updatedAt)
                }
                refreshPendingCount()
            }
        }
    }

    private suspend fun pushSettingsBestEffort() {
        val req = request() ?: return
        runCatching {
            api.putSettings(
                session = req.active,
                settings = buildRemoteSettingsPayload(),
                deviceName = deviceName,
                timeoutMs = 3500,
                onSessionUpdated = req::update
            )
            synchronized(this@SyncCoordinator) {
                req.checkCurrent()
                sessionStore.setSettingsDirty(false)
            }
            refreshPendingCount()
        }
    }

    private fun buildRemoteSettingsPayload(): RemoteSettings = RemoteSettings(
        fontSize = settings.fontSize,
        lineSpacing = settings.lineSpacing.toDouble(),
        theme = settings.theme.toWireTheme(),
        readerMode = if (settings.scrollMode) "scroll" else "paginated",
        keepAwake = settings.keepAwake,
        firstLineIndent = settings.firstLineIndent,
        paragraphSpacing = settings.paragraphSpacingDp,
        horizontalMargin = settings.horizontalMarginDp,
        fontFamily = settings.fontFamily,
        accentColor = settings.accentColor,
        customBgColor = settings.customBgColor,
        customTextColor = settings.customTextColor,
        bgTexture = settings.bgTexture.wireKey,
        bgApplyGlobal = settings.bgApplyGlobal,
        iconStyle = settings.iconStyle.wireKey,
        buttonStyle = settings.buttonStyle.wireKey,
        iconTintMode = settings.iconTintMode.wireKey,
        customThemesJson = settings.customThemesJson,
        updatedAt = settings.updatedAt
    )

    suspend fun fetchRemoteBooks(query: String = "", format: String = ""): RemoteBookListResponse {
        val req = request() ?: error("请先在设置页登录电脑书库")
        return api.listBooks(req.active, query, format, deviceName, onSessionUpdated = req::update).also { req.checkCurrent() }
    }

    suspend fun triggerRemoteRescan(): RescanResponse {
        val req = request() ?: error("请先在设置页登录电脑书库")
        return api.rescan(req.active, deviceName, onSessionUpdated = req::update).also { req.checkCurrent() }
    }

    suspend fun downloadAndImportRemoteBook(
        remoteBook: RemoteBook,
        preservePdfLayout: Boolean,
        onDownloadProgress: (Long, Long) -> Unit = { _, _ -> }
    ): Book {
        val req = request() ?: error("请先在设置页登录电脑书库")
        val tempDir = File(context.cacheDir, "remote-downloads")
        tempDir.mkdirs()
        val ext = when {
            remoteBook.entryKind == "FOLDER_ZIP" || remoteBook.format.equals("ZIP", true) -> ".zip"
            remoteBook.format.equals("PDF", true) -> ".pdf"
            remoteBook.format.equals("DOCX", true) -> ".docx"
            remoteBook.format.equals("MARKDOWN", true) -> ".md"
            else -> ".txt"
        }
        val tempFile = File(tempDir, "${UUID.randomUUID()}$ext")
        return try {
            val computedSha = api.downloadBook(
                session = req.active,
                bookId = remoteBook.id,
                destFile = tempFile,
                deviceName = deviceName,
                onProgress = onDownloadProgress,
                onSessionUpdated = req::update
            )
            req.checkCurrent()
            val effectiveSha = verifiedDigest(computedSha, remoteBook.sha256)
            val initialProgress = remoteBook.progress?.let { rp ->
                JSONObject()
                    .put("chapterIndex", rp.chapterIndex)
                    .put("percent", rp.percent01())
                    .put("anchor", rp.anchor.take(120))
                    .put("scroll", rp.scrollBlock)
                    .put("offset", rp.scrollOffset)
                    .put("updatedAt", rp.updatedAt)
            }
            val staged = importer.stageDownloadedFile(
                downloadedFile = tempFile,
                displayName = remoteBook.fileName,
                preferredTitle = remoteBook.seriesTitle.ifBlank { remoteBook.title },
                remoteFormat = remoteBook.format,
                contentSha256 = effectiveSha,
                remoteBookId = remoteBook.id,
                preservePageLayout = preservePdfLayout
            )
            try {
                val targetSeriesKey = remoteBook.seriesKey.ifBlank { staged.parsedSeries.seriesKey }
                val existing = if (targetSeriesKey.isNotBlank()) {
                    repo.shelfBooks().filter { it.online == null }.firstOrNull { it.seriesKey == targetSeriesKey }
                } else null
                req.checkCurrent()
                if (existing != null) {
                    repo.appendSegment(existing.id, staged, initialProgress, req::checkCurrent).book
                } else {
                    repo.createBookFromSegment(
                        staged = staged,
                        customTitle = remoteBook.seriesTitle.ifBlank { null },
                        customSeriesKey = targetSeriesKey.ifBlank { null },
                        initialProgress = initialProgress,
                        beforeCommit = req::checkCurrent
                    )
                }
            } finally {
                staged.cleanup()
            }
        } finally {
            tempFile.delete()
        }
    }

    suspend fun syncRemoteSeries(
        series: RemoteSeries,
        preservePdfLayout: Boolean,
        onStatus: (String) -> Unit = {}
    ): SyncSeriesResult {
        val req = request() ?: error("请先在设置页登录电脑书库")
        val existingBook = repo.shelfBooks().filter { it.online == null }.firstOrNull {
            series.seriesKey.isNotBlank() && it.seriesKey == series.seriesKey
        }
        val knownShas = mutableSetOf<String>()
        if (existingBook != null) {
            existingBook.contentSha256?.takeIf { it.isNotBlank() }?.let { knownShas += it }
            existingBook.segments.mapNotNull { it.sha256.takeIf(String::isNotBlank) }.forEach { knownShas += it }
        }

        val orderedSegments = series.segments.sortedBy { it.segmentOrder }
        val toDownload = orderedSegments.filter { seg -> seg.sha256.isBlank() || seg.sha256 !in knownShas }
        if (toDownload.isEmpty() && existingBook != null) {
            return SyncSeriesResult(book = existingBook, downloadedCount = 0, stats = MergeStats())
        }

        val tempDir = File(context.cacheDir, "remote-downloads").apply { mkdirs() }
        var currentBook = existingBook
        var totalStats = MergeStats()
        var downloadedCount = 0

        for ((idx, seg) in toDownload.withIndex()) {
            onStatus("正在同步《${series.title}》(${idx + 1}/${toDownload.size})：${seg.segmentLabel.ifBlank { seg.title }}")
            val ext = when {
                seg.entryKind == "FOLDER_ZIP" || seg.format.equals("ZIP", true) -> ".zip"
                seg.format.equals("PDF", true) -> ".pdf"
                seg.format.equals("DOCX", true) -> ".docx"
                seg.format.equals("MARKDOWN", true) -> ".md"
                else -> ".txt"
            }
            val tempFile = File(tempDir, "${UUID.randomUUID()}$ext")
            try {
                val computedSha = api.downloadBook(
                    session = req.active,
                    bookId = seg.id,
                    destFile = tempFile,
                    deviceName = deviceName,
                    onSessionUpdated = req::update
                )
                req.checkCurrent()
                val effectiveSha = verifiedDigest(computedSha, seg.sha256)
                val staged = importer.stageDownloadedFile(
                    downloadedFile = tempFile,
                    displayName = seg.fileName,
                    preferredTitle = series.title,
                    remoteFormat = seg.format,
                    contentSha256 = effectiveSha,
                    remoteBookId = seg.id,
                    preservePageLayout = preservePdfLayout
                )
                try {
                    req.checkCurrent()
                    if (currentBook == null) {
                        currentBook = repo.createBookFromSegment(
                            staged = staged,
                            customTitle = series.title,
                            customSeriesKey = series.seriesKey,
                            beforeCommit = req::checkCurrent
                        )
                        totalStats = totalStats.copy(added = totalStats.added + staged.snapshot.chapters.size)
                    } else {
                        val res = repo.appendSegment(currentBook.id, staged, beforeCommit = req::checkCurrent)
                        currentBook = res.book
                        totalStats = MergeStats(
                            added = totalStats.added + res.stats.added,
                            updated = totalStats.updated + res.stats.updated,
                            skipped = totalStats.skipped + res.stats.skipped,
                            skippedBlank = totalStats.skippedBlank + res.stats.skippedBlank
                        )
                    }
                    downloadedCount++
                } finally {
                    staged.cleanup()
                }
            } finally {
                tempFile.delete()
            }
        }

        req.checkCurrent()
        val finalBook = currentBook ?: error("未找到可下载的分段")
        val rp = series.progress
        if (rp != null && rp.updatedAt > finalBook.progressUpdatedAt) {
            val resolvedIdx = resolveRemoteChapterIndex(finalBook, rp)
            req.checkCurrent()
            repo.saveProgress(
                bookId = finalBook.id,
                chapterIndex = resolvedIdx,
                percent = rp.percent01(),
                anchor = rp.anchor,
                scroll = rp.scrollBlock.coerceAtLeast(0),
                offset = rp.scrollOffset.coerceAtLeast(0),
                updatedAt = rp.updatedAt,
                fromSync = true, beforeCommit = req::checkCurrent
            )
            return SyncSeriesResult(
                book = repo.book(finalBook.id) ?: finalBook,
                downloadedCount = downloadedCount,
                stats = totalStats
            )
        }
        return SyncSeriesResult(book = finalBook, downloadedCount = downloadedCount, stats = totalStats)
    }

    private suspend fun applyRemoteProgressToMatchingBooks(remote: RemoteProgress, req: SyncRequest) {
        val matches = repo.shelfBooks().filter { it.online == null }.filter {
            it.seriesKey == remote.bookKey ||
                it.contentSha256 == remote.bookKey ||
                it.segments.any { seg -> seg.sha256 == remote.bookKey }
        }
        for (book in matches) {
            if (remote.updatedAt > book.progressUpdatedAt) {
                val resolvedIdx = resolveRemoteChapterIndex(book, remote)
                req.checkCurrent()
                repo.saveProgress(
                    bookId = book.id,
                    chapterIndex = resolvedIdx,
                    percent = remote.percent01(),
                    anchor = remote.anchor,
                    scroll = remote.scrollBlock.coerceAtLeast(0),
                    offset = remote.scrollOffset.coerceAtLeast(0),
                    updatedAt = remote.updatedAt,
                    fromSync = true, beforeCommit = req::checkCurrent
                )
            }
        }
    }

    private suspend fun applyRemoteSettingsOnMain(remote: RemoteSettings, req: SyncRequest) {
        withContext(Dispatchers.Main) {
            req.checkCurrent()
            settings.applyRemote(
                fontSize = remote.fontSize,
                lineSpacing = remote.lineSpacing.toFloat(),
                theme = wireThemeToMode(remote.theme),
                scrollMode = remote.readerMode.equals("scroll", ignoreCase = true),
                keepAwake = remote.keepAwake,
                firstLineIndent = remote.firstLineIndent,
                paragraphSpacingDp = remote.paragraphSpacing,
                horizontalMarginDp = remote.horizontalMargin,
                fontFamily = remote.fontFamily,
                accentColor = remote.accentColor,
                customBgColor = remote.customBgColor,
                customTextColor = remote.customTextColor,
                bgTexture = remote.bgTexture,
                bgApplyGlobal = remote.bgApplyGlobal,
                iconStyle = remote.iconStyle,
                buttonStyle = remote.buttonStyle,
                iconTintMode = remote.iconTintMode,
                customThemesJson = remote.customThemesJson,
                remoteUpdatedAt = remote.updatedAt
            )
        }
    }
}

/** A refresh belongs to the account and token that started this request. */
internal class SyncRequest(
    val epoch: Long,
    initial: SyncSession,
    private val generation: () -> Long,
    private val current: () -> SyncSession?,
    private val publish: (Long, SyncSession, SyncSession) -> Unit
) {
    var active = initial
        private set

    fun checkCurrent() {
        check(epoch == generation()) { "同步账号已变更，操作已停止" }
        check(current()?.refreshToken == active.refreshToken) { "登录凭据已更新，请重试" }
    }

    fun update(next: SyncSession) {
        checkCurrent()
        check(next.serverUrl == active.serverUrl && next.userId == active.userId) { "账号不匹配，请重新登录" }
        publish(epoch, next, active)
        active = next
    }
}
