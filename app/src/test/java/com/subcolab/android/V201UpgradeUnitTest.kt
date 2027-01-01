package com.subcolab.android

import com.subcolab.android.media.BatchListEngine
import com.subcolab.android.media.DownloadErrorDiagnosis
import com.subcolab.android.media.SmartDownloadExecutor
import com.subcolab.android.model.AudioBrowseMode
import com.subcolab.android.model.ColdLaunchStateResolver
import com.subcolab.android.model.ColdLaunchUiState
import com.subcolab.android.model.DownloadDestinationRouter
import com.subcolab.android.model.LibraryPrefsState
import com.subcolab.android.model.MainTab
import com.subcolab.android.model.MediaDownloadDestination
import com.subcolab.android.model.MoveDestinationResolver
import com.subcolab.android.model.MoveDestinationSelection
import com.subcolab.android.model.MoveDestinationTab
import com.subcolab.android.model.MoveItemKind
import com.subcolab.android.model.PagerDestination
import com.subcolab.android.model.PodcastFolder
import com.subcolab.android.util.UrlUnwrapper
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class V201UpgradeUnitTest {

    private val videoFolders = listOf(
        PodcastFolder(id = "vf_root", name = "Series"),
        PodcastFolder(id = "vf_child", name = "Season 1", parentFolderId = "vf_root"),
        PodcastFolder(id = "vf_grand", name = "Favorites", parentFolderId = "vf_child"),
        PodcastFolder(id = "vf_other", name = "Docs"),
    )

    private val podcastFolders = listOf(
        PodcastFolder(id = "pf_tech", name = "Tech"),
        PodcastFolder(id = "pf_news", name = "Daily News", parentFolderId = "pf_tech"),
    )

    @Test
    fun moveDestinationResolver_validTabsByKind() {
        assertEquals(
            listOf(MoveDestinationTab.AUDIO, MoveDestinationTab.PODCASTS, MoveDestinationTab.AUDIOBOOKS),
            MoveDestinationResolver.validTabsFor(MoveItemKind.AUDIO),
        )
        assertEquals(
            listOf(MoveDestinationTab.VIDEOS, MoveDestinationTab.PODCASTS),
            MoveDestinationResolver.validTabsFor(MoveItemKind.VIDEO),
        )
        assertEquals(
            listOf(MoveDestinationTab.VIDEOS),
            MoveDestinationResolver.validTabsFor(MoveItemKind.VIDEO_FOLDER),
        )
        assertEquals(
            listOf(MoveDestinationTab.PODCASTS),
            MoveDestinationResolver.validTabsFor(MoveItemKind.PODCAST_FOLDER),
        )
    }

    @Test
    fun moveDestinationResolver_preventsFolderCyclesAndCrossTabFolderMoves() {
        // Cannot move folder into itself or its own descendant
        assertFalse(
            MoveDestinationResolver.canMoveTo(
                kind = MoveItemKind.VIDEO_FOLDER,
                target = MoveDestinationSelection(MoveDestinationTab.VIDEOS, "vf_root"),
                videoFolders = videoFolders,
                podcastFolders = podcastFolders,
                movingFolderId = "vf_root",
            ),
        )
        assertFalse(
            MoveDestinationResolver.canMoveTo(
                kind = MoveItemKind.VIDEO_FOLDER,
                target = MoveDestinationSelection(MoveDestinationTab.VIDEOS, "vf_grand"),
                videoFolders = videoFolders,
                podcastFolders = podcastFolders,
                movingFolderId = "vf_root",
            ),
        )
        // Can move to sibling folder or root
        assertTrue(
            MoveDestinationResolver.canMoveTo(
                kind = MoveItemKind.VIDEO_FOLDER,
                target = MoveDestinationSelection(MoveDestinationTab.VIDEOS, "vf_other"),
                videoFolders = videoFolders,
                podcastFolders = podcastFolders,
                movingFolderId = "vf_root",
            ),
        )
        assertTrue(
            MoveDestinationResolver.canMoveTo(
                kind = MoveItemKind.VIDEO_FOLDER,
                target = MoveDestinationSelection(MoveDestinationTab.VIDEOS, null),
                videoFolders = videoFolders,
                podcastFolders = podcastFolders,
                movingFolderId = "vf_child",
            ),
        )
        // Cannot move video folder into Podcasts tab
        assertFalse(
            MoveDestinationResolver.canMoveTo(
                kind = MoveItemKind.VIDEO_FOLDER,
                target = MoveDestinationSelection(MoveDestinationTab.PODCASTS, "pf_tech"),
                videoFolders = videoFolders,
                podcastFolders = podcastFolders,
                movingFolderId = "vf_other",
            ),
        )
        // validFolderTargets excludes self & descendants
        val validIds = MoveDestinationResolver.validFolderTargets(
            kind = MoveItemKind.VIDEO_FOLDER,
            tab = MoveDestinationTab.VIDEOS,
            videoFolders = videoFolders,
            podcastFolders = podcastFolders,
            movingFolderId = "vf_root",
        ).map { it.id }
        assertEquals(listOf("vf_other"), validIds)
    }

    @Test
    fun coldLaunchStateResolver_ignoresUnknownAndTransientTabs() {
        assertEquals(MainTab.GENERAL, ColdLaunchStateResolver.restoreTopTab("BOOKS"))
        assertEquals(MainTab.GENERAL, ColdLaunchStateResolver.restoreTopTab("UNKNOWN_TAB"))
        assertEquals(MainTab.GENERAL, ColdLaunchStateResolver.restoreTopTab(MainTab.CANCELLED_ERROR.name))
        assertEquals(MainTab.GENERAL, ColdLaunchStateResolver.restoreTopTab(MainTab.FFMPEG.name))
        assertEquals(MainTab.PODCASTS, ColdLaunchStateResolver.restoreTopTab("podcasts"))

        assertEquals(AudioBrowseMode.RECENT, ColdLaunchStateResolver.restoreAudioSubTab(null))
        assertEquals(AudioBrowseMode.RECENT, ColdLaunchStateResolver.restoreAudioSubTab("EBOOKS"))
        assertEquals(AudioBrowseMode.PLAYLISTS, ColdLaunchStateResolver.restoreAudioSubTab("PLAYLISTS"))

        val sanitized = ColdLaunchStateResolver.sanitizeForSave(
            raw = ColdLaunchUiState(
                lastTabName = MainTab.FFMPEG.name,
                lastAudioSubTabName = AudioBrowseMode.ARTISTS.name,
            ),
            previousTabName = MainTab.VIDEOS.name,
        )
        assertEquals(MainTab.VIDEOS.name, sanitized.lastTabName)
        assertEquals(AudioBrowseMode.ARTISTS.name, sanitized.lastAudioSubTabName)

        assertEquals(
            PagerDestination.Audio(AudioBrowseMode.ALL_SONGS),
            ColdLaunchStateResolver.restoreDestination(
                ColdLaunchUiState(
                    lastTabName = MainTab.AUDIO.name,
                    lastAudioSubTabName = AudioBrowseMode.ALL_SONGS.name,
                ),
            ),
        )
        assertEquals(
            "pf_news",
            ColdLaunchStateResolver.restoreFolderId("pf_news", podcastFolders),
        )
        assertNull(
            ColdLaunchStateResolver.restoreFolderId("deleted_folder_id", podcastFolders),
        )
    }

    @Test
    fun libraryPrefsJson_ignoresUnknownLegacyKeys() {
        val json = Json { ignoreUnknownKeys = true }
        val decoded = json.decodeFromString<LibraryPrefsState>(
            """{"booksKeys":["b1"],"coldLaunchState":{"lastTabName":"BOOKS","legacyField":123}}""",
        )
        assertEquals(MainTab.GENERAL, ColdLaunchStateResolver.restoreTopTab(decoded.coldLaunchState.lastTabName))
        assertEquals(MediaDownloadDestination.AUDIO, decoded.lastAudioDownloadDest)
        assertEquals(MediaDownloadDestination.VIDEO, decoded.lastVideoDownloadDest)
    }

    @Test
    fun downloadDestinationRouter_routesAndValidatesFolders() {
        assertEquals(MediaDownloadDestination.AUDIO, DownloadDestinationRouter.resolveAudioDestination(MediaDownloadDestination.VIDEO))
        assertEquals(MediaDownloadDestination.PODCASTS, DownloadDestinationRouter.resolveAudioDestination(MediaDownloadDestination.PODCASTS))
        assertEquals(MediaDownloadDestination.VIDEO, DownloadDestinationRouter.resolveVideoDestination(MediaDownloadDestination.AUDIO))
        assertEquals(MediaDownloadDestination.PODCASTS, DownloadDestinationRouter.resolveVideoDestination(MediaDownloadDestination.PODCASTS))

        assertEquals(
            "pf_tech",
            DownloadDestinationRouter.resolveValidFolderId(
                destination = MediaDownloadDestination.PODCASTS,
                folderId = "pf_tech",
                videoFolders = videoFolders,
                podcastFolders = podcastFolders,
            ),
        )
        assertNull(
            DownloadDestinationRouter.resolveValidFolderId(
                destination = MediaDownloadDestination.AUDIO,
                folderId = "pf_tech",
                videoFolders = videoFolders,
                podcastFolders = podcastFolders,
            ),
        )
        assertNull(
            DownloadDestinationRouter.resolveValidFolderId(
                destination = MediaDownloadDestination.VIDEO,
                folderId = "missing",
                videoFolders = videoFolders,
                podcastFolders = podcastFolders,
            ),
        )
    }

    @Test
    fun batchListEngine_parseCsvRfc4180_handlesQuotesUnicodeShortUrlsAndDedup() {
        val csv = listOf(
            "title,artist,url,source",
            "\"Hello, \"\"World\"\"\",Élodie,https://youtu.be/dQw4w9WgXcQ,yt",
            "\"Duplicate YT\",Someone,https://www.youtube.com/watch?v=dQw4w9WgXcQ,yt",
            "\"日本語 タイトル, Live\",東京バンド,,ytm",
            "\"Missing URL Row\",Artist X,,",
        ).joinToString("\n")

        val result = BatchListEngine.parseCsvLinesOffline(csv)
        assertEquals(3, result.items.size)

        val first = result.items[0]
        assertTrue(first.isDirectUrl)
        assertEquals("https://youtu.be/dQw4w9WgXcQ", first.directUrl)
        assertTrue(first.title.contains("Hello, \"World\""))
        assertTrue(first.title.contains("Élodie"))

        val second = result.items[1]
        assertFalse(second.isDirectUrl)
        assertTrue(second.query.contains("日本語 タイトル, Live"))

        val third = result.items[2]
        assertFalse(third.isDirectUrl)
        assertEquals("Missing URL Row - Artist X", third.query)
    }

    @Test
    fun urlUnwrapper_andSmartDownloadExecutor_failFastAndAria2Cap() {
        assertEquals(
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            UrlUnwrapper.normalizeEchoMusicShareUrl("https://share.echomusic.fun/share?v=dQw4w9WgXcQ&utm_source=app"),
        )
        assertEquals(
            "https://music.youtube.com/watch?v=dQw4w9WgXcQ",
            UrlUnwrapper.normalizeEchoMusicShareUrl("https://share.echomusic.fun/track/dQw4w9WgXcQ"),
        )

        val ariaArgs = SmartDownloadExecutor.buildAria2DownloaderArgs(16)
        assertTrue(ariaArgs.contains("-x 4 -s 4"))

        assertEquals(
            DownloadErrorDiagnosis.FATAL_NO_RETRY,
            SmartDownloadExecutor.classifyDownloadError(
                errorText = "ERROR: [youtube:tab] The playlist does not exist.",
                hadDownloadedBytes = false,
                usedAria2OrParallel = false,
            ),
        )
        assertEquals(
            DownloadErrorDiagnosis.FATAL_NO_RETRY,
            SmartDownloadExecutor.classifyDownloadError(
                errorText = "ERROR: playlist list=LM requires login",
                hadDownloadedBytes = false,
                usedAria2OrParallel = false,
            ),
        )
        assertEquals(
            DownloadErrorDiagnosis.FATAL_NO_RETRY,
            SmartDownloadExecutor.classifyDownloadError(
                errorText = "ERROR: Private video",
                hadDownloadedBytes = false,
                usedAria2OrParallel = false,
            ),
        )
        assertEquals(
            DownloadErrorDiagnosis.RATE_LIMIT_OR_BOT_CHECK,
            SmartDownloadExecutor.classifyDownloadError(
                errorText = "HTTP Error 429: Too Many Requests",
                hadDownloadedBytes = false,
                usedAria2OrParallel = false,
            ),
        )
        assertEquals(
            DownloadErrorDiagnosis.RATE_LIMIT_OR_BOT_CHECK,
            SmartDownloadExecutor.classifyDownloadError(
                errorText = "HTTP Error 403: Forbidden",
                hadDownloadedBytes = false,
                usedAria2OrParallel = false,
            ),
        )
    }
}
