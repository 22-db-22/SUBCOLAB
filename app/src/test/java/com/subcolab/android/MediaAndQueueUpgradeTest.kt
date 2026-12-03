package com.subcolab.android

import com.subcolab.android.media.StreamExtractor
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
}
