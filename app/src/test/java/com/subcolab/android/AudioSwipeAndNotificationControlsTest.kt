package com.subcolab.android

import com.subcolab.android.model.AudioBrowseMode
import com.subcolab.android.model.MainTab
import com.subcolab.android.model.MainTabLayout
import com.subcolab.android.model.PagerDestination
import com.subcolab.android.model.UnifiedPagerLayout
import com.subcolab.android.player.MusicPlaybackController
import com.subcolab.android.service.SubcolabForegroundService
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioSwipeAndNotificationControlsTest {

    @Test
    fun unifiedPager_ordersDynamicLeftTabsTopTabsAndAllFiveAudioSubTabs() {
        val expectedAudio = AudioBrowseMode.entries.map { PagerDestination.Audio(it) }

        val base = UnifiedPagerLayout.computePages(
            hasCancelledOrError = false,
            showFfmpegTab = false,
        )
        assertEquals(
            listOf(
                PagerDestination.General,
                PagerDestination.Videos,
                PagerDestination.Audiobooks,
                PagerDestination.Podcasts,
            ) + expectedAudio,
            base,
        )

        val withFfmpeg = UnifiedPagerLayout.computePages(
            hasCancelledOrError = false,
            showFfmpegTab = true,
        )
        assertEquals(
            listOf(
                PagerDestination.Ffmpeg,
                PagerDestination.General,
                PagerDestination.Videos,
                PagerDestination.Audiobooks,
                PagerDestination.Podcasts,
            ) + expectedAudio,
            withFfmpeg,
        )

        val withBoth = UnifiedPagerLayout.computePages(
            hasCancelledOrError = true,
            showFfmpegTab = true,
        )
        assertEquals(
            listOf(
                PagerDestination.CancelledError,
                PagerDestination.Ffmpeg,
                PagerDestination.General,
                PagerDestination.Videos,
                PagerDestination.Audiobooks,
                PagerDestination.Podcasts,
            ) + expectedAudio,
            withBoth,
        )

        // Every destination has a unique stable key
        assertEquals(withBoth.size, withBoth.map { it.stableKey }.toSet().size)
    }

    @Test
    fun unifiedPager_mapsAllAudioSubTabsToAudioTopTabAndStaysPinnedWhenLeftTabsShift() {
        val topWithoutDynamic = MainTabLayout.computeVisibleTabs(
            hasCancelledOrError = false,
            showFfmpegTab = false,
        )
        val topWithBoth = MainTabLayout.computeVisibleTabs(
            hasCancelledOrError = true,
            showFfmpegTab = true,
        )
        val pagesWithoutDynamic = UnifiedPagerLayout.computePages(
            hasCancelledOrError = false,
            showFfmpegTab = false,
        )
        val pagesWithBoth = UnifiedPagerLayout.computePages(
            hasCancelledOrError = true,
            showFfmpegTab = true,
        )

        for (mode in AudioBrowseMode.entries) {
            val dest = PagerDestination.Audio(mode)
            assertEquals(MainTab.AUDIO, dest.topTab)
            assertEquals(
                topWithoutDynamic.indexOf(MainTab.AUDIO),
                UnifiedPagerLayout.topTabIndexOf(dest, topWithoutDynamic),
            )
            assertEquals(
                topWithBoth.indexOf(MainTab.AUDIO),
                UnifiedPagerLayout.topTabIndexOf(dest, topWithBoth),
            )
        }

        // Staying on Audio(FOLDERS) when BOTH dynamic left-side tabs appear/disappear
        val folders = PagerDestination.Audio(AudioBrowseMode.FOLDERS)
        assertEquals(folders, UnifiedPagerLayout.resolveSafeDestination(folders, pagesWithBoth))
        assertEquals(6, UnifiedPagerLayout.pageIndexOf(folders, pagesWithoutDynamic))
        assertEquals(8, UnifiedPagerLayout.pageIndexOf(folders, pagesWithBoth))
        assertEquals(folders, UnifiedPagerLayout.resolveSafeDestination(folders, pagesWithoutDynamic))

        // If dynamic FFmpeg tab disappears while selected, fall back safely to GENERAL
        assertEquals(
            PagerDestination.General,
            UnifiedPagerLayout.resolveSafeDestination(PagerDestination.Ffmpeg, pagesWithoutDynamic),
        )
        assertEquals(0, UnifiedPagerLayout.pageIndexOf(PagerDestination.General, pagesWithoutDynamic))
    }

    @Test
    fun tappingAudioLandsOnRecent_andSwipingRightMovesDirectlyToPodcasts() {
        val audioDefault = UnifiedPagerLayout.defaultDestinationFor(MainTab.AUDIO)
        assertEquals(PagerDestination.Audio(AudioBrowseMode.RECENT), audioDefault)

        for (hasError in listOf(false, true)) {
            for (showFfmpeg in listOf(false, true)) {
                val pages = UnifiedPagerLayout.computePages(hasError, showFfmpeg)
                val recentIdx = UnifiedPagerLayout.pageIndexOf(audioDefault, pages)
                val podcastsIdx = UnifiedPagerLayout.pageIndexOf(PagerDestination.Podcasts, pages)
                assertEquals("Podcasts must sit immediately left of Audio(RECENT)", podcastsIdx + 1, recentIdx)
            }
        }
    }

    @Test
    fun audioHeaderTranslationAndSubTabIndicator_trackFingerContinuously() {
        val pages = UnifiedPagerLayout.computePages(
            hasCancelledOrError = true,
            showFfmpegTab = false,
        )
        val podcastsIdx = UnifiedPagerLayout.pageIndexOf(PagerDestination.Podcasts, pages)
        val recentIdx = UnifiedPagerLayout.pageIndexOf(PagerDestination.Audio(AudioBrowseMode.RECENT), pages)
        val allSongsIdx = UnifiedPagerLayout.pageIndexOf(PagerDestination.Audio(AudioBrowseMode.ALL_SONGS), pages)
        val artistsIdx = UnifiedPagerLayout.pageIndexOf(PagerDestination.Audio(AudioBrowseMode.ARTISTS), pages)

        // Completely hidden on Podcasts and further left
        assertNull(UnifiedPagerLayout.audioHeaderTranslationFraction(podcastsIdx, 0f, pages))
        assertNull(UnifiedPagerLayout.audioHeaderTranslationFraction(podcastsIdx - 1, 0f, pages))

        // Slides 1:1 with Audio(RECENT) across Podcasts <-> Audio(RECENT)
        val midFromPodcasts = UnifiedPagerLayout.audioHeaderTranslationFraction(podcastsIdx, 0.4f, pages)
        assertNotNull(midFromPodcasts)
        assertEquals(0.6f, midFromPodcasts!!, 0.0001f)

        val midFromRecent = UnifiedPagerLayout.audioHeaderTranslationFraction(recentIdx, -0.25f, pages)
        assertNotNull(midFromRecent)
        assertEquals(0.25f, midFromRecent!!, 0.0001f)

        // Stationary on all Audio sub-tabs
        assertEquals(0f, UnifiedPagerLayout.audioHeaderTranslationFraction(recentIdx, 0f, pages)!!, 0.0001f)
        assertEquals(0f, UnifiedPagerLayout.audioHeaderTranslationFraction(allSongsIdx, 0.5f, pages)!!, 0.0001f)
        assertEquals(0f, UnifiedPagerLayout.audioHeaderTranslationFraction(artistsIdx, 0f, pages)!!, 0.0001f)

        // Continuous sub-tab indicator clamps at edges and glides across 0..4
        assertEquals(0f, UnifiedPagerLayout.audioSubTabContinuousIndex(podcastsIdx, 0.3f, pages), 0.0001f)
        assertEquals(0f, UnifiedPagerLayout.audioSubTabContinuousIndex(recentIdx, -0.4f, pages), 0.0001f)
        assertEquals(0.35f, UnifiedPagerLayout.audioSubTabContinuousIndex(recentIdx, 0.35f, pages), 0.0001f)
        assertEquals(1.6f, UnifiedPagerLayout.audioSubTabContinuousIndex(allSongsIdx, 0.6f, pages), 0.0001f)
        assertEquals(4f, UnifiedPagerLayout.audioSubTabContinuousIndex(artistsIdx, 0.2f, pages), 0.0001f)
    }

    @Test
    fun notificationSeekCustomActions_andCompactIndicesAreSafe() {
        assertEquals(
            "com.subcolab.android.action.SEEK_BACK_10S",
            SubcolabForegroundService.ACTION_SEEK_BACK_10S,
        )
        assertEquals(
            "com.subcolab.android.action.SEEK_FORWARD_10S",
            SubcolabForegroundService.ACTION_SEEK_FORWARD_10S,
        )
        assertEquals(
            -MusicPlaybackController.SKIP_STEP_MS,
            SubcolabForegroundService.resolveSeekDeltaForAction(SubcolabForegroundService.ACTION_SEEK_BACK_10S),
        )
        assertEquals(
            MusicPlaybackController.SKIP_STEP_MS,
            SubcolabForegroundService.resolveSeekDeltaForAction(SubcolabForegroundService.ACTION_SEEK_FORWARD_10S),
        )
        assertNull(SubcolabForegroundService.resolveSeekDeltaForAction("com.subcolab.android.action.UNKNOWN"))
        assertNull(SubcolabForegroundService.resolveSeekDeltaForAction(null))

        assertArrayEquals(intArrayOf(), SubcolabForegroundService.resolveCompactViewIndices(0))
        assertArrayEquals(intArrayOf(0), SubcolabForegroundService.resolveCompactViewIndices(1))
        assertArrayEquals(intArrayOf(0, 1), SubcolabForegroundService.resolveCompactViewIndices(2))
        assertArrayEquals(intArrayOf(0, 1, 2), SubcolabForegroundService.resolveCompactViewIndices(3))
        assertArrayEquals(intArrayOf(0, 1, 2), SubcolabForegroundService.resolveCompactViewIndices(4))
        assertArrayEquals(intArrayOf(1, 2, 3), SubcolabForegroundService.resolveCompactViewIndices(5))

        for (count in 0..7) {
            val indices = SubcolabForegroundService.resolveCompactViewIndices(count)
            assertTrue(indices.all { it in 0 until count })
        }
    }
}
