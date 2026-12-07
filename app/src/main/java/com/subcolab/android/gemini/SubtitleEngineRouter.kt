package com.subcolab.android.gemini

import com.subcolab.android.colab.ColabClient
import com.subcolab.android.data.SettingsRepository
import com.subcolab.android.media.LocalAudioExtractor
import com.subcolab.android.model.AppSettings
import com.subcolab.android.model.ProcessingEngine
import com.subcolab.android.model.StructuredMusicCue
import com.subcolab.android.model.StructuredVideoCue
import com.subcolab.android.model.SubtitleCue
import com.subcolab.android.model.SubtitleQualityMode
import com.subcolab.android.util.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.io.File

sealed class VideoEngineOutcome {
    data class CompletedByGemini(val cues: List<SubtitleCue>) : VideoEngineOutcome()
    data class FallbackToColab(
        val partialCues: List<SubtitleCue>,
        val resumeFromSec: Double,
        val reason: String,
    ) : VideoEngineOutcome()
    data class RaceColabWon(val reason: String = "Colab finished first") : VideoEngineOutcome()
}

/**
 * Single router deciding Gemini API vs Colab Whisper vs Warm Race vs Long-Video Colab routing
 * across Watch Now, Download + Translate, Local Video, Retranslate, and Get Lyrics.
 */
class SubtitleEngineRouter(
    private val settingsRepo: SettingsRepository,
    private val geminiRegistry: GeminiModelRegistry,
    private val geminiClient: GeminiClient,
    private val colabClient: ColabClient,
) {
    companion object {
        private const val TAG = "SubtitleEngineRouter"
        const val SINGLE_CALL_MAX_SEC = 300.0        // <= 5 min -> single Gemini call
        const val MACRO_CHUNK_SEC = 150.0            // 2.5 min per Gemini macro-chunk

        fun shouldUseGeminiForSettings(
            settings: AppSettings,
            apiKey: String?,
            durationSec: Double,
        ): Boolean {
            if (settings.processingEngine == ProcessingEngine.COLAB_ONLY) return false
            if (apiKey.isNullOrBlank()) return false
            val thresholdSec = settings.resolvedPreferColabThresholdMin * 60.0
            if (settings.preferColabOver10Min && durationSec > thresholdSec &&
                settings.processingEngine != ProcessingEngine.GEMINI_ONLY
            ) {
                return false
            }
            return true
        }

        fun shouldRaceWithWarmColab(
            settings: AppSettings,
            apiKey: String?,
            hasWarmColabSession: Boolean,
        ): Boolean {
            return settings.processingEngine == ProcessingEngine.AUTO_GEMINI_THEN_COLAB &&
                settings.raceWhenColabWarm &&
                hasWarmColabSession &&
                !apiKey.isNullOrBlank()
        }
    }

    /**
     * Runs Gemini on an extracted/local audio file for a video (single call <=5 min, or 2.5 min macro-chunks >5 min).
     * Never wakes Colab on its own; returns FallbackToColab when AUTO mode cascades or long-video toggle triggers.
     */
    suspend fun tryTranslateVideoAudioWithGemini(
        audioFile: File,
        workDir: File,
        sourceLang: String,
        durationSec: Double,
        qualityMode: SubtitleQualityMode,
        videoTitleHint: String?,
        resumeFromSec: Double = 0.0,
        vocalBoost: Boolean = false,
        onPartialCues: suspend (List<SubtitleCue>) -> Unit,
        onStatus: (String) -> Unit,
    ): VideoEngineOutcome {
        currentCoroutineContext().ensureActive()
        val settings = settingsRepo.settings.value
        val apiKey = settingsRepo.getGeminiApiKey()

        if (settings.processingEngine == ProcessingEngine.COLAB_ONLY) {
            return VideoEngineOutcome.FallbackToColab(emptyList(), resumeFromSec, "Processing Engine set to Colab Whisper Only")
        }
        if (apiKey.isNullOrBlank()) {
            if (settings.processingEngine == ProcessingEngine.GEMINI_ONLY) {
                throw IllegalStateException("Gemini API Only is selected, but no Google AI Studio API key is configured in Settings.")
            }
            return VideoEngineOutcome.FallbackToColab(emptyList(), resumeFromSec, "No Gemini API key configured")
        }
        val thresholdMin = settings.resolvedPreferColabThresholdMin
        val thresholdSec = thresholdMin * 60.0
        if (settings.preferColabOver10Min && durationSec > thresholdSec &&
            settings.processingEngine != ProcessingEngine.GEMINI_ONLY
        ) {
            return VideoEngineOutcome.FallbackToColab(
                emptyList(),
                resumeFromSec,
                "Video exceeds $thresholdMin min and 'Prefer Colab for Videos > $thresholdMin min' is enabled",
            )
        }

        val collectedCues = ArrayList<SubtitleCue>()
        val safeDuration = durationSec.takeIf { it > 1.0 } ?: estimateAudioDurationSec(audioFile)
        val effectiveDuration = (safeDuration - resumeFromSec).coerceAtLeast(0.0)

        if (effectiveDuration <= SINGLE_CALL_MAX_SEC && safeDuration <= SINGLE_CALL_MAX_SEC) {
            val tag = "gem_single_${System.currentTimeMillis()}"
            val (compactFile, mime) = geminiClient.prepareCompactAudioForGemini(
                inputMediaFile = audioFile,
                outDir = workDir,
                tag = tag,
                startSec = resumeFromSec,
                durationSec = 0.0,
                vocalBoost = vocalBoost,
            )
            try {
                currentCoroutineContext().ensureActive()
                val res = geminiClient.transcribeVideoChunkEnglishOnly(
                    apiKey = apiKey,
                    audioFile = compactFile,
                    audioMimeType = mime,
                    sourceLang = sourceLang,
                    qualityMode = qualityMode,
                    continuityContextCues = emptyList(),
                    offsetMs = (resumeFromSec * 1000.0).toLong(),
                    videoTitleHint = videoTitleHint,
                    vocalBoost = vocalBoost,
                    onStatus = onStatus,
                )
                if (res.isSuccess) {
                    val mapped = res.getOrThrow().mapIndexed { idx, c ->
                        SubtitleCue(index = idx + 1, startMs = c.startMs, endMs = c.endMs, text = c.text)
                    }
                    onPartialCues(mapped)
                    return VideoEngineOutcome.CompletedByGemini(mapped)
                }
                val err = res.exceptionOrNull()!!
                if (err is CancellationException) throw err
                if (settings.processingEngine == ProcessingEngine.GEMINI_ONLY) throw err
                return VideoEngineOutcome.FallbackToColab(emptyList(), resumeFromSec, err.message ?: "Gemini failed")
            } finally {
                if (compactFile != audioFile) runCatching { compactFile.delete() }
            }
        }

        // > 5 minutes -> 2.5-min macro chunks with last 2 cues continuity context + on-device offset
        var cursorSec = resumeFromSec
        val totalEndSec = safeDuration.coerceAtLeast(resumeFromSec + MACRO_CHUNK_SEC)
        var tailStructured = emptyList<StructuredVideoCue>()
        var chunkIdx = 0

        while (cursorSec < totalEndSec - 1.0) {
            currentCoroutineContext().ensureActive()
            val chunkLen = minOf(MACRO_CHUNK_SEC, totalEndSec - cursorSec)
            chunkIdx++
            onStatus("Gemini API: Translating segment $chunkIdx (${cursorSec.toInt()}s-${(cursorSec + chunkLen).toInt()}s)...")
            val tag = "gem_chunk_${chunkIdx}_${System.currentTimeMillis()}"
            val (compactFile, mime) = geminiClient.prepareCompactAudioForGemini(
                inputMediaFile = audioFile,
                outDir = workDir,
                tag = tag,
                startSec = cursorSec,
                durationSec = chunkLen,
                vocalBoost = vocalBoost,
            )
            val res = try {
                currentCoroutineContext().ensureActive()
                geminiClient.transcribeVideoChunkEnglishOnly(
                    apiKey = apiKey,
                    audioFile = compactFile,
                    audioMimeType = mime,
                    sourceLang = sourceLang,
                    qualityMode = qualityMode,
                    continuityContextCues = tailStructured,
                    offsetMs = (cursorSec * 1000.0).toLong(),
                    videoTitleHint = videoTitleHint,
                    vocalBoost = vocalBoost,
                    onStatus = onStatus,
                )
            } finally {
                if (compactFile != audioFile) runCatching { compactFile.delete() }
            }

            if (res.isFailure) {
                val err = res.exceptionOrNull()!!
                if (settings.processingEngine == ProcessingEngine.GEMINI_ONLY) {
                    throw err
                }
                AppLogger.w(TAG, "Gemini macro-chunk $chunkIdx failed at ${cursorSec}s (${err.message}); handing remainder to Colab Whisper")
                return VideoEngineOutcome.FallbackToColab(
                    partialCues = collectedCues.toList(),
                    resumeFromSec = cursorSec,
                    reason = err.message ?: "Gemini failed on segment $chunkIdx",
                )
            }

            val rawChunkCues = res.getOrThrow()
            tailStructured = rawChunkCues.takeLast(2)
            val startIdx = collectedCues.size
            val chunkSubtitleCues = rawChunkCues.mapIndexed { i, sc ->
                SubtitleCue(index = startIdx + i + 1, startMs = sc.startMs, endMs = sc.endMs, text = sc.text)
            }
            collectedCues.addAll(chunkSubtitleCues)
            onPartialCues(chunkSubtitleCues)
            cursorSec += chunkLen
        }

        if (collectedCues.isEmpty()) {
            val msg = "Gemini produced 0 cues across segmented video"
            if (settings.processingEngine == ProcessingEngine.GEMINI_ONLY) throw IllegalStateException(msg)
            return VideoEngineOutcome.FallbackToColab(emptyList(), resumeFromSec, msg)
        }
        return VideoEngineOutcome.CompletedByGemini(collectedCues.toList())
    }

    /**
     * Warm Race Mode: ONLY when `raceWhenColabWarm == true` AND Colab already has a warm activeSession!
     * Races Gemini vs Colab Whisper; first valid non-empty cue result wins and cancels the loser.
     */
    suspend fun raceGeminiAndWarmColab(
        runGemini: suspend () -> VideoEngineOutcome,
        runWarmColab: suspend () -> List<SubtitleCue>,
    ): VideoEngineOutcome = coroutineScope {
        val resultChannel = Channel<VideoEngineOutcome>(capacity = 2)
        val gemJob = launch {
            try {
                val out = runGemini()
                if (out is VideoEngineOutcome.CompletedByGemini && out.cues.isNotEmpty()) {
                    resultChannel.trySend(out)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                AppLogger.d(TAG, "Warm race Gemini contender ended without win: ${t.message}")
            }
        }
        val colabJob = launch {
            try {
                val cues = runWarmColab()
                if (cues.isNotEmpty()) {
                    resultChannel.trySend(VideoEngineOutcome.RaceColabWon())
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                AppLogger.d(TAG, "Warm race Colab contender ended without win: ${t.message}")
            }
        }

        val monitorJob = launch {
            gemJob.join()
            colabJob.join()
            resultChannel.close()
        }

        val winner = resultChannel.receiveCatching().getOrNull()
        monitorJob.cancel()
        when (winner) {
            is VideoEngineOutcome.CompletedByGemini -> {
                colabJob.cancel()
                winner
            }
            is VideoEngineOutcome.RaceColabWon -> {
                gemJob.cancel()
                winner
            }
            else -> {
                gemJob.cancel()
                colabJob.cancel()
                VideoEngineOutcome.FallbackToColab(emptyList(), 0.0, "Both warm-race contenders returned empty cues")
            }
        }
    }

    suspend fun tryGenerateMusicLyricsWithGemini(
        audioFile: File,
        workDir: File,
        trackTitle: String,
        artistHint: String?,
        qualityMode: SubtitleQualityMode,
        onStatus: (String) -> Unit,
    ): Result<List<StructuredMusicCue>> {
        val apiKey = settingsRepo.getGeminiApiKey()
            ?: return Result.failure(IllegalStateException("No Gemini API key configured"))
        val (compactFile, mime) = geminiClient.prepareCompactAudioForGemini(
            inputMediaFile = audioFile,
            outDir = workDir,
            tag = "gem_music_${System.currentTimeMillis()}",
            startSec = 0.0,
            durationSec = 360.0,
        )
        return try {
            geminiClient.transcribeMusicThreeLineLyrics(
                apiKey = apiKey,
                audioFile = compactFile,
                audioMimeType = mime,
                trackTitle = trackTitle,
                artistHint = artistHint,
                qualityMode = qualityMode,
                onStatus = onStatus,
            )
        } finally {
            if (compactFile != audioFile) runCatching { compactFile.delete() }
        }
    }

    suspend fun tryEnrichWhisperMusicCuesTextOnly(
        origCues: List<SubtitleCue>,
        fallbackEnCues: List<SubtitleCue>,
        trackTitle: String,
        qualityMode: SubtitleQualityMode,
    ): Result<List<StructuredMusicCue>> {
        val apiKey = settingsRepo.getGeminiApiKey()
            ?: return Result.failure(IllegalStateException("No Gemini API key configured"))
        return geminiClient.enrichWhisperMusicCuesTextOnly(
            apiKey = apiKey,
            qualityMode = qualityMode,
            origCues = origCues,
            fallbackEnCues = fallbackEnCues,
            trackTitle = trackTitle,
        )
    }

    suspend fun tryTranslateAndTransliterateExistingLines(
        lines: List<String>,
        trackTitle: String,
        qualityMode: SubtitleQualityMode,
        onStatus: (String) -> Unit = {},
    ): Result<Map<Int, Pair<String, String>>> {
        val apiKey = settingsRepo.getGeminiApiKey()
            ?: return Result.failure(IllegalStateException("No Gemini API key configured"))
        return geminiClient.translateAndTransliterateLinesTextOnly(
            apiKey = apiKey,
            qualityMode = qualityMode,
            trackTitle = trackTitle,
            lines = lines,
            onStatus = onStatus,
        )
    }

    private fun estimateAudioDurationSec(file: File): Double {
        return runCatching {
            val retriever = android.media.MediaMetadataRetriever()
            retriever.setDataSource(file.absolutePath)
            val durMs = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            retriever.release()
            (durMs / 1000.0).coerceAtLeast(1.0)
        }.getOrDefault(60.0)
    }
}
