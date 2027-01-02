package com.subcolab.android.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.max
import kotlin.math.min

/**
 * Pure JVM-testable models & helpers for SUBCOLAB v3.1.0:
 * - Dedicated long-form skip row (-5m, -1m, -10s, +10s, +1m, +5m)
 * - Lightweight device-only eBook viewer (.epub, .pdf, .txt)
 * - 5 uniform color themes + GPU PDF filter specs
 * - 2-second auto-hide dock state machine + FLAG_KEEP_SCREEN_ON condition
 * - All-in-Colab T4 CTC forced alignment + faster-whisper large-v3-turbo sync map
 */

@Serializable
enum class EbookFormat(val label: String, val extensions: Set<String>) {
    EPUB("EPUB", setOf("epub")),
    PDF("PDF", setOf("pdf")),
    TXT("TXT", setOf("txt", "text")),
    ;

    companion object {
        fun fromMimeOrName(mimeType: String?, displayName: String?): EbookFormat? {
            val mime = mimeType?.trim()?.lowercase().orEmpty()
            when {
                mime == "application/epub+zip" || mime.contains("epub") -> return EPUB
                mime == "application/pdf" || mime.contains("pdf") -> return PDF
                mime == "text/plain" -> return TXT
            }
            val ext = displayName
                ?.substringAfterLast('.', "")
                ?.substringBefore('?')
                ?.trim()
                ?.lowercase()
                .orEmpty()
            return entries.firstOrNull { ext in it.extensions }
        }
    }
}

@Serializable
enum class EbookTheme(
    val label: String,
    val backgroundArgb: Long,
    val textArgb: Long,
    val secondaryTextArgb: Long,
    val highlightArgb: Long,
    val surfaceArgb: Long,
) {
    LIGHT(
        label = "Light",
        backgroundArgb = 0xFFFFFFFFL,
        textArgb = 0xFF1A1D21L,
        secondaryTextArgb = 0xFF5D6673L,
        highlightArgb = 0x44F5B041L,
        surfaceArgb = 0xFFF1F3F5L,
    ),
    CREAM(
        label = "Cream",
        backgroundArgb = 0xFFFAF3E0L,
        textArgb = 0xFF2B2418L,
        secondaryTextArgb = 0xFF6B5D47L,
        highlightArgb = 0x4CE6A23CL,
        surfaceArgb = 0xFFF1E7CEL,
    ),
    SEPIA(
        label = "Sepia",
        backgroundArgb = 0xFFF0E2C4L,
        textArgb = 0xFF332617L,
        secondaryTextArgb = 0xFF6E573CL,
        highlightArgb = 0x55D4882AL,
        surfaceArgb = 0xFFE6D4B0L,
    ),
    NIGHT_CREAM(
        label = "Night Cream",
        backgroundArgb = 0xFF241F1AL,
        textArgb = 0xFFE8D8BEL,
        secondaryTextArgb = 0xFFB3A084L,
        highlightArgb = 0x55D49A48L,
        surfaceArgb = 0xFF2F2821L,
    ),
    SOFT_DARK(
        label = "Soft Dark",
        backgroundArgb = 0xFF1B1E23L,
        textArgb = 0xFFE6E2D8L,
        secondaryTextArgb = 0xFF9EA6B0L,
        highlightArgb = 0x4DE5A94CL,
        surfaceArgb = 0xFF262A32L,
    ),
    OLED_BLACK(
        label = "OLED Black",
        backgroundArgb = 0xFF000000L,
        textArgb = 0xFFD8CFC0L,
        secondaryTextArgb = 0xFF999081L,
        highlightArgb = 0x55D8A149L,
        surfaceArgb = 0xFF141311L,
    ),
    ;

    val isDark: Boolean
        get() = this == NIGHT_CREAM || this == SOFT_DARK || this == OLED_BLACK
}

@Serializable
enum class EbookPdfViewMode(val label: String) {
    SCROLL("Scroll"),
    PAGE_FLIP("Page Flip"),
}

@Serializable
enum class EbookDockTab(val label: String) {
    READ("Read"),
    STYLE("Style"),
    SYNC("Sync"),
}

@Serializable
enum class SyncReaderMode(val label: String) {
    EBOOK("eBook"),
    TRANSCRIPT("Transcript"),
}

@Serializable
enum class AudiobookSyncScope(val label: String) {
    FULL("Full"),
    QUICK_15M("15m"),
}

@Serializable
enum class AudiobookSyncJobMode {
    EBOOK_CTC,
    TRANSCRIPT_WHISPER,
}

enum class LiveTabBehavior {
    SCROLL_ACTIVE,
    SHOW_EBOOK_NOT_SYNCED_HINT,
    NONE,
}

data class LegacySyncMigrationResult(
    val ebookSyncFile: java.io.File?,
    val transcriptFile: java.io.File?,
    val migratedFromLegacy: Boolean,
    val migratedKind: String? = null, // "ebook_sync" | "transcript" | null
    val migratedEntryCount: Int = 0,
)

data class ParsedCtcStatus(
    val status: String,
    val reason: String,
)

enum class ColabLifecycleEvent(val token: String) {
    SYNC_ENCODE_START("SYNC_ENCODE_START"),
    SYNC_ENCODE_DONE("SYNC_ENCODE_DONE"),
    T4_UPLOAD_START("T4_UPLOAD_START"),
    T4_ALIGN_DONE("T4_ALIGN_DONE"),
    T4_JOB_FAILED("T4_JOB_FAILED"),
    T4_JOB_CANCELLED("T4_JOB_CANCELLED"),
    T4_IDLE_DISCONNECTED("T4_IDLE_DISCONNECTED"),
    T4_IDLE_WATCHDOG_ARMED("T4_IDLE_WATCHDOG_ARMED"),
    T4_MANUAL_CLOSE("T4_MANUAL_CLOSE"),
}

@Serializable
data class PdfNormalizedBox(
    val pageIndex: Int = 0,
    val x0: Float = 0f,
    val y0: Float = 0f,
    val x1: Float = 0f,
    val y1: Float = 0f,
) {
    fun clamped(): PdfNormalizedBox {
        val cx0 = x0.coerceIn(0f, 1f)
        val cy0 = y0.coerceIn(0f, 1f)
        val cx1 = x1.coerceIn(cx0, 1f)
        val cy1 = y1.coerceIn(cy0, 1f)
        return copy(pageIndex = pageIndex.coerceAtLeast(0), x0 = cx0, y0 = cy0, x1 = cx1, y1 = cy1)
    }

    val isValid: Boolean
        get() = pageIndex >= 0 && x1 > x0 && y1 > y0 && x0 >= 0f && y0 >= 0f && x1 <= 1f && y1 <= 1f
}

@Serializable
data class SyncMapEntry(
    val id: String = "",
    val chapterIndex: Int = 0,
    val sentenceIndex: Int = 0,
    val text: String = "",
    val pageIndex: Int? = null,
    val bbox: List<Float>? = null,
    val startMs: Long = 0L,
    val endMs: Long = 0L,
    val confidence: Float = 0f,
) {
    fun normalizedPdfBox(): PdfNormalizedBox? {
        val p = pageIndex ?: return null
        val b = bbox ?: return null
        if (b.size < 4 || p < 0) return null
        val box = PdfNormalizedBox(pageIndex = p, x0 = b[0], y0 = b[1], x1 = b[2], y1 = b[3]).clamped()
        return box.takeIf { it.isValid }
    }
}

@Serializable
data class AudiobookSyncMap(
    val version: Int = 1,
    val mode: String = MODE_CTC_ALIGNMENT,
    val isTranscriptOnly: Boolean = false,
    val ctcStatus: String? = null,
    val ctcReason: String? = null,
    val firstMatchedAudioMs: Long = 0L,
    val lastMatchedAudioMs: Long = 0L,
    val firstMatchedRef: String? = null,
    val scannedPdfFallback: Boolean = false,
    val notice: String? = null,
    val totalEbookSentences: Int = 0,
    val entries: List<SyncMapEntry> = emptyList(),
) {
    /**
     * Backward-compatible detector for unlinked Whisper Turbo transcripts (including already-saved
     * v3.1.5 7,072-entry `sync_map.json` files where `id` is `w_0..w_N` and `chapterIndex == 0`).
     */
    val isEffectivelyTranscriptOnly: Boolean
        get() = isTranscriptOnly || (
            mode == MODE_WHISPER_TURBO &&
                entries.isNotEmpty() &&
                entries.all { it.id.startsWith("w_") || (it.chapterIndex == 0 && it.pageIndex == null) }
            )

    companion object {
        const val MODE_CTC_ALIGNMENT = "ctc_alignment"
        const val MODE_WHISPER_TURBO = "whisper_turbo"
        const val MODE_LOCAL_MATCH = "local_match"
        const val MODE_CTC_FAILED = "ctc_failed"
    }
}

@Serializable
data class AudiobookSyncJobState(
    val activeBookId: String? = null,
    val isRunning: Boolean = false,
    val isCancelled: Boolean = false,
    val jobMode: AudiobookSyncJobMode? = null,
    val ctcReason: String? = null,
    val statusText: String = "",
    val progressFraction: Float = 0f,
    val scannedPdfFallback: Boolean = false,
    val notice: String? = null,
    val errorMessage: String? = null,
)

sealed interface ActiveSyncResolution {
    data class UnmatchedIntro(
        val firstMatchedAudioMs: Long,
        val firstMatchedRef: String?,
    ) : ActiveSyncResolution

    data class Matched(
        val entry: SyncMapEntry,
        val entryIndex: Int,
    ) : ActiveSyncResolution

    data object None : ActiveSyncResolution
}

data class EbookSentenceItem(
    val sentenceIndex: Int,
    val chapterIndex: Int,
    val text: String,
    val isHeading: Boolean = false,
)

data class EbookChapterContent(
    val index: Int,
    val title: String,
    val sentences: List<EbookSentenceItem>,
)

sealed interface FlattenedReaderItem {
    val flatIndex: Int
    val chapterIndex: Int

    data class ChapterHeader(
        override val flatIndex: Int,
        override val chapterIndex: Int,
        val displayNumber: Int,
        val totalChapters: Int,
        val title: String,
    ) : FlattenedReaderItem

    data class SentenceRow(
        override val flatIndex: Int,
        override val chapterIndex: Int,
        val sentenceIndex: Int,
        val text: String,
        val isHeading: Boolean = false,
        val transcriptEntryIndex: Int? = null,
    ) : FlattenedReaderItem
}

data class FlattenedEbookDocument(
    val items: List<FlattenedReaderItem>,
    val chapters: List<FlattenedReaderItem.ChapterHeader>,
    val chapterHeaderFlatIndex: Map<Int, Int>,
    val sentenceFlatIndexByKey: Map<Pair<Int, Int>, Int>,
    val transcriptFlatIndexByEntry: Map<Int, Int>,
    val totalSentences: Int,
) {
    val isEmpty: Boolean get() = items.isEmpty()
}

data class AutoHideControlsState(
    val controlsVisible: Boolean = false,
    val isDraggingSlider: Boolean = false,
    val isDialogOpen: Boolean = false,
) {
    fun shouldStartAutoHideTimer(): Boolean =
        controlsVisible && !isDraggingSlider && !isDialogOpen
}

object EbookSyncHelpers {
    const val AUDIOBOOK_SYNC_DIR_NAME = "audiobook_sync"
    const val SCANNED_PDF_MIN_CHARS_PER_PAGE = 50
    const val AUTO_HIDE_DELAY_MS = 2_000L
    const val MIN_AUTO_SCROLL_PX_PER_SEC = 12f
    const val MAX_AUTO_SCROLL_PX_PER_SEC = 160f
    const val DEFAULT_AUTO_SCROLL_PX_PER_SEC = 42f
    const val MIN_AUTO_FLIP_SECONDS = 5
    const val MAX_AUTO_FLIP_SECONDS = 120
    const val DEFAULT_AUTO_FLIP_SECONDS = 20
    const val SYNC_NUDGE_STEP_MS = 1_000L
    const val MAX_SYNC_OFFSET_ABS_MS = 30L * 60L * 1_000L

    val SKIP_ROW_DELTAS_MS: List<Long> = listOf(
        -300_000L, // -5m
        -60_000L,  // -1m
        -10_000L,  // -10s
        10_000L,   // +10s
        60_000L,   // +1m
        300_000L,  // +5m
    )

    val SKIP_ROW_LABELS: List<String> = listOf(
        "-5m",
        "-1m",
        "-10s",
        "+10s",
        "+1m",
        "+5m",
    )

    private val syncJson = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        encodeDefaults = true
    }

    private val SCRIPT_OR_STYLE_REGEX = Regex(
        """<(script|style|head|noscript|svg)[^>]*>[\s\S]*?</\1>""",
        setOf(RegexOption.IGNORE_CASE),
    )
    private val BLOCK_TAG_REGEX = Regex(
        """</?(p|div|br|h[1-6]|li|tr|blockquote|section|article|hr)[^>]*>""",
        setOf(RegexOption.IGNORE_CASE),
    )
    private val ANY_TAG_REGEX = Regex("""<[^>]+>""")
    private val HEADING_BLOCK_REGEX = Regex(
        """<h[1-6][^>]*>([\s\S]*?)</h[1-6]>""",
        setOf(RegexOption.IGNORE_CASE),
    )
    private val WHITESPACE_REGEX = Regex("""[ \t\r\f\u00A0]+""")
    private val SENTENCE_SPLIT_REGEX = Regex("""(?<=[.!?…])\s+(?=["'“‘(\[]?[A-Z0-9\u00C0-\u024F])""")
    private val NUMERIC_ENTITY_REGEX = Regex("""&#(x?[0-9a-fA-F]+);""")

    fun computeSkipTargetMs(currentMs: Long, durationMs: Long, deltaMs: Long): Long {
        val safeCur = currentMs.coerceAtLeast(0L)
        val raw = safeCur + deltaMs
        return if (durationMs > 0L) {
            raw.coerceIn(0L, durationMs)
        } else {
            raw.coerceAtLeast(0L)
        }
    }

    fun isScannedPdf(totalMeaningfulChars: Int, pageCount: Int): Boolean {
        if (pageCount <= 0) return false
        val avgChars = totalMeaningfulChars.coerceAtLeast(0).toDouble() / pageCount.toDouble()
        return avgChars < SCANNED_PDF_MIN_CHARS_PER_PAGE.toDouble()
    }

    fun parseSyncMapJson(rawJson: String): Result<AudiobookSyncMap> = runCatching {
        val trimmed = rawJson.trim()
        require(trimmed.startsWith("{")) { "Sync map must be a JSON object." }
        val decoded = syncJson.decodeFromString(AudiobookSyncMap.serializer(), trimmed)
        val normalizedEntries = decoded.entries.mapIndexed { idx, entry ->
            val safeStart = entry.startMs.coerceAtLeast(0L)
            val safeEnd = max(safeStart, entry.endMs)
            val clampedBox = if (entry.bbox != null && entry.bbox.size >= 4) {
                val x0 = entry.bbox[0].coerceIn(0f, 1f)
                val y0 = entry.bbox[1].coerceIn(0f, 1f)
                val x1 = entry.bbox[2].coerceIn(x0, 1f)
                val y1 = entry.bbox[3].coerceIn(y0, 1f)
                listOf(x0, y0, x1, y1)
            } else {
                null
            }
            entry.copy(
                id = entry.id.ifBlank { "s_$idx" },
                startMs = safeStart,
                endMs = safeEnd,
                bbox = clampedBox,
                confidence = entry.confidence.coerceIn(0f, 1f),
            )
        }.sortedBy { it.startMs }
        val firstMs = if (decoded.firstMatchedAudioMs > 0L) {
            decoded.firstMatchedAudioMs
        } else {
            normalizedEntries.firstOrNull()?.startMs ?: 0L
        }
        val lastMs = max(
            decoded.lastMatchedAudioMs.coerceAtLeast(0L),
            normalizedEntries.lastOrNull()?.endMs ?: 0L,
        )
        decoded.copy(
            firstMatchedAudioMs = firstMs,
            lastMatchedAudioMs = lastMs,
            entries = normalizedEntries,
        )
    }

    fun resolveActiveSyncEntry(
        syncMap: AudiobookSyncMap?,
        audioPositionMs: Long,
        syncOffsetMs: Long = 0L,
    ): ActiveSyncResolution {
        if (syncMap == null || syncMap.entries.isEmpty()) return ActiveSyncResolution.None
        val adjustedMs = (audioPositionMs + syncOffsetMs).coerceAtLeast(0L)
        if (syncMap.firstMatchedAudioMs > 0L && adjustedMs < syncMap.firstMatchedAudioMs) {
            return ActiveSyncResolution.UnmatchedIntro(
                firstMatchedAudioMs = syncMap.firstMatchedAudioMs,
                firstMatchedRef = syncMap.firstMatchedRef,
            )
        }
        val entries = syncMap.entries
        var low = 0
        var high = entries.lastIndex
        var candidate = -1
        while (low <= high) {
            val mid = (low + high) ushr 1
            val item = entries[mid]
            if (item.startMs <= adjustedMs) {
                candidate = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        if (candidate < 0) return ActiveSyncResolution.None
        val found = entries[candidate]
        // Within entry bounds or within small tolerance gap to next entry.
        val nextStart = entries.getOrNull(candidate + 1)?.startMs ?: (found.endMs + 5_000L)
        return if (adjustedMs <= max(found.endMs, nextStart)) {
            ActiveSyncResolution.Matched(entry = found, entryIndex = candidate)
        } else {
            ActiveSyncResolution.None
        }
    }

    fun nudgeSyncOffsetMs(currentOffsetMs: Long, deltaMs: Long): Long =
        (currentOffsetMs + deltaMs).coerceIn(-MAX_SYNC_OFFSET_ABS_MS, MAX_SYNC_OFFSET_ABS_MS)

    /**
     * Computes a new `syncOffsetMs` so that `audioPositionMs + syncOffsetMs == targetEntryStartMs`.
     * Zero GPU required — instant local re-anchor!
     */
    fun computeReanchorOffsetMs(targetEntryStartMs: Long, currentAudioMs: Long): Long =
        (targetEntryStartMs - currentAudioMs).coerceIn(-MAX_SYNC_OFFSET_ABS_MS, MAX_SYNC_OFFSET_ABS_MS)

    fun shouldStartAutoHideTimer(
        controlsVisible: Boolean,
        isDraggingSlider: Boolean,
        isDialogOpen: Boolean,
    ): Boolean = controlsVisible && !isDraggingSlider && !isDialogOpen

    fun shouldKeepScreenOn(
        isAutoScrollRunning: Boolean,
        isAutoFlipRunning: Boolean,
        isReaderVisible: Boolean,
        isPlaying: Boolean,
    ): Boolean = isReaderVisible && isPlaying && (isAutoScrollRunning || isAutoFlipRunning)

    /**
     * Pure-JVM helper: reader views must NEVER clear FLAG_KEEP_SCREEN_ON when the global
     * top-bar Awake toggle is ON (matches PlayerScreen.kt behavior).
     */
    fun shouldClearKeepScreenOnFlag(
        localKeepScreenOn: Boolean,
        globalKeepScreenAwake: Boolean,
    ): Boolean = !localKeepScreenOn && !globalKeepScreenAwake

    fun decodeHtmlEntities(input: String): String {
        if (!input.contains('&')) return input
        var out = input
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&mdash;", "—")
            .replace("&ndash;", "–")
            .replace("&hellip;", "…")
            .replace("&lsquo;", "‘")
            .replace("&rsquo;", "’")
            .replace("&ldquo;", "“")
            .replace("&rdquo;", "”")
        if (out.contains("&#")) {
            out = NUMERIC_ENTITY_REGEX.replace(out) { match ->
                val raw = match.groupValues[1]
                val codePoint = runCatching {
                    if (raw.startsWith("x", ignoreCase = true)) {
                        raw.substring(1).toInt(16)
                    } else {
                        raw.toInt(10)
                    }
                }.getOrNull()
                if (codePoint != null && codePoint in 1..0x10FFFF) {
                    String(Character.toChars(codePoint))
                } else {
                    match.value
                }
            }
        }
        return out
    }

    fun stripHtmlAndDecodeEntities(rawHtml: String): String {
        if (rawHtml.isBlank()) return ""
        val withoutScripts = SCRIPT_OR_STYLE_REGEX.replace(rawHtml, " ")
        val withBreaks = BLOCK_TAG_REGEX.replace(withoutScripts, "\n")
        val withoutTags = ANY_TAG_REGEX.replace(withBreaks, "")
        val decoded = decodeHtmlEntities(withoutTags)
        return decoded
            .lineSequence()
            .map { line -> WHITESPACE_REGEX.replace(line, " ").trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
    }

    fun extractFirstHeadingText(rawHtml: String): String? {
        val m = HEADING_BLOCK_REGEX.find(rawHtml) ?: return null
        val cleaned = stripHtmlAndDecodeEntities(m.groupValues[1]).replace('\n', ' ').trim()
        return cleaned.takeIf { it.isNotBlank() && it.length <= 160 }
    }

    fun splitIntoReadableSentences(
        text: String,
        chapterIndex: Int = 0,
        startSentenceIndex: Int = 0,
    ): List<EbookSentenceItem> {
        if (text.isBlank()) return emptyList()
        val result = ArrayList<EbookSentenceItem>()
        var nextIdx = startSentenceIndex
        text.lineSequence().forEach { rawLine ->
            val line = WHITESPACE_REGEX.replace(rawLine, " ").trim()
            if (line.isEmpty()) return@forEach
            val isLikelyHeading = line.length <= 80 &&
                !line.endsWith('.') &&
                !line.endsWith(',') &&
                (line.startsWith("Chapter ", ignoreCase = true) ||
                    line.startsWith("Part ", ignoreCase = true) ||
                    line.startsWith("Prologue", ignoreCase = true) ||
                    line.startsWith("Epilogue", ignoreCase = true) ||
                    line.startsWith("Introduction", ignoreCase = true))
            val parts = if (isLikelyHeading || line.length <= 140) {
                listOf(line)
            } else {
                SENTENCE_SPLIT_REGEX.split(line).map { it.trim() }.filter { it.isNotEmpty() }
            }
            for (part in parts) {
                result.add(
                    EbookSentenceItem(
                        sentenceIndex = nextIdx++,
                        chapterIndex = chapterIndex,
                        text = part,
                        isHeading = isLikelyHeading,
                    ),
                )
            }
        }
        return result
    }

    fun decodeUrlRelativePath(path: String): String {
        val noFragment = path.substringBefore('#').substringBefore('?')
        return runCatching {
            java.net.URLDecoder.decode(noFragment, Charsets.UTF_8.name())
        }.getOrDefault(noFragment).replace('\\', '/')
    }

    fun resolveZipRelativePath(baseFilePath: String, relativeHref: String): String {
        val decodedHref = decodeUrlRelativePath(relativeHref)
        val normalizedBase = baseFilePath.replace('\\', '/')
        val baseDir = normalizedBase.substringBeforeLast('/', "")
        val combined = if (baseDir.isEmpty() || decodedHref.startsWith('/')) {
            decodedHref.trimStart('/')
        } else {
            "$baseDir/$decodedHref"
        }
        val stack = ArrayDeque<String>()
        for (segment in combined.split('/')) {
            when {
                segment.isEmpty() || segment == "." -> Unit
                segment == ".." -> if (stack.isNotEmpty()) stack.removeLast()
                else -> stack.addLast(segment)
            }
        }
        return stack.joinToString("/")
    }

    fun safeSyncBookSlug(bookId: String): String =
        bookId.replace(Regex("""[^a-zA-Z0-9._-]"""), "_").take(80).ifBlank { "book" }

    fun syncMapFileNameForBook(bookId: String): String = "${safeSyncBookSlug(bookId)}_sync_map.json"

    fun ebookSyncFileNameForBook(bookId: String): String = "${safeSyncBookSlug(bookId)}_ebook_sync.json"

    fun transcriptFileNameForBook(bookId: String): String = "${safeSyncBookSlug(bookId)}_transcript.json"

    fun writeSyncMapAtomically(destFile: java.io.File, syncMap: AudiobookSyncMap) {
        destFile.parentFile?.mkdirs()
        val tmp = java.io.File(destFile.parentFile, "${destFile.name}.tmp")
        val encoded = syncJson.encodeToString(AudiobookSyncMap.serializer(), syncMap)
        tmp.writeText(encoded, Charsets.UTF_8)
        if (destFile.exists()) {
            destFile.delete()
        }
        if (!tmp.renameTo(destFile)) {
            tmp.copyTo(destFile, overwrite = true)
            tmp.delete()
        }
    }

    /**
     * Lossless backwards-compatible migration from legacy single `${bookId}_sync_map.json`
     * into separated `${bookId}_ebook_sync.json` and `${bookId}_transcript.json`.
     * - Never overwrites an existing `ebook_sync.json` or `transcript.json`.
     * - Copies verified bytes and preserves the legacy file on disk for extra safety.
     */
    fun migrateLegacySyncMapFiles(
        syncDir: java.io.File,
        bookId: String,
        legacySyncMapPath: String? = null,
    ): LegacySyncMigrationResult {
        val ebookFile = java.io.File(syncDir, ebookSyncFileNameForBook(bookId))
        val transcriptFile = java.io.File(syncDir, transcriptFileNameForBook(bookId))
        val hasEbook = ebookFile.isFile && ebookFile.length() > 0L
        val hasTranscript = transcriptFile.isFile && transcriptFile.length() > 0L

        var migrated = false
        var migratedKind: String? = null
        var migratedCount = 0

        val legacyCandidates = listOfNotNull(
            legacySyncMapPath?.takeIf { it.isNotBlank() }?.let { java.io.File(it) },
            java.io.File(syncDir, syncMapFileNameForBook(bookId)),
        ).distinctBy { runCatching { it.canonicalPath }.getOrDefault(it.absolutePath) }

        val legacyFile = legacyCandidates.firstOrNull {
            it.isFile && it.length() > 0L &&
                it.name != ebookFile.name &&
                it.name != transcriptFile.name
        }

        if (legacyFile != null) {
            val raw = runCatching { legacyFile.readText(Charsets.UTF_8) }.getOrNull()
            val parsed = raw?.let { parseSyncMapJson(it).getOrNull() }
            if (parsed != null && parsed.entries.isNotEmpty()) {
                if (parsed.isEffectivelyTranscriptOnly) {
                    if (!hasTranscript) {
                        syncDir.mkdirs()
                        val normalized = parsed.copy(isTranscriptOnly = true)
                        writeSyncMapAtomically(transcriptFile, normalized)
                        migrated = true
                        migratedKind = "transcript"
                        migratedCount = normalized.entries.size
                    }
                } else {
                    if (!hasEbook && parsed.mode != AudiobookSyncMap.MODE_CTC_FAILED) {
                        syncDir.mkdirs()
                        writeSyncMapAtomically(ebookFile, parsed)
                        migrated = true
                        migratedKind = "ebook_sync"
                        migratedCount = parsed.entries.size
                    }
                }
            }
        }

        return LegacySyncMigrationResult(
            ebookSyncFile = ebookFile.takeIf { it.isFile && it.length() > 0L },
            transcriptFile = transcriptFile.takeIf { it.isFile && it.length() > 0L },
            migratedFromLegacy = migrated,
            migratedKind = migratedKind,
            migratedEntryCount = migratedCount,
        )
    }

    fun formatAutoFlipSeconds(seconds: Int): String = "${seconds.coerceIn(MIN_AUTO_FLIP_SECONDS, MAX_AUTO_FLIP_SECONDS)}s/page"

    fun formatSyncOffsetBadge(offsetMs: Long): String {
        if (offsetMs == 0L) return "0s"
        val sec = offsetMs / 1_000.0
        val sign = if (offsetMs > 0L) "+" else ""
        return if (offsetMs % 1_000L == 0L) {
            "$sign${offsetMs / 1_000L}s"
        } else {
            String.format(java.util.Locale.US, "%s%.1fs", sign, sec)
        }
    }

    fun buildProgressFraction(completed: Int, total: Int): Float {
        if (total <= 0) return 0f
        return (completed.toFloat() / total.toFloat()).coerceIn(0f, 1f)
    }

    fun clampProgress(value: Float): Float = min(1f, max(0f, value))

    // --- v3.1.1 Pure JVM Helpers ---

    /**
     * Always encode ALL compressed audio chunks locally on the phone BEFORE waking/allocating
     * the Colab T4 GPU runtime, avoiding idle GPU quota burn during phone encoding.
     */
    fun shouldAllocateT4BeforeEncoding(): Boolean = false

    fun shouldPromptResync(syncMapPath: String?): Boolean = !syncMapPath.isNullOrBlank()

    fun shouldShowLivePill(
        hasSyncEntries: Boolean,
        activeItemIndex: Int?,
        firstVisibleIndex: Int,
        lastVisibleIndex: Int,
    ): Boolean {
        if (!hasSyncEntries || activeItemIndex == null || activeItemIndex < 0) return false
        if (lastVisibleIndex < firstVisibleIndex) return true
        return activeItemIndex < firstVisibleIndex || activeItemIndex > lastVisibleIndex
    }

    fun formatColabLifecycleLog(event: ColabLifecycleEvent, detail: String = ""): String {
        val clean = detail.trim()
        return when {
            event == ColabLifecycleEvent.T4_JOB_CANCELLED && clean.isNotEmpty() -> "${event.token}($clean)"
            clean.isNotEmpty() -> "${event.token} $clean"
            else -> event.token
        }
    }

    fun formatEncodeDoneDetail(partCount: Int, totalBytes: Long): String {
        val mb = (totalBytes.coerceAtLeast(0L) / (1024.0 * 1024.0))
        return String.format(java.util.Locale.US, "(parts=%d, %.2fMB)", partCount.coerceAtLeast(0), mb)
    }

    /**
     * Builds SubtitleCue entries from a Whisper Turbo AudiobookSyncMap for offline Podcast reuse.
     */
    fun syncMapToSubtitleCues(syncMap: AudiobookSyncMap): List<SubtitleCue> {
        return syncMap.entries.mapIndexedNotNull { idx, entry ->
            val txt = entry.text.trim()
            if (txt.isEmpty()) return@mapIndexedNotNull null
            val start = entry.startMs.coerceAtLeast(0L)
            val end = max(start + 300L, entry.endMs)
            SubtitleCue(
                index = idx + 1,
                startMs = start,
                endMs = end,
                text = txt,
            )
        }
    }

    // --- v3.1.6 Pure JVM Helpers ---

    const val QUICK_SYNC_WINDOW_MS = 15L * 60L * 1_000L

    /**
     * Clamps a Quick Sync window (default 15m) safely into `[0L, totalDurationMs]`.
     * When starting near the end of the book, shrinks `durationMs` cleanly (or returns
     * `(0L, min(totalDurationMs, windowMs))` if `currentPosMs` is already at EOF).
     */
    fun computeQuickSyncWindow(
        currentPosMs: Long,
        totalDurationMs: Long,
        windowMs: Long = QUICK_SYNC_WINDOW_MS,
    ): Pair<Long, Long> {
        val safeWindow = windowMs.coerceAtLeast(60_000L)
        if (totalDurationMs <= 0L) {
            return currentPosMs.coerceAtLeast(0L) to safeWindow
        }
        val clampedTotal = totalDurationMs.coerceAtLeast(1L)
        val safeStart = currentPosMs.coerceIn(0L, clampedTotal)
        if (safeStart >= clampedTotal - 1_000L) {
            return 0L to min(clampedTotal, safeWindow)
        }
        val dur = min(safeWindow, clampedTotal - safeStart)
        return safeStart to dur
    }

    /**
     * Builds O(1) lookup maps from `sync_map.json` so Compose rows never run O(N) scans
     * across 7,000+ entries on every frame.
     */
    fun buildSyncMapLookupIndex(
        syncMap: AudiobookSyncMap?,
    ): Pair<Map<Pair<Int, Int>, SyncMapEntry>, Map<Int, SyncMapEntry>> {
        if (syncMap == null || syncMap.entries.isEmpty()) {
            return emptyMap<Pair<Int, Int>, SyncMapEntry>() to emptyMap()
        }
        val byChapterAndSentence = HashMap<Pair<Int, Int>, SyncMapEntry>(syncMap.entries.size * 2)
        val bySentenceIdx = HashMap<Int, SyncMapEntry>(syncMap.entries.size * 2)
        syncMap.entries.forEach { entry ->
            byChapterAndSentence.putIfAbsent(entry.chapterIndex to entry.sentenceIndex, entry)
            bySentenceIdx.putIfAbsent(entry.sentenceIndex, entry)
        }
        return byChapterAndSentence to bySentenceIdx
    }

    /**
     * Resolves the exact `LazyColumn` item index (accounting for `headerCount`, never out of bounds).
     * Returns `null` when the active cue does not belong to the currently rendered sentence list.
     */
    fun resolveRenderedListIndex(
        sentences: List<EbookSentenceItem>,
        activeEntry: SyncMapEntry?,
        isTranscriptOnly: Boolean,
        headerCount: Int = 1,
    ): Int? {
        if (activeEntry == null || sentences.isEmpty()) return null
        val safeHeader = headerCount.coerceAtLeast(0)
        val matchIdx = if (isTranscriptOnly) {
            sentences.indexOfFirst { it.sentenceIndex == activeEntry.sentenceIndex }
                .takeIf { it >= 0 }
                ?: activeEntry.sentenceIndex.takeIf { it in sentences.indices }
                ?: -1
        } else {
            sentences.indexOfFirst {
                it.chapterIndex == activeEntry.chapterIndex && it.sentenceIndex == activeEntry.sentenceIndex
            }
        }
        if (matchIdx !in sentences.indices) return null
        val target = safeHeader + matchIdx
        val maxValid = safeHeader + sentences.lastIndex
        return target.coerceIn(safeHeader, maxValid)
    }

    /**
     * Determines whether the eBook reader should switch chapters automatically to follow the active cue.
     */
    fun shouldAutoSwitchChapter(
        currentChapterIndex: Int,
        activeEntry: SyncMapEntry?,
        isTranscriptOnly: Boolean,
    ): Int? {
        if (isTranscriptOnly || activeEntry == null) return null
        return activeEntry.chapterIndex.takeIf { it >= 0 && it != currentChapterIndex }
    }

    fun formatTimestampCompact(ms: Long): String {
        val totalSec = (ms.coerceAtLeast(0L) / 1_000L)
        val hours = totalSec / 3_600L
        val mins = (totalSec % 3_600L) / 60L
        val secs = totalSec % 60L
        return if (hours > 0L) {
            String.format(java.util.Locale.US, "%d:%02d:%02d", hours, mins, secs)
        } else {
            String.format(java.util.Locale.US, "%d:%02d", mins, secs)
        }
    }

    /**
     * Compact `Sync Info` summary shown in `eBook -> Sync` tab.
     */
    fun formatSyncInfoSummary(syncMap: AudiobookSyncMap?, totalEbookSentences: Int = 0): String {
        if (syncMap == null || syncMap.entries.isEmpty()) {
            return "Sync Info: not synced yet"
        }
        val modeName = when {
            syncMap.scannedPdfFallback -> "Whisper Turbo (Scanned PDF)"
            syncMap.mode == AudiobookSyncMap.MODE_CTC_ALIGNMENT -> "MMS_FA"
            else -> "Whisper Turbo"
        }
        val count = syncMap.entries.size
        val matchedPct = if (totalEbookSentences > 0 && !syncMap.isEffectivelyTranscriptOnly) {
            ((count.toDouble() / totalEbookSentences.toDouble()) * 100.0).coerceIn(0.0, 100.0).toInt()
        } else {
            val confident = syncMap.entries.count { it.confidence > 0f }
            if (confident > 0) ((confident.toDouble() / count.toDouble()) * 100.0).toInt() else 100
        }
        val firstTs = formatTimestampCompact(syncMap.firstMatchedAudioMs)
        val kindTag = if (syncMap.isEffectivelyTranscriptOnly) " • Transcript" else ""
        return "Sync Info: $modeName$kindTag • $count entries • ${matchedPct}% • starts $firstTs"
    }

    /**
     * Separate `Live` button behavior per active inner tab:
     * - `eBook` tab strictly uses `ebook_sync.json` (NEVER jumps over to `Transcript`!).
     * - `Transcript` tab strictly uses `transcript.json`.
     */
    fun resolveLiveActionForTab(
        activeTab: SyncReaderMode,
        hasEbookSyncEntries: Boolean,
        hasTranscriptEntries: Boolean,
    ): LiveTabBehavior = when (activeTab) {
        SyncReaderMode.EBOOK -> if (hasEbookSyncEntries) {
            LiveTabBehavior.SCROLL_ACTIVE
        } else {
            LiveTabBehavior.SHOW_EBOOK_NOT_SYNCED_HINT
        }
        SyncReaderMode.TRANSCRIPT -> if (hasTranscriptEntries) {
            LiveTabBehavior.SCROLL_ACTIVE
        } else {
            LiveTabBehavior.NONE
        }
    }

    fun formatEbookSyncBadge(ebookSyncMap: AudiobookSyncMap?, fallbackTotalSentences: Int = 0): String {
        if (ebookSyncMap == null || ebookSyncMap.entries.isEmpty()) return "Not synced"
        val denom = when {
            ebookSyncMap.totalEbookSentences > 0 -> ebookSyncMap.totalEbookSentences
            fallbackTotalSentences > 0 -> fallbackTotalSentences
            else -> ebookSyncMap.entries.size
        }
        val pct = ((ebookSyncMap.entries.size.toDouble() / denom.coerceAtLeast(1).toDouble()) * 100.0)
            .coerceIn(0.0, 100.0)
            .toInt()
        return "Synced ($pct%)"
    }

    fun formatTranscriptBadge(transcriptMap: AudiobookSyncMap?): String {
        val count = transcriptMap?.entries?.size ?: 0
        return if (count <= 0) "None" else "Ready ($count lines)"
    }

    fun parseCtcStatusLine(rawLine: String): ParsedCtcStatus? {
        val trimmed = rawLine.trim()
        val body = when {
            trimmed.startsWith("@@SUBCOLAB_CTC_STATUS@@") ->
                trimmed.removePrefix("@@SUBCOLAB_CTC_STATUS@@").trim()
            trimmed.startsWith("CTC_REASON=") ->
                return ParsedCtcStatus(
                    status = "failed",
                    reason = trimmed.removePrefix("CTC_REASON=").trim().ifBlank { "unknown" },
                )
            else -> return null
        }
        val statusMatch = Regex("""\bstatus=([^\s]+)""").find(body)
        val status = statusMatch?.groupValues?.get(1)?.trim().orEmpty().ifBlank { "unknown" }
        val reasonIdx = body.indexOf("reason=")
        val reason = if (reasonIdx >= 0) {
            body.substring(reasonIdx + "reason=".length).trim().ifBlank { "unknown" }
        } else {
            "unknown"
        }
        return ParsedCtcStatus(status = status, reason = reason)
    }

    fun formatT4AlignDoneLog(
        modeLabel: String,
        ctcStatus: String,
        reason: String,
        entriesCount: Int,
    ): String {
        val cleanStatus = ctcStatus.trim().ifBlank { "unknown" }
        val cleanReason = reason.trim().replace('\n', ' ').ifBlank { "none" }
        return formatColabLifecycleLog(
            ColabLifecycleEvent.T4_ALIGN_DONE,
            "mode=$modeLabel ctc_status=$cleanStatus reason=$cleanReason entries=$entriesCount",
        )
    }

    /**
     * Compact `SYNC_SUMMARY` diagnostic line emitted to `AppLogger` after parsing `sync_map.json`.
     */
    fun formatSyncDiagnosticSummary(syncMap: AudiobookSyncMap, ebookSentences: Int = 0): String {
        val first = syncMap.entries.firstOrNull()
        val last = syncMap.entries.lastOrNull()
        val firstDesc = first?.let { "${it.id}(ch=${it.chapterIndex},s=${it.sentenceIndex},t=${it.startMs}ms)" } ?: "none"
        val lastDesc = last?.let { "${it.id}(ch=${it.chapterIndex},s=${it.sentenceIndex},t=${it.endMs}ms)" } ?: "none"
        return "SYNC_SUMMARY mode=${syncMap.mode} isTranscriptOnly=${syncMap.isEffectivelyTranscriptOnly} " +
            "entries=${syncMap.entries.size} ebookSentences=$ebookSentences " +
            "firstEntry=$firstDesc lastEntry=$lastDesc firstMatchedAudioMs=${syncMap.firstMatchedAudioMs}"
    }

    /**
     * Filters noisy per-window CTC emission lines while keeping start/switch/fallback/done transitions.
     */
    fun shouldForwardColabStatusToLog(statusMsg: String): Boolean {
        val s = statusMsg.trim()
        if (s.isEmpty()) return false
        val lower = s.lowercase()
        if (lower.startsWith("ctc emissions ") && lower.contains(" window ")) return false
        return lower.contains("stage ") ||
            lower.contains("stage_a_anchor") ||
            lower.contains("no_strong_anchor") ||
            lower.contains("timestamp_bounds_violation") ||
            lower.contains("encode_start_ms") ||
            lower.contains("chunk_dur_ms") ||
            lower.contains("raw_anchor_audio_ms") ||
            lower.contains("anchor_ch") ||
            lower.contains("quick_sync_window") ||
            lower.contains("preflight") ||
            lower.contains("unavailable") ||
            lower.contains("fallback") ||
            lower.contains("switch") ||
            lower.contains("skip") ||
            lower.contains("anchor") ||
            lower.contains("detected language") ||
            lower.contains("ctc aligned chunk") ||
            lower.contains("sync complete") ||
            lower.contains("no ebook") ||
            lower.contains("scanned pdf") ||
            lower.contains("ctc_reason") ||
            lower.contains("error") ||
            lower.contains("fail")
    }

    fun shouldForwardWorkerLineToLog(line: String): Boolean {
        val s = line.trim()
        return s.startsWith("@@SUBCOLAB_CTC_STATUS@@") ||
            s.startsWith("@@SUBCOLAB_MMS_FA_FALLBACK@@") ||
            s.startsWith("@@SUBCOLAB_SYNC_SUMMARY@@") ||
            s.startsWith("CTC_REASON=") ||
            s.contains("STAGE_A_ANCHOR") ||
            s.contains("NO_STRONG_ANCHOR") ||
            s.contains("TIMESTAMP_BOUNDS_VIOLATION") ||
            (s.startsWith("[mem]") && (
                s.contains("before_model_load") ||
                    s.contains("after_model_load") ||
                    s.contains("preflight")
                ))
    }

    /**
     * Checks that every aligned entry lies inside `[chunkStartMs, chunkStartMs + chunkDurationMs + toleranceMs]`
     * and returns clamped entries plus the number of violations caught.
     */
    data class TimestampBoundsCheckResult(
        val clampedEntries: List<SyncMapEntry>,
        val violationCount: Int,
        val maxEndMs: Long,
        val minStartMs: Long,
    )

    fun validateChunkTimestampBounds(
        entries: List<SyncMapEntry>,
        chunkStartMs: Long,
        chunkDurationMs: Long,
        toleranceMs: Long = 500L,
    ): TimestampBoundsCheckResult {
        if (entries.isEmpty()) {
            return TimestampBoundsCheckResult(
                clampedEntries = emptyList(),
                violationCount = 0,
                maxEndMs = 0L,
                minStartMs = 0L,
            )
        }
        val safeStart = chunkStartMs.coerceAtLeast(0L)
        val safeDur = chunkDurationMs.coerceAtLeast(0L)
        val hardEnd = safeStart + safeDur
        val allowedEnd = hardEnd + toleranceMs.coerceAtLeast(0L)
        var violations = 0
        var maxEnd = Long.MIN_VALUE
        var minStart = Long.MAX_VALUE
        val out = ArrayList<SyncMapEntry>(entries.size)
        for (entry in entries) {
            val origStart = entry.startMs
            val origEnd = entry.endMs
            if (origStart < minStart) minStart = origStart
            if (origEnd > maxEnd) maxEnd = origEnd
            val outOfBounds = origStart < safeStart ||
                origEnd < origStart ||
                (safeDur > 0L && (origStart > allowedEnd || origEnd > allowedEnd))
            if (outOfBounds) {
                violations++
                val clampedStart = if (safeDur > 0L) origStart.coerceIn(safeStart, hardEnd) else origStart.coerceAtLeast(safeStart)
                val clampedEnd = if (safeDur > 0L) origEnd.coerceIn(clampedStart, hardEnd) else origEnd.coerceAtLeast(clampedStart)
                out.add(entry.copy(startMs = clampedStart, endMs = clampedEnd))
            } else {
                out.add(entry)
            }
        }
        return TimestampBoundsCheckResult(
            clampedEntries = out,
            violationCount = violations,
            maxEndMs = maxEnd,
            minStartMs = minStart,
        )
    }

    /**
     * Classifies stream/pipe close errors thrown when `destroyForcibly()` terminates ffmpeg
     * during an active user cancellation so they are logged cleanly as cancelled instead of failed.
     */
    fun isExpectedCancellationError(t: Throwable, cancelRequested: Boolean): Boolean {
        if (t is kotlinx.coroutines.CancellationException) return true
        if (!cancelRequested) return false
        var cur: Throwable? = t
        var depth = 0
        while (cur != null && depth < 8) {
            if (cur is kotlinx.coroutines.CancellationException || cur is java.io.InterruptedIOException) {
                return true
            }
            val msg = cur.message?.lowercase().orEmpty()
            if (msg.contains("read interrupted") ||
                msg.contains("close() on another thread") ||
                msg.contains("stream closed") ||
                msg.contains("broken pipe")
            ) {
                return true
            }
            cur = cur.cause
            depth++
        }
        return false
    }

    const val UNSYNCED_LINE_TAP_MESSAGE =
        "Line not synced yet — run Full Sync or Re-anchor Here"

    /**
     * Quick Sync (15m) always starts from `0:00` (`encode_start_ms = 0L`) so Foreword / Preface /
     * Chapter 1 align cleanly from the start regardless of current playback position.
     */
    fun computeQuickSyncRangeFromStart(
        totalDurationMs: Long,
        windowMs: Long = QUICK_SYNC_WINDOW_MS,
    ): Pair<Long, Long> {
        val safeWindow = windowMs.coerceAtLeast(60_000L)
        val dur = if (totalDurationMs > 0L) min(totalDurationMs, safeWindow) else safeWindow
        return 0L to dur
    }

    /**
     * Flattens all chapters + inline headers into one continuous LazyColumn backing list with
     * O(1) lookup maps for `(chapterIndex, sentenceIndex) -> flatIndex` and chapter jumping.
     */
    fun flattenChaptersForContinuousReader(
        chapters: List<EbookChapterContent>,
        isTranscriptOnly: Boolean = false,
    ): FlattenedEbookDocument {
        if (chapters.isEmpty()) {
            return FlattenedEbookDocument(
                items = emptyList(),
                chapters = emptyList(),
                chapterHeaderFlatIndex = emptyMap(),
                sentenceFlatIndexByKey = emptyMap(),
                transcriptFlatIndexByEntry = emptyMap(),
                totalSentences = 0,
            )
        }
        val totalChapters = chapters.size
        val items = ArrayList<FlattenedReaderItem>(chapters.sumOf { it.sentences.size + 1 })
        val headers = ArrayList<FlattenedReaderItem.ChapterHeader>(totalChapters)
        val chapterHeaderFlatIndex = HashMap<Int, Int>(totalChapters * 2)
        val sentenceFlatIndexByKey = HashMap<Pair<Int, Int>, Int>()
        val transcriptFlatIndexByEntry = HashMap<Int, Int>()
        var transcriptIdx = 0
        var totalSentences = 0

        chapters.forEachIndexed { chOrder, ch ->
            val headerFlat = items.size
            val header = FlattenedReaderItem.ChapterHeader(
                flatIndex = headerFlat,
                chapterIndex = ch.index,
                displayNumber = chOrder + 1,
                totalChapters = totalChapters,
                title = ch.title.ifBlank { "Chapter ${chOrder + 1}" },
            )
            items.add(header)
            headers.add(header)
            chapterHeaderFlatIndex.putIfAbsent(ch.index, headerFlat)

            ch.sentences.forEach { sentence ->
                val rowFlat = items.size
                val tIdx = if (isTranscriptOnly) transcriptIdx++ else null
                items.add(
                    FlattenedReaderItem.SentenceRow(
                        flatIndex = rowFlat,
                        chapterIndex = sentence.chapterIndex,
                        sentenceIndex = sentence.sentenceIndex,
                        text = sentence.text,
                        isHeading = sentence.isHeading,
                        transcriptEntryIndex = tIdx,
                    ),
                )
                sentenceFlatIndexByKey.putIfAbsent(sentence.chapterIndex to sentence.sentenceIndex, rowFlat)
                if (tIdx != null) {
                    transcriptFlatIndexByEntry[tIdx] = rowFlat
                }
                totalSentences++
            }
        }

        return FlattenedEbookDocument(
            items = items,
            chapters = headers,
            chapterHeaderFlatIndex = chapterHeaderFlatIndex,
            sentenceFlatIndexByKey = sentenceFlatIndexByKey,
            transcriptFlatIndexByEntry = transcriptFlatIndexByEntry,
            totalSentences = totalSentences,
        )
    }

    /**
     * O(1) lookup from the active sync entry to its exact flat LazyColumn row index.
     */
    fun resolveFlattenedItemIndex(
        doc: FlattenedEbookDocument,
        activeEntry: SyncMapEntry?,
        activeEntryIndex: Int? = null,
        isTranscriptOnly: Boolean = false,
    ): Int? {
        if (activeEntry == null || doc.items.isEmpty()) return null
        if (isTranscriptOnly) {
            if (activeEntryIndex != null) {
                doc.transcriptFlatIndexByEntry[activeEntryIndex]?.let { return it }
            }
            doc.transcriptFlatIndexByEntry[activeEntry.sentenceIndex]?.let { return it }
        }
        return doc.sentenceFlatIndexByKey[activeEntry.chapterIndex to activeEntry.sentenceIndex]
            ?: doc.chapterHeaderFlatIndex[activeEntry.chapterIndex]
    }

    /**
     * Returns the chapter header corresponding to `firstVisibleFlatIndex` via binary search over headers.
     */
    fun resolveCurrentChapterHeader(
        doc: FlattenedEbookDocument,
        firstVisibleFlatIndex: Int,
    ): FlattenedReaderItem.ChapterHeader? {
        val headers = doc.chapters
        if (headers.isEmpty()) return null
        var low = 0
        var high = headers.lastIndex
        var best = 0
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (headers[mid].flatIndex <= firstVisibleFlatIndex) {
                best = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return headers[best]
    }

    /**
     * Returns a user-facing toast message when the current playhead is outside the synced range,
     * or `null` when inside range (or when no entries exist).
     */
    fun outOfRangeLiveMessage(
        syncMap: AudiobookSyncMap?,
        currentPosMs: Long,
        syncOffsetMs: Long = 0L,
    ): String? {
        val entries = syncMap?.entries
        if (entries.isNullOrEmpty()) return null
        val minStartMs = entries.first().startMs.coerceAtLeast(0L)
        val maxEndMs = max(entries.last().endMs, syncMap.lastMatchedAudioMs).coerceAtLeast(minStartMs)
        val adjustedMs = (currentPosMs + syncOffsetMs).coerceAtLeast(0L)
        if (adjustedMs < minStartMs || adjustedMs > maxEndMs + 1_500L) {
            val posStr = formatTimestampCompact(currentPosMs)
            val startStr = formatTimestampCompact(minStartMs)
            val endStr = formatTimestampCompact(maxEndMs)
            return "Current position ($posStr) is outside synced range ($startStr–$endStr)"
        }
        return null
    }

    private val FRONT_MATTER_CHAPTER_REGEX = Regex(
        """\b(title\s*page|titlepage|half[- ]?title|cover|copyright|contents|toc|dedication|epigraph|front[- ]?matter|also\s+by|about\s+the\s+author|praise)\b""",
        RegexOption.IGNORE_CASE,
    )

    fun isFrontMatterChapter(chapterTitle: String?, chapterHref: String?): Boolean {
        val cleanTitle = chapterTitle?.trim().orEmpty()
        val cleanHref = chapterHref?.substringAfterLast('/')?.substringBeforeLast('.')?.trim().orEmpty()
        if (cleanTitle.equals("title", ignoreCase = true) || cleanHref.equals("title", ignoreCase = true)) {
            return true
        }
        val normalizedHref = cleanHref.replace('_', ' ').replace('-', ' ')
        return FRONT_MATTER_CHAPTER_REGEX.containsMatchIn(cleanTitle) ||
            FRONT_MATTER_CHAPTER_REGEX.containsMatchIn(normalizedHref)
    }

    const val MIN_READER_FONT_SIZE_SP = 14
    const val MAX_READER_FONT_SIZE_SP = 28
}

/**
 * Pure JVM helper for deciding whether a Podcast episode card should display the `VIDEO` badge.
 * Never trusts an `.mp4` container extension blindly when metadata indicates audio-only!
 */
object PodcastVideoBadgeHelper {
    private val AUDIO_ONLY_EXTENSIONS = setOf("mp3", "m4a", "m4b", "opus", "ogg", "flac", "wav", "aac", "wma")

    fun isActualVideoTrack(
        hasVideoTrack: Boolean?,
        isVideoFlag: Boolean,
        videoResolution: Int = 0,
        mimeType: String? = null,
        ext: String? = null,
    ): Boolean {
        if (hasVideoTrack != null) return hasVideoTrack
        if (videoResolution > 0) return true
        val mime = mimeType?.trim()?.lowercase().orEmpty()
        if (mime.startsWith("audio/")) return false
        if (mime.startsWith("video/")) return true
        val normalizedExt = ext?.trim()?.lowercase()?.removePrefix(".").orEmpty()
        if (normalizedExt in AUDIO_ONLY_EXTENSIONS) return false
        return isVideoFlag
    }
}
