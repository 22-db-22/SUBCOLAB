package com.subcolab.android.util

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException

/**
 * Memory-bounded artwork & thumbnail cache for Compose [ImageBitmap] and Android [Bitmap].
 *
 * - Bounded by byte allocation (~10% of heap maxMemory, clamped between 8 MB and 28 MB).
 * - Decodes off the main thread with [BitmapFactory.Options.inSampleSize] downsampling.
 * - Deduplicates concurrent in-flight decodes for identical `(path, maxSizePx)` keys.
 * - Never calls `bitmap.recycle()` on evicted entries so Compose/Skia textures remain safe.
 */
object ImageBitmapCache {

    private data class CachedEntry(
        val bitmap: Bitmap,
        val imageBitmap: ImageBitmap,
        val byteCount: Int,
        val lastModifiedMs: Long,
        val lengthBytes: Long,
    )

    private val decodeScope: CoroutineScope by lazy {
        CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    private val maxCacheBytes: Int by lazy {
        computeBoundedCacheSizeBytes(Runtime.getRuntime().maxMemory())
    }

    private val lruCache: LruCache<String, CachedEntry> by lazy {
        object : LruCache<String, CachedEntry>(maxCacheBytes) {
            override fun sizeOf(key: String, value: CachedEntry): Int = value.byteCount
            // Intentionally do NOT call value.bitmap.recycle(): Compose ImageBitmap may still draw it.
        }
    }

    private val inFlight: ConcurrentHashMap<String, Deferred<CachedEntry?>> by lazy {
        ConcurrentHashMap<String, Deferred<CachedEntry?>>()
    }

    private fun buildKey(path: String, maxSizePx: Int): String = "$path@$maxSizePx"

    fun getCachedImageBitmap(path: String?, maxSizePx: Int = 240): ImageBitmap? {
        val clean = path?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return lruCache.get(buildKey(clean, maxSizePx))?.imageBitmap
    }

    fun getCachedBitmap(path: String?, maxSizePx: Int = 256): Bitmap? {
        val clean = path?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return lruCache.get(buildKey(clean, maxSizePx))?.bitmap
    }

    fun invalidate(path: String?) {
        val clean = path?.trim()?.takeIf { it.isNotEmpty() } ?: return
        val prefix = "$clean@"
        val snapshot = lruCache.snapshot().keys
        for (k in snapshot) {
            if (k.startsWith(prefix)) {
                lruCache.remove(k)
            }
        }
    }

    fun clear() {
        lruCache.evictAll()
    }

    fun trimToFraction(fraction: Float) {
        val clamped = fraction.coerceIn(0f, 1f)
        if (clamped <= 0f) {
            lruCache.evictAll()
            return
        }
        val targetBytes = (maxCacheBytes * clamped).toInt().coerceAtLeast(0)
        lruCache.trimToSize(targetBytes)
    }

    suspend fun loadImageBitmap(path: String?, maxSizePx: Int = 240): ImageBitmap? {
        return loadEntry(path, maxSizePx)?.imageBitmap
    }

    suspend fun loadBitmap(path: String?, maxSizePx: Int = 256): Bitmap? {
        return loadEntry(path, maxSizePx)?.bitmap
    }

    private suspend fun loadEntry(path: String?, maxSizePx: Int): CachedEntry? {
        val clean = path?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val targetMax = maxSizePx.coerceIn(48, 1024)
        val key = buildKey(clean, targetMax)
        lruCache.get(key)?.let { cached ->
            return cached
        }

        val existing = inFlight[key]
        if (existing != null) {
            return try {
                existing.await()
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            }
        }

        val createdDeferred = decodeScope.async {
            runCatching {
                val file = File(clean)
                if (!file.exists() || !file.isFile) return@runCatching null
                val mod = file.lastModified()
                val len = file.length()
                if (len <= 0L) return@runCatching null

                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.absolutePath, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

                val sample = calculateInSampleSize(bounds.outWidth, bounds.outHeight, targetMax)
                val decodeOpts = BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                val decoded = BitmapFactory.decodeFile(file.absolutePath, decodeOpts)
                    ?: return@runCatching null
                val bytes = decoded.allocationByteCount.coerceAtLeast(1)
                val entry = CachedEntry(
                    bitmap = decoded,
                    imageBitmap = decoded.asImageBitmap(),
                    byteCount = bytes,
                    lastModifiedMs = mod,
                    lengthBytes = len,
                )
                lruCache.put(key, entry)
                entry
            }.getOrNull()
        }

        val raced = inFlight.putIfAbsent(key, createdDeferred)
        val activeDeferred = if (raced == null) {
            createdDeferred.invokeOnCompletion { inFlight.remove(key, createdDeferred) }
            createdDeferred
        } else {
            createdDeferred.cancel()
            raced
        }

        return try {
            activeDeferred.await()
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }

    internal fun calculateInSampleSize(
        outWidth: Int,
        outHeight: Int,
        maxSizePx: Int,
    ): Int {
        if (outWidth <= 0 || outHeight <= 0 || maxSizePx <= 0) return 1
        var sample = 1
        while (outWidth / sample > maxSizePx * 2 || outHeight / sample > maxSizePx * 2) {
            sample *= 2
        }
        return sample.coerceAtLeast(1)
    }

    /**
     * Pure helper exposed for unit tests to verify cache byte ceiling calculation.
     */
    internal fun computeBoundedCacheSizeBytes(maxHeapBytes: Long): Int {
        return (maxHeapBytes / 10L)
            .coerceIn(8L * 1024L * 1024L, 28L * 1024L * 1024L)
            .toInt()
    }
}

@Composable
fun rememberCachedImageBitmap(
    path: String?,
    maxSizePx: Int = 240,
): ImageBitmap? {
    val cachedInitial = ImageBitmapCache.getCachedImageBitmap(path, maxSizePx)
    val state by produceState<ImageBitmap?>(
        initialValue = cachedInitial,
        key1 = path,
        key2 = maxSizePx,
    ) {
        value = if (!path.isNullOrBlank()) {
            ImageBitmapCache.loadImageBitmap(path, maxSizePx)
        } else {
            null
        }
    }
    return state
}
