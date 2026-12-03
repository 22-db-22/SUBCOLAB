package com.subcolab.android.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlUnwrapperTest {

    @Test
    fun `extracts url from YouTube share text and normalizes shorts and live`() {
        val shared = "Watch this cool clip! https://www.youtube.com/shorts/dQw4w9WgXcQ?feature=share"
        assertEquals(
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            UrlUnwrapper.extractAndUnwrap(shared),
        )

        val liveUrl = "https://www.youtube.com/live/jfKfPfyJRdk?si=share123"
        assertEquals(
            "https://www.youtube.com/watch?v=jfKfPfyJRdk",
            UrlUnwrapper.extractAndUnwrap(liveUrl),
        )
    }

    @Test
    fun `unwraps google goto redirect wrapper`() {
        val wrapped = "https://www.google.com/goto?url=https%3A%2F%2Fwww.youtube.com%2Fshorts%2FabcDEF12345"
        assertEquals(
            "https://www.youtube.com/watch?v=abcDEF12345",
            UrlUnwrapper.extractAndUnwrap(wrapped),
        )
    }

    @Test
    fun `validates http and https urls`() {
        assertTrue(UrlUnwrapper.isValidVideoUrl("https://youtu.be/dQw4w9WgXcQ"))
        assertFalse(UrlUnwrapper.isValidVideoUrl("not a url"))
        assertFalse(UrlUnwrapper.isValidVideoUrl("ftp://example.com/file.mp4"))
    }

    @Test
    fun `detects explicit playlist and album urls without catching watch radio mixes`() {
        assertTrue(UrlUnwrapper.isExplicitPlaylistUrl("https://www.youtube.com/playlist?list=PL1234567890"))
        assertTrue(UrlUnwrapper.isExplicitPlaylistUrl("https://music.youtube.com/playlist?list=OLAK5uy_abc"))
        assertTrue(UrlUnwrapper.isExplicitPlaylistUrl("https://soundcloud.com/artist/sets/album-name"))
        assertTrue(UrlUnwrapper.isExplicitPlaylistUrl("https://artist.bandcamp.com/album/lofi-nights"))
        assertTrue(UrlUnwrapper.isExplicitPlaylistUrl("https://music.youtube.com/browse/VLPL1234567890"))
        assertFalse(UrlUnwrapper.isExplicitPlaylistUrl("https://music.youtube.com/browse/VLRD1234567890"))
        assertFalse(UrlUnwrapper.isExplicitPlaylistUrl("https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=RDdQw4w9WgXcQ"))
        assertFalse(UrlUnwrapper.isExplicitPlaylistUrl("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
    }
}
