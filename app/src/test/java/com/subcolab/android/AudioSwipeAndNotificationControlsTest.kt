package com.subcolab.android

import com.subcolab.android.model.AudioBrowseMode
import com.subcolab.android.model.AudioSwipeDestination
import com.subcolab.android.model.AudioSwipeDirection
import com.subcolab.android.model.AudioSwipeNavigation
import com.subcolab.android.model.MainTab
import com.subcolab.android.model.MainTabLayout
import com.subcolab.android.player.MusicPlaybackController
import com.subcolab.android.service.SubcolabForegroundService
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioSwipeAndNotificationControlsTest {

    @Test
    fun swipeLeft_advancesThroughAllAudioSubTabsThenStopsAtEdge() {
        val visible = MainTabLayout.computeVisibleTabs(
            hasCancelledOrError = true,
            showFfmpegTab = true,
        )

        assertEquals(
            AudioSwipeDestination.SubTab(AudioBrowseMode.ALL_SONGS),
            AudioSwipeNavigation.resolveSwipeDestination(AudioBrowseMode.RECENT, AudioSwipeDirection.LEFT_NEXT, visible),
        )
        assertEquals(
            AudioSwipeDestination.SubTab(AudioBrowseMode.FOLDERS),
            AudioSwipeNavigation.resolveSwipeDestination(AudioBrowseMode.ALL_SONGS, AudioSwipeDirection.LEFT_NEXT, visible),
        )
        assertEquals(
            AudioSwipeDestination.SubTab(AudioBrowseMode.PLAYLISTS),
            AudioSwipeNavigation.resolveSwipeDestination(AudioBrowseMode.FOLDERS, AudioSwipeDirection.LEFT_NEXT, visible),
        )
        assertEquals(
            AudioSwipeDestination.SubTab(AudioBrowseMode.ARTISTS),
            AudioSwipeNavigation.resolveSwipeDestination(AudioBrowseMode.PLAYLISTS, AudioSwipeDirection.LEFT_NEXT, visible),
        )
        assertEquals(
            AudioSwipeDestination.None,
            AudioSwipeNavigation.resolveSwipeDestination(AudioBrowseMode.ARTISTS, AudioSwipeDirection.LEFT_NEXT, visible),
        )
    }

    @Test
    fun swipeLeft_fromArtistsPassesToNextTopTabWhenPresent() {
        val tabsWithRightNeighbor = listOf(
            MainTab.GENERAL,
            MainTab.VIDEOS,
            MainTab.PODCASTS,
            MainTab.AUDIO,
            MainTab.FFMPEG,
        )
        assertEquals(
            AudioSwipeDestination.TopTab(MainTab.FFMPEG),
            AudioSwipeNavigation.resolveSwipeDestination(
                AudioBrowseMode.ARTISTS,
                AudioSwipeDirection.LEFT_NEXT,
                tabsWithRightNeighbor,
            ),
        )
    }

    @Test
    fun swipeRight_stepsBackThroughAudioSubTabsThenToPodcastsWithDynamicLeftTabs() {
        val visibleWithDynamic = MainTabLayout.computeVisibleTabs(
            hasCancelledOrError = true,
            showFfmpegTab = true,
        )
        val visibleDefault = MainTabLayout.computeVisibleTabs(
            hasCancelledOrError = false,
            showFfmpegTab = false,
        )

        assertEquals(
            AudioSwipeDestination.SubTab(AudioBrowseMode.PLAYLISTS),
            AudioSwipeNavigation.resolveSwipeDestination(AudioBrowseMode.ARTISTS, AudioSwipeDirection.RIGHT_PREV, visibleWithDynamic),
        )
        assertEquals(
            AudioSwipeDestination.SubTab(AudioBrowseMode.FOLDERS),
            AudioSwipeNavigation.resolveSwipeDestination(AudioBrowseMode.PLAYLISTS, AudioSwipeDirection.RIGHT_PREV, visibleWithDynamic),
        )
        assertEquals(
            AudioSwipeDestination.SubTab(AudioBrowseMode.ALL_SONGS),
            AudioSwipeNavigation.resolveSwipeDestination(AudioBrowseMode.FOLDERS, AudioSwipeDirection.RIGHT_PREV, visibleWithDynamic),
        )
        assertEquals(
            AudioSwipeDestination.SubTab(AudioBrowseMode.RECENT),
            AudioSwipeNavigation.resolveSwipeDestination(AudioBrowseMode.ALL_SONGS, AudioSwipeDirection.RIGHT_PREV, visibleWithDynamic),
        )
        assertEquals(
            AudioSwipeDestination.TopTab(MainTab.PODCASTS),
            AudioSwipeNavigation.resolveSwipeDestination(AudioBrowseMode.RECENT, AudioSwipeDirection.RIGHT_PREV, visibleWithDynamic),
        )
        assertEquals(
            AudioSwipeDestination.TopTab(MainTab.PODCASTS),
            AudioSwipeNavigation.resolveSwipeDestination(AudioBrowseMode.RECENT, AudioSwipeDirection.RIGHT_PREV, visibleDefault),
        )
    }

    @Test
    fun horizontalSwipeGuard_ignoresVerticalScrollAndSubSlopDrags() {
        val slop = 24f
        assertFalse(AudioSwipeNavigation.isHorizontalSwipeGesture(dx = 10f, dy = 0f, touchSlopPx = slop))
        assertFalse(AudioSwipeNavigation.isHorizontalSwipeGesture(dx = 30f, dy = 40f, touchSlopPx = slop))
        assertFalse(AudioSwipeNavigation.isHorizontalSwipeGesture(dx = 30f, dy = 28f, touchSlopPx = slop))
        assertTrue(AudioSwipeNavigation.isHorizontalSwipeGesture(dx = 40f, dy = 10f, touchSlopPx = slop))
        assertTrue(AudioSwipeNavigation.isHorizontalSwipeGesture(dx = -40f, dy = -10f, touchSlopPx = slop))

        assertEquals(AudioSwipeDirection.LEFT_NEXT, AudioSwipeNavigation.resolveDragDirection(-60f, thresholdPx = 48f))
        assertEquals(AudioSwipeDirection.RIGHT_PREV, AudioSwipeNavigation.resolveDragDirection(60f, thresholdPx = 48f))
        assertNull(AudioSwipeNavigation.resolveDragDirection(20f, thresholdPx = 48f))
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
