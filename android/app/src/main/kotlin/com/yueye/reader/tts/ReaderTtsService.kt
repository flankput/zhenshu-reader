package com.yueye.reader.tts

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.yueye.reader.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * 听书前台媒体服务（mediaPlayback）：
 * - 集成 Android 原生 MediaSession，支持蓝牙耳机/锁屏/通知栏播放暂停、上一句、下一句控制；
 * - 注册 AudioManager.ACTION_AUDIO_BECOMING_NOISY 监听，耳机断开立即自动暂停防外放；
 * - 停止或休眠到期时立即注销监听、释放 MediaSession 并 stopForeground + stopSelf，绝不后台驻留耗电。
 */
class ReaderTtsService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var collectJob: Job? = null
    private var foregroundStarted = false
    private var mediaSession: MediaSession? = null
    private var noisyReceiverRegistered = false

    private val becomingNoisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                ReaderTtsManager.pauseForBecomingNoisy()
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        initMediaSession()
        registerNoisyReceiver()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Android 8+ 铁律：凡经 startForegroundService 拉起的服务必须无条件先调用 startForeground，
        // 即使随后立即 stopForeground + stopSelf，彻底杜绝 ForegroundServiceDidNotStartInTimeException。
        promoteOrUpdateNotification(ReaderTtsManager.state.value)

        when (intent?.action) {
            ACTION_TOGGLE_PLAY -> ReaderTtsManager.togglePlayPause()
            ACTION_PREV_SENTENCE -> ReaderTtsManager.previousSentence()
            ACTION_NEXT_SENTENCE -> ReaderTtsManager.nextSentence()
            ACTION_PREV_CHAPTER -> ReaderTtsManager.previousChapter()
            ACTION_NEXT_CHAPTER -> ReaderTtsManager.nextChapter()
            ACTION_STOP -> {
                ReaderTtsManager.stop()
                stopServiceCleanly()
                return START_NOT_STICKY
            }
        }

        val current = ReaderTtsManager.state.value
        if (!current.active) {
            stopServiceCleanly()
            return START_NOT_STICKY
        }

        syncMediaSessionState(current)
        promoteOrUpdateNotification(current)
        if (collectJob == null) {
            collectJob = serviceScope.launch {
                // 仅在影响媒体会话/通知展示的字段变化时同步，避免 1.7.1 逐字 onRangeStart 高频触发 NotificationManager.notify IPC
                ReaderTtsManager.state
                    .distinctUntilChanged { old, new ->
                        old.active == new.active &&
                            old.isPlaying == new.isPlaying &&
                            old.bookId == new.bookId &&
                            old.bookTitle == new.bookTitle &&
                            old.chapterTitle == new.chapterTitle &&
                            old.waitingChapter == new.waitingChapter &&
                            old.chapterError == new.chapterError &&
                            old.speechRate == new.speechRate &&
                            old.isWebSession == new.isWebSession &&
                            old.isPrivateSession == new.isPrivateSession
                    }
                    .collect { state ->
                        if (!state.active) {
                            stopServiceCleanly()
                        } else {
                            syncMediaSessionState(state)
                            promoteOrUpdateNotification(state)
                        }
                    }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        collectJob?.cancel()
        serviceScope.cancel()
        unregisterNoisyReceiver()
        releaseMediaSession()
        foregroundStarted = false
        isForegroundRunning = false
        super.onDestroy()
    }

    private fun initMediaSession() {
        if (mediaSession != null) return
        val session = MediaSession(this, "ZhenshuTtsMediaSession").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() {
                    ReaderTtsManager.resume()
                }

                override fun onPause() {
                    ReaderTtsManager.pause()
                }

                override fun onStop() {
                    ReaderTtsManager.stop()
                    stopServiceCleanly()
                }

                override fun onSkipToPrevious() {
                    ReaderTtsManager.previousSentence()
                }

                override fun onSkipToNext() {
                    ReaderTtsManager.nextSentence()
                }
            })
            isActive = true
        }
        mediaSession = session
        syncMediaSessionState(ReaderTtsManager.state.value)
    }

    private fun syncMediaSessionState(state: TtsPlaybackState) {
        val session = mediaSession ?: return
        val playbackActions = PlaybackState.ACTION_PLAY or
            PlaybackState.ACTION_PAUSE or
            PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_STOP or
            PlaybackState.ACTION_SKIP_TO_PREVIOUS or
            PlaybackState.ACTION_SKIP_TO_NEXT

        val pbState = when {
            !state.active -> PlaybackState.STATE_STOPPED
            state.isPlaying -> PlaybackState.STATE_PLAYING
            else -> PlaybackState.STATE_PAUSED
        }
        val speed = if (state.isPlaying) state.speechRate else 0f
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(playbackActions)
                .setState(pbState, PlaybackState.PLAYBACK_POSITION_UNKNOWN, speed)
                .build()
        )
        val displayTitle = if (state.isPrivateSession) {
            "无痕朗读"
        } else {
            state.chapterTitle.ifBlank { state.bookTitle.ifBlank { "枕书听书" } }
        }
        val displayArtist = if (state.isPrivateSession) {
            "枕书无痕模式"
        } else {
            state.bookTitle.ifBlank { "枕书" }
        }
        val displayAlbum = when {
            state.isPrivateSession -> "枕书无痕听书"
            state.isWebSession -> "枕书网页听书"
            else -> "枕书离线听书"
        }
        session.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, displayTitle)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, displayArtist)
                .putString(MediaMetadata.METADATA_KEY_ALBUM, displayAlbum)
                .build()
        )
        session.isActive = state.active
    }

    private fun releaseMediaSession() {
        runCatching {
            mediaSession?.isActive = false
            mediaSession?.release()
        }
        mediaSession = null
    }

    private fun registerNoisyReceiver() {
        if (noisyReceiverRegistered) return
        runCatching {
            val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
            ContextCompat.registerReceiver(
                this,
                becomingNoisyReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            noisyReceiverRegistered = true
        }
    }

    private fun unregisterNoisyReceiver() {
        if (!noisyReceiverRegistered) return
        runCatching { unregisterReceiver(becomingNoisyReceiver) }
        noisyReceiverRegistered = false
    }

    private fun stopServiceCleanly() {
        if (foregroundStarted) {
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
            foregroundStarted = false
        }
        isForegroundRunning = false
        stopSelf()
    }

    private fun ensureChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val existing = manager.getNotificationChannel(CHANNEL_ID)
        if (existing == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "听书朗读",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "离线与网页听书后台朗读控制通知"
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
    }

    private fun promoteOrUpdateNotification(state: TtsPlaybackState) {
        val notification = buildNotification(state)
        if (!foregroundStarted) {
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(
                        NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                    )
                } else {
                    startForeground(NOTIFICATION_ID, notification)
                }
                foregroundStarted = true
                isForegroundRunning = true
            }
        } else {
            runCatching {
                val manager = getSystemService(NotificationManager::class.java)
                manager?.notify(NOTIFICATION_ID, notification)
            }
        }
    }

    private fun buildNotification(state: TtsPlaybackState): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_TTS_BOOK, true)
        }
        val contentPi = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        fun actionPi(action: String, reqCode: Int): PendingIntent {
            val i = Intent(this, ReaderTtsService::class.java).setAction(action)
            return PendingIntent.getService(
                this,
                reqCode,
                i,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        val playPauseLabel = if (state.isPlaying) "暂停" else if (state.chapterError != null) "重试" else "继续"
        val playPauseIcon = if (state.isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        val statusSuffix = when {
            state.chapterError != null -> "章节加载失败，点击播放重试"
            state.waitingChapter != null && state.isPlaying -> "正在加载章节"
            state.isPlaying -> "朗读中"
            else -> "已暂停"
        }
        val notifTitle = if (state.isPrivateSession) "无痕朗读" else state.bookTitle.ifBlank { "枕书听书" }
        val subtitle = if (state.isPrivateSession) {
            "枕书网页听书 · $statusSuffix"
        } else {
            buildString {
                if (state.chapterTitle.isNotBlank()) {
                    append(state.chapterTitle)
                    append(" · ")
                }
                append(statusSuffix)
            }
        }

        val mediaStyle = Notification.MediaStyle()
            .setShowActionsInCompactView(0, 1, 2)
        mediaSession?.sessionToken?.let { token ->
            mediaStyle.setMediaSession(token)
        }

        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(playPauseIcon)
            .setContentTitle(notifTitle)
            .setContentText(subtitle)
            .setContentIntent(contentPi)
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(state.isPlaying)
            .setOnlyAlertOnce(true)
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, android.R.drawable.ic_media_previous),
                    "上一句",
                    actionPi(ACTION_PREV_SENTENCE, 1)
                ).build()
            )
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, playPauseIcon),
                    playPauseLabel,
                    actionPi(ACTION_TOGGLE_PLAY, 2)
                ).build()
            )
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, android.R.drawable.ic_media_next),
                    "下一句",
                    actionPi(ACTION_NEXT_SENTENCE, 3)
                ).build()
            )
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel),
                    "关闭",
                    actionPi(ACTION_STOP, 4)
                ).build()
            )
            .setStyle(mediaStyle)
            .build()
    }

    companion object {
        @Volatile
        var isForegroundRunning: Boolean = false
            internal set

        const val CHANNEL_ID = "zhenshu_tts_playback"
        const val NOTIFICATION_ID = 15001
        const val ACTION_START = "com.yueye.reader.tts.ACTION_START"
        const val ACTION_TOGGLE_PLAY = "com.yueye.reader.tts.ACTION_TOGGLE_PLAY"
        const val ACTION_PREV_SENTENCE = "com.yueye.reader.tts.ACTION_PREV_SENTENCE"
        const val ACTION_NEXT_SENTENCE = "com.yueye.reader.tts.ACTION_NEXT_SENTENCE"
        const val ACTION_PREV_CHAPTER = "com.yueye.reader.tts.ACTION_PREV_CHAPTER"
        const val ACTION_NEXT_CHAPTER = "com.yueye.reader.tts.ACTION_NEXT_CHAPTER"
        const val ACTION_STOP = "com.yueye.reader.tts.ACTION_STOP"
        const val EXTRA_OPEN_TTS_BOOK = "com.yueye.reader.tts.EXTRA_OPEN_TTS_BOOK"
    }
}
