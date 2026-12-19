package com.subcolab.android

import com.subcolab.android.media.BatchListEngine
import com.subcolab.android.media.BatchListItem
import com.subcolab.android.media.BatchListItemStatus
import com.subcolab.android.media.BatchOutputMode
import com.subcolab.android.media.BatchSearchCandidate
import com.subcolab.android.media.BatchSourceHint
import com.subcolab.android.media.BatchWorkflowMode
import com.subcolab.android.media.PersistedBatchListJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BatchListEngineTest {

    @Test
    fun parseLinesOffline_handlesNumberedEntriesHintsAndSearchDirectives() {
        val raw = """
            1. Lex Fridman #400 - Elon Musk (Podcast)
            2. Lo-fi beats to study to (YouTube Music) | Search: lofi hip hop beats
            • Midnight Rain {junk_marker}
            Search: midnight rain ambient
        """.trimIndent()

        val result = BatchListEngine.parseLinesOffline(raw)
        assertEquals(3, result.items.size)
        assertEquals(BatchSourceHint.POD, result.items[0].sourceHint)
        assertEquals(BatchSourceHint.YTM, result.items[1].sourceHint)
        assertEquals("lofi hip hop beats", result.items[1].query)
        assertEquals("midnight rain ambient", result.items[2].query)
        assertFalse(result.items[2].rawLine.contains("{junk_marker}"))
    }

    @Test
    fun buildBatchedGeminiPrompt_andParseResponse_handleJsonFences() {
        val prompt = BatchListEngine.buildBatchedGeminiPrompt(
            listOf(1 to "Watch this amazing talk https://example.com/foo please"),
        )
        assertFalse(prompt.contains("https://example.com/foo"))
        assertTrue(prompt.contains("1. Watch this amazing talk"))

        val parsed = BatchListEngine.parseBatchedGeminiResponse(
            """
            ```json
            [{"n":1,"t":"Amazing Talk","q":"amazing talk full","h":"yt"}]
            ```
            """.trimIndent(),
        )
        assertEquals(1, parsed.size)
        assertEquals(1, parsed[0].n)
        assertEquals("Amazing Talk", parsed[0].t)
        assertEquals(BatchSourceHint.YT, parsed[0].h)
    }

    @Test
    fun safetyFilters_rejectPlaylistsChannelsAndShortTrailers() {
        assertTrue(BatchListEngine.isRejectedPlaylistOrChannel("https://www.youtube.com/playlist?list=PL123"))
        assertTrue(BatchListEngine.isRejectedPlaylistOrChannel("https://www.youtube.com/@SomeCreator"))
        assertTrue(BatchListEngine.isRejectedPlaylistOrChannel("https://soundcloud.com/artist/sets/mix"))
        assertTrue(BatchListEngine.isRejectedPlaylistOrChannel("https://example.com/item", entryType = "channel"))
        assertFalse(BatchListEngine.isRejectedPlaylistOrChannel("https://www.youtube.com/watch?v=dQw4w9WgXcQ", title = "Great Lecture"))

        assertTrue(BatchListEngine.isTrailerOrTooShort(30, BatchOutputMode.AUDIO, "Full Podcast Episode"))
        assertFalse(BatchListEngine.isTrailerOrTooShort(30, BatchOutputMode.AUDIO, "Official Movie Trailer"))
        assertFalse(BatchListEngine.isTrailerOrTooShort(240, BatchOutputMode.AUDIO, "Full Song"))
    }

    @Test
    fun scoreCandidate_prefersMatchingTitleAndPenalizesNoise() {
        val item = BatchListItem(
            number = 1,
            rawLine = "Deep Work Summary",
            title = "Deep Work Summary",
            query = "Deep Work Summary",
            sourceHint = BatchSourceHint.YT,
        )
        val good = BatchSearchCandidate(
            title = "Deep Work Summary — Cal Newport",
            uploader = "Book Club",
            url = "https://www.youtube.com/watch?v=good1234567",
            durationSec = 900,
            source = "YouTube",
        )
        val noisy = good.copy(
            title = "Deep Work Summary karaoke nightcore",
            url = "https://www.youtube.com/watch?v=bad12345678",
        )
        assertTrue(
            BatchListEngine.scoreCandidate(item, good, BatchOutputMode.AUDIO) >
                BatchListEngine.scoreCandidate(item, noisy, BatchOutputMode.AUDIO),
        )
    }

    @Test
    fun classifyDrmOrRestricted_identifiesPaidAndGeoErrors() {
        assertNotNull(BatchListEngine.classifyDrmOrRestricted("This video is DRM protected (Widevine)"))
        assertNotNull(BatchListEngine.classifyDrmOrRestricted("Members-only content"))
        assertNotNull(BatchListEngine.classifyDrmOrRestricted("Video is not available in your country"))
        assertNull(BatchListEngine.classifyDrmOrRestricted("Temporary network timeout"))
    }

    @Test
    fun isDuplicateOfExisting_checksNormalizedTitleAndUrl() {
        val titles = setOf("deep work summary")
        val urls = setOf("https://www.youtube.com/watch?v=abc12345678")
        assertTrue(BatchListEngine.isDuplicateOfExisting("Deep Work Summary!", null, null, titles, urls))
        assertTrue(BatchListEngine.isDuplicateOfExisting("Other", "https://www.youtube.com/watch?v=abc12345678", null, titles, urls))
        assertFalse(BatchListEngine.isDuplicateOfExisting("Completely Different Episode", "https://example.com/new", null, titles, urls))
    }

    @Test
    fun compactForPersistence_stripsCandidatesFromTerminalItems() {
        val cand = BatchSearchCandidate(title = "Hit", url = "https://example.com/1", source = "YouTube", score = 90)
        val job = PersistedBatchListJob(
            outputMode = BatchOutputMode.AUDIO,
            workflowMode = BatchWorkflowMode.AUTO,
            items = listOf(
                BatchListItem(number = 1, rawLine = "Done", title = "Done", query = "Done", status = BatchListItemStatus.DOWNLOADED, candidates = listOf(cand)),
                BatchListItem(number = 2, rawLine = "Review", title = "Review", query = "Review", status = BatchListItemStatus.NEEDS_REVIEW, candidates = listOf(cand, cand, cand, cand)),
            ),
        )
        val compact = BatchListEngine.compactForPersistence(job)
        assertTrue(compact.items[0].candidates.isEmpty())
        assertEquals(3, compact.items[1].candidates.size)
    }

    @Test
    fun buildSummaryReportText_groupsAllSections() {
        val job = PersistedBatchListJob(
            outputMode = BatchOutputMode.AUDIO,
            workflowMode = BatchWorkflowMode.AUTO,
            items = listOf(
                BatchListItem(number = 1, rawLine = "A", title = "Song A", query = "Song A", status = BatchListItemStatus.DOWNLOADED, savedPath = "Music/SUBCOLAB"),
                BatchListItem(number = 2, rawLine = "B", title = "Song B", query = "Song B", status = BatchListItemStatus.DUPLICATE_SKIPPED),
                BatchListItem(number = 3, rawLine = "C", title = "Song C", query = "Song C", status = BatchListItemStatus.FAILED, failureReason = "No match found"),
            ),
        )
        val report = BatchListEngine.buildSummaryReportText(job)
        assertTrue(report.contains("DOWNLOADED (1)"))
        assertTrue(report.contains("SKIPPED DUPLICATES (1)"))
        assertTrue(report.contains("NOT FOUND / FAILED (1)"))
        assertTrue(report.contains("Song A"))
        assertTrue(report.contains("Song C"))
    }

    @Test
    fun parseLinesOffline_acceptsRawDirectMediaLinksWithBlankLinesAndPunctuation() {
        val raw = """
            https://www.youtube.com/watch?v=dQw4w9WgXcQ

            https://youtu.be/aqz-KE-bpKQ).

            https://soundcloud.com/artist-name/cool-track,
        """.trimIndent()

        val result = BatchListEngine.parseLinesOffline(raw)
        assertEquals(3, result.items.size)
        assertTrue(result.items.all { it.isDirectUrl })
        assertTrue(result.items.all { !it.needsGeminiRefine })
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", result.items[0].directUrl)
        assertEquals("https://youtu.be/aqz-KE-bpKQ", result.items[1].directUrl)
        assertEquals("https://soundcloud.com/artist-name/cool-track", result.items[2].directUrl)
        assertEquals(BatchSourceHint.SC, result.items[2].sourceHint)
    }

    @Test
    fun parseLinesOffline_handlesMixedDirectLinksJunkGoogleKgUrlsAndSearchText() {
        val raw = """
            1. Plato Lecture - https://www.youtube.com/watch?v=abc12345678&list=PL999
            2. Ancient Greece (https://www.google.com/search?q=ancient+greece&kgmid=/m/0123) Search: ancient greece documentary
            3. Track on GCO (https://g.co/kgs/XYZ123) (Podcast)
        """.trimIndent()

        val result = BatchListEngine.parseLinesOffline(raw)
        assertEquals(3, result.items.size)

        // Item 1: direct media link keeping &list= watch URL (probe/download passes --no-playlist)
        assertTrue(result.items[0].isDirectUrl)
        assertEquals("Plato Lecture", result.items[0].title)
        assertEquals("https://www.youtube.com/watch?v=abc12345678&list=PL999", result.items[0].directUrl)

        // Item 2: Google KG / search redirect stripped -> falls back cleanly to Search: query
        assertFalse(result.items[1].isDirectUrl)
        assertEquals("ancient greece documentary", result.items[1].query)

        // Item 3: g.co/kgs junk link stripped -> falls back cleanly to text/search entry with POD hint
        assertFalse(result.items[2].isDirectUrl)
        assertEquals(BatchSourceHint.POD, result.items[2].sourceHint)
    }

    @Test
    fun parseLinesOffline_deduplicatesShortAndLongYouTubeUrlsPreservingOrder() {
        val raw = """
            https://youtu.be/dQw4w9WgXcQ
            https://soundcloud.com/a/b
            https://www.youtube.com/watch?v=dQw4w9WgXcQ&si=tracking123&list=PL55
            https://m.youtube.com/watch?v=dQw4w9WgXcQ
        """.trimIndent()

        val result = BatchListEngine.parseLinesOffline(raw)
        assertEquals(2, result.items.size)
        assertEquals("yt:dQw4w9WgXcQ", result.items[0].canonicalUrlKey)
        assertEquals("https://youtu.be/dQw4w9WgXcQ", result.items[0].directUrl)
        assertEquals("https://soundcloud.com/a/b", result.items[1].directUrl)
    }

    @Test
    fun autoMode_classifiesHintsAndFallsBackVideoToAudio() {
        // Strong audio hints -> AUDIO
        assertEquals(
            BatchOutputMode.AUDIO,
            BatchListEngine.classifyAutoOutputMode("https://music.youtube.com/watch?v=abc12345678", "", BatchSourceHint.ANY),
        )
        assertEquals(
            BatchOutputMode.AUDIO,
            BatchListEngine.classifyAutoOutputMode("https://soundcloud.com/foo/bar", "", BatchSourceHint.ANY),
        )
        assertEquals(
            BatchOutputMode.AUDIO,
            BatchListEngine.classifyAutoOutputMode("https://cdn.example.com/ep1.mp3?token=1", "", BatchSourceHint.ANY),
        )
        assertEquals(
            BatchOutputMode.AUDIO,
            BatchListEngine.classifyAutoOutputMode(null, "History Show (Listen on Podcast)", BatchSourceHint.ANY),
        )

        // Video hints and ambiguous entries -> VIDEO first
        assertEquals(
            BatchOutputMode.VIDEO,
            BatchListEngine.classifyAutoOutputMode("https://www.youtube.com/watch?v=abc12345678", "", BatchSourceHint.YT),
        )
        assertEquals(
            BatchOutputMode.VIDEO,
            BatchListEngine.classifyAutoOutputMode("https://youtu.be/abc12345678", "", BatchSourceHint.YT),
        )
        assertEquals(
            BatchOutputMode.VIDEO,
            BatchListEngine.classifyAutoOutputMode(null, "Stoicism Documentary", BatchSourceHint.ANY),
        )

        // Video -> Audio fallback rules & crisp badges
        assertTrue(BatchListEngine.shouldFallbackVideoToAudio(BatchOutputMode.VIDEO, hasVideoStream = false))
        assertTrue(BatchListEngine.shouldFallbackVideoToAudio(BatchOutputMode.VIDEO, hasVideoStream = null, failureReason = "Requested format is not available"))
        assertFalse(BatchListEngine.shouldFallbackVideoToAudio(BatchOutputMode.VIDEO, hasVideoStream = true))
        assertFalse(BatchListEngine.shouldFallbackVideoToAudio(BatchOutputMode.AUDIO, hasVideoStream = false))

        assertEquals("VIDEO", BatchListEngine.formatOutputBadgeLabel(BatchOutputMode.VIDEO, usedAudioFallback = false))
        assertEquals("AUDIO", BatchListEngine.formatOutputBadgeLabel(BatchOutputMode.AUDIO, usedAudioFallback = false))
        assertEquals("AUDIO (fallback)", BatchListEngine.formatOutputBadgeLabel(BatchOutputMode.AUDIO, usedAudioFallback = true))
    }

    @Test
    fun buildSummaryReportText_includesOutputBadgesDurationAndDate() {
        val job = PersistedBatchListJob(
            outputMode = BatchOutputMode.AUTO,
            workflowMode = BatchWorkflowMode.AUTO,
            items = listOf(
                BatchListItem(
                    number = 1,
                    rawLine = "A",
                    title = "Lecture A",
                    query = "https://youtu.be/dQw4w9WgXcQ",
                    status = BatchListItemStatus.DOWNLOADED,
                    resolvedOutputMode = BatchOutputMode.VIDEO,
                    durationSec = 3725,
                    uploadDate = "2024-03-14",
                    isDirectUrl = true,
                    directUrl = "https://youtu.be/dQw4w9WgXcQ",
                ),
                BatchListItem(
                    number = 2,
                    rawLine = "B",
                    title = "Track B",
                    query = "Track B",
                    status = BatchListItemStatus.DOWNLOADED,
                    resolvedOutputMode = BatchOutputMode.AUDIO,
                    usedAudioFallback = true,
                ),
            ),
        )
        val report = BatchListEngine.buildSummaryReportText(job)
        assertTrue(report.contains("[VIDEO] Lecture A"))
        assertTrue(report.contains("1:02:05"))
        assertTrue(report.contains("Mar 14, 2024"))
        assertTrue(report.contains("[AUDIO (fallback)] Track B"))
    }
}
