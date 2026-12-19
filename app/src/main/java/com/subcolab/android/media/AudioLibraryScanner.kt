package com.subcolab.android.media

import android.content.ContentUris
import android.content.Context
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.subcolab.android.data.AppPrivateStateStore
import com.subcolab.android.model.AudioLibraryHelpers
import com.subcolab.android.model.AudioTrackItem
import com.subcolab.android.model.LibraryPrefsState
import com.subcolab.android.model.SavedAudioFolder
import com.subcolab.android.model.SavedPack
import com.subcolab.android.util.AppLogger
import com.subcolab.android.util.MediaDateFormatter
import com.subcolab.android.util.ThumbnailHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Combines SUBCOLAB-downloaded music tracks ([SavedPack]s with audio), built-in `Music/SUBCOLAB`
 * MediaStore / storage files (so manually moved tracks show up on Rescan), and user-added
 * custom device folders (via Storage Access Framework [DocumentsContract] recursive traversal)
 * into a deduplicated unified [AudioTrackItem] list for the Audio Music Player tab.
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

    internal fun canonicalFileKey(displayNameOrPath: String?, sizeBytes: Long): String? {
        val fileName = displayNameOrPath
            ?.substringAfterLast('/')
            ?.substringAfterLast('\\')
            ?.trim()
            ?.lowercase()
            .orEmpty()
        if (fileName.isBlank() || sizeBytes <= 0L) return null
        return "$fileName|$sizeBytes"
    }

    internal fun canonicalStemDurationKey(titleOrName: String?, durationMs: Long): String? {
        val raw = titleOrName?.substringAfterLast('/')?.substringAfterLast('\\')?.trim().orEmpty()
        if (raw.isBlank() || durationMs <= 0L) return null
        val dotIdx = raw.lastIndexOf('.')
        val stemRaw = if (dotIdx > 0 && (raw.length - dotIdx) in 2..6 &&
            raw.substring(dotIdx + 1).lowercase() in AUDIO_EXTENSIONS
        ) {
            raw.substring(0, dotIdx)
        } else {
            raw
        }
        val stem = stemRaw
            .replace('_', ' ')
            .replace(Regex("\\s+"), " ")
            .trim()
            .lowercase()
        if (stem.isBlank()) return null
        val secBucket = durationMs / 1000L
        return "$stem|$secBucket"
    }

    internal fun isDuplicateTrack(
        uriString: String,
        fileName: String?,
        sizeBytes: Long,
        title: String?,
        durationMs: Long,
        seenUris: MutableSet<String>,
        seenCanonicalKeys: MutableSet<String>,
        seenStemDurationKeys: MutableSet<String>,
    ): Boolean {
        if (uriString.isNotBlank() && uriString in seenUris) return true
        val fileKey = canonicalFileKey(fileName, sizeBytes)
        if (fileKey != null && fileKey in seenCanonicalKeys) return true
        val fileStemKey = canonicalStemDurationKey(fileName, durationMs)
        if (fileStemKey != null && fileStemKey in seenStemDurationKeys) return true
        val titleStemKey = canonicalStemDurationKey(title, durationMs)
        if (titleStemKey != null && titleStemKey in seenStemDurationKeys) return true

        if (uriString.isNotBlank()) seenUris.add(uriString)
        if (fileKey != null) seenCanonicalKeys.add(fileKey)
        if (fileStemKey != null) seenStemDurationKeys.add(fileStemKey)
        if (titleStemKey != null) seenStemDurationKeys.add(titleStemKey)
        return false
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

    fun applyLibraryPrefsAndFilter(
        tracks: List<AudioTrackItem>,
        prefs: LibraryPrefsState,
    ): List<AudioTrackItem> {
        if (tracks.isEmpty()) return tracks
        return tracks.mapNotNull { track ->
            val keys = AppPrivateStateStore.buildTrackMatchKeys(track)
            if (keys.any { it in prefs.hiddenAudioKeys }) {
                return@mapNotNull null
            }
            val isPod = keys.any { it in prefs.podcastKeys }
            val resumeEntry = if (isPod) {
                keys.firstNotNullOfOrNull { prefs.podcastResume[it] }
            } else null
            val validResumeMs = if (resumeEntry != null && !resumeEntry.completed) {
                AppPrivateStateStore.resolveValidResumePositionMs(
                    resumeEntry.positionMs,
                    maxOf(track.durationMs, resumeEntry.durationMs),
                )
            } else 0L
            val recentAtMs = if (!isPod && keys.none { it in prefs.removedRecentKeys }) {
                keys.mapNotNull { prefs.recentTracks[it] }.maxOrNull() ?: 0L
            } else 0L
            val metaOverride = AudioLibraryHelpers.findMetadataOverride(keys, prefs.metadataOverrides)
            val baseTrack = AudioLibraryHelpers.applyMetadataOverride(track, metaOverride)
            baseTrack.copy(
                isPodcast = isPod,
                resumePositionMs = validResumeMs,
                lastPlayedAtMs = resumeEntry?.updatedAtMs ?: recentAtMs,
                isPodcastCompleted = resumeEntry?.completed == true,
                matchKeys = keys,
            )
        }
    }

    suspend fun scanRawAudioLibrary(
        context: Context,
        savedPacks: List<SavedPack>,
        customFolders: List<SavedAudioFolder>,
    ): List<AudioTrackItem> = withContext(Dispatchers.IO) {
        val result = ArrayList<AudioTrackItem>()
        val seenUris = HashSet<String>()
        val seenCanonicalKeys = HashSet<String>()
        val seenStemDurationKeys = HashSet<String>()

        // 1. All SUBCOLAB completed audio packs first (newest first, preserving full 3-dot pack actions)
        for (pack in savedPacks) {
            if (pack.isHiddenInVault || pack.isCancelled || pack.isError || !pack.hasAudioTrack) continue
            val playableUri = pack.audioUriString?.takeIf { isPlayableUriOrPath(context, it, null) }
                ?: pack.internalAudioPath?.takeIf { isPlayableUriOrPath(context, null, it) }
                ?: continue
            seenUris.add(playableUri)

            val (resolvedName, resolvedSize) = resolveUriDisplayNameAndSize(context, playableUri, pack.internalAudioPath)
            val fileName = resolvedName ?: pack.audioDisplayPath?.substringAfterLast('/')
            canonicalFileKey(fileName, resolvedSize)?.let { seenCanonicalKeys.add(it) }

            val thumb = ThumbnailHelper.thumbPathIfExists(context, pack.effectiveId, pack.thumbnailPath)
            var durationMs = pack.durationMs
            if (durationMs <= 0L) {
                durationMs = readDurationQuick(context, playableUri)
            }
            canonicalStemDurationKey(fileName, durationMs)?.let { seenStemDurationKeys.add(it) }
            canonicalStemDurationKey(pack.displayName, durationMs)?.let { seenStemDurationKeys.add(it) }

            val derivedFolderLabel = pack.audioDisplayPath
                ?.substringBeforeLast('/', "")
                ?.takeIf { it.isNotBlank() }
                ?: "Music/SUBCOLAB"
            val item = AudioTrackItem(
                id = "pack:${pack.effectiveId}",
                title = pack.displayName,
                artist = pack.artist,
                album = pack.album,
                year = pack.uploadYear,
                uploadDate = pack.uploadDate,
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
            )
            result.add(
                item.copy(
                    matchKeys = AppPrivateStateStore.buildTrackMatchKeys(
                        trackId = item.id,
                        uriString = item.uriString,
                        filePath = item.filePath,
                        title = item.title,
                        durationMs = item.durationMs,
                        packId = item.packId,
                        fileSizeBytes = resolvedSize,
                    ),
                ),
            )
        }

        val cacheCoverDir = File(context.cacheDir, "audio_art_cache").apply { mkdirs() }

        // 2. Built-in Music/SUBCOLAB folder scan (picks up files manually moved/copied into Music/SUBCOLAB)
        val builtInTracks = scanBuiltInMusicSubcolab(
            context = context,
            cacheCoverDir = cacheCoverDir,
            seenUris = seenUris,
            seenCanonicalKeys = seenCanonicalKeys,
            seenStemDurationKeys = seenStemDurationKeys,
        ).map { tr -> tr.copy(matchKeys = AppPrivateStateStore.buildTrackMatchKeys(tr)) }
        result.addAll(builtInTracks)

        // 3. Custom SAF folders added in Settings (recursively walk subdirectories, deduping SUBCOLAB copies)
        for (folder in customFolders) {
            val treeUri = runCatching { Uri.parse(folder.treeUriString) }.getOrNull() ?: continue
            val scanned = scanSafTreeRecursively(
                context = context,
                treeUri = treeUri,
                folderLabel = folder.displayName,
                cacheCoverDir = cacheCoverDir,
                seenUris = seenUris,
                seenCanonicalKeys = seenCanonicalKeys,
                seenStemDurationKeys = seenStemDurationKeys,
            ).map { tr -> tr.copy(matchKeys = AppPrivateStateStore.buildTrackMatchKeys(tr)) }
            result.addAll(scanned)
        }

        result
    }

    suspend fun buildUnifiedAudioLibrary(
        context: Context,
        savedPacks: List<SavedPack>,
        customFolders: List<SavedAudioFolder>,
        libraryPrefs: LibraryPrefsState = LibraryPrefsState(),
    ): List<AudioTrackItem> = withContext(Dispatchers.IO) {
        val raw = scanRawAudioLibrary(context, savedPacks, customFolders)
        applyLibraryPrefsAndFilter(raw, libraryPrefs)
    }

    private fun resolveUriDisplayNameAndSize(
        context: Context,
        uriString: String,
        internalPath: String?,
    ): Pair<String?, Long> {
        if (!internalPath.isNullOrBlank()) {
            val f = File(internalPath)
            if (f.exists() && f.length() > 0L) {
                return f.name to f.length()
            }
        }
        val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return null to 0L
        if (uri.scheme == "file") {
            val f = uri.path?.let { File(it) }
            if (f != null && f.exists()) return f.name to f.length()
            return null to 0L
        }
        if (uri.scheme == "content") {
            return runCatching {
                var name: String? = null
                var size = 0L
                context.contentResolver.query(
                    uri,
                    arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (nameIdx >= 0 && !cursor.isNull(nameIdx)) name = cursor.getString(nameIdx)?.trim()
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
                    }
                }
                if (size <= 0L) {
                    size = context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: 0L
                }
                name to size
            }.getOrDefault(null to 0L)
        }
        return null to 0L
    }

    private fun scanBuiltInMusicSubcolab(
        context: Context,
        cacheCoverDir: File,
        seenUris: MutableSet<String>,
        seenCanonicalKeys: MutableSet<String>,
        seenStemDurationKeys: MutableSet<String>,
    ): List<AudioTrackItem> {
        val found = ArrayList<AudioTrackItem>()

        // Request MediaScanner to index any newly moved files under public Music/SUBCOLAB if accessible
        val publicSubcolabDir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
            "SUBCOLAB",
        )
        if (publicSubcolabDir.exists() && publicSubcolabDir.isDirectory) {
            val directFiles = runCatching {
                publicSubcolabDir.walkTopDown()
                    .filter { it.isFile && it.length() > 0L && it.extension.lowercase() in AUDIO_EXTENSIONS }
                    .toList()
            }.getOrDefault(emptyList())

            if (directFiles.isNotEmpty()) {
                runCatching {
                    MediaScannerConnection.scanFile(
                        context,
                        directFiles.map { it.absolutePath }.toTypedArray(),
                        null,
                        null,
                    )
                }
            }

            // Direct readable file scan (works immediately even before MediaScanner finishes)
            for (file in directFiles) {
                val fileKey = canonicalFileKey(file.name, file.length())
                if (fileKey != null && fileKey in seenCanonicalKeys) continue
                val uriStr = Uri.fromFile(file).toString()
                if (uriStr in seenUris) continue

                val trackId = "local:${uriStr.hashCode().toUInt().toString(16)}"
                val fallbackTitle = file.nameWithoutExtension.ifBlank { file.name }
                val meta = extractMetadataAndArt(
                    context = context,
                    uri = Uri.fromFile(file),
                    fallbackTitle = fallbackTitle,
                    cacheCoverFile = File(cacheCoverDir, "$trackId.jpg"),
                )
                if (isDuplicateTrack(
                        uriString = uriStr,
                        fileName = file.name,
                        sizeBytes = file.length(),
                        title = meta.title,
                        durationMs = meta.durationMs,
                        seenUris = seenUris,
                        seenCanonicalKeys = seenCanonicalKeys,
                        seenStemDurationKeys = seenStemDurationKeys,
                    )
                ) {
                    continue
                }
                val relParent = runCatching {
                    val rel = file.parentFile?.relativeTo(publicSubcolabDir)?.path.orEmpty()
                    if (rel.isBlank() || rel == ".") "Music/SUBCOLAB" else "Music/SUBCOLAB/$rel"
                }.getOrDefault("Music/SUBCOLAB")

                found.add(
                    AudioTrackItem(
                        id = trackId,
                        title = meta.title,
                        artist = meta.artist,
                        album = meta.album,
                        year = meta.year,
                        durationMs = meta.durationMs,
                        uriString = uriStr,
                        filePath = file.absolutePath,
                        coverArtPath = meta.coverPath,
                        ext = file.extension.lowercase().ifBlank { "audio" },
                        qualityLabel = file.extension.uppercase().ifBlank { "LOCAL" },
                        sourceUrl = null,
                        packId = null,
                        lyricsPath = null,
                        isFromSubcolab = false,
                        folderLabel = relParent,
                        playlistGroupName = null,
                        createdAtMs = file.lastModified(),
                    ),
                )
            }
        }

        // MediaStore query for Music/SUBCOLAB (captures files moved in by any file manager on API 29+ when READ_MEDIA_AUDIO granted)
        runCatching {
            val resolver = context.contentResolver
            val projection = buildList {
                add(MediaStore.Audio.Media._ID)
                add(MediaStore.Audio.Media.DISPLAY_NAME)
                add(MediaStore.Audio.Media.MIME_TYPE)
                add(MediaStore.Audio.Media.TITLE)
                add(MediaStore.Audio.Media.ARTIST)
                add(MediaStore.Audio.Media.ALBUM)
                add(MediaStore.Audio.Media.DURATION)
                add(MediaStore.Audio.Media.SIZE)
                add(MediaStore.Audio.Media.DATE_MODIFIED)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    add(MediaStore.MediaColumns.RELATIVE_PATH)
                }
            }.toTypedArray()

            val (selection, selArgs) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?" to arrayOf("Music/SUBCOLAB%")
            } else {
                "${MediaStore.MediaColumns.DATA} LIKE ?" to arrayOf("%/Music/SUBCOLAB/%")
            }

            resolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                selArgs,
                "${MediaStore.Audio.Media.DATE_MODIFIED} DESC",
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val nameIdx = cursor.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
                val titleIdx = cursor.getColumnIndex(MediaStore.Audio.Media.TITLE)
                val artistIdx = cursor.getColumnIndex(MediaStore.Audio.Media.ARTIST)
                val albumIdx = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM)
                val durIdx = cursor.getColumnIndex(MediaStore.Audio.Media.DURATION)
                val sizeIdx = cursor.getColumnIndex(MediaStore.Audio.Media.SIZE)
                val modIdx = cursor.getColumnIndex(MediaStore.Audio.Media.DATE_MODIFIED)
                val relIdx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                } else -1

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idIdx)
                    val contentUri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
                    val uriStr = contentUri.toString()
                    val displayName = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else ""
                    val sizeBytes = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                    val quickFileKey = canonicalFileKey(displayName, sizeBytes)
                    if (uriStr in seenUris || (quickFileKey != null && quickFileKey in seenCanonicalKeys)) continue

                    val ext = displayName.substringAfterLast('.', "").lowercase()
                    if (ext.isNotBlank() && ext !in AUDIO_EXTENSIONS) {
                        val mime = cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)).orEmpty()
                        if (!mime.startsWith("audio/")) continue
                    }

                    val fallbackTitle = displayName.substringBeforeLast('.', displayName).ifBlank { "Audio Track" }
                    val rawTitle = if (titleIdx >= 0) cursor.getString(titleIdx)?.trim() else null
                    val rawArtist = if (artistIdx >= 0) cursor.getString(artistIdx)?.trim()
                        ?.takeUnless { it.equals("<unknown>", ignoreCase = true) } else null
                    val rawAlbum = if (albumIdx >= 0) cursor.getString(albumIdx)?.trim()
                        ?.takeUnless { it.equals("<unknown>", ignoreCase = true) } else null
                    val msDur = if (durIdx >= 0 && !cursor.isNull(durIdx)) cursor.getLong(durIdx) else 0L
                    val modifiedSec = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else 0L
                    val relFolder = if (relIdx >= 0) cursor.getString(relIdx)?.trimEnd('/')?.takeIf { it.isNotBlank() } else null

                    val trackId = "local:${uriStr.hashCode().toUInt().toString(16)}"
                    val meta = extractMetadataAndArt(
                        context = context,
                        uri = contentUri,
                        fallbackTitle = rawTitle?.takeIf { it.isNotBlank() } ?: fallbackTitle,
                        cacheCoverFile = File(cacheCoverDir, "$trackId.jpg"),
                    )
                    val finalDuration = if (meta.durationMs > 0L) meta.durationMs else msDur
                    if (isDuplicateTrack(
                            uriString = uriStr,
                            fileName = displayName,
                            sizeBytes = sizeBytes,
                            title = meta.title,
                            durationMs = finalDuration,
                            seenUris = seenUris,
                            seenCanonicalKeys = seenCanonicalKeys,
                            seenStemDurationKeys = seenStemDurationKeys,
                        )
                    ) {
                        continue
                    }

                    found.add(
                        AudioTrackItem(
                            id = trackId,
                            title = meta.title,
                            artist = meta.artist ?: rawArtist,
                            album = meta.album ?: rawAlbum,
                            year = meta.year,
                            uploadDate = meta.uploadDate,
                            durationMs = finalDuration,
                            uriString = uriStr,
                            filePath = null,
                            coverArtPath = meta.coverPath,
                            ext = ext.ifBlank { "audio" },
                            qualityLabel = ext.uppercase().ifBlank { "LOCAL" },
                            sourceUrl = null,
                            packId = null,
                            lyricsPath = null,
                            isFromSubcolab = false,
                            folderLabel = relFolder ?: "Music/SUBCOLAB",
                            playlistGroupName = null,
                            createdAtMs = modifiedSec * 1000L,
                        ),
                    )
                }
            }
        }.onFailure { err ->
            AppLogger.w(TAG, "Built-in Music/SUBCOLAB MediaStore scan skipped: ${err.message}")
        }

        return found
    }

    private fun scanSafTreeRecursively(
        context: Context,
        treeUri: Uri,
        folderLabel: String,
        cacheCoverDir: File,
        seenUris: MutableSet<String>,
        seenCanonicalKeys: MutableSet<String>,
        seenStemDurationKeys: MutableSet<String>,
        maxFiles: Int = 500,
    ): List<AudioTrackItem> {
        val resolver = context.contentResolver
        val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: return emptyList()
        val found = ArrayList<AudioTrackItem>()
        val queue = ArrayDeque<Pair<String, String>>()
        queue.add(rootDocId to folderLabel)
        val visitedDirs = HashSet<String>()

        while (queue.isNotEmpty() && found.size < maxFiles) {
            val (dirDocId, currentFolderLabel) = queue.removeFirst()
            if (!visitedDirs.add(dirDocId)) continue
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, dirDocId)
            runCatching {
                resolver.query(
                    childrenUri,
                    arrayOf(
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                        DocumentsContract.Document.COLUMN_MIME_TYPE,
                        DocumentsContract.Document.COLUMN_SIZE,
                        DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                    ),
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    val idIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                    val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

                    while (cursor.moveToNext() && found.size < maxFiles) {
                        val docId = cursor.getString(idIdx) ?: continue
                        val displayName = cursor.getString(nameIdx) ?: continue
                        val mime = cursor.getString(mimeIdx).orEmpty()
                        val sizeBytes = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                        val modified = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else 0L

                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            queue.add(docId to "$currentFolderLabel/$displayName")
                            continue
                        }
                        val ext = displayName.substringAfterLast('.', "").lowercase()
                        val isAudio = mime.startsWith("audio/") || ext in AUDIO_EXTENSIONS
                        if (!isAudio) continue

                        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                        val docUriStr = docUri.toString()

                        // Fast pre-check BEFORE heavy MediaMetadataRetriever when URI or (filename, exactSize) matches!
                        val quickKey = canonicalFileKey(displayName, sizeBytes)
                        if (docUriStr in seenUris || (quickKey != null && quickKey in seenCanonicalKeys)) {
                            continue
                        }

                        val trackId = "local:${docUriStr.hashCode().toUInt().toString(16)}"
                        val fallbackTitle = displayName.substringBeforeLast('.', displayName)
                            .ifBlank { displayName }
                        val meta = extractMetadataAndArt(
                            context = context,
                            uri = docUri,
                            fallbackTitle = fallbackTitle,
                            cacheCoverFile = File(cacheCoverDir, "$trackId.jpg"),
                        )

                        if (isDuplicateTrack(
                                uriString = docUriStr,
                                fileName = displayName,
                                sizeBytes = sizeBytes,
                                title = meta.title,
                                durationMs = meta.durationMs,
                                seenUris = seenUris,
                                seenCanonicalKeys = seenCanonicalKeys,
                                seenStemDurationKeys = seenStemDurationKeys,
                            )
                        ) {
                            continue
                        }

                        found.add(
                            AudioTrackItem(
                                id = trackId,
                                title = meta.title,
                                artist = meta.artist,
                                album = meta.album,
                                year = meta.year,
                                uploadDate = meta.uploadDate,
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
                                folderLabel = currentFolderLabel,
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
        val year: String?,
        val uploadDate: String?,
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
            if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
                retriever.setDataSource(uri.path)
            } else {
                retriever.setDataSource(context, uri)
            }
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
            val rawDateTag = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE)
            val parsedUploadDate = MediaDateFormatter.parseEmbeddedTagDate(rawDateTag)
            val year = listOf(
                MediaMetadataRetriever.METADATA_KEY_YEAR,
                MediaMetadataRetriever.METADATA_KEY_DATE,
            ).firstNotNullOfOrNull { key ->
                retriever.extractMetadata(key)?.trim()?.take(4)?.takeIf { yr ->
                    yr.length == 4 && yr.all { it.isDigit() }
                }
            } ?: parsedUploadDate?.take(4)?.takeIf { it.length == 4 && it.all(Char::isDigit) }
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
            ExtractedMeta(title, artist, album, year, parsedUploadDate, durationMs, coverPath)
        } catch (_: Throwable) {
            ExtractedMeta(fallbackTitle, null, null, null, null, 0L, null)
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
