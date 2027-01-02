package com.subcolab.android

import com.subcolab.android.model.SyncMapEntry
import com.subcolab.android.model.EbookSyncHelpers
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.io.InterruptedIOException

class V318AnchorBoundsAndCancelTest {

    @Test
    fun timestampBoundsCheck_catchesAndClampsShiftedChunkEntries() {
        val shifted = listOf(
            SyncMapEntry(
                id = "c2_s19",
                chapterIndex = 2,
                sentenceIndex = 19,
                startMs = 334_991L,
                endMs = 340_500L,
                text = "Sample opening line.",
            ),
            SyncMapEntry(
                id = "c3_s71",
                chapterIndex = 3,
                sentenceIndex = 71,
                startMs = 1_228_000L,
                endMs = 1_234_370L,
                text = "Line shifted beyond 15m chunk.",
            ),
        )

        val result = EbookSyncHelpers.validateChunkTimestampBounds(
            entries = shifted,
            chunkStartMs = 0L,
            chunkDurationMs = 900_000L,
            toleranceMs = 500L,
        )

        assertEquals(1, result.violationCount)
        assertEquals(1_234_370L, result.maxEndMs)
        assertEquals(334_991L, result.minStartMs)
        assertEquals(334_991L, result.clampedEntries[0].startMs)
        assertEquals(900_000L, result.clampedEntries[1].startMs)
        assertEquals(900_000L, result.clampedEntries[1].endMs)
    }

    @Test
    fun timestampBoundsCheck_allowsWindowSliceWithinOriginalTimeline() {
        val sliceEntries = listOf(
            SyncMapEntry(
                id = "c2_s19",
                chapterIndex = 2,
                sentenceIndex = 19,
                startMs = 334_991L,
                endMs = 340_500L,
                text = "Start of 15m slice.",
            ),
            SyncMapEntry(
                id = "c3_s71",
                chapterIndex = 3,
                sentenceIndex = 71,
                startMs = 1_228_000L,
                endMs = 1_234_370L,
                text = "End of 15m slice.",
            ),
        )

        val result = EbookSyncHelpers.validateChunkTimestampBounds(
            entries = sliceEntries,
            chunkStartMs = 334_991L,
            chunkDurationMs = 900_000L,
            toleranceMs = 500L,
        )

        assertEquals(0, result.violationCount)
        assertEquals(334_991L, result.clampedEntries[0].startMs)
        assertEquals(1_234_370L, result.clampedEntries[1].endMs)
    }

    @Test
    fun expectedCancellationError_handlesInterruptedIoOnlyWhenCancelRequested() {
        val interrupted = InterruptedIOException("read interrupted by close() on another thread")
        val wrapped = RuntimeException("ffmpeg reader stopped", IOException("Stream closed"))

        assertTrue(EbookSyncHelpers.isExpectedCancellationError(interrupted, cancelRequested = true))
        assertTrue(EbookSyncHelpers.isExpectedCancellationError(wrapped, cancelRequested = true))
        assertTrue(EbookSyncHelpers.isExpectedCancellationError(CancellationException("stop"), cancelRequested = false))

        assertFalse(EbookSyncHelpers.isExpectedCancellationError(interrupted, cancelRequested = false))
        assertFalse(EbookSyncHelpers.isExpectedCancellationError(wrapped, cancelRequested = false))
        assertFalse(EbookSyncHelpers.isExpectedCancellationError(IllegalStateException("disk full"), cancelRequested = true))
    }

    @Test
    fun logForwarding_keepsAnchorBoundsAndQuickSyncDiagnostics() {
        assertTrue(EbookSyncHelpers.shouldForwardColabStatusToLog("STAGE_A_ANCHOR sentenceId=c4_s0 score=0.88"))
        assertTrue(EbookSyncHelpers.shouldForwardColabStatusToLog("NO_STRONG_ANCHOR best_score=0.31"))
        assertTrue(EbookSyncHelpers.shouldForwardColabStatusToLog("TIMESTAMP_BOUNDS_VIOLATION count=1"))
        assertTrue(EbookSyncHelpers.shouldForwardColabStatusToLog("QUICK_SYNC_WINDOW startMs=334991 durMs=900000"))

        assertTrue(EbookSyncHelpers.shouldForwardWorkerLineToLog("STAGE_A_ANCHOR index=12 raw_anchor_audio_ms=14200"))
        assertTrue(EbookSyncHelpers.shouldForwardWorkerLineToLog("NO_STRONG_ANCHOR fallback=first_content"))
        assertTrue(EbookSyncHelpers.shouldForwardWorkerLineToLog("TIMESTAMP_BOUNDS_VIOLATION clamped=2"))
    }

    @Test
    fun unsyncedLineTapMessage_isExactUserFacingCopy() {
        assertEquals(
            "This line isn't synced yet — sync full book or use Re-anchor Here",
            EbookSyncHelpers.UNSYNCED_LINE_TAP_MESSAGE,
        )
    }
}
