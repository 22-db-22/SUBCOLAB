package com.subcolab.android.util

import android.graphics.Bitmap
import android.util.LruCache
import com.subcolab.android.model.AudiobookEngineHelpers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Tiny bounded cache storing ONLY packed dominant tint ARGB ints sampled from
 * already-cached downsampled thumbnails inside [ImageBitmapCache] (never re-decodes full-res art).
 * Evicted on item delete (`purgeItemState`) and cleared on `onTrimMemory`.
 */
object CoverTintCache {
    private const val MAX_ENTRIES = 64
    private const val SAMPLE_SIDE_PX = 24

    private val cache: LruCache<String, Int> = LruCache(MAX_ENTRIES)

    fun get(coverPath: String?): Int? {
        val clean = coverPath?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return cache.get(clean)
    }

    suspend fun getOrSample(coverPath: String?): Int? {
        val clean = coverPath?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        cache.get(clean)?.let { return it }
        return withContext(Dispatchers.IO) {
            cache.get(clean)?.let { return@withContext it }
            val bmp = ImageBitmapCache.getCachedBitmap(clean, maxSizePx = 240)
                ?: ImageBitmapCache.loadBitmap(clean, maxSizePx = 240)
                ?: return@withContext null
            val argb = sampleBitmapTint(bmp)
            cache.put(clean, argb)
            argb
        }
    }

    private fun sampleBitmapTint(source: Bitmap): Int {
        return runCatching {
            val w = source.width.coerceAtLeast(1)
            val h = source.height.coerceAtLeast(1)
            val stepX = (w / SAMPLE_SIDE_PX).coerceAtLeast(1)
            val stepY = (h / SAMPLE_SIDE_PX).coerceAtLeast(1)
            val samples = IntArray(((w + stepX - 1) / stepX) * ((h + stepY - 1) / stepY))
            var idx = 0
            var y = 0
            while (y < h) {
                var x = 0
                while (x < w) {
                    if (idx < samples.size) {
                        samples[idx++] = source.getPixel(x, y)
                    }
                    x += stepX
                }
                y += stepY
            }
            AudiobookEngineHelpers.computeDominantTintArgb(
                if (idx == samples.size) samples else samples.copyOf(idx),
            )
        }.getOrDefault(0xFF2B2118.toInt())
    }

    fun evict(coverPath: String?) {
        val clean = coverPath?.trim()?.takeIf { it.isNotEmpty() } ?: return
        cache.remove(clean)
    }

    fun clear() {
        cache.evictAll()
    }
}
