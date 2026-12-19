package com.subcolab.android

import com.subcolab.android.player.MediaFrameFallbackDecision
import com.subcolab.android.player.MpvCodecProfile
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MpvCodecAndFrameFallbackTest {

    @After
    fun tearDown() {
        MediaFrameFallbackDecision.clearForTest()
    }

    private fun buildMpegTsSample(leadingOffset: Int = 0): ByteArray {
        val bytes = ByteArray(leadingOffset + 188 * 3 + 16)
        bytes[leadingOffset] = 0x47
        bytes[leadingOffset + 188] = 0x47
        bytes[leadingOffset + 376] = 0x47
        return bytes
    }

    @Test
    fun `isMpegTsSyncBytes detects 188-byte sync cadence and rejects normal MP4 ftyp header`() {
        assertTrue(MpvCodecProfile.isMpegTsSyncBytes(buildMpegTsSample(0)))
        assertTrue(MpvCodecProfile.isMpegTsSyncBytes(buildMpegTsSample(12)))

        val mp4Header = byteArrayOf(
            0x00, 0x00, 0x00, 0x18,
            'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(),
            'i'.code.toByte(), 's'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte(),
        ) + ByteArray(400)
        assertFalse(MpvCodecProfile.isMpegTsSyncBytes(mp4Header))
        assertFalse(MpvCodecProfile.isMpegTsSyncBytes(ByteArray(32)))
        assertFalse(MpvCodecProfile.isMpegTsSyncBytes(null))
    }

    @Test
    fun `detectProactiveProfile picks SOFTWARE_FFMPEG for TS containers legacy codecs 10-bit H264 and interlaced`() {
        val tsSample = buildMpegTsSample(0)
        assertEquals(
            MpvCodecProfile.VideoDecodeProfile.SOFTWARE_FFMPEG,
            MpvCodecProfile.detectProactiveProfile("/data/vault/item_no_ext", headerBytes = tsSample),
        )
        assertEquals(
            MpvCodecProfile.VideoDecodeProfile.SOFTWARE_FFMPEG,
            MpvCodecProfile.detectProactiveProfile("file:///storage/emulated/0/Movies/stream.ts"),
        )
        assertEquals(
            MpvCodecProfile.VideoDecodeProfile.SOFTWARE_FFMPEG,
            MpvCodecProfile.detectProactiveProfile("/storage/emulated/0/clip.flv"),
        )
        assertEquals(
            MpvCodecProfile.VideoDecodeProfile.SOFTWARE_FFMPEG,
            MpvCodecProfile.detectProactiveProfile(
                sourcePath = "/storage/emulated/0/anime.mkv",
                vcodecHint = "h264",
                pixFmtHint = "yuv420p10le",
            ),
        )
        assertEquals(
            MpvCodecProfile.VideoDecodeProfile.SOFTWARE_FFMPEG,
            MpvCodecProfile.detectProactiveProfile(
                sourcePath = "/storage/emulated/0/capture.mkv",
                interlaced = true,
            ),
        )
        assertEquals(
            MpvCodecProfile.VideoDecodeProfile.HARDWARE_COPY,
            MpvCodecProfile.detectProactiveProfile(
                sourcePath = "/storage/emulated/0/Downloads/clean_video.mp4",
                headerBytes = ByteArray(512),
                vcodecHint = "h264",
                pixFmtHint = "yuv420p",
            ),
        )
    }

    @Test
    fun `log fault detectors catch MediaCodec NULL surface errors without false positives`() {
        assertTrue(
            MpvCodecProfile.shouldFallbackToSoftwareOnLog(
                "ffmpeg/video",
                "h264_mediacodec: Both surface and native_window are NULL",
            ),
        )
        assertTrue(
            MpvCodecProfile.shouldFallbackToSoftwareOnLog(
                "vd",
                "Failed to configure MediaCodec decoder",
            ),
        )
        assertTrue(
            MpvCodecProfile.shouldFallbackToSoftwareOnLog(
                "hwdec",
                "hwdec mediacodec-copy could not initialize",
            ),
        )
        assertFalse(
            MpvCodecProfile.shouldFallbackToSoftwareOnLog(
                "cplayer",
                "Playing: /storage/emulated/0/video.mp4",
            ),
        )

        val lavfOpts = MpvCodecProfile.buildDemuxerLavfOptions()
        assertTrue(lavfOpts.contains("+genpts"))
        assertTrue(lavfOpts.contains("+discardcorrupt"))
    }

    @Test
    fun `MediaFrameFallbackDecision routes MPEG-TS and failed MMR sources to ffmpeg`() {
        val mp4Path = "/storage/emulated/0/SUBCOLAB/sample.mp4"
        assertFalse(MediaFrameFallbackDecision.shouldUseFfmpegFallback(mp4Path, ByteArray(256)))

        // Even with .mp4 extension, 0x47 TS sync bytes route to ffmpeg
        assertTrue(MediaFrameFallbackDecision.shouldUseFfmpegFallback(mp4Path, buildMpegTsSample()))

        // .ts/.flv extensions route to ffmpeg immediately
        assertTrue(MediaFrameFallbackDecision.shouldUseFfmpegFallback("content://media/external/video/123.ts"))
        assertTrue(MediaFrameFallbackDecision.shouldUseFfmpegFallback("/sdcard/clip.flv"))

        // Recording a MediaMetadataRetriever failure caches fallback for subsequent scrub frames
        assertFalse(MediaFrameFallbackDecision.isMarkedFailed(mp4Path))
        MediaFrameFallbackDecision.markRetrieverFailed(mp4Path)
        assertTrue(MediaFrameFallbackDecision.isMarkedFailed(mp4Path))
        assertTrue(MediaFrameFallbackDecision.shouldUseFfmpegFallback(mp4Path, null))
    }

    @Test
    fun `resolveHwdecOption disables mediacodec-copy until a valid Surface is attached`() {
        assertEquals(
            "no",
            MpvCodecProfile.resolveHwdecOption(
                profile = MpvCodecProfile.VideoDecodeProfile.HARDWARE_COPY,
                hasValidSurface = false,
            ),
        )
        assertEquals(
            "mediacodec-copy",
            MpvCodecProfile.resolveHwdecOption(
                profile = MpvCodecProfile.VideoDecodeProfile.HARDWARE_COPY,
                hasValidSurface = true,
            ),
        )
        assertEquals(
            "no",
            MpvCodecProfile.resolveHwdecOption(
                profile = MpvCodecProfile.VideoDecodeProfile.SOFTWARE_FFMPEG,
                hasValidSurface = true,
            ),
        )
    }
}
