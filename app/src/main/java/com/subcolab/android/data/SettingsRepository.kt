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

    companion object {
        private val DEPRECATED_BUILT_IN_ASR_IDS = setOf(
            "third-intelligence/haas-ja-v1.0",
            "teamuniva/qwen3_asr_1.7b_ko",
            "qwen/qwen3-asr-1.7b",
            "thakicloud/thaki-asr-ko-dialects-v1",
        )

        private val DEPRECATED_BUILT_IN_TRANSLATE_IDS = setOf(
            "cyberagent/cat-translate-3.3b",
            "cyberagent/cat-translate-1.4b",
            "tencent/hy-mt3-1.8b",
            "tencent/hy-mt3-7b-gguf",
            "sugoitoolkit/sugoi-14b-ultra-gguf",
            "facebook/nllb-200-distilled-600m",
            "helsinki-nlp/opus-mt-ja-en",
        )

        fun normalizeAppSettings(
            raw: AppSettings,
            hasCookiesFile: Boolean = raw.hasCookiesFile,
            hasGeminiApiKey: Boolean = raw.hasGeminiApiKey,
        ): AppSettings {
            val validHeight = when (raw.defaultVideoMaxHeight) {
                480, 720, 1080 -> raw.defaultVideoMaxHeight
                else -> 720
            }
            val validSeekStep = raw.playerSeekStepSec.coerceIn(5, 30)
            val rawTranscribe = raw.transcribeModelId.trim()
            val normalizedTranscribe = when {
                rawTranscribe.isBlank() ||
                    (rawTranscribe == com.subcolab.android.model.AiModelCatalog.DEFAULT_ASR_ID &&
                        (raw.modelId.equals(WhisperModels.TURBO_MODEL_ID, ignoreCase = true) ||
                            raw.modelId.equals("turbo", ignoreCase = true))) -> {
                    com.subcolab.android.model.AiModelCatalog.normalizeAsrModelId(
                        raw.modelId,
                        includeWhisperJav = raw.whisperJavUnlocked,
                    )
                }
                rawTranscribe.lowercase() in DEPRECATED_BUILT_IN_ASR_IDS -> {
                    com.subcolab.android.model.AiModelCatalog.DEFAULT_ASR_ID
                }
                !raw.whisperJavUnlocked &&
                    rawTranscribe.equals(com.subcolab.android.model.AiModelCatalog.WHISPER_JAV_ID, ignoreCase = true) -> {
                    com.subcolab.android.model.AiModelCatalog.DEFAULT_ASR_ID
                }
                else -> rawTranscribe
            }
            val rawTranslate = raw.translateModelId.trim()
            val normalizedTranslate = when {
                rawTranslate.isBlank() || rawTranslate.lowercase() in DEPRECATED_BUILT_IN_TRANSLATE_IDS -> {
                    com.subcolab.android.model.AiModelCatalog.DEFAULT_TRANSLATE_ID
                }
                else -> rawTranslate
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
                whisperJavVersion = raw.whisperJavVersion
                    .trim()
                    .removePrefix("v")
                    .removePrefix("V")
                    .ifBlank { com.subcolab.android.model.AiModelCatalog.DEFAULT_WHISPERJAV_VERSION },
                hasCookiesFile = hasCookiesFile,
                floatingBarOpacity = raw.floatingBarOpacity.coerceIn(0.25f, 1.0f),
                hasGeminiApiKey = hasGeminiApiKey,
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
    }

    private val prefs = context.getSharedPreferences("subcolab_settings", Context.MODE_PRIVATE)
    private val geminiApiKeyStore = GeminiApiKeyStore(context)
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    val cookiesFile: File
        get() {
            val noBackupTarget = File(context.noBackupFilesDir, "yt_cookies.txt")
            if (noBackupTarget.exists() && noBackupTarget.length() > 0L) return noBackupTarget
            val legacy = File(context.filesDir, "cookies.txt")
            if (legacy.exists() && legacy.length() > 0L) {
                runCatching {
                    noBackupTarget.parentFile?.mkdirs()
                    legacy.copyTo(noBackupTarget, overwrite = true)
                    if (noBackupTarget.exists() && noBackupTarget.length() > 0L) {
                        legacy.delete()
                        return noBackupTarget
                    }
                }
                return legacy
            }
            return noBackupTarget
        }

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private fun normalizeSettings(raw: AppSettings): AppSettings =
        normalizeAppSettings(
            raw = raw,
            hasCookiesFile = cookiesFile.exists() && cookiesFile.length() > 0L,
            hasGeminiApiKey = geminiApiKeyStore.hasApiKey(),
        )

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
            val target = File(context.noBackupFilesDir, "yt_cookies.txt")
            target.parentFile?.mkdirs()
            context.contentResolver.openInputStream(uri)?.use { input ->
                target.outputStream().use { output ->
                    input.copyTo(output)
                }
            } ?: return false
            val legacy = File(context.filesDir, "cookies.txt")
            if (legacy.exists()) runCatching { legacy.delete() }
            val valid = target.exists() && target.length() > 0L
            update { it.copy(hasCookiesFile = valid) }
            valid
        }.getOrDefault(false)
    }

    fun clearCookies() {
        val target = File(context.noBackupFilesDir, "yt_cookies.txt")
        if (target.exists()) runCatching { target.delete() }
        val legacy = File(context.filesDir, "cookies.txt")
        if (legacy.exists()) runCatching { legacy.delete() }
        update { it.copy(hasCookiesFile = false) }
    }
}
