package com.subcolab.android.media

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.StatFs
import com.subcolab.android.util.AppLogger
import com.subcolab.android.util.MediaStoreSaver
import com.subcolab.android.util.SavedMediaResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlin.math.abs

data class ClipMediaInfo(
    val id: String = UUID.randomUUID().toString(),
    val uriString: String,
    val filePath: String? = null,
    val displayName: String,
    val isVideo: Boolean,
    val containerExt: String = if (isVideo) "mp4" else "m4a",
    val videoCodec: String? = null,
    val audioCodec: String? = null,
    val width: Int = 0,
    val height: Int = 0,
    val fps: Float = 0f,
    val audioSampleRate: Int = 0,
    val audioChannels: Int = 0,
    val durationMs: Long = 0L,
    val sizeBytes: Long = 0L,
    val hasVideoStream: Boolean = isVideo,
    val hasAudioStream: Boolean = true,
) {
    fun shortSpecLabel(): String {
        val parts = ArrayList<String>(4)
        if (durationMs > 0L) parts.add(FfmpegCutMergeEngine.formatMsToCompact(durationMs))
        if (isVideo && width > 0 && height > 0) parts.add("${width}x${height}")
        if (isVideo && !videoCodec.isNullOrBlank()) parts.add(videoCodec.uppercase(Locale.US))
        if (!audioCodec.isNullOrBlank()) parts.add(audioCodec.uppercase(Locale.US))
        if (!isVideo && audioSampleRate > 0) parts.add("${audioSampleRate / 1000}kHz")
        return parts.joinToString(" • ").ifBlank { containerExt.uppercase(Locale.US) }
    }
}

sealed interface MergeCompatibilityResult {
    data object NotEnoughClips : MergeCompatibilityResult
    data object Compatible : MergeCompatibilityResult
    data class Mismatch(val reasons: List<String>) : MergeCompatibilityResult
}

data class CutSegment(
    val id: String = UUID.randomUUID().toString(),
    val startRaw: String = "00:00:00",
    val endRaw: String = "",
    val customStem: String = "",
)

data class ValidatedCutSegment(
    val index: Int,
    val startMs: Long,
    val endMs: Long,
    val customStem: String,
)

enum class FfmpegResolutionPreset(val label: String) {
    P720("720p"),
    P480("480p"),
    MATCH_FIRST("Match First"),
}

data class AvailableFfmpegEncoders(
    val names: Set<String> = emptySet(),
) {
    /**
     * Picks the best available H.264/MPEG-4 video encoder.
     * Complex `-filter_complex` concat re-encodes pass [preferSoftware] = true because
     * `h264_mediacodec` frequently fails with exit code 187 on software filter-graph frames
     * on several Android devices (including Samsung).
     */
    fun bestVideoEncoder(preferSoftware: Boolean = false): Pair<String, List<String>> = when {
        preferSoftware && "libx264" in names -> "libx264" to listOf("-c:v", "libx264", "-preset", "ultrafast", "-crf", "23")
        preferSoftware && "libopenh264" in names -> "libopenh264" to listOf("-c:v", "libopenh264", "-b:v", "2500k")
        preferSoftware && "mpeg4" in names -> "mpeg4" to listOf("-c:v", "mpeg4", "-q:v", "4")
        "h264_mediacodec" in names -> "h264_mediacodec" to listOf("-c:v", "h264_mediacodec", "-b:v", "2500k")
        "libx264" in names -> "libx264" to listOf("-c:v", "libx264", "-preset", "ultrafast", "-crf", "23")
        "libopenh264" in names -> "libopenh264" to listOf("-c:v", "libopenh264", "-b:v", "2500k")
        else -> "mpeg4" to listOf("-c:v", "mpeg4", "-q:v", "4")
    }

    /** Fallback video encoder when the primary encoder fails at runtime. */
    fun fallbackVideoEncoderAfter(failedEncoder: String): Pair<String, List<String>>? {
        val candidates = listOf(
            "libx264" to listOf("-c:v", "libx264", "-preset", "ultrafast", "-crf", "23"),
            "libopenh264" to listOf("-c:v", "libopenh264", "-b:v", "2500k"),
            "mpeg4" to listOf("-c:v", "mpeg4", "-q:v", "4"),
        )
        return candidates.firstOrNull { (name, _) ->
            name != failedEncoder && (name in names || name == "mpeg4")
        }
    }

    fun bestAudioEncoder(preferredExt: String = "m4a"): Pair<String, List<String>> {
        val ext = preferredExt.lowercase(Locale.US)
        return when {
            ext == "mp3" && "libmp3lame" in names -> "libmp3lame" to listOf("-c:a", "libmp3lame", "-b:a", "192k")
            ext == "opus" && "libopus" in names -> "libopus" to listOf("-c:a", "libopus", "-b:a", "128k")
            "aac" in names -> "aac" to listOf("-c:a", "aac", "-b:a", "160k")
            "libmp3lame" in names -> "libmp3lame" to listOf("-c:a", "libmp3lame", "-b:a", "192k")
            "libopus" in names -> "libopus" to listOf("-c:a", "libopus", "-b:a", "128k")
            else -> "aac" to listOf("-c:a", "aac", "-b:a", "160k")
        }
    }
}

data class FfmpegEditOutcome(
    val savedMedia: SavedMediaResult,
    val outputFileName: String,
    val isVideo: Boolean,
    val durationMs: Long,
    val usedReencode: Boolean,
    val encoderSummary: String,
)

class FfmpegThermalStopException(message: String) : IllegalStateException(message)

data class FfmpegFailureInfo(
    val code: Int?,
    val reasonCode: String,
    val stderrSnippet: String,
)

/**
 * Lightweight FFmpeg Cut & Merge engine backed solely by the already-bundled
 * `youtubedl-android:ffmpeg` (`libffmpeg.so`) binary — zero ffmpeg-kit bloat.
 * Always defaults to lossless `-c copy` and only re-encodes when the user explicitly
 * enables exact cut or confirms `"Re-encode & Merge (slower)"` for mismatched clips.
 */
object FfmpegCutMergeEngine {

    private const val TAG = "FfmpegCutMergeEngine"
    const val TEMP_DIR_PREFIX = "ffmpeg_edit_"
    const val MIN_STORAGE_HEADROOM_BYTES = 32L * 1024L * 1024L
    const val MAX_SUBPROCESS_PROGRESS = 0.94f
    const val FINALIZING_FASTSTART_PROGRESS = 0.95f
    const val FINALIZING_MEDIASTORE_PROGRESS = 0.97f

    @Volatile
    private var cachedEncoders: AvailableFfmpegEncoders? = null

    // ---- Pure helpers (unit-tested directly) ----

    fun classifySubprocessExitCode(code: Int): String = when (code) {
        137 -> "SUBPROCESS_EXIT_137"
        143 -> "SUBPROCESS_EXIT_143"
        255 -> "SUBPROCESS_EXIT_255"
        else -> "EXIT_$code"
    }

    fun isTerminatingSignalExitCode(code: Int): Boolean = code == 137 || code == 143 || code == 255

    fun classifyFailureThrowable(err: Throwable): FfmpegFailureInfo {
        val msg = err.message.orEmpty()
        if (err is FfmpegThermalStopException || msg.contains("SEVERE thermal state", ignoreCase = true) || msg.contains("THERMAL_STOP")) {
            return FfmpegFailureInfo(code = null, reasonCode = "THERMAL_STOP", stderrSnippet = msg)
        }
        val codeMatch = Regex("""\(code\s+(\d+)\)""").find(msg)
        val parsedCode = codeMatch?.groupValues?.getOrNull(1)?.toIntOrNull()
        val reasonCode = when {
            parsedCode != null -> classifySubprocessExitCode(parsedCode)
            msg.contains("SUBPROCESS_EXIT_137") -> "SUBPROCESS_EXIT_137"
            msg.contains("SUBPROCESS_EXIT_143") -> "SUBPROCESS_EXIT_143"
            msg.contains("SUBPROCESS_EXIT_255") -> "SUBPROCESS_EXIT_255"
            msg.contains("Not enough free storage", ignoreCase = true) -> "LOW_STORAGE"
            else -> err::class.simpleName ?: "ERROR"
        }
        val stderr = msg.substringAfter(": ", missingDelimiterValue = msg).takeLast(320)
        return FfmpegFailureInfo(code = parsedCode, reasonCode = reasonCode, stderrSnippet = stderr)
    }

    /**
     * Computes conservative free-space requirement in bytes before starting an FFmpeg job.
     * Accounts for MP4 `-movflags +faststart` temporary moov-atom rewrite overhead (+1x output size).
     */
    fun computeRequiredStorageBytes(
        estimatedOutputBytes: Long,
        isVideoMp4: Boolean,
        stageCount: Int = 1,
    ): Long {
        val safeEst = estimatedOutputBytes.coerceAtLeast(1L)
        val baseMultiplier = if (stageCount >= 2) 3L else 2L
        val faststartExtra = if (isVideoMp4) 1L else 0L
        return safeEst * (baseMultiplier + faststartExtra)
    }

    /**
     * Maps raw FFmpeg encode/copy progress [rawFraction] into `[0f, MAX_SUBPROCESS_PROGRESS]`
     * so UI never shows 99% or 100% before `+faststart` muxing and `MediaStore` write finish.
     */
    fun capSubprocessProgressFraction(rawFraction: Float): Float {
        return rawFraction.coerceIn(0f, 1f) * MAX_SUBPROCESS_PROGRESS
    }

    fun parseTimestampToMs(raw: String): Long? {
        val clean = raw.trim()
        if (clean.isEmpty()) return null
        if (clean.startsWith("-")) return null
        val parts = clean.split(":")
        if (parts.size !in 1..3) return null

        fun parseSecondsPart(seg: String): Long? {
            if (seg.isBlank()) return null
            val dotIdx = seg.indexOf('.')
            return if (dotIdx >= 0) {
                val whole = seg.substring(0, dotIdx).toLongOrNull() ?: return null
                val fracRaw = seg.substring(dotIdx + 1)
                if (fracRaw.isEmpty() || !fracRaw.all { it.isDigit() }) return null
                val millis = fracRaw.padEnd(3, '0').take(3).toLongOrNull() ?: return null
                if (whole < 0L) return null
                whole * 1_000L + millis
            } else {
                val whole = seg.toLongOrNull() ?: return null
                if (whole < 0L) null else whole * 1_000L
            }
        }

        return when (parts.size) {
            1 -> parseSecondsPart(parts[0])
            2 -> {
                val m = parts[0].toLongOrNull() ?: return null
                val sMs = parseSecondsPart(parts[1]) ?: return null
                if (m < 0L || sMs >= 60_000L) return null
                m * 60_000L + sMs
            }
            else -> {
                val h = parts[0].toLongOrNull() ?: return null
                val m = parts[1].toLongOrNull() ?: return null
                val sMs = parseSecondsPart(parts[2]) ?: return null
                if (h < 0L || m < 0L || m >= 60L || sMs >= 60_000L) return null
                h * 3_600_000L + m * 60_000L + sMs
            }
        }
    }

    fun formatMsToHms(ms: Long): String {
        val totalSec = (ms.coerceAtLeast(0L)) / 1_000L
        val h = totalSec / 3_600L
        val m = (totalSec % 3_600L) / 60L
        val s = totalSec % 60L
        return String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
    }

    fun formatMsToCompact(ms: Long): String {
        val totalSec = (ms.coerceAtLeast(0L)) / 1_000L
        val h = totalSec / 3_600L
        val m = (totalSec % 3_600L) / 60L
        val s = totalSec % 60L
        return if (h > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        } else {
            String.format(Locale.US, "%d:%02d", m, s)
        }
    }

    fun formatMsForFfmpeg(ms: Long): String {
        val clamped = ms.coerceAtLeast(0L)
        val secs = clamped / 1_000.0
        return String.format(Locale.US, "%.3f", secs)
    }

    fun validateCutRange(
        startRaw: String,
        endRaw: String,
        durationMs: Long,
    ): Pair<Pair<Long, Long>?, String?> {
        val startMs = if (startRaw.isBlank()) 0L else parseTimestampToMs(startRaw)
            ?: return null to "Invalid Start time (use MM:SS or HH:MM:SS)"
        val endMs = if (endRaw.isBlank()) {
            if (durationMs > 0L) durationMs else return null to "Enter an End time (MM:SS or HH:MM:SS)"
        } else {
            parseTimestampToMs(endRaw) ?: return null to "Invalid End time (use MM:SS or HH:MM:SS)"
        }
        if (startMs < 0L) return null to "Start time cannot be negative"
        if (endMs <= startMs) return null to "End time must be after Start time"
        if (durationMs > 0L && startMs >= durationMs) return null to "Start time exceeds file duration"
        if (durationMs > 0L && endMs > durationMs + 500L) {
            return null to "End time exceeds file duration (${formatMsToHms(durationMs)})"
        }
        val clampedEnd = if (durationMs > 0L) minOf(endMs, durationMs) else endMs
        if (clampedEnd - startMs < 500L) return null to "Clip must be at least 0.5 seconds long"
        return (startMs to clampedEnd) to null
    }

    fun validateCutSegments(
        segments: List<CutSegment>,
        durationMs: Long,
    ): Pair<List<ValidatedCutSegment>?, String?> {
        if (segments.isEmpty()) return null to "Add at least one cut segment"
        val validated = ArrayList<ValidatedCutSegment>(segments.size)
        for ((idx, seg) in segments.withIndex()) {
            val (range, err) = validateCutRange(seg.startRaw, seg.endRaw, durationMs)
            if (range == null) {
                return null to "Segment #${idx + 1}: ${err ?: "Invalid range"}"
            }
            validated.add(
                ValidatedCutSegment(
                    index = idx,
                    startMs = range.first,
                    endMs = range.second,
                    customStem = seg.customStem,
                ),
            )
        }
        return validated to null
    }

    /**
     * Strips forbidden filesystem characters (`/ \ : * ? " < > |` and control chars)
     * and normalizes whitespace/dots so custom output names are safe on Android MediaStore.
     * Falls back to [fallback] if the input is blank or consists solely of separators/forbidden chars.
     */
    fun sanitizeCustomFileStem(raw: String, fallback: String): String {
        val forbidden = Regex("""[/\\:*?"<>|\u0000-\u001F]""")
        val whitespace = Regex("""\s+""")
        fun normalize(value: String): String = value
            .replace(forbidden, "_")
            .replace(whitespace, " ")
            .trim()
            .trim { it == '.' || it.isWhitespace() }
            .take(80)
        fun isMeaningful(value: String): Boolean =
            value.isNotBlank() && value.any { it.isLetterOrDigit() }

        val cleaned = normalize(raw)
        if (isMeaningful(cleaned)) return cleaned
        val cleanedFallback = normalize(fallback)
        return if (isMeaningful(cleanedFallback)) cleanedFallback else "SUBCOLAB_Media"
    }

    /**
     * Returns `<stem>.<ext>`, appending `_1`, `_2`, ... if the name collides
     * case-insensitively with any entry in [existingNames].
     */
    fun resolveUniqueFileName(
        desiredStem: String,
        ext: String,
        existingNames: Set<String>,
    ): String {
        val safeStem = sanitizeCustomFileStem(desiredStem, "SUBCOLAB_Media")
        val cleanExt = ext.trim().trimStart('.').lowercase(Locale.US).ifBlank { "mp4" }
        val lowerExisting = existingNames.mapTo(HashSet(existingNames.size)) { it.lowercase(Locale.US) }
        val base = "$safeStem.$cleanExt"
        if (base.lowercase(Locale.US) !in lowerExisting) return base
        var n = 1
        while (n < 10_000) {
            val candidate = "${safeStem}_$n.$cleanExt"
            if (candidate.lowercase(Locale.US) !in lowerExisting) return candidate
            n++
        }
        return "${safeStem}_${UUID.randomUUID().toString().take(6)}.$cleanExt"
    }

    fun inspectCompatibility(clips: List<ClipMediaInfo>, isVideo: Boolean): MergeCompatibilityResult {
        if (clips.size < 2) return MergeCompatibilityResult.NotEnoughClips
        val ref = clips.first()
        val reasons = LinkedHashSet<String>()

        for (i in 1 until clips.size) {
            val cur = clips[i]
            val idxLabel = "#${i + 1}"

            if (isVideo) {
                val rVc = ref.videoCodec?.lowercase(Locale.US).orEmpty()
                val cVc = cur.videoCodec?.lowercase(Locale.US).orEmpty()
                if (rVc.isNotBlank() && cVc.isNotBlank() && rVc != cVc) {
                    reasons.add("Video codec differs (${rVc.uppercase(Locale.US)} vs ${cVc.uppercase(Locale.US)} in clip $idxLabel)")
                }
                if (ref.width > 0 && ref.height > 0 && cur.width > 0 && cur.height > 0 &&
                    (ref.width != cur.width || ref.height != cur.height)
                ) {
                    reasons.add("Resolution differs (${ref.width}x${ref.height} vs ${cur.width}x${cur.height} in clip $idxLabel)")
                }
                if (ref.fps > 0f && cur.fps > 0f && abs(ref.fps - cur.fps) > 0.6f) {
                    reasons.add(
                        String.format(
                            Locale.US,
                            "Frame rate differs (%.1f fps vs %.1f fps in clip %s)",
                            ref.fps,
                            cur.fps,
                            idxLabel,
                        ),
                    )
                }
            }

            val rAc = ref.audioCodec?.lowercase(Locale.US).orEmpty()
            val cAc = cur.audioCodec?.lowercase(Locale.US).orEmpty()
            if (rAc.isNotBlank() && cAc.isNotBlank() && rAc != cAc) {
                reasons.add("Audio codec differs (${rAc.uppercase(Locale.US)} vs ${cAc.uppercase(Locale.US)} in clip $idxLabel)")
            }
            if (ref.audioSampleRate > 0 && cur.audioSampleRate > 0 && ref.audioSampleRate != cur.audioSampleRate) {
                reasons.add("Audio sample rate differs (${ref.audioSampleRate} Hz vs ${cur.audioSampleRate} Hz in clip $idxLabel)")
            }
            if (ref.audioChannels > 0 && cur.audioChannels > 0 && ref.audioChannels != cur.audioChannels) {
                reasons.add("Audio channels differ (${ref.audioChannels}ch vs ${cur.audioChannels}ch in clip $idxLabel)")
            }

            val rExt = ref.containerExt.lowercase(Locale.US)
            val cExt = cur.containerExt.lowercase(Locale.US)
            if (!isVideo && rExt.isNotBlank() && cExt.isNotBlank() && rExt != cExt) {
                reasons.add("Container differs ($rExt vs $cExt in clip $idxLabel)")
            }
        }

        return if (reasons.isEmpty()) MergeCompatibilityResult.Compatible
        else MergeCompatibilityResult.Mismatch(reasons.toList())
    }

    fun parseEncodersOutput(rawOutput: String): AvailableFfmpegEncoders {
        val names = HashSet<String>()
        val lineRegex = Regex("""^\s*[VAS\.][F\.][S\.][X\.][B\.][D\.]\s+([A-Za-z0-9_]+)\s+""")
        for (line in rawOutput.lineSequence()) {
            val m = lineRegex.find(line) ?: continue
            val name = m.groupValues[1].trim()
            if (name.isNotEmpty() && name != "=") {
                names.add(name)
            }
        }
        return AvailableFfmpegEncoders(names)
    }

    fun buildConcatListContent(paths: List<String>): String {
        return paths.joinToString("\n") { rawPath ->
            val escaped = rawPath.replace("'", "'\\''")
            "file '$escaped'"
        }
    }

    /**
     * Computes safe re-encode `-threads` count to prevent CPU thermal spikes on phones.
     * Always clamped to `2..3`.
     */
    fun computeSafeEncodeThreads(availableProcessors: Int): Int {
        return (availableProcessors / 2).coerceIn(2, 3)
    }

    /**
     * Resolves target even `(width, height)` for mismatched video re-encode & merge.
     * Respects portrait vs landscape orientation from the first valid clip.
     */
    fun resolveReencodeDimensions(
        preset: FfmpegResolutionPreset,
        clips: List<ClipMediaInfo>,
    ): Pair<Int, Int> {
        val firstWithSize = clips.firstOrNull { it.width > 0 && it.height > 0 }
        val srcW = firstWithSize?.width ?: 1280
        val srcH = firstWithSize?.height ?: 720
        val isPortrait = srcH > srcW

        val rawPair = when (preset) {
            FfmpegResolutionPreset.P720 -> if (isPortrait) 720 to 1280 else 1280 to 720
            FfmpegResolutionPreset.P480 -> if (isPortrait) 480 to 854 else 854 to 480
            FfmpegResolutionPreset.MATCH_FIRST -> srcW to srcH
        }
        val evenW = (rawPair.first / 2) * 2
        val evenH = (rawPair.second / 2) * 2
        return evenW.coerceAtLeast(160) to evenH.coerceAtLeast(160)
    }

    fun buildCutArgs(
        inputPath: String,
        outputPath: String,
        startMs: Long,
        endMs: Long,
        exactReencode: Boolean,
        isVideo: Boolean,
        encoders: AvailableFfmpegEncoders,
        encodeThreads: Int = computeSafeEncodeThreads(Runtime.getRuntime().availableProcessors()),
    ): List<String> {
        val startArg = formatMsForFfmpeg(startMs)
        val durationArg = formatMsForFfmpeg((endMs - startMs).coerceAtLeast(100L))
        val outExt = outputPath.substringAfterLast('.', if (isVideo) "mp4" else "m4a").lowercase(Locale.US)
        val safeThreads = encodeThreads.coerceIn(1, 3)

        return if (!exactReencode) {
            buildList {
                addAll(listOf("-nostdin", "-y", "-hide_banner", "-loglevel", "warning"))
                addAll(listOf("-ss", startArg, "-i", inputPath, "-t", durationArg))
                addAll(listOf("-c", "copy", "-avoid_negative_ts", "make_zero"))
                if (isVideo && outExt == "mp4") {
                    addAll(listOf("-movflags", "+faststart"))
                }
                addAll(listOf("-progress", "pipe:1", "-nostats", outputPath))
            }
        } else {
            buildList {
                addAll(listOf("-nostdin", "-y", "-hide_banner", "-loglevel", "warning"))
                // Seeking after -i ensures frame-accurate cut
                addAll(listOf("-i", inputPath, "-ss", startArg, "-t", durationArg))
                if (isVideo) {
                    val (_, vArgs) = encoders.bestVideoEncoder()
                    val (_, aArgs) = encoders.bestAudioEncoder("m4a")
                    addAll(listOf("-threads", safeThreads.toString()))
                    addAll(vArgs)
                    addAll(listOf("-pix_fmt", "yuv420p"))
                    addAll(aArgs)
                    if (outExt == "mp4") addAll(listOf("-movflags", "+faststart"))
                } else {
                    val (_, aArgs) = encoders.bestAudioEncoder(outExt)
                    addAll(listOf("-vn", "-threads", safeThreads.toString()))
                    addAll(aArgs)
                }
                addAll(listOf("-progress", "pipe:1", "-nostats", outputPath))
            }
        }
    }

    fun buildConcatCopyArgs(
        concatListPath: String,
        outputPath: String,
        isVideo: Boolean,
    ): List<String> {
        val outExt = outputPath.substringAfterLast('.', if (isVideo) "mp4" else "m4a").lowercase(Locale.US)
        return buildList {
            addAll(listOf("-nostdin", "-y", "-hide_banner", "-loglevel", "warning"))
            addAll(listOf("-f", "concat", "-safe", "0", "-i", concatListPath))
            addAll(listOf("-c", "copy"))
            if (isVideo && outExt == "mp4") {
                addAll(listOf("-movflags", "+faststart"))
            }
            addAll(listOf("-progress", "pipe:1", "-nostats", outputPath))
        }
    }

    fun buildConcatReencodeArgs(
        inputPaths: List<String>,
        outputPath: String,
        isVideo: Boolean,
        targetWidth: Int,
        targetHeight: Int,
        encoders: AvailableFfmpegEncoders,
        targetFps: Float = 30f,
        clipInfos: List<ClipMediaInfo>? = null,
        videoEncoderOverride: Pair<String, List<String>>? = null,
        encodeThreads: Int = computeSafeEncodeThreads(Runtime.getRuntime().availableProcessors()),
    ): List<String> {
        val count = inputPaths.size
        val outExt = outputPath.substringAfterLast('.', if (isVideo) "mp4" else "m4a").lowercase(Locale.US)
        val safeW = if (targetWidth > 0) (targetWidth / 2) * 2 else 1280
        val safeH = if (targetHeight > 0) (targetHeight / 2) * 2 else 720
        val safeFps = if (targetFps in 10f..120f) targetFps.toInt().coerceIn(15, 60) else 30
        val safeThreads = encodeThreads.coerceIn(1, 3)

        return buildList {
            addAll(listOf("-nostdin", "-y", "-hide_banner", "-loglevel", "warning"))
            for (p in inputPaths) {
                addAll(listOf("-i", p))
            }
            if (isVideo) {
                val filterParts = StringBuilder()
                val concatInputs = StringBuilder()
                for (i in 0 until count) {
                    val info = clipInfos?.getOrNull(i)
                    val hasAudio = info?.hasAudioStream != false
                    filterParts.append(
                        "[$i:v]scale=$safeW:$safeH:force_original_aspect_ratio=decrease," +
                            "pad=$safeW:$safeH:(ow-iw)/2:(oh-ih)/2,setsar=1,fps=$safeFps,format=yuv420p,setpts=PTS-STARTPTS[v$i];",
                    )
                    if (hasAudio) {
                        filterParts.append(
                            "[$i:a]aformat=sample_fmts=fltp:sample_rates=48000:channel_layouts=stereo," +
                                "aresample=async=1:first_pts=0,asetpts=PTS-STARTPTS[a$i];",
                        )
                    } else {
                        val silenceDur = formatMsForFfmpeg((info?.durationMs ?: 1_000L).coerceAtLeast(100L))
                        filterParts.append(
                            "anullsrc=channel_layout=stereo:sample_rate=48000," +
                                "atrim=0:$silenceDur,asetpts=PTS-STARTPTS[a$i];",
                        )
                    }
                    concatInputs.append("[v$i][a$i]")
                }
                filterParts.append("${concatInputs}concat=n=$count:v=1:a=1[vout][aout]")
                addAll(listOf("-filter_complex", filterParts.toString()))
                addAll(listOf("-map", "[vout]", "-map", "[aout]"))
                val (_, vArgs) = videoEncoderOverride ?: encoders.bestVideoEncoder(preferSoftware = true)
                val (_, aArgs) = encoders.bestAudioEncoder("m4a")
                addAll(listOf("-threads", safeThreads.toString()))
                addAll(vArgs)
                addAll(listOf("-pix_fmt", "yuv420p"))
                addAll(aArgs)
                addAll(listOf("-max_muxing_queue_size", "1024"))
                if (outExt == "mp4") addAll(listOf("-movflags", "+faststart"))
            } else {
                val filterParts = StringBuilder()
                val concatInputs = StringBuilder()
                for (i in 0 until count) {
                    filterParts.append(
                        "[$i:a]aformat=sample_fmts=fltp:sample_rates=48000:channel_layouts=stereo," +
                            "aresample=async=1:first_pts=0,asetpts=PTS-STARTPTS[a$i];",
                    )
                    concatInputs.append("[a$i]")
                }
                filterParts.append("${concatInputs}concat=n=$count:v=0:a=1[aout]")
                addAll(listOf("-filter_complex", filterParts.toString()))
                addAll(listOf("-map", "[aout]"))
                addAll(listOf("-threads", safeThreads.toString()))
                val (_, aArgs) = encoders.bestAudioEncoder(outExt)
                addAll(aArgs)
                addAll(listOf("-max_muxing_queue_size", "1024"))
            }
            addAll(listOf("-progress", "pipe:1", "-nostats", outputPath))
        }
    }

    fun buildSafeOutputFileName(baseTitle: String, suffixTag: String, ext: String): String {
        val stem = MediaStoreSaver.sanitizeFileStem(baseTitle).take(64).ifBlank { "SUBCOLAB_Media" }
        val cleanExt = ext.trim().trimStart('.').lowercase(Locale.US).ifBlank { "mp4" }
        return "${stem}_${suffixTag}.$cleanExt"
    }

    // ---- Android runtime helpers ----

    fun hasEnoughStorage(
        context: Context,
        estimatedOutputBytes: Long,
        minHeadroomBytes: Long = MIN_STORAGE_HEADROOM_BYTES,
    ): Boolean {
        return runCatching {
            val stat = StatFs(context.cacheDir.absolutePath)
            val available = stat.availableBytes
            available >= (estimatedOutputBytes.coerceAtLeast(0L) + minHeadroomBytes)
        }.getOrDefault(true)
    }

    suspend fun detectAvailableEncoders(context: Context): AvailableFfmpegEncoders = withContext(Dispatchers.IO) {
        cachedEncoders?.let { return@withContext it }
        val detected = runCatching {
            val proc = StreamExtractor.startFfmpegProcess(context, listOf("-hide_banner", "-encoders"))
            try {
                val output = proc.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                proc.waitFor()
                parseEncodersOutput(output)
            } finally {
                if (proc.isAlive) runCatching { proc.destroyForcibly() }
            }
        }.onFailure { err ->
            AppLogger.w(TAG, "Encoder probe failed: ${err.message}")
        }.getOrDefault(AvailableFfmpegEncoders())
        if (detected.names.isNotEmpty()) {
            cachedEncoders = detected
            val vEnc = detected.bestVideoEncoder().first
            val vSoft = detected.bestVideoEncoder(preferSoftware = true).first
            val aEnc = detected.bestAudioEncoder().first
            AppLogger.i(TAG, "Bundled ffmpeg encoders detected (${detected.names.size}); video=$vEnc mergeVideo=$vSoft audio=$aEnc")
        }
        detected
    }

    suspend fun inspectClip(
        context: Context,
        uriString: String,
        filePath: String?,
        displayName: String,
        isVideo: Boolean,
    ): ClipMediaInfo = withContext(Dispatchers.IO) {
        var durationMs = 0L
        var width = 0
        var height = 0
        var fps = 0f
        var videoCodec: String? = null
        var audioCodec: String? = null
        var sampleRate = 0
        var channels = 0
        var sizeBytes = 0L
        var sawExtractorTracks = false
        var sawVideoTrack = false
        var sawAudioTrack = false

        val uri = runCatching { Uri.parse(uriString) }.getOrNull()
        val localFile = filePath?.let { File(it) }?.takeIf { it.exists() && it.isFile }
        if (localFile != null) {
            sizeBytes = localFile.length()
        } else if (uri != null && uri.scheme == "content") {
            runCatching {
                context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                    if (afd.length > 0L) sizeBytes = afd.length
                }
            }
        }

        val ext = (localFile?.extension ?: displayName.substringAfterLast('.', ""))
            .lowercase(Locale.US)
            .takeIf { it.length in 2..5 }
            ?: if (isVideo) "mp4" else "m4a"

        val mmr = MediaMetadataRetriever()
        try {
            when {
                localFile != null -> mmr.setDataSource(localFile.absolutePath)
                uri != null && uri.scheme == "content" -> mmr.setDataSource(context, uri)
                uri?.path != null -> mmr.setDataSource(uri.path)
            }
            durationMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            width = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            height = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
        } catch (t: Throwable) {
            AppLogger.w(TAG, "MMR clip inspect skipped for $displayName: ${t.message}")
        } finally {
            runCatching { mmr.release() }
        }

        val extractor = MediaExtractor()
        try {
            when {
                localFile != null -> extractor.setDataSource(localFile.absolutePath)
                uri != null && uri.scheme == "content" -> extractor.setDataSource(context, uri, null)
                uri?.path != null -> extractor.setDataSource(uri.path!!)
            }
            sawExtractorTracks = extractor.trackCount > 0
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/")) {
                    sawVideoTrack = true
                    if (videoCodec == null) {
                        videoCodec = mime.substringAfter('/')
                        if (width == 0 && fmt.containsKey(MediaFormat.KEY_WIDTH)) {
                            width = fmt.getInteger(MediaFormat.KEY_WIDTH)
                        }
                        if (height == 0 && fmt.containsKey(MediaFormat.KEY_HEIGHT)) {
                            height = fmt.getInteger(MediaFormat.KEY_HEIGHT)
                        }
                        if (fmt.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                            fps = runCatching { fmt.getInteger(MediaFormat.KEY_FRAME_RATE).toFloat() }
                                .getOrElse { runCatching { fmt.getFloat(MediaFormat.KEY_FRAME_RATE) }.getOrDefault(0f) }
                        }
                        if (durationMs == 0L && fmt.containsKey(MediaFormat.KEY_DURATION)) {
                            durationMs = fmt.getLong(MediaFormat.KEY_DURATION) / 1_000L
                        }
                    }
                } else if (mime.startsWith("audio/")) {
                    sawAudioTrack = true
                    if (audioCodec == null) {
                        audioCodec = mime.substringAfter('/')
                        if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            sampleRate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }
                        if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        }
                        if (durationMs == 0L && fmt.containsKey(MediaFormat.KEY_DURATION)) {
                            durationMs = fmt.getLong(MediaFormat.KEY_DURATION) / 1_000L
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            AppLogger.w(TAG, "MediaExtractor inspect skipped for $displayName: ${t.message}")
        } finally {
            runCatching { extractor.release() }
        }

        ClipMediaInfo(
            uriString = uriString,
            filePath = localFile?.absolutePath,
            displayName = displayName,
            isVideo = isVideo,
            containerExt = ext,
            videoCodec = videoCodec,
            audioCodec = audioCodec,
            width = width,
            height = height,
            fps = fps,
            audioSampleRate = sampleRate,
            audioChannels = channels,
            durationMs = durationMs,
            sizeBytes = sizeBytes,
            hasVideoStream = if (sawExtractorTracks) sawVideoTrack else isVideo,
            hasAudioStream = if (sawExtractorTracks) sawAudioTrack else true,
        )
    }

    private fun stageClipToLocalFile(context: Context, clip: ClipMediaInfo, workDir: File, idx: Int): File {
        val existing = clip.filePath?.let { File(it) }?.takeIf { it.exists() && it.isFile && it.canRead() }
        if (existing != null) return existing

        val uri = Uri.parse(clip.uriString)
        if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
            val f = File(uri.path!!)
            if (f.exists() && f.isFile && f.canRead()) return f
        }

        val safeExt = clip.containerExt.ifBlank { if (clip.isVideo) "mp4" else "m4a" }
        val staged = File(workDir, "in_${idx}.$safeExt")
        context.contentResolver.openInputStream(uri)?.use { input ->
            staged.outputStream().use { out -> input.copyTo(out, bufferSize = 64 * 1024) }
        } ?: throw IllegalStateException("Could not read clip: ${clip.displayName}")
        if (!staged.exists() || staged.length() == 0L) {
            throw IllegalStateException("Staged clip is empty: ${clip.displayName}")
        }
        return staged
    }

    private fun checkThermalProtection(
        checkThermal: Boolean,
        thermalStatusProvider: (() -> Int)?,
        onThermalWarning: ((String) -> Unit)?,
    ) {
        if (!checkThermal || thermalStatusProvider == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val status = runCatching { thermalStatusProvider() }.getOrDefault(PowerManager.THERMAL_STATUS_NONE)
        when {
            status >= PowerManager.THERMAL_STATUS_SEVERE -> {
                AppLogger.w(TAG, "THERMAL_STOP(status=$status): halting FFmpeg re-encode safely")
                throw FfmpegThermalStopException("Stopped safely (THERMAL_STOP) — device temperature reached SEVERE thermal state. Let your phone cool down and retry.")
            }
            status >= PowerManager.THERMAL_STATUS_MODERATE -> {
                onThermalWarning?.invoke("Device is warm — re-encode threads capped for thermal safety.")
            }
        }
    }

    private suspend fun runFfmpegWithProgress(
        context: Context,
        args: List<String>,
        expectedDurationMs: Long,
        checkThermal: Boolean = false,
        onProcessStarted: ((Process) -> Unit)? = null,
        thermalStatusProvider: (() -> Int)? = null,
        onThermalWarning: ((String) -> Unit)? = null,
        onFinalizing: (() -> Unit)? = null,
        onProgress: (Float) -> Unit,
    ): Pair<Int, String> = withContext(Dispatchers.IO) {
        currentCoroutineContext().ensureActive()
        checkThermalProtection(checkThermal, thermalStatusProvider, onThermalWarning)
        val proc = StreamExtractor.startFfmpegProcessSeparateStreams(context, args)
        onProcessStarted?.invoke(proc)
        val job = currentCoroutineContext()[Job]
        val cancelHandle = job?.invokeOnCompletion { cause ->
            if (cause != null) {
                runCatching { proc.destroyForcibly() }
            }
        }
        val stderrLines = ArrayDeque<String>()
        val stderrThread = Thread({
            runCatching {
                proc.errorStream.bufferedReader(Charsets.UTF_8).useLines { lines ->
                    for (line in lines) {
                        val trimmed = line.trim()
                        if (trimmed.isEmpty()) continue
                        synchronized(stderrLines) {
                            if (stderrLines.size >= 40) stderrLines.removeFirst()
                            stderrLines.addLast(trimmed)
                        }
                    }
                }
            }
        }, "ffmpeg-stderr-drain").apply {
            isDaemon = true
            start()
        }
        var sawPositiveProgress = false
        var notifiedFinalizing = false
        var lastThermalCheckMs = System.currentTimeMillis()
        try {
            proc.inputStream.bufferedReader(Charsets.UTF_8).useLines { lines ->
                for (line in lines) {
                    if (checkThermal && thermalStatusProvider != null) {
                        val now = System.currentTimeMillis()
                        if (now - lastThermalCheckMs >= 10_000L) {
                            lastThermalCheckMs = now
                            checkThermalProtection(true, thermalStatusProvider, onThermalWarning)
                        }
                    }
                    if (line.startsWith("out_time_us=") || line.startsWith("out_time_ms=")) {
                        val rawUs = line.substringAfter('=').trim().toLongOrNull()
                        if (rawUs != null && rawUs >= 0L && expectedDurationMs > 0L) {
                            val outMs = rawUs / 1_000L
                            if (outMs > 0L) sawPositiveProgress = true
                            val rawFrac = (outMs.toFloat() / expectedDurationMs.toFloat()).coerceIn(0f, 1f)
                            onProgress(capSubprocessProgressFraction(rawFrac))
                        }
                    } else if (line == "progress=end" && sawPositiveProgress) {
                        // Advance to finalizing range (95%) — never 100% until file closes & MediaStore commits.
                        if (!notifiedFinalizing) {
                            notifiedFinalizing = true
                            onFinalizing?.invoke()
                        }
                        onProgress(FINALIZING_FASTSTART_PROGRESS)
                    }
                }
            }
            val code = proc.waitFor()
            runCatching { stderrThread.join(750L) }
            val errorLog = synchronized(stderrLines) { stderrLines.joinToString("\n") }
            // Always log non-zero exit codes BEFORE ensureActive() so signals (137/143/255) are never swallowed.
            if (code != 0) {
                val label = classifySubprocessExitCode(code)
                AppLogger.w(TAG, "FFmpeg exited with $label (code $code): ${errorLog.takeLast(600)}")
            }
            currentCoroutineContext().ensureActive()
            code to errorLog
        } catch (ie: InterruptedException) {
            Thread.currentThread().interrupt()
            val errorLog = synchronized(stderrLines) { stderrLines.joinToString("\n") }
            AppLogger.w(TAG, "FFmpeg wait interrupted (SUBPROCESS_EXIT_255): ${errorLog.takeLast(300)}")
            throw IllegalStateException("FFmpeg subprocess interrupted (SUBPROCESS_EXIT_255): ${errorLog.takeLast(200)}", ie)
        } finally {
            cancelHandle?.dispose()
            if (proc.isAlive) {
                runCatching { proc.destroyForcibly() }
            }
            runCatching { stderrThread.join(250L) }
        }
    }

    suspend fun executeCut(
        context: Context,
        clip: ClipMediaInfo,
        startMs: Long,
        endMs: Long,
        exactReencode: Boolean,
        customFileStem: String? = null,
        onStatus: (String) -> Unit,
        onProgress: (Float) -> Unit,
        onProcessStarted: ((Process) -> Unit)? = null,
        thermalStatusProvider: (() -> Int)? = null,
        onThermalWarning: ((String) -> Unit)? = null,
    ): Result<FfmpegEditOutcome> = withContext(Dispatchers.IO) {
        val workDir = File(context.cacheDir, "${TEMP_DIR_PREFIX}cut_${UUID.randomUUID().toString().take(8)}")
        try {
            val targetDurationMs = (endMs - startMs).coerceAtLeast(500L)
            val estBytes = if (clip.sizeBytes > 0L && clip.durationMs > 0L) {
                (clip.sizeBytes * targetDurationMs / clip.durationMs).coerceAtLeast(2L * 1024L * 1024L)
            } else {
                32L * 1024L * 1024L
            }
            val outExt = if (clip.isVideo) "mp4" else clip.containerExt.ifBlank { "m4a" }
            val requiredBytes = computeRequiredStorageBytes(estBytes, isVideoMp4 = clip.isVideo && outExt == "mp4", stageCount = 1)
            if (!hasEnoughStorage(context, requiredBytes)) {
                AppLogger.w(TAG, "LOW_STORAGE(op=cut, requiredMB=${requiredBytes / (1024 * 1024)})")
                return@withContext Result.failure(IllegalStateException("Not enough free storage to save this cut clip (needs ~${(requiredBytes + MIN_STORAGE_HEADROOM_BYTES) / (1024 * 1024)} MB free)."))
            }

            workDir.mkdirs()
            onStatus("Preparing source file...")
            val inputFile = stageClipToLocalFile(context, clip, workDir, 0)
            val defaultStem = "${clip.displayName.substringBeforeLast('.')}_cut"
            val outName = if (!customFileStem.isNullOrBlank()) {
                resolveUniqueFileName(customFileStem, outExt, emptySet())
            } else {
                buildSafeOutputFileName(clip.displayName.substringBeforeLast('.'), "cut", outExt)
            }.ifBlank { buildSafeOutputFileName(defaultStem, "cut", outExt) }
            val outFile = File(workDir, outName)

            val encoders = if (exactReencode) detectAvailableEncoders(context) else AvailableFfmpegEncoders()
            val args = buildCutArgs(
                inputPath = inputFile.absolutePath,
                outputPath = outFile.absolutePath,
                startMs = startMs,
                endMs = endMs,
                exactReencode = exactReencode,
                isVideo = clip.isVideo,
                encoders = encoders,
            )

            onStatus(if (exactReencode) "Cutting accurately (re-encoding)..." else "Cutting losslessly (-c copy)...")
            val (code, logTail) = runFfmpegWithProgress(
                context = context,
                args = args,
                expectedDurationMs = targetDurationMs,
                checkThermal = exactReencode,
                onProcessStarted = onProcessStarted,
                thermalStatusProvider = thermalStatusProvider,
                onThermalWarning = onThermalWarning,
                onFinalizing = { onStatus("Finalizing file...") },
                onProgress = onProgress,
            )
            if (code != 0 || !outFile.exists() || outFile.length() == 0L) {
                val exitLabel = if (isTerminatingSignalExitCode(code)) " [${classifySubprocessExitCode(code)}]" else ""
                val reason = logTail.lineSequence().lastOrNull { it.isNotBlank() }?.take(220) ?: logTail.takeLast(220)
                throw IllegalStateException("FFmpeg cut failed (code $code)$exitLabel: $reason")
            }

            onStatus("Finalizing file...")
            onProgress(FINALIZING_MEDIASTORE_PROGRESS)
            val saved = saveEditedOutput(context, outFile, outName, outExt, clip.isVideo)
                ?: throw IllegalStateException("Failed to save output to media storage.")
            onProgress(0.99f)
            val encLabel = if (!exactReencode) "stream-copy" else if (clip.isVideo) encoders.bestVideoEncoder().first else encoders.bestAudioEncoder(outExt).first
            Result.success(
                FfmpegEditOutcome(
                    savedMedia = saved,
                    outputFileName = outName,
                    isVideo = clip.isVideo,
                    durationMs = targetDurationMs,
                    usedReencode = exactReencode,
                    encoderSummary = encLabel,
                ),
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            AppLogger.w(TAG, "Cut failed: ${t.message}")
            Result.failure(t)
        } finally {
            runCatching { workDir.deleteRecursively() }
        }
    }

    suspend fun executeCutMultipleParts(
        context: Context,
        clip: ClipMediaInfo,
        segments: List<ValidatedCutSegment>,
        exactReencode: Boolean,
        onStatus: (String) -> Unit,
        onProgress: (Float) -> Unit,
        onProcessStarted: ((Process) -> Unit)? = null,
        thermalStatusProvider: (() -> Int)? = null,
        onThermalWarning: ((String) -> Unit)? = null,
    ): Result<List<FfmpegEditOutcome>> = withContext(Dispatchers.IO) {
        if (segments.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Add at least 1 segment to export."))
        }
        val workDir = File(context.cacheDir, "${TEMP_DIR_PREFIX}parts_${UUID.randomUUID().toString().take(8)}")
        try {
            val totalDurationMs = segments.sumOf { (it.endMs - it.startMs).coerceAtLeast(500L) }
            val estBytes = if (clip.sizeBytes > 0L && clip.durationMs > 0L) {
                (clip.sizeBytes * totalDurationMs / clip.durationMs).coerceAtLeast(4L * 1024L * 1024L)
            } else {
                48L * 1024L * 1024L
            }
            val outExt = if (clip.isVideo) "mp4" else clip.containerExt.ifBlank { "m4a" }
            val requiredBytes = computeRequiredStorageBytes(estBytes, isVideoMp4 = clip.isVideo && outExt == "mp4", stageCount = 1)
            if (!hasEnoughStorage(context, requiredBytes)) {
                AppLogger.w(TAG, "LOW_STORAGE(op=multi_parts, requiredMB=${requiredBytes / (1024 * 1024)})")
                return@withContext Result.failure(IllegalStateException("Not enough free storage to create all parts (needs ~${(requiredBytes + MIN_STORAGE_HEADROOM_BYTES) / (1024 * 1024)} MB free)."))
            }

            workDir.mkdirs()
            onStatus("Preparing source file...")
            val inputFile = stageClipToLocalFile(context, clip, workDir, 0)
            val baseStem = clip.displayName.substringBeforeLast('.')
            val encoders = if (exactReencode) detectAvailableEncoders(context) else AvailableFfmpegEncoders()
            val usedNames = HashSet<String>()
            val outcomes = ArrayList<FfmpegEditOutcome>(segments.size)

            for ((idx, seg) in segments.withIndex()) {
                currentCoroutineContext().ensureActive()
                val segDurMs = (seg.endMs - seg.startMs).coerceAtLeast(500L)
                val defaultStem = if (segments.size == 1) "${baseStem}_cut" else "${baseStem}_part${idx + 1}"
                val desiredStem = seg.customStem.ifBlank { defaultStem }
                val outName = resolveUniqueFileName(desiredStem, outExt, usedNames)
                usedNames.add(outName)
                val outFile = File(workDir, outName)

                val args = buildCutArgs(
                    inputPath = inputFile.absolutePath,
                    outputPath = outFile.absolutePath,
                    startMs = seg.startMs,
                    endMs = seg.endMs,
                    exactReencode = exactReencode,
                    isVideo = clip.isVideo,
                    encoders = encoders,
                )
                onStatus("Creating part ${idx + 1}/${segments.size}: $outName")
                val baseProg = idx.toFloat() / segments.size.toFloat()
                val spanProg = 1f / segments.size.toFloat()
                val (code, logTail) = runFfmpegWithProgress(
                    context = context,
                    args = args,
                    expectedDurationMs = segDurMs,
                    checkThermal = exactReencode,
                    onProcessStarted = onProcessStarted,
                    thermalStatusProvider = thermalStatusProvider,
                    onThermalWarning = onThermalWarning,
                    onFinalizing = { onStatus("Finalizing file...") },
                ) { frac ->
                    onProgress(capSubprocessProgressFraction(baseProg + frac * spanProg))
                }
                if (code != 0 || !outFile.exists() || outFile.length() == 0L) {
                    val exitLabel = if (isTerminatingSignalExitCode(code)) " [${classifySubprocessExitCode(code)}]" else ""
                    val reason = logTail.lineSequence().lastOrNull { it.isNotBlank() }?.take(220) ?: logTail.takeLast(220)
                    throw IllegalStateException("Part #${idx + 1} failed (code $code)$exitLabel: $reason")
                }

                onStatus("Finalizing file...")
                val saved = saveEditedOutput(context, outFile, outName, outExt, clip.isVideo)
                    ?: throw IllegalStateException("Failed to save part #${idx + 1} to media storage.")
                runCatching { outFile.delete() }
                val encLabel = if (!exactReencode) "stream-copy" else if (clip.isVideo) encoders.bestVideoEncoder().first else encoders.bestAudioEncoder(outExt).first
                outcomes.add(
                    FfmpegEditOutcome(
                        savedMedia = saved,
                        outputFileName = outName,
                        isVideo = clip.isVideo,
                        durationMs = segDurMs,
                        usedReencode = exactReencode,
                        encoderSummary = encLabel,
                    ),
                )
            }
            onProgress(0.99f)
            Result.success(outcomes)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            AppLogger.w(TAG, "Create all parts failed: ${t.message}")
            Result.failure(t)
        } finally {
            runCatching { workDir.deleteRecursively() }
        }
    }

    suspend fun executeCutAndMergeSegments(
        context: Context,
        clip: ClipMediaInfo,
        segments: List<ValidatedCutSegment>,
        outputStem: String,
        exactReencode: Boolean,
        onStatus: (String) -> Unit,
        onProgress: (Float) -> Unit,
        onProcessStarted: ((Process) -> Unit)? = null,
        thermalStatusProvider: (() -> Int)? = null,
        onThermalWarning: ((String) -> Unit)? = null,
    ): Result<FfmpegEditOutcome> = withContext(Dispatchers.IO) {
        if (segments.size < 2) {
            return@withContext Result.failure(IllegalArgumentException("Add at least 2 segments to merge."))
        }
        val workDir = File(context.cacheDir, "${TEMP_DIR_PREFIX}cutmerge_${UUID.randomUUID().toString().take(8)}")
        try {
            val totalDurationMs = segments.sumOf { (it.endMs - it.startMs).coerceAtLeast(500L) }
            val estBytes = if (clip.sizeBytes > 0L && clip.durationMs > 0L) {
                (clip.sizeBytes * totalDurationMs / clip.durationMs).coerceAtLeast(4L * 1024L * 1024L)
            } else {
                48L * 1024L * 1024L
            }
            val outExt = if (clip.isVideo) "mp4" else clip.containerExt.ifBlank { "m4a" }
            // Needs headroom for temp cut parts + final merged output + MP4 +faststart rewrite.
            val requiredBytes = computeRequiredStorageBytes(estBytes, isVideoMp4 = clip.isVideo && outExt == "mp4", stageCount = 2)
            if (!hasEnoughStorage(context, requiredBytes)) {
                AppLogger.w(TAG, "LOW_STORAGE(op=cut_merge, requiredMB=${requiredBytes / (1024 * 1024)})")
                return@withContext Result.failure(IllegalStateException("Not enough free storage to cut and merge these segments (needs ~${(requiredBytes + MIN_STORAGE_HEADROOM_BYTES) / (1024 * 1024)} MB free)."))
            }

            workDir.mkdirs()
            onStatus("Preparing source file...")
            val inputFile = stageClipToLocalFile(context, clip, workDir, 0)
            val encoders = if (exactReencode) detectAvailableEncoders(context) else AvailableFfmpegEncoders()
            val partFiles = ArrayList<File>(segments.size)

            for ((idx, seg) in segments.withIndex()) {
                currentCoroutineContext().ensureActive()
                val segDurMs = (seg.endMs - seg.startMs).coerceAtLeast(500L)
                val partFile = File(workDir, "seg_${idx + 1}.$outExt")
                val args = buildCutArgs(
                    inputPath = inputFile.absolutePath,
                    outputPath = partFile.absolutePath,
                    startMs = seg.startMs,
                    endMs = seg.endMs,
                    exactReencode = exactReencode,
                    isVideo = clip.isVideo,
                    encoders = encoders,
                )
                onStatus("Cutting segment ${idx + 1}/${segments.size}...")
                val baseProg = (idx.toFloat() / segments.size.toFloat()) * 0.7f
                val spanProg = (1f / segments.size.toFloat()) * 0.7f
                val (code, logTail) = runFfmpegWithProgress(
                    context = context,
                    args = args,
                    expectedDurationMs = segDurMs,
                    checkThermal = exactReencode,
                    onProcessStarted = onProcessStarted,
                    thermalStatusProvider = thermalStatusProvider,
                    onThermalWarning = onThermalWarning,
                ) { frac ->
                    onProgress((baseProg + frac * spanProg).coerceIn(0f, 0.7f))
                }
                if (code != 0 || !partFile.exists() || partFile.length() == 0L) {
                    val exitLabel = if (isTerminatingSignalExitCode(code)) " [${classifySubprocessExitCode(code)}]" else ""
                    val reason = logTail.lineSequence().lastOrNull { it.isNotBlank() }?.take(220) ?: logTail.takeLast(220)
                    throw IllegalStateException("Segment #${idx + 1} cut failed (code $code)$exitLabel: $reason")
                }
                partFiles.add(partFile)
            }

            currentCoroutineContext().ensureActive()
            val baseStem = clip.displayName.substringBeforeLast('.')
            val outName = resolveUniqueFileName(
                desiredStem = outputStem.ifBlank { "${baseStem}_merged" },
                ext = outExt,
                existingNames = emptySet(),
            )
            val outFile = File(workDir, outName)
            val concatList = File(workDir, "concat_segments.txt")
            concatList.writeText(buildConcatListContent(partFiles.map { it.absolutePath }), Charsets.UTF_8)

            onStatus("Merging ${segments.size} segments...")
            val concatArgs = buildConcatCopyArgs(concatList.absolutePath, outFile.absolutePath, clip.isVideo)
            val (mergeCode, mergeLog) = runFfmpegWithProgress(
                context = context,
                args = concatArgs,
                expectedDurationMs = totalDurationMs,
                onProcessStarted = onProcessStarted,
                onFinalizing = { onStatus("Finalizing file...") },
            ) { frac ->
                onProgress((0.7f + frac * 0.25f).coerceIn(0.7f, FINALIZING_FASTSTART_PROGRESS))
            }
            if (mergeCode != 0 || !outFile.exists() || outFile.length() == 0L) {
                val exitLabel = if (isTerminatingSignalExitCode(mergeCode)) " [${classifySubprocessExitCode(mergeCode)}]" else ""
                val reason = mergeLog.lineSequence().lastOrNull { it.isNotBlank() }?.take(220) ?: mergeLog.takeLast(220)
                throw IllegalStateException("Segment merge failed (code $mergeCode)$exitLabel: $reason")
            }

            onStatus("Finalizing file...")
            onProgress(FINALIZING_MEDIASTORE_PROGRESS)
            val saved = saveEditedOutput(context, outFile, outName, outExt, clip.isVideo)
                ?: throw IllegalStateException("Failed to save merged file to media storage.")
            onProgress(0.99f)
            val encLabel = if (!exactReencode) "stream-copy" else if (clip.isVideo) encoders.bestVideoEncoder().first else encoders.bestAudioEncoder(outExt).first
            Result.success(
                FfmpegEditOutcome(
                    savedMedia = saved,
                    outputFileName = outName,
                    isVideo = clip.isVideo,
                    durationMs = totalDurationMs,
                    usedReencode = exactReencode,
                    encoderSummary = encLabel,
                ),
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            AppLogger.w(TAG, "Cut & merge segments failed: ${t.message}")
            Result.failure(t)
        } finally {
            runCatching { workDir.deleteRecursively() }
        }
    }

    suspend fun executeMerge(
        context: Context,
        clips: List<ClipMediaInfo>,
        isVideo: Boolean,
        reencodeIfNeeded: Boolean,
        customFileStem: String? = null,
        resolutionPreset: FfmpegResolutionPreset = FfmpegResolutionPreset.P720,
        onStatus: (String) -> Unit,
        onProgress: (Float) -> Unit,
        onProcessStarted: ((Process) -> Unit)? = null,
        thermalStatusProvider: (() -> Int)? = null,
        onThermalWarning: ((String) -> Unit)? = null,
    ): Result<FfmpegEditOutcome> = withContext(Dispatchers.IO) {
        if (clips.size < 2) {
            return@withContext Result.failure(IllegalArgumentException("Add at least 2 clips to merge."))
        }
        val workDir = File(context.cacheDir, "${TEMP_DIR_PREFIX}merge_${UUID.randomUUID().toString().take(8)}")
        try {
            val totalSize = clips.sumOf { it.sizeBytes.coerceAtLeast(1024L) }
            val outExt = if (isVideo) "mp4" else clips.first().containerExt.ifBlank { "m4a" }
            val requiredBytes = computeRequiredStorageBytes(totalSize, isVideoMp4 = isVideo && outExt == "mp4", stageCount = 1)
            if (!hasEnoughStorage(context, requiredBytes)) {
                AppLogger.w(TAG, "LOW_STORAGE(op=merge, requiredMB=${requiredBytes / (1024 * 1024)})")
                return@withContext Result.failure(IllegalStateException("Not enough free storage to merge these clips (needs ~${(requiredBytes + MIN_STORAGE_HEADROOM_BYTES) / (1024 * 1024)} MB free)."))
            }

            val compat = inspectCompatibility(clips, isVideo)
            if (compat is MergeCompatibilityResult.Mismatch && !reencodeIfNeeded) {
                return@withContext Result.failure(
                    IllegalStateException("Clips mismatch: ${compat.reasons.joinToString("; ")}"),
                )
            }

            workDir.mkdirs()
            onStatus("Preparing ${clips.size} clips...")
            val stagedPaths = ArrayList<String>(clips.size)
            for ((idx, clip) in clips.withIndex()) {
                currentCoroutineContext().ensureActive()
                stagedPaths.add(stageClipToLocalFile(context, clip, workDir, idx).absolutePath)
            }

            val totalDurationMs = clips.sumOf { it.durationMs.coerceAtLeast(0L) }
            val outName = if (!customFileStem.isNullOrBlank()) {
                resolveUniqueFileName(customFileStem, outExt, emptySet())
            } else {
                buildSafeOutputFileName(clips.first().displayName.substringBeforeLast('.'), "merged", outExt)
            }
            val outFile = File(workDir, outName)

            val shouldReencode = reencodeIfNeeded && compat is MergeCompatibilityResult.Mismatch
            val encoders = if (shouldReencode) detectAvailableEncoders(context) else AvailableFfmpegEncoders()
            var usedVideoEncoder = "stream-copy"

            val (code, logTail) = if (!shouldReencode) {
                val concatList = File(workDir, "concat_list.txt")
                concatList.writeText(buildConcatListContent(stagedPaths), Charsets.UTF_8)
                val args = buildConcatCopyArgs(concatList.absolutePath, outFile.absolutePath, isVideo)
                onStatus("Merging losslessly (-c copy)...")
                runFfmpegWithProgress(
                    context = context,
                    args = args,
                    expectedDurationMs = totalDurationMs,
                    onProcessStarted = onProcessStarted,
                    onFinalizing = { onStatus("Finalizing file...") },
                    onProgress = onProgress,
                )
            } else {
                val (targetW, targetH) = resolveReencodeDimensions(resolutionPreset, clips)
                // Default mismatched re-encodes to fast 30fps yuv420p for mobile speed & thermals.
                val targetFps = 30f
                val primaryEncoder = if (isVideo) encoders.bestVideoEncoder(preferSoftware = true) else null
                usedVideoEncoder = primaryEncoder?.first ?: encoders.bestAudioEncoder(outExt).first
                val safeThreads = computeSafeEncodeThreads(Runtime.getRuntime().availableProcessors())

                val args = buildConcatReencodeArgs(
                    inputPaths = stagedPaths,
                    outputPath = outFile.absolutePath,
                    isVideo = isVideo,
                    targetWidth = targetW,
                    targetHeight = targetH,
                    encoders = encoders,
                    targetFps = targetFps,
                    clipInfos = clips,
                    videoEncoderOverride = primaryEncoder,
                    encodeThreads = safeThreads,
                )
                onStatus("Re-encoding & merging (${resolutionPreset.label}, $usedVideoEncoder)...")
                val firstResult = runFfmpegWithProgress(
                    context = context,
                    args = args,
                    expectedDurationMs = totalDurationMs,
                    checkThermal = true,
                    onProcessStarted = onProcessStarted,
                    thermalStatusProvider = thermalStatusProvider,
                    onThermalWarning = onThermalWarning,
                    onFinalizing = { onStatus("Finalizing file...") },
                    onProgress = onProgress,
                )
                if (firstResult.first != 0 && !isTerminatingSignalExitCode(firstResult.first) && isVideo && primaryEncoder != null) {
                    val fallbackEncoder = encoders.fallbackVideoEncoderAfter(primaryEncoder.first)
                    if (fallbackEncoder != null) {
                        currentCoroutineContext().ensureActive()
                        runCatching { outFile.delete() }
                        onProgress(0f)
                        usedVideoEncoder = fallbackEncoder.first
                        AppLogger.w(TAG, "Merge encoder ${primaryEncoder.first} failed (code ${firstResult.first}); retrying with ${fallbackEncoder.first}")
                        onStatus("Retrying merge with ${fallbackEncoder.first} (${resolutionPreset.label})...")
                        val retryArgs = buildConcatReencodeArgs(
                            inputPaths = stagedPaths,
                            outputPath = outFile.absolutePath,
                            isVideo = isVideo,
                            targetWidth = targetW,
                            targetHeight = targetH,
                            encoders = encoders,
                            targetFps = targetFps,
                            clipInfos = clips,
                            videoEncoderOverride = fallbackEncoder,
                            encodeThreads = safeThreads,
                        )
                        runFfmpegWithProgress(
                            context = context,
                            args = retryArgs,
                            expectedDurationMs = totalDurationMs,
                            checkThermal = true,
                            onProcessStarted = onProcessStarted,
                            thermalStatusProvider = thermalStatusProvider,
                            onThermalWarning = onThermalWarning,
                            onFinalizing = { onStatus("Finalizing file...") },
                            onProgress = onProgress,
                        )
                    } else {
                        firstResult
                    }
                } else {
                    firstResult
                }
            }

            if (code != 0 || !outFile.exists() || outFile.length() == 0L) {
                val exitLabel = if (isTerminatingSignalExitCode(code)) " [${classifySubprocessExitCode(code)}]" else ""
                val reason = logTail.lineSequence().lastOrNull { it.isNotBlank() }?.take(240) ?: logTail.takeLast(240)
                throw IllegalStateException("FFmpeg merge failed (code $code)$exitLabel: $reason")
            }

            onStatus("Finalizing file...")
            onProgress(FINALIZING_MEDIASTORE_PROGRESS)
            val saved = saveEditedOutput(context, outFile, outName, outExt, isVideo)
                ?: throw IllegalStateException("Failed to save merged file to media storage.")
            onProgress(0.99f)
            Result.success(
                FfmpegEditOutcome(
                    savedMedia = saved,
                    outputFileName = outName,
                    isVideo = isVideo,
                    durationMs = totalDurationMs,
                    usedReencode = shouldReencode,
                    encoderSummary = usedVideoEncoder,
                ),
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            AppLogger.w(TAG, "Merge failed: ${t.message}")
            Result.failure(t)
        } finally {
            runCatching { workDir.deleteRecursively() }
        }
    }

    private fun saveEditedOutput(
        context: Context,
        outFile: File,
        outName: String,
        outExt: String,
        isVideo: Boolean,
    ): SavedMediaResult? {
        return if (isVideo) {
            MediaStoreSaver.saveMovieFile(
                context = context,
                sourceFile = outFile,
                targetFileName = outName,
                mimeType = "video/mp4",
                subfolder = "",
                overwriteExisting = false,
            )
        } else {
            MediaStoreSaver.saveAudioFile(
                context = context,
                sourceFile = outFile,
                targetFileName = outName,
                mimeType = MediaStoreSaver.mimeTypeForAudioExt(outExt),
                subfolder = "",
                title = outName.substringBeforeLast('.'),
                overwriteExisting = false,
            )
        }
    }
}
