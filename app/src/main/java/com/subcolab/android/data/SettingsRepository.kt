package com.subcolab.android.data

import android.content.Context
import android.net.Uri
import com.subcolab.android.model.AppSettings
import com.subcolab.android.model.PersistedJobSession
import com.subcolab.android.model.WhisperModels
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

class SettingsRepository(private val context: Context) {

    private val prefs = context.getSharedPreferences("subcolab_settings", Context.MODE_PRIVATE)
    private val geminiApiKeyStore = GeminiApiKeyStore(context)
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    val cookiesFile: File
        get() = File(context.filesDir, "cookies.txt")

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private fun normalizeSettings(raw: AppSettings): AppSettings {
        val validHeight = when (raw.defaultVideoMaxHeight) {
            480, 720, 1080 -> raw.defaultVideoMaxHeight
            else -> 720
        }
        val validSeekStep = raw.playerSeekStepSec.coerceIn(5, 30)
        val normalizedTranscribe = if (raw.transcribeModelId.isBlank() ||
            (raw.transcribeModelId == com.subcolab.android.model.AiModelCatalog.DEFAULT_ASR_ID &&
                (raw.modelId.equals(WhisperModels.TURBO_MODEL_ID, ignoreCase = true) ||
                    raw.modelId.equals("turbo", ignoreCase = true)))
        ) {
            com.subcolab.android.model.AiModelCatalog.normalizeAsrModelId(raw.modelId)
        } else {
            raw.transcribeModelId.trim()
        }
        val normalizedTranslate = raw.translateModelId.trim().ifBlank {
            com.subcolab.android.model.AiModelCatalog.DEFAULT_TRANSLATE_ID
        }
        return raw.copy(
            modelId = WhisperModels.normalize(
                if (normalizedTranscribe == com.subcolab.android.model.AiModelCatalog.TURBO_ASR_ID) {
                    WhisperModels.TURBO_MODEL_ID
                } else {
                    raw.modelId
                },
            ),
            transcribeModelId = normalizedTranscribe,
            translateModelId = normalizedTranslate,
            hasCookiesFile = cookiesFile.exists() && cookiesFile.length() > 0L,
            floatingBarOpacity = raw.floatingBarOpacity.coerceIn(0.25f, 1.0f),
            hasGeminiApiKey = geminiApiKeyStore.hasApiKey(),
            subtitleFontSize = raw.subtitleFontSize.coerceIn(28, 72),
            subtitleDelaySec = raw.subtitleDelaySec.coerceIn(-15f, 15f),
            subtitleBorderSize = raw.subtitleBorderSize.coerceIn(0, 6),
            defaultSourceLang = raw.defaultSourceLang.ifBlank { "auto" },
            defaultVideoMaxHeight = validHeight,
            playerSeekStepSec = validSeekStep,
            nonYoutubeStreamCount = when (raw.nonYoutubeStreamCount) {
                4 -> 4
                6 -> 6
                else -> 8
            },
        )
    }

    private fun loadSettings(): AppSettings {
        val raw = prefs.getString("settings_json", null)
        val parsed = if (raw != null) {
            runCatching { json.decodeFromString<AppSettings>(raw) }.getOrNull()
        } else null
        return normalizeSettings(parsed ?: AppSettings())
    }

    fun update(transform: (AppSettings) -> AppSettings) {
        val next = transform(_settings.value)
        val updated = normalizeSettings(next)
        _settings.value = updated
        prefs.edit().putString("settings_json", json.encodeToString(updated)).apply()
    }

    fun getGeminiApiKey(): String? = geminiApiKeyStore.getApiKey()

    fun saveGeminiApiKey(rawKey: String) {
        geminiApiKeyStore.setApiKey(rawKey)
        update { it }
    }

    fun clearGeminiApiKey() {
        geminiApiKeyStore.clearApiKey()
        update { it }
    }

    fun saveLastJobSession(session: PersistedJobSession) {
        runCatching {
            prefs.edit().putString("last_job_session_json", json.encodeToString(session)).apply()
        }
    }

    fun loadLastJobSession(): PersistedJobSession? {
        val raw = prefs.getString("last_job_session_json", null) ?: return null
        return runCatching { json.decodeFromString<PersistedJobSession>(raw) }.getOrNull()
    }

    fun clearLastJobSession() {
        prefs.edit().remove("last_job_session_json").apply()
    }

    fun importCookiesUri(uri: Uri): Boolean {
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                cookiesFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            } ?: return false
            val valid = cookiesFile.exists() && cookiesFile.length() > 0L
            update { it.copy(hasCookiesFile = valid) }
            valid
        }.getOrDefault(false)
    }

    fun clearCookies() {
        if (cookiesFile.exists()) cookiesFile.delete()
        update { it.copy(hasCookiesFile = false) }
    }
}
