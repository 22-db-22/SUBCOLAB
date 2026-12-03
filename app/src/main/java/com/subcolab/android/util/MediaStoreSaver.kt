package com.subcolab.android.util

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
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
            .replace(Regex("[^A-Za-z0-9._-]+"), "_")
            .trim('_', '.', '-')
            .replace(Regex("_+"), "_")
        if (cleaned.isBlank()) return "SUBCOLAB_Video"
        if (cleaned.length <= 40) return cleaned
        val cut = cleaned.take(40).substringBeforeLast('_')
        return (if (cut.length >= 12) cut else cleaned.take(40)).trim('_').ifBlank { "SUBCOLAB_Video" }
    }

    fun sanitizeFileStem(raw: String): String {
        val cleaned = raw
            .replace(Regex("[/\\\\:*?\"<>|\\x00-\\x1F]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .trim('.')
        return cleaned.take(80).trim().ifBlank { "SUBCOLAB_Media" }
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
        subfolder.trim().trim('/').replace(Regex("[^A-Za-z0-9._-]+"), "_").trim('_')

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

    fun saveTextFile(
        context: Context,
        fileName: String,
        mimeType: String,
        content: String,
        subfolder: String = "",
    ): SavedMediaResult? {
        if (content.isBlank()) return null
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            saveViaMediaStore(context, fileName, mimeType, subfolder) { output ->
                output.write(content.toByteArray(Charsets.UTF_8))
            }
        } else {
            val baseDir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                ROOT_FOLDER_NAME,
            )
            val targetDir = if (subfolder.isNotBlank()) File(baseDir, subfolder) else baseDir
            targetDir.mkdirs()
            val out = File(targetDir, fileName)
            out.writeText(content, Charsets.UTF_8)
            SavedMediaResult(resolveDisplayPath(subfolder, fileName), Uri.fromFile(out).toString())
        }
    }

    fun saveBinaryFile(
        context: Context,
        sourceFile: File,
        targetFileName: String,
        mimeType: String = "video/mp4",
        subfolder: String = "",
    ): SavedMediaResult? {
        if (!sourceFile.exists() || sourceFile.length() == 0L) return null
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            saveViaMediaStore(context, targetFileName, mimeType, subfolder) { output ->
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
            val out = File(targetDir, targetFileName)
            sourceFile.copyTo(out, overwrite = true)
            SavedMediaResult(resolveDisplayPath(subfolder, targetFileName), Uri.fromFile(out).toString())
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
    ): SavedMediaResult? {
        if (!sourceFile.exists() || sourceFile.length() == 0L) return null
        val cleanTitle = title?.trim()?.takeIf { it.isNotBlank() }
            ?: targetFileName.substringBeforeLast('.')
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val relPath = resolveMusicRelativePath(subfolder)
            val existingSelection =
                "${MediaStore.Audio.Media.DISPLAY_NAME} = ? AND ${MediaStore.Audio.Media.RELATIVE_PATH} = ?"
            runCatching {
                resolver.delete(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    existingSelection,
                    arrayOf(targetFileName, "$relPath/"),
                )
            }
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, targetFileName)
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
                } ?: throw IllegalStateException("Failed to open Music output stream for $targetFileName")
                val doneValues = ContentValues().apply {
                    put(MediaStore.Audio.Media.IS_PENDING, 0)
                }
                resolver.update(uri, doneValues, null, null)
                SavedMediaResult(resolveMusicDisplayPath(subfolder, targetFileName), uri.toString())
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
            val out = File(targetDir, targetFileName)
            sourceFile.copyTo(out, overwrite = true)
            MediaScannerConnection.scanFile(context, arrayOf(out.absolutePath), arrayOf(mimeType), null)
            SavedMediaResult(resolveMusicDisplayPath(subfolder, targetFileName), Uri.fromFile(out).toString())
        }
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

    fun deleteSavedEntry(context: Context, uriString: String?, displayPath: String? = null) {
        if (!uriString.isNullOrBlank()) {
            runCatching {
                val uri = Uri.parse(uriString)
                when (uri.scheme) {
                    "content" -> context.contentResolver.delete(uri, null, null)
                    "file" -> uri.path?.let { File(it).delete() }
                    else -> Unit
                }
            }
        }
        if (!displayPath.isNullOrBlank() && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            runCatching {
                resolveLegacyPublicFile(displayPath)?.takeIf { it.exists() }?.delete()
            }
        }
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
        writer: (java.io.OutputStream) -> Unit,
    ): SavedMediaResult? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val resolver = context.contentResolver
        val relPath = resolveRelativePath(subfolder)

        // Remove any previous copy with the same display name in this subfolder
        val existingSelection = "${MediaStore.Downloads.DISPLAY_NAME} = ? AND ${MediaStore.Downloads.RELATIVE_PATH} = ?"
        resolver.delete(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            existingSelection,
            arrayOf(fileName, "$relPath/"),
        )

        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(MediaStore.Downloads.MIME_TYPE, mimeType)
            put(MediaStore.Downloads.RELATIVE_PATH, relPath)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }

        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
        return try {
            resolver.openOutputStream(uri)?.use { out ->
                writer(out)
            } ?: throw IllegalStateException("Failed to open output stream for $fileName")

            val doneValues = ContentValues().apply {
                put(MediaStore.Downloads.IS_PENDING, 0)
            }
            resolver.update(uri, doneValues, null, null)
            SavedMediaResult(resolveDisplayPath(subfolder, fileName), uri.toString())
        } catch (t: Throwable) {
            resolver.delete(uri, null, null)
            throw t
        }
    }
}
