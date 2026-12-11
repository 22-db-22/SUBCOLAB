package com.subcolab.android

import com.subcolab.android.data.EncryptedPrefsRecovery
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.GeneralSecurityException
import javax.crypto.AEADBadTagException

class EncryptedPrefsRecoveryTest {

    @Test
    fun `runWithRecovery clears corrupted prefs file and recovers on AEAD tag mismatch`() {
        var attempts = 0
        var clearedCount = 0
        var masterResetCount = 0
        val warnings = mutableListOf<String>()

        val result = EncryptedPrefsRecovery.runWithRecovery(
            openAndUse = {
                attempts++
                if (attempts == 1) {
                    throw AEADBadTagException("Signature/MAC verification failed")
                }
                "prefs" to "recovered-value"
            },
            clearPrefsFile = { clearedCount++ },
            resetMasterKeyAndAllEncryptedPrefs = { masterResetCount++ },
            onWarning = { stage, _ -> warnings.add(stage) },
        )

        assertEquals("recovered-value", result)
        assertEquals(2, attempts)
        assertEquals(1, clearedCount)
        assertEquals(0, masterResetCount)
        assertEquals(listOf("initial_access_failed"), warnings)
    }

    @Test
    fun `runWithRecovery resets master key when file clear alone still fails`() {
        var attempts = 0
        var clearedCount = 0
        var masterResetCount = 0
        val warnings = mutableListOf<String>()

        val result = EncryptedPrefsRecovery.runWithRecovery(
            openAndUse = {
                attempts++
                if (attempts <= 2) {
                    throw GeneralSecurityException("Keystore master key invalidated")
                }
                "prefs" to "fresh-after-master-reset"
            },
            clearPrefsFile = { clearedCount++ },
            resetMasterKeyAndAllEncryptedPrefs = { masterResetCount++ },
            onWarning = { stage, _ -> warnings.add(stage) },
        )

        assertEquals("fresh-after-master-reset", result)
        assertEquals(3, attempts)
        assertEquals(1, clearedCount)
        assertEquals(1, masterResetCount)
        assertEquals(
            listOf("initial_access_failed", "retry_after_file_clear_failed"),
            warnings,
        )
    }

    @Test
    fun `runWithRecovery returns null instead of throwing when keystore stays unavailable`() {
        var attempts = 0
        var clearedCount = 0
        var masterResetCount = 0
        val warnings = mutableListOf<String>()

        val result = EncryptedPrefsRecovery.runWithRecovery<String, String>(
            openAndUse = {
                attempts++
                throw SecurityException("AndroidKeyStore permanently unavailable")
            },
            clearPrefsFile = { clearedCount++ },
            resetMasterKeyAndAllEncryptedPrefs = { masterResetCount++ },
            onWarning = { stage, _ -> warnings.add(stage) },
        )

        assertNull(result)
        assertEquals(3, attempts)
        assertEquals(1, clearedCount)
        assertEquals(1, masterResetCount)
        assertEquals(
            listOf(
                "initial_access_failed",
                "retry_after_file_clear_failed",
                "retry_after_master_key_reset_failed",
            ),
            warnings,
        )
    }

    @Test
    fun `isRecoverableFailure preserves VM errors and coroutine cancellation`() {
        assertTrue(EncryptedPrefsRecovery.isRecoverableFailure(AEADBadTagException("bad tag")))
        assertTrue(EncryptedPrefsRecovery.isRecoverableFailure(RuntimeException("corrupt protobuf")))
        assertFalse(EncryptedPrefsRecovery.isRecoverableFailure(CancellationException("cancelled")))
        assertFalse(EncryptedPrefsRecovery.isRecoverableFailure(OutOfMemoryError("oom")))
        assertFalse(
            EncryptedPrefsRecovery.isRecoverableFailure(
                RuntimeException("wrapped", CancellationException("inner cancel")),
            ),
        )
    }
}
