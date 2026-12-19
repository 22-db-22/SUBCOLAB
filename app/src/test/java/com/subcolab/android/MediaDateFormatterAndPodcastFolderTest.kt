package com.subcolab.android

import com.subcolab.android.data.AppPrivateStateStore
import com.subcolab.android.model.AudioTrackItem
import com.subcolab.android.model.JobLaneStatus
import com.subcolab.android.model.LibraryPrefsState
import com.subcolab.android.model.MediaFolderTree
import com.subcolab.android.model.PodcastFolder
import com.subcolab.android.util.MediaDateFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class MediaDateFormatterAndPodcastFolderTest {

    @Test
    fun parseYtDlpUploadDate_supportsUploadDateReleaseDateAndTimestamp() {
        assertEquals("2024-03-14", MediaDateFormatter.parseYtDlpUploadDate(uploadDate = "20240314"))
        assertEquals("2023-11-05", MediaDateFormatter.parseYtDlpUploadDate(uploadDate = null, releaseDate = "20231105"))
        assertEquals("2022-01-01", MediaDateFormatter.parseYtDlpUploadDate(timestampSec = 1640995200L))
        assertNull(MediaDateFormatter.parseYtDlpUploadDate(null, "", 0L))
    }

    @Test
    fun parseRssAndArchiveDates_handleIsoAndRfc1123() {
        assertEquals("2024-03-14", MediaDateFormatter.parseRssPubDate("2024-03-14T10:30:00Z"))
        assertEquals("2024-03-14", MediaDateFormatter.parseRssPubDate("Thu, 14 Mar 2024 10:30:00 +0000"))
        assertEquals("2021-07-22", MediaDateFormatter.parseArchivePublicDate("2021-07-22T15:00:00Z"))
        assertEquals("2019", MediaDateFormatter.parseEmbeddedTagDate("2019"))
        assertEquals("2020-08-09", MediaDateFormatter.parseEmbeddedTagDate("20200809T000000.000Z"))
    }

    @Test
    fun formatDisplayAndAddedFallback_areHonestAndClear() {
        assertEquals("Mar 14, 2024", MediaDateFormatter.formatDisplayDate("2024-03-14"))
        assertEquals("2024", MediaDateFormatter.formatDisplayDate("2024"))

        val addedMs = Instant.parse("2025-02-10T12:00:00Z").toEpochMilli()
        assertEquals("Added Feb 10, 2025", MediaDateFormatter.formatAddedDateLabel(addedMs))
        assertEquals(
            "Mar 14, 2024",
            MediaDateFormatter.formatUploadOrAddedLabel("2024-03-14", "2024", addedMs),
        )
        assertEquals(
            "Added Feb 10, 2025",
            MediaDateFormatter.formatUploadOrAddedLabel(null, null, addedMs),
        )
        assertNull(MediaDateFormatter.formatUploadOrAddedLabel(null, null, 0L))
    }

    @Test
    fun formatDurationMs_handlesMinutesHoursAndZero() {
        assertNull(MediaDateFormatter.formatDurationMs(0L))
        assertNull(MediaDateFormatter.formatDurationMs(-5000L))
        assertEquals("0:45", MediaDateFormatter.formatDurationMs(45_000L))
        assertEquals("12:08", MediaDateFormatter.formatDurationMs((12 * 60 + 8) * 1000L))
        assertEquals("1:02:03", MediaDateFormatter.formatDurationMs((3600 + 120 + 3) * 1000L))
    }

    @Test
    fun canonicalPodcastFolderKey_handlesAudioAndVideoTracks() {
        val audio = AudioTrackItem(
            id = "pack:abc123",
            title = "Audio Ep",
            uriString = "content://audio/1",
            packId = "abc123",
            isVideo = false,
        )
        val video = AudioTrackItem(
            id = "vpack:vid999",
            title = "Video Ep",
            uriString = "content://video/1",
            packId = "vid999",
            isVideo = true,
        )
        assertEquals("pack:abc123", AppPrivateStateStore.canonicalPodcastFolderKey(audio))
        assertEquals("vpack:vid999", AppPrivateStateStore.canonicalPodcastFolderKey(video))

        val folder = PodcastFolder(
            id = "pfolder_1",
            name = "ancient_greek_and_religion",
            itemKeys = listOf("pack:abc123", "vpack:vid999"),
        )
        val prefs = LibraryPrefsState(podcastFolders = listOf(folder))
        assertEquals(1, prefs.podcastFolders.size)
        assertTrue(prefs.podcastFolders.first().name == "ancient_greek_and_religion")
    }

    @Test
    fun mediaFolderTree_supportsNestingCyclePreventionBreadcrumbsAndReparentDelete() {
        val root = PodcastFolder(id = "f_root", name = "History", itemKeys = listOf("v1"), parentFolderId = null)
        val child = PodcastFolder(id = "f_child", name = "Ancient", itemKeys = listOf("v2"), parentFolderId = "f_root")
        val grand = PodcastFolder(id = "f_grand", name = "Greece", itemKeys = listOf("v3"), parentFolderId = "f_child")
        val tree = listOf(root, child, grand)

        assertEquals(setOf("f_child", "f_grand"), MediaFolderTree.descendantIds(tree, "f_root"))
        assertFalse(MediaFolderTree.canMoveFolderTo(tree, "f_root", "f_root"))
        assertFalse(MediaFolderTree.canMoveFolderTo(tree, "f_root", "f_grand"))
        assertTrue(MediaFolderTree.canMoveFolderTo(tree, "f_grand", null))
        assertTrue(MediaFolderTree.canMoveFolderTo(tree, "f_grand", "f_root"))

        assertEquals("History / Ancient / Greece", MediaFolderTree.breadcrumbLabel(tree, "f_grand"))
        assertEquals(3, MediaFolderTree.totalItemCountIncludingDescendants(tree, "f_root"))

        // Move grandchild directly under root
        val moved = MediaFolderTree.moveFolder(tree, "f_grand", "f_root")
        assertEquals("f_root", moved.first { it.id == "f_grand" }.parentFolderId)

        // Delete child re-parents its children & items to parent (root) without deleting items
        val deleted = MediaFolderTree.deleteFolderReparenting(tree, "f_child")
        assertEquals(2, deleted.size)
        val updatedRoot = deleted.first { it.id == "f_root" }
        val updatedGrand = deleted.first { it.id == "f_grand" }
        assertTrue("v2" in updatedRoot.itemKeys)
        assertEquals("f_root", updatedGrand.parentFolderId)
    }

    @Test
    fun jobLaneStatus_allowsColabSubtitlesDuringBackgroundLocalDownload() {
        val downloadingOther = JobLaneStatus(
            isLocalDownloadActive = true,
            isColabJobActive = false,
            isFfmpegJobActive = false,
            activeLocalDownloadPackId = "pack_downloading",
        )
        assertTrue(downloadingOther.canStartColabSubtitles(listOf("pack_ready")))
        assertFalse(downloadingOther.canStartColabSubtitles(listOf("pack_downloading")))

        val colabBusy = JobLaneStatus(
            isLocalDownloadActive = false,
            isColabJobActive = true,
        )
        assertFalse(colabBusy.canStartColabSubtitles(listOf("pack_ready")))
        assertTrue(colabBusy.canStartLocalDownload("pack_new"))
    }
}
