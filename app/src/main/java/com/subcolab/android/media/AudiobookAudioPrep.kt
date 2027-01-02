package com.subcolab.android.media

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.subcolab.android.util.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.cancellation.CancellationException

/**
 * Lightweight local audio compressor for Colab T4 audiobook sync:
 * - Probes bundled ffmpeg `-encoders` via [FfmpegCutMergeEngine.detectAvailableEncoders]
 * - Prefers `libopus` `20 kbps` (`.opus`, ~9 MB/hr), falls back to `aac` `24 kbps` (`.m4a`)
 * - Capped `-threads 2`, mono `16000 Hz` speech audio
 * - Supports chunked ~30-minute segments (or selected chapter/range)
 * - Immediately kills native ffmpeg subprocess on cancel
 * - Caller MUST delete every returned chunk file inside `finally`
 */
data class PreparedAudioChunk(
    val index: Int,
    val file: File,
    val offsetMs: Long,
    val durationMs: Long,
    val mimeType: String,
    val codecLabel: String,
)

data class SpeechEncoderChoice(
    val encoderName: String,
    val bitrate: String,
    val extension: String,
    val mimeType: String,
)

object AudiobookAudioPrep {
    private const val TAG = "AudiobookAudioPrep"
    const val DEFAULT_CHUNK_DURATION_MS = 30L * 60L * 1000L // 30 minutes
    private const val SAMPLE_RATE_HZ = "16000"
    private const val CHANNELS = "1"
    private const val THREAD_CAP = "2"

    suspend fun selectSpeechEncoder(context: Context): SpeechEncoderChoice {
        val encoders = FfmpegCutMergeEngine.detectAvailableEncoders(context)
        return if ("libopus" in encoders.names) {
            SpeechEncoderChoice(
                encoderName = "libopus",
                bitrate = "20k",
                extension = "opus",
                mimeType = "audio/ogg",
            )
        } else {
            SpeechEncoderChoice(
                encoderName = "aac",
                bitrate = "24k",
                extension = "m4a",
                mimeType = "audio/mp4",
            )
        }
    }

    /**
     * Extracts and compresses a single audio segment from [uriString] (or [filePath]) into [outputFile].
     * Registers the active [Process] in [activeProcessRef] so Cancel immediately kills native ffmpeg.
     */
    suspend fun encodeSpeechChunk(
        context: Context,
        uriString: String,
        filePath: String?,
        startMs: Long,
        durationMs: Long,
        outputFile: File,
        encoder: SpeechEncoderChoice,
        activeProcessRef: AtomicReference<Process?>,
    ): Boolean = withContext(Dispatchers.IO) {
        currentCoroutineContext().ensureActive()
        outputFile.parentFile?.mkdirs()
        if (outputFile.exists()) outputFile.delete()

        var stagedInputFile: File? = null
        var pfd: ParcelFileDescriptor? = null
        try {
            val localDirect = filePath?.let { File(it) }?.takeIf { it.exists() && it.isFile && it.canRead() }
            val inputArg = if (localDirect != null) {
                localDirect.absolutePath
            } else {
                val uri = Uri.parse(uriString)
                // Copy safely via ContentResolver only when ffmpeg cannot read content:// directly.
                val tempIn = File(outputFile.parentFile, "src_${System.nanoTime()}.audio")
                val copied = copyUriToTemp(context, uri, tempIn)
                if (!copied) {
                    AppLogger.w(TAG, "Failed to open audiobook URI for ffmpeg prep: $uriString")
                    return@withContext false
                }
                stagedInputFile = tempIn
                tempIn.absolutePath
            }

            val args = ArrayList<String>(24).apply {
                add("-hide_banner")
                add("-y")
                add("-threads")
                add(THREAD_CAP)
                if (startMs > 0L) {
                    add("-ss")
                    add(formatSeconds(startMs))
                }
                add("-i")
                add(inputArg)
                if (durationMs > 0L) {
                    add("-t")
                    add(formatSeconds(durationMs))
                }
                add("-vn")
                add("-sn")
                add("-dn")
                add("-ac")
                add(CHANNELS)
                add("-ar")
                add(SAMPLE_RATE_HZ)
                add("-c:a")
                add(encoder.encoderName)
                add("-b:a")
                add(encoder.bitrate)
                if (encoder.encoderName == "libopus") {
                    add("-application")
                    add("voip")
                    add("-compression_level")
                    add("0")
                    add("-vbr")
                    add("on")
                } else {
                    add("-movflags")
                    add("+faststart")
                }
                add(outputFile.absolutePath)
            }

            val proc = StreamExtractor.startFfmpegProcess(context, args)
            activeProcessRef.set(proc)
            try {
                // Drain output stream to prevent subprocess pipe deadlock.
                val tail = StringBuilder(2048)
                proc.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                    val buf = CharArray(1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = reader.read(buf)
                        if (read <= 0) break
                        if (tail.length > 4096) tail.delete(0, 2048)
                        tail.append(buf, 0, read)
                    }
                }
                val exit = proc.waitFor()
                if (exit != 0 || !outputFile.exists() || outputFile.length() < 128L) {
                    AppLogger.w(TAG, "ffmpeg speech chunk failed (exit=$exit): ${tail.toString().takeLast(300)}")
                    runCatching { outputFile.delete() }
                    return@withContext false
                }
                true
            } catch (ce: CancellationException) {
                if (proc.isAlive) runCatching { proc.destroyForcibly() }
                runCatching { outputFile.delete() }
                throw ce
            } catch (ioe: IOException) {
                if (!currentCoroutineContext().isActive) {
                    if (proc.isAlive) runCatching { proc.destroyForcibly() }
                    runCatching { outputFile.delete() }
                    throw CancellationException("ffmpeg cancelled").apply { initCause(ioe) }
                }
                throw ioe
            } finally {
                activeProcessRef.compareAndSet(proc, null)
                if (proc.isAlive) runCatching { proc.destroyForcibly() }
            }
        } finally {
            runCatching { pfd?.close() }
            // Delete staged source copy immediately so phone storage never balloons.
            stagedInputFile?.let { f -> runCatching { if (f.exists()) f.delete() } }
        }
    }

    private fun copyUriToTemp(context: Context, uri: Uri, dest: File): Boolean {
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(dest).use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        output.write(buf, 0, n)
                    }
                    output.flush()
                }
            } != null && dest.exists() && dest.length() > 0L
        }.onFailure { err ->
            AppLogger.w(TAG, "copyUriToTemp failed: ${err.message}")
            runCatching { dest.delete() }
        }.getOrDefault(false)
    }

    private fun formatSeconds(ms: Long): String {
        val sec = ms.coerceAtLeast(0L) / 1000.0
        return String.format(java.util.Locale.US, "%.3f", sec)
    }

    /**
     * Pure-JVM helper: builds a single-pass `ffmpeg -f segment` command that extracts
     * speech-optimized chunks (`libopus 20k` `.opus` or `aac 24k` `.m4a`) in one sequential read.
     */
    fun buildSinglePassSegmentArgs(
        inputPath: String,
        outputPattern: String,
        encoder: SpeechEncoderChoice,
        segmentTimeSec: Int = 1800,
        rangeStartMs: Long = 0L,
        rangeDurationMs: Long = 0L,
        threadCap: Int = 2,
    ): List<String> = ArrayList<String>(28).apply {
        add("-hide_banner")
        add("-y")
        add("-threads")
        add(threadCap.coerceIn(1, 4).toString())
        if (rangeStartMs > 0L) {
            add("-ss")
            add(formatSeconds(rangeStartMs))
        }
        add("-i")
        add(inputPath)
        if (rangeDurationMs > 0L) {
            add("-t")
            add(formatSeconds(rangeDurationMs))
        }
        add("-vn")
        add("-sn")
        add("-dn")
        add("-ac")
        add(CHANNELS)
        add("-ar")
        add(SAMPLE_RATE_HZ)
        add("-c:a")
        add(encoder.encoderName)
        add("-b:a")
        add(encoder.bitrate)
        if (encoder.encoderName == "libopus") {
            add("-application")
            add("voip")
            add("-compression_level")
            add("0")
            add("-vbr")
            add("on")
        }
        add("-f")
        add("segment")
        add("-segment_time")
        add(segmentTimeSec.coerceAtLeast(60).toString())
        add("-reset_timestamps")
        add("1")
        if (encoder.encoderName != "libopus") {
            add("-segment_format_options")
            add("movflags=+faststart")
        }
        add(outputPattern)
    }

    /**
     * Encodes an entire audiobook/podcast (or selected range) into ~30m speech segments using
     * ONE sequential `ffmpeg -f segment` pass instead of dozens of slow `-ss` seeks.
     * Stages `content://` URIs at most once and always deletes the staged copy in `finally`.
     * Caller MUST delete every returned chunk file inside `finally`.
     */
    suspend fun encodeSpeechSegmentsSinglePass(
        context: Context,
        uriString: String,
        filePath: String?,
        outputDir: File,
        encoder: SpeechEncoderChoice,
        activeProcessRef: AtomicReference<Process?>,
        rangeStartMs: Long = 0L,
        rangeDurationMs: Long = 0L,
        segmentTimeSec: Int = 1800,
        filePrefix: String = "part_",
        onSegmentProgress: ((encodedSegments: Int, elapsedSec: Long) -> Unit)? = null,
    ): List<PreparedAudioChunk> = withContext(Dispatchers.IO) {
        currentCoroutineContext().ensureActive()
        outputDir.mkdirs()

        var stagedInputFile: File? = null
        val createdFiles = ArrayList<File>()
        try {
            val localDirect = filePath?.let { File(it) }?.takeIf { it.exists() && it.isFile && it.canRead() }
            val inputArg = if (localDirect != null) {
                localDirect.absolutePath
            } else {
                val uri = Uri.parse(uriString)
                val tempIn = File(outputDir, "src_${System.nanoTime()}.audio")
                val copied = copyUriToTemp(context, uri, tempIn)
                if (!copied) {
                    AppLogger.w(TAG, "Failed to open URI for single-pass ffmpeg prep: $uriString")
                    return@withContext emptyList()
                }
                stagedInputFile = tempIn
                tempIn.absolutePath
            }

            // Try preferred encoder first; if libopus fails unexpectedly, retry once with aac 24k.
            val fallbackEncoder = if (encoder.encoderName == "libopus") {
                SpeechEncoderChoice(
                    encoderName = "aac",
                    bitrate = "24k",
                    extension = "m4a",
                    mimeType = "audio/mp4",
                )
            } else null
            val candidates = if (fallbackEncoder != null) listOf(encoder, fallbackEncoder) else listOf(encoder)

            var chosenEncoder: SpeechEncoderChoice = encoder
            var succeeded = false
            for (candidate in candidates) {
                currentCoroutineContext().ensureActive()
                // Clean any partial files from a previous encoder attempt
                outputDir.listFiles { f -> f.isFile && f.name.startsWith(filePrefix) }?.forEach {
                    runCatching { it.delete() }
                }

                val pattern = File(outputDir, "${filePrefix}%d.${candidate.extension}").absolutePath
                val args = buildSinglePassSegmentArgs(
                    inputPath = inputArg,
                    outputPattern = pattern,
                    encoder = candidate,
                    segmentTimeSec = segmentTimeSec,
                    rangeStartMs = rangeStartMs,
                    rangeDurationMs = rangeDurationMs,
                    threadCap = THREAD_CAP.toInt(),
                )
                val proc = StreamExtractor.startFfmpegProcess(context, args)
                activeProcessRef.set(proc)
                val tail = StringBuilder(2048)
                var lastReportMs = 0L
                val startedMs = System.currentTimeMillis()
                try {
                    proc.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                        val buf = CharArray(1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = reader.read(buf)
                            if (read <= 0) break
                            if (tail.length > 4096) tail.delete(0, 2048)
                            tail.append(buf, 0, read)
                            val now = System.currentTimeMillis()
                            if (onSegmentProgress != null && now - lastReportMs >= 2500L) {
                                lastReportMs = now
                                val count = outputDir.listFiles { f ->
                                    f.isFile && f.name.startsWith(filePrefix) && f.name.endsWith(".${candidate.extension}")
                                }?.size ?: 0
                                onSegmentProgress(count, ((now - startedMs) / 1000L).coerceAtLeast(0L))
                            }
                        }
                    }
                    val exit = proc.waitFor()
                    val produced = listOrderedSegmentFiles(outputDir, filePrefix, candidate.extension)
                    if (exit == 0 && produced.isNotEmpty() && produced.all { it.length() >= 128L }) {
                        chosenEncoder = candidate
                        createdFiles.addAll(produced)
                        succeeded = true
                        break
                    } else {
                        AppLogger.w(
                            TAG,
                            "Single-pass segment failed (${candidate.encoderName}, exit=$exit, files=${produced.size}): " +
                                tail.toString().takeLast(300),
                        )
                        produced.forEach { runCatching { it.delete() } }
                    }
                } catch (ce: CancellationException) {
                    if (proc.isAlive) runCatching { proc.destroyForcibly() }
                    outputDir.listFiles { f -> f.isFile && f.name.startsWith(filePrefix) }?.forEach {
                        runCatching { it.delete() }
                    }
                    throw ce
                } catch (ioe: IOException) {
                    if (!currentCoroutineContext().isActive) {
                        if (proc.isAlive) runCatching { proc.destroyForcibly() }
                        outputDir.listFiles { f -> f.isFile && f.name.startsWith(filePrefix) }?.forEach {
                            runCatching { it.delete() }
                        }
                        throw CancellationException("ffmpeg cancelled").apply { initCause(ioe) }
                    }
                    throw ioe
                } finally {
                    activeProcessRef.compareAndSet(proc, null)
                    if (proc.isAlive) runCatching { proc.destroyForcibly() }
                }
            }

            if (!succeeded || createdFiles.isEmpty()) {
                return@withContext emptyList()
            }

            // Compute accurate cumulative offsets from the generated segment files.
            val chunks = ArrayList<PreparedAudioChunk>(createdFiles.size)
            var cursorMs = rangeStartMs.coerceAtLeast(0L)
            val fallbackSegMs = segmentTimeSec.coerceAtLeast(60) * 1000L
            for ((idx, file) in createdFiles.withIndex()) {
                val measuredDurMs = readSegmentDurationMs(file) ?: if (idx == createdFiles.lastIndex && rangeDurationMs > 0L) {
                    (rangeStartMs + rangeDurationMs - cursorMs).coerceAtLeast(0L)
                } else {
                    fallbackSegMs
                }
                chunks.add(
                    PreparedAudioChunk(
                        index = idx,
                        file = file,
                        offsetMs = cursorMs,
                        durationMs = measuredDurMs,
                        mimeType = chosenEncoder.mimeType,
                        codecLabel = "${chosenEncoder.encoderName} ${chosenEncoder.bitrate}",
                    ),
                )
                cursorMs += measuredDurMs
            }
            chunks
        } catch (ce: CancellationException) {
            createdFiles.forEach { runCatching { it.delete() } }
            throw ce
        } finally {
            // Delete staged source copy immediately so phone storage never balloons.
            stagedInputFile?.let { f -> runCatching { if (f.exists()) f.delete() } }
        }
    }

    private fun listOrderedSegmentFiles(dir: File, prefix: String, ext: String): List<File> {
        val suffix = ".$ext"
        return dir.listFiles { f ->
            f.isFile && f.name.startsWith(prefix) && f.name.endsWith(suffix)
        }?.sortedBy { f ->
            f.name.removePrefix(prefix).removeSuffix(suffix).toIntOrNull() ?: Int.MAX_VALUE
        }.orEmpty()
    }

    private fun readSegmentDurationMs(file: File): Long? {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(file.absolutePath)
            mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
                ?.takeIf { it > 0L }
        } catch (_: Exception) {
            null
        } finally {
            runCatching { mmr.release() }
        }
    }

    fun buildChunkRanges(
        totalDurationMs: Long,
        rangeStartMs: Long = 0L,
        rangeDurationMs: Long = totalDurationMs,
        chunkSizeMs: Long = DEFAULT_CHUNK_DURATION_MS,
    ): List<Pair<Long, Long>> {
        val safeStart = rangeStartMs.coerceAtLeast(0L)
        val safeDur = rangeDurationMs.coerceAtLeast(0L)
        if (safeDur <= 0L) return listOf(safeStart to 0L)
        val step = chunkSizeMs.coerceAtLeast(60_000L)
        val out = ArrayList<Pair<Long, Long>>()
        var cursor = 0L
        while (cursor < safeDur) {
            val len = minOf(step, safeDur - cursor)
            out.add((safeStart + cursor) to len)
            cursor += len
        }
        return out
    }
}
