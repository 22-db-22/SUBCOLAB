package com.subcolab.android.util

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import java.io.File

data class SavedMediaResult(
    val displayPath: String,
    val uriString: String?,
)

/**
 * Saves MP4 and SRT/ASS/VTT files under Downloads/SUBCOLAB/<shortTitle>/ and audio tracks
 * under Music/SUBCOLAB/<shortTitle>/ using scoped MediaStore APIs on Android 10+ (API 29+)
 * — requiring ZERO MANAGE_EXTERNAL_STORAGE. Also supports in-place renaming and deletion.
 */
object MediaStoreSaver {

    private const val ROOT_FOLDER_NAME = "SUBCOLAB"
    private const val ROOT_RELATIVE = "Download/$ROOT_FOLDER_NAME"
    private const val MUSIC_RELATIVE = "Music/$ROOT_FOLDER_NAME"

    fun buildShortFolderName(rawSlug: String): String {
        val cleaned = rawSlug
            .replace(Regex("[^\\p{L}\\p{M}\\p{N}._()\\-]+"), "_")
            .trim('_', '.', '-')
            .replace(Regex("_+"), "_")
        if (cleaned.isBlank()) return "SUBCOLAB_Video"
        if (cleaned.length <= 56) return cleaned
        val cut = cleaned.take(56).substringBeforeLast('_')
        return (if (cut.length >= 12) cut else cleaned.take(56)).trim('_').ifBlank { "SUBCOLAB_Video" }
    }

    fun sanitizeFileStem(raw: String): String {
        val cleaned = raw
            .replace(Regex("[/\\\\:*?\"<>|\\x00-\\x1F]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .trim('.')
        return cleaned.take(100).trim().ifBlank { "SUBCOLAB_Media" }
    }

    fun mimeTypeForAudioExt(ext: String): String = when (ext.trim().lowercase().trimStart('.')) {
        "opus" -> "audio/opus"
        "flac" -> "audio/flac"
        "m4a", "aac", "mp4" -> "audio/mp4"
        "mp3" -> "audio/mpeg"
        "ogg", "oga" -> "audio/ogg"
        "wav" -> "audio/wav"
        "webm" -> "audio/webm"
        else -> "audio/*"
    }

    private fun cleanSubfolder(subfolder: String): String =
        subfolder.trim().trim('/').replace(Regex("[^\\p{L}\\p{M}\\p{N}._()\\-]+"), "_").trim('_')

    private fun resolveRelativePath(subfolder: String): String {
        val cleanSub = cleanSubfolder(subfolder)
        return if (cleanSub.isBlank()) ROOT_RELATIVE else "$ROOT_RELATIVE/$cleanSub"
    }

    private fun resolveDisplayPath(subfolder: String, fileName: String): String {
        val cleanSub = cleanSubfolder(subfolder)
        return if (cleanSub.isBlank()) {
            "Downloads/$ROOT_FOLDER_NAME/$fileName"
        } else {
            "Downloads/$ROOT_FOLDER_NAME/$cleanSub/$fileName"
        }
    }

    private fun resolveMusicRelativePath(subfolder: String): String {
        val cleanSub = cleanSubfolder(subfolder)
        return if (cleanSub.isBlank()) MUSIC_RELATIVE else "$MUSIC_RELATIVE/$cleanSub"
    }

    private fun resolveMusicDisplayPath(subfolder: String, fileName: String): String {
        val cleanSub = cleanSubfolder(subfolder)
        return if (cleanSub.isBlank()) {
            "Music/$ROOT_FOLDER_NAME/$fileName"
        } else {
            "Music/$ROOT_FOLDER_NAME/$cleanSub/$fileName"
        }
    }

    /**
     * Pure collision-resolver usable on any platform/unit test: appends `__1`, `__2`, ...
     * if [desired] (case-insensitively) already exists in [existingItems] or fails [externalExists].
     */
    fun allocateUniqueName(
        desired: String,
        existingItems: Set<String>,
        externalExists: (String) -> Boolean = { false },
    ): String {
        val base = desired.trim().ifBlank { "SUBCOLAB_Media" }
        val normalizedExisting = existingItems.mapTo(HashSet()) { it.trim().lowercase() }
        fun taken(candidate: String): Boolean {
            return normalizedExisting.contains(candidate.lowercase()) || externalExists(candidate)
        }
        if (!taken(base)) return base
        var idx = 1
        while (idx <= 9999) {
            val candidate = "${base}__${idx}"
            if (!taken(candidate)) return candidate
            idx++
        }
        return "${base}__${System.currentTimeMillis()}"
    }

    /**
     * Resolves a unique display stem and subfolder pair (`__1`, `__2`, ...) checking both in-memory
     * packs and actual MediaStore/disk entries so identically titled clips (e.g. from Instagram creators)
     * never overwrite previously saved files.
     */
    fun resolveUniqueStemAndFolder(
        context: Context,
        desiredStem: String,
        desiredFolder: String,
        isMusic: Boolean,
        existingStems: Set<String>,
        existingFolders: Set<String>,
    ): Pair<String, String> {
        val cleanStem = sanitizeFileStem(desiredStem)
        val cleanFolder = buildShortFolderName(desiredFolder)

        val uniqueFolder = allocateUniqueName(cleanFolder, existingFolders) { candFolder ->
            doesSubfolderHaveFiles(context, candFolder, isMusic)
        }
        val uniqueStem = allocateUniqueName(cleanStem, existingStems) { candStem ->
            doesStemExistOnStorage(context, uniqueFolder, candStem, isMusic)
        }
        return uniqueStem to uniqueFolder
    }

    /**
     * Resolves a unique display stem directly inside flat `Music/SUBCOLAB/` (no per-track subfolder).
     */
    fun resolveUniqueAudioStem(
        context: Context,
        desiredStem: String,
        existingStems: Set<String>,
    ): String {
        val cleanStem = sanitizeFileStem(desiredStem)
        return allocateUniqueName(cleanStem, existingStems) { candStem ->
            doesStemExistOnStorage(context, "", candStem, isMusic = true)
        }
    }

    private fun doesSubfolderHaveFiles(context: Context, subfolder: String, isMusic: Boolean): Boolean {
        val cleanSub = cleanSubfolder(subfolder)
        if (cleanSub.isBlank()) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val relPath = if (isMusic) resolveMusicRelativePath(cleanSub) else resolveRelativePath(cleanSub)
            val uri = if (isMusic) MediaStore.Audio.Media.EXTERNAL_CONTENT_URI else MediaStore.Downloads.EXTERNAL_CONTENT_URI
            val col = MediaStore.MediaColumns.RELATIVE_PATH
            return runCatching {
                context.contentResolver.query(
                    uri,
                    arrayOf(MediaStore.MediaColumns._ID),
                    "$col = ? OR $col = ?",
                    arrayOf(relPath, "$relPath/"),
                    null,
                )?.use { it.count > 0 } ?: false
            }.getOrDefault(false)
        } else {
            val rootType = if (isMusic) Environment.DIRECTORY_MUSIC else Environment.DIRECTORY_DOWNLOADS
            val dir = File(File(Environment.getExternalStoragePublicDirectory(rootType), ROOT_FOLDER_NAME), cleanSub)
            return dir.exists() && !(dir.list().isNullOrEmpty())
        }
    }

    private fun doesStemExistOnStorage(context: Context, subfolder: String, stem: String, isMusic: Boolean): Boolean {
        val cleanSub = cleanSubfolder(subfolder)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val relPath = if (isMusic) resolveMusicRelativePath(cleanSub) else resolveRelativePath(cleanSub)
            val uri = if (isMusic) MediaStore.Audio.Media.EXTERNAL_CONTENT_URI else MediaStore.Downloads.EXTERNAL_CONTENT_URI
            return runCatching {
                context.contentResolver.query(
                    uri,
                    arrayOf(MediaStore.MediaColumns._ID),
                    "(${MediaStore.MediaColumns.RELATIVE_PATH} = ? OR ${MediaStore.MediaColumns.RELATIVE_PATH} = ?) AND ${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?",
                    arrayOf(relPath, "$relPath/", "$stem.%"),
                    null,
                )?.use { it.count > 0 } ?: false
            }.getOrDefault(false)
        } else {
            val rootType = if (isMusic) Environment.DIRECTORY_MUSIC else Environment.DIRECTORY_DOWNLOADS
            val base = File(Environment.getExternalStoragePublicDirectory(rootType), ROOT_FOLDER_NAME)
            val dir = if (cleanSub.isNotBlank()) File(base, cleanSub) else base
            return dir.listFiles()?.any { it.nameWithoutExtension.equals(stem, ignoreCase = true) } == true
        }
    }

    fun saveTextFile(
        context: Context,
        fileName: String,
        mimeType: String,
        content: String,
        subfolder: String = "",
        overwriteExisting: Boolean = true,
    ): SavedMediaResult? {
        if (content.isBlank()) return null
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            saveViaMediaStore(context, fileName, mimeType, subfolder, overwriteExisting) { output ->
                output.write(content.toByteArray(Charsets.UTF_8))
            }
        } else {
            val baseDir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                ROOT_FOLDER_NAME,
            )
            val targetDir = if (subfolder.isNotBlank()) File(baseDir, subfolder) else baseDir
            targetDir.mkdirs()
            val out = if (overwriteExisting) File(targetDir, fileName) else resolveUniqueLegacyFile(targetDir, fileName)
            out.writeText(content, Charsets.UTF_8)
            SavedMediaResult(resolveDisplayPath(subfolder, out.name), Uri.fromFile(out).toString())
        }
    }

    /**
     * Saves a plain text diagnostic log file directly into the user's public `Downloads/` folder
     * via `MediaStore.Downloads` on Android 10+ (API 29+) with zero storage permission prompts.
     * On older Android versions returns null if legacy public Download directory isn't writable so
     * callers can seamlessly trigger a SAF `ACTION_CREATE_DOCUMENT` save dialog.
     */
    fun savePublicDownloadTextFile(
        context: Context,
        fileName: String,
        content: String,
        mimeType: String = "text/plain",
    ): SavedMediaResult? {
        if (content.isBlank()) return null
        val cleanName = fileName.trim().ifBlank { "subcolab_logs.txt" }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val resolver = context.contentResolver
                val relPath = Environment.DIRECTORY_DOWNLOADS
                val finalName = findAvailableMediaStoreFileName(
                    resolver = resolver,
                    collectionUri = MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    relPath = relPath,
                    targetFileName = cleanName,
                )
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, finalName)
                    put(MediaStore.Downloads.MIME_TYPE, mimeType)
                    put(MediaStore.Downloads.RELATIVE_PATH, relPath)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return@runCatching null
                try {
                    resolver.openOutputStream(uri)?.use { out ->
                        out.write(content.toByteArray(Charsets.UTF_8))
                    } ?: throw IllegalStateException("Failed to open Downloads output stream for $finalName")
                    val doneValues = ContentValues().apply {
                        put(MediaStore.Downloads.IS_PENDING, 0)
                    }
                    resolver.update(uri, doneValues, null, null)
                    SavedMediaResult("Downloads/$finalName", uri.toString())
                } catch (t: Throwable) {
                    runCatching { resolver.delete(uri, null, null) }
                    throw t
                }
            }.getOrNull()
        } else {
            runCatching {
                val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                if (!downloadsDir.exists()) downloadsDir.mkdirs()
                val out = resolveUniqueLegacyFile(downloadsDir, cleanName)
                out.writeText(content, Charsets.UTF_8)
                MediaScannerConnection.scanFile(context, arrayOf(out.absolutePath), arrayOf(mimeType), null)
                SavedMediaResult("Downloads/${out.name}", Uri.fromFile(out).toString())
            }.getOrNull()
        }
    }

    fun saveBinaryFile(
        context: Context,
        sourceFile: File,
        targetFileName: String,
        mimeType: String = "video/mp4",
        subfolder: String = "",
        overwriteExisting: Boolean = true,
    ): SavedMediaResult? {
        if (!sourceFile.exists() || sourceFile.length() == 0L) return null
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            saveViaMediaStore(context, targetFileName, mimeType, subfolder, overwriteExisting) { output ->
                sourceFile.inputStream().use { input ->
                    input.copyTo(output, bufferSize = 64 * 1024)
                }
            }
        } else {
            val baseDir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                ROOT_FOLDER_NAME,
            )
            val targetDir = if (subfolder.isNotBlank()) File(baseDir, subfolder) else baseDir
            targetDir.mkdirs()
            val out = if (overwriteExisting) File(targetDir, targetFileName) else resolveUniqueLegacyFile(targetDir, targetFileName)
            sourceFile.copyTo(out, overwrite = true)
            SavedMediaResult(resolveDisplayPath(subfolder, out.name), Uri.fromFile(out).toString())
        }
    }

    fun saveMovieFile(
        context: Context,
        sourceFile: File,
        targetFileName: String,
        mimeType: String = "video/mp4",
        subfolder: String = "",
        overwriteExisting: Boolean = false,
    ): SavedMediaResult? {
        if (!sourceFile.exists() || sourceFile.length() == 0L) return null
        val cleanSub = cleanSubfolder(subfolder)
        val moviesRoot = "Movies/$ROOT_FOLDER_NAME"
        val relPath = if (cleanSub.isBlank()) moviesRoot else "$moviesRoot/$cleanSub"
        val displayPath = if (cleanSub.isBlank()) {
            "Movies/$ROOT_FOLDER_NAME/$targetFileName"
        } else {
            "Movies/$ROOT_FOLDER_NAME/$cleanSub/$targetFileName"
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val finalFileName = if (overwriteExisting) {
                targetFileName
            } else {
                findAvailableMediaStoreFileName(resolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI, relPath, targetFileName)
            }
            val finalDisplay = if (cleanSub.isBlank()) {
                "Movies/$ROOT_FOLDER_NAME/$finalFileName"
            } else {
                "Movies/$ROOT_FOLDER_NAME/$cleanSub/$finalFileName"
            }
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, finalFileName)
                put(MediaStore.Video.Media.MIME_TYPE, mimeType.ifBlank { "video/mp4" })
                put(MediaStore.Video.Media.RELATIVE_PATH, relPath)
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return null
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    sourceFile.inputStream().use { input ->
                        input.copyTo(out, bufferSize = 64 * 1024)
                    }
                } ?: throw IllegalStateException("Failed to open Movies output stream for $finalFileName")
                val doneValues = ContentValues().apply {
                    put(MediaStore.Video.Media.IS_PENDING, 0)
                }
                resolver.update(uri, doneValues, null, null)
                SavedMediaResult(finalDisplay, uri.toString())
            } catch (t: Throwable) {
                resolver.delete(uri, null, null)
                throw t
            }
        } else {
            val baseDir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                ROOT_FOLDER_NAME,
            )
            val targetDir = if (cleanSub.isNotBlank()) File(baseDir, cleanSub) else baseDir
            targetDir.mkdirs()
            val out = if (overwriteExisting) File(targetDir, targetFileName) else resolveUniqueLegacyFile(targetDir, targetFileName)
            sourceFile.copyTo(out, overwrite = true)
            MediaScannerConnection.scanFile(context, arrayOf(out.absolutePath), arrayOf(mimeType.ifBlank { "video/mp4" }), null)
            val finalDisplay = if (cleanSub.isBlank()) {
                "Movies/$ROOT_FOLDER_NAME/${out.name}"
            } else {
                "Movies/$ROOT_FOLDER_NAME/$cleanSub/${out.name}"
            }
            SavedMediaResult(finalDisplay, Uri.fromFile(out).toString())
        }
    }

    fun saveAudioFile(
        context: Context,
        sourceFile: File,
        targetFileName: String,
        mimeType: String,
        subfolder: String = "",
        title: String? = null,
        artist: String? = null,
        album: String? = null,
        overwriteExisting: Boolean = true,
    ): SavedMediaResult? {
        if (!sourceFile.exists() || sourceFile.length() == 0L) return null
        val cleanTitle = title?.trim()?.takeIf { it.isNotBlank() }
            ?: targetFileName.substringBeforeLast('.')
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val relPath = resolveMusicRelativePath(subfolder)
            val finalFileName = if (overwriteExisting) {
                val existingSelection =
                    "${MediaStore.Audio.Media.DISPLAY_NAME} = ? AND (${MediaStore.Audio.Media.RELATIVE_PATH} = ? OR ${MediaStore.Audio.Media.RELATIVE_PATH} = ?)"
                runCatching {
                    resolver.delete(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                        existingSelection,
                        arrayOf(targetFileName, relPath, "$relPath/"),
                    )
                }
                targetFileName
            } else {
                findAvailableMediaStoreFileName(resolver, MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, relPath, targetFileName)
            }
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, finalFileName)
                put(MediaStore.Audio.Media.MIME_TYPE, mimeType)
                put(MediaStore.Audio.Media.RELATIVE_PATH, relPath)
                put(MediaStore.Audio.Media.IS_MUSIC, 1)
                put(MediaStore.Audio.Media.TITLE, cleanTitle)
                if (!artist.isNullOrBlank()) put(MediaStore.Audio.Media.ARTIST, artist.trim())
                if (!album.isNullOrBlank()) put(MediaStore.Audio.Media.ALBUM, album.trim())
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values) ?: return null
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    sourceFile.inputStream().use { input ->
                        input.copyTo(out, bufferSize = 64 * 1024)
                    }
                } ?: throw IllegalStateException("Failed to open Music output stream for $finalFileName")
                val doneValues = ContentValues().apply {
                    put(MediaStore.Audio.Media.IS_PENDING, 0)
                }
                resolver.update(uri, doneValues, null, null)
                SavedMediaResult(resolveMusicDisplayPath(subfolder, finalFileName), uri.toString())
            } catch (t: Throwable) {
                resolver.delete(uri, null, null)
                throw t
            }
        } else {
            val baseDir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
                ROOT_FOLDER_NAME,
            )
            val cleanSub = cleanSubfolder(subfolder)
            val targetDir = if (cleanSub.isNotBlank()) File(baseDir, cleanSub) else baseDir
            targetDir.mkdirs()
            val out = if (overwriteExisting) File(targetDir, targetFileName) else resolveUniqueLegacyFile(targetDir, targetFileName)
            sourceFile.copyTo(out, overwrite = true)
            MediaScannerConnection.scanFile(context, arrayOf(out.absolutePath), arrayOf(mimeType), null)
            SavedMediaResult(resolveMusicDisplayPath(subfolder, out.name), Uri.fromFile(out).toString())
        }
    }

    private fun resolveUniqueLegacyFile(dir: File, targetFileName: String): File {
        val candidate = File(dir, targetFileName)
        if (!candidate.exists()) return candidate
        val stem = targetFileName.substringBeforeLast('.', targetFileName)
        val ext = targetFileName.substringAfterLast('.', "")
        val dotExt = if (ext.isNotBlank() && stem != targetFileName) ".$ext" else ""
        var idx = 1
        while (idx <= 9999) {
            val next = File(dir, "${stem}__${idx}${dotExt}")
            if (!next.exists()) return next
            idx++
        }
        return File(dir, "${stem}__${System.currentTimeMillis()}${dotExt}")
    }

    private fun findAvailableMediaStoreFileName(
        resolver: android.content.ContentResolver,
        collectionUri: Uri,
        relPath: String,
        targetFileName: String,
    ): String {
        fun exists(name: String): Boolean {
            return runCatching {
                resolver.query(
                    collectionUri,
                    arrayOf(MediaStore.MediaColumns._ID),
                    "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND (${MediaStore.MediaColumns.RELATIVE_PATH} = ? OR ${MediaStore.MediaColumns.RELATIVE_PATH} = ?)",
                    arrayOf(name, relPath, "$relPath/"),
                    null,
                )?.use { it.count > 0 } ?: false
            }.getOrDefault(false)
        }
        if (!exists(targetFileName)) return targetFileName
        val stem = targetFileName.substringBeforeLast('.', targetFileName)
        val ext = targetFileName.substringAfterLast('.', "")
        val dotExt = if (ext.isNotBlank() && stem != targetFileName) ".$ext" else ""
        var idx = 1
        while (idx <= 9999) {
            val nextName = "${stem}__${idx}${dotExt}"
            if (!exists(nextName)) return nextName
            idx++
        }
        return "${stem}__${System.currentTimeMillis()}${dotExt}"
    }

    fun renameSavedEntry(
        context: Context,
        uriString: String?,
        displayPath: String?,
        newFileName: String,
        newTitle: String? = null,
    ): SavedMediaResult? {
        if (newFileName.isBlank()) return null
        val updatedDisplayPath = displayPath?.takeIf { it.isNotBlank() }?.let { prev ->
            val slash = prev.lastIndexOf('/')
            if (slash >= 0) prev.substring(0, slash + 1) + newFileName else newFileName
        } ?: newFileName

        if (!uriString.isNullOrBlank()) {
            val uri = runCatching { Uri.parse(uriString) }.getOrNull()
            if (uri?.scheme == "content") {
                return runCatching {
                    val renameValues = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, newFileName)
                    }
                    val count = context.contentResolver.update(uri, renameValues, null, null)
                    if (count > 0) {
                        if (!newTitle.isNullOrBlank() &&
                            (uriString.contains("/audio/") || displayPath?.startsWith("Music/") == true)
                        ) {
                            runCatching {
                                val titleValues = ContentValues().apply {
                                    put(MediaStore.Audio.Media.TITLE, newTitle.trim())
                                }
                                context.contentResolver.update(uri, titleValues, null, null)
                            }
                        }
                        SavedMediaResult(updatedDisplayPath, uriString)
                    } else {
                        null
                    }
                }.getOrNull()
            } else if (uri?.scheme == "file") {
                val oldFile = uri.path?.let { File(it) }
                if (oldFile != null && oldFile.exists()) {
                    val newFile = File(oldFile.parentFile, newFileName)
                    if (oldFile == newFile || oldFile.renameTo(newFile)) {
                        if (displayPath?.startsWith("Music/") == true) {
                            MediaScannerConnection.scanFile(context, arrayOf(newFile.absolutePath), null, null)
                        }
                        return SavedMediaResult(updatedDisplayPath, Uri.fromFile(newFile).toString())
                    }
                }
            }
        }

        if (!displayPath.isNullOrBlank() && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val oldFile = resolveLegacyPublicFile(displayPath)
            if (oldFile != null && oldFile.exists()) {
                val newFile = File(oldFile.parentFile, newFileName)
                if (oldFile == newFile || oldFile.renameTo(newFile)) {
                    if (displayPath.startsWith("Music/")) {
                        MediaScannerConnection.scanFile(context, arrayOf(newFile.absolutePath), null, null)
                    }
                    return SavedMediaResult(updatedDisplayPath, Uri.fromFile(newFile).toString())
                }
            }
        }
        return null
    }

    fun updateAudioMediaStoreMetadata(
        context: Context,
        uriString: String?,
        displayPath: String?,
        title: String?,
        artist: String?,
        album: String?,
        year: String? = null,
        newFileName: String? = null,
    ): SavedMediaResult? {
        val targetDisplayPath = if (!newFileName.isNullOrBlank()) {
            displayPath?.takeIf { it.isNotBlank() }?.let { prev ->
                val slash = prev.lastIndexOf('/')
                if (slash >= 0) prev.substring(0, slash + 1) + newFileName else newFileName
            } ?: newFileName
        } else {
            displayPath.orEmpty()
        }

        if (!uriString.isNullOrBlank()) {
            val uri = runCatching { Uri.parse(uriString) }.getOrNull()
            if (uri?.scheme == "content") {
                var activeUri = uri
                var activeUriStr = uriString
                if (!newFileName.isNullOrBlank()) {
                    if (runCatching { DocumentsContract.isDocumentUri(context, uri) }.getOrDefault(false)) {
                        runCatching {
                            DocumentsContract.renameDocument(context.contentResolver, uri, newFileName)?.let { renamedUri ->
                                activeUri = renamedUri
                                activeUriStr = renamedUri.toString()
                            }
                        }
                    } else {
                        runCatching {
                            val renameValues = ContentValues().apply {
                                put(MediaStore.MediaColumns.DISPLAY_NAME, newFileName)
                            }
                            context.contentResolver.update(activeUri, renameValues, null, null)
                        }
                    }
                }
                if (activeUriStr.contains("/audio/") || displayPath?.startsWith("Music/") == true) {
                    runCatching {
                        val metaValues = ContentValues().apply {
                            title?.trim()?.takeIf { it.isNotBlank() }?.let {
                                put(MediaStore.Audio.Media.TITLE, it)
                            }
                            if (artist != null) {
                                put(MediaStore.Audio.Media.ARTIST, artist.trim())
                            }
                            if (album != null) {
                                put(MediaStore.Audio.Media.ALBUM, album.trim())
                            }
                            year?.trim()?.toIntOrNull()?.let { yr ->
                                put(MediaStore.Audio.Media.YEAR, yr)
                            }
                        }
                        if (metaValues.size() > 0) {
                            context.contentResolver.update(activeUri, metaValues, null, null)
                        }
                    }
                }
                return SavedMediaResult(targetDisplayPath, activeUriStr)
            } else if (uri?.scheme == "file") {
                val oldFile = uri.path?.let { File(it) }
                if (oldFile != null && oldFile.exists()) {
                    val targetFile = if (!newFileName.isNullOrBlank()) {
                        val candidate = File(oldFile.parentFile, newFileName)
                        if (oldFile == candidate || oldFile.renameTo(candidate)) candidate else oldFile
                    } else {
                        oldFile
                    }
                    MediaScannerConnection.scanFile(context, arrayOf(targetFile.absolutePath), null, null)
                    return SavedMediaResult(targetDisplayPath, Uri.fromFile(targetFile).toString())
                }
            }
        }

        if (!displayPath.isNullOrBlank() && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val oldFile = resolveLegacyPublicFile(displayPath)
            if (oldFile != null && oldFile.exists()) {
                val targetFile = if (!newFileName.isNullOrBlank()) {
                    val candidate = File(oldFile.parentFile, newFileName)
                    if (oldFile == candidate || oldFile.renameTo(candidate)) candidate else oldFile
                } else {
                    oldFile
                }
                MediaScannerConnection.scanFile(context, arrayOf(targetFile.absolutePath), null, null)
                return SavedMediaResult(targetDisplayPath, Uri.fromFile(targetFile).toString())
            }
        }
        return null
    }

    private fun resolveLegacyPublicFile(displayPath: String): File? {
        return when {
            displayPath.startsWith("Downloads/") -> File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                displayPath.removePrefix("Downloads/"),
            )
            displayPath.startsWith("Music/") -> File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
                displayPath.removePrefix("Music/"),
            )
            else -> null
        }
    }

    data class DeviceDeleteAttempt(
        val deletedImmediately: Boolean,
        val pendingMediaStoreUri: Uri? = null,
    )

    fun deleteSavedEntry(context: Context, uriString: String?, displayPath: String? = null) {
        deleteEntryWithResult(context = context, uriString = uriString, displayPath = displayPath, filePath = null)
    }

    fun deleteEntryWithResult(
        context: Context,
        uriString: String?,
        displayPath: String? = null,
        filePath: String? = null,
    ): DeviceDeleteAttempt {
        var deletedAny = false
        var pendingMediaStore: Uri? = null

        if (!filePath.isNullOrBlank()) {
            val f = File(filePath)
            if (f.exists() && runCatching { f.delete() }.getOrDefault(false)) {
                deletedAny = true
                runCatching { MediaScannerConnection.scanFile(context, arrayOf(f.absolutePath), null, null) }
            }
        }

        if (!uriString.isNullOrBlank()) {
            val uri = runCatching { Uri.parse(uriString) }.getOrNull()
            when (uri?.scheme?.lowercase()) {
                "file" -> {
                    val f = uri.path?.let { File(it) }
                    if (f != null && f.exists() && runCatching { f.delete() }.getOrDefault(false)) {
                        deletedAny = true
                        runCatching { MediaScannerConnection.scanFile(context, arrayOf(f.absolutePath), null, null) }
                    }
                }
                "content" -> {
                    val isDoc = runCatching { DocumentsContract.isDocumentUri(context, uri) }.getOrDefault(false)
                    val deletedDirect = if (isDoc) {
                        runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }.getOrDefault(false) ||
                            runCatching { context.contentResolver.delete(uri, null, null) > 0 }.getOrDefault(false)
                    } else {
                        runCatching { context.contentResolver.delete(uri, null, null) > 0 }.getOrDefault(false)
                    }
                    if (deletedDirect) {
                        deletedAny = true
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                        uri.authority.equals("media", ignoreCase = true)
                    ) {
                        val stillExists = runCatching {
                            context.contentResolver.query(
                                uri,
                                arrayOf(MediaStore.MediaColumns._ID),
                                null,
                                null,
                                null,
                            )?.use { it.count > 0 } ?: false
                        }.getOrDefault(false)
                        if (stillExists) {
                            pendingMediaStore = uri
                        }
                    }
                }
            }
        }

        if (!displayPath.isNullOrBlank() && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            runCatching {
                resolveLegacyPublicFile(displayPath)?.takeIf { it.exists() }?.let { legacyFile ->
                    if (legacyFile.delete()) {
                        deletedAny = true
                        MediaScannerConnection.scanFile(context, arrayOf(legacyFile.absolutePath), null, null)
                    }
                }
            }
        }

        return DeviceDeleteAttempt(
            deletedImmediately = deletedAny,
            pendingMediaStoreUri = pendingMediaStore,
        )
    }

    fun listDownloadsSubfolderEntries(context: Context, subfolder: String): List<Pair<Uri, String>> {
        val cleanSub = cleanSubfolder(subfolder)
        if (cleanSub.isBlank()) return emptyList()
        val results = mutableListOf<Pair<Uri, String>>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val relPath = resolveRelativePath(cleanSub)
            runCatching {
                context.contentResolver.query(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    arrayOf(MediaStore.Downloads._ID, MediaStore.Downloads.DISPLAY_NAME),
                    "${MediaStore.Downloads.RELATIVE_PATH} = ? OR ${MediaStore.Downloads.RELATIVE_PATH} = ?",
                    arrayOf(relPath, "$relPath/"),
                    null,
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Downloads._ID)
                    val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Downloads.DISPLAY_NAME)
                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(idCol)
                        val name = cursor.getString(nameCol).orEmpty()
                        if (name.isNotBlank()) {
                            val itemUri = android.content.ContentUris.withAppendedId(
                                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                                id,
                            )
                            results.add(itemUri to name)
                        }
                    }
                }
            }
        } else {
            runCatching {
                val dir = File(
                    File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), ROOT_FOLDER_NAME),
                    cleanSub,
                )
                dir.listFiles()?.forEach { f ->
                    if (f.isFile && f.length() > 0L) {
                        results.add(Uri.fromFile(f) to f.name)
                    }
                }
            }
        }
        return results
    }

    fun deleteSubfolderIfEmpty(subfolder: String) {
        val cleanSub = cleanSubfolder(subfolder)
        if (cleanSub.isBlank()) return
        runCatching {
            val dir = File(
                File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), ROOT_FOLDER_NAME),
                cleanSub,
            )
            if (dir.isDirectory && dir.list().isNullOrEmpty()) {
                dir.delete()
            }
        }
        runCatching {
            val musicDir = File(
                File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), ROOT_FOLDER_NAME),
                cleanSub,
            )
            if (musicDir.isDirectory && musicDir.list().isNullOrEmpty()) {
                musicDir.delete()
            }
        }
    }

    private fun saveViaMediaStore(
        context: Context,
        fileName: String,
        mimeType: String,
        subfolder: String,
        overwriteExisting: Boolean = true,
        writer: (java.io.OutputStream) -> Unit,
    ): SavedMediaResult? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val resolver = context.contentResolver
        val relPath = resolveRelativePath(subfolder)

        val finalFileName = if (overwriteExisting) {
            val existingSelection =
                "${MediaStore.Downloads.DISPLAY_NAME} = ? AND (${MediaStore.Downloads.RELATIVE_PATH} = ? OR ${MediaStore.Downloads.RELATIVE_PATH} = ?)"
            runCatching {
                resolver.delete(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    existingSelection,
                    arrayOf(fileName, relPath, "$relPath/"),
                )
            }
            fileName
        } else {
            findAvailableMediaStoreFileName(resolver, MediaStore.Downloads.EXTERNAL_CONTENT_URI, relPath, fileName)
        }

        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, finalFileName)
            put(MediaStore.Downloads.MIME_TYPE, mimeType)
            put(MediaStore.Downloads.RELATIVE_PATH, relPath)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }

        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
        return try {
            resolver.openOutputStream(uri)?.use { out ->
                writer(out)
            } ?: throw IllegalStateException("Failed to open output stream for $finalFileName")

            val doneValues = ContentValues().apply {
                put(MediaStore.Downloads.IS_PENDING, 0)
            }
            resolver.update(uri, doneValues, null, null)
            SavedMediaResult(resolveDisplayPath(subfolder, finalFileName), uri.toString())
        } catch (t: Throwable) {
            resolver.delete(uri, null, null)
            throw t
        }
    }
}
