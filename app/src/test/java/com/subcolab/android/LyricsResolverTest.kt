package com.subcolab.android.media

import com.subcolab.android.model.SubtitleCue
import com.subcolab.android.util.SubtitleManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsResolverTest {

    @Test
    fun `cleanQueryTitle strips video noise tags and preserves unicode text`() {
        assertEquals("Nightcall", LyricsResolver.cleanQueryTitle("Nightcall (Official Music Video) [4K]"))
        assertEquals("봄날 Spring Day", LyricsResolver.cleanQueryTitle("봄날_Spring_Day [Official MV] (Lyrics)"))
        assertEquals("तुम ही हो", LyricsResolver.cleanQueryTitle("तुम ही हो (Official Audio) [HQ]"))
    }

    @Test
    fun `parseArtistTitleFromFilename splits dash artist-title and handles missing artist`() {
        val (artist1, title1) = LyricsResolver.parseArtistTitleFromFilename("01 - BTS - 봄날 (Official Video).opus")
        assertEquals("BTS", artist1)
        assertEquals("봄날", title1)

        val (artist2, title2) = LyricsResolver.parseArtistTitleFromFilename("Arijit Singh — तुम ही हो [HQ].mp3")
        assertEquals("Arijit Singh", artist2)
        assertEquals("तुम ही हो", title2)

        val (artist3, title3) = LyricsResolver.parseArtistTitleFromFilename("Solo Track Name (Lyrics).m4a")
        assertEquals("", artist3)
        assertEquals("Solo Track Name", title3)
    }

    @Test
    fun `stripTimestampsToPlainText removes LRC timestamps and preserves UTF-8 Hangul and Devanagari`() {
        val lrc = """
            [00:12.34]보고 싶다 이렇게 말하니까 더 보고 싶다
            [00:19.01]너희 사진을 보고 있어도 보고 싶다
            
            [00:25.50]क्योंकि तुम ही हो अब तुम ही हो
            [00:31.00]ज़िंदगी अब तुम ही हो
        """.trimIndent()

        val plain = LyricsResolver.stripTimestampsToPlainText(lrc)
        assertTrue(plain.contains("보고 싶다 이렇게 말하니까 더 보고 싶다"))
        assertTrue(plain.contains("क्योंकि तुम ही हो अब तुम ही हो"))
        assertTrue(!plain.contains("[00:"))
    }

    @Test
    fun `parseFfmetadataLyrics decodes multilingual USLT or Vorbis LYRICS with escaped newlines`() {
        val ffmeta = """
            ;FFMETADATA1
            title=Spring Day
            artist=BTS
            lyrics-eng=First line\nSecond line\n보고 싶다\nतुम ही हो
        """.trimIndent()

        val extracted = LyricsResolver.parseFfmetadataLyrics(ffmeta)
        assertEquals("First line\nSecond line\n보고 싶다\nतुम ही हो", extracted)

        val multilineEscaped = """
            ;FFMETADATA1
            UNSYNCEDLYRICS=Line A\
            Line B\
            Line C
        """.trimIndent()
        assertEquals("Line A\nLine B\nLine C", LyricsResolver.parseFfmetadataLyrics(multilineEscaped))
    }

    @Test
    fun `parseLrclibGetJson and parseLrclibSearchJson prefer plainLyrics and strip synced fallback`() {
        val getJson = """
            {
              "id": 123,
              "trackName": "Spring Day",
              "plainLyrics": "보고 싶다\nPlain line two",
              "syncedLyrics": "[00:01.00]Synced line"
            }
        """.trimIndent()
        assertEquals("보고 싶다\nPlain line two", LyricsResolver.parseLrclibGetJson(getJson))

        val searchJson = """
            [
              {"id": 1, "plainLyrics": "", "syncedLyrics": "[00:04.20]First synced\n[00:08.50]Second synced"}
            ]
        """.trimIndent()
        assertEquals("First synced\nSecond synced", LyricsResolver.parseLrclibSearchJson(searchJson))
    }

    @Test
    fun `parseLyricsOvhJson and parseChartLyricsXml extract plain lyrics and reject not-found`() {
        val ovhJson = """{"lyrics":"Paroles en français\nLine two"}"""
        assertEquals("Paroles en français\nLine two", LyricsResolver.parseLyricsOvhJson(ovhJson))
        assertNull(LyricsResolver.parseLyricsOvhJson("""{"error":"No lyrics found"}"""))

        val chartXml = """
            <GetLyricResult>
              <LyricSong>Test Song</LyricSong>
              <Lyric>First &amp; best line
            Second line</Lyric>
            </GetLyricResult>
        """.trimIndent()
        assertEquals("First & best line\nSecond line", LyricsResolver.parseChartLyricsXml(chartXml))

        val notFoundXml = """<GetLyricResult><Lyric>Not found</Lyric></GetLyricResult>"""
        assertNull(LyricsResolver.parseChartLyricsXml(notFoundXml))
    }

    @Test
    fun `SubtitleManager converts cues to plain text and back to untimed LyricsLines`() {
        val mgr = SubtitleManager()
        val cues = listOf(
            SubtitleCue(index = 1, startMs = 1000L, endMs = 3000L, text = "Hello world"),
            SubtitleCue(index = 2, startMs = 4000L, endMs = 7000L, text = "Second line"),
        )
        val plain = mgr.buildPlainTextFromCues(cues)
        assertEquals("Hello world\nSecond line", plain)

        val parsed = SubtitleManager.parsePlainTextToLyricsLines(plain)
        assertEquals(2, parsed.size)
        assertEquals(-1L, parsed[0].startMs)
        assertEquals("Hello world", parsed[0].text)
        assertEquals("Second line", parsed[1].text)
    }

    @Test
    fun `parseLrcTimestampsToLyricsLines parses multi-timestamps sorts and computes endMs`() {
        val lrc = """
            [ti:봄날]
            [ar:BTS]
            [00:12.50]보고 싶다
            [00:15.00][00:45.25]क्योंकि तुम ही हो
            [00:20.00]Final line
        """.trimIndent()

        val lines = LyricsResolver.parseLrcTimestampsToLyricsLines(lrc)
        assertEquals(4, lines.size)

        assertEquals(12_500L, lines[0].startMs)
        assertEquals(14_950L, lines[0].endMs)
        assertEquals("보고 싶다", lines[0].text)

        assertEquals(15_000L, lines[1].startMs)
        assertEquals(19_950L, lines[1].endMs)
        assertEquals("क्योंकि तुम ही हो", lines[1].text)

        assertEquals(20_000L, lines[2].startMs)
        assertEquals("Final line", lines[2].text)

        assertEquals(45_250L, lines[3].startMs)
        assertEquals(50_250L, lines[3].endMs)
        assertEquals("क्योंकि तुम ही हो", lines[3].text)
    }
}
