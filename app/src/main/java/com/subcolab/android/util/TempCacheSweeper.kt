package com.subcolab.android.util

import android.content.Context
import com.subcolab.android.media.SyncStagingManager
import java.io.File

data class CacheSweepResult(
    val deletedFiles: Int = 0,
    val deletedDirs: Int = 0,
    val freedBytes: Long = 0L,
)

/**
 * Cleans up partial yt-dlp/ffmpeg files on cancellation/completion and sweeps orphaned
 * cacheDir / externalCacheDir temp artifacts + enforces a bounded cache ceiling on app launch
 * and idle cycles without ever touching user downloads, vault (.subcolab_vault), shared_media,
 * saved thumbnails (filesDir/thumbs), logs (.subcolab_logs), or AI/yt-dlp model directories.
 */
object TempCacheSweeper {

    private const val TAG = "TempCacheSweeper"
    const val DEFAULT_ORPHAN_AGE_MS = 24L * 60L * 60L * 1000L
    const val DEFAULT_WORK_DIR_ORPHAN_AGE_MS = 6L * 60L * 60L * 1000L
    const val DEFAULT_MAX_CACHE_BYTES = 128L * 1024L * 1024L

    private val PROTECTED_ENTRY_NAMES = setOf(
        ".nomedia",
        ".subcolab_vault",
        "shared_media",
        ".subcolab_data",
        ".subcolab_logs",
        "subcolab_settings",
        "subcolab_settings.xml",
        "subcolab_vault_pin_encrypted",
        "subcolab_vault_pin_encrypted.xml",
        "subcolab_gemini_encrypted",
        "subcolab_gemini_encrypted.xml",
        "subcolab_colab_auth_encrypted",
        "subcolab_colab_auth_encrypted.xml",
        "shared_prefs",
        "datastore",
        "youtubedl-android",
        "whisper_models",
        "models",
        "model_cache",
        "hf_cache",
        "huggingface",
        "thumbs",
        "audio_art_cache",
        "audiobook_sync",
        "cookies.txt",
        "yt_cookies.txt",
        "mpv_fonts",
    )

    private val TEMP_WORK_DIR_PREFIXES = listOf(
        "dl_mp4_",
        "relay_",
        "chunks_",
        "direct_",
        "pack_audio_",
        "resume_",
        "redl_mp4_",
        "local_audio_",
        "retrans_",
        "extract_audio_",
        "gemini_work_",
        "whisper_lyrics_",
        "retag_",
        "relay_fallback_",
        "scrub_preview_",
        "ffmpeg_edit_",
        "batch_dl_",
    )

    private val FORMAT_INTERMEDIATE_REGEX = Regex("""^.+\.f\d{1,5}(\.[a-z0-9]{1,6})?$""", RegexOption.IGNORE_CASE)

    fun isProtectedEntryName(name: String): Boolean {
        val trimmed = name.trim()
        if (trimmed in PROTECTED_ENTRY_NAMES) return true
        val lower = trimmed.lowercase()
        return lower.startsWith("subcolab_settings") ||
            lower.startsWith("subcolab_vault_pin") ||
            lower.startsWith("subcolab_gemini_encrypted") ||
            lower.startsWith("subcolab_colab_auth") ||
            lower == "youtubedl-android" ||
            lower.contains("whisper_model")
    }

    fun isTempWorkEntryName(name: String): Boolean {
        val lower = name.trim().lowercase()
        return TEMP_WORK_DIR_PREFIXES.any { lower.startsWith(it) }
    }

    fun isSyncStagingEntryName(name: String): Boolean {
        return name.trim().startsWith(SyncStagingManager.DIR_PREFIX)
    }

    fun isCanonicalPathInside(parentDir: File, candidate: File): Boolean {
        val parentPath = runCatching { parentDir.canonicalFile.toPath() }.getOrNull() ?: return false
        val childPath = runCatching { candidate.canonicalFile.toPath() }.getOrNull() ?: return false
        return childPath.startsWith(parentPath)
    }

    fun isYtDlpOrTempPartialName(fileName: String, stemPrefix: String? = null): Boolean {
        val lower = fileName.lowercase()
        val matchesGenericPartial = lower.endsWith(".part") ||
            lower.endsWith(".ytdl") ||
            lower.endsWith(".aria2") ||
            lower.endsWith(".tmp") ||
            lower.contains(".part-") ||
            FORMAT_INTERMEDIATE_REGEX.matches(lower) ||
            lower.contains(".temp.")
        if (!stemPrefix.isNullOrBlank()) {
            val stemLower = stemPrefix.lowercase()
            if (lower.startsWith("$stemLower.") && matchesGenericPartial) return true
            if (lower.startsWith("${stemLower}_concat") && lower.endsWith(".txt")) return true
            return false
        }
        return matchesGenericPartial
    }

    fun isOrphanedCacheEntryEligible(
        entryName: String,
        lastModifiedMs: Long,
        nowMs: Long,
        maxAgeMs: Long = DEFAULT_ORPHAN_AGE_MS,
    ): Boolean {
        if (isProtectedEntryName(entryName)) return false
        if (lastModifiedMs <= 0L) return false
        return (nowMs - lastModifiedMs) >= maxAgeMs
    }

    /**
     * Deletes any sibling partial `.part` / `.ytdl` / `.fXXX.*` / `.temp.*` / `.aria2` files
     * produced by yt-dlp or ffmpeg beside [targetFile]. Optionally removes [targetFile] itself.
     */
    fun cleanupPartialDownloadSiblings(
        targetFile: File,
        deleteTargetToo: Boolean = false,
    ): Int {
        var deleted = 0
        val parent = targetFile.parentFile
        val stem = targetFile.nameWithoutExtension
        val fullName = targetFile.name
        if (deleteTargetToo && targetFile.exists()) {
            if (runCatching { targetFile.delete() }.getOrDefault(false)) deleted++
        }
        if (parent != null && parent.isDirectory) {
            parent.listFiles()?.forEach { sibling ->
                if (sibling.isFile &&
                    !isProtectedEntryName(sibling.name) &&
                    (
                        isYtDlpOrTempPartialName(sibling.name, stem) ||
                            sibling.name.startsWith("$fullName.") ||
                            sibling.name.startsWith("${stem}.part")
                        )
                ) {
                    if (runCatching { sibling.delete() }.getOrDefault(false)) deleted++
                }
            }
        }
        return deleted
    }

    /**
     * Deletes only `.aria2` control sidecars near [targetFile] while preserving `.part` / partial
     * payload bytes so native `yt-dlp --continue` can step down and resume without losing progress.
     */
    fun cleanupAria2ControlOnly(targetFile: File): Int {
        var deleted = 0
        val parent = targetFile.parentFile ?: return 0
        if (!parent.isDirectory) return 0
        val stem = targetFile.nameWithoutExtension
        val fullName = targetFile.name
        parent.listFiles()?.forEach { sibling ->
            if (sibling.isFile && sibling.name.endsWith(".aria2", ignoreCase = true)) {
                val matchesTarget = sibling.name.startsWith(fullName, ignoreCase = true) ||
                    (stem.isNotBlank() && sibling.name.startsWith(stem, ignoreCase = true))
                if (matchesTarget && runCatching { sibling.delete() }.getOrDefault(false)) {
                    deleted++
                }
            }
        }
        return deleted
    }

    fun findResumablePartBytes(targetFile: File): Long {
        val directPart = File("${targetFile.absolutePath}.part")
        if (directPart.exists() && directPart.isFile && directPart.length() > 0L) {
            return directPart.length()
        }
        val parent = targetFile.parentFile ?: return 0L
        if (!parent.isDirectory) return 0L
        val stem = targetFile.nameWithoutExtension
        val fullName = targetFile.name
        return parent.listFiles()?.filter { sibling ->
            sibling.isFile &&
                (sibling.name.equals("$fullName.part", ignoreCase = true) ||
                    (stem.isNotBlank() && sibling.name.startsWith("$stem.", ignoreCase = true) && sibling.name.endsWith(".part", ignoreCase = true)))
        }?.sumOf { it.length().coerceAtLeast(0L) } ?: 0L
    }

    /**
     * Deletes orphaned temporary files in [dir] (typically `yt-dlp` audio download workDir)
     * matching known prefixes or `.part`/`.ytdl`/`.temp`/`.aria2` markers.
     */
    fun cleanupDownloadWorkDirPartials(
        dir: File,
        prefixes: List<String> = emptyList(),
    ): Int {
        if (!dir.exists() || !dir.isDirectory) return 0
        var deleted = 0
        dir.listFiles()?.forEach { child ->
            if (child.isFile && !isProtectedEntryName(child.name)) {
                val matchesPrefix = prefixes.any { prefix -> child.name.startsWith(prefix) }
                if (matchesPrefix || isYtDlpOrTempPartialName(child.name)) {
                    if (runCatching { child.delete() }.getOrDefault(false)) deleted++
                }
            }
        }
        return deleted
    }

    fun sweepOrphanedCacheFiles(
        context: Context,
        nowMs: Long = System.currentTimeMillis(),
        maxAgeMs: Long = DEFAULT_ORPHAN_AGE_MS,
        tempWorkDirMaxAgeMs: Long = DEFAULT_WORK_DIR_ORPHAN_AGE_MS,
        maxTotalCacheBytes: Long = DEFAULT_MAX_CACHE_BYTES,
        extraProtectedDirs: List<File> = emptyList(),
    ): CacheSweepResult {
        val protectedDirs = buildList {
            add(File(context.filesDir, ".subcolab_vault"))
            add(File(context.filesDir, ".subcolab_data"))
            add(File(context.filesDir, ".subcolab_data/shared_media"))
            add(File(context.filesDir, ".subcolab_logs"))
            add(File(context.filesDir, "shared_prefs"))
            add(File(context.filesDir, "datastore"))
            add(File(context.filesDir, "thumbs"))
            add(File(context.filesDir, "youtubedl-android"))
            add(File(context.filesDir, "mpv_fonts"))
            add(File(context.filesDir, "whisper_models"))
            add(File(context.filesDir, "models"))
            add(File(context.filesDir, "audiobook_sync"))
            addAll(extraProtectedDirs)
        }
        val internalResult = sweepOrphanedDirectoryTree(
            rootCacheDir = context.cacheDir,
            nowMs = nowMs,
            maxAgeMs = maxAgeMs,
            tempWorkDirMaxAgeMs = tempWorkDirMaxAgeMs,
            maxTotalBytes = maxTotalCacheBytes,
            protectedDirs = protectedDirs,
        )
        val externalCache = runCatching { context.externalCacheDir }.getOrNull()
        val externalResult = if (externalCache != null && externalCache.absolutePath != context.cacheDir.absolutePath) {
            sweepOrphanedDirectoryTree(
                rootCacheDir = externalCache,
                nowMs = nowMs,
                maxAgeMs = maxAgeMs,
                tempWorkDirMaxAgeMs = tempWorkDirMaxAgeMs,
                maxTotalBytes = maxTotalCacheBytes / 2L,
                protectedDirs = protectedDirs,
            )
        } else {
            CacheSweepResult()
        }

        val totalFiles = internalResult.deletedFiles + externalResult.deletedFiles
        val totalDirs = internalResult.deletedDirs + externalResult.deletedDirs
        val totalBytes = internalResult.freedBytes + externalResult.freedBytes
        val combined = CacheSweepResult(totalFiles, totalDirs, totalBytes)
        if (totalFiles > 0 || totalDirs > 0) {
            val kb = totalBytes / 1024L
            AppLogger.i(
                TAG,
                "Cache sweep removed $totalFiles files & $totalDirs dirs (${kb} KB freed)",
            )
        }
        return combined
    }

    /**
     * Pure JVM-testable directory tree sweep strictly confined within [rootCacheDir].
     * Enforces age thresholds (including faster cleanup for orphaned temp workDirs) AND a byte ceiling
     * while never touching protected folders (`youtubedl-android`, `.subcolab_vault`, `shared_media`,
     * `thumbs`, `.subcolab_logs`, `whisper_models`, `models`, saved settings, or active job dirs).
     */
    fun sweepOrphanedDirectoryTree(
        rootCacheDir: File,
        nowMs: Long = System.currentTimeMillis(),
        maxAgeMs: Long = DEFAULT_ORPHAN_AGE_MS,
        tempWorkDirMaxAgeMs: Long = DEFAULT_WORK_DIR_ORPHAN_AGE_MS,
        maxTotalBytes: Long = DEFAULT_MAX_CACHE_BYTES,
        protectedDirs: List<File> = emptyList(),
    ): CacheSweepResult {
        if (!rootCacheDir.exists() || !rootCacheDir.isDirectory) return CacheSweepResult()
        val rootCanonical = runCatching { rootCacheDir.canonicalFile }.getOrNull() ?: return CacheSweepResult()
        val protectedCanonicals = protectedDirs.mapNotNull { runCatching { it.canonicalFile.toPath() }.getOrNull() }

        var deletedFiles = 0
        var deletedDirs = 0
        var freedBytes = 0L

        fun isProtectedNode(node: File): Boolean {
            if (isProtectedEntryName(node.name)) return true
            if (!isCanonicalPathInside(rootCanonical, node)) return true
            val nodePath = runCatching { node.canonicalFile.toPath() }.getOrNull() ?: return true
            return protectedCanonicals.any { prot ->
                nodePath == prot || nodePath.startsWith(prot) || prot.startsWith(nodePath)
            }
        }

        fun deleteTreeCounting(target: File) {
            if (!target.exists()) return
            if (target.isDirectory) {
                target.listFiles()?.forEach { deleteTreeCounting(it) }
                if (runCatching { target.delete() }.getOrDefault(false)) {
                    deletedDirs++
                }
            } else if (target.isFile) {
                val size = target.length().coerceAtLeast(0L)
                if (runCatching { target.delete() }.getOrDefault(false)) {
                    deletedFiles++
                    freedBytes += size
                }
            }
        }

        fun sweepDir(dir: File, inTempWorkSubtree: Boolean) {
            val children = dir.listFiles() ?: return
            for (child in children) {
                if (isProtectedNode(child)) continue
                // Retryable sync staging dirs use the full 24h orphan TTL (not the 6h temp workDir TTL)
                // and are evaluated atomically against manifest.json mtime so active retries stay intact.
                if (child.isDirectory && isSyncStagingEntryName(child.name)) {
                    val manifestFile = File(child, SyncStagingManager.MANIFEST_FILE_NAME)
                    val refModMs = if (manifestFile.exists()) manifestFile.lastModified() else child.lastModified()
                    if (isOrphanedCacheEntryEligible(child.name, refModMs, nowMs, maxAgeMs)) {
                        deleteTreeCounting(child)
                    }
                    continue
                }
                val effectiveWorkTemp = inTempWorkSubtree || isTempWorkEntryName(child.name)
                val ageLimit = if (effectiveWorkTemp) minOf(maxAgeMs, tempWorkDirMaxAgeMs) else maxAgeMs
                if (child.isDirectory) {
                    val dirModMs = child.lastModified()
                    sweepDir(child, inTempWorkSubtree = effectiveWorkTemp)
                    val remaining = child.listFiles()?.filterNot { it.name == ".nomedia" }.orEmpty()
                    if (remaining.isEmpty() && isOrphanedCacheEntryEligible(child.name, dirModMs, nowMs, ageLimit)) {
                        runCatching { File(child, ".nomedia").delete() }
                        if (runCatching { child.delete() }.getOrDefault(false)) {
                            deletedDirs++
                        }
                    }
                } else if (child.isFile) {
                    if (isOrphanedCacheEntryEligible(child.name, child.lastModified(), nowMs, ageLimit)) {
                        val size = child.length().coerceAtLeast(0L)
                        if (runCatching { child.delete() }.getOrDefault(false)) {
                            deletedFiles++
                            freedBytes += size
                        }
                    }
                }
            }
        }

        sweepDir(rootCanonical, inTempWorkSubtree = false)

        // Enforce cache byte cap by evicting oldest remaining non-protected files if still oversized
        if (maxTotalBytes > 0L) {
            val remainingFiles = ArrayList<File>()
            fun collectEvictable(dir: File) {
                val children = dir.listFiles() ?: return
                for (child in children) {
                    if (isProtectedNode(child)) continue
                    if (child.isDirectory) {
                        collectEvictable(child)
                    } else if (child.isFile) {
                        remainingFiles.add(child)
                    }
                }
            }
            collectEvictable(rootCanonical)
            var currentBytes = remainingFiles.sumOf { it.length().coerceAtLeast(0L) }
            if (currentBytes > maxTotalBytes) {
                remainingFiles.sortBy { it.lastModified() }
                for (candidate in remainingFiles) {
                    if (currentBytes <= maxTotalBytes) break
                    val size = candidate.length().coerceAtLeast(0L)
                    if (runCatching { candidate.delete() }.getOrDefault(false)) {
                        currentBytes = (currentBytes - size).coerceAtLeast(0L)
                        deletedFiles++
                        freedBytes += size
                    }
                }
            }
        }

        return CacheSweepResult(
            deletedFiles = deletedFiles,
            deletedDirs = deletedDirs,
            freedBytes = freedBytes,
        )
    }

    data class OrphanMediaAuditResult(
        val scannedFiles: Int = 0,
        val protectedFiles: Int = 0,
        val soleCopiesKept: Int = 0,
        val deletedOrphans: Int = 0,
        val freedBytes: Long = 0L,
    )

    /**
     * One-shot safe audit/cleanup for stray internal media copies in `shared_media`.
     * Strictly NEVER deletes:
     * - Anything inside Hidden Vault
     * - Anything referenced by active downloads, FFmpeg jobs, sync tasks, or saved library packs
     * - Any sole copy (only deletes when [hasExternalOriginal] explicitly confirms an external copy exists!)
     */
    fun auditAndCleanOrphanSharedMediaCopies(
        sharedMediaDir: File,
        protectedAbsolutePaths: Set<String>,
        hasExternalOriginal: (File) -> Boolean = { false },
    ): OrphanMediaAuditResult {
        if (!sharedMediaDir.exists() || !sharedMediaDir.isDirectory) return OrphanMediaAuditResult()
        val normalizedProtected = protectedAbsolutePaths.mapNotNull { path ->
            runCatching { File(path).canonicalPath }.getOrNull() ?: path.trim().takeIf { it.isNotEmpty() }
        }.toSet()
        var scanned = 0
        var protectedCount = 0
        var soleKept = 0
        var deleted = 0
        var freed = 0L

        val files = sharedMediaDir.listFiles()?.filter { it.isFile && it.name != ".nomedia" }.orEmpty()
        for (file in files) {
            scanned++
            val canonical = runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)
            val isVault = canonical.contains(".subcolab_vault")
            val isProtected = isVault || canonical in normalizedProtected || file.absolutePath in protectedAbsolutePaths
            if (isProtected) {
                protectedCount++
                continue
            }
            val verifiedExternalExists = runCatching { hasExternalOriginal(file) }.getOrDefault(false)
            if (!verifiedExternalExists) {
                soleKept++
                continue
            }
            val size = file.length().coerceAtLeast(0L)
            if (runCatching { file.delete() }.getOrDefault(false)) {
                deleted++
                freed += size
            }
        }
        return OrphanMediaAuditResult(
            scannedFiles = scanned,
            protectedFiles = protectedCount,
            soleCopiesKept = soleKept,
            deletedOrphans = deleted,
            freedBytes = freed,
        )
    }
}
