package com.subcolab.android.vault

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.webkit.MimeTypeMap
import com.subcolab.android.data.AppPrivateStateStore
import com.subcolab.android.model.SavedPack
import com.subcolab.android.util.AppLogger
import com.subcolab.android.util.MediaStoreSaver
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

sealed interface VaultOriginalDeleteResult {
    data object Deleted : VaultOriginalDeleteResult
    data class NeedsSystemDeletePermission(val mediaStoreUris: List<Uri>) : VaultOriginalDeleteResult
    data class PartialOrSkipped(val note: String) : VaultOriginalDeleteResult
}

data class VaultHideOutcome(
    val vaultId: String,
    val vaultVideoPath: String,
    val vaultSubtitlePaths: Map<String, String>,
    val originalPublicUri: String?,
    val originalDisplayName: String,
    val originalMimeType: String?,
    val deleteResult: VaultOriginalDeleteResult,
)

data class VaultRestoreOutcome(
    val restoredVideoUri: String?,
    val restoredVideoDisplayPath: String?,
    val restoredEnSrtUri: String?,
    val restoredEnSrtDisplayPath: String?,
    val restoredOrigSrtUri: String?,
    val restoredOrigSrtDisplayPath: String?,
)

/**
 * Pure path-safety and filename sanitization helpers for the Hidden Video Vault.
 */
object VaultPathSecurity {
    private val SUBTITLE_EXTS = setOf("srt", "ass", "vtt", "lrc")

    fun sanitizeVaultId(rawId: String): String {
        val cleaned = rawId.trim().replace(Regex("[^A-Za-z0-9_-]"), "_").trim('_')
        return cleaned.take(64).ifBlank { "vault_${UUID.randomUUID().toString().take(8)}" }
    }

    fun sanitizeVaultFileName(rawName: String, fallbackName: String = "video.mp4"): String {
        val baseOnly = rawName.substringAfterLast('/').substringAfterLast('\\').trim()
        val stripped = baseOnly
            .replace("..", "_")
            .replace(Regex("[/\\\\:*?\"<>|\\x00-\\x1F]+"), "_")
            .replace(Regex("\\s+"), "_")
            .trim('.', '_')
        return stripped.take(120).ifBlank { fallbackName }
    }

    fun isSubtitleFileName(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").trim().lowercase()
        return ext in SUBTITLE_EXTS
    }

    fun isPathStrictlyConfined(rootDir: File, target: File): Boolean {
        return runCatching {
            val rootPath = rootDir.canonicalFile.toPath()
            val targetPath = target.canonicalFile.toPath()
            targetPath != rootPath && targetPath.startsWith(rootPath)
        }.getOrDefault(false)
    }
}

/**
 * Manages app-private Hidden Video Vault storage inside `context.filesDir/.subcolab_vault/<vaultId>/`,
 * in-memory lock/unlock state (auto-locked on cold start & backgrounding), atomic Hide,
 * and Unhide (Restore) back to public Movies/SUBCOLAB & Downloads/SUBCOLAB.
 */
class HiddenVaultManager(
    private val context: Context,
    val pinStore: VaultPinStore,
) {
    companion object {
        private const val TAG = "HiddenVaultManager"
        private const val VAULT_ROOT_DIR_NAME = ".subcolab_vault"
    }

    // In-memory ONLY — always starts locked on cold launch and auto-relocks on app background.
    private val _isVaultUnlocked = MutableStateFlow(false)
    val isVaultUnlocked: StateFlow<Boolean> = _isVaultUnlocked.asStateFlow()

    private val deletePromptActive = AtomicBoolean(false)

    val vaultRootDir: File by lazy {
        File(context.filesDir, VAULT_ROOT_DIR_NAME).apply {
            mkdirs()
            AppPrivateStateStore.ensureNomedia(this)
        }
    }

    fun isDeletePromptActive(): Boolean = deletePromptActive.get()

    fun setDeletePromptActive(active: Boolean) {
        deletePromptActive.set(active)
    }

    fun hasCustomPin(): Boolean = pinStore.hasCustomPin()

    fun unlockWithPin(pin: String): Boolean {
        val ok = pinStore.verifyPin(pin)
        if (ok) {
            _isVaultUnlocked.value = true
            AppLogger.i(TAG, "Hidden Video Vault unlocked in memory")
        }
        return ok
    }

    fun setupPinAndUnlock(newPin: String): Boolean {
        val ok = pinStore.setPin(newPin)
        if (ok) {
            _isVaultUnlocked.value = true
            AppLogger.i(TAG, "Hidden Video Vault PIN configured and unlocked")
        }
        return ok
    }

    fun lockVault() {
        if (_isVaultUnlocked.value) {
            _isVaultUnlocked.value = false
            AppLogger.i(TAG, "Hidden Video Vault locked")
        }
    }

    fun vaultItemDir(vaultId: String): File {
        val safeId = VaultPathSecurity.sanitizeVaultId(vaultId)
        val dir = File(vaultRootDir, safeId)
        check(VaultPathSecurity.isPathStrictlyConfined(vaultRootDir, dir)) {
            "Unsafe vault directory resolution rejected"
        }
        dir.mkdirs()
        AppPrivateStateStore.ensureNomedia(dir)
        return dir
    }

    fun movePackToVault(pack: SavedPack): VaultHideOutcome {
        val publicVideoUri = pack.mp4UriString?.takeIf { it.isNotBlank() }
            ?: if (pack.isLocalVideo) pack.sourceUrl.takeIf { it.startsWith("content://") || it.startsWith("file://") } else null
        val sourceSpec = pack.internalVideoPath?.takeIf { File(it).exists() }
            ?: publicVideoUri
            ?: throw IllegalStateException("Video file could not be located on storage.")

        val vaultId = VaultPathSecurity.sanitizeVaultId(pack.vaultId ?: pack.effectiveId)
        val itemDir = vaultItemDir(vaultId)

        val resolvedMime = resolveMimeTypeForSource(sourceSpec) ?: "video/mp4"
        val resolvedExt = MimeTypeMap.getSingleton()
            .getExtensionFromMimeType(resolvedMime)
            ?.takeIf { it.isNotBlank() }
            ?: sourceSpec.substringAfterLast('.', "").takeIf { it.length in 2..5 && it.all(Char::isLetterOrDigit) }
            ?: "mp4"
        val displayName = resolveSourceDisplayName(pack, sourceSpec, resolvedExt)
        val safeVideoName = VaultPathSecurity.sanitizeVaultFileName(displayName, "hidden_video.$resolvedExt")
            .let { candidate ->
                if (candidate.contains('.')) candidate else "$candidate.$resolvedExt"
            }
        val destVideoFile = File(itemDir, safeVideoName)
        check(VaultPathSecurity.isPathStrictlyConfined(itemDir, destVideoFile)) {
            "Unsafe vault target file path rejected"
        }

        // 1. Atomic copy with byte-size verification before deleting original
        copySourceToTargetVerified(sourceSpec, destVideoFile)

        // 2. Copy matching internal & external subtitle files (.srt, .ass, .vtt, .lrc) into vault
        val vaultSubMap = LinkedHashMap<String, String>()
        pack.internalEnSrtPath?.let { File(it) }?.takeIf { it.exists() && it.length() > 0L }?.let { srcEn ->
            val destEn = File(itemDir, "sub_en.${srcEn.extension.ifBlank { "srt" }}")
            copyFileAtomicVerified(srcEn, destEn)
            vaultSubMap["en"] = destEn.absolutePath
        }
        pack.internalOrigSrtPath?.let { File(it) }?.takeIf { it.exists() && it.length() > 0L }?.let { srcOrig ->
            val destOrig = File(itemDir, "sub_orig.${srcOrig.extension.ifBlank { "srt" }}")
            copyFileAtomicVerified(srcOrig, destOrig)
            vaultSubMap["orig"] = destOrig.absolutePath
        }

        // Also archive external EN/ORIG subtitle URIs if present and distinct
        if ("en" !in vaultSubMap) {
            val enSourceUri = pack.enAssUriString?.takeIf { it.isNotBlank() }
                ?: pack.enSrtUriString?.takeIf { it.isNotBlank() }
            val enDestExt = if (!pack.enAssUriString.isNullOrBlank()) "ass" else "srt"
            if (enSourceUri != null) {
                runCatching {
                    val destEn = File(itemDir, "sub_en.$enDestExt")
                    copyUriToTargetVerified(Uri.parse(enSourceUri), destEn)
                    vaultSubMap["en"] = destEn.absolutePath
                }
            }
        }
        if ("orig" !in vaultSubMap) {
            val origSourceUri = pack.origAssUriString?.takeIf { it.isNotBlank() }
                ?: pack.origSrtUriString?.takeIf { it.isNotBlank() }
            val origDestExt = if (!pack.origAssUriString.isNullOrBlank()) "ass" else "srt"
            if (origSourceUri != null) {
                runCatching {
                    val destOrig = File(itemDir, "sub_orig.$origDestExt")
                    copyUriToTargetVerified(Uri.parse(origSourceUri), destOrig)
                    vaultSubMap["orig"] = destOrig.absolutePath
                }
            }
        }

        // Also inspect folder of internalVideoPath for any extra .srt/.ass/.vtt/.lrc matching pack
        pack.internalVideoPath?.let { File(it).parentFile }?.takeIf { it.exists() && it.isDirectory }?.let { parent ->
            val videoStem = File(pack.internalVideoPath).nameWithoutExtension
            parent.listFiles()?.forEachIndexed { idx, candidate ->
                if (candidate.isFile &&
                    candidate.length() > 0L &&
                    VaultPathSecurity.isSubtitleFileName(candidate.name) &&
                    candidate.nameWithoutExtension.startsWith(videoStem, ignoreCase = true)
                ) {
                    val safeSubName = VaultPathSecurity.sanitizeVaultFileName("ext_${idx}_${candidate.name}", "ext_$idx.srt")
                    val destExt = File(itemDir, safeSubName)
                    if (VaultPathSecurity.isPathStrictlyConfined(itemDir, destExt)) {
                        runCatching {
                            copyFileAtomicVerified(candidate, destExt)
                            vaultSubMap["ext_${idx}_${candidate.name}"] = destExt.absolutePath
                        }
                    }
                }
            }
        }

        // Also archive every subtitle file inside Downloads/SUBCOLAB/<effectiveFolder>/ so the whole folder is hidden
        val publicFolderEntries = MediaStoreSaver.listDownloadsSubfolderEntries(context, pack.effectiveFolder)
        val extraPublicFolderSubUris = mutableListOf<String>()
        publicFolderEntries.forEachIndexed { idx, (entryUri, entryName) ->
            if (VaultPathSecurity.isSubtitleFileName(entryName)) {
                extraPublicFolderSubUris.add(entryUri.toString())
                val lowerName = entryName.lowercase()
                val alreadyArchived = ((lowerName.endsWith(".en.srt") || lowerName.endsWith(".en.ass")) && "en" in vaultSubMap) ||
                    ((lowerName.endsWith(".orig.srt") || lowerName.endsWith(".orig.ass")) && "orig" in vaultSubMap)
                if (!alreadyArchived) {
                    val safeSubName = VaultPathSecurity.sanitizeVaultFileName("pub_${idx}_$entryName", "pub_$idx.srt")
                    val destPub = File(itemDir, safeSubName)
                    if (VaultPathSecurity.isPathStrictlyConfined(itemDir, destPub)) {
                        runCatching {
                            copyUriToTargetVerified(entryUri, destPub)
                            vaultSubMap["pub_${idx}_$entryName"] = destPub.absolutePath
                        }
                    }
                }
            }
        }

        // 3. Verify copied vault video exists and is non-empty before removing original
        check(destVideoFile.exists() && destVideoFile.length() > 0L) {
            "Vault copy verification failed; original video left untouched."
        }

        // 4. Delete originals (app-private staged copies, non-vault internal subtitles, SUBCOLAB-owned MediaStore entries, or request system permission)
        val pendingPermissionUris = mutableListOf<Uri>()
        var hadFailure = false

        val sharedRoot = AppPrivateStateStore(context).sharedMediaDir.canonicalFile
        listOfNotNull(
            pack.internalVideoPath,
            pack.internalEnSrtPath,
            pack.internalOrigSrtPath,
        ).distinct().forEach { path ->
            val f = File(path)
            if (f.exists() && !VaultPathSecurity.isPathStrictlyConfined(vaultRootDir, f)) {
                val isAppPrivateCopy = runCatching {
                    f.canonicalFile.toPath().startsWith(sharedRoot.toPath()) ||
                        f.canonicalFile.toPath().startsWith(context.filesDir.canonicalFile.toPath())
                }.getOrDefault(false)
                if (isAppPrivateCopy) {
                    runCatching { f.delete() }
                } else if (!runCatching { f.delete() }.getOrDefault(false)) {
                    hadFailure = true
                }
            }
        }

        val candidateUris = (
            listOfNotNull(
                publicVideoUri,
                pack.enSrtUriString?.takeIf { it.isNotBlank() },
                pack.enAssUriString?.takeIf { it.isNotBlank() },
                pack.enVttUriString?.takeIf { it.isNotBlank() },
                pack.origSrtUriString?.takeIf { it.isNotBlank() },
                pack.origAssUriString?.takeIf { it.isNotBlank() },
                pack.origVttUriString?.takeIf { it.isNotBlank() },
            ) + extraPublicFolderSubUris
            ).distinct()

        for (uriStr in candidateUris) {
            val uri = runCatching { Uri.parse(uriStr) }.getOrNull() ?: continue
            when (uri.scheme?.lowercase()) {
                "file" -> {
                    uri.path?.let { File(it) }?.takeIf { it.exists() }?.let { f ->
                        if (!runCatching { f.delete() }.getOrDefault(false)) hadFailure = true
                    }
                }
                "content" -> {
                    val deleted = tryDeleteContentUri(uri)
                    if (!deleted) {
                        if (isMediaStoreUri(uri)) {
                            pendingPermissionUris.add(uri)
                        } else {
                            hadFailure = true
                        }
                    }
                }
            }
        }

        // Remove public Downloads/SUBCOLAB/<effectiveFolder>/ once its subtitle files are moved into the vault
        MediaStoreSaver.deleteSubfolderIfEmpty(pack.effectiveFolder)

        val deleteResult = when {
            pendingPermissionUris.isNotEmpty() -> VaultOriginalDeleteResult.NeedsSystemDeletePermission(pendingPermissionUris)
            hadFailure -> VaultOriginalDeleteResult.PartialOrSkipped("Original file could not be removed from external provider")
            else -> VaultOriginalDeleteResult.Deleted
        }

        return VaultHideOutcome(
            vaultId = vaultId,
            vaultVideoPath = destVideoFile.absolutePath,
            vaultSubtitlePaths = vaultSubMap,
            originalPublicUri = publicVideoUri ?: pack.originalPublicUri,
            originalDisplayName = displayName,
            originalMimeType = resolvedMime,
            deleteResult = deleteResult,
        )
    }

    fun restorePackFromVault(pack: SavedPack): VaultRestoreOutcome {
        check(_isVaultUnlocked.value) { "Unlock the Hidden Video Vault before restoring videos." }

        val vaultVideo = pack.vaultVideoPath?.let { File(it) }
            ?.takeIf { it.exists() && it.length() > 0L && VaultPathSecurity.isPathStrictlyConfined(vaultRootDir, it) }
            ?: throw IllegalStateException("Vault video file missing or inaccessible.")

        val desiredFileName = VaultPathSecurity.sanitizeVaultFileName(
            pack.originalDisplayName?.takeIf { it.isNotBlank() }
                ?: "${pack.titleSlug}.${vaultVideo.extension.ifBlank { "mp4" }}",
            vaultVideo.name,
        )
        val mime = pack.originalMimeType?.takeIf { it.isNotBlank() } ?: "video/mp4"
        val restoredVideo = MediaStoreSaver.saveMovieFile(
            context = context,
            sourceFile = vaultVideo,
            targetFileName = desiredFileName,
            mimeType = mime,
            subfolder = "",
            overwriteExisting = false,
        ) ?: throw IllegalStateException("Could not restore video to Movies/SUBCOLAB.")

        var restoredEnUri: String? = null
        var restoredEnDisplay: String? = null
        var restoredOrigUri: String? = null
        var restoredOrigDisplay: String? = null

        val subfolder = pack.effectiveFolder
        val enPath = pack.vaultSubtitlePaths["en"] ?: pack.internalEnSrtPath
        val origPath = pack.vaultSubtitlePaths["orig"] ?: pack.internalOrigSrtPath

        enPath?.let { File(it) }?.takeIf { it.exists() && it.length() > 0L }?.let { enFile ->
            val ext = enFile.extension.ifBlank { "srt" }
            val content = runCatching { enFile.readText(Charsets.UTF_8) }.getOrNull()
            if (!content.isNullOrBlank()) {
                val res = MediaStoreSaver.saveTextFile(
                    context = context,
                    fileName = "${MediaStoreSaver.sanitizeFileStem(pack.titleSlug)}.en.$ext",
                    mimeType = if (ext.equals("ass", true)) "text/x-ssa" else "application/x-subrip",
                    content = content,
                    subfolder = subfolder,
                    overwriteExisting = false,
                )
                restoredEnUri = res?.uriString
                restoredEnDisplay = res?.displayPath
            }
        }

        origPath?.let { File(it) }?.takeIf { it.exists() && it.length() > 0L }?.let { origFile ->
            val ext = origFile.extension.ifBlank { "srt" }
            val content = runCatching { origFile.readText(Charsets.UTF_8) }.getOrNull()
            if (!content.isNullOrBlank()) {
                val res = MediaStoreSaver.saveTextFile(
                    context = context,
                    fileName = "${MediaStoreSaver.sanitizeFileStem(pack.titleSlug)}.orig.$ext",
                    mimeType = if (ext.equals("ass", true)) "text/x-ssa" else "application/x-subrip",
                    content = content,
                    subfolder = subfolder,
                    overwriteExisting = false,
                )
                restoredOrigUri = res?.uriString
                restoredOrigDisplay = res?.displayPath
            }
        }

        // Restore any extra external subtitle entries to Downloads/SUBCOLAB/<folder>/
        pack.vaultSubtitlePaths.forEach { (key, path) ->
            if (key != "en" && key != "orig") {
                val f = File(path)
                if (f.exists() && f.length() > 0L && VaultPathSecurity.isPathStrictlyConfined(vaultRootDir, f)) {
                    val cleanName = key.substringAfter('_', f.name).substringAfter('_', f.name)
                    runCatching {
                        val content = f.readText(Charsets.UTF_8)
                        MediaStoreSaver.saveTextFile(
                            context = context,
                            fileName = VaultPathSecurity.sanitizeVaultFileName(cleanName, f.name),
                            mimeType = if (cleanName.endsWith(".ass", true)) "text/plain" else "application/x-subrip",
                            content = content,
                            subfolder = subfolder,
                            overwriteExisting = false,
                        )
                    }
                }
            }
        }

        // Remove vault copy once Movies/SUBCOLAB write has succeeded
        deleteVaultStorage(pack.vaultId ?: pack.effectiveId, pack.vaultVideoPath)

        return VaultRestoreOutcome(
            restoredVideoUri = restoredVideo.uriString,
            restoredVideoDisplayPath = restoredVideo.displayPath,
            restoredEnSrtUri = restoredEnUri,
            restoredEnSrtDisplayPath = restoredEnDisplay,
            restoredOrigSrtUri = restoredOrigUri,
            restoredOrigSrtDisplayPath = restoredOrigDisplay,
        )
    }

    fun deleteVaultStorage(vaultId: String?, vaultVideoPath: String?) {
        if (!vaultId.isNullOrBlank()) {
            val dir = File(vaultRootDir, VaultPathSecurity.sanitizeVaultId(vaultId))
            if (dir.exists() && VaultPathSecurity.isPathStrictlyConfined(vaultRootDir, dir)) {
                runCatching { dir.deleteRecursively() }
            }
        }
        if (!vaultVideoPath.isNullOrBlank()) {
            val f = File(vaultVideoPath)
            if (f.exists() && VaultPathSecurity.isPathStrictlyConfined(vaultRootDir, f)) {
                val parent = f.parentFile
                runCatching { f.delete() }
                if (parent != null && parent != vaultRootDir && VaultPathSecurity.isPathStrictlyConfined(vaultRootDir, parent)) {
                    runCatching { parent.deleteRecursively() }
                }
            }
        }
    }

    private fun tryDeleteContentUri(uri: Uri): Boolean {
        return runCatching {
            if (DocumentsContract.isDocumentUri(context, uri)) {
                DocumentsContract.deleteDocument(context.contentResolver, uri)
            } else {
                context.contentResolver.delete(uri, null, null) > 0
            }
        }.getOrDefault(false)
    }

    private fun isMediaStoreUri(uri: Uri): Boolean {
        return uri.scheme.equals("content", ignoreCase = true) &&
            uri.authority.equals("media", ignoreCase = true)
    }

    private fun resolveMimeTypeForSource(sourceSpec: String): String? {
        return if (sourceSpec.startsWith("content://") || sourceSpec.startsWith("file://")) {
            runCatching { context.contentResolver.getType(Uri.parse(sourceSpec)) }.getOrNull()
        } else {
            val ext = File(sourceSpec).extension.lowercase()
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
        }
    }

    private fun resolveSourceDisplayName(pack: SavedPack, sourceSpec: String, ext: String): String {
        pack.originalDisplayName?.takeIf { it.isNotBlank() }?.let { return it }
        if (sourceSpec.startsWith("content://")) {
            val uri = Uri.parse(sourceSpec)
            val resolved = com.subcolab.android.media.LocalAudioExtractor.resolveDisplayName(context, uri)
            if (resolved.isNotBlank() && resolved != "Local_Video") return resolved
        } else if (!sourceSpec.startsWith("file://")) {
            val f = File(sourceSpec)
            if (f.name.isNotBlank()) return f.name
        }
        return "${pack.titleSlug}.$ext"
    }

    private fun copySourceToTargetVerified(sourceSpec: String, destFile: File) {
        if (sourceSpec.startsWith("content://") || sourceSpec.startsWith("file://")) {
            copyUriToTargetVerified(Uri.parse(sourceSpec), destFile)
        } else {
            copyFileAtomicVerified(File(sourceSpec), destFile)
        }
    }

    private fun copyFileAtomicVerified(src: File, dest: File) {
        require(src.exists() && src.length() > 0L) { "Source file missing: ${src.name}" }
        val expectedSize = src.length()
        val partFile = File(dest.parentFile ?: vaultRootDir, ".part_${UUID.randomUUID().toString().take(8)}.tmp")
        try {
            src.inputStream().use { input ->
                partFile.outputStream().use { out ->
                    input.copyTo(out, bufferSize = 64 * 1024)
                }
            }
            check(partFile.exists() && partFile.length() == expectedSize) {
                "Byte-size verification failed copying ${src.name}"
            }
            if (dest.exists()) dest.delete()
            if (!partFile.renameTo(dest)) {
                partFile.copyTo(dest, overwrite = true)
                partFile.delete()
            }
            check(dest.exists() && dest.length() == expectedSize) {
                "Destination byte-size mismatch after rename for ${dest.name}"
            }
        } catch (t: Throwable) {
            partFile.delete()
            throw t
        }
    }

    private fun copyUriToTargetVerified(uri: Uri, dest: File) {
        val declaredSize = runCatching {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
        }.getOrDefault(-1L)
        val partFile = File(dest.parentFile ?: vaultRootDir, ".part_${UUID.randomUUID().toString().take(8)}.tmp")
        try {
            val copiedBytes = context.contentResolver.openInputStream(uri)?.use { input ->
                partFile.outputStream().use { out ->
                    input.copyTo(out, bufferSize = 64 * 1024)
                }
            } ?: throw IllegalStateException("Cannot read selected media stream.")
            check(copiedBytes > 0L && partFile.exists() && partFile.length() == copiedBytes) {
                "Vault write verification failed for $uri"
            }
            if (declaredSize > 0L && copiedBytes != declaredSize) {
                throw IllegalStateException("Vault copy incomplete ($copiedBytes of $declaredSize bytes).")
            }
            if (dest.exists()) dest.delete()
            if (!partFile.renameTo(dest)) {
                partFile.copyTo(dest, overwrite = true)
                partFile.delete()
            }
            check(dest.exists() && dest.length() == copiedBytes) {
                "Vault destination verification failed for ${dest.name}"
            }
        } catch (t: Throwable) {
            partFile.delete()
            throw t
        }
    }
}
