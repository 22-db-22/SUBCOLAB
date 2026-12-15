package com.subcolab.android

import com.subcolab.android.util.TempCacheSweeper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class TempCacheSweeperTest {

    @Test
    fun startupSweep_deletesOrphanedCacheOlderThan24Hours_andKeepsRecentAndProtected() {
        val tempRoot = Files.createTempDirectory("subcolab_sweep_test").toFile()
        try {
            val filesDir = File(tempRoot, "files").apply { mkdirs() }
            val cacheDir = File(tempRoot, "cache").apply { mkdirs() }

            val vaultDir = File(filesDir, ".subcolab_vault/v1").apply { mkdirs() }
            val sharedMediaDir = File(filesDir, ".subcolab_data/shared_media").apply { mkdirs() }
            val settingsXml = File(filesDir, "shared_prefs/subcolab_settings.xml").apply {
                parentFile?.mkdirs()
                writeText("<map/>")
            }
            val vaultVideo = File(vaultDir, "secret.mp4").apply { writeBytes(ByteArray(32) { 1 }) }
            val sharedTrack = File(sharedMediaDir, "song.m4a").apply { writeBytes(ByteArray(32) { 2 }) }

            val cacheNomedia = File(cacheDir, ".nomedia").apply { writeText("") }
            val oldExtractDir = File(cacheDir, "extract_audio_abc").apply { mkdirs() }
            val oldChunk = File(oldExtractDir, "subcolab_extracted_123.m4a").apply { writeBytes(ByteArray(64) { 3 }) }
            val oldPart = File(cacheDir, "subcolab_pack_xyz.mp4.part").apply { writeBytes(ByteArray(48) { 4 }) }
            val recentChunk = File(cacheDir, "local_audio_new/audio.m4a").apply {
                parentFile?.mkdirs()
                writeBytes(ByteArray(24) { 5 })
            }

            // Even if a folder named shared_media or .subcolab_vault or subcolab_settings ever appeared inside cacheDir,
            // it must NEVER be deleted by the sweep.
            val protectedInCache = File(cacheDir, "shared_media/keep.mp4").apply {
                parentFile?.mkdirs()
                writeBytes(ByteArray(16) { 6 })
            }

            val nowMs = 1_700_000_000_000L
            val olderThan24h = nowMs - (TempCacheSweeper.DEFAULT_ORPHAN_AGE_MS + 60_000L)
            val recentMs = nowMs - (2L * 60L * 60L * 1000L)

            vaultVideo.setLastModified(olderThan24h)
            sharedTrack.setLastModified(olderThan24h)
            settingsXml.setLastModified(olderThan24h)
            cacheNomedia.setLastModified(olderThan24h)
            oldChunk.setLastModified(olderThan24h)
            oldExtractDir.setLastModified(olderThan24h)
            oldPart.setLastModified(olderThan24h)
            protectedInCache.setLastModified(olderThan24h)
            recentChunk.setLastModified(recentMs)
            recentChunk.parentFile?.setLastModified(recentMs)

            val result = TempCacheSweeper.sweepOrphanedDirectoryTree(
                rootCacheDir = cacheDir,
                nowMs = nowMs,
                maxAgeMs = TempCacheSweeper.DEFAULT_ORPHAN_AGE_MS,
                protectedDirs = listOf(vaultDir, sharedMediaDir, settingsXml.parentFile!!),
            )

            assertFalse("Orphaned ffmpeg audio chunk >24h must be deleted", oldChunk.exists())
            assertFalse("Orphaned empty temp folder >24h must be deleted", oldExtractDir.exists())
            assertFalse("Orphaned .part file >24h must be deleted", oldPart.exists())
            assertEquals(2, result.deletedFiles)
            assertEquals(1, result.deletedDirs)
            assertEquals(64L + 48L, result.freedBytes)

            assertTrue(".nomedia must remain untouched", cacheNomedia.exists())
            assertTrue("Recent temp audio (<24h) must remain untouched", recentChunk.exists())
            assertTrue("Protected vault file must never be touched", vaultVideo.exists())
            assertTrue("Protected shared_media file must never be touched", sharedTrack.exists())
            assertTrue("Protected settings file must never be touched", settingsXml.exists())
            assertTrue("Protected named entry in cache must never be touched", protectedInCache.exists())
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun cleanupPartialDownloadSiblings_removesCancelledYtDlpPartsAndFormatFragments() {
        val dir = Files.createTempDirectory("subcolab_part_test").toFile()
        try {
            val targetMp4 = File(dir, "subcolab_pack_42.mp4").apply { writeBytes(ByteArray(10)) }
            val dotPart = File(dir, "subcolab_pack_42.mp4.part").apply { writeBytes(ByteArray(10)) }
            val fragPart = File(dir, "subcolab_pack_42.mp4.part-Frag3.part").apply { writeBytes(ByteArray(10)) }
            val fVideo = File(dir, "subcolab_pack_42.f137.mp4").apply { writeBytes(ByteArray(10)) }
            val fAudio = File(dir, "subcolab_pack_42.f251.webm").apply { writeBytes(ByteArray(10)) }
            val ytdl = File(dir, "subcolab_pack_42.mp4.ytdl").apply { writeBytes(ByteArray(10)) }
            val tempMp4 = File(dir, "subcolab_pack_42.temp.mp4").apply { writeBytes(ByteArray(10)) }
            val unrelatedKeep = File(dir, "other_video.mp4").apply { writeBytes(ByteArray(10)) }

            val deletedCount = TempCacheSweeper.cleanupPartialDownloadSiblings(
                targetFile = targetMp4,
                deleteTargetToo = true,
            )

            assertEquals(7, deletedCount)
            assertFalse(targetMp4.exists())
            assertFalse(dotPart.exists())
            assertFalse(fragPart.exists())
            assertFalse(fVideo.exists())
            assertFalse(fAudio.exists())
            assertFalse(ytdl.exists())
            assertFalse(tempMp4.exists())
            assertTrue("Unrelated file must remain untouched", unrelatedKeep.exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun protectedEntryNames_neverMarkedEligibleForDeletion() {
        val nowMs = 1_700_000_000_000L
        val ancientMs = nowMs - (100L * 24L * 60L * 60L * 1000L)
        assertFalse(TempCacheSweeper.isOrphanedCacheEntryEligible(".subcolab_vault", ancientMs, nowMs))
        assertFalse(TempCacheSweeper.isOrphanedCacheEntryEligible("shared_media", ancientMs, nowMs))
        assertFalse(TempCacheSweeper.isOrphanedCacheEntryEligible("subcolab_settings.xml", ancientMs, nowMs))
        assertFalse(TempCacheSweeper.isOrphanedCacheEntryEligible(".subcolab_logs", ancientMs, nowMs))
        assertFalse(TempCacheSweeper.isOrphanedCacheEntryEligible("thumbs", ancientMs, nowMs))
        assertFalse(TempCacheSweeper.isOrphanedCacheEntryEligible("whisper_models", ancientMs, nowMs))
        assertFalse(TempCacheSweeper.isOrphanedCacheEntryEligible(".nomedia", ancientMs, nowMs))
        assertTrue(TempCacheSweeper.isOrphanedCacheEntryEligible("subcolab_relay_audio.webm.part", ancientMs, nowMs))
    }

    @Test
    fun sweepEnforcesWorkDirAgeAndCacheCapWhileKeepingProtectedDirs() {
        val cacheRoot = Files.createTempDirectory("subcolab_cap_test").toFile()
        try {
            val workDir = File(cacheRoot, "dl_mp4_orphan").apply { mkdirs() }
            val workTempFile = File(workDir, "temp.mp4").apply { writeBytes(ByteArray(100)) }

            val oldestCache = File(cacheRoot, "misc_old.bin").apply { writeBytes(ByteArray(120)) }
            val newestCache = File(cacheRoot, "misc_new.bin").apply { writeBytes(ByteArray(80)) }
            val protectedThumbs = File(cacheRoot, "thumbs/cover.jpg").apply {
                parentFile?.mkdirs()
                writeBytes(ByteArray(200))
            }

            val nowMs = 1_700_000_000_000L
            // 8h old -> exceeds 6h tempWorkDirMaxAgeMs, under 24h general maxAgeMs
            val eightHoursAgo = nowMs - (8L * 60L * 60L * 1000L)
            val twoHoursAgo = nowMs - (2L * 60L * 60L * 1000L)
            val oneHourAgo = nowMs - (1L * 60L * 60L * 1000L)

            workTempFile.setLastModified(eightHoursAgo)
            workDir.setLastModified(eightHoursAgo)
            oldestCache.setLastModified(twoHoursAgo)
            newestCache.setLastModified(oneHourAgo)
            protectedThumbs.setLastModified(eightHoursAgo)

            val result = TempCacheSweeper.sweepOrphanedDirectoryTree(
                rootCacheDir = cacheRoot,
                nowMs = nowMs,
                maxAgeMs = TempCacheSweeper.DEFAULT_ORPHAN_AGE_MS,
                tempWorkDirMaxAgeMs = TempCacheSweeper.DEFAULT_WORK_DIR_ORPHAN_AGE_MS,
                maxTotalBytes = 100L,
            )

            assertFalse("Work dir artifact >6h must be removed", workTempFile.exists())
            assertFalse("Empty work dir >6h must be removed", workDir.exists())
            assertFalse("Oldest non-protected cache file must be evicted to satisfy 100B cap", oldestCache.exists())
            assertTrue("Newest cache file within 100B cap should remain", newestCache.exists())
            assertTrue("Protected thumbs entry must never be evicted", protectedThumbs.exists())
            assertEquals(2, result.deletedFiles)
            assertEquals(1, result.deletedDirs)
            assertEquals(220L, result.freedBytes)
        } finally {
            cacheRoot.deleteRecursively()
        }
    }
}
