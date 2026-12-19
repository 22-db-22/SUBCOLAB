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
