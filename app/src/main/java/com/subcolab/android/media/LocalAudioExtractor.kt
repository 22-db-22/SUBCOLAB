package com.subcolab.android.media

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import com.subcolab.android.data.AppPrivateStateStore
import com.subcolab.android.util.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.UUID

data class ExtractedLocalAudio(
    val audioFile: File,
    val displayTitle: String,
    val titleSlug: String,
)

data class LocalMediaProbe(
    val hasVideo: Boolean,
    val hasAudio: Boolean,
    val mimeType: String?,
    val displayName: String,
    val durationMs: Long,
)

/**
 * Extracts a compact audio track from any user-picked device/Drive video URI
 * or an already-downloaded local MP4 file without uploading a large video to Colab.
 */
object LocalAudioExtractor {

    private const val TAG = "LocalAudioExtractor"
    private const val MAX_FAST_MUX_BYTES = 2_500_000L
    private const val COMPACT_SOURCE_THRESHOLD_BYTES = 1_500_000L

    fun resolveDisplayName(context: Context, uri: Uri): String {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val name = cursor.getString(idx)?.trim()
                        if (!name.isNullOrBlank()) return name
                    }
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: "Local_Video"
    }

    fun buildTitleSlug(displayName: String): String {
        val trimmed = displayName.trim()
        val dotIdx = trimmed.lastIndexOf('.')
        val hasExt = dotIdx > 0 && (trimmed.length - dotIdx) in 2..6 &&
            trimmed.substring(dotIdx + 1).all { it.isLetterOrDigit() }
        val noExt = if (hasExt) trimmed.substring(0, dotIdx).ifBlank { trimmed } else trimmed
        val cleaned = noExt
            .replace(Regex("[^\\p{L}\\p{M}\\p{N}()]+"), "_")
            .replace(Regex("_+"), "_")
            .trim('_')
        return cleaned.take(96).ifBlank { "SUBCOLAB_Local_Video" }
    }

    fun inspectLocalMediaUri(context: Context, uri: Uri): LocalMediaProbe {
        val displayName = resolveDisplayName(context, uri)
        val resolvedMime = runCatching { context.contentResolver.getType(uri) }.getOrNull()
        var hasVideo = false
        var hasAudio = false
        var durationMs = 0L

        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty().lowercase()
                if (mime.startsWith("video/")) hasVideo = true
                if (mime.startsWith("audio/")) hasAudio = true
                if (durationMs <= 0L && fmt.containsKey(MediaFormat.KEY_DURATION)) {
                    durationMs = (fmt.getLong(MediaFormat.KEY_DURATION) / 1000L).coerceAtLeast(0L)
                }
            }
        } catch (_: Throwable) {
        } finally {
            runCatching { extractor.release() }
        }

        if (!hasVideo || durationMs <= 0L) {
            val mmr = MediaMetadataRetriever()
            try {
                mmr.setDataSource(context, uri)
                if (mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes") {
                    hasVideo = true
                }
                if (mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes") {
                    hasAudio = true
                }
                if (durationMs <= 0L) {
                    durationMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                        ?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                }
            } catch (_: Throwable) {
            } finally {
                runCatching { mmr.release() }
            }
        }

        if (!hasVideo && !hasAudio) {
            val lowerMime = resolvedMime?.lowercase().orEmpty()
            val ext = displayName.substringAfterLast('.', "").lowercase()
            when {
                lowerMime.startsWith("video/") -> hasVideo = true
                lowerMime.startsWith("audio/") -> hasAudio = true
                ext in setOf("mp3", "m4a", "opus", "ogg", "oga", "flac", "wav", "aac", "wma") -> hasAudio = true
                ext in setOf("mp4", "mkv", "mov", "avi", "flv", "ts", "m4v", "3gp", "webm") -> hasVideo = true
            }
        }

        return LocalMediaProbe(
            hasVideo = hasVideo,
            hasAudio = hasAudio,
            mimeType = resolvedMime,
            displayName = displayName,
            durationMs = durationMs,
        )
    }

    fun stageUriToPrivateMediaFile(context: Context, uri: Uri, destDir: File): File {
        destDir.mkdirs()
        AppPrivateStateStore.ensureNomedia(destDir)
        val rawName = resolveDisplayName(context, uri)
        val dotIdx = rawName.lastIndexOf('.')
        val hasValidExt = dotIdx > 0 && (rawName.length - dotIdx) in 2..6 &&
            rawName.substring(dotIdx + 1).all { it.isLetterOrDigit() }
        val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull()
        val fallbackExt = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)?.lowercase()
            ?.takeIf { it.isNotBlank() } ?: "m4a"
        val rawBase = if (hasValidExt) rawName.substring(0, dotIdx) else rawName
        val ext = if (hasValidExt) rawName.substring(dotIdx + 1).lowercase() else fallbackExt
        val safeBase = rawBase.trim()
            .replace(Regex("[/\\\\:*?\"<>|\\p{Cntrl}]+"), "_")
            .replace(Regex("\\s+"), " ")
            .trim('.', '_', ' ')
            .take(80)
            .ifBlank { "Shared_Audio" }
        val shortHash = MessageDigest.getInstance("SHA-256")
            .digest(uri.toString().toByteArray(Charsets.UTF_8))
            .take(4)
            .joinToString("") { "%02x".format(it) }
        val targetFile = File(destDir, "${safeBase}_$shortHash.$ext")
        if (targetFile.exists() && targetFile.length() > 0L) {
            return targetFile
        }
        val partFile = File(destDir, ".staging_${UUID.randomUUID().toString().take(8)}.tmp")
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                partFile.outputStream().use { out ->
                    input.copyTo(out, bufferSize = 64 * 1024)
                }
            } ?: throw IllegalStateException("Cannot open shared media stream.")
            if (!partFile.exists() || partFile.length() == 0L) {
                throw IllegalStateException("Shared media file was empty.")
            }
            if (targetFile.exists()) targetFile.delete()
            if (!partFile.renameTo(targetFile)) {
                partFile.copyTo(targetFile, overwrite = true)
                partFile.delete()
            }
            return targetFile
        } catch (t: Throwable) {
            partFile.delete()
            throw t
        }
    }

    /**
     * Extracts ultra-compact 16 kHz mono 24 kbps AAC audio from a single video chunk (~105 KB per 35s chunk).
     */
    suspend fun extractChunkAudio(
        context: Context,
        chunkFile: File,
        destAudioFile: File,
    ): File? {
        currentCoroutineContext().ensureActive()
        destAudioFile.parentFile?.mkdirs()
        if (destAudioFile.exists()) destAudioFile.delete()
        val ok = try {
            val code = StreamExtractor.runFfmpegCancellable(
                context,
                listOf(
                    "-nostdin", "-y",
                    "-err_detect", "ignore_err",
                    "-i", chunkFile.absolutePath,
                    "-vn", "-sn", "-dn",
                    "-ac", "1", "-ar", "16000",
                    "-c:a", "aac", "-b:a", "24k",
                    destAudioFile.absolutePath,
                ),
            )
            code == 0 && destAudioFile.exists() && destAudioFile.length() > 0L
        } catch (ce: CancellationException) {
            destAudioFile.delete()
            throw ce
        } catch (_: Throwable) {
            false
        }
        if (ok) return destAudioFile
        currentCoroutineContext().ensureActive()
        return runCatching {
            tryFastMuxFromFile(
                chunkFile,
                destAudioFile.parentFile ?: chunkFile.parentFile!!,
                baseName = destAudioFile.nameWithoutExtension,
            )
        }.getOrNull()
    }

    private val KNOWN_AUDIO_EXTENSIONS = setOf(
        "m4a", "mp3", "aac", "ogg", "oga", "opus", "flac", "wav", "wma", "weba",
    )
    private val KNOWN_VIDEO_EXTENSIONS = setOf(
        "mp4", "mkv", "mov", "avi", "flv", "ts", "m4v", "3gp", "webm", "wmv",
    )

    fun isAudioOnlyExtension(fileNameOrExt: String): Boolean {
        val ext = fileNameOrExt.substringAfterLast('.', fileNameOrExt).trim().lowercase()
        return ext in KNOWN_AUDIO_EXTENSIONS
    }

    fun isKnownVideoExtension(fileNameOrExt: String): Boolean {
        val ext = fileNameOrExt.substringAfterLast('.', fileNameOrExt).trim().lowercase()
        return ext in KNOWN_VIDEO_EXTENSIONS
    }

    /**
     * Pure deterministic check suitable for JVM unit tests and runtime upload gating.
     */
    fun validateAudioOnlyUploadCandidate(
        fileName: String,
        hasVideoTrack: Boolean?,
        hasAudioTrack: Boolean?,
        byteLength: Long,
    ): Boolean {
        if (byteLength <= 0L) return false
        val ext = fileName.substringAfterLast('.', "").trim().lowercase()
        if (ext in setOf("bin", "tmp", "part", "apk", "zip", "jpg", "jpeg", "png", "webp")) {
            return false
        }
        if (hasVideoTrack == true) return false
        if (hasAudioTrack == false) return false
        if (hasVideoTrack != null && hasAudioTrack != null) {
            return !hasVideoTrack && hasAudioTrack
        }
        return isAudioOnlyExtension(fileName) && !isKnownVideoExtension(fileName)
    }

    fun isAudioOnlyMediaFile(file: File): Boolean {
        if (!file.exists() || file.length() <= 0L) return false
        val ext = file.extension.trim().lowercase()
        if (ext in setOf("bin", "tmp", "part", "apk", "zip", "jpg", "jpeg", "png", "webp")) {
            return false
        }
        var hasVideoTrack: Boolean? = null
        var hasAudioTrack: Boolean? = null
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.absolutePath)
            var foundVideo = false
            var foundAudio = false
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty().lowercase()
                if (mime.startsWith("video/")) foundVideo = true
                if (mime.startsWith("audio/")) foundAudio = true
            }
            hasVideoTrack = foundVideo
            hasAudioTrack = foundAudio
        } catch (_: Throwable) {
            // Fall back to extension validation when container cannot be probed by MediaExtractor (e.g. raw FLAC/OPUS).
        } finally {
            runCatching { extractor.release() }
        }
        return validateAudioOnlyUploadCandidate(
            fileName = file.name,
            hasVideoTrack = hasVideoTrack,
            hasAudioTrack = hasAudioTrack,
            byteLength = file.length(),
        )
    }

    fun assertAudioOnlyFileForColab(file: File): File {
        if (!file.exists() || file.length() <= 0L) {
            throw IllegalStateException("Audio file missing or empty (${file.name}); cannot upload to Colab.")
        }
        if (!isAudioOnlyMediaFile(file)) {
            throw IllegalStateException(
                "Blocked raw video upload to Colab (${file.name}). Local audio extraction failed.",
            )
        }
        return file
    }

    /**
     * Fast path for local File (e.g. already-downloaded MP4 or progressive relay video).
     * Compresses to 16 kHz mono 24 kbps AAC when >1.5 MB so Colab uploads take seconds instead of ~45s.
     */
    suspend fun extractAudioFromFile(
        context: Context,
        inputFile: File,
        workDir: File,
    ): File {
        currentCoroutineContext().ensureActive()
        workDir.mkdirs()

        val uniqueBase = "subcolab_extracted_${UUID.randomUUID().toString().take(8)}"

        // If the input is already compact, fast-mux without re-encoding
        if (inputFile.length() <= COMPACT_SOURCE_THRESHOLD_BYTES) {
            val fastMuxed = runCatching { tryFastMuxFromFile(inputFile, workDir, baseName = uniqueBase) }.getOrNull()
            if (fastMuxed != null && fastMuxed.exists() && fastMuxed.length() in 1L..MAX_FAST_MUX_BYTES && isAudioOnlyMediaFile(fastMuxed)) {
                AppLogger.i(TAG, "Extracted compact audio via MediaMuxer: ${fastMuxed.name} (${fastMuxed.length() / 1024} KB)")
                return fastMuxed
            }
            fastMuxed?.delete()
        }

        currentCoroutineContext().ensureActive()
        val ffmpegOut = File(workDir, "$uniqueBase.m4a")
        val ok = try {
            val code = StreamExtractor.runFfmpegCancellable(
                context,
                listOf(
                    "-nostdin", "-y",
                    "-err_detect", "ignore_err",
                    "-i", inputFile.absolutePath,
                    "-vn", "-sn", "-dn",
                    "-af", "aresample=async=1:first_pts=0",
                    "-ac", "1", "-ar", "16000",
                    "-c:a", "aac", "-b:a", "24k",
                    ffmpegOut.absolutePath,
                ),
            )
            code == 0 && ffmpegOut.exists() && ffmpegOut.length() > 0L
        } catch (ce: CancellationException) {
            ffmpegOut.delete()
            throw ce
        } catch (_: Throwable) {
            false
        }
        if (ok && isAudioOnlyMediaFile(ffmpegOut)) {
            AppLogger.i(TAG, "Extracted speech-optimized mono AAC via libffmpeg.so (${ffmpegOut.length() / 1024} KB)")
            return ffmpegOut
        }
        ffmpegOut.delete()
        currentCoroutineContext().ensureActive()

        val fallbackMux = runCatching { tryFastMuxFromFile(inputFile, workDir, baseName = uniqueBase) }.getOrNull()
        if (fallbackMux != null && fallbackMux.exists() && fallbackMux.length() > 0L && isAudioOnlyMediaFile(fallbackMux)) {
            AppLogger.i(TAG, "Extracted audio from file via MediaMuxer fallback: ${fallbackMux.name} (${fallbackMux.length() / 1024} KB)")
            return fallbackMux
        }
        fallbackMux?.delete()

        if (isAudioOnlyMediaFile(inputFile)) {
            AppLogger.i(TAG, "Input file is already audio-only (${inputFile.name}, ${inputFile.length() / 1024} KB)")
            return inputFile
        }
        throw IllegalStateException("Could not extract audio track from ${inputFile.name} (raw video upload blocked).")
    }

    suspend fun extractAudioForColab(
        context: Context,
        uri: Uri,
        workDir: File,
        onStatus: (String) -> Unit = {},
    ): ExtractedLocalAudio {
        currentCoroutineContext().ensureActive()
        workDir.mkdirs()
        workDir.listFiles()?.filter { it.name.startsWith("subcolab_local_") }?.forEach { it.delete() }

        val displayName = resolveDisplayName(context, uri)
        val slug = buildTitleSlug(displayName)
        onStatus("Inspecting audio track in $displayName...")

        val fastMuxed = try {
            tryFastMuxFromUri(context, uri, workDir)
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Throwable) {
            AppLogger.w(TAG, "Fast MediaMuxer audio copy failed (will try ffmpeg fallback)", err)
            null
        }

        if (fastMuxed != null && fastMuxed.exists() && fastMuxed.length() > 0L) {
            if (fastMuxed.length() <= MAX_FAST_MUX_BYTES && isAudioOnlyMediaFile(fastMuxed)) {
                AppLogger.i(TAG, "Extracted local audio via MediaMuxer: ${fastMuxed.name} (${fastMuxed.length() / 1024} KB)")
                return ExtractedLocalAudio(fastMuxed, displayName, slug)
            }
            // Compress the fast-muxed audio track directly (avoids copying multi-hundred-MB video)
            currentCoroutineContext().ensureActive()
            onStatus("Compressing audio (${fastMuxed.length() / 1024} KB -> ~16kbps mono)...")
            val compressed = File(workDir, "subcolab_local_audio_compact.m4a")
            val ok = try {
                val code = StreamExtractor.runFfmpegCancellable(
                    context,
                    listOf(
                        "-nostdin", "-y",
                        "-err_detect", "ignore_err",
                        "-i", fastMuxed.absolutePath,
                        "-vn", "-sn", "-dn",
                        "-af", "aresample=async=1:first_pts=0",
                        "-ac", "1", "-ar", "16000",
                        "-c:a", "aac", "-b:a", "24k",
                        compressed.absolutePath,
                    ),
                )
                code == 0 && compressed.exists() && compressed.length() > 0L
            } catch (ce: CancellationException) {
                compressed.delete()
                fastMuxed.delete()
                throw ce
            } catch (_: Throwable) {
                false
            }
            if (ok && isAudioOnlyMediaFile(compressed)) {
                fastMuxed.delete()
                AppLogger.i(TAG, "Compressed local audio via libffmpeg.so (${compressed.length() / 1024} KB)")
                return ExtractedLocalAudio(compressed, displayName, slug)
            }
            compressed.delete()
            if (fastMuxed.length() <= 45L * 1024L * 1024L && isAudioOnlyMediaFile(fastMuxed)) {
                return ExtractedLocalAudio(fastMuxed, displayName, slug)
            }
            fastMuxed.delete()
        }

        currentCoroutineContext().ensureActive()
        onStatus("Compressing audio track for fast upload...")
        val tempVideo = File(workDir, "subcolab_local_src.bin")
        val ffmpegOut = File(workDir, "subcolab_local_audio.m4a")
        var producedFinalAudio: File? = null
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                tempVideo.outputStream().use { output ->
                    input.copyTo(output, bufferSize = 64 * 1024)
                }
            } ?: throw IllegalStateException("Cannot read selected video file.")

            currentCoroutineContext().ensureActive()
            val ffmpegOk = try {
                val code = StreamExtractor.runFfmpegCancellable(
                    context,
                    listOf(
                        "-nostdin", "-y",
                        "-err_detect", "ignore_err",
                        "-i", tempVideo.absolutePath,
                        "-vn", "-sn", "-dn",
                        "-af", "aresample=async=1:first_pts=0",
                        "-ac", "1", "-ar", "16000",
                        "-c:a", "aac", "-b:a", "24k",
                        ffmpegOut.absolutePath,
                    ),
                )
                code == 0 && ffmpegOut.exists() && ffmpegOut.length() > 0L
            } catch (ce: CancellationException) {
                runCatching { ffmpegOut.delete() }
                throw ce
            } catch (_: Throwable) {
                false
            }
            if (ffmpegOk && isAudioOnlyMediaFile(ffmpegOut)) {
                runCatching { tempVideo.delete() }
                producedFinalAudio = ffmpegOut
                AppLogger.i(TAG, "Extracted compressed mono AAC via libffmpeg.so (${ffmpegOut.length() / 1024} KB)")
                return ExtractedLocalAudio(ffmpegOut, displayName, slug)
            }
            runCatching { ffmpegOut.delete() }

            currentCoroutineContext().ensureActive()
            val secondMux = runCatching { tryFastMuxFromUri(context, uri, workDir) }.getOrNull()
            if (secondMux != null &&
                secondMux.exists() &&
                secondMux.length() in 1L..(45L * 1024L * 1024L) &&
                isAudioOnlyMediaFile(secondMux)
            ) {
                runCatching { tempVideo.delete() }
                producedFinalAudio = secondMux
                return ExtractedLocalAudio(secondMux, displayName, slug)
            }
            runCatching { secondMux?.delete() }
            throw IllegalStateException("Could not extract audio track from $displayName (raw video upload blocked).")
        } finally {
            runCatching { tempVideo.delete() }
            if (producedFinalAudio == null) {
                runCatching { ffmpegOut.delete() }
            }
        }
    }

    private fun tryFastMuxFromFile(
        file: File,
        workDir: File,
        baseName: String = "subcolab_extracted_audio",
    ): File? {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            muxFirstAudioTrack(extractor, workDir, baseName)
        } finally {
            runCatching { extractor.release() }
        }
    }

    private fun tryFastMuxFromUri(context: Context, uri: Uri, workDir: File): File? {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(context, uri, null)
            muxFirstAudioTrack(extractor, workDir, "subcolab_local_audio")
        } finally {
            runCatching { extractor.release() }
        }
    }

    private fun muxFirstAudioTrack(extractor: MediaExtractor, workDir: File, baseName: String): File? {
        var audioTrackIndex = -1
        var audioFormat: MediaFormat? = null
        var mime = ""

        for (i in 0 until extractor.trackCount) {
            val fmt = extractor.getTrackFormat(i)
            val m = fmt.getString(MediaFormat.KEY_MIME).orEmpty().lowercase()
            if (m.startsWith("audio/")) {
                audioTrackIndex = i
                audioFormat = fmt
                mime = m
                break
            }
        }
        if (audioTrackIndex < 0 || audioFormat == null) return null

        val (muxFormat, ext) = when {
            mime == "audio/mp4a-latm" -> MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4 to "m4a"
            mime == "audio/opus" || mime == "audio/vorbis" -> MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM to "webm"
            else -> return null
        }

        val outFile = File(workDir, "$baseName.$ext")
        if (outFile.exists()) outFile.delete()

        val muxer = MediaMuxer(outFile.absolutePath, muxFormat)
        var muxerStarted = false
        var muxSuccess = false
        try {
            val writeTrackIndex = muxer.addTrack(audioFormat)
            muxer.start()
            muxerStarted = true

            extractor.selectTrack(audioTrackIndex)
            val maxInputSize = runCatching {
                audioFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE)
            }.getOrDefault(256 * 1024).coerceIn(64 * 1024, 1024 * 1024)

            val buffer = ByteBuffer.allocate(maxInputSize)
            val info = MediaCodec.BufferInfo()
            while (true) {
                val sampleSize = extractor.readSampleData(buffer, 0)
                if (sampleSize < 0) break
                info.offset = 0
                info.size = sampleSize
                info.presentationTimeUs = extractor.sampleTime.coerceAtLeast(0L)
                info.flags = extractor.sampleFlags
                muxer.writeSampleData(writeTrackIndex, buffer, info)
                extractor.advance()
            }
            muxSuccess = true
        } finally {
            if (muxerStarted) {
                runCatching { muxer.stop() }
            }
            runCatching { muxer.release() }
            if (!muxSuccess || !outFile.exists() || outFile.length() == 0L) {
                runCatching { outFile.delete() }
            }
        }
        return outFile.takeIf { it.exists() && it.length() > 0L }
    }
}
