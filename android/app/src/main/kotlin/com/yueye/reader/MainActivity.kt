package com.yueye.reader

import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import android.app.UiModeManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.core.graphics.drawable.toDrawable
import androidx.core.graphics.toColorInt
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import coil.Coil
import coil.decode.SvgDecoder
import com.yueye.reader.tts.ReaderTtsService
import com.yueye.reader.ui.AppearanceInput
import com.yueye.reader.ui.ThemeEngine
import com.yueye.reader.ui.ThemeMode
import com.yueye.reader.ui.YueyeApp
import java.util.concurrent.atomic.AtomicLong

class VolumeKeyDispatcher {
    var handler: ((isVolumeDown: Boolean) -> Boolean)? = null
}

val LocalVolumeKeyDispatcher = staticCompositionLocalOf<VolumeKeyDispatcher?> { null }

enum class ExternalImportMode {
    VIEW_AND_OPEN,
    SEND_IMPORT
}

data class ExternalImportRequest(
    val id: Long,
    val uriStrings: List<String>,
    val mode: ExternalImportMode
)

private val externalImportRequestSeq = AtomicLong(1L)

/**
 * 纯 Kotlin 外部导入 Intent 解析函数（可 JVM 直接单测）：
 * 支持 ACTION_VIEW（单文件导入并直达阅读）、ACTION_SEND 与 ACTION_SEND_MULTIPLE（单/多文件导入落架），
 * 自动合并 data / EXTRA_STREAM / ClipData 并去重，过滤空白或非 content/file 协议 URI。
 */
fun extractExternalImportRequest(
    action: String?,
    dataUri: String?,
    streamUri: String? = null,
    multipleStreamUris: List<String> = emptyList(),
    clipDataUris: List<String> = emptyList(),
    requestId: Long = externalImportRequestSeq.getAndIncrement()
): ExternalImportRequest? {
    fun normalizeUri(raw: String?): String? {
        val clean = raw?.trim().orEmpty()
        if (clean.isEmpty()) return null
        val lower = clean.lowercase()
        return if (lower.startsWith("content://") || lower.startsWith("file://")) clean else null
    }

    val collected = LinkedHashSet<String>()
    val mode = when (action) {
        Intent.ACTION_VIEW -> {
            normalizeUri(dataUri)?.let { collected += it }
            clipDataUris.forEach { normalizeUri(it)?.let { u -> collected += u } }
            ExternalImportMode.VIEW_AND_OPEN
        }
        Intent.ACTION_SEND -> {
            normalizeUri(streamUri)?.let { collected += it }
            normalizeUri(dataUri)?.let { collected += it }
            clipDataUris.forEach { normalizeUri(it)?.let { u -> collected += u } }
            ExternalImportMode.SEND_IMPORT
        }
        Intent.ACTION_SEND_MULTIPLE -> {
            multipleStreamUris.forEach { normalizeUri(it)?.let { u -> collected += u } }
            clipDataUris.forEach { normalizeUri(it)?.let { u -> collected += u } }
            ExternalImportMode.SEND_IMPORT
        }
        else -> return null
    }
    if (collected.isEmpty()) return null
    return ExternalImportRequest(
        id = requestId,
        uriStrings = collected.toList(),
        mode = mode
    )
}

@Suppress("DEPRECATION")
private fun parseExternalIntent(intent: Intent?): ExternalImportRequest? {
    if (intent == null) return null
    val action = intent.action
    val dataUri = intent.dataString
    val streamUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)?.toString()
    } else {
        (intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))?.toString()
    }
    val multiStreams = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
            ?.mapNotNull { it?.toString() }
            .orEmpty()
    } else {
        intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
            ?.mapNotNull { it?.toString() }
            .orEmpty()
    }
    val clipUris = buildList {
        val clip = intent.clipData
        if (clip != null) {
            for (i in 0 until clip.itemCount) {
                clip.getItemAt(i)?.uri?.toString()?.let { add(it) }
            }
        }
    }
    return extractExternalImportRequest(
        action = action,
        dataUri = dataUri,
        streamUri = streamUri,
        multipleStreamUris = multiStreams,
        clipDataUris = clipUris
    )
}

/**
 * 在 Android 12+（API 31+）上将应用级夜览模式持久化同步到系统 UiModeManager：
 * 即使系统整体处于浅色模式，只要用户在应用内选择墨砚/极夜黑等深色主题，
 * 下次冷启动时系统 Starting Window 也会直接加载 values-night/themes.xml（#121214），
 * 从第 0 毫秒杜绝冷启白闪。配合 MainActivity 的 configChanges="uiMode" 避免切换主题时重建页面。
 */
internal fun syncAppNightModeForColdStart(context: Context, isDark: Boolean) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    runCatching {
        val uiModeManager = context.getSystemService(UiModeManager::class.java) ?: return
        val desired = if (isDark) UiModeManager.MODE_NIGHT_YES else UiModeManager.MODE_NIGHT_NO
        if (uiModeManager.nightMode != desired) {
            uiModeManager.setApplicationNightMode(desired)
        }
    }
}

class MainActivity : ComponentActivity() {
    private var updateCheck: kotlinx.coroutines.Job? = null
    override fun onStart() {
        super.onStart()
        updateCheck = lifecycleScope.launch { com.yueye.reader.online.Online.checkDue(applicationContext) }
    }
    override fun onStop() {
        updateCheck?.cancel()
        super.onStop()
    }
    private val volumeKeyDispatcher = VolumeKeyDispatcher()
    private var interceptedVolumeKeyCode: Int? = null
    private var pendingExternalImport by mutableStateOf<ExternalImportRequest?>(null)
    private var openTtsBookNonce by mutableIntStateOf(0)
    @Volatile
    private var composeFirstFrameReady = false

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        val createStartUptime = SystemClock.uptimeMillis()
        // 仅短暂兜底等待 Compose 首帧就绪（安全超时上限 <= 280ms），绝不卡死启动
        splashScreen.setKeepOnScreenCondition {
            !composeFirstFrameReady && (SystemClock.uptimeMillis() - createStartUptime) < 280L
        }

        val initialTheme = resolveSavedWindowPalette()
        splashScreen.setOnExitAnimationListener { provider ->
            provider.remove()
            applyEdgeToEdgeForPalette(initialTheme.first, initialTheme.second)
        }

        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            pendingExternalImport = parseExternalIntent(intent)
            if (intent?.getBooleanExtra(ReaderTtsService.EXTRA_OPEN_TTS_BOOK, false) == true) {
                openTtsBookNonce++
            }
        }
        syncAppNightModeForColdStart(this, initialTheme.first)
        applyEdgeToEdgeForPalette(initialTheme.first, initialTheme.second)

        Coil.setImageLoader(coil.ImageLoader.Builder(this).components { add(SvgDecoder.Factory()) }.build())
        setContent {
            CompositionLocalProvider(LocalVolumeKeyDispatcher provides volumeKeyDispatcher) {
                YueyeApp(
                    onFirstFrameReady = { composeFirstFrameReady = true },
                    externalImportRequest = pendingExternalImport,
                    onConsumeExternalImport = { id ->
                        if (pendingExternalImport?.id == id) {
                            pendingExternalImport = null
                        }
                    },
                    openTtsBookNonce = openTtsBookNonce
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        parseExternalIntent(intent)?.let { req ->
            pendingExternalImport = req
        }
        if (intent.getBooleanExtra(ReaderTtsService.EXTRA_OPEN_TTS_BOOK, false)) {
            openTtsBookNonce++
        }
    }

    /** 读取上次保存的主题，返回 Pair(isDark, backgroundColorInt)。 */
    private fun resolveSavedWindowPalette(): Pair<Boolean, Int> = runCatching {
        val prefs = applicationContext.getSharedPreferences("reader", Context.MODE_PRIVATE)
        val savedThemeName = prefs.getString("theme", "DAY") ?: "DAY"
        val mode = runCatching { ThemeMode.valueOf(savedThemeName) }
            .getOrElse { ThemeEngine.wireToThemeMode(savedThemeName) }
        val customBg = ThemeEngine.normalizeHex(prefs.getString("customBgColor", "")) ?: ""
        val bgApplyGlobal = prefs.getBoolean("bgApplyGlobal", true)
        val palette = ThemeEngine.resolvePalette(
            AppearanceInput(
                theme = mode,
                customBgColor = customBg,
                bgApplyGlobal = bgApplyGlobal
            ),
            forReader = false
        )
        palette.isDark to palette.hex.background.toColorInt()
    }.getOrDefault(false to Color.WHITE)

    /** 同步系统边到边明暗样式与窗口底色，彻底消除浅/深主题冷启白闪与深底黑字状态栏。 */
    private fun applyEdgeToEdgeForPalette(isDark: Boolean, bgInt: Int) {
        val barStyle = if (isDark) {
            SystemBarStyle.dark(Color.TRANSPARENT)
        } else {
            SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        }
        enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
        window.setBackgroundDrawable(bgInt.toDrawable())
        window.decorView.setBackgroundColor(bgInt)
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = !isDark
        controller.isAppearanceLightNavigationBars = !isDark
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            val handled = volumeKeyDispatcher.handler?.invoke(keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) == true
            if (handled) {
                interceptedVolumeKeyCode = keyCode
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        if ((keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) &&
            interceptedVolumeKeyCode == keyCode
        ) {
            interceptedVolumeKeyCode = null
            return true
        }
        return super.onKeyUp(keyCode, event)
    }
}
