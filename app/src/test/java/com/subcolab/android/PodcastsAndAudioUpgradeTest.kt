package com.subcolab.android

import com.subcolab.android.data.AppPrivateStateStore
import com.subcolab.android.media.AudioLibraryScanner
import com.subcolab.android.model.AudioBrowseMode
import com.subcolab.android.model.AudioMetadataOverride
import com.subcolab.android.model.AudioTrackItem
import com.subcolab.android.model.LibraryPrefsState
import com.subcolab.android.model.PodcastResumeState
import com.subcolab.android.player.MusicPlaybackController
import com.subcolab.android.ui.screens.buildPodcastTimeSummary
import com.subcolab.android.ui.screens.formatPodcastDurationMs
import com.subcolab.android.ui.screens.formatPodcastSpeedLabel
import com.subcolab.android.util.ImageBitmapCache
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PodcastsAndAudioUpgradeTest {

    @Test
    fun `AudioBrowseMode has exact 5 single-screen tabs with Recent first`() {
        assertEquals(5, AudioBrowseMode.entries.size)
        assertEquals(AudioBrowseMode.RECENT, AudioBrowseMode.entries.first())
        assertEquals(
            listOf("Recent", "All Songs", "Folders", "Playlists", "Artists"),
            AudioBrowseMode.entries.map { it.label },
        )
    }

    @Test
    fun `applyLibraryPrefsAndFilter applies podcast, hidden, recent, and metadata prefs in-memory`() {
        val trackA = AudioTrackItem(
            id = "pack:a",
            title = "Morning Brief",
            artist = "Host One",
            durationMs = 1_800_000L,
            uriString = "file:///audio/brief.mp3",
            packId = "a",
        )
        val trackB = AudioTrackItem(
            id = "pack:b",
            title = "Midnight Groove",
            artist = "Artist Two",
            durationMs = 240_000L,
            uriString = "file:///audio/groove.opus",
            packId = "b",
        )
        val trackC = AudioTrackItem(
            id = "pack:c",
            title = "Hidden Clip",
            uriString = "file:///audio/hidden.mp3",
            packId = "c",
        )

        val keysA = AppPrivateStateStore.buildTrackMatchKeys(trackA)
        val keysB = AppPrivateStateStore.buildTrackMatchKeys(trackB)
        val keysC = AppPrivateStateStore.buildTrackMatchKeys(trackC)

        val prefs = LibraryPrefsState(
            podcastKeys = setOf("pack:a"),
            hiddenAudioKeys = setOf("pack:c"),
            podcastResume = mapOf(
                "pack:a" to PodcastResumeState(
                    positionMs = 450_000L,
                    durationMs = 1_800_000L,
                    updatedAtMs = 9_999L,
                    completed = false,
                ),
            ),
            recentTracks = mapOf("pack:b" to 8_888L),
            metadataOverrides = mapOf(
                "pack:b" to AudioMetadataOverride(title = "Midnight Groove (Remastered)"),
            ),
        )

        val raw = listOf(
            trackA.copy(matchKeys = keysA),
            trackB.copy(matchKeys = keysB),
            trackC.copy(matchKeys = keysC),
        )

        val filtered = AudioLibraryScanner.applyLibraryPrefsAndFilter(raw, prefs)

        assertEquals(2, filtered.size)
        val resolvedA = filtered.first { it.id == "pack:a" }
        val resolvedB = filtered.first { it.id == "pack:b" }

        assertTrue(resolvedA.isPodcast)
        assertEquals(450_000L, resolvedA.resumePositionMs)
        assertEquals(9_999L, resolvedA.lastPlayedAtMs)
        assertFalse(resolvedA.isPodcastCompleted)

        assertFalse(resolvedB.isPodcast)
        assertEquals("Midnight Groove (Remastered)", resolvedB.title)
        assertEquals(8_888L, resolvedB.lastPlayedAtMs)
    }

    @Test
    fun `Podcast resume threshold resets at 98 percent and rewind clamps cleanly`() {
        // Under 2s is ignored
        assertEquals(0L, AppPrivateStateStore.resolveValidResumePositionMs(1_500L, 600_000L))
        // Mid-episode resumes cleanly
        assertEquals(120_000L, AppPrivateStateStore.resolveValidResumePositionMs(120_000L, 600_000L))
        // >= 98% or < 10s left marks effectively completed (0L resume offset)
        assertEquals(0L, AppPrivateStateStore.resolveValidResumePositionMs(590_000L, 600_000L))
        assertEquals(0L, AppPrivateStateStore.resolveValidResumePositionMs(592_000L, 600_000L))

        // Auto-rewind constant must be 2-3 seconds and clamp safely at >= 0
        val rewindMs = MusicPlaybackController.PODCAST_AUTO_REWIND_MS
        assertTrue(rewindMs in 2_000L..3_000L)
        assertEquals(0L, (1_000L - rewindMs).coerceAtLeast(0L))
        assertEquals(120_000L - rewindMs, (120_000L - rewindMs).coerceAtLeast(0L))
    }

    @Test
    fun `Podcast formatting helpers handle HH MM SS, MM SS, and zero-duration guards`() {
        assertEquals("0:00", formatPodcastDurationMs(0L))
        assertEquals("14:22", formatPodcastDurationMs((14 * 60 + 22) * 1000L))
        assertEquals("1:05:09", formatPodcastDurationMs((3600 + 5 * 60 + 9) * 1000L))

        assertEquals("Ready to play", buildPodcastTimeSummary(0L, 0L, isCompleted = false))
        assertEquals("Played", buildPodcastTimeSummary(500L, 0L, isCompleted = true))
        assertEquals("5:00 elapsed", buildPodcastTimeSummary(300_000L, 0L, isCompleted = false))
        assertEquals("0:00 • 30:00 left", buildPodcastTimeSummary(0L, 1_800_000L, isCompleted = false))
        assertEquals("10:00 • 20:00 left", buildPodcastTimeSummary(600_000L, 1_800_000L, isCompleted = false))
        assertEquals("Played • 30:00", buildPodcastTimeSummary(1_800_000L, 1_800_000L, isCompleted = true))

        assertEquals("1.0x", formatPodcastSpeedLabel(1.0f))
        assertEquals("1.25x", formatPodcastSpeedLabel(1.25f))
        assertEquals("1.5x", formatPodcastSpeedLabel(1.5f))
        assertEquals("2.0x", formatPodcastSpeedLabel(2.0f))
    }

    @Test
    fun `LibraryPrefsState serializes and deserializes recent tracks, speed, and podcast completion`() {
        val original = LibraryPrefsState(
            podcastKeys = setOf("pack:p1"),
            hiddenAudioKeys = setOf("pack:h1"),
            podcastResume = mapOf(
                "pack:p1" to PodcastResumeState(
                    positionMs = 0L,
                    durationMs = 3_600_000L,
                    updatedAtMs = 123_456L,
                    completed = true,
                ),
            ),
            recentTracks = mapOf("pack:m1" to 55_000L),
            removedRecentKeys = setOf("pack:old"),
            podcastPlaybackSpeed = 1.5f,
            musicPlaybackSpeed = 1.0f,
        )
        val parser = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
        }
        val encoded = parser.encodeToString(original)
        val decoded = parser.decodeFromString<LibraryPrefsState>(encoded)
        assertEquals(original, decoded)

        // Legacy JSON missing new fields deserializes cleanly with defaults
        val legacyDecoded = parser.decodeFromString<LibraryPrefsState>("""{"podcastKeys":["pack:legacy"]}""")
        assertEquals(setOf("pack:legacy"), legacyDecoded.podcastKeys)
        assertTrue(legacyDecoded.recentTracks.isEmpty())
        assertTrue(legacyDecoded.removedRecentKeys.isEmpty())
        assertEquals(1.0f, legacyDecoded.podcastPlaybackSpeed, 0.001f)
        assertEquals(1.0f, legacyDecoded.musicPlaybackSpeed, 0.001f)
    }

    @Test
    fun `ImageBitmapCache computes bounded heap cache ceiling and power-of-two sample sizes`() {
        assertEquals(8 * 1024 * 1024, ImageBitmapCache.computeBoundedCacheSizeBytes(32L * 1024 * 1024))
        assertEquals(16 * 1024 * 1024, ImageBitmapCache.computeBoundedCacheSizeBytes(160L * 1024 * 1024))
        assertEquals(28 * 1024 * 1024, ImageBitmapCache.computeBoundedCacheSizeBytes(512L * 1024 * 1024))

        assertEquals(1, ImageBitmapCache.calculateInSampleSize(240, 240, 240))
        assertEquals(4, ImageBitmapCache.calculateInSampleSize(1000, 1000, 200))
        assertEquals(8, ImageBitmapCache.calculateInSampleSize(2000, 2000, 200))
        assertEquals(8, ImageBitmapCache.calculateInSampleSize(3000, 1000, 200))
        assertEquals(1, ImageBitmapCache.calculateInSampleSize(0, 0, 200))
    }
}
