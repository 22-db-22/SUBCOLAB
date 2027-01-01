package com.subcolab.android

import com.subcolab.android.colab.ColabClient
import com.subcolab.android.model.AudiobookChapter
import com.subcolab.android.model.AudiobookEntry
import com.subcolab.android.model.AudiobookSyncMap
import com.subcolab.android.model.ColabLifecycleEvent
import com.subcolab.android.model.EbookDockTab
import com.subcolab.android.model.EbookFormat
import com.subcolab.android.model.EbookPdfViewMode
import com.subcolab.android.model.EbookSyncHelpers
import com.subcolab.android.model.EbookTheme
import com.subcolab.android.model.LibraryLayoutBackupCodec
import com.subcolab.android.model.LibraryPrefsState
import com.subcolab.android.model.PodcastVideoBadgeHelper
import com.subcolab.android.model.SyncMapEntry
import com.subcolab.android.model.TranscriptFontFamily
import com.subcolab.android.util.TempCacheSweeper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class V311DeviceFixesUnitTest {

    @Test
    fun colabUploadDirExtraction_createsSingleAndNestedDirsAndGatesT4AfterEncoding() {
        // Root-level file needs no mkdir
        assertEquals("", ColabClient.extractParentDirForUpload("part_0.opus"))
        assertFalse(ColabClient.shouldEnsureDirectory("part_0.opus"))

        // Single-level dir MUST trigger ensureDirectory (fixes Errno 2!)
        assertEquals("subcolab_abook_abc_123", ColabClient.extractParentDirForUpload("subcolab_abook_abc_123/part_0.opus"))
        assertTrue(ColabClient.shouldEnsureDirectory("subcolab_abook_abc_123/part_0.opus"))
        assertEquals("subcolab_abook_abc_123", ColabClient.extractParentDirForUpload("/subcolab_abook_abc_123/part_0.opus"))

        // Nested dir works too
        assertEquals("a/b/c", ColabClient.extractParentDirForUpload("a/b/c/part_2.m4a"))
        assertTrue(ColabClient.shouldEnsureDirectory("a/b/c/part_2.m4a"))

        // Always encode on phone BEFORE allocating T4 GPU
        assertFalse(EbookSyncHelpers.shouldAllocateT4BeforeEncoding())

        // Concise single-line lifecycle log formatting
        assertEquals(
            "T4_JOB_CANCELLED(user_cancel)",
            EbookSyncHelpers.formatColabLifecycleLog(ColabLifecycleEvent.T4_JOB_CANCELLED, "user_cancel"),
        )
        assertEquals(
            "SYNC_ENCODE_DONE (parts=4, 2.00MB)",
            EbookSyncHelpers.formatColabLifecycleLog(
                ColabLifecycleEvent.SYNC_ENCODE_DONE,
                EbookSyncHelpers.formatEncodeDoneDetail(4, 2L * 1024L * 1024L),
            ),
        )
        assertEquals("T4_MANUAL_CLOSE", EbookSyncHelpers.formatColabLifecycleLog(ColabLifecycleEvent.T4_MANUAL_CLOSE))
        assertEquals("T4_IDLE_DISCONNECTED", EbookSyncHelpers.formatColabLifecycleLog(ColabLifecycleEvent.T4_IDLE_DISCONNECTED))
    }

    @Test
    fun ebookThemesDockTabsResyncGuardAndLivePill_behaveCorrectly() {
        // Dock sub-tabs
        assertEquals(listOf(EbookDockTab.READ, EbookDockTab.STYLE, EbookDockTab.SYNC), EbookDockTab.entries)

        // Night Cream, brighter Soft Dark, and warm OLED Black
        assertEquals(0xFF241F1AL, EbookTheme.NIGHT_CREAM.backgroundArgb)
        assertEquals(0xFFE8D8BEL, EbookTheme.NIGHT_CREAM.textArgb)
        assertTrue(EbookTheme.NIGHT_CREAM.isDark)

        assertEquals(0xFF1B1E23L, EbookTheme.SOFT_DARK.backgroundArgb)
        assertEquals(0xFFE6E2D8L, EbookTheme.SOFT_DARK.textArgb)
        assertTrue(EbookTheme.SOFT_DARK.isDark)

        assertEquals(0xFF000000L, EbookTheme.OLED_BLACK.backgroundArgb)
        assertEquals(0xFFD8CFC0L, EbookTheme.OLED_BLACK.textArgb)
        assertTrue(EbookTheme.OLED_BLACK.isDark)

        // Re-sync prompt only when already synced
        assertFalse(EbookSyncHelpers.shouldPromptResync(null))
        assertFalse(EbookSyncHelpers.shouldPromptResync(""))
        assertTrue(EbookSyncHelpers.shouldPromptResync("/data/user/0/com.subcolab.android/files/audiobook_sync/b1_sync_map.json"))

        // Plain "Live" snap-back pill visibility
        assertFalse(EbookSyncHelpers.shouldShowLivePill(hasSyncEntries = false, activeItemIndex = 5, firstVisibleIndex = 0, lastVisibleIndex = 2))
        assertFalse(EbookSyncHelpers.shouldShowLivePill(hasSyncEntries = true, activeItemIndex = 2, firstVisibleIndex = 0, lastVisibleIndex = 5))
        assertTrue(EbookSyncHelpers.shouldShowLivePill(hasSyncEntries = true, activeItemIndex = 8, firstVisibleIndex = 0, lastVisibleIndex = 5))
        assertTrue(EbookSyncHelpers.shouldShowLivePill(hasSyncEntries = true, activeItemIndex = 1, firstVisibleIndex = 4, lastVisibleIndex = 9))
    }

    @Test
    fun snapshotBackupRoundTripAndMerge_preservesEbookThemesSpeedsAndSyncOffset() {
        val bookWithEbook = AudiobookEntry(
            id = "bk_v311",
            title = "Psycho-Cybernetics",
            author = "Maxwell Maltz",
            chapters = listOf(AudiobookChapter(id = "ch1", title = "Ch 1", uriString = "content://media/1", durationMs = 3_600_000L)),
            playbackSpeed = 1.5f,
            lastPlayedAtMs = 1_000L,
            ebookUriString = "content://com.android.externalstorage.documents/document/primary%3ABooks%2Fpc.epub",
            ebookFormat = EbookFormat.EPUB,
            ebookDisplayName = "pc.epub",
            ebookChapterIndex = 2,
            ebookPageIndex = 14,
            ebookScrollOffsetPx = 320,
            ebookTheme = EbookTheme.NIGHT_CREAM,
            ebookFontFamily = TranscriptFontFamily.SERIF,
            ebookFontSizeSp = 20,
            ebookPdfViewMode = EbookPdfViewMode.PAGE_FLIP,
            ebookAutoScrollSpeedPxPerSec = 58f,
            ebookAutoFlipSeconds = 25,
            syncMapPath = "/files/audiobook_sync/bk_v311_sync_map.json",
            syncOffsetMs = -2_000L,
            syncModeLabel = "CTC Aligned",
        )
        val backup = LibraryLayoutBackupCodec.buildBackup(
            prefs = LibraryPrefsState(audiobooks = listOf(bookWithEbook)),
            videoUploadDates = emptyMap(),
            appVersionName = "3.1.1",
        )
        val json = LibraryLayoutBackupCodec.encode(backup)
        val parsed = LibraryLayoutBackupCodec.parseValidated(json).getOrThrow()

        // Replace mode round-trip
        val replaced = LibraryLayoutBackupCodec.replaceWith(
            current = LibraryPrefsState(),
            backup = parsed,
        )
        val restored = replaced.audiobooks.firstOrNull { it.id == "bk_v311" }
        assertNotNull(restored)
        assertEquals(bookWithEbook.ebookUriString, restored!!.ebookUriString)
        assertEquals(EbookFormat.EPUB, restored.ebookFormat)
        assertEquals(2, restored.ebookChapterIndex)
        assertEquals(14, restored.ebookPageIndex)
        assertEquals(320, restored.ebookScrollOffsetPx)
        assertEquals(EbookTheme.NIGHT_CREAM, restored.ebookTheme)
        assertEquals(TranscriptFontFamily.SERIF, restored.ebookFontFamily)
        assertEquals(20, restored.ebookFontSizeSp)
        assertEquals(EbookPdfViewMode.PAGE_FLIP, restored.ebookPdfViewMode)
        assertEquals(58f, restored.ebookAutoScrollSpeedPxPerSec, 0.01f)
        assertEquals(25, restored.ebookAutoFlipSeconds)
        assertEquals(-2_000L, restored.syncOffsetMs)
        assertEquals(1.5f, restored.playbackSpeed, 0.01f)
        assertEquals(bookWithEbook.syncMapPath, restored.syncMapPath)

        // Merge mode preserves eBook & syncMap even when a newer entry lacks them
        val newerWithoutEbook = bookWithEbook.copy(
            lastPlayedAtMs = 5_000L,
            ebookUriString = null,
            ebookFormat = null,
            ebookDisplayName = null,
            syncMapPath = null,
            syncModeLabel = null,
        )
        val merged = LibraryLayoutBackupCodec.mergeInto(
            current = LibraryPrefsState(audiobooks = listOf(newerWithoutEbook)),
            backup = parsed,
        )
        val mergedBook = merged.audiobooks.first { it.id == "bk_v311" }
        assertEquals(bookWithEbook.ebookUriString, mergedBook.ebookUriString)
        assertEquals(bookWithEbook.syncMapPath, mergedBook.syncMapPath)
        assertEquals(-2_000L, mergedBook.syncOffsetMs)
    }

    @Test
    fun podcastTurboCueConversion_videoBadgeGuard_andOrphanCleanupSafety() {
        // SyncMap -> SubtitleCue conversion for offline Podcast transcripts
        val syncMap = AudiobookSyncMap(
            mode = AudiobookSyncMap.MODE_WHISPER_TURBO,
            entries = listOf(
                SyncMapEntry(id = "s0", text = "Welcome to the show.", startMs = 0L, endMs = 2_400L),
                SyncMapEntry(id = "s1", text = "   ", startMs = 2_400L, endMs = 3_000L), // blank skipped
                SyncMapEntry(id = "s2", text = "Today we discuss sleep.", startMs = 3_000L, endMs = 3_000L), // min duration clamped
            ),
        )
        val cues = EbookSyncHelpers.syncMapToSubtitleCues(syncMap)
        assertEquals(2, cues.size)
        assertEquals("Welcome to the show.", cues[0].text)
        assertEquals(3_300L, cues[1].endMs)

        // VIDEO badge guard: never blindly show VIDEO for audio-only containers
        assertFalse(PodcastVideoBadgeHelper.isActualVideoTrack(hasVideoTrack = false, isVideoFlag = true, videoResolution = 0, ext = "mp4"))
        assertTrue(PodcastVideoBadgeHelper.isActualVideoTrack(hasVideoTrack = true, isVideoFlag = false, videoResolution = 0, ext = "mp4"))
        assertFalse(PodcastVideoBadgeHelper.isActualVideoTrack(hasVideoTrack = null, isVideoFlag = true, videoResolution = 0, mimeType = "audio/mp4", ext = "m4a"))
        assertTrue(PodcastVideoBadgeHelper.isActualVideoTrack(hasVideoTrack = null, isVideoFlag = false, videoResolution = 720, ext = "mp4"))

        // Safe orphan shared_media audit: never deletes protected or sole copies
        val tmpDir = createTempDirectory("subcolab_orphan_test").toFile()
        try {
            val activeFile = File(tmpDir, "active.m4a").apply { writeText("active") }
            val soleCopy = File(tmpDir, "sole.m4a").apply { writeText("sole") }
            val verifiedDup = File(tmpDir, "dup.m4a").apply { writeText("duplicate") }

            val res = TempCacheSweeper.auditAndCleanOrphanSharedMediaCopies(
                sharedMediaDir = tmpDir,
                protectedAbsolutePaths = setOf(activeFile.absolutePath),
                hasExternalOriginal = { f -> f.name == "dup.m4a" },
            )
            assertEquals(3, res.scannedFiles)
            assertEquals(1, res.protectedFiles)
            assertEquals(1, res.soleCopiesKept)
            assertEquals(1, res.deletedOrphans)
            assertTrue(activeFile.exists())
            assertTrue(soleCopy.exists())
            assertFalse(verifiedDup.exists())
        } finally {
            tmpDir.deleteRecursively()
        }
    }
}
