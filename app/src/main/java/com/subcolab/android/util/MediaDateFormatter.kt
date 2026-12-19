package com.subcolab.android.util

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

/**
 * Pure, JVM-testable date and duration formatting helpers shared across
 * yt-dlp metadata extraction, podcast RSS/Archive search, local media scans,
 * and UI cards. Avoids `MediaMetadataRetriever` or locale-dependent mutable
 * `SimpleDateFormat` instances.
 */
object MediaDateFormatter {

    private val COMPACT_DATE_REGEX = Regex("""(?<!\d)(\d{4})(\d{2})(\d{2})(?!\d)""")
    private val ISO_DATE_REGEX = Regex("""(?<!\d)(\d{4})[-/.](\d{1,2})[-/.](\d{1,2})(?!\d)""")
    private val YEAR_ONLY_REGEX = Regex("""(?<!\d)(19\d{2}|20\d{2}|21\d{2})(?!\d)""")
    private val DISPLAY_FORMAT = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)
    private val RFC_1123_FORMAT = DateTimeFormatter.RFC_1123_DATE_TIME.withLocale(Locale.US)

    /**
     * Normalizes yt-dlp metadata fields (`upload_date`, `release_date`, `timestamp`)
     * into ISO `"YYYY-MM-DD"` (or `"YYYY"` when only a year is known).
     */
    fun parseYtDlpUploadDate(
        uploadDate: String? = null,
        releaseDate: String? = null,
        timestampSec: Long? = null
    ): String? {
        normalizeDateString(uploadDate)?.let { return it }
        normalizeDateString(releaseDate)?.let { return it }
        if (timestampSec != null && timestampSec > 0L) {
            return runCatching {
                Instant.ofEpochSecond(timestampSec)
                    .atZone(ZoneOffset.UTC)
                    .toLocalDate()
                    .toString()
            }.getOrNull()
        }
        return null
    }

    /**
     * Parses iTunes / RSS `releaseDate` or `pubDate` strings (RFC 1123 or ISO-8601).
     */
    fun parseRssPubDate(raw: String?): String? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null

        // ISO-8601 instant like "2024-03-14T10:30:00Z"
        runCatching {
            return Instant.parse(text).atZone(ZoneOffset.UTC).toLocalDate().toString()
        }
        // ISO-8601 offset datetime like "2024-03-14T10:30:00+02:00"
        runCatching {
            return java.time.OffsetDateTime.parse(text)
                .withOffsetSameInstant(ZoneOffset.UTC)
                .toLocalDate()
                .toString()
        }
        // RFC 1123 like "Thu, 14 Mar 2024 10:30:00 +0000" or "GMT"
        runCatching {
            return java.time.ZonedDateTime.parse(text, RFC_1123_FORMAT)
                .withZoneSameInstant(ZoneOffset.UTC)
                .toLocalDate()
                .toString()
        }
        return normalizeDateString(text)
    }

    /**
     * Parses Internet Archive `publicdate` or `date` values.
     */
    fun parseArchivePublicDate(raw: String?): String? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        runCatching {
            return Instant.parse(text).atZone(ZoneOffset.UTC).toLocalDate().toString()
        }
        runCatching {
            return java.time.OffsetDateTime.parse(text)
                .withOffsetSameInstant(ZoneOffset.UTC)
                .toLocalDate()
                .toString()
        }
        return normalizeDateString(text)
    }

    /**
     * Parses embedded container tag date strings (e.g. `METADATA_KEY_DATE` values
     * such as `"20240314"`, `"20240314T120000.000Z"`, `"2024-03-14"`, or `"2024"`).
     */
    fun parseEmbeddedTagDate(raw: String?): String? = normalizeDateString(raw)

    /**
     * Converts any normalized date string (`YYYY-MM-DD`, `YYYYMMDD`, or `YYYY`)
     * into a crisp user-facing label such as `"Mar 14, 2024"` or `"2024"`.
     */
    fun formatDisplayDate(rawDate: String?): String? {
        val normalized = normalizeDateString(rawDate) ?: return null
        if (normalized.length == 4 && normalized.all(Char::isDigit)) {
            return normalized
        }
        return try {
            LocalDate.parse(normalized).format(DISPLAY_FORMAT)
        } catch (_: DateTimeParseException) {
            normalized
        }
    }

    /**
     * Honest fallback label when a local file has no known original upload date.
     */
    fun formatAddedDateLabel(addedAtMs: Long): String? {
        if (addedAtMs <= 0L) return null
        return runCatching {
            val localDate = Instant.ofEpochMilli(addedAtMs).atZone(ZoneOffset.UTC).toLocalDate()
            "Added ${localDate.format(DISPLAY_FORMAT)}"
        }.getOrNull()
    }

    /**
     * Returns `"Mar 14, 2024"` when an original upload date exists, otherwise falls
     * back cleanly to `"Added <date>"` (or `null` if neither is available).
     */
    fun formatUploadOrAddedLabel(
        uploadDate: String?,
        fallbackYear: String? = null,
        addedAtMs: Long = 0L
    ): String? {
        formatDisplayDate(uploadDate)?.let { return it }
        formatDisplayDate(fallbackYear)?.let { return it }
        return formatAddedDateLabel(addedAtMs)
    }

    /**
     * Formats duration milliseconds as `MM:SS` or `H:MM:SS`. Returns `null` when
     * duration is unknown (`<= 0`).
     */
    fun formatDurationMs(durationMs: Long): String? {
        if (durationMs <= 0L) return null
        val totalSec = durationMs / 1000L
        val hours = totalSec / 3600L
        val minutes = (totalSec % 3600L) / 60L
        val seconds = totalSec % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%d:%02d", minutes, seconds)
        }
    }

    private fun normalizeDateString(raw: String?): String? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null

        // Check ISO YYYY-MM-DD / YYYY/MM/DD / YYYY.MM.DD first
        ISO_DATE_REGEX.find(text)?.let { match ->
            val y = match.groupValues[1].toIntOrNull()
            val m = match.groupValues[2].toIntOrNull()
            val d = match.groupValues[3].toIntOrNull()
            if (y != null && m != null && d != null && y in 1900..2199) {
                return runCatching { LocalDate.of(y, m, d).toString() }.getOrNull()
            }
        }

        // Check compact YYYYMMDD (common in yt-dlp & MP4/MKV METADATA_KEY_DATE)
        COMPACT_DATE_REGEX.find(text)?.let { match ->
            val y = match.groupValues[1].toIntOrNull()
            val m = match.groupValues[2].toIntOrNull()
            val d = match.groupValues[3].toIntOrNull()
            if (y != null && m != null && d != null && y in 1900..2199) {
                return runCatching { LocalDate.of(y, m, d).toString() }.getOrNull()
            }
        }

        // Fall back to 4-digit year only if valid
        YEAR_ONLY_REGEX.find(text)?.let { match ->
            return match.groupValues[1]
        }
        return null
    }
}
