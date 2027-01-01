package com.subcolab.android.media

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.subcolab.android.model.AudiobookChapter
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

/**
 * Lightweight, leak-safe `.m4b` / MP4 chapter parser and audio metadata prober.
 *
 * - Parses Nero `chpl` chapter boxes directly from the MP4/M4B container (zero native libs!).
 * - Always closes `MediaMetadataRetriever`, `ParcelFileDescriptor`, and streams via `.use {}` / `finally`.
 * - Falls back cleanly to a single chapter if no embedded chapter markers exist.
 */
object AudiobookChapterParser {

    data class ParsedAudioMetadata(
        val title: String,
        val author: String?,
        val durationMs: Long,
        val fileSizeBytes: Long,
        val chapters: List<AudiobookChapter>,
    )

    private const val MAX_CHPL_BYTES = 256 * 1024
    private const val MAX_ATOM_SCAN_STEPS = 512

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

        val retriever = MediaMetadataRetriever()
        try {
            if (!fallbackFilePath.isNullOrBlank() && File(fallbackFilePath).isFile) {
                retriever.setDataSource(fallbackFilePath)
            } else {
                retriever.setDataSource(context, uri)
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
        } catch (_: Throwable) {
            // Best-effort metadata probe; keep safe fallbacks.
        } finally {
            runCatching { retriever.release() }
        }

        val cleanTitle = rawTitle?.trim()?.takeIf { it.isNotEmpty() }
            ?: displayName.substringBeforeLast('.').replace('_', ' ').trim().ifBlank { "Audiobook" }

        val uriString = uri.toString()
        val parsedEmbeddedChapters = tryParseNeroChapters(context, uri, fallbackFilePath, uriString, durationMs, fileSize)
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
        )
    }

    private fun tryParseNeroChapters(
        context: Context,
        uri: Uri,
        filePath: String?,
        uriString: String,
        totalDurationMs: Long,
        fileSizeBytes: Long,
    ): List<AudiobookChapter> {
        val ext = (filePath ?: uriString).substringAfterLast('.', "").substringBefore('?').lowercase()
        if (ext !in setOf("m4b", "m4a", "mp4", "mp4a")) return emptyList()
        val chplBytes = runCatching {
            if (!filePath.isNullOrBlank() && File(filePath).isFile) {
                RandomAccessFile(filePath, "r").use { raf -> findChplBox(raf, 0L, raf.length()) }
            } else {
                context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                    java.io.FileInputStream(pfd.fileDescriptor).use { fis ->
                        findChplBoxFromStream(fis, fileSizeBytes)
                    }
                }
            }
        }.getOrNull() ?: return emptyList()

        return decodeNeroChplBox(
            chplPayload = chplBytes,
            uriString = uriString,
            filePath = filePath,
            totalDurationMs = totalDurationMs,
            fileSizeBytes = fileSizeBytes,
        )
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

    private fun findChplBox(raf: RandomAccessFile, startOffset: Long, endOffset: Long): ByteArray? {
        var pos = startOffset
        var steps = 0
        val header = ByteArray(8)
        while (pos + 8 <= endOffset && steps++ < MAX_ATOM_SCAN_STEPS) {
            raf.seek(pos)
            if (raf.read(header) != 8) return null
            val sizeU32 = ByteBuffer.wrap(header, 0, 4).order(ByteOrder.BIG_ENDIAN).int.toLong() and 0xFFFFFFFFL
            val type = String(header, 4, 4, Charsets.US_ASCII)
            var headerLen = 8L
            val boxSize = when (sizeU32) {
                0L -> endOffset - pos
                1L -> {
                    if (pos + 16 > endOffset) return null
                    headerLen = 16L
                    raf.readLong()
                }
                else -> sizeU32
            }
            if (boxSize < headerLen || pos + boxSize > endOffset) return null
            val payloadStart = pos + headerLen
            val payloadEnd = pos + boxSize
            when (type) {
                "moov", "udta" -> {
                    val found = findChplBox(raf, payloadStart, payloadEnd)
                    if (found != null) return found
                }
                "chpl" -> {
                    val len = (payloadEnd - payloadStart).toInt()
                    if (len in 10..MAX_CHPL_BYTES) {
                        val data = ByteArray(len)
                        raf.seek(payloadStart)
                        raf.readFully(data)
                        return data
                    }
                    return null
                }
            }
            pos = payloadEnd
        }
        return null
    }

    private fun findChplBoxFromStream(stream: InputStream, totalBytes: Long): ByteArray? {
        // Lightweight bounded scan only for files whose metadata is near the start (< 16 MB read cap).
        val maxRead = 16L * 1024L * 1024L
        val limit = if (totalBytes in 1L..maxRead) totalBytes else maxRead
        val buf = ByteArray(8)
        var offset = 0L
        var steps = 0
        while (offset + 8 <= limit && steps++ < MAX_ATOM_SCAN_STEPS) {
            if (readExact(stream, buf) < 8) return null
            val sizeU32 = ByteBuffer.wrap(buf, 0, 4).order(ByteOrder.BIG_ENDIAN).int.toLong() and 0xFFFFFFFFL
            val type = String(buf, 4, 4, Charsets.US_ASCII)
            val headerLen = 8L
            if (sizeU32 < headerLen || sizeU32 > maxRead) {
                return null
            }
            val payloadLen = (sizeU32 - headerLen).toInt()
            if (type == "moov" && payloadLen in 8..MAX_CHPL_BYTES * 8) {
                val moovBytes = ByteArray(payloadLen)
                if (readExact(stream, moovBytes) < payloadLen) return null
                return findChplInByteArray(moovBytes, 0, moovBytes.size)
            }
            skipExact(stream, payloadLen.toLong())
            offset += sizeU32
        }
        return null
    }

    private fun findChplInByteArray(data: ByteArray, start: Int, end: Int): ByteArray? {
        var pos = start
        var steps = 0
        while (pos + 8 <= end && steps++ < MAX_ATOM_SCAN_STEPS) {
            val size = ByteBuffer.wrap(data, pos, 4).order(ByteOrder.BIG_ENDIAN).int
            val type = String(data, pos + 4, 4, Charsets.US_ASCII)
            if (size < 8 || pos + size > end) return null
            val payloadStart = pos + 8
            val payloadEnd = pos + size
            when (type) {
                "moov", "udta" -> findChplInByteArray(data, payloadStart, payloadEnd)?.let { return it }
                "chpl" -> {
                    val len = payloadEnd - payloadStart
                    if (len in 10..MAX_CHPL_BYTES) {
                        return data.copyOfRange(payloadStart, payloadEnd)
                    }
                    return null
                }
            }
            pos = payloadEnd
        }
        return null
    }

    private fun readExact(stream: InputStream, target: ByteArray): Int {
        var readTotal = 0
        while (readTotal < target.size) {
            val n = stream.read(target, readTotal, target.size - readTotal)
            if (n <= 0) break
            readTotal += n
        }
        return readTotal
    }

    private fun skipExact(stream: InputStream, bytes: Long) {
        var remaining = bytes
        while (remaining > 0L) {
            val skipped = stream.skip(remaining)
            if (skipped <= 0L) {
                if (stream.read() < 0) break
                remaining -= 1L
            } else {
                remaining -= skipped
            }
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
