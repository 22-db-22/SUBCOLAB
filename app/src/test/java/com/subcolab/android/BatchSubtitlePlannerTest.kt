package com.subcolab.android

import com.subcolab.android.model.BatchItemStatus
import com.subcolab.android.model.BatchSubtitleItem
import com.subcolab.android.model.BatchSubtitleState
import com.subcolab.android.model.SavedPack
import com.subcolab.android.service.BatchSubtitlePlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BatchSubtitlePlannerTest {

    private fun pack(
        id: String,
        title: String,
        hidden: Boolean = false,
    ): SavedPack = SavedPack(
        id = id,
        titleSlug = title.replace(' ', '_'),
        folderName = id,
        sourceUrl = "local://$id.mp4",
        sourceLang = "auto",
        isLocalVideo = true,
        internalVideoPath = "/tmp/$id.mp4",
        createdAtMs = 1_700_000_000_000L,
        isHiddenInVault = hidden,
    )

    @Test
    fun `buildBatchItems deduplicates preserves order and gates locked vault videos`() {
        val packs = listOf(
            pack(id = "v1", title = "Clip One", hidden = false),
            pack(id = "v2", title = "Secret Clip", hidden = true),
            pack(id = "v3", title = "Clip Three", hidden = false),
        )

        val lockedItems = BatchSubtitlePlanner.buildBatchItems(
            savedPacks = packs,
            requestedPackIds = listOf(" v3 ", "v2", "v1", "v3", "", "missing"),
            isVaultUnlocked = false,
        )
        assertEquals(listOf("v3", "v1"), lockedItems.map { it.packId })
        assertTrue(lockedItems.all { it.status == BatchItemStatus.QUEUED && !it.isHiddenInVault })

        val unlockedItems = BatchSubtitlePlanner.buildBatchItems(
            savedPacks = packs,
            requestedPackIds = listOf("v3", "v2", "v1", "v2"),
            isVaultUnlocked = true,
        )
        assertEquals(listOf("v3", "v2", "v1"), unlockedItems.map { it.packId })
        assertEquals(listOf(false, true, false), unlockedItems.map { it.isHiddenInVault })
    }

    @Test
    fun `selectFailedRetryIds selects only failed items and preserves order`() {
        val state = BatchSubtitleState(
            isRunning = false,
            items = listOf(
                BatchSubtitleItem(packId = "a", title = "A", status = BatchItemStatus.COMPLETED, cueCount = 12),
                BatchSubtitleItem(packId = "b", title = "B", status = BatchItemStatus.FAILED, errorMessage = "429"),
                BatchSubtitleItem(packId = "c", title = "C", status = BatchItemStatus.SKIPPED),
                BatchSubtitleItem(packId = "d", title = "D", status = BatchItemStatus.FAILED, errorMessage = "Timeout"),
                BatchSubtitleItem(packId = "e", title = "E", status = BatchItemStatus.QUEUED),
            ),
        )

        assertEquals(listOf("b", "d"), BatchSubtitlePlanner.selectFailedRetryIds(state))
        assertEquals(1, state.completedCount)
        assertEquals(2, state.failedCount)
        assertEquals(1, state.skippedCount)
        assertEquals(4, state.doneCount)
        assertTrue(state.hasVisibleBanner)
    }

    @Test
    fun `computeGeminiBatchPacingDelayMs only delays after first Gemini call`() {
        assertEquals(0L, BatchSubtitlePlanner.computeGeminiBatchPacingDelayMs(processedGeminiCount = 0))
        assertEquals(
            BatchSubtitlePlanner.DEFAULT_GEMINI_BATCH_PACING_MS,
            BatchSubtitlePlanner.computeGeminiBatchPacingDelayMs(processedGeminiCount = 1),
        )
        assertEquals(
            BatchSubtitlePlanner.DEFAULT_GEMINI_BATCH_PACING_MS,
            BatchSubtitlePlanner.computeGeminiBatchPacingDelayMs(processedGeminiCount = 5),
        )
        assertEquals(0L, BatchSubtitlePlanner.computeGeminiBatchPacingDelayMs(processedGeminiCount = 2, baseDelayMs = -100L))
    }

    @Test
    fun `reduceItemStatus updates target pack cleanly without mutating siblings`() {
        val initial = BatchSubtitleState(
            isRunning = true,
            items = listOf(
                BatchSubtitleItem(packId = "p1", title = "One", status = BatchItemStatus.QUEUED),
                BatchSubtitleItem(packId = "p2", title = "Two", status = BatchItemStatus.EXTRACTING_AUDIO, progressText = "20%"),
            ),
        )

        val translating = BatchSubtitlePlanner.reduceItemStatus(
            state = initial,
            packId = "p2",
            status = BatchItemStatus.TRANSLATING,
            progressText = "Chunk 1/2",
        )
        assertEquals(BatchItemStatus.QUEUED, translating.items[0].status)
        assertEquals(BatchItemStatus.TRANSLATING, translating.items[1].status)
        assertEquals("Chunk 1/2", translating.items[1].progressText)

        val completed = BatchSubtitlePlanner.reduceItemStatus(
            state = translating,
            packId = "p2",
            status = BatchItemStatus.COMPLETED,
            cueCount = 48,
        )
        assertEquals(BatchItemStatus.COMPLETED, completed.items[1].status)
        assertEquals("Chunk 1/2", completed.items[1].progressText)
        assertEquals(48, completed.items[1].cueCount)
    }

    @Test
    fun `isVaultSubtitleStorageConfined enforces zero public URIs and vault root confinement`() {
        val vaultRoot = "/data/user/0/com.subcolab.android/files/.subcolab_vault"
        assertTrue(
            BatchSubtitlePlanner.isVaultSubtitleStorageConfined(
                isHiddenInVault = true,
                vaultRootPath = vaultRoot,
                vaultSubtitlePaths = mapOf(
                    "en_srt" to "$vaultRoot/item_1/clip_EN.srt",
                    "orig_srt" to "$vaultRoot/item_1/clip_ORIG.srt",
                ),
                publicUriStrings = listOf(null, "", null),
            ),
        )

        // Any public MediaStore URI violates vault confinement
        assertFalse(
            BatchSubtitlePlanner.isVaultSubtitleStorageConfined(
                isHiddenInVault = true,
                vaultRootPath = vaultRoot,
                vaultSubtitlePaths = mapOf("en_srt" to "$vaultRoot/item_1/clip_EN.srt"),
                publicUriStrings = listOf("content://media/external/downloads/123"),
            ),
        )

        // Subtitles outside vault root violate confinement
        assertFalse(
            BatchSubtitlePlanner.isVaultSubtitleStorageConfined(
                isHiddenInVault = true,
                vaultRootPath = vaultRoot,
                vaultSubtitlePaths = mapOf("en_srt" to "/storage/emulated/0/Download/SUBCOLAB/clip_EN.srt"),
                publicUriStrings = emptyList(),
            ),
        )

        // Non-vault packs are free to use public MediaStore URIs
        assertTrue(
            BatchSubtitlePlanner.isVaultSubtitleStorageConfined(
                isHiddenInVault = false,
                vaultRootPath = null,
                vaultSubtitlePaths = emptyMap(),
                publicUriStrings = listOf("content://media/external/downloads/456"),
            ),
        )
    }
}
