package com.subcolab.android

import com.subcolab.android.media.AudiobookChapterParser
import com.subcolab.android.model.AudioMediaOrigin
import com.subcolab.android.model.AudioTrackItem
import com.subcolab.android.model.AudiobookChapter
import com.subcolab.android.model.AudiobookEngineHelpers
import com.subcolab.android.model.AudiobookEntry
import com.subcolab.android.util.MediaDateFormatter
import com.subcolab.android.util.TempCacheSweeper
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

class V301BugfixUnitTest {

    @Test
    fun completedCount_markDoneThenReset_returnsZeroAndNeverDoubleCounts() {
        val base = AudiobookEntry(
            id = "abook_1",
            title = "Psycho-Cybernetics",
            chapters = listOf(AudiobookChapter(id = "ch1", title = "Full Book", durationMs = 44_196_000L)),
            totalDurationMs = 44_196_000L,
            completed = false,
        )
        assertEquals(0, AudiobookEngineHelpers.countCompletedBooks(listOf(base)))

        val markedDone = base.copy(completed = true)
        assertEquals(1, AudiobookEngineHelpers.countCompletedBooks(listOf(markedDone)))
        // Marking already-completed book done again never double-counts.
        val markedDoneAgain = markedDone.copy(completed = true)
        assertEquals(1, AudiobookEngineHelpers.countCompletedBooks(listOf(markedDoneAgain)))

        val reset = markedDoneAgain.copy(completed = false, currentChapterIndex = 0, currentPositionMs = 0L, lastPlayedAtMs = 0L)
        assertEquals(0, AudiobookEngineHelpers.countCompletedBooks(listOf(reset)))

        val secondBookDone = base.copy(id = "abook_2", title = "Second Book", completed = true)
        assertEquals(1, AudiobookEngineHelpers.countCompletedBooks(listOf(reset, secondBookDone)))
        assertEquals(0, AudiobookEngineHelpers.countCompletedBooks(listOf(reset)))
    }

    @Test
    fun mediaDateFormatter_longAudiobookDuration_formatsAsHMMSS() {
        // 736m 36s = (12 * 3600 + 16 * 60 + 36) * 1000 = 44,196,000 ms
        assertEquals("12:16:36", MediaDateFormatter.formatDurationMs(44_196_000L))
        assertEquals("1:57", MediaDateFormatter.formatDurationMs(117_000L))
        assertEquals("1:00:05", MediaDateFormatter.formatDurationMs(3_605_000L))
        assertNull(MediaDateFormatter.formatDurationMs(0L))
    }

    @Test
    fun resolveMediaOrigin_distinguishesAudiobookPodcastAndMusic() {
        val audiobook = AudiobookEntry(
            id = "abook_42",
            title = "Test Audiobook",
            chapters = listOf(AudiobookChapter(id = "ch1", title = "Ch 1", uriString = "content://test/book.m4b")),
        )
        val abookTrack = AudiobookEngineHelpers.toAudioTrackItem(audiobook, 0)
        assertEquals(AudioMediaOrigin.AUDIOBOOK, AudiobookEngineHelpers.resolveMediaOrigin(abookTrack))

        val podcastTrack = AudioTrackItem(
            id = "pod_1",
            title = "Episode 1",
            uriString = "content://test/ep1.mp3",
            ext = "mp3",
            isPodcast = true,
        )
        assertEquals(AudioMediaOrigin.PODCAST, AudiobookEngineHelpers.resolveMediaOrigin(podcastTrack))

        val musicTrack = AudioTrackItem(
            id = "song_1",
            title = "Song 1",
            uriString = "content://test/song.opus",
            ext = "opus",
            isPodcast = false,
        )
        assertEquals(AudioMediaOrigin.MUSIC, AudiobookEngineHelpers.resolveMediaOrigin(musicTrack))
        assertEquals(AudioMediaOrigin.MUSIC, AudiobookEngineHelpers.resolveMediaOrigin(null))
    }

    @Test
    fun extractMp4MetadataFromChannel_readsTrailingMoovCovrAndChpl_andHandlesInvalidFilesSafely() {
        val fakeJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x00, 0x10, 0x4A, 0x46, 0x49, 0x46, 0x00, 0x01, 0xFF.toByte(), 0xD9.toByte())
        val chplPayload = buildNeroChplPayload(
            listOf(
                0L to "Introduction",
                60_000_000L * 10L to "Chapter 1",
            ),
        )
        val mp4Bytes = buildSyntheticMp4WithTrailingMoov(
            mdatSize = 128 * 1024,
            jpegBytes = fakeJpeg,
            chplPayload = chplPayload,
        )

        val tmpFile = File.createTempFile("subcolab_test_m4b_", ".m4b")
        try {
            tmpFile.writeBytes(mp4Bytes)
            RandomAccessFile(tmpFile, "r").use { raf ->
                raf.channel.use { ch ->
                    val scanned = AudiobookChapterParser.extractMp4MetadataFromChannel(ch, ch.size())
                    assertNotNull("Expected embedded covr image bytes from trailing moov", scanned.coverBytes)
                    assertArrayEquals(fakeJpeg, scanned.coverBytes)
                    assertNotNull("Expected embedded Nero chpl payload from trailing moov", scanned.chplPayload)
                    val decodedChapters = AudiobookChapterParser.decodeNeroChplBox(
                        chplPayload = scanned.chplPayload!!,
                        uriString = "content://test/book.m4b",
                        totalDurationMs = 180_000L,
                    )
                    assertEquals(2, decodedChapters.size)
                    assertEquals("Introduction", decodedChapters[0].title)
                    assertEquals("Chapter 1", decodedChapters[1].title)
                }
            }
        } finally {
            tmpFile.delete()
        }

        // Invalid / truncated input returns null safely without throwing.
        val badFile = File.createTempFile("subcolab_test_bad_", ".m4b")
        try {
            badFile.writeBytes(byteArrayOf(0x00, 0x00, 0x00, 0x04, 'b'.code.toByte(), 'a'.code.toByte(), 'd'.code.toByte(), '!'.code.toByte()))
            RandomAccessFile(badFile, "r").use { raf ->
                raf.channel.use { ch ->
                    assertNull(AudiobookChapterParser.extractMp4CovrFromChannel(ch, ch.size()))
                    assertNull(AudiobookChapterParser.findChplFromChannel(ch, ch.size()))
                }
            }
        } finally {
            badFile.delete()
        }
    }

    @Test
    fun tempCacheSweeper_protectsAudioArtCache() {
        assertTrue(TempCacheSweeper.isProtectedEntryName("audio_art_cache"))
        assertFalse(TempCacheSweeper.isTempWorkEntryName("audio_art_cache"))
        assertFalse(
            TempCacheSweeper.isOrphanedCacheEntryEligible(
                entryName = "audio_art_cache",
                lastModifiedMs = 1L,
                nowMs = 10L * 24L * 60L * 60L * 1000L,
            ),
        )
    }

    private fun box(type: String, payload: ByteArray): ByteArray {
        val out = ByteBuffer.allocate(8 + payload.size).order(ByteOrder.BIG_ENDIAN)
        out.putInt(8 + payload.size)
        out.put(type.toByteArray(Charsets.ISO_8859_1))
        out.put(payload)
        return out.array()
    }

    private fun buildNeroChplPayload(entries: List<Pair<Long, String>>): ByteArray {
        val baos = ByteArrayOutputStream()
        // version(1) + flags(3) + reserved(4) + count(1)
        baos.write(1)
        baos.write(byteArrayOf(0, 0, 0))
        baos.write(byteArrayOf(0, 0, 0, 0))
        baos.write(entries.size)
        entries.forEach { (start100ns, title) ->
            val tBytes = title.toByteArray(Charsets.UTF_8)
            val ts = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN).putLong(start100ns).array()
            baos.write(ts)
            baos.write(tBytes.size)
            baos.write(tBytes)
        }
        return baos.toByteArray()
    }

    private fun buildSyntheticMp4WithTrailingMoov(
        mdatSize: Int,
        jpegBytes: ByteArray,
        chplPayload: ByteArray,
    ): ByteArray {
        val ftyp = box("ftyp", "M4B \u0000\u0000\u0000\u0000M4B isom".toByteArray(Charsets.ISO_8859_1))
        val mdat = box("mdat", ByteArray(mdatSize))

        val dataPayload = ByteBuffer.allocate(8 + jpegBytes.size).order(ByteOrder.BIG_ENDIAN)
            .putInt(13) // JPEG type indicator
            .putInt(0)  // locale
            .put(jpegBytes)
            .array()
        val dataBox = box("data", dataPayload)
        val covrBox = box("covr", dataBox)
        val ilstBox = box("ilst", covrBox)
        // ISO BMFF FullBox `meta`: 4-byte version/flags header + child boxes.
        val metaPayload = ByteArray(4 + ilstBox.size).also {
            System.arraycopy(ilstBox, 0, it, 4, ilstBox.size)
        }
        val metaBox = box("meta", metaPayload)
        val chplBox = box("chpl", chplPayload)
        val udtaBox = box("udta", chplBox + metaBox)
        val moovBox = box("moov", udtaBox)

        return ftyp + mdat + moovBox
    }
}
