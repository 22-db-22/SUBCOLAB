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
    AUDIOBOOKS,
    PODCASTS,
    AUDIO,
}

object MainTabLayout {

    /**
     * Builds the ordered visible tab list:
     * `[(CANCELLED_ERROR?), (FFMPEG?), GENERAL, VIDEOS, AUDIOBOOKS, PODCASTS, AUDIO(Music)]`.
     */
    fun computeVisibleTabs(
        hasCancelledOrError: Boolean,
        showFfmpegTab: Boolean,
    ): List<MainTab> {
        return buildList(capacity = 7) {
            if (hasCancelledOrError) add(MainTab.CANCELLED_ERROR)
            if (showFfmpegTab) add(MainTab.FFMPEG)
            add(MainTab.GENERAL)
            add(MainTab.VIDEOS)
            add(MainTab.AUDIOBOOKS)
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

/**
 * Unified destination keys for the single flattened `HorizontalPager` in `HomeScreen`:
 * `[(CANCELLED_ERROR?), (FFMPEG?), GENERAL, VIDEOS, PODCASTS, AUDIO(RECENT..ARTISTS)]`.
 *
 * Every top-level tab and Audio sub-tab has a stable key independent of list index so
 * inserting or hiding dynamic left-side tabs never shifts the active screen.
 */
sealed interface PagerDestination {
    val stableKey: String
    val topTab: MainTab

    data object CancelledError : PagerDestination {
        override val stableKey: String = "CANCELLED_ERROR"
        override val topTab: MainTab = MainTab.CANCELLED_ERROR
    }

    data object Ffmpeg : PagerDestination {
        override val stableKey: String = "FFMPEG"
        override val topTab: MainTab = MainTab.FFMPEG
    }

    data object General : PagerDestination {
        override val stableKey: String = "GENERAL"
        override val topTab: MainTab = MainTab.GENERAL
    }

    data object Videos : PagerDestination {
        override val stableKey: String = "VIDEOS"
        override val topTab: MainTab = MainTab.VIDEOS
    }

    data object Audiobooks : PagerDestination {
        override val stableKey: String = "AUDIOBOOKS"
        override val topTab: MainTab = MainTab.AUDIOBOOKS
    }

    data object Podcasts : PagerDestination {
        override val stableKey: String = "PODCASTS"
        override val topTab: MainTab = MainTab.PODCASTS
    }

    data class Audio(val mode: AudioBrowseMode) : PagerDestination {
        override val stableKey: String = "AUDIO_${mode.name}"
        override val topTab: MainTab = MainTab.AUDIO
    }
}

object UnifiedPagerLayout {

    /**
     * Builds the ordered flattened pager list:
     * `[(CANCELLED_ERROR?), (FFMPEG?), GENERAL, VIDEOS, AUDIOBOOKS, PODCASTS, Audio(RECENT)..Audio(ARTISTS)]`.
     */
    fun computePages(
        hasCancelledOrError: Boolean,
        showFfmpegTab: Boolean,
    ): List<PagerDestination> {
        val audioModes = AudioBrowseMode.entries
        return buildList(capacity = 6 + audioModes.size) {
            if (hasCancelledOrError) add(PagerDestination.CancelledError)
            if (showFfmpegTab) add(PagerDestination.Ffmpeg)
            add(PagerDestination.General)
            add(PagerDestination.Videos)
            add(PagerDestination.Audiobooks)
            add(PagerDestination.Podcasts)
            audioModes.forEach { mode ->
                add(PagerDestination.Audio(mode))
            }
        }
    }

    /**
     * Tapping a top-level tab resolves to its default destination; tapping `AUDIO` (Music)
     * always lands on `Audio(RECENT)`.
     */
    fun defaultDestinationFor(tab: MainTab): PagerDestination = when (tab) {
        MainTab.CANCELLED_ERROR -> PagerDestination.CancelledError
        MainTab.FFMPEG -> PagerDestination.Ffmpeg
        MainTab.GENERAL -> PagerDestination.General
        MainTab.VIDEOS -> PagerDestination.Videos
        MainTab.AUDIOBOOKS -> PagerDestination.Audiobooks
        MainTab.PODCASTS -> PagerDestination.Podcasts
        MainTab.AUDIO -> PagerDestination.Audio(AudioBrowseMode.RECENT)
    }

    /**
     * Keeps [current] pinned if still present in [pages]; otherwise falls back to `GENERAL`
     * (or the first available page).
     */
    fun resolveSafeDestination(
        current: PagerDestination,
        pages: List<PagerDestination>,
    ): PagerDestination {
        if (current in pages) return current
        return if (PagerDestination.General in pages) PagerDestination.General else pages.first()
    }

    /**
     * Resolves the pager index for [destination] inside [pages], falling back to `GENERAL`.
     */
    fun pageIndexOf(
        destination: PagerDestination,
        pages: List<PagerDestination>,
    ): Int {
        val exact = pages.indexOf(destination)
        if (exact >= 0) return exact
        return pages.indexOf(PagerDestination.General).coerceAtLeast(0)
    }

    /**
     * Maps any [destination] (including all 5 `Audio(*)` sub-tabs) to its top-tab bar index.
     */
    fun topTabIndexOf(
        destination: PagerDestination,
        visibleTopTabs: List<MainTab>,
    ): Int = MainTabLayout.pageIndexOf(destination.topTab, visibleTopTabs)

    /**
     * Returns the horizontal translation fraction (`0f..1f` of viewport width) for the stationary
     * Audio header overlay:
     * - `null` when completely off-screen (on `PODCASTS` or further left) so it isn't composed.
     * - `0f` when on any `Audio(*)` page so it stays stationary while sliding between sub-tabs.
     * - `(0f..1f)` during the `PODCASTS <-> Audio(RECENT)` drag so it tracks the finger 1:1.
     */
    fun audioHeaderTranslationFraction(
        currentPage: Int,
        currentPageOffsetFraction: Float,
        pages: List<PagerDestination>,
    ): Float? {
        val firstAudioIdx = pages.indexOf(PagerDestination.Audio(AudioBrowseMode.RECENT))
        if (firstAudioIdx < 0) return null
        val pos = currentPage + currentPageOffsetFraction
        return when {
            pos >= firstAudioIdx -> 0f
            pos <= firstAudioIdx - 1f -> null
            else -> (firstAudioIdx - pos).coerceIn(0f, 1f)
        }
    }

    /**
     * Continuous active sub-tab index (`0f..4f`) across `RECENT..ARTISTS` derived directly
     * from the pager's live drag offset so the indicator glides smoothly under the finger.
     */
    fun audioSubTabContinuousIndex(
        currentPage: Int,
        currentPageOffsetFraction: Float,
        pages: List<PagerDestination>,
    ): Float {
        val firstAudioIdx = pages.indexOf(PagerDestination.Audio(AudioBrowseMode.RECENT))
        if (firstAudioIdx < 0) return 0f
        val maxIdx = (AudioBrowseMode.entries.size - 1).coerceAtLeast(0).toFloat()
        return (currentPage + currentPageOffsetFraction - firstAudioIdx).coerceIn(0f, maxIdx)
    }
}
