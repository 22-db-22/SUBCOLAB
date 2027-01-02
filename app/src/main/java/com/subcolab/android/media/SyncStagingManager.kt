package com.subcolab.android.media

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class StagedSyncChunk(
    val fileName: String,
    val offsetMs: Long,
    val durationMs: Long,
)

@Serializable
private data class StagedSyncManifest(
    val fingerprint: String = "",
    val createdAtMs: Long = 0L,
    val chunks: List<StagedSyncChunk> = emptyList(),
)

/**
 * Pure-JVM helper managing retryable encoded audio staging folders (`cacheDir/sync_staging_<id>/`).
 * - Preserves encoded `part_*.opus` / `ch_*.opus` chunks across transient Colab/network failures
 *   when the tiny `(itemId, fileSize, lastModified, encoder)` fingerprint still matches, saving
 *   4+ minutes of phone-side FFmpeg re-encoding on Retry.
 * - Deletes immediately on sync SUCCESS or explicit user Cancel.
 * - Automatically swept by [com.subcolab.android.util.TempCacheSweeper] after 24 hours.
 */
object SyncStagingManager {
    const val DIR_PREFIX = "sync_staging_"
    const val MANIFEST_FILE_NAME = "manifest.json"
    const val DEFAULT_MAX_AGE_MS = 24L * 60L * 60L * 1000L

    private val manifestJson = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun sanitizeId(itemId: String): String =
        itemId.replace(Regex("[^a-zA-Z0-9_]"), "_").take(32).ifBlank { "item" }

    fun stagingDirForItem(cacheDir: File, itemId: String): File =
        File(cacheDir, "$DIR_PREFIX${sanitizeId(itemId)}")

    fun buildFingerprint(
        itemId: String,
        fileSizeBytes: Long,
        lastModifiedMs: Long,
        encoderName: String,
        bitrate: String,
        extraTag: String = "",
    ): String = listOf(
        itemId.trim(),
        fileSizeBytes.coerceAtLeast(0L).toString(),
        lastModifiedMs.coerceAtLeast(0L).toString(),
        encoderName.trim(),
        bitrate.trim(),
        extraTag.trim(),
    ).joinToString("|")

    fun saveManifest(
        stagingDir: File,
        fingerprint: String,
        chunks: List<StagedSyncChunk>,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        stagingDir.mkdirs()
        val manifest = StagedSyncManifest(
            fingerprint = fingerprint,
            createdAtMs = nowMs,
            chunks = chunks,
        )
        File(stagingDir, MANIFEST_FILE_NAME).writeText(
            manifestJson.encodeToString(manifest),
            Charsets.UTF_8,
        )
    }

    /**
     * Returns verified reusable chunks when `manifest.json` matches [expectedFingerprint]
     * AND every referenced chunk file still exists and is non-empty; otherwise `null`.
     */
    fun loadReusableChunks(
        stagingDir: File,
        expectedFingerprint: String,
    ): List<StagedSyncChunk>? {
        if (!stagingDir.exists() || !stagingDir.isDirectory) return null
        val manifestFile = File(stagingDir, MANIFEST_FILE_NAME)
        if (!manifestFile.exists() || !manifestFile.isFile) return null
        return runCatching {
            val manifest = manifestJson.decodeFromString<StagedSyncManifest>(
                manifestFile.readText(Charsets.UTF_8),
            )
            if (manifest.fingerprint != expectedFingerprint) return@runCatching null
            if (manifest.chunks.isEmpty()) return@runCatching null
            val out = ArrayList<StagedSyncChunk>(manifest.chunks.size)
            for (chunk in manifest.chunks) {
                val name = chunk.fileName.trim()
                if (name.isEmpty() || name.contains('/') || name.contains('\\')) return@runCatching null
                val f = File(stagingDir, name)
                if (!f.exists() || !f.isFile || f.length() <= 0L) return@runCatching null
                out.add(
                    StagedSyncChunk(
                        fileName = name,
                        offsetMs = chunk.offsetMs.coerceAtLeast(0L),
                        durationMs = chunk.durationMs.coerceAtLeast(0L),
                    ),
                )
            }
            out
        }.getOrNull()
    }

    fun deleteStagingDir(stagingDir: File): Boolean =
        runCatching { !stagingDir.exists() || stagingDir.deleteRecursively() }.getOrDefault(false)

    fun sweepExpiredStagingDirs(
        cacheDir: File,
        nowMs: Long = System.currentTimeMillis(),
        maxAgeMs: Long = DEFAULT_MAX_AGE_MS,
    ): Int {
        if (!cacheDir.exists() || !cacheDir.isDirectory) return 0
        var deleted = 0
        cacheDir.listFiles { f -> f.isDirectory && f.name.startsWith(DIR_PREFIX) }?.forEach { dir ->
            val manifestFile = File(dir, MANIFEST_FILE_NAME)
            val refMs = if (manifestFile.exists()) manifestFile.lastModified() else dir.lastModified()
            if (refMs > 0L && (nowMs - refMs) >= maxAgeMs) {
                if (runCatching { dir.deleteRecursively() }.getOrDefault(false)) {
                    deleted++
                }
            }
        }
        return deleted
    }
}
