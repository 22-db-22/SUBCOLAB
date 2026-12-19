package com.subcolab.android

import com.subcolab.android.media.AvailableFfmpegEncoders
import com.subcolab.android.media.ClipMediaInfo
import com.subcolab.android.media.CutSegment
import com.subcolab.android.media.FfmpegCutMergeEngine
import com.subcolab.android.media.MergeCompatibilityResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FfmpegCutMergeEngineTest {

    @Test
    fun parseTimestampToMs_supportsSecondsMinutesHoursAndDecimals() {
        assertEquals(45_000L, FfmpegCutMergeEngine.parseTimestampToMs("45"))
        assertEquals(90_000L, FfmpegCutMergeEngine.parseTimestampToMs("01:30"))
        assertEquals(90_500L, FfmpegCutMergeEngine.parseTimestampToMs("01:30.5"))
        assertEquals(3_723_000L, FfmpegCutMergeEngine.parseTimestampToMs("01:02:03"))
        assertEquals(0L, FfmpegCutMergeEngine.parseTimestampToMs("00:00:00"))
        assertNull(FfmpegCutMergeEngine.parseTimestampToMs("-5"))
        assertNull(FfmpegCutMergeEngine.parseTimestampToMs("01:65"))
        assertNull(FfmpegCutMergeEngine.parseTimestampToMs("abc"))
    }

    @Test
    fun formatMsToHms_andCompact_formatCleanly() {
        assertEquals("00:01:30", FfmpegCutMergeEngine.formatMsToHms(90_000L))
        assertEquals("01:02:03", FfmpegCutMergeEngine.formatMsToHms(3_723_000L))
        assertEquals("1:30", FfmpegCutMergeEngine.formatMsToCompact(90_000L))
        assertEquals("1:02:03", FfmpegCutMergeEngine.formatMsToCompact(3_723_000L))
    }

    @Test
    fun validateCutRange_rejectsInvalidOrTooShortRanges() {
        val (valid, err) = FfmpegCutMergeEngine.validateCutRange("00:10", "00:25", 60_000L)
        assertNull(err)
        assertEquals(10_000L to 25_000L, valid)

        assertNotNull(FfmpegCutMergeEngine.validateCutRange("00:30", "00:20", 60_000L).second)
        assertNotNull(FfmpegCutMergeEngine.validateCutRange("00:10", "00:10.2", 60_000L).second)
        assertNotNull(FfmpegCutMergeEngine.validateCutRange("01:10", "01:20", 60_000L).second)
    }

    @Test
    fun inspectCompatibility_detectsMatchingAndMismatchedVideoClips() {
        val a = ClipMediaInfo(
            uriString = "file:///a.mp4",
            displayName = "a.mp4",
            isVideo = true,
            containerExt = "mp4",
            videoCodec = "avc",
            audioCodec = "mp4a-latm",
            width = 1280,
            height = 720,
            fps = 30f,
            audioSampleRate = 48_000,
            audioChannels = 2,
        )
        val bMatching = a.copy(uriString = "file:///b.mp4", displayName = "b.mp4", fps = 29.97f)
        val cMismatch = a.copy(
            uriString = "file:///c.mp4",
            displayName = "c.mp4",
            videoCodec = "hevc",
            width = 1920,
            height = 1080,
            audioSampleRate = 44_100,
        )

        assertEquals(MergeCompatibilityResult.NotEnoughClips, FfmpegCutMergeEngine.inspectCompatibility(listOf(a), true))
        assertEquals(MergeCompatibilityResult.Compatible, FfmpegCutMergeEngine.inspectCompatibility(listOf(a, bMatching), true))

        val mismatch = FfmpegCutMergeEngine.inspectCompatibility(listOf(a, cMismatch), true)
        assertTrue(mismatch is MergeCompatibilityResult.Mismatch)
        val reasons = (mismatch as MergeCompatibilityResult.Mismatch).reasons
        assertTrue(reasons.any { it.contains("Video codec", ignoreCase = true) })
        assertTrue(reasons.any { it.contains("Resolution", ignoreCase = true) })
        assertTrue(reasons.any { it.contains("sample rate", ignoreCase = true) })
    }

    @Test
    fun buildCutArgs_defaultsToLosslessStreamCopy() {
        val args = FfmpegCutMergeEngine.buildCutArgs(
            inputPath = "/tmp/in.mp4",
            outputPath = "/tmp/out.mp4",
            startMs = 5_000L,
            endMs = 20_000L,
            exactReencode = false,
            isVideo = true,
            encoders = AvailableFfmpegEncoders(setOf("libx264", "aac")),
        )
        assertTrue(args.contains("-c"))
        assertTrue(args.contains("copy"))
        // Fast seek before -i
        assertTrue(args.indexOf("-ss") < args.indexOf("-i"))
        assertFalse(args.contains("libx264"))
    }

    @Test
    fun buildCutArgs_exactReencodeSeeksAfterInputAndPicksLightestEncoder() {
        val args = FfmpegCutMergeEngine.buildCutArgs(
            inputPath = "/tmp/in.mp4",
            outputPath = "/tmp/out.mp4",
            startMs = 5_000L,
            endMs = 20_000L,
            exactReencode = true,
            isVideo = true,
            encoders = AvailableFfmpegEncoders(setOf("h264_mediacodec", "libx264", "aac")),
        )
        assertTrue(args.indexOf("-ss") > args.indexOf("-i"))
        assertTrue(args.contains("h264_mediacodec"))
        assertTrue(args.contains("aac"))
    }

    @Test
    fun buildConcatCopyArgs_andListEscaping_preventSilentReencode() {
        val listContent = FfmpegCutMergeEngine.buildConcatListContent(listOf("/tmp/a'b.mp4", "/tmp/c.mp4"))
        assertTrue(listContent.contains("file '/tmp/a'\\''b.mp4'"))
        assertTrue(listContent.contains("file '/tmp/c.mp4'"))

        val args = FfmpegCutMergeEngine.buildConcatCopyArgs("/tmp/concat.txt", "/tmp/out.mp4", true)
        assertTrue(args.contains("concat"))
        assertTrue(args.contains("-c"))
        assertTrue(args.contains("copy"))
        assertFalse(args.contains("-filter_complex"))
    }

    @Test
    fun buildConcatReencodeArgs_normalizesMixedVp9OpusAndH264AacAndSynthesizesMissingAudio() {
        val vp9Opus = ClipMediaInfo(
            uriString = "file:///vp9.webm",
            displayName = "vp9.webm",
            isVideo = true,
            containerExt = "webm",
            videoCodec = "vp9",
            audioCodec = "opus",
            width = 1920,
            height = 1080,
            fps = 29.97f,
            durationMs = 10_000L,
            hasVideoStream = true,
            hasAudioStream = true,
        )
        val silentH264 = ClipMediaInfo(
            uriString = "file:///silent.mp4",
            displayName = "silent.mp4",
            isVideo = true,
            containerExt = "mp4",
            videoCodec = "avc",
            audioCodec = null,
            width = 1280,
            height = 720,
            fps = 30f,
            durationMs = 5_500L,
            hasVideoStream = true,
            hasAudioStream = false,
        )
        val args = FfmpegCutMergeEngine.buildConcatReencodeArgs(
            inputPaths = listOf("/tmp/vp9.webm", "/tmp/silent.mp4"),
            outputPath = "/tmp/merged.mp4",
            isVideo = true,
            targetWidth = 1280,
            targetHeight = 720,
            encoders = AvailableFfmpegEncoders(setOf("h264_mediacodec", "libx264", "aac")),
            targetFps = 30f,
            clipInfos = listOf(vp9Opus, silentH264),
        )
        val fcIdx = args.indexOf("-filter_complex")
        assertTrue(fcIdx >= 0)
        val filterGraph = args[fcIdx + 1]
        assertTrue(filterGraph.contains("setsar=1,fps=30,format=yuv420p,setpts=PTS-STARTPTS[v0]"))
        assertTrue(filterGraph.contains("aformat=sample_fmts=fltp:sample_rates=48000:channel_layouts=stereo,aresample=async=1:first_pts=0,asetpts=PTS-STARTPTS[a0]"))
        assertTrue(filterGraph.contains("anullsrc=channel_layout=stereo:sample_rate=48000,atrim=0:5.500,asetpts=PTS-STARTPTS[a1]"))
        assertTrue(filterGraph.contains("[v0][a0][v1][a1]concat=n=2:v=1:a=1[vout][aout]"))
        // Complex concat re-encodes prefer software libx264 over h264_mediacodec
        assertTrue(args.contains("libx264"))
        assertFalse(args.contains("h264_mediacodec"))
        assertTrue(args.contains("-max_muxing_queue_size"))
        assertTrue(args.contains("1024"))
        assertTrue(args.contains("+faststart"))
    }

    @Test
    fun validateCutSegments_andCustomFilenameSanitizationAndDedup() {
        val good = listOf(
            CutSegment(startRaw = "00:00", endRaw = "00:10"),
            CutSegment(startRaw = "00:15", endRaw = "00:30"),
        )
        val (validated, err) = FfmpegCutMergeEngine.validateCutSegments(good, durationMs = 60_000L)
        assertNull(err)
        assertEquals(2, validated!!.size)

        val bad = listOf(
            CutSegment(startRaw = "00:00", endRaw = "00:10"),
            CutSegment(startRaw = "00:20", endRaw = "01:15"),
        )
        val (badRes, badErr) = FfmpegCutMergeEngine.validateCutSegments(bad, durationMs = 60_000L)
        assertNull(badRes)
        assertTrue(badErr!!.contains("Segment #2"))

        assertEquals("clip_a_b_c", FfmpegCutMergeEngine.sanitizeCustomFileStem("""clip:a/b*c""", "fallback"))
        assertEquals("safe_fallback", FfmpegCutMergeEngine.sanitizeCustomFileStem("   ///   ", "safe_fallback"))

        val existing = setOf("Intro.mp4", "intro_1.mp4")
        assertEquals("Intro_2.mp4", FfmpegCutMergeEngine.resolveUniqueFileName("Intro", "mp4", existing))
        assertEquals("Outro.m4a", FfmpegCutMergeEngine.resolveUniqueFileName("Outro", ".M4A", existing))
    }
}
