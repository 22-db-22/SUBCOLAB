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
    SYNCED_TEXT("Synced Text"),
}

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
    val firstMatchedAudioMs: Long = 0L,
    val lastMatchedAudioMs: Long = 0L,
    val firstMatchedRef: String? = null,
    val scannedPdfFallback: Boolean = false,
    val notice: String? = null,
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
    }
}

@Serializable
data class AudiobookSyncJobState(
    val activeBookId: String? = null,
    val isRunning: Boolean = false,
    val isCancelled: Boolean = false,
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

    fun syncMapFileNameForBook(bookId: String): String {
        val safe = bookId.replace(Regex("""[^a-zA-Z0-9._-]"""), "_").take(80).ifBlank { "book" }
        return "${safe}_sync_map.json"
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
        val kindTag = if (syncMap.isEffectivelyTranscriptOnly) " • Synced Text" else ""
        return "Sync Info: $modeName$kindTag • $count entries • ${matchedPct}% • starts $firstTs"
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
            lower.contains("error") ||
            lower.contains("fail")
    }

    fun shouldForwardWorkerLineToLog(line: String): Boolean {
        val s = line.trim()
        return s.startsWith("@@SUBCOLAB_MMS_FA_FALLBACK@@") ||
            s.startsWith("@@SUBCOLAB_SYNC_SUMMARY@@") ||
            (s.startsWith("[mem]") && (
                s.contains("before_model_load") ||
                    s.contains("after_model_load") ||
                    s.contains("preflight")
                ))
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
