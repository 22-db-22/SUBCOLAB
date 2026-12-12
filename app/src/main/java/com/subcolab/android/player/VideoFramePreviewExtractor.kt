package com.subcolab.android.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import com.subcolab.android.media.StreamExtractor
import com.subcolab.android.util.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Pure scrub math & time-bucket helpers (JVM unit-testable without Android framework).
 */
object ScrubPreviewMath {
    private const val MIN_SWEEP_SEC = 30.0
    private const val MAX_SWEEP_SEC = 180.0

    /**
     * Converts a horizontal drag distance (in pixels) across the player viewport into
     * a clamped target timestamp in seconds.
     * Full-width drag sweeps 25% of total duration (clamped to [30s, 180s], or full
     * duration for clips shorter than 30s) so short clips and 2-hour movies both feel responsive.
     */
    fun computeHorizontalScrubTargetSec(
        startSec: Double,
        totalDragPx: Float,
        surfaceWidthPx: Float,
        durationSec: Double,
    ): Double {
        val safeDuration = durationSec.coerceAtLeast(0.0)
        if (safeDuration <= 0.0 || surfaceWidthPx <= 1f) {
            return startSec.coerceAtLeast(0.0)
        }
        val sweepSec = if (safeDuration < MIN_SWEEP_SEC) {
            safeDuration
        } else {
            (safeDuration * 0.25).coerceIn(MIN_SWEEP_SEC, MAX_SWEEP_SEC)
        }
        val fraction = (totalDragPx / surfaceWidthPx).toDouble()
        return (startSec + fraction * sweepSec).coerceIn(0.0, safeDuration)
    }

    /**
     * Quantizes a scrub position into coarse second buckets so MediaMetadataRetriever
     * can serve fast cached thumbnails without thrashing decoding on every pixel moved.
     */
    fun quantizePreviewBucketSec(targetSec: Double, durationSec: Double): Long {
        val safeTarget = targetSec.coerceAtLeast(0.0)
        val stepSec = when {
            durationSec >= 1800.0 -> 3L
            durationSec >= 300.0 -> 2L
            else -> 1L
        }
        return (safeTarget / stepSec.toDouble()).roundToLong() * stepSec
    }

    /**
     * Formats signed relative scrub delta like "+00:15", "-01:05", or "+00:00".
     */
    fun formatScrubDeltaSec(deltaSec: Double): String {
        val rounded = deltaSec.roundToLong()
        val sign = if (rounded < 0L) "-" else "+"
        val absTotal = abs(rounded)
        val h = absTotal / 3600L
        val m = (absTotal % 3600L) / 60L
        val s = absTotal % 60L
        return if (h > 0L) {
            String.format(Locale.US, "%s%d:%02d:%02d", sign, h, m, s)
        } else {
            String.format(Locale.US, "%s%02d:%02d", sign, m, s)
        }
    }
}

/**
 * Pure JVM-testable decision helper tracking sources where Android's MediaMetadataRetriever
 * cannot decode frames (MPEG-TS 0x47 containers, `.ts`/`.flv`/`.vob` files, or prior MMR errors)
 * so both scrub preview extraction and cover thumbnail generation route cleanly to bundled `libffmpeg.so`.
 */
object MediaFrameFallbackDecision {
    private val failedRetrieverSources = ConcurrentHashMap.newKeySet<String>()
    private val FFMPEG_PREFERRED_EXTENSIONS = setOf("ts", "m2ts", "mts", "flv", "vob")

    fun isMpegTsHeader(bytes: ByteArray?, length: Int = bytes?.size ?: 0): Boolean {
        return MpvCodecProfile.isMpegTsSyncBytes(bytes, length)
    }

    fun shouldUseFfmpegFallback(source: String, headerBytes: ByteArray? = null): Boolean {
        if (source.isBlank()) return false
        if (failedRetrieverSources.contains(source)) return true
        if (isMpegTsHeader(headerBytes)) return true
        val ext = source.substringBefore('?').substringBefore('#')
            .substringAfterLast('.', "")
            .lowercase(Locale.US)
        return ext in FFMPEG_PREFERRED_EXTENSIONS
    }

    fun markRetrieverFailed(source: String) {
        if (source.isNotBlank()) {
            failedRetrieverSources.add(source)
        }
    }

    fun isMarkedFailed(source: String): Boolean = failedRetrieverSources.contains(source)

    fun clearForTest() {
        failedRetrieverSources.clear()
    }
}

/**
 * Memory-safe, throttled video frame thumbnail extractor for scrub preview cards.
 * Supports local paths (including Vault files), content:// URIs, bundled libffmpeg.so fallback
 * for MPEG-TS/uncommon codecs, and best-effort HTTP URLs.
 */
class VideoFramePreviewExtractor(private val context: Context) {

    companion object {
        private const val TAG = "VideoFramePreview"
        private const val PREVIEW_WIDTH = 320
        private const val PREVIEW_HEIGHT = 180
        private const val MAX_CACHED_FRAMES = 24
        private const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }

    private val lock = Any()
    private var retriever: MediaMetadataRetriever? = null
    private var boundSource: String? = null
    private var unsupportedForSource: Boolean = false
    private var headerCheckedForSource: Boolean = false
    private var preferFfmpegForSource: Boolean = false

    private val frameCache = object : LruCache<Long, Bitmap>(MAX_CACHED_FRAMES) {
        override fun sizeOf(key: Long, value: Bitmap): Int = 1
    }

    suspend fun getFrameAt(
        source: String?,
        positionSec: Double,
        durationSec: Double,
    ): Bitmap? {
        val cleanSource = source?.trim().orEmpty()
        if (cleanSource.isEmpty()) return null
        val bucketSec = ScrubPreviewMath.quantizePreviewBucketSec(positionSec, durationSec)

        return withContext(Dispatchers.IO) {
            synchronized(lock) {
                if (boundSource != cleanSource) {
                    resetRetrieverLocked()
                    boundSource = cleanSource
                    unsupportedForSource = false
                    headerCheckedForSource = false
                    preferFfmpegForSource = false
                }
                frameCache.get(bucketSec)?.takeIf { !it.isRecycled }?.let { return@withContext it }
                if (unsupportedForSource) return@withContext null

                val isHttp = cleanSource.startsWith("http://", ignoreCase = true) ||
                    cleanSource.startsWith("https://", ignoreCase = true)
                if (isHttp) {
                    val low = cleanSource.lowercase(Locale.US)
                    if (low.contains(".m3u8") || low.contains(".mpd")) {
                        unsupportedForSource = true
                        return@withContext null
                    }
                }

                if (!headerCheckedForSource) {
                    headerCheckedForSource = true
                    val headerBytes = if (!isHttp) peekLocalHeaderBytes(cleanSource) else null
                    preferFfmpegForSource = MediaFrameFallbackDecision.shouldUseFfmpegFallback(
                        source = cleanSource,
                        headerBytes = headerBytes,
                    )
                }

                if (preferFfmpegForSource && !isHttp) {
                    val ffFrame = extractFrameViaFfmpegLocked(cleanSource, bucketSec)
                    if (ffFrame != null && !ffFrame.isRecycled) {
                        frameCache.put(bucketSec, ffFrame)
                        return@withContext ffFrame
                    }
                    unsupportedForSource = true
                    return@withContext null
                }

                val mmr = ensureRetrieverLocked(cleanSource)
                if (mmr == null) {
                    if (!isHttp) {
                        MediaFrameFallbackDecision.markRetrieverFailed(cleanSource)
                        preferFfmpegForSource = true
                        val ffFrame = extractFrameViaFfmpegLocked(cleanSource, bucketSec)
                        if (ffFrame != null && !ffFrame.isRecycled) {
                            frameCache.put(bucketSec, ffFrame)
                            return@withContext ffFrame
                        }
                    }
                    unsupportedForSource = true
                    return@withContext null
                }

                val timeUs = (bucketSec * 1_000_000L).coerceAtLeast(0L)
                val frame = runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                        mmr.getScaledFrameAtTime(
                            timeUs,
                            MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                            PREVIEW_WIDTH,
                            PREVIEW_HEIGHT,
                        )
                    } else {
                        val raw = mmr.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        if (raw != null) {
                            val scaled = Bitmap.createScaledBitmap(raw, PREVIEW_WIDTH, PREVIEW_HEIGHT, true)
                            if (scaled !== raw) raw.recycle()
                            scaled
                        } else {
                            null
                        }
                    }
                }.onFailure { err ->
                    AppLogger.w(TAG, "Frame extraction failed at ${bucketSec}s: ${err.message}")
                }.getOrNull()

                if (frame != null && !frame.isRecycled) {
                    frameCache.put(bucketSec, frame)
                    frame
                } else if (!isHttp) {
                    MediaFrameFallbackDecision.markRetrieverFailed(cleanSource)
                    preferFfmpegForSource = true
                    runCatching { retriever?.release() }
                    retriever = null
                    val ffFrame = extractFrameViaFfmpegLocked(cleanSource, bucketSec)
                    if (ffFrame != null && !ffFrame.isRecycled) {
                        frameCache.put(bucketSec, ffFrame)
                        ffFrame
                    } else {
                        unsupportedForSource = true
                        null
                    }
                } else {
                    // Remote HLS/DASH streams often cannot seek via MediaMetadataRetriever;
                    // avoid repeated blocking network probes during a scrub session.
                    unsupportedForSource = true
                    null
                }
            }
        }
    }

    fun getCachedFrameNear(source: String?, positionSec: Double, durationSec: Double): Bitmap? {
        val cleanSource = source?.trim().orEmpty()
        if (cleanSource.isEmpty()) return null
        val bucketSec = ScrubPreviewMath.quantizePreviewBucketSec(positionSec, durationSec)
        synchronized(lock) {
            if (boundSource != cleanSource) return null
            return frameCache.get(bucketSec)?.takeIf { !it.isRecycled }
        }
    }

    private fun peekLocalHeaderBytes(source: String): ByteArray? {
        return runCatching {
            val stream = when {
                source.startsWith("content://", ignoreCase = true) ->
                    context.contentResolver.openInputStream(Uri.parse(source))
                source.startsWith("file://", ignoreCase = true) -> {
                    val path = Uri.parse(source).path ?: return@runCatching null
                    File(path).takeIf { it.exists() && it.isFile }?.inputStream()
                }
                else -> File(source).takeIf { it.exists() && it.isFile }?.inputStream()
            } ?: return@runCatching null
            val buf = ByteArray(512)
            stream.use { input ->
                var total = 0
                while (total < buf.size) {
                    val n = input.read(buf, total, buf.size - total)
                    if (n <= 0) break
                    total += n
                }
                if (total > 0) buf.copyOf(total) else null
            }
        }.getOrNull()
    }

    private fun resolveReadableLocalPath(source: String): String? {
        if (source.startsWith("file://", ignoreCase = true)) {
            val path = Uri.parse(source).path
            if (!path.isNullOrBlank() && File(path).let { it.exists() && it.canRead() }) return path
            return null
        }
        if (source.startsWith("content://", ignoreCase = true)) {
            val uri = Uri.parse(source)
            val dataPath = runCatching {
                context.contentResolver.query(
                    uri,
                    arrayOf(MediaStore.Video.Media.DATA),
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
            }.getOrNull()
            if (!dataPath.isNullOrBlank() && File(dataPath).let { it.exists() && it.canRead() }) {
                return dataPath
            }
            return null
        }
        return File(source).takeIf { it.exists() && it.canRead() }?.absolutePath
    }

    private fun extractFrameViaFfmpegLocked(source: String, bucketSec: Long): Bitmap? {
        val localPath = resolveReadableLocalPath(source) ?: return null
        val tempJpg = runCatching {
            File.createTempFile("scrub_preview_", ".jpg", context.cacheDir)
        }.getOrNull() ?: return null

        return try {
            val proc = StreamExtractor.startFfmpegProcess(
                context = context,
                args = listOf(
                    "-nostdin",
                    "-v", "error",
                    "-ss", bucketSec.coerceAtLeast(0L).toString(),
                    "-i", localPath,
                    "-frames:v", "1",
                    "-vf", "scale=$PREVIEW_WIDTH:-1",
                    "-q:v", "5",
                    "-y",
                    tempJpg.absolutePath,
                ),
            )
            try {
                // Drain output stream to avoid blocking the subprocess pipe
                runCatching { proc.inputStream.use { it.readBytes() } }
                val finished = proc.waitFor(6, TimeUnit.SECONDS)
                if (!finished) {
                    proc.destroyForcibly()
                    return null
                }
                if (tempJpg.exists() && tempJpg.length() > 0L) {
                    BitmapFactory.decodeFile(tempJpg.absolutePath)
                } else {
                    null
                }
            } finally {
                if (proc.isAlive) runCatching { proc.destroyForcibly() }
            }
        } catch (t: Throwable) {
            AppLogger.w(TAG, "libffmpeg scrub frame fallback failed at ${bucketSec}s: ${t.message}")
            null
        } finally {
            runCatching { tempJpg.delete() }
        }
    }

    private fun ensureRetrieverLocked(source: String): MediaMetadataRetriever? {
        retriever?.let { return it }
        // HLS playlists (.m3u8) and DASH manifests (.mpd) cannot be decoded directly by MediaMetadataRetriever
        val low = source.lowercase(Locale.US)
        if ((low.startsWith("http://") || low.startsWith("https://")) &&
            (low.contains(".m3u8") || low.contains(".mpd"))
        ) {
            return null
        }

        val mmr = MediaMetadataRetriever()
        val ok = runCatching {
            when {
                source.startsWith("content://", ignoreCase = true) -> {
                    mmr.setDataSource(context.applicationContext, Uri.parse(source))
                }
                source.startsWith("file://", ignoreCase = true) -> {
                    val path = Uri.parse(source).path
                    if (!path.isNullOrBlank()) {
                        mmr.setDataSource(path)
                    } else {
                        mmr.setDataSource(context.applicationContext, Uri.parse(source))
                    }
                }
                source.startsWith("http://", ignoreCase = true) ||
                    source.startsWith("https://", ignoreCase = true) -> {
                    mmr.setDataSource(source, mapOf("User-Agent" to DESKTOP_UA))
                }
                else -> {
                    val file = File(source)
                    if (!file.exists() || file.length() <= 0L) return@runCatching false
                    mmr.setDataSource(file.absolutePath)
                }
            }
            true
        }.onFailure { err ->
            AppLogger.w(TAG, "setDataSource failed for scrub preview (${source.take(64)}): ${err.message}")
        }.getOrDefault(false)

        return if (ok) {
            retriever = mmr
            mmr
        } else {
            runCatching { mmr.release() }
            null
        }
    }

    private fun resetRetrieverLocked() {
        frameCache.evictAll()
        runCatching { retriever?.release() }
        retriever = null
        boundSource = null
        unsupportedForSource = false
        headerCheckedForSource = false
        preferFfmpegForSource = false
    }

    fun release() {
        synchronized(lock) {
            resetRetrieverLocked()
        }
    }
}
