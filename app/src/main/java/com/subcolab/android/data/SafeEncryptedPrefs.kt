package com.subcolab.android.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.subcolab.android.util.AppLogger
import kotlinx.coroutines.CancellationException
import java.io.File
import java.security.KeyStore

/**
 * Pure JVM-testable recovery engine for corrupted Android Keystore / EncryptedSharedPreferences
 * files (e.g. after cloud/device backup restore, reinstall, or OS Keystore invalidation).
 */
object EncryptedPrefsRecovery {

    fun isRecoverableFailure(throwable: Throwable): Boolean {
        var cur: Throwable? = throwable
        var depth = 0
        while (cur != null && depth < 12) {
            if (cur is VirtualMachineError || cur is CancellationException) {
                return false
            }
            cur = cur.cause
            depth++
        }
        return true
    }

    fun <T, R> runWithRecovery(
        openAndUse: () -> Pair<T, R>,
        clearPrefsFile: () -> Unit,
        resetMasterKeyAndAllEncryptedPrefs: () -> Unit,
        onWarning: (stage: String, err: Throwable) -> Unit = { _, _ -> },
    ): R? {
        try {
            return openAndUse().second
        } catch (firstErr: Throwable) {
            if (!isRecoverableFailure(firstErr)) throw firstErr
            onWarning("initial_access_failed", firstErr)
        }

        runCatching { clearPrefsFile() }
        try {
            return openAndUse().second
        } catch (secondErr: Throwable) {
            if (!isRecoverableFailure(secondErr)) throw secondErr
            onWarning("retry_after_file_clear_failed", secondErr)
        }

        runCatching { resetMasterKeyAndAllEncryptedPrefs() }
        return try {
            openAndUse().second
        } catch (thirdErr: Throwable) {
            if (!isRecoverableFailure(thirdErr)) throw thirdErr
            onWarning("retry_after_master_key_reset_failed", thirdErr)
            null
        }
    }
}

/**
 * Thread-safe, self-healing wrapper around AndroidX [EncryptedSharedPreferences].
 * Guarantees cold-start & runtime operations NEVER crash if backup restore or Keystore
 * invalidation corrupts the encrypted SharedPreferences XML or Tink keyset.
 */
object SafeEncryptedPrefs {

    private const val TAG = "SafeEncryptedPrefs"
    private const val MASTER_KEY_ALIAS = "_androidx_security_master_key_"
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"

    val KNOWN_ENCRYPTED_PREFS_NAMES = listOf(
        "subcolab_colab_auth_encrypted",
        "subcolab_gemini_encrypted",
        "subcolab_vault_pin_encrypted",
    )

    private val lock = Any()

    private fun openEncryptedPrefs(context: Context, prefsName: String): SharedPreferences {
        val appContext = context.applicationContext ?: context
        val masterKey = MasterKey.Builder(appContext, MASTER_KEY_ALIAS)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        return EncryptedSharedPreferences.create(
            appContext,
            prefsName,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    private fun deletePrefsFiles(context: Context, prefsName: String) {
        val appContext = context.applicationContext ?: context
        runCatching { appContext.deleteSharedPreferences(prefsName) }
        val sharedPrefsDir = File(appContext.dataDir, "shared_prefs")
        runCatching { File(sharedPrefsDir, "$prefsName.xml").delete() }
        runCatching { File(sharedPrefsDir, "$prefsName.xml.bak").delete() }
    }

    private fun resetMasterKeyAndPrefs(context: Context, currentPrefsName: String) {
        val allNames = (KNOWN_ENCRYPTED_PREFS_NAMES + currentPrefsName).distinct()
        allNames.forEach { deletePrefsFiles(context, it) }
        runCatching {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE)
            ks.load(null)
            if (ks.containsAlias(MASTER_KEY_ALIAS)) {
                ks.deleteEntry(MASTER_KEY_ALIAS)
            }
        }.onFailure { err ->
            AppLogger.w(TAG, "Failed deleting corrupted AndroidKeyStore master key: ${err.message}")
        }
    }

    private fun <R> executeWithPrefs(
        context: Context,
        prefsName: String,
        probeKey: String,
        action: (SharedPreferences) -> R,
    ): R? = synchronized(lock) {
        EncryptedPrefsRecovery.runWithRecovery(
            openAndUse = {
                val prefs = openEncryptedPrefs(context, prefsName)
                // Touch a string entry so Tink keyset & AEAD ciphers verify immediately.
                prefs.getString(probeKey, null)
                prefs to action(prefs)
            },
            clearPrefsFile = {
                deletePrefsFiles(context, prefsName)
            },
            resetMasterKeyAndAllEncryptedPrefs = {
                resetMasterKeyAndPrefs(context, prefsName)
            },
            onWarning = { stage, err ->
                AppLogger.w(
                    TAG,
                    "Recovered $prefsName at $stage (${err::class.simpleName}: ${err.message})",
                )
            },
        )
    }

    fun readString(
        context: Context,
        prefsName: String,
        key: String,
    ): String? {
        return executeWithPrefs(context, prefsName, probeKey = key) { prefs ->
            prefs.getString(key, null)
        }
    }

    fun readStringPair(
        context: Context,
        prefsName: String,
        firstKey: String,
        secondKey: String,
    ): Pair<String?, String?> {
        return executeWithPrefs(context, prefsName, probeKey = firstKey) { prefs ->
            prefs.getString(firstKey, null) to prefs.getString(secondKey, null)
        } ?: (null to null)
    }

    fun putString(
        context: Context,
        prefsName: String,
        key: String,
        value: String,
    ): Boolean {
        return executeWithPrefs(context, prefsName, probeKey = key) { prefs ->
            prefs.edit().putString(key, value).apply()
            true
        } ?: false
    }

    fun putStringPair(
        context: Context,
        prefsName: String,
        firstKey: String,
        firstValue: String,
        secondKey: String,
        secondValue: String,
    ): Boolean {
        return executeWithPrefs(context, prefsName, probeKey = firstKey) { prefs ->
            prefs.edit()
                .putString(firstKey, firstValue)
                .putString(secondKey, secondValue)
                .apply()
            true
        } ?: false
    }

    fun remove(
        context: Context,
        prefsName: String,
        key: String,
    ): Boolean {
        return executeWithPrefs(context, prefsName, probeKey = key) { prefs ->
            prefs.edit().remove(key).apply()
            true
        } ?: false
    }
}
