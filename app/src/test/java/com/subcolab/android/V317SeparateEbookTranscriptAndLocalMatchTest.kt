package com.subcolab.android

import com.subcolab.android.model.AudiobookChapter
import com.subcolab.android.model.AudiobookEntry
import com.subcolab.android.model.AudiobookSyncMap
import com.subcolab.android.model.EbookFormat
import com.subcolab.android.model.EbookSentenceItem
import com.subcolab.android.model.EbookSyncHelpers
import com.subcolab.android.model.LiveTabBehavior
import com.subcolab.android.model.LocalTranscriptMatcher
import com.subcolab.android.model.SyncMapEntry
import com.subcolab.android.model.SyncReaderMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class V317SeparateEbookTranscriptAndLocalMatchTest {

    @Test
    fun legacyWhisperSyncMapMigratesLosslesslyToTranscriptOnlyAndIsIdempotent() {
        val tempDir = Files.createTempDirectory("subcolab_v317_mig_").toFile()
        try {
            val bookId = "psycho_cybernetics_01"
            val entries = (0 until 7_072).map { idx ->
                SyncMapEntry(
                    id = "w_$idx",
                    chapterIndex = 0,
                    sentenceIndex = idx,
                    text = "Sentence number $idx from the audiobook transcript.",
                    pageIndex = null,
                    bbox = null,
                    startMs = idx * 6_000L,
                    endMs = idx * 6_000L + 5_500L,
                    confidence = 0.91f,
                )
            }
            val legacyMap = AudiobookSyncMap(
                version = 1,
                mode = AudiobookSyncMap.MODE_WHISPER_TURBO,
                isTranscriptOnly = false, // legacy v3.1.5 file did not set this flag explicitly
                firstMatchedAudioMs = 0L,
                lastMatchedAudioMs = entries.last().endMs,
                firstMatchedRef = "w_0",
                entries = entries,
            )
            val legacyFile = File(tempDir, EbookSyncHelpers.syncMapFileNameForBook(bookId))
            EbookSyncHelpers.writeSyncMapAtomically(legacyFile, legacyMap)

            val firstRun = EbookSyncHelpers.migrateLegacySyncMapFiles(tempDir, bookId, legacyFile.absolutePath)
            assertTrue(firstRun.migratedFromLegacy)
            assertEquals("transcript", firstRun.migratedKind)
            assertEquals(7_072, firstRun.migratedEntryCount)
            assertNotNull(firstRun.transcriptFile)
            assertNull(firstRun.ebookSyncFile)
            assertTrue("Legacy file must remain intact", legacyFile.isFile)

            val parsedTranscript = EbookSyncHelpers.parseSyncMapJson(firstRun.transcriptFile!!.readText(Charsets.UTF_8)).getOrThrow()
            assertEquals(7_072, parsedTranscript.entries.size)
            assertTrue(parsedTranscript.isTranscriptOnly)
            assertEquals("Sentence number 7071 from the audiobook transcript.", parsedTranscript.entries.last().text)

            // Repeated migration must be a no-op and never overwrite transcript.json.
            val secondRun = EbookSyncHelpers.migrateLegacySyncMapFiles(tempDir, bookId, legacyFile.absolutePath)
            assertFalse(secondRun.migratedFromLegacy)
            assertNotNull(secondRun.transcriptFile)
            assertNull(secondRun.ebookSyncFile)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun legacyCtcSyncMapDoesNotOverwriteExistingTranscriptFile() {
        val tempDir = Files.createTempDirectory("subcolab_v317_ctc_mig_").toFile()
        try {
            val bookId = "dual_file_book"
            val existingTranscript = File(tempDir, EbookSyncHelpers.transcriptFileNameForBook(bookId))
            val transcriptMap = AudiobookSyncMap(
                mode = AudiobookSyncMap.MODE_WHISPER_TURBO,
                isTranscriptOnly = true,
                entries = listOf(SyncMapEntry(id = "w_0", sentenceIndex = 0, text = "Existing whisper line", startMs = 0L, endMs = 2_000L)),
            )
            EbookSyncHelpers.writeSyncMapAtomically(existingTranscript, transcriptMap)

            val legacyCtc = File(tempDir, EbookSyncHelpers.syncMapFileNameForBook(bookId))
            val ctcMap = AudiobookSyncMap(
                mode = AudiobookSyncMap.MODE_CTC_ALIGNMENT,
                isTranscriptOnly = false,
                entries = listOf(SyncMapEntry(id = "c1_s0", chapterIndex = 1, sentenceIndex = 0, text = "Chapter one sentence", startMs = 15_000L, endMs = 18_000L)),
            )
            EbookSyncHelpers.writeSyncMapAtomically(legacyCtc, ctcMap)

            val res = EbookSyncHelpers.migrateLegacySyncMapFiles(tempDir, bookId, legacyCtc.absolutePath)
            assertTrue(res.migratedFromLegacy)
            assertEquals("ebook_sync", res.migratedKind)
            assertNotNull(res.ebookSyncFile)
            assertNotNull(res.transcriptFile)

            val stillTranscript = EbookSyncHelpers.parseSyncMapJson(existingTranscript.readText(Charsets.UTF_8)).getOrThrow()
            assertEquals("Existing whisper line", stillTranscript.entries.single().text)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun separateLiveBehaviorNeverJumpsFromEbookToTranscript() {
        assertEquals("Transcript", SyncReaderMode.TRANSCRIPT.label)
        assertEquals("eBook", SyncReaderMode.EBOOK.label)

        // When eBook tab is active and ebook_sync.json is missing, show hint even if Transcript exists!
        assertEquals(
            LiveTabBehavior.SHOW_EBOOK_NOT_SYNCED_HINT,
            EbookSyncHelpers.resolveLiveActionForTab(
                activeTab = SyncReaderMode.EBOOK,
                hasEbookSyncEntries = false,
                hasTranscriptEntries = true,
            ),
        )
        assertEquals(
            LiveTabBehavior.SCROLL_ACTIVE,
            EbookSyncHelpers.resolveLiveActionForTab(
                activeTab = SyncReaderMode.EBOOK,
                hasEbookSyncEntries = true,
                hasTranscriptEntries = false,
            ),
        )
        assertEquals(
            LiveTabBehavior.SCROLL_ACTIVE,
            EbookSyncHelpers.resolveLiveActionForTab(
                activeTab = SyncReaderMode.TRANSCRIPT,
                hasEbookSyncEntries = false,
                hasTranscriptEntries = true,
            ),
        )
        assertEquals(
            LiveTabBehavior.NONE,
            EbookSyncHelpers.resolveLiveActionForTab(
                activeTab = SyncReaderMode.TRANSCRIPT,
                hasEbookSyncEntries = true,
                hasTranscriptEntries = false,
            ),
        )
    }

    @Test
    fun localTranscriptMatcherSkipsForewordAndMatchesMultiChapterEbook() {
        val ebookSentences = listOf(
            // Extra front-matter absent from audiobook recording
            EbookSentenceItem(sentenceIndex = 0, chapterIndex = 0, text = "Copyright 1960 by Prentice Hall Incorporated."),
            EbookSentenceItem(sentenceIndex = 1, chapterIndex = 0, text = "All rights reserved including the right of reproduction in whole or in part."),
            EbookSentenceItem(sentenceIndex = 2, chapterIndex = 0, text = "Foreword to the expanded edition written in New York City."),
            // Real chapter 1 text matching Whisper transcript
            EbookSentenceItem(sentenceIndex = 0, chapterIndex = 1, text = "Discovering the self image is the secret key to a better life."),
            EbookSentenceItem(sentenceIndex = 1, chapterIndex = 1, text = "Every human being carries an inner blueprint of who they believe they are."),
            EbookSentenceItem(sentenceIndex = 2, chapterIndex = 1, text = "Change that mental picture and your daily habits begin to shift automatically."),
            // Real chapter 2 text
            EbookSentenceItem(sentenceIndex = 0, chapterIndex = 2, text = "Awakening the automatic success mechanism within your own creative mind."),
            // Closing print credits absent from audio
            EbookSentenceItem(sentenceIndex = 1, chapterIndex = 2, text = "Typeset in Baskerville and printed on acid free archival paper."),
        )

        val transcript = AudiobookSyncMap(
            mode = AudiobookSyncMap.MODE_WHISPER_TURBO,
            isTranscriptOnly = true,
            entries = listOf(
                SyncMapEntry(id = "w_0", sentenceIndex = 0, text = "Welcome to this unabridged audio recording.", startMs = 0L, endMs = 3_000L),
                SyncMapEntry(id = "w_1", sentenceIndex = 1, text = "Discovering the self image is the secret key to a better life", startMs = 4_000L, endMs = 9_000L),
                SyncMapEntry(id = "w_2", sentenceIndex = 2, text = "Every human being carries an inner blueprint of who they believe they are.", startMs = 9_500L, endMs = 15_000L),
                SyncMapEntry(id = "w_3", sentenceIndex = 3, text = "Change that mental picture and your daily habits begin to shift automatically.", startMs = 15_500L, endMs = 21_000L),
                SyncMapEntry(id = "w_4", sentenceIndex = 4, text = "Chapter two. Awakening the automatic success mechanism within your own creative mind.", startMs = 22_000L, endMs = 28_000L),
            ),
        )

        val result = LocalTranscriptMatcher.matchTranscriptToEbook(ebookSentences, transcript)
        assertEquals(AudiobookSyncMap.MODE_LOCAL_MATCH, result.syncMap.mode)
        assertFalse(result.syncMap.isTranscriptOnly)
        assertEquals(8, result.stats.totalEbookSentences)
        assertEquals(4, result.stats.matchedSentences)
        assertEquals(3, result.stats.skippedLeadingSentences)

        val ids = result.syncMap.entries.map { it.id }
        assertEquals(listOf("c1_s0", "c1_s1", "c1_s2", "c2_s0"), ids)
        // Monotonic timestamps after skipping intro
        assertTrue(result.syncMap.entries.first().startMs >= 4_000L)
        assertTrue(result.syncMap.entries.zipWithNext().all { (a, b) -> b.startMs >= a.startMs })
    }

    @Test
    fun localTranscriptMatcherHandlesEmptyAndNoOverlapSafely() {
        val emptyRes = LocalTranscriptMatcher.matchTranscriptToEbook(emptyList(), AudiobookSyncMap())
        assertEquals(0, emptyRes.stats.matchedSentences)

        val noOverlap = LocalTranscriptMatcher.matchTranscriptToEbook(
            ebookSentences = listOf(EbookSentenceItem(0, 0, "Completely unrelated botanical glossary entry about ferns.")),
            transcriptMap = AudiobookSyncMap(
                mode = AudiobookSyncMap.MODE_WHISPER_TURBO,
                isTranscriptOnly = true,
                entries = listOf(SyncMapEntry(id = "w_0", text = "Astronauts launched the orbital telescope above the stratosphere.", startMs = 0L, endMs = 4_000L)),
            ),
        )
        assertEquals(0, noOverlap.stats.matchedSentences)
        assertTrue(noOverlap.syncMap.entries.isEmpty())
    }

    @Test
    fun ctcStatusParsingAndBadgesAndClearEbookPreserveTranscript() {
        val p1 = EbookSyncHelpers.parseCtcStatusLine("@@SUBCOLAB_CTC_STATUS@@ status=failed reason=SCANNED_PDF")
        assertNotNull(p1)
        assertEquals("failed", p1!!.status)
        assertEquals("SCANNED_PDF", p1.reason)

        val p2 = EbookSyncHelpers.parseCtcStatusLine("CTC_REASON=TORCHAUDIO_NO_FORCED_ALIGN: module has no attribute forced_align")
        assertNotNull(p2)
        assertEquals("failed", p2!!.status)
        assertTrue(p2.reason.startsWith("TORCHAUDIO_NO_FORCED_ALIGN"))

        val p3 = EbookSyncHelpers.parseCtcStatusLine("@@SUBCOLAB_CTC_STATUS@@ status=failed reason=LOW_CONFIDENCE: aligned 1/40")
        assertNotNull(p3)
        assertTrue(p3!!.reason.startsWith("LOW_CONFIDENCE"))

        val doneLog = EbookSyncHelpers.formatT4AlignDoneLog("ctc_failed", "failed", "TORCHAUDIO_NO_FORCED_ALIGN", 0)
        assertTrue(doneLog.contains("T4_ALIGN_DONE"))
        assertTrue(doneLog.contains("ctc_status=failed"))
        assertTrue(doneLog.contains("reason=TORCHAUDIO_NO_FORCED_ALIGN"))
        assertTrue(doneLog.contains("entries=0"))

        assertTrue(EbookSyncHelpers.shouldForwardWorkerLineToLog("@@SUBCOLAB_CTC_STATUS@@ status=failed reason=LOW_CONFIDENCE"))
        assertTrue(EbookSyncHelpers.shouldForwardWorkerLineToLog("CTC_REASON=SCANNED_PDF"))

        assertEquals("Not synced", EbookSyncHelpers.formatEbookSyncBadge(null))
        assertEquals("None", EbookSyncHelpers.formatTranscriptBadge(null))
        assertEquals(
            "Synced (50%)",
            EbookSyncHelpers.formatEbookSyncBadge(
                AudiobookSyncMap(
                    mode = AudiobookSyncMap.MODE_LOCAL_MATCH,
                    totalEbookSentences = 4,
                    entries = listOf(SyncMapEntry(id = "c0_s0"), SyncMapEntry(id = "c0_s1")),
                ),
            ),
        )
        assertEquals(
            "Ready (2 lines)",
            EbookSyncHelpers.formatTranscriptBadge(
                AudiobookSyncMap(
                    mode = AudiobookSyncMap.MODE_WHISPER_TURBO,
                    isTranscriptOnly = true,
                    entries = listOf(SyncMapEntry(id = "w_0"), SyncMapEntry(id = "w_1")),
                ),
            ),
        )

        val book = AudiobookEntry(
            id = "b1",
            title = "Test",
            chapters = listOf(AudiobookChapter(id = "c0", title = "Ch 1", uriString = "content://a")),
            ebookUriString = "content://book.epub",
            ebookFormat = EbookFormat.EPUB,
            ebookDisplayName = "book.epub",
            ebookSyncPath = "/files/b1_ebook_sync.json",
            ebookSyncModeLabel = "Local Match (0 GPU)",
            transcriptPath = "/files/b1_transcript.json",
            transcriptModeLabel = "Whisper Turbo",
        )
        val cleared = book.clearEbookAndSyncState()
        assertNull(cleared.ebookUriString)
        assertNull(cleared.ebookSyncPath)
        assertNull(cleared.ebookSyncModeLabel)
        assertEquals("/files/b1_transcript.json", cleared.transcriptPath)
        assertEquals("Whisper Turbo", cleared.transcriptModeLabel)
    }
}
