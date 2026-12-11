package com.subcolab.android.data

import android.content.Context
import com.subcolab.android.util.AppLogger

/**
 * Stores the user's Google AI Studio API key locally using EncryptedSharedPreferences
 * (AES256-SIV key encryption + AES256-GCM value encryption) backed by Android Keystore.
 * Never persisted in plaintext AppSettings JSON or logged.
 */
class GeminiApiKeyStore(private val context: Context) {

    companion object {
        private const val TAG = "GeminiApiKeyStore"
        private const val PREFS_NAME = "subcolab_gemini_encrypted"
        private const val KEY_API_KEY = "gemini_api_key"
    }

    @Volatile
    private var inMemoryFallbackKey: String? = null

    fun getApiKey(): String? {
        return SafeEncryptedPrefs.readString(context, PREFS_NAME, KEY_API_KEY)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: inMemoryFallbackKey
    }

    fun hasApiKey(): Boolean = !getApiKey().isNullOrBlank()

    fun setApiKey(rawKey: String) {
        val trimmed = rawKey.trim()
        if (trimmed.isEmpty()) {
            clearApiKey()
            return
        }
        inMemoryFallbackKey = trimmed
        val persisted = SafeEncryptedPrefs.putString(context, PREFS_NAME, KEY_API_KEY, trimmed)
        if (!persisted) {
            AppLogger.w(TAG, "Encrypted Gemini API key storage unavailable; using session-only memory")
        }
    }

    fun clearApiKey() {
        inMemoryFallbackKey = null
        SafeEncryptedPrefs.remove(context, PREFS_NAME, KEY_API_KEY)
    }
}
