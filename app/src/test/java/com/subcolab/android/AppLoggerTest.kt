package com.subcolab.android

import com.subcolab.android.util.AppLogger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLoggerTest {

    @Test
    fun formatLogEntry_and_parseEntryTimestampMs_roundTrip() {
        val nowMs = 1_700_000_123_456L
        val entry = AppLogger.formatLogEntry("I", "SubtitleSync", "Saved ASS cues", timestampMs = nowMs)
        assertTrue(entry.contains("] I/SubtitleSync: Saved ASS cues"))
        val parsed = AppLogger.parseEntryTimestampMs(entry)
        assertNotNull(parsed)
        assertEquals(nowMs, parsed)
    }

    @Test
    fun pruneAndCapLogEntries_removesExpiredEntriesOlderThan5Days_andRespectsByteAndCountCaps() {
        val nowMs = 1_700_000_000_000L
        val sixDaysAgo = nowMs - (6L * 24L * 60L * 60L * 1000L)
        val twoDaysAgo = nowMs - (2L * 24L * 60L * 60L * 1000L)
        val oneHourAgo = nowMs - (60L * 60L * 1000L)

        val expired = AppLogger.formatLogEntry("E", "OldTag", "Stale error", sixDaysAgo)
        val fresh1 = AppLogger.formatLogEntry("W", "FreshOne", "Warning payload A", twoDaysAgo)
        val fresh2 = AppLogger.formatLogEntry("I", "FreshTwo", "Milestone payload B", oneHourAgo)
        val fresh3 = AppLogger.formatLogEntry("E", "FreshThree", "Critical failure payload C", nowMs)

        val prunedByAge = AppLogger.pruneAndCapLogEntries(
            entries = listOf(expired, fresh1, fresh2, fresh3),
            nowMs = nowMs,
            maxAgeMs = AppLogger.MAX_LOG_AGE_MS,
            maxBytes = 100_000L,
            maxEntries = 100,
        )
        assertEquals(listOf(fresh1, fresh2, fresh3), prunedByAge)
        assertFalse(prunedByAge.contains(expired))

        // Enforce maxEntries = 2 -> preserves newest 2
        val prunedByCount = AppLogger.pruneAndCapLogEntries(
            entries = listOf(fresh1, fresh2, fresh3),
            nowMs = nowMs,
            maxEntries = 2,
        )
        assertEquals(listOf(fresh2, fresh3), prunedByCount)

        // Enforce tight maxBytes -> keeps newest entries fitting budget
        val singleEntrySize = fresh3.toByteArray(Charsets.UTF_8).size.toLong() + 2L
        val prunedByBytes = AppLogger.pruneAndCapLogEntries(
            entries = listOf(fresh1, fresh2, fresh3),
            nowMs = nowMs,
            maxBytes = singleEntrySize + 5L,
            maxEntries = 10,
        )
        assertEquals(listOf(fresh3), prunedByBytes)
    }

    @Test
    fun buildExportFileName_producesTimestampedTxtFile() {
        val name = AppLogger.buildExportFileName(1_700_000_000_000L)
        assertTrue(Regex("""^subcolab_logs_\d{8}_\d{6}\.txt$""").matches(name))
    }

    @Test
    fun logDeduplicator_suppressesBurstWarningsErrorsAndFlushesSummary() {
        val dedup = AppLogger.LogDeduplicator(windowMs = 5_000L)

        // First warning emits immediately
        val d1 = dedup.offer("W", "MpvPlayer", "Both surface and native_window are NULL", 1_000L)
        assertTrue(d1.emitCurrent)
        assertEquals(null, d1.emitSummary)

        // Repeated warnings within window are suppressed
        val d2 = dedup.offer("W", "MpvPlayer", "Both surface and native_window are NULL", 1_500L)
        assertFalse(d2.emitCurrent)
        assertEquals(null, d2.emitSummary)
        val d3 = dedup.offer("W", "MpvPlayer", "Both surface and native_window are NULL", 2_000L)
        assertFalse(d3.emitCurrent)
        assertEquals(null, d3.emitSummary)

        // Different message/level flushes summary of suppressed count=2
        val d4 = dedup.offer("I", "MpvPlayer", "Surface attached", 2_100L)
        assertTrue(d4.emitCurrent)
        assertNotNull(d4.emitSummary)
        assertEquals(2, d4.emitSummary!!.suppressedCount)

        // Info entries are never deduplicated
        val d5 = dedup.offer("I", "MpvPlayer", "Surface attached", 2_200L)
        assertTrue(d5.emitCurrent)
        assertEquals(null, d5.emitSummary)

        // Window expiry allows re-emitting the same error with summary flush
        val e1 = dedup.offer("E", "FFmpeg", "code 187", 10_000L)
        assertTrue(e1.emitCurrent)
        val e2 = dedup.offer("E", "FFmpeg", "code 187", 11_000L)
        assertFalse(e2.emitCurrent)
        val e3 = dedup.offer("E", "FFmpeg", "code 187", 16_000L)
        assertTrue(e3.emitCurrent)
        assertNotNull(e3.emitSummary)
        assertEquals(1, e3.emitSummary!!.suppressedCount)
    }
}
