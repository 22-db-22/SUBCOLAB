package com.subcolab.android.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.subcolab.android.model.AudiobookChapter
import com.subcolab.android.util.ImageBitmapCache
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.security.MessageDigest
import java.util.UUID

/**
 * Lightweight, leak-safe `.m4b` / MP4 chapter parser, cover-art extractor, and audio metadata prober.
 *
 * - Extracts embedded cover art via `MediaMetadataRetriever.embeddedPicture` first, falling back to
 *   a seekable streaming pure-Kotlin MP4 `moov/udta/meta/ilst/covr` atom reader (`FileChannel`) so
 *   700 MB+ `.m4b` files never get loaded into RAM.
 * - Parses Nero `moov/udta/chpl` chapter boxes in the same seekable `FileChannel` pass (handles `moov`
 *   placed at either the start OR the end of large `.m4b` files!).
 * - Always closes `MediaMetadataRetriever`, `ParcelFileDescriptor`, `FileChannel`, and streams via
 *   `.use {}` / `finally`.
 * - Falls back cleanly to a single chapter if no embedded chapter markers exist.
 */
object AudiobookChapterParser {

    data class ParsedAudioMetadata(
        val title: String,
        val author: String?,
        val durationMs: Long,
        val fileSizeBytes: Long,
        val chapters: List<AudiobookChapter>,
        val coverArtPath: String? = null,
    )

    data class Mp4ScanResult(
        val chplPayload: ByteArray? = null,
        val coverBytes: ByteArray? = null,
    )

    private const val MAX_CHPL_BYTES = 256 * 1024
    private const val MAX_COVR_BYTES = 4 * 1024 * 1024
    private const val MAX_ATOM_SCAN_STEPS = 512
    private const val COVER_CACHE_SUBDIR = "thumbs"
    private const val COVER_MAX_PX = 512
    private const val COVER_JPEG_QUALITY = 84

    private val MP4_EXTENSIONS = setOf("m4b", "m4a", "mp4", "mp4a", "m4p", "m4r")

    fun parseUri(
        context: Context,
        uri: Uri,
        fallbackFilePath: String? = null,
    ): ParsedAudioMetadata {
        val displayName = resolveDisplayName(context, uri, fallbackFilePath)
        val fileSize = resolveFileSize(context, uri, fallbackFilePath)
        var rawTitle: String? = null
        var rawAuthor: String? = null
        var durationMs = 0L
        var embeddedPicture: ByteArray? = null

        val retriever = MediaMetadataRetriever()
        try {
            if (!fallbackFilePath.isNullOrBlank() && File(fallbackFilePath).isFile) {
                retriever.setDataSource(fallbackFilePath)
            } else {
                val fdOpened = runCatching {
                    context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                        retriever.setDataSource(pfd.fileDescriptor)
                        true
                    } ?: false
                }.getOrDefault(false)
                if (!fdOpened) {
                    retriever.setDataSource(context, uri)
                }
            }
            rawTitle = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                ?.takeIf { it.isNotBlank() }
                ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                    ?.takeIf { it.isNotBlank() }
            rawAuthor = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_AUTHOR)
                ?.takeIf { it.isNotBlank() }
                ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                    ?.takeIf { it.isNotBlank() }
            durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
                ?.coerceAtLeast(0L)
                ?: 0L
            embeddedPicture = runCatching { retriever.embeddedPicture }.getOrNull()
                ?.takeIf { it.isNotEmpty() && it.size <= MAX_COVR_BYTES }
        } catch (_: Throwable) {
            // Best-effort metadata probe; keep safe fallbacks.
        } finally {
            runCatching { retriever.release() }
        }

        val cleanTitle = rawTitle?.trim()?.takeIf { it.isNotEmpty() }
            ?: displayName.substringBeforeLast('.').replace('_', ' ').trim().ifBlank { "Audiobook" }

        val uriString = uri.toString()
        val ext = resolveExtension(fallbackFilePath, displayName, uriString)
        val mp4Scan = if (ext in MP4_EXTENSIONS) {
            scanMp4Metadata(
                context = context,
                uri = uri,
                filePath = fallbackFilePath,
                needCover = embeddedPicture == null,
                needChpl = true,
            )
        } else {
            Mp4ScanResult()
        }

        val finalCoverBytes = embeddedPicture ?: mp4Scan.coverBytes
        val coverArtPath = if (finalCoverBytes != null && !isVaultPath(fallbackFilePath, uriString)) {
            saveDownsampledCoverToCache(
                context = context,
                imageBytes = finalCoverBytes,
                cacheKeySource = fallbackFilePath?.takeIf { it.isNotBlank() } ?: "$uriString|$fileSize",
            )
        } else {
            null
        }

        val parsedEmbeddedChapters = mp4Scan.chplPayload?.let { payload ->
            decodeNeroChplBox(
                chplPayload = payload,
                uriString = uriString,
                filePath = fallbackFilePath,
                totalDurationMs = durationMs,
                fileSizeBytes = fileSize,
            )
        }.orEmpty()

        val chapters = if (parsedEmbeddedChapters.isNotEmpty()) {
            parsedEmbeddedChapters
        } else {
            listOf(
                AudiobookChapter(
                    id = "ch_${UUID.randomUUID().toString().take(8)}",
                    title = cleanTitle,
                    uriString = uriString,
                    filePath = fallbackFilePath,
                    startOffsetMs = 0L,
                    durationMs = durationMs,
                    fileSizeBytes = fileSize,
                ),
            )
        }
        return ParsedAudioMetadata(
            title = cleanTitle,
            author = rawAuthor?.trim()?.takeIf { it.isNotEmpty() },
            durationMs = durationMs,
            fileSizeBytes = fileSize,
            chapters = chapters,
            coverArtPath = coverArtPath,
        )
    }

    private fun isVaultPath(filePath: String?, uriString: String): Boolean {
        val fp = filePath.orEmpty().replace('\\', '/').lowercase()
        val u = uriString.replace('\\', '/').lowercase()
        return fp.contains(".subcolab_vault") ||
            fp.contains("/hidden_vault") ||
            u.contains(".subcolab_vault") ||
            u.contains("/hidden_vault")
    }

    private fun resolveExtension(filePath: String?, displayName: String, uriString: String): String {
        val candidates = listOfNotNull(
            filePath?.substringAfterLast('.', "")?.substringBefore('?'),
            displayName.substringAfterLast('.', "").substringBefore('?'),
            uriString.substringAfterLast('.', "").substringBefore('?'),
        )
        return candidates.firstOrNull { it.isNotBlank() && it.length <= 8 }?.lowercase().orEmpty()
    }

    private fun saveDownsampledCoverToCache(
        context: Context,
        imageBytes: ByteArray,
        cacheKeySource: String,
    ): String? {
        if (imageBytes.isEmpty()) return null
        return runCatching {
            val thumbsDir = File(context.cacheDir, COVER_CACHE_SUBDIR)
            if (!thumbsDir.exists()) {
                thumbsDir.mkdirs()
                runCatching { File(thumbsDir, ".nomedia").createNewFile() }
            }
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(cacheKeySource.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
                .take(20)
            val targetFile = File(thumbsDir, "abook_$digest.jpg")

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            val sampleSize = ImageBitmapCache.calculateInSampleSize(
                outWidth = bounds.outWidth,
                outHeight = bounds.outHeight,
                maxSizePx = COVER_MAX_PX,
            )
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size, decodeOpts)
                ?: return null
            val scaled = if (decoded.width > COVER_MAX_PX || decoded.height > COVER_MAX_PX) {
                val scale = COVER_MAX_PX.toFloat() / maxOf(decoded.width, decoded.height).toFloat()
                val tw = (decoded.width * scale).toInt().coerceAtLeast(1)
                val th = (decoded.height * scale).toInt().coerceAtLeast(1)
                val out = Bitmap.createScaledBitmap(decoded, tw, th, true)
                if (out !== decoded) decoded.recycle()
                out
            } else {
                decoded
            }
            try {
                val tmp = File(thumbsDir, "${targetFile.name}.tmp")
                FileOutputStream(tmp).use { out ->
                    scaled.compress(Bitmap.CompressFormat.JPEG, COVER_JPEG_QUALITY, out)
                    out.flush()
                }
                if (!tmp.renameTo(targetFile)) {
                    tmp.copyTo(targetFile, overwrite = true)
                    tmp.delete()
                }
            } finally {
                scaled.recycle()
            }
            targetFile.absolutePath
        }.getOrNull()
    }

    private fun scanMp4Metadata(
        context: Context,
        uri: Uri,
        filePath: String?,
        needCover: Boolean,
        needChpl: Boolean,
    ): Mp4ScanResult {
        if (!needCover && !needChpl) return Mp4ScanResult()
        return runCatching {
            if (!filePath.isNullOrBlank() && File(filePath).isFile) {
                RandomAccessFile(filePath, "r").use { raf ->
                    raf.channel.use { ch ->
                        extractMp4MetadataFromChannel(ch, ch.size(), needCover = needCover, needChpl = needChpl)
                    }
                }
            } else {
                context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                    FileInputStream(pfd.fileDescriptor).use { fis ->
                        fis.channel.use { ch ->
                            val size = runCatching { ch.size() }.getOrDefault(0L)
                            extractMp4MetadataFromChannel(ch, size, needCover = needCover, needChpl = needChpl)
                        }
                    }
                } ?: Mp4ScanResult()
            }
        }.getOrDefault(Mp4ScanResult())
    }

    /**
     * Pure JVM-testable seekable MP4 atom scanner for Nero `moov/udta/chpl` chapters
     * and iTunes `moov/udta/meta/ilst/covr/data` embedded cover art.
     *
     * Never reads the media payload (`mdat`) into memory — seeks directly across box headers.
     */
    fun extractMp4MetadataFromChannel(
        channel: FileChannel,
        fileSize: Long,
        needCover: Boolean = true,
        needChpl: Boolean = true,
    ): Mp4ScanResult {
        if (fileSize < 8L || (!needCover && !needChpl)) return Mp4ScanResult()
        var chpl: ByteArray? = null
        var cover: ByteArray? = null
        val stepCounter = intArrayOf(0)

        fun scanContainer(startOffset: Long, endOffset: Long, parentType: String) {
            var pos = startOffset
            while (pos + 8L <= endOffset && stepCounter[0]++ < MAX_ATOM_SCAN_STEPS) {
                if ((!needChpl || chpl != null) && (!needCover || cover != null)) return
                val header = readBytesAt(channel, pos, 8) ?: return
                val sizeU32 = ByteBuffer.wrap(header, 0, 4).order(ByteOrder.BIG_ENDIAN).int.toLong() and 0xFFFFFFFFL
                val type = String(header, 4, 4, Charsets.ISO_8859_1)
                var headerLen = 8L
                val boxSize = when (sizeU32) {
                    0L -> endOffset - pos
                    1L -> {
                        if (pos + 16L > endOffset) return
                        val extBuf = readBytesAt(channel, pos + 8L, 8) ?: return
                        headerLen = 16L
                        ByteBuffer.wrap(extBuf).order(ByteOrder.BIG_ENDIAN).long
                    }
                    else -> sizeU32
                }
                if (boxSize < headerLen || boxSize > endOffset - pos) return
                val payloadStart = pos + headerLen
                val payloadEnd = pos + boxSize

                when {
                    type == "moov" || type == "udta" || type == "ilst" || type == "covr" -> {
                        scanContainer(payloadStart, payloadEnd, type)
                    }
                    type == "meta" -> {
                        // ISO BMFF `meta` is a FullBox (4-byte version/flags header before child boxes),
                        // though a few non-compliant muxers omit the 4 bytes. Probe safely.
                        val childStart = resolveMetaChildOffset(channel, payloadStart, payloadEnd)
                        if (childStart < payloadEnd) {
                            scanContainer(childStart, payloadEnd, "meta")
                        }
                    }
                    type == "chpl" && needChpl && chpl == null -> {
                        val len = payloadEnd - payloadStart
                        if (len in 10L..MAX_CHPL_BYTES.toLong()) {
                            chpl = readBytesAt(channel, payloadStart, len.toInt())
                        }
                    }
                    type == "data" && parentType == "covr" && needCover && cover == null -> {
                        val len = payloadEnd - payloadStart
                        // `data` box payload: typeIndicator(4) + locale(4) + raw image bytes.
                        if (len > 8L && len <= (MAX_COVR_BYTES + 8).toLong()) {
                            val header8 = readBytesAt(channel, payloadStart, 8) ?: return
                            val dataType = ByteBuffer.wrap(header8, 0, 4).order(ByteOrder.BIG_ENDIAN).int
                            val imgLen = (len - 8L).toInt()
                            val imgBytes = readBytesAt(channel, payloadStart + 8L, imgLen)
                            if (imgBytes != null && isValidCoverImage(dataType, imgBytes)) {
                                cover = imgBytes
                            }
                        }
                    }
                }
                pos = payloadEnd
            }
        }

        scanContainer(0L, fileSize, "root")
        return Mp4ScanResult(chplPayload = chpl, coverBytes = cover)
    }

    /**
     * Convenience pure JVM-testable helper returning only embedded MP4 `covr` cover bytes.
     */
    fun extractMp4CovrFromChannel(channel: FileChannel, fileSize: Long): ByteArray? =
        extractMp4MetadataFromChannel(channel, fileSize, needCover = true, needChpl = false).coverBytes

    /**
     * Convenience pure JVM-testable helper returning only embedded Nero `chpl` payload bytes.
     */
    fun findChplFromChannel(channel: FileChannel, fileSize: Long): ByteArray? =
        extractMp4MetadataFromChannel(channel, fileSize, needCover = false, needChpl = true).chplPayload

    private fun resolveMetaChildOffset(channel: FileChannel, payloadStart: Long, payloadEnd: Long): Long {
        if (payloadStart + 12L <= payloadEnd) {
            val probeAt4 = readBytesAt(channel, payloadStart + 4L, 8)
            if (probeAt4 != null && looksLikeAtomHeader(probeAt4, payloadEnd - (payloadStart + 4L))) {
                return payloadStart + 4L
            }
        }
        if (payloadStart + 8L <= payloadEnd) {
            val probeAt0 = readBytesAt(channel, payloadStart, 8)
            if (probeAt0 != null && looksLikeAtomHeader(probeAt0, payloadEnd - payloadStart)) {
                return payloadStart
            }
        }
        return payloadStart + 4L
    }

    private fun looksLikeAtomHeader(header8: ByteArray, available: Long): Boolean {
        val size = ByteBuffer.wrap(header8, 0, 4).order(ByteOrder.BIG_ENDIAN).int.toLong() and 0xFFFFFFFFL
        if (size < 8L || size > available) return false
        for (i in 4 until 8) {
            val b = header8[i].toInt() and 0xFF
            if (b !in 0x20..0x7E) return false
        }
        return true
    }

    private fun isValidCoverImage(dataType: Int, bytes: ByteArray): Boolean {
        if (bytes.size < 4) return false
        val isJpeg = (bytes[0].toInt() and 0xFF) == 0xFF && (bytes[1].toInt() and 0xFF) == 0xD8
        val isPng = (bytes[0].toInt() and 0xFF) == 0x89 &&
            (bytes[1].toInt() and 0xFF) == 0x50 &&
            (bytes[2].toInt() and 0xFF) == 0x4E &&
            (bytes[3].toInt() and 0xFF) == 0x47
        val isWebp = bytes.size >= 12 &&
            bytes[0].toInt().toChar() == 'R' &&
            bytes[1].toInt().toChar() == 'I' &&
            bytes[2].toInt().toChar() == 'F' &&
            bytes[3].toInt().toChar() == 'F' &&
            bytes[8].toInt().toChar() == 'W' &&
            bytes[9].toInt().toChar() == 'E' &&
            bytes[10].toInt().toChar() == 'B' &&
            bytes[11].toInt().toChar() == 'P'
        // iTunes `covr` data types: 13 = JPEG, 14 = PNG, 0 = implicit binary (accept if magic matches).
        return when {
            isJpeg || isPng || isWebp -> true
            dataType == 13 || dataType == 14 -> bytes.size > 16
            else -> false
        }
    }

    private fun readBytesAt(channel: FileChannel, offset: Long, length: Int): ByteArray? {
        if (offset < 0L || length <= 0 || length > MAX_COVR_BYTES + 16) return null
        return runCatching {
            val buf = ByteBuffer.allocate(length)
            var pos = offset
            while (buf.hasRemaining()) {
                val read = channel.read(buf, pos)
                if (read <= 0) break
                pos += read
            }
            if (buf.hasRemaining()) null else buf.array()
        }.getOrNull()
    }

    /**
     * Pure JVM-testable decoder for ISO BMFF Nero `chpl` chapter boxes.
     * Format: version(1) + flags(3) + reserved(4) + count(1 or 4) + [start100ns(8) + len(1) + utf8Title]...
     */
    fun decodeNeroChplBox(
        chplPayload: ByteArray,
        uriString: String,
        filePath: String? = null,
        totalDurationMs: Long = 0L,
        fileSizeBytes: Long = 0L,
    ): List<AudiobookChapter> {
        if (chplPayload.size < 10) return emptyList()
        val buf = ByteBuffer.wrap(chplPayload).order(ByteOrder.BIG_ENDIAN)
        val version = buf.get().toInt() and 0xFF
        buf.get(); buf.get(); buf.get() // flags
        val count = if (version == 1) {
            if (buf.remaining() < 5) return emptyList()
            buf.int // reserved 4 bytes
            buf.get().toInt() and 0xFF
        } else {
            buf.get().toInt() and 0xFF
        }
        if (count <= 0 || count > 500) return emptyList()

        val rawMarks = ArrayList<Pair<Long, String>>(count)
        for (i in 0 until count) {
            if (buf.remaining() < 9) break
            val start100ns = buf.long
            val titleLen = buf.get().toInt() and 0xFF
            if (buf.remaining() < titleLen) break
            val titleBytes = ByteArray(titleLen)
            buf.get(titleBytes)
            val startMs = (start100ns / 10_000L).coerceAtLeast(0L)
            val title = String(titleBytes, Charsets.UTF_8).trim().ifBlank { "Chapter ${i + 1}" }
            rawMarks.add(startMs to title)
        }
        if (rawMarks.size < 2) return emptyList()
        rawMarks.sortBy { it.first }
        return rawMarks.mapIndexed { idx, (startMs, title) ->
            val nextStart = rawMarks.getOrNull(idx + 1)?.first
            val durMs = when {
                nextStart != null -> (nextStart - startMs).coerceAtLeast(0L)
                totalDurationMs > startMs -> totalDurationMs - startMs
                else -> 0L
            }
            AudiobookChapter(
                id = "ch_${idx + 1}",
                title = title,
                uriString = uriString,
                filePath = filePath,
                startOffsetMs = startMs,
                durationMs = durMs,
                fileSizeBytes = fileSizeBytes,
            )
        }
    }

    private fun resolveDisplayName(context: Context, uri: Uri, filePath: String?): String {
        if (!filePath.isNullOrBlank()) {
            return File(filePath).name.ifBlank { "Audiobook" }
        }
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.takeIf { it.isNotBlank() } else null
            }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "Audiobook"
    }

    private fun resolveFileSize(context: Context, uri: Uri, filePath: String?): Long {
        if (!filePath.isNullOrBlank()) {
            val f = File(filePath)
            if (f.isFile) return f.length().coerceAtLeast(0L)
        }
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getLong(0).coerceAtLeast(0L) else 0L
            } ?: 0L
        }.getOrDefault(0L)
    }
}
