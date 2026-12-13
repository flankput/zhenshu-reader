package com.yueye.reader.ui

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Environment
import android.os.Message
import androidx.core.net.toUri
import androidx.core.content.edit
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.yueye.reader.data.WebNavigationDecision
import com.yueye.reader.data.classifyWebNavigationUrl
import com.yueye.reader.data.extractContentDispositionFileName
import com.yueye.reader.data.extractDisplayHost
import com.yueye.reader.data.sanitizeDownloadFileName
import kotlinx.coroutines.delay
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

// 只请求 WebView 刷新自身的持久 Cookie，不读取内容或延长会话有效期。
private fun flushSiteCookies() {
    java.util.concurrent.ForkJoinPool.commonPool().execute {
        runCatching { CookieManager.getInstance().flush() }
    }
}

/**
 * App 内置找书浏览器（防流氓外跳、防自动弹窗、下载直存系统「下载（Download）」目录）。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebSiteBrowserScreen(
    initialUrl: String,
    initialTitle: String,
    colors: ReaderColors,
    onBack: () -> Unit,
    resumeId: String? = null,
    sharedSettings: ReaderSettings? = null,
    favoriteHosts: Set<String> = emptySet(),
    onRecognize: ((String, Boolean) -> Unit)? = null,
    onBookmarkCurrentPage: (title: String, url: String, onResult: (String) -> Unit) -> Unit
) {
    val context = LocalContext.current
    val reading = remember { WebSession(context, resumeId, sharedSettings ?: ReaderSettings(context)) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    val permissions = remember { context.getSharedPreferences("web-reading", 0) }
    var currentUrl by remember(initialUrl) { mutableStateOf(initialUrl) }
    var pageTitle by remember(initialTitle, initialUrl) {
        mutableStateOf(initialTitle.ifBlank { extractDisplayHost(initialUrl) })
    }
    var loadProgress by remember { mutableIntStateOf(0) }
    var isLoading by remember { mutableStateOf(true) }
    var failure by remember { mutableStateOf<String?>(null) }
    fun reloadPage() {
        failure = null
        webViewRef?.reload()
    }
    var navigation by remember { mutableIntStateOf(0) }
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    LaunchedEffect(Unit) { focus.clearFocus(force = true) }
    LaunchedEffect(navigation, isLoading) {
        if (isLoading) {
            delay(25_000)
            if (isLoading) {
                failure = "网页加载超时，请检查网络后重试"
                isLoading = false
                webViewRef?.stopLoading()
            }
        }
    }
    var canGoBack by remember { mutableStateOf(false) }
    var canGoForward by remember { mutableStateOf(false) }
    var blockedPopupCount by remember { mutableIntStateOf(0) }
    var pendingExternalUrl by remember { mutableStateOf<String?>(null) }
    var embeddedDownloadHintUrl by remember { mutableStateOf<String?>(null) }
    var menuExpanded by remember { mutableStateOf(false) }
    var toastMessage by remember { mutableStateOf<String?>(null) }
    val pendingChildWebViews = remember { mutableListOf<WebView>() }

    LaunchedEffect(toastMessage) {
        if (toastMessage != null) {
            delay(3600)
            toastMessage = null
        }
    }

    fun openExternalUrl(rawUrl: String) {
        val target = rawUrl.trim()
        if (target.isEmpty()) return
        runCatching {
            val intent = if (target.startsWith("intent:", ignoreCase = true)) {
                Intent.parseUri(target, Intent.URI_INTENT_SCHEME).apply {
                    addCategory(Intent.CATEGORY_BROWSABLE)
                    component = null
                    selector = null
                }
            } else {
                Intent(Intent.ACTION_VIEW, Uri.parse(target))
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }.onFailure {
            toastMessage = "未能找到可打开该链接的外部应用"
        }
    }

    fun enqueueSystemDownload(
        url: String,
        userAgent: String?,
        contentDisposition: String?,
        mimetype: String?
    ) {
        val lower = url.trim().lowercase()
        if (lower.startsWith("blob:") || lower.startsWith("data:")) {
            embeddedDownloadHintUrl = currentUrl.ifBlank { initialUrl }
            return
        }
        if (classifyWebNavigationUrl(url) != WebNavigationDecision.ALLOW_IN_WEBVIEW) {
            toastMessage = "不支持该协议直链下载，请在系统浏览器中尝试"
            return
        }
        val guessed = extractContentDispositionFileName(contentDisposition)
            ?: runCatching {
                URLUtil.guessFileName(url, contentDisposition, mimetype)
            }.getOrDefault("download.bin")
        val safeName = sanitizeDownloadFileName(guessed)
        runCatching {
            val req = DownloadManager.Request(Uri.parse(url)).apply {
                setTitle(safeName)
                setDescription("正在下载至手机「下载」目录")
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, safeName)
                if (!mimetype.isNullOrBlank()) {
                    setMimeType(mimetype)
                }
            }
            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            dm.enqueue(req)
            toastMessage = "已开始下载至手机「下载」目录：《$safeName》"
        }.onFailure { err ->
            toastMessage = "发起系统下载失败（${err.message ?: "请重试"}），可点击外部浏览器下载"
        }
    }

    BackHandler {
        val wv = webViewRef
        if (wv != null && wv.canGoBack()) {
            wv.goBack()
        } else {
            onBack()
        }
    }

    var pendingDownload by remember { mutableStateOf<(() -> Unit)?>(null) }
    pendingDownload?.let { action ->
        AlertDialog(onDismissRequest = { pendingDownload = null }, title = { Text("另存到公共下载目录？") },
            text = { Text("网页提供的文件未经过书籍校验。仅下载可信来源的文件。") },
            confirmButton = { TextButton(onClick = { pendingDownload = null; action() }) { Text("下载") } },
            dismissButton = { TextButton(onClick = { pendingDownload = null }) { Text("取消") } })
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) flushSiteCookies()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    DisposableEffect(Unit) {
        com.yueye.reader.online.Online.sessionChanged()
        onDispose {
            flushSiteCookies()
            com.yueye.reader.online.Online.sessionChanged()
            pendingChildWebViews.forEach { child ->
                runCatching {
                    child.stopLoading()
                    child.loadUrl("about:blank")
                    child.removeAllViews()
                    child.destroy()
                }
            }
            pendingChildWebViews.clear()
            webViewRef?.let { wv ->
                runCatching {
                    wv.stopLoading()
                    wv.webChromeClient = null
                    wv.webViewClient = WebViewClient()
                    wv.clearHistory()
                    wv.removeAllViews()
                    wv.destroy()
                }
            }
            webViewRef = null
        }
    }

    val displayHost = remember(currentUrl) { extractDisplayHost(currentUrl) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .background(colors.background)
    ) {
        // 顶栏（显式 colors.background + statusBarsPadding，杜绝 M3 紫偏）
        Surface(
            color = colors.background,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.fillMaxWidth().statusBarsPadding()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 54.dp)
                        .padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        AppIcon(AppIconToken.CLOSE, contentDescription = "关闭内置浏览器", tint = colors.text)
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 4.dp),
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = pageTitle.ifBlank { displayHost.ifBlank { "内置浏览器" } },
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = displayHost.ifBlank { currentUrl },
                                fontSize = 11.sp,
                                color = colors.secondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (blockedPopupCount > 0) {
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = colors.accent.copy(alpha = 0.14f),
                                    border = BorderStroke(0.75.dp, colors.accent.copy(alpha = 0.35f))
                                ) {
                                    Text(
                                        text = "已拦截 $blockedPopupCount",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = colors.accent,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                    )
                                }
                            }
                        }
                    }
                    Box {
                        IconButton(onClick = { menuExpanded = true }) {
                            AppIcon(AppIconToken.MORE_VERT, contentDescription = "浏览器菜单", tint = colors.text)
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                            containerColor = colors.surface
                        ) {
                            DropdownMenuItem(text = { Text("自定义正文与翻章规则") }, onClick = {
                                menuExpanded = false
                                reading.edit = true
                            })
                            DropdownMenuItem(text = { Text(if (reading.privateMode) "关闭本站无痕阅读" else "本站默认无痕阅读") }, onClick = {
                                menuExpanded = false
                                reading.privacy(!reading.privateMode)
                                toastMessage = "无痕仅限枕书阅读记录，网站仍可能记录访问"
                            })
                            DropdownMenuItem(text = { Text("本站阅读偏好") }, onClick = {
                                menuExpanded = false
                                reading.preference = true
                            })
                            if (onRecognize != null && favoriteHosts.any { it.equals(displayHost, true) }) {
                                if (com.yueye.reader.online.Sites.supports(currentUrl)) {
                                    DropdownMenuItem(text = { Text("从目录识别整书") }, onClick = {
                                        menuExpanded = false; onRecognize(currentUrl, true)
                                    })
                                }
                            }
                            val thirdKey = "third:" + currentUrl.toUri().host
                            val third = permissions.getBoolean(thirdKey, false)
                            DropdownMenuItem(text = { Text(if (third) "本站停用第三方 Cookie" else "本站允许第三方 Cookie（跨站登录）") }, onClick = {
                                menuExpanded = false
                                permissions.edit { putBoolean(thirdKey, !third) }
                                webViewRef?.let { CookieManager.getInstance().setAcceptThirdPartyCookies(it, !third) }
                                reloadPage()
                            })
                            DropdownMenuItem(
                                text = { Text("刷新页面", color = colors.text) },
                                leadingIcon = { AppIcon(AppIconToken.REFRESH, null, size = 18.dp, tint = colors.text) },
                                onClick = {
                                    menuExpanded = false
                                    reloadPage()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("复制当前链接", color = colors.text) },
                                leadingIcon = { AppIcon(AppIconToken.COPY, null, size = 18.dp, tint = colors.text) },
                                onClick = {
                                    menuExpanded = false
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    cm?.setPrimaryClip(ClipData.newPlainText("网页链接", currentUrl))
                                    toastMessage = "已复制当前链接"
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("收藏当前页到常用网站", color = colors.text) },
                                leadingIcon = { AppIcon(AppIconToken.BOOKMARK, null, size = 18.dp, tint = colors.accent) },
                                onClick = {
                                    menuExpanded = false
                                    onBookmarkCurrentPage(pageTitle, currentUrl) { resultMsg ->
                                        toastMessage = resultMsg
                                    }
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("在外部浏览器打开", color = colors.text) },
                                leadingIcon = { AppIcon(AppIconToken.OPEN_IN_NEW, null, size = 18.dp, tint = colors.text) },
                                onClick = {
                                    menuExpanded = false
                                    openExternalUrl(currentUrl)
                                }
                            )
                        }
                    }
                }
                if (isLoading && loadProgress in 1..99) {
                    LinearProgressIndicator(
                        progress = { loadProgress / 100f },
                        modifier = Modifier.fillMaxWidth().height(2.dp),
                        color = colors.accent,
                        trackColor = colors.line
                    )
                } else {
                    HorizontalDivider(thickness = 1.dp, color = colors.line)
                }
            }
        }

        // WebView 内容区 + 底部确认条/提示条
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
                        settings.apply {
                            javaScriptEnabled = true
                            cacheMode = WebSettings.LOAD_NO_CACHE
                            domStorageEnabled = true
                            loadWithOverviewMode = true
                            useWideViewPort = true
                            builtInZoomControls = true
                            displayZoomControls = false
                            setSupportMultipleWindows(true)
                            javaScriptCanOpenWindowsAutomatically = false
                            allowFileAccess = false
                            allowContentAccess = false
                            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        }
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                val url = request?.url?.toString().orEmpty()
                                val lower = url.trim().lowercase()
                                if (request?.isForMainFrame == false && lower == "about:blank") {
                                    return false
                                }
                                if (lower.startsWith("blob:") || lower.startsWith("data:")) {
                                    embeddedDownloadHintUrl = currentUrl.ifBlank { initialUrl }
                                    return true
                                }
                                return when (classifyWebNavigationUrl(url)) {
                                    WebNavigationDecision.ALLOW_IN_WEBVIEW -> false
                                    WebNavigationDecision.BLOCK_EXTERNAL_SCHEME -> {
                                        if (request?.hasGesture() == true && request.isForMainFrame && !lower.startsWith("intent:")) pendingExternalUrl = url
                                        blockedPopupCount++
                                        true
                                    }
                                    WebNavigationDecision.BLOCK_UNSAFE -> {
                                        blockedPopupCount++
                                        true
                                    }
                                }
                            }

                            override fun onReceivedError(view: WebView, request: WebResourceRequest,
                                                         error: android.webkit.WebResourceError) {
                                if (!request.isForMainFrame) return
                                isLoading = false
                                currentUrl = request.url.toString()
                                failure = when (error.errorCode) {
                                    ERROR_FAILED_SSL_HANDSHAKE -> "安全连接失败，请检查网站证书"
                                    ERROR_TIMEOUT -> "网页加载超时"
                                    else -> "网页加载失败，请检查网络或网址"
                                }
                            }

                            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest,
                                                             response: android.webkit.WebResourceResponse) {
                                if (request.isForMainFrame) {
                                    isLoading = false
                                    currentUrl = request.url.toString()
                                    failure = "网站返回错误（HTTP ${response.statusCode}）"
                                }
                            }

                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                super.onPageStarted(view, url, favicon)
                                if (!url.isNullOrBlank() && url != "about:blank") {
                                    view?.let { browser ->
                                        CookieManager.getInstance().setAcceptThirdPartyCookies(browser,
                                            permissions.getBoolean("third:" + url.toUri().host, false))
                                    }
                                    // 部分 WebView 会先回调 HTTP 错误，再通知同一地址开始加载。
                                    if (currentUrl != url) failure = null
                                    currentUrl = url
                                }
                                loadProgress = 0
                                navigation++
                                isLoading = failure == null
                                canGoBack = view?.canGoBack() == true
                                canGoForward = view?.canGoForward() == true
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                if (!url.isNullOrBlank() && url != "about:blank") {
                                    currentUrl = url
                                    flushSiteCookies()
                                }
                                isLoading = false
                                loadProgress = 100
                                canGoBack = view?.canGoBack() == true
                                canGoForward = view?.canGoForward() == true
                            }
                        }
                        webChromeClient = object : WebChromeClient() {
                            override fun onReceivedTitle(view: WebView?, title: String?) {
                                super.onReceivedTitle(view, title)
                                if (!title.isNullOrBlank() && title != "about:blank") {
                                    pageTitle = title.trim()
                                }
                            }

                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                super.onProgressChanged(view, newProgress)
                                loadProgress = newProgress.coerceIn(0, 100)
                            }

                            override fun onCreateWindow(
                                view: WebView?,
                                isDialog: Boolean,
                                isUserGesture: Boolean,
                                resultMsg: Message?
                            ): Boolean {
                                // 非用户主动手势触发的广告弹窗一律拦截并计数
                                if (!isUserGesture || view == null || resultMsg == null) {
                                    blockedPopupCount++
                                    return false
                                }
                                val transport = resultMsg.obj as? WebView.WebViewTransport ?: run {
                                    blockedPopupCount++
                                    return false
                                }
                                val temp = WebView(view.context)
                                temp.settings.apply {
                                    javaScriptEnabled = false
                                    allowFileAccess = false
                                    allowContentAccess = false
                                }
                                var handled = false
                                fun forwardTargetAndDispose(target: String) {
                                    if (handled) return
                                    val cleanTarget = target.trim()
                                    if (cleanTarget.isEmpty() || cleanTarget.equals("about:blank", ignoreCase = true)) return
                                    handled = true
                                    // 严禁在 Chromium shouldOverrideUrlLoading / onPageStarted 原生回调栈内同步调用
                                    // temp.loadUrl("about:blank") 或 temp.destroy()，否则触发 AwContents/NavigationController SIGTRAP 崩溃；
                                    // 必须 post 到下一帧主线程安全转发并在回调栈退出后销毁临时 WebView。
                                    view.post {
                                        if (!pendingChildWebViews.remove(temp)) return@post
                                        val lower = cleanTarget.lowercase()
                                        if (lower.startsWith("blob:") || lower.startsWith("data:")) {
                                            embeddedDownloadHintUrl = currentUrl.ifBlank { initialUrl }
                                        } else {
                                            when (classifyWebNavigationUrl(cleanTarget)) {
                                                WebNavigationDecision.ALLOW_IN_WEBVIEW -> {
                                                    if (webViewRef === view) {
                                                        view.loadUrl(cleanTarget)
                                                    }
                                                }
                                                WebNavigationDecision.BLOCK_EXTERNAL_SCHEME -> {
                                                    if (!lower.startsWith("intent:")) pendingExternalUrl = cleanTarget
                                                    blockedPopupCount++
                                                }
                                                WebNavigationDecision.BLOCK_UNSAFE -> blockedPopupCount++
                                            }
                                        }
                                        runCatching {
                                            temp.webViewClient = WebViewClient()
                                            temp.stopLoading()
                                            temp.destroy()
                                        }
                                    }
                                }
                                temp.webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(
                                        child: WebView?,
                                        request: WebResourceRequest?
                                    ): Boolean {
                                        val target = request?.url?.toString().orEmpty()
                                        forwardTargetAndDispose(target)
                                        return true
                                    }

                                    override fun onPageStarted(child: WebView?, url: String?, favicon: Bitmap?) {
                                        if (!url.isNullOrBlank() && !url.equals("about:blank", ignoreCase = true)) {
                                            forwardTargetAndDispose(url)
                                        }
                                    }
                                }
                                pendingChildWebViews += temp
                                view.postDelayed({
                                    if (pendingChildWebViews.remove(temp)) temp.destroy()
                                }, 15000)
                                transport.webView = temp
                                resultMsg.sendToTarget()
                                return true
                            }
                        }
                        setDownloadListener { url, userAgent, contentDisposition, mimetype, _ ->
                            pendingDownload = { enqueueSystemDownload(url, userAgent, contentDisposition, mimetype) }
                        }
                        webViewRef = this
                        if (resumeId != null) { isLoading = false } else if (classifyWebNavigationUrl(initialUrl) == WebNavigationDecision.ALLOW_IN_WEBVIEW) {
                            loadUrl(initialUrl)
                        } else {
                            failure = "已拦截不安全的网址"
                            isLoading = false
                        }
                    }
                }
            )

            if (isLoading && loadProgress < 20 && failure == null) {
                CircularProgressIndicator(Modifier.align(Alignment.Center).size(32.dp),
                    color = colors.accent, strokeWidth = 2.dp)
            }
            failure?.let { reason ->
                Surface(Modifier.fillMaxSize(), color = colors.background) {
                    Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center) {
                        Text(reason, color = colors.text)
                        if (classifyWebNavigationUrl(currentUrl) == WebNavigationDecision.ALLOW_IN_WEBVIEW) {
                            TextButton(onClick = {
                                failure = null
                                isLoading = true
                                navigation++
                                webViewRef?.loadUrl(currentUrl)
                            }) { Text("重试", color = colors.accent) }
                        }
                    }
                }
            }

            // 底部浮层提示区：外跳拦截条 / 内嵌下载提示条 / 操作 Toast
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                toastMessage?.let { msg ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = colors.surface,
                        border = BorderStroke(1.dp, colors.accent.copy(alpha = 0.45f)),
                        shadowElevation = 4.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = msg,
                                fontSize = 12.5.sp,
                                color = colors.text,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = { toastMessage = null },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text("知道了", fontSize = 12.sp, color = colors.accent)
                            }
                        }
                    }
                }

                embeddedDownloadHintUrl?.let { fallbackUrl ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = colors.surface,
                        border = BorderStroke(1.dp, colors.line),
                        shadowElevation = 4.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "该网站使用浏览器内嵌下载，建议在系统浏览器中完成下载",
                                fontSize = 12.5.sp,
                                color = colors.text
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                TextButton(onClick = { embeddedDownloadHintUrl = null }) {
                                    Text("忽略", fontSize = 12.sp, color = colors.secondary)
                                }
                                TextButton(onClick = {
                                    embeddedDownloadHintUrl = null
                                    openExternalUrl(fallbackUrl)
                                }) {
                                    Text("外部浏览器打开", fontSize = 12.sp, color = colors.accent, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }

                pendingExternalUrl?.let { extUrl ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = colors.surface,
                        border = BorderStroke(1.dp, colors.line),
                        shadowElevation = 4.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "已拦截网页尝试打开外部应用",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.text
                            )
                            Text(
                                text = extUrl,
                                fontSize = 11.sp,
                                color = colors.secondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                TextButton(onClick = { pendingExternalUrl = null }) {
                                    Text("忽略", fontSize = 12.sp, color = colors.secondary)
                                }
                                TextButton(onClick = {
                                    val target = extUrl
                                    pendingExternalUrl = null
                                    openExternalUrl(target)
                                }) {
                                    Text("仍要打开", fontSize = 12.sp, color = colors.accent, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            }
        }

        // 底栏（显式 colors.surface + navigationBarsPadding）
        Surface(
            color = colors.surface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
                HorizontalDivider(thickness = 1.dp, color = colors.line)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = { reading.scan++ }) {
                        Text(if (reading.privateMode) "无痕读" else "阅读",color=colors.accent)
                    }
                    IconButton(
                        enabled = canGoBack,
                        onClick = { webViewRef?.goBack() }
                    ) {
                        AppIcon(
                            AppIconToken.ARROW_BACK,
                            contentDescription = "后退",
                            tint = if (canGoBack) colors.text else colors.secondary.copy(alpha = 0.35f)
                        )
                    }
                    IconButton(
                        enabled = canGoForward,
                        onClick = { webViewRef?.goForward() }
                    ) {
                        AppIcon(
                            AppIconToken.ARROW_FORWARD,
                            contentDescription = "前进",
                            tint = if (canGoForward) colors.text else colors.secondary.copy(alpha = 0.35f)
                        )
                    }
                    IconButton(
                        onClick = {
                            if (isLoading) {
                                isLoading = false
                                webViewRef?.stopLoading()
                                failure = "已停止加载"
                            } else reloadPage()
                        }
                    ) {
                        AppIcon(
                            if (isLoading) AppIconToken.CLOSE else AppIconToken.REFRESH,
                            contentDescription = if (isLoading) "停止加载" else "刷新",
                            tint = colors.text
                        )
                    }
                    IconButton(
                        onClick = { openExternalUrl(currentUrl) }
                    ) {
                        AppIcon(
                            AppIconToken.OPEN_IN_NEW,
                            contentDescription = "在外部浏览器打开",
                            tint = colors.text
                        )
                    }
                }
            }
        }
    }
    webViewRef?.let { browser ->
        BrowserReading(reading,browser,currentUrl,navigation,isLoading,failure,onBack)
    }
}
