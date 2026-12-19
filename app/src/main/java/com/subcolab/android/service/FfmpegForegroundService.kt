package com.subcolab.android.service

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.subcolab.android.MainActivity
import com.subcolab.android.R
import com.subcolab.android.SubcolabApp
import com.subcolab.android.util.AppLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Dedicated `mediaProcessing` Foreground Service for on-demand FFmpeg Cut & Merge jobs.
 *
 * Zero-idle guarantee:
 * - Started strictly when an FFmpeg job begins; NEVER kept alive when idle.
 * - Calls `startForeground()` immediately in `onStartCommand()`.
 * - Acquires a partial WakeLock only while a job is running and releases it in `onDestroy()`/`finally`.
 * - Handles Android 15+ `onTimeout(startId, fgsType)` by terminating the native FFmpeg subprocess,
 *   cleaning up foreground state, and calling `stopSelf(startId)` immediately.
 */
class FfmpegForegroundService : Service() {

    companion object {
        private const val TAG = "FfmpegFgService"
        const val ACTION_START = "com.subcolab.android.ffmpeg.START"
        const val ACTION_CANCEL = "com.subcolab.android.ffmpeg.CANCEL"
        const val ACTION_STOP = "com.subcolab.android.ffmpeg.STOP"
        private const val NOTIFICATION_PROGRESS_ID = 2001
        private const val NOTIFICATION_COMPLETE_ID = 2002
        private const val MAX_WAKELOCK_MS = 2L * 60L * 60L * 1000L

        fun start(context: Context) {
            runCatching {
                val intent = Intent(context, FfmpegForegroundService::class.java).apply {
                    action = ACTION_START
                }
                ContextCompat.startForegroundService(context, intent)
            }.onFailure { err ->
                AppLogger.w(TAG, "start failed: ${err.message}")
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, FfmpegForegroundService::class.java))
            }
        }

        fun postCompletionNotification(context: Context, title: String, body: String) {
            runCatching {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                val openApp = PendingIntent.getActivity(
                    context,
                    202,
                    MainActivity.createOpenFfmpegTabIntent(context),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                val notif = NotificationCompat.Builder(context, SubcolabApp.CHANNEL_READY_ID)
                    .setSmallIcon(R.drawable.ic_stat_subcolab)
                    .setContentTitle(title)
                    .setContentText(body)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                    .setContentIntent(openApp)
                    .setAutoCancel(true)
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                    .build()
                nm.notify(NOTIFICATION_COMPLETE_ID, notif)
            }
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var notificationManager: NotificationManager
    private var wakeLock: PowerManager.WakeLock? = null
    private var observerStarted = false
    private var lastRenderedPct = -1
    private var lastRenderedStatus = ""

    override fun onCreate() {
        super.onCreate()
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as SubcolabApp
        when (intent?.action) {
            ACTION_CANCEL -> {
                promoteImmediately(app.ffmpegJobManager.state.value)
                app.ffmpegJobManager.cancelCurrentJob(
                    reason = "Cancelled from notification",
                    cancelReason = FfmpegCancelReason.USER_CANCEL,
                )
                releaseWakeLock()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf(startId)
                return START_NOT_STICKY
            }
            ACTION_STOP -> {
                releaseWakeLock()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf(startId)
                return START_NOT_STICKY
            }
            else -> {
                val snapshot = app.ffmpegJobManager.state.value
                promoteImmediately(snapshot)
                if (!snapshot.isRunning) {
                    releaseWakeLock()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
                acquireWakeLock()
                observeJobState(app, startId)
            }
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        AppLogger.w(TAG, "mediaProcessing FGS timed out (startId=$startId, type=$fgsType); terminating FFmpeg subprocess")
        val app = application as? SubcolabApp
        app?.ffmpegJobManager?.cancelCurrentJob(
            reason = "Stopped safely due to Android processing time limit",
            cancelReason = FfmpegCancelReason.FGS_TIMEOUT,
        )
        releaseWakeLock()
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf(startId)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        releaseWakeLock()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun acquireWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) return
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Subcolab::FfmpegJobWakeLock").apply {
                setReferenceCounted(false)
                acquire(MAX_WAKELOCK_MS)
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null
    }

    private fun observeJobState(app: SubcolabApp, startId: Int) {
        if (observerStarted) return
        observerStarted = true
        serviceScope.launch {
            app.ffmpegJobManager.state.collect { st ->
                if (!st.isRunning) {
                    releaseWakeLock()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf(startId)
                    return@collect
                }
                val pct = (st.progress * 100f).toInt().coerceIn(0, 99)
                val statusKey = st.statusText
                if (pct != lastRenderedPct || statusKey != lastRenderedStatus) {
                    lastRenderedPct = pct
                    lastRenderedStatus = statusKey
                    runCatching {
                        notificationManager.notify(NOTIFICATION_PROGRESS_ID, buildProgressNotification(st))
                    }
                }
            }
        }
    }

    private fun promoteImmediately(state: FfmpegJobState) {
        val notif = buildProgressNotification(state)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                startForeground(
                    NOTIFICATION_PROGRESS_ID,
                    notif,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING,
                )
            } else {
                startForeground(NOTIFICATION_PROGRESS_ID, notif)
            }
        }.onFailure { err ->
            AppLogger.e(TAG, "startForeground(mediaProcessing) failed", err)
        }
    }

    private fun buildProgressNotification(state: FfmpegJobState): Notification {
        val openApp = PendingIntent.getActivity(
            this,
            200,
            MainActivity.createOpenFfmpegTabIntent(this),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val cancelPending = PendingIntent.getService(
            this,
            201,
            Intent(this, FfmpegForegroundService::class.java).apply { action = ACTION_CANCEL },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val pct = (state.progress * 100f).toInt().coerceIn(0, 99)
        val title = "FFmpeg ${state.mode.badgeLabel} ($pct%)"
        val body = state.statusText.ifBlank {
            state.outputNames.firstOrNull() ?: "Processing media..."
        }
        return NotificationCompat.Builder(this, SubcolabApp.CHANNEL_PROGRESS_ID)
            .setSmallIcon(R.drawable.ic_stat_subcolab)
            .setContentTitle(title)
            .setContentText(body)
            .setProgress(100, pct, pct == 0)
            .setContentIntent(openApp)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .addAction(0, "Cancel", cancelPending)
            .build()
    }
}
