package com.subcolab.android.media

import android.content.Context
import com.subcolab.android.data.AppPrivateStateStore
import com.subcolab.android.gemini.GeminiClient
import com.subcolab.android.model.AudioQualityPreference
import com.subcolab.android.model.SubtitleQualityMode
import com.subcolab.android.util.AppLogger
import com.subcolab.android.util.MediaDateFormatter
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.random.Random

@Serializable
enum class BatchOutputMode(val label: String) {
    AUTO("Auto"),
    AUDIO("Audio"),
    VIDEO("Video"),
}

@Serializable
enum class BatchWorkflowMode(val label: String) {
    AUTO("Auto"),
    PREVIEW_FIRST("Preview First"),
}

@Serializable
enum class BatchSourceHint(val code: String, val label: String) {
    YT("yt", "YouTube"),
    YTM("ytm", "YT Music"),
    SC("sc", "SoundCloud"),
    POD("pod", "Podcast"),
    ANY("any", "Any");

    companion object {
        fun fromCode(raw: String?): BatchSourceHint {
            return when (raw?.trim()?.lowercase(Locale.US)) {
                "yt", "youtube" -> YT
                "ytm", "youtube_music", "youtubemusic" -> YTM
                "sc", "soundcloud" -> SC
                "pod", "podcast", "itunes" -> POD
                else -> ANY
            }
        }
    }
}

@Serializable
enum class BatchListItemStatus {
    PENDING,
    SEARCHING,
    READY,
    DOWNLOADING,
    DOWNLOADED,
    NEEDS_REVIEW,
    DUPLICATE_SKIPPED,
    SKIPPED,
    FAILED,
}

@Serializable
data class BatchSearchCandidate(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val uploader: String = "",
    val url: String,
    val durationSec: Int = 0,
    val uploadDate: String? = null,
    val source: String = "YouTube",
    val score: Int = 0,
    val isDirectMediaUrl: Boolean = false,
    val hasVideoStream: Boolean? = null,
)

@Serializable
data class BatchListItem(
    val id: String = UUID.randomUUID().toString(),
    val number: Int,
    val rawLine: String,
    val title: String,
    val query: String,
    val sourceHint: BatchSourceHint = BatchSourceHint.ANY,
    val selected: Boolean = true,
    val status: BatchListItemStatus = BatchListItemStatus.PENDING,
    val candidates: List<BatchSearchCandidate> = emptyList(),
    val chosenCandidate: BatchSearchCandidate? = null,
    val savedPath: String? = null,
    val failureReason: String? = null,
    val forceRedownload: Boolean = false,
    val needsGeminiRefine: Boolean = false,
    val resolvedOutputMode: BatchOutputMode? = null,
    val usedAudioFallback: Boolean = false,
    val isDirectUrl: Boolean = false,
    val directUrl: String? = null,
    val canonicalUrlKey: String? = null,
    val durationSec: Int = 0,
    val uploadDate: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val duplicateWarning: String? = null,
)

@Serializable
data class PersistedBatchListJob(
    val jobId: String = UUID.randomUUID().toString(),
    val outputMode: BatchOutputMode = BatchOutputMode.AUTO,
    val workflowMode: BatchWorkflowMode = BatchWorkflowMode.AUTO,
    val audioQuality: AudioQualityPreference = AudioQualityPreference.BEST_OPUS,
    val videoMaxHeight: Int = 720,
    val items: List<BatchListItem> = emptyList(),
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis(),
)

data class BatchResolutionResult(
    val candidates: List<BatchSearchCandidate>,
    val resolvedMode: BatchOutputMode,
    val usedAudioFallback: Boolean = false,
    val probedTitle: String? = null,
    val probedDurationSec: Int = 0,
    val probedUploadDate: String? = null,
    val failureReason: String? = null,
)

data class GeminiParsedBatchItem(
    val n: Int,
    val t: String,
    val q: String,
    val h: BatchSourceHint,
)

data class BatchOfflineParseResult(
    val items: List<BatchListItem>,
    val ambiguousIndices: List<Int>,
)

/**
 * Token-efficient batch list parser, free multi-source search waterfall, safety scorer,
 * duplicate detector, persisted queue store, and `.txt` summary report builder.
 */
object BatchListEngine {

    private const val TAG = "BatchListEngine"
    private const val PERSIST_FILE_NAME = "batch_list_job.json"
    const val HIGH_CONFIDENCE_SCORE = 68
    const val MIN_CANDIDATE_SCORE = 32
    const val TRAILER_MAX_DURATION_SEC = 30

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS)
        .build()

    // ---- Regexes (0-token offline preprocessing) ----
    private val SEARCH_REDIRECT_URL_REGEX = Regex(
        """https?://(?:www\.)?(?:google\.[a-z.]+/(?:search|url)|g\.co/kgs|bing\.com/search|duckduckgo\.com/\?q|search\.yahoo\.com|yahoo\.com/search)[^\s)\]}>"']*""",
        RegexOption.IGNORE_CASE,
    )
    private val ANY_URL_REGEX = Regex("""https?://[^\s<>]+""", RegexOption.IGNORE_CASE)
    private val YT_ID_REGEX = Regex(
        """(?:youtu\.be/|youtube\.com/(?:watch\?(?:[^#\s]*&)?v=|shorts/|live/|embed/)|music\.youtube\.com/watch\?(?:[^#\s]*&)?v=)([A-Za-z0-9_-]{11})""",
        RegexOption.IGNORE_CASE,
    )
    private val NUMBERED_PREFIX_REGEX = Regex("""^\s*(?:\[?\d{1,3}\]?[.):\-])\s+""")
    private val BULLET_PREFIX_REGEX = Regex("""^\s*[-*•]+\s+""")
    private val SEARCH_DIRECTIVE_REGEX = Regex("""\bSearch\s*:\s*([^|{}\n]+)""", RegexOption.IGNORE_CASE)
    private val PAREN_HINT_REGEX = Regex(
        """\((?:watch|listen|available|stream|via|on|from)?\s*(?:on\s+)?(youtube\s*music|yt\s*music|youtube|soundcloud|spotify|prime\s*video|apple\s*podcasts?|netflix|podcast|audible)[^)]*\)""",
        RegexOption.IGNORE_CASE,
    )
    private val DIRECT_AUDIO_EXT_REGEX = Regex("""\.(?:mp3|opus|m4a|wav|ogg|flac|aac)(?:$|[?#])""", RegexOption.IGNORE_CASE)
    private val STRONG_AUDIO_HOST_REGEX = Regex(
        """(?:music\.youtube\.com|soundcloud\.com|podcasts\.apple\.com|itunes\.apple\.com|anchor\.fm|buzzsprout\.com|libsyn\.com|megaphone\.fm|simplecast\.com|podbean\.com)""",
        RegexOption.IGNORE_CASE,
    )
    private val STRONG_AUDIO_TEXT_REGEX = Regex(
        """(?:\blisten\s+on\b|\bpodcast\b|\bmp3\b|\baudio\s+only\b|\brss\b|\byt\s*music\b|\bsoundcloud\b)""",
        RegexOption.IGNORE_CASE,
    )
    private val STOP_WORDS = setOf(
        "the", "and", "for", "with", "from", "that", "this", "your", "about", "into",
        "watch", "listen", "official", "full", "episode", "talk", "video", "audio",
        "search", "youtube", "music", "podcast", "on", "in", "of", "to", "a", "an", "by", "at",
    )
    private val TRAILER_EXPLICIT_WORDS = setOf("trailer", "teaser", "clip", "short", "preview", "intro", "snippet")
    private val REJECT_NOISE_WORDS = setOf("karaoke", "instrumental", "10 hours", "1 hour loop", "nightcore", "reaction")

    // ---- Pure Offline Preprocessing, URL Helpers & Auto-Mode Classification ----

    fun trimUrlTrailingPunctuation(rawUrl: String): String {
        var s = rawUrl.trim()
        while (s.isNotEmpty() && s.last() in charArrayOf(')', ',', '.', '>', ']', ';', ':', '"', '\'')) {
            s = s.dropLast(1)
        }
        return s
    }

    fun isJunkSearchOrRedirectUrl(url: String): Boolean {
        val clean = trimUrlTrailingPunctuation(url)
        val lower = clean.lowercase(Locale.US)
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return true
        return SEARCH_REDIRECT_URL_REGEX.matches(clean) ||
            lower.contains("google.com/search") ||
            lower.contains("google.com/url?") ||
            lower.contains("/kgs/") ||
            lower.contains("kgmid=") ||
            lower.contains("bing.com/search") ||
            lower.contains("duckduckgo.com/?q=") ||
            lower.contains("search.yahoo.com") ||
            lower.contains("yahoo.com/search")
    }

    fun isLikelyDirectMediaUrl(url: String): Boolean {
        val clean = trimUrlTrailingPunctuation(url)
        if (clean.length < 10) return false
        if (isJunkSearchOrRedirectUrl(clean)) return false
        if (isRejectedPlaylistOrChannel(clean)) return false
        val lower = clean.lowercase(Locale.US)
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false
        val hostPart = lower.substringAfter("://").substringBefore('/')
        return hostPart.contains('.') && !hostPart.contains(' ')
    }

    fun canonicalMediaUrlKey(url: String): String {
        val rawClean = trimUrlTrailingPunctuation(url)
        val clean = com.subcolab.android.util.UrlUnwrapper.normalizeShareWrapperUrl(rawClean) ?: rawClean
        YT_ID_REGEX.find(clean)?.groupValues?.getOrNull(1)?.let { ytId ->
            return "yt:$ytId"
        }
        val noScheme = clean
            .substringAfter("://", clean)
            .removePrefix("www.")
            .removePrefix("m.")
        val base = noScheme.substringBefore('#')
        val path = base.substringBefore('?').trimEnd('/').lowercase(Locale.US)
        val queryStr = base.substringAfter('?', "")
        if (queryStr.isBlank()) return path
        val keepParams = queryStr.split('&')
            .mapNotNull { kv ->
                val key = kv.substringBefore('=').lowercase(Locale.US)
                if (key.isBlank() ||
                    key == "si" || key == "pp" || key == "feature" ||
                    key == "fbclid" || key == "gclid" ||
                    key == "list" || key == "index" || key == "start_radio" ||
                    key.startsWith("utm_")
                ) null else kv
            }
            .sorted()
        return if (keepParams.isEmpty()) path else "$path?${keepParams.joinToString("&")}"
    }

    fun isDirectAudioExtensionUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        return DIRECT_AUDIO_EXT_REGEX.containsMatchIn(url.trim())
    }

    fun inferSourceHintFromUrl(url: String): BatchSourceHint {
        val lower = url.lowercase(Locale.US)
        return when {
            lower.contains("music.youtube.com") -> BatchSourceHint.YTM
            lower.contains("youtu.be/") || lower.contains("youtube.com/") -> BatchSourceHint.YT
            lower.contains("soundcloud.com/") -> BatchSourceHint.SC
            STRONG_AUDIO_HOST_REGEX.containsMatchIn(lower) || isDirectAudioExtensionUrl(lower) -> BatchSourceHint.POD
            else -> BatchSourceHint.ANY
        }
    }

    fun classifyAutoOutputMode(
        url: String?,
        rawLine: String,
        sourceHint: BatchSourceHint = BatchSourceHint.ANY,
    ): BatchOutputMode {
        val u = url?.trim().orEmpty()
        if (u.isNotEmpty()) {
            if (isDirectAudioExtensionUrl(u) || STRONG_AUDIO_HOST_REGEX.containsMatchIn(u)) {
                return BatchOutputMode.AUDIO
            }
            val uLower = u.lowercase(Locale.US)
            if (uLower.contains("youtube.com/watch") ||
                uLower.contains("youtu.be/") ||
                uLower.contains("vimeo.com") ||
                uLower.contains("bilibili.com")
            ) {
                if (STRONG_AUDIO_TEXT_REGEX.containsMatchIn(rawLine) &&
                    !rawLine.contains("watch on", ignoreCase = true)
                ) {
                    return BatchOutputMode.AUDIO
                }
                return BatchOutputMode.VIDEO
            }
        }
        if (sourceHint == BatchSourceHint.YTM ||
            sourceHint == BatchSourceHint.SC ||
            sourceHint == BatchSourceHint.POD
        ) {
            return BatchOutputMode.AUDIO
        }
        if (STRONG_AUDIO_TEXT_REGEX.containsMatchIn(rawLine) &&
            !rawLine.contains("watch on", ignoreCase = true)
        ) {
            return BatchOutputMode.AUDIO
        }
        // Ambiguous or video-hinted items try Video first (and auto-fallback to Audio if no video stream exists)
        return BatchOutputMode.VIDEO
    }

    fun shouldFallbackVideoToAudio(
        attemptedMode: BatchOutputMode,
        hasVideoStream: Boolean?,
        failureReason: String? = null,
    ): Boolean {
        if (attemptedMode != BatchOutputMode.VIDEO) return false
        if (hasVideoStream == false) return true
        val lower = failureReason?.lowercase(Locale.US).orEmpty()
        return lower.contains("no video stream") ||
            lower.contains("audio-only") ||
            lower.contains("audio only") ||
            lower.contains("no valid video") ||
            lower.contains("no matching video") ||
            lower.contains("requested format is not available")
    }

    fun formatOutputBadgeLabel(
        resolvedMode: BatchOutputMode?,
        usedAudioFallback: Boolean,
    ): String {
        if (usedAudioFallback) return "AUDIO (fallback)"
        return when (resolvedMode) {
            BatchOutputMode.VIDEO -> "VIDEO"
            BatchOutputMode.AUDIO -> "AUDIO"
            else -> ""
        }
    }

    private fun fallbackTitleForDirectUrl(url: String): String {
        val clean = trimUrlTrailingPunctuation(url)
        val noScheme = clean.substringAfter("://", clean).removePrefix("www.")
        val lastSegment = noScheme.substringBefore('?').substringBefore('#').trimEnd('/').substringAfterLast('/')
        return if (lastSegment.length in 3..64 && !lastSegment.equals("watch", ignoreCase = true)) {
            val host = noScheme.substringBefore('/').substringBefore('.')
            "${host.replaceFirstChar { it.uppercase(Locale.US) }} • $lastSegment"
        } else {
            YT_ID_REGEX.find(clean)?.groupValues?.getOrNull(1)?.let { "YouTube • $it" }
                ?: noScheme.take(64)
        }
    }

    fun stripJunkAndBraces(raw: String): String {
        return raw
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .replace(SEARCH_REDIRECT_URL_REGEX, " ")
            .replace("{", " ")
            .replace("}", " ")
            .replace(Regex("[\\t ]+"), " ")
            .trim()
    }

    fun extractSourceHint(line: String): Pair<String, BatchSourceHint> {
        var cleaned = line
        var hint = BatchSourceHint.ANY
        PAREN_HINT_REGEX.findAll(line).forEach { m ->
            val raw = m.groupValues[1].lowercase(Locale.US)
            if (hint == BatchSourceHint.ANY) {
                hint = when {
                    raw.contains("youtube music") || raw.contains("yt music") -> BatchSourceHint.YTM
                    raw.contains("youtube") -> BatchSourceHint.YT
                    raw.contains("soundcloud") -> BatchSourceHint.SC
                    raw.contains("podcast") -> BatchSourceHint.POD
                    else -> BatchSourceHint.ANY
                }
            }
            cleaned = cleaned.replace(m.value, " ")
        }
        return cleaned.replace(Regex("\\s+"), " ").trim() to hint
    }

    /**
     * RFC-4180 compliant CSV tokenizer supporting:
     * - Quoted fields containing commas (e.g. `"Tammi Terrell, Marvin Gaye"`)
     * - Escaped double quotes inside quoted fields (`""Blackmail""`)
     * - UTF-8 Unicode text & CRLF/LF newlines inside quoted fields
     */
    fun parseCsvRows(rawText: String): List<List<String>> {
        val text = rawText
            .removePrefix("\uFEFF")
            .replace("\r\n", "\n")
            .replace('\r', '\n')
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            when {
                inQuotes -> {
                    if (ch == '"') {
                        if (i + 1 < text.length && text[i + 1] == '"') {
                            field.append('"')
                            i++
                        } else {
                            inQuotes = false
                        }
                    } else {
                        field.append(ch)
                    }
                }
                ch == '"' -> {
                    inQuotes = true
                }
                ch == ',' -> {
                    row.add(field.toString().trim())
                    field.setLength(0)
                }
                ch == '\n' -> {
                    row.add(field.toString().trim())
                    field.setLength(0)
                    if (row.any { it.isNotEmpty() }) {
                        rows.add(row)
                    }
                    row = ArrayList()
                }
                else -> {
                    field.append(ch)
                }
            }
            i++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) {
            row.add(field.toString().trim())
            if (row.any { it.isNotEmpty() }) {
                rows.add(row)
            }
        }
        return rows
    }

    fun isCsvInput(rawText: String): Boolean {
        val firstNonBlank = rawText
            .removePrefix("\uFEFF")
            .lineSequence()
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() }
            ?: return false
        if (!firstNonBlank.contains(',')) return false
        val headerCols = parseCsvRows(firstNonBlank).firstOrNull()
            ?.map { it.trim().lowercase(Locale.US) }
            ?: return false
        val known = setOf("title", "artist", "album", "duration", "url", "link", "track", "name")
        val matches = headerCols.count { it in known }
        return headerCols.size >= 2 && matches >= 2 && ("title" in headerCols || "track" in headerCols || "name" in headerCols)
    }

    fun parseDurationToSeconds(raw: String?): Int {
        val clean = raw?.trim().orEmpty()
        if (clean.isEmpty()) return 0
        if (clean.contains(':')) {
            val parts = clean.split(':').mapNotNull { it.trim().toIntOrNull() }
            return when (parts.size) {
                2 -> (parts[0] * 60 + parts[1]).coerceAtLeast(0)
                3 -> (parts[0] * 3600 + parts[1] * 60 + parts[2]).coerceAtLeast(0)
                else -> 0
            }
        }
        return clean.toDoubleOrNull()?.toInt()?.coerceAtLeast(0) ?: 0
    }

    private fun normalizePossibleShareUrl(rawUrl: String): String {
        val trimmed = trimUrlTrailingPunctuation(rawUrl)
        return com.subcolab.android.util.UrlUnwrapper.normalizeShareWrapperUrl(trimmed) ?: trimmed
    }

    private fun normalizeTitleArtistKey(title: String, artist: String?): String? {
        val normTitle = title.lowercase(Locale.US).replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
        val normArtist = artist.orEmpty().lowercase(Locale.US).replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
        if (normTitle.length < 2) return null
        return if (normArtist.isNotEmpty()) "$normTitle|$normArtist" else null
    }

    private fun parseCsvItems(rawText: String): BatchOfflineParseResult {
        val rows = parseCsvRows(rawText)
        if (rows.size < 2) return BatchOfflineParseResult(emptyList(), emptyList())

        val header = rows.first().map { it.trim().lowercase(Locale.US) }
        fun colIdx(vararg names: String): Int = header.indexOfFirst { h -> names.any { h == it } }
        val titleIdx = colIdx("title", "track", "name")
        val artistIdx = colIdx("artist", "artists", "creator", "uploader", "channel")
        val albumIdx = colIdx("album")
        val durationIdx = colIdx("duration", "length")
        val urlIdx = colIdx("url", "link", "href")

        val items = ArrayList<BatchListItem>(rows.size - 1)
        val seenCanonicalUrls = HashSet<String>()
        val firstSeenTitleArtist = HashMap<String, String>()
        var seq = 1

        for (r in rows.drop(1)) {
            fun cell(idx: Int): String = if (idx in r.indices) r[idx].trim() else ""
            val rawTitle = cell(titleIdx)
            val rawArtist = cell(artistIdx).takeIf { it.isNotBlank() }
            val rawAlbum = cell(albumIdx).takeIf { it.isNotBlank() }
            val durationSec = parseDurationToSeconds(cell(durationIdx))
            val rawUrl = cell(urlIdx)
            val normalizedUrl = rawUrl.takeIf { it.isNotBlank() }?.let { normalizePossibleShareUrl(it) }
            val validDirectUrl = normalizedUrl?.takeIf { isLikelyDirectMediaUrl(it) }

            if (rawTitle.isBlank() && validDirectUrl == null) continue

            if (validDirectUrl != null) {
                val canonicalKey = canonicalMediaUrlKey(validDirectUrl)
                if (!seenCanonicalUrls.add(canonicalKey)) {
                    // Deduplicate identical canonical URLs preserving order
                    continue
                }
                val displayTitle = when {
                    rawTitle.isNotBlank() && rawArtist != null -> "$rawTitle - $rawArtist"
                    rawTitle.isNotBlank() -> rawTitle
                    else -> fallbackTitleForDirectUrl(validDirectUrl)
                }.take(140)
                val taKey = normalizeTitleArtistKey(rawTitle, rawArtist)
                var dupWarn: String? = null
                if (taKey != null) {
                    val prevCanonical = firstSeenTitleArtist[taKey]
                    if (prevCanonical != null && prevCanonical != canonicalKey) {
                        dupWarn = "Possible duplicate track (different ID)"
                    } else if (prevCanonical == null) {
                        firstSeenTitleArtist[taKey] = canonicalKey
                    }
                }
                val hint = inferSourceHintFromUrl(validDirectUrl)
                items.add(
                    BatchListItem(
                        number = seq,
                        rawLine = r.joinToString(" | ").take(260),
                        title = displayTitle,
                        query = validDirectUrl,
                        sourceHint = hint,
                        status = BatchListItemStatus.PENDING,
                        needsGeminiRefine = false,
                        isDirectUrl = true,
                        directUrl = validDirectUrl,
                        canonicalUrlKey = canonicalKey,
                        durationSec = durationSec,
                        artist = rawArtist,
                        album = rawAlbum,
                        duplicateWarning = dupWarn,
                    ),
                )
                seq++
            } else {
                // URL blank/missing -> fall back cleanly to searching "$title $artist"
                val searchQuery = listOfNotNull(
                    rawTitle.takeIf { it.isNotBlank() },
                    rawArtist,
                ).joinToString(" ").trim()
                if (searchQuery.length < 2) continue
                val displayTitle = when {
                    rawTitle.isNotBlank() && rawArtist != null -> "$rawTitle - $rawArtist"
                    else -> rawTitle.ifBlank { searchQuery }
                }.take(140)
                val taKey = normalizeTitleArtistKey(rawTitle, rawArtist)
                val dupWarn = if (taKey != null && firstSeenTitleArtist.containsKey(taKey)) {
                    "Possible duplicate track"
                } else {
                    if (taKey != null) firstSeenTitleArtist[taKey] = "search:$taKey"
                    null
                }
                items.add(
                    BatchListItem(
                        number = seq,
                        rawLine = r.joinToString(" | ").take(260),
                        title = displayTitle,
                        query = searchQuery.take(140),
                        sourceHint = BatchSourceHint.YTM,
                        status = BatchListItemStatus.PENDING,
                        needsGeminiRefine = false,
                        durationSec = durationSec,
                        artist = rawArtist,
                        album = rawAlbum,
                        duplicateWarning = dupWarn,
                    ),
                )
                seq++
            }
        }
        return BatchOfflineParseResult(items = items, ambiguousIndices = emptyList())
    }

    fun parseLinesOffline(rawText: String): BatchOfflineParseResult {
        val normalized = rawText
            .removePrefix("\uFEFF")
            .replace("\r\n", "\n")
            .replace('\r', '\n')
        if (normalized.isBlank()) return BatchOfflineParseResult(emptyList(), emptyList())

        if (isCsvInput(normalized)) {
            val csvResult = parseCsvItems(normalized)
            if (csvResult.items.isNotEmpty()) return csvResult
        }

        // Split multi-line entries gently: merge orphan "Search: ..." / "(Watch on ...)" lines with previous entry
        val mergedLines = ArrayList<String>()
        for (raw in normalized.lines()) {
            val cleaned = stripJunkAndBraces(raw)
            if (cleaned.isBlank()) continue
            val isOrphanSearch = cleaned.startsWith("Search:", ignoreCase = true) && mergedLines.isNotEmpty()
            val isOrphanHint = PAREN_HINT_REGEX.matches(cleaned) && mergedLines.isNotEmpty()
            if (isOrphanSearch || isOrphanHint) {
                mergedLines[mergedLines.lastIndex] = "${mergedLines.last()} | $cleaned"
            } else {
                mergedLines.add(cleaned)
            }
        }

        val items = ArrayList<BatchListItem>(mergedLines.size)
        val ambiguous = ArrayList<Int>()
        val seenCanonicalUrls = HashSet<String>()
        var seq = 1

        for (line in mergedLines) {
            // URL-first pass: detect direct media links after stripping trailing punctuation & junk search redirects
            val candidateUrls = ANY_URL_REGEX.findAll(line)
                .map { trimUrlTrailingPunctuation(it.value) }
                .filter { !isJunkSearchOrRedirectUrl(it) }
                .toList()

            val directMediaUrl = candidateUrls.firstOrNull { isLikelyDirectMediaUrl(normalizePossibleShareUrl(it)) }
                ?.let { normalizePossibleShareUrl(it) }
            if (directMediaUrl != null) {
                val canonicalKey = canonicalMediaUrlKey(directMediaUrl)
                if (!seenCanonicalUrls.add(canonicalKey)) {
                    // Duplicate URL (e.g. youtu.be/<id> vs youtube.com/watch?v=<id>) — skip preserving order
                    continue
                }
                val textWithoutUrls = line.replace(ANY_URL_REGEX, " ")
                val (withoutHint, parsedHint) = extractSourceHint(textWithoutUrls)
                val cleanLabel = withoutHint
                    .replace(NUMBERED_PREFIX_REGEX, "")
                    .replace(BULLET_PREFIX_REGEX, "")
                    .replace(Regex("""\s*\|\s*"""), " ")
                    .replace(Regex("""[""“”()\[\]<>]+"""), " ")
                    .replace(Regex("\\s+"), " ")
                    .trim(' ', '-', '–', '—', ':', ',', ';', '|')
                val title = cleanLabel.takeIf { it.length >= 2 }?.take(120)
                    ?: fallbackTitleForDirectUrl(directMediaUrl)
                val hint = if (parsedHint != BatchSourceHint.ANY) parsedHint else inferSourceHintFromUrl(directMediaUrl)
                items.add(
                    BatchListItem(
                        number = seq,
                        rawLine = line.take(260),
                        title = title,
                        query = directMediaUrl,
                        sourceHint = hint,
                        status = BatchListItemStatus.PENDING,
                        needsGeminiRefine = false,
                        isDirectUrl = true,
                        directUrl = directMediaUrl,
                        canonicalUrlKey = canonicalKey,
                    ),
                )
                seq++
                continue
            }

            // Text / Search entry path (strip any leftover non-media URLs)
            val withoutUrls = line.replace(ANY_URL_REGEX, " ").replace(Regex("\\s+"), " ").trim()
            if (withoutUrls.length < 3) continue
            val (withoutHint, hint) = extractSourceHint(withoutUrls)
            val searchMatch = SEARCH_DIRECTIVE_REGEX.find(withoutHint)
            val explicitQuery = searchMatch?.groupValues?.getOrNull(1)?.trim()
                ?.trimEnd('.', ',', ';', '-', '–')
                ?.takeIf { it.length >= 2 }

            var body = if (searchMatch != null) {
                withoutHint.replace(searchMatch.value, " ")
            } else {
                withoutHint
            }
            body = body
                .replace(NUMBERED_PREFIX_REGEX, "")
                .replace(BULLET_PREFIX_REGEX, "")
                .replace(Regex("""\s*\|\s*"""), " ")
                .replace(Regex("""[""“”]+"""), "")
                .replace(Regex("\\s+"), " ")
                .trim(' ', '-', '–', '—', ':', ',', ';', '|')

            val title = body.take(120).trim()
            val query = (explicitQuery ?: title)
                .replace(Regex("\\s+"), " ")
                .trim()

            if (query.length < 2) continue

            val wordCount = title.split(Regex("\\s+")).count { it.isNotBlank() }
            val isMessy = explicitQuery == null && (
                wordCount > 14 ||
                    (title.contains(" and ", ignoreCase = true) && title.contains(",") && wordCount > 10) ||
                    title.isBlank()
                )

            val item = BatchListItem(
                number = seq,
                rawLine = line.take(260),
                title = title.ifBlank { query },
                query = query.take(140),
                sourceHint = hint,
                status = BatchListItemStatus.PENDING,
                needsGeminiRefine = isMessy,
            )
            if (isMessy) {
                ambiguous.add(items.size)
            }
            items.add(item)
            seq++
        }

        return BatchOfflineParseResult(items = items, ambiguousIndices = ambiguous)
    }

    /**
     * Strips URLs/filler and packs ONLY items needing AI cleanup into ONE single batched prompt.
     */
    fun buildBatchedGeminiPrompt(ambiguousEntries: List<Pair<Int, String>>): String {
        val compactLines = ambiguousEntries.joinToString("\n") { (num, raw) ->
            val stripped = stripJunkAndBraces(raw)
                .replace(ANY_URL_REGEX, "")
                .replace(Regex("\\s+"), " ")
                .trim()
                .take(160)
            "$num. $stripped"
        }
        return """
            Clean these media list entries into concise search queries.
            Ignore filler prose, website names, or redirect text.
            Return ONLY a JSON array:
            [{"n":1,"t":"short clean title","q":"best search query","h":"yt|ytm|sc|pod|any"}]
            Entries:
            $compactLines
        """.trimIndent()
    }

    fun parseBatchedGeminiResponse(rawText: String): List<GeminiParsedBatchItem> {
        val cleaned = GeminiClient.stripJsonFence(rawText).trim()
        if (cleaned.isBlank()) return emptyList()
        return runCatching {
            val arr = if (cleaned.startsWith("[")) {
                json.parseToJsonElement(cleaned).jsonArray
            } else {
                val obj = json.parseToJsonElement(cleaned).jsonObject
                obj["items"]?.jsonArray ?: obj.values.firstOrNull { it is JsonArray }?.jsonArray ?: return emptyList()
            }
            arr.mapNotNull { el ->
                val obj = el.jsonObject
                val n = obj["n"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
                val t = obj["t"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val q = obj["q"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val h = BatchSourceHint.fromCode(obj["h"]?.jsonPrimitive?.contentOrNull)
                if (q.isBlank() && t.isBlank()) return@mapNotNull null
                GeminiParsedBatchItem(n = n, t = t.ifBlank { q }, q = q.ifBlank { t }, h = h)
            }
        }.getOrDefault(emptyList())
    }

    private fun buildBatchParserSchema(): kotlinx.serialization.json.JsonObject = buildJsonObject {
        put("type", "ARRAY")
        putJsonObject("items") {
            put("type", "OBJECT")
            putJsonObject("properties") {
                putJsonObject("n") { put("type", "INTEGER") }
                putJsonObject("t") { put("type", "STRING") }
                putJsonObject("q") { put("type", "STRING") }
                putJsonObject("h") { put("type", "STRING") }
            }
            put("required", JsonArray(listOf(JsonPrimitive("n"), JsonPrimitive("t"), JsonPrimitive("q"), JsonPrimitive("h"))))
        }
    }

    // ---- Safety Filters, Scoring & Deduplication (unit-tested directly) ----

    fun isRejectedPlaylistOrChannel(
        url: String,
        title: String = "",
        uploader: String = "",
        entryType: String? = null,
    ): Boolean {
        val typeLower = entryType?.trim()?.lowercase(Locale.US).orEmpty()
        if (typeLower == "playlist" || typeLower == "channel") return true
        val uLower = url.lowercase(Locale.US)
        if (uLower.contains("/channel/") ||
            uLower.contains("/user/") ||
            uLower.contains("/c/") ||
            Regex("""youtube\.com/@[^/?#]+/?$""", RegexOption.IGNORE_CASE).containsMatchIn(url) ||
            (uLower.contains("playlist?list=") && !uLower.contains("watch?v=")) ||
            (uLower.contains("soundcloud.com/") && uLower.contains("/sets/"))
        ) {
            return true
        }
        val tLower = title.lowercase(Locale.US)
        if (tLower.contains("full playlist") || tLower.contains("playlist mix")) return true
        return false
    }

    fun isTrailerOrTooShort(
        durationSec: Int,
        outputMode: BatchOutputMode,
        query: String,
    ): Boolean {
        if (durationSec <= 0) return false
        val qLower = query.lowercase(Locale.US)
        if (TRAILER_EXPLICIT_WORDS.any { qLower.contains(it) }) return false
        return when (outputMode) {
            BatchOutputMode.AUDIO -> durationSec <= TRAILER_MAX_DURATION_SEC
            BatchOutputMode.VIDEO, BatchOutputMode.AUTO -> durationSec <= 20
        }
    }

    fun normalizeTokens(text: String): Set<String> {
        return text.lowercase(Locale.US)
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .split(" ")
            .map { it.trim() }
            .filter { it.length >= 2 && it !in STOP_WORDS }
            .toSet()
    }

    fun scoreCandidate(
        item: BatchListItem,
        cand: BatchSearchCandidate,
        outputMode: BatchOutputMode,
    ): Int {
        if (isRejectedPlaylistOrChannel(cand.url, cand.title, cand.uploader)) return -100
        if (!cand.isDirectMediaUrl && isTrailerOrTooShort(cand.durationSec, outputMode, item.query)) return -50

        val qTokens = normalizeTokens("${item.title} ${item.query}")
        val cTokens = normalizeTokens("${cand.title} ${cand.uploader}")
        val overlap = if (qTokens.isEmpty()) 0.0 else qTokens.count { it in cTokens }.toDouble() / qTokens.size.toDouble()
        var score = (overlap * 72.0).toInt()

        val titleLower = cand.title.lowercase(Locale.US)
        val qLower = item.query.lowercase(Locale.US)

        // Exact title substring bonus
        if (item.title.length >= 5 && titleLower.contains(item.title.lowercase(Locale.US))) {
            score += 18
        }

        // Soft source hint bonus
        val srcLower = cand.source.lowercase(Locale.US)
        val hintBonus = when (item.sourceHint) {
            BatchSourceHint.YT -> if (srcLower.contains("youtube") && !srcLower.contains("music")) 8 else 0
            BatchSourceHint.YTM -> if (srcLower.contains("music")) 10 else 0
            BatchSourceHint.SC -> if (srcLower.contains("soundcloud")) 10 else 0
            BatchSourceHint.POD -> if (srcLower.contains("podcast") || srcLower.contains("itunes")) 12 else 0
            BatchSourceHint.ANY -> 0
        }
        score += hintBonus

        // Sensible duration bonus
        if (cand.durationSec in 90..7200) score += 10
        else if (cand.durationSec in 30..89) score += 3

        // Penalize unrequested junk (karaoke, nightcore, trailers, 10-hour loops)
        if (REJECT_NOISE_WORDS.any { bad -> titleLower.contains(bad) && !qLower.contains(bad) }) {
            score -= 30
        }
        if (TRAILER_EXPLICIT_WORDS.any { bad -> titleLower.contains(bad) && !qLower.contains(bad) }) {
            score -= 22
        }

        return score.coerceIn(0, 100)
    }

    fun classifyDrmOrRestricted(rawError: String): String? {
        val lower = rawError.lowercase(Locale.US)
        return when {
            lower.contains("drm") || lower.contains("widevine") || lower.contains("encrypted") ->
                "Paid or Restricted (DRM protected)"
            lower.contains("members-only") || lower.contains("members only") || lower.contains("join this channel") ->
                "Paid or Restricted (Members-only)"
            lower.contains("purchase") || lower.contains("rent") || lower.contains("requires payment") || lower.contains("paid content") ->
                "Paid or Restricted (Paid content)"
            lower.contains("sign in to confirm") || lower.contains("private video") || lower.contains("login required") ->
                "Paid or Restricted (Login/Private)"
            lower.contains("not available in your country") || lower.contains("geo-restricted") ->
                "Not Available (Region-blocked)"
            else -> null
        }
    }

    fun isDuplicateOfExisting(
        itemTitle: String,
        candidateUrl: String?,
        candidateTitle: String?,
        existingTitlesLower: Set<String>,
        existingUrlsLower: Set<String>,
    ): Boolean {
        val urlClean = candidateUrl?.trim()?.lowercase(Locale.US).orEmpty()
        if (urlClean.isNotBlank() && urlClean in existingUrlsLower) return true
        val normItem = itemTitle.lowercase(Locale.US).replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
        val normCand = candidateTitle?.lowercase(Locale.US)?.replace(Regex("[^\\p{L}\\p{N}]+"), " ")?.trim().orEmpty()
        if (normItem.length >= 6 && normItem in existingTitlesLower) return true
        if (normCand.length >= 6 && normCand in existingTitlesLower) return true
        return false
    }

    fun buildSummaryReportText(job: PersistedBatchListJob): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        val sb = StringBuilder()
        sb.appendLine("SUBCOLAB Batch Download Summary")
        sb.appendLine("Generated: ${sdf.format(Date())}")
        sb.appendLine("Mode: ${job.outputMode.label} | Workflow: ${job.workflowMode.label}")
        sb.appendLine("============================================")
        sb.appendLine()

        val downloaded = job.items.filter { it.status == BatchListItemStatus.DOWNLOADED }
        val review = job.items.filter { it.status == BatchListItemStatus.NEEDS_REVIEW }
        val skipped = job.items.filter { it.status == BatchListItemStatus.DUPLICATE_SKIPPED }
        val skippedManual = job.items.filter { it.status == BatchListItemStatus.SKIPPED }
        val failed = job.items.filter { it.status == BatchListItemStatus.FAILED }

        sb.appendLine("DOWNLOADED (${downloaded.size})")
        if (downloaded.isEmpty()) sb.appendLine("  (none)")
        downloaded.forEach { it ->
            val badge = formatOutputBadgeLabel(it.resolvedOutputMode, it.usedAudioFallback)
            val durStr = MediaDateFormatter.formatDurationMs(it.durationSec * 1000L)?.let { d -> " | $d" }.orEmpty()
            val dateStr = MediaDateFormatter.formatDisplayDate(it.uploadDate)?.let { d -> " | $d" }.orEmpty()
            val tag = if (badge.isNotBlank()) "[$badge] " else ""
            sb.appendLine("  ${it.number}. $tag${it.title}$durStr$dateStr -> ${it.chosenCandidate?.url ?: it.directUrl ?: it.savedPath.orEmpty()}")
        }
        sb.appendLine()

        sb.appendLine("NEEDS REVIEW (${review.size})")
        if (review.isEmpty()) sb.appendLine("  (none)")
        review.forEach { it ->
            sb.appendLine("  ${it.number}. ${it.title} [Query: ${it.query}]")
            it.candidates.take(3).forEachIndexed { idx, c ->
                sb.appendLine("     ${idx + 1}) ${c.title} (${c.source}, score ${c.score}) - ${c.url}")
            }
        }
        sb.appendLine()

        sb.appendLine("SKIPPED DUPLICATES (${skipped.size})")
        if (skipped.isEmpty()) sb.appendLine("  (none)")
        skipped.forEach { it ->
            sb.appendLine("  ${it.number}. ${it.title}")
        }
        sb.appendLine()

        if (skippedManual.isNotEmpty()) {
            sb.appendLine("SKIPPED (${skippedManual.size})")
            skippedManual.forEach { it ->
                sb.appendLine("  ${it.number}. ${it.title}")
            }
            sb.appendLine()
        }

        sb.appendLine("NOT FOUND / FAILED (${failed.size})")
        if (failed.isEmpty()) sb.appendLine("  (none)")
        failed.forEach { it ->
            sb.appendLine("  ${it.number}. ${it.title} — ${it.failureReason ?: "No match found"}")
        }
        return sb.toString()
    }

    // ---- Persisted Queue Storage (inside .subcolab_data) ----

    private fun persistFile(context: Context): File =
        File(AppPrivateStateStore.privateRootDir(context), PERSIST_FILE_NAME)

    /**
     * Strips candidate lists from terminal items (downloaded/skipped/failed) so persisted JSON
     * and memory stay minimal while preserving pending/review selections.
     */
    fun compactForPersistence(job: PersistedBatchListJob): PersistedBatchListJob {
        val compactItems = job.items.map { item ->
            when (item.status) {
                BatchListItemStatus.NEEDS_REVIEW, BatchListItemStatus.READY -> item.copy(
                    candidates = item.candidates.take(3),
                )
                else -> item.copy(candidates = emptyList())
            }
        }
        return job.copy(items = compactItems)
    }

    fun saveJob(context: Context, job: PersistedBatchListJob) {
        runCatching {
            val file = persistFile(context)
            val tmp = File(file.parentFile, "$PERSIST_FILE_NAME.tmp")
            val compacted = compactForPersistence(job)
            tmp.writeText(json.encodeToString(compacted.copy(updatedAtMs = System.currentTimeMillis())), Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
        }.onFailure { err ->
            AppLogger.w(TAG, "Failed saving batch job: ${err.message}")
        }
    }

    fun loadJob(context: Context): PersistedBatchListJob? {
        return runCatching {
            val file = persistFile(context)
            if (!file.exists()) return@runCatching null
            json.decodeFromString<PersistedBatchListJob>(file.readText(Charsets.UTF_8))
        }.getOrNull()
    }

    fun clearJob(context: Context) {
        runCatching { persistFile(context).delete() }
    }

    // ---- Single Batched Gemini Cleanup (reuses existing GeminiClient + GeminiModelRegistry) ----

    suspend fun refineAmbiguousItemsInOneCall(
        geminiClient: GeminiClient,
        apiKey: String?,
        items: List<BatchListItem>,
        ambiguousIndices: List<Int>,
    ): List<BatchListItem> {
        if (apiKey.isNullOrBlank() || ambiguousIndices.isEmpty()) return items
        val entries = ambiguousIndices.mapNotNull { idx ->
            items.getOrNull(idx)?.let { it.number to it.rawLine }
        }
        if (entries.isEmpty()) return items

        val prompt = buildBatchedGeminiPrompt(entries)
        val res = geminiClient.runCompactJsonPrompt(
            apiKey = apiKey,
            qualityMode = SubtitleQualityMode.FAST,
            promptText = prompt,
            responseSchema = buildBatchParserSchema(),
            temperature = 0.0,
        )
        val raw = res.getOrNull() ?: run {
            AppLogger.w(TAG, "Batched Gemini cleanup skipped (${res.exceptionOrNull()?.message}); using offline regex parse.")
            return items
        }
        val parsed = parseBatchedGeminiResponse(raw)
        if (parsed.isEmpty()) return items
        val byNum = parsed.associateBy { it.n }
        return items.map { item ->
            val p = byNum[item.number] ?: return@map item
            item.copy(
                title = p.t.take(120).ifBlank { item.title },
                query = p.q.take(140).ifBlank { item.query },
                sourceHint = if (p.h != BatchSourceHint.ANY) p.h else item.sourceHint,
                needsGeminiRefine = false,
            )
        }
    }

    // ---- Free Multi-Source Search Waterfall (1–3s polite delay between searches) ----

    suspend fun searchWaterfallForItem(
        context: Context? = null,
        item: BatchListItem,
        outputMode: BatchOutputMode,
        addPoliteDelay: Boolean = true,
        cookiesFile: File? = null,
    ): List<BatchSearchCandidate> = withContext(Dispatchers.IO) {
        currentCoroutineContext().ensureActive()
        if (addPoliteDelay) {
            delay(Random.nextLong(1_000L, 2_800L))
        }
        val all = LinkedHashMap<String, BatchSearchCandidate>()

        fun mergeCandidates(list: List<BatchSearchCandidate>) {
            for (c in list) {
                val scored = c.copy(score = scoreCandidate(item, c, outputMode))
                if (scored.score < MIN_CANDIDATE_SCORE) continue
                val key = scored.url.lowercase(Locale.US)
                val existing = all[key]
                if (existing == null || scored.score > existing.score) {
                    all[key] = scored
                }
            }
        }

        // Source 1: YouTube via yt-dlp ytsearch5
        mergeCandidates(runYtDlpSearch(context, "ytsearch5:${item.query}", "YouTube", processKey = "batch_item_${item.id}", cookiesFile = cookiesFile))
        if (all.values.any { it.score >= HIGH_CONFIDENCE_SCORE }) {
            return@withContext all.values.sortedByDescending { it.score }.take(5)
        }
        currentCoroutineContext().ensureActive()

        // Source 2: YouTube Music / SoundCloud (great for audio mode or hints)
        if (outputMode == BatchOutputMode.AUDIO || item.sourceHint == BatchSourceHint.YTM || item.sourceHint == BatchSourceHint.SC) {
            val secondaryPrefix = if (item.sourceHint == BatchSourceHint.SC) "scsearch5:" else "ytmsearch5:"
            val secondaryLabel = if (item.sourceHint == BatchSourceHint.SC) "SoundCloud" else "YT Music"
            mergeCandidates(runYtDlpSearch(context, "$secondaryPrefix${item.query}", secondaryLabel, processKey = "batch_item_${item.id}", cookiesFile = cookiesFile))
            if (all.values.any { it.score >= HIGH_CONFIDENCE_SCORE }) {
                return@withContext all.values.sortedByDescending { it.score }.take(5)
            }
            if (item.sourceHint != BatchSourceHint.SC && outputMode == BatchOutputMode.AUDIO) {
                currentCoroutineContext().ensureActive()
                mergeCandidates(runYtDlpSearch(context, "scsearch5:${item.query}", "SoundCloud", processKey = "batch_item_${item.id}", cookiesFile = cookiesFile))
            }
        }

        // Source 3: Apple iTunes Search API (podcasts -> direct RSS .mp3 URLs, free/no key)
        if (outputMode == BatchOutputMode.AUDIO && all.values.none { it.score >= HIGH_CONFIDENCE_SCORE }) {
            currentCoroutineContext().ensureActive()
            mergeCandidates(searchItunesPodcasts(item.query))
        }

        // Source 4: Internet Archive public search API (free/no key)
        if (all.values.none { it.score >= HIGH_CONFIDENCE_SCORE }) {
            currentCoroutineContext().ensureActive()
            mergeCandidates(searchInternetArchive(item.query, outputMode))
        }

        all.values.sortedByDescending { it.score }.take(5)
    }

    /**
     * Lightweight metadata probe for direct URLs (`yt-dlp --dump-json --no-download --no-playlist --no-warnings`).
     * Never downloads media bytes.
     */
    fun cancelProcessForItem(itemId: String) {
        val processKey = "batch_item_$itemId"
        runCatching { YoutubeDL.getInstance().destroyProcessById(processKey) }
    }

    suspend fun probeDirectUrlMetadata(
        context: Context?,
        url: String,
        processKey: String? = null,
        cookiesFile: File? = null,
    ): BatchSearchCandidate? = withContext(Dispatchers.IO) {
        currentCoroutineContext().ensureActive()
        val clean = normalizePossibleShareUrl(url)
        if (isDirectAudioExtensionUrl(clean)) {
            return@withContext BatchSearchCandidate(
                title = fallbackTitleForDirectUrl(clean),
                uploader = "",
                url = clean,
                durationSec = 0,
                source = "Direct Audio",
                score = 100,
                isDirectMediaUrl = true,
                hasVideoStream = false,
            )
        }
        try {
            context?.let { com.subcolab.android.SubcolabApp.ensureDownloadEnginesInitializedBlocking(it) }
            val cookiesArg = cookiesFile?.takeIf { it.exists() && it.length() > 0L }?.absolutePath
            val req = YoutubeDLRequest(clean).apply {
                addOption("--dump-json")
                addOption("--no-download")
                addOption("--no-playlist")
                addOption("--no-warnings")
                addOption("--socket-timeout", "12")
                if (cookiesArg != null) addOption("--cookies", cookiesArg)
            }
            val effectiveId = processKey ?: "batch_probe_${UUID.randomUUID().toString().take(8)}"
            val resp = YoutubeDL.getInstance().execute(req, effectiveId, null)
            val jsonLine = resp.out.lineSequence().map { it.trim() }.firstOrNull { it.startsWith("{") }
                ?: return@withContext null
            val obj = json.parseToJsonElement(jsonLine).jsonObject
            val title = obj["title"]?.jsonPrimitive?.contentOrNull?.trim()
                ?.takeIf { it.isNotBlank() } ?: fallbackTitleForDirectUrl(clean)
            val uploader = obj["uploader"]?.jsonPrimitive?.contentOrNull
                ?: obj["channel"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val dur = obj["duration"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0
            val uploadDate = MediaDateFormatter.parseYtDlpUploadDate(
                uploadDate = obj["upload_date"]?.jsonPrimitive?.contentOrNull,
                releaseDate = obj["release_date"]?.jsonPrimitive?.contentOrNull,
                timestampSec = obj["timestamp"]?.jsonPrimitive?.longOrNull,
            )
            val formats = obj["formats"]?.jsonArray
            val hasVideo = if (formats != null && formats.isNotEmpty()) {
                formats.any { el ->
                    val f = el.jsonObject
                    val h = f["height"]?.jsonPrimitive?.intOrNull ?: 0
                    val vc = f["vcodec"]?.jsonPrimitive?.contentOrNull?.lowercase(Locale.US).orEmpty()
                    h > 0 || (vc.isNotBlank() && vc != "none")
                }
            } else {
                val rootH = obj["height"]?.jsonPrimitive?.intOrNull ?: 0
                val rootVc = obj["vcodec"]?.jsonPrimitive?.contentOrNull?.lowercase(Locale.US).orEmpty()
                when {
                    rootH > 0 -> true
                    rootVc.isNotBlank() && rootVc != "none" -> true
                    rootVc == "none" -> false
                    else -> null
                }
            }
            BatchSearchCandidate(
                title = title,
                uploader = uploader,
                url = clean,
                durationSec = dur,
                uploadDate = uploadDate,
                source = inferSourceHintFromUrl(clean).label.takeIf { it != "Any" } ?: "Direct Link",
                score = 100,
                isDirectMediaUrl = true,
                hasVideoStream = hasVideo,
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            AppLogger.w(TAG, "Direct probe failed for '$clean': ${t.message}")
            null
        }
    }

    /**
     * Resolves a batch item across explicit `AUDIO`, explicit `VIDEO`, or smart `AUTO` mode
     * (including direct URL probing and automatic Video -> Audio fallback when no video exists).
     */
    suspend fun resolveItemWithMode(
        context: Context?,
        item: BatchListItem,
        requestedMode: BatchOutputMode,
        addPoliteDelay: Boolean = true,
        cookiesFile: File? = null,
    ): BatchResolutionResult = withContext(Dispatchers.IO) {
        currentCoroutineContext().ensureActive()
        val initialMode = if (requestedMode == BatchOutputMode.AUTO) {
            classifyAutoOutputMode(item.directUrl, item.rawLine, item.sourceHint)
        } else {
            requestedMode
        }

        if (item.isDirectUrl && !item.directUrl.isNullOrBlank()) {
            val probed = probeDirectUrlMetadata(
                context = context,
                url = item.directUrl,
                processKey = "batch_item_${item.id}",
                cookiesFile = cookiesFile,
            )
            if (probed == null) {
                // Keep direct link usable even if offline probe timed out; preserve CSV metadata fallback
                val fallbackCand = BatchSearchCandidate(
                    title = item.title,
                    uploader = item.artist.orEmpty(),
                    url = item.directUrl,
                    durationSec = item.durationSec,
                    uploadDate = item.uploadDate,
                    source = "Direct Link",
                    score = 100,
                    isDirectMediaUrl = true,
                    hasVideoStream = null,
                )
                return@withContext BatchResolutionResult(
                    candidates = listOf(fallbackCand),
                    resolvedMode = initialMode,
                    usedAudioFallback = false,
                )
            }
            val shouldFallback = requestedMode == BatchOutputMode.AUTO &&
                shouldFallbackVideoToAudio(initialMode, probed.hasVideoStream)
            val resolvedMode = if (shouldFallback) BatchOutputMode.AUDIO else initialMode
            return@withContext BatchResolutionResult(
                candidates = listOf(probed),
                resolvedMode = resolvedMode,
                usedAudioFallback = shouldFallback,
                probedTitle = probed.title,
                probedDurationSec = if (probed.durationSec > 0) probed.durationSec else item.durationSec,
                probedUploadDate = probed.uploadDate,
            )
        }

        val primary = searchWaterfallForItem(
            context = context,
            item = item,
            outputMode = initialMode,
            addPoliteDelay = addPoliteDelay,
            cookiesFile = cookiesFile,
        )
        if (primary.isNotEmpty()) {
            val top = primary.first()
            val shouldFallback = requestedMode == BatchOutputMode.AUTO &&
                shouldFallbackVideoToAudio(initialMode, top.hasVideoStream)
            return@withContext BatchResolutionResult(
                candidates = primary,
                resolvedMode = if (shouldFallback) BatchOutputMode.AUDIO else initialMode,
                usedAudioFallback = shouldFallback,
                probedDurationSec = top.durationSec,
                probedUploadDate = top.uploadDate,
            )
        }

        if (requestedMode == BatchOutputMode.AUTO && initialMode == BatchOutputMode.VIDEO) {
            val audioRetry = searchWaterfallForItem(
                context = context,
                item = item,
                outputMode = BatchOutputMode.AUDIO,
                addPoliteDelay = false,
                cookiesFile = cookiesFile,
            )
            if (audioRetry.isNotEmpty()) {
                val top = audioRetry.first()
                return@withContext BatchResolutionResult(
                    candidates = audioRetry,
                    resolvedMode = BatchOutputMode.AUDIO,
                    usedAudioFallback = true,
                    probedDurationSec = top.durationSec,
                    probedUploadDate = top.uploadDate,
                )
            }
        }

        BatchResolutionResult(
            candidates = emptyList(),
            resolvedMode = initialMode,
            usedAudioFallback = false,
            failureReason = "No matching ${initialMode.label.lowercase(Locale.US)} found",
        )
    }

    private fun runYtDlpSearch(
        context: Context?,
        spec: String,
        sourceLabel: String,
        processKey: String? = null,
        cookiesFile: File? = null,
    ): List<BatchSearchCandidate> {
        return try {
            context?.let { com.subcolab.android.SubcolabApp.ensureDownloadEnginesInitializedBlocking(it) }
            val cookiesArg = cookiesFile?.takeIf { it.exists() && it.length() > 0L }?.absolutePath
            val req = YoutubeDLRequest(spec).apply {
                addOption("--flat-playlist")
                addOption("--dump-json")
                addOption("--no-playlist")
                addOption("--no-warnings")
                if (cookiesArg != null) addOption("--cookies", cookiesArg)
            }
            val effectiveId = processKey ?: "batch_search_${UUID.randomUUID().toString().take(8)}"
            val resp = YoutubeDL.getInstance().execute(req, effectiveId, null)
            val lines = resp.out.lineSequence().map { it.trim() }.filter { it.startsWith("{") }
            val out = ArrayList<BatchSearchCandidate>()
            for (line in lines) {
                val obj = runCatching { json.parseToJsonElement(line).jsonObject }.getOrNull() ?: continue
                val entryType = obj["_type"]?.jsonPrimitive?.contentOrNull
                val rawId = obj["id"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val title = obj["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val uploader = obj["uploader"]?.jsonPrimitive?.contentOrNull
                    ?: obj["channel"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val rawUrl = obj["webpage_url"]?.jsonPrimitive?.contentOrNull
                    ?: obj["url"]?.jsonPrimitive?.contentOrNull
                    ?: if (rawId.length == 11) "https://www.youtube.com/watch?v=$rawId" else ""
                val url = if (rawUrl.startsWith("http")) rawUrl
                else if (rawId.length == 11) "https://www.youtube.com/watch?v=$rawId"
                else continue
                val dur = obj["duration"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0
                val uploadDate = MediaDateFormatter.parseYtDlpUploadDate(
                    uploadDate = obj["upload_date"]?.jsonPrimitive?.contentOrNull,
                    releaseDate = obj["release_date"]?.jsonPrimitive?.contentOrNull,
                    timestampSec = obj["timestamp"]?.jsonPrimitive?.longOrNull,
                )
                if (title.isBlank() || isRejectedPlaylistOrChannel(url, title, uploader, entryType)) continue
                out.add(
                    BatchSearchCandidate(
                        title = title,
                        uploader = uploader,
                        url = url,
                        durationSec = dur,
                        uploadDate = uploadDate,
                        source = sourceLabel,
                    ),
                )
            }
            out
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            AppLogger.w(TAG, "Search failed for '$spec': ${t.message}")
            emptyList()
        }
    }

    private fun searchItunesPodcasts(query: String): List<BatchSearchCandidate> {
        return runCatching {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val req = Request.Builder()
                .url("https://itunes.apple.com/search?media=podcast&entity=podcastEpisode&limit=5&term=$encoded")
                .header("User-Agent", "SUBCOLAB-Android/2.0")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val body = resp.body?.string().orEmpty()
                val results = json.parseToJsonElement(body).jsonObject["results"]?.jsonArray ?: return@use emptyList()
                results.mapNotNull { el ->
                    val obj = el.jsonObject
                    val title = obj["trackName"]?.jsonPrimitive?.contentOrNull?.trim() ?: return@mapNotNull null
                    val uploader = obj["collectionName"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    val epUrl = obj["episodeUrl"]?.jsonPrimitive?.contentOrNull?.takeIf { it.startsWith("http") }
                        ?: return@mapNotNull null
                    val durMs = obj["trackTimeMillis"]?.jsonPrimitive?.longOrNull ?: 0L
                    val releaseDate = MediaDateFormatter.parseRssPubDate(
                        obj["releaseDate"]?.jsonPrimitive?.contentOrNull,
                    )
                    BatchSearchCandidate(
                        title = title,
                        uploader = uploader,
                        url = epUrl,
                        durationSec = (durMs / 1_000L).toInt(),
                        uploadDate = releaseDate,
                        source = "iTunes Podcast",
                        isDirectMediaUrl = epUrl.substringBefore('?').endsWith(".mp3", ignoreCase = true) ||
                            epUrl.substringBefore('?').endsWith(".m4a", ignoreCase = true),
                        hasVideoStream = false,
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun searchInternetArchive(query: String, outputMode: BatchOutputMode): List<BatchSearchCandidate> {
        return runCatching {
            val mediaFilter = if (outputMode == BatchOutputMode.VIDEO) "movies" else "audio"
            val q = URLEncoder.encode("($query) AND mediatype:($mediaFilter)", "UTF-8")
            val url = "https://archive.org/advancedsearch.php?q=$q&fl[]=identifier&fl[]=title&fl[]=creator&fl[]=publicdate&rows=5&page=1&output=json"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "SUBCOLAB-Android/2.0")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val body = resp.body?.string().orEmpty()
                val docs = json.parseToJsonElement(body).jsonObject["response"]
                    ?.jsonObject?.get("docs")?.jsonArray ?: return@use emptyList()
                docs.mapNotNull { el ->
                    val obj = el.jsonObject
                    val id = obj["identifier"]?.jsonPrimitive?.contentOrNull?.trim() ?: return@mapNotNull null
                    val title = obj["title"]?.jsonPrimitive?.contentOrNull?.trim() ?: return@mapNotNull null
                    val creator = obj["creator"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    val pubDate = MediaDateFormatter.parseArchivePublicDate(
                        obj["publicdate"]?.jsonPrimitive?.contentOrNull,
                    )
                    BatchSearchCandidate(
                        title = title,
                        uploader = creator,
                        url = "https://archive.org/details/$id",
                        durationSec = 0,
                        uploadDate = pubDate,
                        source = "Archive.org",
                        hasVideoStream = if (outputMode == BatchOutputMode.VIDEO) true else false,
                    )
                }
            }
        }.getOrDefault(emptyList())
    }
}
