package com.subcolab.android.model

/**
 * Stable identifiers for the top-level tabs inside `HomeScreen`.
 * Dynamic tabs (`CANCELLED_ERROR`, `FFMPEG`) sit on the LEFT side of `GENERAL`.
 * Tracking selection by enum (never raw index) guarantees zero tab drift when
 * dynamic tabs appear or auto-hide.
 */
enum class MainTab {
    CANCELLED_ERROR,
    FFMPEG,
    GENERAL,
    VIDEOS,
    PODCASTS,
    AUDIO,
}

object MainTabLayout {

    /**
     * Builds the ordered visible tab list:
     * `[(CANCELLED_ERROR?), (FFMPEG?), GENERAL, VIDEOS, PODCASTS, AUDIO]`.
     */
    fun computeVisibleTabs(
        hasCancelledOrError: Boolean,
        showFfmpegTab: Boolean,
    ): List<MainTab> {
        return buildList(capacity = 6) {
            if (hasCancelledOrError) add(MainTab.CANCELLED_ERROR)
            if (showFfmpegTab) add(MainTab.FFMPEG)
            add(MainTab.GENERAL)
            add(MainTab.VIDEOS)
            add(MainTab.PODCASTS)
            add(MainTab.AUDIO)
        }
    }

    /**
     * Returns [currentTab] if it is still present in [visibleTabs],
     * otherwise safely falls back to [MainTab.GENERAL] (or first visible tab).
     */
    fun resolveSafeSelectedTab(
        currentTab: MainTab,
        visibleTabs: List<MainTab>,
    ): MainTab {
        if (currentTab in visibleTabs) return currentTab
        return if (MainTab.GENERAL in visibleTabs) MainTab.GENERAL else visibleTabs.first()
    }

    /**
     * Resolves the pager index for [tab] inside [visibleTabs], falling back to `GENERAL`.
     */
    fun pageIndexOf(
        tab: MainTab,
        visibleTabs: List<MainTab>,
    ): Int {
        val exact = visibleTabs.indexOf(tab)
        if (exact >= 0) return exact
        return visibleTabs.indexOf(MainTab.GENERAL).coerceAtLeast(0)
    }
}

enum class AudioSwipeDirection {
    LEFT_NEXT,
    RIGHT_PREV,
}

sealed class AudioSwipeDestination {
    data class SubTab(val mode: AudioBrowseMode) : AudioSwipeDestination()
    data class TopTab(val tab: MainTab) : AudioSwipeDestination()
    data object None : AudioSwipeDestination()
}

object AudioSwipeNavigation {
    private val orderedModes = AudioBrowseMode.entries

    /**
     * Resolves a horizontal swipe inside the `Audio` tab:
     * - Swipe LEFT (forward): `Recent -> All Songs -> Folders -> Playlists -> Artists -> next top tab (if any)`
     * - Swipe RIGHT (backward): `Artists -> Playlists -> Folders -> All Songs -> Recent -> PODCASTS`
     */
    fun resolveSwipeDestination(
        currentMode: AudioBrowseMode,
        direction: AudioSwipeDirection,
        visibleTopTabs: List<MainTab>,
    ): AudioSwipeDestination {
        val modeIdx = orderedModes.indexOf(currentMode).coerceAtLeast(0)
        return when (direction) {
            AudioSwipeDirection.LEFT_NEXT -> {
                if (modeIdx < orderedModes.lastIndex) {
                    AudioSwipeDestination.SubTab(orderedModes[modeIdx + 1])
                } else {
                    val audioIdx = visibleTopTabs.indexOf(MainTab.AUDIO)
                    val nextTab = if (audioIdx >= 0 && audioIdx < visibleTopTabs.lastIndex) {
                        visibleTopTabs[audioIdx + 1]
                    } else {
                        null
                    }
                    if (nextTab != null) AudioSwipeDestination.TopTab(nextTab) else AudioSwipeDestination.None
                }
            }
            AudioSwipeDirection.RIGHT_PREV -> {
                if (modeIdx > 0) {
                    AudioSwipeDestination.SubTab(orderedModes[modeIdx - 1])
                } else {
                    val targetTab = when {
                        MainTab.PODCASTS in visibleTopTabs -> MainTab.PODCASTS
                        else -> {
                            val audioIdx = visibleTopTabs.indexOf(MainTab.AUDIO)
                            if (audioIdx > 0) visibleTopTabs[audioIdx - 1] else null
                        }
                    }
                    if (targetTab != null) AudioSwipeDestination.TopTab(targetTab) else AudioSwipeDestination.None
                }
            }
        }
    }

    /**
     * Guards against stealing vertical LazyColumn drags: requires horizontal travel
     * to exceed [touchSlopPx] and dominate vertical movement by [ratio] (default 1.25f).
     */
    fun isHorizontalSwipeGesture(
        dx: Float,
        dy: Float,
        touchSlopPx: Float,
        ratio: Float = 1.25f,
    ): Boolean {
        val absDx = kotlin.math.abs(dx)
        val absDy = kotlin.math.abs(dy)
        return absDx > touchSlopPx && absDx > absDy * ratio
    }

    fun resolveDragDirection(totalDx: Float, thresholdPx: Float): AudioSwipeDirection? = when {
        totalDx <= -thresholdPx -> AudioSwipeDirection.LEFT_NEXT
        totalDx >= thresholdPx -> AudioSwipeDirection.RIGHT_PREV
        else -> null
    }
}

