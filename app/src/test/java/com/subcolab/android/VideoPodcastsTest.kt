package com.subcolab.android

import com.subcolab.android.data.AppPrivateStateStore
import com.subcolab.android.model.AudioTrackItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoPodcastsTest {

    @Test
    fun videoPodcastKey_usesNonCollidingPrefix() {
        val key = AppPrivateStateStore.videoPodcastKeyForPack("pack_123")
        assertEquals("vpack:pack_123", key)
        assertTrue(key.startsWith(AppPrivateStateStore.VIDEO_PODCAST_KEY_PREFIX))
        val matchKeys = AppPrivateStateStore.buildVideoPackMatchKeys("pack_123")
        assertTrue("vpack:pack_123" in matchKeys)
        assertTrue("pack:pack_123" in matchKeys)
    }

    @Test
    fun audioTrackItem_defaultsIsVideoFalse_andAllowsTrue() {
        val audio = AudioTrackItem(
            id = "a1",
            title = "Audio Ep",
            uriString = "file:///a.mp3",
            ext = "mp3",
        )
        val video = AudioTrackItem(
            id = "vpack:p1",
            title = "Video Ep",
            uriString = "file:///v.mp4",
            ext = "mp4",
            packId = "p1",
            isPodcast = true,
            isVideo = true,
        )
        assertFalse(audio.isVideo)
        assertTrue(video.isVideo)
        assertTrue(video.isPodcast)
    }
}
