package com.subcolab.android.service

import android.content.Context
import android.os.Build
import android.os.PowerManager
import com.subcolab.android.media.ClipMediaInfo
import com.subcolab.android.media.FfmpegCutMergeEngine
import com.subcolab.android.media.FfmpegEditOutcome
import com.subcolab.android.media.FfmpegResolutionPreset
import com.subcolab.android.media.ValidatedCutSegment
import com.subcolab.android.util.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

enum class FfmpegJobStatus {
    IDLE,
    RUNNING,
    SUCCEEDED,
    FAILED,
    CANCELLED,
}

enum class FfmpegJobMode(val badgeLabel: String) {
    CUT("CUT"),
    MERGE("MERGE"),
    MULTI_CUT_SEPARATE("MULTI-CUT SEPARATE"),
    MULTI_CUT_MERGE("MULTI-CUT MERGE"),
}

data class FfmpegJobState(
    val jobId: String? = null,
    val mode: FfmpegJobMode = FfmpegJobMode.CUT,
    val status: FfmpegJobStatus = FfmpegJobStatus.IDLE,
    val progress: Float = 0f,
    val statusText: String = "",
    val outputNames: List<String> = emptyList(),
    val clipLabels: List<String> = emptyList(),
    val errorMessage: String? = null,
    val thermalWarning: String? = null,
    val savedOutcomes: List<FfmpegEditOutcome> = emptyList(),
    val isVideo: Boolean = true,
    val resolutionPreset: FfmpegResolutionPreset = FfmpegResolutionPreset.P720,
    val sourceUri: String? = null,
    val sourceFilePath: String? = null,
    val sourceDisplayName: String? = null,
    val sourceDurationMs: Long = 0L,
    val updatedAtMs: Long = 0L,
    val completionSeq: Long = 0L,
) {
    val isRunning: Boolean
        get() = status == FfmpegJobStatus.RUNNING

    val isVisibleInTab: Boolean
        get() = FfmpegJobStateReducer.shouldShowFfmpegTab(status)

    val canDismiss: Boolean
        get() = status == FfmpegJobStatus.FAILED || status == FfmpegJobStatus.CANCELLED
}

/**
 * Pure JVM-testable state reducer for [FfmpegJobState] transitions.
 */
object FfmpegJobStateReducer {

    fun shouldShowFfmpegTab(status: FfmpegJobStatus): Boolean {
        return status == FfmpegJobStatus.RUNNING || status == FfmpegJobStatus.FAILED
    }

    fun onStart(
        previous: FfmpegJobState,
        jobId: String,
        mode: FfmpegJobMode,
        statusText: String,
        outputNames: List<String>,
        clipLabels: List<String>,
        isVideo: Boolean,
        resolutionPreset: FfmpegResolutionPreset = FfmpegResolutionPreset.P720,
        sourceUri: String? = null,
        sourceFilePath: String? = null,
        sourceDisplayName: String? = null,
        sourceDurationMs: Long = 0L,
        nowMs: Long = System.currentTimeMillis(),
    ): FfmpegJobState {
        return FfmpegJobState(
            jobId = jobId,
            mode = mode,
            status = FfmpegJobStatus.RUNNING,
            progress = 0f,
            statusText = statusText,
            outputNames = outputNames,
            clipLabels = clipLabels,
            errorMessage = null,
            thermalWarning = null,
            savedOutcomes = emptyList(),
            isVideo = isVideo,
            resolutionPreset = resolutionPreset,
            sourceUri = sourceUri,
            sourceFilePath = sourceFilePath,
            sourceDisplayName = sourceDisplayName,
            sourceDurationMs = sourceDurationMs,
            updatedAtMs = nowMs,
            completionSeq = previous.completionSeq,
        )
    }

    fun onProgress(
        current: FfmpegJobState,
        progress: Float? = null,
        statusText: String? = null,
        thermalWarning: String? = current.thermalWarning,
        nowMs: Long = System.currentTimeMillis(),
    ): FfmpegJobState {
        if (current.status != FfmpegJobStatus.RUNNING) return current
        return current.copy(
            progress = progress?.coerceIn(0f, 0.99f) ?: current.progress,
            statusText = statusText ?: current.statusText,
            thermalWarning = thermalWarning,
            updatedAtMs = nowMs,
        )
    }

    fun onSucceeded(
        current: FfmpegJobState,
        outcomes: List<FfmpegEditOutcome>,
        nowMs: Long = System.currentTimeMillis(),
    ): FfmpegJobState {
        return current.copy(
            status = FfmpegJobStatus.SUCCEEDED,
            progress = 1f,
            statusText = if (outcomes.size <= 1) {
                "Saved ${outcomes.firstOrNull()?.outputFileName.orEmpty()}".trim()
            } else {
                "Saved ${outcomes.size} parts"
            },
            outputNames = outcomes.map { it.outputFileName }.ifEmpty { current.outputNames },
            errorMessage = null,
            thermalWarning = null,
            savedOutcomes = outcomes,
            updatedAtMs = nowMs,
            completionSeq = current.completionSeq + 1L,
        )
    }

    fun onFailed(
        current: FfmpegJobState,
        errorMessage: String,
        nowMs: Long = System.currentTimeMillis(),
    ): FfmpegJobState {
        return current.copy(
            status = FfmpegJobStatus.FAILED,
            progress = 0f,
            statusText = "Failed",
            errorMessage = errorMessage.ifBlank { "FFmpeg operation failed" },
            savedOutcomes = emptyList(),
            updatedAtMs = nowMs,
        )
    }

    fun onCancelled(
        current: FfmpegJobState,
        reason: String = "Cancelled",
        nowMs: Long = System.currentTimeMillis(),
    ): FfmpegJobState {
        return current.copy(
            status = FfmpegJobStatus.CANCELLED,
            progress = 0f,
            statusText = reason,
            errorMessage = null,
            thermalWarning = null,
            savedOutcomes = emptyList(),
            updatedAtMs = nowMs,
        )
    }

    fun onDismissed(current: FfmpegJobState, nowMs: Long = System.currentTimeMillis()): FfmpegJobState {
        if (current.status == FfmpegJobStatus.RUNNING) return current
        return FfmpegJobState(updatedAtMs = nowMs, completionSeq = current.completionSeq)
    }
}

/**
 * App-scoped, on-demand FFmpeg job runner backed by [FfmpegForegroundService] (`mediaProcessing`).
 * Zero idle footprint: no polling loops, no preloaded engine, and the service stops immediately
 * upon job completion, failure, cancellation, or system timeout.
 */
class FfmpegJobManager(
    private val appContext: Context,
    private val onJobActiveChanged: (Boolean) -> Unit = {},
    private val onLibraryRefreshNeeded: () -> Unit = {},
) {
    companion object {
        private const val TAG = "FfmpegJobManager"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(FfmpegJobState())
    val state: StateFlow<FfmpegJobState> = _state.asStateFlow()

    private val activeJobRef = AtomicReference<Job?>(null)
    private val activeProcessRef = AtomicReference<Process?>(null)
    private val lock = Any()

    @Volatile
    private var lastCompletionHandledSeq: Long = 0L

    fun isRunning(): Boolean = _state.value.isRunning

    fun consumeCompletionEvent(seq: Long): Boolean {
        return synchronized(lock) {
            if (seq > lastCompletionHandledSeq) {
                lastCompletionHandledSeq = seq
                true
            } else {
                false
            }
        }
    }

    fun startCutJob(
        clip: ClipMediaInfo,
        startMs: Long,
        endMs: Long,
        exactReencode: Boolean,
        customFileStem: String?,
        resolutionPreset: FfmpegResolutionPreset = FfmpegResolutionPreset.P720,
    ): Boolean {
        val outExt = if (clip.isVideo) "mp4" else clip.containerExt.ifBlank { "m4a" }
        val expectedName = customFileStem?.takeIf { it.isNotBlank() }?.let { "$it.$outExt" }
            ?: FfmpegCutMergeEngine.buildSafeOutputFileName(clip.displayName.substringBeforeLast('.'), "cut", outExt)
        val clipLabel = "${clip.displayName} (${FfmpegCutMergeEngine.formatMsToCompact(startMs)}–${FfmpegCutMergeEngine.formatMsToCompact(endMs)})"
        return launchJob(
            mode = FfmpegJobMode.CUT,
            initialStatus = "Starting cut...",
            outputNames = listOf(expectedName),
            clipLabels = listOf(clipLabel),
            isVideo = clip.isVideo,
            resolutionPreset = resolutionPreset,
            sourceClip = clip,
        ) { onStatus, onProgress, onProcess, onThermalWarn ->
            FfmpegCutMergeEngine.executeCut(
                context = appContext,
                clip = clip,
                startMs = startMs,
                endMs = endMs,
                exactReencode = exactReencode,
                customFileStem = customFileStem,
                onStatus = onStatus,
                onProgress = onProgress,
                onProcessStarted = onProcess,
                thermalStatusProvider = { currentThermalStatus() },
                onThermalWarning = onThermalWarn,
            ).map { listOf(it) }
        }
    }

    fun startMultiCutPartsJob(
        clip: ClipMediaInfo,
        segments: List<ValidatedCutSegment>,
        exactReencode: Boolean,
        resolutionPreset: FfmpegResolutionPreset = FfmpegResolutionPreset.P720,
    ): Boolean {
        val outExt = if (clip.isVideo) "mp4" else clip.containerExt.ifBlank { "m4a" }
        val baseStem = clip.displayName.substringBeforeLast('.').ifBlank { "SUBCOLAB_Media" }
        val expectedNames = segments.mapIndexed { i, seg ->
            val stem = seg.customStem.ifBlank {
                if (segments.size == 1) "${baseStem}_cut" else "${baseStem}_part${i + 1}"
            }
            "$stem.$outExt"
        }
        val clipLabels = segments.mapIndexed { i, seg ->
            "Part #${i + 1}: ${FfmpegCutMergeEngine.formatMsToCompact(seg.startMs)}–${FfmpegCutMergeEngine.formatMsToCompact(seg.endMs)}"
        }
        return launchJob(
            mode = FfmpegJobMode.MULTI_CUT_SEPARATE,
            initialStatus = "Creating ${segments.size} parts...",
            outputNames = expectedNames,
            clipLabels = clipLabels,
            isVideo = clip.isVideo,
            resolutionPreset = resolutionPreset,
            sourceClip = clip,
        ) { onStatus, onProgress, onProcess, onThermalWarn ->
            FfmpegCutMergeEngine.executeCutMultipleParts(
                context = appContext,
                clip = clip,
                segments = segments,
                exactReencode = exactReencode,
                onStatus = onStatus,
                onProgress = onProgress,
                onProcessStarted = onProcess,
                thermalStatusProvider = { currentThermalStatus() },
                onThermalWarning = onThermalWarn,
            )
        }
    }

    fun startCutAndMergeSegmentsJob(
        clip: ClipMediaInfo,
        segments: List<ValidatedCutSegment>,
        outputStem: String,
        exactReencode: Boolean,
        resolutionPreset: FfmpegResolutionPreset = FfmpegResolutionPreset.P720,
    ): Boolean {
        val outExt = if (clip.isVideo) "mp4" else clip.containerExt.ifBlank { "m4a" }
        val clipLabels = segments.mapIndexed { i, seg ->
            "Seg #${i + 1}: ${FfmpegCutMergeEngine.formatMsToCompact(seg.startMs)}–${FfmpegCutMergeEngine.formatMsToCompact(seg.endMs)}"
        }
        return launchJob(
            mode = FfmpegJobMode.MULTI_CUT_MERGE,
            initialStatus = "Cutting & merging ${segments.size} segments...",
            outputNames = listOf("$outputStem.$outExt"),
            clipLabels = clipLabels,
            isVideo = clip.isVideo,
            resolutionPreset = resolutionPreset,
            sourceClip = clip,
        ) { onStatus, onProgress, onProcess, onThermalWarn ->
            FfmpegCutMergeEngine.executeCutAndMergeSegments(
                context = appContext,
                clip = clip,
                segments = segments,
                outputStem = outputStem,
                exactReencode = exactReencode,
                onStatus = onStatus,
                onProgress = onProgress,
                onProcessStarted = onProcess,
                thermalStatusProvider = { currentThermalStatus() },
                onThermalWarning = onThermalWarn,
            ).map { listOf(it) }
        }
    }

    fun startMergeJob(
        clips: List<ClipMediaInfo>,
        isVideo: Boolean,
        reencodeIfNeeded: Boolean,
        customFileStem: String?,
        resolutionPreset: FfmpegResolutionPreset = FfmpegResolutionPreset.P720,
    ): Boolean {
        val outExt = if (isVideo) "mp4" else clips.firstOrNull()?.containerExt?.ifBlank { "m4a" } ?: "m4a"
        val baseStem = clips.firstOrNull()?.displayName?.substringBeforeLast('.') ?: "SUBCOLAB_Media"
        val expectedName = customFileStem?.takeIf { it.isNotBlank() }?.let { "$it.$outExt" }
            ?: FfmpegCutMergeEngine.buildSafeOutputFileName(baseStem, "merged", outExt)
        val clipLabels = clips.mapIndexed { idx, c -> "${idx + 1}. ${c.displayName}" }
        return launchJob(
            mode = FfmpegJobMode.MERGE,
            initialStatus = if (reencodeIfNeeded) "Preparing re-encode & merge (${resolutionPreset.label})..." else "Starting lossless merge...",
            outputNames = listOf(expectedName),
            clipLabels = clipLabels,
            isVideo = isVideo,
            resolutionPreset = resolutionPreset,
            sourceClip = clips.firstOrNull(),
        ) { onStatus, onProgress, onProcess, onThermalWarn ->
            FfmpegCutMergeEngine.executeMerge(
                context = appContext,
                clips = clips,
                isVideo = isVideo,
                reencodeIfNeeded = reencodeIfNeeded,
                customFileStem = customFileStem,
                resolutionPreset = resolutionPreset,
                onStatus = onStatus,
                onProgress = onProgress,
                onProcessStarted = onProcess,
                thermalStatusProvider = { currentThermalStatus() },
                onThermalWarning = onThermalWarn,
            ).map { listOf(it) }
        }
    }

    fun cancelCurrentJob(reason: String = "Cancelled by user") {
        val proc = activeProcessRef.getAndSet(null)
        if (proc != null) {
            AppLogger.i(TAG, "Forcibly terminating active FFmpeg subprocess ($reason)")
            runCatching { proc.destroyForcibly() }
        }
        val job = activeJobRef.getAndSet(null)
        if (job != null) {
            job.cancel(CancellationException(reason))
        }
        _state.update { cur ->
            if (cur.status == FfmpegJobStatus.RUNNING) {
                FfmpegJobStateReducer.onCancelled(cur, reason)
            } else {
                cur
            }
        }
        onJobActiveChanged(false)
        FfmpegForegroundService.stop(appContext)
    }

    fun dismissError() {
        _state.update { FfmpegJobStateReducer.onDismissed(it) }
    }

    fun clearTerminalState() {
        _state.update { cur ->
            if (cur.status == FfmpegJobStatus.RUNNING) cur else FfmpegJobStateReducer.onDismissed(cur)
        }
    }

    private fun currentThermalStatus(): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return 0
        return runCatching {
            val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm?.currentThermalStatus ?: PowerManager.THERMAL_STATUS_NONE
        }.getOrDefault(0)
    }

    private fun launchJob(
        mode: FfmpegJobMode,
        initialStatus: String,
        outputNames: List<String>,
        clipLabels: List<String>,
        isVideo: Boolean,
        resolutionPreset: FfmpegResolutionPreset,
        sourceClip: ClipMediaInfo?,
        work: suspend (
            onStatus: (String) -> Unit,
            onProgress: (Float) -> Unit,
            onProcessStarted: (Process) -> Unit,
            onThermalWarning: (String) -> Unit,
        ) -> Result<List<FfmpegEditOutcome>>,
    ): Boolean {
        synchronized(lock) {
            if (_state.value.isRunning) return false
            val jobId = UUID.randomUUID().toString().take(8)
            _state.update { prev ->
                FfmpegJobStateReducer.onStart(
                    previous = prev,
                    jobId = jobId,
                    mode = mode,
                    statusText = initialStatus,
                    outputNames = outputNames,
                    clipLabels = clipLabels,
                    isVideo = isVideo,
                    resolutionPreset = resolutionPreset,
                    sourceUri = sourceClip?.uriString,
                    sourceFilePath = sourceClip?.filePath,
                    sourceDisplayName = sourceClip?.displayName,
                    sourceDurationMs = sourceClip?.durationMs ?: 0L,
                )
            }
        }

        onJobActiveChanged(true)
        FfmpegForegroundService.start(appContext)

        val launched = scope.launch {
            try {
                val result = work(
                    { msg ->
                        _state.update { FfmpegJobStateReducer.onProgress(it, statusText = msg) }
                    },
                    { frac ->
                        _state.update { FfmpegJobStateReducer.onProgress(it, progress = frac) }
                    },
                    { proc ->
                        activeProcessRef.set(proc)
                    },
                    { warnMsg ->
                        _state.update { FfmpegJobStateReducer.onProgress(it, thermalWarning = warnMsg) }
                    },
                )

                result.onSuccess { outcomes ->
                    _state.update { FfmpegJobStateReducer.onSucceeded(it, outcomes) }
                    onLibraryRefreshNeeded()
                    val summary = if (outcomes.size <= 1) {
                        outcomes.firstOrNull()?.outputFileName ?: outputNames.firstOrNull().orEmpty()
                    } else {
                        "${outcomes.size} files (${outcomes.first().outputFileName}, ...)"
                    }
                    FfmpegForegroundService.postCompletionNotification(
                        context = appContext,
                        title = "FFmpeg ${mode.badgeLabel} complete",
                        body = if (summary.isNotBlank()) "Saved $summary" else "Saved to library",
                    )
                }.onFailure { err ->
                    val errText = err.message ?: "FFmpeg operation failed"
                    AppLogger.w(TAG, "FFmpeg job failed: $errText")
                    _state.update { FfmpegJobStateReducer.onFailed(it, errText) }
                    FfmpegForegroundService.postCompletionNotification(
                        context = appContext,
                        title = "FFmpeg ${mode.badgeLabel} failed",
                        body = errText.take(180),
                    )
                }
            } catch (ce: CancellationException) {
                val msg = ce.message?.takeIf { it.isNotBlank() } ?: "Cancelled"
                _state.update { cur ->
                    if (cur.status == FfmpegJobStatus.RUNNING) {
                        FfmpegJobStateReducer.onCancelled(cur, msg)
                    } else {
                        cur
                    }
                }
            } catch (t: Throwable) {
                val msg = t.message ?: "FFmpeg operation failed"
                AppLogger.e(TAG, "Unexpected FFmpeg job crash", t)
                _state.update { FfmpegJobStateReducer.onFailed(it, msg) }
                FfmpegForegroundService.postCompletionNotification(
                    context = appContext,
                    title = "FFmpeg ${mode.badgeLabel} failed",
                    body = msg.take(180),
                )
            } finally {
                val leftoverProc = activeProcessRef.getAndSet(null)
                if (leftoverProc?.isAlive == true) {
                    runCatching { leftoverProc.destroyForcibly() }
                }
                activeJobRef.set(null)
                onJobActiveChanged(false)
                FfmpegForegroundService.stop(appContext)
            }
        }
        activeJobRef.set(launched)
        return true
    }
}
