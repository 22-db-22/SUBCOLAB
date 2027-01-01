package com.subcolab.android.service

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.PowerManager
import android.provider.Settings
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.media.app.NotificationCompat.MediaStyle
import com.subcolab.android.MainActivity
import com.subcolab.android.R
import com.subcolab.android.SubcolabApp
import com.subcolab.android.model.MusicPlaybackState
import com.subcolab.android.player.MusicPlaybackController
import com.subcolab.android.util.AppLogger
import com.subcolab.android.util.ImageBitmapCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class ReadyDismissReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val app = context.applicationContext as? SubcolabApp
        when (intent?.action) {
            SubcolabForegroundService.ACTION_CANCEL_QUEUED,
            SubcolabForegroundService.ACTION_HIDE_QUEUED -> {
                val queueId = intent.getStringExtra(SubcolabForegroundService.EXTRA_QUEUE_ID).orEmpty()
                if (queueId.isNotBlank()) {
                    SubcolabForegroundService.cancelQueuedNotification(context, queueId)
                    app?.coordinator?.cancelQueuedReadyOffer(queueId)
                }
            }
            SubcolabForegroundService.ACTION_MUSIC_STOP -> {
                app?.musicController?.stopAndClear()
                SubcolabForegroundService.cancelMusicNotification(context)
            }
            else -> {
                SubcolabForegroundService.cancelReadyNotification(context)
                app?.coordinator?.dismissReadyPrompt()
            }
        }
    }
}

class SubcolabForegroundService : Service() {

    companion object {
        private const val TAG = "SubcolabFgService"
        const val ACTION_START_JOB = "com.subcolab.android.action.START_JOB"
        const val ACTION_CANCEL_JOB = "com.subcolab.android.action.CANCEL_JOB"
        const val ACTION_STOP_GPU = "com.subcolab.android.action.STOP_GPU"
        const val ACTION_DISMISS_READY = "com.subcolab.android.action.DISMISS_READY"
        const val ACTION_CANCEL_QUEUED = "com.subcolab.android.action.CANCEL_QUEUED"
        const val ACTION_HIDE_QUEUED = "com.subcolab.android.action.HIDE_QUEUED"

        const val ACTION_MUSIC_START = "com.subcolab.android.action.MUSIC_START"
        const val ACTION_MUSIC_PREV = "com.subcolab.android.action.MUSIC_PREV"
        const val ACTION_MUSIC_TOGGLE = "com.subcolab.android.action.MUSIC_TOGGLE"
        const val ACTION_MUSIC_NEXT = "com.subcolab.android.action.MUSIC_NEXT"
        const val ACTION_MUSIC_STOP = "com.subcolab.android.action.MUSIC_STOP"
        const val ACTION_SEEK_BACK_10S = "com.subcolab.android.action.SEEK_BACK_10S"
        const val ACTION_SEEK_FORWARD_10S = "com.subcolab.android.action.SEEK_FORWARD_10S"

        const val ACTION_START_SYNC = "com.subcolab.android.action.START_SYNC"
        const val ACTION_UPDATE_SYNC = "com.subcolab.android.action.UPDATE_SYNC"
        const val ACTION_CANCEL_SYNC = "com.subcolab.android.action.CANCEL_SYNC"
        const val ACTION_STOP_SYNC = "com.subcolab.android.action.STOP_SYNC"

        const val EXTRA_QUEUE_ID = "com.subcolab.android.extra.QUEUE_ID"
        const val EXTRA_SYNC_TITLE = "com.subcolab.android.extra.SYNC_TITLE"
        const val EXTRA_SYNC_BODY = "com.subcolab.android.extra.SYNC_BODY"
        private const val NOTIFICATION_PROGRESS_ID = 1001
        const val NOTIFICATION_READY_ID = 1002
        const val NOTIFICATION_MUSIC_ID = 1003
        private const val NOTIFICATION_IDLE_COLAB_ID = 1004
        const val NOTIFICATION_SYNC_ID = 1005
        private const val NOTIFICATION_QUEUED_BASE_ID = 1100
        private const val SYNC_WAKE_LOCK_TIMEOUT_MS = 2 * 60 * 60 * 1000L // 2h bounded safety cap

        private val activeQueuedNotificationIds = mutableSetOf<Int>()

        internal fun resolveSeekDeltaForAction(action: String?): Long? = when (action) {
            ACTION_SEEK_BACK_10S -> -MusicPlaybackController.SKIP_STEP_MS
            ACTION_SEEK_FORWARD_10S -> MusicPlaybackController.SKIP_STEP_MS
            else -> null
        }

        internal fun resolveCompactViewIndices(actionCount: Int): IntArray = when {
            actionCount >= 5 -> intArrayOf(1, 2, 3)
            actionCount <= 0 -> IntArray(0)
            actionCount <= 3 -> IntArray(actionCount) { it }
            else -> intArrayOf(0, 1, 2)
        }

        /**
         * Pure-JVM helper: chooses the appropriate Foreground Service type for background sync.
         * Uses `mediaProcessing` on API 35+, `dataSync` on API 29-34, and `0` below API 29.
         */
        internal fun resolveSyncFgsType(sdkInt: Int): Int = when {
            sdkInt >= 35 -> ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
            sdkInt >= Build.VERSION_CODES.Q -> ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            else -> 0
        }

        /**
         * Pure-JVM helper: returns true only when no sync, job, queue, or active music session
         * remains so the Foreground Service stops immediately with zero idle footprint.
         */
        internal fun shouldStopSyncFgs(
            hasActiveSync: Boolean,
            hasActiveJob: Boolean,
            hasQueuedJobs: Boolean,
            isMusicSessionActive: Boolean,
        ): Boolean = !hasActiveSync && !hasActiveJob && !hasQueuedJobs && !isMusicSessionActive

        fun startSyncService(context: Context, title: String, body: String) {
            runCatching {
                val intent = Intent(context, SubcolabForegroundService::class.java).apply {
                    action = ACTION_START_SYNC
                    putExtra(EXTRA_SYNC_TITLE, title)
                    putExtra(EXTRA_SYNC_BODY, body)
                }
                ContextCompat.startForegroundService(context, intent)
            }.onFailure { err ->
                AppLogger.w(TAG, "startSyncService failed: ${err.message}")
            }
        }

        fun updateSyncNotification(context: Context, title: String, body: String) {
            runCatching {
                val intent = Intent(context, SubcolabForegroundService::class.java).apply {
                    action = ACTION_UPDATE_SYNC
                    putExtra(EXTRA_SYNC_TITLE, title)
                    putExtra(EXTRA_SYNC_BODY, body)
                }
                context.startService(intent)
            }.onFailure { err ->
                AppLogger.w(TAG, "updateSyncNotification failed: ${err.message}")
            }
        }

        fun stopSyncService(context: Context) {
            runCatching {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.cancel(NOTIFICATION_SYNC_ID)
            }
            runCatching {
                val intent = Intent(context, SubcolabForegroundService::class.java).apply {
                    action = ACTION_STOP_SYNC
                }
                context.startService(intent)
            }.onFailure { err ->
                AppLogger.w(TAG, "stopSyncService failed: ${err.message}")
            }
        }

        fun postQuietInfoNotification(context: Context, title: String, body: String) {
            runCatching {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                val notif = NotificationCompat.Builder(context, SubcolabApp.CHANNEL_PROGRESS_ID)
                    .setSmallIcon(R.drawable.ic_stat_subcolab)
                    .setContentTitle(title)
                    .setContentText(body)
                    .setSilent(true)
                    .setAutoCancel(true)
                    .setPriority(NotificationCompat.PRIORITY_LOW)
                    .build()
                nm.notify(NOTIFICATION_IDLE_COLAB_ID, notif)
            }
        }

        fun startMusicService(context: Context) {
            runCatching {
                val intent = Intent(context, SubcolabForegroundService::class.java).apply {
                    action = ACTION_MUSIC_START
                }
                ContextCompat.startForegroundService(context, intent)
            }.onFailure { err ->
                AppLogger.w(TAG, "startMusicService failed: ${err.message}")
            }
        }

        fun cancelMusicNotification(context: Context) {
            runCatching {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.cancel(NOTIFICATION_MUSIC_ID)
            }
        }

        fun queuedNotificationId(queueId: String): Int =
            NOTIFICATION_QUEUED_BASE_ID + ((queueId.hashCode() and 0x7FFFFFFF) % 900)

        fun cancelReadyNotification(context: Context) {
            runCatching {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.cancel(NOTIFICATION_READY_ID)
            }
        }

        fun cancelQueuedNotification(context: Context, queueId: String) {
            if (queueId.isBlank()) return
            val id = queuedNotificationId(queueId)
            synchronized(activeQueuedNotificationIds) {
                activeQueuedNotificationIds.remove(id)
            }
            runCatching {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.cancel(id)
            }
        }

        fun cancelAllQueuedNotifications(context: Context) {
            val ids = synchronized(activeQueuedNotificationIds) {
                val copy = activeQueuedNotificationIds.toList()
                activeQueuedNotificationIds.clear()
                copy
            }
            runCatching {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                ids.forEach { nm.cancel(it) }
            }
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var wakeLock: PowerManager.WakeLock? = null
    private var syncWakeLock: PowerManager.WakeLock? = null
    private var activeSyncNotificationActive = false
    private lateinit var notificationManager: NotificationManager
    private lateinit var floatingMusicOverlay: FloatingMusicOverlay

    private var overlayDismissedForBg = false
    private var lastRearmSeq = 0L
    private var lastMusicNotifSignature: String? = null
    private var musicNotifJob: Job? = null
    private var cachedArtPath: String? = null
    private var cachedArtBitmap: Bitmap? = null
    private var mediaSessionCompat: MediaSessionCompat? = null

    private fun acquireWakeLockIfNeeded() {
        runCatching {
            if (wakeLock?.isHeld == true) return
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Subcolab::T4WorkerWakeLock").apply {
                setReferenceCounted(false)
                acquire(4 * 60 * 60 * 1000L) // up to 4h max safety timeout
            }
        }
    }

    private fun releaseWakeLockSafely() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null
    }

    private fun acquireSyncWakeLockIfNeeded() {
        runCatching {
            if (syncWakeLock?.isHeld == true) return
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            syncWakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Subcolab::SyncPipelineWakeLock").apply {
                setReferenceCounted(false)
                acquire(SYNC_WAKE_LOCK_TIMEOUT_MS) // strictly timeout-bounded partial wake lock (no screen-on)
            }
        }.onFailure { err ->
            AppLogger.w(TAG, "acquireSyncWakeLock failed: ${err.message}")
        }
    }

    private fun releaseSyncWakeLockSafely() {
        runCatching {
            if (syncWakeLock?.isHeld == true) syncWakeLock?.release()
        }
        syncWakeLock = null
    }

    private fun stopServiceIfIdle(app: SubcolabApp) {
        if (shouldStopSyncFgs(
                hasActiveSync = app.coordinator.hasActiveSync(),
                hasActiveJob = app.coordinator.hasActiveJob(),
                hasQueuedJobs = app.coordinator.hasQueuedJobs(),
                isMusicSessionActive = app.musicController.isSessionActive(),
            )
        ) {
            activeSyncNotificationActive = false
            releaseWakeLockSafely()
            releaseSyncWakeLockSafely()
            stopSelf()
        }
    }

    override fun onCreate() {
        super.onCreate()
        AppLogger.i(TAG, "onCreate")
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val app = application as SubcolabApp
        mediaSessionCompat = MediaSessionCompat(this, "SUBCOLAB_Music").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() { app.musicController.togglePlayPause() }
                override fun onPause() { app.musicController.togglePlayPause() }
                override fun onSkipToNext() { app.musicController.next() }
                override fun onSkipToPrevious() { app.musicController.previous() }
                override fun onStop() { app.musicController.stopAndClear() }
                override fun onSeekTo(pos: Long) { app.musicController.seekTo(pos) }
                override fun onRewind() { app.musicController.seekBy(-MusicPlaybackController.SKIP_STEP_MS) }
                override fun onFastForward() { app.musicController.seekBy(MusicPlaybackController.SKIP_STEP_MS) }
                override fun onCustomAction(action: String?, extras: Bundle?) {
                    resolveSeekDeltaForAction(action)?.let { deltaMs ->
                        app.musicController.seekBy(deltaMs)
                    }
                }
            })
            isActive = true
        }

        floatingMusicOverlay = FloatingMusicOverlay(
            context = this,
            musicController = app.musicController,
            onDismissRequested = {
                overlayDismissedForBg = true
            },
        ).apply {
            updateOpacity(app.settingsRepository.settings.value.floatingBarOpacity)
        }

        if (app.coordinator.hasActiveSync()) {
            acquireSyncWakeLockIfNeeded()
            promoteSyncToForeground(
                title = "SUBCOLAB Sync",
                body = "Preparing audio for sync...",
            )
        } else if (app.coordinator.hasActiveJob() || app.coordinator.hasQueuedJobs()) {
            acquireWakeLockIfNeeded()
            promoteToForeground(
                title = "SUBCOLAB",
                body = "Starting background task...",
            )
        } else if (app.musicController.isSessionActive()) {
            promoteMusicToForeground(app.musicController.state.value, cachedArtBitmap)
        } else {
            promoteToForeground(
                title = "SUBCOLAB",
                body = "Ready",
            )
            stopServiceIfIdle(app)
        }

        app.coordinator.attachServiceCallbacks(
            onProgressNotify = { title, body, ongoing ->
                runCatching {
                    val stillOngoing = ongoing || app.coordinator.hasQueuedJobs()
                    if (!stillOngoing) {
                        releaseWakeLockSafely()
                        val musicState = app.musicController.state.value
                        if (musicState.isPlaying) {
                            promoteMusicToForeground(musicState, cachedArtBitmap)
                        } else {
                            stopForeground(STOP_FOREGROUND_DETACH)
                        }
                    }
                    notificationManager.notify(
                        NOTIFICATION_PROGRESS_ID,
                        buildProgressNotification(title, body, stillOngoing),
                    )
                    if (!stillOngoing) {
                        stopServiceIfIdle(app)
                    }
                }.onFailure { err ->
                    AppLogger.w(TAG, "Progress notify failed", err)
                }
            },
            onPlayerReadyNotify = { titleSlug, cueCount, isComplete, isLiveStream, useFullScreenIntent ->
                runCatching {
                    if (isComplete && !app.coordinator.hasQueuedJobs()) {
                        releaseWakeLockSafely()
                        val musicState = app.musicController.state.value
                        if (musicState.isPlaying) {
                            promoteMusicToForeground(musicState, cachedArtBitmap)
                        } else {
                            stopForeground(STOP_FOREGROUND_DETACH)
                        }
                        notificationManager.cancel(NOTIFICATION_PROGRESS_ID)
                    }
                    postPlayerReadyNotification(titleSlug, cueCount, isComplete, isLiveStream, useFullScreenIntent)
                    if (isComplete) {
                        stopServiceIfIdle(app)
                    }
                }.onFailure { err ->
                    AppLogger.w(TAG, "PlayerReady notify failed", err)
                }
            },
            onQueuedReadyNotify = { queueId, titleSlug, cueCount, isComplete, isLiveStream ->
                runCatching {
                    postQueuedReadyNotification(queueId, titleSlug, cueCount, isComplete, isLiveStream)
                }.onFailure { err ->
                    AppLogger.w(TAG, "QueuedReady notify failed", err)
                }
            },
        )

        app.musicController.setServiceCallbacks(
            onUpdated = { musicState ->
                handleMusicStateUpdate(app, musicState)
            },
            onStopped = {
                lastMusicNotifSignature = null
                floatingMusicOverlay.dismiss()
                cancelMusicNotification(this)
                if (!app.coordinator.hasActiveJob() && !app.coordinator.hasQueuedJobs()) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                }
                stopServiceIfIdle(app)
            },
        )

        // Observe foreground/Audio-tab state + playback activity to drive FloatingMusicOverlay cleanly
        // without collecting full position ticks when in-app, disabled, or dismissed.
        @OptIn(ExperimentalCoroutinesApi::class)
        serviceScope.launch {
            val musicActivePairFlow = app.musicController.state
                .map { it.isActiveSession to it.isPlaying }
                .distinctUntilChanged()
            val floatingPrefsFlow = app.settingsRepository.settings
                .map { it.floatingBarOpacity to it.floatingMusicBarEnabled }
                .distinctUntilChanged()

            combine(
                SubcolabApp.isAppInForegroundFlow,
                SubcolabApp.isMainActivityForegroundFlow,
                SubcolabApp.isAudioTabSelectedFlow,
                SubcolabApp.floatingBarRearmSeq,
                combine(floatingPrefsFlow, musicActivePairFlow) { prefs, activePair -> prefs to activePair },
            ) { inFg, mainInFg, audioTabSelected, rearmSeq, (prefs, activePair) ->
                val (opacity, barEnabled) = prefs
                val (isActive, isPlaying) = activePair
                floatingMusicOverlay.updateOpacity(opacity)
                if (mainInFg && audioTabSelected) {
                    overlayDismissedForBg = false
                }
                if (rearmSeq != lastRearmSeq) {
                    lastRearmSeq = rearmSeq
                    overlayDismissedForBg = false
                }
                if (!isActive) {
                    overlayDismissedForBg = false
                }
                !inFg &&
                    barEnabled &&
                    !overlayDismissedForBg &&
                    isActive &&
                    (isPlaying || floatingMusicOverlay.isShowing)
            }
                .distinctUntilChanged()
                .flatMapLatest { shouldShow ->
                    if (shouldShow) {
                        app.musicController.state
                    } else {
                        flowOf(null)
                    }
                }
                .collect { musicState ->
                    if (musicState == null || !Settings.canDrawOverlays(this@SubcolabForegroundService)) {
                        if (floatingMusicOverlay.isShowing) {
                            floatingMusicOverlay.dismiss()
                        }
                    } else {
                        floatingMusicOverlay.showOrUpdate(musicState)
                    }
                }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as SubcolabApp
        when (intent?.action) {
            ACTION_START_SYNC -> {
                val title = intent.getStringExtra(EXTRA_SYNC_TITLE)?.takeIf { it.isNotBlank() } ?: "SUBCOLAB Sync"
                val body = intent.getStringExtra(EXTRA_SYNC_BODY)?.takeIf { it.isNotBlank() } ?: "Preparing audio..."
                acquireSyncWakeLockIfNeeded()
                promoteSyncToForeground(title = title, body = body)
            }
            ACTION_UPDATE_SYNC -> {
                val title = intent.getStringExtra(EXTRA_SYNC_TITLE)?.takeIf { it.isNotBlank() } ?: "SUBCOLAB Sync"
                val body = intent.getStringExtra(EXTRA_SYNC_BODY)?.takeIf { it.isNotBlank() } ?: "Syncing..."
                if (app.coordinator.hasActiveSync() || activeSyncNotificationActive) {
                    notificationManager.notify(
                        NOTIFICATION_SYNC_ID,
                        buildSyncNotification(title, body),
                    )
                }
            }
            ACTION_CANCEL_SYNC -> {
                AppLogger.i(TAG, "ACTION_CANCEL_SYNC received from notification")
                activeSyncNotificationActive = false
                app.coordinator.cancelAllSyncJobs()
                releaseSyncWakeLockSafely()
                notificationManager.cancel(NOTIFICATION_SYNC_ID)
                val musicState = app.musicController.state.value
                if (!app.coordinator.hasActiveJob() && !app.coordinator.hasQueuedJobs()) {
                    if (musicState.isPlaying) {
                        promoteMusicToForeground(musicState, cachedArtBitmap)
                    } else {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                    }
                }
                stopServiceIfIdle(app)
            }
            ACTION_STOP_SYNC -> {
                activeSyncNotificationActive = false
                releaseSyncWakeLockSafely()
                notificationManager.cancel(NOTIFICATION_SYNC_ID)
                val musicState = app.musicController.state.value
                if (!app.coordinator.hasActiveJob() && !app.coordinator.hasQueuedJobs()) {
                    if (musicState.isPlaying) {
                        promoteMusicToForeground(musicState, cachedArtBitmap)
                    } else {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                    }
                }
                stopServiceIfIdle(app)
            }
            ACTION_START_JOB -> {
                acquireWakeLockIfNeeded()
                promoteToForeground(
                    title = "SUBCOLAB",
                    body = app.coordinator.state.value.statusMessage.ifBlank {
                        "Running background download..."
                    },
                )
            }
            ACTION_CANCEL_JOB -> app.coordinator.cancelCurrentJob()
            ACTION_STOP_GPU -> {
                app.coordinator.stopT4Gpu()
                releaseWakeLockSafely()
                stopServiceIfIdle(app)
            }
            ACTION_DISMISS_READY -> {
                cancelReadyNotification(this)
                app.coordinator.dismissReadyPrompt()
            }
            ACTION_MUSIC_START -> {
                val st = app.musicController.state.value
                if (st.isActiveSession) {
                    handleMusicStateUpdate(app, st)
                } else {
                    promoteMusicToForeground(st, cachedArtBitmap)
                    stopServiceIfIdle(app)
                }
            }
            ACTION_MUSIC_PREV -> {
                if (!app.coordinator.hasActiveJob()) {
                    promoteMusicToForeground(app.musicController.state.value, cachedArtBitmap)
                }
                app.musicController.previous()
            }
            ACTION_MUSIC_TOGGLE -> {
                if (!app.coordinator.hasActiveJob()) {
                    promoteMusicToForeground(app.musicController.state.value, cachedArtBitmap)
                }
                app.musicController.togglePlayPause()
            }
            ACTION_MUSIC_NEXT -> {
                if (!app.coordinator.hasActiveJob()) {
                    promoteMusicToForeground(app.musicController.state.value, cachedArtBitmap)
                }
                app.musicController.next()
            }
            ACTION_SEEK_BACK_10S -> {
                if (!app.coordinator.hasActiveJob()) {
                    promoteMusicToForeground(app.musicController.state.value, cachedArtBitmap)
                }
                app.musicController.seekBy(-MusicPlaybackController.SKIP_STEP_MS)
            }
            ACTION_SEEK_FORWARD_10S -> {
                if (!app.coordinator.hasActiveJob()) {
                    promoteMusicToForeground(app.musicController.state.value, cachedArtBitmap)
                }
                app.musicController.seekBy(MusicPlaybackController.SKIP_STEP_MS)
            }
            ACTION_MUSIC_STOP -> {
                app.musicController.stopAndClear()
            }
        }
        return START_NOT_STICKY
    }

    private fun handleMusicStateUpdate(app: SubcolabApp, musicState: MusicPlaybackState) {
        if (!musicState.isActiveSession) {
            musicNotifJob?.cancel()
            lastMusicNotifSignature = null
            floatingMusicOverlay.dismiss()
            cancelMusicNotification(this)
            stopServiceIfIdle(app)
            return
        }

        val track = musicState.currentTrack
        val downloadBusy = app.coordinator.hasActiveJob() || app.coordinator.hasQueuedJobs()
        val sig = "${track?.id}|${track?.title}|${track?.artist}|${track?.coverArtPath}|" +
            "${musicState.isPlaying}|${musicState.isPaused}|${musicState.isShuffle}|${musicState.repeatMode}|" +
            "${musicState.queue.size}|${musicState.currentIndex}|$downloadBusy"

        if (sig == lastMusicNotifSignature) {
            updateMediaSessionPlaybackStateOnly(musicState)
            return
        }
        lastMusicNotifSignature = sig

        val artPath = track?.coverArtPath
        musicNotifJob?.cancel()
        musicNotifJob = serviceScope.launch {
            val artBmp = resolveArtBitmap(artPath)
            val notif = buildMusicNotification(musicState, artBmp)

            if (musicState.isPlaying && !downloadBusy) {
                promoteMusicToForeground(musicState, artBmp)
            } else {
                if (!downloadBusy && !musicState.isPlaying) {
                    stopForeground(STOP_FOREGROUND_DETACH)
                }
                notificationManager.notify(NOTIFICATION_MUSIC_ID, notif)
            }
        }
    }

    private suspend fun resolveArtBitmap(artPath: String?): Bitmap? {
        if (artPath.isNullOrBlank()) {
            cachedArtPath = null
            cachedArtBitmap = null
            return null
        }
        if (artPath == cachedArtPath && cachedArtBitmap?.isRecycled == false) {
            return cachedArtBitmap
        }
        val decoded = ImageBitmapCache.loadBitmap(artPath, maxSizePx = 256)
        cachedArtPath = artPath
        cachedArtBitmap = decoded
        return decoded
    }

    private fun promoteMusicToForeground(state: MusicPlaybackState, artBitmap: Bitmap?) {
        val notification = buildMusicNotification(state, artBitmap)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_MUSIC_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
                )
            } else {
                startForeground(NOTIFICATION_MUSIC_ID, notification)
            }
        }.onFailure { err ->
            AppLogger.w(TAG, "promoteMusicToForeground failed: ${err.message}")
        }
    }

    private fun buildMusicNotification(state: MusicPlaybackState, artBitmap: Bitmap?): Notification {
        val track = state.currentTrack
        val openAudioPending = PendingIntent.getActivity(
            this,
            30,
            MainActivity.createOpenAudioIntent(this),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val back10Pending = serviceActionPendingIntent(35, ACTION_SEEK_BACK_10S)
        val prevPending = serviceActionPendingIntent(31, ACTION_MUSIC_PREV)
        val togglePending = serviceActionPendingIntent(32, ACTION_MUSIC_TOGGLE)
        val nextPending = serviceActionPendingIntent(33, ACTION_MUSIC_NEXT)
        val fwd10Pending = serviceActionPendingIntent(36, ACTION_SEEK_FORWARD_10S)
        val stopPending = PendingIntent.getBroadcast(
            this,
            34,
            Intent(this, ReadyDismissReceiver::class.java).apply { action = ACTION_MUSIC_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val title = track?.title ?: "SUBCOLAB Music"
        val queueInfo = if (state.queue.size > 1 && state.currentIndex >= 0) {
            " • ${state.currentIndex + 1}/${state.queue.size}"
        } else ""
        val subtitle = (track?.artist?.takeIf { it.isNotBlank() } ?: "Audio Track") + queueInfo

        updateMediaSessionState(state, artBitmap, title, subtitle)

        val builder = NotificationCompat.Builder(this, SubcolabApp.CHANNEL_MUSIC_ID)
            .setSmallIcon(R.drawable.ic_stat_subcolab)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setContentIntent(openAudioPending)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(state.isPlaying)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setDeleteIntent(stopPending)
            .addAction(R.drawable.ic_replay_10, "Back 10s", back10Pending)
            .addAction(R.drawable.ic_music_prev, "Prev", prevPending)
            .addAction(
                if (state.isPlaying) R.drawable.ic_music_pause else R.drawable.ic_music_play,
                if (state.isPlaying) "Pause" else "Play",
                togglePending,
            )
            .addAction(R.drawable.ic_music_next, "Next", nextPending)
            .addAction(R.drawable.ic_forward_10, "Forward 10s", fwd10Pending)

        val compactIndices = resolveCompactViewIndices(actionCount = 5)
        mediaSessionCompat?.let { session ->
            builder.setStyle(
                MediaStyle()
                    .setMediaSession(session.sessionToken)
                    .setShowActionsInCompactView(*compactIndices),
            )
        }

        if (artBitmap != null) {
            builder.setLargeIcon(artBitmap)
        }
        return builder.build()
    }

    private fun updateMediaSessionPlaybackStateOnly(state: MusicPlaybackState) {
        val session = mediaSessionCompat ?: return
        runCatching {
            val pbState = when {
                state.isPlaying -> PlaybackStateCompat.STATE_PLAYING
                state.isActiveSession -> PlaybackStateCompat.STATE_PAUSED
                else -> PlaybackStateCompat.STATE_STOPPED
            }
            val actions = PlaybackStateCompat.ACTION_PLAY or
                PlaybackStateCompat.ACTION_PAUSE or
                PlaybackStateCompat.ACTION_PLAY_PAUSE or
                PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
                PlaybackStateCompat.ACTION_STOP or
                PlaybackStateCompat.ACTION_SEEK_TO or
                PlaybackStateCompat.ACTION_REWIND or
                PlaybackStateCompat.ACTION_FAST_FORWARD
            session.setPlaybackState(
                PlaybackStateCompat.Builder()
                    .setActions(actions)
                    .addCustomAction(
                        PlaybackStateCompat.CustomAction.Builder(
                            ACTION_SEEK_BACK_10S,
                            "Back 10s",
                            R.drawable.ic_replay_10,
                        ).build(),
                    )
                    .addCustomAction(
                        PlaybackStateCompat.CustomAction.Builder(
                            ACTION_SEEK_FORWARD_10S,
                            "Forward 10s",
                            R.drawable.ic_forward_10,
                        ).build(),
                    )
                    .setState(pbState, state.positionMs.coerceAtLeast(0L), state.playbackSpeed)
                    .build(),
            )
            session.isActive = state.isActiveSession
        }
    }

    private fun updateMediaSessionState(
        state: MusicPlaybackState,
        artBitmap: Bitmap?,
        title: String,
        subtitle: String,
    ) {
        val session = mediaSessionCompat ?: return
        updateMediaSessionPlaybackStateOnly(state)
        runCatching {
            val dur = state.durationMs.coerceAtLeast(state.currentTrack?.durationMs ?: 0L).coerceAtLeast(0L)
            val metaBuilder = MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, title)
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, subtitle)
                .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, state.currentTrack?.album ?: "SUBCOLAB")
                .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, dur)
            if (artBitmap != null && !artBitmap.isRecycled) {
                metaBuilder.putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, artBitmap)
            }
            session.setMetadata(metaBuilder.build())
        }
    }

    private fun serviceActionPendingIntent(requestCode: Int, actionStr: String): PendingIntent {
        val intent = Intent(this, SubcolabForegroundService::class.java).apply { action = actionStr }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            PendingIntent.getForegroundService(
                this,
                requestCode,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        } else {
            PendingIntent.getService(
                this,
                requestCode,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }
    }

    private fun promoteToForeground(title: String, body: String) {
        val notification = buildProgressNotification(
            title = title,
            body = body,
            ongoing = true,
        )
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_PROGRESS_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC or
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
                )
            } else {
                startForeground(NOTIFICATION_PROGRESS_ID, notification)
            }
        }.onFailure { err ->
            AppLogger.e(TAG, "startForeground failed", err)
        }
    }

    private fun promoteSyncToForeground(title: String, body: String) {
        activeSyncNotificationActive = true
        val notification = buildSyncNotification(title = title, body = body)
        runCatching {
            val fgsType = resolveSyncFgsType(Build.VERSION.SDK_INT)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && fgsType != 0) {
                startForeground(NOTIFICATION_SYNC_ID, notification, fgsType)
            } else {
                startForeground(NOTIFICATION_SYNC_ID, notification)
            }
        }.onFailure { err ->
            AppLogger.e(TAG, "promoteSyncToForeground failed", err)
            // Fallback to dataSync type if OEM rejects mediaProcessing in a rare edge case
            if (Build.VERSION.SDK_INT >= 35) {
                runCatching {
                    startForeground(
                        NOTIFICATION_SYNC_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
                    )
                }.onFailure { fallbackErr ->
                    AppLogger.e(TAG, "promoteSyncToForeground dataSync fallback failed", fallbackErr)
                }
            }
        }
    }

    private fun buildSyncNotification(title: String, body: String): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            40,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val cancelSyncIntent = PendingIntent.getService(
            this,
            41,
            Intent(this, SubcolabForegroundService::class.java).apply {
                action = ACTION_CANCEL_SYNC
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, SubcolabApp.CHANNEL_PROGRESS_ID)
            .setSmallIcon(R.drawable.ic_stat_subcolab)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .addAction(0, "Cancel Sync", cancelSyncIntent)
            .build()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        AppLogger.w(TAG, "onTimeout(startId=$startId, fgsType=$fgsType) — cancelling active sync and stopping FGS")
        val app = application as? SubcolabApp
        activeSyncNotificationActive = false
        app?.coordinator?.cancelAllSyncJobs()
        releaseSyncWakeLockSafely()
        releaseWakeLockSafely()
        runCatching { notificationManager.cancel(NOTIFICATION_SYNC_ID) }
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf(startId)
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val app = application as? SubcolabApp
        app?.musicController?.flushPodcastCheckpoint(flushDisk = true)
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        AppLogger.i(TAG, "onDestroy")
        val app = application as SubcolabApp
        app.musicController.flushPodcastCheckpoint(flushDisk = true)
        app.coordinator.detachServiceCallbacks()
        app.musicController.clearServiceCallbacks()
        floatingMusicOverlay.dismiss()
        runCatching {
            mediaSessionCompat?.isActive = false
            mediaSessionCompat?.release()
        }
        mediaSessionCompat = null
        serviceScope.cancel()
        releaseSyncWakeLockSafely()
        releaseWakeLockSafely()
        activeSyncNotificationActive = false
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun buildProgressNotification(
        title: String,
        body: String,
        ongoing: Boolean,
    ): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val builder = NotificationCompat.Builder(this, SubcolabApp.CHANNEL_PROGRESS_ID)
            .setSmallIcon(R.drawable.ic_stat_subcolab)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(openAppIntent)
            .setOngoing(ongoing)
            .setOnlyAlertOnce(true)
            .setAutoCancel(!ongoing)

        if (ongoing) {
            val cancelIntent = PendingIntent.getService(
                this,
                1,
                Intent(this, SubcolabForegroundService::class.java).apply { action = ACTION_CANCEL_JOB },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val stopGpuIntent = PendingIntent.getService(
                this,
                2,
                Intent(this, SubcolabForegroundService::class.java).apply { action = ACTION_STOP_GPU },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            builder.addAction(0, "Cancel Job", cancelIntent)
            builder.addAction(0, "Stop T4 GPU", stopGpuIntent)
        }
        return builder.build()
    }

    private fun postPlayerReadyNotification(
        titleSlug: String,
        cueCount: Int,
        isComplete: Boolean,
        isLiveStream: Boolean,
        useFullScreenIntent: Boolean,
    ) {
        val openPlayerPending = PendingIntent.getActivity(
            this,
            3,
            MainActivity.createOpenPlayerIntent(this),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val laterPending = PendingIntent.getBroadcast(
            this,
            4,
            Intent(this, ReadyDismissReceiver::class.java).apply { action = ACTION_DISMISS_READY },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val cleanTitle = titleSlug.replace('_', ' ')
        val titleText = when {
            isComplete -> "Ready to watch ($cueCount cues)"
            isLiveStream -> "Live Stream Ready — Watch Now ($cueCount cues)"
            else -> "Ready to Watch ($cueCount cues)"
        }
        val bodyText = when {
            isComplete -> "$cleanTitle\nSaved to Downloads/SUBCOLAB/"
            isLiveStream -> "$cleanTitle\nSmooth live stream ready while remaining subtitles translate"
            else -> "$cleanTitle\nPlay from start while remaining chunks finish in background"
        }
        val builder = NotificationCompat.Builder(this, SubcolabApp.CHANNEL_READY_ID)
            .setSmallIcon(R.drawable.ic_stat_subcolab)
            .setContentTitle(titleText)
            .setContentText(cleanTitle)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bodyText))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(if (useFullScreenIntent) NotificationCompat.CATEGORY_CALL else NotificationCompat.CATEGORY_RECOMMENDATION)
            .setAutoCancel(true)
            .setContentIntent(openPlayerPending)
            .addAction(0, "Watch Now", openPlayerPending)
            .addAction(0, "Later", laterPending)

        if (useFullScreenIntent) {
            builder.setFullScreenIntent(openPlayerPending, true)
        }
        notificationManager.notify(NOTIFICATION_READY_ID, builder.build())
    }

    private fun postQueuedReadyNotification(
        queueId: String,
        titleSlug: String,
        cueCount: Int,
        isComplete: Boolean,
        isLiveStream: Boolean,
    ) {
        val notifId = queuedNotificationId(queueId)
        synchronized(activeQueuedNotificationIds) {
            activeQueuedNotificationIds.add(notifId)
        }
        val baseReq = 2000 + ((queueId.hashCode() and 0x7FFFFFFF) % 4000) * 2
        val watchNowPending = PendingIntent.getActivity(
            this,
            baseReq,
            MainActivity.createSwitchToQueuedIntent(this, queueId),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val cancelQueuedPending = PendingIntent.getBroadcast(
            this,
            baseReq + 1,
            Intent(this, ReadyDismissReceiver::class.java).apply {
                action = ACTION_CANCEL_QUEUED
                putExtra(EXTRA_QUEUE_ID, queueId)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val cleanTitle = titleSlug.replace('_', ' ')
        val titleText = "Queued video open to Watch Now ($cueCount cues)"
        val bodyText = when {
            isComplete -> "$cleanTitle — Ready. Tap Watch Now to switch, or Cancel Job to cancel and start next queued video."
            isLiveStream -> "$cleanTitle — Live stream ready ($cueCount cues). Tap Watch Now to switch, or Cancel Job to cancel and start next queued video."
            else -> "$cleanTitle — Ready ($cueCount cues). Tap Watch Now to switch or Cancel Job."
        }
        val builder = NotificationCompat.Builder(this, SubcolabApp.CHANNEL_READY_ID)
            .setSmallIcon(R.drawable.ic_stat_subcolab)
            .setContentTitle(titleText)
            .setContentText(cleanTitle)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bodyText))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .setAutoCancel(true)
            .setContentIntent(watchNowPending)
            .addAction(0, "Watch Now", watchNowPending)
            .addAction(0, "Cancel Job", cancelQueuedPending)

        notificationManager.notify(notifId, builder.build())
    }
}
