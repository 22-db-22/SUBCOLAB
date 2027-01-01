package com.subcolab.android

import com.subcolab.android.model.AppSettings
import com.subcolab.android.model.AudioBrowseMode
import com.subcolab.android.model.AudioMetadataOverride
import com.subcolab.android.model.AudioPlaylist
import com.subcolab.android.model.BackupPlaylistEntry
import com.subcolab.android.model.ColdLaunchUiState
import com.subcolab.android.model.LibraryLayoutBackupCodec
import com.subcolab.android.model.LibraryPrefsState
import com.subcolab.android.model.ListScrollPosition
import com.subcolab.android.model.MainTab
import com.subcolab.android.model.MediaDownloadDestination
import com.subcolab.android.model.PodcastFolder
import com.subcolab.android.model.PodcastResumeState
import com.subcolab.android.model.PortableItemHint
import com.subcolab.android.model.ThemeMode
import com.subcolab.android.model.TranscriptFontFamily
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class V201SnapshotBackupTest {

    @Test
    fun snapshotFileNameFollowsTimestampedConvention() {
        val name = LibraryLayoutBackupCodec.buildSnapshotFileName(1_735_642_800_000L)
        assertTrue(
            "Expected subcolab_backup_v3_YYYYMMDD_HHmmss.json but got $name",
            Regex("^subcolab_backup_v3_\\d{8}_\\d{6}\\.json$").matches(name),
        )
    }

    @Test
    fun fullSnapshotRoundTripRestoresFoldersTimestampsPlaylistsAndSettings() {
        val videoRoot = PodcastFolder(
            id = "vf_root",
            name = "Lectures",
            itemKeys = listOf("vpack:vid_1", "vpack:vid_1", "vpack:vid_2"),
            parentFolderId = null,
            createdAtMs = 1_000L,
            updatedAtMs = 2_000L,
        )
        val videoChild = PodcastFolder(
            id = "vf_child",
            name = "Week 1",
            itemKeys = listOf("vpack:vid_2"),
            parentFolderId = "vf_root",
            createdAtMs = 1_500L,
            updatedAtMs = 2_500L,
        )
        val podFolder = PodcastFolder(
            id = "pf_1",
            name = "Daily Tech",
            itemKeys = listOf("pod_1"),
            parentFolderId = null,
            createdAtMs = 1_200L,
            updatedAtMs = 2_200L,
        )
        val prefs = LibraryPrefsState(
            videoFolders = listOf(videoRoot, videoChild),
            podcastFolders = listOf(podFolder),
            podcastKeys = setOf("pod_1", "vpack:vid_2"),
            hiddenAudioKeys = setOf("hid_1"),
            metadataOverrides = mapOf("aud_1" to AudioMetadataOverride(title = "Custom Title", artist = "Host")),
            recentTracks = mapOf("pod_1" to 99_000L, "aud_1" to 55_000L),
            podcastResume = mapOf(
                "pod_1" to PodcastResumeState(positionMs = 123_456L, durationMs = 600_000L, updatedAtMs = 99_000L, completed = false),
                "vpack:vid_2" to PodcastResumeState(positionMs = 45_000L, durationMs = 90_000L, updatedAtMs = 88_000L, completed = true),
            ),
            removedRecentKeys = setOf("old_rec_1"),
            transcriptFontFamily = TranscriptFontFamily.SERIF,
            transcriptTextSizeSp = 18,
            podcastPlaybackSpeed = 1.5f,
            musicPlaybackSpeed = 1.25f,
            lastAudioDownloadDest = MediaDownloadDestination.PODCASTS,
            lastAudioDownloadFolderId = "pf_1",
            lastVideoDownloadDest = MediaDownloadDestination.VIDEO,
            lastVideoDownloadFolderId = "vf_child",
            coldLaunchState = ColdLaunchUiState(
                lastTabName = MainTab.AUDIO.name,
                lastAudioSubTabName = AudioBrowseMode.PLAYLISTS.name,
                lastVideosFolderId = "vf_child",
                lastPodcastsFolderId = "pf_1",
                scrollPositions = mapOf("videos" to ListScrollPosition(firstVisibleItemIndex = 4, firstVisibleItemScrollOffset = 20)),
                lastMediaItemKey = "pod_1",
                lastMediaType = "audio",
                lastMediaPositionMs = 123_456L,
                lastMediaDurationMs = 600_000L,
                lastMediaTitle = "Morning Brief",
            ),
        )
        val appSettings = AppSettings(
            themeMode = ThemeMode.SOFT_DARK,
            podcastAutoResumeEnabled = true,
            floatingMusicBarEnabled = false,
            floatingBarOpacity = 0.72f,
            defaultVideoMaxHeight = 1080,
            defaultSourceLang = "ja",
            playerSeekStepSec = 15,
            subtitleFontSize = 44,
            subtitleBorderSize = 3,
            subtitleBoxEnabled = true,
            subtitleDelaySec = 0.5f,
            autoOpenPlayerOnReady = true,
            customTunnelToken = "SUPER_SECRET_TOKEN",
            customOauthClientSecret = "SUPER_SECRET_OAUTH",
            hasGeminiApiKey = true,
            hasCookiesFile = true,
        )
        val playlists = listOf(
            BackupPlaylistEntry(
                id = "pl_1",
                name = "Commute",
                trackIds = listOf("aud_1", "pod_1"),
                sourcePlaylistUrl = "https://example.com/playlist",
                createdAtMs = 3_000L,
            ),
        )
        val uploadDates = mapOf("vid_1" to "2026-10-01", "vid_2" to "2026-10-02")
        val hints = mapOf(
            "vid_1" to PortableItemHint(
                itemKey = "vid_1",
                canonicalPath = "/storage/emulated/0/Movies/SUBCOLAB/lecture1.mp4",
                displayName = "lecture1.mp4",
                fileSizeBytes = 12_345_678L,
                durationMs = 300_000L,
                isVideo = true,
            ),
        )

        val backup = LibraryLayoutBackupCodec.buildBackup(
            prefs = prefs,
            videoUploadDates = uploadDates,
            appVersionName = "2.0.1",
            playlists = playlists,
            uiPreferences = LibraryLayoutBackupCodec.extractUiPreferences(appSettings, prefs),
            itemHints = hints,
            exportedAtMs = 1_735_642_800_000L,
        )
        val encoded = LibraryLayoutBackupCodec.encode(backup)

        // Ensure no secrets ever leak into the exported JSON.
        assertFalse(encoded.contains("SUPER_SECRET_TOKEN"))
        assertFalse(encoded.contains("SUPER_SECRET_OAUTH"))
        assertFalse(encoded.contains("hasGeminiApiKey"))
        assertFalse(encoded.contains("hasCookiesFile"))
        assertFalse(encoded.contains("geminiApiKey"))

        val parsed = LibraryLayoutBackupCodec.parseValidated(encoded).getOrThrow()
        assertEquals(3, parsed.schemaVersion)
        assertEquals("2.0.1", parsed.appVersionName)
        assertEquals(listOf("vpack:vid_1", "vpack:vid_2"), parsed.videoFolders.first().itemKeys)

        val restoredPrefs = LibraryLayoutBackupCodec.replaceWith(LibraryPrefsState(), parsed)
        assertEquals(2, restoredPrefs.videoFolders.size)
        assertEquals("vf_root", restoredPrefs.videoFolders[1].parentFolderId)
        assertEquals(123_456L, restoredPrefs.podcastResume["pod_1"]?.positionMs)
        assertEquals(true, restoredPrefs.podcastResume["vpack:vid_2"]?.completed)
        assertEquals(99_000L, restoredPrefs.recentTracks["pod_1"])
        assertEquals(setOf("old_rec_1"), restoredPrefs.removedRecentKeys)
        assertEquals(TranscriptFontFamily.SERIF, restoredPrefs.transcriptFontFamily)
        assertEquals(18, restoredPrefs.transcriptTextSizeSp)
        assertEquals(1.5f, restoredPrefs.podcastPlaybackSpeed)
        assertEquals(MediaDownloadDestination.PODCASTS, restoredPrefs.lastAudioDownloadDest)
        assertEquals("pf_1", restoredPrefs.lastAudioDownloadFolderId)
        assertEquals(MainTab.AUDIO.name, restoredPrefs.coldLaunchState.lastTabName)
        assertEquals("vf_child", restoredPrefs.coldLaunchState.lastVideosFolderId)
        assertEquals("Custom Title", restoredPrefs.metadataOverrides["aud_1"]?.title)

        val restoredPlaylists = LibraryLayoutBackupCodec.mergePlaylists(
            existing = emptyList(),
            incoming = parsed.playlists,
            replaceExisting = true,
        )
        assertEquals(1, restoredPlaylists.size)
        assertEquals("Commute", restoredPlaylists.first().name)
        assertEquals(listOf("aud_1", "pod_1"), restoredPlaylists.first().trackIds)

        val targetSettings = AppSettings(customTunnelToken = "KEEP_LOCAL", customOauthClientSecret = "KEEP_OAUTH")
        val restoredSettings = LibraryLayoutBackupCodec.applyUiPreferencesToAppSettings(targetSettings, parsed.uiPreferences)
        assertEquals(ThemeMode.SOFT_DARK, restoredSettings.themeMode)
        assertEquals(1080, restoredSettings.defaultVideoMaxHeight)
        assertEquals("ja", restoredSettings.defaultSourceLang)
        assertEquals(15, restoredSettings.playerSeekStepSec)
        assertEquals(44, restoredSettings.subtitleFontSize)
        assertEquals("KEEP_LOCAL", restoredSettings.customTunnelToken)
        assertEquals("KEEP_OAUTH", restoredSettings.customOauthClientSecret)
    }

    @Test
    fun portableNameAndSizeFallbackRelinksItemsAfterMediaStoreIdChanges() {
        val backupHints = mapOf(
            "ms_old_101" to PortableItemHint(
                itemKey = "ms_old_101",
                canonicalPath = "content://media/external/audio/media/101",
                displayName = "Episode_42.mp3",
                fileSizeBytes = 9_876_543L,
                isVideo = false,
            ),
            "vid_old_7" to PortableItemHint(
                itemKey = "vid_old_7",
                canonicalPath = "content://media/external/video/media/7",
                displayName = "Keynote.MP4",
                fileSizeBytes = 55_000_000L,
                isVideo = true,
            ),
        )
        val liveCandidates = listOf(
            PortableItemHint(
                itemKey = "ms_new_909",
                canonicalPath = "content://media/external/audio/media/909",
                displayName = "episode_42.mp3",
                fileSizeBytes = 9_876_543L,
                isVideo = false,
            ),
            PortableItemHint(
                itemKey = "vid_new_88",
                canonicalPath = "content://media/external/video/media/88",
                displayName = "keynote.mp4",
                fileSizeBytes = 55_000_000L,
                isVideo = true,
            ),
        )

        val remap = LibraryLayoutBackupCodec.buildRelinkKeyMap(backupHints, liveCandidates)
        assertEquals("ms_new_909", remap["ms_old_101"])
        assertEquals("vid_new_88", remap["vid_old_7"])
        assertEquals("vpack:vid_new_88", LibraryLayoutBackupCodec.resolveRemappedKey("vpack:vid_old_7", remap))
        assertEquals("pack:vid_new_88", LibraryLayoutBackupCodec.resolveRemappedKey("pack:vid_old_7", remap))

        val incoming = LibraryLayoutBackupCodec.buildBackup(
            prefs = LibraryPrefsState(
                videoFolders = listOf(PodcastFolder(id = "vf1", name = "Talks", itemKeys = listOf("vpack:vid_old_7"))),
                podcastFolders = listOf(PodcastFolder(id = "pf1", name = "Pods", itemKeys = listOf("ms_old_101"))),
                podcastResume = mapOf("ms_old_101" to PodcastResumeState(positionMs = 42_000L, durationMs = 120_000L, updatedAtMs = 5_000L)),
                coldLaunchState = ColdLaunchUiState(lastMediaItemKey = "ms_old_101"),
            ),
            videoUploadDates = mapOf("vid_old_7" to "2026-08-20"),
            playlists = listOf(BackupPlaylistEntry(id = "pl1", name = "Saved", trackIds = listOf("ms_old_101"))),
            itemHints = backupHints,
        )

        val mergedPrefs = LibraryLayoutBackupCodec.mergeInto(LibraryPrefsState(), incoming, remap)
        assertEquals(listOf("vpack:vid_new_88"), mergedPrefs.videoFolders.first().itemKeys)
        assertEquals(listOf("ms_new_909"), mergedPrefs.podcastFolders.first().itemKeys)
        assertEquals(42_000L, mergedPrefs.podcastResume["ms_new_909"]?.positionMs)
        assertEquals("ms_new_909", mergedPrefs.coldLaunchState.lastMediaItemKey)

        val mergedPlaylists = LibraryLayoutBackupCodec.mergePlaylists(
            existing = listOf(AudioPlaylist(id = "pl_existing", name = "Local", trackIds = listOf("keep_1"))),
            incoming = incoming.playlists,
            replaceExisting = false,
            keyRemap = remap,
        )
        assertEquals(2, mergedPlaylists.size)
        assertEquals(listOf("ms_new_909"), mergedPlaylists.first { it.id == "pl1" }.trackIds)

        val summary = LibraryLayoutBackupCodec.buildSummary(incoming, replacedExisting = false, relinkedItemCount = remap.size)
        assertTrue(summary.toUserMessage().contains("2 re-linked"))
        assertTrue(summary.toUserMessage().contains("re-grant folder access"))
    }

    @Test
    fun futureV3SnapshotWithUnknownFieldsAndAudiobooksTabFallsBackSafelyToGeneral() {
        val futureV3Json = listOf(
            "{",
            "  \"schemaVersion\": 3,",
            "  \"appVersionName\": \"3.0.0\",",
            "  \"audiobooks\": [{\"id\": \"book_1\", \"smilPath\": \"/x.smil\"}],",
            "  \"extraV3Flag\": true,",
            "  \"videoFolders\": [{\"id\": \"vf_1\", \"name\": \"Clips\", \"itemKeys\": [\"vpack:1\"]}],",
            "  \"coldLaunchState\": {",
            "    \"lastTabName\": \"AUDIOBOOKS\",",
            "    \"lastAudioSubTabName\": \"FUTURE_SUBTAB\",",
            "    \"lastVideosFolderId\": \"missing_folder_id\"",
            "  }",
            "}",
        ).joinToString("\n")

        val parsed = LibraryLayoutBackupCodec.parseValidated(futureV3Json).getOrThrow()
        assertEquals(3, parsed.schemaVersion)
        assertEquals(MainTab.AUDIOBOOKS.name, parsed.coldLaunchState.lastTabName)
        assertEquals(AudioBrowseMode.RECENT.name, parsed.coldLaunchState.lastAudioSubTabName)
        assertEquals(null, parsed.coldLaunchState.lastVideosFolderId)
        assertEquals(1, parsed.videoFolders.size)

        val unknownTabJson = futureV3Json.replace("\"AUDIOBOOKS\"", "\"FUTURE_TAB_XYZ\"")
        val parsedUnknown = LibraryLayoutBackupCodec.parseValidated(unknownTabJson).getOrThrow()
        assertEquals(MainTab.GENERAL.name, parsedUnknown.coldLaunchState.lastTabName)
    }

    @Test
    fun malformedJsonIsRejectedWithoutMutatingExistingStateAndSecretsAreStripped() {
        assertTrue(LibraryLayoutBackupCodec.parseValidated("").isFailure)
        assertTrue(LibraryLayoutBackupCodec.parseValidated("{not valid json").isFailure)
        assertTrue(LibraryLayoutBackupCodec.parseValidated("{\"videoFolders\": []}").isFailure)
        assertTrue(LibraryLayoutBackupCodec.parseValidated("{\"schemaVersion\": 0}").isFailure)

        val injectedSecretsJson = listOf(
            "{",
            "  \"schemaVersion\": 2,",
            "  \"geminiApiKey\": \"AIzaSECRET\",",
            "  \"cookies\": \"session=SECRET\",",
            "  \"podcastKeys\": [\"pod_ok\", \"geminiApiKey\", \"apiKey\", \"cookies\"],",
            "  \"videoUploadDates\": {\"vid_ok\": \"2026-01-01\", \"apiKey\": \"leak\", \"cookiesTxt\": \"leak\"},",
            "  \"podcastResume\": {\"pod_ok\": {\"positionMs\": 1000, \"durationMs\": 5000, \"updatedAtMs\": 10}}",
            "}",
        ).joinToString("\n")

        val parsed = LibraryLayoutBackupCodec.parseValidated(injectedSecretsJson).getOrThrow()
        assertEquals(setOf("pod_ok"), parsed.podcastKeys)
        assertEquals(mapOf("vid_ok" to "2026-01-01"), parsed.videoUploadDates)
        assertNotNull(parsed.podcastResume["pod_ok"])
    }
}
