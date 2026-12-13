package com.yueye.reader.sync

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class SyncClientTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun rejectDelayedRefreshAfterRotationLogoutOrAccountSwitch() {
        val first = SyncSession("http://local", "name", "one", "member", "a", "r1")
        var epoch = 1L
        var current: SyncSession? = first
        fun start() = SyncRequest(epoch, current!!, { epoch }, { current }) { _, next, _ -> current = next }
        val series = start()
        val delayed = start()
        series.update(first.copy(refreshToken = "r2"))
        assertEquals("r2", series.active.refreshToken)
        check(runCatching { delayed.update(first) }.isFailure)
        series.update(first.copy(refreshToken = "r3"))
        assertEquals("r3", current?.refreshToken)
        check(runCatching { series.update(first.copy(userId = "two")) }.isFailure)
        epoch++
        current = null
        check(runCatching { series.update(first) }.isFailure)
        current = first.copy(refreshToken = "r3")
        check(runCatching { series.checkCurrent() }.isFailure)
    }

    @Test
    fun rejectMismatchedDigest() {
        assertEquals("abc", verifiedDigest("abc", "ABC"))
        assertEquals("abc", verifiedDigest("abc", ""))
        check(runCatching { verifiedDigest("abc", "def") }.isFailure)
    }

    @Test
    fun normalizeServerUrlHandlesSchemesAndTrailingSlash() {
        assertEquals("http://192.168.1.8:8080", normalizeServerUrl(" 192.168.1.8:8080/ "))
        assertEquals("http://100.64.0.2:8080", normalizeServerUrl("http://100.64.0.2:8080///"))
        assertEquals("https://books.example.com", normalizeServerUrl("https://books.example.com/"))
        assertEquals("", normalizeServerUrl("   "))
    }

    @Test
    fun pendingQueueStoresDeduplicatesAndFlushes() {
        val storage = InMemorySyncStorage()
        val store = SyncSessionStore(storage)
        assertNull(store.loadSession())

        val session = SyncSession(
            serverUrl = "http://192.168.1.8:8080",
            username = "admin",
            userId = "u1",
            role = "admin",
            accessToken = "acc-1",
            refreshToken = "ref-1",
            lastSyncAt = 1234L
        )
        store.saveSession(session)
        assertEquals(session, store.loadSession())

        store.enqueuePendingProgress(
            PendingProgressPush("sha-a", 5, 1, 0, 25.0, "ch6", 1000L)
        )
        // Older timestamp for same bookKey must not overwrite newer entry
        store.enqueuePendingProgress(
            PendingProgressPush("sha-a", 2, 0, 0, 10.0, "ch3", 900L)
        )
        assertEquals(5, store.loadPendingProgress()["sha-a"]?.chapterIndex)

        // Newer timestamp updates the queued entry
        store.enqueuePendingProgress(
            PendingProgressPush("sha-a", 16, 4, 20, 81.5, "ch17", 2000L)
        )
        assertEquals(16, store.loadPendingProgress()["sha-a"]?.chapterIndex)

        store.removePendingProgress("sha-a", 2000L)
        assertTrue(store.loadPendingProgress().isEmpty())

        store.clearSession()
        assertNull(store.loadSession())
    }

    @Test
    fun apiClientLoginAutoRefreshDownloadAndSync() = runBlocking {
        val refreshCount = AtomicInteger(0)
        val miniServer = MiniHttpServer { req ->
            when {
                req.path == "/api/v1/health" -> MiniResponse(
                    200,
                    "application/json",
                    """{"version":"0.4.0","mode":"local_folder","registration":"invite_only","serverTime":1700000000000}""".toByteArray()
                )
                req.path == "/api/v1/auth/login" -> MiniResponse(
                    200,
                    "application/json",
                    """{"accessToken":"expired-acc","refreshToken":"ref-1","expiresIn":7200,"user":{"id":"u1","username":"admin","role":"admin","librarySubdir":""}}""".toByteArray()
                )
                req.path == "/api/v1/auth/refresh" -> {
                    refreshCount.incrementAndGet()
                    MiniResponse(
                        200,
                        "application/json",
                        """{"accessToken":"fresh-acc","refreshToken":"ref-2","expiresIn":7200,"user":{"id":"u1","username":"admin","role":"admin","librarySubdir":""}}""".toByteArray()
                    )
                }
                req.path.startsWith("/api/v1/books") -> {
                    if (req.headers["authorization"] != "Bearer fresh-acc") {
                        MiniResponse(401, "application/json", """{"error":"expired"}""".toByteArray())
                    } else if (req.path.endsWith("/download")) {
                        MiniResponse(200, "text/plain; charset=utf-8", "第一章 测试正文".toByteArray(Charsets.UTF_8))
                    } else {
                        MiniResponse(
                            200,
                            "application/json",
                            """{"books":[{"id":"b1","title":"测试书","format":"TXT","entryKind":"FILE","sizeBytes":22,"sha256":"abc123","relPath":"test.txt","fileName":"test.txt","updatedAt":5000}],"total":1,"lastScanAt":5000}""".toByteArray()
                        )
                    }
                }
                req.path == "/api/v1/sync/progress/abc123" -> {
                    val body = JSONObject(req.body)
                    val out = JSONObject()
                        .put("applied", true)
                        .put(
                            "progress",
                            JSONObject()
                                .put("bookKey", "abc123")
                                .put("chapterIndex", body.getInt("chapterIndex"))
                                .put("scrollBlock", body.getInt("scrollBlock"))
                                .put("scrollOffset", body.getInt("scrollOffset"))
                                .put("percent", body.getDouble("percent"))
                                .put("anchor", body.getString("anchor"))
                                .put("deviceName", body.getString("deviceName"))
                                .put("updatedAt", body.getLong("updatedAt"))
                        )
                    MiniResponse(200, "application/json", out.toString().toByteArray(Charsets.UTF_8))
                }
                else -> MiniResponse(404, "application/json", """{"error":"not found"}""".toByteArray())
            }
        }
        miniServer.start()

        try {
            val baseUrl = "http://127.0.0.1:${miniServer.port}"
            val client = SyncApiClient()

            val health = client.health(baseUrl)
            assertEquals("0.4.0", health.version)
            assertEquals("invite_only", health.registration)

            val initialSession = client.login(baseUrl, "admin", "pass123456", "test-device")
            assertEquals("expired-acc", initialSession.accessToken)

            var updatedSession = initialSession
            val list = client.listBooks(initialSession, onSessionUpdated = { updatedSession = it })
            assertEquals(1, refreshCount.get())
            assertEquals("fresh-acc", updatedSession.accessToken)
            assertEquals("ref-2", updatedSession.refreshToken)
            assertEquals(1, list.books.size)
            assertEquals("测试书", list.books[0].title)

            val dest = File(tempFolder.root, "downloaded.txt")
            val downloadedSha = client.downloadBook(updatedSession, "b1", dest)
            assertTrue(dest.isFile)
            assertEquals("第一章 测试正文", dest.readText(Charsets.UTF_8))
            assertEquals(64, downloadedSha.length)

            val pushed = client.putProgress(
                updatedSession,
                RemoteProgress("abc123", 16, 3, 12, 81.5, "ch17", "xaga", 9999L)
            )
            assertTrue(pushed.applied)
            assertEquals(16, pushed.progress.chapterIndex)
        } finally {
            miniServer.close()
        }
    }

    @Test
    fun lwwComparisonDecidesRemoteVsLocal() {
        assertTrue(shouldApplyRemoteProgress(localUpdatedAt = 1000L, remoteUpdatedAt = 2000L, localChapter = 1, remoteChapter = 16, localBlock = 0, remoteBlock = 0))
        assertFalse(shouldApplyRemoteProgress(localUpdatedAt = 3000L, remoteUpdatedAt = 2000L, localChapter = 16, remoteChapter = 1, localBlock = 0, remoteBlock = 0))
        assertFalse(shouldApplyRemoteProgress(localUpdatedAt = 1000L, remoteUpdatedAt = 2000L, localChapter = 16, remoteChapter = 16, localBlock = 2, remoteBlock = 2))
    }

    private data class MiniRequest(val method: String, val path: String, val headers: Map<String, String>, val body: String)
    private data class MiniResponse(val status: Int, val contentType: String, val body: ByteArray)

    private class MiniHttpServer(private val handler: (MiniRequest) -> MiniResponse) : AutoCloseable {
        private val socket = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        private val running = AtomicBoolean(true)
        val port: Int get() = socket.localPort

        fun start() {
            Thread {
                while (running.get()) {
                    val client = runCatching { socket.accept() }.getOrNull() ?: break
                    client.use { s ->
                        val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
                        val reqLine = reader.readLine() ?: return@use
                        val parts = reqLine.split(" ")
                        val method = parts.getOrElse(0) { "GET" }
                        val path = parts.getOrElse(1) { "/" }.substringBefore("?")
                        val headers = mutableMapOf<String, String>()
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                            val idx = line.indexOf(':')
                            if (idx > 0) {
                                headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
                            }
                        }
                        val contentLen = headers["content-length"]?.toIntOrNull() ?: 0
                        val bodyChars = CharArray(contentLen)
                        var read = 0
                        while (read < contentLen) {
                            val n = reader.read(bodyChars, read, contentLen - read)
                            if (n < 0) break
                            read += n
                        }
                        val resp = handler(MiniRequest(method, path, headers, String(bodyChars, 0, read)))
                        val out = s.getOutputStream()
                        val headerText = buildString {
                            append("HTTP/1.1 ${resp.status} OK\r\n")
                            append("Content-Type: ${resp.contentType}\r\n")
                            append("Content-Length: ${resp.body.size}\r\n")
                            append("Connection: close\r\n\r\n")
                        }
                        out.write(headerText.toByteArray(Charsets.UTF_8))
                        out.write(resp.body)
                        out.flush()
                    }
                }
            }.apply { isDaemon = true }.start()
        }

        override fun close() {
            running.set(false)
            runCatching { socket.close() }
        }
    }
}
