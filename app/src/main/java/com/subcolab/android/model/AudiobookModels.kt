package com.subcolab.android.model

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Pure JVM-testable domain models and helpers for SUBCOLAB v3.0.0 Audiobooks.
 *
 * Strictly scoped to audio playback: NO ebooks, EPUB, PDF, .smil, bookmarks, quotes, or notes.
 */

@Serializable
enum class AudiobookStatus(val label: String) {
    NOT_STARTED("Not Started"),
    IN_PROGRESS("In Progress"),
    COMPLETED("Completed"),
}

@Serializable
enum class AudiobookSortMode(val label: String) {
    LAST_LISTENED("Last Listened"),
    TITLE_ASC("Title (A–Z)"),
    AUTHOR_ASC("Author (A–Z)"),
    DURATION_DESC("Duration (Longest)"),
    DURATION_ASC("Duration (Shortest)"),
    TIME_REMAINING("Time Remaining"),
    DATE_ADDED("Date Added"),
    PROGRESS_DESC("Progress %"),
}

@Serializable
enum class AudiobookFilterMode(val label: String) {
    ALL("All"),
    IN_PROGRESS("In Progress"),
    NOT_STARTED("Not Started"),
    COMPLETED("Completed"),
}

enum class AudioMediaOrigin {
    MUSIC,
    PODCAST,
    AUDIOBOOK,
}

@Serializable
enum class AudiobookViewMode(val label: String) {
    GRID("Grid"),
    LIST("List"),
}

@Serializable
enum class AudiobookAutoRewindOption(val seconds: Int, val label: String) {
    OFF(0, "Off"),
    SEC_3(3, "3s"),
    SEC_5(5, "5s"),
    SEC_10(10, "10s"),
    SEC_30(30, "30s"),
    ;

    companion object {
        fun fromSeconds(seconds: Int): AudiobookAutoRewindOption =
            entries.firstOrNull { it.seconds == seconds } ?: SEC_5
    }
}

@Serializable
enum class SleepTimerPreset(val label: String, val durationMs: Long) {
    OFF("Off", 0L),
    MIN_15("15m", 15L * 60L * 1000L),
    MIN_30("30m", 30L * 60L * 1000L),
    MIN_45("45m", 45L * 60L * 1000L),
    MIN_60("60m", 60L * 60L * 1000L),
    END_OF_CHAPTER("End of Chapter", -1L),
}

@Serializable
enum class ListeningHistoryReason(val label: String) {
    PLAY("Play"),
    PAUSE("Pause"),
    SEEK("Seek"),
}

@Serializable
data class ListeningHistoryEntry(
    val timestampMs: Long,
    val chapterIndex: Int = 0,
    val recordedAtMs: Long = 0L,
    val reason: ListeningHistoryReason = ListeningHistoryReason.SEEK,
)

@Serializable
data class AudiobookChapter(
    val id: String = "",
    val title: String = "Chapter",
    val uriString: String = "",
    val filePath: String? = null,
    val startOffsetMs: Long = 0L,
    val durationMs: Long = 0L,
    val fileSizeBytes: Long = 0L,
) {
    val isSingleFileSegment: Boolean
        get() = startOffsetMs > 0L
}

@Serializable
data class AudiobookEntry(
    val id: String = "",
    val title: String = "Audiobook",
    val author: String? = null,
    val coverArtPath: String? = null,
    val chapters: List<AudiobookChapter> = emptyList(),
    val currentChapterIndex: Int = 0,
    val currentPositionMs: Long = 0L,
    val completed: Boolean = false,
    val playbackSpeed: Float = 1.0f,
    val totalDurationMs: Long = 0L,
    val lastPlayedAtMs: Long = 0L,
    val addedAtMs: Long = 0L,
    val listeningHistory: List<ListeningHistoryEntry> = emptyList(),
    // v3.1.0 optional device-only eBook & Colab T4 sync persistence (all defaulted for v3.0.x compatibility)
    val ebookUriString: String? = null,
    val ebookFormat: EbookFormat? = null,
    val ebookDisplayName: String? = null,
    val ebookChapterIndex: Int = 0,
    val ebookPageIndex: Int = 0,
    val ebookScrollOffsetPx: Int = 0,
    val ebookTheme: EbookTheme = EbookTheme.OLED_BLACK,
    val ebookFontFamily: TranscriptFontFamily = TranscriptFontFamily.SANS,
    val ebookFontSizeSp: Int = 16,
    val ebookPdfViewMode: EbookPdfViewMode = EbookPdfViewMode.SCROLL,
    val ebookAutoScrollSpeedPxPerSec: Float = EbookSyncHelpers.DEFAULT_AUTO_SCROLL_PX_PER_SEC,
    val ebookAutoFlipSeconds: Int = EbookSyncHelpers.DEFAULT_AUTO_FLIP_SECONDS,
    val syncMapPath: String? = null,
    val syncOffsetMs: Long = 0L,
    val syncModeLabel: String? = null,
    // v3.1.7 separated eBook sync vs standalone Whisper transcript storage (all defaulted)
    val ebookSyncPath: String? = null,
    val transcriptPath: String? = null,
    val ebookSyncModeLabel: String? = null,
    val transcriptModeLabel: String? = null,
) {
    val hasAttachedEbook: Boolean
        get() = !ebookUriString.isNullOrBlank()

    fun clearEbookAndSyncState(): AudiobookEntry = copy(
        ebookUriString = null,
        ebookFormat = null,
        ebookDisplayName = null,
        ebookChapterIndex = 0,
        ebookPageIndex = 0,
        ebookScrollOffsetPx = 0,
        syncMapPath = null,
        syncOffsetMs = 0L,
        syncModeLabel = null,
        ebookSyncPath = null,
        ebookSyncModeLabel = null,
    )

    val isMultiFileBook: Boolean
        get() = chapters.map { it.uriString }.distinct().size > 1

    val resolvedChapterIndex: Int
        get() = if (chapters.isEmpty()) 0 else currentChapterIndex.coerceIn(0, chapters.lastIndex)

    val currentChapter: AudiobookChapter?
        get() = chapters.getOrNull(resolvedChapterIndex)

    val resolvedTotalDurationMs: Long
        get() {
            val fromChapters = if (chapters.isEmpty()) {
                0L
            } else if (!isMultiFileBook && chapters.any { it.startOffsetMs > 0L }) {
                chapters.maxOf { it.startOffsetMs + it.durationMs.coerceAtLeast(0L) }
            } else {
                chapters.sumOf { it.durationMs.coerceAtLeast(0L) }
            }
            return max(totalDurationMs.coerceAtLeast(0L), fromChapters)
        }

    val status: AudiobookStatus
        get() = AudiobookEngineHelpers.resolveStatus(this)

    val matchKeys: Set<String>
        get() {
            val keys = LinkedHashSet<String>()
            keys.add(id)
            keys.add("abook:$id")
            chapters.forEach { ch ->
                keys.addAll(
                    CanonicalMediaIdentity.buildKeysForCandidate(
                        uriString = ch.uriString,
                        filePath = ch.filePath,
                        displayName = ch.filePath?.substringAfterLast('/') ?: ch.title,
                        fileSizeBytes = ch.fileSizeBytes,
                    ),
                )
            }
            return keys
        }
}

@Serializable
data class AudiobookSettingsState(
    val viewMode: AudiobookViewMode = AudiobookViewMode.GRID,
    val sortMode: AudiobookSortMode = AudiobookSortMode.LAST_LISTENED,
    val autoRewindSec: Int = 5,
    val volumeBoostEnabled: Boolean = false,
    val skipSilenceEnabled: Boolean = false,
    val oledPlayerEnabled: Boolean = false,
)

@Serializable
data class AudiobookStatsState(
    val totalListenedMs: Long = 0L,
    val completedBookCount: Int = 0,
) {
    val hoursListened: Double
        get() = (totalListenedMs.coerceAtLeast(0L) / 3_600_000.0)
}

data class AudiobookProgressSnapshot(
    val chapterIndex: Int,
    val chapterPositionMs: Long,
    val chapterDurationMs: Long,
    val chapterProgressFraction: Float,
    val elapsedBookMs: Long,
    val totalBookMs: Long,
    val remainingBookMs: Long,
    val bookProgressFraction: Float,
)

object AudiobookEngineHelpers {
    const val MAX_HISTORY_PER_BOOK = 15
    const val SLEEP_FADE_DURATION_MS = 6_000L

    fun resolveStatus(book: AudiobookEntry): AudiobookStatus {
        if (book.completed) return AudiobookStatus.COMPLETED
        val idx = book.resolvedChapterIndex
        val hasProgress = book.currentPositionMs > 0L || idx > 0 || book.lastPlayedAtMs > 0L
        return if (hasProgress) AudiobookStatus.IN_PROGRESS else AudiobookStatus.NOT_STARTED
    }

    fun computeDualProgress(
        book: AudiobookEntry,
        liveChapterIndex: Int = book.resolvedChapterIndex,
        livePositionMs: Long = book.currentPositionMs,
    ): AudiobookProgressSnapshot {
        val chapters = book.chapters
        val safeTotalBookMs = book.resolvedTotalDurationMs
        if (chapters.isEmpty()) {
            val safePos = livePositionMs.coerceAtLeast(0L)
            val frac = if (safeTotalBookMs > 0L) (safePos.toFloat() / safeTotalBookMs.toFloat()).coerceIn(0f, 1f) else 0f
            return AudiobookProgressSnapshot(
                chapterIndex = 0,
                chapterPositionMs = safePos,
                chapterDurationMs = safeTotalBookMs,
                chapterProgressFraction = if (book.completed) 1f else frac,
                elapsedBookMs = if (book.completed) safeTotalBookMs else safePos.coerceAtMost(safeTotalBookMs.takeIf { it > 0L } ?: safePos),
                totalBookMs = safeTotalBookMs,
                remainingBookMs = if (book.completed) 0L else (safeTotalBookMs - safePos).coerceAtLeast(0L),
                bookProgressFraction = if (book.completed) 1f else frac,
            )
        }
        val safeIdx = liveChapterIndex.coerceIn(0, chapters.lastIndex)
        val ch = chapters[safeIdx]
        val chDur = ch.durationMs.coerceAtLeast(0L)
        val isEmbeddedOffsets = !book.isMultiFileBook && chapters.any { it.startOffsetMs > 0L }
        val chPos = if (isEmbeddedOffsets) {
            val relative = if (livePositionMs >= ch.startOffsetMs) livePositionMs - ch.startOffsetMs else livePositionMs
            relative.coerceIn(0L, if (chDur > 0L) chDur else Long.MAX_VALUE)
        } else {
            livePositionMs.coerceIn(0L, if (chDur > 0L) chDur else Long.MAX_VALUE)
        }
        val elapsedBefore = if (isEmbeddedOffsets) {
            ch.startOffsetMs.coerceAtLeast(0L)
        } else {
            chapters.take(safeIdx).sumOf { it.durationMs.coerceAtLeast(0L) }
        }
        val rawElapsed = elapsedBefore + chPos
        val elapsedBook = if (book.completed) {
            safeTotalBookMs
        } else if (safeTotalBookMs > 0L) {
            rawElapsed.coerceIn(0L, safeTotalBookMs)
        } else {
            rawElapsed.coerceAtLeast(0L)
        }
        val remainingBook = if (book.completed) 0L else (safeTotalBookMs - elapsedBook).coerceAtLeast(0L)
        val chFrac = when {
            book.completed && safeIdx == chapters.lastIndex -> 1f
            chDur > 0L -> (chPos.toFloat() / chDur.toFloat()).coerceIn(0f, 1f)
            else -> 0f
        }
        val bookFrac = when {
            book.completed -> 1f
            safeTotalBookMs > 0L -> (elapsedBook.toFloat() / safeTotalBookMs.toFloat()).coerceIn(0f, 1f)
            else -> 0f
        }
        return AudiobookProgressSnapshot(
            chapterIndex = safeIdx,
            chapterPositionMs = chPos,
            chapterDurationMs = chDur,
            chapterProgressFraction = chFrac,
            elapsedBookMs = elapsedBook,
            totalBookMs = safeTotalBookMs,
            remainingBookMs = remainingBook,
            bookProgressFraction = bookFrac,
        )
    }

    fun filterBooks(
        books: List<AudiobookEntry>,
        filter: AudiobookFilterMode,
        query: String = "",
    ): List<AudiobookEntry> {
        val q = query.trim().lowercase()
        return books.filter { book ->
            val matchesFilter = when (filter) {
                AudiobookFilterMode.ALL -> true
                AudiobookFilterMode.IN_PROGRESS -> book.status == AudiobookStatus.IN_PROGRESS
                AudiobookFilterMode.NOT_STARTED -> book.status == AudiobookStatus.NOT_STARTED
                AudiobookFilterMode.COMPLETED -> book.status == AudiobookStatus.COMPLETED
            }
            if (!matchesFilter) return@filter false
            if (q.isEmpty()) return@filter true
            book.title.lowercase().contains(q) ||
                book.author.orEmpty().lowercase().contains(q) ||
                book.chapters.any { it.title.lowercase().contains(q) }
        }
    }

    fun sortBooks(
        books: List<AudiobookEntry>,
        sortMode: AudiobookSortMode,
    ): List<AudiobookEntry> {
        return when (sortMode) {
            AudiobookSortMode.LAST_LISTENED -> books.sortedWith(
                compareByDescending<AudiobookEntry> { it.lastPlayedAtMs }
                    .thenByDescending { it.addedAtMs }
                    .thenBy { it.title.lowercase() },
            )
            AudiobookSortMode.TITLE_ASC -> books.sortedBy { it.title.lowercase() }
            AudiobookSortMode.AUTHOR_ASC -> books.sortedWith(
                compareBy<AudiobookEntry> { it.author.isNullOrBlank() }
                    .thenBy { it.author.orEmpty().lowercase() }
                    .thenBy { it.title.lowercase() },
            )
            AudiobookSortMode.DURATION_DESC -> books.sortedWith(
                compareByDescending<AudiobookEntry> { it.resolvedTotalDurationMs }
                    .thenBy { it.title.lowercase() },
            )
            AudiobookSortMode.DURATION_ASC -> books.sortedWith(
                compareBy<AudiobookEntry> { it.resolvedTotalDurationMs }
                    .thenBy { it.title.lowercase() },
            )
            AudiobookSortMode.TIME_REMAINING -> books.sortedWith(
                compareBy<AudiobookEntry> { it.completed }
                    .thenBy { computeDualProgress(it).remainingBookMs }
                    .thenBy { it.title.lowercase() },
            )
            AudiobookSortMode.DATE_ADDED -> books.sortedWith(
                compareByDescending<AudiobookEntry> { it.addedAtMs }
                    .thenBy { it.title.lowercase() },
            )
            AudiobookSortMode.PROGRESS_DESC -> books.sortedWith(
                compareByDescending<AudiobookEntry> { computeDualProgress(it).bookProgressFraction }
                    .thenBy { it.title.lowercase() },
            )
        }
    }

    fun findContinueListeningBook(books: List<AudiobookEntry>): AudiobookEntry? {
        return books
            .filter { !it.completed && it.status == AudiobookStatus.IN_PROGRESS }
            .maxByOrNull { it.lastPlayedAtMs }
    }

    /**
     * Records a lightweight history entry capped strictly at [MAX_HISTORY_PER_BOOK] (15).
     * Oldest entries are evicted immediately so RAM & JSON storage stay bounded.
     */
    fun appendHistoryCapped(
        existing: List<ListeningHistoryEntry>,
        incoming: ListeningHistoryEntry,
        maxEntries: Int = MAX_HISTORY_PER_BOOK,
    ): List<ListeningHistoryEntry> {
        val cap = maxEntries.coerceAtLeast(1)
        val last = existing.lastOrNull()
        if (last != null &&
            last.chapterIndex == incoming.chapterIndex &&
            abs(last.timestampMs - incoming.timestampMs) < 1_000L &&
            last.reason == incoming.reason
        ) {
            return existing.takeLast(cap)
        }
        return (existing + incoming).takeLast(cap)
    }

    fun popLastUndoTarget(history: List<ListeningHistoryEntry>): Pair<ListeningHistoryEntry?, List<ListeningHistoryEntry>> {
        if (history.isEmpty()) return null to emptyList()
        return history.last() to history.dropLast(1)
    }

    fun applyAutoRewind(positionMs: Long, rewindSeconds: Int): Long {
        val rewindMs = rewindSeconds.coerceAtLeast(0).toLong() * 1_000L
        return (positionMs.coerceAtLeast(0L) - rewindMs).coerceAtLeast(0L)
    }

    fun computeSleepFadeVolume(
        remainingMs: Long,
        fadeWindowMs: Long = SLEEP_FADE_DURATION_MS,
    ): Float {
        if (remainingMs <= 0L) return 0f
        if (fadeWindowMs <= 0L || remainingMs >= fadeWindowMs) return 1f
        val linear = (remainingMs.toFloat() / fadeWindowMs.toFloat()).coerceIn(0f, 1f)
        // Gentle quadratic ease-out curve for pleasant fade-out.
        return (linear * linear).coerceIn(0f, 1f)
    }

    fun reorderChapters(
        book: AudiobookEntry,
        fromIndex: Int,
        toIndex: Int,
    ): AudiobookEntry {
        val list = book.chapters
        if (fromIndex !in list.indices || toIndex !in list.indices || fromIndex == toIndex) return book
        val mutable = list.toMutableList()
        val moved = mutable.removeAt(fromIndex)
        mutable.add(toIndex, moved)
        val nextCurrentIdx = when {
            book.currentChapterIndex == fromIndex -> toIndex
            fromIndex < book.currentChapterIndex && toIndex >= book.currentChapterIndex -> book.currentChapterIndex - 1
            fromIndex > book.currentChapterIndex && toIndex <= book.currentChapterIndex -> book.currentChapterIndex + 1
            else -> book.currentChapterIndex
        }.coerceIn(0, mutable.lastIndex)
        return book.copy(
            chapters = mutable,
            currentChapterIndex = nextCurrentIdx,
            totalDurationMs = mutable.sumOf { it.durationMs.coerceAtLeast(0L) },
        )
    }

    fun removeChapter(
        book: AudiobookEntry,
        chapterIndex: Int,
    ): AudiobookEntry {
        if (book.chapters.size <= 1 || chapterIndex !in book.chapters.indices) return book
        val mutable = book.chapters.toMutableList()
        mutable.removeAt(chapterIndex)
        val nextIdx = when {
            book.currentChapterIndex > chapterIndex -> book.currentChapterIndex - 1
            book.currentChapterIndex >= mutable.size -> mutable.lastIndex
            else -> book.currentChapterIndex
        }.coerceIn(0, mutable.lastIndex)
        val nextPos = if (chapterIndex == book.currentChapterIndex) 0L else book.currentPositionMs
        return book.copy(
            chapters = mutable,
            currentChapterIndex = nextIdx,
            currentPositionMs = nextPos,
            totalDurationMs = mutable.sumOf { it.durationMs.coerceAtLeast(0L) },
        )
    }

    fun deduplicateAudiobooks(books: List<AudiobookEntry>): List<AudiobookEntry> {
        if (books.size <= 1) return books
        val seenIds = HashSet<String>(books.size)
        val seenPrimaryKeys = HashSet<String>(books.size * 2)
        val out = ArrayList<AudiobookEntry>(books.size)
        for (book in books) {
            if (book.id in seenIds) continue
            val candidateKeys = book.chapters.flatMap { ch ->
                CanonicalMediaIdentity.buildKeysForCandidate(
                    uriString = ch.uriString,
                    filePath = ch.filePath,
                    displayName = ch.filePath?.substringAfterLast('/') ?: ch.title,
                    fileSizeBytes = ch.fileSizeBytes,
                )
            }.toSet()
            if (candidateKeys.isNotEmpty() && candidateKeys.all { it in seenPrimaryKeys }) continue
            seenIds.add(book.id)
            seenPrimaryKeys.addAll(candidateKeys)
            out.add(book)
        }
        return out
    }

    fun toAudioTrackItem(book: AudiobookEntry, chapterIndex: Int = book.resolvedChapterIndex): AudioTrackItem {
        val ch = book.chapters.getOrNull(chapterIndex.coerceIn(0, (book.chapters.size - 1).coerceAtLeast(0)))
        val uri = ch?.uriString.orEmpty()
        val path = ch?.filePath
        val ext = (path ?: uri).substringAfterLast('.', "m4b").substringBefore('?').lowercase().ifBlank { "m4b" }
        val isEmbeddedOffsets = !book.isMultiFileBook && book.chapters.any { it.startOffsetMs > 0L }
        val dur = if (isEmbeddedOffsets) book.resolvedTotalDurationMs else (ch?.durationMs ?: book.resolvedTotalDurationMs)
        return AudioTrackItem(
            id = "abook:${book.id}:${ch?.id ?: "0"}",
            title = if (book.chapters.size > 1 && ch != null) "${book.title} — ${ch.title}" else book.title,
            artist = book.author,
            album = book.title,
            durationMs = dur.coerceAtLeast(0L),
            uriString = uri,
            filePath = path,
            coverArtPath = book.coverArtPath,
            ext = ext,
            isFromSubcolab = false,
            createdAtMs = book.addedAtMs,
            isPodcast = true,
            resumePositionMs = if (isEmbeddedOffsets) book.currentPositionMs else book.currentPositionMs,
            lastPlayedAtMs = book.lastPlayedAtMs,
            isPodcastCompleted = book.completed,
            matchKeys = book.matchKeys + setOf("abook:${book.id}"),
            isVideo = false,
        )
    }

    fun extractAudiobookIdFromTrack(track: AudioTrackItem?): String? {
        if (track == null) return null
        if (track.id.startsWith("abook:")) {
            val rest = track.id.removePrefix("abook:")
            return rest.substringBefore(':').takeIf { it.isNotBlank() }
        }
        return track.matchKeys.firstOrNull { it.startsWith("abook:") }?.removePrefix("abook:")?.takeIf { it.isNotBlank() }
    }

    fun resolveMediaOrigin(track: AudioTrackItem?): AudioMediaOrigin {
        if (track == null) return AudioMediaOrigin.MUSIC
        if (extractAudiobookIdFromTrack(track) != null) return AudioMediaOrigin.AUDIOBOOK
        if (track.isPodcast) return AudioMediaOrigin.PODCAST
        return AudioMediaOrigin.MUSIC
    }

    fun countCompletedBooks(books: List<AudiobookEntry>): Int = books.count { it.completed }

    fun formatDurationCompact(ms: Long): String {
        val totalSec = (ms.coerceAtLeast(0L) / 1_000L)
        val hours = totalSec / 3_600L
        val mins = (totalSec % 3_600L) / 60L
        val secs = totalSec % 60L
        return when {
            hours > 0L -> "${hours}h ${mins}m"
            mins > 0L -> "${mins}m ${secs}s"
            else -> "${secs}s"
        }
    }

    fun formatRemainingLabel(remainingMs: Long): String {
        if (remainingMs <= 0L) return "Finished"
        return "${formatDurationCompact(remainingMs)} left"
    }

    fun formatHoursStat(totalListenedMs: Long): String {
        val hours = totalListenedMs.coerceAtLeast(0L) / 3_600_000.0
        return if (hours < 0.1 && totalListenedMs > 0L) {
            "<0.1h"
        } else {
            String.format(java.util.Locale.US, "%.1fh", hours)
        }
    }

    /**
     * Computes a tasteful muted dominant tint ARGB int from sampled pixel colors.
     * Pure JVM-testable (no Android Bitmap dependency).
     */
    fun computeDominantTintArgb(pixels: IntArray, fallbackArgb: Int = 0xFF2B2118.toInt()): Int {
        if (pixels.isEmpty()) return fallbackArgb
        var sumR = 0L
        var sumG = 0L
        var sumB = 0L
        var count = 0L
        for (px in pixels) {
            val a = (px ushr 24) and 0xFF
            if (a < 128) continue
            val r = (px ushr 16) and 0xFF
            val g = (px ushr 8) and 0xFF
            val b = px and 0xFF
            val mx = max(r, max(g, b))
            val mn = min(r, min(g, b))
            val sat = if (mx == 0) 0f else (mx - mn).toFloat() / mx.toFloat()
            val lum = (0.299f * r + 0.587f * g + 0.114f * b) / 255f
            if (lum < 0.08f || lum > 0.92f) continue
            val weight = if (sat > 0.2f) 3L else 1L
            sumR += r * weight
            sumG += g * weight
            sumB += b * weight
            count += weight
        }
        if (count == 0L) return fallbackArgb
        val avgR = ((sumR / count).toInt() * 0.42f).toInt().coerceIn(14, 110)
        val avgG = ((sumG / count).toInt() * 0.42f).toInt().coerceIn(14, 110)
        val avgB = ((sumB / count).toInt() * 0.42f).toInt().coerceIn(14, 110)
        return (0xFF shl 24) or (avgR shl 16) or (avgG shl 8) or avgB
    }
}
