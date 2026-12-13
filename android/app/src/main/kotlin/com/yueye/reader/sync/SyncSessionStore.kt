package com.yueye.reader.sync

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

interface SyncStorage {
    fun getString(key: String): String?
    fun putString(key: String, value: String?)
    fun getLong(key: String, default: Long): Long
    fun putLong(key: String, value: Long)
    fun getBoolean(key: String, default: Boolean): Boolean
    fun putBoolean(key: String, value: Boolean)
}

class InMemorySyncStorage : SyncStorage {
    private val strings = mutableMapOf<String, String>()
    private val longs = mutableMapOf<String, Long>()
    private val bools = mutableMapOf<String, Boolean>()

    override fun getString(key: String): String? = strings[key]
    override fun putString(key: String, value: String?) {
        if (value == null) strings.remove(key) else strings[key] = value
    }
    override fun getLong(key: String, default: Long): Long = longs[key] ?: default
    override fun putLong(key: String, value: Long) { longs[key] = value }
    override fun getBoolean(key: String, default: Boolean): Boolean = bools[key] ?: default
    override fun putBoolean(key: String, value: Boolean) { bools[key] = value }
}

class SharedPrefsSyncStorage(context: Context) : SyncStorage {
    private val prefs = context.applicationContext.getSharedPreferences("yueye_sync", Context.MODE_PRIVATE)
    override fun getString(key: String): String? = prefs.getString(key, null)
    override fun putString(key: String, value: String?) {
        val edit = prefs.edit()
        if (value == null) edit.remove(key) else edit.putString(key, value)
        edit.apply()
    }
    override fun getLong(key: String, default: Long): Long = prefs.getLong(key, default)
    override fun putLong(key: String, value: Long) { prefs.edit().putLong(key, value).apply() }
    override fun getBoolean(key: String, default: Boolean): Boolean = prefs.getBoolean(key, default)
    override fun putBoolean(key: String, value: Boolean) { prefs.edit().putBoolean(key, value).apply() }
}

class SyncSessionStore(private val storage: SyncStorage) {
    constructor(context: Context) : this(SharedPrefsSyncStorage(context))

    @Synchronized
    fun loadSession(): SyncSession? {
        val serverUrl = storage.getString(KEY_SERVER_URL)?.takeIf { it.isNotBlank() } ?: return null
        val accessToken = storage.getString(KEY_ACCESS_TOKEN)?.takeIf { it.isNotBlank() } ?: return null
        val refreshToken = storage.getString(KEY_REFRESH_TOKEN)?.takeIf { it.isNotBlank() } ?: return null
        return SyncSession(
            serverUrl = serverUrl,
            username = storage.getString(KEY_USERNAME).orEmpty(),
            userId = storage.getString(KEY_USER_ID).orEmpty(),
            role = storage.getString(KEY_ROLE) ?: "member",
            accessToken = accessToken,
            refreshToken = refreshToken,
            lastSyncAt = storage.getLong(KEY_LAST_SYNC_AT, 0L)
        )
    }

    @Synchronized
    fun saveSession(session: SyncSession) {
        storage.putString(KEY_SERVER_URL, session.serverUrl)
        storage.putString(KEY_LAST_SERVER_URL, session.serverUrl)
        storage.putString(KEY_USERNAME, session.username)
        storage.putString(KEY_LAST_USERNAME, session.username)
        storage.putString(KEY_USER_ID, session.userId)
        storage.putString(KEY_ROLE, session.role)
        storage.putString(KEY_ACCESS_TOKEN, session.accessToken)
        storage.putString(KEY_REFRESH_TOKEN, session.refreshToken)
        storage.putLong(KEY_LAST_SYNC_AT, session.lastSyncAt)
    }

    @Synchronized
    fun clearSession() {
        storage.putString(KEY_SERVER_URL, null)
        storage.putString(KEY_USERNAME, null)
        storage.putString(KEY_USER_ID, null)
        storage.putString(KEY_ROLE, null)
        storage.putString(KEY_ACCESS_TOKEN, null)
        storage.putString(KEY_REFRESH_TOKEN, null)
        storage.putLong(KEY_LAST_SYNC_AT, 0L)
        storage.putString(KEY_PENDING_PROGRESS, null)
        storage.putBoolean(KEY_PENDING_SETTINGS, false)
    }

    @Synchronized
    fun lastServerUrl(): String = storage.getString(KEY_LAST_SERVER_URL).orEmpty()

    @Synchronized
    fun lastUsername(): String = storage.getString(KEY_LAST_USERNAME).orEmpty()

    @Synchronized
    fun loadPendingProgress(): Map<String, PendingProgressPush> {
        val raw = storage.getString(KEY_PENDING_PROGRESS) ?: return emptyMap()
        return runCatching {
            val arr = JSONArray(raw)
            val map = LinkedHashMap<String, PendingProgressPush>()
            for (i in 0 until arr.length()) {
                val item = PendingProgressPush.fromJson(arr.getJSONObject(i))
                map[item.bookKey] = item
            }
            map
        }.getOrDefault(emptyMap())
    }

    @Synchronized
    fun enqueuePendingProgress(push: PendingProgressPush) {
        val map = loadPendingProgress().toMutableMap()
        val existing = map[push.bookKey]
        if (existing == null || push.updatedAt >= existing.updatedAt) {
            map[push.bookKey] = push
            savePendingMap(map)
        }
    }

    @Synchronized
    fun removePendingProgress(bookKey: String, uploadedUpdatedAt: Long) {
        val map = loadPendingProgress().toMutableMap()
        val current = map[bookKey] ?: return
        if (current.updatedAt <= uploadedUpdatedAt) {
            map.remove(bookKey)
            savePendingMap(map)
        }
    }

    @Synchronized
    fun isSettingsDirty(): Boolean = storage.getBoolean(KEY_PENDING_SETTINGS, false)

    @Synchronized
    fun setSettingsDirty(dirty: Boolean) {
        storage.putBoolean(KEY_PENDING_SETTINGS, dirty)
    }

    private fun savePendingMap(map: Map<String, PendingProgressPush>) {
        val arr = JSONArray()
        map.values.forEach { arr.put(it.toJson()) }
        storage.putString(KEY_PENDING_PROGRESS, arr.toString())
    }

    companion object {
        private const val KEY_SERVER_URL = "server_url"
        private const val KEY_LAST_SERVER_URL = "last_server_url"
        private const val KEY_USERNAME = "username"
        private const val KEY_LAST_USERNAME = "last_username"
        private const val KEY_USER_ID = "user_id"
        private const val KEY_ROLE = "role"
        private const val KEY_ACCESS_TOKEN = "access_token"
        private const val KEY_REFRESH_TOKEN = "refresh_token"
        private const val KEY_LAST_SYNC_AT = "last_sync_at"
        private const val KEY_PENDING_PROGRESS = "pending_progress"
        private const val KEY_PENDING_SETTINGS = "pending_settings"
    }
}
