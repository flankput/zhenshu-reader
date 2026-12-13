package com.yueye.reader.sync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

class SyncApiException(val statusCode: Int, message: String) : IOException(message)

class SyncApiClient {
    suspend fun health(serverUrl: String, timeoutMs: Int = 5000): SyncHealth = withContext(Dispatchers.IO) {
        val base = normalizeServerUrl(serverUrl)
        require(base.isNotEmpty()) { "请输入电脑服务地址" }
        val (code, body) = executeJson("GET", "$base/api/v1/health", null, null, timeoutMs, timeoutMs)
        ensureOk(code, body)
        val obj = JSONObject(body)
        SyncHealth(
            version = obj.optString("version", "unknown"),
            mode = obj.optString("mode", "local_folder"),
            registration = obj.optString("registration", "invite_only"),
            serverTime = obj.optLong("serverTime", 0L)
        )
    }

    suspend fun login(
        serverUrl: String,
        username: String,
        password: String,
        deviceName: String,
        timeoutMs: Int = 10000
    ): SyncSession = withContext(Dispatchers.IO) {
        val base = normalizeServerUrl(serverUrl)
        require(base.isNotEmpty()) { "请输入电脑服务地址" }
        val payload = JSONObject()
            .put("username", username.trim())
            .put("password", password)
            .put("deviceName", deviceName)
            .toString()
        val (code, body) = executeJson("POST", "$base/api/v1/auth/login", null, payload, timeoutMs, timeoutMs)
        ensureOk(code, body)
        parseAuthSession(base, JSONObject(body))
    }

    suspend fun refresh(
        serverUrl: String,
        refreshToken: String,
        deviceName: String,
        timeoutMs: Int = 8000
    ): SyncSession = withContext(Dispatchers.IO) {
        val base = normalizeServerUrl(serverUrl)
        val payload = JSONObject()
            .put("refreshToken", refreshToken)
            .put("deviceName", deviceName)
            .toString()
        val (code, body) = executeJson("POST", "$base/api/v1/auth/refresh", null, payload, timeoutMs, timeoutMs)
        ensureOk(code, body)
        parseAuthSession(base, JSONObject(body))
    }

    suspend fun logout(session: SyncSession, timeoutMs: Int = 4000) = withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject().put("refreshToken", session.refreshToken).toString()
            executeJson("POST", "${session.serverUrl}/api/v1/auth/logout", session.accessToken, payload, timeoutMs, timeoutMs)
        }
        Unit
    }

    suspend fun listBooks(
        session: SyncSession,
        query: String = "",
        format: String = "",
        deviceName: String = "Android",
        timeoutMs: Int = 10000,
        onSessionUpdated: (SyncSession) -> Unit = {}
    ): RemoteBookListResponse = withAutoRefresh(session, deviceName, timeoutMs, onSessionUpdated) { active ->
        val params = buildList {
            if (query.isNotBlank()) add("q=${URLEncoder.encode(query.trim(), "UTF-8")}")
            if (format.isNotBlank() && !format.equals("ALL", ignoreCase = true)) {
                add("format=${URLEncoder.encode(format.trim(), "UTF-8")}")
            }
        }
        val suffix = if (params.isEmpty()) "" else "?" + params.joinToString("&")
        val (code, body) = executeJson("GET", "${active.serverUrl}/api/v1/books$suffix", active.accessToken, null, timeoutMs, timeoutMs)
        ensureOk(code, body)
        val obj = JSONObject(body)
        val arr = obj.optJSONArray("books")
        val books = if (arr == null) emptyList() else (0 until arr.length()).map { RemoteBook.fromJson(arr.getJSONObject(it)) }
        val seriesArr = obj.optJSONArray("series")
        val series = if (seriesArr == null) emptyList() else (0 until seriesArr.length()).map { RemoteSeries.fromJson(seriesArr.getJSONObject(it)) }
        RemoteBookListResponse(
            books = books,
            total = obj.optInt("total", books.size),
            lastScanAt = obj.optLong("lastScanAt", 0L),
            series = series
        )
    }

    suspend fun rescan(
        session: SyncSession,
        deviceName: String = "Android",
        timeoutMs: Int = 20000,
        onSessionUpdated: (SyncSession) -> Unit = {}
    ): RescanResponse = withAutoRefresh(session, deviceName, timeoutMs, onSessionUpdated) { active ->
        val (code, body) = executeJson("POST", "${active.serverUrl}/api/v1/books/rescan", active.accessToken, "{}", timeoutMs, timeoutMs)
        ensureOk(code, body)
        val obj = JSONObject(body)
        RescanResponse(
            scanned = obj.optInt("scanned", 0),
            added = obj.optInt("added", 0),
            updated = obj.optInt("updated", 0),
            missing = obj.optInt("missing", 0),
            total = obj.optInt("total", 0),
            durationMs = obj.optLong("durationMs", 0L)
        )
    }

    /** Streams remote book to destFile and returns computed SHA-256 hex digest. */
    suspend fun downloadBook(
        session: SyncSession,
        bookId: String,
        destFile: File,
        deviceName: String = "Android",
        onProgress: (Long, Long) -> Unit = { _, _ -> },
        onSessionUpdated: (SyncSession) -> Unit = {}
    ): String = withAutoRefresh(session, deviceName, 10000, onSessionUpdated) { active ->
        withContext(Dispatchers.IO) {
            val url = URL("${active.serverUrl}/api/v1/books/${URLEncoder.encode(bookId, "UTF-8")}/download")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10000
                readTimeout = 60000
                setRequestProperty("Authorization", "Bearer ${active.accessToken}")
            }
            try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    val errBody = runCatching { conn.errorStream?.bufferedReader()?.readText().orEmpty() }.getOrDefault("")
                    ensureOk(code, errBody)
                }
                val total = conn.contentLengthLong
                val digest = MessageDigest.getInstance("SHA-256")
                destFile.parentFile?.mkdirs()
                var downloaded = 0L
                val buf = ByteArray(64 * 1024)
                conn.inputStream.use { input ->
                    destFile.outputStream().use { out ->
                        while (true) {
                            coroutineContext.ensureActive()
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            digest.update(buf, 0, n)
                            downloaded += n
                            onProgress(downloaded, total)
                        }
                    }
                }
                verifiedDigest(digest.digest().joinToString("") { "%02x".format(it) }, conn.getHeaderField("X-Content-Sha256"))
            } finally {
                conn.disconnect()
            }
        }
    }

    suspend fun getSyncState(
        session: SyncSession,
        sinceMs: Long = 0L,
        deviceName: String = "Android",
        timeoutMs: Int = 5000,
        onSessionUpdated: (SyncSession) -> Unit = {}
    ): SyncStateResponse = withAutoRefresh(session, deviceName, timeoutMs, onSessionUpdated) { active ->
        val (code, body) = executeJson(
            "GET",
            "${active.serverUrl}/api/v1/sync/state?since=$sinceMs",
            active.accessToken,
            null,
            timeoutMs,
            timeoutMs
        )
        ensureOk(code, body)
        val obj = JSONObject(body)
        SyncStateResponse(
            serverTime = obj.optLong("serverTime", 0L),
            progress = parseProgressArray(obj.optJSONArray("progress")),
            settings = obj.optJSONObject("settings")?.let { RemoteSettings.fromJson(it) }
        )
    }

    suspend fun putProgress(
        session: SyncSession,
        progress: RemoteProgress,
        deviceName: String = "Android",
        timeoutMs: Int = 5000,
        onSessionUpdated: (SyncSession) -> Unit = {}
    ): ProgressPushResult = withAutoRefresh(session, deviceName, timeoutMs, onSessionUpdated) { active ->
        val encodedKey = URLEncoder.encode(progress.bookKey, "UTF-8")
        val (code, body) = executeJson(
            "PUT",
            "${active.serverUrl}/api/v1/sync/progress/$encodedKey",
            active.accessToken,
            progress.toJson().toString(),
            timeoutMs,
            timeoutMs
        )
        ensureOk(code, body)
        val obj = JSONObject(body)
        ProgressPushResult(
            applied = obj.optBoolean("applied", true),
            progress = RemoteProgress.fromJson(obj.getJSONObject("progress"))
        )
    }

    suspend fun putSettings(
        session: SyncSession,
        settings: RemoteSettings,
        deviceName: String = "Android",
        timeoutMs: Int = 5000,
        onSessionUpdated: (SyncSession) -> Unit = {}
    ): SettingsPushResult = withAutoRefresh(session, deviceName, timeoutMs, onSessionUpdated) { active ->
        val (code, body) = executeJson(
            "PUT",
            "${active.serverUrl}/api/v1/sync/settings",
            active.accessToken,
            settings.toJson().toString(),
            timeoutMs,
            timeoutMs
        )
        ensureOk(code, body)
        val obj = JSONObject(body)
        SettingsPushResult(
            applied = obj.optBoolean("applied", true),
            settings = RemoteSettings.fromJson(obj.getJSONObject("settings"))
        )
    }

    private suspend fun <T> withAutoRefresh(
        session: SyncSession,
        deviceName: String,
        timeoutMs: Int,
        onSessionUpdated: (SyncSession) -> Unit,
        block: suspend (SyncSession) -> T
    ): T {
        return try {
            block(session)
        } catch (err: SyncApiException) {
            if (err.statusCode != 401 || session.refreshToken.isBlank()) throw err
            val refreshed = refresh(session.serverUrl, session.refreshToken, deviceName, timeoutMs)
                .copy(lastSyncAt = session.lastSyncAt)
            onSessionUpdated(refreshed)
            block(refreshed)
        }
    }

    private suspend fun executeJson(
        method: String,
        urlString: String,
        bearerToken: String?,
        body: String?,
        connectTimeoutMs: Int,
        readTimeoutMs: Int
    ): Pair<Int, String> = withContext(Dispatchers.IO) {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            setRequestProperty("Accept", "application/json")
            if (!bearerToken.isNullOrBlank()) {
                setRequestProperty("Authorization", "Bearer $bearerToken")
            }
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        try {
            if (body != null) {
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            code to text
        } finally {
            conn.disconnect()
        }
    }

    private fun parseAuthSession(serverUrl: String, obj: JSONObject): SyncSession {
        val user = obj.optJSONObject("user")
        return SyncSession(
            serverUrl = serverUrl,
            username = user?.optString("username").orEmpty(),
            userId = user?.optString("id").orEmpty(),
            role = user?.optString("role", "member") ?: "member",
            accessToken = obj.getString("accessToken"),
            refreshToken = obj.getString("refreshToken"),
            lastSyncAt = 0L
        )
    }

    private fun ensureOk(code: Int, body: String) {
        if (code in 200..299) return
        val errMsg = runCatching { JSONObject(body).optString("error") }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: "请求失败 (HTTP $code)"
        throw SyncApiException(code, errMsg)
    }
}

internal fun verifiedDigest(actual: String, expected: String?): String {
    check(expected.isNullOrBlank() || actual.equals(expected.trim(), ignoreCase = true)) {
        "下载校验失败，请刷新电脑书库后重试"
    }
    return actual
}
