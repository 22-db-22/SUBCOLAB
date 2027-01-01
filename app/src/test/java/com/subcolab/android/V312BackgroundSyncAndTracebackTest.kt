package com.subcolab.android

import android.content.pm.ServiceInfo
import android.os.Build
import com.subcolab.android.colab.ColabClient
import com.subcolab.android.media.AudiobookAudioPrep
import com.subcolab.android.media.SpeechEncoderChoice
import com.subcolab.android.model.ColabLifecycleEvent
import com.subcolab.android.model.EbookSyncHelpers
import com.subcolab.android.service.SubcolabForegroundService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class V312BackgroundSyncAndTracebackTest {

    @Test
    fun colabFailureMessagePreservesAnsiStrippedTracebackAndTailOnSystemExit() {
        val tailBuffer = ColabClient.Companion.OutputTailBuffer(maxLines = 5)
        tailBuffer.addLine("STAGE=LOCATE_FILES")
        tailBuffer.addLine("@@SUBCOLAB_HEARTBEAT@@")
        tailBuffer.addLine("line-1")
        tailBuffer.addLine("line-2")
        tailBuffer.addLine("line-3")
        tailBuffer.addLine("\u001B[31m[LOCATE_FILES] Found 0/25 uploaded audio chunks\u001B[0m")
        tailBuffer.addLine("cwd=/content")

        val traceback = listOf(
            "\u001B[0;31mTraceback (most recent call last):\u001B[0m",
            "  File \"audiobook_sync_worker.py\", line 600, in <module>",
            "    raise SystemExit(1)",
            "SystemExit: 1",
        )

        val formatted = ColabClient.formatExecutionFailureMessage(
            errorSummary = "SystemExit: 1",
            tracebackLines = traceback,
            outputTailLines = tailBuffer.snapshot(),
            maxLines = 5,
        )

        assertTrue(formatted.contains("SystemExit: 1"))
        assertTrue(formatted.contains("--- Python traceback ---"))
        assertTrue(formatted.contains("audiobook_sync_worker.py"))
        assertTrue(formatted.contains("--- Output tail ---"))
        assertTrue(formatted.contains("[LOCATE_FILES] Found 0/25 uploaded audio chunks"))
        assertTrue(formatted.contains("cwd=/content"))
        assertFalse("ANSI escape sequences must be stripped", formatted.contains("\u001B["))
        assertFalse("Heartbeat noise must be excluded from failure tail", formatted.contains("@@SUBCOLAB_HEARTBEAT@@"))
        assertFalse("Tail buffer must cap old lines", formatted.contains("STAGE=LOCATE_FILES"))
    }

    @Test
    fun stripAnsiCodesRemovesColorSequences() {
        val raw = "\u001B[1;31mRuntimeError\u001B[0m: \u001B[33mpip install failed\u001B[0m"
        assertEquals("RuntimeError: pip install failed", ColabClient.stripAnsiCodes(raw))
    }

    @Test
    fun singlePassSegmentArgsUseLibopusAndSegmentFlagWithThreadCap() {
        val opus = SpeechEncoderChoice(
            encoderName = "libopus",
            bitrate = "20k",
            extension = "opus",
            mimeType = "audio/ogg",
        )
        val args = AudiobookAudioPrep.buildSinglePassSegmentArgs(
            inputPath = "/tmp/book.m4b",
            outputPattern = "/tmp/out/part_%d.opus",
            encoder = opus,
            segmentTimeSec = 1800,
            threadCap = 2,
        )

        assertEquals("-f", args[args.indexOf("segment") - 1])
        assertEquals("1800", args[args.indexOf("-segment_time") + 1])
        assertEquals("1", args[args.indexOf("-reset_timestamps") + 1])
        assertEquals("2", args[args.indexOf("-threads") + 1])
        assertEquals("libopus", args[args.indexOf("-c:a") + 1])
        assertEquals("20k", args[args.indexOf("-b:a") + 1])
        assertEquals("voip", args[args.indexOf("-application") + 1])
        assertEquals("0", args[args.indexOf("-compression_level") + 1])
        assertEquals("/tmp/out/part_%d.opus", args.last())
        assertFalse("Should not emit -ss for full-book single pass", args.contains("-ss"))
    }

    @Test
    fun singlePassSegmentArgsSupportAacFallbackAndOptionalRange() {
        val aac = SpeechEncoderChoice(
            encoderName = "aac",
            bitrate = "24k",
            extension = "m4a",
            mimeType = "audio/mp4",
        )
        val args = AudiobookAudioPrep.buildSinglePassSegmentArgs(
            inputPath = "/tmp/book.m4b",
            outputPattern = "/tmp/out/part_%d.m4a",
            encoder = aac,
            segmentTimeSec = 1800,
            rangeStartMs = 60_000L,
            rangeDurationMs = 3_600_000L,
            threadCap = 2,
        )

        assertEquals("aac", args[args.indexOf("-c:a") + 1])
        assertEquals("24k", args[args.indexOf("-b:a") + 1])
        assertEquals("movflags=+faststart", args[args.indexOf("-segment_format_options") + 1])
        assertEquals("60.000", args[args.indexOf("-ss") + 1])
        assertEquals("3600.000", args[args.indexOf("-t") + 1])
        assertEquals("segment", args[args.indexOf("-f") + 1])
    }

    @Test
    fun backgroundSyncFgsHelpersAndWakeStopRulesAreCorrect() {
        assertEquals(
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING,
            SubcolabForegroundService.resolveSyncFgsType(35),
        )
        assertEquals(
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            SubcolabForegroundService.resolveSyncFgsType(Build.VERSION_CODES.Q),
        )
        assertEquals(0, SubcolabForegroundService.resolveSyncFgsType(Build.VERSION_CODES.O))

        assertTrue(
            SubcolabForegroundService.shouldStopSyncFgs(
                hasActiveSync = false,
                hasActiveJob = false,
                hasQueuedJobs = false,
                isMusicSessionActive = false,
            ),
        )
        assertFalse(
            SubcolabForegroundService.shouldStopSyncFgs(
                hasActiveSync = true,
                hasActiveJob = false,
                hasQueuedJobs = false,
                isMusicSessionActive = false,
            ),
        )
        assertFalse(
            SubcolabForegroundService.shouldStopSyncFgs(
                hasActiveSync = false,
                hasActiveJob = false,
                hasQueuedJobs = false,
                isMusicSessionActive = true,
            ),
        )
    }

    @Test
    fun readerNeverClearsGlobalAwakeFlagAndWatchdogEventExists() {
        assertFalse(
            EbookSyncHelpers.shouldClearKeepScreenOnFlag(
                localKeepScreenOn = false,
                globalKeepScreenAwake = true,
            ),
        )
        assertFalse(
            EbookSyncHelpers.shouldClearKeepScreenOnFlag(
                localKeepScreenOn = true,
                globalKeepScreenAwake = false,
            ),
        )
        assertTrue(
            EbookSyncHelpers.shouldClearKeepScreenOnFlag(
                localKeepScreenOn = false,
                globalKeepScreenAwake = false,
            ),
        )
        assertEquals("T4_IDLE_WATCHDOG_ARMED", ColabLifecycleEvent.T4_IDLE_WATCHDOG_ARMED.token)
    }

    @Test
    fun colabSyncWorkerBypassesPyAvWithFfmpegFloat32Decode() {
        val workerFile = listOf(
            File("src/main/assets/audiobook_sync_worker.py"),
            File("app/src/main/assets/audiobook_sync_worker.py"),
        ).firstOrNull { it.isFile }
            ?: error("Could not locate audiobook_sync_worker.py from working dir ${File(".").absolutePath}")

        val script = workerFile.readText(Charsets.UTF_8)

        assertTrue("Worker must decode via ffmpeg f32le", script.contains("\"-f\", \"f32le\""))
        assertTrue("Worker must decode mono 16 kHz to pipe:1", script.contains("\"-ac\", \"1\", \"-ar\", \"16000\", \"pipe:1\""))
        assertTrue("Worker must convert PCM bytes to float32 NumPy array", script.contains("np.frombuffer(pcm, dtype=np.float32)"))
        assertTrue("Worker must guard empty decoded audio", script.contains("audio_np.size == 0"))
        assertTrue(
            "Worker must pass audio_np directly into model.transcribe",
            Regex("""model\.transcribe\(\s*audio_np\s*,""").containsMatchIn(script),
        )
        assertTrue("Worker must disable HF telemetry in headless Colab", script.contains("HF_HUB_DISABLE_TELEMETRY"))
        assertTrue("Worker must disable implicit HF token fetch in headless Colab", script.contains("HF_HUB_DISABLE_IMPLICIT_TOKEN"))
        assertFalse("Worker must not call PyAV av.open", Regex("""\bav\.open\s*\(""").containsMatchIn(script))
        assertFalse("Worker must not call faster_whisper decode_audio", Regex("""\bdecode_audio\s*\(""").containsMatchIn(script))
    }
}
