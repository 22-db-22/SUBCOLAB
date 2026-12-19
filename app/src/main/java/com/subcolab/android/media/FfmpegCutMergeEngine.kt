package com.subcolab.android.media

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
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

data class AvailableFfmpegEncoders(
    val names: Set<String> = emptySet(),
) {
    fun bestVideoEncoder(): Pair<String, List<String>> = when {
        "h264_mediacodec" in names -> "h264_mediacodec" to listOf("-c:v", "h264_mediacodec", "-b:v", "2500k")
        "libx264" in names -> "libx264" to listOf("-c:v", "libx264", "-preset", "ultrafast", "-crf", "23")
        "libopenh264" in names -> "libopenh264" to listOf("-c:v", "libopenh264", "-b:v", "2500k")
        else -> "mpeg4" to listOf("-c:v", "mpeg4", "-q:v", "4")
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

    @Volatile
    private var cachedEncoders: AvailableFfmpegEncoders? = null

    // ---- Pure helpers (unit-tested directly) ----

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
        val clampedEnd = if (durationMs > 0L) minOf(endMs, durationMs) else endMs
        if (clampedEnd - startMs < 500L) return null to "Clip must be at least 0.5 seconds long"
        return (startMs to clampedEnd) to null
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

    fun buildCutArgs(
        inputPath: String,
        outputPath: String,
        startMs: Long,
        endMs: Long,
        exactReencode: Boolean,
        isVideo: Boolean,
        encoders: AvailableFfmpegEncoders,
    ): List<String> {
        val startArg = formatMsForFfmpeg(startMs)
        val durationArg = formatMsForFfmpeg((endMs - startMs).coerceAtLeast(100L))
        val outExt = outputPath.substringAfterLast('.', if (isVideo) "mp4" else "m4a").lowercase(Locale.US)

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
                    addAll(vArgs)
                    addAll(listOf("-pix_fmt", "yuv420p"))
                    addAll(aArgs)
                    if (outExt == "mp4") addAll(listOf("-movflags", "+faststart"))
                } else {
                    val (_, aArgs) = encoders.bestAudioEncoder(outExt)
                    addAll(listOf("-vn"))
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
    ): List<String> {
        val count = inputPaths.size
        val outExt = outputPath.substringAfterLast('.', if (isVideo) "mp4" else "m4a").lowercase(Locale.US)
        val safeW = if (targetWidth > 0) (targetWidth / 2) * 2 else 1280
        val safeH = if (targetHeight > 0) (targetHeight / 2) * 2 else 720

        return buildList {
            addAll(listOf("-nostdin", "-y", "-hide_banner", "-loglevel", "warning"))
            for (p in inputPaths) {
                addAll(listOf("-i", p))
            }
            if (isVideo) {
                val filterParts = StringBuilder()
                val concatInputs = StringBuilder()
                for (i in 0 until count) {
                    filterParts.append(
                        "[$i:v]scale=$safeW:$safeH:force_original_aspect_ratio=decrease," +
                            "pad=$safeW:$safeH:(ow-iw)/2:(oh-ih)/2,setsar=1,fps=30,format=yuv420p[v$i];",
                    )
                    filterParts.append("[$i:a]aformat=sample_rates=48000:channel_layouts=stereo[a$i];")
                    concatInputs.append("[v$i][a$i]")
                }
                filterParts.append("${concatInputs}concat=n=$count:v=1:a=1[vout][aout]")
                addAll(listOf("-filter_complex", filterParts.toString()))
                addAll(listOf("-map", "[vout]", "-map", "[aout]"))
                val (_, vArgs) = encoders.bestVideoEncoder()
                val (_, aArgs) = encoders.bestAudioEncoder("m4a")
                addAll(vArgs)
                addAll(aArgs)
                if (outExt == "mp4") addAll(listOf("-movflags", "+faststart"))
            } else {
                val filterParts = StringBuilder()
                val concatInputs = StringBuilder()
                for (i in 0 until count) {
                    filterParts.append("[$i:a]aformat=sample_rates=44100:channel_layouts=stereo[a$i];")
                    concatInputs.append("[a$i]")
                }
                filterParts.append("${concatInputs}concat=n=$count:v=0:a=1[aout]")
                addAll(listOf("-filter_complex", filterParts.toString()))
                addAll(listOf("-map", "[aout]"))
                val (_, aArgs) = encoders.bestAudioEncoder(outExt)
                addAll(aArgs)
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
            val aEnc = detected.bestAudioEncoder().first
            AppLogger.i(TAG, "Bundled ffmpeg encoders detected (${detected.names.size}); video=$vEnc audio=$aEnc")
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
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/") && videoCodec == null) {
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
                } else if (mime.startsWith("audio/") && audioCodec == null) {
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

    private suspend fun runFfmpegWithProgress(
        context: Context,
        args: List<String>,
        expectedDurationMs: Long,
        onProgress: (Float) -> Unit,
    ): Pair<Int, String> = withContext(Dispatchers.IO) {
        currentCoroutineContext().ensureActive()
        val proc = StreamExtractor.startFfmpegProcess(context, args)
        val job = currentCoroutineContext()[Job]
        val cancelHandle = job?.invokeOnCompletion { cause ->
            if (cause != null) {
                runCatching { proc.destroyForcibly() }
            }
        }
        val tailLines = ArrayDeque<String>()
        try {
            proc.inputStream.bufferedReader(Charsets.UTF_8).useLines { lines ->
                for (line in lines) {
                    if (line.startsWith("out_time_us=") || line.startsWith("out_time_ms=")) {
                        val rawUs = line.substringAfter('=').trim().toLongOrNull()
                        if (rawUs != null && rawUs >= 0L && expectedDurationMs > 0L) {
                            val outMs = rawUs / 1_000L
                            val frac = (outMs.toFloat() / expectedDurationMs.toFloat()).coerceIn(0f, 0.99f)
                            onProgress(frac)
                        }
                    } else if (line == "progress=end") {
                        onProgress(0.99f)
                    } else {
                        if (tailLines.size >= 16) tailLines.removeFirst()
                        tailLines.addLast(line)
                    }
                }
            }
            val code = proc.waitFor()
            currentCoroutineContext().ensureActive()
            code to tailLines.joinToString("\n")
        } finally {
            cancelHandle?.dispose()
            if (proc.isAlive) {
                runCatching { proc.destroyForcibly() }
            }
        }
    }

    suspend fun executeCut(
        context: Context,
        clip: ClipMediaInfo,
        startMs: Long,
        endMs: Long,
        exactReencode: Boolean,
        onStatus: (String) -> Unit,
        onProgress: (Float) -> Unit,
    ): Result<FfmpegEditOutcome> = withContext(Dispatchers.IO) {
        val workDir = File(context.cacheDir, "${TEMP_DIR_PREFIX}cut_${UUID.randomUUID().toString().take(8)}")
        try {
            val targetDurationMs = (endMs - startMs).coerceAtLeast(500L)
            val estBytes = if (clip.sizeBytes > 0L && clip.durationMs > 0L) {
                (clip.sizeBytes * targetDurationMs / clip.durationMs).coerceAtLeast(2L * 1024L * 1024L)
            } else {
                32L * 1024L * 1024L
            }
            if (!hasEnoughStorage(context, estBytes * 2L)) {
                return@withContext Result.failure(IllegalStateException("Not enough free storage to save this cut clip."))
            }

            workDir.mkdirs()
            onStatus("Preparing source file...")
            val inputFile = stageClipToLocalFile(context, clip, workDir, 0)
            val outExt = if (clip.isVideo) "mp4" else clip.containerExt.ifBlank { "m4a" }
            val outName = buildSafeOutputFileName(clip.displayName.substringBeforeLast('.'), "cut", outExt)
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
            val (code, logTail) = runFfmpegWithProgress(context, args, targetDurationMs, onProgress)
            if (code != 0 || !outFile.exists() || outFile.length() == 0L) {
                throw IllegalStateException("FFmpeg cut failed (code $code): ${logTail.takeLast(220)}")
            }

            onStatus("Saving to ${if (clip.isVideo) "Movies/SUBCOLAB" else "Music/SUBCOLAB"}...")
            val saved = saveEditedOutput(context, outFile, outName, outExt, clip.isVideo)
                ?: throw IllegalStateException("Failed to save output to media storage.")
            onProgress(1f)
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

    suspend fun executeMerge(
        context: Context,
        clips: List<ClipMediaInfo>,
        isVideo: Boolean,
        reencodeIfNeeded: Boolean,
        onStatus: (String) -> Unit,
        onProgress: (Float) -> Unit,
    ): Result<FfmpegEditOutcome> = withContext(Dispatchers.IO) {
        if (clips.size < 2) {
            return@withContext Result.failure(IllegalArgumentException("Add at least 2 clips to merge."))
        }
        val workDir = File(context.cacheDir, "${TEMP_DIR_PREFIX}merge_${UUID.randomUUID().toString().take(8)}")
        try {
            val totalSize = clips.sumOf { it.sizeBytes.coerceAtLeast(1024L) }
            if (!hasEnoughStorage(context, totalSize * 2L)) {
                return@withContext Result.failure(IllegalStateException("Not enough free storage to merge these clips."))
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
            val outExt = if (isVideo) "mp4" else clips.first().containerExt.ifBlank { "m4a" }
            val outName = buildSafeOutputFileName(clips.first().displayName.substringBeforeLast('.'), "merged", outExt)
            val outFile = File(workDir, outName)

            val shouldReencode = reencodeIfNeeded && compat is MergeCompatibilityResult.Mismatch
            val encoders = if (shouldReencode) detectAvailableEncoders(context) else AvailableFfmpegEncoders()
            val args = if (!shouldReencode) {
                val concatList = File(workDir, "concat_list.txt")
                concatList.writeText(buildConcatListContent(stagedPaths), Charsets.UTF_8)
                buildConcatCopyArgs(concatList.absolutePath, outFile.absolutePath, isVideo)
            } else {
                val targetW = clips.firstOrNull { it.width > 0 }?.width ?: 1280
                val targetH = clips.firstOrNull { it.height > 0 }?.height ?: 720
                buildConcatReencodeArgs(stagedPaths, outFile.absolutePath, isVideo, targetW, targetH, encoders)
            }

            onStatus(if (shouldReencode) "Re-encoding & merging clips..." else "Merging losslessly (-c copy)...")
            val (code, logTail) = runFfmpegWithProgress(context, args, totalDurationMs, onProgress)
            if (code != 0 || !outFile.exists() || outFile.length() == 0L) {
                throw IllegalStateException("FFmpeg merge failed (code $code): ${logTail.takeLast(220)}")
            }

            onStatus("Saving to ${if (isVideo) "Movies/SUBCOLAB" else "Music/SUBCOLAB"}...")
            val saved = saveEditedOutput(context, outFile, outName, outExt, isVideo)
                ?: throw IllegalStateException("Failed to save merged file to media storage.")
            onProgress(1f)
            val encLabel = if (!shouldReencode) "stream-copy" else if (isVideo) encoders.bestVideoEncoder().first else encoders.bestAudioEncoder(outExt).first
            Result.success(
                FfmpegEditOutcome(
                    savedMedia = saved,
                    outputFileName = outName,
                    isVideo = isVideo,
                    durationMs = totalDurationMs,
                    usedReencode = shouldReencode,
                    encoderSummary = encLabel,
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
