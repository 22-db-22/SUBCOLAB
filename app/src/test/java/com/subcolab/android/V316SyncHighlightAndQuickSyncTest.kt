package com.subcolab.android

import com.subcolab.android.model.ActiveSyncResolution
import com.subcolab.android.model.AudiobookSyncMap
import com.subcolab.android.model.EbookSentenceItem
import com.subcolab.android.model.EbookSyncHelpers
import com.subcolab.android.model.SyncMapEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class V316SyncHighlightAndQuickSyncTest {

    private fun resolveWorkerScript(): File {
        val candidates = listOf(
            File("src/main/assets/audiobook_sync_worker.py"),
            File("app/src/main/assets/audiobook_sync_worker.py"),
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("Could not locate audiobook_sync_worker.py from ${File(".").absolutePath}")
    }

    @Test
    fun resolveRenderedListIndexHandlesHeadersChaptersAndBoundsSafely() {
        val ch2Sentences = listOf(
            EbookSentenceItem(sentenceIndex = 0, chapterIndex = 2, text = "Opening line."),
            EbookSentenceItem(sentenceIndex = 1, chapterIndex = 2, text = "Second line."),
            EbookSentenceItem(sentenceIndex = 2, chapterIndex = 2, text = "Third line."),
        )

        val linkedMatch = SyncMapEntry(id = "c2_s1", chapterIndex = 2, sentenceIndex = 1, text = "Second line.", startMs = 5_000L, endMs = 8_000L)
        assertEquals(2, EbookSyncHelpers.resolveRenderedListIndex(ch2Sentences, linkedMatch, isTranscriptOnly = false, headerCount = 1))
        assertEquals(1, EbookSyncHelpers.resolveRenderedListIndex(ch2Sentences, linkedMatch, isTranscriptOnly = false, headerCount = 0))

        // Different chapter must return null in EPUB-linked mode and trigger auto-switch.
        val otherChapter = SyncMapEntry(id = "c5_s0", chapterIndex = 5, sentenceIndex = 0, text = "Later chapter.", startMs = 50_000L, endMs = 53_000L)
        assertNull(EbookSyncHelpers.resolveRenderedListIndex(ch2Sentences, otherChapter, isTranscriptOnly = false, headerCount = 1))
        assertEquals(5, EbookSyncHelpers.shouldAutoSwitchChapter(currentChapterIndex = 2, activeEntry = otherChapter, isTranscriptOnly = false))
        assertNull(EbookSyncHelpers.shouldAutoSwitchChapter(currentChapterIndex = 2, activeEntry = otherChapter, isTranscriptOnly = true))

        // Transcript-only list with 1 header resolves cleanly and never exceeds bounds.
        val transcriptItems = (0 until 10).map {
            EbookSentenceItem(sentenceIndex = it, chapterIndex = 0, text = "Segment $it")
        }
        val midSeg = SyncMapEntry(id = "w_7", chapterIndex = 0, sentenceIndex = 7, text = "Segment 7", startMs = 21_000L, endMs = 24_000L)
        assertEquals(8, EbookSyncHelpers.resolveRenderedListIndex(transcriptItems, midSeg, isTranscriptOnly = true, headerCount = 1))

        val outOfRange = SyncMapEntry(id = "w_9999", chapterIndex = 0, sentenceIndex = 9999, text = "Too high", startMs = 1_000L, endMs = 2_000L)
        assertNull(EbookSyncHelpers.resolveRenderedListIndex(transcriptItems, outOfRange, isTranscriptOnly = true, headerCount = 1))
        assertNull(EbookSyncHelpers.resolveRenderedListIndex(emptyList(), midSeg, isTranscriptOnly = true, headerCount = 1))
    }

    @Test
    fun legacy7072EntryWhisperTurboSyncMapHighlightsImmediatelyWithoutWiping() {
        val sb = StringBuilder(512_000)
        sb.append("""{"version":1,"mode":"whisper_turbo","firstMatchedAudioMs":0,"lastMatchedAudioMs":42432000,"firstMatchedRef":"w_0","scannedPdfFallback":false,"entries":[""")
        for (i in 0 until 7_072) {
            if (i > 0) sb.append(',')
            val start = i * 6_000L
            val end = start + 5_500L
            sb.append("""{"id":"w_$i","chapterIndex":0,"sentenceIndex":$i,"text":"Line $i","startMs":$start,"endMs":$end,"confidence":0.92}""")
        }
        sb.append("]}")

        val parsed = EbookSyncHelpers.parseSyncMapJson(sb.toString()).getOrThrow()
        assertEquals(7_072, parsed.entries.size)
        assertEquals(AudiobookSyncMap.MODE_WHISPER_TURBO, parsed.mode)
        assertTrue("Legacy v3.1.5 w_0..w_7071 map must be detected as transcript-only", parsed.isEffectivelyTranscriptOnly)

        val (byChSent, bySent) = EbookSyncHelpers.buildSyncMapLookupIndex(parsed)
        assertEquals("w_4000", byChSent[0 to 4000]?.id)
        assertEquals("w_7071", bySent[7071]?.id)

        val targetPos = 4_000L * 6_000L + 1_500L
        val resolved = EbookSyncHelpers.resolveActiveSyncEntry(parsed, targetPos, syncOffsetMs = 0L)
        assertTrue(resolved is ActiveSyncResolution.Matched)
        val matched = (resolved as ActiveSyncResolution.Matched).entry
        assertEquals("w_4000", matched.id)

        val rendered = parsed.entries.map {
            EbookSentenceItem(sentenceIndex = it.sentenceIndex, chapterIndex = it.chapterIndex, text = it.text)
        }
        val listIdx = EbookSyncHelpers.resolveRenderedListIndex(rendered, matched, isTranscriptOnly = true, headerCount = 1)
        assertEquals(4_001, listIdx)
    }

    @Test
    fun epubLinkedMmsFaSyncMapIsNotMarkedTranscriptOnly() {
        val mmsJson = """
            {
              "version": 1,
              "mode": "ctc_alignment",
              "isTranscriptOnly": false,
              "firstMatchedAudioMs": 12000,
              "lastMatchedAudioMs": 45000,
              "firstMatchedRef": "c1_s0",
              "entries": [
                {"id": "c1_s0", "chapterIndex": 1, "sentenceIndex": 0, "text": "Hello world.", "startMs": 12000, "endMs": 14000, "confidence": 0.94},
                {"id": "c2_s0", "chapterIndex": 2, "sentenceIndex": 0, "text": "Next chapter.", "startMs": 42000, "endMs": 45000, "confidence": 0.91}
              ]
            }
        """.trimIndent()
        val parsed = EbookSyncHelpers.parseSyncMapJson(mmsJson).getOrThrow()
        assertFalse(parsed.isEffectivelyTranscriptOnly)

        val info = EbookSyncHelpers.formatSyncInfoSummary(parsed, totalEbookSentences = 4)
        assertTrue(info.contains("MMS_FA"))
        assertTrue(info.contains("2 entries"))
        assertTrue(info.contains("50%"))
        assertTrue(info.contains("0:12"))

        val summary = EbookSyncHelpers.formatSyncDiagnosticSummary(parsed, ebookSentences = 4)
        assertTrue(summary.startsWith("SYNC_SUMMARY mode=ctc_alignment isTranscriptOnly=false entries=2"))
        assertTrue(summary.contains("firstMatchedAudioMs=12000"))
    }

    @Test
    fun quickSyncWindowClampsCorrectlyAcrossPositions() {
        val total12h = 12L * 3_600L * 1_000L
        val fifteenMin = 15L * 60L * 1_000L

        assertEquals(0L to fifteenMin, EbookSyncHelpers.computeQuickSyncWindow(0L, total12h))
        assertEquals(600_000L to fifteenMin, EbookSyncHelpers.computeQuickSyncWindow(600_000L, total12h))

        // Near end clamps duration down to remaining audio.
        assertEquals((total12h - 300_000L) to 300_000L, EbookSyncHelpers.computeQuickSyncWindow(total12h - 300_000L, total12h))

        // At EOF wraps cleanly to start of book.
        assertEquals(0L to fifteenMin, EbookSyncHelpers.computeQuickSyncWindow(total12h, total12h))

        // Short book clamps duration to total book length.
        assertEquals(0L to 180_000L, EbookSyncHelpers.computeQuickSyncWindow(0L, 180_000L))

        // Unknown duration keeps requested start and 15m window.
        assertEquals(120_000L to fifteenMin, EbookSyncHelpers.computeQuickSyncWindow(120_000L, 0L))
    }

    @Test
    fun colabLogFiltersKeepDiagnosticsAndDropPerWindowSpam() {
        assertTrue(EbookSyncHelpers.shouldForwardWorkerLineToLog("@@SUBCOLAB_MMS_FA_FALLBACK@@ MMS_FA aligned 0/12 blocks (oversized_trellis)"))
        assertTrue(EbookSyncHelpers.shouldForwardWorkerLineToLog("@@SUBCOLAB_SYNC_SUMMARY@@ mode=ctc_alignment entries=120"))
        assertTrue(EbookSyncHelpers.shouldForwardWorkerLineToLog("[mem] stage_b_before_model_load | ram_avail_mb=10240.0 | vram_alloc_mb=0.0"))
        assertTrue(EbookSyncHelpers.shouldForwardWorkerLineToLog("[mem] stage_b_after_model_load | ram_avail_mb=9200.0 | vram_alloc_mb=1200.0"))
        assertFalse(EbookSyncHelpers.shouldForwardWorkerLineToLog("[mem] stage_b_after_chunk_1 | ram_avail_mb=9000.0"))

        assertFalse(EbookSyncHelpers.shouldForwardColabStatusToLog("CTC emissions chunk 1/2 blk 1 window 5/12…"))
        assertTrue(EbookSyncHelpers.shouldForwardColabStatusToLog("Stage B: loading MMS_FA alone (cuda, <=30s streaming windows, 60s sub-blocks)…"))
        assertTrue(EbookSyncHelpers.shouldForwardColabStatusToLog("CTC alignment unavailable (exit=1); launching Stage C Whisper turbo…"))
        assertTrue(EbookSyncHelpers.shouldForwardColabStatusToLog("Sync complete (7072 entries)."))
    }

    @Test
    fun colabWorkerFixesTrellisLimitAndCompilesCleanly() {
        val scriptFile = resolveWorkerScript()
        val src = scriptFile.readText(Charsets.UTF_8)

        assertTrue(src.contains("SUB_BLOCK_SECONDS = 60.0"))
        assertFalse("Old 300s sub-block exceeded MAX_TRELLIS_CELLS on every block", src.contains("SUB_BLOCK_SECONDS = 300.0"))
        assertTrue(src.contains("TAG_MMS_FALLBACK = \"@@SUBCOLAB_MMS_FA_FALLBACK@@\""))
        assertTrue(src.contains("TAG_SYNC_SUMMARY = \"@@SUBCOLAB_SYNC_SUMMARY@@\""))
        assertTrue(src.contains("\"isTranscriptOnly\": True"))
        assertTrue(src.contains("AUDIOBOOK_SYNC_WINDOW_OFFSET_MS"))
        assertFalse(src.contains("faster_whisper"))
        assertFalse(src.contains("av.open("))
        assertFalse(src.contains("torchaudio.load("))
        assertFalse(src.contains("stable-ts"))
        assertFalse(src.contains("ctc-forced-aligner"))

        // Compile driver + all embedded stage scripts with python3 if available.
        val pyCheck = runCatching {
            val code = """
                import py_compile, sys, tempfile, os, importlib.util
                path = sys.argv[1]
                py_compile.compile(path, doraise=True)
                spec = importlib.util.spec_from_file_location("worker", path)
                mod = importlib.util.module_from_spec(spec)
                spec.loader.exec_module(mod)
                tmp = tempfile.mkdtemp()
                try:
                    scripts = mod.write_stage_scripts(tmp)
                    assert len(scripts) == 6
                    for k, sp in scripts.items():
                        py_compile.compile(sp, doraise=True)
                finally:
                    import shutil
                    shutil.rmtree(tmp, ignore_errors=True)
            """.trimIndent()
            val proc = ProcessBuilder("python3", "-B", "-c", code, scriptFile.absolutePath)
                .redirectErrorStream(true)
                .start()
            val output = proc.inputStream.bufferedReader().readText()
            val exit = proc.waitFor()
            exit to output
        }.getOrNull()

        if (pyCheck != null) {
            assertEquals("python3 py_compile failed: ${pyCheck.second}", 0, pyCheck.first)
        }
    }
}
