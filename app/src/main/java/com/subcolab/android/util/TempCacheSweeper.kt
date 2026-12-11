package com.subcolab.android.util

import android.content.Context
import java.io.File

data class CacheSweepResult(
    val deletedFiles: Int = 0,
    val deletedDirs: Int = 0,
    val freedBytes: Long = 0L,
)

/**
 * Cleans up partial yt-dlp/ffmpeg files on cancellation/completion and sweeps orphaned
 * cacheDir temp artifacts older than 24 hours on app launch without ever touching
 * vaulted files (.subcolab_vault), shared_media, or saved settings.
 */
object TempCacheSweeper {

    private const val TAG = "TempCacheSweeper"
    const val DEFAULT_ORPHAN_AGE_MS = 24L * 60L * 60L * 1000L

    private val PROTECTED_ENTRY_NAMES = setOf(
        ".nomedia",
        ".subcolab_vault",
        "shared_media",
        ".subcolab_data",
        "subcolab_settings",
        "subcolab_settings.xml",
        "subcolab_vault_pin_encrypted",
        "subcolab_vault_pin_encrypted.xml",
        "subcolab_gemini_encrypted",
        "subcolab_gemini_encrypted.xml",
        "subcolab_colab_auth_encrypted",
        "subcolab_colab_auth_encrypted.xml",
        "shared_prefs",
        "youtubedl-android",
        "cookies.txt",
        "mpv_fonts",
    )

    private val FORMAT_INTERMEDIATE_REGEX = Regex("""^.+\.f\d{1,5}(\.[a-z0-9]{1,6})?$""", RegexOption.IGNORE_CASE)

    fun isProtectedEntryName(name: String): Boolean {
        val trimmed = name.trim()
        if (trimmed in PROTECTED_ENTRY_NAMES) return true
        val lower = trimmed.lowercase()
        return lower.startsWith("subcolab_settings") ||
            lower.startsWith("subcolab_vault_pin") ||
            lower.startsWith("subcolab_gemini_encrypted") ||
            lower.startsWith("subcolab_colab_auth")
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
        extraProtectedDirs: List<File> = emptyList(),
    ): CacheSweepResult {
        val protectedDirs = buildList {
            add(File(context.filesDir, ".subcolab_vault"))
            add(File(context.filesDir, ".subcolab_data"))
            add(File(context.filesDir, ".subcolab_data/shared_media"))
            add(File(context.filesDir, "shared_prefs"))
            addAll(extraProtectedDirs)
        }
        val result = sweepOrphanedDirectoryTree(
            rootCacheDir = context.cacheDir,
            nowMs = nowMs,
            maxAgeMs = maxAgeMs,
            protectedDirs = protectedDirs,
        )
        if (result.deletedFiles > 0 || result.deletedDirs > 0) {
            val kb = result.freedBytes / 1024L
            AppLogger.i(
                TAG,
                "Startup cacheDir sweep removed ${result.deletedFiles} files & ${result.deletedDirs} dirs (${kb} KB freed)",
            )
        }
        return result
    }

    /**
     * Pure JVM-testable directory tree sweep strictly confined within [rootCacheDir].
     * Never deletes `.nomedia`, vaulted files, `shared_media`, or saved settings directories.
     */
    fun sweepOrphanedDirectoryTree(
        rootCacheDir: File,
        nowMs: Long = System.currentTimeMillis(),
        maxAgeMs: Long = DEFAULT_ORPHAN_AGE_MS,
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

        fun sweepDir(dir: File, isRoot: Boolean) {
            val children = dir.listFiles() ?: return
            for (child in children) {
                if (isProtectedNode(child)) continue
                if (child.isDirectory) {
                    val dirModMs = child.lastModified()
                    sweepDir(child, isRoot = false)
                    val remaining = child.listFiles()?.filterNot { it.name == ".nomedia" }.orEmpty()
                    if (remaining.isEmpty() && isOrphanedCacheEntryEligible(child.name, dirModMs, nowMs, maxAgeMs)) {
                        runCatching { File(child, ".nomedia").delete() }
                        if (runCatching { child.delete() }.getOrDefault(false)) {
                            deletedDirs++
                        }
                    }
                } else if (child.isFile) {
                    if (isOrphanedCacheEntryEligible(child.name, child.lastModified(), nowMs, maxAgeMs)) {
                        val size = child.length().coerceAtLeast(0L)
                        if (runCatching { child.delete() }.getOrDefault(false)) {
                            deletedFiles++
                            freedBytes += size
                        }
                    }
                }
            }
            if (!isRoot) {
                // Keep directory handle check clean
            }
        }

        sweepDir(rootCanonical, isRoot = true)
        return CacheSweepResult(
            deletedFiles = deletedFiles,
            deletedDirs = deletedDirs,
            freedBytes = freedBytes,
        )
    }
}
