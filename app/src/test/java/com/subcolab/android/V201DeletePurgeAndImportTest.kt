package com.subcolab.android

import com.subcolab.android.model.AudioMetadataOverride
import com.subcolab.android.model.AudioTrackItem
import com.subcolab.android.model.CanonicalMediaIdentity
import com.subcolab.android.model.ColdLaunchUiState
import com.subcolab.android.model.InTabAddMenuAction
import com.subcolab.android.model.InTabAddMenuSpec
import com.subcolab.android.model.ItemStatePurgeHelper
import com.subcolab.android.model.LibraryPrefsState
import com.subcolab.android.model.MainTab
import com.subcolab.android.model.PodcastFolder
import com.subcolab.android.model.PodcastResumeState
import com.subcolab.android.model.SavedPack
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class V201DeletePurgeAndImportTest {

    @Test
    fun purgeFromLibraryPrefs_clearsAllFoldersResumeRecentOverridesAndColdLaunch() {
        val packId = "loc_abc123"
        val vpackKey = "vpack:$packId"
        val packTrackId = "pack:$packId"
        val uriKey = "uri:content://media/external/video/media/42"
        val matchKeys = setOf(packTrackId, uriKey, "canon:demo.mp4|99999")

        val prefs = LibraryPrefsState(
            podcastKeys = setOf(vpackKey, packTrackId, "other_keep"),
            hiddenAudioKeys = setOf(packTrackId, "other_hidden"),
            podcastResume = mapOf(
                vpackKey to PodcastResumeState(
                    positionMs = 123_000L,
                    durationMs = 300_000L,
                    updatedAtMs = 5_000L,
                    completed = true,
                ),
                "other_pod" to PodcastResumeState(
                    positionMs = 45_000L,
                    durationMs = 120_000L,
                    updatedAtMs = 2_000L,
                    completed = false,
                ),
            ),
            metadataOverrides = mapOf(
                packTrackId to AudioMetadataOverride(title = "Old Title"),
                "other_meta" to AudioMetadataOverride(title = "Keep Me"),
            ),
            recentTracks = mapOf(
                packTrackId to 9_999L,
                "other_recent" to 1_111L,
            ),
            removedRecentKeys = setOf(packTrackId, "other_removed"),
            videoFolders = listOf(
                PodcastFolder(id = "vf1", name = "Root Video", itemKeys = listOf(packId, "keep_vid", packId)),
                PodcastFolder(id = "vf2", name = "Nested Video", parentFolderId = "vf1", itemKeys = listOf(packId)),
            ),
            podcastFolders = listOf(
                PodcastFolder(id = "pf1", name = "Root Pod", itemKeys = listOf(vpackKey, "keep_pod")),
                PodcastFolder(id = "pf2", name = "Nested Pod", parentFolderId = "pf1", itemKeys = listOf(vpackKey, vpackKey)),
            ),
            coldLaunchState = ColdLaunchUiState(
                lastTabName = "VIDEOS",
                lastMediaItemKey = vpackKey,
                lastMediaPositionMs = 123_000L,
                lastMediaDurationMs = 300_000L,
                lastMediaType = "video",
            ),
        )

        val cleaned = ItemStatePurgeHelper.purgeFromLibraryPrefs(
            prefs = prefs,
            targetIds = setOf(packId, packTrackId, vpackKey),
            targetMatchKeys = matchKeys,
            targetFolderKeys = setOf(packId, packTrackId, vpackKey),
            clearHiddenKeys = true,
        )

        assertEquals(setOf("other_keep"), cleaned.podcastKeys)
        assertEquals(setOf("other_hidden"), cleaned.hiddenAudioKeys)
        assertFalse(cleaned.podcastResume.containsKey(vpackKey))
        assertEquals(45_000L, cleaned.podcastResume["other_pod"]?.positionMs)
        assertFalse(cleaned.metadataOverrides.containsKey(packTrackId))
        assertTrue(cleaned.metadataOverrides.containsKey("other_meta"))
        assertFalse(cleaned.recentTracks.containsKey(packTrackId))
        assertTrue(cleaned.recentTracks.containsKey("other_recent"))
        assertEquals(setOf("other_removed"), cleaned.removedRecentKeys)

        // All nested folders purged & unrelated items preserved
        assertEquals(listOf("keep_vid"), cleaned.videoFolders[0].itemKeys)
        assertTrue(cleaned.videoFolders[1].itemKeys.isEmpty())
        assertEquals(listOf("keep_pod"), cleaned.podcastFolders[0].itemKeys)
        assertTrue(cleaned.podcastFolders[1].itemKeys.isEmpty())

        // Cold-launch last playing pointer reset to clean defaults
        assertNull(cleaned.coldLaunchState.lastMediaItemKey)
        assertEquals(0L, cleaned.coldLaunchState.lastMediaPositionMs)
        assertEquals(0L, cleaned.coldLaunchState.lastMediaDurationMs)
        assertNull(cleaned.coldLaunchState.lastMediaType)
    }

    @Test
    fun deleteThenReimport_startsFreshAtZeroResumeAndAppearsOnce() {
        val id = "sh_deadbeef"
        val key = "pack:$id"
        val initial = LibraryPrefsState(
            hiddenAudioKeys = setOf(key),
            podcastResume = mapOf(key to PodcastResumeState(positionMs = 123_000L, durationMs = 240_000L, updatedAtMs = 500L, completed = true)),
            recentTracks = mapOf(key to 999L),
        )

        val afterPurge = ItemStatePurgeHelper.purgeFromLibraryPrefs(
            prefs = initial,
            targetIds = setOf(id, key),
            targetMatchKeys = setOf(key),
            targetFolderKeys = setOf(id, key),
            clearHiddenKeys = true,
        )

        assertTrue(afterPurge.hiddenAudioKeys.isEmpty())
        assertEquals(0L, afterPurge.podcastResume[key]?.positionMs ?: 0L)
        assertFalse(afterPurge.recentTracks.containsKey(key))

        val track = AudioTrackItem(
            id = key,
            title = "Lecture 01",
            uriString = "file:///data/user/0/com.subcolab.android/files/.subcolab_data/shared_media/lecture.m4a",
            filePath = "/data/user/0/com.subcolab.android/files/.subcolab_data/shared_media/lecture.m4a",
            packId = id,
            matchKeys = setOf(key, "canon:lecture.m4a|12345"),
        )
        val deduped = CanonicalMediaIdentity.deduplicateTracks(listOf(track, track.copy(id = "uri:duplicate")))
        assertEquals(1, deduped.size)
        assertEquals(key, deduped.first().id)
    }

    @Test
    fun canonicalMediaIdentity_deduplicatesMediaStoreVsSafAndFolderDuplicates() {
        val nameSizeA = CanonicalMediaIdentity.buildKeysForCandidate(
            uriString = "content://media/external/audio/media/101",
            filePath = null,
            displayName = "Episode_1.mp3",
            fileSizeBytes = 5_432_100L,
        )
        val nameSizeB = CanonicalMediaIdentity.buildKeysForCandidate(
            uriString = "content://com.android.providers.downloads.documents/document/raw%3A%2Fstorage%2FEpisode_1.mp3",
            filePath = null,
            displayName = "episode_1.mp3",
            fileSizeBytes = 5_432_100L,
        )
        assertTrue(CanonicalMediaIdentity.keysOverlap(nameSizeA, nameSizeB))

        val packs = listOf(
            SavedPack(
                id = "loc_1",
                titleSlug = "Clip_A",
                folderName = "Clip_A",
                sourceUrl = "content://media/external/video/media/9",
                sourceLang = "en",
                isLocalVideo = true,
                mp4UriString = "content://media/external/video/media/9",
                createdAtMs = 1_000L,
            ),
            SavedPack(
                id = "loc_2",
                titleSlug = "Clip_A_Copy",
                folderName = "Clip_A",
                sourceUrl = "content://media/external/video/media/9",
                sourceLang = "en",
                isLocalVideo = true,
                mp4UriString = "content://media/external/video/media/9",
                createdAtMs = 2_000L,
            ),
        )
        assertEquals(1, CanonicalMediaIdentity.deduplicatePacks(packs).size)

        val cleanedFolders = ItemStatePurgeHelper.dedupeAndPruneFolders(
            prefs = LibraryPrefsState(
                videoFolders = listOf(
                    PodcastFolder(id = "vf", name = "Work", itemKeys = listOf("loc_1", "loc_1", "deleted_pack")),
                ),
                podcastFolders = listOf(
                    PodcastFolder(id = "pf", name = "Talks", itemKeys = listOf("vpack:loc_1", "vpack:deleted_pack", "saf_audio_99", "saf_audio_99")),
                ),
            ),
            knownPackIds = setOf("loc_1"),
        )
        assertEquals(listOf("loc_1"), cleanedFolders.videoFolders.first().itemKeys)
        assertEquals(listOf("vpack:loc_1", "saf_audio_99"), cleanedFolders.podcastFolders.first().itemKeys)
    }

    @Test
    fun inTabAddMenuSpec_matchesCompactButtonMappingsAndTargetFolder() {
        assertEquals(
            listOf(InTabAddMenuAction.ADD_VIDEO, InTabAddMenuAction.NEW_FOLDER),
            InTabAddMenuSpec.menuActionsForTab(MainTab.VIDEOS),
        )
        assertEquals(
            listOf(InTabAddMenuAction.ADD_PODCAST, InTabAddMenuAction.NEW_FOLDER),
            InTabAddMenuSpec.menuActionsForTab(MainTab.PODCASTS),
        )
        assertEquals(
            listOf(InTabAddMenuAction.ADD_MUSIC),
            InTabAddMenuSpec.menuActionsForTab(MainTab.AUDIO),
        )

        assertArrayEquals(arrayOf("video/*"), InTabAddMenuSpec.mimeTypesForAction(InTabAddMenuAction.ADD_VIDEO))
        assertArrayEquals(arrayOf("audio/*", "video/*"), InTabAddMenuSpec.mimeTypesForAction(InTabAddMenuAction.ADD_PODCAST))
        assertArrayEquals(arrayOf("audio/*"), InTabAddMenuSpec.mimeTypesForAction(InTabAddMenuAction.ADD_MUSIC))

        val folders = listOf(
            PodcastFolder(id = "f1", name = "Root"),
            PodcastFolder(id = "f2", name = "Nested", parentFolderId = "f1"),
        )
        assertEquals("f2", InTabAddMenuSpec.targetFolderIdForImport("f2", folders))
        assertNull(InTabAddMenuSpec.targetFolderIdForImport("missing", folders))
        assertNull(InTabAddMenuSpec.targetFolderIdForImport(null, folders))
    }
}
