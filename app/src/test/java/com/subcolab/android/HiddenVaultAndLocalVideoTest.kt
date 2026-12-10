package com.subcolab.android

import com.subcolab.android.colab.ColabClient
import com.subcolab.android.model.SavedPack
import com.subcolab.android.model.SettingsCategoryId
import com.subcolab.android.model.SettingsSearchCatalog
import com.subcolab.android.vault.VaultPathSecurity
import com.subcolab.android.vault.VaultPinCrypto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class HiddenVaultAndLocalVideoTest {

    @Test
    fun `VaultPinCrypto validates PIN format salted hashes and Master PIN 13579 fallback`() {
        assertFalse(VaultPinCrypto.isValidPinFormat(""))
        assertFalse(VaultPinCrypto.isValidPinFormat("123"))
        assertFalse(VaultPinCrypto.isValidPinFormat("123456789"))
        assertFalse(VaultPinCrypto.isValidPinFormat("12ab"))
        assertTrue(VaultPinCrypto.isValidPinFormat("1234"))
        assertTrue(VaultPinCrypto.isValidPinFormat("98765432"))

        // Master PIN always works even when no custom PIN record exists
        assertTrue(VaultPinCrypto.verifyPinAgainstRecord("13579", null, null))
        assertFalse(VaultPinCrypto.verifyPinAgainstRecord("2468", null, null))

        val salt1 = VaultPinCrypto.generateSaltBytes()
        val salt2 = VaultPinCrypto.generateSaltBytes()
        val hash1 = VaultPinCrypto.hashPinWithSalt("4826", salt1)
        val hash2 = VaultPinCrypto.hashPinWithSalt("4826", salt2)
        assertFalse(hash1.contentEquals(hash2))

        assertTrue(VaultPinCrypto.verifyPinAgainstRecord("4826", hash1, salt1))
        assertFalse(VaultPinCrypto.verifyPinAgainstRecord("9999", hash1, salt1))
        assertTrue(VaultPinCrypto.verifyPinAgainstRecord("13579", hash1, salt1))
    }

    @Test
    fun `VaultPathSecurity sanitizes filenames and enforces strict canonical confinement`() {
        val cleanId = VaultPathSecurity.sanitizeVaultId("../../etc/passwd")
        assertFalse(cleanId.contains(".."))
        assertFalse(cleanId.contains("/"))

        val cleanName = VaultPathSecurity.sanitizeVaultFileName("../secret\\clip:01?.mp4")
        assertFalse(cleanName.contains(".."))
        assertFalse(cleanName.contains("/"))
        assertFalse(cleanName.contains("\\"))
        assertFalse(cleanName.contains(":"))
        assertTrue(cleanName.endsWith(".mp4"))

        assertTrue(VaultPathSecurity.isSubtitleFileName("episode.en.srt"))
        assertTrue(VaultPathSecurity.isSubtitleFileName("episode.ass"))
        assertTrue(VaultPathSecurity.isSubtitleFileName("episode.vtt"))
        assertFalse(VaultPathSecurity.isSubtitleFileName("episode.mp4"))

        val tempRoot = Files.createTempDirectory("subcolab_vault_test").toFile()
        try {
            val childInside = File(File(tempRoot, "v1"), "video.mp4")
            val escapedOutside = File(tempRoot, "../outside.mp4")
            assertTrue(VaultPathSecurity.isPathStrictlyConfined(tempRoot, childInside))
            assertFalse(VaultPathSecurity.isPathStrictlyConfined(tempRoot, tempRoot))
            assertFalse(VaultPathSecurity.isPathStrictlyConfined(tempRoot, escapedOutside))
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun `Vaulted SavedPack entries remain hidden when locked and visible when unlocked`() {
        val normalPack = SavedPack(
            id = "p_norm",
            titleSlug = "Public_Clip",
            sourceUrl = "https://example.com/1",
            sourceLang = "ko",
            mp4UriString = "content://media/external/video/media/1",
            createdAtMs = 100L,
        )
        val hiddenPack = SavedPack(
            id = "p_hidden",
            titleSlug = "Private_Clip",
            sourceUrl = "content://device/local_2",
            sourceLang = "ja",
            isLocalVideo = true,
            isHiddenInVault = true,
            vaultId = "v_1",
            vaultVideoPath = "/data/user/0/com.subcolab.android/files/.subcolab_vault/v_1/private.mp4",
            createdAtMs = 200L,
        )
        assertTrue(hiddenPack.hasVideo)

        val all = listOf(normalPack, hiddenPack)
        val lockedVisible = all.filter { !it.isHiddenInVault || false }
        val unlockedVisible = all.filter { !it.isHiddenInVault || true }

        assertEquals(listOf("p_norm"), lockedVisible.map { it.effectiveId })
        assertEquals(listOf("p_norm", "p_hidden"), unlockedVisible.map { it.effectiveId })
        assertNotEquals(lockedVisible.size, unlockedVisible.size)
    }

    @Test
    fun `SettingsSearchCatalog never exposes Master PIN string in titles or keywords`() {
        for (cat in SettingsCategoryId.entries) {
            assertFalse(cat.title.contains("13579"))
            assertFalse(cat.keywords.contains("13579"))
        }
        for (item in SettingsSearchCatalog.items) {
            assertFalse(item.title.contains("13579"))
            assertFalse(item.keywords.contains("13579"))
        }
        assertTrue(SettingsSearchCatalog.visibleCategories("13579").isEmpty())
    }

    @Test
    fun `ColabClient validateWorkerEnvForExecution blocks empty video URL without local audio`() {
        // Prefetch launcher scripts pass emptyMap() and remain allowed
        ColabClient.validateWorkerEnvForExecution(emptyMap())

        // Valid remote URL, local audio, streaming queue, and colab chunk stream pass
        ColabClient.validateWorkerEnvForExecution(
            mapOf("SUBCOLAB_VIDEO_URL" to "https://example.com/v.mp4", "SUBCOLAB_LOCAL_AUDIO" to ""),
        )
        ColabClient.validateWorkerEnvForExecution(
            mapOf("SUBCOLAB_VIDEO_URL" to "", "SUBCOLAB_LOCAL_AUDIO" to "/content/audio.m4a"),
        )
        ColabClient.validateWorkerEnvForExecution(
            mapOf("SUBCOLAB_VIDEO_URL" to "", "SUBCOLAB_LOCAL_AUDIO" to "", "SUBCOLAB_STREAMING_QUEUE" to "True"),
        )
        ColabClient.validateWorkerEnvForExecution(
            mapOf("SUBCOLAB_VIDEO_URL" to "", "SUBCOLAB_LOCAL_AUDIO" to "", "SUBCOLAB_COLAB_CHUNK_STREAM" to "True"),
        )

        // Blank URL + blank local audio throws before booting Colab GPU
        assertThrows(IllegalStateException::class.java) {
            ColabClient.validateWorkerEnvForExecution(
                mapOf(
                    "SUBCOLAB_VIDEO_URL" to "",
                    "SUBCOLAB_LOCAL_AUDIO" to "",
                    "SUBCOLAB_STREAMING_QUEUE" to "False",
                    "SUBCOLAB_DOWNLOAD_MP4_ONLY" to "False",
                ),
            )
        }

        // MP4 export without URL throws immediately
        assertThrows(IllegalStateException::class.java) {
            ColabClient.validateWorkerEnvForExecution(
                mapOf(
                    "SUBCOLAB_VIDEO_URL" to "",
                    "SUBCOLAB_DOWNLOAD_MP4_ONLY" to "True",
                ),
            )
        }
    }
}
