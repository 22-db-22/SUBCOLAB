package com.subcolab.android.service

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.subcolab.android.MainActivity
import com.subcolab.android.SubcolabApp
import com.subcolab.android.colab.ColabClient
import com.subcolab.android.colab.ColabRuntimeSession
import com.subcolab.android.data.AppPrivateStateStore
import com.subcolab.android.data.SettingsRepository
import com.subcolab.android.gemini.SubtitleEngineRouter
import com.subcolab.android.gemini.VideoEngineOutcome
import com.subcolab.android.media.InspectedMediaFormats
import com.subcolab.android.media.LocalAudioExtractor
import com.subcolab.android.media.LyricsResolver
import com.subcolab.android.media.PlaylistInspectionResult
import com.subcolab.android.media.ResolvedStreamInfo
import com.subcolab.android.media.ResumableDownloadException
import com.subcolab.android.media.SmartDownloadExecutor
import com.subcolab.android.media.StreamExtractor
import com.subcolab.android.media.SubtitleStrategy
import com.subcolab.android.media.YtDlpTransferProgress
import com.subcolab.android.model.AiModelCatalog
import com.subcolab.android.model.AudioFormatOption
import com.subcolab.android.model.AudioMetadataOverride
import com.subcolab.android.model.AudioPlaylist
import com.subcolab.android.model.AudioQualityPreference
import com.subcolab.android.model.AudioTrackItem
import com.subcolab.android.model.BackupPlaylistEntry
import com.subcolab.android.model.BatchSubtitleState
import com.subcolab.android.model.JobPhase
import com.subcolab.android.model.JobProgressState
import com.subcolab.android.model.LibraryLayoutBackupCodec
import com.subcolab.android.model.LyricsLine
import com.subcolab.android.model.LyricsVariant
import com.subcolab.android.model.MediaClipSection
import com.subcolab.android.model.MediaDeleteOutcome
import com.subcolab.android.model.PersistedJobSession
import com.subcolab.android.model.PortableItemHint
import com.subcolab.android.model.ProcessingEngine
import com.subcolab.android.model.QueuePaginationHelpers
import com.subcolab.android.model.QueuedJobItem
import com.subcolab.android.model.ReadyQueuedOffer
import com.subcolab.android.model.SavePackStatus
import com.subcolab.android.model.SavedPack
import com.subcolab.android.model.SubtitleCue
import com.subcolab.android.model.SubtitleQualityMode
import com.subcolab.android.model.SubtitleRetranslateOptions
import com.subcolab.android.model.TrackLyricsState
import com.subcolab.android.model.VideoChunkInfo
import com.subcolab.android.model.WhisperModels
import com.subcolab.android.model.WorkflowMode
import com.subcolab.android.util.AppLogger
import com.subcolab.android.util.AssSubtitleStyle
import com.subcolab.android.util.MediaStoreSaver
import com.subcolab.android.util.SavedMediaResult
import com.subcolab.android.util.SubtitleManager
import com.subcolab.android.util.TempCacheSweeper
import kotlinx.coroutines.delay
import com.subcolab.android.util.ThumbnailHelper
import com.subcolab.android.util.UrlUnwrapper
import com.subcolab.android.util.WorkerEvent
import com.subcolab.android.vault.HiddenVaultManager
import com.subcolab.android.vault.VaultHideOutcome
import com.subcolab.android.vault.VaultPinStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.security.MessageDigest
import java.util.Collections
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

enum class ZeroCopyLocalVideoResolution {
    KEEP_PERSISTED_URI,
    KEEP_MEDIASTORE_IN_PLACE,
    KEEP_NEEDS_VIDEO_PERMISSION,
    REQUIRE_IN_APP_PICKER,
}

sealed interface LocalVideoImportResult {
    data class Imported(
        val pack: SavedPack,
        val needsVideoPermission: Boolean = false,
        val alreadyInLibrary: Boolean = false,
    ) : LocalVideoImportResult

    data class NeedsInAppPicker(
        val displayName: String,
        val reason: String,
    ) : LocalVideoImportResult

    data class Failed(
        val reason: String,
    ) : LocalVideoImportResult
}

data class AudioImportBatchResult(
    val addedTracks: List<AudioTrackItem> = emptyList(),
    val duplicateCount: Int = 0,
    val failedCount: Int = 0,
)

/**
 * Central orchestrator shared between MainActivity / SharePromptActivity / ViewModel
 * and SubcolabForegroundService.
 * Routes subtitle & lyrics translation between Gemini API (with weekly model discovery)
 * and Colab T4 Whisper fallback, manages dedicated Downloads/SUBCOLAB folders, and
 * supports background re-download / instant delete / shared media import.
 */
class SubcolabCoordinator(
    private val appContext: Context,
    private val settingsRepo: SettingsRepository,
    private val colabClient: ColabClient,
    private val streamExtractor: StreamExtractor,
    val subtitleManager: SubtitleManager,
    private val privateStateStore: AppPrivateStateStore = AppPrivateStateStore(appContext),
    private val subtitleEngineRouter: SubtitleEngineRouter? = null,
    val hiddenVaultManager: HiddenVaultManager = HiddenVaultManager(appContext, VaultPinStore(appContext)),
) {
    /**
     * Optional hook registered by SubcolabApp so delete purges immediately remove deleted entries
     * from MusicPlaybackController's active queue & currentTrack without circular dependencies.
     */
    @Volatile
    var onPurgePlaybackQueue: ((targetIds: Set<String>, matchKeys: Set<String>, uriStrings: Set<String>) -> Unit)? = null

    companion object {
        private const val TAG = "SubcolabCoord"

        fun hasVideoStoragePermission(context: Context): Boolean {
            val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                Manifest.permission.READ_MEDIA_VIDEO
            } else {
                Manifest.permission.READ_EXTERNAL_STORAGE
            }
            return ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
        }

        fun isBlockedThirdPartyProviderAuthority(uriAuthority: String?): Boolean {
            val auth = uriAuthority?.trim()?.lowercase().orEmpty()
            if (auth.isBlank()) return false
            return auth.contains("drive") ||
                auth.contains("docs") ||
                auth.contains("messenger") ||
                auth.contains("facebook") ||
                auth.contains("whatsapp") ||
                auth.contains("telegram") ||
                auth.contains("mms") ||
                auth.contains("photopicker") ||
                auth.contains("photos")
        }

        fun resolveZeroCopyLocalVideoPolicy(
            uriScheme: String?,
            uriAuthority: String?,
            persistOk: Boolean,
            hasCanonicalMediaStoreUri: Boolean,
            hasVideoPermission: Boolean,
            isInsideAppPrivateStorage: Boolean = false,
        ): ZeroCopyLocalVideoResolution {
            val scheme = uriScheme?.trim()?.lowercase().orEmpty()
            if (scheme == "file") {
                return if (isInsideAppPrivateStorage || hasVideoPermission || hasCanonicalMediaStoreUri) {
                    ZeroCopyLocalVideoResolution.KEEP_MEDIASTORE_IN_PLACE
                } else {
                    ZeroCopyLocalVideoResolution.KEEP_NEEDS_VIDEO_PERMISSION
                }
            }
            if (scheme != "content") {
                return ZeroCopyLocalVideoResolution.REQUIRE_IN_APP_PICKER
            }
            val auth = uriAuthority?.trim()?.lowercase().orEmpty()
            if (hasCanonicalMediaStoreUri || auth == "media") {
                return if (hasVideoPermission) {
                    ZeroCopyLocalVideoResolution.KEEP_MEDIASTORE_IN_PLACE
                } else {
                    ZeroCopyLocalVideoResolution.KEEP_NEEDS_VIDEO_PERMISSION
                }
            }
            if (persistOk) {
                return ZeroCopyLocalVideoResolution.KEEP_PERSISTED_URI
            }
            return ZeroCopyLocalVideoResolution.REQUIRE_IN_APP_PICKER
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val recipeJson = kotlinx.serialization.json.Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    val isVaultUnlockedFlow: StateFlow<Boolean>
        get() = hiddenVaultManager.isVaultUnlocked

    private val _state = MutableStateFlow(JobProgressState())
    val state: StateFlow<JobProgressState> = _state.asStateFlow()

    private val _playerState = MutableStateFlow(JobProgressState())
    val playerState: StateFlow<JobProgressState> = _playerState.asStateFlow()

    private val _liveSrtRevision = MutableStateFlow(0L)
    val liveSrtRevision: StateFlow<Long> = _liveSrtRevision.asStateFlow()

    private val _playerSrtRevision = MutableStateFlow(0L)
    val playerSrtRevision: StateFlow<Long> = _playerSrtRevision.asStateFlow()

    private val _audiobookSyncState = MutableStateFlow(com.subcolab.android.model.AudiobookSyncJobState())
    val audiobookSyncState: StateFlow<com.subcolab.android.model.AudiobookSyncJobState> = _audiobookSyncState.asStateFlow()
    private var audiobookSyncJob: Job? = null
    private var podcastTurboJob: Job? = null
    private val audiobookSyncRunning = java.util.concurrent.atomic.AtomicBoolean(false)
    private val podcastTurboRunning = java.util.concurrent.atomic.AtomicBoolean(false)
    private val audiobookFfmpegProcessRef = java.util.concurrent.atomic.AtomicReference<Process?>(null)
    private val podcastTurboFfmpegProcessRef = java.util.concurrent.atomic.AtomicReference<Process?>(null)
    @Volatile
    private var activePodcastTurboTrackId: String? = null
    private val audiobookCancelLogged = java.util.concurrent.atomic.AtomicBoolean(false)
    private val podcastCancelLogged = java.util.concurrent.atomic.AtomicBoolean(false)
    private val audiobookCancelRequested = java.util.concurrent.atomic.AtomicBoolean(false)
    private val podcastCancelRequested = java.util.concurrent.atomic.AtomicBoolean(false)
    @Volatile
    private var lastArmedWatchdogEndpoint: String? = null

    private val batchQueueManager: BatchSubtitleQueueManager by lazy {
        BatchSubtitleQueueManager(
            appContext = appContext,
            scope = scope,
            settingsRepo = settingsRepo,
            privateStateStore = privateStateStore,
            colabClient = colabClient,
            streamExtractor = streamExtractor,
            subtitleEngineRouter = subtitleEngineRouter,
            loadWorkerScript = { loadAssetText("colab_worker.py") },
            buildWorkerEnvVars = { opts -> buildWorkerModelEnvVars(opts) },
            extractAudioFromPack = { pack, workDir, onStatus ->
                extractAudioFromPlayablePackSources(
                    pack = pack,
                    workDir = workDir,
                    onStatus = onStatus,
                    allowLockedVaultForAuthorizedJob = true,
                )
            },
            isVaultUnlocked = { hiddenVaultManager.isVaultUnlocked.value },
            onPrewarmedSession = { session -> onPrewarmedSession(session) },
            onCommitPackSubtitles = { pack, itemMgr, sourceLang ->
                commitCompletedPackSubtitles(pack = pack, mgr = itemMgr, sourceLang = sourceLang, isBatch = true)
            },
            onNotifyProgress = { title, body, ongoing ->
                updateNotification(title, body, ongoing)
            },
            onBatchStarted = {
                cancelIdleColabShutdownTimer()
                startForegroundServiceSafe()
            },
            onBatchFinished = {
                persistSession(wasCompletedOverride = false)
                scheduleIdleColabShutdownIfConnected()
            },
            onLog = { msg -> appendLog(msg) },
        )
    }

    val batchSubtitleState: StateFlow<BatchSubtitleState>
        get() = batchQueueManager.state

    private val playerMirrorLock = Any()
    @Volatile
    private var isPlaybackPinned = false
    @Volatile
    private var queuedJobAcceptedByUser = false

    private var activeJob: Job? = null
    private val playlistExpandJobs: MutableSet<Job> = Collections.synchronizedSet(mutableSetOf())
    private val activeJobToken = AtomicLong(0L)
    private var activeLiveStreamProxy: StreamExtractor.LoopbackMediaProxy? = null
    private var pinnedPlaybackProxy: StreamExtractor.LoopbackMediaProxy? = null
    private val offerProxies = mutableMapOf<String, StreamExtractor.LoopbackMediaProxy>()
    private val dismissedOfferQueueIds = mutableSetOf<String>()
    private val queueLock = Any()
    private val liveProxyLock = Any()
    private var notificationCallback: ((title: String, body: String, ongoing: Boolean) -> Unit)? = null
    private var playerReadyNotificationCallback: ((titleSlug: String, cueCount: Int, isComplete: Boolean, isLiveStream: Boolean, useFullScreenIntent: Boolean) -> Unit)? = null
    private var queuedReadyNotificationCallback: ((queueId: String, titleSlug: String, cueCount: Int, isComplete: Boolean, isLiveStream: Boolean) -> Unit)? = null

    @Volatile
    private var isPlayerScreenOpen = false
    private val deferredCleanupDirs = mutableListOf<File>()
    @Volatile
    private var promptedReadyForJobToken: Long = -1L
    @Volatile
    private var lastResolvedStreamPair: Pair<String, ResolvedStreamInfo>? = null

    private inline fun mutateState(transform: (JobProgressState) -> JobProgressState) {
        synchronized(playerMirrorLock) {
            val next = transform(_state.value)
            _state.value = next
            if (!isPlaybackPinned) {
                _playerState.value = next
            }
        }
    }

    private fun bumpLiveSrtRevision() {
        synchronized(playerMirrorLock) {
            _liveSrtRevision.value = _liveSrtRevision.value + 1L
            if (!isPlaybackPinned) {
                _playerSrtRevision.value = _playerSrtRevision.value + 1L
            }
        }
    }

    private fun resetLiveSrtRevision() {
        synchronized(playerMirrorLock) {
            _liveSrtRevision.value = 0L
            if (!isPlaybackPinned) {
                _playerSrtRevision.value = 0L
            }
        }
    }

    @Volatile
    private var ffmpegJobActive: Boolean = false
    private var idleColabShutdownJob: Job? = null
    private val colabIdleTimeoutMs = 10L * 60L * 1000L

    fun setFfmpegJobActive(active: Boolean) {
        ffmpegJobActive = active
    }

    fun isFfmpegJobActive(): Boolean = ffmpegJobActive

    fun isLocalDownloadActive(): Boolean {
        val st = _state.value
        val activePhase = st.phase in setOf(
            JobPhase.BOOTING_GPU,
            JobPhase.LOADING_MODEL,
            JobPhase.EXTRACTING_STREAM,
            JobPhase.TRANSLATING,
            JobPhase.SAVING_PACK,
        )
        val isDirectMode = st.mode == WorkflowMode.DIRECT_VIDEO_ONLY ||
            st.mode == WorkflowMode.DIRECT_AUDIO_ONLY
        return isDirectMode && (activeJob?.isActive == true || activePhase)
    }

    fun isColabJobActive(): Boolean {
        if (batchQueueManager.isBatchRunning()) return true
        if (audiobookSyncRunning.get() || audiobookSyncJob?.isActive == true) return true
        if (podcastTurboRunning.get()) return true
        val st = _state.value
        val activePhase = st.phase in setOf(
            JobPhase.BOOTING_GPU,
            JobPhase.LOADING_MODEL,
            JobPhase.EXTRACTING_STREAM,
            JobPhase.TRANSLATING,
            JobPhase.SAVING_PACK,
        )
        val isDirectMode = st.mode == WorkflowMode.DIRECT_VIDEO_ONLY ||
            st.mode == WorkflowMode.DIRECT_AUDIO_ONLY
        return !isDirectMode && (activeJob?.isActive == true || activePhase)
    }

    fun getJobLaneStatus(): com.subcolab.android.model.JobLaneStatus {
        val localActive = isLocalDownloadActive()
        return com.subcolab.android.model.JobLaneStatus(
            isLocalDownloadActive = localActive,
            isColabJobActive = isColabJobActive(),
            isFfmpegJobActive = ffmpegJobActive,
            activeLocalDownloadPackId = if (localActive) _state.value.activePackId else null,
        )
    }

    private fun cancelIdleColabShutdownTimer() {
        idleColabShutdownJob?.cancel()
        idleColabShutdownJob = null
        lastArmedWatchdogEndpoint = null
    }

    fun scheduleIdleColabShutdownIfConnected() {
        val endpoint = colabClient.activeSession?.endpoint
        if (endpoint == null || isColabJobActive()) {
            cancelIdleColabShutdownTimer()
            return
        }
        // Deduplicate back-to-back calls (e.g. cancelAudiobookSync + finally block).
        if (idleColabShutdownJob?.isActive == true && lastArmedWatchdogEndpoint == endpoint) {
            return
        }
        cancelIdleColabShutdownTimer()
        lastArmedWatchdogEndpoint = endpoint
        AppLogger.i(
            TAG,
            com.subcolab.android.model.EbookSyncHelpers.formatColabLifecycleLog(
                com.subcolab.android.model.ColabLifecycleEvent.T4_IDLE_WATCHDOG_ARMED,
                "10m",
            ),
        )
        idleColabShutdownJob = scope.launch {
            delay(colabIdleTimeoutMs)
            lastArmedWatchdogEndpoint = null
            if (colabClient.activeSession != null && !isColabJobActive()) {
                AppLogger.i(
                    TAG,
                    com.subcolab.android.model.EbookSyncHelpers.formatColabLifecycleLog(
                        com.subcolab.android.model.ColabLifecycleEvent.T4_IDLE_DISCONNECTED,
                        "after 10m idle",
                    ),
                )
                runCatching { colabClient.unassignActiveRuntime() }
                resetGpuWarmState()
                SubcolabForegroundService.postQuietInfoNotification(
                    appContext,
                    "SUBCOLAB — Colab T4 Closed",
                    "Idle Colab T4 session closed after 10 min",
                )
            }
        }
    }

    fun closeColabRuntimeManually() {
        AppLogger.i(
            TAG,
            com.subcolab.android.model.EbookSyncHelpers.formatColabLifecycleLog(
                com.subcolab.android.model.ColabLifecycleEvent.T4_MANUAL_CLOSE,
            ),
        )
        cancelAllSyncJobs(reason = "manual_t4_close")
        stopT4Gpu()
    }

    fun hasActiveSync(): Boolean =
        audiobookSyncRunning.get() ||
            audiobookSyncJob?.isActive == true ||
            podcastTurboRunning.get() ||
            podcastTurboJob?.isActive == true

    fun cancelPodcastTurboSync(reason: String = "user_cancel") {
        podcastCancelRequested.set(true)
        val wasRunning = podcastTurboRunning.getAndSet(false) || podcastTurboJob?.isActive == true
        val trackIdToClean = activePodcastTurboTrackId
        activePodcastTurboTrackId = null
        podcastTurboFfmpegProcessRef.getAndSet(null)?.let { proc ->
            if (proc.isAlive) runCatching { proc.destroyForcibly() }
        }
        podcastTurboJob?.cancel()
        podcastTurboJob = null
        if (!trackIdToClean.isNullOrBlank()) {
            com.subcolab.android.media.SyncStagingManager.deleteStagingDir(
                com.subcolab.android.media.SyncStagingManager.stagingDirForItem(appContext.cacheDir, trackIdToClean),
            )
        }
        if (wasRunning && podcastCancelLogged.compareAndSet(false, true)) {
            AppLogger.i(
                TAG,
                com.subcolab.android.model.EbookSyncHelpers.formatColabLifecycleLog(
                    com.subcolab.android.model.ColabLifecycleEvent.T4_JOB_CANCELLED,
                    "podcast_turbo:$reason",
                ),
            )
            scheduleIdleColabShutdownIfConnected()
        }
    }

    fun cancelAllSyncJobs(reason: String = "notification_cancel") {
        if (audiobookSyncRunning.get() || audiobookSyncJob?.isActive == true) {
            cancelAudiobookSync(reason = reason)
        }
        if (podcastTurboRunning.get() || podcastTurboJob?.isActive == true) {
            cancelPodcastTurboSync(reason = reason)
        }
        stopSyncForegroundServiceSafe()
    }

    fun hasActiveJob(): Boolean {
        val phase = _state.value.phase
        return activeJob?.isActive == true ||
            batchQueueManager.isBatchRunning() ||
            hasActiveSync() ||
            phase in setOf(
                JobPhase.BOOTING_GPU,
                JobPhase.LOADING_MODEL,
                JobPhase.EXTRACTING_STREAM,
                JobPhase.TRANSLATING,
                JobPhase.SAVING_PACK,
            )
    }

    fun hasQueuedJobs(): Boolean = _state.value.queuedJobs.isNotEmpty()

    fun onPrewarmedSession(session: ColabRuntimeSession) {
        mutateState {
            it.copy(
                isGpuWarm = true,
                gpuRuntimeLabel = "${session.accelerator} • ${session.endpoint.take(10)}",
            )
        }
        if (isColabJobActive()) {
            cancelIdleColabShutdownTimer()
        } else {
            scheduleIdleColabShutdownIfConnected()
        }
    }

    fun resetGpuWarmState() {
        cancelIdleColabShutdownTimer()
        mutateState {
            it.copy(
                isGpuWarm = false,
                gpuRuntimeLabel = null,
            )
        }
    }

    private fun newBannerEventId(): String = UUID.randomUUID().toString()

    private fun buildWorkerModelEnvVars(options: SubtitleRetranslateOptions): Map<String, String> {
        val customs = privateStateStore.customModels.value
        val settings = settingsRepo.settings.value
        val asrId = options.effectiveTranscribeModelId(customs, includeWhisperJav = settings.whisperJavUnlocked)
        val effTransId = AiModelCatalog.resolveEffectiveTranslateModelId(asrId, options.translateModelId, customs)
        val strictNoGtx = SubtitleEngineRouter.isStrictUncensoredLocalBlockingGemini(
            settings = settings,
            asrModelId = asrId,
            translateModelId = effTransId,
            customModels = customs,
        )
        val env = linkedMapOf(
            "SUBCOLAB_MODEL_ID" to AiModelCatalog.toWorkerFasterWhisperArg(asrId),
            "SUBCOLAB_ASR_MODEL_ID" to asrId,
            "SUBCOLAB_TRANSLATE_MODEL_ID" to effTransId,
            "SUBCOLAB_ALLOW_GTX_FALLBACK" to if (strictNoGtx) "False" else "True",
        )
        AiModelCatalog.findRecipe(
            asrId,
            customs,
            includeWhisperJav = settings.whisperJavUnlocked,
            whisperJavVersion = settings.whisperJavVersion,
        )?.let { recipe ->
            env["SUBCOLAB_ASR_RECIPE_JSON"] = recipeJson.encodeToString(
                com.subcolab.android.model.ColabModelRecipe.serializer(),
                recipe,
            )
        }
        AiModelCatalog.findRecipe(
            effTransId,
            customs,
            includeWhisperJav = settings.whisperJavUnlocked,
            whisperJavVersion = settings.whisperJavVersion,
        )?.let { recipe ->
            env["SUBCOLAB_TRANSLATE_RECIPE_JSON"] = recipeJson.encodeToString(
                com.subcolab.android.model.ColabModelRecipe.serializer(),
                recipe,
            )
        }
        return env
    }

    private fun applyTransferProgress(
        jobToken: Long,
        prefix: String,
        tp: YtDlpTransferProgress,
        notifTitle: String? = null,
        isAudioOnly: Boolean = false,
    ) {
        if (!isJobCurrent(jobToken)) return
        val clampedBar = tp.percent.coerceIn(if (isAudioOnly) 5 else 0, if (isAudioOnly) 85 else 99)
        val rawPct = tp.percent.coerceIn(0, 100)
        val details = buildList {
            tp.speedText?.takeIf { it.isNotBlank() }?.let { add(it) }
            tp.etaText?.takeIf { it.isNotBlank() }?.let { add("ETA $it") }
        }.joinToString(" • ")
        val statusLine = if (details.isNotBlank()) {
            "$prefix ($rawPct%) • $details"
        } else {
            "$prefix ($rawPct%)"
        }
        mutateState { cur ->
            cur.copy(
                savePackStatus = SavePackStatus.SAVING,
                saveProgressPercent = clampedBar,
                saveStatusText = statusLine,
                downloadPercent = rawPct,
                downloadSpeedText = tp.speedText ?: cur.downloadSpeedText,
                downloadEtaText = tp.etaText ?: cur.downloadEtaText,
                playlistItemIndex = if (tp.itemTotal > 0) tp.itemIndex else cur.playlistItemIndex,
                playlistItemTotal = if (tp.itemTotal > 0) tp.itemTotal else cur.playlistItemTotal,
            )
        }
        if (notifTitle != null && (_state.value.phase == JobPhase.SAVING_PACK || rawPct % 5 == 0)) {
            updateNotification(notifTitle, statusLine, ongoing = true)
        }
    }

    /**
     * Imports a local or external-app shared audio file into SavedPacks (hasVideo = false).
     * Keeps MediaStore (`content://media/...`), `file://`, and persistable SAF URIs **in-place with ZERO copying**.
     * Only stages into `.subcolab_data/shared_media` if persistent read access fails (transient share-sheet URI).
     */
    fun importSharedOrLocalAudioTrack(uri: Uri): AudioTrackItem? {
        return runCatching {
            val scheme = uri.scheme?.lowercase().orEmpty()
            val auth = uri.authority?.lowercase().orEmpty()
            val isMediaStore = scheme == "content" && auth == "media"
            val isDirectFile = scheme == "file" && uri.path?.let { File(it).let { f -> f.exists() && f.canRead() } } == true
            val canPersistSaf = if (scheme == "content" && !isMediaStore) {
                runCatching {
                    appContext.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    true
                }.getOrDefault(false) || appContext.contentResolver.persistedUriPermissions.any {
                    it.uri == uri && it.isReadPermission
                }
            } else {
                false
            }
            val keepInPlace = isMediaStore || isDirectFile || canPersistSaf

            val stagedFile: File? = if (keepInPlace) {
                null
            } else {
                LocalAudioExtractor.stageUriToPrivateMediaFile(
                    context = appContext,
                    uri = uri,
                    destDir = privateStateStore.sharedMediaDir,
                )
            }
            val resolvedFilePath: String? = stagedFile?.absolutePath ?: if (isDirectFile) uri.path else null
            val resolvedUriStr: String = stagedFile?.let { Uri.fromFile(it).toString() } ?: uri.toString()
            val resolvedDisplayName = stagedFile?.name
                ?: LocalAudioExtractor.resolveDisplayName(appContext, uri).ifBlank { "Shared Audio" }
            val resolvedExt = (stagedFile?.extension ?: resolvedDisplayName.substringAfterLast('.', ""))
                .lowercase()
                .ifBlank { "m4a" }
            val resolvedSizeBytes = stagedFile?.length() ?: runCatching {
                appContext.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length.coerceAtLeast(0L) } ?: 0L
            }.getOrDefault(0L)

            val identitySeed = resolvedFilePath ?: resolvedUriStr
            val digestHex = MessageDigest.getInstance("SHA-256")
                .digest(identitySeed.toByteArray(Charsets.UTF_8))
                .take(5)
                .joinToString("") { "%02x".format(it) }
            val packId = "sh_$digestHex"

            var metaTitle = resolvedDisplayName.substringBeforeLast('.').replace('_', ' ').trim()
            var metaArtist: String? = null
            var metaAlbum = "Shared Audio"
            var durationMs = 0L
            var coverBytes: ByteArray? = null

            val mmr = MediaMetadataRetriever()
            try {
                if (resolvedFilePath != null) {
                    mmr.setDataSource(resolvedFilePath)
                } else {
                    mmr.setDataSource(appContext, uri)
                }
                mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.trim()
                    ?.takeIf { it.isNotBlank() }?.let { metaTitle = it }
                metaArtist = listOf(
                    MediaMetadataRetriever.METADATA_KEY_ARTIST,
                    MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST,
                    MediaMetadataRetriever.METADATA_KEY_AUTHOR,
                ).firstNotNullOfOrNull { k ->
                    mmr.extractMetadata(k)?.trim()?.takeIf { it.isNotBlank() }
                }
                mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.trim()
                    ?.takeIf { it.isNotBlank() }?.let { metaAlbum = it }
                durationMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                coverBytes = mmr.embeddedPicture
            } catch (_: Throwable) {
            } finally {
                runCatching { mmr.release() }
            }

            var thumbPath: String? = ThumbnailHelper.thumbPathIfExists(appContext, packId, null)
            if (coverBytes != null && coverBytes.isNotEmpty() && thumbPath == null) {
                val destThumb = ThumbnailHelper.thumbFileFor(appContext, packId)
                destThumb.parentFile?.mkdirs()
                runCatching { destThumb.writeBytes(coverBytes) }
                if (destThumb.exists() && destThumb.length() > 0L) {
                    thumbPath = destThumb.absolutePath
                }
            }

            val slug = LocalAudioExtractor.buildTitleSlug(metaTitle)
            val displayTitle = slug.replace('_', ' ').trim().ifBlank { metaTitle.ifBlank { resolvedDisplayName.substringBeforeLast('.') } }

            val matchKeys = AppPrivateStateStore.buildTrackMatchKeys(
                trackId = "pack:$packId",
                uriString = resolvedUriStr,
                filePath = resolvedFilePath,
                title = displayTitle,
                durationMs = durationMs,
                packId = packId,
                fileSizeBytes = resolvedSizeBytes,
            ) + AppPrivateStateStore.buildTrackMatchKeys(
                trackId = "uri:$uri",
                uriString = uri.toString(),
                filePath = null,
                title = displayTitle,
                durationMs = durationMs,
                fileSizeBytes = resolvedSizeBytes,
            )
            val existing = _state.value.savedPacks.firstOrNull {
                it.effectiveId == packId ||
                    (resolvedFilePath != null && it.internalAudioPath == resolvedFilePath) ||
                    it.audioUriString == resolvedUriStr
            }
            val wasPreviouslyInLibrary = existing != null
            val targetIdsForReset = linkedSetOf(packId, "pack:$packId", "vpack:$packId")
            if (!wasPreviouslyInLibrary) {
                privateStateStore.clearItemStateForReimport(
                    targetIds = targetIdsForReset,
                    targetMatchKeys = matchKeys,
                    targetFolderKeys = targetIdsForReset,
                )
            } else {
                privateStateStore.unhideAudioMatching(matchKeys)
            }
            val finalPack = (existing ?: SavedPack(
                id = packId,
                titleSlug = slug,
                folderName = "",
                sourceUrl = resolvedFilePath ?: resolvedUriStr,
                sourceLang = "auto",
                isLocalVideo = false,
                createdAtMs = System.currentTimeMillis(),
            )).copy(
                titleSlug = slug,
                folderName = "",
                sourceUrl = resolvedFilePath ?: resolvedUriStr,
                isLocalVideo = false,
                mp4DisplayPath = null,
                mp4UriString = null,
                internalVideoPath = null,
                audioDisplayPath = resolvedDisplayName,
                audioUriString = resolvedUriStr,
                internalAudioPath = resolvedFilePath,
                audioExt = resolvedExt,
                audioQualityLabel = if (keepInPlace) "Device Audio" else "Shared Audio",
                artist = metaArtist ?: existing?.artist,
                album = metaAlbum,
                durationMs = if (durationMs > 0L) durationMs else (existing?.durationMs ?: 0L),
                thumbnailPath = thumbPath ?: existing?.thumbnailPath,
                isCancelled = false,
                isError = false,
                errorSummary = null,
                createdAtMs = existing?.createdAtMs ?: System.currentTimeMillis(),
            )
            upsertSavedPack(finalPack)
            persistSession()

            val isPod = privateStateStore.isTrackPodcast(matchKeys)
            val resumeMs = if (isPod) {
                privateStateStore.getPodcastResume(matchKeys)?.let { r ->
                    AppPrivateStateStore.resolveValidResumePositionMs(r.positionMs, finalPack.durationMs)
                } ?: 0L
            } else 0L

            AudioTrackItem(
                id = "pack:$packId",
                title = displayTitle,
                artist = finalPack.artist,
                album = finalPack.album,
                durationMs = finalPack.durationMs,
                uriString = resolvedUriStr,
                filePath = resolvedFilePath,
                coverArtPath = finalPack.thumbnailPath,
                ext = finalPack.audioExt ?: resolvedExt,
                qualityLabel = finalPack.audioQualityLabel ?: "Shared Audio",
                sourceUrl = finalPack.sourceUrl,
                packId = packId,
                lyricsPath = finalPack.effectiveLyricsPath,
                isFromSubcolab = true,
                folderLabel = if (keepInPlace) "Device Audio" else "SUBCOLAB Music",
                createdAtMs = finalPack.createdAtMs,
                isPodcast = isPod,
                resumePositionMs = resumeMs,
                matchKeys = matchKeys,
            )
        }.onFailure { err ->
            AppLogger.w(TAG, "importSharedOrLocalAudioTrack failed: ${err.message}", err)
        }.getOrNull()
    }

    private fun resolveCanonicalMediaStoreUri(uri: Uri): Uri? {
        val scheme = uri.scheme?.lowercase().orEmpty()
        val auth = uri.authority?.lowercase().orEmpty()
        if (scheme == "content" && auth == "media") {
            return uri
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && scheme == "content") {
            val mapped = runCatching { MediaStore.getMediaUri(appContext, uri) }.getOrNull()
            if (mapped != null && mapped.authority?.equals("media", ignoreCase = true) == true) {
                return mapped
            }
        }
        if (!hasVideoStoragePermission(appContext)) {
            return null
        }
        if (scheme == "file") {
            val filePath = uri.path?.takeIf { it.isNotBlank() } ?: return null
            val canonicalPath = runCatching { File(filePath).canonicalPath }.getOrDefault(filePath)
            runCatching {
                appContext.contentResolver.query(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    arrayOf(MediaStore.Video.Media._ID),
                    "${MediaStore.Video.Media.DATA} = ?",
                    arrayOf(canonicalPath),
                    null,
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val id = cursor.getLong(0)
                        if (id > 0L) {
                            return ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)
                        }
                    }
                }
            }
            return null
        }
        if (scheme == "content") {
            var displayName: String? = null
            var sizeBytes = -1L
            runCatching {
                appContext.contentResolver.query(
                    uri,
                    arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (nameIdx >= 0) displayName = cursor.getString(nameIdx)?.trim()
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) sizeBytes = cursor.getLong(sizeIdx)
                    }
                }
            }
            val cleanName = displayName?.takeIf { it.isNotBlank() } ?: return null
            if (sizeBytes <= 0L) return null
            runCatching {
                appContext.contentResolver.query(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    arrayOf(MediaStore.Video.Media._ID),
                    "${MediaStore.Video.Media.DISPLAY_NAME} = ? AND ${MediaStore.Video.Media.SIZE} = ?",
                    arrayOf(cleanName, sizeBytes.toString()),
                    null,
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val id = cursor.getLong(0)
                        if (id > 0L) {
                            return ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)
                        }
                    }
                }
            }
        }
        return null
    }

    /**
     * Registers a local or externally opened video in SUBCOLAB's Videos tab strictly IN PLACE
     * without ever copying or moving the video file (only Vault hide moves a video).
     */
    fun importLocalVideoToLibraryWithResult(uri: Uri): LocalVideoImportResult {
        return runCatching {
            val takeOk = runCatching {
                appContext.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                true
            }.getOrDefault(false)
            val hasPersistedPermission = runCatching {
                appContext.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission }
            }.getOrDefault(false)
            val persistOk = takeOk || hasPersistedPermission

            val hasVideoPerm = hasVideoStoragePermission(appContext)
            val canonicalMediaUri = resolveCanonicalMediaStoreUri(uri)
            val targetUri = canonicalMediaUri ?: uri
            val targetUriStr = targetUri.toString()
            val originalUriStr = uri.toString()

            val insidePrivateDir = targetUri.scheme.equals("file", ignoreCase = true) &&
                targetUri.path?.let { path ->
                    runCatching {
                        File(path).canonicalPath.startsWith(appContext.filesDir.canonicalPath)
                    }.getOrDefault(false)
                } == true

            val policy = resolveZeroCopyLocalVideoPolicy(
                uriScheme = targetUri.scheme,
                uriAuthority = targetUri.authority,
                persistOk = persistOk,
                hasCanonicalMediaStoreUri = canonicalMediaUri != null,
                hasVideoPermission = hasVideoPerm,
                isInsideAppPrivateStorage = insidePrivateDir,
            )

            // Probe metadata & tiny JPEG card thumbnail using the currently active URI grant (never copies the video)
            val probe = LocalAudioExtractor.inspectLocalMediaUri(appContext, uri)
            val slug = LocalAudioExtractor.buildTitleSlug(probe.displayName)

            if (policy == ZeroCopyLocalVideoResolution.REQUIRE_IN_APP_PICKER) {
                AppLogger.i(
                    TAG,
                    "External video requires in-app picker for zero-copy permanent access: " +
                        "name=${probe.displayName} uri=$originalUriStr",
                )
                return LocalVideoImportResult.NeedsInAppPicker(
                    displayName = probe.displayName,
                    reason = "External app only granted temporary access. Pick '${probe.displayName}' using SUBCOLAB's in-app picker to keep it in place without copying.",
                )
            }

            val needsPermission = policy == ZeroCopyLocalVideoResolution.KEEP_NEEDS_VIDEO_PERMISSION
            if (!needsPermission && !isVideoSourcePlayable(targetUriStr) && !isVideoSourcePlayable(originalUriStr)) {
                return LocalVideoImportResult.Failed("Selected video file could not be read in place.")
            }

            val digestHex = MessageDigest.getInstance("SHA-256")
                .digest(targetUriStr.toByteArray(Charsets.UTF_8))
                .take(5)
                .joinToString("") { "%02x".format(it) }
            val packId = "loc_$digestHex"

            val candidateNormKeys = com.subcolab.android.model.CanonicalMediaIdentity.buildKeysForCandidate(
                uriString = targetUriStr,
                filePath = null,
                displayName = probe.displayName,
                fileSizeBytes = probe.sizeBytes,
            ) + com.subcolab.android.model.CanonicalMediaIdentity.buildKeysForCandidate(
                uriString = originalUriStr,
                filePath = null,
                displayName = probe.displayName,
                fileSizeBytes = probe.sizeBytes,
            )
            val existing = _state.value.savedPacks.firstOrNull {
                !it.isHiddenInVault && (
                    it.effectiveId == packId ||
                        (it.isLocalVideo && (
                            it.sourceUrl == targetUriStr ||
                                it.mp4UriString == targetUriStr ||
                                it.sourceUrl == originalUriStr ||
                                it.mp4UriString == originalUriStr ||
                                it.originalPublicUri == originalUriStr ||
                                com.subcolab.android.model.CanonicalMediaIdentity.keysOverlap(
                                    candidateNormKeys,
                                    com.subcolab.android.model.CanonicalMediaIdentity.buildKeysForCandidate(
                                        uriString = it.mp4UriString ?: it.sourceUrl,
                                        filePath = it.internalVideoPath,
                                        displayName = it.originalDisplayName ?: it.displayName,
                                        fileSizeBytes = 0L,
                                    ),
                                ) ||
                                (!it.originalDisplayName.isNullOrBlank() &&
                                    it.originalDisplayName == probe.displayName &&
                                    !isVideoSourcePlayable(it.mp4UriString ?: it.sourceUrl))
                            ))
                    )
            }
            val alreadyInLibrary = existing != null
            val finalPackId = existing?.effectiveId ?: packId
            if (!alreadyInLibrary) {
                privateStateStore.clearItemStateForReimport(
                    targetIds = setOf(finalPackId, "pack:$finalPackId", "vpack:$finalPackId"),
                    targetMatchKeys = AppPrivateStateStore.buildVideoPackMatchKeys(finalPackId) + candidateNormKeys,
                    targetFolderKeys = setOf(finalPackId, "vpack:$finalPackId"),
                )
            }
            val probeThumbSource = if (isVideoSourcePlayable(originalUriStr)) originalUriStr else targetUriStr

            val thumbPath = ThumbnailHelper.resolveOrCreateThumbnail(
                context = appContext,
                packId = finalPackId,
                storedPath = existing?.thumbnailPath,
                thumbnailUrl = null,
                sourceUrl = probeThumbSource,
                isLocalVideo = true,
                mp4UriString = probeThumbSource.takeIf { it.startsWith("content://") },
                internalVideoPath = null,
            )

            val resolvedContentUri = targetUriStr.takeIf { it.startsWith("content://") }
            val pack = (existing ?: SavedPack(
                id = finalPackId,
                titleSlug = slug,
                folderName = MediaStoreSaver.buildShortFolderName(slug),
                sourceUrl = targetUriStr,
                sourceLang = settingsRepo.settings.value.defaultSourceLang.ifBlank { "auto" },
                isLocalVideo = true,
                createdAtMs = System.currentTimeMillis(),
            )).copy(
                titleSlug = existing?.titleSlug?.takeIf { it.isNotBlank() } ?: slug,
                sourceUrl = targetUriStr,
                isLocalVideo = true,
                mp4UriString = resolvedContentUri,
                internalVideoPath = null,
                mp4DisplayPath = existing?.mp4DisplayPath ?: probe.displayName,
                originalPublicUri = targetUriStr,
                originalDisplayName = probe.displayName,
                originalMimeType = probe.mimeType,
                durationMs = if (probe.durationMs > 0L) probe.durationMs else (existing?.durationMs ?: 0L),
                thumbnailPath = thumbPath ?: existing?.thumbnailPath,
                isCancelled = false,
                isError = false,
                errorSummary = null,
                createdAtMs = existing?.createdAtMs ?: System.currentTimeMillis(),
            )
            upsertSavedPack(pack)
            persistSession()
            AppLogger.i(
                TAG,
                "Registered local video IN-PLACE (zero copy): ${pack.displayName} " +
                    "(id=${pack.effectiveId}, policy=$policy, canonical=${canonicalMediaUri != null}, duplicate=$alreadyInLibrary)",
            )
            LocalVideoImportResult.Imported(
                pack = pack,
                needsVideoPermission = needsPermission,
                alreadyInLibrary = alreadyInLibrary,
            )
        }.onFailure { err ->
            AppLogger.w(TAG, "importLocalVideoToLibraryWithResult failed: ${err.message}", err)
        }.getOrElse { err ->
            LocalVideoImportResult.Failed(err.message ?: "Could not open local video.")
        }
    }

    fun importLocalVideoToLibrary(uri: Uri): SavedPack? =
        (importLocalVideoToLibraryWithResult(uri) as? LocalVideoImportResult.Imported)?.pack

    fun importMultipleLocalVideosToLibrary(uris: List<Uri>): List<SavedPack> {
        if (uris.isEmpty()) return emptyList()
        return uris.mapNotNull { uri -> importLocalVideoToLibrary(uri) }
    }

    suspend fun extractAudioFromVideoPack(packId: String): Result<SavedPack> = withContext(Dispatchers.IO) {
        val pack = _state.value.savedPacks.firstOrNull { it.effectiveId == packId }
            ?: return@withContext Result.failure(IllegalArgumentException("Video pack not found."))
        if (pack.isHiddenInVault) {
            return@withContext Result.failure(
                IllegalStateException("Audio extraction is disabled for Hidden Vault videos. Unhide the video first."),
            )
        }
        val cacheDir = File(appContext.cacheDir, "extract_audio_$packId").apply { mkdirs() }
        var tempAudio: File? = null
        try {
            val extracted = extractAudioFromPlayablePackSources(
                pack = pack,
                workDir = cacheDir,
                onStatus = {},
            ) ?: throw IllegalStateException("Local video file could not be read.")
            tempAudio = LocalAudioExtractor.assertAudioOnlyFileForColab(extracted)
            val ext = tempAudio.extension.lowercase().ifBlank { "m4a" }
            val stem = MediaStoreSaver.sanitizeFileStem(pack.displayName)
            val mime = if (ext == "webm" || ext == "opus") "audio/ogg" else "audio/mp4"
            val saved = MediaStoreSaver.saveAudioFile(
                context = appContext,
                sourceFile = tempAudio,
                targetFileName = "$stem.$ext",
                mimeType = mime,
                subfolder = "",
                title = pack.displayName,
                artist = pack.artist,
                album = pack.album,
                overwriteExisting = false,
            )
            val fallbackInternal = if (saved?.uriString == null) {
                File(packDir(packId), "$stem.$ext").also { tempAudio.copyTo(it, overwrite = true) }.absolutePath
            } else null
            val updatedPack = pack.copy(
                audioUriString = saved?.uriString ?: pack.audioUriString,
                audioDisplayPath = saved?.displayPath ?: "$stem.$ext",
                internalAudioPath = fallbackInternal ?: pack.internalAudioPath,
                audioExt = ext,
                audioQualityLabel = "Extracted ${ext.uppercase()}",
            )
            upsertSavedPack(updatedPack)
            persistSession()
            Result.success(updatedPack)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            AppLogger.w(TAG, "extractAudioFromVideoPack failed: ${t.message}", t)
            Result.failure(t)
        } finally {
            runCatching { tempAudio?.delete() }
            runCatching { cacheDir.deleteRecursively() }
        }
    }

    private fun replaceLiveStreamProxy(newProxy: StreamExtractor.LoopbackMediaProxy?) {
        val old = synchronized(liveProxyLock) {
            val prev = activeLiveStreamProxy
            activeLiveStreamProxy = newProxy
            prev
        }
        if (old != null && old !== newProxy) {
            runCatching { old.close() }
        }
    }

    private fun closeLiveStreamProxy() = replaceLiveStreamProxy(null)

    private fun closePinnedPlaybackProxy() {
        val old = synchronized(liveProxyLock) {
            val prev = pinnedPlaybackProxy
            pinnedPlaybackProxy = null
            prev
        }
        if (old != null) {
            runCatching { old.close() }
        }
    }

    private fun closeAllOfferProxies() {
        val toClose = synchronized(liveProxyLock) {
            val copy = offerProxies.values.toList()
            offerProxies.clear()
            copy
        }
        toClose.forEach { runCatching { it.close() } }
    }

    private fun offerEnSrtFile(queueId: String): File =
        File(appContext.filesDir, "offer_${queueId}_en.srt")

    private fun offerOrigSrtFile(queueId: String): File =
        File(appContext.filesDir, "offer_${queueId}_orig.srt")

    private fun snapshotFinishedQueuedJobForOffer(queueId: String?) {
        if (queueId.isNullOrBlank()) return
        val hasOffer = _state.value.readyQueuedOffers.any { it.queueId == queueId }
        if (!hasOffer) return

        val snapEn = offerEnSrtFile(queueId)
        val snapOrig = offerOrigSrtFile(queueId)
        if (liveSrtFile.exists() && liveSrtFile.length() > 0L) {
            runCatching { liveSrtFile.copyTo(snapEn, overwrite = true) }
        }
        if (liveOrigSrtFile.exists() && liveOrigSrtFile.length() > 0L) {
            runCatching { liveOrigSrtFile.copyTo(snapOrig, overwrite = true) }
        }
        synchronized(liveProxyLock) {
            val active = activeLiveStreamProxy
            if (active != null) {
                offerProxies.put(queueId, active)?.let { old ->
                    if (old !== active) runCatching { old.close() }
                }
                activeLiveStreamProxy = null
            }
        }
        mutateState { cur ->
            cur.copy(
                readyQueuedOffers = cur.readyQueuedOffers.map { offer ->
                    if (offer.queueId == queueId) {
                        offer.copy(
                            enSrtPath = snapEn.takeIf { it.exists() && it.length() > 0L }?.absolutePath ?: offer.enSrtPath,
                            origSrtPath = snapOrig.takeIf { it.exists() && it.length() > 0L }?.absolutePath ?: offer.origSrtPath,
                        )
                    } else offer
                },
            )
        }
    }

    fun setPlayerScreenOpen(open: Boolean) {
        isPlayerScreenOpen = open
        if (!open) {
            val toDelete = synchronized(deferredCleanupDirs) {
                val copy = deferredCleanupDirs.toList()
                deferredCleanupDirs.clear()
                copy
            }
            toDelete.forEach { dir ->
                runCatching { dir.deleteRecursively() }
            }
            mutateState { cur ->
                if (cur.playableVideoSource != null && cur.playableChunks.isNotEmpty()) {
                    cur.copy(playableChunks = emptyList(), isChunkDownloadComplete = false)
                } else cur
            }
        }
    }

    private fun scheduleChunksDirCleanup(dir: File) {
        if (!isPlayerScreenOpen) {
            runCatching { dir.deleteRecursively() }
            mutateState { cur ->
                if (cur.playableChunks.isNotEmpty()) {
                    cur.copy(playableChunks = emptyList(), isChunkDownloadComplete = false)
                } else cur
            }
        } else {
            synchronized(deferredCleanupDirs) {
                deferredCleanupDirs.add(dir)
            }
        }
    }

    private fun launchPlayerFromBackground(): Boolean {
        val canDrawOverlays = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
            runCatching { Settings.canDrawOverlays(appContext) }.getOrDefault(false)
        runCatching {
            val openIntent = MainActivity.createOpenPlayerIntent(appContext).apply {
                addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            }
            appContext.startActivity(openIntent)
            AppLogger.i(TAG, "Auto-launched MainActivity player from background (canDrawOverlays=$canDrawOverlays)")
        }.onFailure { err ->
            AppLogger.w(TAG, "Background startActivity blocked or failed (canDrawOverlays=$canDrawOverlays): ${err.message}")
        }
        return canDrawOverlays
    }

    private fun maybeNotifyPlayerReady(
        jobToken: Long,
        isQueuedJob: Boolean = false,
        queueId: String? = null,
    ) {
        if (!isJobCurrent(jobToken)) return
        val cur = _state.value
        if (cur.mode != WorkflowMode.WATCH_NOW) return
        val hasMedia = (cur.isLiveStreaming && !cur.playableVideoSource.isNullOrBlank()) || cur.playableChunks.isNotEmpty()
        if (!hasMedia || cur.cueCount < 1) return

        // Queued jobs must NEVER interrupt/auto-open playback: instead emit/update an Android top notification
        // and in-app ReadyQueuedOffer banner with Watch Now + Hide buttons (unless the user already accepted this job).
        val treatAsQueuedOffer = isQueuedJob && queueId != null && !queuedJobAcceptedByUser
        if (treatAsQueuedOffer) {
            if (queueId in dismissedOfferQueueIds) return
            val slug = cur.titleSlug.ifBlank { "SUBCOLAB_Video" }
            val videoSrc = cur.playableVideoSource ?: cur.playableChunks.firstOrNull()?.path ?: return
            val offer = ReadyQueuedOffer(
                queueId = queueId!!,
                packId = cur.activePackId.orEmpty(),
                titleSlug = slug,
                cueCount = cur.cueCount,
                origCueCount = cur.origCueCount,
                detectedOrigLang = cur.detectedOrigLang,
                isLiveStreaming = cur.isLiveStreaming,
                isComplete = false,
                playableVideoSource = videoSrc,
                playableAudioSource = cur.playableAudioSource,
                enSrtPath = cur.liveSrtPath,
                origSrtPath = cur.liveOrigSrtPath,
            )
            mutateState { st ->
                val updated = st.readyQueuedOffers.filterNot { it.queueId == queueId } + offer
                st.copy(readyQueuedOffers = updated)
            }
            if (promptedReadyForJobToken != jobToken) {
                promptedReadyForJobToken = jobToken
                queuedReadyNotificationCallback?.invoke(
                    queueId,
                    slug,
                    cur.cueCount,
                    false,
                    cur.isLiveStreaming,
                )
            }
            return
        }

        if (!cur.isPlayerReady) {
            val showInApp = SubcolabApp.isAppInForeground && !isPlayerScreenOpen
            mutateState {
                it.copy(
                    isPlayerReady = true,
                    isReadyPromptVisible = it.isReadyPromptVisible || showInApp,
                )
            }
            if (promptedReadyForJobToken != jobToken) {
                promptedReadyForJobToken = jobToken
                if (!SubcolabApp.isAppInForeground) {
                    val launchedDirectly = if (settingsRepo.settings.value.autoOpenPlayerOnReady) {
                        launchPlayerFromBackground()
                    } else {
                        false
                    }
                    val slug = cur.titleSlug.ifBlank { "SUBCOLAB_Video" }
                    playerReadyNotificationCallback?.invoke(
                        slug,
                        cur.cueCount,
                        false,
                        cur.isLiveStreaming,
                        !launchedDirectly,
                    )
                }
            }
        }
    }

    val liveSrtFile: File
        get() = File(appContext.filesDir, "live.srt")

    val liveOrigSrtFile: File
        get() = File(appContext.filesDir, "live_orig.srt")

    private val pinnedEnSrtFile: File
        get() = File(appContext.filesDir, "pinned_playback_en.srt")

    private val pinnedOrigSrtFile: File
        get() = File(appContext.filesDir, "pinned_playback_orig.srt")

    private fun packDir(packId: String): File =
        File(File(appContext.filesDir, "packs"), packId).apply { mkdirs() }

    private fun resumableDownloadsRoot(): File =
        File(File(appContext.filesDir, ".subcolab_data"), "resumable_downloads")

    private fun resumableDownloadsDir(packId: String): File =
        File(resumableDownloadsRoot(), packId)

    private fun findResumableException(t: Throwable?): ResumableDownloadException? {
        var cur = t
        var depth = 0
        while (cur != null && depth < 8) {
            if (cur is ResumableDownloadException) return cur
            cur = cur.cause
            depth++
        }
        return null
    }

    private fun rescuePartialDownloadForResume(
        packId: String,
        resumableEx: ResumableDownloadException,
        isAudio: Boolean,
    ): String? {
        val rawPath = resumableEx.partialOutputPath?.takeIf { it.isNotBlank() } ?: return null
        val srcTarget = File(rawPath)
        val srcDir = if (srcTarget.isDirectory) srcTarget else srcTarget.parentFile ?: return null
        if (!srcDir.exists() || !srcDir.isDirectory) return null

        val destDir = resumableDownloadsDir(packId)
        runCatching { if (destDir.exists()) destDir.deleteRecursively() }
        destDir.mkdirs()

        val stem = srcTarget.nameWithoutExtension
        val fullName = srcTarget.name
        var copiedAnyPartial = false

        srcDir.listFiles()?.forEach { child ->
            if (!child.isFile || child.length() <= 0L) return@forEach
            val matches = if (isAudio) {
                child.name.startsWith("raw_audio_track") ||
                    TempCacheSweeper.isYtDlpOrTempPartialName(child.name)
            } else {
                TempCacheSweeper.isYtDlpOrTempPartialName(child.name, stem) ||
                    child.name.startsWith("$fullName.") ||
                    (stem.isNotBlank() && child.name.startsWith("$stem.")) ||
                    TempCacheSweeper.isYtDlpOrTempPartialName(child.name)
            }
            if (matches) {
                val dest = File(destDir, child.name)
                runCatching {
                    child.copyTo(dest, overwrite = true)
                    if (dest.exists() && dest.length() > 0L) {
                        copiedAnyPartial = true
                    }
                }
            }
        }
        if (!copiedAnyPartial) {
            runCatching { destDir.deleteRecursively() }
            return null
        }
        AppLogger.i(TAG, "Rescued partial download (${resumableEx.lastProgressPercent}%) to ${destDir.absolutePath}")
        return if (isAudio) destDir.absolutePath else File(destDir, srcTarget.name).absolutePath
    }

    init {
        restorePersistedSession()
    }

    private fun restorePersistedSession() {
        val saved = settingsRepo.loadLastJobSession() ?: return
        runCatching { if (liveSrtFile.exists()) liveSrtFile.delete() }
        runCatching { if (liveOrigSrtFile.exists()) liveOrigSrtFile.delete() }
        runCatching { if (pinnedEnSrtFile.exists()) pinnedEnSrtFile.delete() }
        runCatching { if (pinnedOrigSrtFile.exists()) pinnedOrigSrtFile.delete() }

        val cleanedPacks = saved.savedPacks.filter {
            it.hasVideo || it.hasAudioTrack || it.hasSubtitles || it.isCancelled || it.isError
        }
        val dedupedPacks = com.subcolab.android.model.CanonicalMediaIdentity.deduplicatePacks(cleanedPacks)
        privateStateStore.dedupeAndPruneFoldersOnStartup(
            knownPackIds = dedupedPacks.map { it.effectiveId }.toSet(),
        )
        mutateState {
            it.copy(
                phase = JobPhase.IDLE,
                statusMessage = "Ready",
                detailMessage = "",
                currentUrl = "",
                titleSlug = "SUBCOLAB_Translated_Video",
                sourceLang = settingsRepo.settings.value.defaultSourceLang.ifBlank { "auto" },
                detectedOrigLang = null,
                cueCount = 0,
                origCueCount = 0,
                completedChunks = emptyList(),
                isPlayerReady = false,
                isReadyPromptVisible = false,
                selectedLocalVideoName = null,
                liveSrtPath = null,
                liveOrigSrtPath = null,
                playableVideoSource = null,
                playableAudioSource = null,
                savedPacks = dedupedPacks,
                playlists = saved.playlists,
                resumeFromSec = 0.0,
            )
        }
        AppLogger.i(
            TAG,
            "Restored downloads library: packs=${dedupedPacks.size} playlists=${saved.playlists.size} (last-played player state cleared)",
        )
    }

    private fun isVideoSourcePlayable(source: String): Boolean {
        val trimmed = source.trim()
        if (trimmed.isBlank()) return false
        if (trimmed.startsWith("content://", ignoreCase = true)) {
            return runCatching {
                appContext.contentResolver.openAssetFileDescriptor(Uri.parse(trimmed), "r")?.use { true }
                    ?: false
            }.getOrDefault(false)
        }
        if (trimmed.startsWith("file://", ignoreCase = true)) {
            val filePath = runCatching { Uri.parse(trimmed).path }.getOrNull().orEmpty()
            return filePath.isNotBlank() && File(filePath).let { it.exists() && it.length() > 0L }
        }
        return !trimmed.startsWith("http://", ignoreCase = true) &&
            !trimmed.startsWith("https://", ignoreCase = true) &&
            File(trimmed).let { it.exists() && it.length() > 0L }
    }

    private suspend fun extractAudioFromPlayablePackSources(
        pack: SavedPack,
        workDir: File,
        onStatus: (String) -> Unit,
        allowLockedVaultForAuthorizedJob: Boolean = false,
    ): File? {
        val candidates = linkedSetOf<String>()
        if (pack.isHiddenInVault) {
            if (!allowLockedVaultForAuthorizedJob && !hiddenVaultManager.isVaultUnlocked.value) return null
            pack.vaultVideoPath?.takeIf { it.isNotBlank() }?.let { candidates.add(it) }
        } else {
            pack.mp4UriString?.takeIf { it.isNotBlank() }?.let { candidates.add(it) }
            pack.internalVideoPath?.takeIf { it.isNotBlank() }?.let { candidates.add(it) }
            if (pack.isLocalVideo) {
                pack.sourceUrl.takeIf { it.isNotBlank() && !it.startsWith("http", ignoreCase = true) }?.let {
                    candidates.add(it)
                }
                pack.originalPublicUri?.takeIf { it.isNotBlank() && !it.startsWith("http", ignoreCase = true) }?.let {
                    candidates.add(it)
                }
            }
        }

        for (src in candidates) {
            if (!isVideoSourcePlayable(src)) continue
            val extracted = try {
                if (src.startsWith("content://", ignoreCase = true)) {
                    LocalAudioExtractor.extractAudioForColab(
                        context = appContext,
                        uri = Uri.parse(src),
                        workDir = workDir,
                        onStatus = onStatus,
                    ).audioFile
                } else {
                    val filePath = if (src.startsWith("file://", ignoreCase = true)) {
                        Uri.parse(src).path.orEmpty()
                    } else {
                        src
                    }
                    val f = File(filePath)
                    if (!f.exists() || f.length() <= 0L) null
                    else LocalAudioExtractor.extractAudioFromFile(appContext, f, workDir)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Throwable) {
                AppLogger.w(TAG, "Audio extraction fallback failed for source=$src: ${err.message}")
                null
            }
            if (extracted != null && extracted.exists() && extracted.length() > 0L) {
                return extracted
            }
        }
        return null
    }

    private fun persistSession(wasCompletedOverride: Boolean? = null) {
        val current = _state.value
        settingsRepo.saveLastJobSession(
            PersistedJobSession(
                currentUrl = "",
                titleSlug = "SUBCOLAB_Translated_Video",
                sourceLang = current.sourceLang,
                mode = current.mode,
                cueCount = 0,
                origCueCount = 0,
                detectedOrigLang = null,
                completedChunks = emptyList(),
                liveSrtPath = null,
                liveOrigSrtPath = null,
                playableVideoSource = null,
                selectedLocalVideoName = null,
                savedPacks = current.savedPacks,
                playlists = current.playlists,
                wasCompleted = false,
                resumeFromSec = 0.0,
            ),
        )
    }

    fun attachServiceCallbacks(
        onProgressNotify: (title: String, body: String, ongoing: Boolean) -> Unit,
        onPlayerReadyNotify: (titleSlug: String, cueCount: Int, isComplete: Boolean, isLiveStream: Boolean, useFullScreenIntent: Boolean) -> Unit,
        onQueuedReadyNotify: (queueId: String, titleSlug: String, cueCount: Int, isComplete: Boolean, isLiveStream: Boolean) -> Unit = { _, _, _, _, _ -> },
    ) {
        notificationCallback = onProgressNotify
        playerReadyNotificationCallback = onPlayerReadyNotify
        queuedReadyNotificationCallback = onQueuedReadyNotify
    }

    fun detachServiceCallbacks() {
        notificationCallback = null
        playerReadyNotificationCallback = null
        queuedReadyNotificationCallback = null
    }

    private fun normalizeVideoMaxHeight(rawHeight: Int): Int =
        if (rawHeight <= 0) 0 else rawHeight.coerceIn(360, 4320)

    private fun formatVideoHeightLabel(height: Int): String =
        if (height <= 0) "Best" else "${height}p"

    suspend fun inspectFormatsForUrl(rawUrl: String): Result<InspectedMediaFormats> = withContext(Dispatchers.IO) {
        val cleanUrl = UrlUnwrapper.extractAndUnwrap(rawUrl)
        if (!UrlUnwrapper.isValidVideoUrl(cleanUrl)) {
            return@withContext Result.failure(IllegalArgumentException("Enter or paste a valid video URL first."))
        }
        streamExtractor.cancelProcess("inspect_formats")
        val inspected = runCatching {
            streamExtractor.inspectMediaFormats(
                url = cleanUrl,
                cookiesFile = settingsRepo.cookiesFile,
                processId = "inspect_formats",
            )
        }.onFailure { err ->
            if (err is CancellationException) throw err
        }.getOrNull()
            ?: return@withContext Result.failure(
                IllegalStateException("Could not fetch formats for this link. Check connection or try another URL."),
            )
        if (inspected.videoFormatOptions.isEmpty() && inspected.videoHeights.isEmpty() && inspected.audioFormats.isEmpty()) {
            return@withContext Result.failure(
                IllegalStateException("No downloadable video or audio formats found for this URL."),
            )
        }
        Result.success(inspected)
    }

    fun startUrlJob(
        rawUrl: String,
        sourceLang: String,
        workflowMode: WorkflowMode = WorkflowMode.WATCH_NOW,
        fromExternalShare: Boolean = false,
        reusePreviousCache: Boolean = false,
        resumeFromSec: Double = 0.0,
        subtitleOptions: SubtitleRetranslateOptions? = null,
        forceReplace: Boolean = false,
        videoMaxHeight: Int = 720,
        audioQualityOverride: AudioQualityPreference? = null,
        bypassPlaylistExpansion: Boolean = false,
        titleHint: String? = null,
        playlistGroupName: String? = null,
        playlistSourceUrl: String? = null,
        playlistItemIndex: Int = 0,
        playlistItemTotal: Int = 0,
        clipSection: MediaClipSection? = null,
        targetDestination: com.subcolab.android.model.MediaDownloadDestination? = null,
        targetFolderId: String? = null,
    ): Int {
        val cleanUrl = UrlUnwrapper.extractAndUnwrap(rawUrl)
        if (!UrlUnwrapper.isValidVideoUrl(cleanUrl)) {
            mutateState {
                it.copy(
                    phase = JobPhase.ERROR,
                    statusMessage = "Invalid video link",
                    errorMessage = "Please enter or share a valid video URL.",
                    bannerEventId = newBannerEventId(),
                    downloadPercent = -1,
                    downloadSpeedText = null,
                    downloadEtaText = null,
                )
            }
            return -1
        }

        val effectiveMode = if (workflowMode == WorkflowMode.LOCAL_VIDEO_SUBTITLES) {
            WorkflowMode.DOWNLOAD_AND_TRANSLATE
        } else {
            workflowMode
        }
        val clampedHeight = normalizeVideoMaxHeight(videoMaxHeight)

        val settings = settingsRepo.settings.value
        val customs = privateStateStore.customModels.value
        val normalizedLang = sourceLang.ifBlank { "auto" }
        val defaultAsr = settings.transcribeModelId.ifBlank {
            AiModelCatalog.normalizeAsrModelId(
                settings.modelId,
                customs,
                includeWhisperJav = settings.whisperJavUnlocked,
            )
        }
        val defaultTrans = AiModelCatalog.normalizeTranslateModelId(settings.translateModelId, customs)
        val resolvedOptions = (subtitleOptions ?: SubtitleRetranslateOptions(
            sourceLang = normalizedLang,
            cleanAudio = settings.cleanAudio,
            vocalBoost = settings.defaultVocalBoost,
            includeOriginal = settings.defaultIncludeOriginalSubs,
            modelId = WhisperModels.normalize(settings.modelId),
            beamSize = if (settings.defaultHighPrecisionBeam) 8 else 5,
            qualityMode = settings.subtitleQualityMode,
            transcribeModelId = defaultAsr,
            translateModelId = defaultTrans,
        )).let { opts ->
            val asr = opts.effectiveTranscribeModelId(
                customs,
                includeWhisperJav = settings.whisperJavUnlocked,
            )
            val trans = AiModelCatalog.normalizeTranslateModelId(
                opts.translateModelId.ifBlank { defaultTrans },
                customs,
            )
            opts.copy(
                sourceLang = normalizedLang,
                modelId = WhisperModels.normalize(AiModelCatalog.toWorkerFasterWhisperArg(asr)),
                transcribeModelId = asr,
                translateModelId = trans,
                beamSize = opts.beamSize.coerceIn(1, 10),
            )
        }

        // For explicit playlist/album links shared into Save Media (phone-network only),
        // inspect up to 50 tracks via --flat-playlist -J and enqueue sequentially without touching Colab.
        if (!bypassPlaylistExpansion && !effectiveMode.usesColab && clipSection == null && UrlUnwrapper.isExplicitPlaylistUrl(cleanUrl)) {
            val hadActive = hasActiveJob()
            val playlistToken = if (!hadActive) activeJobToken.incrementAndGet() else activeJobToken.get()
            if (!hadActive) {
                startForegroundServiceSafe()
                mutateState {
                    it.copy(
                        phase = JobPhase.EXTRACTING_STREAM,
                        statusMessage = "Inspecting playlist tracks on phone network...",
                        detailMessage = cleanUrl,
                        currentUrl = cleanUrl,
                        mode = effectiveMode,
                        activePackId = null,
                        errorMessage = null,
                        requiresColabAuth = false,
                    )
                }
            }
            lateinit var inspectJob: Job
            inspectJob = scope.launch {
                try {
                    val inspection = withTimeoutOrNull(40_000L) {
                        streamExtractor.extractPlaylistWithTitle(
                            url = cleanUrl,
                            cookiesFile = settingsRepo.cookiesFile,
                            maxItems = 50,
                            processId = "inspect_playlist",
                        )
                    }
                    ensureActive()
                    if (!hadActive && !isJobCurrent(playlistToken)) return@launch

                    if (inspection == null) {
                        streamExtractor.cancelProcess("inspect_playlist")
                        val errMsg = "Playlist inspection timed out on phone network."
                        if (!hadActive) {
                            handlePipelineFailure(playlistToken, IllegalStateException(errMsg), fromExternalShare)
                        } else {
                            recordErrorPack(cleanUrl, effectiveMode, errMsg)
                        }
                        return@launch
                    }

                    val entries = inspection.entries
                    if (entries.isEmpty()) {
                        val errMsg = "No downloadable entries found in playlist link."
                        if (!hadActive) {
                            handlePipelineFailure(playlistToken, IllegalStateException(errMsg), fromExternalShare)
                        } else {
                            recordErrorPack(cleanUrl, effectiveMode, errMsg)
                        }
                        return@launch
                    }

                    val resolvedGroupName = inspection.title?.trim()?.takeIf { it.isNotBlank() }
                        ?: "Playlist (${entries.size} tracks)"
                    AppLogger.i(TAG, "Expanded playlist '$resolvedGroupName' (${entries.size} entries) for direct ${effectiveMode.name}: $cleanUrl")

                    if (!hadActive && activeJob === inspectJob) {
                        activeJob = null
                    }

                    val totalEntries = entries.size
                    fun toQueuedPlaylistItem(entryUrl: String, entryTitle: String?, itemIndex: Int): QueuedJobItem? {
                        val entryCleanUrl = UrlUnwrapper.extractAndUnwrap(entryUrl)
                        if (!UrlUnwrapper.isValidVideoUrl(entryCleanUrl)) return null
                        val precomputedSlug = entryTitle?.takeIf { it.isNotBlank() }?.let { rawHint ->
                            LocalAudioExtractor.buildTitleSlug(
                                rawHint.replace(Regex("\\s*-\\s*(YouTube|Dailymotion|Bilibili)$", RegexOption.IGNORE_CASE), ""),
                            ).takeIf { it.length >= 3 }
                        }
                        val fallbackSlug = precomputedSlug ?: (
                            Uri.parse(entryCleanUrl).lastPathSegment
                                ?.takeIf { it.isNotBlank() && it != "watch" }
                                ?.let { LocalAudioExtractor.buildTitleSlug(it) }
                                ?: entryCleanUrl.removePrefix("https://").removePrefix("http://").take(36)
                            )
                        return QueuedJobItem(
                            queueId = UUID.randomUUID().toString().take(10),
                            rawUrl = entryUrl,
                            normalizedUrl = entryCleanUrl,
                            titleSlug = fallbackSlug,
                            sourceLang = normalizedLang,
                            mode = effectiveMode,
                            fromExternalShare = fromExternalShare,
                            videoMaxHeight = clampedHeight,
                            audioQualityOverride = audioQualityOverride,
                            subtitleOptions = resolvedOptions,
                            playlistGroupName = resolvedGroupName,
                            playlistSourceUrl = cleanUrl,
                            playlistItemIndex = itemIndex,
                            playlistItemTotal = totalEntries,
                            targetDestination = targetDestination,
                            targetFolderId = targetFolderId,
                        )
                    }

                    val startFirstImmediately = forceReplace || !hadActive
                    val queuedBatch = entries.mapIndexedNotNull { idx, entry ->
                        if (startFirstImmediately && idx == 0) null
                        else toQueuedPlaylistItem(entry.url, entry.title, idx + 1)
                    }
                    if (queuedBatch.isNotEmpty()) {
                        synchronized(queueLock) {
                            mutateState { st ->
                                st.copy(queuedJobs = st.queuedJobs + queuedBatch)
                            }
                        }
                        AppLogger.i(TAG, "Enqueued ${queuedBatch.size} additional tracks from playlist '$resolvedGroupName'")
                    }
                    if (startFirstImmediately) {
                        val first = entries.first()
                        startUrlJob(
                            rawUrl = first.url,
                            sourceLang = normalizedLang,
                            workflowMode = effectiveMode,
                            fromExternalShare = fromExternalShare,
                            reusePreviousCache = false,
                            resumeFromSec = 0.0,
                            subtitleOptions = resolvedOptions,
                            forceReplace = true,
                            videoMaxHeight = clampedHeight,
                            audioQualityOverride = audioQualityOverride,
                            bypassPlaylistExpansion = true,
                            titleHint = first.title,
                            playlistGroupName = resolvedGroupName,
                            playlistSourceUrl = cleanUrl,
                            playlistItemIndex = 1,
                            playlistItemTotal = totalEntries,
                            targetDestination = targetDestination,
                            targetFolderId = targetFolderId,
                        )
                    }
                } catch (ce: CancellationException) {
                    streamExtractor.cancelProcess("inspect_playlist")
                    throw ce
                } catch (t: Throwable) {
                    if (!hadActive) {
                        handlePipelineFailure(playlistToken, t, fromExternalShare)
                    } else {
                        recordErrorPack(cleanUrl, effectiveMode, t.message ?: "Playlist inspection error")
                    }
                }
            }
            playlistExpandJobs.add(inspectJob)
            inspectJob.invokeOnCompletion { playlistExpandJobs.remove(inspectJob) }
            if (!hadActive) {
                activeJob = inspectJob
            }
            return if (hadActive) (_state.value.queuedJobs.size + 1) else 0
        }

        if (!forceReplace && hasActiveJob()) {
            val queueId = UUID.randomUUID().toString().take(10)
            val precomputedSlug = titleHint?.takeIf { it.isNotBlank() }?.let { rawHint ->
                LocalAudioExtractor.buildTitleSlug(
                    rawHint.replace(Regex("\\s*-\\s*(YouTube|Dailymotion|Bilibili)$", RegexOption.IGNORE_CASE), ""),
                ).takeIf { it.length >= 3 }
            }
            val fallbackSlug = precomputedSlug ?: (
                Uri.parse(cleanUrl).lastPathSegment
                    ?.takeIf { it.isNotBlank() && it != "watch" }
                    ?.let { LocalAudioExtractor.buildTitleSlug(it) }
                    ?: cleanUrl.removePrefix("https://").removePrefix("http://").take(36)
                )
            val queuedItem = QueuedJobItem(
                queueId = queueId,
                rawUrl = rawUrl,
                normalizedUrl = cleanUrl,
                titleSlug = fallbackSlug,
                sourceLang = normalizedLang,
                mode = effectiveMode,
                fromExternalShare = fromExternalShare,
                videoMaxHeight = clampedHeight,
                audioQualityOverride = audioQualityOverride,
                subtitleOptions = resolvedOptions,
                playlistGroupName = playlistGroupName,
                playlistSourceUrl = playlistSourceUrl,
                playlistItemIndex = playlistItemIndex,
                playlistItemTotal = playlistItemTotal,
                clipSection = clipSection,
                targetDestination = targetDestination,
                targetFolderId = targetFolderId,
            )
            var queuePosition = 1
            synchronized(queueLock) {
                mutateState { st ->
                    val nextList = st.queuedJobs + queuedItem
                    queuePosition = nextList.size
                    st.copy(queuedJobs = nextList)
                }
            }
            AppLogger.i(TAG, "Queued URL job #$queuePosition ($queueId): mode=$effectiveMode url=$cleanUrl model=${resolvedOptions.modelId}")
            if (precomputedSlug == null) {
                scope.launch {
                    val hint = runCatching {
                        streamExtractor.fetchTitleHint(cleanUrl, settingsRepo.cookiesFile)
                    }.getOrNull()
                    if (!hint.isNullOrBlank()) {
                        val cleanSlug = LocalAudioExtractor.buildTitleSlug(
                            hint.replace(Regex("\\s*-\\s*(YouTube|Dailymotion)$", RegexOption.IGNORE_CASE), ""),
                        )
                        if (cleanSlug.length >= 3) {
                            synchronized(queueLock) {
                                mutateState { st ->
                                    st.copy(
                                        queuedJobs = st.queuedJobs.map { q ->
                                            if (q.queueId == queueId) q.copy(titleSlug = cleanSlug) else q
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
            return queuePosition
        }

        AppLogger.i(TAG, "Starting URL job: mode=$effectiveMode url=$cleanUrl lang=$normalizedLang maxH=${formatVideoHeightLabel(clampedHeight)} model=${resolvedOptions.modelId} externalShare=$fromExternalShare reuse=$reusePreviousCache resumeSec=$resumeFromSec")
        startForegroundServiceSafe()

        synchronized(playerMirrorLock) {
            isPlaybackPinned = false
        }
        closePinnedPlaybackProxy()

        val jobToken = activeJobToken.incrementAndGet()
        activeJob?.cancel()
        closeLiveStreamProxy()
        mutateState {
            it.copy(
                activeJobQueueId = null,
                isActiveJobQueued = false,
                playableVideoSource = null,
                playableAudioSource = null,
                playableChunks = emptyList(),
                liveSrtPath = null,
                liveOrigSrtPath = null,
                cueCount = 0,
                origCueCount = 0,
                isPlayerReady = false,
                isReadyPromptVisible = false,
            )
        }
        activeJob = scope.launch {
            runUrlPipeline(
                jobToken = jobToken,
                cleanUrl = cleanUrl,
                rawUrl = rawUrl,
                sourceLang = normalizedLang,
                workflowMode = effectiveMode,
                fromExternalShare = fromExternalShare,
                reusePreviousCache = reusePreviousCache,
                resumeFromSec = resumeFromSec,
                subtitleOptions = resolvedOptions,
                isQueuedJob = false,
                queueId = null,
                videoMaxHeight = clampedHeight,
                audioQualityOverride = audioQualityOverride,
                playlistGroupName = playlistGroupName,
                playlistSourceUrl = playlistSourceUrl,
                playlistItemIndex = playlistItemIndex,
                playlistItemTotal = playlistItemTotal,
                clipSection = clipSection,
                targetDestination = targetDestination,
                targetFolderId = targetFolderId,
            )
        }
        return 0
    }

    private fun startQueuedUrlJobInternal(item: QueuedJobItem) {
        AppLogger.i(TAG, "Starting next queued URL job (${item.queueId}): mode=${item.mode} url=${item.normalizedUrl}")
        queuedJobAcceptedByUser = false
        synchronized(playerMirrorLock) {
            isPlaybackPinned = false
        }
        closePinnedPlaybackProxy()
        startForegroundServiceSafe()

        val jobToken = activeJobToken.incrementAndGet()
        activeJob?.cancel()
        closeLiveStreamProxy()
        mutateState {
            it.copy(
                activeJobQueueId = item.queueId,
                isActiveJobQueued = true,
            )
        }
        activeJob = scope.launch {
            runUrlPipeline(
                jobToken = jobToken,
                cleanUrl = item.normalizedUrl,
                rawUrl = item.rawUrl,
                sourceLang = item.sourceLang,
                workflowMode = item.mode,
                fromExternalShare = item.fromExternalShare,
                reusePreviousCache = false,
                resumeFromSec = 0.0,
                subtitleOptions = item.subtitleOptions,
                isQueuedJob = true,
                queueId = item.queueId,
                videoMaxHeight = item.videoMaxHeight,
                audioQualityOverride = item.audioQualityOverride,
                playlistGroupName = item.playlistGroupName,
                playlistSourceUrl = item.playlistSourceUrl,
                playlistItemIndex = item.playlistItemIndex,
                playlistItemTotal = item.playlistItemTotal,
                clipSection = item.clipSection,
                targetDestination = item.targetDestination,
                targetFolderId = item.targetFolderId,
            )
        }
    }

    private fun startNextQueuedJobIfAny(finishedJobToken: Long, finishedQueueId: String?) {
        if (!isJobCurrent(finishedJobToken)) return
        snapshotFinishedQueuedJobForOffer(finishedQueueId)
        val nextItem: QueuedJobItem? = synchronized(queueLock) {
            val current = _state.value.queuedJobs
            if (current.isEmpty()) {
                null
            } else {
                val head = current.first()
                mutateState { st -> st.copy(queuedJobs = st.queuedJobs.drop(1)) }
                head
            }
        }
        if (nextItem != null) {
            startQueuedUrlJobInternal(nextItem)
        } else {
            mutateState { it.copy(activeJobQueueId = null, isActiveJobQueued = false) }
            scheduleIdleCacheSweepIfDue()
        }
    }

    @Volatile
    private var lastIdleCacheSweepMs: Long = 0L

    private fun scheduleIdleCacheSweepIfDue() {
        val now = System.currentTimeMillis()
        if (now - lastIdleCacheSweepMs < 30L * 60L * 1000L) return
        lastIdleCacheSweepMs = now
        scope.launch(Dispatchers.IO) {
            runCatching {
                TempCacheSweeper.sweepOrphanedCacheFiles(
                    context = appContext,
                    extraProtectedDirs = listOf(
                        privateStateStore.privateRootDir,
                        privateStateStore.sharedMediaDir,
                        hiddenVaultManager.vaultRootDir,
                    ),
                )
            }
        }
    }

    fun removeQueuedJob(queueId: String) {
        var removedItem: QueuedJobItem? = null
        synchronized(queueLock) {
            mutateState { st ->
                removedItem = st.queuedJobs.firstOrNull { it.queueId == queueId }
                st.copy(queuedJobs = st.queuedJobs.filterNot { it.queueId == queueId })
            }
        }
        removedItem?.let { item ->
            preserveQueuedItemAsCancelledPack(item)
            persistSession()
        }
    }

    fun cancelQueuedReadyOffer(queueId: String) {
        val st = _state.value
        val matchingOffer = st.readyQueuedOffers.firstOrNull { it.queueId == queueId }
        val isTargetCurrentlyActive = st.activeJobQueueId == queueId && hasActiveJob()

        dismissedOfferQueueIds.add(queueId)
        mutateState { cur ->
            cur.copy(readyQueuedOffers = cur.readyQueuedOffers.filterNot { it.queueId == queueId })
        }
        runCatching { offerEnSrtFile(queueId).delete() }
        runCatching { offerOrigSrtFile(queueId).delete() }
        synchronized(liveProxyLock) {
            offerProxies.remove(queueId)?.let { runCatching { it.close() } }
        }

        if (isTargetCurrentlyActive) {
            AppLogger.i(TAG, "Cancelling active queued job $queueId and starting next in queue")
            preserveActiveJobPackAsCancelled(
                overridePackId = matchingOffer?.packId,
                overrideTitle = matchingOffer?.titleSlug,
            )
            val cancelledToken = activeJobToken.incrementAndGet()
            streamExtractor.cancelProcess("resolve_stream")
            streamExtractor.cancelProcess("relay_audio")
            streamExtractor.cancelProcess("save_mp4")
            streamExtractor.cancelProcess("save_audio")
            streamExtractor.cancelProcess("inspect_formats")
            streamExtractor.cancelProcess("inspect_playlist")
            activeJob?.cancel()
            activeJob = null
            closeLiveStreamProxy()

            val hasNextQueued = _state.value.queuedJobs.isNotEmpty()
            mutateState { cur ->
                val cleanedVideo = cur.playableVideoSource?.takeUnless { src -> src.startsWith("http") }
                cur.copy(
                    phase = JobPhase.CANCELLED,
                    statusMessage = if (hasNextQueued) {
                        "Queued job cancelled — starting next..."
                    } else {
                        "Queued job cancelled (T4 GPU kept warm)"
                    },
                    detailMessage = cur.currentUrl,
                    translationProgressText = null,
                    activePackId = null,
                    activeJobQueueId = null,
                    isActiveJobQueued = false,
                    playableVideoSource = cleanedVideo,
                    playableAudioSource = null,
                    isLiveStreaming = false,
                    playableChunks = emptyList(),
                    isStitching = false,
                    isChunkDownloadComplete = false,
                    chunkDownloadStatus = null,
                    isPlayerReady = false,
                    isReadyPromptVisible = false,
                    downloadPercent = -1,
                    downloadSpeedText = null,
                    downloadEtaText = null,
                    playlistItemIndex = if (hasNextQueued) cur.playlistItemIndex else 0,
                    playlistItemTotal = if (hasNextQueued) cur.playlistItemTotal else 0,
                    bannerEventId = newBannerEventId(),
                )
            }
            persistSession(wasCompletedOverride = false)
            if (!hasNextQueued) {
                notificationCallback?.invoke(
                    "SUBCOLAB — T4 Warm",
                    "Queued job cancelled. Colab T4 GPU is ready for your next video.",
                    false,
                )
            }

            val s = settingsRepo.settings.value
            scope.launch {
                colabClient.sendAbortSignal(
                    useCustomTunnel = s.useCustomTunnel,
                    customTunnelUrl = s.customTunnelUrl,
                    customTunnelToken = s.customTunnelToken,
                )
                if (hasNextQueued) {
                    startNextQueuedJobIfAny(cancelledToken, null)
                }
            }
        } else {
            AppLogger.i(TAG, "Cancelling queued ready offer $queueId (already finished or background)")
            if (matchingOffer != null && st.savedPacks.none { it.effectiveId == matchingOffer.packId }) {
                val packId = matchingOffer.packId.ifBlank { queueId }
                val cleanSlug = matchingOffer.titleSlug.ifBlank { "SUBCOLAB_Video" }
                val pack = SavedPack(
                    id = packId,
                    titleSlug = cleanSlug,
                    folderName = MediaStoreSaver.buildShortFolderName(cleanSlug),
                    sourceUrl = st.currentUrl.takeIf { UrlUnwrapper.isValidVideoUrl(it) } ?: matchingOffer.playableVideoSource,
                    sourceLang = st.sourceLang.ifBlank { "auto" },
                    thumbnailPath = ThumbnailHelper.thumbPathIfExists(appContext, packId, null),
                    isCancelled = true,
                    createdAtMs = System.currentTimeMillis(),
                )
                upsertSavedPack(pack)
                persistSession()
                ensurePackThumbnail(pack.effectiveId)
            }
            if (!hasActiveJob() && _state.value.queuedJobs.isNotEmpty()) {
                startNextQueuedJobIfAny(activeJobToken.get(), null)
            }
        }
    }

    fun switchToQueuedOffer(queueId: String): Boolean {
        val st = _state.value
        val offer = st.readyQueuedOffers.firstOrNull { it.queueId == queueId }
        val isActiveStream = st.activeJobQueueId == queueId

        dismissedOfferQueueIds.add(queueId)
        mutateState { cur ->
            cur.copy(readyQueuedOffers = cur.readyQueuedOffers.filterNot { it.queueId == queueId })
        }

        if (isActiveStream && hasActiveJob()) {
            // Active job is still streaming/translating: unpin old playback and mirror active job live!
            queuedJobAcceptedByUser = true
            closePinnedPlaybackProxy()
            synchronized(playerMirrorLock) {
                isPlaybackPinned = false
                _playerState.value = _state.value.copy(
                    isPlayerReady = true,
                    isReadyPromptVisible = false,
                )
                _playerSrtRevision.value = _liveSrtRevision.value + 1L
            }
            AppLogger.i(TAG, "Switched player to live active queued job $queueId (${_state.value.titleSlug})")
            return true
        }

        if (offer == null) return false

        val offerEnFile = offer.enSrtPath?.let { File(it) }?.takeIf { it.exists() && it.length() > 0L }
        val offerOrigFile = offer.origSrtPath?.let { File(it) }?.takeIf { it.exists() && it.length() > 0L }
        val savedPack = st.savedPacks.firstOrNull { it.effectiveId == offer.packId }
        val resolvedEn = offerEnFile ?: savedPack?.internalEnSrtPath?.let { File(it) }?.takeIf { it.exists() && it.length() > 0L }
        val resolvedOrig = offerOrigFile ?: savedPack?.internalOrigSrtPath?.let { File(it) }?.takeIf { it.exists() && it.length() > 0L }

        if (resolvedEn != null) {
            runCatching { resolvedEn.copyTo(pinnedEnSrtFile, overwrite = true) }
        } else if (pinnedEnSrtFile.exists()) {
            runCatching { pinnedEnSrtFile.delete() }
        }
        if (resolvedOrig != null) {
            runCatching { resolvedOrig.copyTo(pinnedOrigSrtFile, overwrite = true) }
        } else if (pinnedOrigSrtFile.exists()) {
            runCatching { pinnedOrigSrtFile.delete() }
        }

        synchronized(liveProxyLock) {
            val prevPinned = pinnedPlaybackProxy
            val newProxy = offerProxies.remove(queueId)
            pinnedPlaybackProxy = newProxy
            if (prevPinned != null && prevPinned !== newProxy) {
                runCatching { prevPinned.close() }
            }
        }

        synchronized(playerMirrorLock) {
            isPlaybackPinned = true
            _playerState.value = JobProgressState(
                phase = JobPhase.COMPLETED,
                titleSlug = offer.titleSlug,
                detectedOrigLang = offer.detectedOrigLang,
                mode = WorkflowMode.WATCH_NOW,
                cueCount = offer.cueCount,
                origCueCount = offer.origCueCount,
                isPlayerReady = true,
                isReadyPromptVisible = false,
                liveSrtPath = pinnedEnSrtFile.takeIf { it.exists() && it.length() > 0L }?.absolutePath,
                liveOrigSrtPath = pinnedOrigSrtFile.takeIf { it.exists() && it.length() > 0L }?.absolutePath,
                playableVideoSource = offer.playableVideoSource,
                playableAudioSource = offer.playableAudioSource,
                isLiveStreaming = offer.isLiveStreaming,
                activePackId = offer.packId.ifBlank { null },
                currentUrl = savedPack?.sourceUrl ?: offer.playableVideoSource,
            )
            _playerSrtRevision.value = _playerSrtRevision.value + 1L
        }
        AppLogger.i(TAG, "Switched player to completed queued offer $queueId (${offer.titleSlug})")
        return true
    }

    fun startLocalVideoJob(
        videoUriString: String,
        sourceLang: String,
        qualityMode: SubtitleQualityMode = settingsRepo.settings.value.subtitleQualityMode,
        subtitleOptions: SubtitleRetranslateOptions? = null,
    ) {
        val uri = runCatching { Uri.parse(videoUriString) }.getOrNull()
        if (uri == null || videoUriString.isBlank()) {
            mutateState {
                it.copy(
                    phase = JobPhase.ERROR,
                    statusMessage = "No video selected",
                    errorMessage = "Please select a saved video file from your device.",
                    bannerEventId = newBannerEventId(),
                    downloadPercent = -1,
                    downloadSpeedText = null,
                    downloadEtaText = null,
                )
            }
            return
        }

        AppLogger.i(TAG, "Starting local device video subtitle job: uri=$videoUriString lang=$sourceLang quality=$qualityMode")
        startForegroundServiceSafe()

        synchronized(playerMirrorLock) { isPlaybackPinned = false }
        closePinnedPlaybackProxy()

        val jobToken = activeJobToken.incrementAndGet()
        activeJob?.cancel()
        closeLiveStreamProxy()
        mutateState {
            it.copy(
                playableVideoSource = null,
                playableAudioSource = null,
                playableChunks = emptyList(),
                liveSrtPath = null,
                liveOrigSrtPath = null,
                cueCount = 0,
                origCueCount = 0,
                isPlayerReady = false,
                isReadyPromptVisible = false,
            )
        }
        activeJob = scope.launch {
            runLocalVideoPipeline(
                jobToken = jobToken,
                uri = uri,
                videoUriString = videoUriString,
                sourceLang = sourceLang.ifBlank { "auto" },
                qualityMode = qualityMode,
                subtitleOptions = subtitleOptions,
            )
        }
    }

    fun redownloadPackVideo(
        packId: String,
        maxHeight: Int = 720,
    ) {
        val pack = _state.value.savedPacks.firstOrNull { it.effectiveId == packId } ?: return
        if (pack.isLocalVideo || !UrlUnwrapper.isValidVideoUrl(pack.sourceUrl)) {
            mutateState {
                it.copy(
                    statusMessage = "Local device video cannot be re-downloaded from URL.",
                )
            }
            return
        }

        AppLogger.i(TAG, "Starting background video re-download: pack=${pack.effectiveFolder} res=${maxHeight}p")
        startForegroundServiceSafe()

        val jobToken = activeJobToken.incrementAndGet()
        activeJob?.cancel()
        activeJob = scope.launch {
            runPackVideoDownload(jobToken, pack, maxHeight)
        }
    }

    fun redownloadPackAudio(
        packId: String,
        formatId: String? = null,
    ) {
        val pack = _state.value.savedPacks.firstOrNull { it.effectiveId == packId } ?: return
        if (pack.isLocalVideo || !UrlUnwrapper.isValidVideoUrl(pack.sourceUrl)) {
            mutateState {
                it.copy(
                    statusMessage = "Local device file cannot download remote audio track.",
                )
            }
            return
        }

        AppLogger.i(TAG, "Starting phone-network audio download: pack=${pack.effectiveFolder} formatId=${formatId ?: "auto_best"}")
        startForegroundServiceSafe()

        val jobToken = activeJobToken.incrementAndGet()
        activeJob?.cancel()
        activeJob = scope.launch {
            runDirectPackAudioDownload(jobToken, pack, formatId)
        }
    }

    fun resumeFailedPackDownload(packId: String) {
        val pack = _state.value.savedPacks.firstOrNull { it.effectiveId == packId } ?: return
        val dlUrl = pack.failedDownloadUrl?.takeIf { it.isNotBlank() }
            ?: pack.sourceUrl.takeIf { UrlUnwrapper.isValidVideoUrl(it) }
            ?: return
        val resumedDir = resumableDownloadsDir(packId)

        AppLogger.i(
            TAG,
            "Resuming failed pack=${pack.effectiveFolder} isAudio=${pack.failedIsAudio} prevPct=${pack.failedProgressPercent}%",
        )
        startForegroundServiceSafe()

        val jobToken = activeJobToken.incrementAndGet()
        activeJob?.cancel()
        activeJob = scope.launch {
            if (pack.failedIsAudio) {
                val workDir = File(appContext.cacheDir, "resume_audio_$packId").apply { mkdirs() }
                if (resumedDir.exists() && resumedDir.isDirectory) {
                    resumedDir.listFiles()?.filter { it.isFile && it.length() > 0L }?.forEach { part ->
                        runCatching { part.copyTo(File(workDir, part.name), overwrite = true) }
                    }
                }
                val folder = if (pack.hasVideo) pack.effectiveFolder else ""
                mutateState {
                    it.copy(
                        phase = JobPhase.SAVING_PACK,
                        statusMessage = "Resuming audio download for ${pack.displayName}...",
                        currentUrl = dlUrl,
                        titleSlug = pack.titleSlug,
                        mode = WorkflowMode.DIRECT_AUDIO_ONLY,
                        activePackId = packId,
                        savePackStatus = SavePackStatus.SAVING,
                        saveProgressPercent = pack.failedProgressPercent.coerceIn(5, 85),
                        saveStatusText = "Resuming from ${pack.failedProgressPercent.coerceAtLeast(0)}%...",
                        downloadPercent = pack.failedProgressPercent,
                        downloadSpeedText = null,
                        downloadEtaText = null,
                        errorMessage = null,
                        requiresColabAuth = false,
                    )
                }
                updateNotification("SUBCOLAB — Resuming Audio", pack.displayName, ongoing = true)
                try {
                    val inspected = if (pack.thumbnailUrl.isNullOrBlank()) {
                        runCatching {
                            streamExtractor.inspectMediaFormats(
                                url = dlUrl,
                                cookiesFile = settingsRepo.cookiesFile,
                                processId = "inspect_formats",
                            )
                        }.getOrNull()
                    } else null
                    assertJobCurrent(jobToken)
                    val fileStem = MediaStoreSaver.sanitizeFileStem(pack.displayName)
                    val thumbUrl = pack.thumbnailUrl ?: inspected?.thumbnailUrl
                    val durationMs = ((inspected?.durationSec ?: 0.0) * 1000.0).toLong()
                        .takeIf { it > 0L } ?: pack.durationMs
                    executeDirectAudioSave(
                        jobToken = jobToken,
                        cleanUrl = dlUrl,
                        packId = packId,
                        resolvedSlug = pack.titleSlug,
                        folder = folder,
                        fileStem = fileStem,
                        cleanTitle = pack.displayName,
                        artist = pack.artist ?: inspected?.artist,
                        album = pack.album ?: inspected?.album ?: "SUBCOLAB",
                        uploadYear = pack.uploadYear ?: inspected?.uploadYear,
                        uploadDate = pack.uploadDate ?: inspected?.uploadDate,
                        durationMs = durationMs,
                        thumbUrl = thumbUrl,
                        inspected = inspected,
                        availableHeights = pack.availableVideoHeights.ifEmpty { inspected?.videoHeights.orEmpty() },
                        existingPack = pack,
                        workDir = workDir,
                        preferredFormatId = pack.failedFormatId ?: pack.audioFormatId,
                        playlistGroupName = pack.playlistGroupName,
                        playlistSourceUrl = pack.playlistSourceUrl,
                        preserveExistingPart = true,
                    )
                    runCatching { resumableDirCleanup(packId) }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    handlePipelineFailure(
                        jobToken = jobToken,
                        t = t,
                        fromExternalShare = false,
                        resumableUrl = dlUrl,
                        resumableMaxHeight = pack.failedMaxHeight,
                        resumableIsAudio = true,
                        resumableFormatId = pack.failedFormatId ?: pack.audioFormatId,
                    )
                } finally {
                    runCatching { workDir.deleteRecursively() }
                    if (isJobCurrent(jobToken)) {
                        activeJob = null
                        startNextQueuedJobIfAny(jobToken, null)
                    }
                }
            } else {
                val settings = settingsRepo.settings.value
                val targetH = if (pack.failedMaxHeight <= 0) {
                    0
                } else {
                    pack.failedMaxHeight.takeIf { it in 360..4320 } ?: normalizeVideoMaxHeight(settings.defaultVideoMaxHeight)
                }
                val heightLabel = formatVideoHeightLabel(targetH)
                val workDir = File(appContext.cacheDir, "resume_mp4_$packId").apply { mkdirs() }
                val targetName = pack.failedOutputPath?.let { File(it).name }
                    ?.takeIf { it.endsWith(".mp4", ignoreCase = true) }
                    ?: "direct_video.mp4"
                val tempMp4 = File(workDir, targetName)
                if (resumedDir.exists() && resumedDir.isDirectory) {
                    resumedDir.listFiles()?.filter { it.isFile && it.length() > 0L }?.forEach { part ->
                        runCatching { part.copyTo(File(workDir, part.name), overwrite = true) }
                    }
                }
                val folder = pack.effectiveFolder
                val fileStem = MediaStoreSaver.sanitizeFileStem(pack.displayName)
                mutateState {
                    it.copy(
                        phase = JobPhase.SAVING_PACK,
                        statusMessage = "Resuming $heightLabel MP4 for ${pack.displayName}...",
                        currentUrl = dlUrl,
                        titleSlug = pack.titleSlug,
                        mode = WorkflowMode.DIRECT_VIDEO_ONLY,
                        activePackId = packId,
                        savePackStatus = SavePackStatus.SAVING,
                        saveProgressPercent = pack.failedProgressPercent.coerceIn(0, 99),
                        saveStatusText = "Resuming from ${pack.failedProgressPercent.coerceAtLeast(0)}%...",
                        downloadPercent = pack.failedProgressPercent,
                        downloadSpeedText = null,
                        downloadEtaText = null,
                        errorMessage = null,
                        requiresColabAuth = false,
                    )
                }
                updateNotification("SUBCOLAB — Resuming $heightLabel Video", pack.displayName, ongoing = true)
                try {
                    streamExtractor.cancelProcess("save_mp4")
                    val downloadedMp4 = streamExtractor.downloadMp4ForSave(
                        url = dlUrl,
                        outputMp4 = tempMp4,
                        cookiesFile = settingsRepo.cookiesFile,
                        maxHeight = targetH,
                        processId = "save_mp4",
                        turboMultiStreamEnabled = settings.turboMultiStreamEnabled,
                        nonYoutubeStreamCount = settings.resolvedNonYoutubeStreamCount,
                        autoResumeEnabled = settings.autoResumeEnabled,
                        onRecoveryStatus = { reason ->
                            if (isJobCurrent(jobToken)) {
                                mutateState { it.copy(saveStatusText = reason) }
                            }
                        },
                        onTransferProgress = { tp ->
                            applyTransferProgress(
                                jobToken = jobToken,
                                prefix = "Resuming <=${targetH}p MP4",
                                tp = tp,
                            )
                        },
                    )
                    assertJobCurrent(jobToken)

                    MediaStoreSaver.deleteSavedEntry(appContext, pack.mp4UriString, pack.mp4DisplayPath)
                    pack.internalVideoPath?.let { runCatching { File(it).delete() } }

                    val savedMp4 = MediaStoreSaver.saveBinaryFile(
                        context = appContext,
                        sourceFile = downloadedMp4,
                        targetFileName = "$fileStem.mp4",
                        mimeType = "video/mp4",
                        subfolder = folder,
                        overwriteExisting = true,
                    )
                    var fallbackPath: String? = null
                    if (savedMp4?.uriString == null) {
                        val dest = File(packDir(packId), "video.mp4")
                        downloadedMp4.copyTo(dest, overwrite = true)
                        fallbackPath = dest.absolutePath
                    }
                    val playableVideo = savedMp4?.uriString ?: fallbackPath
                        ?: error("Saved MP4 path unavailable.")
                    val thumbPath = ThumbnailHelper.resolveOrCreateThumbnail(
                        context = appContext,
                        packId = packId,
                        storedPath = pack.thumbnailPath,
                        thumbnailUrl = pack.thumbnailUrl,
                        sourceUrl = dlUrl,
                        mp4UriString = savedMp4?.uriString,
                        internalVideoPath = fallbackPath,
                    )
                    val updatedPack = pack.copy(
                        mp4DisplayPath = savedMp4?.displayPath,
                        mp4UriString = savedMp4?.uriString,
                        internalVideoPath = fallbackPath,
                        videoResolution = targetH,
                        thumbnailPath = thumbPath ?: pack.thumbnailPath,
                        isCancelled = false,
                        isError = false,
                        errorSummary = null,
                        failedDownloadUrl = null,
                        failedOutputPath = null,
                        failedFormatId = null,
                        failedProgressPercent = -1,
                        createdAtMs = System.currentTimeMillis(),
                    )
                    upsertSavedPack(updatedPack)
                    runCatching { resumableDirCleanup(packId) }

                    mutateState {
                        it.copy(
                            phase = JobPhase.COMPLETED,
                            statusMessage = "Saved ${targetH}p Video to Downloads/SUBCOLAB/$folder/",
                            translationProgressText = "Phone network • ${targetH}p MP4",
                            activePackId = null,
                            savePackStatus = SavePackStatus.SAVED,
                            saveProgressPercent = 100,
                            saveStatusText = "Saved to Downloads/SUBCOLAB/$folder/",
                            downloadPercent = -1,
                            downloadSpeedText = null,
                            downloadEtaText = null,
                            bannerEventId = newBannerEventId(),
                            playableVideoSource = playableVideo,
                            isPlayerReady = true,
                            isReadyPromptVisible = false,
                        )
                    }
                    persistSession(wasCompletedOverride = true)
                    updateNotification(
                        "SUBCOLAB — ${targetH}p Video Saved",
                        "${pack.displayName} saved to Downloads/SUBCOLAB/$folder/",
                        ongoing = _state.value.queuedJobs.isNotEmpty(),
                    )
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    handlePipelineFailure(
                        jobToken = jobToken,
                        t = t,
                        fromExternalShare = false,
                        resumableUrl = dlUrl,
                        resumableMaxHeight = targetH,
                        resumableIsAudio = false,
                    )
                } finally {
                    runCatching { TempCacheSweeper.cleanupPartialDownloadSiblings(tempMp4, deleteTargetToo = true) }
                    runCatching { workDir.deleteRecursively() }
                    if (isJobCurrent(jobToken)) {
                        activeJob = null
                        startNextQueuedJobIfAny(jobToken, null)
                    }
                }
            }
        }
    }

    private fun resumableDirCleanup(packId: String) {
        runCatching { resumableDownloadsDir(packId).deleteRecursively() }
    }

    fun renameSavedPack(packId: String, newRawName: String): Boolean {
        val pack = _state.value.savedPacks.firstOrNull { it.effectiveId == packId } ?: return false
        val cleanStem = MediaStoreSaver.sanitizeFileStem(newRawName)
        if (cleanStem.isBlank()) return false
        val newSlug = cleanStem.replace(' ', '_')

        val renamedMp4 = if (!pack.isHiddenInVault && (!pack.mp4UriString.isNullOrBlank() || !pack.mp4DisplayPath.isNullOrBlank())) {
            runCatching {
                MediaStoreSaver.renameSavedEntry(
                    context = appContext,
                    uriString = pack.mp4UriString,
                    displayPath = pack.mp4DisplayPath,
                    newFileName = "$cleanStem.mp4",
                )
            }.getOrNull()
        } else null

        val renamedAudio = if (!pack.audioUriString.isNullOrBlank() || !pack.audioDisplayPath.isNullOrBlank()) {
            val ext = pack.audioExt?.takeIf { it.isNotBlank() }
                ?: pack.audioDisplayPath?.substringAfterLast('.', "")?.takeIf { it.isNotBlank() }
                ?: "opus"
            runCatching {
                MediaStoreSaver.renameSavedEntry(
                    context = appContext,
                    uriString = pack.audioUriString,
                    displayPath = pack.audioDisplayPath,
                    newFileName = "$cleanStem.$ext",
                    newTitle = cleanStem,
                )
            }.getOrNull()
        } else null

        val renamedEnSrt = if (!pack.enSrtUriString.isNullOrBlank()) {
            runCatching { MediaStoreSaver.renameSavedEntry(appContext, pack.enSrtUriString, pack.srtDisplayPath, "$cleanStem.en.srt") }.getOrNull()
        } else null
        val enAssFallbackDisplay = if (pack.enSrtUriString.isNullOrBlank()) pack.srtDisplayPath else null
        val renamedEnAss = if (!pack.enAssUriString.isNullOrBlank() || !enAssFallbackDisplay.isNullOrBlank()) {
            runCatching { MediaStoreSaver.renameSavedEntry(appContext, pack.enAssUriString, enAssFallbackDisplay, "$cleanStem.en.ass") }.getOrNull()
        } else null
        val renamedEnVtt = if (!pack.enVttUriString.isNullOrBlank()) {
            runCatching { MediaStoreSaver.renameSavedEntry(appContext, pack.enVttUriString, null, "$cleanStem.en.vtt") }.getOrNull()
        } else null

        val origCode = pack.detectedLang?.lowercase()?.takeIf { it.isNotBlank() && it != "auto" && it != "en" } ?: "orig"
        val renamedOrigSrt = if (!pack.origSrtUriString.isNullOrBlank()) {
            runCatching { MediaStoreSaver.renameSavedEntry(appContext, pack.origSrtUriString, pack.origSrtDisplayPath, "$cleanStem.$origCode.srt") }.getOrNull()
        } else null
        val origAssFallbackDisplay = if (pack.origSrtUriString.isNullOrBlank()) pack.origSrtDisplayPath else null
        val renamedOrigAss = if (!pack.origAssUriString.isNullOrBlank() || !origAssFallbackDisplay.isNullOrBlank()) {
            runCatching { MediaStoreSaver.renameSavedEntry(appContext, pack.origAssUriString, origAssFallbackDisplay, "$cleanStem.$origCode.ass") }.getOrNull()
        } else null
        val renamedOrigVtt = if (!pack.origVttUriString.isNullOrBlank()) {
            runCatching { MediaStoreSaver.renameSavedEntry(appContext, pack.origVttUriString, null, "$cleanStem.$origCode.vtt") }.getOrNull()
        } else null

        val updatedPack = pack.copy(
            titleSlug = newSlug,
            mp4DisplayPath = renamedMp4?.displayPath ?: pack.mp4DisplayPath,
            mp4UriString = renamedMp4?.uriString ?: pack.mp4UriString,
            audioDisplayPath = renamedAudio?.displayPath ?: pack.audioDisplayPath,
            audioUriString = renamedAudio?.uriString ?: pack.audioUriString,
            srtDisplayPath = renamedEnSrt?.displayPath ?: renamedEnAss?.displayPath ?: pack.srtDisplayPath,
            enSrtUriString = renamedEnSrt?.uriString ?: pack.enSrtUriString,
            enAssUriString = renamedEnAss?.uriString ?: pack.enAssUriString,
            enVttUriString = renamedEnVtt?.uriString ?: pack.enVttUriString,
            origSrtDisplayPath = renamedOrigSrt?.displayPath ?: renamedOrigAss?.displayPath ?: pack.origSrtDisplayPath,
            origSrtUriString = renamedOrigSrt?.uriString ?: pack.origSrtUriString,
            origAssUriString = renamedOrigAss?.uriString ?: pack.origAssUriString,
            origVttUriString = renamedOrigVtt?.uriString ?: pack.origVttUriString,
        )

        synchronized(playerMirrorLock) {
            _state.update { current ->
                current.copy(
                    savedPacks = current.savedPacks.map { item ->
                        if (item.effectiveId == packId) updatedPack else item
                    },
                    titleSlug = if (current.activePackId == packId) newSlug else current.titleSlug,
                )
            }
            if (_playerState.value.activePackId == packId) {
                _playerState.update { it.copy(titleSlug = newSlug) }
            }
        }
        persistSession()
        AppLogger.i(TAG, "Renamed pack $packId -> '$cleanStem'")
        return true
    }

    fun editAudioTrackMetadata(
        track: AudioTrackItem,
        newTitleRaw: String,
        newArtistRaw: String?,
        newAlbumRaw: String?,
        newYearRaw: String?,
        renameFile: Boolean,
    ): AudioTrackItem? {
        val cleanTitle = newTitleRaw.trim().ifBlank { return null }
        val cleanArtist = newArtistRaw?.trim().orEmpty()
        val cleanAlbum = newAlbumRaw?.trim().orEmpty()
        val cleanYear = newYearRaw?.trim().orEmpty()
        val artistOrNull = cleanArtist.takeIf { it.isNotBlank() }
        val albumOrNull = cleanAlbum.takeIf { it.isNotBlank() }
        val yearOrNull = cleanYear.takeIf { it.isNotBlank() }

        val packId = track.packId
        val pack = packId?.let { id -> _state.value.savedPacks.firstOrNull { it.effectiveId == id } }
        val cleanStem = MediaStoreSaver.sanitizeFileStem(cleanTitle)

        var nextUriString = track.uriString
        var nextDisplayPath = pack?.audioDisplayPath

        if (pack != null) {
            val ext = pack.audioExt?.takeIf { it.isNotBlank() }
                ?: pack.audioDisplayPath?.substringAfterLast('.', "")?.takeIf { it.isNotBlank() }
                ?: track.ext.ifBlank { "opus" }
            val targetAudioFileName = if (renameFile && cleanStem.isNotBlank()) "$cleanStem.$ext" else null
            val mediaUpdate = MediaStoreSaver.updateAudioMediaStoreMetadata(
                context = appContext,
                uriString = pack.audioUriString ?: track.uriString,
                displayPath = pack.audioDisplayPath,
                title = cleanTitle,
                artist = cleanArtist,
                album = cleanAlbum,
                year = cleanYear,
                newFileName = targetAudioFileName,
            )
            if (mediaUpdate != null) {
                nextDisplayPath = mediaUpdate.displayPath.takeIf { it.isNotBlank() } ?: pack.audioDisplayPath
                nextUriString = mediaUpdate.uriString?.takeIf { it.isNotBlank() }
                    ?: pack.audioUriString
                    ?: track.uriString
            }

            val nextSlug = if (renameFile && cleanStem.isNotBlank()) cleanStem.replace(' ', '_') else cleanTitle
            val updatedPack = pack.copy(
                titleSlug = nextSlug,
                artist = artistOrNull,
                album = albumOrNull,
                uploadYear = yearOrNull,
                audioDisplayPath = nextDisplayPath,
                audioUriString = if (pack.audioUriString != null) nextUriString else pack.audioUriString,
            )
            synchronized(playerMirrorLock) {
                _state.update { current ->
                    current.copy(
                        savedPacks = current.savedPacks.map { item ->
                            if (item.effectiveId == packId) updatedPack else item
                        },
                        titleSlug = if (current.activePackId == packId) updatedPack.titleSlug else current.titleSlug,
                        activeArtist = if (current.activePackId == packId && current.activeIsAudioOnly) artistOrNull else current.activeArtist,
                    )
                }
                if (_playerState.value.activePackId == packId) {
                    _playerState.update {
                        it.copy(
                            titleSlug = updatedPack.titleSlug,
                            activeArtist = if (it.activeIsAudioOnly) artistOrNull else it.activeArtist,
                        )
                    }
                }
            }
            persistSession()
        } else {
            val ext = track.ext.takeIf { it.isNotBlank() && it != "audio" }
            val targetFileName = if (renameFile && cleanStem.isNotBlank() && ext != null) "$cleanStem.$ext" else null
            val mediaUpdate = MediaStoreSaver.updateAudioMediaStoreMetadata(
                context = appContext,
                uriString = track.uriString,
                displayPath = track.filePath,
                title = cleanTitle,
                artist = cleanArtist,
                album = cleanAlbum,
                year = cleanYear,
                newFileName = targetFileName,
            )
            if (mediaUpdate?.uriString?.isNotBlank() == true) {
                nextUriString = mediaUpdate.uriString
            }
        }

        privateStateStore.setTrackMetadataOverride(
            track = track,
            override = AudioMetadataOverride(
                title = cleanTitle,
                artist = cleanArtist,
                album = cleanAlbum,
                year = cleanYear,
            ),
            updatedUriString = nextUriString,
        )

        val updatedTrack = track.copy(
            title = cleanTitle,
            artist = artistOrNull,
            album = albumOrNull,
            year = yearOrNull,
            uriString = nextUriString,
        )

        if (track.ext.lowercase() in setOf("mp3", "m4a", "mp4", "aac", "flac", "opus", "ogg", "oga")) {
            val coverFile = track.coverArtPath?.let { File(it) }?.takeIf { it.exists() && it.length() > 0L }
            scope.launch {
                runCatching {
                    streamExtractor.updateEmbeddedAudioTags(
                        context = appContext,
                        uriString = nextUriString,
                        filePath = track.filePath,
                        ext = track.ext,
                        title = cleanTitle,
                        artist = artistOrNull,
                        album = albumOrNull,
                        year = yearOrNull,
                        sourceUrl = track.sourceUrl,
                        coverJpegFile = coverFile,
                    )
                }.onFailure { err ->
                    AppLogger.w(TAG, "Background audio re-tag skipped for ${track.title}: ${err.message}")
                }
            }
        }

        AppLogger.i(TAG, "Updated audio metadata for '${track.title}' -> title='$cleanTitle', artist='$cleanArtist', album='$cleanAlbum', year='$cleanYear'")
        return updatedTrack
    }

    fun retranslatePackSubtitles(
        packId: String,
        options: SubtitleRetranslateOptions,
    ) {
        val pack = _state.value.savedPacks.firstOrNull { it.effectiveId == packId } ?: return
        if (pack.isHiddenInVault && !hiddenVaultManager.isVaultUnlocked.value) return

        val lanes = getJobLaneStatus()
        if (!lanes.canStartColabSubtitles(listOf(packId))) {
            AppLogger.w(TAG, "Cannot start subtitle job right now (colabBusy=${lanes.isColabJobActive}, downloadingPack=${lanes.activeLocalDownloadPackId}).")
            return
        }

        cancelIdleColabShutdownTimer()
        // If a local/batch yt-dlp download is currently running on a different item,
        // dispatch this subtitle request on the independent Colab batch lane so we
        // NEVER cancel or overwrite the active download.
        if (lanes.isLocalDownloadActive) {
            AppLogger.i(TAG, "Local download active — running subtitle job for ${pack.displayName} on independent Colab lane.")
            batchQueueManager.startBatch(
                savedPacks = _state.value.savedPacks,
                requestedPackIds = listOf(packId),
                options = options,
            )
            return
        }

        val settings = settingsRepo.settings.value
        val customs = privateStateStore.customModels.value
        AppLogger.i(
            TAG,
            "Starting background subtitle job: pack=${pack.effectiveFolder} lang=${options.sourceLang} asr=${options.effectiveTranscribeModelId(customs, includeWhisperJav = settings.whisperJavUnlocked)} trans=${options.translateModelId} clean=${options.cleanAudio} vocal=${options.vocalBoost} beam=${options.beamSize}",
        )
        startForegroundServiceSafe()

        synchronized(playerMirrorLock) { isPlaybackPinned = false }
        closePinnedPlaybackProxy()
        val jobToken = activeJobToken.incrementAndGet()
        activeJob?.cancel()
        closeLiveStreamProxy()
        activeJob = scope.launch {
            try {
                runPackSubtitleGeneration(jobToken, pack, options)
            } finally {
                scheduleIdleColabShutdownIfConnected()
            }
        }
    }

    fun startBatchSubtitleJob(
        packIds: List<String>,
        options: SubtitleRetranslateOptions,
    ): Boolean {
        val lanes = getJobLaneStatus()
        if (lanes.isColabJobActive) {
            AppLogger.w(TAG, "Cannot start batch subtitle job while another Colab subtitle job is active.")
            return false
        }
        val filteredIds = if (lanes.isLocalDownloadActive && !lanes.activeLocalDownloadPackId.isNullOrBlank()) {
            packIds.filterNot { it == lanes.activeLocalDownloadPackId }
        } else {
            packIds
        }
        if (filteredIds.isEmpty()) {
            AppLogger.w(TAG, "Selected file is currently downloading; wait for download to finish.")
            return false
        }
        cancelIdleColabShutdownTimer()
        return batchQueueManager.startBatch(
            savedPacks = _state.value.savedPacks,
            requestedPackIds = filteredIds,
            options = options,
        )
    }

    fun retryFailedBatchSubtitles(): Boolean {
        if (isColabJobActive()) return false
        cancelIdleColabShutdownTimer()
        return batchQueueManager.retryFailed(_state.value.savedPacks)
    }

    fun skipCurrentBatchSubtitleItem() {
        batchQueueManager.skipCurrent()
    }

    fun cancelBatchSubtitleJob() {
        batchQueueManager.cancelBatch()
    }

    fun dismissBatchSubtitleState() {
        batchQueueManager.dismissBanner()
    }

    suspend fun hideVideoPackToVault(packId: String): Result<VaultHideOutcome> = withContext(Dispatchers.IO) {
        val pack = _state.value.savedPacks.firstOrNull { it.effectiveId == packId }
            ?: return@withContext Result.failure(IllegalArgumentException("Video pack not found."))
        return@withContext runCatching {
            val outcome = hiddenVaultManager.movePackToVault(pack)
            val hiddenPack = pack.copy(
                isHiddenInVault = true,
                vaultId = outcome.vaultId,
                vaultVideoPath = outcome.vaultVideoPath,
                vaultSubtitlePaths = outcome.vaultSubtitlePaths,
                originalPublicUri = outcome.originalPublicUri,
                originalDisplayName = outcome.originalDisplayName,
                originalMimeType = outcome.originalMimeType,
                sourceUrl = if (pack.isLocalVideo) outcome.vaultVideoPath else pack.sourceUrl,
                mp4DisplayPath = null,
                mp4UriString = null,
                internalVideoPath = null,
                srtDisplayPath = null,
                enSrtUriString = null,
                enAssUriString = null,
                enVttUriString = null,
                origSrtDisplayPath = null,
                origSrtUriString = null,
                origAssUriString = null,
                origVttUriString = null,
                internalEnSrtPath = null,
                internalOrigSrtPath = null,
                isCancelled = false,
                isError = false,
            )
            upsertSavedPack(hiddenPack)
            mutateState { cur ->
                val activeWasHidden = cur.activePackId == packId ||
                    (cur.playableVideoSource != null && cur.playableVideoSource == pack.mp4UriString)
                if (activeWasHidden && !hiddenVaultManager.isVaultUnlocked.value) {
                    cur.copy(playableVideoSource = null, isPlayerReady = false, activePackId = null)
                } else cur
            }
            persistSession()
            AppLogger.i(TAG, "Moved video pack ${pack.effectiveFolder} to encrypted Hidden Vault (${outcome.vaultId})")
            outcome
        }
    }

    suspend fun unhideVideoPackFromVault(packId: String): Result<SavedPack> = withContext(Dispatchers.IO) {
        val pack = _state.value.savedPacks.firstOrNull { it.effectiveId == packId }
            ?: return@withContext Result.failure(IllegalArgumentException("Hidden video pack not found."))
        if (!hiddenVaultManager.isVaultUnlocked.value) {
            return@withContext Result.failure(IllegalStateException("Unlock Hidden Video Vault before restoring."))
        }
        return@withContext runCatching {
            val restored = hiddenVaultManager.restorePackFromVault(pack)
            val enRestoredIsAss = restored.restoredEnSrtDisplayPath?.endsWith(".ass", ignoreCase = true) == true
            val origRestoredIsAss = restored.restoredOrigSrtDisplayPath?.endsWith(".ass", ignoreCase = true) == true
            val updatedPack = pack.copy(
                isHiddenInVault = false,
                vaultId = null,
                vaultVideoPath = null,
                vaultSubtitlePaths = emptyMap(),
                sourceUrl = if (pack.isLocalVideo) (restored.restoredVideoUri ?: pack.sourceUrl) else pack.sourceUrl,
                mp4UriString = restored.restoredVideoUri,
                mp4DisplayPath = restored.restoredVideoDisplayPath,
                enSrtUriString = if (enRestoredIsAss) null else restored.restoredEnSrtUri,
                enAssUriString = if (enRestoredIsAss) restored.restoredEnSrtUri else null,
                srtDisplayPath = restored.restoredEnSrtDisplayPath,
                origSrtUriString = if (origRestoredIsAss) null else restored.restoredOrigSrtUri,
                origAssUriString = if (origRestoredIsAss) restored.restoredOrigSrtUri else null,
                origSrtDisplayPath = restored.restoredOrigSrtDisplayPath,
            )
            upsertSavedPack(updatedPack)
            persistSession()
            AppLogger.i(TAG, "Restored video pack ${pack.effectiveFolder} from Hidden Vault")
            updatedPack
        }
    }

    fun isPackMissingVideoPermission(packId: String): Boolean {
        val pack = _state.value.savedPacks.firstOrNull { it.effectiveId == packId } ?: return false
        if (!pack.isLocalVideo || pack.isHiddenInVault) return false
        if (hasVideoStoragePermission(appContext)) return false
        val hasReadable = pack.mp4UriString?.let { isVideoSourcePlayable(it) } == true ||
            isVideoSourcePlayable(pack.sourceUrl)
        return !hasReadable
    }

    fun refreshLocalMediaPacksAfterPermissionGrant() {
        val localPacks = _state.value.savedPacks.filter { it.isLocalVideo && !it.isHiddenInVault }
        localPacks.forEach { pack ->
            if (pack.thumbnailPath.isNullOrBlank()) {
                ensurePackThumbnail(pack.effectiveId)
            }
        }
        mutateState { cur ->
            if (cur.phase == JobPhase.ERROR &&
                (cur.statusMessage.contains("permission", ignoreCase = true) ||
                    cur.statusMessage.contains("missing from storage", ignoreCase = true))
            ) {
                cur.copy(phase = JobPhase.IDLE, statusMessage = "Ready", errorMessage = null, requiresColabAuth = false)
            } else cur
        }
    }

    fun openSavedPackInPlayer(packId: String): Boolean {
        val pack = _state.value.savedPacks.firstOrNull { it.effectiveId == packId } ?: return false
        if (pack.isHiddenInVault && !hiddenVaultManager.isVaultUnlocked.value) {
            AppLogger.w(TAG, "Blocked opening locked hidden vault pack $packId")
            return false
        }
        val vaultVideo = if (pack.isHiddenInVault) {
            pack.vaultVideoPath?.takeIf { File(it).let { f -> f.exists() && f.length() > 0L } }
        } else null
        val videoSrc = vaultVideo
            ?: pack.mp4UriString?.takeIf { isVideoSourcePlayable(it) }
            ?: pack.internalVideoPath?.takeIf { File(it).let { f -> f.exists() && f.length() > 0L } }
            ?: if (pack.isLocalVideo) pack.sourceUrl.takeIf { isVideoSourcePlayable(it) } else null
        val audioSrc = if (pack.isHiddenInVault) null else {
            pack.audioUriString?.takeIf { isVideoSourcePlayable(it) }
                ?: pack.internalAudioPath?.takeIf { File(it).let { f -> f.exists() && f.length() > 0L } }
        }

        val mediaSrc = videoSrc ?: audioSrc
        if (mediaSrc == null) {
            val missingPerm = pack.isLocalVideo && !hasVideoStoragePermission(appContext)
            mutateState {
                it.copy(
                    phase = JobPhase.ERROR,
                    statusMessage = if (missingPerm) "Video permission required" else "Media file missing from storage",
                    errorMessage = when {
                        missingPerm ->
                            "Allow video storage permission so SUBCOLAB can read '${pack.displayName}' in place without copying."
                        pack.isLocalVideo ->
                            "Cannot read '${pack.displayName}' in place. Pick it once via SUBCOLAB's in-app picker without copying."
                        else ->
                            "Tap Video or Audio on this pack to re-download it in the background."
                    },
                    bannerEventId = newBannerEventId(),
                )
            }
            return false
        }

        val isAudioOnly = videoSrc == null && audioSrc != null
        val enFile = (pack.vaultSubtitlePaths["en"]?.takeIf { pack.isHiddenInVault } ?: pack.internalEnSrtPath)
            ?.let { File(it) }?.takeIf { it.exists() && it.length() > 0L }
        val origFile = (pack.vaultSubtitlePaths["orig"]?.takeIf { pack.isHiddenInVault } ?: pack.internalOrigSrtPath)
            ?.let { File(it) }?.takeIf { it.exists() && it.length() > 0L }
        val coverPath = if (isAudioOnly) {
            ThumbnailHelper.thumbPathIfExists(appContext, pack.effectiveId, pack.thumbnailPath)
        } else null

        if (hasActiveJob()) {
            // Keep running background job untouched; pin saved pack playback into _playerState
            if (enFile != null) {
                enFile.copyTo(pinnedEnSrtFile, overwrite = true)
            } else if (pinnedEnSrtFile.exists()) {
                pinnedEnSrtFile.delete()
            }
            if (origFile != null) {
                origFile.copyTo(pinnedOrigSrtFile, overwrite = true)
            } else if (pinnedOrigSrtFile.exists()) {
                pinnedOrigSrtFile.delete()
            }
            closePinnedPlaybackProxy()
            synchronized(playerMirrorLock) {
                isPlaybackPinned = true
                _playerState.value = _state.value.copy(
                    titleSlug = pack.titleSlug,
                    detectedOrigLang = pack.detectedLang,
                    playableVideoSource = mediaSrc,
                    playableAudioSource = null,
                    isLiveStreaming = false,
                    playableChunks = emptyList(),
                    isChunkDownloadComplete = false,
                    totalDurationSec = 0.0,
                    isStitching = false,
                    chunkDownloadStatus = null,
                    liveSrtPath = if (enFile != null) pinnedEnSrtFile.absolutePath else null,
                    liveOrigSrtPath = if (origFile != null) pinnedOrigSrtFile.absolutePath else null,
                    cueCount = pack.cueCount,
                    origCueCount = pack.origCueCount,
                    activePackId = pack.effectiveId,
                    currentUrl = pack.sourceUrl,
                    isPlayerReady = true,
                    isReadyPromptVisible = false,
                    activeCoverArtPath = coverPath,
                    activeArtist = if (isAudioOnly) pack.artist else null,
                    activeIsAudioOnly = isAudioOnly,
                )
                _playerSrtRevision.value = _playerSrtRevision.value + 1L
            }
            return true
        }

        synchronized(playerMirrorLock) { isPlaybackPinned = false }
        closePinnedPlaybackProxy()

        subtitleManager.reset()
        val enCount = if (enFile != null) {
            enFile.copyTo(liveSrtFile, overwrite = true)
            subtitleManager.loadFromSrtFile(liveSrtFile, intoOriginal = false)
        } else {
            if (liveSrtFile.exists()) liveSrtFile.delete()
            0
        }

        val origCount = if (origFile != null) {
            origFile.copyTo(liveOrigSrtFile, overwrite = true)
            subtitleManager.loadFromSrtFile(liveOrigSrtFile, intoOriginal = true)
        } else {
            if (liveOrigSrtFile.exists()) liveOrigSrtFile.delete()
            0
        }

        closeLiveStreamProxy()
        mutateState {
            it.copy(
                titleSlug = pack.titleSlug,
                detectedOrigLang = pack.detectedLang,
                playableVideoSource = mediaSrc,
                playableAudioSource = null,
                isLiveStreaming = false,
                playableChunks = emptyList(),
                isChunkDownloadComplete = false,
                totalDurationSec = 0.0,
                isStitching = false,
                chunkDownloadStatus = null,
                liveSrtPath = if (enCount > 0) liveSrtFile.absolutePath else null,
                liveOrigSrtPath = if (origCount > 0) liveOrigSrtFile.absolutePath else null,
                cueCount = enCount,
                origCueCount = origCount,
                activePackId = pack.effectiveId,
                currentUrl = pack.sourceUrl,
                isPlayerReady = true,
                isReadyPromptVisible = false,
                activeCoverArtPath = coverPath,
                activeArtist = if (isAudioOnly) pack.artist else null,
                activeIsAudioOnly = isAudioOnly,
            )
        }
        bumpLiveSrtRevision()
        persistSession(wasCompletedOverride = _state.value.phase == JobPhase.COMPLETED)
        return true
    }

    fun deletePackPermanently(packId: String) {
        scope.launch {
            deleteSavedPack(packId = packId, alsoDeleteFromDeviceStorage = true)
        }
    }

    suspend fun deleteSavedPack(
        packId: String,
        alsoDeleteFromDeviceStorage: Boolean,
    ): MediaDeleteOutcome = withContext(Dispatchers.IO) {
        val pack = _state.value.savedPacks.firstOrNull { it.effectiveId == packId }
            ?: return@withContext MediaDeleteOutcome(
                removedFromApp = false,
                deletedFromDeviceStorage = false,
                message = "Item not found.",
            )
        AppLogger.i(TAG, "Deleting pack ${pack.effectiveFolder} ($packId) deleteDevice=$alsoDeleteFromDeviceStorage")

        val pendingUris = LinkedHashSet<String>()
        var deletedAnyDeviceFile = false

        if (alsoDeleteFromDeviceStorage) {
            fun attemptDelete(uriStr: String?, displayPath: String?, filePath: String? = null) {
                if (uriStr.isNullOrBlank() && displayPath.isNullOrBlank() && filePath.isNullOrBlank()) return
                val res = MediaStoreSaver.deleteEntryWithResult(
                    context = appContext,
                    uriString = uriStr,
                    displayPath = displayPath,
                    filePath = filePath,
                )
                if (res.deletedImmediately) deletedAnyDeviceFile = true
                res.pendingMediaStoreUri?.toString()?.let { pendingUris.add(it) }
            }

            attemptDelete(pack.mp4UriString, pack.mp4DisplayPath)
            val origUri = pack.originalPublicUri?.takeIf {
                it.isNotBlank() && it != pack.mp4UriString && !pack.isHiddenInVault
            }
            if (origUri != null) {
                attemptDelete(origUri, null)
            }
            attemptDelete(pack.audioUriString, pack.audioDisplayPath)
            attemptDelete(pack.enSrtUriString, pack.srtDisplayPath)
            attemptDelete(pack.enAssUriString, null)
            attemptDelete(pack.enVttUriString, null)
            attemptDelete(pack.origSrtUriString, pack.origSrtDisplayPath)
            attemptDelete(pack.origAssUriString, null)
            attemptDelete(pack.origVttUriString, null)
            MediaStoreSaver.deleteSubfolderIfEmpty(pack.effectiveFolder)
        } else if (pack.hasAudioTrack) {
            // Keep device audio files untouched, but prevent AudioLibraryScanner from re-showing Music/SUBCOLAB copies
            privateStateStore.hideAudioTrack(
                AudioTrackItem(
                    id = "pack:$packId",
                    title = pack.displayName,
                    artist = pack.artist,
                    album = pack.album,
                    year = pack.uploadYear,
                    durationMs = pack.durationMs,
                    uriString = pack.audioUriString.orEmpty(),
                    filePath = pack.internalAudioPath ?: pack.audioDisplayPath,
                    packId = packId,
                ),
            )
        }

        // Always clean app-internal copies, thumbnails, vault data & pack directory
        val oldThumbPath = pack.thumbnailPath
        pack.internalVideoPath?.let { runCatching { File(it).delete() } }
        pack.internalAudioPath?.let { runCatching { File(it).delete() } }
        pack.internalEnSrtPath?.let { runCatching { File(it).delete() } }
        pack.internalOrigSrtPath?.let { runCatching { File(it).delete() } }
        pack.internalLyricsPath?.let { runCatching { File(it).delete() } }
        hiddenVaultManager.deleteVaultStorage(pack.vaultId, pack.vaultVideoPath)
        com.subcolab.android.util.ImageBitmapCache.invalidateWithDisk(oldThumbPath)
        ThumbnailHelper.deleteThumbnail(appContext, packId, oldThumbPath)
        runCatching { packDir(packId).deleteRecursively() }
        resumableDirCleanup(packId)

        // Full atomic purge of ALL metadata, folder references, resume timestamps, recent history,
        // overrides, playback queue, and cold-launch last-playing pointer.
        val packTrackId = "pack:$packId"
        val vpackKey = AppPrivateStateStore.videoPodcastKeyForPack(packId)
        val purgeIds = linkedSetOf(packId, packTrackId, vpackKey)
        val purgeUris = linkedSetOf<String>().apply {
            pack.mp4UriString?.takeIf { it.isNotBlank() }?.let(::add)
            pack.audioUriString?.takeIf { it.isNotBlank() }?.let(::add)
            pack.internalVideoPath?.takeIf { it.isNotBlank() }?.let(::add)
            pack.internalAudioPath?.takeIf { it.isNotBlank() }?.let(::add)
            pack.originalPublicUri?.takeIf { it.isNotBlank() }?.let(::add)
            pack.vaultVideoPath?.takeIf { it.isNotBlank() }?.let(::add)
        }
        val purgeMatchKeys = LinkedHashSet<String>().apply {
            addAll(AppPrivateStateStore.buildVideoPackMatchKeys(packId))
            addAll(
                AppPrivateStateStore.buildTrackMatchKeys(
                    trackId = packTrackId,
                    uriString = pack.audioUriString ?: pack.mp4UriString.orEmpty(),
                    filePath = pack.internalAudioPath ?: pack.internalVideoPath,
                    title = pack.displayName,
                    durationMs = pack.durationMs,
                    packId = packId,
                ),
            )
            purgeUris.forEach { u -> add("uri:$u") }
        }
        privateStateStore.purgeItemState(
            targetIds = purgeIds,
            targetMatchKeys = purgeMatchKeys,
            targetFolderKeys = purgeIds,
            clearHiddenKeys = alsoDeleteFromDeviceStorage,
        )
        runCatching { onPurgePlaybackQueue?.invoke(purgeIds, purgeMatchKeys, purgeUris) }

        mutateState { current ->
            val removedPlayable = current.playableVideoSource != null && (
                current.playableVideoSource == pack.mp4UriString ||
                    current.playableVideoSource == pack.internalVideoPath ||
                    current.playableVideoSource == pack.audioUriString ||
                    current.playableVideoSource == pack.internalAudioPath ||
                    current.playableVideoSource == pack.vaultVideoPath ||
                    current.playableVideoSource == pack.originalPublicUri
                )
            current.copy(
                savedPacks = current.savedPacks.filterNot { it.effectiveId == packId },
                playlists = current.playlists.map { pl ->
                    if (packTrackId in pl.trackIds || vpackKey in pl.trackIds) {
                        pl.copy(trackIds = pl.trackIds.filterNot { it == packTrackId || it == vpackKey })
                    } else pl
                },
                playableVideoSource = if (removedPlayable) null else current.playableVideoSource,
                isPlayerReady = if (removedPlayable) false else current.isPlayerReady,
                activeCoverArtPath = if (removedPlayable) null else current.activeCoverArtPath,
                activeArtist = if (removedPlayable) null else current.activeArtist,
                activeIsAudioOnly = if (removedPlayable) false else current.activeIsAudioOnly,
            )
        }
        persistSession()

        val msg = when {
            alsoDeleteFromDeviceStorage && pendingUris.isNotEmpty() ->
                "Removed from SUBCOLAB; confirm system prompt to delete device file."
            alsoDeleteFromDeviceStorage && deletedAnyDeviceFile ->
                "Deleted \"${pack.displayName}\" from SUBCOLAB & device storage."
            alsoDeleteFromDeviceStorage ->
                "Removed \"${pack.displayName}\" from SUBCOLAB (device file cleanup applied)."
            else ->
                "Removed \"${pack.displayName}\" from SUBCOLAB (device file kept)."
        }
        MediaDeleteOutcome(
            removedFromApp = true,
            deletedFromDeviceStorage = alsoDeleteFromDeviceStorage && deletedAnyDeviceFile,
            pendingSystemDeleteUris = pendingUris.toList(),
            message = msg,
        )
    }

    suspend fun deleteAudioTrack(
        track: AudioTrackItem,
        alsoDeleteFromDeviceStorage: Boolean,
    ): MediaDeleteOutcome = withContext(Dispatchers.IO) {
        val packId = track.packId?.takeIf { it.isNotBlank() }
        if (packId != null) {
            val pack = _state.value.savedPacks.firstOrNull { it.effectiveId == packId }
            if (pack != null && !pack.hasVideo) {
                return@withContext deleteSavedPack(packId, alsoDeleteFromDeviceStorage)
            }
            if (pack != null) {
                val pendingUris = LinkedHashSet<String>()
                var deletedDevice = false
                if (alsoDeleteFromDeviceStorage) {
                    val res = MediaStoreSaver.deleteEntryWithResult(
                        context = appContext,
                        uriString = pack.audioUriString ?: track.uriString,
                        displayPath = pack.audioDisplayPath,
                        filePath = track.filePath,
                    )
                    deletedDevice = res.deletedImmediately
                    res.pendingMediaStoreUri?.toString()?.let { pendingUris.add(it) }
                } else {
                    privateStateStore.hideAudioTrack(track)
                }
                pack.internalAudioPath?.let { runCatching { File(it).delete() } }
                pack.internalLyricsPath?.let { runCatching { File(it).delete() } }
                val packTrackId = "pack:$packId"
                mutateState { current ->
                    current.copy(
                        savedPacks = current.savedPacks.map { item ->
                            if (item.effectiveId == packId) {
                                item.copy(
                                    audioUriString = null,
                                    audioDisplayPath = null,
                                    internalAudioPath = null,
                                    audioExt = null,
                                    audioQualityLabel = null,
                                    audioFormatId = null,
                                    internalLyricsPath = null,
                                )
                            } else item
                        },
                        playlists = current.playlists.map { pl ->
                            if (packTrackId in pl.trackIds || track.id in pl.trackIds) {
                                pl.copy(trackIds = pl.trackIds.filterNot { it == packTrackId || it == track.id })
                            } else pl
                        },
                    )
                }
                persistSession()
                return@withContext MediaDeleteOutcome(
                    removedFromApp = true,
                    deletedFromDeviceStorage = alsoDeleteFromDeviceStorage && deletedDevice,
                    pendingSystemDeleteUris = pendingUris.toList(),
                    message = if (alsoDeleteFromDeviceStorage) {
                        "Deleted audio for \"${track.title}\" (video kept)."
                    } else {
                        "Removed \"${track.title}\" from Audio tab (original files kept)."
                    },
                )
            }
        }

        // Local / MediaStore / SAF-scanned audio or podcast track
        val pendingUris = LinkedHashSet<String>()
        var deletedDevice = false

        // Remove from playlists
        mutateState { current ->
            val changed = current.playlists.any { track.id in it.trackIds }
            if (!changed) current
            else current.copy(
                playlists = current.playlists.map { pl ->
                    if (track.id in pl.trackIds) pl.copy(trackIds = pl.trackIds.filterNot { it == track.id })
                    else pl
                },
            )
        }
        persistSession()

        // Clean app-private lyrics cache & thumbnail cache for this track
        runCatching {
            val cacheKey = LyricsResolver.trackCacheKey(track)
            LyricsResolver.cacheDir(appContext).listFiles()?.forEach { f ->
                if (f.name.startsWith(cacheKey)) runCatching { f.delete() }
            }
        }
        com.subcolab.android.util.ImageBitmapCache.invalidateWithDisk(track.coverArtPath)

        // Clean app-private shared copy if track was copied into sharedMediaDir
        val sharedRoot = privateStateStore.sharedMediaDir.canonicalPath
        val localFile = track.filePath?.let { File(it) }
            ?: runCatching { Uri.parse(track.uriString) }.getOrNull()
                ?.takeIf { it.scheme.equals("file", ignoreCase = true) }
                ?.path
                ?.let { File(it) }
        val isAppPrivateCopy = localFile != null &&
            runCatching { localFile.canonicalPath.startsWith(sharedRoot) }.getOrDefault(false)
        if (isAppPrivateCopy && localFile.exists()) {
            runCatching { localFile.delete() }
        }

        if (alsoDeleteFromDeviceStorage) {
            if (!isAppPrivateCopy) {
                val res = MediaStoreSaver.deleteEntryWithResult(
                    context = appContext,
                    uriString = track.uriString,
                    displayPath = null,
                    filePath = track.filePath,
                )
                deletedDevice = res.deletedImmediately
                res.pendingMediaStoreUri?.toString()?.let { pendingUris.add(it) }
            } else {
                deletedDevice = true
            }
        } else {
            // Keep original device storage file intact, and hide from future rescans
            privateStateStore.hideAudioTrack(track)
        }

        // Full atomic purge of ALL folder memberships, podcast flags, resume timestamps,
        // recent history, metadata overrides, queue items, and cold-launch pointer.
        val trackMatchKeys = AppPrivateStateStore.buildTrackMatchKeys(track)
        val trackIds = linkedSetOf(track.id).apply {
            track.packId?.takeIf { it.isNotBlank() }?.let {
                add(it)
                add("pack:$it")
                add(AppPrivateStateStore.videoPodcastKeyForPack(it))
            }
        }
        val trackUris = linkedSetOf<String>().apply {
            track.uriString.takeIf { it.isNotBlank() }?.let(::add)
            track.filePath?.takeIf { it.isNotBlank() }?.let(::add)
        }
        privateStateStore.purgeItemState(
            targetIds = trackIds,
            targetMatchKeys = trackMatchKeys,
            targetFolderKeys = trackIds + AppPrivateStateStore.canonicalPodcastFolderKey(track),
            clearHiddenKeys = alsoDeleteFromDeviceStorage,
        )
        runCatching { onPurgePlaybackQueue?.invoke(trackIds, trackMatchKeys, trackUris) }

        val msg = when {
            alsoDeleteFromDeviceStorage && pendingUris.isNotEmpty() ->
                "Removed from SUBCOLAB; confirm system prompt to delete device file."
            alsoDeleteFromDeviceStorage && deletedDevice ->
                "Deleted \"${track.title}\" from SUBCOLAB & device storage."
            alsoDeleteFromDeviceStorage ->
                "Removed \"${track.title}\" from SUBCOLAB."
            else ->
                "Removed \"${track.title}\" from SUBCOLAB (device file kept)."
        }
        MediaDeleteOutcome(
            removedFromApp = true,
            deletedFromDeviceStorage = alsoDeleteFromDeviceStorage && deletedDevice,
            pendingSystemDeleteUris = pendingUris.toList(),
            message = msg,
        )
    }

    fun createPlaylist(rawName: String, initialTrackIds: List<String> = emptyList()): AudioPlaylist? {
        val cleanName = rawName.trim().take(60)
        if (cleanName.isBlank()) return null
        val playlist = AudioPlaylist(
            id = "pl_${UUID.randomUUID().toString().take(8)}",
            name = cleanName,
            trackIds = initialTrackIds.distinct(),
        )
        mutateState { it.copy(playlists = listOf(playlist) + it.playlists) }
        persistSession()
        return playlist
    }

    fun renamePlaylist(playlistId: String, newName: String): Boolean {
        val clean = newName.trim().take(60)
        if (clean.isBlank()) return false
        mutateState { cur ->
            cur.copy(
                playlists = cur.playlists.map { pl ->
                    if (pl.id == playlistId) pl.copy(name = clean) else pl
                },
            )
        }
        persistSession()
        return true
    }

    fun deletePlaylist(playlistId: String) {
        mutateState { cur ->
            cur.copy(playlists = cur.playlists.filterNot { it.id == playlistId })
        }
        persistSession()
    }

    fun addTrackToPlaylist(playlistId: String, trackId: String) {
        addTracksToPlaylist(playlistId, listOf(trackId))
    }

    fun addTracksToPlaylist(playlistId: String, trackIds: List<String>) {
        if (trackIds.isEmpty()) return
        mutateState { cur ->
            cur.copy(
                playlists = cur.playlists.map { pl ->
                    if (pl.id == playlistId) {
                        pl.copy(trackIds = QueuePaginationHelpers.mergeUniquePlaylistTracks(pl.trackIds, trackIds))
                    } else pl
                },
            )
        }
        persistSession()
    }

    fun removeTrackFromPlaylist(playlistId: String, trackId: String) {
        mutateState { cur ->
            cur.copy(
                playlists = cur.playlists.map { pl ->
                    if (pl.id == playlistId) pl.copy(trackIds = pl.trackIds.filterNot { it == trackId })
                    else pl
                },
            )
        }
        persistSession()
    }

    private fun ensureTrackInPlaylistGroup(
        playlistName: String,
        playlistSourceUrl: String?,
        trackId: String,
    ) {
        val cleanName = playlistName.trim().take(60)
        if (cleanName.isBlank()) return
        mutateState { cur ->
            val existingIdx = cur.playlists.indexOfFirst { pl ->
                (!playlistSourceUrl.isNullOrBlank() && pl.sourcePlaylistUrl == playlistSourceUrl) ||
                    pl.name.equals(cleanName, ignoreCase = true)
            }
            val nextPlaylists = if (existingIdx >= 0) {
                cur.playlists.mapIndexed { idx, pl ->
                    if (idx == existingIdx && trackId !in pl.trackIds) {
                        pl.copy(trackIds = pl.trackIds + trackId)
                    } else pl
                }
            } else {
                listOf(
                    AudioPlaylist(
                        id = "pl_${UUID.randomUUID().toString().take(8)}",
                        name = cleanName,
                        trackIds = listOf(trackId),
                        sourcePlaylistUrl = playlistSourceUrl,
                    ),
                ) + cur.playlists
            }
            cur.copy(playlists = nextPlaylists)
        }
    }

    /**
     * Triggered from Audio tab's 3-dot overflow menu -> "Download Video".
     * Returns null when download starts cleanly, or a user-facing error message if impossible.
     */
    fun downloadVideoForAudioTrack(packId: String?, maxHeight: Int = 720): String? {
        if (packId.isNullOrBlank()) {
            return "Local device audio files have no remote video link."
        }
        val pack = _state.value.savedPacks.firstOrNull { it.effectiveId == packId }
            ?: return "Audio pack entry not found."
        if (pack.isLocalVideo || !UrlUnwrapper.isValidVideoUrl(pack.sourceUrl)) {
            return "This audio file has no remote video link."
        }
        if (pack.availableVideoHeights.isEmpty()) {
            AppLogger.i(TAG, "No cached video heights for ${pack.displayName}; probing source in background.")
        }
        redownloadPackVideo(packId, maxHeight)
        return null
    }

    suspend fun retryPlayerStream(): Pair<String, String?>? {
        val cur = if (isPlaybackPinned) _playerState.value else _state.value
        val existingSrc = cur.playableVideoSource
        if (!existingSrc.isNullOrBlank() && !existingSrc.startsWith("http")) {
            return existingSrc to cur.playableAudioSource
        }
        val targetUrl = cur.currentUrl
        if (targetUrl.isBlank()) return null

        val cached = lastResolvedStreamPair?.takeIf { it.first == targetUrl }?.second
        val resolved = if (cached != null && streamExtractor.isResolvedStreamReachable(cached)) {
            cached
        } else {
            streamExtractor.resolveStreamInfo(
                url = targetUrl,
                cookiesFile = settingsRepo.cookiesFile,
                maxHeight = 720,
                processId = "resolve_stream",
            )?.also { lastResolvedStreamPair = targetUrl to it }
        } ?: return null

        val freshProxy = streamExtractor.createLoopbackProxy(resolved.httpHeaders)
        val newVideoUrl = freshProxy.proxiedUrl(resolved.videoUrl)
        val newAudioUrl = resolved.audioUrl?.takeIf { it.isNotBlank() }?.let { freshProxy.proxiedUrl(it) }
        if (isPlaybackPinned) {
            synchronized(liveProxyLock) {
                val prev = pinnedPlaybackProxy
                pinnedPlaybackProxy = freshProxy
                if (prev != null && prev !== freshProxy) runCatching { prev.close() }
            }
            _playerState.update {
                it.copy(
                    playableVideoSource = newVideoUrl,
                    playableAudioSource = newAudioUrl,
                    isLiveStreaming = true,
                    isPlayerReady = true,
                )
            }
        } else {
            replaceLiveStreamProxy(freshProxy)
            mutateState {
                it.copy(
                    playableVideoSource = newVideoUrl,
                    playableAudioSource = newAudioUrl,
                    isLiveStreaming = true,
                    isPlayerReady = true,
                )
            }
        }
        AppLogger.i(TAG, "Recreated live playback proxy (port=${freshProxy.port}) for retry")
        return newVideoUrl to newAudioUrl
    }

    private fun cancelAllPlaylistExpansions() {
        val jobs = synchronized(playlistExpandJobs) {
            val copy = playlistExpandJobs.toList()
            playlistExpandJobs.clear()
            copy
        }
        jobs.forEach { it.cancel() }
        streamExtractor.cancelProcess("inspect_playlist")
    }

    fun cancelCurrentJob() {
        if (batchQueueManager.isBatchRunning() && activeJob?.isActive != true) {
            batchQueueManager.cancelBatch()
            return
        }
        preserveActiveJobPackAsCancelled()
        val prevModeUsesColab = _state.value.mode.usesColab || _state.value.isGpuWarm
        val cancelledToken = activeJobToken.incrementAndGet()
        cancelAllPlaylistExpansions()
        streamExtractor.cancelAllActiveProcesses()
        activeJob?.cancel()
        activeJob = null
        closeLiveStreamProxy()

        val hasNextQueued = _state.value.queuedJobs.isNotEmpty()
        mutateState {
            val resumeSec = maxOf(it.resumeFromSec, it.completedChunks.maxOfOrNull { c -> c.endSec } ?: 0.0)
            val cleanedVideo = it.playableVideoSource?.takeUnless { src -> src.startsWith("http") }
            val warmSuffix = if (it.mode.usesColab) " (T4 GPU kept warm)" else ""
            it.copy(
                phase = JobPhase.CANCELLED,
                statusMessage = if (resumeSec >= 10.0) {
                    "Job cancelled at ${(resumeSec / 60).toInt()}m${(resumeSec.toInt() % 60)}s$warmSuffix"
                } else if (it.mode.usesColab) {
                    "Job cancelled (T4 GPU kept warm)"
                } else {
                    "Download cancelled"
                },
                detailMessage = "Paste a new link or pick a saved item.",
                translationProgressText = null,
                activePackId = null,
                activeJobQueueId = null,
                isActiveJobQueued = false,
                playableVideoSource = cleanedVideo,
                playableAudioSource = null,
                isLiveStreaming = false,
                playableChunks = emptyList(),
                isStitching = false,
                isChunkDownloadComplete = false,
                chunkDownloadStatus = null,
                isPlayerReady = false,
                isReadyPromptVisible = false,
                resumeFromSec = resumeSec,
                downloadPercent = -1,
                downloadSpeedText = null,
                downloadEtaText = null,
                playlistItemIndex = if (hasNextQueued) it.playlistItemIndex else 0,
                playlistItemTotal = if (hasNextQueued) it.playlistItemTotal else 0,
                bannerEventId = newBannerEventId(),
            )
        }
        persistSession(wasCompletedOverride = false)
        if (!hasNextQueued && prevModeUsesColab) {
            notificationCallback?.invoke(
                "SUBCOLAB — T4 Warm",
                "Job stopped. Colab T4 GPU is ready for your next video.",
                false,
            )
        } else if (!hasNextQueued) {
            notificationCallback?.invoke(
                "SUBCOLAB — Cancelled",
                "Phone network download cancelled.",
                false,
            )
        }

        val s = settingsRepo.settings.value
        scope.launch {
            if (prevModeUsesColab) {
                colabClient.sendAbortSignal(
                    useCustomTunnel = s.useCustomTunnel,
                    customTunnelUrl = s.customTunnelUrl,
                    customTunnelToken = s.customTunnelToken,
                )
            }
            if (hasNextQueued) {
                startNextQueuedJobIfAny(cancelledToken, null)
            }
        }
    }

    /**
     * Skips only the currently running download item: terminates its active `yt-dlp` subprocess,
     * cleans temporary `.part`/`.aria2` files for that item, marks it skipped, and immediately
     * advances to the next queued item.
     */
    fun skipCurrentDownload() {
        if (batchQueueManager.isBatchRunning() && activeJob?.isActive != true) {
            batchQueueManager.skipCurrent()
            return
        }
        val activePackIdSnapshot = _state.value.activePackId
        val activeSlugSnapshot = _state.value.titleSlug
        preserveActiveJobPackAsCancelled(
            overrideErrorSummary = "Skipped by user",
        )
        val skippedToken = activeJobToken.incrementAndGet()
        streamExtractor.cancelProcess("save_mp4")
        streamExtractor.cancelProcess("save_audio")
        streamExtractor.cancelProcess("inspect_formats")
        streamExtractor.cancelProcess("resolve_stream")
        streamExtractor.cancelProcess("relay_audio")
        activeJob?.cancel()
        activeJob = null
        closeLiveStreamProxy()

        // Clean partial temp files strictly for this skipped download on IO thread.
        scope.launch(Dispatchers.IO) {
            val prefixes = listOfNotNull(
                activePackIdSnapshot?.takeIf { it.isNotBlank() },
                activeSlugSnapshot?.takeIf { it.length >= 6 },
            )
            runCatching {
                TempCacheSweeper.cleanupDownloadWorkDirPartials(
                    dir = appContext.cacheDir,
                    prefixes = prefixes,
                )
            }
        }

        val hasNextQueued = _state.value.queuedJobs.isNotEmpty()
        mutateState { st ->
            st.copy(
                phase = JobPhase.CANCELLED,
                statusMessage = if (hasNextQueued) "Item skipped — starting next queued job..." else "Download skipped",
                detailMessage = "Partial files cleaned. You can retry it anytime from the Errors tab.",
                translationProgressText = null,
                activePackId = null,
                activeJobQueueId = null,
                isActiveJobQueued = false,
                playableVideoSource = st.playableVideoSource?.takeUnless { src -> src.startsWith("http") },
                playableAudioSource = null,
                isLiveStreaming = false,
                playableChunks = emptyList(),
                isStitching = false,
                isChunkDownloadComplete = false,
                chunkDownloadStatus = null,
                isPlayerReady = false,
                isReadyPromptVisible = false,
                downloadPercent = -1,
                downloadSpeedText = null,
                downloadEtaText = null,
                bannerEventId = newBannerEventId(),
            )
        }
        persistSession(wasCompletedOverride = false)
        if (hasNextQueued) {
            scope.launch {
                startNextQueuedJobIfAny(skippedToken, null)
            }
        }
    }

    fun cancelAllJobs() {
        batchQueueManager.cancelBatch()
        preserveActiveJobPackAsCancelled()
        val prevModeUsesColab = _state.value.mode.usesColab || _state.value.isGpuWarm
        activeJobToken.incrementAndGet()
        cancelAllPlaylistExpansions()
        streamExtractor.cancelAllActiveProcesses()
        activeJob?.cancel()
        activeJob = null
        closeLiveStreamProxy()
        closeAllOfferProxies()
        dismissedOfferQueueIds.clear()

        synchronized(queueLock) {
            mutateState { st ->
                val cleanedVideo = st.playableVideoSource?.takeUnless { src -> src.startsWith("http") }
                st.copy(
                    phase = JobPhase.CANCELLED,
                    statusMessage = "All jobs cancelled",
                    detailMessage = "Queue cleared cleanly.",
                    translationProgressText = null,
                    activePackId = null,
                    activeJobQueueId = null,
                    isActiveJobQueued = false,
                    queuedJobs = emptyList(),
                    readyQueuedOffers = emptyList(),
                    playableVideoSource = cleanedVideo,
                    playableAudioSource = null,
                    isLiveStreaming = false,
                    playableChunks = emptyList(),
                    isStitching = false,
                    isChunkDownloadComplete = false,
                    chunkDownloadStatus = null,
                    isPlayerReady = false,
                    isReadyPromptVisible = false,
                    downloadPercent = -1,
                    downloadSpeedText = null,
                    downloadEtaText = null,
                    playlistItemIndex = 0,
                    playlistItemTotal = 0,
                    bannerEventId = newBannerEventId(),
                )
            }
        }
        persistSession(wasCompletedOverride = false)
        SubcolabForegroundService.cancelAllQueuedNotifications(appContext)
        SubcolabForegroundService.cancelReadyNotification(appContext)
        notificationCallback?.invoke(
            "SUBCOLAB — All Jobs Cancelled",
            "Active download and queue cleared.",
            false,
        )

        if (prevModeUsesColab) {
            val s = settingsRepo.settings.value
            scope.launch {
                colabClient.sendAbortSignal(
                    useCustomTunnel = s.useCustomTunnel,
                    customTunnelUrl = s.customTunnelUrl,
                    customTunnelToken = s.customTunnelToken,
                )
            }
        }
    }

    fun clearCancelledAndErrorPacks() {
        val toRemove = _state.value.savedPacks.filter { it.isCancelled || it.isError }
        if (toRemove.isEmpty()) return
        val removeIds = toRemove.mapTo(HashSet()) { it.effectiveId }
        mutateState { current ->
            current.copy(
                savedPacks = current.savedPacks.filterNot { it.effectiveId in removeIds },
            )
        }
        persistSession()
        scope.launch {
            toRemove.forEach { pack ->
                resumableDirCleanup(pack.effectiveId)
                if (!pack.hasVideo && !pack.hasAudioTrack && !pack.hasSubtitles) {
                    ThumbnailHelper.deleteThumbnail(appContext, pack.effectiveId, pack.thumbnailPath)
                    runCatching { packDir(pack.effectiveId).deleteRecursively() }
                }
            }
        }
        AppLogger.i(TAG, "Cleared ${toRemove.size} canceled/error items.")
    }

    fun stopT4Gpu() {
        cancelIdleColabShutdownTimer()
        activeJobToken.incrementAndGet()
        cancelAllPlaylistExpansions()
        streamExtractor.cancelAllActiveProcesses()
        activeJob?.cancel()
        activeJob = null
        closeLiveStreamProxy()
        closePinnedPlaybackProxy()
        closeAllOfferProxies()
        dismissedOfferQueueIds.clear()
        synchronized(playerMirrorLock) { isPlaybackPinned = false }

        mutateState {
            it.copy(
                phase = JobPhase.IDLE,
                statusMessage = "Colab T4 GPU stopped",
                detailMessage = "",
                translationProgressText = null,
                activePackId = null,
                activeJobQueueId = null,
                isActiveJobQueued = false,
                queuedJobs = emptyList(),
                readyQueuedOffers = emptyList(),
                playableVideoSource = null,
                playableAudioSource = null,
                liveSrtPath = null,
                liveOrigSrtPath = null,
                cueCount = 0,
                origCueCount = 0,
                isLiveStreaming = false,
                playableChunks = emptyList(),
                isChunkDownloadComplete = false,
                isStitching = false,
                chunkDownloadStatus = null,
                isGpuWarm = false,
                gpuRuntimeLabel = null,
                isPlayerReady = false,
                isReadyPromptVisible = false,
                resumeFromSec = 0.0,
                downloadPercent = -1,
                downloadSpeedText = null,
                downloadEtaText = null,
                playlistItemIndex = 0,
                playlistItemTotal = 0,
                bannerEventId = null,
            )
        }
        persistSession(wasCompletedOverride = false)
        SubcolabForegroundService.cancelReadyNotification(appContext)
        SubcolabForegroundService.cancelAllQueuedNotifications(appContext)
        appContext.stopService(Intent(appContext, SubcolabForegroundService::class.java))

        val s = settingsRepo.settings.value
        scope.launch {
            colabClient.sendAbortSignal(
                useCustomTunnel = s.useCustomTunnel,
                customTunnelUrl = s.customTunnelUrl,
                customTunnelToken = s.customTunnelToken,
            )
            colabClient.unassignActiveRuntime()
        }
    }

    fun dismissReadyPrompt() {
        mutateState { it.copy(isReadyPromptVisible = false) }
    }

    fun focusActiveJobInPlayer() {
        dismissReadyPrompt()
        synchronized(playerMirrorLock) {
            isPlaybackPinned = false
            _playerState.value = _state.value
            _playerSrtRevision.value = _liveSrtRevision.value + 1L
        }
        closePinnedPlaybackProxy()
    }

    private fun startForegroundServiceSafe() {
        SubcolabForegroundService.cancelReadyNotification(appContext)
        runCatching {
            val serviceIntent = Intent(appContext, SubcolabForegroundService::class.java).apply {
                action = SubcolabForegroundService.ACTION_START_JOB
            }
            appContext.startForegroundService(serviceIntent)
        }.onFailure { err ->
            AppLogger.e(TAG, "Failed to start SubcolabForegroundService", err)
        }
    }

    private fun startSyncForegroundServiceSafe(title: String, body: String) {
        SubcolabForegroundService.startSyncService(appContext, title, body)
    }

    private fun updateSyncForegroundServiceSafe(title: String, body: String) {
        SubcolabForegroundService.updateSyncNotification(appContext, title, body)
    }

    private fun stopSyncForegroundServiceSafe() {
        SubcolabForegroundService.stopSyncService(appContext)
    }

    private fun isJobCurrent(jobToken: Long): Boolean = activeJobToken.get() == jobToken

    private fun assertJobCurrent(jobToken: Long) {
        if (!isJobCurrent(jobToken)) {
            throw CancellationException("Job #$jobToken superseded")
        }
    }

    fun collectVideoUploadDates(): Map<String, String> {
        return _state.value.savedPacks.mapNotNull { pack ->
            val date = pack.uploadDate?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            pack.effectiveId to date
        }.toMap(LinkedHashMap())
    }

    fun collectBackupPlaylists(): List<BackupPlaylistEntry> {
        return _state.value.playlists.map { pl ->
            BackupPlaylistEntry(
                id = pl.id,
                name = pl.name,
                trackIds = pl.trackIds.distinct(),
                sourcePlaylistUrl = pl.sourcePlaylistUrl,
                createdAtMs = pl.createdAtMs,
            )
        }
    }

    fun restoreBackupPlaylists(
        entries: List<BackupPlaylistEntry>,
        replaceExisting: Boolean,
        keyRemap: Map<String, String> = emptyMap(),
    ): Int {
        if (entries.isEmpty() && !replaceExisting) return 0
        var count = 0
        mutateState { current ->
            val next = LibraryLayoutBackupCodec.mergePlaylists(
                existing = current.playlists,
                incoming = entries,
                replaceExisting = replaceExisting,
                keyRemap = keyRemap,
            )
            count = next.size
            current.copy(playlists = next)
        }
        persistSession()
        return count
    }

    fun collectPortableItemHints(audioTracks: List<AudioTrackItem>): Map<String, PortableItemHint> {
        val hints = LinkedHashMap<String, PortableItemHint>()
        fun probeLocalSize(vararg paths: String?): Long {
            for (raw in paths) {
                val clean = raw?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                if (clean.startsWith("content://", ignoreCase = true) || clean.startsWith("http", ignoreCase = true)) continue
                val normalized = clean.removePrefix("file://")
                val size = runCatching { File(normalized).takeIf { it.isFile }?.length() ?: 0L }.getOrDefault(0L)
                if (size > 0L) return size
            }
            return 0L
        }

        for (pack in _state.value.savedPacks) {
            val id = pack.effectiveId
            if (id.isBlank()) continue
            val canonical = pack.mp4DisplayPath?.takeIf { it.isNotBlank() }
                ?: pack.internalVideoPath?.takeIf { it.isNotBlank() }
                ?: pack.audioDisplayPath?.takeIf { it.isNotBlank() }
                ?: pack.internalAudioPath?.takeIf { it.isNotBlank() }
                ?: pack.mp4UriString?.takeIf { it.isNotBlank() }
                ?: pack.originalPublicUri?.takeIf { it.isNotBlank() }
                ?: pack.audioUriString?.takeIf { it.isNotBlank() }
                ?: pack.sourceUrl.takeIf { it.isNotBlank() }
            val name = pack.originalDisplayName?.takeIf { it.isNotBlank() }
                ?: canonical?.substringAfterLast('/')?.takeIf { it.isNotBlank() && !it.startsWith("content:") }
                ?: pack.displayName
            val size = probeLocalSize(
                pack.internalVideoPath,
                pack.vaultVideoPath,
                pack.mp4DisplayPath,
                pack.internalAudioPath,
                pack.audioDisplayPath,
            )
            hints[id] = PortableItemHint(
                itemKey = id,
                canonicalPath = canonical,
                displayName = name,
                fileSizeBytes = size,
                durationMs = pack.durationMs,
                isVideo = pack.hasVideo,
            )
        }

        for (track in audioTracks) {
            if (track.id.isBlank() || track.id in hints) continue
            val canonical = track.filePath?.takeIf { it.isNotBlank() }
                ?: track.uriString.takeIf { it.isNotBlank() }
            val name = track.filePath?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
                ?: track.title.takeIf { it.isNotBlank() }
            val size = probeLocalSize(track.filePath, track.uriString)
            hints[track.id] = PortableItemHint(
                itemKey = track.id,
                canonicalPath = canonical,
                displayName = name,
                fileSizeBytes = size,
                durationMs = track.durationMs,
                isVideo = track.isVideo,
            )
        }
        return hints
    }

    fun applyRestoredVideoUploadDates(
        dates: Map<String, String>,
        replaceExisting: Boolean,
        keyRemap: Map<String, String> = emptyMap(),
    ): Int {
        if (dates.isEmpty()) return 0
        val mappedDates = if (keyRemap.isEmpty()) {
            dates
        } else {
            dates.mapKeys { (k, _) -> LibraryLayoutBackupCodec.resolveRemappedKey(k, keyRemap) }
        }
        var updatedCount = 0
        mutateState { current ->
            val nextPacks = current.savedPacks.map { pack ->
                val incoming = mappedDates[pack.effectiveId]?.trim()?.takeIf { it.isNotEmpty() }
                if (incoming != null && (replaceExisting || pack.uploadDate.isNullOrBlank())) {
                    if (pack.uploadDate != incoming) {
                        updatedCount++
                        pack.copy(uploadDate = incoming)
                    } else {
                        pack
                    }
                } else {
                    pack
                }
            }
            if (updatedCount > 0) current.copy(savedPacks = nextPacks) else current
        }
        if (updatedCount > 0) {
            persistSession()
        }
        return updatedCount
    }

    private fun upsertSavedPack(updatedPack: SavedPack) {
        mutateState { current ->
            val filtered = current.savedPacks.filterNot {
                it.effectiveId == updatedPack.effectiveId ||
                    (!updatedPack.isLocalVideo && it.sourceUrl == updatedPack.sourceUrl && it.effectiveFolder == updatedPack.effectiveFolder)
            }
            current.copy(savedPacks = listOf(updatedPack) + filtered)
        }
    }

    private fun updatePackThumbnailInPlace(packId: String, thumbPath: String) {
        if (thumbPath.isBlank()) return
        var updated = false
        mutateState { current ->
            current.copy(
                savedPacks = current.savedPacks.map { pack ->
                    if (pack.effectiveId == packId && pack.thumbnailPath != thumbPath) {
                        updated = true
                        pack.copy(thumbnailPath = thumbPath)
                    } else {
                        pack
                    }
                },
            )
        }
        if (updated) {
            persistSession()
        }
    }

    fun ensurePackThumbnail(packId: String) {
        val pack = _state.value.savedPacks.firstOrNull { it.effectiveId == packId } ?: return
        val existingThumb = ThumbnailHelper.thumbPathIfExists(appContext, packId, pack.thumbnailPath)
        if (existingThumb != null) {
            if (pack.thumbnailPath != existingThumb) {
                updatePackThumbnailInPlace(packId, existingThumb)
            }
            return
        }
        scope.launch {
            val resolved = ThumbnailHelper.resolveOrCreateThumbnail(
                context = appContext,
                packId = packId,
                storedPath = pack.thumbnailPath,
                thumbnailUrl = pack.thumbnailUrl,
                sourceUrl = pack.sourceUrl,
                isLocalVideo = pack.isLocalVideo,
                mp4UriString = pack.mp4UriString,
                internalVideoPath = pack.internalVideoPath,
            )
            if (!resolved.isNullOrBlank()) {
                updatePackThumbnailInPlace(packId, resolved)
            }
        }
    }

    private suspend fun cachePackThumbnailAsync(
        packId: String,
        thumbnailUrl: String?,
        sourceUrl: String,
        mp4UriString: String?,
        internalVideoPath: String?,
        isLocalVideo: Boolean = false,
    ) {
        val resolved = ThumbnailHelper.resolveOrCreateThumbnail(
            context = appContext,
            packId = packId,
            thumbnailUrl = thumbnailUrl,
            sourceUrl = sourceUrl,
            isLocalVideo = isLocalVideo,
            mp4UriString = mp4UriString,
            internalVideoPath = internalVideoPath,
        )
        if (!resolved.isNullOrBlank()) {
            updatePackThumbnailInPlace(packId, resolved)
        }
    }

    private fun preserveActiveJobPackAsCancelled(
        overridePackId: String? = null,
        overrideTitle: String? = null,
        overrideErrorSummary: String? = null,
    ) {
        val cur = _state.value
        val isLocal = cur.mode == WorkflowMode.LOCAL_VIDEO_SUBTITLES
        val url = cur.currentUrl
        if (url.isBlank()) return
        if (!isLocal && !UrlUnwrapper.isValidVideoUrl(url)) return

        val existing = cur.savedPacks.firstOrNull { pack ->
            (!overridePackId.isNullOrBlank() && pack.effectiveId == overridePackId) ||
                (!cur.activePackId.isNullOrBlank() && pack.effectiveId == cur.activePackId) ||
                (pack.isLocalVideo == isLocal && pack.sourceUrl == url)
        }
        if (existing != null && (existing.hasVideo || existing.hasAudioTrack || existing.hasSubtitles)) {
            return
        }
        val packId = existing?.effectiveId
            ?: cur.activePackId?.takeIf { it.isNotBlank() }
            ?: overridePackId?.takeIf { it.isNotBlank() }
            ?: UUID.randomUUID().toString().take(12)
        val slug = overrideTitle?.takeIf { it.isNotBlank() }
            ?: cur.titleSlug.takeIf { it.isNotBlank() }
            ?: existing?.titleSlug
            ?: "SUBCOLAB_Video_${packId.take(4)}"
        val folder = existing?.effectiveFolder ?: MediaStoreSaver.buildShortFolderName(slug)
        val cachedStreamThumb = lastResolvedStreamPair?.takeIf { it.first == url }?.second?.thumbnailUrl
        val resolvedThumb = ThumbnailHelper.thumbPathIfExists(appContext, packId, existing?.thumbnailPath)

        val cancelledPack = (existing ?: SavedPack(
            id = packId,
            titleSlug = slug,
            folderName = folder,
            sourceUrl = url,
            sourceLang = cur.sourceLang.ifBlank { "auto" },
            isLocalVideo = isLocal,
            createdAtMs = System.currentTimeMillis(),
        )).copy(
            titleSlug = slug,
            folderName = folder,
            thumbnailUrl = existing?.thumbnailUrl ?: cachedStreamThumb,
            thumbnailPath = resolvedThumb ?: existing?.thumbnailPath,
            isCancelled = true,
            isError = false,
            errorSummary = overrideErrorSummary,
        )
        upsertSavedPack(cancelledPack)
        ensurePackThumbnail(packId)
    }

    private fun recordErrorPack(
        url: String,
        mode: WorkflowMode,
        errorSummary: String,
        overridePackId: String? = null,
        overrideTitle: String? = null,
        failedDownloadUrl: String? = null,
        failedOutputPath: String? = null,
        failedFormatId: String? = null,
        failedMaxHeight: Int = 720,
        failedIsAudio: Boolean = false,
        failedProgressPercent: Int = -1,
    ) {
        val isLocal = mode == WorkflowMode.LOCAL_VIDEO_SUBTITLES
        if (!isLocal && !UrlUnwrapper.isValidVideoUrl(url)) return
        val cur = _state.value
        val existing = cur.savedPacks.firstOrNull { pack ->
            (!overridePackId.isNullOrBlank() && pack.effectiveId == overridePackId) ||
                (pack.isLocalVideo == isLocal && pack.sourceUrl == url)
        }
        // Never hide an already-completed download if a retry/subtitles step errored later
        if (existing != null && (existing.hasVideo || existing.hasAudioTrack || existing.hasSubtitles)) {
            return
        }
        val packId = existing?.effectiveId
            ?: overridePackId?.takeIf { it.isNotBlank() }
            ?: UUID.randomUUID().toString().take(12)
        val slug = overrideTitle?.takeIf { it.isNotBlank() }
            ?: existing?.titleSlug
            ?: "SUBCOLAB_Error_${packId.take(4)}"
        val folder = existing?.effectiveFolder ?: MediaStoreSaver.buildShortFolderName(slug)
        val errPack = (existing ?: SavedPack(
            id = packId,
            titleSlug = slug,
            folderName = folder,
            sourceUrl = url,
            sourceLang = cur.sourceLang.ifBlank { "auto" },
            isLocalVideo = isLocal,
            createdAtMs = System.currentTimeMillis(),
        )).copy(
            titleSlug = slug,
            folderName = folder,
            isCancelled = false,
            isError = true,
            errorSummary = errorSummary.take(240),
            failedDownloadUrl = failedDownloadUrl ?: existing?.failedDownloadUrl,
            failedOutputPath = failedOutputPath ?: existing?.failedOutputPath,
            failedFormatId = failedFormatId ?: existing?.failedFormatId,
            failedMaxHeight = if (failedDownloadUrl != null) failedMaxHeight else (existing?.failedMaxHeight ?: 720),
            failedIsAudio = if (failedDownloadUrl != null) failedIsAudio else (existing?.failedIsAudio ?: false),
            failedProgressPercent = if (failedProgressPercent >= 0) failedProgressPercent else (existing?.failedProgressPercent ?: -1),
            createdAtMs = System.currentTimeMillis(),
        )
        upsertSavedPack(errPack)
    }

    private fun preserveQueuedItemAsCancelledPack(item: QueuedJobItem) {
        val url = item.normalizedUrl
        if (!UrlUnwrapper.isValidVideoUrl(url)) return
        val existing = _state.value.savedPacks.firstOrNull { !it.isLocalVideo && it.sourceUrl == url }
        val packId = existing?.effectiveId ?: "q_${item.queueId}"
        val slug = item.titleSlug.ifBlank { existing?.titleSlug ?: "SUBCOLAB_Video" }
        val folder = existing?.effectiveFolder ?: MediaStoreSaver.buildShortFolderName(slug)
        val cancelledPack = (existing ?: SavedPack(
            id = packId,
            titleSlug = slug,
            folderName = folder,
            sourceUrl = url,
            sourceLang = item.sourceLang.ifBlank { "auto" },
            createdAtMs = System.currentTimeMillis(),
        )).copy(
            titleSlug = slug,
            folderName = folder,
            isCancelled = true,
        )
        upsertSavedPack(cancelledPack)
        ensurePackThumbnail(packId)
    }

    private fun saveSubtitlesToDownloads(
        packId: String,
        folder: String,
        titleSlug: String,
        oldPack: SavedPack?,
    ): SavedSubtitleBundle {
        return saveSubtitlesForPack(
            mgr = subtitleManager,
            packId = packId,
            folder = folder,
            titleSlug = titleSlug,
            oldPack = oldPack,
            isBatch = false,
        )
    }

    private fun saveSubtitlesForPack(
        mgr: SubtitleManager,
        packId: String,
        folder: String,
        titleSlug: String,
        oldPack: SavedPack?,
        isBatch: Boolean,
    ): SavedSubtitleBundle {
        val origCount = mgr.origCueCount()
        val rawOrigLang = mgr.detectedOrigLang
            ?.lowercase()
            ?.takeIf { it.isNotBlank() && it != "auto" && it != "en" }
            ?: if (origCount > 0) "orig" else null

        if (oldPack != null && oldPack.isHiddenInVault) {
            // Strict Vault confinement: NEVER write vaulted subtitles to MediaStore or public Downloads!
            val vaultId = oldPack.vaultId?.takeIf { it.isNotBlank() } ?: packId
            val vDir = hiddenVaultManager.vaultItemDir(vaultId)
            val vaultEnFile = File(vDir, "sub_en.srt")
            mgr.writeLiveSrt(vaultEnFile)

            val updatedVaultMap = oldPack.vaultSubtitlePaths.toMutableMap()
            if (vaultEnFile.exists() && vaultEnFile.length() > 0L) {
                updatedVaultMap["en"] = vaultEnFile.absolutePath
            }
            val vaultOrigFile = File(vDir, "sub_orig.srt")
            if (origCount > 0) {
                mgr.writeOrigSrt(vaultOrigFile)
                if (vaultOrigFile.exists() && vaultOrigFile.length() > 0L) {
                    updatedVaultMap["orig"] = vaultOrigFile.absolutePath
                }
            } else {
                if (vaultOrigFile.exists()) vaultOrigFile.delete()
                updatedVaultMap.remove("orig")
            }

            if (!isBatch && hiddenVaultManager.isVaultUnlocked.value) {
                mgr.writeLiveSrt(liveSrtFile)
                if (origCount > 0) mgr.writeOrigSrt(liveOrigSrtFile) else if (liveOrigSrtFile.exists()) liveOrigSrtFile.delete()
                bumpLiveSrtRevision()
            } else if (!isBatch) {
                runCatching { if (liveSrtFile.exists()) liveSrtFile.delete() }
                runCatching { if (liveOrigSrtFile.exists()) liveOrigSrtFile.delete() }
            }

            return SavedSubtitleBundle(
                enCueCount = mgr.cueCount(),
                origCueCount = origCount,
                detectedOrigLang = mgr.detectedOrigLang,
                enSrt = null,
                enAss = null,
                enVtt = null,
                origSrt = null,
                origAss = null,
                origVtt = null,
                internalEnSrtPath = null,
                internalOrigSrtPath = null,
                vaultSubtitlePaths = updatedVaultMap,
            )
        }

        // Delete previous subtitle URIs only right before writing replacement files
        if (oldPack != null) {
            MediaStoreSaver.deleteSavedEntry(appContext, oldPack.enSrtUriString, oldPack.srtDisplayPath)
            MediaStoreSaver.deleteSavedEntry(appContext, oldPack.enAssUriString, null)
            MediaStoreSaver.deleteSavedEntry(appContext, oldPack.enVttUriString, null)
            MediaStoreSaver.deleteSavedEntry(appContext, oldPack.origSrtUriString, oldPack.origSrtDisplayPath)
            MediaStoreSaver.deleteSavedEntry(appContext, oldPack.origAssUriString, null)
            MediaStoreSaver.deleteSavedEntry(appContext, oldPack.origVttUriString, null)
        }

        val s = settingsRepo.settings.value
        val assStyle = AssSubtitleStyle.fromAppSettings(
            subtitleFontSize = s.subtitleFontSize,
            subtitleBorderSize = s.subtitleBorderSize,
            subtitleBoxEnabled = s.subtitleBoxEnabled,
        )

        val pDir = packDir(packId)
        val internalEnFile = File(pDir, "sub_en.srt")
        mgr.writeLiveSrt(internalEnFile)
        if (!isBatch) {
            mgr.writeLiveSrt(liveSrtFile)
        }

        val enAssContent = mgr.buildAssContent(titleSlug, assStyle)
        val savedEnAss = MediaStoreSaver.saveTextFile(
            appContext, "${folder}.en.ass", "text/plain", enAssContent, subfolder = folder,
        )

        var savedOrigAss: SavedMediaResult? = null
        var internalOrigPath: String? = null

        if (origCount > 0) {
            val origSrtContent = mgr.buildOrigSrtContent()
            if (origSrtContent.isNotBlank()) {
                val internalOrigFile = File(pDir, "sub_orig.srt")
                mgr.writeOrigSrt(internalOrigFile)
                if (!isBatch) {
                    mgr.writeOrigSrt(liveOrigSrtFile)
                }
                internalOrigPath = internalOrigFile.absolutePath

                val code = rawOrigLang ?: "orig"
                savedOrigAss = MediaStoreSaver.saveTextFile(
                    appContext, "${folder}.${code}.ass", "text/plain", mgr.buildOrigAssContent(titleSlug, assStyle), subfolder = folder,
                )
            }
        } else {
            File(pDir, "sub_orig.srt").takeIf { it.exists() }?.delete()
            if (!isBatch && liveOrigSrtFile.exists()) liveOrigSrtFile.delete()
        }

        if (!isBatch) {
            bumpLiveSrtRevision()
        }

        return SavedSubtitleBundle(
            enCueCount = mgr.cueCount(),
            origCueCount = origCount,
            detectedOrigLang = mgr.detectedOrigLang,
            enSrt = null,
            enAss = savedEnAss,
            enVtt = null,
            origSrt = null,
            origAss = savedOrigAss,
            origVtt = null,
            internalEnSrtPath = internalEnFile.takeIf { it.exists() && it.length() > 0L }?.absolutePath,
            internalOrigSrtPath = internalOrigPath,
        )
    }

    private fun commitCompletedPackSubtitles(
        pack: SavedPack,
        mgr: SubtitleManager,
        sourceLang: String,
        isBatch: Boolean,
    ): Int {
        val packId = pack.effectiveId
        val folder = pack.effectiveFolder
        val latestPack = _state.value.savedPacks.firstOrNull { it.effectiveId == packId } ?: pack
        val subBundle = saveSubtitlesForPack(
            mgr = mgr,
            packId = packId,
            folder = folder,
            titleSlug = latestPack.titleSlug,
            oldPack = latestPack,
            isBatch = isBatch,
        )
        val updatedPack = applyBundleToPack(latestPack, subBundle, sourceLang)
        upsertSavedPack(updatedPack)
        ensurePackThumbnail(updatedPack.effectiveId)
        persistSession(wasCompletedOverride = true)
        return subBundle.enCueCount
    }

    private fun applyBundleToPack(
        pack: SavedPack,
        subBundle: SavedSubtitleBundle,
        sourceLang: String,
    ): SavedPack {
        return if (pack.isHiddenInVault) {
            pack.copy(
                sourceLang = sourceLang,
                detectedLang = subBundle.detectedOrigLang,
                cueCount = subBundle.enCueCount,
                origCueCount = subBundle.origCueCount,
                vaultSubtitlePaths = subBundle.vaultSubtitlePaths,
                srtDisplayPath = null,
                enSrtUriString = null,
                enAssUriString = null,
                enVttUriString = null,
                origSrtDisplayPath = null,
                origSrtUriString = null,
                origAssUriString = null,
                origVttUriString = null,
                internalEnSrtPath = null,
                internalOrigSrtPath = null,
                isCancelled = false,
                isError = false,
                errorSummary = null,
                createdAtMs = System.currentTimeMillis(),
            )
        } else {
            pack.copy(
                sourceLang = sourceLang,
                detectedLang = subBundle.detectedOrigLang,
                cueCount = subBundle.enCueCount,
                origCueCount = subBundle.origCueCount,
                srtDisplayPath = subBundle.enSrt?.displayPath ?: subBundle.enAss?.displayPath,
                enSrtUriString = subBundle.enSrt?.uriString,
                enAssUriString = subBundle.enAss?.uriString,
                enVttUriString = subBundle.enVtt?.uriString,
                origSrtDisplayPath = subBundle.origSrt?.displayPath ?: subBundle.origAss?.displayPath,
                origSrtUriString = subBundle.origSrt?.uriString,
                origAssUriString = subBundle.origAss?.uriString,
                origVttUriString = subBundle.origVtt?.uriString,
                internalEnSrtPath = subBundle.internalEnSrtPath,
                internalOrigSrtPath = subBundle.internalOrigSrtPath,
                isCancelled = false,
                isError = false,
                errorSummary = null,
                createdAtMs = System.currentTimeMillis(),
            )
        }
    }

    private data class SavedSubtitleBundle(
        val enCueCount: Int,
        val origCueCount: Int,
        val detectedOrigLang: String?,
        val enSrt: SavedMediaResult?,
        val enAss: SavedMediaResult?,
        val enVtt: SavedMediaResult?,
        val origSrt: SavedMediaResult?,
        val origAss: SavedMediaResult?,
        val origVtt: SavedMediaResult?,
        val internalEnSrtPath: String?,
        val internalOrigSrtPath: String?,
        val vaultSubtitlePaths: Map<String, String> = emptyMap(),
    )

    private data class QueuedChunkUpload(
        val audioFile: File,
        val readyName: String,
        val readyJson: String,
    )

    private suspend fun trySmartManualSubtitles(
        jobToken: Long,
        resolvedStream: ResolvedStreamInfo,
        sourceLang: String,
        blockGtxTranslation: Boolean = false,
    ): Boolean {
        val strategy = StreamExtractor.selectSubtitleStrategy(resolvedStream.manualSubtitles, sourceLang)
        when (strategy) {
            is SubtitleStrategy.UseWhisperGpu -> return false
            is SubtitleStrategy.UseDirectEnglish -> {
                val track = strategy.track
                mutateState {
                    it.copy(
                        phase = JobPhase.TRANSLATING,
                        statusMessage = "Smart Subtitles: Loading manual English captions (${track.lang})...",
                        translationProgressText = "Creator English captions found — skipping Whisper GPU!",
                    )
                }
                appendLog("Smart Subtitles: Fetching creator English track (${track.lang}.${track.ext})")
                val rawText = streamExtractor.downloadTextUrl(track.url, resolvedStream.httpHeaders) ?: return false
                assertJobCurrent(jobToken)
                val cues = SubtitleManager.parseVttOrSrtToCues(rawText)
                if (cues.size < 5) {
                    appendLog("Smart Subtitles: English track too short (${cues.size} cues); falling back to Whisper GPU.")
                    return false
                }
                subtitleManager.loadExternalCues(cues, intoOriginal = false)
                subtitleManager.setMetadata(detectedOrigLang = "en")
                subtitleManager.writeLiveSrt(liveSrtFile)
                bumpLiveSrtRevision()
                mutateState {
                    it.copy(
                        cueCount = cues.size,
                        detectedOrigLang = "en",
                        liveSrtPath = liveSrtFile.absolutePath,
                        translationProgressText = "${cues.size} creator EN captions loaded (0s GPU)",
                    )
                }
                appendLog("Smart Subtitles: Loaded ${cues.size} English cues directly (skipped GPU)")
                return true
            }
            is SubtitleStrategy.TranslateManualSubtitles -> {
                if (blockGtxTranslation) {
                    appendLog("Strict Uncensored Local mode: skipping Google GTX translation for manual captions.")
                    return false
                }
                val track = strategy.track
                val srcCode = strategy.sourceLang
                mutateState {
                    it.copy(
                        phase = JobPhase.TRANSLATING,
                        statusMessage = "Smart Subtitles: Translating creator $srcCode captions -> EN...",
                        translationProgressText = "Found manual $srcCode captions — translating locally (~2s)...",
                    )
                }
                appendLog("Smart Subtitles: Fetching creator $srcCode track (${track.ext}) -> translating to English")
                val rawText = streamExtractor.downloadTextUrl(track.url, resolvedStream.httpHeaders) ?: return false
                assertJobCurrent(jobToken)
                val origCues = SubtitleManager.parseVttOrSrtToCues(rawText)
                if (origCues.size < 5) {
                    appendLog("Smart Subtitles: $srcCode track too short (${origCues.size} cues); falling back to Whisper GPU.")
                    return false
                }
                val translatedCues = streamExtractor.translateCuesToEnglish(origCues, srcCode)
                assertJobCurrent(jobToken)
                if (translatedCues == null || translatedCues.size < 5) {
                    appendLog("Smart Subtitles: Fast text translate unavailable; falling back to Whisper GPU.")
                    return false
                }
                subtitleManager.loadExternalCues(translatedCues, intoOriginal = false)
                subtitleManager.loadExternalCues(origCues, intoOriginal = true)
                subtitleManager.setMetadata(detectedOrigLang = srcCode)
                subtitleManager.writeLiveSrt(liveSrtFile)
                subtitleManager.writeOrigSrt(liveOrigSrtFile)
                bumpLiveSrtRevision()
                mutateState {
                    it.copy(
                        cueCount = translatedCues.size,
                        origCueCount = origCues.size,
                        detectedOrigLang = srcCode,
                        liveSrtPath = liveSrtFile.absolutePath,
                        liveOrigSrtPath = liveOrigSrtFile.absolutePath,
                        translationProgressText = "${translatedCues.size} EN cues from manual $srcCode captions (0s GPU)",
                    )
                }
                appendLog("Smart Subtitles: Translated ${translatedCues.size} $srcCode -> EN cues locally (skipped GPU)")
                return true
            }
        }
    }

    private class Mp4SaveHolders(
        var savedMp4Result: SavedMediaResult? = null,
        var internalVideoFallbackPath: String? = null,
        var resolvedThumbUrl: String? = null,
    )

    private data class UrlPipelinePreparation(
        val packId: String,
        val existingPack: SavedPack?,
        val canReuseSubtitles: Boolean,
        val isResuming: Boolean,
        val effectiveResumeSec: Double,
        val initialSlug: String,
        val cachedPlayableSource: String?,
        val resolvedStream: ResolvedStreamInfo?,
        val resolvedTitleHint: String?,
        val smartSubtitlesApplied: Boolean,
        val skipWhisperSubtitles: Boolean,
        val estDurationSec: Double,
        val useGeminiForJob: Boolean,
    )

    private data class LiveWatchNowResult(
        val handled: Boolean,
        val finalVideoSource: String? = null,
        val tryColabChunkStream: Boolean = false,
        val needsStandardFallback: Boolean = false,
    )

    private inner class LiveChunkQueueController(
        private val remoteQueueDir: String,
    ) {
        val queueMutex = Mutex()
        val queuedUploads = mutableListOf<QueuedChunkUpload>()
        var activeStreamSession: ColabRuntimeSession? = null
        var remoteDirPreparedForSession: String? = null
        var allChunksQueued = false

        suspend fun syncQueueToSession(session: ColabRuntimeSession) {
            val snapshot: List<QueuedChunkUpload>
            val shouldSendEof: Boolean
            queueMutex.withLock {
                activeStreamSession = session
                if (remoteDirPreparedForSession != session.proxyUrl) {
                    colabClient.ensureDirectory(session, remoteQueueDir)
                    remoteDirPreparedForSession = session.proxyUrl
                }
                snapshot = queuedUploads.toList()
                shouldSendEof = allChunksQueued
            }
            for (item in snapshot) {
                LocalAudioExtractor.assertAudioOnlyFileForColab(item.audioFile)
                colabClient.uploadFile(session, item.audioFile, "$remoteQueueDir/${item.audioFile.name}")
                colabClient.uploadText(session, item.readyJson, "$remoteQueueDir/${item.readyName}")
            }
            if (shouldSendEof) {
                colabClient.uploadText(session, "DONE", "$remoteQueueDir/EOF")
            }
        }

        suspend fun enqueueAndUpload(item: QueuedChunkUpload, chunkIndex: Int) {
            val sessionToUpload: ColabRuntimeSession?
            queueMutex.withLock {
                queuedUploads.add(item)
                sessionToUpload = activeStreamSession
                if (sessionToUpload != null && remoteDirPreparedForSession != sessionToUpload.proxyUrl) {
                    colabClient.ensureDirectory(sessionToUpload, remoteQueueDir)
                    remoteDirPreparedForSession = sessionToUpload.proxyUrl
                }
            }
            if (sessionToUpload != null) {
                runCatching {
                    LocalAudioExtractor.assertAudioOnlyFileForColab(item.audioFile)
                    colabClient.uploadFile(sessionToUpload, item.audioFile, "$remoteQueueDir/${item.audioFile.name}")
                    colabClient.uploadText(sessionToUpload, item.readyJson, "$remoteQueueDir/${item.readyName}")
                }.onFailure { upErr ->
                    AppLogger.w(TAG, "Audio chunk ${chunkIndex + 1} upload failed (will resync on recover): ${upErr.message}")
                }
            }
        }

        suspend fun markAllQueuedAndSendEof(sendEof: Boolean) {
            queueMutex.withLock {
                allChunksQueued = true
                if (sendEof) {
                    activeStreamSession?.let { s ->
                        runCatching { colabClient.uploadText(s, "DONE", "$remoteQueueDir/EOF") }
                    }
                }
            }
        }
    }

    private fun launchPrewarmRuntimeDeferred(
        jobToken: Long,
        targetScope: CoroutineScope,
    ): Deferred<Result<ColabRuntimeSession>> = targetScope.async {
        runCatching {
            colabClient.ensureWarmT4Runtime { statusMsg ->
                if (isJobCurrent(jobToken)) {
                    mutateState { it.copy(translationProgressText = statusMsg) }
                    appendLog(statusMsg)
                }
            }.also { session ->
                if (isJobCurrent(jobToken)) {
                    onPrewarmedSession(session)
                }
            }
        }
    }

    private suspend fun saveCompletedMp4ToPack(
        mp4File: File,
        localTempMp4: File,
        packId: String,
        existingPack: SavedPack?,
        cleanUrl: String,
        sourceLang: String,
        maxHeight: Int,
        holders: Mp4SaveHolders,
    ): String {
        val rawSlug = _state.value.titleSlug.ifBlank { "SUBCOLAB_Translated_Video" }
        val (resolvedSlug, folder) = if (existingPack != null) {
            existingPack.titleSlug to existingPack.effectiveFolder
        } else {
            val (uniqueStem, uniqueFolder) = resolveUniqueStemAndFolderForNewPack(
                desiredStem = rawSlug.replace('_', ' '),
                desiredFolder = MediaStoreSaver.buildShortFolderName(rawSlug),
                isMusic = false,
            )
            val slugCandidate = if (uniqueStem.contains("__")) {
                LocalAudioExtractor.buildTitleSlug(uniqueStem)
            } else {
                rawSlug
            }
            slugCandidate to uniqueFolder
        }
        val preCachedThumb = ThumbnailHelper.resolveOrCreateThumbnail(
            context = appContext,
            packId = packId,
            storedPath = existingPack?.thumbnailPath,
            thumbnailUrl = holders.resolvedThumbUrl,
            sourceUrl = cleanUrl,
            internalVideoPath = mp4File.takeIf { it.exists() }?.absolutePath,
        )
        val savedResult = MediaStoreSaver.saveBinaryFile(
            appContext,
            mp4File,
            "${folder}.mp4",
            "video/mp4",
            subfolder = folder,
            overwriteExisting = (existingPack != null),
        )
        holders.savedMp4Result = savedResult
        if (savedResult?.uriString == null) {
            val fallbackFile = File(packDir(packId), "video.mp4")
            mp4File.copyTo(fallbackFile, overwrite = true)
            holders.internalVideoFallbackPath = fallbackFile.absolutePath
        }
        if (mp4File == localTempMp4) mp4File.delete()

        val currentPlayable = savedResult?.uriString ?: holders.internalVideoFallbackPath
            ?: error("Saved MP4 path unavailable.")
        val intermediatePack = (existingPack ?: SavedPack(
            id = packId,
            titleSlug = resolvedSlug,
            folderName = folder,
            sourceUrl = cleanUrl,
            sourceLang = sourceLang,
            createdAtMs = System.currentTimeMillis(),
        )).copy(
            titleSlug = resolvedSlug,
            folderName = folder,
            mp4DisplayPath = savedResult?.displayPath,
            mp4UriString = savedResult?.uriString,
            internalVideoPath = holders.internalVideoFallbackPath,
            videoResolution = maxHeight,
            thumbnailUrl = holders.resolvedThumbUrl,
            thumbnailPath = preCachedThumb ?: existingPack?.thumbnailPath,
            isCancelled = false,
        )
        upsertSavedPack(intermediatePack)
        mutateState {
            it.copy(
                titleSlug = resolvedSlug,
                playableVideoSource = currentPlayable,
                isStitching = false,
                savePackStatus = SavePackStatus.SAVED,
                saveProgressPercent = 100,
                saveStatusText = "Video saved to Downloads/SUBCOLAB/$folder/",
            )
        }
        persistSession(wasCompletedOverride = false)
        return currentPlayable
    }

    private suspend fun tryResolveUrlTitleAndSmartSubs(
        jobToken: Long,
        cleanUrl: String,
        sourceLang: String,
        isWatchNow: Boolean,
        canReuseSubtitles: Boolean,
        isResuming: Boolean,
        packId: String,
        existingPack: SavedPack?,
        cachedPlayableSource: String?,
        maxHeight: Int,
        holders: Mp4SaveHolders,
        allowLiveAndSmartSubs: Boolean = true,
        blockGtxTranslation: Boolean = false,
    ): Triple<ResolvedStreamInfo?, String?, Boolean> {
        val resolvedStream = if (isWatchNow && cachedPlayableSource == null && allowLiveAndSmartSubs) {
            streamExtractor.resolveStreamInfo(
                url = cleanUrl,
                cookiesFile = settingsRepo.cookiesFile,
                maxHeight = maxHeight,
                processId = "resolve_stream",
            )
        } else null

        assertJobCurrent(jobToken)
        if (resolvedStream != null) {
            lastResolvedStreamPair = cleanUrl to resolvedStream
        }
        holders.resolvedThumbUrl = resolvedStream?.thumbnailUrl ?: existingPack?.thumbnailUrl
        scope.launch {
            cachePackThumbnailAsync(
                packId = packId,
                thumbnailUrl = holders.resolvedThumbUrl,
                sourceUrl = cleanUrl,
                mp4UriString = cachedPlayableSource?.takeIf { it.startsWith("content://") },
                internalVideoPath = cachedPlayableSource?.takeUnless { it.startsWith("http") || it.startsWith("content://") },
            )
        }

        var resolvedTitleHint: String? = resolvedStream?.title
        if (resolvedTitleHint.isNullOrBlank()) {
            resolvedTitleHint = runCatching {
                streamExtractor.fetchTitleHint(cleanUrl, settingsRepo.cookiesFile)
            }.getOrNull()
        }
        if (!resolvedTitleHint.isNullOrBlank() && isJobCurrent(jobToken)) {
            val stripped = resolvedTitleHint
                .replace(Regex("\\s*-\\s*(YouTube|Dailymotion|Bilibili)$", RegexOption.IGNORE_CASE), "")
                .trim()
            val bilingual = runCatching {
                streamExtractor.resolveBilingualTitle(stripped)
            }.getOrDefault(stripped)
            val cleanSlug = LocalAudioExtractor.buildTitleSlug(bilingual)
            if (cleanSlug.length >= 3) {
                mutateState { cur ->
                    if (cur.titleSlug.startsWith("SUBCOLAB_Video")) {
                        cur.copy(titleSlug = cleanSlug)
                    } else cur
                }
            }
        }

        if (resolvedStream != null && resolvedStream.durationSec > 0.0) {
            mutateState { it.copy(totalDurationSec = resolvedStream.durationSec) }
        }

        val smartSubtitlesApplied = if (allowLiveAndSmartSubs && !canReuseSubtitles && !isResuming && resolvedStream != null && resolvedStream.manualSubtitles.isNotEmpty()) {
            runCatching { trySmartManualSubtitles(jobToken, resolvedStream, sourceLang, blockGtxTranslation = blockGtxTranslation) }
                .onFailure { err ->
                    if (err is CancellationException) throw err
                    AppLogger.w(TAG, "Smart subtitle check failed (${err.message}); falling back to Whisper GPU.")
                }
                .getOrDefault(false)
        } else false

        return Triple(resolvedStream, resolvedTitleHint, smartSubtitlesApplied)
    }

    private suspend fun tryRunGeminiLiveWatchNow(
        jobToken: Long,
        cleanUrl: String,
        sourceLang: String,
        isYouTube: Boolean,
        resolvedStream: ResolvedStreamInfo,
        resolvedTitleHint: String?,
        audioWorkDir: File,
        cachedPlayableSource: String?,
        subtitleOptions: SubtitleRetranslateOptions,
        effectiveResumeSec: Double,
        estDurationSec: Double,
        prewarmedRuntimeDeferred: Deferred<Result<ColabRuntimeSession>>?,
    ): String? {
        val settings = settingsRepo.settings.value
        val liveProxy = streamExtractor.createLoopbackProxy(resolvedStream.httpHeaders)
        replaceLiveStreamProxy(liveProxy)
        val localLiveVideoUrl = liveProxy.proxiedUrl(resolvedStream.videoUrl)
        val localLiveAudioUrl = resolvedStream.audioUrl?.takeIf { it.isNotBlank() }
            ?.let { liveProxy.proxiedUrl(it) }
        mutateState {
            it.copy(
                playableVideoSource = localLiveVideoUrl,
                playableAudioSource = localLiveAudioUrl,
                isLiveStreaming = true,
                chunkDownloadStatus = "Live stream ready • Gemini AI subtitles",
                saveStatusText = "Live streaming (Gemini AI subtitles)",
                translationProgressText = "Preparing audio track for Gemini AI...",
            )
        }
        val fetchedAudio = runCatching {
            val relayRaw = streamExtractor.downloadAudioForRelay(
                url = cleanUrl,
                destDir = audioWorkDir,
                cookiesFile = settingsRepo.cookiesFile,
                processId = "relay_audio",
            )
            val compact = LocalAudioExtractor.extractAudioFromFile(appContext, relayRaw, audioWorkDir)
            if (compact != relayRaw && relayRaw.exists()) relayRaw.delete()
            compact
        }
        if (fetchedAudio.isSuccess) {
            val compactAudio = fetchedAudio.getOrThrow()
            try {
                runUnifiedSubtitleTranslation(
                    jobToken = jobToken,
                    cleanUrl = cleanUrl,
                    sourceLang = sourceLang,
                    videoTitleHint = resolvedTitleHint ?: _state.value.titleSlug,
                    initialLocalAudioFile = compactAudio,
                    prewarmedRuntimeDeferred = prewarmedRuntimeDeferred,
                    allowPhoneRelayFallback = true,
                    skipColabYouTube = isYouTube,
                    options = subtitleOptions.copy(
                        sourceLang = sourceLang,
                        modelId = WhisperModels.normalize(subtitleOptions.modelId),
                    ),
                    silentBackground = false,
                    resumeFromSec = effectiveResumeSec,
                    durationSecHint = estDurationSec,
                )
            } finally {
                runCatching { compactAudio.delete() }
            }
            return localLiveVideoUrl
        }
        val err = fetchedAudio.exceptionOrNull()!!
        if (err is CancellationException) throw err
        if (settings.processingEngine == ProcessingEngine.GEMINI_ONLY) {
            throw err
        }
        AppLogger.w(TAG, "Gemini Watch Now audio relay failed (${err.message}); falling back to Colab live/chunked path.")
        closeLiveStreamProxy()
        mutateState {
            it.copy(
                playableVideoSource = cachedPlayableSource,
                playableAudioSource = null,
                isLiveStreaming = false,
                chunkDownloadStatus = null,
            )
        }
        return null
    }

    private suspend fun runColabSmoothLiveAudioStream(
        jobToken: Long,
        packId: String,
        sourceLang: String,
        isYouTube: Boolean,
        resolvedStream: ResolvedStreamInfo,
        resolvedTitleHint: String?,
        audioWorkDir: File,
        cachedPlayableSource: String?,
        subtitleOptions: SubtitleRetranslateOptions,
        effectiveResumeSec: Double,
        prewarmedRuntimeDeferred: Deferred<Result<ColabRuntimeSession>>,
    ): LiveWatchNowResult = coroutineScope {
        val settings = settingsRepo.settings.value
        val liveProxy = streamExtractor.createLoopbackProxy(resolvedStream.httpHeaders)
        replaceLiveStreamProxy(liveProxy)
        val localLiveVideoUrl = liveProxy.proxiedUrl(resolvedStream.videoUrl)
        val localLiveAudioUrl = resolvedStream.audioUrl?.takeIf { it.isNotBlank() }
            ?.let { liveProxy.proxiedUrl(it) }
        val adaptiveAudioSec = StreamExtractor.computeAdaptiveAudioChunkSec(resolvedStream.durationSec)

        appendLog("Live stream ready (${resolvedStream.clientUsed}, ${adaptiveAudioSec}s adaptive audio chunks)")
        mutateState {
            it.copy(
                playableVideoSource = localLiveVideoUrl,
                playableAudioSource = localLiveAudioUrl,
                isLiveStreaming = true,
                chunkDownloadStatus = "Live stream ready • ${adaptiveAudioSec}s audio chunks",
                saveStatusText = "Live streaming (audio-only chunking)",
            )
        }

        val workerScript = loadAssetText("colab_worker.py")
        val queueCtrl = LiveChunkQueueController("/content/subcolab_queue_$packId")
        val chunkStreamEnv = linkedMapOf(
            "SUBCOLAB_VIDEO_URL" to "",
            "SUBCOLAB_SOURCE_LANG" to sourceLang,
            "SUBCOLAB_CLEAN_AUDIO" to if (subtitleOptions.cleanAudio) "True" else "False",
            "SUBCOLAB_VOCAL_BOOST" to if (subtitleOptions.vocalBoost) "True" else "False",
            "SUBCOLAB_BEAM_SIZE" to subtitleOptions.beamSize.coerceIn(1, 10).toString(),
            "SUBCOLAB_PLAYER_CLIENT" to "default",
            "SUBCOLAB_MODEL_ID" to WhisperModels.normalize(subtitleOptions.modelId),
            "SUBCOLAB_EMIT_ORIGINAL" to if (subtitleOptions.includeOriginal) "True" else "False",
            "SUBCOLAB_SKIP_COLAB_YT" to "True",
            "SUBCOLAB_STREAMING_QUEUE" to "True",
            "SUBCOLAB_JOB_ID" to packId,
            "SUBCOLAB_TOTAL_DURATION_SEC" to resolvedStream.durationSec.toInt().toString(),
            "SUBCOLAB_RESUME_SEC" to String.format(Locale.US, "%.2f", effectiveResumeSec),
        ).apply {
            putAll(buildWorkerModelEnvVars(subtitleOptions))
        }
        resolvedTitleHint?.takeIf { it.isNotBlank() }?.let {
            chunkStreamEnv["SUBCOLAB_VIDEO_TITLE"] = it
        }

        val chunk0Produced = AtomicBoolean(false)
        val workerExecutionError = AtomicReference<Throwable?>(null)
        val pendingAudioChunks = Channel<VideoChunkInfo>(Channel.UNLIMITED)

        val chunkUploadJob = launch {
            for (chunkInfo in pendingAudioChunks) {
                if (!isJobCurrent(jobToken)) break
                val audioFile = File(chunkInfo.path)
                if (audioFile.exists() && audioFile.length() > 0L) {
                    val readyName = "chunk_%03d.ready".format(chunkInfo.index)
                    val readyJson = """{"index":${chunkInfo.index},"audio":"${audioFile.name}","offset_sec":${chunkInfo.startSec},"min_emit_sec":$effectiveResumeSec}"""
                    queueCtrl.enqueueAndUpload(QueuedChunkUpload(audioFile, readyName, readyJson), chunkInfo.index)
                }
            }
        }

        val workerJob = launch {
            try {
                val runtime = prewarmedRuntimeDeferred.await().getOrThrow()
                assertJobCurrent(jobToken)
                onPrewarmedSession(runtime)
                colabClient.executeWorkerWithAutoRecover(
                    workerScript = workerScript,
                    envVars = chunkStreamEnv,
                    initialSession = runtime,
                    onStatus = { msg ->
                        if (!isJobCurrent(jobToken)) return@executeWorkerWithAutoRecover
                        mutateState { it.copy(statusMessage = msg, translationProgressText = msg) }
                        updateNotification("SUBCOLAB — Live T4 GPU", msg, ongoing = true)
                    },
                    onBeforeExecute = { session ->
                        queueCtrl.syncQueueToSession(session)
                    },
                    onOutputLine = { line ->
                        handleWorkerLine(
                            jobToken = jobToken,
                            rawLine = line,
                            onBotBlocked = {},
                        )
                    },
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Throwable) {
                workerExecutionError.set(err)
                pendingAudioChunks.close()
                chunkUploadJob.cancel()
                streamExtractor.cancelProcess("relay_audio")
                throw err
            }
        }

        val audioChunkResult = runCatching {
            streamExtractor.downloadAudioInChunks(
                context = appContext,
                streamInfo = resolvedStream,
                workDir = audioWorkDir,
                existingProxy = liveProxy,
                chunkDurationSec = adaptiveAudioSec,
                startOffsetSec = effectiveResumeSec,
                processId = "relay_audio",
                onProgress = { progress, label ->
                    val pct = progress.toInt().coerceIn(0, 99)
                    if (!isJobCurrent(jobToken)) return@downloadAudioInChunks
                    mutateState {
                        it.copy(
                            saveProgressPercent = pct,
                            chunkDownloadStatus = label,
                        )
                    }
                },
                onAudioChunkReady = { chunkInfo ->
                    if (!isJobCurrent(jobToken)) return@downloadAudioInChunks
                    chunk0Produced.set(true)
                    pendingAudioChunks.trySend(chunkInfo)
                },
            )
        }

        pendingAudioChunks.close()

        if (audioChunkResult.isSuccess) {
            chunkUploadJob.join()
            queueCtrl.markAllQueuedAndSendEof(sendEof = true)
            workerJob.join()
            workerExecutionError.get()?.let { throw it }
            if (subtitleManager.cueCount() <= 0) {
                throw IllegalStateException("Colab Whisper returned 0 English subtitle cues.")
            }
            LiveWatchNowResult(handled = true, finalVideoSource = localLiveVideoUrl)
        } else {
            chunkUploadJob.cancel()
            val dlErr = audioChunkResult.exceptionOrNull()!!
            if (dlErr is CancellationException) throw dlErr
            workerExecutionError.get()?.let { throw it }
            if (!chunk0Produced.get()) {
                workerJob.cancel()
                closeLiveStreamProxy()
                runCatching {
                    colabClient.sendAbortSignal(
                        useCustomTunnel = false,
                        customTunnelUrl = "",
                        customTunnelToken = "",
                    )
                }
                mutateState {
                    it.copy(
                        playableVideoSource = cachedPlayableSource,
                        playableAudioSource = null,
                        isLiveStreaming = false,
                        chunkDownloadStatus = null,
                    )
                }
                if (!isYouTube && !settings.useCustomTunnel) {
                    AppLogger.w(TAG, "Live audio chunking failed before chunk 0 (${dlErr.message}); switching to Colab-assisted chunked relay.")
                    LiveWatchNowResult(handled = false, tryColabChunkStream = true)
                } else {
                    AppLogger.w(TAG, "Live audio chunking failed before chunk 0 (${dlErr.message}); falling back to standard MP4 download.")
                    LiveWatchNowResult(handled = false, needsStandardFallback = true)
                }
            } else {
                queueCtrl.markAllQueuedAndSendEof(sendEof = true)
                workerJob.cancel()
                throw dlErr
            }
        }
    }

    private suspend fun downloadRemoteChunkFromColab(
        rc: WorkerEvent.RemoteChunkReady,
        chunksDir: File,
        activeStreamSession: AtomicReference<ColabRuntimeSession?>,
    ): File {
        val ext = if (rc.canUseMpegTs) "ts" else "mkv"
        val localChunkFile = File(chunksDir, "chunk_%03d.$ext".format(rc.index))
        val dlResult = runCatching {
            val sess = activeStreamSession.get() ?: colabClient.activeSession
                ?: colabClient.ensureWarmT4Runtime { }
            colabClient.downloadRemoteFile(sess, rc.remotePath, localChunkFile)
            runCatching { colabClient.deleteRemoteFile(sess, rc.remotePath) }
        }
        if (dlResult.isFailure) {
            val err = dlResult.exceptionOrNull()!!
            if (err is CancellationException) throw err
            val retrySess = colabClient.activeSession ?: activeStreamSession.get()
            if (retrySess != null) {
                colabClient.downloadRemoteFile(retrySess, rc.remotePath, localChunkFile)
                runCatching { colabClient.deleteRemoteFile(retrySess, rc.remotePath) }
            } else {
                throw err
            }
        }
        return localChunkFile
    }

    private suspend fun runColabAssistedChunkStream(
        jobToken: Long,
        cleanUrl: String,
        sourceLang: String,
        packId: String,
        existingPack: SavedPack?,
        resolvedTitleHint: String?,
        subtitleOptions: SubtitleRetranslateOptions,
        effectiveResumeSec: Double,
        isQueuedJob: Boolean,
        queueId: String?,
        maxHeight: Int,
        localTempMp4: File,
        chunksDir: File,
        holders: Mp4SaveHolders,
        prewarmedRuntimeDeferred: Deferred<Result<ColabRuntimeSession>>,
    ): String = coroutineScope {
        appendLog("Starting Colab chunked relay (45s smoother chunks + parallel Whisper)...")
        val workerScript = loadAssetText("colab_worker.py")
        val colabStreamEnv = linkedMapOf(
            "SUBCOLAB_VIDEO_URL" to cleanUrl,
            "SUBCOLAB_SOURCE_LANG" to sourceLang,
            "SUBCOLAB_CLEAN_AUDIO" to if (subtitleOptions.cleanAudio) "True" else "False",
            "SUBCOLAB_VOCAL_BOOST" to if (subtitleOptions.vocalBoost) "True" else "False",
            "SUBCOLAB_BEAM_SIZE" to subtitleOptions.beamSize.coerceIn(1, 10).toString(),
            "SUBCOLAB_PLAYER_CLIENT" to "default",
            "SUBCOLAB_MODEL_ID" to WhisperModels.normalize(subtitleOptions.modelId),
            "SUBCOLAB_EMIT_ORIGINAL" to if (subtitleOptions.includeOriginal) "True" else "False",
            "SUBCOLAB_SKIP_COLAB_YT" to "False",
            "SUBCOLAB_STREAMING_QUEUE" to "False",
            "SUBCOLAB_COLAB_CHUNK_STREAM" to "True",
            "SUBCOLAB_MAX_HEIGHT" to maxHeight.toString(),
            "SUBCOLAB_CHUNK_SEC" to "45",
            "SUBCOLAB_JOB_ID" to packId,
            "SUBCOLAB_RESUME_SEC" to String.format(Locale.US, "%.2f", effectiveResumeSec),
        ).apply {
            putAll(buildWorkerModelEnvVars(subtitleOptions))
        }
        resolvedTitleHint?.takeIf { it.isNotBlank() }?.let {
            colabStreamEnv["SUBCOLAB_VIDEO_TITLE"] = it
        }

        val remoteChunkQueue = Channel<WorkerEvent.RemoteChunkReady>(Channel.UNLIMITED)
        val chunkOrderLock = Any()
        val downloadedChunks = mutableListOf<VideoChunkInfo>()
        val downloadedIndices = HashSet<Int>()
        val expectedRemoteChunks = AtomicInteger(-1)
        val remoteUseMpegTs = AtomicBoolean(true)
        val activeStreamSession = AtomicReference<ColabRuntimeSession?>(null)
        val workerExecutionError = AtomicReference<Throwable?>(null)
        val chunkDownloaderError = AtomicReference<Throwable?>(null)

        val remoteDownloadJob = launch {
            try {
                chunksDir.mkdirs()
                for (rc in remoteChunkQueue) {
                    if (!isJobCurrent(jobToken)) break
                    val alreadyDone = synchronized(chunkOrderLock) { !downloadedIndices.add(rc.index) }
                    if (alreadyDone) continue

                    remoteUseMpegTs.set(rc.canUseMpegTs)
                    val localChunkFile = downloadRemoteChunkFromColab(rc, chunksDir, activeStreamSession)
                    val chunkInfo = VideoChunkInfo(
                        index = rc.index,
                        path = localChunkFile.absolutePath,
                        startSec = rc.startSec,
                        endSec = rc.endSec,
                    )
                    val orderedSnapshot = synchronized(chunkOrderLock) {
                        downloadedChunks.add(chunkInfo)
                        downloadedChunks.sortedBy { it.index }
                    }
                    val totalExpected = expectedRemoteChunks.get()
                    val pct = if (totalExpected > 0) {
                        ((orderedSnapshot.size * 100) / totalExpected).coerceIn(1, 99)
                    } else {
                        (orderedSnapshot.size * 8).coerceIn(5, 95)
                    }
                    mutateState { cur ->
                        cur.copy(
                            playableChunks = orderedSnapshot,
                            chunkDownloadStatus = "Chunk ${rc.index + 1} (${rc.endSec.toInt()}s) ready",
                            savePackStatus = SavePackStatus.SAVING,
                            saveProgressPercent = pct,
                            saveStatusText = if (totalExpected > 0) {
                                "Streaming video chunks (${orderedSnapshot.size}/$totalExpected)..."
                            } else {
                                "Streaming video chunk ${orderedSnapshot.size}..."
                            },
                        )
                    }
                    maybeNotifyPlayerReady(jobToken, isQueuedJob = isQueuedJob, queueId = queueId)
                }
                if (expectedRemoteChunks.get() > 0 && isJobCurrent(jobToken)) {
                    mutateState {
                        it.copy(
                            isChunkDownloadComplete = true,
                            saveProgressPercent = 100,
                        )
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Throwable) {
                chunkDownloaderError.set(err)
            }
        }

        val colabWorkerJob = launch {
            try {
                val runtime = prewarmedRuntimeDeferred.await().getOrThrow()
                assertJobCurrent(jobToken)
                activeStreamSession.set(runtime)
                onPrewarmedSession(runtime)
                colabClient.executeWorkerWithAutoRecover(
                    workerScript = workerScript,
                    envVars = colabStreamEnv,
                    initialSession = runtime,
                    onStatus = { msg ->
                        if (!isJobCurrent(jobToken)) return@executeWorkerWithAutoRecover
                        mutateState { it.copy(statusMessage = msg, translationProgressText = msg) }
                        updateNotification("SUBCOLAB — T4 GPU", msg, ongoing = true)
                    },
                    onBeforeExecute = { session ->
                        activeStreamSession.set(session)
                        if (settingsRepo.cookiesFile.exists() && settingsRepo.cookiesFile.length() > 0L) {
                            runCatching { colabClient.uploadFile(session, settingsRepo.cookiesFile, "/content/cookies.txt") }
                        }
                    },
                    onOutputLine = { line ->
                        handleWorkerLine(
                            jobToken = jobToken,
                            rawLine = line,
                            onBotBlocked = {},
                            onRemoteChunkReady = { rc ->
                                remoteUseMpegTs.set(rc.canUseMpegTs)
                                remoteChunkQueue.trySend(rc)
                            },
                            onRemoteChunksDone = { done ->
                                expectedRemoteChunks.set(done.totalCount)
                                if (done.totalDurationSec > 0.0) {
                                    mutateState { cur ->
                                        cur.copy(totalDurationSec = maxOf(cur.totalDurationSec, done.totalDurationSec))
                                    }
                                }
                                remoteChunkQueue.close()
                            },
                        )
                    },
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Throwable) {
                workerExecutionError.set(err)
                remoteChunkQueue.close(err)
                remoteDownloadJob.cancel()
                throw err
            } finally {
                remoteChunkQueue.close()
            }
        }

        colabWorkerJob.join()
        workerExecutionError.get()?.let { throw it }
        if (subtitleManager.cueCount() <= 0) {
            remoteDownloadJob.cancel()
            throw IllegalStateException("Colab Whisper returned 0 English subtitle cues.")
        }

        remoteDownloadJob.join()
        chunkDownloaderError.get()?.let { throw it }
        val allChunks = synchronized(chunkOrderLock) { downloadedChunks.sortedBy { it.index } }
        if (allChunks.isEmpty()) {
            throw IllegalStateException("Colab chunked stream returned 0 video chunks.")
        }
        mutateState {
            it.copy(
                isChunkDownloadComplete = true,
                isStitching = true,
                saveProgressPercent = 100,
                saveStatusText = "Stitching ${allChunks.size} chunks into MP4...",
            )
        }
        val stitched = streamExtractor.stitchChunksToMp4(
            context = appContext,
            chunks = allChunks,
            outputMp4 = localTempMp4,
            canUseMpegTs = remoteUseMpegTs.get(),
        )
        saveCompletedMp4ToPack(
            mp4File = stitched,
            localTempMp4 = localTempMp4,
            packId = packId,
            existingPack = existingPack,
            cleanUrl = cleanUrl,
            sourceLang = sourceLang,
            maxHeight = maxHeight,
            holders = holders,
        )
    }

    private suspend fun runStandardUrlDownloadAndSubtitles(
        jobToken: Long,
        cleanUrl: String,
        sourceLang: String,
        packId: String,
        existingPack: SavedPack?,
        isYouTube: Boolean,
        skipWhisperSubtitles: Boolean,
        useGeminiForJob: Boolean,
        cachedPlayableSource: String?,
        resolvedTitleHint: String?,
        subtitleOptions: SubtitleRetranslateOptions,
        effectiveResumeSec: Double,
        estDurationSec: Double,
        maxHeight: Int,
        localTempMp4: File,
        audioWorkDir: File,
        holders: Mp4SaveHolders,
        prewarmedRuntimeDeferred: Deferred<Result<ColabRuntimeSession>>?,
        onSubtitlesFinished: () -> Unit,
        clipSection: MediaClipSection? = null,
    ): String? = coroutineScope {
        val settings = settingsRepo.settings.value
        val ytAudioWinner = CompletableDeferred<File>()
        val ytProducersFailed = AtomicInteger(0)
        val needPhoneRelayAudio = !skipWhisperSubtitles && (isYouTube || useGeminiForJob || clipSection != null)

        if (needPhoneRelayAudio) {
            launch {
                runCatching {
                    appendLog("Starting phone audio fetch (parallel with MP4 download)...")
                    val relayRaw = streamExtractor.downloadAudioForRelay(
                        url = cleanUrl,
                        destDir = audioWorkDir,
                        cookiesFile = settingsRepo.cookiesFile,
                        processId = "relay_audio",
                        clipSection = clipSection,
                    )
                    val compactAudio = LocalAudioExtractor.extractAudioFromFile(appContext, relayRaw, audioWorkDir)
                    if (compactAudio != relayRaw && relayRaw.exists()) relayRaw.delete()
                    compactAudio
                }.onSuccess { audio ->
                    if (!ytAudioWinner.complete(audio)) {
                        runCatching { audio.delete() }
                    } else {
                        appendLog("Audio ready via fast relay (${audio.length() / 1024} KB)")
                    }
                }.onFailure { err ->
                    AppLogger.w(TAG, "Parallel relay audio failed (${err.message}); MP4 fallback will supply audio.")
                    if (ytProducersFailed.incrementAndGet() >= 2 && ytAudioWinner.isActive) {
                        ytAudioWinner.completeExceptionally(err)
                    }
                }
            }
        }

        val phoneMp4Error = AtomicReference<Throwable?>(null)
        val mp4DownloadDeferred = async {
            if (cachedPlayableSource != null) {
                if (needPhoneRelayAudio && ytAudioWinner.isActive) {
                    runCatching {
                        if (cachedPlayableSource.startsWith("content://")) {
                            LocalAudioExtractor.extractAudioForColab(
                                appContext,
                                Uri.parse(cachedPlayableSource),
                                audioWorkDir,
                            ).audioFile
                        } else {
                            LocalAudioExtractor.extractAudioFromFile(
                                appContext,
                                File(cachedPlayableSource),
                                audioWorkDir,
                            )
                        }
                    }.onSuccess { extracted ->
                        if (ytAudioWinner.complete(extracted)) {
                            streamExtractor.cancelProcess("relay_audio")
                        } else {
                            runCatching { extracted.delete() }
                        }
                    }.onFailure { err ->
                        if (ytProducersFailed.incrementAndGet() >= 2 && ytAudioWinner.isActive) {
                            ytAudioWinner.completeExceptionally(err)
                        }
                    }
                }
                return@async null
            }
            appendLog("Downloading <=${maxHeight}p MP4 to phone...")
            streamExtractor.cancelProcess("save_mp4")
            try {
                val downloadedMp4 = streamExtractor.downloadMp4ForSave(
                    url = cleanUrl,
                    outputMp4 = localTempMp4,
                    cookiesFile = settingsRepo.cookiesFile,
                    maxHeight = maxHeight,
                    processId = "save_mp4",
                    clipSection = clipSection,
                    turboMultiStreamEnabled = settings.turboMultiStreamEnabled,
                    nonYoutubeStreamCount = settings.resolvedNonYoutubeStreamCount,
                    autoResumeEnabled = settings.autoResumeEnabled,
                    onRecoveryStatus = { reason ->
                        if (isJobCurrent(jobToken)) {
                            mutateState { it.copy(saveStatusText = reason) }
                        }
                    },
                    onTransferProgress = { tp ->
                        applyTransferProgress(
                            jobToken = jobToken,
                            prefix = "Downloading video",
                            tp = tp,
                            notifTitle = if (_state.value.phase == JobPhase.SAVING_PACK) {
                                "SUBCOLAB — Finishing Video (${tp.percent}%)"
                            } else null,
                        )
                    },
                )
                assertJobCurrent(jobToken)

                if (needPhoneRelayAudio && ytAudioWinner.isActive) {
                    runCatching {
                        LocalAudioExtractor.extractAudioFromFile(appContext, downloadedMp4, audioWorkDir)
                    }.onSuccess { extracted ->
                        if (ytAudioWinner.complete(extracted)) {
                            streamExtractor.cancelProcess("relay_audio")
                            appendLog("Extracted audio from downloaded MP4 (${extracted.length() / 1024} KB)")
                        } else {
                            runCatching { extracted.delete() }
                        }
                    }.onFailure { extractErr ->
                        if (ytProducersFailed.incrementAndGet() >= 2 && ytAudioWinner.isActive) {
                            ytAudioWinner.completeExceptionally(extractErr)
                        }
                    }
                }

                saveCompletedMp4ToPack(
                    mp4File = downloadedMp4,
                    localTempMp4 = localTempMp4,
                    packId = packId,
                    existingPack = existingPack,
                    cleanUrl = cleanUrl,
                    sourceLang = sourceLang,
                    maxHeight = maxHeight,
                    holders = holders,
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Throwable) {
                if (needPhoneRelayAudio && ytProducersFailed.incrementAndGet() >= 2 && ytAudioWinner.isActive) {
                    ytAudioWinner.completeExceptionally(err)
                }
                if (!isYouTube && !settings.useCustomTunnel && !skipWhisperSubtitles && !useGeminiForJob) {
                    phoneMp4Error.set(err)
                    AppLogger.w(TAG, "Phone MP4 download failed for non-YouTube URL (${err.message}); will fall back to Colab MP4 relay if subtitles succeed.")
                    null
                } else {
                    throw err
                }
            }
        }

        if (!skipWhisperSubtitles) {
            var preparedLocalAudio: File? = null
            try {
                preparedLocalAudio = if (needPhoneRelayAudio) {
                    mutateState {
                        it.copy(
                            translationProgressText = if (useGeminiForJob) {
                                "Preparing audio on phone Wi-Fi for Gemini AI..."
                            } else {
                                "Preparing YouTube audio on phone Wi-Fi + warming T4..."
                            },
                        )
                    }
                    if (useGeminiForJob && !isYouTube && settings.processingEngine == ProcessingEngine.AUTO_GEMINI_THEN_COLAB) {
                        runCatching { ytAudioWinner.await() }.getOrNull()
                    } else {
                        ytAudioWinner.await()
                    }
                } else null

                val resolvedTitle = resolvedTitleHint ?: _state.value.titleSlug
                runUnifiedSubtitleTranslation(
                    jobToken = jobToken,
                    cleanUrl = cleanUrl,
                    sourceLang = sourceLang,
                    videoTitleHint = resolvedTitle,
                    initialLocalAudioFile = preparedLocalAudio,
                    prewarmedRuntimeDeferred = prewarmedRuntimeDeferred,
                    allowPhoneRelayFallback = true,
                    skipColabYouTube = isYouTube,
                    options = subtitleOptions.copy(
                        sourceLang = sourceLang,
                        modelId = WhisperModels.normalize(subtitleOptions.modelId),
                    ),
                    silentBackground = false,
                    resumeFromSec = effectiveResumeSec,
                    durationSecHint = estDurationSec,
                )
                onSubtitlesFinished()
            } catch (t: Throwable) {
                streamExtractor.cancelProcess("save_mp4")
                streamExtractor.cancelProcess("relay_audio")
                throw t
            } finally {
                runCatching { preparedLocalAudio?.delete() }
            }
        }

        assertJobCurrent(jobToken)
        if (!mp4DownloadDeferred.isCompleted) {
            val currentPct = _state.value.saveProgressPercent
            mutateState {
                it.copy(
                    phase = JobPhase.SAVING_PACK,
                    statusMessage = "Subtitles done — finishing video download ($currentPct%)...",
                    translationProgressText = if (subtitleManager.origCueCount() > 0) {
                        "${subtitleManager.cueCount()} EN + ${subtitleManager.origCueCount()} orig cues ready"
                    } else {
                        "${subtitleManager.cueCount()} English cues ready"
                    },
                )
            }
            updateNotification(
                "SUBCOLAB — Finishing Video ($currentPct%)",
                "Subtitles ready (${subtitleManager.cueCount()} cues) • Waiting for MP4 download",
                ongoing = true,
            )
        }

        var finalVideoSource = mp4DownloadDeferred.await() ?: cachedPlayableSource
        if (finalVideoSource == null && !isYouTube && !settings.useCustomTunnel) {
            val relayMp4 = runCatching {
                downloadMp4FromColab(
                    jobToken = jobToken,
                    cleanUrl = cleanUrl,
                    maxHeight = maxHeight,
                    destMp4 = localTempMp4,
                )
            }.getOrElse { relayErr ->
                val origMsg = phoneMp4Error.get()?.message
                if (origMsg != null) {
                    throw IllegalStateException("$origMsg (Colab relay also failed: ${relayErr.message})", relayErr)
                }
                throw relayErr
            }
            finalVideoSource = saveCompletedMp4ToPack(
                mp4File = relayMp4,
                localTempMp4 = localTempMp4,
                packId = packId,
                existingPack = existingPack,
                cleanUrl = cleanUrl,
                sourceLang = sourceLang,
                maxHeight = maxHeight,
                holders = holders,
            )
        }
        finalVideoSource
    }

    private suspend fun finalizeCompletedUrlPack(
        jobToken: Long,
        packId: String,
        existingPack: SavedPack?,
        cleanUrl: String,
        sourceLang: String,
        finalVideoSource: String?,
        resolvedFinalVideo: String,
        maxHeight: Int,
        holders: Mp4SaveHolders,
        isWatchNow: Boolean,
        fromExternalShare: Boolean,
        isQueuedJob: Boolean,
        queueId: String?,
    ) {
        mutateState {
            it.copy(
                phase = JobPhase.SAVING_PACK,
                statusMessage = "Saving subtitles to Downloads/SUBCOLAB/...",
                saveStatusText = "Writing ASS subtitles...",
            )
        }

        val slug = _state.value.titleSlug.ifBlank { "SUBCOLAB_Translated_Video" }
        val latestExisting = _state.value.savedPacks.firstOrNull { it.effectiveId == packId } ?: existingPack
        val folder = latestExisting?.effectiveFolder ?: MediaStoreSaver.buildShortFolderName(slug)

        val subBundle = saveSubtitlesToDownloads(
            packId = packId,
            folder = folder,
            titleSlug = slug,
            oldPack = latestExisting,
        )

        val finalPack = (latestExisting ?: SavedPack(
            id = packId,
            titleSlug = slug,
            folderName = folder,
            sourceUrl = cleanUrl,
            sourceLang = sourceLang,
            createdAtMs = System.currentTimeMillis(),
        )).copy(
            titleSlug = slug,
            folderName = folder,
            detectedLang = subBundle.detectedOrigLang,
            cueCount = subBundle.enCueCount,
            origCueCount = subBundle.origCueCount,
            videoResolution = latestExisting?.videoResolution ?: maxHeight,
            mp4DisplayPath = holders.savedMp4Result?.displayPath ?: latestExisting?.mp4DisplayPath,
            mp4UriString = holders.savedMp4Result?.uriString ?: latestExisting?.mp4UriString
                ?: resolvedFinalVideo.takeIf { it.startsWith("content://") },
            srtDisplayPath = subBundle.enSrt?.displayPath ?: subBundle.enAss?.displayPath,
            enSrtUriString = subBundle.enSrt?.uriString,
            enAssUriString = subBundle.enAss?.uriString,
            enVttUriString = subBundle.enVtt?.uriString,
            origSrtDisplayPath = subBundle.origSrt?.displayPath ?: subBundle.origAss?.displayPath,
            origSrtUriString = subBundle.origSrt?.uriString,
            origAssUriString = subBundle.origAss?.uriString,
            origVttUriString = subBundle.origVtt?.uriString,
            internalEnSrtPath = subBundle.internalEnSrtPath,
            internalOrigSrtPath = subBundle.internalOrigSrtPath,
            internalVideoPath = holders.internalVideoFallbackPath ?: latestExisting?.internalVideoPath,
            thumbnailUrl = holders.resolvedThumbUrl ?: latestExisting?.thumbnailUrl,
            thumbnailPath = ThumbnailHelper.thumbPathIfExists(appContext, packId, latestExisting?.thumbnailPath),
            isCancelled = false,
            isError = false,
            errorSummary = null,
            createdAtMs = System.currentTimeMillis(),
        )
        upsertSavedPack(finalPack)
        ensurePackThumbnail(finalPack.effectiveId)

        val shouldPromptOrNotify = promptedReadyForJobToken != jobToken
        promptedReadyForJobToken = jobToken
        val treatAsQueuedOffer = isQueuedJob && queueId != null && !queuedJobAcceptedByUser
        val showDialogInApp = !treatAsQueuedOffer && shouldPromptOrNotify && (!fromExternalShare || SubcolabApp.isAppInForeground)
        val finishedLiveStream = _state.value.isLiveStreaming && finalVideoSource?.startsWith("http") == true

        if (!treatAsQueuedOffer) {
            synchronized(playerMirrorLock) { isPlaybackPinned = false }
            closePinnedPlaybackProxy()
        }

        mutateState {
            it.copy(
                phase = JobPhase.COMPLETED,
                statusMessage = if (finishedLiveStream) {
                    "Live Stream + ${subBundle.enCueCount} EN cues ready (subtitles saved)"
                } else {
                    "Ready — Video & ${subBundle.enCueCount} EN" +
                        (if (subBundle.origCueCount > 0) " + ${subBundle.origCueCount} orig" else "") +
                        " cues saved"
                },
                translationProgressText = if (subBundle.origCueCount > 0) {
                    "${subBundle.enCueCount} EN • ${subBundle.origCueCount} orig cues saved"
                } else {
                    "${subBundle.enCueCount} English cues saved"
                },
                cueCount = subBundle.enCueCount,
                origCueCount = subBundle.origCueCount,
                detectedOrigLang = subBundle.detectedOrigLang,
                liveSrtPath = liveSrtFile.absolutePath,
                liveOrigSrtPath = liveOrigSrtFile.takeIf { f -> f.exists() && f.length() > 0L }?.absolutePath,
                isPlayerReady = !treatAsQueuedOffer,
                isReadyPromptVisible = showDialogInApp,
                isStitching = false,
                chunkDownloadStatus = if (finishedLiveStream) "Live stream • All subtitles ready" else null,
                playableVideoSource = resolvedFinalVideo,
                activePackId = null,
                savePackStatus = SavePackStatus.SAVED,
                saveProgressPercent = 100,
                saveStatusText = if (finishedLiveStream) {
                    "Subtitles saved to Downloads/SUBCOLAB/$folder/ (tap Video in Downloads to save MP4)"
                } else {
                    "Saved to Downloads/SUBCOLAB/$folder/"
                },
                downloadPercent = -1,
                downloadSpeedText = null,
                downloadEtaText = null,
                bannerEventId = newBannerEventId(),
                resumeFromSec = 0.0,
            )
        }
        if (!treatAsQueuedOffer) {
            bumpLiveSrtRevision()
        }
        persistSession(wasCompletedOverride = true)
        AppLogger.i(TAG, "Pack complete: $folder (EN=${subBundle.enCueCount}, Orig=${subBundle.origCueCount}, live=$finishedLiveStream, queued=$treatAsQueuedOffer)")
        if (isQueuedJob && !queuedJobAcceptedByUser && isWatchNow && queueId != null && queueId !in dismissedOfferQueueIds) {
            val offer = ReadyQueuedOffer(
                queueId = queueId,
                packId = packId,
                titleSlug = slug,
                cueCount = subBundle.enCueCount,
                origCueCount = subBundle.origCueCount,
                detectedOrigLang = subBundle.detectedOrigLang,
                isLiveStreaming = finishedLiveStream,
                isComplete = true,
                playableVideoSource = resolvedFinalVideo,
                playableAudioSource = _state.value.playableAudioSource,
                enSrtPath = subBundle.internalEnSrtPath ?: liveSrtFile.absolutePath,
                origSrtPath = subBundle.internalOrigSrtPath ?: liveOrigSrtFile.takeIf { f -> f.exists() && f.length() > 0L }?.absolutePath,
            )
            mutateState { st ->
                val updated = st.readyQueuedOffers.filterNot { it.queueId == queueId } + offer
                st.copy(readyQueuedOffers = updated)
            }
            snapshotFinishedQueuedJobForOffer(queueId)
            queuedReadyNotificationCallback?.invoke(queueId, slug, subBundle.enCueCount, true, finishedLiveStream)
        } else if (treatAsQueuedOffer) {
            updateNotification(
                "SUBCOLAB — Saved ($folder)",
                "Video & ${subBundle.enCueCount} EN cues saved to Downloads/SUBCOLAB/$folder/",
                ongoing = _state.value.queuedJobs.isNotEmpty(),
            )
        } else if (shouldPromptOrNotify) {
            if (isWatchNow && !SubcolabApp.isAppInForeground) {
                val launched = if (settingsRepo.settings.value.autoOpenPlayerOnReady) {
                    launchPlayerFromBackground()
                } else {
                    false
                }
                playerReadyNotificationCallback?.invoke(slug, subBundle.enCueCount, true, finishedLiveStream, !launched)
            } else {
                playerReadyNotificationCallback?.invoke(slug, subBundle.enCueCount, true, finishedLiveStream, false)
            }
        } else {
            updateNotification(
                "SUBCOLAB — Saved ($folder)",
                if (finishedLiveStream) {
                    "All ${subBundle.enCueCount} EN cues saved to Downloads/SUBCOLAB/$folder/"
                } else {
                    "Video & ${subBundle.enCueCount} EN cues saved to Downloads/SUBCOLAB/$folder/"
                },
                ongoing = _state.value.queuedJobs.isNotEmpty(),
            )
        }
    }

    private fun preservePartialSubtitlesOnUrlFailure(
        jobToken: Long,
        packId: String,
        initialSlug: String,
        existingPack: SavedPack?,
        cleanUrl: String,
        sourceLang: String,
        resolvedThumbUrl: String?,
    ) {
        if (subtitleManager.cueCount() <= 0 || !isJobCurrent(jobToken)) return
        val slug = _state.value.titleSlug.ifBlank { initialSlug }
        val latestExisting = _state.value.savedPacks.firstOrNull { it.effectiveId == packId } ?: existingPack
        val folder = latestExisting?.effectiveFolder ?: MediaStoreSaver.buildShortFolderName(slug)
        runCatching {
            val subBundle = saveSubtitlesToDownloads(packId, folder, slug, latestExisting)
            val partialPack = (latestExisting ?: SavedPack(
                id = packId,
                titleSlug = slug,
                folderName = folder,
                sourceUrl = cleanUrl,
                sourceLang = sourceLang,
                createdAtMs = System.currentTimeMillis(),
            )).copy(
                titleSlug = slug,
                folderName = folder,
                detectedLang = subBundle.detectedOrigLang,
                cueCount = subBundle.enCueCount,
                origCueCount = subBundle.origCueCount,
                srtDisplayPath = subBundle.enSrt?.displayPath ?: subBundle.enAss?.displayPath,
                enSrtUriString = subBundle.enSrt?.uriString,
                enAssUriString = subBundle.enAss?.uriString,
                enVttUriString = subBundle.enVtt?.uriString,
                origSrtDisplayPath = subBundle.origSrt?.displayPath ?: subBundle.origAss?.displayPath,
                origSrtUriString = subBundle.origSrt?.uriString,
                origAssUriString = subBundle.origAss?.uriString,
                origVttUriString = subBundle.origVtt?.uriString,
                internalEnSrtPath = subBundle.internalEnSrtPath,
                internalOrigSrtPath = subBundle.internalOrigSrtPath,
                thumbnailUrl = resolvedThumbUrl ?: latestExisting?.thumbnailUrl,
                thumbnailPath = ThumbnailHelper.thumbPathIfExists(appContext, packId, latestExisting?.thumbnailPath),
                isCancelled = false,
                isError = false,
                errorSummary = null,
                createdAtMs = System.currentTimeMillis(),
            )
            upsertSavedPack(partialPack)
            ensurePackThumbnail(partialPack.effectiveId)
        }
    }

    private fun prepareUrlPipelineSession(
        jobToken: Long,
        cleanUrl: String,
        rawUrl: String,
        sourceLang: String,
        workflowMode: WorkflowMode,
        fromExternalShare: Boolean,
        reusePreviousCache: Boolean,
        resumeFromSec: Double,
        subtitleOptions: SubtitleRetranslateOptions,
        maxHeight: Int,
        playlistItemIndex: Int,
        playlistItemTotal: Int,
        clipSection: MediaClipSection? = null,
    ): UrlPipelinePreparation {
        val settings = settingsRepo.settings.value
        val isWatchNow = workflowMode == WorkflowMode.WATCH_NOW
        val isClipped = clipSection != null
        val canReuseSubtitles = false

        val isResuming = !isClipped &&
            resumeFromSec >= 10.0 &&
            subtitleManager.cueCount() > 0 &&
            liveSrtFile.exists()
        val effectiveResumeSec = if (isResuming) resumeFromSec else 0.0

        val existingPack = if (!isClipped) {
            _state.value.savedPacks.firstOrNull { !it.isLocalVideo && it.sourceUrl == cleanUrl }
        } else null
        val packId = existingPack?.effectiveId ?: UUID.randomUUID().toString().take(12)

        val cachedPlayableSource = if (!isClipped) {
            existingPack?.mp4UriString?.takeIf { isVideoSourcePlayable(it) }
                ?: existingPack?.internalVideoPath?.takeIf { File(it).exists() }
        } else null

        if (!canReuseSubtitles && !isResuming) {
            subtitleManager.reset()
            if (liveSrtFile.exists()) liveSrtFile.delete()
            if (liveOrigSrtFile.exists()) liveOrigSrtFile.delete()
            liveSrtFile.writeText("", Charsets.UTF_8)
            resetLiveSrtRevision()
        }

        val initialSlug = existingPack?.titleSlug ?: "SUBCOLAB_Video_${packId.take(4)}"

        val customs = privateStateStore.customModels.value
        val mightUseGeminiUpfront = subtitleEngineRouter != null &&
            !canReuseSubtitles &&
            !settings.useCustomTunnel &&
            SubtitleEngineRouter.shouldUseGeminiForSettings(
                settings = settings,
                apiKey = settingsRepo.getGeminiApiKey(),
                durationSec = 0.0,
                customModels = customs,
                optionsOverride = subtitleOptions,
            )

        assertJobCurrent(jobToken)
        mutateState {
            it.copy(
                phase = if (mightUseGeminiUpfront) JobPhase.EXTRACTING_STREAM else JobPhase.BOOTING_GPU,
                statusMessage = when {
                    canReuseSubtitles && isWatchNow -> "Subtitles cached — opening player..."
                    canReuseSubtitles -> "Subtitles cached — downloading <=${maxHeight}p MP4..."
                    isResuming -> "Resuming from ${(effectiveResumeSec / 60).toInt()}m${(effectiveResumeSec.toInt() % 60)}s..."
                    mightUseGeminiUpfront && isWatchNow -> "Resolving live stream for Gemini AI subtitles..."
                    mightUseGeminiUpfront -> "Downloading <=${maxHeight}p MP4 for Gemini AI subtitles..."
                    isWatchNow -> "Resolving live stream & booting Colab T4 GPU..."
                    else -> "Downloading <=${maxHeight}p MP4 & booting Colab T4 GPU..."
                },
                detailMessage = cleanUrl,
                currentUrl = cleanUrl,
                titleSlug = initialSlug,
                sourceLang = sourceLang,
                detectedOrigLang = if (canReuseSubtitles || isResuming) it.detectedOrigLang else null,
                mode = workflowMode,
                cueCount = if (canReuseSubtitles || isResuming) subtitleManager.cueCount() else 0,
                origCueCount = if (canReuseSubtitles || isResuming) subtitleManager.origCueCount() else 0,
                completedChunks = if (canReuseSubtitles || isResuming) subtitleManager.getCompletedChunks() else emptyList(),
                playableChunks = emptyList(),
                isChunkDownloadComplete = false,
                totalDurationSec = 0.0,
                isStitching = false,
                chunkDownloadStatus = null,
                isPlayerReady = false,
                isReadyPromptVisible = false,
                fromExternalShare = fromExternalShare,
                selectedLocalVideoName = null,
                activePackId = packId,
                activeCoverArtPath = null,
                activeArtist = null,
                activeIsAudioOnly = false,
                translationProgressText = if (canReuseSubtitles) {
                    "Reusing ${subtitleManager.cueCount()} cached cues"
                } else if (isResuming) {
                    "Resuming from ${effectiveResumeSec.toInt()}s (${subtitleManager.cueCount()} cues kept)..."
                } else if (mightUseGeminiUpfront && isWatchNow) {
                    "Resolving smooth live stream + Gemini AI..."
                } else if (mightUseGeminiUpfront) {
                    "Preparing audio for Gemini AI (${subtitleOptions.qualityMode.label})..."
                } else if (isWatchNow) {
                    "Booting T4 GPU & resolving smooth live stream..."
                } else {
                    "Booting T4 GPU & starting full MP4 download..."
                },
                liveSrtPath = liveSrtFile.absolutePath,
                liveOrigSrtPath = liveOrigSrtFile.takeIf { f -> f.exists() && f.length() > 0L }?.absolutePath,
                playableVideoSource = cachedPlayableSource,
                playableAudioSource = null,
                isLiveStreaming = false,
                savePackStatus = if (cachedPlayableSource != null) SavePackStatus.SAVED else if (isWatchNow) SavePackStatus.IDLE else SavePackStatus.SAVING,
                saveProgressPercent = if (cachedPlayableSource != null) 100 else 0,
                saveStatusText = if (cachedPlayableSource != null) "Cached MP4 ready" else if (isWatchNow) "Live stream mode (no video download)" else "Downloading full MP4...",
                downloadPercent = -1,
                downloadSpeedText = null,
                downloadEtaText = null,
                playlistItemIndex = playlistItemIndex,
                playlistItemTotal = playlistItemTotal,
                bannerEventId = null,
                errorMessage = null,
                requiresColabAuth = false,
                logTail = emptyList(),
                resumeFromSec = effectiveResumeSec,
            )
        }
        persistSession(wasCompletedOverride = canReuseSubtitles)
        updateNotification(
            if (isWatchNow) "SUBCOLAB — Live Stream & Translate" else "SUBCOLAB — Downloading & Translating",
            _state.value.statusMessage,
            ongoing = true,
        )

        return UrlPipelinePreparation(
            packId = packId,
            existingPack = existingPack,
            canReuseSubtitles = canReuseSubtitles,
            isResuming = isResuming,
            effectiveResumeSec = effectiveResumeSec,
            initialSlug = initialSlug,
            cachedPlayableSource = cachedPlayableSource,
            resolvedStream = null,
            resolvedTitleHint = null,
            smartSubtitlesApplied = false,
            skipWhisperSubtitles = canReuseSubtitles,
            estDurationSec = ((existingPack?.durationMs ?: 0L) / 1000.0),
            useGeminiForJob = mightUseGeminiUpfront,
        )
    }

    private suspend fun runUrlPipeline(
        jobToken: Long,
        cleanUrl: String,
        rawUrl: String,
        sourceLang: String,
        workflowMode: WorkflowMode,
        fromExternalShare: Boolean,
        reusePreviousCache: Boolean,
        resumeFromSec: Double = 0.0,
        subtitleOptions: SubtitleRetranslateOptions = SubtitleRetranslateOptions(sourceLang = sourceLang),
        isQueuedJob: Boolean = false,
        queueId: String? = null,
        videoMaxHeight: Int = 720,
        audioQualityOverride: AudioQualityPreference? = null,
        playlistGroupName: String? = null,
        playlistSourceUrl: String? = null,
        playlistItemIndex: Int = 0,
        playlistItemTotal: Int = 0,
        clipSection: MediaClipSection? = null,
        targetDestination: com.subcolab.android.model.MediaDownloadDestination? = null,
        targetFolderId: String? = null,
    ) {
        assertJobCurrent(jobToken)
        val clampedHeight = normalizeVideoMaxHeight(videoMaxHeight)
        if (!workflowMode.usesColab) {
            runDirectMediaPipeline(
                jobToken = jobToken,
                cleanUrl = cleanUrl,
                workflowMode = workflowMode,
                fromExternalShare = fromExternalShare,
                videoMaxHeight = clampedHeight,
                audioQualityOverride = audioQualityOverride,
                queueId = queueId,
                playlistGroupName = playlistGroupName,
                playlistSourceUrl = playlistSourceUrl,
                playlistItemIndex = playlistItemIndex,
                playlistItemTotal = playlistItemTotal,
                clipSection = clipSection,
                targetDestination = targetDestination,
                targetFolderId = targetFolderId,
            )
            return
        }

        val settings = settingsRepo.settings.value
        val isYouTube = streamExtractor.isYouTubeUrl(cleanUrl)
        val isWatchNow = workflowMode == WorkflowMode.WATCH_NOW
        val isClipped = clipSection != null
        val prep = prepareUrlPipelineSession(
            jobToken = jobToken,
            cleanUrl = cleanUrl,
            rawUrl = rawUrl,
            sourceLang = sourceLang,
            workflowMode = workflowMode,
            fromExternalShare = fromExternalShare,
            reusePreviousCache = reusePreviousCache,
            resumeFromSec = resumeFromSec,
            subtitleOptions = subtitleOptions,
            maxHeight = clampedHeight,
            playlistItemIndex = playlistItemIndex,
            playlistItemTotal = playlistItemTotal,
            clipSection = clipSection,
        )

        val mp4WorkDir = File(appContext.cacheDir, "dl_mp4_${prep.packId}").apply { mkdirs() }
        val localTempMp4 = File(mp4WorkDir, "subcolab_pack_${prep.packId}.mp4")
        val audioWorkDir = File(appContext.cacheDir, "relay_${prep.packId}").apply { mkdirs() }
        val chunksDir = File(appContext.cacheDir, "chunks_${prep.packId}")
        val holders = Mp4SaveHolders(resolvedThumbUrl = prep.existingPack?.thumbnailUrl)
        var chunksDirScheduledForDeferredDelete = false
        var subtitlesFinishedOk = prep.canReuseSubtitles

        try {
            val customs = privateStateStore.customModels.value
            val selectedAsrId = subtitleOptions.effectiveTranscribeModelId(
                customs,
                includeWhisperJav = settings.whisperJavUnlocked,
            )
            val selectedEffTransId = AiModelCatalog.resolveEffectiveTranslateModelId(
                asrModelId = selectedAsrId,
                requestedTranslateModelId = subtitleOptions.translateModelId,
                customModels = customs,
            )
            val blockGtxTranslation = SubtitleEngineRouter.isStrictUncensoredLocalBlockingGemini(
                settings = settings,
                asrModelId = selectedAsrId,
                translateModelId = selectedEffTransId,
                customModels = customs,
            )
            val supportsStreamingChunks = AiModelCatalog.isFasterWhisperAdapter(selectedAsrId, customs) &&
                selectedEffTransId == AiModelCatalog.BUILT_IN_TRANSLATE_ID

            var prewarmedRuntimeDeferred: Deferred<Result<ColabRuntimeSession>>? =
                if (!prep.canReuseSubtitles && !settings.useCustomTunnel && !prep.useGeminiForJob) {
                    launchPrewarmRuntimeDeferred(jobToken, scope)
                } else null

            val (resolvedStream, resolvedTitleHint, smartSubtitlesApplied) = tryResolveUrlTitleAndSmartSubs(
                jobToken = jobToken,
                cleanUrl = cleanUrl,
                sourceLang = sourceLang,
                isWatchNow = isWatchNow,
                canReuseSubtitles = prep.canReuseSubtitles,
                isResuming = prep.isResuming,
                packId = prep.packId,
                existingPack = prep.existingPack,
                cachedPlayableSource = prep.cachedPlayableSource,
                maxHeight = clampedHeight,
                holders = holders,
                allowLiveAndSmartSubs = !isClipped,
                blockGtxTranslation = blockGtxTranslation,
            )
            val skipWhisperSubtitles = prep.canReuseSubtitles || smartSubtitlesApplied
            val estDurationSec = resolvedStream?.durationSec?.takeIf { it > 0.0 } ?: prep.estDurationSec
            val apiKeyNow = settingsRepo.getGeminiApiKey()
            val useGeminiForJob = subtitleEngineRouter != null &&
                !skipWhisperSubtitles &&
                !settings.useCustomTunnel &&
                SubtitleEngineRouter.shouldUseGeminiForSettings(
                    settings = settings,
                    apiKey = apiKeyNow,
                    durationSec = estDurationSec,
                    customModels = customs,
                    optionsOverride = subtitleOptions,
                )

            if (!useGeminiForJob && prewarmedRuntimeDeferred == null && !skipWhisperSubtitles && !settings.useCustomTunnel) {
                prewarmedRuntimeDeferred = launchPrewarmRuntimeDeferred(jobToken, scope)
            }

            var finalVideoSource: String? = null
            var tryColabChunkStream = false
            var chunkStreamingFallbackNeeded = false

            if (!isClipped && isWatchNow && useGeminiForJob && prep.cachedPlayableSource == null && resolvedStream != null) {
                val liveUrl = tryRunGeminiLiveWatchNow(
                    jobToken = jobToken,
                    cleanUrl = cleanUrl,
                    sourceLang = sourceLang,
                    isYouTube = isYouTube,
                    resolvedStream = resolvedStream,
                    resolvedTitleHint = resolvedTitleHint,
                    audioWorkDir = audioWorkDir,
                    cachedPlayableSource = prep.cachedPlayableSource,
                    subtitleOptions = subtitleOptions,
                    effectiveResumeSec = prep.effectiveResumeSec,
                    estDurationSec = estDurationSec,
                    prewarmedRuntimeDeferred = prewarmedRuntimeDeferred,
                )
                if (liveUrl != null) {
                    subtitlesFinishedOk = true
                    finalVideoSource = liveUrl
                } else if (prewarmedRuntimeDeferred == null && !settings.useCustomTunnel) {
                    prewarmedRuntimeDeferred = launchPrewarmRuntimeDeferred(jobToken, scope)
                }
            }

            if (finalVideoSource == null) {
                val canRunSmoothLive = !isClipped &&
                    isWatchNow &&
                    !skipWhisperSubtitles &&
                    !settings.useCustomTunnel &&
                    prep.cachedPlayableSource == null &&
                    resolvedStream != null &&
                    supportsStreamingChunks

                when {
                    !isClipped && smartSubtitlesApplied && isWatchNow && resolvedStream != null && prep.cachedPlayableSource == null -> {
                        val liveProxy = streamExtractor.createLoopbackProxy(resolvedStream.httpHeaders)
                        replaceLiveStreamProxy(liveProxy)
                        val localLiveVideoUrl = liveProxy.proxiedUrl(resolvedStream.videoUrl)
                        val localLiveAudioUrl = resolvedStream.audioUrl?.takeIf { it.isNotBlank() }?.let { liveProxy.proxiedUrl(it) }
                        mutateState {
                            it.copy(
                                playableVideoSource = localLiveVideoUrl,
                                playableAudioSource = localLiveAudioUrl,
                                isLiveStreaming = true,
                                chunkDownloadStatus = "Live stream ready • Smart Subtitles (0s GPU)",
                                saveStatusText = "Live stream mode (manual subtitles loaded)",
                            )
                        }
                        maybeNotifyPlayerReady(jobToken, isQueuedJob = isQueuedJob, queueId = queueId)
                        subtitlesFinishedOk = true
                        finalVideoSource = localLiveVideoUrl
                    }
                    canRunSmoothLive -> {
                        val outcome = runColabSmoothLiveAudioStream(
                            jobToken = jobToken,
                            packId = prep.packId,
                            sourceLang = sourceLang,
                            isYouTube = isYouTube,
                            resolvedStream = resolvedStream!!,
                            resolvedTitleHint = resolvedTitleHint,
                            audioWorkDir = audioWorkDir,
                            cachedPlayableSource = prep.cachedPlayableSource,
                            subtitleOptions = subtitleOptions,
                            effectiveResumeSec = prep.effectiveResumeSec,
                            prewarmedRuntimeDeferred = prewarmedRuntimeDeferred!!,
                        )
                        if (outcome.handled) {
                            subtitlesFinishedOk = true
                            finalVideoSource = outcome.finalVideoSource
                        } else {
                            tryColabChunkStream = outcome.tryColabChunkStream && supportsStreamingChunks
                            chunkStreamingFallbackNeeded = outcome.needsStandardFallback || !tryColabChunkStream
                        }
                    }
                    !isClipped && isWatchNow && !skipWhisperSubtitles && !settings.useCustomTunnel && prep.cachedPlayableSource == null && !isYouTube && supportsStreamingChunks -> {
                        tryColabChunkStream = true
                    }
                    !smartSubtitlesApplied -> {
                        chunkStreamingFallbackNeeded = true
                    }
                }
            }

            if (tryColabChunkStream) {
                finalVideoSource = runColabAssistedChunkStream(
                    jobToken = jobToken,
                    cleanUrl = cleanUrl,
                    sourceLang = sourceLang,
                    packId = prep.packId,
                    existingPack = prep.existingPack,
                    resolvedTitleHint = resolvedTitleHint,
                    subtitleOptions = subtitleOptions,
                    effectiveResumeSec = prep.effectiveResumeSec,
                    isQueuedJob = isQueuedJob,
                    queueId = queueId,
                    maxHeight = clampedHeight,
                    localTempMp4 = localTempMp4,
                    chunksDir = chunksDir,
                    holders = holders,
                    prewarmedRuntimeDeferred = prewarmedRuntimeDeferred!!,
                )
                subtitlesFinishedOk = true
                chunksDirScheduledForDeferredDelete = true
                scheduleChunksDirCleanup(chunksDir)
            }

            if (chunkStreamingFallbackNeeded) {
                finalVideoSource = runStandardUrlDownloadAndSubtitles(
                    jobToken = jobToken,
                    cleanUrl = cleanUrl,
                    sourceLang = sourceLang,
                    packId = prep.packId,
                    existingPack = prep.existingPack,
                    isYouTube = isYouTube,
                    skipWhisperSubtitles = skipWhisperSubtitles,
                    useGeminiForJob = useGeminiForJob,
                    cachedPlayableSource = prep.cachedPlayableSource,
                    resolvedTitleHint = resolvedTitleHint,
                    subtitleOptions = subtitleOptions,
                    effectiveResumeSec = prep.effectiveResumeSec,
                    estDurationSec = estDurationSec,
                    maxHeight = clampedHeight,
                    localTempMp4 = localTempMp4,
                    audioWorkDir = audioWorkDir,
                    holders = holders,
                    prewarmedRuntimeDeferred = prewarmedRuntimeDeferred,
                    onSubtitlesFinished = { subtitlesFinishedOk = true },
                    clipSection = clipSection,
                )
            }

            val resolvedFinalVideo = finalVideoSource ?: prep.cachedPlayableSource
                ?: error("Downloaded MP4 copy unavailable.")
            assertJobCurrent(jobToken)
            finalizeCompletedUrlPack(
                jobToken = jobToken,
                packId = prep.packId,
                existingPack = prep.existingPack,
                cleanUrl = cleanUrl,
                sourceLang = sourceLang,
                finalVideoSource = finalVideoSource,
                resolvedFinalVideo = resolvedFinalVideo,
                maxHeight = clampedHeight,
                holders = holders,
                isWatchNow = isWatchNow,
                fromExternalShare = fromExternalShare,
                isQueuedJob = isQueuedJob,
                queueId = queueId,
            )
        } catch (ce: CancellationException) {
            chunksDirScheduledForDeferredDelete = true
            runCatching { chunksDir.deleteRecursively() }
            throw ce
        } catch (t: Throwable) {
            if (subtitlesFinishedOk) {
                preservePartialSubtitlesOnUrlFailure(
                    jobToken = jobToken,
                    packId = prep.packId,
                    initialSlug = prep.initialSlug,
                    existingPack = prep.existingPack,
                    cleanUrl = cleanUrl,
                    sourceLang = sourceLang,
                    resolvedThumbUrl = holders.resolvedThumbUrl,
                )
            }
            handlePipelineFailure(
                jobToken = jobToken,
                t = t,
                fromExternalShare = fromExternalShare,
                resumableUrl = cleanUrl,
                resumableMaxHeight = clampedHeight,
                resumableIsAudio = false,
            )
        } finally {
            runCatching { TempCacheSweeper.cleanupPartialDownloadSiblings(localTempMp4, deleteTargetToo = true) }
            runCatching { mp4WorkDir.deleteRecursively() }
            runCatching { audioWorkDir.deleteRecursively() }
            if (!chunksDirScheduledForDeferredDelete && chunksDir.exists()) {
                scheduleChunksDirCleanup(chunksDir)
            }
            if (isJobCurrent(jobToken)) {
                activeJob = null
                startNextQueuedJobIfAny(jobToken, queueId)
            }
        }
    }

    private suspend fun runLocalVideoPipeline(
        jobToken: Long,
        uri: Uri,
        videoUriString: String,
        sourceLang: String,
        qualityMode: SubtitleQualityMode = SubtitleQualityMode.FAST,
        subtitleOptions: SubtitleRetranslateOptions? = null,
    ) {
        assertJobCurrent(jobToken)
        subtitleManager.reset()
        if (liveSrtFile.exists()) liveSrtFile.delete()
        if (liveOrigSrtFile.exists()) liveOrigSrtFile.delete()
        liveSrtFile.writeText("", Charsets.UTF_8)
        resetLiveSrtRevision()

        val settings = settingsRepo.settings.value
        val initialName = LocalAudioExtractor.resolveDisplayName(appContext, uri)
        val initialSlug = LocalAudioExtractor.buildTitleSlug(initialName)
        val existingPack = _state.value.savedPacks.firstOrNull { it.isLocalVideo && it.sourceUrl == videoUriString }
        val packId = existingPack?.effectiveId ?: UUID.randomUUID().toString().take(12)

        mutateState {
            it.copy(
                phase = JobPhase.EXTRACTING_STREAM,
                statusMessage = "Extracting audio from $initialName...",
                detailMessage = initialName,
                currentUrl = videoUriString,
                titleSlug = initialSlug,
                sourceLang = sourceLang,
                detectedOrigLang = null,
                mode = WorkflowMode.LOCAL_VIDEO_SUBTITLES,
                cueCount = 0,
                origCueCount = 0,
                completedChunks = emptyList(),
                isPlayerReady = false,
                isReadyPromptVisible = false,
                fromExternalShare = false,
                selectedLocalVideoName = initialName,
                activePackId = packId,
                activeCoverArtPath = null,
                activeArtist = null,
                activeIsAudioOnly = false,
                translationProgressText = "Preparing audio track from device file...",
                liveSrtPath = liveSrtFile.absolutePath,
                liveOrigSrtPath = null,
                playableVideoSource = videoUriString,
                savePackStatus = SavePackStatus.IDLE,
                saveProgressPercent = 0,
                saveStatusText = null,
                downloadPercent = -1,
                downloadSpeedText = null,
                downloadEtaText = null,
                playlistItemIndex = 0,
                playlistItemTotal = 0,
                bannerEventId = null,
                errorMessage = null,
                requiresColabAuth = false,
                logTail = emptyList(),
            )
        }
        persistSession(wasCompletedOverride = false)
        updateNotification("SUBCOLAB — Local Video", "Extracting audio from $initialName...", ongoing = true)

        val localDir = File(appContext.cacheDir, "local_audio_$packId").apply { mkdirs() }
        var extractedAudioFile: File? = null
        try {
            val probeDurationSec = LocalAudioExtractor.inspectLocalMediaUri(appContext, uri).durationMs / 1000.0
            val extracted = LocalAudioExtractor.extractAudioForColab(
                context = appContext,
                uri = uri,
                workDir = localDir,
                onStatus = { status ->
                    if (!isJobCurrent(jobToken)) return@extractAudioForColab
                    mutateState { it.copy(statusMessage = status, translationProgressText = status) }
                },
            )
            extractedAudioFile = extracted.audioFile
            assertJobCurrent(jobToken)

            mutateState {
                it.copy(titleSlug = extracted.titleSlug)
            }

            val customs = privateStateStore.customModels.value
            val defaultAsr = settings.transcribeModelId.ifBlank {
                AiModelCatalog.normalizeAsrModelId(
                    settings.modelId,
                    customs,
                    includeWhisperJav = settings.whisperJavUnlocked,
                )
            }
            val defaultTrans = AiModelCatalog.normalizeTranslateModelId(settings.translateModelId, customs)
            val resolvedLocalOptions = (subtitleOptions ?: SubtitleRetranslateOptions(
                sourceLang = sourceLang,
                cleanAudio = settings.cleanAudio,
                vocalBoost = settings.defaultVocalBoost,
                includeOriginal = settings.defaultIncludeOriginalSubs,
                modelId = WhisperModels.normalize(settings.modelId),
                beamSize = if (settings.defaultHighPrecisionBeam) 8 else 5,
                initialPrompt = "",
                qualityMode = qualityMode,
                transcribeModelId = defaultAsr,
                translateModelId = defaultTrans,
            )).let { opts ->
                val asr = opts.effectiveTranscribeModelId(
                    customs,
                    includeWhisperJav = settings.whisperJavUnlocked,
                )
                val trans = AiModelCatalog.normalizeTranslateModelId(opts.translateModelId.ifBlank { defaultTrans }, customs)
                opts.copy(
                    sourceLang = sourceLang,
                    modelId = WhisperModels.normalize(AiModelCatalog.toWorkerFasterWhisperArg(asr)),
                    transcribeModelId = asr,
                    translateModelId = trans,
                    qualityMode = qualityMode,
                )
            }

            runUnifiedSubtitleTranslation(
                jobToken = jobToken,
                cleanUrl = "",
                sourceLang = sourceLang,
                videoTitleHint = extracted.displayTitle,
                initialLocalAudioFile = extracted.audioFile,
                prewarmedRuntimeDeferred = null,
                allowPhoneRelayFallback = false,
                skipColabYouTube = false,
                options = resolvedLocalOptions,
                silentBackground = false,
                durationSecHint = probeDurationSec,
            )

            assertJobCurrent(jobToken)
            mutateState {
                it.copy(
                    phase = JobPhase.SAVING_PACK,
                    statusMessage = "Saving subtitles to Downloads/SUBCOLAB/...",
                    savePackStatus = SavePackStatus.SAVING,
                    saveProgressPercent = 80,
                    saveStatusText = "Writing EN + Original ASS subtitles...",
                )
            }

            val slug = _state.value.titleSlug.ifBlank { extracted.titleSlug }
            val folder = existingPack?.effectiveFolder ?: MediaStoreSaver.buildShortFolderName(slug)
            val subBundle = saveSubtitlesToDownloads(packId, folder, slug, existingPack)

            val pack = (existingPack ?: SavedPack(
                id = packId,
                titleSlug = slug,
                folderName = folder,
                sourceUrl = videoUriString,
                sourceLang = sourceLang,
                isLocalVideo = true,
                createdAtMs = System.currentTimeMillis(),
            )).copy(
                titleSlug = slug,
                folderName = folder,
                detectedLang = subBundle.detectedOrigLang,
                cueCount = subBundle.enCueCount,
                origCueCount = subBundle.origCueCount,
                mp4DisplayPath = null,
                mp4UriString = videoUriString,
                srtDisplayPath = subBundle.enSrt?.displayPath ?: subBundle.enAss?.displayPath,
                enSrtUriString = subBundle.enSrt?.uriString,
                enAssUriString = subBundle.enAss?.uriString,
                enVttUriString = subBundle.enVtt?.uriString,
                origSrtDisplayPath = subBundle.origSrt?.displayPath ?: subBundle.origAss?.displayPath,
                origSrtUriString = subBundle.origSrt?.uriString,
                origAssUriString = subBundle.origAss?.uriString,
                origVttUriString = subBundle.origVtt?.uriString,
                internalEnSrtPath = subBundle.internalEnSrtPath,
                internalOrigSrtPath = subBundle.internalOrigSrtPath,
                thumbnailPath = ThumbnailHelper.thumbPathIfExists(appContext, packId, existingPack?.thumbnailPath),
                isCancelled = false,
                isError = false,
                errorSummary = null,
                createdAtMs = System.currentTimeMillis(),
            )
            upsertSavedPack(pack)
            ensurePackThumbnail(pack.effectiveId)

            mutateState {
                it.copy(
                    phase = JobPhase.COMPLETED,
                    statusMessage = "Ready — ${subBundle.enCueCount} EN" +
                        (if (subBundle.origCueCount > 0) " + ${subBundle.origCueCount} orig" else "") +
                        " cues generated",
                    translationProgressText = if (subBundle.origCueCount > 0) {
                        "${subBundle.enCueCount} EN • ${subBundle.origCueCount} orig cues"
                    } else {
                        "${subBundle.enCueCount} English cues"
                    },
                    cueCount = subBundle.enCueCount,
                    origCueCount = subBundle.origCueCount,
                    detectedOrigLang = subBundle.detectedOrigLang,
                    liveSrtPath = liveSrtFile.absolutePath,
                    liveOrigSrtPath = liveOrigSrtFile.takeIf { f -> f.exists() && f.length() > 0L }?.absolutePath,
                    isPlayerReady = true,
                    isReadyPromptVisible = SubcolabApp.isAppInForeground,
                    playableVideoSource = videoUriString,
                    activePackId = null,
                    savePackStatus = SavePackStatus.SAVED,
                    saveProgressPercent = 100,
                    saveStatusText = "Subtitles saved to Downloads/SUBCOLAB/$folder/",
                    downloadPercent = -1,
                    downloadSpeedText = null,
                    downloadEtaText = null,
                    bannerEventId = newBannerEventId(),
                )
            }
            persistSession(wasCompletedOverride = true)
            AppLogger.i(TAG, "Local video subtitle job completed (${subBundle.enCueCount} EN cues)")
            playerReadyNotificationCallback?.invoke(slug, subBundle.enCueCount, true, false, false)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            handlePipelineFailure(jobToken, t, fromExternalShare = false)
        } finally {
            runCatching { extractedAudioFile?.delete() }
            runCatching { localDir.deleteRecursively() }
            if (isJobCurrent(jobToken)) {
                activeJob = null
                startNextQueuedJobIfAny(jobToken, null)
            }
        }
    }

    private suspend fun runPackVideoDownload(
        jobToken: Long,
        pack: SavedPack,
        maxHeight: Int,
    ) {
        val packId = pack.effectiveId
        val folder = pack.effectiveFolder
        val normH = normalizeVideoMaxHeight(maxHeight)
        val heightLabel = formatVideoHeightLabel(normH)
        val mp4WorkDir = File(appContext.cacheDir, "redl_mp4_$packId").apply { mkdirs() }
        val tempMp4 = File(mp4WorkDir, "subcolab_pack_${packId}_redl.mp4")

        mutateState {
            it.copy(
                phase = JobPhase.SAVING_PACK,
                statusMessage = "Downloading $heightLabel MP4 for ${pack.titleSlug.replace('_', ' ')}...",
                activePackId = packId,
                savePackStatus = SavePackStatus.SAVING,
                saveProgressPercent = 0,
                saveStatusText = "Downloading $heightLabel video in background...",
                downloadPercent = -1,
                downloadSpeedText = null,
                downloadEtaText = null,
                playlistItemIndex = 0,
                playlistItemTotal = 0,
                bannerEventId = null,
                errorMessage = null,
                requiresColabAuth = false,
            )
        }
        updateNotification("SUBCOLAB — Downloading $heightLabel Video", pack.titleSlug.replace('_', ' '), ongoing = true)

        try {
            streamExtractor.cancelProcess("save_mp4")
            val isYt = streamExtractor.isYouTubeUrl(pack.sourceUrl)
            val dlSettings = settingsRepo.settings.value
            val useTunnel = dlSettings.useCustomTunnel
            val file = try {
                streamExtractor.downloadMp4ForSave(
                    url = pack.sourceUrl,
                    outputMp4 = tempMp4,
                    cookiesFile = settingsRepo.cookiesFile,
                    maxHeight = normH,
                    processId = "save_mp4",
                    turboMultiStreamEnabled = dlSettings.turboMultiStreamEnabled,
                    nonYoutubeStreamCount = dlSettings.resolvedNonYoutubeStreamCount,
                    autoResumeEnabled = dlSettings.autoResumeEnabled,
                    onRecoveryStatus = { reason ->
                        if (isJobCurrent(jobToken)) {
                            mutateState { it.copy(saveStatusText = reason) }
                        }
                    },
                    onTransferProgress = { tp ->
                        applyTransferProgress(
                            jobToken = jobToken,
                            prefix = "Downloading $heightLabel MP4",
                            tp = tp,
                        )
                    },
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (phoneErr: Throwable) {
                if (!isYt && !useTunnel) {
                    AppLogger.w(TAG, "Pack MP4 download failed on phone (${phoneErr.message}); retrying via Colab relay.")
                    try {
                        downloadMp4FromColab(jobToken, pack.sourceUrl, maxHeight, tempMp4)
                    } catch (colabErr: Throwable) {
                        val resEx = findResumableException(phoneErr)
                        if (resEx != null) {
                            throw ResumableDownloadException(
                                partialOutputPath = resEx.partialOutputPath,
                                lastProgressPercent = resEx.lastProgressPercent,
                                message = colabErr.message ?: resEx.message ?: "Download failed",
                                cause = colabErr,
                            )
                        }
                        throw colabErr
                    }
                } else {
                    throw phoneErr
                }
            }
            assertJobCurrent(jobToken)

            MediaStoreSaver.deleteSavedEntry(appContext, pack.mp4UriString, pack.mp4DisplayPath)
            pack.internalVideoPath?.let { runCatching { File(it).delete() } }

            val savedMp4 = MediaStoreSaver.saveBinaryFile(
                appContext, file, "${folder}.mp4", "video/mp4", subfolder = folder,
            )
            var fallbackPath: String? = null
            if (savedMp4?.uriString == null) {
                val dest = File(packDir(packId), "video.mp4")
                file.copyTo(dest, overwrite = true)
                fallbackPath = dest.absolutePath
            }
            file.delete()

            val thumbPath = ThumbnailHelper.resolveOrCreateThumbnail(
                context = appContext,
                packId = packId,
                storedPath = pack.thumbnailPath,
                thumbnailUrl = pack.thumbnailUrl,
                sourceUrl = pack.sourceUrl,
                mp4UriString = savedMp4?.uriString,
                internalVideoPath = fallbackPath,
            )
            val updated = pack.copy(
                mp4DisplayPath = savedMp4?.displayPath,
                mp4UriString = savedMp4?.uriString,
                internalVideoPath = fallbackPath,
                videoResolution = normH,
                thumbnailPath = thumbPath ?: pack.thumbnailPath,
                isCancelled = false,
                isError = false,
                errorSummary = null,
                failedDownloadUrl = null,
                failedOutputPath = null,
                failedFormatId = null,
                failedProgressPercent = -1,
            )
            upsertSavedPack(updated)
            resumableDirCleanup(packId)

            mutateState {
                it.copy(
                    phase = JobPhase.COMPLETED,
                    statusMessage = "Downloaded ${maxHeight}p MP4 to Downloads/SUBCOLAB/$folder/",
                    activePackId = null,
                    savePackStatus = SavePackStatus.SAVED,
                    saveProgressPercent = 100,
                    saveStatusText = "Video saved ($maxHeight p)",
                    downloadPercent = -1,
                    downloadSpeedText = null,
                    downloadEtaText = null,
                    bannerEventId = newBannerEventId(),
                    playableVideoSource = savedMp4?.uriString ?: fallbackPath ?: it.playableVideoSource,
                )
            }
            persistSession(wasCompletedOverride = true)
            updateNotification(
                "SUBCOLAB — ${maxHeight}p Video Ready",
                "${pack.titleSlug.replace('_', ' ')} saved to Downloads/SUBCOLAB/$folder/",
                ongoing = false,
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            handlePipelineFailure(
                jobToken = jobToken,
                t = t,
                fromExternalShare = false,
                resumableUrl = pack.sourceUrl,
                resumableMaxHeight = maxHeight,
                resumableIsAudio = false,
            )
        } finally {
            runCatching { TempCacheSweeper.cleanupPartialDownloadSiblings(tempMp4, deleteTargetToo = true) }
            runCatching { mp4WorkDir.deleteRecursively() }
            if (isJobCurrent(jobToken)) {
                activeJob = null
                startNextQueuedJobIfAny(jobToken, null)
            }
        }
    }

    private fun resolveUniqueStemAndFolderForNewPack(
        desiredStem: String,
        desiredFolder: String,
        isMusic: Boolean,
    ): Pair<String, String> {
        val packs = _state.value.savedPacks
        val existingStems = packs.mapTo(HashSet()) { MediaStoreSaver.sanitizeFileStem(it.displayName) }
        val existingFolders = packs.mapTo(HashSet()) { it.effectiveFolder }
        return MediaStoreSaver.resolveUniqueStemAndFolder(
            context = appContext,
            desiredStem = desiredStem,
            desiredFolder = desiredFolder,
            isMusic = isMusic,
            existingStems = existingStems,
            existingFolders = existingFolders,
        )
    }

    private data class DirectManualSubResult(
        val isEnglish: Boolean = true,
        val cueCount: Int = 0,
        val langCode: String = "en",
        val srtResult: SavedMediaResult? = null,
        val assResult: SavedMediaResult? = null,
        val vttResult: SavedMediaResult? = null,
        val internalSrtPath: String? = null,
        val internalLyricsPath: String? = null,
    )

    private suspend fun fetchDirectManualSubtitlesOrLyrics(
        packId: String,
        folder: String,
        fileStem: String,
        cleanTitle: String,
        inspected: InspectedMediaFormats?,
        forAudioLyricsOnly: Boolean,
        overwriteExisting: Boolean,
    ): DirectManualSubResult? {
        val manualSubs = inspected?.manualSubtitles.orEmpty()
        if (manualSubs.isEmpty()) return null

        val preferred = manualSubs.firstOrNull {
            it.lang.equals("en", ignoreCase = true) || it.lang.lowercase().startsWith("en-") || it.lang.lowercase().startsWith("en_")
        } ?: manualSubs.first()

        val rawText = runCatching {
            streamExtractor.downloadTextUrl(preferred.url, inspected?.httpHeaders.orEmpty())
        }.getOrNull() ?: return null

        val cues = SubtitleManager.parseVttOrSrtToCues(rawText)
        if (cues.isEmpty()) return null

        val srtContent = SubtitleManager.buildSrtContentFromCues(cues)
        if (srtContent.isBlank()) return null

        val pDir = packDir(packId)
        val langLower = preferred.lang.lowercase().ifBlank { "en" }
        val isEn = langLower == "en" || langLower.startsWith("en-") || langLower.startsWith("en_")

        if (forAudioLyricsOnly) {
            val lyricsFile = File(pDir, "lyrics.srt")
            lyricsFile.writeText(srtContent, Charsets.UTF_8)
            return DirectManualSubResult(
                isEnglish = isEn,
                cueCount = cues.size,
                langCode = langLower,
                internalLyricsPath = lyricsFile.absolutePath,
            )
        }

        val s = settingsRepo.settings.value
        val assStyle = AssSubtitleStyle.fromAppSettings(
            subtitleFontSize = s.subtitleFontSize,
            subtitleBorderSize = s.subtitleBorderSize,
            subtitleBoxEnabled = s.subtitleBoxEnabled,
        )
        val assContent = SubtitleManager.buildAssContentFromCues(cues, cleanTitle, assStyle)
        val codeTag = if (isEn) "en" else langLower.replace(Regex("[^a-z0-9_-]"), "_").ifBlank { "orig" }

        val internalFile = File(pDir, if (isEn) "sub_en.srt" else "sub_orig.srt")
        internalFile.writeText(srtContent, Charsets.UTF_8)

        val savedAss = MediaStoreSaver.saveTextFile(
            appContext, "${fileStem}.${codeTag}.ass", "text/plain", assContent,
            subfolder = folder, overwriteExisting = overwriteExisting,
        )
        return DirectManualSubResult(
            isEnglish = isEn,
            cueCount = cues.size,
            langCode = codeTag,
            srtResult = null,
            assResult = savedAss,
            vttResult = null,
            internalSrtPath = internalFile.absolutePath,
        )
    }

    /**
     * Direct phone-network Video Only (with audio) or Audio Only (music track + embedded cover art & tags)
     * pipeline. Never wakes, boots, or routes data through Google Colab. Also saves existing manual
     * subtitles/lyrics when available on the phone network without invoking Whisper/Colab.
     */
    private suspend fun runDirectMediaPipeline(
        jobToken: Long,
        cleanUrl: String,
        workflowMode: WorkflowMode,
        fromExternalShare: Boolean,
        videoMaxHeight: Int,
        audioQualityOverride: AudioQualityPreference? = null,
        queueId: String?,
        playlistGroupName: String? = null,
        playlistSourceUrl: String? = null,
        playlistItemIndex: Int = 0,
        playlistItemTotal: Int = 0,
        clipSection: MediaClipSection? = null,
        targetDestination: com.subcolab.android.model.MediaDownloadDestination? = null,
        targetFolderId: String? = null,
    ) {
        assertJobCurrent(jobToken)
        val isAudioOnly = workflowMode == WorkflowMode.DIRECT_AUDIO_ONLY
        val existingPack = if (clipSection == null) {
            _state.value.savedPacks.firstOrNull { !it.isLocalVideo && it.sourceUrl == cleanUrl }
        } else null
        val packId = existingPack?.effectiveId ?: UUID.randomUUID().toString().take(12)
        val initialSlug = existingPack?.titleSlug ?: "SUBCOLAB_Media_${packId.take(4)}"

        mutateState {
            it.copy(
                phase = JobPhase.EXTRACTING_STREAM,
                statusMessage = if (isAudioOnly) {
                    "Fetching track metadata on phone network..."
                } else {
                    "Inspecting video formats on phone network..."
                },
                detailMessage = cleanUrl,
                currentUrl = cleanUrl,
                titleSlug = initialSlug,
                mode = workflowMode,
                isPlayerReady = false,
                isReadyPromptVisible = false,
                fromExternalShare = fromExternalShare,
                selectedLocalVideoName = null,
                activePackId = packId,
                activeCoverArtPath = null,
                activeArtist = null,
                activeIsAudioOnly = false,
                translationProgressText = "Phone network only (no Colab)",
                playableAudioSource = null,
                isLiveStreaming = false,
                playableChunks = emptyList(),
                isStitching = false,
                isChunkDownloadComplete = false,
                chunkDownloadStatus = null,
                savePackStatus = SavePackStatus.SAVING,
                saveProgressPercent = 0,
                saveStatusText = if (isAudioOnly) {
                    "Checking audio track metadata..."
                } else {
                    "Checking ${if (videoMaxHeight <= 0) "Best quality" else "<=${videoMaxHeight}p"} streams..."
                },
                downloadPercent = -1,
                downloadSpeedText = null,
                downloadEtaText = null,
                playlistItemIndex = playlistItemIndex,
                playlistItemTotal = playlistItemTotal,
                bannerEventId = null,
                errorMessage = null,
                requiresColabAuth = false,
                logTail = emptyList(),
            )
        }
        updateNotification(
            if (isAudioOnly) "SUBCOLAB — Downloading Music Track" else "SUBCOLAB — Downloading Video",
            "Fetching metadata on phone network...",
            ongoing = true,
        )

        val workDir = File(appContext.cacheDir, "direct_${workflowMode.name.lowercase()}_$packId").apply { mkdirs() }
        try {
            val inspected: InspectedMediaFormats? = runCatching {
                streamExtractor.inspectMediaFormats(
                    url = cleanUrl,
                    cookiesFile = settingsRepo.cookiesFile,
                    processId = "inspect_formats",
                )
            }.getOrNull()
            assertJobCurrent(jobToken)

            val rawTitle = inspected?.title?.takeIf { it.isNotBlank() }
                ?: runCatching { streamExtractor.fetchTitleHint(cleanUrl, settingsRepo.cookiesFile) }.getOrNull()
                ?: existingPack?.takeUnless { it.isCancelled || it.isError }?.displayName
                ?: initialSlug
            val strippedTitle = rawTitle
                .replace(Regex("\\s*-\\s*(YouTube|Dailymotion|Bilibili)$", RegexOption.IGNORE_CASE), "")
                .trim()
                .ifBlank { initialSlug }
            val rawCleanTitle = runCatching {
                streamExtractor.resolveBilingualTitle(strippedTitle)
            }.getOrDefault(strippedTitle).ifBlank { initialSlug }
            val desiredSlug = LocalAudioExtractor.buildTitleSlug(rawCleanTitle)
            val desiredFolder = MediaStoreSaver.buildShortFolderName(desiredSlug)
            val desiredStem = MediaStoreSaver.sanitizeFileStem(rawCleanTitle)

            val reuseOldNaming = existingPack != null &&
                !existingPack.isCancelled &&
                !existingPack.isError &&
                !existingPack.titleSlug.startsWith("SUBCOLAB_")

            val (fileStem, folder) = if (isAudioOnly) {
                val existingAudioStems = _state.value.savedPacks
                    .filter { it.hasAudioTrack && it.effectiveId != packId }
                    .mapTo(HashSet()) { MediaStoreSaver.sanitizeFileStem(it.displayName) }
                val stem = if (reuseOldNaming) {
                    MediaStoreSaver.sanitizeFileStem(existingPack!!.displayName)
                } else {
                    MediaStoreSaver.resolveUniqueAudioStem(appContext, desiredStem, existingAudioStems)
                }
                stem to "" // Always save Music tracks flat directly in Music/SUBCOLAB/
            } else if (reuseOldNaming) {
                MediaStoreSaver.sanitizeFileStem(existingPack!!.displayName) to existingPack.effectiveFolder
            } else {
                resolveUniqueStemAndFolderForNewPack(
                    desiredStem = desiredStem,
                    desiredFolder = desiredFolder,
                    isMusic = false,
                )
            }
            val cleanTitle = if (!reuseOldNaming && fileStem != desiredStem) fileStem else rawCleanTitle
            val resolvedSlug = existingPack?.takeIf { reuseOldNaming }?.titleSlug
                ?: if (fileStem != desiredStem) LocalAudioExtractor.buildTitleSlug(fileStem) else desiredSlug

            val artist = inspected?.artist ?: existingPack?.artist
            val album = inspected?.album ?: existingPack?.album ?: "SUBCOLAB"
            val uploadYear = inspected?.uploadYear ?: existingPack?.uploadYear
            val uploadDate = inspected?.uploadDate ?: existingPack?.uploadDate
            val durationMs = ((inspected?.durationSec ?: 0.0) * 1000.0).toLong()
                .takeIf { it > 0L } ?: (existingPack?.durationMs ?: 0L)
            val thumbUrl = inspected?.thumbnailUrl ?: existingPack?.thumbnailUrl
            val availableHeights = inspected?.videoHeights?.ifEmpty { null }
                ?: existingPack?.availableVideoHeights.orEmpty()

            mutateState {
                it.copy(
                    titleSlug = resolvedSlug,
                    detailMessage = cleanTitle,
                    activeArtist = artist,
                )
            }

            if (isAudioOnly) {
                executeDirectAudioSave(
                    jobToken = jobToken,
                    cleanUrl = cleanUrl,
                    packId = packId,
                    resolvedSlug = resolvedSlug,
                    folder = "",
                    fileStem = fileStem,
                    cleanTitle = cleanTitle,
                    artist = artist,
                    album = album,
                    uploadYear = uploadYear,
                    uploadDate = uploadDate,
                    durationMs = durationMs,
                    thumbUrl = thumbUrl,
                    inspected = inspected,
                    availableHeights = availableHeights,
                    existingPack = existingPack,
                    workDir = workDir,
                    preferredFormatId = null,
                    audioQualityOverride = audioQualityOverride,
                    playlistGroupName = playlistGroupName,
                    playlistSourceUrl = playlistSourceUrl,
                    clipSection = clipSection,
                    targetDestination = targetDestination,
                    targetFolderId = targetFolderId,
                )
            } else {
                val targetH = normalizeVideoMaxHeight(videoMaxHeight)
                val heightLabel = formatVideoHeightLabel(targetH)
                val tempMp4 = File(workDir, "direct_video.mp4")
                mutateState {
                    it.copy(
                        phase = JobPhase.SAVING_PACK,
                        statusMessage = "Downloading $heightLabel MP4 (with audio)...",
                        saveStatusText = "Downloading $heightLabel MP4 on phone network...",
                    )
                }
                updateNotification(
                    "SUBCOLAB — Downloading $heightLabel Video",
                    cleanTitle,
                    ongoing = true,
                )

                val dlSettings = settingsRepo.settings.value
                val downloadedMp4 = streamExtractor.downloadMp4ForSave(
                    url = cleanUrl,
                    outputMp4 = tempMp4,
                    cookiesFile = settingsRepo.cookiesFile,
                    maxHeight = targetH,
                    processId = "save_mp4",
                    clipSection = clipSection,
                    turboMultiStreamEnabled = dlSettings.turboMultiStreamEnabled,
                    nonYoutubeStreamCount = dlSettings.resolvedNonYoutubeStreamCount,
                    autoResumeEnabled = dlSettings.autoResumeEnabled,
                    onRecoveryStatus = { reason ->
                        if (isJobCurrent(jobToken)) {
                            mutateState { it.copy(saveStatusText = reason) }
                        }
                    },
                    onTransferProgress = { tp ->
                        applyTransferProgress(
                            jobToken = jobToken,
                            prefix = "Downloading $heightLabel MP4",
                            tp = tp,
                        )
                    },
                )
                assertJobCurrent(jobToken)

                val thumbPath = ThumbnailHelper.resolveOrCreateThumbnail(
                    context = appContext,
                    packId = packId,
                    storedPath = existingPack?.thumbnailPath,
                    thumbnailUrl = thumbUrl,
                    sourceUrl = cleanUrl,
                    internalVideoPath = downloadedMp4.absolutePath,
                )

                existingPack?.let { old ->
                    MediaStoreSaver.deleteSavedEntry(appContext, old.mp4UriString, old.mp4DisplayPath)
                    old.internalVideoPath?.let { runCatching { File(it).delete() } }
                }

                val savedMp4 = MediaStoreSaver.saveBinaryFile(
                    context = appContext,
                    sourceFile = downloadedMp4,
                    targetFileName = "$fileStem.mp4",
                    mimeType = "video/mp4",
                    subfolder = folder,
                    overwriteExisting = (existingPack != null),
                )
                var fallbackPath: String? = null
                if (savedMp4?.uriString == null) {
                    val dest = File(packDir(packId), "video.mp4")
                    downloadedMp4.copyTo(dest, overwrite = true)
                    fallbackPath = dest.absolutePath
                }

                val playableVideo = savedMp4?.uriString ?: fallbackPath
                    ?: error("Saved MP4 path unavailable.")

                // Download existing subtitles if available (non-translation case, zero Colab)
                val directSub = runCatching {
                    fetchDirectManualSubtitlesOrLyrics(
                        packId = packId,
                        folder = folder,
                        fileStem = fileStem,
                        cleanTitle = cleanTitle,
                        inspected = inspected,
                        forAudioLyricsOnly = false,
                        overwriteExisting = (existingPack != null),
                    )
                }.getOrNull()

                val savedHeight = if (targetH > 0) targetH else (availableHeights.maxOrNull() ?: 0)
                val savedHeightLabel = formatVideoHeightLabel(savedHeight)

                val updatedPack = (existingPack ?: SavedPack(
                    id = packId,
                    titleSlug = resolvedSlug,
                    folderName = folder,
                    sourceUrl = cleanUrl,
                    sourceLang = "auto",
                    createdAtMs = System.currentTimeMillis(),
                )).copy(
                    titleSlug = resolvedSlug,
                    folderName = folder,
                    mp4DisplayPath = savedMp4?.displayPath,
                    mp4UriString = savedMp4?.uriString,
                    internalVideoPath = fallbackPath,
                    videoResolution = savedHeight,
                    artist = artist,
                    album = album,
                    uploadYear = uploadYear,
                    uploadDate = uploadDate,
                    durationMs = durationMs,
                    availableAudioFormats = emptyList(),
                    availableVideoHeights = availableHeights,
                    thumbnailUrl = thumbUrl,
                    thumbnailPath = thumbPath ?: existingPack?.thumbnailPath,
                    cueCount = if (directSub?.isEnglish == true) directSub.cueCount else (existingPack?.cueCount ?: 0),
                    origCueCount = if (directSub != null && !directSub.isEnglish) directSub.cueCount else (existingPack?.origCueCount ?: 0),
                    detectedLang = directSub?.langCode ?: existingPack?.detectedLang,
                    srtDisplayPath = if (directSub?.isEnglish == true) {
                        directSub.srtResult?.displayPath ?: directSub.assResult?.displayPath
                    } else existingPack?.srtDisplayPath,
                    enSrtUriString = if (directSub?.isEnglish == true) directSub.srtResult?.uriString else existingPack?.enSrtUriString,
                    enAssUriString = if (directSub?.isEnglish == true) directSub.assResult?.uriString else existingPack?.enAssUriString,
                    enVttUriString = if (directSub?.isEnglish == true) directSub.vttResult?.uriString else existingPack?.enVttUriString,
                    origSrtDisplayPath = if (directSub != null && !directSub.isEnglish) {
                        directSub.srtResult?.displayPath ?: directSub.assResult?.displayPath
                    } else existingPack?.origSrtDisplayPath,
                    origSrtUriString = if (directSub != null && !directSub.isEnglish) directSub.srtResult?.uriString else existingPack?.origSrtUriString,
                    origAssUriString = if (directSub != null && !directSub.isEnglish) directSub.assResult?.uriString else existingPack?.origAssUriString,
                    origVttUriString = if (directSub != null && !directSub.isEnglish) directSub.vttResult?.uriString else existingPack?.origVttUriString,
                    internalEnSrtPath = if (directSub?.isEnglish == true) directSub.internalSrtPath else existingPack?.internalEnSrtPath,
                    internalOrigSrtPath = if (directSub != null && !directSub.isEnglish) directSub.internalSrtPath else existingPack?.internalOrigSrtPath,
                    isCancelled = false,
                    isError = false,
                    errorSummary = null,
                    failedDownloadUrl = null,
                    failedOutputPath = null,
                    failedFormatId = null,
                    failedProgressPercent = -1,
                    createdAtMs = System.currentTimeMillis(),
                )
                upsertSavedPack(updatedPack)
                val resolvedVideoDest = com.subcolab.android.model.DownloadDestinationRouter.resolveVideoDestination(targetDestination)
                val targetVideoTab = if (resolvedVideoDest == com.subcolab.android.model.MediaDownloadDestination.PODCASTS) {
                    com.subcolab.android.model.MoveDestinationTab.PODCASTS
                } else {
                    com.subcolab.android.model.MoveDestinationTab.VIDEOS
                }
                if (targetVideoTab == com.subcolab.android.model.MoveDestinationTab.PODCASTS || !targetFolderId.isNullOrBlank()) {
                    privateStateStore.moveVideoPackToDestination(
                        packId = packId,
                        targetTab = targetVideoTab,
                        targetFolderId = targetFolderId,
                    )
                }
                resumableDirCleanup(packId)

                val subBadge = if (directSub != null) " + ${directSub.cueCount} ${directSub.langCode.uppercase()} subs" else ""
                mutateState {
                    it.copy(
                        phase = JobPhase.COMPLETED,
                        statusMessage = "Saved $savedHeightLabel Video$subBadge to Downloads/SUBCOLAB/$folder/",
                        translationProgressText = "Phone network • $savedHeightLabel MP4$subBadge",
                        activePackId = null,
                        savePackStatus = SavePackStatus.SAVED,
                        saveProgressPercent = 100,
                        saveStatusText = "Saved to Downloads/SUBCOLAB/$folder/",
                        downloadPercent = -1,
                        downloadSpeedText = null,
                        downloadEtaText = null,
                        bannerEventId = newBannerEventId(),
                        playableVideoSource = playableVideo,
                        cueCount = updatedPack.cueCount,
                        origCueCount = updatedPack.origCueCount,
                        liveSrtPath = updatedPack.internalEnSrtPath,
                        liveOrigSrtPath = updatedPack.internalOrigSrtPath,
                        isPlayerReady = true,
                        isReadyPromptVisible = false,
                    )
                }
                persistSession(wasCompletedOverride = true)
                updateNotification(
                    "SUBCOLAB — $savedHeightLabel Video Saved",
                    "$cleanTitle saved to Downloads/SUBCOLAB/$folder/",
                    ongoing = _state.value.queuedJobs.isNotEmpty(),
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            handlePipelineFailure(
                jobToken = jobToken,
                t = t,
                fromExternalShare = fromExternalShare,
                resumableUrl = cleanUrl,
                resumableMaxHeight = normalizeVideoMaxHeight(videoMaxHeight),
                resumableIsAudio = isAudioOnly,
            )
        } finally {
            runCatching { workDir.deleteRecursively() }
            if (isJobCurrent(jobToken)) {
                activeJob = null
                startNextQueuedJobIfAny(jobToken, queueId)
            }
        }
    }

    private suspend fun runDirectPackAudioDownload(
        jobToken: Long,
        pack: SavedPack,
        preferredFormatId: String?,
    ) {
        val packId = pack.effectiveId
        val folder = if (pack.hasVideo) pack.effectiveFolder else ""
        val workDir = File(appContext.cacheDir, "pack_audio_$packId").apply { mkdirs() }

        mutateState {
            it.copy(
                phase = JobPhase.SAVING_PACK,
                statusMessage = "Downloading music track for ${pack.displayName}...",
                activePackId = packId,
                savePackStatus = SavePackStatus.SAVING,
                saveProgressPercent = 0,
                saveStatusText = "Fetching track metadata on phone network...",
                errorMessage = null,
                requiresColabAuth = false,
            )
        }
        updateNotification("SUBCOLAB — Downloading Audio", pack.displayName, ongoing = true)

        try {
            val inspected = if (pack.thumbnailUrl.isNullOrBlank()) {
                runCatching {
                    streamExtractor.inspectMediaFormats(
                        url = pack.sourceUrl,
                        cookiesFile = settingsRepo.cookiesFile,
                        processId = "inspect_formats",
                    )
                }.getOrNull()
            } else null
            assertJobCurrent(jobToken)

            val fileStem = MediaStoreSaver.sanitizeFileStem(pack.displayName)
            val cleanTitle = pack.displayName
            val artist = pack.artist ?: inspected?.artist
            val album = pack.album ?: inspected?.album ?: "SUBCOLAB"
            val uploadYear = pack.uploadYear ?: inspected?.uploadYear
            val uploadDate = pack.uploadDate ?: inspected?.uploadDate
            val durationMs = ((inspected?.durationSec ?: 0.0) * 1000.0).toLong()
                .takeIf { it > 0L } ?: pack.durationMs
            val thumbUrl = pack.thumbnailUrl ?: inspected?.thumbnailUrl
            val availableHeights = pack.availableVideoHeights.ifEmpty { inspected?.videoHeights.orEmpty() }

            executeDirectAudioSave(
                jobToken = jobToken,
                cleanUrl = pack.sourceUrl,
                packId = packId,
                resolvedSlug = pack.titleSlug,
                folder = folder,
                fileStem = fileStem,
                cleanTitle = cleanTitle,
                artist = artist,
                album = album,
                uploadYear = uploadYear,
                uploadDate = uploadDate,
                durationMs = durationMs,
                thumbUrl = thumbUrl,
                inspected = inspected,
                availableHeights = availableHeights,
                existingPack = pack,
                workDir = workDir,
                preferredFormatId = preferredFormatId,
                playlistGroupName = pack.playlistGroupName,
                playlistSourceUrl = pack.playlistSourceUrl,
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            handlePipelineFailure(
                jobToken = jobToken,
                t = t,
                fromExternalShare = false,
                resumableUrl = pack.sourceUrl,
                resumableMaxHeight = pack.videoResolution,
                resumableIsAudio = true,
                resumableFormatId = preferredFormatId,
            )
        } finally {
            runCatching { workDir.deleteRecursively() }
            if (isJobCurrent(jobToken)) {
                activeJob = null
                startNextQueuedJobIfAny(jobToken, null)
            }
        }
    }

    private suspend fun executeDirectAudioSave(
        jobToken: Long,
        cleanUrl: String,
        packId: String,
        resolvedSlug: String,
        folder: String,
        fileStem: String,
        cleanTitle: String,
        artist: String?,
        album: String?,
        uploadYear: String?,
        durationMs: Long,
        thumbUrl: String?,
        inspected: InspectedMediaFormats?,
        availableHeights: List<Int>,
        existingPack: SavedPack?,
        workDir: File,
        preferredFormatId: String?,
        playlistGroupName: String? = null,
        playlistSourceUrl: String? = null,
        clipSection: MediaClipSection? = null,
        preserveExistingPart: Boolean = false,
        audioQualityOverride: AudioQualityPreference? = null,
        uploadDate: String? = null,
        targetDestination: com.subcolab.android.model.MediaDownloadDestination? = null,
        targetFolderId: String? = null,
    ) {
        val dlSettings = settingsRepo.settings.value
        val audioPref = audioQualityOverride ?: dlSettings.audioQualityPreference
        val qualityBadge = when {
            !preferredFormatId.isNullOrBlank() -> "Format $preferredFormatId"
            audioPref == AudioQualityPreference.BEST_OPUS -> "Best Opus"
            audioPref == AudioQualityPreference.BEST_MP3 -> "Best MP3 (320k)"
            else -> "Best Audio"
        }

        mutateState {
            it.copy(
                phase = JobPhase.SAVING_PACK,
                statusMessage = "Downloading $qualityBadge (phone network)...",
                savePackStatus = SavePackStatus.SAVING,
                saveProgressPercent = 5,
                saveStatusText = "Downloading $qualityBadge...",
                translationProgressText = "Phone network • $qualityBadge",
            )
        }
        updateNotification("SUBCOLAB — Downloading Audio", "$cleanTitle ($qualityBadge)", ongoing = true)

        streamExtractor.cancelProcess("save_audio")
        val rawAudio = streamExtractor.downloadAudioTrack(
            url = cleanUrl,
            outputDir = workDir,
            cookiesFile = settingsRepo.cookiesFile,
            qualityPreference = audioPref,
            preferredFormatId = preferredFormatId,
            processId = "save_audio",
            clipSection = clipSection,
            turboMultiStreamEnabled = dlSettings.turboMultiStreamEnabled,
            nonYoutubeStreamCount = dlSettings.resolvedNonYoutubeStreamCount,
            autoResumeEnabled = dlSettings.autoResumeEnabled,
            preserveExistingPart = preserveExistingPart,
            onRecoveryStatus = { reason ->
                if (isJobCurrent(jobToken)) {
                    mutateState { it.copy(saveStatusText = reason) }
                }
            },
            onTransferProgress = { tp ->
                applyTransferProgress(
                    jobToken = jobToken,
                    prefix = "Downloading audio",
                    tp = tp,
                    isAudioOnly = true,
                )
            },
        )
        assertJobCurrent(jobToken)

        mutateState {
            it.copy(
                saveProgressPercent = 88,
                saveStatusText = "Fetching thumbnail / 1st frame & embedding cover art...",
            )
        }

        val coverJpeg = File(workDir, "cover_art.jpg")
        var resolvedCover = ThumbnailHelper.resolveHighResCoverArt(
            context = appContext,
            packId = packId,
            destJpegFile = coverJpeg,
            thumbnailUrl = thumbUrl,
            sourceUrl = cleanUrl,
            mp4UriString = existingPack?.mp4UriString,
            internalVideoPath = existingPack?.internalVideoPath,
        )
        if (resolvedCover == null) {
            val remoteVideoUrl = inspected?.videoUrlForFrame
                ?: runCatching {
                    streamExtractor.resolveStreamInfo(
                        url = cleanUrl,
                        cookiesFile = settingsRepo.cookiesFile,
                        maxHeight = 480,
                        processId = "resolve_stream",
                    )?.videoUrl
                }.getOrNull()
            if (!remoteVideoUrl.isNullOrBlank()) {
                val frameOk = streamExtractor.extractFirstFrameFromRemoteStream(
                    context = appContext,
                    videoUrl = remoteVideoUrl,
                    headers = inspected?.httpHeaders.orEmpty(),
                    destJpegFile = coverJpeg,
                )
                if (frameOk) {
                    ThumbnailHelper.cacheCardThumbFromFile(appContext, packId, coverJpeg)
                    resolvedCover = coverJpeg
                }
            }
        }
        assertJobCurrent(jobToken)

        val packagedFile = streamExtractor.packageAudioWithCoverAndTags(
            context = appContext,
            rawAudioFile = rawAudio,
            coverJpegFile = resolvedCover,
            outputDir = workDir,
            baseFileName = fileStem,
            title = cleanTitle,
            artist = artist,
            album = album,
            year = uploadYear,
            sourceUrl = cleanUrl,
            preferMp3 = (audioPref == AudioQualityPreference.BEST_MP3 && preferredFormatId.isNullOrBlank()),
            preferOpus = (audioPref == AudioQualityPreference.BEST_OPUS && preferredFormatId.isNullOrBlank()),
        )
        assertJobCurrent(jobToken)

        val finalExt = packagedFile.extension.lowercase().ifBlank { "opus" }
        val mime = MediaStoreSaver.mimeTypeForAudioExt(finalExt)

        existingPack?.let { old ->
            MediaStoreSaver.deleteSavedEntry(appContext, old.audioUriString, old.audioDisplayPath)
            old.internalAudioPath?.let { runCatching { File(it).delete() } }
        }

        val savedAudio = MediaStoreSaver.saveAudioFile(
            context = appContext,
            sourceFile = packagedFile,
            targetFileName = "$fileStem.$finalExt",
            mimeType = mime,
            subfolder = folder,
            title = cleanTitle,
            artist = artist,
            album = album,
            overwriteExisting = (existingPack != null),
        )
        var internalAudioFallback: String? = null
        if (savedAudio?.uriString == null) {
            val dest = File(packDir(packId), "audio.$finalExt")
            packagedFile.copyTo(dest, overwrite = true)
            internalAudioFallback = dest.absolutePath
        }

        // Save existing subtitles/captions as synced lyrics for the music player when available
        val lyricsSub = runCatching {
            fetchDirectManualSubtitlesOrLyrics(
                packId = packId,
                folder = folder,
                fileStem = fileStem,
                cleanTitle = cleanTitle,
                inspected = inspected,
                forAudioLyricsOnly = true,
                overwriteExisting = (existingPack != null),
            )
        }.getOrNull()

        val finalPlayable = savedAudio?.uriString ?: internalAudioFallback
            ?: error("Saved audio track unavailable.")
        val cachedThumb = ThumbnailHelper.thumbPathIfExists(appContext, packId, existingPack?.thumbnailPath)
        val finalQualityLabel = "${finalExt.uppercase()} Audio"
        val displayFolder = if (folder.isBlank()) "Music/SUBCOLAB/" else "Music/SUBCOLAB/$folder/"
        val fallbackDisplayPath = "${displayFolder}$fileStem.$finalExt"

        val resolvedGroupName = playlistGroupName ?: existingPack?.playlistGroupName
        val resolvedGroupUrl = playlistSourceUrl ?: existingPack?.playlistSourceUrl

        val updatedPack = (existingPack ?: SavedPack(
            id = packId,
            titleSlug = resolvedSlug,
            folderName = folder,
            sourceUrl = cleanUrl,
            sourceLang = "auto",
            createdAtMs = System.currentTimeMillis(),
        )).copy(
            titleSlug = resolvedSlug,
            folderName = folder,
            audioDisplayPath = savedAudio?.displayPath ?: fallbackDisplayPath,
            audioUriString = savedAudio?.uriString,
            internalAudioPath = internalAudioFallback,
            audioExt = finalExt,
            audioQualityLabel = finalQualityLabel,
            audioFormatId = preferredFormatId,
            artist = artist,
            album = album,
            uploadYear = uploadYear,
            uploadDate = uploadDate,
            durationMs = durationMs,
            availableAudioFormats = emptyList(),
            availableVideoHeights = availableHeights,
            thumbnailUrl = thumbUrl,
            thumbnailPath = cachedThumb ?: existingPack?.thumbnailPath,
            internalLyricsPath = lyricsSub?.internalLyricsPath ?: existingPack?.internalLyricsPath,
            playlistGroupName = resolvedGroupName,
            playlistSourceUrl = resolvedGroupUrl,
            isCancelled = false,
            isError = false,
            errorSummary = null,
            failedDownloadUrl = null,
            failedOutputPath = null,
            failedFormatId = null,
            failedProgressPercent = -1,
            createdAtMs = System.currentTimeMillis(),
        )
        upsertSavedPack(updatedPack)
        if (targetDestination == com.subcolab.android.model.MediaDownloadDestination.PODCASTS ||
            targetDestination == com.subcolab.android.model.MediaDownloadDestination.AUDIOBOOKS
        ) {
            val savedPath = savedAudio?.displayPath ?: fallbackDisplayPath
            val savedTrack = AudioTrackItem(
                id = "pack:$packId",
                title = cleanTitle,
                artist = artist,
                album = album,
                year = uploadYear,
                uploadDate = uploadDate,
                durationMs = durationMs,
                uriString = finalPlayable,
                filePath = internalAudioFallback ?: savedPath,
                coverArtPath = cachedThumb,
                ext = finalExt,
                qualityLabel = finalQualityLabel,
                sourceUrl = cleanUrl,
                packId = packId,
                matchKeys = buildSet {
                    add("pack:$packId")
                    add("uri:$finalPlayable")
                    add("name:${savedPath.substringAfterLast('/').lowercase()}")
                },
            )
            val destTab = if (targetDestination == com.subcolab.android.model.MediaDownloadDestination.AUDIOBOOKS) {
                com.subcolab.android.model.MoveDestinationTab.AUDIOBOOKS
            } else {
                com.subcolab.android.model.MoveDestinationTab.PODCASTS
            }
            privateStateStore.moveTrackToDestination(
                track = savedTrack,
                targetTab = destTab,
                targetFolderId = if (destTab == com.subcolab.android.model.MoveDestinationTab.PODCASTS) targetFolderId else null,
            )
        }
        resumableDirCleanup(packId)
        if (!resolvedGroupName.isNullOrBlank()) {
            ensureTrackInPlaylistGroup(
                playlistName = resolvedGroupName,
                playlistSourceUrl = resolvedGroupUrl,
                trackId = "pack:$packId",
            )
        }

        val lyricsBadge = if (lyricsSub != null) " • Lyrics saved" else ""
        mutateState {
            it.copy(
                phase = JobPhase.COMPLETED,
                statusMessage = "Music track saved ($finalQualityLabel$lyricsBadge) to $displayFolder",
                translationProgressText = "$finalQualityLabel • Cover art & tags embedded$lyricsBadge",
                activePackId = null,
                savePackStatus = SavePackStatus.SAVED,
                saveProgressPercent = 100,
                saveStatusText = "Saved to $displayFolder",
                downloadPercent = -1,
                downloadSpeedText = null,
                downloadEtaText = null,
                bannerEventId = newBannerEventId(),
                playableVideoSource = finalPlayable,
                activeCoverArtPath = cachedThumb,
                activeArtist = artist,
                activeIsAudioOnly = true,
                isPlayerReady = true,
                isReadyPromptVisible = false,
            )
        }
        persistSession(wasCompletedOverride = true)
        updateNotification(
            "SUBCOLAB — Music Track Saved",
            "$cleanTitle ($finalQualityLabel) saved with cover art",
            ongoing = _state.value.queuedJobs.isNotEmpty(),
        )
    }

    private suspend fun runPackSubtitleGeneration(
        jobToken: Long,
        pack: SavedPack,
        options: SubtitleRetranslateOptions,
    ) {
        val packId = pack.effectiveId
        val folder = pack.effectiveFolder

        subtitleManager.reset()
        if (liveSrtFile.exists()) liveSrtFile.delete()
        if (liveOrigSrtFile.exists()) liveOrigSrtFile.delete()
        liveSrtFile.writeText("", Charsets.UTF_8)
        resetLiveSrtRevision()

        val resolvedPackVideoStart = if (pack.isHiddenInVault) {
            if (hiddenVaultManager.isVaultUnlocked.value) {
                pack.vaultVideoPath?.takeIf { File(it).let { f -> f.exists() && f.length() > 0L } }
            } else null
        } else {
            pack.mp4UriString?.takeIf { isVideoSourcePlayable(it) }
                ?: pack.internalVideoPath?.takeIf { File(it).let { f -> f.exists() && f.length() > 0L } }
                ?: if (pack.isLocalVideo) pack.sourceUrl.takeIf { isVideoSourcePlayable(it) } else null
        }
        mutateState {
            it.copy(
                phase = JobPhase.BOOTING_GPU,
                statusMessage = "Generating subtitles for ${pack.titleSlug.replace('_', ' ')}...",
                titleSlug = pack.titleSlug,
                sourceLang = options.sourceLang,
                detectedOrigLang = null,
                cueCount = 0,
                origCueCount = 0,
                completedChunks = emptyList(),
                playableVideoSource = resolvedPackVideoStart,
                playableAudioSource = null,
                playableChunks = emptyList(),
                liveSrtPath = null,
                liveOrigSrtPath = null,
                isPlayerReady = false,
                isReadyPromptVisible = false,
                activePackId = packId,
                translationProgressText = "Preparing audio...",
                downloadPercent = -1,
                downloadSpeedText = null,
                downloadEtaText = null,
                bannerEventId = null,
                errorMessage = null,
                requiresColabAuth = false,
            )
        }
        updateNotification("SUBCOLAB — Generating Subtitles", pack.titleSlug.replace('_', ' '), ongoing = true)

        val localDir = File(appContext.cacheDir, "retrans_$packId").apply { mkdirs() }
        var tempAudioFile: File? = null

        try {
            // Prefer extracting audio directly from the already-downloaded, local, or vaulted video on phone!
            tempAudioFile = extractAudioFromPlayablePackSources(
                pack = pack,
                workDir = localDir,
                allowLockedVaultForAuthorizedJob = true,
                onStatus = { msg ->
                    if (isJobCurrent(jobToken)) {
                        mutateState { it.copy(statusMessage = msg, translationProgressText = msg) }
                    }
                },
            )

            if (tempAudioFile == null && !pack.isLocalVideo && UrlUnwrapper.isValidVideoUrl(pack.sourceUrl)) {
                val isYt = streamExtractor.isYouTubeUrl(pack.sourceUrl)
                val settingsNow = settingsRepo.settings.value
                val wantsGeminiHere = subtitleEngineRouter != null &&
                    !settingsNow.useCustomTunnel &&
                    SubtitleEngineRouter.shouldUseGeminiForSettings(
                        settingsNow,
                        settingsRepo.getGeminiApiKey(),
                        (pack.durationMs / 1000.0).coerceAtLeast(0.0),
                        customModels = privateStateStore.customModels.value,
                        optionsOverride = options,
                    )
                if (isYt || wantsGeminiHere) {
                    mutateState {
                        it.copy(
                            phase = JobPhase.EXTRACTING_STREAM,
                            statusMessage = "Fetching audio on phone Wi-Fi...",
                            translationProgressText = "Downloading audio on phone...",
                        )
                    }
                    val relayed = runCatching {
                        streamExtractor.downloadAudioForRelay(
                            url = pack.sourceUrl,
                            destDir = localDir,
                            cookiesFile = settingsRepo.cookiesFile,
                            processId = "relay_audio",
                        )
                    }.getOrNull()
                    if (relayed != null) {
                        tempAudioFile = LocalAudioExtractor.extractAudioFromFile(appContext, relayed, localDir)
                    }
                }
            }

            if (pack.isLocalVideo && (tempAudioFile == null || !tempAudioFile.exists() || tempAudioFile.length() <= 0L)) {
                val msg = if (!hasVideoStoragePermission(appContext)) {
                    "Video storage permission is required to read '${pack.displayName}' in place without copying. " +
                        "Please allow video access or pick the file via SUBCOLAB's in-app picker."
                } else {
                    "Could not read '${pack.displayName}' in place. " +
                        "Please pick the video via SUBCOLAB's in-app picker without copying."
                }
                throw IllegalStateException(msg)
            }

            assertJobCurrent(jobToken)
            val isYt = !pack.isLocalVideo && streamExtractor.isYouTubeUrl(pack.sourceUrl)

            runUnifiedSubtitleTranslation(
                jobToken = jobToken,
                cleanUrl = if (pack.isLocalVideo) "" else pack.sourceUrl,
                sourceLang = options.sourceLang,
                videoTitleHint = pack.titleSlug,
                initialLocalAudioFile = tempAudioFile,
                prewarmedRuntimeDeferred = null,
                allowPhoneRelayFallback = !pack.isLocalVideo,
                skipColabYouTube = isYt,
                options = options,
                silentBackground = true,
                durationSecHint = (pack.durationMs / 1000.0).coerceAtLeast(0.0),
            )

            assertJobCurrent(jobToken)
            // Always re-read latest pack snapshot so if the video was hidden into Vault mid-job (or screen locked),
            // subtitles are strictly written inside the private vault folder and NEVER leaked to public Downloads.
            val latestPack = _state.value.savedPacks.firstOrNull { it.effectiveId == packId } ?: pack
            val subBundle = saveSubtitlesToDownloads(packId, folder, latestPack.titleSlug, latestPack)

            val updatedPack = applyBundleToPack(latestPack, subBundle, options.sourceLang)
            upsertSavedPack(updatedPack)
            ensurePackThumbnail(updatedPack.effectiveId)

            val resolvedPackVideo = if (latestPack.isHiddenInVault) {
                if (hiddenVaultManager.isVaultUnlocked.value) {
                    latestPack.vaultVideoPath?.takeIf { File(it).let { f -> f.exists() && f.length() > 0L } }
                } else null
            } else {
                latestPack.mp4UriString?.takeIf { isVideoSourcePlayable(it) }
                    ?: latestPack.internalVideoPath?.takeIf { File(it).let { f -> f.exists() && f.length() > 0L } }
                    ?: if (latestPack.isLocalVideo) latestPack.sourceUrl.takeIf { isVideoSourcePlayable(it) } else null
            }
            val packVaultVisible = !latestPack.isHiddenInVault || hiddenVaultManager.isVaultUnlocked.value

            synchronized(playerMirrorLock) { isPlaybackPinned = false }
            closePinnedPlaybackProxy()

            mutateState {
                it.copy(
                    phase = JobPhase.COMPLETED,
                    statusMessage = "Subtitles updated: ${subBundle.enCueCount} EN" +
                        (if (subBundle.origCueCount > 0) " + ${subBundle.origCueCount} orig" else "") +
                        " cues",
                    translationProgressText = if (subBundle.origCueCount > 0) {
                        "${subBundle.enCueCount} EN • ${subBundle.origCueCount} orig cues"
                    } else {
                        "${subBundle.enCueCount} English cues"
                    },
                    cueCount = subBundle.enCueCount,
                    origCueCount = subBundle.origCueCount,
                    detectedOrigLang = subBundle.detectedOrigLang,
                    liveSrtPath = if (!packVaultVisible) null else liveSrtFile.absolutePath,
                    liveOrigSrtPath = if (!packVaultVisible) {
                        null
                    } else {
                        liveOrigSrtFile.takeIf { f -> f.exists() && f.length() > 0L }?.absolutePath
                    },
                    playableVideoSource = if (packVaultVisible) resolvedPackVideo else null,
                    isPlayerReady = packVaultVisible && resolvedPackVideo != null && subBundle.enCueCount > 0,
                    activePackId = null,
                    savePackStatus = SavePackStatus.SAVED,
                    saveStatusText = if (latestPack.isHiddenInVault) "Updated inside Hidden Vault" else "Updated in Downloads/SUBCOLAB/$folder/",
                    downloadPercent = -1,
                    downloadSpeedText = null,
                    downloadEtaText = null,
                    bannerEventId = newBannerEventId(),
                )
            }
            if (packVaultVisible) {
                bumpLiveSrtRevision()
            }
            persistSession(wasCompletedOverride = true)
            updateNotification(
                "SUBCOLAB — Subtitles Updated",
                "${pack.titleSlug.replace('_', ' ')} (${subBundle.enCueCount} EN cues)",
                ongoing = false,
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            handlePipelineFailure(jobToken, t, fromExternalShare = false)
        } finally {
            runCatching { tempAudioFile?.delete() }
            runCatching { localDir.deleteRecursively() }
            if (isJobCurrent(jobToken)) {
                activeJob = null
                startNextQueuedJobIfAny(jobToken, null)
            }
        }
    }

    private suspend fun runUnifiedSubtitleTranslation(
        jobToken: Long,
        cleanUrl: String,
        sourceLang: String,
        videoTitleHint: String?,
        initialLocalAudioFile: File?,
        prewarmedRuntimeDeferred: Deferred<Result<ColabRuntimeSession>>?,
        allowPhoneRelayFallback: Boolean,
        skipColabYouTube: Boolean,
        options: SubtitleRetranslateOptions,
        silentBackground: Boolean,
        resumeFromSec: Double = 0.0,
        durationSecHint: Double = 0.0,
    ) {
        val router = subtitleEngineRouter
        val settings = settingsRepo.settings.value
        val customs = privateStateStore.customModels.value
        val apiKey = settingsRepo.getGeminiApiKey()
        val hasAudio = initialLocalAudioFile != null && initialLocalAudioFile.exists() && initialLocalAudioFile.length() > 0L
        val wantsGemini = router != null &&
            hasAudio &&
            !settings.useCustomTunnel &&
            SubtitleEngineRouter.shouldUseGeminiForSettings(
                settings = settings,
                apiKey = apiKey,
                durationSec = durationSecHint,
                customModels = customs,
                optionsOverride = options,
            )

        if (!wantsGemini) {
            runWhisperTranslation(
                jobToken = jobToken,
                cleanUrl = cleanUrl,
                sourceLang = sourceLang,
                videoTitleHint = videoTitleHint,
                initialLocalAudioFile = initialLocalAudioFile,
                prewarmedRuntimeDeferred = prewarmedRuntimeDeferred,
                allowPhoneRelayFallback = allowPhoneRelayFallback,
                skipColabYouTube = skipColabYouTube,
                options = options,
                silentBackground = silentBackground,
                resumeFromSec = resumeFromSec,
            )
            return
        }

        val gemWorkDir = File(appContext.cacheDir, "gemini_work_${System.currentTimeMillis()}").apply { mkdirs() }
        val wantsWarmRace = SubtitleEngineRouter.shouldRaceWithWarmColab(
            settings = settings,
            apiKey = apiKey,
            hasWarmColabSession = colabClient.activeSession != null,
            customModels = customs,
            optionsOverride = options,
        )

        try {
            if (wantsWarmRace) {
                mutateState {
                    it.copy(
                        phase = JobPhase.TRANSLATING,
                        statusMessage = "Warm Race Mode: Gemini AI vs Colab Whisper...",
                        translationProgressText = "Racing Gemini AI vs warm Colab T4 GPU...",
                    )
                }
                val raceColabMgr = SubtitleManager()
                val raceOutcome = router!!.raceGeminiAndWarmColab(
                    runGemini = {
                        router.tryTranslateVideoAudioWithGemini(
                            audioFile = initialLocalAudioFile!!,
                            workDir = gemWorkDir,
                            sourceLang = sourceLang,
                            durationSec = durationSecHint,
                            qualityMode = options.qualityMode,
                            vocalBoost = options.vocalBoost,
                            videoTitleHint = videoTitleHint,
                            resumeFromSec = resumeFromSec,
                            customModels = customs,
                            optionsOverride = options,
                            onPartialCues = { },
                            onStatus = { msg ->
                                if (isJobCurrent(jobToken)) appendLog("[WarmRace Gemini] $msg")
                            },
                        )
                    },
                    runWarmColab = {
                        val runtime = colabClient.activeSession
                            ?: colabClient.ensureWarmT4Runtime { msg -> appendLog("[WarmRace Colab] $msg") }
                        LocalAudioExtractor.assertAudioOnlyFileForColab(initialLocalAudioFile!!)
                        val safeRaceExt = initialLocalAudioFile.extension.lowercase().replace(Regex("[^a-z0-9]"), "").ifBlank { "m4a" }
                        val remoteRaceAudio = "/content/subcolab_race_${System.currentTimeMillis()}.$safeRaceExt"
                        colabClient.uploadFile(runtime, initialLocalAudioFile, remoteRaceAudio)
                        try {
                            val workerScript = loadAssetText("colab_worker.py")
                            val envVars = linkedMapOf(
                                "SUBCOLAB_VIDEO_URL" to "",
                                "SUBCOLAB_SOURCE_LANG" to sourceLang,
                                "SUBCOLAB_CLEAN_AUDIO" to if (options.cleanAudio) "True" else "False",
                                "SUBCOLAB_VOCAL_BOOST" to if (options.vocalBoost) "True" else "False",
                                "SUBCOLAB_BEAM_SIZE" to options.beamSize.coerceIn(1, 10).toString(),
                                "SUBCOLAB_PLAYER_CLIENT" to "default",
                                "SUBCOLAB_MODEL_ID" to options.modelId.ifBlank { "large-v3" },
                                "SUBCOLAB_EMIT_ORIGINAL" to if (options.includeOriginal) "True" else "False",
                                "SUBCOLAB_SKIP_COLAB_YT" to "True",
                                "SUBCOLAB_LOCAL_AUDIO" to remoteRaceAudio,
                                "SUBCOLAB_STREAMING_QUEUE" to "False",
                                "SUBCOLAB_JOB_ID" to "",
                                "SUBCOLAB_DOWNLOAD_MP4_ONLY" to "False",
                                "SUBCOLAB_RESUME_SEC" to String.format(Locale.US, "%.2f", resumeFromSec),
                            ).apply {
                                putAll(buildWorkerModelEnvVars(options))
                            }
                            videoTitleHint?.takeIf { it.isNotBlank() }?.let { envVars["SUBCOLAB_VIDEO_TITLE"] = it }
                            colabClient.executeWorkerWithAutoRecover(
                                workerScript = workerScript,
                                envVars = envVars,
                                initialSession = runtime,
                                onStatus = { msg -> if (isJobCurrent(jobToken)) appendLog("[WarmRace Colab] $msg") },
                                onOutputLine = { rawLine -> raceColabMgr.processLine(rawLine) },
                            )
                            raceColabMgr.getSortedCues()
                        } finally {
                            runCatching { colabClient.deleteRemoteFile(runtime, remoteRaceAudio) }
                        }
                    },
                )

                assertJobCurrent(jobToken)
                when (raceOutcome) {
                    is VideoEngineOutcome.CompletedByGemini -> {
                        subtitleManager.reset()
                        subtitleManager.loadExternalCues(raceOutcome.cues, intoOriginal = false)
                        subtitleManager.writeLiveSrt(liveSrtFile)
                        bumpLiveSrtRevision()
                        mutateState {
                            it.copy(
                                phase = JobPhase.TRANSLATING,
                                cueCount = subtitleManager.cueCount(),
                                liveSrtPath = liveSrtFile.absolutePath,
                                translationProgressText = "${subtitleManager.cueCount()} EN cues (Gemini won warm race)",
                            )
                        }
                        maybeNotifyPlayerReady(jobToken, isQueuedJob = _state.value.isActiveJobQueued, queueId = _state.value.activeJobQueueId)
                        return
                    }
                    is VideoEngineOutcome.RaceColabWon -> {
                        val enCues = raceColabMgr.getSortedCues()
                        val origCues = raceColabMgr.getSortedOrigCues()
                        subtitleManager.reset()
                        subtitleManager.loadExternalCues(enCues, intoOriginal = false)
                        if (origCues.isNotEmpty()) subtitleManager.loadExternalCues(origCues, intoOriginal = true)
                        subtitleManager.setMetadata(detectedOrigLang = raceColabMgr.detectedOrigLang)
                        subtitleManager.restoreCompletedChunks(raceColabMgr.getCompletedChunks())
                        subtitleManager.writeLiveSrt(liveSrtFile)
                        if (origCues.isNotEmpty()) subtitleManager.writeOrigSrt(liveOrigSrtFile)
                        bumpLiveSrtRevision()
                        mutateState {
                            it.copy(
                                phase = JobPhase.TRANSLATING,
                                cueCount = subtitleManager.cueCount(),
                                origCueCount = subtitleManager.origCueCount(),
                                detectedOrigLang = raceColabMgr.detectedOrigLang,
                                liveSrtPath = liveSrtFile.absolutePath,
                                liveOrigSrtPath = if (origCues.isNotEmpty()) liveOrigSrtFile.absolutePath else null,
                                translationProgressText = "${subtitleManager.cueCount()} EN cues (Colab won warm race)",
                            )
                        }
                        maybeNotifyPlayerReady(jobToken, isQueuedJob = _state.value.isActiveJobQueued, queueId = _state.value.activeJobQueueId)
                        return
                    }
                    is VideoEngineOutcome.FallbackToColab -> {
                        appendLog("Warm race fell back to standard Colab Whisper (${raceOutcome.reason})")
                        runWhisperTranslation(
                            jobToken = jobToken,
                            cleanUrl = cleanUrl,
                            sourceLang = sourceLang,
                            videoTitleHint = videoTitleHint,
                            initialLocalAudioFile = initialLocalAudioFile,
                            prewarmedRuntimeDeferred = prewarmedRuntimeDeferred,
                            allowPhoneRelayFallback = allowPhoneRelayFallback,
                            skipColabYouTube = skipColabYouTube,
                            options = options,
                            silentBackground = silentBackground,
                            resumeFromSec = maxOf(resumeFromSec, raceOutcome.resumeFromSec),
                        )
                        return
                    }
                }
            }

            // Standard Gemini Primary Path (never wakes Colab GPU unless Gemini falls back in AUTO mode)
            val outcome = router!!.tryTranslateVideoAudioWithGemini(
                audioFile = initialLocalAudioFile!!,
                workDir = gemWorkDir,
                sourceLang = sourceLang,
                durationSec = durationSecHint,
                qualityMode = options.qualityMode,
                vocalBoost = options.vocalBoost,
                videoTitleHint = videoTitleHint,
                resumeFromSec = resumeFromSec,
                customModels = customs,
                optionsOverride = options,
                onPartialCues = { partial ->
                    assertJobCurrent(jobToken)
                    val merged = (subtitleManager.getSortedCues() + partial)
                        .sortedBy { it.startMs }
                        .mapIndexed { idx, cue -> cue.copy(index = idx + 1) }
                    subtitleManager.loadExternalCues(merged, intoOriginal = false)
                    subtitleManager.writeLiveSrt(liveSrtFile)
                    bumpLiveSrtRevision()
                    mutateState {
                        it.copy(
                            phase = JobPhase.TRANSLATING,
                            cueCount = subtitleManager.cueCount(),
                            liveSrtPath = liveSrtFile.absolutePath,
                            translationProgressText = "Gemini AI: ${subtitleManager.cueCount()} EN cues ready...",
                        )
                    }
                    maybeNotifyPlayerReady(
                        jobToken = jobToken,
                        isQueuedJob = _state.value.isActiveJobQueued,
                        queueId = _state.value.activeJobQueueId,
                    )
                    if (!silentBackground) {
                        updateNotification("SUBCOLAB — Gemini AI", "${subtitleManager.cueCount()} English cues ready", ongoing = true)
                    }
                },
                onStatus = { msg ->
                    if (!isJobCurrent(jobToken)) return@tryTranslateVideoAudioWithGemini
                    mutateState {
                        it.copy(
                            phase = JobPhase.TRANSLATING,
                            statusMessage = msg,
                            translationProgressText = msg,
                        )
                    }
                    appendLog(msg)
                    if (!silentBackground) {
                        updateNotification("SUBCOLAB — Gemini AI", msg, ongoing = true)
                    }
                },
            )

            assertJobCurrent(jobToken)
            when (outcome) {
                is VideoEngineOutcome.CompletedByGemini -> {
                    if (subtitleManager.cueCount() <= 0 && outcome.cues.isNotEmpty()) {
                        subtitleManager.loadExternalCues(outcome.cues, intoOriginal = false)
                        subtitleManager.writeLiveSrt(liveSrtFile)
                        bumpLiveSrtRevision()
                    }
                    if (subtitleManager.cueCount() <= 0) {
                        throw IllegalStateException("Gemini AI returned 0 English subtitle cues.")
                    }
                    mutateState {
                        it.copy(
                            cueCount = subtitleManager.cueCount(),
                            liveSrtPath = liveSrtFile.absolutePath,
                        )
                    }
                }
                is VideoEngineOutcome.FallbackToColab -> {
                    appendLog("Gemini fallback -> Colab Whisper (${outcome.reason}, resumeFrom=${outcome.resumeFromSec.toInt()}s)")
                    runWhisperTranslation(
                        jobToken = jobToken,
                        cleanUrl = cleanUrl,
                        sourceLang = sourceLang,
                        videoTitleHint = videoTitleHint,
                        initialLocalAudioFile = initialLocalAudioFile,
                        prewarmedRuntimeDeferred = prewarmedRuntimeDeferred,
                        allowPhoneRelayFallback = allowPhoneRelayFallback,
                        skipColabYouTube = skipColabYouTube,
                        options = options,
                        silentBackground = silentBackground,
                        resumeFromSec = maxOf(resumeFromSec, outcome.resumeFromSec),
                    )
                }
                is VideoEngineOutcome.RaceColabWon -> Unit
            }
        } finally {
            runCatching { gemWorkDir.deleteRecursively() }
        }
    }

    private suspend fun runColabWhisperPass(
        jobToken: Long,
        workerScript: String,
        mergedEnv: Map<String, String>,
        initialLocalAudioFile: File?,
        hasOverrideLocalAudio: Boolean,
        prewarmedRuntimeDeferred: Deferred<Result<ColabRuntimeSession>>?,
        silentBackground: Boolean,
    ): Boolean {
        assertJobCurrent(jobToken)
        val settings = settingsRepo.settings.value
        val botBlocked = AtomicBoolean(false)
        if (settings.useCustomTunnel && settings.customTunnelUrl.isNotBlank()) {
            if (initialLocalAudioFile != null || hasOverrideLocalAudio) {
                throw IllegalStateException("Local/relayed audio translation requires Google Colab T4 mode (disable Custom Tunnel in Settings).")
            }
            mutateState {
                it.copy(
                    phase = JobPhase.BOOTING_GPU,
                    statusMessage = "Connecting to Custom Colab Tunnel...",
                    translationProgressText = "Connecting to Custom Colab Tunnel...",
                )
            }
            colabClient.executeViaCustomTunnel(
                tunnelBaseUrl = settings.customTunnelUrl,
                tunnelToken = settings.customTunnelToken,
                workerScript = workerScript,
                envVars = mergedEnv,
            ) { line ->
                handleWorkerLine(
                    jobToken = jobToken,
                    rawLine = line,
                    onBotBlocked = { botBlocked.set(true) },
                )
            }
            return botBlocked.get()
        }

        val runtime = if (prewarmedRuntimeDeferred != null) {
            prewarmedRuntimeDeferred.await().getOrThrow()
        } else {
            colabClient.ensureWarmT4Runtime { statusMsg ->
                if (!isJobCurrent(jobToken)) return@ensureWarmT4Runtime
                mutateState {
                    it.copy(
                        phase = JobPhase.BOOTING_GPU,
                        statusMessage = statusMsg,
                        translationProgressText = statusMsg,
                        isGpuWarm = true,
                    )
                }
                if (!silentBackground) {
                    updateNotification("SUBCOLAB — T4 GPU", statusMsg, ongoing = true)
                }
            }
        }
        assertJobCurrent(jobToken)
        onPrewarmedSession(runtime)

        if (initialLocalAudioFile != null && !hasOverrideLocalAudio) {
            LocalAudioExtractor.assertAudioOnlyFileForColab(initialLocalAudioFile)
            val safeExt = initialLocalAudioFile.extension.lowercase().replace(Regex("[^a-z0-9]"), "").ifBlank { "m4a" }
            val remoteLocalPath = "/content/subcolab_local_${System.currentTimeMillis()}.$safeExt"
            val kb = initialLocalAudioFile.length() / 1024
            val localMerged = mergedEnv + ("SUBCOLAB_LOCAL_AUDIO" to remoteLocalPath)
            assertJobCurrent(jobToken)
            try {
                colabClient.executeWorkerWithAutoRecover(
                    workerScript = workerScript,
                    envVars = localMerged,
                    initialSession = runtime,
                    onStatus = { msg ->
                        if (!isJobCurrent(jobToken)) return@executeWorkerWithAutoRecover
                        mutateState { it.copy(statusMessage = msg, translationProgressText = msg) }
                        updateNotification("SUBCOLAB — T4 GPU", msg, ongoing = true)
                    },
                    onBeforeExecute = { session ->
                        assertJobCurrent(jobToken)
                        onPrewarmedSession(session)
                        mutateState {
                            it.copy(
                                phase = JobPhase.BOOTING_GPU,
                                statusMessage = "Uploading extracted audio ($kb KB) to T4 GPU...",
                                translationProgressText = "Uploading audio ($kb KB) to T4 GPU...",
                            )
                        }
                        updateNotification("SUBCOLAB — T4 GPU", "Uploading extracted audio ($kb KB) to Colab...", ongoing = true)
                        colabClient.uploadFile(session, initialLocalAudioFile, remoteLocalPath)
                    },
                    onOutputLine = { line ->
                        handleWorkerLine(
                            jobToken = jobToken,
                            rawLine = line,
                            onBotBlocked = { botBlocked.set(true) },
                        )
                    },
                )
            } finally {
                runCatching { initialLocalAudioFile.delete() }
            }
            return botBlocked.get()
        }

        assertJobCurrent(jobToken)
        colabClient.executeWorkerWithAutoRecover(
            workerScript = workerScript,
            envVars = mergedEnv,
            initialSession = runtime,
            onStatus = { msg ->
                if (!isJobCurrent(jobToken)) return@executeWorkerWithAutoRecover
                mutateState { it.copy(statusMessage = msg, translationProgressText = msg) }
                updateNotification("SUBCOLAB — T4 GPU", msg, ongoing = true)
            },
            onBeforeExecute = { session ->
                assertJobCurrent(jobToken)
                onPrewarmedSession(session)
                if (settingsRepo.cookiesFile.exists() && settingsRepo.cookiesFile.length() > 0L) {
                    appendLog("Uploading cookies.txt to /content/cookies.txt...")
                    colabClient.uploadFile(session, settingsRepo.cookiesFile, "/content/cookies.txt")
                }
            },
            onOutputLine = { line ->
                handleWorkerLine(
                    jobToken = jobToken,
                    rawLine = line,
                    onBotBlocked = { botBlocked.set(true) },
                )
            },
        )
        return botBlocked.get()
    }

    private suspend fun runWhisperTranslation(
        jobToken: Long,
        cleanUrl: String,
        sourceLang: String,
        videoTitleHint: String?,
        initialLocalAudioFile: File?,
        prewarmedRuntimeDeferred: Deferred<Result<ColabRuntimeSession>>?,
        allowPhoneRelayFallback: Boolean,
        skipColabYouTube: Boolean,
        options: SubtitleRetranslateOptions,
        silentBackground: Boolean,
        resumeFromSec: Double = 0.0,
    ) {
        val workerScript = loadAssetText("colab_worker.py")
        val envVars = linkedMapOf(
            "SUBCOLAB_VIDEO_URL" to cleanUrl,
            "SUBCOLAB_SOURCE_LANG" to sourceLang,
            "SUBCOLAB_CLEAN_AUDIO" to if (options.cleanAudio) "True" else "False",
            "SUBCOLAB_VOCAL_BOOST" to if (options.vocalBoost) "True" else "False",
            "SUBCOLAB_BEAM_SIZE" to options.beamSize.coerceIn(1, 10).toString(),
            "SUBCOLAB_PLAYER_CLIENT" to "default",
            "SUBCOLAB_MODEL_ID" to options.modelId.ifBlank { "large-v3" },
            "SUBCOLAB_EMIT_ORIGINAL" to if (options.includeOriginal) "True" else "False",
            "SUBCOLAB_SKIP_COLAB_YT" to if (skipColabYouTube) "True" else "False",
            "SUBCOLAB_LOCAL_AUDIO" to "",
            "SUBCOLAB_STREAMING_QUEUE" to "False",
            "SUBCOLAB_JOB_ID" to "",
            "SUBCOLAB_DOWNLOAD_MP4_ONLY" to "False",
            "SUBCOLAB_RESUME_SEC" to String.format(Locale.US, "%.2f", resumeFromSec),
        ).apply {
            putAll(buildWorkerModelEnvVars(options))
        }
        videoTitleHint?.takeIf { it.isNotBlank() }?.let {
            envVars["SUBCOLAB_VIDEO_TITLE"] = it
        }
        options.initialPrompt.takeIf { it.isNotBlank() }?.let {
            envVars["SUBCOLAB_INITIAL_PROMPT"] = it
        }

        val botBlocked = runColabWhisperPass(
            jobToken = jobToken,
            workerScript = workerScript,
            mergedEnv = envVars,
            initialLocalAudioFile = initialLocalAudioFile,
            hasOverrideLocalAudio = false,
            prewarmedRuntimeDeferred = prewarmedRuntimeDeferred,
            silentBackground = silentBackground,
        )

        if (botBlocked && allowPhoneRelayFallback && initialLocalAudioFile == null) {
            mutateState {
                it.copy(
                    phase = JobPhase.EXTRACTING_STREAM,
                    statusMessage = "Colab IP blocked — fetching audio on phone Wi-Fi...",
                    translationProgressText = "Downloading audio on phone Wi-Fi...",
                )
            }
            updateNotification(
                "SUBCOLAB — Phone Audio Relay",
                "Bypassing Colab YouTube block via phone Wi-Fi...",
                ongoing = true,
            )
            val relayDir = File(appContext.cacheDir, "relay_fallback_${UUID.randomUUID().toString().take(8)}")
                .apply { mkdirs() }
            var rawRelayed: File? = null
            var audioFile: File? = null
            try {
                val downloaded = streamExtractor.downloadAudioForRelay(
                    url = cleanUrl,
                    destDir = relayDir,
                    cookiesFile = settingsRepo.cookiesFile,
                    processId = "relay_audio",
                )
                rawRelayed = downloaded
                val compact = LocalAudioExtractor.extractAudioFromFile(appContext, downloaded, relayDir)
                audioFile = compact
                if (compact != downloaded && downloaded.exists()) downloaded.delete()
                LocalAudioExtractor.assertAudioOnlyFileForColab(compact)
                runColabWhisperPass(
                    jobToken = jobToken,
                    workerScript = workerScript,
                    mergedEnv = envVars,
                    initialLocalAudioFile = compact,
                    hasOverrideLocalAudio = false,
                    prewarmedRuntimeDeferred = prewarmedRuntimeDeferred,
                    silentBackground = silentBackground,
                )
            } finally {
                runCatching { audioFile?.delete() }
                runCatching { rawRelayed?.delete() }
                runCatching { relayDir.deleteRecursively() }
            }
        }

        val customs = privateStateStore.customModels.value
        val asrId = options.effectiveTranscribeModelId(
            customs,
            includeWhisperJav = settingsRepo.settings.value.whisperJavUnlocked,
        )
        val effTransId = AiModelCatalog.resolveEffectiveTranslateModelId(asrId, options.translateModelId, customs)
        if (AiModelCatalog.isGeminiTranslate(effTransId, customs) &&
            !AiModelCatalog.isGeminiAsr(asrId, customs) &&
            subtitleManager.cueCount() == 0 &&
            subtitleManager.origCueCount() > 0
        ) {
            val origCues = subtitleManager.getSortedOrigCues()
            mutateState {
                it.copy(
                    phase = JobPhase.TRANSLATING,
                    statusMessage = "Translating ${origCues.size} local ASR lines with Gemini AI...",
                    translationProgressText = "Translating ${origCues.size} lines via Gemini Text Translate...",
                )
            }
            val translatedResult = subtitleEngineRouter?.tryTranslateCuesTextOnly(
                cues = origCues,
                qualityMode = options.qualityMode,
                sourceLangHint = subtitleManager.detectedOrigLang ?: options.sourceLang,
                onStatus = { msg -> appendLog(msg) },
            ) ?: Result.failure(IllegalStateException("Gemini text translator unavailable."))
            val translatedCues = translatedResult.getOrThrow()
            if (translatedCues.isNotEmpty()) {
                subtitleManager.loadExternalCues(translatedCues, intoOriginal = false)
                subtitleManager.writeLiveSrt(liveSrtFile)
                bumpLiveSrtRevision()
                mutateState {
                    it.copy(
                        cueCount = subtitleManager.cueCount(),
                        liveSrtPath = liveSrtFile.absolutePath,
                        translationProgressText = "${subtitleManager.cueCount()} EN cues (Local ASR + Gemini)",
                    )
                }
            }
        }

        if (subtitleManager.cueCount() <= 0) {
            throw IllegalStateException("Colab ASR/Translate returned 0 English subtitle cues. Try selecting the source language manually or check Debug Logs.")
        }
    }

    private suspend fun downloadMp4FromColab(
        jobToken: Long,
        cleanUrl: String,
        maxHeight: Int,
        destMp4: File,
    ): File {
        assertJobCurrent(jobToken)
        val workerScript = loadAssetText("colab_worker.py")
        var remoteMp4Path = "/content/subcolab_mp4_export.mp4"
        val normH = normalizeVideoMaxHeight(maxHeight)
        val heightLabel = formatVideoHeightLabel(normH)
        val envVars = linkedMapOf(
            "SUBCOLAB_VIDEO_URL" to cleanUrl,
            "SUBCOLAB_DOWNLOAD_MP4_ONLY" to "True",
            "SUBCOLAB_MAX_HEIGHT" to normH.toString(),
            "SUBCOLAB_LOCAL_AUDIO" to "",
            "SUBCOLAB_STREAMING_QUEUE" to "False",
            "SUBCOLAB_JOB_ID" to "",
        )

        mutateState {
            it.copy(
                phase = JobPhase.SAVING_PACK,
                statusMessage = "Downloading $heightLabel MP4 via Colab relay...",
                savePackStatus = SavePackStatus.SAVING,
                saveProgressPercent = 5,
                saveStatusText = "Fetching $heightLabel MP4 on Colab...",
            )
        }
        updateNotification(
            "SUBCOLAB — Colab Video Relay",
            "Downloading $heightLabel MP4 via Colab relay...",
            ongoing = true,
        )

        val runtimeSession = colabClient.ensureWarmT4Runtime { appendLog(it) }
        onPrewarmedSession(runtimeSession)

        colabClient.executeWorkerWithAutoRecover(
            workerScript = workerScript,
            envVars = envVars,
            initialSession = runtimeSession,
            onStatus = { msg ->
                if (isJobCurrent(jobToken)) {
                    mutateState { it.copy(saveStatusText = msg) }
                    appendLog(msg)
                }
            },
            onBeforeExecute = { session ->
                if (settingsRepo.cookiesFile.exists() && settingsRepo.cookiesFile.length() > 0L) {
                    runCatching { colabClient.uploadFile(session, settingsRepo.cookiesFile, "/content/cookies.txt") }
                }
            },
            onOutputLine = { rawLine ->
                val line = rawLine.trimEnd('\r', '\n')
                if (line.startsWith("@@SUBCOLAB_MP4_READY@@")) {
                    val path = line.removePrefix("@@SUBCOLAB_MP4_READY@@").trim()
                    if (path.isNotBlank()) remoteMp4Path = path
                } else if (line.startsWith("@@SUBCOLAB_STATUS@@")) {
                    val msg = line.removePrefix("@@SUBCOLAB_STATUS@@").trim()
                    if (isJobCurrent(jobToken) && msg.isNotBlank()) {
                        mutateState { it.copy(saveStatusText = msg) }
                        appendLog(msg)
                    }
                }
            },
        )

        assertJobCurrent(jobToken)
        val runtime = colabClient.activeSession ?: colabClient.ensureWarmT4Runtime { appendLog(it) }
        try {
            colabClient.downloadRemoteFile(runtime, remoteMp4Path, destMp4) { pct ->
                if (isJobCurrent(jobToken)) {
                    mutateState {
                        it.copy(
                            saveProgressPercent = pct.coerceIn(0, 99),
                            saveStatusText = "Transferring MP4 from Colab ($pct%)...",
                        )
                    }
                }
            }
        } finally {
            runCatching { colabClient.deleteRemoteFile(runtime, remoteMp4Path) }
        }
        if (!destMp4.exists() || destMp4.length() == 0L) {
            throw IllegalStateException("Colab relay MP4 transfer produced an empty file.")
        }
        return destMp4
    }

    private fun handleWorkerLine(
        jobToken: Long,
        rawLine: String,
        onBotBlocked: () -> Unit,
        onRemoteChunkReady: ((WorkerEvent.RemoteChunkReady) -> Unit)? = null,
        onRemoteChunksDone: ((WorkerEvent.RemoteChunksDone) -> Unit)? = null,
    ) {
        if (!isJobCurrent(jobToken)) return
        val event = subtitleManager.processLine(rawLine) ?: return
        if (!isJobCurrent(jobToken)) return
        when (event) {
            is WorkerEvent.Heartbeat -> Unit
            is WorkerEvent.WorkerReady -> appendLog("Colab Whisper model loaded & ready for streaming chunks")
            is WorkerEvent.BotBlocked -> onBotBlocked()
            is WorkerEvent.RemoteChunkReady -> onRemoteChunkReady?.invoke(event)
            is WorkerEvent.RemoteChunksDone -> onRemoteChunksDone?.invoke(event)
            is WorkerEvent.Title -> {
                mutateState {
                    it.copy(titleSlug = event.slug)
                }
            }
            is WorkerEvent.OrigLang -> {
                mutateState {
                    it.copy(detectedOrigLang = event.langCode)
                }
            }
            is WorkerEvent.Status -> {
                val nextPhase = when {
                    event.message.contains("Loading faster-whisper", ignoreCase = true) ||
                        event.message.contains("Downloading faster-whisper", ignoreCase = true) ||
                        event.message.contains("Loading HuggingFace", ignoreCase = true) ||
                        event.message.contains("Loading GGUF", ignoreCase = true) -> JobPhase.LOADING_MODEL
                    event.message.contains("Translating speech", ignoreCase = true) ||
                        event.message.contains("Transcribing original", ignoreCase = true) ||
                        event.message.contains("Translating lines", ignoreCase = true) -> JobPhase.TRANSLATING
                    event.message.contains("Downloading audio", ignoreCase = true) -> JobPhase.EXTRACTING_STREAM
                    else -> _state.value.phase
                }
                mutateState {
                    it.copy(
                        phase = nextPhase,
                        statusMessage = event.message,
                        translationProgressText = event.message,
                    )
                }
                appendLog(event.message)
                updateNotification("SUBCOLAB — T4 GPU", event.message, ongoing = true)
            }
            is WorkerEvent.CueArrived -> {
                subtitleManager.writeLiveSrt(liveSrtFile)
                bumpLiveSrtRevision()
                mutateState {
                    it.copy(
                        phase = JobPhase.TRANSLATING,
                        cueCount = event.totalCount,
                        liveSrtPath = liveSrtFile.absolutePath,
                        translationProgressText = "Translating (${event.totalCount} EN cues so far)...",
                    )
                }
                maybeNotifyPlayerReady(
                    jobToken = jobToken,
                    isQueuedJob = _state.value.isActiveJobQueued,
                    queueId = _state.value.activeJobQueueId,
                )
                if (event.totalCount == 4 || event.totalCount % 10 == 0) {
                    persistSession()
                }
            }
            is WorkerEvent.OrigCueArrived -> {
                subtitleManager.writeOrigSrt(liveOrigSrtFile)
                bumpLiveSrtRevision()
                mutateState {
                    it.copy(
                        phase = JobPhase.TRANSLATING,
                        origCueCount = event.totalCount,
                        liveOrigSrtPath = liveOrigSrtFile.absolutePath,
                        translationProgressText = "Original subtitles (${event.totalCount} cues)...",
                    )
                }
                if (event.totalCount % 10 == 0) {
                    persistSession()
                }
            }
            is WorkerEvent.TranslitCueArrived -> Unit
            is WorkerEvent.ChunkCompleted -> {
                val chunks = subtitleManager.getCompletedChunks()
                mutateState { it.copy(completedChunks = chunks) }
                persistSession()
            }
            is WorkerEvent.AllDone -> {
                subtitleManager.writeLiveSrt(liveSrtFile)
                if (subtitleManager.origCueCount() > 0) {
                    subtitleManager.writeOrigSrt(liveOrigSrtFile)
                }
                bumpLiveSrtRevision()
                persistSession(wasCompletedOverride = false)
            }
        }
    }

    suspend fun generateWhisperLyricsForTrack(
        track: AudioTrackItem,
        onProgress: (String) -> Unit,
    ): Result<TrackLyricsState> = withContext(Dispatchers.IO) {
        val settings = settingsRepo.settings.value
        val customs = privateStateStore.customModels.value
        val asrId = settings.transcribeModelId.ifBlank {
            AiModelCatalog.normalizeAsrModelId(
                settings.modelId,
                customs,
                includeWhisperJav = settings.whisperJavUnlocked,
            )
        }
        val effTransId = AiModelCatalog.resolveEffectiveTranslateModelId(asrId, settings.translateModelId, customs)
        val strictUncensoredBlocking = SubtitleEngineRouter.isStrictUncensoredLocalBlockingGemini(
            settings = settings,
            asrModelId = asrId,
            translateModelId = effTransId,
            customModels = customs,
        )
        val apiKey = settingsRepo.getGeminiApiKey()
        val useGemini = subtitleEngineRouter != null &&
            SubtitleEngineRouter.shouldUseGeminiForSettings(
                settings = settings,
                apiKey = apiKey,
                durationSec = 0.0,
                customModels = customs,
            )

        if (!useGemini && settings.useCustomTunnel && settings.customTunnelUrl.isNotBlank()) {
            return@withContext Result.failure(
                IllegalStateException("Whisper AI lyrics requires Google Colab T4 mode (disable Custom Tunnel in Settings)."),
            )
        }
        val workDir = File(appContext.cacheDir, "whisper_lyrics_${System.currentTimeMillis()}").apply { mkdirs() }
        var tempInputCopy: File? = null
        var extractedAudio: File? = null
        var runtimeSession: ColabRuntimeSession? = null
        val remoteAudioPath = "/content/subcolab_lyrics_${UUID.randomUUID().toString().take(8)}.m4a"
        val safeProgress: (String) -> Unit = { msg ->
            if (isActive) onProgress(msg)
        }
        try {
            ensureActive()
            safeProgress("Preparing audio track...")
            val inputFile: File = if (!track.filePath.isNullOrBlank() && File(track.filePath).exists()) {
                File(track.filePath)
            } else {
                val uri = Uri.parse(track.uriString)
                val ext = track.ext.ifBlank { "m4a" }
                val tmp = File(workDir, "track_input.$ext")
                appContext.contentResolver.openInputStream(uri)?.use { input ->
                    tmp.outputStream().use { out -> input.copyTo(out) }
                } ?: error("Unable to open audio file for AI lyrics.")
                tempInputCopy = tmp
                tmp
            }

            ensureActive()
            extractedAudio = LocalAudioExtractor.extractAudioFromFile(appContext, inputFile, workDir)
            ensureActive()

            if (useGemini) {
                safeProgress("Gemini AI: Generating synced 3-line lyrics...")
                val gemLyricsResult = subtitleEngineRouter!!.tryGenerateMusicLyricsWithGemini(
                    audioFile = extractedAudio,
                    workDir = workDir,
                    trackTitle = track.title,
                    artistHint = track.artist,
                    qualityMode = settings.subtitleQualityMode,
                    onStatus = safeProgress,
                )
                ensureActive()
                if (gemLyricsResult.isSuccess) {
                    val structuredCues = gemLyricsResult.getOrThrow()
                    val variantMap = LyricsResolver.saveStructuredMusicLyricsCues(
                        context = appContext,
                        track = track,
                        cues = structuredCues,
                    )
                    if (variantMap.isNotEmpty()) {
                        val defaultVar = when {
                            variantMap.containsKey(LyricsVariant.ALL_INTERLEAVED) -> LyricsVariant.ALL_INTERLEAVED
                            variantMap.containsKey(LyricsVariant.ORIGINAL) -> LyricsVariant.ORIGINAL
                            variantMap.containsKey(LyricsVariant.ENGLISH_TRANSLATION) -> LyricsVariant.ENGLISH_TRANSLATION
                            else -> variantMap.keys.first()
                        }
                        return@withContext Result.success(
                            TrackLyricsState(
                                trackId = track.id,
                                sourceLabel = "Gemini AI (Synced 3-Line)",
                                activeVariant = defaultVar,
                                variantLines = variantMap,
                            ),
                        )
                    }
                }
                val gemErr = gemLyricsResult.exceptionOrNull()
                if (gemErr is CancellationException) throw gemErr
                if (settings.processingEngine == ProcessingEngine.GEMINI_ONLY) {
                    return@withContext Result.failure(
                        gemErr ?: IllegalStateException("Gemini AI returned empty music lyrics."),
                    )
                }
                if (settings.useCustomTunnel && settings.customTunnelUrl.isNotBlank()) {
                    return@withContext Result.failure(
                        gemErr ?: IllegalStateException("Gemini lyrics failed and Custom Tunnel does not support Colab Whisper fallback."),
                    )
                }
                AppLogger.w(TAG, "Gemini music lyrics failed (${gemErr?.message}); falling back to Colab Whisper Vocal Boost")
                safeProgress("Gemini unavailable — falling back to Colab Vocal Boost...")
            }

            ensureActive()
            safeProgress("Warming Colab T4 GPU...")
            val runtime = colabClient.ensureWarmT4Runtime { msg -> safeProgress(msg) }
            ensureActive()
            runtimeSession = runtime
            onPrewarmedSession(runtime)

            val kb = extractedAudio.length() / 1024
            safeProgress("Uploading track audio ($kb KB) to T4 GPU...")
            LocalAudioExtractor.assertAudioOnlyFileForColab(extractedAudio)
            colabClient.uploadFile(runtime, extractedAudio, remoteAudioPath)
            ensureActive()

            val workerScript = loadAssetText("colab_worker.py")
            val lyricsOptions = SubtitleRetranslateOptions(
                sourceLang = "auto",
                cleanAudio = true,
                vocalBoost = true,
                includeOriginal = true,
                modelId = WhisperModels.normalize(AiModelCatalog.toWorkerFasterWhisperArg(asrId)),
                beamSize = 5,
                qualityMode = settings.subtitleQualityMode,
                transcribeModelId = asrId,
                translateModelId = effTransId,
            )
            val envVars = linkedMapOf(
                "SUBCOLAB_VIDEO_URL" to "",
                "SUBCOLAB_SOURCE_LANG" to "auto",
                "SUBCOLAB_CLEAN_AUDIO" to "True",
                "SUBCOLAB_VOCAL_BOOST" to "True",
                "SUBCOLAB_BEAM_SIZE" to "5",
                "SUBCOLAB_PLAYER_CLIENT" to "default",
                "SUBCOLAB_MODEL_ID" to WhisperModels.normalize(settings.modelId),
                "SUBCOLAB_EMIT_ORIGINAL" to "True",
                "SUBCOLAB_EMIT_TRANSLIT" to "True",
                "SUBCOLAB_SKIP_COLAB_YT" to "True",
                "SUBCOLAB_LOCAL_AUDIO" to remoteAudioPath,
                "SUBCOLAB_STREAMING_QUEUE" to "False",
                "SUBCOLAB_JOB_ID" to "",
                "SUBCOLAB_DOWNLOAD_MP4_ONLY" to "False",
                "SUBCOLAB_VIDEO_TITLE" to track.title,
            ).apply {
                putAll(buildWorkerModelEnvVars(lyricsOptions))
            }

            val localSubMgr = SubtitleManager()
            colabClient.executeWorkerWithAutoRecover(
                workerScript = workerScript,
                envVars = envVars,
                initialSession = runtime,
                onStatus = { msg -> safeProgress(msg) },
                onOutputLine = { rawLine ->
                    if (!isActive) return@executeWorkerWithAutoRecover
                    when (val ev = localSubMgr.processLine(rawLine)) {
                        is WorkerEvent.Status -> safeProgress(ev.message)
                        is WorkerEvent.OrigCueArrived -> safeProgress("Transcribing lyrics (${ev.totalCount} lines)...")
                        is WorkerEvent.CueArrived -> safeProgress("Translating lyrics (${ev.totalCount} lines)...")
                        is WorkerEvent.TranslitCueArrived -> safeProgress("Generating transliteration (${ev.totalCount} lines)...")
                        else -> Unit
                    }
                },
            )
            ensureActive()

            val origCues = localSubMgr.getSortedOrigCues()
            val enCues = localSubMgr.getSortedCues()
            val translitCues = localSubMgr.getSortedTranslitCues()

            val enrichedVariantMap: Map<LyricsVariant, List<com.subcolab.android.model.LyricsLine>>? =
                if (!strictUncensoredBlocking &&
                    origCues.isNotEmpty() &&
                    subtitleEngineRouter != null &&
                    settings.processingEngine != ProcessingEngine.COLAB_ONLY &&
                    !apiKey.isNullOrBlank()
                ) {
                    safeProgress("Refining romanization & English with Gemini AI...")
                    subtitleEngineRouter.tryEnrichWhisperMusicCuesTextOnly(
                        origCues = origCues,
                        fallbackEnCues = enCues,
                        trackTitle = track.title,
                        qualityMode = settings.subtitleQualityMode,
                    ).getOrNull()?.takeIf { it.isNotEmpty() }?.let { enriched ->
                        ensureActive()
                        LyricsResolver.saveStructuredMusicLyricsCues(appContext, track, enriched)
                    }
                } else null

            ensureActive()
            val variantMap = enrichedVariantMap ?: LyricsResolver.saveWhisperLyricsCues(
                context = appContext,
                track = track,
                origCues = origCues,
                enCues = enCues,
                translitCues = translitCues,
            )
            if (variantMap.isEmpty()) {
                return@withContext Result.failure(
                    IllegalStateException("Whisper AI returned no spoken/sung lyrics lines for this track."),
                )
            }
            val defaultVar = when {
                variantMap.containsKey(LyricsVariant.ALL_INTERLEAVED) -> LyricsVariant.ALL_INTERLEAVED
                variantMap.containsKey(LyricsVariant.ORIGINAL) -> LyricsVariant.ORIGINAL
                variantMap.containsKey(LyricsVariant.ENGLISH_TRANSLATION) -> LyricsVariant.ENGLISH_TRANSLATION
                else -> variantMap.keys.first()
            }
            Result.success(
                TrackLyricsState(
                    trackId = track.id,
                    sourceLabel = if (enrichedVariantMap != null) {
                        "Whisper + Gemini (${localSubMgr.detectedOrigLang?.uppercase() ?: "Auto"})"
                    } else {
                        "Whisper AI (${localSubMgr.detectedOrigLang?.uppercase() ?: "Auto"})"
                    },
                    activeVariant = defaultVar,
                    variantLines = variantMap,
                ),
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            AppLogger.e(TAG, "generateWhisperLyricsForTrack failed", t)
            Result.failure(t)
        } finally {
            runtimeSession?.let { s ->
                scope.launch(Dispatchers.IO) {
                    runCatching { colabClient.deleteRemoteFile(s, remoteAudioPath) }
                }
            }
            runCatching { tempInputCopy?.delete() }
            runCatching { extractedAudio?.delete() }
            runCatching { workDir.deleteRecursively() }
        }
    }

    suspend fun enrichExistingLyricsForTrack(
        track: AudioTrackItem,
        originalLines: List<LyricsLine>,
        onProgress: (String) -> Unit,
    ): Result<TrackLyricsState> = withContext(Dispatchers.IO) {
        if (originalLines.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("No lyrics lines available to translate."))
        }
        val safeProgress: (String) -> Unit = { msg ->
            if (isActive) onProgress(msg)
        }
        try {
            ensureActive()
            val settings = settingsRepo.settings.value
            val customs = privateStateStore.customModels.value
            val asrId = settings.transcribeModelId.ifBlank {
                AiModelCatalog.normalizeAsrModelId(
                    settings.modelId,
                    customs,
                    includeWhisperJav = settings.whisperJavUnlocked,
                )
            }
            val effTransId = AiModelCatalog.resolveEffectiveTranslateModelId(asrId, settings.translateModelId, customs)
            val strictUncensoredBlocking = SubtitleEngineRouter.isStrictUncensoredLocalBlockingGemini(
                settings = settings,
                asrModelId = asrId,
                translateModelId = effTransId,
                customModels = customs,
            )
            if (strictUncensoredBlocking) {
                return@withContext Result.failure(
                    IllegalStateException(
                        "Strict Uncensored Local mode ($asrId + $effTransId) blocks cloud lyrics enrichment. Enable Cloud Fallback in Settings to translate existing lines via Gemini/GTX.",
                    ),
                )
            }
            val apiKey = settingsRepo.getGeminiApiKey()
            val canUseGemini = subtitleEngineRouter != null &&
                settings.processingEngine != ProcessingEngine.COLAB_ONLY &&
                !apiKey.isNullOrBlank()

            var usedGemini = false
            var enrichedByIdx: Map<Int, Pair<String, String>>? = null

            if (canUseGemini) {
                safeProgress("Translating & transliterating with Gemini AI...")
                val gemResult = subtitleEngineRouter!!.tryTranslateAndTransliterateExistingLines(
                    lines = originalLines.map { it.text },
                    trackTitle = track.title,
                    qualityMode = settings.subtitleQualityMode,
                    onStatus = safeProgress,
                )
                ensureActive()
                if (gemResult.isSuccess) {
                    enrichedByIdx = gemResult.getOrNull()
                    usedGemini = true
                } else {
                    val err = gemResult.exceptionOrNull()
                    if (err is CancellationException) throw err
                    if (settings.processingEngine == ProcessingEngine.GEMINI_ONLY) {
                        return@withContext Result.failure(
                            err ?: IllegalStateException("Gemini translation failed."),
                        )
                    }
                    AppLogger.w(TAG, "Gemini line enrichment failed (${err?.message}); falling back to quick Google Translate + Romanization")
                }
            }

            ensureActive()
            if (enrichedByIdx.isNullOrEmpty()) {
                safeProgress("Translating & romanizing lyrics...")
                enrichedByIdx = LyricsResolver.translateAndRomanizeViaGoogleGtx(
                    lines = originalLines,
                    onProgress = safeProgress,
                )
            }
            ensureActive()

            val (origOut, enOut, trOut) = LyricsResolver.mergeTranslatedLinesPreservingTimestamps(
                originalLines = originalLines,
                enrichedByIdx = enrichedByIdx,
            )
            val variantMap = LyricsResolver.saveLyricsVariantsPreservingTimestamps(
                context = appContext,
                track = track,
                origLines = origOut,
                enLines = enOut,
                translitLines = trOut,
            )
            if (variantMap.isEmpty()) {
                return@withContext Result.failure(IllegalStateException("Could not save translated lyrics."))
            }
            val defaultVar = when {
                variantMap.containsKey(LyricsVariant.ALL_INTERLEAVED) -> LyricsVariant.ALL_INTERLEAVED
                variantMap.containsKey(LyricsVariant.ENGLISH_TRANSLATION) -> LyricsVariant.ENGLISH_TRANSLATION
                else -> variantMap.keys.first()
            }
            val isTimed = origOut.any { it.startMs >= 0L }
            val label = buildString {
                if (isTimed) append("Synced ")
                append(if (usedGemini) "Translated + Transliterated (Gemini)" else "Translated + Transliterated")
            }
            Result.success(
                TrackLyricsState(
                    trackId = track.id,
                    sourceLabel = label,
                    activeVariant = defaultVar,
                    variantLines = variantMap,
                ),
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            AppLogger.e(TAG, "enrichExistingLyricsForTrack failed", t)
            Result.failure(t)
        }
    }

    suspend fun cancelWhisperLyrics() {
        val settings = settingsRepo.settings.value
        runCatching {
            colabClient.sendAbortSignal(
                useCustomTunnel = settings.useCustomTunnel,
                customTunnelUrl = settings.customTunnelUrl,
                customTunnelToken = settings.customTunnelToken,
            )
        }
    }

    private fun handlePipelineFailure(
        jobToken: Long,
        t: Throwable,
        fromExternalShare: Boolean,
        resumableUrl: String? = null,
        resumableMaxHeight: Int = 720,
        resumableIsAudio: Boolean = false,
        resumableFormatId: String? = null,
    ) {
        if (!isJobCurrent(jobToken)) {
            AppLogger.i(TAG, "Ignoring failure from superseded job #$jobToken (${t::class.simpleName}: ${t.message})")
            return
        }
        val msg = t.message ?: t::class.simpleName ?: "Unknown error"
        AppLogger.e(TAG, "Pipeline failed", t)
        val curBefore = _state.value
        val failUrl = curBefore.currentUrl
        if (curBefore.mode == WorkflowMode.LOCAL_VIDEO_SUBTITLES || UrlUnwrapper.isValidVideoUrl(failUrl)) {
            val resEx = findResumableException(t)
            val resolvedPackId = curBefore.activePackId
                ?: curBefore.savedPacks.firstOrNull {
                    it.isLocalVideo == (curBefore.mode == WorkflowMode.LOCAL_VIDEO_SUBTITLES) && it.sourceUrl == failUrl
                }?.effectiveId
                ?: UUID.randomUUID().toString().take(12)
            val rescuedPath = if (resEx != null) {
                rescuePartialDownloadForResume(
                    packId = resolvedPackId,
                    resumableEx = resEx,
                    isAudio = resumableIsAudio,
                )
            } else null

            recordErrorPack(
                url = failUrl,
                mode = curBefore.mode,
                errorSummary = msg,
                overridePackId = resolvedPackId,
                overrideTitle = curBefore.titleSlug.takeIf { it.isNotBlank() && !it.startsWith("SUBCOLAB_Media_") },
                failedDownloadUrl = if (rescuedPath != null) (resumableUrl ?: failUrl) else null,
                failedOutputPath = rescuedPath,
                failedFormatId = resumableFormatId,
                failedMaxHeight = resumableMaxHeight,
                failedIsAudio = resumableIsAudio,
                failedProgressPercent = resEx?.lastProgressPercent ?: -1,
            )
        }
        val needsColabAuth = ColabClient.isColabAuthError(t)
        mutateState {
            it.copy(
                phase = JobPhase.ERROR,
                statusMessage = "Error: $msg",
                errorMessage = msg,
                requiresColabAuth = needsColabAuth,
                activePackId = null,
                isReadyPromptVisible = false,
                downloadPercent = -1,
                downloadSpeedText = null,
                downloadEtaText = null,
                bannerEventId = newBannerEventId(),
                savePackStatus = if (it.savePackStatus == SavePackStatus.SAVING) SavePackStatus.ERROR else it.savePackStatus,
            )
        }
        persistSession(wasCompletedOverride = false)
        updateNotification(
            if (fromExternalShare) "SUBCOLAB — Download/Translation Failed" else "SUBCOLAB — Error",
            msg,
            ongoing = false,
        )
    }

    private fun appendLog(line: String) {
        AppLogger.i(TAG, line)
        mutateState { current ->
            current.copy(logTail = (current.logTail + line).takeLast(30))
        }
    }

    private fun updateNotification(title: String, body: String, ongoing: Boolean) {
        notificationCallback?.invoke(title, body, ongoing)
    }

    private fun loadAssetText(name: String): String {
        return appContext.assets.open(name).bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    private fun resolveSyncSourceFingerprintMeta(
        uriString: String?,
        filePath: String?,
        fallbackDurationMs: Long,
    ): Pair<Long, Long> {
        if (!filePath.isNullOrBlank()) {
            val f = File(filePath)
            if (f.exists() && f.isFile) {
                return f.length().coerceAtLeast(0L) to f.lastModified().coerceAtLeast(0L)
            }
        }
        if (!uriString.isNullOrBlank()) {
            val uri = runCatching { android.net.Uri.parse(uriString) }.getOrNull()
            if (uri != null) {
                if (uri.scheme.equals("file", ignoreCase = true) && !uri.path.isNullOrBlank()) {
                    val f = File(uri.path!!)
                    if (f.exists() && f.isFile) {
                        return f.length().coerceAtLeast(0L) to f.lastModified().coerceAtLeast(0L)
                    }
                }
                if (uri.scheme.equals("content", ignoreCase = true)) {
                    val queried = runCatching {
                        appContext.contentResolver.query(
                            uri,
                            arrayOf(
                                OpenableColumns.SIZE,
                                android.provider.DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                            ),
                            null,
                            null,
                            null,
                        )?.use { cursor ->
                            if (cursor.moveToFirst()) {
                                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                                val modIdx = cursor.getColumnIndex(android.provider.DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                                val sz = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                                val mod = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else 0L
                                sz.coerceAtLeast(0L) to mod.coerceAtLeast(0L)
                            } else {
                                null
                            }
                        }
                    }.getOrNull()
                    if (queried != null && (queried.first > 0L || queried.second > 0L)) {
                        return queried
                    }
                }
            }
        }
        return fallbackDurationMs.coerceAtLeast(0L) to 0L
    }

    fun cancelAudiobookSync(onlyBookId: String? = null, reason: String = "user_cancel") {
        val activeId = _audiobookSyncState.value.activeBookId
        if (onlyBookId != null && activeId != null && activeId != onlyBookId) return
        audiobookCancelRequested.set(true)
        val targetIdToClean = onlyBookId ?: activeId
        val wasRunning = audiobookSyncRunning.get() || audiobookSyncJob?.isActive == true
        if (wasRunning && audiobookCancelLogged.compareAndSet(false, true)) {
            AppLogger.i(
                TAG,
                com.subcolab.android.model.EbookSyncHelpers.formatColabLifecycleLog(
                    com.subcolab.android.model.ColabLifecycleEvent.T4_JOB_CANCELLED,
                    reason,
                ),
            )
        }
        audiobookFfmpegProcessRef.getAndSet(null)?.let { proc ->
            if (proc.isAlive) runCatching { proc.destroyForcibly() }
        }
        audiobookSyncJob?.cancel()
        audiobookSyncJob = null
        audiobookSyncRunning.set(false)
        if (!targetIdToClean.isNullOrBlank()) {
            com.subcolab.android.media.SyncStagingManager.deleteStagingDir(
                com.subcolab.android.media.SyncStagingManager.stagingDirForItem(appContext.cacheDir, targetIdToClean),
            )
        }
        _audiobookSyncState.value = com.subcolab.android.model.AudiobookSyncJobState(
            activeBookId = null,
            isRunning = false,
            isCancelled = true,
            statusText = "",
        )
        stopSyncForegroundServiceSafe()
        scheduleIdleColabShutdownIfConnected()
    }

    fun startAudiobookSync(
        bookId: String,
        rangeStartMs: Long = 0L,
        rangeDurationMs: Long = 0L,
        jobMode: com.subcolab.android.model.AudiobookSyncJobMode = com.subcolab.android.model.AudiobookSyncJobMode.EBOOK_CTC,
    ) {
        val book = privateStateStore.getAudiobookById(bookId) ?: return
        if (book.chapters.isEmpty()) return
        val effectiveJobMode = if (jobMode == com.subcolab.android.model.AudiobookSyncJobMode.EBOOK_CTC && !book.hasAttachedEbook) {
            com.subcolab.android.model.AudiobookSyncJobMode.TRANSCRIPT_WHISPER
        } else {
            jobMode
        }
        val isTranscriptJob = effectiveJobMode == com.subcolab.android.model.AudiobookSyncJobMode.TRANSCRIPT_WHISPER
        if (isColabJobActive()) {
            _audiobookSyncState.value = com.subcolab.android.model.AudiobookSyncJobState(
                activeBookId = bookId,
                isRunning = false,
                jobMode = effectiveJobMode,
                errorMessage = "Another Colab GPU job is currently running. Please wait or cancel it first.",
            )
            return
        }
        val isQuickSync = rangeDurationMs > 0L
        val (effectiveWinStartMs, effectiveWinDurMs) = if (isQuickSync) {
            com.subcolab.android.model.EbookSyncHelpers.computeQuickSyncRangeFromStart(
                totalDurationMs = book.resolvedTotalDurationMs,
                windowMs = rangeDurationMs,
            )
        } else {
            0L to 0L
        }
        cancelIdleColabShutdownTimer()
        audiobookSyncJob?.cancel()
        audiobookCancelRequested.set(false)
        audiobookCancelLogged.set(false)
        audiobookSyncRunning.set(true)
        if (isQuickSync) {
            AppLogger.i(
                TAG,
                "QUICK_SYNC_WINDOW encode_start_ms=$effectiveWinStartMs chunk_dur_ms=$effectiveWinDurMs",
            )
        }
        val notifTitle = when {
            isTranscriptJob && isQuickSync -> "Transcript (15m): ${book.title.take(28)}"
            isTranscriptJob -> "Transcript (Whisper): ${book.title.take(26)}"
            isQuickSync -> "Sync eBook (15m): ${book.title.take(28)}"
            else -> "Sync eBook (CTC): ${book.title.take(28)}"
        }
        // Promote on-demand FGS + bounded PARTIAL_WAKE_LOCK immediately so screen-off encoding runs at full speed.
        startSyncForegroundServiceSafe(notifTitle, "Preparing compressed speech audio…")
        audiobookSyncJob = scope.launch(Dispatchers.IO) {
            val stagingDir = com.subcolab.android.media.SyncStagingManager.stagingDirForItem(appContext.cacheDir, book.id)
            val tempEbookDir = File(appContext.cacheDir, "abook_ebook_tmp_${System.nanoTime()}")
            val safeBookId = book.id.replace(Regex("[^a-zA-Z0-9_]"), "_").take(24)
            // Deterministic per-book dir so same-VM retries (auto or manual) skip re-uploading existing files.
            val remoteRoot = "subcolab_abook_${safeBookId}"
            val remoteFilesToClean = ArrayList<String>()
            var activeSession: ColabRuntimeSession? = null
            var encodeSucceeded = false
            var syncSucceeded = false
            var wasCancelled = false
            try {
                // Phase 1: Reuse verified staged audio chunks on Retry, otherwise encode ALL speech chunks locally FIRST (do NOT wake/allocate T4 yet!).
                AppLogger.i(
                    TAG,
                    com.subcolab.android.model.EbookSyncHelpers.formatColabLifecycleLog(
                        com.subcolab.android.model.ColabLifecycleEvent.SYNC_ENCODE_START,
                        "book=$safeBookId mode=${if (isTranscriptJob) "transcript_whisper" else "ebook_ctc"}",
                    ),
                )
                _audiobookSyncState.value = com.subcolab.android.model.AudiobookSyncJobState(
                    activeBookId = book.id,
                    isRunning = true,
                    jobMode = effectiveJobMode,
                    statusText = "Preparing compressed speech audio…",
                    progressFraction = 0.05f,
                )
                val encoder = com.subcolab.android.media.AudiobookAudioPrep.selectSpeechEncoder(appContext)
                val chunkMetaList = org.json.JSONArray()
                val uploadJobs = ArrayList<Triple<File, String, Long>>()
                val totalBookMs = book.resolvedTotalDurationMs
                var totalEncodedBytes = 0L

                val (srcSize, srcLastMod) = if (book.isMultiFileBook) {
                    val metas = book.chapters.map { ch ->
                        resolveSyncSourceFingerprintMeta(ch.uriString, ch.filePath, ch.durationMs)
                    }
                    metas.sumOf { it.first } to (metas.maxOfOrNull { it.second } ?: 0L)
                } else {
                    val primaryCh = book.chapters.first()
                    resolveSyncSourceFingerprintMeta(primaryCh.uriString, primaryCh.filePath, totalBookMs)
                }
                val windowTag = if (isQuickSync) ":q=${effectiveWinStartMs}:${effectiveWinDurMs}" else ":full"
                val modeTag = if (isTranscriptJob) ":whisper" else ":ctc"
                val fingerprint = com.subcolab.android.media.SyncStagingManager.buildFingerprint(
                    itemId = book.id,
                    fileSizeBytes = srcSize,
                    lastModifiedMs = srcLastMod,
                    encoderName = encoder.encoderName,
                    bitrate = encoder.bitrate,
                    extraTag = (if (book.isMultiFileBook) "multi:${book.chapters.size}:$totalBookMs" else "single:$totalBookMs") + windowTag + modeTag,
                )

                val reusableChunks = com.subcolab.android.media.SyncStagingManager.loadReusableChunks(stagingDir, fingerprint)
                if (reusableChunks != null) {
                    val reuseMsg = "Reusing ${reusableChunks.size} staged audio chunk${if (reusableChunks.size == 1) "" else "s"}…"
                    AppLogger.i(TAG, reuseMsg)
                    _audiobookSyncState.value = _audiobookSyncState.value.copy(
                        statusText = reuseMsg,
                        progressFraction = 0.30f,
                    )
                    updateSyncForegroundServiceSafe(notifTitle, reuseMsg)
                    reusableChunks.forEach { st ->
                        val localFile = File(stagingDir, st.fileName)
                        totalEncodedBytes += localFile.length().coerceAtLeast(0L)
                        val remoteChunk = "$remoteRoot/${st.fileName}"
                        uploadJobs.add(Triple(localFile, remoteChunk, st.offsetMs))
                        chunkMetaList.put(
                            org.json.JSONObject()
                                .put("path", remoteChunk)
                                .put("offsetMs", st.offsetMs)
                                .put("durationMs", st.durationMs),
                        )
                    }
                    encodeSucceeded = true
                } else {
                    com.subcolab.android.media.SyncStagingManager.deleteStagingDir(stagingDir)
                    stagingDir.mkdirs()
                    val stagedList = ArrayList<com.subcolab.android.media.StagedSyncChunk>()
                    if (book.isMultiFileBook) {
                        var runningOffsetMs = 0L
                        val winEndMs = if (isQuickSync) effectiveWinStartMs + effectiveWinDurMs else Long.MAX_VALUE
                        book.chapters.forEachIndexed { idx, ch ->
                            currentCoroutineContext().ensureActive()
                            val chDurMs = ch.durationMs.coerceAtLeast(0L)
                            val chStartMs = runningOffsetMs
                            val chEndMs = chStartMs + chDurMs
                            runningOffsetMs = chEndMs
                            if (isQuickSync && (chEndMs <= effectiveWinStartMs || chStartMs >= winEndMs)) {
                                return@forEachIndexed
                            }
                            val sliceStartMs = if (isQuickSync) (effectiveWinStartMs - chStartMs).coerceAtLeast(0L) else 0L
                            val sliceDurMs = if (isQuickSync) {
                                val clippedEnd = minOf(chEndMs, winEndMs) - chStartMs
                                (clippedEnd - sliceStartMs).coerceAtLeast(0L)
                            } else {
                                0L
                            }
                            val outOffsetMs = chStartMs + sliceStartMs
                            val outDurMs = if (isQuickSync && sliceDurMs > 0L) sliceDurMs else chDurMs
                            val statusMsg = "Encoding chapter ${idx + 1}/${book.chapters.size} (${encoder.encoderName})…"
                            _audiobookSyncState.value = _audiobookSyncState.value.copy(
                                statusText = statusMsg,
                                progressFraction = 0.05f + 0.25f * (idx.toFloat() / book.chapters.size.coerceAtLeast(1)),
                            )
                            updateSyncForegroundServiceSafe(notifTitle, statusMsg)
                            val chunkFile = File(stagingDir, "ch_${idx}.${encoder.extension}")
                            val ok = com.subcolab.android.media.AudiobookAudioPrep.encodeSpeechChunk(
                                context = appContext,
                                uriString = ch.uriString,
                                filePath = ch.filePath,
                                startMs = sliceStartMs,
                                durationMs = sliceDurMs,
                                outputFile = chunkFile,
                                encoder = encoder,
                                activeProcessRef = audiobookFfmpegProcessRef,
                            )
                            if (!ok) error("Failed to compress chapter ${idx + 1} audio.")
                            totalEncodedBytes += chunkFile.length().coerceAtLeast(0L)
                            val remoteChunk = "$remoteRoot/ch_${idx}.${encoder.extension}"
                            uploadJobs.add(Triple(chunkFile, remoteChunk, outOffsetMs))
                            stagedList.add(
                                com.subcolab.android.media.StagedSyncChunk(
                                    fileName = chunkFile.name,
                                    offsetMs = outOffsetMs,
                                    durationMs = outDurMs,
                                ),
                            )
                            chunkMetaList.put(
                                org.json.JSONObject()
                                    .put("path", remoteChunk)
                                    .put("offsetMs", outOffsetMs)
                                    .put("durationMs", outDurMs),
                            )
                        }
                        if (uploadJobs.isEmpty()) error("No audio chapter overlaps the selected Quick Sync window.")
                    } else {
                        val primaryCh = book.chapters.first()
                        val encodeMsg = if (isQuickSync) {
                            "Encoding Quick Sync 15m slice (${encoder.encoderName} ${encoder.bitrate})…"
                        } else {
                            "Encoding audio in single pass (${encoder.encoderName} ${encoder.bitrate})…"
                        }
                        _audiobookSyncState.value = _audiobookSyncState.value.copy(
                            statusText = encodeMsg,
                            progressFraction = 0.08f,
                        )
                        updateSyncForegroundServiceSafe(notifTitle, encodeMsg)
                        val segments = com.subcolab.android.media.AudiobookAudioPrep.encodeSpeechSegmentsSinglePass(
                            context = appContext,
                            uriString = primaryCh.uriString,
                            filePath = primaryCh.filePath,
                            outputDir = stagingDir,
                            encoder = encoder,
                            activeProcessRef = audiobookFfmpegProcessRef,
                            rangeStartMs = if (isQuickSync) effectiveWinStartMs else 0L,
                            rangeDurationMs = if (isQuickSync) effectiveWinDurMs else totalBookMs,
                            segmentTimeSec = 1800,
                            filePrefix = "part_",
                            onSegmentProgress = { segCount, elapsedSec ->
                                val msg = "Encoding audio ($segCount part${if (segCount == 1) "" else "s"} ready, ${elapsedSec}s)…"
                                _audiobookSyncState.value = _audiobookSyncState.value.copy(
                                    statusText = msg,
                                    progressFraction = (_audiobookSyncState.value.progressFraction + 0.01f).coerceAtMost(0.28f),
                                )
                                updateSyncForegroundServiceSafe(notifTitle, msg)
                            },
                        )
                        if (segments.isEmpty()) error("Failed to compress audiobook audio.")
                        segments.forEach { seg ->
                            totalEncodedBytes += seg.file.length().coerceAtLeast(0L)
                            val remoteChunk = "$remoteRoot/${seg.file.name}"
                            uploadJobs.add(Triple(seg.file, remoteChunk, seg.offsetMs))
                            stagedList.add(
                                com.subcolab.android.media.StagedSyncChunk(
                                    fileName = seg.file.name,
                                    offsetMs = seg.offsetMs,
                                    durationMs = seg.durationMs,
                                ),
                            )
                            chunkMetaList.put(
                                org.json.JSONObject()
                                    .put("path", remoteChunk)
                                    .put("offsetMs", seg.offsetMs)
                                    .put("durationMs", seg.durationMs),
                            )
                        }
                    }
                    com.subcolab.android.media.SyncStagingManager.saveManifest(stagingDir, fingerprint, stagedList)
                    encodeSucceeded = true
                }

                // Stage attached eBook only for CTC alignment (Transcript runs skip uploading eBook).
                var stagedEbookFile: File? = null
                var remoteEbookPath = ""
                var ebookExt = ""
                if (!isTranscriptJob && book.hasAttachedEbook && !book.ebookUriString.isNullOrBlank()) {
                    tempEbookDir.mkdirs()
                    val fmt = book.ebookFormat ?: com.subcolab.android.model.EbookFormat.EPUB
                    ebookExt = fmt.name.lowercase()
                    val tempBook = File(tempEbookDir, "attached.$ebookExt")
                    val uri = android.net.Uri.parse(book.ebookUriString)
                    val copied = runCatching {
                        appContext.contentResolver.openInputStream(uri)?.use { input ->
                            tempBook.outputStream().use { out -> input.copyTo(out) }
                        } != null && tempBook.exists() && tempBook.length() > 0L
                    }.getOrDefault(false)
                    if (copied) {
                        stagedEbookFile = tempBook
                        remoteEbookPath = "$remoteRoot/attached.$ebookExt"
                    }
                }

                AppLogger.i(
                    TAG,
                    com.subcolab.android.model.EbookSyncHelpers.formatColabLifecycleLog(
                        com.subcolab.android.model.ColabLifecycleEvent.SYNC_ENCODE_DONE,
                        com.subcolab.android.model.EbookSyncHelpers.formatEncodeDoneDetail(uploadJobs.size, totalEncodedBytes),
                    ),
                )

                // Phase 2: All chunks are ready locally — NOW allocate/wake Colab T4 and upload.
                check(!com.subcolab.android.model.EbookSyncHelpers.shouldAllocateT4BeforeEncoding())
                val remoteOutputPath = if (isTranscriptJob) "$remoteRoot/transcript.json" else "$remoteRoot/ebook_sync.json"
                val workerScript = loadAssetText("audiobook_sync_worker.py")
                val envVars = linkedMapOf(
                    "AUDIOBOOK_SYNC_MODE" to (if (isTranscriptJob) "transcript_whisper" else "ebook_ctc"),
                    "AUDIOBOOK_SYNC_AUDIO_LIST" to chunkMetaList.toString(),
                    "AUDIOBOOK_SYNC_EBOOK_PATH" to remoteEbookPath,
                    "AUDIOBOOK_SYNC_EBOOK_FORMAT" to ebookExt,
                    "AUDIOBOOK_SYNC_OUTPUT_PATH" to remoteOutputPath,
                    "AUDIOBOOK_SYNC_LANG" to "",
                    "AUDIOBOOK_SYNC_WINDOW_OFFSET_MS" to (if (isQuickSync) effectiveWinStartMs.toString() else "0"),
                )

                var readyRemotePath: String? = null
                var scannedFallback = false
                var fallbackNotice: String? = null
                var workerError: String? = null
                var lastCtcStatus = if (isTranscriptJob) "skipped" else "unknown"
                var lastCtcReason = if (isTranscriptJob) "USER_REQUESTED_WHISPER" else "none"

                _audiobookSyncState.value = _audiobookSyncState.value.copy(
                    statusText = "Connecting to Colab T4 GPU…",
                    progressFraction = 0.35f,
                )
                updateSyncForegroundServiceSafe(notifTitle, "Connecting to Colab T4 GPU…")

                colabClient.executeWorkerWithAutoRecover(
                    workerScript = workerScript,
                    envVars = envVars,
                    onStatus = { status ->
                        _audiobookSyncState.value = _audiobookSyncState.value.copy(statusText = status)
                        updateSyncForegroundServiceSafe(notifTitle, status)
                    },
                    onBeforeExecute = { session ->
                        activeSession = session
                        onPrewarmedSession(session)
                        AppLogger.i(
                            TAG,
                            com.subcolab.android.model.EbookSyncHelpers.formatColabLifecycleLog(
                                com.subcolab.android.model.ColabLifecycleEvent.T4_UPLOAD_START,
                                "files=${uploadJobs.size + if (stagedEbookFile != null) 1 else 0}",
                            ),
                        )
                        // Keep staged local chunks intact until finally so auto-recover & user Retry skip re-encoding!
                        uploadJobs.forEachIndexed { idx, (localFile, remotePath, _) ->
                            currentCoroutineContext().ensureActive()
                            val upMsg = "Uploading audio ${idx + 1}/${uploadJobs.size}…"
                            _audiobookSyncState.value = _audiobookSyncState.value.copy(
                                statusText = upMsg,
                                progressFraction = 0.38f + 0.22f * (idx.toFloat() / uploadJobs.size.coerceAtLeast(1)),
                            )
                            updateSyncForegroundServiceSafe(notifTitle, upMsg)
                            colabClient.uploadFile(session, localFile, remotePath)
                            remoteFilesToClean.add(remotePath)
                        }
                        if (stagedEbookFile != null && remoteEbookPath.isNotEmpty()) {
                            _audiobookSyncState.value = _audiobookSyncState.value.copy(statusText = "Uploading eBook to Colab…")
                            updateSyncForegroundServiceSafe(notifTitle, "Uploading eBook to Colab…")
                            colabClient.uploadFile(session, stagedEbookFile, remoteEbookPath)
                            remoteFilesToClean.add(remoteEbookPath)
                        }
                        _audiobookSyncState.value = _audiobookSyncState.value.copy(
                            statusText = "Running sync on Colab T4…",
                            progressFraction = 0.65f,
                        )
                        updateSyncForegroundServiceSafe(notifTitle, "Running sync on Colab T4…")
                    },
                    onOutputLine = { line ->
                        when {
                            line.startsWith("@@SUBCOLAB_STATUS@@") -> {
                                val msg = line.removePrefix("@@SUBCOLAB_STATUS@@").trim()
                                if (com.subcolab.android.model.EbookSyncHelpers.shouldForwardColabStatusToLog(msg)) {
                                    AppLogger.i(TAG, "COLAB_STAGE $msg")
                                }
                                _audiobookSyncState.value = _audiobookSyncState.value.copy(
                                    statusText = msg,
                                    progressFraction = maxOf(_audiobookSyncState.value.progressFraction, 0.72f),
                                )
                                updateSyncForegroundServiceSafe(notifTitle, msg)
                            }
                            line.startsWith("@@SUBCOLAB_CTC_STATUS@@") || line.trimStart().startsWith("CTC_REASON=") -> {
                                com.subcolab.android.model.EbookSyncHelpers.parseCtcStatusLine(line)?.let { parsedStatus ->
                                    lastCtcStatus = parsedStatus.status
                                    lastCtcReason = parsedStatus.reason
                                    if (parsedStatus.status != "ok" && parsedStatus.status != "skipped") {
                                        AppLogger.w(TAG, "CTC_REASON=${parsedStatus.reason}")
                                    } else {
                                        AppLogger.i(TAG, "CTC_STATUS status=${parsedStatus.status} reason=${parsedStatus.reason}")
                                    }
                                }
                            }
                            line.startsWith("@@SUBCOLAB_MMS_FA_FALLBACK@@") -> {
                                val reason = line.removePrefix("@@SUBCOLAB_MMS_FA_FALLBACK@@").trim()
                                lastCtcStatus = "failed"
                                lastCtcReason = reason.ifBlank { lastCtcReason }
                                AppLogger.w(TAG, "CTC_REASON=$lastCtcReason")
                            }
                            line.startsWith("@@SUBCOLAB_SYNC_SUMMARY@@") -> {
                                AppLogger.i(TAG, line.removePrefix("@@SUBCOLAB_SYNC_SUMMARY@@").trim().let { "PY_SYNC_SUMMARY $it" })
                            }
                            com.subcolab.android.model.EbookSyncHelpers.shouldForwardWorkerLineToLog(line) -> {
                                AppLogger.i(TAG, line.trim())
                            }
                            line.startsWith("@@SUBCOLAB_SCANNED_PDF_FALLBACK@@") -> {
                                scannedFallback = true
                                lastCtcStatus = "failed"
                                lastCtcReason = "SCANNED_PDF"
                                fallbackNotice = line.removePrefix("@@SUBCOLAB_SCANNED_PDF_FALLBACK@@").trim()
                                AppLogger.w(TAG, "SCANNED_PDF_FALLBACK CTC_REASON=SCANNED_PDF $fallbackNotice")
                                _audiobookSyncState.value = _audiobookSyncState.value.copy(
                                    scannedPdfFallback = true,
                                    ctcReason = "SCANNED_PDF",
                                    notice = fallbackNotice,
                                    statusText = fallbackNotice ?: "Scanned PDF detected.",
                                )
                            }
                            line.startsWith("@@SUBCOLAB_SYNC_RESULT_READY@@") -> {
                                readyRemotePath = line.removePrefix("@@SUBCOLAB_SYNC_RESULT_READY@@").trim().ifBlank { remoteOutputPath }
                            }
                            line.startsWith("@@SUBCOLAB_ERROR@@") -> {
                                workerError = line.removePrefix("@@SUBCOLAB_ERROR@@").trim()
                                AppLogger.e(TAG, "COLAB_WORKER_ERROR $workerError")
                            }
                        }
                    },
                )

                if (workerError != null) error(workerError!!)
                val targetRemote = readyRemotePath ?: remoteOutputPath
                remoteFilesToClean.add(targetRemote)

                val syncDir = File(appContext.filesDir, com.subcolab.android.model.EbookSyncHelpers.AUDIOBOOK_SYNC_DIR_NAME).apply { mkdirs() }
                // Losslessly migrate legacy sync_map.json before writing separated output so nothing is lost.
                com.subcolab.android.model.EbookSyncHelpers.migrateLegacySyncMapFiles(syncDir, book.id, book.syncMapPath)
                val tmpDownload = File(appContext.cacheDir, "abook_dl_${System.nanoTime()}.json")
                val session = activeSession ?: colabClient.activeSession ?: error("Colab session lost before downloading sync map.")
                _audiobookSyncState.value = _audiobookSyncState.value.copy(
                    statusText = if (isTranscriptJob) "Downloading transcript…" else "Downloading eBook sync map…",
                    progressFraction = 0.92f,
                )
                updateSyncForegroundServiceSafe(notifTitle, if (isTranscriptJob) "Downloading transcript…" else "Downloading eBook sync map…")
                val parsed = try {
                    colabClient.downloadRemoteFile(session, targetRemote, tmpDownload)
                    com.subcolab.android.model.EbookSyncHelpers.parseSyncMapJson(tmpDownload.readText(Charsets.UTF_8)).getOrThrow()
                } finally {
                    runCatching { tmpDownload.delete() }
                }

                val effectiveCtcStatus = parsed.ctcStatus?.takeIf { it.isNotBlank() } ?: lastCtcStatus
                val effectiveCtcReason = parsed.ctcReason?.takeIf { it.isNotBlank() } ?: lastCtcReason

                if (!isTranscriptJob && (parsed.mode == com.subcolab.android.model.AudiobookSyncMap.MODE_CTC_FAILED || parsed.entries.isEmpty())) {
                    // NEVER silently overwrite ebook_sync.json with empty or raw Whisper output!
                    AppLogger.w(TAG, "CTC_REASON=$effectiveCtcReason")
                    AppLogger.i(
                        TAG,
                        com.subcolab.android.model.EbookSyncHelpers.formatT4AlignDoneLog(
                            modeLabel = "ctc_failed",
                            ctcStatus = "failed",
                            reason = effectiveCtcReason,
                            entriesCount = 0,
                        ),
                    )
                    _audiobookSyncState.value = com.subcolab.android.model.AudiobookSyncJobState(
                        activeBookId = bookId,
                        isRunning = false,
                        jobMode = effectiveJobMode,
                        ctcReason = effectiveCtcReason,
                        scannedPdfFallback = scannedFallback || parsed.scannedPdfFallback,
                        errorMessage = "CTC alignment failed: $effectiveCtcReason",
                    )
                    return@launch
                }

                val destFileName = if (isTranscriptJob) {
                    com.subcolab.android.model.EbookSyncHelpers.transcriptFileNameForBook(book.id)
                } else {
                    com.subcolab.android.model.EbookSyncHelpers.ebookSyncFileNameForBook(book.id)
                }
                val destFile = File(syncDir, destFileName)
                val baseMap = if (isTranscriptJob) parsed.copy(isTranscriptOnly = true) else parsed.copy(isTranscriptOnly = false)
                val normalizedMap = if (isQuickSync && effectiveWinDurMs > 0L && baseMap.entries.isNotEmpty()) {
                    val check = com.subcolab.android.model.EbookSyncHelpers.validateChunkTimestampBounds(
                        entries = baseMap.entries,
                        chunkStartMs = effectiveWinStartMs,
                        chunkDurationMs = effectiveWinDurMs,
                        toleranceMs = 500L,
                    )
                    if (check.violationCount > 0) {
                        AppLogger.w(
                            TAG,
                            "TIMESTAMP_BOUNDS_VIOLATION clamped=${check.violationCount} " +
                                "encode_start_ms=$effectiveWinStartMs chunk_dur_ms=$effectiveWinDurMs " +
                                "raw_min_ms=${check.minStartMs} raw_max_ms=${check.maxEndMs}",
                        )
                    }
                    baseMap.copy(
                        entries = check.clampedEntries,
                        firstMatchedAudioMs = check.clampedEntries.first().startMs,
                        lastMatchedAudioMs = check.clampedEntries.last().endMs,
                    )
                } else {
                    baseMap
                }
                com.subcolab.android.model.EbookSyncHelpers.writeSyncMapAtomically(destFile, normalizedMap)

                val baseModeLabel = when {
                    isTranscriptJob && (parsed.scannedPdfFallback || scannedFallback) -> "Whisper Turbo (Scanned PDF)"
                    isTranscriptJob -> "Whisper Turbo"
                    parsed.mode == com.subcolab.android.model.AudiobookSyncMap.MODE_CTC_ALIGNMENT -> "CTC Aligned"
                    else -> "CTC Aligned"
                }
                val modeLabel = if (isQuickSync) "$baseModeLabel (15m)" else baseModeLabel
                privateStateStore.updateAudiobook(book.id) { cur ->
                    if (isTranscriptJob) {
                        cur.copy(
                            transcriptPath = destFile.absolutePath,
                            transcriptModeLabel = modeLabel,
                        )
                    } else {
                        cur.copy(
                            ebookSyncPath = destFile.absolutePath,
                            ebookSyncModeLabel = modeLabel,
                        )
                    }
                }
                syncSucceeded = true
                AppLogger.i(TAG, com.subcolab.android.model.EbookSyncHelpers.formatSyncDiagnosticSummary(normalizedMap, normalizedMap.totalEbookSentences))
                AppLogger.i(
                    TAG,
                    com.subcolab.android.model.EbookSyncHelpers.formatT4AlignDoneLog(
                        modeLabel = modeLabel,
                        ctcStatus = effectiveCtcStatus,
                        reason = effectiveCtcReason,
                        entriesCount = normalizedMap.entries.size,
                    ),
                )
                _audiobookSyncState.value = com.subcolab.android.model.AudiobookSyncJobState(
                    activeBookId = null,
                    isRunning = false,
                    jobMode = effectiveJobMode,
                    ctcReason = if (effectiveCtcStatus == "failed") effectiveCtcReason else null,
                    statusText = if (isTranscriptJob) "Transcript ready ($modeLabel)" else "eBook sync complete ($modeLabel)",
                    progressFraction = 1f,
                    scannedPdfFallback = scannedFallback || parsed.scannedPdfFallback,
                    notice = fallbackNotice ?: parsed.notice,
                )
            } catch (ce: CancellationException) {
                wasCancelled = true
                if (audiobookCancelLogged.compareAndSet(false, true)) {
                    AppLogger.i(
                        TAG,
                        com.subcolab.android.model.EbookSyncHelpers.formatColabLifecycleLog(
                            com.subcolab.android.model.ColabLifecycleEvent.T4_JOB_CANCELLED,
                            "coroutine_cancel",
                        ),
                    )
                }
                _audiobookSyncState.value = com.subcolab.android.model.AudiobookSyncJobState(
                    activeBookId = null,
                    isRunning = false,
                    isCancelled = true,
                )
                throw ce
            } catch (t: Throwable) {
                val cancelActive = wasCancelled ||
                    audiobookCancelRequested.get() ||
                    currentCoroutineContext()[Job]?.isActive != true
                if (com.subcolab.android.model.EbookSyncHelpers.isExpectedCancellationError(t, cancelActive)) {
                    wasCancelled = true
                    if (audiobookCancelLogged.compareAndSet(false, true)) {
                        AppLogger.i(
                            TAG,
                            com.subcolab.android.model.EbookSyncHelpers.formatColabLifecycleLog(
                                com.subcolab.android.model.ColabLifecycleEvent.T4_JOB_CANCELLED,
                                "user_cancel_interrupted",
                            ),
                        )
                    }
                    _audiobookSyncState.value = com.subcolab.android.model.AudiobookSyncJobState(
                        activeBookId = null,
                        isRunning = false,
                        isCancelled = true,
                    )
                } else {
                    AppLogger.e(
                        TAG,
                        com.subcolab.android.model.EbookSyncHelpers.formatColabLifecycleLog(
                            com.subcolab.android.model.ColabLifecycleEvent.T4_JOB_FAILED,
                            t.message ?: "Audiobook sync failed",
                        ),
                        t,
                    )
                    _audiobookSyncState.value = com.subcolab.android.model.AudiobookSyncJobState(
                        activeBookId = bookId,
                        isRunning = false,
                        errorMessage = t.message ?: "Audiobook sync failed.",
                    )
                }
            } finally {
                // Always clean transient eBook copy and Colab remote temp files.
                runCatching { tempEbookDir.deleteRecursively() }
                // Delete local staging chunks immediately on SUCCESS, explicit Cancel, or encode failure;
                // keep verified staged chunks on transient Colab/network failure only (auto-swept after 24h).
                if (syncSucceeded || wasCancelled || !encodeSucceeded) {
                    com.subcolab.android.media.SyncStagingManager.deleteStagingDir(stagingDir)
                }
                val sess = activeSession ?: colabClient.activeSession
                if (sess != null && (syncSucceeded || wasCancelled)) {
                    remoteFilesToClean.forEach { rf -> runCatching { colabClient.deleteRemoteFile(sess, rf) } }
                }
                audiobookFfmpegProcessRef.set(null)
                audiobookSyncRunning.set(false)
                audiobookSyncJob = null
                stopSyncForegroundServiceSafe()
                scheduleIdleColabShutdownIfConnected()
            }
        }
    }

    /**
     * Generates a timestamped Podcast transcript using single-pass compressed
     * `libopus 20k` (`aac 24k` fallback) pipeline + Colab T4 native PyTorch `openai-whisper` `"turbo"`
     * (ZERO Gemini API usage!). Runs inside an on-demand Foreground Service with bounded
     * `PARTIAL_WAKE_LOCK` and encodes ALL chunks locally BEFORE waking/allocating T4.
     * Reuses verified staged chunks on transient Colab/network retry; deletes on success/cancel.
     */
    suspend fun generatePodcastTurboTranscript(
        track: AudioTrackItem,
        onProgress: (String) -> Unit = {},
    ): Result<TrackLyricsState> = withContext(Dispatchers.IO) {
        if (isColabJobActive()) {
            return@withContext Result.failure(
                IllegalStateException("Another Colab GPU job is currently running. Please wait or cancel it first."),
            )
        }
        cancelIdleColabShutdownTimer()
        podcastCancelRequested.set(false)
        podcastCancelLogged.set(false)
        podcastTurboRunning.set(true)
        podcastTurboJob = currentCoroutineContext()[Job]
        activePodcastTurboTrackId = track.id
        val notifTitle = "Podcast Transcript: ${track.title.take(36)}"
        startSyncForegroundServiceSafe(notifTitle, "Preparing compressed podcast audio…")
        val stagingDir = com.subcolab.android.media.SyncStagingManager.stagingDirForItem(appContext.cacheDir, track.id)
        val resultFile = File(appContext.cacheDir, "pod_result_${System.nanoTime()}.json")
        val safeId = track.id.replace(Regex("[^a-zA-Z0-9_]"), "_").take(24)
        // Deterministic per-track dir so same-VM retries skip re-uploading existing files.
        val remoteRoot = "subcolab_pod_${safeId}"
        val remoteFilesToClean = ArrayList<String>()
        var activeSession: ColabRuntimeSession? = null
        var encodeSucceeded = false
        var syncSucceeded = false
        var wasCancelled = false
        try {
            AppLogger.i(
                TAG,
                com.subcolab.android.model.EbookSyncHelpers.formatColabLifecycleLog(
                    com.subcolab.android.model.ColabLifecycleEvent.SYNC_ENCODE_START,
                    "podcast=$safeId",
                ),
            )
            val encoder = com.subcolab.android.media.AudiobookAudioPrep.selectSpeechEncoder(appContext)
            val chunkMetaList = org.json.JSONArray()
            val uploadJobs = ArrayList<Triple<File, String, Long>>()
            var totalEncodedBytes = 0L

            val (srcSize, srcLastMod) = resolveSyncSourceFingerprintMeta(
                uriString = track.uriString,
                filePath = track.filePath,
                fallbackDurationMs = track.durationMs.coerceAtLeast(0L),
            )
            val fingerprint = com.subcolab.android.media.SyncStagingManager.buildFingerprint(
                itemId = track.id,
                fileSizeBytes = srcSize,
                lastModifiedMs = srcLastMod,
                encoderName = encoder.encoderName,
                bitrate = encoder.bitrate,
                extraTag = "pod:${track.durationMs.coerceAtLeast(0L)}",
            )

            // Phase 1: Reuse verified staged chunks on Retry, otherwise encode ALL chunks locally in ONE sequential pass BEFORE waking/allocating T4!
            val reusableChunks = com.subcolab.android.media.SyncStagingManager.loadReusableChunks(stagingDir, fingerprint)
            if (reusableChunks != null) {
                val reuseMsg = "Reusing ${reusableChunks.size} staged podcast chunk${if (reusableChunks.size == 1) "" else "s"}…"
                AppLogger.i(TAG, reuseMsg)
                onProgress(reuseMsg)
                updateSyncForegroundServiceSafe(notifTitle, reuseMsg)
                reusableChunks.forEach { st ->
                    val localFile = File(stagingDir, st.fileName)
                    totalEncodedBytes += localFile.length().coerceAtLeast(0L)
                    val remoteChunk = "$remoteRoot/${st.fileName}"
                    uploadJobs.add(Triple(localFile, remoteChunk, st.offsetMs))
                    chunkMetaList.put(
                        org.json.JSONObject()
                            .put("path", remoteChunk)
                            .put("offsetMs", st.offsetMs)
                            .put("durationMs", st.durationMs),
                    )
                }
                encodeSucceeded = true
            } else {
                com.subcolab.android.media.SyncStagingManager.deleteStagingDir(stagingDir)
                stagingDir.mkdirs()
                val encodeMsg = "Encoding podcast in single pass (${encoder.encoderName} ${encoder.bitrate})…"
                onProgress(encodeMsg)
                updateSyncForegroundServiceSafe(notifTitle, encodeMsg)
                val segments = com.subcolab.android.media.AudiobookAudioPrep.encodeSpeechSegmentsSinglePass(
                    context = appContext,
                    uriString = track.uriString,
                    filePath = track.filePath,
                    outputDir = stagingDir,
                    encoder = encoder,
                    activeProcessRef = podcastTurboFfmpegProcessRef,
                    rangeStartMs = 0L,
                    rangeDurationMs = track.durationMs.coerceAtLeast(0L),
                    segmentTimeSec = 1800,
                    filePrefix = "part_",
                    onSegmentProgress = { segCount, elapsedSec ->
                        val msg = "Encoding podcast ($segCount part${if (segCount == 1) "" else "s"} ready, ${elapsedSec}s)…"
                        onProgress(msg)
                        updateSyncForegroundServiceSafe(notifTitle, msg)
                    },
                )
                if (segments.isEmpty()) error("Failed to compress podcast audio.")
                val stagedList = ArrayList<com.subcolab.android.media.StagedSyncChunk>()
                segments.forEach { seg ->
                    totalEncodedBytes += seg.file.length().coerceAtLeast(0L)
                    val remoteChunk = "$remoteRoot/${seg.file.name}"
                    uploadJobs.add(Triple(seg.file, remoteChunk, seg.offsetMs))
                    stagedList.add(
                        com.subcolab.android.media.StagedSyncChunk(
                            fileName = seg.file.name,
                            offsetMs = seg.offsetMs,
                            durationMs = seg.durationMs,
                        ),
                    )
                    chunkMetaList.put(
                        org.json.JSONObject()
                            .put("path", remoteChunk)
                            .put("offsetMs", seg.offsetMs)
                            .put("durationMs", seg.durationMs),
                    )
                }
                com.subcolab.android.media.SyncStagingManager.saveManifest(stagingDir, fingerprint, stagedList)
                encodeSucceeded = true
            }

            AppLogger.i(
                TAG,
                com.subcolab.android.model.EbookSyncHelpers.formatColabLifecycleLog(
                    com.subcolab.android.model.ColabLifecycleEvent.SYNC_ENCODE_DONE,
                    com.subcolab.android.model.EbookSyncHelpers.formatEncodeDoneDetail(uploadJobs.size, totalEncodedBytes),
                ),
            )

            // Phase 2: Now allocate/wake Colab T4 and upload.
            val remoteOutputPath = "$remoteRoot/sync_map.json"
            val workerScript = loadAssetText("audiobook_sync_worker.py")
            val envVars = linkedMapOf(
                "AUDIOBOOK_SYNC_MODE" to "transcript_whisper",
                "AUDIOBOOK_SYNC_AUDIO_LIST" to chunkMetaList.toString(),
                "AUDIOBOOK_SYNC_EBOOK_PATH" to "",
                "AUDIOBOOK_SYNC_EBOOK_FORMAT" to "",
                "AUDIOBOOK_SYNC_OUTPUT_PATH" to remoteOutputPath,
                "AUDIOBOOK_SYNC_LANG" to "",
            )

            var readyRemotePath: String? = null
            var workerError: String? = null
            onProgress("Connecting to Colab T4 GPU…")
            updateSyncForegroundServiceSafe(notifTitle, "Connecting to Colab T4 GPU…")

            colabClient.executeWorkerWithAutoRecover(
                workerScript = workerScript,
                envVars = envVars,
                onStatus = { status ->
                    onProgress(status)
                    updateSyncForegroundServiceSafe(notifTitle, status)
                },
                onBeforeExecute = { session ->
                    activeSession = session
                    onPrewarmedSession(session)
                    AppLogger.i(
                        TAG,
                        com.subcolab.android.model.EbookSyncHelpers.formatColabLifecycleLog(
                            com.subcolab.android.model.ColabLifecycleEvent.T4_UPLOAD_START,
                            "podcast_files=${uploadJobs.size}",
                        ),
                    )
                    // Keep staged local chunks intact until finally so auto-recover & user Retry skip re-encoding!
                    uploadJobs.forEachIndexed { idx, (localFile, remotePath, _) ->
                        currentCoroutineContext().ensureActive()
                        val upMsg = "Uploading audio ${idx + 1}/${uploadJobs.size}…"
                        onProgress(upMsg)
                        updateSyncForegroundServiceSafe(notifTitle, upMsg)
                        colabClient.uploadFile(session, localFile, remotePath)
                        remoteFilesToClean.add(remotePath)
                    }
                    onProgress("Transcribing on Colab T4 (Whisper Turbo)…")
                    updateSyncForegroundServiceSafe(notifTitle, "Transcribing on Colab T4 (Whisper Turbo)…")
                },
                onOutputLine = { line ->
                    when {
                        line.startsWith("@@SUBCOLAB_STATUS@@") -> {
                            val msg = line.removePrefix("@@SUBCOLAB_STATUS@@").trim()
                            onProgress(msg)
                            updateSyncForegroundServiceSafe(notifTitle, msg)
                        }
                        line.startsWith("@@SUBCOLAB_SYNC_RESULT_READY@@") -> {
                            readyRemotePath = line.removePrefix("@@SUBCOLAB_SYNC_RESULT_READY@@").trim().ifBlank { remoteOutputPath }
                        }
                        line.startsWith("@@SUBCOLAB_ERROR@@") -> {
                            workerError = line.removePrefix("@@SUBCOLAB_ERROR@@").trim()
                        }
                    }
                },
            )

            if (workerError != null) error(workerError!!)
            val targetRemote = readyRemotePath ?: remoteOutputPath
            remoteFilesToClean.add(targetRemote)
            val session = activeSession ?: colabClient.activeSession ?: error("Colab session lost before downloading transcript.")
            onProgress("Saving timestamped transcript locally…")
            updateSyncForegroundServiceSafe(notifTitle, "Saving timestamped transcript locally…")
            colabClient.downloadRemoteFile(session, targetRemote, resultFile)

            val parsed = com.subcolab.android.model.EbookSyncHelpers.parseSyncMapJson(resultFile.readText(Charsets.UTF_8)).getOrThrow()
            val cues = com.subcolab.android.model.EbookSyncHelpers.syncMapToSubtitleCues(parsed)
            if (cues.isEmpty()) error("Whisper Turbo returned an empty transcript.")

            val variantLines = LyricsResolver.saveWhisperLyricsCues(
                context = appContext,
                track = track,
                origCues = cues,
                enCues = emptyList(),
                translitCues = emptyList(),
            )
            syncSucceeded = true
            AppLogger.i(
                TAG,
                com.subcolab.android.model.EbookSyncHelpers.formatColabLifecycleLog(
                    com.subcolab.android.model.ColabLifecycleEvent.T4_ALIGN_DONE,
                    "podcast_cues=${cues.size}",
                ),
            )
            Result.success(
                TrackLyricsState(
                    trackId = track.id,
                    sourceLabel = "Whisper Turbo (Colab T4)",
                    activeVariant = LyricsVariant.ORIGINAL,
                    variantLines = variantLines,
                ),
            )
        } catch (ce: CancellationException) {
            wasCancelled = true
            if (podcastCancelLogged.compareAndSet(false, true)) {
                AppLogger.i(
                    TAG,
                    com.subcolab.android.model.EbookSyncHelpers.formatColabLifecycleLog(
                        com.subcolab.android.model.ColabLifecycleEvent.T4_JOB_CANCELLED,
                        "podcast_turbo_cancel",
                    ),
                )
            }
            throw ce
        } catch (t: Throwable) {
            val cancelActive = wasCancelled ||
                podcastCancelRequested.get() ||
                currentCoroutineContext()[Job]?.isActive != true
            if (com.subcolab.android.model.EbookSyncHelpers.isExpectedCancellationError(t, cancelActive)) {
                wasCancelled = true
                if (podcastCancelLogged.compareAndSet(false, true)) {
                    AppLogger.i(
                        TAG,
                        com.subcolab.android.model.EbookSyncHelpers.formatColabLifecycleLog(
                            com.subcolab.android.model.ColabLifecycleEvent.T4_JOB_CANCELLED,
                            "podcast_turbo_cancel_interrupted",
                        ),
                    )
                }
                throw CancellationException("Podcast transcript cancelled").apply { initCause(t) }
            } else {
                AppLogger.e(
                    TAG,
                    com.subcolab.android.model.EbookSyncHelpers.formatColabLifecycleLog(
                        com.subcolab.android.model.ColabLifecycleEvent.T4_JOB_FAILED,
                        "podcast_turbo ${t.message}",
                    ),
                    t,
                )
                Result.failure(t)
            }
        } finally {
            runCatching { if (resultFile.exists()) resultFile.delete() }
            if (syncSucceeded || wasCancelled || !encodeSucceeded) {
                com.subcolab.android.media.SyncStagingManager.deleteStagingDir(stagingDir)
            }
            val sess = activeSession ?: colabClient.activeSession
            if (sess != null && (syncSucceeded || wasCancelled)) {
                remoteFilesToClean.forEach { rf -> runCatching { colabClient.deleteRemoteFile(sess, rf) } }
            }
            activePodcastTurboTrackId = null
            podcastTurboFfmpegProcessRef.set(null)
            podcastTurboRunning.set(false)
            podcastTurboJob = null
            stopSyncForegroundServiceSafe()
            scheduleIdleColabShutdownIfConnected()
        }
    }
}
