package com.subcolab.android

import com.subcolab.android.media.AudioLibraryScanner
import com.subcolab.android.media.StreamExtractor
import com.subcolab.android.model.AudioLibraryHelpers
import com.subcolab.android.model.AudioTrackItem
import com.subcolab.android.model.LyricsLine
import com.subcolab.android.player.MusicPlaybackController
import com.subcolab.android.util.MediaStoreSaver
import com.subcolab.android.util.SubtitleManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MediaAndQueueUpgradeTest {

    @Test
    fun `allocateUniqueName suffixes collisions with __1 and __2`() {
        val existing = setOf("Creator_Reel", "Creator_Reel__1")
        assertEquals("Unique_Title", MediaStoreSaver.allocateUniqueName("Unique_Title", existing))
        assertEquals("Creator_Reel__2", MediaStoreSaver.allocateUniqueName("Creator_Reel", existing))
        assertEquals(
            "Other_Title__1",
            MediaStoreSaver.allocateUniqueName(
                desired = "Other_Title",
                existingItems = emptySet(),
                externalExists = { it.equals("Other_Title", ignoreCase = true) },
            ),
        )
    }

    @Test
    fun `moveItemInList and computeNextCurrentIndexAfterMove preserve playing index cleanly`() {
        val list = listOf("A", "B", "C", "D")
        assertEquals(listOf("B", "C", "A", "D"), MusicPlaybackController.moveItemInList(list, 0, 2))

        // Playing track B (index 1); A (0) moves after B (2) -> B becomes index 0
        assertEquals(0, MusicPlaybackController.computeNextCurrentIndexAfterMove(1, 0, 2))
        // Playing track B (index 1); B itself moves to 3 -> current index becomes 3
        assertEquals(3, MusicPlaybackController.computeNextCurrentIndexAfterMove(1, 1, 3))
        // Playing track C (index 2); D (3) moves to 0 -> C shifts to 3
        assertEquals(3, MusicPlaybackController.computeNextCurrentIndexAfterMove(2, 3, 0))
    }

    @Test
    fun `parseFlatPlaylistWithTitle extracts playlist name and bounded unique entries`() {
        val sampleJson = """
            {
              "title": "Late Night Lo-Fi",
              "entries": [
                {"id": "111", "title": "Track One", "webpage_url": "https://music.youtube.com/watch?v=111"},
                {"id": "222", "title": "Track Two", "url": "222"}
              ]
            }
        """.trimIndent()
        val res = StreamExtractor.parseFlatPlaylistWithTitle(
            rawOutput = sampleJson,
            sourcePlaylistUrl = "https://music.youtube.com/playlist?list=PL123",
        )
        assertEquals("Late Night Lo-Fi", res.title)
        assertEquals(2, res.entries.size)
        assertEquals("https://music.youtube.com/watch?v=111", res.entries[0].url)
        assertTrue(res.entries[1].url.contains("222"))
    }

    @Test
    fun `loadLyricsFromFile parses srt file into sorted LyricsLine items`() {
        val tmp = File.createTempFile("subcolab_lyrics_test", ".srt")
        try {
            tmp.writeText(
                """
                1
                00:00:02,000 --> 00:00:05,500
                First lyric line

                2
                00:00:06,000 --> 00:00:09,000
                Second lyric line
                """.trimIndent(),
                Charsets.UTF_8,
            )
            val lines = SubtitleManager.loadLyricsFromFile(tmp)
            assertEquals(2, lines.size)
            assertEquals(2000L, lines[0].startMs)
            assertEquals("First lyric line", lines[0].text)
            assertEquals(6000L, lines[1].startMs)
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun `SavedPack filtering keeps cancelled and error items out of completed Videos tab`() {
        val completedVideo = com.subcolab.android.model.SavedPack(
            id = "v1",
            titleSlug = "Completed_Video",
            sourceUrl = "https://example.com/v1",
            sourceLang = "en",
            mp4UriString = "content://media/external/video/1",
            createdAtMs = 1L,
        )
        val cancelledPack = com.subcolab.android.model.SavedPack(
            id = "c1",
            titleSlug = "Cancelled_Job",
            sourceUrl = "https://example.com/c1",
            sourceLang = "ko",
            isCancelled = true,
            errorSummary = "Cancelled by user",
            createdAtMs = 2L,
        )
        val failedPack = com.subcolab.android.model.SavedPack(
            id = "e1",
            titleSlug = "Failed_Job",
            sourceUrl = "https://example.com/e1",
            sourceLang = "ja",
            isError = true,
            errorSummary = "Playlist timed out",
            createdAtMs = 3L,
        )

        val allPacks = listOf(completedVideo, cancelledPack, failedPack)
        val completedVideosTab = allPacks.filter { !it.isCancelled && !it.isError && (it.hasVideo || it.hasSubtitles) }
        val canceledErrorTab = allPacks.filter { it.isCancelled || it.isError }

        assertEquals(listOf("v1"), completedVideosTab.map { it.id })
        assertEquals(listOf("c1", "e1"), canceledErrorTab.map { it.id })
    }

    @Test
    fun `StreamExtractor bilingual title helpers format non-English titles and parse gtx response`() {
        val gtxJson = """[[["Spring Day","봄날",null,null,1]],null,"ko"]"""
        val translated = StreamExtractor.parseGoogleTranslateGtxTitle(gtxJson)
        assertEquals("Spring Day", translated)
        assertEquals("Spring Day (봄날)", StreamExtractor.combineEnglishAndOriginalTitle("봄날", translated))
        assertEquals("Already English Title", StreamExtractor.combineEnglishAndOriginalTitle("Already English Title", "Already English Title"))
        assertEquals("Spring Day (봄날)", StreamExtractor.combineEnglishAndOriginalTitle("Spring Day (봄날)", "Spring Day"))
    }

    @Test
    fun `AudioLibraryHelpers splits featured artists groups tracks and builds 3-line interleaved cues`() {
        val tokens = AudioLibraryHelpers.parseArtistTokens("Arijit Singh feat. Shreya Ghoshal & Pritam")
        assertEquals(listOf("Arijit Singh", "Shreya Ghoshal", "Pritam"), tokens)
        assertEquals(listOf("Unknown Artist"), AudioLibraryHelpers.parseArtistTokens("SUBCOLAB"))

        val t1 = AudioTrackItem(
            id = "t1",
            title = "Track 1",
            artist = "IU feat. SUGA",
            filePath = "/tmp/t1.opus",
            uriString = null,
            durationMs = 180_000L,
            sizeBytes = 1024L,
            isSubcolab = true,
        )
        val t2 = AudioTrackItem(
            id = "t2",
            title = "Track 2",
            artist = "IU",
            filePath = "/tmp/t2.opus",
            uriString = null,
            durationMs = 200_000L,
            sizeBytes = 2048L,
            isSubcolab = true,
        )
        val groups = AudioLibraryHelpers.groupTracksByArtist(listOf(t1, t2))
        val iuGroup = groups.first { it.first == "IU" }.second
        val sugaGroup = groups.first { it.first == "SUGA" }.second
        assertEquals(listOf("t1", "t2"), iuGroup.map { it.id })
        assertEquals(listOf("t1"), sugaGroup.map { it.id })

        val interleaved = AudioLibraryHelpers.buildInterleavedLyricsGroups(
            origLines = listOf(LyricsLine(1_000L, 4_000L, "보고 싶다")),
            enLines = listOf(LyricsLine(1_050L, 4_050L, "I miss you")),
            translitLines = listOf(LyricsLine(1_000L, 4_000L, "bo-go sip-da")),
        )
        assertEquals(1, interleaved.size)
        assertEquals("보고 싶다", interleaved[0].originalText)
        assertEquals("I miss you", interleaved[0].englishText)
        assertEquals("bo-go sip-da", interleaved[0].translitText)
    }

    @Test
    fun `AudioLibraryScanner deduplicates matching songs across built-in and SAF folders`() {
        val seenUris = HashSet<String>()
        val seenCanonicalKeys = HashSet<String>()
        val seenStemDurationKeys = HashSet<String>()

        assertEquals("spring_day.opus|450000", AudioLibraryScanner.canonicalFileKey("/storage/Music/SUBCOLAB/Spring_Day.opus", 450_000L))

        val firstDup = AudioLibraryScanner.isDuplicateTrack(
            uriString = "content://media/external/audio/10",
            fileName = "Spring_Day.opus",
            sizeBytes = 450_000L,
            title = "Spring Day",
            durationMs = 210_400L,
            seenUris = seenUris,
            seenCanonicalKeys = seenCanonicalKeys,
            seenStemDurationKeys = seenStemDurationKeys,
        )
        val secondDupSameFileDifferentUri = AudioLibraryScanner.isDuplicateTrack(
            uriString = "content://com.android.externalstorage.documents/tree/primary%3AMusic/document/Spring_Day.opus",
            fileName = "Spring_Day.opus",
            sizeBytes = 450_000L,
            title = "Spring Day",
            durationMs = 210_400L,
            seenUris = seenUris,
            seenCanonicalKeys = seenCanonicalKeys,
            seenStemDurationKeys = seenStemDurationKeys,
        )
        assertEquals(false, firstDup)
        assertEquals(true, secondDupSameFileDifferentUri)
    }
}
