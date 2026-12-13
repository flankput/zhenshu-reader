package com.yueye.reader.ui

import android.app.Activity
import android.graphics.Color as AndroidColor
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toDrawable
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.yueye.reader.ExternalImportRequest
import com.yueye.reader.data.Book
import com.yueye.reader.data.BookRepository
import com.yueye.reader.data.ImportRepository
import com.yueye.reader.sync.SyncCoordinator
import com.yueye.reader.syncAppNightModeForColdStart
import com.yueye.reader.tts.ReaderTtsManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

@Composable
fun YueyeApp(
    onFirstFrameReady: () -> Unit = {},
    externalImportRequest: ExternalImportRequest? = null,
    onConsumeExternalImport: (Long) -> Unit = {},
    openTtsBookNonce: Int = 0
) {
    val context = LocalContext.current
    val view = LocalView.current
    val repo = remember { BookRepository(context) }
    val importer = remember { ImportRepository(context, repo) }
    val settings = remember { ReaderSettings(context) }
    val sync = remember { SyncCoordinator(context, repo, importer, settings) }
    val scope = rememberCoroutineScope()
    var libraryVersion by remember { mutableIntStateOf(0) }
    var webResume by remember { mutableStateOf<String?>(null) }
    var readerWeb by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { com.yueye.reader.online.Online.revision.drop(1).collect { libraryVersion++ } }
    var readerBookId by rememberSaveable { mutableStateOf<String?>(null) }
    var readerSourceKey by rememberSaveable { mutableStateOf("") }
    var closeRequestNonce by remember { mutableIntStateOf(0) }
    var closeWasDeleted by remember { mutableStateOf(false) }
    var closePendingRefresh by remember { mutableStateOf(false) }
    var pendingLibraryRefresh by remember { mutableStateOf(false) }
    val exitSaveJobRef = remember { object { var job: Job? = null } }
    var inFlightExitSaveJob by remember { mutableStateOf<Job?>(null) }
    var books by remember { mutableStateOf<List<Book>>(emptyList()) }
    var booksLoaded by remember { mutableStateOf(false) }
    LaunchedEffect(libraryVersion) {
        books = repo.shelfBooks()
        booksLoaded = true
        pendingLibraryRefresh = false
    }
    // 后台听书跨章/暂停/停止落盘进度后，若当前停留在书架页则刷新内存书单缓存，避免重进时沿用旧进度快照
    LaunchedEffect(Unit) {
        ReaderTtsManager.progressRevision
            .drop(1)
            .collect {
                if (readerBookId == null) {
                    libraryVersion++
                }
            }
    }

    val boundsRegistry = remember { BookBoundsRegistry() }
    val isInReader = readerBookId != null || readerWeb != null
    val libraryPalette = settings.palette(forReader = false)
    val readerPalette = settings.palette(forReader = true)
    val activePalette = if (isInReader) readerPalette else libraryPalette

    var animationsEnabled by remember(context) { mutableStateOf(areSystemAnimationsEnabled(context)) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                animationsEnabled = areSystemAnimationsEnabled(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 进程级冷启品牌幕与书架首帧微距入场门禁：
    // 无条件先消费门禁，防止进程重建恢复进阅读器后在退出旋屏时误补播冷启品牌幕
    var showColdBrand by remember {
        val allowed = ColdLaunchMotionGate.consumeColdLaunchBrand(animationsEnabled)
        mutableStateOf(readerBookId == null && allowed)
    }
    val playShelfEntrance = remember {
        val allowed = ColdLaunchMotionGate.consumeShelfEntrance(animationsEnabled)
        readerBookId == null && allowed
    }
    var shelfPrepareRequested by remember { mutableStateOf(!showColdBrand) }
    var shelfMounted by remember { mutableStateOf(!showColdBrand) }
    var shelfEntranceRevealed by remember { mutableStateOf(!showColdBrand) }

    // 冷启品牌幕展页静定后再单次挂载主书架（booksLoaded 就绪 + ≤120ms 超时兜底），
    // 消除 @+0ms 抢跑与 @+131ms 书库首轮加载打断展页动效。
    LaunchedEffect(shelfPrepareRequested, booksLoaded) {
        if (!shelfPrepareRequested || shelfMounted) return@LaunchedEffect
        if (booksLoaded) {
            shelfMounted = true
        } else {
            delay(120)
            shelfMounted = true
        }
    }

    // Android 12+ 持久化同步应用夜览模式至系统 UiModeManager（随书库主题变化），
    // 确保下次冷启即使在浅色系统下也能直接以深色 Starting Window 启动，零白闪
    if (!view.isInEditMode) {
        LaunchedEffect(libraryPalette.isDark, context) {
            syncAppNightModeForColdStart(context, libraryPalette.isDark)
        }
    }

    // 若由外部文件打开/分享直达：立即跳过冷启品牌幕并优雅退出阅读器（若正在阅读）以承接装订导入
    LaunchedEffect(externalImportRequest?.id, readerBookId) {
        if (externalImportRequest != null) {
            if (showColdBrand) {
                shelfPrepareRequested = true
                shelfMounted = true
                shelfEntranceRevealed = true
                showColdBrand = false
            }
            if (readerBookId != null) {
                closePendingRefresh = true
                closeWasDeleted = false
                closeRequestNonce++
            }
        }
    }

    // 通知栏点击直达正在听书的书籍（避免先落在书架再二次点进）
    LaunchedEffect(openTtsBookNonce) {
        if (openTtsBookNonce <= 0) return@LaunchedEffect
        val tts = ReaderTtsManager.state.value
        val targetId = tts.bookId
        if (tts.active && !targetId.isNullOrBlank() && readerBookId == null && readerWeb == null && !tts.isWebSession) {
            if (showColdBrand) {
                shelfPrepareRequested = true
                shelfMounted = true
                shelfEntranceRevealed = true
                showColdBrand = false
            }
            readerSourceKey = targetId
            readerBookId = targetId
        }
    }

    // 通知系统 SplashScreen Compose 首帧已就绪
    LaunchedEffect(Unit) {
        withFrameNanos { }
        onFirstFrameReady()
    }

    // 动态适配系统状态栏/导航栏明暗图标及窗口底色，消除深浅主题切换闪白与深底黑字
    if (!view.isInEditMode) {
        LaunchedEffect(activePalette.isDark, activePalette.background, view) {
            val activity = context as? ComponentActivity
            val window = (context as? Activity)?.window
            if (activity != null) {
                val barStyle = if (activePalette.isDark) {
                    SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                } else {
                    SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                }
                activity.enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
            }
            if (window != null) {
                val bgArgb = activePalette.background.toArgb()
                window.setBackgroundDrawable(bgArgb.toDrawable())
                window.decorView.setBackgroundColor(bgArgb)
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !activePalette.isDark
                controller.isAppearanceLightNavigationBars = !activePalette.isDark
            }
        }
    }

    val colorScheme = remember(activePalette) {
        if (activePalette.isDark) {
            darkColorScheme(
                primary = activePalette.accent,
                onPrimary = activePalette.onAccent,
                primaryContainer = activePalette.accentSoft,
                onPrimaryContainer = activePalette.text,
                secondary = activePalette.accent,
                onSecondary = activePalette.onAccent,
                secondaryContainer = activePalette.accentSoft,
                onSecondaryContainer = activePalette.accent,
                background = activePalette.background,
                onBackground = activePalette.text,
                surface = activePalette.surface,
                onSurface = activePalette.text,
                surfaceVariant = activePalette.surface,
                onSurfaceVariant = activePalette.secondary,
                inverseSurface = activePalette.text,
                inverseOnSurface = activePalette.background,
                inversePrimary = activePalette.accent,
                outline = activePalette.line,
                outlineVariant = activePalette.line,
                error = activePalette.danger,
                errorContainer = activePalette.dangerSoft,
                onErrorContainer = activePalette.danger
            )
        } else {
            lightColorScheme(
                primary = activePalette.accent,
                onPrimary = activePalette.onAccent,
                primaryContainer = activePalette.accentSoft,
                onPrimaryContainer = activePalette.text,
                secondary = activePalette.accent,
                onSecondary = activePalette.onAccent,
                secondaryContainer = activePalette.accentSoft,
                onSecondaryContainer = activePalette.accent,
                background = activePalette.background,
                onBackground = activePalette.text,
                surface = activePalette.surface,
                onSurface = activePalette.text,
                surfaceVariant = activePalette.surface,
                onSurfaceVariant = activePalette.secondary,
                inverseSurface = activePalette.text,
                inverseOnSurface = activePalette.background,
                inversePrimary = activePalette.accent,
                outline = activePalette.line,
                outlineVariant = activePalette.line,
                error = activePalette.danger,
                errorContainer = activePalette.dangerSoft,
                onErrorContainer = activePalette.danger
            )
        }
    }

    val shapes = remember(settings.buttonStyle) {
        when (settings.buttonStyle) {
            ButtonStyle.SOFT -> Shapes(
                small = RoundedCornerShape(8.dp),
                medium = RoundedCornerShape(14.dp),
                large = RoundedCornerShape(18.dp)
            )
            ButtonStyle.PILL -> Shapes(
                small = RoundedCornerShape(999.dp),
                medium = RoundedCornerShape(20.dp),
                large = RoundedCornerShape(24.dp)
            )
            ButtonStyle.MINIMAL -> Shapes(
                small = RoundedCornerShape(4.dp),
                medium = RoundedCornerShape(6.dp),
                large = RoundedCornerShape(8.dp)
            )
        }
    }

    val styleState = remember(settings.iconStyle, settings.buttonStyle, settings.iconTintMode, activePalette) {
        AppearanceStyleState(
            iconStyle = settings.iconStyle,
            buttonStyle = settings.buttonStyle,
            iconTintMode = settings.iconTintMode,
            palette = activePalette
        )
    }

    val activeBook = remember(books, readerBookId) {
        readerBookId?.let { id -> books.firstOrNull { it.id == id } }
    }

    CompositionLocalProvider(
        LocalAppearanceStyle provides styleState,
        LocalAnimationsEnabled provides animationsEnabled,
        LocalBookBoundsRegistry provides boundsRegistry
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            shapes = shapes
        ) {
            Surface(color = activePalette.background) {
                Box(Modifier.fillMaxSize()) {
                    if (shelfMounted) {
                        BookTransitionHost(
                            activeBookId = readerBookId,
                            activeSourceKey = readerSourceKey.ifBlank { readerBookId.orEmpty() },
                            activeBook = activeBook,
                            readerPalette = readerPalette,
                            libraryPalette = libraryPalette,
                            closeRequestNonce = closeRequestNonce,
                            closeWasDeleted = closeWasDeleted,
                            onCloseAnimationFinished = {
                                val shouldRefresh = closePendingRefresh
                                val saveJob = exitSaveJobRef.job
                                exitSaveJobRef.job = null
                                readerBookId = null
                                readerSourceKey = ""
                                closeWasDeleted = false
                                closePendingRefresh = false
                                if (shouldRefresh) {
                                    pendingLibraryRefresh = true
                                    if (saveJob != null && saveJob.isActive) {
                                        inFlightExitSaveJob = saveJob
                                    }
                                    scope.launch {
                                        try {
                                            runCatching { saveJob?.join() }
                                        } finally {
                                            if (inFlightExitSaveJob === saveJob) {
                                                inFlightExitSaveJob = null
                                            }
                                        }
                                        libraryVersion++
                                    }
                                }
                            },
                            boundsRegistry = boundsRegistry,
                            libraryContent = {
                                LibraryScreen(
                                    books = books,
                                    repo = repo,
                                    settings = settings,
                                    sync = sync,
                                    onOpen = { id, sourceKey ->
                                        if (id.startsWith("history:") || books.any { it.id == id && it.online?.rendered == true }) {
                                            webResume = id.removePrefix("history:")
                                            readerWeb = books.firstOrNull { it.id == id }?.online?.origin ?: "about:blank"
                                        } else if (readerBookId == null) {
                                            readerSourceKey = sourceKey
                                            readerBookId = id
                                        }
                                    },
                                    onChanged = { libraryVersion++ },
                                    importer = importer,
                                    playColdEntrance = playShelfEntrance,
                                    coldEntranceRevealed = shelfEntranceRevealed,
                                    externalImportRequest = if (readerBookId == null) externalImportRequest else null,
                                    onConsumeExternalImport = onConsumeExternalImport
                                )
                            },
                            readerContent = { bookId, isOpeningTransition, isClosingTransition ->
                                ReaderScreen(
                                    onOpenWeb = { readerWeb = it },
                                    bookId = bookId,
                                    repo = repo,
                                    settings = settings,
                                    sync = sync,
                                    readerMode = settings.scrollMode,
                                    onModeChange = settings::updateScrollMode,
                                    onBack = {
                                        // 0ms 启动合书，后台并发保存进度，合书落位后等待保存结束再刷新排序
                                        closePendingRefresh = true
                                        closeWasDeleted = false
                                        closeRequestNonce++
                                    },
                                    onDeleted = {
                                        exitSaveJobRef.job = null
                                        libraryVersion++
                                        closePendingRefresh = false
                                        closeWasDeleted = true
                                        closeRequestNonce++
                                    },
                                    initialBook = if (pendingLibraryRefresh || ReaderTtsManager.pendingPersistJob?.isActive == true) null else activeBook,
                                    isOpeningTransition = isOpeningTransition,
                                    isClosingTransition = isClosingTransition,
                                    pendingExitSaveJob = inFlightExitSaveJob,
                                    onRegisterExitSaveJob = { job -> exitSaveJobRef.job = job },
                                    onBookModified = { libraryVersion++ }
                                )
                            }
                        )
                    }

                    readerWeb?.let { url ->
                        WebSiteBrowserScreen(url, "", readerPalette.toReaderColors(), { readerWeb = null; webResume = null; libraryVersion++ }, resumeId = webResume, sharedSettings = settings,
                            onBookmarkCurrentPage = { title, link, done ->
                                scope.launch {
                                    runCatching { com.yueye.reader.data.WebSiteRepository(context).add(title, link) }
                                        .onSuccess { done("已收藏") }.onFailure { done(it.message ?: "收藏失败") }
                                }
                            })
                    }
                    // 1.6.3 冷启极短书脊展页品牌幕（仅进程首次冷启且开启动效时显示，播完自动卸载）
                    if (showColdBrand) {
                        ColdLaunchBrandOverlay(
                            palette = libraryPalette,
                            shelfPrepared = shelfMounted,
                            onPrepareShelf = { shelfPrepareRequested = true },
                            onRevealStart = { shelfEntranceRevealed = true },
                            onFinished = {
                                shelfPrepareRequested = true
                                shelfMounted = true
                                shelfEntranceRevealed = true
                                showColdBrand = false
                            }
                        )
                    }
                }
            }
        }
    }
}
