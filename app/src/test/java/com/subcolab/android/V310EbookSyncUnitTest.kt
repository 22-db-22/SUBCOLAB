package com.subcolab.android

import com.subcolab.android.model.ActiveSyncResolution
import com.subcolab.android.model.AudiobookChapter
import com.subcolab.android.model.AudiobookEntry
import com.subcolab.android.model.AudiobookSyncMap
import com.subcolab.android.model.EbookFormat
import com.subcolab.android.model.EbookPdfViewMode
import com.subcolab.android.model.EbookSyncHelpers
import com.subcolab.android.model.EbookTheme
import com.subcolab.android.model.ItemStatePurgeHelper
import com.subcolab.android.model.LibraryLayoutBackupCodec
import com.subcolab.android.model.LibraryPrefsState
import com.subcolab.android.model.TranscriptFontFamily
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class V310EbookSyncUnitTest {

    @Test
    fun skipRowDeltas_matchSpecAndClampBounds() {
        assertEquals(
            listOf(-300_000L, -60_000L, -10_000L, 10_000L, 60_000L, 300_000L),
            EbookSyncHelpers.SKIP_ROW_DELTAS_MS,
        )
        assertEquals(
            listOf("-5m", "-1m", "-10s", "+10s", "+1m", "+5m"),
            EbookSyncHelpers.SKIP_ROW_LABELS,
        )

        val durationMs = 1_200_000L // 20 min
        // Mid-track skips
        assertEquals(300_000L, EbookSyncHelpers.computeSkipTargetMs(600_000L, durationMs, -300_000L))
        assertEquals(540_000L, EbookSyncHelpers.computeSkipTargetMs(600_000L, durationMs, -60_000L))
        assertEquals(590_000L, EbookSyncHelpers.computeSkipTargetMs(600_000L, durationMs, -10_000L))
        assertEquals(610_000L, EbookSyncHelpers.computeSkipTargetMs(600_000L, durationMs, 10_000L))
        assertEquals(660_000L, EbookSyncHelpers.computeSkipTargetMs(600_000L, durationMs, 60_000L))
        assertEquals(900_000L, EbookSyncHelpers.computeSkipTargetMs(600_000L, durationMs, 300_000L))

        // Lower & upper bounds clamping
        assertEquals(0L, EbookSyncHelpers.computeSkipTargetMs(5_000L, durationMs, -300_000L))
        assertEquals(0L, EbookSyncHelpers.computeSkipTargetMs(0L, durationMs, -10_000L))
        assertEquals(durationMs, EbookSyncHelpers.computeSkipTargetMs(1_150_000L, durationMs, 300_000L))
        assertEquals(durationMs, EbookSyncHelpers.computeSkipTargetMs(durationMs, durationMs, 10_000L))
    }

    @Test
    fun autoHideTimerAndKeepScreenOn_followStrictStateRules() {
        assertEquals(2_000L, EbookSyncHelpers.AUTO_HIDE_DELAY_MS)

        // Starts only when visible, NOT dragging slider, and NO dialog open
        assertTrue(EbookSyncHelpers.shouldStartAutoHideTimer(controlsVisible = true, isDraggingSlider = false, isDialogOpen = false))
        assertFalse(EbookSyncHelpers.shouldStartAutoHideTimer(controlsVisible = false, isDraggingSlider = false, isDialogOpen = false))
        assertFalse(EbookSyncHelpers.shouldStartAutoHideTimer(controlsVisible = true, isDraggingSlider = true, isDialogOpen = false))
        assertFalse(EbookSyncHelpers.shouldStartAutoHideTimer(controlsVisible = true, isDraggingSlider = false, isDialogOpen = true))

        // FLAG_KEEP_SCREEN_ON strictly only when reader visible AND playing AND auto-scroll or auto-flip running
        assertTrue(EbookSyncHelpers.shouldKeepScreenOn(isAutoScrollRunning = true, isAutoFlipRunning = false, isReaderVisible = true, isPlaying = true))
        assertTrue(EbookSyncHelpers.shouldKeepScreenOn(isAutoScrollRunning = false, isAutoFlipRunning = true, isReaderVisible = true, isPlaying = true))
        assertFalse(EbookSyncHelpers.shouldKeepScreenOn(isAutoScrollRunning = false, isAutoFlipRunning = false, isReaderVisible = true, isPlaying = true))
        assertFalse(EbookSyncHelpers.shouldKeepScreenOn(isAutoScrollRunning = true, isAutoFlipRunning = false, isReaderVisible = true, isPlaying = false))
        assertFalse(EbookSyncHelpers.shouldKeepScreenOn(isAutoScrollRunning = true, isAutoFlipRunning = false, isReaderVisible = false, isPlaying = true))
    }

    @Test
    fun scannedPdfThreshold_syncMapParsing_normalizedBoxes_offsetAndIntroHandling() {
        // Scanned PDF detection threshold (< 50 meaningful chars/page)
        assertTrue(EbookSyncHelpers.isScannedPdf(totalMeaningfulChars = 0, pageCount = 10))
        assertTrue(EbookSyncHelpers.isScannedPdf(totalMeaningfulChars = 499, pageCount = 10))
        assertFalse(EbookSyncHelpers.isScannedPdf(totalMeaningfulChars = 500, pageCount = 10))
        assertFalse(EbookSyncHelpers.isScannedPdf(totalMeaningfulChars = 1200, pageCount = 10))
        assertFalse(EbookSyncHelpers.isScannedPdf(totalMeaningfulChars = 0, pageCount = 0))

        // Parse sync_map.json with PDF normalized bboxes (including out-of-range clamped safely)
        val rawJson = """
            {
              "version": 1,
              "mode": "ctc_alignment",
              "firstMatchedAudioMs": 45000,
              "lastMatchedAudioMs": 120000,
              "firstMatchedRef": "p0_s0",
              "scannedPdfFallback": false,
              "entries": [
                {
                  "id": "p0_s0",
                  "chapterIndex": 0,
                  "sentenceIndex": 0,
                  "text": "Chapter One begins here.",
                  "pageIndex": 0,
                  "bbox": [-0.1, 0.2, 0.9, 1.3],
                  "startMs": 45000,
                  "endMs": 52000,
                  "confidence": 0.94
                },
                {
                  "id": "p1_s0",
                  "chapterIndex": 1,
                  "sentenceIndex": 0,
                  "text": "Second page sentence.",
                  "pageIndex": 1,
                  "bbox": [0.1, 0.15, 0.85, 0.28],
                  "startMs": 60000,
                  "endMs": 68000,
                  "confidence": 0.88
                }
              ]
            }
        """.trimIndent()
        val parsed = EbookSyncHelpers.parseSyncMapJson(rawJson).getOrThrow()
        assertEquals(AudiobookSyncMap.MODE_CTC_ALIGNMENT, parsed.mode)
        assertEquals(45_000L, parsed.firstMatchedAudioMs)
        assertEquals(2, parsed.entries.size)

        val firstBox = parsed.entries[0].normalizedPdfBox()
        assertNotNull(firstBox)
        assertEquals(0f, firstBox!!.x0, 0.0001f)
        assertEquals(0.2f, firstBox.y0, 0.0001f)
        assertEquals(0.9f, firstBox.x1, 0.0001f)
        assertEquals(1f, firstBox.y1, 0.0001f)

        // Malformed JSON rejected safely
        assertTrue(EbookSyncHelpers.parseSyncMapJson("not json").isFailure)

        // Unmatched intro handling before firstMatchedAudioMs
        val introRes = EbookSyncHelpers.resolveActiveSyncEntry(parsed, audioPositionMs = 12_000L, syncOffsetMs = 0L)
        assertTrue(introRes is ActiveSyncResolution.UnmatchedIntro)
        assertEquals(45_000L, (introRes as ActiveSyncResolution.UnmatchedIntro).firstMatchedAudioMs)

        // Active match after intro
        val matched = EbookSyncHelpers.resolveActiveSyncEntry(parsed, audioPositionMs = 47_000L, syncOffsetMs = 0L)
        assertTrue(matched is ActiveSyncResolution.Matched)
        assertEquals("p0_s0", (matched as ActiveSyncResolution.Matched).entry.id)

        // Manual ±1s nudge and instant 0-GPU Re-anchor Here
        val nudged = EbookSyncHelpers.nudgeSyncOffsetMs(0L, 1_000L)
        assertEquals(1_000L, nudged)
        val reanchored = EbookSyncHelpers.computeReanchorOffsetMs(targetEntryStartMs = 60_000L, currentAudioMs = 54_000L)
        assertEquals(6_000L, reanchored)
        val afterReanchor = EbookSyncHelpers.resolveActiveSyncEntry(parsed, audioPositionMs = 54_000L, syncOffsetMs = reanchored)
        assertTrue(afterReanchor is ActiveSyncResolution.Matched)
        assertEquals("p1_s0", (afterReanchor as ActiveSyncResolution.Matched).entry.id)
    }

    @Test
    fun purgeItemState_andBackup_handleEbookAndSyncMetadataCleanly() {
        val book = AudiobookEntry(
            id = "book_sync_1",
            title = "Psycho-Cybernetics",
            chapters = listOf(
                AudiobookChapter(
                    id = "ch0",
                    title = "Full Book",
                    uriString = "content://media/book.m4b",
                    durationMs = 3_600_000L,
                ),
            ),
            ebookUriString = "content://docs/book.pdf",
            ebookFormat = EbookFormat.PDF,
            ebookDisplayName = "book.pdf",
            ebookChapterIndex = 2,
            ebookPageIndex = 14,
            ebookScrollOffsetPx = 320,
            ebookTheme = EbookTheme.SEPIA,
            ebookFontFamily = TranscriptFontFamily.SERIF,
            ebookFontSizeSp = 18,
            ebookPdfViewMode = EbookPdfViewMode.PAGE_FLIP,
            ebookAutoScrollSpeedPxPerSec = 55f,
            ebookAutoFlipSeconds = 30,
            syncMapPath = "/data/user/0/com.subcolab.android/files/audiobook_sync/book_sync_1_sync_map.json",
            syncOffsetMs = 2_000L,
            syncModeLabel = "CTC Aligned",
        )

        // Clear helper wipes attachment + reading pos + sync state
        val cleared = book.clearEbookAndSyncState()
        assertFalse(cleared.hasAttachedEbook)
        assertNull(cleared.ebookUriString)
        assertEquals(0, cleared.ebookPageIndex)
        assertEquals(0, cleared.ebookScrollOffsetPx)
        assertNull(cleared.syncMapPath)
        assertEquals(0L, cleared.syncOffsetMs)

        // Backup round-trip preserves all v3.1.0 eBook/sync metadata fields on schema 3
        val prefs = LibraryPrefsState(audiobooks = listOf(book))
        val backup = LibraryLayoutBackupCodec.buildBackup(
            prefs = prefs,
            videoUploadDates = emptyMap(),
            appVersionName = "3.1.0",
        )
        val json = LibraryLayoutBackupCodec.encode(backup)
        val parsed = LibraryLayoutBackupCodec.parseValidated(json).getOrThrow()
        assertEquals(1, parsed.audiobooks.size)
        val restored = parsed.audiobooks.first()
        assertEquals("content://docs/book.pdf", restored.ebookUriString)
        assertEquals(EbookFormat.PDF, restored.ebookFormat)
        assertEquals(14, restored.ebookPageIndex)
        assertEquals(EbookTheme.SEPIA, restored.ebookTheme)
        assertEquals(EbookPdfViewMode.PAGE_FLIP, restored.ebookPdfViewMode)
        assertEquals(2_000L, restored.syncOffsetMs)

        // purgeItemState removes the audiobook and all its eBook/sync state cleanly
        val purged = ItemStatePurgeHelper.purgeFromLibraryPrefs(
            prefs = prefs,
            targetIds = setOf(book.id, "abook:${book.id}"),
            targetMatchKeys = book.matchKeys,
            targetFolderKeys = setOf(book.id, "abook:${book.id}"),
        )
        assertTrue(purged.audiobooks.isEmpty())
    }
}
