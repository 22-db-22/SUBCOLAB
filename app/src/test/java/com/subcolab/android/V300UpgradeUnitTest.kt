package com.subcolab.android

import com.subcolab.android.media.AudiobookChapterParser
import com.subcolab.android.model.AudiobookChapter
import com.subcolab.android.model.AudiobookEngineHelpers
import com.subcolab.android.model.AudiobookEntry
import com.subcolab.android.model.AudiobookFilterMode
import com.subcolab.android.model.AudiobookSettingsState
import com.subcolab.android.model.AudiobookSortMode
import com.subcolab.android.model.AudiobookStatsState
import com.subcolab.android.model.AudiobookStatus
import com.subcolab.android.model.ColdLaunchStateResolver
import com.subcolab.android.model.ColdLaunchUiState
import com.subcolab.android.model.DownloadDestinationRouter
import com.subcolab.android.model.ItemStatePurgeHelper
import com.subcolab.android.model.LibraryLayoutBackupCodec
import com.subcolab.android.model.LibraryPrefsState
import com.subcolab.android.model.ListeningHistoryEntry
import com.subcolab.android.model.ListeningHistoryReason
import com.subcolab.android.model.MainTab
import com.subcolab.android.model.MainTabLayout
import com.subcolab.android.model.MediaDownloadDestination
import com.subcolab.android.model.MoveDestinationResolver
import com.subcolab.android.model.MoveDestinationTab
import com.subcolab.android.model.MoveItemKind
import com.subcolab.android.model.PlaybackSpeedOptions
import com.subcolab.android.model.SleepTimerPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.charset.StandardCharsets

class V300UpgradeUnitTest {

    private fun sampleBooks(): List<AudiobookEntry> = listOf(
        AudiobookEntry(
            id = "b_beta",
            title = "Beta Story",
            author = "Zoe",
            chapters = listOf(
                AudiobookChapter("c1", "Ch 1", "content://b/1", durationMs = 600_000L),
                AudiobookChapter("c2", "Ch 2", "content://b/2", durationMs = 600_000L),
            ),
            currentChapterIndex = 1,
            currentPositionMs = 300_000L, // 900k / 1200k = 75%
            playbackSpeed = 1.5f,
            totalDurationMs = 1_200_000L,
            lastPlayedAtMs = 2_000L,
            addedAtMs = 100L,
        ),
        AudiobookEntry(
            id = "b_alpha",
            title = "Alpha History",
            author = "Aaron",
            chapters = listOf(AudiobookChapter("a1", "Part 1", "content://a/1", durationMs = 1_800_000L)),
            currentPositionMs = 0L,
            completed = false,
            playbackSpeed = 1.0f,
            totalDurationMs = 1_800_000L,
            lastPlayedAtMs = 0L,
            addedAtMs = 300L,
        ),
        AudiobookEntry(
            id = "b_gamma",
            title = "Gamma Guide",
            author = "Maya",
            chapters = listOf(AudiobookChapter("g1", "Intro", "content://g/1", durationMs = 300_000L)),
            currentPositionMs = 300_000L,
            completed = true,
            playbackSpeed = 1.25f,
            totalDurationMs = 300_000L,
            lastPlayedAtMs = 5_000L,
            addedAtMs = 200L,
        ),
    )

    @Test
    fun tabOrderPlacesAudiobooksBeforePodcastsAndRenamesAudioUiLabelToMusic() {
        val base = MainTabLayout.computeVisibleTabs(hasCancelledOrError = false, showFfmpegTab = false)
        assertEquals(
            listOf(MainTab.GENERAL, MainTab.VIDEOS, MainTab.AUDIOBOOKS, MainTab.PODCASTS, MainTab.AUDIO),
            base,
        )
        assertEquals("Music", MoveDestinationTab.AUDIO.label)
        assertEquals("Music", MediaDownloadDestination.AUDIO.label)
        assertEquals("Audiobooks", MoveDestinationTab.AUDIOBOOKS.label)
        assertEquals("Audiobooks", MediaDownloadDestination.AUDIOBOOKS.label)
        // Legacy "AUDIO" saved tab name still restores safely to MainTab.AUDIO.
        assertEquals(MainTab.AUDIO, ColdLaunchStateResolver.restoreTopTab("AUDIO"))
        assertEquals(MainTab.AUDIOBOOKS, ColdLaunchStateResolver.restoreTopTab("AUDIOBOOKS"))
        assertEquals(MainTab.GENERAL, ColdLaunchStateResolver.restoreTopTab("UNKNOWN_FUTURE_TAB"))
        assertEquals(
            listOf(MediaDownloadDestination.AUDIO, MediaDownloadDestination.PODCASTS, MediaDownloadDestination.AUDIOBOOKS),
            DownloadDestinationRouter.validDestinationsForAudio(),
        )
        assertEquals(
            listOf(MoveDestinationTab.AUDIO, MoveDestinationTab.PODCASTS, MoveDestinationTab.AUDIOBOOKS),
            MoveDestinationResolver.validTabsFor(MoveItemKind.AUDIOBOOK),
        )
    }

    @Test
    fun audiobooksAllEightSortModesFiltersAndDualProgressWorkAccurately() {
        val books = sampleBooks()

        assertEquals(listOf("b_gamma", "b_beta", "b_alpha"), AudiobookEngineHelpers.sortBooks(books, AudiobookSortMode.LAST_LISTENED).map { it.id })
        assertEquals(listOf("b_alpha", "b_beta", "b_gamma"), AudiobookEngineHelpers.sortBooks(books, AudiobookSortMode.TITLE_ASC).map { it.id })
        assertEquals(listOf("b_alpha", "b_gamma", "b_beta"), AudiobookEngineHelpers.sortBooks(books, AudiobookSortMode.AUTHOR_ASC).map { it.id })
        assertEquals(listOf("b_alpha", "b_beta", "b_gamma"), AudiobookEngineHelpers.sortBooks(books, AudiobookSortMode.DURATION_DESC).map { it.id })
        assertEquals(listOf("b_gamma", "b_beta", "b_alpha"), AudiobookEngineHelpers.sortBooks(books, AudiobookSortMode.DURATION_ASC).map { it.id })
        assertEquals(listOf("b_beta", "b_alpha", "b_gamma"), AudiobookEngineHelpers.sortBooks(books, AudiobookSortMode.TIME_REMAINING).map { it.id })
        assertEquals(listOf("b_alpha", "b_gamma", "b_beta"), AudiobookEngineHelpers.sortBooks(books, AudiobookSortMode.DATE_ADDED).map { it.id })
        assertEquals(listOf("b_gamma", "b_beta", "b_alpha"), AudiobookEngineHelpers.sortBooks(books, AudiobookSortMode.PROGRESS_DESC).map { it.id })

        assertEquals(3, AudiobookEngineHelpers.filterBooks(books, AudiobookFilterMode.ALL).size)
        assertEquals(listOf("b_beta"), AudiobookEngineHelpers.filterBooks(books, AudiobookFilterMode.IN_PROGRESS).map { it.id })
        assertEquals(listOf("b_alpha"), AudiobookEngineHelpers.filterBooks(books, AudiobookFilterMode.NOT_STARTED).map { it.id })
        assertEquals(listOf("b_gamma"), AudiobookEngineHelpers.filterBooks(books, AudiobookFilterMode.COMPLETED).map { it.id })
        assertEquals(listOf("b_beta"), AudiobookEngineHelpers.filterBooks(books, AudiobookFilterMode.ALL, "zoe").map { it.id })

        assertEquals("b_beta", AudiobookEngineHelpers.findContinueListeningBook(books)?.id)
        assertEquals(AudiobookStatus.IN_PROGRESS, books[0].status)

        val snap = AudiobookEngineHelpers.computeDualProgress(books[0], liveChapterIndex = 1, livePositionMs = 300_000L)
        assertEquals(0.5f, snap.chapterProgressFraction, 0.001f)
        assertEquals(0.75f, snap.bookProgressFraction, 0.001f)
        assertEquals(900_000L, snap.elapsedBookMs)
        assertEquals(300_000L, snap.remainingBookMs)
    }

    @Test
    fun sleepTimerFadeCurveHistoryCap15AutoRewindAndSpeedPickerOptions() {
        // Direct 7-speed picker matches exact spec
        assertEquals(listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f), PlaybackSpeedOptions.ALL)
        assertEquals(SleepTimerPreset.END_OF_CHAPTER.durationMs, -1L)

        // Smooth 6s quadratic fade-out
        assertEquals(1f, AudiobookEngineHelpers.computeSleepFadeVolume(6_000L), 0.001f)
        assertEquals(0.25f, AudiobookEngineHelpers.computeSleepFadeVolume(3_000L), 0.001f)
        assertEquals(0f, AudiobookEngineHelpers.computeSleepFadeVolume(0L), 0.001f)

        // Listening history strictly capped at 15
        var hist = emptyList<ListeningHistoryEntry>()
        for (i in 1..22) {
            hist = AudiobookEngineHelpers.appendHistoryCapped(
                hist,
                ListeningHistoryEntry(timestampMs = i * 10_000L, chapterIndex = 0, recordedAtMs = i.toLong(), reason = ListeningHistoryReason.SEEK),
            )
        }
        assertEquals(15, hist.size)
        assertEquals(80_000L, hist.first().timestampMs)
        assertEquals(220_000L, hist.last().timestampMs)

        val (undone, remaining) = AudiobookEngineHelpers.popLastUndoTarget(hist)
        assertEquals(220_000L, undone?.timestampMs)
        assertEquals(14, remaining.size)

        // Auto-rewind clamps >= 0
        assertEquals(0L, AudiobookEngineHelpers.applyAutoRewind(3_000L, 10))
        assertEquals(25_000L, AudiobookEngineHelpers.applyAutoRewind(30_000L, 5))
    }

    @Test
    fun deletePurgeAndV2ToV3SnapshotBackupCompatibility() {
        val book = sampleBooks().first()
        val prefs = LibraryPrefsState(
            audiobooks = listOf(book),
            audiobookSettings = AudiobookSettingsState(autoRewindSec = 10, volumeBoostEnabled = true, oledPlayerEnabled = true),
            audiobookStats = AudiobookStatsState(totalListenedMs = 7_200_000L, completedBookCount = 2),
            coldLaunchState = ColdLaunchUiState(lastTabName = MainTab.AUDIOBOOKS.name, lastMediaItemKey = "abook:${book.id}:c1"),
        )

        // v3 backup round-trip preserves audiobooks, settings, and stats
        val backupV3 = LibraryLayoutBackupCodec.buildBackup(
            prefs = prefs,
            videoUploadDates = emptyMap(),
            appVersionName = "3.0.0",
        )
        val encoded = LibraryLayoutBackupCodec.encode(backupV3)
        val decoded = LibraryLayoutBackupCodec.parseValidated(encoded).getOrThrow()
        assertEquals(3, decoded.schemaVersion)
        val replaced = LibraryLayoutBackupCodec.replaceWith(LibraryPrefsState(), decoded)
        assertEquals(1, replaced.audiobooks.size)
        assertEquals(1.5f, replaced.audiobooks.first().playbackSpeed, 0.001f)
        assertEquals(10, replaced.audiobookSettings.autoRewindSec)
        assertTrue(replaced.audiobookSettings.volumeBoostEnabled)
        assertTrue(replaced.audiobookSettings.oledPlayerEnabled)
        assertEquals(7_200_000L, replaced.audiobookStats.totalListenedMs)

        // Importing older v2 backup preserves existing v3 audiobooks
        val v2Json = """{"schemaVersion":2,"appVersionName":"2.0.1","videoFolders":[],"podcastFolders":[]}"""
        val v2Parsed = LibraryLayoutBackupCodec.parseValidated(v2Json).getOrThrow()
        val kept = LibraryLayoutBackupCodec.replaceWith(prefs, v2Parsed)
        assertEquals(1, kept.audiobooks.size)

        // Purge clears audiobook & active cold-launch pointer
        val purged = ItemStatePurgeHelper.purgeFromLibraryPrefs(
            prefs = prefs,
            targetIds = setOf(book.id, "abook:${book.id}"),
            targetMatchKeys = book.matchKeys,
        )
        assertTrue(purged.audiobooks.isEmpty())
        assertNull(purged.coldLaunchState.lastMediaItemKey)
    }

    @Test
    fun neroChplParserExtractsEmbeddedChaptersSafely() {
        val baos = ByteArrayOutputStream()
        val dos = DataOutputStream(baos)
        dos.writeByte(1) // version 1 (with 4-byte reserved field)
        dos.writeByte(0); dos.writeByte(0); dos.writeByte(0) // flags
        dos.writeInt(0) // reserved
        dos.writeByte(2) // 2 chapters

        val ch1Title = "Opening".toByteArray(StandardCharsets.UTF_8)
        dos.writeLong(0L)
        dos.writeByte(ch1Title.size)
        dos.write(ch1Title)

        val ch2Title = "Chapter Two".toByteArray(StandardCharsets.UTF_8)
        dos.writeLong(600_000L * 10_000L) // 10 minutes in 100ns units
        dos.writeByte(ch2Title.size)
        dos.write(ch2Title)
        dos.flush()

        val parsed = AudiobookChapterParser.decodeNeroChplBox(
            chplPayload = baos.toByteArray(),
            uriString = "content://book.m4b",
            filePath = null,
            totalDurationMs = 1_500_000L,
            fileSizeBytes = 1024L,
        )
        assertEquals(2, parsed.size)
        assertEquals("Opening", parsed[0].title)
        assertEquals(0L, parsed[0].startOffsetMs)
        assertEquals(600_000L, parsed[0].durationMs)
        assertEquals("Chapter Two", parsed[1].title)
        assertEquals(600_000L, parsed[1].startOffsetMs)
        assertEquals(900_000L, parsed[1].durationMs)
        assertNotNull(AudiobookEngineHelpers.computeDominantTintArgb(intArrayOf(0xFF8B4513.toInt())))
    }
}
