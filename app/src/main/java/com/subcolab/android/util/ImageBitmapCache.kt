package com.subcolab.android.util

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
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
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.cancellation.CancellationException

/**
 * Memory- and disk-bounded artwork & thumbnail cache for Compose [ImageBitmap] and Android [Bitmap].
 *
 * - Memory: bounded by byte allocation (~10% of heap maxMemory, clamped between 8 MB and 28 MB).
 * - Disk: optional `cacheDir/thumbs` downsampled WebP/JPEG cache capped at 25 MB with oldest-first eviction,
 *   keyed by `(path, lastModifiedMs, targetMaxPx)`.
 * - Privacy: strictly excludes any path inside `Hidden Vault` (`excludedDiskRoots` or `hidden_vault`).
 * - Concurrency: limits simultaneous bitmap decodes to `2` off the main thread.
 * - Never calls `bitmap.recycle()` on evicted entries so Compose/Skia textures remain safe.
 */
object ImageBitmapCache {

    const val MAX_DISK_CACHE_BYTES: Long = 25L * 1024L * 1024L
    const val MAX_DISK_THUMB_PX: Int = 240
    const val MAX_CONCURRENT_DECODES: Int = 2
    private const val DISK_CACHE_SUBDIR = "thumbs"
    private const val DISK_THUMB_QUALITY = 80

    private data class DiskCacheConfig(
        val dir: File,
        val excludedRoots: List<File>,
    )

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

    private val decodeSemaphore: Semaphore by lazy {
        Semaphore(MAX_CONCURRENT_DECODES)
    }

    private val diskConfigRef = AtomicReference<DiskCacheConfig?>(null)
    private val diskEvictLock = Any()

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

    /**
     * Registers `cacheDir/thumbs` for persistent thumbnail caching without performing startup I/O.
     * Any path beneath [excludedRoots] (e.g., `hiddenVaultManager.vaultRootDir`) is strictly excluded.
     */
    fun configureDiskCache(
        cacheDir: File,
        excludedRoots: List<File> = emptyList(),
    ) {
        diskConfigRef.set(
            DiskCacheConfig(
                dir = File(cacheDir, DISK_CACHE_SUBDIR),
                excludedRoots = excludedRoots,
            ),
        )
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

    /**
     * Evicts all in-memory LRU entries for [path] AND deletes matching disk thumbnails in
     * `cacheDir/thumbs` without scanning unrelated media or touching Vault files.
     */
    fun invalidateWithDisk(path: String?, knownLastModifiedMs: Long? = null) {
        val clean = path?.trim()?.takeIf { it.isNotEmpty() } ?: return
        val prefix = "$clean@"
        val capturedModTimes = LinkedHashSet<Long>()
        knownLastModifiedMs?.takeIf { it > 0L }?.let { capturedModTimes.add(it) }
        val snapshot = lruCache.snapshot()
        for ((k, entry) in snapshot) {
            if (k.startsWith(prefix)) {
                if (entry.lastModifiedMs > 0L) capturedModTimes.add(entry.lastModifiedMs)
                lruCache.remove(k)
            }
        }
        val cfg = diskConfigRef.get() ?: return
        if (!cfg.dir.exists() || !cfg.dir.isDirectory) return
        val canonicalPath = runCatching { File(clean).canonicalPath }.getOrElse { clean }
        val fileMod = runCatching { File(clean).takeIf { it.exists() }?.lastModified() ?: 0L }.getOrDefault(0L)
        if (fileMod > 0L) capturedModTimes.add(fileMod)
        if (capturedModTimes.isEmpty()) return
        val candidateSizes = intArrayOf(MAX_DISK_THUMB_PX, 128, 160, 180, 200, 256)
        runCatching {
            for (mod in capturedModTimes) {
                for (sz in candidateSizes) {
                    val key = buildDiskCacheKey(canonicalPath, mod, sz)
                    val diskFile = File(cfg.dir, "$key.webp")
                    if (diskFile.exists()) diskFile.delete()
                }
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
            decodeSemaphore.withPermit {
                runCatching {
                    val file = File(clean)
                    if (!file.exists() || !file.isFile) return@runCatching null
                    val mod = file.lastModified()
                    val len = file.length()
                    if (len <= 0L) return@runCatching null

                    val cfg = diskConfigRef.get()
                    val allowDiskCache = cfg != null &&
                        targetMax <= MAX_DISK_THUMB_PX &&
                        !isExcludedFromDiskCache(file.absolutePath, cfg.excludedRoots)
                    val diskThumbFile = if (allowDiskCache && cfg != null) {
                        File(cfg.dir, "${buildDiskCacheKey(file.absolutePath, mod, targetMax)}.webp")
                    } else {
                        null
                    }

                    // 1) Fast hit from bounded disk cache (never used for Hidden Vault items).
                    if (diskThumbFile != null && diskThumbFile.exists() && diskThumbFile.length() > 0L) {
                        val diskDecoded = BitmapFactory.decodeFile(diskThumbFile.absolutePath)
                        if (diskDecoded != null) {
                            runCatching { diskThumbFile.setLastModified(System.currentTimeMillis()) }
                            val entry = CachedEntry(
                                bitmap = diskDecoded,
                                imageBitmap = diskDecoded.asImageBitmap(),
                                byteCount = diskDecoded.allocationByteCount.coerceAtLeast(1),
                                lastModifiedMs = mod,
                                lengthBytes = len,
                            )
                            lruCache.put(key, entry)
                            return@runCatching entry
                        }
                    }

                    // 2) Downsampled decode from source file.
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

                    // 3) Persist compact thumbnail to cacheDir/thumbs if allowed and enforce 25 MB cap.
                    if (diskThumbFile != null && cfg != null) {
                        writeDiskThumbnailBounded(cfg.dir, diskThumbFile, decoded)
                    }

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

    private fun writeDiskThumbnailBounded(
        cacheDir: File,
        targetFile: File,
        bitmap: Bitmap,
    ) {
        runCatching {
            if (!cacheDir.exists()) {
                cacheDir.mkdirs()
                runCatching { File(cacheDir, ".nomedia").createNewFile() }
            }
            val tmpFile = File(cacheDir, "${targetFile.name}.tmp")
            val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Bitmap.CompressFormat.WEBP_LOSSY
            } else {
                @Suppress("DEPRECATION")
                Bitmap.CompressFormat.WEBP
            }
            FileOutputStream(tmpFile).use { out ->
                bitmap.compress(format, DISK_THUMB_QUALITY, out)
                out.flush()
            }
            if (!tmpFile.renameTo(targetFile)) {
                tmpFile.copyTo(targetFile, overwrite = true)
                tmpFile.delete()
            }
            evictOldestIfNeeded(cacheDir, MAX_DISK_CACHE_BYTES)
        }
    }

    private fun evictOldestIfNeeded(cacheDir: File, maxBytes: Long) {
        synchronized(diskEvictLock) {
            val files = cacheDir.listFiles()?.filter { it.isFile && it.name != ".nomedia" } ?: return
            var total = files.sumOf { it.length() }
            if (total <= maxBytes) return
            val sortedOldestFirst = files.sortedBy { it.lastModified() }
            for (f in sortedOldestFirst) {
                if (total <= maxBytes) break
                val sz = f.length()
                if (runCatching { f.delete() }.getOrDefault(false)) {
                    total -= sz
                }
            }
        }
    }

    /**
     * Pure JVM-testable guard ensuring Hidden Vault media is never written to disk thumbnail cache.
     */
    internal fun isExcludedFromDiskCache(
        candidatePath: String,
        excludedRoots: List<File>,
    ): Boolean {
        val trimmed = candidatePath.trim()
        if (trimmed.isEmpty()) return true
        val lowerNormalized = trimmed.replace('\\', '/').lowercase()
        if (lowerNormalized.contains("/hidden_vault/") || lowerNormalized.endsWith("/hidden_vault")) {
            return true
        }
        val candidateCanonical = runCatching { File(trimmed).canonicalPath }.getOrElse { trimmed }
        for (root in excludedRoots) {
            val rootCanonical = runCatching { root.canonicalPath }.getOrElse { root.path }
            if (rootCanonical.isNotBlank() &&
                (candidateCanonical == rootCanonical || candidateCanonical.startsWith("$rootCanonical${File.separator}"))
            ) {
                return true
            }
        }
        return false
    }

    internal fun buildDiskCacheKey(
        path: String,
        lastModifiedMs: Long,
        maxSizePx: Int,
    ): String {
        val md = MessageDigest.getInstance("SHA-256")
        val raw = "$path|$lastModifiedMs|$maxSizePx"
        return md.digest(raw.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }.take(32)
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
