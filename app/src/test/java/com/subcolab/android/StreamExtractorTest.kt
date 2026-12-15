package com.subcolab.android.media

import com.subcolab.android.model.AudioFormatOption
import com.subcolab.android.model.AudioQualityPreference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamExtractorTest {

    @Test
    fun `parseSegmentsCsvLine parses valid segment csv rows`() {
        val parsed = StreamExtractor.parseSegmentsCsvLine("chunk_000.ts,0.000000,35.040000")
        assertEquals("chunk_000.ts", parsed?.first)
        assertEquals(0.0, parsed?.second ?: -1.0, 0.001)
        assertEquals(35.04, parsed?.third ?: -1.0, 0.001)
    }

    @Test
    fun `parseSegmentsCsvLine handles malformed or zero-length lines`() {
        assertNull(StreamExtractor.parseSegmentsCsvLine(""))
        assertNull(StreamExtractor.parseSegmentsCsvLine("bad_row"))
        assertNull(StreamExtractor.parseSegmentsCsvLine("chunk_001.ts,10.0,10.0"))
    }

    @Test
    fun `isCodecMpegTsCompatible detects h264 plus aac vs vp9 opus`() {
        assertTrue(StreamExtractor.isCodecMpegTsCompatible("avc1.64001F", "mp4a.40.2"))
        assertTrue(StreamExtractor.isCodecMpegTsCompatible("h264", null))
        assertFalse(StreamExtractor.isCodecMpegTsCompatible("vp9", "opus"))
        assertFalse(StreamExtractor.isCodecMpegTsCompatible("av01.0.05M.08", "mp4a.40.2"))
    }

    @Test
    fun `computeAdaptiveAudioChunkSec scales smoothly by video duration`() {
        assertEquals(20, StreamExtractor.computeAdaptiveAudioChunkSec(0.0))
        assertEquals(15, StreamExtractor.computeAdaptiveAudioChunkSec(90.0))
        assertEquals(15, StreamExtractor.computeAdaptiveAudioChunkSec(180.0))
        assertEquals(25, StreamExtractor.computeAdaptiveAudioChunkSec(600.0))
        assertEquals(40, StreamExtractor.computeAdaptiveAudioChunkSec(1800.0))
        assertEquals(60, StreamExtractor.computeAdaptiveAudioChunkSec(3600.0))
    }

    @Test
    fun `selectSubtitleStrategy prefers creator English then matching non-English then Whisper`() {
        val enVtt = SubtitleTrackCandidate("en", "vtt", "https://example.com/en.vtt")
        val enSrt = SubtitleTrackCandidate("en-US", "srt", "https://example.com/en.srt")
        val koVtt = SubtitleTrackCandidate("ko", "vtt", "https://example.com/ko.vtt")
        val jaSrt = SubtitleTrackCandidate("ja", "srt", "https://example.com/ja.srt")

        val directEn = StreamExtractor.selectSubtitleStrategy(listOf(koVtt, enVtt, enSrt), "ko")
        assertTrue(directEn is SubtitleStrategy.UseDirectEnglish)
        assertEquals("https://example.com/en.vtt", (directEn as SubtitleStrategy.UseDirectEnglish).track.url)

        val translateMatch = StreamExtractor.selectSubtitleStrategy(listOf(koVtt, jaSrt), "ko")
        assertTrue(translateMatch is SubtitleStrategy.TranslateManualSubtitles)
        assertEquals("ko", (translateMatch as SubtitleStrategy.TranslateManualSubtitles).sourceLang)

        val translateAuto = StreamExtractor.selectSubtitleStrategy(listOf(koVtt, jaSrt), "auto")
        assertTrue(translateAuto is SubtitleStrategy.TranslateManualSubtitles)
        assertEquals("ja", (translateAuto as SubtitleStrategy.TranslateManualSubtitles).sourceLang)

        val fallback = StreamExtractor.selectSubtitleStrategy(emptyList(), "auto")
        assertTrue(fallback is SubtitleStrategy.UseWhisperGpu)
    }

    @Test
    fun `parseGoogleTranslateBatchJson extracts joined translated text`() {
        val sample = """[[["Hello world\n","안녕하세요\n",null,null,1],["How are you?","잘 지내요?",null,null,1]],null,"ko"]"""
        assertEquals("Hello world\nHow are you?", StreamExtractor.parseGoogleTranslateBatchJson(sample))
        assertNull(StreamExtractor.parseGoogleTranslateBatchJson("not-json"))
    }

    @Test
    fun `parseInspectedFormatsJson extracts artist, heights, and ranks lossless over opus over best`() {
        val sampleJson = """
            {
              "title": "City Pop Live",
              "artist": "Miki Matsubara",
              "album": "Midnight Session",
              "upload_date": "20241102",
              "duration": 245.5,
              "thumbnail": "https://img.example.com/cover.jpg",
              "formats": [
                {"format_id": "140", "ext": "m4a", "acodec": "mp4a.40.2", "vcodec": "none", "abr": 128.0, "asr": 44100},
                {"format_id": "251", "ext": "webm", "acodec": "opus", "vcodec": "none", "abr": 160.0, "asr": 48000},
                {"format_id": "flac_hi", "ext": "flac", "acodec": "flac", "vcodec": "none", "asr": 48000, "filesize": 31457280},
                {"format_id": "137", "ext": "mp4", "vcodec": "avc1", "acodec": "none", "height": 1080},
                {"format_id": "136", "ext": "mp4", "vcodec": "avc1", "acodec": "none", "height": 720, "url": "https://cdn.example.com/v720.mp4"}
              ]
            }
        """.trimIndent()

        val parsed = StreamExtractor.parseInspectedFormatsJson(sampleJson)
        assertNotNull(parsed)
        assertEquals("City Pop Live", parsed!!.title)
        assertEquals("Miki Matsubara", parsed.artist)
        assertEquals("Midnight Session", parsed.album)
        assertEquals("2024", parsed.uploadYear)
        assertEquals(listOf(720, 1080), parsed.videoHeights)
        assertEquals("https://cdn.example.com/v720.mp4", parsed.videoUrlForFrame)
        assertEquals(3, parsed.audioFormats.size)
        assertEquals("flac_hi", parsed.audioFormats[0].formatId)
        assertEquals("251", parsed.audioFormats[1].formatId)
        assertEquals("140", parsed.audioFormats[2].formatId)
    }

    @Test
    fun `selectBestAudioFormat prioritizes lossless then opus then highest bitrate`() {
        val aacHigh = AudioFormatOption(formatId = "aac", ext = "m4a", acodec = "mp4a.40.2", abrKbps = 256.0)
        val opus128 = AudioFormatOption(formatId = "251", ext = "opus", acodec = "opus", abrKbps = 128.0, isOpus = true)
        val flac = AudioFormatOption(formatId = "flac", ext = "flac", acodec = "flac", isLossless = true)

        assertEquals("251", StreamExtractor.selectBestAudioFormat(listOf(aacHigh, opus128))?.formatId)
        assertEquals("flac", StreamExtractor.selectBestAudioFormat(listOf(aacHigh, opus128, flac))?.formatId)
        assertEquals("aac", StreamExtractor.selectBestAudioFormat(listOf(aacHigh))?.formatId)
        assertNull(StreamExtractor.selectBestAudioFormat(emptyList()))
    }

    @Test
    fun `selectorForAudioPreference builds expected yt-dlp selectors`() {
        val opusSel = StreamExtractor.selectorForAudioPreference(AudioQualityPreference.BEST_OPUS)
        assertTrue(opusSel.contains("opus"))
        assertFalse(opusSel.contains("ext=mp3"))

        val mp3Sel = StreamExtractor.selectorForAudioPreference(AudioQualityPreference.BEST_MP3)
        assertTrue(mp3Sel.startsWith("bestaudio[ext=mp3]"))

        val overallSel = StreamExtractor.selectorForAudioPreference(AudioQualityPreference.BEST_OVERALL)
        assertTrue(overallSel.contains("flac"))
        assertTrue(overallSel.contains("opus"))
    }

    @Test
    fun `buildFlacPictureBlockBase64 and buildFfmetadataContent format tags safely`() {
        val b64 = StreamExtractor.buildFlacPictureBlockBase64(byteArrayOf(0xFF.toByte(), 0xD8.toByte()), 640, 640)
        assertTrue(b64.isNotBlank())

        val meta = StreamExtractor.buildFfmetadataContent(
            title = "Track = 1 # Live",
            artist = "Artist;Name",
            album = "SUBCOLAB",
            year = "2024",
            comment = "note",
            pictureBlockB64 = b64,
        )
        assertTrue(meta.startsWith(";FFMETADATA1\n"))
        assertTrue(meta.contains("title=Track \\= 1 \\# Live\n"))
        assertTrue(meta.contains("artist=Artist\\;Name\n"))
        assertTrue(meta.contains("METADATA_BLOCK_PICTURE=$b64\n"))
    }

    @Test
    fun `parseFlatPlaylistJson resolves entries and enforces item limit`() {
        val samplePlaylist = """
            {
              "id": "PL123",
              "entries": [
                {"id": "dQw4w9WgXcQ", "url": "dQw4w9WgXcQ", "title": "Track One", "ie_key": "Youtube"},
                {"id": "jfKfPfyJRdk", "webpage_url": "https://music.youtube.com/watch?v=jfKfPfyJRdk", "title": "Track Two"},
                {"id": "abc12345678", "url": "abc12345678", "title": "[Deleted video]", "ie_key": "Youtube"}
              ]
            }
        """.trimIndent()

        val items = StreamExtractor.parseFlatPlaylistJson(
            rawOutput = samplePlaylist,
            sourcePlaylistUrl = "https://music.youtube.com/playlist?list=PL123",
            maxItems = 2,
        )
        assertEquals(2, items.size)
        assertEquals("https://music.youtube.com/watch?v=dQw4w9WgXcQ", items[0].url)
        assertEquals("Track One", items[0].title)
        assertEquals("https://music.youtube.com/watch?v=jfKfPfyJRdk", items[1].url)

        val jsonlSample = """
            WARNING: ignored line
            {"id": "aaaa1111222", "url": "aaaa1111222", "title": "First", "ie_key": "Youtube"}
            {"id": "bbbb3333444", "url": "bbbb3333444", "title": "Second", "ie_key": "Youtube"}
        """.trimIndent()
        val jsonlItems = StreamExtractor.parseFlatPlaylistJson(
            rawOutput = jsonlSample,
            sourcePlaylistUrl = "https://www.youtube.com/playlist?list=PL123",
            maxItems = 5,
        )
        assertEquals(2, jsonlItems.size)
        assertEquals("https://www.youtube.com/watch?v=aaaa1111222", jsonlItems[0].url)
        assertEquals("https://www.youtube.com/watch?v=bbbb3333444", jsonlItems[1].url)
    }

    @Test
    fun `parseFfmpegOutTimeSec and parseFfmpegProgressLine compute percent speed and ETA safely`() {
        assertNull(StreamExtractor.parseFfmpegOutTimeSec("out_time_us", "N/A"))
        assertNull(StreamExtractor.parseFfmpegOutTimeSec("out_time", "N/A"))
        assertEquals(15.5, StreamExtractor.parseFfmpegOutTimeSec("out_time_us", "15500000") ?: -1.0, 0.001)
        assertEquals(3723.5, StreamExtractor.parseFfmpegOutTimeSec("out_time", "01:02:03.500") ?: -1.0, 0.001)

        var acc = FfmpegProgressAccumulator()
        val lines = listOf(
            "out_time_us=15000000",
            "total_size=5242880",
            "speed=2.0x",
            "progress=continue",
        )
        var emitted: YtDlpTransferProgress? = null
        for (line in lines) {
            val (nextAcc, prog) = StreamExtractor.parseFfmpegProgressLine(
                line = line,
                current = acc,
                targetDurationSec = 60.0,
                elapsedWallMs = 2000L,
            )
            acc = nextAcc
            if (prog != null) emitted = prog
        }
        assertNotNull(emitted)
        assertEquals(25, emitted?.percent)
        assertEquals("00:22", emitted?.etaText)
        assertTrue(emitted?.speedText?.contains("MiB/s") == true)

        val (_, doneProg) = StreamExtractor.parseFfmpegProgressLine(
            line = "progress=end",
            current = acc,
            targetDurationSec = 60.0,
            elapsedWallMs = 4000L,
        )
        assertEquals(100, doneProg?.percent)
    }

    @Test
    fun `parseInspectedFormatsJson filters videoFormatOptions strictly by max available resolution`() {
        val json720Max = """
            {
              "title": "720p Clip",
              "formats": [
                {"format_id": "136", "ext": "mp4", "vcodec": "avc1", "acodec": "none", "height": 720, "tbr": 2200.0},
                {"format_id": "18", "ext": "mp4", "vcodec": "avc1", "acodec": "mp4a", "height": 360, "tbr": 500.0},
                {"format_id": "251", "ext": "webm", "acodec": "opus", "vcodec": "none", "abr": 160.0}
              ]
            }
        """.trimIndent()
        val parsed720 = StreamExtractor.parseInspectedFormatsJson(json720Max)
        assertNotNull(parsed720)
        val tiers720 = parsed720!!.videoFormatOptions.map { it.tier }
        assertEquals(
            listOf(
                com.subcolab.android.model.VideoFormatTier.BEST,
                com.subcolab.android.model.VideoFormatTier.H720,
                com.subcolab.android.model.VideoFormatTier.H360,
            ),
            tiers720,
        )
        assertEquals(720, parsed720.videoFormatOptions.first().actualHeight)

        val bestFallbacks = StreamExtractor.videoFormatFallbacks(0)
        assertTrue(bestFallbacks.first().startsWith("bestvideo[vcodec!^=av01]+bestaudio"))
        assertFalse(bestFallbacks.first().contains("height<="))

        val capped720Fallbacks = StreamExtractor.videoFormatFallbacks(720)
        assertTrue(capped720Fallbacks.first().contains("[height<=720]"))
        assertTrue(capped720Fallbacks.first().contains("+bestaudio"))
    }
}

