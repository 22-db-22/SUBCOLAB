package com.subcolab.android.service

import android.content.Context
import com.subcolab.android.colab.ColabClient
import com.subcolab.android.colab.ColabRuntimeSession
import com.subcolab.android.data.AppPrivateStateStore
import com.subcolab.android.data.SettingsRepository
import com.subcolab.android.gemini.SubtitleEngineRouter
import com.subcolab.android.gemini.VideoEngineOutcome
import com.subcolab.android.media.LocalAudioExtractor
import com.subcolab.android.media.StreamExtractor
import com.subcolab.android.model.AiModelCatalog
import com.subcolab.android.model.BatchItemStatus
import com.subcolab.android.model.BatchSubtitleItem
import com.subcolab.android.model.BatchSubtitleState
import com.subcolab.android.model.SavedPack
import com.subcolab.android.model.SubtitleRetranslateOptions
import com.subcolab.android.util.AppLogger
import com.subcolab.android.util.SubtitleManager
import com.subcolab.android.util.UrlUnwrapper
import com.subcolab.android.util.WorkerEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

/**
 * Pure JVM-testable planning & invariant helpers for pipelined batch subtitle generation.
 */
object BatchSubtitlePlanner {

    const val DEFAULT_GEMINI_BATCH_PACING_MS = 1_500L
    const val PREP_CHANNEL_CAPACITY = 2

    fun buildBatchItems(
        savedPacks: List<SavedPack>,
        requestedPackIds: List<String>,
        isVaultUnlocked: Boolean,
    ): List<BatchSubtitleItem> {
        if (requestedPackIds.isEmpty()) return emptyList()
        val byId = savedPacks.associateBy { it.effectiveId }
        val seen = LinkedHashSet<String>(requestedPackIds.size)
        val out = ArrayList<BatchSubtitleItem>(requestedPackIds.size)
        for (rawId in requestedPackIds) {
            val id = rawId.trim()
            if (id.isBlank() || !seen.add(id)) continue
            val pack = byId[id] ?: continue
            if (pack.isHiddenInVault && !isVaultUnlocked) continue
            out.add(
                BatchSubtitleItem(
                    packId = pack.effectiveId,
                    title = pack.displayName,
                    status = BatchItemStatus.QUEUED,
                    isHiddenInVault = pack.isHiddenInVault,
                ),
            )
        }
        return out
    }

    fun selectFailedRetryIds(state: BatchSubtitleState): List<String> =
        state.items.filter { it.status == BatchItemStatus.FAILED }.map { it.packId }

    fun computeGeminiBatchPacingDelayMs(
        processedGeminiCount: Int,
        baseDelayMs: Long = DEFAULT_GEMINI_BATCH_PACING_MS,
    ): Long = if (processedGeminiCount > 0) baseDelayMs.coerceAtLeast(0L) else 0L

    fun reduceItemStatus(
        state: BatchSubtitleState,
        packId: String,
        status: BatchItemStatus,
        progressText: String? = null,
        errorMessage: String? = null,
        cueCount: Int? = null,
    ): BatchSubtitleState {
        return state.copy(
            items = state.items.map { item ->
                if (item.packId == packId) {
                    item.copy(
                        status = status,
                        progressText = progressText ?: item.progressText,
                        errorMessage = errorMessage,
                        cueCount = cueCount ?: item.cueCount,
                    )
                } else {
                    item
                }
            },
        )
    }

    fun isVaultSubtitleStorageConfined(
        isHiddenInVault: Boolean,
        vaultRootPath: String?,
        vaultSubtitlePaths: Map<String, String>,
        publicUriStrings: List<String?>,
    ): Boolean {
        if (!isHiddenInVault) return true
        if (publicUriStrings.any { !it.isNullOrBlank() }) return false
        val root = vaultRootPath?.trim()?.takeIf { it.isNotBlank() } ?: return false
        if (vaultSubtitlePaths.isEmpty()) return false
        return vaultSubtitlePaths.values.all { path ->
            path.startsWith(root)
        }
    }
}

internal sealed interface PreparedBatchWork {
    val pack: SavedPack
    val workDir: File
    val audioFile: File?

    data class Ready(
        override val pack: SavedPack,
        override val workDir: File,
        override val audioFile: File?,
    ) : PreparedBatchWork

    data class PrepFailed(
        override val pack: SavedPack,
        override val workDir: File,
        val reason: String,
        override val audioFile: File? = null,
    ) : PreparedBatchWork
}

/**
 * 2-lane pipelined multi-video subtitle queue:
 * - Lane 1 (Audio Prep): single-concurrency ffmpeg/audio extraction into a bounded Channel(capacity = 2)
 *   so at most 2 upcoming videos are staged cleanly on disk while GPU/Gemini works.
 * - Lane 2 (Inference): sequential GPU/Gemini execution using a dedicated per-video SubtitleManager,
 *   reusing warm Colab sessions (so _SUBCOLAB_MODEL_CACHE stays hot across items), pacing consecutive
 *   Gemini runs for RPM safety, isolating per-video errors, and saving completed subtitles immediately.
 */
class BatchSubtitleQueueManager(
    private val appContext: Context,
    private val scope: CoroutineScope,
    private val settingsRepo: SettingsRepository,
    private val privateStateStore: AppPrivateStateStore,
    private val colabClient: ColabClient,
    private val streamExtractor: StreamExtractor,
    private val subtitleEngineRouter: SubtitleEngineRouter?,
    private val loadWorkerScript: () -> String,
    private val buildWorkerEnvVars: (SubtitleRetranslateOptions) -> Map<String, String>,
    private val extractAudioFromPack: suspend (pack: SavedPack, workDir: File, onStatus: (String) -> Unit) -> File?,
    private val isVaultUnlocked: () -> Boolean,
    private val onPrewarmedSession: (ColabRuntimeSession) -> Unit,
    private val onCommitPackSubtitles: (pack: SavedPack, subtitleManager: SubtitleManager, sourceLang: String) -> Int,
    private val onNotifyProgress: (title: String, body: String, ongoing: Boolean) -> Unit,
    private val onBatchStarted: () -> Unit,
    private val onBatchFinished: () -> Unit,
    private val onLog: (String) -> Unit,
) {
    companion object {
        private const val TAG = "BatchSubQueue"
    }

    private val _state = MutableStateFlow(BatchSubtitleState())
    val state: StateFlow<BatchSubtitleState> = _state.asStateFlow()

    private val lock = Any()
    private var orchestratorJob: Job? = null
    private val currentLane2ItemJob = AtomicReference<Job?>(null)
    @Volatile
    private var skippedCurrentPackId: String? = null
    @Volatile
    private var activeChannelRef: Channel<PreparedBatchWork>? = null

    fun isBatchRunning(): Boolean = _state.value.isRunning && orchestratorJob?.isActive == true

    fun startBatch(
        savedPacks: List<SavedPack>,
        requestedPackIds: List<String>,
        options: SubtitleRetranslateOptions,
    ): Boolean {
        val items = BatchSubtitlePlanner.buildBatchItems(
            savedPacks = savedPacks,
            requestedPackIds = requestedPackIds,
            isVaultUnlocked = isVaultUnlocked(),
        )
        if (items.isEmpty()) return false
        val packMap = savedPacks.associateBy { it.effectiveId }
        val orderedPacks = items.mapNotNull { packMap[it.packId] }
        if (orderedPacks.isEmpty()) return false

        synchronized(lock) {
            if (isBatchRunning()) {
                onLog("Batch subtitle run already active; ignoring duplicate start request.")
                return false
            }
            skippedCurrentPackId = null
            _state.value = BatchSubtitleState(
                isRunning = true,
                isCancelled = false,
                items = items,
                options = options,
                startedAtMs = System.currentTimeMillis(),
            )
            onBatchStarted()
            orchestratorJob = scope.launch {
                runPipeline(orderedPacks, options)
            }
        }
        return true
    }

    fun retryFailed(savedPacks: List<SavedPack>): Boolean {
        val cur = _state.value
        if (cur.isRunning) return false
        val failedIds = BatchSubtitlePlanner.selectFailedRetryIds(cur)
        if (failedIds.isEmpty()) return false
        return startBatch(savedPacks, failedIds, cur.options)
    }

    fun skipCurrent() {
        val cur = _state.value
        val activePackId = cur.currentGpuPackId ?: return
        skippedCurrentPackId = activePackId
        onLog("Batch: skipping current video ($activePackId)")
        currentLane2ItemJob.get()?.cancel()
        val s = settingsRepo.settings.value
        scope.launch {
            runCatching {
                colabClient.sendAbortSignal(
                    useCustomTunnel = s.useCustomTunnel,
                    customTunnelUrl = s.customTunnelUrl,
                    customTunnelToken = s.customTunnelToken,
                )
            }
        }
    }

    fun cancelBatch() {
        val jobToCancel: Job?
        val channelToClose: Channel<PreparedBatchWork>?
        synchronized(lock) {
            jobToCancel = orchestratorJob
            orchestratorJob = null
            channelToClose = activeChannelRef
            activeChannelRef = null
        }
        if (!_state.value.isRunning && jobToCancel == null) return

        skippedCurrentPackId = null
        currentLane2ItemJob.get()?.cancel()
        runCatching { channelToClose?.cancel() }
        runCatching { jobToCancel?.cancel() }

        _state.value = _state.value.copy(
            isRunning = false,
            isCancelled = true,
            currentPrepPackId = null,
            currentPrepStatus = null,
            currentGpuPackId = null,
            currentGpuStatus = "Batch canceled",
            items = _state.value.items.map { item ->
                if (item.status == BatchItemStatus.QUEUED ||
                    item.status == BatchItemStatus.EXTRACTING_AUDIO ||
                    item.status == BatchItemStatus.TRANSLATING
                ) {
                    item.copy(status = BatchItemStatus.SKIPPED, progressText = "Canceled")
                } else {
                    item
                }
            },
        )
        val s = settingsRepo.settings.value
        scope.launch {
            runCatching {
                colabClient.sendAbortSignal(
                    useCustomTunnel = s.useCustomTunnel,
                    customTunnelUrl = s.customTunnelUrl,
                    customTunnelToken = s.customTunnelToken,
                )
            }
        }
        onNotifyProgress("SUBCOLAB — Batch Canceled", "Completed ${_state.value.completedCount}/${_state.value.totalCount} videos.", false)
        onBatchFinished()
    }

    fun dismissBanner() {
        if (_state.value.isRunning) return
        _state.value = BatchSubtitleState()
    }

    private fun cleanupPreparedWork(item: PreparedBatchWork) {
        runCatching { item.audioFile?.delete() }
        runCatching { item.workDir.deleteRecursively() }
    }

    private suspend fun runPipeline(
        packs: List<SavedPack>,
        options: SubtitleRetranslateOptions,
    ) {
        val channel = Channel<PreparedBatchWork>(
            capacity = BatchSubtitlePlanner.PREP_CHANNEL_CAPACITY,
            onUndeliveredElement = { dropped -> cleanupPreparedWork(dropped) },
        )
        activeChannelRef = channel
        onLog("Batch subtitles started: ${packs.size} videos queued (Lane 1 ffmpeg + Lane 2 warm GPU/Gemini)")
        onNotifyProgress(
            "SUBCOLAB — Batch Subtitles (0/${packs.size})",
            "Preparing audio for ${packs.first().displayName}...",
            true,
        )

        var processedGeminiCount = 0

        try {
            coroutineScope {
                // LANE 1: Sequential ffmpeg/audio prep (concurrency = 1) pushing into bounded Channel(2)
                val lane1 = launch {
                    try {
                        for ((idx, pack) in packs.withIndex()) {
                            currentCoroutineContext().ensureActive()
                            val packId = pack.effectiveId
                            val prepDir = File(
                                appContext.cacheDir,
                                "batch_prep_${packId}_${UUID.randomUUID().toString().take(6)}",
                            ).apply { mkdirs() }
                            var stagedAudio: File? = null
                            var sentToChannel = false
                            try {
                                updateState { st ->
                                    BatchSubtitlePlanner.reduceItemStatus(
                                        st.copy(
                                            currentPrepPackId = packId,
                                            currentPrepStatus = "Prep ${idx + 1}/${packs.size}: ${pack.displayName}",
                                        ),
                                        packId = packId,
                                        status = BatchItemStatus.EXTRACTING_AUDIO,
                                        progressText = "Extracting audio track...",
                                    )
                                }
                                stagedAudio = extractAudioForBatchPack(pack, prepDir) { msg ->
                                    updateState { st ->
                                        if (st.currentPrepPackId == packId) {
                                            BatchSubtitlePlanner.reduceItemStatus(
                                                st.copy(currentPrepStatus = msg),
                                                packId = packId,
                                                status = BatchItemStatus.EXTRACTING_AUDIO,
                                                progressText = msg,
                                            )
                                        } else st
                                    }
                                }
                                if (pack.isLocalVideo && (stagedAudio == null || !stagedAudio.exists() || stagedAudio.length() <= 0L)) {
                                    throw IllegalStateException("Could not extract audio track from local video.")
                                }
                                val payload = PreparedBatchWork.Ready(
                                    pack = pack,
                                    workDir = prepDir,
                                    audioFile = stagedAudio,
                                )
                                channel.send(payload)
                                sentToChannel = true
                            } catch (ce: CancellationException) {
                                if (!sentToChannel) {
                                    runCatching { stagedAudio?.delete() }
                                    runCatching { prepDir.deleteRecursively() }
                                }
                                throw ce
                            } catch (t: Throwable) {
                                if (!sentToChannel) {
                                    runCatching { stagedAudio?.delete() }
                                    runCatching { prepDir.deleteRecursively() }
                                }
                                val errMsg = t.message ?: t::class.simpleName ?: "Audio prep failed"
                                onLog("Batch Lane 1 error for ${pack.displayName}: $errMsg")
                                val failItem = PreparedBatchWork.PrepFailed(
                                    pack = pack,
                                    workDir = prepDir,
                                    reason = errMsg,
                                )
                                runCatching { channel.send(failItem) }.onFailure { cleanupPreparedWork(failItem) }
                            }
                        }
                    } finally {
                        updateState { it.copy(currentPrepPackId = null, currentPrepStatus = null) }
                        channel.close()
                    }
                }

                // LANE 2: Sequential GPU/Gemini inference consuming bounded channel
                val lane2 = launch {
                    var idx = 0
                    for (work in channel) {
                        idx++
                        val pack = work.pack
                        val packId = pack.effectiveId
                        try {
                            currentCoroutineContext().ensureActive()
                            if (work is PreparedBatchWork.PrepFailed) {
                                updateState { st ->
                                    BatchSubtitlePlanner.reduceItemStatus(
                                        st,
                                        packId = packId,
                                        status = BatchItemStatus.FAILED,
                                        progressText = "Audio prep failed",
                                        errorMessage = work.reason,
                                    )
                                }
                                continue
                            }

                            updateState { st ->
                                BatchSubtitlePlanner.reduceItemStatus(
                                    st.copy(
                                        currentGpuPackId = packId,
                                        currentGpuStatus = "Translating ${idx}/${packs.size}: ${pack.displayName}",
                                    ),
                                    packId = packId,
                                    status = BatchItemStatus.TRANSLATING,
                                    progressText = "Starting subtitle generation...",
                                )
                            }
                            onNotifyProgress(
                                "SUBCOLAB — Batch ($idx/${packs.size})",
                                "Translating ${pack.displayName}...",
                                true,
                            )

                            var usedGemini = false
                            var itemError: Throwable? = null
                            val itemJob = launch {
                                try {
                                    usedGemini = processSinglePreparedItem(
                                        pack = pack,
                                        preparedAudio = work.audioFile,
                                        workDir = work.workDir,
                                        options = options,
                                        geminiCountSoFar = processedGeminiCount,
                                    )
                                } catch (t: Throwable) {
                                    itemError = t
                                }
                            }
                            currentLane2ItemJob.set(itemJob)
                            itemJob.join()
                            currentLane2ItemJob.compareAndSet(itemJob, null)
                            currentCoroutineContext().ensureActive()

                            if (skippedCurrentPackId == packId || (itemJob.isCancelled && itemError is CancellationException)) {
                                skippedCurrentPackId = null
                                updateState { st ->
                                    BatchSubtitlePlanner.reduceItemStatus(
                                        st.copy(currentGpuPackId = null, currentGpuStatus = null),
                                        packId = packId,
                                        status = BatchItemStatus.SKIPPED,
                                        progressText = "Skipped by user",
                                        errorMessage = null,
                                    )
                                }
                                continue
                            }

                            itemError?.let { err ->
                                if (err is CancellationException) throw err
                                val errMsg = err.message ?: err::class.simpleName ?: "Subtitle error"
                                onLog("Batch item failed (${pack.displayName}): $errMsg")
                                updateState { st ->
                                    BatchSubtitlePlanner.reduceItemStatus(
                                        st,
                                        packId = packId,
                                        status = BatchItemStatus.FAILED,
                                        progressText = "Failed",
                                        errorMessage = errMsg.take(180),
                                    )
                                }
                            } ?: run {
                                if (usedGemini) {
                                    processedGeminiCount++
                                }
                            }
                        } catch (ce: CancellationException) {
                            currentLane2ItemJob.getAndSet(null)?.cancel()
                            throw ce
                        } finally {
                            cleanupPreparedWork(work)
                        }
                    }
                }

                lane1.join()
                lane2.join()
            }

            val finalState = _state.value
            val summary = buildString {
                append("${finalState.completedCount}/${finalState.totalCount} completed")
                if (finalState.failedCount > 0) append(" • ${finalState.failedCount} failed")
                if (finalState.skippedCount > 0) append(" • ${finalState.skippedCount} skipped")
            }
            updateState {
                it.copy(
                    isRunning = false,
                    currentPrepPackId = null,
                    currentPrepStatus = null,
                    currentGpuPackId = null,
                    currentGpuStatus = summary,
                )
            }
            onLog("Batch subtitle run finished: $summary")
            onNotifyProgress("SUBCOLAB — Batch Complete", summary, false)
        } catch (ce: CancellationException) {
            AppLogger.i(TAG, "Batch subtitle run canceled")
            throw ce
        } catch (t: Throwable) {
            val errMsg = t.message ?: t::class.simpleName ?: "Batch error"
            AppLogger.w(TAG, "Batch pipeline interrupted: $errMsg", t)
            updateState {
                it.copy(
                    isRunning = false,
                    currentPrepPackId = null,
                    currentPrepStatus = null,
                    currentGpuPackId = null,
                    currentGpuStatus = errMsg,
                )
            }
            onNotifyProgress("SUBCOLAB — Batch Error", errMsg, false)
        } finally {
            activeChannelRef = null
            currentLane2ItemJob.set(null)
            synchronized(lock) {
                orchestratorJob = null
            }
            onBatchFinished()
        }
    }

    private suspend fun extractAudioForBatchPack(
        pack: SavedPack,
        workDir: File,
        onStatus: (String) -> Unit,
    ): File? {
        val localExtracted = extractAudioFromPack(pack, workDir, onStatus)
        if (localExtracted != null && localExtracted.exists() && localExtracted.length() > 0L) {
            return localExtracted
        }
        if (pack.isLocalVideo || !UrlUnwrapper.isValidVideoUrl(pack.sourceUrl)) {
            return null
        }
        val settingsNow = settingsRepo.settings.value
        val isYt = streamExtractor.isYouTubeUrl(pack.sourceUrl)
        val wantsGemini = subtitleEngineRouter != null &&
            !settingsNow.useCustomTunnel &&
            SubtitleEngineRouter.shouldUseGeminiForSettings(
                settings = settingsNow,
                apiKey = settingsRepo.getGeminiApiKey(),
                durationSec = (pack.durationMs / 1000.0).coerceAtLeast(0.0),
                customModels = privateStateStore.customModels.value,
                optionsOverride = _state.value.options,
            )
        if (!isYt && !wantsGemini) return null

        onStatus("Fetching audio on phone Wi-Fi...")
        val relayed = runCatching {
            streamExtractor.downloadAudioForRelay(
                url = pack.sourceUrl,
                destDir = workDir,
                cookiesFile = settingsRepo.cookiesFile,
                processId = "batch_relay_${pack.effectiveId.take(10)}",
            )
        }.getOrNull() ?: return null
        return try {
            LocalAudioExtractor.extractAudioFromFile(appContext, relayed, workDir)
        } finally {
            if (relayed.exists()) runCatching { relayed.delete() }
        }
    }

    /**
     * Runs inference for one video with its own isolated SubtitleManager instance.
     * Returns true if Gemini handled primary audio translation (so caller increments RPM pacing).
     */
    private suspend fun processSinglePreparedItem(
        pack: SavedPack,
        preparedAudio: File?,
        workDir: File,
        options: SubtitleRetranslateOptions,
        geminiCountSoFar: Int,
    ): Boolean {
        val packId = pack.effectiveId
        val itemMgr = SubtitleManager()
        val settings = settingsRepo.settings.value
        val customs = privateStateStore.customModels.value
        val apiKey = settingsRepo.getGeminiApiKey()
        val durationSec = (pack.durationMs / 1000.0).coerceAtLeast(0.0)
        val router = subtitleEngineRouter

        val hasAudio = preparedAudio != null && preparedAudio.exists() && preparedAudio.length() > 0L
        val wantsGemini = router != null &&
            hasAudio &&
            !settings.useCustomTunnel &&
            SubtitleEngineRouter.shouldUseGeminiForSettings(
                settings = settings,
                apiKey = apiKey,
                durationSec = durationSec,
                customModels = customs,
                optionsOverride = options,
            )

        var usedGemini = false

        if (wantsGemini) {
            val pacingDelayMs = BatchSubtitlePlanner.computeGeminiBatchPacingDelayMs(geminiCountSoFar)
            if (pacingDelayMs > 0L) {
                updateItemProgress(packId, "Gemini RPM pacing delay...")
                delay(pacingDelayMs)
            }
            usedGemini = true
            val gemDir = File(workDir, "gem").apply { mkdirs() }
            val outcome = try {
                router!!.tryTranslateVideoAudioWithGemini(
                    audioFile = preparedAudio!!,
                    workDir = gemDir,
                    sourceLang = options.sourceLang,
                    durationSec = durationSec,
                    qualityMode = options.qualityMode,
                    videoTitleHint = pack.titleSlug,
                    resumeFromSec = 0.0,
                    vocalBoost = options.vocalBoost,
                    customModels = customs,
                    optionsOverride = options,
                    onPartialCues = { partial ->
                        itemMgr.addExternalEnCues(partial)
                        updateItemProgress(packId, "Gemini AI: ${itemMgr.cueCount()} EN cues...")
                    },
                    onStatus = { msg -> updateItemProgress(packId, msg) },
                )
            } finally {
                runCatching { gemDir.deleteRecursively() }
            }

            when (outcome) {
                is VideoEngineOutcome.CompletedByGemini -> {
                    if (itemMgr.cueCount() <= 0 && outcome.cues.isNotEmpty()) {
                        itemMgr.loadExternalCues(outcome.cues, intoOriginal = false)
                    }
                    if (itemMgr.cueCount() <= 0) {
                        throw IllegalStateException("Gemini AI returned 0 English subtitle cues.")
                    }
                }
                is VideoEngineOutcome.FallbackToColab -> {
                    onLog("Batch Gemini fallback -> Colab for ${pack.displayName} (${outcome.reason})")
                    runColabForBatchItem(
                        pack = pack,
                        itemMgr = itemMgr,
                        initialLocalAudioFile = preparedAudio,
                        workDir = workDir,
                        options = options,
                        resumeFromSec = outcome.resumeFromSec,
                    )
                }
                is VideoEngineOutcome.RaceColabWon -> Unit
            }
        } else {
            runColabForBatchItem(
                pack = pack,
                itemMgr = itemMgr,
                initialLocalAudioFile = preparedAudio,
                workDir = workDir,
                options = options,
                resumeFromSec = 0.0,
            )
        }

        currentCoroutineContext().ensureActive()
        if (skippedCurrentPackId == packId) {
            throw CancellationException("Skipped by user")
        }
        val savedCues = onCommitPackSubtitles(pack, itemMgr, options.sourceLang)
        updateState { st ->
            BatchSubtitlePlanner.reduceItemStatus(
                st,
                packId = packId,
                status = BatchItemStatus.COMPLETED,
                progressText = "$savedCues EN cues saved",
                errorMessage = null,
                cueCount = savedCues,
            )
        }
        return usedGemini
    }

    private suspend fun runColabForBatchItem(
        pack: SavedPack,
        itemMgr: SubtitleManager,
        initialLocalAudioFile: File?,
        workDir: File,
        options: SubtitleRetranslateOptions,
        resumeFromSec: Double,
    ) {
        val packId = pack.effectiveId
        val settings = settingsRepo.settings.value
        val customs = privateStateStore.customModels.value
        val cleanUrl = if (pack.isLocalVideo) "" else pack.sourceUrl
        val isYt = cleanUrl.isNotBlank() && streamExtractor.isYouTubeUrl(cleanUrl)
        val workerScript = loadWorkerScript()
        val envVars = linkedMapOf(
            "SUBCOLAB_VIDEO_URL" to cleanUrl,
            "SUBCOLAB_SOURCE_LANG" to options.sourceLang,
            "SUBCOLAB_CLEAN_AUDIO" to if (options.cleanAudio) "True" else "False",
            "SUBCOLAB_VOCAL_BOOST" to if (options.vocalBoost) "True" else "False",
            "SUBCOLAB_BEAM_SIZE" to options.beamSize.coerceIn(1, 10).toString(),
            "SUBCOLAB_PLAYER_CLIENT" to "default",
            "SUBCOLAB_EMIT_ORIGINAL" to if (options.includeOriginal) "True" else "False",
            "SUBCOLAB_SKIP_COLAB_YT" to if (isYt) "True" else "False",
            "SUBCOLAB_LOCAL_AUDIO" to "",
            "SUBCOLAB_STREAMING_QUEUE" to "False",
            "SUBCOLAB_JOB_ID" to "",
            "SUBCOLAB_DOWNLOAD_MP4_ONLY" to "False",
            "SUBCOLAB_RESUME_SEC" to String.format(Locale.US, "%.2f", resumeFromSec),
        ).apply {
            putAll(buildWorkerEnvVars(options))
        }
        if (pack.titleSlug.isNotBlank()) envVars["SUBCOLAB_VIDEO_TITLE"] = pack.titleSlug
        options.initialPrompt.takeIf { it.isNotBlank() }?.let { envVars["SUBCOLAB_INITIAL_PROMPT"] = it }

        val botBlocked = executeColabPassForBatchItem(
            packId = packId,
            itemMgr = itemMgr,
            workerScript = workerScript,
            envVars = envVars,
            localAudioFile = initialLocalAudioFile,
            uploadLocalAudio = initialLocalAudioFile != null,
        )

        if (botBlocked && !pack.isLocalVideo && initialLocalAudioFile == null && cleanUrl.isNotBlank()) {
            updateItemProgress(packId, "Colab IP blocked — fetching audio on phone...")
            val relayDir = File(workDir, "relay").apply { mkdirs() }
            var downloaded: File? = null
            var compact: File? = null
            try {
                downloaded = streamExtractor.downloadAudioForRelay(
                    url = cleanUrl,
                    destDir = relayDir,
                    cookiesFile = settingsRepo.cookiesFile,
                    processId = "batch_bot_relay_${packId.take(10)}",
                )
                compact = LocalAudioExtractor.extractAudioFromFile(appContext, downloaded, relayDir)
                LocalAudioExtractor.assertAudioOnlyFileForColab(compact)
                val remotePath = buildSafeRemoteBatchAudioPath(packId, compact)
                try {
                    executeColabPassForBatchItem(
                        packId = packId,
                        itemMgr = itemMgr,
                        workerScript = workerScript,
                        envVars = envVars + ("SUBCOLAB_LOCAL_AUDIO" to remotePath),
                        localAudioFile = compact,
                        uploadLocalAudio = true,
                        remoteLocalPathOverride = remotePath,
                    )
                } finally {
                    runCatching { compact?.delete() }
                }
            } finally {
                runCatching { compact?.delete() }
                runCatching { downloaded?.delete() }
                runCatching { relayDir.deleteRecursively() }
            }
        }

        val asrId = options.effectiveTranscribeModelId(
            customs,
            includeWhisperJav = settingsRepo.settings.value.whisperJavUnlocked,
        )
        val effTransId = AiModelCatalog.resolveEffectiveTranslateModelId(asrId, options.translateModelId, customs)
        if (AiModelCatalog.isGeminiTranslate(effTransId, customs) &&
            !AiModelCatalog.isGeminiAsr(asrId, customs) &&
            itemMgr.cueCount() == 0 &&
            itemMgr.origCueCount() > 0
        ) {
            val origCues = itemMgr.getSortedOrigCues()
            updateItemProgress(packId, "Translating ${origCues.size} ASR cues via Gemini...")
            val translated = subtitleEngineRouter?.tryTranslateCuesTextOnly(
                cues = origCues,
                qualityMode = options.qualityMode,
                sourceLangHint = itemMgr.detectedOrigLang ?: options.sourceLang,
                onStatus = { msg -> updateItemProgress(packId, msg) },
            )?.getOrThrow().orEmpty()
            if (translated.isNotEmpty()) {
                itemMgr.loadExternalCues(translated, intoOriginal = false)
            }
        }

        if (itemMgr.cueCount() <= 0) {
            throw IllegalStateException("Colab ASR/Translate returned 0 English subtitle cues.")
        }
    }

    private suspend fun executeColabPassForBatchItem(
        packId: String,
        itemMgr: SubtitleManager,
        workerScript: String,
        envVars: Map<String, String>,
        localAudioFile: File?,
        uploadLocalAudio: Boolean,
        remoteLocalPathOverride: String? = null,
    ): Boolean {
        val settings = settingsRepo.settings.value
        var botBlocked = false
        fun handleLine(rawLine: String) {
            val ev = itemMgr.processLine(rawLine) ?: return
            when (ev) {
                is WorkerEvent.BotBlocked -> botBlocked = true
                is WorkerEvent.Status -> updateItemProgress(packId, ev.message)
                is WorkerEvent.CueArrived -> updateItemProgress(packId, "Translating (${ev.totalCount} EN cues)...")
                is WorkerEvent.OrigCueArrived -> updateItemProgress(packId, "Original captions (${ev.totalCount} cues)...")
                else -> Unit
            }
        }

        if (settings.useCustomTunnel && settings.customTunnelUrl.isNotBlank()) {
            if (uploadLocalAudio && localAudioFile != null) {
                throw IllegalStateException("Local audio translation requires Google Colab T4 mode (disable Custom Tunnel).")
            }
            updateItemProgress(packId, "Connecting to Custom Colab Tunnel...")
            colabClient.executeViaCustomTunnel(
                tunnelBaseUrl = settings.customTunnelUrl,
                tunnelToken = settings.customTunnelToken,
                workerScript = workerScript,
                envVars = envVars,
            ) { line -> handleLine(line) }
            return botBlocked
        }

        val initialRuntime = colabClient.ensureWarmT4Runtime { msg -> updateItemProgress(packId, msg) }
        onPrewarmedSession(initialRuntime)
        var lastUsedSession = initialRuntime

        if (uploadLocalAudio && localAudioFile != null) {
            LocalAudioExtractor.assertAudioOnlyFileForColab(localAudioFile)
            val remoteLocalPath = remoteLocalPathOverride
                ?: buildSafeRemoteBatchAudioPath(packId, localAudioFile)
            val kb = localAudioFile.length() / 1024
            try {
                colabClient.executeWorkerWithAutoRecover(
                    workerScript = workerScript,
                    envVars = envVars + ("SUBCOLAB_LOCAL_AUDIO" to remoteLocalPath),
                    initialSession = initialRuntime,
                    onStatus = { msg -> updateItemProgress(packId, msg) },
                    onBeforeExecute = { session ->
                        lastUsedSession = session
                        onPrewarmedSession(session)
                        updateItemProgress(packId, "Uploading audio ($kb KB) to warm T4 GPU...")
                        colabClient.uploadFile(session, localAudioFile, remoteLocalPath)
                    },
                    onOutputLine = { line -> handleLine(line) },
                )
            } finally {
                runCatching { localAudioFile.delete() }
                runCatching { colabClient.deleteRemoteFile(lastUsedSession, remoteLocalPath) }
            }
            return botBlocked
        }

        colabClient.executeWorkerWithAutoRecover(
            workerScript = workerScript,
            envVars = envVars,
            initialSession = initialRuntime,
            onStatus = { msg -> updateItemProgress(packId, msg) },
            onBeforeExecute = { session ->
                lastUsedSession = session
                onPrewarmedSession(session)
                if (settingsRepo.cookiesFile.exists() && settingsRepo.cookiesFile.length() > 0L) {
                    colabClient.uploadFile(session, settingsRepo.cookiesFile, "/content/cookies.txt")
                }
            },
            onOutputLine = { line -> handleLine(line) },
        )
        return botBlocked
    }

    private fun buildSafeRemoteBatchAudioPath(packId: String, audioFile: File): String {
        val safePack = packId.replace(Regex("[^A-Za-z0-9_-]"), "").take(12).ifBlank { "item" }
        val safeExt = audioFile.extension.lowercase().replace(Regex("[^a-z0-9]"), "").ifBlank { "m4a" }
        return "/content/subcolab_batch_${safePack}_${System.currentTimeMillis()}.$safeExt"
    }

    private fun updateItemProgress(packId: String, msg: String) {
        updateState { st ->
            BatchSubtitlePlanner.reduceItemStatus(
                st.copy(currentGpuStatus = msg),
                packId = packId,
                status = BatchItemStatus.TRANSLATING,
                progressText = msg,
            )
        }
    }

    private inline fun updateState(transform: (BatchSubtitleState) -> BatchSubtitleState) {
        synchronized(lock) {
            _state.value = transform(_state.value)
        }
    }
}
