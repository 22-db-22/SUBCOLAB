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
}
