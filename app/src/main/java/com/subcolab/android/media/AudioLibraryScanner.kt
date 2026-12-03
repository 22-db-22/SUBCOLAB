package com.subcolab.android.media

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import com.subcolab.android.model.AudioTrackItem
import com.subcolab.android.model.SavedAudioFolder
import com.subcolab.android.model.SavedPack
import com.subcolab.android.util.AppLogger
import com.subcolab.android.util.ThumbnailHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Combines SUBCOLAB-downloaded music tracks ([SavedPack]s with audio) and user-added
 * custom device folders (via Storage Access Framework [DocumentsContract] recursive traversal)
 * into a unified [AudioTrackItem] list for the Audio Music Player tab.
 */
object AudioLibraryScanner {

    private const val TAG = "AudioLibraryScanner"

    private val AUDIO_EXTENSIONS = setOf(
        "opus", "ogg", "oga", "flac", "mp3", "m4a", "aac", "wav", "alac", "aiff", "webm", "wma",
    )

    fun resolveTreeFolderDisplayName(uri: Uri): String {
        val rawDocId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull().orEmpty()
        val tail = rawDocId.substringAfterLast(':', rawDocId).substringAfterLast('/')
        return tail.ifBlank { uri.lastPathSegment?.substringAfterLast('/') ?: "Music Folder" }
    }

    fun isPlayableUriOrPath(context: Context, uriString: String?, filePath: String?): Boolean {
        if (!filePath.isNullOrBlank()) {
            val f = File(filePath)
            if (f.exists() && f.length() > 0L) return true
        }
        val raw = uriString?.takeIf { it.isNotBlank() } ?: return false
        val uri = runCatching { Uri.parse(raw) }.getOrNull() ?: return false
        return when (uri.scheme) {
            "file" -> uri.path?.let { File(it).let { f -> f.exists() && f.length() > 0L } } ?: false
            "content" -> runCatching {
                context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length != 0L } ?: false
            }.getOrDefault(false)
            else -> false
        }
    }

    suspend fun buildUnifiedAudioLibrary(
        context: Context,
        savedPacks: List<SavedPack>,
        customFolders: List<SavedAudioFolder>,
    ): List<AudioTrackItem> = withContext(Dispatchers.IO) {
        val result = ArrayList<AudioTrackItem>()
        val seenUris = HashSet<String>()

        // 1. All SUBCOLAB completed audio packs first (newest first, as stored in savedPacks)
        for (pack in savedPacks) {
            if (pack.isCancelled || pack.isError || !pack.hasAudioTrack) continue
            val playableUri = pack.audioUriString?.takeIf { isPlayableUriOrPath(context, it, null) }
                ?: pack.internalAudioPath?.takeIf { isPlayableUriOrPath(context, null, it) }
                ?: continue
            seenUris.add(playableUri)
            val thumb = ThumbnailHelper.thumbPathIfExists(context, pack.effectiveId, pack.thumbnailPath)
            var durationMs = pack.durationMs
            if (durationMs <= 0L) {
                durationMs = readDurationQuick(context, playableUri)
            }
            val derivedFolderLabel = pack.audioDisplayPath
                ?.substringBeforeLast('/', "")
                ?.takeIf { it.isNotBlank() }
                ?: "Music/SUBCOLAB"
            result.add(
                AudioTrackItem(
                    id = "pack:${pack.effectiveId}",
                    title = pack.displayName,
                    artist = pack.artist,
                    album = pack.album,
                    durationMs = durationMs,
                    uriString = playableUri,
                    filePath = pack.internalAudioPath,
                    coverArtPath = thumb,
                    ext = pack.audioExt ?: "opus",
                    qualityLabel = pack.audioQualityLabel,
                    sourceUrl = pack.sourceUrl.takeIf { !pack.isLocalVideo && it.startsWith("http") },
                    packId = pack.effectiveId,
                    lyricsPath = pack.effectiveLyricsPath,
                    isFromSubcolab = true,
                    folderLabel = derivedFolderLabel,
                    playlistGroupName = pack.playlistGroupName,
                    createdAtMs = pack.createdAtMs,
                ),
            )
        }

        // 2. Custom SAF folders added in Settings (recursively walk subdirectories)
        val cacheCoverDir = File(context.cacheDir, "audio_art_cache").apply { mkdirs() }
        for (folder in customFolders) {
            val treeUri = runCatching { Uri.parse(folder.treeUriString) }.getOrNull() ?: continue
            val scanned = scanSafTreeRecursively(
                context = context,
                treeUri = treeUri,
                folderLabel = folder.displayName,
                cacheCoverDir = cacheCoverDir,
                seenUris = seenUris,
            )
            result.addAll(scanned)
        }

        result
    }

    private fun scanSafTreeRecursively(
        context: Context,
        treeUri: Uri,
        folderLabel: String,
        cacheCoverDir: File,
        seenUris: MutableSet<String>,
        maxFiles: Int = 500,
    ): List<AudioTrackItem> {
        val resolver = context.contentResolver
        val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: return emptyList()
        val found = ArrayList<AudioTrackItem>()
        val queue = ArrayDeque<String>()
        queue.add(rootDocId)
        val visitedDirs = HashSet<String>()

        while (queue.isNotEmpty() && found.size < maxFiles) {
            val dirDocId = queue.removeFirst()
            if (!visitedDirs.add(dirDocId)) continue
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, dirDocId)
            runCatching {
                resolver.query(
                    childrenUri,
                    arrayOf(
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                        DocumentsContract.Document.COLUMN_MIME_TYPE,
                        DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                    ),
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    val idIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

                    while (cursor.moveToNext() && found.size < maxFiles) {
                        val docId = cursor.getString(idIdx) ?: continue
                        val displayName = cursor.getString(nameIdx) ?: continue
                        val mime = cursor.getString(mimeIdx).orEmpty()
                        val modified = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else 0L

                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            queue.add(docId)
                            continue
                        }
                        val ext = displayName.substringAfterLast('.', "").lowercase()
                        val isAudio = mime.startsWith("audio/") || ext in AUDIO_EXTENSIONS
                        if (!isAudio) continue

                        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                        val docUriStr = docUri.toString()
                        if (!seenUris.add(docUriStr)) continue

                        val trackId = "local:${docUriStr.hashCode().toUInt().toString(16)}"
                        val fallbackTitle = displayName.substringBeforeLast('.', displayName)
                            .ifBlank { displayName }
                        val meta = extractMetadataAndArt(
                            context = context,
                            uri = docUri,
                            fallbackTitle = fallbackTitle,
                            cacheCoverFile = File(cacheCoverDir, "$trackId.jpg"),
                        )
                        found.add(
                            AudioTrackItem(
                                id = trackId,
                                title = meta.title,
                                artist = meta.artist,
                                album = meta.album,
                                durationMs = meta.durationMs,
                                uriString = docUriStr,
                                filePath = null,
                                coverArtPath = meta.coverPath,
                                ext = ext.ifBlank { "audio" },
                                qualityLabel = ext.uppercase().ifBlank { "LOCAL" },
                                sourceUrl = null,
                                packId = null,
                                lyricsPath = null,
                                isFromSubcolab = false,
                                folderLabel = folderLabel,
                                playlistGroupName = null,
                                createdAtMs = modified,
                            ),
                        )
                    }
                }
            }.onFailure { err ->
                AppLogger.w(TAG, "SAF scan error for $dirDocId: ${err.message}")
            }
        }
        return found
    }

    private data class ExtractedMeta(
        val title: String,
        val artist: String?,
        val album: String?,
        val durationMs: Long,
        val coverPath: String?,
    )

    private fun extractMetadataAndArt(
        context: Context,
        uri: Uri,
        fallbackTitle: String,
        cacheCoverFile: File,
    ): ExtractedMeta {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?.trim()?.takeIf { it.isNotBlank() } ?: fallbackTitle
            val artist = listOf(
                MediaMetadataRetriever.METADATA_KEY_ARTIST,
                MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST,
                MediaMetadataRetriever.METADATA_KEY_AUTHOR,
            ).firstNotNullOfOrNull { key ->
                retriever.extractMetadata(key)?.trim()?.takeIf { it.isNotBlank() }
            }
            val album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                ?.trim()?.takeIf { it.isNotBlank() }
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L

            var coverPath: String? = cacheCoverFile.takeIf { it.exists() && it.length() > 0L }?.absolutePath
            if (coverPath == null) {
                val artBytes = retriever.embeddedPicture
                if (artBytes != null && artBytes.isNotEmpty()) {
                    runCatching {
                        FileOutputStream(cacheCoverFile).use { it.write(artBytes) }
                        if (cacheCoverFile.length() > 0L) {
                            coverPath = cacheCoverFile.absolutePath
                        }
                    }
                }
            }
            ExtractedMeta(title, artist, album, durationMs, coverPath)
        } catch (_: Throwable) {
            ExtractedMeta(fallbackTitle, null, null, 0L, null)
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun readDurationQuick(context: Context, uriString: String): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            val uri = Uri.parse(uriString)
            if (uri.scheme == "content") {
                retriever.setDataSource(context, uri)
            } else {
                retriever.setDataSource(uri.path ?: uriString)
            }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
        } catch (_: Throwable) {
            0L
        } finally {
            runCatching { retriever.release() }
        }
    }
}
