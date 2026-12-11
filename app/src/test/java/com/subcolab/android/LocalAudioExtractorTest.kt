package com.subcolab.android.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalAudioExtractorTest {

    @Test
    fun `buildTitleSlug sanitizes display filenames cleanly`() {
        assertEquals(
            "My_Korean_Drama_Ep01",
            LocalAudioExtractor.buildTitleSlug("My Korean Drama Ep01.mp4"),
        )
        assertEquals(
            "SUBCOLAB_Local_Video",
            LocalAudioExtractor.buildTitleSlug("...mkv"),
        )
        assertEquals(
            "봄날_Spring_Day",
            LocalAudioExtractor.buildTitleSlug("봄날 Spring Day.opus"),
        )
        assertEquals(
            "तुम_ही_हो",
            LocalAudioExtractor.buildTitleSlug("तुम ही हो.mp3"),
        )
    }

    @Test
    fun `validateAudioOnlyUploadCandidate blocks raw video bin and zero-byte files`() {
        assertFalse(
            LocalAudioExtractor.validateAudioOnlyUploadCandidate(
                fileName = "movie.mp4",
                hasVideoTrack = true,
                hasAudioTrack = true,
                byteLength = 5_000_000L,
            ),
        )
        assertFalse(
            LocalAudioExtractor.validateAudioOnlyUploadCandidate(
                fileName = "fallback_raw.bin",
                hasVideoTrack = null,
                hasAudioTrack = null,
                byteLength = 2_000_000L,
            ),
        )
        assertFalse(
            LocalAudioExtractor.validateAudioOnlyUploadCandidate(
                fileName = "empty.m4a",
                hasVideoTrack = false,
                hasAudioTrack = true,
                byteLength = 0L,
            ),
        )
        assertFalse(
            LocalAudioExtractor.validateAudioOnlyUploadCandidate(
                fileName = "silent_video.mp4",
                hasVideoTrack = null,
                hasAudioTrack = null,
                byteLength = 4_000_000L,
            ),
        )

        assertTrue(
            LocalAudioExtractor.validateAudioOnlyUploadCandidate(
                fileName = "extracted_audio.m4a",
                hasVideoTrack = false,
                hasAudioTrack = true,
                byteLength = 1_500_000L,
            ),
        )
        assertTrue(
            LocalAudioExtractor.validateAudioOnlyUploadCandidate(
                fileName = "speech.opus",
                hasVideoTrack = null,
                hasAudioTrack = null,
                byteLength = 900_000L,
            ),
        )
        assertTrue(
            LocalAudioExtractor.validateAudioOnlyUploadCandidate(
                fileName = "speech.wav",
                hasVideoTrack = false,
                hasAudioTrack = true,
                byteLength = 3_000_000L,
            ),
        )
    }
}
