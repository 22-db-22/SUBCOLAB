package com.subcolab.android

import android.app.Activity
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.os.Bundle
import com.subcolab.android.colab.ColabAuthManager
import com.subcolab.android.colab.ColabClient
import com.subcolab.android.data.AppPrivateStateStore
import com.subcolab.android.data.SettingsRepository
import com.subcolab.android.gemini.GeminiClient
import com.subcolab.android.gemini.GeminiModelRegistry
import com.subcolab.android.gemini.SubtitleEngineRouter
import com.subcolab.android.media.StreamExtractor
import com.subcolab.android.player.MusicPlaybackController
import com.subcolab.android.service.FfmpegJobManager
import com.subcolab.android.service.SubcolabCoordinator
import com.subcolab.android.service.SubcolabForegroundService
import com.subcolab.android.util.AppLogger
import com.subcolab.android.util.CoverTintCache
import com.subcolab.android.util.ImageBitmapCache
import com.subcolab.android.util.SubtitleManager
import com.subcolab.android.util.TempCacheSweeper
import com.subcolab.android.vault.HiddenVaultManager
import com.subcolab.android.vault.VaultPinStore
import com.yausername.aria2c.Aria2c
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger

class SubcolabApp : Application() {

    companion object {
        const val CHANNEL_PROGRESS_ID = "subcolab_progress"
        const val CHANNEL_READY_ID = "subcolab_ready"
        const val CHANNEL_MUSIC_ID = "subcolab_music"
        private const val TAG = "SubcolabApp"

        private val startedActivitiesCount = AtomicInteger(0)
        private val mainStartedCount = AtomicInteger(0)
        private val _isAppInForegroundFlow = MutableStateFlow(false)
        val isAppInForegroundFlow: StateFlow<Boolean> = _isAppInForegroundFlow.asStateFlow()
        private val _isMainActivityForegroundFlow = MutableStateFlow(false)
        val isMainActivityForegroundFlow: StateFlow<Boolean> = _isMainActivityForegroundFlow.asStateFlow()
        private val _isAudioTabSelectedFlow = MutableStateFlow(false)
        val isAudioTabSelectedFlow: StateFlow<Boolean> = _isAudioTabSelectedFlow.asStateFlow()
        private val _isLyricsUiActiveFlow = MutableStateFlow(false)
        val isLyricsUiActiveFlow: StateFlow<Boolean> = _isLyricsUiActiveFlow.asStateFlow()
        private val _isFloatingOverlayVisibleFlow = MutableStateFlow(false)
        val isFloatingOverlayVisibleFlow: StateFlow<Boolean> = _isFloatingOverlayVisibleFlow.asStateFlow()
        private val _floatingBarRearmSeq = MutableStateFlow(0L)
        val floatingBarRearmSeq: StateFlow<Long> = _floatingBarRearmSeq.asStateFlow()
        val isAppInForeground: Boolean
            get() = startedActivitiesCount.get() > 0

        fun setAudioTabSelected(selected: Boolean) {
            _isAudioTabSelectedFlow.value = selected
        }

        fun setLyricsUiActive(active: Boolean) {
            _isLyricsUiActiveFlow.value = active
        }

        fun setFloatingOverlayVisible(visible: Boolean) {
            _isFloatingOverlayVisibleFlow.value = visible
        }

        fun rearmFloatingMusicBar() {
            _floatingBarRearmSeq.value = _floatingBarRearmSeq.value + 1L
        }
        private val downloadEnginesInitLock = Any()
        @Volatile
        private var downloadEnginesInitialized = false

        fun ensureDownloadEnginesInitializedBlocking(context: Context): Boolean {
            if (downloadEnginesInitialized) return true
            synchronized(downloadEnginesInitLock) {
                if (downloadEnginesInitialized) return true
                return runCatching {
                    val appCtx = context.applicationContext
                    YoutubeDL.getInstance().init(appCtx)
                    FFmpeg.getInstance().init(appCtx)
                    Aria2c.getInstance().init(appCtx)
                    downloadEnginesInitialized = true
                    AppLogger.i(TAG, "youtubedl-android, ffmpeg, aria2c initialized on demand")
                    true
                }.onFailure { err ->
                    AppLogger.e(TAG, "Failed to initialize youtubedl-android on demand", err)
                }.getOrDefault(false)
            }
        }
    }

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _enginesReady = MutableStateFlow(true)
    val enginesReady: StateFlow<Boolean> = _enginesReady.asStateFlow()

    lateinit var settingsRepository: SettingsRepository
        private set
    lateinit var privateStateStore: AppPrivateStateStore
        private set
    lateinit var vaultPinStore: VaultPinStore
        private set
    lateinit var hiddenVaultManager: HiddenVaultManager
        private set
    lateinit var authManager: ColabAuthManager
        private set
    lateinit var colabClient: ColabClient
        private set
    lateinit var geminiModelRegistry: GeminiModelRegistry
        private set
    lateinit var geminiClient: GeminiClient
        private set
    lateinit var subtitleEngineRouter: SubtitleEngineRouter
        private set
    lateinit var streamExtractor: StreamExtractor
        private set
    lateinit var subtitleManager: SubtitleManager
        private set
    lateinit var coordinator: SubcolabCoordinator
        private set
    lateinit var ffmpegJobManager: FfmpegJobManager
        private set
    lateinit var musicController: MusicPlaybackController
        private set

    override fun onCreate() {
        super.onCreate()
        AppLogger.installCrashHandler(this)
        AppLogger.i(TAG, "SubcolabApp.onCreate (Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT})")

        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) {
                val count = startedActivitiesCount.incrementAndGet()
                _isAppInForegroundFlow.value = count > 0
                if (activity is MainActivity) {
                    _isMainActivityForegroundFlow.value = mainStartedCount.incrementAndGet() > 0
                }
                if (::musicController.isInitialized) {
                    musicController.syncPositionImmediately()
                }
            }
            override fun onActivityResumed(activity: Activity) {
                if (::musicController.isInitialized) {
                    musicController.syncPositionImmediately()
                }
            }
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) {
                val count = startedActivitiesCount.updateAndGet { current -> maxOf(0, current - 1) }
                _isAppInForegroundFlow.value = count > 0
                if (activity is MainActivity) {
                    val mCount = mainStartedCount.updateAndGet { current -> maxOf(0, current - 1) }
                    _isMainActivityForegroundFlow.value = mCount > 0
                }
                if (count == 0 &&
                    !activity.isChangingConfigurations &&
                    ::hiddenVaultManager.isInitialized &&
                    !hiddenVaultManager.isDeletePromptActive()
                ) {
                    hiddenVaultManager.lockVault()
                }
            }
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })

        runCatching { createNotificationChannels() }.onFailure { err ->
            AppLogger.w(TAG, "Notification channel setup skipped: ${err.message}")
        }

        settingsRepository = SettingsRepository(this)
        privateStateStore = AppPrivateStateStore(this)
        vaultPinStore = VaultPinStore(this)
        hiddenVaultManager = HiddenVaultManager(this, vaultPinStore)
        com.subcolab.android.util.ImageBitmapCache.configureDiskCache(
            cacheDir = cacheDir,
            excludedRoots = listOf(hiddenVaultManager.vaultRootDir),
        )
        authManager = ColabAuthManager(this)
        colabClient = ColabClient(authManager)
        geminiModelRegistry = GeminiModelRegistry(privateStateStore)
        geminiClient = GeminiClient(this, geminiModelRegistry)
        subtitleEngineRouter = SubtitleEngineRouter(
            settingsRepo = settingsRepository,
            geminiRegistry = geminiModelRegistry,
            geminiClient = geminiClient,
            colabClient = colabClient,
        )
        streamExtractor = StreamExtractor(this)
        subtitleManager = SubtitleManager()
        coordinator = SubcolabCoordinator(
            appContext = this,
            settingsRepo = settingsRepository,
            colabClient = colabClient,
            streamExtractor = streamExtractor,
            subtitleManager = subtitleManager,
            privateStateStore = privateStateStore,
            subtitleEngineRouter = subtitleEngineRouter,
            hiddenVaultManager = hiddenVaultManager,
        )
        ffmpegJobManager = FfmpegJobManager(
            appContext = this,
            onJobActiveChanged = { active -> coordinator.setFfmpegJobActive(active) },
            onLibraryRefreshNeeded = { coordinator.refreshLocalMediaPacksAfterPermissionGrant() },
        )
        musicController = MusicPlaybackController(this, privateStateStore, settingsRepository)
        coordinator.onPurgePlaybackQueue = { targetIds, matchKeys, uriStrings ->
            musicController.removeTracksByKeys(targetIds, matchKeys, uriStrings)
        }

        // Automatic startup sweep: delete orphaned temp files in cacheDir older than 24h
        // without ever touching vaulted files, shared_media, or saved settings.
        appScope.launch {
            runCatching {
                TempCacheSweeper.sweepOrphanedCacheFiles(
                    context = this@SubcolabApp,
                    extraProtectedDirs = listOf(
                        privateStateStore.privateRootDir,
                        privateStateStore.sharedMediaDir,
                        hiddenVaultManager.vaultRootDir,
                    ),
                )
            }.onFailure { err ->
                AppLogger.w(TAG, "Startup cache sweep skipped: ${err.message}")
            }
        }

        // Sync library prefs (podcasts/hidden tracks/metadata overrides) to active music queue without reacting to 15s resume writes
        appScope.launch {
            privateStateStore.libraryPrefs
                .distinctUntilChangedBy { Triple(it.podcastKeys, it.hiddenAudioKeys, it.metadataOverrides) }
                .collect { prefs ->
                    musicController.syncTrackLibraryPrefs(prefs)
                }
        }
        // Start SubcolabForegroundService lazily whenever music becomes active so background audio + controls work
        appScope.launch {
            var wasMusicActive = false
            musicController.state
                .map { it.isActiveSession }
                .distinctUntilChanged()
                .collect { isActive ->
                    if (isActive && !wasMusicActive) {
                        SubcolabForegroundService.startMusicService(this@SubcolabApp)
                    }
                    wasMusicActive = isActive
                }
        }

        // Strict zero-idle-footprint: do NOT preload yt-dlp, FFmpeg, Aria2c, libmpv, or Gemini clients on startup.
        // Engines initialize lazily on first actual download/search/FFmpeg-edit action.
        _enginesReady.value = true
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        when {
            level == TRIM_MEMORY_UI_HIDDEN ||
                level >= TRIM_MEMORY_BACKGROUND ||
                level == TRIM_MEMORY_RUNNING_CRITICAL -> {
                ImageBitmapCache.clear()
                CoverTintCache.clear()
                com.subcolab.android.media.PdfPageCacheRegistry.clearAll()
            }
            level == TRIM_MEMORY_RUNNING_LOW -> {
                ImageBitmapCache.trimToFraction(0.25f)
                CoverTintCache.clear()
                com.subcolab.android.media.PdfPageCacheRegistry.clearAll()
            }
        }
        if (level >= TRIM_MEMORY_BACKGROUND &&
            !coordinator.hasActiveJob() &&
            !coordinator.hasQueuedJobs() &&
            !musicController.isSessionActive()
        ) {
            System.gc()
        }
    }

    fun prewarmT4IfSignedIn(reason: String) {
        val settings = settingsRepository.settings.value
        if (settings.useCustomTunnel || !authManager.isSignedIn()) return
        if (reason == "share_overlay" && coordinator.hasActiveJob() && colabClient.activeSession != null) {
            return
        }
        appScope.launch {
            runCatching {
                AppLogger.i(TAG, "Background Colab T4 pre-warm requested ($reason)")
                val session = colabClient.prewarmIfSignedIn(settings.modelId)
                if (session != null) {
                    coordinator.onPrewarmedSession(session)
                }
            }.onFailure { err ->
                AppLogger.w(TAG, "Background T4 pre-warm skipped ($reason): ${err.message}")
            }
        }
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val progressChannel = NotificationChannel(
            CHANNEL_PROGRESS_ID,
            getString(R.string.channel_progress_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Shows live Colab T4 GPU and Whisper translation progress"
            setShowBadge(false)
        }

        val readyChannel = NotificationChannel(
            CHANNEL_READY_ID,
            getString(R.string.channel_ready_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Alerts when 4 English subtitle cues are ready to watch"
        }

        val musicChannel = NotificationChannel(
            CHANNEL_MUSIC_ID,
            getString(R.string.channel_music_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Playback controls for background music tracks"
            setShowBadge(false)
            setSound(null, null)
        }

        nm.createNotificationChannel(progressChannel)
        nm.createNotificationChannel(readyChannel)
        nm.createNotificationChannel(musicChannel)
    }
}
