package com.subcolab.android

import com.subcolab.android.media.LyricsResolver
import com.subcolab.android.model.AudioLibraryHelpers
import com.subcolab.android.model.AudioMetadataOverride
import com.subcolab.android.model.AudioTrackItem
import com.subcolab.android.model.LyricsLine
import com.subcolab.android.model.MediaClipDraftState
import com.subcolab.android.model.MediaClipSection
import com.subcolab.android.model.MusicPlaybackState
import com.subcolab.android.model.QueuePaginationHelpers
import com.subcolab.android.model.QueuedJobItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImprovementsUnitTest {

    @Test
    fun `MediaClipDraftState disabled or empty returns null section with no error`() {
        val disabled = MediaClipDraftState(enabled = false, startM = "1", endM = "2")
        val (disabledSection, disabledErr) = disabled.resolve()
        assertNull(disabledSection)
        assertNull(disabledErr)

        val enabledBlank = MediaClipDraftState(enabled = true)
        val (blankSection, blankErr) = enabledBlank.resolve()
        assertNull(blankSection)
        assertNull(blankErr)
    }

    @Test
    fun `MediaClipDraftState formats partial and bounded yt-dlp section args`() {
        val startOnly = MediaClipDraftState(enabled = true, startM = "1", startS = "30").resolve()
        assertNull(startOnly.second)
        assertNotNull(startOnly.first)
        assertEquals(90, startOnly.first?.startSec)
        assertNull(startOnly.first?.endSec)
        assertEquals("*00:01:30-inf", startOnly.first?.toYtDlpSectionArg())

        val endOnly = MediaClipDraftState(enabled = true, endH = "1", endM = "5", endS = "2").resolve()
        assertNull(endOnly.second)
        assertNotNull(endOnly.first)
        assertNull(endOnly.first?.startSec)
        assertEquals(3902, endOnly.first?.endSec)
        assertEquals("*00:00:00-01:05:02", endOnly.first?.toYtDlpSectionArg())

        val bounded = MediaClipDraftState(
            enabled = true,
            startM = "0",
            startS = "45",
            endM = "2",
            endS = "15",
        ).resolve()
        assertNull(bounded.second)
        assertEquals("*00:00:45-00:02:15", bounded.first?.toYtDlpSectionArg())
    }

    @Test
    fun `MediaClipDraftState rejects invalid min sec range and inverted bounds`() {
        val badMin = MediaClipDraftState(enabled = true, startM = "60").resolve()
        assertNull(badMin.first)
        assertTrue(badMin.second?.contains("0–59") == true)

        val badSec = MediaClipDraftState(enabled = true, endS = "75").resolve()
        assertNull(badSec.first)
        assertTrue(badSec.second?.contains("0–59") == true)

        val zeroEnd = MediaClipDraftState(enabled = true, endS = "0").resolve()
        assertNull(zeroEnd.first)
        assertNotNull(zeroEnd.second)

        val inverted = MediaClipDraftState(enabled = true, startM = "3", endM = "2").resolve()
        assertNull(inverted.first)
        assertTrue(inverted.second?.contains("after Start") == true)

        val equal = MediaClipDraftState(enabled = true, startM = "2", endM = "2").resolve()
        assertNull(equal.first)
        assertTrue(equal.second?.contains("after Start") == true)
    }

    @Test
    fun `QueuePaginationHelpers slices 20 items incrementally and merges unique playlist tracks`() {
        val jobs = (1..55).map { idx ->
            QueuedJobItem(
                queueId = "q_$idx",
                rawUrl = "https://example.com/$idx",
                normalizedUrl = "https://example.com/$idx",
                titleSlug = "Track_$idx",
            )
        }
        assertEquals(0, QueuePaginationHelpers.sliceVisible(emptyList(), 20).size)
        assertEquals(20, QueuePaginationHelpers.sliceVisible(jobs, 20).size)
        assertEquals(40, QueuePaginationHelpers.sliceVisible(jobs, 40).size)
        assertEquals(55, QueuePaginationHelpers.sliceVisible(jobs, 60).size)

        val merged = QueuePaginationHelpers.mergeUniquePlaylistTracks(
            existingIds = listOf("a", "b", "c"),
            newTrackIds = listOf("b", "d", "", "a", "e", "d"),
        )
        assertEquals(listOf("a", "b", "c", "d", "e"), merged)
    }

    @Test
    fun `LyricsResolver preserves exact timestamps when merging translation and transliteration`() {
        val original = listOf(
            LyricsLine(startMs = 1200L, endMs = 4500L, text = "사랑해요"),
            LyricsLine(startMs = 4500L, endMs = 8900L, text = "오늘도"),
            LyricsLine(startMs = -1L, endMs = -1L, text = "Hello world"),
        )
        val enriched = mapOf(
            0 to ("I love you" to "saranghaeyo"),
            1 to ("""   """ to "oneuldo"),
            2 to ("Hello world" to ""),
        )

        val (origOut, enOut, trOut) = LyricsResolver.mergeTranslatedLinesPreservingTimestamps(
            originalLines = original,
            enrichedByIdx = enriched,
        )

        assertEquals(3, origOut.size)
        assertEquals(3, enOut.size)
        assertEquals(2, trOut.size)

        assertEquals(1200L, origOut[0].startMs)
        assertEquals(4500L, origOut[0].endMs)
        assertEquals(1200L, enOut[0].startMs)
        assertEquals(4500L, enOut[0].endMs)
        assertEquals("I love you", enOut[0].text)
        assertEquals(1200L, trOut[0].startMs)
        assertEquals(4500L, trOut[0].endMs)
        assertEquals("saranghaeyo", trOut[0].text)

        // Blank translation keeps original text and original timestamps
        assertEquals(4500L, enOut[1].startMs)
        assertEquals(8900L, enOut[1].endMs)
        assertEquals("오늘도", enOut[1].text)

        // Untimed stays -1L
        assertEquals(-1L, origOut[2].startMs)
        assertEquals(-1L, enOut[2].startMs)
    }

    @Test
    fun `LyricsResolver parses Google GTX translation and romanization JSON arrays`() {
        val translatedJson = """
            [[["Line one\n","原文一",null,null,1],["Line two","原文二",null,null,1]],null,"zh-CN"]
        """.trimIndent()
        assertEquals("Line one\nLine two", LyricsResolver.parseGoogleGtxTranslatedText(translatedJson))

        val romanizedJson = """
            [[[null,null,null,"annyeonghaseyo"],[null,null,null,"oneuldo"]],null,"ko"]
        """.trimIndent()
        assertEquals("annyeonghaseyo\noneuldo", LyricsResolver.parseGoogleGtxRomanizedText(romanizedJson))
    }

    @Test
    fun `MusicPlaybackState keeps isActiveSession true while preparing next or previous track`() {
        val emptyState = MusicPlaybackState()
        assertFalse(emptyState.isActiveSession)

        val track = AudioTrackItem(
            id = "track_next",
            title = "Next Song",
            uriString = "file:///music/next.mp3",
        )
        val preparingState = MusicPlaybackState(
            currentTrack = track,
            isPlaying = false,
            isPaused = false,
            isPrepared = false,
            isPreparing = true,
        )
        assertTrue(preparingState.isActiveSession)

        val clearedState = MusicPlaybackState()
        assertFalse(clearedState.isActiveSession)
    }

    @Test
    fun `AudioLibraryHelpers canModifyPackDuringJob only blocks active downloading pack`() {
        assertTrue(AudioLibraryHelpers.canModifyPackDuringJob(false, "pack_a", "pack_a"))
        assertTrue(AudioLibraryHelpers.canModifyPackDuringJob(true, null, "pack_a"))
        assertTrue(AudioLibraryHelpers.canModifyPackDuringJob(true, "pack_a", null))
        assertTrue(AudioLibraryHelpers.canModifyPackDuringJob(true, "pack_a", "pack_b"))
        assertFalse(AudioLibraryHelpers.canModifyPackDuringJob(true, "pack_a", "pack_a"))
    }

    @Test
    fun `AudioLibraryHelpers resolves and applies AudioMetadataOverride with priority and clearing`() {
        val track = AudioTrackItem(
            id = "local:123",
            title = "Original Song",
            artist = "Old Singer",
            album = "Old Album",
            year = "2020",
            uriString = "content://media/external/audio/media/42",
            packId = "pack_42",
        )
        val overrides = mapOf(
            "uri:content://media/external/audio/media/42" to AudioMetadataOverride(title = "Uri Title", artist = "Uri Artist"),
            "id:local:123" to AudioMetadataOverride(title = "Id Title", artist = "Id Artist"),
            "pack:pack_42" to AudioMetadataOverride(title = "Edited Song", artist = "New Singer", album = "", year = "2025"),
        )
        val keys = setOf("uri:content://media/external/audio/media/42", "id:local:123", "pack:pack_42")
        val resolved = AudioLibraryHelpers.findMetadataOverride(keys, overrides)
        assertNotNull(resolved)
        assertEquals("Edited Song", resolved?.title)

        val updated = AudioLibraryHelpers.applyMetadataOverride(track, resolved)
        assertEquals("Edited Song", updated.title)
        assertEquals("New Singer", updated.artist)
        assertNull(updated.album)
        assertEquals("2025", updated.year)

        // Null fields leave existing metadata untouched; blank title keeps original title
        val partial = AudioLibraryHelpers.applyMetadataOverride(
            track,
            AudioMetadataOverride(title = "   ", artist = null, album = "New Album", year = null),
        )
        assertEquals("Original Song", partial.title)
        assertEquals("Old Singer", partial.artist)
        assertEquals("New Album", partial.album)
        assertEquals("2020", partial.year)
    }
}
