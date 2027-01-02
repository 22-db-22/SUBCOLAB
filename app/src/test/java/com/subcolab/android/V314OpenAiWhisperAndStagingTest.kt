package com.subcolab.android

import com.subcolab.android.media.StagedSyncChunk
import com.subcolab.android.media.SyncStagingManager
import com.subcolab.android.util.TempCacheSweeper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class V314OpenAiWhisperAndStagingTest {

    private fun locateWorkerScript(): File {
        return listOf(
            File("src/main/assets/audiobook_sync_worker.py"),
            File("app/src/main/assets/audiobook_sync_worker.py"),
        ).firstOrNull { it.isFile }
            ?: error("Could not locate audiobook_sync_worker.py from ${File(".").absolutePath}")
    }

    @Test
    fun syncWorkerUsesNativeOpenAiWhisperAndBansBrokenCuda12AndPyAvApis() {
        val script = locateWorkerScript().readText(Charsets.UTF_8)

        // Banned Python 3.13 / CUDA 13 / PyTorch 2.9+ broken APIs
        assertFalse("Must not reference faster_whisper", Regex("""\bfaster_whisper\b""").containsMatchIn(script))
        assertFalse("Must not reference faster-whisper", script.contains("faster-whisper"))
        assertFalse("Must not call PyAV av.open", Regex("""\bav\.open\s*\(""").containsMatchIn(script))
        assertFalse("Must not call torchaudio.load", Regex("""\btorchaudio\.load\s*\(""").containsMatchIn(script))
        assertFalse("Must not call torchaudio.save", Regex("""\btorchaudio\.save\s*\(""").containsMatchIn(script))
        assertFalse("Must not call torchaudio.info", Regex("""\btorchaudio\.info\s*\(""").containsMatchIn(script))
        assertFalse("Must not install PyPI ctc-forced-aligner", script.contains("ctc-forced-aligner"))

        // Required native PyTorch openai-whisper turbo stack + ffmpeg f32le decode
        assertTrue("Must install/use openai-whisper", script.contains("openai-whisper"))
        assertTrue("Must load whisper turbo model", script.contains("whisper.load_model(\"turbo\""))
        assertTrue("Must disable condition_on_previous_text", script.contains("condition_on_previous_text=False"))
        assertTrue("Must set verbose=False", script.contains("verbose=False"))
        assertTrue("Must use ffmpeg f32le stdout pipe", script.contains("\"-f\", \"f32le\", \"-ac\", \"1\", \"-ar\", \"16000\", \"pipe:1\""))
        assertTrue("Must disable HF telemetry", script.contains("HF_HUB_DISABLE_TELEMETRY"))
        assertTrue("Must disable implicit HF token", script.contains("HF_HUB_DISABLE_IMPLICIT_TOKEN"))
    }

    @Test
    fun syncWorkerHasPreflightWindowingMemoryCleanupAndStrictJson() {
        val script = locateWorkerScript().readText(Charsets.UTF_8)

        assertTrue("Must check CUDA availability in preflight", script.contains("torch.cuda.is_available"))
        assertTrue("Must verify ffmpeg binary in preflight", script.contains("""shutil.which("ffmpeg")"""))
        assertTrue("Must verify non-empty uploaded chunks", script.contains("os.path.getsize"))
        assertTrue("Must release CUDA cache between chunks", script.contains(".cuda.empty_cache()"))
        assertTrue("Must run gc.collect between chunks", script.contains("gc.collect()"))
        assertTrue("Must move emissions to CPU during windowing", script.contains(".cpu()"))
        assertTrue("Must normalize unicode text for MMS_FA", script.contains("unicodedata.normalize"))
        assertTrue("Must interpolate empty-sentence timings", script.contains("interpolate_missing_sentence_timings"))
        assertTrue("Must forbid NaN/Inf in output JSON", script.contains("allow_nan=False"))
        assertTrue("Must emit flushed @@SUBCOLAB_STATUS@@ lines", script.contains("@@SUBCOLAB_STATUS@@") && script.contains("flush=True"))
        assertTrue("Must report STAGE on failure", script.contains("STAGE="))
    }

    @Test
    fun syncWorkerPassesPythonPyCompileWhenPython3Available() {
        val worker = locateWorkerScript()
        val hasPython = runCatching {
            val p = ProcessBuilder("python3", "--version")
                .redirectErrorStream(true)
                .start()
            p.waitFor() == 0
        }.getOrDefault(false)
        if (!hasPython) return

        val tempPyc = Files.createTempFile("audiobook_sync_worker_", ".pyc").toFile()
        try {
            val proc = ProcessBuilder(
                "python3",
                "-c",
                "import py_compile, sys; py_compile.compile(sys.argv[1], cfile=sys.argv[2], doraise=True)",
                worker.absolutePath,
                tempPyc.absolutePath,
            ).redirectErrorStream(true).start()
            val output = proc.inputStream.bufferedReader(Charsets.UTF_8).readText()
            val exitCode = proc.waitFor()
            assertEquals("python3 py_compile failed:\n$output", 0, exitCode)
        } finally {
            runCatching { tempPyc.delete() }
        }
    }

    @Test
    fun stagingManagerReusesMatchingChunksAndRejectsMismatchOrCorruption() {
        val cacheDir = Files.createTempDirectory("subcolab_staging_test_").toFile()
        try {
            val stagingDir = SyncStagingManager.stagingDirForItem(cacheDir, "book:abc/123")
            stagingDir.mkdirs()
            val p0 = File(stagingDir, "part_0.opus").apply { writeBytes(ByteArray(128) { 1 }) }
            val p1 = File(stagingDir, "part_1.opus").apply { writeBytes(ByteArray(64) { 2 }) }
            val fp = SyncStagingManager.buildFingerprint(
                itemId = "book:abc/123",
                fileSizeBytes = 702_000_000L,
                lastModifiedMs = 1_700_000_000_000L,
                encoderName = "libopus",
                bitrate = "20k",
                extraTag = "single:3600000",
            )
            val chunks = listOf(
                StagedSyncChunk(p0.name, 0L, 1_800_000L),
                StagedSyncChunk(p1.name, 1_800_000L, 1_800_000L),
            )
            SyncStagingManager.saveManifest(stagingDir, fp, chunks, nowMs = 10_000L)

            // Exact fingerprint + valid files => reused
            val reused = SyncStagingManager.loadReusableChunks(stagingDir, fp)
            assertNotNull(reused)
            assertEquals(2, reused!!.size)
            assertEquals("part_0.opus", reused[0].fileName)
            assertEquals(1_800_000L, reused[1].offsetMs)

            // Changed encoder / fileSize => rejected
            val badFp = SyncStagingManager.buildFingerprint(
                itemId = "book:abc/123",
                fileSizeBytes = 702_000_001L,
                lastModifiedMs = 1_700_000_000_000L,
                encoderName = "libopus",
                bitrate = "20k",
                extraTag = "single:3600000",
            )
            assertNull(SyncStagingManager.loadReusableChunks(stagingDir, badFp))

            // Zero-byte chunk => rejected
            p1.writeBytes(ByteArray(0))
            assertNull(SyncStagingManager.loadReusableChunks(stagingDir, fp))

            // Delete immediately on success/cancel
            assertTrue(SyncStagingManager.deleteStagingDir(stagingDir))
            assertFalse(stagingDir.exists())
        } finally {
            cacheDir.deleteRecursively()
        }
    }

    @Test
    fun tempCacheSweeperKeepsFreshStagingDirsPastSixHoursAndDeletesAfter24Hours() {
        val cacheDir = Files.createTempDirectory("subcolab_sweep_staging_").toFile()
        try {
            val nowMs = 10L * 24L * 60L * 60L * 1000L
            val freshStaging = SyncStagingManager.stagingDirForItem(cacheDir, "fresh_book").apply { mkdirs() }
            val freshChunk = File(freshStaging, "part_0.opus").apply { writeBytes(ByteArray(200)) }
            val freshManifest = File(freshStaging, SyncStagingManager.MANIFEST_FILE_NAME).apply {
                writeText("""{"fingerprint":"ok","chunks":[]}""", Charsets.UTF_8)
                setLastModified(nowMs - 10L * 60L * 60L * 1000L) // 10h old (>6h workDir TTL, <24h staging TTL)
            }
            freshChunk.setLastModified(nowMs - 10L * 60L * 60L * 1000L)
            freshStaging.setLastModified(nowMs - 10L * 60L * 60L * 1000L)

            val expiredStaging = SyncStagingManager.stagingDirForItem(cacheDir, "old_book").apply { mkdirs() }
            val expiredChunk = File(expiredStaging, "part_0.opus").apply { writeBytes(ByteArray(300)) }
            val expiredManifest = File(expiredStaging, SyncStagingManager.MANIFEST_FILE_NAME).apply {
                writeText("""{"fingerprint":"old","chunks":[]}""", Charsets.UTF_8)
                setLastModified(nowMs - 25L * 60L * 60L * 1000L) // 25h old (>=24h)
            }
            expiredChunk.setLastModified(nowMs - 25L * 60L * 60L * 1000L)
            expiredStaging.setLastModified(nowMs - 25L * 60L * 60L * 1000L)

            val res = TempCacheSweeper.sweepOrphanedDirectoryTree(
                rootCacheDir = cacheDir,
                nowMs = nowMs,
                maxAgeMs = TempCacheSweeper.DEFAULT_ORPHAN_AGE_MS,
                tempWorkDirMaxAgeMs = TempCacheSweeper.DEFAULT_WORK_DIR_ORPHAN_AGE_MS,
                maxTotalBytes = 10L * 1024L * 1024L,
            )

            assertTrue("10h old staging dir must survive 6h workDir sweep", freshStaging.exists() && freshChunk.exists() && freshManifest.exists())
            assertFalse("25h old staging dir must be deleted after 24h", expiredStaging.exists())
            assertFalse("Expired chunk must be deleted", expiredChunk.exists())
            assertFalse("Expired manifest must be deleted", expiredManifest.exists())
            assertTrue("Sweep must report deleted staging dir and bytes", res.deletedDirs >= 1 && res.freedBytes >= 300L)
        } finally {
            cacheDir.deleteRecursively()
        }
    }
}
