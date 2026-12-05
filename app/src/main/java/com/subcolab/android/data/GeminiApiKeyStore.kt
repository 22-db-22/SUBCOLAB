package com.subcolab.android.data

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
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

    fun getApiKey(): String? {
        return runCatching {
            prefs.getString(KEY_API_KEY, null)?.trim()?.takeIf { it.isNotEmpty() }
        }.onFailure { err ->
            AppLogger.w(TAG, "Failed reading encrypted Gemini API key: ${err.message}")
        }.getOrNull()
    }

    fun hasApiKey(): Boolean = !getApiKey().isNullOrBlank()

    fun setApiKey(rawKey: String) {
        val trimmed = rawKey.trim()
        if (trimmed.isEmpty()) {
            clearApiKey()
            return
        }
        runCatching {
            prefs.edit().putString(KEY_API_KEY, trimmed).apply()
        }.onFailure { err ->
            AppLogger.e(TAG, "Failed storing encrypted Gemini API key", err)
        }
    }

    fun clearApiKey() {
        runCatching {
            prefs.edit().remove(KEY_API_KEY).apply()
        }.onFailure { err ->
            AppLogger.w(TAG, "Failed clearing encrypted Gemini API key: ${err.message}")
        }
    }
}
