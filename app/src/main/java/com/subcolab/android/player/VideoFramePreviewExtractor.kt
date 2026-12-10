package com.subcolab.android.player

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import com.subcolab.android.util.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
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
 * Memory-safe, throttled video frame thumbnail extractor for scrub preview cards.
 * Supports local paths (including Vault files), content:// URIs, and best-effort HTTP URLs.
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
                }
                frameCache.get(bucketSec)?.takeIf { !it.isRecycled }?.let { return@withContext it }
                if (unsupportedForSource) return@withContext null

                val mmr = ensureRetrieverLocked(cleanSource) ?: run {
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
                } else {
                    if (cleanSource.startsWith("http://", ignoreCase = true) ||
                        cleanSource.startsWith("https://", ignoreCase = true)
                    ) {
                        // Remote HLS/DASH streams often cannot seek via MediaMetadataRetriever;
                        // avoid repeated blocking network probes during a scrub session.
                        unsupportedForSource = true
                    }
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
    }

    fun release() {
        synchronized(lock) {
            resetRetrieverLocked()
        }
    }
}
