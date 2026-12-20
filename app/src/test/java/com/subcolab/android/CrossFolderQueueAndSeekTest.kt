package com.subcolab.android

import com.subcolab.android.model.AudioTrackItem
import com.subcolab.android.player.MusicPlaybackController
import com.subcolab.android.player.MusicPlaybackController.Companion.PlayNextOutcome
import com.subcolab.android.player.MusicPlaybackController.Companion.QueueMediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CrossFolderQueueAndSeekTest {

    private fun audioPod(id: String, title: String) = AudioTrackItem(
        id = id,
        title = title,
        uriString = "content://audio/$id",
        isPodcast = true,
        isVideo = false,
        durationMs = 600_000L,
    )

    private fun videoPod(packId: String, title: String) = AudioTrackItem(
        id = "vpack:$packId",
        title = title,
        uriString = "content://video/$packId",
        packId = packId,
        isPodcast = true,
        isVideo = true,
        durationMs = 900_000L,
        matchKeys = setOf("vpod:$packId", "pack:$packId"),
    )

    @Test
    fun playNext_insertsFolderPodcastRightAfterCurrentWhenPlayingOutsideFolder() {
        val a = audioPod("root_a", "Root A")
        val b = audioPod("root_b", "Root B")
        val c = audioPod("root_c", "Root C")
        val d = audioPod("folder_d", "Folder D")

        val unifiedLibrary = listOf(a, b, c, d)
        val resolvedD = MusicPlaybackController.resolveGlobalPodcastTrack(
            keyOrId = MusicPlaybackController.canonicalQueueKey(d),
            allPodcastTracks = unifiedLibrary,
        )
        assertNotNull(resolvedD)

        val result = MusicPlaybackController.applyPlayNext(
            queue = listOf(a, b, c),
            currentIndex = 0,
            track = resolvedD!!,
        )

        assertEquals(PlayNextOutcome.INSERTED_NEXT, result.outcome)
        assertEquals(0, result.currentIndex)
        assertEquals(listOf("root_a", "folder_d", "root_b", "root_c"), result.queue.map { it.id })
        assertEquals("Playing next: Folder D", result.notice)
    }

    @Test
    fun playNext_reverseAndNestedSubfolderGlobalResolution() {
        val folderEp1 = audioPod("f1_ep1", "Folder1 Ep1")
        val folderEp2 = audioPod("f1_ep2", "Folder1 Ep2")
        val rootEp = audioPod("root_ep", "Root Ep")
        val nestedEp = audioPod("sub_sub_ep", "Deep Subfolder Ep")
        val unified = listOf(folderEp1, folderEp2, rootEp, nestedEp)

        // Playing inside a folder, queue root episode as Play Next
        val r1 = MusicPlaybackController.applyPlayNext(
            queue = listOf(folderEp1, folderEp2),
            currentIndex = 0,
            track = MusicPlaybackController.resolveGlobalPodcastTrack("root_ep", unified)!!,
        )
        assertEquals(listOf("f1_ep1", "root_ep", "f1_ep2"), r1.queue.map { it.id })

        // Now queue nested subfolder episode as Play Next
        val r2 = MusicPlaybackController.applyPlayNext(
            queue = r1.queue,
            currentIndex = r1.currentIndex,
            track = MusicPlaybackController.resolveGlobalPodcastTrack("audio:sub_sub_ep", unified)!!,
        )
        assertEquals(listOf("f1_ep1", "sub_sub_ep", "root_ep", "f1_ep2"), r2.queue.map { it.id })
    }

    @Test
    fun playNext_movesDuplicateInsteadOfDuplicating() {
        val a = audioPod("a", "A")
        val b = audioPod("b", "B")
        val c = audioPod("c", "C")
        val d = audioPod("d", "D")

        // Duplicate later in queue (> currentIndex)
        val movedUpcoming = MusicPlaybackController.applyPlayNext(
            queue = listOf(a, b, c, d),
            currentIndex = 0,
            track = d,
        )
        assertEquals(PlayNextOutcome.MOVED_NEXT, movedUpcoming.outcome)
        assertEquals(0, movedUpcoming.currentIndex)
        assertEquals(listOf("a", "d", "b", "c"), movedUpcoming.queue.map { it.id })

        // Duplicate earlier in queue (< currentIndex) keeps current track active without duplicating
        val movedEarlier = MusicPlaybackController.applyPlayNext(
            queue = listOf(a, b, c, d),
            currentIndex = 2,
            track = a,
        )
        assertEquals(PlayNextOutcome.MOVED_NEXT, movedEarlier.outcome)
        assertEquals(1, movedEarlier.currentIndex)
        assertEquals("c", movedEarlier.queue[movedEarlier.currentIndex].id)
        assertEquals(listOf("b", "c", "a", "d"), movedEarlier.queue.map { it.id })
    }

    @Test
    fun playNext_guardsAlreadyPlayingAndSeedsEmptyQueue() {
        val a = audioPod("a", "A")
        val b = audioPod("b", "B")
        val d = audioPod("d", "D")

        val already = MusicPlaybackController.applyPlayNext(
            queue = listOf(a, b),
            currentIndex = 0,
            track = a,
        )
        assertEquals(PlayNextOutcome.ALREADY_PLAYING, already.outcome)
        assertEquals(0, already.currentIndex)
        assertEquals(listOf("a", "b"), already.queue.map { it.id })
        assertEquals("Already playing", already.notice)

        val empty = MusicPlaybackController.applyPlayNext(
            queue = emptyList(),
            currentIndex = -1,
            track = d,
        )
        assertEquals(PlayNextOutcome.PLAYING_NOW, empty.outcome)
        assertEquals(0, empty.currentIndex)
        assertEquals(listOf("d"), empty.queue.map { it.id })
    }

    @Test
    fun mixedAudioAndVideoQueue_usesCanonicalKeysAndMediaTypes() {
        val a = audioPod("ep_audio", "Audio Ep")
        val v = videoPod("pack_vid1", "Video Pod 1")
        val b = audioPod("ep_audio_2", "Audio Ep 2")

        assertEquals(QueueMediaType.AUDIO, MusicPlaybackController.queueMediaTypeOf(a))
        assertEquals(QueueMediaType.VIDEO, MusicPlaybackController.queueMediaTypeOf(v))
        assertEquals("vpod:pack_vid1", MusicPlaybackController.canonicalQueueKey(v))

        val resolved = MusicPlaybackController.resolveGlobalPodcastTrack("vpod:pack_vid1", listOf(a, v, b))
        assertNotNull(resolved)
        assertTrue(resolved!!.isVideo)

        val missing = MusicPlaybackController.resolveGlobalPodcastTrack("does_not_exist", listOf(a, v, b))
        assertNull(missing)

        val inserted = MusicPlaybackController.applyPlayNext(
            queue = listOf(a, b),
            currentIndex = 0,
            track = resolved,
        )
        assertEquals(listOf("ep_audio", "vpack:pack_vid1", "ep_audio_2"), inserted.queue.map { it.id })

        val appended = MusicPlaybackController.applyAddToQueue(
            queue = listOf(a, b),
            currentIndex = 0,
            track = resolved,
        )
        assertEquals(PlayNextOutcome.ADDED_TO_END, appended.outcome)
        assertEquals(listOf("ep_audio", "ep_audio_2", "vpack:pack_vid1"), appended.queue.map { it.id })
    }

    @Test
    fun seekBy_clampsSafelyAtZeroDurationAndGuardsInvalidDuration() {
        val dur = 60_000L
        assertEquals(0L, MusicPlaybackController.computeSeekTargetMs(5_000L, dur, -10_000L))
        assertEquals(0L, MusicPlaybackController.computeSeekTargetMs(0L, dur, -10_000L))
        assertEquals(10_000L, MusicPlaybackController.computeSeekTargetMs(20_000L, dur, -10_000L))
        assertEquals(30_000L, MusicPlaybackController.computeSeekTargetMs(20_000L, dur, 10_000L))
        assertEquals(dur, MusicPlaybackController.computeSeekTargetMs(55_000L, dur, 10_000L))
        assertEquals(dur, MusicPlaybackController.computeSeekTargetMs(dur, dur, 10_000L))

        // Invalid / unknown durations must never seek negative or past end
        assertEquals(0L, MusicPlaybackController.computeSeekTargetMs(20_000L, 0L, 10_000L))
        assertEquals(0L, MusicPlaybackController.computeSeekTargetMs(20_000L, -5_000L, -10_000L))

        // Overflow safety
        assertEquals(dur, MusicPlaybackController.computeSeekTargetMs(10_000L, dur, Long.MAX_VALUE))
        assertEquals(0L, MusicPlaybackController.computeSeekTargetMs(10_000L, dur, Long.MIN_VALUE))
    }
}
