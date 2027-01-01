package com.subcolab.android

import com.subcolab.android.media.ClipMediaInfo
import com.subcolab.android.media.DownloadErrorDiagnosis
import com.subcolab.android.media.FfmpegCutMergeEngine
import com.subcolab.android.media.FfmpegResolutionPreset
import com.subcolab.android.media.FfmpegThermalStopException
import com.subcolab.android.media.SmartDownloadExecutor
import com.subcolab.android.media.SmartDownloaderMode
import com.subcolab.android.model.LibraryLayoutBackupCodec
import com.subcolab.android.model.LibraryPrefsState
import com.subcolab.android.model.MainTab
import com.subcolab.android.model.MainTabLayout
import com.subcolab.android.model.PodcastFolder
import com.subcolab.android.model.PodcastResumeState
import com.subcolab.android.service.FfmpegCancelReason
import com.subcolab.android.service.FfmpegJobMode
import com.subcolab.android.service.FfmpegJobState
import com.subcolab.android.service.FfmpegJobStateReducer
import com.subcolab.android.service.FfmpegJobStatus
import com.subcolab.android.util.ImageBitmapCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class FfmpegTabBackupAndSafetyTest {

    @Test
    fun mainTabLayout_orderAndCoexistenceWithErrorTab() {
        assertEquals(
            listOf(MainTab.GENERAL, MainTab.VIDEOS, MainTab.AUDIOBOOKS, MainTab.PODCASTS, MainTab.AUDIO),
            MainTabLayout.computeVisibleTabs(hasCancelledOrError = false, showFfmpegTab = false),
        )
        assertEquals(
            listOf(MainTab.FFMPEG, MainTab.GENERAL, MainTab.VIDEOS, MainTab.AUDIOBOOKS, MainTab.PODCASTS, MainTab.AUDIO),
            MainTabLayout.computeVisibleTabs(hasCancelledOrError = false, showFfmpegTab = true),
        )
        assertEquals(
            listOf(
                MainTab.CANCELLED_ERROR,
                MainTab.FFMPEG,
                MainTab.GENERAL,
                MainTab.VIDEOS,
                MainTab.AUDIOBOOKS,
                MainTab.PODCASTS,
                MainTab.AUDIO,
            ),
            MainTabLayout.computeVisibleTabs(hasCancelledOrError = true, showFfmpegTab = true),
        )
    }

    @Test
    fun mainTabLayout_selectionStableOnLeftInsertRemoveAndFallbackToGeneral() {
        val withBoth = MainTabLayout.computeVisibleTabs(hasCancelledOrError = true, showFfmpegTab = true)
        val withoutFfmpeg = MainTabLayout.computeVisibleTabs(hasCancelledOrError = true, showFfmpegTab = false)
        val baseOnly = MainTabLayout.computeVisibleTabs(hasCancelledOrError = false, showFfmpegTab = false)

        // Staying on VIDEOS stays pinned to VIDEOS even as left tabs shift indices.
        assertEquals(MainTab.VIDEOS, MainTabLayout.resolveSafeSelectedTab(MainTab.VIDEOS, withBoth))
        assertEquals(3, MainTabLayout.pageIndexOf(MainTab.VIDEOS, withBoth))
        assertEquals(2, MainTabLayout.pageIndexOf(MainTab.VIDEOS, withoutFfmpeg))
        assertEquals(1, MainTabLayout.pageIndexOf(MainTab.VIDEOS, baseOnly))

        // Auto-hiding FFMPEG while selected safely falls back to GENERAL.
        assertEquals(MainTab.GENERAL, MainTabLayout.resolveSafeSelectedTab(MainTab.FFMPEG, withoutFfmpeg))
        assertEquals(1, MainTabLayout.pageIndexOf(MainTab.GENERAL, withoutFfmpeg))
        assertEquals(MainTab.GENERAL, MainTabLayout.resolveSafeSelectedTab(MainTab.FFMPEG, baseOnly))
        assertEquals(0, MainTabLayout.pageIndexOf(MainTab.GENERAL, baseOnly))
    }

    @Test
    fun ffmpegJobStateReducer_transitionsAndNeverStuckAt99OnFailure() {
        val start = FfmpegJobStateReducer.onStart(
            previous = FfmpegJobState(),
            jobId = "job-1",
            mode = FfmpegJobMode.MERGE,
            statusText = "Merging clips...",
            outputNames = listOf("merged.mp4"),
            clipLabels = listOf("clip1.mp4", "clip2.mp4"),
            isVideo = true,
            nowMs = 1000L,
        )
        assertTrue(start.isRunning)
        assertTrue(FfmpegJobStateReducer.shouldShowFfmpegTab(start.status))

        val mid = FfmpegJobStateReducer.onProgress(start, progress = 0.995f, statusText = "Finalizing...")
        assertEquals(0.99f, mid.progress, 0.001f)

        val failed = FfmpegJobStateReducer.onFailed(mid, errorMessage = "Encoder crashed", nowMs = 2000L)
        assertEquals(FfmpegJobStatus.FAILED, failed.status)
        assertEquals(0f, failed.progress, 0.001f)
        assertEquals("Encoder crashed", failed.errorMessage)
        assertTrue(FfmpegJobStateReducer.shouldShowFfmpegTab(failed.status))

        val dismissed = FfmpegJobStateReducer.onDismissed(failed, nowMs = 3000L)
        assertEquals(FfmpegJobStatus.IDLE, dismissed.status)
        assertFalse(FfmpegJobStateReducer.shouldShowFfmpegTab(dismissed.status))

        val succeeded = FfmpegJobStateReducer.onSucceeded(mid, outcomes = emptyList(), nowMs = 4000L)
        assertEquals(FfmpegJobStatus.SUCCEEDED, succeeded.status)
        assertEquals(1f, succeeded.progress, 0.001f)
        assertEquals(1L, succeeded.completionSeq)
        assertFalse(FfmpegJobStateReducer.shouldShowFfmpegTab(succeeded.status))

        val cancelled = FfmpegJobStateReducer.onCancelled(mid, reason = "Cancelled by user", nowMs = 5000L)
        assertEquals(FfmpegJobStatus.CANCELLED, cancelled.status)
        assertEquals(0f, cancelled.progress, 0.001f)
        assertFalse(FfmpegJobStateReducer.shouldShowFfmpegTab(cancelled.status))
    }

    @Test
    fun ffmpegCutMergeEngine_resolutionPresetsAndSafeThreads() {
        val landscape = listOf(
            ClipMediaInfo(
                uriString = "file:///a.mp4",
                filePath = "/a.mp4",
                displayName = "A",
                isVideo = true,
                width = 1921,
                height = 1081,
            ),
        )
        val portrait = listOf(
            ClipMediaInfo(
                uriString = "file:///p.mp4",
                filePath = "/p.mp4",
                displayName = "P",
                isVideo = true,
                width = 1080,
                height = 1920,
            ),
        )

        assertEquals(1280 to 720, FfmpegCutMergeEngine.resolveReencodeDimensions(FfmpegResolutionPreset.P720, landscape))
        assertEquals(854 to 480, FfmpegCutMergeEngine.resolveReencodeDimensions(FfmpegResolutionPreset.P480, landscape))
        assertEquals(1920 to 1080, FfmpegCutMergeEngine.resolveReencodeDimensions(FfmpegResolutionPreset.MATCH_FIRST, landscape))

        assertEquals(720 to 1280, FfmpegCutMergeEngine.resolveReencodeDimensions(FfmpegResolutionPreset.P720, portrait))
        assertEquals(480 to 854, FfmpegCutMergeEngine.resolveReencodeDimensions(FfmpegResolutionPreset.P480, portrait))
        assertEquals(1080 to 1920, FfmpegCutMergeEngine.resolveReencodeDimensions(FfmpegResolutionPreset.MATCH_FIRST, portrait))

        assertEquals(2, FfmpegCutMergeEngine.computeSafeEncodeThreads(1))
        assertEquals(2, FfmpegCutMergeEngine.computeSafeEncodeThreads(4))
        assertEquals(3, FfmpegCutMergeEngine.computeSafeEncodeThreads(8))
    }

    @Test
    fun smartDownloadExecutor_capsAria2To4AndFailsFastOnRateLimit() {
        assertEquals(4, SmartDownloadExecutor.MAX_NON_YT_STREAMS)
        val args16 = SmartDownloadExecutor.buildAria2DownloaderArgs(16)
        assertTrue(args16.contains("-x 4 -s 4"))
        assertFalse(args16.contains("-x 16"))

        val diag429 = SmartDownloadExecutor.classifyDownloadError(
            errorText = "ERROR: HTTP Error 429: Too Many Requests",
            hadDownloadedBytes = false,
            usedAria2OrParallel = true,
        )
        assertEquals(DownloadErrorDiagnosis.RATE_LIMIT_OR_BOT_CHECK, diag429)

        val diagBot = SmartDownloadExecutor.classifyDownloadError(
            errorText = "Sign in to confirm you're not a bot",
            hadDownloadedBytes = false,
            usedAria2OrParallel = false,
        )
        assertEquals(DownloadErrorDiagnosis.RATE_LIMIT_OR_BOT_CHECK, diagBot)

        val initial = SmartDownloadExecutor.buildInitialPlan(
            url = "https://example.com/file.mp4",
            turboMultiStreamEnabled = true,
            nonYoutubeStreamCount = 16,
        )
        assertEquals(4, initial.streamCount)
        assertEquals(SmartDownloaderMode.ARIA2C_MULTI, initial.downloaderMode)

        val retry1 = SmartDownloadExecutor.planNextRecoveryStep(initial, DownloadErrorDiagnosis.RATE_LIMIT_OR_BOT_CHECK)
        assertNotNull(retry1)
        assertEquals(2, retry1!!.attemptNumber)
        assertEquals(1, retry1.streamCount)

        val retry2 = SmartDownloadExecutor.planNextRecoveryStep(retry1, DownloadErrorDiagnosis.RATE_LIMIT_OR_BOT_CHECK)
        assertNull(retry2)
    }

    @Test
    fun libraryLayoutBackup_roundTripMalformedRejectAndNonDestructiveMerge() {
        val current = LibraryPrefsState(
            podcastKeys = setOf("pod_existing"),
            hiddenAudioKeys = setOf("hidden_keep_me"),
            podcastResume = mapOf(
                "ep1" to PodcastResumeState(positionMs = 15_000L, durationMs = 60_000L, updatedAtMs = 100L),
            ),
            removedRecentKeys = setOf("rec_old"),
            videoFolders = listOf(
                PodcastFolder(id = "vf1", name = "Courses", itemKeys = listOf("p1"), updatedAtMs = 100L),
            ),
            podcastFolders = listOf(
                PodcastFolder(id = "pf1", name = "Tech", itemKeys = listOf("ep1"), updatedAtMs = 100L),
            ),
        )

        val backup = LibraryLayoutBackupCodec.buildBackup(
            prefs = current.copy(
                podcastKeys = setOf("pod_new"),
                podcastResume = mapOf(
                    "ep1" to PodcastResumeState(positionMs = 45_000L, durationMs = 60_000L, updatedAtMs = 500L),
                    "ep2" to PodcastResumeState(positionMs = 10_000L, durationMs = 90_000L, updatedAtMs = 200L),
                ),
                videoFolders = listOf(
                    PodcastFolder(id = "vf1", name = "Courses Updated", itemKeys = listOf("p2"), updatedAtMs = 500L),
                    PodcastFolder(id = "vf2", name = "Documentaries", itemKeys = listOf("p3"), updatedAtMs = 200L),
                ),
            ),
            videoUploadDates = mapOf("p1" to "2024-05-01"),
            exportedAtMs = 999L,
        )

        val encoded = LibraryLayoutBackupCodec.encode(backup)
        assertFalse(encoded.contains("geminiApiKey"))
        val decoded = LibraryLayoutBackupCodec.parseValidated(encoded).getOrThrow()
        assertEquals("2024-05-01", decoded.videoUploadDates["p1"])

        // Malformed & bad version must fail safely.
        assertTrue(LibraryLayoutBackupCodec.parseValidated("").isFailure)
        assertTrue(LibraryLayoutBackupCodec.parseValidated("{not valid json").isFailure)
        assertTrue(LibraryLayoutBackupCodec.parseValidated("""{"videoFolders":[]}""").isFailure)
        assertTrue(LibraryLayoutBackupCodec.parseValidated("""{"version":99}""").isFailure)

        // Merge is non-destructive and keeps hiddenAudioKeys intact.
        val merged = LibraryLayoutBackupCodec.mergeInto(current, decoded)
        assertEquals(setOf("pod_existing", "pod_new"), merged.podcastKeys)
        assertEquals(setOf("hidden_keep_me"), merged.hiddenAudioKeys)
        assertEquals(45_000L, merged.podcastResume["ep1"]?.positionMs)
        assertEquals(10_000L, merged.podcastResume["ep2"]?.positionMs)
        assertEquals(listOf("p1", "p2"), merged.videoFolders.first { it.id == "vf1" }.itemKeys)
        assertEquals("Courses Updated", merged.videoFolders.first { it.id == "vf1" }.name)
        assertEquals(2, merged.videoFolders.size)

        // Replace swaps layout fields while preserving hiddenAudioKeys.
        val replaced = LibraryLayoutBackupCodec.replaceWith(current, decoded)
        assertEquals(setOf("pod_new"), replaced.podcastKeys)
        assertEquals(setOf("hidden_keep_me"), replaced.hiddenAudioKeys)
        assertEquals(listOf("p2"), replaced.videoFolders.first { it.id == "vf1" }.itemKeys)
    }

    @Test
    fun imageBitmapCache_excludesHiddenVaultPathsFromDiskCache() {
        val vaultRoot = File("/tmp/subcolab_test_vault/.subcolab_data/hidden_vault")
        assertTrue(
            ImageBitmapCache.isExcludedFromDiskCache(
                "/tmp/subcolab_test_vault/.subcolab_data/hidden_vault/secret_thumb.jpg",
                listOf(vaultRoot),
            ),
        )
        assertTrue(
            ImageBitmapCache.isExcludedFromDiskCache(
                "/data/user/0/com.subcolab.android/files/.subcolab_data/hidden_vault/clip.webp",
                emptyList(),
            ),
        )
        assertFalse(
            ImageBitmapCache.isExcludedFromDiskCache(
                "/data/user/0/com.subcolab.android/files/.subcolab_data/thumbs/abc123.jpg",
                listOf(vaultRoot),
            ),
        )
    }

    @Test
    fun ffmpegCancelReason_onlyUserCancelMapsToCancelledStatus() {
        val running = FfmpegJobStateReducer.onStart(
            previous = FfmpegJobState(),
            jobId = "job-42",
            mode = FfmpegJobMode.MERGE,
            statusText = "Merging...",
            outputNames = listOf("out.mp4"),
            clipLabels = listOf("a.mp4", "b.mp4"),
            isVideo = true,
            nowMs = 100L,
        )

        val userCancelled = FfmpegJobStateReducer.onCancelled(
            current = running,
            reason = "Cancelled by user",
            cancelReason = FfmpegCancelReason.USER_CANCEL,
            nowMs = 200L,
        )
        assertEquals(FfmpegJobStatus.CANCELLED, userCancelled.status)
        assertEquals(FfmpegCancelReason.USER_CANCEL, userCancelled.cancelReason)
        assertEquals("Cancelled", userCancelled.statusText)
        assertNull(userCancelled.errorMessage)

        val abnormalReasons = listOf(
            FfmpegCancelReason.FGS_TIMEOUT,
            FfmpegCancelReason.THERMAL_STOP,
            FfmpegCancelReason.SCOPE_CANCELLED,
            FfmpegCancelReason.SUBPROCESS_EXIT_137,
            FfmpegCancelReason.SUBPROCESS_EXIT_143,
            FfmpegCancelReason.SUBPROCESS_EXIT_255,
            FfmpegCancelReason.UNKNOWN,
        )
        for (reason in abnormalReasons) {
            val stopped = FfmpegJobStateReducer.onCancelled(
                current = running,
                reason = "Cancelled",
                cancelReason = reason,
                nowMs = 300L,
            )
            assertEquals("Expected FAILED for $reason", FfmpegJobStatus.FAILED, stopped.status)
            assertEquals(reason, stopped.cancelReason)
            assertNotNull(stopped.errorMessage)
            assertFalse(stopped.statusText.equals("Cancelled", ignoreCase = true))
            assertTrue(stopped.errorMessage!!.contains(reason.logLabel))
            assertTrue(FfmpegJobStateReducer.shouldShowFfmpegTab(stopped.status))
        }
    }

    @Test
    fun ffmpegStorageOverhead_progressCap_andExitCodeClassification() {
        val base = 100L * 1024L * 1024L
        assertEquals(base * 2L, FfmpegCutMergeEngine.computeRequiredStorageBytes(base, isVideoMp4 = false, stageCount = 1))
        assertEquals(base * 3L, FfmpegCutMergeEngine.computeRequiredStorageBytes(base, isVideoMp4 = true, stageCount = 1))
        assertEquals(base * 3L, FfmpegCutMergeEngine.computeRequiredStorageBytes(base, isVideoMp4 = false, stageCount = 2))
        assertEquals(base * 4L, FfmpegCutMergeEngine.computeRequiredStorageBytes(base, isVideoMp4 = true, stageCount = 2))

        assertEquals(0f, FfmpegCutMergeEngine.capSubprocessProgressFraction(-0.2f), 0.001f)
        assertEquals(0.47f, FfmpegCutMergeEngine.capSubprocessProgressFraction(0.5f), 0.001f)
        assertEquals(FfmpegCutMergeEngine.MAX_SUBPROCESS_PROGRESS, FfmpegCutMergeEngine.capSubprocessProgressFraction(1.5f), 0.001f)
        assertTrue(FfmpegCutMergeEngine.MAX_SUBPROCESS_PROGRESS < FfmpegCutMergeEngine.FINALIZING_FASTSTART_PROGRESS)
        assertTrue(FfmpegCutMergeEngine.FINALIZING_FASTSTART_PROGRESS < FfmpegCutMergeEngine.FINALIZING_MEDIASTORE_PROGRESS)
        assertTrue(FfmpegCutMergeEngine.FINALIZING_MEDIASTORE_PROGRESS < 1f)

        assertEquals("SUBPROCESS_EXIT_137", FfmpegCutMergeEngine.classifySubprocessExitCode(137))
        assertEquals("SUBPROCESS_EXIT_143", FfmpegCutMergeEngine.classifySubprocessExitCode(143))
        assertEquals("SUBPROCESS_EXIT_255", FfmpegCutMergeEngine.classifySubprocessExitCode(255))
        assertEquals("EXIT_1", FfmpegCutMergeEngine.classifySubprocessExitCode(1))
        assertTrue(FfmpegCutMergeEngine.isTerminatingSignalExitCode(137))
        assertTrue(FfmpegCutMergeEngine.isTerminatingSignalExitCode(143))
        assertTrue(FfmpegCutMergeEngine.isTerminatingSignalExitCode(255))
        assertFalse(FfmpegCutMergeEngine.isTerminatingSignalExitCode(1))

        val thermalInfo = FfmpegCutMergeEngine.classifyFailureThrowable(FfmpegThermalStopException("SEVERE thermal state"))
        assertEquals("THERMAL_STOP", thermalInfo.reasonCode)

        val killedInfo = FfmpegCutMergeEngine.classifyFailureThrowable(IllegalStateException("FFmpeg merge failed (code 137) [SUBPROCESS_EXIT_137]: killed"))
        assertEquals(137, killedInfo.code)
        assertEquals("SUBPROCESS_EXIT_137", killedInfo.reasonCode)
    }
}
