package com.yueye.reader.sync

import com.yueye.reader.ui.ThemeEngine
import com.yueye.reader.ui.ThemeMode
import org.json.JSONArray
import org.json.JSONObject

data class SyncSession(
    val serverUrl: String,
    val username: String,
    val userId: String,
    val role: String,
    val accessToken: String,
    val refreshToken: String,
    val lastSyncAt: Long = 0L
)

data class SyncHealth(
    val version: String,
    val mode: String,
    val registration: String,
    val serverTime: Long
)

data class RemoteProgress(
    val bookKey: String,
    val chapterIndex: Int,
    val scrollBlock: Int,
    val scrollOffset: Int,
    val percent: Double,
    val anchor: String,
    val deviceName: String,
    val updatedAt: Long,
    val chapterTitle: String = ""
) {
    fun percent01(): Float = (percent / 100.0).toFloat().coerceIn(0f, 1f)

    fun toJson(): JSONObject = JSONObject()
        .put("bookKey", bookKey)
        .put("chapterIndex", chapterIndex)
        .put("chapterTitle", chapterTitle)
        .put("scrollBlock", scrollBlock)
        .put("scrollOffset", scrollOffset)
        .put("percent", percent)
        .put("anchor", anchor)
        .put("deviceName", deviceName)
        .put("updatedAt", updatedAt)

    companion object {
        fun fromJson(obj: JSONObject): RemoteProgress = RemoteProgress(
            bookKey = obj.optString("bookKey"),
            chapterIndex = obj.optInt("chapterIndex", 0),
            chapterTitle = obj.optString("chapterTitle", ""),
            scrollBlock = obj.optInt("scrollBlock", 0),
            scrollOffset = obj.optInt("scrollOffset", 0),
            percent = obj.optDouble("percent", 0.0),
            anchor = obj.optString("anchor", ""),
            deviceName = obj.optString("deviceName", ""),
            updatedAt = obj.optLong("updatedAt", 0L)
        )
    }
}

data class RemoteBook(
    val id: String,
    val title: String,
    val format: String,
    val entryKind: String,
    val sizeBytes: Long,
    val sha256: String,
    val relPath: String,
    val fileName: String,
    val updatedAt: Long,
    val progress: RemoteProgress? = null,
    val seriesKey: String = "",
    val seriesTitle: String = "",
    val segmentLabel: String = "",
    val segmentOrder: Int = 0
) {
    companion object {
        fun fromJson(obj: JSONObject): RemoteBook = RemoteBook(
            id = obj.getString("id"),
            title = obj.getString("title"),
            format = obj.getString("format"),
            entryKind = obj.optString("entryKind", "FILE"),
            sizeBytes = obj.optLong("sizeBytes", 0L),
            sha256 = obj.optString("sha256", ""),
            relPath = obj.optString("relPath", ""),
            fileName = obj.optString("fileName", obj.getString("title")),
            updatedAt = obj.optLong("updatedAt", 0L),
            progress = obj.optJSONObject("progress")?.let { RemoteProgress.fromJson(it) },
            seriesKey = obj.optString("seriesKey", ""),
            seriesTitle = obj.optString("seriesTitle", ""),
            segmentLabel = obj.optString("segmentLabel", ""),
            segmentOrder = obj.optInt("segmentOrder", 0)
        )
    }
}

data class RemoteSeries(
    val seriesKey: String,
    val title: String,
    val segmentCount: Int,
    val totalBytes: Long,
    val formats: List<String>,
    val updatedAt: Long,
    val segments: List<RemoteBook>,
    val progress: RemoteProgress? = null
) {
    companion object {
        fun fromJson(obj: JSONObject): RemoteSeries {
            val fmtArr = obj.optJSONArray("formats")
            val fmts = if (fmtArr == null) emptyList() else (0 until fmtArr.length()).map { fmtArr.getString(it) }
            val segArr = obj.optJSONArray("segments")
            val segs = if (segArr == null) emptyList() else (0 until segArr.length()).map { RemoteBook.fromJson(segArr.getJSONObject(it)) }
            return RemoteSeries(
                seriesKey = obj.optString("seriesKey", ""),
                title = obj.optString("title", ""),
                segmentCount = obj.optInt("segmentCount", segs.size),
                totalBytes = obj.optLong("totalBytes", segs.sumOf { it.sizeBytes }),
                formats = fmts,
                updatedAt = obj.optLong("updatedAt", 0L),
                segments = segs,
                progress = obj.optJSONObject("progress")?.let { RemoteProgress.fromJson(it) }
            )
        }
    }
}

data class RemoteBookListResponse(
    val books: List<RemoteBook>,
    val total: Int,
    val lastScanAt: Long,
    val series: List<RemoteSeries> = emptyList()
)

data class RescanResponse(
    val scanned: Int,
    val added: Int,
    val updated: Int,
    val missing: Int,
    val total: Int,
    val durationMs: Long
)

data class RemoteSettings(
    val fontSize: Int,
    val lineSpacing: Double,
    val theme: String,
    val readerMode: String,
    val keepAwake: Boolean,
    val firstLineIndent: Boolean = true,
    val paragraphSpacing: Int = 12,
    val horizontalMargin: Int = 22,
    val fontFamily: String = "sans",
    val accentColor: String? = null,
    val customBgColor: String? = null,
    val customTextColor: String? = null,
    val bgTexture: String? = null,
    val bgApplyGlobal: Boolean? = null,
    val iconStyle: String? = null,
    val buttonStyle: String? = null,
    val iconTintMode: String? = null,
    val customThemesJson: String? = null,
    val updatedAt: Long
) {
    fun toJson(): JSONObject = JSONObject()
        .put("fontSize", fontSize)
        .put("lineSpacing", lineSpacing)
        .put("theme", theme)
        .put("readerMode", readerMode)
        .put("keepAwake", keepAwake)
        .put("firstLineIndent", firstLineIndent)
        .put("paragraphSpacing", paragraphSpacing)
        .put("horizontalMargin", horizontalMargin)
        .put("fontFamily", fontFamily)
        .apply {
            accentColor?.let { put("accentColor", it) }
            customBgColor?.let { put("customBgColor", it) }
            customTextColor?.let { put("customTextColor", it) }
            bgTexture?.let { put("bgTexture", it) }
            bgApplyGlobal?.let { put("bgApplyGlobal", it) }
            iconStyle?.let { put("iconStyle", it) }
            buttonStyle?.let { put("buttonStyle", it) }
            iconTintMode?.let { put("iconTintMode", it) }
            customThemesJson?.let { put("customThemesJson", it) }
        }
        .put("updatedAt", updatedAt)

    companion object {
        fun fromJson(obj: JSONObject): RemoteSettings = RemoteSettings(
            fontSize = obj.optInt("fontSize", 18),
            lineSpacing = obj.optDouble("lineSpacing", 1.8),
            theme = obj.optString("theme", "light"),
            readerMode = obj.optString("readerMode", "paginated"),
            keepAwake = obj.optBoolean("keepAwake", true),
            firstLineIndent = obj.optBoolean("firstLineIndent", true),
            paragraphSpacing = obj.optInt("paragraphSpacing", 12),
            horizontalMargin = obj.optInt("horizontalMargin", 22),
            fontFamily = obj.optString("fontFamily", "sans"),
            accentColor = if (obj.has("accentColor") && !obj.isNull("accentColor")) obj.optString("accentColor") else null,
            customBgColor = if (obj.has("customBgColor") && !obj.isNull("customBgColor")) obj.optString("customBgColor") else null,
            customTextColor = if (obj.has("customTextColor") && !obj.isNull("customTextColor")) obj.optString("customTextColor") else null,
            bgTexture = if (obj.has("bgTexture") && !obj.isNull("bgTexture")) obj.optString("bgTexture") else null,
            bgApplyGlobal = if (obj.has("bgApplyGlobal") && !obj.isNull("bgApplyGlobal")) obj.optBoolean("bgApplyGlobal") else null,
            iconStyle = if (obj.has("iconStyle") && !obj.isNull("iconStyle")) obj.optString("iconStyle") else null,
            buttonStyle = if (obj.has("buttonStyle") && !obj.isNull("buttonStyle")) obj.optString("buttonStyle") else null,
            iconTintMode = if (obj.has("iconTintMode") && !obj.isNull("iconTintMode")) obj.optString("iconTintMode") else null,
            customThemesJson = if (obj.has("customThemesJson") && !obj.isNull("customThemesJson")) obj.optString("customThemesJson") else null,
            updatedAt = obj.optLong("updatedAt", 0L)
        )
    }
}

data class SyncStateResponse(
    val serverTime: Long,
    val progress: List<RemoteProgress>,
    val settings: RemoteSettings?
)

data class ProgressPushResult(
    val applied: Boolean,
    val progress: RemoteProgress
)

data class SettingsPushResult(
    val applied: Boolean,
    val settings: RemoteSettings
)

data class PendingProgressPush(
    val bookKey: String,
    val chapterIndex: Int,
    val scrollBlock: Int,
    val scrollOffset: Int,
    val percent: Double,
    val anchor: String,
    val updatedAt: Long,
    val chapterTitle: String = ""
) {
    fun toJson(): JSONObject = JSONObject()
        .put("bookKey", bookKey)
        .put("chapterIndex", chapterIndex)
        .put("chapterTitle", chapterTitle)
        .put("scrollBlock", scrollBlock)
        .put("scrollOffset", scrollOffset)
        .put("percent", percent)
        .put("anchor", anchor)
        .put("updatedAt", updatedAt)

    companion object {
        fun fromJson(obj: JSONObject): PendingProgressPush = PendingProgressPush(
            bookKey = obj.getString("bookKey"),
            chapterIndex = obj.optInt("chapterIndex", 0),
            chapterTitle = obj.optString("chapterTitle", ""),
            scrollBlock = obj.optInt("scrollBlock", 0),
            scrollOffset = obj.optInt("scrollOffset", 0),
            percent = obj.optDouble("percent", 0.0),
            anchor = obj.optString("anchor", ""),
            updatedAt = obj.optLong("updatedAt", 0L)
        )
    }
}

fun normalizeServerUrl(raw: String): String {
    val trimmed = raw.trim().trimEnd('/')
    if (trimmed.isEmpty()) return ""
    return if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
        trimmed
    } else {
        "http://$trimmed"
    }
}

fun shouldApplyRemoteProgress(
    localUpdatedAt: Long,
    remoteUpdatedAt: Long,
    localChapter: Int,
    remoteChapter: Int,
    localBlock: Int,
    remoteBlock: Int
): Boolean {
    if (remoteUpdatedAt <= localUpdatedAt) return false
    return localChapter != remoteChapter || localBlock != remoteBlock
}

fun ThemeMode.toWireTheme(): String = wireKey

fun wireThemeToMode(wire: String): ThemeMode = ThemeEngine.wireToThemeMode(wire)

internal fun parseProgressArray(array: JSONArray?): List<RemoteProgress> {
    if (array == null) return emptyList()
    return (0 until array.length()).mapNotNull { idx ->
        array.optJSONObject(idx)?.let { RemoteProgress.fromJson(it) }
    }
}
