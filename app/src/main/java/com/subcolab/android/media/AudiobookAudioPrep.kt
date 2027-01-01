package com.subcolab.android.media

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.subcolab.android.util.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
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
