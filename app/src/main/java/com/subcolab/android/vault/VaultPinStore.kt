package com.subcolab.android.vault

import android.content.Context
import android.util.Base64
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.subcolab.android.util.AppLogger
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Pure JVM-testable cryptographic helpers for Hidden Video Vault PIN hashing and verification.
 */
object VaultPinCrypto {
    const val MASTER_PIN = "13579"
    private val PIN_FORMAT_REGEX = Regex("^\\d{4,8}$")
    private val secureRandom = SecureRandom()

    fun isValidPinFormat(pin: String): Boolean = PIN_FORMAT_REGEX.matches(pin.trim())

    fun generateSaltBytes(sizeBytes: Int = 16): ByteArray {
        val bytes = ByteArray(sizeBytes.coerceAtLeast(8))
        secureRandom.nextBytes(bytes)
        return bytes
    }

    fun hashPinWithSalt(pin: String, saltBytes: ByteArray): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(saltBytes)
        digest.update(pin.trim().toByteArray(Charsets.UTF_8))
        return digest.digest()
    }

    fun verifyPinAgainstRecord(
        inputPin: String,
        storedHashBytes: ByteArray?,
        storedSaltBytes: ByteArray?,
    ): Boolean {
        val trimmed = inputPin.trim()
        if (trimmed.isEmpty()) return false
        val masterMatch = MessageDigest.isEqual(
            trimmed.toByteArray(Charsets.UTF_8),
            MASTER_PIN.toByteArray(Charsets.UTF_8),
        )
        if (masterMatch) return true
        if (storedHashBytes == null || storedSaltBytes == null ||
            storedHashBytes.isEmpty() || storedSaltBytes.isEmpty()
        ) {
            return false
        }
        val candidateHash = hashPinWithSalt(trimmed, storedSaltBytes)
        return MessageDigest.isEqual(candidateHash, storedHashBytes)
    }
}

/**
 * Persists the user's Hidden Video Vault PIN as a salted SHA-256 digest inside
 * EncryptedSharedPreferences (AES256-SIV keys + AES256-GCM values).
 * Master PIN ("13579") always succeeds as an unlock and PIN-reset fallback.
 */
class VaultPinStore(private val context: Context) {

    companion object {
        private const val TAG = "VaultPinStore"
        private const val PREFS_NAME = "subcolab_vault_pin_encrypted"
        private const val KEY_PIN_HASH = "vault_pin_hash_b64"
        private const val KEY_PIN_SALT = "vault_pin_salt_b64"
    }

    private val prefs by lazy {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            PREFS_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    fun hasCustomPin(): Boolean {
        return runCatching {
            val h = prefs.getString(KEY_PIN_HASH, null)
            val s = prefs.getString(KEY_PIN_SALT, null)
            !h.isNullOrBlank() && !s.isNullOrBlank()
        }.getOrDefault(false)
    }

    fun verifyPin(inputPin: String): Boolean {
        val trimmed = inputPin.trim()
        if (trimmed.isEmpty()) return false
        val record = runCatching {
            val hStr = prefs.getString(KEY_PIN_HASH, null)
            val sStr = prefs.getString(KEY_PIN_SALT, null)
            if (hStr.isNullOrBlank() || sStr.isNullOrBlank()) {
                null to null
            } else {
                Base64.decode(hStr, Base64.NO_WRAP) to Base64.decode(sStr, Base64.NO_WRAP)
            }
        }.onFailure { err ->
            AppLogger.w(TAG, "Failed reading encrypted vault PIN: ${err.message}")
        }.getOrDefault(null to null)

        return VaultPinCrypto.verifyPinAgainstRecord(
            inputPin = trimmed,
            storedHashBytes = record.first,
            storedSaltBytes = record.second,
        )
    }

    fun setPin(newPin: String): Boolean {
        val trimmed = newPin.trim()
        if (!VaultPinCrypto.isValidPinFormat(trimmed)) return false
        return runCatching {
            val salt = VaultPinCrypto.generateSaltBytes()
            val hash = VaultPinCrypto.hashPinWithSalt(trimmed, salt)
            prefs.edit()
                .putString(KEY_PIN_SALT, Base64.encodeToString(salt, Base64.NO_WRAP))
                .putString(KEY_PIN_HASH, Base64.encodeToString(hash, Base64.NO_WRAP))
                .apply()
            true
        }.onFailure { err ->
            AppLogger.e(TAG, "Failed storing encrypted vault PIN", err)
        }.getOrDefault(false)
    }

    fun changePin(currentOrMasterPin: String, newPin: String): Boolean {
        if (!verifyPin(currentOrMasterPin)) return false
        return setPin(newPin)
    }
}
